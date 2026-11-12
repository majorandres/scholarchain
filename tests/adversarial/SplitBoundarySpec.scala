package org.scholarchain.tests

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.{Path => HPath}
import org.apache.hadoop.mapreduce.{InputSplit, Job, TaskAttemptID}
import org.apache.hadoop.mapreduce.lib.input.{FileInputFormat, FileSplit}
import org.apache.hadoop.mapreduce.task.TaskAttemptContextImpl
import org.scholarchain.core.WorkRecord
import org.scholarchain.hadoop.{C, DblpExtractJob}
import org.scholarchain.hadoop.dblp.{DblpFrameMarks, DblpXmlInputFormat}
import org.scholarchain.tests.AdvSupport.*
import scala.collection.mutable.ListBuffer
import scala.jdk.CollectionConverters.*

/** Requirement ADV-7 (phase-04 spec gate, wave 2): a record that straddles a split boundary is read
  * exactly once. The tests drive Hadoop's `DblpXmlInputFormat` and its record reader (the real
  * `FileInputFormat.getSplits` and the real `RecordReader`), not the scanner alone:
  *
  *   - a small file with glued records, at every byte offset as a two-way split boundary;
  *   - the same file at sampled triple boundaries and at every split size from 1 byte upward;
  *   - J01 as a real job with tiny split sizes (many mappers);
  *   - `.xml.bz2` files with many bzip2 blocks and more than one split, glued on one line.
  *
  * The expected record list is computed here from the generated text, not from the reader.
  */
class SplitBoundarySpec extends SerialSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(1800, "s")

  // ----- reading through the Hadoop input format --------------------------------------------

  private def conf(): Configuration = {
    val c = new Configuration()
    c.set("fs.defaultFS", "file:///")
    c
  }

  private def readSplit(split: FileSplit, c: Configuration): List[(Long, String)] = {
    val reader = new DblpXmlInputFormat().createRecordReader(split, null)
    val ctx = new TaskAttemptContextImpl(c, new TaskAttemptID())
    reader.initialize(split, ctx)
    val out = ListBuffer.empty[(Long, String)]
    try
      while (reader.nextKeyValue())
        out += ((reader.getCurrentKey.get, reader.getCurrentValue.toString))
    finally reader.close()
    out.toList
  }

  private def range(file: Path, start: Long, length: Long, c: Configuration): List[(Long, String)] =
    readSplit(new FileSplit(new HPath(file.toUri), start, length, Array.empty[String]), c)

  private val KeyRe = "key=\"([^\"]*)\"".r
  private def keyOf(frame: String): String = KeyRe.findFirstMatchIn(frame).get.group(1)

  /** The splits Hadoop itself computes for `file` with at most `maxSize` bytes per split. */
  private def hadoopSplits(file: Path, maxSize: Long): List[FileSplit] = {
    val c = conf()
    c.setLong("mapreduce.input.fileinputformat.split.maxsize", maxSize)
    val job = Job.getInstance(c)
    FileInputFormat.addInputPath(job, new HPath(file.toUri))
    new DblpXmlInputFormat().getSplits(job).asScala.toList.map(s => s.asInstanceOf[FileSplit])
  }

  private def keysViaSplits(file: Path, maxSize: Long): (List[String], Int) = {
    val splits = hadoopSplits(file, maxSize)
    (splits.flatMap(s => readSplit(s, conf())).map(r => keyOf(r._2)), splits.size)
  }

  // ----- the small file ----------------------------------------------------------------------

  private def r(tpe: String, key: String, body: String = ""): String =
    "<" + tpe + " mdate=\"2024-01-01\" key=\"" + key + "\">" + body + "</" + tpe + ">"
  private def t(s: String): String = "<title>" + s + "</title>"

  /** (key, text) in file order. Record texts are glued or on their own lines as written below. */
  private val smallRecords: List[(String, String)] = List(
    "conf/sp/G1" -> r("inproceedings", "conf/sp/G1", "<author>G One</author>" + t("Glued 1")),
    "conf/sp/G2" -> r("inproceedings", "conf/sp/G2", "<author>G Two</author>" + t("Glued 2")),
    "conf/sp/G3" -> r("incollection", "conf/sp/G3", t("Glued 3")),
    "journals/sp/Gt" -> ("<article mdate=\"2024-01-01\" key=\"journals/sp/Gt\" note=\"a>b\">" + t(
      "Gt attr"
    ) + "</article>"),
    "homepages/sp/Self" -> "<www mdate=\"2024-01-01\" key=\"homepages/sp/Self\"/>",
    "journals/sp/Latin" -> r(
      "article",
      "journals/sp/Latin",
      "<author>Müller Ångström</author>" + t("Latin-1 éè")
    ),
    "conf/sp/Proc" -> r(
      "proceedings",
      "conf/sp/Proc",
      t("Proceedings") + "<booktitle>Book Club</booktitle>"
    ),
    "books/sp/Book" -> r(
      "book",
      "books/sp/Book",
      t("A book") + "<booktitle>Not a book tag</booktitle>"
    ),
    "journals/sp/Unt" -> "<article mdate=\"2024-01-01\" key=\"journals/sp/Unt\"><title>never closed",
    "conf/sp/AfterUnt" -> r("inproceedings", "conf/sp/AfterUnt", t("After the unterminated one")),
    "phd/sp/Last" -> r("phdthesis", "phd/sp/Last", "<author>L Last</author>" + t("Last record"))
  )

  private val smallDoc: String = {
    val body = new StringBuilder
    body.append(smallRecords(0)._2).append(smallRecords(1)._2).append(smallRecords(2)._2) // glued
    body.append("\n<!-- a plain comment between records, no markup in it -->\n")
    body.append(smallRecords(3)._2).append('\n')
    body.append(smallRecords(4)._2).append(smallRecords(5)._2).append('\n') // glued
    body.append(smallRecords(6)._2).append(smallRecords(7)._2).append('\n') // glued
    body.append(smallRecords(8)._2).append('\n') // unterminated: the next start tag ends it
    body.append(smallRecords(9)._2).append(smallRecords(10)._2).append('\n') // glued
    "<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>\n" +
      "<!DOCTYPE dblp SYSTEM \"dblp-2023-06-28.dtd\" [ <!-- note --> ]>\n<dblp>\n" + body + "</dblp>\n"
  }

  private val expectedKeys: List[String] = smallRecords.map(_._1)

  /** What a wrong read lost and what it read twice. */
  private def diffKeys(got: List[String]): String =
    "missing=" + expectedKeys.filterNot(got.contains) + " twice=" +
      got.groupBy(identity).collect { case (k, v) if v.size > 1 => k }.toList.sorted +
      " other=" + got.filterNot(expectedKeys.contains)

  private lazy val smallFile: Path = {
    val dir = tempDir("split-small")
    writeLatin1(dir.resolve("small.xml"), smallDoc)
  }
  private lazy val size: Long = Files.size(smallFile)

  test("ADV-7.00 the unsplit read finds each of the 11 frames once (independent expectation)") {
    val recs = range(smallFile, 0, size, conf())
    assertEquals(recs.map(r => keyOf(r._2)), expectedKeys)
    assert(recs(8)._2.startsWith(DblpFrameMarks.Unterminated), "the unterminated frame is flagged")
    // the offsets are strictly increasing: no frame is read twice
    assertEquals(recs.map(_._1), recs.map(_._1).sorted.distinct)
  }

  test(
    "ADV-7.10 a split that starts inside a comment does not read the record-like text in it as a record"
  ) {
    val dir = tempDir("split-comment")
    val doc = dblpDocument(
      r("article", "journals/sp/C1", t("before")),
      "<!-- <article mdate=\"2024-01-01\" key=\"inside/comment\"><title>x</title></article> -->",
      r("article", "journals/sp/C2", t("after"))
    )
    val f = writeLatin1(dir.resolve("c.xml"), doc)
    val total = Files.size(f)
    val whole = range(f, 0, total, conf()).map(x => keyOf(x._2))
    assertEquals(
      whole,
      List("journals/sp/C1", "journals/sp/C2"),
      "the unsplit read ignores the comment"
    )
    val phantom = (1L until total).filter { at =>
      val got = (range(f, 0, at, conf()) ++ range(f, at, total - at, conf())).map(x => keyOf(x._2))
      got != whole
    }
    assertEquals(phantom.toList, Nil, "split offsets that read a record out of the comment")
  }

  test("ADV-7.01 every byte offset as a two-way split boundary: each record exactly once") {
    val expected = range(smallFile, 0, size, conf())
    val failures = ListBuffer.empty[(Long, String)]
    var at = 1L
    while (at < size) {
      val got = range(smallFile, 0, at, conf()) ++ range(smallFile, at, size - at, conf())
      if (got != expected) failures += ((at, diffKeys(got.map(r => keyOf(r._2)))))
      at += 1
    }
    assertEquals(failures.toList, Nil, "boundary offsets that changed the result (of " + size + ")")
  }

  test(
    "ADV-7.02 the split with the start tag owns the record: a boundary inside a record loses nothing"
  ) {
    // choose boundaries inside the text of every record frame, at its tag name, attribute, and end
    val text = new String(Files.readAllBytes(smallFile), StandardCharsets.ISO_8859_1)
    val expected = range(smallFile, 0, size, conf())
    smallRecords.foreach { case (key, rec) =>
      val s = text.indexOf(rec)
      List(1, 2, 5, rec.length / 2, rec.length - 2, rec.length - 1).filter(_ > 0).foreach { d =>
        val at = (s + d).toLong
        val first = range(smallFile, 0, at, conf())
        val second = range(smallFile, at, size - at, conf())
        assertEquals(first ++ second, expected, key + " split at +" + d)
        assert(!second.exists(f => keyOf(f._2) == key), key + " was read by both splits at +" + d)
      }
    }
  }

  test("ADV-7.03 sampled three-way boundaries: each record exactly once") {
    val expected = range(smallFile, 0, size, conf())
    var bad = List.empty[(Long, Long)]
    var a = 1L
    while (a < size) {
      var b = a + 1
      while (b < size) {
        val got = range(smallFile, 0, a, conf()) ++ range(smallFile, a, b - a, conf()) ++
          range(smallFile, b, size - b, conf())
        if (got != expected) bad ::= ((a, b))
        b += 23
      }
      a += 19
    }
    assertEquals(bad.reverse, Nil)
  }

  test("ADV-7.04 Hadoop's own getSplits at every split size from 1 to 200 bytes: exactly once") {
    val failures = ListBuffer.empty[(Long, Int, String)]
    (1L to 200L).foreach { k =>
      val (keys, n) = keysViaSplits(smallFile, k)
      if (keys != expectedKeys) failures += ((k, n, diffKeys(keys)))
    }
    assertEquals(failures.toList, Nil)
  }

  test("ADV-7.05 getSplits with larger sizes, up to the whole file, exactly once") {
    val failures = ListBuffer.empty[(Long, String)]
    (201L to size + 50 by 13).foreach { k =>
      val keys = keysViaSplits(smallFile, k)._1
      if (keys != expectedKeys) failures += ((k, diffKeys(keys)))
    }
    assertEquals(failures.toList, Nil)
  }

  test("ADV-7.06 J01 as a real job with tiny splits (many mappers) equals the single-split job") {
    def go(label: String, maxSize: Long) = {
      val dir = tempDir("split-job-" + label)
      val f = writeLatin1(dir.resolve("in").resolve("small.xml"), smallDoc)
      val c = localConf(dir)
      c.setLong("mapreduce.input.fileinputformat.split.maxsize", maxSize)
      (
        ok(DblpExtractJob.run(c, params(dir, "split-job"), List(f.toString))),
        params(dir, "split-job").runId
      )
    }
    val (whole, runWhole) = go("whole", 1L << 30)
    val results = List(53L, 97L, 211L, 509L).map(k => k -> go("k" + k, k))
    assertEquals(whole.counter(C.InputRecords), smallRecords.size.toLong)
    results.foreach { case (k, (res, rid)) =>
      assertEquals(res.counter(C.InputRecords), smallRecords.size.toLong, "split size " + k)
      assertEquals(
        res.counters.filterNot(_._1.contains("@")),
        whole.counters.filterNot(_._1.contains("@")),
        "counters, split size " + k
      )
      List("works", "author-mentions", "venues", "source-record-details").foreach { d =>
        assertEquals(masked(res, rid, d), masked(whole, runWhole, d), d + ", split size " + k)
      }
      assertEquals(dirs(res), dirs(whole))
    }
    // the self-closing www has no name, the last unterminated article has no end tag
    assertEquals(rejectReasons(whole), List("missing_name", "unterminated_record"))
    assertEquals(read[WorkRecord](whole, "works").size, 9) // 11 frames minus those two
  }

  // ----- bzip2: splittable, many blocks ------------------------------------------------------

  private def bz2File(dir: Path, name: String, n: Int, newlines: Boolean, seed: Long): Path = {
    val rnd = new java.util.Random(seed)
    val sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>\n<dblp>")
    (1 to n).foreach { i =>
      val noise = (1 to 24).map(_ => Integer.toHexString(rnd.nextInt(1 << 20))).mkString
      sb.append(
        "<inproceedings mdate=\"2024-01-01\" key=\"conf/bz/R" + i + "\"><author>Author " + i +
          "</author><title>" + noise + "</title><year>2020</year></inproceedings>"
      )
      if (newlines) sb.append('\n')
    }
    sb.append("</dblp>\n")
    val raw = sb.toString.getBytes(StandardCharsets.ISO_8859_1)
    val p = dir.resolve(name)
    Files.createDirectories(p.getParent)
    val os = new org.apache.hadoop.io.compress.bzip2.CBZip2OutputStream(Files.newOutputStream(p), 1)
    os.write(raw)
    os.close()
    p
  }

  private def bzCases(label: String, newlines: Boolean): Unit = {
    val n = 2500
    lazy val dir = tempDir("bz-" + label.replace(' ', '-'))
    lazy val file = bz2File(dir, "in/a.xml.bz2", n, newlines, 441L)
    val expected = (1 to n).map("conf/bz/R" + _).toList

    test(
      "ADV-7.07 bzip2 (" + label + "): Hadoop splits of many sizes read each record exactly once"
    ) {
      val total = Files.size(file)
      val rnd = new java.util.Random(7)
      val sizes =
        List(total / 2 + 1, total / 3 + 1, total / 5 + 1, total / 7 + 1, 4096L, 7777L, 10001L) ++
          (1 to 25).map(_ => 1500L + rnd.nextInt((total / 2).toInt))
      var multi = 0
      sizes.foreach { k =>
        val (keys, splitCount) = keysViaSplits(file, k)
        if (splitCount > 1) multi += 1
        assertEquals(
          keys.size,
          expected.size,
          "record count, split size " + k + " (" + splitCount + " splits)"
        )
        assertEquals(keys, expected, "split size " + k)
      }
      assert(multi > 20, "most sizes must give more than one split, got " + multi)
    }

    test("ADV-7.08 bzip2 (" + label + "): two-way boundaries at sampled compressed offsets") {
      val total = Files.size(file)
      val whole = range(file, 0, total, conf()).map(r => keyOf(r._2))
      assertEquals(whole, expected)
      val rnd = new java.util.Random(11)
      (1 to 40).foreach { _ =>
        val at = 1L + rnd.nextInt((total - 1).toInt)
        val got =
          (range(file, 0, at, conf()) ++ range(file, at, total - at, conf())).map(r => keyOf(r._2))
        assertEquals(got, expected, "boundary at compressed byte " + at)
      }
    }

    test("ADV-7.09 bzip2 (" + label + "): J01 with several splits emits every work once") {
      val dirJob = tempDir("bz-job-" + label.replace(' ', '-'))
      val c = localConf(dirJob)
      c.setLong("mapreduce.input.fileinputformat.split.maxsize", Files.size(file) / 5 + 1)
      val res = ok(DblpExtractJob.run(c, params(dirJob, "bz-job-" + label), List(file.toString)))
      assertEquals(res.counter(C.InputRecords), n.toLong)
      assertEquals(res.counter(C.WorksEmitted), n.toLong)
      assertEquals(res.counter(C.DuplicateRecords), 0L)
      assertEquals(rejectReasons(res), Nil)
      assertEquals(
        read[WorkRecord](res, "works").map(_.workId).sorted,
        expected.map("dblp:" + _).sorted
      )
    }
  }

  bzCases("glued on one line", newlines = false)
  bzCases("one record per line", newlines = true)
}
