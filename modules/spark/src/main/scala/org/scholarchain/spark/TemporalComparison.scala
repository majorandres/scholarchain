package org.scholarchain.spark

import org.apache.spark.sql.functions._
import org.apache.spark.sql.{Column, DataFrame, SparkSession}
import org.apache.spark.storage.StorageLevel

/** Job 9: per researcher node, the baseline window against the target window
  * (`cfg.spark.comparison`, 2023 against 2024 by default; S6).
  *
  * Output, one row per node that has at least one work in the baseline or the target window:
  *
  *   - identity and window: `nodeId`, `resolved`, `baselineWindow`, `targetWindow`, `presence`
  *     (`both`, `baselineOnly`, `targetOnly`), `inclusionRule`;
  *   - for each of the six measures P, C, T, A, M, W of job 3: `<measure>Baseline`,
  *     `<measure>Target` and `<measure>Delta` (target minus baseline; null unless the node is in
  *     both windows). The measures stay separate; there is no combined score;
  *   - coauthor changes (from the edges): `coauthorsRetained` (in both windows), `coauthorsGained`
  *     (only in the target), `coauthorsLost` (only in the baseline);
  *   - team size: A and M above (`averageCoauthorsPerPaper`, `maxCoauthorsOnOnePaper`);
  *   - component membership: `componentSizeBaseline/Target`, `componentSharedMembers` (the number
  *     of nodes that are in the node's baseline component and also in its target component,
  *     counting the node itself, among nodes present in both windows), plus both component IDs;
  *   - community membership: the same three, with `communitySizeBaseline/Target` and
  *     `communitySharedMembers`, plus both community IDs;
  *   - bridge behavior: crossCommunityDegree, externalCommunitiesTouched and
  *     participationCoefficient in each window, with deltas;
  *   - coreness in each window, with delta.
  *
  * Inclusion rule and limitations (also in the manifest and the README):
  *
  *   1. A work counts in a window by its publication year (S6). A node is in a window when it has
  *      at least one work there. A node that did not publish in one window is absent there, which
  *      is not the same as zero: its row has `presence = baselineOnly` or `targetOnly` and null
  *      deltas.
  *   2. The windows are different years, so their paper sets are disjoint: a delta compares two
  *      different sets of papers, not a change in one set. If one year is only partly covered by
  *      the snapshot (a year in progress), counts for that year are lower for that reason alone.
  *   3. Component and community IDs are the smallest member ID of the window's own structure, so
  *      the same ID in two windows does not mean the same group. Use the shared-member counts, not
  *      ID equality, to compare membership. Communities are label-propagation communities of each
  *      window (see [[CommunitiesJob]]), which are not guaranteed stable between windows even for
  *      unchanged edges.
  *   4. Coreness and bridge values are per window, inherit the limits of jobs 6 to 8, and are not
  *      comparable if a window's label propagation did not converge.
  *   5. The two windows must have equal length for the deltas to be comparable in rate. The
  *      comparison does not check this; the default windows are single years.
  */
object TemporalComparison {

  val Stage: String = "temporal-comparison"

  val InclusionRuleText: String =
    "publication-year: a node is in a window when it has a work published in the window; a node " +
      "absent from a window is not a zero; component and community IDs are window-local"

  /** The six measures of job 3: output name -> metric column. */
  private val Measures: List[(String, String)] = List(
    "publicationCount" -> "publicationCount",
    "distinctCoauthorCount" -> "distinctCoauthorCount",
    "totalCoauthorOccurrences" -> "totalCoauthorOccurrences",
    "averageCoauthorsPerPaper" -> "averageCoauthorsPerPaper",
    "maxCoauthorsOnOnePaper" -> "maxCoauthorsOnOnePaper",
    "weightedDegree" -> "weightedDegree"
  )

  private def side(df: DataFrame, window: String, cols: Seq[String], suffix: String): DataFrame =
    df.filter(col("window") === window)
      .select((col("nodeId") +: cols.map(c => col(c).as(c + suffix))): _*)

  def build(
      spark: SparkSession,
      metrics: DataFrame,
      components: ComponentResult,
      communities: CommunityResult,
      bridges: DataFrame,
      kcore: DataFrame,
      edges: DataFrame,
      ctx: RunContext,
      report: RunReport
  ): DataFrame = {
    val b = ctx.cfg.comparison.baseline
    val t = ctx.cfg.comparison.target
    val measureCols = Measures.map(_._2)

    // ---- the six measures, both sides
    val mb = side(metrics, b, measureCols :+ "resolved", "Baseline")
    val mt = side(metrics, t, measureCols :+ "resolved", "Target")
    val base = mb
      .join(mt, Seq("nodeId"), "full_outer")
      .withColumn("resolved", coalesce(col("resolvedBaseline"), col("resolvedTarget")))
      .drop("resolvedBaseline", "resolvedTarget")
      .withColumn("inBaseline", col("publicationCountBaseline").isNotNull)
      .withColumn("inTarget", col("publicationCountTarget").isNotNull)

    // ---- coauthor sets
    val dir = Iterative.directed(edges)
    val nb = dir
      .filter(col("window") === b)
      .select(col("src").as("nodeId"), col("dst").as("coauthor"))
      .withColumn("inB", lit(true))
    val nt = dir
      .filter(col("window") === t)
      .select(col("src").as("nodeId"), col("dst").as("coauthor"))
      .withColumn("inT", lit(true))
    val coauthors = nb
      .join(nt, Seq("nodeId", "coauthor"), "full_outer")
      .groupBy("nodeId")
      .agg(
        sum(when(col("inB").isNotNull && col("inT").isNotNull, 1L).otherwise(0L))
          .as("coauthorsRetained"),
        sum(when(col("inB").isNull && col("inT").isNotNull, 1L).otherwise(0L))
          .as("coauthorsGained"),
        sum(when(col("inB").isNotNull && col("inT").isNull, 1L).otherwise(0L))
          .as("coauthorsLost")
      )

    // ---- component and community membership: shared members
    def sharedMembership(
        membership: DataFrame,
        extraFilter: Column,
        idCol: String,
        sizeCol: String,
        name: String
    ): DataFrame = {
      val mb2 = membership
        .filter(col("window") === b && extraFilter)
        .select(col("nodeId"), col(idCol).as("idBaseline"), col(sizeCol).as(name + "SizeBaseline"))
      val mt2 = membership
        .filter(col("window") === t && extraFilter)
        .select(col("nodeId"), col(idCol).as("idTarget"), col(sizeCol).as(name + "SizeTarget"))
      val both = mb2.join(mt2, Seq("nodeId"), "full_outer")
      val overlap = both
        .filter(col("idBaseline").isNotNull && col("idTarget").isNotNull)
        .groupBy("idBaseline", "idTarget")
        .agg(count(lit(1)).as(name + "SharedMembers"))
      both
        .join(overlap, Seq("idBaseline", "idTarget"), "left")
        .select(
          col("nodeId"),
          col("idBaseline").as(name + "IdBaseline"),
          col("idTarget").as(name + "IdTarget"),
          col(name + "SizeBaseline"),
          col(name + "SizeTarget"),
          col(name + "SharedMembers")
        )
    }
    val comp = sharedMembership(
      components.membership,
      col("scope") === ComponentsJob.ScopeAll,
      "componentId",
      "componentSize",
      "component"
    )
    val comm = sharedMembership(
      communities.membership,
      col("scope") === ComponentsJob.ScopeAll, // the communities of every node (P6-04)
      "communityId",
      "communitySize",
      "community"
    )

    // ---- bridge behavior and coreness
    val bridgeCols =
      List("crossCommunityDegree", "externalCommunitiesTouched", "participationCoefficient")
    val br = side(bridges, b, bridgeCols, "Baseline").join(
      side(bridges, t, bridgeCols, "Target"),
      Seq("nodeId"),
      "full_outer"
    )
    val core = side(kcore, b, List("coreness"), "Baseline").join(
      side(kcore, t, List("coreness"), "Target"),
      Seq("nodeId"),
      "full_outer"
    )

    val joined = base
      .join(coauthors, Seq("nodeId"), "left")
      .join(comp, Seq("nodeId"), "left")
      .join(comm, Seq("nodeId"), "left")
      .join(br, Seq("nodeId"), "left")
      .join(core, Seq("nodeId"), "left")

    val bothIn = col("inBaseline") && col("inTarget")
    def delta(name: String): Column =
      when(bothIn, col(name + "Target") - col(name + "Baseline")).as(name + "Delta")
    val deltaNames = Measures.map(_._1) ++ List(
      "crossCommunityDegree",
      "externalCommunitiesTouched",
      "participationCoefficient",
      "coreness"
    )
    val valueCols =
      (Measures.map(_._1) ++ bridgeCols :+ "coreness").flatMap(n =>
        List(col(n + "Baseline"), col(n + "Target"))
      )
    val result = joined
      .select(
        List(
          col("nodeId"),
          col("resolved"),
          lit(b).as("baselineWindow"),
          lit(t).as("targetWindow"),
          when(bothIn, "both")
            .when(col("inBaseline"), "baselineOnly")
            .otherwise("targetOnly")
            .as("presence"),
          lit(ctx.cfg.windowInclusionRule).as("inclusionRule")
        ) ++ valueCols ++ deltaNames.distinct.map(delta) ++ List(
          coalesce(col("coauthorsRetained"), lit(0L)).as("coauthorsRetained"),
          coalesce(col("coauthorsGained"), lit(0L)).as("coauthorsGained"),
          coalesce(col("coauthorsLost"), lit(0L)).as("coauthorsLost"),
          col("componentIdBaseline"),
          col("componentIdTarget"),
          col("componentSizeBaseline"),
          col("componentSizeTarget"),
          col("componentSharedMembers"),
          col("communityIdBaseline"),
          col("communityIdTarget"),
          col("communitySizeBaseline"),
          col("communitySizeTarget"),
          col("communitySharedMembers"),
          lit(ctx.metricVersion).as("metricVersion"),
          lit(ctx.runId).as("runId")
        ): _*
      )
      .persist(StorageLevel.MEMORY_AND_DISK)

    // ---- counts and invariants
    val rows = result.count()
    val presence = result
      .groupBy("presence")
      .agg(count(lit(1)).as("n"))
      .collect() // bounded: three presence values
      .map(r => r.getString(0) -> r.getLong(1))
      .toMap
    report.count("job9.rows", rows)
    List("both", "baselineOnly", "targetOnly").foreach(p =>
      report.count("job9.presence[" + p + "]", presence.getOrElse(p, 0L))
    )
    val sums = result
      .agg(
        sum("coauthorsRetained"),
        sum("coauthorsGained"),
        sum("coauthorsLost"),
        sum(
          when(
            col("componentSharedMembers") === col("componentSizeBaseline") &&
              col("componentSharedMembers") === col("componentSizeTarget"),
            1L
          ).otherwise(0L)
        ),
        sum(
          when(
            col("communitySharedMembers") === col("communitySizeBaseline") &&
              col("communitySharedMembers") === col("communitySizeTarget"),
            1L
          ).otherwise(0L)
        )
      )
      .head() // one row
    // a sum over no row is null (no node in either window): the count is 0
    def sumAt(i: Int): Long = if (sums.isNullAt(i)) 0L else sums.getLong(i)
    report.count("job9.coauthorsRetained", sumAt(0))
    report.count("job9.coauthorsGained", sumAt(1))
    report.count("job9.coauthorsLost", sumAt(2))
    report.count("job9.nodesWithUnchangedComponentMembers", sumAt(3))
    report.count("job9.nodesWithUnchangedCommunityMembers", sumAt(4))
    val union = metrics
      .filter(col("window").isin(b, t))
      .select("nodeId")
      .distinct()
      .count()
    report.invariant("job9.rowCountDiffersFromNodeUnion", math.abs(rows - union))
    // retained + lost is the baseline degree and retained + gained the target degree
    report.invariant(
      "job9.coauthorSetsDisagreeWithDegree",
      result
        .filter(
          (col("presence") =!= "targetOnly" &&
            col("coauthorsRetained") + col("coauthorsLost") =!= col(
              "distinctCoauthorCountBaseline"
            )) ||
            (col("presence") =!= "baselineOnly" &&
              col("coauthorsRetained") + col("coauthorsGained") =!= col(
                "distinctCoauthorCountTarget"
              ))
        )
        .count()
    )
    result
  }
}
