package org.scholarchain.spark

import org.apache.spark.sql.expressions.Window
import org.apache.spark.sql.functions._
import org.apache.spark.sql.{Column, DataFrame}
import org.apache.spark.storage.StorageLevel

/** The tables of a Phase 6 run that the semantic units are computed from, read from its Parquet.
  * Every window-partitioned table carries `window` (and `scope`) as a string column.
  */
final case class RunTables(
    researchers: DataFrame,
    works: DataFrame,
    venues: DataFrame,
    topics: DataFrame,
    institutions: DataFrame,
    authored: DataFrame,
    workTopic: DataFrame,
    affiliations: DataFrame,
    collab: DataFrame,
    compMembership: DataFrame,
    commMembership: DataFrame,
    communities: DataFrame,
    coEdges: DataFrame,
    pairs: DataFrame,
    steps: DataFrame,
    comparison: DataFrame,
    wide: DataFrame
)

/** One document type's units: a flat table with `entityId`, the filter columns and `fields` (a
  * struct), plus the columns that name a vertex, for the integrity check.
  *
  * @param filters
  *   the filter columns in output order
  * @param vertexRefs
  *   (column, vertex label) pairs: the ID in the column must be a vertex of that label
  * @param looseRefs
  *   the same, for IDs that may be absent from the vertices; they are counted, not an invariant
  */
final case class UnitSet(
    documentType: String,
    units: DataFrame,
    filters: List[String],
    vertexRefs: List[(String, String)],
    looseRefs: List[(String, String)] = Nil
) {

  /** Common columns, in the order of the JSON line. */
  def jsonColumns: List[String] =
    List("documentType", "entityId", "window", "windowStartYear", "windowEndYear") ++ filters ++
      List("runId", "graphVersion", "metricVersion", "fields")

  /** (vector key, JSON line). The key is `<documentType>:<entityId>:<window>` (L9). */
  def lines: DataFrame =
    units.select(
      concat_ws(
        ":",
        col("documentType"),
        col("entityId"),
        col("window")
      ).as("key"),
      to_json(struct(jsonColumns.map(c => col(c)): _*)).as("json")
    )
}

/** Semantic units for the vector indexes (Phase 7, L9).
  *
  * A unit is one line of JSON: `documentType`, `entityId`, `window`, the filter fields that apply,
  * the run ID and the versions, and `fields`: the computed values and source records that a text is
  * rendered from later (Phase 8, by templates). A unit holds no rendered text and no number that is
  * not in a Phase 6 table.
  *
  * Five document types, one per vector index. All are selected in the widest window (`all` by
  * default), like the Phase 6 summaries; each is bounded by `cfg.spark.summarySplit`, and the sum
  * of the splits by `cfg.spark.maxSemanticSummaries` (A5, S3 Vectors holds at most 10,000 vectors):
  *
  *   - `researcher-profile` (researcher): the researchers with the largest weighted degree W_r,
  *     ties by smaller node ID. `fields.windowMetrics` has P, C, T, A, M, W and the coreness,
  *     bridge, component and community values of every window the researcher is in (a window with
  *     no work is absent, not zero), kept separate. Also the top coauthors, topics, institutions
  *     and most recent works, and the baseline against target comparison of job 9.
  *   - `collaboration-community` (community): the communities of scope `all` with the most members,
  *     ties by smaller community ID. Fields: size, resolved members, edges, top members by W_r, top
  *     topics and institutions of the members.
  *   - `paper-abstract` (work): the works in the window with the most selected researchers as
  *     authors, ties by smaller work ID. The Phase 6 data holds no abstract text, so the fields are
  *     the title, venue, team size, authors and topics; the document type keeps the index name.
  *   - `collaboration-path` (path): the longest found paths of job 5, ties by smaller node IDs.
  *     Fields: the researchers on the path and each hop with its supporting works.
  *   - `topic-institution-summary` (topic or institution): every topic is ranked by its number of
  *     works in the window and every institution by its number of researchers with a work in the
  *     window. The two rankings are interleaved by rank (rank 1 topic, rank 1 institution, rank 2
  *     topic, ...) and the first `topicInstitution` entries are kept, so no ratio between the two
  *     kinds is chosen by this code. Fields: size, top researchers, top communities, most recent
  *     works, and for an institution its top topics.
  *
  * Lists are cut at the run's `summaryListSize`, inline work IDs at
  * `cfg.spark.supportingWorkIdsInline`, and each cut list is followed by its uncut total, so a cut
  * is visible. An absent list means none.
  *
  * Limits: (1) only the widest window is selected, so a researcher, topic or institution that is
  * active in one year but small overall is not selected, although the researcher's other windows
  * are in `fields.windowMetrics`. (2) A topic or institution counts a researcher by authorship of a
  * work in the window, not by the affiliation date. (3) Communities are the label-propagation
  * communities of job 6, which may not have converged (README).
  */
object SemanticUnits {

  val ResearcherProfile = "researcher-profile"
  val CollaborationCommunity = "collaboration-community"
  val PaperAbstract = "paper-abstract"
  val CollaborationPath = "collaboration-path"
  val TopicInstitutionSummary = "topic-institution-summary"

  /** In output order. The vector index of a type is `<documentType>-v1` by default. */
  val DocumentTypes: List[String] = List(
    ResearcherProfile,
    CollaborationCommunity,
    PaperAbstract,
    CollaborationPath,
    TopicInstitutionSummary
  )

  /** What the units need to know about the run. */
  final case class Common(
      runId: String,
      graphVersion: String,
      metricVersion: String,
      window: WindowSpec,
      listSize: Int,
      inlineWorkIds: Int,
      researcherLimit: Int,
      communityLimit: Int,
      pathLimit: Int,
      workLimit: Int,
      topicInstitutionLimit: Int,
      windows: List[WindowSpec]
  )

  private def keep(df: DataFrame): DataFrame = df.persist(StorageLevel.MEMORY_AND_DISK)

  /** For each `key`, the first `limit` rows by `order` as a sorted array `name` of `item`, and the
    * uncut count `name`Total. `order` must be a total order (end with an ID).
    */
  private def topN(
      df: DataFrame,
      key: String,
      order: Seq[Column],
      item: Column,
      limit: Int,
      name: String
  ): DataFrame = {
    val byKey = Window.partitionBy(key)
    df.withColumn("_rk", row_number().over(byKey.orderBy(order: _*)))
      .withColumn("_total", count(lit(1)).over(byKey))
      .filter(col("_rk") <= limit)
      .groupBy(key)
      .agg(
        sort_array(collect_list(struct(col("_rk").as("rk"), item.as("v")))).as("_items"),
        max("_total").as(name + "Total")
      )
      .select(
        col(key),
        transform(col("_items"), x => x.getField("v")).as(name),
        col(name + "Total")
      )
  }

  private def names(t: RunTables, idCol: String, nameCol: String): DataFrame =
    t.researchers.select(col("nodeId").as(idCol), col("displayName").as(nameCol))

  private def inYears(c: Common, yearCol: String = "year"): Column =
    col(yearCol) >= c.window.startYear && col(yearCol) <= c.window.endYear

  private def finish(
      c: Common,
      docType: String,
      df: DataFrame,
      filters: List[String],
      refs: List[(String, String)],
      loose: List[(String, String)] = Nil
  ): UnitSet = {
    val flat = df.select(
      List(
        lit(docType).as("documentType"),
        col("entityId"),
        lit(c.window.label).as("window"),
        lit(c.window.startYear).as("windowStartYear"),
        lit(c.window.endYear).as("windowEndYear")
      ) ++ filters.map(f => col(f)) ++ List(
        lit(c.runId).as("runId"),
        lit(c.graphVersion).as("graphVersion"),
        lit(c.metricVersion).as("metricVersion"),
        col("fields")
      ): _*
    )
    UnitSet(docType, flat, filters, refs, loose)
  }

  /** The researchers of the researcher-profile units, with their rank. Also the author set that the
    * paper units select works from.
    */
  def selectResearchers(t: RunTables, c: Common): DataFrame = {
    val order = Seq(col("weightedDegree").desc, col("nodeId"))
    keep(
      t.collab
        .filter(col("window") === c.window.label)
        .orderBy(order: _*)
        .limit(c.researcherLimit)
        .withColumn("selectionRank", row_number().over(Window.orderBy(order: _*)))
        .select("nodeId", "selectionRank", "maxCoauthorWorkIds")
    )
  }

  def researcherUnits(t: RunTables, c: Common, sel: DataFrame): UnitSet = {
    val w = c.window.label
    val k = c.listSize
    val ew = t.coEdges
      .filter(col("window") === w)
      .select("nodeA", "nodeB", "jointPublicationCount")
    val directed = ew
      .select(col("nodeA").as("nodeId"), col("nodeB").as("co"), col("jointPublicationCount"))
      .unionByName(
        ew.select(col("nodeB").as("nodeId"), col("nodeA").as("co"), col("jointPublicationCount"))
      )
    val coauthors = topN(
      directed.join(sel.select("nodeId"), "nodeId").join(names(t, "co", "coName"), "co"),
      "nodeId",
      Seq(col("jointPublicationCount").desc, col("co")),
      struct(
        col("co").as("researcherId"),
        col("coName").as("displayName"),
        col("jointPublicationCount")
      ),
      k,
      "topCoauthors"
    )
    val authoredInW = t.authored
      .filter(inYears(c))
      .select(col("researcherNodeId").as("nodeId"), col("workNodeId"), col("year"))
      .join(sel.select("nodeId"), "nodeId")
    val topics = topN(
      authoredInW
        .join(t.workTopic.select("workNodeId", "topicId"), "workNodeId")
        .groupBy("nodeId", "topicId")
        .agg(countDistinct("workNodeId").as("workCount"))
        .join(t.topics.select(col("nodeId").as("topicId"), col("label")), "topicId"),
      "nodeId",
      Seq(col("workCount").desc, col("topicId")),
      struct(col("topicId"), col("label"), col("workCount")),
      k,
      "topTopics"
    )
    val institutions = topN(
      t.affiliations
        .select("nodeId", "institutionId", "affiliationRecordCount")
        .join(sel.select("nodeId"), "nodeId")
        .join(
          t.institutions.select(col("nodeId").as("institutionId"), col("name"), col("country")),
          "institutionId"
        ),
      "nodeId",
      Seq(col("affiliationRecordCount").desc, col("institutionId")),
      struct(col("institutionId"), col("name"), col("country"), col("affiliationRecordCount")),
      k,
      "institutions"
    )
    val works = topN(
      authoredInW.join(
        t.works.select(col("nodeId").as("workNodeId"), col("title")),
        "workNodeId"
      ),
      "nodeId",
      Seq(col("year").desc, col("workNodeId")),
      struct(col("workNodeId").as("workId"), col("title"), col("year")),
      k,
      "recentWorks"
    )
    val comparison = t.comparison
      .join(sel.select("nodeId"), "nodeId")
      .select(
        col("nodeId"),
        struct(
          col("baselineWindow"),
          col("targetWindow"),
          col("presence"),
          col("publicationCountDelta"),
          col("distinctCoauthorCountDelta"),
          col("totalCoauthorOccurrencesDelta"),
          col("averageCoauthorsPerPaperDelta"),
          col("maxCoauthorsOnOnePaperDelta"),
          col("weightedDegreeDelta"),
          col("coauthorsRetained"),
          col("coauthorsGained"),
          col("coauthorsLost")
        ).as("comparison")
      )
    val windowMetrics = filter(
      array(
        c.windows.map(_.label).map { label =>
          struct(
            lit(label).as("window") +:
              ExportTables.WindowMetricProps.map { case (n, _) =>
                col(n + "_" + label).as(n)
              }: _*
          )
        }: _*
      ),
      x => x.getField("publicationCount").isNotNull
    )
    val rows = sel
      .join(t.researchers.select("nodeId", "displayName", "resolved"), "nodeId")
      .join(t.wide, Seq("nodeId"), "left")
      .join(coauthors, Seq("nodeId"), "left")
      .join(topics, Seq("nodeId"), "left")
      .join(institutions, Seq("nodeId"), "left")
      .join(works, Seq("nodeId"), "left")
      .join(comparison, Seq("nodeId"), "left")
      .select(
        col("nodeId").as("entityId"),
        col("nodeId").as("researcherId"),
        col("communityId_" + w).as("communityId"),
        struct(
          col("displayName"),
          col("resolved"),
          col("selectionRank"),
          windowMetrics.as("windowMetrics"),
          slice(col("maxCoauthorWorkIds"), 1, c.inlineWorkIds).as("maxCoauthorWorkIds"),
          size(col("maxCoauthorWorkIds")).as("maxCoauthorWorkCount"),
          col("topCoauthors"),
          col("topCoauthorsTotal"),
          col("topTopics"),
          col("topTopicsTotal"),
          col("institutions"),
          col("institutionsTotal"),
          col("recentWorks"),
          col("recentWorksTotal"),
          col("comparison")
        ).as("fields")
      )
    finish(
      c,
      ResearcherProfile,
      rows,
      List("researcherId", "communityId"),
      List(("researcherId", "Researcher"), ("communityId", "Researcher"))
    )
  }

  def communityUnits(t: RunTables, c: Common): UnitSet = {
    val w = c.window.label
    val k = c.listSize
    val inScope = col("window") === w && col("scope") === ComponentsJob.ScopeAll
    val order = Seq(col("communitySize").desc, col("communityId"))
    val comms = keep(
      t.communities
        .filter(inScope)
        .orderBy(order: _*)
        .limit(c.communityLimit)
        .withColumn("selectionRank", row_number().over(Window.orderBy(order: _*)))
    )
    val members = t.commMembership
      .filter(inScope)
      .select("communityId", "nodeId")
      .join(comms.select("communityId"), "communityId")
    val topMembers = topN(
      members
        .join(
          t.collab.filter(col("window") === w).select("nodeId", "weightedDegree"),
          "nodeId"
        )
        .join(names(t, "nodeId", "displayName"), "nodeId"),
      "communityId",
      Seq(col("weightedDegree").desc, col("nodeId")),
      struct(col("nodeId").as("researcherId"), col("displayName"), col("weightedDegree")),
      k,
      "topMembers"
    )
    val topics = topN(
      members
        .join(
          t.authored
            .filter(inYears(c))
            .select(col("researcherNodeId").as("nodeId"), col("workNodeId")),
          "nodeId"
        )
        .join(t.workTopic.select("workNodeId", "topicId"), "workNodeId")
        .groupBy("communityId", "topicId")
        .agg(countDistinct("workNodeId").as("workCount"))
        .join(t.topics.select(col("nodeId").as("topicId"), col("label")), "topicId"),
      "communityId",
      Seq(col("workCount").desc, col("topicId")),
      struct(col("topicId"), col("label"), col("workCount")),
      k,
      "topTopics"
    )
    val institutions = topN(
      members
        .join(t.affiliations.select("nodeId", "institutionId"), "nodeId")
        .groupBy("communityId", "institutionId")
        .agg(countDistinct("nodeId").as("researcherCount"))
        .join(
          t.institutions.select(col("nodeId").as("institutionId"), col("name"), col("country")),
          "institutionId"
        ),
      "communityId",
      Seq(col("researcherCount").desc, col("institutionId")),
      struct(col("institutionId"), col("name"), col("country"), col("researcherCount")),
      k,
      "topInstitutions"
    )
    val rows = comms
      .join(names(t, "communityId", "anchorName"), "communityId")
      .join(topMembers, Seq("communityId"), "left")
      .join(topics, Seq("communityId"), "left")
      .join(institutions, Seq("communityId"), "left")
      .select(
        col("communityId").as("entityId"),
        col("communityId"),
        struct(
          col("selectionRank"),
          col("communitySize"),
          col("resolvedMembers"),
          col("internalEdges"),
          col("crossEdges"),
          col("communityId").as("anchorResearcherId"),
          col("anchorName"),
          col("topMembers"),
          col("topMembersTotal"),
          col("topTopics"),
          col("topTopicsTotal"),
          col("topInstitutions"),
          col("topInstitutionsTotal")
        ).as("fields")
      )
    finish(
      c,
      CollaborationCommunity,
      rows,
      List("communityId"),
      List(("communityId", "Researcher"))
    )
  }

  def paperUnits(t: RunTables, c: Common, sel: DataFrame): UnitSet = {
    val k = c.listSize
    val order = Seq(col("selectedAuthors").desc, col("workNodeId"))
    val selWorks = keep(
      t.authored
        .filter(inYears(c))
        .join(sel.select(col("nodeId").as("researcherNodeId")), "researcherNodeId")
        .groupBy("workNodeId")
        .agg(count(lit(1)).as("selectedAuthors"))
        .orderBy(order: _*)
        .limit(c.workLimit)
        .withColumn("selectionRank", row_number().over(Window.orderBy(order: _*)))
    )
    val authors = topN(
      t.authored
        .select("workNodeId", "researcherNodeId", "position")
        .join(selWorks.select("workNodeId"), "workNodeId")
        .join(names(t, "researcherNodeId", "displayName"), "researcherNodeId"),
      "workNodeId",
      Seq(col("position"), col("researcherNodeId")),
      struct(col("researcherNodeId").as("researcherId"), col("displayName"), col("position")),
      k,
      "authors"
    )
    val topics = topN(
      t.workTopic
        .select("workNodeId", "topicId")
        .join(selWorks.select("workNodeId"), "workNodeId")
        .join(t.topics.select(col("nodeId").as("topicId"), col("label")), "topicId"),
      "workNodeId",
      Seq(col("topicId")),
      struct(col("topicId"), col("label")),
      k,
      "topics"
    )
    val rows = selWorks
      .join(t.works, selWorks("workNodeId") === t.works("nodeId"))
      .join(
        t.venues.select(col("nodeId").as("venueId"), col("name").as("venueName")),
        Seq("venueId"),
        "left"
      )
      .join(authors, Seq("workNodeId"), "left")
      .join(topics, Seq("workNodeId"), "left")
      .select(
        col("workNodeId").as("entityId"),
        col("workNodeId").as("workId"),
        col("year"),
        col("venueId"),
        col("sourceDatasets").as("source"),
        struct(
          col("selectionRank"),
          col("title"),
          col("year"),
          col("yearConflict"),
          col("venueId"),
          col("venueName"),
          col("workType"),
          col("teamSize"),
          col("selectedAuthors"),
          slice(col("sourceWorkIds"), 1, c.inlineWorkIds).as("sourceWorkIds"),
          size(col("sourceWorkIds")).as("sourceWorkCount"),
          col("sourceDatasets"),
          col("authors"),
          col("authorsTotal"),
          col("topics"),
          col("topicsTotal")
        ).as("fields")
      )
    finish(
      c,
      PaperAbstract,
      rows,
      List("workId", "year", "venueId", "source"),
      List(("workId", "Work")),
      // a work's venue may be missing from the venue table (job 1 counts it), so its venueId is a
      // property of the unit, not a reference that must resolve
      List(("venueId", "Venue"))
    )
  }

  def pathUnits(t: RunTables, c: Common): UnitSet = {
    val order = Seq(col("hopDistance").desc, col("nodeA"), col("nodeB"))
    val sp = keep(
      t.pairs
        .filter(col("status") === PathsJob.StatusFound)
        .orderBy(order: _*)
        .limit(c.pathLimit)
        .withColumn("selectionRank", row_number().over(Window.orderBy(order: _*)))
        .select("pairId", "nodeA", "nodeB", "hopDistance", "pathNodeIds", "selectionRank")
    )
    val hops = t.steps
      .join(sp.select("pairId"), "pairId")
      .groupBy("pairId")
      .agg(
        sort_array(
          collect_list(
            struct(
              col("stepIndex"),
              col("fromNodeId").as("fromResearcherId"),
              col("toNodeId").as("toResearcherId"),
              col("jointPublicationCount"),
              col("firstCollaborationYear"),
              col("lastCollaborationYear"),
              size(col("supportingWorkIds")).as("supportingWorkCount"),
              slice(sort_array(col("supportingWorkIds")), 1, c.inlineWorkIds)
                .as("supportingWorkIds")
            )
          )
        ).as("hops")
      )
    val onPath = sp
      .select(col("pairId"), posexplode(col("pathNodeIds")).as(Seq("pos", "nodeId")))
      .join(names(t, "nodeId", "displayName"), "nodeId")
      .groupBy("pairId")
      .agg(
        sort_array(
          collect_list(
            struct(col("pos"), col("nodeId").as("researcherId"), col("displayName"))
          )
        ).as("researchers")
      )
    val rows = sp
      .join(hops, "pairId")
      .join(onPath, "pairId")
      .select(
        col("pairId").as("entityId"),
        col("nodeA").as("startResearcherId"),
        col("nodeB").as("endResearcherId"),
        col("hopDistance").as("pathLength"),
        struct(
          col("selectionRank"),
          col("hopDistance"),
          transform(
            col("researchers"),
            x => struct(x.getField("researcherId"), x.getField("displayName"))
          )
            .as("researchers"),
          col("hops")
        ).as("fields")
      )
    finish(
      c,
      CollaborationPath,
      rows,
      List("startResearcherId", "endResearcherId", "pathLength"),
      List(("startResearcherId", "Researcher"), ("endResearcherId", "Researcher"))
    )
  }

  def topicInstitutionUnits(t: RunTables, c: Common): UnitSet = {
    val w = c.window.label
    val k = c.listSize
    val authoredInW = t.authored
      .filter(inYears(c))
      .select(col("researcherNodeId"), col("workNodeId"))
    val topicMem = authoredInW
      .join(t.workTopic.select("workNodeId", "topicId"), "workNodeId")
      .select(
        col("topicId").as("entityId"),
        lit("topic").as("kind"),
        col("researcherNodeId"),
        col("workNodeId")
      )
    val instMem = t.affiliations
      .select(col("nodeId").as("researcherNodeId"), col("institutionId"))
      .distinct()
      .join(authoredInW, "researcherNodeId")
      .select(
        col("institutionId").as("entityId"),
        lit("institution").as("kind"),
        col("researcherNodeId"),
        col("workNodeId")
      )
    val mem = topicMem.unionByName(instMem)
    // topics first among equal ranks ("topic" sorts after "institution", so descending)
    val cand = keep(
      mem
        .groupBy("entityId", "kind")
        .agg(
          countDistinct("workNodeId").as("workCount"),
          countDistinct("researcherNodeId").as("researcherCount")
        )
        .withColumn(
          "score",
          when(col("kind") === "topic", col("workCount")).otherwise(col("researcherCount"))
        )
        .withColumn(
          "rank",
          row_number().over(
            Window.partitionBy("kind").orderBy(col("score").desc, col("entityId"))
          )
        )
        .orderBy(col("rank"), col("kind").desc, col("entityId"))
        .limit(c.topicInstitutionLimit)
        .withColumn(
          "selectionRank",
          row_number().over(Window.orderBy(col("rank"), col("kind").desc, col("entityId")))
        )
    )
    val selMem = mem.join(cand.select("entityId", "kind"), Seq("entityId", "kind"))
    val meta = t.topics
      .select(
        col("nodeId").as("entityId"),
        lit("topic").as("kind"),
        col("label").as("name"),
        lit(null).cast("string").as("country")
      )
      .unionByName(
        t.institutions.select(
          col("nodeId").as("entityId"),
          lit("institution").as("kind"),
          col("name"),
          col("country")
        )
      )
    val researchers = topN(
      selMem
        .groupBy("entityId", "researcherNodeId")
        .agg(countDistinct("workNodeId").as("workCount"))
        .join(names(t, "researcherNodeId", "displayName"), "researcherNodeId"),
      "entityId",
      Seq(col("workCount").desc, col("researcherNodeId")),
      struct(col("researcherNodeId").as("researcherId"), col("displayName"), col("workCount")),
      k,
      "topResearchers"
    )
    val communities = topN(
      selMem
        .select("entityId", "researcherNodeId")
        .distinct()
        .join(
          t.commMembership
            .filter(col("window") === w && col("scope") === ComponentsJob.ScopeAll)
            .select(col("nodeId").as("researcherNodeId"), col("communityId")),
          "researcherNodeId"
        )
        .groupBy("entityId", "communityId")
        .agg(count(lit(1)).as("researcherCount")),
      "entityId",
      Seq(col("researcherCount").desc, col("communityId")),
      struct(col("communityId"), col("researcherCount")),
      k,
      "topCommunities"
    )
    val works = topN(
      selMem
        .select("entityId", "workNodeId")
        .distinct()
        .join(
          t.works.select(col("nodeId").as("workNodeId"), col("title"), col("year")),
          "workNodeId"
        ),
      "entityId",
      Seq(col("year").desc, col("workNodeId")),
      struct(col("workNodeId").as("workId"), col("title"), col("year")),
      k,
      "recentWorks"
    )
    val instTopics = topN(
      selMem
        .filter(col("kind") === "institution")
        .select("entityId", "workNodeId")
        .distinct()
        .join(t.workTopic.select("workNodeId", "topicId"), "workNodeId")
        .groupBy("entityId", "topicId")
        .agg(count(lit(1)).as("workCount"))
        .join(t.topics.select(col("nodeId").as("topicId"), col("label")), "topicId"),
      "entityId",
      Seq(col("workCount").desc, col("topicId")),
      struct(col("topicId"), col("label"), col("workCount")),
      k,
      "topTopics"
    )
    val rows = cand
      .join(meta, Seq("entityId", "kind"))
      .join(researchers, Seq("entityId"), "left")
      .join(communities, Seq("entityId"), "left")
      .join(works, Seq("entityId"), "left")
      .join(instTopics, Seq("entityId"), "left")
      .select(
        col("entityId"),
        when(col("kind") === "topic", col("entityId")).as("topicId"),
        when(col("kind") === "institution", col("entityId")).as("institutionId"),
        struct(
          col("selectionRank"),
          col("kind"),
          col("name"),
          col("country"),
          col("workCount"),
          col("researcherCount"),
          col("topResearchers"),
          col("topResearchersTotal"),
          col("topCommunities"),
          col("topCommunitiesTotal"),
          col("recentWorks"),
          col("recentWorksTotal"),
          col("topTopics"),
          col("topTopicsTotal")
        ).as("fields")
      )
    finish(
      c,
      TopicInstitutionSummary,
      rows,
      List("topicId", "institutionId"),
      List(("topicId", "Topic"), ("institutionId", "Institution"))
    )
  }

  /** The five unit sets of the run. The selected researchers are persisted while the units are
    * built; the caller unpersists nothing (the session ends with the job).
    */
  def build(t: RunTables, c: Common): List[UnitSet] = {
    val sel = selectResearchers(t, c)
    List(
      researcherUnits(t, c, sel),
      communityUnits(t, c),
      paperUnits(t, c, sel),
      pathUnits(t, c),
      topicInstitutionUnits(t, c)
    )
  }
}
