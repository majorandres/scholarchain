package org.scholarchain.tests

import org.scholarchain.core.{AuthorMention, CoauthorPairCandidate}
import org.scholarchain.hadoop.{C, DblpExtractJob, ExactIdentifierIndexJob, ExactIdentifierJoinJob}
import org.scholarchain.tests.AdvSupport.*

/** Requirement ADV-5 (phase-04 spec gate, wave 2): common names. Many mentions of "Wei Wang", with
  * and without the DBLP disambiguation suffixes "0001" and "0002", stay distinct mentions. The
  * suffixes are preserved, and nothing is merged by name: only an exact identifier (here an ORCID)
  * links mentions, and then only those that carry it.
  */
class CommonNamesSpec extends SerialSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(900, "s")

  private val orcidX = "0000-0002-1825-0097"
  private val orcidZ = "0000-0003-0847-1029"

  private def au(name: String, orcid: Option[String] = None): String =
    "<author" + orcid.map(o => " orcid=\"" + o + "\"").getOrElse("") + ">" + name + "</author>"

  private def paper(key: String, authors: String*): String =
    "<inproceedings mdate=\"2024-01-01\" key=\"" + key + "\">" + authors.mkString +
      "<title>Paper " + key + "</title><booktitle>CN</booktitle><year>2021</year></inproceedings>"

  private val Plain = 200

  private val records: List[String] =
    (1 to Plain).map(i => paper("conf/cn/W" + i, au("Wei Wang"), au("Coauthor " + i))).toList ++
      List(
        paper(
          "conf/cn/Four",
          au("Wei Wang 0001"),
          au("Wei Wang 0002"),
          au("Wei Wang"),
          au("Wei Wang")
        ),
        paper("conf/cn/S1", au("Wei Wang 0001", Some(orcidX)), au("Other 1")),
        paper("conf/cn/S2", au("Wei Wang 0001", Some(orcidX)), au("Other 2")),
        paper("conf/cn/S3", au("Wei Wang 0002", Some(orcidZ)), au("Other 3")),
        paper("conf/cn/S4", au("Wei Wang 0001"), au("Other 4"))
      )

  private lazy val dir = tempDir("common")
  private lazy val c: Chain = {
    val f = writeLatin1(dir.resolve("in").resolve("cn.xml"), dblpDocument(records*))
    chain(dir, List(f.toString), params(dir, "common"), localConf(dir))
  }
  private lazy val mentions = read[AuthorMention](c.j01, "author-mentions")
  private lazy val pairs = read[CoauthorPairCandidate](c.j08, "coauthor-pairs")

  test("ADV-5.01 every mention is its own mention: as many distinct IDs as author elements") {
    val expected = Plain * 2 + 4 + 4 * 2
    assertEquals(mentions.size, expected)
    assertEquals(mentions.map(_.mentionId).distinct.size, expected)
    assertEquals(c.j01.counter(C.MentionsEmitted), expected.toLong)
  }

  test("ADV-5.02 the dblp suffixes 0001 and 0002 are preserved in the raw and normalized names") {
    val raw = mentions.map(_.rawName).toSet
    assert(
      raw.contains("Wei Wang 0001") && raw.contains("Wei Wang 0002") && raw.contains("Wei Wang")
    )
    val norms = mentions.filter(_.rawName.startsWith("Wei Wang")).map(_.normalizedName).toSet
    assertEquals(norms, Set("wei wang", "wei wang 0001", "wei wang 0002"))
    // the suffix is never stripped to a bare "wei wang" for a suffixed mention
    assert(mentions.filter(_.rawName.endsWith("0001")).forall(_.normalizedName == "wei wang 0001"))
    assert(mentions.filter(_.rawName.endsWith("0002")).forall(_.normalizedName == "wei wang 0002"))
  }

  test("ADV-5.03 no researcher is created from a name; no mention shares an ID with another") {
    assertEquals(c.j01.counter(C.ResearchersEmitted), 0L)
    assertEquals(lines(c.j01, "researchers"), Nil)
    // 200 'Wei Wang' mentions have the same normalized name and 200 different mention IDs
    val plain = mentions.filter(_.normalizedName == "wei wang")
    assertEquals(plain.size, Plain + 2)
    assertEquals(plain.map(_.mentionId).distinct.size, Plain + 2)
  }

  test(
    "ADV-5.04 four mentions of Wei Wang variants in one paper: four mentions, six pairs, no self-pair"
  ) {
    val team = Out.teams(c.j07).find(_.workId == "dblp:conf/cn/Four").get
    assertEquals(team.rawNames, List("Wei Wang 0001", "Wei Wang 0002", "Wei Wang", "Wei Wang"))
    assertEquals(team.mentionIds.distinct.size, 4)
    val p = pairs.filter(_.workId == "dblp:conf/cn/Four")
    assertEquals(p.size, 6)
    assert(p.forall(x => x.researcherA != x.researcherB))
    assertEquals(c.j08.counter(C.SelfPairsDropped), 0L)
    // the two identical plain names (positions 2 and 3) are paired with each other, not collapsed
    assert(p.exists(x => Set(x.positionA, x.positionB) == Set(2, 3)))
  }

  test("ADV-5.05 total pair count: 200 + 6 + 4 papers with two authors") {
    assertEquals(pairs.size, Plain + 6 + 4)
    assertEquals(c.j08.counter(C.EmittedPairs), (Plain + 6 + 4).toLong)
  }

  /** A DBLP disambiguation page for the bare name "Wei Wang" (a non-person homepage, P4-24). */
  private lazy val nonPerson: org.scholarchain.hadoop.JobResult = {
    val npDir = dir.resolve("np")
    val page =
      "<www mdate=\"2024-01-01\" key=\"homepages/cn/d/Disamb\" publtype=\"disambiguation\">" +
        "<author>Wei Wang</author><title>Home Page</title></www>"
    val f = writeLatin1(npDir.resolve("in").resolve("np.xml"), dblpDocument(page))
    ok(
      DblpExtractJob.run(
        localConf(npDir),
        params(npDir, "common-np"),
        List(f.toString),
        inputLabels = List(DblpFixtureLabel)
      )
    )
  }

  // E1 (decided): every DBLP mention gets one exact `dblpname` key (its raw name, suffix kept),
  // except a mention whose name belongs to a non-person homepage (read from J01
  // `non-person-homepages/`). 412 mentions: 202 are the bare "Wei Wang" (200 + 2 in paper Four).
  test(
    "ADV-5.06a E1: without non-person homepages every mention gets a dblpname key: 412 + 3 ORCID = 415"
  ) {
    val dir2 = dir.resolve("ids-a")
    val p = params(dir2, "common-ids-a")
    val conf = localConf(dir2)
    val j03 =
      ok(ExactIdentifierIndexJob.run(conf, p, Nil, List(c.j01.outputPath + "author-mentions"), Nil))
    assertEquals(j03.counter(C.DblpnameMentionKeys), mentions.size.toLong)
    assertEquals(j03.counter(C.DblpnameExcludedMentionNames), 0L)
    assertEquals(j03.counter(C.IndexEntries), mentions.size.toLong + 3L) // 412 + orcid X x2, Z x1
    assertEquals(Out.index(j03).count(_._1.startsWith("orcid:")), 3)
  }

  test(
    "ADV-5.06 E1: a disambiguation page keeps the bare 'Wei Wang' out of dblpname; suffixed names and ORCIDs stay"
  ) {
    assertEquals(nonPerson.counter(C.NonPersonHomepages), 1L)
    val dir2 = dir.resolve("ids")
    val p = params(dir2, "common-ids")
    val conf = localConf(dir2)
    val j03 =
      ok(
        ExactIdentifierIndexJob.run(
          conf,
          p,
          Nil,
          List(c.j01.outputPath + "author-mentions"),
          Nil,
          List(nonPerson.outputPath + "non-person-homepages")
        )
      )
    val bare = mentions.count(_.rawName == "Wei Wang")
    assertEquals(bare, Plain + 2)
    assertEquals(j03.counter(C.DblpnameExcludedMentionNames), bare.toLong)
    assertEquals(j03.counter(C.DblpnameMentionKeys), (mentions.size - bare).toLong)
    assertEquals(j03.counter(C.IndexEntries), (mentions.size - bare).toLong + 3L)
    val keys = Out.index(j03).map(_._1)
    assert(!keys.contains("dblpname:Wei Wang"), "a disambiguation name gets no dblpname identity")
    assertEquals(keys.count(_ == "dblpname:Wei Wang 0001"), 4) // Four, S1, S2, S4
    assertEquals(keys.count(_ == "dblpname:Wei Wang 0002"), 2) // Four, S3
    assertEquals(keys.count(_.startsWith("orcid:")), 3) // orcid X twice, orcid Z once

    val j04 = ok(ExactIdentifierJoinJob.run(conf, p, List(j03.outputPath + "identifier-index")))
    val matches = Out.groups(j04, "exact-matches")
    // ORCID X still links exactly S1 and S2; the exact dblp name now also links the 0001 and 0002
    // mentions, which is the decided E1 identity rule (dblp: one name string per person). The
    // bare name is never grouped: nothing is merged by an ambiguous name.
    assertEquals(
      matches.map(_.identifier).sorted,
      List("dblpname:Wei Wang 0001", "dblpname:Wei Wang 0002", "orcid:" + orcidX)
    )
    assertEquals(Out.groups(j04, "exact-conflicts"), Nil)
    val byId = mentions.map(m => m.mentionId -> m).toMap
    val orcidGroup = matches.find(_.identifier == "orcid:" + orcidX).get
    val members = orcidGroup.members.map(m => byId(m._2))
    assertEquals(members.map(_.workId).sorted, List("dblp:conf/cn/S1", "dblp:conf/cn/S2"))
    assert(members.forall(_.rawName == "Wei Wang 0001"))
    // orcid Z, plus every dblpname key held by one mention only
    assertEquals(j04.counter("UNMATCHED_KEYS"), 1L + (mentions.size - bare - 6).toLong)
    val inAnyGroup = matches.flatMap(_.members.map(_._2)).toSet
    assert(
      mentions.filter(_.rawName == "Wei Wang").forall(m => !inAnyGroup.contains(m.mentionId)),
      "the bare, ambiguous name must not link any mention"
    )
    // S4 is a 0001 mention without ORCID: it joins only the exact-name group, never the ORCID group
    val s4 = mentions.find(m => m.workId == "dblp:conf/cn/S4" && m.rawName == "Wei Wang 0001").get
    assert(!orcidGroup.members.exists(_._2 == s4.mentionId))
    val nameGroup = matches.find(_.identifier == "dblpname:Wei Wang 0001").get
    assert(nameGroup.members.exists(_._2 == s4.mentionId))
  }

  test("ADV-5.07 AuthorPaperRecords keep the name as the paper printed it") {
    val papers = lines(c.j07, "author-papers").map(ujson.read(_))
    assertEquals(papers.size, mentions.size)
    val names = papers.map(_("normalizedName").str).toSet
    assert(names.contains("wei wang 0001") && names.contains("wei wang 0002"))
  }
}
