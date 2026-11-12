package org.scholarchain.hadoop

import java.nio.file.Path
import org.scholarchain.core.{
  AuthorMention,
  AuthorPaperRecord,
  ByteOrder,
  CoauthorPairCandidate,
  MentionTeam,
  Wire,
  WorkRecord
}

/** J01, J07 and J08 chained on a hand-checked fixture (LocalJobRunner), including the oversize path
  * with deliberately low caps, and a repeated run.
  *
  * Fixture `fixture_teams.xml` (see the file): 17 record frames, of which
  *   - 3 are rejected by J01 (unterminated title, no title, person without name),
  *   - 1 is an identical duplicate (conf/fx/Dup2) and 1 a conflicting version (conf/fx/Conf2);
  *   - 11 works and 1 person are accepted (12 distinct source records);
  *   - authors per work: 1, 2, 3, 12, 4 (one repeated name), 0, 2, 2, 3, 0 (proceedings), 2 (data),
  *     which gives 0 + 1 + 3 + 66 + 6 + 0 + 1 + 1 + 3 + 0 + 1 = 82 pairs.
  */
class PipelineSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(600, "s")

  private val Fixture = getClass.getResource("/dblp/fixture_teams.xml")
  private def fixturePath: String = new java.io.File(Fixture.toURI).getPath

  final case class Run(j01: JobResult, j07: JobResult, j08: JobResult, params: JobParams)

  private def chain(attempt: Int, maxTeam: Int, base: Path, reducers: Int = 2): Run = {
    val params = TestSupport.params(
      base.resolve("out"),
      "pipeline",
      attempt,
      maxTeam = maxTeam,
      reducers = reducers
    )
    val conf = TestSupport.localConf(base)
    val j01 = DblpExtractJob.run(conf, params, List(fixturePath))
    assert(j01.success, j01.diagnostics)
    val j07 = PublicationTeamJob.run(
      conf,
      params,
      List(j01.outputPath + "works"),
      List(j01.outputPath + "author-mentions")
    )
    assert(j07.success, j07.diagnostics)
    val j08 = CoauthorPairExpansionJob.run(conf, params, List(j07.outputPath + "publication-teams"))
    assert(j08.success, j08.diagnostics)
    List(j01, j07, j08).foreach(r =>
      println(
        "COUNTERS fixture maxTeam=" + maxTeam + " " + r.job + " " +
          r.counters
            .filterNot(_._1.contains("@"))
            .toList
            .sortBy(_._1)
            .map { case (k, v) => k + "=" + v }
            .mkString(" ")
      )
    )
    Run(j01, j07, j08, params)
  }

  private def read[T](out: String, dir: String)(implicit
      r: upickle.default.Reader[T],
      v: org.scholarchain.core.Validator[T]
  ): List[T] =
    TestSupport.lines(out, dir).map(l => Wire.read[T](l).fold(e => fail(e.toString), identity))

  private lazy val normal: Run = chain(1, 50, TestSupport.tempDir("pipeline-normal"))
  private lazy val lowCap: Run = chain(1, 3, TestSupport.tempDir("pipeline-lowcap"))

  test("J01 on the fixture: counters, rejects, duplicate and conflict") {
    val r = normal.j01
    assertEquals(r.counter(C.InputRecords), 17L)
    assertEquals(r.counter(C.AcceptedRecords), 12L)
    assertEquals(r.counter(C.DuplicateRecords), 1L)
    assertEquals(r.counter(C.ConflictRecords), 1L)
    assertEquals(r.counter(C.RejectedRecords), 5L) // 3 mapper rejects + 1 duplicate + 1 conflict
    assertEquals(r.counter(C.WorksEmitted), 11L)
    assertEquals(r.counter(C.ResearchersEmitted), 1L)
    assertEquals(r.counter(C.MentionsEmitted), 31L)
    assertEquals(r.counter(C.EditorsNotEmitted), 2L)
    assertEquals(r.counter(C.SchemaFailures), 0L)
    assertEquals(
      TestSupport.rejectReasons(r.outputPath),
      List(
        "conflicting_record",
        "duplicate_record",
        "malformed_xml",
        "missing_name",
        "missing_title"
      )
    )
    val works = read[WorkRecord](r.outputPath, "works")
    assertEquals(works.size, 11)
    // the newer version of the conflicting record wins
    assertEquals(works.find(_.workId == "dblp:conf/fx/Conf2").get.title, "New version wins.")
    // Unicode: entities and numeric references decoded, multiline title collapsed
    assertEquals(
      works.find(_.workId == "dblp:conf/fx/Uni").get.title,
      "Café naïve 张伟 and markup."
    )
    val mentions = read[AuthorMention](r.outputPath, "author-mentions")
    assertEquals(mentions.size, 31)
    val uni = mentions.filter(_.workId == "dblp:conf/fx/Uni").sortBy(_.position).map(_.rawName)
    assertEquals(uni, List("Gerhard Müller", "José García", "张伟"))
    assertEquals(
      works.find(_.workId == "dblp:conf/fx/One1").get.externalIds.last,
      "doi:10.1000/fx.one"
    )
  }

  test("J01 (P4-13 item 9): the losing version's conflict reject holds its own content, bounded") {
    val lines = TestSupport.lines(normal.j01.outputPath, "rejects/conflicting_record")
    assertEquals(lines.size, 1)
    val rej = upickle.default.read[RejectRecord](lines.head)
    assertEquals(rej.sourceRecordId, Some("conf/fx/Conf2"))
    assert(
      rej.excerpt.contains("Old version."),
      rej.excerpt
    ) // the losing version, not the winner's ID
    assert(!rej.excerpt.contains("New version wins."), rej.excerpt)
    assert(rej.excerpt.length <= Rejector.ExcerptChars + 3)
  }

  test("J07: one team per retained work, author-paper records, oversize flag") {
    val r = normal.j07
    assertEquals(r.counter(C.TeamsEmitted), 11L)
    assertEquals(r.counter(C.AuthorPapersEmitted), 31L)
    assertEquals(r.counter(C.WorksWithoutAuthors), 2L) // NoAuth, proceedings
    assertEquals(r.counter(C.OversizeAuthorTeams), 0L)
    assertEquals(r.counter(C.LargestTeam), 12L)
    val teams =
      TestSupport.lines(r.outputPath, "publication-teams").map(upickle.default.read[MentionTeam](_))
    assertEquals(teams.map(_.teamSize).sorted, List(0, 0, 1, 2, 2, 2, 2, 3, 3, 4, 12))
    val twelve = teams.find(_.workId == "dblp:conf/fx/Twelve12").get
    assertEquals(twelve.members.map(_.position), (0 until 12).toList) // author order kept
    assertEquals(twelve.members.map(_.rawName), (1 to 12).map(i => f"A$i%02d").toList)
    val papers = TestSupport
      .lines(r.outputPath, "author-papers")
      .map(upickle.default.read[AuthorPaperRecord](_))
    assertEquals(papers.size, 31)
    assert(papers.forall(p => p.teamSize == teams.find(_.workId == p.workId).get.teamSize))
    assert(papers.forall(_.provenance.runId == normal.params.runId))
  }

  test(
    "J07 (P4-8): a team that lists one normalized name twice gets one bounded reject line, and keeps its team record"
  ) {
    val r = normal.j07
    assertEquals(TestSupport.rejectReasons(r.outputPath), List("repeated_author_in_team"))
    val lines = TestSupport.lines(r.outputPath, "rejects/repeated_author_in_team")
    assertEquals(lines.size, 1) // one line per (work, normalized name)
    val rej = upickle.default.read[RejectRecord](lines.head)
    assertEquals(rej.sourceRecordId, Some("dblp:journals/fx/Rep4"))
    assertEquals(rej.reason, "repeated_author_in_team")
    assertEquals(rej.job, JobNames.J07)
    assert(rej.detail.contains("bengio, yoshua"), rej.detail)
    assert(rej.detail.contains("positions 0, 3"), rej.detail)
    assert(rej.excerpt.length <= Rejector.ExcerptChars + 3)
    assertEquals(r.counter("REPEATED_AUTHOR_NAMES"), 1L)
    assertEquals(r.counter(C.RejectedRecords), 1L)
    // the team is kept whole: 4 members, the repeated author at positions 0 and 3
    val rep = TestSupport
      .lines(r.outputPath, "publication-teams")
      .map(upickle.default.read[MentionTeam](_))
      .find(_.workId == "dblp:journals/fx/Rep4")
      .get
    assertEquals(rep.members.map(_.position), List(0, 1, 2, 3))
    assertEquals(rep.teamSize, 4)
  }

  test("J07 low cap: the oversize teams are still written, flagged and counted") {
    val r = lowCap.j07
    assertEquals(r.counter(C.TeamsEmitted), 11L)
    assertEquals(r.counter(C.OversizeAuthorTeams), 2L) // 12 and 4 authors, cap 3
    val teams =
      TestSupport.lines(r.outputPath, "publication-teams").map(upickle.default.read[MentionTeam](_))
    assertEquals(
      teams.filter(_.oversize).map(_.workId).sorted,
      List("dblp:conf/fx/Twelve12", "dblp:journals/fx/Rep4")
    )
  }

  test("P4-11: there are no per-task counters, so the counter count does not depend on tasks") {
    List(normal.j01, normal.j07, normal.j08, lowCap.j07, lowCap.j08).foreach { r =>
      assertEquals(r.counters.keys.filter(_.contains("@")).toList, Nil, r.job)
    }
    // the maxima are still reported, as plain names, from the per-task statistics output
    assertEquals(normal.j07.counter(C.LargestTeam), 12L)
    assertEquals(normal.j08.counter(C.LargestExpansion), 66L)
    assertEquals(normal.j07.taskMaxima, Map(C.LargestTeam -> 12L))
    assertEquals(
      normal.j08.taskMaxima,
      Map(C.LargestTeam -> 12L, C.LargestExpansion -> 66L)
    )
  }

  test(
    "P4-11: _task-stats/ holds one row for each task and a summary; the counters do not change with tasks"
  ) {
    val conf = TestSupport.localConf(TestSupport.tempDir("taskstats-conf"))
    val fs = org.apache.hadoop.fs.FileSystem.getLocal(conf)
    def files(r: JobResult): List[String] = {
      val dir = TaskStats.dirFor(new org.apache.hadoop.fs.Path(r.outputPath))
      fs.listStatus(dir).toList.map(_.getPath.getName).sorted
    }
    // the rows are next to the job output, so listing the output shows only data
    assert(!new java.io.File(normal.j07.outputPath, TaskStats.DirName).exists())
    assertEquals(files(normal.j07), List("job-summary.json", "r-000000.json", "r-000001.json"))
    assertEquals(normal.j07.taskStatsTasks, 2)
    val summary = ujson.read(
      new String(
        java.nio.file.Files.readAllBytes(
          java.nio.file.Paths.get(
            TaskStats.dirFor(new org.apache.hadoop.fs.Path(normal.j07.outputPath)).toUri.getPath,
            TaskStats.SummaryFile
          )
        ),
        "UTF-8"
      )
    )
    assertEquals(summary("job").str, JobNames.J07)
    assertEquals(summary("runId").str, normal.params.runId)
    assertEquals(summary("maxima")(C.LargestTeam).num.toLong, 12L)
    assertEquals(summary("counters")(C.TeamsEmitted).num.toLong, 11L)
    // five reducers: five rows, and the same counter names and values as with two
    val many = chain(5, 50, TestSupport.tempDir("pipeline-many"), reducers = 5)
    assertEquals(many.j07.taskStatsTasks, 5)
    assertEquals(many.j07.counters.keySet, normal.j07.counters.keySet)
    assertEquals(many.j07.counters, normal.j07.counters)
    assertEquals(many.j08.counters.keySet, normal.j08.counters.keySet)
    assertEquals(many.j08.taskMaxima, normal.j08.taskMaxima)
  }

  private def pairs(out: String, dir: String) =
    TestSupport
      .lines(out, dir)
      .map(l => Wire.read[CoauthorPairCandidate](l).fold(e => fail(e.toString), identity))

  test("J08: n(n-1)/2 canonical mention-level pairs per paper, with positions and provenance") {
    val r = normal.j08
    val all = pairs(r.outputPath, "coauthor-pairs")
    assertEquals(all.size, 82)
    assertEquals(r.counter(C.EmittedPairs), 82L)
    assertEquals(r.counter(C.OversizePairs), 0L)
    assertEquals(r.counter(C.OversizeTeams), 0L)
    assertEquals(r.counter(C.LargestTeam), 12L)
    assertEquals(r.counter(C.LargestExpansion), 66L)
    assertEquals(r.counter(C.SelfPairsDropped), 0L)
    val byWork = all.groupBy(_.workId).view.mapValues(_.size).toMap
    assertEquals(
      byWork,
      Map(
        "dblp:conf/fx/Two2" -> 1,
        "dblp:conf/fx/Three3" -> 3,
        "dblp:conf/fx/Twelve12" -> 66,
        "dblp:journals/fx/Rep4" -> 6,
        "dblp:conf/fx/Dup2" -> 1,
        "dblp:conf/fx/Conf2" -> 1,
        "dblp:conf/fx/Uni" -> 3,
        "dblp:data/fx/D1" -> 1
      )
    )
    // no pair for one author, none for no author
    assert(!byWork.contains("dblp:conf/fx/One1") && !byWork.contains("dblp:journals/fx/NoAuth"))
    // canonical order, distinct positions, both endpoints are mentions
    all.foreach { p =>
      assert(ByteOrder.compare(p.researcherA, p.researcherB) < 0)
      assert(p.positionA != p.positionB)
      assert(p.researcherA.startsWith("sc-mention:v1:"))
      assertEquals(p.provenance.runId, normal.params.runId)
      assertEquals(p.provenance.policyVersion, PolicyVersions.J08)
    }
    // positions travel with their mention: check against J01's mentions
    val position = read[AuthorMention](normal.j01.outputPath, "author-mentions")
      .map(m => m.mentionId -> m.position)
      .toMap
    all.foreach { p =>
      assertEquals(position(p.researcherA), p.positionA)
      assertEquals(position(p.researcherB), p.positionB)
    }
    // the three-author paper: exactly the pairs (0,1), (0,2), (1,2)
    val three = all.filter(_.workId == "dblp:conf/fx/Three3")
    assertEquals(
      three.map(p => Set(p.positionA, p.positionB)).toSet,
      Set(Set(0, 1), Set(0, 2), Set(1, 2))
    )
    // the repeated author is two mentions: 4 mentions give 6 pairs, none a self-pair
    val rep = all.filter(_.workId == "dblp:journals/fx/Rep4")
    assertEquals(rep.map(p => Set(p.positionA, p.positionB)).toSet.size, 6)
    assertEquals(rep.head.year, Some(2019))
  }

  test("J08 with deliberately low caps: the oversize path runs and nothing is dropped") {
    val r = lowCap.j08
    val normalPairs = pairs(r.outputPath, "coauthor-pairs")
    val oversize = pairs(r.outputPath, "oversize-pairs")
    assertEquals(normalPairs.size, 10)
    assertEquals(oversize.size, 72) // 66 (12 authors) + 6 (4 authors)
    assertEquals(r.counter(C.EmittedPairs), 10L)
    assertEquals(r.counter(C.OversizePairs), 72L)
    assertEquals(r.counter(C.OversizeTeams), 2L)
    assertEquals(r.counter(C.LargestTeam), 12L)
    assertEquals(r.counter(C.LargestExpansion), 66L)
    assertEquals(
      oversize.map(_.workId).toSet,
      Set("dblp:conf/fx/Twelve12", "dblp:journals/fx/Rep4")
    )
    // together they are the same pairs as without the cap
    def key(p: CoauthorPairCandidate) =
      (p.researcherA, p.researcherB, p.workId, p.positionA, p.positionB)
    assertEquals(
      (normalPairs ++ oversize).map(key).sorted,
      pairs(normal.j08.outputPath, "coauthor-pairs").map(key).sorted
    )
    val stats =
      TestSupport.lines(r.outputPath, "team-stats").map(upickle.default.read[TeamStats](_))
    assertEquals(stats.map(_.largestTeamSize).max, 12)
    assertEquals(stats.map(_.largestPairExpansion).max, 66L)
    assertEquals(stats.map(_.oversizeTeams).sum, 2L)
    assertEquals(stats.map(_.oversizePairs).sum, 72L)
    assert(stats.forall(_.maxTeamSize == 3))
  }

  test("a repeated run with another run ID gives logically equivalent output") {
    val again = chain(2, 50, TestSupport.tempDir("pipeline-again"))
    assertNotEquals(again.params.runId, normal.params.runId)
    def canon(run: Run, job: JobResult, dir: String): List[String] =
      TestSupport.lines(job.outputPath, dir).map(_.replace(run.params.runId, "RUN")).sorted
    for (dir <- List("works", "author-mentions", "researchers", "venues", "source-record-details"))
      assertEquals(canon(again, again.j01, dir), canon(normal, normal.j01, dir), dir)
    for (dir <- List("publication-teams", "author-papers"))
      assertEquals(canon(again, again.j07, dir), canon(normal, normal.j07, dir), dir)
    assertEquals(
      canon(again, again.j08, "coauthor-pairs"),
      canon(normal, normal.j08, "coauthor-pairs")
    )
    assertEquals(again.j01.counters.filter(_._1 != "x"), normal.j01.counters)
    assertEquals(
      again.j08.counters.filterNot(_._1.contains("@")),
      normal.j08.counters.filterNot(_._1.contains("@"))
    )
  }

  test(
    "team-stats carries no Hadoop task ID and is equal in two runs (defect: task ID as source)"
  ) {
    val again = chain(2, 50, TestSupport.tempDir("pipeline-stats"))
    def stats(run: Run): List[String] =
      TestSupport
        .lines(run.j08.outputPath, "team-stats")
        .map(_.replace(run.params.runId, "RUN"))
        .sorted
    assertEquals(stats(again), stats(normal))
    val all = stats(normal)
    assert(all.nonEmpty)
    assert(all.forall(!_.contains("task_")), all.toString)
    val ids = TestSupport
      .lines(normal.j08.outputPath, "team-stats")
      .map(upickle.default.read[TeamStats](_).provenance.sourceRecordId)
    // the name of the J07 part file and the split start, nothing that changes between runs
    assert(ids.forall(_.matches("team-stats:part-r-\\d{5}\\.gz@0")), ids.toString)
  }

  test("J07 also writes the blocking inputs of J05: one per work and one per mention") {
    val r = normal.j07
    val works = TestSupport.lines(r.outputPath, "work-blocking-inputs")
    val ments = TestSupport.lines(r.outputPath, "mention-blocking-inputs")
    assertEquals(works.size, 11)
    assertEquals(ments.size, 31)
    val parsed = ments.map(upickle.default.read[MentionBlockingInput](_))
    val twelve = parsed.filter(_.workId == "dblp:conf/fx/Twelve12")
    assertEquals(twelve.size, 12)
    assert(twelve.forall(_.coauthors.size == 11))
    assertEquals(r.counter(C.CoauthorsTruncated), 0L)
    val lowWorks = upickle.default
      .read[WorkBlockingInput](
        TestSupport
          .lines(lowCap.j07.outputPath, "work-blocking-inputs")
          .find(_.contains("Twelve12"))
          .get
      )
    assertEquals(lowWorks.authors.size, 3) // cut to maxTeamSize
    assertEquals(lowCap.j07.counter(C.CoauthorsTruncated) > 0, true)
  }

  test("the real DBLP sample end to end: pairs equal the sum of n(n-1)/2 over its teams") {
    val base = TestSupport.tempDir("pipeline-real")
    val params = TestSupport.params(base.resolve("out"), "pipeline-real", 1)
    val conf = TestSupport.localConf(base)
    val j01 =
      DblpExtractJob.run(
        conf,
        params,
        List(TestSupport.sample(TestSupport.DblpRealSample).toString)
      )
    val j07 = PublicationTeamJob.run(
      conf,
      params,
      List(j01.outputPath + "works"),
      List(j01.outputPath + "author-mentions")
    )
    val j08 = CoauthorPairExpansionJob.run(conf, params, List(j07.outputPath + "publication-teams"))
    assert(j01.success && j07.success && j08.success, j08.diagnostics)
    List(j01, j07, j08).foreach(r =>
      println(
        "COUNTERS real-sample " + r.job + " " +
          r.counters
            .filterNot(_._1.contains("@"))
            .toList
            .sortBy(_._1)
            .map { case (k, v) => k + "=" + v }
            .mkString(" ")
      )
    )
    val sizes =
      read[AuthorMention](j01.outputPath, "author-mentions").groupBy(_.workId).values.map(_.size)
    assertEquals(j08.counter(C.EmittedPairs), sizes.map(n => n * (n - 1) / 2L).sum)
    assertEquals(j08.counter(C.LargestTeam), sizes.max.toLong)
    assertEquals(sizes.max, 11) // conf/dac/JiangLZWGWYLWHL25
    assertEquals(j08.counter(C.LargestExpansion), 55L)
    assertEquals(j07.counter(C.TeamsEmitted), 21L) // 21 works; the 2 www records are persons
  }

  test("output of a different number of reducers has the same logical content") {
    val base = TestSupport.tempDir("pipeline-reducers")
    val params = TestSupport.params(base.resolve("out"), "pipeline", 3, reducers = 1)
    val conf = TestSupport.localConf(base)
    val j01 = DblpExtractJob.run(conf, params, List(fixturePath))
    assert(j01.success, j01.diagnostics)
    def canon(job: JobResult, runId: String, dir: String) =
      TestSupport.lines(job.outputPath, dir).map(_.replace(runId, "RUN")).sorted
    assertEquals(canon(j01, params.runId, "works"), canon(normal.j01, normal.params.runId, "works"))
    assertEquals(TestSupport.lines(j01.outputPath, "works").size, 11)
  }
}
