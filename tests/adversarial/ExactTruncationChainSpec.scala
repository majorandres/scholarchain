package org.scholarchain.tests

import org.scholarchain.hadoop.{
  BlockRecord,
  BlockingKeyJob,
  C,
  DblpExtractJob,
  ExactIdentifierIndexJob,
  ExactIdentifierJoinJob,
  PublicationTeamJob,
  SourceNormalizeJob
}
import org.scholarchain.core.SourceType
import org.scholarchain.tests.AdvSupport.*

/** Requirement ADV-9 (phase-04 repair-01, decisions P4-1 and P4-2): the chain J01, J03, J04, J07,
  * J05 over a group that is larger than the J04 cap. J05 is given J04's output root (the
  * `--j04-output` form), not a single directory.
  *
  * Fixture: five works with one DOI (five different DBLP keys: an exact conflict), each with the
  * author "Ann Lee" holding one ORCID (five mentions on one ORCID: a complete group). J04 runs with
  * maxBlockSize 2, so both groups are over the cap.
  *
  * Decided behaviour: an over-cap group is never in `exact-matches/` (P4-1). The ORCID group has no
  * clash among its kept members, so it is in `exact-truncated/`. The DOI group's kept members clash
  * and the human's "conflict first" answer applies: it is in `exact-conflicts/`, `truncated=true`.
  * J05 collapses nothing of a truncated or conflict group (P4-2): every mention and work reaches a
  * block.
  */
class ExactTruncationChainSpec extends SerialSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(900, "s")

  private val orcid = "0000-0002-1825-0097"
  private val n = 5

  private def paper(i: Int): String =
    "<inproceedings mdate=\"2024-01-01\" key=\"conf/tr/P" + i + "\">" +
      "<author orcid=\"" + orcid + "\">Ann Lee</author><author>Partner " + i + "</author>" +
      "<title>Same Title</title><booktitle>TR</booktitle><year>2021</year>" +
      "<ee>https://doi.org/10.5555/trunc</ee></inproceedings>"

  private lazy val dir = tempDir("trunc-chain")
  private lazy val p4 = params(dir, "trunc-chain", 1, maxBlock = 2)
  private lazy val p5 = params(dir, "trunc-chain", 2)
  private lazy val conf = localConf(dir)

  // P4-22 fixture (OpenAlex side). Scenario i has the shared surname `surname(i)` (one level-0
  // researcher block per scenario) and four mentions, each on its own OpenAlex work:
  //   e1, e2: OpenAlex author Aa_i, ORCID X_i     (a complete group Aa_i = {e1, e2})
  //   e3:     OpenAlex author Ab_i, ORCID X_i     (a complete group Ab_i = {e3, h})
  //   h:      OpenAlex author Ab_i, no ORCID
  // ORCID X_i holds e1, e2, e3: three members over the J04 cap 2, so the group is truncated and
  // the largest ID is evicted to `oversize-groups/`. Mention IDs are hashes, so which of the three
  // is evicted, and whether the partner is smaller, is only known after J04. 24 scenarios make the
  // two cases the test needs certain; the test asserts that both occurred (it does not rely on luck).
  private val scenarios = 24

  private def surname(i: Int): String =
    "Zq" + ('a' + i / 26).toChar + ('a' + i % 26).toChar

  private def orcidOf(i: Int): String = {
    val first15 = "000000031" + "%06d".format(i)
    val all = first15 + org.scholarchain.core.Ids.orcidCheckChar(first15)
    all.grouped(4).mkString("-")
  }

  private def oaLine(work: Int, author: Int, name: String, orcid: Option[String]): String =
    ujson
      .Obj(
        "id" -> ("https://openalex.org/W" + work),
        "doi" -> ("https://doi.org/10.7000/adv9-" + work),
        "title" -> ("OpenAlex fixture work " + work),
        "publication_year" -> 2020,
        "type" -> "article",
        "authorships" -> ujson.Arr(
          ujson.Obj(
            "author" -> ujson.Obj(
              "id" -> ("https://openalex.org/A" + author),
              "display_name" -> name,
              "orcid" -> orcid.map(o => ujson.Str("https://orcid.org/" + o)).getOrElse(ujson.Null)
            ),
            "institutions" -> ujson.Arr()
          )
        )
      )
      .render()

  private def openAlexLines: List[String] = (0 until scenarios).toList.flatMap { i =>
    val name = "Fa " + surname(i)
    val x = Some(orcidOf(i))
    val w = 1000 + 4 * i
    List(
      oaLine(w, 2000 + 2 * i, name, x),
      oaLine(w + 1, 2000 + 2 * i, name, x),
      oaLine(w + 2, 2001 + 2 * i, name, x),
      oaLine(w + 3, 2001 + 2 * i, name, None)
    )
  }

  private lazy val chainRun = {
    val f = writeLatin1(dir.resolve("in").resolve("t.xml"), dblpDocument((1 to n).map(paper)*))
    val oa = writeUtf8(dir.resolve("in").resolve("oa.jsonl"), openAlexLines.mkString("\n") + "\n")
    val j01 = ok(
      DblpExtractJob.run(conf, p4, List(f.toString), inputLabels = List(DblpFixtureLabel))
    )
    val j02 = ok(
      SourceNormalizeJob.run(conf, p4, Map(SourceType.OpenAlex -> List(oa.toString)))
    )
    val j03 = ok(
      ExactIdentifierIndexJob.run(
        conf,
        p4,
        List(j01.outputPath + "works", j02.outputPath + "works"),
        List(j01.outputPath + "author-mentions", j02.outputPath + "author-mentions"),
        Nil
      )
    )
    val j04 = ok(ExactIdentifierJoinJob.run(conf, p4, List(j03.outputPath + "identifier-index")))
    val j07 = ok(
      PublicationTeamJob.run(
        conf,
        p5,
        List(j01.outputPath + "works", j02.outputPath + "works"),
        List(j01.outputPath + "author-mentions", j02.outputPath + "author-mentions")
      )
    )
    val j05 = BlockingKeyJob.run(
      conf,
      p5,
      List(j07.outputPath + "mention-blocking-inputs"),
      List(j07.outputPath + "work-blocking-inputs"),
      Nil,
      List(j04.outputPath) // J04's output root
    )
    assert(j05.rounds.forall(_.success), j05.rounds.map(_.diagnostics).mkString("; "))
    (j01, j04, j05, j02)
  }

  private val orcidKey = "orcid:" + orcid
  private val doiKey = "doi:10.5555/trunc"

  test("ADV-9.01 (P4-1) an over-cap group is never in exact-matches") {
    val (_, j04, _, _) = chainRun
    val matches = Out.groups(j04, "exact-matches")
    assert(
      !matches.exists(g => g.identifier == orcidKey || g.identifier == doiKey),
      matches.toString
    )
    assert(matches.forall(g => !g.truncated && g.members.size == g.memberCount), matches.toString)
  }

  test("ADV-9.02 (P4-1) the ORCID group, with no clash, is in exact-truncated, truncated flagged") {
    val (_, j04, _, _) = chainRun
    val g = Out.groups(j04, "exact-truncated").find(_.identifier == orcidKey).get
    assert(g.truncated)
    assertEquals(g.memberCount, n)
    assertEquals(g.members.size, 2)
    assertEquals(j04.counter("EXACT_TRUNCATED_GROUPS") >= 1L, true)
  }

  test("ADV-9.03 (P4-1, conflict first) the DOI group is an exact conflict with truncated=true") {
    val (_, j04, _, _) = chainRun
    val g = Out.groups(j04, "exact-conflicts").find(_.identifier == doiKey).get
    assert(g.truncated)
    assertEquals(g.memberCount, n)
    assert(!Out.groups(j04, "exact-truncated").exists(_.identifier == doiKey))
  }

  test("ADV-9.04 (P4-2) J05 given J04's root collapses nothing of a truncated or conflict group") {
    val (j01, j04, j05, _) = chainRun
    val blocks = j05.rounds
      .flatMap(r => lines(r.outputPath, "blocks"))
      .map(upickle.default.read[BlockRecord](_))
    val inBlocks = blocks.flatMap(_.members.map(_.entityId)).toSet

    // P4-22: a member that is in a complete group AND in a truncated group, listed in the
    // `exact-truncated/` record or evicted to `oversize-groups/`, is never collapsed. An ID
    // counts as "collapsible" when each complete group that holds it has a smaller member in the
    // same level-0 block (every scenario member shares one surname), so J05 would drop it unless
    // the truncated group protects it.
    def mentions(ms: List[(String, String)]): List[String] =
      ms.filter(_._1 == "MENTION").map(_._2)
    val complete: List[List[String]] =
      Out.groups(j04, "exact-matches").map(g => mentions(g.members)).filter(_.size >= 2)
    val groupsOf: Map[String, List[List[String]]] =
      complete.flatMap(g => g.map(_ -> g)).groupBy(_._1).map { case (k, v) => k -> v.map(_._2) }
    def collapsible(m: String): Boolean =
      groupsOf.get(m).exists(gs => gs.forall(_.exists(_ < m)))
    val listed = Out.groups(j04, "exact-truncated").flatMap(g => mentions(g.members)).toSet
    val conflictListed = Out.groups(j04, "exact-conflicts").flatMap(g => mentions(g.members)).toSet
    val evicted = Out.oversize(j04).filter(_._2 == "MENTION").map(_._3).toSet
    val listedAtRisk = listed.filter(collapsible)
    val evictedAtRisk = evicted.filter(collapsible)
    // the fixture must contain both kinds, or the test protects nothing
    assert(listedAtRisk.nonEmpty, "fixture has no listed member of a truncated group at risk")
    assert(evictedAtRisk.nonEmpty, "fixture has no evicted member of a truncated group at risk")
    (listedAtRisk ++ evictedAtRisk).foreach(m =>
      assert(inBlocks.contains(m), "member of a truncated group was collapsed: " + m)
    )
    // and the collapse still works where it is allowed: exactly the unprotected collapsible ones
    val unprotected = complete.flatten.distinct
      .filterNot(m => listed(m) || conflictListed(m) || evicted(m))
      .filter(collapsible)
    assertEquals(
      j05.rounds.map(_.counter("EXACT_GROUP_MEMBERS_COLLAPSED")).sum,
      unprotected.size.toLong
    )
    unprotected.foreach(m => assert(!inBlocks.contains(m), "collapse expected for " + m))

    val mentionIds = lines(j01, "author-mentions")
      .map(ujson.read(_))
      .filter(_("rawName").str == "Ann Lee")
      .map(_("mentionId").str)
    assertEquals(mentionIds.size, n)
    mentionIds.foreach(m => assert(inBlocks.contains(m), "mention missing from blocks: " + m))
    (1 to n).foreach { i =>
      val w = "dblp:conf/tr/P" + i
      assert(inBlocks.contains(w), "work missing from blocks: " + w)
    }
  }

  test("ADV-9.05 J04 oversize-groups hold the members that did not fit, once each") {
    val (_, j04, _, _) = chainRun
    val over = Out.oversize(j04)
    val byKey = over.groupBy(_._1).view.mapValues(_.map(_._3)).toMap
    assertEquals(byKey(orcidKey).size, n - 2)
    assertEquals(byKey(orcidKey).distinct.size, n - 2)
    assertEquals(byKey(doiKey).size, n - 2)
  }
}
