package org.scholarchain.spark

import org.apache.spark.graphx.{Edge, Graph}
import org.apache.spark.sql.functions._
import org.apache.spark.sql.{DataFrame, SparkSession}
import org.apache.spark.storage.StorageLevel

/** Result of job 4.
  *
  *   - `membership`: window, scope, nodeId, componentId, componentSize.
  *   - `components`: window, scope, componentId, componentSize.
  *   - `summary`: window, scope, nodeCount, edgeCount, componentCount, largestComponentSize,
  *     largestComponentId, largestComponentFraction, singletonCount. One row per (window, scope),
  *     including windows with no node.
  *
  * `scope` is `all` (every node, S2) or `resolved` (resolved nodes only, with the edges whose two
  * ends are both resolved, so the graph is the induced subgraph and its components are recomputed).
  */
final case class ComponentResult(membership: DataFrame, components: DataFrame, summary: DataFrame)

/** Job 4: connected components with GraphX `connectedComponents` (S4).
  *
  * The vertex set of a window is the set of nodes with a work in that window (the metric rows), so
  * a researcher with no coauthor in the window is a singleton component. GraphX needs `Long` vertex
  * IDs: they are the 0-based ranks of the node IDs in byte order (a distributed sort, then
  * `zipWithIndex`), so equal inputs give equal ranks. GraphX labels a component with its smallest
  * vertex ID, which is the smallest node ID of the component in byte order, so the component ID
  * (that node's ID) is deterministic and readable.
  */
object ComponentsJob {

  val Stage: String = "components"
  val ScopeAll: String = "all"
  val ScopeResolved: String = "resolved"
  val Scopes: List[String] = List(ScopeAll, ScopeResolved)

  /** Components of one graph. `nodeIds` has column `nodeId`, `edges` has `nodeA` and `nodeB`.
    * Returns `nodeId`, `componentId`. Nothing is collected: the ranks, the graph and the labels are
    * all distributed.
    */
  def label(spark: SparkSession, nodeIds: DataFrame, edges: DataFrame): DataFrame = {
    import spark.implicits._
    val ranked = nodeIds
      .select("nodeId")
      .distinct()
      .orderBy("nodeId")
      .rdd
      .map(_.getString(0))
      .zipWithIndex()
      .toDF("nodeId", "vid")
      .persist(StorageLevel.MEMORY_AND_DISK)
    val vertices = ranked.rdd.map(r => (r.getLong(1), true))
    val edgeRdd = edges
      .join(ranked.select(col("nodeId").as("nodeA"), col("vid").as("vidA")), Seq("nodeA"))
      .join(ranked.select(col("nodeId").as("nodeB"), col("vid").as("vidB")), Seq("nodeB"))
      .select("vidA", "vidB")
      .rdd
      .map(r => Edge(r.getLong(0), r.getLong(1), 1))
    val components = Graph(vertices, edgeRdd).connectedComponents().vertices
    components
      .toDF("vid", "rootVid")
      .join(ranked.select(col("vid"), col("nodeId")), Seq("vid"))
      .join(
        ranked.select(col("vid").as("rootVid"), col("nodeId").as("componentId")),
        Seq("rootVid")
      )
      .select("nodeId", "componentId")
  }

  def run(
      spark: SparkSession,
      metrics: DataFrame,
      edges: DataFrame,
      ctx: RunContext,
      report: RunReport
  ): ComponentResult = {
    import spark.implicits._
    // Pregel checkpoints every spark.graphx.pregel.checkpointInterval supersteps (SparkSupport).
    spark.sparkContext.setCheckpointDir(ctx.checkpointDir)

    val parts = for {
      w <- ctx.windows
      scope <- Scopes
    } yield {
      val nodes0 = metrics.filter(col("window") === w.label)
      val edges0 = edges.filter(col("window") === w.label)
      val (nodes, es) =
        if (scope == ScopeResolved)
          (nodes0.filter(col("resolved")), edges0.filter(col("bothResolved")))
        else (nodes0, edges0)
      label(spark, nodes.select("nodeId"), es.select("nodeA", "nodeB"))
        .withColumn("window", lit(w.label))
        .withColumn("scope", lit(scope))
    }
    val labelled = parts.reduce(_.unionByName(_))
    val components = labelled
      .groupBy("window", "scope", "componentId")
      .agg(count(lit(1)).as("componentSize"))
      .persist(StorageLevel.MEMORY_AND_DISK)
    val membership = labelled
      .join(components, Seq("window", "scope", "componentId"))
      .select("window", "scope", "nodeId", "componentId", "componentSize")
      .withColumn("metricVersion", lit(ctx.metricVersion))
      .withColumn("runId", lit(ctx.runId))
      .persist(StorageLevel.MEMORY_AND_DISK)

    val windowScopes = CoauthorGraphBuilder
      .windowsFrame(spark, ctx)
      .select("window")
      .crossJoin(Scopes.toDF("scope"))
    val edgeCounts = edges
      .groupBy("window")
      .agg(count(lit(1)).as("all"), sum(when(col("bothResolved"), 1L).otherwise(0L)).as("resolved"))
      .select(
        col("window"),
        explode(
          array(
            struct(lit(ScopeAll).as("scope"), col("all").as("edgeCount")),
            struct(lit(ScopeResolved).as("scope"), col("resolved").as("edgeCount"))
          )
        ).as("e")
      )
      .select(col("window"), col("e.scope").as("scope"), col("e.edgeCount").as("edgeCount"))
    val perScope = components
      .groupBy("window", "scope")
      .agg(
        sum("componentSize").as("nodeCount"),
        count(lit(1)).as("componentCount"),
        min(struct((-col("componentSize")).as("negSize"), col("componentId"))).as("largest"),
        sum(when(col("componentSize") === 1L, 1L).otherwise(0L)).as("singletonCount")
      )
    val summary = windowScopes
      .join(perScope, Seq("window", "scope"), "left")
      .join(edgeCounts, Seq("window", "scope"), "left")
      .select(
        col("window"),
        col("scope"),
        coalesce(col("nodeCount"), lit(0L)).as("nodeCount"),
        coalesce(col("edgeCount"), lit(0L)).as("edgeCount"),
        coalesce(col("componentCount"), lit(0L)).as("componentCount"),
        coalesce(-col("largest.negSize"), lit(0L)).as("largestComponentSize"),
        col("largest.componentId").as("largestComponentId"),
        when(col("nodeCount") > 0L, -col("largest.negSize") / col("nodeCount"))
          .as("largestComponentFraction"),
        coalesce(col("singletonCount"), lit(0L)).as("singletonCount"),
        lit(ctx.metricVersion).as("metricVersion"),
        lit(ctx.runId).as("runId")
      )
      .persist(StorageLevel.MEMORY_AND_DISK)

    summary
      .collect() // bounded: windows x 2 scopes
      .foreach { r =>
        val k = "[window=" + r.getString(0) + ",scope=" + r.getString(1) + "]"
        report.count("job4.nodes" + k, r.getLong(2))
        report.count("job4.edges" + k, r.getLong(3))
        report.count("job4.components" + k, r.getLong(4))
        report.count("job4.largestComponentSize" + k, r.getLong(5))
        if (!r.isNullAt(7)) report.ratio("job4.largestComponentFraction" + k, r.getDouble(7))
        report.count("job4.singletons" + k, r.getLong(8))
      }
    // P6-03: the singletons whose works in the window are all oversize (every source version over
    // maxTeamSize author positions, so they made no pair; P6-13). Such a node is a singleton because of the cap, not because it
    // has no coauthor. Only when the node table has the oversize column (job 3's metrics).
    if (metrics.columns.contains("oversizeWorkCount")) {
      val onlyOversize = membership
        .filter(col("componentSize") === 1L)
        .select("window", "scope", "nodeId")
        .join(
          metrics
            .filter(
              col("oversizeWorkCount") > 0L && col("oversizeWorkCount") === col("publicationCount")
            )
            .select("window", "nodeId"),
          Seq("window", "nodeId")
        )
        .groupBy("window", "scope")
        .agg(count(lit(1)).as("n"))
        .collect() // bounded: windows x 2 scopes
        .map(r => (r.getString(0), r.getString(1)) -> r.getLong(2))
        .toMap
      for { w <- ctx.windows; scope <- Scopes }
        report.count(
          "job4.singletonsWithOnlyOversizeWorks[window=" + w.label + ",scope=" + scope + "]",
          onlyOversize.getOrElse((w.label, scope), 0L)
        )
    }
    // every node of the vertex set must be in exactly one component
    val vertexRows = metrics
      .groupBy("window")
      .agg(count(lit(1)).as("n"))
      .collect() // bounded: one row per window
      .map(r => r.getString(0) -> r.getLong(1))
      .toMap
    val memberRows = membership
      .filter(col("scope") === ScopeAll)
      .groupBy("window")
      .agg(count(lit(1)).as("n"))
      .collect() // bounded: one row per window
      .map(r => r.getString(0) -> r.getLong(1))
      .toMap
    report.invariant(
      "job4.componentMembershipDiffersFromNodeSet",
      ctx.windows
        .count(w => vertexRows.getOrElse(w.label, 0L) != memberRows.getOrElse(w.label, 0L))
        .toLong
    )
    ComponentResult(membership, components, summary)
  }
}
