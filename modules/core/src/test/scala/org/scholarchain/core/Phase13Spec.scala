package org.scholarchain.core

/** Phase 13, wave 1: the retrieval mode and the optional request and trace IDs of `rag-audit@1`
  * (Phase 10 M5).
  */
class Phase13Spec extends munit.FunSuite {

  private def auditText(name: String): String = {
    val in = getClass.getClassLoader.getResourceAsStream("audit/" + name + ".jsonl")
    val line =
      try scala.io.Source.fromInputStream(in, "UTF-8").mkString
      finally in.close()
    ujson.read(line.trim)("bundle_json")("S").str
  }

  private def audit(name: String): RagAuditRecord =
    RagAuditRecord.parse(auditText(name)) match {
      case Right(r) => r
      case Left(es) => fail("cannot parse " + name + ": " + es)
    }

  // ----- RetrievalMode -------------------------------------------------------------------------

  test("RetrievalMode: wire strings, default and parse") {
    assertEquals(RetrievalMode.values.map(_.wire), List("fused", "graph", "vector"))
    assertEquals(RetrievalMode.Default, RetrievalMode.Fused)
    assertEquals(RetrievalMode.parse("fused"), Right(RetrievalMode.Fused))
    assertEquals(RetrievalMode.parse("graph"), Right(RetrievalMode.Graph))
    assertEquals(RetrievalMode.parse("vector"), Right(RetrievalMode.Vector))
  }

  test("RetrievalMode: any other value is refused, and the error does not echo the text") {
    val hostile = "FUSED<script>alert(1)</script>"
    List("", "Fused", "both", " fused", hostile).foreach { s =>
      RetrievalMode.parse(s) match {
        case Left(e) =>
          assert(e.contains("retrievalMode must be one of: fused, graph, vector"), e)
          assert(!e.contains("script"), e)
        case Right(m) => fail("accepted " + s + " as " + m)
      }
    }
  }

  test("RetrievalMode.fromJson: absent or null is the default, a non-string is refused") {
    assertEquals(RetrievalMode.fromJson(None), Right(RetrievalMode.Fused))
    assertEquals(RetrievalMode.fromJson(Some(ujson.Null)), Right(RetrievalMode.Fused))
    assertEquals(RetrievalMode.fromJson(Some(ujson.Str("graph"))), Right(RetrievalMode.Graph))
    assert(RetrievalMode.fromJson(Some(ujson.Num(1))).isLeft)
    assert(RetrievalMode.fromJson(Some(ujson.Str("nope"))).isLeft)
  }

  // ----- rag-audit@1 additive fields -----------------------------------------------------------

  test("audit: a record without the new fields reads back unchanged and writes the same bytes") {
    List("phase9-answered-old", "phase9-abstain-old", "phase9-answered-new").foreach { n =>
      val text = auditText(n)
      val r = audit(n)
      assertEquals(r.requestId, None)
      assertEquals(r.traceId, None)
      assertEquals(r.retrievalMode, None)
      assertEquals(RagAuditRecord.write(r), text)
      assertEquals(RagAuditRecord.validate(r), Nil)
    }
  }

  test("audit: requestId, traceId and retrievalMode are additive and round-trip") {
    val base = audit("phase9-answered-old")
    val baseText = RagAuditRecord.write(base)
    val r = base.copy(
      requestId = Some("req-1"),
      traceId = Some("trace-1"),
      retrievalMode = Some(RetrievalMode.Vector)
    )
    val text = RagAuditRecord.write(r)
    assertEquals(
      text,
      baseText.dropRight(1) +
        ",\"requestId\":\"req-1\",\"traceId\":\"trace-1\",\"retrievalMode\":\"vector\"}"
    )
    assertEquals(RagAuditRecord.parse(text), Right(r))
    assertEquals(RagAuditRecord.validate(r), Nil)
    assertEquals(
      RagAuditRecord.fromJson(ujson.read(text)).map(_.auditVersion),
      Right("rag-audit@1")
    )
  }

  test("audit: retrievalMode is omitted when it is the default fused") {
    val base = audit("phase9-answered-old")
    assertEquals(
      RagAuditRecord.write(base.copy(retrievalMode = Some(RetrievalMode.Fused))),
      RagAuditRecord.write(base)
    )
    assert(!RagAuditRecord.write(base.copy(retrievalMode = None)).contains("retrievalMode"))
    assert(
      RagAuditRecord
        .write(base.copy(retrievalMode = Some(RetrievalMode.Graph)))
        .contains("\"retrievalMode\":\"graph\"")
    )
  }

  test("audit: an unknown retrievalMode, or a non-string requestId, is a violation") {
    val text = RagAuditRecord.write(audit("phase9-answered-old"))
    val withBad = text.dropRight(1) + ",\"retrievalMode\":\"both\"}"
    assert(RagAuditRecord.parse(withBad).isLeft)
    val badId = text.dropRight(1) + ",\"requestId\":7}"
    assert(RagAuditRecord.parse(badId).isLeft)
  }
}
