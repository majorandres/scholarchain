package org.scholarchain.entityresolution.resolve

import org.scholarchain.core._
import org.scholarchain.entityresolution.adjudication.CacheApplier
import org.scholarchain.entityresolution.exact.ExactLinks
import org.scholarchain.entityresolution.keys.{ExactIds, MatchFeatures, Names}
import org.scholarchain.entityresolution.model._
import org.scholarchain.entityresolution.scoring.{Band, Scorer}

/** The verdict on one candidate pair. `path` says which E6 path decided it. A rejected or
  * unresolved score belongs to path 3 (`probabilistic`); an adjudicated pair to `llm_adjudicated`.
  */
final case class Decision(
    outcome: MatchOutcome,
    path: MatchPath,
    score: Option[Double],
    confidence: Double,
    reasons: List[String],
    adjudicated: Boolean
)

/** Applies the E6 paths to one candidate, in this order:
  *
  *   1. authoritative identifiers disagree (`f1.id_*_conflict`): CONFLICT, never scored or merged;
  *   2. both endpoints are in one complete exact group (path 1, `exact_id`): ACCEPTED;
  *   3. both endpoints are in one conflict group: CONFLICT (a conflict group is never a merge);
  *   4. two mentions of one work that exact DOI or arXiv groups join, at the same author position
  *      or with a unique compatible name on each side (path 2): ACCEPTED;
  *   5. the score (path 3): ACCEPTED at or above the accept threshold, REJECTED at or below the
  *      reject threshold, else UNRESOLVED;
  *   6. an UNRESOLVED pair with a valid cached adjudication takes its outcome (path 4).
  *
  * A candidate whose endpoints are both in one truncated group is never merged because of the
  * group; only its own evidence counts, and the reason `exact_group_truncated` is attached.
  *
  * Policy v2 (`rules.idDiffersRejects`) changes steps 1 to 3. The order becomes: one complete exact
  * group (ACCEPTED); one conflict group (CONFLICT); different ORCIDs (researchers) or different
  * DOIs (works), which are REJECTED on path 1 with `id_differs:orcid` or `id_differs:doi` and are
  * never scored; one suspect group (UNRESOLVED, `suspect_identifier`).
  */
final class Decider(
    scorer: Scorer,
    mentions: scala.collection.Map[String, MentionRec],
    exact: ExactLinks,
    teams: Map[String, Vector[(Int, String)]],
    applier: Option[CacheApplier],
    counters: Counters
) {

  /** Parsed names are cached: the same mention appears in many candidates. */
  private val parsed =
    new java.util.HashMap[String, org.scholarchain.entityresolution.keys.ParsedName]()
  private def parse(raw: String) = {
    var p = parsed.get(raw)
    if (p == null) {
      p = Names.parse(raw)
      if (parsed.size < 200000) parsed.put(raw, p)
    }
    p
  }

  private def conflictNamespaces(f: Map[String, Double]): List[String] =
    ExactIds.Namespaces.toList.sorted.filter(ns =>
      f.getOrElse(MatchFeatures.Name.idConflict(ns), 0.0) > 0.0
    )

  /** Path 2. Returns the reason when the pair is a deterministic bibliographic match. */
  def deterministic(leftId: String, rightId: String): Option[String] =
    for {
      l <- mentions.get(leftId)
      r <- mentions.get(rightId)
      if l.workId != r.workId && exact.sameWork(l.workId, r.workId)
      nl = parse(l.rawName)
      nr = parse(r.rawName)
      if Names.compatible(nl, nr)
      why <-
        if (l.position == r.position) Some("same_position")
        else
          (teams.get(l.workId), teams.get(r.workId)) match {
            case (Some(tl), Some(tr)) =>
              val s1 = tl.filter(m => Names.compatible(parse(m._2), nr)).map(_._1)
              val s2 = tr.filter(m => Names.compatible(parse(m._2), nl)).map(_._1)
              if (s1 == Vector(l.position) && s2 == Vector(r.position))
                Some("unique_compatible_name")
              else None
            case _ => None
          }
    } yield why

  private val rules = scorer.policy.rules

  /** Policy v1: different authoritative IDs are a CONFLICT, whatever the namespace. */
  private def v1IdConflict(c: MatchCandidate, truncTag: List[String]): Option[Decision] = {
    val conflicts = conflictNamespaces(c.features)
    if (conflicts.isEmpty) None
    else
      Some(
        Decision(
          MatchOutcome.Conflict,
          MatchPath.ExactId,
          None,
          1.0,
          List("id_conflict:" + conflicts.mkString(",")) ++ truncTag,
          adjudicated = false
        )
      )
  }

  /** P5-4: two researcher mentions with different ORCIDs, or two works with different DOIs, are
    * distinct by the authority of the identifier: REJECTED on path 1, never scored. The other
    * namespaces are not decided here (OpenAlex author IDs are not curated, P5-5).
    */
  private def idDiffers(kind: PairKind, c: MatchCandidate): Option[Decision] = {
    val ns = if (kind == PairKind.Researcher) "orcid" else "doi"
    if (c.features.getOrElse(MatchFeatures.Name.idConflict(ns), 0.0) > 0.0) {
      Some(
        Decision(
          MatchOutcome.Rejected,
          MatchPath.ExactId,
          None,
          1.0,
          List("id_differs:" + ns),
          adjudicated = false
        )
      )
    } else None
  }

  private def sameExactDecision(c: MatchCandidate): Option[Decision] =
    if (exact.sameExact(c.leftId, c.rightId))
      Some(
        Decision(
          MatchOutcome.Accepted,
          MatchPath.ExactId,
          Some(1.0),
          1.0,
          List("exact_group"),
          adjudicated = false
        )
      )
    else None

  private def conflictGroupDecision(c: MatchCandidate): Option[Decision] =
    exact
      .sharedConflictGroup(c.leftId, c.rightId)
      .map(g =>
        Decision(
          MatchOutcome.Conflict,
          MatchPath.ExactId,
          None,
          1.0,
          List("exact_group_conflict:" + g.key + ":" + g.conflictNamespaces.mkString(",")),
          adjudicated = false
        )
      )

  /** P5-6: both ends are members of one suspect group. The group is not trusted and no other
    * evidence is looked at: the pair stays UNRESOLVED (path 1, never scored, never merged).
    */
  private def suspectGroupDecision(c: MatchCandidate): Option[Decision] =
    exact
      .sharedSuspectGroup(c.leftId, c.rightId)
      .map(g =>
        Decision(
          MatchOutcome.Unresolved,
          MatchPath.ExactId,
          None,
          0.0,
          List("suspect_identifier:" + g.key, "group_member_count:" + g.memberCount),
          adjudicated = false
        )
      )

  def decide(c: MatchCandidate): Decision = {
    val kind = PairKind.of(c.leftId).getOrElse(PairKind.Researcher)
    val truncated = exact.sharedTruncatedGroup(c.leftId, c.rightId)
    val truncTag = truncated.map(g => "exact_group_truncated:" + g.key).toList
    val early: Option[Decision] =
      if (rules.idDiffersRejects)
        // v2: an exact group or a conflict group first (the evidence that says "same"), then the
        // identifiers that differ, then a suspect group
        sameExactDecision(c)
          .orElse(conflictGroupDecision(c))
          .orElse(idDiffers(kind, c))
          .orElse(suspectGroupDecision(c))
      else
        v1IdConflict(c, truncTag).orElse(sameExactDecision(c)).orElse(conflictGroupDecision(c))
    early.getOrElse {
      val det = if (kind == PairKind.Researcher) deterministic(c.leftId, c.rightId) else None
      det match {
        case Some(why) =>
          Decision(
            MatchOutcome.Accepted,
            MatchPath.DeterministicBibliographic,
            Some(1.0),
            1.0,
            List("same_work:" + why) ++ truncTag,
            adjudicated = false
          )
        case None => probabilistic(c, kind, truncTag)
      }
    }
  }

  private def probabilistic(c: MatchCandidate, kind: PairKind, truncTag: List[String]): Decision = {
    val s = scorer.score(kind, c.features)
    val tag =
      List("score:" + String.format(java.util.Locale.ROOT, "%.4f", Double.box(s))) ++ truncTag
    scorer.band(s) match {
      case Band.Accept =>
        Decision(
          MatchOutcome.Accepted,
          MatchPath.Probabilistic,
          Some(s),
          s,
          tag,
          adjudicated = false
        )
      case Band.Reject =>
        Decision(
          MatchOutcome.Rejected,
          MatchPath.Probabilistic,
          Some(s),
          1.0 - s,
          tag,
          adjudicated = false
        )
      case Band.Unresolved =>
        applier.flatMap(_.apply(c)) match {
          case Some(a) =>
            Decision(
              a.outcome,
              MatchPath.LlmAdjudicated,
              Some(s),
              a.confidence,
              tag ++ a.reasons,
              adjudicated = true
            )
          case None =>
            Decision(
              MatchOutcome.Unresolved,
              MatchPath.Probabilistic,
              Some(s),
              s,
              tag ++ List("in_unresolved_band"),
              adjudicated = false
            )
        }
    }
  }
}

object Decisions {

  /** The MatchDecision record of a candidate verdict. `chosenId` is set only on ACCEPTED, and it is
    * one of the two candidate endpoints (the smaller ID, which both endpoints share after the merge
    * only as a representative; the canonical ID is chosen later by clustering).
    */
  def record(
      c: MatchCandidate,
      d: Decision,
      policyVersion: String,
      runId: String
  ): MatchDecision =
    build(
      c.leftId,
      c.rightId,
      d,
      List("path:" + d.path.wire, "candidate:" + c.candidateId, "policy:" + policyVersion),
      c.provenance.snapshot,
      c.candidateId,
      policyVersion,
      runId
    )

  def build(
      left: String,
      right: String,
      d: Decision,
      head: List[String],
      snapshot: String,
      sourceRecordId: String,
      policyVersion: String,
      runId: String
  ): MatchDecision =
    MatchDecision(
      SchemaVersions.Records,
      StableIds.matchDecisionId(left, right, policyVersion),
      left,
      right,
      d.outcome,
      math.max(0.0, math.min(1.0, d.confidence)),
      head ++ d.reasons,
      d.adjudicated,
      if (d.outcome == MatchOutcome.Accepted) Some(left) else None,
      Provenance(
        SourceType.ScholarChain,
        snapshot,
        sourceRecordId,
        runId,
        policyVersion,
        SchemaVersions.Records
      )
    )
}
