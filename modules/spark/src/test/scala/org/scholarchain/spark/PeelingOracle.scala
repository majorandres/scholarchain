package org.scholarchain.spark

import org.apache.spark.sql.functions._
import org.apache.spark.sql.DataFrame
import org.apache.spark.storage.StorageLevel

/** Test oracle: the previous coreness method (decision K22), peeling level by level. One round is
  * one remove-below-k pass; the number of rounds is the sum over k of the rounds needed at each
  * level (438 on the phase-06 local tier-main runs; on EMR run 6 it was cancelled after about 9
  * rounds at about one per minute; which is why `KCoreJob.coreness` no longer uses it). Same
  * values. It lives in the test tree only.
  */
object PeelingOracle {

  def corenessByPeeling(nodes: DataFrame, edges: DataFrame): CorenessRun = {
    val start = nodes.select("window", "nodeId").distinct()
    val resultPartitions = nodes.sparkSession.conf.get("spark.sql.shuffle.partitions").toInt
    var active = Iterative.cp(start)
    // The directed edges whose two ends are both in `active`. It shrinks as nodes are removed.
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
}
