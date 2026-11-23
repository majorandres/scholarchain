package org.scholarchain.services

import org.scholarchain.core.{RagAuditRecord, RetrievalMode}

/** Phase 13, wave 1: the `retrievalMode` body field and the request and trace IDs in the audit
  * record (Phase 10 HD-M5).
  */
class Phase13Spec extends munit.FunSuite {

  import TestKit.{query, Q}

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(120, "s")

  private val KeyHeader = "Idempotency-Key"

  /** The audit record of a query, read from the stores behind the service. */
  private def audit(b: FixtureBackends, queryId: String): RagAuditRecord = {
    val summary = b.sessions.get(queryId).getOrElse(fail("no session for " + queryId))
    val bundleId = ujson.read(summary.payloadJson)("bundleId").str
    val stored = b.bundles.get(queryId, bundleId).getOrElse(fail("no bundle for " + queryId))
    RagAuditRecord.parse(stored.bundleJson).fold(e => fail(e.toString), identity)
  }

  private def withBackends[T](f: (Harness, FixtureBackends) => T): T = {
    val fb = new FixtureBackends(TestKit.world, TestKit.replay(), SystemClock)
    Harness.run(backends = Some(_ => fb))(h => f(h, fb))
  }

  private def withMode(question: String, mode: String, rm: ujson.Value): String =
    query(question, mode, "retrievalMode" -> rm)

  test("an invalid or non-string retrievalMode is 400 INVALID_REQUEST with both IDs") {
    Harness.run() { h =>
      List[ujson.Value](
        ujson.Str("hybrid"),
        ujson.Str("GRAPH"),
        ujson.Str(""),
        ujson.Num(1),
        ujson.Bool(true),
        ujson.Arr("graph"),
        ujson.Obj()
      ).foreach { bad =>
        val r = h.post("/v1/query", withMode(Q.ByYear, "sync", bad))
        assertEquals(r.status, 400, r.text)
        assertEquals(r.code, "INVALID_REQUEST")
        assertEquals(r.error("requestId").str, r.header("X-Request-Id").get)
        assertEquals(r.error("traceId").str, r.header("X-Trace-Id").get)
      }
      val echo = h.post("/v1/query", withMode(Q.ByYear, "sync", ujson.Str("secret-marker-x")))
      assertEquals(echo.status, 400)
      assert(!echo.text.contains("secret-marker-x"), "the caller's value is not echoed")
    }
  }

  test("fused, graph, vector and an absent or null retrievalMode are accepted") {
    Harness.run() { h =>
      List[ujson.Value](ujson.Str("fused"), ujson.Str("graph"), ujson.Str("vector"), ujson.Null)
        .foreach { m =>
          val r = h.post("/v1/query", withMode(Q.CoauthorBreadth, "sync", m))
          assertEquals(r.status, 200, r.text)
        }
    }
  }

  test("the same Idempotency-Key with a different retrievalMode is 409, not a replay") {
    Harness.run() { h =>
      val first =
        h.post("/v1/query", withMode(Q.CoauthorBreadth, "sync", "graph"), KeyHeader -> "k-mode-1")
      assertEquals(first.status, 200, first.text)
      val other =
        h.post("/v1/query", withMode(Q.CoauthorBreadth, "sync", "vector"), KeyHeader -> "k-mode-1")
      assertEquals(other.status, 409, other.text)
      assertEquals(other.code, "IDEMPOTENCY_KEY_REUSED")
      val same =
        h.post("/v1/query", withMode(Q.CoauthorBreadth, "sync", "graph"), KeyHeader -> "k-mode-1")
      assertEquals(same.status, 200)
      assertEquals(same.header("Idempotent-Replayed"), Some("true"))
    }
  }

  test("the mode reaches the runtime on the sync path: the audit record holds it") {
    withBackends { (h, fb) =>
      val r = h.post("/v1/query", withMode(Q.CoauthorBreadth, "sync", "graph"))
      assertEquals(r.status, 200, r.text)
      assertEquals(audit(fb, r.json("queryId").str).retrievalMode, Some(RetrievalMode.Graph))
      val d = h.post("/v1/query", query(Q.ByYear))
      assertEquals(d.status, 200, d.text)
      assertEquals(audit(fb, d.json("queryId").str).retrievalMode, None)
    }
  }

  test("the mode reaches the runtime on the async path: the audit record holds it") {
    withBackends { (h, fb) =>
      val r = h.post("/v1/query", withMode(Q.CoauthorBreadth, "async", "vector"))
      assertEquals(r.status, 202, r.text)
      val queryId = r.json("queryId").str
      assert(
        Harness.eventually()(scala.util.Try(audit(fb, queryId)).isSuccess),
        "the job finished and was audited"
      )
      assertEquals(audit(fb, queryId).retrievalMode, Some(RetrievalMode.Vector))
    }
  }

  test("the request and trace IDs of the HTTP request are in the audit record, sync") {
    withBackends { (h, fb) =>
      val r = h.post("/v1/query", query(Q.CoauthorBreadth))
      assertEquals(r.status, 200, r.text)
      val rec = audit(fb, r.json("queryId").str)
      assertEquals(rec.requestId, r.header("X-Request-Id"))
      assertEquals(rec.traceId, r.header("X-Trace-Id"))
      assert(rec.requestId.exists(_.nonEmpty) && rec.traceId.exists(_.nonEmpty))
    }
  }

  test("the request and trace IDs of the HTTP request are in the audit record, async") {
    withBackends { (h, fb) =>
      val r = h.post("/v1/query", query(Q.CoauthorBreadth, "async"))
      assertEquals(r.status, 202, r.text)
      val queryId = r.json("queryId").str
      assert(Harness.eventually()(scala.util.Try(audit(fb, queryId)).isSuccess))
      val rec = audit(fb, queryId)
      assertEquals(rec.requestId, r.header("X-Request-Id"))
      assertEquals(rec.traceId, r.header("X-Trace-Id"))
    }
  }
}
