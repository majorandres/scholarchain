package org.scholarchain.tests

import java.nio.file.Files

import org.scholarchain.core.*
import org.scholarchain.entityresolution.adjudication.*
import org.scholarchain.tests.ErFx.*

/** Requirements E9 (the LLM answer is validated, an abstention or an invalid answer stays
  * UNRESOLVED, no field may be fabricated) and E10 (the cache key has four parts and a hit makes no
  * call), phase 05 Part B1 items 2 to 4. The client is a scripted fake: no network, no key.
  *
  * The path under test is the real one: Adjudicator writes the cache file, then `Resolver.run`
  * reads that file and applies it, so the outcome is checked on the resolver's decisions and
  * assignments.
  */
class ErAdjudicationSpec extends munit.FunSuite {

  private val l = mention("adj-l", "Eve Kim", List("openalex:A1"))
  private val r = mention(
    "W9001",
    "Eve Kim",
    List("openalex:A2"),
    src = SourceType.OpenAlex,
    snap = OpenAlex,
    work = Some("openalex:W9001")
  )
  private val cand = candidate(l.id, r.id, "rk1|0|kim|e", bandResearcher())
  private val chain = writeChain(tempDir("er-int-adj"), List(l, r), candidates = List(cand))
  private val item = prepared(chain, cand)

  /** Adjudicates the pair with one scripted reply and returns the report, the cache path and the
    * resolver's view of the pair.
    */
  private def adjudicateAndResolve(text: String, stop: String = "end_turn") = {
    val path = tempDir("er-int-adj-cache").resolve("adjudications-v2.jsonl")
    val cache = new AdjudicationCache(path)
    val client = new CountingClient(List(reply(text, stop)))
    val rep = new Adjudicator(client, cache, adjConfig(s2), prompt).run(List(item))
    val res = resolve(chain, v2, s2, Some(path))
    (rep, cache, client, res)
  }

  // ----- E9: abstention and valid answers --------------------------------------------------------

  test("the pair is in the unresolved band without a cache (control for the tests below)") {
    val d = resolve(chain, v2, s2).of(cand)
    assertEquals(d.outcome, MatchOutcome.Unresolved)
    assert(d.reasons.contains("in_unresolved_band"), d.reasons.toString)
  }

  test("E9: an LLM abstention stays UNRESOLVED and nothing is merged") {
    val (rep, cache, _, res) = adjudicateAndResolve(GoodAccept.replace("accept", "abstain"))
    assertEquals((rep.calls, rep.abstain, rep.accept, rep.reject), (1, 1, 0, 0))
    assertEquals(cache.entries.head.decision, "abstain")
    assertEquals(cache.entries.head.status, CacheEntry.Ok)
    val d = res.of(cand)
    assertEquals(d.outcome, MatchOutcome.Unresolved)
    assert(d.reasons.contains("llm:abstain"), d.reasons.toString)
    assertEquals(d.chosenId, None)
    val a = res.assignments
    assertNotEquals(a(l.id).canonicalId, a(r.id).canonicalId)
    assertEquals(a(l.id).matchPath, MatchPath.Singleton)
    assertEquals(a(l.id).clusterSize, 1)
    assert(res.unresolved.exists(_.decisionId == d.decisionId))
  }

  test("E9 control: a valid accept is ACCEPTED on the LLM path with one of the two endpoints") {
    val (_, _, _, res) = adjudicateAndResolve(GoodAccept)
    val d = res.of(cand)
    assertEquals(d.outcome, MatchOutcome.Accepted)
    assert(d.adjudicated)
    assert(d.reasons.contains("path:" + MatchPath.LlmAdjudicated.wire), d.reasons.toString)
    assert(d.chosenId.exists(c => c == cand.leftId || c == cand.rightId))
    val a = res.assignments
    assertEquals(a(l.id).canonicalId, a(r.id).canonicalId)
    assertEquals(a(l.id).matchPath, MatchPath.LlmAdjudicated)
  }

  test("E9 control: a valid reject is REJECTED and the mentions stay apart") {
    val (_, _, _, res) = adjudicateAndResolve(GoodAccept.replace("accept", "reject"))
    val d = res.of(cand)
    assertEquals(d.outcome, MatchOutcome.Rejected)
    val a = res.assignments
    assertNotEquals(a(l.id).canonicalId, a(r.id).canonicalId)
  }

  // ----- E9: invalid responses -------------------------------------------------------------------

  private final case class Bad(name: String, text: String, stop: String, code: String)

  private val fakeMentionId = "sc-mention:v1:" + ("9" * 64)

  // every one of these says "accept": a validator that let it through would merge the pair
  private val bad = List(
    Bad("not JSON, prose", "I think they are the same person: accept", "end_turn", "not_json"),
    Bad(
      "a fabricated cited field",
      GoodAccept.replace("left.name", "left.ssn"),
      "end_turn",
      "cited_field_not_in_input"
    ),
    Bad(
      "an uncited field: the identifier feature is hidden from the input",
      GoodAccept.replace("left.name", "features.id_orcid_agree"),
      "end_turn",
      "cited_field_not_in_input"
    ),
    Bad(
      "empty citedFields (nothing cited)",
      GoodAccept.replace(""""left.name","right.name","features.coauthor_jaccard"""", ""),
      "end_turn",
      "schema"
    ),
    Bad(
      "no citedFields key",
      """{"decision":"accept","confidence":0.8,"reasonCodes":["NAME_COMPATIBLE"]}""",
      "end_turn",
      "schema"
    ),
    Bad(
      "a fabricated reason code",
      GoodAccept.replace("NAME_COMPATIBLE", "TRUST_ME"),
      "end_turn",
      "schema"
    ),
    Bad("confidence outside [0, 1]", GoodAccept.replace("0.8", "7"), "end_turn", "schema"),
    Bad("a decision outside the enum", GoodAccept.replace("accept", "merge"), "end_turn", "schema"),
    Bad(
      "a fabricated ID field naming an entity",
      GoodAccept.dropRight(1) + s""","chosenId":"$fakeMentionId"}""",
      "end_turn",
      "id_like_value"
    ),
    Bad(
      "a fabricated extra field, no ID",
      GoodAccept.dropRight(1) + ""","rationale":"trust me"}""",
      "end_turn",
      "schema"
    ),
    Bad(
      "an ID-like ORCID inside a cited field",
      GoodAccept.replace("left.name", "orcid:0000-0002-1825-0097"),
      "end_turn",
      "id_like_value"
    ),
    Bad("a refusal, with parseable text", GoodAccept, "refusal", "refusal"),
    Bad("a max_tokens stop, with parseable text", GoodAccept, "max_tokens", "max_tokens")
  )

  bad.foreach { b =>
    test(
      "E9: invalid response is recorded as ABSTAIN invalid_response and stays UNRESOLVED: " + b.name
    ) {
      val (rep, cache, _, res) = adjudicateAndResolve(b.text, b.stop)
      val e = cache.entries.head
      assertEquals(e.status, CacheEntry.InvalidResponse)
      assertEquals(e.decision, "abstain")
      assert(e.detail.startsWith(b.code), "detail was: " + e.detail)
      assertEquals((rep.accept, rep.reject, rep.abstain), (0, 0, 1))
      assertEquals(rep.invalid.get(b.code), Some(1))
      val d = res.of(cand)
      assertEquals(d.outcome, MatchOutcome.Unresolved)
      assert(d.reasons.contains("llm:invalid_response"), d.reasons.toString)
      assertEquals(d.chosenId, None)
      assertEquals(res.counter("adjudication.applied.invalid_response"), 1L)
      val a = res.assignments
      assertNotEquals(a(l.id).canonicalId, a(r.id).canonicalId)
      assertNotEquals(a(l.id).matchPath, MatchPath.LlmAdjudicated)
    }
  }

  test("E9: an invalid cache entry is never cited as evidence: the cached input holds no ID") {
    val (_, cache, client, _) = adjudicateAndResolve(GoodAccept)
    val e = cache.entries.head
    assert(!DecisionSchema.idLike(e.input), "the model input must carry no identifier: " + e.input)
    assertEquals(client.requests.head.user, e.input)
    assert(
      !client.requests.head.user.contains("openalex:A"),
      "the OpenAlex author IDs are not sent"
    )
  }

  test("E9: a cache entry whose key does not match the pair's current input is not applied") {
    // The cache file is data. The resolver recomputes the key from the current input, so an entry
    // for this candidate ID that was made for another input cannot decide the pair.
    val (_, cache, _, _) = adjudicateAndResolve(GoodAccept)
    val e = cache.entries.head
    val wrong = e.copy(key = CacheKey.of("other input", e.promptVersion, e.model, e.policyVersion))
    val path = tempDir("er-int-forged").resolve("c.jsonl")
    Files.writeString(path, upickle.default.write(wrong) + "\n")
    val res = resolve(chain, v2, s2, Some(path))
    assertEquals(res.of(cand).outcome, MatchOutcome.Unresolved)
    assertEquals(res.counter("adjudication.stale_cache_entry"), 1L)
  }

  // ----- E10: the cache key and cache hits -------------------------------------------------------

  test("E10: the key changes when any one of its four parts changes") {
    val base = CacheKey.of(item.input.canonical, "prompt-v1", "claude-haiku-5-5", "er-policy-v2")
    assertEquals(
      base,
      CacheKey.of(item.input.canonical, "prompt-v1", "claude-haiku-5-5", "er-policy-v2")
    )
    val variants = List(
      "input" -> CacheKey
        .of(item.input.canonical + " ", "prompt-v1", "claude-haiku-5-5", "er-policy-v2"),
      "prompt version" -> CacheKey
        .of(item.input.canonical, "prompt-v2", "claude-haiku-5-5", "er-policy-v2"),
      "model ID" -> CacheKey
        .of(item.input.canonical, "prompt-v1", "claude-sonnet-5-5", "er-policy-v2"),
      "policy version" -> CacheKey.of(
        item.input.canonical,
        "prompt-v1",
        "claude-haiku-5-5",
        "er-policy-v3"
      )
    )
    variants.foreach { case (part, k) => assertNotEquals(k, base, part) }
    assertEquals(variants.map(_._2).distinct.size, 4, "the four changes give four different keys")
    // a part cannot be moved across a separator
    assertNotEquals(CacheKey.of("a", "bc", "m", "p"), CacheKey.of("ab", "c", "m", "p"))
    assertNotEquals(CacheKey.of("a", "b", "mc", "p"), CacheKey.of("a", "b", "m", "cp"))
  }

  test("E10: a cache hit makes no client call; one changed part makes exactly one new call") {
    val path = tempDir("er-int-key").resolve("adjudications-v2.jsonl")
    val cache = new AdjudicationCache(path)
    val client = new CountingClient(List(reply(GoodAccept)))
    val base = adjConfig(s2)
    def run(cfg: AdjConfig, it: Prepared = item) =
      new Adjudicator(client, cache, cfg, prompt).run(List(it))

    run(base)
    assertEquals(client.calls, 1)

    // identical run: a hit
    val hit = run(base)
    assertEquals((hit.cacheHits, hit.calls, client.calls), (1, 0, 1))

    // a fresh process reading the same file also hits
    val reloaded = new AdjudicationCache(path)
    val client2 = new CountingClient(List(reply(GoodAccept)))
    val hit2 = new Adjudicator(client2, reloaded, base, prompt).run(List(item))
    assertEquals((hit2.cacheHits, client2.calls), (1, 0))

    // each of the four parts, changed alone, misses and calls once
    var expected = 1
    def expectOneMore(name: String)(rep: AdjReport): Unit = {
      expected += 1
      assertEquals((rep.cacheHits, rep.calls), (0, 1), name)
      assertEquals(client.calls, expected, name)
    }
    expectOneMore("model ID")(run(base.copy(model = "claude-other-model")))
    expectOneMore("prompt version")(run(base.copy(promptVersion = "prompt-v9")))
    expectOneMore("policy version")(run(base.copy(policyVersion = "er-policy-v9")))
    val changedInput = prepared(
      chain,
      candidate(l.id, r.id, "rk1|0|kim|e", bandResearcher() ++ Map("f1.coauthor_jaccard" -> 0.2))
    )
    assertNotEquals(changedInput.input.canonical, item.input.canonical)
    expectOneMore("canonical input")(run(base, changedInput))
    assertEquals(cache.size, 5)

    // and each of those is now itself a hit
    val before = client.calls
    run(base.copy(model = "claude-other-model"))
    run(base.copy(promptVersion = "prompt-v9"))
    run(base.copy(policyVersion = "er-policy-v9"))
    run(base, changedInput)
    assertEquals(client.calls, before)
  }

  test("E10: the resolver applies a cached answer only when all four key parts still match") {
    val path = tempDir("er-int-stale").resolve("adjudications-v2.jsonl")
    new Adjudicator(
      new CountingClient(List(reply(GoodAccept))),
      new AdjudicationCache(path),
      adjConfig(s2),
      prompt
    )
      .run(List(item))

    // matching: applied
    val ok = resolve(chain, v2, s2, Some(path))
    assertEquals(ok.of(cand).outcome, MatchOutcome.Accepted)
    assertEquals(ok.counter("adjudication.stale_cache_entry"), 0L)

    def stale(name: String, res: Resolved): Unit = {
      assertEquals(res.of(cand).outcome, MatchOutcome.Unresolved, name)
      assert(!res.of(cand).adjudicated, name)
      assertEquals(res.counter("adjudication.stale_cache_entry"), 1L, name)
    }
    stale(
      "model ID",
      resolve(chain, v2, s2.copy(adjudicationModel = "claude-other-model"), Some(path))
    )
    stale("prompt version", resolve(chain, v2, s2.copy(promptVersion = "prompt-v9"), Some(path)))
    stale(
      "policy version",
      resolve(
        chain,
        v2.copy(policyVersion = "er-policy-v2b"),
        s2.copy(policyVersion = "er-policy-v2b"),
        Some(path)
      )
    )
    // input: the same candidate ID carries different feature values now
    val changedCand =
      candidate(l.id, r.id, "rk1|0|kim|e", bandResearcher() ++ Map("f1.coauthor_jaccard" -> 0.2))
    assertEquals(changedCand.candidateId, cand.candidateId)
    val chain2 =
      writeChain(tempDir("er-int-stale-chain"), List(l, r), candidates = List(changedCand))
    stale("canonical input", resolve(chain2, v2, s2, Some(path)))
  }
}
