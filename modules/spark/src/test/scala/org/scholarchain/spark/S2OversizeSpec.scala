package org.scholarchain.spark

import org.apache.spark.sql.functions.col
import org.apache.spark.sql.{DataFrame, Row}

/** Repair-02, wave S2, item 1 (N1, P6-13): a canonical work is oversize only when every source work
  * it merges has more than `maxTeamSize` distinct author positions, which is what Hadoop J07 and
  * J08 cap. The cap is 3 here. The fixture is [[MiniFixtures.mergedWorks]]; every expected value
  * below was counted by hand from its table before the code was written.
  *
  * Works (all 2024), team size = distinct researcher nodes of the canonical work:
  *   - M1 = M1a {R01 R02 R03} + M1b {R01 R04 R05}: sources of 3 positions each, so Hadoop made 6
  *     pairs. 5 nodes. NOT oversize, and its pairs count in C_r.
  *   - Z1 = Z1a {R06 R07 R08 R09} + Z1b {R06 R07 R08 R10}: sources of 4 positions each, no pair. 5
  *     nodes. Oversize.
  *   - D1 = one source {R11, R12a, R12b, R01}: 4 positions, 3 nodes. No pair. Oversize (positions).
  *
  * Edges: R01-R02, R01-R03, R02-R03, R01-R04, R01-R05, R04-R05, each with one joint paper. So R01
  * has C = 4, R02 to R05 have C = 2, and R06 to R12 are singletons. The windows 2024 and all hold
  * the same rows; 2023 holds none.
  */
class S2OversizeSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(10, "min")

  private val spark = SparkTest.spark

  private lazy val run =
    SparkTest.runParts(MiniFixtures.mergedParts, SparkTest.jobParams().copy(maxTeamSize = 3))

  private lazy val mismatch =
    SparkTest.runParts(MiniFixtures.capMismatchParts, SparkTest.jobParams().copy(maxTeamSize = 3))

  private def r(i: Int): String = Fixture.r(i)
  private def rows(df: DataFrame): List[Row] = df.collect().toList // fixture-sized

  private case class Mx(p: Long, c: Long, t: Long, a: Double, m: Long, w: Long, os: Long)

  private def metricsOf(window: String): Map[String, Mx] =
    rows(run.result.metrics.filter(col("window") === window)).map { x =>
      x.getAs[String]("nodeId") -> Mx(
        x.getAs[Long]("publicationCount"),
        x.getAs[Long]("distinctCoauthorCount"),
        x.getAs[Long]("totalCoauthorOccurrences"),
        x.getAs[Double]("averageCoauthorsPerPaper"),
        x.getAs[Long]("maxCoauthorsOnOnePaper"),
        x.getAs[Long]("weightedDegree"),
        x.getAs[Long]("oversizeWorkCount")
      )
    }.toMap

  // By hand. M1 has 5 nodes, so each of its authors has 4 coauthors on it (T 4, M 4, A 4.0).
  // R01 is also in D1 (3 nodes, 2 coauthors): P 2, T 4 + 2 = 6, A 3.0, M 4, C 4 (R02 to R05), W 4,
  // oversize 1 (D1 only; M1 is not oversize). R02 to R05: P 1, T 4, A 4.0, M 4, C 2, W 2, oversize 0
  // (the old code said 1, because it counted 5 nodes against the cap). R06 to R10 are in Z1 only:
  // P 1, T 4, A 4.0, M 4, C 0, W 0, oversize 1. R11 and R12 are in D1 only: P 1, T 2, A 2.0, M 2,
  // C 0, W 0, oversize 1 (the old code said 0: 3 nodes is not above 3).
  private val expected: Map[String, Mx] =
    Map(r(1) -> Mx(2, 4, 6, 3.0, 4, 4, 1)) ++
      (2 to 5).map(i => r(i) -> Mx(1, 2, 4, 4.0, 4, 2, 0)) ++
      (6 to 10).map(i => r(i) -> Mx(1, 0, 4, 4.0, 4, 0, 1)) ++
      (11 to 12).map(i => r(i) -> Mx(1, 0, 2, 2.0, 2, 0, 1))

  test("N1: a work merged from two sources of at most 3 authors is not oversize, by hand") {
    val ws = rows(run.result.canon.works).map(x => x.getAs[String]("nodeId") -> x).toMap
    val team = Map("M1" -> 5L, "Z1" -> 5L, "D1" -> 3L)
    team.foreach { case (k, v) => assertEquals(ws(Fixture.W(k)).getAs[Long]("teamSize"), v, k) }
    assertEquals(metricsOf("all"), expected)
    assertEquals(metricsOf("2024"), expected)
    assertEquals(metricsOf("2023"), Map.empty[String, Mx])
    assertEquals(run.result.metrics.count(), 24L) // 12 + 12 + 0
  }

  test("N1: the counters of the merged fixture, by hand") {
    val c = run.result.report.counters
    // rows with oversizeWorkCount > 0: R01, R06 to R10, R11, R12 = 8 (the old code counted 10)
    assertEquals(c("job3.metricRowsWithOversizeWorks[window=all]"), 8L)
    assertEquals(c("job3.metricRowsWithOversizeWorks[window=2024]"), 8L)
    // singleton components: R06 to R12 = 7, all with only oversize works (the old code said 5)
    assertEquals(c("job4.singletons[window=all,scope=all]"), 7L)
    assertEquals(c("job4.singletonsWithOnlyOversizeWorks[window=all,scope=all]"), 7L)
    assertEquals(c("job4.singletonsWithOnlyOversizeWorks[window=all,scope=resolved]"), 7L)
    assertEquals(c("job4.singletonsWithOnlyOversizeWorks[window=2024,scope=all]"), 7L)
    assertEquals(c("job4.singletonsWithOnlyOversizeWorks[window=2023,scope=all]"), 0L)
  }

  test("N1: the new invariant is written per window and is 0 on the merged fixture") {
    val f = run.result.report.invariantFailures
    List("all", "2023", "2024").foreach { w =>
      assertEquals(f.get("job3.allOversizeWorksWithCoauthors[window=" + w + "]"), Some(0L), w)
    }
    assert(run.result.report.allInvariantsHold)
  }

  test("N1: the invariant fires when Spark's cap is smaller than the cap J08 used, by hand") {
    // X1 (4 authors) and X2 (5) are oversize at cap 3 but have pairs, as if J08 used cap 10. R02,
    // R03 and R04 are in X1 and X2 only, so all their works are oversize while C_r > 0: 3
    // researchers in window all. In 2023 (X1, X4) R02 to R04 have only X1: 3. In 2024 (X2, X3, X5)
    // they have only X2: 3. R01 (X3, X4), R05 (X3) and R06 (X4) have a work that is not oversize.
    val f = mismatch.result.report.invariantFailures
    assertEquals(f.get("job3.allOversizeWorksWithCoauthors[window=all]"), Some(3L))
    assertEquals(f.get("job3.allOversizeWorksWithCoauthors[window=2023]"), Some(3L))
    assertEquals(f.get("job3.allOversizeWorksWithCoauthors[window=2024]"), Some(3L))
    assert(!mismatch.result.report.allInvariantsHold)
  }

  private def text(nodeId: String): String =
    rows(
      run.result.summaries
        .filter(col("summaryType") === "researcher" && col("subjectId") === nodeId)
    ).head.getAs[String]("text")

  test("N1: the summary labels a work only when every source version is over the cap") {
    // R02 has only M1, which is not oversize: no sentence (the old code claimed one work left out)
    assert(!text(r(2)).contains("left out"), text(r(2)))
    // R06 has only Z1: the sentence says every source version, and counts 1
    assert(
      text(r(6)).endsWith(
        " Works with more than 3 authors in every source version, left out of the coauthor " +
          "counts: 1 (such a work makes no coauthor pairs, so it adds nothing to the distinct " +
          "coauthors, the weighted degree or the graph measures; it still counts in " +
          "publications, coauthor occurrences and the maximum)."
      ),
      text(r(6))
    )
  }

  test("N1: the manifest states the per-source rule and the known limits") {
    val m = RunManifestWriter.methods(run.ctx)("oversizeWorks")
    val rule = m("rule").str
    assert(rule.contains("every source work"), rule)
    assert(rule.contains("distinct author positions"), rule)
    assert(rule.contains("makes no coauthor pairs"), rule)
    assertEquals(m("invariant").str, "job3.allOversizeWorksWithCoauthors")
    val limits = m("limits").arr.map(_.str).mkString("\n")
    assert(limits.contains("_export-manifest.json does not record"), limits)
    assert(limits.contains("hadoop.maxTeamSize"), limits)
    assert(limits.contains("over the cap"), limits)
    val components = RunManifestWriter.methods(run.ctx)("components")("limits").arr.map(_.str)
    // the singleton limit is now true by the per-source rule, and it says whose cap it is
    assert(
      components.exists(l =>
        l.contains("every source work is over that cap") && l.contains("the one Hadoop used")
      ),
      components.mkString("\n")
    )
  }

  test("N1: every other invariant holds on the merged fixture") {
    assertEquals(run.result.report.invariantFailures.filter(_._2 != 0L), Map.empty[String, Long])
    assert(spark.version.nonEmpty)
  }
}
