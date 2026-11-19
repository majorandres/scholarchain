package org.scholarchain.tests

import org.scholarchain.core.*
import org.scholarchain.tests.ErFx.*

/** Requirements E6 path 1 and E7 (cannot-links), phase 05 Part B1 item 1: conflicting authoritative
  * evidence is never merged. Every pair below has features that score far above the accept
  * threshold, so a merge could come only from the scorer: the tests fail if a conflict group, a
  * cannot-link or an identifier clash were ignored. A control pair with the same strong evidence
  * and no conflict is ACCEPTED, which shows that the strong score does merge when nothing
  * conflicts.
  *
  * Both policies are run: the rule holds in v1 and in v2.
  */
class ErConflictNeverMergesSpec extends munit.FunSuite {

  private val oConflict = orcid("000300000000011")
  private val oA = orcid("000300000000012")
  private val oB = orcid("000300000000013")

  // a J04 conflict group on an ORCID key: two mentions that the group says are in conflict
  private val cg1 = mention("cg1", "Dee Fox", List(oConflict))
  private val cg2 = mention("cg2", "Dee Fox", List(oConflict))
  // a J04 conflict group on a dblpname key
  private val dg1 = mention("dg1", "Gus Ito")
  private val dg2 = mention("dg2", "Gus Ito")
  // two different dblp homepages, joined only by a strong score
  private val hp1 = mention("hp1", "Jane Smith")
  private val hp2 = mention("hp2", "Jane Smith 0002")
  private val homeA = "dblp:homepages/s/JaneSmith"
  private val homeB = "dblp:homepages/s/JaneSmith2"
  // two different ORCIDs on the mentions, bridged by a mention without any ID
  private val ob1 = mention("ob1", "Ann Lee", List(oA))
  private val ob2 = mention("ob2", "Ann Lee")
  private val ob3 = mention("ob3", "Ann Lee", List(oB))
  // control: nothing conflicts
  private val k1 = mention("k1", "Ken Ono")
  private val k2 = mention("k2", "Ken Ono")

  private val mentions = List(cg1, cg2, dg1, dg2, hp1, hp2, ob1, ob2, ob3, k1, k2)

  private val cConflictGroup = candidate(cg1.id, cg2.id, "rk1|0|fox", strongResearcher())
  private val cDblpNameGroup = candidate(dg1.id, dg2.id, "rk1|0|ito", strongResearcher())
  private val cHomepages = candidate(hp1.id, hp2.id, "rk1|0|smith", strongResearcher())
  private val cOrcidBridge1 = candidate(ob1.id, ob2.id, "rk1|0|lee|1", strongResearcher())
  private val cOrcidBridge2 = candidate(ob2.id, ob3.id, "rk1|0|lee|2", strongResearcher())
  private val cControl = candidate(k1.id, k2.id, "rk1|0|ono", strongResearcher())

  // works: two DOIs bridged by a work that has none
  private val wA = work(
    "dblp:conf/a/One",
    "Streaming graph analytics",
    2020,
    List("dblp:conf/a/One", "doi:10.1000/wa"),
    SourceType.Dblp,
    Dblp,
    "conf/a/One"
  )
  private val wB = work(
    "doi:10.1000/wb",
    "Streaming graph analytics",
    2020,
    List("doi:10.1000/wb"),
    SourceType.Crossref,
    Crossref,
    "10.1000/wb"
  )
  private val wX = work(
    "openalex:W900",
    "Streaming graph analytics",
    2020,
    List("openalex:W900"),
    SourceType.OpenAlex,
    OpenAlex,
    "W900"
  )
  private val cWork1 = candidate(wA.workId, wX.workId, "wk1|0|stream|1", strongWork())
  private val cWork2 = candidate(wB.workId, wX.workId, "wk1|0|stream|2", strongWork())

  private val chain = writeChain(
    tempDir("er-int-conflict"),
    mentions,
    List(wA, wB, wX),
    matches = List(
      group(
        "dblpname:Jane Smith",
        List(EntityKind.MentionEntity -> hp1.id, EntityKind.ResearcherEntity -> homeA)
      ),
      group(
        "dblpname:Jane Smith 0002",
        List(EntityKind.MentionEntity -> hp2.id, EntityKind.ResearcherEntity -> homeB)
      )
    ),
    conflicts = List(
      mentionGroup(oConflict, List(cg1, cg2), List("dblpname")),
      mentionGroup("dblpname:Gus Ito", List(dg1, dg2), List("orcid"))
    ),
    candidates = List(
      cConflictGroup,
      cDblpNameGroup,
      cHomepages,
      cOrcidBridge1,
      cOrcidBridge2,
      cControl,
      cWork1,
      cWork2
    )
  )

  private def each(name: String)(body: Resolved => Unit): Unit = {
    test("policy v1: " + name)(body(resolve(chain, v1, s1)))
    test("policy v2: " + name)(body(resolve(chain, v2, s2)))
  }

  each(
    "control: a strong pair with no conflict is ACCEPTED and clustered (the score would merge)"
  ) { r =>
    val d = r.of(cControl)
    assertEquals(d.outcome, MatchOutcome.Accepted)
    val a = r.assignments
    assertEquals(a(k1.id).canonicalId, a(k2.id).canonicalId)
    assertEquals(a(k1.id).clusterSize, 2)
  }

  each("members of a J04 conflict group end as CONFLICT, in separate clusters") { r =>
    List(cConflictGroup, cDblpNameGroup).foreach { c =>
      val d = r.of(c)
      assertEquals(d.outcome, MatchOutcome.Conflict, c.candidateId)
      assert(d.reasons.exists(_.startsWith("exact_group_conflict:")), d.reasons.toString)
      assertEquals(d.chosenId, None)
      assert(d.reasons.contains("path:" + MatchPath.ExactId.wire))
    }
    val a = r.assignments
    // each member is its own cluster of one. (Two singletons that carry the same ORCID share the
    // ORCID as canonical ID by the E7 rule, so cluster size, not canonical ID, shows the split.)
    List(cg1, cg2, dg1, dg2).foreach { x =>
      assertEquals(a(x.id).clusterSize, 1, x.id)
      assertEquals(a(x.id).matchPath, MatchPath.Singleton, x.id)
    }
    assertNotEquals(a(dg1.id).canonicalId, a(dg2.id).canonicalId)
    assert(!r.accepted.exists(d => Set(d.leftId, d.rightId) == Set(cg1.id, cg2.id)))
  }

  each("E7: a strong-score edge between two dblp homepages is demoted to CONFLICT") { r =>
    val d = r.of(cHomepages)
    assertEquals(d.outcome, MatchOutcome.Conflict)
    assert(d.reasons.contains("cluster_cannot_link:two_dblp_homepages"), d.reasons.toString)
    val a = r.assignments
    assertEquals(a(hp1.id).canonicalId, homeA)
    assertEquals(a(hp2.id).canonicalId, homeB)
    assertEquals(r.counter("cluster.demoted.two_dblp_homepages"), 1L)
  }

  each("E7: two different ORCIDs are never in one cluster, even through a third mention") { r =>
    val a = r.assignments
    assertNotEquals(a(ob1.id).canonicalId, a(ob3.id).canonicalId)
    assertEquals(r.counter("cluster.demoted.two_orcids"), 1L)
    val demoted =
      List(cOrcidBridge1, cOrcidBridge2).map(r.of).filter(_.outcome == MatchOutcome.Conflict)
    assertEquals(demoted.size, 1)
    assert(
      demoted.head.reasons.contains("cluster_cannot_link:two_orcids"),
      demoted.head.reasons.toString
    )
    // the other edge merged, so the bridge mention sits with exactly one of the two ORCIDs
    assertEquals(
      Set(a(ob1.id).canonicalId, a(ob3.id).canonicalId).contains(a(ob2.id).canonicalId),
      true
    )
    assertEquals(Set(oA, oB), Set(a(ob1.id).canonicalId, a(ob3.id).canonicalId))
  }

  each("E7: two works with different DOIs are never in one cluster") { r =>
    val a = r.assignments
    assertNotEquals(a(wA.workId).canonicalId, a(wB.workId).canonicalId)
    assertEquals(r.counter("cluster.demoted.two_dois"), 1L)
    val states = List(cWork1, cWork2).map(r.of(_).outcome).toSet
    assertEquals(states, Set(MatchOutcome.Accepted, MatchOutcome.Conflict))
  }

  each("invariants: ACCEPTED endpoints share a canonical ID; CONFLICT never leaves them merged") {
    r =>
      val a = r.assignments
      val cands = List(
        cConflictGroup,
        cDblpNameGroup,
        cHomepages,
        cOrcidBridge1,
        cOrcidBridge2,
        cControl,
        cWork1,
        cWork2
      )
      cands.foreach { c =>
        val d = r.of(c)
        val same = a(c.leftId).canonicalId == a(c.rightId).canonicalId
        d.outcome match {
          case MatchOutcome.Accepted =>
            assert(same, "ACCEPTED must be one cluster: " + c.candidateId)
          case MatchOutcome.Conflict =>
            // the two group pairs are singletons; the homepage pair has two canonical IDs
            if (c == cConflictGroup || c == cDblpNameGroup)
              assertEquals((a(c.leftId).clusterSize, a(c.rightId).clusterSize), (1, 1))
            if (c == cHomepages) assert(!same, "CONFLICT must stay apart: " + c.candidateId)
          case _ => ()
        }
      }
  }

  test("v1 only: different authoritative IDs on a candidate are a CONFLICT (path 1), not scored") {
    val m1 = mention("id1", "Ann Lee", List(oA))
    val m2 = mention("id2", "Ann Lee", List(oB))
    val c = candidate(
      m1.id,
      m2.id,
      "rk1|0|lee|ids",
      strongResearcher("f1.id_orcid_conflict" -> 1.0, "f1.id_any_conflict" -> 1.0)
    )
    val ch = writeChain(tempDir("er-int-v1id"), List(m1, m2), candidates = List(c))
    val d = resolve(ch, v1, s1).of(c)
    assertEquals(d.outcome, MatchOutcome.Conflict)
    assert(d.reasons.exists(_.startsWith("id_conflict:orcid")), d.reasons.toString)
    assert(!d.reasons.exists(_.startsWith("score:")), "never scored")
  }
}
