package org.scholarchain.rag

import org.scholarchain.core.AbstentionReason
import org.scholarchain.storage.{GraphReader, MatchVia, NameCandidate, NameMatch, NameProperty}

/** Phase 9, wave 3R, defect 2: a name that matches one resolved researcher and some unresolved
  * `sc-mention` vertices is not ambiguous. Three tiers: resolved researchers, unresolved real
  * researchers, mention-only vertices. The reader below is the benchmark world with one name key
  * replaced, so `world.json` and `benchmark-v1` stay frozen.
  */
class ResolverMentionSpec extends munit.FunSuite {

  import RT.draft

  private val Key = "radu timofte"
  private val R01 = "dblp:homepages/r/R01"
  private val W1 = "dblp:homepages/w/Wang0001"
  private val W2 = "dblp:homepages/w/Wang0002"

  private def hex(n: Int): String = "%064x".format(n)
  private def mention(i: Int): String = "sc-mention:v1:" + hex(i)
  private def realUnresolved(i: Int): String = "sc-researcher:v1:" + hex(1000 + i)

  private def row(id: String, resolved: Boolean): NameCandidate =
    NameCandidate(
      id,
      "Radu Timofte",
      resolved,
      List(NameMatch(MatchVia.Direct, NameProperty.NameKey, 0, None, Nil))
    )

  /** `resolved` real researchers, `unresolved` real unresolved ones and `mentions` mention-only
    * vertices, all named "radu timofte", in ID order as the graph returns them, cut at `limit`.
    */
  private final class NameWorld(resolved: List[String], unresolved: Int, mentions: Int)
      extends ForwardingReader(RT.world.graph) {
    val calls = scala.collection.mutable.ListBuffer.empty[Int]
    private val all: List[NameCandidate] =
      (resolved.map(row(_, true)) ++ (1 to unresolved).map(i => row(realUnresolved(i), false)) ++
        (1 to mentions).map(i => row(mention(i), false))).sortBy(_.researcherId)
    override def researchersByNameKey(key: String, limit: Int): List[NameCandidate] =
      if (key == Key) { calls += limit; all.take(limit) }
      else inner.researchersByNameKey(key, limit)
  }

  private def resolveOn(
      reader: GraphReader,
      d: PlanDraft = draft("DIRECT_COAUTHORS", List("Radu Timofte"))
  ): Either[AbstentionSpec, ResolvedResearcher] = {
    val p = new PlanValidator(RT.cfg, RT.served).validate(List(d)).toOption.get.head
    try
      Right(new ResearcherResolver(reader, RT.cfg, RT.served).resolve(List(p))(p.plan.planId).head)
    catch { case a: AbstainException => Left(a.spec) }
  }

  test("one resolved researcher plus two unresolved mentions resolves to the researcher") {
    val r = resolveOn(new NameWorld(List(R01), 0, 2))
    assertEquals(r.map(_.researcherId), Right(R01))
  }

  test(
    "one resolved researcher hidden behind a full page of mention vertices is found by a second read"
  ) {
    val max = RT.cfg.rag.limits.maxCandidates
    val world = new NameWorld(List(realUnresolvedResolved), 0, max + 3)
    val r = resolveOn(world)
    assertEquals(r.map(_.researcherId), Right(realUnresolvedResolved))
    assertEquals(
      world.calls.toList,
      List(max + 1, org.scholarchain.storage.CypherTemplates.MaxLimit)
    )
  }

  // a resolved researcher whose ID sorts after every mention ID
  private def realUnresolvedResolved: String = "sc-researcher:v1:" + hex(5000)

  test(
    "two resolved researchers plus mentions abstain AMBIGUOUS_RESEARCHER with exactly two candidates"
  ) {
    val spec = resolveOn(new NameWorld(List(W1, W2), 0, 4)).left.toOption.get
    assertEquals(spec.reason, AbstentionReason.AmbiguousResearcher)
    assertEquals(spec.candidates.map(_.researcherId).sorted, List(W1, W2))
  }

  test("two unresolved real researchers and no resolved one abstain AMBIGUOUS_RESEARCHER") {
    val spec = resolveOn(new NameWorld(Nil, 2, 3)).left.toOption.get
    assertEquals(spec.reason, AbstentionReason.AmbiguousResearcher)
    assertEquals(spec.candidates.size, 2)
    assert(spec.candidates.forall(c => !c.resolved))
  }

  test("one unresolved real researcher plus mentions resolves to it, shown as unresolved") {
    val r = resolveOn(new NameWorld(Nil, 1, 3)).toOption.get
    assertEquals(r.researcherId, realUnresolved(1))
    assert(!r.resolved)
  }

  test("only mention vertices abstain RESEARCHER_NOT_FOUND, and the message says so") {
    val spec = resolveOn(new NameWorld(Nil, 0, 3)).left.toOption.get
    assertEquals(spec.reason, AbstentionReason.ResearcherNotFound)
    assertEquals(spec.candidates, Nil)
    assert(spec.message.contains("unresolved author mention"), spec.message)
    assert(spec.message.contains("3"), spec.message)
  }

  test("no name path ends in INSUFFICIENT_EVIDENCE, whatever mix of vertices matches") {
    val reasons = for {
      resolved <- List(Nil, List(R01), List(W1, W2), List(R01, W1, W2))
      unresolved <- List(0, 1, 2)
      mentions <- List(0, 1, 2, 8, 40)
    } yield {
      val r = resolveOn(new NameWorld(resolved, unresolved, mentions))
      (resolved.size, unresolved, mentions) -> r.left.toOption.map(_.reason)
    }
    reasons.foreach { case (shape, reason) =>
      assertNotEquals(reason, Some(AbstentionReason.InsufficientEvidence), shape.toString)
    }
    // and the abstention reasons that do occur are the two name reasons
    val seen = reasons.flatMap(_._2).toSet
    assertEquals(
      seen,
      Set(AbstentionReason.AmbiguousResearcher, AbstentionReason.ResearcherNotFound)
    )
  }

  test("a graph timeout in the name lookup is still INSUFFICIENT_EVIDENCE") {
    val slow = new ForwardingReader(RT.world.graph) {
      override def researchersByNameKey(key: String, limit: Int): List[NameCandidate] =
        throw new org.scholarchain.storage.GraphTimeout(10000L)
    }
    val spec = resolveOn(slow).left.toOption.get
    assertEquals(spec.reason, AbstentionReason.InsufficientEvidence)
  }

  test("Radu Timofte shape through the whole workflow: an answer, with a limits note") {
    val reader = new NameWorld(List(R01), 0, 2)
    val faithful = new FaithfulModel(RT.questions)
    val plan = draft("DIRECT_COAUTHORS", List("Radu Timofte"))
    val llm = new ScriptedLlm(r =>
      if (r.stage == "planner")
        Scripted
          .reply(ujson.write(ujson.Obj("plans" -> ujson.Arr(PlanDraft.toJson(plan)))), 700, 100)
      else
        Scripted.reply(faithful.claimsJson(faithful.synthesisClaims(r.user), Nil), 2500, 400)
    )
    val r = RT.runtime(llm, reader = reader).answer("Who are Radu Timofte's strongest coauthors?")
    assertEquals(r.response.abstention, None)
    assert(r.response.claims.nonEmpty)
    assert(
      r.response.answerText.contains(
        "2 unresolved author mention(s) with the name \"Radu Timofte\" exist in the graph and are not counted as researchers."
      ),
      r.response.answerText
    )
    assertEquals(r.audit.json("resolvedResearcherIds").arr.toList.map(_.str), List(R01))
    // the audit records how many name matches were not counted
    val nr = r.audit.json("nameResolution").arr.toList
    assertEquals(nr.map(_("researcherId").str), List(R01))
    assertEquals(nr.map(_("unresolvedNameMatches").num.toInt), List(2))
  }

  test("unresolvedNameMatches counts the unresolved and mention-only matches, not the chosen one") {
    assertEquals(resolveOn(new NameWorld(List(R01), 0, 2)).toOption.get.unresolvedNameMatches, 2)
    assertEquals(resolveOn(new NameWorld(List(R01), 1, 3)).toOption.get.unresolvedNameMatches, 4)
    assertEquals(resolveOn(new NameWorld(Nil, 1, 3)).toOption.get.unresolvedNameMatches, 3)
    assertEquals(resolveOn(new NameWorld(List(R01), 0, 0)).toOption.get.unresolvedNameMatches, 0)
    val max = RT.cfg.rag.limits.maxCandidates
    val hidden = resolveOn(new NameWorld(List(realUnresolvedResolved), 0, max + 3)).toOption.get
    assertEquals(hidden.unresolvedNameMatches, max + 3)
  }

  test("a name with only a resolved match has no limits note") {
    val reader = new NameWorld(List(R01), 0, 0)
    val faithful = new FaithfulModel(RT.questions)
    val plan = draft("DIRECT_COAUTHORS", List("Radu Timofte"))
    val llm = new ScriptedLlm(r =>
      if (r.stage == "planner")
        Scripted
          .reply(ujson.write(ujson.Obj("plans" -> ujson.Arr(PlanDraft.toJson(plan)))), 700, 100)
      else
        Scripted.reply(faithful.claimsJson(faithful.synthesisClaims(r.user), Nil), 2500, 400)
    )
    val r = RT.runtime(llm, reader = reader).answer("Who are Radu Timofte's strongest coauthors?")
    assertEquals(r.response.abstention, None)
    assert(!r.response.answerText.contains("unresolved author mention"))
  }
}
