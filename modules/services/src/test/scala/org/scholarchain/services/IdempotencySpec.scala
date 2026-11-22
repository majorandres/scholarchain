package org.scholarchain.services

import java.util.concurrent.{CountDownLatch, Executors, TimeUnit}

/** Idempotency-Key on POST /v1/query (S4). */
class IdempotencySpec extends munit.FunSuite {

  import TestKit.{query, Q}

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(120, "s")

  private val KeyHeader = "Idempotency-Key"

  test(
    "the same key and the same body replay the original: same IDs, header, 200 with the answer"
  ) {
    val llm = new ControlledLlm(TestKit.replay())
    Harness.run(llm = llm) { h =>
      val first = h.post("/v1/query", query(Q.CoauthorBreadth), KeyHeader -> "order-0001")
      assertEquals(first.status, 200, first.text)
      assertEquals(first.header("Idempotent-Replayed"), None)
      val calls = llm.calls.get()
      assert(calls >= 2)

      // the body is the same JSON with other spacing and key order: it hashes the same
      val again = h.post(
        "/v1/query",
        "{ \"mode\" : \"sync\", \"question\" : \"" + Q.CoauthorBreadth + "\" }",
        KeyHeader -> "order-0001"
      )
      assertEquals(again.status, 200, again.text)
      assertEquals(again.header("Idempotent-Replayed"), Some("true"))
      assertEquals(again.json("queryId").str, first.json("queryId").str)
      assertEquals(again.json("jobId").str, first.json("jobId").str)
      assertEquals(again.json("answer")("responseId").str, first.json("answer")("responseId").str)
      assertEquals(llm.calls.get(), calls, "no second job ran")
    }
  }

  test("a replay of a job that is still running is 202 with the same IDs and the replay header") {
    val llm = new ControlledLlm(TestKit.replay())
    llm.gate = Some(new CountDownLatch(1))
    Harness.run(llm = llm) { h =>
      val first = h.post("/v1/query", query(Q.ByYear, "async"), KeyHeader -> "k-running")
      assertEquals(first.status, 202)
      val again = h.post("/v1/query", query(Q.ByYear, "async"), KeyHeader -> "k-running")
      assertEquals(again.status, 202)
      assertEquals(again.header("Idempotent-Replayed"), Some("true"))
      assertEquals(again.json("queryId").str, first.json("queryId").str)
      assertEquals(again.json("jobId").str, first.json("jobId").str)
      assertEquals(again.header("Location"), first.header("Location"))
      llm.gate.foreach(_.countDown())
    }
  }

  test("the same key with a different body: 409 IDEMPOTENCY_KEY_REUSED with both IDs") {
    Harness.run() { h =>
      assertEquals(
        h.post("/v1/query", query(Q.CoauthorBreadth), KeyHeader -> "k-conflict").status,
        200
      )
      val r = h.post("/v1/query", query(Q.ByYear), KeyHeader -> "k-conflict")
      assertEquals(r.status, 409)
      assertEquals(r.code, "IDEMPOTENCY_KEY_REUSED")
      assertEquals(r.error("retryable").bool, false)
      assertEquals(r.error("requestId").str, r.header("X-Request-Id").get)
      assertEquals(r.error("traceId").str, r.header("X-Trace-Id").get)
      // the mode is part of the body
      assertEquals(
        h.post("/v1/query", query(Q.CoauthorBreadth, "async"), KeyHeader -> "k-conflict").status,
        409
      )
    }
  }

  test("a POST without Idempotency-Key gets a fresh query ID every time") {
    Harness.run() { h =>
      val a = h.post("/v1/query", query(Q.ByYear, "async"))
      val b = h.post("/v1/query", query(Q.ByYear, "async"))
      assertEquals(a.status, 202)
      assertEquals(b.status, 202)
      assertNotEquals(a.json("queryId").str, b.json("queryId").str)
      assertNotEquals(a.json("jobId").str, b.json("jobId").str)
      assertEquals(b.header("Idempotent-Replayed"), None)
    }
  }

  test("a malformed Idempotency-Key: 400 INVALID_REQUEST") {
    Harness.run() { h =>
      List("has space", "x" * 129, "semi;colon", "slash/key").foreach { k =>
        val r = h.post("/v1/query", query(Q.ByYear, "async"), KeyHeader -> k)
        assertEquals(r.status, 400, k)
        assertEquals(r.code, "INVALID_REQUEST")
      }
    }
  }

  test("different callers with the same key do not share a record (gateway mode)") {
    val callerA = "x-scholarchain-caller" -> "arn:aws:iam::111111111111:user/a"
    val callerB = "x-scholarchain-caller" -> "arn:aws:iam::111111111111:user/b"
    val llm = new ControlledLlm(TestKit.replay())
    llm.gate = Some(new CountDownLatch(1))
    Harness.run(
      env = Map("SCHOLARCHAIN_SERVICES_AUTH_MODE" -> "gateway"),
      llm = llm,
      backends = Some(c =>
        new Retagged(
          new FixtureBackends(TestKit.world, llm, c, substituteLlm = false),
          "test",
          substituteLlm = false
        )
      ),
      appEnv = Map("ANTHROPIC_API_KEY" -> "k", "VOYAGE_API_KEY" -> "k")
    ) { h =>
      val a = h.post("/v1/query", query(Q.ByYear, "async"), KeyHeader -> "shared", callerA)
      val b = h.post("/v1/query", query(Q.ByYear, "async"), KeyHeader -> "shared", callerB)
      val a2 = h.post("/v1/query", query(Q.ByYear, "async"), KeyHeader -> "shared", callerA)
      assertEquals(a.status, 202, a.text)
      assertEquals(b.status, 202, b.text)
      assertNotEquals(a.json("queryId").str, b.json("queryId").str)
      assertEquals(a2.json("queryId").str, a.json("queryId").str)
      assertEquals(a2.header("Idempotent-Replayed"), Some("true"))
      assertEquals(b.header("Idempotent-Replayed"), None)
      llm.gate.foreach(_.countDown())
    }
  }

  test("concurrent identical requests start exactly one job") {
    val llm = new ControlledLlm(TestKit.replay())
    val n = 12
    Harness.run(
      env = Map(
        "SCHOLARCHAIN_SERVICES_QUERY_THREADS" -> "4",
        "SCHOLARCHAIN_SERVICES_QUERY_QUEUE" -> "16"
      ),
      llm = llm
    ) { h =>
      val pool = Executors.newFixedThreadPool(n)
      try {
        val start = new CountDownLatch(1)
        val tasks = (1 to n).map { _ =>
          pool.submit(new java.util.concurrent.Callable[Resp] {
            def call(): Resp = {
              start.await()
              h.post("/v1/query", query(Q.CoauthorBreadth), KeyHeader -> "parallel-1")
            }
          })
        }
        start.countDown()
        val rs = tasks.map(_.get(60, TimeUnit.SECONDS))
        assert(rs.forall(r => r.status == 200 || r.status == 202), rs.map(_.status).toString)
        assertEquals(rs.map(_.json("queryId").str).distinct.size, 1, "one query ID for all")
        assertEquals(rs.map(_.json("jobId").str).distinct.size, 1, "one job ID for all")
        assertEquals(
          rs.count(_.header("Idempotent-Replayed").isEmpty),
          1,
          "exactly one request created the job"
        )
        assertEquals(rs.count(_.header("Idempotent-Replayed").contains("true")), n - 1)
        val jobId = rs.head.json("jobId").str
        assert(Harness.eventually()(h.get("/v1/jobs/" + jobId).json("state").str == "SUCCEEDED"))
        // one job: the planner and the synthesis each ran once
        assertEquals(llm.calls.get(), 2, "the model was called for one job only")
      } finally pool.shutdownNow()
    }
  }
}
