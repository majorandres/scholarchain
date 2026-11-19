package org.scholarchain.hadoop

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.util.zip.GZIPOutputStream
import org.scholarchain.core.{
  AuthorMention,
  EntityKind,
  ExactIdentifierGroup,
  IdentifierIndexEntry,
  MatchCandidate,
  Provenance,
  SourceRecordDetails,
  SourceType,
  WorkLink,
  WorkRecord
}

/** Phase 5, Part A2: J03 `dblpname` (E1) and `arxiv` (E5) keys, the J06 same-source skip (E2), and
  * J02 on a multi-member gzip input (the shape of the fetched enrichment files).
  *
  * Every fixture is hand-checkable. The control runs (no non-person list, skip off) show that each
  * assertion depends on the feature.
  */
class Phase5HadoopSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(900, "s")

  private def article(key: String, authors: List[String], extra: String = ""): String =
    "<article mdate=\"2020-01-01\" key=\"" + key + "\">" +
      authors.map(a => "<author>" + a + "</author>").mkString +
      "<title>Title of " + key.takeRight(2) + ".</title><year>2020</year><journal>J</journal>" +
      extra + "</article>"

  private def www(key: String, names: List[String], publtype: Option[String] = None): String =
    "<www mdate=\"2020-01-01\" key=\"" + key + "\"" +
      publtype.map(p => " publtype=\"" + p + "\"").getOrElse("") + ">" +
      names.map(a => "<author>" + a + "</author>").mkString + "</www>"

  private def entries(r: JobResult): List[IdentifierIndexEntry] =
    TestSupport
      .lines(r.outputPath, "identifier-index")
      .map(upickle.default.read[IdentifierIndexEntry](_))

  private def groups(r: JobResult, dir: String): List[ExactIdentifierGroup] =
    TestSupport.lines(r.outputPath, dir).map(upickle.default.read[ExactIdentifierGroup](_))

  // ---------------------------------------------------------------- E1 and E5 on J01 output

  final case class Dblp(j01: JobResult, j03: JobResult, j04: JobResult, control: JobResult)

  private lazy val dblp: Dblp = {
    val dir = TestSupport.tempDir("p5-dblpname")
    val doc = TestSupport.dblpDocument(
      article("journals/x/A1", List("Wei Wang 0003", "Alice Smith")),
      article(
        "journals/x/A2",
        List("Wei Wang 0003", "Rob Jones"),
        "<ee>https://arxiv.org/pdf/2301.12345v1</ee>"
      ),
      article(
        "journals/x/A3",
        List("Bob Jones 0001"),
        "<ee>https://doi.org/10.48550/arXiv.2301.12345</ee>"
      ),
      article("journals/x/A4", Nil, "<ee>https://arxiv.org/abs/not-an-id</ee>"),
      www("homepages/w/WeiWang0003", List("Wei Wang 0003")),
      www("homepages/j/BobJones1", List("Bob Jones 0001", "Rob Jones")),
      www("homepages/j/RobJones", List("Rob Jones"), Some("group"))
    )
    val file = TestSupport.write(dir.resolve("in/p5.xml"), doc)
    val conf = TestSupport.localConf(dir)
    val params = TestSupport.params(dir.resolve("out"), "p5-dblpname", 1)
    val j01 = DblpExtractJob.run(conf, params, List(file.toString))
    assert(j01.success, j01.diagnostics)
    def j03(attempt: Int, nonPerson: Seq[String]) = {
      val p = TestSupport.params(dir.resolve("out"), "p5-dblpname", attempt)
      val r = ExactIdentifierIndexJob.run(
        conf,
        p,
        List(j01.outputPath + "works"),
        List(j01.outputPath + "author-mentions"),
        List(j01.outputPath + "researchers"),
        nonPerson,
        List(j01.outputPath + "work-links")
      )
      assert(r.success, r.diagnostics)
      r
    }
    val main = j03(3, List(j01.outputPath + "non-person-homepages"))
    val control = j03(5, Nil)
    val j04 = ExactIdentifierJoinJob.run(
      conf,
      TestSupport.params(dir.resolve("out"), "p5-dblpname", 4),
      List(main.outputPath + "identifier-index")
    )
    assert(j04.success, j04.diagnostics)
    Dblp(j01, main, j04, control)
  }

  test("E1: J01 keeps the author names of a non-person homepage in its details") {
    val np = TestSupport
      .lines(dblp.j01.outputPath, "non-person-homepages")
      .map(upickle.default.read[SourceRecordDetails](_))
    assertEquals(np.map(_.recordKey), List("homepages/j/RobJones"))
    assertEquals(np.head.fields.get("author"), Some(List("Rob Jones")))
    assertEquals(np.head.publtype, Some("group"))
  }

  test("E1: DBLP mentions and person homepages get dblpname keys, and non-person names none") {
    val r = dblp.j03
    val keys = entries(r).filter(_.namespace == "dblpname")
    // mentions: Wei Wang 0003 twice, Alice Smith, Bob Jones 0001; homepages: the two persons
    assertEquals(r.counter(C.DblpnameMentionKeys), 4L)
    assertEquals(r.counter(C.DblpnameHomepageKeys), 2L)
    assertEquals(
      keys.map(e => (e.identifierKey, e.entityKind)).sortBy(x => (x._1, x._2.wire)),
      List(
        ("dblpname:Alice Smith", EntityKind.MentionEntity),
        ("dblpname:Bob Jones 0001", EntityKind.MentionEntity),
        ("dblpname:Bob Jones 0001", EntityKind.ResearcherEntity),
        ("dblpname:Wei Wang 0003", EntityKind.MentionEntity),
        ("dblpname:Wei Wang 0003", EntityKind.MentionEntity),
        ("dblpname:Wei Wang 0003", EntityKind.ResearcherEntity)
      )
    )
    assert(keys.forall(_.provenance.sourceDataset == SourceType.Dblp))
    // "Rob Jones" is the name of a group page: the A2 mention and the alias on Bob's page are left out
    assert(!keys.exists(_.identifierKey == "dblpname:Rob Jones"))
    assertEquals(r.counter(C.DblpnameExcludedMentionNames), 1L)
    assertEquals(r.counter(C.DblpnameExcludedHomepageNames), 1L)
    assertEquals(r.taskMaxima.get(C.NonPersonNamesLoaded), Some(1L))
    assertEquals(TestSupport.lines(r.outputPath, "rejects/non_person_name").size, 2)
    assert(TestSupport.rejectReasons(r.outputPath).contains("non_person_name"))
  }

  test("E1 control: without the non-person list the group page's name is indexed") {
    val keys = entries(dblp.control).filter(_.namespace == "dblpname").map(_.identifierKey)
    // the A2 mention and the alias on Bob's page (the group page itself is not a researcher)
    assertEquals(keys.count(_ == "dblpname:Rob Jones"), 2)
    assertEquals(dblp.control.counter(C.DblpnameExcludedMentionNames), 0L)
  }

  test("E1: J04 joins a mention to the homepage of the same name and nobody else") {
    val m = groups(dblp.j04, "exact-matches").filter(_.namespace == "dblpname")
    val byKey = m.map(g => g.identifierKey -> g).toMap
    assertEquals(byKey.keySet, Set("dblpname:Wei Wang 0003", "dblpname:Bob Jones 0001"))
    val ww = byKey("dblpname:Wei Wang 0003")
    assertEquals(ww.memberCount, 3)
    assertEquals(
      ww.members.map(_.entityKind),
      List[EntityKind](
        EntityKind.MentionEntity,
        EntityKind.MentionEntity,
        EntityKind.ResearcherEntity
      )
    )
    assert(ww.members.exists(_.entityId == "dblp:homepages/w/WeiWang0003"))
    assertEquals(byKey("dblpname:Bob Jones 0001").memberCount, 2)
    assert(!ww.truncated && ww.conflictNamespaces.isEmpty)
  }

  test(
    "E5: arxiv keys come from <ee> links and from 10.48550/arXiv DOIs, invalid ones are counted"
  ) {
    val r = dblp.j03
    val ax = entries(r).filter(_.namespace == "arxiv")
    // A2 by its pdf link (version stripped), A3 by the arXiv DOI; A4's link is not an arXiv ID
    assertEquals(
      ax.map(e => (e.identifierKey, e.entityId)).sorted,
      List(
        ("arxiv:2301.12345", "dblp:journals/x/A2"),
        ("arxiv:2301.12345", "dblp:journals/x/A3")
      )
    )
    assertEquals(r.counter(C.ArxivKeysFromLinks), 1L)
    assertEquals(r.counter(C.ArxivKeysFromDois), 1L)
    assertEquals(r.counter(C.InvalidIdentifiers), 1L)
    assertEquals(TestSupport.lines(r.outputPath, "rejects/invalid_identifier").size, 1)
    assertEquals(r.taskMaxima.get(C.ArxivLinkWorksLoaded), Some(2L))
    // the DOI of A3 is still indexed as a DOI
    assert(entries(r).exists(_.identifierKey == "doi:10.48550/arxiv.2301.12345"))
    // two different DBLP records with one arXiv ID are a conflict, as for one DOI
    val g = groups(dblp.j04, "exact-conflicts").filter(_.namespace == "arxiv")
    assertEquals(g.map(_.conflictNamespaces), List(List("dblp")))
    assertEquals(groups(dblp.j04, "exact-matches").count(_.namespace == "arxiv"), 0)
  }

  // ---------------------------------------------------------------- E5 on hand-built records

  private def prov(source: SourceType, id: String) =
    Provenance(source, "snap", id, TestSupport.runId("p5-arxiv"), "p", 1)

  private def work(source: SourceType, id: String, ids: List[String]): String =
    upickle.default.write(
      WorkRecord(1, id, "T " + id, Some(2020), None, "article", ids, prov(source, id))
    )

  private def link(source: SourceType, workId: String, kind: String, value: String): String =
    upickle.default.write(WorkLink(1, workId, kind, value, prov(source, workId)))

  test("E5: DBLP <ee> links, OpenAlex ids.arxiv and arXiv DOIs meet in one arxiv group") {
    val dir = TestSupport.tempDir("p5-arxiv")
    val a = "dblp:journals/x/A"
    val w7 = "openalex:W7"
    val b = "dblp:journals/x/B"
    val w8 = "openalex:W8"
    val d = "dblp:journals/x/D"
    val works = TestSupport.write(
      dir.resolve("works/part-0.jsonl"),
      List(
        work(SourceType.Dblp, a, List(a, "doi:10.1000/a1")),
        work(SourceType.OpenAlex, w7, List(w7)),
        work(SourceType.Dblp, b, List(b, "doi:10.1000/b1")),
        // the preprint's own DOI and a link naming the same ID: one entry, not two
        work(SourceType.OpenAlex, w8, List(w8, "doi:10.48550/arxiv.2302.00001")),
        work(SourceType.Dblp, d, List(d))
      ).mkString("\n") + "\n"
    )
    val links = TestSupport.write(
      dir.resolve("links/part-0.jsonl"),
      List(
        link(SourceType.Dblp, a, "ee", "https://arxiv.org/abs/2301.12345v2"),
        link(SourceType.Dblp, a, "ee", "https://doi.org/10.1000/a1"), // not arXiv: ignored
        link(SourceType.OpenAlex, w7, "arxiv", "arXiv:2301.12345"),
        link(SourceType.Dblp, b, "ee", "https://arxiv.org/pdf/2302.00001v1.pdf"),
        link(SourceType.OpenAlex, w8, "arxiv", "2302.00001v3"),
        link(SourceType.Dblp, d, "url", "http://www.arxiv.org/abs/hep-th/9901001")
      ).mkString("\n") + "\n"
    )
    val conf = TestSupport.localConf(dir)
    val params = TestSupport.params(dir.resolve("out"), "p5-arxiv", 1)
    val j03 = ExactIdentifierIndexJob.run(
      conf,
      params,
      List(works.getParent.toString),
      Nil,
      Nil,
      Nil,
      List(links.getParent.toString)
    )
    assert(j03.success, j03.diagnostics)
    val ax = entries(j03).filter(_.namespace == "arxiv")
    assertEquals(
      ax.map(e => (e.identifierKey, e.entityId)).sorted,
      List(
        ("arxiv:2301.12345", a),
        ("arxiv:2301.12345", w7),
        ("arxiv:2302.00001", b),
        ("arxiv:2302.00001", w8),
        ("arxiv:hep-th/9901001", d)
      )
    )
    assertEquals(j03.counter(C.ArxivKeysFromLinks), 5L)
    assertEquals(j03.counter(C.ArxivKeysFromDois), 1L)
    assertEquals(j03.counter(C.InvalidIdentifiers), 0L)
    val j04 = ExactIdentifierJoinJob.run(
      conf,
      TestSupport.params(dir.resolve("out"), "p5-arxiv", 2),
      List(j03.outputPath + "identifier-index")
    )
    assert(j04.success, j04.diagnostics)
    // A (DBLP) and W7 (OpenAlex) hold IDs of different namespaces only: an exact match
    val m = groups(j04, "exact-matches").filter(_.namespace == "arxiv")
    assertEquals(m.map(_.identifierKey), List("arxiv:2301.12345"))
    assertEquals(m.head.memberCount, 2)
    // B has a publisher DOI and W8 the preprint's DOI: the doi sets are disjoint, so the group is a
    // conflict and is not merged (the same rule as for any two authoritative IDs)
    val c = groups(j04, "exact-conflicts").filter(_.namespace == "arxiv")
    assertEquals(c.map(_.identifierKey), List("arxiv:2302.00001"))
    assertEquals(c.head.conflictNamespaces, List("doi"))
  }

  test("E5: a work without an arXiv link or DOI, or with no link table, gets no arxiv key") {
    val dir = TestSupport.tempDir("p5-noarxiv")
    val works = TestSupport.write(
      dir.resolve("works/part-0.jsonl"),
      work(SourceType.OpenAlex, "openalex:W9", List("openalex:W9", "doi:10.1000/z")) + "\n"
    )
    val params = TestSupport.params(dir.resolve("out"), "p5-noarxiv", 1)
    val j03 = ExactIdentifierIndexJob.run(
      TestSupport.localConf(dir),
      params,
      List(works.getParent.toString),
      Nil,
      Nil
    )
    assert(j03.success, j03.diagnostics)
    assertEquals(entries(j03).count(_.namespace == "arxiv"), 0)
    assertEquals(j03.counter(C.ArxivKeysFromLinks) + j03.counter(C.ArxivKeysFromDois), 0L)
  }

  test("E1: only DBLP records get dblpname keys; the driver needs the non-person list") {
    val dir = TestSupport.tempDir("p5-onlydblp")
    def mention(source: SourceType, id: Char, name: String): String =
      upickle.default.write(
        AuthorMention(
          1,
          "sc-mention:v1:" + id.toString * 64,
          "openalex:W1",
          0,
          name,
          name.toLowerCase,
          Nil,
          None,
          prov(source, "r" + id)
        )
      )
    val file = TestSupport.write(
      dir.resolve("m/part-0.jsonl"),
      List(
        mention(SourceType.OpenAlex, '1', "Wei Wang 0003"),
        mention(SourceType.Crossref, '2', "Wei Wang 0003"),
        mention(SourceType.Orcid, '3', "Wei Wang 0003"),
        mention(SourceType.Dblp, '4', "Wei Wang 0003")
      ).mkString("\n") + "\n"
    )
    val params = TestSupport.params(dir.resolve("out"), "p5-onlydblp", 1)
    val r = ExactIdentifierIndexJob.run(
      TestSupport.localConf(dir),
      params,
      Nil,
      List(file.getParent.toString),
      Nil
    )
    assert(r.success, r.diagnostics)
    val keys = entries(r)
    assertEquals(keys.map(_.entityId), List("sc-mention:v1:" + "4" * 64))
    assertEquals(keys.map(_.identifierKey), List("dblpname:Wei Wang 0003"))
    val cli = Cli.parse(
      Array(
        "--snapshot",
        "s",
        "--run-id",
        TestSupport.runId("x"),
        "--output-base",
        dir.resolve("o").toString,
        "--mentions",
        file.getParent.toString
      )
    )
    val refused = ExactIdentifierIndexJob.drive(TestSupport.localConf(dir), cli)
    assert(refused.left.exists(_.contains("--non-person-homepages")), refused.toString)
  }

  // ---------------------------------------------------------------- E2 on J06

  private def member(i: Int, source: String) =
    BlockMember(
      "sc-mention:v1:" + i.toString * 64,
      "dblp:conf/x/W" + i,
      "A B",
      Some(2020),
      None,
      Nil,
      None,
      Nil,
      source
    )

  private def blockFile(dir: Path): Path = {
    val p = Provenance(
      SourceType.ScholarChain,
      "snap",
      "k",
      TestSupport.runId("p5-j06"),
      "p",
      1
    )
    // block 1: two DBLP and two OpenAlex mentions (6 pairs, 2 within a source)
    val b1 = BlockRecord(
      1,
      "rk1|0|b|a",
      "researcher",
      0,
      4,
      List(member(1, "dblp"), member(2, "dblp"), member(3, "openalex"), member(4, "openalex")),
      p
    )
    // block 2: two members with no recorded source are never skipped
    val b2 = BlockRecord(
      1,
      "rk1|0|c|a",
      "researcher",
      0,
      2,
      List(member(5, ""), member(6, "")),
      p
    )
    TestSupport.write(
      dir.resolve("blocks/part-0.jsonl"),
      List(upickle.default.write(b1), upickle.default.write(b2)).mkString("\n") + "\n"
    )
  }

  private def candidates(r: JobResult): List[MatchCandidate] =
    TestSupport.lines(r.outputPath, "candidates").map(upickle.default.read[MatchCandidate](_))

  test("E2: J06 skips a pair of one source before the features, and counts it") {
    val dir = TestSupport.tempDir("p5-j06")
    blockFile(dir)
    val blocks = List(dir.resolve("blocks").toString)
    val conf = TestSupport.localConf(dir)
    val skipped =
      CandidateJoinJob.run(conf, TestSupport.params(dir.resolve("out"), "p5-j06", 1), blocks)
    assert(skipped.success, skipped.diagnostics)
    assertEquals(skipped.counter(C.SameSourcePairsSkipped), 2L)
    assertEquals(skipped.counter(C.PairsExpanded), 5L) // 4 cross-source + 1 unknown-source
    assertEquals(skipped.counter(C.CandidatesEmitted), 5L)
    val ids = candidates(skipped).map(c => (c.leftId.takeRight(1), c.rightId.takeRight(1)))
    assertEquals(
      ids.sorted,
      List(("1", "3"), ("1", "4"), ("2", "3"), ("2", "4"), ("5", "6"))
    )
    // control: switched off, every pair is a candidate
    val kept = CandidateJoinJob.run(
      conf,
      TestSupport.params(dir.resolve("out"), "p5-j06", 2),
      blocks,
      skipSameSourcePairs = Some(false)
    )
    assertEquals(kept.counter(C.SameSourcePairsSkipped), 0L)
    assertEquals(kept.counter(C.CandidatesEmitted), 7L)
  }

  test("E2: the configured value and the --skip-same-source-pairs option reach the tasks") {
    val dir = TestSupport.tempDir("p5-j06-opt")
    blockFile(dir)
    val conf = TestSupport.localConf(dir)
    // configuration (JobParams, as core's hadoop.skipSameSourcePairs gives it): off
    val off = TestSupport
      .params(dir.resolve("out"), "p5-j06-opt", 1)
      .copy(skipSameSourcePairs = Some(false))
    val r = CandidateJoinJob.run(conf, off, List(dir.resolve("blocks").toString))
    assertEquals(r.counter(C.SameSourcePairsSkipped), 0L)
    assertEquals(r.counter(C.CandidatesEmitted), 7L)
    // an option beats the configuration; a bad value is refused
    val j05 = dir.resolve("j05")
    Files.createDirectories(j05.resolve("round=00"))
    Files.move(dir.resolve("blocks"), j05.resolve("round=00/blocks"))
    def args(v: String) = Array(
      "--snapshot",
      "dblp.xml.2026-11-01",
      "--run-id",
      TestSupport.runId("p5-j06-opt", 2),
      "--output-base",
      dir.resolve("out2").toString,
      "--j05-output",
      j05.toString,
      "--skip-same-source-pairs",
      v
    )
    assert(
      CandidateJoinJob
        .drive(conf, Cli.parse(args("maybe")))
        .left
        .exists(_.contains("true or false"))
    )
    val viaCli = CandidateJoinJob.drive(conf, Cli.parse(args("true")))
    assertEquals(viaCli.toOption.get.counter(C.SameSourcePairsSkipped), 2L)
  }

  test("E2: core's hadoop.skipSameSourcePairs is read from the configuration and the environment") {
    val on = HadoopSettings.fromEnv(Map.empty).toOption.get
    assertEquals(on.skipSameSourcePairs, true)
    val off = HadoopSettings
      .fromEnv(Map("SCHOLARCHAIN_HADOOP_SKIP_SAME_SOURCE_PAIRS" -> "false"))
      .toOption
      .get
    assertEquals(off.skipSameSourcePairs, false)
    val p = JobParams.fromHadoopConfig(off, "/tmp/b", "s", TestSupport.runId("x"), Map.empty)
    val c = new org.apache.hadoop.conf.Configuration(false)
    p.writeTo(c)
    assertEquals(c.getBoolean("scholarchain.j06.skipSameSourcePairs", true), false)
    assertEquals(JobParams.fromConf(c), p)
  }

  test(
    "E2: J05 records the source of each member, so J06 skips DBLP-DBLP and keeps DBLP-OpenAlex"
  ) {
    val dir = TestSupport.tempDir("p5-j06-chain")
    val conf = TestSupport.localConf(dir)
    val params = TestSupport.params(dir.resolve("out"), "p5-j06-chain", 1)
    val j01 = DblpExtractJob.run(
      conf,
      params,
      List(TestSupport.sample(TestSupport.DblpSyntheticSample).toString)
    )
    val j02 = SourceNormalizeJob.run(
      conf,
      params,
      Map(SourceType.OpenAlex -> Seq(TestSupport.sample("openalex/works_sample.jsonl").toString))
    )
    assert(j01.success && j02.success)
    val both = List(j01, j02)
    val j07 = PublicationTeamJob.run(
      conf,
      params,
      both.map(_.outputPath + "works"),
      both.map(_.outputPath + "author-mentions")
    )
    assert(j07.success, j07.diagnostics)
    val j05 = BlockingKeyJob.run(
      conf,
      params,
      List(j07.outputPath + "mention-blocking-inputs"),
      List(j07.outputPath + "work-blocking-inputs"),
      both.map(_.outputPath + "venues"),
      Nil
    )
    assert(j05.success)
    val dirs = j05.blockDirs.filter(d => new java.io.File(d).isDirectory)
    val members = dirs
      .flatMap(d => TestSupport.lines(d.stripSuffix("/blocks"), "blocks"))
      .map(upickle.default.read[BlockRecord](_))
      .flatMap(_.members)
    assertEquals(members.map(_.source).toSet, Set("dblp", "openalex"))
    val sourceOf = members.map(m => m.entityId -> m.source).toMap
    val on = CandidateJoinJob.run(conf, TestSupport.params(dir.resolve("o1"), "p5-chain", 2), dirs)
    val off = CandidateJoinJob.run(
      conf,
      TestSupport.params(dir.resolve("o2"), "p5-chain", 3),
      dirs,
      skipSameSourcePairs = Some(false)
    )
    assert(on.success && off.success)
    assert(candidates(on).forall(c => sourceOf(c.leftId) != sourceOf(c.rightId)))
    assert(candidates(off).exists(c => sourceOf(c.leftId) == sourceOf(c.rightId)))
    assertEquals(on.counter(C.SameSourcePairsSkipped) > 0, true)
    assertEquals(
      off.counter(C.PairsExpanded) - on.counter(C.PairsExpanded),
      on.counter(C.SameSourcePairsSkipped)
    )
  }

  // ---------------------------------------------------------------- J02 on multi-member gzip

  private def gzipMember(text: String): Array[Byte] = {
    val bytes = new ByteArrayOutputStream()
    val gz = new GZIPOutputStream(bytes)
    gz.write(text.getBytes(StandardCharsets.UTF_8))
    gz.close()
    bytes.toByteArray
  }

  test("J02 reads a multi-member gzip JSONL file (the fetched enrichment shape), all members") {
    val dir = TestSupport.tempDir("p5-gzip")
    def line(n: Int, extra: String = "") =
      "{\"id\":\"https://openalex.org/W" + n + "\",\"title\":\"Work " + n +
        "\",\"doi\":\"https://doi.org/10.1000/gz" + n + "\",\"authorships\":[]" + extra + "}\n"
    // three members, each appended by one flush of the fetcher: 2 + 1 + 2 records
    val members = List(
      line(11) + line(12, ",\"ids\":{\"arxiv\":\"https://arxiv.org/abs/2301.00012\"}"),
      line(13),
      line(14) + line(15)
    )
    val file = dir.resolve("in/works.jsonl.gz")
    TestSupport.writeBytes(file, members.map(gzipMember).reduce(_ ++ _))
    // a single-member control with the same first member decodes with plain gzip
    assertEquals(
      new String(
        new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(gzipMember("x")))
          .readAllBytes(),
        StandardCharsets.UTF_8
      ),
      "x"
    )
    val conf = TestSupport.localConf(dir)
    val params = TestSupport.params(dir.resolve("out"), "p5-gzip", 1)
    val r = SourceNormalizeJob.run(conf, params, Map(SourceType.OpenAlex -> Seq(file.toString)))
    assert(r.success, r.diagnostics)
    assertEquals(r.counter(C.InputRecords), 5L)
    assertEquals(r.counter(C.WorksEmitted), 5L)
    val ws = TestSupport.lines(r.outputPath, "works").map(upickle.default.read[WorkRecord](_))
    assertEquals(ws.map(_.workId).sorted, (11 to 15).map("openalex:W" + _).toList)
    // E5: ids.arxiv becomes a work link of type arxiv; the others have no ids and no link
    val ls = TestSupport.lines(r.outputPath, "work-links").map(upickle.default.read[WorkLink](_))
    assertEquals(
      ls.map(l => (l.workId, l.linkType, l.value)),
      List(("openalex:W12", "arxiv", "https://arxiv.org/abs/2301.00012"))
    )
    assertEquals(TestSupport.rejectReasons(r.outputPath), Nil)
  }
}
