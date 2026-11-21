package org.scholarchain.spark

import org.apache.spark.sql.SparkSession
import org.scholarchain.core.{ByteOrder, HadoopConfig, Hashing, SparkConfig, TimeWindow}

import scala.collection.mutable

/** Version labels carried on every Spark output row (CLAUDE.md: every metric carries its metric
  * version and run ID). Wave 2 adds its jobs under the same labels, so a run has one graph version
  * and one metric version.
  */
object SparkVersions {

  /** Version of the graph construction rules (identity mapping, pair rules, window rules). */
  val Graph: String = "spark-graph-v1"

  /** Version of the metric definitions (P_r, C_r, T_r, A_r, M_r, W_r, components). */
  val Metric: String = "spark-metrics-v1"

  /** Version of the output table layouts. */
  val Schema: Int = 1
}

/** Job parameters that are not in `scholarchain.spark` but change the output, so they are part of
  * the run ID and the manifest. Wave 2 adds fields here, not a second parameter object.
  *
  * `includeOversizePairs`: when true, J09's `coauthor-pair-candidates-oversize` pairs are added to
  * the pair input. Default false: those pairs come from teams larger than `hadoop.maxTeamSize` and
  * would dominate the graph with near-cliques of one paper (see the README, "Limits").
  *
  * The algorithm parameters have no Scala default (CLAUDE.md: no hardcoded algorithm parameters).
  * They come from the versioned configuration through [[JobParams.fromConfig]], and a command line
  * flag may override one (see [[Main.params]]). All of them are in the run ID.
  *   - `effectiveDiameterPercentile`: the effective diameter is the smallest hop count within which
  *     this fraction of the reachable sampled pairs lie (job 5). Configuration key
  *     `spark.diameter.percentile`.
  *   - `maxPathHops`: the BFS stops after this many hops (job 5). A pair that is not reached is
  *     reported as such, never as "no path". Key `spark.paths.maxHops`.
  *   - `summaryListSize`: the number of items in a summary's lists (top coauthors, community
  *     members, authors, topics, works per path step) (job 10). Key `spark.summaries.listSize`.
  *   - `checkpointInterval`: supersteps between checkpoints of GraphX's Pregel loop. Key
  *     `spark.checkpointInterval`. Spark reads it when the session is created, so [[Main]] reads it
  *     before it builds the session.
  *   - `maxTeamSize`: the cap that Hadoop applied when it made the pairs (`hadoop.maxTeamSize`): a
  *     source work with more distinct author positions made no coauthor pair. Job 1 uses it to
  *     label a canonical work oversize when every source work it merges is over the cap, and job 3
  *     counts those works per researcher (`oversizeWorkCount`). The J09 export manifest does not
  *     record the cap that J08 used, so this value must equal it (P6-13).
  */
final case class JobParams(
    includeOversizePairs: Boolean,
    effectiveDiameterPercentile: Double,
    maxPathHops: Int,
    summaryListSize: Int,
    checkpointInterval: Int,
    maxTeamSize: Int
)

object JobParams {

  /** The parameters of the versioned configuration. `maxTeamSize` is `hadoop.maxTeamSize`. */
  def fromConfig(cfg: SparkConfig, maxTeamSize: Int, includeOversizePairs: Boolean): JobParams =
    JobParams(
      includeOversizePairs = includeOversizePairs,
      effectiveDiameterPercentile = cfg.diameterPercentile,
      maxPathHops = cfg.pathsMaxHops,
      summaryListSize = cfg.summariesListSize,
      checkpointInterval = cfg.checkpointInterval,
      maxTeamSize = maxTeamSize
    )
}

/** What the run read: the S1 inputs and the identities S9 derives the run ID from. The dataset
  * snapshot is the `snapshot` of the J09 export manifest. It is recorded in the run manifest
  * (CLAUDE.md, provenance) and is not hashed again: the run ID already hashes that manifest's text.
  */
final case class InputIdentity(
    j09Dir: String,
    j09RunId: String,
    j09ExportManifestSha256: String,
    erDir: String,
    erRunId: String,
    erPolicyVersion: String,
    adjudicationCacheSha256: String,
    adjudicationCachePath: String,
    datasetSnapshot: String
)

/** One window of `cfg.spark.windows`, with its label. */
final case class WindowSpec(label: String, startYear: Int, endYear: Int) {
  def timeWindow: TimeWindow = TimeWindow(startYear, endYear)
  def contains(year: Int): Boolean = year >= startYear && year <= endYear
}

/** Everything a job needs to know about the run. Created once by [[RunContext.create]], so every
  * wave extends one object: the run ID, the windows and the versions come from here and nowhere
  * else.
  */
final case class RunContext(
    runId: String,
    cfg: SparkConfig,
    params: JobParams,
    identity: InputIdentity,
    windows: List[WindowSpec],
    graphVersion: String,
    metricVersion: String
) {

  /** Directory for iterative-algorithm checkpoints of this run (a local path or a URI). */
  def checkpointDir: String =
    cfg.checkpointDir.reverse.dropWhile(_ == '/').reverse + "/run=" + HadoopConfig.runSegment(runId)
}

object RunContext {

  /** Windows in byte order of their label, so every run lists them the same way. */
  def windowsOf(cfg: SparkConfig): List[WindowSpec] =
    cfg.windows.toList
      .sortBy(_._1)(ByteOrder.ordering)
      .map { case (label, w) => WindowSpec(label, w.startYear, w.endYear) }

  /** Canonical text of the Spark configuration that affects outputs. The checkpoint directory is a
    * location, not a parameter, so it is left out. Window labels are sorted.
    */
  def configText(cfg: SparkConfig, params: JobParams): String = {
    val lines = List(
      "windowInclusionRule=" + cfg.windowInclusionRule,
      "comparison=" + cfg.comparison.baseline + ">" + cfg.comparison.target,
      "maxSemanticSummaries=" + cfg.maxSemanticSummaries,
      "summarySplit=" + List(
        cfg.summarySplit.researcher,
        cfg.summarySplit.community,
        cfg.summarySplit.path,
        cfg.summarySplit.work,
        cfg.summarySplit.topicInstitution
      ).mkString(","),
      "benchmark=" + List(
        cfg.benchmark.pairCount.toString,
        cfg.benchmark.poolSize.toString,
        cfg.benchmark.pairsFile.getOrElse("")
      ).mkString(","),
      "labelPropagationMaxSteps=" + cfg.labelPropagationMaxSteps,
      "diameter=" + cfg.diameterSampleSize + "," + cfg.diameterSeed,
      "includeOversizePairs=" + params.includeOversizePairs,
      "effectiveDiameterPercentile=" + params.effectiveDiameterPercentile,
      "maxPathHops=" + params.maxPathHops,
      "summaryListSize=" + params.summaryListSize,
      "checkpointInterval=" + params.checkpointInterval,
      "maxTeamSize=" + params.maxTeamSize
    ) ++ windowsOf(cfg).map(w => "window." + w.label + "=" + w.startYear + "-" + w.endYear)
    lines.sorted(ByteOrder.ordering).mkString("\n")
  }

  /** S9: the run ID is derived from the J09 run ID, the ER run ID, the adjudication cache sha256,
    * the Spark configuration and the stage and version labels. It uses no clock, no commit SHA and
    * no output location, so equal inputs give an equal run ID.
    */
  def deriveRunId(identity: InputIdentity, cfg: SparkConfig, params: JobParams): String =
    Hashing.hashedId(
      "sc-run",
      List(
        "spark-graph",
        SparkVersions.Graph,
        SparkVersions.Metric,
        identity.j09RunId,
        identity.j09ExportManifestSha256,
        identity.erRunId,
        identity.erPolicyVersion,
        identity.adjudicationCacheSha256,
        Hashing.contentHash(configText(cfg, params))
      )
    )

  def create(identity: InputIdentity, cfg: SparkConfig, params: JobParams): RunContext =
    RunContext(
      runId = deriveRunId(identity, cfg, params),
      cfg = cfg,
      params = params,
      identity = identity,
      windows = windowsOf(cfg),
      graphVersion = SparkVersions.Graph,
      metricVersion = SparkVersions.Metric
    )
}

/** Counters, invariant failures and timings of one run. Collected on the driver, but only scalars
  * and per-window or per-reason counts are ever stored here (bounded). The manifest writer
  * serializes it, so a report line exists for every counter and every invariant (CLAUDE.md law 5:
  * report counts and invariant failures, never drop them).
  */
final class RunReport {
  private val counts = mutable.LinkedHashMap.empty[String, Long]
  private val doubles = mutable.LinkedHashMap.empty[String, Double]
  private val failures = mutable.LinkedHashMap.empty[String, Long]
  private val millis = mutable.LinkedHashMap.empty[String, Long]

  def count(name: String, value: Long): Unit = counts(name) = value
  def ratio(name: String, value: Double): Unit = doubles(name) = value

  /** Records an invariant and its number of violations. Zero means it holds. */
  def invariant(name: String, violations: Long): Unit = failures(name) = violations

  def timed[T](job: String)(body: => T): T = {
    val start = System.nanoTime()
    // The job name is also the Spark job group, so the event log (S10) can attribute each Spark job
    // to the pipeline job that launched it.
    val sc = SparkSession.getActiveSession.map(_.sparkContext)
    val previous = sc.flatMap(c => Option(c.getLocalProperty("spark.jobGroup.id")))
    sc.foreach(_.setJobGroup(job, job))
    try body
    finally {
      millis(job) = (System.nanoTime() - start) / 1000000L
      sc.foreach { c =>
        previous match {
          case Some(p) => c.setJobGroup(p, p)
          case None    => c.clearJobGroup()
        }
      }
    }
  }

  def counters: Map[String, Long] = counts.toMap
  def ratios: Map[String, Double] = doubles.toMap
  def invariantFailures: Map[String, Long] = failures.toMap
  def timingsMillis: Map[String, Long] = millis.toMap

  /** True when no invariant has a violation. */
  def allInvariantsHold: Boolean = failures.values.forall(_ == 0L)
}

/** Session builder shared by the entry point and the tests. Checkpointing of GraphX's Pregel loop
  * is switched on here (`spark.graphx.pregel.checkpointInterval`), because Spark reads it from the
  * SparkConf at SparkContext creation. The interval is the configured
  * `scholarchain.spark.checkpointInterval` (or its command line override), so the caller reads it
  * before it builds the session.
  */
object SparkSupport {

  /** The settings that every session of this stage needs, for the given checkpoint interval. */
  def sparkConf(checkpointInterval: Int): Map[String, String] =
    Map("spark.graphx.pregel.checkpointInterval" -> checkpointInterval.toString)

  def session(
      appName: String,
      master: Option[String],
      eventLogDir: Option[String],
      shufflePartitions: Option[Int],
      checkpointInterval: Int,
      extra: Map[String, String] = Map.empty
  ): SparkSession = {
    val b = SparkSession.builder().appName(appName)
    sparkConf(checkpointInterval).foreach { case (k, v) => b.config(k, v) }
    // `extra` is for local settings (tests); it cannot replace the checkpoint interval
    (extra -- sparkConf(checkpointInterval).keys).foreach { case (k, v) => b.config(k, v) }
    master.foreach(m => b.master(m))
    eventLogDir.foreach { d =>
      b.config("spark.eventLog.enabled", "true")
      b.config("spark.eventLog.dir", d)
    }
    shufflePartitions.foreach(n => b.config("spark.sql.shuffle.partitions", n.toString))
    b.getOrCreate()
  }
}
