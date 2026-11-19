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

  // Part C: p and q share the ORCID and the year 2010, so they meet in the same finer-level block
  // with u (no ORCID, 2010). w (1970) makes the level-0 block spill: p, u, w are three blocked
  // members above the cap 2 (q is collapsed in it, and the collapse is void in a spilled block).
  private def surnameC(i: Int) = "Zq" + letters(i)

  private val worksC: List[String] = (0 until scenarios).toList.flatMap { i =>
    val name = "Fa " + surnameC(i)
    val o = Some(orcid(3, i))
    // E1 (J03 `dblpname`): the exact dblp name is an identity key, so mentions that share the exact
    // name form an exact group of their own. The blocking key strips the four-digit dblp suffix, so
    // u ("... 0001") and w ("... 0002") still block with p and q, but differ as exact dblp names.
    // Only p and q (the same name and the same ORCID) form an exact group; u and w stay unlinked.
    List(
      work("conf/sp/C" + i + "p", name, o, 2010, venue = true),
      work("conf/sp/C" + i + "q", name, o, 2010, venue = true),
      work("conf/sp/C" + i + "u", name + " 0001", None, 2010, venue = true),
      work("conf/sp/C" + i + "w", name + " 0002", None, 1970, venue = true)
    )
  }

  private lazy val dir = tempDir("spill-collapse")
  private lazy val p4 = params(dir, "spill", 1, maxBlock = 2)
  private lazy val p5 = params(dir, "spill", 2, maxBlock = 2)
  private lazy val conf = localConf(dir)

  private lazy val run = {
    val f =
      writeLatin1(dir.resolve("in").resolve("s.xml"), dblpDocument((worksA ++ worksB ++ worksC)*))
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
    // the same J05 chain with the collapse disabled: no exact-group input (all else identical)
    val p5off = params(dir, "spill", 3, maxBlock = 2)
    val j05off = BlockingKeyJob.run(
      conf,
      p5off,
      List(j07.outputPath + "mention-blocking-inputs"),
      List(j07.outputPath + "work-blocking-inputs"),
      Nil,
      Nil
    )
    assert(j05off.rounds.forall(_.success), j05off.rounds.map(_.diagnostics).mkString("; "))
    offResult = j05off
    (j04, j05, mentionOf)
  }

  private var offResult: org.scholarchain.hadoop.BlockingResult = _

  private def setsOf(r: org.scholarchain.hadoop.BlockingResult): List[Set[String]] =
    r.rounds
      .flatMap(x => lines(x.outputPath, "blocks"))
      .map(upickle.default.read[BlockRecord](_))
      .map(_.members.map(_.entityId).toSet)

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
    // E1 fixture guard (scenario C): u and w differ from p and q as exact dblp names, so they are
    // in no exact group, and the only group of p and q is the ORCID pair (plus its dblpname twin)
    val allMembers = (matches ++ Out.groups(run._1, "exact-conflicts")).map(g => g.identifier -> g)
    (0 until scenarios).foreach { i =>
      val k = "C" + i
      val (p, q, u, w) = (mention(k + "p"), mention(k + "q"), mention(k + "u"), mention(k + "w"))
      val withUW = allMembers.filter(_._2.members.exists(m => m._2 == u || m._2 == w))
      assertEquals(withUW.map(_._1), Nil, "u or w is in an exact group in scenario " + i)
      val ofP = allMembers.filter(_._2.members.exists(_._2 == p))
      assert(ofP.forall(_._2.members.map(_._2).toSet == Set(p, q)), "p's groups are not {p, q}")
      assert(ofP.exists(_._1 == "orcid:" + orcid(3, i)))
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
    "ADV-10.02 (P4-21) p and q reach the same finer-level block and the exact pair collapses there"
  ) {
    def check(sets: List[Set[String]], collapsing: Boolean): Unit =
      (0 until scenarios).foreach { i =>
        val k = "C" + i
        val (p, q, u) = (mention(k + "p"), mention(k + "q"), mention(k + "u"))
        // the pair is never blocked together (a collapse drops one of them from the block)
        assert(!sets.exists(s => s(p) && s(q)), "p and q share a block in scenario " + i)
        val withU = sets.filter(s => s(u) && (s(p) || s(q)))
        if (collapsing)
          assert(
            withU.exists(s => s == Set(p, u) || s == Set(q, u)),
            "no finer block holds u and exactly one of p, q in scenario " + i
          )
        else
          assert(withU.isEmpty, "collapse disabled but a bounded block formed in scenario " + i)
      }
    val on = blockSets
    // the collapse really ran (final drops) and the level-0 block really spilled
    assert(run._2.counter("EXACT_GROUP_MEMBERS_COLLAPSED") >= scenarios.toLong)
    assert(run._2.counter("OVERSIZE_BLOCKS") >= scenarios.toLong)
    check(on, collapsing = true)
    // same fixture, collapse disabled (no exact-group input): p, q, u form a block of three,
    // above the cap, so there is no bounded block {x, u} and no collapse is counted
    assertEquals(offResult.counter("EXACT_GROUP_MEMBERS_COLLAPSED"), 0L)
    check(setsOf(offResult), collapsing = false)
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
