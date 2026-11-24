package org.scholarchain.spark

import org.apache.spark.sql.DataFrame

/** Decision K22 (phase 14, run 6): peeling needed 438 rounds on the phase-06 local tier-main runs
  * and was cancelled after about 9 rounds on EMR run 6. The h-index iteration must give the same
  * coreness in a number of rounds that does not grow with the number of distinct k.
  *
  * Graph N: disjoint (not nested) cliques K2, K3, ..., K8 (window `all`). A clique Kn has coreness
  * n - 1 for each of its n nodes (counted by hand: each node has n - 1 neighbours in the clique and
  * no larger set of nodes works). Peeling needs a pass for each k = 1 .. 8 and at least one more
  * pass in each level where something is removed, so at least 15 rounds. The h-index iteration
  * starts at the degree, which is already the coreness, so it needs the degree pass and one sweep
  * that changes nothing: 2 rounds.
  *
  * Graph L (lollipop, windows `a` and `b` with the same shape): K5 on h1..h5 (coreness 4), a tail
  * h5-t1-t2-t3-t4-t5 (coreness 1 each), and a node z with no edge (coreness 0). The tail must
  * propagate inward one step per sweep: the final values are counted by hand above.
  */
class K22CorenessSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(10, "min")

  private val spark = SparkTest.spark
  import spark.implicits._

  private lazy val ctx: RunContext = RunContext.create(
    TestIds.identity,
    SparkTest.sparkConfig(Fixture.tempDir("sc-k22-").resolve("checkpoints").toString),
    SparkTest.jobParams()
  )

  private def nodeFrame(ids: List[(String, String)]): DataFrame =
    ids.toDF("window", "nodeId")

  private def edgeFrame(es: List[(String, String, String)]): DataFrame =
    es.map { case (w, a, b) => (w, if (a < b) a else b, if (a < b) b else a) }
      .toDF("window", "nodeA", "nodeB")

  private def clique(w: String, prefix: String, n: Int): List[(String, String, String)] =
    (for (i <- 1 to n; j <- (i + 1) to n) yield (w, prefix + i, prefix + j)).toList

  private def got(df: DataFrame): Map[(String, String), Int] =
    df.collect().map(r => (r.getString(0), r.getString(1)) -> r.getInt(2)).toMap

  test("K22: manifest methods.kcore names the h-index iteration and what job8.rounds counts") {
    val m = RunManifestWriter.methods(ctx)("kcore")("method").str
    assert(m.contains("h-index iteration"), m)
    assert(m.contains("2016"), m)
    assert(m.contains("job8.rounds counts the degree pass plus the h-index sweeps"), m)
    assert(m.contains("final sweep that changes nothing"), m)
    assert(!m.contains("pruning"), m)
  }

  test("K22: disjoint cliques K2..K8: coreness n - 1, in 2 rounds where peeling needs over 15") {
    Iterative.ensureCheckpointDir(spark, ctx)
    val sizes = (2 to 8).toList
    val nodes = nodeFrame(sizes.flatMap(n => (1 to n).map(i => ("all", "k" + n + "_" + i))))
    val edges = edgeFrame(sizes.flatMap(n => clique("all", "k" + n + "_", n)))
    val run = KCoreJob.coreness(nodes, edges)
    val expected =
      sizes.flatMap(n => (1 to n).map(i => ("all", "k" + n + "_" + i) -> (n - 1))).toMap
    assertEquals(got(run.coreness), expected)
    assertEquals(run.maxK, 7)
    assert(run.rounds <= 3, "h-index rounds: " + run.rounds)
    // negative check: the old method gives the same values in many more rounds
    val old = PeelingOracle.corenessByPeeling(nodes, edges)
    assertEquals(got(old.coreness), expected)
    assert(old.rounds >= 15, "peeling rounds: " + old.rounds)
    assert(old.rounds > run.rounds * 5)
  }

  test("K22: lollipop in two windows: hand values, equal to peeling, empty graph handled") {
    Iterative.ensureCheckpointDir(spark, ctx)
    val ws = List("a", "b")
    val hs = (1 to 5).map("h" + _).toList
    val ts = (1 to 5).map("t" + _).toList
    val nodes = nodeFrame(ws.flatMap(w => (hs ++ ts :+ "z").map(n => (w, n))))
    val tail = ("h5" :: ts).sliding(2).map(p => p.head -> p(1)).toList
    val edges =
      edgeFrame(ws.flatMap(w => clique(w, "h", 5) ++ tail.map { case (x, y) => (w, x, y) }))
    val run = KCoreJob.coreness(nodes, edges)
    val expected = ws.flatMap { w =>
      hs.map(n => (w, n) -> 4) ++ ts.map(n => (w, n) -> 1) :+ ((w, "z") -> 0)
    }.toMap
    assertEquals(got(run.coreness), expected)
    assertEquals(got(PeelingOracle.corenessByPeeling(nodes, edges).coreness), expected)
    assertEquals(run.maxK, 4)
    // the tail's value 2 (a degree) falls to 1 one step per sweep, from the far end inward
    assert(run.rounds >= 4 && run.rounds <= 8, "rounds: " + run.rounds)
    // no node at all: no rounds beyond the degree pass and one empty sweep, maxK 0
    val none = KCoreJob.coreness(nodes.limit(0), edges.limit(0))
    assertEquals(none.coreness.count(), 0L)
    assertEquals(none.maxK, 0)
  }
}
