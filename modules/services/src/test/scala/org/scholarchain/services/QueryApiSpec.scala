package org.scholarchain.services

import org.scholarchain.core.{Ids, StableIds}

import java.io.{InputStream, OutputStream}
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch

/** POST /v1/query, the jobs routes and the validation order (S3, S5, P4, P5). */
class QueryApiSpec extends munit.FunSuite {

  import TestKit.{query, Q}

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(120, "s")

  private def assertErrorHasIds(r: Resp): Unit = {
    val e = r.error
    assertEquals(e("requestId").str, r.header("X-Request-Id").get)
    assertEquals(e("traceId").str, r.header("X-Trace-Id").get)
    assertEquals(
      e.obj.keySet.toList.sorted,
      List("code", "message", "requestId", "retryable", "traceId")
    )
  }

  test("successful synchronous query: 200 with an evidence-backed answer") {
    Harness.run() { h =>
      val r = h.post("/v1/query", query(Q.CoauthorBreadth))
      assertEquals(r.status, 200, r.text)
      val body = r.json
      val queryId = body("queryId").str
      assert(Ids.isQueryId(queryId))
      assertEquals(body("jobId").str, StableIds.jobId(queryId))
      assertEquals(body("state").str, "SUCCEEDED")
      val answer = body("answer")
      assert(answer("abstention").isNull)
      val claims = answer("claims").arr
      assert(claims.nonEmpty)
      assert(
        claims.exists(c => c("status").str == "VERIFIED" && c("evidenceIds").arr.nonEmpty),
        "at least one verified claim that cites evidence"
      )
      assert(Set("VERIFIED", "PARTIALLY_SUPPORTED").contains(answer("answerStatus").str))
      assert(r.header("X-Request-Id").isDefined && r.header("X-Trace-Id").isDefined)
      assertEquals(r.header("Idempotent-Replayed"), None)
    }
  }

  test("asynchronous query path: 202, then the job SUCCEEDED, then the result") {
    Harness.run() { h =>
      val r = h.post("/v1/query", query(Q.ByYear, "async"))
      assertEquals(r.status, 202, r.text)
      val ref = r.json
      val jobId = ref("jobId").str
      assertEquals(r.header("Location"), Some("/v1/jobs/" + jobId))
      assertEquals(ref("resultLink").str, "/v1/jobs/" + jobId + "/result")
      assert(Set("QUEUED", "RUNNING").contains(ref("state").str))

      assert(
        Harness.eventually()(h.get("/v1/jobs/" + jobId).json("state").str == "SUCCEEDED"),
        "the job finishes"
      )
      val job = h.get("/v1/jobs/" + jobId)
      assertEquals(job.status, 200)
      assertEquals(job.json("queryId").str, ref("queryId").str)
      assert(job.json("error").isNull)
      assertEquals(job.json("resultLink").str, "/v1/jobs/" + jobId + "/result")
      assert(job.json("stage").str.nonEmpty, "the last stage is reported")
      assert(
        java.time.Instant
          .parse(job.json("updatedAt").str)
          .compareTo(java.time.Instant.parse(job.json("createdAt").str)) >= 0
      )

      val result = h.get("/v1/jobs/" + jobId + "/result")
      assertEquals(result.status, 200)
      assert(result.json("answer")("responseId").str.startsWith("sc-response:"))
    }
  }

  test("a job that is not finished: its result is 202, an unknown or malformed job is 404") {
    val llm = new ControlledLlm(TestKit.replay())
    llm.gate = Some(new CountDownLatch(1))
    Harness.run(llm = llm) { h =>
      val ref = h.post("/v1/query", query(Q.ByYear, "async")).json
      val jobId = ref("jobId").str
      val res = h.get("/v1/jobs/" + jobId + "/result")
      assertEquals(res.status, 202)
      assertEquals(res.header("Retry-After"), Some("1"))
      assert(Set("QUEUED", "RUNNING").contains(res.json("state").str))
      // the stage listener keeps the job's stage: the planner is the first stage
      assert(Harness.eventually()(h.get("/v1/jobs/" + jobId).json("stage").strOpt.contains("plan")))
      assertEquals(h.get("/v1/jobs/" + jobId).json("state").str, "RUNNING")
      assertEquals(h.get("/v1/explain/" + ref("queryId").str).status, 404, "not audited yet")

      val unknown = "sc-job:v1:" + "0" * 64
      val nf = h.get("/v1/jobs/" + unknown)
      assertEquals(nf.status, 404)
      assertEquals(nf.code, "NOT_FOUND")
      assertErrorHasIds(nf)
      assertEquals(h.get("/v1/jobs/not-a-job").status, 404)
      assertEquals(h.get("/v1/jobs/" + unknown + "/result").status, 404)
      llm.gate.foreach(_.countDown())
    }
  }

  test("a slow model: a sync query returns 202 and the job still succeeds (P5, no cancellation)") {
    val llm = new ControlledLlm(TestKit.replay())
    llm.gate = Some(new CountDownLatch(1))
    Harness.run(
      env = Map("SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS" -> "300"),
      llm = llm
    ) { h =>
      val t0 = System.nanoTime()
      val r = h.post("/v1/query", query(Q.CoauthorBreadth, "sync"))
      val ms = (System.nanoTime() - t0) / 1000000L
      assertEquals(r.status, 202, r.text)
      assert(ms >= 250 && ms < 5000, "answered 202 at the sync timeout, took " + ms + " ms")
      val jobId = r.json("jobId").str
      assertEquals(r.json("resultLink").str, "/v1/jobs/" + jobId + "/result")
      assertEquals(h.get("/v1/jobs/" + jobId).json("state").str, "RUNNING")
      // the job was not cancelled: release the model and it finishes
      llm.gate.foreach(_.countDown())
      assert(Harness.eventually()(h.get("/v1/jobs/" + jobId).json("state").str == "SUCCEEDED"))
      assertEquals(h.get("/v1/jobs/" + jobId + "/result").status, 200)
      assert(llm.calls.get() >= 2, "planner and synthesis both ran")
    }
  }

  test(
    "a sync request that finds every query thread busy answers 202 at once; a full queue is 429"
  ) {
    val llm = new ControlledLlm(TestKit.replay())
    llm.gate = Some(new CountDownLatch(1))
    Harness.run(
      env = Map(
        "SCHOLARCHAIN_SERVICES_QUERY_THREADS" -> "1",
        "SCHOLARCHAIN_SERVICES_QUERY_QUEUE" -> "1"
      ),
      llm = llm
    ) { h =>
      assertEquals(h.post("/v1/query", query(Q.ByYear, "async")).status, 202) // runs
      // a sync request: no thread is free but the queue has room, so 202 without waiting 20 s
      val t0 = System.nanoTime()
      val queued = h.post("/v1/query", query(Q.CoauthorBreadth, "sync"))
      assertEquals(queued.status, 202, queued.text)
      assert((System.nanoTime() - t0) / 1000000L < 5000, "no wait for the sync timeout")
      // threads and queue are full now
      val full = h.post("/v1/query", query(Q.DirectCoauthors, "async"))
      assertEquals(full.status, 429)
      assertEquals(full.code, "OVERLOADED")
      assertEquals(full.error("retryable").bool, true)
      assertErrorHasIds(full)
      llm.gate.foreach(_.countDown())
    }
  }

  test("invalid JSON: 400 INVALID_JSON with both IDs") {
    Harness.run() { h =>
      val bodies = List(
        "{\"question\":",
        "",
        "   ",
        "not json",
        "[" * 40 + "]" * 40
      )
      bodies.foreach { b =>
        val r = h.post("/v1/query", b)
        assertEquals(r.status, 400, b.take(20))
        assertEquals(r.code, "INVALID_JSON")
        assertEquals(r.error("retryable").bool, false)
        assertErrorHasIds(r)
      }
      val notUtf8 = h.postBytes("/v1/query", Array[Byte](0x7b, 0xc3.toByte, 0x28, 0x7d))
      assertEquals(notUtf8.status, 400)
      assertEquals(notUtf8.code, "INVALID_JSON")
    }
  }

  test("a body of the wrong shape: 400 INVALID_REQUEST") {
    Harness.run() { h =>
      val bodies = List(
        "[]",
        "\"text\"",
        "{}",
        "{\"mode\":\"sync\"}",
        "{\"question\":\"\",\"mode\":\"sync\"}",
        "{\"question\":\"   \",\"mode\":\"sync\"}",
        "{\"question\":5,\"mode\":\"sync\"}",
        "{\"question\":\"Who?\"}",
        "{\"question\":\"Who?\",\"mode\":\"fast\"}",
        "{\"question\":\"Who?\",\"mode\":\"SYNC\"}"
      )
      bodies.foreach { b =>
        val r = h.post("/v1/query", b)
        assertEquals(r.status, 400, b)
        assertEquals(r.code, "INVALID_REQUEST", b)
        assertErrorHasIds(r)
      }
    }
  }

  test("unsupported query constraint: 422 UNSUPPORTED_CONSTRAINT names the field") {
    Harness.run() { h =>
      def rejected(extra: (String, ujson.Value), mention: String): Unit = {
        val r = h.post("/v1/query", query(Q.ByYear, "sync", extra))
        assertEquals(r.status, 422, r.text)
        assertEquals(r.code, "UNSUPPORTED_CONSTRAINT")
        assert(r.error("message").str.contains(mention), r.text)
        assertErrorHasIds(r)
      }
      rejected("surprise" -> ujson.Str("x"), "surprise")
      rejected("constraints" -> ujson.Obj("depth" -> 3), "constraints.depth")
      rejected("constraints" -> ujson.Obj("window" -> "1999"), "constraints.window")
      rejected("constraints" -> ujson.Obj("window" -> 2023), "constraints.window")
      rejected("constraints" -> ujson.Obj("topK" -> 0), "constraints.topK")
      rejected("constraints" -> ujson.Obj("topK" -> "five"), "constraints.topK")
      rejected("constraints" -> ujson.Obj("topK" -> 1.5), "constraints.topK")
      rejected(
        "constraints" -> ujson.Obj("researcherIds" -> ujson.Arr("bad id")),
        "constraints.researcherIds"
      )
      rejected(
        "constraints" -> ujson.Obj("operations" -> ujson.Arr("DROP_GRAPH")),
        "constraints.operations"
      )
      rejected("constraints" -> ujson.Str("none"), "constraints")
      // a caller-sent name that is not a plain name is not echoed
      val odd =
        h.post("/v1/query", "{\"question\":\"Who?\",\"mode\":\"sync\",\"a b\\n<script>\":1}")
      assertEquals(odd.status, 422)
      assert(!odd.text.contains("script"), odd.text)
      // the question is bounded by rag.runtime.maxQuestionChars
      val long = h.post("/v1/query", query("x" * 2001, "sync"))
      assertEquals(long.status, 422)
      assert(long.error("message").str.contains("question"))
    }
  }

  test("an abstention is an answer: 200, never an error status (P4)") {
    Harness.run() { h =>
      val r = h.post("/v1/query", query(Q.Ambiguous))
      assertEquals(r.status, 200, r.text)
      val a = r.json("answer")
      assertEquals(a("abstention")("reason").str, "AMBIGUOUS_RESEARCHER")
      assert(a("abstention")("candidates").arr.size >= 2, "candidates settle the ambiguity")

      // the caller chooses by ID; an ID that is not in the graph is RESEARCHER_NOT_FOUND, also 200
      val chosen = h.post(
        "/v1/query",
        query(
          Q.Ambiguous,
          "sync",
          "constraints" -> ujson.Obj("researcherIds" -> ujson.Arr("dblp:homepages/z/Nobody"))
        )
      )
      assertEquals(chosen.status, 200, chosen.text)
      assertEquals(chosen.json("answer")("abstention")("reason").str, "RESEARCHER_NOT_FOUND")

      // the job of an abstention SUCCEEDED
      val job = h.get("/v1/jobs/" + r.json("jobId").str)
      assertEquals(job.json("state").str, "SUCCEEDED")
    }
  }

  test(
    "constraints are applied by the runtime: an operation list that excludes the plan abstains"
  ) {
    Harness.run() { h =>
      val r = h.post(
        "/v1/query",
        query(
          Q.CoauthorBreadth,
          "sync",
          "constraints" -> ujson.Obj("operations" -> ujson.Arr("SHORTEST_PATH"))
        )
      )
      assertEquals(r.status, 200, r.text)
      assertEquals(r.json("answer")("abstention")("reason").str, "NO_VALID_PLAN")
    }
  }

  test("a body over maxBodyBytes: 413 PAYLOAD_TOO_LARGE with both IDs") {
    Harness.run() { h =>
      val big = "{\"question\":\"" + "x" * 20000 + "\",\"mode\":\"sync\"}"
      val r = h.post("/v1/query", big)
      assertEquals(r.status, 413)
      assertEquals(r.code, "PAYLOAD_TOO_LARGE")
      assertErrorHasIds(r)
      // a body of exactly the limit is not refused for its size
      val ok = h.post("/v1/query", "{\"question\":\"" + "x" * 100 + "\",\"mode\":\"sync\"}")
      assertNotEquals(ok.status, 413)
      // an unknown-length (chunked) body is cut off at the limit too
      val client = java.net.http.HttpClient
        .newBuilder()
        .version(java.net.http.HttpClient.Version.HTTP_1_1)
        .build()
      val chunked = client.send(
        java.net.http.HttpRequest
          .newBuilder(java.net.URI.create(h.base + "/v1/query"))
          .POST(
            java.net.http.HttpRequest.BodyPublishers.ofInputStream(() =>
              new java.io.ByteArrayInputStream(big.getBytes(StandardCharsets.UTF_8))
            )
          )
          .build(),
        java.net.http.HttpResponse.BodyHandlers.ofString()
      )
      assertEquals(chunked.statusCode(), 413)
    }
  }

  test("a declared body length over the limit is refused before the body is read") {
    Harness.run() { h =>
      val s = new Socket("127.0.0.1", h.api.boundPort)
      try {
        s.setSoTimeout(5000)
        val out: OutputStream = s.getOutputStream
        // declares 50 MB and sends 20 bytes: the server must answer without waiting for the rest
        out.write(
          ("POST /v1/query HTTP/1.1\r\nHost: x\r\nContent-Type: application/json\r\n" +
            "Content-Length: 50000000\r\n\r\n{\"question\":\"abc\"")
            .getBytes(StandardCharsets.UTF_8)
        )
        out.flush()
        val in: InputStream = s.getInputStream
        val buf = new Array[Byte](512)
        val t0 = System.nanoTime()
        val n = in.read(buf)
        val head = new String(buf, 0, n, StandardCharsets.UTF_8)
        assert(head.startsWith("HTTP/1.1 413"), head)
        assert((System.nanoTime() - t0) / 1000000L < 3000)
        assert(head.toLowerCase.contains("x-request-id:"), head)
        assert(head.toLowerCase.contains("x-trace-id:"), head)
      } finally s.close()
    }
  }

  test("an unknown route is 404 and a wrong method is 405, both typed with IDs") {
    Harness.run() { h =>
      val nf = h.get("/v1/nothing")
      assertEquals(nf.status, 404)
      assertEquals(nf.code, "NOT_FOUND")
      assertErrorHasIds(nf)
      assertEquals(h.get("/").status, 404)
      val m = h.delete("/v1/query")
      assertEquals(m.status, 405)
      assertEquals(m.code, "METHOD_NOT_ALLOWED")
      assertEquals(m.header("Allow"), Some("POST"))
      assertErrorHasIds(m)
      assertEquals(h.get("/v1/query").status, 405)
      assertEquals(h.post("/healthz", "{}").status, 405)
    }
  }

  test("a route of a group that is not running is 404") {
    Harness.run(groups = Set(Group.Evidence)) { h =>
      val r = h.post("/v1/query", query(Q.ByYear))
      assertEquals(r.status, 404)
      assertEquals(r.code, "NOT_FOUND")
      assertEquals(h.get("/v1/graph/nodes/" + TestKit.enc(TestKit.Researcher)).status, 404)
      assertEquals(h.get("/healthz").status, 200)
      assertEquals(h.get("/readyz").status, 200)
      assertEquals(h.get("/metrics").status, 200)
    }
  }

  test("a model failure is an abstention, a missing recording does not break the service") {
    Harness.run() { h =>
      val r = h.post("/v1/query", query("A question that was never recorded"))
      assertEquals(r.status, 200, r.text)
      assert(r.json("answer")("abstention").objOpt.isDefined)
    }
  }
}
