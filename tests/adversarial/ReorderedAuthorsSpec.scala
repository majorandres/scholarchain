package org.scholarchain.tests

import org.scholarchain.core.{
  AuthorMention,
  ByteOrder,
  CoauthorPairCandidate,
  MatchOutcome,
  SourceType,
  WorkRecord
}
import org.scholarchain.entityresolution.keys.{MatchFeatures, WorkProfile}
import org.scholarchain.hadoop.C
import org.scholarchain.tests.AdvSupport.{
  chain,
  dblpDocument,
  inproc,
  localConf,
  params,
  read,
  writeLatin1,
  Chain
}

/** Phase 11, row 4b: reordered author lists (spec category "Common author names and reordered
  * author lists").
  *
  * Part (i), Hadoop (J01, J07, J08). Requirements:
  *   - RO-1 the same authors in another order give the same set of unordered author pairs, by name;
  *   - RO-2 every pair is canonical (researcherA before researcherB in byte order) and is no
  *     self-pair, whatever the order of the authors;
  *   - RO-3 positions travel with their mention: `positionA` is the position of `researcherA`'s
  *     mention, `positionB` of `researcherB`'s, in the order the record printed;
  *   - RO-4 one DBLP key is one work: the same key twice with the authors reversed is one work, the
  *     later record wins, and no pair is lost or doubled.
  *
  * Part (ii), entity resolution: characterisation of the CURRENT behaviour only (decision A8: no
  * change under the entity-resolution module is possible in this course). Two works with the same
  * title and year, no shared identifier, whose author lists are reversed.
  */
class ReorderedAuthorsSpec extends SerialSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(900, "s")

  private val Ann = "Ann Alpha"
  private val Bob = "Bob Beta"
  private val Cyd = "Cyd Gamma"
  private val Dee = "Dee Delta"
  private val forward = List(Ann, Bob, Cyd, Dee)
  private val reversed = forward.reverse

  private def run(label: String, records: List[String]): Chain = {
    val dir = AdvSupport.tempDir("reorder-" + label)
    val f = writeLatin1(dir.resolve("in").resolve("r.xml"), dblpDocument(records*))
    chain(dir, List(f.toString), params(dir, "reorder-" + label), localConf(dir))
  }

  /** The unordered name pairs of one work, from the pair records and the mentions. */
  private def namePairs(c: Chain, workId: String): List[Set[String]] = {
    val names =
      read[AuthorMention](c.j01, "author-mentions").map(m => m.mentionId -> m.rawName).toMap
    read[CoauthorPairCandidate](c.j08, "coauthor-pairs")
      .filter(_.workId == workId)
      .map(p => Set(names(p.researcherA), names(p.researcherB)))
  }

  private lazy val two: Chain = run(
    "two",
    List(
      inproc("conf/ro/A", forward, title = "Same Paper", booktitle = Some("RO")),
      inproc("conf/ro/B", reversed, title = "Same Paper", booktitle = Some("RO"))
    )
  )

  private val allPairs: Set[Set[String]] =
    forward.combinations(2).map(_.toSet).toSet

  test("RO-1 the same authors in reversed order give the same unordered name pairs") {
    val a = namePairs(two, "dblp:conf/ro/A")
    val b = namePairs(two, "dblp:conf/ro/B")
    assertEquals(a.size, 6, "4 authors give 6 pairs")
    assertEquals(b.size, 6)
    assertEquals(a.toSet, allPairs)
    assertEquals(b.toSet, allPairs)
    assertEquals(a.distinct.size, a.size, "no pair twice (forward)")
    assertEquals(b.distinct.size, b.size, "no pair twice (reversed)")
    assertEquals(two.j08.counter(C.SelfPairsDropped), 0L)
  }

  test("RO-2 every pair is canonical and no pair is a self-pair, in either order") {
    val ps = read[CoauthorPairCandidate](two.j08, "coauthor-pairs")
    assertEquals(ps.size, 12)
    ps.foreach { p =>
      assert(ByteOrder.compare(p.researcherA, p.researcherB) < 0, "not canonical: " + p)
      assertNotEquals(p.researcherA, p.researcherB)
    }
  }

  test("RO-3 positions travel with their mention: the order printed by each record") {
    val ms = read[AuthorMention](two.j01, "author-mentions")
    val byId = ms.map(m => m.mentionId -> m).toMap
    val printed = Map("dblp:conf/ro/A" -> forward, "dblp:conf/ro/B" -> reversed)
    read[CoauthorPairCandidate](two.j08, "coauthor-pairs").foreach { p =>
      val a = byId(p.researcherA)
      val b = byId(p.researcherB)
      assertEquals(a.workId, p.workId)
      assertEquals(b.workId, p.workId)
      assertEquals(p.positionA, a.position, "positionA is the position of researcherA's mention")
      assertEquals(p.positionB, b.position, "positionB is the position of researcherB's mention")
      assertEquals(
        printed(p.workId)(a.position),
        a.rawName,
        "mention position names the author printed there"
      )
      assertEquals(printed(p.workId)(b.position), b.rawName)
    }
  }

  test(
    "RO-3 the two works are two works (different keys), each with all authors and the team in print order"
  ) {
    val works = read[WorkRecord](two.j01, "works").map(_.workId).toSet
    assertEquals(works, Set("dblp:conf/ro/A", "dblp:conf/ro/B"))
    val teams = AdvSupport.Out.teams(two.j07).map(t => t.workId -> t.rawNames).toMap
    assertEquals(teams("dblp:conf/ro/A"), forward)
    assertEquals(teams("dblp:conf/ro/B"), reversed)
  }

  test(
    "RO-4 the same key twice with the authors reversed is one work, later record wins, no pair lost"
  ) {
    val c = run(
      "same-key",
      List(
        inproc("conf/ro/S", forward, title = "One Paper", mdate = "2024-01-01"),
        inproc("conf/ro/S", reversed, title = "One Paper", mdate = "2024-06-01")
      )
    )
    val works = read[WorkRecord](c.j01, "works").map(_.workId)
    assertEquals(works, List("dblp:conf/ro/S"))
    val ms = read[AuthorMention](c.j01, "author-mentions")
    assertEquals(ms.size, 4, "one set of mentions, from one record")
    assertEquals(
      ms.sortBy(_.position).map(_.rawName),
      reversed,
      "the later mdate (reversed list) wins"
    )
    val ps = namePairs(c, "dblp:conf/ro/S")
    assertEquals(ps.size, 6)
    assertEquals(ps.toSet, allPairs)
    assert(
      c.j01.counter(C.DuplicateRecords) + c.j01.counter(C.ConflictRecords) >= 1L,
      "the second record of the key is counted: " + c.j01.counters.filter(_._2 > 0)
    )
  }

  // ------------------------------------------------------------------ part (ii): ER, as is

  private def workProfile(authors: List[String]) =
    WorkProfile("Streaming Graph Analytics at Scale", Some(2021), Some("RO"), authors, Nil)

  test(
    "RO-5 ER (current behaviour, known limit under A8): reversed authors flip first-author equality, the rest holds"
  ) {
    val f = MatchFeatures.workFeatures(workProfile(forward), workProfile(reversed))
    // the feature that flips, and the ones that hold
    assertEquals(f("f1.first_author_key_equal"), 0.0)
    assertEquals(f("f1.author_key_jaccard"), 1.0)
    assertEquals(f("f1.author_count_equal"), 1.0)
    assertEquals(f("f1.title_exact"), 1.0)
    assertEquals(f("f1.year_distance"), 0.0)
    // the control: the same order keeps first-author equality
    val same = MatchFeatures.workFeatures(workProfile(forward), workProfile(forward))
    assertEquals(same("f1.first_author_key_equal"), 1.0)
  }

  test(
    "RO-6 ER (current behaviour, A8): the two works with reversed authors are decided by the policy, never a conflict, never merged with a third work"
  ) {
    val wa = ErFx.work(
      "dblp:conf/ro/Ea",
      "Streaming Graph Analytics at Scale",
      2021,
      List("dblp:conf/ro/Ea"),
      SourceType.Dblp,
      ErFx.Dblp,
      "conf/ro/Ea"
    )
    val wb = ErFx.work(
      "openalex:W5001",
      "Streaming Graph Analytics at Scale",
      2021,
      List("openalex:W5001"),
      SourceType.OpenAlex,
      ErFx.OpenAlex,
      "W5001"
    )
    val wc = ErFx.work(
      "openalex:W5002",
      "A Completely Different Title About Something Else",
      2021,
      List("openalex:W5002"),
      SourceType.OpenAlex,
      ErFx.OpenAlex,
      "W5002"
    )
    val feats = MatchFeatures.workFeatures(workProfile(forward), workProfile(reversed))
    val cand = ErFx.candidate(wa.workId, wb.workId, "wk1|2021|stream", feats)
    val other = ErFx.candidate(
      wa.workId,
      wc.workId,
      "wk1|2021|other",
      MatchFeatures.workFeatures(
        workProfile(forward),
        WorkProfile(
          "A Completely Different Title About Something Else",
          Some(2021),
          Some("RO"),
          reversed,
          Nil
        )
      )
    )
    val c = ErFx.writeChain(
      ErFx.tempDir("er-reorder"),
      Nil,
      List(wa, wb, wc),
      candidates = List(cand, other)
    )
    List("v1" -> (ErFx.v1, ErFx.s1), "v2" -> (ErFx.v2, ErFx.s2)).foreach {
      case (label, (pol, st)) =>
        val r = ErFx.resolve(c, pol, st)
        val d = r.of(cand)
        // Characterised, not wished for: the observed outcome is recorded here so a change shows.
        // Observed under both policies: ACCEPTED on the probabilistic path (score 0.9866), because
        // the title, the year and the author set agree and only first-author equality flips. A known
        // limit (A8), not a defect to fix here: if the policy ever changes, this assertion shows it.
        assertEquals(d.outcome, MatchOutcome.Accepted, label)
        assert(d.reasons.contains("path:probabilistic"), d.reasons.toString)
        assertNotEquals(d.outcome, MatchOutcome.Conflict, label)
        // a different title is never merged, whatever the author order
        val d2 = r.of(other)
        assertNotEquals(
          d2.outcome,
          MatchOutcome.Accepted,
          label + ": different titles must not merge"
        )
    }
  }
}
