package org.scholarchain.hadoop.dblp

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.{Path => HPath}
import org.apache.hadoop.mapreduce.TaskAttemptID
import org.apache.hadoop.mapreduce.lib.input.FileSplit
import org.apache.hadoop.mapreduce.task.TaskAttemptContextImpl
import org.scholarchain.hadoop.TestSupport
import scala.collection.mutable.ListBuffer

/** Markup that can hide or forge a record: CDATA sections, comments and declarations (defects 1 to
  * 3 and 5 of the wave-2 test report). Each test fails on the code before the fix.
  */
class DblpMarkupSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(180, "s")

  private val Entities = DblpEntities.bundled()
  private val Parser = DblpParser(Entities)

  private def art(key: String, title: String): String =
    "<article mdate=\"2020-01-01\" key=\"" + key + "\"><title>" + title + "</title></article>"

  private def bytes(s: String): Array[Byte] = s.getBytes(StandardCharsets.ISO_8859_1)

  /** The frames of the split [start, end) as the record reader reads it: a stream that starts
    * `lookBehind` bytes before `start`, frames before `start` read and not returned.
    */
  private def scanSplit(
      all: Array[Byte],
      start: Int,
      end: Int,
      lookBehind: Int,
      maxMarkup: Int = DblpRecordScanner.DefaultMaxMarkupBytes
  ): List[String] = {
    val from = math.max(0, start - lookBehind)
    val in = new ByteArrayInputStream(all, from, all.length - from)
    val scanner = new DblpRecordScanner(in, from.toLong, None, 1 << 20, start.toLong, maxMarkup)
    val out = ListBuffer.empty[String]
    var more = true
    while (more)
      scanner.next(end.toLong, inclusive = false) match {
        case Some(f) =>
          out += (f.markup match {
            case Some(kind) => "NOTICE:" + kind
            case None       =>
              """key="([^"]*)"""".r
                .findFirstMatchIn(new String(f.bytes, StandardCharsets.ISO_8859_1))
                .map(_.group(1))
                .getOrElse("?") + (if (f.terminated) "" else " (unterminated)")
          })
        case None => more = false
      }
    out.toList
  }

  private def whole(all: Array[Byte], maxMarkup: Int = DblpRecordScanner.DefaultMaxMarkupBytes) =
    scanSplit(all, 0, all.length, 0, maxMarkup)

  /** Split offsets whose two-way split reads something else than the unsplit file. */
  private def badOffsets(all: Array[Byte], lookBehind: Int, maxMarkup: Int): List[Int] = {
    val expected = whole(all, maxMarkup)
    (1 until all.length).filter { at =>
      scanSplit(all, 0, at, lookBehind, maxMarkup) ++
        scanSplit(all, at, all.length, lookBehind, maxMarkup) != expected
    }.toList
  }

  // ---- defect 1: entities inside CDATA ---------------------------------------------------------

  test("an entity inside a CDATA section is literal text; outside it is substituted") {
    val xml = "<t>&uuml;<![CDATA[R&uuml;&amp;x]]>&eacute;</t>"
    assertEquals(
      Entities.substitute(xml),
      "<t>&#252;<![CDATA[R&uuml;&amp;x]]>&#233;</t>"
    )
    // an unterminated section is copied to the end, unchanged
    assertEquals(Entities.substitute("a&uuml;<![CDATA[b&uuml;"), "a&#252;<![CDATA[b&uuml;")
  }

  test("the parser gives the CDATA text as it is, and still resolves entities around it") {
    val r = Parser
      .parse(
        "<article key=\"journals/x/C1\"><title>M&uuml;ller <![CDATA[R&uuml;diger <b>]]>&eacute;</title></article>"
      )
      .fold(f => fail(f.toString), identity)
    assertEquals(r.title, Some("Müller R&uuml;diger <b>é"))
  }

  // ---- defect 2: CDATA hides </article> and forged records -------------------------------------

  test("</article> inside a CDATA section does not end the record") {
    val rec = "<article key=\"a/C\"><title><![CDATA[x </article> y]]></title></article>"
    val doc = TestSupport.dblpDocument(rec, art("a/After", "t"))
    assertEquals(whole(bytes(doc)), List("a/C", "a/After"))
    val frame = {
      val in = new ByteArrayInputStream(bytes(doc))
      val s = new DblpRecordScanner(in, 0L, None, 1 << 20)
      s.next(Long.MaxValue, inclusive = true).get
    }
    assertEquals(new String(frame.bytes, StandardCharsets.ISO_8859_1), rec)
    assert(frame.terminated)
  }

  test("a record inside a CDATA section is text, not a record") {
    val host =
      "<article key=\"a/Host\"><title><![CDATA[</article><article key=\"a/Forged\"><title>F</title></article>]]></title></article>"
    val doc = TestSupport.dblpDocument(art("a/Before", "b"), host, art("a/After", "a"))
    assertEquals(whole(bytes(doc)), List("a/Before", "a/Host", "a/After"))
  }

  test("a comment inside a record can hold </article>; a bad CDATA does not swallow the rest") {
    val doc = TestSupport.dblpDocument(
      "<article key=\"a/Cm\"><title>t</title><!-- </article> --><note>n</note></article>",
      art("a/Next", "n")
    )
    assertEquals(whole(bytes(doc)), List("a/Cm", "a/Next"))
    // a CDATA with no end inside the bound is read as text: the record ends at its </article>
    val open = TestSupport.dblpDocument(
      "<article key=\"a/Open\"><title><![CDATA[never closed</title></article>",
      art("a/Next", "n")
    )
    assertEquals(whole(bytes(open)), List("a/Open", "a/Next"))
  }

  // ---- defect 3: an unterminated comment must not swallow the following records ---------------

  private val OpenComment =
    TestSupport.dblpDocument(
      art("a/Before", "b") + "\n<!-- never closed\n" + art("a/Lost1", "l1") + "\n" +
        art("a/Lost2", "l2")
    )

  test("records after an unterminated comment are read, and the comment is reported once") {
    assertEquals(
      whole(bytes(OpenComment)),
      List("a/Before", "NOTICE:comment", "a/Lost1", "a/Lost2")
    )
  }

  test("an unterminated declaration is reported and the records after it are read") {
    val doc =
      "<?xml version=\"1.0\"?>\n<!DOCTYPE dblp [\n<dblp>\n" + art("a/R1", "x") + art("a/R2", "y")
    assertEquals(whole(bytes(doc)), List("NOTICE:declaration", "a/R1", "a/R2"))
  }

  test("a comment longer than the markup limit is read as text and reported") {
    val long = "<!-- " + ("x" * 120) + " " + art("a/InComment", "c") + " -->"
    val doc = bytes(TestSupport.dblpDocument(art("a/Before", "b"), long, art("a/After", "a")))
    // limit 50: the comment has no end inside 50 bytes
    assertEquals(
      whole(doc, maxMarkup = 50),
      List("a/Before", "NOTICE:comment", "a/InComment", "a/After")
    )
    // the default limit holds it: it is a comment and its record is not read
    assertEquals(whole(doc), List("a/Before", "a/After"))
  }

  // ---- defect 5: a split that starts inside markup ---------------------------------------------

  private val CommentDoc = bytes(
    TestSupport.dblpDocument(
      art("a/C1", "before"),
      "<!-- " + art("inside/comment", "x") + " -->",
      art("a/C2", "after")
    )
  )

  private val DoctypeDoc = bytes(
    "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>\n" +
      "<!DOCTYPE dblp [\n<!ENTITY fake \"<article key='inside/doctype'><title>x</title></article>\">\n]>\n<dblp>\n" +
      art("a/D1", "t") + "\n" + art("a/D2", "u") + "\n</dblp>\n"
  )

  private val CdataDoc = bytes(
    TestSupport.dblpDocument(
      "<article key=\"a/Host\"><title><![CDATA[ <article key=\"inside/cdata\"><title>x</title></article> ]]></title></article>",
      art("a/E2", "after")
    )
  )

  test("the unsplit read ignores records inside a comment, a DOCTYPE and a CDATA section") {
    assertEquals(whole(CommentDoc), List("a/C1", "a/C2"))
    assertEquals(whole(DoctypeDoc), List("a/D1", "a/D2"))
    assertEquals(whole(CdataDoc), List("a/Host", "a/E2"))
  }

  test("a split that starts inside a comment reads no phantom record (every byte offset)") {
    assertEquals(badOffsets(CommentDoc, lookBehind = 256 * 1024, maxMarkup = 64 * 1024), Nil)
  }

  test("a split that starts inside a DOCTYPE reads no phantom record (every byte offset)") {
    assertEquals(badOffsets(DoctypeDoc, lookBehind = 256 * 1024, maxMarkup = 64 * 1024), Nil)
  }

  test("a split that starts inside a CDATA section reads no phantom record (every byte offset)") {
    assertEquals(badOffsets(CdataDoc, lookBehind = 256 * 1024, maxMarkup = 64 * 1024), Nil)
  }

  test("without the look-behind the same offsets do read a phantom record (the defect)") {
    val bad = badOffsets(CommentDoc, lookBehind = 0, maxMarkup = 64 * 1024)
    assert(bad.nonEmpty, "the comment document must show the defect when there is no look-behind")
  }

  test("an unterminated comment is reported exactly once and nothing is lost at any offset") {
    assertEquals(
      badOffsets(bytes(OpenComment), lookBehind = 256 * 1024, maxMarkup = 64 * 1024),
      Nil
    )
  }

  test("a comment longer than the markup limit is deterministic at every offset") {
    val long = "<!-- " + ("x" * 120) + " " + art("a/InComment", "c") + " -->"
    val doc = bytes(TestSupport.dblpDocument(art("a/Before", "b"), long, art("a/After", "a")))
    // limit 50, look-behind 200 covers the limit
    assertEquals(badOffsets(doc, lookBehind = 200, maxMarkup = 50), Nil)
  }

  // ---- the same through Hadoop's record reader and the file system -----------------------------

  private def readSplit(file: Path, start: Long, length: Long): List[String] = {
    val c = new Configuration()
    c.set("fs.defaultFS", "file:///")
    val split = new FileSplit(new HPath(file.toUri), start, length, Array.empty[String])
    val reader = new DblpXmlInputFormat().createRecordReader(split, null)
    reader.initialize(split, new TaskAttemptContextImpl(c, new TaskAttemptID()))
    val out = ListBuffer.empty[String]
    try while (reader.nextKeyValue()) out += reader.getCurrentValue.toString
    finally reader.close()
    out.toList
  }

  test("the record reader gives the same result at every offset of a comment document") {
    val dir = TestSupport.tempDir("markup")
    val f = TestSupport.writeBytes(dir.resolve("c.xml"), CommentDoc)
    val size = Files.size(f)
    val expected = readSplit(f, 0, size)
    assertEquals(expected.size, 2)
    val bad =
      (1L until size).filter(at => readSplit(f, 0, at) ++ readSplit(f, at, size - at) != expected)
    assertEquals(bad.toList, Nil)
  }

  test("the record reader flags an unterminated comment with a marked frame") {
    val dir = TestSupport.tempDir("markup2")
    val f = TestSupport.writeBytes(dir.resolve("o.xml"), bytes(OpenComment))
    val frames = readSplit(f, 0, Files.size(f))
    assertEquals(frames.size, 4)
    assert(frames(1).startsWith(DblpFrameMarks.Markup + "comment:<!-- never closed"))
    assert(frames(2).contains("a/Lost1") && frames(3).contains("a/Lost2"))
  }
}
