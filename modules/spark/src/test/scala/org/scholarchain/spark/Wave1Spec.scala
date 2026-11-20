package org.scholarchain.spark

import org.apache.spark.sql.functions.col
import org.apache.spark.sql.{DataFrame, Row}
import org.scholarchain.core.{StableIds, TimeWindow}

/** Jobs 1 to 4 on the hand-checkable fixture (see [[Fixture]] for the table of works).
  *
  * Every expected value below is counted by hand from that table. The comment on each states how it
  * was counted. None of them was copied from the output of the code.
  */
class Wave1Spec extends munit.FunSuite {

  // the first test starts Spark and runs the whole pipeline, which takes about a minute
  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(10, "min")

  private lazy val run = SparkTest.default
  private lazy val canon = run.result.canon
  private lazy val report = run.result.report

  private def r(i: Int): String = Fixture.r(i)
  private def w(n: String): String = Fixture.W(n)
  private val U1 = Fixture.U1Mention

  private def rows(df: DataFrame): List[Row] = df.collect().toList // fixture-sized

  // ---------------------------------------------------------------------------------------------
  // Job 1
  // ---------------------------------------------------------------------------------------------

  test(
    "job 1: 13 researcher nodes, 12 resolved and one unresolved mention that is not merged (S2)"
  ) {
    // R01..R12 are 12 resolved researchers. U1 has a singleton assignment, so it is a node under
    // its own mention ID. 12 + 1 = 13.
    val rs = rows(canon.researchers)
    assertEquals(rs.size, 13)
    assertEquals(rs.count(_.getAs[Boolean]("resolved")), 12)
    val u = rs.filter(!_.getAs[Boolean]("resolved"))
    assertEquals(u.map(_.getAs[String]("nodeId")), List(U1))
    // its display name is its own mention's name
    assertEquals(u.head.getAs[String]("displayName"), "Una Unresolved")
    assertEquals(report.counters("job1.researchers.resolved"), 12L)
    assertEquals(report.counters("job1.researchers.unresolved"), 1L)
  }

  test("job 1: mention counts and names of researcher nodes") {
    val byId = rows(canon.researchers).map(x => x.getAs[String]("nodeId") -> x).toMap
    // Mentions per researcher, counted from the table of works (ghost mention excluded, it has no
    // assignment): R01 in W01, W02, GHOSTW = 3; R03 in W01, W03, W3, W10 = 4; R04 in W03, W3, W04 = 3;
    // R10 in W06, W08 = 2; R12 has two mentions in W08 = 2; R11 in W07, W10 = 2; U1 = 1.
    assertEquals(byId(r(1)).getAs[Long]("mentionCount"), 3L)
    assertEquals(byId(r(3)).getAs[Long]("mentionCount"), 4L)
    assertEquals(byId(r(4)).getAs[Long]("mentionCount"), 3L)
    assertEquals(byId(r(10)).getAs[Long]("mentionCount"), 2L)
    assertEquals(byId(r(12)).getAs[Long]("mentionCount"), 2L)
    assertEquals(byId(r(11)).getAs[Long]("mentionCount"), 2L)
    assertEquals(byId(U1).getAs[Long]("mentionCount"), 1L)
    // total over all nodes = 25 assigned mentions (26 author-paper rows minus the ghost mention)
    assertEquals(rows(canon.researchers).map(_.getAs[Long]("mentionCount")).sum, 25L)
    // R12 has no researcher record: the name is the smaller of "R. Twelve" and "Rae Twelve" in byte
    // order ('.' 0x2E sorts before 'a' 0x61), and both are name variants.
    assertEquals(byId(r(12)).getAs[String]("displayName"), "R. Twelve")
    assertEquals(
      byId(r(12)).getAs[Seq[String]]("nameVariants").toList,
      List("R. Twelve", "Rae Twelve")
    )
    assert(!byId(r(12)).getAs[Boolean]("hasResearcherRecord"))
    assert(byId(r(1)).getAs[Boolean]("hasResearcherRecord"))
    assertEquals(byId(r(1)).getAs[String]("displayName"), "Researcher 01")
  }

  test("job 1: canonical works merge source works and keep the year and team size") {
    val ws = rows(canon.works).map(x => x.getAs[String]("nodeId") -> x).toMap
    // W01..W10: 10 canonical works. Source works: 11 (W03 and openalex W3 are one canonical work).
    assertEquals(ws.size, 10)
    assertEquals(
      ws(w("W03")).getAs[Seq[String]]("sourceWorkIds").toList,
      List(w("W03"), "openalex:W3")
    )
    // Team size = distinct researcher nodes: W01 3 (the ghost is rejected), W02 2, W03 2 (not 4:
    // both source works list R03 and R04), W04 2, W05 3, W06 2, W07 1, W08 2 (not 3: two mentions
    // of R12), W09 2, W10 2.
    val expectedTeam = Map(
      "W01" -> 3L,
      "W02" -> 2L,
      "W03" -> 2L,
      "W04" -> 2L,
      "W05" -> 3L,
      "W06" -> 2L,
      "W07" -> 1L,
      "W08" -> 2L,
      "W09" -> 2L,
      "W10" -> 2L
    )
    expectedTeam.foreach { case (k, v) => assertEquals(ws(w(k)).getAs[Long]("teamSize"), v, k) }
    // one work (W10) has no year, none has two different years
    assertEquals(report.counters("job1.works.withoutYear"), 1L)
    assertEquals(report.counters("job1.works.yearConflict"), 0L)
    assert(ws(w("W10")).isNullAt(ws(w("W10")).fieldIndex("year")))
    // the work of W06 names venue S404, which the venue table lacks
    assertEquals(report.counters("job1.works.withVenueIdNotInVenues"), 1L)
  }

  test("job 1: AUTHORED has one edge per (researcher, canonical work)") {
    // 26 author-paper rows, minus 2 rejected (ghost mention, ghost work) = 24, minus 3 collapsed
    // duplicates (openalex W3 repeats R03 and R04 of W03; the second mention of R12 in W08) = 21.
    val a = rows(canon.authored)
    assertEquals(a.size, 21)
    val keys = a.map(x => (x.getAs[String]("researcherNodeId"), x.getAs[String]("workNodeId")))
    assertEquals(keys.distinct.size, 21)
    val byKey =
      a.map(x => (x.getAs[String]("researcherNodeId"), x.getAs[String]("workNodeId")) -> x).toMap
    assertEquals(byKey((r(3), w("W03"))).getAs[Long]("mentionCount"), 2L)
    assertEquals(byKey((r(12), w("W08"))).getAs[Long]("mentionCount"), 2L)
    assertEquals(byKey((r(1), w("W01"))).getAs[Long]("mentionCount"), 1L)
    assert(!byKey((U1, w("W09"))).getAs[Boolean]("resolved"))
    // every authored edge points to an existing node, and the check found no missing endpoint
    assertEquals(report.invariantFailures("job1.authored.endpointsMissing"), 0L)
    val researcherIds = rows(canon.researchers).map(_.getAs[String]("nodeId")).toSet
    val workIds = rows(canon.works).map(_.getAs[String]("nodeId")).toSet
    assert(keys.forall { case (rid, wid) => researcherIds(rid) && workIds(wid) })
  }

  test("job 1: integrity violations go to the rejects table and are counted") {
    // W01 lists a mention the ER output does not hold: MENTION_NOT_IN_ER (1).
    // GHOSTW has an assigned mention but neither a record nor an assignment: WORK_NOT_IN_ER (1).
    // One topic link names topic T9, one affiliation names institution I9: 1 each.
    // Job 2 adds the ghost's pair: PAIR_MENTION_NOT_IN_ER (1). Total 5.
    val rej = rows(run.result.rejects)
      .map(x => (x.getAs[String]("stage"), x.getAs[String]("reason")))
      .groupBy(identity)
      .mapValues(_.size)
      .toMap
    assertEquals(
      rej,
      Map(
        ("authored", "MENTION_NOT_IN_ER") -> 1,
        ("authored", "WORK_NOT_IN_ER") -> 1,
        ("workTopic", "TOPIC_NOT_FOUND") -> 1,
        ("affiliations", "INSTITUTION_NOT_FOUND") -> 1,
        ("coauthor-graph", "PAIR_MENTION_NOT_IN_ER") -> 1
      )
    )
    assertEquals(report.counters("rejects.total"), 5L)
    val ghost = rows(run.result.rejects.filter(col("reason") === "MENTION_NOT_IN_ER"))
    assertEquals(ghost.head.getAs[String]("entityId"), Fixture.mid("GHOST-W01"))
    assertEquals(ghost.head.getAs[String]("workId"), w("W01"))
    // the rejects carry the run ID and the graph version
    assert(rows(run.result.rejects).forall(_.getAs[String]("runId") == run.ctx.runId))
  }

  test("job 1: venues, topics, institutions and validated link tables") {
    assertEquals(canon.venues.count(), 2L)
    assertEquals(canon.topics.count(), 2L)
    assertEquals(canon.institutions.count(), 2L)
    // topic links: W01-T1, W01-T2, W02-T1, and W03-T1 twice (both source works) = 4 distinct
    // (the sixth link, W02-T9, is rejected)
    val wt =
      rows(canon.workTopic).map(x => (x.getAs[String]("workNodeId"), x.getAs[String]("topicId")))
    assertEquals(
      wt.toSet,
      Set(
        (w("W01"), "openalex:T1"),
        (w("W01"), "openalex:T2"),
        (w("W02"), "openalex:T1"),
        (w("W03"), "openalex:T1")
      )
    )
    val sourceLinks = rows(canon.workTopic)
      .map(x => x.getAs[String]("workNodeId") -> x.getAs[Long]("sourceLinkCount"))
      .toMap
    assertEquals(sourceLinks(w("W03")), 2L)
    // affiliations: R01 to I1 from two mentions (count 2), R02 to I2 from the researcher record
    val af = rows(canon.affiliations)
      .map(x =>
        (x.getAs[String]("nodeId"), x.getAs[String]("institutionId")) -> x
          .getAs[Long]("affiliationRecordCount")
      )
      .toMap
    assertEquals(af, Map((r(1), "openalex:I1") -> 2L, (r(2), "openalex:I2") -> 1L))
  }

  test("job 1: P5-18 check passes on the fixture and flags a canonical ID held by two clusters") {
    assertEquals(report.invariantFailures("job1.p5_18.canonicalIdsHeldByMoreThanOneCluster"), 0L)
    // R01's three mentions claim clusterSize 3. Give one of them size 1, as if a second cluster
    // shared the canonical ID: the members disagree on the cluster size, so R01 is flagged (1).
    import org.apache.spark.sql.functions.{lit, when}
    val bad = run.in.copy(assignments =
      run.in.assignments.withColumn(
        "clusterSize",
        when(col("entityId") === Fixture.mid("R01-W01"), lit(1)).otherwise(col("clusterSize"))
      )
    )
    val rep = new RunReport
    CanonicalBuilder.build(bad, run.ctx, rep)
    assertEquals(rep.invariantFailures("job1.p5_18.canonicalIdsHeldByMoreThanOneCluster"), 1L)
  }

  // ---------------------------------------------------------------------------------------------
  // Job 2
  // ---------------------------------------------------------------------------------------------

  private case class E(
      a: String,
      b: String,
      joint: Long,
      first: Int,
      last: Int,
      works: List[String]
  )

  private def edgesOf(window: String): List[E] =
    rows(run.result.graph.edges.filter(col("window") === window))
      .map { x =>
        E(
          x.getAs[String]("nodeA"),
          x.getAs[String]("nodeB"),
          x.getAs[Long]("jointPublicationCount"),
          x.getAs[Int]("firstCollaborationYear"),
          x.getAs[Int]("lastCollaborationYear"),
          x.getAs[Seq[String]]("supportingWorkIds").toList
        )
      }
      .sortBy(e => (e.a, e.b))

  test("job 2: window all has 11 edges and 12 joint publications, R01-R02 repeated across years") {
    // Distinct (pair, work) rows with a year: W01 gives R01R02 R01R03 R02R03; W02 R01R02; W03 R03R04
    // (the openalex copy is a duplicate); W04 R04R05; W05 R06R07 R06R08 R07R08; W06 R09R10; W08
    // R10R12 (R12's two mentions give two rows, one is a duplicate; R12-R12 is a self-pair);
    // W09 R05-U1. That is 3+1+1+1+3+1+1+1 = 12 (pair, work) rows. R01R02 occurs twice, so 11 edges.
    val e = edgesOf("all")
    val expected = List(
      E(r(1), r(2), 2, 2023, 2024, List(w("W01"), w("W02"))),
      E(r(1), r(3), 1, 2023, 2023, List(w("W01"))),
      E(r(2), r(3), 1, 2023, 2023, List(w("W01"))),
      E(r(3), r(4), 1, 2023, 2023, List(w("W03"))),
      E(r(4), r(5), 1, 2024, 2024, List(w("W04"))),
      E(r(5), U1, 1, 2024, 2024, List(w("W09"))),
      E(r(6), r(7), 1, 2023, 2023, List(w("W05"))),
      E(r(6), r(8), 1, 2023, 2023, List(w("W05"))),
      E(r(7), r(8), 1, 2023, 2023, List(w("W05"))),
      E(r(9), r(10), 1, 2024, 2024, List(w("W06"))),
      E(r(10), r(12), 1, 2024, 2024, List(w("W08")))
    ).sortBy(x => (x.a, x.b))
    assertEquals(e, expected)
    assertEquals(e.map(_.joint).sum, 12L)
  }

  test("job 2: windows 2023 and 2024 split the same pairs by publication year (S6)") {
    // 2023 works: W01 (3 pairs), W03 (1), W05 (3) = 7 edges. R01-R02 has W01 only here.
    val e23 = edgesOf("2023")
    assertEquals(e23.size, 7)
    assertEquals(e23.head, E(r(1), r(2), 1, 2023, 2023, List(w("W01"))))
    // 2024 works: W02 R01R02, W04 R04R05, W06 R09R10, W08 R10R12, W09 R05-U1 = 5 edges
    val e24 = edgesOf("2024")
    assertEquals(e24.size, 5)
    assertEquals(e24.head, E(r(1), r(2), 1, 2024, 2024, List(w("W02"))))
    // 7 + 5 = 12 joint publications, as in window all
    assertEquals(e23.map(_.joint).sum + e24.map(_.joint).sum, 12L)
    // every row carries its window label and range
    val labels = rows(run.result.graph.edges)
      .map(x => (x.getAs[String]("window"), x.getAs[Int]("windowStart"), x.getAs[Int]("windowEnd")))
      .toSet
    assertEquals(labels, Set(("all", 1, 9999), ("2023", 2023, 2023), ("2024", 2024, 2024)))
  }

  test(
    "job 2: self-pairs are dropped and counted, duplicates collapse, no-year pairs are counted"
  ) {
    // Candidate rows: W01 3 + ghost 1, W02 1, W03 1, W3 1, W04 1, W05 3, W06 1, W08 3, W09 1, W10 1 = 17.
    // Ghost pair rejected (1) -> 16 mapped. The R12a-R12b pair maps to one node: 1 self-pair.
    // 16 - 1 = 15 kept. Duplicates: the W3 copy of R03-R04 and the second R10-R12 row = 2.
    // 15 - 2 = 13 distinct (pair, work) rows, one of them (W10, no year) in no window.
    val c = report.counters
    assertEquals(c("job2.pairs.read"), 17L)
    assertEquals(c("job2.pairs.selfPairsDropped"), 1L)
    assertEquals(c("job2.pairs.keptBeforeDeduplication"), 15L)
    assertEquals(c("job2.pairs.duplicateRowsCollapsed"), 2L)
    assertEquals(c("job2.pairs.distinctPairWork"), 13L)
    assertEquals(c("job2.pairs.withoutYearExcludedFromWindows"), 1L)
    assertEquals(c("job2.edges[window=all]"), 11L)
    assertEquals(c("job2.edges[window=2023]"), 7L)
    assertEquals(c("job2.edges[window=2024]"), 5L)
    // no edge joins a node to itself
    assertEquals(
      rows(run.result.graph.edges).count(x => x.getAs[String]("nodeA") == x.getAs[String]("nodeB")),
      0
    )
  }

  test("job 2: canonical pair order and a stable edge ID") {
    val all = rows(run.result.graph.edges.filter(col("window") === "all"))
    assert(all.forall(x => x.getAs[String]("nodeA") < x.getAs[String]("nodeB")))
    // U1 is a mention ID ("sc-mention:..."), which sorts after "dblp:...", so it is the second end
    val u = all.filter(_.getAs[String]("nodeB") == U1)
    assertEquals(u.map(_.getAs[String]("nodeA")), List(r(5)))
    val first = all.minBy(x => (x.getAs[String]("nodeA"), x.getAs[String]("nodeB")))
    assertEquals(
      first.getAs[String]("edgeId"),
      StableIds.coauthorEdgeId(r(1), r(2), TimeWindow(1, 9999), run.ctx.graphVersion)
    )
    // the edge to the unresolved node is marked: the resolved-only graph excludes it
    assert(!u.head.getAs[Boolean]("bothResolved"))
    assertEquals(all.count(_.getAs[Boolean]("bothResolved")), 10)
    assert(all.forall(_.getAs[String]("runId") == run.ctx.runId))
  }

  test("job 2: oversize pairs are read only when asked for") {
    // The fixture's oversize output holds one extra pair, R01-R06 on W01 (2023). Asked for, it adds
    // one edge to windows all and 2023: 11 + 1 = 12 and 7 + 1 = 8. Window 2024 is unchanged (5).
    val with2 = SparkTest.runFixture(SparkTest.jobParams(includeOversizePairs = true))
    val c = with2.result.report.counters
    assertEquals(c("job2.edges[window=all]"), 12L)
    assertEquals(c("job2.edges[window=2023]"), 8L)
    assertEquals(c("job2.edges[window=2024]"), 5L)
    assertNotEquals(with2.ctx.runId, run.ctx.runId)
  }

  // ---------------------------------------------------------------------------------------------
  // Job 3
  // ---------------------------------------------------------------------------------------------

  private case class Mx(p: Long, c: Long, t: Long, a: Double, m: Long, mw: List[String], wd: Long)

  private def metricsOf(window: String): Map[String, Mx] =
    rows(run.result.metrics.filter(col("window") === window)).map { x =>
      x.getAs[String]("nodeId") -> Mx(
        x.getAs[Long]("publicationCount"),
        x.getAs[Long]("distinctCoauthorCount"),
        x.getAs[Long]("totalCoauthorOccurrences"),
        x.getAs[Double]("averageCoauthorsPerPaper"),
        x.getAs[Long]("maxCoauthorsOnOnePaper"),
        x.getAs[Seq[String]]("maxCoauthorWorkIds").toList,
        x.getAs[Long]("weightedDegree")
      )
    }.toMap

  test("job 3: window all, P C T A M W and the works responsible for M, by hand") {
    // Coauthors on a paper = team size - 1. W (weighted degree) = sum of the joint publication counts
    // of the node's edges. Counts from the table of works, W10 (no year) excluded.
    val got = metricsOf("all")
    val expected = Map(
      // R01: W01 (2 coauthors), W02 (1). Coauthors R02, R03. W = R01R02 (2) + R01R03 (1) = 3
      r(1) -> Mx(2, 2, 3, 1.5, 2, List(w("W01")), 3),
      r(2) -> Mx(2, 2, 3, 1.5, 2, List(w("W01")), 3),
      // R03: W01 (2), W03 (1); W10 is outside every window. Coauthors R01, R02, R04. W = 1+1+1 = 3
      r(3) -> Mx(2, 3, 3, 1.5, 2, List(w("W01")), 3),
      // R04: W03 (1), W04 (1): both papers reach the maximum 1. Coauthors R03, R05. W = 2
      r(4) -> Mx(2, 2, 2, 1.0, 1, List(w("W03"), w("W04")), 2),
      // R05: W04 (1), W09 (1). Coauthors R04 and U1. W = 2
      r(5) -> Mx(2, 2, 2, 1.0, 1, List(w("W04"), w("W09")), 2),
      // R06, R07, R08: W05 only, 2 coauthors each. W = 2
      r(6) -> Mx(1, 2, 2, 2.0, 2, List(w("W05")), 2),
      r(7) -> Mx(1, 2, 2, 2.0, 2, List(w("W05")), 2),
      r(8) -> Mx(1, 2, 2, 2.0, 2, List(w("W05")), 2),
      // R09: W06 (1). R10: W06 (1), W08 (1: R12 counted once). Coauthors R09, R12. W = 2
      r(9) -> Mx(1, 1, 1, 1.0, 1, List(w("W06")), 1),
      r(10) -> Mx(2, 2, 2, 1.0, 1, List(w("W06"), w("W08")), 2),
      // R11: a solo paper W07: no coauthors, M = 0 and W07 is responsible. A_r = 0.
      r(11) -> Mx(1, 0, 0, 0.0, 0, List(w("W07")), 0),
      // R12: W08, one coauthor (R10) after the two R12 mentions merge. W = 1
      r(12) -> Mx(1, 1, 1, 1.0, 1, List(w("W08")), 1),
      // U1: W09 (1), coauthor R05. W = 1
      U1 -> Mx(1, 1, 1, 1.0, 1, List(w("W09")), 1)
    )
    assertEquals(got, expected)
    // 13 nodes. Handshake by hand: 11 edges, so the C sum is 22 (2+2+3+2+2+2+2+2+1+2+0+1+1);
    // 12 joint publications, so the W sum is 24 (3+3+3+2+2+2+2+2+1+2+0+1+1).
    assertEquals(got.size, 13)
    assertEquals(got.values.map(_.c).sum, 22L)
    assertEquals(got.values.map(_.wd).sum, 24L)
  }

  test("job 3: window 2023 has 8 nodes and window 2024 has 8 nodes") {
    // 2023 works W01 (R01 R02 R03), W03 (R03 R04), W05 (R06 R07 R08), W07 (R11).
    val g23 = metricsOf("2023")
    assertEquals(
      g23,
      Map(
        r(1) -> Mx(1, 2, 2, 2.0, 2, List(w("W01")), 2),
        r(2) -> Mx(1, 2, 2, 2.0, 2, List(w("W01")), 2),
        r(3) -> Mx(2, 3, 3, 1.5, 2, List(w("W01")), 3),
        r(4) -> Mx(1, 1, 1, 1.0, 1, List(w("W03")), 1),
        r(6) -> Mx(1, 2, 2, 2.0, 2, List(w("W05")), 2),
        r(7) -> Mx(1, 2, 2, 2.0, 2, List(w("W05")), 2),
        r(8) -> Mx(1, 2, 2, 2.0, 2, List(w("W05")), 2),
        r(11) -> Mx(1, 0, 0, 0.0, 0, List(w("W07")), 0)
      )
    )
    // 2024 works W02 (R01 R02), W04 (R04 R05), W06 (R09 R10), W08 (R12 R10), W09 (R05 U1).
    // R01 and R02 now have one paper (the 2023 paper W01 is outside the window).
    val g24 = metricsOf("2024")
    assertEquals(
      g24,
      Map(
        r(1) -> Mx(1, 1, 1, 1.0, 1, List(w("W02")), 1),
        r(2) -> Mx(1, 1, 1, 1.0, 1, List(w("W02")), 1),
        r(4) -> Mx(1, 1, 1, 1.0, 1, List(w("W04")), 1),
        r(5) -> Mx(2, 2, 2, 1.0, 1, List(w("W04"), w("W09")), 2),
        r(9) -> Mx(1, 1, 1, 1.0, 1, List(w("W06")), 1),
        r(10) -> Mx(2, 2, 2, 1.0, 1, List(w("W06"), w("W08")), 2),
        r(12) -> Mx(1, 1, 1, 1.0, 1, List(w("W08")), 1),
        U1 -> Mx(1, 1, 1, 1.0, 1, List(w("W09")), 1)
      )
    )
  }

  test("job 3: every row carries its window, the metric version and the run ID") {
    val all = rows(run.result.metrics)
    assertEquals(all.size, 13 + 8 + 8)
    assert(all.forall(_.getAs[String]("metricVersion") == SparkVersions.Metric))
    assert(all.forall(_.getAs[String]("runId") == run.ctx.runId))
    // the six measures are six columns, there is no combined score column
    val names = run.result.metrics.columns.toSet
    assert(
      Set(
        "publicationCount",
        "distinctCoauthorCount",
        "totalCoauthorOccurrences",
        "averageCoauthorsPerPaper",
        "maxCoauthorsOnOnePaper",
        "maxCoauthorWorkIds",
        "weightedDegree"
      ).subsetOf(names)
    )
    assert(!names.exists(_.toLowerCase.contains("score")))
    assertEquals(report.invariantFailures("job3.handshake.degreeSumsDifferFromEdgeTotals"), 0L)
  }

  // ---------------------------------------------------------------------------------------------
  // Job 4
  // ---------------------------------------------------------------------------------------------

  private case class S(
      nodes: Long,
      edges: Long,
      comps: Long,
      largest: Long,
      fraction: Double,
      singles: Long,
      largestId: String
  )

  private def summaryOf(window: String, scope: String): S = {
    val x = rows(
      run.result.components.summary.filter(col("window") === window && col("scope") === scope)
    ).head
    S(
      x.getAs[Long]("nodeCount"),
      x.getAs[Long]("edgeCount"),
      x.getAs[Long]("componentCount"),
      x.getAs[Long]("largestComponentSize"),
      x.getAs[Double]("largestComponentFraction"),
      x.getAs[Long]("singletonCount"),
      x.getAs[String]("largestComponentId")
    )
  }

  test("job 4: components of window all over all nodes and over resolved nodes only") {
    // All nodes: {R01 R02 R03 R04 R05 U1} 6, {R06 R07 R08} 3, {R09 R10 R12} 3, {R11} 1.
    // 13 nodes, 11 edges, 4 components, largest 6 (id = smallest member R01), 6/13, 1 singleton.
    assertEquals(summaryOf("all", "all"), S(13, 11, 4, 6, 6.0 / 13.0, 1, r(1)))
    // Resolved only (U1 and its edge removed): {R01..R05} 5, {R06 R07 R08} 3, {R09 R10 R12} 3,
    // {R11} 1. 12 nodes, 10 edges, 4 components, largest 5, 5/12, 1 singleton.
    assertEquals(summaryOf("all", "resolved"), S(12, 10, 4, 5, 5.0 / 12.0, 1, r(1)))
  }

  test("job 4: components of windows 2023 and 2024") {
    // 2023: {R01 R02 R03 R04} 4, {R06 R07 R08} 3, {R11} 1: 8 nodes, 7 edges, 3 components, largest 4,
    // 4/8, 1 singleton. No unresolved node in 2023, so the resolved scope is the same.
    assertEquals(summaryOf("2023", "all"), S(8, 7, 3, 4, 0.5, 1, r(1)))
    assertEquals(summaryOf("2023", "resolved"), S(8, 7, 3, 4, 0.5, 1, r(1)))
    // 2024: {R01 R02} 2, {R04 R05 U1} 3, {R09 R10 R12} 3: 8 nodes, 5 edges, 3 components, largest 3
    // (a tie of two components of size 3, the smaller ID R04 is reported), 3/8, no singleton.
    assertEquals(summaryOf("2024", "all"), S(8, 5, 3, 3, 3.0 / 8.0, 0, r(4)))
    // 2024 resolved: U1 leaves, so {R04 R05} 2: {R01 R02} 2, {R04 R05} 2, {R09 R10 R12} 3.
    // 7 nodes, 4 edges, 3 components, largest 3 (R09), 3/7, no singleton.
    assertEquals(summaryOf("2024", "resolved"), S(7, 4, 3, 3, 3.0 / 7.0, 0, r(9)))
  }

  test("job 4: membership carries component ID and size, and covers every node once") {
    val m = rows(
      run.result.components.membership.filter(col("window") === "all" && col("scope") === "all")
    ).map(x =>
      x.getAs[String]("nodeId") -> ((
        x.getAs[String]("componentId"),
        x.getAs[Long]("componentSize")
      ))
    ).toMap
    assertEquals(m.size, 13)
    assertEquals(m(U1), (r(1), 6L))
    assertEquals(m(r(5)), (r(1), 6L))
    assertEquals(m(r(8)), (r(6), 3L))
    assertEquals(m(r(12)), (r(9), 3L))
    assertEquals(m(r(11)), (r(11), 1L))
    // components table: 4 components over all nodes in window all
    val comps = rows(
      run.result.components.components.filter(col("window") === "all" && col("scope") === "all")
    ).map(x => x.getAs[String]("componentId") -> x.getAs[Long]("componentSize")).toMap
    assertEquals(comps, Map(r(1) -> 6L, r(6) -> 3L, r(9) -> 3L, r(11) -> 1L))
    assertEquals(report.invariantFailures("job4.componentMembershipDiffersFromNodeSet"), 0L)
  }

  test("job 4: the fraction and singleton counts are in the run report") {
    assertEquals(report.ratios("job4.largestComponentFraction[window=all,scope=all]"), 6.0 / 13.0)
    assertEquals(report.counters("job4.singletons[window=all,scope=all]"), 1L)
    assertEquals(report.counters("job4.components[window=2024,scope=resolved]"), 3L)
  }

  test("no invariant fails on the fixture") {
    assertEquals(report.invariantFailures.filter(_._2 != 0L), Map.empty[String, Long])
    assert(report.allInvariantsHold)
  }
}
