package org.scholarchain.services

import org.scholarchain.core.{RetryConfig, ScholarChainConfig}
import org.scholarchain.storage.GraphTimeout
import software.amazon.awssdk.core.exception.{ApiCallTimeoutException, SdkClientException}

import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/** A model whose every call fails with a provider overload. */
final class FailingLlm extends org.scholarchain.rag.LlmPort {
  val calls = new AtomicInteger(0)
  def complete(
      r: org.scholarchain.rag.LlmRequest
  ): Either[org.scholarchain.rag.LlmFailure, org.scholarchain.rag.LlmReply] = {
    calls.incrementAndGet()
    Left(org.scholarchain.rag.LlmFailure.Api(Some(529), "Overloaded"))
  }
}

/** Timeouts, bounded retries and circuit breakers (S12, D-1, D-2). */
class ResilienceSpec extends munit.FunSuite {

  import TestKit.{enc, query, Q, Researcher}

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(120, "s")

  private val transient: () => Throwable = () =>
    SdkClientException.builder().message("connection reset").cause(new IOException("reset")).build()

  private val evidenceId = "sc-evidence:v1:" + "a" * 64
  private val evidencePath = "/v1/evidence/" + evidenceId
  private val nodePath = "/v1/graph/nodes/" + enc(Researcher)
  private val neighborsPath = nodePath + "/neighbors?edgeType=COAUTHORED_WITH&window=all&limit=1"

  private def faulty(c: Clock): FaultyBackends =
    new FaultyBackends(new FixtureBackends(TestKit.world, TestKit.replay(), c))

  private def withFaults[T](
      env: Map[String, String] = Map.empty,
      clock: Clock = SystemClock
  )(f: (Harness, FaultyBackends) => T): T = {
    var backends: FaultyBackends = null
    Harness.run(
      env = env,
      clock = clock,
      backends = Some { c =>
        backends = faulty(c)
        backends
      }
    )(h => f(h, backends))
  }

  private def assertErrorHasIds(r: Resp): Unit = {
    assertEquals(r.error("requestId").str, r.header("X-Request-Id").get)
    assertEquals(r.error("traceId").str, r.header("X-Trace-Id").get)
  }

  // ------------------------------------------------------------------------------ unit

  test("the backoff is jittered between the base and the maximum delay") {
    assertEquals(Backoff.delayMs(1, 100, 1000, 0.0), 100L)
    assertEquals(Backoff.delayMs(1, 100, 1000, 0.99), 100L, "the first retry waits the base delay")
    assertEquals(Backoff.delayMs(2, 100, 1000, 0.0), 100L)
    assert(Backoff.delayMs(2, 100, 1000, 0.999) <= 200)
    assertEquals(Backoff.delayMs(10, 100, 1000, 0.0), 100L)
    assert(Backoff.delayMs(10, 100, 1000, 0.999) <= 1000)
    (1 to 12).foreach { n =>
      List(0.0, 0.3, 0.7, 0.999).foreach { r =>
        val d = Backoff.delayMs(n, 100, 1000, r)
        assert(d >= 100 && d <= 1000, n + " " + r + " " + d)
      }
    }
  }

  test(
    "the breaker opens after the threshold of consecutive failures and half-opens after openMs"
  ) {
    val clock = new ManualClock
    val b = new CircuitBreaker("graph", 3, 1000, clock)
    assertEquals(b.state, BreakerState.Closed)
    b.failure(); b.failure()
    b.success() // a success resets the count
    b.failure(); b.failure()
    assertEquals(b.state, BreakerState.Closed)
    b.failure()
    assertEquals(b.state, BreakerState.Open)
    assert(!b.tryAcquire(), "calls fail fast while open")
    clock.advance(999)
    assertEquals(b.state, BreakerState.Open)
    clock.advance(1)
    assertEquals(b.state, BreakerState.HalfOpen)
    assert(b.tryAcquire(), "one trial call")
    assert(!b.tryAcquire(), "only one")
    b.failure() // the trial failed: open again for a full period
    assertEquals(b.state, BreakerState.Open)
    clock.advance(1000)
    assert(b.tryAcquire())
    b.success()
    assertEquals(b.state, BreakerState.Closed)
    assert(b.tryAcquire())
  }

  test("a guard retries an idempotent read only on a transient failure, within the deadline") {
    val clock = new ManualClock
    val retry = RetryConfig(3, 10, 40)
    val slept = scala.collection.mutable.ListBuffer.empty[Long]
    val g = new DownstreamGuard(
      Downstream.Tables,
      new CircuitBreaker("tables", 100, 1000, clock),
      retry,
      100,
      clock,
      slept += _,
      () => 0.5
    )
    // no deadline: a failure is not retried
    var n = 0
    intercept[SdkClientException](g.call(idempotentRead = true) { n += 1; throw transient() })
    assertEquals(n, 1)
    // with a deadline that holds the wait and one more call: up to maxAttempts in total
    n = 0
    intercept[SdkClientException](
      Deadline.within(clock.nowMillis() + 10000)(g.call(idempotentRead = true) {
        n += 1; throw transient()
      })
    )
    assertEquals(n, 3)
    assertEquals(slept.size, 2)
    assert(slept.forall(d => d >= 10 && d <= 40))
    // not an idempotent read: once
    n = 0
    intercept[SdkClientException](
      Deadline.within(clock.nowMillis() + 10000)(g.call(idempotentRead = false) {
        n += 1; throw transient()
      })
    )
    assertEquals(n, 1)
    // not transient: once
    n = 0
    intercept[IllegalStateException](
      Deadline.within(clock.nowMillis() + 10000)(
        g.call(idempotentRead = true) { n += 1; throw new IllegalStateException("x") }
      )
    )
    assertEquals(n, 1)
    // a graph timeout is never retried
    n = 0
    intercept[GraphTimeout](
      Deadline.within(clock.nowMillis() + 10000)(
        g.call(idempotentRead = true) { n += 1; throw new GraphTimeout(100) }
      )
    )
    assertEquals(n, 1)
    // the remaining time cannot hold the wait plus another call: no retry
    n = 0
    intercept[SdkClientException](
      Deadline.within(clock.nowMillis() + 50)(g.call(idempotentRead = true) {
        n += 1; throw transient()
      })
    )
    assertEquals(n, 1)
    // success after one transient failure
    n = 0
    val out = Deadline.within(clock.nowMillis() + 10000)(
      g.call(idempotentRead = true) { n += 1; if (n == 1) throw transient() else "ok" }
    )
    assertEquals(out, "ok")
    assertEquals(n, 2)
  }

  test("the service config holds: each route timeout exceeds its longest downstream call") {
    val c: ScholarChainConfig = TestKit.cfg()
    assert(c.services.graph.timeoutMs > c.rag.limits.graphTimeoutMs)
    assert(c.services.evidence.timeoutMs > c.services.downstream.tablesTimeoutMs)
  }

  // ------------------------------------------------------------------------------ routes

  test("an evidence lookup that is too slow: 504 TIMEOUT with both IDs; the worker is released") {
    withFaults() { (h, b) =>
      b.bundlesFault.delayMs = 3000
      val t0 = System.nanoTime()
      val r = h.get(evidencePath)
      val ms = (System.nanoTime() - t0) / 1000000L
      assertEquals(r.status, 504, r.text)
      assertEquals(r.code, "TIMEOUT")
      assertEquals(r.error("retryable").bool, true)
      assertErrorHasIds(r)
      assert(ms >= 350 && ms < 2500, "answered at the evidence timeout, took " + ms)
      b.bundlesFault.clear()
      assertEquals(h.get(evidencePath).status, 404, "the group serves again")
    }
  }

  test("a graph read that is too slow: 504 TIMEOUT") {
    withFaults() { (h, b) =>
      b.graphFault.delayMs = 3000
      val r = h.get(neighborsPath)
      assertEquals(r.status, 504, r.text)
      assertEquals(r.code, "TIMEOUT")
      assertErrorHasIds(r)
      val n = h.get(nodePath)
      assertEquals(n.status, 504)
    }
  }

  test("a graph timeout from the adapter is 504 and is not retried") {
    withFaults() { (h, b) =>
      b.graphFault.failure = Some(() => new GraphTimeout(100))
      val r = h.get(neighborsPath)
      assertEquals(r.status, 504, r.text)
      assertEquals(r.code, "TIMEOUT")
      assertEquals(b.graphFault.calls.get(), 1, "no retry of a graph timeout")
    }
  }

  test("a timeout of a table call is 504") {
    withFaults() { (h, b) =>
      b.bundlesFault.failure = Some(() => ApiCallTimeoutException.builder().message("t").build())
      val r = h.get(evidencePath)
      assertEquals(r.status, 504, r.text)
      assertEquals(r.code, "TIMEOUT")
    }
  }

  test("a transient failure is retried within the deadline and then succeeds") {
    withFaults() { (h, b) =>
      b.bundlesFault.failFirst(1, transient)
      val r = h.get(evidencePath)
      assertEquals(r.status, 404, "the second attempt answered: not found, not a failure")
      assertEquals(b.bundlesFault.calls.get(), 2)
    }
  }

  test("a transient failure that persists: at most maxAttempts, then 503 DEPENDENCY_UNAVAILABLE") {
    withFaults(env = Map("SCHOLARCHAIN_SERVICES_RETRY_MAX_ATTEMPTS" -> "2")) { (h, b) =>
      b.bundlesFault.failure = Some(transient)
      val r = h.get(evidencePath)
      assertEquals(r.status, 503, r.text)
      assertEquals(r.code, "DEPENDENCY_UNAVAILABLE")
      assertEquals(r.error("retryable").bool, true)
      assertErrorHasIds(r)
      assertEquals(b.bundlesFault.calls.get(), 2, "bounded by retry.maxAttempts")
    }
  }

  test("a downstream failure that is not transient is 500 INTERNAL, with no detail and no retry") {
    withFaults() { (h, b) =>
      b.bundlesFault.failure = Some(() => new IllegalStateException("secret internal detail xyz"))
      val r = h.get(evidencePath)
      assertEquals(r.status, 500, r.text)
      assertEquals(r.code, "INTERNAL")
      assertEquals(r.error("retryable").bool, false)
      assert(!r.text.contains("secret internal detail"), r.text)
      assertEquals(b.bundlesFault.calls.get(), 1)
      assertErrorHasIds(r)
    }
  }

  test("the breaker opens, calls fail fast with 503, /readyz reflects it, then it recovers") {
    val clock = new ManualClock
    withFaults(
      env = Map(
        "SCHOLARCHAIN_SERVICES_BREAKER_FAILURE_THRESHOLD" -> "3",
        "SCHOLARCHAIN_SERVICES_BREAKER_OPEN_MS" -> "30000"
      ),
      clock = clock
    ) { (h, b) =>
      assertEquals(h.get("/readyz").status, 200)
      b.bundlesFault.failure = Some(() => new IllegalStateException("down"))
      (1 to 3).foreach(_ => assertEquals(h.get(evidencePath).status, 500))
      assertEquals(b.bundlesFault.calls.get(), 3)

      // open: no call reaches the table
      val open = h.get(evidencePath)
      assertEquals(open.status, 503)
      assertEquals(open.code, "DEPENDENCY_UNAVAILABLE")
      assertEquals(open.error("retryable").bool, true)
      assertErrorHasIds(open)
      assertEquals(b.bundlesFault.calls.get(), 3, "failed fast")

      // readiness reflects the breaker, health does not
      val ready = h.get("/readyz")
      assertEquals(ready.status, 503)
      val reasons = ready.json("reasons").arr
      assert(
        reasons.exists(r =>
          r("code").str == "BREAKER_OPEN" && r("subjects").arr.map(_.str).contains("tables")
        )
      )
      assertEquals(h.get("/healthz").status, 200)
      assertEquals(h.get("/metrics").json("breakers")("tables").str, "OPEN")

      // a query is refused while the service is not ready for it
      val q = h.post("/v1/query", query(Q.ByYear))
      assertEquals(q.status, 503)
      assertEquals(q.code, "DEPENDENCY_UNAVAILABLE")

      // after openMs one trial goes through; with the fault gone it closes the breaker
      b.bundlesFault.clear()
      clock.advance(30000)
      assertEquals(
        h.get("/readyz").status,
        200,
        "half-open is ready: traffic must be able to probe"
      )
      assertEquals(h.get(evidencePath).status, 404)
      assertEquals(h.get("/metrics").json("breakers")("tables").str, "CLOSED")
      assertEquals(h.get("/readyz").status, 200)
    }
  }

  test("the graph breaker opens on failing reads and takes the graph routes to 503") {
    withFaults(env = Map("SCHOLARCHAIN_SERVICES_BREAKER_FAILURE_THRESHOLD" -> "2")) { (h, b) =>
      b.graphFault.failure = Some(() => new IllegalStateException("down"))
      assertEquals(h.get(nodePath).status, 500)
      assertEquals(h.get(nodePath).status, 500)
      val r = h.get(neighborsPath)
      assertEquals(r.status, 503)
      assertEquals(r.code, "DEPENDENCY_UNAVAILABLE")
      assertEquals(b.graphFault.calls.get(), 2)
      val ready = h.get("/readyz")
      assertEquals(ready.status, 503)
      assert(ready.json("reasons").arr.exists(_("subjects").arr.map(_.str).contains("graph")))
    }
  }

  test("a model that keeps failing opens the llm breaker and queries are refused with 503") {
    val failing = new FailingLlm
    Harness.run(
      env = Map("SCHOLARCHAIN_SERVICES_BREAKER_FAILURE_THRESHOLD" -> "2"),
      llm = failing
    ) { h =>
      // each failed model call is an abstention (200), and counts against the breaker
      assertEquals(h.post("/v1/query", query(Q.ByYear)).status, 200)
      assertEquals(h.post("/v1/query", query(Q.CoauthorBreadth)).status, 200)
      val callsBefore = failing.calls.get()
      val r = h.post("/v1/query", query(Q.DirectCoauthors))
      assertEquals(r.status, 503, r.text)
      assertEquals(r.code, "DEPENDENCY_UNAVAILABLE")
      assert(r.error("message").str.contains("llm"))
      assertEquals(failing.calls.get(), callsBefore, "the breaker is open: no call to the model")
      assertEquals(h.get("/readyz").status, 503)
    }
  }

  test("the front pool and the bulkheads are bounded: a full evidence queue is 429 OVERLOADED") {
    withFaults(
      env = Map(
        "SCHOLARCHAIN_SERVICES_EVIDENCE_THREADS" -> "1",
        "SCHOLARCHAIN_SERVICES_EVIDENCE_QUEUE" -> "1",
        "SCHOLARCHAIN_SERVICES_EVIDENCE_TIMEOUT_MS" -> "5000",
        "SCHOLARCHAIN_SERVICES_DOWNSTREAM_TABLES_TIMEOUT_MS" -> "3000"
      )
    ) { (h, b) =>
      b.bundlesFault.delayMs = 1500
      val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
      try {
        val futures = (1 to 4).map(_ =>
          pool.submit(new java.util.concurrent.Callable[Resp] {
            def call(): Resp = h.get(evidencePath)
          })
        )
        val statuses = futures.map(_.get(30, java.util.concurrent.TimeUnit.SECONDS).status)
        assert(statuses.contains(429), statuses.toString)
        assert(statuses.count(_ == 404) >= 2, "the admitted ones are served: " + statuses)
        val overloaded = futures.map(_.get()).find(_.status == 429).get
        assertEquals(overloaded.code, "OVERLOADED")
        assertErrorHasIds(overloaded)
      } finally pool.shutdownNow()
    }
  }

  test("bulkheads isolate the groups: a stuck graph group does not hold evidence lookups") {
    withFaults(
      env = Map(
        "SCHOLARCHAIN_SERVICES_GRAPH_THREADS" -> "1",
        "SCHOLARCHAIN_SERVICES_GRAPH_QUEUE" -> "1",
        "SCHOLARCHAIN_SERVICES_GRAPH_TIMEOUT_MS" -> "5000"
      )
    ) { (h, b) =>
      b.graphFault.delayMs = 2500
      val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
      try {
        val slow = pool.submit(new java.util.concurrent.Callable[Resp] {
          def call(): Resp = h.get(nodePath)
        })
        Thread.sleep(200)
        val t0 = System.nanoTime()
        assertEquals(h.get(evidencePath).status, 404)
        assert((System.nanoTime() - t0) / 1000000L < 1500, "the evidence group answered at once")
        slow.cancel(true)
      } finally pool.shutdownNow()
    }
  }
}
