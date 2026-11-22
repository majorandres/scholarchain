package org.scholarchain.services

import org.scholarchain.core.{EmbeddingProvider, LlmProvider, ScholarChainConfig}
import org.scholarchain.rag.{
  AnthropicLlm,
  BedrockLlm,
  BenchmarkWorld,
  LlmFailure,
  LlmPort,
  LlmReply,
  LlmRequest,
  LocalWiring,
  Readiness,
  RecordedCall,
  Recording,
  ReplayLlm,
  SemanticRetrieval,
  VoyageEmbeddingPort
}
import org.scholarchain.storage.{
  BackedVectorStore,
  CypherGraphReader,
  CypherTemplates,
  EmbeddingPort,
  EvidenceBundles,
  GraphReader,
  QuerySessions,
  RetryPolicy,
  Sleeper,
  TableEvidenceBundles,
  TableQuerySessions,
  TableSchemas,
  VectorIndexNames,
  VectorStore,
  VectorValidator
}
import org.scholarchain.storage.aws.{
  AwsClients,
  DynamoItemTable,
  NeptuneCypherExecutor,
  S3ObjectStore,
  S3VectorsStore
}
import org.scholarchain.storage.fake.{
  FileGraph,
  FileItemTable,
  FileObjectStore,
  FileVectorBackend,
  InMemoryItemTable,
  UriFileSource
}

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

/** The stores and the model behind the service: the one place the three store modes differ
  * (`fixture`, `file`, `aws`). The service wraps every port in a guard (breaker, retry, timeout)
  * and builds the `rag` runtime over the guarded ports, so the modes share all service code.
  *
  * `substituteLlm` is true only for a model that is not a real provider (a replay or a fake). Key
  * checks of `/readyz` are skipped for it and for nothing else; [[ServiceApp]] refuses to start a
  * substitute model unless `auth.mode` is `local` on a loopback address, so the checks cannot be
  * switched off in `gateway` mode.
  */
trait Backends {
  def mode: String
  def reader: GraphReader
  def sessions: QuerySessions
  def bundles: EvidenceBundles
  def llm: LlmPort
  def substituteLlm: Boolean

  /** The semantic stage, with its vector store passed through `wrap` (the vectors guard). */
  def semantic(cfg: ScholarChainConfig, wrap: VectorStore => VectorStore): SemanticRetrieval
}

/** A configuration that cannot start the service. `main` prints the message and exits non-zero. */
final class StartupRefused(message: String) extends RuntimeException(message, null, false, false)

/** The benchmark world on in-memory fakes: the graph and vectors of `benchmark-v1` and in-memory
  * item tables for jobs, idempotency records, audit records and evidence items. For tests and the
  * local smoke run. No file is written and nothing reaches the network.
  */
final class FixtureBackends(
    world: BenchmarkWorld.World,
    val llm: LlmPort,
    clock: Clock,
    val substituteLlm: Boolean = true
) extends Backends {
  val mode: String = "fixture"
  val reader: GraphReader = world.graph
  val sessions: QuerySessions =
    new TableQuerySessions(
      new InMemoryItemTable(TableSchemas.QuerySession, 25),
      () => clock.instant()
    )
  val bundles: EvidenceBundles =
    new TableEvidenceBundles(
      new InMemoryItemTable(TableSchemas.EvidenceBundle, 25),
      () => clock.instant()
    )

  def semantic(cfg: ScholarChainConfig, wrap: VectorStore => VectorStore): SemanticRetrieval =
    new SemanticRetrieval(
      Some(world.embedder),
      Some(wrap(world.vectors)),
      Some(world.objects),
      cfg,
      restrictToRun = false
    )
}

object FixtureBackends {

  /** The recording asked again from the start whenever it has no further reply for a request, so a
    * recorded question can be asked more than once in a long-running local service. It still
    * answers only requests the recording holds.
    */
  final class RecycledReplayLlm(calls: List[RecordedCall]) extends LlmPort {
    private var current = new ReplayLlm(calls)
    def complete(request: LlmRequest): Either[LlmFailure, LlmReply] = synchronized {
      current.complete(request) match {
        case Left(LlmFailure.ReplayRefused(why)) if why.contains("no further reply") =>
          current = new ReplayLlm(calls)
          current.complete(request)
        case other => other
      }
    }
  }

  def replayCalls(root: Path): List[RecordedCall] =
    Recording
      .parse(
        new String(
          Files.readAllBytes(root.resolve(BenchmarkWorld.RecordingFile)),
          StandardCharsets.UTF_8
        ).linesIterator
      )
      ._2

  /** The benchmark world under `root` (the repository) with the recording as the model. */
  def load(cfg: ScholarChainConfig, root: Path, clock: Clock): FixtureBackends =
    new FixtureBackends(
      BenchmarkWorld.load(root, cfg),
      new RecycledReplayLlm(replayCalls(root)),
      clock
    )
}

/** File-backed stores (`LocalWiring`'s layout): the graph under `<graphDir>/graph` and `objects`,
  * the vectors under `<vectorsDir>`, and the jobs, idempotency records and audit records as item
  * tables under `<auditDir>/tables`. Only `auditDir` is written. The model and the embedder are
  * real, so key checks apply.
  */
final class FileBackends(
    cfg: ScholarChainConfig,
    val llm: LlmPort,
    embedder: Option[EmbeddingPort],
    graphDir: Path,
    vectorsDir: Path,
    auditDir: Path,
    clock: Clock
) extends Backends {
  val mode: String = "file"
  val substituteLlm: Boolean = false

  LocalWiring
    .layoutProblems(graphDir, vectorsDir)
    .headOption
    .foreach(m => throw new StartupRefused(m))

  private val graph = FileGraph.open(
    graphDir,
    cfg.algorithms.bridge.maxPathLength,
    new UriFileSource(new FileObjectStore(graphDir.resolve("objects"))),
    cfg.spark.windows
  ) // no graph timeout: a local scan of a large export is not Neptune (Phase 9, D18)
  val reader: GraphReader = graph.reader

  private val vectors: VectorStore = {
    val ix = cfg.storage.vectorIndexes
    new BackedVectorStore(
      new FileVectorBackend(vectorsDir),
      VectorIndexNames.all(ix),
      new VectorValidator(cfg.embedding.dimension),
      cfg.storage.batch.s3VectorsPut,
      cfg.storage.batch.getVectors,
      AwsBackends.storageRetry(cfg),
      _ => false
    )
  }
  private val textObjects = new FileObjectStore(vectorsDir.resolve("objects"))

  private val tables = {
    Files.createDirectories(auditDir.resolve("tables"))
    auditDir.resolve("tables")
  }
  val sessions: QuerySessions = new TableQuerySessions(
    FileItemTable.open(TableSchemas.QuerySession, cfg.storage.batch.dynamoWrite, tables),
    () => clock.instant()
  )
  val bundles: EvidenceBundles = new TableEvidenceBundles(
    FileItemTable.open(TableSchemas.EvidenceBundle, cfg.storage.batch.dynamoWrite, tables),
    () => clock.instant()
  )

  def semantic(c: ScholarChainConfig, wrap: VectorStore => VectorStore): SemanticRetrieval =
    SemanticRetrieval.forRuntime(c, embedder, Some(wrap(vectors)), Some(textObjects))
}

/** The AWS adapters (the ECS deployment). Construction builds SDK clients and makes no AWS call:
  * the credentials are the task role's, resolved on the first call. Each client carries the timeout
  * of its downstream: tables `services.downstream.tablesTimeoutMs`, S3 and S3 Vectors
  * `vectorsTimeoutMs`, Neptune `rag.limits.graphTimeoutMs` (in the adapter), the model
  * `llmTimeoutMs`. Region, endpoint, table, bucket and index names all come from configuration.
  *
  * The model and the embedder are built from `env` only when their key variable is set (the value
  * is passed to the client and never logged or returned). When it is not set, the stand-in fails
  * every call, and `/readyz` already reports the missing variable by name.
  */
final class AwsBackends(cfg: ScholarChainConfig, env: Map[String, String], clock: Clock)
    extends Backends {
  val mode: String = "aws"
  val substituteLlm: Boolean = false

  private val s = cfg.storage
  private val sv = cfg.services
  val storageRetry: RetryPolicy = AwsBackends.storageRetry(cfg)
  private val retry = storageRetry

  private val dynamo = AwsClients.dynamoDb(s.region, Some(sv.downstream.tablesTimeoutMs.toLong))
  val sessions: QuerySessions = new TableQuerySessions(
    new DynamoItemTable(
      dynamo,
      s.querySessionTable,
      TableSchemas.QuerySession,
      s.batch.dynamoWrite,
      retry
    ),
    () => clock.instant()
  )
  val bundles: EvidenceBundles = new TableEvidenceBundles(
    new DynamoItemTable(
      dynamo,
      s.evidenceBundleTable,
      TableSchemas.EvidenceBundle,
      s.batch.dynamoWrite,
      retry
    ),
    () => clock.instant()
  )

  val reader: GraphReader = new CypherGraphReader(
    new NeptuneCypherExecutor(
      AwsClients.neptuneData(s.region, s.neptuneEndpoint, s.neptunePort),
      retry,
      cfg.rag.limits.graphTimeoutMs.toLong
    ),
    new CypherTemplates(cfg.algorithms.bridge.maxPathLength, cfg.spark.windows)
  )

  private val textObjects =
    new S3ObjectStore(AwsClients.s3(s.region, Some(sv.downstream.vectorsTimeoutMs.toLong)), retry)
  private val vectors: VectorStore =
    S3VectorsStore
      .create(
        cfg,
        AwsClients.s3Vectors(s.region, Some(sv.downstream.vectorsTimeoutMs.toLong)),
        retry
      )
      ._1

  private val embedder: Option[EmbeddingPort] = Providers.embedder(cfg, env)

  val llm: LlmPort = Providers.llm(cfg, env)

  def semantic(c: ScholarChainConfig, wrap: VectorStore => VectorStore): SemanticRetrieval =
    SemanticRetrieval.forRuntime(c, embedder, Some(wrap(vectors)), Some(textObjects))
}

object AwsBackends {

  /** The policy the storage adapters of the service run with: one attempt. The services guard
    * (`services.retry.*`) is the only retry layer of the runtime: it retries idempotent reads only,
    * and only within the route's deadline (S12, D-1). `storage.retry.*` stays the policy of the
    * batch loaders, which do not go through this class.
    */
  def storageRetry(cfg: ScholarChainConfig, sleeper: Sleeper = Sleeper.Real): RetryPolicy =
    RetryPolicy(cfg.storage.retry.copy(maxAttempts = 1), sleeper)
}

/** The real providers, built from the configuration and the environment. A key is passed to the
  * client and is never logged or returned. A provider whose key variable is not set gets a stand-in
  * that fails every call (the model) or no embedder, and `/readyz` reports the variable by name.
  */
object Providers {

  /** Stands in for a model whose key is not set: every call fails, naming nothing. */
  object NoModel extends LlmPort {
    def complete(request: LlmRequest): Either[LlmFailure, LlmReply] =
      Left(LlmFailure.Api(None, "ProviderNotConfigured"))
  }

  def llm(cfg: ScholarChainConfig, env: Map[String, String]): LlmPort = {
    val timeout =
      Some(java.time.Duration.ofMillis(cfg.services.downstream.llmTimeoutMs.toLong))
    cfg.llm.provider match {
      case LlmProvider.BedrockLlm   => BedrockLlm.port(cfg.storage.region, timeout)
      case LlmProvider.AnthropicLlm =>
        AnthropicLlm.fromEnvironment(env, timeout).getOrElse(NoModel)
    }
  }

  def embedder(cfg: ScholarChainConfig, env: Map[String, String]): Option[EmbeddingPort] =
    if (
      cfg.embedding.provider == EmbeddingProvider.VoyageEmbedding &&
      Readiness.isSet(env, Readiness.VoyageKey)
    ) Some(VoyageEmbeddingPort(cfg, env(Readiness.VoyageKey)))
    else None
}
