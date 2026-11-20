package org.scholarchain.spark

import org.apache.spark.sql.functions._
import org.apache.spark.sql.{DataFrame, SparkSession}
import org.apache.spark.storage.StorageLevel

/** Coreness of every node, and the number of peeling rounds the loop ran. */
final case class CorenessRun(coreness: DataFrame, rounds: Int, maxK: Int)

/** Job 8: coreness by iterative degree pruning (S4).
  *
  * The k-core of a graph is its largest subgraph in which every node has at least k neighbours
  * inside the subgraph. The coreness of a node is the largest k for which the node is in the
  * k-core. Method (peeling): for k = 1, 2, 3, ... repeat "count each remaining node's neighbours
  * among the remaining nodes, remove every node with fewer than k, and give it coreness k - 1"
  * until a round removes nothing, then go to the next k. A node removed at level k has coreness k - 1.
  * A node with no coauthor has coreness 0.
  *
  * All windows run in the same loop (the window is part of every key). Each round is one join, one
  * aggregate and one count on the driver, and the remaining-node table and the result table are
  * reliably checkpointed each round into `cfg.spark.checkpointDir/run=<run>`, so the lineage does
  * not grow with the rounds. The driver never holds the graph.
  *
  * Parameters: none beyond the windows and the checkpoint directory. The number of rounds is the
  * sum over k of the rounds needed at each level; it is reported (`job8.rounds`).
  *
  * Limits: (1) edges are unweighted: the joint publication count is ignored, so two researchers
  * with one shared paper count like two with twenty. (2) A paper with n authors gives every pair of
  * them an edge, so one large team makes an n-clique and raises coreness to at least n - 1 for its
  * members. Coreness therefore measures "inside a dense subgraph", and a dense subgraph can be a
  * single big paper. (3) The result is a per-window measure; coreness of two windows is not
  * comparable without the inclusion rule. (4) Peeling by rounds is O(rounds) Spark jobs; with a
  * long chain of low-degree nodes the number of rounds can grow, which is the cost of the method.
  */
object KCoreJob {

  val Stage: String = "kcore"

  /** `nodes` has `window`, `nodeId`; `edges` has `window`, `nodeA`, `nodeB`. Returns `window`,
    * `nodeId`, `coreness` for every node of `nodes`.
    */
  def coreness(nodes: DataFrame, edges: DataFrame): CorenessRun = {
    val start = nodes.select("window", "nodeId").distinct()
    val resultPartitions = nodes.sparkSession.conf.get("spark.sql.shuffle.partitions").toInt
    var active = Iterative.cp(start)
    // The directed edges whose two ends are both in `active`. It shrinks as nodes are removed, so a
    // late round costs in proportion to the remaining graph, not to the whole graph (a round on the
    // full edge set took about 12 s on the real run, for about 1000 rounds).
    def restrictTo(e: DataFrame, a: DataFrame): DataFrame =
      e.join(a.select(col("window"), col("nodeId").as("src")), Seq("window", "src"))
        .join(a.select(col("window"), col("nodeId").as("dst")), Seq("window", "dst"))
    var dir = Iterative.cp(restrictTo(Iterative.directed(edges), active))
    var done = Iterative.cp(start.limit(0).withColumn("coreness", lit(0)))
    var remaining = active.count()
    var k = 1
    var rounds = 0
    while (remaining > 0L) {
      var stable = false
      while (!stable) {
        rounds += 1
        val degrees = dir
          .groupBy(col("window"), col("src").as("nodeId"))
          .agg(count(lit(1)).as("degree"))
        val withDegree = active
          .join(degrees, Seq("window", "nodeId"), "left")
          .select(col("window"), col("nodeId"), coalesce(col("degree"), lit(0L)).as("degree"))
          .persist(StorageLevel.MEMORY_AND_DISK)
        val removed = withDegree.filter(col("degree") < k.toLong)
        val removedCount = removed.count()
        if (removedCount == 0L) stable = true
        else {
          // coalesce (a narrow merge, no shuffle) keeps `done` at a bounded number of partitions.
          // Without it each round's checkpoint adds its partitions to the union, so round n reads
          // n times as many tasks (9600 tasks at round 48 on the real run).
          done = Iterative.cp(
            done
              .unionByName(
                removed.select(col("window"), col("nodeId"), lit(k - 1).as("coreness"))
              )
              .coalesce(resultPartitions)
          )
          active =
            Iterative.cp(withDegree.filter(col("degree") >= k.toLong).select("window", "nodeId"))
          dir = Iterative.cp(restrictTo(dir, active))
          remaining -= removedCount
        }
        withDegree.unpersist()
      }
      if (remaining > 0L) k += 1
    }
    CorenessRun(done, rounds, k - 1)
  }

  def build(
      spark: SparkSession,
      nodes: DataFrame,
      edges: DataFrame,
      ctx: RunContext,
      report: RunReport
  ): DataFrame = {
    Iterative.ensureCheckpointDir(spark, ctx)
    val run = coreness(nodes, edges)
    val kcore = nodes
      .select("window", "windowStart", "windowEnd", "nodeId", "resolved")
      .join(run.coreness, Seq("window", "nodeId"))
      .select(
        col("nodeId"),
        col("resolved"),
        col("window"),
        col("windowStart"),
        col("windowEnd"),
        col("coreness"),
        lit(ctx.metricVersion).as("metricVersion"),
        lit(ctx.runId).as("runId")
      )
      .persist(StorageLevel.MEMORY_AND_DISK)
    report.count("job8.rounds", run.rounds.toLong)
    kcore
      .groupBy("window")
      .agg(count(lit(1)).as("rows"), max("coreness").as("maxCoreness"))
      .collect() // bounded: one row per window
      .foreach { r =>
        val k = "[window=" + r.getString(0) + "]"
        report.count("job8.rows" + k, r.getLong(1))
        report.count("job8.maxCoreness" + k, r.getInt(2).toLong)
      }
    kcore
      .groupBy("window", "coreness")
      .agg(count(lit(1)).as("n"))
      .collect() // bounded: windows x distinct coreness values (at most the maximum degree)
      .foreach { r =>
        report.count(
          "job8.nodes[window=" + r.getString(0) + ",coreness=" + r.getInt(1) + "]",
          r.getLong(2)
        )
      }
    report.invariant(
      "job8.nodesWithoutCoreness",
      nodes
        .select("window", "nodeId")
        .join(run.coreness, Seq("window", "nodeId"), "left_anti")
        .count()
    )
    // coreness never exceeds the degree (the node needs that many neighbours in its own core)
    if (nodes.columns.contains("distinctCoauthorCount"))
      report.invariant(
        "job8.corenessAboveDegree",
        kcore
          .join(nodes.select("window", "nodeId", "distinctCoauthorCount"), Seq("window", "nodeId"))
          .filter(col("coreness") > col("distinctCoauthorCount"))
          .count()
      )
    kcore
  }
}
