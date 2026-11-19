package org.scholarchain.entityresolution

import org.scholarchain.core._
import org.scholarchain.entityresolution.exact.ExactLinks
import org.scholarchain.entityresolution.model._
import org.scholarchain.entityresolution.policy.Policy
import org.scholarchain.entityresolution.resolve.{Decider, Decisions}
import org.scholarchain.entityresolution.scoring.Scorer

import TestData.World

class DeciderSpec extends munit.FunSuite {

  private val policy = Policy.loadResource()
  private val chain = World.build(TestData.tempDir("er-decider"))
  private val counters = new Counters
  private val exact = new ExactLinks
  exact.load(
    chain.exactMatches,
    chain.exactConflicts,
    chain.exactTruncated,
    chain.oversizeGroups,
    counters
  )
  private val mentions =
    org.scholarchain.entityresolution.load.Tables.loadMentions(chain.mentionDirs, counters)
  private val teams = org.scholarchain.entityresolution.load.Tables
    .loadTeams(chain.teams, exact.multiWorkMembers, counters)
  private val decider = new Decider(new Scorer(policy), mentions, exact, teams, None, counters)

  private def decide(i: Int) = decider.decide(World.candidates(i))

  test("only complete groups are must-link; conflict and truncated groups make no edge") {
    assertEquals(counters.get("exact.complete.groups.doi"), 1L)
    assertEquals(counters.get("exact.complete.groups.dblpname"), 2L)
    assertEquals(counters.get("exact.conflict.groups.orcid"), 1L)
    assertEquals(counters.get("exact.truncated.groups.dblpname"), 1L)
    // doi group: 3 works -> 2 star edges; two dblpname groups of 2 -> 1 edge each
    assertEquals(exact.edges.size, 4)
    val inEdges = exact.edges.flatMap(e => List(exact.index.name(e.a), exact.index.name(e.b))).toSet
    assert(
      !inEdges.contains(World.dm7.id) && !inEdges.contains(World.tm1.id) && !inEdges.contains(
        World.tm3.id
      )
    )
    // the evicted member of the truncated group is known as a member of it
    assertEquals(exact.truncatedKeys(World.tm3.id), List("dblpname:Wei Wang"))
    assertEquals(exact.conflictKeys(World.dm7.id), List("orcid:0000-0002-1825-0097"))
    assertEquals(counters.get("exact.truncated.members.dblpname"), 3L)
    assertEquals(counters.get("exact.evicted.members.dblpname"), 1L)
  }

  test("path 2: same work, same author position, compatible names is accepted") {
    val d = decide(0)
    assertEquals(d.outcome, MatchOutcome.Accepted)
    assertEquals(d.path, MatchPath.DeterministicBibliographic)
    assert(d.reasons.exists(_.contains("same_position")))
  }

  test("path 2: positions differ but a compatible name is unique on each side") {
    val d = decide(1)
    assertEquals(d.outcome, MatchOutcome.Accepted)
    assertEquals(d.path, MatchPath.DeterministicBibliographic)
    assert(d.reasons.exists(_.contains("unique_compatible_name")))
  }

  test("path 2 does not apply when names are incompatible or the works are not the same work") {
    // Bob Lee vs Robert Lee: initials differ, so it goes to path 3
    val cmp = TestData.candidate(World.dm2.id, World.cm2.id, "k", TestData.feats())
    val d = decider.decide(cmp)
    assertEquals(d.path, MatchPath.Probabilistic)
    // same names, but works that no exact group joins
    val other = TestData.candidate(World.dm4.id, World.om4.id, "k2", TestData.feats())
    assertEquals(decider.decide(other).path, MatchPath.Probabilistic)
    assertEquals(decider.deterministic(World.dm4.id, World.om4.id), None)
  }

  test("path 2 needs unique compatible names when positions differ") {
    // a team where the compatible name appears twice on one side is not accepted
    val dup = Map(
      World.wD1.workId -> Vector((0, "Bob Lee"), (1, "Bob Lee 0001")),
      World.wO1.workId -> Vector((0, "Bob Lee"), (1, "Jane Smith"))
    )
    val d2 = new Decider(new Scorer(policy), mentions, exact, dup, None, new Counters)
    assertEquals(d2.deterministic(World.dm2.id, World.om2.id), None)
  }

  test("path 3: accepted, rejected and unresolved by score, thresholds from the policy") {
    val acc = decide(2)
    assertEquals((acc.outcome, acc.path), (MatchOutcome.Accepted, MatchPath.Probabilistic))
    assert(acc.score.exists(_ >= policy.acceptThreshold))
    val rej = decide(3)
    assertEquals((rej.outcome, rej.path), (MatchOutcome.Rejected, MatchPath.Probabilistic))
    assert(rej.score.exists(_ <= policy.rejectThreshold))
    val unr = decide(4)
    assertEquals((unr.outcome, unr.path), (MatchOutcome.Unresolved, MatchPath.Probabilistic))
    assert(unr.reasons.contains("in_unresolved_band"))
  }

  test("authoritative identifiers that disagree give a CONFLICT and are never scored") {
    val d = decide(5)
    assertEquals(d.outcome, MatchOutcome.Conflict)
    assertEquals(d.score, None)
    assert(d.reasons.exists(_.startsWith("id_conflict:orcid")))
    val w = decide(9)
    assertEquals(w.outcome, MatchOutcome.Conflict)
    assert(w.reasons.exists(_.contains("doi")))
  }

  test("two members of one conflict group are a CONFLICT whatever their features say") {
    val d = decide(6)
    assertEquals(d.outcome, MatchOutcome.Conflict)
    assert(d.reasons.exists(_.startsWith("exact_group_conflict:orcid:")))
  }

  test("a pair in a truncated group is not merged by the group; its own evidence counts") {
    val c = TestData.candidate(World.tm1.id, World.tm2.id, "k3", TestData.feats())
    val d = decider.decide(c)
    assertEquals(d.outcome, MatchOutcome.Rejected) // name-only score
    assert(d.reasons.contains("exact_group_truncated:dblpname:Wei Wang"))
  }

  test("a candidate whose endpoints are in one complete exact group is accepted on path 1") {
    // a mention and its dblp person: the decider only needs the group
    val c = World.candidates(0).copy(leftId = World.dm1.id, rightId = World.homeJS)
    val d = decider.decide(c)
    assertEquals((d.outcome, d.path), (MatchOutcome.Accepted, MatchPath.ExactId))
  }

  test("the decision record sets chosenId only on ACCEPTED, and only to a candidate endpoint") {
    World.candidates.foreach { c =>
      val d = decider.decide(c)
      val rec = Decisions.record(c, d, policy.policyVersion, TestData.RunId)
      assertEquals(rec.outcome, d.outcome)
      assertEquals(Wire.read[MatchDecision](Wire.write(rec)).isRight, true, rec.toString)
      if (rec.outcome == MatchOutcome.Accepted)
        assert(rec.chosenId.exists(x => x == c.leftId || x == c.rightId))
      else assertEquals(rec.chosenId, None)
      assert(rec.reasons.contains("candidate:" + c.candidateId))
      assert(rec.reasons.contains("path:" + d.path.wire))
      assertEquals(rec.provenance.policyVersion, policy.policyVersion)
    }
  }
}
