package org.scholarchain.rag

import org.scholarchain.storage.{EmbeddingFailure, EmbeddingResult, InputType, RetryPolicy, Sleeper}

import java.util.concurrent.{ConcurrentLinkedQueue, CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.AtomicInteger
import scala.jdk.CollectionConverters._

/** No test here reads the environment or opens a socket: the HTTP layer is a fake, and the API key
  * is a made-up string.
  */
class VoyageEmbeddingPortSpec extends munit.FunSuite {

  private val cfg = RagTestConfig.cfg
  private val Key = "pa-test-KEY-0123456789"
  private val Secretive = "PRIVATE-INPUT-TEXT-OF-A-UNIT"

  private final case class Call(
      url: String,
      headers: Map[String, String],
      body: String,
      timeout: Int
  )

  private final class FakeTransport(answer: Int => Either[TransportError, HttpReply])
      extends HttpTransport {
    val calls = new ConcurrentLinkedQueue[Call]
    private val n = new AtomicInteger(0)
    def post(
        url: String,
        headers: Map[String, String],
        body: String,
        timeoutSeconds: Int
    ): Either[TransportError, HttpReply] = {
      calls.add(Call(url, headers, body, timeoutSeconds))
      answer(n.incrementAndGet())
    }
    def count: Int = calls.size
    def all: List[Call] = calls.asScala.toList
  }

  private final class CountingSleeper extends Sleeper {
    val sleeps = new ConcurrentLinkedQueue[Long]
    def sleep(millis: Long): Unit = sleeps.add(millis)
  }

  private def retry(sleeper: Sleeper = new CountingSleeper, attempts: Int = 4): RetryPolicy =
    new RetryPolicy(attempts, 10L, 80L, sleeper, _ => 0L)

  private def port(t: HttpTransport, r: RetryPolicy = retry()): VoyageEmbeddingPort =
    new VoyageEmbeddingPort(cfg, Key, t, r)

  private def vec(x: Float): List[Float] = List(x, x + 1, x + 2, x + 3) // dimension 4

  private def body(
      items: List[(Int, List[Float])],
      tokens: Option[Long] = Some(17L)
  ): String = {
    val o = ujson.Obj(
      "object" -> "list",
      "data" -> ujson.Arr.from(items.map { case (i, v) =>
        ujson.Obj(
          "object" -> "embedding",
          "embedding" -> ujson.Arr.from(v.map(x => ujson.Num(x.toDouble))),
          "index" -> i
        )
      }),
      "model" -> "voyage-4-lite"
    )
    tokens.foreach(t => o("usage") = ujson.Obj("total_tokens" -> t.toDouble))
    ujson.write(o)
  }

  private def ok(items: List[(Int, List[Float])], tokens: Option[Long] = Some(17L)) =
    Right(HttpReply(200, body(items, tokens)))

  private def permanent(r: Either[EmbeddingFailure, EmbeddingResult]): EmbeddingFailure.Permanent =
    r match {
      case Left(p: EmbeddingFailure.Permanent) => p
      case other                               => fail("expected Permanent, got " + other)
    }

  private def transient(r: Either[EmbeddingFailure, EmbeddingResult]): EmbeddingFailure.Transient =
    r match {
      case Left(t: EmbeddingFailure.Transient) => t
      case other                               => fail("expected Transient, got " + other)
    }

  test("the request: endpoint, timeout, Bearer key header, and the body of the configuration") {
    val t = new FakeTransport(_ => ok(List(0 -> vec(1f), 1 -> vec(2f))))
    val r = port(t).embed(List("first text", "second text"), InputType.Document)
    assert(r.isRight)
    assertEquals(t.count, 1)
    val c = t.all.head
    assertEquals(c.url, cfg.embedding.voyageEndpoint)
    assertEquals(c.timeout, cfg.embedding.requestTimeoutSeconds)
    assertEquals(c.headers("Authorization"), "Bearer " + Key)
    assertEquals(c.headers("Content-Type"), "application/json")
    val j = ujson.read(c.body).obj
    assertEquals(j("model").str, cfg.embedding.modelId)
    assertEquals(j("input").arr.map(_.str).toList, List("first text", "second text"))
    assertEquals(j("input_type").str, "document")
    assertEquals(j("output_dimension").num.toInt, cfg.embedding.dimension)
    assertEquals(j("output_dtype").str, cfg.embedding.dtype)
    assertEquals(j("truncation").bool, false)
    assertEquals(
      j.value.keySet.toSet,
      Set("model", "input", "input_type", "output_dimension", "output_dtype", "truncation")
    )
  }

  test("the key appears only in the Authorization header of the request") {
    val t = new FakeTransport(_ => ok(List(0 -> vec(1f))))
    port(t).embed(List("a"), InputType.Query)
    val c = t.all.head
    assert(!c.body.contains(Key))
    assert(!c.url.contains(Key))
    c.headers.foreach { case (k, v) =>
      if (k == "Authorization") assert(v.contains(Key)) else assert(!v.contains(Key), k)
    }
    assertEquals(ujson.read(c.body)("input_type").str, "query")
  }

  test("the key is not in toString, and a bad key is refused without being echoed") {
    val p = port(new FakeTransport(_ => ok(Nil)))
    assert(!p.toString.contains(Key))
    assert(p.toString.contains("<redacted>"))
    assert(p.toString.contains(cfg.embedding.modelVersion))
    val e = intercept[IllegalArgumentException](
      new VoyageEmbeddingPort(cfg, "bad key\nX-Evil: 1", new FakeTransport(_ => ok(Nil)), retry())
    )
    assert(!e.getMessage.contains("bad key") && !e.getMessage.contains("Evil"), e.getMessage)
    intercept[IllegalArgumentException](
      new VoyageEmbeddingPort(cfg, "", new FakeTransport(_ => ok(Nil)), retry())
    )
  }

  test("vectors are returned in input order, whatever the order of the response, with tokens") {
    val t =
      new FakeTransport(_ => ok(List(2 -> vec(30f), 0 -> vec(10f), 1 -> vec(20f)), Some(123L)))
    val r = port(t).embed(List("a", "b", "c"), InputType.Document).toOption.get
    assertEquals(r.vectors.map(_.head).toList, List(10f, 20f, 30f))
    assertEquals(r.vectors.head.toList, vec(10f))
    assertEquals(r.tokens, 123L)
    assertEquals(r.attempts, 1)
    assertEquals(r.modelVersion, cfg.embedding.modelVersion)
  }

  test("a response with the wrong number of vectors is Permanent and not retried") {
    val t = new FakeTransport(_ => ok(List(0 -> vec(1f))))
    val p = permanent(port(t).embed(List("a", "b"), InputType.Document))
    assertEquals(p.reason, "count mismatch")
    assertEquals(p.httpStatus, Some(200))
    assertEquals(t.count, 1)
  }

  test("a vector of the wrong dimension is Permanent and not retried") {
    val t = new FakeTransport(_ => ok(List(0 -> List(1f, 2f, 3f))))
    val p = permanent(port(t).embed(List("a"), InputType.Document))
    assertEquals(p.reason, "dimension mismatch")
    assertEquals(t.count, 1)
  }

  test("repeated or out-of-range indexes are Permanent") {
    val dup = new FakeTransport(_ => ok(List(0 -> vec(1f), 0 -> vec(2f))))
    assertEquals(permanent(port(dup).embed(List("a", "b"), InputType.Document)).reason, "bad index")
    val range = new FakeTransport(_ => ok(List(0 -> vec(1f), 5 -> vec(2f))))
    assertEquals(
      permanent(port(range).embed(List("a", "b"), InputType.Document)).reason,
      "bad index"
    )
  }

  test("a response with no token usage, or that is not JSON, is Permanent") {
    val noUsage = new FakeTransport(_ => ok(List(0 -> vec(1f)), None))
    assertEquals(
      permanent(port(noUsage).embed(List("a"), InputType.Document)).reason,
      "response has no token usage"
    )
    val junk = new FakeTransport(_ => Right(HttpReply(200, "<html>" + Secretive + "</html>")))
    val p = permanent(port(junk).embed(List("a"), InputType.Document))
    assertEquals(p.reason, "malformed response")
    assert(!p.describe.contains(Secretive))
    assertEquals(junk.count, 1)
  }

  test("429 and 5xx are retried with backoff, and the attempts are counted") {
    val sleeper = new CountingSleeper
    val t = new FakeTransport({
      case 1 => Right(HttpReply(429, "slow down"))
      case 2 => Right(HttpReply(503, "unavailable"))
      case _ => ok(List(0 -> vec(1f)))
    })
    val r = port(t, retry(sleeper)).embed(List("a"), InputType.Document).toOption.get
    assertEquals(r.attempts, 3)
    assertEquals(t.count, 3)
    // RetryPolicy: half of the ceiling (10, then 20) plus jitter, which is 0 here
    assertEquals(sleeper.sleeps.asScala.toList, List(5L, 10L))
  }

  test("a timeout and an I/O error are retried too") {
    val t = new FakeTransport({
      case 1 => Left(TransportError("timeout"))
      case 2 => Left(TransportError("I/O error"))
      case _ => ok(List(0 -> vec(1f)))
    })
    assertEquals(port(t).embed(List("a"), InputType.Document).toOption.get.attempts, 3)
  }

  test("after the last attempt a 429, a 5xx or a timeout is Transient with the attempt count") {
    val rate = new FakeTransport(_ => Right(HttpReply(429, Secretive)))
    val a = transient(port(rate, retry(attempts = 4)).embed(List("a"), InputType.Document))
    assertEquals((a.httpStatus, a.attempts, a.reason), (Some(429), 4, "rate limited"))
    assertEquals(rate.count, 4)

    val server = new FakeTransport(_ => Right(HttpReply(502, Secretive)))
    val b = transient(port(server, retry(attempts = 3)).embed(List("a"), InputType.Document))
    assertEquals((b.httpStatus, b.attempts, b.reason), (Some(502), 3, "server error"))

    val slow = new FakeTransport(_ => Left(TransportError("timeout")))
    val c = transient(port(slow, retry(attempts = 2)).embed(List("a"), InputType.Document))
    assertEquals((c.httpStatus, c.attempts, c.reason), (None, 2, "timeout"))
    List(a, b, c).foreach(f => assert(f.isTransient && !f.describe.contains(Secretive)))
  }

  test("400 and 401 are not retried, and the body and the texts are in no reason") {
    List(
      400 -> "bad request",
      401 -> "authentication or permission refused",
      422 -> "request not processable"
    )
      .foreach { case (status, reason) =>
        val sleeper = new CountingSleeper
        val t =
          new FakeTransport(_ => Right(HttpReply(status, "echo: " + Secretive + " key " + Key)))
        val p = permanent(
          port(t, retry(sleeper)).embed(List(Secretive), InputType.Document)
        )
        assertEquals((p.httpStatus, p.attempts, p.reason), (Some(status), 1, reason))
        assertEquals(t.count, 1)
        assert(sleeper.sleeps.isEmpty)
        List(p.reason, p.describe, p.toString).foreach { s =>
          assert(!s.contains(Secretive) && !s.contains(Key), s)
        }
      }
  }

  test("an exception from the transport is a Permanent failure without its message") {
    val t = new FakeTransport(_ => throw new RuntimeException("boom " + Secretive + Key))
    val p = permanent(port(t).embed(List("a"), InputType.Document))
    assert(!p.describe.contains(Secretive) && !p.describe.contains(Key))
  }

  test(
    "no texts is an empty answer without a call; more than 1,000 texts is refused without a call"
  ) {
    val t = new FakeTransport(_ => ok(Nil))
    val r = port(t).embed(Nil, InputType.Document).toOption.get
    assertEquals((r.vectors.size, r.tokens), (0, 0L))
    val many = (1 to 1001).map(_.toString)
    assertEquals(
      permanent(port(t).embed(many, InputType.Document)).reason,
      "too many texts in one request"
    )
    assertEquals(t.count, 0)
  }

  test("up to maxConcurrency calls at once work, each with its own answer") {
    val threads = math.max(cfg.embedding.maxConcurrency, 4)
    val t = new FakeTransport(_ => ok(List(0 -> vec(1f))))
    val p = port(t)
    val pool = Executors.newFixedThreadPool(threads)
    val start = new CountDownLatch(1)
    val results = (1 to threads * 5).map { i =>
      pool.submit(new java.util.concurrent.Callable[Either[EmbeddingFailure, EmbeddingResult]] {
        def call() = { start.await(); p.embed(List("text " + i), InputType.Document) }
      })
    }
    start.countDown()
    val all = results.map(_.get(30, TimeUnit.SECONDS))
    pool.shutdown()
    assert(all.forall(_.isRight))
    assertEquals(t.count, threads * 5)
    assertEquals(all.map(_.toOption.get.attempts).toSet, Set(1))
  }

  // ---------------------------------------------------------------- finding 4 (repair R2)

  test("a 2xx answer that is unusable still counts its billed tokens, then fails") {
    val dim = new FakeTransport(_ => ok(List(0 -> List(1f, 2f, 3f)), Some(17L)))
    val p1 = port(dim)
    assertEquals(permanent(p1.embed(List("a"), InputType.Document)).reason, "dimension mismatch")
    assertEquals(p1.unusableTokens, 17L)
    assertEquals(p1.billedTokens, 17L)

    val count = new FakeTransport(_ => ok(List(0 -> vec(1f)), Some(9L)))
    val p2 = port(count)
    assertEquals(permanent(p2.embed(List("a", "b"), InputType.Document)).reason, "count mismatch")
    assertEquals(p2.unusableTokens, 9L)

    val idx = new FakeTransport(_ => ok(List(0 -> vec(1f), 0 -> vec(2f)), Some(5L)))
    val p3 = port(idx)
    assertEquals(permanent(p3.embed(List("a", "b"), InputType.Document)).reason, "bad index")
    assertEquals(p3.unusableTokens, 5L)
    assertEquals(idx.count, 1)
  }

  test("a usable answer is billed but not unusable; no usage and non-JSON add nothing") {
    val good = new FakeTransport(_ => ok(List(0 -> vec(1f)), Some(17L)))
    val p = port(good)
    assert(p.embed(List("a"), InputType.Document).isRight)
    assertEquals(p.billedTokens, 17L)
    assertEquals(p.unusableTokens, 0L)
    val none = port(new FakeTransport(_ => ok(List(0 -> vec(1f)), None)))
    none.embed(List("a"), InputType.Document)
    assertEquals(none.billedTokens, 0L)
    val junk = port(new FakeTransport(_ => Right(HttpReply(200, "not json"))))
    junk.embed(List("a"), InputType.Document)
    assertEquals(junk.billedTokens, 0L)
    val serverError = port(new FakeTransport(_ => Right(HttpReply(500, body(Nil)))))
    serverError.embed(List("a"), InputType.Document)
    assertEquals(serverError.billedTokens, 0L)
  }

  test("unusable answers count toward embedding.maxTokensPerRun: the next call is refused") {
    val capped = org.scholarchain.core.ConfigLoader
      .load(RagTestConfig.env + ("SCHOLARCHAIN_EMBEDDING_MAX_TOKENS_PER_RUN" -> "30"))
      .toOption
      .get
    assertEquals(capped.embedding.maxTokensPerRun, 30L)
    val t = new FakeTransport(_ => ok(List(0 -> List(1f)), Some(17L)))
    val p = new VoyageEmbeddingPort(capped, Key, t, retry())
    assertEquals(permanent(p.embed(List("a"), InputType.Document)).reason, "dimension mismatch")
    assertEquals(permanent(p.embed(List("a"), InputType.Document)).reason, "dimension mismatch")
    assertEquals(p.billedTokens, 34L)
    // Phase 13: the refusal is a TokenCapReached, not a Permanent failure
    p.embed(List("a"), InputType.Document) match {
      case Left(r: EmbeddingFailure.TokenCapReached) =>
        assert(r.reason.startsWith("token cap reached"), r.reason)
        assertEquals((r.billed, r.cap), (34L, 30L))
      case other => fail("expected TokenCapReached, got " + other)
    }
    assertEquals(t.count, 2) // the third call was never sent
  }

  test("the production factory builds a client from the configuration without a call") {
    val p = VoyageEmbeddingPort(cfg, Key)
    assert(!p.toString.contains(Key))
  }
}
