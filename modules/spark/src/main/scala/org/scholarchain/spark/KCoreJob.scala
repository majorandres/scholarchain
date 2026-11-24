package org.scholarchain.spark

import org.apache.spark.sql.functions._
import org.apache.spark.sql.{DataFrame, SparkSession}
import org.apache.spark.storage.StorageLevel

/** Coreness of every node, and the number of rounds the loop ran: the degree pass plus every
  * h-index sweep, including the final sweep that changes nothing.
  */
final case class CorenessRun(coreness: DataFrame, rounds: Int, maxK: Int)

/** Job 8: coreness by the distributed h-index iteration (S4; Montresor et al. 2013, Lu et al.
  * 2016).
  *
  * The k-core of a graph is its largest subgraph in which every node has at least k neighbours
  * inside the subgraph. The coreness of a node is the largest k for which the node is in the
  * k-core. Method: every node starts with its degree as its value (0 without a coauthor). Each
  * round replaces every node's value by the h-index of its neighbours' values (the largest h such
  * that h neighbours have a value of at least h). Values never increase, and the iteration stops
  * when a round changes nothing; the fixed point is exactly the coreness. The same values as
  * level-by-level peeling, in far fewer rounds, because every node updates in every round instead
  * of one level k at a time. (Decision K22: on EMR run 6, dblp-only tier-small, peeling ran at
  * about one round per minute and was cancelled by the stage timeout after about 9 rounds; the
  * phase-06 local tier-main runs needed 438 peeling rounds.)
  *
  * `job8.rounds` counts the degree pass (round 1) plus every h-index sweep, including the last
  * sweep that changes nothing. Each sweep is one join, one aggregate and one count on the driver,
  * and the value table is reliably checkpointed once per sweep into
  * `cfg.spark.checkpointDir/run=<run>`, so the lineage does not grow. All windows run in the same
  * loop (the window is part of every key). The driver holds only the loop counters and one count
  * per sweep, never the edge list or the node list.
  *
  * Parameters: none beyond the windows and the checkpoint directory.
  *
  * Round bound, honestly: the iteration is exact but its worst case is O(n) rounds, for example a
  * path whose degrees must propagate inward from the ends one step per round (peeling needs about
  * as many there). The rounds follow how far a node's degree is from its coreness, not the number
  * of distinct k. The round count on real collaboration graphs is not yet measured. One driver line
  * per round (round number, changed-row count) is printed to stdout; there is no round cap.
  *
  * Limits: (1) edges are unweighted: the joint publication count is ignored, so two researchers
  * with one shared paper count like two with twenty. (2) A paper with n authors gives every pair of
  * them an edge, so one large team makes an n-clique and raises coreness to at least n - 1 for its
  * members. Coreness therefore measures "inside a dense subgraph", and a dense subgraph can be a
  * single big paper. (3) The result is a per-window measure; coreness of two windows is not
  * comparable without the inclusion rule. (4) Each node's neighbour values are collected into one
  * array on the executor holding it, so one node's degree must fit in executor memory.
  */
object KCoreJob {

  val Stage: String = "kcore"

  /** The method text of the run manifest (`methods.kcore.method`). */
  val MethodText: String =
    "distributed h-index iteration (Lu et al. 2016), checkpointed each round; job8.rounds counts " +
      "the degree pass plus the h-index sweeps, including the final sweep that changes nothing"

  /** `nodes` has `window`, `nodeId`; `edges` has `window`, `nodeA`, `nodeB`. Returns `window`,
    * `nodeId`, `coreness` for every node of `nodes`.
    */
  def coreness(nodes: DataFrame, edges: DataFrame): CorenessRun = {
    val start = nodes.select("window", "nodeId").distinct()
    val active = Iterative.cp(start)
    // The directed edges whose two ends are both in `active`, fixed for the whole run.
    val dir = Iterative.cp(
      Iterative
        .directed(edges)
        .join(active.select(col("window"), col("nodeId").as("src")), Seq("window", "src"))
        .join(active.select(col("window"), col("nodeId").as("dst")), Seq("window", "dst"))
    )
    // Sweep 0: the value of a node is its degree (0 without a coauthor).
    val degrees = dir
      .groupBy(col("window"), col("src").as("nodeId"))
      .agg(count(lit(1)).as("degree"))
    var values = Iterative.cp(
      active
        .join(degrees, Seq("window", "nodeId"), "left")
        .select(
          col("window"),
          col("nodeId"),
          coalesce(col("degree"), lit(0L)).cast("int").as("coreness")
        )
    )
    var rounds = 1
    var changed = 1L
    while (changed > 0L) {
      rounds += 1
      // h-index of the neighbours' values: with the values sorted descending, the largest h such
      // that h of them are >= h is max_i min(a_i, i + 1).
      val h = dir
        .join(
          values.select(col("window"), col("nodeId").as("dst"), col("coreness").as("nv")),
          Seq("window", "dst")
        )
        .groupBy(col("window"), col("src").as("nodeId"))
        .agg(sort_array(collect_list(col("nv")), asc = false).as("nvs"))
        .select(
          col("window"),
          col("nodeId"),
          expr("array_max(transform(nvs, (x, i) -> least(x, i + 1)))").as("h")
        )
      val next = values
        .join(h, Seq("window", "nodeId"), "left")
        .select(
          col("window"),
          col("nodeId"),
          col("coreness").as("old"),
          least(col("coreness"), coalesce(col("h"), lit(0))).as("coreness")
        )
        .persist(StorageLevel.MEMORY_AND_DISK)
      changed = next.filter(col("old") =!= col("coreness")).count()
      println("kcore round " + rounds + ": " + changed + " rows changed")
      values = Iterative.cp(next.select("window", "nodeId", "coreness"))
      next.unpersist()
    }
    val maxK = values.agg(max("coreness")).head().get(0) match {
      case null      => 0
      case n: Number => n.intValue()
    }
    CorenessRun(values, rounds, maxK)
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
