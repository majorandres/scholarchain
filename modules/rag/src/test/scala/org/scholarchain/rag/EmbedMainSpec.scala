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

  /** `run` arguments with a cap far above any test input, so the cap does not bind. */
  private def runArgs(units: String, store: String, cap: String = "100000"): List[String] =
    List("run", "--units", units, "--max-units", cap, "--fake-store", store)

  private def runFixture(store: Path, port: FakeEmbeddingPort): (Int, List[String]) =
    runMain(runArgs(FixtureUnits, store.toString), Env, port)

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
        runArgs(FixtureUnits, dir.resolve("s").toString),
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
      runArgs(FixtureUnits, "<store>"),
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
        runArgs(FixtureUnits, dir.resolve("s").toString),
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
          runArgs(units.toString, dir.resolve("s").toString),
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
        runArgs(rel, dir.resolve("s").toString),
        Env,
        newPort()
      )
      assertEquals(code, 0, lines.mkString("\n"))
    }
  }

  // ---------------------------------------------------------------- phase-15 per-run unit cap

  /** Runs `args` with a factory that records whether any port was built. */
  private def runCounting(args: List[String], env: Map[String, String] = Env) = {
    var built = 0
    val port = newPort()
    val lines = ListBuffer.empty[String]
    val code = EmbedMain.run(args, env, s => lines += s, (_, _) => { built += 1; port })
    (code, lines.toList, port, built)
  }

  test("L4: a real (AWS) run without --max-units fails closed, before any client or port") {
    // no --fake-store: this is the AWS store path. The environment is the key only, so a build of
    // the AWS adapters would need real settings. Nothing is built, nothing is called.
    val (code, lines, port, built) =
      runCounting(List("run", "--units", FixtureUnits), Map(EmbedMain.KeyVariable -> Sentinel))
    assertEquals(code, 2, lines.mkString("\n"))
    assert(lines.exists(_.contains("--max-units N is required")), lines.toString)
    assert(lines.exists(_.startsWith("usage: ")), lines.toString)
    assertEquals(built, 0)
    assertEquals(port.calls, 0)
  }

  test("L4: a fake-store run without --max-units is refused too, with no port call") {
    withTemp { dir =>
      val store = dir.resolve("store")
      val (code, lines, port, built) =
        runCounting(List("run", "--units", FixtureUnits, "--fake-store", store.toString))
      assertEquals(code, 2, lines.mkString("\n"))
      assert(lines.exists(_.contains("--max-units N is required")), lines.toString)
      assertEquals(built, 0)
      assertEquals(port.calls, 0)
      assert(!Files.exists(store), "the store was created before the cap was checked")
    }
  }

  test(
    "L4: a negative, non-numeric, signed, empty, fractional, overflowing or repeated cap is refused"
  ) {
    withTemp { dir =>
      val store = dir.resolve("store").toString
      List("-1", "abc", "+5", "", " 5", "1.5", "5k", "2147483648", "99999999999999999999").foreach {
        bad =>
          val (code, lines, port, built) = runCounting(runArgs(FixtureUnits, store, bad))
          assertEquals(code, 2, "'" + bad + "': " + lines.mkString("\n"))
          assert(lines.exists(_.startsWith("error: --max-units")), lines.toString)
          assertEquals(built, 0, "'" + bad + "' built a port")
          assertEquals(port.calls, 0)
      }
      val (code, lines, port, built) = runCounting(
        List(
          "run",
          "--units",
          FixtureUnits,
          "--max-units",
          "5",
          "--max-units",
          "6",
          "--fake-store",
          store
        )
      )
      assertEquals(code, 2, lines.mkString("\n"))
      assert(lines.exists(_.contains("--max-units given twice")), lines.toString)
      assertEquals(built, 0)
      assertEquals(port.calls, 0)
      assert(!Files.exists(dir.resolve("store")))
    }
  }

  test("L4: --max-units 0 makes zero Voyage calls, exits 0, and every unit is notReached") {
    withTemp { dir =>
      val store = dir.resolve("store")
      val (code, lines, port, _) = runCounting(runArgs(FixtureUnits, store.toString, "0"))
      assertEquals(code, 0, lines.mkString("\n"))
      assertEquals(port.calls, 0)
      assertEquals(port.texts, 0L)
      assert(
        lines.contains(
          "total: units=40 skipped=0 embedded=0 written=0 rejected=0 failedUnits=0 notReached=40 tokens=0"
        ),
        lines.toString
      )
      assert(
        lines.contains("voyageCalls=0 retries=0 failures=0 batches=5 tokens=0"),
        lines.toString
      )
      assert(lines.contains("maxUnits=0 notReached=40 unitCapOnly=true"), lines.toString)
      assert(
        lines.exists(l => l.startsWith("stopReason=unit cap reached: maxUnits=0")),
        lines.toString
      )
      assert(lines.last.contains("OK (exit 0)"), lines.toString)
      assertEquals(new FileVectorBackend(store).count("researcher-profile-v1"), 0)
    }
  }

  test("L4: a cap below the input embeds exactly N, exits 0, and the summary says it was the cap") {
    withTemp { dir =>
      val store = dir.resolve("store")
      val (code, lines, port, _) = runCounting(runArgs(FixtureUnits, store.toString, "7"))
      assertEquals(code, 0, lines.mkString("\n"))
      assertEquals(port.texts, 7L, "more or fewer units than the cap were sent")
      assert(port.calls >= 1 && port.calls <= 5, port.calls.toString)
      assert(
        lines.contains(
          "total: units=40 skipped=0 embedded=7 written=7 rejected=0 failedUnits=0 notReached=33 tokens=70"
        ),
        lines.toString
      )
      assert(lines.contains("maxUnits=7 notReached=33 unitCapOnly=true"), lines.toString)
      assert(lines.exists(_.startsWith("stopReason=unit cap reached: maxUnits=7")), lines.toString)
      assert(lines.exists(_.startsWith("stopReason: unit cap reached")), lines.toString)
      assert(lines.last.contains("OK (exit 0)"), lines.toString)
    }
  }

  test("L4: the unit cap stops first and the token cap is crossed later: furtherStops, exit 1") {
    withTemp { dir =>
      // 1 unit is sent (cap 1, 10 tokens with the fake port), which crosses the token cap of 10
      val env = Env +
        ("SCHOLARCHAIN_EMBEDDING_MAX_TOKENS_PER_RUN" -> "10") +
        ("SCHOLARCHAIN_EMBEDDING_MAX_CONCURRENCY" -> "1")
      val (code, lines, port, _) =
        runCounting(runArgs(FixtureUnits, dir.resolve("s").toString, "1"), env)
      assertEquals(code, 1, lines.mkString("\n"))
      assertEquals(port.texts, 1L)
      assert(lines.exists(_.startsWith("stopReason=unit cap reached: maxUnits=1")), lines.toString)
      assert(
        lines.exists(l => l.startsWith("furtherStops=") && l.contains("token cap")),
        lines.toString
      )
      assert(lines.contains("maxUnits=1 notReached=39 unitCapOnly=false"), lines.toString)
      assert(lines.last.contains("FAILED (exit 1)"), lines.toString)
    }
  }

  test("L4: without a further stop the summary has no furtherStops line") {
    withTemp { dir =>
      val (_, lines, _, _) = runCounting(runArgs(FixtureUnits, dir.resolve("s").toString, "7"))
      assert(!lines.exists(_.startsWith("furtherStops=")), lines.toString)
    }
  }

  test("L4: a cap at or above the input does not bind, and the summary shows maxUnits") {
    withTemp { dir =>
      val (code, lines, port, _) =
        runCounting(runArgs(FixtureUnits, dir.resolve("s").toString, "40"))
      assertEquals(code, 0, lines.mkString("\n"))
      assertEquals(port.texts, 40L)
      assert(lines.contains("maxUnits=40 notReached=0 unitCapOnly=false"), lines.toString)
      assert(!lines.exists(_.startsWith("stopReason=")), lines.toString)
      assert(lines.contains("stopReason: none"))
    }
  }

  test("L4: a capped run followed by a rerun resumes: the skipped units cost nothing") {
    withTemp { dir =>
      val store = dir.resolve("store").toString
      val first = runCounting(runArgs(FixtureUnits, store, "10"))
      assertEquals(first._1, 0)
      assertEquals(first._3.texts, 10L)
      val second = runCounting(runArgs(FixtureUnits, store, "10"))
      assertEquals(second._1, 0, second._2.mkString("\n"))
      assertEquals(second._3.texts, 10L) // 10 more, never the first 10 again
      assert(
        second._2.exists(_.startsWith("total: units=40 skipped=10 embedded=10 ")),
        second._2.toString
      )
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
        runArgs(FixtureUnits, store.toString),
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
        runArgs(sample.toString, dir.resolve("store").toString),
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
