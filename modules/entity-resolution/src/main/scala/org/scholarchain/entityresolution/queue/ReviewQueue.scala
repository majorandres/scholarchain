package org.scholarchain.entityresolution.queue

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import org.scholarchain.core._
import org.scholarchain.entityresolution.adjudication.Canonical
import org.scholarchain.entityresolution.config.ErSettings
import org.scholarchain.entityresolution.exact.ExactLinks
import org.scholarchain.entityresolution.io.{Chain, JsonLines}
import org.scholarchain.entityresolution.keys.{MatchFeatures, ResearcherProfile, WorkProfile}
import org.scholarchain.entityresolution.load.{Details, Tables}
import org.scholarchain.entityresolution.model._
import org.scholarchain.entityresolution.policy.{Policy, PolicyFile}
import org.scholarchain.entityresolution.resolve.Decider
import org.scholarchain.entityresolution.scoring.Scorer

import scala.collection.mutable

/** The result of a queue run: the files written and the size of every stratum. */
final case class QueueResult(
    csv: Path,
    md: Path,
    strata: Path,
    rows: Int,
    stratumCounts: List[(String, Int, Int, Long)], // name, quota, selected, available
    features: Option[Path] = None // the features file of queue v2 (read only by `evaluate`)
)

/** The review queue for human labeling (E12). It is sampled from the candidates of a run with the
  * policy's own paths and bands, by the hash of the candidate ID with the policy's fixed seed, so
  * the same inputs give the same queue. Rows carry no score, path or outcome (the labeler must not
  * be anchored), and the order of rows is shuffled by the same hash. The queue never reads or
  * writes a label: `gold/labels-v1.csv` is human-only. With `reviewQueue.featuresSeparate` (queue
  * v2) the labeler files hold raw fields only and the features go to a second file.
  */
object ReviewQueue {

  /** CSV columns, in order. None of them is a score, a path or an outcome. */
  val Columns: List[String] = List(
    "candidateId",
    "kind",
    "left_id",
    "right_id",
    "left_source",
    "right_source",
    "left_source_record_id",
    "right_source_record_id",
    "left_links",
    "right_links",
    "left_name",
    "right_name",
    "left_position",
    "right_position",
    "left_coauthors",
    "right_coauthors",
    "left_affiliation",
    "right_affiliation",
    "left_title",
    "right_title",
    "left_venue",
    "right_venue",
    "left_year",
    "right_year",
    "left_identifiers",
    "right_identifiers",
    "features"
  )

  /** The columns of the labeler-facing file of queue v2 (P5-7, P5-8): the v1 columns without the
    * `features` column, and the pair kind named `entity_kind`. Raw fields only; every `f1.*`
    * feature, the `id_*` agree and conflict flags included, is in the features file.
    */
  val LabelerColumns: List[String] =
    Columns.filterNot(_ == "features").map(c => if (c == "kind") "entity_kind" else c)

  /** The columns of the features file, which only `evaluate` reads. */
  val FeatureColumns: List[String] = List("candidateId", "entity_kind", "features")

  /** True for a column that is a feature (the `features` column or an `f1.` name). A labeler-facing
    * queue file may not carry one.
    */
  def isFeatureColumn(c: String): Boolean =
    c.toLowerCase.startsWith("f1.") || c.toLowerCase.contains("feature")

  /** The path of the features file that belongs to a queue file: `<base>-features.csv`. */
  def featuresPathOf(csv: Path): Path = {
    val name = csv.getFileName.toString
    val base = if (name.endsWith(".csv")) name.dropRight(4) else name
    csv.resolveSibling(base + "-features.csv")
  }

  /** The features file of a queue, as `candidateId -> feature name -> value`. */
  def readFeatures(path: Path): Map[String, Map[String, Double]] = {
    val rows = Csv.parse(new String(Files.readAllBytes(path), StandardCharsets.UTF_8))
    rows
      .drop(1)
      .filter(_.size >= 3)
      .map { r =>
        val o = ujson.read(r(2)).obj
        r.head -> o.map { case (k, v) => k -> v.num }.toMap
      }
      .toMap
  }

  private final case class Pick(
      candidateId: String,
      left: String,
      right: String,
      kind: PairKind,
      features: Option[Map[String, Double]] // None for exact pairs: computed from the details
  )

  /** Keeps the `k` entries with the smallest hash. */
  private final class SmallestK(k: Int) {
    private val m = new java.util.TreeMap[String, Pick]()
    var available = 0L
    def offer(hash: String, p: Pick): Unit = {
      available += 1
      if (k > 0) {
        m.put(hash, p)
        if (m.size > k) m.pollLastEntry()
      }
    }
    def picks: List[(String, Pick)] = {
      val b = List.newBuilder[(String, Pick)]
      val it = m.entrySet().iterator()
      while (it.hasNext) { val e = it.next(); b += ((e.getKey, e.getValue)) }
      b.result()
    }
  }

  private val Slack = 40

  /** The candidate IDs of an existing queue file (not labels). Used by `adjudicate` to put the
    * review pairs first.
    */
  def readCandidateIds(csv: Path): Set[String] =
    if (!Files.exists(csv)) Set.empty
    else {
      val lines = Csv.parse(new String(Files.readAllBytes(csv), StandardCharsets.UTF_8))
      lines.drop(1).flatMap(_.headOption).filter(_.nonEmpty).toSet
    }

  def generate(
      chain: Chain,
      settings: ErSettings,
      policy: PolicyFile,
      csvPath: Path
  ): Either[List[String], QueueResult] =
    Policy.verify(policy, settings).flatMap { _ =>
      val name = csvPath.getFileName.toString
      val base = if (name.endsWith(".csv")) name.dropRight(4) else name
      val mdPath = csvPath.resolveSibling(base + ".md")
      val strataPath = csvPath.resolveSibling(base + ".strata.json")
      val featuresPath = featuresPathOf(csvPath)
      val separate = policy.reviewQueue.featuresSeparate
      val written = List(csvPath, mdPath, strataPath) ++ (if (separate) List(featuresPath) else Nil)
      if (name.toLowerCase.contains("label"))
        Left(List("refusing to write a file named like labels: labels are human-only"))
      else if (written.exists(Files.exists(_)))
        Left(List("a queue file exists and is never overwritten: " + csvPath))
      else
        Right(
          doGenerate(
            chain,
            policy,
            settings.maxFamilyNameKeysPerIdGroup,
            csvPath,
            mdPath,
            strataPath,
            featuresPath
          )
        )
    }

  private def doGenerate(
      chain: Chain,
      policy: PolicyFile,
      maxFamilyNameKeys: Int,
      csvPath: Path,
      mdPath: Path,
      strataPath: Path,
      featuresPath: Path
  ): QueueResult = {
    val counters = new Counters
    val separate = policy.reviewQueue.featuresSeparate
    val mentions = Tables.loadMentions(chain.mentionDirs, counters)
    val works = Tables.loadWorks(chain.workDirs, counters)
    val exact = ExactLinks.loadChain(chain, mentions, policy, maxFamilyNameKeys, counters)
    val teams = Tables.loadTeams(chain.teams, exact.multiWorkMembers, counters)
    val decider = new Decider(new Scorer(policy), mentions, exact, teams, None, counters)
    val quotas = policy.reviewQueue.quotas
    val seed = policy.reviewQueue.seed
    val heaps = quotas.keys.toList.sorted.map(k => k -> new SmallestK(quotas(k) + Slack)).toMap

    def hash(stratum: String, id: String): String =
      Canonical.sha256(seed + "|" + stratum + "|" + id)

    // candidates
    JsonLines.foreachLine(chain.candidates) { line =>
      Wire.read[MatchCandidate](line).foreach { c =>
        PairKind.of(c.leftId).foreach { kind =>
          val d = decider.decide(c)
          // `work.scored` (queue v2, P5-7) holds every scored work pair, whatever its band
          def scored(k: PairKind): List[String] =
            if (k == PairKind.Work) List("work.scored") else Nil
          val strata: List[String] = (kind, d.path, d.outcome) match {
            case (PairKind.Researcher, MatchPath.DeterministicBibliographic, _) =>
              List("researcher.path2")
            case (k, MatchPath.Probabilistic, MatchOutcome.Accepted) =>
              List(k.label + ".path3_accept") ++ scored(k)
            case (k, MatchPath.Probabilistic, MatchOutcome.Rejected) =>
              List(k.label + ".path3_reject", "negatives." + k.label) ++ scored(k)
            case (k, MatchPath.Probabilistic, MatchOutcome.Unresolved) =>
              List(k.label + ".path3_unresolved") ++ scored(k)
            // P5-4: different ORCIDs or DOIs, rejected on the exact-ID path and never scored
            case (k, MatchPath.ExactId, MatchOutcome.Rejected)
                if d.reasons.exists(_.startsWith("id_differs:")) =>
              List("id_differs." + k.label)
            case (k, _, MatchOutcome.Conflict) => List("negatives." + k.label)
            case _                             => Nil
          }
          strata.foreach(s =>
            heaps
              .get(s)
              .foreach(
                _.offer(
                  hash(s, c.candidateId),
                  Pick(c.candidateId, c.leftId, c.rightId, kind, Some(c.features))
                )
              )
          )
        }
      }
    }

    // exact-path pairs: one pair from each complete group of members of one kind
    def sourceOf(id: String): String =
      mentions.get(id).map(_.source.wire).orElse(works.get(id).map(_.source.wire)).getOrElse("")
    JsonLines.foreachLine(chain.exactMatches) { line =>
      Wire.read[ExactIdentifierGroup](line).foreach { g =>
        // P5-7: a DOI-linked exact pair is a DBLP work against its OpenAlex or Crossref copy
        if (g.namespace == "doi") {
          val ws = g.members.filter(_.entityKind == EntityKind.WorkEntity).map(_.entityId)
          val dblp = ws.filter(sourceOf(_) == "dblp")
          val copies = ws.filter(w => sourceOf(w) == "openalex" || sourceOf(w) == "crossref")
          if (dblp.nonEmpty && copies.nonEmpty) {
            val (lo, hi) =
              if (ByteOrder.compare(dblp.head, copies.head) <= 0) (dblp.head, copies.head)
              else (copies.head, dblp.head)
            val cid =
              StableIds.matchCandidateId(lo, hi, ExactLinks.exactBlockingKey(g.identifierKey))
            val s = "exact_doi.work"
            heaps.get(s).foreach(_.offer(hash(s, cid), Pick(cid, lo, hi, PairKind.Work, None)))
          }
        }
        List(
          EntityKind.MentionEntity -> PairKind.Researcher,
          EntityKind.WorkEntity -> PairKind.Work
        )
          .foreach { case (ek, pk) =>
            val ms = g.members.filter(_.entityKind == ek).map(_.entityId)
            if (ms.size >= 2) {
              // the first cross-source pair if there is one, else the first two members
              val pair = ms.indices.iterator
                .flatMap(i => ((i + 1) until ms.size).iterator.map(j => (ms(i), ms(j))))
                .find { case (a, b) => sourceOf(a) != sourceOf(b) }
                .getOrElse((ms(0), ms(1)))
              val (lo, hi) =
                if (ByteOrder.compare(pair._1, pair._2) <= 0) pair else (pair._2, pair._1)
              val cid =
                StableIds.matchCandidateId(lo, hi, ExactLinks.exactBlockingKey(g.identifierKey))
              val s = "exact." + pk.label
              heaps.get(s).foreach(_.offer(hash(s, cid), Pick(cid, lo, hi, pk, None)))
            }
          }
      }
    }

    // choose, in a fixed stratum order, without taking one pair twice
    // researcher and work strata first, then the negatives, then the exact-path check
    def rank(s: String): Int =
      if (s.startsWith("negatives.") || s.startsWith("id_differs.")) 1
      else if (s.startsWith("exact")) 2
      else 0
    val order = quotas.keys.toList.sortBy(s => (rank(s), s))
    val chosen = mutable.LinkedHashMap.empty[String, Pick]
    val perStratum = mutable.ListBuffer.empty[(String, Int, Int, Long)]
    order.foreach { s =>
      var taken = 0
      heaps(s).picks.foreach { case (_, p) =>
        if (taken < quotas(s) && !chosen.contains(p.candidateId)) {
          chosen.update(p.candidateId, p)
          taken += 1
        }
      }
      perStratum += ((s, quotas(s), taken, heaps(s).available))
    }

    // details
    val ids = chosen.values.flatMap(p => List(p.left, p.right)).toSet
    val details = Details.load(chain, ids, mentions)
    val rows = chosen.values.toList
      .flatMap { p =>
        for {
          l <- details.get(p.left)
          r <- details.get(p.right)
        } yield (p, l, r)
      }
      .sortBy { case (p, _, _) => hash("row", p.candidateId) }

    val csv = new StringBuilder
    csv.append((if (separate) LabelerColumns else Columns).mkString(",")).append('\n')
    val featCsv = new StringBuilder
    featCsv.append(FeatureColumns.mkString(",")).append('\n')
    val queueName = policy.reviewQueue.name
    val labelsName = queueName.replace("review-queue", "labels")
    val md = new StringBuilder
    md.append("# " + queueName.replace("review-queue-", "Review queue ") + "\n\n")
    md.append("Label each pair `match`, `non-match` or `unsure` in `" + labelsName + ".csv` ")
    md.append("(`candidateId,label,notes`). Rows carry no score, path or outcome")
    md.append(if (separate) " and no feature value.\n\n" else ".\n\n")
    rows.zipWithIndex.foreach { case ((p, l, r), n) =>
      val feats = p.features.getOrElse(featuresOf(p.kind, l, r))
      val featJson = Canonical.render(
        ujson.Obj.from(feats.toList.sortBy(_._1).map { case (k, v) => k -> ujson.Num(v) })
      )
      if (separate)
        featCsv
          .append(List(p.candidateId, p.kind.label, featJson).map(Csv.quote).mkString(","))
          .append('\n')
      val cols = List(
        p.candidateId,
        p.kind.label,
        p.left,
        p.right,
        l.source,
        r.source,
        l.sourceRecordId,
        r.sourceRecordId,
        links(l).mkString(" "),
        links(r).mkString(" "),
        l.name,
        r.name,
        l.position.map(_.toString).getOrElse(""),
        r.position.map(_.toString).getOrElse(""),
        l.people.take(8).mkString("; "),
        r.people.take(8).mkString("; "),
        l.affiliation.getOrElse(""),
        r.affiliation.getOrElse(""),
        l.title.getOrElse(""),
        r.title.getOrElse(""),
        l.venue.getOrElse(""),
        r.venue.getOrElse(""),
        l.year.map(_.toString).getOrElse(""),
        r.year.map(_.toString).getOrElse(""),
        l.identifiers.mkString(" "),
        r.identifiers.mkString(" "),
        featJson
      )
      // the labeler file of queue v2 has no feature column: `features` is the last column
      csv.append((if (separate) cols.init else cols).map(Csv.quote).mkString(",")).append('\n')
      md.append("## " + (n + 1) + ". " + p.kind.label + " pair `" + p.candidateId + "`\n\n")
      md.append("| field | left | right |\n|---|---|---|\n")
      def row(label: String, a: String, b: String): Unit =
        md.append("| " + label + " | " + Csv.md(a) + " | " + Csv.md(b) + " |\n")
      row("source", l.source, r.source)
      row("source record", l.sourceRecordId, r.sourceRecordId)
      row("links", links(l).mkString(" "), links(r).mkString(" "))
      row("name", l.name, r.name)
      row("position", l.position.fold("")(_.toString), r.position.fold("")(_.toString))
      row("coauthors (first 8)", l.people.take(8).mkString("; "), r.people.take(8).mkString("; "))
      row("affiliation", l.affiliation.getOrElse(""), r.affiliation.getOrElse(""))
      row("title", l.title.getOrElse(""), r.title.getOrElse(""))
      row("venue", l.venue.getOrElse(""), r.venue.getOrElse(""))
      row("year", l.year.fold("")(_.toString), r.year.fold("")(_.toString))
      row("identifiers", l.identifiers.mkString(" "), r.identifiers.mkString(" "))
      if (separate) md.append("\n")
      else md.append("\nFeatures: `" + featJson + "`\n\n")
    }

    Option(csvPath.getParent).foreach(Files.createDirectories(_))
    Files.write(csvPath, csv.toString.getBytes(StandardCharsets.UTF_8))
    if (separate) Files.write(featuresPath, featCsv.toString.getBytes(StandardCharsets.UTF_8))
    Files.write(mdPath, md.toString.getBytes(StandardCharsets.UTF_8))
    val strata = ujson.Obj(
      "queue" -> queueName,
      "seed" -> seed,
      "rows" -> rows.size,
      "strata" -> ujson.Obj.from(
        perStratum.toList.map { case (s, q, t, a) =>
          s -> ujson.Obj("quota" -> q, "selected" -> t, "available" -> ujson.Num(a.toDouble))
        }
      )
    )
    Files.write(strataPath, ujson.write(strata, indent = 2).getBytes(StandardCharsets.UTF_8))
    QueueResult(
      csvPath,
      mdPath,
      strataPath,
      rows.size,
      perStratum.toList,
      if (separate) Some(featuresPath) else None
    )
  }

  private def featuresOf(kind: PairKind, l: EntityDetail, r: EntityDetail): Map[String, Double] =
    kind match {
      case PairKind.Researcher =>
        MatchFeatures.researcherFeatures(profile(l), profile(r))
      case PairKind.Work =>
        MatchFeatures.workFeatures(workProfile(l), workProfile(r))
    }

  private def profile(d: EntityDetail): ResearcherProfile =
    ResearcherProfile(d.name, d.year, d.venue, d.people, d.affiliation, d.identifiers)

  private def workProfile(d: EntityDetail): WorkProfile =
    WorkProfile(d.name, d.year, d.venue, d.people, d.identifiers)

  /** Links to the source records: dblp.org, openalex.org, doi.org, orcid.org. */
  def links(d: EntityDetail): List[String] = {
    val src = d.source match {
      case "dblp"     => List("https://dblp.org/rec/" + d.sourceRecordId)
      case "openalex" => List("https://openalex.org/" + d.sourceRecordId)
      case "crossref" => List("https://doi.org/" + d.sourceRecordId)
      case "orcid"    => List("https://orcid.org/" + d.sourceRecordId)
      case _          => Nil
    }
    val dois = (d.workId.toList ++ d.identifiers)
      .filter(Ids.isDoi)
      .map(x => "https://doi.org/" + x.stripPrefix("doi:"))
    val orcids =
      d.identifiers.filter(Ids.isOrcid).map(x => "https://orcid.org/" + x.stripPrefix("orcid:"))
    (src ++ dois ++ orcids).distinct
  }
}

/** Minimal CSV (RFC 4180) quoting and parsing. */
object Csv {

  def quote(s: String): String = {
    val flat = s.replace('\n', ' ').replace('\r', ' ')
    if (flat.exists(c => c == ',' || c == '"')) "\"" + flat.replace("\"", "\"\"") + "\"" else flat
  }

  def md(s: String): String = s.replace("|", "\\|").replace('\n', ' ')

  /** Parses CSV text into rows of fields. Handles quoted fields and doubled quotes. */
  def parse(text: String): List[List[String]] = {
    val rows = List.newBuilder[List[String]]
    var row = List.newBuilder[String]
    val field = new StringBuilder
    var inQuotes = false
    var i = 0
    var any = false
    while (i < text.length) {
      val c = text.charAt(i)
      if (inQuotes) {
        if (c == '"') {
          if (i + 1 < text.length && text.charAt(i + 1) == '"') { field.append('"'); i += 1 }
          else inQuotes = false
        } else field.append(c)
      } else if (c == '"') { inQuotes = true; any = true }
      else if (c == ',') { row += field.toString; field.clear(); any = true }
      else if (c == '\n' || c == '\r') {
        if (c == '\r' && i + 1 < text.length && text.charAt(i + 1) == '\n') i += 1
        if (any || field.nonEmpty) { row += field.toString; rows += row.result(); }
        row = List.newBuilder[String]
        field.clear()
        any = false
      } else { field.append(c); any = true }
      i += 1
    }
    if (any || field.nonEmpty) { row += field.toString; rows += row.result() }
    rows.result()
  }
}
