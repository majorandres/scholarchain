package org.scholarchain.storage

import org.scholarchain.storage.fake.InMemoryVectorBackend

class VectorStoreSpec extends munit.FunSuite {
  import MetaValue._

  private val Index = "researcher-profile-v1"
  private val Dim = 4

  private def md(
      textHash: String = "sha256:t1",
      model: String = "voyage-x",
      extra: Map[String, MetaValue] = Map.empty
  ): VectorMetadata =
    VectorMetadata(
      Map[String, MetaValue](
        "documentType" -> Text("researcher-profile"),
        "runId" -> Text("run-1"),
        "embeddingModel" -> Text(model)
      ) ++ extra,
      "s3://test-rag-bucket/semantic-context/run=run-1/r1.txt",
      textHash
    )

  private def vec(
      id: String,
      emb: IndexedSeq[Float] = Vector(1f, 0f, 0f, 0f),
      m: VectorMetadata = md()
  ): VectorRecord = VectorRecord(VectorMetadata.vectorKey("researcher-profile", id, "all"), emb, m)

  private final class Fixture(maxBatch: Int = 500, isTransient: Throwable => Boolean = _ => false) {
    val backend = new InMemoryVectorBackend()
    val sleeper = new RecordingSleeper
    val store = new BackedVectorStore(
      backend,
      Set(Index),
      new VectorValidator(Dim),
      maxBatch,
      TestConfig.cfg.storage.batch.getVectors,
      TestRetry.policy(sleeper, 3),
      isTransient
    )
  }

  test("the vector key is <documentType>:<entityId>:<window>") {
    assertEquals(
      VectorMetadata.vectorKey("paper-abstract", "doi:10/x", "all"),
      "paper-abstract:doi:10/x:all"
    )
  }

  // ---------------------------------------------------------------- validator

  test("validator: dimension, key count, value length and size limits") {
    val v = new VectorValidator(Dim)
    assertEquals(v.problems(vec("a")), Nil)
    assert(v.problems(vec("a", emb = Vector(1f, 2f))).exists(_.contains("dimension 2 is not 4")))
    val longValue = md(extra = Map("researcherId" -> Text("x" * 257)))
    assert(v.problems(vec("a", m = longValue)).exists(_.contains("over 256")))
    assertEquals(v.problems(vec("a", m = md(extra = Map("venueId" -> Text("y" * 256))))), Nil)
    // more than 2 KB of filterable metadata: ten 256-character values under ten different keys
    val keys = List(
      "researcherId",
      "communityId",
      "topicId",
      "institutionId",
      "workId",
      "venueId",
      "source",
      "startResearcherId",
      "endResearcherId"
    )
    val over2k = md(extra = keys.map(k => k -> (Text("z" * 256): MetaValue)).toMap)
    assert(v.problems(vec("a", m = over2k)).exists(_.contains("over 2048")))
  }

  test("validator: more than 50 metadata keys is rejected") {
    val v = new VectorValidator(Dim)
    val many = VectorMetadata(
      (1 to 50).map(i => ("k" + i) -> (Text("v"): MetaValue)).toMap ++ md().filterable,
      "s3://b/k",
      "sha256:t"
    )
    val problems = v.problems(vec("a", m = many))
    assert(problems.exists(_.contains("more than 50 metadata keys")), problems.toString)
  }

  test("validator: missing or malformed metadata is rejected") {
    val v = new VectorValidator(Dim)
    val noModel = md().copy(filterable = md().filterable - "embeddingModel")
    assert(
      v.problems(vec("a", m = noModel))
        .exists(_.contains("missing required metadata key embeddingModel"))
    )
    assert(
      v.problems(vec("a", m = md(extra = Map("mystery" -> Text("x")))))
        .exists(_.contains("unknown metadata key"))
    )
    assert(
      v.problems(vec("a", m = md(extra = Map("year" -> Text("2024")))))
        .exists(_.contains("must be a whole number"))
    )
    assert(
      v.problems(vec("a", m = md(extra = Map("researcherId" -> Whole(3)))))
        .exists(_.contains("must be text"))
    )
    assert(
      v.problems(vec("a", m = md(extra = Map("textS3Uri" -> Text("s3://b/k")))))
        .exists(_.contains("non-filterable"))
    )
    assert(v.problems(vec("a", m = md().copy(textS3Uri = "https://x"))).exists(_.contains("s3://")))
    assert(v.problems(vec("a", m = md().copy(textHash = ""))).exists(_.contains("textHash")))
    assert(v.problems(vec("a", emb = Vector(Float.NaN, 0f, 0f, 0f))).exists(_.contains("NaN")))
    val wrongKey = vec("a").copy(key = "other-type:a:all")
    assert(v.problems(wrongKey).exists(_.contains("documentType")))
  }

  test("validator: long text cannot be put into vector metadata") {
    val v = new VectorValidator(Dim)
    val withText = md(extra = Map("source" -> Text("a long profile text " * 40)))
    assert(v.problems(vec("a", m = withText)).nonEmpty)
  }

  // ---------------------------------------------------------------- put

  test("put writes new vectors in batches of at most the configured size") {
    val f = new Fixture(maxBatch = 500)
    val r = f.store.put(Index, (1 to 1200).map(i => vec("r" + i)), None)
    assertEquals((r.written.size, r.skipped, r.rejected), (1200, Nil, Nil))
    assertEquals(f.backend.batchSizes.toList, List(500, 500, 200))
    assertEquals(f.backend.count(Index), 1200)
  }

  test("idempotent reload: the same text hash and embedding model is skipped, nothing is sent") {
    val f = new Fixture
    val vs = (1 to 3).map(i => vec("r" + i))
    f.store.put(Index, vs, None)
    val sent = f.backend.batchSizes.size
    val again = f.store.put(Index, vs, None)
    assertEquals((again.written, again.skipped.size, again.rejected), (Nil, 3, Nil))
    assertEquals(f.backend.batchSizes.size, sent)
  }

  test("a key reused with different text is rejected and the stored vector is unchanged") {
    val f = new Fixture
    f.store.put(Index, Seq(vec("r1")), None)
    val changed = vec("r1", emb = Vector(0f, 1f, 0f, 0f), m = md(textHash = "sha256:OTHER"))
    val r = f.store.put(Index, Seq(changed), None)
    assertEquals(r.written, Nil)
    assertEquals(r.rejected.map(_.reason), List("key reused with different text"))
    val hit = f.store.query(Index, Vector(1f, 0f, 0f, 0f), 1, None).head
    assertEquals(hit.metadata.textHash, "sha256:t1")
  }

  test("a key reused with a different embedding model is rejected too") {
    val f = new Fixture
    f.store.put(Index, Seq(vec("r1")), None)
    val r = f.store.put(Index, Seq(vec("r1", m = md(model = "voyage-y"))), None)
    assertEquals(r.rejected.map(_.reason), List("key reused with a different embedding model"))
  }

  test("replace with a reason overwrites and records it; an empty reason is refused") {
    val f = new Fixture
    f.store.put(Index, Seq(vec("r1")), None)
    val changed = vec("r1", m = md(textHash = "sha256:NEW"))
    val r = f.store.put(Index, Seq(changed), Some("profile template v2"))
    assertEquals(r.written, List(changed.key))
    assertEquals(r.replaced, List(ReplacedVector(changed.key, "profile template v2")))
    assertEquals(
      f.store.query(Index, Vector(1f, 0f, 0f, 0f), 1, None).head.metadata.textHash,
      "sha256:NEW"
    )
    intercept[MalformedItem](f.store.put(Index, Seq(changed), Some("  ")))
  }

  test("duplicate keys in one call: identical text is skipped, different text is rejected") {
    val f = new Fixture
    val a = vec("r1")
    val r = f.store.put(
      Index,
      Seq(a, a, a.copy(metadata = md(textHash = "sha256:other")), vec("r2")),
      None
    )
    assertEquals(r.written.toSet, Set(a.key, vec("r2").key))
    assertEquals(r.skipped, List(a.key))
    assertEquals(r.rejected.map(_.reason), List("duplicate key in the batch with different text"))
  }

  test("invalid vectors are rejected with their reason and never sent") {
    val f = new Fixture
    val r = f.store.put(Index, Seq(vec("ok"), vec("bad", emb = Vector(1f))), None)
    assertEquals(r.written, List(vec("ok").key))
    assertEquals(r.rejected.map(_.key), List(vec("bad").key))
    assertEquals(f.backend.count(Index), 1)
    assert(r.rejected.head.toJsonLine.contains("\"reason\""))
  }

  test("every input key lands in exactly one result list") {
    val f = new Fixture
    f.store.put(Index, Seq(vec("old")), None)
    val input = Seq(vec("old"), vec("new"), vec("bad", emb = Vector(1f)))
    val r = f.store.put(Index, input, None)
    val all =
      r.written ++ r.skipped ++ r.replaced.map(_.key) ++ r.rejected.map(_.key) ++ r.failed.map(
        _.key
      )
    assertEquals(all.sorted, input.map(_.key).sorted)
  }

  test("transient backend errors are retried, then the batch is rejected with the attempts") {
    class Flaky extends VectorIndexBackend {
      var puts = 0
      def getVectors(index: String, keys: Seq[String]): Map[String, VectorMetadata] = Map.empty
      def putVectors(index: String, batch: Seq[VectorRecord]): Unit = {
        puts += 1
        throw new IllegalStateException("throttled")
      }
      def query(i: String, v: IndexedSeq[Float], k: Int, f: Option[MetaFilter]): List[VectorHit] =
        Nil
    }
    val flaky = new Flaky
    val store = new BackedVectorStore(
      flaky,
      Set(Index),
      new VectorValidator(Dim),
      500,
      100,
      TestRetry.policy(new RecordingSleeper, 3),
      _.isInstanceOf[IllegalStateException]
    )
    val r = store.put(Index, Seq(vec("a"), vec("b")), None)
    assertEquals(flaky.puts, 3)
    assertEquals(r.written, Nil)
    assertEquals(r.rejected, Nil, "a storage failure is not a reject (V-H13)")
    assertEquals(
      r.failed.map(_.reason).distinct,
      List("transient failure in put after 3 attempts")
    )
    assertEquals(r.failed.map(_.key).toSet, Set(vec("a").key, vec("b").key))
  }

  test("a lookup that fails after the retries is a failure of every key, and nothing is put") {
    class DeadGet extends InMemoryVectorBackend {
      var puts = 0
      override def getVectors(index: String, keys: Seq[String]): Map[String, VectorMetadata] =
        throw new IllegalStateException("throttled")
      override def putVectors(index: String, batch: Seq[VectorRecord]): Unit = puts += 1
    }
    val dead = new DeadGet
    val store = new BackedVectorStore(
      dead,
      Set(Index),
      new VectorValidator(Dim),
      500,
      100,
      TestRetry.policy(new RecordingSleeper, 2),
      _.isInstanceOf[IllegalStateException]
    )
    val r = store.put(Index, Seq(vec("a"), vec("b"), vec("bad", emb = Vector(1f))), None)
    assertEquals(dead.puts, 0)
    assertEquals(r.written, Nil)
    assertEquals(r.failed.map(_.key).toSet, Set(vec("a").key, vec("b").key))
    assert(r.failed.forall(_.reason == "transient failure in lookup after 2 attempts"))
    assertEquals(r.rejected.map(_.key), List(vec("bad").key), "the invalid vector stays a reject")
  }

  test("a non-transient backend error is recorded once and not retried") {
    class Denied extends InMemoryVectorBackend {
      var puts = 0
      override def putVectors(index: String, batch: Seq[VectorRecord]): Unit = {
        puts += 1
        throw new SecurityException("denied")
      }
    }
    val denied = new Denied
    val store = new BackedVectorStore(
      denied,
      Set(Index),
      new VectorValidator(Dim),
      500,
      100,
      TestRetry.policy(new RecordingSleeper, 3),
      _ => false
    )
    val r = store.put(Index, Seq(vec("a")), None)
    assertEquals(denied.puts, 1)
    assertEquals(r.rejected, Nil)
    assertEquals(r.failed.map(_.reason), List("non-transient failure in put: SecurityException"))
  }

  test("an unknown index is refused") {
    intercept[MalformedItem](new Fixture().store.put("nope-v1", Seq(vec("a")), None))
  }

  // ---------------------------------------------------------------- query

  test("query returns the nearest vectors, with filters on filterable keys") {
    val f = new Fixture
    f.store.put(
      Index,
      Seq(
        vec(
          "near",
          emb = Vector(1f, 0f, 0f, 0f),
          m = md(extra = Map("year" -> Whole(2023), "researcherId" -> Text("A")))
        ),
        vec(
          "mid",
          emb = Vector(1f, 1f, 0f, 0f),
          m = md(extra = Map("year" -> Whole(2024), "researcherId" -> Text("B")))
        ),
        vec(
          "far",
          emb = Vector(0f, 0f, 1f, 0f),
          m = md(extra = Map("year" -> Whole(2025), "researcherId" -> Text("A")))
        )
      ),
      None
    )
    val q = Vector(1f, 0f, 0f, 0f)
    assertEquals(f.store.query(Index, q, 2, None).map(_.key.split(":")(1)), List("near", "mid"))
    assertEquals(
      f.store
        .query(Index, q, 5, Some(MetaFilter.Eq("researcherId", Text("A"))))
        .map(_.key.split(":")(1)),
      List("near", "far")
    )
    assertEquals(
      f.store
        .query(Index, q, 5, Some(MetaFilter.Range("year", Some(2024L), Some(2025L))))
        .map(_.key.split(":")(1)),
      List("mid", "far")
    )
    assertEquals(
      f.store
        .query(
          Index,
          q,
          5,
          Some(
            MetaFilter.And(
              List(
                MetaFilter.Eq("researcherId", Text("A")),
                MetaFilter.Range("year", Some(2024L), None)
              )
            )
          )
        )
        .map(_.key.split(":")(1)),
      List("far")
    )
  }

  test(
    "query refuses non-filterable filter keys, a wrong dimension and a bad topK before sending"
  ) {
    val f = new Fixture
    val q = Vector(1f, 0f, 0f, 0f)
    intercept[MalformedItem](f.store.query(Index, q, 1, Some(MetaFilter.Eq("textHash", Text("x")))))
    intercept[MalformedItem](f.store.query(Index, q, 1, Some(MetaFilter.Eq("nope", Text("x")))))
    intercept[MalformedItem](f.store.query(Index, Vector(1f), 1, None))
    intercept[MalformedItem](f.store.query(Index, q, 0, None))
    intercept[MalformedItem](f.store.query(Index, q, VectorLimits.MaxTopK + 1, None))
  }
}
