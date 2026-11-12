package org.scholarchain.tests

import org.scholarchain.core.{AuthorMention, CanonicalResearcher, CoauthorPairCandidate, WorkRecord}
import org.scholarchain.hadoop.C
import org.scholarchain.tests.AdvSupport.*

/** Requirement ADV-3 (phase-04 spec gate, wave 2): missing and odd fields. A record without a title
  * or a key is rejected with its reason; a record that only lacks optional data (year, authors,
  * links, venue) is accepted and the gap is visible, never invented. J01, J07 and J08 run in a
  * chain.
  */
class MissingFieldsSpec extends SerialSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(600, "s")

  private def rec(
      tpe: String,
      key: String,
      body: String,
      mdate: Option[String] = Some("2024-01-01")
  ): String =
    "<" + tpe + mdate.map(m => " mdate=\"" + m + "\"").getOrElse("") + " key=\"" + key + "\">" +
      body + "</" + tpe + ">"

  private def a(name: String): String = "<author>" + name + "</author>"
  private val orcidOk = "0000-0002-1825-0097"
  private val orcidBadCheck = "0000-0002-1825-0098"

  private val records: List[String] = List(
    rec(
      "inproceedings",
      "conf/mf/NoYear",
      a("A One") + a("A Two") + "<title>No year</title><booktitle>MF</booktitle>"
    ),
    rec(
      "inproceedings",
      "conf/mf/BadYear",
      a("B One") + a("B Two") + "<title>Bad year</title><year>20x5</year><booktitle>MF</booktitle>"
    ),
    rec("inproceedings", "conf/mf/NoTitle", a("C One") + "<year>2020</year>"),
    rec("inproceedings", "conf/mf/EmptyTitle", a("D One") + "<title></title><year>2020</year>"),
    rec("inproceedings", "conf/mf/WsTitle", a("E One") + "<title>   \n  </title><year>2020</year>"),
    rec(
      "article",
      "journals/mf/NoAuthors",
      "<title>Nobody wrote this</title><journal>MFJ</journal><year>2019</year>"
    ),
    rec(
      "inproceedings",
      "conf/mf/EmptyAuthor",
      a("F One") + a("") + a(
        "F Three"
      ) + "<title>Hole in the team</title><year>2020</year><booktitle>MF</booktitle>"
    ),
    rec(
      "inproceedings",
      "conf/mf/WsOnly",
      a("   ") + "<title>Only blank authors</title><year>2020</year><booktitle>MF</booktitle>"
    ),
    rec(
      "inproceedings",
      "conf/mf/NoEe",
      a("G One") + "<title>No links</title><year>2020</year><booktitle>MF</booktitle>"
    ),
    rec(
      "inproceedings",
      "conf/mf/EeNonDoi",
      a(
        "H One"
      ) + "<title>Not a DOI</title><year>2020</year><booktitle>MF</booktitle><ee>http://example.org/paper.pdf</ee><url>db/conf/mf/mf2020.html#x</url>"
    ),
    rec(
      "inproceedings",
      "conf/mf/EeDoi",
      a(
        "I One"
      ) + "<title>Two DOI spellings</title><year>2020</year><booktitle>MF</booktitle><ee>https://doi.org/10.1000/ABC.Def</ee><ee>http://dx.doi.org/10.1000/ABC.DEF</ee>"
    ),
    rec(
      "inproceedings",
      "conf/mf/EeBad",
      a(
        "J One"
      ) + "<title>Broken DOI</title><year>2020</year><booktitle>MF</booktitle><ee>https://doi.org/10.1000/%ZZ</ee>"
    ),
    rec(
      "inproceedings",
      "conf/mf/Orcid",
      "<author orcid=\"" + orcidOk + "\">K Good</author>" +
        "<author orcid=\"" + orcidBadCheck + "\">K Bad</author>" +
        "<author orcid=\"https://orcid.org/" + orcidOk + "\">K Url</author>" +
        "<author orcid=\"  \">K Blank</author>" +
        "<title>ORCID attributes</title><year>2020</year><booktitle>MF</booktitle>"
    ),
    rec(
      "proceedings",
      "conf/mf/2020",
      "<editor>E Ditor</editor><editor>O Ther</editor><title>Proceedings</title><booktitle>MF</booktitle><year>2020</year>"
    ),
    rec(
      "inproceedings",
      "conf/mf/NoVenue",
      a("L One") + "<title>No venue</title><year>2020</year>"
    ),
    rec(
      "inproceedings",
      "conf/mf/NoMdate",
      a("M One") + a("M Two") + "<title>No mdate</title><year>2020</year><booktitle>MF</booktitle>",
      None
    ),
    rec("www", "homepages/mf/NoName", "<title>Home Page</title>"),
    rec(
      "www",
      "homepages/mf/n/Named",
      a("Named Person") + "<url>https://orcid.org/" + orcidOk + "</url>"
    ),
    rec("data", "data/mf/NoTitle", a("N One"))
  )

  private lazy val c: Chain = {
    val dir = tempDir("missing")
    val f = writeLatin1(dir.resolve("in").resolve("m.xml"), dblpDocument(records*))
    chain(dir, List(f.toString), params(dir, "missing"), localConf(dir))
  }

  private lazy val works = read[WorkRecord](c.j01, "works").map(w => w.workId -> w).toMap
  private lazy val mentions =
    read[AuthorMention](c.j01, "author-mentions")
      .groupBy(_.workId)
      .view
      .mapValues(_.sortBy(_.position))
      .toMap
  private lazy val pairs = read[CoauthorPairCandidate](c.j08, "coauthor-pairs")

  private def w(key: String): WorkRecord = works("dblp:" + key)
  private def reasonsOf(key: String): List[String] =
    rejectReasons(c.j01).filter(r => rejects(c.j01, r).exists(v => srcId(v).contains(key)))

  test("ADV-3.01 no year: accepted, year is None, pair year is None") {
    assertEquals(w("conf/mf/NoYear").year, None)
    val p = pairs.filter(_.workId == "dblp:conf/mf/NoYear")
    assertEquals(p.size, 1)
    assertEquals(p.head.year, None)
  }

  test("ADV-3.02 non-numeric year: work accepted without year, value rejected as invalid_value") {
    assertEquals(w("conf/mf/BadYear").year, None)
    assertEquals(reasonsOf("conf/mf/BadYear"), List("invalid_value"))
    assert(c.j01.counter(C.InvalidYears) >= 1L)
    assert(works.contains("dblp:conf/mf/BadYear"), "a bad year must not drop the work")
  }

  test(
    "ADV-3.19 INVALID_YEARS counts year problems only; empty authors go to EMPTY_AUTHOR_ELEMENTS"
  ) {
    // One record has a non-numeric year. Two others have an empty author element. All three
    // produce an invalid_value note, but INVALID_YEARS counts the year only (README, Counters).
    assertEquals(c.j01.counter(C.InvalidYears), 1L)
    assert(
      c.j01.counter(C.EmptyAuthorElements) >= 2L,
      "empty author elements: " + c.j01.counter(C.EmptyAuthorElements)
    )
  }

  test("ADV-3.03 no title, empty title, blank title: rejected as missing_title, not emitted") {
    List("conf/mf/NoTitle", "conf/mf/EmptyTitle", "conf/mf/WsTitle", "data/mf/NoTitle").foreach {
      k =>
        assertEquals(reasonsOf(k), List("missing_title"), k)
        assert(!works.contains("dblp:" + k), k)
    }
    assert(!mentions.keySet.exists(_.contains("mf/NoTitle")), "no mention of a rejected record")
    assert(!mentions.contains("dblp:conf/mf/EmptyTitle"))
  }

  test("ADV-3.04 no authors: work accepted, team of size 0 written, no pair, counted") {
    assert(works.contains("dblp:journals/mf/NoAuthors"))
    assert(!mentions.contains("dblp:journals/mf/NoAuthors"))
    val team = Out.teams(c.j07).find(_.workId == "dblp:journals/mf/NoAuthors").get
    assertEquals(team.teamSize, 0)
    assert(!pairs.exists(_.workId == "dblp:journals/mf/NoAuthors"))
    // NoAuthors, the editors-only proceedings and the blank-authors-only record
    assertEquals(c.j07.counter(C.WorksWithoutAuthors), 3L)
  }

  test("ADV-3.05 an empty author element is skipped with a reject; positions keep their place") {
    val ms = mentions("dblp:conf/mf/EmptyAuthor")
    assertEquals(ms.map(_.rawName), List("F One", "F Three"))
    assertEquals(ms.map(_.position), List(0, 2))
    assertEquals(reasonsOf("conf/mf/EmptyAuthor"), List("invalid_value"))
    val p = pairs.filter(_.workId == "dblp:conf/mf/EmptyAuthor")
    assertEquals(p.size, 1)
    assertEquals(Set(p.head.positionA, p.head.positionB), Set(0, 2))
    assertEquals(Out.teams(c.j07).find(_.workId == "dblp:conf/mf/EmptyAuthor").get.teamSize, 2)
  }

  test("ADV-3.06 blank-only authors give a work with no mention and a reject") {
    assert(works.contains("dblp:conf/mf/WsOnly"))
    assert(!mentions.contains("dblp:conf/mf/WsOnly"))
    assertEquals(reasonsOf("conf/mf/WsOnly"), List("invalid_value"))
  }

  test("ADV-3.07 no ee or url: the only external ID is the DBLP work ID") {
    assertEquals(w("conf/mf/NoEe").externalIds, List("dblp:conf/mf/NoEe"))
  }

  test("ADV-3.08 a non-DOI ee link is not an identifier") {
    assertEquals(w("conf/mf/EeNonDoi").externalIds, List("dblp:conf/mf/EeNonDoi"))
    assertEquals(reasonsOf("conf/mf/EeNonDoi"), Nil)
  }

  test("ADV-3.09 two spellings of one DOI give one lower-case normalized external ID") {
    assertEquals(
      w("conf/mf/EeDoi").externalIds,
      List("dblp:conf/mf/EeDoi", "doi:10.1000/abc.def")
    )
  }

  test("ADV-3.10 a DOI with a broken percent escape is rejected as invalid_identifier; work kept") {
    assertEquals(w("conf/mf/EeBad").externalIds, List("dblp:conf/mf/EeBad"))
    assertEquals(reasonsOf("conf/mf/EeBad"), List("invalid_identifier"))
    assert(c.j01.counter(C.InvalidIdentifiers) >= 1L)
  }

  test("ADV-3.11 ORCID attributes: valid and URL forms normalize, bad check digit is rejected") {
    val ms = mentions("dblp:conf/mf/Orcid")
    assertEquals(ms.size, 4)
    assertEquals(ms(0).externalIds, List("orcid:" + orcidOk))
    assertEquals(ms(1).externalIds, Nil, "bad check digit must not become an identifier")
    assertEquals(ms(2).externalIds, List("orcid:" + orcidOk))
    assertEquals(ms(3).externalIds, Nil)
    assertEquals(reasonsOf("conf/mf/Orcid"), List("invalid_identifier"))
  }

  test("ADV-3.12 editors are not authors: proceedings gets no mention; editors are counted") {
    assert(works.contains("dblp:conf/mf/2020"))
    assert(!mentions.contains("dblp:conf/mf/2020"))
    assertEquals(c.j01.counter(C.EditorsNotEmitted), 2L)
  }

  test("ADV-3.13 no booktitle or journal: no venue ID is invented") {
    assertEquals(w("conf/mf/NoVenue").venueId, None)
  }

  test("ADV-3.14 a record without mdate is accepted") {
    assert(works.contains("dblp:conf/mf/NoMdate"))
    assertEquals(mentions("dblp:conf/mf/NoMdate").size, 2)
  }

  test("ADV-3.15 www without a name is missing_name; a named www is a researcher with its ORCID") {
    assertEquals(reasonsOf("homepages/mf/NoName"), List("missing_name"))
    val rs = read[CanonicalResearcher](c.j01, "researchers")
    assertEquals(rs.map(_.researcherId), List("dblp:homepages/mf/n/Named"))
    assertEquals(rs.head.externalIds, List("dblp:homepages/mf/n/Named", "orcid:" + orcidOk))
    assertEquals(rs.head.displayName, "Named Person")
  }

  test("ADV-3.16 conservation: accepted + rejected frames equal the input frames") {
    val frames = records.size.toLong
    assertEquals(c.j01.counter(C.InputRecords), frames)
    val failedRecords = List(
      "conf/mf/NoTitle",
      "conf/mf/EmptyTitle",
      "conf/mf/WsTitle",
      "data/mf/NoTitle",
      "homepages/mf/NoName"
    ).size.toLong
    assertEquals(c.j01.counter(C.AcceptedRecords), frames - failedRecords)
    assertEquals(c.j01.counter(C.AcceptedRecords), (works.size + 1).toLong)
  }

  test("ADV-3.17 pairs: exactly the pairs of the teams with two or more members") {
    val byWork = pairs.groupBy(_.workId).view.mapValues(_.size).toMap
    assertEquals(
      byWork,
      Map(
        "dblp:conf/mf/NoYear" -> 1,
        "dblp:conf/mf/BadYear" -> 1,
        "dblp:conf/mf/EmptyAuthor" -> 1,
        "dblp:conf/mf/Orcid" -> 6, // 4 authors
        "dblp:conf/mf/NoMdate" -> 1
      )
    )
  }

  test("ADV-3.18 the same ORCID on two authors of one paper does not create a self-pair") {
    // K Good and K Url hold the same ORCID: they are two mentions, so their pair is kept, and no
    // pair has equal endpoints.
    val p = pairs.filter(_.workId == "dblp:conf/mf/Orcid")
    assert(p.forall(x => x.researcherA != x.researcherB))
    assertEquals(c.j08.counter(C.SelfPairsDropped), 0L)
  }
}
