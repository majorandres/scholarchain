package org.scholarchain.spark

import org.apache.spark.sql.SparkSession
import org.scholarchain.core._
import upickle.default.{write, ReadWriter}

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, Paths}

/** The hand-checkable fixture graph (Phase 6, wave 1). It is built from core's records, written in
  * the J09 and ER wire formats, and read back through the real readers.
  *
  * Researchers R01 to R12 are resolved canonical researchers, `U1` is an unresolved mention (S2:
  * its node is its own mention ID). Source works and their authors, in author order. A name in
  * brackets is a mention of the researcher before it; a "ghost" has no ER assignment:
  *
  * {{{
  *   W01 2023  R01 R02 R03 ghost-mention        (the ghost is an integrity violation)
  *   W02 2024  R01 R02                          (R01-R02 repeats: 2023 and 2024)
  *   W03 2023  R03 R04                          (two source works: dblp W03 and openalex W3)
  *   W04 2024  R04 R05
  *   W05 2023  R06 R07 R08
  *   W06 2024  R09 R10                          (venue S404 is not in the venue table)
  *   W07 2023  R11                              (a solo paper: R11 is a singleton)
  *   W08 2024  R12 (mention a), R12 (mention b), R10   (a-b becomes a self-pair)
  *   W09 2024  R05 U1
  *   W10 none  R11 R03                          (no year: counted, in no window)
  *   GHOSTW    R01                              (no work record, no assignment)
  * }}}
  *
  * The expected values are in the specs, counted by hand from this table.
  */
object Fixture {

  val J09RunId: String = "sc-run:v1:" + ("a" * 64)
  val ErRunId: String = "sc-run:v1:" + ("b" * 64)
  val CacheSha: String = "e" * 64
  val Snapshot: String = "fixture.2026"

  def r(i: Int): String = f"dblp:homepages/r/R$i%02d"
  def mid(label: String): String = "sc-mention:v1:" + label
  val U1Mention: String = mid("U1-W09")
  val U1ErCanonical: String = "sc-researcher:v1:" + ("c" * 64)

  private def prov(dataset: SourceType, record: String, policy: String): Provenance =
    Provenance(dataset, Snapshot, record, J09RunId, policy, 1)

  /** `assigned = false` marks a mention the ER output does not hold. */
  final case class M(
      id: String,
      canon: String,
      name: String,
      assigned: Boolean = true,
      resolved: Boolean = true
  )

  /** A source work. `hasRecord = false`: J09 has no work record. `workAssigned = false`: the ER
    * output has no assignment for the work (the default is that it has one).
    */
  final case class SW(
      id: String,
      canonical: String,
      year: Option[Int],
      venue: String,
      hasRecord: Boolean,
      members: List[M],
      workAssigned: Boolean = true
  )

  def mem(i: Int, work: String): M =
    M(mid("R%02d-%s".format(i, work)), r(i), "Researcher %02d".format(i))

  val W: String => String = n => "dblp:conf/t/" + n

  val sourceWorks: List[SW] = List(
    SW(
      W("W01"),
      W("W01"),
      Some(2023),
      "openalex:S1",
      hasRecord = true,
      List(
        mem(1, "W01"),
        mem(2, "W01"),
        mem(3, "W01"),
        M(mid("GHOST-W01"), "", "Ghost", assigned = false)
      )
    ),
    SW(W("W02"), W("W02"), Some(2024), "openalex:S1", true, List(mem(1, "W02"), mem(2, "W02"))),
    SW(W("W03"), W("W03"), Some(2023), "openalex:S2", true, List(mem(3, "W03"), mem(4, "W03"))),
    SW("openalex:W3", W("W03"), Some(2023), "openalex:S2", true, List(mem(3, "W3"), mem(4, "W3"))),
    SW(W("W04"), W("W04"), Some(2024), "openalex:S2", true, List(mem(4, "W04"), mem(5, "W04"))),
    SW(
      W("W05"),
      W("W05"),
      Some(2023),
      "openalex:S1",
      true,
      List(mem(6, "W05"), mem(7, "W05"), mem(8, "W05"))
    ),
    SW(W("W06"), W("W06"), Some(2024), "openalex:S404", true, List(mem(9, "W06"), mem(10, "W06"))),
    SW(W("W07"), W("W07"), Some(2023), "openalex:S1", true, List(mem(11, "W07"))),
    SW(
      W("W08"),
      W("W08"),
      Some(2024),
      "openalex:S2",
      true,
      List(
        M(mid("R12a-W08"), r(12), "Rae Twelve"),
        M(mid("R12b-W08"), r(12), "R. Twelve"),
        mem(10, "W08")
      )
    ),
    SW(
      W("W09"),
      W("W09"),
      Some(2024),
      "openalex:S1",
      true,
      List(mem(5, "W09"), M(U1Mention, "", "Una Unresolved", resolved = false))
    ),
    SW(W("W10"), W("W10"), None, "openalex:S1", true, List(mem(11, "W10"), mem(3, "W10"))),
    SW(
      W("GHOSTW"),
      W("GHOSTW"),
      Some(2024),
      "openalex:S1",
      false,
      List(mem(1, "GHOSTW")),
      workAssigned = false
    )
  )

  // ---- derived record lists ---------------------------------------------------------------

  private def workProv(w: SW): Provenance =
    prov(SourceType.Dblp, w.id, "hadoop-j01-dblp-extract-v1")

  def worksOf(sws: List[SW]): List[WorkRecord] = sws.filter(_.hasRecord).map { w =>
    WorkRecord(1, w.id, "Title of " + w.id, w.year, Some(w.venue), "article", Nil, workProv(w))
  }

  def authorMentionsOf(sws: List[SW]): List[AuthorMention] = for {
    w <- sws
    (m, i) <- w.members.zipWithIndex
  } yield AuthorMention(1, m.id, w.id, i, m.name, m.name.toLowerCase, Nil, None, workProv(w))

  def authorPapersOf(sws: List[SW]): List[AuthorPaperRecord] = for {
    w <- sws
    (m, i) <- w.members.zipWithIndex
  } yield AuthorPaperRecord(
    1,
    m.id,
    w.id,
    i,
    w.members.size,
    w.year,
    Some(w.venue),
    m.name.toLowerCase,
    prov(SourceType.Dblp, w.id, "hadoop-j07-publication-team-v1")
  )

  val works: List[WorkRecord] = worksOf(sourceWorks)
  val authorMentions: List[AuthorMention] = authorMentionsOf(sourceWorks)
  val authorPapers: List[AuthorPaperRecord] = authorPapersOf(sourceWorks)

  private def pair(w: SW, a: M, b: M, pa: Int, pb: Int): CoauthorPairCandidate =
    CoauthorPairCandidate(
      1,
      a.id,
      b.id,
      w.id,
      w.year,
      pa,
      pb,
      prov(SourceType.Dblp, w.id, "hadoop-j08-coauthor-pair-expansion-v1")
    )

  /** The pairs of the members that have an assignment, for the works whose source team has at most
    * `maxTeamSize` members: Hadoop makes no pair for a larger team.
    */
  def pairsOf(sws: List[SW], maxTeamSize: Int): List[CoauthorPairCandidate] = for {
    w <- sws
    if w.members.size <= maxTeamSize
    indexed = w.members.zipWithIndex.filter(_._1.assigned)
    (a, i) <- indexed
    (b, j) <- indexed
    if i < j
  } yield pair(w, a, b, i, j)

  /** All pairs of the members that have an assignment, plus the ghost's pair with its first
    * co-author in W01.
    */
  val pairCandidates: List[CoauthorPairCandidate] = {
    val w01 = sourceWorks.head
    pairsOf(sourceWorks, Int.MaxValue) :+ pair(w01, w01.members(3), w01.members.head, 3, 0)
  }

  val researcherRecords: List[CanonicalResearcher] = (1 to 11).toList.map { i =>
    CanonicalResearcher(
      1,
      r(i),
      "Researcher %02d".format(i),
      List(r(i)),
      List("Researcher %02d".format(i)),
      prov(SourceType.Dblp, r(i), "hadoop-j01-dblp-extract-v1")
    )
  }

  private def p(ds: SourceType, id: String): Provenance =
    prov(ds, id, "hadoop-j02-source-normalize-v1")
  val venues: List[Venue] = List(
    Venue(1, "openalex:S1", "Venue One", "journal-or-conference", p(SourceType.OpenAlex, "S1")),
    Venue(1, "openalex:S2", "Venue Two", "journal-or-conference", p(SourceType.OpenAlex, "S2"))
  )
  val topics: List[Topic] = List(
    Topic(1, "openalex:T1", "Topic One", p(SourceType.OpenAlex, "T1")),
    Topic(1, "openalex:T2", "Topic Two", p(SourceType.OpenAlex, "T2"))
  )
  val institutions: List[Institution] = List(
    Institution(1, "openalex:I1", "Institute One", Some("US"), p(SourceType.OpenAlex, "I1")),
    Institution(1, "openalex:I2", "Institute Two", None, p(SourceType.OpenAlex, "I2"))
  )
  val workTopicLinks: List[WorkTopicLink] = List(
    ("W01", "T1"),
    ("W01", "T2"),
    ("W02", "T1"),
    ("W03", "T1"),
    ("W3", "T1"),
    ("W02", "T9")
  ).map { case (w, t) =>
    val wid = if (w == "W3") "openalex:W3" else W(w)
    WorkTopicLink(1, wid, "openalex:" + t, Some(0.5), p(SourceType.OpenAlex, w))
  }
  val affiliationLinks: List[AffiliationLink] = List(
    AffiliationLink(1, mid("R01-W01"), Some(W("W01")), "openalex:I1", p(SourceType.Dblp, "a1")),
    AffiliationLink(1, mid("R01-W02"), Some(W("W02")), "openalex:I1", p(SourceType.Dblp, "a2")),
    AffiliationLink(1, r(2), None, "openalex:I2", p(SourceType.Orcid, "a3")),
    AffiliationLink(1, mid("R05-W04"), Some(W("W04")), "openalex:I9", p(SourceType.Dblp, "a4"))
  )

  /** ER assignments of the main fixture. */
  def assignments: List[EntityAssignment] = assignmentsOf(sourceWorks)

  /** ER assignments: one per assigned mention and per source work that has `workAssigned`. */
  def assignmentsOf(sws: List[SW]): List[EntityAssignment] = {
    val assigned = sws.flatMap(_.members).filter(_.assigned)
    val perCanon = assigned.groupBy(m => if (m.resolved) m.canon else m.id).mapValues(_.size)
    val mentionRows = assigned.map { m =>
      val key = if (m.resolved) m.canon else m.id
      val path =
        if (!m.resolved) MatchPath.Singleton
        else if (m.canon == r(12)) MatchPath.Probabilistic
        else MatchPath.ExactId
      EntityAssignment(
        1,
        m.id,
        if (m.resolved) m.canon else U1ErCanonical,
        path,
        perCanon(key),
        Nil,
        Nil,
        "er-policy-v2",
        Provenance(SourceType.Dblp, Snapshot, m.id, ErRunId, "er-policy-v2", 1)
      )
    }
    val byCanon = sws.filter(_.workAssigned).groupBy(_.canonical).mapValues(_.size)
    val workRows = sws.filter(_.workAssigned).map { w =>
      EntityAssignment(
        1,
        w.id,
        w.canonical,
        if (byCanon(w.canonical) > 1) MatchPath.ExactId else MatchPath.Singleton,
        byCanon(w.canonical),
        Nil,
        Nil,
        "er-policy-v2",
        Provenance(SourceType.Dblp, Snapshot, w.id, ErRunId, "er-policy-v2", 1)
      )
    }
    mentionRows ++ workRows
  }

  // ---- writers ----------------------------------------------------------------------------

  private def put(file: Path, lines: Seq[String]): Unit = {
    Files.createDirectories(file.getParent)
    val text = if (lines.isEmpty) "" else lines.mkString("\n") + "\n"
    Files.write(file, text.getBytes(StandardCharsets.UTF_8))
  }

  private def dataset[A: ReadWriter](base: Path, name: String, rows: Seq[A]): Unit =
    put(base.resolve(name).resolve("part-r-00000.json"), rows.map(x => write(x)))

  private def partitioned[A: ReadWriter](
      base: Path,
      name: String,
      rows: Seq[A],
      year: A => Option[Int]
  ): Unit =
    if (rows.isEmpty) dataset(base, name, rows)
    else
      rows.groupBy(x => year(x).map(_.toString).getOrElse("unknown")).foreach { case (y, rs) =>
        put(
          base.resolve(name).resolve("partition_year=" + y).resolve("part-r-00000.json"),
          rs.map(x => write(x))
        )
      }

  /** Every J09 dataset and the ER assignments of one fixture. */
  final case class Parts(
      works: List[WorkRecord],
      authorMentions: List[AuthorMention],
      authorPapers: List[AuthorPaperRecord],
      pairs: List[CoauthorPairCandidate],
      oversizePairs: List[CoauthorPairCandidate],
      researchers: List[CanonicalResearcher],
      venues: List[Venue],
      topics: List[Topic],
      institutions: List[Institution],
      workTopicLinks: List[WorkTopicLink],
      affiliationLinks: List[AffiliationLink],
      assignments: List[EntityAssignment]
  )

  /** The main fixture. The oversize output exists but holds one pair, which the default run must
    * not read.
    */
  def mainParts: Parts = Parts(
    works,
    authorMentions,
    authorPapers,
    pairCandidates,
    List(
      pairCandidates.head.copy(
        researcherA = mid("R01-W01"),
        researcherB = mid("R06-W05"),
        workId = W("W01")
      )
    ),
    researcherRecords,
    venues,
    topics,
    institutions,
    workTopicLinks,
    affiliationLinks,
    assignments
  )

  /** Writes a J09 directory and an ER directory under `root`. Returns (j09Dir, erDir). */
  def writeInputs(
      root: Path,
      erAssignments: List[EntityAssignment] = assignments,
      cacheSha: String = CacheSha
  ): (String, String) = writeParts(root, mainParts.copy(assignments = erAssignments), cacheSha)

  def writeParts(root: Path, parts: Parts, cacheSha: String = CacheSha): (String, String) = {
    val j = root.resolve("j09")
    val e = root.resolve("er")
    partitioned[WorkRecord](j, "works", parts.works, _.year)
    dataset(j, "author-mentions", parts.authorMentions)
    partitioned[AuthorPaperRecord](j, "author-papers", parts.authorPapers, _.year)
    partitioned[CoauthorPairCandidate](j, "coauthor-pair-candidates", parts.pairs, _.year)
    partitioned[CoauthorPairCandidate](
      j,
      "coauthor-pair-candidates-oversize",
      parts.oversizePairs,
      _.year
    )
    dataset(j, "researchers", parts.researchers)
    dataset(j, "venues", parts.venues)
    dataset(j, "institutions", parts.institutions)
    dataset(j, "topics", parts.topics)
    dataset(j, "work-topic-links", parts.workTopicLinks)
    dataset(j, "affiliation-links", parts.affiliationLinks)
    // the datasets list is what Inputs.load reads: one entry per dataset, with its record count
    val counts = List(
      "works" -> parts.works.size,
      "author-mentions" -> parts.authorMentions.size,
      "author-papers" -> parts.authorPapers.size,
      "coauthor-pair-candidates" -> parts.pairs.size,
      "coauthor-pair-candidates-oversize" -> parts.oversizePairs.size,
      "researchers" -> parts.researchers.size,
      "venues" -> parts.venues.size,
      "institutions" -> parts.institutions.size,
      "topics" -> parts.topics.size,
      "work-topic-links" -> parts.workTopicLinks.size,
      "affiliation-links" -> parts.affiliationLinks.size
    )
    val entries = counts
      .map { case (n, c) =>
        """{"dataset":"""" + n + """","directory":"""" + n + """","records":""" + c + "}"
      }
      .mkString(",")
    put(
      j.resolve("_export-manifest.json"),
      List(
        """{"schemaVersion":1,"runId":"""" + J09RunId + """","snapshot":"fixture","datasets":[""" +
          entries + "]}"
      )
    )
    dataset(e, "assignments", parts.assignments)
    put(
      e.resolve("summary.json"),
      List(
        """{"policyVersion":"er-policy-v2","runId":"""" + ErRunId +
          """","adjudicationCache":{"used":true,"path":"cache.jsonl","sha256":"""" + cacheSha + """"}}"""
      )
    )
    (j.toString, e.toString)
  }

  def tempDir(prefix: String): Path =
    Files.createTempDirectory(Paths.get(sys.props("java.io.tmpdir")), prefix)
}

/** The S1 identities that tests with no real input directory use. */
object TestIds {
  val identity: InputIdentity = InputIdentity(
    "j09",
    "sc-run:v1:" + ("1" * 64),
    "sha256:" + ("2" * 64),
    "er",
    "sc-run:v1:" + ("3" * 64),
    "er-policy-v2",
    "4" * 64,
    "cache.jsonl",
    "test-snapshot"
  )
}

/** One local Spark session for all specs of the forked test JVM. */
object SparkTest {

  /** The command line of the test session: the real entry point's own arguments, with a checkpoint
    * interval that differs from the configured 5, so a regression of the main path to a literal or
    * to the configured value is visible in the session (S2, N4).
    */
  val sessionArgs: Map[String, String] =
    Map("master" -> "local[2]", "shuffle-partitions" -> "2", "checkpoint-interval" -> "7")

  /** Local settings of the test session, passed as the `extra` of the real session builder. */
  private val localConf: Map[String, String] = Map(
    "spark.ui.enabled" -> "false",
    "spark.default.parallelism" -> "2",
    // fixture-sized data: plan compilation, not data, is the cost, so keep the plans cheap
    "spark.sql.adaptive.enabled" -> "false",
    "spark.sql.codegen.wholeStage" -> "false",
    // wave 2: the jobs run many small joins. Broadcast joins start one extra Spark job each (and
    // can nest), which dominates the time on fixture data, so the test session turns them off.
    // The window table is still broadcast by an explicit hint, and production keeps the default.
    "spark.sql.autoBroadcastJoinThreshold" -> "-1",
    // the status store keeps the plan text of every query; the iterative jobs run thousands
    "spark.sql.ui.retainedExecutions" -> "3",
    "spark.ui.retainedJobs" -> "10",
    "spark.ui.retainedStages" -> "10"
  )

  /** The launch settings and the session, both made by `Main.start`, the function that `Main.main`
    * calls (S2, N4).
    */
  private lazy val started: (Main.Launch, SparkSession) =
    Main.start(sessionArgs, fullConfig, l => Main.openSession(sessionArgs, l, localConf))

  def launch: Main.Launch = started._1

  /** The full versioned configuration (valid), for tests of the launch path. */
  def full: ScholarChainConfig = fullConfig

  lazy val spark: SparkSession = {
    val s = started._2
    s.sparkContext.setLogLevel("ERROR")
    s
  }

  private val fullEnv: Map[String, String] = Map(
    "SCHOLARCHAIN_AWS_REGION" -> "test-region-1",
    "SCHOLARCHAIN_BUCKET_RAW" -> "test-raw-bucket",
    "SCHOLARCHAIN_BUCKET_CURATED" -> "test-curated-bucket",
    "SCHOLARCHAIN_BUCKET_GRAPH" -> "test-graph-bucket",
    "SCHOLARCHAIN_BUCKET_RAG" -> "test-rag-bucket",
    "SCHOLARCHAIN_BUCKET_ARTIFACTS" -> "test-artifacts-bucket",
    "SCHOLARCHAIN_BUCKET_LOGS" -> "test-logs-bucket",
    "SCHOLARCHAIN_BUCKET_REPORTS" -> "test-reports-bucket",
    "SCHOLARCHAIN_VECTOR_BUCKET" -> "test-vector-bucket",
    "SCHOLARCHAIN_TABLE_PREFIX" -> "test-prefix",
    "SCHOLARCHAIN_NEPTUNE_ENDPOINT" -> "neptune.test.invalid",
    "SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN" -> "arn:aws:iam::000000000000:role/test-neptune-load",
    "SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID" -> "test-synthesis-model",
    "SCHOLARCHAIN_ANTHROPIC_SECRET_ID" -> "test/anthropic-secret-id",
    "SCHOLARCHAIN_EMBEDDING_MODEL_ID" -> "test-embedding-model",
    "SCHOLARCHAIN_EMBEDDING_DIMENSION" -> "8",
    "SCHOLARCHAIN_VOYAGE_SECRET_ID" -> "test/voyage-secret-id"
  )

  private lazy val fullConfig: ScholarChainConfig =
    ConfigLoader.load(fullEnv) match {
      case Right(c) => c
      case Left(es) => throw new IllegalStateException(es.mkString("; "))
    }

  /** The Spark section of the real versioned configuration, with a test checkpoint directory. */
  def sparkConfig(checkpointDir: String): SparkConfig =
    fullConfig.spark.copy(checkpointDir = checkpointDir)

  /** `hadoop.maxTeamSize` of the real versioned configuration (the cap that left pairs out). */
  def maxTeamSize: Int = fullConfig.hadoop.maxTeamSize

  /** The job parameters of the versioned configuration. */
  def jobParams(includeOversizePairs: Boolean = false): JobParams =
    JobParams.fromConfig(fullConfig.spark, fullConfig.hadoop.maxTeamSize, includeOversizePairs)

  /** The fixture run: inputs written to a temp directory, the pipeline run (not written). */
  final case class FixtureRun(
      root: Path,
      j09: String,
      er: String,
      ctx: RunContext,
      in: SparkInputs,
      result: PipelineResult
  )

  def runFixture(
      params: JobParams = jobParams(),
      erAssignments: List[EntityAssignment] = Fixture.assignments
  ): FixtureRun =
    runParts(Fixture.mainParts.copy(assignments = erAssignments), params)

  /** Inputs written and read back, with the context, but no job run yet. */
  final case class Loaded(root: Path, j09: String, er: String, ctx: RunContext, in: SparkInputs)

  /** Writes `parts` to a temp directory and reads them back. `afterWrite(root)` may change the
    * written files (it gets the root, with `j09/` and `er/` below it) before they are read.
    */
  def loadParts(
      parts: Fixture.Parts,
      params: JobParams = jobParams(),
      cfgTweak: SparkConfig => SparkConfig = identity,
      afterWrite: Path => Unit = _ => ()
  ): Loaded = {
    val root = Fixture.tempDir("sc-fixture-")
    val (j09, er) = Fixture.writeParts(root, parts)
    afterWrite(root)
    val cfg = cfgTweak(sparkConfig(root.resolve("checkpoints").toString))
    val ident = Inputs.identity(spark, j09, er)
    val ctx = RunContext.create(ident, cfg, params)
    Loaded(root, j09, er, ctx, Inputs.load(spark, j09, er, params))
  }

  /** Runs the pipeline on any fixture: `parts` are written to a temp directory and read back. */
  def runParts(
      parts: Fixture.Parts,
      params: JobParams = jobParams(),
      cfgTweak: SparkConfig => SparkConfig = identity
  ): FixtureRun = {
    val l = loadParts(parts, params, cfgTweak)
    FixtureRun(l.root, l.j09, l.er, l.ctx, l.in, Pipeline.run(spark, l.in, l.ctx))
  }

  /** The default fixture run, shared by the specs. */
  lazy val default: FixtureRun = runFixture()
}
