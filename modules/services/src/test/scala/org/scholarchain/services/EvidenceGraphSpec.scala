package org.scholarchain.services

import org.scholarchain.core.Ids

/** The evidence, graph and explain routes (S9, S10, S11) and the full lifecycle with fakes. */
class EvidenceGraphSpec extends munit.FunSuite {

  import TestKit.{query, enc, Q, Researcher}

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(120, "s")

  private def assertErrorHasIds(r: Resp): Unit = {
    assertEquals(r.error("requestId").str, r.header("X-Request-Id").get)
    assertEquals(r.error("traceId").str, r.header("X-Trace-Id").get)
  }

  // ------------------------------------------------------------------------------ lifecycle

  test("full lifecycle with fakes: POST sync, explain, every cited evidence ID resolves") {
    Harness.run() { h =>
      val post = h.post("/v1/query", query(Q.DirectCoauthors))
      assertEquals(post.status, 200, post.text)
      val queryId = post.json("queryId").str
      val answer = post.json("answer")
      val claims = answer("claims").arr.toList
      assert(claims.nonEmpty)
      val cited = claims.flatMap(_("evidenceIds").arr.toList.map(_.str)).distinct
      assert(cited.nonEmpty, "the answer cites evidence")
      assert(
        claims.exists(c => c("status").str == "VERIFIED" && c("evidenceIds").arr.nonEmpty),
        "at least one evidence-backed, verified claim"
      )

      // explain: plans, stages, versions, evidence IDs, verification status; no hidden reasoning
      val ex = h.get("/v1/explain/" + queryId)
      assertEquals(ex.status, 200, ex.text)
      val e = ex.json
      assertEquals(e("queryId").str, queryId)
      assertEquals(e("auditVersion").str, "rag-audit@1")
      assert(e("plans").arr.nonEmpty)
      assert(e("stages").arr.map(_("stage").str).toList.contains("synthesis"))
      assert(e("stages").arr.forall(s => s("latencyMs").num >= 0))
      assertEquals(
        e("prompts").arr.map(_("version").str).toList.sorted,
        List("answer-synthesis@2", "query-planner@1")
      )
      assert(e("prompts").arr.forall(_("sha256").str.length == 64))
      assert(e("schemas").arr.forall(_("sha256").str.length == 64))
      assert(e("models")("modelId").str.nonEmpty)
      assert(e("tokens")("input").num > 0)
      assertEquals(e("answerStatus").str, answer("answerStatus").str)
      assertEquals(e("claims").arr.size, claims.size)
      assert(e("claims").arr.forall(c => c("status").str.nonEmpty && c("reason").str.nonEmpty))
      val explained = e("evidenceIds").arr.map(_.str).toSet
      assert(cited.forall(explained.contains), "every cited ID is in the audit record")
      val text = ex.text
      assert(!text.contains(Q.DirectCoauthors), "the question text is not returned")
      assert(!text.toLowerCase.contains("thinking"))

      // every evidence ID of the audit record resolves, from the ID alone
      explained.foreach { id =>
        val ev = h.get("/v1/evidence/" + enc(id))
        assertEquals(ev.status, 200, id + " " + ev.text)
        val j = ev.json
        assertEquals(j("evidenceId").str, id)
        assert(j("evidenceType").str.nonEmpty)
        assert(j("provenance")("runId").str.nonEmpty)
        assertEquals(j("sourceRecordId").str, j("provenance")("sourceRecordId").str)
        assert(j("contentHash").str.startsWith("sha256:"))
        assert(j("support")("text").str.nonEmpty)
        assertEquals(j("support")("truncated").bool, false)
      }
      assertEquals(h.get("/v1/jobs/" + post.json("jobId").str).json("state").str, "SUCCEEDED")
    }
  }

  test("the lifecycle through the async path ends in the same explain and evidence") {
    Harness.run() { h =>
      val ref = h.post("/v1/query", query(Q.CoauthorBreadth, "async")).json
      val jobId = ref("jobId").str
      assert(Harness.eventually()(h.get("/v1/jobs/" + jobId).json("state").str == "SUCCEEDED"))
      val result = h.get("/v1/jobs/" + jobId + "/result").json
      val cited = result("answer")("claims").arr.flatMap(_("evidenceIds").arr.map(_.str)).toSet
      assert(cited.nonEmpty)
      val ex = h.get("/v1/explain/" + ref("queryId").str).json
      assert(cited.subsetOf(ex("evidenceIds").arr.map(_.str).toSet))
      cited.foreach(id => assertEquals(h.get("/v1/evidence/" + enc(id)).status, 200))
    }
  }

  // ------------------------------------------------------------------------------ evidence

  test("missing evidence: 404 NOT_FOUND for an unknown and a malformed ID, with both IDs") {
    Harness.run() { h =>
      val unknown = "sc-evidence:v1:" + "0" * 64
      val r = h.get("/v1/evidence/" + enc(unknown))
      assertEquals(r.status, 404)
      assertEquals(r.code, "NOT_FOUND")
      assertEquals(r.error("retryable").bool, false)
      assertErrorHasIds(r)
      List("nope", "sc-evidence:v1:zz", "sc-query:v1:" + "0" * 64, "%00").foreach { id =>
        val m = h.get("/v1/evidence/" + id)
        assertEquals(m.status, 404, id)
        assertEquals(m.code, "NOT_FOUND")
      }
    }
  }

  test("the supporting content is capped at services.evidence.maxSupportChars and says so") {
    Harness.run(env = Map("SCHOLARCHAIN_SERVICES_EVIDENCE_MAX_SUPPORT_CHARS" -> "20")) { h =>
      val post = h.post("/v1/query", query(Q.DirectCoauthors)).json
      val id = post("answer")("claims").arr.head("evidenceIds").arr.head.str
      val ev = h.get("/v1/evidence/" + enc(id)).json
      assertEquals(ev("support")("text").str.length, 20)
      assertEquals(ev("support")("truncated").bool, true)
      assert(ev("support")("totalChars").num > 20)
    }
  }

  test("explain: an unknown, malformed or not yet audited query is 404") {
    Harness.run() { h =>
      val r = h.get("/v1/explain/sc-query:v1:" + "1" * 64)
      assertEquals(r.status, 404)
      assertEquals(r.code, "NOT_FOUND")
      assertErrorHasIds(r)
      assertEquals(h.get("/v1/explain/xyz").status, 404)
    }
  }

  // ------------------------------------------------------------------------------ graph

  test("a node: its label, ID and display properties; unknown and malformed IDs are 404") {
    Harness.run() { h =>
      val r = h.get("/v1/graph/nodes/" + enc(Researcher))
      assertEquals(r.status, 200, r.text)
      assertEquals(r.json("id").str, Researcher)
      assertEquals(r.json("label").str, "Researcher")
      assert(r.json("properties").obj.contains("displayName"))
      List("nameKey", "baseNameKey", "externalIds", "runId").foreach(k =>
        assert(!r.json("properties").obj.contains(k), k)
      )
      val missing = h.get("/v1/graph/nodes/" + enc("dblp:homepages/z/NoSuchPerson"))
      assertEquals(missing.status, 404)
      assertEquals(missing.code, "NOT_FOUND")
      assertErrorHasIds(missing)
      assertEquals(h.get("/v1/graph/nodes/%20").status, 404)
      assertEquals(h.get("/v1/graph/nodes/DROP").status, 404)
    }
  }

  private def pages(
      h: Harness,
      limit: Int,
      edgeType: String = "COAUTHORED_WITH"
  ): List[ujson.Value] = {
    def go(cursor: Option[String], acc: List[ujson.Value]): List[ujson.Value] = {
      val q = "?edgeType=" + edgeType + "&window=all&limit=" + limit +
        cursor.map(c => "&cursor=" + enc(c)).getOrElse("")
      val r = h.get("/v1/graph/nodes/" + enc(Researcher) + "/neighbors" + q)
      assertEquals(r.status, 200, r.text)
      val j = r.json
      assert(j("edges").arr.size <= limit, "a page never exceeds its limit")
      j("nextCursor").strOpt match {
        case Some(c) =>
          assertEquals(j("hasMore").bool, true)
          go(Some(c), acc :+ j)
        case None =>
          assertEquals(j("hasMore").bool, false)
          acc :+ j
      }
    }
    go(None, Nil)
  }

  test("graph pagination is deterministic across pages and bounded by the page size") {
    Harness.run(env = Map("SCHOLARCHAIN_SERVICES_GRAPH_MAX_PAGE_SIZE" -> "2")) { h =>
      val one = pages(h, 1)
      val ids1 = one.flatMap(_("edges").arr.map(_("edgeId").str))
      assertEquals(ids1.size, 3, "three coauthors in window all")
      assertEquals(ids1, ids1.sorted, "ordered by edge ID")
      assertEquals(ids1.distinct, ids1, "no edge repeats across pages")
      assertEquals(one.size, 3)
      // the same traversal again gives the same pages
      assertEquals(pages(h, 1).map(_.render()), one.map(_.render()))
      // a different page size covers the same edges in the same order
      val two = pages(h, 2)
      assertEquals(two.flatMap(_("edges").arr.map(_("edgeId").str)), ids1)
      assertEquals(two.size, 2)
      // the default limit is the configured page size
      val dflt = h.get(
        "/v1/graph/nodes/" + enc(Researcher) + "/neighbors?edgeType=COAUTHORED_WITH&window=all"
      )
      assertEquals(dflt.json("limit").num.toInt, 2)
      assertEquals(dflt.json("edges").arr.size, 2)
      assertEquals(dflt.json("hasMore").bool, true)
      // the edge carries its fields
      val e = one.head("edges").arr.head
      assertEquals(e("edgeType").str, "COAUTHORED_WITH")
      assert(e("coauthor")("jointPublicationCount").num >= 1)
      assert(e("authored").isNull)
      assert(Ids.isResearcherId(e("neighborId").str))
    }
  }

  test(
    "authored neighbours: the edge type is accepted; the fixture's AUTHORED edges have no year"
  ) {
    // the benchmark world gives its AUTHORED edges no `year`, and an edge with no year is in no
    // window (storage rule), so the page is empty. The node exists, so it is 200, not 404.
    Harness.run() { h =>
      val ps = pages(h, 2, "AUTHORED")
      assertEquals(ps.size, 1)
      assertEquals(ps.head("edges").arr.size, 0)
      assertEquals(ps.head("hasMore").bool, false)
      assertEquals(ps.head("edgeType").str, "AUTHORED")
      assert(ps.head("nextCursor").isNull)
    }
  }

  test("bad graph parameters: 422 UNSUPPORTED_CONSTRAINT naming the parameter") {
    Harness.run(env = Map("SCHOLARCHAIN_SERVICES_GRAPH_MAX_PAGE_SIZE" -> "5")) { h =>
      val base = "/v1/graph/nodes/" + enc(Researcher) + "/neighbors"
      def rejected(qs: String, mention: String): Unit = {
        val r = h.get(base + qs)
        assertEquals(r.status, 422, qs + " " + r.text)
        assertEquals(r.code, "UNSUPPORTED_CONSTRAINT")
        assert(r.error("message").str.contains(mention), r.text)
        assertErrorHasIds(r)
      }
      rejected("", "edgeType")
      rejected("?edgeType=FRIEND_OF", "edgeType")
      rejected("?edgeType=coauthored_with", "edgeType")
      rejected("?edgeType=COAUTHORED_WITH&window=1999", "window")
      rejected("?edgeType=COAUTHORED_WITH&limit=0", "limit")
      rejected("?edgeType=COAUTHORED_WITH&limit=6", "limit")
      rejected("?edgeType=COAUTHORED_WITH&limit=-1", "limit")
      rejected("?edgeType=COAUTHORED_WITH&limit=many", "limit")
      rejected("?edgeType=COAUTHORED_WITH&depth=2", "depth")
      rejected("?edgeType=COAUTHORED_WITH&edgeType=AUTHORED", "edgeType")
      rejected("?edgeType=COAUTHORED_WITH&cursor=!!!", "cursor")
      rejected(
        "?edgeType=COAUTHORED_WITH&cursor=" + java.util.Base64.getUrlEncoder
          .withoutPadding()
          .encodeToString("plain text".getBytes),
        "cursor"
      )
      // a cursor made for one window or edge type is refused on another
      val first = h.get(base + "?edgeType=COAUTHORED_WITH&window=all&limit=1").json
      val cursor = first("nextCursor").str
      rejected("?edgeType=COAUTHORED_WITH&window=2023&cursor=" + enc(cursor), "cursor")
      rejected("?edgeType=AUTHORED&window=all&cursor=" + enc(cursor), "cursor")
      assertEquals(
        h.get(base + "?edgeType=COAUTHORED_WITH&window=all&cursor=" + enc(cursor)).status,
        200
      )
      // an unknown node is 404, not an empty page
      val none = h.get(
        "/v1/graph/nodes/" + enc(
          "dblp:homepages/z/NoSuchPerson"
        ) + "/neighbors?edgeType=COAUTHORED_WITH"
      )
      assertEquals(none.status, 404)
    }
  }

  test("the cursor round trip rejects tampering") {
    import org.scholarchain.storage.NeighborEdgeType
    val c = Cursor.encode(NeighborEdgeType.Coauthored, "all", "sc-edge:v1:abc")
    assertEquals(Cursor.decode(c, NeighborEdgeType.Coauthored, "all"), Some("sc-edge:v1:abc"))
    assertEquals(Cursor.decode(c, NeighborEdgeType.Authored, "all"), None)
    assertEquals(Cursor.decode(c, NeighborEdgeType.Coauthored, "2023"), None)
    assertEquals(Cursor.decode(c.dropRight(2), NeighborEdgeType.Coauthored, "all"), None)
    assertEquals(Cursor.decode("", NeighborEdgeType.Coauthored, "all"), None)
    assertEquals(Cursor.decode("x" * 5000, NeighborEdgeType.Coauthored, "all"), None)
  }
}
