package org.scholarchain.tests

import java.net.URI
import java.net.URLEncoder
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.ConcurrentLinkedQueue
import org.scholarchain.core.{ConfigLoader, ScholarChainConfig}
import org.scholarchain.rag.{BenchmarkWorld, PromptAssets}
import org.scholarchain.services.{
  ApiServer,
  FixtureBackends,
  Group,
  LogSink,
  ServiceApp,
  SystemClock
}
import scala.jdk.CollectionConverters.*

// A real service for the Phase 10 integration tests: `ServiceApp` and the JDK `HttpServer` on an
// ephemeral port of 127.0.0.1, authentication `local`, the benchmark-v1 world on in-memory fakes
// and the recorded model (`recording-v1.jsonl`, replayed; nothing reaches a network or AWS). It
// shares no code with the service module's own test tree.
//
// Every setting is a placeholder, injected through the map given to `ConfigLoader`; the process
// environment is not read.
object ServiceFx {

  private val env: Map[String, String] = Map(
    "SCHOLARCHAIN_AWS_REGION" -> "it-region-1",
    "SCHOLARCHAIN_BUCKET_RAW" -> "it-raw-bucket",
    "SCHOLARCHAIN_BUCKET_CURATED" -> "it-curated-bucket",
    "SCHOLARCHAIN_BUCKET_GRAPH" -> "it-graph-bucket",
    "SCHOLARCHAIN_BUCKET_RAG" -> "it-rag-bucket",
    "SCHOLARCHAIN_BUCKET_ARTIFACTS" -> "it-artifacts-bucket",
    "SCHOLARCHAIN_BUCKET_LOGS" -> "it-logs-bucket",
    "SCHOLARCHAIN_BUCKET_REPORTS" -> "it-reports-bucket",
    "SCHOLARCHAIN_VECTOR_BUCKET" -> "it-vector-bucket",
    "SCHOLARCHAIN_TABLE_PREFIX" -> "it-prefix",
    "SCHOLARCHAIN_NEPTUNE_ENDPOINT" -> "neptune.it.invalid",
    "SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN" -> "arn:aws:iam::000000000000:role/it-load-role",
    "SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID" -> "it-synthesis-model",
    "SCHOLARCHAIN_ANTHROPIC_SECRET_ID" -> "it/anthropic-secret-id",
    "SCHOLARCHAIN_VOYAGE_SECRET_ID" -> "it/voyage-secret-id",
    "SCHOLARCHAIN_SERVICES_AUTH_MODE" -> "local",
    "SCHOLARCHAIN_SERVICES_HTTP_BIND_ADDRESS" -> "127.0.0.1"
  )

  def cfg(): ScholarChainConfig = ConfigLoader.load(env) match {
    case Right(c) => c
    case Left(es) => throw new IllegalStateException(es.mkString("; "))
  }

  // The recorded benchmark-v1 questions the tests ask (the recording holds exactly these).
  object Q {
    val DirectCoauthors = "Who are Alice Archer's direct coauthors?"
    val CoauthorBreadth = "Which researchers have the most distinct coauthors overall?"
    val Path = "How are Alice Archer and Bob Baker connected through their papers?"
  }

  final case class Resp(status: Int, text: String, headers: java.net.http.HttpHeaders) {
    def header(name: String): Option[String] = {
      val o = headers.firstValue(name)
      if (o.isPresent) Some(o.get) else None
    }
    def json: ujson.Value = ujson.read(text)
  }

  final class Service(val app: ServiceApp, val server: ApiServer, val logLines: () => List[String])
      extends AutoCloseable {
    val base: String = "http://127.0.0.1:" + server.boundPort
    private val client = HttpClient
      .newBuilder()
      .version(HttpClient.Version.HTTP_1_1)
      .connectTimeout(Duration.ofSeconds(10))
      .build()

    private def send(b: HttpRequest.Builder, headers: Seq[(String, String)]): Resp = {
      headers.foreach { case (k, v) => b.header(k, v) }
      val r = client.send(
        b.timeout(Duration.ofSeconds(90)).build(),
        HttpResponse.BodyHandlers.ofByteArray()
      )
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

    def close(): Unit = server.stop()
  }

  // Starts the service on port 0 (never a fixed port), runs `f`, and always stops the server.
  def withService[T](f: Service => T): T = {
    val c = cfg()
    val root = BenchmarkWorld.repoRoot()
    val lines = new ConcurrentLinkedQueue[String]()
    val log = new LogSink {
      def info(line: String): Unit = { lines.add(line); () }
      def warn(line: String): Unit = { lines.add(line); () }
    }
    val backends = FixtureBackends.load(c, root, SystemClock)
    val app = new ServiceApp(
      c,
      backends,
      Group.all.toSet,
      Map.empty,
      PromptAssets.find(root),
      SystemClock,
      log
    )
    val server = new ApiServer(app, c.services.http.bindAddress, 0).start()
    val svc = new Service(app, server, () => lines.asScala.toList)
    try f(svc)
    finally svc.close()
  }

  def enc(s: String): String = URLEncoder.encode(s, StandardCharsets.UTF_8)

  def queryBody(question: String, mode: String): String =
    ujson.write(ujson.Obj("question" -> question, "mode" -> mode))
}
