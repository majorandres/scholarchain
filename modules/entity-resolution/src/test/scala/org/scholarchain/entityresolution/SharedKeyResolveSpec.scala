package org.scholarchain.entityresolution

import java.nio.file.Path

import org.scholarchain.core._
import org.scholarchain.entityresolution.adjudication._
import org.scholarchain.entityresolution.cli.Main
import org.scholarchain.entityresolution.config.ErSettings
import org.scholarchain.entityresolution.io.JsonLines
import org.scholarchain.entityresolution.load.{Details, Tables}
import org.scholarchain.entityresolution.model._
import org.scholarchain.entityresolution.policy.Policy
import org.scholarchain.entityresolution.resolve.{ResolveOptions, ResolveResult, Resolver}

import TestData._

/** Wave 2c (E9, E10): `resolve` computes the cache key of every unresolved-band candidate, not only
  * of the candidates whose endpoints appear in a cache entry, and it uses the same band and the
  * same candidate-to-input path as `adjudicate`.
  */
class SharedKeyResolveSpec extends munit.FunSuite {

  private val policy = Policy.loadResource()
  private val settings = ErSettings
    .fromEnv(Map("SCHOLARCHAIN_ER_POLICY_VERSION" -> "er-policy-v1"))
    .fold(e => fail(e.mkString), identity)

  private val title = "A paper both sources hold"
  private def w(id: String, src: SourceType, snap: String, rec: String) =
    work(id, title, 2020, List(id), src, snap, rec)

  private val wA = w("dblp:conf/a/1", SourceType.Dblp, Dblp, "conf/a/1")
  private val wB = w("openalex:W1", SourceType.OpenAlex, OpenAlex, "W1")
  private val wC = w("dblp:conf/c/3", SourceType.Dblp, Dblp, "conf/c/3")
  private val wD = w("openalex:W2", SourceType.OpenAlex, OpenAlex, "W2")
  private val wE = w("dblp:conf/e/5", SourceType.Dblp, Dblp, "conf/e/5")
  private val wF = w("openalex:W3", SourceType.OpenAlex, OpenAlex, "W3")

  // pair 1 and pair 2: the same names, position, year, coauthors, work title and features, so the
  // same canonical input; pair 3 differs (another name), so it has its own key and no entry
  private val a1 = m(SourceType.Dblp, Dblp, "conf/a/1", 0, "Eve Kim", wA.workId)
  private val b1 = m(SourceType.OpenAlex, OpenAlex, "W1", 0, "Eve Kim", wB.workId)
  private val a2 = m(SourceType.Dblp, Dblp, "conf/c/3", 0, "Eve Kim", wC.workId)
  private val b2 = m(SourceType.OpenAlex, OpenAlex, "W2", 0, "Eve Kim", wD.workId)
  private val a3 = m(SourceType.Dblp, Dblp, "conf/e/5", 0, "Zed Poe", wE.workId)
  private val b3 = m(SourceType.OpenAlex, OpenAlex, "W3", 0, "Zed Poe", wF.workId)
  private val mentions = List(a1, b1, a2, b2, a3, b3)
  private val works = List(wA, wB, wC, wD, wE, wF)

  private val band = feats("f1.coauthor_overlap_count" -> 1.0, "f1.coauthor_jaccard" -> 0.1)
  private val cA = candidate(a1.id, b1.id, "rk1|0|kim|e", band)
  private val cB = candidate(a2.id, b2.id, "rk1|0|kim|e2", band)
  private val cC = candidate(a3.id, b3.id, "rk1|0|poe|z", band)

  private val chain = writeChain(
    tempDir("er-sharedkey-chain"),
    mentions.map(_.record),
    works,
    candidates = List(cA, cB, cC),
    mentionInputs = mentions.map(mm => mentionInput(mm, 2020, None, List("A. Coauthor"))),
    workInputs = works.map(x => workInput(x, List("Eve Kim")))
  )

  private val reject =
    """{"decision":"reject","citedFields":["left.name","right.name"],"confidence":0.8,"reasonCodes":["NAME_COMPATIBLE"]}"""

  /** A cache with one entry, written for candidate A only. */
  private def cacheOfA(): Path = {
    val path = tempDir("er-sharedkey-cache").resolve("c.jsonl")
    val ms = Tables.loadMentions(chain.mentionDirs, new Counters)
    val details = Details.load(chain, Set(cA.leftId, cA.rightId), ms)
    val cfg = AdjConfig(
      settings.adjudicationModel,
      "low",
      settings.promptVersion,
      "er-policy-v1",
      10,
      100000L,
      300,
      None
    )
    val rep = new Adjudicator(
      new FakeClient(List(Right(ClientReply(reject, "end_turn", 400, 40)))),
      new AdjudicationCache(path),
      cfg,
      "p"
    ).run(Prepared.of(details, cA).toList)
    assertEquals(rep.calls, 1)
    path
  }

  private def resolveWith(cache: Path): (Path, ResolveResult) = {
    val out = tempDir("er-sharedkey-out").resolve("run")
    val r = Resolver
      .run(ResolveOptions(chain, out, None, Some(cache)), settings, policy)
      .fold(e => fail(e.mkString), identity)
    (out, r)
  }

  private def decisionOf(out: Path, c: MatchCandidate): MatchDecision =
    List("accepted", "rejected", "unresolved", "conflict")
      .flatMap(d => JsonLines.readAll(out.resolve(d)))
      .map(l => Wire.read[MatchDecision](l).fold(e => fail(e.mkString), identity))
      .find(_.reasons.contains("candidate:" + c.candidateId))
      .getOrElse(fail("no decision for " + c.candidateId))

  test(
    "a candidate with the same canonical input as an entry gets its answer, with no entry of its own"
  ) {
    val cache = cacheOfA()
    // the endpoints of B are in no cache entry
    val entryIds = new AdjudicationCache(cache).entries.flatMap(e => List(e.leftId, e.rightId))
    assert(!entryIds.contains(cB.leftId) && !entryIds.contains(cB.rightId))
    val (out, r) = resolveWith(cache)
    val dA = decisionOf(out, cA)
    val dB = decisionOf(out, cB)
    assertEquals((dA.outcome, dA.adjudicated), (MatchOutcome.Rejected, true))
    assertEquals((dB.outcome, dB.adjudicated), (MatchOutcome.Rejected, true))
    assert(dB.reasons.contains("llm_shared_key_from:" + cA.candidateId), dB.reasons.toString)
    assertEquals(r.counters.get("adjudication.applied_by_shared_key"), 1L)
    assertEquals(r.counters.get("adjudication.details_missing"), 0L)
    // C has another canonical input: no answer, and not stale (it has no entry of its own)
    val dC = decisionOf(out, cC)
    assertEquals((dC.outcome, dC.adjudicated), (MatchOutcome.Unresolved, false))
    assertEquals(r.counters.get("adjudication.stale_cache_entry"), 0L)
  }

  test("the keys that `adjudicate --dry-run` reports as hits are the keys `resolve` applies") {
    val cache = cacheOfA()
    val (_, r) = resolveWith(cache)
    val cfg = AdjConfig(
      settings.adjudicationModel,
      settings.adjudicationEffort,
      settings.promptVersion,
      policy.policyVersion,
      300,
      settings.maxTokensPerRun,
      settings.maxOutputTokens,
      None
    )
    val plan =
      Main.planBand(chain, settings, policy, tempDir("er-sharedkey-q").resolve("none.csv"), 300)
    assertEquals(plan.bandCount, 3L)
    assertEquals(plan.detailsMissing, 0)
    val hits = Main.dryRunHits(plan.items, new AdjudicationCache(cache), cfg)
    assertEquals(hits.keySet, Set(cA.candidateId, cB.candidateId))
    assertEquals(hits.values.toSet, r.appliedKeys)
    assertEquals(r.appliedKeys.size, 1)
    // every hit candidate is decided by the cache in `resolve`, and only those
    val out = r.outDir
    val answered = List(cA, cB, cC).filter(c => decisionOf(out, c).adjudicated).map(_.candidateId)
    assertEquals(answered.toSet, hits.keySet)
  }

  test("a band candidate whose details cannot be loaded is counted, not dropped silently") {
    val counters = new Counters
    val cache = new AdjudicationCache(cacheOfA())
    val applier = new CacheApplier(
      cache,
      Map.empty,
      settings.promptVersion,
      settings.adjudicationModel,
      "er-policy-v1",
      counters
    )
    assertEquals(applier.apply(cB), None)
    assertEquals(counters.get("adjudication.details_missing"), 1L)
    assertEquals(counters.get("adjudication.stale_cache_entry"), 0L)
  }
}
