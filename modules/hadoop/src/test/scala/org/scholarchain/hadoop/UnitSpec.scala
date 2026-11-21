package org.scholarchain.hadoop

import org.apache.hadoop.io.Text
import org.scholarchain.core.{
  ByteOrder,
  EntityKind,
  MentionTeam,
  Provenance,
  SchemaVersions,
  SourceType,
  StableIds,
  TeamMember,
  Wire
}

/** Pure functions: key functions, pair generation, partitioner, parameters, counter folding. */
class UnitSpec extends munit.FunSuite {

  private val Run = TestSupport.runId("unit")
  private val Prov =
    Provenance(SourceType.Dblp, "snap", "conf/x/A", Run, "p", SchemaVersions.Records)

  private def team(n: Int): MentionTeam = {
    val members = (0 until n).map { i =>
      TeamMember(i, StableIds.mentionId(SourceType.Dblp, "snap", "conf/x/A", i), "Author " + i)
    }.toList
    MentionTeam(1, "dblp:conf/x/A", Some(2020), n, oversize = false, members, Prov)
  }

  // ---- pair generation, hand-checked ----------------------------------------------------------

  test("a team of 1 author has no pair, 2 have 1, 3 have 3, 10 have 45, 12 have 66") {
    val expected = Map(0 -> 0, 1 -> 0, 2 -> 1, 3 -> 3, 4 -> 6, 10 -> 45, 12 -> 66, 50 -> 1225)
    expected.foreach { case (n, pairs) =>
      assertEquals(PairExpansion.expansionSize(n), pairs.toLong, "n=" + n)
      assertEquals(PairExpansion.pairs(team(n), Run, "pv").size, pairs, "n=" + n)
    }
  }

  test("two authors: one pair, ordered by mention ID, with each position kept with its mention") {
    val t = team(2)
    val p = PairExpansion.pairs(t, Run, "pv").toList.head
    val ids = t.members.map(_.mentionId)
    assertEquals(p.researcherA, ids.min(ByteOrder.ordering))
    assertEquals(p.researcherB, ids.max(ByteOrder.ordering))
    val positionOf = t.members.map(m => m.mentionId -> m.position).toMap
    assertEquals(p.positionA, positionOf(p.researcherA))
    assertEquals(p.positionB, positionOf(p.researcherB))
    assertEquals(p.workId, "dblp:conf/x/A")
    assertEquals(p.year, Some(2020))
    assertEquals(p.provenance.policyVersion, "pv")
    assertEquals(p.provenance.sourceRecordId, "conf/x/A")
    assertEquals(
      Wire.read[org.scholarchain.core.CoauthorPairCandidate](Wire.write(p)).isRight,
      true
    )
  }

  test("three authors: the pairs are exactly {0,1}, {0,2}, {1,2}") {
    val got = PairExpansion.pairs(team(3), Run, "pv").map(p => Set(p.positionA, p.positionB)).toList
    assertEquals(got.toSet, Set(Set(0, 1), Set(0, 2), Set(1, 2)))
    assertEquals(got.size, 3)
  }

  test("ten authors: 45 distinct pairs, each unordered pair once") {
    val ps = PairExpansion.pairs(team(10), Run, "pv").toList
    assertEquals(ps.size, 45)
    assertEquals(ps.map(p => (p.researcherA, p.researcherB)).distinct.size, 45)
    assert(ps.forall(p => ByteOrder.compare(p.researcherA, p.researcherB) < 0))
    assertEquals(
      ps.flatMap(p => List(p.positionA, p.positionB)).groupBy(identity).values.map(_.size).toSet,
      Set(9)
    )
  }

  test("a member listed twice with the same mention ID is a self-pair and is dropped") {
    val t = team(3)
    val dup = t.copy(members = t.members :+ t.members.head.copy(position = 3))
    assertEquals(PairExpansion.pairs(dup, Run, "pv").size, 5) // 6 pairs, 1 self-pair
  }

  // ---- key functions --------------------------------------------------------------------------

  test("identifier namespaces: DOI, ORCID (with check digit), DBLP and OpenAlex only") {
    assertEquals(IdentifierKeys.namespaceOf("doi:10.1145/abc.1"), Some("doi"))
    assertEquals(IdentifierKeys.namespaceOf("orcid:0000-0002-1825-0097"), Some("orcid"))
    assertEquals(IdentifierKeys.namespaceOf("orcid:0000-0002-1825-0098"), None) // wrong check digit
    assertEquals(IdentifierKeys.namespaceOf("dblp:conf/x/A"), Some("dblp"))
    assertEquals(IdentifierKeys.namespaceOf("dblp:homepages/1/2"), Some("dblp"))
    assertEquals(IdentifierKeys.namespaceOf("openalex:W2919115771"), Some("openalex"))
    assertEquals(IdentifierKeys.namespaceOf("openalex:A5001226970"), Some("openalex"))
    assertEquals(IdentifierKeys.namespaceOf("arxiv:1234.5678"), None)
    assertEquals(IdentifierKeys.namespaceOf("DOI:10.1/x"), None)
  }

  test("the composite key keeps the identifier first, so the partitioner groups by identifier") {
    val k = IdentifierKeys.compositeKey("doi:10.1/abcd", EntityKind.WorkEntity, "dblp:conf/x/A")
    assertEquals(k.split('\u0000').toList, List("doi:10.1/abcd", "WORK", "dblp:conf/x/A"))
    val p = new NaturalKeyPartitioner
    val a = p.getPartition(
      new Text(IdentifierKeys.compositeKey("doi:10.1/abcd", EntityKind.WorkEntity, "x")),
      new Text(""),
      7
    )
    val b = p.getPartition(
      new Text(IdentifierKeys.compositeKey("doi:10.1/abcd", EntityKind.MentionEntity, "y")),
      new Text(""),
      7
    )
    assertEquals(a, b)
  }

  test("DOI and ORCID normalization is core's (StableIds), not repeated here") {
    // J01 maps a DOI URL and an ORCID URL through StableIds; the result equals the core function
    val parser =
      org.scholarchain.hadoop.dblp.DblpParser(org.scholarchain.hadoop.dblp.DblpEntities.bundled())
    val rec = parser
      .parse(
        "<article key=\"journals/x/A\"><author orcid=\"HTTPS://ORCID.ORG/0000-0002-1825-0097\">A</author><title>t</title><ee>HTTPS://DOI.ORG/10.1145/ABC%2D1</ee></article>"
      )
      .toOption
      .get
    val m = org.scholarchain.hadoop.dblp.DblpMapping.map(rec, "s", Run, "p").toOption.get
    assertEquals(
      m.bundle.mentions.head.externalIds,
      List(StableIds.researcherIdFromExternal("orcid", "0000-0002-1825-0097"))
    )
    assertEquals(
      m.bundle.work.get.externalIds.last,
      "doi:" + StableIds.normalizeDoi("https://doi.org/10.1145/ABC%2D1")
    )
  }

  // ---- partitioner, parameters, counters ------------------------------------------------------

  test("the partitioner is stable, in range, and uses the whole key when there is no U+0000") {
    val p = new NaturalKeyPartitioner
    val keys = (1 to 500).map(i => "key-" + i)
    val parts = keys.map(k => p.getPartition(new Text(k), new Text(""), 4))
    assert(parts.forall(x => x >= 0 && x < 4))
    assertEquals(parts.toSet, Set(0, 1, 2, 3)) // all reducers are used
    assertEquals(parts, keys.map(k => p.getPartition(new Text(k), new Text(""), 4)))
    assertEquals(StableHash.fnv1a("hello".getBytes("UTF-8")), 1335831723) // FNV-1a of "hello"
  }

  test("job parameters: output path is <base>/<job>/snapshot=<s>/run=<r>/ and is free of ':'") {
    val params = TestSupport.params(java.nio.file.Paths.get("/tmp/base"))
    val path = params.outputPath(JobNames.J08)
    assertEquals(
      path,
      "/tmp/base/j08-coauthor-pair-expansion/snapshot=dblp.xml.2026-11-01/run=" + params.runId
        .replace(':', '-') + "/"
    )
    assert(!path.contains(":"))
    assertEquals(params.problems, Nil)
    assert(params.copy(runId = "run-1").problems.nonEmpty)
    assert(params.copy(maxTeamSize = 1).problems.nonEmpty)
    assertEquals(params.snapshotOf(SourceType.OpenAlex), "openalex.sample.2026-11-11")
    assertEquals(params.snapshotOf(SourceType.Dblp), "dblp.xml.2026-11-01")
  }

  test("parameters survive a round trip through the Hadoop configuration") {
    val params = TestSupport.params(
      java.nio.file.Paths.get("/tmp/base"),
      maxTeam = 3,
      maxBlock = 2,
      reducers = 5
    )
    val conf = new org.apache.hadoop.conf.Configuration(false)
    params.writeTo(conf)
    assertEquals(JobParams.fromConf(conf), params)
  }

  test("caps and reducers come from core's configuration, overridden by the environment") {
    val d = HadoopSettings.fromEnv(Map.empty).toOption.get
    assertEquals((d.maxTeamSize, d.maxBlockSize, d.numReducers, d.outputBase), (50, 1000, 2, None))
    val o = HadoopSettings
      .fromEnv(
        Map(
          "SCHOLARCHAIN_HADOOP_MAX_TEAM_SIZE" -> "3",
          "SCHOLARCHAIN_HADOOP_MAX_BLOCK_SIZE" -> "2",
          "SCHOLARCHAIN_HADOOP_NUM_REDUCERS" -> "1",
          "SCHOLARCHAIN_HADOOP_OUTPUT_BASE" -> "/tmp/x"
        )
      )
      .toOption
      .get
    assertEquals(
      (o.maxTeamSize, o.maxBlockSize, o.numReducers, o.outputBase),
      (3, 2, 1, Some("/tmp/x"))
    )
    assert(HadoopSettings.fromEnv(Map("SCHOLARCHAIN_HADOOP_MAX_TEAM_SIZE" -> "1")).isLeft)
  }

  test(
    "P4-10: the DBLP limits, side-table limit and same-work switch come from core's configuration"
  ) {
    def all(h: org.scholarchain.core.HadoopConfig) =
      (
        h.dblpMaxRecordBytes,
        h.dblpMaxMarkupBytes,
        h.dblpLookBehindBytes,
        h.maxSideTableEntries,
        h.skipSameWorkPairs
      )
    assertEquals(
      all(HadoopSettings.fromEnv(Map.empty).toOption.get),
      (16777216, 65536, 262144L, 5000000, true)
    )
    val o = HadoopSettings
      .fromEnv(
        Map(
          "SCHOLARCHAIN_HADOOP_DBLP_MAX_RECORD_BYTES" -> "1000",
          "SCHOLARCHAIN_HADOOP_DBLP_MAX_MARKUP_BYTES" -> "300",
          "SCHOLARCHAIN_HADOOP_DBLP_LOOK_BEHIND_BYTES" -> "400",
          "SCHOLARCHAIN_HADOOP_MAX_SIDE_TABLE_ENTRIES" -> "7",
          "SCHOLARCHAIN_HADOOP_SKIP_SAME_WORK_PAIRS" -> "false"
        )
      )
      .toOption
      .get
    assertEquals(all(o), (1000, 300, 400L, 7, false))
    assert(
      HadoopSettings.fromEnv(Map("SCHOLARCHAIN_HADOOP_DBLP_MAX_RECORD_BYTES" -> "0")).isLeft
    )
  }

  test("P4-26 8b: look-behind must be greater than the markup limit, as in core's validate") {
    val markup = "SCHOLARCHAIN_HADOOP_DBLP_MAX_MARKUP_BYTES"
    val behind = "SCHOLARCHAIN_HADOOP_DBLP_LOOK_BEHIND_BYTES"
    // the default look-behind (262144) is below a raised markup limit
    val raised = HadoopSettings.fromEnv(Map(markup -> "300000"))
    assert(raised.isLeft, raised.toString)
    assert(
      raised.left.toOption.get.exists(_.contains("must be greater than hadoop.dblpMaxMarkupBytes")),
      raised.toString
    )
    // equal is rejected too; one more is accepted
    assert(HadoopSettings.fromEnv(Map(markup -> "100", behind -> "100")).isLeft)
    assert(HadoopSettings.fromEnv(Map(markup -> "100", behind -> "101")).isRight)
    // the same values are rejected by core's own validation (obviously fake values for the
    // storage, LLM and embedding keys that a full configuration needs and a Hadoop driver does not)
    val fake = Map(
      "SCHOLARCHAIN_AWS_REGION" -> "test-region-1",
      "SCHOLARCHAIN_BUCKET_RAW" -> "test-bucket-raw",
      "SCHOLARCHAIN_BUCKET_CURATED" -> "test-bucket-curated",
      "SCHOLARCHAIN_BUCKET_GRAPH" -> "test-bucket-graph",
      "SCHOLARCHAIN_BUCKET_RAG" -> "test-bucket-rag",
      "SCHOLARCHAIN_BUCKET_ARTIFACTS" -> "test-bucket-artifacts",
      "SCHOLARCHAIN_BUCKET_LOGS" -> "test-bucket-logs",
      "SCHOLARCHAIN_BUCKET_REPORTS" -> "test-bucket-reports",
      "SCHOLARCHAIN_VECTOR_BUCKET" -> "test-vector-bucket",
      "SCHOLARCHAIN_NEPTUNE_ENDPOINT" -> "neptune.test.invalid",
      "SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN" -> "arn:aws:iam::000000000000:role/test-neptune-load",
      "SCHOLARCHAIN_TABLE_PREFIX" -> "test-table-prefix",
      "SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID" -> "test-synthesis-model",
      "SCHOLARCHAIN_LLM_ADJUDICATION_MODEL_ID" -> "test-adjudication-model",
      "SCHOLARCHAIN_ANTHROPIC_SECRET_ID" -> "test/anthropic-secret-id",
      "SCHOLARCHAIN_EMBEDDING_MODEL_ID" -> "test-embedding-model",
      "SCHOLARCHAIN_EMBEDDING_DIMENSION" -> "8",
      "SCHOLARCHAIN_VOYAGE_SECRET_ID" -> "test/voyage-secret-id"
    )
    assert(org.scholarchain.core.ConfigLoader.load(fake).isRight)
    val core = org.scholarchain.core.ConfigLoader.load(fake + (markup -> "300000"))
    assert(core.left.toOption.exists(_.exists(_.contains("dblpLookBehindBytes"))), core.toString)
  }

  test("the command line builds job parameters and rejects bad values") {
    val ok = Cli
      .parse(
        Array(
          "--snapshot",
          "s1",
          "--run-id",
          Run,
          "--output-base",
          "/tmp/o",
          "--max-team-size",
          "4",
          "--snapshot-openalex",
          "oa1"
        )
      )
      .jobParams(Map.empty)
    assertEquals(
      ok.map(p => (p.snapshot, p.maxTeamSize, p.snapshotOf(SourceType.OpenAlex))),
      Right(("s1", 4, "oa1"))
    )
    assert(
      Cli
        .parse(Array("--snapshot", "s1", "--run-id", "bad", "--output-base", "/tmp/o"))
        .jobParams(Map.empty)
        .isLeft
    )
    assert(
      Cli.parse(Array("--snapshot", "s1", "--run-id", Run)).jobParams(Map.empty).isLeft
    ) // no base
  }

  test("P4-11: job maxima are folded from the rows of _task-stats/, not from counters") {
    val dir = TestSupport.tempDir("taskstats")
    val out = new org.apache.hadoop.fs.Path(dir.resolve("job/snapshot=s/run=r").toString)
    val statsDir = TaskStats.dirFor(out)
    assertEquals(statsDir.toString, dir.resolve("job/snapshot=s/_task-stats/run=r").toString)
    val conf = TestSupport.localConf(dir)
    val fs = org.apache.hadoop.fs.FileSystem.getLocal(conf)
    def row(file: String, job: String, run: String, m: Map[String, Long]): Unit = {
      val os = fs.create(new org.apache.hadoop.fs.Path(statsDir, file), true)
      os.write(upickle.default.write(TaskStatsRow(1, job, run, "r", 0, m)).getBytes("UTF-8"))
      os.close()
    }
    row("r-000000.json", "j", Run, Map("A" -> 3L, "B" -> 5L))
    row("r-000001.json", "j", Run, Map("A" -> 9L))
    row("r-000002.json", "other-job", Run, Map("A" -> 100L)) // another job: ignored
    row("r-000003.json", "j", "sc-run:v1:" + "b" * 64, Map("A" -> 100L)) // another run: ignored
    val s = TaskStats.read(conf, out, "j", Run)
    assertEquals(s.tasks, 2)
    assertEquals(s.maxima, Map("A" -> 9L, "B" -> 5L))
    assertEquals(
      TaskStats.read(conf, out, "j", "sc-run:v1:" + "c" * 64),
      TaskStatsSummary(0, Map.empty)
    )
  }

  test("P4-10: configured limits flow into the job configuration; a -D value is never replaced") {
    val h = HadoopSettings
      .fromEnv(
        Map(
          "SCHOLARCHAIN_HADOOP_DBLP_MAX_RECORD_BYTES" -> "1000",
          "SCHOLARCHAIN_HADOOP_DBLP_MAX_MARKUP_BYTES" -> "300",
          "SCHOLARCHAIN_HADOOP_DBLP_LOOK_BEHIND_BYTES" -> "400",
          "SCHOLARCHAIN_HADOOP_MAX_SIDE_TABLE_ENTRIES" -> "7",
          "SCHOLARCHAIN_HADOOP_SKIP_SAME_WORK_PAIRS" -> "false"
        )
      )
      .toOption
      .get
    val p = JobParams.fromHadoopConfig(h, "/tmp/b", "s", Run, Map.empty)
    val conf = new org.apache.hadoop.conf.Configuration(false)
    p.writeTo(conf)
    assertEquals(conf.getInt("scholarchain.dblp.input.maxRecordBytes", -1), 1000)
    assertEquals(conf.getInt("scholarchain.dblp.input.maxMarkupBytes", -1), 300)
    assertEquals(conf.getLong("scholarchain.dblp.input.lookBehindBytes", -1L), 400L)
    assertEquals(conf.getInt("scholarchain.j05.maxSideTableEntries", -1), 7)
    assertEquals(conf.getBoolean("scholarchain.j06.skipSameWorkPairs", true), false)
    assertEquals(JobParams.fromConf(conf), p)
    // an explicit value (a -D option) is kept
    val preset = new org.apache.hadoop.conf.Configuration(false)
    preset.setInt("scholarchain.dblp.input.maxRecordBytes", 5)
    p.writeTo(preset)
    assertEquals(preset.getInt("scholarchain.dblp.input.maxRecordBytes", -1), 5)
    assertEquals(preset.getInt("scholarchain.dblp.input.maxMarkupBytes", -1), 300)
  }

  test("P4-10: the command line builds parameters from the configuration, from the configuration") {
    val p = Cli
      .parse(Array("--snapshot", "s1", "--run-id", Run, "--output-base", "/tmp/o"))
      .jobParams(Map("SCHOLARCHAIN_HADOOP_MAX_SIDE_TABLE_ENTRIES" -> "9"))
      .toOption
      .get
    assertEquals(p.maxSideTableEntries, Some(9))
    assertEquals(p.dblpMaxRecordBytes, Some(16777216))
    assertEquals(p.skipSameWorkPairs, Some(true))
  }

  test("P4-10: the drivers run through ToolRunner, so a -D option reaches the job configuration") {
    val dir = TestSupport.tempDir("toolrunner")
    var seen: Map[String, String] = Map.empty
    var restOfArgs: Option[String] = None
    val code = Cli.runTool(
      Array(
        "-D",
        "mapreduce.job.counters.max=321",
        "-D",
        "scholarchain.dblp.input.maxRecordBytes=77",
        "--snapshot",
        "s1",
        "--run-id",
        Run,
        "--output-base",
        dir.resolve("out").toString
      ),
      TestSupport.localConf(dir)
    ) { (conf, cli) =>
      seen = Map(
        "counters" -> conf.get("mapreduce.job.counters.max"),
        "record" -> conf.get("scholarchain.dblp.input.maxRecordBytes")
      )
      restOfArgs = cli.optional("snapshot")
      // the configuration that a job is built from keeps the -D values
      val params = cli.jobParams(Map.empty).toOption.get
      val (job, _) = ExactIdentifierJoinJob.configure(conf, params, Seq("/nowhere"))
      seen = seen + ("job" -> job.getConfiguration.get("mapreduce.job.counters.max")) +
        ("jobRecord" -> job.getConfiguration.get("scholarchain.dblp.input.maxRecordBytes"))
      Left("stop here")
    }
    assertEquals(code, 2)
    assertEquals(seen("counters"), "321")
    assertEquals(seen("job"), "321")
    assertEquals(seen("record"), "77")
    assertEquals(seen("jobRecord"), "77") // the configured 16 MiB did not replace the -D value
    assertEquals(restOfArgs, Some("s1")) // ToolRunner removed the -D options from the arguments
  }

  test("a driver refused for its options returns exit code 2, a failed job 1, success 0") {
    def r(ok: Boolean) =
      JobResult("j", ok, "/o", Map("X" -> 1L), if (ok) "" else "boom", Map("M" -> 7L), 2)
    assertEquals(Cli.finish(Right(r(true))), 0)
    assertEquals(Cli.finish(Right(r(false))), 1)
    assertEquals(Cli.finish(Left("bad")), 2)
    assertEquals(
      Cli.runTool(Array("--snapshot", "s"), TestSupport.localConf(TestSupport.tempDir("tr2")))(
        (_, _) => throw new IllegalArgumentException("refused")
      ),
      2
    )
  }
}
