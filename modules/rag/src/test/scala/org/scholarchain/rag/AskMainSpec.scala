package org.scholarchain.rag

import java.nio.file.Files

/** The command line, tested without a key, a model or a network call. A missing-key path is tested
  * only through the injected environment map. `ask` and `record-benchmark` are never run against a
  * real client here.
  */
class AskMainSpec extends munit.FunSuite {

  private val dummyKey = "dummy-secret-value-123"
  private val both = Map(AskMain.AnthropicKey -> dummyKey, AskMain.VoyageKey -> dummyKey)

  private def run(args: List[String], env: Map[String, String]): (Int, List[String]) = {
    val out = scala.collection.mutable.ListBuffer.empty[String]
    val failing: AskMain.LlmFactory = (_, _) => fail("the model client must not be built")
    val noVoyage: AskMain.EmbedderFactory = (_, _) => fail("the embedding port must not be built")
    val code = AskMain.run(args, env, out += _, failing, noVoyage, RT.root)
    (code, out.toList)
  }

  test("ask without ANTHROPIC_API_KEY exits 2 and names the variable, not a value") {
    val (code, out) = run(List("ask", "--question", "who?"), Map(AskMain.VoyageKey -> dummyKey))
    assertEquals(code, AskMain.ExitCode.Usage)
    assert(out.exists(_.contains("ANTHROPIC_API_KEY is not set")), out.toString)
    assert(!out.exists(_.contains(dummyKey)))
  }

  test("ask without VOYAGE_API_KEY exits 2: it embeds the question with Voyage") {
    val (code, out) = run(List("ask", "--question", "who?"), Map(AskMain.AnthropicKey -> dummyKey))
    assertEquals(code, 2)
    assert(out.exists(_.contains("VOYAGE_API_KEY is not set")), out.toString)
    assert(!out.exists(_.contains(dummyKey)))
  }

  test("an empty key counts as not set; both missing are both named") {
    val (code, out) = run(List("ask", "--question", "who?"), Map(AskMain.AnthropicKey -> ""))
    assertEquals(code, 2)
    assert(out.exists(_.contains("ANTHROPIC_API_KEY")) && out.exists(_.contains("VOYAGE_API_KEY")))
  }

  test("record-benchmark needs only ANTHROPIC_API_KEY, not VOYAGE_API_KEY") {
    val (code, out) =
      run(List("record-benchmark", "--out", "/nonexistent-dir-for-test/x.jsonl"), Map.empty)
    assertEquals(code, 2)
    assert(out.exists(_.contains("ANTHROPIC_API_KEY is not set")))
    assert(!out.exists(_.contains("VOYAGE_API_KEY")))
  }

  test("replay-benchmark needs no key, and refuses a missing recording") {
    val (code, out) =
      run(List("replay-benchmark", "--in", "/nonexistent/recording.jsonl"), Map.empty)
    assertEquals(code, 2)
    assert(out.exists(_.contains("no recording at")), out.toString)
    assert(!out.exists(_.contains("API_KEY")))
  }

  test("usage errors exit 2 and print the usage with the exit codes") {
    val (code, out) = run(List("nonsense"), both)
    assertEquals(code, 2)
    assert(out.exists(_.contains("exit codes:")))
    assertEquals(run(Nil, both)._1, 2)
    assertEquals(run(List("ask", "--question"), both)._1, 2)
    assertEquals(run(List("ask", "--bogus", "x"), both)._1, 2)
    assertEquals(run(List("ask"), both)._1, 2)
    assertEquals(run(List("ask", "--question", "  "), both)._1, 2)
    assertEquals(run(List("ask", "--question", "a", "--question", "b"), both)._1, 2)
  }

  test("ask refuses a graph or vector directory that is not there, before any client is built") {
    val (code, out) = run(List("ask", "--question", "who?", "--fake", "/nonexistent/graph"), both)
    assertEquals(code, 2)
    assert(out.exists(_.contains("no graph under")), out.toString)
    val (code2, out2) = run(
      List("ask", "--question", "who?", "--fake", RT.root.toString, "--vectors", "/nonexistent/v"),
      both
    )
    assertEquals(code2, 2)
    assert(
      out2.exists(_.contains("graph/jobs.jsonl is missing")) || out2.exists(
        _.contains("no vectors under")
      ),
      out2.toString
    )
  }

  test(
    "the defaults are the r4 stores of the work order, read only, and an audit directory under rag/target"
  ) {
    assertEquals(AskMain.DefaultGraphDir, "modules/storage/target/w3-fake-r1")
    assertEquals(AskMain.DefaultVectorsDir, "modules/rag/target/w3-store")
    assertEquals(AskMain.DefaultAuditDir, "modules/rag/target/ask-audit")
  }

  test(
    "the configuration never carries the fake model id, and secret variables never reach the loader"
  ) {
    assert(!AskMain.Placeholders.contains("SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID"))
    val cfg = AskMain
      .configFor(Map(AskMain.AnthropicKey -> dummyKey, AskMain.VoyageKey -> dummyKey))
      .toOption
      .get
    assertEquals(cfg.llm.synthesisModelId, "claude-haiku-5-5")
    assertEquals(cfg.embedding.modelVersion, "voyage-4-lite@1024:float:v1")
    // a real SCHOLARCHAIN_ variable still wins
    val own =
      AskMain.configFor(Map("SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID" -> "other-model")).toOption.get
    assertEquals(own.llm.synthesisModelId, "other-model")
  }

  test(
    "the output of a question shows tokens per call, latency per stage and the verification statuses, and no key or thinking"
  ) {
    val llm = new ScriptedLlm(new FaithfulModel(RT.questions).complete)
    val r = RT.runtime(llm).answer(RT.question("b09").question)
    val lines = AskMain.describe("b09", RT.question("b09").question, r, Some((0.10, 0.50)))
    val text = lines.mkString("\n")
    assert(text.contains("call planner attempt 1: in=700 out=120"), text)
    assert(text.contains("call synthesis attempt 1: in=2500 out=400"), text)
    assert(text.contains("latencyMs: plan="), text)
    assert(text.contains("verification: VERIFIED="), text)
    assert(text.contains("answerStatus=VERIFIED"))
    assert(text.contains("tokens: in=3200 out=520"))
    assert(text.contains("cost: $"))
    assert(text.contains("answer: "))
    assert(!text.toLowerCase.contains("thinking"))
    assert(!text.contains("API_KEY"))
  }

  test("an abstention prints its reason and its candidates") {
    val r = RT
      .runtime(new ScriptedLlm(new FaithfulModel(RT.questions).complete))
      .answer(RT.question("b40").question)
    val text = AskMain.describe("b40", RT.question("b40").question, r, None).mkString("\n")
    assert(text.contains("abstention: AMBIGUOUS_RESEARCHER"), text)
    assert(text.contains("candidate dblp:homepages/w/Wang0001 Wei Wang 0001 resolved=true"), text)
  }

  test("the prompts directory is found from the repository root, and --prompts overrides it") {
    val dir = PromptAssets.find(RT.root).get
    assertEquals(dir.getFileName.toString, "prompts")
    val bad = Files.createTempDirectory("no-prompts")
    val out = scala.collection.mutable.ListBuffer.empty[String]
    val code = AskMain.run(
      List("replay-benchmark", "--in", "/x", "--prompts", bad.toString),
      Map.empty,
      out += _,
      root = RT.root
    )
    assertEquals(code, 2)
    assert(out.exists(_.contains("prompt asset is missing")), out.toString)
  }
}
