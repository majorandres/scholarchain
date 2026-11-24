package org.scholarchain.spark

import org.scholarchain.core._
import upickle.default.{write, ReadWriter}

import java.nio.file.{Files, Path}

/** Run ID, run manifest, schemas and output layout (S1, S8, S9). */
class RunSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(10, "min")

  private val spark = SparkTest.spark
  private val cfg = SparkTest.sparkConfig("target/unused")
  private val params = SparkTest.jobParams()
  private val identity = TestIds.identity

  // ---- run ID ---------------------------------------------------------------------------------

  test("S9: equal inputs give an equal run ID, and it is a valid run ID") {
    val a = RunContext.deriveRunId(identity, cfg, params)
    assertEquals(a, RunContext.deriveRunId(identity.copy(j09Dir = "elsewhere"), cfg, params))
    assert(Ids.isRunId(a), a)
  }

  test("S9: each input of the run ID changes it") {
    val base = RunContext.deriveRunId(identity, cfg, params)
    val changed = List(
      RunContext.deriveRunId(identity.copy(j09RunId = "sc-run:v1:" + ("9" * 64)), cfg, params),
      RunContext.deriveRunId(identity.copy(erRunId = "sc-run:v1:" + ("9" * 64)), cfg, params),
      RunContext.deriveRunId(identity.copy(adjudicationCacheSha256 = "9" * 64), cfg, params),
      RunContext
        .deriveRunId(identity.copy(j09ExportManifestSha256 = "sha256:" + ("9" * 64)), cfg, params),
      RunContext.deriveRunId(identity, cfg.copy(labelPropagationMaxSteps = 11), params),
      RunContext.deriveRunId(identity, cfg.copy(diameterSampleSize = 65), params),
      RunContext.deriveRunId(
        identity,
        cfg.copy(windows = cfg.windows + ("2025" -> TimeWindow(2025, 2025))),
        params
      ),
      RunContext.deriveRunId(identity, cfg, SparkTest.jobParams(includeOversizePairs = true))
    )
    assertEquals(changed.distinct.size, changed.size)
    assert(!changed.contains(base))
  }

  test("S9: the checkpoint directory is a location, not a parameter") {
    assertEquals(
      RunContext.deriveRunId(identity, cfg.copy(checkpointDir = "hdfs:///elsewhere"), params),
      RunContext.deriveRunId(identity, cfg, params)
    )
  }

  test("S6: windows come from the configuration, in label order") {
    val ws = RunContext.windowsOf(cfg)
    assertEquals(
      ws,
      List(
        WindowSpec("2023", 2023, 2023),
        WindowSpec("2024", 2024, 2024),
        WindowSpec("all", 1, 9999)
      )
    )
    assertEquals(cfg.windowInclusionRule, "publication-year")
  }

  test("the checkpoint directory of a run is under the configured one") {
    val ctx = RunContext.create(identity, cfg.copy(checkpointDir = "/cp/"), params)
    assertEquals(ctx.checkpointDir, "/cp/run=" + HadoopConfig.runSegment(ctx.runId))
  }

  test("the readers take the run IDs and the cache hash from the S1 inputs") {
    val root = Fixture.tempDir("sc-ident-")
    val (j09, er) = Fixture.writeInputs(root)
    val id = Inputs.identity(spark, j09, er)
    assertEquals(id.j09RunId, Fixture.J09RunId)
    assertEquals(id.erRunId, Fixture.ErRunId)
    assertEquals(id.adjudicationCacheSha256, Fixture.CacheSha)
    assertEquals(id.erPolicyVersion, "er-policy-v2")
    assert(id.j09ExportManifestSha256.startsWith("sha256:"))
  }

  private def identityWithCache(cacheJson: String): InputIdentity = {
    val root = Fixture.tempDir("sc-ident-nc-")
    val (j09, er) = Fixture.writeInputs(root)
    val summary =
      """{"policyVersion":"er-policy-v2","runId":"""" + Fixture.ErRunId + """"""" + cacheJson + "}"
    Files.write(
      java.nio.file.Paths.get(er).resolve("summary.json"),
      summary.getBytes(java.nio.charset.StandardCharsets.UTF_8)
    )
    Inputs.identity(spark, j09, er)
  }

  test("K18: adjudicationCache used=false records no cache and gives a distinct run ID") {
    val none = identityWithCache(""","adjudicationCache":{"used":false}""")
    assertEquals(none.adjudicationCacheSha256, "")
    assertEquals(none.adjudicationCachePath, "")
    assertEquals(none.erRunId, Fixture.ErRunId)
    val noneId = RunContext.deriveRunId(none, cfg, params)
    assertEquals(noneId, RunContext.deriveRunId(none, cfg, params))
    assert(Ids.isRunId(noneId), noneId)
    assertNotEquals(noneId, RunContext.deriveRunId(identity, cfg, params))
  }

  test("K18: adjudicationCache used=true without sha256, or without used, is a clear error") {
    List(
      ""","adjudicationCache":{"used":true,"path":"cache.jsonl"}""",
      ""","adjudicationCache":{"used":true,"sha256":"abc"}""",
      ""","adjudicationCache":{"path":"cache.jsonl"}""",
      ""","adjudicationCache":{}""",
      ""
    ).foreach { c =>
      val e = intercept[IllegalArgumentException](identityWithCache(c))
      assert(e.getMessage.contains("summary.json"), e.getMessage)
    }
  }

  // ---- schemas --------------------------------------------------------------------------------

  private def keys[A: ReadWriter](a: A): List[String] = ujson.read(write(a)).obj.keys.toList

  test("each explicit schema lists the fields of the core record, in wire order") {
    assertEquals(Schemas.works.fieldNames.toList, keys(Fixture.works.head))
    assertEquals(Schemas.authorMentions.fieldNames.toList, keys(Fixture.authorMentions.head))
    assertEquals(Schemas.authorPapers.fieldNames.toList, keys(Fixture.authorPapers.head))
    assertEquals(Schemas.pairCandidates.fieldNames.toList, keys(Fixture.pairCandidates.head))
    assertEquals(Schemas.researchers.fieldNames.toList, keys(Fixture.researcherRecords.head))
    assertEquals(Schemas.venues.fieldNames.toList, keys(Fixture.venues.head))
    assertEquals(Schemas.institutions.fieldNames.toList, keys(Fixture.institutions.head))
    assertEquals(Schemas.topics.fieldNames.toList, keys(Fixture.topics.head))
    assertEquals(Schemas.workTopicLinks.fieldNames.toList, keys(Fixture.workTopicLinks.head))
    assertEquals(Schemas.affiliationLinks.fieldNames.toList, keys(Fixture.affiliationLinks.head))
    assertEquals(Schemas.assignments.fieldNames.toList, keys(Fixture.assignments.head))
    assertEquals(Schemas.provenance.fieldNames.toList, keys(Fixture.works.head.provenance))
  }

  test("a malformed input line fails the read instead of being dropped") {
    val root = Fixture.tempDir("sc-bad-")
    val (_, er) = Fixture.writeInputs(root)
    val bad = root.resolve("er").resolve("assignments").resolve("part-r-00001.json")
    Files.write(bad, "{\"entityId\": 7, \"clusterSize\": \"not a number\"}\n".getBytes("UTF-8"))
    val ex = intercept[Exception] {
      // collect() parses every column (a bare count() would not read the fields)
      Inputs.read(spark, er + "/assignments", Schemas.assignments).collect()
    }
    assert(ex.getMessage != null)
  }

  test("the oversize pairs are left out unless the job parameter asks for them") {
    val root = Fixture.tempDir("sc-over-")
    val (j09, er) = Fixture.writeInputs(root)
    assertEquals(
      Inputs.load(spark, j09, er, SparkTest.jobParams()).pairCandidates.count(),
      17L
    )
    assertEquals(
      Inputs.load(spark, j09, er, SparkTest.jobParams(true)).pairCandidates.count(),
      18L
    )
  }

  test("command line parsing") {
    val a = Main.parse(List("--j09", "a", "--er", "b", "--out", "c", "--include-oversize-pairs"))
    assertEquals(a("j09"), "a")
    assertEquals(a("include-oversize-pairs"), "true")
    intercept[IllegalArgumentException](Main.parse(List("stray")))
  }

  // ---- outputs and reproducibility ------------------------------------------------------------

  private def executeTo(root: Path, j09: String, er: String, out: String): PipelineResult =
    Pipeline.execute(
      spark,
      SparkTest.sparkConfig(root.resolve("checkpoints").toString),
      j09,
      er,
      out,
      params,
      Some("0" * 40)
    )

  private lazy val twoRuns: (Path, PipelineResult, Path, PipelineResult) = {
    val root = Fixture.tempDir("sc-repro-")
    val (j09, er) = Fixture.writeInputs(root)
    val outA = root.resolve("outA")
    val outB = root.resolve("outB")
    val a = executeTo(root, j09, er, outA.toString)
    val b = executeTo(root, j09, er, outB.toString)
    (outA, a, outB, b)
  }

  private def sortedRows(path: String): List[String] =
    spark.read.parquet(path).collect().map(_.toString).toList.sorted

  test("S8: the Parquet layout has nodes, edges, metrics and components, partitioned by window") {
    val (outA, a, _, _) = twoRuns
    val root = outA.resolve("run=" + HadoopConfig.runSegment(a.ctx.runId))
    List(
      "nodes/type=researcher",
      "nodes/type=work",
      "nodes/type=venue",
      "nodes/type=topic",
      "nodes/type=institution",
      "edges/type=authored",
      "edges/type=coauthored-with/window=all",
      "edges/type=coauthored-with/window=2023",
      "edges/type=coauthored-with/window=2024",
      "metrics/type=collaboration/window=all",
      "metrics/type=collaboration/window=2024",
      "components/type=membership/window=all/scope=resolved",
      "components/type=summary",
      "rejects/stage=authored",
      "rejects/stage=coauthor-graph",
      "run-manifest.json"
    ).foreach(p => assert(Files.exists(root.resolve(p)), p))
    // the written tables have the row counts counted by hand: 13 researchers, 21 authored edges
    assertEquals(spark.read.parquet(root.resolve("nodes/type=researcher").toString).count(), 13L)
    assertEquals(spark.read.parquet(root.resolve("edges/type=authored").toString).count(), 21L)
    assertEquals(
      spark.read.parquet(root.resolve("edges/type=coauthored-with").toString).count(),
      23L
    )
    assertEquals(
      spark.read.parquet(root.resolve("metrics/type=collaboration").toString).count(),
      29L
    )
    assertEquals(spark.read.parquet(root.resolve("rejects").toString).count(), 5L)
  }

  test("S9: the run manifest records the inputs, the ER run ID, the cache hash and the counters") {
    val (outA, a, _, _) = twoRuns
    val root = outA.resolve("run=" + HadoopConfig.runSegment(a.ctx.runId))
    val m = ujson.read(new String(Files.readAllBytes(root.resolve("run-manifest.json")), "UTF-8"))
    assertEquals(m("runId").str, a.ctx.runId)
    assertEquals(m("inputs")("erRunId").str, Fixture.ErRunId)
    assertEquals(m("inputs")("j09RunId").str, Fixture.J09RunId)
    assertEquals(m("inputs")("adjudicationCacheSha256").str, Fixture.CacheSha)
    assertEquals(m("inputs")("datasetSnapshot").str, "fixture")
    assertEquals(m("graphVersion").str, SparkVersions.Graph)
    assertEquals(m("metricVersion").str, SparkVersions.Metric)
    assertEquals(m("commitSha").str, "0" * 40)
    assert(m("allInvariantsHold").bool)
    assertEquals(m("counters")("job2.pairs.selfPairsDropped").num, 1.0)
    assertEquals(
      m("configuration")("windows").arr.map(_("label").str).toList,
      List("2023", "2024", "all")
    )
    // 25 Parquet tables (14 of wave 1 and 11 of wave 2) and 4 Neptune CSV tables
    assertEquals(m("outputs").arr.size, 29)
    assert(m("timingsMillis").obj.contains("job4-components"))
    assert(m("timingsMillis").obj.contains("job11-exports"))
    // the methods are recorded with their parameters, and what is not computed is said so
    assertEquals(m("methods")("bridges")("betweenness").str, "not computed")
    assertEquals(m("methods")("paths")("allPairs").str, "never computed")
    assertEquals(m("methods")("communities")("maxSteps").num, cfg.labelPropagationMaxSteps.toDouble)
    assertEquals(m("methods")("paths")("diameterSampleSize").num, cfg.diameterSampleSize.toDouble)
    assertEquals(m("methods")("paths")("window").str, "all")
    assert(m("configuration")("comparison")("inclusionRule").str.contains("publication-year"))
    assertEquals(m("configuration")("maxPathHops").num, 20.0)
    // counters and invariants of every new job are in the manifest
    List(
      "job5.pairs.total[window=all]",
      "job6.lpa.stepsRun[scope=all]",
      "job6.lpa.stepsRun[scope=resolved]",
      "job6.communities[window=2023,scope=resolved]",
      "job8.rounds",
      "job9.rows",
      "job10.summaries.total"
    )
      .foreach(k => assert(m("counters").obj.contains(k), k))
    assert(m("invariantFailures").obj.contains("job11.neptune.authoredByEdgesWithoutVertex"))
    // the cross-file vertex-ID check and the match-path allow-list check are reported, and hold
    assertEquals(m("invariantFailures")("job11.neptune.vertexIdsSharedAcrossFiles").num, 0.0)
    assertEquals(m("invariantFailures")("job1.assignments.unknownMatchPath").num, 0.0)
    // the repair-01 configuration values, the oversize rule and the limits are in the manifest
    assertEquals(m("configuration")("benchmarkPoolSize").num, 64.0)
    assertEquals(m("configuration")("checkpointInterval").num, 5.0)
    assertEquals(m("configuration")("maxTeamSize").num, 50.0)
    assertEquals(m("methods")("oversizeWorks")("maxTeamSize").num, 50.0)
    assert(m("methods")("communities")("limits").arr.nonEmpty)
    assertEquals(m("invariantFailures")("job11.neptune.coauthorEdgesWithoutVertex").num, 0.0)
  }

  test("S8: the wave 2 tables are written with the hand-counted row counts") {
    val (outA, a, _, _) = twoRuns
    val root = outA.resolve("run=" + HadoopConfig.runSegment(a.ctx.runId))
    def n(t: String): Long = spark.read.parquet(root.resolve(t).toString).count()
    List(
      "communities/type=membership/window=all",
      "communities/type=community/window=2024",
      "communities/type=cross-edges",
      "communities/type=summary",
      "metrics/type=bridge/window=2023",
      "metrics/type=kcore/window=all",
      "metrics/type=temporal-comparison",
      "path-evidence/type=pair",
      "path-evidence/type=step",
      "path-evidence/type=diameter",
      "semantic-summaries/summaryType=researcher",
      "semantic-summaries/summaryType=work"
    ).foreach(p => assert(Files.exists(root.resolve(p)), p))
    // bridges and coreness have a row per node and window: 13 + 8 + 8 = 29
    assertEquals(n("metrics/type=bridge"), 29L)
    assertEquals(n("metrics/type=kcore"), 29L)
    // memberships have a row per node, window and scope. Scope all: 29. Scope resolved: U1 is not
    // there, so 12 + 8 + 7 = 27. Together 56 (P6-04).
    assertEquals(n("communities/type=membership"), 56L)
    assertEquals(
      spark.read
        .parquet(root.resolve("communities/type=membership").toString)
        .filter("scope = 'resolved'")
        .count(),
      27L
    )
    // communities, per scope: 4 in all, 3 in 2023, 3 in 2024, so 10 each and 20 together
    assertEquals(n("communities/type=community"), 20L)
    // the summary has one row per window and scope: 3 x 2
    assertEquals(n("communities/type=summary"), 6L)
    assertEquals(
      n("communities/type=membership/window=all/scope=resolved"),
      12L
    )
    assertEquals(n("metrics/type=temporal-comparison"), 13L)
    assertEquals(n("path-evidence/type=pair"), 15L)
    assertEquals(n("path-evidence/type=step"), 31L)
    assertEquals(n("path-evidence/type=diameter"), 1L)
    assertEquals(n("semantic-summaries"), 41L)
  }

  private def csvLines(dir: java.nio.file.Path): List[String] = {
    val parts = Files.list(dir).iterator()
    val buf = scala.collection.mutable.ListBuffer.empty[String]
    while (parts.hasNext) {
      val f = parts.next()
      if (f.getFileName.toString.startsWith("part-"))
        buf ++= new String(Files.readAllBytes(f), "UTF-8").split("\n").toList.filter(_.nonEmpty)
    }
    buf.toList
  }

  // Phase 7 (L6, P6-02): this is the Phase 6 export, kept as written. Its coauthor edge has the
  // `supportingWorkIds:String[]` column that Neptune cannot load as an edge property, and its
  // vertex files have `String[]`. It is superseded by the exports job (`ExportSpec`), whose
  // `load-manifest.json` (schema 2) does not list these files. What changed in this test is that
  // it pins the array column as legacy; the exports have none.
  test("S8 (legacy Phase 6 export): the Neptune CSV has typed headers and the counted rows") {
    val legacyEdgeHeader = "supportingWorkIds:String[]"
    val (outA, a, _, _) = twoRuns
    val root = outA.resolve("run=" + HadoopConfig.runSegment(a.ctx.runId))
    val researchers = csvLines(root.resolve("neptune/vertices/researcher"))
    val header = "~id,~label,displayName:String,resolved:Bool,mentionCount:Int," +
      "externalIds:String[],graphVersion:String,runId:String"
    assert(researchers.contains(header))
    // 13 researcher nodes plus one header line per part file
    assertEquals(researchers.count(_ != header), 13)
    // R01 has 3 mentions and one external ID (counted in wave 1)
    assert(
      researchers.exists(
        _.startsWith(Fixture.r(1) + ",RESEARCHER,Researcher 01,true,3," + Fixture.r(1) + ",")
      ),
      researchers.toString
    )
    assertEquals(csvLines(root.resolve("neptune/vertices/work")).count(!_.startsWith("~id")), 10)
    val authored = csvLines(root.resolve("neptune/edges/authored-by"))
    assert(authored.exists(_.startsWith("~id,~from,~to,~label,position:Int")))
    assertEquals(authored.count(!_.startsWith("~id")), 21)
    assert(authored.filter(!_.startsWith("~id")).forall(_.contains(",AUTHORED_BY,")))
    val co = csvLines(root.resolve("neptune/edges/coauthor"))
    assert(
      co.exists(_.startsWith("~id,~from,~to,~label,window:String,windowStart:Int,windowEnd:Int"))
    )
    assert(co.exists(_.contains(legacyEdgeHeader)), "the legacy file keeps its array column")
    assertEquals(co.count(!_.startsWith("~id")), 23) // 11 + 7 + 5 edges
    assert(co.filter(!_.startsWith("~id")).forall(_.contains(",COAUTHOR,")))
    // R01-R02 in window all: 2 joint publications, years 2023 and 2024, works W01 and W02
    assert(
      co.exists(l =>
        l.contains(
          Fixture.r(1) + "," + Fixture.r(2) + ",COAUTHOR,all,1,9999,2,2023,2024," +
            Fixture.W("W01") + ";" + Fixture.W("W02") + ",true,"
        )
      ),
      co.toString
    )
  }

  test("S8: Neptune CSV text values are cleaned and quoted by the format's rules") {
    val canon = SparkTest.default.result.canon
    val odd = spark
      .createDataFrame(
        java.util.Arrays.asList(
          org.apache.spark.sql.RowFactory
            .create("r1", "Doe, \"J\"\nX", Boolean.box(true), Long.box(1L), Seq("a;b", "c"))
        ),
        org.apache.spark.sql.types.StructType(
          Seq(
            org.apache.spark.sql.types.StructField("nodeId", org.apache.spark.sql.types.StringType),
            org.apache.spark.sql.types
              .StructField("displayName", org.apache.spark.sql.types.StringType),
            org.apache.spark.sql.types
              .StructField("resolved", org.apache.spark.sql.types.BooleanType),
            org.apache.spark.sql.types
              .StructField("mentionCount", org.apache.spark.sql.types.LongType),
            org.apache.spark.sql.types.StructField(
              "externalIds",
              org.apache.spark.sql.types.ArrayType(org.apache.spark.sql.types.StringType)
            )
          )
        )
      )
    val dir = Fixture.tempDir("sc-csv-").resolve("out")
    NeptuneExport.writeCsv(
      NeptuneExport.researchers(canon.copy(researchers = odd), SparkTest.default.ctx),
      dir.toString
    )
    // the line break becomes a space, quotes are doubled, the value with a comma is quoted, and a
    // ";" inside a multi-value item becomes ","
    val line = csvLines(dir).find(_.startsWith("r1,")).get
    assertEquals(
      line,
      "r1,RESEARCHER,\"Doe, \"\"J\"\" X\",true,1,\"a,b;c\",spark-graph-v1," + SparkTest.default.ctx.runId
    )
  }

  test("S8: load-manifest.json lists, per store, the tables with path, rows and schema version") {
    val (outA, a, _, _) = twoRuns
    val root = outA.resolve("run=" + HadoopConfig.runSegment(a.ctx.runId))
    val m = ujson.read(new String(Files.readAllBytes(root.resolve("load-manifest.json")), "UTF-8"))
    assertEquals(m("runId").str, a.ctx.runId)
    assertEquals(m("schemaVersion").num, 1.0)
    assertEquals(m("missingTables").arr.size, 0)
    def tables(store: String) = m("stores")(store)("tables").arr.map(t => t("table").str -> t).toMap
    val nep = tables("neptune")
    assertEquals(
      nep.keySet,
      Set(
        "neptune/vertices/researcher",
        "neptune/vertices/work",
        "neptune/edges/authored-by",
        "neptune/edges/coauthor"
      )
    )
    assertEquals(nep("neptune/vertices/researcher")("rows").num, 13.0)
    assertEquals(nep("neptune/vertices/work")("rows").num, 10.0)
    assertEquals(nep("neptune/edges/authored-by")("rows").num, 21.0)
    assertEquals(nep("neptune/edges/coauthor")("rows").num, 23.0)
    assert(
      nep.values.forall(t =>
        t("path").str.startsWith(root.toString) && t("schemaVersion").num == 1.0
      )
    )
    assertEquals(m("stores")("neptune")("format").str, "gremlin-csv")
    val ddb = tables("dynamodb")
    assertEquals(ddb("metrics/type=collaboration")("rows").num, 29.0)
    assertEquals(ddb("metrics/type=temporal-comparison")("rows").num, 13.0)
    assertEquals(ddb("path-evidence/type=pair")("rows").num, 15.0)
    assertEquals(
      ddb("metrics/type=collaboration")("keyColumns").arr.map(_.str).toList,
      List("nodeId", "window")
    )
    // the community tables have a scope column, so it is part of their key (P6-04)
    assertEquals(
      ddb("communities/type=membership")("keyColumns").arr.map(_.str).toList,
      List("nodeId", "window", "scope")
    )
    assertEquals(
      ddb("communities/type=community")("keyColumns").arr.map(_.str).toList,
      List("communityId", "window", "scope")
    )
    val vec = tables("s3Vectors")
    assertEquals(vec.keySet, Set("semantic-summaries"))
    assertEquals(vec("semantic-summaries")("rows").num, 41.0)
    // plain S3 holds every table written: 25 Parquet and 4 CSV
    assertEquals(m("stores")("s3")("tables").arr.size, 29)
  }

  test("S9: two runs over the same inputs give the same run ID, counters and sorted outputs") {
    val (outA, a, outB, b) = twoRuns
    assertEquals(a.ctx.runId, b.ctx.runId)
    assertEquals(a.report.counters, b.report.counters)
    assertEquals(a.report.ratios, b.report.ratios)
    val ra = outA.resolve("run=" + HadoopConfig.runSegment(a.ctx.runId))
    val rb = outB.resolve("run=" + HadoopConfig.runSegment(b.ctx.runId))
    List(
      "nodes/type=researcher",
      "nodes/type=work",
      "edges/type=authored",
      "edges/type=coauthored-with",
      "metrics/type=collaboration",
      "components/type=membership",
      "components/type=component",
      "components/type=summary",
      "communities/type=membership",
      "communities/type=community",
      "communities/type=summary",
      "metrics/type=bridge",
      "metrics/type=kcore",
      "metrics/type=temporal-comparison",
      "path-evidence/type=pair",
      "path-evidence/type=step",
      "path-evidence/type=diameter",
      "semantic-summaries",
      "rejects"
    ).foreach { t =>
      assertEquals(sortedRows(ra.resolve(t).toString), sortedRows(rb.resolve(t).toString), t)
    }
  }
}
