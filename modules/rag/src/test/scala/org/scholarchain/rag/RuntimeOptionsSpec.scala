package org.scholarchain.rag

/** H3: the three runtime options are configuration (`cfg.rag.runtime.*`), read by `Runtime` and by
  * `AskMain`. No code default remains.
  */
class RuntimeOptionsSpec extends munit.FunSuite {

  private def built(c: org.scholarchain.core.ScholarChainConfig) =
    SemanticRetrieval.forRuntime(
      c,
      Some(RT.world.embedder),
      Some(RT.world.vectors),
      Some(RT.world.objects)
    )

  test("H3: restrictSemanticToRun of the runtime's semantic stage comes from cfg.rag.runtime") {
    val off = RT.cfgWith(Map("SCHOLARCHAIN_RAG_RUNTIME_RESTRICT_SEMANTIC_TO_RUN" -> "false"))
    assert(!built(off).restrictToRun)
    assert(built(RT.cfg).restrictToRun)
    assertEquals(built(RT.cfg).restrictToRun, RT.cfg.rag.runtime.restrictSemanticToRun)
  }

  test("H3: RuntimeOptions is read from the configuration, with non-default values") {
    val c = RT.cfgWith(
      Map(
        "SCHOLARCHAIN_RAG_RUNTIME_MAX_QUESTION_CHARS" -> "123",
        "SCHOLARCHAIN_RAG_RUNTIME_SESSION_TTL_SECONDS" -> "456",
        "SCHOLARCHAIN_RAG_RUNTIME_RESTRICT_SEMANTIC_TO_RUN" -> "false"
      )
    )
    assertEquals(RuntimeOptions.fromConfig(c), RuntimeOptions(123, 456L, false))
    val d = RuntimeOptions.fromConfig(RT.cfg)
    assertEquals(d.maxQuestionChars, RT.cfg.rag.runtime.maxQuestionChars)
    assertEquals(d.sessionTtlSeconds, RT.cfg.rag.runtime.sessionTtlSeconds)
    assertEquals(d.restrictSemanticToRun, RT.cfg.rag.runtime.restrictSemanticToRun)
  }

  test("H3: the main sources hold no code default for the three options") {
    val src = java.nio.file.Files.readString(
      RT.root.resolve("modules/rag/src/main/scala/org/scholarchain/rag/Runtime.scala")
    )
    assert(!src.contains("RuntimeOptions()"))
    assert(!src.contains("= 86400"))
    assert(!src.contains("maxQuestionChars: Int ="))
    val ask = java.nio.file.Files.readString(
      RT.root.resolve("modules/rag/src/main/scala/org/scholarchain/rag/AskMain.scala")
    )
    // Phase 10: AskMain's file-backed wiring moved to LocalWiring, which AskMain calls
    assert(ask.contains("LocalWiring.fileBacked("))
    val wiring = java.nio.file.Files.readString(
      RT.root.resolve("modules/rag/src/main/scala/org/scholarchain/rag/LocalWiring.scala")
    )
    assert(wiring.contains("SemanticRetrieval.forRuntime("))
  }
}
