package org.scholarchain.rag

import org.scholarchain.core.AbstentionReason

import java.util.concurrent.atomic.AtomicInteger

/** Phase 9, wave 3R. Defect 1 (the output cap and the token budget, H9) and H3 (the runtime options
  * come from `cfg.rag.runtime.*`, never from code defaults).
  */
class RuntimeBudgetSpec extends munit.FunSuite {

  private val faithful = new FaithfulModel(RT.questions)

  // ------------------------------------------------------------------ defect 1

  /** The numbers of benchmark b28 in the wave-3 recording: the planner used 3,006 tokens, the first
    * synthesis reply was cut at `max_tokens` (6,436 in, 2,048 out), the retry was a valid reply
    * (6,483 in, 2,045 out).
    */
  private def b28Model(): ScriptedLlm = {
    val synthesisCalls = new AtomicInteger(0)
    new ScriptedLlm(r =>
      if (r.stage == "planner")
        faithful
          .complete(r)
          .map(_.copy(inputTokens = 2900L, outputTokens = 106L))
      else if (synthesisCalls.getAndIncrement() == 0)
        Scripted.reply("{\"claims\":[{\"text\":\"cut", 6436L, 2048L, "max_tokens")
      else
        Scripted.reply(
          faithful.claimsJson(faithful.synthesisClaims(r.user), Nil),
          6483L,
          2045L
        )
    )
  }

  private def b28(c: org.scholarchain.core.ScholarChainConfig): RuntimeResult =
    RT.runtime(b28Model(), c = c).answer(RT.question("b28").question)

  test("b28 shape: at the old 2048 / 20000 the valid retry is discarded, TOKEN_BUDGET_EXCEEDED") {
    val old = RT.cfgWith(
      Map(
        "SCHOLARCHAIN_LLM_RUNTIME_MAX_OUTPUT_TOKENS" -> "2048",
        "SCHOLARCHAIN_LLM_MAX_TOKENS_PER_QUERY" -> "20000"
      )
    )
    val r = b28(old)
    assertEquals(r.response.abstention.map(_.reason), Some(AbstentionReason.TokenBudgetExceeded))
    assertEquals(r.calls.map(_.stopReason).filter(_ == "max_tokens").size, 1)
    assertEquals(r.calls.last.outcome, "over-budget")
    assertEquals(r.tokens._1 + r.tokens._2, 3006L + 8484L + 8528L)
  }

  test("b28 shape: with the configured defaults the retry runs and the answer is given") {
    val llm = b28Model()
    val r = RT.runtime(llm).answer(RT.question("b28").question)
    assertEquals(r.response.abstention, None)
    assertEquals(
      r.calls.map(c => (c.stage, c.stopReason, c.outcome)),
      List(
        ("planner", "end_turn", "ok"),
        ("synthesis", "max_tokens", "invalid"),
        ("synthesis", "end_turn", "ok")
      )
    )
    assert(r.response.claims.nonEmpty)
    // the cap passed to the model is the configured one
    assert(llm.requests.forall(_.maxOutputTokens == RT.cfg.llm.runtimeMaxOutputTokens))
  }

  test("the configured defaults are 8192 output tokens per call and 50000 tokens per question") {
    assertEquals(RT.cfg.llm.runtimeMaxOutputTokens, 8192)
    assertEquals(RT.cfg.llm.maxTokensPerQuery, 50000)
  }

  test(
    "worst case: planner + two synthesis attempts that each use the whole output cap stay under the budget, for every benchmark question"
  ) {
    val synth = new AnswerSynthesis(RT.assets, RT.cfg, new LlmCaller(RT.NoLlm, 1L, () => 0L))
    val cap = RT.cfg.llm.runtimeMaxOutputTokens.toLong
    // a short JSON plan: the recorded planner replies were at most 106 output tokens
    val plannerOut = 512L
    val worst = RT.questions.flatMap { q =>
      RT.runtime(RT.NoLlm).gather(q.question, q.plan) match {
        case Left(_)  => None
        case Right(g) =>
          val user = synth.userMessage(q.question, g.plans, g.bundle)
          val synthIn = (RT.assets.answerPrompt.content.length + user.length) / 3L + 1L
          val plannerIn =
            (RT.assets.plannerPrompt.content.length + q.question.length + 400) / 3L + 1L
          Some(q.id -> (plannerIn + plannerOut + 2L * (synthIn + cap)))
      }
    }
    assert(worst.nonEmpty)
    val (id, tokens) = worst.maxBy(_._2)
    assert(
      tokens < RT.cfg.llm.maxTokensPerQuery.toLong,
      "worst case " + id + " = " + tokens + " of " + RT.cfg.llm.maxTokensPerQuery
    )
  }

  // ------------------------------------------------------------------ H3

  private def runtimeWith(
      c: org.scholarchain.core.ScholarChainConfig,
      llm: LlmPort,
      ports: Option[RT.Ports] = None
  ): Runtime =
    new Runtime(
      RuntimeDeps(c, RT.assets, llm, RT.world.graph, RT.semantic(c), ports.map(_.ports), RT.Clock)
    )

  test("H3: maxQuestionChars comes from cfg.rag.runtime, not from a code default") {
    val c = RT.cfgWith(Map("SCHOLARCHAIN_RAG_RUNTIME_MAX_QUESTION_CHARS" -> "10"))
    assertEquals(c.rag.runtime.maxQuestionChars, 10)
    val llm = new ScriptedLlm(faithful.complete)
    val r = runtimeWith(c, llm).answer(RT.question("b09").question)
    assertEquals(r.response.abstention.map(_.reason), Some(AbstentionReason.NoValidPlan))
    assertEquals(llm.requests, Nil)
    // with the default (2000) the same question is planned
    val d =
      runtimeWith(RT.cfg, new ScriptedLlm(faithful.complete)).answer(RT.question("b09").question)
    assertEquals(d.response.abstention, None)
  }

  test("H3: the session expires after cfg.rag.runtime.sessionTtlSeconds") {
    val c = RT.cfgWith(Map("SCHOLARCHAIN_RAG_RUNTIME_SESSION_TTL_SECONDS" -> "777"))
    val ports = new RT.Ports
    val r = runtimeWith(c, new ScriptedLlm(faithful.complete), Some(ports))
      .answer(RT.question("b09").question)
    val s = ports.sessions.get(r.queryId).get
    assertEquals(s.expiresAtEpochSec - s.createdAtEpochSec, 777L)
    val ports2 = new RT.Ports
    val r2 = runtimeWith(RT.cfg, new ScriptedLlm(faithful.complete), Some(ports2))
      .answer(RT.question("b09").question)
    val s2 = ports2.sessions.get(r2.queryId).get
    assertEquals(s2.expiresAtEpochSec - s2.createdAtEpochSec, RT.cfg.rag.runtime.sessionTtlSeconds)
  }

}
