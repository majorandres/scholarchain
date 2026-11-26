package org.scholarchain.rag

import org.scholarchain.core.{
  ConfigLoader,
  EvidenceType,
  RagAuditRecord,
  RetrievalMode,
  ScholarChainConfig,
  StableIds
}
import org.scholarchain.storage.{
  BackedVectorStore,
  EmbeddingFailure,
  GraphReader,
  RetryPolicy,
  VectorIndexNames,
  VectorValidator
}
import org.scholarchain.storage.fake.{FakeEmbeddingPort, FileObjectStore, FileVectorBackend}

import java.lang.reflect.{InvocationTargetException, Method, Proxy}
import java.nio.file.{Files, Path}
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue
import scala.collection.mutable.ListBuffer
import scala.jdk.CollectionConverters._

/** Phase 13, wave 1 (rag-engineer): V-H17 items 2, 3 and 5 of the embedding job, the retrieval
  * mode, and the request and trace IDs of the audit record (M5). No test reaches a network: the
  * Voyage HTTP layer, the embedding port and the model are fakes, and no recording is read or
  * written.
  */
class Phase13RagSpec extends munit.FunSuite {

  private val Sentinel = "sentinel-VOYAGE-key-4f9a1c7e"
  private val cfg = RagTestConfig.cfg
  private val model = cfg.embedding.modelVersion
  private val Env: Map[String, String] = RagTestConfig.env + (EmbedMain.KeyVariable -> Sentinel)
  private val FixtureUnits =
    new java.io.File(
      new java.io.File(RagFiles.repoRoot, EmbedMain.DefaultFixtureDir),
      "units.jsonl"
    ).getAbsolutePath

  private def withTemp[A](f: Path => A): A = {
    val dir = Files.createTempDirectory("phase13rag-")
    try f(dir)
    finally TestFiles.deleteTree(dir)
  }

  private def runFixture(
      store: Path,
      port: FakeEmbeddingPort,
      env: Map[String, String] = Env
  ): (Int, List[String]) = {
    val lines = ListBuffer.empty[String]
    val code = EmbedMain.run(
      List("run", "--units", FixtureUnits, "--max-units", "100000", "--fake-store", store.toString),
      env,
      s => lines += s,
      (_, _) => port
    )
    (code, lines.toList)
  }

  // ------------------------------------------------------------ item 1: rateMeans

  test("V-H17 item 2: a partial run does not claim that every unit was embedded") {
    withTemp { dir =>
      val port = new FakeEmbeddingPort(4, model)
      // one of the five calls fails: embedded > 0 and skipped = 0, but not every unit is embedded
      port.failWhen(_ == 3, EmbeddingFailure.Permanent(Some(400), 1, "bad request"))
      val (code, lines) = runFixture(dir.resolve("s"), port)
      assertEquals(code, 1, lines.mkString("\n"))
      val total = lines.find(_.startsWith("total: ")).get
      assert(!total.contains("embedded=40"), total)
      assert(total.contains("failedUnits="), total)
      val means = lines.find(_.startsWith("rateMeans: ")).get
      assert(!means.contains("every unit was embedded, so"), means)
      assert(!means.contains("is embedding throughput"), means)
      assert(means.contains("not every unit was embedded"), means)
    }
  }

  // ------------------------------------------------------------ item 2: billed tokens, token cap

  private final class Transport(answer: Int => HttpReply) extends HttpTransport {
    private val n = new java.util.concurrent.atomic.AtomicInteger(0)
    def post(
        url: String,
        headers: Map[String, String],
        body: String,
        timeoutSeconds: Int
    ): Either[TransportError, HttpReply] = Right(answer(n.incrementAndGet()))
    def count: Int = n.get
  }

  private val BadLength =
    HttpReply(200, """{"data":[{"embedding":[1.0],"index":0}],"usage":{"total_tokens":17}}""")

  private def voyage(c: ScholarChainConfig, t: HttpTransport): VoyageEmbeddingPort =
    new VoyageEmbeddingPort(
      c,
      "pa-test-KEY-0123456789",
      t,
      new RetryPolicy(
        1,
        1L,
        1L,
        new org.scholarchain.storage.Sleeper { def sleep(m: Long) = () },
        _ => 0L
      )
    )

  test("V-H17 item 3: an unusable 2xx answer returns its billed tokens on the failure") {
    val p = voyage(cfg, new Transport(_ => BadLength))
    p.embed(List("a"), org.scholarchain.storage.InputType.Document) match {
      case Left(f: EmbeddingFailure.Permanent) =>
        assertEquals(f.billedTokens, 17L)
        assertEquals(f.reason, "dimension mismatch")
      case other => fail("expected Permanent, got " + other)
    }
    // a failure that was not billed carries none
    val bad = voyage(cfg, new Transport(_ => HttpReply(400, "{}")))
    bad.embed(List("a"), org.scholarchain.storage.InputType.Document) match {
      case Left(f) => assertEquals(f.billedTokens, 0L)
      case other   => fail("expected a failure, got " + other)
    }
  }

  private def capped(cap: Long): ScholarChainConfig =
    ConfigLoader.load(
      RagTestConfig.env + ("SCHOLARCHAIN_EMBEDDING_MAX_TOKENS_PER_RUN" -> cap.toString)
    ) match {
      case Right(c) => c
      case Left(es) => throw new IllegalStateException(es.mkString("; "))
    }

  test("V-H17 item 3: the refusal after the token cap is a TokenCapReached, not a Permanent") {
    val c = capped(30)
    val t = new Transport(_ => BadLength)
    val p = voyage(c, t)
    val in = org.scholarchain.storage.InputType.Document
    p.embed(List("a"), in)
    p.embed(List("a"), in)
    assertEquals(p.billedTokens, 34L)
    p.embed(List("a"), in) match {
      case Left(EmbeddingFailure.TokenCapReached(billed, cap)) =>
        assertEquals((billed, cap), (34L, 30L))
      case other => fail("expected TokenCapReached, got " + other)
    }
    assertEquals(t.count, 2) // the refused call was never sent
  }

  test("V-H17 item 3: the summary counts unusable tokens and failed units, and the cap is a stop") {
    withTemp { dir =>
      val c = capped(30)
      val t = new Transport(_ => BadLength)
      val lines = ListBuffer.empty[String]
      val env = Env +
        ("SCHOLARCHAIN_EMBEDDING_MAX_TOKENS_PER_RUN" -> "30") +
        ("SCHOLARCHAIN_EMBEDDING_MAX_CONCURRENCY" -> "1")
      val code = EmbedMain.run(
        List(
          "run",
          "--units",
          FixtureUnits,
          "--max-units",
          "100000",
          "--fake-store",
          dir.resolve("s").toString
        ),
        env,
        s => lines += s,
        (_, _) => voyage(c, t)
      )
      assertEquals(code, 1, lines.mkString("\n"))
      assertEquals(t.count, 2, "the third call is refused, not sent")
      assert(lines.contains("unusableTokens=34 billedTokens=34"), lines.toString)
      val calls = lines.find(_.startsWith("voyageCalls=")).get
      // the refusal is not a call and not a failure
      assert(calls.startsWith("voyageCalls=2 retries=0 failures=2 "), calls)
      val stop = lines.find(_.startsWith("stopReason: ")).get
      assert(stop.contains("token cap reached"), stop)
      val total = lines.find(_.startsWith("total: ")).get
      assert(!total.contains("failedUnits=0"), total)
      assert(!total.contains("notReached=0"), total)
      assert(lines.last.contains("FAILED (exit 1)"), lines.last)
    }
  }

  // ------------------------------------------------------------ item 5: current vectors

  test("V-H17 item 5: a vector written by the real EmbedMain counts as current") {
    withTemp { dir =>
      val store = dir.resolve("s")
      val port = new FakeEmbeddingPort(4, model)
      val (code, lines) = runFixture(store, port)
      assertEquals(code, 0, lines.mkString("\n"))
      val vectors = new BackedVectorStore(
        new FileVectorBackend(store),
        VectorIndexNames.all(cfg.storage.vectorIndexes),
        new VectorValidator(cfg.embedding.dimension),
        cfg.storage.batch.s3VectorsPut,
        cfg.storage.batch.getVectors,
        RetryPolicy(cfg.storage.retry),
        _ => false
      )
      val objects = new FileObjectStore(store.resolve("objects"))
      List(true, false).foreach { restrict =>
        val r = new SemanticRetrieval(
          Some(new FakeEmbeddingPort(4, model)),
          Some(vectors),
          Some(objects),
          cfg,
          restrictToRun = restrict
        ).retrieve("collaboration between researchers", "sc-run:v1:fixture")
        r match {
          case rt: SemanticOutcome.Retrieved =>
            assertEquals(rt.staleExcluded, 0, "a freshly embedded vector was left out as stale")
            assert(
              rt.context.entries.nonEmpty,
              "the semantic context is empty (restrict=" + restrict + ")"
            )
            rt.context.entries.foreach { e =>
              assertEquals(e.hit.embeddingModel, model)
              assertEquals(Some(e.hit.templateVersion), Templates.versions.get(e.hit.documentType))
            }
          case other => fail("semantic search did not run: " + other)
        }
      }
    }
  }

  // ------------------------------------------------------------ item 4: retrieval mode

  private val faithful = new FaithfulModel(RT.questions)
  private val QueryId = StableIds.newQueryId("nonce-p13", 1763726400000L)

  private final class Embedder extends org.scholarchain.storage.EmbeddingPort {
    val calls = new java.util.concurrent.atomic.AtomicInteger(0)
    def embed(texts: Seq[String], t: org.scholarchain.storage.InputType) = {
      calls.incrementAndGet()
      // the recorded fixture knows only its own queries: every question is embedded as the
      // recorded query of b37, so a question with graph evidence also gets semantic hits
      RT.world.embedder.embed(List(RT.question("b37").question), t)
    }
  }

  /** A graph reader that records the names of the methods called on it. */
  private def recording(target: GraphReader, seen: ConcurrentLinkedQueue[String]): GraphReader =
    Proxy
      .newProxyInstance(
        getClass.getClassLoader,
        Array[Class[?]](classOf[GraphReader]),
        (_: Object, m: Method, args: Array[Object]) => {
          seen.add(m.getName)
          try m.invoke(target, args*)
          catch { case e: InvocationTargetException => throw e.getCause }
        }
      )
      .asInstanceOf[GraphReader]

  private final class Run(val result: RuntimeResult, val graphCalls: Set[String], val embeds: Int)

  private def ask(
      id: String,
      mode: Option[RetrievalMode],
      requestId: Option[String] = None,
      traceId: Option[String] = None
  ): Run = {
    val seen = new ConcurrentLinkedQueue[String]
    val emb = new Embedder
    val sem = new SemanticRetrieval(
      Some(emb),
      Some(RT.world.vectors),
      Some(RT.world.objects),
      RT.cfg,
      restrictToRun = false
    )
    var n = 0L
    val clock =
      RuntimeClock(() => { n += 3000000L; n }, () => Instant.parse("2026-11-21T12:00:00Z"))
    val rt = new Runtime(
      RuntimeDeps(
        RT.cfg,
        RT.assets,
        new ScriptedLlm(faithful.complete),
        recording(RT.world.graph, seen),
        sem,
        None,
        clock
      )
    )
    val base = RuntimeRequest(RT.question(id).question, QueryId, plans = Some(RT.question(id).plan))
    val req = mode match {
      case Some(m) => base.copy(retrievalMode = m, requestId = requestId, traceId = traceId)
      case None    => base.copy(requestId = requestId, traceId = traceId)
    }
    val r = rt.answer(req)
    new Run(r, seen.asScala.toSet, emb.calls.get)
  }

  private def types(r: RuntimeResult): Set[EvidenceType] = r.bundle.items.map(_.evidenceType).toSet

  private val Q = "b06" // graph evidence; the embedder above gives it semantic hits too
  private lazy val fused = ask(Q, None)
  private lazy val graph = ask(Q, Some(RetrievalMode.Graph))
  private lazy val vector = ask(Q, Some(RetrievalMode.Vector))

  test("fused (the default): both retrievals run, and the audit record has no retrievalMode") {
    assert(fused.embeds > 0, "the semantic retrieval did not run")
    assert(types(fused.result).contains(EvidenceType.Semantic), types(fused.result).toString)
    assert(types(fused.result).exists(_ != EvidenceType.Semantic), types(fused.result).toString)
    assertEquals(fused.result.audit.record.retrievalMode, None)
    assert(!fused.result.audit.json.value.contains("retrievalMode"))
    val explicit = ask(Q, Some(RetrievalMode.Fused))
    assertEquals(explicit.result.audit.text, fused.result.audit.text)
    assertEquals(explicit.result.response, fused.result.response)
  }

  test("graph: no semantic retrieval, the graph evidence is the fused graph evidence") {
    assertEquals(graph.embeds, 0)
    assert(!types(graph.result).contains(EvidenceType.Semantic), types(graph.result).toString)
    assertEquals(graph.graphCalls, fused.graphCalls)
    assertEquals(graph.result.audit.record.retrievalMode, Some(RetrievalMode.Graph))
    assertEquals(graph.result.audit.json("retrievalMode").str, "graph")
    assertEquals(graph.result.audit.record.semantic.entries, Nil)
    assert(graph.result.audit.record.semantic.skipped.exists(_.contains("graph")))
    // the bundle holds exactly the graph items of the fused bundle
    val fusedGraph = fused.result.bundle.items.filter(_.evidenceType != EvidenceType.Semantic)
    assertEquals(graph.result.bundle.items.map(_.evidenceId), fusedGraph.map(_.evidenceId))
  }

  test("vector: no graph retrieval, only semantic evidence") {
    assert(vector.embeds > 0)
    assert(
      vector.result.bundle.items.forall(_.evidenceType == EvidenceType.Semantic),
      types(vector.result).toString
    )
    assert(vector.result.bundle.items.nonEmpty)
    // researcher resolution still reads the graph, but the retrieval reads do not
    assert(vector.graphCalls.subsetOf(fused.graphCalls))
    assert(vector.graphCalls.size < fused.graphCalls.size, vector.graphCalls.toString)
    assertEquals(vector.result.audit.record.retrievalMode, Some(RetrievalMode.Vector))
    assertEquals(vector.result.audit.json("retrievalMode").str, "vector")
  }

  test(
    "vector: semantic text alone cannot support a number, so the answer abstains or is weakened"
  ) {
    val r = vector.result.response
    val claimsOk = r.claims.filter(c =>
      org.scholarchain.core.VerificationStatus.requiresEvidence(c.status) &&
        c.evidenceIds.nonEmpty &&
        c.evidenceIds.forall(id =>
          vector.result.bundle.items.exists(i =>
            i.evidenceId == id && i.evidenceType == EvidenceType.Semantic
          )
        )
    )
    // every kept claim that rests on evidence cites only evidence of the bundle
    assert(
      r.abstention.isDefined || claimsOk.forall(
        _.evidenceIds.forall(id => vector.result.bundle.items.exists(_.evidenceId == id))
      )
    )
  }

  test("an unknown name still abstains in every mode, and the mode is in the audit record") {
    val ambiguous =
      RT.questions.find(_.expectedAbstention.contains("AMBIGUOUS_RESEARCHER")).get
    List(RetrievalMode.Fused, RetrievalMode.Graph, RetrievalMode.Vector).foreach { m =>
      val rt = RT.runtime(new ScriptedLlm(faithful.complete))
      val r = rt.answer(
        RuntimeRequest(
          ambiguous.question,
          QueryId,
          plans = Some(ambiguous.plan),
          retrievalMode = m
        )
      )
      assert(r.response.abstention.isDefined, m.wire)
      assertEquals(
        r.audit.record.retrievalMode,
        if (m == RetrievalMode.Fused) None else Some(m)
      )
    }
  }

  test("the audit record with a non-default mode reads back, and an old record reads unchanged") {
    val rec = graph.result.audit.record
    assertEquals(RagAuditRecord.parse(graph.result.audit.text), Right(rec))
    assertEquals(
      RagAuditRecord.parse(fused.result.audit.text).map(_.retrievalMode),
      Right(None)
    )
  }

  // ------------------------------------------------------------ M5: request and trace IDs

  test("M5: the request and trace IDs go to the audit record, and are absent when not given") {
    val r = ask(Q, None, Some("req-123"), Some("0af7651916cd43dd8448eb211c80319c"))
    assertEquals(r.result.audit.record.requestId, Some("req-123"))
    assertEquals(r.result.audit.record.traceId, Some("0af7651916cd43dd8448eb211c80319c"))
    assertEquals(r.result.audit.json("requestId").str, "req-123")
    assertEquals(r.result.audit.json("traceId").str, "0af7651916cd43dd8448eb211c80319c")
    // they change nothing else: the answer is the fused answer
    assertEquals(r.result.response, fused.result.response)
    assertEquals(fused.result.audit.record.requestId, None)
    assertEquals(fused.result.audit.record.traceId, None)
    assert(!fused.result.audit.json.value.contains("requestId"))
    assert(!fused.result.audit.json.value.contains("traceId"))
    assertEquals(RagAuditRecord.parse(r.result.audit.text), Right(r.result.audit.record))
  }
}
