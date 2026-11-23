package org.scholarchain.core

import upickle.default.ReadWriter

import java.io.File
import java.time.Instant

/** Phase 10, wave 0: the `services` configuration, the query and job ID helpers, the canonical body
  * hash, QueryConstraints, the job and idempotency records, and the `rag-audit@1` record in core.
  */
class Phase10Spec extends munit.FunSuite {

  // ----- configuration -------------------------------------------------------------------------

  // Obviously fake values, supplied only through the injected map (same set as ConfigSpec).
  private val fullEnv: Map[String, String] = Map(
    "SCHOLARCHAIN_AWS_REGION" -> "test-region-1",
    "SCHOLARCHAIN_BUCKET_RAW" -> "test-raw-bucket",
    "SCHOLARCHAIN_BUCKET_CURATED" -> "test-data-bucket",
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
    "SCHOLARCHAIN_EMBEDDING_MODEL_ID" -> "test-embedding-model",
    "SCHOLARCHAIN_EMBEDDING_DIMENSION" -> "8",
    "SCHOLARCHAIN_VOYAGE_SECRET_ID" -> "test/voyage-secret-id"
  )

  private def cfg(env: Map[String, String] = Map.empty): ScholarChainConfig =
    ConfigLoader.load(fullEnv ++ env) match {
      case Right(c) => c
      case Left(es) => fail("expected a valid configuration, got " + es)
    }

  private def assertConfigRejected(env: Map[String, String], fragment: String): Unit =
    ConfigLoader.load(fullEnv ++ env) match {
      case Left(es) =>
        assert(
          es.exists(_.contains(fragment)),
          "expected a violation containing '" + fragment + "', got " + es
        )
      case Right(_) => fail("expected a violation containing '" + fragment + "', but it loaded")
    }

  test("services defaults are the Phase 10 table, plus the R-10 keys") {
    val s = cfg().services
    assertEquals(s.http, ServicesHttpConfig(8080, "0.0.0.0", 16384, 5000))
    assertEquals(s.auth.mode, AuthMode.GatewayAuth)
    assertEquals(s.query, ServicesQueryConfig(4, 16, 60000))
    assertEquals(s.evidence, ServicesEvidenceConfig(4, 64, 5000, 2000))
    assertEquals(s.graph, ServicesGraphConfig(2, 16, 15000, 50))
    assertEquals(s.downstream, ServicesDownstreamConfig(5000, 3000, 120000))
    assertEquals(s.jobs.staleAfterMs, 300000)
    assertEquals(s.idempotency.ttlSeconds, 86400L)
    assertEquals(s.retry, RetryConfig(2, 100L, 1000L))
    assertEquals(s.breaker, ServicesBreakerConfig(5, 30000))
    assertEquals(s.metrics.logIntervalMs, 60000)
  }

  private val overrides: List[(String, String, ScholarChainConfig => Any, Any)] = List(
    ("SCHOLARCHAIN_SERVICES_HTTP_PORT", "9090", _.services.http.port, 9090),
    (
      "SCHOLARCHAIN_SERVICES_HTTP_BIND_ADDRESS",
      "127.0.0.1",
      _.services.http.bindAddress,
      "127.0.0.1"
    ),
    ("SCHOLARCHAIN_SERVICES_HTTP_MAX_BODY_BYTES", "1000", _.services.http.maxBodyBytes, 1000),
    ("SCHOLARCHAIN_SERVICES_AUTH_MODE", "local", _.services.auth.mode, AuthMode.LocalAuth),
    ("SCHOLARCHAIN_SERVICES_QUERY_THREADS", "8", _.services.query.threads, 8),
    ("SCHOLARCHAIN_SERVICES_QUERY_QUEUE", "32", _.services.query.queue, 32),
    ("SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS", "30000", _.services.query.syncTimeoutMs, 30000),
    ("SCHOLARCHAIN_SERVICES_EVIDENCE_THREADS", "6", _.services.evidence.threads, 6),
    ("SCHOLARCHAIN_SERVICES_EVIDENCE_QUEUE", "7", _.services.evidence.queue, 7),
    ("SCHOLARCHAIN_SERVICES_EVIDENCE_TIMEOUT_MS", "6000", _.services.evidence.timeoutMs, 6000),
    (
      "SCHOLARCHAIN_SERVICES_EVIDENCE_MAX_SUPPORT_CHARS",
      "500",
      _.services.evidence.maxSupportChars,
      500
    ),
    ("SCHOLARCHAIN_SERVICES_GRAPH_THREADS", "3", _.services.graph.threads, 3),
    ("SCHOLARCHAIN_SERVICES_GRAPH_QUEUE", "9", _.services.graph.queue, 9),
    ("SCHOLARCHAIN_SERVICES_GRAPH_TIMEOUT_MS", "20000", _.services.graph.timeoutMs, 20000),
    ("SCHOLARCHAIN_SERVICES_GRAPH_MAX_PAGE_SIZE", "25", _.services.graph.maxPageSize, 25),
    (
      "SCHOLARCHAIN_SERVICES_DOWNSTREAM_VECTORS_TIMEOUT_MS",
      "4000",
      _.services.downstream.vectorsTimeoutMs,
      4000
    ),
    (
      "SCHOLARCHAIN_SERVICES_DOWNSTREAM_TABLES_TIMEOUT_MS",
      "2000",
      _.services.downstream.tablesTimeoutMs,
      2000
    ),
    (
      "SCHOLARCHAIN_SERVICES_DOWNSTREAM_LLM_TIMEOUT_MS",
      "100000",
      _.services.downstream.llmTimeoutMs,
      100000
    ),
    ("SCHOLARCHAIN_SERVICES_JOBS_STALE_AFTER_MS", "400000", _.services.jobs.staleAfterMs, 400000),
    (
      "SCHOLARCHAIN_SERVICES_IDEMPOTENCY_TTL_SECONDS",
      "3600",
      _.services.idempotency.ttlSeconds,
      3600L
    ),
    ("SCHOLARCHAIN_SERVICES_RETRY_MAX_ATTEMPTS", "3", _.services.retry.maxAttempts, 3),
    ("SCHOLARCHAIN_SERVICES_RETRY_BASE_DELAY_MS", "50", _.services.retry.baseDelayMs, 50L),
    ("SCHOLARCHAIN_SERVICES_RETRY_MAX_DELAY_MS", "500", _.services.retry.maxDelayMs, 500L),
    (
      "SCHOLARCHAIN_SERVICES_BREAKER_FAILURE_THRESHOLD",
      "3",
      _.services.breaker.failureThreshold,
      3
    ),
    ("SCHOLARCHAIN_SERVICES_BREAKER_OPEN_MS", "1000", _.services.breaker.openMs, 1000),
    (
      "SCHOLARCHAIN_SERVICES_METRICS_LOG_INTERVAL_MS",
      "5000",
      _.services.metrics.logIntervalMs,
      5000
    )
  )

  overrides.foreach { case (variable, value, read, expected) =>
    test("services: " + variable + " overrides its key") {
      assertEquals(read(cfg(Map(variable -> value))), expected)
    }
  }

  test("services: every key in scholarchain.conf has an environment override") {
    // 3 http, 1 auth, 3 query, 4 evidence, 4 graph, 3 downstream, 1 jobs, 1 idempotency,
    // 3 retry, 2 breaker, 1 metrics
    assertEquals(overrides.size, 26)
    assertEquals(overrides.map(_._1).distinct.size, 26)
  }

  private val nonPositive: List[(String, String)] = List(
    "SCHOLARCHAIN_SERVICES_HTTP_MAX_BODY_BYTES" -> "services.http.maxBodyBytes",
    "SCHOLARCHAIN_SERVICES_QUERY_THREADS" -> "services.query.threads",
    "SCHOLARCHAIN_SERVICES_QUERY_QUEUE" -> "services.query.queue",
    "SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS" -> "services.query.syncTimeoutMs",
    "SCHOLARCHAIN_SERVICES_EVIDENCE_THREADS" -> "services.evidence.threads",
    "SCHOLARCHAIN_SERVICES_EVIDENCE_QUEUE" -> "services.evidence.queue",
    "SCHOLARCHAIN_SERVICES_EVIDENCE_TIMEOUT_MS" -> "services.evidence.timeoutMs",
    "SCHOLARCHAIN_SERVICES_EVIDENCE_MAX_SUPPORT_CHARS" -> "services.evidence.maxSupportChars",
    "SCHOLARCHAIN_SERVICES_GRAPH_THREADS" -> "services.graph.threads",
    "SCHOLARCHAIN_SERVICES_GRAPH_QUEUE" -> "services.graph.queue",
    "SCHOLARCHAIN_SERVICES_GRAPH_TIMEOUT_MS" -> "services.graph.timeoutMs",
    "SCHOLARCHAIN_SERVICES_GRAPH_MAX_PAGE_SIZE" -> "services.graph.maxPageSize",
    "SCHOLARCHAIN_SERVICES_DOWNSTREAM_VECTORS_TIMEOUT_MS" -> "services.downstream.vectorsTimeoutMs",
    "SCHOLARCHAIN_SERVICES_DOWNSTREAM_TABLES_TIMEOUT_MS" -> "services.downstream.tablesTimeoutMs",
    "SCHOLARCHAIN_SERVICES_DOWNSTREAM_LLM_TIMEOUT_MS" -> "services.downstream.llmTimeoutMs",
    "SCHOLARCHAIN_SERVICES_JOBS_STALE_AFTER_MS" -> "services.jobs.staleAfterMs",
    "SCHOLARCHAIN_SERVICES_IDEMPOTENCY_TTL_SECONDS" -> "services.idempotency.ttlSeconds",
    "SCHOLARCHAIN_SERVICES_RETRY_MAX_ATTEMPTS" -> "services.retry.maxAttempts",
    "SCHOLARCHAIN_SERVICES_RETRY_BASE_DELAY_MS" -> "services.retry.baseDelayMs",
    "SCHOLARCHAIN_SERVICES_BREAKER_FAILURE_THRESHOLD" -> "services.breaker.failureThreshold",
    "SCHOLARCHAIN_SERVICES_BREAKER_OPEN_MS" -> "services.breaker.openMs",
    "SCHOLARCHAIN_SERVICES_METRICS_LOG_INTERVAL_MS" -> "services.metrics.logIntervalMs"
  )

  nonPositive.foreach { case (variable, key) =>
    test("services validation: " + key + " must be positive") {
      assertConfigRejected(Map(variable -> "0"), key)
      assertConfigRejected(Map(variable -> "-1"), key)
    }
  }

  test("services validation: http.port is 1 to 65535") {
    assertConfigRejected(Map("SCHOLARCHAIN_SERVICES_HTTP_PORT" -> "0"), "services.http.port")
    assertConfigRejected(Map("SCHOLARCHAIN_SERVICES_HTTP_PORT" -> "65536"), "services.http.port")
    assertEquals(cfg(Map("SCHOLARCHAIN_SERVICES_HTTP_PORT" -> "1")).services.http.port, 1)
    assertEquals(cfg(Map("SCHOLARCHAIN_SERVICES_HTTP_PORT" -> "65535")).services.http.port, 65535)
  }

  test("services validation: auth.mode is exactly gateway or local, bindAddress is non-empty") {
    assertConfigRejected(Map("SCHOLARCHAIN_SERVICES_AUTH_MODE" -> "open"), "services.auth.mode")
    assertConfigRejected(Map("SCHOLARCHAIN_SERVICES_AUTH_MODE" -> "Gateway"), "services.auth.mode")
    assertConfigRejected(Map("SCHOLARCHAIN_SERVICES_AUTH_MODE" -> ""), "services.auth.mode")
    assertConfigRejected(
      Map("SCHOLARCHAIN_SERVICES_HTTP_BIND_ADDRESS" -> ""),
      "services.http.bindAddress"
    )
    assertEquals(AuthMode.values.map(_.wire), List("gateway", "local"))
  }

  test("services validation: retry.baseDelayMs <= retry.maxDelayMs") {
    assertConfigRejected(
      Map("SCHOLARCHAIN_SERVICES_RETRY_BASE_DELAY_MS" -> "2000"),
      "services.retry.baseDelayMs must be <= services.retry.maxDelayMs"
    )
    assertEquals(
      cfg(
        Map(
          "SCHOLARCHAIN_SERVICES_RETRY_BASE_DELAY_MS" -> "1000",
          "SCHOLARCHAIN_SERVICES_RETRY_MAX_DELAY_MS" -> "1000"
        )
      ).services.retry.maxDelayMs,
      1000L
    )
  }

  test("P5: services.graph.timeoutMs stays longer than rag.limits.graphTimeoutMs") {
    val key = "services.graph.timeoutMs must be greater than rag.limits.graphTimeoutMs"
    assertConfigRejected(Map("SCHOLARCHAIN_SERVICES_GRAPH_TIMEOUT_MS" -> "10000"), key)
    assertConfigRejected(Map("SCHOLARCHAIN_RAG_LIMITS_GRAPH_TIMEOUT_MS" -> "15000"), key)
    assertEquals(
      cfg(Map("SCHOLARCHAIN_SERVICES_GRAPH_TIMEOUT_MS" -> "10001")).services.graph.timeoutMs,
      10001
    )
  }

  test("services validation: evidence.timeoutMs > downstream.tablesTimeoutMs") {
    assertConfigRejected(
      Map("SCHOLARCHAIN_SERVICES_EVIDENCE_TIMEOUT_MS" -> "3000"),
      "services.evidence.timeoutMs must be greater than services.downstream.tablesTimeoutMs"
    )
    assertConfigRejected(
      Map("SCHOLARCHAIN_SERVICES_DOWNSTREAM_TABLES_TIMEOUT_MS" -> "5000"),
      "services.evidence.timeoutMs must be greater than services.downstream.tablesTimeoutMs"
    )
  }

  test("services validation: jobs.staleAfterMs exceeds syncTimeoutMs and twice llmTimeoutMs") {
    assertConfigRejected(
      Map("SCHOLARCHAIN_SERVICES_JOBS_STALE_AFTER_MS" -> "60000"),
      "services.jobs.staleAfterMs must be greater than services.query.syncTimeoutMs"
    )
    assertConfigRejected(
      Map("SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS" -> "300000"),
      "services.jobs.staleAfterMs must be greater than services.query.syncTimeoutMs"
    )
    assertConfigRejected(
      Map("SCHOLARCHAIN_SERVICES_DOWNSTREAM_LLM_TIMEOUT_MS" -> "150000"),
      "services.jobs.staleAfterMs must be greater than 2 * services.downstream.llmTimeoutMs"
    )
    assertConfigRejected(
      Map("SCHOLARCHAIN_SERVICES_JOBS_STALE_AFTER_MS" -> "240000"),
      "services.jobs.staleAfterMs must be greater than 2 * services.downstream.llmTimeoutMs"
    )
  }

  /** The directory tree above the sbt launch directory, searched for a repository file. */
  private def repoFile(rel: String): File = {
    var d: File = new File(System.getProperty("user.dir")).getAbsoluteFile
    var found: Option[File] = None
    while (found.isEmpty && d != null) {
      val f = new File(d, rel)
      if (f.isFile) found = Some(f)
      d = d.getParentFile
    }
    found.getOrElse(fail("cannot find " + rel + " above " + System.getProperty("user.dir")))
  }

  private def terraformDefault(rel: String, variable: String): Int = {
    val src = scala.io.Source.fromFile(repoFile(rel), "UTF-8")
    val text =
      try src.mkString
      finally src.close()
    val re = ("(?s)variable\\s+\"" + variable + "\"\\s*\\{[^}]*?default\\s*=\\s*([0-9]+)").r
    re.findFirstMatchIn(text)
      .map(_.group(1).toInt)
      .getOrElse(fail(rel + " has no numeric default for " + variable))
  }

  test("services.http.port default equals Terraform's api_port default in every declaration") {
    val port = cfg().services.http.port
    assertEquals(port, 8080)
    List(
      "infra/terraform/modules/network/variables.tf",
      "infra/terraform/modules/runtime_compute/variables.tf",
      "infra/terraform/envs/course/variables.tf"
    ).foreach(f => assertEquals(terraformDefault(f, "api_port"), port, f))
  }

  test("ServicesConfig.isLoopback is lexical and strict") {
    List("127.0.0.1", "127.1.2.3", "localhost", "LOCALHOST", "::1", "[::1]").foreach(a =>
      assert(ServicesConfig.isLoopback(a), a)
    )
    List(
      "0.0.0.0",
      "",
      "10.0.0.1",
      "127.0.0",
      "127.0.0.1.5",
      "128.0.0.1",
      "::",
      "example.com",
      null
    )
      .foreach(a => assert(!ServicesConfig.isLoopback(a), String.valueOf(a)))
  }

  // ----- IDs -----------------------------------------------------------------------------------

  private val queryId: String = StableIds.newQueryId("nonce-1", 1700000000000L)

  test("newQueryId: sc-query hash over nonce and millis, deterministic, fresh per nonce") {
    assertEquals(queryId, Hashing.hashedId("sc-query", List("nonce-1", "1700000000000")))
    assert(Ids.isQueryId(queryId))
    assertEquals(StableIds.newQueryId("nonce-1", 1700000000000L), queryId)
    assertNotEquals(StableIds.newQueryId("nonce-2", 1700000000000L), queryId)
    assertNotEquals(StableIds.newQueryId("nonce-1", 1700000000001L), queryId)
    intercept[IllegalArgumentException](StableIds.newQueryId("", 1L))
    intercept[IllegalArgumentException](StableIds.newQueryId(null, 1L))
  }

  test("newQueryId has the shape of the Phase 9 runtime query ID") {
    // Phase 9 builds `Hashing.hashedId("sc-query", question, startMillis)`; same prefix and shape.
    assert(Ids.isQueryId(Hashing.hashedId("sc-query", List("a question", "123"))))
    assert(!Ids.isQueryId(Hashing.hashedId("sc-job", List("a question", "123"))))
  }

  test("jobId: sc-job hash of the query ID, 1:1") {
    val job = StableIds.jobId(queryId)
    assertEquals(job, Hashing.hashedId("sc-job", List(queryId)))
    assert(Ids.isJobId(job))
    assert(!Ids.isQueryId(job))
    assert(!Ids.isJobId(queryId))
    assertNotEquals(StableIds.jobId(StableIds.newQueryId("nonce-2", 1L)), job)
    intercept[IllegalArgumentException](StableIds.jobId("not-a-query-id"))
    intercept[IllegalArgumentException](StableIds.jobId(job))
  }

  test("untrusted path parameters: isQueryId, isJobId, isEvidenceId, node IDs reject garbage") {
    val bad = List(
      null,
      "",
      "sc-query:v1:short",
      queryId.toUpperCase,
      queryId + "x",
      " " + queryId,
      queryId + "\n",
      "../" + queryId
    )
    bad.foreach { b =>
      assert(!Ids.isQueryId(b), String.valueOf(b))
      assert(!Ids.isJobId(b), String.valueOf(b))
    }
    assert(!Ids.isEvidenceId(queryId))
    assert(Ids.isEvidenceId(Samples.EvidenceId))
    assert(Ids.isAnyNodeId("dblp:homepages/s/JSmith"))
    assert(Ids.isAnyNodeId("openalex:W2741809807"))
    assert(!Ids.isAnyNodeId("dblp:homepages/s/JSmith' OR 1=1"))
    assert(!Ids.isAnyNodeId("MATCH (n) RETURN n"))
    assert(!Ids.isAnyNodeId(""))
  }

  test("header tokens: 1 to 128 safe characters") {
    List("abc", "a-b_c.d~e:f=g", "x" * 128, "550e8400-e29b-41d4-a716-446655440000").foreach(t => {
      assert(Ids.isIdempotencyKey(t), t)
      assert(Ids.isRequestId(t), t)
    })
    List("", "x" * 129, "a b", "a\nb", "a/b", "a\"b", "é", null).foreach(t => {
      assert(!Ids.isIdempotencyKey(t), String.valueOf(t))
      assert(!Ids.isRequestId(t), String.valueOf(t))
    })
  }

  test("callerHash is sha256 of the identity and never contains it") {
    val h = Hashing.callerHash("arn:aws:iam::000000000000:user/test-caller")
    assert(Ids.isContentHash(h))
    assertEquals(h, Hashing.contentHash("arn:aws:iam::000000000000:user/test-caller"))
    assert(!h.contains("test-caller"))
    assertNotEquals(Hashing.callerHash("a"), Hashing.callerHash("b"))
  }

  test("idempotencyRecordKey: sc-idem hash of caller hash and key; callers do not collide") {
    val a = Hashing.callerHash("caller-a")
    val b = Hashing.callerHash("caller-b")
    val k = StableIds.idempotencyRecordKey(a, "key-1")
    assertEquals(k, Hashing.hashedId("sc-idem", List(a, "key-1")))
    assert(Ids.isIdempotencyRecordKey(k))
    assertNotEquals(StableIds.idempotencyRecordKey(b, "key-1"), k)
    assertNotEquals(StableIds.idempotencyRecordKey(a, "key-2"), k)
    intercept[IllegalArgumentException](StableIds.idempotencyRecordKey("caller-a", "key-1"))
    intercept[IllegalArgumentException](StableIds.idempotencyRecordKey(a, "bad key"))
  }

  // ----- canonical body hash -------------------------------------------------------------------

  test("canonicalJson: sorted keys at every depth, no whitespace, array order kept") {
    val a = ujson.read(
      """{"question": "Q", "mode": "sync", "constraints": {"topK": 3, "window": "all"}}"""
    )
    val b =
      ujson.read("""{"constraints":{"window":"all","topK":3.0},"mode":"sync","question":"Q"}""")
    val text = """{"constraints":{"topK":3,"window":"all"},"mode":"sync","question":"Q"}"""
    assertEquals(Hashing.canonicalJson(a), text)
    assertEquals(Hashing.canonicalJson(b), text)
    assertEquals(Hashing.canonicalJsonHash(a), Hashing.canonicalJsonHash(b))
    assertEquals(Hashing.canonicalJsonHash(a), Hashing.contentHash(text))
    assertEquals(Hashing.canonicalJsonTextHash(text), Hashing.contentHash(text))
    assertEquals(Hashing.canonicalJson(ujson.read("[3,1,2]")), "[3,1,2]")
    assertNotEquals(
      Hashing.canonicalJson(ujson.read("[3,1,2]")),
      Hashing.canonicalJson(ujson.read("[1,2,3]"))
    )
  }

  test("canonicalJson: a different body gives a different hash; strings stay escaped") {
    val a = ujson.read("""{"question":"Who?"}""")
    val b = ujson.read("""{"question":"Who ?"}""")
    assertNotEquals(Hashing.canonicalJsonHash(a), Hashing.canonicalJsonHash(b))
    assertEquals(
      Hashing.canonicalJson(ujson.read("""{"q":"a\"b\\c\n"}""")),
      """{"q":"a\"b\\c\n"}"""
    )
    assertEquals(
      Hashing.canonicalJson(ujson.read("""{"a":null,"b":true,"c":[]}""")),
      """{"a":null,"b":true,"c":[]}"""
    )
  }

  test("canonicalJson: keys sort in byte order, not UTF-16 order") {
    // U+FF5E is EF BD 9E in UTF-8 and U+1F600 is F0 9F 98 80, so U+FF5E sorts first in byte order.
    // String.compareTo (UTF-16 code units) would put the supplementary character first.
    val emoji = new String(Character.toChars(0x1f600))
    val o = ujson.Obj(emoji -> 2, "～" -> 1)
    assert(emoji.compareTo("～") < 0)
    assertEquals(Hashing.canonicalJson(o), "{\"～\":1,\"" + emoji + "\":2}")
  }

  // ----- QueryConstraints ----------------------------------------------------------------------

  private val researcherA = "dblp:homepages/s/JSmith"
  private val researcherB = "orcid:0000-0002-1825-0097"

  private def parseConstraints(json: String): Either[List[String], QueryConstraints] =
    QueryConstraints.parse(ujson.read(json), cfg())

  test("constraints: an empty object is no constraint; absent and null keys are absent") {
    assertEquals(parseConstraints("{}"), Right(QueryConstraints.empty))
    assertEquals(
      parseConstraints("""{"window":null,"topK":null}"""),
      Right(QueryConstraints.empty)
    )
  }

  test("constraints: a full valid object parses") {
    val json =
      """{"window":"2024","topK":10,"researcherIds":["dblp:homepages/s/JSmith","orcid:0000-0002-1825-0097"],"operations":["DIRECT_COAUTHORS","SHORTEST_PATH"]}"""
    assertEquals(
      parseConstraints(json),
      Right(
        QueryConstraints(
          Some("2024"),
          Some(10),
          List(researcherA, researcherB),
          List(QueryOperation.DirectCoauthors, QueryOperation.ShortestPath)
        )
      )
    )
  }

  test(
    "constraints: an unknown key is rejected and named (the raw uPickle reader would ignore it)"
  ) {
    val json = """{"window":"all","mode":"sync","depth":9}"""
    parseConstraints(json) match {
      case Left(es) =>
        assertEquals(
          es,
          List("constraints.depth: unknown constraint", "constraints.mode: unknown constraint")
        )
      case Right(c) => fail("unknown keys were accepted: " + c)
    }
    // documents why services must use fromJson: the macro reader drops unknown keys, and it needs
    // all four keys present
    assertEquals(
      upickle.default
        .read[QueryConstraints](
          """{"window":"all","topK":null,"researcherIds":[],"operations":[],"depth":9}"""
        )
        .window,
      Some("all")
    )
  }

  test("constraints: wrong JSON types are named") {
    def err(json: String, field: String): Unit =
      QueryConstraints.fromJson(ujson.read(json)) match {
        case Left(es) => assert(es.exists(_.startsWith("constraints." + field)), es.toString)
        case Right(c) => fail("accepted " + json + ": " + c)
      }
    err("""{"window":3}""", "window")
    err("""{"topK":"3"}""", "topK")
    err("""{"topK":1.5}""", "topK")
    err("""{"topK":1e12}""", "topK")
    err("""{"researcherIds":"x"}""", "researcherIds")
    err("""{"researcherIds":[1]}""", "researcherIds[0]")
    err("""{"operations":{"a":1}}""", "operations")
    err("""{"operations":["NOPE"]}""", "operations[0]")
    err("""{"operations":["DIRECT_COAUTHORS","drop table"]}""", "operations[1]")
    assertEquals(
      QueryConstraints.fromJson(ujson.read("[1]")),
      Left(List("constraints must be a JSON object"))
    )
    assertEquals(
      QueryConstraints.fromJson(ujson.read("null")),
      Left(List("constraints must be a JSON object"))
    )
  }

  test("constraints: window must be a key of spark.windows") {
    assertEquals(parseConstraints("""{"window":"all"}""").map(_.window), Right(Some("all")))
    assertEquals(parseConstraints("""{"window":"2023"}""").map(_.window), Right(Some("2023")))
    parseConstraints("""{"window":"1999"}""") match {
      case Left(es) =>
        assert(es.head.startsWith("constraints.window '1999' is not one of: 2023, 2024, all"), es)
      case Right(c) => fail("accepted " + c)
    }
    // graph.windows labels are not spark.windows labels
    assert(parseConstraints("""{"window":"w2020_2024"}""").isLeft)
  }

  test("constraints: topK is 1 to rag.limits.maxResults") {
    val max = cfg().rag.limits.maxResults
    assertEquals(parseConstraints("""{"topK":1}""").map(_.topK), Right(Some(1)))
    assertEquals(parseConstraints("{\"topK\":" + max + "}").map(_.topK), Right(Some(max)))
    List("0", "-1", (max + 1).toString).foreach { k =>
      parseConstraints("{\"topK\":" + k + "}") match {
        case Left(es) =>
          assert(es.head.startsWith("constraints.topK must be between 1 and " + max), es)
        case Right(c) => fail("accepted " + c)
      }
    }
  }

  test(
    "constraints: researcher IDs are well formed, distinct and at most rag.limits.maxCandidates"
  ) {
    val max = cfg().rag.limits.maxCandidates
    parseConstraints("""{"researcherIds":["dblp:homepages/s/JSmith","nope"]}""") match {
      case Left(es) =>
        assertEquals(es, List("constraints.researcherIds[1] is not a well-formed researcher ID"))
      case Right(c) => fail("accepted " + c)
    }
    parseConstraints(
      """{"researcherIds":["dblp:homepages/s/JSmith","dblp:homepages/s/JSmith"]}"""
    ) match {
      case Left(es) =>
        assertEquals(es, List("constraints.researcherIds must not contain duplicates"))
      case Right(c) => fail("accepted " + c)
    }
    val ids = (1 to (max + 1)).map(i => "dblp:homepages/s/Person" + i).toList
    val json = ujson.write(ujson.Obj("researcherIds" -> ujson.Arr.from(ids.map(ujson.Str(_)))))
    parseConstraints(json) match {
      case Left(es) =>
        assert(es.head.startsWith("constraints.researcherIds lists " + (max + 1)), es)
      case Right(c) => fail("accepted " + c)
    }
    val ok =
      ujson.write(ujson.Obj("researcherIds" -> ujson.Arr.from(ids.take(max).map(ujson.Str(_)))))
    assertEquals(parseConstraints(ok).map(_.researcherIds.size), Right(max))
  }

  test("constraints: operations are distinct and at most rag.limits.maxOperations") {
    val max = cfg().rag.limits.maxOperations
    parseConstraints("""{"operations":["DIRECT_COAUTHORS","DIRECT_COAUTHORS"]}""") match {
      case Left(es) => assertEquals(es, List("constraints.operations must not contain duplicates"))
      case Right(c) => fail("accepted " + c)
    }
    val all = QueryOperation.values.map(_.wire)
    val tooMany =
      ujson.write(ujson.Obj("operations" -> ujson.Arr.from(all.take(max + 1).map(ujson.Str(_)))))
    parseConstraints(tooMany) match {
      case Left(es) => assert(es.head.startsWith("constraints.operations lists " + (max + 1)), es)
      case Right(c) => fail("accepted " + c)
    }
    val ok = ujson.write(ujson.Obj("operations" -> ujson.Arr.from(all.take(max).map(ujson.Str(_)))))
    assertEquals(parseConstraints(ok).map(_.operations.size), Right(max))
  }

  test("constraints: every violation names its field and all are reported together") {
    parseConstraints(
      """{"window":"x","topK":0,"researcherIds":["bad"],"operations":["DIRECT_COAUTHORS","DIRECT_COAUTHORS"]}"""
    ) match {
      case Left(es) =>
        assertEquals(es.size, 4)
        assert(es.forall(_.startsWith("constraints.")), es.toString)
        List("window", "topK", "researcherIds", "operations").foreach(f =>
          assert(es.exists(_.startsWith("constraints." + f)), f)
        )
      case Right(c) => fail("accepted " + c)
    }
  }

  test("QueryConstraints crosses services to rag as uPickle JSON") {
    val c = QueryConstraints(
      Some("all"),
      Some(5),
      List(researcherA),
      List(QueryOperation.BridgeRanking)
    )
    val json = upickle.default.write(c)
    assertEquals(
      ujson.read(json),
      ujson.read(
        """{"window":"all","topK":5,"researcherIds":["dblp:homepages/s/JSmith"],"operations":["BRIDGE_RANKING"]}"""
      )
    )
    assertEquals(upickle.default.read[QueryConstraints](json), c)
  }

  // ----- job records ---------------------------------------------------------------------------

  private val t0: Instant = Instant.parse("2026-11-22T10:00:00Z")

  private def errs[T](t: T)(implicit v: Validator[T]): List[String] = v.validate(t)

  private def assertRejected[T](t: T, fragment: String)(implicit v: Validator[T]): Unit = {
    val es = v.validate(t)
    assert(es.exists(_.contains(fragment)), "expected '" + fragment + "', got " + es)
  }

  private val queued: JobRecord = JobRecord.queued(queryId, t0, "req-1", "trace-1")
  private val running: JobRecord = JobRecord.running(queued, Some("plan"), t0.plusSeconds(1))
  private val succeeded: JobRecord =
    JobRecord.succeeded(running, Samples.response, t0.plusSeconds(9))
  private val failed: JobRecord =
    JobRecord.failed(
      running,
      JobError("TIMEOUT", "the query did not finish in time"),
      t0.plusSeconds(9)
    )

  test("JobState: four states, wire strings, terminal flags") {
    assertEquals(JobState.values.map(_.wire), List("QUEUED", "RUNNING", "SUCCEEDED", "FAILED"))
    assertEquals(JobState.values.map(_.terminal), List(false, false, true, true))
    assertEquals(JobState.fromWire("DONE"), None)
  }

  test("JobRecord: the lifecycle records are valid and carry the derived job ID") {
    List(queued, running, succeeded, failed).foreach(r => assertEquals(errs(r), Nil))
    assertEquals(queued.jobId, StableIds.jobId(queryId))
    assertEquals(queued.state, JobState.Queued)
    assertEquals(queued.createdAt, "2026-11-22T10:00:00Z")
    assertEquals(running.stage, Some("plan"))
    assertEquals(running.createdAt, queued.createdAt)
    assertEquals(succeeded.result, Some(Samples.response))
    assertEquals(failed.error.map(_.code), Some("TIMEOUT"))
    assertEquals(failed.result, None)
  }

  test("JobRecord validation: terminal states carry the right fields") {
    assertRejected(succeeded.copy(result = None), "a SUCCEEDED job must have a result")
    assertRejected(
      succeeded.copy(error = Some(JobError("INTERNAL", "x"))),
      "a SUCCEEDED job must have no error"
    )
    assertRejected(failed.copy(error = None), "a FAILED job must have an error")
    assertRejected(failed.copy(result = Some(Samples.response)), "a FAILED job must have no result")
    assertRejected(
      running.copy(result = Some(Samples.response)),
      "a RUNNING job must have no result"
    )
    assertRejected(
      queued.copy(error = Some(JobError("INTERNAL", "x"))),
      "a QUEUED job must have no error"
    )
  }

  test("JobRecord validation: IDs, times, 1:1 job ID, schema version, request and trace IDs") {
    assertRejected(queued.copy(jobId = "x"), "malformed stable ID in jobId")
    assertRejected(queued.copy(queryId = "x"), "malformed stable ID in queryId")
    assertRejected(
      queued.copy(jobId = StableIds.jobId(StableIds.newQueryId("other", 2L))),
      "jobId does not match the stable ID formula"
    )
    assertRejected(queued.copy(schemaVersion = 2), "unsupported schemaVersion")
    assertRejected(queued.copy(createdAt = "yesterday"), "createdAt must be an ISO-8601 instant")
    assertRejected(queued.copy(updatedAt = "yesterday"), "updatedAt must be an ISO-8601 instant")
    assertRejected(
      queued.copy(updatedAt = t0.minusSeconds(1).toString),
      "updatedAt must not be before createdAt"
    )
    assertRejected(queued.copy(requestId = ""), "requestId must be non-empty")
    assertRejected(queued.copy(traceId = " "), "traceId must be non-empty")
    assertRejected(running.copy(stage = Some("")), "stage must be non-empty")
    assertRejected(
      succeeded.copy(result = Some(Samples.response.copy(responseId = "x"))),
      "result:"
    )
    assertRejected(failed.copy(error = Some(JobError("lower", "m"))), "error: code")
    assertRejected(failed.copy(error = Some(JobError("INTERNAL", ""))), "error: message")
    assertRejected(
      failed.copy(error = Some(JobError("INTERNAL", "x" * (JobError.MaxMessageChars + 1)))),
      "message must be at most"
    )
    assertEquals(errs(queued.copy(updatedAt = queued.createdAt)), Nil)
  }

  test("JobRecord.effective: a stale QUEUED or RUNNING job reads as FAILED with JOB_ABANDONED") {
    val stale = 300000L
    val atLimit = t0.plusSeconds(1).plusMillis(stale)
    // exactly staleAfterMs old is not stale; one millisecond more is
    assertEquals(JobRecord.effective(running, atLimit, stale), running)
    val read = JobRecord.effective(running, atLimit.plusMillis(1), stale)
    assertEquals(read.state, JobState.Failed)
    assertEquals(read.error.map(_.code), Some("JOB_ABANDONED"))
    assertEquals(read.result, None)
    assertEquals(read.updatedAt, running.updatedAt)
    assertEquals(read.stage, running.stage)
    assertEquals(errs(read), Nil)
    assertEquals(JobRecord.effective(queued, t0.plusSeconds(3600), stale).state, JobState.Failed)
    assertEquals(JobRecord.AbandonedCode, "JOB_ABANDONED")
  }

  test("JobRecord.effective: finished jobs are never reread as abandoned") {
    val late = t0.plusSeconds(86400)
    assertEquals(JobRecord.effective(succeeded, late, 1000L), succeeded)
    assertEquals(JobRecord.effective(failed, late, 1000L), failed)
    assertEquals(JobRecord.effective(running, t0, 1000L), running)
  }

  // ----- idempotency records -------------------------------------------------------------------

  private val callerHash = Hashing.callerHash("arn:aws:sts::000000000000:assumed-role/test/caller")
  private val bodyHash = Hashing.canonicalJsonTextHash("""{"question":"Who?","mode":"sync"}""")
  private val idem: IdempotencyRecord =
    IdempotencyRecord.create(callerHash, "key-1", bodyHash, queryId, 202, t0)

  test("IdempotencyRecord: key derived from caller hash and key; job derived from the query") {
    assertEquals(errs(idem), Nil)
    assertEquals(idem.recordKey, StableIds.idempotencyRecordKey(callerHash, "key-1"))
    assertEquals(idem.jobId, StableIds.jobId(queryId))
    assertEquals(idem.status, 202)
    assertEquals(idem.createdAt, "2026-11-22T10:00:00Z")
    assert(IdempotencyRecord.sameBody(idem, bodyHash))
    assert(
      !IdempotencyRecord.sameBody(
        idem,
        Hashing.canonicalJsonTextHash("""{"question":"Other?","mode":"sync"}""")
      )
    )
    // same body, different key order and spacing: the same hash
    assert(
      IdempotencyRecord.sameBody(
        idem,
        Hashing.canonicalJsonTextHash("""{ "mode": "sync", "question": "Who?" }""")
      )
    )
    assertEquals(
      errs(IdempotencyRecord.create(callerHash, "key-1", bodyHash, queryId, 200, t0)),
      Nil
    )
  }

  test("IdempotencyRecord holds no raw caller identity") {
    val json = upickle.default.write(idem)
    assert(!json.contains("assumed-role"))
    assert(!json.contains("arn:"))
    assert(json.contains(callerHash))
  }

  test("IdempotencyRecord validation") {
    assertRejected(idem.copy(schemaVersion = 2), "unsupported schemaVersion")
    assertRejected(idem.copy(recordKey = "x"), "malformed stable ID in recordKey")
    assertRejected(
      idem.copy(recordKey = StableIds.idempotencyRecordKey(callerHash, "key-2")),
      "recordKey does not match the stable ID formula"
    )
    assertRejected(idem.copy(callerHash = "caller"), "callerHash must be sha256")
    assertRejected(idem.copy(idempotencyKey = "bad key"), "idempotencyKey must be 1 to 128")
    assertRejected(idem.copy(bodyHash = "{}"), "bodyHash must be sha256")
    assertRejected(idem.copy(queryId = "x"), "malformed stable ID in queryId")
    assertRejected(
      idem.copy(jobId = StableIds.jobId(StableIds.newQueryId("o", 1L))),
      "jobId does not match"
    )
    assertRejected(idem.copy(status = 201), "status must be 200 or 202")
    assertRejected(idem.copy(status = 409), "status must be 200 or 202")
    assertRejected(idem.copy(createdAt = "now"), "createdAt must be an ISO-8601 instant")
  }

  // ----- frozen wire examples ------------------------------------------------------------------

  private def resource(path: String): Option[String] = {
    val in = getClass.getClassLoader.getResourceAsStream(path)
    if (in == null) None
    else
      try Some(scala.io.Source.fromInputStream(in, "UTF-8").mkString)
      finally in.close()
  }

  private def frozen[T](name: String, sample: T)(implicit
      rw: ReadWriter[T],
      v: Validator[T]
  ): Unit =
    test("wire example " + name + " round-trips and is frozen") {
      val written = ujson.read(Wire.write(sample))
      val text = resource("wire/" + name + ".json").getOrElse(
        fail("missing wire/" + name + ".json. Current output:\n" + ujson.write(written, indent = 2))
      )
      assertEquals(ujson.read(text), written)
      assertEquals(Wire.read[T](text), Right(sample))
      assertEquals(v.validate(sample), Nil)
      assertEquals(ujson.read(text)("schemaVersion").num.toInt, SchemaVersions.Records)
    }

  frozen("JobRecordQueued", queued)
  frozen("JobRecordSucceeded", succeeded)
  frozen("JobRecordFailed", failed)
  frozen("IdempotencyRecord", idem)

  test("wire example QueryConstraints round-trips and is frozen") {
    val c = QueryConstraints(
      Some("2024"),
      Some(10),
      List(researcherA, researcherB),
      List(QueryOperation.DirectCoauthors, QueryOperation.ShortestPath)
    )
    val written = ujson.read(upickle.default.write(c))
    val text = resource("wire/QueryConstraints.json").getOrElse(
      fail(
        "missing wire/QueryConstraints.json. Current output:\n" + ujson.write(written, indent = 2)
      )
    )
    assertEquals(ujson.read(text), written)
    assertEquals(QueryConstraints.parse(ujson.read(text), cfg()), Right(c))
  }

  test("frozen IDs: query, job and idempotency key formulas are version 1") {
    assertEquals(
      ujson.read(resource("wire/JobRecordQueued.json").getOrElse(fail("missing")))("jobId").str,
      Hashing.hashedId("sc-job", List(queryId))
    )
    assert(queryId.startsWith("sc-query:v1:"))
    assert(StableIds.jobId(queryId).startsWith("sc-job:v1:"))
    assert(idem.recordKey.startsWith("sc-idem:v1:"))
  }

  // ----- rag-audit@1 ---------------------------------------------------------------------------

  private final case class Item(text: String, sha256: String)

  /** One Phase 9 FileItemTable line: the `bundle_json` attribute is the audit text, `sha256` the
    * hash rag stored for it.
    */
  private def phase9(name: String): Item = {
    val line =
      resource("audit/" + name + ".jsonl").getOrElse(fail("missing audit/" + name + ".jsonl"))
    val item = ujson.read(line.trim)
    Item(item("bundle_json")("S").str, item("sha256")("S").str)
  }

  private val phase9Records = List(
    "phase9-answered-old",
    "phase9-abstain-old",
    "phase9-answered-new",
    "phase9-ambiguous-new"
  )

  private def audit(name: String): RagAuditRecord =
    RagAuditRecord.parse(phase9(name).text) match {
      case Right(r) => r
      case Left(es) => fail("cannot parse " + name + ": " + es)
    }

  phase9Records.foreach { name =>
    test("P2: Phase 9 audit record " + name + " parses, validates and writes back byte for byte") {
      val item = phase9(name)
      assertEquals(Hashing.sha256Hex(item.text.getBytes("UTF-8")), item.sha256)
      val r = audit(name)
      assertEquals(RagAuditRecord.validate(r), Nil)
      assertEquals(RagAuditRecord.write(r), item.text)
      assertEquals(Hashing.sha256Hex(RagAuditRecord.write(r).getBytes("UTF-8")), item.sha256)
      assertEquals(ujson.write(RagAuditRecord.toJson(r)), item.text)
    }
  }

  test("P2: nameResolution, limitations and statedClaimType are absent in older records") {
    val old = audit("phase9-answered-old")
    assertEquals(old.nameResolution, None)
    assertEquals(old.limitations, None)
    assertEquals(old.scoreComponents, None)
    assertEquals(old.verification.map(_.statedClaimType).distinct, List(None))
    assert(!RagAuditRecord.write(old).contains("nameResolution"))
    assert(!RagAuditRecord.write(old).contains("limitations"))
    assert(!RagAuditRecord.write(old).contains("statedClaimType"))
    assert(!RagAuditRecord.write(old).contains("scoreComponents"))
    val newer = audit("phase9-answered-new")
    assertEquals(newer.nameResolution, Some(Nil))
    assertEquals(newer.limitations, None)
    assertEquals(newer.verification.map(_.statedClaimType).distinct, List(Some(Some("IDENTITY"))))
  }

  test("P2: parsed fields of an answered and an abstaining record") {
    val a = audit("phase9-answered-old")
    assertEquals(a.auditVersion, "rag-audit@1")
    assertEquals(
      a.queryId,
      "sc-query:v1:62762d5d0c67d7641b8c58621ee56a0d9033b6df755fb287174e3286e24cee62"
    )
    assertEquals(a.questionChars, 59)
    assertEquals(a.plans.map(_.operation), List(QueryOperation.ResearcherRanking))
    assertEquals(a.evidence.size, 15)
    assertEquals(a.evidence.count(_.evidenceType == EvidenceType.Metric), 5)
    assertEquals(a.evidence.head.window, Some(TimeWindow(1, 9999)))
    assertEquals(a.evidence.last.s3Pointer.isDefined, true)
    assertEquals(a.run.metricVersion, "spark-metrics-v1")
    assertEquals(a.tokens, AuditTokens(12093L, 1167L, 20000, 9L))
    assertEquals(
      a.latencyMs.map(_.stage),
      List("plan", "resolve", "retrieve", "semantic", "evidence", "synthesis", "verify")
    )
    assertEquals(a.semantic.entries.size, 10)
    assertEquals(a.verification.size, 6)
    assertEquals(a.answerStatus, Some(VerificationStatus.Verified))
    assertEquals(a.abstention, None)
    val b = audit("phase9-abstain-old")
    assertEquals(b.answerStatus, None)
    assertEquals(b.abstention, Some(AuditAbstention(AbstentionReason.InsufficientEvidence, 0)))
    assertEquals(b.verification, Nil)
    assertEquals(
      audit("phase9-ambiguous-new").abstention.map(_.reason),
      Some(AbstentionReason.AmbiguousResearcher)
    )
  }

  test("P2: the writer emits the keys in rag's order, with the optional ones in their place") {
    val full = audit("phase9-answered-new").copy(
      nameResolution = Some(
        List(AuditNameResolution(researcherA, resolved = true, 2, 1, List("hint")))
      ),
      limitations = Some(AuditLimitations(1, 2)),
      scoreComponents = Some(Nil)
    )
    assertEquals(
      RagAuditRecord.toJson(full).value.keys.toList,
      List(
        "auditVersion",
        "queryId",
        "createdAt",
        "questionSha256",
        "questionChars",
        "plans",
        "resolvedResearcherIds",
        "nameResolution",
        "limitations",
        "run",
        "bundleId",
        "evidence",
        "truncation",
        "prompts",
        "schemas",
        "models",
        "calls",
        "tokens",
        "latencyMs",
        "semantic",
        "verification",
        "answerStatus",
        "abstention",
        "responseId",
        "answerSha256",
        "scoreComponents"
      )
    )
    assertEquals(RagAuditRecord.parse(RagAuditRecord.write(full)), Right(full))
    val j = RagAuditRecord.toJson(full)
    assertEquals(
      ujson.write(j("nameResolution")),
      """[{"researcherId":"dblp:homepages/s/JSmith","resolved":true,"unresolvedNameMatches":2,"unresolvedResearchers":1,"skippedHints":["hint"]}]"""
    )
    assertEquals(ujson.write(j("limitations")), """{"kept":1,"dropped":2}""")
  }

  test("P2: truncation, null statedClaimType and a null stated type round-trip") {
    val base = audit("phase9-answered-new")
    val r = base.copy(
      truncation = Some(
        TruncationNote(
          List(TruncationReason.MaxEvidenceItems, TruncationReason.MaxContextChars),
          Map("SEMANTIC" -> 3, "METRIC" -> 1)
        )
      ),
      verification = base.verification.zipWithIndex.map { case (v, i) =>
        if (i == 0) v.copy(statedClaimType = Some(None)) else v
      }
    )
    val text = RagAuditRecord.write(r)
    assert(
      text.contains(
        "\"truncation\":{\"reasons\":[\"MAX_EVIDENCE_ITEMS\",\"MAX_CONTEXT_CHARS\"],\"droppedByType\":{\"METRIC\":1,\"SEMANTIC\":3}}"
      )
    )
    assert(text.contains("\"statedClaimType\":null"))
    val back = RagAuditRecord.parse(text)
    assertEquals(back, Right(r))
    assertEquals(back.map(RagAuditRecord.write), Right(text))
  }

  test("S11: scoreComponents is additive, compact and round-trips") {
    val base = audit("phase9-answered-old")
    val planId = base.plans.head.planId
    val scores = AuditPlanScores(
      planId,
      "C_r",
      Some(TimeWindow(1, 9999)),
      List(AuditScoreWeight("C_r", 1.0)),
      List(
        AuditRankedScore(
          "dblp:homepages/q/YuQiao1",
          1,
          0.4285714285714286,
          List(AuditScoreValue("C_r", 0.4285714285714286))
        ),
        AuditRankedScore("dblp:homepages/24/8616", 2, 3.0, Nil)
      )
    )
    val r = base.copy(scoreComponents = Some(List(scores)))
    val text = RagAuditRecord.write(r)
    assert(
      text.endsWith(
        ",\"scoreComponents\":[{\"planId\":\"" + planId + "\",\"metric\":\"C_r\",\"window\":{\"startYear\":1,\"endYear\":9999},\"weights\":[{\"metric\":\"C_r\",\"weight\":1}],\"ranked\":[{\"researcherId\":\"dblp:homepages/q/YuQiao1\",\"rank\":1,\"value\":0.4285714285714286,\"components\":[{\"metric\":\"C_r\",\"value\":0.4285714285714286}]},{\"researcherId\":\"dblp:homepages/24/8616\",\"rank\":2,\"value\":3,\"components\":[]}]}]}"
      )
    )
    assertEquals(RagAuditRecord.parse(text), Right(r))
    assertEquals(RagAuditRecord.validate(r), Nil)
    assertEquals(
      RagAuditRecord.write(base.copy(scoreComponents = None)),
      phase9("phase9-answered-old").text
    )
    assert(
      RagAuditRecord
        .validate(r.copy(scoreComponents = Some(List(scores.copy(planId = "x")))))
        .nonEmpty
    )
    assert(
      RagAuditRecord
        .validate(
          r.copy(scoreComponents =
            Some(List(scores.copy(ranked = List(scores.ranked.head.copy(rank = 0)))))
          )
        )
        .nonEmpty
    )
  }

  test("P2: the reader rejects a wrong version, a missing key, a bad type and an unknown enum") {
    val text = phase9("phase9-abstain-old").text
    def bad(from: String, to: String, fragment: String): Unit = {
      assert(text.contains(from), from)
      RagAuditRecord.parse(text.replace(from, to)) match {
        case Left(es) => assert(es.exists(_.contains(fragment)), es.toString)
        case Right(_) => fail("accepted a record with " + to)
      }
    }
    bad("\"rag-audit@1\"", "\"rag-audit@2\"", "auditVersion")
    bad("\"queryId\":", "\"queryIdX\":", "audit.queryId: missing")
    bad("\"questionChars\":43", "\"questionChars\":\"43\"", "audit.questionChars: must be a number")
    bad("\"questionChars\":43", "\"questionChars\":4.5", "must be an integer")
    bad("\"INSUFFICIENT_EVIDENCE\"", "\"MADE_UP\"", "audit.abstention.reason")
    bad("\"resolve\":14234", "\"resolve\":\"slow\"", "audit.latencyMs.resolve")
    assert(RagAuditRecord.parse("not json").isLeft)
    assert(RagAuditRecord.parse("[]").isLeft)
    assert(RagAuditRecord.parse("{}").isLeft)
  }

  test("P2: validate flags a claim that cites evidence missing from the record") {
    val r = audit("phase9-answered-old")
    val first = r.verification.head
    val broken = r.copy(verification =
      first.copy(evidenceIds = List(Samples.EvidenceId)) :: r.verification.tail
    )
    assert(RagAuditRecord.validate(broken).exists(_.contains("not in the record's evidence list")))
    assert(RagAuditRecord.validate(r.copy(queryId = "x")).exists(_.contains("queryId")))
  }

  test("P2: the record has no field for thinking text, keys or retrieved text") {
    val keys = RagAuditRecord.toJson(audit("phase9-answered-new")).value.keys.toSet
    List("thinking", "reasoning", "text", "apiKey", "key", "answerText", "question").foreach(k =>
      assert(!keys.contains(k), k)
    )
  }
}
