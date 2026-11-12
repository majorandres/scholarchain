package org.scholarchain.hadoop

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import org.scholarchain.core.{AuthorMention, Wire, WorkRecord}
import org.scholarchain.hadoop.dblp.DblpInputKeys

/** J01 with several map tasks over split input: plain, bzip2 (splittable) and gzip, a raw
  * ISO-8859-1 byte, an oversize record and an unterminated record.
  */
class DblpInputJobSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(600, "s")

  private def run(
      input: java.nio.file.Path,
      name: String,
      configure: org.apache.hadoop.conf.Configuration => Unit = _ => ()
  ) = {
    val dir = TestSupport.tempDir(name)
    val params = TestSupport.params(dir.resolve("out"), name)
    val conf = TestSupport.localConf(dir)
    configure(conf)
    (DblpExtractJob.run(conf, params, List(input.toString)), params)
  }

  private def keys(r: JobResult): List[String] =
    TestSupport
      .lines(r.outputPath, "works")
      .map(l => Wire.read[WorkRecord](l).fold(e => fail(e.toString), identity).workId)
      .sorted

  private def manyRecords(n: Int): String =
    TestSupport.dblpDocument(
      (1 to n).map { i =>
        s"<inproceedings mdate=\"2020-01-01\" key=\"conf/x/R$i\"><author>Name $i</author>" +
          s"<author>Other $i</author><title>Title $i ${"lorem ipsum " * 8}</title><year>2020</year>" +
          s"<booktitle>X</booktitle></inproceedings>"
      }*
    )

  test("a plain file is split into several map tasks and every record is read once") {
    val dir = TestSupport.tempDir("split-plain")
    val f = TestSupport.write(dir.resolve("a.xml"), manyRecords(300))
    val (single, _) = run(f, "single")
    val (split, _) =
      run(f, "split", _.setLong("mapreduce.input.fileinputformat.split.maxsize", 4096))
    assert(single.success && split.success, split.diagnostics)
    assert(Files.size(f) / 4096 >= 10) // at least 10 splits
    assertEquals(split.counter(C.InputRecords), 300L)
    assertEquals(keys(split), keys(single))
    assertEquals(keys(split).size, 300)
  }

  test("the real sample read in many small splits gives the same output as one split") {
    val f = TestSupport.sample(TestSupport.DblpRealSample)
    val (single, ps) = run(f, "real-single")
    val (split, pp) =
      run(f, "real-split", _.setLong("mapreduce.input.fileinputformat.split.maxsize", 700))
    assert(single.success && split.success, split.diagnostics)
    assertEquals(split.counter(C.InputRecords), 25L)
    for (dir <- List("works", "author-mentions", "researchers"))
      assertEquals(
        TestSupport.lines(split.outputPath, dir).map(_.replace(pp.runId, "RUN")).sorted,
        TestSupport.lines(single.outputPath, dir).map(_.replace(ps.runId, "RUN")).sorted,
        dir
      )
  }

  test("a bzip2 file is split by block and every record is read once") {
    val dir = TestSupport.tempDir("split-bz2")
    val bz = dir.resolve("a.xml.bz2")
    val os =
      new org.apache.hadoop.io.compress.bzip2.CBZip2OutputStream(Files.newOutputStream(bz), 1)
    os.write(manyRecords(3000).getBytes(StandardCharsets.ISO_8859_1))
    os.close()
    val size = Files.size(bz)
    val (r, _) =
      run(bz, "bz2", _.setLong("mapreduce.input.fileinputformat.split.maxsize", size / 4 + 1))
    assert(r.success, r.diagnostics)
    assertEquals(r.counter(C.InputRecords), 3000L)
    assertEquals(r.counter(C.WorksEmitted), 3000L)
    assertEquals(keys(r).distinct.size, 3000)
    assertEquals(r.counter(C.DuplicateRecords), 0L)
  }

  test("a gzip file is read as one split") {
    val dir = TestSupport.tempDir("gz")
    val gz = dir.resolve("a.xml.gz")
    val out = new java.util.zip.GZIPOutputStream(Files.newOutputStream(gz))
    out.write(Files.readAllBytes(TestSupport.sample(TestSupport.DblpRealSample)))
    out.close()
    val (r, _) = run(gz, "gz", _.setLong("mapreduce.input.fileinputformat.split.maxsize", 100))
    assert(r.success, r.diagnostics)
    assertEquals(r.counter(C.InputRecords), 25L)
    assertEquals(r.counter(C.AcceptedRecords), 25L)
  }

  test("a raw ISO-8859-1 byte in the input is decoded as that character") {
    val dir = TestSupport.tempDir("latin1")
    val xml = TestSupport.dblpDocument(
      "<article mdate=\"2020-01-01\" key=\"journals/x/L1\"><author>Gerhard Müller</author><title>Straße</title><year>2020</year></article>"
    )
    val f = TestSupport.write(dir.resolve("a.xml"), xml) // written as ISO-8859-1: byte 0xFC
    assert(Files.readAllBytes(f).exists(_ == 0xfc.toByte))
    val (r, _) = run(f, "latin1")
    val w = TestSupport.lines(r.outputPath, "works").map(upickle.default.read[WorkRecord](_)).head
    assertEquals(w.title, "Straße")
    val m = TestSupport
      .lines(r.outputPath, "author-mentions")
      .map(upickle.default.read[AuthorMention](_))
      .head
    assertEquals(m.rawName, "Gerhard Müller")
  }

  test(
    "an oversize record and an unterminated record are rejected with reasons, the rest is read"
  ) {
    val dir = TestSupport.tempDir("oversize-job")
    val big =
      "<article mdate=\"2020-01-01\" key=\"journals/x/BIG\"><title>" + ("x" * 3000) + "</title></article>"
    val open = "<article mdate=\"2020-01-01\" key=\"journals/x/OPEN\"><title>never closed"
    val good = "<article mdate=\"2020-01-01\" key=\"journals/x/OK\"><title>fine</title></article>"
    val f = TestSupport.write(dir.resolve("a.xml"), TestSupport.dblpDocument(big, open, good))
    val (r, _) = run(f, "oversize-job", _.setInt(DblpInputKeys.MaxRecordBytes, 500))
    assert(r.success, r.diagnostics)
    assertEquals(r.counter(C.InputRecords), 3L)
    assertEquals(r.counter(C.AcceptedRecords), 1L)
    assertEquals(r.counter(C.RejectedRecords), 2L)
    assertEquals(r.counter(C.OversizeRecordBytes), 1L)
    assertEquals(
      TestSupport.rejectReasons(r.outputPath),
      List("oversize_record", "unterminated_record")
    )
    val rej = TestSupport
      .lines(r.outputPath, "rejects/oversize_record")
      .map(upickle.default.read[RejectRecord](_))
    assertEquals(rej.map(_.sourceRecordId), List(Some("journals/x/BIG")))
    assert(rej.head.excerpt.length <= Rejector.ExcerptChars + 3)
    assertEquals(
      TestSupport
        .lines(r.outputPath, "rejects/unterminated_record")
        .map(upickle.default.read[RejectRecord](_))
        .map(_.sourceRecordId),
      List(Some("journals/x/OPEN"))
    )
    assertEquals(keys(r), List("dblp:journals/x/OK"))
  }

  test("a record type outside the configured list is rejected as unsupported, not dropped") {
    val dir = TestSupport.tempDir("types-job")
    val f = TestSupport.write(
      dir.resolve("a.xml"),
      TestSupport.dblpDocument(
        "<article mdate=\"2020-01-01\" key=\"journals/x/A\"><title>a</title></article>",
        "<book mdate=\"2020-01-01\" key=\"books/x/B\"><title>b</title></book>"
      )
    )
    val dir2 = TestSupport.tempDir("types-job-out")
    val params = TestSupport.params(dir2.resolve("out"), "types")
    val r = DblpExtractJob.run(
      TestSupport.localConf(dir2),
      params,
      List(f.toString),
      None,
      Some(List("article"))
    )
    assert(r.success, r.diagnostics)
    assertEquals(r.counter(C.AcceptedRecords), 1L)
    assertEquals(TestSupport.rejectReasons(r.outputPath), List("unsupported_record_type"))
  }

  test("the DTD can be supplied as a file instead of the bundled resource") {
    val dir = TestSupport.tempDir("dtd-file")
    val dtd = TestSupport.write(dir.resolve("my.dtd"), "<!ENTITY zzz \"&#233;\">\n")
    val f = TestSupport.write(
      dir.resolve("a.xml"),
      TestSupport.dblpDocument(
        "<article mdate=\"2020-01-01\" key=\"journals/x/A\"><title>caf&zzz;</title></article>"
      )
    )
    val params = TestSupport.params(dir.resolve("out"), "dtdfile")
    val r =
      DblpExtractJob.run(TestSupport.localConf(dir), params, List(f.toString), Some(dtd.toString))
    assert(r.success, r.diagnostics)
    val w = TestSupport.lines(r.outputPath, "works").map(upickle.default.read[WorkRecord](_)).head
    assertEquals(w.title, "café")
  }
}
