package org.scholarchain.entityresolution

import java.nio.file.{Files, Path}

import org.scholarchain.core._
import org.scholarchain.entityresolution.clustering._
import org.scholarchain.entityresolution.config.ErSettings
import org.scholarchain.entityresolution.exact.ExactLinks
import org.scholarchain.entityresolution.io.JsonLines
import org.scholarchain.entityresolution.model._
import org.scholarchain.entityresolution.policy.{Policy, Rules}
import org.scholarchain.entityresolution.resolve.{Decider, ResolveOptions, ResolveResult, Resolver}
import org.scholarchain.entityresolution.scoring.Scorer

import TestData.World

/** Policy v2 (P5-4, P5-5): different ORCIDs or DOIs are REJECTED on the exact-ID path, and the
  * OpenAlex author-ID cannot-link holds only within one work. Every test compares the v2 rules with
  * the same input under the v1 rules (`Rules()`, all flags off), so a test fails if the behavior
  * change is removed.
  */
class PolicyV2Spec extends munit.FunSuite {

  private val v1 = Policy.loadResource()
  private val v2 = Policy.loadResource(Policy.ResourceV2)
  private val v2Settings = ErSettings
    .fromEnv(Map("SCHOLARCHAIN_ER_POLICY_VERSION" -> "er-policy-v2"))
    .fold(e => fail(e.mkString), identity)

  private val chain = World.build(TestData.tempDir("er-v2-chain"))

  private def deciderFor(policy: org.scholarchain.entityresolution.policy.PolicyFile): Decider = {
    val counters = new Counters
    val exact = new ExactLinks
    exact.load(
      chain.exactMatches,
      chain.exactConflicts,
      chain.exactTruncated,
      chain.oversizeGroups,
      counters
    )
    val mentions =
      org.scholarchain.entityresolution.load.Tables.loadMentions(chain.mentionDirs, counters)
    val teams = org.scholarchain.entityresolution.load.Tables
      .loadTeams(chain.teams, exact.multiWorkMembers, counters)
    new Decider(new Scorer(policy), mentions, exact, teams, None, counters)
  }

  // ----- the policy file --------------------------------------------------------------------

  test("policy v2 loads and validates, with a new version, seed and rules, and v1's weights") {
    assertEquals(v2.policyVersion, "er-policy-v2")
    assertEquals(v2.featureVersion, "f1")
    assertEquals((v2.acceptThreshold, v2.rejectThreshold), (0.90, 0.40))
    assertEquals(Policy.validate(v2), Nil)
    // the scoring is carried over unchanged: v2 changes the identifier rules and the queue only
    assertEquals(v2.researcher, v1.researcher)
    assertEquals(v2.work, v1.work)
    assertEquals(v2.scoreFormula, v1.scoreFormula)
    assertEquals(v2.reviewQueue.seed, "er-queue-v2/seed-1")
    assertNotEquals(v2.reviewQueue.seed, v1.reviewQueue.seed)
    assertEquals(v2.reviewQueue.name, "review-queue-v2")
    assert(v2.reviewQueue.featuresSeparate)
    assertEquals(v2.rules, Rules(true, true, true, true))
  }

  test("policy v1 keeps its rules off and its queue layout, so its behavior is reproducible") {
    assertEquals(v1.rules, Rules())
    assertEquals(v1.reviewQueue.name, "review-queue-v1")
    assert(!v1.reviewQueue.featuresSeparate)
  }

  test("the v2 queue strata: about 170 researcher pairs and 124 work pairs") {
    val q = v2.reviewQueue.quotas
    val researcher = q.filter(_._1.contains("researcher")).values.sum
    val work = q.filter(_._1.contains("work")).values.sum
    assertEquals(researcher, 170)
    assertEquals(work, 124)
    assertEquals(q("work.scored"), 74) // all the scored work pairs of v1
    assertEquals(q("exact_doi.work"), 25)
    assertEquals(q("id_differs.work"), 25)
    assertEquals(q.values.sum, 294)
  }

  test("the v2 policy file is frozen: a change needs a new policy version") {
    val in = getClass.getClassLoader.getResourceAsStream(Policy.ResourceV2)
    val bytes = try in.readAllBytes()
    finally in.close()
    val sha = java.security.MessageDigest
      .getInstance("SHA-256")
      .digest(bytes)
      .map(b => "%02x".format(b & 0xff))
      .mkString
    assertEquals(sha, PolicyV2Spec.FrozenPolicyV2Sha256)
  }

  test("a policy file is found by its version, and a version cannot point elsewhere") {
    assertEquals(Policy.resourceFor("er-policy-v2"), "policy/er-policy-v2.json")
    intercept[IllegalArgumentException](Policy.resourceFor("../secret"))
    intercept[IllegalArgumentException](Policy.resourceFor("a/b"))
    intercept[IllegalStateException](Policy.loadResource(Policy.resourceFor("er-policy-none")))
  }

  test("a v2 resolve fails closed against a v1 configuration, and the other way round") {
    val v1Settings = ErSettings
      .fromEnv(Map("SCHOLARCHAIN_ER_POLICY_VERSION" -> "er-policy-v1"))
      .fold(e => fail(e.mkString), identity)
    assert(Policy.verify(v2, v1Settings).isLeft)
    assert(Policy.verify(v1, v2Settings).isLeft)
    assert(Policy.verify(v2, v2Settings).isRight)
  }

  test(
    "the family-name key limit is read from core's configuration: default 2, override, floor 1"
  ) {
    assertEquals(v2Settings.maxFamilyNameKeysPerIdGroup, 2)
    val five = ErSettings
      .fromEnv(Map("SCHOLARCHAIN_ER_MAX_FAMILY_NAME_KEYS_PER_ID_GROUP" -> "5"))
      .fold(e => fail(e.mkString), identity)
    assertEquals(five.maxFamilyNameKeysPerIdGroup, 5)
    assert(
      ErSettings.fromEnv(Map("SCHOLARCHAIN_ER_MAX_FAMILY_NAME_KEYS_PER_ID_GROUP" -> "0")).isLeft
    )
  }

  // ----- P5-4: different identifiers are REJECTED on path 1 ---------------------------------------

  test(
    "P5-4: different ORCIDs are REJECTED on the exact-ID path with id_differs:orcid, not scored"
  ) {
    val c = World.candidates(5) // dm4 against om5, f1.id_orcid_conflict = 1
    val d2 = deciderFor(v2).decide(c)
    assertEquals((d2.outcome, d2.path, d2.score), (MatchOutcome.Rejected, MatchPath.ExactId, None))
    assertEquals(d2.reasons, List("id_differs:orcid"))
    // the same pair under the v1 rules is the old CONFLICT
    val d1 = deciderFor(v1).decide(c)
    assertEquals((d1.outcome, d1.path), (MatchOutcome.Conflict, MatchPath.ExactId))
    assert(d1.reasons.exists(_.startsWith("id_conflict:orcid")))
  }

  test("P5-4: different DOIs are REJECTED on the exact-ID path with id_differs:doi, not scored") {
    val c = World.candidates(9) // wD3 against wO3, f1.id_doi_conflict = 1
    val d2 = deciderFor(v2).decide(c)
    assertEquals((d2.outcome, d2.path, d2.score), (MatchOutcome.Rejected, MatchPath.ExactId, None))
    assertEquals(d2.reasons, List("id_differs:doi"))
    assertEquals(deciderFor(v1).decide(c).outcome, MatchOutcome.Conflict)
  }

  test("P5-4: the rejection is not a score, whatever the other features say") {
    val strong = World
      .candidates(5)
      .copy(features =
        World.candidates(5).features ++ Map(
          "f1.coauthor_overlap_count" -> 3.0,
          "f1.coauthor_jaccard" -> 0.9,
          "f1.venue_equal" -> 1.0
        )
      )
    val d = deciderFor(v2).decide(strong)
    assertEquals((d.outcome, d.path), (MatchOutcome.Rejected, MatchPath.ExactId))
    assertEquals(d.score, None)
  }

  test("P5-4: CONFLICT stays for two members of one conflict group, even with different ORCIDs") {
    // dm7 and dm8 share a conflict group; give the pair different ORCIDs as well
    val c = World.candidates(6)
    val differing =
      c.copy(features =
        c.features ++ Map("f1.id_orcid_conflict" -> 1.0, "f1.id_any_conflict" -> 1.0)
      )
    val d = deciderFor(v2).decide(differing)
    assertEquals((d.outcome, d.path), (MatchOutcome.Conflict, MatchPath.ExactId))
    assert(d.reasons.exists(_.startsWith("exact_group_conflict:orcid:")))
    assertEquals(deciderFor(v2).decide(c).outcome, MatchOutcome.Conflict)
  }

  test(
    "P5-4: other namespaces are not decided by the rule: an OpenAlex author conflict is scored"
  ) {
    val c = TestData.candidate(
      World.dm4.id,
      World.om4.id,
      "rk1|0|diaz|oa",
      TestData.feats(
        "f1.id_openalex_conflict" -> 1.0,
        "f1.id_any_conflict" -> 1.0,
        "f1.coauthor_overlap_count" -> 3.0,
        "f1.coauthor_jaccard" -> 0.6,
        "f1.venue_equal" -> 1.0,
        "f1.year_distance" -> 0.0
      )
    )
    val d = deciderFor(v2).decide(c)
    assertEquals((d.outcome, d.path), (MatchOutcome.Accepted, MatchPath.Probabilistic))
    assert(d.score.isDefined)
  }

  test(
    "P5-4: a resolve run counts exact-path REJECTED apart from scored REJECTED and keeps the rest"
  ) {
    val dir = TestData.tempDir("er-v2-resolve").resolve("run")
    val r: ResolveResult = Resolver
      .run(ResolveOptions(chain, dir, None, None), v2Settings, v2)
      .fold(e => fail(e.mkString), identity)
    def decisions(d: String): List[MatchDecision] =
      JsonLines.readAll(dir.resolve(d)).map(l => Wire.read[MatchDecision](l).toOption.get)
    val rejected = decisions("rejected")
    val exactRejected = rejected.filter(_.reasons.contains("path:exact_id"))
    val scoredRejected = rejected.filter(_.reasons.contains("path:probabilistic"))
    assertEquals(exactRejected.size, 2)
    assertEquals(scoredRejected.size, 1)
    assertEquals(
      exactRejected.flatMap(_.reasons).filter(_.startsWith("id_differs:")).sorted,
      List("id_differs:doi", "id_differs:orcid")
    )
    assert(exactRejected.forall(_.chosenId.isEmpty))
    assert(rejected.forall(_.provenance.policyVersion == "er-policy-v2"))
    // CONFLICT keeps only the group conflict and the cannot-link demotion
    val conflicts = decisions("conflict").flatMap(_.reasons)
    assert(!conflicts.exists(_.startsWith("id_conflict:")))
    assert(conflicts.exists(_.startsWith("exact_group_conflict:orcid")))
    assert(conflicts.exists(_.startsWith("cluster_cannot_link:two_dblp_homepages")))
    assertEquals(decisions("conflict").size, 2)
    // and the counters and the summary report them apart
    assertEquals(r.counters.get("id_differs.researcher.orcid"), 1L)
    assertEquals(r.counters.get("id_differs.work.doi"), 1L)
    assertEquals(r.counters.get("decisions.researcher.exact_id.REJECTED"), 1L)
    assertEquals(r.counters.get("decisions.researcher.probabilistic.REJECTED"), 1L)
    val s = r.summary("conflictsByKindReason")
    assertEquals(s("researcher.exact_group_conflict").num.toInt, 1)
    assertEquals(s("cluster_cannot_link.two_dblp_homepages").num.toInt, 1)
    // the pair that said different ORCIDs is not merged
    val assigned = JsonLines
      .readAll(dir.resolve("assignments"))
      .map(l => ujson.read(l).obj)
      .map(o => o("entityId").str -> o("canonicalId").str)
      .toMap
    assertNotEquals(assigned(World.dm4.id), assigned(World.om5.id))
    assertNotEquals(assigned(World.wD3.workId), assigned(World.wO3.workId))
  }

  // ----- P5-5: the OpenAlex author-ID cannot-link holds only within one work -----------------------

  private def mention(n: Int, work: String, ext: List[String]): MentionRec =
    MentionRec(
      StableIds.mentionId(SourceType.Dblp, "s", "rec" + n, 0),
      work,
      0,
      "A B",
      SourceType.Dblp,
      ext
    )

  private final class Fixture(recs: List[MentionRec], persons: List[String] = Nil) {
    val index = new IdIndex
    recs.foreach(r => index.idOf(r.id))
    persons.foreach(index.idOf)
    private val byId = recs.map(r => r.id -> r).toMap
    private val attrs: String => NodeAttrs = id => Clusterer.attrsOf(id, byId.get(id), None)
    def edge(score: Double, tie: String, a: String, b: String, path: MatchPath): Edge =
      Edge(
        score,
        tie,
        index.idOf(a),
        index.idOf(b),
        path,
        Some("sc-decision:v1:" + tie.padTo(64, '0').take(64))
      )
    def run(edges: Seq[Edge], withinWorkOnly: Boolean): ClusterResult =
      new Clusterer(index, attrs, withinWorkOnly).run(edges)
  }

  test("P5-5: two OpenAlex author IDs from different works may join one cluster") {
    val a = mention(1, "w1", List("openalex:A1"))
    val b = mention(2, "w2", List("openalex:A2"))
    val f = new Fixture(List(a, b))
    val e = f.edge(0.99, "p", a.id, b.id, MatchPath.Probabilistic)
    // the old rule: any two different OpenAlex author IDs are a cannot-link
    assertEquals(
      f.run(List(e), withinWorkOnly = false).demoted.map(_.reason),
      List("two_openalex_author_ids")
    )
    // P5-5: they merge
    val r = f.run(List(e), withinWorkOnly = true)
    assertEquals(r.demoted, Nil)
    assertEquals(r.clusterOf(f.index.idOf(a.id)).entities, 2)
    assertEquals(
      r.clusterOf(f.index.idOf(a.id)).id3,
      Set("openalex:A1", "openalex:A2")
    )
  }

  test("P5-5: two OpenAlex author IDs join through a dblp homepage, the stronger evidence") {
    val a = mention(1, "w1", List("openalex:A1"))
    val b = mention(2, "w2", List("openalex:A2"))
    val home = "dblp:homepages/a/One"
    val f = new Fixture(List(a, b), List(home))
    val edges = List(
      f.edge(1.0, "e1", a.id, home, MatchPath.ExactId),
      f.edge(1.0, "e2", b.id, home, MatchPath.ExactId)
    )
    assertEquals(
      f.run(edges, withinWorkOnly = false).demoted.map(_.reason),
      List("two_openalex_author_ids")
    )
    val r = f.run(edges, withinWorkOnly = true)
    assertEquals(r.demoted, Nil)
    assertEquals(r.uf.find(f.index.idOf(a.id)), r.uf.find(f.index.idOf(b.id)))
    // the dblp homepage still names the cluster
    assertEquals(Clusterer.canonical(r.clusterOf(f.index.idOf(a.id)), "er-policy-v2"), home)
  }

  test("P5-5: two different OpenAlex author IDs inside one work are never merged") {
    val a = mention(1, "dblp:conf/x/Y20", List("openalex:A1"))
    val b = mention(2, "dblp:conf/x/Y20", List("openalex:A2"))
    val f = new Fixture(List(a, b))
    val r =
      f.run(List(f.edge(0.99, "p", a.id, b.id, MatchPath.Probabilistic)), withinWorkOnly = true)
    assertEquals(r.demoted.map(_.reason), List("same_source_work"))
  }

  test("P5-5: the other cannot-links stay: two ORCIDs, two dblp homepages, and the work rules") {
    val orcA = "orcid:0000-0002-1825-0097"
    val orcB = "orcid:0000-0001-5109-3700"
    val a = mention(1, "w1", List(orcA))
    val b = mention(2, "w2", List(orcB))
    val f = new Fixture(List(a, b))
    assertEquals(
      f.run(List(f.edge(0.99, "p", a.id, b.id, MatchPath.Probabilistic)), withinWorkOnly = true)
        .demoted
        .map(_.reason),
      List("two_orcids")
    )
    val x = ClusterData(
      PairKind.Work,
      Set("doi:10.1/a"),
      Set.empty,
      Set("openalex:W1"),
      Set("dblp"),
      1,
      Some("x")
    )
    val y = ClusterData(
      PairKind.Work,
      Set("doi:10.1/b"),
      Set.empty,
      Set("openalex:W1"),
      Set("openalex"),
      1,
      Some("y")
    )
    assertEquals(Clusterer.cannotLink(x, y, openAlexAuthorWithinWorkOnly = true), Some("two_dois"))
    val z = ClusterData(
      PairKind.Work,
      Set.empty,
      Set.empty,
      Set("openalex:W2"),
      Set("openalex"),
      1,
      Some("z")
    )
    val w = ClusterData(
      PairKind.Work,
      Set.empty,
      Set.empty,
      Set("openalex:W3"),
      Set("crossref"),
      1,
      Some("w")
    )
    // work cannot-links are untouched by the flag: two OpenAlex work IDs still block
    assertEquals(
      Clusterer.cannotLink(z, w, openAlexAuthorWithinWorkOnly = true),
      Some("two_openalex_work_ids")
    )
  }

  test("P5-5: a v2 resolve lets an accepted match join two OpenAlex author IDs") {
    // two OpenAlex mentions of different works, each with its own author ID, that a path-3
    // candidate accepts. v1 demotes the edge to a CONFLICT; v2 merges.
    val w1 = TestData.work(
      "openalex:W11",
      "Paper one",
      2020,
      List("openalex:W11"),
      SourceType.OpenAlex,
      TestData.OpenAlex,
      "W11"
    )
    val w2 = TestData.work(
      "dblp:conf/x/Two20",
      "Paper two",
      2021,
      List("dblp:conf/x/Two20"),
      SourceType.Dblp,
      TestData.Dblp,
      "conf/x/Two20"
    )
    val m1 = TestData.m(
      SourceType.OpenAlex,
      TestData.OpenAlex,
      "W11",
      0,
      "Ann Lee",
      w1.workId,
      List("openalex:A101")
    )
    val m2 = TestData.m(
      SourceType.Dblp,
      TestData.Dblp,
      "conf/x/Two20",
      0,
      "Ann Lee",
      w2.workId,
      List("openalex:A102")
    )
    val cand = TestData.candidate(
      m1.id,
      m2.id,
      "rk1|0|lee|a",
      TestData.feats(
        "f1.coauthor_overlap_count" -> 3.0,
        "f1.coauthor_jaccard" -> 0.8,
        "f1.venue_equal" -> 1.0,
        "f1.year_distance" -> 0.0
      )
    )
    val root = TestData.tempDir("er-v2-oa")
    val c = TestData.writeChain(
      root,
      List(m1, m2).map(_.record),
      List(w1, w2),
      candidates = List(cand)
    )
    def run(policy: org.scholarchain.entityresolution.policy.PolicyFile, s: ErSettings): Path = {
      val out = TestData.tempDir("er-v2-oa-out").resolve("run")
      Resolver
        .run(ResolveOptions(c, out, None, None), s, policy)
        .fold(e => fail(e.mkString), identity)
      out
    }
    def assignments(out: Path): Map[String, String] =
      JsonLines
        .readAll(out.resolve("assignments"))
        .map(l => ujson.read(l).obj)
        .map(o => o("entityId").str -> o("canonicalId").str)
        .toMap
    val v1Settings = ErSettings
      .fromEnv(Map("SCHOLARCHAIN_ER_POLICY_VERSION" -> "er-policy-v1"))
      .fold(e => fail(e.mkString), identity)
    val old = run(v1, v1Settings)
    assertNotEquals(assignments(old)(m1.id), assignments(old)(m2.id))
    assertEquals(JsonLines.readAll(old.resolve("conflict")).size, 1)
    val now = run(v2, v2Settings)
    assertEquals(assignments(now)(m1.id), assignments(now)(m2.id))
    assertEquals(JsonLines.readAll(now.resolve("conflict")).size, 0)
    assertEquals(JsonLines.readAll(now.resolve("accepted")).size, 1)
  }
}

object PolicyV2Spec {

  /** SHA-256 of `policy/er-policy-v2.json`. Update only together with a new policy version. */
  val FrozenPolicyV2Sha256: String =
    "f11ef1e93a73d020a20429fbe30c00b3156e6da2151b651c3b5c737ef2b0edd4"
}
