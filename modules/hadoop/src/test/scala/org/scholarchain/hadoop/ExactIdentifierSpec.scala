package org.scholarchain.hadoop

import java.nio.file.Path
import org.scholarchain.core.{
  EntityKind,
  ExactIdentifierGroup,
  GroupMember,
  IdentifierIndexEntry,
  OversizeGroupMember,
  Provenance,
  SchemaVersions,
  SourceType
}

/** J03 and J04 on the outputs of J01 (synthetic DBLP sample) and J02 (OpenAlex, Crossref, ORCID),
  * and on hand-built index files for conflicts and oversize groups.
  */
class ExactIdentifierSpec extends munit.FunSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(600, "s")

  final case class Chain(
      j01: JobResult,
      j02: JobResult,
      j03: JobResult,
      j04: JobResult,
      params: JobParams
  )

  private def chain(attempt: Int, maxBlock: Int = 1000): Chain = {
    val dir = TestSupport.tempDir("exact")
    val params = TestSupport.params(dir.resolve("out"), "exact", attempt, maxBlock = maxBlock)
    val conf = TestSupport.localConf(dir)
    val j01 = DblpExtractJob.run(
      conf,
      params,
      List(TestSupport.sample(TestSupport.DblpSyntheticSample).toString)
    )
    assert(j01.success, j01.diagnostics)
    val j02 = SourceNormalizeJob.run(
      conf,
      params,
      Map(
        SourceType.OpenAlex -> Seq(TestSupport.sample("openalex/works_sample.jsonl").toString),
        SourceType.Crossref -> Seq(TestSupport.sample("crossref/works_sample.jsonl").toString),
        SourceType.Orcid -> Seq(TestSupport.sample("orcid/records_sample.jsonl").toString)
      )
    )
    assert(j02.success, j02.diagnostics)
    val j03 = ExactIdentifierIndexJob.run(
      conf,
      params,
      List(j01.outputPath + "works", j02.outputPath + "works"),
      List(j01.outputPath + "author-mentions", j02.outputPath + "author-mentions"),
      List(j01.outputPath + "researchers", j02.outputPath + "researchers"),
      List(j01.outputPath + "non-person-homepages"),
      List(j01.outputPath + "work-links", j02.outputPath + "work-links")
    )
    assert(j03.success, j03.diagnostics)
    val j04 = ExactIdentifierJoinJob.run(conf, params, List(j03.outputPath + "identifier-index"))
    assert(j04.success, j04.diagnostics)
    List(j01, j02, j03, j04).foreach(r =>
      println(
        "COUNTERS samples " + r.job + " " +
          r.counters
            .filterNot(_._1.contains("@"))
            .toList
            .sortBy(_._1)
            .map { case (k, v) => k + "=" + v }
            .mkString(" ")
      )
    )
    Chain(j01, j02, j03, j04, params)
  }

  private lazy val normal = chain(1)

  private def groups(r: JobResult, dir: String): List[ExactIdentifierGroup] =
    TestSupport.lines(r.outputPath, dir).map(upickle.default.read[ExactIdentifierGroup](_))

  test("J03 indexes every identifier of every entity, with normalized keys and provenance") {
    val r = normal.j03
    val entries = TestSupport
      .lines(r.outputPath, "identifier-index")
      .map(upickle.default.read[IdentifierIndexEntry](_))
    assertEquals(r.counter(C.IndexEntries), entries.size.toLong)
    assertEquals(r.counter(C.DuplicateRecords), 0L)
    assertEquals(r.counter(C.ConflictRecords), 0L)
    assertEquals(r.counter(C.InvalidIdentifiers), 0L)
    assertEquals(r.counter(C.SchemaFailures), 0L)
    assert(entries.forall(_.schemaVersion == 1))
    assert(
      entries.forall(e =>
        Set("doi", "orcid", "dblp", "openalex", "dblpname", "arxiv").contains(e.namespace)
      )
    )
    assert(entries.forall(e => e.identifierKey.startsWith(e.namespace + ":")))
    assert(entries.forall(_.provenance.runId == normal.params.runId))
    assert(entries.forall(_.provenance.policyVersion == PolicyVersions.J03))
    // the DOI of the node2vec paper is indexed for a DBLP work, an OpenAlex work and a Crossref work
    val doi = entries.filter(_.identifierKey == "doi:10.1145/2939672.2939754")
    assertEquals(
      doi.map(_.entityId).toSet,
      Set("dblp:conf/synthetic/GroverL16", "openalex:W2962756421", "doi:10.1145/2939672.2939754")
    )
    assertEquals(
      doi.map(_.provenance.sourceDataset).toSet,
      Set(SourceType.Dblp, SourceType.OpenAlex, SourceType.Crossref)
    )
    assert(doi.forall(_.entityKind == EntityKind.WorkEntity))
  }

  test("J04: exact matches across datasets and no conflicts on the samples") {
    val r = normal.j04
    val matches = groups(r, "exact-matches")
    assertEquals(r.counter(C.ExactMatchGroups), matches.size.toLong)
    assertEquals(r.counter(C.ExactConflictGroups), 0L)
    val byKey = matches.map(g => g.identifierKey -> g).toMap
    // five DOIs shared by the DBLP, OpenAlex and Crossref works
    val dois = matches.filter(_.namespace == "doi")
    assertEquals(dois.size, 5)
    assert(dois.forall(_.memberCount == 3))
    assert(
      dois.forall(
        _.sourceDatasets == List(SourceType.Crossref, SourceType.Dblp, SourceType.OpenAlex)
      )
    )
    // ORCIDs shared by DBLP/OpenAlex mentions and the ORCID researcher
    val lecun = byKey("orcid:0000-0002-1992-2684")
    assertEquals(
      lecun.members.groupBy(_.entityKind).view.mapValues(_.size).toMap,
      Map[EntityKind, Int](EntityKind.MentionEntity -> 2, EntityKind.ResearcherEntity -> 1)
    )
    assert(
      lecun.members
        .contains(GroupMember(EntityKind.ResearcherEntity, "orcid:0000-0002-1992-2684"))
    )
    assertEquals(
      lecun.sourceDatasets,
      List(SourceType.Dblp, SourceType.OpenAlex, SourceType.Orcid)
    )
    // an OpenAlex author ID shared by two OpenAlex mentions (Hinton)
    assertEquals(
      byKey("openalex:A5108093963").members.map(_.entityKind),
      List[EntityKind](EntityKind.MentionEntity, EntityKind.MentionEntity)
    )
    assert(matches.forall(_.provenance.runId == normal.params.runId))
    assert(
      matches.forall(g =>
        g.members == g.members.sortBy(m => m.entityKind.wire + "\u0000" + m.entityId)
      )
    )
    assertEquals(r.counter("UNMATCHED_KEYS") > 0, true)
    // 5 DOIs + 6 ORCIDs + 1 OpenAlex author, and the dblpname groups (E1): "Aditya Grover" (a
    // mention and the person homepage), "Geoffrey E. Hinton" (two mentions) and "Yoshua Bengio"
    // (the two mentions of one work, which clustering later keeps apart as a same-work pair)
    assertEquals(
      matches.groupBy(_.namespace).view.mapValues(_.size).toMap,
      Map("doi" -> 5, "orcid" -> 6, "openalex" -> 1, "dblpname" -> 3)
    )
    assertEquals(
      matches.filter(_.namespace == "dblpname").map(_.identifierKey).sorted,
      List(
        "dblpname:Aditya Grover",
        "dblpname:Geoffrey E. Hinton",
        "dblpname:Yoshua Bengio"
      )
    )
    assertEquals(matches.size, 15)
  }

  test("a repeated run gives logically equivalent J03 and J04 output") {
    val again = chain(2)
    def canon(c: Chain, job: JobResult, dir: String) =
      TestSupport.lines(job.outputPath, dir).map(_.replace(c.params.runId, "RUN")).sorted
    assertEquals(
      canon(again, again.j03, "identifier-index"),
      canon(normal, normal.j03, "identifier-index")
    )
    assertEquals(
      canon(again, again.j04, "exact-matches"),
      canon(normal, normal.j04, "exact-matches")
    )
    assertEquals(
      again.j04.counters.filterNot(_._1.contains("@")),
      normal.j04.counters.filterNot(_._1.contains("@"))
    )
  }

  // ---- hand-built index entries -----------------------------------------------------------

  private def prov(source: SourceType, id: String): Provenance =
    Provenance(source, "snap", id, TestSupport.runId("x"), "p", SchemaVersions.Records)

  private def entry(
      identifier: String,
      kind: String,
      id: String,
      all: List[String],
      source: SourceType = SourceType.Dblp
  ) =
    upickle.default.write(
      IdentifierIndexEntry(
        1,
        identifier,
        identifier.takeWhile(_ != ':'),
        EntityKind.fromWire(kind).get,
        id,
        all,
        prov(source, id)
      )
    )

  private def runJoin(lines: List[String], maxBlock: Int): (JobResult, Path) = {
    val dir = TestSupport.tempDir("join")
    val in = TestSupport.write(dir.resolve("index/part-0.jsonl"), lines.mkString("\n") + "\n")
    val params = TestSupport.params(dir.resolve("out"), "join", 1, maxBlock = maxBlock)
    (ExactIdentifierJoinJob.run(TestSupport.localConf(dir), params, List(in.toString)), dir)
  }

  private val Orcid = "orcid:0000-0002-1825-0097"

  test(
    "J04: two DBLP persons that share an ORCID but have different DBLP keys are an exact conflict"
  ) {
    val (r, _) = runJoin(
      List(
        entry(Orcid, "RESEARCHER", "dblp:homepages/a/A", List("dblp:homepages/a/A", Orcid)),
        entry(Orcid, "RESEARCHER", "dblp:homepages/b/B", List("dblp:homepages/b/B", Orcid)),
        entry(Orcid, "RESEARCHER", Orcid, List(Orcid), SourceType.Orcid)
      ),
      1000
    )
    assert(r.success, r.diagnostics)
    assertEquals(r.counter(C.ExactConflictGroups), 1L)
    assertEquals(r.counter(C.ExactMatchGroups), 0L)
    assertEquals(r.counter(C.ConflictRecords), 1L)
    val g = groups(r, "exact-conflicts").head
    assertEquals(g.conflictNamespaces, List("dblp"))
    assertEquals(g.memberCount, 3)
    assertEquals(groups(r, "exact-matches"), Nil)
  }

  test(
    "J04: works that share a DOI but carry different OpenAlex IDs conflict; a mention is not compared with a researcher"
  ) {
    val doi = "doi:10.1145/abc.1"
    val (r, _) = runJoin(
      List(
        entry(doi, "WORK", "openalex:W1", List("openalex:W1", doi), SourceType.OpenAlex),
        entry(doi, "WORK", "openalex:W2", List("openalex:W2", doi), SourceType.OpenAlex),
        entry(Orcid, "MENTION", "sc-mention:v1:" + "a" * 64, List(Orcid)),
        entry(Orcid, "RESEARCHER", "dblp:homepages/a/A", List("dblp:homepages/a/A", Orcid))
      ),
      1000
    )
    assertEquals(r.counter(C.ExactConflictGroups), 1L)
    assertEquals(r.counter(C.ExactMatchGroups), 1L)
    assertEquals(groups(r, "exact-conflicts").head.conflictNamespaces, List("openalex"))
    assertEquals(groups(r, "exact-matches").head.identifierKey, Orcid)
  }

  test(
    "J04: a single entity per identifier is not a match (counted), a malformed line is rejected"
  ) {
    val (r, _) = runJoin(
      List(entry(Orcid, "RESEARCHER", Orcid, List(Orcid), SourceType.Orcid), "{broken"),
      1000
    )
    assertEquals(r.counter("UNMATCHED_KEYS"), 1L)
    assertEquals(r.counter(C.ExactMatchGroups), 0L)
    assertEquals(r.counter(C.SchemaFailures), 1L)
    assertEquals(TestSupport.rejectReasons(r.outputPath), List("schema_failure"))
  }

  private def mention(c: Char): String = "sc-mention:v1:" + c.toString * 64

  test(
    "J04 with maxBlockSize 2: an oversize group is bounded, flagged, and written to exact-truncated, never exact-matches (P4-1)"
  ) {
    val members =
      (1 to 5).map(i => entry(Orcid, "MENTION", "sc-mention:v1:" + (i.toString * 64), List(Orcid)))
    val (r, _) = runJoin(members.toList, 2)
    assert(r.success, r.diagnostics)
    assertEquals(r.counter(C.OversizeBlocks), 1L)
    assertEquals(r.counter(C.LargestBlock), 5L)
    assertEquals(groups(r, "exact-matches"), Nil)
    assertEquals(r.counter(C.ExactMatchGroups), 0L)
    assertEquals(r.counter("EXACT_TRUNCATED_GROUPS"), 1L)
    val g = groups(r, "exact-truncated").head
    assert(g.truncated)
    assertEquals(g.memberCount, 5)
    assertEquals(g.members.size, 2)
    // the kept members are the two smallest by byte order, whatever the arrival order
    assertEquals(
      g.members.map(_.entityId),
      List("sc-mention:v1:" + "1" * 64, "sc-mention:v1:" + "2" * 64)
    )
    val overflow = TestSupport
      .lines(r.outputPath, "oversize-groups")
      .map(upickle.default.read[OversizeGroupMember](_))
    assertEquals(
      overflow.map(_.entityId).sorted,
      List("3", "4", "5").map(c => "sc-mention:v1:" + c * 64)
    )
    // nothing is lost: kept plus overflow is the whole group
    assertEquals(g.members.size + overflow.size, 5)
  }

  test(
    "J04 finding 1: a cap that pushes the researchers out never publishes the group as an exact match"
  ) {
    // ORCID X is held by mentions m1, m2 and by researchers a, b. Members sort as m1, m2, a, b, so a
    // cap of 2 keeps {m1, m2}; the group must not reach exact-matches/.
    val a = "dblp:homepages/a/A"
    val b = "dblp:homepages/b/B"
    val (r, _) = runJoin(
      List(
        entry(Orcid, "MENTION", mention('1'), List(Orcid)),
        entry(Orcid, "MENTION", mention('2'), List(Orcid)),
        entry(Orcid, "RESEARCHER", a, List(a, Orcid)),
        entry(Orcid, "RESEARCHER", b, List(b, Orcid))
      ),
      2
    )
    assert(r.success, r.diagnostics)
    assertEquals(groups(r, "exact-matches"), Nil)
    val t = groups(r, "exact-truncated")
    assertEquals(t.size, 1)
    assertEquals(t.head.memberCount, 4)
    assert(t.head.truncated)
    assertEquals(r.counter(C.ExactMatchGroups), 0L)
    assertEquals(r.counter("EXACT_TRUNCATED_GROUPS"), 1L)
  }

  test(
    "J04: a group over the cap whose listed members clash is an exact conflict, truncated flagged"
  ) {
    // three works on one DOI with disjoint OpenAlex IDs; cap 2 lists the first two
    val doi = "doi:10.1145/abc.1"
    val (r, _) = runJoin(
      List(
        entry(doi, "WORK", "openalex:W1", List("openalex:W1", doi), SourceType.OpenAlex),
        entry(doi, "WORK", "openalex:W2", List("openalex:W2", doi), SourceType.OpenAlex),
        entry(doi, "WORK", "openalex:W3", List("openalex:W3", doi), SourceType.OpenAlex)
      ),
      2
    )
    assert(r.success, r.diagnostics)
    assertEquals(groups(r, "exact-matches"), Nil)
    assertEquals(groups(r, "exact-truncated"), Nil)
    val g = groups(r, "exact-conflicts").head
    assert(g.truncated)
    assertEquals(g.memberCount, 3)
    assertEquals(g.conflictNamespaces, List("openalex"))
    assertEquals(r.counter(C.ExactMatchGroups), 0L)
    assertEquals(r.counter(C.ExactConflictGroups), 1L)
    assertEquals(r.counter("EXACT_TRUNCATED_GROUPS"), 0L)
  }

  test(
    "J04: a duplicate of an evicted member counts as DUPLICATE_RECORDS only, with no second oversize line (P4-1)"
  ) {
    // members 1..4, cap 2: 3 and 4 go to oversize-groups. Member 3 and member 1 arrive twice.
    val lines = List(
      entry(Orcid, "MENTION", mention('1'), List(Orcid)),
      entry(Orcid, "MENTION", mention('2'), List(Orcid)),
      entry(Orcid, "MENTION", mention('3'), List(Orcid)),
      entry(Orcid, "MENTION", mention('3'), List(Orcid)),
      entry(Orcid, "MENTION", mention('1'), List(Orcid)),
      entry(Orcid, "MENTION", mention('4'), List(Orcid))
    )
    val (r, _) = runJoin(lines, 2)
    assert(r.success, r.diagnostics)
    assertEquals(r.counter(C.DuplicateRecords), 2L)
    val overflow = TestSupport
      .lines(r.outputPath, "oversize-groups")
      .map(upickle.default.read[OversizeGroupMember](_))
    assertEquals(overflow.map(_.entityId).sorted, List(mention('3'), mention('4')))
    val g = groups(r, "exact-truncated").head
    assertEquals(g.memberCount, 4) // not 5 or 6: duplicates are not members
    assertEquals(g.members.map(_.entityId), List(mention('1'), mention('2')))
    assertEquals(r.counter(C.LargestBlock), 4L)
  }

  test("J09 exports J04's exact-truncated groups as a dataset of their own (P4-1)") {
    val (j04, dir) = runJoin(
      (1 to 4)
        .map(i => entry(Orcid, "MENTION", mention(("0".head + i).toChar), List(Orcid)))
        .toList,
      2
    )
    assert(j04.success, j04.diagnostics)
    val conf = TestSupport.localConf(dir)
    val in =
      GraphCandidateExportJob.inputs(conf, None, None, Some(j04.outputPath), None, None, None, Nil)
    assertEquals(
      in.byDataset.keySet,
      Set(
        "exact-identifier-truncated",
        "exact-identifier-oversize-members"
      )
    )
    val params = TestSupport.params(dir.resolve("out"), "truncated-j09", 1, maxBlock = 2)
    val r = GraphCandidateExportJob.run(conf, params, in)
    assert(r.success, r.diagnostics)
    assertEquals(r.counter(C.ExportedPrefix + "EXACT_IDENTIFIER_TRUNCATED"), 1L)
    assertEquals(r.counter(C.ExportedPrefix + "EXACT_IDENTIFIER_GROUPS"), 0L)
    assertEquals(r.counter(C.ExportedPrefix + "EXACT_IDENTIFIER_OVERSIZE_MEMBERS"), 2L)
  }

  test("J03 counts a duplicate input and a conflicting copy, and skips derived IDs") {
    val dir = TestSupport.tempDir("j03dup")
    val works =
      TestSupport.sample("openalex/works_sample.jsonl") // not WorkRecord lines: use a crafted file
    val prov0 = Provenance(SourceType.Dblp, "snap", "conf/x/A", TestSupport.runId("x"), "p", 1)
    def work(ids: List[String]) =
      upickle.default.write(
        org.scholarchain.core
          .WorkRecord(1, "dblp:conf/x/A", "T", Some(2020), None, "inproceedings", ids, prov0)
      )
    val derived = "sc-work:v1:" + "b" * 64
    val file = TestSupport.write(
      dir.resolve("works/part-0.jsonl"),
      List(
        work(List("dblp:conf/x/A", "doi:10.1000/a1b2")),
        work(List("dblp:conf/x/A", "doi:10.1000/a1b2")), // identical copy: duplicate
        work(List("dblp:conf/x/A", "doi:10.1000/a1b2", derived)), // different set: conflict
        "{\"not\":\"a work\"}"
      ).mkString("\n") + "\n"
    )
    assert(works != null)
    val params = TestSupport.params(dir.resolve("out"), "j03dup")
    val r =
      ExactIdentifierIndexJob.run(TestSupport.localConf(dir), params, List(file.toString), Nil, Nil)
    assert(r.success, r.diagnostics)
    assertEquals(r.counter(C.SchemaFailures), 1L)
    assertEquals(r.counter("SKIPPED_DERIVED_IDENTIFIERS"), 1L)
    // entries: dblp:conf/x/A and doi (each twice: 2 identical copies + the changed one -> 1 duplicate, 1 conflict)
    assertEquals(r.counter(C.DuplicateRecords), 2L)
    assertEquals(r.counter(C.ConflictRecords), 2L)
    assertEquals(r.counter(C.IndexEntries), 2L)
    assertEquals(
      TestSupport.rejectReasons(r.outputPath),
      List("conflicting_index_entry", "duplicate_index_entry", "schema_failure")
    )
  }
}
