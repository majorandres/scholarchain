package org.scholarchain.spark

import org.apache.hadoop.fs.Path
import org.apache.spark.sql.functions.col
import org.apache.spark.sql.{DataFrame, SaveMode, SparkSession}
import org.scholarchain.core.{ConfigLoader, HadoopConfig, ScholarChainConfig, SparkConfig}

import java.nio.charset.StandardCharsets

/** One written table of the run: its logical name, its path, its row count, its format and the
  * columns it is partitioned by.
  */
final case class OutputTable(
    name: String,
    path: String,
    rows: Long,
    format: String = "parquet",
    partitionedBy: Seq[String] = Nil
)

/** Everything jobs 1 to 10 produce (jobs 5 to 10 were added in wave 2). Job 11 (exports) is
  * [[GraphOutputs.write]].
  */
final case class PipelineResult(
    ctx: RunContext,
    canon: CanonicalTables,
    graph: CoauthorGraph,
    metrics: DataFrame,
    components: ComponentResult,
    communities: CommunityResult,
    bridges: DataFrame,
    kcore: DataFrame,
    paths: PathResult,
    comparison: DataFrame,
    summaries: DataFrame,
    rejects: DataFrame,
    report: RunReport
)

object Pipeline {

  /** The jobs this build runs, recorded in the manifest. */
  val Jobs: List[String] = List(
    "job1-canonical",
    "job2-coauthor-graph",
    "job3-collaboration-metrics",
    "job4-components",
    "job6-communities",
    "job7-bridges",
    "job8-kcore",
    "job5-paths",
    "job9-temporal-comparison",
    "job10-semantic-summaries",
    "job11-exports"
  )

  /** Runs jobs 1 to 10 on `in`. Nothing is written: see [[GraphOutputs]] (job 11). */
  def run(spark: SparkSession, in: SparkInputs, ctx: RunContext): PipelineResult = {
    val report = new RunReport
    Iterative.ensureCheckpointDir(spark, ctx)
    // Each job's tables are sealed (reliably checkpointed) before the next job reads them. A sealed
    // table is a plain scan of files, so a later job's query plan does not carry the plans of every
    // earlier job. Without this the plans (and the tasks that ship them) grow with each job and
    // with each place a table is reused; with it, each job's plan is only as large as the job.
    val canon = report.timed("job1-canonical")(
      seal(CanonicalBuilder.build(in, ctx, report))
    )
    val graph = report.timed("job2-coauthor-graph")(
      seal(CoauthorGraphBuilder.build(spark, in, canon, ctx, report))
    )
    val metrics = report.timed("job3-collaboration-metrics")(
      Iterative.cp(CollaborationMetrics.build(spark, canon, graph, ctx, report))
    )
    val components = report.timed("job4-components")(
      seal(ComponentsJob.run(spark, metrics, graph.edges, ctx, report))
    )
    val communities = report.timed("job6-communities")(
      seal(CommunitiesJob.run(spark, metrics, graph.edges, ctx, report))
    )
    val bridges = report.timed("job7-bridges")(
      Iterative.cp(
        BridgesJob.build(spark, metrics, graph.edges, communities.membership, ctx, report)
      )
    )
    val kcore = report.timed("job8-kcore")(
      Iterative.cp(KCoreJob.build(spark, metrics, graph.edges, ctx, report))
    )
    val paths = report.timed("job5-paths")(
      seal(PathsJob.run(spark, metrics, graph.edges, components, ctx, report))
    )
    val comparison = report.timed("job9-temporal-comparison")(
      Iterative.cp(
        TemporalComparison.build(
          spark,
          metrics,
          components,
          communities,
          bridges,
          kcore,
          graph.edges,
          ctx,
          report
        )
      )
    )
    val summaries = report.timed("job10-semantic-summaries")(
      Iterative.cp(
        SemanticSummaries.build(
          spark,
          canon,
          metrics,
          components,
          communities,
          bridges,
          kcore,
          graph.edges,
          paths,
          ctx,
          report
        )
      )
    )
    val rejects = canon.rejects.unionByName(graph.rejects)
    report.count("rejects.total", rejects.count())
    PipelineResult(
      ctx,
      canon,
      graph,
      metrics,
      components,
      communities,
      bridges,
      kcore,
      paths,
      comparison,
      summaries,
      rejects,
      report
    )
  }

  private def seal(c: CanonicalTables): CanonicalTables = c.copy(
    mentionNodes = Iterative.cp(c.mentionNodes),
    workMap = Iterative.cp(c.workMap),
    researchers = Iterative.cp(c.researchers),
    works = Iterative.cp(c.works),
    workOversize = Iterative.cp(c.workOversize),
    authored = Iterative.cp(c.authored),
    venues = Iterative.cp(c.venues),
    topics = Iterative.cp(c.topics),
    institutions = Iterative.cp(c.institutions),
    workTopic = Iterative.cp(c.workTopic),
    affiliations = Iterative.cp(c.affiliations),
    rejects = Iterative.cp(c.rejects)
  )

  private def seal(g: CoauthorGraph): CoauthorGraph = g.copy(
    edges = Iterative.cp(g.edges),
    workPairs = Iterative.cp(g.workPairs),
    rejects = Iterative.cp(g.rejects)
  )

  private def seal(c: ComponentResult): ComponentResult = c.copy(
    membership = Iterative.cp(c.membership),
    components = Iterative.cp(c.components),
    summary = Iterative.cp(c.summary)
  )

  private def seal(c: CommunityResult): CommunityResult = c.copy(
    membership = Iterative.cp(c.membership),
    communities = Iterative.cp(c.communities),
    crossEdges = Iterative.cp(c.crossEdges),
    summary = Iterative.cp(c.summary)
  )

  private def seal(p: PathResult): PathResult = p.copy(
    pairs = Iterative.cp(p.pairs),
    steps = Iterative.cp(p.steps),
    diameter = Iterative.cp(p.diameter)
  )

  /** The whole stage: read the S1 inputs, derive the run ID, run, write the tables and the run
    * manifest under `<out>/run=<runSegment>/`.
    */
  def execute(
      spark: SparkSession,
      cfg: SparkConfig,
      j09Dir: String,
      erDir: String,
      out: String,
      params: JobParams,
      commitSha: Option[String]
  ): PipelineResult = {
    val identity = Inputs.identity(spark, j09Dir, erDir)
    val ctx = RunContext.create(identity, cfg, params)
    val in = Inputs.load(spark, j09Dir, erDir, params)
    val result = run(spark, in, ctx)
    GraphOutputs.write(spark, result, out, commitSha)
    result
  }
}

/** Writes the Parquet layout of S8 for the tables that exist so far, and the run manifest. Writes
  * are distributed (`DataFrameWriter`); the manifest is one small JSON file written by the driver.
  * The output mode is `errorifexists`: a run never overwrites an earlier one.
  */
object GraphOutputs {

  def runRoot(out: String, ctx: RunContext): String =
    out.reverse.dropWhile(_ == '/').reverse + "/run=" + HadoopConfig.runSegment(ctx.runId)

  private def table(
      df: DataFrame,
      root: String,
      name: String,
      partitionBy: Seq[String] = Nil
  ): OutputTable = {
    val path = root + "/" + name
    val rows = df.count()
    // A partitioned write of no row creates no file at all, so the table has no schema for a
    // reader (Spark: UNABLE_TO_INFER_SCHEMA). An empty table is written unpartitioned, which keeps
    // a schema-only file; the manifest then records `partitionedBy` as empty (empty input, W2).
    val by = if (rows == 0L) Nil else partitionBy
    val w = df.write.mode(SaveMode.ErrorIfExists)
    (if (by.isEmpty) w else w.partitionBy(by: _*)).parquet(path)
    OutputTable(name, path, rows, "parquet", by)
  }

  private def csvTable(df: DataFrame, root: String, name: String): OutputTable = {
    val path = root + "/" + name
    NeptuneExport.writeCsv(df, path)
    OutputTable(name, path, df.count(), "csv")
  }

  /** Counts, as invariants, the Neptune edge rows whose endpoint is not in the vertex files. */
  private[spark] def neptuneInvariants(
      report: RunReport,
      researchers: DataFrame,
      works: DataFrame,
      authoredBy: DataFrame,
      coauthor: DataFrame
  ): Unit = {
    val r = researchers.select(col("~id").as("rid"))
    val w = works.select(col("~id").as("wid"))
    report.invariant(
      "job11.neptune.authoredByEdgesWithoutVertex",
      authoredBy.join(w, col("~from") === col("wid"), "left_anti").count() +
        authoredBy.join(r, col("~to") === col("rid"), "left_anti").count()
    )
    report.invariant(
      "job11.neptune.coauthorEdgesWithoutVertex",
      coauthor.join(r, col("~from") === col("rid"), "left_anti").count() +
        coauthor.join(r, col("~to") === col("rid"), "left_anti").count()
    )
    // Neptune vertex IDs are global, not per file: a researcher ID that is also a work ID would be
    // one vertex with two labels. The per-file check below cannot see it (P6-07, finding 12).
    report.invariant(
      "job11.neptune.vertexIdsSharedAcrossFiles",
      r.distinct().join(w.withColumnRenamed("wid", "rid").distinct(), "rid").count()
    )
    report.invariant(
      "job11.neptune.duplicateIds",
      List(researchers, works).map(d => d.count() - d.select("~id").distinct().count()).sum +
        List(authoredBy, coauthor).map(d => d.count() - d.select("~id").distinct().count()).sum
    )
  }

  def write(
      spark: SparkSession,
      r: PipelineResult,
      out: String,
      commitSha: Option[String]
  ): List[OutputTable] = {
    val root = runRoot(out, r.ctx)
    val c = r.canon
    val nResearchers = NeptuneExport.researchers(c, r.ctx)
    val nWorks = NeptuneExport.works(c, r.ctx)
    val nAuthoredBy = NeptuneExport.authoredBy(c, r.ctx)
    val nCoauthor = NeptuneExport.coauthor(r.graph, r.ctx)
    neptuneInvariants(r.report, nResearchers, nWorks, nAuthoredBy, nCoauthor)
    val outputs = r.report.timed("job11-exports") {
      List(
        table(c.researchers, root, "nodes/type=researcher"),
        table(c.works, root, "nodes/type=work"),
        table(c.venues, root, "nodes/type=venue"),
        table(c.topics, root, "nodes/type=topic"),
        table(c.institutions, root, "nodes/type=institution"),
        table(c.authored, root, "edges/type=authored"),
        table(c.workTopic, root, "edges/type=has-topic"),
        table(c.affiliations, root, "edges/type=affiliated-with"),
        table(r.graph.edges, root, "edges/type=coauthored-with", Seq("window")),
        table(r.metrics, root, "metrics/type=collaboration", Seq("window")),
        table(r.components.membership, root, "components/type=membership", Seq("window", "scope")),
        table(r.components.components, root, "components/type=component", Seq("window", "scope")),
        table(r.components.summary, root, "components/type=summary"),
        table(
          r.communities.membership,
          root,
          "communities/type=membership",
          Seq("window", "scope")
        ),
        table(
          r.communities.communities,
          root,
          "communities/type=community",
          Seq("window", "scope")
        ),
        table(
          r.communities.crossEdges,
          root,
          "communities/type=cross-edges",
          Seq("window", "scope")
        ),
        table(r.communities.summary, root, "communities/type=summary"),
        table(r.bridges, root, "metrics/type=bridge", Seq("window")),
        table(r.kcore, root, "metrics/type=kcore", Seq("window")),
        table(r.comparison, root, "metrics/type=temporal-comparison"),
        table(r.paths.pairs, root, "path-evidence/type=pair"),
        table(r.paths.steps, root, "path-evidence/type=step"),
        table(r.paths.diameter, root, "path-evidence/type=diameter"),
        table(r.summaries, root, "semantic-summaries", Seq("summaryType")),
        table(r.rejects, root, "rejects", Seq("stage")),
        csvTable(nResearchers, root, NeptuneExport.Researchers),
        csvTable(nWorks, root, NeptuneExport.Works),
        csvTable(nAuthoredBy, root, NeptuneExport.AuthoredBy),
        csvTable(nCoauthor, root, NeptuneExport.Coauthor)
      )
    }
    val manifest = RunManifestWriter.build(r.ctx, r.report, outputs, commitSha, spark.version)
    RunManifestWriter.write(spark, root + "/run-manifest.json", manifest)
    RunManifestWriter.write(
      spark,
      root + "/load-manifest.json",
      LoadManifest.build(r.ctx, outputs, root)
    )
    outputs
  }
}

/** The run manifest (S9). Two runs over the same inputs have the same `runId`, `inputs`,
  * `configuration` and `counters`. The timings, the output paths and the Spark version are recorded
  * but are not part of the run ID.
  */
object RunManifestWriter {

  private def obj(kvs: (String, ujson.Value)*): ujson.Obj = ujson.Obj.from(kvs)

  /** The graph methods of this run with their parameters, so a run states what it computed and what
    * it did not (CLAUDE.md law 4). The full definitions and limits are in the README.
    */
  def methods(ctx: RunContext): ujson.Value = {
    val cfg = ctx.cfg
    val p = ctx.params
    obj(
      "oversizeWorks" -> obj(
        "maxTeamSize" -> ujson.Num(p.maxTeamSize.toDouble),
        "column" -> ujson.Str("oversizeWorkCount"),
        "rule" -> ujson.Str(
          "a canonical work is oversize only when every source work it merges has more than " +
            "maxTeamSize distinct author positions in the author-papers input (the quantity that " +
            "Hadoop J07 and J08 cap); such a work makes no coauthor pairs, so it is in no edge" +
            (if (p.includeOversizePairs)
               "; this run read the oversize pairs, so such works are in the graph"
             else "")
        ),
        "capSource" -> ujson.Str(
          "hadoop.maxTeamSize; the J09 export manifest does not record the cap J08 used"
        ),
        "invariant" -> ujson.Str("job3.allOversizeWorksWithCoauthors"),
        "limits" -> strings(MethodLimits.OversizeWorks),
        "leftOutOfCoauthorCounts" -> ujson.Arr(
          ujson.Str("distinctCoauthorCount"),
          ujson.Str("weightedDegree"),
          ujson.Str("components"),
          ujson.Str("communities"),
          ujson.Str("bridges"),
          ujson.Str("kcore"),
          ujson.Str("paths")
        ),
        "stillCounted" -> ujson.Arr(
          ujson.Str("publicationCount"),
          ujson.Str("totalCoauthorOccurrences"),
          ujson.Str("averageCoauthorsPerPaper"),
          ujson.Str("maxCoauthorsOnOnePaper")
        ),
        "singletonCounter" -> ujson.Str("job4.singletonsWithOnlyOversizeWorks")
      ),
      "components" -> obj(
        "method" -> ujson.Str("GraphX connectedComponents"),
        "componentId" -> ujson.Str("smallest member node ID"),
        "scopes" -> strings(ComponentsJob.Scopes),
        "limits" -> strings(MethodLimits.Components)
      ),
      "communities" -> obj(
        "method" -> ujson.Str(
          "synchronous label propagation, own label counted as one vote, ties to the smallest label"
        ),
        "maxSteps" -> ujson.Num(cfg.labelPropagationMaxSteps.toDouble),
        "weights" -> ujson.Str("unweighted"),
        "convergence" -> ujson.Str("not guaranteed; reported per window and scope"),
        "communityId" -> ujson.Str("smallest member node ID"),
        "scopes" -> strings(ComponentsJob.Scopes),
        "scopeResolved" -> ujson.Str(
          "a second run of the same method (same maxSteps and tie-break) on the resolved nodes and " +
            "the edges whose two ends are both resolved"
        ),
        "limits" -> strings(MethodLimits.Communities)
      ),
      "bridges" -> obj(
        "measures" -> ujson.Arr(
          ujson.Str("crossCommunityDegree"),
          ujson.Str("communitiesTouched"),
          ujson.Str("externalCommunitiesTouched"),
          ujson.Str("participationCoefficient")
        ),
        "scope" -> ujson.Str(ComponentsJob.ScopeAll),
        "betweenness" -> ujson.Str("not computed"),
        "limits" -> strings(MethodLimits.Bridges)
      ),
      "kcore" -> obj(
        "method" -> ujson.Str("iterative degree pruning, checkpointed each round"),
        "checkpointDir" -> ujson.Str(ctx.checkpointDir),
        "limits" -> strings(MethodLimits.KCore)
      ),
      "paths" -> obj(
        "method" -> ujson.Str("distributed multi-source BFS by frontier joins, smallest-ID parent"),
        "window" -> ujson.Str(Iterative.widest(ctx).label),
        "benchmarkPairCount" -> ujson.Num(cfg.benchmark.pairCount.toDouble),
        "benchmarkPoolSize" -> ujson.Num(cfg.benchmark.poolSize.toDouble),
        "maxPathHops" -> ujson.Num(p.maxPathHops.toDouble),
        "diameterSampleSize" -> ujson.Num(cfg.diameterSampleSize.toDouble),
        "diameterSeed" -> ujson.Num(cfg.diameterSeed.toDouble),
        "effectiveDiameterPercentile" -> ujson.Num(p.effectiveDiameterPercentile),
        "allPairs" -> ujson.Str("never computed"),
        "limits" -> strings(MethodLimits.Paths)
      ),
      "temporalComparison" -> obj(
        "baseline" -> ujson.Str(cfg.comparison.baseline),
        "target" -> ujson.Str(cfg.comparison.target),
        "inclusionRule" -> ujson.Str(TemporalComparison.InclusionRuleText),
        "limits" -> strings(MethodLimits.TemporalComparison)
      ),
      "semanticSummaries" -> obj(
        "method" -> ujson.Str(
          "fixed templates filled from computed fields and source records; no model"
        ),
        "window" -> ujson.Str(Iterative.widest(ctx).label),
        "listSize" -> ujson.Num(p.summaryListSize.toDouble),
        "limits" -> strings(MethodLimits.SemanticSummaries)
      )
    )
  }

  private def strings(xs: List[String]): ujson.Value = ujson.Arr.from(xs.map(ujson.Str(_)))

  def build(
      ctx: RunContext,
      report: RunReport,
      outputs: Seq[OutputTable],
      commitSha: Option[String],
      sparkVersion: String
  ): ujson.Value = {
    val i = ctx.identity
    val cfg = ctx.cfg
    obj(
      "schemaVersion" -> ujson.Num(SparkVersions.Schema.toDouble),
      "runId" -> ujson.Str(ctx.runId),
      "stage" -> ujson.Str("spark-graph"),
      "graphVersion" -> ujson.Str(ctx.graphVersion),
      "metricVersion" -> ujson.Str(ctx.metricVersion),
      "jobs" -> ujson.Arr.from(Pipeline.Jobs.map(ujson.Str(_))),
      "commitSha" -> commitSha.map(ujson.Str(_)).getOrElse(ujson.Null),
      "sparkVersion" -> ujson.Str(sparkVersion),
      "inputs" -> obj(
        "datasetSnapshot" -> ujson.Str(i.datasetSnapshot),
        "j09Dir" -> ujson.Str(i.j09Dir),
        "j09RunId" -> ujson.Str(i.j09RunId),
        "j09ExportManifestSha256" -> ujson.Str(i.j09ExportManifestSha256),
        "erDir" -> ujson.Str(i.erDir),
        "erRunId" -> ujson.Str(i.erRunId),
        "erPolicyVersion" -> ujson.Str(i.erPolicyVersion),
        "adjudicationCacheSha256" -> ujson.Str(i.adjudicationCacheSha256),
        "adjudicationCachePath" -> ujson.Str(i.adjudicationCachePath)
      ),
      "configuration" -> obj(
        "windows" -> ujson.Arr.from(
          ctx.windows.map(w =>
            obj(
              "label" -> ujson.Str(w.label),
              "startYear" -> ujson.Num(w.startYear.toDouble),
              "endYear" -> ujson.Num(w.endYear.toDouble)
            )
          )
        ),
        "windowInclusionRule" -> ujson.Str(cfg.windowInclusionRule),
        "comparison" -> obj(
          "baseline" -> ujson.Str(cfg.comparison.baseline),
          "target" -> ujson.Str(cfg.comparison.target),
          "inclusionRule" -> ujson.Str(TemporalComparison.InclusionRuleText)
        ),
        "labelPropagationMaxSteps" -> ujson.Num(cfg.labelPropagationMaxSteps.toDouble),
        "diameterSampleSize" -> ujson.Num(cfg.diameterSampleSize.toDouble),
        "diameterSeed" -> ujson.Num(cfg.diameterSeed.toDouble),
        "benchmarkPairCount" -> ujson.Num(cfg.benchmark.pairCount.toDouble),
        "benchmarkPoolSize" -> ujson.Num(cfg.benchmark.poolSize.toDouble),
        "benchmarkPairsFile" -> cfg.benchmark.pairsFile.map(ujson.Str(_)).getOrElse(ujson.Null),
        "maxSemanticSummaries" -> ujson.Num(cfg.maxSemanticSummaries.toDouble),
        "summarySplit" -> obj(
          "researcher" -> ujson.Num(cfg.summarySplit.researcher.toDouble),
          "community" -> ujson.Num(cfg.summarySplit.community.toDouble),
          "path" -> ujson.Num(cfg.summarySplit.path.toDouble),
          "work" -> ujson.Num(cfg.summarySplit.work.toDouble),
          "topicInstitution" -> ujson.Num(cfg.summarySplit.topicInstitution.toDouble)
        ),
        "includeOversizePairs" -> ujson.Bool(ctx.params.includeOversizePairs),
        "effectiveDiameterPercentile" -> ujson.Num(ctx.params.effectiveDiameterPercentile),
        "maxPathHops" -> ujson.Num(ctx.params.maxPathHops.toDouble),
        "summaryListSize" -> ujson.Num(ctx.params.summaryListSize.toDouble),
        "checkpointInterval" -> ujson.Num(ctx.params.checkpointInterval.toDouble),
        "maxTeamSize" -> ujson.Num(ctx.params.maxTeamSize.toDouble),
        "configDigestText" -> ujson.Str(RunContext.configText(cfg, ctx.params))
      ),
      "methods" -> methods(ctx),
      "outputs" -> ujson.Arr.from(
        outputs.map(o =>
          obj(
            "name" -> ujson.Str(o.name),
            "path" -> ujson.Str(o.path),
            "rows" -> ujson.Num(o.rows.toDouble),
            "format" -> ujson.Str(o.format),
            "partitionedBy" -> ujson.Arr.from(o.partitionedBy.map(ujson.Str(_)))
          )
        )
      ),
      "counters" -> ujson.Obj.from(
        report.counters.toList.sortBy(_._1).map { case (k, v) => k -> ujson.Num(v.toDouble) }
      ),
      "ratios" -> ujson.Obj.from(
        report.ratios.toList.sortBy(_._1).map { case (k, v) => k -> ujson.Num(v) }
      ),
      "invariantFailures" -> ujson.Obj.from(
        report.invariantFailures.toList.sortBy(_._1).map { case (k, v) =>
          k -> ujson.Num(v.toDouble)
        }
      ),
      "allInvariantsHold" -> ujson.Bool(report.allInvariantsHold),
      "timingsMillis" -> ujson.Obj.from(
        report.timingsMillis.toList.sortBy(_._1).map { case (k, v) => k -> ujson.Num(v.toDouble) }
      )
    )
  }

  /** Writes one small JSON file through the Hadoop file system API (a local path or a URI). */
  def write(spark: SparkSession, uri: String, json: ujson.Value): Unit = {
    val p = new Path(uri)
    val fs = p.getFileSystem(spark.sparkContext.hadoopConfiguration)
    val outStream = fs.create(p, false)
    try outStream.write(ujson.write(json, indent = 2).getBytes(StandardCharsets.UTF_8))
    finally outStream.close()
  }
}

/** Command line entry point: `spark-submit --class org.scholarchain.spark.Main <jar> --j09 URI --er
  * URI --out URI [--include-oversize-pairs] [--effective-diameter-percentile P] [--max-path-hops N]
  * [--summary-list-size N] [--checkpoint-interval N] [--commit-sha SHA] [--master M]
  * [--event-log-dir D] [--shuffle-partitions N]`. The flags in brackets that name a parameter
  * override the configured value (`spark.diameter.percentile`, `spark.paths.maxHops`,
  * `spark.summaries.listSize`, `spark.checkpointInterval`) and are validated with core's bounds
  * before the session is built ([[Main.resolve]]). Inputs and outputs are URIs, so the same command
  * runs locally and on EMR (S11). Configuration comes from `ConfigLoader` (versioned files plus
  * `SCHOLARCHAIN_*` environment variables).
  */
object Main {

  def parse(args: List[String]): Map[String, String] = {
    def loop(rest: List[String], acc: Map[String, String]): Map[String, String] = rest match {
      case Nil                                => acc
      case "--include-oversize-pairs" :: tail =>
        loop(tail, acc + ("include-oversize-pairs" -> "true"))
      case k :: v :: tail if k.startsWith("--") => loop(tail, acc + (k.drop(2) -> v))
      case other :: _ => throw new IllegalArgumentException("unexpected argument: " + other)
    }
    loop(args, Map.empty)
  }

  /** The job parameters: the configured values, with a command line flag overriding one. */
  def params(a: Map[String, String], cfg: SparkConfig, maxTeamSize: Int): JobParams = {
    val c = JobParams.fromConfig(cfg, maxTeamSize, a.contains("include-oversize-pairs"))
    c.copy(
      effectiveDiameterPercentile = a
        .get("effective-diameter-percentile")
        .map(_.toDouble)
        .getOrElse(c.effectiveDiameterPercentile),
      maxPathHops = a.get("max-path-hops").map(_.toInt).getOrElse(c.maxPathHops),
      summaryListSize = a.get("summary-list-size").map(_.toInt).getOrElse(c.summaryListSize),
      checkpointInterval = checkpointInterval(a, cfg)
    )
  }

  /** The checkpoint interval of the Pregel loop: `--checkpoint-interval`, else the configured one.
    * Read before the SparkSession is built, because Spark reads it at SparkContext creation.
    */
  def checkpointInterval(a: Map[String, String], cfg: SparkConfig): Int =
    a.get("checkpoint-interval").map(_.toInt).getOrElse(cfg.checkpointInterval)

  /** The validated settings of one launch: the configured Spark section and the job parameters with
    * the command line overrides applied.
    */
  final case class Launch(cfg: SparkConfig, params: JobParams)

  /** The flags that override a validated configuration value, with the key each one overrides. A
    * value is checked with core's own bounds (N2, P6-14).
    */
  val OverrideFlags: List[(String, String)] = List(
    "effective-diameter-percentile" -> "spark.diameter.percentile",
    "max-path-hops" -> "spark.paths.maxHops",
    "summary-list-size" -> "spark.summaries.listSize",
    "checkpoint-interval" -> "spark.checkpointInterval"
  )

  private def number[T](a: Map[String, String], flag: String, kind: String)(
      f: String => T
  ): Option[String] =
    a.get(flag).flatMap { v =>
      try { f(v); None }
      catch {
        case _: NumberFormatException => Some("--" + flag + " must be " + kind + ", was " + v)
      }
    }

  /** Applies the command line overrides to the configuration and validates the result with core's
    * `ConfigLoader.validate`, so the bounds are core's and are not copied here. Returns the launch
    * settings or every violation. Nothing is built before this succeeds: `main` calls it before the
    * SparkSession, and so before job 1. `--shuffle-partitions` is a Spark setting, not a core key,
    * so it only has to be a positive integer.
    */
  def resolve(a: Map[String, String], full: ScholarChainConfig): Either[List[String], Launch] = {
    val parseErrors = List(
      number(a, "effective-diameter-percentile", "a number")(_.toDouble),
      number(a, "max-path-hops", "an integer")(_.toInt),
      number(a, "summary-list-size", "an integer")(_.toInt),
      number(a, "checkpoint-interval", "an integer")(_.toInt),
      number(a, "shuffle-partitions", "an integer")(_.toInt)
    ).flatten
    if (parseErrors.nonEmpty) Left(parseErrors)
    else {
      val p = params(a, full.spark, full.hadoop.maxTeamSize)
      val candidate = full.copy(
        spark = full.spark.copy(
          diameterPercentile = p.effectiveDiameterPercentile,
          pathsMaxHops = p.maxPathHops,
          summariesListSize = p.summaryListSize,
          checkpointInterval = p.checkpointInterval
        )
      )
      val shuffle = a
        .get("shuffle-partitions")
        .filter(_.toInt < 1)
        .map(v => "--shuffle-partitions must be >= 1, was " + v)
        .toList
      ConfigLoader.validate(candidate) ++ shuffle match {
        case Nil => Right(Launch(full.spark, p))
        case es  => Left(es)
      }
    }
  }

  /** Builds the SparkSession of a launch. The checkpoint interval is the launch's (the override or
    * the configured value): Spark reads it at SparkContext creation, so it is set here. `extra` is
    * for local settings of the tests.
    */
  def openSession(
      a: Map[String, String],
      launch: Launch,
      extra: Map[String, String] = Map.empty
  ): SparkSession =
    SparkSupport.session(
      "scholarchain-spark-graph",
      a.get("master"),
      a.get("event-log-dir"),
      a.get("shuffle-partitions").map(_.toInt),
      launch.params.checkpointInterval,
      extra
    )

  /** Validates, then opens the session: the one path that `main` and the tests share. A bad
    * override throws before `open` is called.
    */
  def start(
      a: Map[String, String],
      full: ScholarChainConfig,
      open: Launch => SparkSession
  ): (Launch, SparkSession) = {
    val launch = resolve(a, full) match {
      case Right(l) => l
      case Left(es) => throw new IllegalArgumentException(es.mkString("; "))
    }
    (launch, open(launch))
  }

  def main(args: Array[String]): Unit = {
    val a = parse(args.toList)
    def required(k: String): String =
      a.getOrElse(k, throw new IllegalArgumentException("missing --" + k))
    val full = ConfigLoader.loadFromProcessEnvironment()
    val (launch, spark) = start(a, full, openSession(a, _))
    try {
      val r = Pipeline.execute(
        spark,
        launch.cfg,
        required("j09"),
        required("er"),
        required("out"),
        launch.params,
        a.get("commit-sha")
      )
      println("run " + r.ctx.runId + ", all invariants hold: " + r.report.allInvariantsHold)
    } finally spark.stop()
  }
}
