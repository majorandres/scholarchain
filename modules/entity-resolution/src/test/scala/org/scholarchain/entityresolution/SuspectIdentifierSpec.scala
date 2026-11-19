package org.scholarchain.entityresolution

import java.nio.file.Path

import org.scholarchain.core._
import org.scholarchain.entityresolution.config.ErSettings
import org.scholarchain.entityresolution.exact.{ExactLinks, SuspectGuard}
import org.scholarchain.entityresolution.io.{Chain, JsonLines}
import org.scholarchain.entityresolution.model._
import org.scholarchain.entityresolution.policy.Policy
import org.scholarchain.entityresolution.resolve.{ResolveOptions, ResolveResult, Resolver}

import TestData.{candidate, feats, m, Dblp}

/** P5-6: a complete ORCID or OpenAlex-author exact group that spans more than
  * `entityResolution.maxFamilyNameKeysPerIdGroup` distinct family-name keys is not trusted. The
  * limit is a parameter here, so the tests do not depend on the configured value.
  */
class SuspectIdentifierSpec extends munit.FunSuite {

  private val v1 = Policy.loadResource()
  private val v2 = Policy.loadResource(Policy.ResourceV2)
  private val v1Settings = ErSettings
    .fromEnv(Map("SCHOLARCHAIN_ER_POLICY_VERSION" -> "er-policy-v1"))
    .fold(e => fail(e.mkString), identity)
  private val v2Settings = ErSettings
    .fromEnv(Map("SCHOLARCHAIN_ER_POLICY_VERSION" -> "er-policy-v2"))
    .fold(e => fail(e.mkString), identity)

  /** An ORCID from 15 digits: the check character is added (ISO 7064 mod 11-2). */
  private def orcid(base: String): String = {
    var total = 0
    base.foreach(ch => total = (total + (ch - '0')) * 2)
    val r = (12 - total % 11) % 11
    val check = if (r == 10) "X" else r.toString
    val d = base + check
    val id = "orcid:" + d.grouped(4).mkString("-")
    assert(Ids.isOrcid(id), id)
    id
  }

  private val OrcSuspect = orcid("000200000000001")
  private val OrcTrusted = orcid("000200000000002")
  private val OaKey = "openalex:A77"

  private def mm(rec: String, name: String, ext: List[String]) =
    m(SourceType.Dblp, Dblp, rec, 0, name, "dblp:conf/s/" + rec, ext)

  // three different families under one ORCID, three "Wang"s under another, three different families
  // under one OpenAlex author ID, and one outsider
  private val g1 = mm("g1", "Ann Lee", List(OrcSuspect))
  private val g2 = mm("g2", "Bob Chen", List(OrcSuspect))
  private val g3 = mm("g3", "Cy Park", List(OrcSuspect))
  private val t1 = mm("t1", "Wei Wang 0001", List(OrcTrusted))
  private val t2 = mm("t2", "Wei Wang 0002", List(OrcTrusted))
  private val t3 = mm("t3", "W. Wang", List(OrcTrusted))
  private val o1 = mm("o1", "Dee Fox", List(OaKey))
  private val o2 = mm("o2", "Eli Gray", List(OaKey))
  private val o3 = mm("o3", "Fay Hill", List(OaKey))
  private val n1 = mm("n1", "Gus Ito", Nil)
  private val all = List(g1, g2, g3, t1, t2, t3, o1, o2, o3, n1)

  private def grp(key: String, ms: List[TestData.M]) =
    TestData.group(key, ms.map(x => EntityKind.MentionEntity -> x.id))

  private val groups = List(
    grp(OrcSuspect, List(g1, g2, g3)),
    grp(OrcTrusted, List(t1, t2, t3)),
    grp(OaKey, List(o1, o2, o3))
  )

  private val cInside = candidate(g1.id, g2.id, "rk1|0|in", feats())
  private val cTouching = candidate(g1.id, n1.id, "rk1|0|touch", feats())
  private val cTrusted = candidate(t1.id, t2.id, "rk1|0|wang", feats())
  // two members of the OpenAlex suspect group, with different ORCIDs
  private val cDiffers = candidate(
    o1.id,
    o2.id,
    "rk1|0|diff",
    feats("f1.id_orcid_conflict" -> 1.0, "f1.id_any_conflict" -> 1.0)
  )

  private val chain: Chain = TestData.writeChain(
    TestData.tempDir("er-suspect"),
    all.map(_.record),
    Nil,
    matches = groups,
    candidates = List(cInside, cTouching, cTrusted, cDiffers)
  )

  private def run(
      policy: org.scholarchain.entityresolution.policy.PolicyFile,
      settings: ErSettings
  ): (Path, ResolveResult) = {
    val out = TestData.tempDir("er-suspect-out").resolve("run")
    val r = Resolver
      .run(ResolveOptions(chain, out, None, None), settings, policy)
      .fold(e => fail(e.mkString), identity)
    (out, r)
  }

  private def decisions(out: Path, dir: String): List[MatchDecision] =
    JsonLines.readAll(out.resolve(dir)).map(l => Wire.read[MatchDecision](l).toOption.get)

  private def assignments(out: Path): Map[String, EntityAssignment] =
    JsonLines
      .readAll(out.resolve("assignments"))
      .map(l => Wire.read[EntityAssignment](l).toOption.get)
      .map(a => a.entityId -> a)
      .toMap

  private def candidateOf(d: MatchDecision): String =
    d.reasons.find(_.startsWith("candidate:")).map(_.stripPrefix("candidate:")).getOrElse("")

  // ----- the guard on its own ---------------------------------------------------------------------

  test(
    "the guard counts distinct family-name keys of the mention members, the dblp suffix ignored"
  ) {
    val guard = ExactLinks.guardFor(
      Tables(all).toMap,
      2
    )
    assertEquals(guard.familyKeys(groups(0)), Set("lee", "chen", "park"))
    assertEquals(guard.familyKeys(groups(1)), Set("wang")) // 0001, 0002 and W. Wang: one key
    assertEquals(guard.familyKeys(groups(2)), Set("fox", "gray", "hill"))
    assert(guard.isSuspect(groups(0)) && guard.isSuspect(groups(2)))
    assert(!guard.isSuspect(groups(1)))
  }

  test("the limit is a parameter: three keys are suspect above 2 and trusted at 3") {
    val names = Tables(all).toMap
    assert(ExactLinks.guardFor(names, 2).isSuspect(groups(0)))
    assert(!ExactLinks.guardFor(names, 3).isSuspect(groups(0)))
    assert(ExactLinks.guardFor(names, 1).isSuspect(groups(0)))
  }

  test("the guard covers ORCID groups and OpenAlex author groups, not DOI or dblp-name groups") {
    val guard = SuspectGuard(1, _ => None)
    assert(guard.covers(groups(0)))
    assert(guard.covers(groups(2)))
    assert(!guard.covers(TestData.group("doi:10.1000/x", Nil)))
    assert(!guard.covers(TestData.group("dblpname:Wei Wang", Nil)))
    assert(!guard.covers(TestData.group("openalex:W5", Nil))) // an OpenAlex work, not an author
  }

  // ----- inside a run -----------------------------------------------------------------------------

  test("a suspect group gives no must-link: its members stay apart, a trusted group is merged") {
    val (out, r) = run(v2, v2Settings)
    val a = assignments(out)
    List(g1, g2, g3, o1, o2, o3).foreach { x =>
      assertEquals((a(x.id).clusterSize, a(x.id).matchPath), (1, MatchPath.Singleton), x.rec)
    }
    // (each mention still carries its own ORCID, so the singleton canonical ID is that ORCID)
    // the trusted group is one cluster, whatever the dblp suffixes say
    assertEquals(Set(t1, t2, t3).map(x => a(x.id).canonicalId).size, 1)
    assertEquals(a(t1.id).clusterSize, 3)
    assertEquals(a(t1.id).matchPath, MatchPath.ExactId)
    assertEquals(r.counters.get("exact.suspect.groups.orcid"), 1L)
    assertEquals(r.counters.get("exact.suspect.groups.openalex"), 1L)
    assertEquals(r.counters.get("exact.suspect.members.orcid"), 3L)
    assertEquals(r.counters.get("exact.guard.checked_groups"), 3L)
    // the same input under v1: no guard, so all three groups merge
    val (oldOut, _) = run(v1, v1Settings)
    val old = assignments(oldOut)
    assertEquals(Set(g1, g2, g3).map(x => old(x.id).canonicalId).size, 1)
    assertEquals(old(g1.id).clusterSize, 3)
  }

  test("the members become UNRESOLVED with the reason suspect_identifier, and are counted") {
    val (out, r) = run(v2, v2Settings)
    val a = assignments(out)
    List(g1, g2, g3).foreach(x =>
      assert(a(x.id).reasons.contains("suspect_identifier:" + OrcSuspect), x.rec)
    )
    List(o1, o2, o3).foreach(x =>
      assert(a(x.id).reasons.contains("suspect_identifier:" + OaKey), x.rec)
    )
    assert(!a(t1.id).reasons.exists(_.startsWith("suspect_identifier")))
    val unresolved = decisions(out, "unresolved")
    val group = unresolved.filter(_.reasons.contains("group:" + OrcSuspect))
    // three members: three pairs, and the pair that is a candidate is decided as a candidate
    assertEquals(group.size, 2)
    assert(group.forall(d => d.outcome == MatchOutcome.Unresolved && d.chosenId.isEmpty))
    assert(group.forall(_.reasons.contains("suspect_identifier:" + OrcSuspect)))
    assertEquals(r.counters.get("unresolved.suspect_identifier_members.orcid"), 3L)
    assertEquals(r.counters.get("unresolved.suspect_identifier_members.openalex"), 3L)
    val s = r.summary("suspectIdentifier")
    assertEquals(s("guardOn").bool, true)
    assertEquals(s("maxFamilyNameKeysPerIdGroup").num.toInt, 2)
    assertEquals(
      (s("checkedGroups").num.toInt, s("suspectGroups").num.toInt, s("suspectMembers").num.toInt),
      (3, 2, 6)
    )
    assertEquals(s("above1Percent").bool, true)
  }

  test(
    "a candidate inside a suspect group is UNRESOLVED and not scored; v1 accepted it on path 1"
  ) {
    val (out, _) = run(v2, v2Settings)
    val d = (decisions(out, "unresolved")).find(candidateOf(_) == cInside.candidateId).get
    assertEquals(d.outcome, MatchOutcome.Unresolved)
    assert(d.reasons.contains("path:exact_id"))
    assert(d.reasons.contains("suspect_identifier:" + OrcSuspect))
    assert(!d.reasons.exists(_.startsWith("score:")))
    val (oldOut, _) = run(v1, v1Settings)
    val before = decisions(oldOut, "accepted").find(candidateOf(_) == cInside.candidateId).get
    assert(before.reasons.contains("path:exact_id"))
  }

  test("a candidate between a suspect member and an outsider is decided on its own evidence") {
    val (out, _) = run(v2, v2Settings)
    val all4 = List("accepted", "rejected", "unresolved", "conflict").flatMap(decisions(out, _))
    val d = all4.find(candidateOf(_) == cTouching.candidateId).get
    assertEquals(d.outcome, MatchOutcome.Rejected) // name only: scored, band reject
    assert(d.reasons.contains("path:probabilistic"))
    assert(d.reasons.exists(_.startsWith("score:")))
  }

  test("P5-4 comes first: two members of a suspect group with different ORCIDs are REJECTED") {
    val (out, r) = run(v2, v2Settings)
    val d = decisions(out, "rejected").find(candidateOf(_) == cDiffers.candidateId).get
    assertEquals(d.outcome, MatchOutcome.Rejected)
    assert(d.reasons.contains("path:exact_id"))
    assert(d.reasons.contains("id_differs:orcid"))
    assertEquals(r.counters.get("id_differs.researcher.orcid"), 1L)
  }

  test("the trusted group's candidate is still accepted on path 1") {
    val (out, _) = run(v2, v2Settings)
    val d = decisions(out, "accepted").find(candidateOf(_) == cTrusted.candidateId).get
    assert(d.reasons.contains("path:exact_id"))
  }

  test("a higher limit trusts the group again (limit 3: three family-name keys are allowed)") {
    val (out, r) = run(v2, v2Settings.copy(maxFamilyNameKeysPerIdGroup = 3))
    val a = assignments(out)
    assertEquals(a(g1.id).clusterSize, 3)
    assertEquals(r.counters.get("exact.suspect.groups.orcid"), 0L)
    assertEquals(r.summary("suspectIdentifier")("suspectGroups").num.toInt, 0)
  }

  test("the guard is off under policy v1, whatever the configured limit") {
    val (_, r) = run(v1, v1Settings.copy(maxFamilyNameKeysPerIdGroup = 1))
    assertEquals(r.counters.get("exact.suspect.groups.orcid"), 0L)
    assertEquals(r.counters.get("exact.guard.checked_groups"), 0L)
  }

  // the mention table the guard reads: id -> record
  private object Tables {
    def apply(ms: List[TestData.M]): List[(String, MentionRec)] =
      ms.map(x => x.id -> MentionRec(x.id, x.work, x.pos, x.name, x.src, x.ext))
  }
}
