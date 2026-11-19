package org.scholarchain.hadoop

import java.nio.file.Path
import org.scholarchain.core.{ByteOrder, Ids, MatchCandidate, StableIds, Wire}
import org.scholarchain.entityresolution.keys.{
  BlockingKeys,
  KeyResult,
  MatchFeatures,
  ResearcherKeyInput
}

/** J05 BlockingKeyJob and J06 CandidateJoinJob on the LocalJobRunner, with a deliberately low
  * `maxBlockSize` of 5 so that the oversize paths run.
  *
  * Fixture (generated, see [[fixture]]):
  *   - 24 papers of "Wei Wang", one for each year 2000 to 2023, each with its own coauthor. The
  *     common-name block `rk1|0|wang|w` has 24 members and must be split by the year level.
  *   - 7 one-author works titled "Editorial" (2020, one venue, author "Same Author"). Nothing
  *     separates them: the work block is still oversize after the last key level (3), and the 7
  *     mentions of "Same Author" have no finer key after level 2.
  *   - one author written as "-", which has no blocking key.
  */
class BlockingSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(900, "s")

  private val Cap = 5

  private def pair(i: Int): String =
    "" + ('a' + i / 26).toChar + ('a' + i % 26).toChar

  private def fixture: String = {
    val wang = (0 until 24).map { i =>
      val venue = if (i % 2 == 0) "Venue A" else "Venue B"
      "<inproceedings mdate=\"2021-01-01\" key=\"conf/bk/WW" + pair(
        i
      ) + "\"><author>Wei Wang</author>" +
        "<author>Gina Zeta" + pair(i) + "</author><title>Study topic" + pair(i) +
        " graphs</title><booktitle>" + venue + "</booktitle><year>" + (2000 + i) +
        "</year></inproceedings>"
    }
    val editorials = (0 until 7).map { i =>
      "<inproceedings mdate=\"2021-01-01\" key=\"conf/bk/Ed" + pair(i) +
        "\"><author>Same Author</author><title>Editorial</title><booktitle>Venue Z</booktitle>" +
        "<year>2020</year></inproceedings>"
    }
    val nokey =
      "<inproceedings mdate=\"2021-01-01\" key=\"conf/bk/NoKey\"><author>-</author><title>Unnamed deeds</title>" +
        "<booktitle>Venue Q</booktitle><year>2010</year></inproceedings>"
    TestSupport.dblpDocument((wang ++ editorials :+ nokey)*)
  }

  final case class Chain(
      j01: JobResult,
      j07: JobResult,
      j05: BlockingResult,
      j06: JobResult,
      params: JobParams,
      dir: Path
  )

  private def chain(attempt: Int = 1, reducers: Int = 2, cap: Int = Cap): Chain = {
    val dir = TestSupport.tempDir("blocking")
    val file = TestSupport.write(dir.resolve("in/bk.xml"), fixture)
    val params = TestSupport.params(
      dir.resolve("out"),
      "blocking",
      attempt,
      maxBlock = cap,
      reducers = reducers
    )
    val conf = TestSupport.localConf(dir)
    val j01 = DblpExtractJob.run(conf, params, List(file.toString))
    assert(j01.success, j01.diagnostics)
    val j07 = PublicationTeamJob.run(
      conf,
      params,
      List(j01.outputPath + "works"),
      List(j01.outputPath + "author-mentions")
    )
    assert(j07.success, j07.diagnostics)
    val j05 = BlockingKeyJob.run(
      conf,
      params,
      List(j07.outputPath + "mention-blocking-inputs"),
      List(j07.outputPath + "work-blocking-inputs"),
      List(j01.outputPath + "venues"),
      Nil
    )
    assert(j05.success, j05.rounds.map(_.diagnostics).mkString("; "))
    // these fixtures are DBLP only: the same-source skip (E2) is off here, so J06's pair mechanics
    // are tested on them; the skip has its own tests (Phase5HadoopSpec)
    val j06 =
      CandidateJoinJob.run(
        conf,
        params,
        j05.blockDirs.filter(d => new java.io.File(d).isDirectory),
        skipSameSourcePairs = Some(false)
      )
    assert(j06.success, j06.diagnostics)
    println("COUNTERS J05 " + fmt(j05.counters))
    println("COUNTERS J06 " + fmt(j06.counters))
    Chain(j01, j07, j05, j06, params, dir)
  }

  private def fmt(m: Map[String, Long]): String =
    m.filterNot(_._1.contains("@"))
      .toList
      .sortBy(_._1)
      .map { case (k, v) => k + "=" + v }
      .mkString(" ")

  private lazy val normal: Chain = chain()

  private def blocks(c: Chain): List[BlockRecord] =
    c.j05.rounds
      .flatMap(r => TestSupport.lines(r.outputPath, "blocks"))
      .map(upickle.default.read[BlockRecord](_))

  private def oversize(c: Chain): List[OversizeBlockMember] =
    c.j05.rounds
      .flatMap(r => TestSupport.lines(r.outputPath, "oversize-blocks"))
      .map(upickle.default.read[OversizeBlockMember](_))

  // ---- J05 ------------------------------------------------------------------------------------

  test("J05 splits the common-name block with the year level and reports the group sizes") {
    val c = normal
    val bs = blocks(c)
    val wang = bs.filter(_.blockingKey.startsWith("rk1|1|wang|w|"))
    // no block of the level-0 key: the 24-member group was re-keyed, not emitted
    assert(!bs.exists(_.blockingKey == "rk1|0|wang|w"))
    assertEquals(wang.size, 10)
    assertEquals(
      wang.map(b => b.blockingKey.stripPrefix("rk1|1|wang|w|") -> b.memberCount).toMap,
      Map(
        "2000" -> 5,
        "2005" -> 5,
        "2010" -> 5,
        "2015" -> 5,
        "2020" -> 4,
        "2000h" -> 3,
        "2005h" -> 5,
        "2010h" -> 5,
        "2015h" -> 5,
        "2020h" -> 5
      )
    )
    assert(wang.forall(b => b.kind == "researcher" && b.level == 1))
    assert(wang.forall(b => b.members.size <= Cap && b.members.size == b.memberCount))
    // members are in byte order of their IDs, and every member is a Wei Wang mention
    assert(wang.forall(b => b.members.map(_.entityId) == b.members.map(_.entityId).sorted))
    assert(wang.forall(_.members.forall(_.name == "Wei Wang")))
    assertEquals(c.j05.counter(C.LargestBlockBeforeRekey), 24L)
    assertEquals(c.j05.counter(C.LargestBlockAfterRekey), 5L)
    assertEquals(c.j05.counter(C.LargestBlock), 24L)
    assertEquals(c.j05.counter(C.BlocksEmitted), 10L)
    assertEquals(c.j05.counter(C.BlockMembersEmitted), 47L)
    assert(c.j05.counter(C.RekeyedMembers) >= 24)
    assert(c.j05.counter(C.OversizeBlocks) >= 3)
    // the keys come from entityResolutionKeys: a member's key at level 1 is what the function gives
    val sample = wang.flatMap(_.members).find(_.workId.endsWith("WWab")).get
    val expected = BlockingKeys.ResearcherV1.keysAt(
      1,
      ResearcherKeyInput(sample.name, sample.year, sample.venue, sample.people, sample.affiliation)
    )
    expected match {
      case KeyResult.Keys(ks) =>
        assert(
          ks.forall(k =>
            wang.exists(b => b.blockingKey == k && b.members.exists(_.entityId == sample.entityId))
          )
        )
      case other => fail(other.toString)
    }
  }

  test("J05: a block that is still oversize after the last level, and members with no finer key") {
    val c = normal
    val over = oversize(c)
    val works = over.filter(_.kind == "work")
    val people = over.filter(_.kind == "researcher")
    // 7 works titled "Editorial": same key at levels 0 to 3, so they end in the oversize output
    assertEquals(works.size, 7)
    assert(works.forall(w => w.reason == "last_level_oversize" && w.level == 3))
    assert(works.forall(_.blockingKey.startsWith("wk1|3|")))
    // 7 mentions of "Same Author": no coauthor, no affiliation, so no key after level 2. Each is in
    // the two year-bucket groups of level 2, so it is written twice.
    assertEquals(people.size, 14)
    assert(people.forall(p => p.reason == "no_finer_key" && p.level == 2))
    assertEquals(people.map(_.entityId).distinct.size, 7)
    assertEquals(c.j05.counter(C.OversizeMembers), 21L)
    // the 7 mentions of "Same Author" were re-keyed from two oversize groups of level 1, so each
    // arrives twice in each of the two groups of level 2: 14 copies removed
    assertEquals(c.j05.counter(C.DuplicateMembers), 14L)
    assertEquals(c.j05.counter(C.OversizeFinalBlocks), 3L)
    assertEquals(c.j05.counter(C.LargestOversizeBlock), 7L)
    val summaries = c.j05.rounds
      .flatMap(r => TestSupport.lines(r.outputPath, "oversize-block-summaries"))
      .map(upickle.default.read[OversizeBlockSummary](_))
    assert(summaries.forall(s => s.blockSize == s.rekeyedMembers + s.oversizeMembers))
    assertEquals(summaries.map(_.blockSize).max, 24L)
    assert(summaries.exists(s => s.blockingKey == "rk1|0|wang|w" && s.rekeyedMembers == 24))
    // nothing is lost: every record of the fixture is in a block, a singleton or the oversize output
    assertEquals(c.j05.rounds.size, 4) // key levels 0 to 3 for the works
  }

  test("J05 pending/ is intermediate but carries schemaVersion and provenance (P4-13 item 11)") {
    val c = normal
    val pending =
      c.j05.rounds.flatMap(r => TestSupport.lines(r.outputPath, "pending")).map(ujson.read(_))
    assert(pending.nonEmpty)
    assert(pending.forall(_("schemaVersion").num == 1))
    assert(pending.forall(_("provenance")("runId").str == c.params.runId))
    assert(pending.forall(_("provenance")("policyVersion").str == PolicyVersions.J05))
    assert(pending.forall(_("provenance")("sourceRecordId").str.nonEmpty))
  }

  test("J05: a mention with no usable name has no blocking key: counted and rejected") {
    val c = normal
    assertEquals(c.j05.counter(C.MissingKey), 1L)
    val rejected =
      c.j05.rounds.flatMap(r => TestSupport.lines(r.outputPath, "rejects/missing_blocking_key"))
    assertEquals(rejected.size, 1)
    assert(rejected.head.contains("empty-name"))
  }

  test("J05 conserves its input: every record is blocked or counted as a missing key") {
    val c = normal
    // round 0 reads the 32 works and the 56 mentions of the fixture
    val r0 = c.j05.rounds.head
    assertEquals(r0.counter(C.InputRecords), 32L + 56L)
    assertEquals(r0.counter(C.AcceptedRecords), 88L) // none excluded, none malformed
    assertEquals(r0.counter(C.ExactGroupMembersCollapsed), 0L) // no J04 output is given
    assertEquals(r0.counter(C.MissingKey), 1L) // the author "-"
    assertEquals(r0.counter(C.SchemaFailures), 0L)
  }

  test("J05 output is deterministic: another run ID and another reducer count") {
    val again = chain(attempt = 2, reducers = 3)
    def canon(c: Chain, dir: String): List[String] =
      c.j05.rounds
        .flatMap(r => TestSupport.lines(r.outputPath, dir))
        .map(_.replace(c.params.runId, "RUN"))
        .sorted
    for (d <- List("blocks", "oversize-block-summaries"))
      assertEquals(canon(again, d), canon(normal, d), d)
    // the oversize members are the same set (sorted, ignoring run IDs)
    assertEquals(canon(again, "oversize-blocks"), canon(normal, "oversize-blocks"))
    for (
      n <- List(
        C.BlocksEmitted,
        C.BlockMembersEmitted,
        C.OversizeMembers,
        C.LargestBlockBeforeRekey
      )
    )
      assertEquals(again.j05.counter(n), normal.j05.counter(n), n)
  }

  test("with a cap above every group nothing is re-keyed and nothing is oversize") {
    val c = chain(attempt = 3, cap = 1000)
    assertEquals(c.j05.counter(C.OversizeBlocks), 0L)
    assertEquals(c.j05.counter(C.RekeyedMembers), 0L)
    assertEquals(c.j05.counter(C.OversizeMembers), 0L)
    assertEquals(c.j05.rounds.size, 1)
    val bs = blocks(c)
    assert(bs.exists(b => b.blockingKey == "rk1|0|wang|w" && b.memberCount == 24))
    assert(bs.exists(b => b.kind == "work" && b.memberCount == 7))
    assertEquals(c.j05.counter(C.LargestBlockBeforeRekey), 24L)
    assertEquals(c.j05.counter(C.LargestBlockAfterRekey), 24L)
  }

  // ---- J06 ------------------------------------------------------------------------------------

  private def candidates(c: Chain): List[MatchCandidate] =
    TestSupport
      .lines(c.j06.outputPath, "candidates")
      .map(l => Wire.read[MatchCandidate](l).fold(e => fail(e.toString), identity))

  test(
    "J06 emits one MatchCandidate for each pair that shares a year bucket, de-duplicated by pair"
  ) {
    val c = normal
    val cs = candidates(c)
    def a(y: Int) = y / 5 * 5
    def b(y: Int) = (y + 2) / 5 * 5
    val years = 2000 until 2024
    val sharing = for {
      x <- years
      y <- years
      if x < y && (a(x) == a(y) || b(x) == b(y))
    } yield (x, y)
    assertEquals(
      c.j06.counter(C.PairsExpanded),
      89L
    ) // 46 pairs in the 5-year buckets, 43 in the shifted ones
    assertEquals(cs.size, sharing.size)
    assertEquals(c.j06.counter(C.CandidatesEmitted), sharing.size.toLong)
    assertEquals(c.j06.counter(C.DuplicateCandidates), 89L - sharing.size)
    assertEquals(
      TestSupport.rejectReasons(c.j06.outputPath),
      if (89 > sharing.size) List("duplicate_candidate") else Nil
    )
    // the kept blocking key of a pair is the byte-order smallest key of the blocks that hold it
    cs.foreach { m =>
      assert(m.leftId < m.rightId)
      assert(Ids.isMentionId(m.leftId) && Ids.isMentionId(m.rightId))
      assertEquals(m.candidateId, StableIds.matchCandidateId(m.leftId, m.rightId, m.blockingKey))
      assert(m.features.keys.forall(_.startsWith(MatchFeatures.FeatureVersion + ".")))
      assert(m.features.contains("f1.name_exact"))
      assertEquals(m.provenance.runId, c.params.runId)
    }
    val keysOfPair = blocks(c)
      .filter(_.kind == "researcher")
      .flatMap { bk =>
        val ids = bk.members.map(_.entityId)
        for (x <- ids; y <- ids if x < y) yield ((x, y), bk.blockingKey)
      }
      .groupBy(_._1)
      .view
      .mapValues(_.map(_._2).min(ByteOrder.ordering))
      .toMap
    assertEquals(cs.map(m => (m.leftId, m.rightId) -> m.blockingKey).toMap, keysOfPair)
    assertEquals(cs.map(m => (m.leftId, m.rightId)).distinct.size, cs.size)
  }

  test("J06: the features are those of entityResolutionKeys, the same for the same pair") {
    val c = normal
    val cs = candidates(c)
    val byId = blocks(c).flatMap(_.members).map(m => m.entityId -> m).toMap
    val m = cs.head
    val l = byId(m.leftId)
    val r = byId(m.rightId)
    def profile(x: BlockMember) =
      org.scholarchain.entityresolution.keys.ResearcherProfile(
        x.name,
        x.year,
        x.venue,
        x.people,
        x.affiliation,
        x.externalIds
      )
    assertEquals(m.features, MatchFeatures.researcherFeatures(profile(l), profile(r)))
    assertEquals(m.features("f1.name_exact"), 1.0)
  }

  test("J06 on a pair of works: mention-mention and work-work endpoints are never mixed") {
    val c = chain(attempt = 4, cap = 1000)
    val cs = candidates(c)
    val workPairs = cs.filter(m => Ids.isWorkId(m.leftId))
    assert(cs.forall(m => Ids.isMentionId(m.leftId) == Ids.isMentionId(m.rightId)))
    assertEquals(workPairs.size, 21) // 7 works that share a key: 7 * 6 / 2
    assert(workPairs.forall(_.blockingKey.startsWith("wk1|0|")))
    assert(workPairs.forall(m => m.features("f1.title_exact") == 1.0))
    // the 7 mentions of "Same Author" are from 7 different works: pairs are kept, 21 of them
    assertEquals(
      cs.count(m => Ids.isMentionId(m.leftId) && m.blockingKey.startsWith("rk1|0|author|s")),
      21
    )
  }

  test("J06: two mentions of one work are never paired (counted), and a pair is kept once") {
    val dir = TestSupport.tempDir("samework")
    val doc = TestSupport.dblpDocument(
      "<article mdate=\"2021-01-01\" key=\"journals/sw/A\"><author>Wei Wang</author><author>Wei Wang</author><author>Wei Wang 0001</author><title>Same work</title><year>2020</year></article>"
    )
    val file = TestSupport.write(dir.resolve("in/sw.xml"), doc)
    val params = TestSupport.params(dir.resolve("out"), "samework", 1)
    val conf = TestSupport.localConf(dir)
    val j01 = DblpExtractJob.run(conf, params, List(file.toString))
    val j07 = PublicationTeamJob.run(
      conf,
      params,
      List(j01.outputPath + "works"),
      List(j01.outputPath + "author-mentions")
    )
    val j05 = BlockingKeyJob.run(
      conf,
      params,
      List(j07.outputPath + "mention-blocking-inputs"),
      Nil,
      Nil,
      Nil
    )
    assert(j05.success)
    assertEquals(j05.counter(C.BlocksEmitted), 1L)
    val skipped = CandidateJoinJob.run(conf, params, j05.blockDirs)
    assertEquals(skipped.counter(C.SameWorkPairsSkipped), 3L)
    assertEquals(skipped.counter(C.CandidatesEmitted), 0L)
    val p2 = TestSupport.params(dir.resolve("out2"), "samework", 2)
    val kept = CandidateJoinJob.run(
      conf,
      p2,
      j05.blockDirs,
      skipSameWorkPairs = Some(false),
      skipSameSourcePairs = Some(false)
    )
    assertEquals(kept.counter(C.SameWorkPairsSkipped), 0L)
    assertEquals(kept.counter(C.CandidatesEmitted), 3L)
  }

  test("J06 rejects a block above the cap and a malformed block, with counters") {
    val dir = TestSupport.tempDir("badblocks")
    val p = org.scholarchain.core.Provenance(
      org.scholarchain.core.SourceType.ScholarChain,
      "snap",
      "k",
      TestSupport.runId("badblocks"),
      "p",
      1
    )
    def member(i: Int) = BlockMember(
      "sc-mention:v1:" + i.toString * 64,
      "dblp:conf/x/W" + i,
      "A B",
      Some(2020),
      None,
      Nil,
      None,
      Nil
    )
    val big = BlockRecord(1, "rk1|0|b|a", "researcher", 0, 4, (1 to 4).map(member).toList, p)
    val skew = big.copy(memberCount = 9)
    val file = TestSupport.write(
      dir.resolve("blocks/part-0.jsonl"),
      List(upickle.default.write(big), upickle.default.write(skew), "{broken").mkString("\n") + "\n"
    )
    val params = TestSupport.params(dir.resolve("out"), "badblocks", 1, maxBlock = 3)
    val r =
      CandidateJoinJob.run(TestSupport.localConf(dir), params, List(dir.resolve("blocks").toString))
    assert(r.success, r.diagnostics)
    assertEquals(r.counter(C.OversizeBlocks), 1L)
    assertEquals(r.counter(C.SchemaFailures), 2L)
    assertEquals(r.counter(C.CandidatesEmitted), 0L)
    assertEquals(TestSupport.rejectReasons(r.outputPath), List("oversize_block", "schema_failure"))
    assert(file.toFile.exists())
  }
}
