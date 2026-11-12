package org.scholarchain.hadoop

import org.scholarchain.core.{
  AuthorMention,
  CanonicalResearcher,
  SourceType,
  Venue,
  Wire,
  WorkRecord
}

/** J02: the three normalizers (unit level) and the job on the repository samples. */
class SourceNormalizeSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(300, "s")

  private val Snapshot = "openalex.sample.2026-11-11"
  private val RunId = TestSupport.runId("normalize")

  private def sampleLines(rel: String): List[String] =
    new String(java.nio.file.Files.readAllBytes(TestSupport.sample(rel)), "UTF-8").linesIterator
      .filter(_.trim.nonEmpty)
      .toList

  private def ok(r: Either[MappingFailure, MappedRecord]): MappedRecord =
    r.fold(f => fail(f.toString), identity)

  // ---- unit level ---------------------------------------------------------------------------

  test("OpenAlex: work ID, DOI, author IDs, ORCIDs, institutions as affiliation, provenance") {
    val line = sampleLines("openalex/works_sample.jsonl").head // Deep learning (Nature 2015)
    val m = ok(OpenAlexNormalizer.normalize(line, Snapshot, RunId))
    val w = m.bundle.work.get
    assertEquals(w.workId, "openalex:W2919115771")
    assertEquals(w.externalIds, List("doi:10.1038/nature14539", "openalex:W2919115771"))
    assertEquals(w.year, Some(2015))
    assertEquals(w.venueId, Some("openalex:S137773608"))
    assertEquals(w.provenance.sourceDataset, SourceType.OpenAlex)
    assertEquals(w.provenance.sourceRecordId, "W2919115771")
    assertEquals(w.provenance.snapshot, Snapshot)
    assertEquals(w.provenance.runId, RunId)
    val ms = m.bundle.mentions
    assertEquals(ms.map(_.rawName), List("Yann LeCun", "Yoshua Bengio", "Geoffrey E. Hinton"))
    assertEquals(
      ms.head.externalIds,
      List("openalex:A5001226970", "orcid:0000-0002-1992-2684")
    )
    assertEquals(ms(2).externalIds, List("openalex:A5108093963")) // no ORCID: not invented
    assertEquals(ms.head.affiliation, Some("Meta (United States); New York University"))
    // institutions are typed records with their OpenAlex IDs and countries, linked to the mention
    val d = m.bundle.details.get.fields
    assertEquals(
      m.bundle.institutions.map(i => (i.institutionId, i.name, i.country)).take(2),
      List(
        ("openalex:I4210114444", "Meta (United States)", Some("US")),
        ("openalex:I57206974", "New York University", Some("US"))
      )
    )
    assertEquals(m.bundle.institutions.size, 5)
    assertEquals(
      m.bundle.affiliationLinks.filter(_.subjectId == ms.head.mentionId).map(_.institutionId),
      List("openalex:I4210114444", "openalex:I57206974")
    )
    assert(m.bundle.affiliationLinks.forall(_.workId.contains("openalex:W2919115771")))
    assert(d("institution_ror").contains("openalex:I57206974=https://ror.org/0190ak572"))
    assertEquals(d("cited_by_count"), List("89955"))
    assertEquals(m.bundle.venue.map(_.name), Some("Nature"))
  }

  test("OpenAlex: a null author id and null ORCID give a mention without those IDs") {
    val line = sampleLines("openalex/works_sample.jsonl")(1) // MapReduce, Jeffrey Dean has no id
    val ms = ok(OpenAlexNormalizer.normalize(line, Snapshot, RunId)).bundle.mentions
    assertEquals(ms.head.externalIds, Nil)
    assertEquals(ms(1).externalIds, List("openalex:A5012998255", "orcid:0009-0005-6843-3093"))
  }

  test("Crossref: the DOI is the work ID, ORCID null gives no external ID, affiliations kept") {
    val line = sampleLines("crossref/works_sample.jsonl").head // nature14539
    val m = ok(CrossrefNormalizer.normalize(line, "crossref.sample.2026-11-11", RunId))
    val w = m.bundle.work.get
    assertEquals(w.workId, "doi:10.1038/nature14539")
    assertEquals(w.title, "Deep learning")
    assertEquals(w.year, Some(2015))
    assertEquals(w.workType, "journal-article")
    assertEquals(
      m.bundle.mentions.map(_.rawName),
      List("Yann LeCun", "Yoshua Bengio", "Geoffrey Hinton")
    )
    assert(m.bundle.mentions.forall(_.externalIds.isEmpty))
    assertEquals(w.provenance.sourceDataset, SourceType.Crossref)
    val dean =
      ok(CrossrefNormalizer.normalize(sampleLines("crossref/works_sample.jsonl")(1), "s", RunId))
    assertEquals(dean.bundle.mentions.head.affiliation, Some("Google, Mountain View, CA"))
  }

  test("ORCID: researcher ID is the ORCID; affiliation names go to the details") {
    val line = sampleLines("orcid/records_sample.jsonl")(1) // LeCun
    val m = ok(OrcidNormalizer.normalize(line, "orcid.sample.2026-11-11", RunId))
    val r = m.bundle.researcher.get
    assertEquals(r.researcherId, "orcid:0000-0002-1992-2684")
    assertEquals(r.displayName, "Yann LeCun")
    assertEquals(r.externalIds, List("orcid:0000-0002-1992-2684"))
    assertEquals(r.provenance.sourceDataset, SourceType.Orcid)
    // the affiliation names are Institution records linked to the researcher, not text in details
    assert(!m.bundle.details.get.fields.contains("affiliation_names"))
    assertEquals(
      m.bundle.institutions.map(_.name).sorted,
      List("ESIEE", "New York University", "Sorbonne Université")
    )
    assertEquals(
      m.bundle.affiliationLinks.map(l => (l.subjectId, l.workId)).distinct,
      List(("orcid:0000-0002-1992-2684", None))
    )
    assertEquals(
      m.bundle.affiliationLinks.map(_.institutionId).sorted,
      m.bundle.institutions.map(_.institutionId).sorted
    )
  }

  test("OpenAlex: topics and concepts become Topic and WorkTopicLink records with their scores") {
    val line =
      """{"id":"https://openalex.org/W77","title":"Graphs","publication_year":2021,"authorships":[],
        |"topics":[{"id":"https://openalex.org/T10001","display_name":"Graph Theory","score":0.98},
        |{"id":"https://openalex.org/T10001","display_name":"Graph Theory","score":0.5},
        |{"id":null,"display_name":"No Id Topic","score":0.1}, {"id":"https://openalex.org/T5"}],
        |"concepts":[{"id":"https://openalex.org/C41008148","display_name":"Computer science","score":0.7}]}""".stripMargin
        .replace("\n", "")
    val m = ok(OpenAlexNormalizer.normalize(line, Snapshot, RunId))
    assertEquals(
      m.bundle.topics.map(t => (t.topicId, t.label)),
      List(
        ("openalex:T10001", "Graph Theory"),
        (org.scholarchain.core.StableIds.topicId("No Id Topic"), "No Id Topic"),
        ("openalex:C41008148", "Computer science")
      )
    )
    assertEquals(
      m.bundle.workTopicLinks.map(l => (l.workId, l.topicId, l.score)),
      List(
        ("openalex:W77", "openalex:T10001", Some(0.98)),
        ("openalex:W77", org.scholarchain.core.StableIds.topicId("No Id Topic"), Some(0.1)),
        ("openalex:W77", "openalex:C41008148", Some(0.7))
      )
    )
    // the topic with an ID but no label is reported, not invented
    assertEquals(m.notes.map(_.reason), List("invalid_value"))
    // no abstract is read or carried
    assert(!upickle.default.write(m.bundle).toLowerCase.contains("abstract"))
  }

  test("Crossref: every author affiliation is an Institution linked to its mention") {
    val line = sampleLines("crossref/works_sample.jsonl")(1) // MapReduce, both at Google
    val m = ok(CrossrefNormalizer.normalize(line, "crossref.sample.2026-11-11", RunId))
    assertEquals(m.bundle.institutions.map(_.name), List("Google, Mountain View, CA"))
    assertEquals(m.bundle.affiliationLinks.size, 2)
    assertEquals(
      m.bundle.affiliationLinks.map(_.subjectId),
      m.bundle.mentions.map(_.mentionId)
    )
    assert(!m.bundle.details.get.fields.keys.exists(_.contains("affiliation")))
  }

  test("the version of a normalized record does not depend on the run ID") {
    val line = sampleLines("openalex/works_sample.jsonl").head
    def version(attempt: Int) =
      ok(
        OpenAlexNormalizer.normalize(line, Snapshot, TestSupport.runId("ver", attempt))
      ).bundle.version
    assertEquals(version(1), version(2))
  }

  test(
    "malformed JSON, a missing ID, a missing title and an invalid ORCID are rejected with reasons"
  ) {
    def reason(r: Either[MappingFailure, MappedRecord]) = r.left.map(_.reason)
    assertEquals(
      reason(OpenAlexNormalizer.normalize("{not json", Snapshot, RunId)),
      Left("malformed_json")
    )
    assertEquals(
      reason(OpenAlexNormalizer.normalize("[1,2]", Snapshot, RunId)),
      Left("malformed_json")
    )
    assertEquals(
      reason(OpenAlexNormalizer.normalize("{\"title\":\"x\"}", Snapshot, RunId)),
      Left("missing_key")
    )
    assertEquals(
      reason(OpenAlexNormalizer.normalize("{\"id\":\"https://openalex.org/W1\"}", Snapshot, RunId)),
      Left("missing_title")
    )
    assertEquals(
      reason(
        OpenAlexNormalizer
          .normalize("{\"id\":\"https://openalex.org/X1\",\"title\":\"t\"}", Snapshot, RunId)
      ),
      Left("invalid_key")
    )
    assertEquals(
      reason(CrossrefNormalizer.normalize("{\"title\":[\"t\"]}", Snapshot, RunId)),
      Left("missing_key")
    )
    assertEquals(
      reason(
        OrcidNormalizer
          .normalize("{\"orcid\":\"0000-0002-1825-0098\",\"given_names\":\"A\"}", Snapshot, RunId)
      ),
      Left("invalid_identifier")
    )
    assertEquals(
      reason(OrcidNormalizer.normalize("{\"orcid\":\"0000-0002-1825-0097\"}", Snapshot, RunId)),
      Left("missing_name")
    )
  }

  // ---- job ----------------------------------------------------------------------------------

  private def runJob(extra: Map[SourceType, Seq[String]] = Map.empty, attempt: Int = 1) = {
    val dir = TestSupport.tempDir("j02")
    val params = TestSupport.params(dir.resolve("out"), "j02", attempt)
    val inputs = Map[SourceType, Seq[String]](
      SourceType.OpenAlex -> Seq(TestSupport.sample("openalex/works_sample.jsonl").toString),
      SourceType.Crossref -> Seq(TestSupport.sample("crossref/works_sample.jsonl").toString),
      SourceType.Orcid -> Seq(TestSupport.sample("orcid/records_sample.jsonl").toString)
    ) ++ extra
    (SourceNormalizeJob.run(TestSupport.localConf(dir), params, inputs), params, dir)
  }

  test("J02 on the OpenAlex, Crossref and ORCID samples") {
    val (r, params, _) = runJob()
    assert(r.success, r.diagnostics)
    assertEquals(r.counter(C.InputRecords), 16L)
    assertEquals(r.counter(C.AcceptedRecords), 16L)
    assertEquals(r.counter(C.RejectedRecords), 0L)
    assertEquals(r.counter(C.WorksEmitted), 10L)
    assertEquals(r.counter(C.ResearchersEmitted), 6L)
    assertEquals(r.counter(C.MentionsEmitted), 24L)
    val works = TestSupport
      .lines(r.outputPath, "works")
      .map(l => Wire.read[WorkRecord](l).fold(e => fail(e.toString), identity))
    assertEquals(
      works.map(_.provenance.sourceDataset).distinct.toSet,
      Set(SourceType.OpenAlex, SourceType.Crossref)
    )
    assertEquals(works.count(_.workId.startsWith("openalex:W")), 5)
    assertEquals(works.count(_.workId.startsWith("doi:")), 5)
    // per-source snapshots from the parameters
    assert(
      works
        .filter(_.workId.startsWith("openalex:"))
        .forall(_.provenance.snapshot == "openalex.sample.2026-11-11")
    )
    assert(
      works
        .filter(_.workId.startsWith("doi:"))
        .forall(_.provenance.snapshot == "crossref.sample.2026-11-11")
    )
    val ms = TestSupport
      .lines(r.outputPath, "author-mentions")
      .map(l => Wire.read[AuthorMention](l).fold(e => fail(e.toString), identity))
    assertEquals(ms.size, 24)
    assertEquals(ms.map(_.mentionId).distinct.size, 24)
    val rs = TestSupport
      .lines(r.outputPath, "researchers")
      .map(l => Wire.read[CanonicalResearcher](l).fold(e => fail(e.toString), identity))
    assertEquals(rs.map(_.researcherId).sorted.head, "orcid:0000-0001-6348-5939")
    val venues = TestSupport
      .lines(r.outputPath, "venues")
      .map(l => Wire.read[Venue](l).fold(e => fail(e.toString), identity))
    assertEquals(venues.map(_.venueId).distinct.size, venues.size)
    assertEquals(venues.size, 6)
    assert(
      r.outputPath.endsWith(
        "/j02-source-normalize/snapshot=dblp.xml.2026-11-01/run=" + params.runId
          .replace(':', '-') + "/"
      )
    )
  }

  test(
    "J02 rejects a malformed line, a missing ID, a duplicate and a conflicting copy, with counters"
  ) {
    val dir = TestSupport.tempDir("j02-bad")
    val good = sampleLines("crossref/works_sample.jsonl").head
    val changed = good.replace("Deep learning", "Deep learning, second edition")
    val bad = TestSupport.write(
      dir.resolve("in/crossref.jsonl"),
      List(
        good,
        good,
        changed,
        "{not json",
        "{\"title\":[\"no doi\"]}",
        "",
        "{\"DOI\":\"10.1/x\",\"title\":[\"short doi\"]}"
      ).mkString("\n") + "\n"
    )
    val params = TestSupport.params(dir.resolve("out"), "j02-bad")
    val r = SourceNormalizeJob.run(
      TestSupport.localConf(dir),
      params,
      Map(SourceType.Crossref -> Seq(bad.toString))
    )
    assert(r.success, r.diagnostics)
    assertEquals(r.counter(C.InputRecords), 6L) // the blank line is counted separately
    assertEquals(r.counter("BLANK_LINES"), 1L)
    assertEquals(r.counter(C.MissingKey), 2L) // no DOI, and a DOI that is not a DOI
    // three copies of one DOI, two identical and one changed. Which version is kept is decided by
    // the content hash (the sources have no mdate), so the split between duplicates and conflicts
    // depends on it, but the sum does not: two copies are not kept, and one of them conflicts.
    assertEquals(r.counter(C.DuplicateRecords) + r.counter(C.ConflictRecords), 2L)
    assert(r.counter(C.ConflictRecords) >= 1L)
    assertEquals(r.counter(C.WorksEmitted), 1L)
    assertEquals(r.counter(C.AcceptedRecords), 1L)
    // 3 mapper rejects (malformed, no DOI, bad DOI) + 1 duplicate + 1 conflict
    assertEquals(r.counter(C.RejectedRecords), 5L)
    assertEquals(
      r.counter("REJECT_DUPLICATE_RECORD") + r.counter("REJECT_CONFLICTING_RECORD"),
      2L
    )
    val reasons = TestSupport.rejectReasons(r.outputPath)
    assert(
      List("invalid_key", "malformed_json", "missing_key").forall(reasons.contains),
      reasons.toString
    )
    assert(reasons.contains("conflicting_record"), reasons.toString)
    assertEquals(TestSupport.lines(r.outputPath, "rejects/malformed_json").size, 1)
    assertEquals(TestSupport.lines(r.outputPath, "rejects/missing_key").size, 1)
    assertEquals(TestSupport.lines(r.outputPath, "rejects/invalid_key").size, 1)
  }

  test("J02 repeated run: logically equivalent output for another run ID") {
    val (a, pa, _) = runJob(attempt = 1)
    val (b, pb, _) = runJob(attempt = 2)
    assertNotEquals(pa.runId, pb.runId)
    for (dir <- List("works", "author-mentions", "researchers", "venues", "source-record-details"))
      assertEquals(
        TestSupport.lines(b.outputPath, dir).map(_.replace(pb.runId, "RUN")).sorted,
        TestSupport.lines(a.outputPath, dir).map(_.replace(pa.runId, "RUN")).sorted,
        dir
      )
    assertEquals(a.counters, b.counters)
  }
}
