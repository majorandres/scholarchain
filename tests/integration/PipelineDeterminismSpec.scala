package org.scholarchain.tests

import java.nio.file.{Files, Path, Paths}
import org.scholarchain.core.SourceType
import org.scholarchain.hadoop.{
  CoauthorPairExpansionJob,
  C,
  DblpExtractJob,
  ExactIdentifierIndexJob,
  ExactIdentifierJoinJob,
  JobResult,
  PublicationTeamJob,
  SourceNormalizeJob
}
import org.scholarchain.tests.AdvSupport.*
import java.io.File

/** Requirement ADV-8 (phase-04 spec gate, wave 2): determinism. The Hadoop stage (J01, J02, J03,
  * J04, J07, J08) over the repository samples plus an adversarial DBLP file is run three times: two
  * run IDs, and a third run with a different reducer count, reversed input order and a reversed
  * record order inside the adversarial file. With the run ID masked and the lines sorted, every
  * output directory (including every `rejects/<reason>/`) and every counter is equal.
  */
class PipelineDeterminismSpec extends SerialSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(1800, "s")

  private lazy val repoRoot: Path = {
    var p = Paths.get(System.getProperty("user.dir")).toAbsolutePath
    while (p != null && !Files.isDirectory(p.resolve("datasets").resolve("samples")))
      p = p.getParent
    require(p != null, "repository root with datasets/samples not found")
    p
  }

  private def sample(rel: String): String =
    repoRoot.resolve("datasets").resolve("samples").resolve(rel).toString

  private def au(name: String, orcid: Option[String] = None): String =
    "<author" + orcid.map(o => " orcid=\"" + o + "\"").getOrElse("") + ">" + name + "</author>"

  private def paper(
      key: String,
      mdate: String,
      title: String,
      authors: String,
      ee: String = ""
  ): String =
    "<inproceedings mdate=\"" + mdate + "\" key=\"" + key + "\">" + authors + "<title>" + title +
      "</title><booktitle>DET</booktitle><year>2021</year>" + ee + "</inproceedings>"

  /** Adversarial records: duplicate, conflict, malformed, unicode, shared DOI and ORCID, a team
    * above the default cap of 50, and a common name.
    */
  private val adversarial: List[String] = List(
    paper("conf/det/Dup", "2024-01-01", "Duplicate", au("D One") + au("D Two")),
    paper("conf/det/Dup", "2024-01-01", "Duplicate", au("D One") + au("D Two")),
    paper("conf/det/Conf", "2023-01-01", "Conflict old", au("C One")),
    paper("conf/det/Conf", "2024-05-05", "Conflict new", au("C One")),
    "<article mdate=\"2024-01-01\" key=\"journals/det/Broken\"><title>never closed</article>",
    paper(
      "conf/det/Uni",
      "2024-01-01",
      "Caf&eacute; &#x5F20;",
      au("M&uuml;ller") + au("Mu&#x308;ller")
    ),
    paper(
      "conf/det/DoiA",
      "2024-01-01",
      "Doi A",
      au("Wei Wang 0001", Some("0000-0002-1825-0097")),
      "<ee>https://doi.org/10.4242/Det</ee>"
    ),
    paper(
      "conf/det/DoiB",
      "2024-01-01",
      "Doi B",
      au("Wei Wang 0002", Some("0000-0002-1825-0097")),
      "<ee>https://doi.org/10.4242/det</ee>"
    ),
    paper(
      "conf/det/Big70",
      "2024-01-01",
      "Seventy authors",
      (0 until 70).map(i => au(if (i % 7 == 0) "Wei Wang" else "Big " + f"$i%03d")).mkString
    )
  )

  /** P4-13 item 12: the conflict and duplicate reject directories of J01 and J02 used to be left
    * out because their lines carried a content hash of a payload that included the run ID, and
    * `j08/team-stats` because its rows carried a Hadoop local task ID (defect ADV-8.10). Both were
    * fixed in hadoop wave 2. All of them are now compared in ADV-8.02 (two run IDs) and, except for
    * the one directory below, in ADV-8.04.
    *
    * Left out of ADV-8.04 only: `j08/team-stats` holds one row per J08 map task, and J08 has one
    * map task per J07 part file, so with another reducer count (3 instead of 2) the number of rows
    * and the totals in each row differ (observed: 2 rows with teams 21 and 26 against 3 rows with
    * teams 19, 13 and 15, and `sourceRecordId` `team-stats:part-r-00000.gz@0` ..`-00002`). Its
    * logical content (totals and maxima) is compared across reducer counts by ADV-8.11.
    */
  private val ReducerCountDependent: Set[String] = Set("j08/team-stats")

  private def outputs(
      c: ChainAll,
      acrossReducerCounts: Boolean = false
  ): Map[String, List[String]] = {
    val jobs = List(
      "j01" -> c.j01,
      "j02" -> c.j02,
      "j03" -> c.j03,
      "j04" -> c.j04,
      "j07" -> c.j07,
      "j08" -> c.j08
    )
    jobs
      .flatMap { case (n, r) =>
        dirs(r).map(d => (n + "/" + d) -> masked(r, c.runId, d))
      }
      .toMap
      .filter { case (k, _) => !acrossReducerCounts || !ReducerCountDependent.contains(k) }
  }

  private def counters(c: ChainAll): Map[String, Map[String, Long]] =
    List(
      "j01" -> c.j01,
      "j02" -> c.j02,
      "j03" -> c.j03,
      "j04" -> c.j04,
      "j07" -> c.j07,
      "j08" -> c.j08
    ).map { case (n, r) => n -> r.counters.filterNot(_._1.contains("@")) }.toMap

  final case class ChainAll(
      j01: JobResult,
      j02: JobResult,
      j03: JobResult,
      j04: JobResult,
      j07: JobResult,
      j08: JobResult,
      runId: String
  )

  private def existing(r: JobResult, ds: String*): List[String] =
    ds.filter(d => new File(r.outputPath, d).isDirectory).map(r.outputPath + _).toList

  private def run(label: String, attempt: Int, reducers: Int, reversed: Boolean): ChainAll = {
    val dir = tempDir("det-" + label)
    val advRecords = if (reversed) adversarial.reverse else adversarial
    val adv = writeLatin1(dir.resolve("in").resolve("adv.xml"), dblpDocument(advRecords*)).toString
    // P4-3: one explicit label per input (manifest labels for the samples, a test label for adv)
    val dblpInputs0 = List(
      sample("dblp/dblp_real_sample.xml") -> DblpRealSampleLabel,
      sample("dblp/dblp_synthetic_sample.xml") -> DblpSyntheticSampleLabel,
      adv -> DblpFixtureLabel
    )
    val dblpInputs = if (reversed) dblpInputs0.reverse else dblpInputs0
    val p = params(dir, "det", attempt, reducers = reducers)
    val conf = localConf(dir)
    val j01 = ok(
      DblpExtractJob.run(
        conf,
        p,
        dblpInputs.map(_._1),
        inputLabels = dblpInputs.map(_._2)
      )
    )
    val j02 = ok(
      SourceNormalizeJob.run(
        conf,
        p,
        Map(
          SourceType.OpenAlex -> List(sample("openalex/works_sample.jsonl")),
          SourceType.Crossref -> List(sample("crossref/works_sample.jsonl")),
          SourceType.Orcid -> List(sample("orcid/records_sample.jsonl"))
        )
      )
    )
    def both(ds: String*) = (existing(j01, ds*) ++ existing(j02, ds*)).sorted
    val w = if (reversed) both("works").reverse else both("works")
    val j03 = ok(
      ExactIdentifierIndexJob.run(conf, p, w, both("author-mentions"), both("researchers"))
    )
    val j04 = ok(ExactIdentifierJoinJob.run(conf, p, List(j03.outputPath + "identifier-index")))
    val j07 = ok(PublicationTeamJob.run(conf, p, w, both("author-mentions")))
    val j08 = ok(CoauthorPairExpansionJob.run(conf, p, List(j07.outputPath + "publication-teams")))
    ChainAll(j01, j02, j03, j04, j07, j08, p.runId)
  }

  private lazy val a = run("a", 1, 2, reversed = false)
  private lazy val b = run("b", 2, 2, reversed = false)
  private lazy val c = run("c", 3, 3, reversed = true)

  test("ADV-8.01 the three runs have three different run IDs") {
    assertEquals(Set(a.runId, b.runId, c.runId).size, 3)
  }

  test("ADV-8.02 same input, two run IDs: every output directory is equal with the run ID masked") {
    val oa = outputs(a)
    val ob = outputs(b)
    assertEquals(ob.keySet, oa.keySet)
    oa.keys.toList.sorted.foreach(k => assertEquals(ob(k), oa(k), k))
    assert(oa.size > 20, "expected many output directories, got " + oa.size)
    // P4-13 item 12: nothing is excluded any more
    List(
      "j01/rejects/conflicting_record",
      "j01/rejects/duplicate_record",
      "j08/team-stats"
    ).foreach(k => assert(oa.get(k).exists(_.nonEmpty), k + " must be compared, not skipped"))
  }

  test("ADV-8.03 same input, two run IDs: every counter is equal") {
    assertEquals(counters(b), counters(a))
  }

  test("ADV-8.04 other reducer count and reversed input and record order: same logical output") {
    val oa = outputs(a, acrossReducerCounts = true)
    val oc = outputs(c, acrossReducerCounts = true)
    assertEquals(oc.keySet, oa.keySet)
    // P4-13 item 12: the reject directories whose content hash once included the run ID
    List("j01/rejects/conflicting_record", "j01/rejects/duplicate_record").foreach { k =>
      assert(oa.contains(k) && oa(k).nonEmpty, k + " must be compared, not skipped")
    }
    oa.keys.toList.sorted.foreach(k => assertEquals(oc(k), oa(k), k))
  }

  test("ADV-8.05 other reducer count and reversed order: every counter is equal") {
    assertEquals(counters(c), counters(a))
  }

  test("ADV-8.06 a run ID never appears in another run's output") {
    val all = for {
      (n, r) <- List("j01" -> a.j01, "j03" -> a.j03, "j07" -> a.j07, "j08" -> a.j08)
      d <- dirs(r)
      l <- lines(r, d)
    } yield l
    assert(all.nonEmpty)
    assert(all.forall(l => !l.contains(b.runId) && !l.contains(c.runId)))
    assert(all.exists(_.contains(a.runId)), "provenance carries this run's ID")
  }

  private val TaskId = "task_local[0-9]+_[0-9]+_m_[0-9]+".r

  private def statsRows(r: ChainAll): List[ujson.Value] =
    lines(r.j08, "team-stats").map(ujson.read(_))

  test(
    "ADV-8.09 team-stats: same input and configuration give the same rows once task IDs are masked"
  ) {
    def canon(r: ChainAll) =
      masked(r.j08, r.runId, "team-stats").map(l => TaskId.replaceAllIn(l, "TASK")).sorted
    assertEquals(canon(b), canon(a))
  }

  test("ADV-8.11 team-stats: totals and maxima are equal for another reducer count and order") {
    def total(r: ChainAll, f: String) = statsRows(r).map(_(f).num.toLong).sum
    def top(r: ChainAll, f: String) = statsRows(r).map(_(f).num.toLong).max
    List("teams", "pairsEmitted", "oversizeTeams", "oversizePairs").foreach { f =>
      assertEquals(total(c, f), total(a, f), f)
    }
    List("largestTeamSize", "largestPairExpansion").foreach { f =>
      assertEquals(top(c, f), top(a, f), f)
    }
  }

  test(
    "ADV-8.10 team-stats rows are identical across identical runs without masking task IDs"
  ) {
    assertEquals(masked(b.j08, b.runId, "team-stats"), masked(a.j08, a.runId, "team-stats"))
  }

  test("ADV-8.07 the adversarial file produced what it was built to produce") {
    assertEquals(a.j01.counter(C.DuplicateRecords), 1L)
    assertEquals(a.j01.counter(C.ConflictRecords), 1L) // Conf
    assert(rejectReasons(a.j01).contains("malformed_xml"))
    assertEquals(a.j07.counter(C.OversizeAuthorTeams), 1L) // the 70-author paper, cap 50
    assertEquals(a.j08.counter(C.OversizeTeams), 1L)
    assertEquals(a.j08.counter(C.OversizePairs), 70L * 69L / 2L)
    // the newer mdate wins in every run
    List(a, b, c).foreach { r =>
      val w = lines(r.j01, "works").map(ujson.read(_)).find(_("workId").str == "dblp:conf/det/Conf")
      assertEquals(w.map(_("title").str), Some("Conflict new"))
    }
  }

  test(
    "ADV-8.08 the kept version of a same-mdate conflict, and the conflict reject text, do not depend on the run ID"
  ) {
    // The version string of a source record once included the run ID through the provenance in its
    // payload, so two runs could keep different versions (fixed in hadoop wave 2).
    val ties = 24
    val recs = (1 to ties).flatMap { i =>
      List(
        paper("conf/tie/T" + i, "2024-01-01", "Version A " + i, au("T " + i)),
        paper("conf/tie/T" + i, "2024-01-01", "Version B " + i, au("T " + i))
      )
    }.toList ++ adversarial
    def go(attempt: Int): (JobResult, String) = {
      val dir = tempDir("det-tie-" + attempt)
      val f = writeLatin1(dir.resolve("in").resolve("t.xml"), dblpDocument(recs*)).toString
      val p = params(dir, "det-tie", attempt)
      (
        ok(DblpExtractJob.run(localConf(dir), p, List(f), inputLabels = List(DblpFixtureLabel))),
        p.runId
      )
    }
    val runs = (1 to 3).map(go)
    val (first, firstId) = runs.head
    runs.tail.foreach { case (r, id) =>
      assertNotEquals(id, firstId)
      assertEquals(
        masked(r, id, "works"),
        masked(first, firstId, "works"),
        "works differ between run IDs"
      )
      List("rejects/conflicting_record", "rejects/duplicate_record").foreach { d =>
        assertEquals(masked(r, id, d), masked(first, firstId, d), d + " differ between run IDs")
      }
    }
  }
}
