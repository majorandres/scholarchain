package org.scholarchain.entityresolution

import java.nio.file.{Files, Path}

import org.scholarchain.core._
import org.scholarchain.entityresolution.adjudication._
import org.scholarchain.entityresolution.config.ErSettings
import org.scholarchain.entityresolution.io.JsonLines
import org.scholarchain.entityresolution.load.{Details, Tables}
import org.scholarchain.entityresolution.model._
import org.scholarchain.entityresolution.policy.Policy
import org.scholarchain.entityresolution.resolve.{ResolveOptions, ResolveResult, Resolver}

import TestData.World

class ResolveSpec extends munit.FunSuite {

  private val policy = Policy.loadResource()
  private val settings = ErSettings
    .fromEnv(Map("SCHOLARCHAIN_ER_POLICY_VERSION" -> "er-policy-v1"))
    .fold(e => fail(e.mkString), identity)
  private val chain = World.build(TestData.tempDir("er-resolve-chain"))

  private def runTo(dir: Path, adj: Option[Path] = None): ResolveResult =
    Resolver
      .run(ResolveOptions(chain, dir, None, adj), settings, policy)
      .fold(e => fail(e.mkString), identity)

  private lazy val out: Path = TestData.tempDir("er-resolve-out").resolve("run")
  private lazy val result: ResolveResult = runTo(out)

  private def decisions(dir: String, base: Path = out): List[MatchDecision] =
    JsonLines
      .readAll(base.resolve(dir))
      .map(l => Wire.read[MatchDecision](l).fold(e => fail(e.mkString), identity))

  private def assignments(base: Path = out): Map[String, EntityAssignment] =
    JsonLines
      .readAll(base.resolve("assignments"))
      .map(l => Wire.read[EntityAssignment](l).fold(e => fail(e.mkString), identity))
      .map(a => a.entityId -> a)
      .toMap

  private def candidateOf(d: MatchDecision): String =
    d.reasons.find(_.startsWith("candidate:")).map(_.stripPrefix("candidate:")).getOrElse("")

  test("all four outcomes are kept as versioned outputs, with the policy version") {
    result
    val acc = decisions("accepted")
    val rej = decisions("rejected")
    val unr = decisions("unresolved")
    val con = decisions("conflict")
    assertEquals(acc.size, 4)
    assertEquals(rej.size, 1)
    assertEquals(unr.size, 4) // one band candidate and three pairs of the truncated group
    assertEquals(con.size, 4) // id conflict, conflict group, work doi conflict, cluster cannot-link
    (acc ++ rej ++ unr ++ con).foreach { d =>
      assertEquals(d.provenance.policyVersion, "er-policy-v1")
      assert(d.reasons.contains("policy:er-policy-v1"))
    }
    assert(acc.forall(_.outcome == MatchOutcome.Accepted))
    assert(rej.forall(_.outcome == MatchOutcome.Rejected))
    assert(unr.forall(_.outcome == MatchOutcome.Unresolved))
    assert(con.forall(_.outcome == MatchOutcome.Conflict))
  }

  test("chosenId only on ACCEPTED, always one of the two endpoints; decision IDs are unique") {
    result
    val all = List("accepted", "rejected", "unresolved", "conflict").flatMap(decisions(_))
    all.foreach { d =>
      if (d.outcome == MatchOutcome.Accepted)
        assert(d.chosenId.exists(c => c == d.leftId || c == d.rightId))
      else assertEquals(d.chosenId, None)
    }
    assertEquals(all.map(_.decisionId).distinct.size, all.size)
  }

  test(
    "a conflict is never merged: nothing in a conflict group or with disagreeing IDs is accepted"
  ) {
    result
    val acceptedPairs = decisions("accepted").map(d => (d.leftId, d.rightId)).toSet
    assert(!acceptedPairs.contains((World.dm7.id, World.dm8.id)))
    val a = assignments()
    assertNotEquals(a(World.dm7.id).canonicalId, a(World.dm8.id).canonicalId)
    assertNotEquals(a(World.dm4.id).canonicalId, a(World.om5.id).canonicalId)
    // the two works with different DOIs stay apart
    assertNotEquals(a(World.wD3.workId).canonicalId, a(World.wO3.workId).canonicalId)
    val conflictReasons = decisions("conflict").flatMap(_.reasons)
    assert(conflictReasons.exists(_.startsWith("id_conflict:orcid")))
    assert(conflictReasons.exists(_.startsWith("exact_group_conflict:orcid")))
    assert(conflictReasons.exists(_.startsWith("cluster_cannot_link:two_dblp_homepages")))
  }

  test(
    "an accepted pair that breaks a cannot-link becomes a CONFLICT and its homepages stay apart"
  ) {
    result
    val a = assignments()
    assertEquals(a(World.dm1.id).canonicalId, World.homeJS)
    assertEquals(a(World.dm9.id).canonicalId, World.homeJS2)
    assertEquals(result.counters.get("cluster.demoted.two_dblp_homepages"), 1L)
    val accepted = decisions("accepted").map(d => (d.leftId, d.rightId)).toSet
    val pair =
      if (ByteOrder.compare(World.dm1.id, World.dm9.id) < 0) (World.dm1.id, World.dm9.id)
      else (World.dm9.id, World.dm1.id)
    assert(!accepted.contains(pair))
    assert(decisions("conflict").exists(d => (d.leftId, d.rightId) == pair))
  }

  test("every mention and every work gets one assignment record") {
    result
    val a = assignments()
    assertEquals(a.size, World.allMentions.size + World.allWorks.size)
    World.allMentions.foreach(m => assert(a.contains(m.id), m.id))
    World.allWorks.foreach(w => assert(a.contains(w.workId), w.workId))
    a.values.foreach { x =>
      assertEquals(x.policyVersion, "er-policy-v1")
      assertEquals(x.provenance.policyVersion, "er-policy-v1")
      assert(x.clusterSize >= 1)
    }
  }

  test(
    "researcher assignments: exact, deterministic, probabilistic and singleton paths and the canonical order"
  ) {
    result
    val a = assignments()
    // dm1 is exact-linked to a dblp person; cm1 joins it by path 2
    assertEquals(
      (a(World.dm1.id).canonicalId, a(World.dm1.id).matchPath),
      (World.homeJS, MatchPath.ExactId)
    )
    assertEquals(
      (a(World.cm1.id).canonicalId, a(World.cm1.id).matchPath),
      (World.homeJS, MatchPath.DeterministicBibliographic)
    )
    assertEquals(a(World.dm1.id).clusterSize, 2)
    // dm2 and om2 are linked by path 2; the OpenAlex author ID names the cluster
    assertEquals(a(World.dm2.id).canonicalId, "openalex:A2")
    assertEquals(a(World.om2.id).canonicalId, "openalex:A2")
    assertEquals(a(World.dm2.id).matchPath, MatchPath.DeterministicBibliographic)
    // path 3
    assertEquals(a(World.dm4.id).canonicalId, "openalex:A4")
    assertEquals(a(World.dm4.id).matchPath, MatchPath.Probabilistic)
    assertEquals(a(World.dm4.id).decisionIds.size, 1)
    // rejected pair: both stay singletons; the one without an identifier gets a hashed ID
    assertEquals(a(World.dm5.id).matchPath, MatchPath.Singleton)
    assertEquals(
      a(World.dm5.id).canonicalId,
      StableIds.researcherIdFromIdentity("er-policy-v1", List(World.dm5.id))
    )
    assertEquals(a(World.om5.id).canonicalId, "openalex:A5")
    assert(a.values.forall(x => x.matchPath != MatchPath.Singleton || x.clusterSize == 1))
  }

  test("work assignments: DOI first, then the DBLP key") {
    result
    val a = assignments()
    List(World.wD1, World.wC1, World.wO1).foreach { w =>
      assertEquals(a(w.workId).canonicalId, "doi:10.1000/deep")
      assertEquals(a(w.workId).matchPath, MatchPath.ExactId)
      assertEquals(a(w.workId).clusterSize, 3)
    }
    assertEquals(a(World.wD2.workId).canonicalId, "dblp:conf/y/Lee21")
    assertEquals(a(World.wO2.workId).canonicalId, "dblp:conf/y/Lee21")
    assertEquals(a(World.wD2.workId).matchPath, MatchPath.Probabilistic)
    assertEquals(a(World.wD3.workId).canonicalId, "doi:10.1000/k1")
    assertEquals(a(World.wD3.workId).matchPath, MatchPath.Singleton)
  }

  test("members of a truncated exact group are unresolved, not exact, and counted apart") {
    result
    val a = assignments()
    List(World.tm1, World.tm2, World.tm3).foreach { t =>
      assertEquals(a(t.id).matchPath, MatchPath.Singleton)
      assertEquals(a(t.id).clusterSize, 1)
      assert(a(t.id).reasons.contains("exact_group_truncated:dblpname:Wei Wang"), t.id)
    }
    assertEquals(result.counters.get("unresolved.truncated_group_members.dblpname"), 3L)
    val groupDecisions =
      decisions("unresolved").filter(_.reasons.contains("group:dblpname:Wei Wang"))
    assertEquals(groupDecisions.size, 3)
    assert(groupDecisions.forall(_.outcome == MatchOutcome.Unresolved))
  }

  test("never-compared entities are listed with their reason and are not linked") {
    result
    val a = assignments()
    assertEquals(a(World.over.id).matchPath, MatchPath.OversizeBlockNotCompared)
    assertEquals(a(World.nokey.id).matchPath, MatchPath.MissingBlockingKey)
    val never = JsonLines
      .readAll(out.resolve("never-compared"))
      .map(l => Wire.read[EntityAssignment](l).fold(e => fail(e.mkString), identity))
    assertEquals(never.map(_.entityId).toSet, Set(World.over.id, World.nokey.id))
    assert(never.forall(x => x.matchPath.neverCompared && x.decisionIds.isEmpty))
    assertEquals(result.counters.get("never_compared.oversize_block_not_compared"), 1L)
    assertEquals(result.counters.get("never_compared.missing_blocking_key"), 1L)
  }

  test("summary.json holds counts per path and outcome, the unresolved rate and the histogram") {
    result
    val s = ujson.read(Files.readString(out.resolve("summary.json")))
    assertEquals(s("policyVersion").str, "er-policy-v1")
    assertEquals(s("acceptThreshold").num, 0.9)
    assertEquals(
      // counted when decided: the score accepts (dm4, om4) and (dm1, dm9); clustering later turns
      // the second into a CONFLICT
      s("decisionsByKindPathOutcome")("researcher")("probabilistic")("ACCEPTED").num.toInt,
      2
    )
    assertEquals(
      s("decisionsByKindPathOutcome")("researcher")("deterministic_bibliographic")(
        "ACCEPTED"
      ).num.toInt,
      2
    )
    assertEquals(s("decisionsByKindPathOutcome")("work")("probabilistic")("ACCEPTED").num.toInt, 1)
    assert(s("unresolvedRate")("researcher")("rate").num > 0.0)
    assert(s("clusterSizeHistogram")("researcher").obj.nonEmpty)
    assertEquals(s("neverComparedEntities").num.toInt, 2)
    assertEquals(s("entities").num.toInt, World.allMentions.size + World.allWorks.size)
  }

  test("the same input gives the same output") {
    result
    val second = TestData.tempDir("er-resolve-out2").resolve("run")
    runTo(second)
    List("accepted", "rejected", "unresolved", "conflict", "assignments", "never-compared")
      .foreach { d =>
        assertEquals(
          JsonLines.readAll(second.resolve(d)).sorted,
          JsonLines.readAll(out.resolve(d)).sorted,
          d
        )
      }
  }

  test("an output directory that has content is never overwritten") {
    result
    val again = Resolver.run(ResolveOptions(chain, out, None, None), settings, policy)
    assert(again.isLeft)
  }

  test(
    "a valid cached adjudication decides an unresolved pair; abstain and invalid stay unresolved"
  ) {
    val band = World.candidates(4) // dm6 / om6, in the unresolved band
    val mentions = Tables.loadMentions(chain.mentionDirs, new Counters)
    val details = Details.load(chain, Set(band.leftId, band.rightId), mentions)
    val input = AdjInput.build(
      PairKind.Researcher,
      details(band.leftId),
      details(band.rightId),
      band.features
    )
    def runWith(reply: ClientReply): (Path, Path) = {
      val cachePath = TestData.tempDir("er-adj-cache").resolve("c.jsonl")
      val cache = new AdjudicationCache(cachePath)
      val cfg =
        AdjConfig("claude-haiku-5-5", "low", "prompt-v1", "er-policy-v1", 10, 100000L, 300, None)
      val fake = new FakeClient(List(Right(reply)))
      new Adjudicator(fake, cache, cfg, PromptFile.load("prompt-v1"))
        .run(List(Prepared(band, PairKind.Researcher, input)))
      (cachePath, TestData.tempDir("er-adj-out").resolve("run"))
    }
    def stateOf(reply: ClientReply): (MatchDecision, EntityAssignment) = {
      val (cachePath, o) = runWith(reply)
      runTo(o, Some(cachePath))
      val all = List("accepted", "rejected", "unresolved", "conflict").flatMap(decisions(_, o))
      val d = all.find(candidateOf(_) == band.candidateId).get
      (d, assignments(o)(World.dm6.id))
    }
    val ok =
      """{"decision":"accept","citedFields":["left.name","right.name"],"confidence":0.8,"reasonCodes":["NAME_COMPATIBLE"]}"""
    val (da, aa) = stateOf(ClientReply(ok, "end_turn", 400, 40))
    assertEquals(da.outcome, MatchOutcome.Accepted)
    assert(da.adjudicated)
    assert(da.reasons.contains("path:llm_adjudicated"))
    assert(da.chosenId.exists(c => c == band.leftId || c == band.rightId))
    assertEquals(aa.matchPath, MatchPath.LlmAdjudicated)
    val rej = ok.replace("accept", "reject")
    val (dr, ar) = stateOf(ClientReply(rej, "end_turn", 400, 40))
    assertEquals((dr.outcome, ar.matchPath), (MatchOutcome.Rejected, MatchPath.Singleton))
    val abstain = ok.replace("accept", "abstain")
    val (db, ab) = stateOf(ClientReply(abstain, "end_turn", 400, 40))
    assertEquals((db.outcome, ab.matchPath), (MatchOutcome.Unresolved, MatchPath.Singleton))
    assert(db.reasons.contains("llm:abstain"))
    val (di, ai) = stateOf(ClientReply("not json", "end_turn", 400, 40))
    assertEquals((di.outcome, ai.matchPath), (MatchOutcome.Unresolved, MatchPath.Singleton))
    assert(di.reasons.contains("llm:invalid_response"))
  }

  test("a cache entry for a changed prompt version, model or policy is not applied") {
    val band = World.candidates(4)
    val mentions = Tables.loadMentions(chain.mentionDirs, new Counters)
    val details = Details.load(chain, Set(band.leftId, band.rightId), mentions)
    val input = AdjInput.build(
      PairKind.Researcher,
      details(band.leftId),
      details(band.rightId),
      band.features
    )
    val ok =
      """{"decision":"accept","citedFields":["left.name"],"confidence":0.8,"reasonCodes":["NAME_COMPATIBLE"]}"""
    val cachePath = TestData.tempDir("er-adj-stale").resolve("c.jsonl")
    val cache = new AdjudicationCache(cachePath)
    // an entry made with another model
    val cfg =
      AdjConfig("some-other-model", "low", "prompt-v1", "er-policy-v1", 10, 100000L, 300, None)
    new Adjudicator(new FakeClient(List(Right(ClientReply(ok, "end_turn", 1, 1)))), cache, cfg, "p")
      .run(List(Prepared(band, PairKind.Researcher, input)))
    val o = TestData.tempDir("er-adj-stale-out").resolve("run")
    val r = runTo(o, Some(cachePath))
    assertEquals(r.counters.get("adjudication.stale_cache_entry"), 1L)
    val d = List("accepted", "rejected", "unresolved", "conflict")
      .flatMap(decisions(_, o))
      .find(candidateOf(_) == band.candidateId)
      .get
    assertEquals(d.outcome, MatchOutcome.Unresolved)
    assert(!d.adjudicated)
  }
}
