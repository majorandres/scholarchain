package org.scholarchain.spark

import org.apache.spark.sql.expressions.UserDefinedFunction
import org.apache.spark.sql.functions._
import org.apache.spark.sql.{DataFrame, SparkSession}
import org.apache.spark.storage.StorageLevel
import org.scholarchain.core.{StableIds, TimeWindow}

/** The temporal weighted coauthorship graph of job 2.
  *
  *   - `edges`: one row per (window, node pair): window label and range, `nodeA` < `nodeB` in byte
  *     order, `jointPublicationCount`, first and last collaboration year, the supporting work IDs
  *     (sorted, one per joint publication), and whether both ends are resolved nodes.
  *   - `workPairs`: the de-duplicated (nodeA, nodeB, work, year) rows that the edges aggregate.
  *     Wave 2 jobs (paths, bridges, temporal comparison) read it for evidence.
  *   - `rejects`: pair rows whose mention or work has no node (counted, never dropped silently).
  */
final case class CoauthorGraph(edges: DataFrame, workPairs: DataFrame, rejects: DataFrame)

object CoauthorGraphBuilder {

  val Stage: String = "coauthor-graph"

  private def edgeIdUdf(version: String): UserDefinedFunction =
    udf((a: String, b: String, start: Int, end: Int) =>
      StableIds.coauthorEdgeId(a, b, TimeWindow(start, end), version)
    )

  /** DataFrame of the windows of the run: label, startYear, endYear. */
  def windowsFrame(spark: SparkSession, ctx: RunContext): DataFrame = {
    import spark.implicits._
    ctx.windows
      .map(w => (w.label, w.startYear, w.endYear))
      .toDF("window", "windowStart", "windowEnd")
  }

  /** Cross joins `df` (which has a `year` column) with the windows that contain the year. A work
    * counts in a window by its publication year (S6, inclusion rule `publication-year`). A row with
    * no year joins no window.
    */
  def withWindows(df: DataFrame, windows: DataFrame): DataFrame =
    df.join(
      broadcast(windows),
      col("year") >= col("windowStart") && col("year") <= col("windowEnd")
    )

  def build(
      spark: SparkSession,
      in: SparkInputs,
      canon: CanonicalTables,
      ctx: RunContext,
      report: RunReport
  ): CoauthorGraph = {
    val pairs = in.pairCandidates.select("researcherA", "researcherB", "workId")
    val nodes = canon.mentionNodes.select("mentionId", "nodeId")

    // ---- map both mentions to nodes
    val withA = pairs.join(
      nodes.select(col("mentionId").as("researcherA"), col("nodeId").as("nodeA")),
      Seq("researcherA"),
      "left"
    )
    val withB = withA.join(
      nodes.select(col("mentionId").as("researcherB"), col("nodeId").as("nodeB")),
      Seq("researcherB"),
      "left"
    )
    val unmapped = withB.filter(col("nodeA").isNull || col("nodeB").isNull)
    val rejMention = Rejects.rows(
      unmapped,
      Stage,
      Rejects.PairMentionNotInEr,
      "a pair candidate names a mention with no ER assignment, so it has no node",
      ctx,
      entity = when(col("nodeA").isNull, col("researcherA")).otherwise(col("researcherB")),
      other = when(col("nodeA").isNull, col("researcherB")).otherwise(col("researcherA")),
      work = col("workId")
    )
    val mapped = withB.filter(col("nodeA").isNotNull && col("nodeB").isNotNull)

    // ---- map the work to its canonical work, which must exist (and carries the year)
    val withWork = mapped.join(
      canon.workMap.select(col("sourceWorkId").as("workId"), col("workNodeId")),
      Seq("workId"),
      "left"
    )
    val rejWork = Rejects.rows(
      withWork.filter(col("workNodeId").isNull),
      Stage,
      Rejects.PairWorkNotInEr,
      "a pair candidate names a work with no ER assignment",
      ctx,
      entity = col("workId"),
      other = col("nodeA")
    )
    val (workOk, workMissing) = Rejects.split(
      withWork.filter(col("workNodeId").isNotNull),
      "workNodeId",
      canon.works,
      "nodeId"
    )
    val rejWorkNode = Rejects.rows(
      workMissing,
      Stage,
      Rejects.PairWorkNodeMissing,
      "the canonical work of a pair candidate has no work record",
      ctx,
      entity = col("workNodeId"),
      other = col("nodeA")
    )
    val withYear = workOk.join(
      canon.works.select(col("nodeId").as("workNodeId"), col("year")),
      Seq("workNodeId")
    )

    // ---- drop self-pairs created by identity resolution, then canonical order, then de-duplicate
    val isSelf = col("nodeA") === col("nodeB")
    val selfPairs = withYear.filter(isSelf).count()
    val kept = withYear.filter(!isSelf)
    val ordered = kept.select(
      least(col("nodeA"), col("nodeB")).as("nodeA"),
      greatest(col("nodeA"), col("nodeB")).as("nodeB"),
      col("workNodeId"),
      col("year")
    )
    val workPairs = ordered.distinct().persist(StorageLevel.MEMORY_AND_DISK)
    val keptRows = kept.count()
    val distinctRows = workPairs.count()
    val noYear = workPairs.filter(col("year").isNull).count()

    // ---- aggregate per window
    val windows = windowsFrame(spark, ctx)
    val resolvedFlags = canon.researchers.select(col("nodeId"), col("resolved"))
    val edgeId = edgeIdUdf(ctx.graphVersion)
    val edgesRaw = withWindows(workPairs, windows)
      .groupBy("window", "windowStart", "windowEnd", "nodeA", "nodeB")
      .agg(
        count(lit(1)).as("jointPublicationCount"),
        min("year").as("firstCollaborationYear"),
        max("year").as("lastCollaborationYear"),
        sort_array(collect_list("workNodeId")).as("supportingWorkIds")
      )
    val edges = edgesRaw
      .join(
        resolvedFlags.select(col("nodeId").as("nodeA"), col("resolved").as("resolvedA")),
        Seq("nodeA")
      )
      .join(
        resolvedFlags.select(col("nodeId").as("nodeB"), col("resolved").as("resolvedB")),
        Seq("nodeB")
      )
      .select(
        edgeId(col("nodeA"), col("nodeB"), col("windowStart"), col("windowEnd")).as("edgeId"),
        col("nodeA"),
        col("nodeB"),
        col("window"),
        col("windowStart"),
        col("windowEnd"),
        col("jointPublicationCount"),
        col("firstCollaborationYear"),
        col("lastCollaborationYear"),
        col("supportingWorkIds"),
        (col("resolvedA") && col("resolvedB")).as("bothResolved"),
        lit(ctx.graphVersion).as("graphVersion"),
        lit(ctx.runId).as("runId")
      )
      .persist(StorageLevel.MEMORY_AND_DISK)

    val rejects = Rejects
      .unionAll(Seq(rejMention, rejWork, rejWorkNode))
      .persist(StorageLevel.MEMORY_AND_DISK)

    // ---- counts and invariants
    report.count("job2.pairs.read", pairs.count())
    report.count("job2.pairs.selfPairsDropped", selfPairs)
    report.count("job2.pairs.keptBeforeDeduplication", keptRows)
    report.count("job2.pairs.distinctPairWork", distinctRows)
    report.count("job2.pairs.duplicateRowsCollapsed", keptRows - distinctRows)
    report.count("job2.pairs.withoutYearExcludedFromWindows", noYear)
    rejects
      .groupBy("reason")
      .count()
      .collect() // bounded: one row per reject reason (3 reasons)
      .foreach(r => report.count("job2.rejects." + r.getString(0), r.getLong(1)))
    report.count("job2.rejects.total", rejects.count())
    val perWindow = edges
      .groupBy("window")
      .agg(count(lit(1)).as("edges"), sum("jointPublicationCount").as("joint"))
      .collect() // bounded: one row per window
      .map(r => r.getString(0) -> ((r.getLong(1), r.getLong(2))))
      .toMap
    // a window with no edge is reported with zero counts, not left out (empty input, W2)
    ctx.windows.foreach { w =>
      val (n, joint) = perWindow.getOrElse(w.label, (0L, 0L))
      report.count("job2.edges[window=" + w.label + "]", n)
      report.count("job2.jointPublications[window=" + w.label + "]", joint)
    }
    report.invariant(
      "job2.edges.notCanonicalOrSelf",
      edges.filter(col("nodeA") >= col("nodeB")).count()
    )
    CoauthorGraph(edges, workPairs, rejects)
  }
}
