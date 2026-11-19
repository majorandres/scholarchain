package org.scholarchain.tests

import java.io.File
import java.nio.file.{Files, Path}
import org.scholarchain.core.{SourceType, WorkRecord}
import org.scholarchain.hadoop.{
  C,
  DblpExtractJob,
  ExactIdentifierIndexJob,
  ExactIdentifierJoinJob,
  JobResult,
  SourceNormalizeJob
}
import org.scholarchain.tests.AdvSupport.*

/** Requirement ADV-4 (phase-04 spec gate, wave 2): duplicate IDs and conflicting identifiers.
  *
  *   - the same DBLP key twice (identical, and with differing content) is a counted duplicate or
  *     conflict, and the kept version does not depend on file order;
  *   - the same DOI or ORCID on several records across DBLP, OpenAlex, Crossref and ORCID forms an
  *     exact-match group; conflicting authoritative IDs (two DBLP persons with one ORCID, two
  *     OpenAlex works with one DOI) land in `exact-conflicts` and are never merged (J04).
  */
class DuplicateIdentifierSpec extends SerialSuite {

  override val munitTimeout: scala.concurrent.duration.Duration =
    scala.concurrent.duration.Duration(900, "s")

  private val orcidX = "0000-0002-1825-0097"
  private val orcidY = "0000-0003-0847-1029"

  /** Keys that occur twice with the same mdate and different content: the tie-break decides. */
  private val Ties = 20

  private def rec(tpe: String, key: String, mdate: String, body: String): String =
    "<" + tpe + " mdate=\"" + mdate + "\" key=\"" + key + "\">" + body + "</" + tpe + ">"

  private def paper(
      key: String,
      title: String,
      authors: String,
      ee: List[String] = Nil,
      mdate: String = "2024-01-01"
  ): String =
    rec(
      "inproceedings",
      key,
      mdate,
      authors + "<title>" + title + "</title><booktitle>DUP</booktitle><year>2020</year>" +
        ee.map(e => "<ee>" + e + "</ee>").mkString
    )

  private def au(name: String, orcid: Option[String] = None): String =
    "<author" + orcid.map(o => " orcid=\"" + o + "\"").getOrElse("") + ">" + name + "</author>"

  // file a.xml and file b.xml are both inputs of J01
  private val fileA: List[String] = List(
    paper("conf/dup/Same", "Same everywhere", au("S One") + au("S Two")),
    paper("conf/dup/Same", "Same everywhere", au("S One") + au("S Two")), // twice in one file
    paper("conf/dup/Diff", "Differing content A", au("D One"), Nil, "2024-01-01"),
    paper("conf/dup/Mdate", "Old version", au("M One"), Nil, "2023-01-01"),
    paper(
      "conf/dup/DoiA",
      "Shared DOI A",
      au("Wei Wang 0001", Some(orcidX)),
      List("https://doi.org/10.9999/Shared")
    ),
    paper("conf/dup/Ok", "Agreeing DOI", au("O One"), List("https://doi.org/10.8888/ok")),
    rec(
      "www",
      "homepages/dup/a/Alpha",
      "2024-01-01",
      au("Alpha Person") + "<url>https://orcid.org/" + orcidY + "</url>"
    )
  ) ++ (1 to Ties).map(i => paper("conf/dup/Tie" + i, "Tie A " + i, au("T " + i)))
  private val fileB: List[String] = List(
    paper("conf/dup/Same", "Same everywhere", au("S One") + au("S Two")),
    paper("conf/dup/Diff", "Differing content B", au("D One"), Nil, "2024-01-01"),
    paper("conf/dup/Mdate", "New version", au("M One"), Nil, "2025-06-01"),
    paper(
      "conf/dup/DoiB",
      "Shared DOI B",
      au("Wei Wang 0002", Some(orcidX)),
      List("http://dx.doi.org/10.9999/SHARED")
    ),
    rec(
      "www",
      "homepages/dup/b/Beta",
      "2024-01-01",
      au("Beta Person") + "<url>https://orcid.org/" + orcidY + "</url>"
    )
  ) ++ (1 to Ties).map(i => paper("conf/dup/Tie" + i, "Tie B " + i, au("T " + i)))

  private def openAlexLine(
      id: String,
      doi: String,
      title: String,
      authorId: String,
      orcid: Option[String]
  ): String =
    ujson
      .Obj(
        "id" -> ("https://openalex.org/" + id),
        "doi" -> ("https://doi.org/" + doi),
        "title" -> title,
        "publication_year" -> 2020,
        "type" -> "article",
        "authorships" -> ujson.Arr(
          ujson.Obj(
            "author" -> ujson.Obj(
              "id" -> ("https://openalex.org/" + authorId),
              "display_name" -> "Wei Wang",
              "orcid" -> orcid.map(o => ujson.Str("https://orcid.org/" + o)).getOrElse(ujson.Null)
            ),
            "institutions" -> ujson.Arr()
          )
        )
      )
      .render()

  private val openAlex: List[String] = List(
    openAlexLine("W1", "10.9999/shared", "OpenAlex one", "A1", Some(orcidX)),
    openAlexLine("W2", "10.9999/SHARED", "OpenAlex two", "A2", None), // same DOI, other ID
    openAlexLine("W3", "10.8888/ok", "OpenAlex agrees", "A3", None),
    openAlexLine("W3", "10.8888/ok", "OpenAlex agrees", "A3", None), // identical duplicate
    openAlexLine("W4", "10.7777/changed", "First wording", "A4", None),
    openAlexLine("W4", "10.7777/changed", "Second wording", "A4", None) // same ID, other content
  )

  private def crossrefLine(doi: String, title: String): String =
    ujson
      .Obj(
        "DOI" -> doi,
        "title" -> ujson.Arr(title),
        "author" -> ujson.Arr(
          ujson.Obj("given" -> "C", "family" -> "Author", "sequence" -> "first")
        ),
        "container-title" -> ujson.Arr("Crossref Journal"),
        "issued" -> ujson.Obj("date-parts" -> ujson.Arr(ujson.Arr(2020))),
        "type" -> "journal-article"
      )
      .render()

  private val crossref: List[String] =
    List(
      crossrefLine("10.8888/ok", "Crossref agrees"),
      crossrefLine("10.9999/shared", "Crossref shared")
    )

  private def orcidLine(id: String, givenName: String, family: String): String =
    ujson
      .Obj(
        "orcid" -> id,
        "given_names" -> givenName,
        "family_name" -> family,
        "affiliation_names" -> ujson.Arr()
      )
      .render()

  private val orcids: List[String] = List(orcidLine(orcidX, "Josiah", "Carberry"))

  private def lineFile(dir: Path, name: String, ls: List[String]): String =
    writeUtf8(dir.resolve("in").resolve(name), ls.mkString("\n") + "\n").toString

  private def exists(r: JobResult, dirs: String*): List[String] =
    dirs.filter(d => new File(r.outputPath, d).isDirectory).map(r.outputPath + _).toList

  final case class Pipe(
      j01: JobResult,
      j02: JobResult,
      j03: JobResult,
      j04: JobResult,
      runId: String
  )

  private def pipe(label: String, swap: Boolean, maxBlock: Int = 1000): Pipe = {
    val dir = tempDir("dup-" + label)
    val a = writeLatin1(dir.resolve("in").resolve("a.xml"), dblpDocument(fileA*)).toString
    val b = writeLatin1(dir.resolve("in").resolve("b.xml"), dblpDocument(fileB*)).toString
    // the same stage and attempt give the same run ID in every pipeline, so outputs are comparable
    val p = params(dir, "dup", maxBlock = maxBlock)
    val conf = localConf(dir)
    // P4-23: two inputs need one label each (here the same fixture label for both)
    val inputs = if (swap) List(b, a) else List(a, b)
    val j01 = ok(
      DblpExtractJob.run(conf, p, inputs, inputLabels = inputs.map(_ => DblpFixtureLabel))
    )
    val j02 = ok(
      SourceNormalizeJob.run(
        conf,
        p,
        Map(
          SourceType.OpenAlex -> List(lineFile(dir, "oa.jsonl", openAlex)),
          SourceType.Crossref -> List(lineFile(dir, "cr.jsonl", crossref)),
          SourceType.Orcid -> List(lineFile(dir, "or.jsonl", orcids))
        )
      )
    )
    val j03 = ok(
      ExactIdentifierIndexJob.run(
        conf,
        p,
        exists(j01, "works") ++ exists(j02, "works"),
        exists(j01, "author-mentions") ++ exists(j02, "author-mentions"),
        exists(j01, "researchers") ++ exists(j02, "researchers")
      )
    )
    val j04 = ok(ExactIdentifierJoinJob.run(conf, p, List(j03.outputPath + "identifier-index")))
    Pipe(j01, j02, j03, j04, p.runId)
  }

  private lazy val normal: Pipe = pipe("normal", swap = false)
  private lazy val swapped: Pipe = pipe("swapped", swap = true)

  private def works(r: JobResult): Map[String, WorkRecord] =
    read[WorkRecord](r, "works").map(w => w.workId -> w).toMap

  test(
    "ADV-4.01 the same DBLP key three times (identical): one work, two duplicates, mentions not tripled"
  ) {
    val r = normal.j01
    assertEquals(works(r).keys.count(_ == "dblp:conf/dup/Same"), 1)
    assertEquals(lines(r, "author-mentions").count(_.contains("conf/dup/Same")), 2)
    val dups = rejects(r, "duplicate_record").filter(v => srcId(v) == List("conf/dup/Same"))
    assertEquals(dups.size, 2)
    assertEquals(r.counter(C.DuplicateRecords), 2L)
  }

  test(
    "ADV-4.02 the same key with different content and mdate: the later mdate wins, conflict counted"
  ) {
    val r = normal.j01
    assertEquals(works(r)("dblp:conf/dup/Mdate").title, "New version")
    val c = rejects(r, "conflicting_record").filter(v => srcId(v) == List("conf/dup/Mdate"))
    assertEquals(c.size, 1)
  }

  test("ADV-4.03 the same key with different content and the same mdate: deterministic tie-break") {
    val a = works(normal.j01)("dblp:conf/dup/Diff").title
    val b = works(swapped.j01)("dblp:conf/dup/Diff").title
    assert(Set("Differing content A", "Differing content B").contains(a))
    assertEquals(a, b, "the kept version must not depend on the order of the input files")
    (1 to Ties).foreach { i =>
      val k = "dblp:conf/dup/Tie" + i
      val t = works(normal.j01)(k).title
      assert(t == "Tie A " + i || t == "Tie B " + i, t)
      assertEquals(works(swapped.j01)(k).title, t, k + " depends on the file order")
    }
    // Diff, Mdate and the ties: one conflict each, none lost
    assertEquals(normal.j01.counter(C.ConflictRecords), (2 + Ties).toLong)
    assertEquals(rejects(normal.j01, "conflicting_record").size, 2 + Ties)
  }

  test("ADV-4.04 file order does not change any J01 output (run ID masked)") {
    assertEquals(
      normal.j01.counters.filterNot(_._1.contains("@")),
      swapped.j01.counters.filterNot(_._1.contains("@"))
    )
    List("works", "author-mentions", "researchers", "venues", "source-record-details").foreach {
      d =>
        assertEquals(masked(swapped.j01, swapped.runId, d), masked(normal.j01, normal.runId, d), d)
    }
    assertEquals(dirs(swapped.j01), dirs(normal.j01))
    dirs(normal.j01).filter(_.startsWith("rejects/")).foreach { d =>
      assertEquals(masked(swapped.j01, swapped.runId, d), masked(normal.j01, normal.runId, d), d)
    }
  }

  test(
    "ADV-4.05 J02: an identical OpenAlex line twice is a duplicate; a changed line is a conflict"
  ) {
    val r = normal.j02
    assertEquals(r.counter(C.DuplicateRecords), 1L)
    assertEquals(r.counter(C.ConflictRecords), 1L)
    assertEquals(rejects(r, "duplicate_record").size, 1)
    assertEquals(rejects(r, "conflicting_record").size, 1)
    assertEquals(works(r).count(_._1 == "openalex:W3"), 1)
    assertEquals(works(r).count(_._1 == "openalex:W4"), 1)
  }

  test(
    "ADV-4.06 one DOI on DBLP, OpenAlex and Crossref works, case-insensitive: one group of 3 sources"
  ) {
    val g = Out.groups(normal.j04, "exact-matches").find(_.identifier == "doi:10.8888/ok").get
    assertEquals(g.sourceDatasets, List("crossref", "dblp", "openalex"))
    assertEquals(g.memberCount, 3)
    assertEquals(
      g.members.toSet,
      Set(("WORK", "dblp:conf/dup/Ok"), ("WORK", "openalex:W3"), ("WORK", "doi:10.8888/ok"))
    )
    assertEquals(g.conflictNamespaces, Nil)
  }

  test("ADV-4.07 DOI spellings differing only in case/host form one identifier key") {
    val keys = Out.index(normal.j03).map(_._1).filter(_.startsWith("doi:10.9999/"))
    assertEquals(keys.distinct, List("doi:10.9999/shared"))
    assert(!Out.index(normal.j03).exists(_._1.contains("SHARED")))
  }

  test(
    "ADV-4.08 one DOI with different DBLP keys and different OpenAlex IDs is an exact CONFLICT, not a match"
  ) {
    val matches = Out.groups(normal.j04, "exact-matches").map(_.identifier)
    val conflicts = Out.groups(normal.j04, "exact-conflicts")
    assert(!matches.contains("doi:10.9999/shared"), "conflicting works must not be matched")
    val g = conflicts.find(_.identifier == "doi:10.9999/shared").get
    assertEquals(g.conflictNamespaces, List("dblp", "openalex"))
    assertEquals(g.memberCount, 5) // DoiA, DoiB, W1, W2, doi:10.9999/shared
    assert(g.members.forall(_._1 == "WORK"))
    assertEquals(normal.j04.counter(C.ExactConflictGroups), conflicts.size.toLong)
  }

  test(
    "ADV-4.09 two DBLP persons that share one ORCID are an exact conflict in the dblp namespace"
  ) {
    val conflicts = Out.groups(normal.j04, "exact-conflicts")
    val g = conflicts.find(_.identifier == "orcid:" + orcidY).get
    assertEquals(g.conflictNamespaces, List("dblp"))
    assertEquals(
      g.members.map(_._2).toSet,
      Set("dblp:homepages/dup/a/Alpha", "dblp:homepages/dup/b/Beta")
    )
    assert(!Out.groups(normal.j04, "exact-matches").exists(_.identifier == "orcid:" + orcidY))
  }

  test(
    "ADV-4.10 one ORCID on DBLP mentions, an OpenAlex mention and an ORCID record is one match group"
  ) {
    val g = Out.groups(normal.j04, "exact-matches").find(_.identifier == "orcid:" + orcidX).get
    val kinds = g.members.groupBy(_._1).view.mapValues(_.size).toMap
    assertEquals(kinds, Map("MENTION" -> 3, "RESEARCHER" -> 1))
    assertEquals(g.sourceDatasets, List("dblp", "openalex", "orcid"))
    assertEquals(g.conflictNamespaces, Nil)
  }

  test(
    "ADV-4.11 E1: an ID-less mention gets no external-ID entry, only its exact dblpname key; non-DBLP mentions get none"
  ) {
    val mentionsAll = read[org.scholarchain.core.AuthorMention](normal.j01, "author-mentions") ++
      read[org.scholarchain.core.AuthorMention](normal.j02, "author-mentions")
    val entries = Out.index(normal.j03).filter(_._2 == "MENTION")
    val mentionsWithoutId = mentionsAll
      .filter(m => m.externalIds.isEmpty && m.provenance.sourceDataset == SourceType.Dblp)
    assert(mentionsWithoutId.nonEmpty)
    // no ID is fabricated: an ID-less DBLP mention has exactly one entry, its dblpname key
    mentionsWithoutId.foreach { m =>
      val keys = entries.filter(_._3 == m.mentionId).map(_._1)
      assertEquals(keys, List("dblpname:" + m.rawName), "mention " + m.mentionId)
    }
    // one dblpname key per DBLP mention: the name is the raw dblp name, suffix kept
    val dblpMentions = mentionsAll.filter(_.provenance.sourceDataset == SourceType.Dblp)
    dblpMentions.foreach { m =>
      val names = entries.filter(e => e._3 == m.mentionId && e._1.startsWith("dblpname:"))
      assertEquals(names.map(_._1), List("dblpname:" + m.rawName), "mention " + m.mentionId)
    }
    // no dblpname key for an OpenAlex mention, whatever its display name
    val nonDblp = mentionsAll.filterNot(_.provenance.sourceDataset == SourceType.Dblp)
    assert(nonDblp.nonEmpty)
    nonDblp.foreach { m =>
      assert(!entries.exists(e => e._3 == m.mentionId && e._1.startsWith("dblpname:")), m.mentionId)
    }
    // the OpenAlex "Wei Wang" does not join the DBLP "Wei Wang 0001/0002": nothing is merged by name
    val ww = Out.groups(normal.j04, "exact-matches").map(_.identifier)
    assert(!ww.contains("dblpname:Wei Wang"))
    assertEquals(normal.j03.counter(C.DblpnameMentionKeys), dblpMentions.size.toLong)
    assertEquals(normal.j03.counter(C.DblpnameExcludedMentionNames), 0L)
    // the two DBLP Wei Wang mentions carry the same ORCID: they are grouped by ORCID, with their
    // distinct names (suffix 0001 / 0002) untouched
    val names = read[org.scholarchain.core.AuthorMention](normal.j01, "author-mentions")
      .filter(_.externalIds.contains("orcid:" + orcidX))
      .map(_.rawName)
      .sorted
    assertEquals(names, List("Wei Wang 0001", "Wei Wang 0002"))
  }

  test(
    "ADV-4.11b E1: a non-person (disambiguation) name gets no dblpname key; a person homepage and a mention with the exact name share one"
  ) {
    val dir = tempDir("dup-np")
    val p = params(dir, "dup-np")
    val conf = localConf(dir)
    val f = writeLatin1(
      dir.resolve("in").resolve("np.xml"),
      dblpDocument(
        paper("conf/dup/N1", "Np one", au("Pin Chen") + au("Real Person")),
        rec("www", "homepages/dup/c/Chen", "2024-01-01", au("Pin Chen") + "<title>Home</title>")
          .replace("<www ", "<www publtype=\"disambiguation\" "),
        rec("www", "homepages/dup/r/Real", "2024-01-01", au("Real Person") + "<title>Home</title>")
      )
    ).toString
    val j01 = ok(DblpExtractJob.run(conf, p, List(f), inputLabels = List(DblpFixtureLabel)))
    val j03 = ok(
      ExactIdentifierIndexJob.run(
        conf,
        p,
        Nil,
        List(j01.outputPath + "author-mentions"),
        List(j01.outputPath + "researchers"),
        List(j01.outputPath + "non-person-homepages")
      )
    )
    val keys = Out.index(j03).map(_._1)
    assert(!keys.contains("dblpname:Pin Chen"), "disambiguation name must not be indexed")
    assertEquals(j03.counter(C.DblpnameExcludedMentionNames), 1L)
    assertEquals(keys.count(_ == "dblpname:Real Person"), 2) // the mention and the homepage
    val j04 = ok(ExactIdentifierJoinJob.run(conf, p, List(j03.outputPath + "identifier-index")))
    val g = Out.groups(j04, "exact-matches").find(_.identifier == "dblpname:Real Person").get
    assertEquals(g.members.map(_._1).sorted, List("MENTION", "RESEARCHER"))
  }

  test("ADV-4.12 every identifier key appears in exactly one of exact-matches / exact-conflicts") {
    val m = Out.groups(normal.j04, "exact-matches").map(_.identifier)
    val c = Out.groups(normal.j04, "exact-conflicts").map(_.identifier)
    assertEquals(m.toSet.intersect(c.toSet), Set.empty[String])
    assertEquals(m.size, m.distinct.size)
    assertEquals(c.size, c.distinct.size)
  }

  test("ADV-4.13 J04 is order independent: swapped DBLP file order gives the same groups") {
    def canon(p: Pipe, d: String) =
      Out
        .groups(p.j04, d)
        .map(g => (g.identifier, g.members.sorted, g.conflictNamespaces))
        .sortBy(_._1)
    assertEquals(canon(swapped, "exact-matches"), canon(normal, "exact-matches"))
    assertEquals(canon(swapped, "exact-conflicts"), canon(normal, "exact-conflicts"))
  }

  test("ADV-4.14 J03 fed the same works twice reports duplicate_index_entry and keeps one entry") {
    val dir = tempDir("dup-j03")
    val p = params(dir, "dup-j03")
    val conf = localConf(dir)
    val j01 = normal.j01
    // a byte copy of the works directory is a second input location
    val copy = dir.resolve("works-copy")
    Files.createDirectories(copy)
    new File(j01.outputPath, "works").listFiles().filter(_.getName.endsWith(".gz")).foreach { f =>
      Files.copy(f.toPath, copy.resolve(f.getName))
    }
    val j03 = ok(
      ExactIdentifierIndexJob.run(conf, p, List(j01.outputPath + "works", copy.toString), Nil, Nil)
    )
    val once = ok(
      ExactIdentifierIndexJob.run(
        conf,
        p.copy(runId = runId("dup-j03", 2)),
        List(j01.outputPath + "works"),
        Nil,
        Nil
      )
    )
    assertEquals(Out.index(j03).sorted, Out.index(once).sorted)
    assert(j03.counter(C.DuplicateRecords) > 0L)
    assertEquals(j03.counter(C.DuplicateRecords), once.counter(C.IndexEntries))
    assert(rejectReasons(j03).contains("duplicate_index_entry"))
  }

  test(
    "ADV-4.15 five works with one DOI and maxBlockSize 2: smallest members kept, nothing dropped"
  ) {
    val dir = tempDir("dup-block")
    val recs = (1 to 5).map { i =>
      paper("conf/blk/P" + i, "Block " + i, au("B " + i), List("https://doi.org/10.5555/block"))
    }
    val f = writeLatin1(dir.resolve("in").resolve("blk.xml"), dblpDocument(recs*)).toString
    val p = params(dir, "dup-block", maxBlock = 2)
    val conf = localConf(dir)
    val j01 = ok(DblpExtractJob.run(conf, p, List(f)))
    val j03 = ok(ExactIdentifierIndexJob.run(conf, p, List(j01.outputPath + "works"), Nil, Nil))
    val j04 = ok(ExactIdentifierJoinJob.run(conf, p, List(j03.outputPath + "identifier-index")))
    // five different DBLP keys on one DOI hold disjoint DBLP IDs: an exact conflict (never a merge)
    assert(!Out.groups(j04, "exact-matches").exists(_.identifier == "doi:10.5555/block"))
    val g = Out.groups(j04, "exact-conflicts").find(_.identifier == "doi:10.5555/block").get
    assertEquals(g.conflictNamespaces, List("dblp"))
    assertEquals(g.memberCount, 5)
    assert(g.truncated)
    assertEquals(g.members.size, 2)
    assertEquals(g.members.map(_._2), List("dblp:conf/blk/P1", "dblp:conf/blk/P2"))
    val over = Out.oversize(j04).filter(_._1 == "doi:10.5555/block").map(_._3).sorted
    assertEquals(over, List("dblp:conf/blk/P3", "dblp:conf/blk/P4", "dblp:conf/blk/P5"))
    assertEquals(j04.counter(C.OversizeBlocks), 1L)
    assertEquals(j04.counter(C.LargestBlock), 5L)
    assertEquals(g.members.map(_._2).toSet ++ over.toSet, (1 to 5).map("dblp:conf/blk/P" + _).toSet)
  }
}
