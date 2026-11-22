package org.scholarchain.services

import java.nio.file.{Files, Path, StandardCopyOption}
import scala.jdk.CollectionConverters.*

/** Authentication (S6), request and trace IDs (S8), health and readiness (S12), metrics (S13), and
  * that nothing secret leaves the service.
  */
class AuthHealthSpec extends munit.FunSuite {

  import TestKit.{enc, query, Q, Researcher}

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(120, "s")

  private val CallerHeader = "x-scholarchain-caller"
  private val gateway = Map("SCHOLARCHAIN_SERVICES_AUTH_MODE" -> "gateway")

  private def realProviderBackends(c: Clock): Backends =
    new Retagged(
      new FixtureBackends(TestKit.world, TestKit.replay(), c, substituteLlm = false),
      "aws-like",
      false
    )

  // ------------------------------------------------------------------------------ auth

  test(
    "gateway mode: every /v1 request without the caller header is 401 UNAUTHENTICATED with both IDs"
  ) {
    Harness.run(env = gateway, backends = Some(realProviderBackends), appEnv = keys) { h =>
      val requests: List[() => Resp] = List(
        () => h.post("/v1/query", query(Q.ByYear)),
        () => h.get("/v1/jobs/sc-job:v1:" + "0" * 64),
        () => h.get("/v1/jobs/sc-job:v1:" + "0" * 64 + "/result"),
        () => h.get("/v1/explain/sc-query:v1:" + "0" * 64),
        () => h.get("/v1/evidence/sc-evidence:v1:" + "0" * 64),
        () => h.get("/v1/graph/nodes/" + enc(Researcher)),
        () => h.get("/v1/graph/nodes/" + enc(Researcher) + "/neighbors?edgeType=AUTHORED"),
        () => h.get("/v1/no/such/route"),
        () => h.delete("/v1/query")
      )
      requests.foreach { send =>
        val r = send()
        assertEquals(r.status, 401, r.text)
        assertEquals(r.code, "UNAUTHENTICATED")
        assertEquals(r.error("retryable").bool, false)
        assertEquals(r.error("requestId").str, r.header("X-Request-Id").get)
        assertEquals(r.error("traceId").str, r.header("X-Trace-Id").get)
      }
      // empty, blank and control-character identities are not identities
      List("", "   ").foreach { v =>
        assertEquals(
          h.get("/v1/jobs/sc-job:v1:" + "0" * 64, CallerHeader -> v).status,
          401,
          "[" + v + "]"
        )
      }
      // a caller gets through
      val ok =
        h.get("/v1/jobs/sc-job:v1:" + "0" * 64, CallerHeader -> "arn:aws:iam::111111111111:user/a")
      assertEquals(ok.status, 404, "authenticated: the job is simply unknown")
      // health and metrics need no identity
      assertEquals(h.get("/healthz").status, 200)
      assertEquals(h.get("/readyz").status, 200)
      assertEquals(h.get("/metrics").status, 200)
    }
  }

  test("local mode: every request is the caller `local`, the header is ignored") {
    Harness.run() { h =>
      assertEquals(h.get("/v1/jobs/sc-job:v1:" + "0" * 64).status, 404)
      assertEquals(h.get("/v1/jobs/sc-job:v1:" + "0" * 64, CallerHeader -> "someone").status, 404)
    }
  }

  test("local mode refuses a public bind address at startup") {
    val cfg = TestKit.cfg(Map("SCHOLARCHAIN_SERVICES_HTTP_BIND_ADDRESS" -> "0.0.0.0"))
    val backends = new FixtureBackends(TestKit.world, TestKit.replay(), SystemClock)
    val e = intercept[StartupRefused](
      new ServiceApp(cfg, backends, Group.all.toSet, Map.empty, Some(TestKit.promptsRoot))
    )
    assert(e.getMessage.contains("loopback"), e.getMessage)
    // a real provider in local mode on a public address is refused by the local-mode rule itself
    val real = new Retagged(backends, "aws-like", false)
    val e2 = intercept[StartupRefused](
      new ServiceApp(cfg, real, Group.all.toSet, Map.empty, Some(TestKit.promptsRoot))
    )
    assert(e2.getMessage.contains("auth.mode=local"), e2.getMessage)
    List("10.1.2.3", "192.168.0.5", "example.com", "::").foreach { addr =>
      intercept[StartupRefused](
        new ServiceApp(
          TestKit.cfg(Map("SCHOLARCHAIN_SERVICES_HTTP_BIND_ADDRESS" -> addr)),
          backends,
          Group.all.toSet,
          Map.empty,
          Some(TestKit.promptsRoot)
        )
      )
    }
    // loopback forms start
    List("127.0.0.1", "127.1.2.3", "localhost").foreach { addr =>
      val a = new ServiceApp(
        TestKit.cfg(Map("SCHOLARCHAIN_SERVICES_HTTP_BIND_ADDRESS" -> addr)),
        backends,
        Group.all.toSet,
        Map.empty,
        Some(TestKit.promptsRoot)
      )
      a.shutdown()
    }
  }

  test("a fixture store or a substitute model is refused in gateway mode, so key checks stay on") {
    val gw = TestKit.cfg(gateway)
    val fixture = new FixtureBackends(TestKit.world, TestKit.replay(), SystemClock)
    intercept[StartupRefused](
      new ServiceApp(gw, fixture, Group.all.toSet, Map.empty, Some(TestKit.promptsRoot))
    )
    val substitute = new Retagged(fixture, "aws-like", true)
    intercept[StartupRefused](
      new ServiceApp(gw, substitute, Group.all.toSet, Map.empty, Some(TestKit.promptsRoot))
    )
    // a real provider in gateway mode starts, and its key checks run
    val app = new ServiceApp(
      gw,
      new Retagged(fixture, "aws-like", false),
      Group.all.toSet,
      Map.empty,
      Some(TestKit.promptsRoot)
    )
    try assert(app.readiness().exists(_.code.endsWith("_KEY_MISSING")))
    finally app.shutdown()
  }

  test("ServiceMain refuses a bad start with exit code 2 and a clear message") {
    val out = scala.collection.mutable.ListBuffer.empty[String]
    val publicLocal = TestKit.baseEnv ++ Map("SCHOLARCHAIN_SERVICES_HTTP_BIND_ADDRESS" -> "0.0.0.0")
    assertEquals(
      ServiceMain.start(List("--store", "fixture"), publicLocal, out += _).left.toOption,
      Some(2)
    )
    assert(out.exists(_.contains("loopback")), out.toString)

    out.clear()
    val gw = TestKit.baseEnv ++ gateway
    assertEquals(ServiceMain.start(List("--store", "fixture"), gw, out += _).left.toOption, Some(2))
    assert(out.exists(_.contains("only allowed")), out.toString)

    out.clear()
    assertEquals(
      ServiceMain.start(List("--bogus"), TestKit.baseEnv, out += _).left.toOption,
      Some(2)
    )
    assertEquals(
      ServiceMain.start(List("--store"), TestKit.baseEnv, out += _).left.toOption,
      Some(2)
    )
    assertEquals(ServiceMain.start(Nil, TestKit.baseEnv, out += _).left.toOption, Some(2))
    assertEquals(
      ServiceMain
        .start(List("--store", "fixture", "--groups", "query,nope"), TestKit.baseEnv, out += _)
        .left
        .toOption,
      Some(2)
    )
    assertEquals(
      ServiceMain.start(List("--store", "file"), TestKit.baseEnv, out += _).left.toOption,
      Some(2),
      "the file store needs its directories named"
    )
    assertEquals(
      ServiceMain
        .start(
          List("--store", "fixture"),
          Map("SCHOLARCHAIN_SERVICES_AUTH_MODE" -> "maybe"),
          out += _
        )
        .left
        .toOption,
      Some(2)
    )
  }

  test("ServiceMain starts the fixture store on a loopback port and serves") {
    val port = {
      val s = new java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
      try s.getLocalPort
      finally s.close()
    }
    val out = scala.collection.mutable.ListBuffer.empty[String]
    val env = TestKit.baseEnv ++ Map("SCHOLARCHAIN_SERVICES_HTTP_PORT" -> port.toString)
    ServiceMain.start(
      List("--store", "fixture", "--groups", "query,evidence"),
      env,
      out += _
    ) match {
      case Left(code)     => fail("did not start: " + code + " " + out)
      case Right(running) =>
        try {
          assertEquals(running.server.boundPort, port)
          val h = new Harness(running.app, running.server, new CapturingLog)
          assertEquals(h.get("/healthz").status, 200)
          assertEquals(h.get("/readyz").status, 200)
          assertEquals(
            h.get("/v1/graph/nodes/" + enc(Researcher)).status,
            404,
            "the graph group is not running"
          )
          assertEquals(h.post("/v1/query", query(Q.CoauthorBreadth)).status, 200)
          assert(out.exists(_.contains("store=fixture")), out.toString)
        } finally running.server.stop()
    }
  }

  test("the AWS store is composed from configuration without any AWS call") {
    // construction only: no table, bucket, endpoint or Region is read from code
    val cfg = TestKit.cfg(gateway)
    val aws = new AwsBackends(cfg, Map.empty, SystemClock)
    assertEquals(aws.mode, "aws")
    assert(!aws.substituteLlm)
    // the service composes over it; readiness is not asked, because it would read the graph
    val app = new ServiceApp(cfg, aws, Group.all.toSet, Map.empty, Some(TestKit.promptsRoot))
    assertEquals(app.routes.size, 10)
    app.shutdown()
  }

  // ------------------------------------------------------------------------------ ids

  test("request and trace IDs: used when valid, generated otherwise, on every response") {
    Harness.run() { h =>
      val ok = h.get(
        "/healthz",
        "X-Request-Id" -> "req-abc.123",
        "X-Amzn-Trace-Id" -> "Root=1-5759e988-bd862e3fe1be46a994272793;Parent=53995c3f42cd8ad8;Sampled=1"
      )
      assertEquals(ok.header("X-Request-Id"), Some("req-abc.123"))
      assertEquals(ok.header("X-Trace-Id"), Some("1-5759e988-bd862e3fe1be46a994272793"))
      assertEquals(ok.json("requestId").str, "req-abc.123")
      assertEquals(ok.json("traceId").str, "1-5759e988-bd862e3fe1be46a994272793")

      val w3c = h.get(
        "/healthz",
        "traceparent" -> "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
      )
      assertEquals(w3c.header("X-Trace-Id"), Some("4bf92f3577b34da6a3ce929d0e0e4736"))

      val bad = h.get(
        "/healthz",
        "X-Request-Id" -> "bad id!",
        "traceparent" -> ("00-" + "0" * 32 + "-00f067aa0ba902b7-01")
      )
      val rid = bad.header("X-Request-Id").get
      assertNotEquals(rid, "bad id!")
      assert(org.scholarchain.core.Ids.isRequestId(rid))
      val tid = bad.header("X-Trace-Id").get
      assert(tid.matches("^[0-9a-f]{32}$") && tid != "0" * 32, tid)
      assertNotEquals(
        h.get("/healthz").header("X-Request-Id"),
        h.get("/healthz").header("X-Request-Id")
      )

      // the same on errors, and in the job record
      val nf = h.get(
        "/v1/nothing",
        "X-Request-Id" -> "req-err-1",
        "traceparent" -> "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
      )
      assertEquals(nf.error("requestId").str, "req-err-1")
      assertEquals(nf.error("traceId").str, "4bf92f3577b34da6a3ce929d0e0e4736")
      assertEquals(nf.header("X-Request-Id"), Some("req-err-1"))
      val post = h.post("/v1/query", query(Q.ByYear, "async"), "X-Request-Id" -> "req-job-1")
      assertEquals(post.header("X-Request-Id"), Some("req-job-1"))
      Harness.eventually()(
        h.get("/v1/jobs/" + post.json("jobId").str).json("state").str == "SUCCEEDED"
      )
    }
  }

  test("every error path carries the request ID and the trace ID") {
    Harness.run(env = gateway, backends = Some(realProviderBackends), appEnv = keys) { h =>
      val c = CallerHeader -> "arn:aws:iam::111111111111:user/a"
      val responses = List(
        h.get("/v1/jobs/sc-job:v1:" + "0" * 64), // 401
        h.get("/v1/nothing", c), // 404
        h.delete("/v1/query", c), // 405
        h.post("/v1/query", "{", c), // 400
        h.post("/v1/query", "{}", c), // 400
        h.post("/v1/query", query(Q.ByYear, "sync", "x" -> ujson.Null), c), // 422
        h.post("/v1/query", "{\"question\":\"" + "x" * 20000 + "\"}", c), // 413
        h.get("/v1/evidence/sc-evidence:v1:" + "0" * 64, c), // 404
        h.get("/v1/graph/nodes/" + enc(Researcher) + "/neighbors", c) // 422
      )
      assertEquals(responses.map(_.status), List(401, 404, 405, 400, 400, 422, 413, 404, 422))
      responses.foreach { r =>
        val rid = r.header("X-Request-Id").getOrElse(fail("no request ID header: " + r.status))
        val tid = r.header("X-Trace-Id").getOrElse(fail("no trace ID header: " + r.status))
        assertEquals(r.error("requestId").str, rid)
        assertEquals(r.error("traceId").str, tid)
        assertEquals(
          r.error.obj.keySet.toList.sorted,
          List("code", "message", "requestId", "retryable", "traceId")
        )
        assert(r.error("code").str.nonEmpty && r.error("message").str.nonEmpty)
      }
      // and each one is in the access log with both IDs
      val access = h.log.lines.map(ujson.read(_)).filter(_("event").str == "access")
      responses.foreach { r =>
        assert(
          access.exists(a =>
            a("requestId").str == r
              .header("X-Request-Id")
              .get && a("traceId").str == r.header("X-Trace-Id").get && a("status").num == r.status
          ),
          "access line for " + r.status
        )
      }
    }
  }

  // ------------------------------------------------------------------------------ health

  private val keys =
    Map("ANTHROPIC_API_KEY" -> "fake-anthropic-value", "VOYAGE_API_KEY" -> "fake-voyage-value")

  private def copyPrompts(
      without: Set[String] = Set.empty,
      altered: Map[String, String] = Map.empty
  ): Path = {
    val dir = Files.createTempDirectory("prompts-copy")
    val src = TestKit.promptsRoot
    Files.walk(src).iterator().asScala.filter(Files.isRegularFile(_)).foreach { f =>
      val rel = src.relativize(f).toString.replace('\\', '/')
      if (!without.contains(rel)) {
        val to = dir.resolve(rel)
        Files.createDirectories(to.getParent)
        altered.get(rel) match {
          case Some(text) => Files.writeString(to, text)
          case None       => Files.copy(f, to, StandardCopyOption.REPLACE_EXISTING)
        }
      }
    }
    dir
  }

  test(
    "health versus readiness: a missing prompt file is 503 on /readyz with a reason code, 200 on /healthz"
  ) {
    val prompts = copyPrompts(without = Set("runtime/answer-synthesis.v2.md"))
    Harness.run(prompts = Some(prompts)) { h =>
      val health = h.get("/healthz")
      assertEquals(health.status, 200)
      assertEquals(health.json("status").str, "alive")
      val ready = h.get("/readyz")
      assertEquals(ready.status, 503)
      assertEquals(ready.json("status").str, "not_ready")
      val reason = ready.json("reasons").arr.find(_("code").str == "PROMPTS_MISSING").get
      assertEquals(reason("subjects").arr.map(_.str).toList, List("runtime/answer-synthesis.v2.md"))
      assert(!ready.text.contains(prompts.toString), "no host path in the response")
      assertEquals(ready.json("requestId").str, ready.header("X-Request-Id").get)
      assertEquals(ready.json("traceId").str, ready.header("X-Trace-Id").get)
      // a query is refused, not started
      val q = h.post("/v1/query", query(Q.ByYear))
      assertEquals(q.status, 503)
      assertEquals(q.code, "DEPENDENCY_UNAVAILABLE")
      assert(q.error("message").str.contains("PROMPTS_MISSING"))
      // the other routes still serve
      assertEquals(h.get("/v1/evidence/sc-evidence:v1:" + "0" * 64).status, 404)
      // the file comes back: ready again, and the query runs
      Files.copy(
        TestKit.promptsRoot.resolve("runtime/answer-synthesis.v2.md"),
        prompts.resolve("runtime/answer-synthesis.v2.md")
      )
      assertEquals(h.get("/readyz").status, 200)
      assertEquals(h.post("/v1/query", query(Q.CoauthorBreadth)).status, 200)
    }
  }

  test("a prompt file that is not what its name says is PROMPTS_INVALID") {
    val prompts =
      copyPrompts(altered = Map("runtime/query-planner.v1.md" -> "# something-else@9\nbody\n"))
    Harness.run(prompts = Some(prompts)) { h =>
      val ready = h.get("/readyz")
      assertEquals(ready.status, 503)
      val reason = ready.json("reasons").arr.find(_("code").str == "PROMPTS_INVALID").get
      assertEquals(reason("subjects").arr.map(_.str).toList, List("runtime/query-planner.v1.md"))
      assertEquals(h.get("/healthz").status, 200)
    }
  }

  test("no prompts directory at all is PROMPTS_MISSING") {
    Harness.run(prompts = None) { h =>
      val ready = h.get("/readyz")
      assertEquals(ready.status, 503)
      assert(ready.json("reasons").arr.exists(_("code").str == "PROMPTS_MISSING"))
      assertEquals(h.get("/healthz").status, 200)
    }
  }

  test("a missing key variable is a reason code with the variable NAME, never a value") {
    val others = Map("UNRELATED_SETTING" -> "an-unrelated-value-123")
    Harness.run(
      backends = Some(realProviderBackends),
      appEnv = others
    ) { h =>
      val ready = h.get("/readyz")
      assertEquals(ready.status, 503)
      val codes = ready.json("reasons").arr.map(_("code").str).toList
      assert(codes.exists(_.endsWith("_KEY_MISSING")), codes.toString)
      val subjects = ready.json("reasons").arr.flatMap(_("subjects").arr.map(_.str)).toList
      assert(
        subjects.forall(s => s == "ANTHROPIC_API_KEY" || s == "VOYAGE_API_KEY"),
        subjects.toString
      )
      assert(!ready.text.contains("an-unrelated-value-123"))
      assertEquals(h.get("/healthz").status, 200)
      val q = h.post("/v1/query", query(Q.ByYear))
      assertEquals(q.status, 503)
    }
    // with the keys present the service is ready, and the values are not echoed
    Harness.run(backends = Some(realProviderBackends), appEnv = keys) { h =>
      val ready = h.get("/readyz")
      assertEquals(ready.status, 200, ready.text)
      assert(
        !ready.text.contains("fake-anthropic-value") && !ready.text.contains("fake-voyage-value")
      )
    }
    // an empty value is not a key
    Harness.run(
      backends = Some(realProviderBackends),
      appEnv = Map("ANTHROPIC_API_KEY" -> "", "VOYAGE_API_KEY" -> "x")
    ) { h =>
      assertEquals(h.get("/readyz").status, 503)
    }
  }

  test(
    "a substitute model (fixture) does not need keys; a service without the query group needs no prompts"
  ) {
    Harness.run() { h => assertEquals(h.get("/readyz").status, 200) }
    Harness.run(groups = Set(Group.Evidence), prompts = None) { h =>
      assertEquals(h.get("/readyz").status, 200)
    }
  }

  test("the startup check: an unreadable graph is not ready, and recovers") {
    var fault: FaultyBackends = null
    Harness.run(backends = Some { c =>
      fault = new FaultyBackends(new FixtureBackends(TestKit.world, TestKit.replay(), c))
      fault.graphFault.failure = Some(() => new IllegalStateException("snapshot unreadable"))
      fault
    }) { h =>
      val ready = h.get("/readyz")
      assertEquals(ready.status, 503)
      assert(ready.json("reasons").arr.exists(_("code").str == "GRAPH_UNAVAILABLE"))
      assert(!ready.text.contains("snapshot unreadable"))
      assertEquals(h.get("/healthz").status, 200)
      fault.graphFault.clear()
      assertEquals(h.get("/readyz").status, 200)
    }
  }

  // ------------------------------------------------------------------------------ metrics

  test("metrics: requests by route and status, latency per group, jobs, breakers, queues") {
    Harness.run() { h =>
      assertEquals(h.post("/v1/query", query(Q.CoauthorBreadth)).status, 200)
      h.get("/v1/evidence/sc-evidence:v1:" + "0" * 64)
      h.get("/v1/nothing")
      val m = h.get("/metrics")
      assertEquals(m.status, 200)
      val j = m.json
      val reqs = j("requests").arr
      assert(
        reqs.exists(r =>
          r("route").str == "POST /v1/query" && r("status").num == 200 && r("count").num >= 1
        )
      )
      assert(
        reqs.exists(r =>
          r("route").str == "GET /v1/evidence/{evidenceId}" && r("status").num == 404
        )
      )
      assert(reqs.exists(r => r("route").str == "unrouted" && r("status").num == 404))
      List("query", "evidence").foreach { g =>
        val l = j("latencyMs")(g)
        assert(l("count").num >= 1)
        assert(
          l("p50").num <= l("p95").num && l("p95").num <= l("p99").num && l("p99").num <= l(
            "max"
          ).num
        )
      }
      assertEquals(j("jobs")("SUCCEEDED").num.toInt, 1)
      assertEquals(j("jobs")("RUNNING").num.toInt, 0)
      assertEquals(
        j("breakers").obj.keySet.toList.sorted,
        List("graph", "llm", "tables", "vectors")
      )
      assert(j("breakers").obj.values.forall(_.str == "CLOSED"))
      assertEquals(j("executors").obj.keySet.toList.sorted, List("evidence", "graph", "query"))
      assertEquals(j("executors")("query")("queueCapacity").num.toInt, 16)
      assertEquals(j("executors")("query")("threads").num.toInt, 4)
      assert(!m.text.contains("127.0.0.1"), "no configuration value")
      // the same counters are logged as one structured line
      val line = ujson.read(h.app.metricsLine())
      assertEquals(line("event").str, "metrics")
      assert(line.obj.contains("requests") && line.obj.contains("breakers"))
    }
  }

  // ------------------------------------------------------------------------------ secrets

  test(
    "no key value, full caller identity or environment value appears in any response or log line"
  ) {
    val secret1 = "sk-ant-SECRET-VALUE-0001"
    val secret2 = "pa-SECRET-VALUE-0002"
    val envValue = "env-value-XYZ-0003"
    val identity = "arn:aws:iam::123456789012:user/alice-IDENTITY-0004"
    val env = Map(
      "ANTHROPIC_API_KEY" -> secret1,
      "VOYAGE_API_KEY" -> secret2,
      "SOME_OTHER_ENV" -> envValue,
      "SCHOLARCHAIN_SECRETISH" -> envValue
    )
    val forbidden = List(secret1, secret2, envValue, identity, "alice-IDENTITY")
    Harness.run(env = gateway, backends = Some(realProviderBackends), appEnv = env) { h =>
      val c = CallerHeader -> identity
      val key = "Idempotency-Key" -> "leak-check-1"
      val post = h.post("/v1/query", query(Q.CoauthorBreadth), c, key)
      val jobId = post.json("jobId").str
      val queryId = post.json("queryId").str
      val evidenceId = post.json("answer")("claims").arr.head("evidenceIds").arr.head.str
      val responses = List(
        post,
        h.post("/v1/query", query(Q.CoauthorBreadth), c, key),
        h.post("/v1/query", query(Q.ByYear), c, key), // 409
        h.post("/v1/query", "{", c),
        h.get("/v1/jobs/" + jobId, c),
        h.get("/v1/jobs/" + jobId + "/result", c),
        h.get("/v1/explain/" + queryId, c),
        h.get("/v1/evidence/" + enc(evidenceId), c),
        h.get("/v1/graph/nodes/" + enc(Researcher), c),
        h.get("/v1/graph/nodes/" + enc(Researcher) + "/neighbors?edgeType=COAUTHORED_WITH", c),
        h.get("/v1/jobs/" + jobId), // 401
        h.get("/healthz"),
        h.get("/readyz"),
        h.get("/metrics"),
        h.get("/v1/nothing", c)
      )
      responses.foreach { r =>
        val everything = r.text + "\n" + r.headerLines.mkString("\n")
        forbidden.foreach(f =>
          assert(!everything.contains(f), "response " + r.status + " leaks " + f)
        )
      }
      val logs = h.log.lines.mkString("\n")
      assert(logs.nonEmpty)
      forbidden.foreach(f => assert(!logs.contains(f), "a log line leaks " + f))
      // the log has the hash prefix of the caller, which is not the identity
      val prefix = org.scholarchain.core.Hashing
        .callerHash(identity)
        .stripPrefix("sha256:")
        .take(Caller.PrefixChars)
      assert(logs.contains(prefix), "the caller is logged as a sha256 prefix")
      assert(
        !logs.contains(org.scholarchain.core.Hashing.callerHash(identity).stripPrefix("sha256:")),
        "not the full hash"
      )
      // the question text is not logged either
      assert(!logs.contains(Q.CoauthorBreadth))
    }
  }

  test("the Caller never prints its identity") {
    val c = Caller.of("arn:aws:iam::1:user/secret-person")
    assert(!c.toString.contains("secret-person"))
    assertEquals(c.logPrefix.length, Caller.PrefixChars)
    assert(Caller.valid("a") && !Caller.valid("") && !Caller.valid(" ") && !Caller.valid("a\nb"))
    assert(!Caller.valid("x" * (Caller.MaxIdentityChars + 1)))
  }
}
