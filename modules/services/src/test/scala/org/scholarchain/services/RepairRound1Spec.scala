package org.scholarchain.services

import org.scholarchain.core.RetryConfig
import org.scholarchain.rag.{LlmFailure, LlmPort, LlmReply, LlmRequest}
import org.scholarchain.storage.{
  CreateResult,
  EvidenceBundles,
  GraphReader,
  QuerySessions,
  SessionRecord,
  TableQuerySessions,
  TableSchemas,
  VectorStore
}
import org.scholarchain.storage.aws.DynamoItemTable
import software.amazon.awssdk.core.exception.SdkClientException
import software.amazon.awssdk.services.dynamodb.DynamoDbClient

import java.io.IOException
import java.lang.reflect.{InvocationHandler, Method, Proxy}
import java.util.concurrent.{CountDownLatch, Executors, TimeUnit}
import java.util.concurrent.atomic.AtomicInteger

/** Sessions that can lose a job create, or read the caller's own claim back as existing. */
final class FlakySessions(inner: QuerySessions) extends QuerySessions {
  @volatile var failJobCreate = false
  @volatile var ownClaimReadsAsExisting = false
  val jobsCreated = new AtomicInteger(0)

  def create(s: SessionRecord): CreateResult =
    if (s.sessionId.startsWith("sc-job:")) {
      if (failJobCreate)
        throw SdkClientException
          .builder()
          .message("connection reset")
          .cause(new IOException("reset"))
          .build()
      val r = inner.create(s)
      if (r == CreateResult.Created) jobsCreated.incrementAndGet()
      r
    } else if (s.sessionId.startsWith("sc-idem:") && ownClaimReadsAsExisting) {
      ownClaimReadsAsExisting = false
      inner.create(s) // the put landed; the retried conditional put then finds it
      CreateResult.AlreadyExists
    } else inner.create(s)

  def save(s: SessionRecord): Unit = inner.save(s)
  def get(id: String): Option[SessionRecord] = inner.get(id)
  def replaceIfExpired(s: SessionRecord): Boolean = inner.replaceIfExpired(s)
}

final class SessionsBackends(inner: Backends, val sessions: QuerySessions) extends Backends {
  def mode: String = inner.mode
  def reader: GraphReader = inner.reader
  def bundles: EvidenceBundles = inner.bundles
  def llm: LlmPort = inner.llm
  def substituteLlm: Boolean = inner.substituteLlm
  def semantic(cfg: org.scholarchain.core.ScholarChainConfig, wrap: VectorStore => VectorStore) =
    inner.semantic(cfg, wrap)
}

/** Phase 10 wave 4, repair round 1: M1 (idempotency claim without a job), M2 (one retry layer), M3
  * (a half-open trial that is interrupted), M4 (evidence writes that fail) and the log lines (m4).
  */
class RepairRound1Spec extends munit.FunSuite {

  import TestKit.{query, Q}

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(120, "s")

  private val KeyHeader = "Idempotency-Key"

  private def withFlaky[T](
      llm: LlmPort = TestKit.replay(),
      env: Map[String, String] = Map.empty,
      clock: Clock = SystemClock
  )(f: (Harness, FlakySessions) => T): T = {
    var flaky: FlakySessions = null
    Harness.run(
      env = env,
      llm = llm,
      clock = clock,
      backends = Some { c =>
        val b = new FixtureBackends(TestKit.world, llm, c)
        flaky = new FlakySessions(b.sessions)
        new SessionsBackends(b, flaky)
      }
    )(h => f(h, flaky))
  }

  /** munit's `intercept` lets an interrupt or a fatal error through, so catch them here. */
  private def thrown[E <: Throwable](body: => Any)(using ct: scala.reflect.ClassTag[E]): E =
    try {
      body
      fail("nothing was thrown, expected " + ct.runtimeClass.getSimpleName)
    } catch {
      case e: Throwable if ct.runtimeClass.isInstance(e) => e.asInstanceOf[E]
    }

  private def jobState(h: Harness, jobId: String): String = {
    val r = h.get("/v1/jobs/" + jobId)
    if (r.status == 200) r.json("state").str else "HTTP " + r.status
  }

  // ------------------------------------------------------------------------------ M1

  test("M1a: the claim is stored, the job create fails; a retry with the same key gets a job") {
    val llm = new ControlledLlm(TestKit.replay())
    withFlaky(llm) { (h, flaky) =>
      flaky.failJobCreate = true
      val first = h.post("/v1/query", query(Q.ByYear, "async"), KeyHeader -> "orphan-a")
      assert(first.status >= 500, first.text)
      flaky.failJobCreate = false
      val retry = h.post("/v1/query", query(Q.ByYear, "async"), KeyHeader -> "orphan-a")
      assertEquals(retry.status, 202, retry.text)
      val jobId = retry.json("jobId").str
      assert(
        Harness.eventually()(jobState(h, jobId) == "SUCCEEDED"),
        "the job exists and completes: " + jobState(h, jobId)
      )
      assertEquals(flaky.jobsCreated.get(), 1)
      assertEquals(llm.calls.get(), 2, "one job ran")
      // and the key replays that job from now on
      val again = h.post("/v1/query", query(Q.ByYear, "async"), KeyHeader -> "orphan-a")
      assertEquals(again.json("jobId").str, jobId)
      assertEquals(again.header("Idempotent-Replayed"), Some("true"))
    }
  }

  test("M1b/c: the caller's own claim read back as Existing is Claimed: the job is started") {
    withFlaky() { (h, flaky) =>
      flaky.ownClaimReadsAsExisting = true
      val r = h.post("/v1/query", query(Q.ByYear), KeyHeader -> "own-claim")
      assertEquals(r.status, 200, r.text)
      assertEquals(r.header("Idempotent-Replayed"), None, "not a replay")
      assertEquals(jobState(h, r.json("jobId").str), "SUCCEEDED")
      assertEquals(flaky.jobsCreated.get(), 1)
      assert(
        !h.log.lines.exists(_.contains("job-recreated")),
        "no recovery: the claim was the caller's own"
      )
    }
  }

  test("M1b: concurrent replayers after an orphaned claim create exactly one job") {
    val llm = new ControlledLlm(TestKit.replay())
    val n = 12
    withFlaky(
      llm,
      env = Map(
        "SCHOLARCHAIN_SERVICES_QUERY_THREADS" -> "4",
        "SCHOLARCHAIN_SERVICES_QUERY_QUEUE" -> "16"
      )
    ) { (h, flaky) =>
      flaky.failJobCreate = true
      assert(
        h.post("/v1/query", query(Q.ByYear), KeyHeader -> "orphan-race").status >= 500
      ) // the process "died" between claim and create
      flaky.failJobCreate = false
      val pool = Executors.newFixedThreadPool(n)
      try {
        val start = new CountDownLatch(1)
        val tasks = (1 to n).map { _ =>
          pool.submit(new java.util.concurrent.Callable[Resp] {
            def call(): Resp = {
              start.await()
              h.post("/v1/query", query(Q.ByYear), KeyHeader -> "orphan-race")
            }
          })
        }
        start.countDown()
        val rs = tasks.map(_.get(60, TimeUnit.SECONDS))
        assert(rs.forall(r => r.status == 200 || r.status == 202), rs.map(_.status).toString)
        assertEquals(rs.map(_.json("jobId").str).distinct.size, 1)
        assertEquals(flaky.jobsCreated.get(), 1, "exactly one job was created")
        val jobId = rs.head.json("jobId").str
        assert(Harness.eventually()(jobState(h, jobId) == "SUCCEEDED"))
        assertEquals(llm.calls.get(), 2, "the model ran for one job only")
      } finally pool.shutdownNow()
    }
  }

  test("M1d: a claim that outlives its job: the replay recreates the job and it completes") {
    val clock = new ManualClock
    val llm = new ControlledLlm(TestKit.replay())
    withFlaky(
      llm,
      env = Map("SCHOLARCHAIN_SERVICES_IDEMPOTENCY_TTL_SECONDS" -> "400000"),
      clock = clock
    ) { (h, flaky) =>
      val first = h.post("/v1/query", query(Q.ByYear), KeyHeader -> "outlives")
      assertEquals(first.status, 200, first.text)
      val jobId = first.json("jobId").str
      clock.advance((h.app.cfg.rag.runtime.sessionTtlSeconds + 10L) * 1000L)
      assertEquals(h.get("/v1/jobs/" + jobId).status, 404, "the job expired, the claim did not")
      val again = h.post("/v1/query", query(Q.ByYear), KeyHeader -> "outlives")
      assertEquals(again.status, 200, again.text)
      assertEquals(again.json("jobId").str, jobId)
      assertEquals(jobState(h, jobId), "SUCCEEDED")
      // the expired item blocks the conditional create, so the job was replaced, not created
      assertEquals(flaky.jobsCreated.get(), 1)
      assert(h.log.lines.exists(_.contains("job-recreated")), "the recreation is logged")
      assertEquals(h.log.lines.count(_.contains("query-accepted")), 2, "both starts are logged")
    }
  }

  // ------------------------------------------------------------------------------ M2

  private val transient: () => Throwable = () =>
    SdkClientException.builder().message("connection reset").cause(new IOException("reset")).build()

  /** A DynamoDB client whose every call fails transiently, counting the calls. */
  private def failingDynamo(calls: AtomicInteger): DynamoDbClient =
    Proxy
      .newProxyInstance(
        getClass.getClassLoader,
        Array[Class[?]](classOf[DynamoDbClient]),
        new InvocationHandler {
          def invoke(p: Object, m: Method, args: Array[Object]): Object =
            m.getName match {
              case "getItem" | "putItem" | "updateItem" | "batchWriteItem" | "query" =>
                calls.incrementAndGet()
                throw transient()
              case "toString" => "FailingDynamo"
              case "hashCode" => Integer.valueOf(System.identityHashCode(p))
              case "equals"   => java.lang.Boolean.valueOf(p eq args(0))
              case other      => throw new UnsupportedOperationException(other)
            }
        }
      )
      .asInstanceOf[DynamoDbClient]

  test("M2: the AWS backends are wired with a single-attempt storage policy") {
    val cfg = TestKit.cfg()
    assert(cfg.storage.retry.maxAttempts > 1, "the storage default is a multi-attempt policy")
    val aws = new AwsBackends(cfg, Map.empty, SystemClock)
    assertEquals(aws.storageRetry.maxAttempts, 1)
    assertEquals(AwsBackends.storageRetry(cfg).maxAttempts, 1)
  }

  test("M2: a storage adapter under the guard: attempts within services.retry.maxAttempts") {
    val cfg = TestKit.cfg()
    val clock = new ManualClock
    val guards = new Guards(cfg, clock, _ => (), () => 0.5)
    val calls = new AtomicInteger(0)
    val table = new DynamoItemTable(
      failingDynamo(calls),
      "test-table",
      TableSchemas.QuerySession,
      cfg.storage.batch.dynamoWrite,
      AwsBackends.storageRetry(
        cfg,
        new org.scholarchain.storage.Sleeper {
          def sleep(ms: Long): Unit = ()
        }
      )
    )
    val sessions = GuardedPorts.wrap(
      classOf[QuerySessions],
      new TableQuerySessions(table, () => clock.instant()),
      guards(Downstream.Tables),
      _ == "get"
    )
    val max = cfg.services.retry.maxAttempts
    Deadline.within(clock.nowMillis() + 60000L) {
      intercept[Throwable](sessions.get("sc-job:v1:" + "a" * 64))
    }
    assertEquals(calls.get(), max, "a guarded read: at most services.retry.maxAttempts in all")

    // a conditional write is never retried, by the guard or by storage
    calls.set(0)
    val rec = SessionRecord("sc-job:v1:" + "b" * 64, 1700000000L, 1700086400L, "{}")
    Deadline.within(clock.nowMillis() + 60000L) {
      intercept[Throwable](sessions.create(rec))
    }
    assertEquals(calls.get(), 1, "a conditional put is attempted once")
  }

  // ------------------------------------------------------------------------------ M3

  test("M3: an interrupted half-open trial releases the trial and counts as a failure") {
    val clock = new ManualClock
    val retry = RetryConfig(2, 1, 5)
    val g = new DownstreamGuard(
      Downstream.Tables,
      new CircuitBreaker("tables", 1, 1000, clock),
      retry,
      100,
      clock,
      _ => (),
      () => 0.5
    )
    intercept[IllegalStateException](
      g.call(idempotentRead = false)(throw new IllegalStateException("down"))
    )
    assertEquals(g.breaker.state, BreakerState.Open)
    clock.advance(1000)
    assertEquals(g.breaker.state, BreakerState.HalfOpen)
    // the watchdog cancels the trial with cancel(true)
    thrown[InterruptedException](
      g.call(idempotentRead = true)(throw new InterruptedException("cancelled"))
    )
    assert(Thread.interrupted(), "the interrupt flag of the thread is restored")
    assertEquals(g.breaker.state, BreakerState.Open, "the failed trial re-opened the breaker")
    clock.advance(1000)
    assertEquals(g.call(idempotentRead = true)("recovered"), "recovered", "a new trial runs")
    assertEquals(g.breaker.state, BreakerState.Closed)
  }

  test("M3: a fatal error during the trial releases it too") {
    val clock = new ManualClock
    val b = new CircuitBreaker("graph", 1, 1000, clock)
    val g = new DownstreamGuard(
      Downstream.Graph,
      b,
      RetryConfig(2, 1, 5),
      100,
      clock,
      _ => (),
      () => 0.5
    )
    b.failure()
    clock.advance(1000)
    thrown[StackOverflowError](g.call(idempotentRead = true)(throw new StackOverflowError))
    assertEquals(b.state, BreakerState.Open)
    clock.advance(1000)
    assert(b.tryAcquire(), "the trial can run again")
  }

  test("M3: the model guard releases the trial when the call is interrupted") {
    val clock = new ManualClock
    val b = new CircuitBreaker("llm", 1, 1000, clock)
    val g = new DownstreamGuard(
      Downstream.Llm,
      b,
      RetryConfig(2, 1, 5),
      100,
      clock,
      _ => (),
      () => 0.5
    )
    val llm = new GuardedLlm(
      new LlmPort {
        def complete(r: LlmRequest): Either[LlmFailure, LlmReply] =
          throw new InterruptedException("cancelled")
      },
      g
    )
    b.failure()
    clock.advance(1000)
    thrown[InterruptedException](llm.complete(null))
    assert(Thread.interrupted(), "the interrupt flag is restored")
    clock.advance(1000)
    assert(b.tryAcquire(), "the trial can run again")
  }

  // ------------------------------------------------------------------------------ M4

  private def withFaults[T](f: (Harness, FaultyBackends) => T): T = {
    var faults: FaultyBackends = null
    Harness.run(backends = Some { c =>
      faults = new FaultyBackends(new FixtureBackends(TestKit.world, TestKit.replay(), c))
      faults
    })(h => f(h, faults))
  }

  test("M4: a successful query carries no evidence-persistence field") {
    Harness.run() { h =>
      val r = h.post("/v1/query", query(Q.ByYear))
      assertEquals(r.status, 200)
      assert(r.json.obj.get("evidencePersisted").isEmpty)
    }
  }

  test("M4: an audit write that fails: logged, counted, and shown on the sync response") {
    withFaults { (h, faults) =>
      faults.bundlesFault.only = _ == "write"
      faults.bundlesFault.failure = Some(() => new IllegalStateException("table-secret-detail"))
      val r = h.post("/v1/query", query(Q.ByYear))
      assertEquals(r.status, 200, r.text)
      assertEquals(r.json("state").str, "SUCCEEDED")
      assertEquals(r.json("evidencePersisted").bool, false)
      assertEquals(r.json("evidenceNotPersisted").arr.map(_.str).toList, List("audit"))
      val example = ujson.read(
        java.nio.file.Files.readString(
          TestKit.root.resolve(
            "modules/services/src/test/resources/contracts/" +
              "query-sync-evidence-not-persisted.response.json"
          )
        )
      )
      assertEquals(r.json.obj.keySet, example.obj.keySet, "the contract example has the shape")
      val line = h.log.lines
        .find(_.contains("evidence-not-persisted"))
        .getOrElse(fail("no evidence-not-persisted line: " + h.log.lines))
      val j = ujson.read(line)
      assertEquals(j("queryId").str, r.json("queryId").str)
      assertEquals(j("jobId").str, r.json("jobId").str)
      assertEquals(j("requestId").str, r.header("X-Request-Id").get)
      assertEquals(j("traceId").str, r.header("X-Trace-Id").get)
      assert(line.contains("audit"))
      assert(line.contains("IllegalStateException"), "the failure kind, by class name")
      assert(!line.contains("table-secret-detail"), "never the message")
      assertEquals(h.get("/metrics").json("evidenceWriteFailures")("audit").num.toInt, 1)
      // the job result shows it too, and the answer is still there
      val res = h.get("/v1/jobs/" + r.json("jobId").str + "/result")
      assertEquals(res.status, 200)
      assertEquals(res.json("evidencePersisted").bool, false)
      assert(res.json.obj.contains("answer"))
    }
  }

  test("M4: an evidence-item write that fails: logged, counted, and shown") {
    withFaults { (h, faults) =>
      faults.bundlesFault.only = _ == "writeItems"
      faults.bundlesFault.failure = Some(() => new IllegalStateException("boom"))
      val r = h.post("/v1/query", query(Q.ByYear))
      assertEquals(r.status, 200, r.text)
      assertEquals(r.json("evidencePersisted").bool, false)
      assertEquals(r.json("evidenceNotPersisted").arr.map(_.str).toList, List("items"))
      assert(h.log.lines.exists(l => l.contains("evidence-not-persisted") && l.contains("items")))
      assertEquals(h.get("/metrics").json("evidenceWriteFailures")("items").num.toInt, 1)
      assertEquals(h.get("/v1/explain/" + r.json("queryId").str).status, 200, "the audit is there")
    }
  }

  // ------------------------------------------------------------------------------ m4 and the log line

  test("m4: one query-accepted line per accepted query carries the four IDs and no question") {
    Harness.run() { h =>
      val r = h.post("/v1/query", query(Q.ByYear, "async"))
      assertEquals(r.status, 202)
      val lines = h.log.lines.filter(_.contains("query-accepted"))
      assertEquals(lines.size, 1)
      val j = ujson.read(lines.head)
      assertEquals(j("queryId").str, r.json("queryId").str)
      assertEquals(j("jobId").str, r.json("jobId").str)
      assertEquals(j("requestId").str, r.header("X-Request-Id").get)
      assertEquals(j("traceId").str, r.header("X-Trace-Id").get)
      assert(!lines.head.contains(Q.ByYear), "never the question text")
    }
  }

  test("m4: the job-failed line carries jobId, queryId, requestId and traceId") {
    withFaults { (h, faults) =>
      assertEquals(h.get("/readyz").status, 200)
      faults.graphFault.failure = Some(() => new IllegalStateException("the snapshot is gone"))
      val r = h.post("/v1/query", query(Q.ByYear, "async"))
      val jobId = r.json("jobId").str
      assert(Harness.eventually()(jobState(h, jobId) == "FAILED"))
      val line = h.log.lines
        .find(_.contains("job-failed"))
        .getOrElse(fail("no job-failed line: " + h.log.lines))
      val j = ujson.read(line)
      assertEquals(j("jobId").str, jobId)
      assertEquals(j("queryId").str, r.json("queryId").str)
      assertEquals(j("requestId").str, r.header("X-Request-Id").get)
      assertEquals(j("traceId").str, r.header("X-Trace-Id").get)
    }
  }

  test("m4: the job-write-failed line carries the four IDs") {
    withFaults { (h, faults) =>
      faults.sessionsFault.only = m => m == "save"
      faults.sessionsFault.failure = Some(() => new IllegalStateException("table down"))
      val r = h.post("/v1/query", query(Q.ByYear, "async"))
      assertEquals(r.status, 202)
      assert(Harness.eventually()(h.log.lines.exists(_.contains("job-write-failed"))))
      val j = ujson.read(h.log.lines.find(_.contains("job-write-failed")).get)
      assertEquals(j("jobId").str, r.json("jobId").str)
      assertEquals(j("queryId").str, r.json("queryId").str)
      assertEquals(j("requestId").str, r.header("X-Request-Id").get)
      assertEquals(j("traceId").str, r.header("X-Trace-Id").get)
    }
  }
}
