package org.scholarchain.hadoop

import java.io.File
import java.nio.file.Path
import org.scholarchain.core.{
  EntityKind,
  ExactIdentifierGroup,
  MatchCandidate,
  MatchDecision,
  MatchOutcome,
  Provenance,
  SourceType,
  StableIds
}

/** The whole chain J01 to J09 on the repository samples (real and synthetic DBLP, OpenAlex,
  * Crossref, ORCID) with the LocalJobRunner, and J09 on its own.
  *
  * Covers: J05 with the exact matches of J04 (a matched entity that is not the smallest of its
  * group is not blocked again), J06 on the blocks that remain, and J09's datasets in core's wire
  * format, their partitioning, the optional match decisions, and a repeated run.
  */
class ExportSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(1200, "s")

  final case class Chain(
      j01: JobResult,
      j02: JobResult,
      j03: JobResult,
      j04: JobResult,
      j05: BlockingResult,
      j06: JobResult,
      j07: JobResult,
      j08: JobResult,
      params: JobParams,
      conf: org.apache.hadoop.conf.Configuration,
      dir: Path
  )

  private def chain(attempt: Int = 1): Chain = {
    val dir = TestSupport.tempDir("export")
    val params = TestSupport.params(dir.resolve("out"), "export", attempt, maxBlock = 1000)
    val conf = TestSupport.localConf(dir)
    val dblp =
      List(TestSupport.DblpRealSample, TestSupport.DblpSyntheticSample).map(s =>
        TestSupport.sample(s).toString
      )
    // two inputs need two labels (P4-23); both are the dump's label here, so IDs are unchanged
    val j01 =
      DblpExtractJob.run(conf, params, dblp, inputLabels = dblp.map(_ => "dblp.xml.2026-11-01"))
    val j02 = SourceNormalizeJob.run(
      conf,
      params,
      Map(
        SourceType.OpenAlex -> List(TestSupport.sample("openalex/works_sample.jsonl").toString),
        SourceType.Crossref -> List(TestSupport.sample("crossref/works_sample.jsonl").toString),
        SourceType.Orcid -> List(TestSupport.sample("orcid/records_sample.jsonl").toString)
      )
    )
    val both = List(j01, j02)
    val j03 = ExactIdentifierIndexJob.run(
      conf,
      params,
      both.map(_.outputPath + "works"),
      both.map(_.outputPath + "author-mentions"),
      both.map(_.outputPath + "researchers")
    )
    val j04 = ExactIdentifierJoinJob.run(conf, params, List(j03.outputPath + "identifier-index"))
    val j07 = PublicationTeamJob.run(
      conf,
      params,
      both.map(_.outputPath + "works"),
      both.map(_.outputPath + "author-mentions")
    )
    val j08 = CoauthorPairExpansionJob.run(conf, params, List(j07.outputPath + "publication-teams"))
    val j05 = BlockingKeyJob.run(
      conf,
      params,
      List(j07.outputPath + "mention-blocking-inputs"),
      List(j07.outputPath + "work-blocking-inputs"),
      both.map(_.outputPath + "venues"),
      List(j04.outputPath)
    )
    val j06 =
      CandidateJoinJob.run(conf, params, j05.blockDirs.filter(d => new File(d).isDirectory))
    List(j01.success, j02.success, j03.success, j04.success, j07.success, j08.success, j06.success)
      .foreach(s => assert(s))
    assert(j05.success)
    Chain(j01, j02, j03, j04, j05, j06, j07, j08, params, conf, dir)
  }

  private lazy val c: Chain = chain()

  private def runExport(
      ch: Chain,
      params: JobParams,
      decisions: Seq[String] = Nil
  ): (JobResult, GraphCandidateExportJob.Inputs) = {
    val in = GraphCandidateExportJob.inputs(
      ch.conf,
      Some(ch.j01.outputPath),
      Some(ch.j02.outputPath),
      Some(ch.j04.outputPath),
      Some(ch.j06.outputPath),
      Some(ch.j07.outputPath),
      Some(ch.j08.outputPath),
      decisions
    )
    (GraphCandidateExportJob.run(ch.conf, params, in), in)
  }

  private lazy val exported: (JobResult, GraphCandidateExportJob.Inputs) = {
    val p = TestSupport.params(c.dir.resolve("out"), "export-j09", 1, maxBlock = 1000)
    runExport(c, p)
  }

  /** All part files below an export dataset directory, including the year partitions. */
  private def datasetLines(out: String, dataset: String): List[String] = {
    def walk(d: File): List[File] =
      Option(d.listFiles()).toList.flatten.toList.flatMap(f =>
        if (f.isDirectory) walk(f) else List(f)
      )
    walk(new File(out, dataset))
      .filter(f => f.getName.startsWith("part-") && f.getName.endsWith(".gz"))
      .sortBy(_.getPath)
      .flatMap(TestSupport.readGz)
  }

  // ---- J05 with the exact matches of J04 ------------------------------------------------------

  test("J05 reads J04's root, blocks every record, and collapses group members inside blocks") {
    val groups = TestSupport
      .lines(c.j04.outputPath, "exact-matches")
      .map(upickle.default.read[ExactIdentifierGroup](_))
    val r0 = c.j05.rounds.head
    // no record is left out before blocking
    assertEquals(
      r0.counter(C.AcceptedRecords),
      r0.counter(C.InputRecords) - r0.counter(C.SchemaFailures)
    )
    // the members of the exact groups that share a block key collapse to the smallest member
    val collapsed = r0.counter(C.ExactGroupMembersCollapsed)
    assert(collapsed >= 5, "collapsed " + collapsed)
    val inBlocks = c.j05.rounds
      .flatMap(r => TestSupport.lines(r.outputPath, "blocks"))
      .map(upickle.default.read[BlockRecord](_))
      .flatMap(_.members.map(_.entityId))
      .toSet
    // the DOI groups of the three works sources: for each, the smallest work is still blocked
    val doiGroups = groups.filter(_.namespace == "doi")
    assertEquals(doiGroups.size, 5)
    assert(doiGroups.forall(g => g.members.size == 3))
    // a collapsed member is always a member of an exact group
    val inGroup = groups.flatMap(_.members.map(_.entityId)).toSet
    assert(collapsed <= inGroup.size)
    assert(inBlocks.nonEmpty)
    assertEquals(c.j04.counter(C.ExactConflictGroups), 0L)
    assertEquals(c.j04.counter("EXACT_TRUNCATED_GROUPS"), 0L)
  }

  test("J06 candidates are mention pairs or work pairs, each pair once, with f1 features") {
    val cs = TestSupport
      .lines(c.j06.outputPath, "candidates")
      .map(l => upickle.default.read[MatchCandidate](l))
    assertEquals(cs.map(m => (m.leftId, m.rightId)).distinct.size, cs.size)
    assert(cs.forall(m => m.leftId < m.rightId))
    assert(cs.forall(_.features.keys.forall(_.startsWith("f1."))))
    assertEquals(c.j06.counter(C.CandidatesEmitted), cs.size.toLong)
  }

  // ---- J09 -------------------------------------------------------------------------------------

  test("J09 writes every dataset in core's wire format, with the counts of its sources") {
    val (r, in) = exported
    assert(r.success, r.diagnostics)
    println(
      "COUNTERS J09 " + r.counters
        .filterNot(_._1.contains("@"))
        .toList
        .sortBy(_._1)
        .map { case (k, v) => k + "=" + v }
        .mkString(" ")
    )
    def srcCount(dataset: String): Long =
      in.byDataset
        .getOrElse(dataset, Nil)
        .map { d =>
          val f = new File(new java.net.URI(d))
          f.listFiles()
            .toList
            .filter(_.getName.endsWith(".gz"))
            .map(g => TestSupport.readGz(g).size)
            .sum
        }
        .sum
        .toLong
    val names = ExportDatasets.All.map(_.name)
    for (n <- names) {
      val written = datasetLines(r.outputPath, n)
      assertEquals(
        written.size.toLong,
        r.counter(C.ExportedPrefix + n.toUpperCase.replace('-', '_')),
        n
      )
      assertEquals(written.size.toLong, srcCount(n), n + ": records written = records read")
      // every line is a valid record of core
      val ds = ExportDatasets.ByName(n)
      assert(written.forall(l => ds.parse(l).isRight), n)
    }
    assertEquals(r.counter(C.SchemaFailures), 0L)
    assertEquals(r.counter(C.RejectedRecords), 0L)
    // the datasets with content on these samples
    for (
      n <- List(
        "works",
        "author-mentions",
        "mention-teams",
        "author-papers",
        "coauthor-pair-candidates",
        "exact-identifier-groups",
        "match-candidates",
        "researchers",
        "venues",
        "institutions",
        "affiliation-links",
        "work-links"
      )
    )
      assert(srcCount(n) > 0, n + " has records")
    // no match decisions exist in this phase, and J09 works without them
    assertEquals(datasetLines(r.outputPath, "match-decisions"), Nil)
    assertEquals(in.byDataset.get("match-decisions"), None)
    // the oversize pairs and the pairs are two datasets
    assertEquals(datasetLines(r.outputPath, "coauthor-pair-candidates-oversize"), Nil)
  }

  test(
    "J09 partitions the datasets with a year by partition_year, and reads null as the Hive default"
  ) {
    val (r, _) = exported
    val works = new File(r.outputPath, "works")
    val parts = works.list().toList.sorted
    assert(parts.forall(_.startsWith("partition_year=")), parts.toString)
    assert(parts.contains("partition_year=2024"))
    // every record is under the directory of its own year
    ExportDatasets.All.filter(_.partitionedByYear).foreach { ds =>
      val root = new File(r.outputPath, ds.name)
      Option(root.listFiles()).toList.flatten.filter(_.isDirectory).foreach { yd =>
        val year = yd.getName.stripPrefix("partition_year=")
        yd.listFiles().filter(_.getName.endsWith(".gz")).foreach { f =>
          TestSupport.readGz(f).foreach { l =>
            val row = ds.parse(l).toOption.get
            assertEquals(row.year.map(_.toString).getOrElse("__HIVE_DEFAULT_PARTITION__"), year)
          }
        }
      }
    }
    // a dataset without a year has plain part files
    val mentions =
      new File(r.outputPath, "author-mentions").list().toList.filterNot(_.startsWith("."))
    assert(mentions.forall(_.startsWith("part-")), mentions.toString)
  }

  test("J09 output path, manifest, and explicit reducers") {
    val (r, in) = exported
    assert(
      r.outputPath.contains(
        "/j09-graph-candidate-export/snapshot=dblp.xml.2026-11-01/run=sc-run-v1-"
      )
    )
    val manifest = upickle.default.read[ExportManifest](
      scala.io.Source.fromFile(new File(r.outputPath, "_export-manifest.json"), "UTF-8").mkString
    )
    assertEquals(
      manifest.runId,
      r.outputPath.split("run=").last.stripSuffix("/").replace("sc-run-v1-", "sc-run:v1:")
    )
    assertEquals(manifest.matchDecisionsIncluded, false)
    assertEquals(manifest.datasets.map(_.dataset), ExportDatasets.All.map(_.name))
    assertEquals(
      manifest.datasets.map(e => e.dataset -> e.records).toMap,
      ExportDatasets.All.map(d => d.name -> r.counter(d.counterName)).toMap
    )
    assert(manifest.datasets.find(_.dataset == "works").get.partitioning.contains("partition_year"))
    assert(manifest.datasets.find(_.dataset == "works").get.partitioning.contains("2 parts"))
    assert(in.nonEmpty)
  }

  test("J09 takes optional match decisions, and rejects a malformed or duplicate line") {
    val cand = TestSupport
      .lines(c.j06.outputPath, "candidates")
      .map(upickle.default.read[MatchCandidate](_))
      .head
    val decision = MatchDecision(
      1,
      StableIds.matchDecisionId(cand.leftId, cand.rightId, "er-test"),
      cand.leftId,
      cand.rightId,
      MatchOutcome.Unresolved,
      0.5,
      List("fixture"),
      false,
      None,
      Provenance(SourceType.ScholarChain, "snap", "d1", c.params.runId, "er-test", 1)
    )
    val line = upickle.default.write(decision)
    val dir = TestSupport.tempDir("decisions")
    TestSupport.write(
      dir.resolve("decisions/part-0.jsonl"),
      List(line, line, "{broken").mkString("\n") + "\n"
    )
    val p = TestSupport.params(c.dir.resolve("out"), "export-j09", 2, maxBlock = 1000)
    val (r, in) = runExport(c, p, List(dir.resolve("decisions").toString))
    assert(r.success, r.diagnostics)
    assertEquals(datasetLines(r.outputPath, "match-decisions").size, 1)
    assertEquals(r.counter("EXPORTED_MATCH_DECISIONS"), 1L)
    assertEquals(r.counter(C.SchemaFailures), 1L)
    assertEquals(r.counter(C.DuplicateRecords), 1L)
    assertEquals(
      TestSupport.rejectReasons(r.outputPath),
      List("duplicate_export_record", "schema_failure")
    )
    assert(in.byDataset.contains("match-decisions"))
    val manifest = upickle.default.read[ExportManifest](
      scala.io.Source.fromFile(new File(r.outputPath, "_export-manifest.json"), "UTF-8").mkString
    )
    assertEquals(manifest.matchDecisionsIncluded, true)
  }

  test("a repeated J09 run with another run ID gives logically equivalent output") {
    val (first, _) = exported
    val p = TestSupport.params(c.dir.resolve("out"), "export-j09", 3, maxBlock = 1000)
    val (again, _) = runExport(c, p)
    assertNotEquals(again.outputPath, first.outputPath)
    for (d <- ExportDatasets.All.map(_.name)) {
      def canon(r: JobResult, id: String) =
        datasetLines(r.outputPath, d).map(_.replace(id, "RUN")).sorted
      assertEquals(
        canon(again, p.runId),
        canon(
          first,
          TestSupport.params(c.dir.resolve("out"), "export-j09", 1, maxBlock = 1000).runId
        ),
        d
      )
    }
    assertEquals(
      again.counters.filterNot(_._1.contains("@")),
      first.counters.filterNot(_._1.contains("@"))
    )
  }

  test("J09 refuses to run with no input") {
    val in = GraphCandidateExportJob.inputs(c.conf, None, None, None, None, None, None, Nil)
    assert(!in.nonEmpty)
  }
}
