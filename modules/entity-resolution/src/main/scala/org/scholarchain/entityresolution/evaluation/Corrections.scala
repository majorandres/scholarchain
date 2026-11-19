package org.scholarchain.entityresolution.evaluation

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.time.format.DateTimeParseException

import org.scholarchain.core._
import org.scholarchain.entityresolution.io.JsonLines
import org.scholarchain.entityresolution.model.PairKind
import org.scholarchain.entityresolution.queue.Csv

import scala.collection.mutable

/** One label correction (P5-17). A label may be corrected only for a reason found in the source
  * records, never because the model disagreed; the justification says which.
  */
final case class Correction(
    candidateId: String,
    oldLabel: String,
    newLabel: String,
    date: String,
    justification: String
)

object Corrections {

  val Header: List[String] = List("candidateId", "old_label", "new_label", "date", "justification")
  val Labels: List[String] = List("match", "non-match", "unsure")
  private val IsoDate = "^[0-9]{4}-[0-9]{2}-[0-9]{2}$".r

  /** Reads and validates a corrections file against the frozen labels. Fail closed: every problem
    * is listed, and any problem means no correction is used.
    */
  def read(path: Path, frozen: List[LabelRow]): Either[List[String], List[Correction]] = {
    val rows = Csv.parse(new String(Files.readAllBytes(path), StandardCharsets.UTF_8))
    if (rows.isEmpty || rows.head.map(_.trim) != Header)
      Left(List("corrections file must start with the header " + Header.mkString(",")))
    else {
      val byId = frozen.map(l => l.candidateId -> l.label).toMap
      val parsed = rows.tail.filter(_.exists(_.nonEmpty)).zipWithIndex.map { case (r, i) =>
        (i + 2, r)
      }
      val cs = parsed.map { case (line, r) =>
        val f = (0 until 5).map(k => r.lift(k).getOrElse("").trim).toList
        (line, r.size, Correction(f(0), f(1), f(2), f(3), f(4)))
      }
      val errs = cs.flatMap { case (line, width, c) =>
        val at = "corrections line " + line + " (" + c.candidateId + "): "
        List(
          if (width == Header.size) Nil else List(at + "expected 5 columns, found " + width),
          if (byId.contains(c.candidateId)) Nil
          else List(at + "unknown candidateId, not in the frozen labels"),
          byId.get(c.candidateId) match {
            case Some(l) if l != c.oldLabel =>
              List(at + "old_label '" + c.oldLabel + "' differs from the frozen label '" + l + "'")
            case _ => Nil
          },
          if (Labels.contains(c.newLabel)) Nil
          else List(at + "new_label '" + c.newLabel + "' is not match, non-match or unsure"),
          if (isIsoDate(c.date)) Nil else List(at + "date '" + c.date + "' is not YYYY-MM-DD"),
          if (c.justification.nonEmpty) Nil else List(at + "empty justification"),
          if (c.oldLabel == c.newLabel) List(at + "no-op correction (old_label equals new_label)")
          else Nil
        ).flatten
      } ++ cs
        .map(_._3.candidateId)
        .groupBy(identity)
        .filter(_._2.size > 1)
        .keys
        .toList
        .sorted
        .map("duplicate correction for " + _)
      if (errs.isEmpty) Right(cs.map(_._3)) else Left(errs)
    }
  }

  def isIsoDate(s: String): Boolean =
    IsoDate.findFirstIn(s).isDefined && (try {
      LocalDate.parse(s); true
    } catch { case _: DateTimeParseException => false })

  /** The frozen labels with the corrections applied, each row flagged. */
  def apply(frozen: List[LabelRow], cs: List[Correction]): List[(LabelRow, Boolean)] = {
    val by = cs.map(c => c.candidateId -> c).toMap
    frozen.map(l => by.get(l.candidateId).fold((l, false))(c => (l.copy(label = c.newLabel), true)))
  }

  /** `labels-v2-corrected.csv`: the columns of the labels file plus `corrected`. */
  def correctedCsv(rows: List[(LabelRow, Boolean)]): String =
    ("candidateId,label,notes,corrected\n" +: rows.map { case (l, flag) =>
      List(l.candidateId, l.label, l.notes, flag.toString).map(Csv.quote).mkString(",") + "\n"
    }).mkString
}

/** 95% Wilson score interval for a proportion (P5-17). */
object Wilson {
  val Z: Double = 1.959963984540054

  /** Below this denominator the interval is wide and a point value is easily over-read. */
  val SmallN: Int = 30

  /** `None` when n is 0: the interval is undefined. */
  def interval(successes: Int, n: Int): Option[(Double, Double)] =
    if (n <= 0) None
    else {
      val p = successes.toDouble / n
      val z2 = Z * Z
      val denom = 1 + z2 / n
      val centre = (p + z2 / (2.0 * n)) / denom
      val half = Z * math.sqrt(p * (1 - p) / n + z2 / (4.0 * n * n)) / denom
      Some((math.max(0.0, centre - half), math.min(1.0, centre + half)))
    }

  def json(successes: Int, n: Int): ujson.Obj = {
    val iv = interval(successes, n)
    ujson.Obj(
      "method" -> "wilson-score",
      "level" -> 0.95,
      "successes" -> successes,
      "n" -> n,
      "defined" -> iv.isDefined,
      "lower" -> iv.map(x => ujson.Num(x._1): ujson.Value).getOrElse(ujson.Null),
      "upper" -> iv.map(x => ujson.Num(x._2): ujson.Value).getOrElse(ujson.Null),
      "smallSample" -> (n < SmallN),
      "note" -> (if (n == 0) "undefined: the denominator is 0"
                 else if (n < SmallN)
                   "small sample: n is below " + SmallN + ", read the interval, not the point value"
                 else "")
    )
  }

  def text(successes: Int, n: Int): String = Wilson.interval(successes, n) match {
    case None         => "undefined (n=0)"
    case Some((l, u)) =>
      val s = String.format(
        java.util.Locale.ROOT,
        "%.3f [%.3f, %.3f] n=%d",
        Double.box(successes.toDouble / n),
        Double.box(l),
        Double.box(u),
        Int.box(n)
      )
      if (n < SmallN) s + " (small n)" else s
  }
}

/** What the LLM path did, by entity kind (P5-19), from the resolve outputs and the adjudication
  * cache. Reads no label.
  */
object LlmReport {

  private def bump(m: mutable.TreeMap[String, Int], k: String): Unit =
    m.update(k, m.getOrElse(k, 0) + 1)

  private def obj(m: collection.Map[String, Int]): ujson.Obj =
    ujson.Obj.from(m.toList.sortBy(_._1).map { case (k, v) => k -> ujson.Num(v.toDouble) })

  private final class Tally {
    var total = 0
    var sharedKey = 0
    val answers = mutable.TreeMap.empty[String, Int]
    val abstainReasons = mutable.TreeMap.empty[String, Int]
    val invalidReasons = mutable.TreeMap.empty[String, Int]
    def add(answer: String, reasonCodes: List[String], invalidCode: String): Unit = {
      total += 1
      bump(answers, answer)
      if (answer == "abstain") reasonCodes.foreach(bump(abstainReasons, _))
      if (answer == "invalid_response") bump(invalidReasons, invalidCode)
    }
    def json: ujson.Obj = {
      val abstained = answers.getOrElse("abstain", 0) + answers.getOrElse("invalid_response", 0)
      ujson.Obj(
        "answers" -> total,
        "byAnswer" -> obj(answers),
        "abstainOrInvalid" -> abstained,
        "abstentionRate" -> (if (total == 0) ujson.Null else ujson.Num(abstained.toDouble / total)),
        "abstainReasonCodes" -> obj(abstainReasons),
        "invalidReasons" -> obj(invalidReasons)
      )
    }
  }

  private def byKind(): Map[String, Tally] = PairKind.all.map(_.label -> new Tally).toMap

  def build(resolveOut: Path, cache: Option[Path]): ujson.Obj = {
    // the decisions of the resolve run that carry an LLM answer
    val applied = byKind()
    List("accepted", "rejected", "unresolved", "conflict").foreach { dir =>
      JsonLines.foreachLine(resolveOut.resolve(dir)) { line =>
        Wire.read[MatchDecision](line).foreach { d =>
          d.reasons.find(r => r.startsWith("llm:")).foreach { tag =>
            val kind = PairKind.of(d.leftId).map(_.label).getOrElse("researcher")
            val codes = d.reasons
              .find(_.startsWith("llm_reasons:"))
              .map(_.stripPrefix("llm_reasons:").split(",").toList.filter(_.nonEmpty))
              .getOrElse(Nil)
            val detail = d.reasons
              .find(_.startsWith("llm_detail:"))
              .map(_.stripPrefix("llm_detail:"))
              .getOrElse("")
            applied(kind).add(
              tag.stripPrefix("llm:"),
              codes,
              detail.takeWhile(c => c != ':' && c != ' ')
            )
            if (d.reasons.exists(_.startsWith("llm_shared_key_from:"))) applied(kind).sharedKey += 1
          }
        }
      }
    }
    val cached = byKind()
    var cacheLines = 0
    val keys = mutable.HashSet.empty[String]
    cache.filter(Files.exists(_)).foreach { p =>
      val c = new org.scholarchain.entityresolution.adjudication.AdjudicationCache(p)
      c.entries.foreach { e =>
        cacheLines += 1
        keys += e.key
        val answer =
          if (e.status == org.scholarchain.entityresolution.adjudication.CacheEntry.InvalidResponse)
            "invalid_response"
          else e.decision
        cached
          .getOrElse(e.kind, cached("researcher"))
          .add(answer, e.reasonCodes, e.detail.takeWhile(ch => ch != ':' && ch != ' '))
      }
    }
    ujson.Obj(
      "definition" -> ("abstention rate = (abstain + invalid_response) / answers. 'appliedInResolveRun' " +
        "counts the decisions of the resolve output that carry an LLM answer; 'cacheEntries' counts " +
        "the entries of the adjudication cache, applied or not, one for each call made. " +
        "Rule: answers applied ≥ calls. A cached answer is applied to every unresolved-band " +
        "candidate whose canonical input equals the entry's, selected or not; " +
        "'appliedBySharedKey' (the counter applied_by_shared_key) counts the answers applied " +
        "to a candidate other than the one the entry was written for."),
      "appliedInResolveRun" -> ujson.Obj.from(PairKind.all.map { k =>
        val j = applied(k.label).json
        j("appliedBySharedKey") = applied(k.label).sharedKey
        k.label -> j
      }),
      "cacheEntries" -> ujson.Obj(
        "file" -> cache.map(p => ujson.Str(p.toString): ujson.Value).getOrElse(ujson.Null),
        "present" -> cache.exists(Files.exists(_)),
        "entries" -> cacheLines,
        "byKind" -> ujson.Obj.from(PairKind.all.map(k => k.label -> cached(k.label).json))
      )
    )
  }
}
