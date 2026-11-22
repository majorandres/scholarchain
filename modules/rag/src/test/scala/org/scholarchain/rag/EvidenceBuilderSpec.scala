package org.scholarchain.rag

import org.scholarchain.core.{EvidenceBundle, EvidenceItem, EvidenceType, TruncationReason}

class EvidenceBuilderSpec extends munit.FunSuite {

  private def gather(id: String, c: org.scholarchain.core.ScholarChainConfig = RT.cfg) =
    RT.runtime(RT.NoLlm, c = c).gather(RT.question(id).question, RT.question(id).plan).toOption.get

  private def types(b: EvidenceBundle): Set[String] = b.items.map(_.evidenceType.wire).toSet

  test(
    "evidence IDs are StableIds.evidenceId hashes, and the same question gives the same bundle"
  ) {
    val a = gather("b09").bundle
    val b = gather("b09").bundle
    assertEquals(a.bundleId, b.bundleId)
    assertEquals(a.items.map(_.evidenceId), b.items.map(_.evidenceId))
    a.items.foreach { i =>
      assert(i.evidenceId.startsWith("sc-evidence:v1:"), i.evidenceId)
      assertEquals(EvidenceItem.validator.validate(i), Nil)
    }
    assertEquals(a.items.map(_.evidenceId).distinct.size, a.items.size)
  }

  test(
    "the type mapping: METRIC, PATH, COAUTHOR_EDGE, COMMUNITY, BRIDGE, PUBLICATION, IDENTITY; PROFILE is never used"
  ) {
    val all = List("b01", "b06", "b09", "b13", "b19", "b22", "b25", "b31", "b33").flatMap(id =>
      gather(id).bundle.items.map(_.evidenceType)
    )
    assertEquals(
      all.toSet.map((t: EvidenceType) => t.wire),
      Set("METRIC", "PATH", "COAUTHOR_EDGE", "COMMUNITY", "BRIDGE", "PUBLICATION", "IDENTITY")
    )
    assert(!all.contains(EvidenceType.Profile))
  }

  test(
    "every item reports the window and the metric version of the run, and points to its source"
  ) {
    val b = gather("b09").bundle
    b.items.foreach { i =>
      assertEquals(i.metricVersion, Some("spark-metrics-v1"))
      assertEquals(i.provenance.runId, RT.served.runId)
      assert(i.provenance.sourceRecordId.nonEmpty)
    }
    val edge = b.items.find(_.evidenceType == EvidenceType.CoauthorEdge).get
    assert(
      edge.s3Pointer.exists(_.startsWith("export/evidence/coauthor/")),
      edge.s3Pointer.toString
    )
    assertEquals(edge.window, Some(RT.cfg.spark.windows("all")))
    assertEquals(b.windows, List(RT.cfg.spark.windows("all")))
    assertEquals(b.runId, RT.served.runId)
  }

  test("an item's text is a compact JSON fact, with no retrieved document") {
    gather("b13").bundle.items.foreach { i =>
      val j = ujson.read(i.text)
      assert(j.obj.contains("kind"), i.text)
      assert(i.text.length < 1200, i.text.length.toString)
    }
  }

  test("a temporal comparison reports two windows in order") {
    val b = gather("b28").bundle
    assertEquals(b.windows, List(RT.cfg.spark.windows("2023"), RT.cfg.spark.windows("2024")))
    assertEquals(b.items.flatMap(_.window).distinct.size, 2)
  }

  test("graph evidence and semantic context are kept apart by type") {
    val sem = gather("b37").bundle
    assertEquals(types(sem), Set("SEMANTIC"))
    sem.items.foreach { i =>
      assertEquals(i.metricVersion, None)
      assert(i.s3Pointer.isDefined)
    }
    assert((types(gather("b09").bundle) - "SEMANTIC").nonEmpty)
  }

  test("max evidence items: the first items are kept, the rest dropped and counted by type") {
    val c = RT.cfgWith(Map("SCHOLARCHAIN_RAG_LIMITS_MAX_EVIDENCE_ITEMS" -> "3"))
    val full = gather("b09").bundle
    val cut = gather("b09", c).bundle
    assertEquals(cut.items.size, 3)
    assertEquals(cut.items.map(_.evidenceId), full.items.take(3).map(_.evidenceId))
    val t = cut.truncation.get
    assertEquals(t.reasons, List(TruncationReason.MaxEvidenceItems))
    assertEquals(t.droppedByType.values.sum, full.items.size - 3)
    assertEquals(EvidenceBundle.validator.validate(cut), Nil)
    assertEquals(full.truncation, None)
  }

  test(
    "max context chars: items are kept while their texts fit, and the note says which limit was reached"
  ) {
    val c = RT.cfgWith(Map("SCHOLARCHAIN_RAG_LIMITS_MAX_CONTEXT_CHARS" -> "700"))
    val cut = gather("b09", c).bundle
    assert(cut.items.map(_.text.length).sum <= 700)
    assert(cut.items.nonEmpty)
    assertEquals(cut.truncation.get.reasons, List(TruncationReason.MaxContextChars))
    assert(cut.truncation.get.droppedByType.nonEmpty)
  }

  test("two identical plans are one plan, and an identical fact from two plans is one item") {
    val rt = RT.runtime(RT.NoLlm)
    val d = RT.draft("DIRECT_COAUTHORS", List("Alice Archer"))
    val Right(g) = rt.gather("q", List(d, d)): @unchecked
    val Right(single) = rt.gather("q", List(d)): @unchecked
    assertEquals(g.bundle.bundleId, single.bundle.bundleId)
    assertEquals(g.bundle.planIds.size, 1)
    // two different plans that need the same identity fact give it once
    val Right(two) =
      rt.gather("q", List(d, RT.draft("MAX_TEAM_SIZE", List("Alice Archer")))): @unchecked
    assertEquals(two.bundle.planIds.size, 2)
    assertEquals(two.bundle.items.map(_.evidenceId).distinct.size, two.bundle.items.size)
    assertEquals(EvidenceBundle.validator.validate(two.bundle), Nil)
  }

  test("the semantic part keeps its own character budget inside the bundle") {
    val c = RT.cfgWith(Map("SCHOLARCHAIN_RAG_SEMANTIC_CONTEXT_MAX_CHARS" -> "1500"))
    val g = gather("b37", c)
    val chars = g.bundle.items.map(i => ujson.read(i.text)("text").str.length).sum
    assert(chars <= 1500, chars.toString)
  }
}
