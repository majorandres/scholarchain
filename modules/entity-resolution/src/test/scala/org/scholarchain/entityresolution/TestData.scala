package org.scholarchain.entityresolution

import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.util.zip.GZIPOutputStream

import org.scholarchain.core._
import org.scholarchain.entityresolution.io.Chain
import org.scholarchain.entityresolution.keys.{MatchFeatures, ResearcherProfile}

/** A small synthetic Hadoop output chain for tests: records built with core's constructors and
  * written the way the jobs write them (one gzip JSON-lines file per output directory).
  */
object TestData {

  val RunId: String = "sc-run:v1:" + ("a" * 64)
  val Dblp = "dblp-test.2026"
  val Crossref = "crossref-test.2026"
  val OpenAlex = "openalex-test.2026"

  def prov(src: SourceType, snap: String, rec: String, policy: String = "test-v1"): Provenance =
    Provenance(src, snap, rec, RunId, policy, 1)

  def mentionId(src: SourceType, snap: String, rec: String, pos: Int): String =
    StableIds.mentionId(src, snap, rec, pos)

  final case class M(
      id: String,
      work: String,
      pos: Int,
      name: String,
      src: SourceType,
      snap: String,
      rec: String,
      ext: List[String]
  ) {
    def record: AuthorMention =
      AuthorMention(1, id, work, pos, name, name.toLowerCase, ext, None, prov(src, snap, rec))
  }

  def m(
      src: SourceType,
      snap: String,
      rec: String,
      pos: Int,
      name: String,
      work: String,
      ext: List[String] = Nil
  ): M = M(mentionId(src, snap, rec, pos), work, pos, name, src, snap, rec, ext)

  def work(
      id: String,
      title: String,
      year: Int,
      ext: List[String],
      src: SourceType,
      snap: String,
      rec: String
  ): WorkRecord =
    WorkRecord(1, id, title, Some(year), None, "article", ext, prov(src, snap, rec))

  def candidate(a: String, b: String, key: String, f: Map[String, Double]): MatchCandidate = {
    val (l, r) = if (ByteOrder.compare(a, b) < 0) (a, b) else (b, a)
    MatchCandidate(
      1,
      StableIds.matchCandidateId(l, r, key),
      l,
      r,
      key,
      f,
      prov(SourceType.ScholarChain, Dblp, key)
    )
  }

  /** Default researcher features for a name-only pair; overrides replace single values. */
  def feats(over: (String, Double)*): Map[String, Double] = {
    val base = MatchFeatures.researcherFeatures(
      ResearcherProfile("Jane Smith", None, None, Nil, None, Nil),
      ResearcherProfile("Jane Smith", None, None, Nil, None, Nil)
    )
    base ++ over
  }

  def group(
      key: String,
      members: List[(EntityKind, String)],
      conflict: List[String] = Nil,
      memberCount: Option[Int] = None,
      snap: String = Dblp
  ): ExactIdentifierGroup = {
    val sorted = members
      .sortBy { case (k, id) => k.wire + "\u0000" + id }(ByteOrder.ordering)
      .map { case (k, id) => GroupMember(k, id) }
    val ns = key.takeWhile(_ != ':')
    ExactIdentifierGroup(
      1,
      key,
      ns,
      sorted,
      memberCount.getOrElse(sorted.size),
      memberCount.exists(_ > sorted.size),
      List(SourceType.Dblp),
      conflict,
      prov(SourceType.ScholarChain, snap, key, "hadoop-j04-exact-identifier-join-v1")
    )
  }

  def writeGz(dir: Path, lines: Seq[String]): Path = {
    Files.createDirectories(dir)
    val f = dir.resolve("part-r-00000.gz")
    val w =
      new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(f)), StandardCharsets.UTF_8)
    try lines.foreach { l => w.write(l); w.write('\n') }
    finally w.close()
    dir
  }

  def json[T](xs: Seq[T])(implicit w: upickle.default.Writer[T]): Seq[String] =
    xs.map(x => upickle.default.write(x))

  /** Builds `root/j01...j07` and returns the chain. Missing pieces are written empty. */
  def writeChain(
      root: Path,
      mentions: Seq[AuthorMention],
      works: Seq[WorkRecord],
      matches: Seq[ExactIdentifierGroup] = Nil,
      conflicts: Seq[ExactIdentifierGroup] = Nil,
      truncated: Seq[ExactIdentifierGroup] = Nil,
      oversize: Seq[OversizeGroupMember] = Nil,
      candidates: Seq[MatchCandidate] = Nil,
      teams: Seq[MentionTeam] = Nil,
      mentionInputs: Seq[String] = Nil,
      workInputs: Seq[String] = Nil,
      venues: Seq[Venue] = Nil,
      oversizeBlocks: Seq[String] = Nil,
      missingKey: Seq[String] = Nil
  ): Chain = {
    val j01 = root.resolve("j01-dblp-extract").resolve("snapshot=s").resolve("run=r")
    val j04 = root.resolve("j04-exact-identifier-join").resolve("snapshot=s").resolve("run=r")
    val j05 = root.resolve("j05-blocking-key").resolve("snapshot=s").resolve("run=r")
    val j06 = root.resolve("j06-candidate-join").resolve("snapshot=s").resolve("run=r")
    val j07 = root.resolve("j07-publication-team").resolve("snapshot=s").resolve("run=r")
    writeGz(j01.resolve("author-mentions"), json(mentions))
    writeGz(j01.resolve("works"), json(works))
    writeGz(j01.resolve("venues"), json(venues))
    writeGz(j04.resolve("exact-matches"), json(matches))
    writeGz(j04.resolve("exact-conflicts"), json(conflicts))
    writeGz(j04.resolve("exact-truncated"), json(truncated))
    writeGz(j04.resolve("oversize-groups"), json(oversize))
    writeGz(j05.resolve("round=00").resolve("oversize-blocks"), oversizeBlocks)
    writeGz(j05.resolve("round=00").resolve("rejects").resolve("missing_blocking_key"), missingKey)
    writeGz(j06.resolve("candidates"), json(candidates))
    writeGz(j07.resolve("publication-teams"), json(teams))
    writeGz(j07.resolve("mention-blocking-inputs"), mentionInputs)
    writeGz(j07.resolve("work-blocking-inputs"), workInputs)
    Chain.discover(root).fold(e => throw new IllegalStateException(e), identity)
  }

  def mentionInput(
      mm: M,
      year: Int,
      venueId: Option[String],
      coauthors: List[String],
      affiliation: Option[String] = None
  ): String = {
    val o = ujson.Obj(
      "schemaVersion" -> 1,
      "mentionId" -> mm.id,
      "workId" -> mm.work,
      "name" -> mm.name,
      "year" -> year,
      "venueId" -> venueId.map(ujson.Str(_): ujson.Value).getOrElse(ujson.Null),
      "coauthors" -> ujson.Arr.from(coauthors),
      "affiliation" -> affiliation.map(ujson.Str(_): ujson.Value).getOrElse(ujson.Null),
      "externalIds" -> ujson.Arr.from(mm.ext),
      "provenance" -> ujson.read(upickle.default.write(prov(mm.src, mm.snap, mm.rec)))
    )
    ujson.write(o)
  }

  def workInput(w: WorkRecord, authors: List[String]): String = {
    val o = ujson.Obj(
      "schemaVersion" -> 1,
      "workId" -> w.workId,
      "title" -> w.title,
      "year" -> w.year.map(ujson.Num(_): ujson.Value).getOrElse(ujson.Null),
      "venueId" -> w.venueId.map(ujson.Str(_): ujson.Value).getOrElse(ujson.Null),
      "authors" -> ujson.Arr.from(authors),
      "externalIds" -> ujson.Arr.from(w.externalIds),
      "provenance" -> ujson.read(upickle.default.write(w.provenance))
    )
    ujson.write(o)
  }

  def tempDir(prefix: String): Path = Files.createTempDirectory(prefix)

  // ----- the synthetic world -------------------------------------------------------------------

  object World {
    val wD1 = work(
      "dblp:conf/x/Smith20",
      "Deep graph learning for science",
      2020,
      List("dblp:conf/x/Smith20", "doi:10.1000/deep"),
      SourceType.Dblp,
      Dblp,
      "conf/x/Smith20"
    )
    val wC1 = work(
      "doi:10.1000/deep",
      "Deep graph learning for science",
      2020,
      List("doi:10.1000/deep"),
      SourceType.Crossref,
      Crossref,
      "10.1000/deep"
    )
    val wO1 = work(
      "openalex:W100",
      "Deep graph learning for science",
      2020,
      List("openalex:W100", "doi:10.1000/deep"),
      SourceType.OpenAlex,
      OpenAlex,
      "W100"
    )
    val wD2 = work(
      "dblp:conf/y/Lee21",
      "Another careful paper on entity resolution",
      2021,
      List("dblp:conf/y/Lee21"),
      SourceType.Dblp,
      Dblp,
      "conf/y/Lee21"
    )
    val wO2 = work(
      "openalex:W200",
      "Another careful paper on entity resolution",
      2021,
      List("openalex:W200"),
      SourceType.OpenAlex,
      OpenAlex,
      "W200"
    )
    val wD3 = work(
      "dblp:conf/z/Kim19",
      "Graph neural networks revisited",
      2019,
      List("dblp:conf/z/Kim19", "doi:10.1000/k1"),
      SourceType.Dblp,
      Dblp,
      "conf/z/Kim19"
    )
    val wO3 = work(
      "openalex:W300",
      "Graph neural networks revisited",
      2019,
      List("openalex:W300", "doi:10.1000/k2"),
      SourceType.OpenAlex,
      OpenAlex,
      "W300"
    )
    val wD5 = work(
      "dblp:conf/q/Smith22",
      "A different paper",
      2022,
      List("dblp:conf/q/Smith22"),
      SourceType.Dblp,
      Dblp,
      "conf/q/Smith22"
    )
    val allWorks: List[WorkRecord] = List(wD1, wC1, wO1, wD2, wO2, wD3, wO3, wD5)

    val dm1 = m(SourceType.Dblp, Dblp, "conf/x/Smith20", 0, "Jane Smith", wD1.workId)
    val dm2 = m(SourceType.Dblp, Dblp, "conf/x/Smith20", 1, "Bob Lee 0001", wD1.workId)
    val cm1 = m(SourceType.Crossref, Crossref, "10.1000/deep", 0, "J. Smith", wC1.workId)
    val cm2 = m(SourceType.Crossref, Crossref, "10.1000/deep", 1, "Robert Lee", wC1.workId)
    val om1 =
      m(SourceType.OpenAlex, OpenAlex, "W100", 1, "Jane Smith", wO1.workId, List("openalex:A1"))
    val om2 =
      m(SourceType.OpenAlex, OpenAlex, "W100", 0, "Bob Lee", wO1.workId, List("openalex:A2"))
    val dm4 = m(SourceType.Dblp, Dblp, "conf/y/Lee21", 0, "Carol Diaz", wD2.workId)
    val om4 =
      m(SourceType.OpenAlex, OpenAlex, "W200", 0, "Carol Diaz", wO2.workId, List("openalex:A4"))
    val dm5 = m(SourceType.Dblp, Dblp, "conf/y/Lee21", 1, "Dan Poe", wD2.workId)
    val om5 =
      m(SourceType.OpenAlex, OpenAlex, "W200", 1, "Dan Poe", wO2.workId, List("openalex:A5"))
    val dm6 = m(SourceType.Dblp, Dblp, "conf/z/Kim19", 0, "Eve Kim", wD3.workId)
    val om6 =
      m(SourceType.OpenAlex, OpenAlex, "W300", 0, "Eve Kim", wO3.workId, List("openalex:A6"))
    val dm7 = m(SourceType.Dblp, Dblp, "conf/z/Kim19", 1, "Fay Hall", wD3.workId)
    val dm8 = m(SourceType.Dblp, Dblp, "conf/z/Kim19", 2, "Gus Ito", wD3.workId)
    val dm9 = m(SourceType.Dblp, Dblp, "conf/q/Smith22", 0, "Jane Smith 0002", wD5.workId)
    val tm1 = m(SourceType.Dblp, Dblp, "conf/t/One", 0, "Wei Wang", "dblp:conf/t/One")
    val tm2 = m(SourceType.Dblp, Dblp, "conf/t/Two", 0, "Wei Wang", "dblp:conf/t/Two")
    val tm3 = m(SourceType.Dblp, Dblp, "conf/t/Three", 0, "Wei Wang", "dblp:conf/t/Three")
    val lone = m(SourceType.Dblp, Dblp, "conf/t/Four", 0, "Zed Zimmer", "dblp:conf/t/Four")
    val over = m(SourceType.Dblp, Dblp, "conf/t/Five", 0, "Yan Young", "dblp:conf/t/Five")
    val nokey = m(SourceType.Dblp, Dblp, "conf/t/Six", 0, "Q", "dblp:conf/t/Six")
    val allMentions: List[M] =
      List(
        dm1,
        dm2,
        cm1,
        cm2,
        om1,
        om2,
        dm4,
        om4,
        dm5,
        om5,
        dm6,
        om6,
        dm7,
        dm8,
        dm9,
        tm1,
        tm2,
        tm3,
        lone,
        over,
        nokey
      )

    val homeJS = "dblp:homepages/s/JaneSmith"
    val homeJS2 = "dblp:homepages/s/JaneSmith2"

    val groups: List[ExactIdentifierGroup] = List(
      group(
        "doi:10.1000/deep",
        List(
          EntityKind.WorkEntity -> wD1.workId,
          EntityKind.WorkEntity -> wC1.workId,
          EntityKind.WorkEntity -> wO1.workId
        )
      ),
      group(
        "dblpname:Jane Smith",
        List(EntityKind.MentionEntity -> dm1.id, EntityKind.ResearcherEntity -> homeJS)
      ),
      group(
        "dblpname:Jane Smith 0002",
        List(EntityKind.MentionEntity -> dm9.id, EntityKind.ResearcherEntity -> homeJS2)
      )
    )
    val conflicts: List[ExactIdentifierGroup] = List(
      group(
        "orcid:0000-0002-1825-0097",
        List(EntityKind.MentionEntity -> dm7.id, EntityKind.MentionEntity -> dm8.id),
        conflict = List("dblp")
      )
    )
    val truncated: List[ExactIdentifierGroup] = List(
      group(
        "dblpname:Wei Wang",
        List(EntityKind.MentionEntity -> tm1.id, EntityKind.MentionEntity -> tm2.id),
        memberCount = Some(3)
      )
    )
    val oversize: List[OversizeGroupMember] = List(
      OversizeGroupMember(
        1,
        "dblpname:Wei Wang",
        EntityKind.MentionEntity,
        tm3.id,
        prov(SourceType.ScholarChain, Dblp, "dblpname:Wei Wang")
      )
    )

    def researcherFeatures(a: String, b: String): Map[String, Double] =
      MatchFeatures.researcherFeatures(
        ResearcherProfile(a, None, None, Nil, None, Nil),
        ResearcherProfile(b, None, None, Nil, None, Nil)
      )

    val candidates: List[MatchCandidate] = List(
      // path 2: same work (doi group), same position, compatible names
      candidate(dm1.id, cm1.id, "rk1|0|smith|j", feats()),
      // path 2: positions differ (1 vs 0), a unique compatible name on each side
      candidate(dm2.id, om2.id, "rk1|0|lee|b", feats()),
      // path 3: accepted by score
      candidate(
        dm4.id,
        om4.id,
        "rk1|0|diaz|c",
        feats(
          "f1.coauthor_overlap_count" -> 3.0,
          "f1.coauthor_jaccard" -> 0.6,
          "f1.venue_equal" -> 1.0,
          "f1.year_distance" -> 0.0
        )
      ),
      // path 3: rejected by score (name only)
      candidate(dm5.id, om5.id, "rk1|0|poe|d", feats()),
      // path 3: unresolved band
      candidate(
        dm6.id,
        om6.id,
        "rk1|0|kim|e",
        feats("f1.coauthor_overlap_count" -> 1.0, "f1.coauthor_jaccard" -> 0.1)
      ),
      // authoritative identifiers disagree: CONFLICT
      candidate(
        dm4.id,
        om5.id,
        "rk1|0|x|f",
        feats("f1.id_orcid_conflict" -> 1.0, "f1.id_any_conflict" -> 1.0)
      ),
      // both members of one conflict group: CONFLICT
      candidate(
        dm7.id,
        dm8.id,
        "rk1|0|g",
        feats("f1.coauthor_overlap_count" -> 3.0, "f1.coauthor_jaccard" -> 0.9)
      ),
      // cannot-link: accepted by score, but the two sit in different dblpname groups
      candidate(
        dm1.id,
        dm9.id,
        "rk1|0|smith|j2",
        feats(
          "f1.coauthor_overlap_count" -> 3.0,
          "f1.coauthor_jaccard" -> 0.9,
          "f1.venue_equal" -> 1.0
        )
      ),
      // works: accepted by score
      candidate(
        wD2.workId,
        wO2.workId,
        "wk1|0|another",
        Map(
          "f1.title_exact" -> 1.0,
          "f1.title_token_jaccard" -> 1.0,
          "f1.title_trigram_dice" -> 1.0,
          "f1.year_distance" -> 0.0,
          "f1.first_author_key_equal" -> 1.0,
          "f1.author_key_jaccard" -> 1.0,
          "f1.author_count_equal" -> 1.0,
          "f1.id_any_conflict" -> 0.0,
          "f1.id_doi_conflict" -> 0.0
        )
      ),
      // works: two different DOIs: CONFLICT
      candidate(
        wD3.workId,
        wO3.workId,
        "wk1|0|graph",
        Map(
          "f1.title_exact" -> 1.0,
          "f1.title_token_jaccard" -> 1.0,
          "f1.id_doi_conflict" -> 1.0,
          "f1.id_any_conflict" -> 1.0
        )
      )
    )

    val teams: List[MentionTeam] = List(
      MentionTeam(
        1,
        wD1.workId,
        Some(2020),
        2,
        false,
        List(TeamMember(0, dm1.id, "Jane Smith"), TeamMember(1, dm2.id, "Bob Lee 0001")),
        prov(SourceType.Dblp, Dblp, "conf/x/Smith20")
      ),
      MentionTeam(
        1,
        wO1.workId,
        Some(2020),
        2,
        false,
        List(TeamMember(0, om2.id, "Bob Lee"), TeamMember(1, om1.id, "Jane Smith")),
        prov(SourceType.OpenAlex, OpenAlex, "W100")
      ),
      MentionTeam(
        1,
        wC1.workId,
        Some(2020),
        2,
        false,
        List(TeamMember(0, cm1.id, "J. Smith"), TeamMember(1, cm2.id, "Robert Lee")),
        prov(SourceType.Crossref, Crossref, "10.1000/deep")
      )
    )

    def build(root: Path): Chain =
      writeChain(
        root,
        allMentions.map(_.record),
        allWorks,
        matches = groups,
        conflicts = conflicts,
        truncated = truncated,
        oversize = oversize,
        candidates = candidates,
        teams = teams,
        mentionInputs =
          allMentions.map(mm => mentionInput(mm, 2020, None, List("A. Coauthor", "B. Coauthor"))),
        workInputs = allWorks.map(w => workInput(w, List("Jane Smith", "Bob Lee"))),
        oversizeBlocks = List(
          ujson.write(
            ujson.Obj(
              "blockingKey" -> "rk1|0|young|y",
              "kind" -> "researcher",
              "level" -> 3,
              "entityId" -> over.id,
              "reason" -> "last_level_oversize"
            )
          )
        ),
        missingKey = List(
          ujson.write(
            ujson.Obj(
              "job" -> "J05",
              "reason" -> "missing_blocking_key",
              "sourceRecordId" -> nokey.id,
              "detail" -> "no researcher blocking key at level 0: empty_name"
            )
          )
        )
      )
  }
}
