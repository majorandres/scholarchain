package org.scholarchain.tests

import org.scholarchain.core.Ids
import org.scholarchain.hadoop.{
  BlockRecord,
  BlockingKeyJob,
  DblpExtractJob,
  ExactIdentifierIndexJob,
  ExactIdentifierJoinJob,
  PublicationTeamJob
}
import org.scholarchain.tests.AdvSupport.*

/** Requirement ADV-10 (phase-04 repair-02, decision P4-21): a collapse is final only in a block
  * that ends within the cap. Chain J01, J03, J04, J07, J05, with J04 and J05 both at maxBlockSize 2.
  *
  * Part A (a collapse in a spilled block, the reviewer's cap-2 example). Scenario i has the
  * researcher p and q, the same ORCID (a complete J04 group of two), in different year buckets
  * (1970 and 2010), and u_p and u_q with no ORCID, in the buckets of p and q. All four share one
  * level-0 block. Its blocked members are min(p, q), u_p, u_q: three, above the cap 2, so the block
  * spills and q (or p) is collapsed in it. At level 1 the pairs (p, u_p) and (q, u_q) must each be
  * in a block together. Before P4-21 the collapsed member was dropped at the spill if it arrived
  * before the third blocked one, and its pair never formed.
  *
  * Part B (the final level). Scenario j has the same ORCID pair and two fillers, all of year 2010,
  * with no venue, coauthor or affiliation, so level 1 has no finer key. Level 0 spills, level 1
  * spills, and `oversize-blocks/` must list all four members, the collapsed one too, so that
  * nothing is a never-compared record without an account (P4-9).
  */
class SpilledCollapseSpec extends SerialSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(900, "s")

  private val scenarios = 12

  private def orcid(kind: Int, i: Int): String = {
    val first15 = "00000004" + kind + "%06d".format(i)
    val all = first15 + Ids.orcidCheckChar(first15)
    all.grouped(4).mkString("-")
  }

  private def letters(i: Int): String = ('a' + i / 26).toChar.toString + ('a' + i % 26).toChar

  private def work(key: String, name: String, orcid: Option[String], year: Int, venue: Boolean) =
    "<inproceedings mdate=\"2024-01-01\" key=\"" + key + "\"><author" +
      orcid.map(o => " orcid=\"" + o + "\"").getOrElse("") + ">" + name + "</author>" +
      "<title>Spill fixture " + key.replace('/', ' ') + "</title>" +
      (if (venue) "<booktitle>SPILL</booktitle>" else "") + "<year>" + year + "</year>" +
      "</inproceedings>"

  private def surnameA(i: Int) = "Xq" + letters(i)
  private def surnameB(j: Int) = "Yq" + letters(j)

  private val worksA: List[String] = (0 until scenarios).toList.flatMap { i =>
    val name = "Fa " + surnameA(i)
    val o = Some(orcid(1, i))
    List(
      work("conf/sp/A" + i + "p", name, o, 1970, venue = true),
      work("conf/sp/A" + i + "q", name, o, 2010, venue = true),
      work("conf/sp/A" + i + "up", name, None, 1970, venue = true),
      work("conf/sp/A" + i + "uq", name, None, 2010, venue = true)
    )
  }

  private val worksB: List[String] = (0 until scenarios).toList.flatMap { j =>
    val name = "Fa " + surnameB(j)
    val o = Some(orcid(2, j))
    List(
      work("conf/sp/B" + j + "p", name, o, 2010, venue = false),
      work("conf/sp/B" + j + "q", name, o, 2010, venue = false),
      work("conf/sp/B" + j + "u1", name, None, 2010, venue = false),
      work("conf/sp/B" + j + "u2", name, None, 2010, venue = false)
    )
  }

  private lazy val dir = tempDir("spill-collapse")
  private lazy val p4 = params(dir, "spill", 1, maxBlock = 2)
  private lazy val p5 = params(dir, "spill", 2, maxBlock = 2)
  private lazy val conf = localConf(dir)

  private lazy val run = {
    val f = writeLatin1(dir.resolve("in").resolve("s.xml"), dblpDocument((worksA ++ worksB)*))
    val j01 = ok(
      DblpExtractJob.run(conf, p4, List(f.toString), inputLabels = List(DblpFixtureLabel))
    )
    val j03 = ok(
      ExactIdentifierIndexJob.run(
        conf,
        p4,
        List(j01.outputPath + "works"),
        List(j01.outputPath + "author-mentions"),
        Nil
      )
    )
    val j04 = ok(ExactIdentifierJoinJob.run(conf, p4, List(j03.outputPath + "identifier-index")))
    val j07 = ok(
      PublicationTeamJob.run(
        conf,
        p5,
        List(j01.outputPath + "works"),
        List(j01.outputPath + "author-mentions")
      )
    )
    val j05 = BlockingKeyJob.run(
      conf,
      p5,
      List(j07.outputPath + "mention-blocking-inputs"),
      List(j07.outputPath + "work-blocking-inputs"),
      Nil,
      List(j04.outputPath)
    )
    assert(j05.rounds.forall(_.success), j05.rounds.map(_.diagnostics).mkString("; "))
    val mentionOf: Map[String, String] = lines(j01, "author-mentions")
      .map(ujson.read(_))
      .map(v => v("workId").str -> v("mentionId").str)
      .toMap
    (j04, j05, mentionOf)
  }

  private def mention(key: String): String = run._3("dblp:conf/sp/" + key)

  private def blockSets: List[Set[String]] =
    run._2.rounds
      .flatMap(r => lines(r.outputPath, "blocks"))
      .map(upickle.default.read[BlockRecord](_))
      .map(_.members.map(_.entityId).toSet)

  private def oversizeListed: Set[String] =
    run._2.rounds
      .flatMap(r => lines(r.outputPath, "oversize-blocks"))
      .map(l => ujson.read(l)("entityId").str)
      .toSet

  test("ADV-10.00 fixture: each ORCID pair is a complete J04 group, never truncated") {
    val matches = Out.groups(run._1, "exact-matches")
    (0 until scenarios).foreach { i =>
      val g = matches.find(_.identifier == "orcid:" + orcid(1, i)).get
      assertEquals(g.memberCount, 2)
      assert(!g.truncated)
      assert(matches.exists(_.identifier == "orcid:" + orcid(2, i)))
    }
  }

  test("ADV-10.01 (P4-21) a member collapsed in a spilled block meets its no-ID partner later") {
    val sets = blockSets
    (0 until scenarios).foreach { i =>
      val k = "A" + i
      assert(
        sets.exists(s => s(mention(k + "p")) && s(mention(k + "up"))),
        "no block holds p and u_p of scenario " + i
      )
      assert(
        sets.exists(s => s(mention(k + "q")) && s(mention(k + "uq"))),
        "no block holds q and u_q of scenario " + i
      )
    }
    // the level-0 block really spilled in every scenario (this is a spilled-block fixture)
    assert(run._2.counter("OVERSIZE_BLOCKS") >= scenarios.toLong)
    assert(run._2.counter("REKEYED_MEMBERS") >= (4 * scenarios).toLong)
  }

  test(
    "ADV-10.02 (P4-21) the exact pair is still collapsed at the finer level, not blocked twice"
  ) {
    // p and q are in different year buckets, so they never share a final block
    val sets = blockSets
    (0 until scenarios).foreach { i =>
      val k = "A" + i
      assert(!sets.exists(s => s(mention(k + "p")) && s(mention(k + "q"))))
    }
  }

  test("ADV-10.03 (P4-21) at the last level an oversize block lists its collapsed members too") {
    val listed = oversizeListed
    (0 until scenarios).foreach { j =>
      List("p", "q", "u1", "u2").foreach { s =>
        assert(listed(mention("B" + j + s)), "not listed in oversize-blocks: B" + j + s)
      }
    }
    // none of them is in a bounded block: they are all accounted for in oversize-blocks only
    val inBlocks = blockSets.flatten.toSet
    (0 until scenarios).foreach(j =>
      List("p", "q", "u1", "u2").foreach(s => assert(!inBlocks(mention("B" + j + s))))
    )
  }
}
