package org.scholarchain.tests

import org.scholarchain.core.{AbstentionReason, Ids}
import org.scholarchain.rag.{LlmFailure, RuntimeResult}
import org.scholarchain.storage.{MatchVia, NameCandidate, NameMatch, NameProperty}

/** Q15 items 4, 5 and 6: an ambiguous name, schema-invalid model output, and a token budget that is
  * exceeded.
  *
  * Requirements covered:
  *   - Q4 and H9: an ambiguous name abstains AMBIGUOUS_RESEARCHER and lists real researcher IDs
  *     only (at most `rag.limits.maxCandidates`), never picking one; an unresolved `sc-mention`
  *     match is never a candidate; a name problem is never INSUFFICIENT_EVIDENCE;
  *   - Q11 and `llm.maxStructuredRetries`: invalid structured output is retried exactly that many
  *     times, then the answer abstains;
  *   - Q9 and `llm.maxTokensPerQuery`: an over-budget question abstains TOKEN_BUDGET_EXCEEDED with
  *     its reason in the message.
  */
class Q15AbstentionSpec extends munit.FunSuite {

  import Q15._

  private val max = defaultCfg.rag.limits.maxCandidates

  private def hex(n: Int): String = "%064x".format(n)
  private def mention(i: Int): String = "sc-mention:v1:" + hex(i)
  private def realResearcher(i: Int): String = "sc-researcher:v1:" + hex(1000 + i)

  private def reason(r: RuntimeResult): Option[AbstentionReason] =
    r.response.abstention.map(_.reason)

  private def row(id: String, name: String, resolved: Boolean): NameCandidate =
    NameCandidate(
      id,
      name,
      resolved,
      List(NameMatch(MatchVia.Direct, NameProperty.NameKey, 0, None, Nil))
    )

  /** The fixture world, with the rows of one name key replaced. */
  private final class NameWorld(key: String, rows: List[NameCandidate])
      extends Forwarding(world.graph) {
    override def researchersByNameKey(k: String, limit: Int): List[NameCandidate] =
      if (k == key) rows.sortBy(_.researcherId).take(limit)
      else inner.researchersByNameKey(k, limit)
  }

  /** The fixture world with extra rows added to one name key. */
  private final class ExtraRows(key: String, extra: List[NameCandidate])
      extends Forwarding(world.graph) {
    override def researchersByNameKey(k: String, limit: Int): List[NameCandidate] =
      if (k == key)
        (inner.researchersByNameKey(k, limit) ++ extra).sortBy(_.researcherId).take(limit)
      else inner.researchersByNameKey(k, limit)
  }

  /** The model plans the benchmark question's plan; it must never reach synthesis unless allowed.
    */
  private def ask(
      id: String,
      reader: org.scholarchain.storage.GraphReader,
      allowSynthesis: Boolean = false
  ): (RuntimeResult, Script) = {
    val script = new Script(
      _ => ok(draftsJson(planOf(id))),
      if (allowSynthesis) (r => ok(claimsJson(faithfulFromRequest(r.user))))
      else (_ => throw new AssertionError("synthesis must not run for an ambiguous name"))
    )
    (runtime(script, reader).answer(questionOf(id)), script)
  }

  private def assertAmbiguous(r: RuntimeResult, expect: Set[String]): Unit = {
    val a = r.response.abstention.getOrElse(fail("no abstention: " + r.response.answerText))
    assertEquals(a.reason, AbstentionReason.AmbiguousResearcher)
    val ids = a.candidates.map(_.researcherId)
    assert(ids.nonEmpty, "the candidates are listed")
    assert(ids.size <= max, "at most maxCandidates: " + ids)
    assertEquals(ids.distinct, ids, "no candidate twice")
    ids.foreach { i =>
      assert(Ids.isResearcherId(i), "a candidate is a real researcher ID: " + i)
      assert(!i.startsWith("sc-mention:"), "an unresolved mention is never a candidate: " + i)
    }
    assert(expect.subsetOf(ids.toSet), "expected " + expect + " in " + ids)
    // it never picked one
    assertEquals(r.response.answerStatus, None)
    assertEquals(r.claims, Nil)
    assertEquals(r.audit.json("resolvedResearcherIds").arr.toList, Nil)
  }

  // ---------------------------------------------------------------- Q15 item 4: an ambiguous name

  test("Q15.4 [Q4, H9] 'Wei Wang' abstains AMBIGUOUS_RESEARCHER and lists the two DBLP homonyms") {
    val (r, s) = ask("b40", world.graph)
    assertAmbiguous(r, Set(Wang1, Wang2))
    assertEquals(r.response.abstention.get.candidates.map(_.researcherId).toSet, Set(Wang1, Wang2))
    assertEquals(s.synthesisCalls, Nil)
    assert(r.plans.nonEmpty, "the plan was valid; the name was the problem")
  }

  test("Q15.4 [Q4] the same name inside a path and a community plan abstains the same way") {
    List("b41", "b42").foreach { id =>
      val (r, _) = ask(id, world.graph)
      assertAmbiguous(r, Set(Wang1, Wang2))
    }
  }

  test("Q15.4 [H9] unresolved sc-mention matches of the same name are never candidates") {
    val extra = (1 to 4).map(i => row(mention(i), "Wei Wang", resolved = false)).toList
    val (r, _) = ask("b40", new ExtraRows("wei wang", extra))
    assertAmbiguous(r, Set(Wang1, Wang2))
    assertEquals(r.response.abstention.get.candidates.map(_.researcherId).toSet, Set(Wang1, Wang2))
  }

  test("Q15.4 [H9] one resolved researcher plus unresolved mentions is not ambiguous") {
    val extra = (1 to 3).map(i => row(mention(i), "Alice Archer", resolved = false)).toList
    val (r, s) = ask("b09", new ExtraRows("alice archer", extra), allowSynthesis = true)
    assertEquals(reason(r), None, r.response.answerText)
    assertEquals(r.audit.json("resolvedResearcherIds").arr.map(_.str).toList.size, 1)
    assert(r.response.answerText.contains("unresolved author mention"), r.response.answerText)
    assertEquals(s.synthesisCalls.size, 1)
  }

  test("Q15.4 [H9] only mention vertices abstain RESEARCHER_NOT_FOUND, not INSUFFICIENT_EVIDENCE") {
    val rows = (1 to 5).map(i => row(mention(i), "Zed Nonexistent", resolved = false)).toList
    val (r, _) = ask("b48", new NameWorld("zed nonexistent", rows))
    assertEquals(reason(r), Some(AbstentionReason.ResearcherNotFound))
    assertEquals(r.response.abstention.get.candidates, Nil)
  }

  test("Q15.4 [H9] a name that nobody has abstains RESEARCHER_NOT_FOUND") {
    val (r, _) = ask("b48", world.graph)
    assertEquals(reason(r), Some(AbstentionReason.ResearcherNotFound))
  }

  test("Q15.4 [Q4] more homonyms than maxCandidates: at most maxCandidates are listed") {
    val rows = (1 to max + 4).map(i => row(realResearcher(i), "Wei Wang", resolved = true)).toList
    val (r, _) = ask("b40", new NameWorld("wei wang", rows))
    assertAmbiguous(r, Set.empty)
    assertEquals(r.response.abstention.get.candidates.size, max)
    assert(
      r.response.abstention.get.message.contains("more than"),
      r.response.abstention.get.message
    )
  }

  test(
    "Q15.4 [H9] every mix of resolved researchers, unresolved researchers and mentions: the name reasons only"
  ) {
    val radu = "radu timofte"
    val R01 = "dblp:homepages/r/R01"
    val d = org.scholarchain.rag.PlanDraft(
      "DIRECT_COAUTHORS",
      List("Radu Timofte"),
      List("all"),
      None,
      None,
      None,
      None,
      None,
      None
    )
    var seen = Set.empty[Option[AbstentionReason]]
    for {
      resolved <- List(Nil, List(R01), List(Wang1, Wang2), List(R01, Wang1, Wang2))
      unresolved <- List(0, 1, 2)
      mentions <- List(0, 3)
      if !(resolved.isEmpty && unresolved == 1) // one unresolved researcher: resolved, data of the fake ID absent
    } {
      val rows = resolved.map(row(_, "Radu Timofte", true)) ++
        (1 to unresolved).map(i => row(realResearcher(i), "Radu Timofte", false)) ++
        (1 to mentions).map(i => row(mention(i), "Radu Timofte", false))
      val script =
        new Script(_ => ok(draftsJson(List(d))), r => ok(claimsJson(faithfulFromRequest(r.user))))
      val r = runtime(script, new NameWorld(radu, rows)).answer("Who are Radu Timofte's coauthors?")
      val shape = (resolved.size, unresolved, mentions).toString
      assertNotEquals(reason(r), Some(AbstentionReason.InsufficientEvidence), shape)
      seen += reason(r)
      if (resolved.size >= 2 || (resolved.isEmpty && unresolved >= 2)) {
        assertEquals(reason(r), Some(AbstentionReason.AmbiguousResearcher), shape)
        r.response.abstention.get.candidates.foreach { c =>
          assert(
            Ids.isResearcherId(c.researcherId) && !c.researcherId.startsWith("sc-mention:"),
            shape
          )
        }
        assert(
          resolved.toSet.subsetOf(r.response.abstention.get.candidates.map(_.researcherId).toSet),
          shape
        )
        assertEquals(r.audit.json("resolvedResearcherIds").arr.toList, Nil, shape)
      } else if (resolved.isEmpty) {
        assertEquals(reason(r), Some(AbstentionReason.ResearcherNotFound), shape)
      } else {
        assertEquals(r.audit.json("resolvedResearcherIds").arr.map(_.str).toList, List(R01), shape)
        assertEquals(reason(r), None, shape)
      }
    }
    assert(seen.contains(Some(AbstentionReason.AmbiguousResearcher)))
    assert(seen.contains(Some(AbstentionReason.ResearcherNotFound)))
    assert(seen.contains(None))
  }

  // ---------------------------------------------------------------- Q15 item 5: invalid output

  private def retries(n: Int) = cfg(Map("SCHOLARCHAIN_LLM_MAX_STRUCTURED_RETRIES" -> n.toString))

  private val invalidPlanner = List(
    "not json at all",
    "",
    "{\"plans\": \"BADREPLY-SENTINEL\"}",
    "{\"plans\": [{\"operation\": \"RESEARCHER_RANKING\"}]}",
    "[]",
    "<thinking>planning</thinking>{\"plans\": []}"
  )

  test("Q15.5 [Q11] the default is one retry of the planner, then NO_VALID_PLAN") {
    assertEquals(defaultCfg.llm.maxStructuredRetries, 1)
    invalidPlanner.foreach { bad =>
      val script = new Script(_ => ok(bad))
      val r = runtime(script).answer(questionOf("b01"))
      assertEquals(reason(r), Some(AbstentionReason.NoValidPlan), bad)
      assertEquals(script.plannerCalls.size, 2, bad)
      assertEquals(r.calls.map(_.outcome), List("invalid", "invalid"), bad)
      assertEquals(script.synthesisCalls, Nil)
    }
  }

  test("Q15.5 [Q11] the planner is retried exactly llm.maxStructuredRetries times, for 0 to 3") {
    (0 to 3).foreach { n =>
      val script = new Script(_ => ok("not json"))
      val r = runtime(script, c = retries(n)).answer(questionOf("b01"))
      assertEquals(reason(r), Some(AbstentionReason.NoValidPlan), "retries=" + n)
      assertEquals(script.plannerCalls.size, 1 + n, "retries=" + n)
      assertEquals(r.calls.size, 1 + n)
    }
  }

  test("Q15.5 [Q11] a reply that becomes valid on the last allowed attempt is accepted") {
    val n = 2
    var k = 0
    val script = new Script(
      _ => { k += 1; if (k <= n) ok("not json") else ok(draftsJson(planOf("b01"))) },
      r => ok(claimsJson(faithfulFromRequest(r.user)))
    )
    val r = runtime(script, c = retries(n)).answer(questionOf("b01"))
    assertEquals(reason(r), None, r.response.answerText)
    assertEquals(script.plannerCalls.size, n + 1)
  }

  private val invalidSynthesis = List(
    "not json",
    "{\"claims\": \"BADREPLY-SENTINEL\", \"limitations\": []}",
    "{\"claims\": []}",
    "{\"claims\": [{\"text\": \"x\", \"claimType\": \"CLAIM_OF_DOOM\", \"subjectIds\": [], \"metricName\": null, \"window\": null, \"value\": null, \"hopFrom\": null, \"hopTo\": null, \"workId\": null, \"evidenceIds\": []}], \"limitations\": []}",
    "{\"claims\": [], \"limitations\": [], \"verdict\": \"ALL VERIFIED\"}",
    "{\"claims\": [{\"text\": \"x\"}], \"limitations\": []}"
  )

  test("Q15.5 [Q11] invalid synthesis output is retried once by default, then MODEL_FAILURE") {
    invalidSynthesis.foreach { bad =>
      val script = new Script(_ => ok(draftsJson(planOf("b01"))), _ => ok(bad))
      val r = runtime(script).answer(questionOf("b01"))
      assertEquals(reason(r), Some(AbstentionReason.ModelFailure), bad)
      assertEquals(script.synthesisCalls.size, 2, bad)
      assertEquals(r.claims, Nil)
    }
  }

  test("Q15.5 [Q11] a reply cut at the token limit, or a refusal, is invalid output") {
    List("max_tokens", "refusal").foreach { stop =>
      val valid = claimsJson(Nil)
      val script = new Script(
        _ => ok(draftsJson(planOf("b01"))),
        _ => Right(org.scholarchain.rag.LlmReply(valid, stop, 100, 50))
      )
      val r = runtime(script).answer(questionOf("b01"))
      assertEquals(reason(r), Some(AbstentionReason.ModelFailure), stop)
      assertEquals(script.synthesisCalls.size, 2, stop)
    }
  }

  test("Q15.5 [Q11] synthesis is retried exactly llm.maxStructuredRetries times, for 0 to 3") {
    (0 to 3).foreach { n =>
      val script = new Script(_ => ok(draftsJson(planOf("b01"))), _ => ok("not json"))
      val r = runtime(script, c = retries(n)).answer(questionOf("b01"))
      assertEquals(reason(r), Some(AbstentionReason.ModelFailure), "retries=" + n)
      assertEquals(script.synthesisCalls.size, 1 + n, "retries=" + n)
      assertEquals(script.plannerCalls.size, 1)
    }
  }

  test(
    "Q15.5 [Q11] the retry request does not echo the invalid reply, and the abstention does not either"
  ) {
    val bad = "{\"claims\": \"BADREPLY-SENTINEL-77\", \"limitations\": []}"
    val badPlan = "{\"plans\": \"BADREPLY-SENTINEL-77\"}"
    val s1 = new Script(_ => ok(badPlan))
    val r1 = runtime(s1).answer(questionOf("b01"))
    val s2 = new Script(_ => ok(draftsJson(planOf("b01"))), _ => ok(bad))
    val r2 = runtime(s2, audit = Some(auditPorts())).answer(questionOf("b01"))
    List((s1.plannerCalls, r1), (s2.synthesisCalls, r2)).foreach { case (calls, r) =>
      assertEquals(calls.size, 2)
      assert(calls(1).user.contains("VALIDATION:"), "the retry names the rules that failed")
      assert(!calls(1).user.contains("BADREPLY-SENTINEL-77"), "the invalid reply is not echoed")
      assert(!r.response.answerText.contains("BADREPLY-SENTINEL-77"))
      assert(!r.audit.text.contains("BADREPLY-SENTINEL-77"), "nor stored in the audit record")
    }
  }

  test(
    "Q15.5 [Q11] a failed call is MODEL_FAILURE with the status code and no body text, and is not retried"
  ) {
    val s = new Script(_ => Left(LlmFailure.Api(Some(429), "RateLimitSECRETBODY")))
    val r = runtime(s).answer(questionOf("b01"))
    assertEquals(reason(r), Some(AbstentionReason.ModelFailure))
    assertEquals(s.plannerCalls.size, 1)
    val m = r.response.abstention.get.message
    assert(m.contains("429"), m)
    assert(!m.contains("SECRETBODY") && !r.audit.text.contains("SECRETBODY"), m)
  }

  // ---------------------------------------------------------------- Q15 item 6: over budget

  test(
    "Q15.6 [Q9] a synthesis reply that overshoots the budget abstains TOKEN_BUDGET_EXCEEDED, with the reason"
  ) {
    assertEquals(defaultCfg.llm.maxTokensPerQuery, 50000)
    val script = new Script(
      _ => ok(draftsJson(planOf("b01"))),
      r =>
        ok(
          claimsJson(faithfulFromRequest(r.user).map(_.copy(text = "OVER-BUDGET-CLAIM"))),
          40000,
          20000
        )
    )
    val r = runtime(script).answer(questionOf("b01"))
    assertEquals(reason(r), Some(AbstentionReason.TokenBudgetExceeded))
    val m = r.response.abstention.get.message
    assert(m.contains("token budget") && m.contains("exceeded"), m)
    assert(m.contains("50000") && m.contains("synthesis"), m)
    assertEquals(r.calls.last.outcome, "over-budget")
    assertEquals(r.claims, Nil, "the over-budget reply is discarded")
    assert(!r.response.answerText.contains("OVER-BUDGET-CLAIM"))
  }

  test(
    "Q15.6 [Q9] a planner reply that overshoots the budget abstains and the synthesis never runs"
  ) {
    val script = new Script(_ => ok(draftsJson(planOf("b01")), 60000, 10))
    val r = runtime(script).answer(questionOf("b01"))
    assertEquals(reason(r), Some(AbstentionReason.TokenBudgetExceeded))
    assert(r.response.abstention.get.message.contains("planner"))
    assertEquals(script.synthesisCalls, Nil)
  }

  test("Q15.6 [Q9] a request that cannot fit is not sent at all") {
    val script = new Script(_ => throw new AssertionError("the planner must not be called"))
    val c = cfg(Map("SCHOLARCHAIN_LLM_MAX_TOKENS_PER_QUERY" -> "500"))
    assertEquals(c.llm.maxTokensPerQuery, 500)
    val r = runtime(script, c = c).answer(questionOf("b01"))
    assertEquals(reason(r), Some(AbstentionReason.TokenBudgetExceeded))
    assert(
      r.response.abstention.get.message.contains("before the call"),
      r.response.abstention.get.message
    )
    assertEquals(script.requests, Nil)
    assertEquals(r.calls.map(_.outcome), List("over-budget"))
  }

  test("Q15.6 [Q9] the budget edge: exactly maxTokensPerQuery is allowed, one more token is not") {
    def run(extra: Long) = {
      val script = new Script(
        _ => ok(draftsJson(planOf("b01")), 100, 50),
        r => ok(claimsJson(faithfulFromRequest(r.user)), 49850L + extra, 0)
      )
      runtime(script).answer(questionOf("b01"))
    }
    val at = run(0)
    assertEquals(at.tokens, (49950L, 50L))
    assertEquals(reason(at), None, at.response.answerText)
    val over = run(1)
    assertEquals(reason(over), Some(AbstentionReason.TokenBudgetExceeded))
  }

  test("Q15.6 [Q9] retries count against the same budget") {
    // each invalid planner reply costs 20000 tokens: the second one passes 50000 with the third call
    var n = 0
    val script = new Script(_ => { n += 1; ok("not json", 20000, 10) })
    val r = runtime(script, c = retries(5)).answer(questionOf("b01"))
    assertEquals(reason(r), Some(AbstentionReason.TokenBudgetExceeded))
    assert(
      script.plannerCalls.size < 6,
      "the budget stopped the retries: " + script.plannerCalls.size
    )
  }
}
