package org.scholarchain.services

import org.scholarchain.core.{ConfigLoader, ScholarChainConfig}
import org.scholarchain.rag.{
  BenchmarkWorld,
  LlmFailure,
  LlmPort,
  LlmReply,
  LlmRequest,
  RecordedCall
}
import org.scholarchain.storage.{EvidenceBundles, GraphReader, QuerySessions, VectorStore}

import java.lang.reflect.{InvocationHandler, InvocationTargetException, Method, Proxy}
import java.net.{URI, URLEncoder}
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.util.concurrent.{ConcurrentLinkedQueue, CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.{AtomicInteger, AtomicLong}
import scala.jdk.CollectionConverters.*

/** A clock the test moves by hand: breaker and job-staleness tests are deterministic. */
final class ManualClock(start: Long = 1700000000000L) extends Clock {
  private val now = new AtomicLong(start)
  def nowMillis(): Long = now.get()
  def advance(ms: Long): Unit = { now.addAndGet(ms); () }
}

/** Collects every log line. */
final class CapturingLog extends LogSink {
  private val queue = new ConcurrentLinkedQueue[String]()
  def info(line: String): Unit = { queue.add(line); () }
  def warn(line: String): Unit = { queue.add(line); () }
  def lines: List[String] = queue.asScala.toList
}

/** A switch on one downstream of the fixture: a delay, a failure, a call counter. */
final class Fault {
  @volatile var delayMs: Long = 0L
  @volatile var failure: Option[() => Throwable] = None
  @volatile var only: String => Boolean = _ => true
  val calls = new AtomicInteger(0)

  def hit(method: String): Unit =
    if (only(method)) {
      calls.incrementAndGet()
      if (delayMs > 0) Thread.sleep(delayMs)
      failure.foreach { f =>
        val t = f()
        if (t != null) throw t
      }
    }

  /** Fails the next `n` calls, then works. */
  def failFirst(n: Int, error: () => Throwable): Unit = {
    val left = new AtomicInteger(n)
    failure = Some(() => if (left.getAndDecrement() > 0) error() else null)
  }

  def clear(): Unit = {
    delayMs = 0L
    failure = None
  }
}

object Fault {
  def proxy[T](iface: Class[T], target: T, fault: Fault): T = {
    val handler = new InvocationHandler {
      def invoke(p: Object, m: Method, args: Array[Object]): Object = {
        if (m.getName == "toString" && m.getParameterCount == 0) "Faulty"
        else if (m.getName == "hashCode" && m.getParameterCount == 0)
          Integer.valueOf(System.identityHashCode(p))
        else if (m.getName == "equals" && m.getParameterCount == 1)
          java.lang.Boolean.valueOf(p eq args(0))
        else {
          fault.hit(m.getName)
          val a: Array[Object] = if (args == null) Array.empty[Object] else args
          try m.invoke(target, a*)
          catch { case e: InvocationTargetException => throw e.getCause }
        }
      }
    }
    Proxy.newProxyInstance(iface.getClassLoader, Array[Class[?]](iface), handler).asInstanceOf[T]
  }
}

/** The fixture with a [[Fault]] in front of the graph, the session table and the bundle table. */
final class FaultyBackends(inner: Backends) extends Backends {
  val graphFault = new Fault
  val sessionsFault = new Fault
  val bundlesFault = new Fault
  def mode: String = inner.mode
  def llm: LlmPort = inner.llm
  def substituteLlm: Boolean = inner.substituteLlm
  val reader: GraphReader = Fault.proxy(classOf[GraphReader], inner.reader, graphFault)
  val sessions: QuerySessions = Fault.proxy(classOf[QuerySessions], inner.sessions, sessionsFault)
  val bundles: EvidenceBundles = Fault.proxy(classOf[EvidenceBundles], inner.bundles, bundlesFault)
  def semantic(
      cfg: org.scholarchain.core.ScholarChainConfig,
      wrap: VectorStore => VectorStore
  ) = inner.semantic(cfg, wrap)
}

/** The same stores under another mode name and another model kind: how a test runs the key checks
  * in `gateway` mode, where a substitute model is refused.
  */
final class Retagged(inner: Backends, val mode: String, val substituteLlm: Boolean)
    extends Backends {
  def reader: GraphReader = inner.reader
  def sessions: QuerySessions = inner.sessions
  def bundles: EvidenceBundles = inner.bundles
  def llm: LlmPort = inner.llm
  def semantic(
      cfg: org.scholarchain.core.ScholarChainConfig,
      wrap: VectorStore => VectorStore
  ) = inner.semantic(cfg, wrap)
}

/** A model that can be held, to show a job keeps running when the caller stops waiting. */
final class ControlledLlm(inner: LlmPort) extends LlmPort {
  val calls = new AtomicInteger(0)
  @volatile var gate: Option[CountDownLatch] = None
  def complete(request: LlmRequest): Either[LlmFailure, LlmReply] = {
    calls.incrementAndGet()
    gate.foreach(_.await(60, TimeUnit.SECONDS))
    inner.complete(request)
  }
}

final case class Resp(status: Int, text: String, raw: java.net.http.HttpHeaders) {
  def header(name: String): Option[String] = {
    val o = raw.firstValue(name)
    if (o.isPresent) Some(o.get) else None
  }
  def json: ujson.Value = ujson.read(text)
  def error: ujson.Value = json("error")
  def code: String = error("code").str
  def headerLines: List[String] =
    raw.map().asScala.toList.flatMap { case (k, vs) => vs.asScala.map(k + ": " + _) }
}

object TestKit {

  val root: Path = BenchmarkWorld.repoRoot()
  val promptsRoot: Path = root.resolve("prompts")

  /** Placeholder names for every required setting, as the rag tests use them, with the default
    * embedding dimension (the recorded fixture vectors have it). The service settings are the
    * defaults with the loopback bind address and `local` authentication, so a test opts in to
    * `gateway`.
    */
  val baseEnv: Map[String, String] = Map(
    "SCHOLARCHAIN_AWS_REGION" -> "test-region-1",
    "SCHOLARCHAIN_BUCKET_RAW" -> "test-raw-bucket",
    "SCHOLARCHAIN_BUCKET_CURATED" -> "test-curated-bucket",
    "SCHOLARCHAIN_BUCKET_GRAPH" -> "test-graph-bucket",
    "SCHOLARCHAIN_BUCKET_RAG" -> "test-rag-bucket",
    "SCHOLARCHAIN_BUCKET_ARTIFACTS" -> "test-artifacts-bucket",
    "SCHOLARCHAIN_BUCKET_LOGS" -> "test-logs-bucket",
    "SCHOLARCHAIN_BUCKET_REPORTS" -> "test-reports-bucket",
    "SCHOLARCHAIN_VECTOR_BUCKET" -> "test-vector-bucket",
    "SCHOLARCHAIN_TABLE_PREFIX" -> "test-prefix",
    "SCHOLARCHAIN_NEPTUNE_ENDPOINT" -> "neptune.test.invalid",
    "SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN" -> "arn:aws:iam::000000000000:role/test-load-role",
    "SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID" -> "test-synthesis-model",
    "SCHOLARCHAIN_ANTHROPIC_SECRET_ID" -> "test/anthropic-secret-id",
    "SCHOLARCHAIN_VOYAGE_SECRET_ID" -> "test/voyage-secret-id",
    "SCHOLARCHAIN_SERVICES_AUTH_MODE" -> "local",
    "SCHOLARCHAIN_SERVICES_HTTP_BIND_ADDRESS" -> "127.0.0.1",
    // short downstream and route timeouts keep the timeout tests fast; every rule still holds
    "SCHOLARCHAIN_RAG_LIMITS_GRAPH_TIMEOUT_MS" -> "100",
    "SCHOLARCHAIN_SERVICES_GRAPH_TIMEOUT_MS" -> "400",
    "SCHOLARCHAIN_SERVICES_DOWNSTREAM_TABLES_TIMEOUT_MS" -> "200",
    "SCHOLARCHAIN_SERVICES_EVIDENCE_TIMEOUT_MS" -> "400",
    "SCHOLARCHAIN_SERVICES_RETRY_BASE_DELAY_MS" -> "1",
    "SCHOLARCHAIN_SERVICES_RETRY_MAX_DELAY_MS" -> "5",
    "SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS" -> "20000"
  )

  def cfg(extra: Map[String, String] = Map.empty): ScholarChainConfig =
    ConfigLoader.load(baseEnv ++ extra) match {
      case Right(c) => c
      case Left(es) => throw new IllegalStateException(es.mkString("; "))
    }

  lazy val world: BenchmarkWorld.World = BenchmarkWorld.load(root, cfg())
  lazy val calls: List[RecordedCall] = FixtureBackends.replayCalls(root)

  /** The recording, asked again from the start when a recorded reply was already served, so one
    * test can ask a recorded question twice. A question that was never recorded is still refused.
    */
  def replay(): LlmPort = new FixtureBackends.RecycledReplayLlm(calls)

  /** The recorded questions of benchmark-v1 that the tests ask. */
  object Q {
    val CoauthorBreadth = "Which researchers have the most distinct coauthors overall?" // b01
    val ByYear = "Who had the most distinct coauthors in 2023?" // b02
    val DirectCoauthors = "Who are Alice Archer's direct coauthors?" // b09
    val Path = "How are Alice Archer and Bob Baker connected through their papers?" // b11
    val Ambiguous = "Who does Wei Wang coauthor with?" // b40
    val NotFound = "Who are Zed Nonexistent's coauthors?" // b48
  }

  /** A researcher of the fixture graph with three coauthors in window `all`. */
  val Researcher = "dblp:homepages/r/R03"

  def enc(id: String): String = URLEncoder.encode(id, StandardCharsets.UTF_8)

  def json(fields: (String, ujson.Value)*): String = ujson.write(ujson.Obj.from(fields.toList))

  def query(question: String, mode: String = "sync", extra: (String, ujson.Value)*): String =
    json((List[(String, ujson.Value)]("question" -> question, "mode" -> mode) ++ extra)*)
}

/** A running service on an ephemeral port of 127.0.0.1, with captured log lines. */
final class Harness(val app: ServiceApp, val api: ApiServer, val log: CapturingLog)
    extends AutoCloseable {
  val base: String = "http://127.0.0.1:" + api.boundPort
  private val client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()

  private def send(b: HttpRequest.Builder, headers: Seq[(String, String)]): Resp = {
    headers.foreach { case (k, v) => b.header(k, v) }
    val r = client.send(b.build(), HttpResponse.BodyHandlers.ofByteArray())
    Resp(r.statusCode(), new String(r.body(), StandardCharsets.UTF_8), r.headers())
  }

  def get(path: String, headers: (String, String)*): Resp =
    send(HttpRequest.newBuilder(URI.create(base + path)).GET(), headers)

  def post(path: String, body: String, headers: (String, String)*): Resp =
    send(
      HttpRequest
        .newBuilder(URI.create(base + path))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(body)),
      headers
    )

  def postBytes(path: String, body: Array[Byte], headers: (String, String)*): Resp =
    send(
      HttpRequest
        .newBuilder(URI.create(base + path))
        .POST(HttpRequest.BodyPublishers.ofByteArray(body)),
      headers
    )

  def delete(path: String, headers: (String, String)*): Resp =
    send(HttpRequest.newBuilder(URI.create(base + path)).DELETE(), headers)

  def close(): Unit = api.stop()
}

object Harness {

  def start(
      env: Map[String, String] = Map.empty,
      llm: LlmPort = TestKit.replay(),
      groups: Set[Group] = Group.all.toSet,
      clock: Clock = SystemClock,
      prompts: Option[Path] = Some(TestKit.promptsRoot),
      appEnv: Map[String, String] = Map.empty,
      backends: Option[Clock => Backends] = None
  ): Harness = {
    val cfg = TestKit.cfg(env)
    val log = new CapturingLog
    val b: Backends =
      backends.map(_(clock)).getOrElse(new FixtureBackends(TestKit.world, llm, clock))
    val app = new ServiceApp(cfg, b, groups, appEnv, prompts, clock, log)
    val server = new ApiServer(app, cfg.services.http.bindAddress, 0).start()
    new Harness(app, server, log)
  }

  /** Starts a service, runs `f` against it and stops it. */
  def run[T](
      env: Map[String, String] = Map.empty,
      llm: LlmPort = TestKit.replay(),
      groups: Set[Group] = Group.all.toSet,
      clock: Clock = SystemClock,
      prompts: Option[Path] = Some(TestKit.promptsRoot),
      appEnv: Map[String, String] = Map.empty,
      backends: Option[Clock => Backends] = None
  )(f: Harness => T): T = {
    val h = start(env, llm, groups, clock, prompts, appEnv, backends)
    try f(h)
    finally h.close()
  }

  /** Polls `cond` until it holds or `timeoutMs` passes. */
  def eventually(timeoutMs: Long = 15000)(cond: => Boolean): Boolean = {
    val until = System.currentTimeMillis() + timeoutMs
    var ok = cond
    while (!ok && System.currentTimeMillis() < until) {
      Thread.sleep(25)
      ok = cond
    }
    ok
  }
}
