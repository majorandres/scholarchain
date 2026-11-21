package org.scholarchain.storage

import org.scholarchain.core.ConfigLoader
import org.scholarchain.storage.aws.{S3VectorsBackend, S3VectorsStore}
import software.amazon.awssdk.core.document.Document
import software.amazon.awssdk.services.s3vectors.S3VectorsClient
import software.amazon.awssdk.services.s3vectors.model.{
  GetIndexRequest,
  GetIndexResponse,
  GetOutputVector,
  GetVectorsRequest,
  GetVectorsResponse,
  Index => IndexModel,
  MetadataConfiguration,
  PutVectorsRequest,
  PutVectorsResponse,
  QueryOutputVector,
  QueryVectorsRequest,
  QueryVectorsResponse
}

import scala.collection.mutable
import scala.collection.mutable.ListBuffer
import scala.jdk.CollectionConverters._

class S3VectorsAdapterSpec extends munit.FunSuite {
  import MetaValue._

  private val cfg = TestConfig.cfg
  private val Bucket = cfg.storage.vectorBucket
  private val Index = cfg.storage.vectorIndexes.researcherProfile
  private val Dim = cfg.embedding.dimension

  private def md(
      hash: String = "sha256:t1",
      model: String = "voyage-x",
      extra: Map[String, MetaValue] = Map.empty
  ) =
    VectorMetadata(
      Map[String, MetaValue](
        "documentType" -> Text("researcher-profile"),
        "runId" -> Text("run-1"),
        "embeddingModel" -> Text(model)
      ) ++ extra,
      "s3://test-rag-bucket/semantic-context/run=run-1/r1.txt",
      hash
    )

  private def vec(id: String, m: VectorMetadata = md()): VectorRecord =
    VectorRecord(
      VectorMetadata.vectorKey("researcher-profile", id, "all"),
      Vector.fill(Dim)(0.5f),
      m
    )

  /** A scripted S3 Vectors service: it keeps what is put, so a second call sees it. */
  private final class StubService extends S3VectorsClient {
    val stored: mutable.Map[String, Document] = mutable.LinkedHashMap.empty
    val puts: ListBuffer[PutVectorsRequest] = ListBuffer.empty
    val gets: ListBuffer[GetVectorsRequest] = ListBuffer.empty
    val queries: ListBuffer[QueryVectorsRequest] = ListBuffer.empty
    var onPut: Int => Unit = _ => ()
    var queryPages: List[QueryVectorsResponse] = Nil
    var index: Either[Throwable, IndexModel] = Right(goodIndex(Dim))
    override def serviceName(): String = "s3vectors"
    override def close(): Unit = ()
    override def putVectors(r: PutVectorsRequest): PutVectorsResponse = {
      puts += r
      onPut(puts.size)
      r.vectors().asScala.foreach(v => stored(v.key()) = v.metadata())
      PutVectorsResponse.builder().build()
    }
    override def getVectors(r: GetVectorsRequest): GetVectorsResponse = {
      gets += r
      GetVectorsResponse
        .builder()
        .vectors(
          r.keys()
            .asScala
            .flatMap(k =>
              stored.get(k).map(m => GetOutputVector.builder().key(k).metadata(m).build())
            )
            .asJava
        )
        .build()
    }
    override def queryVectors(r: QueryVectorsRequest): QueryVectorsResponse = {
      queries += r
      queryPages(queries.size - 1)
    }
    override def getIndex(r: GetIndexRequest): GetIndexResponse =
      index.fold(e => throw e, i => GetIndexResponse.builder().index(i).build())
  }

  private def goodIndex(
      dim: Int,
      nonFilterable: List[String] = List("textS3Uri", "textHash"),
      dataType: String = "float32"
  ): IndexModel =
    IndexModel
      .builder()
      .indexName("i")
      .dimension(dim)
      .dataType(dataType)
      .metadataConfiguration(
        MetadataConfiguration.builder().nonFilterableMetadataKeys(nonFilterable.asJava).build()
      )
      .build()

  private def storeOver(svc: S3VectorsClient, sleeper: Sleeper = new RecordingSleeper) =
    S3VectorsStore.create(cfg, svc, TestRetry.policy(sleeper, 3))._1

  // ------------------------------------------------------------------ requests

  test("finding 11: GetVectors requests carry at most storage.batch.getVectors keys") {
    val small = cfg.copy(storage = cfg.storage.copy(batch = cfg.storage.batch.copy(getVectors = 2)))
    val svc = new StubService
    val store = S3VectorsStore.create(small, svc, TestRetry.policy(new RecordingSleeper, 3))._1
    val vs = (1 to 5).map(i => vec("g" + i, md(hash = "sha256:h" + i)))
    assertEquals(store.put(Index, vs, None).written.size, 5)
    assertEquals(svc.gets.toList.map(_.keys().size()), List(2, 2, 1))
    // the default configuration keeps one call for five keys
    val svc2 = new StubService
    storeOver(svc2).put(Index, vs, None)
    assertEquals(svc2.gets.toList.map(_.keys().size()), List(5))
  }

  test(
    "PutVectors: bucket and index from configuration, float32 data, compact metadata with pointers"
  ) {
    val svc = new StubService
    val result = storeOver(svc).put(
      Index,
      Seq(vec("a", md(extra = Map("researcherId" -> Text("R1"), "windowStartYear" -> Whole(1))))),
      None
    )
    assertEquals(result.written, List("researcher-profile:a:all"))
    val req = svc.puts.head
    assertEquals((req.vectorBucketName(), req.indexName()), (Bucket, Index))
    val v = req.vectors().get(0)
    assertEquals(v.key(), "researcher-profile:a:all")
    assertEquals(v.data().float32().size, Dim)
    val m = v.metadata().asMap().asScala
    assertEquals(
      m("textS3Uri").asString(),
      "s3://test-rag-bucket/semantic-context/run=run-1/r1.txt"
    )
    assertEquals(m("textHash").asString(), "sha256:t1")
    assertEquals(m("researcherId").asString(), "R1")
    assertEquals(m("windowStartYear").asNumber().longValue(), 1L)
    assertEquals(
      m.keySet,
      Set(
        "documentType",
        "runId",
        "embeddingModel",
        "researcherId",
        "windowStartYear",
        "textS3Uri",
        "textHash"
      )
    )
  }

  test(
    "batches: at most 500 vectors per PutVectors, and GetVectors reads the keys before each batch"
  ) {
    val svc = new StubService
    val vs = (1 to 1201).map(i => vec("v" + i))
    val r = storeOver(svc).put(Index, vs, None)
    assertEquals(r.written.size, 1201)
    assertEquals(svc.puts.map(_.vectors().size()).toList, List(500, 500, 201))
    assert(svc.puts.forall(_.vectors().size() <= VectorLimits.MaxBatchVectors))
    assertEquals(svc.gets.map(_.keys().size()).toList, List.fill(12)(100) :+ 1)
    assert(svc.gets.forall(g => g.returnMetadata() && !g.returnData()))
    assert(svc.gets.forall(g => g.vectorBucketName() == Bucket && g.indexName() == Index))
  }

  test(
    "same text and model is skipped (nothing sent), different text is rejected, --replace overwrites"
  ) {
    val svc = new StubService
    val store = storeOver(svc)
    store.put(Index, Seq(vec("a")), None)
    assertEquals(svc.puts.size, 1)
    val again = store.put(Index, Seq(vec("a")), None)
    assertEquals((again.written, again.skipped), (Nil, List("researcher-profile:a:all")))
    assertEquals(svc.puts.size, 1)
    val reused = store.put(Index, Seq(vec("a", md(hash = "sha256:other"))), None)
    assertEquals(reused.rejected.map(_.reason), List("key reused with different text"))
    assertEquals(svc.puts.size, 1)
    assertEquals(
      svc.stored("researcher-profile:a:all").asMap().get("textHash").asString(),
      "sha256:t1"
    )
    val replaced =
      store.put(Index, Seq(vec("a", md(hash = "sha256:other"))), Some("profile template v2"))
    assertEquals(
      replaced.replaced,
      List(ReplacedVector("researcher-profile:a:all", "profile template v2"))
    )
    assertEquals(
      svc.stored("researcher-profile:a:all").asMap().get("textHash").asString(),
      "sha256:other"
    )
  }

  test(
    "throttling and 5xx are retried with backoff; other errors are rejected with a reason and counted"
  ) {
    val svc = new StubService
    val sleeper = new RecordingSleeper
    svc.onPut = n => if (n < 3) throw AwsTestErrors.service(429, "TooManyRequestsException")
    val r = storeOver(svc, sleeper).put(Index, Seq(vec("a")), None)
    assertEquals(r.written.size, 1)
    assertEquals(svc.puts.size, 3)
    assertEquals(sleeper.waits.toList, List(100L, 200L))
    val svc2 = new StubService
    svc2.onPut = _ => throw AwsTestErrors.service(400, "ValidationException")
    val r2 = storeOver(svc2).put(Index, Seq(vec("b"), vec("c")), None)
    assertEquals(r2.written, Nil)
    assertEquals(r2.rejected, Nil)
    assertEquals(
      r2.failed.map(_.key).toSet,
      Set("researcher-profile:b:all", "researcher-profile:c:all")
    )
    assert(
      r2.failed.head.reason.startsWith("non-transient failure in put"),
      r2.failed.head.reason
    )
    assertEquals(svc2.puts.size, 1)
    assert(r2.failed.head.toJsonLine.contains("\"reason\""))
    val svc3 = new StubService
    svc3.onPut = _ => throw AwsTestErrors.service(503, "ServiceUnavailableException")
    val r3 = storeOver(svc3).put(Index, Seq(vec("d")), None)
    assertEquals(svc3.puts.size, 3) // maxAttempts of the test policy
    assert(r3.failed.head.reason.contains("after 3 attempts"))
  }

  test("the validator runs before anything is sent: 4 vs 1024 dimensions, size and key limits") {
    val svc = new StubService
    val bad = vec("a").copy(embedding = Vector(1f, 2f))
    val r = storeOver(svc).put(Index, Seq(bad), None)
    assertEquals(svc.puts.size + svc.gets.size, 0)
    assert(r.rejected.head.reason.contains("dimension 2 is not " + Dim))
    // the deployed dimension is 1024 (Terraform, decision T9). The store takes it from configuration
    val cfg1024 = ConfigLoader
      .load(TestConfig.env + ("SCHOLARCHAIN_EMBEDDING_DIMENSION" -> "1024"))
      .toOption
      .get
    val s1024 = S3VectorsStore.create(cfg1024, svc, TestRetry.policy(new RecordingSleeper, 3))._1
    val four = s1024.put(Index, Seq(vec("a")), None)
    assert(
      four.rejected.head.reason.contains("dimension " + Dim + " is not 1024"),
      four.rejected.toString
    )
    val ok = s1024.put(Index, Seq(vec("a").copy(embedding = Vector.fill(1024)(0.1f))), None)
    assertEquals(ok.written.size, 1)
    assertEquals(svc.puts.head.vectors().get(0).data().float32().size, 1024)
  }

  // ------------------------------------------------------------------ query

  private def hit(key: String, d: Float, m: VectorMetadata = md()): QueryOutputVector =
    QueryOutputVector
      .builder()
      .key(key)
      .distance(d)
      .metadata(S3VectorsBackend.metadataDocument(m))
      .build()

  test(
    "QueryVectors: topK, filter on filterable keys only, metadata and distance returned, pages followed"
  ) {
    val svc = new StubService
    svc.queryPages = List(
      QueryVectorsResponse.builder().vectors(hit("k1", 0.1f)).nextToken("tok").build(),
      QueryVectorsResponse.builder().vectors(hit("k2", 0.2f)).build()
    )
    val filter = MetaFilter.And(
      List(
        MetaFilter.Eq("researcherId", Text("R1")),
        MetaFilter.Range("year", Some(2020), Some(2024))
      )
    )
    val hits = storeOver(svc).query(Index, Vector.fill(Dim)(1f), 5, Some(filter))
    assertEquals(hits.map(h => (h.key, h.distance)), List(("k1", 0.1f), ("k2", 0.2f)))
    assertEquals(hits.head.metadata, md())
    val q = svc.queries.head
    assertEquals((q.vectorBucketName(), q.indexName(), q.topK().intValue), (Bucket, Index, 5))
    assert(q.returnMetadata() && q.returnDistance())
    assertEquals(q.queryVector().float32().size, Dim)
    assertEquals(svc.queries(1).nextToken(), "tok")
    val f = DocumentJsonView.toJson(q.filter())
    assertEquals(
      f,
      ujson.read(
        """{"$and":[{"researcherId":{"$eq":"R1"}},{"$and":[{"year":{"$gte":2020}},{"year":{"$lte":2024}}]}]}"""
      )
    )
  }

  test(
    "a filter on a non-filterable key, a long-text key or a bad topK is refused before any call"
  ) {
    val svc = new StubService
    val store = storeOver(svc)
    List("textS3Uri", "textHash", "title", "abstract").foreach { k =>
      val e = intercept[MalformedItem](
        store.query(Index, Vector.fill(Dim)(1f), 3, Some(MetaFilter.Eq(k, Text("x"))))
      )
      assert(e.getMessage.contains("not filterable"), e.getMessage)
    }
    intercept[MalformedItem](store.query(Index, Vector.fill(Dim)(1f), 0, None))
    intercept[MalformedItem](
      store.query(Index, Vector.fill(Dim)(1f), VectorLimits.MaxTopK + 1, None)
    )
    intercept[MalformedItem](store.query(Index, Vector(1f), 3, None))
    intercept[MalformedItem](store.query("not-an-index", Vector.fill(Dim)(1f), 3, None))
    assertEquals(svc.queries.size, 0)
  }

  test("filter documents: eq, in, range with one or two bounds, and") {
    def j(f: MetaFilter) = DocumentJsonView.toJson(S3VectorsBackend.filterDocument(f))
    assertEquals(j(MetaFilter.Eq("year", Whole(2023))), ujson.read("""{"year":{"$eq":2023}}"""))
    assertEquals(
      j(MetaFilter.In("source", List(Text("dblp"), Text("crossref,dblp")))),
      ujson.read("""{"source":{"$in":["dblp","crossref,dblp"]}}""")
    )
    assertEquals(
      j(MetaFilter.Range("year", Some(2020), None)),
      ujson.read("""{"year":{"$gte":2020}}""")
    )
    assertEquals(
      j(MetaFilter.Range("year", None, Some(2024))),
      ujson.read("""{"year":{"$lte":2024}}""")
    )
    assertEquals(
      j(MetaFilter.And(List(MetaFilter.Eq("year", Whole(1))))),
      ujson.read("""{"year":{"$eq":1}}""")
    )
    intercept[MalformedItem](j(MetaFilter.Range("year", None, None)))
    intercept[MalformedItem](j(MetaFilter.And(Nil)))
  }

  test("metadata documents round trip, and a malformed document is refused") {
    val original = md(extra = Map("year" -> Whole(2024), "source" -> Text("crossref,dblp")))
    assertEquals(
      S3VectorsBackend.readMetadata(S3VectorsBackend.metadataDocument(original)),
      original
    )
    intercept[MalformedItem](S3VectorsBackend.readMetadata(null))
    intercept[MalformedItem](S3VectorsBackend.readMetadata(Document.fromString("x")))
    intercept[MalformedItem](
      S3VectorsBackend.readMetadata(Document.mapBuilder().putString("documentType", "x").build())
    )
    val fractional = S3VectorsBackend.metadataDocument(original)
    val m = fractional.asMap().asScala.toMap + ("year" -> Document.fromNumber(2024.5))
    intercept[MalformedItem](S3VectorsBackend.readMetadata(Document.fromMap(m.asJava)))
    val withList = fractional.asMap().asScala.toMap + ("tags" -> Document.fromList(
      List(Document.fromString("a")).asJava
    ))
    intercept[MalformedItem](S3VectorsBackend.readMetadata(Document.fromMap(withList.asJava)))
  }

  // ------------------------------------------------------------------ preflight

  test(
    "preflight: the deployed indexes must match the configured dimension and the two non-filterable keys"
  ) {
    val svc = new StubService
    val backend = new S3VectorsBackend(svc, Bucket)
    val names = VectorIndexNames.all(cfg.storage.vectorIndexes)
    assertEquals(names.size, 5)
    assertEquals(backend.preflight(names, Dim), Nil)
    svc.index = Right(goodIndex(1024))
    assertEquals(backend.preflight(Set("i1"), Dim).size, 1)
    assert(backend.preflight(Set("i1"), Dim).head.contains("dimension is 1024, configured " + Dim))
    svc.index = Right(goodIndex(Dim, nonFilterable = List("textS3Uri")))
    assert(backend.preflight(Set("i1"), Dim).head.contains("non-filterable keys"))
    svc.index = Right(goodIndex(Dim, dataType = "int8"))
    assert(backend.preflight(Set("i1"), Dim).head.contains("float32"))
    svc.index = Left(AwsTestErrors.service(404, "NotFoundException"))
    assert(backend.preflight(Set("i1"), Dim).head.contains("GetIndex failed"))
  }

  // ------------------------------------------------------------------ semantic units

  private def unit(extra: (String, ujson.Value)*): String =
    ujson.write(
      ujson.Obj.from(
        List[(String, ujson.Value)](
          "documentType" -> "paper-abstract",
          "entityId" -> "dblp:conf/x/Y23",
          "window" -> "all",
          "windowStartYear" -> 1,
          "windowEndYear" -> 9999,
          "workId" -> "dblp:conf/x/Y23",
          "year" -> 2023,
          "venueId" -> "sc-venue:v1:abc",
          "source" -> ujson.Arr("dblp"),
          "runId" -> "sc-run:v1:r",
          "graphVersion" -> "spark-graph-v1",
          "fields" -> ujson.Obj("title" -> "A very long title " * 100)
        ) ++ extra
      )
    )

  test("a semantic unit becomes a key and compact filterable metadata, never text") {
    val u = SemanticUnit.parse(unit())
    assertEquals(u.vectorKey, "paper-abstract:dblp:conf/x/Y23:all")
    assertEquals(
      u.filterable,
      Map[String, MetaValue](
        "documentType" -> Text("paper-abstract"),
        "windowStartYear" -> Whole(1),
        "windowEndYear" -> Whole(9999),
        "workId" -> Text("dblp:conf/x/Y23"),
        "year" -> Whole(2023),
        "venueId" -> Text("sc-venue:v1:abc"),
        "source" -> Text("dblp"),
        "runId" -> Text("sc-run:v1:r")
      )
    )
    assert(!u.filterable.keySet.exists(k => k == "fields" || k == "title" || k == "graphVersion"))
    assert(u.filterable.values.forall { case Text(s) => s.length <= 256; case _ => true })
  }

  test("the unit's source array becomes one sorted, joined string; a scalar string is kept") {
    assertEquals(
      SemanticUnit
        .parse(unit("source" -> ujson.Arr("openalex", "dblp", "dblp", "crossref")))
        .filterable("source"),
      Text("crossref,dblp,openalex")
    )
    assertEquals(
      SemanticUnit.parse(unit("source" -> ujson.Str("dblp"))).filterable("source"),
      Text("dblp")
    )
    assert(!SemanticUnit.parse(unit("source" -> ujson.Arr())).filterable.contains("source"))
    intercept[MalformedItem](SemanticUnit.parse(unit("source" -> ujson.Arr(1))))
    intercept[MalformedItem](SemanticUnit.parse(unit("source" -> ujson.Num(1))))
  }

  test("malformed units are refused: not JSON, unknown type, missing or mistyped fields") {
    List(
      "not json",
      "[]",
      unit("documentType" -> "mystery"),
      unit("entityId" -> ""),
      unit("year" -> "2023"),
      unit("year" -> 2023.5),
      unit("workId" -> 5)
    ).foreach(l => intercept[MalformedItem](SemanticUnit.parse(l)))
    val noWindow = ujson.read(unit()).obj
    noWindow.remove("window")
    intercept[MalformedItem](SemanticUnit.parse(ujson.write(noWindow)))
  }

  test("each document type maps to its configured index; unknown types are refused") {
    val ix = cfg.storage.vectorIndexes
    val mapped = SemanticUnit.DocumentTypes.map(VectorIndexNames.forDocumentType(_, ix))
    assertEquals(
      mapped,
      List(ix.researcherProfile, ix.community, ix.paperAbstract, ix.path, ix.topicInstitution)
    )
    assertEquals(mapped.toSet, VectorIndexNames.all(ix))
    intercept[MalformedItem](VectorIndexNames.forDocumentType("mystery", ix))
  }

  test("a unit with the embedding fields passes the validator and a hostile long value does not") {
    val u = SemanticUnit.parse(unit())
    val rec = VectorRecord(
      u.vectorKey,
      Vector.fill(Dim)(0.1f),
      VectorMetadata(
        u.filterable + ("embeddingModel" -> Text("voyage-x")),
        "s3://test-rag-bucket/semantic-context/run=r/w.txt",
        "sha256:aa"
      )
    )
    assertEquals(new VectorValidator(Dim).problems(rec), Nil)
    val long = SemanticUnit.parse(unit("venueId" -> ("v" * 300)))
    val bad = rec.copy(metadata =
      rec.metadata.copy(filterable = long.filterable + ("embeddingModel" -> Text("m")))
    )
    assert(new VectorValidator(Dim).problems(bad).exists(_.contains("over 256")))
  }
}

/** The test's own Document to JSON view, so filter documents can be compared as JSON. */
private object DocumentJsonView {
  def toJson(d: Document): ujson.Value = org.scholarchain.storage.aws.DocumentJson.toJson(d)
}
