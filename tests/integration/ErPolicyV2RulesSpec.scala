package org.scholarchain.tests

import org.scholarchain.core.*
import org.scholarchain.tests.ErFx.*

/** Requirements P5-4 (different authoritative IDs on a candidate are REJECTED on the exact path,
  * never scored) and P5-10 (an ORCID group that clashes only on OpenAlex author IDs is a complete
  * exact group; a group that clashes on orcid or dblpname stays CONFLICT), phase 05 Part B1 items 7
  * and 8, with P5-6 (suspect-identifier guard) where the work order says it applies.
  *
  * Each group has a "failing variant": the same input under a policy with the rule switched off (or
  * under v1), which must give the other answer. That shows the assertion can fail.
  */
class ErPolicyV2RulesSpec extends munit.FunSuite {

  // ----- P5-4 -----------------------------------------------------------------------------------

  private val oP = orcid("000400000000021")
  private val oQ = orcid("000400000000022")

  private val r1 = mention("p54a", "Ann Lee", List(oP))
  private val r2 = mention("p54b", "Ann Lee", List(oQ))
  // different OpenAlex author IDs only: not decided by the exact rule, so it is scored (P5-4)
  private val r3 = mention("p54c", "Bea Cho", List("openalex:A100"))
  private val r4 = mention("p54d", "Bea Cho", List("openalex:A200"))

  private val cOrcid = candidate(
    r1.id,
    r2.id,
    "rk1|0|lee|orcid",
    strongResearcher("f1.id_orcid_conflict" -> 1.0, "f1.id_any_conflict" -> 1.0)
  )
  private val cOpenAlex = candidate(
    r3.id,
    r4.id,
    "rk1|0|cho|oa",
    strongResearcher("f1.id_openalex_conflict" -> 1.0, "f1.id_any_conflict" -> 1.0)
  )

  private val wD1 = work(
    "dblp:conf/q/One",
    "Adaptive indexing",
    2019,
    List("dblp:conf/q/One", "doi:10.1000/one"),
    SourceType.Dblp,
    Dblp,
    "conf/q/One"
  )
  private val wO1 = work(
    "openalex:W501",
    "Adaptive indexing",
    2019,
    List("openalex:W501", "doi:10.1000/two"),
    SourceType.OpenAlex,
    OpenAlex,
    "W501"
  )
  private val cDoi = candidate(
    wD1.workId,
    wO1.workId,
    "wk1|0|adaptive",
    strongWork("f1.id_doi_conflict" -> 1.0, "f1.id_any_conflict" -> 1.0)
  )

  private val chain54 = writeChain(
    tempDir("er-int-p54"),
    List(r1, r2, r3, r4),
    List(wD1, wO1),
    candidates = List(cOrcid, cOpenAlex, cDoi)
  )

  test(
    "P5-4 v2: different ORCIDs are REJECTED on the exact path, with id_differs:orcid, unscored"
  ) {
    val r = resolve(chain54, v2, s2)
    val d = r.of(cOrcid)
    assertEquals(d.outcome, MatchOutcome.Rejected)
    assert(d.reasons.contains("path:" + MatchPath.ExactId.wire), d.reasons.toString)
    assert(d.reasons.contains("id_differs:orcid"), d.reasons.toString)
    assert(
      !d.reasons.exists(_.startsWith("score:")),
      "a pair with different ORCIDs is never scored"
    )
    assertEquals(d.chosenId, None)
    // it is a REJECTED decision, not a CONFLICT and not an acceptance
    assert(r.rejected.exists(_.decisionId == d.decisionId))
    assert(!r.conflict.exists(_.decisionId == d.decisionId))
    assert(!r.accepted.exists(_.decisionId == d.decisionId))
    val a = r.assignments
    assertNotEquals(a(r1.id).canonicalId, a(r2.id).canonicalId)
  }

  test("P5-4 v2: different DOIs are REJECTED on the exact path, with id_differs:doi, unscored") {
    val r = resolve(chain54, v2, s2)
    val d = r.of(cDoi)
    assertEquals(d.outcome, MatchOutcome.Rejected)
    assert(d.reasons.contains("path:" + MatchPath.ExactId.wire), d.reasons.toString)
    assert(d.reasons.contains("id_differs:doi"), d.reasons.toString)
    assert(!d.reasons.exists(_.startsWith("score:")), "a pair with different DOIs is never scored")
    val a = r.assignments
    assertNotEquals(a(wD1.workId).canonicalId, a(wO1.workId).canonicalId)
  }

  test("P5-4 v2: no probabilistic score is produced for the id_differs pairs (summary counts)") {
    val s = resolve(chain54, v2, s2).summary("decisionsByKindPathOutcome")
    assertEquals(s("researcher")("exact_id")("REJECTED").num.toInt, 1)
    assertEquals(s("work")("exact_id")("REJECTED").num.toInt, 1)
    // the only scored researcher pair is the OpenAlex one, and it merged on its score
    assertEquals(s("researcher")("probabilistic")("ACCEPTED").num.toInt, 1)
    assert(!s("work").obj.contains("probabilistic"), s("work").toString)
  }

  test("P5-4 v2: other namespaces are not decided by the exact rule: OpenAlex IDs are scored") {
    val d = resolve(chain54, v2, s2).of(cOpenAlex)
    assertEquals(d.outcome, MatchOutcome.Accepted)
    assert(d.reasons.contains("path:probabilistic"), d.reasons.toString)
    assert(d.reasons.exists(_.startsWith("score:")), d.reasons.toString)
    assert(!d.reasons.exists(_.startsWith("id_differs")), d.reasons.toString)
  }

  test("P5-4 failing variant: under v1 the same pairs are CONFLICT, not REJECTED") {
    val r = resolve(chain54, v1, s1)
    assertEquals(r.of(cOrcid).outcome, MatchOutcome.Conflict)
    assert(r.of(cOrcid).reasons.exists(_.startsWith("id_conflict:orcid")))
    assertEquals(r.of(cDoi).outcome, MatchOutcome.Conflict)
  }

  test("P5-4 failing variant: v2 with rules.idDiffersRejects off gives CONFLICT, not REJECTED") {
    val off = v2.copy(rules = v2.rules.copy(idDiffersRejects = false))
    val r = resolve(chain54, off, s2)
    assertEquals(r.of(cOrcid).outcome, MatchOutcome.Conflict)
    assertEquals(r.of(cDoi).outcome, MatchOutcome.Conflict)
  }

  // ----- P5-10 ----------------------------------------------------------------------------------

  private val oSplit = orcid("000500000000031") // OpenAlex split one person: one family name
  private val oMixed = orcid("000500000000032") // openalex-only clash, but three family names
  private val oBoth = orcid("000500000000033") // clashes on openalex and on orcid
  private val oOnly = orcid("000500000000034") // clashes on orcid alone
  private val oDbl = orcid("000500000000035") // clashes on dblpname
  private val oTrunc = orcid("000500000000036") // openalex-only but truncated

  private def oa(rec: String, name: String, orc: String, n: Int) =
    mention(rec, name, List(orc, "openalex:A" + n))

  private val a1 = oa("a1", "Wei Wang", oSplit, 1)
  private val a2 = oa("a2", "W. Wang", oSplit, 2)
  private val b1 = oa("b1", "Ann Lee", oMixed, 3)
  private val b2 = oa("b2", "Bob Chen", oMixed, 4)
  private val b3 = oa("b3", "Cy Park", oMixed, 5)
  private val c1 = oa("c1", "Dee Fox", oBoth, 6)
  private val c2 = oa("c2", "D. Fox", oBoth, 7)
  private val d1 = oa("d1", "Eli Gray", oOnly, 8)
  private val d2 = oa("d2", "E. Gray", oOnly, 9)
  private val e1 = oa("e1", "Fay Hill", oDbl, 10)
  private val e2 = oa("e2", "F. Hill", oDbl, 11)
  private val t1 = oa("t1", "Hal Moss", oTrunc, 12)
  private val t2 = oa("t2", "H. Moss", oTrunc, 13)
  private val ms = List(a1, a2, b1, b2, b3, c1, c2, d1, d2, e1, e2, t1, t2)

  // The pair features are the name-only base: the score is about 0.69, in the unresolved band, so an
  // ACCEPTED outcome can come only from the exact group, never from the score.
  private def band(x: Mn, y: Mn, k: String) = candidate(x.id, y.id, "rk1|0|" + k, feats())

  private val cSplit = band(a1, a2, "split")
  private val cMixed = band(b1, b2, "mixed")
  private val cBoth = band(c1, c2, "both")
  private val cOnly = band(d1, d2, "only")
  private val cDbl = band(e1, e2, "dbl")
  private val cTrunc = band(t1, t2, "trunc")

  private val conflicts = List(
    mentionGroup(oSplit, List(a1, a2), List("openalex")),
    mentionGroup(oMixed, List(b1, b2, b3), List("openalex")),
    mentionGroup(oBoth, List(c1, c2), List("openalex", "orcid")),
    mentionGroup(oOnly, List(d1, d2), List("orcid")),
    mentionGroup(oDbl, List(e1, e2), List("dblpname")),
    group(
      oTrunc,
      List(t1, t2).map(x => EntityKind.MentionEntity -> x.id),
      List("openalex"),
      Some(40)
    )
  )

  private val chain510 = writeChain(
    tempDir("er-int-p510"),
    ms,
    conflicts = conflicts,
    candidates = List(cSplit, cMixed, cBoth, cOnly, cDbl, cTrunc)
  )

  test(
    "P5-10 v2: an ORCID group that clashes only on openalex gives a must-link: ACCEPTED, one cluster"
  ) {
    val r = resolve(chain510, v2, s2)
    val d = r.of(cSplit)
    assertEquals(d.outcome, MatchOutcome.Accepted)
    assert(d.reasons.contains("path:" + MatchPath.ExactId.wire), d.reasons.toString)
    val a = r.assignments
    assertEquals(a(a1.id).canonicalId, a(a2.id).canonicalId)
    assertEquals(a(a1.id).clusterSize, 2)
    assertEquals(a(a1.id).matchPath, MatchPath.ExactId)
    assertEquals(r.counter("exact.openalex_only_conflict.groups"), 2L) // split and mixed
  }

  test(
    "P5-10 + P5-6 v2: such a group that spans too many family names is UNRESOLVED, no must-link"
  ) {
    val r = resolve(chain510, v2, s2)
    val d = r.of(cMixed)
    assertEquals(d.outcome, MatchOutcome.Unresolved)
    assert(d.reasons.contains("suspect_identifier:" + oMixed), d.reasons.toString)
    val a = r.assignments
    assertEquals(List(b1, b2, b3).map(x => a(x.id).clusterSize), List(1, 1, 1))
    assertEquals(r.counter("exact.suspect.groups.orcid"), 1L)
    // P5-6 failing variant: with a higher family-name limit the same group is trusted
    val lenient = resolve(chain510, v2, s2.copy(maxFamilyNameKeysPerIdGroup = 5))
    assertEquals(lenient.of(cMixed).outcome, MatchOutcome.Accepted)
  }

  test(
    "P5-10 v2: a group that clashes on orcid, or on dblpname, gives no must-link and stays CONFLICT"
  ) {
    val r = resolve(chain510, v2, s2)
    List(cBoth, cOnly, cDbl).foreach { c =>
      val d = r.of(c)
      assertEquals(d.outcome, MatchOutcome.Conflict, c.candidateId)
      assert(d.reasons.exists(_.startsWith("exact_group_conflict:")), d.reasons.toString)
    }
    val a = r.assignments
    // no cluster of two: the members stay singletons (they share an ORCID, so a shared canonical ID
    // is by the E7 canonical order, not a merge)
    List(c1, c2, d1, d2, e1, e2).foreach(x => assertEquals(a(x.id).clusterSize, 1, x.id))
  }

  test("P5-10 v2: a truncated openalex-only group is never read as complete") {
    val r = resolve(chain510, v2, s2)
    val d = r.of(cTrunc)
    assertNotEquals(d.outcome, MatchOutcome.Accepted)
    val a = r.assignments
    assertEquals((a(t1.id).clusterSize, a(t2.id).clusterSize), (1, 1))
  }

  test("P5-10 failing variant: under v1 the openalex-only group is a CONFLICT") {
    val r = resolve(chain510, v1, s1)
    assertEquals(r.of(cSplit).outcome, MatchOutcome.Conflict)
    assertEquals(r.counter("exact.openalex_only_conflict.groups"), 0L)
    val a = r.assignments
    assertEquals((a(a1.id).clusterSize, a(a2.id).clusterSize), (1, 1))
  }

  test("P5-10 failing variant: v2 with openAlexOnlyConflictIsComplete off gives CONFLICT") {
    val off = v2.copy(rules = v2.rules.copy(openAlexOnlyConflictIsComplete = false))
    val r = resolve(chain510, off, s2)
    assertEquals(r.of(cSplit).outcome, MatchOutcome.Conflict)
    assertEquals(r.counter("exact.openalex_only_conflict.groups"), 0L)
  }
}
