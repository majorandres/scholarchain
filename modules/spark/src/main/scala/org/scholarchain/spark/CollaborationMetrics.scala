package org.scholarchain.spark

import org.apache.spark.sql.functions._
import org.apache.spark.sql.{DataFrame, SparkSession}
import org.apache.spark.storage.StorageLevel

/** Job 3: per researcher node and window, the six measures of the specification, kept as separate
  * columns (never one score):
  *
  *   - `publicationCount` P_r: distinct canonical works of the node in the window.
  *   - `distinctCoauthorCount` C_r: distinct coauthor nodes in the window (graph degree).
  *   - `totalCoauthorOccurrences` T_r: the sum over the node's works of (team size - 1).
  *   - `averageCoauthorsPerPaper` A_r: T_r / P_r (null when P_r is 0).
  *   - `maxCoauthorsOnOnePaper` M_r: the largest (team size - 1) over the node's works, and
  *     `maxCoauthorWorkIds`: every work that reaches it.
  *   - `weightedDegree` W_r: the sum of `jointPublicationCount` over the node's edges in the
  *     window.
  *   - `oversizeWorkCount`: the node's works in the window that are oversize (P6-13). A canonical
  *     work is oversize only when every source work it merges has more than `params.maxTeamSize`
  *     (`hadoop.maxTeamSize`) distinct author positions in the author-papers input, which is what
  *     Hadoop J07 and J08 cap. Such a work made no coauthor pair, so it is in no edge: it is left
  *     out of C_r and W_r and of every graph measure, but T_r, A_r and M_r count it, because they
  *     describe the researcher's own works. The column makes that visible on each row (P6-03). The
  *     flag is `canon.workOversize`, computed in job 1; it is not the T_r team size below.
  *
  * T_r and M_r use the team size of the canonical work, the number of distinct researcher nodes
  * (authored edges), so a mention merged by identity resolution counts once. Every row carries its
  * window, the metric version and the run ID. A node with no work in the window has no row for it.
  *
  * Invariant `job3.allOversizeWorksWithCoauthors[window=W]` (P6-13): the number of nodes whose
  * works in window W are all oversize while C_r > 0. It must be 0, because an oversize work made no
  * pair. A nonzero value means the cap that Hadoop used differs from `hadoop.maxTeamSize`, or a run
  * that read the oversize pairs (then the invariant does not apply and is recorded as 0).
  */
object CollaborationMetrics {

  val Stage: String = "collaboration-metrics"

  def build(
      spark: SparkSession,
      canon: CanonicalTables,
      graph: CoauthorGraph,
      ctx: RunContext,
      report: RunReport
  ): DataFrame = {
    val windows = CoauthorGraphBuilder.windowsFrame(spark, ctx)

    // one row per (window, node, work): the work is inside the window by publication year
    val authoredW = CoauthorGraphBuilder
      .withWindows(
        canon.authored.select(col("researcherNodeId").as("nodeId"), col("workNodeId"), col("year")),
        windows
      )
      .join(canon.works.select(col("nodeId").as("workNodeId"), col("teamSize")), Seq("workNodeId"))
      .join(
        canon.workOversize.select(col("workNodeId"), col("oversize")),
        Seq("workNodeId"),
        "left"
      )
      .withColumn("coauthors", col("teamSize") - 1L)
      .persist(StorageLevel.MEMORY_AND_DISK)

    val paper = authoredW
      .groupBy("window", "nodeId")
      .agg(
        count(lit(1)).as("publicationCount"),
        sum("coauthors").as("totalCoauthorOccurrences"),
        max("coauthors").as("maxCoauthorsOnOnePaper"),
        sum(when(coalesce(col("oversize"), lit(false)), 1L).otherwise(0L))
          .as("oversizeWorkCount")
      )
    val maxWorks = authoredW
      .join(
        paper.select(col("window"), col("nodeId"), col("maxCoauthorsOnOnePaper")),
        Seq("window", "nodeId")
      )
      .filter(col("coauthors") === col("maxCoauthorsOnOnePaper"))
      .groupBy("window", "nodeId")
      .agg(sort_array(collect_list("workNodeId")).as("maxCoauthorWorkIds"))

    val e = graph.edges
    val edgeSide = e
      .select(col("window"), col("nodeA").as("nodeId"), col("jointPublicationCount"))
      .unionByName(
        e.select(col("window"), col("nodeB").as("nodeId"), col("jointPublicationCount"))
      )
      .groupBy("window", "nodeId")
      .agg(
        count(lit(1)).as("distinctCoauthorCount"),
        sum("jointPublicationCount").as("weightedDegree")
      )

    val joined = paper
      .join(maxWorks, Seq("window", "nodeId"), "left")
      .join(edgeSide, Seq("window", "nodeId"), "full_outer")
    val metrics = joined
      .join(broadcast(windows), Seq("window"))
      .join(canon.researchers.select("nodeId", "resolved"), Seq("nodeId"))
      .select(
        col("nodeId"),
        col("resolved"),
        col("window"),
        col("windowStart"),
        col("windowEnd"),
        coalesce(col("publicationCount"), lit(0L)).as("publicationCount"),
        coalesce(col("distinctCoauthorCount"), lit(0L)).as("distinctCoauthorCount"),
        coalesce(col("totalCoauthorOccurrences"), lit(0L)).as("totalCoauthorOccurrences"),
        when(
          col("publicationCount") > 0L,
          col("totalCoauthorOccurrences") / col("publicationCount")
        )
          .as("averageCoauthorsPerPaper"),
        coalesce(col("maxCoauthorsOnOnePaper"), lit(0L)).as("maxCoauthorsOnOnePaper"),
        coalesce(col("maxCoauthorWorkIds"), typedLit(Seq.empty[String])).as("maxCoauthorWorkIds"),
        coalesce(col("weightedDegree"), lit(0L)).as("weightedDegree"),
        coalesce(col("oversizeWorkCount"), lit(0L)).as("oversizeWorkCount"),
        lit(ctx.metricVersion).as("metricVersion"),
        lit(ctx.runId).as("runId")
      )
      .persist(StorageLevel.MEMORY_AND_DISK)

    // ---- counts and invariants (per window; each collect holds one row per window)
    val perWindow = metrics
      .groupBy("window")
      .agg(
        count(lit(1)).as("rows"),
        sum("distinctCoauthorCount").as("sumC"),
        sum("weightedDegree").as("sumW"),
        sum(when(col("publicationCount") === 0L, 1L).otherwise(0L)).as("edgeOnly"),
        sum(when(col("oversizeWorkCount") > 0L, 1L).otherwise(0L)).as("withOversize")
      )
      .collect()
    val edgeTotals = e
      .groupBy("window")
      .agg(count(lit(1)).as("edges"), sum("jointPublicationCount").as("joint"))
      .collect()
      .map(r => r.getString(0) -> ((r.getLong(1), r.getLong(2))))
      .toMap
    var handshakeFailures = 0L
    // a window with no metric row is reported with zero counts, not left out (empty input, W2)
    val seen = perWindow.map(_.getString(0)).toSet
    ctx.windows.map(_.label).filterNot(seen.contains).foreach { w =>
      report.count("job3.metricRows[window=" + w + "]", 0L)
      report.count("job3.nodesWithEdgesButNoPublications[window=" + w + "]", 0L)
      report.count("job3.metricRowsWithOversizeWorks[window=" + w + "]", 0L)
    }
    perWindow.foreach { r =>
      val w = r.getString(0)
      val (edgeCount, joint) = edgeTotals.getOrElse(w, (0L, 0L))
      report.count("job3.metricRows[window=" + w + "]", r.getLong(1))
      report.count("job3.nodesWithEdgesButNoPublications[window=" + w + "]", r.getLong(4))
      report.count("job3.metricRowsWithOversizeWorks[window=" + w + "]", r.getLong(5))
      if (r.getLong(2) != 2L * edgeCount) handshakeFailures += 1
      if (r.getLong(3) != 2L * joint) handshakeFailures += 1
    }
    // sum of C_r must be twice the edge count and the sum of W_r twice the joint publications
    report.invariant("job3.handshake.degreeSumsDifferFromEdgeTotals", handshakeFailures)

    // P6-13: no node may have only oversize works and still have a coauthor. One count per window,
    // written for every configured window (0 when the window has no row). With the oversize pairs
    // read, an oversize work does make pairs, so the check does not apply and is recorded as 0.
    val allOversize = allOversizeWithCoauthors(metrics)
    ctx.windows.foreach { w =>
      val n = allOversize.getOrElse(w.label, 0L)
      report.count("job3.researchersAllOversizeWithCoauthors[window=" + w.label + "]", n)
      report.invariant(
        "job3.allOversizeWorksWithCoauthors[window=" + w.label + "]",
        if (ctx.params.includeOversizePairs) 0L else n
      )
    }
    metrics
  }

  /** Per window, the nodes whose works are all oversize while they have a coauthor. Bounded: one
    * row per window.
    */
  def allOversizeWithCoauthors(metrics: DataFrame): Map[String, Long] =
    metrics
      .filter(
        col("oversizeWorkCount") > 0L &&
          col("oversizeWorkCount") === col("publicationCount") &&
          col("distinctCoauthorCount") > 0L
      )
      .groupBy("window")
      .agg(count(lit(1)).as("n"))
      .collect() // bounded: one row per window
      .map(r => r.getString(0) -> r.getLong(1))
      .toMap
}
