package org.scholarchain.spark

import org.apache.spark.sql.expressions.UserDefinedFunction
import org.apache.spark.sql.functions._
import org.apache.spark.sql.{Column, DataFrame, SaveMode}
import org.scholarchain.core.{EdgeType, NodeType, StableIds}

/** Job 11, part 1: the Neptune bulk-load CSV in Gremlin format (S8).
  *
  * Neptune's bulk loader reads CSV from S3, so the researcher and work nodes and the authored and
  * coauthored edges are also written as CSV with typed headers:
  *
  *   - vertices: `~id`, `~label`, then `name:Type` columns. Labels are the core `NodeType` wire
  *     values (`RESEARCHER`, `WORK`).
  *   - edges: `~id`, `~from`, `~to`, `~label`, then `name:Type` columns. Labels are the core
  *     `EdgeType` wire values: `AUTHORED_BY` (from the work to the researcher) and `COAUTHOR` (from
  *     `nodeA` to `nodeB`, the canonical order; the relation is undirected and queries must
  *     traverse it without direction). A `COAUTHOR` edge exists per window and has the window and
  *     its years as properties, so one window's edges can be selected.
  *
  * Rules of the format that the writer follows: every file has a header row (Spark writes one in
  * each part file); string values are cleaned of line breaks; multi-valued properties (`String[]`)
  * are joined with `;` after any `;` inside a value is replaced by `,`; quotes are doubled (RFC
  * 4180, `escape = "`). Vertices must be loaded before the edges that name them: the loader (Phase
  * 7) loads the vertex folder first. Spark writes a folder per table, so the loader points at
  * `neptune/vertices/` and then `neptune/edges/`.
  */
object NeptuneExport {

  val Researchers = "neptune/vertices/researcher"
  val Works = "neptune/vertices/work"
  val AuthoredBy = "neptune/edges/authored-by"
  val Coauthor = "neptune/edges/coauthor"

  private def clean(c: Column): Column = regexp_replace(c, "[\\r\\n]+", " ")

  private def multi(c: Column): Column =
    concat_ws(";", transform(c, x => regexp_replace(clean(x), ";", ",")))

  private def authoredEdgeId(version: String): UserDefinedFunction =
    udf((work: String, researcher: String) =>
      StableIds.graphEdgeId(EdgeType.AuthoredBy, true, work, researcher, version, None, Nil)
    )

  def researchers(canon: CanonicalTables, ctx: RunContext): DataFrame =
    canon.researchers.select(
      col("nodeId").as("~id"),
      lit(NodeType.ResearcherNode.wire).as("~label"),
      clean(col("displayName")).as("displayName:String"),
      col("resolved").as("resolved:Bool"),
      col("mentionCount").cast("int").as("mentionCount:Int"),
      multi(col("externalIds")).as("externalIds:String[]"),
      lit(ctx.graphVersion).as("graphVersion:String"),
      lit(ctx.runId).as("runId:String")
    )

  def works(canon: CanonicalTables, ctx: RunContext): DataFrame =
    canon.works.select(
      col("nodeId").as("~id"),
      lit(NodeType.WorkNode.wire).as("~label"),
      clean(col("title")).as("title:String"),
      col("year").cast("int").as("year:Int"),
      col("venueId").as("venueId:String"),
      col("workType").as("workType:String"),
      col("teamSize").cast("int").as("teamSize:Int"),
      multi(col("sourceWorkIds")).as("sourceWorkIds:String[]"),
      lit(ctx.graphVersion).as("graphVersion:String"),
      lit(ctx.runId).as("runId:String")
    )

  def authoredBy(canon: CanonicalTables, ctx: RunContext): DataFrame =
    canon.authored.select(
      authoredEdgeId(ctx.graphVersion)(col("workNodeId"), col("researcherNodeId")).as("~id"),
      col("workNodeId").as("~from"),
      col("researcherNodeId").as("~to"),
      lit(EdgeType.AuthoredBy.wire).as("~label"),
      col("position").cast("int").as("position:Int"),
      lit(ctx.graphVersion).as("graphVersion:String"),
      lit(ctx.runId).as("runId:String")
    )

  def coauthor(graph: CoauthorGraph, ctx: RunContext): DataFrame =
    graph.edges.select(
      col("edgeId").as("~id"),
      col("nodeA").as("~from"),
      col("nodeB").as("~to"),
      lit(EdgeType.Coauthor.wire).as("~label"),
      col("window").as("window:String"),
      col("windowStart").cast("int").as("windowStart:Int"),
      col("windowEnd").cast("int").as("windowEnd:Int"),
      col("jointPublicationCount").cast("int").as("jointPublicationCount:Int"),
      col("firstCollaborationYear").cast("int").as("firstCollaborationYear:Int"),
      col("lastCollaborationYear").cast("int").as("lastCollaborationYear:Int"),
      multi(col("supportingWorkIds")).as("supportingWorkIds:String[]"),
      col("bothResolved").as("bothResolved:Bool"),
      lit(ctx.graphVersion).as("graphVersion:String"),
      lit(ctx.runId).as("runId:String")
    )

  /** Writes one CSV folder (Gremlin format). */
  def writeCsv(df: DataFrame, path: String): Unit =
    df.write
      .mode(SaveMode.ErrorIfExists)
      .option("header", "true")
      .option("escape", "\"")
      .csv(path)
}

/** Job 11, part 2: `load-manifest.json`. For each target store, the tables it loads: path, format,
  * row count, schema version and the columns that identify a row. The loaders are Phase 7; this
  * only says what each one will find. A table can be listed under more than one store (plain S3
  * holds all of them).
  */
object LoadManifest {

  /** (table name, key columns, purpose). */
  final case class Spec(table: String, keyColumns: List[String], purpose: String)

  val Neptune: List[Spec] = List(
    Spec(NeptuneExport.Researchers, List("~id"), "vertex file, load first"),
    Spec(NeptuneExport.Works, List("~id"), "vertex file, load first"),
    Spec(NeptuneExport.AuthoredBy, List("~id"), "edge file, load after the vertices"),
    Spec(NeptuneExport.Coauthor, List("~id"), "edge file, load after the vertices")
  )

  val DynamoDb: List[Spec] = List(
    Spec(
      "metrics/type=collaboration",
      List("nodeId", "window"),
      "P, C, T, A, M, W per node and window"
    ),
    Spec("metrics/type=bridge", List("nodeId", "window"), "bridge measures per node and window"),
    Spec("metrics/type=kcore", List("nodeId", "window"), "coreness per node and window"),
    Spec(
      "metrics/type=temporal-comparison",
      List("nodeId", "baselineWindow", "targetWindow"),
      "baseline against target per node"
    ),
    Spec("components/type=membership", List("nodeId", "window", "scope"), "component of a node"),
    Spec(
      "communities/type=membership",
      List("nodeId", "window", "scope"),
      "community of a node, for scope all and scope resolved"
    ),
    Spec(
      "communities/type=community",
      List("communityId", "window", "scope"),
      "community size and edges, for scope all and scope resolved"
    ),
    Spec("path-evidence/type=pair", List("pairId"), "benchmark path per pair")
  )

  val S3Vectors: List[Spec] = List(
    Spec(
      "semantic-summaries",
      List("summaryId"),
      "text (column `text`) to embed; `contentHash`, `sourceIds` and the window go in vector metadata"
    )
  )

  private def obj(kvs: (String, ujson.Value)*): ujson.Obj = ujson.Obj.from(kvs)

  private def entry(o: OutputTable, spec: Option[Spec]): ujson.Value =
    obj(
      "table" -> ujson.Str(o.name),
      "path" -> ujson.Str(o.path),
      "format" -> ujson.Str(o.format),
      "rows" -> ujson.Num(o.rows.toDouble),
      "schemaVersion" -> ujson.Num(SparkVersions.Schema.toDouble),
      "partitionedBy" -> ujson.Arr.from(o.partitionedBy.map(ujson.Str(_))),
      "keyColumns" -> ujson.Arr.from(spec.toList.flatMap(_.keyColumns).map(ujson.Str(_))),
      "purpose" -> ujson.Str(spec.map(_.purpose).getOrElse("stored as written"))
    )

  private def store(outputs: Seq[OutputTable], specs: List[Spec], extra: (String, ujson.Value)*) = {
    val byName = outputs.map(o => o.name -> o).toMap
    val found = specs.flatMap(s => byName.get(s.table).map(o => entry(o, Some(s))))
    obj((extra ++ Seq("tables" -> ujson.Arr.from(found))): _*)
  }

  /** The manifest. `store tables` list only tables that were written, so a missing table shows up
    * as a table absent from its store (and `missingTables`).
    */
  def build(ctx: RunContext, outputs: Seq[OutputTable], runRoot: String): ujson.Value = {
    val names = outputs.map(_.name).toSet
    val missing = (Neptune ++ DynamoDb ++ S3Vectors).map(_.table).filterNot(names.contains)
    obj(
      "schemaVersion" -> ujson.Num(SparkVersions.Schema.toDouble),
      "runId" -> ujson.Str(ctx.runId),
      "graphVersion" -> ujson.Str(ctx.graphVersion),
      "metricVersion" -> ujson.Str(ctx.metricVersion),
      "runRoot" -> ujson.Str(runRoot),
      "note" -> ujson.Str(
        "Lists what each store will load. The loaders are Phase 7; nothing was loaded by this run."
      ),
      "stores" -> obj(
        "neptune" -> store(outputs, Neptune, "format" -> ujson.Str("gremlin-csv")),
        "dynamodb" -> store(outputs, DynamoDb, "format" -> ujson.Str("parquet")),
        "s3Vectors" -> store(outputs, S3Vectors, "format" -> ujson.Str("parquet")),
        "s3" -> obj(
          "format" -> ujson.Str("parquet and csv"),
          "tables" -> ujson.Arr.from(outputs.map(o => entry(o, None)))
        )
      ),
      "missingTables" -> ujson.Arr.from(missing.map(ujson.Str(_)))
    )
  }
}
