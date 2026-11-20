package org.scholarchain.spark

import org.apache.spark.sql.functions._
import org.apache.spark.sql.{DataFrame, SparkSession}
import org.apache.spark.storage.StorageLevel

import scala.collection.mutable

/** Label propagation state after the loop. `labels` has `window`, `nodeId`, `label`.
  * `lastStepChanges` is the number of nodes whose label changed in the last step, per window.
  * `convergedAtStep` has the first step in which a window had no change (a fixed point), for the
  * windows that reached one.
  */
final case class LpaRun(
    labels: DataFrame,
    stepsRun: Int,
    lastStepChanges: Map[String, Long],
    convergedAtStep: Map[String, Int]
)

/** Result of job 6. Every table has a `scope` column: `all` (every node, S2) or `resolved` (the
  * resolved nodes and the edges whose two ends are both resolved, so the graph is the induced
  * subgraph and label propagation is run again on it, with the same `maxSteps` and tie-break).
  *
  *   - `membership`: window, scope, windowStart, windowEnd, nodeId, resolved, communityId,
  *     communitySize.
  *   - `communities`: window, scope, communityId, communitySize, resolvedMembers, internalEdges,
  *     crossEdges (edges with exactly one end in the community).
  *   - `crossEdges`: one row per coauthorship edge of the scope whose two ends are in different
  *     communities.
  *   - `summary`: one row per window and scope.
  *
  * `lpa` is the label propagation of scope `all` and `lpaResolved` that of scope `resolved`. A
  * community ID is window-local and scope-local: the same ID in the two scopes is not the same
  * community, so every key of these tables includes the scope.
  */
final case class CommunityResult(
    membership: DataFrame,
    communities: DataFrame,
    crossEdges: DataFrame,
    summary: DataFrame,
    lpa: LpaRun,
    lpaResolved: LpaRun
)

/** Job 6: community detection by label propagation (S4), written as DataFrame joins.
  *
  * Method (synchronous, deterministic): every node starts with its own node ID as its label. In
  * each step every node counts the labels of its neighbours, adds one vote for its own current
  * label, and adopts the label with the most votes. Ties go to the smallest label (UTF-8 byte
  * order). All nodes of all windows update together from the labels of the previous step, so the
  * result does not depend on partitioning or on iteration order: two runs give equal output.
  *
  * Why not GraphX's `LabelPropagation`: it does not count the node's own label, and it picks among
  * tied labels in the iteration order of a hash map, which is not deterministic across runs and
  * partitionings. This job implements the tie-break itself (S4).
  *
  * The node's own vote is the one deliberate departure from the textbook method. Without it, the
  * synchronous update swaps the labels of two adjacent nodes forever (a triangle R01 R02 R03 swaps
  * R01 and R02 every step). With it, a triangle settles in one step.
  *
  * Scopes (S2, P6-04). The loop runs twice: once on every node and edge of each window (scope
  * `all`), once on the resolved nodes and the edges whose two ends are both resolved (scope
  * `resolved`), the way [[ComponentsJob]] does for components. The second run starts again from
  * each node's own ID and uses the same `maxSteps` and tie-break, so the resolved communities are
  * not a filter of the `all` communities: removing the unresolved nodes can change the labels of
  * the resolved ones.
  *
  * Parameters: `cfg.spark.labelPropagation.maxSteps`. Edges are unweighted: the joint publication
  * count is not used as a vote weight.
  *
  * The community ID is the smallest node ID among the members of the final label class, so it is
  * always a member and is stable under relabelling.
  *
  * Limits (also in the README): (1) there is no convergence guarantee within `maxSteps`. The run
  * reports the number of nodes that still changed in the last step and `converged` per window and
  * scope, and the output of a window that did not converge is the state after `maxSteps`. (2)
  * Synchronous label propagation can oscillate on bipartite or near-bipartite structures (two sides
  * keep swapping labels); the self vote removes the two-node swap but not every cycle. (3) The
  * result is a local-optimum partition, not a modularity optimum; it is not the same as a different
  * algorithm's communities and resolution cannot be tuned. (4) On a connected graph it may collapse
  * everything into one label, especially when `maxSteps` is large and the graph has no clear
  * groups. (5) Communities are computed per window and scope and their IDs are local to both.
  */
object CommunitiesJob {

  val Stage: String = "communities"

  /** Label propagation over all windows at once. `nodes` has `window`, `nodeId`; `edges` has
    * `window`, `nodeA`, `nodeB`. One checkpointed table per step; one bounded `collect` per step
    * (one row per window).
    */
  def propagate(
      nodes: DataFrame,
      edges: DataFrame,
      windowLabels: List[String],
      maxSteps: Int
  ): LpaRun = {
    val dir = Iterative.directed(edges).persist(StorageLevel.MEMORY_AND_DISK)
    var labels = Iterative.cp(
      nodes.select("window", "nodeId").distinct().withColumn("label", col("nodeId"))
    )
    var step = 0
    var changes = Map.empty[String, Long]
    val converged = mutable.LinkedHashMap.empty[String, Int]
    var go = maxSteps > 0
    while (go && step < maxSteps) {
      step += 1
      val neighbourLabels = dir
        .join(
          labels.select(col("window"), col("nodeId").as("dst"), col("label")),
          Seq("window", "dst")
        )
        .select(col("window"), col("src").as("nodeId"), col("label"))
      val votes = neighbourLabels
        .unionByName(labels)
        .groupBy("window", "nodeId", "label")
        .agg(count(lit(1)).as("votes"))
      val next = Iterative.cp(
        votes
          .groupBy("window", "nodeId")
          .agg(min(struct((-col("votes")).as("negVotes"), col("label"))).as("best"))
          .select(col("window"), col("nodeId"), col("best.label").as("label"))
      )
      changes = labels
        .select(col("window"), col("nodeId"), col("label").as("old"))
        .join(next, Seq("window", "nodeId"))
        .filter(col("old") =!= col("label"))
        .groupBy("window")
        .agg(count(lit(1)).as("n"))
        .collect() // bounded: one row per window
        .map(r => r.getString(0) -> r.getLong(1))
        .toMap
      windowLabels.foreach { w =>
        if (changes.getOrElse(w, 0L) == 0L && !converged.contains(w)) converged(w) = step
      }
      labels = next
      go = changes.values.exists(_ > 0L)
    }
    dir.unpersist()
    LpaRun(
      labels,
      step,
      windowLabels.map(w => w -> changes.getOrElse(w, 0L)).toMap,
      converged.toMap
    )
  }

  /** The tables of one scope, and the violation counts of its checks. */
  private final case class ScopeTables(
      membership: DataFrame,
      communities: DataFrame,
      crossEdges: DataFrame,
      summary: DataFrame,
      edgeSplitFailures: Long,
      nodeFailures: Long,
      nodesWithoutCommunity: Long
  )

  /** The community tables of one scope from its label propagation run. `nodes` and `edges` are the
    * scope's own nodes and edges (the resolved subgraph for scope `resolved`).
    */
  private def scopeTables(
      scope: String,
      allNodes: DataFrame,
      nodes: DataFrame,
      edges: DataFrame,
      lpa: LpaRun,
      ctx: RunContext,
      report: RunReport
  ): ScopeTables = {
    val classes = lpa.labels
      .groupBy("window", "label")
      .agg(min("nodeId").as("communityId"), count(lit(1)).as("communitySize"))
    val membership = lpa.labels
      .join(classes, Seq("window", "label"))
      .join(
        allNodes.select("window", "windowStart", "windowEnd", "nodeId", "resolved"),
        Seq("window", "nodeId")
      )
      .select(
        col("window"),
        lit(scope).as("scope"),
        col("windowStart"),
        col("windowEnd"),
        col("nodeId"),
        col("resolved"),
        col("communityId"),
        col("communitySize"),
        lit(ctx.metricVersion).as("metricVersion"),
        lit(ctx.runId).as("runId")
      )
      .persist(StorageLevel.MEMORY_AND_DISK)

    val mem = membership.select("window", "nodeId", "communityId")
    val withC = edges
      .select("window", "edgeId", "nodeA", "nodeB", "jointPublicationCount")
      .join(
        mem.select(col("window"), col("nodeId").as("nodeA"), col("communityId").as("communityA")),
        Seq("window", "nodeA")
      )
      .join(
        mem.select(col("window"), col("nodeId").as("nodeB"), col("communityId").as("communityB")),
        Seq("window", "nodeB")
      )
    val crossEdges = withC
      .filter(col("communityA") =!= col("communityB"))
      .select(
        col("window"),
        lit(scope).as("scope"),
        col("edgeId"),
        col("nodeA"),
        col("nodeB"),
        col("communityA"),
        col("communityB"),
        col("jointPublicationCount"),
        lit(ctx.metricVersion).as("metricVersion"),
        lit(ctx.runId).as("runId")
      )
      .persist(StorageLevel.MEMORY_AND_DISK)
    val internal = withC
      .filter(col("communityA") === col("communityB"))
      .groupBy(col("window"), col("communityA").as("communityId"))
      .agg(count(lit(1)).as("internalEdges"))
    val crossPerCommunity = crossEdges
      .select(col("window"), col("communityA").as("communityId"))
      .unionByName(crossEdges.select(col("window"), col("communityB").as("communityId")))
      .groupBy("window", "communityId")
      .agg(count(lit(1)).as("crossEdges"))
    val members = membership
      .groupBy("window", "communityId")
      .agg(
        count(lit(1)).as("communitySize"),
        sum(when(col("resolved"), 1L).otherwise(0L)).as("resolvedMembers")
      )
    val communities = members
      .join(internal, Seq("window", "communityId"), "left")
      .join(crossPerCommunity, Seq("window", "communityId"), "left")
      .select(
        col("window"),
        lit(scope).as("scope"),
        col("communityId"),
        col("communitySize"),
        col("resolvedMembers"),
        coalesce(col("internalEdges"), lit(0L)).as("internalEdges"),
        coalesce(col("crossEdges"), lit(0L)).as("crossEdges"),
        lit(ctx.metricVersion).as("metricVersion"),
        lit(ctx.runId).as("runId")
      )
      .persist(StorageLevel.MEMORY_AND_DISK)

    val summary = communities
      .groupBy("window", "scope")
      .agg(
        count(lit(1)).as("communityCount"),
        max("communitySize").as("largestCommunitySize"),
        sum(when(col("communitySize") === 1L, 1L).otherwise(0L)).as("singletonCommunities"),
        sum("communitySize").as("nodeCount"),
        sum("internalEdges").as("internalEdges"),
        sum("crossEdges").as("crossEdgeEndpoints")
      )
      .persist(StorageLevel.MEMORY_AND_DISK)
    val summaryRows = summary.collect() // bounded: one row per window
    val perWindow = summaryRows.map(r => r.getString(0) -> r).toMap
    // columns of the summary: 0 window, 1 scope, 2 communityCount, 3 largest, 4 singletons,
    // 5 nodeCount, 6 internalEdges, 7 crossEdgeEndpoints
    val edgeCounts = edges
      .groupBy("window")
      .agg(count(lit(1)).as("n"))
      .collect() // bounded: one row per window
      .map(r => r.getString(0) -> r.getLong(1))
      .toMap
    val nodeCounts = nodes
      .groupBy("window")
      .agg(count(lit(1)).as("n"))
      .collect() // bounded: one row per window
      .map(r => r.getString(0) -> r.getLong(1))
      .toMap
    var edgeSplitFailures = 0L
    var nodeFailures = 0L
    ctx.windows.foreach { w =>
      val k = "[window=" + w.label + ",scope=" + scope + "]"
      val r = perWindow.get(w.label)
      val communityCount = r.map(_.getLong(2)).getOrElse(0L)
      val internalEdges = r.map(_.getLong(6)).getOrElse(0L)
      // each cross edge touches two communities, so its endpoints sum is twice the edge count
      val crossEdgeCount = r.map(_.getLong(7)).getOrElse(0L) / 2L
      report.count("job6.nodes" + k, r.map(_.getLong(5)).getOrElse(0L))
      report.count("job6.communities" + k, communityCount)
      report.count("job6.largestCommunitySize" + k, r.map(_.getLong(3)).getOrElse(0L))
      report.count("job6.singletonCommunities" + k, r.map(_.getLong(4)).getOrElse(0L))
      report.count("job6.internalEdges" + k, internalEdges)
      report.count("job6.crossCommunityEdges" + k, crossEdgeCount)
      report.count("job6.lpa.lastStepChanges" + k, lpa.lastStepChanges.getOrElse(w.label, 0L))
      report.count("job6.lpa.converged" + k, if (lpa.convergedAtStep.contains(w.label)) 1L else 0L)
      lpa.convergedAtStep
        .get(w.label)
        .foreach(s => report.count("job6.lpa.convergedAtStep" + k, s.toLong))
      if (internalEdges + crossEdgeCount != edgeCounts.getOrElse(w.label, 0L))
        edgeSplitFailures += 1
      if (r.map(_.getLong(5)).getOrElse(0L) != nodeCounts.getOrElse(w.label, 0L)) nodeFailures += 1
    }
    report.count("job6.lpa.stepsRun[scope=" + scope + "]", lpa.stepsRun.toLong)
    ScopeTables(
      membership,
      communities,
      crossEdges,
      summary,
      edgeSplitFailures,
      nodeFailures,
      nodes.select("window", "nodeId").join(mem, Seq("window", "nodeId"), "left_anti").count()
    )
  }

  /** `nodes` is the metric table (window, windowStart, windowEnd, nodeId, resolved, ...), `edges`
    * is the coauthorship edge table of job 2 (with `bothResolved`).
    */
  def run(
      spark: SparkSession,
      nodes: DataFrame,
      edges: DataFrame,
      ctx: RunContext,
      report: RunReport
  ): CommunityResult = {
    Iterative.ensureCheckpointDir(spark, ctx)
    val labels = ctx.windows.map(_.label)
    val maxSteps = ctx.cfg.labelPropagationMaxSteps
    val resolvedNodes = nodes.filter(col("resolved"))
    val resolvedEdges = edges.filter(col("bothResolved"))

    val lpaAll = propagate(nodes, edges, labels, maxSteps)
    val all = scopeTables(ComponentsJob.ScopeAll, nodes, nodes, edges, lpaAll, ctx, report)
    val lpaResolved = propagate(resolvedNodes, resolvedEdges, labels, maxSteps)
    val resolved = scopeTables(
      ComponentsJob.ScopeResolved,
      nodes,
      resolvedNodes,
      resolvedEdges,
      lpaResolved,
      ctx,
      report
    )

    report.count("job6.lpa.maxSteps", maxSteps.toLong)
    report.invariant(
      "job6.internalPlusCrossEdgesDifferFromEdgeCount",
      all.edgeSplitFailures + resolved.edgeSplitFailures
    )
    report.invariant(
      "job6.communitySizesDifferFromNodeCount",
      all.nodeFailures + resolved.nodeFailures
    )
    report.invariant(
      "job6.nodesWithoutCommunity",
      all.nodesWithoutCommunity + resolved.nodesWithoutCommunity
    )
    CommunityResult(
      all.membership.unionByName(resolved.membership),
      all.communities.unionByName(resolved.communities),
      all.crossEdges.unionByName(resolved.crossEdges),
      all.summary.unionByName(resolved.summary),
      lpaAll,
      lpaResolved
    )
  }
}
