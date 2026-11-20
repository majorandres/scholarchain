package org.scholarchain.spark

import org.apache.spark.sql.expressions.{UserDefinedFunction, Window}
import org.apache.spark.sql.functions._
import org.apache.spark.sql.{Column, DataFrame, SparkSession}
import org.apache.spark.storage.StorageLevel
import org.scholarchain.core.Hashing

/** Job 10: semantic summaries for later embedding (S7).
  *
  * Four types, each bounded by `cfg.spark.summarySplit` (their sum is at most
  * `cfg.spark.maxSemanticSummaries`, because S3 Vectors holds at most 10k vectors):
  *
  *   - `researcher`: the researchers of the widest window with the largest weighted degree W_r
  *     (ties: smaller node ID first). Text lists P, C, T, A, M, W, component size, community size,
  *     coreness, cross-community degree, participation coefficient and the top coauthors.
  *   - `community`: the communities of that window (scope `all`, every node: the resolved-only
  *     communities of job 6 are not summarised, and the researcher text's community size is also
  *     scope `all`) with the most members (ties: smaller community ID). Text lists the size,
  *     resolved members, internal and external edges, and the members with the highest weighted
  *     degree.
  *   - `path`: the found paths of job 5, the longest first (ties: smaller node IDs). Text lists the
  *     researchers on the path and the supporting works of each edge.
  *   - `work`: the works of the window that have the most selected researchers as authors (ties:
  *     smaller work ID). Text lists title, year, venue, team size, authors and topics.
  *
  * Every text is a fixed template filled only from computed fields (metric, component, community,
  * bridge, coreness and path tables) and source records (names, titles, venues, topics). No model
  * is called, and no number in a text is computed outside the tables. Lists are cut at
  * `summaryListSize` items, with "(+N more)" when cut, so a text is bounded. Each row carries
  * `summaryId` (a hash of type, subject, window and metric version), `contentHash` of the text
  * (`sha256:`), `sourceIds` (the node and work IDs the text names, sorted), the window, the graph
  * version, the metric version and the run ID.
  *
  * Limits: (1) the selection is of the widest window only (`all` by default), so a researcher who
  * is active only in one year but has a low overall weighted degree is not selected. (2) A summary
  * states the computed values; it does not interpret them. (3) The `work` summaries cover the works
  * of the selected researchers; if the researcher split is smaller than the number of researchers,
  * works of unselected researchers have no summary. (4) The path summaries are limited to paths
  * that job 5 found; pairs with another status have none.
  */
object SemanticSummaries {

  val Stage: String = "semantic-summaries"

  val TypeResearcher = "researcher"
  val TypeCommunity = "community"
  val TypePath = "path"
  val TypeWork = "work"

  private def summaryIdUdf(metricVersion: String): UserDefinedFunction =
    udf((typ: String, subject: String, window: String) =>
      Hashing.hashedId("sc-summary", List(typ, subject, window, metricVersion))
    )

  private val hashUdf: UserDefinedFunction = udf((text: String) => Hashing.contentHash(text))

  /** Items of each `key`, cut at `limit` by `order`: a sorted array `items` of structs (rk, id,
    * text) and the uncut count `total`.
    */
  private def topList(
      df: DataFrame,
      key: String,
      order: Seq[Column],
      id: String,
      text: String,
      limit: Int
  ): DataFrame =
    df.withColumn("rk", row_number().over(Window.partitionBy(key).orderBy(order: _*)))
      .withColumn("total", count(lit(1)).over(Window.partitionBy(key)))
      .filter(col("rk") <= limit)
      .groupBy(key)
      .agg(
        sort_array(collect_list(struct(col("rk"), col(id).as("id"), col(text).as("text"))))
          .as("items"),
        max("total").as("total")
      )

  private def listText(items: Column, total: Column, limit: Int, ifEmpty: String): Column =
    when(
      coalesce(total, lit(0L)) === 0L,
      lit(ifEmpty)
    ).otherwise(
      concat(
        concat_ws(", ", transform(items, x => x.getField("text"))),
        when(total > limit.toLong, concat(lit(" (+"), total - limit.toLong, lit(" more)")))
          .otherwise(lit(""))
      )
    )

  private def ids(items: Column): Column = transform(items, x => x.getField("id"))

  /** The sentence that labels a researcher's oversize works (P6-03, P6-13), empty when there are
    * none. A work is oversize when every source version of it has more than `maxTeamSize` authors.
    * Hadoop made no coauthor pair for such a work, so the coauthor counts leave it out; the
    * sentence says how many works that is and why. With `includeOversizePairs` the pairs were read,
    * so the sentence says that instead and claims no exclusion.
    */
  private def oversizeNote(ctx: RunContext): Column = {
    val max = ctx.params.maxTeamSize
    val tail =
      if (ctx.params.includeOversizePairs)
        " (their pairs were included in the coauthor counts)."
      else
        " (such a work makes no coauthor pairs, so it adds nothing to the distinct " +
          "coauthors, the weighted degree or the graph measures; it still counts in " +
          "publications, coauthor occurrences and the maximum)."
    val head =
      if (ctx.params.includeOversizePairs)
        " Works with more than " + max + " authors in every source version: "
      else
        " Works with more than " + max +
          " authors in every source version, left out of the coauthor counts: "
    when(
      col("oversizeWorkCount") > 0L,
      concat(lit(head), col("oversizeWorkCount").cast("string"), lit(tail))
    ).otherwise(lit(""))
  }

  private def emptyStrings: Column = typedLit(Seq.empty[String])

  def build(
      spark: SparkSession,
      canon: CanonicalTables,
      metrics: DataFrame,
      components: ComponentResult,
      communities: CommunityResult,
      bridges: DataFrame,
      kcore: DataFrame,
      edges: DataFrame,
      paths: PathResult,
      ctx: RunContext,
      report: RunReport
  ): DataFrame = {
    val w = Iterative.widest(ctx)
    val inW = col("window") === w.label
    // P6-04: the summaries describe the communities of scope `all` (every node, S2)
    val inScopeAll = col("scope") === ComponentsJob.ScopeAll
    val communityMembership = communities.membership.filter(inW && inScopeAll)
    val split = ctx.cfg.summarySplit
    val limit = ctx.params.summaryListSize
    val names = canon.researchers.select(col("nodeId"), col("displayName"))
    val nameOf = (idCol: String, nameCol: String) =>
      names.select(col("nodeId").as(idCol), col("displayName").as(nameCol))

    // ---- researchers
    val selected = metrics
      .filter(inW)
      .orderBy(col("weightedDegree").desc, col("nodeId"))
      .limit(split.researcher)
      .withColumn(
        "selectionRank",
        row_number().over(Window.orderBy(col("weightedDegree").desc, col("nodeId")))
      )
      .select(
        "nodeId",
        "resolved",
        "publicationCount",
        "distinctCoauthorCount",
        "totalCoauthorOccurrences",
        "averageCoauthorsPerPaper",
        "maxCoauthorsOnOnePaper",
        "maxCoauthorWorkIds",
        "weightedDegree",
        "oversizeWorkCount",
        "selectionRank"
      )
      .persist(StorageLevel.MEMORY_AND_DISK)
    val ew = edges.filter(inW).select("nodeA", "nodeB", "jointPublicationCount")
    val directedWeighted = ew
      .select(col("nodeA").as("nodeId"), col("nodeB").as("co"), col("jointPublicationCount"))
      .unionByName(
        ew.select(col("nodeB").as("nodeId"), col("nodeA").as("co"), col("jointPublicationCount"))
      )
    val coauthorItems = topList(
      directedWeighted
        .join(selected.select("nodeId"), "nodeId")
        .join(nameOf("co", "coName"), "co")
        .withColumn(
          "coText",
          format_string("%s (%d)", col("coName"), col("jointPublicationCount"))
        ),
      "nodeId",
      Seq(col("jointPublicationCount").desc, col("co")),
      "co",
      "coText",
      limit
    )
    val researcherRows = selected
      .join(names, "nodeId")
      .join(
        components.membership
          .filter(inW && col("scope") === ComponentsJob.ScopeAll)
          .select("nodeId", "componentSize"),
        "nodeId"
      )
      .join(communityMembership.select("nodeId", "communitySize"), "nodeId")
      .join(
        bridges.filter(inW).select("nodeId", "crossCommunityDegree", "participationCoefficient"),
        "nodeId"
      )
      .join(kcore.filter(inW).select("nodeId", "coreness"), "nodeId")
      .join(coauthorItems, Seq("nodeId"), "left")
      .select(
        lit(TypeResearcher).as("summaryType"),
        col("nodeId").as("subjectId"),
        col("selectionRank"),
        concat(
          format_string(
            "%s (%s) in window %s (%d-%d). Publications: %d. Distinct coauthors: %d. " +
              "Coauthor occurrences: %d. Average coauthors per paper: %s. " +
              "Maximum coauthors on one paper: %d. Weighted degree: %d. Component size: %d. " +
              "Community size: %d. Coreness: %d. Cross-community degree: %d. " +
              "Participation coefficient: %s. Top coauthors by joint publications: %s.",
            col("displayName"),
            when(col("resolved"), "resolved").otherwise("unresolved mention"),
            lit(w.label),
            lit(w.startYear),
            lit(w.endYear),
            col("publicationCount"),
            col("distinctCoauthorCount"),
            col("totalCoauthorOccurrences"),
            when(
              col("averageCoauthorsPerPaper").isNotNull,
              format_string("%.2f", col("averageCoauthorsPerPaper"))
            ).otherwise("n/a"),
            col("maxCoauthorsOnOnePaper"),
            col("weightedDegree"),
            col("componentSize"),
            col("communitySize"),
            col("coreness"),
            col("crossCommunityDegree"),
            when(
              col("participationCoefficient").isNotNull,
              format_string("%.3f", col("participationCoefficient"))
            ).otherwise("n/a"),
            listText(col("items"), col("total"), limit, "none")
          ),
          oversizeNote(ctx)
        ).as("text"),
        sort_array(
          array_distinct(
            concat(
              array(col("nodeId")),
              coalesce(ids(col("items")), emptyStrings),
              slice(col("maxCoauthorWorkIds"), 1, limit)
            )
          )
        ).as("sourceIds")
      )

    // ---- communities
    val selectedCommunities = communities.communities
      .filter(inW && inScopeAll)
      .orderBy(col("communitySize").desc, col("communityId"))
      .limit(split.community)
      .withColumn(
        "selectionRank",
        row_number().over(Window.orderBy(col("communitySize").desc, col("communityId")))
      )
      .persist(StorageLevel.MEMORY_AND_DISK)
    val memberItems = topList(
      communityMembership
        .select("communityId", "nodeId")
        .join(selectedCommunities.select("communityId"), "communityId")
        .join(metrics.filter(inW).select("nodeId", "weightedDegree"), "nodeId")
        .join(names, "nodeId")
        .withColumn("mText", format_string("%s (%d)", col("displayName"), col("weightedDegree"))),
      "communityId",
      Seq(col("weightedDegree").desc, col("nodeId")),
      "nodeId",
      "mText",
      limit
    )
    val communityRows = selectedCommunities
      .join(nameOf("communityId", "anchorName"), "communityId")
      .join(memberItems, Seq("communityId"), "left")
      .select(
        lit(TypeCommunity).as("summaryType"),
        col("communityId").as("subjectId"),
        col("selectionRank"),
        format_string(
          "Community anchored at %s in window %s (%d-%d). Researchers: %d (%d resolved). " +
            "Internal edges: %d. Edges to other communities: %d. " +
            "Highest weighted degree: %s.",
          col("anchorName"),
          lit(w.label),
          lit(w.startYear),
          lit(w.endYear),
          col("communitySize"),
          col("resolvedMembers"),
          col("internalEdges"),
          col("crossEdges"),
          listText(col("items"), col("total"), limit, "none")
        ).as("text"),
        sort_array(
          array_distinct(
            concat(array(col("communityId")), coalesce(ids(col("items")), emptyStrings))
          )
        ).as("sourceIds")
      )

    // ---- paths
    val selectedPaths = paths.pairs
      .filter(col("status") === PathsJob.StatusFound)
      .orderBy(col("hopDistance").desc, col("nodeA"), col("nodeB"))
      .limit(split.path)
      .withColumn(
        "selectionRank",
        row_number().over(Window.orderBy(col("hopDistance").desc, col("nodeA"), col("nodeB")))
      )
      .select("pairId", "nodeA", "nodeB", "hopDistance", "pathNodeIds", "selectionRank")
      .persist(StorageLevel.MEMORY_AND_DISK)
    val stepRows = paths.steps
      .join(selectedPaths.select("pairId"), "pairId")
      .join(nameOf("fromNodeId", "fromName"), "fromNodeId")
      .join(nameOf("toNodeId", "toName"), "toNodeId")
      .withColumn("listed", slice(col("supportingWorkIds"), 1, limit))
      .withColumn(
        "stepText",
        concat(
          col("fromName"),
          lit(" > "),
          col("toName"),
          lit(": "),
          concat_ws(", ", col("listed")),
          when(
            size(col("supportingWorkIds")) > limit,
            concat(lit(" (+"), size(col("supportingWorkIds")) - limit, lit(" more)"))
          ).otherwise(lit(""))
        )
      )
      .groupBy("pairId")
      .agg(
        sort_array(
          collect_list(
            struct(
              col("stepIndex"),
              col("fromName"),
              col("toName"),
              col("stepText"),
              col("listed")
            )
          )
        ).as("items")
      )
    val pathRows = selectedPaths
      .join(stepRows, "pairId")
      .join(nameOf("nodeA", "nameA"), "nodeA")
      .join(nameOf("nodeB", "nameB"), "nodeB")
      .select(
        lit(TypePath).as("summaryType"),
        col("pairId").as("subjectId"),
        col("selectionRank"),
        format_string(
          "Shortest path of %d hops between %s and %s in window %s (%d-%d): %s. " +
            "Supporting works: %s.",
          col("hopDistance"),
          col("nameA"),
          col("nameB"),
          lit(w.label),
          lit(w.startYear),
          lit(w.endYear),
          concat_ws(
            " > ",
            concat(
              array(element_at(col("items"), 1).getField("fromName")),
              transform(col("items"), x => x.getField("toName"))
            )
          ),
          concat_ws("; ", transform(col("items"), x => x.getField("stepText")))
        ).as("text"),
        sort_array(
          array_distinct(
            concat(
              col("pathNodeIds"),
              flatten(transform(col("items"), x => x.getField("listed")))
            )
          )
        ).as("sourceIds")
      )

    // ---- works of the selected researchers
    val selectedWorks = canon.authored
      .join(
        selected.select(col("nodeId").as("researcherNodeId")),
        "researcherNodeId"
      )
      .filter(col("year") >= w.startYear && col("year") <= w.endYear)
      .groupBy("workNodeId")
      .agg(count(lit(1)).as("selectedAuthors"))
      .orderBy(col("selectedAuthors").desc, col("workNodeId"))
      .limit(split.work)
      .withColumn(
        "selectionRank",
        row_number().over(Window.orderBy(col("selectedAuthors").desc, col("workNodeId")))
      )
      .persist(StorageLevel.MEMORY_AND_DISK)
    val authorItems = topList(
      canon.authored
        .select("workNodeId", "researcherNodeId", "position")
        .join(selectedWorks.select("workNodeId"), "workNodeId")
        .join(nameOf("researcherNodeId", "authorName"), "researcherNodeId"),
      "workNodeId",
      Seq(col("position"), col("researcherNodeId")),
      "researcherNodeId",
      "authorName",
      limit
    ).select(col("workNodeId"), col("items").as("authorItems"), col("total").as("authorTotal"))
    val topicItems = topList(
      canon.workTopic
        .select("workNodeId", "topicId")
        .join(selectedWorks.select("workNodeId"), "workNodeId")
        .join(canon.topics.select(col("nodeId").as("topicId"), col("label")), "topicId"),
      "workNodeId",
      Seq(col("topicId")),
      "topicId",
      "label",
      limit
    ).select(col("workNodeId"), col("items").as("topicItems"), col("total").as("topicTotal"))
    val workRows = selectedWorks
      .join(canon.works, selectedWorks("workNodeId") === canon.works("nodeId"))
      .join(
        canon.venues.select(col("nodeId").as("venueId"), col("name").as("venueName")),
        Seq("venueId"),
        "left"
      )
      .join(authorItems, "workNodeId")
      .join(topicItems, Seq("workNodeId"), "left")
      .select(
        lit(TypeWork).as("summaryType"),
        col("workNodeId").as("subjectId"),
        col("selectionRank"),
        format_string(
          "%s (%s). Venue: %s. Team size: %d. Authors: %s. Topics: %s.",
          col("title"),
          col("year").cast("string"),
          coalesce(col("venueName"), lit("unknown")),
          col("teamSize"),
          listText(col("authorItems"), col("authorTotal"), limit, "none"),
          listText(col("topicItems"), col("topicTotal"), limit, "none")
        ).as("text"),
        sort_array(
          array_distinct(
            concat(
              array(col("workNodeId")),
              slice(col("sourceWorkIds"), 1, limit),
              ids(col("authorItems")),
              coalesce(ids(col("topicItems")), emptyStrings)
            )
          )
        ).as("sourceIds")
      )

    // ---- common columns
    val summaryId = summaryIdUdf(ctx.metricVersion)
    val summaries = researcherRows
      .unionByName(communityRows)
      .unionByName(pathRows)
      .unionByName(workRows)
      .select(
        summaryId(col("summaryType"), col("subjectId"), lit(w.label)).as("summaryId"),
        col("summaryType"),
        col("subjectId"),
        lit(w.label).as("window"),
        lit(w.startYear).as("windowStart"),
        lit(w.endYear).as("windowEnd"),
        col("selectionRank"),
        col("text"),
        hashUdf(col("text")).as("contentHash"),
        col("sourceIds"),
        lit(ctx.graphVersion).as("graphVersion"),
        lit(ctx.metricVersion).as("metricVersion"),
        lit(ctx.runId).as("runId")
      )
      .persist(StorageLevel.MEMORY_AND_DISK)

    // ---- counts and invariants
    val perType = summaries
      .groupBy("summaryType")
      .agg(count(lit(1)).as("n"))
      .collect() // bounded: four types
      .map(r => r.getString(0) -> r.getLong(1))
      .toMap
    val limits = Map(
      TypeResearcher -> split.researcher,
      TypeCommunity -> split.community,
      TypePath -> split.path,
      TypeWork -> split.work
    )
    limits.keys.toList.sorted.foreach(t =>
      report.count("job10.summaries[type=" + t + "]", perType.getOrElse(t, 0L))
    )
    val total = perType.values.sum
    report.count("job10.summaries.total", total)
    report.count("job10.summaries.maxSemanticSummaries", ctx.cfg.maxSemanticSummaries.toLong)
    report.invariant(
      "job10.summariesOverTotalBound",
      math.max(0L, total - ctx.cfg.maxSemanticSummaries)
    )
    report.invariant(
      "job10.summariesOverTypeBound",
      limits.map { case (t, m) => math.max(0L, perType.getOrElse(t, 0L) - m) }.sum
    )
    report.invariant(
      "job10.summariesWithoutSourceIdsOrText",
      summaries
        .filter(size(col("sourceIds")) === 0 || col("text").isNull || col("text") === "")
        .count()
    )
    report.invariant(
      "job10.duplicateSummaryIds",
      total - summaries.select("summaryId").distinct().count()
    )
    summaries
  }
}
