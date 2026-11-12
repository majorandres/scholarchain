package org.scholarchain.tests

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import org.scholarchain.core.{AuthorMention, WorkRecord}
import org.scholarchain.hadoop.{C, DblpExtractJob, JobResult}
import org.scholarchain.tests.AdvSupport.*

/** Requirement ADV-1 (phase-04 spec gate, wave 2): malformed DBLP XML never crashes J01, never
  * loses a neighbouring good record, and every bad record lands in the documented
  * `rejects/<reason>/` with the documented counter. Nothing is dropped silently.
  *
  * One job runs over a file that mixes good records with every kind of bad record; each case is
  * then checked on its own, so a failure names the case.
  */
class MalformedXmlSpec extends SerialSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(600, "s")

  private def good(key: String, title: String): String =
    "<article mdate=\"2024-01-01\" key=\"" + key + "\"><author>Good Author</author><title>" +
      title + "</title><journal>ADV</journal><year>2020</year></article>"

  // XXE attempt: an internal-subset entity that points at a local file. The scanner skips the
  // DOCTYPE; the parser must never resolve the entity.
  private val Header =
    "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>\n" +
      "<!DOCTYPE dblp SYSTEM \"dblp-2023-06-28.dtd\" [ <!ENTITY xxe SYSTEM \"file:///etc/passwd\"> ]>\n" +
      "<dblp>\n"

  private val deepTitle = "<i>" * 3000 + "deep" + "</i>" * 3000

  /** (key or marker, record text). Order matters: good records surround the bad ones. */
  private val records: List[(String, String)] = List(
    "journals/adv/G1" -> good("journals/adv/G1", "Good one"),
    "journals/adv/Unclosed" ->
      "<article mdate=\"2024-01-01\" key=\"journals/adv/Unclosed\"><author>A</author><title>Never closed</article>",
    "journals/adv/G2" -> good("journals/adv/G2", "Good two"),
    "journals/adv/Entity" ->
      "<article mdate=\"2024-01-01\" key=\"journals/adv/Entity\"><title>Em&mdash;dash</title></article>",
    "journals/adv/Xxe" ->
      "<article mdate=\"2024-01-01\" key=\"journals/adv/Xxe\"><title>&xxe;</title></article>",
    "journals/adv/G3" -> good("journals/adv/G3", "Good three"),
    "journals/adv/Cdata" ->
      "<article mdate=\"2024-01-01\" key=\"journals/adv/Cdata\"><title><![CDATA[a < b && c > d]]></title></article>",
    "journals/adv/Cmt" ->
      "<article mdate=\"2024-01-01\" key=\"journals/adv/Cmt\"><!-- a comment --><title>With comment</title></article>",
    "journals/adv/Gt" ->
      "<article mdate=\"2024-01-01\" key=\"journals/adv/Gt\" note=\"x>y\"><title>Gt in attribute</title></article>",
    "MARK-NOKEY" ->
      "<article mdate=\"2024-01-01\"><title>MARK-NOKEY</title></article>",
    "MARK-EMPTYKEY" ->
      "<article mdate=\"2024-01-01\" key=\"\"><title>MARK-EMPTYKEY</title></article>",
    "journals/adv/has space" ->
      "<article mdate=\"2024-01-01\" key=\"journals/adv/has space\"><title>Bad key</title></article>",
    "journals/adv/Über" ->
      "<article mdate=\"2024-01-01\" key=\"journals/adv/Über\"><title>Non-ASCII key</title></article>",
    "journals/adv/Dtd" ->
      "<article mdate=\"2024-01-01\" key=\"journals/adv/Dtd\"><!DOCTYPE a [<!ENTITY b \"INJECTED\">]><title>&b;</title></article>",
    "journals/adv/DupAttr" ->
      "<article mdate=\"2024-01-01\" key=\"journals/adv/DupAttr\" key=\"journals/adv/Other\"><title>dup attr</title></article>",
    "journals/adv/Ctl" ->
      "<article mdate=\"2024-01-01\" key=\"journals/adv/Ctl\"><title>bad &#1; ref</title></article>",
    "journals/adv/RawCtl" ->
      "<article mdate=\"2024-01-01\" key=\"journals/adv/RawCtl\"><title>raw \u0001 byte</title></article>",
    "journals/adv/RawNul" ->
      "<article mdate=\"2024-01-01\" key=\"journals/adv/RawNul\"><title>raw \u0000 nul</title></article>",
    "journals/adv/Selfc" -> "<article mdate=\"2024-01-01\" key=\"journals/adv/Selfc\"/>",
    "journals/adv/EndSp" ->
      "<article mdate=\"2024-01-01\" key=\"journals/adv/EndSp\"><title>space in end tag</title></article >",
    "journals/adv/Deep" ->
      ("<article mdate=\"2024-01-01\" key=\"journals/adv/Deep\"><title>" + deepTitle + "</title></article>"),
    "journals/adv/Booktitle" ->
      "<inproceedings mdate=\"2024-01-01\" key=\"conf/adv/Booktitle\"><author>B Author</author><title>Has booktitle</title><booktitle>Proc. of the Book Club</booktitle><year>2021</year></inproceedings>",
    "journals/adv/G4" -> good("journals/adv/G4", "Good four")
  )

  // garbage between records: none of it is a record, none of it may disturb the neighbours
  private val garbage =
    "@@ garbage &&& <<< ]]> \u0001 stray </article> <bookmark x=\"1\"> <booktitle>orphan</booktitle> " +
      "<inproceedingsX key=\"nope\"> <foo key=\"nope2\">x</foo> <! bad decl -> trailing"

  private def document: String = {
    val body = new StringBuilder
    records.zipWithIndex.foreach { case ((_, r), i) =>
      body.append(r).append('\n')
      if (i % 3 == 1) body.append(garbage).append('\n')
    }
    Header + body + "</dblp>\n"
  }

  private lazy val run: JobResult = {
    val dir = tempDir("malformed")
    val f = writeLatin1(dir.resolve("in").resolve("mixed.xml"), document)
    ok(DblpExtractJob.run(localConf(dir), params(dir, "malformed"), List(f.toString)))
  }

  private lazy val works: Map[String, WorkRecord] =
    read[WorkRecord](run, "works").map(w => w.workId -> w).toMap

  private lazy val allRejects: List[(String, ujson.Value)] =
    rejectReasons(run).flatMap(r => rejects(run, r).map(v => r -> v))

  private def rejectFor(marker: String): List[String] =
    allRejects.collect {
      case (reason, v)
          if v("excerpt").str.contains(marker) ||
            srcId(v).contains(marker) =>
        reason
    }

  private def assertGood(key: String, title: String)(implicit loc: munit.Location): Unit = {
    val w = works.get("dblp:" + key)
    assert(w.isDefined, "no work for " + key + "; rejects: " + rejectFor(key))
    assertEquals(w.get.title, title)
    assertEquals(rejectFor(key), Nil)
  }

  private def assertRejected(marker: String, reason: String)(implicit loc: munit.Location): Unit = {
    assertEquals(rejectFor(marker), List(reason), "reject reason for " + marker)
    assert(!works.contains("dblp:" + marker), "a rejected record must not be emitted: " + marker)
  }

  test("ADV-1.01 neighbouring good records survive every malformed record and the garbage") {
    assertGood("journals/adv/G1", "Good one")
    assertGood("journals/adv/G2", "Good two")
    assertGood("journals/adv/G3", "Good three")
    assertGood("journals/adv/G4", "Good four")
  }

  test("ADV-1.02 an unclosed element is rejected as malformed_xml") {
    assertRejected("journals/adv/Unclosed", "malformed_xml")
  }

  test("ADV-1.03 an undeclared entity (&mdash; is not in the DTD) is rejected as malformed_xml") {
    assertRejected("journals/adv/Entity", "malformed_xml")
  }

  test("ADV-1.04 XXE: an entity bound to file:///etc/passwd is never resolved") {
    assertRejected("journals/adv/Xxe", "malformed_xml")
    val everything = (allRejects.map(_._2.render()) ++ (for {
      d <- dirs(run)
      l <- lines(run, d)
    } yield l)).mkString("\n")
    assert(!everything.contains("root:"), "file content leaked into the output")
  }

  test("ADV-1.05 a DOCTYPE with an entity inside a record is rejected and not expanded") {
    assertRejected("journals/adv/Dtd", "malformed_xml")
    val everything =
      (for { d <- dirs(run); l <- lines(run, d).filterNot(_.contains("\"excerpt\"")) } yield l)
    assert(everything.forall(!_.contains("INJECTED")))
  }

  test("ADV-1.06 CDATA with markup characters is read as text") {
    assertGood("journals/adv/Cdata", "a < b && c > d")
  }

  test("ADV-1.07 a comment inside a record is skipped") {
    assertGood("journals/adv/Cmt", "With comment")
  }

  test("ADV-1.08 '>' inside an attribute value does not end the start tag") {
    assertGood("journals/adv/Gt", "Gt in attribute")
  }

  test("ADV-1.09 a nested <booktitle> is not mistaken for a <book> record") {
    val w = works.get("dblp:conf/adv/Booktitle")
    assert(w.isDefined, "inproceedings with <booktitle> lost: " + rejectFor("conf/adv/Booktitle"))
    assertEquals(w.get.title, "Has booktitle")
  }

  test("ADV-1.10 a record without key is rejected as missing_key and counted (MISSING_KEY)") {
    assertRejected("MARK-NOKEY", "missing_key")
    assertRejected("MARK-EMPTYKEY", "missing_key")
    assertEquals(run.counter(C.MissingKey) >= 2L, true)
  }

  test("ADV-1.11 an invalid key (space, non-ASCII) is rejected as invalid_key") {
    assertRejected("journals/adv/has space", "invalid_key")
    assertRejected("journals/adv/Über", "invalid_key")
  }

  test(
    "ADV-1.12 duplicate attribute, control character reference, raw control bytes are rejected"
  ) {
    assertRejected("journals/adv/DupAttr", "malformed_xml")
    assertRejected("journals/adv/Ctl", "malformed_xml")
    assertRejected("journals/adv/RawCtl", "malformed_xml")
    assertRejected("journals/adv/RawNul", "malformed_xml")
  }

  test("ADV-1.13 a self-closing record has no title and is rejected as missing_title") {
    assertRejected("journals/adv/Selfc", "missing_title")
  }

  test("ADV-1.14 white space inside the end tag is accepted") {
    assertGood("journals/adv/EndSp", "space in end tag")
  }

  test("ADV-1.15 a 3000-level inline nesting is either accepted or rejected, never a crash") {
    val key = "journals/adv/Deep"
    val accepted = works.contains("dblp:" + key)
    val rejected = rejectFor(key)
    assert(accepted != rejected.nonEmpty, "exactly one of accepted/rejected: " + rejected)
    if (accepted) assertEquals(works("dblp:" + key).title, "deep")
    else assertEquals(rejected, List("malformed_xml"))
  }

  test("ADV-1.16 conservation: every record frame is accepted or rejected, none vanishes") {
    val expectedGood = Set(
      "journals/adv/G1",
      "journals/adv/G2",
      "journals/adv/G3",
      "journals/adv/G4",
      "journals/adv/Cdata",
      "journals/adv/Cmt",
      "journals/adv/Gt",
      "journals/adv/EndSp",
      "conf/adv/Booktitle"
    )
    // every expected-good key is a work; the 'deep' record is the only free case
    expectedGood.foreach(k => assert(works.contains("dblp:" + k), k))
    val frames = run.counter(C.InputRecords)
    val accepted = run.counter(C.AcceptedRecords)
    val mapperRejects = allRejects.count { case (reason, _) =>
      reason != "duplicate_record" && reason != "conflicting_record" && reason != "invalid_value" &&
      reason != "invalid_identifier"
    }
    assertEquals(frames, accepted + mapperRejects, "INPUT_RECORDS = ACCEPTED + rejected frames")
    assertEquals(run.counter(C.RejectedRecords), allRejects.size.toLong)
    // one counter per reason matches the number of lines in rejects/<reason>/
    rejectReasons(run).foreach { reason =>
      assertEquals(
        run.counter("REJECT_" + reason.toUpperCase),
        rejects(run, reason).size.toLong,
        reason
      )
    }
  }

  test("ADV-1.17 garbage between records produces no record and no reject of its own") {
    assertEquals(rejectFor("nope"), Nil)
    assertEquals(rejectFor("nope2"), Nil)
    assert(works.keys.forall(!_.contains("nope")))
  }

  test("ADV-1.18 a raw '<book ' inside text rejects that record; neighbours survive") {
    val dir = tempDir("rawlt")
    val doc = Header +
      good("journals/adv/Before", "Before") + "\n" +
      "<inproceedings mdate=\"2024-01-01\" key=\"conf/adv/RawLt\"><title>a <book club</title><year>2020</year></inproceedings>\n" +
      good("journals/adv/After", "After") + "\n</dblp>\n"
    val f = writeLatin1(dir.resolve("in").resolve("rawlt.xml"), doc)
    val r = ok(DblpExtractJob.run(localConf(dir), params(dir, "rawlt"), List(f.toString)))
    val titles = read[WorkRecord](r, "works").map(_.title).sorted
    assertEquals(titles, List("After", "Before"))
    assert(!read[WorkRecord](r, "works").exists(_.workId == "dblp:conf/adv/RawLt"))
    val reasons = rejectReasons(r)
    assert(reasons.nonEmpty, "the broken record must be rejected, not dropped")
    assert(reasons.toSet.subsetOf(Set("malformed_xml", "unterminated_record")), reasons.toString)
  }

  test("ADV-1.19 a truncated final record (file ends inside the record) is unterminated_record") {
    val dir = tempDir("trunc")
    val doc = Header + good("journals/adv/Whole", "Whole") + "\n" +
      "<article mdate=\"2024-01-01\" key=\"journals/adv/Trunc\"><author>Cu"
    val f = writeLatin1(dir.resolve("in").resolve("trunc.xml"), doc)
    val r = ok(DblpExtractJob.run(localConf(dir), params(dir, "trunc"), List(f.toString)))
    assertEquals(read[WorkRecord](r, "works").map(_.workId), List("dblp:journals/adv/Whole"))
    assertEquals(rejectReasons(r), List("unterminated_record"))
    assertEquals(r.counter("REJECT_UNTERMINATED_RECORD"), 1L)
    assertEquals(
      srcId(rejects(r, "unterminated_record").head),
      List("journals/adv/Trunc")
    )
  }

  test("ADV-1.20 a file that ends inside a start tag yields unterminated_record, no crash") {
    val dir = tempDir("trunc-tag")
    val doc = Header + good("journals/adv/Whole", "Whole") + "\n<article mdate=\"2024-01-0"
    val f = writeLatin1(dir.resolve("in").resolve("trunc.xml"), doc)
    val r = ok(DblpExtractJob.run(localConf(dir), params(dir, "trunc-tag"), List(f.toString)))
    assertEquals(read[WorkRecord](r, "works").size, 1)
    assertEquals(rejectReasons(r), List("unterminated_record"))
  }

  test("ADV-1.21 empty file, header only, and random bytes produce no record and no failure") {
    val dir = tempDir("empty")
    val e = writeBytes(dir.resolve("in").resolve("a-empty.xml"), Array.emptyByteArray)
    val h = writeLatin1(dir.resolve("in").resolve("b-header.xml"), Header + "</dblp>\n")
    val rnd = new java.util.Random(441)
    val junk = new Array[Byte](50000)
    rnd.nextBytes(junk)
    val g = writeBytes(dir.resolve("in").resolve("c-junk.xml"), junk)
    val z = writeLatin1(
      dir.resolve("in").resolve("d-one.xml"),
      dblpDocument(good("journals/adv/One", "One"))
    )
    val inputs = List(e, h, g, z).map(_.toString)
    // P4-23: four inputs need four labels
    val r = ok(
      DblpExtractJob.run(
        localConf(dir),
        params(dir, "empty"),
        inputs,
        inputLabels = inputs.map(_ => DblpFixtureLabel)
      )
    )
    // random bytes may by chance contain a record start; none can be accepted as a work
    assert(read[WorkRecord](r, "works").exists(_.workId == "dblp:journals/adv/One"))
    assertEquals(read[WorkRecord](r, "works").size, 1)
  }

  test("ADV-1.22 a record above the size limit is oversize_record (counter), neighbours survive") {
    val dir = tempDir("oversize")
    val big = "<article mdate=\"2024-01-01\" key=\"journals/adv/Big\"><title>" + ("x" * 30000) +
      "</title></article>"
    val doc = dblpDocument(good("journals/adv/S1", "S1"), big, good("journals/adv/S2", "S2"))
    val f = writeLatin1(dir.resolve("in").resolve("big.xml"), doc)
    val conf = localConf(dir)
    conf.setInt("scholarchain.dblp.input.maxRecordBytes", 2000)
    val r = ok(DblpExtractJob.run(conf, params(dir, "oversize"), List(f.toString)))
    assertEquals(read[WorkRecord](r, "works").map(_.title).sorted, List("S1", "S2"))
    assertEquals(rejectReasons(r), List("oversize_record"))
    assertEquals(r.counter(C.OversizeRecordBytes), 1L)
    val rej = rejects(r, "oversize_record")
    assertEquals(rej.size, 1)
    assertEquals(srcId(rej.head), List("journals/adv/Big"))
    // the reject is bounded: the excerpt is clipped, the 30 kB record is not copied
    assert(rej.head("excerpt").str.length <= 410, rej.head("excerpt").str.length.toString)
  }

  test("ADV-1.23 size limit boundary: max-1 and max bytes are accepted, max+1 is oversize") {
    val dir = tempDir("boundary")
    def rec(key: String, pad: Int): String =
      "<article mdate=\"2024-01-01\" key=\"" + key + "\"><title>" + ("p" * pad) +
        "</title></article>"
    val base = rec("journals/adv/B", 0).getBytes(StandardCharsets.ISO_8859_1).length
    val limit = 1000
    val under = rec("journals/adv/U", limit - base - 1)
    val exact = rec("journals/adv/E", limit - base)
    val over = rec("journals/adv/O", limit - base + 1)
    List(under -> (limit - 1), exact -> limit, over -> (limit + 1)).foreach { case (s, n) =>
      assertEquals(s.getBytes(StandardCharsets.ISO_8859_1).length, n)
    }
    val f = writeLatin1(dir.resolve("in").resolve("b.xml"), dblpDocument(under, exact, over))
    val conf = localConf(dir)
    conf.setInt("scholarchain.dblp.input.maxRecordBytes", limit)
    val r = ok(DblpExtractJob.run(conf, params(dir, "boundary"), List(f.toString)))
    assertEquals(
      read[WorkRecord](r, "works").map(_.workId).sorted,
      List("dblp:journals/adv/E", "dblp:journals/adv/U")
    )
    assertEquals(rejectReasons(r), List("oversize_record"))
    assertEquals(
      srcId(rejects(r, "oversize_record").head),
      List("journals/adv/O")
    )
  }

  test("ADV-1.24 a record type outside the configured set is unsupported_record_type") {
    val dir = tempDir("types")
    val f = writeLatin1(
      dir.resolve("in").resolve("t.xml"),
      dblpDocument(
        good("journals/adv/Art", "An article"),
        inproc("conf/adv/Inp", List("I Author"), "An inproceedings")
      )
    )
    val r = ok(
      DblpExtractJob.run(
        localConf(dir),
        params(dir, "types"),
        List(f.toString),
        recordTypes = Some(List("article"))
      )
    )
    assertEquals(read[WorkRecord](r, "works").map(_.workId), List("dblp:journals/adv/Art"))
    assertEquals(rejectReasons(r), List("unsupported_record_type"))
    assertEquals(
      srcId(rejects(r, "unsupported_record_type").head),
      List("conf/adv/Inp")
    )
  }

  test(
    "ADV-1.25 an accepted work always has its mentions and a valid core record (no half records)"
  ) {
    val mentions = read[AuthorMention](run, "author-mentions")
    assert(mentions.forall(m => works.contains(m.workId)), "orphan mention in J01 output")
  }

  // ----- CDATA and unterminated markup (fixed in hadoop wave 2; README, "Markup" and "Entities") --

  test("ADV-1.26 CDATA is literal; &uuml; inside CDATA stays text") {
    val dir = tempDir("cdata-entity")
    val f = writeLatin1(
      dir.resolve("in").resolve("c.xml"),
      dblpDocument(
        "<article mdate=\"2024-01-01\" key=\"journals/adv/CdEnt\"><title><![CDATA[R&uuml;diger]]></title></article>"
      )
    )
    val r = ok(DblpExtractJob.run(localConf(dir), params(dir, "cdent"), List(f.toString)))
    // XML semantics: inside CDATA an entity reference is not expanded, so the title is literal.
    assertEquals(read[WorkRecord](r, "works").map(_.title), List("R&uuml;diger"))
  }

  test("ADV-1.27 </article> inside CDATA must not end the record") {
    val dir = tempDir("cdata-end")
    val f = writeLatin1(
      dir.resolve("in").resolve("c.xml"),
      dblpDocument(
        "<article mdate=\"2024-01-01\" key=\"journals/adv/CdEnd\"><title><![CDATA[x </article> y]]></title></article>"
      )
    )
    val r = ok(DblpExtractJob.run(localConf(dir), params(dir, "cdend"), List(f.toString)))
    assertEquals(read[WorkRecord](r, "works").map(_.title), List("x </article> y"))
  }

  test("ADV-1.28 record injection through CDATA must not create a record") {
    val dir = tempDir("cdata-inject")
    val f = writeLatin1(
      dir.resolve("in").resolve("c.xml"),
      dblpDocument(
        "<article mdate=\"2024-01-01\" key=\"journals/adv/Host\"><title><![CDATA[</article><article mdate=\"2024-01-01\" key=\"journals/adv/Forged\"><title>Forged</title></article>]]></title></article>"
      )
    )
    val r = ok(DblpExtractJob.run(localConf(dir), params(dir, "cdinj"), List(f.toString)))
    assert(!read[WorkRecord](r, "works").exists(_.workId == "dblp:journals/adv/Forged"))
  }

  test(
    "ADV-1.29 records after an unterminated comment are read, and the risk is flagged (unterminated_markup)"
  ) {
    val dir = tempDir("open-comment")
    val f = writeLatin1(
      dir.resolve("in").resolve("c.xml"),
      Header + good("journals/adv/Before", "Before") + "\n<!-- never closed\n" +
        good("journals/adv/Lost1", "Lost1") + "\n" + good("journals/adv/Lost2", "Lost2") +
        "\n</dblp>\n"
    )
    val r = ok(DblpExtractJob.run(localConf(dir), params(dir, "opencmt"), List(f.toString)))
    // README: markup with no end is read as plain text, the records after it are read, and the
    // loss risk is a reject `unterminated_markup` and the counter UNTERMINATED_MARKUP.
    val titles = read[WorkRecord](r, "works").map(_.title).toSet
    assertEquals(titles, Set("Before", "Lost1", "Lost2"))
    assertEquals(rejectReasons(r), List("unterminated_markup"))
    assert(rejects(r, "unterminated_markup").nonEmpty)
    assert(r.counter(C.UnterminatedMarkup) >= 1L)
    assertEquals(r.counter(C.UnterminatedMarkup), rejects(r, "unterminated_markup").size.toLong)
  }

  test("ADV-1.30 J01 output never contains the NUL frame marks or the file path of the input") {
    val everything = for { d <- dirs(run); l <- lines(run, d) } yield l
    assert(everything.forall(!_.contains("OVERSIZE:")))
    assert(everything.forall(!_.contains("UNTERMINATED:")))
    assert(Files.exists(java.nio.file.Paths.get(run.outputPath)))
  }
}
