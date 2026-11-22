package org.scholarchain.spark

import org.apache.spark.sql.expressions.UserDefinedFunction
import org.apache.spark.sql.functions._
import org.apache.spark.sql.types.StructType
import org.apache.spark.sql.{Column, DataFrame, Row, SparkSession}
import org.scholarchain.core.{EdgeType, NodeType, StableIds}

/** A property column of a Gremlin CSV file: the column of the table and its Neptune type. */
final case class Prop(name: String, typ: String)

/** One CSV file group of the exports job. `df` has the ID first (`_id`; edges: `_id`, `_from`,
  * `_to`, then `_label`; vertices: `_id`, `_label`), then one column per property. `header` is the
  * Gremlin header, in the same order.
  */
final case class ExportTable(kind: String, label: String, df: DataFrame, header: Seq[String]) {
  def isVertex: Boolean = kind == ExportTables.Vertex
}

/** A label that is not exported, with the reason and the evidence for it. Nothing is invented: a
  * label with no data in the run has no file and one of these records.
  */
final case class NotExported(label: String, kind: String, reason: String, evidence: String)

/** The result of [[ExportTables.build]]. `evidence` has one row per coauthor edge: `shard`,
  * `edgeId`, `json` (the line of the evidence shard).
  */
final case class BuiltTables(
    tables: List[ExportTable],
    evidence: Option[DataFrame],
    notExported: List[NotExported]
)

/** The graph tables of the exports job: Neptune Gremlin CSV for each vertex and edge label (Phase
  * 7, L6).
  *
  * Rules of the format (Neptune bulk-load, Gremlin CSV): every file has a header row; vertex
  * properties are declared `name:Type(single)`; edge properties are single by definition. No
  * property is an array or a set: a list that Phase 6 wrote as `String[]` is one string with the
  * items joined by `;` (an item's own `;` is replaced by `,`). Rows with the same `~id` would apply
  * to one element, so every ID is written once. `~id` values are the Spark output stable IDs: the
  * node IDs of the Phase 6 tables, the coauthor edge IDs of job 2, the run ID for the snapshot
  * vertex, and `StableIds.graphEdgeId` for the other edges.
  *
  * Labels follow core's `graphLabel`. `AUTHORED` runs from the researcher to the work (Phase 6
  * wrote `AUTHORED_BY` the other way). `SUPPORTED_BY` is not here: it needs `TextChunk` nodes of
  * Phase 8.
  */
object ExportTables {

  val Vertex = "vertex"
  val Edge = "edge"

  /** Researcher metrics written as one property per metric per window: `<name>_<window label>`.
    * Each is a Phase 6 value of scope `all`; a researcher with no work in a window has no value for
    * it (absent, not zero).
    */
  val WindowMetricProps: List[(String, String)] = List(
    "publicationCount" -> "Long", // P_r
    "distinctCoauthorCount" -> "Long", // C_r
    "totalCoauthorOccurrences" -> "Long", // T_r
    "averageCoauthorsPerPaper" -> "Double", // A_r
    "maxCoauthorsOnOnePaper" -> "Long", // M_r
    "weightedDegree" -> "Long", // W_r
    "oversizeWorkCount" -> "Long",
    "crossCommunityDegree" -> "Long",
    "externalCommunitiesTouched" -> "Long",
    "participationCoefficient" -> "Double",
    "coreness" -> "Int",
    "componentId" -> "String",
    "componentSize" -> "Long",
    "communityId" -> "String",
    "communitySize" -> "Long"
  )

  /** A window label becomes part of a property name, so it must be plain. */
  val WindowLabelRe: String = "^[A-Za-z0-9_]+$"

  private def joinList(c: Column): Column =
    concat_ws(";", transform(c, x => regexp_replace(x, ";", ",")))

  private def edgeId(et: EdgeType, version: String): UserDefinedFunction =
    udf((from: String, to: String) => StableIds.graphEdgeId(et, true, from, to, version, None, Nil))

  private def vertex(label: String, df: DataFrame, props: Seq[Prop]): ExportTable = {
    val out = df.select(
      (col("_id") :: lit(label).as("_label") :: props.map(p => col(p.name)).toList): _*
    )
    ExportTable(
      Vertex,
      label,
      out,
      "~id" :: "~label" :: props.map(p => p.name + ":" + p.typ + "(single)").toList
    )
  }

  private def edge(label: String, df: DataFrame, props: Seq[Prop]): ExportTable = {
    val out = df.select(
      (col("_id") :: col("_from") :: col("_to") :: lit(label).as("_label") ::
        props.map(p => col(p.name)).toList): _*
    )
    ExportTable(
      Edge,
      label,
      out,
      "~id" :: "~from" :: "~to" :: "~label" :: props.map(p => p.name + ":" + p.typ).toList
    )
  }

  private val Version = List(Prop("graphVersion", "String"), Prop("runId", "String"))

  /** Researcher metrics of every window on one row per node: `<metric>_<label>` columns. Built from
    * the job 3, 7 and 8 tables and the scope `all` membership of jobs 4 and 6.
    */
  def wideMetrics(
      collab: DataFrame,
      bridge: DataFrame,
      kcore: DataFrame,
      comp: DataFrame,
      comm: DataFrame,
      windows: List[WindowSpec]
  ): DataFrame = {
    def frame(w: WindowSpec): DataFrame = {
      val inW = col("window") === w.label
      val inScope = inW && col("scope") === ComponentsJob.ScopeAll
      val c = collab
        .filter(inW)
        .select(
          col("nodeId"),
          col("publicationCount"),
          col("distinctCoauthorCount"),
          col("totalCoauthorOccurrences"),
          col("averageCoauthorsPerPaper"),
          col("maxCoauthorsOnOnePaper"),
          col("weightedDegree"),
          col("oversizeWorkCount")
        )
      val b = bridge
        .filter(inW)
        .select(
          "nodeId",
          "crossCommunityDegree",
          "externalCommunitiesTouched",
          "participationCoefficient"
        )
      val k = kcore.filter(inW).select("nodeId", "coreness")
      val cp = comp.filter(inScope).select("nodeId", "componentId", "componentSize")
      val cm = comm.filter(inScope).select("nodeId", "communityId", "communitySize")
      val joined = c
        .join(b, Seq("nodeId"), "left")
        .join(k, Seq("nodeId"), "left")
        .join(cp, Seq("nodeId"), "left")
        .join(cm, Seq("nodeId"), "left")
      joined.select(
        col("nodeId") :: WindowMetricProps.map { case (n, _) =>
          col(n).as(n + "_" + w.label)
        }: _*
      )
    }
    windows
      .map(frame)
      .reduceLeft((a, b) => a.join(b, Seq("nodeId"), "full_outer"))
  }

  /** Property list of the Researcher vertex: the fixed ones, then each window's metrics in window
    * order.
    */
  def researcherProps(windows: List[WindowSpec]): List[Prop] =
    List(
      Prop("displayName", "String"),
      Prop("resolved", "Bool"),
      Prop("mentionCount", "Long"),
      Prop("hasResearcherRecord", "Bool"),
      Prop("externalIds", "String")
    ) ++ Version ++ windows.flatMap(w =>
      WindowMetricProps.map { case (n, t) => Prop(n + "_" + w.label, t) }
    ) ++ NameKeyProps

  /** The name keys (Phase 9 wave 0), appended after every earlier column of the vertex. */
  val NameKeyProps: List[Prop] = List(Prop("nameKey", "String"), Prop("baseNameKey", "String"))

  /** The evidence line of one coauthor edge: every supporting work ID, sorted. */
  private def evidenceJson: Column =
    to_json(
      struct(
        col("edgeId"),
        col("window"),
        col("nodeA").as("src"),
        col("nodeB").as("dst"),
        col("allIds").as("supportingWorkIds")
      )
    )

  /** Where the evidence of one shard is written, relative to the run root. */
  def evidenceNaming(dir: String, shards: Int): ShardNaming =
    ShardNaming(dir, "shard=", math.max(4, (shards - 1).toString.length), ".jsonl")

  /** The Neptune tables of a run. `mentions` is the table of resolved author mentions (`mentionId`,
    * `researcherId`, `matchPath`, `clusterSize`, `mentionName`) or the reason there is none.
    * `mentionName` is the Phase 4 `normalizedName` of the mention (or its raw name), or null.
    */
  def build(
      spark: SparkSession,
      t: RunTables,
      info: RunInfo,
      params: ExportParams,
      evidenceDir: String,
      mentions: Either[String, DataFrame],
      absentTables: Map[String, String],
      report: RunReport
  ): BuiltTables = {
    val gv = lit(info.graphVersion).as("graphVersion")
    val rid = lit(info.runId).as("runId")
    val version = info.graphVersion
    val windows = info.windows

    def missing(
        label: String,
        kind: String,
        table: String,
        df: DataFrame
    ): Option[NotExported] =
      absentTables
        .get(table)
        .map(r => NotExported(label, kind, r, table))
        .orElse(
          if (df.isEmpty)
            Some(NotExported(label, kind, "the run's table has no rows", table))
          else None
        )

    // ---- vertices
    val researchers = vertex(
      "Researcher",
      t.researchers
        .join(t.wide, Seq("nodeId"), "left")
        .select(
          List(
            col("nodeId").as("_id"),
            col("displayName"),
            col("resolved"),
            col("mentionCount"),
            col("hasResearcherRecord"),
            joinList(col("externalIds")).as("externalIds"),
            gv,
            rid
          ) ++ windows
            .flatMap(w => WindowMetricProps.map { case (n, _) => col(n + "_" + w.label) }) ++
            List(
              NameKeys.nameKeyUdf(col("displayName")).as("nameKey"),
              NameKeys.baseNameKeyUdf(col("displayName")).as("baseNameKey")
            ): _*
        ),
      researcherProps(windows)
    )
    val works = vertex(
      "Work",
      t.works.select(
        col("nodeId").as("_id"),
        col("title"),
        col("year"),
        col("yearConflict"),
        col("venueId"),
        col("workType"),
        col("teamSize"),
        joinList(col("sourceWorkIds")).as("sourceWorkIds"),
        joinList(col("sourceDatasets")).as("sourceDatasets"),
        gv,
        rid
      ),
      List(
        Prop("title", "String"),
        Prop("year", "Int"),
        Prop("yearConflict", "Bool"),
        Prop("venueId", "String"),
        Prop("workType", "String"),
        Prop("teamSize", "Long"),
        Prop("sourceWorkIds", "String"),
        Prop("sourceDatasets", "String")
      ) ++ Version
    )
    val venues = vertex(
      "Venue",
      t.venues.select(
        col("nodeId").as("_id"),
        col("name"),
        col("venueType"),
        joinList(col("sourceDatasets")).as("sourceDatasets"),
        gv,
        rid
      ),
      List(Prop("name", "String"), Prop("venueType", "String"), Prop("sourceDatasets", "String")) ++
        Version
    )
    val institutions = vertex(
      "Institution",
      t.institutions.select(
        col("nodeId").as("_id"),
        col("name"),
        col("country"),
        joinList(col("sourceDatasets")).as("sourceDatasets"),
        gv,
        rid
      ),
      List(
        Prop("name", "String"),
        Prop("country", "String"),
        Prop("sourceDatasets", "String")
      ) ++ Version
    )
    // the topic's text is `name` here, as for venues and institutions, so no property is called
    // `label` (the Gremlin element label)
    val topics = vertex(
      "Topic",
      t.topics.select(
        col("nodeId").as("_id"),
        col("label").as("name"),
        joinList(col("sourceDatasets")).as("sourceDatasets"),
        gv,
        rid
      ),
      List(Prop("name", "String"), Prop("sourceDatasets", "String")) ++ Version
    )
    import spark.implicits._
    val snapshot = vertex(
      "DatasetSnapshot",
      Seq(
        (
          info.runId,
          info.datasetSnapshot,
          info.j09RunId,
          info.j09ExportManifestSha256,
          info.erRunId,
          info.erPolicyVersion,
          info.adjudicationCacheSha256,
          info.adjudicationCachePath,
          info.graphVersion,
          info.metricVersion,
          ExportParams.ExportVersion
        )
      ).toDF(
        "_id",
        "datasetSnapshot",
        "j09RunId",
        "j09ExportManifestSha256",
        "erRunId",
        "erPolicyVersion",
        "adjudicationCacheSha256",
        "adjudicationCachePath",
        "graphVersion",
        "metricVersion",
        "exportVersion"
      ).withColumn("runId", col("_id")),
      List(
        "datasetSnapshot",
        "j09RunId",
        "j09ExportManifestSha256",
        "erRunId",
        "erPolicyVersion",
        "adjudicationCacheSha256",
        "adjudicationCachePath",
        "graphVersion",
        "metricVersion",
        "exportVersion",
        "runId"
      ).map(Prop(_, "String"))
    )
    val mentionTables = mentions.right.toOption.map { m =>
      val mv = vertex(
        "AuthorMention",
        m.select(
          col("mentionId").as("_id"),
          col("matchPath"),
          col("clusterSize"),
          gv,
          rid,
          NameKeys.nameKeyUdf(col("mentionName")).as("nameKey"),
          NameKeys.baseNameKeyUdf(col("mentionName")).as("baseNameKey")
        ),
        List(Prop("matchPath", "String"), Prop("clusterSize", "Int")) ++ Version ++ NameKeyProps
      )
      val me = edge(
        "RESOLVES_TO",
        m.select(
          edgeId(EdgeType.ResolvesTo, version)(col("mentionId"), col("researcherId")).as("_id"),
          col("mentionId").as("_from"),
          col("researcherId").as("_to"),
          col("matchPath"),
          gv,
          rid
        ),
        List(Prop("matchPath", "String")) ++ Version
      )
      (mv, me)
    }

    // ---- edges
    val authored = edge(
      "AUTHORED",
      t.authored.select(
        edgeId(EdgeType.AuthoredBy, version)(col("researcherNodeId"), col("workNodeId"))
          .as("_id"),
        col("researcherNodeId").as("_from"),
        col("workNodeId").as("_to"),
        col("position"),
        col("year"),
        col("mentionCount"),
        col("resolved"),
        gv,
        rid
      ),
      List(
        Prop("position", "Int"),
        Prop("year", "Int"),
        Prop("mentionCount", "Long"),
        Prop("resolved", "Bool")
      ) ++ Version
    )
    val worksWithVenue = t.works.filter(col("venueId").isNotNull)
    val publishedInDf = worksWithVenue
      .join(t.venues.select(col("nodeId").as("venueId")), Seq("venueId"))
    report.count(
      "export.publishedIn.worksWithVenueIdNotInVenueTable",
      worksWithVenue.count() - publishedInDf.count()
    )
    val publishedIn = edge(
      "PUBLISHED_IN",
      publishedInDf.select(
        edgeId(EdgeType.PublishedIn, version)(col("nodeId"), col("venueId")).as("_id"),
        col("nodeId").as("_from"),
        col("venueId").as("_to"),
        gv,
        rid
      ),
      Version
    )
    val affiliated = edge(
      "AFFILIATED_WITH",
      t.affiliations.select(
        edgeId(EdgeType.AffiliatedWith, version)(col("nodeId"), col("institutionId")).as("_id"),
        col("nodeId").as("_from"),
        col("institutionId").as("_to"),
        col("affiliationRecordCount"),
        gv,
        rid
      ),
      List(Prop("affiliationRecordCount", "Long")) ++ Version
    )
    val hasTopic = edge(
      "HAS_TOPIC",
      t.workTopic.select(
        edgeId(EdgeType.HasTopic, version)(col("workNodeId"), col("topicId")).as("_id"),
        col("workNodeId").as("_from"),
        col("topicId").as("_to"),
        col("score"),
        col("sourceLinkCount"),
        gv,
        rid
      ),
      List(Prop("score", "Double"), Prop("sourceLinkCount", "Long")) ++ Version
    )
    val derivedFrom = edge(
      "DERIVED_FROM",
      t.works.select(
        edgeId(EdgeType.DerivedFrom, version)(col("nodeId"), lit(info.runId)).as("_id"),
        col("nodeId").as("_from"),
        lit(info.runId).as("_to"),
        gv,
        rid
      ),
      Version
    )

    // ---- coauthor edges (the L6 fix) and their evidence
    val k = params.supportingWorkIdsInline
    val shards = params.evidenceShards
    val shardUdf = udf((id: String) => ExportIo.shardOf(id, shards))
    val naming = evidenceNaming(evidenceDir, shards)
    val co = t.coEdges
      .withColumn("allIds", sort_array(col("supportingWorkIds")))
      .withColumn("shard", shardUdf(col("edgeId")))
    val coauthor = edge(
      "COAUTHORED_WITH",
      co.select(
        col("edgeId").as("_id"),
        col("nodeA").as("_from"),
        col("nodeB").as("_to"),
        col("window"),
        col("windowStart"),
        col("windowEnd"),
        col("jointPublicationCount"),
        col("firstCollaborationYear"),
        col("lastCollaborationYear"),
        concat_ws(";", slice(col("allIds"), 1, k)).as("supportingWorkIds"),
        size(col("allIds")).as("supportingWorkCount"),
        concat(
          udf((s: Int) => naming.relPath(s)).apply(col("shard")),
          lit("#"),
          col("edgeId")
        ).as("evidencePointer"),
        col("bothResolved"),
        gv,
        rid
      ),
      List(
        Prop("window", "String"),
        Prop("windowStart", "Int"),
        Prop("windowEnd", "Int"),
        Prop("jointPublicationCount", "Long"),
        Prop("firstCollaborationYear", "Int"),
        Prop("lastCollaborationYear", "Int"),
        Prop("supportingWorkIds", "String"),
        Prop("supportingWorkCount", "Int"),
        Prop("evidencePointer", "String"),
        Prop("bothResolved", "Bool")
      ) ++ Version
    )
    val evidence = co.select(col("shard"), col("edgeId"), evidenceJson.as("json"))

    // ---- which labels have data
    val checks: List[(ExportTable, Option[NotExported])] = List(
      (researchers, None),
      (works, None),
      (venues, missing("Venue", Vertex, "nodes/type=venue", t.venues)),
      (institutions, missing("Institution", Vertex, "nodes/type=institution", t.institutions)),
      (topics, missing("Topic", Vertex, "nodes/type=topic", t.topics)),
      (snapshot, None),
      (authored, None),
      (coauthor, None),
      (publishedIn, missing("PUBLISHED_IN", Edge, "nodes/type=venue", publishedInDf)),
      (
        affiliated,
        missing("AFFILIATED_WITH", Edge, "edges/type=affiliated-with", t.affiliations)
      ),
      (hasTopic, missing("HAS_TOPIC", Edge, "edges/type=has-topic", t.workTopic)),
      (derivedFrom, None)
    )
    val mentionNot: List[NotExported] = mentions.left.toOption.toList.flatMap(r =>
      List(
        NotExported("AuthorMention", Vertex, r, info.erDir + "/assignments"),
        NotExported("RESOLVES_TO", Edge, r, info.erDir + "/assignments")
      )
    )
    val kept = checks.filter(_._2.isEmpty).map(_._1) ++
      mentionTables.toList.flatMap { case (v, e) => List(v, e) }
    val ordered = kept.sortBy(x =>
      (if (x.isVertex) 0 else 1, x.label)
    ) // vertices first, then edges, each by label
    BuiltTables(ordered, Some(evidence), checks.flatMap(_._2) ++ mentionNot)
  }

  /** An empty table with the given DDL schema (an optional Phase 6 table that the run lacks). */
  def emptyTable(spark: SparkSession, ddl: String): DataFrame =
    spark.createDataFrame(spark.sparkContext.emptyRDD[Row], StructType.fromDDL(ddl))

  /** Schemas of the optional tables, so the exports can be built when a run lacks one. */
  val OptionalDdl: Map[String, String] = Map(
    "nodes/type=venue" ->
      "nodeId string, nodeType string, name string, venueType string, sourceDatasets array<string>, graphVersion string, runId string",
    "nodes/type=topic" ->
      "nodeId string, nodeType string, label string, sourceDatasets array<string>, graphVersion string, runId string",
    "nodes/type=institution" ->
      "nodeId string, nodeType string, name string, country string, sourceDatasets array<string>, graphVersion string, runId string",
    "edges/type=has-topic" ->
      "workNodeId string, topicId string, score double, sourceLinkCount bigint, graphVersion string, runId string",
    "edges/type=affiliated-with" ->
      "nodeId string, institutionId string, affiliationRecordCount bigint, graphVersion string, runId string"
  )

  /** Label of a vertex file, for the endpoint check. */
  def nodeLabels: List[String] = NodeType.values.map(_.graphLabel)
}
