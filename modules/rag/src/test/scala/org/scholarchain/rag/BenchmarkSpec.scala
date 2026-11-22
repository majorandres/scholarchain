package org.scholarchain.rag

import org.scholarchain.core.{AbstentionReason, VerificationStatus}

import java.nio.file.{Files, Paths}

/** The benchmark-query suite `benchmark-v1` (phase-09 Q13, D14). Two layers, no network:
  *   - the graph layer feeds the expected plan directly, then runs retrieval, the bundle and
  *     verification, and checks every hand-computed expected value;
  *   - the model layer replays the recorded planner and synthesis replies through a fake `LlmPort`.
  *     It is skipped, with the human's command named, until the recording file exists.
  * Semantic retrieval is reported separately, as recall@k on the Phase 8 fixture.
  */
class BenchmarkSpec extends munit.FunSuite {

  private val recording = RT.root.resolve(BenchmarkWorld.RecordingFile)

  val HumanCommand: String =
    "from the repository root, with ANTHROPIC_API_KEY set in your shell: " +
      "export XDG_RUNTIME_DIR=/tmp/sbt-run-$(id -u); mkdir -p $XDG_RUNTIME_DIR; " +
      "sbt \"rag/runMain org.scholarchain.rag.AskMain record-benchmark --out " + BenchmarkWorld.RecordingFile + "\""

  // ---------------------------------------------------------------- the suite itself

  test(
    "the suite has at least 30 questions and covers every category of the specification's list"
  ) {
    val qs = RT.questions
    assert(qs.size >= 30, qs.size.toString)
    assertEquals(qs.map(_.id).distinct.size, qs.size)
    assertEquals(qs.map(_.question).distinct.size, qs.size)
    val cats = qs.map(_.category).toSet
    List(
      "coauthor-breadth",
      "maximum-team-size",
      "direct-collaboration",
      "shortest-path",
      "component",
      "community",
      "bridge",
      "temporal-change",
      "topic",
      "institution",
      "evidence"
    ).foreach(c => assert(cats.contains(c), "no question of category " + c))
    assert(qs.count(_.category.startsWith("ambiguous")) >= 3)
    assert(
      qs.count(_.expectedAbstention.isDefined) >= 3 + 3
    ) // 3 ambiguous names and at least 3 more
    assert(qs.count(q => q.expectedAbstention.exists(_ != "AMBIGUOUS_RESEARCHER")) >= 3)
    qs.foreach { q =>
      assert(q.expectedAbstention.isDefined || q.expectedEvidenceKinds.nonEmpty, q.id)
      assert(
        q.expect.nonEmpty || q.expectedAbstention.isDefined || q.semanticQueryId.isDefined,
        q.id
      )
    }
  }

  test("every operation of the closed enum is planned by at least one question") {
    val ops = RT.questions.flatMap(_.expectedOperations).toSet
    org.scholarchain.core.QueryOperation.values.foreach(o => assert(ops.contains(o.wire), o.wire))
  }

  // ---------------------------------------------------------------- the graph layer

  test(
    "graph layer: the expected plan, retrieval, the bundle and verification give every expected value"
  ) {
    val rt = RT.runtime(RT.NoLlm)
    val results = RT.questions.map(GraphLayer.evaluate(_, rt))
    val lines = BenchmarkSummary.graph(results)
    lines.foreach(println)
    results
      .filterNot(_.passed)
      .foreach(r => println("FAIL " + r.id + " " + r.failures.mkString(" | ")))
    assertEquals(results.filterNot(_.passed).map(_.id), Nil)
    assertEquals(results.map(_.factsMatched).sum, results.map(_.factsExpected).sum)
    assert(results.map(_.factsExpected).sum >= 100)
    assertEquals(results.map(_.referenceVerified).sum, results.map(_.referenceClaims).sum)
    // no model was called by the graph layer
    assertEquals(results.size, RT.questions.size)
  }

  test(
    "graph layer: every bundle is a valid core EvidenceBundle, with valid items and bounded size"
  ) {
    val rt = RT.runtime(RT.NoLlm)
    RT.questions.foreach { q =>
      rt.gather(q.question, q.plan).foreach { g =>
        assertEquals(org.scholarchain.core.EvidenceBundle.validator.validate(g.bundle), Nil, q.id)
        g.bundle.items.foreach(i =>
          assertEquals(org.scholarchain.core.EvidenceItem.validator.validate(i), Nil, q.id)
        )
        assertEquals(g.bundle.runId, RT.served.runId)
        assertEquals(g.bundle.metricVersion, "spark-metrics-v1")
        assert(g.bundle.items.size <= RT.cfg.rag.limits.maxEvidenceItems, q.id)
        assert(g.bundle.items.map(_.text.length).sum <= RT.cfg.rag.limits.maxContextChars, q.id)
      }
    }
  }

  test("graph layer: the harness catches a wrong expected value and a missing fact") {
    val rt = RT.runtime(RT.NoLlm)
    val q = RT.question("b01")
    val wrongValue = q.copy(expect = q.expect.map { e =>
      val c = RagFiles.editable(e)
      if (c("rank").num == 1) c("value") = "4"
      c
    })
    assert(!GraphLayer.evaluate(wrongValue, rt).passed)
    val wrongRank = q.copy(expect =
      List(
        ujson.Obj(
          "kind" -> "metric",
          "metric" -> "C_r",
          "window" -> "all",
          "rank" -> 1,
          "researcherId" -> "dblp:homepages/x/X03"
        )
      )
    )
    assert(!GraphLayer.evaluate(wrongRank, rt).passed)
    val wrongAbstention = RT.question("b40").copy(expectedAbstention = Some("RESEARCHER_NOT_FOUND"))
    assert(!GraphLayer.evaluate(wrongAbstention, rt).passed)
    val wrongOps = RT.question("b06").copy(expectedResolved = List("dblp:homepages/r/R02"))
    assert(!GraphLayer.evaluate(wrongOps, rt).passed)
  }

  test("graph layer: the abstaining questions stop where the specification says") {
    val rt = RT.runtime(RT.NoLlm)
    val reasons = RT.questions
      .filter(_.expectedAbstention.isDefined)
      .map { q =>
        q.id -> rt.gather(q.question, q.plan).left.map(_.reason.wire).left.getOrElse("none")
      }
      .toMap
    assertEquals(reasons("b40"), "AMBIGUOUS_RESEARCHER")
    assertEquals(reasons("b48"), "RESEARCHER_NOT_FOUND")
    assertEquals(reasons("b49"), "NO_VALID_PLAN")
    assertEquals(reasons("b51"), "INSUFFICIENT_EVIDENCE")
  }

  // ---------------------------------------------------------------- semantic retrieval, apart

  test(
    "semantic layer: recall@k of the expected SEMANTIC units on the Phase 8 fixture, reported apart"
  ) {
    val vectors = FixtureReplay.load(FixtureReplay.VectorsFile)
    val (problems, ranks) = FixtureReplay.check(
      vectors,
      RagFiles.resourceBytes("/fixture/units.jsonl"),
      RagFiles.resourceBytes("/fixture/expectations.json"),
      RagTestConfig.defaultDimensionCfg
    )
    assertEquals(problems, Nil)
    val rs = ranks.map(_._2)
    println(BenchmarkSummary.semantic(rs, 1))
    println(BenchmarkSummary.semantic(rs, 3))
    assertEquals(rs.size, 10)
    assertEquals(rs.count(r => r >= 1 && r <= 3), 10)
  }

  test(
    "semantic layer: the SEMANTIC items of the benchmark questions hold the expected keys in the top 3"
  ) {
    val rt = RT.runtime(RT.NoLlm)
    RT.questions.filter(_.expectedSemanticKeys.nonEmpty).foreach { q =>
      val g = rt.gather(q.question, q.plan).toOption.get
      val sem = g.bundle.items.filter(_.evidenceType == org.scholarchain.core.EvidenceType.Semantic)
      assert(sem.nonEmpty, q.id)
      assert(sem.forall(_.s3Pointer.exists(_.startsWith("s3://"))), q.id)
      val keys = sem.map(i => ujson.read(i.text)("key").str).take(3)
      q.expectedSemanticKeys.foreach(k => assert(keys.contains(k), q.id + " " + k + " in " + keys))
    }
  }

  test(
    "semantic text is its own part of the bundle and never exceeds rag.semanticContext.maxChars"
  ) {
    val rt = RT.runtime(RT.NoLlm)
    val g = rt.gather(RT.question("b37").question, RT.question("b37").plan).toOption.get
    val sem = g.bundle.items.filter(_.evidenceType == org.scholarchain.core.EvidenceType.Semantic)
    val textChars = sem.map(i => ujson.read(i.text)("text").str.length).sum
    assert(textChars <= RT.cfg.rag.semanticContext.maxChars, textChars.toString)
    // a question that has no recorded query vector skips the semantic stage, it does not fail
    val other = rt.gather(RT.question("b09").question, RT.question("b09").plan).toOption.get
    assert(
      other.semanticSkipped.exists(_.contains("could not be embedded")),
      other.semanticSkipped.toString
    )
    assert(other.bundle.items.forall(_.evidenceType != org.scholarchain.core.EvidenceType.Semantic))
  }

  // ---------------------------------------------------------------- the model layer, by replay

  test(
    "model layer: a faithful scripted model answers every question (the harness, not the human's recording)"
  ) {
    val rt = RT.runtime(new FaithfulModel(RT.questions))
    val results = RT.questions.map(ModelLayer.evaluate(_, rt))
    results
      .filterNot(r => r.operationsOk && r.outcomeOk)
      .foreach(r => println("MODEL FAIL " + r.id + " " + r.operations))
    assertEquals(results.filterNot(r => r.operationsOk && r.outcomeOk).map(_.id), Nil)
    assert(results.forall(!_.replayRefused))
    // every claim of a faithful model is VERIFIED, except descriptive claims that rest on SEMANTIC
    // context alone, which are PARTIALLY_SUPPORTED
    val partial = results
      .map(_.result.response.claims.count(_.status == VerificationStatus.PartiallySupported))
      .sum
    assertEquals(results.map(_.verified).sum + partial, results.map(_.claims).sum)
    assert(partial >= 3, partial.toString)
    assert(results.map(_.claims).sum > 100)
  }

  test("model layer, replay of the human's recording (skipped until recording-v1.jsonl exists)") {
    assume(
      Files.exists(recording),
      "SKIPPED: no recording at " + recording + ". The human records it once, " + HumanCommand
    )
    val (_, calls) =
      Recording.parse(new String(Files.readAllBytes(recording), "UTF-8").linesIterator)
    val rt = RT.runtime(new ReplayLlm(calls))
    val results = RT.questions.map(ModelLayer.evaluate(_, rt))
    BenchmarkSummary.model(results).foreach(println)
    results.filter(_.replayRefused).foreach(r => println("REFUSED " + r.id))
    assertEquals(results.filter(_.replayRefused).map(_.id), Nil)
    assertEquals(results.size, RT.questions.size)
  }

  // ---------------------------------------------------------------- replay refuses a stale recording

  private def recordWith(model: LlmPort, questions: List[BenchmarkQuestion]): List[RecordedCall] = {
    val lines = scala.collection.mutable.ListBuffer.empty[String]
    lines += ujson.write(ujson.Obj("kind" -> "header", "format" -> Recording.Format))
    val rec = new RecordingLlm(model, lines += _, () => 5L)
    val rt = RT.runtime(rec)
    questions.foreach { q =>
      rec.questionId = q.id
      rt.answer(q.question)
    }
    Recording.parse(lines.iterator)._2
  }

  test("a replay refuses a request whose prompt version, schema sha256 or input hash differs") {
    val qs = List(RT.question("b09"), RT.question("b49"))
    val calls = recordWith(new FaithfulModel(RT.questions), qs)
    assertEquals(calls.size, 3) // planner + synthesis for b09, planner for b49
    // unchanged: the same questions replay exactly
    val ok = RT.runtime(new ReplayLlm(calls))
    qs.foreach(q => assert(ModelLayer.evaluate(q, ok).outcomeOk, q.id))
    // the prompt version changed
    val v2 =
      calls.map(c => c.copy(fingerprint = c.fingerprint.copy(promptVersion = "query-planner@2")))
    val r1 = RT.runtime(new ReplayLlm(v2)).answer(qs.head.question)
    assertEquals(r1.response.abstention.map(_.reason), Some(AbstentionReason.ModelFailure))
    assert(
      r1.response.abstention.get.message.contains("prompt version"),
      r1.response.abstention.get.message
    )
    // the schema changed
    val s2 = calls.map(c => c.copy(fingerprint = c.fingerprint.copy(schemaSha256 = "0" * 64)))
    val r2 = RT.runtime(new ReplayLlm(s2)).answer(qs.head.question)
    assert(
      r2.response.abstention.get.message.contains("schema sha256"),
      r2.response.abstention.get.message
    )
    // the input changed (a different question)
    val r3 = RT.runtime(new ReplayLlm(calls)).answer("Who are Bob Baker's direct coauthors?")
    assert(
      r3.response.abstention.get.message.contains("input hash"),
      r3.response.abstention.get.message
    )
    assert(r3.response.abstention.get.message.contains("replay refused"))
    assert(ModelLayer.evaluate(qs.head, RT.runtime(new ReplayLlm(s2))).replayRefused)
  }

  test("a recording whose header is not benchmark-recording@1 is refused") {
    intercept[IllegalArgumentException](
      Recording.parse(Iterator("""{"kind":"header","format":"other@1"}"""))
    )
    intercept[IllegalArgumentException](Recording.parse(Iterator("""{"kind":"call"}""")))
  }

  // ---------------------------------------------------------------- record, then replay, end to end

  test(
    "AskMain record-benchmark then replay-benchmark round trip, with a scripted model and no network"
  ) {
    val tmp = Files.createTempDirectory("recording-test").resolve("recording.jsonl")
    val out = scala.collection.mutable.ListBuffer.empty[String]
    val env = Map(AskMain.AnthropicKey -> "test-placeholder-not-a-key") ++ RagTestConfig.env.filter(
      _._1 != "SCHOLARCHAIN_EMBEDDING_DIMENSION"
    )
    val faithful: AskMain.LlmFactory = (_, _) => Right(new FaithfulModel(RT.questions))
    val code = AskMain.run(
      List("record-benchmark", "--out", tmp.toString, "--price-in", "0.10", "--price-out", "0.50"),
      env,
      out += _,
      faithful,
      root = RT.root
    )
    assertEquals(code, 0, out.takeRight(5).mkString("\n"))
    assert(out.exists(_.startsWith("record-benchmark: done. questions=" + RT.questions.size)))
    assert(out.exists(_.contains("cost: $")))
    assert(Files.exists(tmp))
    // a recording is never overwritten
    val again = scala.collection.mutable.ListBuffer.empty[String]
    assertEquals(
      AskMain.run(
        List("record-benchmark", "--out", tmp.toString),
        env,
        again += _,
        faithful,
        root = RT.root
      ),
      2
    )
    assert(again.exists(_.contains("already exists")))

    val replay = scala.collection.mutable.ListBuffer.empty[String]
    val code2 = AskMain.run(
      List("replay-benchmark", "--in", tmp.toString),
      Map.empty,
      replay += _,
      root = RT.root
    )
    assertEquals(code2, 0, replay.takeRight(8).mkString("\n"))
    val text = replay.mkString("\n")
    assert(text.contains("planner operation accuracy: 100.0%"), text.takeRight(1500))
    assert(text.contains("resolution and abstention accuracy: 100.0%"))
    assert(text.contains("claims VERIFIED: "))
    assert(
      text.contains(
        "benchmark graph layer: questions=" + RT.questions.size + " passed=" + RT.questions.size
      )
    )
    assert(text.contains("replay refused: 0"))
    // the recording holds no prompt text and no key, only hashes, replies and counts
    val rec = new String(Files.readAllBytes(tmp), "UTF-8")
    assert(!rec.contains("test-placeholder-not-a-key"))
    assert(!rec.contains("You are the QueryPlanner stage"))
    assert(!rec.toLowerCase.contains("thinking"))
  }
}
