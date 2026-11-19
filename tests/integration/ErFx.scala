package org.scholarchain.tests

import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.util.zip.GZIPOutputStream

import org.scholarchain.core.*
import org.scholarchain.entityresolution.adjudication.*
import org.scholarchain.entityresolution.config.ErSettings
import org.scholarchain.entityresolution.io.{Chain, JsonLines}
import org.scholarchain.entityresolution.keys.{MatchFeatures, ResearcherProfile}
import org.scholarchain.entityresolution.load.{Details, Tables}
import org.scholarchain.entityresolution.model.{Counters, PairKind}
import org.scholarchain.entityresolution.policy.{Policy, PolicyFile}
import org.scholarchain.entityresolution.resolve.{ResolveOptions, ResolveResult, Resolver}

/** Shared fixtures for the phase-05 cross-module entity-resolution tests. Everything here is small
  * and synthetic: a Hadoop output chain written the way the jobs write it, built only with core's
  * constructors, and read back through the module's public entry points. No real label, no real
  * tier output and no network call is used.
  */
object ErFx {

  val RunId: String = "sc-run:v1:" + ("a" * 64)
  val Dblp = "dblp-test.2026"
  val OpenAlex = "openalex-test.2026"
  val Crossref = "crossref-test.2026"

  lazy val v1: PolicyFile = Policy.loadResource(Policy.ResourceV1)
  lazy val v2: PolicyFile = Policy.loadResource(Policy.ResourceV2)

  private def settingsFor(version: String): ErSettings =
    ErSettings
      .fromEnv(Map("SCHOLARCHAIN_ER_POLICY_VERSION" -> version))
      .fold(e => throw new AssertionError(e.mkString), identity)

  lazy val s1: ErSettings = settingsFor("er-policy-v1")
  lazy val s2: ErSettings = settingsFor("er-policy-v2")

  // ----- identifiers ---------------------------------------------------------------------------

  /** A well-formed ORCID (valid check digit) from a 15 digit base. */
  def orcid(base: String): String = {
    var total = 0
    base.foreach(ch => total = (total + (ch - '0')) * 2)
    val r = (12 - total % 11) % 11
    val check = if (r == 10) "X" else r.toString
    val d = base + check
    val id = "orcid:" + d.grouped(4).mkString("-")
    assert(Ids.isOrcid(id), id)
    id
  }

  // ----- records -------------------------------------------------------------------------------

  def prov(src: SourceType, snap: String, rec: String, policy: String = "test-v1"): Provenance =
    Provenance(src, snap, rec, RunId, policy, 1)

  final case class Mn(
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

  def mention(
      rec: String,
      name: String,
      ext: List[String] = Nil,
      src: SourceType = SourceType.Dblp,
      snap: String = Dblp,
      work: Option[String] = None,
      pos: Int = 0
  ): Mn =
    Mn(
      StableIds.mentionId(src, snap, rec, pos),
      work.getOrElse(src.wire + ":work/" + rec),
      pos,
      name,
      src,
      snap,
      rec,
      ext
    )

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

  /** Researcher features of a name-only pair, with overrides. The score of the base is in the
    * unresolved band of both policies (about 0.69).
    */
  def feats(over: (String, Double)*): Map[String, Double] =
    MatchFeatures.researcherFeatures(
      ResearcherProfile("Jane Smith", None, None, Nil, None, Nil),
      ResearcherProfile("Jane Smith", None, None, Nil, None, Nil)
    ) ++ over

  /** Researcher features whose score is far above the accept threshold (about 0.99). */
  def strongResearcher(over: (String, Double)*): Map[String, Double] =
    feats(
      List(
        "f1.coauthor_overlap_count" -> 3.0,
        "f1.coauthor_jaccard" -> 0.9,
        "f1.venue_equal" -> 1.0
      ) ++ over*
    )

  /** Work features whose score is far above the accept threshold (about 0.99). */
  def strongWork(over: (String, Double)*): Map[String, Double] =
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
    ) ++ over

  /** A band pair: coauthor evidence that puts the score between the two thresholds. */
  def bandResearcher(): Map[String, Double] =
    feats("f1.coauthor_overlap_count" -> 1.0, "f1.coauthor_jaccard" -> 0.1)

  def group(
      key: String,
      members: List[(EntityKind, String)],
      conflict: List[String] = Nil,
      memberCount: Option[Int] = None
  ): ExactIdentifierGroup = {
    val sorted = members
      .sortBy { case (k, id) => k.wire + "\u0000" + id }(using ByteOrder.ordering)
      .map { case (k, id) => GroupMember(k, id) }
    ExactIdentifierGroup(
      1,
      key,
      key.takeWhile(_ != ':'),
      sorted,
      memberCount.getOrElse(sorted.size),
      memberCount.exists(_ > sorted.size),
      List(SourceType.Dblp),
      conflict,
      prov(SourceType.ScholarChain, Dblp, key, "hadoop-j04-exact-identifier-join-v1")
    )
  }

  def mentionGroup(key: String, ms: List[Mn], conflict: List[String] = Nil): ExactIdentifierGroup =
    group(key, ms.map(x => EntityKind.MentionEntity -> x.id), conflict)

  // ----- the chain on disk ---------------------------------------------------------------------

  def writeGz(dir: Path, lines: Seq[String]): Path = {
    Files.createDirectories(dir)
    val f = dir.resolve("part-r-00000.gz")
    val w = new OutputStreamWriter(
      new GZIPOutputStream(Files.newOutputStream(f)),
      StandardCharsets.UTF_8
    )
    try lines.foreach { l => w.write(l); w.write('\n') }
    finally w.close()
    dir
  }

  private def json[T](xs: Seq[T])(using w: upickle.default.Writer[T]): Seq[String] =
    xs.map(x => upickle.default.write(x))

  def mentionInput(mm: Mn, year: Int, coauthors: List[String]): String =
    ujson.write(
      ujson.Obj(
        "schemaVersion" -> 1,
        "mentionId" -> mm.id,
        "workId" -> mm.work,
        "name" -> mm.name,
        "year" -> year,
        "venueId" -> ujson.Null,
        "coauthors" -> ujson.Arr.from(coauthors),
        "affiliation" -> ujson.Null,
        "externalIds" -> ujson.Arr.from(mm.ext),
        "provenance" -> ujson.read(upickle.default.write(prov(mm.src, mm.snap, mm.rec)))
      )
    )

  def workInput(w: WorkRecord, authors: List[String]): String =
    ujson.write(
      ujson.Obj(
        "schemaVersion" -> 1,
        "workId" -> w.workId,
        "title" -> w.title,
        "year" -> w.year.map(ujson.Num(_): ujson.Value).getOrElse(ujson.Null),
        "venueId" -> ujson.Null,
        "authors" -> ujson.Arr.from(authors),
        "externalIds" -> ujson.Arr.from(w.externalIds),
        "provenance" -> ujson.read(upickle.default.write(w.provenance))
      )
    )

  def tempDir(prefix: String): Path = Files.createTempDirectory(prefix)

  /** Writes `root/j01...j07` (the outputs the resolver reads) and discovers the chain. */
  def writeChain(
      root: Path,
      mentions: Seq[Mn],
      works: Seq[WorkRecord] = Nil,
      matches: Seq[ExactIdentifierGroup] = Nil,
      conflicts: Seq[ExactIdentifierGroup] = Nil,
      candidates: Seq[MatchCandidate] = Nil
  ): Chain = {
    val j01 = root.resolve("j01-dblp-extract").resolve("snapshot=s").resolve("run=r")
    val j04 = root.resolve("j04-exact-identifier-join").resolve("snapshot=s").resolve("run=r")
    val j05 = root.resolve("j05-blocking-key").resolve("snapshot=s").resolve("run=r")
    val j06 = root.resolve("j06-candidate-join").resolve("snapshot=s").resolve("run=r")
    val j07 = root.resolve("j07-publication-team").resolve("snapshot=s").resolve("run=r")
    writeGz(j01.resolve("author-mentions"), json(mentions.map(_.record)))
    writeGz(j01.resolve("works"), json(works))
    writeGz(j01.resolve("venues"), Nil)
    writeGz(j04.resolve("exact-matches"), json(matches))
    writeGz(j04.resolve("exact-conflicts"), json(conflicts))
    writeGz(j04.resolve("exact-truncated"), Nil)
    writeGz(j04.resolve("oversize-groups"), Nil)
    writeGz(j05.resolve("round=00").resolve("oversize-blocks"), Nil)
    writeGz(j05.resolve("round=00").resolve("rejects").resolve("missing_blocking_key"), Nil)
    writeGz(j06.resolve("candidates"), json(candidates))
    writeGz(j07.resolve("publication-teams"), Nil)
    writeGz(
      j07.resolve("mention-blocking-inputs"),
      mentions.map(mm => mentionInput(mm, 2020, List("A. Coauthor", "B. Coauthor")))
    )
    writeGz(
      j07.resolve("work-blocking-inputs"),
      works.map(w => workInput(w, List("Jane Smith", "Bob Lee")))
    )
    Chain.discover(root).fold(e => throw new IllegalStateException(e), identity)
  }

  // ----- running the resolver ------------------------------------------------------------------

  final case class Resolved(out: Path, result: ResolveResult) {

    private def read[T: upickle.default.Reader: Validator](dir: String): List[T] =
      JsonLines
        .readAll(out.resolve(dir))
        .map(l => Wire.read[T](l).fold(e => throw new AssertionError(e.mkString), identity))

    def accepted: List[MatchDecision] = read[MatchDecision]("accepted")
    def rejected: List[MatchDecision] = read[MatchDecision]("rejected")
    def unresolved: List[MatchDecision] = read[MatchDecision]("unresolved")
    def conflict: List[MatchDecision] = read[MatchDecision]("conflict")
    def all: List[MatchDecision] = accepted ++ rejected ++ unresolved ++ conflict

    /** The decision of a candidate, by the `candidate:` reason every decision carries. */
    def of(c: MatchCandidate): MatchDecision =
      all
        .find(_.reasons.contains("candidate:" + c.candidateId))
        .getOrElse(throw new AssertionError("no decision for " + c.candidateId))

    def assignments: Map[String, EntityAssignment] =
      read[EntityAssignment]("assignments").map(a => a.entityId -> a).toMap

    def counter(name: String): Long = result.counters.get(name)

    def summary: ujson.Value = ujson.read(Files.readString(out.resolve("summary.json")))
  }

  def resolve(
      chain: Chain,
      policy: PolicyFile,
      settings: ErSettings,
      adjudications: Option[Path] = None
  ): Resolved = {
    val out = tempDir("er-int-out").resolve("run")
    val r = Resolver
      .run(ResolveOptions(chain, out, None, adjudications), settings, policy)
      .fold(e => throw new AssertionError(e.mkString("; ")), identity)
    // a fixture record that fails its core validator is dropped into invalid-input: a fixture bug
    val bad = r.counters.withPrefix("invalid.").filter(_._2 > 0)
    if (bad.nonEmpty) throw new AssertionError("fixture has invalid input records: " + bad)
    Resolved(out, r)
  }

  // ----- adjudication ----------------------------------------------------------------------------

  /** A scripted client with no network. It answers every call with the next scripted reply (the
    * last one repeats) and counts and records the calls.
    */
  final class CountingClient(replies: List[ClientReply]) extends AdjudicationClient {
    var requests: List[ClientRequest] = Nil
    def calls: Int = requests.size
    def complete(request: ClientRequest): ClientReply = {
      requests = requests :+ request
      replies.lift(requests.size - 1).getOrElse(replies.last)
    }
  }

  def reply(text: String, stop: String = "end_turn"): ClientReply = ClientReply(text, stop, 800, 60)

  /** A valid accept that cites fields which exist in a researcher pair input. */
  val GoodAccept: String =
    """{"decision":"accept","citedFields":["left.name","right.name","features.coauthor_jaccard"],"confidence":0.8,"reasonCodes":["NAME_COMPATIBLE","COAUTHOR_OVERLAP"]}"""

  def prepared(chain: Chain, c: MatchCandidate): Prepared = {
    val mentions = Tables.loadMentions(chain.mentionDirs, new Counters)
    val details = Details.load(chain, Set(c.leftId, c.rightId), mentions)
    Prepared(
      c,
      PairKind.Researcher,
      AdjInput.build(PairKind.Researcher, details(c.leftId), details(c.rightId), c.features)
    )
  }

  def adjConfig(s: ErSettings, maxCalls: Int = 10): AdjConfig =
    AdjConfig(
      s.adjudicationModel,
      s.adjudicationEffort,
      s.promptVersion,
      s.policyVersion,
      maxCalls,
      1000000L,
      s.maxOutputTokens,
      None
    )

  lazy val prompt: String = PromptFile.load("prompt-v1")
}
