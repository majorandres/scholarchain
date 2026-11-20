package org.scholarchain.spark

import org.apache.spark.sql.functions.col
import org.apache.spark.sql.{DataFrame, SparkSession}

/** Helpers shared by the iterative jobs (label propagation, k-core, BFS).
  *
  * An iterative job builds the next table from the previous one in a loop. Without a cut, the query
  * plan (lineage) grows with every iteration, so each iteration's result is reliably checkpointed
  * (`Dataset.checkpoint`, eager) into `cfg.spark.checkpointDir/run=<run>`. A checkpointed table is
  * also the only thing a failed task needs to re-read, and it keeps the driver's plan small. The
  * driver holds only the loop counters and one count per iteration.
  */
object Iterative {

  /** Sets the run's checkpoint directory. Safe to call more than once. */
  def ensureCheckpointDir(spark: SparkSession, ctx: RunContext): Unit =
    spark.sparkContext.setCheckpointDir(ctx.checkpointDir)

  /** Reliable eager checkpoint: materializes `df` and cuts its lineage. */
  def cp(df: DataFrame): DataFrame = df.checkpoint(true)

  /** Both directions of every undirected edge: columns `window`, `src`, `dst`. `edges` has
    * `window`, `nodeA`, `nodeB`.
    */
  def directed(edges: DataFrame): DataFrame =
    edges
      .select(col("window"), col("nodeA").as("src"), col("nodeB").as("dst"))
      .unionByName(edges.select(col("window"), col("nodeB").as("src"), col("nodeA").as("dst")))

  /** The window with the widest year range, the smallest label among equals. Path, diameter and
    * summary selection use it (jobs 5 and 10), because it is the window that holds the most
    * collaboration evidence (`all` in the default configuration).
    */
  def widest(ctx: RunContext): WindowSpec =
    ctx.windows.reduceLeft((a, b) =>
      if (b.endYear - b.startYear > a.endYear - a.startYear) b else a
    )
}
