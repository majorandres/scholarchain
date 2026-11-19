package org.scholarchain.entityresolution.evaluation

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import org.scholarchain.core._
import org.scholarchain.entityresolution.io.{Chain, JsonLines}
import org.scholarchain.entityresolution.queue.{Csv, ReviewQueue}

import scala.collection.mutable

/** One human label: `match`, `non-match` or `unsure`. */
final case class LabelRow(candidateId: String, label: String, notes: String)

/** A decision of a resolve run, reduced to what the evaluation needs. */
final case class EvalDecision(
    candidateId: String,
    left: String,
    right: String,
    outcome: MatchOutcome,
    path: String,
    score: Option[Double]
)

/** A labeled pair joined with its decision and its queue row. */
final case class Judged(
    candidateId: String,
    kind: String,
    isMatch: Boolean,
    outcome: String, // ACCEPTED, REJECTED, CONFLICT, UNRESOLVED
    path: String,
    score: Option[Double],
    queue: Map[String, String],
    notes: String,
    decisionFound: Boolean
)

/** Precision, recall, F1, confusion matrix and coverage of a set of judged pairs. */
final case class Metrics(
    labeled: Int,
    matrix: Map[String, Map[String, Int]], // label -> outcome -> count
    precision: Option[Double],
    recallAmongCandidatePairs: Option[Double],
    recallAmongDecided: Option[Double],
    f1: Option[Double],
    coverage: Option[Double],
    unresolvedRate: Option[Double]
)

/** The evaluation of a resolve run against the human labels (E14). This is the only entry point
  * that reads the gold labels. It reports, separately for researcher and work resolution and by
  * match path: precision, recall, F1, the confusion matrix and coverage; a threshold sensitivity
  * table; the false positives and false negatives with their source record IDs; and the blocking
  * recall on silver pairs.
  *
  * Definitions. A pair is predicted a match when its decision is ACCEPTED. REJECTED and CONFLICT
  * are decisions not to merge. UNRESOLVED is no decision. Precision = accepted matches / accepted.
  * Recall is stated "among candidate pairs": accepted matches / all labeled matches (a labeled
  * match left UNRESOLVED or REJECTED counts as missed); recall among decided pairs leaves the
  * UNRESOLVED ones out. Coverage = labeled pairs with a decision other than UNRESOLVED / labeled
  * pairs. `unsure` labels are counted and left out of every metric. The path of a pair is the path
  * of its decision.
  *
  * P5-20: only pairs with a decision record (`recorded`) are candidate pairs. A labeled pair with
  * no decision record is a cluster-level check on a complete J04 exact group (J05 collapses those
  * groups, so the pair is never a J06 candidate). Those pairs are reported as their own
  * `exact_group_check` row, with their own confusion matrix and intervals, and are in no per-path
  * row, no "all" row and no "recall among candidate pairs".
  */
object Evaluation {

  /** The name of the row that holds the labeled pairs with no decision record. */
  val ExactGroupCheck = "exact_group_check"

  /** The sentence that says what recall means, with the exact-group split (P5-20). */
  val RecallStatement: String =
    "Recall is recall among candidate pairs: accepted matches over all labeled matches in the " +
      "queue sample that have a decision record. Labeled pairs with no decision record " +
      "(cluster-level checks on complete J04 exact groups, which J05 collapses before J06) are " +
      "not candidate pairs: they are reported only in the " + ExactGroupCheck + " row, and are in " +
      "no per-path row, no all row and no recall among candidate pairs."

  /** E14 / finding 8: the blocking recall on silver pairs carries no information here. */
  val BlockingRecallNote: String =
    "Note: blocking recall on silver pairs is not informative by construction " +
      "(J05 collapses complete groups before J06, so those pairs are never candidates)."

  /** The pairs of one scope: `all` and each path hold the recorded pairs only (P5-20). */
  def inScope(js: List[Judged], scope: String): List[Judged] = scope match {
    case "all"           => js.filter(_.decisionFound)
    case ExactGroupCheck => js.filterNot(_.decisionFound)
    case p               => js.filter(j => j.decisionFound && j.path == p)
  }

  val Outcomes: List[String] = List("ACCEPTED", "REJECTED", "CONFLICT", "UNRESOLVED")
  val Paths: List[String] =
    List("exact_id", "deterministic_bibliographic", "probabilistic", "llm_adjudicated")
  val Grid: List[Double] =
    (1 to 19).map(i => BigDecimal(i) * BigDecimal("0.05")).map(_.toDouble).toList

  /** Reads `candidateId,label,notes`. Left lists the problems. */
  def readLabels(path: Path): Either[List[String], List[LabelRow]] = {
    val rows = Csv.parse(new String(Files.readAllBytes(path), StandardCharsets.UTF_8))
    if (rows.isEmpty || rows.head.take(2) != List("candidateId", "label"))
      Left(List("labels file must start with the header candidateId,label,notes"))
    else {
      val parsed = rows.tail.filter(_.exists(_.nonEmpty)).map { r =>
        LabelRow(r.headOption.getOrElse(""), r.lift(1).getOrElse("").trim, r.lift(2).getOrElse(""))
      }
      val errs = parsed.flatMap { l =>
        List(
          if (List("match", "non-match", "unsure").contains(l.label)) Nil
          else List("bad label '" + l.label + "' for " + l.candidateId),
          if (l.candidateId.nonEmpty) Nil else List("a label row has no candidateId")
        ).flatten
      } ++ parsed.groupBy(_.candidateId).filter(_._2.size > 1).keys.map("duplicate label for " + _)
      if (errs.isEmpty) Right(parsed) else Left(errs.toList)
    }
  }

  private def parseDecision(line: String): Option[EvalDecision] =
    Wire.read[MatchDecision](line).toOption.map { d =>
      val cand = d.reasons.find(_.startsWith("candidate:")).map(_.stripPrefix("candidate:"))
      val path = d.reasons.find(_.startsWith("path:")).map(_.stripPrefix("path:")).getOrElse("")
      val score =
        d.reasons.find(_.startsWith("score:")).flatMap(s => s.stripPrefix("score:").toDoubleOption)
      EvalDecision(cand.getOrElse(""), d.leftId, d.rightId, d.outcome, path, score)
    }

  def metrics(js: List[Judged]): Metrics = {
    val m = Map("match" -> true, "non-match" -> false).map { case (lab, flag) =>
      lab -> Outcomes.map(o => o -> js.count(j => j.isMatch == flag && j.outcome == o)).toMap
    }
    def n(lab: String, o: String): Int = m(lab)(o)
    val tp = n("match", "ACCEPTED")
    val fp = n("non-match", "ACCEPTED")
    val accepted = tp + fp
    val matches = Outcomes.map(n("match", _)).sum
    val decidedMatches = matches - n("match", "UNRESOLVED")
    val unresolved = n("match", "UNRESOLVED") + n("non-match", "UNRESOLVED")
    val p = if (accepted == 0) None else Some(tp.toDouble / accepted)
    val r = if (matches == 0) None else Some(tp.toDouble / matches)
    val rd = if (decidedMatches == 0) None else Some(tp.toDouble / decidedMatches)
    val f1 = for (pp <- p; rr <- r if pp + rr > 0) yield 2 * pp * rr / (pp + rr)
    Metrics(
      js.size,
      m,
      p,
      r,
      rd,
      f1,
      if (js.isEmpty) None else Some((js.size - unresolved).toDouble / js.size),
      if (js.isEmpty) None else Some(unresolved.toDouble / js.size)
    )
  }

  private def opt(d: Option[Double]): ujson.Value =
    d.map(x => ujson.Num(x): ujson.Value).getOrElse(ujson.Null)

  /** P5-4: the REJECTED pairs of a kind, split into those rejected on the exact-ID path (different
    * ORCIDs or DOIs, never scored) and those rejected by the score, each by human label.
    */
  def rejectedSplit(js: List[Judged]): ujson.Obj = {
    def part(ps: List[Judged]): ujson.Obj = ujson.Obj(
      "pairs" -> ps.size,
      "labeledMatch" -> ps.count(_.isMatch),
      "labeledNonMatch" -> ps.count(!_.isMatch)
    )
    val rejected = js.filter(_.outcome == "REJECTED")
    ujson.Obj(
      "exactPath" -> part(rejected.filter(_.path == "exact_id")),
      "scored" -> part(rejected.filter(_.path != "exact_id"))
    )
  }

  /** The counts behind precision and the two recalls: (true positives, accepted, labeled matches,
    * labeled matches that were decided).
    */
  def counts(m: Metrics): (Int, Int, Int, Int) = {
    val tp = m.matrix("match")("ACCEPTED")
    val accepted = tp + m.matrix("non-match")("ACCEPTED")
    val matches = Outcomes.map(m.matrix("match")(_)).sum
    (tp, accepted, matches, matches - m.matrix("match")("UNRESOLVED"))
  }

  def metricsJson(m: Metrics): ujson.Obj = {
    val (tp, accepted, matches, decided) = counts(m)
    val o = metricsJsonBase(m)
    o("precisionInterval") = Wilson.json(tp, accepted)
    o("recallAmongCandidatePairsInterval") = Wilson.json(tp, matches)
    o("recallAmongDecidedPairsInterval") = Wilson.json(tp, decided)
    o
  }

  private def metricsJsonBase(m: Metrics): ujson.Obj = ujson.Obj(
    "labeledPairs" -> m.labeled,
    "confusionMatrix" -> ujson.Obj.from(m.matrix.toList.sortBy(_._1).map { case (lab, row) =>
      lab -> ujson.Obj.from(Outcomes.map(o => o -> ujson.Num(row(o).toDouble)))
    }),
    "precision" -> opt(m.precision),
    "recallAmongCandidatePairs" -> opt(m.recallAmongCandidatePairs),
    "recallAmongDecidedPairs" -> opt(m.recallAmongDecided),
    "f1" -> opt(m.f1),
    "coverage" -> opt(m.coverage),
    "unresolvedRate" -> opt(m.unresolvedRate)
  )

  /** Joins the labels with the decisions (read from the resolve output) and the assignments. */
  def judge(
      resolveOut: Path,
      labels: List[LabelRow],
      queue: Map[String, Map[String, String]]
  ): (List[Judged], Int) = {
    val dec = lookup(resolveOut, labels.map(_.candidateId).toSet, queue)
    (assemble(labels, dec, queue), labels.count(_.label == "unsure"))
  }

  /** The decision found for a candidate: outcome, path, score, and whether a record existed. */
  final case class Found(outcome: String, path: String, score: Option[Double], recorded: Boolean)

  /** Reads the resolve output once for the given candidates, whatever their label. */
  def lookup(
      resolveOut: Path,
      ids: Set[String],
      queue: Map[String, Map[String, String]]
  ): Map[String, Found] = {
    val wanted = ids
    val found = mutable.HashMap.empty[String, EvalDecision]
    List("accepted", "rejected", "unresolved", "conflict").foreach { dir =>
      JsonLines.foreachLine(resolveOut.resolve(dir)) { line =>
        parseDecision(line).foreach(d =>
          if (wanted.contains(d.candidateId)) found.update(d.candidateId, d)
        )
      }
    }
    // the cluster-level view, for pairs that have no decision (exact-group pairs)
    val endpoints =
      wanted.flatMap(c => queue.get(c).toList.flatMap(q => List(q("left_id"), q("right_id"))))
    val canonical = mutable.HashMap.empty[String, String]
    JsonLines.foreachLine(resolveOut.resolve("assignments")) { line =>
      val a = ujson.read(line).obj
      val id = a("entityId").str
      if (endpoints.contains(id)) canonical.update(id, a("canonicalId").str)
    }
    wanted.flatMap { id =>
      queue.get(id).map { q =>
        val d = found.get(id)
        id -> (d match {
          case Some(x) => Found(x.outcome.wire, x.path, x.score, recorded = true)
          case None    =>
            val same = (canonical.get(q("left_id")), canonical.get(q("right_id"))) match {
              case (Some(a), Some(b)) => a == b
              case _                  => false
            }
            if (same) Found("ACCEPTED", "exact_id", None, recorded = false)
            else Found("UNRESOLVED", "exact_id", None, recorded = false)
        })
      }
    }.toMap
  }

  /** Joins labels with the found decisions. `unsure` rows are left out. */
  def assemble(
      labels: List[LabelRow],
      dec: Map[String, Found],
      queue: Map[String, Map[String, String]]
  ): List[Judged] =
    labels.filter(_.label != "unsure").flatMap { l =>
      for {
        q <- queue.get(l.candidateId)
        x <- dec.get(l.candidateId)
      } yield Judged(
        l.candidateId,
        q.getOrElse("entity_kind", q.getOrElse("kind", "")),
        l.label == "match",
        x.outcome,
        x.path,
        x.score,
        q,
        l.notes,
        x.recorded
      )
    }

  /** The threshold sensitivity table over the scored pairs (paths 3 and 4), one row for each accept
    * threshold above each reject threshold of the grid. The adjudicated outcome is not applied: a
    * score between the thresholds is UNRESOLVED.
    */
  def sensitivity(js: List[Judged]): List[(Double, Double, Metrics)] = {
    val scored = js.filter(_.score.isDefined)
    for {
      a <- Grid
      r <- Grid
      if r < a
    } yield {
      val re = scored.map { j =>
        val s = j.score.get
        j.copy(outcome = if (s >= a) "ACCEPTED" else if (s <= r) "REJECTED" else "UNRESOLVED")
      }
      (a, r, metrics(re))
    }
  }

  /** Cross-source pairs linked by a shared ORCID (mentions) or DOI (works) in a complete exact
    * group, and the share that the candidate set holds. Because J05 collapses the members of a
    * complete group, a silver pair can be missing from the candidates by design; the share is
    * therefore a lower bound on blocking coverage.
    */
  def blockingRecall(chain: Chain, sourceOf: String => String): ujson.Obj = {
    val pairs = mutable.HashMap.empty[Long, String] // pair hash -> namespace
    def h(a: String, b: String): Long = {
      val s = a + "\u0000" + b
      var x = 1125899906842597L
      var i = 0
      while (i < s.length) { x = 31 * x + s.charAt(i); i += 1 }
      x
    }
    JsonLines.foreachLine(chain.exactMatches) { line =>
      Wire.read[ExactIdentifierGroup](line).foreach { g =>
        if (g.namespace == "orcid" || g.namespace == "doi") {
          val kind = if (g.namespace == "orcid") EntityKind.MentionEntity else EntityKind.WorkEntity
          val ms = g.members.filter(_.entityKind == kind).map(_.entityId).take(20)
          for (i <- ms.indices; j <- (i + 1) until ms.size)
            if (sourceOf(ms(i)) != sourceOf(ms(j)) && sourceOf(ms(i)).nonEmpty)
              pairs.update(h(ms(i), ms(j)), g.namespace)
        }
      }
    }
    val hit = mutable.HashSet.empty[Long]
    JsonLines.foreachLine(chain.candidates) { line =>
      Wire.read[MatchCandidate](line).foreach { c =>
        val k = h(c.leftId, c.rightId)
        if (pairs.contains(k)) hit += k
      }
    }
    def per(ns: String): ujson.Obj = {
      val total = pairs.count(_._2 == ns)
      val found = hit.count(k => pairs(k) == ns)
      ujson.Obj(
        "silverPairs" -> total,
        "inCandidateSet" -> found,
        "share" -> (if (total == 0) ujson.Null else ujson.Num(found.toDouble / total))
      )
    }
    ujson.Obj(
      "definition" -> ("cross-source pairs linked by an exact ORCID (mentions) or DOI (works) " +
        "in a complete group, and the share that the J06 candidate set contains; a lower bound, " +
        "because J05 collapses the members of a complete group"),
      "orcid" -> per("orcid"),
      "doi" -> per("doi")
    )
  }

  private def fmt(pattern: String, x: Double): String =
    String.format(java.util.Locale.ROOT, pattern, Double.box(x))

  private def csvRow(cols: List[String]): String = cols.map(Csv.quote).mkString(",") + "\n"

  /** Runs the whole evaluation and writes `evaluation.json`, `evaluation.md`, the sensitivity
    * tables and the error lists below `outDir`. Returns the JSON.
    */
  def run(
      resolveOut: Path,
      labelsCsv: Path,
      queueCsv: Path,
      outDir: Path,
      chain: Option[Chain],
      sourceOf: String => String,
      featuresCsv: Option[Path] = None,
      correctionsCsv: Option[Path] = None,
      adjudications: Option[Path] = None
  ): Either[List[String], ujson.Obj] =
    for {
      _ <- if (hasEntries(outDir)) Left(List(notEmptyMessage(outDir))) else Right(())
      labels <- readLabels(labelsCsv)
      queue <- readQueue(queueCsv)
      _ <- {
        val unknown = labels.map(_.candidateId).filterNot(queue.contains)
        if (unknown.isEmpty) Right(())
        else Left(unknown.map("label for a pair not in the queue: " + _))
      }
      // P5-17: validated before anything is written; a missing file is zero corrections
      corrections <- correctionsCsv.filter(Files.exists(_)) match {
        case Some(p) => Corrections.read(p, labels)
        case None    => Right(Nil)
      }
    } yield {
      val dec = lookup(resolveOut, labels.map(_.candidateId).toSet, queue)
      val judged = assemble(labels, dec, queue)
      val unsure = labels.count(_.label == "unsure")
      val correctedRows = Corrections(labels, corrections)
      val correctedLabels = correctedRows.map(_._1)
      val judgedAfter = assemble(correctedLabels, dec, queue)
      val unsureAfter = correctedLabels.count(_.label == "unsure")
      def unsureKinds(ls: List[LabelRow]): Map[String, Int] = PairKinds.map { k =>
        k -> ls.count { l =>
          l.label == "unsure" && queue
            .get(l.candidateId)
            .exists(q => q.getOrElse("entity_kind", q.getOrElse("kind", "")) == k)
        }
      }.toMap
      val unsureAfterByKind = unsureKinds(correctedLabels)
      // the `unsure` labels left out of every metric, counted for each entity kind (every label is
      // known to be in the queue here)
      val unsureByKind: Map[String, Int] = PairKinds.map { k =>
        k -> labels.count { l =>
          l.label == "unsure" && queue
            .get(l.candidateId)
            .exists(q => q.getOrElse("entity_kind", q.getOrElse("kind", "")) == k)
        }
      }.toMap
      Files.createDirectories(outDir)
      val byKind = ujson.Obj()
      val md = new StringBuilder("# Entity-resolution evaluation\n\n")
      md.append("Labeled pairs used: " + judged.size + ", unsure (left out): " + unsure + "\n\n")
      PairKinds.foreach { kind =>
        val kAll = judged.filter(_.kind == kind)
        val ks = inScope(kAll, "all") // the pairs with a decision record
        val perPath = ujson.Obj()
        (Paths).foreach { p =>
          perPath(p) = metricsJson(metrics(inScope(kAll, p)))
        }
        byKind(kind) = ujson.Obj(
          "all" -> metricsJson(metrics(ks)),
          "byPath" -> perPath,
          ExactGroupCheck -> metricsJson(metrics(inScope(kAll, ExactGroupCheck))),
          "rejected" -> rejectedSplit(ks),
          "unsureLeftOut" -> unsureByKind(kind)
        )
        md.append("## " + kind + " resolution\n\n")
        md.append("Unsure labels left out of every metric: " + unsureByKind(kind) + "\n\n")
        val rs = rejectedSplit(ks)
        md.append(
          "REJECTED on the exact-ID path (different identifiers, not scored): " +
            rs("exactPath")("pairs").num.toInt + " pairs, of which labeled non-match " +
            rs("exactPath")("labeledNonMatch").num.toInt + ", match " +
            rs("exactPath")("labeledMatch").num.toInt + ". REJECTED by score: " +
            rs("scored")("pairs").num.toInt + " pairs, of which labeled non-match " +
            rs("scored")("labeledNonMatch").num.toInt + ", match " +
            rs("scored")("labeledMatch").num.toInt + ".\n\n"
        )
        md.append(
          "Candidate pairs only: the rows below count the labeled pairs that have a decision record. The " +
            ExactGroupCheck + " row holds the labeled pairs with no decision record (cluster-level checks on complete J04 exact groups), counted in no other row.\n\n"
        )
        md.append(
          "| path | pairs | precision | recall (among candidate pairs) | F1 | coverage |\n|---|---|---|---|---|---|\n"
        )
        ("all" :: Paths).foreach { p =>
          val m = metrics(inScope(kAll, p))
          def f(o: Option[Double]) = o.map(x => fmt("%.3f", x)).getOrElse("n/a")
          md.append(
            "| " + p + " | " + m.labeled + " | " + f(m.precision) + " | " + f(
              m.recallAmongCandidatePairs
            ) + " | " + f(m.f1) + " | " + f(m.coverage) + " |\n"
          )
        }
        md.append("\n")
        locally {
          val g = metrics(inScope(kAll, ExactGroupCheck))
          def f(o: Option[Double]) = o.map(x => fmt("%.3f", x)).getOrElse("n/a")
          md.append(
            "| scope | pairs | precision | recall (cluster-level, not candidate pairs) | F1 | coverage |\n|---|---|---|---|---|---|\n"
          )
          md.append(
            "| " + ExactGroupCheck + " | " + g.labeled + " | " + f(g.precision) + " | " + f(
              g.recallAmongCandidatePairs
            ) + " | " + f(g.f1) + " | " + f(g.coverage) + " |\n\n"
          )
        }
        // sensitivity
        val sens = sensitivity(ks)
        val sb = new StringBuilder(
          csvRow(
            List(
              "accept",
              "reject",
              "pairs",
              "tp",
              "fp",
              "precision",
              "recall",
              "f1",
              "coverage",
              "unresolved_rate"
            )
          )
        )
        sens.foreach { case (a, r, m) =>
          sb.append(
            csvRow(
              List(
                fmt("%.2f", a),
                fmt("%.2f", r),
                m.labeled.toString,
                m.matrix("match")("ACCEPTED").toString,
                m.matrix("non-match")("ACCEPTED").toString,
                m.precision.fold("")(_.toString),
                m.recallAmongCandidatePairs.fold("")(_.toString),
                m.f1.fold("")(_.toString),
                m.coverage.fold("")(_.toString),
                m.unresolvedRate.fold("")(_.toString)
              )
            )
          )
        }
        Files.write(
          outDir.resolve("threshold-sensitivity-" + kind + ".csv"),
          sb.toString.getBytes(StandardCharsets.UTF_8)
        )
      }
      // errors; the `features` column comes from the features file (P5-8), which only this entry
      // point reads, and is empty when no features file is given
      val feats: Map[String, Map[String, Double]] =
        featuresCsv.filter(Files.exists(_)).map(ReviewQueue.readFeatures).getOrElse(Map.empty)
      def featJson(id: String): String =
        feats
          .get(id)
          .map(m =>
            ujson.write(ujson.Obj.from(m.toList.sortBy(_._1).map { case (k, v) =>
              k -> ujson.Num(v)
            }))
          )
          .getOrElse("")
      def errorRows(js: List[Judged]): String =
        csvRow(
          List(
            "candidateId",
            "kind",
            "path",
            "outcome",
            "score",
            "left_id",
            "right_id",
            "left_source_record_id",
            "right_source_record_id",
            "left_name",
            "right_name",
            "left_links",
            "right_links",
            "label_notes",
            "features"
          )
        ) + js.map { j =>
          csvRow(
            List(
              j.candidateId,
              j.kind,
              j.path,
              j.outcome,
              j.score.fold("")(_.toString),
              j.queue("left_id"),
              j.queue("right_id"),
              j.queue("left_source_record_id"),
              j.queue("right_source_record_id"),
              j.queue("left_name"),
              j.queue("right_name"),
              j.queue("left_links"),
              j.queue("right_links"),
              j.notes,
              featJson(j.candidateId)
            )
          )
        }.mkString
      val fps = judged.filter(j => !j.isMatch && j.outcome == "ACCEPTED")
      val fns = judged.filter(j => j.isMatch && j.outcome != "ACCEPTED")
      Files.write(
        outDir.resolve("false-positives.csv"),
        errorRows(fps).getBytes(StandardCharsets.UTF_8)
      )
      Files.write(
        outDir.resolve("false-negatives.csv"),
        errorRows(fns).getBytes(StandardCharsets.UTF_8)
      )
      // ----- P5-17: corrected labels, the "after" results, intervals -----
      Files.write(
        outDir.resolve(correctedName(labelsCsv)),
        Corrections.correctedCsv(correctedRows).getBytes(StandardCharsets.UTF_8)
      )
      val changed = corrections.nonEmpty
      def kindJson(js: List[Judged], uk: Map[String, Int]): ujson.Obj =
        ujson.Obj.from(PairKinds.map { kind =>
          val kAll = js.filter(_.kind == kind)
          val ks = inScope(kAll, "all")
          kind -> ujson.Obj(
            "all" -> metricsJson(metrics(ks)),
            "byPath" -> ujson.Obj.from(
              Paths.map(p => p -> metricsJson(metrics(inScope(kAll, p))))
            ),
            ExactGroupCheck -> metricsJson(metrics(inScope(kAll, ExactGroupCheck))),
            "rejected" -> rejectedSplit(ks),
            "unsureLeftOut" -> uk(kind)
          )
        })
      val after = kindJson(judgedAfter, unsureAfterByKind)
      def f3(o: Option[Double]): String = o.map(x => fmt("%.3f", x)).getOrElse("n/a")
      md.append("\n## Label corrections (P5-17)\n\n")
      if (!changed)
        md.append(
          "Corrections applied: 0 (" + (if (correctionsCsv.exists(Files.exists(_)))
                                          "the corrections file has no rows"
                                        else "no corrections file") +
            "). The labels after corrections equal the frozen labels, so every `after` value below equals its `before` value.\n\n"
        )
      else {
        md.append(
          "Corrections applied: " + corrections.size + " (candidateId, old label, new label, date, justification):\n\n"
        )
        corrections.foreach(c =>
          md.append(
            "- " + c.candidateId + ": " + c.oldLabel + " to " + c.newLabel + ", " + c.date + ", " + c.justification + "\n"
          )
        )
        md.append("\nUnsure left out: before " + unsure + ", after " + unsureAfter + ".\n\n")
      }
      md.append(
        "Corrected labels are written to `" + correctedName(
          labelsCsv
        ) + "` in this directory. Nothing is written next to the human labels.\n\n"
      )
      md.append("## Before and after, with 95% Wilson intervals\n\n")
      md.append(
        "Intervals are Wilson score intervals at 95%. `n` is the denominator: accepted pairs for precision, labeled matches for recall. Below n=" +
          Wilson.SmallN + " the interval is marked `small n`. An interval with n=0 is undefined and is shown as such. " +
          "`all` and each path count only pairs with a decision record; `" + ExactGroupCheck +
          "` holds the labeled pairs with no decision record (cluster-level checks on complete J04 exact groups).\n\n"
      )
      PairKinds.foreach { kind =>
        md.append(
          "### " + kind + "\n\n| scope | metric | before (frozen labels) | after (corrected labels) |\n|---|---|---|---|\n"
        )
        ("all" :: Paths ::: List(ExactGroupCheck)).foreach { p =>
          val b = metrics(inScope(judged.filter(_.kind == kind), p))
          val a = metrics(inScope(judgedAfter.filter(_.kind == kind), p))
          val (btp, bacc, bm, _) = counts(b)
          val (atp, aacc, am, _) = counts(a)
          val recallLabel =
            if (p == ExactGroupCheck) "recall (cluster-level, not candidate pairs)"
            else "recall (among candidate pairs)"
          md.append("| " + p + " | labeled pairs | " + b.labeled + " | " + a.labeled + " |\n")
          md.append(
            "| " + p + " | precision | " + Wilson.text(btp, bacc) + " | " + Wilson.text(
              atp,
              aacc
            ) + " |\n"
          )
          md.append(
            "| " + p + " | " + recallLabel + " | " + Wilson.text(
              btp,
              bm
            ) + " | " + Wilson.text(atp, am) + " |\n"
          )
          md.append("| " + p + " | F1 | " + f3(b.f1) + " | " + f3(a.f1) + " |\n")
          md.append("| " + p + " | coverage | " + f3(b.coverage) + " | " + f3(a.coverage) + " |\n")
        }
        md.append("\n")
      }
      md.append(
        "## Held-out rule (P5-17)\n\nAll labels are held-out. The policy, thresholds, weights and prompt were frozen before labeling. This evaluation tunes nothing. The threshold tables are descriptive only. A threshold read from them would be chosen with gold labels and would need a new policy version, reported as such.\n\n"
      )
      if (changed) {
        val fpsA = judgedAfter.filter(j => !j.isMatch && j.outcome == "ACCEPTED")
        val fnsA = judgedAfter.filter(j => j.isMatch && j.outcome != "ACCEPTED")
        Files.write(
          outDir.resolve("false-positives-corrected.csv"),
          errorRows(fpsA).getBytes(StandardCharsets.UTF_8)
        )
        Files.write(
          outDir.resolve("false-negatives-corrected.csv"),
          errorRows(fnsA).getBytes(StandardCharsets.UTF_8)
        )
      }
      // ----- P5-19: the LLM path -----
      val llm = LlmReport.build(resolveOut, adjudications)
      Files.write(
        outDir.resolve("llm-path.json"),
        ujson.write(llm, indent = 2).getBytes(StandardCharsets.UTF_8)
      )
      md.append("## LLM path (P5-19)\n\n")
      PairKinds.foreach { kind =>
        val a = llm("appliedInResolveRun")(kind)
        val c = llm("cacheEntries")("byKind")(kind)
        def rate(v: ujson.Value): String = v("abstentionRate") match {
          case ujson.Null => "n/a"
          case n          => fmt("%.3f", n.num)
        }
        md.append(
          "- " + kind + ": applied in the resolve run " + a(
            "answers"
          ).num.toInt + " answers (" + a("appliedBySharedKey").num.toInt +
            " by shared key), abstention rate " + rate(a) +
            "; cache entries (one per call) " + c(
              "answers"
            ).num.toInt + ", abstention rate " + rate(
              c
            ) + ". Abstain reason codes (cache): " +
            ujson.write(c("abstainReasonCodes")) + ". Invalid reasons (cache): " + ujson.write(
              c("invalidReasons")
            ) + "\n"
        )
      }
      md.append(
        "\nRule: answers applied ≥ calls. A cached answer is applied to every unresolved-band candidate whose canonical input equals the entry's (`applied_by_shared_key`), selected or not, so the answers applied can exceed the calls made. Details in `llm-path.json`.\n\n"
      )
      md.append(BlockingRecallNote + "\n\n")
      val recall = chain.map(c => blockingRecall(c, sourceOf)).getOrElse(ujson.Null)
      val json = ujson.Obj(
        "labeledPairsUsed" -> judged.size,
        "unsureLeftOut" -> unsure,
        "correctionsApplied" -> corrections.size,
        "corrections" -> ujson.Arr.from(
          corrections.map(c =>
            ujson.Obj(
              "candidateId" -> c.candidateId,
              "oldLabel" -> c.oldLabel,
              "newLabel" -> c.newLabel,
              "date" -> c.date,
              "justification" -> c.justification
            )
          )
        ),
        "correctedLabelsFile" -> correctedName(labelsCsv),
        "resolutionBefore" -> byKind,
        "resolutionAfter" -> after,
        "afterEqualsBefore" -> !changed,
        "intervalNote" -> ("95% Wilson score intervals; small sample when n < " + Wilson.SmallN),
        "llmPath" -> llm,
        "pairsWithoutDecisionRecord" -> judged.count(!_.decisionFound),
        "resolution" -> byKind,
        "falsePositives" -> fps.size,
        "falseNegatives" -> fns.size,
        "blockingRecallOnSilverPairs" -> recall,
        "blockingRecallNote" -> BlockingRecallNote,
        "recallStatement" -> RecallStatement,
        "falsePositivesWithoutDecisionRecord" -> fps.count(!_.decisionFound),
        "falseNegativesWithoutDecisionRecord" -> fns.count(!_.decisionFound),
        "thresholdsChosenWithGoldLabels" -> false
      )
      Files.write(
        outDir.resolve("evaluation.json"),
        ujson.write(json, indent = 2).getBytes(StandardCharsets.UTF_8)
      )
      md.append(
        "False positives: " + fps.size + " (see false-positives.csv). False negatives: " + fns.size + " (see false-negatives.csv). Of these, " + fps
          .count(!_.decisionFound) + " false positives and " +
          fns.count(
            !_.decisionFound
          ) + " false negatives have no decision record (" + ExactGroupCheck + ").\n"
      )
      Files.write(outDir.resolve("evaluation.md"), md.toString.getBytes(StandardCharsets.UTF_8))
      json
    }

  private val PairKinds = List("researcher", "work")

  /** P5-21 finding 10: raw results are never overwritten, as for `resolve`. */
  def hasEntries(dir: Path): Boolean =
    Files.isDirectory(dir) && {
      val s = Files.list(dir)
      try s.findFirst().isPresent
      finally s.close()
    }

  def notEmptyMessage(dir: Path): String =
    "output directory is not empty and is never overwritten: " + dir

  /** `labels-v2.csv` gives `labels-v2-corrected.csv`. */
  def correctedName(labelsCsv: Path): String =
    labelsCsv.getFileName.toString.stripSuffix(".csv") + "-corrected.csv"

  /** The queue file as rows keyed by candidateId. */
  def readQueue(csv: Path): Either[List[String], Map[String, Map[String, String]]] = {
    val rows = Csv.parse(new String(Files.readAllBytes(csv), StandardCharsets.UTF_8))
    if (rows.isEmpty) Left(List("empty queue file"))
    else {
      val header = rows.head
      Right(rows.tail.map(r => header.zip(r).toMap).map(m => m("candidateId") -> m).toMap)
    }
  }
}
