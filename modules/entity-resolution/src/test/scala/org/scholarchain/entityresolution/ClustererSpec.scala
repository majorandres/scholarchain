package org.scholarchain.entityresolution

import org.scholarchain.core._
import org.scholarchain.entityresolution.clustering._
import org.scholarchain.entityresolution.model._

import scala.util.Random

class ClustererSpec extends munit.FunSuite {

  private val pv = "er-policy-v1"
  private val OrcA = "orcid:0000-0002-1825-0097"
  private val OrcB = "orcid:0000-0001-5109-3700"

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
    val byId = recs.map(r => r.id -> r).toMap
    val attrs: String => NodeAttrs = id => Clusterer.attrsOf(id, byId.get(id), None)
    def edge(
        score: Double,
        tie: String,
        a: String,
        b: String,
        path: MatchPath = MatchPath.Probabilistic
    ): Edge =
      Edge(
        score,
        tie,
        index.idOf(a),
        index.idOf(b),
        path,
        Some("sc-decision:v1:" + tie.padTo(64, '0').take(64))
      )
    def run(edges: Seq[Edge]): ClusterResult = new Clusterer(index, attrs).run(edges)
  }

  test("two different ORCIDs are never merged, and the later edge becomes the conflict") {
    val a = mention(1, "w1", List(OrcA))
    val b = mention(2, "w2", Nil)
    val c = mention(3, "w3", List(OrcB))
    val f = new Fixture(List(a, b, c))
    val r = f.run(List(f.edge(0.95, "x1", a.id, b.id), f.edge(0.95, "x2", b.id, c.id)))
    assertEquals(r.demoted.map(_.reason), List("two_orcids"))
    assertEquals(r.demoted.head.edge.tie, "x2")
    assertEquals(r.uf.find(f.index.idOf(a.id)), r.uf.find(f.index.idOf(b.id)))
    assertNotEquals(r.uf.find(f.index.idOf(b.id)), r.uf.find(f.index.idOf(c.id)))
  }

  test("equal scores are broken by candidate ID in byte order, whatever the input order") {
    val a = mention(1, "w1", List(OrcA))
    val b = mention(2, "w2", Nil)
    val c = mention(3, "w3", List(OrcB))
    val f = new Fixture(List(a, b, c))
    val e1 = f.edge(0.9, "sc-candidate:v1:" + "1" * 64, a.id, b.id)
    val e2 = f.edge(0.9, "sc-candidate:v1:" + "2" * 64, b.id, c.id)
    // "1..." sorts first, so (a,b) merges and (b,c) is demoted
    val one = f.run(List(e2, e1))
    assertEquals(one.demoted.map(_.edge.tie), List(e2.tie))
    // swap the ties: now (b,c) merges first and (a,b) is demoted
    val s1 = e1.copy(tie = "sc-candidate:v1:" + "3" * 64)
    val two = f.run(List(s1, e2))
    assertEquals(two.demoted.map(_.edge.tie), List(s1.tie))
    // any shuffle gives the same result
    val rnd = new Random(7)
    (1 to 10).foreach { _ =>
      val shuffled = rnd.shuffle(List(e1, e2))
      assertEquals(f.run(shuffled).demoted.map(_.edge.tie), one.demoted.map(_.edge.tie))
    }
  }

  test("a higher score is unioned before a lower one") {
    val a = mention(1, "w1", List(OrcA))
    val b = mention(2, "w2", Nil)
    val c = mention(3, "w3", List(OrcB))
    val f = new Fixture(List(a, b, c))
    val r = f.run(List(f.edge(0.92, "a", a.id, b.id), f.edge(0.99, "z", b.id, c.id)))
    // (b,c) has the higher score, so it merges and (a,b) is the conflict, despite its smaller tie
    assertEquals(r.demoted.map(_.edge.tie), List("a"))
  }

  test("two different dblp homepages are never merged") {
    val a = mention(1, "w1", Nil)
    val b = mention(2, "w2", Nil)
    val h1 = "dblp:homepages/a/One"
    val h2 = "dblp:homepages/b/Two"
    val f = new Fixture(List(a, b), List(h1, h2))
    val r = f.run(
      List(
        f.edge(1.0, "e1", a.id, h1, MatchPath.ExactId),
        f.edge(1.0, "e2", b.id, h2, MatchPath.ExactId),
        f.edge(0.97, "p", a.id, b.id)
      )
    )
    assertEquals(r.demoted.map(_.reason), List("two_dblp_homepages"))
  }

  test("two different OpenAlex author IDs are never merged") {
    val a = mention(1, "w1", List("openalex:A1"))
    val b = mention(2, "w2", List("openalex:A2"))
    val f = new Fixture(List(a, b))
    val r = f.run(List(f.edge(0.99, "p", a.id, b.id)))
    assertEquals(r.demoted.map(_.reason), List("two_openalex_author_ids"))
  }

  test("two mentions of the same source work are never merged") {
    val a = mention(1, "dblp:conf/x/Y20", Nil)
    val b = mention(2, "dblp:conf/x/Y20", Nil)
    val f = new Fixture(List(a, b))
    val r = f.run(List(f.edge(0.99, "p", a.id, b.id)))
    assertEquals(r.demoted.map(_.reason), List("same_source_work"))
  }

  test("an edge inside a cluster is merged trivially and is not a conflict") {
    val a = mention(1, "w1", Nil)
    val b = mention(2, "w2", Nil)
    val c = mention(3, "w3", Nil)
    val f = new Fixture(List(a, b, c))
    val r = f.run(
      List(
        f.edge(0.99, "1", a.id, b.id),
        f.edge(0.98, "2", b.id, c.id),
        f.edge(0.97, "3", a.id, c.id)
      )
    )
    assertEquals(r.demoted, Nil)
    assertEquals(r.clusterOf(f.index.idOf(a.id)).entities, 3)
  }

  test("works: two DOIs, or two works of one source, are never merged") {
    def w(id: String, src: SourceType, ext: List[String]) = WorkRec(id, src, ext)
    val w1 = w("dblp:conf/a/1", SourceType.Dblp, List("doi:10.1000/a"))
    val w2 = w("openalex:W2", SourceType.OpenAlex, List("doi:10.1000/b"))
    val w3 = w("sc-work:v1:" + "3" * 64, SourceType.OpenAlex, Nil)
    val w4 = w("sc-work:v1:" + "4" * 64, SourceType.OpenAlex, Nil)
    val index = new IdIndex
    List(w1, w2, w3, w4).foreach(x => index.idOf(x.id))
    val by = List(w1, w2, w3, w4).map(x => x.id -> x).toMap
    val attrs: String => NodeAttrs = id => Clusterer.attrsOf(id, None, by.get(id))
    def e(tie: String, a: WorkRec, b: WorkRec) =
      Edge(0.99, tie, index.idOf(a.id), index.idOf(b.id), MatchPath.Probabilistic, None)
    assertEquals(
      new Clusterer(index, attrs).run(List(e("1", w1, w2))).demoted.map(_.reason),
      List("two_dois")
    )
    val same = new Clusterer(index, attrs).run(List(e("1", w3, w4)))
    assertEquals(same.demoted.map(_.reason), List("same_source_dataset"))
  }

  test("the canonical researcher ID follows dblp, ORCID, OpenAlex, then the smallest member") {
    def data(id1: List[String], id2: List[String], id3: List[String], min: String) =
      ClusterData(PairKind.Researcher, id1.toSet, id2.toSet, id3.toSet, Set.empty, 2, Some(min))
    val h = "dblp:homepages/a/One"
    assertEquals(Clusterer.canonical(data(List(h), List(OrcA), List("openalex:A1"), "m"), pv), h)
    assertEquals(Clusterer.canonical(data(Nil, List(OrcA), List("openalex:A1"), "m"), pv), OrcA)
    assertEquals(Clusterer.canonical(data(Nil, Nil, List("openalex:A1"), "m"), pv), "openalex:A1")
    val m1 = StableIds.mentionId(SourceType.Dblp, "s", "r1", 0)
    val hashed = Clusterer.canonical(data(Nil, Nil, Nil, m1), pv)
    assertEquals(hashed, StableIds.researcherIdFromIdentity(pv, List(m1)))
    assert(Ids.isResearcherId(hashed))
  }

  test("the canonical work ID follows DOI, DBLP key, OpenAlex ID, then the smallest member") {
    def data(id1: List[String], id2: List[String], id3: List[String]) =
      ClusterData(
        PairKind.Work,
        id1.toSet,
        id2.toSet,
        id3.toSet,
        Set.empty,
        2,
        Some("sc-work:v1:" + "0" * 64)
      )
    assertEquals(
      Clusterer.canonical(data(List("doi:10.1/a"), List("dblp:conf/a/1"), List("openalex:W1")), pv),
      "doi:10.1/a"
    )
    assertEquals(
      Clusterer.canonical(data(Nil, List("dblp:conf/a/1"), List("openalex:W1")), pv),
      "dblp:conf/a/1"
    )
    assertEquals(Clusterer.canonical(data(Nil, Nil, List("openalex:W1")), pv), "openalex:W1")
    assertEquals(Clusterer.canonical(data(Nil, Nil, Nil), pv), "sc-work:v1:" + "0" * 64)
  }

  test("path rank orders exact before deterministic before probabilistic before adjudicated") {
    val ranks = List(
      MatchPath.ExactId,
      MatchPath.DeterministicBibliographic,
      MatchPath.Probabilistic,
      MatchPath.LlmAdjudicated
    ).map(Clusterer.rank)
    assertEquals(ranks, ranks.sorted)
    assertEquals(ranks.distinct.size, 4)
  }
}
