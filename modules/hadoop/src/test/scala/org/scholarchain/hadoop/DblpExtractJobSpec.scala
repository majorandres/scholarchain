package org.scholarchain.hadoop

import org.scholarchain.core.{
  AuthorMention,
  CanonicalResearcher,
  SourceRecordDetails,
  Venue,
  Wire,
  WorkRecord
}

/** J01 on the repository samples with the LocalJobRunner (real MapReduce, no collections). */
class DblpExtractJobSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(300, "s")

  private def run(files: List[String], attempt: Int = 1, reducers: Int = 2) = {
    val dir = TestSupport.tempDir("j01")
    val params = TestSupport.params(dir.resolve("out"), "j01", attempt, reducers = reducers)
    val inputs = files.map(f => TestSupport.sample(f).toString)
    val result = DblpExtractJob.run(TestSupport.localConf(dir), params, inputs)
    (result, params)
  }

  private def works(out: String): List[WorkRecord] =
    TestSupport
      .lines(out, "works")
      .map(l => Wire.read[WorkRecord](l).fold(e => fail(e.toString), identity))
  private def mentions(out: String): List[AuthorMention] =
    TestSupport
      .lines(out, "author-mentions")
      .map(l => Wire.read[AuthorMention](l).fold(e => fail(e.toString), identity))
  private def researchers(out: String): List[CanonicalResearcher] =
    TestSupport
      .lines(out, "researchers")
      .map(l => Wire.read[CanonicalResearcher](l).fold(e => fail(e.toString), identity))

  test("J01 on the real sample: records, mentions, persons, counters and output path") {
    val (r, params) = run(List(TestSupport.DblpRealSample))
    assert(r.success, r.toString)
    assertEquals(
      r.outputPath,
      params.outputBase + "/j01-dblp-extract/snapshot=dblp.xml.2026-11-01/run=" +
        params.runId.replace(':', '-') + "/"
    )
    assertEquals(r.counter(C.InputRecords), 25L)
    // 25 records: 21 publications, 2 person homepages, and (P4-24) 2 homepages with a publtype
    // that are not people: they make no researcher
    val ws = works(r.outputPath)
    val rs = researchers(r.outputPath)
    assertEquals(ws.size, 21)
    assertEquals(rs.size, 2)
    assertEquals(r.counter(C.AcceptedRecords), 25L)
    assertEquals(
      r.counter(C.RejectedRecords),
      r.counter("REJECT_INVALID_VALUE") + r.counter("REJECT_INVALID_IDENTIFIER")
    )
    assert(ws.forall(_.provenance.snapshot == "dblp.xml.2026-11-01"))
    assert(ws.forall(_.provenance.runId == params.runId))
    assert(ws.exists(_.workId == "dblp:conf/dac/RoquetSRTSK24"))
    val dac = ws.find(_.workId == "dblp:conf/dac/RoquetSRTSK24").get
    assertEquals(dac.year, Some(2024))
    assert(dac.externalIds.contains("doi:10.1145/3649329.3655688"))
    val ms = mentions(r.outputPath).filter(_.workId == dac.workId).sortBy(_.position)
    assertEquals(ms.map(_.position), (0 to 5).toList)
    assertEquals(ms.head.rawName, "Lucas Roquet")
    assertEquals(ms.head.externalIds, List("orcid:0009-0001-8458-516X"))
    // disambiguated names are kept as printed
    assert(mentions(r.outputPath).exists(_.rawName == "Junwei Liang 0002"))
    // www person: key is the researcher ID, ORCID from the url, name variants kept
    assert(rs.nonEmpty)
    assert(rs.forall(_.researcherId.startsWith("dblp:homepages/")))
    assert(rs.forall(r => r.externalIds.contains(r.researcherId)))
  }

  test("P4-24: a homepage with a publtype is not a person; it goes to non-person-homepages/") {
    val (r, _) = run(List(TestSupport.DblpRealSample))
    assert(r.success, r.toString)
    val disambiguation = "homepages/27/0"
    val group = "homepages/439/8834"
    val rs = researchers(r.outputPath)
    // no researcher for either; the two homepages without a publtype are researchers
    assertEquals(rs.size, 2)
    assert(!rs.exists(x => List(disambiguation, group).exists(k => x.researcherId.endsWith(k))))
    assertEquals(r.counter(C.ResearchersEmitted), 2L)
    // no identity link: no affiliation link or institution of the two, and no work link
    val ids = List(disambiguation, group).map("dblp:" + _)
    assert(
      !TestSupport
        .lines(r.outputPath, "affiliation-links")
        .exists(l => ids.exists(i => l.contains(i)))
    )
    // the details of both are in the versioned output, with their publtype
    val np = TestSupport
      .lines(r.outputPath, "non-person-homepages")
      .map(upickle.default.read[SourceRecordDetails](_))
    assertEquals(
      np.map(d => (d.recordKey, d.publtype)).sortBy(_._1),
      List((disambiguation, Some("disambiguation")), (group, Some("group")))
    )
    assert(np.forall(_.provenance.runId.nonEmpty))
    assert(np.forall(_.provenance.snapshot == "dblp.xml.2026-11-01"))
    // the details also stay in source-record-details/ (they carry the publtype there too)
    val details = TestSupport
      .lines(r.outputPath, "source-record-details")
      .map(upickle.default.read[SourceRecordDetails](_))
    assertEquals(details.size, 25)
    // (publications may carry a publtype too, such as `informal`; they stay works)
    assertEquals(
      details
        .filter(d => d.publtype.isDefined && d.recordKey.startsWith("homepages/"))
        .map(_.recordKey)
        .sorted,
      List(disambiguation, group)
    )
    // one counter per publtype, and the total; no other publtype
    assertEquals(r.counter(C.NonPersonHomepages), 2L)
    assertEquals(r.counter("NON_PERSON_HOMEPAGES_DISAMBIGUATION"), 1L)
    assertEquals(r.counter("NON_PERSON_HOMEPAGES_GROUP"), 1L)
    assertEquals(r.counter("NON_PERSON_HOMEPAGES_NOSHOW"), 0L)
    assertEquals(r.counter("NON_PERSON_HOMEPAGES_OTHER"), 0L)
    // nothing was rejected for them
    assertEquals(TestSupport.rejectReasons(r.outputPath).filter(_.contains("homepage")), Nil)
  }

  test("P4-24: no non-person homepage reaches J03's index, J04's groups or J09's export") {
    val dir = TestSupport.tempDir("j01-nonperson-chain")
    val base = TestSupport.params(dir.resolve("out"), "np-chain")
    val conf = TestSupport.localConf(dir)
    val j01 =
      DblpExtractJob.run(conf, base, List(TestSupport.sample(TestSupport.DblpRealSample).toString))
    assert(j01.success, j01.diagnostics)
    val p3 = TestSupport.params(dir.resolve("out"), "np-chain", 3)
    val j03 = ExactIdentifierIndexJob.run(
      conf,
      p3,
      List(j01.outputPath + "works"),
      List(j01.outputPath + "author-mentions"),
      List(j01.outputPath + "researchers")
    )
    assert(j03.success, j03.diagnostics)
    val index = TestSupport.lines(j03.outputPath, "identifier-index")
    assert(index.nonEmpty)
    assert(
      !index.exists(l => l.contains("homepages/27/0") || l.contains("homepages/439/8834")),
      "J03 indexed a non-person"
    )
    val p4 = TestSupport.params(dir.resolve("out"), "np-chain", 4)
    val j04 = ExactIdentifierJoinJob.run(conf, p4, List(j03.outputPath + "identifier-index"))
    assert(j04.success, j04.diagnostics)
    val groups = ExactIdentifierJoinJob.GroupDirs.flatMap(d => TestSupport.lines(j04.outputPath, d))
    assert(
      !groups.exists(l => l.contains("homepages/27/0") || l.contains("homepages/439/8834")),
      "J04 grouped a non-person"
    )
    // J09 exports the researchers directory and no other source of person records
    val researcherLines = TestSupport.lines(j01.outputPath, "researchers")
    assertEquals(researcherLines.size, 2)
    assert(
      !researcherLines.exists(l => l.contains("homepages/27/0") || l.contains("homepages/439/8834"))
    )
  }

  test(
    "J01 on the synthetic sample: multiline title, repeated author, www, a declared entity (P4-14)"
  ) {
    val (r, params) = run(List(TestSupport.DblpSyntheticSample))
    assert(r.success, r.toString)
    assertEquals(r.counter(C.InputRecords), 11L)
    val ws = works(r.outputPath)
    assertEquals(ws.size, 10)
    val xgb = ws.find(_.workId == "dblp:conf/synthetic/ChenG16").get
    assertEquals(xgb.title, "XGBoost: A Scalable Tree Boosting System.")
    // GarciaB20 uses &times;, which the pinned DTD declares (P4-14), so it parses
    val garcia = ws.find(_.workId == "dblp:journals/synthetic/GarciaB20").get
    assertEquals(
      garcia.title,
      "Unicode & entity handling in bibliographic records: café × naïve test."
    )
    assertEquals(TestSupport.rejectReasons(r.outputPath), Nil)
    assertEquals(r.counter(C.RejectedRecords), 0L)
    assertEquals(r.counter(C.AcceptedRecords), 11L)
    val lecun = mentions(r.outputPath)
      .filter(_.workId == "dblp:journals/synthetic/LeCunBH15")
      .sortBy(_.position)
    assertEquals(lecun.size, 4) // Yoshua Bengio twice: two mentions, two positions
    assertEquals(lecun.map(_.rawName).count(_ == "Yoshua Bengio"), 2)
    assertEquals(lecun.map(_.mentionId).distinct.size, 4)
    assertEquals(
      researchers(r.outputPath).map(_.researcherId),
      List("dblp:homepages/synthetic/g/Grover:Aditya")
    )
    assertEquals(r.counter(C.EditorsNotEmitted), 2L)
    assert(r.counter(C.VenuesEmitted) >= 3)
    assert(
      TestSupport
        .lines(r.outputPath, "venues")
        .map(l => Wire.read[Venue](l).isRight)
        .forall(identity)
    )
    assertEquals(params.numReducers, 2)
  }

  test(
    "J01 on the labelled undeclared-entity fixture: a malformed_xml reject, not a drop (P4-14)"
  ) {
    val dir = TestSupport.tempDir("j01-undeclared")
    val params = TestSupport.params(dir.resolve("out"), "j01-undeclared", 1)
    val fixture = TestSupport.repoRoot
      .resolve("modules/hadoop/src/test/resources/dblp/fixture_undeclared_entity.xml")
      .toString
    val r = DblpExtractJob.run(TestSupport.localConf(dir), params, List(fixture))
    assert(r.success, r.toString)
    assertEquals(r.counter(C.InputRecords), 1L)
    assertEquals(works(r.outputPath), Nil)
    assertEquals(TestSupport.rejectReasons(r.outputPath), List("malformed_xml"))
    val bad = TestSupport.lines(r.outputPath, "rejects/malformed_xml")
    assertEquals(bad.size, 1)
    assert(bad.head.contains("journals/fixture/Undeclared") && bad.head.contains("mdash"))
    assertEquals(r.counter(C.RejectedRecords), 1L)
  }
}
