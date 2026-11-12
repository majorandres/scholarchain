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
    maxAdjudicationsPerRun: Int
)

final case class BridgeConfig(topK: Int, minEdgeWeight: Double, maxPathLength: Int)
final case class CommunityConfig(resolution: Double, maxIterations: Int, randomSeed: Long)
final case class AlgorithmConfig(bridge: BridgeConfig, community: CommunityConfig)

final case class LlmConfig(
    provider: LlmProvider,
    synthesisModelId: String,
    adjudicationModelId: String,
    maxOutputTokens: Int,
    maxTokensPerRun: Long,
    maxConcurrency: Int,
    anthropicSecretId: Option[String]
)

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

final case class ScholarChainConfig(
    configVersion: Int,
    storage: StorageConfig,
    graph: GraphConfig,
    entityResolution: EntityResolutionConfig,
    algorithms: AlgorithmConfig,
    llm: LlmConfig,
    embedding: EmbeddingConfig,
    datasets: DatasetsConfig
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
          c.getInt("entityResolution.maxAdjudicationsPerRun")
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
          c.getString("llm.adjudicationModelId"),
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
        datasets = DatasetsConfig(caps)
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
      Checks.positive("algorithms.bridge.topK", c.algorithms.bridge.topK),
      Checks
        .finiteNonNegative("algorithms.bridge.minEdgeWeight", c.algorithms.bridge.minEdgeWeight),
      Checks.positive("algorithms.bridge.maxPathLength", c.algorithms.bridge.maxPathLength),
      Checks.positive("algorithms.community.maxIterations", c.algorithms.community.maxIterations),
      Checks.nonEmpty("llm.synthesisModelId", c.llm.synthesisModelId),
      Checks.nonEmpty("llm.adjudicationModelId", c.llm.adjudicationModelId),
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
