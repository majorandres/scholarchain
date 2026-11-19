package org.scholarchain.entityresolution

import java.nio.file.Path

import org.scholarchain.core._
import org.scholarchain.entityresolution.config.ErSettings
import org.scholarchain.entityresolution.io.{Chain, JsonLines}
import org.scholarchain.entityresolution.model._
import org.scholarchain.entityresolution.policy.{Policy, PolicyFile}
import org.scholarchain.entityresolution.resolve.{ResolveOptions, ResolveResult, Resolver}

import TestData.{candidate, feats, m, Dblp}

/** P5-10: under policy v2 a J04 conflict group whose `conflictNamespaces` are all `openalex` is a
  * complete exact group (must-links, and the P5-6 guard applies to its members). Every other
  * conflict group stays CONFLICT. Policy v1 keeps its behavior.
  */
class OpenAlexOnlyConflictSpec extends munit.FunSuite {

  private val v1 = Policy.loadResource()
  private val v2 = Policy.loadResource(Policy.ResourceV2)
  private val v1Settings = ErSettings
    .fromEnv(Map("SCHOLARCHAIN_ER_POLICY_VERSION" -> "er-policy-v1"))
    .fold(e => fail(e.mkString), identity)
  private val v2Settings = ErSettings
    .fromEnv(Map("SCHOLARCHAIN_ER_POLICY_VERSION" -> "er-policy-v2"))
    .fold(e => fail(e.mkString), identity)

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

  private val OrcSplit = orcid("000300000000001") // OpenAlex split one person: same family name
  private val OrcMixed = orcid("000300000000002") // openalex-only clash, but three families
  private val OrcBoth = orcid("000300000000003") // clashes on openalex and orcid
  private val OrcOnlyOrcid = orcid("000300000000004") // clashes on orcid alone

  private def mm(rec: String, name: String, ext: List[String]) =
    m(SourceType.Dblp, Dblp, rec, 0, name, "dblp:conf/s/" + rec, ext)

  private val a1 = mm("a1", "Wei Wang", List(OrcSplit))
  private val a2 = mm("a2", "W. Wang", List(OrcSplit))
  private val b1 = mm("b1", "Ann Lee", List(OrcMixed))
  private val b2 = mm("b2", "Bob Chen", List(OrcMixed))
  private val b3 = mm("b3", "Cy Park", List(OrcMixed))
  private val c1 = mm("c1", "Dee Fox", List(OrcBoth))
  private val c2 = mm("c2", "D. Fox", List(OrcBoth))
  private val d1 = mm("d1", "Eli Gray", Nil)
  private val d2 = mm("d2", "E. Gray", Nil)
  private val e1 = mm("e1", "Fay Hill", Nil)
  private val e2 = mm("e2", "F. Hill", Nil)
  private val f1 = mm("f1", "Gus Ito", Nil)
  private val f2 = mm("f2", "G. Ito", Nil)
  private val all = List(a1, a2, b1, b2, b3, c1, c2, d1, d2, e1, e2, f1, f2)

  private def grp(key: String, ms: List[TestData.M], conflict: List[String]) =
    TestData.group(key, ms.map(x => EntityKind.MentionEntity -> x.id), conflict)

  private val conflicts = List(
    grp(OrcSplit, List(a1, a2), List("openalex")),
    grp(OrcMixed, List(b1, b2, b3), List("openalex")),
    grp(OrcBoth, List(c1, c2), List("openalex", "orcid")),
    grp(OrcOnlyOrcid, List(d1, d2), List("orcid")),
    grp("dblpname:Fay Hill", List(e1, e2), List("orcid")),
    grp("dblpname:Gus Ito", List(f1, f2), List("dblpname"))
  )

  private val cSplit = candidate(a1.id, a2.id, "rk1|0|split", feats())
  private val cMixed = candidate(b1.id, b2.id, "rk1|0|mixed", feats())
  private val cBoth = candidate(c1.id, c2.id, "rk1|0|both", feats())
  private val cOrcid = candidate(d1.id, d2.id, "rk1|0|orcid", feats())
  private val cDblpOrcid = candidate(e1.id, e2.id, "rk1|0|dblporcid", feats())
  private val cDblpName = candidate(f1.id, f2.id, "rk1|0|dblpname", feats())

  private val chain: Chain = TestData.writeChain(
    TestData.tempDir("er-oaconf"),
    all.map(_.record),
    Nil,
    conflicts = conflicts,
    candidates = List(cSplit, cMixed, cBoth, cOrcid, cDblpOrcid, cDblpName)
  )

  private def run(policy: PolicyFile, settings: ErSettings): (Path, ResolveResult) = {
    val out = TestData.tempDir("er-oaconf-out").resolve("run")
    val r = Resolver
      .run(ResolveOptions(chain, out, None, None), settings, policy)
      .fold(e => fail(e.mkString), identity)
    (out, r)
  }

  private def decisions(out: Path): Map[String, MatchDecision] =
    List("accepted", "rejected", "unresolved", "conflict")
      .flatMap(dir => JsonLines.readAll(out.resolve(dir)))
      .map(l => Wire.read[MatchDecision](l).toOption.get)
      .flatMap(d =>
        d.reasons.find(_.startsWith("candidate:")).map(_.stripPrefix("candidate:") -> d)
      )
      .toMap

  test("v2: an ORCID group that clashes only on openalex is complete, and gives ACCEPTED pairs") {
    val (out, r) = run(v2, v2Settings)
    val d = decisions(out)(cSplit.candidateId)
    assertEquals(d.outcome, MatchOutcome.Accepted)
    assert(d.reasons.contains("path:exact_id"))
    val a = JsonLines
      .readAll(out.resolve("assignments"))
      .map(l => Wire.read[EntityAssignment](l).toOption.get)
      .map(x => x.entityId -> x)
      .toMap
    assertEquals(a(a1.id).canonicalId, a(a2.id).canonicalId)
    assertEquals(a(a1.id).clusterSize, 2)
    assertEquals(a(a1.id).matchPath, MatchPath.ExactId)
    assertEquals(r.counters.get("exact.openalex_only_conflict.groups"), 2L)
  }

  test("v2: the members of such a group go through the suspect-identifier guard") {
    val (out, r) = run(v2, v2Settings) // limit 2: three family-name keys are suspect
    val d = decisions(out)(cMixed.candidateId)
    assertEquals(d.outcome, MatchOutcome.Unresolved)
    assert(d.reasons.contains("suspect_identifier:" + OrcMixed))
    assertEquals(r.counters.get("exact.suspect.groups.orcid"), 1L)
  }

  test(
    "v2: a group that clashes on orcid, alone or with openalex, or on dblpname, stays CONFLICT"
  ) {
    val (out, _) = run(v2, v2Settings)
    val ds = decisions(out)
    List(cBoth, cOrcid, cDblpOrcid, cDblpName).foreach { c =>
      assertEquals(ds(c.candidateId).outcome, MatchOutcome.Conflict, c.candidateId)
      assert(ds(c.candidateId).reasons.exists(_.startsWith("exact_group_conflict:")))
    }
  }

  test("a truncated group is never read as complete, whatever it clashes on") {
    import org.scholarchain.entityresolution.exact.ExactLinks.isOpenAlexOnlyConflict
    val ids = List(a1, a2).map(x => EntityKind.MentionEntity -> x.id)
    assert(isOpenAlexOnlyConflict(TestData.group(OrcSplit, ids, List("openalex"))))
    assert(!isOpenAlexOnlyConflict(TestData.group(OrcSplit, ids, List("openalex"), Some(50))))
    assert(!isOpenAlexOnlyConflict(TestData.group(OrcSplit, ids, List("openalex", "orcid"))))
    assert(!isOpenAlexOnlyConflict(TestData.group(OrcSplit, ids, Nil)))
  }

  test("v1: the openalex-only group is still a CONFLICT") {
    val (out, r) = run(v1, v1Settings)
    val ds = decisions(out)
    assertEquals(ds(cSplit.candidateId).outcome, MatchOutcome.Conflict)
    assertEquals(ds(cMixed.candidateId).outcome, MatchOutcome.Conflict)
    assertEquals(r.counters.get("exact.openalex_only_conflict.groups"), 0L)
  }
}
