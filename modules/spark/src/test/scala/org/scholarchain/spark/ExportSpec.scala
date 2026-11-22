package org.scholarchain.spark

import org.scholarchain.core._

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, StandardCopyOption}
import java.security.MessageDigest
import scala.collection.JavaConverters._

/** The exports-only job (Phase 7, L6 and L9) on the hand-checkable fixture. Expected values are
  * counted by hand from the fixture table in `Fixture.scala` and from the wave 1 and 2 specs (the
  * Phase 6 tables the exports read).
  */
class ExportSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(20, "min")

  private val spark = SparkTest.spark
  // Its own pipeline run, not `SparkTest.default`: `GraphOutputs.write` adds invariants and timings
  // to the run's report, which other suites running at the same time read.
  private val run = SparkTest.runFixture()
  private val runId = run.ctx.runId

  /** k = 1, so the inline list is visibly cut; 8 shards; 3 rows per file, so every label with more
    * than 3 rows has several files.
    */
  private val params = ExportParams(
    supportingWorkIdsInline = 1,
    evidenceShards = 8,
    summarySplit = SparkTest.sparkConfig("target/unused").summarySplit,
    maxSemanticSummaries = 10000,
    csvRowsPerFile = 3
  )

  // ---- helpers --------------------------------------------------------------------------------

  private def sha(bytes: Array[Byte]): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).map(b => "%02x".format(b & 0xff)).mkString

  private def readBytes(p: Path): Array[Byte] = Files.readAllBytes(p)
  private def readText(p: Path): String = new String(readBytes(p), StandardCharsets.UTF_8)

  /** RFC 4180 parser for one file: rows of fields. */
  private def parseCsv(text: String): List[List[String]] = {
    val rows = scala.collection.mutable.ListBuffer.empty[List[String]]
    var row = scala.collection.mutable.ListBuffer.empty[String]
    val f = new StringBuilder
    var quoted = false
    var i = 0
    while (i < text.length) {
      val c = text.charAt(i)
      if (quoted) {
        if (c == '"' && i + 1 < text.length && text.charAt(i + 1) == '"') { f.append('"'); i += 1 }
        else if (c == '"') quoted = false
        else f.append(c)
      } else if (c == '"') quoted = true
      else if (c == ',') { row += f.toString; f.clear() }
      else if (c == '\n') {
        row += f.toString; f.clear()
        rows += row.toList; row = scala.collection.mutable.ListBuffer.empty[String]
      } else f.append(c)
      i += 1
    }
    rows.toList
  }

  private def files(root: Path, sub: String): List[Path] = {
    val d = root.resolve(sub)
    if (!Files.exists(d)) Nil
    else Files.list(d).iterator().asScala.toList.filter(Files.isRegularFile(_)).sortBy(_.toString)
  }

  /** The rows (header excluded) of every CSV file of a label, as maps from header name. */
  private def csvRows(root: Path, sub: String, label: String): List[Map[String, String]] =
    files(root, sub).filter(_.getFileName.toString.startsWith(label + "-")).flatMap { f =>
      val all = parseCsv(readText(f))
      val header = all.head
      all.tail.map(r => header.zip(r).toMap)
    }

  private def headerOf(root: Path, sub: String, label: String): List[String] =
    parseCsv(
      readText(files(root, sub).find(_.getFileName.toString.startsWith(label + "-")).get)
    ).head

  private def copyTree(src: Path, dst: Path): Unit =
    Files.walk(src).iterator().asScala.foreach { p =>
      val t = dst.resolve(src.relativize(p).toString)
      if (Files.isDirectory(p)) Files.createDirectories(t)
      else Files.copy(p, t, StandardCopyOption.COPY_ATTRIBUTES)
    }

  /** Relative path to SHA-256 of every file under `root` except those under `skipDir`. */
  private def snapshot(root: Path, skip: String => Boolean): Map[String, String] =
    Files
      .walk(root)
      .iterator()
      .asScala
      .filter(p => Files.isRegularFile(p) && !p.getFileName.toString.endsWith(".crc"))
      .map(p => root.relativize(p).toString -> p)
      .filterNot(x => skip(x._1))
      .map { case (rel, p) => rel -> sha(readBytes(p)) }
      .toMap

  private def jsonLines(p: Path): List[ujson.Value] =
    readText(p).split("\n").toList.filter(_.nonEmpty).map(ujson.read(_))

  // ---- the Phase 6 run root that the exports read ---------------------------------------------

  /** A fresh copy of the same Phase 6 run root (written once by the pipeline). */
  private lazy val phase6Root: Path = {
    val out = Fixture.tempDir("sc-export-p6-")
    GraphOutputs.write(spark, run.result, out.toString, None)
    out.resolve("run=" + HadoopConfig.runSegment(runId))
  }

  private def freshCopy(): Path = {
    val dst = Fixture.tempDir("sc-export-copy-").resolve("run=" + HadoopConfig.runSegment(runId))
    Files.createDirectories(dst)
    copyTree(phase6Root, dst)
    dst
  }

  private lazy val originalManifest: Array[Byte] = readBytes(
    phase6Root.resolve("load-manifest.json")
  )
  private lazy val phase6Before: Map[String, String] = {
    originalManifest // read before the first export touches it
    snapshot(phase6Root, _ => false)
  }

  /** The first export, on its own copy. */
  private lazy val rootA: Path = freshCopy()
  private lazy val resultA: ExportResult = {
    phase6Before
    ExportJob.run(spark, rootA.toString, params)
  }
  private def exported: Path = { resultA; rootA }

  private def manifest(root: Path): ujson.Value =
    ujson.read(readText(root.resolve("load-manifest.json")))

  private val R1 = Fixture.r(1)
  private val R2 = Fixture.r(2)
  private val W01 = Fixture.W("W01")
  private val W02 = Fixture.W("W02")

  /** SHA-256 of the edge ID, first 8 bytes as an unsigned number, modulo the shard count: written
    * out again here with BigInt, so the check does not use the code under test.
    */
  private def shardByHand(id: String, shards: Int): Int =
    (BigInt(sha(id.getBytes(StandardCharsets.UTF_8)).take(16), 16) mod BigInt(shards)).toInt

  // ---- pure parts -----------------------------------------------------------------------------

  test("L6: the evidence shard of an edge is the hash of its ID modulo the shard count") {
    List("a", "sc-gedge:v1:" + ("0" * 64), R1 + R2).foreach(id =>
      List(1, 8, 1024).foreach(n => assertEquals(ExportIo.shardOf(id, n), shardByHand(id, n)))
    )
    assertEquals(ExportIo.shardOf("anything", 1), 0)
    // the shard file name is zero-padded to four digits at least, wider for more than 10,000
    val n4 = ExportTables.evidenceNaming("d", 1024)
    assertEquals(n4.relPath(42), "d/shard=0042.jsonl")
    assertEquals(ExportTables.evidenceNaming("d", 20000).relPath(7), "d/shard=00007.jsonl")
  }

  test("L14: a CSV field is quoted by RFC 4180, a null is an empty field") {
    assertEquals(ExportIo.csvField("plain"), "plain")
    assertEquals(ExportIo.csvField("a,b"), "\"a,b\"")
    assertEquals(ExportIo.csvField("say \"x\""), "\"say \"\"x\"\"\"")
    assertEquals(ExportIo.csvField(" lead"), "\" lead\"")
    assertEquals(ExportIo.csvField(null), "")
    assertEquals(ExportIo.csvLine(List("a", null, "b,c")), "a,,\"b,c\"")
  }

  test("export parameters are validated") {
    assertEquals(ExportParams.violations(params), Nil)
    assert(ExportParams.violations(params.copy(supportingWorkIdsInline = 0)).nonEmpty)
    assert(ExportParams.violations(params.copy(evidenceShards = 0)).nonEmpty)
    assert(ExportParams.violations(params.copy(csvRowsPerFile = 0)).nonEmpty)
    assert(ExportParams.violations(params.copy(maxSemanticSummaries = 100)).nonEmpty)
  }

  test("F1: the metric version is unchanged, and the split is in the run ID") {
    assertEquals(SparkVersions.Metric, "spark-metrics-v1")
    val cfg = SparkTest.sparkConfig("target/unused")
    val base = RunContext.deriveRunId(TestIds.identity, cfg, SparkTest.jobParams())
    val other = cfg.copy(summarySplit = cfg.summarySplit.copy(topicInstitution = 999))
    // the fifth split field is part of the configuration that the run ID hashes
    assertNotEquals(RunContext.deriveRunId(TestIds.identity, other, SparkTest.jobParams()), base)
    // the export parameters are not: they change no metric
    assertEquals(
      RunContext.deriveRunId(
        TestIds.identity,
        cfg.copy(supportingWorkIdsInline = 3, evidenceShards = 5),
        SparkTest.jobParams()
      ),
      base
    )
  }

  // ---- the export of the fixture ---------------------------------------------------------------

  test("every invariant of the export holds, and the counts are the hand-counted ones") {
    val r = resultA.report
    assert(r.allInvariantsHold, r.invariantFailures.filter(_._2 != 0L).toString)
    assert(r.invariantFailures.size >= 15, r.invariantFailures.keys.toString)
    val c = r.counters
    // 13 researcher nodes (R01 to R12 and U1), 10 works, 2 venues, 2 topics, 2 institutions
    assertEquals(c("export.vertices[label=Researcher]"), 13L)
    assertEquals(c("export.vertices[label=Work]"), 10L)
    assertEquals(c("export.vertices[label=Venue]"), 2L)
    assertEquals(c("export.vertices[label=Topic]"), 2L)
    assertEquals(c("export.vertices[label=Institution]"), 2L)
    assertEquals(c("export.vertices[label=DatasetSnapshot]"), 1L)
    // 25 assigned mentions, U1's is its own researcher vertex, so 24 AuthorMention vertices
    assertEquals(c("export.mentions.inAssignments"), 25L)
    assertEquals(c("export.vertices[label=AuthorMention]"), 24L)
    assertEquals(c("export.mentions.notExportedBecauseTheyAreTheirOwnResearcherVertex"), 1L)
    assertEquals(c("export.edges[label=RESOLVES_TO]"), 24L)
    // 21 authorships (RunSpec), 10 works with a venue of which 1 (S404) is not in the venue table
    assertEquals(c("export.edges[label=AUTHORED]"), 21L)
    assertEquals(c("export.edges[label=PUBLISHED_IN]"), 9L)
    assertEquals(c("export.publishedIn.worksWithVenueIdNotInVenueTable"), 1L)
    // the same work's paper unit names a venue that is not a vertex: counted, not an invariant
    assertEquals(c("export.units.idsWithoutVertex[type=paper-abstract,column=venueId]"), 1L)
    assertEquals(c("export.edges[label=DERIVED_FROM]"), 10L)
    // 11 + 7 + 5 coauthor edges in the windows all, 2023 and 2024
    assertEquals(c("export.edges[label=COAUTHORED_WITH]"), 23L)
    // links: W01 T1 T2, W02 T1, W03 T1 (and the merged W3) are 4 work to topic links; T9 is a reject
    assertEquals(c("export.edges[label=HAS_TOPIC]"), 4L)
    assertEquals(c("export.edges[label=AFFILIATED_WITH]"), 2L)
  }

  test("L6: the Neptune CSV has no array or set property in any header, and vertices are single") {
    val root = exported
    val all = files(root, "export/neptune/vertices") ++ files(root, "export/neptune/edges")
    assert(all.nonEmpty)
    all.foreach { f =>
      val header = parseCsv(readText(f)).head
      assert(!header.exists(h => h.contains("[") || h.contains("]")), f + " " + header)
      val isVertex = f.toString.contains("/vertices/")
      val props = header.filterNot(_.startsWith("~"))
      if (isVertex) assert(props.forall(_.endsWith("(single)")), f + " " + props)
      else assert(!props.exists(_.contains("(")), f + " " + props)
      // and no value is a list
      parseCsv(readText(f)).tail.foreach(r =>
        assert(!r.exists(v => v.startsWith("[") && v.endsWith("]")), f + " " + r)
      )
    }
    // the test has teeth: the Phase 6 file in the same run root does have a String[] header
    val legacy = files(root, "neptune/edges/coauthor").map(readText).mkString
    assert(legacy.contains("supportingWorkIds:String[]"), legacy.take(200))
    assert(legacy.contains("String[]") && legacy.contains("[]"))
  }

  test("L6: the hand-checked coauthor edge R01-R02 in window all") {
    val root = exported
    val rows = csvRows(root, "export/neptune/edges", "COAUTHORED_WITH")
    assertEquals(rows.size, 23)
    // one edge per pair per window: no (from, to, window) twice, and window counts 11, 7, 5
    assertEquals(rows.map(r => (r("~from"), r("~to"), r("window:String"))).distinct.size, 23)
    assertEquals(
      rows.groupBy(_("window:String")).mapValues(_.size).toMap,
      Map("all" -> 11, "2023" -> 7, "2024" -> 5)
    )
    val edgeId = StableIds.coauthorEdgeId(R1, R2, TimeWindow(1, 9999), "spark-graph-v1")
    val e = rows.find(_("~id") == edgeId).get
    val shard = shardByHand(edgeId, 8)
    assertEquals(e("~from"), R1)
    assertEquals(e("~to"), R2)
    assertEquals(e("~label"), "COAUTHORED_WITH")
    assertEquals(e("window:String"), "all")
    assertEquals(e("windowStart:Int"), "1")
    assertEquals(e("windowEnd:Int"), "9999")
    assertEquals(e("jointPublicationCount:Long"), "2")
    assertEquals(e("firstCollaborationYear:Int"), "2023")
    assertEquals(e("lastCollaborationYear:Int"), "2024")
    // k = 1: the inline list is the first ID in sorted order, the count is 2
    assertEquals(e("supportingWorkIds:String"), W01)
    assertEquals(e("supportingWorkCount:Int"), "2")
    assertEquals(
      e("evidencePointer:String"),
      "export/evidence/coauthor/shard=%04d.jsonl#%s".format(shard, edgeId)
    )
    assertEquals(e("bothResolved:Bool"), "true")
    assertEquals(e("runId:String"), runId)
    // the shard line has both works, sorted, and the window
    val line = readText(root.resolve("export/evidence/coauthor/shard=%04d.jsonl".format(shard)))
      .split("\n")
      .find(_.contains(edgeId))
      .get
    assertEquals(
      line,
      "{\"edgeId\":\"" + edgeId + "\",\"window\":\"all\",\"src\":\"" + R1 + "\",\"dst\":\"" + R2 +
        "\",\"supportingWorkIds\":[\"" + W01 + "\",\"" + W02 + "\"]}"
    )
    // the same pair in window 2023 is another edge with one work (W01), so inline is complete
    val e23 = rows.find(r => r("~from") == R1 && r("~to") == R2 && r("window:String") == "2023").get
    assertNotEquals(e23("~id"), edgeId)
    assertEquals(e23("supportingWorkIds:String"), W01)
    assertEquals(e23("supportingWorkCount:Int"), "1")
  }

  test("L6: every coauthor pointer resolves to a line that lists the inline IDs and the count") {
    val root = exported
    val rows = csvRows(root, "export/neptune/edges", "COAUTHORED_WITH")
    val lineIds: Map[String, ujson.Value] =
      files(root, "export/evidence/coauthor")
        .flatMap(f => jsonLines(f))
        .map(j => j("edgeId").str -> j)
        .toMap
    assertEquals(lineIds.size, 23)
    rows.foreach { r =>
      val Array(file, id) = r("evidencePointer:String").split("#", 2)
      assertEquals(id, r("~id"))
      assert(Files.exists(root.resolve(file)), file)
      assert(readText(root.resolve(file)).contains("\"edgeId\":\"" + id + "\""))
      val all = lineIds(id)("supportingWorkIds").arr.map(_.str).toList
      assertEquals(all, all.sorted)
      assertEquals(all.size.toString, r("supportingWorkCount:Int"))
      assertEquals(all.take(1).mkString(";"), r("supportingWorkIds:String"))
      assertEquals(all.size.toString, r("jointPublicationCount:Long"))
    }
    // within a shard the lines are sorted by edge ID
    files(root, "export/evidence/coauthor").foreach { f =>
      val ids = jsonLines(f).map(_("edgeId").str)
      assertEquals(ids, ids.sorted)
    }
  }

  test("L6: researcher metrics are on the vertex, one property per metric per window") {
    val root = exported
    val header = headerOf(root, "export/neptune/vertices", "Researcher")
    assertEquals(
      header.take(10),
      List(
        "~id",
        "~label",
        "displayName:String(single)",
        "resolved:Bool(single)",
        "mentionCount:Long(single)",
        "hasResearcherRecord:Bool(single)",
        "externalIds:String(single)",
        "graphVersion:String(single)",
        "runId:String(single)",
        "publicationCount_2023:Long(single)"
      )
    )
    // 9 fixed columns plus 15 metrics in each of the three windows, then the two name keys
    assertEquals(header.size, 2 + 7 + 45 + 2)
    assertEquals(
      header.takeRight(2),
      List("nameKey:String(single)", "baseNameKey:String(single)")
    )
    val rows = csvRows(root, "export/neptune/vertices", "Researcher").map(r => r("~id") -> r).toMap
    assertEquals(rows.size, 13)
    val r1 = rows(R1)
    assertEquals(r1("~label"), "Researcher")
    assertEquals(r1("displayName:String(single)"), "Researcher 01")
    assertEquals(r1("mentionCount:Long(single)"), "3")
    // R01 (wave 1 and 2 hand counts): 2023 P1 C2 T2 A2.0 M2 W2; 2024 P1 C1 T1 A1.0 M1 W1;
    // all P2 C2 T3 A1.5 M2 W3; coreness 2 (2023), 1 (2024), 2 (all); component and community 6
    def p(n: String, w: String): String =
      r1(n + "_" + w + ":" + (ExportTables.WindowMetricProps.toMap.apply(n)) + "(single)")
    assertEquals(
      List(
        "publicationCount",
        "distinctCoauthorCount",
        "totalCoauthorOccurrences",
        "averageCoauthorsPerPaper",
        "maxCoauthorsOnOnePaper",
        "weightedDegree"
      ).map(p(_, "2023")),
      List("1", "2", "2", "2.0", "2", "2")
    )
    assertEquals(
      List(
        "publicationCount",
        "distinctCoauthorCount",
        "totalCoauthorOccurrences",
        "averageCoauthorsPerPaper",
        "maxCoauthorsOnOnePaper",
        "weightedDegree"
      ).map(p(_, "2024")),
      List("1", "1", "1", "1.0", "1", "1")
    )
    assertEquals(
      List(
        "publicationCount",
        "distinctCoauthorCount",
        "totalCoauthorOccurrences",
        "averageCoauthorsPerPaper",
        "maxCoauthorsOnOnePaper",
        "weightedDegree"
      ).map(p(_, "all")),
      List("2", "2", "3", "1.5", "2", "3")
    )
    assertEquals(
      List(p("coreness", "2023"), p("coreness", "2024"), p("coreness", "all")),
      List("2", "1", "2")
    )
    assertEquals(p("componentSize", "all"), "6")
    assertEquals(p("communitySize", "all"), "6")
    // R11 has one solo paper in 2023 and none in 2024: no value for 2024 (absent, not zero)
    val r11 = rows(Fixture.r(11))
    assertEquals(r11("publicationCount_2023:Long(single)"), "1")
    assertEquals(r11("publicationCount_2024:Long(single)"), "")
    assertEquals(r11("distinctCoauthorCount_2023:Long(single)"), "0")
  }

  test("L6: the snapshot vertex carries the run and input identities; DERIVED_FROM points to it") {
    val root = exported
    val v = csvRows(root, "export/neptune/vertices", "DatasetSnapshot")
    assertEquals(v.size, 1)
    val s = v.head
    // the ID is the run ID: the Phase 6 run, not recomputed
    assertEquals(s("~id"), runId)
    assert(Ids.isNodeId(NodeType.DatasetSnapshotNode, s("~id")))
    assertEquals(s("runId:String(single)"), runId)
    assertEquals(s("j09RunId:String(single)"), Fixture.J09RunId)
    assertEquals(s("erRunId:String(single)"), run.ctx.identity.erRunId)
    assertEquals(s("adjudicationCacheSha256:String(single)"), Fixture.CacheSha)
    assertEquals(s("adjudicationCachePath:String(single)"), "cache.jsonl")
    assertEquals(s("datasetSnapshot:String(single)"), "fixture")
    assertEquals(s("metricVersion:String(single)"), "spark-metrics-v1")
    val d = csvRows(root, "export/neptune/edges", "DERIVED_FROM")
    assertEquals(d.size, 10)
    assert(d.forall(_("~to") == runId))
    assertEquals(d.map(_("~from")).toSet.size, 10)
  }

  test("L6: author mentions resolve to researchers; an unresolved mention is its own researcher") {
    val root = exported
    val m = csvRows(root, "export/neptune/vertices", "AuthorMention")
    assertEquals(m.size, 24)
    assert(!m.exists(_("~id") == Fixture.U1Mention))
    val e = csvRows(root, "export/neptune/edges", "RESOLVES_TO")
    // R01 has three mentions (W01, W02, GHOSTW), all resolved to R01
    val toR1 = e.filter(_("~to") == R1).map(_("~from")).toSet
    assertEquals(
      toR1,
      Set(Fixture.mid("R01-W01"), Fixture.mid("R01-W02"), Fixture.mid("R01-GHOSTW"))
    )
    // R12's two mentions in W08 were accepted by the probabilistic path
    assertEquals(
      e.filter(_("~to") == Fixture.r(12)).map(x => x("~from") -> x("matchPath:String")).toMap,
      Map(Fixture.mid("R12a-W08") -> "probabilistic", Fixture.mid("R12b-W08") -> "probabilistic")
    )
    // U1 is a Researcher vertex under its mention ID
    val rs = csvRows(root, "export/neptune/vertices", "Researcher")
    assertEquals(
      rs.find(_("~id") == Fixture.U1Mention).map(_("resolved:Bool(single)")),
      Some("false")
    )
  }

  test("L6: the other vertices and edges carry the Phase 6 IDs and properties") {
    val root = exported
    val w = csvRows(root, "export/neptune/vertices", "Work").map(r => r("~id") -> r).toMap
    assertEquals(w(W01)("title:String(single)"), "Title of " + W01)
    assertEquals(w(W01)("year:Int(single)"), "2023")
    assertEquals(w(W01)("venueId:String(single)"), "openalex:S1")
    // W03 merges the DBLP and OpenAlex records: both source IDs, joined by ';', one string
    assertEquals(
      w(Fixture.W("W03"))("sourceWorkIds:String(single)"),
      Fixture.W("W03") + ";openalex:W3"
    )
    val t = csvRows(root, "export/neptune/vertices", "Topic")
      .map(r => r("~id") -> r("name:String(single)"))
      .toMap
    assertEquals(t, Map("openalex:T1" -> "Topic One", "openalex:T2" -> "Topic Two"))
    // AUTHORED runs from the researcher to the work; R01 authored W01 at position 0
    val a = csvRows(root, "export/neptune/edges", "AUTHORED")
    assertEquals(a.size, 21)
    val r1w1 = a.find(r => r("~from") == R1 && r("~to") == W01).get
    assertEquals(r1w1("position:Int"), "0")
    assertEquals(
      r1w1("~id"),
      StableIds.graphEdgeId(EdgeType.AuthoredBy, true, R1, W01, "spark-graph-v1", None, Nil)
    )
    // PUBLISHED_IN: W06's venue is not in the venue table, so it has no edge (and is counted)
    val p = csvRows(root, "export/neptune/edges", "PUBLISHED_IN")
    assertEquals(p.size, 9)
    assert(!p.exists(_("~from") == Fixture.W("W06")))
    assert(p.exists(r => r("~from") == W01 && r("~to") == "openalex:S1"))
    val h = csvRows(root, "export/neptune/edges", "HAS_TOPIC")
    assertEquals(
      h.map(r => (r("~from"), r("~to"))).toSet,
      Set(
        (W01, "openalex:T1"),
        (W01, "openalex:T2"),
        (W02, "openalex:T1"),
        (Fixture.W("W03"), "openalex:T1")
      )
    )
    val af = csvRows(root, "export/neptune/edges", "AFFILIATED_WITH")
    assertEquals(
      af.map(r => (r("~from"), r("~to"), r("affiliationRecordCount:Long"))).toSet,
      Set((R1, "openalex:I1", "2"), (R2, "openalex:I2", "1"))
    )
  }

  test("L9: the semantic units, counted by hand, in five files") {
    val root = exported
    val c = resultA.report.counters
    // researchers 13, communities 4, paths 15, works 9 (W10 has no year), topics and institutions
    // 2 + 2 (as the Phase 6 summaries: wave 2)
    assertEquals(c("export.units[type=researcher-profile]"), 13L)
    assertEquals(c("export.units[type=collaboration-community]"), 4L)
    assertEquals(c("export.units[type=collaboration-path]"), 15L)
    assertEquals(c("export.units[type=paper-abstract]"), 9L)
    assertEquals(c("export.units[type=topic-institution-summary]"), 4L)
    assertEquals(c("export.units.total"), 45L)
    SemanticUnits.DocumentTypes.foreach(d =>
      assert(Files.exists(root.resolve("export/semantic-units/" + d + ".jsonl")), d)
    )
  }

  test("L9: the researcher unit of R01 holds metrics, coauthors and no rendered text") {
    val root = exported
    val u = jsonLines(root.resolve("export/semantic-units/researcher-profile.jsonl"))
      .map(j => j("entityId").str -> j)
      .toMap
    val j = u(R1)
    assertEquals(j("documentType").str, "researcher-profile")
    assertEquals(j("window").str, "all")
    assertEquals(j("windowStartYear").num.toInt, 1)
    assertEquals(j("windowEndYear").num.toInt, 9999)
    assertEquals(j("researcherId").str, R1)
    assertEquals(j("communityId").str, R1)
    assertEquals(j("runId").str, runId)
    assertEquals(j("metricVersion").str, "spark-metrics-v1")
    val f = j("fields")
    assert(!f.obj.contains("text"))
    val wm = f("windowMetrics").arr.map(x => x("window").str -> x).toMap
    assertEquals(wm.keySet, Set("2023", "2024", "all"))
    assertEquals(wm("all")("publicationCount").num.toLong, 2L)
    assertEquals(wm("all")("distinctCoauthorCount").num.toLong, 2L)
    assertEquals(wm("all")("totalCoauthorOccurrences").num.toLong, 3L)
    assertEquals(wm("all")("averageCoauthorsPerPaper").num, 1.5)
    assertEquals(wm("all")("maxCoauthorsOnOnePaper").num.toLong, 2L)
    assertEquals(wm("all")("weightedDegree").num.toLong, 3L)
    assertEquals(wm("all")("coreness").num.toInt, 2)
    assertEquals(wm("2024")("publicationCount").num.toLong, 1L)
    // top coauthors: R02 (2 joint publications), R03 (1); total 2
    assertEquals(
      f("topCoauthors").arr
        .map(x => (x("researcherId").str, x("jointPublicationCount").num.toLong))
        .toList,
      List((R2, 2L), (Fixture.r(3), 1L))
    )
    assertEquals(f("topCoauthorsTotal").num.toInt, 2)
    // R11 is in 2023 only: the 2024 window is absent, not zero
    val r11 = u(Fixture.r(11))("fields")("windowMetrics").arr.map(_("window").str).toList
    assertEquals(r11, List("2023", "all"))
  }

  test("L9: the topic and institution units are interleaved by rank, topics first") {
    val root = exported
    val u = jsonLines(root.resolve("export/semantic-units/topic-institution-summary.jsonl"))
    val byRank = u.map(j => j("fields")("selectionRank").num.toInt -> j).toMap
    // topic T1 (3 works) ranks 1, institution I1 (1 researcher, ID before I2) ranks 2, T2 is 3, I2 is 4
    assertEquals(
      byRank.map { case (k, j) => k -> j("entityId").str },
      Map(1 -> "openalex:T1", 2 -> "openalex:I1", 3 -> "openalex:T2", 4 -> "openalex:I2")
    )
    val t1 = byRank(1)
    assertEquals(t1("topicId").str, "openalex:T1")
    assert(!t1.obj.contains("institutionId"))
    assertEquals(t1("fields")("workCount").num.toInt, 3)
    // authors of W01, W02, W03 with a node: R01 R02 R03 R04
    assertEquals(t1("fields")("researcherCount").num.toInt, 4)
    val i1 = byRank(2)
    assertEquals(i1("institutionId").str, "openalex:I1")
    assertEquals(i1("fields")("researcherCount").num.toInt, 1)
    assertEquals(i1("fields")("workCount").num.toInt, 2)
  }

  test("L8, L2: the manifest has schema 2, CSV and JSONL files with correct rows and hashes") {
    val root = exported
    val m = manifest(root)
    assertEquals(m("schemaVersion").num.toInt, 2)
    assertEquals(m("runId").str, runId)
    assertEquals(m("derivedFromRunId").str, runId)
    assertEquals(m("exportParameters")("supportingWorkIdsInline").num.toInt, 1)
    assertEquals(m("exportParameters")("evidenceShards").num.toInt, 8)
    assertEquals(m("exportParameters")("summarySplit")("topicInstitution").num.toInt, 1000)
    val listed = m("stores").obj.values.flatMap(_.obj.get("files").toList).flatMap(_.arr).toList
    assert(listed.nonEmpty)
    // formats are CSV or JSONL only, and no Parquet or legacy file is listed
    assertEquals(listed.map(_("format").str).toSet, Set("CSV", "JSONL"))
    assert(
      listed.forall(f => !f("path").str.startsWith("neptune/")),
      "the legacy CSV must not be listed"
    )
    assert(listed.forall(f => f("path").str.startsWith("export/")))
    listed.foreach { f =>
      val p = root.resolve(f("path").str)
      assertEquals(sha(readBytes(p)), f("sha256").str, f("path").str)
      assertEquals(Files.size(p), f("bytes").num.toLong)
      val lines = readText(p).split("\n").count(_.nonEmpty).toLong
      val expected = if (f("format").str == "CSV") lines - 1 else lines
      assertEquals(f("rows").num.toLong, expected, f("path").str)
    }
    // every file under export/ (except the report) is listed
    val onDisk =
      snapshot(root, rel => !rel.startsWith("export/") || rel == "export/export-report.json").keySet
    assertEquals(listed.map(_("path").str).toSet, onDisk)
    // SUPPORTED_BY is stated as not exported (Phase 8)
    assert(m("notExported").arr.exists(_("label").str == "SUPPORTED_BY"))
    assertEquals(m("allInvariantsHold").bool, true)
    // multi-file labels: 13 researchers at 3 per file are in several files
    assert(listed.count(f => f("label").str == "Researcher") >= 2)
  }

  test("L6: the Phase 6 manifest is saved byte for byte and no Phase 6 file changed") {
    val root = exported
    assertEquals(
      readBytes(root.resolve("load-manifest.phase6.json")).toList,
      originalManifest.toList
    )
    assertEquals(ujson.read(originalManifest)("schemaVersion").num.toInt, 1)
    val m = manifest(root)
    assertEquals(m("phase6Manifest")("sha256").str, sha(originalManifest))
    // nothing outside export/ and the two manifests differs from before, including run-manifest.json
    val after = snapshot(root, rel => rel.startsWith("export/") || rel.startsWith("load-manifest"))
    val before = phase6Before.filterNot(x => x._1.startsWith("load-manifest"))
    assertEquals(after, before)
  }

  test("a second export of a copy of the same run is byte-identical") {
    val rootB = freshCopy()
    ExportJob.run(spark, rootB.toString, params)
    val skip = (rel: String) => rel == "export/export-report.json"
    val a = snapshot(exported, skip)
    val b = snapshot(rootB, skip)
    assert(a.keySet.exists(_.startsWith("export/neptune/")))
    assertEquals(a.keySet, b.keySet)
    assertEquals(a, b)
  }

  test("the job refuses to export a run twice") {
    val ex = intercept[IllegalArgumentException](ExportJob.run(spark, exported.toString, params))
    assert(ex.getMessage.contains("already exist"), ex.getMessage)
  }

  test("a label without data is not exported and says why (no ER output, no mention rows)") {
    val root = freshCopy()
    val r = ExportJob.run(spark, root.toString, params, Some("/nonexistent/er"))
    val m = manifest(root)
    val ne = m("notExported").arr.map(x => x("label").str -> x).toMap
    assert(ne.contains("AuthorMention") && ne.contains("RESOLVES_TO"))
    assert(ne("AuthorMention")("reason").str.contains("/nonexistent/er"))
    assert(!m("labels").obj.contains("AuthorMention"))
    assert(
      files(root, "export/neptune/vertices").forall(
        !_.getFileName.toString.startsWith("AuthorMention")
      )
    )
    assert(r.report.allInvariantsHold, r.report.invariantFailures.filter(_._2 != 0L).toString)
  }
}
