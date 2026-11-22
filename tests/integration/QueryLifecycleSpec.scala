package org.scholarchain.tests

import org.scholarchain.core.Hashing
import org.scholarchain.tests.ServiceFx.{enc, queryBody, Q, Resp, Service}

/** Phase 10 wave 3 (spec gate: "at least one end-to-end API test reaches an evidence-backed answer
  * using bounded fixtures"; S3, S4, S8, S9, S11). A real service on 127.0.0.1 with an ephemeral
  * port, `local` authentication, the benchmark-v1 fixture fakes and the replayed recording, driven
  * through its HTTP API only, with the JDK client.
  *
  * Requirements covered, one assertion group each:
  *   - POST /v1/query sync gives 200, and async gives 202 then a job that reaches SUCCEEDED, whose
  *     result is the answer (spec: synchronous and asynchronous query);
  *   - the explain record is for the same query ID and covers every cited evidence ID (S11);
  *   - every evidence ID cited by a kept claim resolves, from the ID alone, to the same ID (S9);
  *   - X-Request-Id and X-Trace-Id are on every response (S8);
  *   - the answer has a VERIFIED claim with evidence, so the walk cannot pass vacuously;
  *   - added here, beyond the service module's own tests: the content hash of every evidence item
  *     is the same in the audit record and in the evidence API, and it is the content hash of the
  *     returned text (so the evidence is the evidence the audit names); an idempotent replay gives
  *     the same query ID and the same cited evidence set.
  */
class QueryLifecycleSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(180, "s")

  /** What one walk saw, for the report. */
  private final case class Walk(claims: Int, verified: Int, resolved: Int)

  private def assertIds(r: Resp, what: String): Unit = {
    assert(r.header("X-Request-Id").exists(_.nonEmpty), what + ": X-Request-Id")
    assert(r.header("X-Trace-Id").exists(_.nonEmpty), what + ": X-Trace-Id")
  }

  private def keptEvidence(answer: ujson.Value): (List[ujson.Value], Set[String]) = {
    val claims = answer("claims").arr.toList
    val kept = claims.filter(c => Set("VERIFIED", "PARTIALLY_SUPPORTED")(c("status").str))
    kept.foreach(c =>
      assert(c("evidenceIds").arr.nonEmpty, "a kept claim cites evidence: " + c("claimId").str)
    )
    (claims, kept.flatMap(_("evidenceIds").arr.toList.map(_.str)).toSet)
  }

  /** explain, then every cited evidence ID, for an answer already received. */
  private def walk(s: Service, queryId: String, answer: ujson.Value): Walk = {
    val (claims, cited) = keptEvidence(answer)
    val verified =
      claims.filter(c => c("status").str == "VERIFIED" && c("evidenceIds").arr.nonEmpty)
    assert(verified.nonEmpty, "at least one VERIFIED claim with evidence (non-vacuous)")
    assert(cited.nonEmpty)

    val ex = s.get("/v1/explain/" + enc(queryId))
    assertEquals(ex.status, 200, ex.text)
    assertIds(ex, "explain")
    val e = ex.json
    assertEquals(e("queryId").str, queryId)
    val explained = e("evidenceIds").arr.map(_.str).toSet
    assert(cited.subsetOf(explained), "explain covers every cited ID: " + (cited -- explained))
    val auditHash = e("evidence").arr.map(i => i("evidenceId").str -> i("contentHash").str).toMap
    assert(cited.subsetOf(auditHash.keySet), "the audit record describes every cited item")

    cited.foreach { id =>
      val ev = s.get("/v1/evidence/" + enc(id))
      assertEquals(ev.status, 200, id + " " + ev.text)
      assertIds(ev, "evidence " + id)
      val j = ev.json
      assertEquals(j("evidenceId").str, id)
      // cross-module: the audit record (rag + storage) and the evidence API (services) agree
      assertEquals(j("contentHash").str, auditHash(id), "contentHash differs from the audit record")
      if (!j("support")("truncated").bool)
        assertEquals(
          Hashing.contentHash(j("support")("text").str),
          j("contentHash").str,
          "the returned text is not what the hash names"
        )
    }
    Walk(claims.size, verified.size, cited.size)
  }

  test("sync: POST /v1/query, GET /v1/explain, GET /v1/evidence for every cited evidence ID") {
    ServiceFx.withService { s =>
      val post = s.post("/v1/query", queryBody(Q.DirectCoauthors, "sync"))
      assertEquals(post.status, 200, post.text)
      assertIds(post, "query")
      val queryId = post.json("queryId").str
      val w = walk(s, queryId, post.json("answer"))
      println(
        "LIFECYCLE sync question=\"" + Q.DirectCoauthors + "\" claims=" + w.claims +
          " verified=" + w.verified + " evidenceResolved=" + w.resolved
      )
      assertEquals(s.get("/v1/jobs/" + enc(post.json("jobId").str)).json("state").str, "SUCCEEDED")
    }
  }

  test("async: 202 with a job reference, poll the job to SUCCEEDED, result, explain, evidence") {
    ServiceFx.withService { s =>
      val post = s.post("/v1/query", queryBody(Q.DirectCoauthors, "async"))
      assertEquals(post.status, 202, post.text)
      assertIds(post, "query async")
      val queryId = post.json("queryId").str
      val jobId = post.json("jobId").str
      assert(jobId.nonEmpty)

      val deadline = System.currentTimeMillis() + 60000L
      var state = ""
      while (state != "SUCCEEDED" && state != "FAILED" && System.currentTimeMillis() < deadline) {
        val j = s.get("/v1/jobs/" + enc(jobId))
        assertEquals(j.status, 200, j.text)
        assertIds(j, "job")
        assertEquals(j.json("jobId").str, jobId)
        state = j.json("state").str
        if (state != "SUCCEEDED" && state != "FAILED") Thread.sleep(50)
      }
      assertEquals(state, "SUCCEEDED", "the job did not finish within 60 s")

      val res = s.get("/v1/jobs/" + enc(jobId) + "/result")
      assertEquals(res.status, 200, res.text)
      assertIds(res, "job result")
      assertEquals(res.json("queryId").str, queryId)
      val w = walk(s, queryId, res.json("answer"))
      println(
        "LIFECYCLE async question=\"" + Q.DirectCoauthors + "\" claims=" + w.claims +
          " verified=" + w.verified + " evidenceResolved=" + w.resolved
      )
    }
  }

  test("an idempotent replay returns the same query ID, the replay header and the same evidence") {
    ServiceFx.withService { s =>
      val body = queryBody(Q.DirectCoauthors, "sync")
      val key = ("Idempotency-Key", "it-lifecycle-1")
      val first = s.post("/v1/query", body, key)
      assertEquals(first.status, 200, first.text)
      assertEquals(first.header("Idempotent-Replayed"), None)
      val again = s.post("/v1/query", body, key)
      assertEquals(again.status, 200, again.text)
      assertIds(again, "replay")
      assertEquals(again.header("Idempotent-Replayed"), Some("true"))
      assertEquals(again.json("queryId").str, first.json("queryId").str)
      assertEquals(again.json("jobId").str, first.json("jobId").str)
      val (_, c1) = keptEvidence(first.json("answer"))
      val (_, c2) = keptEvidence(again.json("answer"))
      assert(c1.nonEmpty)
      assertEquals(c2, c1)
      walk(s, again.json("queryId").str, again.json("answer"))

      // the same key with another body is refused (S4), and the refusal carries both IDs
      val other = s.post("/v1/query", queryBody(Q.CoauthorBreadth, "sync"), key)
      assertEquals(other.status, 409, other.text)
      assertEquals(other.json("error")("code").str, "IDEMPOTENCY_KEY_REUSED")
      assertEquals(other.json("error")("requestId").str, other.header("X-Request-Id").get)
      assertEquals(other.json("error")("traceId").str, other.header("X-Trace-Id").get)
    }
  }
}
