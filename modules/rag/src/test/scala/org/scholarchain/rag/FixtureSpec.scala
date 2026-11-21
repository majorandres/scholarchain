package org.scholarchain.rag

import org.scholarchain.storage.{SemanticUnit, VectorIndexNames}

/** Checks of the retrieval fixture (phase-08 V10, first half): the fixture units, and the
  * hand-written expectations that precede any embedding of them. There is no vectors file here and
  * no call to an embedding service.
  */
object FixtureSpec {
  val FrozenUnitsSha256: String = "dcff6bc79dde8bb81084bc10095a305d0fae3a70524b21a5f15a6b8089e1bde3"
  val FrozenExpectationsSha256: String =
    "a464e79a4ee2238866943ba23ceab2c6126e820deedc9afc3c822963800fb682"
}

class FixtureSpec extends munit.FunSuite {

  private lazy val expectations: ujson.Obj =
    ujson.read(new String(RagFiles.resourceBytes("/fixture/expectations.json"), "UTF-8")).obj

  private lazy val queries: List[ujson.Obj] = expectations("queries").arr.toList.map(_.obj)

  test("the fixture holds about 40 units of all five document types with unique keys") {
    assertEquals(RagFiles.fixtureLines.size, 40)
    assertEquals(RagFiles.fixture.map(_.unit.vectorKey).distinct.size, 40)
    SemanticUnit.DocumentTypes.foreach(t => assert(RagFiles.ofType(t).size >= 4, t))
    assert(RagFiles.fixture.forall(_.runId.contains("sc-run:v1:fixture")))
  }

  test("every fixture unit renders with the dispatching renderer") {
    RagFiles.fixture.foreach { rec =>
      assert(Templates.renderer(rec).isRight, rec.unit.vectorKey)
    }
  }

  test("there are 8 to 10 expectations, each naming a query, an index and a key for the top 3") {
    assert(queries.size >= 8 && queries.size <= 10, queries.size.toString)
    assertEquals(expectations("topK").num.toInt, 3)
    assertEquals(queries.map(_("id").str).distinct.size, queries.size)
    queries.foreach { q =>
      assert(q("query").str.trim.nonEmpty)
      assert(q("index").str.nonEmpty)
      assert(q("mustContainInTop3").str.nonEmpty)
    }
  }

  test("each expected key is a fixture unit in the index that holds its document type") {
    val ix = RagTestConfig.cfg.storage.vectorIndexes
    val byKey = RagFiles.fixture.map(r => r.unit.vectorKey -> r.unit.documentType).toMap
    queries.foreach { q =>
      val key = q("mustContainInTop3").str
      assert(byKey.contains(key), "no fixture unit has the key " + key)
      assertEquals(
        VectorIndexNames.forDocumentType(byKey(key), ix),
        q("index").str,
        q("id").str
      )
    }
  }

  test("the expectations cover each of the five indexes") {
    assertEquals(
      queries.map(_("index").str).toSet,
      VectorIndexNames.all(RagTestConfig.cfg.storage.vectorIndexes)
    )
  }

  test("the sha256 of the two fixture files, as evidence that the expectations come first") {
    val units = RagFiles.sha256(RagFiles.resourceBytes("/fixture/units.jsonl"))
    val exp = RagFiles.sha256(RagFiles.resourceBytes("/fixture/expectations.json"))
    println("sha256 units.jsonl        " + units)
    println("sha256 expectations.json  " + exp)
    assertEquals(units.length, 64)
    assertEquals(exp.length, 64)
    // The two hashes the frozen fixture was recorded from (the header of vectors.jsonl and
    // fixture-frozen-w1/SHA256SUMS). An edit of either file changes its hash and fails here, in
    // addition to the replay (finding 5). A deliberate new fixture means a new pinned pair.
    assertEquals(units, FixtureSpec.FrozenUnitsSha256)
    assertEquals(exp, FixtureSpec.FrozenExpectationsSha256)
  }
}
