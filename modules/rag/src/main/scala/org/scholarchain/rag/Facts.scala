package org.scholarchain.rag

import org.scholarchain.core.{EvidenceType, TimeWindow}

/** One fact before it becomes an evidence item: the type, the subjects, the window, the JSON fact
  * (its `kind` says which fact it is) and a pointer to where it came from. The JSON text is the
  * item's `text`, so the verifier reads the same fact that the model read.
  *
  * Retrieved strings (display names, titles) are data inside JSON strings. They are cleaned by
  * [[Facts.clean]], and they never end up outside a JSON string.
  */
final case class EvidenceDraft(
    evidenceType: EvidenceType,
    subjectIds: List[String],
    window: Option[TimeWindow],
    fact: ujson.Obj,
    pointer: Option[String],
    sourceRecordId: String
) {
  def text: String = ujson.write(fact)
}

/** The fact kinds and their JSON fields (the contract of the evidence bundle):
  *
  *   - `identity`: researcherId, displayName, resolved, queryName, matchedVia, viaMention,
  *     matchPaths, mentionCount, dblpKey, orcid. Entity-resolution status as stored: whether the
  *     vertex is a resolved researcher, how the name matched, and the match paths of the mentions
  *     that resolve to it. No numeric confidence is stored in the Phase 5 outputs, so none is
  *     given.
  *   - `metric`: researcherId, displayName, metric (`P_r`..`W_r`), window, value (decimal string),
  *     rank (ranking rows only), metricVersion, runId. `bridge` is the same for a bridge measure
  *     (`metric` is the property stem). `metricAbsent`: researcherId, window.
  *   - `edge`: edgeId, a, b, aName, bName, window, jointPublicationCount, firstYear, lastYear,
  *     supportingWorkIds, supportingWorkCount, evidencePointer.
  *   - `path`: from, to, window, found, maxHops, hops, researchers, edgeIds.
  *   - `work`: workId, title, year, teamSize (the number of authors), subject, window, venueId.
  *   - `membership`: researcherId, scope (`community` or `component`), groupId, groupSize, window.
  *   - `group`: scope, groupId, window, size, members (id, name), membersTruncated.
  *   - `crossEdges`: communityA, communityB, window, edgeCount, sampleEdgeIds.
  *   - `neighbors`: communityId, window, neighbors (communityId, edgeCount).
  *   - `topicResearcher`: researcherId, displayName, topicId, topicName, window, workCount, rank.
  *   - `affiliation`: researcherId, displayName, institutionId, institutionName,
  *     affiliationRecordCount, rank.
  *   - `semantic`: key, documentType, score, textStatus, text.
  */
object Facts {

  /** Retrieved text as one line of plain data: control characters and the data-block delimiters are
    * neutralized, and it is bounded.
    */
  def clean(s: String, max: Int = 200): String = {
    val kept = s.map(c => if (c >= ' ' && c != '\u007f') c else ' ')
    val broken = neutralize(kept).trim
    if (broken.length <= max) broken else broken.take(max - 3) + "..."
  }

  /** Breaks every run of three `<` or three `>` (the data-block delimiters), until none is left: a
    * single pass leaves `<<<` behind in a run of five (`<<<<<` gives `< < <<<`), which would forge
    * a block opener (review finding 10). A text with no such run is returned unchanged, and a
    * single `<` or `>` is never touched.
    */
  @scala.annotation.tailrec
  def neutralize(s: String): String = {
    val next = s.replace("<<<", "< < <").replace(">>>", "> > >")
    if (next == s) s else neutralize(next)
  }

  def str(v: Option[String]): ujson.Value = v.map(x => ujson.Str(x)).getOrElse(ujson.Null)
  def num(n: Long): ujson.Value = ujson.Num(n.toDouble)
  def opt(n: Option[Long]): ujson.Value = n.map(num).getOrElse(ujson.Null)

  /** Subset match of an expectation against a fact: every key of `expected` is in `actual` with an
    * equal value. Numbers compare as numbers (`2` equals `2.0`), strings and booleans exactly,
    * arrays element by element, objects as subsets. Used by the benchmark.
    */
  def matches(expected: ujson.Value, actual: ujson.Value): Boolean = (expected, actual) match {
    case (e: ujson.Obj, a: ujson.Obj) =>
      e.value.forall { case (k, ev) => a.value.get(k).exists(matches(ev, _)) }
    case (e: ujson.Arr, a: ujson.Arr) =>
      e.value.size == a.value.size && e.value.zip(a.value).forall { case (x, y) => matches(x, y) }
    case (e, a) =>
      def bd(v: ujson.Value): Option[BigDecimal] = v match {
        case ujson.Num(d) => Some(BigDecimal(d))
        case ujson.Str(s) => scala.util.Try(BigDecimal(s)).toOption
        case _            => None
      }
      (e, a) match {
        case (ujson.Str(x), ujson.Str(y)) if x == y => true
        case (ujson.Str(_), ujson.Str(_))           =>
          (bd(e), bd(a)) match {
            case (Some(x), Some(y)) => x.compare(y) == 0
            case _                  => false
          }
        case (ujson.Num(_) | ujson.Str(_), ujson.Num(_) | ujson.Str(_)) =>
          (bd(e), bd(a)) match {
            case (Some(x), Some(y)) => x.compare(y) == 0
            case _                  => false
          }
        case _ => e == a
      }
  }
}
