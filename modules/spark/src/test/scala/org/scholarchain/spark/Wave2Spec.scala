package org.scholarchain.spark

import org.apache.spark.sql.functions.col
import org.apache.spark.sql.{DataFrame, Row}
import org.scholarchain.core.{Hashing, SummarySplit}

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.MessageDigest

/** Jobs 5 to 10 (paths, communities, bridges, k-core, temporal comparison, summaries).
  *
  * Two graphs are used. The fixture of wave 1 (see [[Fixture]]) goes through the whole pipeline. A
  * second small graph, "G2" below, has the shapes the fixture lacks: a 3-core, two communities
  * joined by one edge (so a bridge) and a pendant node. Every expected value is counted by hand,
  * and the comment on each says how. None was copied from the output of the code.
  *
  * G2 (window `all`, 9 nodes, 11 edges, each edge one joint publication):
  * {{{
  *   K4 on A1 A2 A3 A4:        A1-A2 A1-A3 A1-A4 A2-A3 A2-A4 A3-A4     (6 edges)
  *   triangle B1 B2 B3:        B1-B2 B1-B3 B2-B3                       (3 edges)
  *   one edge between them:    A4-B1
  *   a pendant:                B3-P
  *   an isolated node:         Z
  * }}}
  * Degrees: A1 3, A2 3, A3 3, A4 4, B1 3, B2 2, B3 3, P 1, Z 0 (sum 22 = 2 * 11).
  */
class Wave2Spec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(15, "min")

  private val spark = SparkTest.spark
  import spark.implicits._

  private lazy val run = SparkTest.default

  /** The fixture run's context (jobs on the fixture). */
  private lazy val fctx = run.ctx

  /** A light context for G2, so G2 tests do not wait for the fixture pipeline. Only its windows,
    * configuration and checkpoint directory are used.
    */
  private lazy val ctx: RunContext = RunContext.create(
    TestIds.identity,
    SparkTest.sparkConfig(Fixture.tempDir("sc-g2-").resolve("checkpoints").toString),
    SparkTest.jobParams()
  )

  private def r(i: Int): String = Fixture.r(i)
  private def w(n: String): String = Fixture.W(n)
  private val U1 = Fixture.U1Mention

  private def rows(df: DataFrame): List[Row] = df.collect().toList // test-sized

  // ---------------------------------------------------------------------------------------------
  // G2
  // ---------------------------------------------------------------------------------------------

  private val g2Edges: List[(String, String)] = List(
    "A1" -> "A2",
    "A1" -> "A3",
    "A1" -> "A4",
    "A2" -> "A3",
    "A2" -> "A4",
    "A3" -> "A4",
    "B1" -> "B2",
    "B1" -> "B3",
    "B2" -> "B3",
    "A4" -> "B1",
    "B3" -> "P"
  )
  private val g2Degrees: Map[String, Long] = Map(
    "A1" -> 3L,
    "A2" -> 3L,
    "A3" -> 3L,
    "A4" -> 4L,
    "B1" -> 3L,
    "B2" -> 2L,
    "B3" -> 3L,
    "P" -> 1L,
    "Z" -> 0L
  )

  private lazy val g2Nodes: DataFrame = g2Degrees.toList
    .map { case (n, d) => ("all", 1, 9999, n, true, d) }
    .toDF("window", "windowStart", "windowEnd", "nodeId", "resolved", "distinctCoauthorCount")

  private lazy val g2EdgeFrame: DataFrame = g2Edges
    .map { case (a, b) =>
      ("all", 1, 9999, "e:" + a + "-" + b, a, b, 1L, 2020, 2020, Seq("w:" + a + "-" + b), true)
    }
    .toDF(
      "window",
      "windowStart",
      "windowEnd",
      "edgeId",
      "nodeA",
      "nodeB",
      "jointPublicationCount",
      "firstCollaborationYear",
      "lastCollaborationYear",
      "supportingWorkIds",
      "bothResolved"
    )

  private lazy val g2Components: ComponentResult = {
    Iterative.ensureCheckpointDir(spark, ctx)
    ComponentsJob.run(spark, g2Nodes, g2EdgeFrame, ctx, new RunReport)
  }

  private lazy val g2Report = new RunReport
  private lazy val g2Communities: CommunityResult =
    CommunitiesJob.run(spark, g2Nodes, g2EdgeFrame, ctx, g2Report)

  // ---------------------------------------------------------------------------------------------
  // Job 8: k-core
  // ---------------------------------------------------------------------------------------------

  test("job 8: G2 coreness is 3 for the K4, 2 for the triangle, 1 for the pendant, 0 for Z") {
    Iterative.ensureCheckpointDir(spark, ctx)
    val got = rows(KCoreJob.coreness(g2Nodes, g2EdgeFrame).coreness)
      .map(x => x.getAs[String]("nodeId") -> x.getAs[Int]("coreness"))
      .toMap
    // 3-core: A1..A4 each have 3 neighbours inside {A1..A4} and no larger set works (B1 has only
    // one neighbour, A4, in it). 2-core: also B1 B2 B3 (the triangle: 2 neighbours each, B1 has
    // A4 too). P has one neighbour (B3), so it is removed at k = 2: coreness 1. Z has none: 0.
    assertEquals(
      got,
      Map(
        "A1" -> 3,
        "A2" -> 3,
        "A3" -> 3,
        "A4" -> 3,
        "B1" -> 2,
        "B2" -> 2,
        "B3" -> 2,
        "P" -> 1,
        "Z" -> 0
      )
    )
  }

  test("job 8: the fixture coreness per window") {
    val byWindow = rows(run.result.kcore)
      .map(x => (x.getAs[String]("window"), x.getAs[String]("nodeId")) -> x.getAs[Int]("coreness"))
      .toMap
    // window all: the triangles R01 R02 R03 and R06 R07 R08 are 2-cores (2 neighbours each). R04,
    // R05, U1 hang off R03 as a chain, R09 R10 R12 are a path: coreness 1. R11 has no edge: 0.
    val all = List(1, 2, 3, 6, 7, 8).map(i => r(i) -> 2) ++
      List(r(4), r(5), U1, r(9), r(10), r(12)).map(_ -> 1) :+ (r(11) -> 0)
    all.foreach { case (n, c) => assertEquals(byWindow(("all", n)), c, n) }
    assertEquals(byWindow.count(_._1._1 == "all"), 13)
    // window 2023: edges R01R02 R01R03 R02R03 R03R04 and the triangle R06 R07 R08; R11 alone.
    val w23 = List(1, 2, 3, 6, 7, 8).map(i => r(i) -> 2) ++ List(r(4) -> 1, r(11) -> 0)
    w23.foreach { case (n, c) => assertEquals(byWindow(("2023", n)), c, n) }
    assertEquals(byWindow.count(_._1._1 == "2023"), 8)
    // window 2024: edges R01R02 R04R05 R05U1 R09R10 R10R12, so every node has a neighbour but no
    // node has 2 neighbours inside a set where all have 2: all coreness 1.
    assertEquals(byWindow.filter(_._1._1 == "2024").values.toList.distinct, List(1))
    assertEquals(byWindow.count(_._1._1 == "2024"), 8)
    // max coreness per window and the report
    assertEquals(run.result.report.counters("job8.maxCoreness[window=all]"), 2L)
    assertEquals(run.result.report.counters("job8.maxCoreness[window=2023]"), 2L)
    assertEquals(run.result.report.counters("job8.maxCoreness[window=2024]"), 1L)
  }

  // ---------------------------------------------------------------------------------------------
  // Job 6: communities
  // ---------------------------------------------------------------------------------------------

  test("job 6: G2 label propagation gives the two communities and the isolated node") {
    val mem = rows(g2Communities.membership.filter(col("scope") === "all"))
      .map(x => x.getAs[String]("nodeId") -> x.getAs[String]("communityId"))
      .toMap
    // Step 1 (own label counts as a vote, ties to the smallest label): A1 sees {A1 A2 A3 A4}: A1.
    // A2 A3 A4 see A1 among their labels: A1. B1 sees {B1 B2 B3 A4}: A4. B2 sees {B2 B1 B3}: B1.
    // B3 sees {B3 B1 B2 P}: B1. P sees {P B3}: B3. Step 2: B1 sees {A4 (own), B1 B1, A1 (A4's)}: B1;
    // B2, B3, P settle on B1. A4 stays A1. Step 3: no node changes. Final: A1..A4 -> A1,
    // B1 B2 B3 P -> B1, Z -> Z.
    val expected = List("A1", "A2", "A3", "A4").map(_ -> "A1").toMap ++
      List("B1", "B2", "B3", "P").map(_ -> "B1").toMap + ("Z" -> "Z")
    assertEquals(mem, expected)
    val comms = rows(g2Communities.communities.filter(col("scope") === "all"))
      .map(x =>
        x.getAs[String]("communityId") -> (
          x.getAs[Long]("communitySize"),
          x.getAs[Long]("internalEdges"),
          x.getAs[Long]("crossEdges"),
          x.getAs[Long]("resolvedMembers")
        )
      )
      .toMap
    // A1: 4 members, 6 internal edges (the K4), 1 cross edge (A4-B1).
    // B1: 4 members, 4 internal edges (B1B2 B1B3 B2B3 B3P), 1 cross edge. Z: 1 member, no edge.
    assertEquals(
      comms,
      Map("A1" -> ((4L, 6L, 1L, 4L)), "B1" -> ((4L, 4L, 1L, 4L)), "Z" -> ((1L, 0L, 0L, 1L)))
    )
    // the cross-community edge table holds the one edge A4-B1, between communities A1 and B1
    val cross = rows(g2Communities.crossEdges.filter(col("scope") === "all"))
    assertEquals(
      cross.map(x =>
        (
          x.getAs[String]("nodeA"),
          x.getAs[String]("nodeB"),
          x.getAs[String]("communityA"),
          x.getAs[String]("communityB")
        )
      ),
      List(("A4", "B1", "A1", "B1"))
    )
    // 6 + 4 internal + 1 cross = 11 edges, so the invariant holds
    assertEquals(g2Report.invariantFailures("job6.internalPlusCrossEdgesDifferFromEdgeCount"), 0L)
    assertEquals(g2Report.counters("job6.communities[window=all,scope=all]"), 3L)
    assertEquals(g2Report.counters("job6.crossCommunityEdges[window=all,scope=all]"), 1L)
    // every G2 node is resolved, so the resolved scope is the same graph and the same communities
    assertEquals(g2Report.counters("job6.communities[window=all,scope=resolved]"), 3L)
    assertEquals(g2Report.counters("job6.crossCommunityEdges[window=all,scope=resolved]"), 1L)
  }

  test(
    "job 6: label propagation convergence is reported per window, and a short run is not converged"
  ) {
    // G2: the last step with changes is step 2, so step 3 is the first with none
    assertEquals(g2Communities.lpa.convergedAtStep("all"), 3)
    assertEquals(g2Communities.lpa.stepsRun, 3)
    assertEquals(g2Report.counters("job6.lpa.converged[window=all,scope=all]"), 1L)
    // with maxSteps = 1, step 1 still changes A2 A3 A4 (to A1), B1 (to A4), B2 B3 (to B1), P (to B3):
    // 7 nodes. A1 and Z keep their labels. So the run is not converged.
    val one =
      CommunitiesJob.propagate(g2Nodes, g2EdgeFrame, List("all"), 1)
    assertEquals(one.stepsRun, 1)
    assertEquals(one.lastStepChanges("all"), 7L)
    assert(!one.convergedAtStep.contains("all"))
  }

  test("job 6: two runs give equal output, on G2 and on the fixture") {
    def labels(l: LpaRun): List[(String, String, String)] =
      rows(l.labels.orderBy("window", "nodeId"))
        .map(x => (x.getString(0), x.getString(1), x.getString(2)))
    val a = CommunitiesJob.propagate(g2Nodes, g2EdgeFrame, List("all"), 10)
    val b = CommunitiesJob.propagate(g2Nodes, g2EdgeFrame, List("all"), 10)
    assertEquals(labels(a), labels(b))
    val fa = CommunitiesJob.propagate(
      run.result.metrics,
      run.result.graph.edges,
      ctx.windows.map(_.label),
      10
    )
    val fb = CommunitiesJob.propagate(
      run.result.metrics,
      run.result.graph.edges,
      ctx.windows.map(_.label),
      10
    )
    assertEquals(labels(fa), labels(fb))
  }

  test("job 6: label propagation gives the same labels under different partition counts") {
    // The result must not depend on how the data is partitioned (S4). The session runs with 2
    // shuffle partitions; here the same loop runs with 1 and with 7. The expected labels are the
    // hand-traced ones of G2 (A1..A4 -> A1, B1 B2 B3 P -> B1, Z -> Z), and the fixture's own.
    Iterative.ensureCheckpointDir(spark, ctx)
    def labels(l: LpaRun): List[(String, String, String)] =
      rows(l.labels.orderBy("window", "nodeId"))
        .map(x => (x.getString(0), x.getString(1), x.getString(2)))
    def under[T](partitions: Int)(body: => T): T = {
      val before = spark.conf.get("spark.sql.shuffle.partitions")
      spark.conf.set("spark.sql.shuffle.partitions", partitions.toString)
      try body
      finally spark.conf.set("spark.sql.shuffle.partitions", before)
    }
    val g2 =
      (p: Int) => under(p)(labels(CommunitiesJob.propagate(g2Nodes, g2EdgeFrame, List("all"), 10)))
    val expectedG2 = (List("A1", "A2", "A3", "A4").map(_ -> "A1") ++
      List("B1", "B2", "B3", "P").map(_ -> "B1") :+ ("Z" -> "Z"))
      .map { case (n, l) => ("all", n, l) }
      .sortBy(x => (x._1, x._2))
    assertEquals(g2(1), expectedG2)
    assertEquals(g2(7), expectedG2)
    val fix = (p: Int) =>
      under(p)(
        labels(
          CommunitiesJob.propagate(
            run.result.metrics,
            run.result.graph.edges,
            ctx.windows.map(_.label),
            10
          )
        )
      )
    val f1 = fix(1)
    assertEquals(f1, fix(7))
    // window all: R01 R02 R03 R04 R05 U1 end with the label R01 (hand-traced below)
    val allLabels = f1.filter(_._1 == "all").map(x => x._2 -> x._3).toMap
    List(r(1), r(2), r(3), r(4), r(5), U1).foreach(n => assertEquals(allLabels(n), r(1), n))
    assertEquals(allLabels(r(11)), r(11))
  }

  test("job 6: fixture communities per window") {
    val comms = rows(run.result.communities.communities.filter(col("scope") === "all"))
      .map(x => (x.getAs[String]("window"), x.getAs[String]("communityId")) -> x)
      .toMap
    // window all (label propagation hand-traced on the 6-node component: step 1 all join R01 except
    // R04 -> R03, R05 -> R04, U1 -> R05; step 2 R04 -> R01, R05 -> R03, U1 -> R04; step 3 R05 -> R01,
    // U1 -> R03; step 4 U1 -> R01; step 5 no change). {R06 R07 R08} -> R06 in one step.
    // {R09 R10 R12}: step 1 R09 R10 -> R09, R12 -> R10; step 2 R12 -> R09; step 3 no change.
    // R11 has no neighbour: its own community. Sizes 6, 3, 3, 1.
    val sizes = (id: String, win: String) => comms(((win, id))).getAs[Long]("communitySize")
    assertEquals(sizes(r(1), "all"), 6L)
    assertEquals(sizes(r(6), "all"), 3L)
    assertEquals(sizes(r(9), "all"), 3L)
    assertEquals(sizes(r(11), "all"), 1L)
    assertEquals(comms.keys.count(_._1 == "all"), 4)
    // 2023: {R01 R02 R03 R04} (R04 follows R03 in 2 steps), {R06 R07 R08}, {R11}
    assertEquals(sizes(r(1), "2023"), 4L)
    assertEquals(sizes(r(6), "2023"), 3L)
    assertEquals(sizes(r(11), "2023"), 1L)
    assertEquals(comms.keys.count(_._1 == "2023"), 3)
    // 2024: {R01 R02}, {R04 R05 U1} (U1 follows R05 -> R04 in 2 steps), {R09 R10 R12}
    assertEquals(sizes(r(1), "2024"), 2L)
    assertEquals(sizes(r(4), "2024"), 3L)
    assertEquals(sizes(r(9), "2024"), 3L)
    assertEquals(comms.keys.count(_._1 == "2024"), 3)
    // convergence: first step with no change in a window is 5 (all), 3 (2023), 3 (2024)
    val c = run.result.report.counters
    assertEquals(c("job6.lpa.convergedAtStep[window=all,scope=all]"), 5L)
    assertEquals(c("job6.lpa.convergedAtStep[window=2023,scope=all]"), 3L)
    assertEquals(c("job6.lpa.convergedAtStep[window=2024,scope=all]"), 3L)
    assertEquals(c("job6.lpa.stepsRun[scope=all]"), 5L)
    // every group is a component, so there is no cross-community edge
    assertEquals(rows(run.result.communities.crossEdges).size, 0)
    assertEquals(c("job6.crossCommunityEdges[window=all,scope=all]"), 0L)
    // U1 is unresolved, so the community of R01 has 5 resolved members of 6
    assertEquals(comms((("all", r(1)))).getAs[Long]("resolvedMembers"), 5L)
    // internal edges of the 6-node group: R01R02 R01R03 R02R03 R03R04 R04R05 R05U1 = 6
    assertEquals(comms((("all", r(1)))).getAs[Long]("internalEdges"), 6L)
  }

  // ---------------------------------------------------------------------------------------------
  // Job 7: bridges
  // ---------------------------------------------------------------------------------------------

  test("job 7: G2 cross-community degree, communities touched and participation coefficient") {
    val b = BridgesJob.build(
      spark,
      g2Nodes,
      g2EdgeFrame,
      g2Communities.membership,
      ctx,
      new RunReport
    )
    val byNode = rows(b).map(x => x.getAs[String]("nodeId") -> x).toMap
    def l(n: String, c: String): Long = byNode(n).getAs[Long](c)
    def pc(n: String): Option[Double] =
      Option(byNode(n).getAs[java.lang.Double]("participationCoefficient")).map(_.doubleValue)
    // A4: 4 coauthors, 3 in A1's community (A1 A2 A3) and 1 in B1's (B1). Cross degree 1, touches 2
    // communities (its own and B1's), 1 external. P = 1 - ((3/4)^2 + (1/4)^2) = 1 - 10/16 = 0.375.
    assertEquals(l("A4", "degree"), 4L)
    assertEquals(l("A4", "crossCommunityDegree"), 1L)
    assertEquals(l("A4", "communitiesTouched"), 2L)
    assertEquals(l("A4", "externalCommunitiesTouched"), 1L)
    assertEqualsDouble(pc("A4").get, 0.375, 1e-12)
    // B1: 3 coauthors, B2 and B3 in its own community and A4 in A1's. P = 1 - ((2/3)^2 + (1/3)^2)
    // = 1 - 5/9 = 4/9.
    assertEquals(l("B1", "crossCommunityDegree"), 1L)
    assertEquals(l("B1", "communitiesTouched"), 2L)
    assertEqualsDouble(pc("B1").get, 4.0 / 9.0, 1e-12)
    // A1: all 3 coauthors in its own community: cross 0, touches 1, P = 1 - 1 = 0.
    assertEquals(l("A1", "crossCommunityDegree"), 0L)
    assertEquals(l("A1", "communitiesTouched"), 1L)
    assertEquals(l("A1", "externalCommunitiesTouched"), 0L)
    assertEqualsDouble(pc("A1").get, 0.0, 1e-12)
    // P (the pendant) has one coauthor: P = 0 whichever community it is in (a limit)
    assertEqualsDouble(pc("P").get, 0.0, 1e-12)
    // Z has no coauthor: degree 0, touches nothing, coefficient undefined (null)
    assertEquals(l("Z", "degree"), 0L)
    assertEquals(l("Z", "communitiesTouched"), 0L)
    assertEquals(pc("Z"), None)
    // the only nodes with a cross-community coauthor are A4 and B1
    assertEquals(
      byNode.filter(_._2.getAs[Long]("crossCommunityDegree") > 0).keySet,
      Set("A4", "B1")
    )
  }

  test("job 7: on the fixture no node has a cross-community coauthor") {
    val b = rows(run.result.bridges)
    assertEquals(b.size, 29) // 13 + 8 + 8 nodes
    assertEquals(b.map(_.getAs[Long]("crossCommunityDegree")).sum, 0L)
    val r05 = b.find(x => x.getString(0) == r(5) && x.getAs[String]("window") == "all").get
    // R05's coauthors R04 and U1 are in its own community: P = 1 - (2/2)^2 = 0, 2 coauthors
    assertEquals(r05.getAs[Long]("degree"), 2L)
    assertEqualsDouble(
      r05.getAs[java.lang.Double]("participationCoefficient").doubleValue,
      0.0,
      1e-12
    )
    // R11 has no coauthor: coefficient null
    val r11 = b.find(x => x.getString(0) == r(11) && x.getAs[String]("window") == "all").get
    assert(r11.isNullAt(r11.fieldIndex("participationCoefficient")))
    assert(run.result.report.allInvariantsHold)
  }

  // ---------------------------------------------------------------------------------------------
  // Job 5: paths
  // ---------------------------------------------------------------------------------------------

  test("job 5: BFS keeps the smallest parent among equal shortest paths (a 4-cycle)") {
    Iterative.ensureCheckpointDir(spark, ctx)
    // X0-X1, X0-X2, X1-X3, X2-X3: X3 is 2 hops from X0 through X1 or X2; the smaller parent is X1
    val adj = List(("X0", "X1"), ("X0", "X2"), ("X1", "X3"), ("X2", "X3"))
      .flatMap { case (a, b) => List((a, b), (b, a)) }
      .toDF("src", "dst")
    val res = Bfs.run(adj, List("X0").toDF("root"), 10)
    val got = rows(res.visited).map { x =>
      (x.getString(0), x.getString(1), x.getInt(2), Option(x.getString(3)))
    }.toSet
    assertEquals(
      got,
      Set(
        ("X0", "X0", 0, None),
        ("X0", "X1", 1, Some("X0")),
        ("X0", "X2", 1, Some("X0")),
        ("X0", "X3", 2, Some("X1"))
      )
    )
    assert(res.exhausted)
    // stopping at 1 hop leaves X3 unreached and is not reported as exhausted
    val cut = Bfs.run(adj, List("X0").toDF("root"), 1)
    assertEquals(rows(cut.visited).size, 3)
    assert(!cut.exhausted)
  }

  private lazy val pairsFile: String = {
    val dir = Fixture.tempDir("sc-pairs-")
    val f = dir.resolve("pairs.csv")
    // P,A1 is the benchmark pair A1,P reversed (kept once, origin benchmark); A1,Z are in two
    // components; A1,Q9 names a node that is not in the graph
    Files.write(f, "P,A1\nA1,Z\nA1,Q9\n".getBytes(StandardCharsets.UTF_8))
    f.toString
  }

  private lazy val g2Paths: (PathResult, RunReport) = {
    val c2 =
      ctx.copy(cfg = ctx.cfg.copy(benchmark = ctx.cfg.benchmark.copy(pairsFile = Some(pairsFile))))
    val rep = new RunReport
    (PathsJob.run(spark, g2Nodes, g2EdgeFrame, g2Components, c2, rep), rep)
  }

  test("job 5: G2 pairs, hop distances and the path with its supporting works") {
    val (paths, rep) = g2Paths
    val pairs = rows(paths.pairs)
    // the largest component of G2 is the 8 nodes without Z, so 8 * 7 / 2 = 28 benchmark pairs (the
    // pool of 64 holds all 8 nodes and the count 50 is above 28), plus the pairs file: A1-Z (a
    // second component) and A1-Q9 (unknown node); P-A1 is already a benchmark pair
    assertEquals(pairs.size, 30)
    assertEquals(pairs.count(_.getAs[String]("origin") == "benchmark"), 28)
    assertEquals(pairs.count(_.getAs[String]("origin") == "file"), 2)
    val status = pairs.groupBy(_.getAs[String]("status")).mapValues(_.size)
    assertEquals(status("FOUND"), 28)
    assertEquals(status("NO_PATH"), 1) // A1-Z: the search from A1 ended, Z was not reached
    assertEquals(status("NODE_NOT_IN_WINDOW"), 1) // A1-Q9
    // hop distances over the 28 pairs, counted by hand: distance 1 = the 11 edges; distance 2:
    // A1-B1 A2-B1 A3-B1 (via A4), A4-B2 A4-B3 (via B1), B1-P B2-P (via B3) = 7; distance 3: A1 A2 A3
    // each to B2 and B3 (6) and A4-P = 7; distance 4: A1-P A2-P A3-P = 3. Total 11+7+7+3 = 28.
    val byHop = pairs
      .filter(_.getAs[String]("status") == "FOUND")
      .groupBy(_.getAs[Int]("hopDistance"))
      .mapValues(_.size)
    assertEquals(byHop, Map(1 -> 11, 2 -> 7, 3 -> 7, 4 -> 3))
    // the path A1 -> P: A1 A4 B1 B3 P (B2 is not on it: B3 is reached from B1 at hop 3)
    val a1p =
      pairs.find(x => x.getAs[String]("nodeA") == "A1" && x.getAs[String]("nodeB") == "P").get
    assertEquals(a1p.getAs[Seq[String]]("pathNodeIds").toList, List("A1", "A4", "B1", "B3", "P"))
    assertEquals(a1p.getAs[Int]("hopDistance"), 4)
    assertEquals(a1p.getAs[String]("origin"), "benchmark")
    // its evidence: one row per edge, each with that edge's own supporting work
    val steps =
      rows(paths.steps.filter(col("pairId") === a1p.getAs[String]("pairId")).orderBy("stepIndex"))
    assertEquals(
      steps.map(x =>
        (x.getAs[Int]("stepIndex"), x.getAs[String]("fromNodeId"), x.getAs[String]("toNodeId"))
      ),
      List((1, "A1", "A4"), (2, "A4", "B1"), (3, "B1", "B3"), (4, "B3", "P"))
    )
    assertEquals(
      steps.map(_.getAs[Seq[String]]("supportingWorkIds").toList),
      List(List("w:A1-A4"), List("w:A4-B1"), List("w:B1-B3"), List("w:B3-P"))
    )
    assertEquals(
      a1p.getAs[Seq[String]]("supportingWorkIds").toList,
      List("w:A1-A4", "w:A4-B1", "w:B1-B3", "w:B3-P")
    )
    // steps over all pairs = the sum of the hop distances: 11 + 14 + 21 + 12 = 58
    assertEquals(rows(paths.steps).size, 58)
    assertEquals(rep.counters("job5.steps[window=all]"), 58L)
    assertEquals(rep.invariantFailures("job5.pathStepsWithoutEdge"), 0L)
    assertEquals(rep.invariantFailures("job5.foundPairsWhosePathLengthDiffersFromHops"), 0L)
  }

  test(
    "job 5: G2 effective diameter and average path length from a sample that is the whole component"
  ) {
    val (paths, _) = g2Paths
    val d = rows(paths.diameter).head
    // sample size 64 is above the 8 nodes, so the sample is the whole component (exact). Ordered
    // pairs from all 8 sources: distance 1: 22, 2: 14, 3: 14, 4: 6 (twice the counts above), 56 in all.
    assertEquals(d.getAs[Long]("sampleSize"), 8L)
    assert(d.getAs[Boolean]("exact"))
    assertEquals(d.getAs[Long]("componentSize"), 8L)
    assertEquals(d.getAs[Long]("reachablePairs"), 56L)
    assertEquals(
      d.getAs[Seq[Row]]("hopHistogram").map(x => (x.getInt(0), x.getLong(1))).toList,
      List((1, 22L), (2, 14L), (3, 14L), (4, 6L))
    )
    // average = (22 + 28 + 42 + 24) / 56 = 116 / 56 = 29 / 14
    assertEqualsDouble(d.getAs[Double]("averagePathLength"), 29.0 / 14.0, 1e-12)
    // 90% of 56 is 50.4, so 51 pairs are needed: distance <= 3 covers 22 + 14 + 14 = 50, so 4
    assertEquals(d.getAs[Int]("effectiveDiameter"), 4)
    assertEquals(d.getAs[Int]("maxObservedDistance"), 4)
    assertEquals(d.getAs[Long]("seed"), ctx.cfg.diameterSeed)
    assert(d.getAs[Boolean]("bfsExhausted"))
  }

  test("PathStats: the effective diameter is the smallest distance that covers the percentile") {
    val bins = List(HopBin(1, 22L), HopBin(2, 14L), HopBin(3, 14L), HopBin(4, 6L))
    // 50% of 56 = 28: distance 1 covers 22, distance 2 covers 36, so 2
    assertEquals(PathStats.summarize(bins, 0.5)._2, Some(2))
    // 100%: the largest distance
    assertEquals(PathStats.summarize(bins, 1.0)._2, Some(4))
    assertEquals(PathStats.summarize(Nil, 0.9), (None, None))
  }

  test("job 5: with maxPathHops = 2 a pair beyond 2 hops is not reached, not reported as no path") {
    val c2 = ctx.copy(
      params = ctx.params.copy(maxPathHops = 2),
      cfg = ctx.cfg.copy(benchmark = ctx.cfg.benchmark.copy(pairsFile = Some(pairsFile)))
    )
    val rep = new RunReport
    val p = PathsJob.run(spark, g2Nodes, g2EdgeFrame, g2Components, c2, rep)
    val status = rows(p.pairs).groupBy(_.getAs[String]("status")).mapValues(_.size)
    // pairs at distance 1 or 2 (11 + 7 = 18) are found; the 10 benchmark pairs at distance 3 or 4
    // and the file pair A1-Z are not reached within 2 hops; A1-Q9 names an unknown node
    assertEquals(status("FOUND"), 18)
    assertEquals(status("NOT_REACHED_WITHIN_MAX_HOPS"), 11)
    assertEquals(status("NODE_NOT_IN_WINDOW"), 1)
    assert(!status.contains("NO_PATH"))
    val d = rows(p.diameter).head
    assert(!d.getAs[Boolean]("bfsExhausted"))
    // ordered pairs within 2 hops: 22 + 14 = 36; 90% of 36 is 32.4, so 33 are needed: distance 2
    assertEquals(d.getAs[Int]("effectiveDiameter"), 2)
    assertEquals(rep.counters("job5.bfs.exhausted[window=all]"), 0L)
  }

  private def sha(s: String): String =
    MessageDigest
      .getInstance("SHA-256")
      .digest(s.getBytes(StandardCharsets.UTF_8))
      .map("%02x".format(_))
      .mkString

  test(
    "job 5: the benchmark pairs are the pairs with the smallest sha256 of the pair of IDs (S5)"
  ) {
    // pairCount 3 and poolSize 6 (set here; it was the old formula's ceil(2 * sqrt(3)) + 2 = 6): the
    // pool is the 6 of the 8 component nodes
    // with the smallest sha256 of "benchmark-pool", US, id; the pairs are the 3 pairs (a < b) of
    // the pool with the smallest sha256 of a, US, b. The oracle below uses plain SHA-256.
    val us = "\u001f"
    val component = List("A1", "A2", "A3", "A4", "B1", "B2", "B3", "P")
    val pool = component.sortBy(n => (sha("benchmark-pool" + us + n), n)).take(6)
    val expected = (for { a <- pool; b <- pool if a < b } yield (a, b))
      .sortBy { case (a, b) => (sha(a + us + b), a, b) }
      .take(3)
      .toSet
    val c2 =
      ctx.copy(cfg = ctx.cfg.copy(benchmark = ctx.cfg.benchmark.copy(pairCount = 3, poolSize = 6)))
    val p = PathsJob.run(spark, g2Nodes, g2EdgeFrame, g2Components, c2, new RunReport)
    val got = rows(p.pairs).map(x => (x.getAs[String]("nodeA"), x.getAs[String]("nodeB"))).toSet
    assertEquals(got, expected)
    assertEquals(got.size, 3)
    // and the choice does not depend on the run
    val p2 = PathsJob.run(spark, g2Nodes, g2EdgeFrame, g2Components, c2, new RunReport)
    assertEquals(
      rows(p2.pairs).map(x => (x.getAs[String]("nodeA"), x.getAs[String]("nodeB"))).toSet,
      expected
    )
  }

  test(
    "P6-06: the benchmark pool size is benchmark.poolSize, and the pairs touch that many nodes"
  ) {
    // pairCount 6 and poolSize 4: the pool is the 4 nodes of the largest component with the smallest
    // sha256, and 4 nodes make 4 * 3 / 2 = 6 pairs, so every pair is a benchmark pair and the pairs
    // touch exactly 4 distinct researchers. (The old formula ceil(2 * sqrt(6)) + 2 = 7 took a pool of
    // 7 of the 8 component nodes and drew 6 of its 21 pairs.)
    val us = "\u001f"
    val component = List("A1", "A2", "A3", "A4", "B1", "B2", "B3", "P")
    val pool = component.sortBy(n => (sha("benchmark-pool" + us + n), n)).take(4)
    val expected = (for { a <- pool; b <- pool if a < b } yield (a, b)).toSet
    val c2 =
      ctx.copy(cfg = ctx.cfg.copy(benchmark = ctx.cfg.benchmark.copy(pairCount = 6, poolSize = 4)))
    val rep = new RunReport
    val p = PathsJob.run(spark, g2Nodes, g2EdgeFrame, g2Components, c2, rep)
    val got = rows(p.pairs).map(x => (x.getAs[String]("nodeA"), x.getAs[String]("nodeB"))).toSet
    assertEquals(got, expected)
    assertEquals(got.size, 6)
    assertEquals(got.flatMap { case (a, b) => Set(a, b) }, pool.toSet)
    // the manifest counter of the distinct researchers the benchmark pairs touch
    assertEquals(rep.counters("job5.benchmark.distinctResearchers[window=all]"), 4L)
    assertEquals(rep.counters("job5.benchmark.poolSize[window=all]"), 4L)
  }

  test("job 5: fixture benchmark pairs and the evidence of R01 to U1") {
    val pairs = rows(run.result.paths.pairs)
    // the largest component {R01 R02 R03 R04 R05 U1} has 15 pairs, fewer than the 50 configured
    assertEquals(pairs.size, 15)
    assert(pairs.forall(_.getAs[String]("status") == "FOUND"))
    // distances, counted by hand: 1 for the 6 edges (R01R02 R01R03 R02R03 R03R04 R04R05 R05U1);
    // 2 for R01R04 R02R04 R03R05 R04U1; 3 for R01R05 R02R05 R03U1; 4 for R01U1 R02U1. 6+4+3+2 = 15.
    assertEquals(
      pairs.groupBy(_.getAs[Int]("hopDistance")).mapValues(_.size),
      Map(1 -> 6, 2 -> 4, 3 -> 3, 4 -> 2)
    )
    val p = pairs.find(x => x.getAs[String]("nodeA") == r(1) && x.getAs[String]("nodeB") == U1).get
    assertEquals(p.getAs[Seq[String]]("pathNodeIds").toList, List(r(1), r(3), r(4), r(5), U1))
    // the works of its edges: R01-R03 in W01, R03-R04 in W03, R04-R05 in W04, R05-U1 in W09
    assertEquals(
      p.getAs[Seq[String]]("supportingWorkIds").toList,
      List(w("W01"), w("W03"), w("W04"), w("W09"))
    )
    assertEquals(p.getAs[String]("window"), "all")
    // path steps over all pairs: the sum of the distances 6 + 8 + 9 + 8 = 31
    assertEquals(rows(run.result.paths.steps).size, 31)
    // the diameter: all 6 nodes are sources, 30 ordered pairs (distances 12, 8, 6, 4); average
    // 31 / 15; 90% of 30 is 27, distance <= 3 covers 26, so the effective diameter is 4
    val d = rows(run.result.paths.diameter).head
    assertEquals(d.getAs[Long]("sampleSize"), 6L)
    assertEquals(d.getAs[Long]("reachablePairs"), 30L)
    assertEqualsDouble(d.getAs[Double]("averagePathLength"), 31.0 / 15.0, 1e-12)
    assertEquals(d.getAs[Int]("effectiveDiameter"), 4)
    assertEquals(d.getAs[String]("componentId"), r(1))
    assertEquals(run.result.report.counters("job5.diameter.sampleSize[window=all]"), 6L)
    // the pool (64) holds all 6 nodes of the component, so the 15 pairs touch all 6 researchers
    assertEquals(run.result.report.counters("job5.benchmark.poolSize[window=all]"), 6L)
    assertEquals(
      run.result.report.counters("job5.benchmark.distinctResearchers[window=all]"),
      6L
    )
  }

  // ---------------------------------------------------------------------------------------------
  // Job 9: temporal comparison
  // ---------------------------------------------------------------------------------------------

  test("job 9: 2023 against 2024 on the fixture") {
    val cmp = rows(run.result.comparison).map(x => x.getAs[String]("nodeId") -> x).toMap
    // nodes of 2023: R01 R02 R03 R04 R06 R07 R08 R11; of 2024: R01 R02 R04 R05 R09 R10 R12 U1.
    // In both: R01 R02 R04. Union 8 + 8 - 3 = 13.
    assertEquals(cmp.size, 13)
    val presence = cmp.values.groupBy(_.getAs[String]("presence")).mapValues(_.size)
    assertEquals(presence, Map("both" -> 3, "baselineOnly" -> 5, "targetOnly" -> 5))
    assert(
      cmp.values.forall(x =>
        x.getAs[String]("baselineWindow") == "2023" && x.getAs[String]("targetWindow") == "2024"
      )
    )
    assert(cmp.values.forall(_.getAs[String]("inclusionRule") == "publication-year"))
    val r01 = cmp(r(1))
    // R01: 2023 coauthors R02 R03 (2), 2024 coauthor R02 (1): retained R02, lost R03, gained none
    assertEquals(r01.getAs[Long]("distinctCoauthorCountBaseline"), 2L)
    assertEquals(r01.getAs[Long]("distinctCoauthorCountTarget"), 1L)
    assertEquals(r01.getAs[Long]("distinctCoauthorCountDelta"), -1L)
    assertEquals(r01.getAs[Long]("coauthorsRetained"), 1L)
    assertEquals(r01.getAs[Long]("coauthorsLost"), 1L)
    assertEquals(r01.getAs[Long]("coauthorsGained"), 0L)
    // team size: W01 has 3 authors, W02 has 2, so coauthors per paper 2 -> 1 and the maximum 2 -> 1
    assertEqualsDouble(r01.getAs[Double]("averageCoauthorsPerPaperBaseline"), 2.0, 1e-12)
    assertEqualsDouble(r01.getAs[Double]("averageCoauthorsPerPaperTarget"), 1.0, 1e-12)
    assertEqualsDouble(r01.getAs[Double]("averageCoauthorsPerPaperDelta"), -1.0, 1e-12)
    assertEquals(r01.getAs[Long]("maxCoauthorsOnOnePaperDelta"), -1L)
    assertEquals(r01.getAs[Long]("publicationCountDelta"), 0L)
    assertEquals(r01.getAs[Long]("weightedDegreeDelta"), -1L)
    // component: {R01 R02 R03 R04} (4) in 2023 and {R01 R02} (2) in 2024. Of the nodes in both
    // windows (R01 R02 R04), the ones in R01's 2023 component and R01's 2024 component: R01 R02.
    assertEquals(r01.getAs[Long]("componentSizeBaseline"), 4L)
    assertEquals(r01.getAs[Long]("componentSizeTarget"), 2L)
    assertEquals(r01.getAs[Long]("componentSharedMembers"), 2L)
    assertEquals(r01.getAs[Long]("communitySizeBaseline"), 4L)
    assertEquals(r01.getAs[Long]("communitySizeTarget"), 2L)
    assertEquals(r01.getAs[Long]("communitySharedMembers"), 2L)
    // coreness 2 (triangle) -> 1
    assertEquals(r01.getAs[Int]("corenessBaseline"), 2)
    assertEquals(r01.getAs[Int]("corenessTarget"), 1)
    assertEquals(r01.getAs[Int]("corenessDelta"), -1)
    // R04: 2023 coauthor R03, 2024 coauthor R05: retained none, gained R05, lost R03. The only
    // node in both windows with this pair of components is R04 itself: shared members 1.
    val r04 = cmp(r(4))
    assertEquals(r04.getAs[Long]("coauthorsRetained"), 0L)
    assertEquals(r04.getAs[Long]("coauthorsGained"), 1L)
    assertEquals(r04.getAs[Long]("coauthorsLost"), 1L)
    assertEquals(r04.getAs[Long]("componentSharedMembers"), 1L)
    assertEquals(r04.getAs[Long]("communitySharedMembers"), 1L)
    // a node in one window only has no delta and no value on the other side (absent, not zero)
    val r03 = cmp(r(3))
    assertEquals(r03.getAs[String]("presence"), "baselineOnly")
    assert(r03.isNullAt(r03.fieldIndex("distinctCoauthorCountTarget")))
    assert(r03.isNullAt(r03.fieldIndex("distinctCoauthorCountDelta")))
    assertEquals(r03.getAs[Long]("coauthorsLost"), 3L) // R01 R02 R04
    val r05 = cmp(r(5))
    assertEquals(r05.getAs[String]("presence"), "targetOnly")
    assertEquals(r05.getAs[Long]("coauthorsGained"), 2L) // R04 U1
    // totals: baseline degree sum 14 = retained 2 + lost 12; target degree sum 10 = retained 2 + gained 8
    val c = run.result.report.counters
    assertEquals(c("job9.coauthorsRetained"), 2L)
    assertEquals(c("job9.coauthorsLost"), 12L)
    assertEquals(c("job9.coauthorsGained"), 8L)
    assertEquals(c("job9.presence[both]"), 3L)
    assertEquals(run.result.report.invariantFailures("job9.coauthorSetsDisagreeWithDegree"), 0L)
    assertEquals(run.result.report.invariantFailures("job9.rowCountDiffersFromNodeUnion"), 0L)
  }

  // ---------------------------------------------------------------------------------------------
  // Job 10: semantic summaries
  // ---------------------------------------------------------------------------------------------

  private lazy val summaries: Map[(String, String), Row] =
    rows(run.result.summaries)
      .map(x => (x.getAs[String]("summaryType"), x.getAs[String]("subjectId")) -> x)
      .toMap

  test("job 10: summary counts by type and the bound") {
    val c = run.result.report.counters
    // researchers in window all: 13 nodes (below 4000); communities: 4; found paths: 15; works of
    // the window of those researchers: W01..W09 = 9 (W10 has no year, so it is in no window)
    assertEquals(c("job10.summaries[type=researcher]"), 13L)
    assertEquals(c("job10.summaries[type=community]"), 4L)
    assertEquals(c("job10.summaries[type=path]"), 15L)
    assertEquals(c("job10.summaries[type=work]"), 9L)
    assertEquals(c("job10.summaries.total"), 41L)
    assertEquals(summaries.size, 41)
    assert(c("job10.summaries.total") <= fctx.cfg.maxSemanticSummaries.toLong)
  }

  test("job 10: the researcher summary of R01 is the template filled from computed fields") {
    val s = summaries((("researcher", r(1))))
    // R01 in window all: P 2, C 2, T 3, A 1.5, M 2, W 3 (wave 1), component of 6, community of 6,
    // coreness 2, no cross-community coauthor, coefficient 0; coauthors R02 (2 joint) and R03 (1)
    assertEquals(
      s.getAs[String]("text"),
      "Researcher 01 (resolved) in window all (1-9999). Publications: 2. Distinct coauthors: 2. " +
        "Coauthor occurrences: 3. Average coauthors per paper: 1.50. " +
        "Maximum coauthors on one paper: 2. Weighted degree: 3. Component size: 6. " +
        "Community size: 6. Coreness: 2. Cross-community degree: 0. " +
        "Participation coefficient: 0.000. " +
        "Top coauthors by joint publications: Researcher 02 (2), Researcher 03 (1)."
    )
    assertEquals(
      s.getAs[Seq[String]]("sourceIds").toList,
      List(w("W01"), r(1), r(2), r(3))
    )
    assertEquals(s.getAs[String]("contentHash"), Hashing.contentHash(s.getAs[String]("text")))
    assertEquals(s.getAs[String]("window"), "all")
    assertEquals(s.getAs[Int]("windowStart"), 1)
    assertEquals(s.getAs[Int]("windowEnd"), 9999)
    assertEquals(s.getAs[String]("runId"), fctx.runId)
    assertEquals(s.getAs[String]("metricVersion"), fctx.metricVersion)
    assertEquals(s.getAs[Int]("selectionRank"), 1)
    // the selection order is weighted degree descending, ties by ID: W 3 R01 R02 R03; W 2 R04 R05
    // R06 R07 R08 R10; W 1 R09 R12 U1; W 0 R11. So R10 is 9th and R11 last.
    assertEquals(summaries((("researcher", r(10)))).getAs[Int]("selectionRank"), 9)
    assertEquals(summaries((("researcher", r(11)))).getAs[Int]("selectionRank"), 13)
    // the unresolved mention is labelled, and R11 (no coauthor) has no coauthor list and no coefficient
    assert(summaries((("researcher", U1))).getAs[String]("text").contains("(unresolved mention)"))
    val t11 = summaries((("researcher", r(11)))).getAs[String]("text")
    assert(t11.contains("Participation coefficient: n/a."), t11)
    assert(t11.endsWith("Top coauthors by joint publications: none."), t11)
  }

  test("job 10: community, path and work summaries") {
    // the community has 6 members and the list holds 3 (summaryListSize), so 6 - 3 = 3 are "more";
    // W is 3 for R01 R02 R03 (tie, smaller IDs first) and 2 or less for the others
    val comm = summaries((("community", r(1))))
    assertEquals(
      comm.getAs[String]("text"),
      "Community anchored at Researcher 01 in window all (1-9999). Researchers: 6 (5 resolved). " +
        "Internal edges: 6. Edges to other communities: 0. " +
        "Highest weighted degree: Researcher 01 (3), Researcher 02 (3), Researcher 03 (3) (+3 more)."
    )
    // sizes 6, 3, 3, 1: the size-1 community of R11 is last
    assertEquals(summaries((("community", r(11)))).getAs[Int]("selectionRank"), 4)
    val pathRow = summaries.values
      .filter(_.getAs[String]("summaryType") == "path")
      .find(_.getAs[Int]("selectionRank") == 1)
      .get
    // the longest paths (4 hops) come first, ties by node IDs: R01 to U1 before R02 to U1
    assertEquals(
      pathRow.getAs[String]("text"),
      "Shortest path of 4 hops between Researcher 01 and Una Unresolved in window all (1-9999): " +
        "Researcher 01 > Researcher 03 > Researcher 04 > Researcher 05 > Una Unresolved. " +
        "Supporting works: Researcher 01 > Researcher 03: dblp:conf/t/W01; " +
        "Researcher 03 > Researcher 04: dblp:conf/t/W03; " +
        "Researcher 04 > Researcher 05: dblp:conf/t/W04; " +
        "Researcher 05 > Una Unresolved: dblp:conf/t/W09."
    )
    assertEquals(
      pathRow.getAs[Seq[String]]("sourceIds").toList,
      List(w("W01"), w("W03"), w("W04"), w("W09"), r(1), r(3), r(4), r(5), U1)
    )
    assertEquals(
      summaries((("work", w("W01")))).getAs[String]("text"),
      "Title of dblp:conf/t/W01 (2023). Venue: Venue One. Team size: 3. " +
        "Authors: Researcher 01, Researcher 02, Researcher 03. Topics: Topic One, Topic Two."
    )
    // W06's venue S404 is not in the venue table, and it has no topic
    assertEquals(
      summaries((("work", w("W06")))).getAs[String]("text"),
      "Title of dblp:conf/t/W06 (2024). Venue: unknown. Team size: 2. " +
        "Authors: Researcher 09, Researcher 10. Topics: none."
    )
    // W08: R12's two mentions are one author (position 0), R10 is at position 2
    assertEquals(
      summaries((("work", w("W08")))).getAs[String]("text"),
      "Title of dblp:conf/t/W08 (2024). Venue: Venue Two. Team size: 2. " +
        "Authors: R. Twelve, Researcher 10. Topics: none."
    )
    // W10 has no year, so it is in no window and has no summary
    assert(!summaries.contains((("work", w("W10")))))
    // every summary has a content hash of its text, and the IDs are distinct
    assert(
      summaries.values.forall(x =>
        x.getAs[String]("contentHash") == Hashing.contentHash(x.getAs[String]("text"))
      )
    )
    assertEquals(summaries.values.map(_.getAs[String]("summaryId")).toSet.size, 41)
  }

  test("job 10: the split bounds each type, and the selection is deterministic") {
    val c2 = fctx.copy(cfg = fctx.cfg.copy(summarySplit = SummarySplit(2, 1, 1, 2, 1)))
    val rep = new RunReport
    val res = run.result
    def build() = SemanticSummaries.build(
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
      rep
    )
    val first = rows(build().orderBy("summaryId"))
    val second = rows(build().orderBy("summaryId"))
    assertEquals(
      first.map(x => (x.getAs[String]("summaryId"), x.getAs[String]("text"))),
      second.map(x => (x.getAs[String]("summaryId"), x.getAs[String]("text")))
    )
    // researchers R01 R02 (W 3, smallest IDs), the community of R01 (size 6), the path R01 to U1 (4
    // hops, first by IDs), and the 2 works with the most selected authors: W01 and W02 have 2 each
    // (R01 and R02), W03 has 1 (R03 is not selected), so W01 and W02 by ID
    val sel = first.map(x => (x.getAs[String]("summaryType"), x.getAs[String]("subjectId")))
    assertEquals(sel.count(_._1 == "researcher"), 2)
    assertEquals(sel.count(_._1 == "community"), 1)
    assertEquals(sel.count(_._1 == "path"), 1)
    assertEquals(
      sel.filter(_._1 == "work").map(_._2).toSet,
      Set(w("W01"), w("W02"))
    )
    assertEquals(sel.filter(_._1 == "researcher").map(_._2).toSet, Set(r(1), r(2)))
    assertEquals(sel.size, 6)
  }

  // ---------------------------------------------------------------------------------------------
  // invariants
  // ---------------------------------------------------------------------------------------------

  test("jobs 5 to 10: every invariant holds on the fixture, and every new job reports counts") {
    val rep = run.result.report
    assert(rep.allInvariantsHold, rep.invariantFailures.filter(_._2 != 0L).toString)
    List(
      "job5.pathStepsWithoutEdge",
      "job5.foundPairsWhosePathLengthDiffersFromHops",
      "job5.foundPairsWithPathNotFromAToB",
      "job5.benchmarkPairsOutsideLargestComponent",
      "job6.internalPlusCrossEdgesDifferFromEdgeCount",
      "job6.communitySizesDifferFromNodeCount",
      "job6.nodesWithoutCommunity",
      "job7.participationCoefficientOutOfRange",
      "job7.crossDegreeAboveDegree",
      "job7.degreeDiffersFromJob3Cr",
      "job8.nodesWithoutCoreness",
      "job8.corenessAboveDegree",
      "job9.rowCountDiffersFromNodeUnion",
      "job10.summariesOverTotalBound",
      "job10.summariesOverTypeBound",
      "job10.duplicateSummaryIds"
    ).foreach(k => assert(rep.invariantFailures.contains(k), k))
    assert(rep.counters.contains("job5.pairs.total[window=all]"))
    assert(rep.counters.contains("job8.rounds"))
    List(
      "job5-paths",
      "job6-communities",
      "job7-bridges",
      "job8-kcore",
      "job9-temporal-comparison",
      "job10-semantic-summaries"
    )
      .foreach(j => assert(rep.timingsMillis.contains(j), j))
    // k-core rounds: all windows run in one loop. The levels are k = 1, 2, 3 (coreness 0, 1, 2),
    // and each level needs at least one round that removes nothing or something, so at least 3.
    assert(rep.counters("job8.rounds") >= 3L)
  }
}
