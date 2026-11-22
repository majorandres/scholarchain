package org.scholarchain.rag

import java.nio.file.{Files, Path}

/** Phase 10 (P1, P6): the checks `/readyz` makes at startup. Pure functions: the only I/O is
  * reading the prompt files, and a key is checked for presence, never read.
  */
class ReadinessSpec extends munit.FunSuite {

  private val SecretValue = "sk-ant-THIS-VALUE-MUST-NEVER-APPEAR-1234567890"
  private val VoyageValue = "pa-THIS-VOYAGE-VALUE-MUST-NEVER-APPEAR-0987654321"

  /** A copy of the five files under a temporary `prompts` directory. */
  private def copyPrompts(
      skip: Set[String] = Set.empty,
      edit: (String, String) => String = (_, t) => t
  ): Path = {
    val tmp = Files.createTempDirectory("readiness-prompts")
    val src = PromptAssets.find(RT.root).get
    PromptAssets.allFiles.filterNot(skip.contains).foreach { f =>
      Files.createDirectories(tmp.resolve(f).getParent)
      val text = new String(Files.readAllBytes(src.resolve(f)), "UTF-8")
      Files.write(tmp.resolve(f), edit(f, text).getBytes("UTF-8"))
    }
    tmp
  }

  // ---------------------------------------------------------------- prompt assets

  test("tryLoad returns the same five assets as load when every file is there") {
    val dir = PromptAssets.find(RT.root).get
    assertEquals(PromptAssets.tryLoad(dir), Right(PromptAssets.load(dir)))
  }

  test("a missing file is a typed reason that names the file, not a stack trace") {
    val dir = copyPrompts(skip = Set(PromptAssets.AnswerFile))
    PromptAssets.tryLoad(dir) match {
      case Left(PromptAssetError.Missing(files)) =>
        assertEquals(files, List(PromptAssets.AnswerFile))
      case other => fail("expected Missing, got " + other)
    }
    assertEquals(
      Readiness.promptProblems(dir),
      List(ReadinessProblem("PROMPTS_MISSING", List(PromptAssets.AnswerFile)))
    )
  }

  test("every missing file is named, in the order of the five files") {
    val empty = Files.createTempDirectory("readiness-empty")
    assertEquals(
      Readiness.promptProblems(empty),
      List(ReadinessProblem("PROMPTS_MISSING", PromptAssets.allFiles))
    )
    val nowhere = empty.resolve("no-such-directory")
    assertEquals(
      Readiness.promptProblems(nowhere).head.subjects,
      PromptAssets.allFiles
    )
  }

  test("a file whose declared version differs from its name is PROMPTS_INVALID, naming the file") {
    val dir = copyPrompts(edit =
      (f, t) =>
        if (f == PromptAssets.PlannerFile) t.replace("# query-planner@1", "# query-planner@2")
        else t
    )
    PromptAssets.tryLoad(dir) match {
      case Left(PromptAssetError.Invalid(file, why)) =>
        assertEquals(file, PromptAssets.PlannerFile)
        assert(why.contains("query-planner@2"), why)
      case other => fail("expected Invalid, got " + other)
    }
    assertEquals(
      Readiness.promptProblems(dir),
      List(ReadinessProblem("PROMPTS_INVALID", List(PromptAssets.PlannerFile)))
    )
  }

  test("a schema that is not JSON is PROMPTS_INVALID, not an exception") {
    val dir =
      copyPrompts(edit = (f, t) => if (f == PromptAssets.PlanSchemaFile) "{ not json" else t)
    assertEquals(
      Readiness.promptProblems(dir),
      List(ReadinessProblem("PROMPTS_INVALID", List(PromptAssets.PlanSchemaFile)))
    )
  }

  test("a problem carries no path of the host, only the file names under prompts") {
    val dir = copyPrompts(skip = Set(PromptAssets.BundleSchemaFile))
    val shown = Readiness.promptProblems(dir).toString
    assert(!shown.contains(dir.toString), shown)
  }

  test("the repository's own prompts pass") {
    assertEquals(Readiness.promptProblems(PromptAssets.find(RT.root).get), Nil)
  }

  // ---------------------------------------------------------------- keys

  test("the anthropic provider needs ANTHROPIC_API_KEY, and the semantic stage VOYAGE_API_KEY") {
    assertEquals(RT.cfg.llm.provider.wire, "anthropic")
    assertEquals(Readiness.requiredVariables(RT.cfg), List("ANTHROPIC_API_KEY", "VOYAGE_API_KEY"))
    assertEquals(
      Readiness.keyProblems(RT.cfg, Map.empty),
      List(
        ReadinessProblem("ANTHROPIC_KEY_MISSING", List("ANTHROPIC_API_KEY")),
        ReadinessProblem("VOYAGE_KEY_MISSING", List("VOYAGE_API_KEY"))
      )
    )
  }

  test("each key is reported on its own, and an empty value counts as missing") {
    assertEquals(
      Readiness.keyProblems(RT.cfg, Map("ANTHROPIC_API_KEY" -> SecretValue)).map(_.code),
      List("VOYAGE_KEY_MISSING")
    )
    assertEquals(
      Readiness.keyProblems(RT.cfg, Map("VOYAGE_API_KEY" -> VoyageValue)).map(_.code),
      List("ANTHROPIC_KEY_MISSING")
    )
    assertEquals(
      Readiness
        .keyProblems(RT.cfg, Map("ANTHROPIC_API_KEY" -> "", "VOYAGE_API_KEY" -> ""))
        .map(_.code),
      List("ANTHROPIC_KEY_MISSING", "VOYAGE_KEY_MISSING")
    )
  }

  test("both keys present give no problem") {
    assertEquals(
      Readiness.keyProblems(
        RT.cfg,
        Map("ANTHROPIC_API_KEY" -> SecretValue, "VOYAGE_API_KEY" -> VoyageValue)
      ),
      Nil
    )
  }

  test(
    "the bedrock provider needs no Anthropic key (the AWS role is the credential), only Voyage"
  ) {
    val bedrock = RT.cfgWith(Map("SCHOLARCHAIN_LLM_PROVIDER" -> "bedrock"))
    assertEquals(bedrock.llm.provider.wire, "bedrock")
    assertEquals(Readiness.requiredVariables(bedrock), List("VOYAGE_API_KEY"))
    assertEquals(
      Readiness.keyProblems(bedrock, Map("ANTHROPIC_API_KEY" -> SecretValue)).map(_.code),
      List("VOYAGE_KEY_MISSING")
    )
  }

  test("a value is never read into a result: nothing returned contains a key's value") {
    val problems = Readiness.keyProblems(
      RT.cfg,
      Map("ANTHROPIC_API_KEY" -> SecretValue, "SOMETHING_ELSE" -> VoyageValue)
    )
    val shown = problems.toString + Readiness.requiredVariables(RT.cfg).toString
    assert(!shown.contains(SecretValue), shown)
    assert(!shown.contains(VoyageValue), shown)
    // the problems are plain data: code and variable names only
    problems.foreach { p =>
      assert(p.code.matches("[A-Z_]+"), p.code)
      p.subjects.foreach(s => assert(s.matches("[A-Z_]+"), s))
    }
  }

  test("the presence check is the one AskMain uses: set and non-empty") {
    assert(Readiness.isSet(Map("K" -> "x"), "K"))
    assert(!Readiness.isSet(Map("K" -> ""), "K"))
    assert(!Readiness.isSet(Map.empty, "K"))
  }

  test("every reason code is listed, so /readyz can document them") {
    assertEquals(
      Readiness.ReasonCodes,
      List("PROMPTS_MISSING", "PROMPTS_INVALID", "ANTHROPIC_KEY_MISSING", "VOYAGE_KEY_MISSING")
    )
  }
}
