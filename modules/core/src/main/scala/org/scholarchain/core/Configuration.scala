package org.scholarchain.core

import com.typesafe.config.{
  Config,
  ConfigException,
  ConfigFactory,
  ConfigRenderOptions,
  ConfigResolveOptions,
  ConfigUtil,
  ConfigValueFactory
}

import scala.collection.mutable.ListBuffer
import scala.util.control.NonFatal

sealed trait LlmProvider extends WireValue
object LlmProvider extends WireEnum[LlmProvider]("LlmProvider") {
  case object BedrockLlm extends LlmProvider { val wire = "bedrock" }
  case object AnthropicLlm extends LlmProvider { val wire = "anthropic" }

  protected def members: List[LlmProvider] = List(BedrockLlm, AnthropicLlm)
}

sealed trait EmbeddingProvider extends WireValue
object EmbeddingProvider extends WireEnum[EmbeddingProvider]("EmbeddingProvider") {
  case object BedrockEmbedding extends EmbeddingProvider { val wire = "bedrock" }
  case object VoyageEmbedding extends EmbeddingProvider { val wire = "voyage" }

  protected def members: List[EmbeddingProvider] = List(BedrockEmbedding, VoyageEmbedding)
}

final case class StoragePrefixes(
    raw: String,
    hadoop: String,
    resolved: String,
    graph: String,
    metrics: String,
    evidence: String,
    runs: String,
    reports: String
)

/** Loader settings (Phase 7 repair 01). `verifySample` is the number of COAUTHORED_WITH edges
  * sampled after a Neptune load; `ledgerPageSize` the RunLedger read page size;
  * `entityLinkChunkSize` the assignment items handed to the table per chunk; `rejectListCap` the
  * most reject lines written to one reject file.
  */
final case class LoadConfig(
    verifySample: Int,
    ledgerPageSize: Int,
    entityLinkChunkSize: Int,
    rejectListCap: Int
)

/** The seven purpose buckets (Phase 12 Terraform `data_lake`). Names come from the environment. */
final case class BucketsConfig(
    raw: String,
    curated: String,
    graph: String,
    rag: String,
    artifacts: String,
    logs: String,
    reports: String
)

/** Names of the five S3 Vectors indexes inside `storage.vectorBucket`. */
final case class VectorIndexesConfig(
    researcherProfile: String,
    community: String,
    paperAbstract: String,
    path: String,
    topicInstitution: String
)

/** Logical DynamoDB table names: the keys of Terraform's `tables` variable. A full table name is
  * `<storage.tablePrefix>-<logical name>` (see [[StorageConfig.tableName]]).
  */
final case class TableNamesConfig(
    runLedger: String,
    entityLinkCache: String,
    querySession: String,
    evidenceBundle: String,
    artifactRegistry: String
)

/** Batch sizes, validated against the service maximums. */
final case class BatchConfig(s3VectorsPut: Int, dynamoWrite: Int, getVectors: Int)

/** Retry policy for transient errors: exponential backoff with jitter from `baseDelayMs`, capped at
  * `maxDelayMs`, at most `maxAttempts` attempts in total.
  */
final case class RetryConfig(maxAttempts: Int, baseDelayMs: Long, maxDelayMs: Long)

/** Neptune bulk loader settings: `loaderParallelism` is the StartLoaderJob `parallelism` value; the
  * load-status wait is bounded by `loadTimeoutSeconds`, polling every `pollIntervalSeconds`.
  */
final case class NeptuneLoaderConfig(
    loaderParallelism: String,
    loadTimeoutSeconds: Int,
    pollIntervalSeconds: Int
)

object StorageConfig {

  /** Service maximums (AWS documentation, fetched 2026-11-19). */
  val MaxS3VectorsPut: Int = 500
  val MaxDynamoWrite: Int = 25

  /** GetVectors keys per call. The service limit is unverified (decision G7); 100 is the safe
    * bound.
    */
  val MaxGetVectors: Int = 100

  /** Bounds of the `storage.load` block. */
  val MaxLedgerPageSize: Int = 1000
  val MaxEntityLinkChunkSize: Int = 100000

  /** Allowed Neptune loader `parallelism` values. */
  val LoaderParallelism: List[String] = List("LOW", "MEDIUM", "HIGH", "OVERSUBSCRIBE")

  /** Full DynamoDB table name, as Terraform names it: `<prefix>-<logical name>`. */
  def tableName(prefix: String, logical: String): String = prefix + "-" + logical
}

/** Storage settings (Phase 7, L4). `dataBucket`, `vectorIndex` and `dynamoTable` were replaced by
  * [[BucketsConfig]], [[VectorIndexesConfig]] and `tablePrefix` plus [[TableNamesConfig]].
  */
final case class StorageConfig(
    region: String,
    buckets: BucketsConfig,
    vectorBucket: String,
    vectorIndexes: VectorIndexesConfig,
    tablePrefix: String,
    tables: TableNamesConfig,
    neptuneEndpoint: String,
    neptunePort: Int,
    neptuneLoadRoleArn: String,
    batch: BatchConfig,
    retry: RetryConfig,
    neptune: NeptuneLoaderConfig,
    prefixes: StoragePrefixes,
    load: LoadConfig
) {
  def tableName(logical: String): String = StorageConfig.tableName(tablePrefix, logical)
  def runLedgerTable: String = tableName(tables.runLedger)
  def entityLinkCacheTable: String = tableName(tables.entityLinkCache)
  def querySessionTable: String = tableName(tables.querySession)
  def evidenceBundleTable: String = tableName(tables.evidenceBundle)
  def artifactRegistryTable: String = tableName(tables.artifactRegistry)
}

final case class GraphConfig(
    policyVersion: String,
    metricVersion: String,
    windows: Map[String, TimeWindow]
)

final case class EntityResolutionConfig(
    policyVersion: String,
    acceptThreshold: Double,
    rejectThreshold: Double,
    maxAdjudicationsPerRun: Int,
    promptVersion: String,
    maxFamilyNameKeysPerIdGroup: Int
)

/** `maxPathLength` is not read by Phase 6 Spark; Spark reads `spark.paths.maxHops`. */
final case class BridgeConfig(topK: Int, minEdgeWeight: Double, maxPathLength: Int)

/** `maxIterations` is not read by Phase 6 Spark; Spark reads `spark.labelPropagation.maxSteps`. */
final case class CommunityConfig(resolution: Double, maxIterations: Int, randomSeed: Long)
final case class AlgorithmConfig(bridge: BridgeConfig, community: CommunityConfig)

/** LLM settings. `maxOutputTokens` and `adjudicationEffort` belong to entity resolution. The
  * runtime workflow (Phase 9, K5) uses:
  *   - synthesisModelId: the model of both runtime stages (planner and answer synthesis);
  *   - plannerEffort, synthesisEffort: the `output_config.effort` of each stage;
  *   - maxStructuredRetries: retries of malformed or schema-invalid structured output. 0 is allowed
  *     and means no retry; the default is 1;
  *   - maxTokensPerQuery: the token budget of one question;
  *   - runtimeMaxOutputTokens: the output-token limit of one runtime call.
  */
final case class LlmConfig(
    provider: LlmProvider,
    synthesisModelId: String,
    adjudicationModel: String,
    adjudicationEffort: String,
    maxOutputTokens: Int,
    maxTokensPerRun: Long,
    maxConcurrency: Int,
    anthropicSecretId: Option[String],
    plannerEffort: String,
    synthesisEffort: String,
    maxStructuredRetries: Int,
    maxTokensPerQuery: Int,
    runtimeMaxOutputTokens: Int
)

object LlmConfig {

  /** Allowed values of `llm.adjudicationEffort` (the Anthropic `output_config.effort` levels used
    * for adjudication, E9). Lower effort is cheaper; the default is `low`.
    */
  val AllowedEfforts: List[String] = List("low", "medium", "high")
}

/** Embedding settings (Phase 8, V7, V8, V12). The model version string is
  * `<modelId>@<dimension>:<dtype>:v<schemaVersion>`, see [[EmbeddingConfig.modelVersion]].
  *   - batchSize: texts per embedding request (1 to [[EmbeddingConfig.MaxBatchSize]]).
  *   - maxTokensPerRun: token budget of one embedding run.
  *   - maxChunkTokens, chunkOverlapTokens: chunking policy for long text.
  *   - maxSupportEdges: supporting edges listed in one summary.
  *   - voyageEndpoint: the https URL of the Voyage embeddings API (V8).
  *   - requestTimeoutSeconds: timeout of one embedding request. PROVISIONAL.
  *   - maxConsecutiveFailures: the embedding queue stops after this many consecutive failed
  *     batches.
  */
final case class EmbeddingConfig(
    provider: EmbeddingProvider,
    modelId: String,
    dimension: Int,
    dtype: String,
    schemaVersion: Int,
    batchSize: Int,
    maxConcurrency: Int,
    maxTokensPerRun: Long,
    maxChunkTokens: Int,
    chunkOverlapTokens: Int,
    maxSupportEdges: Int,
    voyageSecretId: Option[String],
    voyageEndpoint: String,
    requestTimeoutSeconds: Int,
    maxConsecutiveFailures: Int
) {
  def modelVersion: String = EmbeddingConfig.modelVersion(this)
}

object EmbeddingConfig {

  /** Voyage's per-request text limit (V12, per the Phase 8 work order). */
  val MaxBatchSize: Int = 1000

  /** Allowed `embedding.dtype` values. Only `float` is allowed: it is the only dtype named in the
    * Phase 8 decisions (V7, V8).
    */
  val AllowedDtypes: List[String] = List("float")

  /** `voyage-4-lite@1024:float:v1` (V7). */
  def modelVersion(e: EmbeddingConfig): String =
    e.modelId + "@" + e.dimension + ":" + e.dtype + ":v" + e.schemaVersion
}

/** Semantic-context settings (V11). `maxChars` is the character budget of the text fetched from S3
  * for one semantic context. PROVISIONAL.
  */
final case class SemanticContextConfig(maxChars: Int)

/** Runtime limits (Phase 9, Q5, Q7, K5). All positive.
  *   - maxCandidates: researcher candidates listed when a name is ambiguous;
  *   - maxResults: rows returned by one ranking or lookup template (the `LIMIT`);
  *   - graphTimeoutMs: timeout of one graph query, in milliseconds;
  *   - maxEvidenceItems, maxContextChars: bounds of one evidence bundle;
  *   - maxOperations: plans (one operation each) of one question.
  * The path depth is `algorithms.bridge.maxPathLength`.
  */
final case class RagLimitsConfig(
    maxCandidates: Int,
    maxResults: Int,
    graphTimeoutMs: Int,
    maxEvidenceItems: Int,
    maxContextChars: Int,
    maxOperations: Int
)

/** `bridgeMetric` is the per-window `Researcher` property stem that ranks bridge researchers.
  * PROVISIONAL (Phase 9, D6): one of [[RagRankingConfig.AllowedBridgeMetrics]], to be confirmed by
  * the human.
  */
final case class RagRankingConfig(bridgeMetric: String)

object RagRankingConfig {

  /** The three bridge measures Phase 6 computed (property stems in the Phase 7 export). */
  val AllowedBridgeMetrics: List[String] =
    List("crossCommunityDegree", "externalCommunitiesTouched", "participationCoefficient")
}

/** Runtime workflow options (Phase 9, H3 and D21).
  *   - maxQuestionChars: a longer question abstains (NO_VALID_PLAN); positive;
  *   - sessionTtlSeconds: how long the `QuerySessions` entry of a question lives; positive;
  *   - restrictSemanticToRun: search only vectors of the served run. Parsed strictly: only the
  *     words `true` and `false` are accepted.
  */
final case class RagRuntimeConfig(
    maxQuestionChars: Int,
    sessionTtlSeconds: Long,
    restrictSemanticToRun: Boolean
)

final case class RagConfig(
    semanticContext: SemanticContextConfig,
    limits: RagLimitsConfig,
    ranking: RagRankingConfig,
    runtime: RagRuntimeConfig
)

final case class DatasetCap(maxRecords: Long, maxBytes: Long)

/** Caps per source token: dblp, openalex, crossref, orcid. */
final case class DatasetsConfig(caps: Map[SourceType, DatasetCap])

/** Hadoop stage settings (Phase 4, H5 and H6).
  *   - maxTeamSize: a paper with more authors still produces its publication team, but its pair
  *     expansion goes to the versioned oversize output.
  *   - maxBlockSize: a blocking group above this is re-keyed with the fallback keys, then goes to
  *     the oversize output.
  *   - numReducers: reduce tasks (one gzip part file per reducer).
  *   - outputBase: optional explicit output base (a local directory or a URI). When absent, the
  *     base is derived from the storage bucket and the hadoop prefix, see [[resolvedOutputBase]].
  *   - dblpMaxRecordBytes: longest DBLP record kept whole (P4-10).
  *   - dblpMaxMarkupBytes: longest comment, declaration or CDATA section read as markup.
  *   - dblpLookBehindBytes: bytes read before a split start to recover the markup state. It must be
  *     greater than dblpMaxMarkupBytes, so that the longest markup section that can cover a split
  *     start is seen whole (P4-26 8b).
  *   - maxSideTableEntries: cap on each J05 side table.
  *   - skipSameWorkPairs: J06 skips pairs of two authors of the same work.
  *   - skipSameSourcePairs: J06 skips a candidate pair whose two members come from the same source
  *     dataset, before features are computed, and counts the skipped pairs (Phase 5, E2).
  *
  * There are no default argument values: every value comes from `scholarchain-defaults.conf`, the
  * versioned file or the environment (P4-26 8b), so no second copy of a default exists in code.
  */
final case class HadoopConfig(
    maxTeamSize: Int,
    maxBlockSize: Int,
    numReducers: Int,
    outputBase: Option[String],
    dblpMaxRecordBytes: Int,
    dblpMaxMarkupBytes: Int,
    dblpLookBehindBytes: Long,
    maxSideTableEntries: Int,
    skipSameWorkPairs: Boolean,
    skipSameSourcePairs: Boolean
)

object HadoopConfig {

  /** Output base without a trailing slash. Job output goes to
    * `<base>/<job>/snapshot=<snapshot>/run=<runId>/` (H6).
    */
  def resolvedOutputBase(h: HadoopConfig, s: StorageConfig): String = {
    val base = h.outputBase.getOrElse(
      "s3://" + s.buckets.curated + "/" + s.prefixes.hadoop.stripPrefix("/")
    )
    base.reverse.dropWhile(_ == '/').reverse
  }

  private val RunSegmentRe = "^sc-run-v1-[0-9a-f]{64}$"

  /** Hadoop- and S3A-safe path segment of a run ID. A run ID `sc-run:v1:<hex>` contains `:`, which
    * Hadoop's Path and glob code reads as a URI scheme. The segment is `sc-run-v1-<hex>`: every `:`
    * becomes `-`. A valid run ID has exactly two `:` and a fixed-width lower-case hex tail, so the
    * mapping is injective on valid run IDs and the segment never contains `:`. Provenance run IDs
    * are never changed; only the directory name is. Accepts a valid run ID or a segment that this
    * function already produced (idempotent), and throws `IllegalArgumentException` for anything
    * else, so a malformed run ID cannot become a directory name.
    */
  def runSegment(runId: String): String =
    if (runId != null && Ids.isRunId(runId)) runId.replace(':', '-')
    else if (runId != null && runId.matches(RunSegmentRe)) runId
    else throw new IllegalArgumentException("not a run ID or run segment: " + runId)

  /** Inverse of [[runSegment]]: the run ID of a segment, or None when it is not a run segment. */
  def runIdFromSegment(segment: String): Option[String] =
    if (segment != null && segment.matches(RunSegmentRe))
      Some("sc-run:v1:" + segment.substring("sc-run-v1-".length))
    else None

  /** Output directory of one job run: `<base>/<job>/snapshot=<snapshot>/run=<runSegment>/`. The run
    * segment is [[runSegment]] of the run ID, never the raw run ID.
    */
  def jobOutputPath(base: String, job: String, snapshot: String, runId: String): String =
    base.reverse.dropWhile(_ == '/').reverse + "/" + job + "/snapshot=" + snapshot + "/run=" +
      runSegment(runId) + "/"
}

/** Summary budget by type (S7). The sum must not exceed [[SparkConfig.maxSemanticSummaries]]. */
final case class SummarySplit(
    researcher: Int,
    community: Int,
    path: Int,
    work: Int,
    topicInstitution: Int
) {
  def total: Long =
    researcher.toLong + community.toLong + path.toLong + work.toLong + topicInstitution.toLong
}

/** Window pair compared by the window-comparison job (S6): `baseline` against `target`. */
final case class WindowComparison(baseline: String, target: String)

/** Benchmark pairs for path evidence (S5): `pairCount` deterministic pairs drawn from a pool of
  * `poolSize` researchers (so at most poolSize * (poolSize - 1) / 2 distinct pairs), plus an
  * optional list file.
  */
final case class BenchmarkConfig(pairCount: Int, poolSize: Int, pairsFile: Option[String])

/** Spark stage settings (Phase 6, S3 to S7). No default argument values: every value comes from
  * `scholarchain-defaults.conf`, the versioned file or the environment.
  *   - windows: label to inclusive year range. The label is carried on every metric and output row.
  *   - windowInclusionRule: how a work counts in a window; only `publication-year` is supported (a
  *     work counts in a window when its publication year lies in the inclusive range).
  *   - comparison: the two window labels compared (both must be in `windows`).
  *   - maxSemanticSummaries and summarySplit: bound on semantic summaries (S3 Vectors limit).
  *   - benchmark: path-evidence benchmark pairs.
  *   - labelPropagationMaxSteps: maximum number of label propagation iterations. LPA is built from
  *     DataFrame joins and aggregations, not Pregel.
  *   - diameterSampleSize and diameterSeed: seeded BFS source sample for the effective diameter.
  *   - diameterPercentile: percentile p, 0 < p <= 1, of sampled shortest-path lengths reported as
  *     the effective diameter.
  *   - pathsMaxHops: maximum hops of a path-evidence search.
  *   - summariesListSize: number of list items (for example top collaborators) in a summary.
  *   - checkpointInterval: GraphX Pregel's checkpoint interval
  *     (`spark.graphx.pregel.checkpointInterval`). Only job 4 (connected components, GraphX) uses
  *     it. Jobs 5, 6 and 8 (BFS paths, label propagation, k-core) checkpoint every step regardless
  *     of this value.
  *   - checkpointDir: checkpoint directory of iterative algorithms (a local path, or an HDFS or S3
  *     URI on EMR).
  *   - supportingWorkIdsInline: `k`, the number of supporting work IDs kept inline (sorted, joined
  *     by `;`) on a COAUTHORED_WITH edge (Phase 7, L6). Export parameter, not a metric definition.
  *   - evidenceShards: number of sharded JSONL objects that hold the full supporting-work lists
  *     (Phase 7, L6). Export parameter, not a metric definition.
  */
final case class SparkConfig(
    windows: Map[String, TimeWindow],
    windowInclusionRule: String,
    comparison: WindowComparison,
    maxSemanticSummaries: Int,
    summarySplit: SummarySplit,
    benchmark: BenchmarkConfig,
    labelPropagationMaxSteps: Int,
    diameterSampleSize: Int,
    diameterSeed: Long,
    diameterPercentile: Double,
    pathsMaxHops: Int,
    summariesListSize: Int,
    checkpointInterval: Int,
    checkpointDir: String,
    supportingWorkIdsInline: Int,
    evidenceShards: Int
)

object SparkConfig {

  /** Allowed values of `spark.windowInclusionRule`. */
  val InclusionRules: List[String] = List("publication-year")
}

final case class ScholarChainConfig(
    configVersion: Int,
    storage: StorageConfig,
    graph: GraphConfig,
    entityResolution: EntityResolutionConfig,
    algorithms: AlgorithmConfig,
    llm: LlmConfig,
    embedding: EmbeddingConfig,
    rag: RagConfig,
    datasets: DatasetsConfig,
    hadoop: HadoopConfig,
    spark: SparkConfig
)

/** Configuration loader.
  *
  * Precedence, lowest to highest:
  *   1. built-in defaults: classpath resource `scholarchain-defaults.conf`;
  *   2. the versioned file: classpath resource `scholarchain.conf`, which overrides the defaults
  *      and declares, per key, the optional environment override `key = ${?SCHOLARCHAIN_...}`;
  *   3. environment variables, supplied as a Map (the process environment by default). An
  *      environment variable replaces the value of the key that references it.
  *
  * Only variables named in the versioned file take effect. Process system properties are not
  * consulted. Secrets appear only as secret IDs (references to AWS Secrets Manager entries), never
  * as values. Required keys have no default: a missing one fails the load.
  */
object ConfigLoader {

  val DefaultsResource: String = "scholarchain-defaults.conf"
  val VersionedResource: String = "scholarchain.conf"
  val Root: String = "scholarchain"

  /** Only variables with this prefix are read. */
  val EnvPrefix: String = "SCHOLARCHAIN_"

  private val EnvName = "^[A-Za-z_][A-Za-z0-9_]*$"

  private def envConfig(env: Map[String, String]): Config = {
    var c = ConfigFactory.empty()
    env.foreach { case (k, v) =>
      if (k.startsWith(EnvPrefix) && k.matches(EnvName))
        c = c.withValue(k, ConfigValueFactory.fromAnyRef(v))
    }
    c
  }

  def classpathDefaults(): Config =
    ConfigFactory.parseResources(getClass.getClassLoader, DefaultsResource)

  def classpathVersioned(): Config =
    ConfigFactory.parseResources(getClass.getClassLoader, VersionedResource)

  /** Layers the three sources into a resolved Config (throws ConfigException on unresolved required
    * substitutions). The result holds only the `scholarchain` subtree: the injected environment
    * variables are used for substitution and then dropped, so no other variable (for example a
    * secret that happens to carry the prefix) appears in the returned Config.
    */
  def resolve(defaults: Config, versioned: Config, env: Map[String, String]): Config =
    // The environment is merged in as the lowest layer at the root, so that `${?VAR}` in the
    // versioned file finds it. (resolveWith cannot be used: Typesafe Config fails with "replace in
    // parent not possible" when an optional substitution overrides a default.)
    versioned
      .withFallback(defaults)
      .withFallback(envConfig(env))
      .resolve(ConfigResolveOptions.defaults().setUseSystemEnvironment(false))
      .withOnlyPath(Root)

  def load(env: Map[String, String]): Either[List[String], ScholarChainConfig] =
    load(classpathDefaults(), classpathVersioned(), env)

  def load(
      defaults: Config,
      versioned: Config,
      env: Map[String, String]
  ): Either[List[String], ScholarChainConfig] =
    try {
      val c = resolve(defaults, versioned, env)
      parse(c)
    } catch {
      case e: ConfigException => Left(List("configuration error: " + e.getMessage))
      case NonFatal(e)        => Left(List("configuration error: " + e.getMessage))
    }

  /** Loads from the process environment; throws IllegalStateException with every violation. */
  def loadFromProcessEnvironment(): ScholarChainConfig =
    load(sys.env) match {
      case Right(c) => c
      case Left(es) => throw new IllegalStateException(es.mkString("; "))
    }

  /** Hash of the resolved configuration for the run manifest: `sha256:` over sorted `path=value`
    * lines.
    */
  def configHash(resolved: Config): String = {
    val lines = ListBuffer.empty[String]
    val it = resolved.getConfig(Root).entrySet().iterator()
    while (it.hasNext) {
      val e = it.next()
      lines += (e.getKey + "=" + e.getValue.render(ConfigRenderOptions.concise()))
    }
    Hashing.contentHash(lines.toList.sorted(ByteOrder.ordering).mkString("\n"))
  }

  private def keys(c: Config, path: String): List[String] = {
    val buf = ListBuffer.empty[String]
    val it = c.getObject(path).keySet().iterator()
    while (it.hasNext) buf += it.next()
    buf.toList.sorted(ByteOrder.ordering)
  }

  private def opt(c: Config, path: String): Option[String] =
    if (c.hasPath(path)) Some(c.getString(path)) else None

  /** Only the words `true` and `false` (Typesafe's getBoolean also takes yes, no, on, off). */
  private def strictBoolean(c: Config, path: String): Boolean =
    c.getString(path) match {
      case "true"  => true
      case "false" => false
      case other   =>
        throw new IllegalArgumentException(path + " must be true or false, was '" + other + "'")
    }

  private def provider[T <: WireValue](e: WireEnum[T], c: Config, path: String): T = {
    val s = c.getString(path)
    e.fromWire(s)
      .getOrElse(
        throw new IllegalArgumentException(
          path + " must be one of " + e.values.map(_.wire).mkString(", ") + ", was " + s
        )
      )
  }

  /** Parses and validates a resolved Config (root key `scholarchain`). */
  def parse(resolved: Config): Either[List[String], ScholarChainConfig] =
    try {
      val c = resolved.getConfig(Root)
      val pre = c.getConfig("storage.prefixes")
      val windows = keys(c, "graph.windows").map { k =>
        k -> TimeWindow(
          c.getInt("graph.windows." + k + ".startYear"),
          c.getInt("graph.windows." + k + ".endYear")
        )
      }.toMap
      val caps = SourceType.values.flatMap { s =>
        val p = "datasets." + s.wire
        if (c.hasPath(p))
          List(s -> DatasetCap(c.getLong(p + ".maxRecords"), c.getLong(p + ".maxBytes")))
        else Nil
      }.toMap
      val cfg = ScholarChainConfig(
        configVersion = c.getInt("configVersion"),
        storage = StorageConfig(
          region = c.getString("storage.region"),
          buckets = BucketsConfig(
            c.getString("storage.buckets.raw"),
            c.getString("storage.buckets.curated"),
            c.getString("storage.buckets.graph"),
            c.getString("storage.buckets.rag"),
            c.getString("storage.buckets.artifacts"),
            c.getString("storage.buckets.logs"),
            c.getString("storage.buckets.reports")
          ),
          vectorBucket = c.getString("storage.vectorBucket"),
          vectorIndexes = VectorIndexesConfig(
            c.getString("storage.vectorIndexes.researcherProfile"),
            c.getString("storage.vectorIndexes.community"),
            c.getString("storage.vectorIndexes.paperAbstract"),
            c.getString("storage.vectorIndexes.path"),
            c.getString("storage.vectorIndexes.topicInstitution")
          ),
          tablePrefix = c.getString("storage.tablePrefix"),
          tables = TableNamesConfig(
            c.getString("storage.tables.runLedger"),
            c.getString("storage.tables.entityLinkCache"),
            c.getString("storage.tables.querySession"),
            c.getString("storage.tables.evidenceBundle"),
            c.getString("storage.tables.artifactRegistry")
          ),
          neptuneEndpoint = c.getString("storage.neptuneEndpoint"),
          neptunePort = c.getInt("storage.neptunePort"),
          neptuneLoadRoleArn = c.getString("storage.neptuneLoadRoleArn"),
          batch = BatchConfig(
            c.getInt("storage.batch.s3VectorsPut"),
            c.getInt("storage.batch.dynamoWrite"),
            c.getInt("storage.batch.getVectors")
          ),
          retry = RetryConfig(
            c.getInt("storage.retry.maxAttempts"),
            c.getLong("storage.retry.baseDelayMs"),
            c.getLong("storage.retry.maxDelayMs")
          ),
          neptune = NeptuneLoaderConfig(
            c.getString("storage.neptune.loaderParallelism"),
            c.getInt("storage.neptune.loadTimeoutSeconds"),
            c.getInt("storage.neptune.pollIntervalSeconds")
          ),
          prefixes = StoragePrefixes(
            pre.getString("raw"),
            pre.getString("hadoop"),
            pre.getString("resolved"),
            pre.getString("graph"),
            pre.getString("metrics"),
            pre.getString("evidence"),
            pre.getString("runs"),
            pre.getString("reports")
          ),
          load = LoadConfig(
            c.getInt("storage.load.verifySample"),
            c.getInt("storage.load.ledgerPageSize"),
            c.getInt("storage.load.entityLinkChunkSize"),
            c.getInt("storage.load.rejectListCap")
          )
        ),
        graph = GraphConfig(
          c.getString("graph.policyVersion"),
          c.getString("graph.metricVersion"),
          windows
        ),
        entityResolution = EntityResolutionConfig(
          c.getString("entityResolution.policyVersion"),
          c.getDouble("entityResolution.acceptThreshold"),
          c.getDouble("entityResolution.rejectThreshold"),
          c.getInt("entityResolution.maxAdjudicationsPerRun"),
          c.getString("entityResolution.promptVersion"),
          c.getInt("entityResolution.maxFamilyNameKeysPerIdGroup")
        ),
        algorithms = AlgorithmConfig(
          BridgeConfig(
            c.getInt("algorithms.bridge.topK"),
            c.getDouble("algorithms.bridge.minEdgeWeight"),
            c.getInt("algorithms.bridge.maxPathLength")
          ),
          CommunityConfig(
            c.getDouble("algorithms.community.resolution"),
            c.getInt("algorithms.community.maxIterations"),
            c.getLong("algorithms.community.randomSeed")
          )
        ),
        llm = LlmConfig(
          provider(LlmProvider, c, "llm.provider"),
          c.getString("llm.synthesisModelId"),
          c.getString("llm.adjudicationModel"),
          c.getString("llm.adjudicationEffort"),
          c.getInt("llm.maxOutputTokens"),
          c.getLong("llm.maxTokensPerRun"),
          c.getInt("llm.maxConcurrency"),
          opt(c, "llm.anthropicSecretId"),
          c.getString("llm.plannerEffort"),
          c.getString("llm.synthesisEffort"),
          c.getInt("llm.maxStructuredRetries"),
          c.getInt("llm.maxTokensPerQuery"),
          c.getInt("llm.runtimeMaxOutputTokens")
        ),
        embedding = EmbeddingConfig(
          provider(EmbeddingProvider, c, "embedding.provider"),
          c.getString("embedding.modelId"),
          c.getInt("embedding.dimension"),
          c.getString("embedding.dtype"),
          c.getInt("embedding.schemaVersion"),
          c.getInt("embedding.batchSize"),
          c.getInt("embedding.maxConcurrency"),
          c.getLong("embedding.maxTokensPerRun"),
          c.getInt("embedding.maxChunkTokens"),
          c.getInt("embedding.chunkOverlapTokens"),
          c.getInt("embedding.maxSupportEdges"),
          opt(c, "embedding.voyageSecretId"),
          c.getString("embedding.voyageEndpoint"),
          c.getInt("embedding.requestTimeoutSeconds"),
          c.getInt("embedding.maxConsecutiveFailures")
        ),
        rag = RagConfig(
          SemanticContextConfig(c.getInt("rag.semanticContext.maxChars")),
          RagLimitsConfig(
            c.getInt("rag.limits.maxCandidates"),
            c.getInt("rag.limits.maxResults"),
            c.getInt("rag.limits.graphTimeoutMs"),
            c.getInt("rag.limits.maxEvidenceItems"),
            c.getInt("rag.limits.maxContextChars"),
            c.getInt("rag.limits.maxOperations")
          ),
          RagRankingConfig(c.getString("rag.ranking.bridgeMetric")),
          RagRuntimeConfig(
            c.getInt("rag.runtime.maxQuestionChars"),
            c.getLong("rag.runtime.sessionTtlSeconds"),
            strictBoolean(c, "rag.runtime.restrictSemanticToRun")
          )
        ),
        datasets = DatasetsConfig(caps),
        hadoop = HadoopConfig(
          c.getInt("hadoop.maxTeamSize"),
          c.getInt("hadoop.maxBlockSize"),
          c.getInt("hadoop.numReducers"),
          opt(c, "hadoop.outputBase"),
          c.getInt("hadoop.dblpMaxRecordBytes"),
          c.getInt("hadoop.dblpMaxMarkupBytes"),
          c.getLong("hadoop.dblpLookBehindBytes"),
          c.getInt("hadoop.maxSideTableEntries"),
          c.getBoolean("hadoop.skipSameWorkPairs"),
          c.getBoolean("hadoop.skipSameSourcePairs")
        ),
        spark = SparkConfig(
          windows = keys(c, "spark.windows").map { k =>
            val p = ConfigUtil.joinPath("spark", "windows", k)
            k -> TimeWindow(c.getInt(p + ".startYear"), c.getInt(p + ".endYear"))
          }.toMap,
          windowInclusionRule = c.getString("spark.windowInclusionRule"),
          comparison = WindowComparison(
            c.getString("spark.comparison.baseline"),
            c.getString("spark.comparison.target")
          ),
          maxSemanticSummaries = c.getInt("spark.maxSemanticSummaries"),
          summarySplit = SummarySplit(
            c.getInt("spark.summarySplit.researcher"),
            c.getInt("spark.summarySplit.community"),
            c.getInt("spark.summarySplit.path"),
            c.getInt("spark.summarySplit.work"),
            c.getInt("spark.summarySplit.topicInstitution")
          ),
          benchmark = BenchmarkConfig(
            c.getInt("spark.benchmark.pairCount"),
            c.getInt("spark.benchmark.poolSize"),
            opt(c, "spark.benchmark.pairsFile")
          ),
          labelPropagationMaxSteps = c.getInt("spark.labelPropagation.maxSteps"),
          diameterSampleSize = c.getInt("spark.diameter.sampleSize"),
          diameterSeed = c.getLong("spark.diameter.seed"),
          diameterPercentile = c.getDouble("spark.diameter.percentile"),
          pathsMaxHops = c.getInt("spark.paths.maxHops"),
          summariesListSize = c.getInt("spark.summaries.listSize"),
          checkpointInterval = c.getInt("spark.checkpointInterval"),
          checkpointDir = c.getString("spark.checkpointDir"),
          supportingWorkIdsInline = c.getInt("spark.exports.supportingWorkIdsInline"),
          evidenceShards = c.getInt("spark.exports.evidenceShards")
        )
      )
      validate(cfg) match {
        case Nil  => Right(cfg)
        case errs => Left(errs)
      }
    } catch {
      case e: ConfigException => Left(List("configuration error: " + e.getMessage))
      case NonFatal(e)        => Left(List("configuration error: " + e.getMessage))
    }

  /** Semantic rules on a parsed configuration. */
  def validate(c: ScholarChainConfig): List[String] = {
    val s = c.storage
    Checks.all(
      if (SchemaVersions.SupportedConfig.contains(c.configVersion)) Nil
      else List("unsupported configVersion " + c.configVersion),
      Checks.nonEmpty("storage.region", s.region),
      Checks.nonEmpty("storage.buckets.raw", s.buckets.raw),
      Checks.nonEmpty("storage.buckets.curated", s.buckets.curated),
      Checks.nonEmpty("storage.buckets.graph", s.buckets.graph),
      Checks.nonEmpty("storage.buckets.rag", s.buckets.rag),
      Checks.nonEmpty("storage.buckets.artifacts", s.buckets.artifacts),
      Checks.nonEmpty("storage.buckets.logs", s.buckets.logs),
      Checks.nonEmpty("storage.buckets.reports", s.buckets.reports),
      Checks.nonEmpty("storage.vectorBucket", s.vectorBucket),
      Checks.nonEmpty("storage.vectorIndexes.researcherProfile", s.vectorIndexes.researcherProfile),
      Checks.nonEmpty("storage.vectorIndexes.community", s.vectorIndexes.community),
      Checks.nonEmpty("storage.vectorIndexes.paperAbstract", s.vectorIndexes.paperAbstract),
      Checks.nonEmpty("storage.vectorIndexes.path", s.vectorIndexes.path),
      Checks.nonEmpty("storage.vectorIndexes.topicInstitution", s.vectorIndexes.topicInstitution),
      Checks.nonEmpty("storage.tablePrefix", s.tablePrefix),
      Checks.nonEmpty("storage.tables.runLedger", s.tables.runLedger),
      Checks.nonEmpty("storage.tables.entityLinkCache", s.tables.entityLinkCache),
      Checks.nonEmpty("storage.tables.querySession", s.tables.querySession),
      Checks.nonEmpty("storage.tables.evidenceBundle", s.tables.evidenceBundle),
      Checks.nonEmpty("storage.tables.artifactRegistry", s.tables.artifactRegistry),
      Checks.nonEmpty("storage.neptuneEndpoint", s.neptuneEndpoint),
      Checks.nonEmpty("storage.neptuneLoadRoleArn", s.neptuneLoadRoleArn),
      Checks.positive("storage.neptunePort", s.neptunePort),
      if (s.batch.s3VectorsPut >= 1 && s.batch.s3VectorsPut <= StorageConfig.MaxS3VectorsPut) Nil
      else
        List(
          "storage.batch.s3VectorsPut must be between 1 and " + StorageConfig.MaxS3VectorsPut +
            ", was " + s.batch.s3VectorsPut
        ),
      if (s.batch.dynamoWrite >= 1 && s.batch.dynamoWrite <= StorageConfig.MaxDynamoWrite) Nil
      else
        List(
          "storage.batch.dynamoWrite must be between 1 and " + StorageConfig.MaxDynamoWrite +
            ", was " + s.batch.dynamoWrite
        ),
      if (s.batch.getVectors >= 1 && s.batch.getVectors <= StorageConfig.MaxGetVectors) Nil
      else
        List(
          "storage.batch.getVectors must be between 1 and " + StorageConfig.MaxGetVectors +
            ", was " + s.batch.getVectors
        ),
      Checks.positive("storage.load.verifySample", s.load.verifySample),
      if (s.load.ledgerPageSize >= 1 && s.load.ledgerPageSize <= StorageConfig.MaxLedgerPageSize)
        Nil
      else
        List(
          "storage.load.ledgerPageSize must be between 1 and " + StorageConfig.MaxLedgerPageSize +
            ", was " + s.load.ledgerPageSize
        ),
      if (
        s.load.entityLinkChunkSize >= 1 &&
        s.load.entityLinkChunkSize <= StorageConfig.MaxEntityLinkChunkSize
      ) Nil
      else
        List(
          "storage.load.entityLinkChunkSize must be between 1 and " +
            StorageConfig.MaxEntityLinkChunkSize + ", was " + s.load.entityLinkChunkSize
        ),
      Checks.positive("storage.load.rejectListCap", s.load.rejectListCap),
      Checks.positive("storage.retry.maxAttempts", s.retry.maxAttempts),
      if (s.retry.baseDelayMs >= 1L) Nil else List("storage.retry.baseDelayMs must be >= 1"),
      if (s.retry.maxDelayMs >= s.retry.baseDelayMs) Nil
      else List("storage.retry.maxDelayMs must be >= storage.retry.baseDelayMs"),
      if (StorageConfig.LoaderParallelism.contains(s.neptune.loaderParallelism)) Nil
      else
        List(
          "storage.neptune.loaderParallelism must be one of " +
            StorageConfig.LoaderParallelism.mkString(", ") + ", was " + s.neptune.loaderParallelism
        ),
      Checks.positive("storage.neptune.pollIntervalSeconds", s.neptune.pollIntervalSeconds),
      if (s.neptune.loadTimeoutSeconds >= s.neptune.pollIntervalSeconds) Nil
      else
        List("storage.neptune.loadTimeoutSeconds must be >= storage.neptune.pollIntervalSeconds"),
      Checks.nonEmpty("graph.policyVersion", c.graph.policyVersion),
      Checks.nonEmpty("graph.metricVersion", c.graph.metricVersion),
      if (c.graph.windows.isEmpty) List("graph.windows must define at least one window") else Nil,
      c.graph.windows.toList.sortBy(_._1).flatMap { case (k, w) =>
        Checks.nested("graph.windows." + k, w)
      },
      Checks.unit("entityResolution.acceptThreshold", c.entityResolution.acceptThreshold),
      Checks.unit("entityResolution.rejectThreshold", c.entityResolution.rejectThreshold),
      if (c.entityResolution.rejectThreshold < c.entityResolution.acceptThreshold) Nil
      else List("entityResolution.rejectThreshold must be below acceptThreshold"),
      Checks.nonNegative(
        "entityResolution.maxAdjudicationsPerRun",
        c.entityResolution.maxAdjudicationsPerRun
      ),
      Checks.nonEmpty("entityResolution.promptVersion", c.entityResolution.promptVersion),
      Checks.positive(
        "entityResolution.maxFamilyNameKeysPerIdGroup",
        c.entityResolution.maxFamilyNameKeysPerIdGroup
      ),
      Checks.positive("algorithms.bridge.topK", c.algorithms.bridge.topK),
      Checks
        .finiteNonNegative("algorithms.bridge.minEdgeWeight", c.algorithms.bridge.minEdgeWeight),
      Checks.positive("algorithms.bridge.maxPathLength", c.algorithms.bridge.maxPathLength),
      Checks.positive("algorithms.community.maxIterations", c.algorithms.community.maxIterations),
      Checks.nonEmpty("llm.synthesisModelId", c.llm.synthesisModelId),
      Checks.nonEmpty("llm.adjudicationModel", c.llm.adjudicationModel),
      if (LlmConfig.AllowedEfforts.contains(c.llm.adjudicationEffort)) Nil
      else
        List(
          "llm.adjudicationEffort must be one of " + LlmConfig.AllowedEfforts.mkString(", ") +
            ", was " + c.llm.adjudicationEffort
        ),
      if (LlmConfig.AllowedEfforts.contains(c.llm.plannerEffort)) Nil
      else
        List(
          "llm.plannerEffort must be one of " + LlmConfig.AllowedEfforts.mkString(", ") +
            ", was " + c.llm.plannerEffort
        ),
      if (LlmConfig.AllowedEfforts.contains(c.llm.synthesisEffort)) Nil
      else
        List(
          "llm.synthesisEffort must be one of " + LlmConfig.AllowedEfforts.mkString(", ") +
            ", was " + c.llm.synthesisEffort
        ),
      Checks.nonNegative("llm.maxStructuredRetries", c.llm.maxStructuredRetries),
      Checks.positive("llm.maxTokensPerQuery", c.llm.maxTokensPerQuery),
      Checks.positive("llm.runtimeMaxOutputTokens", c.llm.runtimeMaxOutputTokens),
      Checks.positive("llm.maxOutputTokens", c.llm.maxOutputTokens),
      Checks.positive("llm.maxConcurrency", c.llm.maxConcurrency),
      if (c.llm.maxTokensPerRun > 0) Nil else List("llm.maxTokensPerRun must be > 0"),
      if (c.llm.provider == LlmProvider.AnthropicLlm && c.llm.anthropicSecretId.isEmpty)
        List("llm.anthropicSecretId is required when llm.provider is anthropic")
      else Nil,
      Checks.nonEmpty("embedding.modelId", c.embedding.modelId),
      Checks.positive("embedding.dimension", c.embedding.dimension),
      Checks.positive("embedding.maxConcurrency", c.embedding.maxConcurrency),
      if (EmbeddingConfig.AllowedDtypes.contains(c.embedding.dtype)) Nil
      else
        List(
          "embedding.dtype must be one of " + EmbeddingConfig.AllowedDtypes.mkString(", ") +
            ", was " + c.embedding.dtype
        ),
      Checks.positive("embedding.schemaVersion", c.embedding.schemaVersion),
      if (c.embedding.batchSize >= 1 && c.embedding.batchSize <= EmbeddingConfig.MaxBatchSize) Nil
      else
        List(
          "embedding.batchSize must be between 1 and " + EmbeddingConfig.MaxBatchSize + ", was " +
            c.embedding.batchSize
        ),
      if (c.embedding.maxTokensPerRun > 0L) Nil else List("embedding.maxTokensPerRun must be > 0"),
      Checks.positive("embedding.maxChunkTokens", c.embedding.maxChunkTokens),
      Checks.positive("embedding.maxSupportEdges", c.embedding.maxSupportEdges),
      Checks.positive("embedding.requestTimeoutSeconds", c.embedding.requestTimeoutSeconds),
      Checks.positive("embedding.maxConsecutiveFailures", c.embedding.maxConsecutiveFailures),
      if (c.embedding.voyageEndpoint.startsWith("https://")) Nil
      else
        List(
          "embedding.voyageEndpoint must be non-empty and start with https://, was " +
            c.embedding.voyageEndpoint
        ),
      if (
        c.embedding.chunkOverlapTokens >= 0 &&
        c.embedding.chunkOverlapTokens < c.embedding.maxChunkTokens
      ) Nil
      else
        List(
          "embedding.chunkOverlapTokens must be >= 0 and below embedding.maxChunkTokens, was " +
            c.embedding.chunkOverlapTokens + " with maxChunkTokens " + c.embedding.maxChunkTokens
        ),
      Checks.positive("rag.semanticContext.maxChars", c.rag.semanticContext.maxChars),
      Checks.positive("rag.limits.maxCandidates", c.rag.limits.maxCandidates),
      Checks.positive("rag.limits.maxResults", c.rag.limits.maxResults),
      Checks.positive("rag.limits.graphTimeoutMs", c.rag.limits.graphTimeoutMs),
      Checks.positive("rag.limits.maxEvidenceItems", c.rag.limits.maxEvidenceItems),
      Checks.positive("rag.limits.maxContextChars", c.rag.limits.maxContextChars),
      Checks.positive("rag.limits.maxOperations", c.rag.limits.maxOperations),
      Checks.positive("rag.runtime.maxQuestionChars", c.rag.runtime.maxQuestionChars),
      if (c.rag.runtime.sessionTtlSeconds > 0L) Nil
      else
        List(
          "rag.runtime.sessionTtlSeconds must be positive, was " + c.rag.runtime.sessionTtlSeconds
        ),
      if (RagRankingConfig.AllowedBridgeMetrics.contains(c.rag.ranking.bridgeMetric)) Nil
      else
        List(
          "rag.ranking.bridgeMetric must be one of " +
            RagRankingConfig.AllowedBridgeMetrics.mkString(", ") + ", was " +
            c.rag.ranking.bridgeMetric
        ),
      if (
        c.embedding.provider == EmbeddingProvider.VoyageEmbedding && c.embedding.voyageSecretId.isEmpty
      )
        List("embedding.voyageSecretId is required when embedding.provider is voyage")
      else Nil,
      if (c.hadoop.maxTeamSize >= 2) Nil else List("hadoop.maxTeamSize must be >= 2"),
      if (c.hadoop.maxBlockSize >= 2) Nil else List("hadoop.maxBlockSize must be >= 2"),
      Checks.positive("hadoop.numReducers", c.hadoop.numReducers),
      Checks.positive("hadoop.dblpMaxRecordBytes", c.hadoop.dblpMaxRecordBytes),
      Checks.positive("hadoop.dblpMaxMarkupBytes", c.hadoop.dblpMaxMarkupBytes),
      if (c.hadoop.dblpLookBehindBytes >= 0L) Nil
      else List("hadoop.dblpLookBehindBytes must be >= 0"),
      if (c.hadoop.dblpLookBehindBytes > c.hadoop.dblpMaxMarkupBytes.toLong) Nil
      else
        List(
          "hadoop.dblpLookBehindBytes must be greater than hadoop.dblpMaxMarkupBytes, got " +
            c.hadoop.dblpLookBehindBytes + " and " + c.hadoop.dblpMaxMarkupBytes
        ),
      Checks.positive("hadoop.maxSideTableEntries", c.hadoop.maxSideTableEntries),
      c.hadoop.outputBase.toList.flatMap(b => Checks.nonEmpty("hadoop.outputBase", b)),
      validateSpark(c.spark),
      SourceType.values
        .filter(_ != SourceType.ScholarChain)
        .flatMap { st =>
          c.datasets.caps.get(st) match {
            case None      => List("datasets." + st.wire + " cap is missing")
            case Some(cap) =>
              (if (cap.maxRecords > 0) Nil
               else List("datasets." + st.wire + ".maxRecords must be > 0")) ++
                (if (cap.maxBytes > 0) Nil
                 else List("datasets." + st.wire + ".maxBytes must be > 0"))
          }
        }
    )
  }

  private def validateSpark(k: SparkConfig): List[String] = {
    val sp = k.summarySplit
    Checks.all(
      if (k.windows.isEmpty) List("spark.windows must define at least one window") else Nil,
      k.windows.toList.sortBy(_._1).flatMap { case (n, w) =>
        Checks.nested("spark.windows." + n, w)
      },
      if (SparkConfig.InclusionRules.contains(k.windowInclusionRule)) Nil
      else
        List(
          "spark.windowInclusionRule must be one of " + SparkConfig.InclusionRules.mkString(", ") +
            ", was " + k.windowInclusionRule
        ),
      List(k.comparison.baseline, k.comparison.target).flatMap { l =>
        if (k.windows.contains(l)) Nil
        else List("spark.comparison names window " + l + ", which is not in spark.windows")
      },
      if (k.comparison.baseline != k.comparison.target) Nil
      else List("spark.comparison.baseline and target must differ"),
      Checks.positive("spark.maxSemanticSummaries", k.maxSemanticSummaries),
      Checks.nonNegative("spark.summarySplit.researcher", sp.researcher),
      Checks.nonNegative("spark.summarySplit.community", sp.community),
      Checks.nonNegative("spark.summarySplit.path", sp.path),
      Checks.nonNegative("spark.summarySplit.work", sp.work),
      Checks.nonNegative("spark.summarySplit.topicInstitution", sp.topicInstitution),
      Checks.positive("spark.exports.supportingWorkIdsInline", k.supportingWorkIdsInline),
      Checks.positive("spark.exports.evidenceShards", k.evidenceShards),
      if (sp.total <= k.maxSemanticSummaries.toLong) Nil
      else
        List(
          "spark.summarySplit sums to " + sp.total + ", above spark.maxSemanticSummaries " +
            k.maxSemanticSummaries
        ),
      Checks.positive("spark.benchmark.pairCount", k.benchmark.pairCount),
      k.benchmark.pairsFile.toList.flatMap(f => Checks.nonEmpty("spark.benchmark.pairsFile", f)),
      Checks.positive("spark.labelPropagation.maxSteps", k.labelPropagationMaxSteps),
      Checks.positive("spark.diameter.sampleSize", k.diameterSampleSize),
      if (k.diameterPercentile > 0.0 && k.diameterPercentile <= 1.0) Nil
      else List("spark.diameter.percentile must satisfy 0 < p <= 1, was " + k.diameterPercentile),
      Checks.positive("spark.paths.maxHops", k.pathsMaxHops),
      Checks.positive("spark.summaries.listSize", k.summariesListSize),
      Checks.positive("spark.checkpointInterval", k.checkpointInterval),
      if (k.benchmark.poolSize >= 2) Nil
      else List("spark.benchmark.poolSize must be at least 2, was " + k.benchmark.poolSize),
      if (k.benchmark.poolSize < 2) Nil
      else {
        val pool = k.benchmark.poolSize.toLong
        val pairs = pool * (pool - 1L) / 2L
        if (pairs >= k.benchmark.pairCount.toLong) Nil
        else
          List(
            "spark.benchmark.poolSize " + pool + " allows only " + pairs +
              " distinct pairs, below spark.benchmark.pairCount " + k.benchmark.pairCount
          )
      },
      Checks.nonEmpty("spark.checkpointDir", k.checkpointDir)
    )
  }
}
