package org.scholarchain.hadoop

import org.apache.hadoop.fs.Path
import org.scholarchain.core.{
  EntityKind,
  ExactIdentifierGroup,
  IdentifierIndexEntry,
  Provenance,
  SourceType
}

/** P4-21, P4-22 and P4-28 at module level. Every case runs J04's real output into J05.
  *
  *   - P4-21 (review-report-2 finding 1): a collapse is final only in a block that ends within the
  *     cap. If the block spills, every member is re-keyed with it, collapsed ones included.
  *   - P4-22 (finding 2): J05 reads J04's `oversize-groups/` as well as `exact-truncated/`. A
  *     member of a truncated group is never dropped, also when it is in a complete group.
  *   - P4-28: J05 records two block-size histograms in `_task-stats/` and the job summary.
  *
  * IDs are `sc-mention:v1:<64 x char>`.
  */
class CollapseSpillSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(600, "s")

  private val Orc1 = "orcid:0000-0002-1825-0097"

  private def id(c: Char): String = "sc-mention:v1:" + c.toString * 64

  private def prov(i: String, run: String): Provenance =
    Provenance(SourceType.Dblp, "snap", i, run, "p", 1)

  private def entry(run: String, identifier: String, c: Char, all: List[String]): String =
    upickle.default.write(
      IdentifierIndexEntry(
        1,
        identifier,
        identifier.takeWhile(_ != ':'),
        EntityKind.MentionEntity,
        id(c),
        all,
        prov(id(c), run)
      )
    )

  private def input(run: String, c: Char, name: String, year: Int, all: List[String]): String =
    upickle.default.write(
      MentionBlockingInput(
        1,
        id(c),
        "dblp:conf/x/W" + c,
        name,
        Some(year),
        None,
        Nil,
        None,
        all,
        prov(id(c), run)
      )
    )

  final case class Chained(j04: JobResult, j05: BlockingResult)

  /** `j04Cap` is J04's group cap, `cap` the J05 block cap. */
  private def chained(
      label: String,
      index: List[(String, Char, List[String])],
      mentions: List[(Char, String, Int, List[String])],
      j04Cap: Int,
      cap: Int
  ): Chained = {
    val dir = TestSupport.tempDir(label)
    val run = TestSupport.runId(label, 1)
    val idx = TestSupport.write(
      dir.resolve("index/part-0.jsonl"),
      index.map { case (i, c, all) => entry(run, i, c, all) }.mkString("\n") + "\n"
    )
    val men = TestSupport.write(
      dir.resolve("men/part-0.jsonl"),
      mentions.map { case (c, n, y, all) => input(run, c, n, y, all) }.mkString("\n") + "\n"
    )
    val p4 = TestSupport.params(dir.resolve("out"), label, 1, maxBlock = j04Cap)
    val p5 = TestSupport.params(dir.resolve("out"), label, 2, maxBlock = cap)
    val conf = TestSupport.localConf(dir)
    val j04 = ExactIdentifierJoinJob.run(conf, p4, List(idx.toString))
    assert(j04.success, j04.diagnostics)
    val j05 = BlockingKeyJob.run(
      conf,
      p5,
      List(dir.resolve("men").toString),
      Nil,
      Nil,
      List(j04.outputPath)
    )
    assert(j05.success, j05.rounds.map(_.diagnostics).mkString("; "))
    Chained(j04, j05)
  }

  private def blockRecords(x: Chained): List[BlockRecord] =
    x.j05.rounds
      .flatMap(r => TestSupport.lines(r.outputPath, "blocks"))
      .map(upickle.default.read[BlockRecord](_))

  private def members(b: BlockRecord): Set[String] = b.members.map(_.entityId).toSet

  // ----- P4-21 -----------------------------------------------------------------------------

  // The reviewer's example, cap 2. Level 0 block `wang|y` holds m1, x, y, m2, u in ID order.
  // m1 (1960) and m2 (2020) are in exact group G (ORCID 1). u ("Y. Wang", 2020) has no ID. At the
  // level-0 block, m1 is blocked, x and y make 3 > 2, so the block spills. m2 came after m1 in G,
  // so it was a collapse candidate. Before the fix m2 was dropped for good, and u met nobody in 2020.
  private val reviewIndex =
    List((Orc1, '1', List(Orc1)), (Orc1, '4', List(Orc1)))
  private val reviewMentions = List(
    ('1', "Yan Wang", 1960, List(Orc1)), // m1
    ('2', "Yu Wang", 1980, Nil), // x
    ('3', "Yi Wang", 2000, Nil), // y
    ('4', "Yan Wang", 2020, List(Orc1)), // m2
    ('5', "Y. Wang", 2020, Nil) // u
  )

  private lazy val review = chained("spill-review", reviewIndex, reviewMentions, 1000, 2)

  test(
    "P4-21: a member collapsed before a spill is re-keyed, so (u, m2) forms at the finer level"
  ) {
    val pair = blockRecords(review).filter(b => members(b).contains(id('4')))
    assert(
      pair.exists(b => members(b) == Set(id('4'), id('5')) && b.level >= 1),
      "no finer block holds m2 and u: " + blockRecords(review).map(b => b.blockingKey -> members(b))
    )
  }

  test("P4-21: the block spilled, and nothing was dropped for good") {
    val r0 = review.j05.rounds.head
    assertEquals(r0.counter(C.OversizeBlocks), 1L)
    assertEquals(r0.counter(C.RekeyedMembers), 5L) // all five, collapsed candidate m2 included
    // EXACT_GROUP_MEMBERS_COLLAPSED counts only final drops: none here, in any round
    assertEquals(review.j05.counter(C.ExactGroupMembersCollapsed), 0L)
    // the summary of the spilled block counts all five arrived members
    val s = TestSupport
      .lines(r0.outputPath, "oversize-block-summaries")
      .map(upickle.default.read[OversizeBlockSummary](_))
    assertEquals(
      s.map(x => (x.blockingKey, x.blockSize, x.rekeyedMembers)),
      List(("rk1|0|wang|y", 5L, 5L))
    )
  }

  test("P4-21: at the finer level the collapse is applied again from the start") {
    // m1 and m2 are in G but in different year blocks (1960, 2020), so neither collapses; and a
    // block that holds both ends within the cap and drops the later one, counted once
    val chain = chained(
      "spill-again",
      reviewIndex,
      List(
        ('1', "Yan Wang", 2020, List(Orc1)), // m1
        ('2', "Yu Wang", 1980, Nil),
        ('3', "Yi Wang", 2000, Nil),
        ('4', "Yan Wang", 2020, List(Orc1)), // m2: same year as m1
        ('5', "Y. Wang", 2020, Nil)
      ),
      1000,
      2
    )
    val r0 = chain.j05.rounds.head
    assertEquals(r0.counter(C.OversizeBlocks), 1L)
    // round 1: the 2020 blocks hold m1, m2 and u. m1 is blocked, m2 is collapsed, u is blocked:
    // two members, within the cap, so the collapse is final there (two keys per mention: 2020 and
    // 2020h, so the drop happens in two blocks)
    val finer = blockRecords(chain).filter(_.level == 1)
    assert(finer.exists(b => members(b) == Set(id('1'), id('5'))), finer.toString)
    assert(!finer.exists(b => members(b).contains(id('4'))), finer.toString)
    assertEquals(chain.j05.rounds(1).counter(C.ExactGroupMembersCollapsed), 2L)
  }

  test(
    "P4-21: a collapse buffer that overflows is a spill; at the last level every member is listed"
  ) {
    // one complete group of four mentions with one name and one year. Cap 2: g1 is blocked, g2 to
    // g4 collapse, 3 > 2 collapsed members is a spill. The next level gives the same block, which
    // spills again; no finer key exists, so all four members, collapsed ones included, are listed in
    // oversize-blocks/. Nothing is dropped.
    val chain = chained(
      "spill-buffer",
      List('1', '2', '3', '4').map(c => (Orc1, c, List(Orc1))),
      List('1', '2', '3', '4').map(c => (c, "Dee Kay", 2020, List(Orc1))),
      1000,
      2
    )
    val listed = chain.j05.rounds
      .flatMap(r => TestSupport.lines(r.outputPath, "oversize-blocks"))
      .map(upickle.default.read[OversizeBlockMember](_))
    // a mention has two year keys (2020 and 2020h); each block lists all four members
    val byBlock =
      listed.groupBy(_.blockingKey).map { case (k, ms) => k -> ms.map(_.entityId).sorted }
    assertEquals(byBlock.keySet.size, 2)
    byBlock.values.foreach(ms => assertEquals(ms, List('1', '2', '3', '4').map(id).sorted))
    assertEquals(blockRecords(chain), Nil)
    assertEquals(chain.j05.counter(C.ExactGroupMembersCollapsed), 0L)
    assertEquals(chain.j05.rounds.head.counter(C.OversizeBlocks), 1L)
    assert(chain.j05.counter(C.OversizeFinalBlocks) >= 1L)
  }

  // ----- P4-22 -----------------------------------------------------------------------------

  // Reviewer's example. ORCID X is held by e1 < e2 < e3: with J04 cap 2 the group is truncated,
  // e3 is evicted to oversize-groups/. e1 is also in complete group B with g < e1, and e3 is in
  // complete group A with h < e3. All five share one key. e1 is listed in exact-truncated/ and e3 is
  // only in oversize-groups/. Neither may be collapsed.
  private val GroupB = "openalex:A2" // g, e1
  private val GroupA = "openalex:A1" // h, e3
  private val truncIndex = List(
    (Orc1, '2', List(Orc1, GroupB)), // e1
    (Orc1, '3', List(Orc1)), // e2
    (Orc1, '5', List(Orc1, GroupA)), // e3
    (GroupB, '1', List(GroupB)), // g
    (GroupB, '2', List(Orc1, GroupB)), // e1
    (GroupA, '4', List(GroupA)), // h
    (GroupA, '5', List(Orc1, GroupA)) // e3
  )
  private val truncMentions = List(
    ('1', "Dee Kay", 2020, List(GroupB)),
    ('2', "Dee Kay", 2020, List(Orc1, GroupB)),
    ('3', "Dee Kay", 2020, List(Orc1)),
    ('4', "Dee Kay", 2020, List(GroupA)),
    ('5', "Dee Kay", 2020, List(Orc1, GroupA))
  )

  private lazy val trunc = chained("trunc-both", truncIndex, truncMentions, 2, 1000)

  test("P4-22: J04 puts e1 and e2 in exact-truncated/ and e3 in oversize-groups/") {
    val t = TestSupport
      .lines(trunc.j04.outputPath, "exact-truncated")
      .map(upickle.default.read[ExactIdentifierGroup](_))
    assertEquals(t.map(_.identifierKey), List(Orc1))
    assertEquals(t.head.members.map(_.entityId), List(id('2'), id('3')))
    assertEquals(
      TestSupport.lines(trunc.j04.outputPath, "oversize-groups").map(ujson.read(_)("entityId").str),
      List(id('5'))
    )
    val complete = TestSupport
      .lines(trunc.j04.outputPath, "exact-matches")
      .map(upickle.default.read[ExactIdentifierGroup](_))
    assertEquals(complete.map(_.identifierKey).sorted, List(GroupA, GroupB))
  }

  test("P4-22: a member of a truncated group is never collapsed, listed or evicted") {
    // e1 (listed in exact-truncated/) is in complete group B behind g; e3 (evicted, in
    // oversize-groups/) is in complete group A behind h. Both are blocked.
    val b = blockRecords(trunc)
    assertEquals(
      b.map(x => (x.blockingKey, members(x))),
      List(("rk1|0|kay|d", (1 to 5).map(i => id(('0' + i).toChar)).toSet))
    )
    assertEquals(trunc.j05.counter(C.ExactGroupMembersCollapsed), 0L)
  }

  // ----- P4-28 -----------------------------------------------------------------------------

  private def summary(r: JobResult): ujson.Value = {
    val file = new java.io.File(
      new java.io.File(TaskStats.dirFor(new Path(r.outputPath)).toUri.getPath),
      TaskStats.SummaryFile
    )
    ujson.read(new String(java.nio.file.Files.readAllBytes(file.toPath), "UTF-8"))
  }

  private def hist(r: JobResult, name: String): Map[String, Long] =
    summary(r)("histograms")(name).obj.map { case (k, v) => k -> v.num.toLong }.toMap

  test("P4-28: the job summary of every J05 round has the block-size histograms") {
    val r0 = review.j05.rounds.head
    // round 0: one key with five arrived members (bucket 8); the spilled block keeps all five
    assertEquals(hist(r0, "blockSizeArrived"), Map("8" -> 1L))
    assertEquals(hist(r0, "blockSizeBlocked"), Map("8" -> 1L))
    // in every round the histogram counts each reduce group once: singleton, block or spilled
    review.j05.rounds.foreach { r =>
      val summaries = TestSupport.lines(r.outputPath, "oversize-block-summaries").size.toLong
      val groups = r.counter(C.SingletonBlocks) + r.counter(C.BlocksEmitted) + summaries
      assertEquals(hist(r, "blockSizeArrived").values.sum, groups, r.outputPath)
      assertEquals(hist(r, "blockSizeBlocked").values.sum, groups, r.outputPath)
    }
    // buckets are written in increasing order, as strings of the upper bound
    val keys = summary(review.j05.rounds(1))("histograms")("blockSizeArrived").obj.keys.toList
    assertEquals(keys, keys.sorted(SizeHistogram.bucketOrder))
    // the summary is part of the run result as well
    assertEquals(review.j05.histograms("blockSizeArrived").values.sum >= 2L, true)
  }

  test("P4-28: the histogram sees collapsed members: arrived and blocked sizes differ") {
    // lee block of ExactCollapseSpec's shape: four mentions in one block, three of them in one
    // group; cap 1000. 4 arrived, 2 blocked (bucket 4 and bucket 2)
    val chain = chained(
      "hist-collapse",
      List('1', '2', '3').map(c => (Orc1, c, List(Orc1))),
      List(
        ('1', "Ann Lee", 2020, List(Orc1)),
        ('2', "Ann Lee", 2020, List(Orc1)),
        ('3', "Ann Lee", 2020, List(Orc1)),
        ('4', "Ann Lee", 2020, Nil)
      ),
      1000,
      1000
    )
    val r0 = chain.j05.rounds.head
    assertEquals(hist(r0, "blockSizeArrived"), Map("4" -> 1L))
    assertEquals(hist(r0, "blockSizeBlocked"), Map("2" -> 1L))
    assertEquals(r0.counter(C.ExactGroupMembersCollapsed), 2L)
  }

  // ----- P4-26 8a --------------------------------------------------------------------------

  test("P4-26 8a: a rerun clears its own _task-stats/ rows; stale rows are not folded") {
    val dir = TestSupport.tempDir("stale-stats")
    val run = TestSupport.runId("stale-stats", 1)
    val idx = TestSupport.write(
      dir.resolve("index/part-0.jsonl"),
      List('1', '2').map(c => entry(run, Orc1, c, List(Orc1))).mkString("\n") + "\n"
    )
    val p4 = TestSupport.params(dir.resolve("out"), "stale-stats", 1)
    val conf = TestSupport.localConf(dir)
    val out = new Path(p4.outputPath(JobNames.J04))
    // an earlier run of this output with more reducers left a row r-000004 with a huge maximum
    val stats = TaskStats.dirFor(out)
    val fs = stats.getFileSystem(conf)
    val stale = new Path(stats, "r-000004.json")
    val os = fs.create(stale, true)
    os.write(
      upickle.default
        .write(TaskStatsRow(1, JobNames.J04, p4.runId, "r", 4, Map(C.LargestBlock -> 999999L)))
        .getBytes("UTF-8")
    )
    os.close()
    assert(fs.exists(stale))
    val j04 = ExactIdentifierJoinJob.run(conf, p4, List(idx.toString))
    assert(j04.success, j04.diagnostics)
    assert(!fs.exists(stale), "the stale row of the earlier run is still there")
    assertEquals(j04.taskMaxima(C.LargestBlock), 2L) // not 999999
    assertEquals(j04.taskStatsTasks, 2) // only this run's two reducers
  }

  test(
    "P4-32: a rerun that Hadoop refuses (output exists) keeps the completed run's _task-stats/"
  ) {
    val dir = TestSupport.tempDir("refused-rerun")
    val run = TestSupport.runId("refused-rerun", 1)
    val idx = TestSupport.write(
      dir.resolve("index/part-0.jsonl"),
      List('1', '2').map(c => entry(run, Orc1, c, List(Orc1))).mkString("\n") + "\n"
    )
    val p4 = TestSupport.params(dir.resolve("out"), "refused-rerun", 1)
    val conf = TestSupport.localConf(dir)
    val first = ExactIdentifierJoinJob.run(conf, p4, List(idx.toString))
    assert(first.success, first.diagnostics)
    val stats = TaskStats.dirFor(new Path(first.outputPath))
    val fs = stats.getFileSystem(conf)
    val summary = new Path(stats, TaskStats.SummaryFile)
    val rows = fs.listStatus(stats).map(_.getPath.getName).sorted.toList
    assert(fs.exists(summary), "the first run wrote no job summary")
    def bytes(p: Path): String = {
      val in = fs.open(p)
      try new String(in.readAllBytes(), "UTF-8")
      finally in.close()
    }
    val before = bytes(summary)
    // same run ID, output exists: Hadoop refuses the rerun
    intercept[java.io.IOException](ExactIdentifierJoinJob.run(conf, p4, List(idx.toString)))
    assert(fs.exists(summary), "the refused rerun deleted the job summary")
    assertEquals(bytes(summary), before)
    assertEquals(fs.listStatus(stats).map(_.getPath.getName).sorted.toList, rows)
  }

  test("SizeHistogram buckets: powers of two, bounded, with one overflow bucket") {
    import SizeHistogram.bucket
    assertEquals(
      List(0L, 1L, 2L, 3L, 4L, 5L, 8L, 9L).map(bucket),
      List("1", "1", "2", "4", "4", "8", "8", "16")
    )
    assertEquals(bucket(1000), "1024")
    assertEquals(bucket(1024), "1024")
    assertEquals(bucket(1025), "2048")
    assertEquals(bucket(1L << 24), "16777216")
    assertEquals(bucket((1L << 24) + 1), SizeHistogram.Overflow)
    assertEquals(bucket(Long.MaxValue), SizeHistogram.Overflow)
    val sorted =
      List(SizeHistogram.Overflow, "1024", "2", "16777216", "1").sorted(SizeHistogram.bucketOrder)
    assertEquals(sorted, List("1", "2", "1024", "16777216", SizeHistogram.Overflow))
    // at most MaxExponent + 2 distinct buckets for any input
    val all =
      (0L to 40L).map(1L << _).flatMap(v => List(v - 1, v, v + 1)).filter(_ >= 0).map(bucket).toSet
    assertEquals(all.size <= SizeHistogram.MaxExponent + 2, true)
  }
}
