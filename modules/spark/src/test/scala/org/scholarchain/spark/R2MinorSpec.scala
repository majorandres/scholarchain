package org.scholarchain.spark

import org.apache.spark.sql.functions.col
import org.apache.spark.sql.{DataFrame, Row}

import java.nio.charset.StandardCharsets
import java.nio.file.Files

/** Repair-01, wave R2, item 5 (P6-07): the minor findings 5, 6, 8, 11 and 12. Findings 9 is in
  * [[R2SnapshotSpec]]. Every expected value is counted by hand from the fixture in [[MiniFixtures]]
  * and its comment.
  */
class R2MinorSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(10, "min")

  private val spark = SparkTest.spark
  import spark.implicits._

  private def r(i: Int): String = Fixture.r(i)
  private def rows(df: DataFrame): List[Row] = df.collect().toList // fixture-sized

  // ---- finding 5: an allow-list of the accepting match paths ---------------------------------

  test("finding 5: the accepting paths are the four of E6, and nothing else is resolved") {
    assertEquals(CanonicalBuilder.AcceptingPaths.toSet, MiniFixtures.acceptingPaths.toSet)
    assertEquals(CanonicalBuilder.AcceptingPaths.size, 4)
  }

  test("finding 5: a mention with an unknown match path is not merged, and the run says so") {
    // R06's only mention (in X4) gets a path that no policy defines. Under the allow-list it is not
    // resolved, so it is its own node: 6 resolved researchers (R01 to R05 and R07) and 1 unresolved
    // (the R06 mention). Under the old deny-list it counted as resolved (7 resolved, 0 unresolved).
    val mention = Fixture.mid("R06-X4")
    val l = SparkTest.loadParts(
      MiniFixtures.oversizeParts,
      afterWrite = root => {
        val f = root.resolve("er").resolve("assignments").resolve("part-r-00000.json")
        val lines = new String(Files.readAllBytes(f), StandardCharsets.UTF_8).split("\n").toList
        val changed = lines.map { line =>
          if (line.contains("\"entityId\":\"" + mention + "\""))
            line.replace(
              "\"matchPath\":\"exact_id\"",
              "\"matchPath\":\"" + MiniFixtures.UnknownPath + "\""
            )
          else line
        }
        assert(changed != lines, "the fixture line was not changed")
        Files.write(f, (changed.mkString("\n") + "\n").getBytes(StandardCharsets.UTF_8))
      }
    )
    val rep = new RunReport
    val canon = CanonicalBuilder.build(l.in, l.ctx, rep)
    val nodes = rows(canon.researchers).map(x => x.getAs[String]("nodeId") -> x).toMap
    assertEquals(nodes.size, 7)
    assert(nodes.contains(mention), nodes.keys.toString)
    assert(!nodes.contains(r(6)), "R06 must not be a node: its only mention is not resolved")
    assert(!nodes(mention).getAs[Boolean]("resolved"))
    assertEquals(rep.counters("job1.researchers.resolved"), 6L)
    assertEquals(rep.counters("job1.researchers.unresolved"), 1L)
    // the unknown value is counted as an invariant violation, not hidden
    assertEquals(rep.invariantFailures("job1.assignments.unknownMatchPath"), 1L)
  }

  test("finding 5: with only known paths no assignment is unknown") {
    val l = SparkTest.loadParts(MiniFixtures.oversizeParts)
    val rep = new RunReport
    CanonicalBuilder.build(l.in, l.ctx, rep)
    assertEquals(rep.invariantFailures("job1.assignments.unknownMatchPath"), 0L)
  }

  // ---- findings 6 and 11: one reject row per author-paper row, and every reason has a case ----

  private lazy val rejectRun: (Map[(String, String), Int], RunReport, DataFrame) = {
    val l = SparkTest.loadParts(MiniFixtures.rejectParts)
    val rep = new RunReport
    val canon = CanonicalBuilder.build(l.in, l.ctx, rep)
    val graph = CoauthorGraphBuilder.build(spark, l.in, canon, l.ctx, rep)
    val all = canon.rejects.unionByName(graph.rejects)
    val byKey = rows(all)
      .map(x => (x.getAs[String]("stage"), x.getAs[String]("reason")))
      .groupBy(identity)
      .mapValues(_.size)
      .toMap
    (byKey, rep, all)
  }

  test("findings 6 and 11: each reject reason has a fixture case, counted by hand") {
    // Works (see MiniFixtures.rejectWorks): Y1 normal; Y2 assigned but no work record; Y3 a record but
    // no ER assignment for the work; Y4 a record-less work with no assignment, with R05 and a ghost.
    //  works/WORK_NOT_IN_ER: the J09 work records with no assignment: Y3 (1).
    //  authored/WORK_NODE_MISSING: Y2 is assigned but has no record: its 2 author-paper rows (2).
    //  authored/WORK_NOT_IN_ER: Y3 (2 rows) and the R05 row of Y4 (1) = 3.
    //  authored/MENTION_AND_WORK_NOT_IN_ER: the Y4 ghost row has neither a mention nor a work
    //    assignment: one row (1). (It was two rows, MENTION_NOT_IN_ER and WORK_NOT_IN_ER, and the
    //    WORK_NOT_IN_ER count was 4.)
    //  affiliations/RESEARCHER_NODE_MISSING: the ORCID subject is not a node (1).
    //  coauthor-graph/PAIR_WORK_NODE_MISSING: the Y2 pair (R01, R02) (1).
    //  coauthor-graph/PAIR_WORK_NOT_IN_ER: the Y3 pair (R03, R04) (1).
    //  Y4 has no pair (the ghost has no assignment). Total 1 + 2 + 3 + 1 + 1 + 1 + 1 = 10.
    val (byKey, _, _) = rejectRun
    assertEquals(
      byKey,
      Map(
        ("works", "WORK_NOT_IN_ER") -> 1,
        ("authored", "WORK_NODE_MISSING") -> 2,
        ("authored", "WORK_NOT_IN_ER") -> 3,
        ("authored", "MENTION_AND_WORK_NOT_IN_ER") -> 1,
        ("affiliations", "RESEARCHER_NODE_MISSING") -> 1,
        ("coauthor-graph", "PAIR_WORK_NODE_MISSING") -> 1,
        ("coauthor-graph", "PAIR_WORK_NOT_IN_ER") -> 1
      )
    )
  }

  test("finding 6: the counters have one count per reason and the totals do not double count") {
    val (_, rep, all) = rejectRun
    assertEquals(rep.counters("job1.rejects.total"), 8L) // 10 minus the 2 pair rows of job 2
    assertEquals(rep.counters("job2.rejects.total"), 2L)
    assertEquals(rep.counters("job1.rejects.authored.MENTION_AND_WORK_NOT_IN_ER"), 1L)
    assertEquals(rep.counters("job1.rejects.authored.WORK_NOT_IN_ER"), 3L)
    assertEquals(all.count(), 10L)
    // the ghost row: its entity is the mention, its work is Y4
    val g = rows(all.filter(col("reason") === "MENTION_AND_WORK_NOT_IN_ER")).head
    assertEquals(g.getAs[String]("entityId"), Fixture.mid("GHOST-Y4"))
    assertEquals(g.getAs[String]("workId"), Fixture.W("Y4"))
  }

  test("finding 11: the reject fixture keeps what is valid, and every violation row is kept") {
    val l = SparkTest.loadParts(MiniFixtures.rejectParts)
    val canon = CanonicalBuilder.build(l.in, l.ctx, new RunReport)
    // Y1 is the only canonical work with a record and an assignment: 1 work, 2 authored edges
    assertEquals(canon.works.count(), 1L)
    assertEquals(canon.authored.count(), 2L)
    // 5 researcher nodes: R01 (2 mentions), R02 (2), R03, R04, R05
    assertEquals(canon.researchers.count(), 5L)
  }

  // ---- finding 8: the limits are in the manifest ---------------------------------------------

  test("finding 8: the manifest methods carry their limits") {
    val ctx = SparkTest.default.ctx
    val m = RunManifestWriter.methods(ctx)
    def limits(k: String): List[String] = m(k)("limits").arr.map(_.str).toList
    List("components", "communities", "bridges", "kcore", "paths", "semanticSummaries").foreach {
      k =>
        assert(limits(k).nonEmpty, k)
        assert(limits(k).forall(_.nonEmpty), k)
    }
    assert(limits("communities").exists(_.contains("no convergence guarantee")))
    assert(limits("communities").exists(_.contains("resolved")))
    assert(limits("bridges").exists(_.contains("participation coefficient is biased")))
    assert(limits("bridges").exists(_.contains("scope all")))
    assert(limits("kcore").exists(_.contains("clique")))
    assert(limits("kcore").exists(_.contains("oversize")))
    assert(limits("paths").exists(_.contains("lower bound")))
    assert(limits("paths").exists(_.contains("largest component")))
    assert(limits("components").exists(_.contains("oversize")))
    assert(limits("semanticSummaries").exists(_.contains("widest window")))
    // the communities entry names both scopes
    assertEquals(m("communities")("scopes").arr.map(_.str).toList, List("all", "resolved"))
  }

  // ---- finding 12: vertex IDs are unique across the vertex files --------------------------------

  private def vertexFrame(ids: String*): DataFrame = ids.toList.toDF("~id")
  private def edgeFrame(rows: (String, String, String)*): DataFrame =
    rows.toList.toDF("~id", "~from", "~to")

  test("finding 12: a researcher ID equal to a work ID is an invariant violation") {
    val rep = new RunReport
    GraphOutputs.neptuneInvariants(
      rep,
      vertexFrame("a", "b", "shared"),
      vertexFrame("w1", "shared"),
      edgeFrame(("e1", "w1", "a")),
      edgeFrame(("c1", "a", "b"))
    )
    assertEquals(rep.invariantFailures("job11.neptune.vertexIdsSharedAcrossFiles"), 1L)
    // the per-file check does not see it: each file alone has unique IDs
    assertEquals(rep.invariantFailures("job11.neptune.duplicateIds"), 0L)
  }

  test("finding 12: distinct vertex IDs give 0, and the check is on the real run's key list") {
    val rep = new RunReport
    GraphOutputs.neptuneInvariants(
      rep,
      vertexFrame("a", "b"),
      vertexFrame("w1", "w2"),
      edgeFrame(("e1", "w1", "a")),
      edgeFrame(("c1", "a", "b"))
    )
    assertEquals(rep.invariantFailures("job11.neptune.vertexIdsSharedAcrossFiles"), 0L)
    assert(rep.allInvariantsHold)
  }
}
