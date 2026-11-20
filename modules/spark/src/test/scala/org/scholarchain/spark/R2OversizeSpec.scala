package org.scholarchain.spark

import org.apache.spark.sql.functions.col
import org.apache.spark.sql.{DataFrame, Row}

/** Repair-01, wave R2, item 3 (P6-03, finding 2): oversize works are labelled everywhere.
  *
  * The fixture is [[MiniFixtures.oversizeWorks]] with the cap `maxTeamSize = 3`. Every expected
  * value is counted by hand from its table; the comment on each says how.
  *
  * Works (team size = distinct researchers): X1 2023 {R01 R02 R03 R04} 4, X2 2024 {R01 R02 R03 R04
  * R05} 5, X3 2024 {R01 R05} 2, X4 2023 {R06 R01} 2, X5 2024 {R07} 1. X1 and X2 are oversize (more
  * than 3). The pairs are R01-R05 (X3) and R01-R06 (X4), so there are 2 edges in window all, 1 in
  * 2023 (R01-R06) and 1 in 2024 (R01-R05).
  *
  * R02, R03 and R04 have only oversize works. R01 and R05 have both kinds. R06 and R07 have none.
  */
class R2OversizeSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(10, "min")

  private val spark = SparkTest.spark

  private lazy val run =
    SparkTest.runParts(MiniFixtures.oversizeParts, SparkTest.jobParams().copy(maxTeamSize = 3))

  private def r(i: Int): String = Fixture.r(i)
  private def rows(df: DataFrame): List[Row] = df.collect().toList // fixture-sized

  /** P, C, T, A, M, W and the new oversizeWorkCount. */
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

  test("the team sizes are the distinct researchers of each work") {
    val ws = rows(run.result.canon.works).map(x => x.getAs[String]("nodeId") -> x).toMap
    val team = Map("X1" -> 4L, "X2" -> 5L, "X3" -> 2L, "X4" -> 2L, "X5" -> 1L)
    team.foreach { case (k, v) => assertEquals(ws(Fixture.W(k)).getAs[Long]("teamSize"), v, k) }
  }

  test("P6-03: window all, oversizeWorkCount next to the six measures, by hand") {
    // R01 is in X1 (3 coauthors), X2 (4), X3 (1), X4 (1): P 4, T 9, A 9/4 = 2.25, M 4; edges R05 and
    // R06 give C 2 and W 2; two works (X1, X2) have more than 3 authors: oversizeWorkCount 2.
    // R02 R03 R04 are in X1 and X2 only: P 2, T 3 + 4 = 7, A 3.5, M 4; no edge, so C 0 and W 0;
    // both works are oversize: 2. (Their coauthor counts are 0 although T is 7: the rule.)
    // R05 is in X2 (4) and X3 (1): P 2, T 5, A 2.5, M 4, C 1 (R01), W 1, oversize 1 (X2).
    // R06 is in X4 only: P 1, T 1, A 1, M 1, C 1, W 1, oversize 0. R07 is in X5 alone: all 0.
    assertEquals(
      metricsOf("all"),
      Map(
        r(1) -> Mx(4, 2, 9, 2.25, 4, 2, 2),
        r(2) -> Mx(2, 0, 7, 3.5, 4, 0, 2),
        r(3) -> Mx(2, 0, 7, 3.5, 4, 0, 2),
        r(4) -> Mx(2, 0, 7, 3.5, 4, 0, 2),
        r(5) -> Mx(2, 1, 5, 2.5, 4, 1, 1),
        r(6) -> Mx(1, 1, 1, 1.0, 1, 1, 0),
        r(7) -> Mx(1, 0, 0, 0.0, 0, 0, 0)
      )
    )
  }

  test("P6-03: windows 2023 and 2024, by hand") {
    // 2023 holds X1 and X4. R01: X1 (3), X4 (1): P 2, T 4, A 2, M 3, C 1 (R06), W 1, oversize 1.
    // R02 R03 R04: X1 only: P 1, T 3, A 3, M 3, C 0, W 0, oversize 1. R06: X4: P 1, T 1, C 1, W 1.
    assertEquals(
      metricsOf("2023"),
      Map(
        r(1) -> Mx(2, 1, 4, 2.0, 3, 1, 1),
        r(2) -> Mx(1, 0, 3, 3.0, 3, 0, 1),
        r(3) -> Mx(1, 0, 3, 3.0, 3, 0, 1),
        r(4) -> Mx(1, 0, 3, 3.0, 3, 0, 1),
        r(6) -> Mx(1, 1, 1, 1.0, 1, 1, 0)
      )
    )
    // 2024 holds X2, X3 and X5. R01: X2 (4), X3 (1): P 2, T 5, A 2.5, M 4, C 1 (R05), W 1, oversize
    // 1. R02 R03 R04: X2 only: P 1, T 4, A 4, M 4, C 0, W 0, oversize 1. R05: X2 (4), X3 (1): P 2,
    // T 5, A 2.5, M 4, C 1, W 1, oversize 1. R07: X5: P 1, all else 0.
    assertEquals(
      metricsOf("2024"),
      Map(
        r(1) -> Mx(2, 1, 5, 2.5, 4, 1, 1),
        r(2) -> Mx(1, 0, 4, 4.0, 4, 0, 1),
        r(3) -> Mx(1, 0, 4, 4.0, 4, 0, 1),
        r(4) -> Mx(1, 0, 4, 4.0, 4, 0, 1),
        r(5) -> Mx(2, 1, 5, 2.5, 4, 1, 1),
        r(7) -> Mx(1, 0, 0, 0.0, 0, 0, 0)
      )
    )
    assertEquals(run.result.metrics.count(), 18L) // 7 + 5 + 6
  }

  test("P6-03: a fixture with no oversize work has oversizeWorkCount 0 on every row") {
    // the main fixture has teams of at most 3 and the configured cap is 50
    val m = SparkTest.default.result.metrics
    assertEquals(m.filter(col("oversizeWorkCount") =!= 0L).count(), 0L)
    assertEquals(m.count(), 29L)
  }

  test("P6-03: rows with oversize works are counted in the run report") {
    val c = run.result.report.counters
    // rows with oversizeWorkCount > 0: all R01 R02 R03 R04 R05 (5), 2023 R01..R04 (4), 2024 R01..R05 (5)
    assertEquals(c("job3.metricRowsWithOversizeWorks[window=all]"), 5L)
    assertEquals(c("job3.metricRowsWithOversizeWorks[window=2023]"), 4L)
    assertEquals(c("job3.metricRowsWithOversizeWorks[window=2024]"), 5L)
  }

  test("P6-03: job 4 counts the singletons whose only works in the window are oversize") {
    val c = run.result.report.counters
    // window all: singleton components R02 R03 R04 (all works oversize) and R07 (a solo paper, not
    // oversize): 4 singletons, 3 with only oversize works. The resolved scope is the same, because
    // every node is resolved.
    assertEquals(c("job4.singletons[window=all,scope=all]"), 4L)
    assertEquals(c("job4.singletonsWithOnlyOversizeWorks[window=all,scope=all]"), 3L)
    assertEquals(c("job4.singletonsWithOnlyOversizeWorks[window=all,scope=resolved]"), 3L)
    // 2023: components {R01 R06}, {R02}, {R03}, {R04}: 3 singletons, all of oversize works
    assertEquals(c("job4.singletons[window=2023,scope=all]"), 3L)
    assertEquals(c("job4.singletonsWithOnlyOversizeWorks[window=2023,scope=all]"), 3L)
    // 2024: components {R01 R05}, {R02}, {R03}, {R04}, {R07}: 4 singletons, 3 of oversize works
    assertEquals(c("job4.singletons[window=2024,scope=all]"), 4L)
    assertEquals(c("job4.singletonsWithOnlyOversizeWorks[window=2024,scope=all]"), 3L)
    assertEquals(c("job4.singletonsWithOnlyOversizeWorks[window=2024,scope=resolved]"), 3L)
  }

  // S2 (P6-13): the sentence names the per-source rule. This head, the two "such a work" tails and
  // the include-oversize-pairs sentence below are the only expectations of this spec that changed.
  private val note =
    " Works with more than 3 authors in every source version, left out of the coauthor counts: "

  private def text(nodeId: String): String =
    rows(
      run.result.summaries
        .filter(col("summaryType") === "researcher" && col("subjectId") === nodeId)
    ).head.getAs[String]("text")

  test("P6-03: the summary says how many works were left out of the coauthor counts, and why") {
    // R03 has two works, both oversize. Component 1, community 1, coreness 0, no coauthor.
    assertEquals(
      text(r(3)),
      "Researcher 03 (resolved) in window all (1-9999). Publications: 2. Distinct coauthors: 0. " +
        "Coauthor occurrences: 7. Average coauthors per paper: 3.50. " +
        "Maximum coauthors on one paper: 4. Weighted degree: 0. Component size: 1. " +
        "Community size: 1. Coreness: 0. Cross-community degree: 0. " +
        "Participation coefficient: n/a. Top coauthors by joint publications: none." +
        note + "2 (such a work makes no coauthor pairs, so it adds nothing to the " +
        "distinct coauthors, the weighted degree or the graph measures; it still counts in " +
        "publications, coauthor occurrences and the maximum)."
    )
    // R01 has two oversize and two other works. Component {R01 R05 R06}, one community of 3,
    // coreness 1, both coauthors in its own community (coefficient 0).
    assertEquals(
      text(r(1)),
      "Researcher 01 (resolved) in window all (1-9999). Publications: 4. Distinct coauthors: 2. " +
        "Coauthor occurrences: 9. Average coauthors per paper: 2.25. " +
        "Maximum coauthors on one paper: 4. Weighted degree: 2. Component size: 3. " +
        "Community size: 3. Coreness: 1. Cross-community degree: 0. " +
        "Participation coefficient: 0.000. " +
        "Top coauthors by joint publications: Researcher 05 (1), Researcher 06 (1)." +
        note + "2 (such a work makes no coauthor pairs, so it adds nothing to the " +
        "distinct coauthors, the weighted degree or the graph measures; it still counts in " +
        "publications, coauthor occurrences and the maximum)."
    )
    // no oversize work: the text is the old template, with no sentence
    assertEquals(
      text(r(6)),
      "Researcher 06 (resolved) in window all (1-9999). Publications: 1. Distinct coauthors: 1. " +
        "Coauthor occurrences: 1. Average coauthors per paper: 1.00. " +
        "Maximum coauthors on one paper: 1. Weighted degree: 1. Component size: 3. " +
        "Community size: 3. Coreness: 1. Cross-community degree: 0. " +
        "Participation coefficient: 0.000. " +
        "Top coauthors by joint publications: Researcher 01 (1)."
    )
    assert(!text(r(7)).contains("left out"))
  }

  test("P6-03: with the oversize pairs included, the summary does not claim they were left out") {
    val res = run.result
    val c2 = run.ctx.copy(params = run.ctx.params.copy(includeOversizePairs = true))
    val rebuilt = SemanticSummaries
      .build(
        spark,
        res.canon,
        res.metrics,
        res.components,
        res.communities,
        res.bridges,
        res.kcore,
        res.graph.edges,
        res.paths,
        c2,
        new RunReport
      )
      .filter(col("summaryType") === "researcher" && col("subjectId") === r(3))
    val t = rows(rebuilt).head.getAs[String]("text")
    assert(!t.contains("left out"), t)
    assert(
      t.endsWith(
        " Works with more than 3 authors in every source version: 2 (their pairs were included " +
          "in the coauthor counts)."
      ),
      t
    )
  }

  test("P6-03: the manifest methods state the oversize rule") {
    val m = RunManifestWriter.methods(run.ctx)("oversizeWorks")
    assertEquals(m("maxTeamSize").num, 3.0)
    assert(m("rule").str.contains("makes no coauthor pairs"), m("rule").str)
    assertEquals(
      m("leftOutOfCoauthorCounts").arr.map(_.str).toList,
      List(
        "distinctCoauthorCount",
        "weightedDegree",
        "components",
        "communities",
        "bridges",
        "kcore",
        "paths"
      )
    )
    assertEquals(
      m("stillCounted").arr.map(_.str).toList,
      List(
        "publicationCount",
        "totalCoauthorOccurrences",
        "averageCoauthorsPerPaper",
        "maxCoauthorsOnOnePaper"
      )
    )
    assertEquals(m("column").str, "oversizeWorkCount")
  }

  test("P6-03: every invariant holds on the oversize fixture") {
    assertEquals(run.result.report.invariantFailures.filter(_._2 != 0L), Map.empty[String, Long])
  }
}
