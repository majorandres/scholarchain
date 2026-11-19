package org.scholarchain.hadoop

import java.nio.file.Path
import org.scholarchain.core.{Wire, WorkRecord}

/** J01 as a real MapReduce job on the defects of the wave-2 test report: CDATA, an unterminated
  * comment, the year counter, a split that starts inside a comment, and the dependence of a
  * conflict on the run ID. Each test fails on the code before the fix.
  */
class DblpDefectJobSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(600, "s")

  private def art(key: String, title: String, extra: String = "", mdate: String = "2020-01-01") =
    "<article mdate=\"" + mdate + "\" key=\"" + key + "\">" + extra + "<title>" + title +
      "</title></article>"

  private def run(
      docs: List[String],
      attempt: Int = 1,
      configure: org.apache.hadoop.conf.Configuration => Unit = _ => ()
  ): (JobResult, JobParams, Path) = {
    val dir = TestSupport.tempDir("defect")
    val files = docs.zipWithIndex.map { case (d, i) =>
      TestSupport.write(dir.resolve("in").resolve("f" + i + ".xml"), d).toString
    }
    val params = TestSupport.params(dir.resolve("out"), "defect", attempt)
    val conf = TestSupport.localConf(dir)
    configure(conf)
    val r = DblpExtractJob.run(conf, params, files)
    assert(r.success, r.diagnostics)
    (r, params, dir)
  }

  private def titles(r: JobResult): List[String] =
    TestSupport
      .lines(r.outputPath, "works")
      .map(l => Wire.read[WorkRecord](l).fold(e => fail(e.toString), identity))
      .map(_.title)
      .sorted

  test("CDATA: an entity inside it stays literal, </article> inside it does not end the record") {
    val doc = TestSupport.dblpDocument(
      art("a/Ent", "<![CDATA[R&uuml;diger]]> &uuml;"),
      art("a/End", "<![CDATA[x </article> y]]>"),
      "<article mdate=\"2020-01-01\" key=\"a/Host\"><title><![CDATA[</article><article mdate=\"2020-01-01\" key=\"a/Forged\"><title>Forged</title></article>]]></title></article>"
    )
    val (r, _, _) = run(List(doc))
    assertEquals(r.counter(C.RejectedRecords), 0L)
    val works = TestSupport.lines(r.outputPath, "works")
    assertEquals(works.size, 3)
    assert(!works.exists(_.contains("\"dblp:a/Forged\"")), "a record forged inside a CDATA section")
    assertEquals(
      titles(r),
      List(
        "</article><article mdate=\"2020-01-01\" key=\"a/Forged\"><title>Forged</title></article>",
        "R&uuml;diger ü",
        "x </article> y"
      ).sorted
    )
  }

  test("an unterminated comment: the records after it are read and the loss risk is a reject") {
    val doc = TestSupport.dblpDocument(
      art("a/Before", "Before") + "\n<!-- never closed\n" + art("a/Lost1", "Lost1") + "\n" +
        art("a/Lost2", "Lost2")
    )
    val (r, _, _) = run(List(doc))
    assertEquals(titles(r), List("Before", "Lost1", "Lost2"))
    assertEquals(TestSupport.rejectReasons(r.outputPath), List("unterminated_markup"))
    assertEquals(r.counter(C.UnterminatedMarkup), 1L)
    assertEquals(r.counter("REJECT_UNTERMINATED_MARKUP"), 1L)
    // 3 records and the one notice are 4 input frames; 3 accepted and 1 rejected
    assertEquals(r.counter(C.InputRecords), 4L)
    assertEquals(r.counter(C.AcceptedRecords), 3L)
    assertEquals(r.counter(C.RejectedRecords), 1L)
    val line = TestSupport.lines(r.outputPath, "rejects/unterminated_markup").head
    assert(line.contains("an unterminated comment") && line.contains("never closed"))
  }

  test("INVALID_YEARS counts the year problems only; an empty author has its own counter") {
    val doc = TestSupport.dblpDocument(
      art("a/Y1", "bad year", "<year>20x5</year><author>A One</author>"),
      art("a/Y2", "empty author", "<author></author><author>B Two</author>"),
      art("a/Y3", "blank author", "<author>   </author><author>C Three</author>")
    )
    val (r, _, _) = run(List(doc))
    assertEquals(r.counter(C.InvalidYears), 1L)
    assertEquals(r.counter(C.EmptyAuthorElements), 2L)
    assertEquals(r.counter("REJECT_INVALID_VALUE"), 3L)
    assertEquals(r.counter(C.AcceptedRecords), 3L)
  }

  test("a split that starts inside a comment gives the output of the unsplit read") {
    val doc = TestSupport.dblpDocument(
      art("a/C1", "before"),
      "<!-- " + art("inside/comment", "phantom") + " -->",
      art("a/C2", "after"),
      art("a/C3", "last")
    )
    val (whole, _, _) = run(List(doc))
    assertEquals(titles(whole), List("after", "before", "last"))
    // small splits: some boundary lies in every part of the comment
    val (split, _, _) = run(
      List(doc),
      configure = c => {
        c.setLong("mapreduce.input.fileinputformat.split.maxsize", 40L)
        c.setLong("mapreduce.input.fileinputformat.split.minsize", 1L)
      }
    )
    assertEquals(titles(split), titles(whole))
    assertEquals(split.counter(C.InputRecords), whole.counter(C.InputRecords))
    assertEquals(split.counter(C.RejectedRecords), 0L)
  }

  test(
    "two copies with one mdate and different content: same winner and same reject in every run"
  ) {
    val v1 = art("a/Tie", "Version one", "<year>2020</year>", "2022-02-02")
    val v2 = art("a/Tie", "Version two", "<year>2021</year>", "2022-02-02")
    val (a, pa, _) = run(List(TestSupport.dblpDocument(v1, v2)), attempt = 1)
    val (b, pb, _) = run(List(TestSupport.dblpDocument(v2, v1)), attempt = 2)
    def canon(r: JobResult, p: JobParams, dir: String) =
      TestSupport.lines(r.outputPath, dir).map(_.replace(p.runId, "RUN")).sorted
    assertNotEquals(pa.runId, pb.runId)
    assertEquals(canon(a, pa, "works"), canon(b, pb, "works"))
    assertEquals(
      canon(a, pa, "rejects/conflicting_record"),
      canon(b, pb, "rejects/conflicting_record")
    )
    assertEquals(a.counter(C.ConflictRecords), 1L)
    assertEquals(titles(a).size, 1)
    // the hash in the reject detail has no run ID in it: it is the same string in both runs
    val detail = canon(a, pa, "rejects/conflicting_record").head
    assert(detail.contains("sha256:"), detail)
  }

  test(
    "P4-24: a homepage without publtype is a researcher only under homepages/; else invalid_key"
  ) {
    val doc = TestSupport.dblpDocument(
      "<www mdate=\"2020-01-01\" key=\"homepages/1/2\"><author>Ann Able</author></www>",
      "<www mdate=\"2020-01-01\" key=\"notahomepage/1/3\"><author>Bo Baker</author></www>",
      "<person mdate=\"2020-01-01\" key=\"persons/1/4\"><author>Cy Cook</author></person>"
    )
    val (r, _, _) = run(List(doc))
    val researchers = TestSupport.lines(r.outputPath, "researchers")
    assertEquals(researchers.size, 1)
    assert(researchers.head.contains("homepages/1/2"), researchers.head)
    val bad = TestSupport.lines(r.outputPath, "rejects/invalid_key")
    assertEquals(bad.size, 2)
    assert(bad.exists(_.contains("notahomepage/1/3")))
    assert(bad.exists(_.contains("persons/1/4")))
    assertEquals(r.counter(C.RejectedRecords), 2L)
  }

  test("two identical copies: the duplicate reject names the same version in every run") {
    val v = art("a/Dup", "Same", "", "2022-02-02")
    val (a, pa, _) = run(List(TestSupport.dblpDocument(v, v)), attempt = 1)
    val (b, pb, _) = run(List(TestSupport.dblpDocument(v, v)), attempt = 2)
    def canon(r: JobResult, p: JobParams) =
      TestSupport
        .lines(r.outputPath, "rejects/duplicate_record")
        .map(_.replace(p.runId, "RUN"))
        .sorted
    assertEquals(canon(a, pa), canon(b, pb))
    assertEquals(canon(a, pa).size, 1)
  }
}
