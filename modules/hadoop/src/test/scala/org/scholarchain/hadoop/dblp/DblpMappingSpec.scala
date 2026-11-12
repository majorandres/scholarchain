package org.scholarchain.hadoop.dblp

import org.scholarchain.core.{Ids, StableIds}
import org.scholarchain.hadoop.TestSupport

/** DBLP record to core records: identifiers, provenance and rejects. */
class DblpMappingSpec extends munit.FunSuite {

  private val parser = DblpParser(DblpEntities.bundled())
  private val Snapshot = "dblp.xml.2026-11-01"
  private val RunId = TestSupport.runId("mapping")
  private val Policy = "hadoop-j01-dblp-extract-v1"

  private def map(xml: String) =
    parser.parse(xml).fold(f => fail(f.toString), r => DblpMapping.map(r, Snapshot, RunId, Policy))

  private def records(sample: String): List[String] =
    "(?s)<(article|inproceedings|proceedings|book|incollection|phdthesis|mastersthesis|www|person|data)[ >].*?</\\1>".r
      .findAllIn(TestSupport.read(TestSupport.sample(sample)))
      .toList

  test("every record of the samples maps (P4-14: the synthetic sample has no undeclared entity)") {
    val outcomes =
      for (s <- List(TestSupport.DblpRealSample, TestSupport.DblpSyntheticSample); r <- records(s))
        yield parser.parse(r) match {
          case Left(f)    => Left(f.reason + ": " + r.take(60).replace('\n', ' '))
          case Right(rec) =>
            DblpMapping.map(rec, Snapshot, RunId, Policy) match {
              case Left(f)  => Left(f.reason + ": " + rec.key)
              case Right(m) =>
                assert(m.bundle.sourceRecordId == rec.key)
                Right(rec.key)
            }
        }
    assertEquals(outcomes.size, 36) // real sample 25 (P4-24 added 2 homepages) + synthetic 11
    assertEquals(outcomes.collect { case Left(e) => e }, Nil)
    assert(outcomes.collect { case Right(k) => k }.contains("journals/synthetic/GarciaB20"))
  }

  test("a record with an undeclared entity (labelled hadoop fixture) is rejected, not mapped") {
    val fixture = TestSupport.read(
      TestSupport.repoRoot.resolve(
        "modules/hadoop/src/test/resources/dblp/fixture_undeclared_entity.xml"
      )
    )
    val record = "(?s)<article .*?</article>".r.findFirstIn(fixture).get
    assertEquals(parser.parse(record).left.map(_.reason), Left("malformed_xml"))
  }

  test("a work gets the dblp: ID, the DOI as external ID, and provenance") {
    val m = map(
      "<inproceedings mdate=\"2025-01-19\" key=\"conf/dac/X\"><author orcid=\"0000-0002-1825-0097\">A B</author><author>C D 0001</author><title>T.</title><year>2024</year><booktitle>DAC</booktitle><ee>https://doi.org/10.1145/ABC.1</ee><ee>https://www.wikidata.org/entity/Q1</ee></inproceedings>"
    ).fold(f => fail(f.toString), identity)
    val w = m.bundle.work.get
    assertEquals(w.workId, "dblp:conf/dac/X")
    assertEquals(w.externalIds, List("dblp:conf/dac/X", "doi:10.1145/abc.1"))
    assertEquals(w.year, Some(2024))
    assertEquals(w.provenance.sourceDataset, org.scholarchain.core.SourceType.Dblp)
    assertEquals(w.provenance.snapshot, Snapshot)
    assertEquals(w.provenance.sourceRecordId, "conf/dac/X")
    assertEquals(w.provenance.runId, RunId)
    assertEquals(w.provenance.policyVersion, Policy)
    val ms = m.bundle.mentions
    assertEquals(ms.map(_.position), List(0, 1))
    assertEquals(ms(0).externalIds, List("orcid:0000-0002-1825-0097"))
    assertEquals(ms(1).externalIds, Nil)
    assertEquals(ms(1).rawName, "C D 0001")
    assertEquals(
      ms(0).mentionId,
      StableIds.mentionId(org.scholarchain.core.SourceType.Dblp, Snapshot, "conf/dac/X", 0)
    )
    assert(ms.forall(m => Ids.isMentionId(m.mentionId)))
    assertEquals(m.bundle.venue.map(_.name), Some("DAC"))
  }

  test("an invalid ORCID or DOI is reported as a note and the record is kept") {
    val m = map(
      "<article key=\"journals/x/A\"><author orcid=\"0000-0002-1825-0098\">A B</author><title>T</title><ee>https://doi.org/10.1/short</ee></article>"
    ).fold(f => fail(f.toString), identity)
    assertEquals(m.bundle.mentions.head.externalIds, Nil)
    assertEquals(m.notes.map(_.reason), List("invalid_identifier", "invalid_identifier"))
  }

  test("missing title, bad key and empty names are rejected with reasons") {
    assertEquals(
      map("<article key=\"journals/x/A\"><year>2020</year></article>").left.map(_.reason),
      Left("missing_title")
    )
    assertEquals(
      map("<article key=\"has space/A\"><title>t</title></article>").left.map(_.reason),
      Left("invalid_key")
    )
    assertEquals(
      map("<www key=\"homepages/a/b\"><title>Home Page</title></www>").left.map(_.reason),
      Left("missing_name")
    )
    assertEquals(
      map("<www key=\"notahomepage/a/b\"><author>X Y</author></www>").left.map(_.reason),
      Left("invalid_key")
    )
  }

  test("a www record becomes a CanonicalResearcher with variants, suffix and ORCID from its url") {
    val m = map(
      "<www mdate=\"2020-01-01\" key=\"homepages/165/9102\"><author>Wei Wang 0001</author><author>Wang Wei</author><url>https://orcid.org/0000-0002-1825-0097</url><url>http://example.org/</url><note type=\"affiliation\">Somewhere</note></www>"
    ).fold(f => fail(f.toString), identity)
    val r = m.bundle.researcher.get
    assertEquals(r.researcherId, "dblp:homepages/165/9102")
    assertEquals(r.displayName, "Wei Wang 0001")
    assertEquals(r.nameVariants, List("Wei Wang 0001", "Wang Wei"))
    assertEquals(r.externalIds, List("dblp:homepages/165/9102", "orcid:0000-0002-1825-0097"))
    assertEquals(r.provenance.sourceRecordId, "homepages/165/9102")
    // the affiliation note is not carried as text: it is an Institution and an AffiliationLink
    assert(!m.bundle.details.get.fields.contains("note:affiliation"))
    val inst = m.bundle.institutions
    assertEquals(inst.map(_.name), List("Somewhere"))
    assertEquals(inst.head.institutionId, StableIds.institutionId("Somewhere"))
    assertEquals(
      m.bundle.affiliationLinks.map(l => (l.subjectId, l.workId, l.institutionId)),
      List(("dblp:homepages/165/9102", None, inst.head.institutionId))
    )
  }

  test("ee, url and crossref become typed WorkLinks of the work; the year and author notes count") {
    val m = map(
      "<inproceedings mdate=\"2020-01-01\" key=\"conf/x/L1\"><author>A One</author><author></author><title>T</title><year>20x5</year><ee>https://doi.org/10.1000/xyz</ee><ee type=\"oa\">https://example.org/a.pdf</ee><url>db/conf/x/x2020.html#L1</url><crossref>conf/x/2020</crossref></inproceedings>"
    ).fold(f => fail(f.toString), identity)
    assertEquals(
      m.bundle.workLinks.map(l => (l.linkType, l.value)).sorted,
      List(
        ("crossref", "conf/x/2020"),
        ("ee", "https://doi.org/10.1000/xyz"),
        ("ee", "https://example.org/a.pdf"),
        ("url", "db/conf/x/x2020.html#L1")
      )
    )
    assert(m.bundle.workLinks.forall(_.workId == "dblp:conf/x/L1"))
    // a note names the counter of its own problem: one for the year, one for the empty author
    assertEquals(
      m.notes.map(n => (n.reason, n.counter)).sortBy(_._2.getOrElse("")),
      List(
        ("invalid_value", Some(org.scholarchain.hadoop.C.EmptyAuthorElements)),
        ("invalid_value", Some(org.scholarchain.hadoop.C.InvalidYears))
      )
    )
  }

  test("the version of a record does not depend on the run ID (same mdate, same content)") {
    val xml =
      "<article mdate=\"2020-01-01\" key=\"journals/x/V1\"><author>A One</author><title>T</title><year>2020</year></article>"
    val rec = DblpParser(DblpEntities.bundled()).parse(xml).toOption.get
    def version(attempt: Int): String =
      DblpMapping
        .map(rec, "snap", TestSupport.runId("version", attempt), "p")
        .fold(f => fail(f.toString), identity)
        .bundle
        .version
    assertEquals(version(1), version(2))
    assert(version(1).startsWith("2020-01-01|sha256:"))
    // a different content gives a different version
    val other = DblpParser(DblpEntities.bundled())
      .parse(xml.replace("<year>2020</year>", "<year>2021</year>"))
      .toOption
      .get
    val v3 = DblpMapping
      .map(other, "snap", TestSupport.runId("version", 1), "p")
      .fold(f => fail(f.toString), identity)
      .bundle
      .version
    assertNotEquals(v3, version(1))
  }

  test("editors are counted, not emitted as authors") {
    val m = map(
      "<proceedings key=\"conf/x/2020\"><editor>E One</editor><editor>E Two</editor><title>P</title></proceedings>"
    )
      .fold(f => fail(f.toString), identity)
    assertEquals(m.bundle.mentions, Nil)
    assertEquals(m.editorsNotEmitted, 2)
    assertEquals(m.bundle.work.get.workType, "proceedings")
  }
}
