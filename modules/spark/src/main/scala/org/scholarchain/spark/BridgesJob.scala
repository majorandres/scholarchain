package org.scholarchain.spark

import org.apache.spark.sql.functions._
import org.apache.spark.sql.{DataFrame, SparkSession}
import org.apache.spark.storage.StorageLevel

/** Job 7: bridge measures per researcher node and window (S4), on the communities of scope `all`
  * (every node), not on the resolved-only communities (P6-04). All four are exact, local to a
  * node's neighbourhood, and need one join and one aggregate. Betweenness centrality is NOT
  * computed: exact betweenness needs all-pairs shortest paths, which this project never computes,
  * and an approximation would need its own sampling parameters and validation. The method list in
  * the manifest says so.
  *
  * Definitions. Let `k_i` be the number of coauthors of node i in the window (its degree, equal to
  * C_r of job 3) and `k_ic` the number of those coauthors that are in community c (the window's own
  * communities from job 6). Let `own(i)` be the community of i.
  *
  *   - `crossCommunityDegree` = sum of `k_ic` over c != own(i): the number of coauthors in another
  *     community.
  *   - `communitiesTouched` = the number of distinct communities among the coauthors of i. The own
  *     community is counted when i has at least one coauthor inside it.
  *   - `externalCommunitiesTouched` = the number of distinct communities other than own(i) among
  *     the coauthors of i. This is "the number of distinct communities directly connected".
  *   - `participationCoefficient` = 1 - sum over c of (k_ic / k_i)^2 (Guimera and Amaral). It is 0
  *     when all coauthors are in one community and approaches 1 when they spread evenly over many.
  *     It is null when k_i = 0 (undefined).
  *
  * Limits: (1) all three depend on the community partition of job 6, so they inherit its limits
  * (local optimum, no convergence guarantee, window-local community IDs). If a window's label
  * propagation did not converge, the bridge values are for the partition after `maxSteps`. (2) They
  * count edges, not joint publications: a coauthor with 20 joint papers counts once. (3) The
  * participation coefficient is biased for small k_i: a node with one coauthor has 0 whichever
  * community it is in, and a node with two coauthors in different communities has 0.5. (4) They
  * measure how a node's direct neighbours are spread, not whether removing the node would
  * disconnect anything (that is betweenness or articulation analysis, not computed). (5) Two
  * windows' values are not comparable without stating that the communities differ per window.
  */
object BridgesJob {

  val Stage: String = "bridges"

  def build(
      spark: SparkSession,
      nodes: DataFrame,
      edges: DataFrame,
      communityMembership: DataFrame,
      ctx: RunContext,
      report: RunReport
  ): DataFrame = {
    // P6-04: bridges are measured on the communities of scope `all` (every node, S2). The
    // membership table also holds scope `resolved`, which is not used here.
    val membership = communityMembership.filter(col("scope") === ComponentsJob.ScopeAll)
    val dir = Iterative.directed(edges)
    val own = membership.select(
      col("window"),
      col("nodeId"),
      col("communityId").as("ownCommunity")
    )
    val perCommunity = dir
      .join(
        membership.select(
          col("window"),
          col("nodeId").as("dst"),
          col("communityId").as("neighbourCommunity")
        ),
        Seq("window", "dst")
      )
      .groupBy(col("window"), col("src").as("nodeId"), col("neighbourCommunity"))
      .agg(count(lit(1)).as("k"))
      .join(own, Seq("window", "nodeId"))
    val agg = perCommunity
      .groupBy("window", "nodeId")
      .agg(
        sum("k").as("degree"),
        sum(when(col("neighbourCommunity") =!= col("ownCommunity"), col("k")).otherwise(0L))
          .as("crossCommunityDegree"),
        count(lit(1)).as("communitiesTouched"),
        sum(when(col("neighbourCommunity") =!= col("ownCommunity"), 1L).otherwise(0L))
          .as("externalCommunitiesTouched"),
        sum(col("k") * col("k")).as("sumSquares")
      )
    val bridges = nodes
      .select("window", "windowStart", "windowEnd", "nodeId", "resolved")
      .join(own, Seq("window", "nodeId"))
      .join(agg, Seq("window", "nodeId"), "left")
      .select(
        col("nodeId"),
        col("resolved"),
        col("window"),
        col("windowStart"),
        col("windowEnd"),
        col("ownCommunity").as("communityId"),
        coalesce(col("degree"), lit(0L)).as("degree"),
        coalesce(col("crossCommunityDegree"), lit(0L)).as("crossCommunityDegree"),
        coalesce(col("communitiesTouched"), lit(0L)).as("communitiesTouched"),
        coalesce(col("externalCommunitiesTouched"), lit(0L)).as("externalCommunitiesTouched"),
        when(col("degree") > 0L, lit(1.0) - col("sumSquares") / (col("degree") * col("degree")))
          .as("participationCoefficient"),
        lit(ctx.metricVersion).as("metricVersion"),
        lit(ctx.runId).as("runId")
      )
      .persist(StorageLevel.MEMORY_AND_DISK)

    bridges
      .groupBy("window")
      .agg(
        count(lit(1)).as("rows"),
        sum(when(col("crossCommunityDegree") > 0L, 1L).otherwise(0L)).as("nodesWithCrossEdges"),
        max("externalCommunitiesTouched").as("maxExternal")
      )
      .collect() // bounded: one row per window
      .foreach { r =>
        val k = "[window=" + r.getString(0) + "]"
        report.count("job7.rows" + k, r.getLong(1))
        report.count("job7.nodesWithCrossCommunityEdges" + k, r.getLong(2))
        report.count("job7.maxExternalCommunitiesTouched" + k, r.getLong(3))
      }
    report.invariant(
      "job7.participationCoefficientOutOfRange",
      bridges
        .filter(col("participationCoefficient") < 0.0 || col("participationCoefficient") >= 1.0)
        .count()
    )
    report.invariant(
      "job7.crossDegreeAboveDegree",
      bridges.filter(col("crossCommunityDegree") > col("degree")).count()
    )
    // the degree used here must equal C_r of job 3 (the same edges, counted another way)
    if (nodes.columns.contains("distinctCoauthorCount"))
      report.invariant(
        "job7.degreeDiffersFromJob3Cr",
        bridges
          .select("window", "nodeId", "degree")
          .join(nodes.select("window", "nodeId", "distinctCoauthorCount"), Seq("window", "nodeId"))
          .filter(col("degree") =!= col("distinctCoauthorCount"))
          .count()
      )
    report.invariant(
      "job7.nodesWithoutCommunity",
      bridges.filter(col("communityId").isNull).count()
    )
    bridges
  }
}
