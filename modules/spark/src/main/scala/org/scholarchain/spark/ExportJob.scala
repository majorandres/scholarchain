package org.scholarchain.spark

import org.apache.hadoop.fs.{FileUtil, Path}
import org.apache.spark.sql.functions._
import org.apache.spark.sql.{DataFrame, SparkSession}
import org.apache.spark.storage.StorageLevel
import org.scholarchain.core.{ConfigLoader, Hashing, HadoopConfig, SparkConfig, SummarySplit}

import java.nio.charset.StandardCharsets

/** Parameters of the exports job. They change only the exports, never a metric, so they are not
  * part of the Phase 6 run ID and `SparkVersions.Metric` stays as it is.
  *
  * `supportingWorkIdsInline` and `evidenceShards` and the summary split are the configured values
  * (`scholarchain.spark.exports.*`, `summarySplit`). `csvRowsPerFile` is a layout parameter of the
  * CSV files (rows per file, so the Neptune loader gets files it can read in parallel); it is a
  * command line flag, recorded in the manifest.
  */
final case class ExportParams(
    supportingWorkIdsInline: Int,
    evidenceShards: Int,
    summarySplit: SummarySplit,
    maxSemanticSummaries: Int,
    csvRowsPerFile: Int
)

object ExportParams {

  /** Label of the layout of the exports (file names, columns, selection rules). */
  val ExportVersion: String = "spark-exports-v1"

  /** Manifest schema version of the exports (`load-manifest.json`). The Phase 6 manifest is 1. */
  val ManifestSchemaVersion: Int = 2

  /** The default of `--rows-per-file`. */
  val DefaultCsvRowsPerFile: Int = 500000

  def fromConfig(cfg: SparkConfig, csvRowsPerFile: Int): ExportParams =
    ExportParams(
      cfg.supportingWorkIdsInline,
      cfg.evidenceShards,
      cfg.summarySplit,
      cfg.maxSemanticSummaries,
      csvRowsPerFile
    )

  /** The violations of the bounds, empty when the parameters are valid. */
  def violations(p: ExportParams): List[String] =
    List(
      if (p.supportingWorkIdsInline < 1) Some("supportingWorkIdsInline must be >= 1") else None,
      if (p.evidenceShards < 1) Some("evidenceShards must be >= 1") else None,
      if (p.csvRowsPerFile < 1) Some("rows per file must be >= 1") else None,
      if (p.summarySplit.total > p.maxSemanticSummaries)
        Some("the summary split exceeds maxSemanticSummaries")
      else None
    ).flatten
}

/** What the exports job knows about the Phase 6 run it exports, all read from that run's
  * `run-manifest.json`. The run ID is the Phase 6 run ID, read and never recomputed.
  */
final case class RunInfo(
    root: String,
    runId: String,
    graphVersion: String,
    metricVersion: String,
    commitSha: Option[String],
    datasetSnapshot: String,
    j09RunId: String,
    j09ExportManifestSha256: String,
    j09Dir: Option[String],
    erDir: String,
    erRunId: String,
    erPolicyVersion: String,
    adjudicationCacheSha256: String,
    adjudicationCachePath: String,
    windows: List[WindowSpec],
    summaryListSize: Int,
    outputRows: Map[String, Long]
)

object RunInfo {

  def read(spark: SparkSession, root: String): RunInfo = {
    val m = ujson.read(Inputs.readSmallText(spark, root + "/run-manifest.json"))
    val i = m("inputs")
    val cfg = m("configuration")
    val windows = cfg("windows").arr.toList.map { w =>
      WindowSpec(w("label").str, w("startYear").num.toInt, w("endYear").num.toInt)
    }
    val info = RunInfo(
      root = root,
      runId = m("runId").str,
      graphVersion = m("graphVersion").str,
      metricVersion = m("metricVersion").str,
      commitSha = m("commitSha") match {
        case ujson.Str(s) => Some(s)
        case _            => None
      },
      datasetSnapshot = i("datasetSnapshot").str,
      j09RunId = i("j09RunId").str,
      j09ExportManifestSha256 = i("j09ExportManifestSha256").str,
      j09Dir = i.obj.get("j09Dir").flatMap(_.strOpt),
      erDir = i("erDir").str,
      erRunId = i("erRunId").str,
      erPolicyVersion = i("erPolicyVersion").str,
      adjudicationCacheSha256 = i("adjudicationCacheSha256").str,
      adjudicationCachePath = i("adjudicationCachePath").str,
      windows = windows.sortBy(_.label)(org.scholarchain.core.ByteOrder.ordering),
      summaryListSize = cfg("summaryListSize").num.toInt,
      outputRows = m("outputs").arr.toList.map(o => o("name").str -> o("rows").num.toLong).toMap
    )
    require(
      info.windows.forall(_.label.matches(ExportTables.WindowLabelRe)),
      "a window label is not usable in a property name: " + info.windows.map(_.label)
    )
    info
  }

  /** The window with the widest year range, the smallest label among equals (as job 5 and 10). */
  def widest(info: RunInfo): WindowSpec =
    info.windows.reduceLeft((a, b) =>
      if (b.endYear - b.startYear > a.endYear - a.startYear) b else a
    )
}

/** The result of one export: the manifest, the report and the files written. */
final case class ExportResult(
    manifest: ujson.Value,
    report: RunReport,
    files: List[(String, String, String, ExportedFile)]
)

/** The exports-only job (Phase 7, L6 and L9). It reads an existing Phase 6 run's Parquet and
  * writes, under `<run root>/export/`, without recomputing any graph or metric:
  *
  *   - `neptune/vertices/<Label>-<nnnnn>.csv` and `neptune/edges/<LABEL>-<nnnnn>.csv`: Gremlin CSV,
  *     see [[ExportTables]];
  *   - `evidence/coauthor/shard=<nnnn>.jsonl`: the full supporting-work list of every coauthor
  *     edge, one line per edge, sharded by a hash of the edge ID and sorted by edge ID in a shard;
  *   - `semantic-units/<documentType>.jsonl`: the semantic units, see [[SemanticUnits]];
  *   - `export-report.json`: counters, invariants, timings (the one file that differs from run to
  *     run).
  *
  * It then copies the Phase 6 `load-manifest.json` byte for byte to `load-manifest.phase6.json`,
  * and writes a new `load-manifest.json` (schema version 2) that lists, per store and file, the
  * path relative to the run root, the format (CSV or JSONL), the row count and the SHA-256. No
  * Phase 6 table is changed, and the run ID is the Phase 6 run ID. The job refuses to run when
  * `export/` or the backup already exists.
  *
  * Nothing large reaches the driver: files are written by the executors, and the driver collects
  * one record per file and a few counts.
  */
object ExportJob {

  val ExportDir = "export"
  val BackupName = "load-manifest.phase6.json"
  val ManifestName = "load-manifest.json"

  private def fsOf(spark: SparkSession, p: Path) =
    p.getFileSystem(spark.sparkContext.hadoopConfiguration)

  private def sha256Of(spark: SparkSession, uri: String): String = {
    val p = new Path(uri)
    val in = fsOf(spark, p).open(p)
    try {
      val md = java.security.MessageDigest.getInstance("SHA-256")
      val buf = new Array[Byte](1 << 16)
      var n = in.read(buf)
      while (n >= 0) { md.update(buf, 0, n); n = in.read(buf) }
      md.digest().map(b => "%02x".format(b & 0xff)).mkString
    } finally in.close()
  }

  /** Reads one Parquet table of the run, or None when the run manifest has no such output. A
    * partition column (`window`, `scope`) is cast to string, because Spark infers a number from a
    * label such as `2023`.
    */
  private def readTable(spark: SparkSession, info: RunInfo, name: String): Option[DataFrame] =
    if (!info.outputRows.contains(name)) None
    else {
      val raw = spark.read.parquet(info.root + "/" + name)
      val withWindow =
        if (raw.columns.contains("window")) raw.withColumn("window", col("window").cast("string"))
        else raw
      Some(
        if (withWindow.columns.contains("scope"))
          withWindow.withColumn("scope", col("scope").cast("string"))
        else withWindow
      )
    }

  /** The resolved author mentions of the ER assignments that the run read (`inputs.erDir`), as
    * (mentionId, researcherId, matchPath, clusterSize). Phase 6 wrote no mention table, so this is
    * the one place the exports read an input of Phase 6 instead of its output. It applies the rule
    * of job 1 (an accepting match path resolves a mention, so its researcher is the canonical ID).
    * A mention that is not resolved is its own researcher vertex (same ID), so it is not a vertex
    * of its own: it is counted. Returns the reason instead when the assignments cannot be used.
    */
  private def readMentions(
      spark: SparkSession,
      info: RunInfo,
      erDir: String,
      report: RunReport
  ): Either[String, DataFrame] = {
    val summaryPath = new Path(erDir + "/summary.json")
    val assignmentsPath = new Path(erDir + "/assignments")
    val fs = fsOf(spark, summaryPath)
    if (!fs.exists(summaryPath) || !fs.exists(assignmentsPath))
      Left("the ER output of the run is not at " + erDir + " (no summary.json or assignments/)")
    else {
      val erRun = ujson.read(Inputs.readSmallText(spark, erDir + "/summary.json"))("runId").str
      if (erRun != info.erRunId)
        Left(
          "the ER output at " + erDir + " has run ID " + erRun + ", the run read " + info.erRunId
        )
      else {
        val a = Inputs
          .read(spark, erDir + "/assignments", Schemas.assignments)
          .filter(col("entityId").startsWith(CanonicalBuilder.MentionPrefix))
          .groupBy("entityId")
          .agg(min(struct(col("canonicalId"), col("matchPath"), col("clusterSize"))).as("a"))
          .select(
            col("entityId").as("mentionId"),
            col("a.canonicalId").as("researcherId"),
            col("a.matchPath").as("matchPath"),
            col("a.clusterSize").as("clusterSize")
          )
          .persist(StorageLevel.MEMORY_AND_DISK)
        val total = a.count()
        val resolved = a
          .filter(
            coalesce(col("matchPath").isin(CanonicalBuilder.AcceptingPaths: _*), lit(false)) &&
              col("researcherId") =!= col("mentionId")
          )
          .persist(StorageLevel.MEMORY_AND_DISK)
        val n = resolved.count()
        val named = withNames(spark, info, resolved, report).persist(StorageLevel.MEMORY_AND_DISK)
        report.count(
          "export.mentions.withoutNameKey",
          named.filter(col("mentionName").isNull).count()
        )
        report.count("export.mentions.inAssignments", total)
        report.count("export.mentions.exported", n)
        report.count("export.mentions.notExportedBecauseTheyAreTheirOwnResearcherVertex", total - n)
        Right(named)
      }
    }
  }

  /** Adds `mentionName` to the resolved mentions: the Phase 4 `normalizedName` of the mention in
    * the J09 `author-mentions` dataset, or its `rawName` when that is blank, or null when the
    * mention has neither or is not in the dataset. When the run's J09 directory or its dataset is
    * not readable, every `mentionName` is null and the invariant
    * `export.mentions.nameSourceMissing` is 1. The mention is never dropped.
    */
  private def withNames(
      spark: SparkSession,
      info: RunInfo,
      resolved: DataFrame,
      report: RunReport
  ): DataFrame = {
    val dsPath =
      info.j09Dir.map(_.reverse.dropWhile(_ == '/').reverse + "/" + Inputs.J09.AuthorMentions)
    val present = dsPath.exists(p => fsOf(spark, new Path(p)).exists(new Path(p)))
    report.invariant("export.mentions.nameSourceMissing", if (present) 0L else 1L)
    if (!present) resolved.withColumn("mentionName", lit(null).cast("string"))
    else {
      def blankToNull(c: org.apache.spark.sql.Column) = when(length(trim(c)) > 0, c)
      val names = Inputs
        .read(spark, dsPath.get, Schemas.authorMentions)
        .groupBy("mentionId")
        .agg(
          min(blankToNull(col("normalizedName"))).as("nn"),
          min(blankToNull(col("rawName"))).as("rn")
        )
        .select(col("mentionId"), coalesce(col("nn"), col("rn")).as("mentionName"))
      resolved.join(names, Seq("mentionId"), "left")
    }
  }

  private def stringArr(xs: Seq[String]): ujson.Value = ujson.Arr.from(xs.map(ujson.Str(_)))

  private def fileJson(
      kind: String,
      label: String,
      format: String,
      f: ExportedFile
  ): ujson.Value =
    ujson.Obj(
      "path" -> ujson.Str(f.path),
      "format" -> ujson.Str(format),
      "kind" -> ujson.Str(kind),
      "label" -> ujson.Str(label),
      "rows" -> ujson.Num(f.rows.toDouble),
      "bytes" -> ujson.Num(f.bytes.toDouble),
      "sha256" -> ujson.Str(f.sha256)
    )

  /** The mandatory tables of the run; the exports cannot be made without them. */
  private val Mandatory: List[String] = List(
    "nodes/type=researcher",
    "nodes/type=work",
    "edges/type=authored",
    "edges/type=coauthored-with",
    "metrics/type=collaboration",
    "metrics/type=bridge",
    "metrics/type=kcore",
    "components/type=membership",
    "communities/type=membership",
    "communities/type=community",
    "path-evidence/type=pair",
    "path-evidence/type=step",
    "metrics/type=temporal-comparison"
  )

  /** Runs the exports on the Phase 6 run at `root` (a path or URI of `run=<segment>`). */
  def run(
      spark: SparkSession,
      root0: String,
      params: ExportParams,
      erOverride: Option[String] = None
  ): ExportResult = {
    val root = root0.reverse.dropWhile(_ == '/').reverse
    val bad = ExportParams.violations(params)
    require(bad.isEmpty, "bad export parameters: " + bad.mkString("; "))
    val report = new RunReport
    val info = RunInfo.read(spark, root)
    val rootPath = new Path(root)
    val fs = fsOf(spark, rootPath)
    require(
      !fs.exists(new Path(root + "/" + ExportDir)),
      "the exports of this run already exist: " + root + "/" + ExportDir
    )
    require(
      !fs.exists(new Path(root + "/" + BackupName)),
      "the Phase 6 manifest backup already exists: " + root + "/" + BackupName
    )
    val phase6Manifest = ujson.read(Inputs.readSmallText(spark, root + "/" + ManifestName))
    require(
      phase6Manifest("schemaVersion").num.toInt == 1,
      "load-manifest.json is not a Phase 6 manifest (schemaVersion 1)"
    )
    require(
      phase6Manifest("runId").str == info.runId,
      "load-manifest.json names another run than run-manifest.json"
    )
    report.invariant(
      "export.runRootDoesNotMatchRunId",
      if (rootPath.getName == "run=" + HadoopConfig.runSegment(info.runId)) 0L else 1L
    )
    val w = RunInfo.widest(info)

    val absent: Map[String, String] =
      ExportTables.OptionalDdl.keys
        .filter(n => !info.outputRows.contains(n))
        .map(n => n -> "the run manifest has no output table")
        .toMap
    val missingMandatory = Mandatory.filterNot(info.outputRows.contains)
    require(missingMandatory.isEmpty, "the run lacks tables: " + missingMandatory.mkString(", "))

    def table(name: String): DataFrame =
      readTable(spark, info, name).getOrElse(
        ExportTables.emptyTable(spark, ExportTables.OptionalDdl(name))
      )
    val collab = table("metrics/type=collaboration")
    val bridge = table("metrics/type=bridge")
    val kcore = table("metrics/type=kcore")
    val comp = table("components/type=membership")
    val comm = table("communities/type=membership")
    val persisted = scala.collection.mutable.ListBuffer.empty[DataFrame]
    def keep(df: DataFrame): DataFrame = {
      persisted += df; df.persist(StorageLevel.MEMORY_AND_DISK)
    }
    val wide = keep(ExportTables.wideMetrics(collab, bridge, kcore, comp, comm, info.windows))
    val tables = RunTables(
      researchers = table("nodes/type=researcher"),
      works = table("nodes/type=work"),
      venues = table("nodes/type=venue"),
      topics = table("nodes/type=topic"),
      institutions = table("nodes/type=institution"),
      authored = table("edges/type=authored"),
      workTopic = table("edges/type=has-topic"),
      affiliations = table("edges/type=affiliated-with"),
      collab = collab,
      compMembership = comp,
      commMembership = comm,
      communities = table("communities/type=community"),
      coEdges = table("edges/type=coauthored-with"),
      pairs = table("path-evidence/type=pair"),
      steps = table("path-evidence/type=step"),
      comparison = table("metrics/type=temporal-comparison"),
      wide = wide
    )

    // the tables read have the row counts that the run manifest recorded
    val readCounts = List(
      "nodes/type=researcher" -> tables.researchers,
      "nodes/type=work" -> tables.works,
      "edges/type=authored" -> tables.authored,
      "edges/type=coauthored-with" -> tables.coEdges,
      "metrics/type=collaboration" -> collab,
      "path-evidence/type=pair" -> tables.pairs
    ) ++ List(
      "nodes/type=venue" -> tables.venues,
      "nodes/type=topic" -> tables.topics,
      "nodes/type=institution" -> tables.institutions,
      "edges/type=has-topic" -> tables.workTopic,
      "edges/type=affiliated-with" -> tables.affiliations
    ).filter(x => info.outputRows.contains(x._1))
    report.invariant(
      "export.inputTableRowsDifferFromRunManifest",
      readCounts.count { case (n, df) => df.count() != info.outputRows(n) }.toLong
    )

    val mentions = report.timed("export-mentions")(
      readMentions(spark, info, erOverride.getOrElse(info.erDir), report)
    )
    val built = report.timed("export-build")(
      ExportTables.build(
        spark,
        tables,
        info,
        params,
        ExportDir + "/evidence/coauthor",
        mentions,
        absent,
        report
      )
    )
    val csvTables = built.tables.map(t => t -> keep(t.df))

    // ---- counts per label
    val rowCounts = report.timed("export-count")(
      csvTables.map { case (t, df) => t.kind -> t.label -> df.count() }.toMap
    )
    rowCounts.toList.sortBy(_._1.toString).foreach { case ((kind, label), n) =>
      report.count(
        "export." + (if (kind == ExportTables.Vertex) "vertices" else "edges") +
          "[label=" + label + "]",
        n
      )
    }

    // ---- invariants on the tables (counted, never dropped)
    report.timed("export-invariants") {
      val vertices = csvTables.filter(_._1.isVertex)
      val edges = csvTables.filterNot(_._1.isVertex)
      val vertexIds = vertices.map { case (t, df) => t.label -> df.select(col("_id")) }.toMap
      val allVertexRows = vertices.map(x => rowCounts((x._1.kind, x._1.label))).sum
      val allVertexIds = vertices.map(_._2.select(col("_id"))).reduceLeft(_ unionByName _)
      report.invariant(
        "export.vertexIdsDuplicatedAcrossFiles",
        allVertexRows - allVertexIds.distinct().count()
      )
      val allEdgeRows = edges.map(x => rowCounts((x._1.kind, x._1.label))).sum
      val allEdgeIds = edges.map(_._2.select(col("_id"))).reduceLeft(_ unionByName _)
      report.invariant(
        "export.edgeIdsDuplicatedAcrossFiles",
        allEdgeRows - allEdgeIds.distinct().count()
      )
      edges.foreach { case (t, df) =>
        val et = org.scholarchain.core.EdgeType.fromGraphLabel(t.label).get
        def dangling(side: String, nodeLabel: String): Long =
          vertexIds.get(nodeLabel) match {
            case None      => rowCounts((t.kind, t.label))
            case Some(ids) =>
              df.select(col(side))
                .join(ids, col(side) === col("_id"), "left_anti")
                .count()
          }
        report.invariant(
          "export.edgeEndpointsMissing[label=" + t.label + "]",
          dangling("_from", et.sourceType.graphLabel) + dangling("_to", et.targetType.graphLabel)
        )
      }
      val co = csvTables.find(_._1.label == "COAUTHORED_WITH").get._2
      val k = params.supportingWorkIdsInline
      report.invariant(
        "export.coauthor.supportingWorkCountDiffersFromJointPublicationCount",
        co.filter(col("supportingWorkCount") =!= col("jointPublicationCount")).count()
      )
      report.invariant(
        "export.coauthor.inlineIdsNotFirstKOfSupportingWorks",
        co.filter(
          size(split(col("supportingWorkIds"), ";")) =!=
            least(col("supportingWorkCount"), lit(k))
        ).count()
      )
      report.invariant(
        "export.coauthor.edgesWithoutEvidencePointer",
        co.filter(col("evidencePointer").isNull || !col("evidencePointer").contains("#")).count()
      )
      report.invariant(
        "export.coauthor.workIdsContainingTheListSeparator",
        tables.coEdges
          .filter(exists(col("supportingWorkIds"), x => x.contains(";")))
          .count()
      )
      report.invariant(
        "export.coauthor.edgesDifferFromPhase6Table",
        math.abs(
          rowCounts(("edge", "COAUTHORED_WITH")) - info.outputRows("edges/type=coauthored-with")
        )
      )
    }

    // ---- write the CSV files: vertices, then edges
    val csvFiles = report.timed("export-csv") {
      csvTables.map { case (t, df) =>
        val dir = ExportDir + "/neptune/" + (if (t.isVertex) "vertices" else "edges")
        val files = ExportIo.writeCsv(
          spark,
          df,
          t.header,
          root,
          dir,
          t.label,
          params.csvRowsPerFile,
          rowCounts((t.kind, t.label))
        )
        (t, files)
      }
    }
    report.invariant(
      "export.csvRowsWrittenDifferFromTableRows",
      csvFiles.map { case (t, fs) =>
        math.abs(fs.map(_.rows).sum - rowCounts((t.kind, t.label)))
      }.sum
    )
    csvFiles.foreach { case (t, fs) =>
      report.count("export.files[label=" + t.label + "]", fs.size.toLong)
    }

    // ---- write the evidence shards
    val evidenceNaming =
      ExportTables.evidenceNaming(ExportDir + "/evidence/coauthor", params.evidenceShards)
    val evidenceFiles = report.timed("export-evidence") {
      val lines = built.evidence.get.rdd.map(r => (r.getInt(0), (r.getString(1), r.getString(2))))
      ExportIo.writeShardedLines(
        spark,
        lines,
        params.evidenceShards,
        root,
        evidenceNaming.relPath
      )
    }
    report.count("export.evidence.files", evidenceFiles.size.toLong)
    report.invariant(
      "export.evidence.linesDifferFromCoauthorEdges",
      math.abs(evidenceFiles.map(_.rows).sum - rowCounts(("edge", "COAUTHORED_WITH")))
    )

    // ---- semantic units
    val common = SemanticUnits.Common(
      runId = info.runId,
      graphVersion = info.graphVersion,
      metricVersion = info.metricVersion,
      window = w,
      listSize = info.summaryListSize,
      inlineWorkIds = params.supportingWorkIdsInline,
      researcherLimit = params.summarySplit.researcher,
      communityLimit = params.summarySplit.community,
      pathLimit = params.summarySplit.path,
      workLimit = params.summarySplit.work,
      topicInstitutionLimit = params.summarySplit.topicInstitution,
      windows = info.windows
    )
    val unitSets = report.timed("export-units-build")(SemanticUnits.build(tables, common))
    val unitFiles = report.timed("export-units") {
      unitSets.map { u =>
        val df = keep(u.lines)
        val lines = df.rdd.map(r => (0, (r.getString(0), r.getString(1))))
        val rel = ExportDir + "/semantic-units/" + u.documentType + ".jsonl"
        // one file per document type: at most `split` lines
        (u, ExportIo.writeShardedLines(spark, lines, 1, root, (_: Int) => rel))
      }
    }
    val unitRows = unitFiles.map { case (u, fs) => u.documentType -> fs.map(_.rows).sum }.toMap
    SemanticUnits.DocumentTypes.foreach(d =>
      report.count("export.units[type=" + d + "]", unitRows.getOrElse(d, 0L))
    )
    val unitTotal = unitRows.values.sum
    report.count("export.units.total", unitTotal)
    val limits = Map(
      SemanticUnits.ResearcherProfile -> params.summarySplit.researcher,
      SemanticUnits.CollaborationCommunity -> params.summarySplit.community,
      SemanticUnits.PaperAbstract -> params.summarySplit.work,
      SemanticUnits.CollaborationPath -> params.summarySplit.path,
      SemanticUnits.TopicInstitutionSummary -> params.summarySplit.topicInstitution
    )
    report.invariant(
      "export.units.overTypeBound",
      limits.map { case (d, m) => math.max(0L, unitRows.getOrElse(d, 0L) - m) }.sum
    )
    report.invariant(
      "export.units.overTotalBound",
      math.max(0L, unitTotal - params.maxSemanticSummaries)
    )
    report.timed("export-units-invariants") {
      val keys = unitSets
        .map(_.lines.select(col("key")))
        .reduceLeft(_ unionByName _)
      report.invariant(
        "export.units.duplicateVectorKeys",
        unitTotal - keys.distinct().count()
      )
      val vertexIdsOf = csvTables
        .filter(_._1.isVertex)
        .map { case (t, df) => t.label -> df.select(col("_id")) }
        .toMap
      def missingRefs(u: UnitSet, column: String, label: String): Long = {
        val refs = u.units.select(col(column).as("ref")).filter(col("ref").isNotNull)
        vertexIdsOf.get(label) match {
          case None      => refs.count()
          case Some(ids) => refs.join(ids, col("ref") === col("_id"), "left_anti").count()
        }
      }
      report.invariant(
        "export.units.referencedIdsWithoutVertex",
        unitSets.flatMap(u => u.vertexRefs.map { case (c, l) => missingRefs(u, c, l) }).sum
      )
      unitSets.foreach(u =>
        u.looseRefs.foreach { case (c, l) =>
          report.count(
            "export.units.idsWithoutVertex[type=" + u.documentType + ",column=" + c + "]",
            missingRefs(u, c, l)
          )
        }
      )
      report.invariant(
        "export.units.withoutFields",
        unitSets.map(u => u.units.filter(col("fields").isNull).count()).sum
      )
    }

    // ---- the manifest
    val fileRows: List[(String, String, String, ExportedFile)] =
      csvFiles.flatMap { case (t, fs) => fs.map(f => (t.kind, t.label, "CSV", f)) } ++
        evidenceFiles.map(f => ("evidence", "coauthor", "JSONL", f)) ++
        unitFiles.flatMap { case (u, fs) =>
          fs.map(f => ("semantic-unit", u.documentType, "JSONL", f))
        }
    val phase6Sha = sha256Of(spark, root + "/" + ManifestName)
    val manifest = manifestJson(
      info,
      params,
      w,
      csvFiles.map(x => (x._1, x._2)),
      evidenceFiles,
      unitFiles,
      built,
      report,
      phase6Sha
    )

    // ---- the report file and the manifests; the Phase 6 manifest is saved before it is replaced
    val reportJson = ujson.Obj(
      "runId" -> ujson.Str(info.runId),
      "exportVersion" -> ujson.Str(ExportParams.ExportVersion),
      "sparkVersion" -> ujson.Str(spark.version),
      "counters" -> countersJson(report),
      "invariantFailures" -> invariantsJson(report),
      "allInvariantsHold" -> ujson.Bool(report.allInvariantsHold),
      "timingsMillis" -> ujson.Obj.from(
        report.timingsMillis.toList.sortBy(_._1).map { case (k, v) => k -> ujson.Num(v.toDouble) }
      )
    )
    RunManifestWriter.write(spark, root + "/" + ExportDir + "/export-report.json", reportJson)
    val backupPath = new Path(root + "/" + BackupName)
    FileUtil.copy(
      fs,
      new Path(root + "/" + ManifestName),
      fs,
      backupPath,
      false,
      false,
      spark.sparkContext.hadoopConfiguration
    )
    require(
      sha256Of(spark, root + "/" + BackupName) == phase6Sha,
      "the Phase 6 manifest backup differs from the original"
    )
    val out = fs.create(new Path(root + "/" + ManifestName), true)
    try out.write(ujson.write(manifest, indent = 2).getBytes(StandardCharsets.UTF_8))
    finally out.close()
    persisted.foreach(_.unpersist())
    csvTables.foreach(_._2.unpersist())
    ExportResult(manifest, report, fileRows)
  }

  private def countersJson(report: RunReport): ujson.Value =
    ujson.Obj.from(report.counters.toList.sortBy(_._1).map { case (k, v) =>
      k -> ujson.Num(v.toDouble)
    })

  private def invariantsJson(report: RunReport): ujson.Value =
    ujson.Obj.from(
      report.invariantFailures.toList.sortBy(_._1).map { case (k, v) => k -> ujson.Num(v.toDouble) }
    )

  private def manifestJson(
      info: RunInfo,
      params: ExportParams,
      widest: WindowSpec,
      csv: List[(ExportTable, List[ExportedFile])],
      evidence: List[ExportedFile],
      units: List[(UnitSet, List[ExportedFile])],
      built: BuiltTables,
      report: RunReport,
      phase6Sha: String
  ): ujson.Value = {
    val neptuneFiles = csv.flatMap { case (t, fs) =>
      fs.map(f => fileJson(t.kind, t.label, "CSV", f))
    }
    val labels = csv.map { case (t, fs) =>
      t.label -> ujson.Obj(
        "kind" -> ujson.Str(t.kind),
        "rows" -> ujson.Num(fs.map(_.rows).sum.toDouble),
        "files" -> ujson.Num(fs.size.toDouble),
        "header" -> stringArr(t.header)
      )
    }
    ujson.Obj(
      "schemaVersion" -> ujson.Num(ExportParams.ManifestSchemaVersion.toDouble),
      "runId" -> ujson.Str(info.runId),
      "derivedFromRunId" -> ujson.Str(info.runId),
      "exportVersion" -> ujson.Str(ExportParams.ExportVersion),
      "graphVersion" -> ujson.Str(info.graphVersion),
      "metricVersion" -> ujson.Str(info.metricVersion),
      "datasetSnapshot" -> ujson.Str(info.datasetSnapshot),
      "note" -> ujson.Str(
        "Lists what each store loads. Paths are relative to the run root. Formats are CSV and " +
          "JSONL only. The Phase 6 manifest (schemaVersion 1) is saved as " + BackupName +
          ". Nothing was loaded by this job."
      ),
      "phase6Manifest" -> ujson.Obj(
        "path" -> ujson.Str(BackupName),
        "sha256" -> ujson.Str(phase6Sha),
        "schemaVersion" -> ujson.Num(1)
      ),
      "exportParameters" -> ujson.Obj(
        "supportingWorkIdsInline" -> ujson.Num(params.supportingWorkIdsInline.toDouble),
        "evidenceShards" -> ujson.Num(params.evidenceShards.toDouble),
        "csvRowsPerFile" -> ujson.Num(params.csvRowsPerFile.toDouble),
        "maxSemanticSummaries" -> ujson.Num(params.maxSemanticSummaries.toDouble),
        "summarySplit" -> ujson.Obj(
          "researcher" -> ujson.Num(params.summarySplit.researcher.toDouble),
          "community" -> ujson.Num(params.summarySplit.community.toDouble),
          "path" -> ujson.Num(params.summarySplit.path.toDouble),
          "work" -> ujson.Num(params.summarySplit.work.toDouble),
          "topicInstitution" -> ujson.Num(params.summarySplit.topicInstitution.toDouble)
        ),
        "summaryListSize" -> ujson.Num(info.summaryListSize.toDouble),
        "unitWindow" -> ujson.Str(widest.label),
        "evidencePointerFormat" -> ujson.Str("<path relative to the run root>#<edge ID>")
      ),
      "windows" -> ujson.Arr.from(
        info.windows.map(w =>
          ujson.Obj(
            "label" -> ujson.Str(w.label),
            "startYear" -> ujson.Num(w.startYear.toDouble),
            "endYear" -> ujson.Num(w.endYear.toDouble)
          )
        )
      ),
      "stores" -> ujson.Obj(
        "neptune" -> ujson.Obj(
          "format" -> ujson.Str("gremlin-csv"),
          "loadOrder" -> stringArr(List("vertices", "edges")),
          "files" -> ujson.Arr.from(neptuneFiles)
        ),
        "dynamodb" -> ujson.Obj(
          "files" -> ujson.Arr(),
          "note" -> ujson.Str(
            "Spark writes no file for DynamoDB. EntityLinkCache loads the Phase 5 assignments " +
              "(L1) and ArtifactRegistry lists the files of this manifest."
          )
        ),
        "s3" -> ujson.Obj(
          "files" -> ujson.Arr.from(evidence.map(f => fileJson("evidence", "coauthor", "JSONL", f)))
        ),
        "s3Vectors" -> ujson.Obj(
          "note" -> ujson.Str(
            "Semantic units, not rendered text. Phase 8 renders the text, stores it in S3 and " +
              "embeds it. Vector key: <documentType>:<entityId>:<window>."
          ),
          "files" -> ujson.Arr.from(
            units.flatMap { case (u, fs) =>
              fs.map(f => fileJson("semantic-unit", u.documentType, "JSONL", f))
            }
          )
        )
      ),
      "labels" -> ujson.Obj.from(labels),
      "notExported" -> ujson.Arr.from(
        built.notExported
          .sortBy(_.label)
          .map(n =>
            ujson.Obj(
              "label" -> ujson.Str(n.label),
              "kind" -> ujson.Str(n.kind),
              "reason" -> ujson.Str(n.reason),
              "evidence" -> ujson.Str(n.evidence)
            )
          ) ++ List(
          ujson.Obj(
            "label" -> ujson.Str("SUPPORTED_BY"),
            "kind" -> ujson.Str(ExportTables.Edge),
            "reason" -> ujson.Str("needs TextChunk nodes, which Phase 8 creates"),
            "evidence" -> ujson.Str("Phase 7 decision L6")
          )
        )
      ),
      "counters" -> countersJson(report),
      "invariantFailures" -> invariantsJson(report),
      "allInvariantsHold" -> ujson.Bool(report.allInvariantsHold),
      "exportReport" -> ujson.Str(ExportDir + "/export-report.json")
    )
  }
}

/** Command line entry point of the exports job: `spark-submit --class
  * org.scholarchain.spark.ExportsMain <jar> (--run URI | --out URI --j09 URI --er URI)
  * [--rows-per-file N] [--master M] [--shuffle-partitions N] [--event-log-dir D]`. `--run` is the
  * Phase 6 run root (`.../run=sc-run-v1-...`); with it `--er` is optional and overrides the ER
  * output recorded in the run manifest. Without `--run`, `RunDiscovery` (K27) picks the single run
  * under `--out` whose manifest records this `--j09` and `--er`; `--run` with `--out` or `--j09` is
  * refused. The configured values come from `ConfigLoader` (versioned files plus `SCHOLARCHAIN_*`
  * variables).
  */
object ExportsMain {

  /** The argument-to-target step of the stage: the run root to export and the ER override. */
  def target(
      a: Map[String, String],
      conf: org.apache.hadoop.conf.Configuration
  ): RunDiscovery.Resolved = RunDiscovery.resolve(a, conf)

  def main(args: Array[String]): Unit = {
    val a = Main.parse(args.toList)
    val full = ConfigLoader.loadFromProcessEnvironment()
    val params = ExportParams.fromConfig(
      full.spark,
      a.get("rows-per-file").map(_.toInt).getOrElse(ExportParams.DefaultCsvRowsPerFile)
    )
    val spark = SparkSupport.session(
      "scholarchain-spark-exports",
      a.get("master"),
      a.get("event-log-dir"),
      a.get("shuffle-partitions").map(_.toInt),
      full.spark.checkpointInterval
    )
    try {
      val t0 = System.nanoTime()
      val t = target(a, spark.sparkContext.hadoopConfiguration)
      if (t.discovered) println("exports: discovered run root " + t.root)
      val r = ExportJob.run(spark, t.root, params, t.er)
      println(
        "exports of run " + r
          .manifest("runId")
          .str + ": " + r.files.size + " files, all invariants hold: " +
          r.report.allInvariantsHold + ", " + (System.nanoTime() - t0) / 1000000L + " ms"
      )
    } finally spark.stop()
  }
}
