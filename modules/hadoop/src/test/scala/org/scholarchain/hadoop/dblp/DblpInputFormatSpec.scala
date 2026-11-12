package org.scholarchain.hadoop.dblp

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.{Path => HPath}
import org.apache.hadoop.mapreduce.TaskAttemptID
import org.apache.hadoop.mapreduce.lib.input.FileSplit
import org.apache.hadoop.mapreduce.task.TaskAttemptContextImpl
import org.scholarchain.hadoop.TestSupport
import scala.collection.mutable.ListBuffer

/** Record boundaries (H2): records are found by tag, never split, and every record is read exactly
  * once for every possible split point.
  */
class DblpInputFormatSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(180, "s")

  private def conf(): Configuration = {
    val c = new Configuration()
    c.set("fs.defaultFS", "file:///")
    c
  }

  /** Reads the records of one split [start, start+length) of `file`. */
  private def readSplit(file: Path, start: Long, length: Long, c: Configuration): List[String] = {
    val split = new FileSplit(new HPath(file.toUri), start, length, Array.empty[String])
    val reader = new DblpXmlInputFormat().createRecordReader(split, null)
    val ctx = new TaskAttemptContextImpl(c, new TaskAttemptID())
    reader.initialize(split, ctx)
    val out = ListBuffer.empty[String]
    try while (reader.nextKeyValue()) out += reader.getCurrentValue.toString
    finally reader.close()
    out.toList
  }

  private def whole(file: Path): List[String] = readSplit(file, 0, Files.size(file), conf())

  private def twoSplits(file: Path, at: Long): List[String] = {
    val size = Files.size(file)
    readSplit(file, 0, at, conf()) ++ readSplit(file, at, size - at, conf())
  }

  private def doc(records: String*): String = TestSupport.dblpDocument(records*)

  private val Art = "<article mdate=\"2020-01-01\" key=\"journals/x/A1\"><title>A</title></article>"

  test("records glued on one line are all found (closing tag followed by the next start tag)") {
    val dir = TestSupport.tempDir("glued")
    val f = TestSupport.write(
      dir.resolve("a.xml"),
      doc(
        "<incollection mdate=\"2020-01-01\" key=\"books/x/A\"><title>A</title></incollection>" +
          "<incollection mdate=\"2020-01-02\" key=\"books/x/B\"><title>B</title></incollection>" +
          "<article mdate=\"2020-01-03\" key=\"journals/x/C\"><title>C</title></article>"
      )
    )
    val recs = whole(f)
    assertEquals(recs.size, 3)
    assert(recs(0).startsWith("<incollection") && recs(0).endsWith("</incollection>"))
    assert(recs(0).contains("books/x/A") && !recs(0).contains("books/x/B"))
    assert(recs(1).contains("books/x/B"))
    assert(recs(2).startsWith("<article") && recs(2).endsWith("</article>"))
  }

  test("all ten DTD record types are recognised, with and without attributes") {
    val dir = TestSupport.tempDir("types")
    val body = DblpRecordTypes.All.zipWithIndex
      .map { case (t, i) => s"<$t mdate=\"2020-01-01\" key=\"k/x/$i\"><title>t$i</title></$t>" }
      .mkString("\n")
    val f = TestSupport.write(dir.resolve("a.xml"), doc(body))
    val recs = whole(f)
    assertEquals(recs.size, 10)
    DblpRecordTypes.All.zip(recs).foreach { case (t, r) => assert(r.startsWith("<" + t + " ")) }
  }

  test("a tag name that merely starts like a record type is not a record (booktitle, bookmark)") {
    val dir = TestSupport.tempDir("prefix")
    val f = TestSupport.write(
      dir.resolve("a.xml"),
      doc("<booktitle>x</booktitle><bookmark>y</bookmark>", Art, "<datax>z</datax>")
    )
    val recs = whole(f)
    assertEquals(recs.size, 1)
    assert(recs.head.contains("journals/x/A1"))
  }

  test("a self-closing record, an attribute value holding '>' and a comment are handled") {
    val dir = TestSupport.tempDir("misc")
    val f = TestSupport.write(
      dir.resolve("a.xml"),
      doc(
        "<!-- <article key=\"inside/comment\"></article> -->",
        "<www mdate=\"2020-01-01\" key=\"homepages/x/y\"/>",
        "<data mdate=\"2020-01-01\" key=\"data/x/1\"><title>d</title><rel type=\"a\" uri=\"u>v\"></rel></data>"
      )
    )
    val recs = whole(f)
    assertEquals(recs.size, 2)
    assert(recs(0).endsWith("/>"))
    assert(recs(1).contains("uri=\"u>v\"") && recs(1).endsWith("</data>"))
  }

  test("an unterminated record is reported as unterminated and the next record is still read") {
    val dir = TestSupport.tempDir("unterminated")
    val f = TestSupport.write(
      dir.resolve("a.xml"),
      doc("<article mdate=\"2020-01-01\" key=\"journals/x/BAD\"><title>no end", Art)
    )
    val recs = whole(f)
    assertEquals(recs.size, 2)
    assert(recs(0).startsWith(DblpFrameMarks.Unterminated))
    assert(recs(0).contains("journals/x/BAD"))
    assert(recs(1).contains("journals/x/A1") && recs(1).endsWith("</article>"))
  }

  test("a record longer than the limit is flagged, not buffered, and the stream stays in sync") {
    val dir = TestSupport.tempDir("oversize")
    val big = "<article mdate=\"2020-01-01\" key=\"journals/x/BIG\"><title>" + ("x" * 5000) +
      "</title></article>"
    val f = TestSupport.write(dir.resolve("a.xml"), doc(big, Art))
    val c = conf()
    c.setInt(DblpInputKeys.MaxRecordBytes, 1000)
    val recs = readSplit(f, 0, Files.size(f), c)
    assertEquals(recs.size, 2)
    assert(recs(0).startsWith(DblpFrameMarks.Oversize + big.length + ":"))
    assert(recs(0).length < 1200)
    assert(recs(1).contains("journals/x/A1"))
  }

  test("a record that straddles a split boundary is read once, whole, by the split that owns it") {
    val dir = TestSupport.tempDir("straddle")
    val a =
      "<article mdate=\"2020-01-01\" key=\"journals/x/A\"><title>" + ("a" * 100) + "</title></article>"
    val b =
      "<article mdate=\"2020-01-01\" key=\"journals/x/B\"><title>" + ("b" * 100) + "</title></article>"
    val f = TestSupport.write(dir.resolve("a.xml"), doc(a, b))
    val text = TestSupport.read(f)
    val mid = text.indexOf("journals/x/B") + 20 // inside record B
    val first = readSplit(f, 0, mid, conf())
    val second = readSplit(f, mid, Files.size(f) - mid, conf())
    assertEquals(first.size, 2) // A, and B whose start tag lies before the boundary
    assert(first(1).contains("journals/x/B") && first(1).endsWith("</article>"))
    assertEquals(second, Nil)
  }

  /** The records of the split [start, end) of `bytes`, found by the same scanner and ownership rule
    * as the record reader, without the file system, so that every offset can be tried quickly.
    */
  private def scanSplit(bytes: Array[Byte], start: Int, end: Int): List[String] = {
    val in = new java.io.ByteArrayInputStream(bytes, start, bytes.length - start)
    val scanner = new DblpRecordScanner(in, start.toLong, None, 1 << 20)
    val out = ListBuffer.empty[String]
    var more = true
    while (more)
      scanner.next(end.toLong, inclusive = false) match {
        case Some(f) => out += new String(f.bytes, StandardCharsets.ISO_8859_1)
        case None    => more = false
      }
    out.toList
  }

  /** Every split point of the file, in memory (scanner and ownership rule), plus a sample of split
    * points through the Hadoop record reader and the file system.
    */
  private def everyOffset(file: Path, label: String): Unit = {
    val bytes = Files.readAllBytes(file)
    val expected = whole(file)
    assert(expected.nonEmpty, label)
    assertEquals(scanSplit(bytes, 0, bytes.length), expected, label + ": whole file")
    var failures = List.empty[Int]
    var at = 1
    while (at < bytes.length) {
      if (scanSplit(bytes, 0, at) ++ scanSplit(bytes, at, bytes.length) != expected)
        failures ::= at
      at += 1
    }
    assertEquals(failures.reverse, Nil, label + ": split offsets with a wrong result")
    var through = 1L
    while (through < bytes.length) {
      assertEquals(twoSplits(file, through), expected, label + ": Hadoop split at " + through)
      through += 331
    }
  }

  test("every split offset of the real DBLP sample reads each record exactly once") {
    val f = TestSupport.sample(TestSupport.DblpRealSample)
    assertEquals(whole(f).size, 25)
    everyOffset(f, "real sample")
  }

  test("every split offset of the synthetic DBLP sample reads each record exactly once") {
    val f = TestSupport.sample(TestSupport.DblpSyntheticSample)
    assertEquals(whole(f).size, 11)
    everyOffset(f, "synthetic sample")
  }

  test("every split offset of a file with glued records reads each record exactly once") {
    val dir = TestSupport.tempDir("glued-offsets")
    val glued = (1 to 6)
      .map(i =>
        s"<inproceedings mdate=\"2020-01-01\" key=\"conf/x/R$i\"><title>t$i</title></inproceedings>"
      )
      .mkString
    val f = TestSupport.write(
      dir.resolve("a.xml"),
      doc(glued, "<www mdate=\"2020-01-01\" key=\"homepages/a/b\"/>")
    )
    assertEquals(whole(f).size, 7)
    everyOffset(f, "glued")
  }

  test("three or more splits also read each record exactly once") {
    val f = TestSupport.sample(TestSupport.DblpRealSample)
    val expected = whole(f)
    val size = Files.size(f)
    for (n <- List(3, 5, 8, 17)) {
      val step = size / n + 1
      val got = (0L until size by step).toList.flatMap { s =>
        readSplit(f, s, math.min(step, size - s), conf())
      }
      assertEquals(got, expected, "splits of " + step + " bytes")
    }
  }

  test("gzip input is read as one split") {
    val dir = TestSupport.tempDir("gzip")
    val raw = Files.readAllBytes(TestSupport.sample(TestSupport.DblpRealSample))
    val gz = dir.resolve("a.xml.gz")
    val out = new java.util.zip.GZIPOutputStream(Files.newOutputStream(gz))
    out.write(raw)
    out.close()
    val format = new DblpXmlInputFormat()
    val ctx = org.apache.hadoop.mapreduce.Job.getInstance(conf())
    assert(!format.isSplitable(ctx, new HPath(gz.toUri)))
    val recs = readSplit(gz, 0, Files.size(gz), conf())
    assertEquals(recs.size, 25)
  }

  test("bzip2 input is splittable and every split offset reads each record exactly once") {
    val dir = TestSupport.tempDir("bz2")
    // Many records so the file has several bzip2 blocks (100 KB blocks).
    val sb = new StringBuilder
    (1 to 4000).foreach { i =>
      sb.append(
        s"<inproceedings mdate=\"2020-01-01\" key=\"conf/x/R$i\"><author>Name $i</author>" +
          s"<title>Title number $i ${"lorem ipsum " * 8}</title><year>2020</year></inproceedings>\n"
      )
    }
    val raw = doc(sb.toString).getBytes(StandardCharsets.ISO_8859_1)
    val bz = dir.resolve("a.xml.bz2")
    val os = new org.apache.hadoop.io.compress.bzip2.CBZip2OutputStream(
      Files.newOutputStream(bz),
      1
    )
    os.write(raw)
    os.close()
    val format = new DblpXmlInputFormat()
    val ctx = org.apache.hadoop.mapreduce.Job.getInstance(conf())
    assert(format.isSplitable(ctx, new HPath(bz.toUri)))
    val size = Files.size(bz)
    val expected = readSplit(bz, 0, size, conf())
    assertEquals(expected.size, 4000)
    for (step <- List(size / 2 + 1, size / 3 + 1, size / 5 + 1, size / 7 + 1, 30000L, 7777L)) {
      val got = (0L until size by step).toList.flatMap { s =>
        readSplit(bz, s, math.min(step, size - s), conf())
      }
      assertEquals(got.size, expected.size, "split size " + step)
      assertEquals(got, expected, "split size " + step)
    }
  }
}
