package org.scholarchain.core

import com.typesafe.config.{
  Config,
  ConfigException,
  ConfigFactory,
  ConfigRenderOptions,
  ConfigResolveOptions,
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
    runs: String
)

final case class StorageConfig(
    region: String,
    dataBucket: String,
    vectorBucket: String,
    vectorIndex: String,
    neptuneEndpoint: String,
    neptunePort: Int,
    dynamoTable: String,
    prefixes: StoragePrefixes
)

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

final case class BridgeConfig(topK: Int, minEdgeWeight: Double, maxPathLength: Int)
final case class CommunityConfig(resolution: Double, maxIterations: Int, randomSeed: Long)
final case class AlgorithmConfig(bridge: BridgeConfig, community: CommunityConfig)

final case class LlmConfig(
    provider: LlmProvider,
    synthesisModelId: String,
    adjudicationModel: String,
    adjudicationEffort: String,
    maxOutputTokens: Int,
    maxTokensPerRun: Long,
    maxConcurrency: Int,
    anthropicSecretId: Option[String]
)

object LlmConfig {

  /** Allowed values of `llm.adjudicationEffort` (the Anthropic `output_config.effort` levels used
    * for adjudication, E9). Lower effort is cheaper; the default is `low`.
    */
  val AllowedEfforts: List[String] = List("low", "medium", "high")
}

final case class EmbeddingConfig(
    provider: EmbeddingProvider,
    modelId: String,
    dimension: Int,
    maxConcurrency: Int,
    voyageSecretId: Option[String]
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
      "s3://" + s.dataBucket + "/" + s.prefixes.hadoop.stripPrefix("/")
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

final case class ScholarChainConfig(
    configVersion: Int,
    storage: StorageConfig,
    graph: GraphConfig,
    entityResolution: EntityResolutionConfig,
    algorithms: AlgorithmConfig,
    llm: LlmConfig,
    embedding: EmbeddingConfig,
    datasets: DatasetsConfig,
    hadoop: HadoopConfig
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
          dataBucket = c.getString("storage.dataBucket"),
          vectorBucket = c.getString("storage.vectorBucket"),
          vectorIndex = c.getString("storage.vectorIndex"),
          neptuneEndpoint = c.getString("storage.neptuneEndpoint"),
          neptunePort = c.getInt("storage.neptunePort"),
          dynamoTable = c.getString("storage.dynamoTable"),
          prefixes = StoragePrefixes(
            pre.getString("raw"),
            pre.getString("hadoop"),
            pre.getString("resolved"),
            pre.getString("graph"),
            pre.getString("metrics"),
            pre.getString("evidence"),
            pre.getString("runs")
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
          opt(c, "llm.anthropicSecretId")
        ),
        embedding = EmbeddingConfig(
          provider(EmbeddingProvider, c, "embedding.provider"),
          c.getString("embedding.modelId"),
          c.getInt("embedding.dimension"),
          c.getInt("embedding.maxConcurrency"),
          opt(c, "embedding.voyageSecretId")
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
      Checks.nonEmpty("storage.dataBucket", s.dataBucket),
      Checks.nonEmpty("storage.vectorBucket", s.vectorBucket),
      Checks.nonEmpty("storage.vectorIndex", s.vectorIndex),
      Checks.nonEmpty("storage.neptuneEndpoint", s.neptuneEndpoint),
      Checks.nonEmpty("storage.dynamoTable", s.dynamoTable),
      Checks.positive("storage.neptunePort", s.neptunePort),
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
      Checks.positive("llm.maxOutputTokens", c.llm.maxOutputTokens),
      Checks.positive("llm.maxConcurrency", c.llm.maxConcurrency),
      if (c.llm.maxTokensPerRun > 0) Nil else List("llm.maxTokensPerRun must be > 0"),
      if (c.llm.provider == LlmProvider.AnthropicLlm && c.llm.anthropicSecretId.isEmpty)
        List("llm.anthropicSecretId is required when llm.provider is anthropic")
      else Nil,
      Checks.nonEmpty("embedding.modelId", c.embedding.modelId),
      Checks.positive("embedding.dimension", c.embedding.dimension),
      Checks.positive("embedding.maxConcurrency", c.embedding.maxConcurrency),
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
}
