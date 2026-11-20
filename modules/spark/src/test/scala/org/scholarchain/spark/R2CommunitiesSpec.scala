package org.scholarchain.spark

import org.apache.spark.sql.functions.col
import org.apache.spark.sql.{DataFrame, Row}

/** Repair-01, wave R2, item 4 (P6-04, finding 3): label propagation runs on the resolved-only
  * subgraph of each window as well (S2), with the same `maxSteps` and the same tie-break.
  *
  * The fixture is the main one (see [[Fixture]]). U1 is its only unresolved node, in the community
  * of R01 in window all and in the community of R04 in window 2024. Resolved scope: U1 and the edge
  * R05-U1 are removed, and label propagation is run again on what is left.
  */
class R2CommunitiesSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(10, "min")

  private lazy val run = SparkTest.default
  private lazy val comm = run.result.communities
  private lazy val report = run.result.report

  private def r(i: Int): String = Fixture.r(i)
  private val U1 = Fixture.U1Mention
  private def rows(df: DataFrame): List[Row] = df.collect().toList // fixture-sized

  private def inScope(df: DataFrame, scope: String): DataFrame = df.filter(col("scope") === scope)

  test("P6-04: the community tables have a scope column with the values all and resolved") {
    List(comm.membership, comm.communities, comm.crossEdges, comm.summary).foreach { df =>
      assert(df.columns.contains("scope"), df.columns.toList.toString)
    }
    assertEquals(
      rows(comm.membership.select("scope").distinct().orderBy("scope")).map(_.getString(0)),
      List("all", "resolved")
    )
  }

  test("P6-04: scope resolved has no unresolved node, scope all has U1") {
    // nodes per window and scope, counted from the fixture: window all 13 (12 resolved), 2023 8
    // (all resolved), 2024 8 (7 resolved, U1 is the 8th)
    def n(window: String, scope: String): Long =
      inScope(comm.membership, scope).filter(col("window") === window).count()
    assertEquals(
      Map(
        ("all", "all") -> n("all", "all"),
        ("all", "resolved") -> n("all", "resolved"),
        ("2023", "all") -> n("2023", "all"),
        ("2023", "resolved") -> n("2023", "resolved"),
        ("2024", "all") -> n("2024", "all"),
        ("2024", "resolved") -> n("2024", "resolved")
      ),
      Map(
        ("all", "all") -> 13L,
        ("all", "resolved") -> 12L,
        ("2023", "all") -> 8L,
        ("2023", "resolved") -> 8L,
        ("2024", "all") -> 8L,
        ("2024", "resolved") -> 7L
      )
    )
    assertEquals(
      inScope(comm.membership, "resolved").filter(col("nodeId") === U1).count(),
      0L
    )
    // U1 has one work, W09 (2024), so it is a node of windows all and 2024: 2 rows in scope all
    assertEquals(inScope(comm.membership, "all").filter(col("nodeId") === U1).count(), 2L)
  }

  test("P6-04: window all, scope resolved, by hand") {
    // Resolved graph of window all: R01R02 R01R03 R02R03 R03R04 R04R05 (10 edges with the triangle
    // R06R07R08 and the path R09R10 R10R12), R11 alone. Label propagation, own vote counts, ties
    // to the smallest label. Step 1: R01 R02 R03 -> R01 (each sees three labels once: R01 is the
    // smallest); R04 sees {R04 own, R03, R05}: R03; R05 sees {R05, R04}: R04. Step 2: R04 sees
    // {R03 own label, R01 (R03's), R04 (R05's)}: tie, R01; R05 sees {R04, R03}: R03. Step 3: R05
    // sees {R03, R01}: R01; R04 stays R01. Step 4: no change. So the first step with no change in
    // this component is 4 (with U1 it was 5). {R06 R07 R08} -> R06 in one step; {R09 R10 R12} -> R09
    // (step 3 is the first with no change). R11 alone. Communities: {R01..R05} 5, {R06 R07 R08} 3,
    // {R09 R10 R12} 3, {R11} 1.
    val cs = rows(inScope(comm.communities, "resolved").filter(col("window") === "all"))
      .map(x =>
        x.getAs[String]("communityId") -> (
          x.getAs[Long]("communitySize"),
          x.getAs[Long]("resolvedMembers"),
          x.getAs[Long]("internalEdges"),
          x.getAs[Long]("crossEdges")
        )
      )
      .toMap
    // internal edges: 5 (R01R02 R01R03 R02R03 R03R04 R04R05), 3 (the triangle), 2 (R09R10 R10R12), 0
    assertEquals(
      cs,
      Map(
        r(1) -> ((5L, 5L, 5L, 0L)),
        r(6) -> ((3L, 3L, 3L, 0L)),
        r(9) -> ((3L, 3L, 2L, 0L)),
        r(11) -> ((1L, 1L, 0L, 0L))
      )
    )
    val members = rows(
      inScope(comm.membership, "resolved").filter(
        col("window") === "all" && col("communityId") === r(1)
      )
    ).map(_.getAs[String]("nodeId")).toSet
    assertEquals(members, (1 to 5).map(r).toSet)
  }

  test("P6-04: windows 2023 and 2024, scope resolved, by hand") {
    // 2023 has no unresolved node, so the resolved scope is the same graph: {R01 R02 R03 R04} 4
    // (R04 follows R03 at step 1 and R01 at step 2), {R06 R07 R08} 3, {R11} 1.
    val c23 = rows(inScope(comm.communities, "resolved").filter(col("window") === "2023"))
      .map(x => x.getAs[String]("communityId") -> x.getAs[Long]("communitySize"))
      .toMap
    assertEquals(c23, Map(r(1) -> 4L, r(6) -> 3L, r(11) -> 1L))
    // 2024 resolved: edges R01R02 R04R05 R09R10 R10R12 (U1 and R05U1 removed). {R01 R02} 2: R02
    // follows R01 at step 1. {R04 R05} 2: R05 follows R04 at step 1. {R09 R10 R12} 3 as before.
    val c24 = rows(inScope(comm.communities, "resolved").filter(col("window") === "2024"))
      .map(x =>
        x.getAs[String]("communityId") -> (
          x.getAs[Long]("communitySize"),
          x.getAs[Long](
            "internalEdges"
          )
        )
      )
      .toMap
    assertEquals(c24, Map(r(1) -> ((2L, 1L)), r(4) -> ((2L, 1L)), r(9) -> ((3L, 2L))))
    // scope all in 2024 keeps U1 with R04 and R05: {R04 R05 U1} 3 with 2 internal edges
    val a24 = rows(inScope(comm.communities, "all").filter(col("window") === "2024"))
      .map(x => x.getAs[String]("communityId") -> x.getAs[Long]("communitySize"))
      .toMap
    assertEquals(a24, Map(r(1) -> 2L, r(4) -> 3L, r(9) -> 3L))
  }

  test("P6-04: the counters are per window and scope") {
    val c = report.counters
    // communities: all scope 4, 3, 3; resolved scope 4, 3, 3 (in window all U1 joined the group of
    // R01, so the count is the same and its size differs)
    assertEquals(c("job6.communities[window=all,scope=all]"), 4L)
    assertEquals(c("job6.communities[window=all,scope=resolved]"), 4L)
    assertEquals(c("job6.communities[window=2023,scope=all]"), 3L)
    assertEquals(c("job6.communities[window=2023,scope=resolved]"), 3L)
    assertEquals(c("job6.communities[window=2024,scope=all]"), 3L)
    assertEquals(c("job6.communities[window=2024,scope=resolved]"), 3L)
    // largest community: 6 with U1, 5 without; 2024: 3 and 3
    assertEquals(c("job6.largestCommunitySize[window=all,scope=all]"), 6L)
    assertEquals(c("job6.largestCommunitySize[window=all,scope=resolved]"), 5L)
    assertEquals(c("job6.largestCommunitySize[window=2024,scope=resolved]"), 3L)
    // internal edges: 11 in window all (6 + 3 + 2 + 0), 10 resolved (5 + 3 + 2 + 0); 2024: 5 and 4
    assertEquals(c("job6.internalEdges[window=all,scope=all]"), 11L)
    assertEquals(c("job6.internalEdges[window=all,scope=resolved]"), 10L)
    assertEquals(c("job6.internalEdges[window=2024,scope=all]"), 5L)
    assertEquals(c("job6.internalEdges[window=2024,scope=resolved]"), 4L)
    assertEquals(c("job6.singletonCommunities[window=all,scope=resolved]"), 1L)
    // convergence, the first step with no change: 5 (all scope) and 4 (resolved) in window all
    assertEquals(c("job6.lpa.convergedAtStep[window=all,scope=resolved]"), 4L)
    assertEquals(c("job6.lpa.convergedAtStep[window=2023,scope=resolved]"), 3L)
    assertEquals(c("job6.lpa.convergedAtStep[window=2024,scope=resolved]"), 3L)
    assertEquals(c("job6.lpa.stepsRun[scope=all]"), 5L)
    assertEquals(c("job6.lpa.stepsRun[scope=resolved]"), 4L)
    assertEquals(c("job6.lpa.maxSteps"), run.ctx.cfg.labelPropagationMaxSteps.toLong)
  }

  test("P6-04: the summary has one row per window and scope") {
    val s = rows(comm.summary).map(x =>
      (
        x.getAs[String]("window"),
        x.getAs[String]("scope"),
        x.getAs[Long]("communityCount"),
        x.getAs[Long]("largestCommunitySize"),
        x.getAs[Long]("nodeCount")
      )
    )
    assertEquals(
      s.toSet,
      Set(
        ("all", "all", 4L, 6L, 13L),
        ("all", "resolved", 4L, 5L, 12L),
        ("2023", "all", 3L, 4L, 8L),
        ("2023", "resolved", 3L, 4L, 8L),
        ("2024", "all", 3L, 3L, 8L),
        ("2024", "resolved", 3L, 3L, 7L)
      )
    )
    assertEquals(s.size, 6)
  }

  test("P6-04: bridges, the participation coefficient and the summaries use scope all") {
    // one bridge row per node and window (13 + 8 + 8): it would be 56 if both scopes were joined
    assertEquals(run.result.bridges.count(), 29L)
    // R01's summary says its community has 6 members (scope all, with U1), not 5
    val t = rows(
      run.result.summaries
        .filter(col("summaryType") === "researcher" && col("subjectId") === r(1))
    ).head.getAs[String]("text")
    assert(t.contains("Community size: 6."), t)
    // and there are 4 community summaries (scope all, window all), not 8
    assertEquals(run.result.summaries.filter(col("summaryType") === "community").count(), 4L)
    // the temporal comparison takes the community sizes of scope all: R04 is in a community of 3
    // in 2024 with U1
    val r04 = rows(run.result.comparison.filter(col("nodeId") === r(4))).head
    assertEquals(r04.getAs[Long]("communitySizeTarget"), 3L)
    assertEquals(run.result.comparison.count(), 13L)
  }

  test("P6-04: the invariants of job 6 hold for both scopes") {
    val f = run.result.report.invariantFailures
    assertEquals(f("job6.internalPlusCrossEdgesDifferFromEdgeCount"), 0L)
    assertEquals(f("job6.communitySizesDifferFromNodeCount"), 0L)
    assertEquals(f("job6.nodesWithoutCommunity"), 0L)
  }
}
