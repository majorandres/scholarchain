package org.scholarchain.spark

import org.scholarchain.core.HadoopConfig

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import scala.collection.JavaConverters._

/** The name keys of the exports (Phase 9, wave 0; Q4, Q5, D17). Expected values are written by hand
  * from the fixture and the edits below, not computed by the code under test.
  *
  * The run is the main fixture with these changes to its J09 inputs:
  *
  *   - mention R01-W01: raw name " Wei WANG 0115 ", Phase 4 normalized name "wei wang 0115" (what
  *     Hadoop's `normalizeKey` made of it)
  *   - mention R02-W01: raw name " ", normalized name "": a blank name
  *   - mention R03-W01: raw name "Ada LOVELACE", normalized name "": falls back to the raw name
  *   - researcher records: R04 " Wei Wang 0115", R05 "Wei Wang", R06 "Room 12345", R07 "E" with a
  *     combining acute accent then "LODIE" (decomposed), R08 "Ng 2023", R09 " " (blank)
  *
  * Unchanged fixture facts used: R12's mentions are "Rae Twelve" and "R. Twelve", and R12 has no
  * researcher record, so its display name is the smaller raw name, "R. Twelve". U1 is "Una
  * Unresolved".
  */
class NameKeySpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(20, "min")

  private val spark = SparkTest.spark

  private val params = ExportParams(
    supportingWorkIdsInline = 1,
    evidenceShards = 8,
    summarySplit = SparkTest.sparkConfig("target/unused").summarySplit,
    maxSemanticSummaries = 10000,
    csvRowsPerFile = 5
  )

  private def text(p: Path): String = new String(Files.readAllBytes(p), StandardCharsets.UTF_8)

  private def parseCsv(s: String): List[List[String]] = {
    val rows = scala.collection.mutable.ListBuffer.empty[List[String]]
    var row = scala.collection.mutable.ListBuffer.empty[String]
    val f = new StringBuilder
    var quoted = false
    var i = 0
    while (i < s.length) {
      val c = s.charAt(i)
      if (quoted) {
        if (c == '"' && i + 1 < s.length && s.charAt(i + 1) == '"') { f.append('"'); i += 1 }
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

  private def rows(root: Path, label: String): List[Map[String, String]] =
    Files
      .list(root.resolve("export/neptune/vertices"))
      .iterator()
      .asScala
      .toList
      .filter(p => p.getFileName.toString.startsWith(label + "-") && p.toString.endsWith(".csv"))
      .sortBy(_.toString)
      .flatMap { f =>
        val all = parseCsv(text(f))
        all.tail.map(r => all.head.zip(r).toMap)
      }

  private def copyTree(src: Path, dst: Path): Unit =
    Files.walk(src).iterator().asScala.foreach { p =>
      val t = dst.resolve(src.relativize(p).toString)
      if (Files.isDirectory(p)) Files.createDirectories(t)
      else Files.copy(p, t)
    }

  private val Wang = "́"

  private val parts = {
    val m = Fixture.mainParts
    val mentions = m.authorMentions.map { a =>
      if (a.mentionId == Fixture.mid("R01-W01"))
        a.copy(rawName = "  Wei  WANG 0115 ", normalizedName = "wei wang 0115")
      else if (a.mentionId == Fixture.mid("R02-W01")) a.copy(rawName = "  ", normalizedName = "")
      else if (a.mentionId == Fixture.mid("R03-W01"))
        a.copy(rawName = "Ada  LOVELACE", normalizedName = "")
      else a
    }
    val names = Map(
      4 -> "  Wei Wang  0115",
      5 -> "Wei Wang",
      6 -> "Room 12345",
      7 -> ("E" + Wang + "LODIE"),
      8 -> "Ng 2023",
      9 -> "   "
    )
    val researchers = m.researchers.map { r =>
      names
        .collectFirst { case (i, n) if r.researcherId == Fixture.r(i) => r.copy(displayName = n) }
        .getOrElse(r)
    }
    m.copy(authorMentions = mentions, researchers = researchers)
  }

  private lazy val phase6: (Path, String) = {
    val run = SparkTest.runParts(parts)
    val out = Fixture.tempDir("sc-namekey-p6-")
    GraphOutputs.write(spark, run.result, out.toString, None)
    (out.resolve("run=" + HadoopConfig.runSegment(run.ctx.runId)), run.ctx.runId)
  }

  private def copyOfPhase6(): Path = {
    val dst = Fixture.tempDir("sc-namekey-copy-").resolve(phase6._1.getFileName.toString)
    Files.createDirectories(dst)
    copyTree(phase6._1, dst)
    dst
  }

  private lazy val root: Path = {
    val r = copyOfPhase6()
    result = ExportJob.run(spark, r.toString, params)
    r
  }
  private var result: ExportResult = _

  private val NK = "nameKey:String(single)"
  private val BK = "baseNameKey:String(single)"

  // ---- the pure rule ---------------------------------------------------------------------------

  test("the key rule: normalizeKey, then a trailing space and four digits is cut") {
    assertEquals(NameKeys.nameKey("  Wei  WANG 0115 "), Some("wei wang 0115"))
    assertEquals(NameKeys.baseNameKey("  Wei  WANG 0115 "), Some("wei wang"))
    assertEquals(NameKeys.baseNameKey("Wei Wang"), Some("wei wang"))
    assertEquals(NameKeys.baseNameKey("Room 12345"), Some("room 12345")) // five digits: no cut
    assertEquals(NameKeys.baseNameKey("Ng 2023"), Some("ng")) // a year-like number is cut
    assertEquals(NameKeys.baseNameKey("0115"), Some("0115")) // no space before it: no cut
    assertEquals(NameKeys.baseNameKey("Wei Wang 011"), Some("wei wang 011"))
    assertEquals(NameKeys.baseNameKey("Wei 0115 Wang"), Some("wei 0115 wang")) // not trailing
    assertEquals(NameKeys.baseNameKey("E" + Wang + "LODIE"), Some("élodie"))
    assertEquals(NameKeys.nameKey(null), None)
    assertEquals(NameKeys.nameKey(" \t "), None)
    assertEquals(NameKeys.baseNameKey(""), None)
  }

  // ---- Researcher ------------------------------------------------------------------------------

  test("Researcher: the two keys are the last two columns, derived from displayName") {
    val r = rows(root, "Researcher")
    assertEquals(r.size, 13)
    val h = parseCsv(
      text(
        Files
          .list(root.resolve("export/neptune/vertices"))
          .iterator()
          .asScala
          .toList
          .filter(_.getFileName.toString.startsWith("Researcher-"))
          .min
      )
    ).head
    assertEquals(h.takeRight(2), List(NK, BK))
    assertEquals(h.size, 2 + 7 + 45 + 2)
    def keys(i: Int): (String, String) = {
      val x = r.find(_("~id") == Fixture.r(i)).get
      (x(NK), x(BK))
    }
    assertEquals(keys(1), ("researcher 01", "researcher 01")) // mixed case plain name
    assertEquals(keys(4), ("wei wang 0115", "wei wang")) // spaces, number
    assertEquals(keys(5), ("wei wang", "wei wang"))
    assertEquals(keys(6), ("room 12345", "room 12345"))
    assertEquals(keys(7), ("élodie", "élodie"))
    assertEquals(keys(8), ("ng 2023", "ng"))
    assertEquals(keys(9), ("", "")) // blank display name: no key, vertex kept
    assertEquals(keys(12), ("r. twelve", "r. twelve")) // differs from its mention "Rae Twelve"
    val u1 = r.find(_("~id") == Fixture.U1Mention).get
    assertEquals((u1(NK), u1(BK)), ("una unresolved", "una unresolved"))
    // R04 and R05 share a base key, and only R04 differs between its two keys
    val withBase = r.filter(_(BK) == "wei wang").map(_("~id")).toSet
    assertEquals(withBase, Set(Fixture.r(4), Fixture.r(5)))
  }

  // ---- AuthorMention ---------------------------------------------------------------------------

  test(
    "AuthorMention: keys come from the Phase 4 normalizedName, and a blank name keeps the vertex"
  ) {
    val m = rows(root, "AuthorMention")
    assertEquals(m.size, 24)
    val h = m.head.keys.toList
    assert(h.contains(NK) && h.contains(BK))
    def keys(id: String): (String, String) = {
      val x = m.find(_("~id") == Fixture.mid(id)).get
      (x(NK), x(BK))
    }
    assertEquals(keys("R01-W01"), ("wei wang 0115", "wei wang"))
    assertEquals(keys("R02-W01"), ("", "")) // blank raw and normalized name: no key, kept
    assertEquals(keys("R03-W01"), ("ada lovelace", "ada lovelace")) // fell back to the raw name
    assertEquals(keys("R02-W02"), ("researcher 02", "researcher 02"))
    // the mention name differs from the researcher's display name ("r. twelve")
    assertEquals(keys("R12a-W08"), ("rae twelve", "rae twelve"))
    assertEquals(keys("R12b-W08"), ("r. twelve", "r. twelve"))
    assertEquals(m.count(_(NK).isEmpty), 1)
    assertEquals(result.report.counters("export.mentions.withoutNameKey"), 1L)
    assertEquals(result.report.invariantFailures("export.mentions.nameSourceMissing"), 0L)
    assert(result.report.allInvariantsHold, result.report.invariantFailures.toString)
  }

  test("AuthorMention header: the earlier columns are unchanged, the keys are appended") {
    root
    val f = Files
      .list(root.resolve("export/neptune/vertices"))
      .iterator()
      .asScala
      .toList
      .filter(_.getFileName.toString.startsWith("AuthorMention-"))
      .min
    assertEquals(
      parseCsv(text(f)).head,
      List(
        "~id",
        "~label",
        "matchPath:String(single)",
        "clusterSize:Int(single)",
        "graphVersion:String(single)",
        "runId:String(single)",
        NK,
        BK
      )
    )
  }

  test("a run whose J09 directory is gone still exports every mention, with an invariant of 1") {
    val r = copyOfPhase6()
    val mp = r.resolve("run-manifest.json")
    val j = ujson.read(text(mp))
    j("inputs")("j09Dir") = ujson.Str("/nonexistent/j09")
    Files.write(mp, ujson.write(j, indent = 2).getBytes(StandardCharsets.UTF_8))
    Files.deleteIfExists(r.resolve(".run-manifest.json.crc"))
    val res = ExportJob.run(spark, r.toString, params)
    assertEquals(res.report.invariantFailures("export.mentions.nameSourceMissing"), 1L)
    assertEquals(res.report.counters("export.vertices[label=AuthorMention]"), 24L)
    assertEquals(res.report.counters("export.mentions.withoutNameKey"), 24L)
    assert(rows(r, "AuthorMention").forall(x => x(NK).isEmpty && x(BK).isEmpty))
  }

  test("nothing else changes: the other columns and the metric version") {
    assertEquals(SparkVersions.Metric, "spark-metrics-v1")
    assertEquals(ExportParams.ExportVersion, "spark-exports-v1")
    val d = rows(root, "Researcher").find(_("~id") == Fixture.r(1)).get
    assertEquals(d("displayName:String(single)"), "Researcher 01")
    assertEquals(d("mentionCount:Long(single)"), "3")
  }
}
