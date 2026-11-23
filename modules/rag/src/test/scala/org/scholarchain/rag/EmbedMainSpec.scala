package org.scholarchain.rag

import org.scholarchain.storage.{EmbeddingFailure, InputType, MetaValue, VectorMetadata}
import org.scholarchain.storage.fake.{FakeEmbeddingPort, FileVectorBackend}

import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import scala.collection.mutable.ListBuffer

/** `EmbedMain` with a fake embedding port. No test reaches the network, AWS, or the real
  * `VOYAGE_API_KEY`: the environment is a map, and the key in it is a made-up sentinel.
  */
class EmbedMainSpec extends munit.FunSuite {

  private val Sentinel = "sentinel-VOYAGE-key-4f9a1c7e"
  private val cfg = RagTestConfig.cfg
  private val model = cfg.embedding.modelVersion
  private val Env: Map[String, String] = RagTestConfig.env + (EmbedMain.KeyVariable -> Sentinel)

  private val FixtureDir = new File(RagFiles.repoRoot, EmbedMain.DefaultFixtureDir)
  private val FixtureUnits = new File(FixtureDir, "units.jsonl").getAbsolutePath

  private def newPort(): FakeEmbeddingPort = new FakeEmbeddingPort(4, model)

  private def runMain(
      args: List[String],
      env: Map[String, String],
      port: FakeEmbeddingPort
  ): (Int, List[String]) = {
    val lines = ListBuffer.empty[String]
    val code = EmbedMain.run(args, env, s => lines += s, (_, _) => port)
    (code, lines.toList)
  }

  private def withTemp[A](f: Path => A): A = {
    val dir = Files.createTempDirectory("embedmain-")
    try f(dir)
    finally TestFiles.deleteTree(dir)
  }

  private def storeFiles(dir: Path): Map[String, String] =
    TestFiles.snapshot(dir, List("objects", "vectors"))

  private def runFixture(store: Path, port: FakeEmbeddingPort): (Int, List[String]) =
    runMain(List("run", "--units", FixtureUnits, "--fake-store", store.toString), Env, port)

  // ---------------------------------------------------------------- run

  test("run on the fixture units into a fake store embeds, writes and summarizes") {
    withTemp { dir =>
      val store = dir.resolve("store")
      val port = newPort()
      val (code, lines) = runFixture(store, port)
      println("sample run summary (fake port):\n" + lines.mkString("\n"))
      assertEquals(code, 0, lines.mkString("\n"))
      assertEquals(port.calls, 5) // one call per index (40 units, batch size 128)
      assert(lines.contains("runId: sc-run:v1:fixture"), lines.toString)
      assert(
        lines.contains(
          "total: units=40 skipped=0 embedded=40 written=40 rejected=0 failedUnits=0 notReached=0 tokens=400"
        ),
        lines.toString
      )
      assert(lines.exists(_.startsWith("index researcher-profile-v1: units=12")), lines.toString)
      assert(
        lines.contains("voyageCalls=5 retries=0 failures=0 batches=5 tokens=400"),
        lines.toString
      )
      assert(lines.exists(_.startsWith("elapsedSeconds=")))
      assert(lines.exists(l => l.contains("unitsPerSecond=") && l.contains("tokensPerSecond=")))
      assert(lines.contains("stopReason: none"))
      assert(lines.contains("rejectedVectors: none"))
      assert(
        lines.exists(l => l.startsWith("chunkManifest: ") && l != "chunkManifest: none"),
        lines.toString
      )
      assert(lines.contains("modelVersion: " + model))
      assert(lines.last.contains("OK (exit 0)"))
      assert(port.inputTypes.forall(_ == InputType.Document))
      // the vectors are in the file-backed index, with the configured model version
      val backend = new FileVectorBackend(store)
      assertEquals(backend.count("researcher-profile-v1"), 12)
      assertEquals(backend.count("paper-abstract-v1"), 12)
    }
  }

  test("a second run on the same store makes 0 embed calls and writes no object or vector") {
    withTemp { dir =>
      val store = dir.resolve("store")
      val first = newPort()
      assertEquals(runFixture(store, first)._1, 0)
      val before = storeFiles(dir.resolve("store"))
      assert(before.nonEmpty)
      val second = newPort()
      val (code, lines) = runFixture(store, second)
      assertEquals(code, 0, lines.mkString("\n"))
      assertEquals(second.calls, 0)
      assertEquals(second.texts, 0L)
      assert(
        lines.contains(
          "total: units=40 skipped=40 embedded=0 written=0 rejected=0 failedUnits=0 notReached=0 tokens=0"
        ),
        lines.toString
      )
      assert(
        lines.contains("voyageCalls=0 retries=0 failures=0 batches=5 tokens=0"),
        lines.toString
      )
      assertEquals(storeFiles(dir.resolve("store")), before)
    }
  }

  test("the summary holds no unit text, no vector key and no API key, and no file holds the key") {
    withTemp { dir =>
      val store = dir.resolve("store")
      val (code, lines) = runFixture(store, newPort())
      assertEquals(code, 0)
      val all = lines.mkString("\n")
      assert(!all.contains(Sentinel), "the key is in the output")
      RagFiles.fixture.foreach { rec =>
        val text = Templates.renderer(rec).toOption.get.text
        text.linesIterator.foreach(l => assert(!all.contains(l), "unit text in the output: " + l))
        assert(!all.contains(rec.unit.vectorKey), "a vector key is in the output")
        assert(!all.contains(rec.unit.entityId), "an entity ID is in the output")
      }
      TestFiles.allFiles(dir).foreach { f =>
        val bytes = new String(Files.readAllBytes(f), StandardCharsets.ISO_8859_1)
        assert(!bytes.contains(Sentinel), "the key is in the file " + f.getFileName)
      }
    }
  }

  test("the key from the environment reaches the port factory and only there") {
    withTemp { dir =>
      var seen: Option[String] = None
      val lines = ListBuffer.empty[String]
      val port = newPort()
      val code = EmbedMain.run(
        List("run", "--units", FixtureUnits, "--fake-store", dir.resolve("s").toString),
        Env,
        s => lines += s,
        (_, key) => { seen = Some(key); port }
      )
      assertEquals(code, 0)
      assertEquals(seen, Some(Sentinel))
      assert(!lines.mkString("\n").contains(Sentinel))
    }
  }

  test(
    "a missing, empty or malformed VOYAGE_API_KEY exits 2 before any work, for all three commands"
  ) {
    val commands = List(
      List("run", "--units", FixtureUnits, "--fake-store", "<store>"),
      List("record-fixture", "--out", "<store>/v.jsonl"),
      List("query", "--text", "q", "--index", "researcher-profile-v1", "--fake-store", "<store>")
    )
    withTemp { dir =>
      val store = dir.resolve("store")
      val bad = List(
        RagTestConfig.env,
        RagTestConfig.env + (EmbedMain.KeyVariable -> ""),
        RagTestConfig.env + (EmbedMain.KeyVariable -> "key with space")
      )
      bad.foreach { env =>
        commands.foreach { c =>
          var factoryCalled = false
          val lines = ListBuffer.empty[String]
          val code = EmbedMain.run(
            c.map(_.replace("<store>", store.toString)),
            env,
            s => lines += s,
            (_, _) => { factoryCalled = true; newPort() }
          )
          assertEquals(code, 2, c.head + ": " + lines.mkString("\n"))
          assert(lines.exists(_.contains("VOYAGE_API_KEY")), lines.toString)
          assert(!factoryCalled, "the port was made before the key was checked")
          assert(!lines.mkString("\n").contains("key with space"))
        }
      }
      assert(!Files.exists(store), "something was created before the key was checked")
    }
  }

  test("bad arguments exit 2 and need no embedding call") {
    val port = newPort()
    List(
      Nil,
      List("frobnicate"),
      List("run"),
      List("run", "--units", FixtureUnits, "--bogus", "x"),
      List("query", "--text", "q"),
      List(
        "query",
        "--text",
        "q",
        "--index",
        "no-such-index-v9",
        "--fake-store",
        "/nonexistent-dir-x"
      )
    ).foreach { args =>
      val (code, lines) = runMain(args, Env, port)
      assertEquals(code, 2, args.toString + ": " + lines.mkString("\n"))
    }
    assertEquals(port.calls, 0)
  }

  test("a failing embedding service gives exit 1, a stop reason and counts the units not reached") {
    withTemp { dir =>
      val port = newPort()
      port.failWhen(
        _ => true,
        EmbeddingFailure.Permanent(Some(401), 1, "authentication or permission refused")
      )
      val (code, lines) = runFixture(dir.resolve("store"), port)
      assertEquals(code, 1, lines.mkString("\n"))
      assert(lines.last.contains("FAILED (exit 1)"), lines.toString)
      assert(lines.exists(l => l.startsWith("stopReason: ") && !l.endsWith("none")), lines.toString)
      assert(!lines.mkString("\n").contains(Sentinel))
    }
  }

  // ---------------------------------------------------------------- repair R2

  test("the summary defines batches and the rate, and shows the billed tokens (R2, V-H14)") {
    withTemp { dir =>
      val store = dir.resolve("store")
      val (_, first) = runFixture(store, newPort())
      assert(first.contains("unusableTokens=0 billedTokens=400"), first.toString)
      val meaning = first.find(_.startsWith("batchesMeans: ")).getOrElse(fail(first.toString))
      assert(meaning.contains("input batches of up to " + cfg.embedding.batchSize), meaning)
      assert(meaning.contains("whether skipped or not") && meaning.contains("not the call count"))
      assert(
        first.exists(l => l.startsWith("rateMeans: ") && l.contains("is embedding throughput")),
        first.toString
      )
      val (_, second) = runFixture(store, newPort())
      assert(second.contains("voyageCalls=0 retries=0 failures=0 batches=5 tokens=0"))
      assert(
        second.exists(l =>
          l.startsWith("rateMeans: ") && l.contains("speed of skipping, not embedding throughput")
        ),
        second.toString
      )
    }
  }

  test("every usage message lists the exit codes, and 1 includes a storage failure") {
    val (code, lines) = runMain(List("run"), Env, newPort())
    assertEquals(code, 2)
    val codes = lines.find(_.startsWith("exit codes: ")).getOrElse(fail(lines.toString))
    List("0 done", "1 failure", "after retries", "consecutive-failure limit", "2 usage", "3 run")
      .foreach(s => assert(codes.contains(s), "missing '" + s + "' in " + codes))
  }

  test("billed tokens of unusable Voyage answers reach the summary and the run exits 1") {
    withTemp { dir =>
      val calls = new java.util.concurrent.atomic.AtomicInteger(0)
      val transport = new HttpTransport {
        def post(
            url: String,
            headers: Map[String, String],
            body: String,
            timeoutSeconds: Int
        ): Either[TransportError, HttpReply] = {
          calls.incrementAndGet()
          // 2xx, billed 50 tokens, but one embedding of the wrong length
          Right(
            HttpReply(
              200,
              """{"data":[{"embedding":[1.0],"index":0}],"usage":{"total_tokens":50}}"""
            )
          )
        }
      }
      val lines = ListBuffer.empty[String]
      val code = EmbedMain.run(
        List("run", "--units", FixtureUnits, "--fake-store", dir.resolve("s").toString),
        Env,
        s => lines += s,
        (c, key) =>
          new VoyageEmbeddingPort(
            c,
            key,
            transport,
            new org.scholarchain.storage.RetryPolicy(
              1,
              1L,
              1L,
              new org.scholarchain.storage.Sleeper { def sleep(m: Long): Unit = () },
              _ => 0L
            )
          )
      )
      assertEquals(code, 1, lines.mkString("\n"))
      assert(calls.get >= 1)
      assert(
        lines.contains("unusableTokens=" + (50 * calls.get) + " billedTokens=" + (50 * calls.get)),
        lines.toString
      )
      assert(lines.exists(_.contains("tokens=0")), lines.toString)
    }
  }

  test("a malformed unit line is rejected and the run exits 3 with a reject file") {
    withTemp { dir =>
      val units = dir.resolve("units.jsonl")
      Files.write(
        units,
        (RagFiles.fixtureLines.head + "\n{not json\n").getBytes(StandardCharsets.UTF_8)
      )
      val (code, lines) =
        runMain(
          List("run", "--units", units.toString, "--fake-store", dir.resolve("s").toString),
          Env,
          newPort()
        )
      assertEquals(code, 3, lines.mkString("\n"))
      assert(lines.exists(_.startsWith("total: units=2 ")), lines.toString)
      assert(
        lines.exists(l => l.startsWith("rejectedVectors: ") && !l.endsWith("none")),
        lines.toString
      )
      assert(lines.last.contains("REJECTS (exit 3)"), lines.toString)
    }
  }

  test("a relative --units path is made absolute against the working directory") {
    withTemp { dir =>
      val rel = new File(System.getProperty("user.dir")).toPath.toAbsolutePath
        .relativize(new File(FixtureUnits).toPath)
        .toString
      val (code, lines) = runMain(
        List("run", "--units", rel, "--fake-store", dir.resolve("s").toString),
        Env,
        newPort()
      )
      assertEquals(code, 0, lines.mkString("\n"))
    }
  }

  // ---------------------------------------------------------------- record-fixture

  test(
    "record-fixture writes one vectors file with hashes, tokens and no text, and refuses to overwrite"
  ) {
    withTemp { dir =>
      val out = dir.resolve("out").resolve("vectors.jsonl")
      val args =
        List("record-fixture", "--out", out.toString, "--fixture-dir", FixtureDir.getAbsolutePath)
      val port = newPort()
      val (code, lines) = runMain(args, Env, port)
      assertEquals(code, 0, lines.mkString("\n"))
      assert(Files.exists(out))
      val v = FixtureVectors.parse(Files.readAllBytes(out))
      assertEquals(v.units.size, 40)
      assertEquals(v.queries.size, 10)
      assertEquals(v.modelVersion, model)
      assertEquals(v.unitsSha256, RagFiles.sha256(RagFiles.resourceBytes("/fixture/units.jsonl")))
      assertEquals(
        v.expectationsSha256,
        RagFiles.sha256(RagFiles.resourceBytes("/fixture/expectations.json"))
      )
      assertEquals(v.documentTokens, 400L)
      assertEquals(v.queryTokens, 100L)
      assert(lines.contains("tokens: documents=400 queries=100 total=500"), lines.toString)
      assert(port.inputTypes.count(_ == InputType.Query) == 1)
      assert(port.inputTypes.count(_ == InputType.Document) == 1)
      val text = new String(Files.readAllBytes(out), StandardCharsets.UTF_8)
      assert(!text.contains("Alice Graphwell") && !text.contains(Sentinel))
      assert(!lines.mkString("\n").contains(Sentinel))

      // the second call refuses, makes no call, and leaves the file as it was
      val before = Files.readAllBytes(out)
      val again = newPort()
      val (code2, lines2) = runMain(args, Env, again)
      assertEquals(code2, 1, lines2.mkString("\n"))
      assert(lines2.exists(_.contains("refused")), lines2.toString)
      assertEquals(again.calls, 0)
      assertEquals(Files.readAllBytes(out).toList, before.toList)
    }
  }

  test("record-fixture writes nothing when an embedding call fails") {
    withTemp { dir =>
      val out = dir.resolve("vectors.jsonl")
      val port = newPort()
      port.failWhen(_ => true, EmbeddingFailure.Transient(Some(429), 3, "rate limited"))
      val (code, lines) = runMain(
        List("record-fixture", "--out", out.toString, "--fixture-dir", FixtureDir.getAbsolutePath),
        Env,
        port
      )
      assertEquals(code, 1, lines.mkString("\n"))
      assert(!Files.exists(out))
    }
  }

  // ---------------------------------------------------------------- query

  test(
    "query embeds the text as a query and prints the hits as a semantic context with scores and latency"
  ) {
    withTemp { dir =>
      val store = dir.resolve("store")
      assertEquals(runFixture(store, newPort())._1, 0)
      val gnn1 = RagFiles.fixture.find(_.unit.entityId == "dblp:homepages/fx/gnn1").get
      val text = Templates.renderer(gnn1).toOption.get.text
      val port = newPort()
      val (code, lines) = runMain(
        List(
          "query",
          "--text",
          text,
          "--index",
          "researcher-profile-v1",
          "--top-k",
          "3",
          "--fake-store",
          store.toString
        ),
        Env,
        port
      )
      val all = lines.mkString("\n")
      assertEquals(code, 0, all)
      assertEquals(port.inputTypes, List(InputType.Query))
      assert(lines.exists(_.startsWith("query: index=researcher-profile-v1 topK=3 hits=3")), all)
      assert(
        lines.exists(l =>
          l.startsWith("latencyMs: embed=") && l.contains(" search=") && l.contains(" total=")
        ),
        all
      )
      assert(all.contains(SemanticContextBuilder.Header))
      assert(all.contains("[entry 1] key=researcher-profile:dblp:homepages/fx/gnn1:all"), all)
      assert(all.contains("score=1.0000"), all)
      assert(all.contains("textStatus=ok"), all)
      assert(all.contains("Researcher profile: Alice Graphwell"), all)
      assert(!all.contains(Sentinel))
    }
  }

  test("query --json prints the semantic-context@1 object") {
    withTemp { dir =>
      val store = dir.resolve("store")
      assertEquals(runFixture(store, newPort())._1, 0)
      val (code, lines) = runMain(
        List(
          "query",
          "--text",
          "graph neural networks",
          "--index",
          "paper-abstract-v1",
          "--top-k",
          "2",
          "--json",
          "--fake-store",
          store.toString
        ),
        Env,
        newPort()
      )
      assertEquals(code, 0, lines.mkString("\n"))
      val json = ujson.read(lines.last).obj
      assertEquals(json("version").str, "semantic-context@1")
      assertEquals(json("entries").arr.size, 2)
    }
  }

  test("query with a failing embedding service exits 1 and prints no hit") {
    withTemp { dir =>
      val port = newPort()
      port.failWhen(_ => true, EmbeddingFailure.Permanent(Some(400), 1, "bad request"))
      val (code, lines) = runMain(
        List(
          "query",
          "--text",
          "q",
          "--index",
          "paper-abstract-v1",
          "--fake-store",
          dir.resolve("s").toString
        ),
        Env,
        port
      )
      assertEquals(code, 1, lines.mkString("\n"))
      assert(lines.exists(_.startsWith("query failed:")))
    }
  }

  // ---------------------------------------------------------------- D12 and configuration

  test(
    "D12: the local placeholders have no embedding setting, so the model version is the default"
  ) {
    assert(
      !EmbedMain.Placeholders.keys.exists(_.startsWith("SCHOLARCHAIN_EMBEDDING_")),
      EmbedMain.Placeholders.keys.toString
    )
    assert(EmbedMain.Placeholders.contains("SCHOLARCHAIN_VOYAGE_SECRET_ID"))
    val c = EmbedMain.configFor(Map.empty, placeholders = true).toOption.get
    assertEquals(c.embedding.modelVersion, "voyage-4-lite@1024:float:v1")
    assertEquals(c.embedding.modelId, "voyage-4-lite")
  }

  test("D12: a real SCHOLARCHAIN_EMBEDDING_* variable wins, and a placeholder never replaces it") {
    val c = EmbedMain
      .configFor(
        Map("SCHOLARCHAIN_EMBEDDING_DIMENSION" -> "8", "SCHOLARCHAIN_BUCKET_RAG" -> "real-rag"),
        placeholders = true
      )
      .toOption
      .get
    assertEquals(c.embedding.dimension, 8)
    assertEquals(c.embedding.modelVersion, "voyage-4-lite@8:float:v1")
    assertEquals(c.storage.buckets.rag, "real-rag")
    assertEquals(c.storage.buckets.raw, "fake-raw") // a placeholder fills only what is missing
  }

  test("D12: without placeholders the configuration is the environment as it is (no fake values)") {
    val c = EmbedMain.configFor(Map.empty, placeholders = false)
    assert(c.isLeft, "a configuration with no store settings must be refused")
  }

  test("D12: a run with only the key in the environment stores the real default model version") {
    withTemp { dir =>
      val store = dir.resolve("store")
      val port = new FakeEmbeddingPort(1024, "voyage-4-lite@1024:float:v1")
      val (code, lines) = runMain(
        List("run", "--units", FixtureUnits, "--fake-store", store.toString),
        Map(EmbedMain.KeyVariable -> Sentinel),
        port
      )
      assertEquals(code, 0, lines.mkString("\n"))
      assert(lines.contains("modelVersion: voyage-4-lite@1024:float:v1"))
      val md = new FileVectorBackend(store).getVectors(
        "researcher-profile-v1",
        List("researcher-profile:dblp:homepages/fx/gnn1:all")
      )
      assertEquals(
        md.values.head.filterable.get(VectorMetadata.EmbeddingModel),
        Some(MetaValue.Text("voyage-4-lite@1024:float:v1"))
      )
    }
  }

  // ---------------------------------------------------------------- real units

  test("a bounded sample of the real r4 units embeds through a fake port with 0 rejects") {
    val real = new File(RagFiles.repoRoot, RagFiles.RealUnitsDir)
    val msg = "SKIPPED: the real r4 semantic units are not at " + real
    if (!real.isDirectory) println(msg)
    assume(real.isDirectory, msg)
    withTemp { dir =>
      val sample = dir.resolve("sample")
      Files.createDirectories(sample)
      var expected = 0
      List(
        "researcher-profile.jsonl",
        "paper-abstract.jsonl",
        "topic-institution-summary.jsonl",
        "collaboration-community.jsonl",
        "collaboration-path.jsonl"
      ).foreach { name =>
        val lines = RagFiles.lines(new File(real, name).toPath)
        val step = math.max(1, lines.size / 40)
        val picked = lines.zipWithIndex.collect { case (l, i) if i % step == 0 => l }
        expected += picked.size
        Files.write(
          sample.resolve(name),
          picked.mkString("", "\n", "\n").getBytes(StandardCharsets.UTF_8)
        )
      }
      val port = newPort()
      val (code, lines) = runMain(
        List("run", "--units", sample.toString, "--fake-store", dir.resolve("store").toString),
        Env,
        port
      )
      println("real-unit sample summary (fake port):\n" + lines.mkString("\n"))
      assertEquals(code, 0, lines.mkString("\n"))
      assert(
        lines.exists(
          _.startsWith(
            "total: units=" + expected + " skipped=0 embedded=" + expected + " written=" + expected + " rejected=0"
          )
        ),
        lines.toString
      )
      assert(lines.contains("rejectedVectors: none"))
    }
  }
}
