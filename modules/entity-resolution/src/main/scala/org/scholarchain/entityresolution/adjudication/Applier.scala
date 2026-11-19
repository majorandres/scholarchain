package org.scholarchain.entityresolution.adjudication

import org.scholarchain.core.{MatchCandidate, MatchOutcome}
import org.scholarchain.entityresolution.model.{Counters, EntityDetail}

/** What a cached adjudication means for a candidate: the outcome and its reasons. ACCEPTED and
  * REJECTED only for a valid accept or reject. An abstain and an invalid response stay UNRESOLVED.
  */
final case class Adjudicated(outcome: MatchOutcome, confidence: Double, reasons: List[String])

/** Applies cached adjudications to unresolved-band candidates during `resolve`. A cache entry
  * counts only when its key matches the key recomputed from the pair's current input, the prompt
  * version, the model and the policy version, so a changed input, prompt, model or policy never
  * reuses an old answer. Nothing here calls a model, and the model never alters a record: the
  * decision is mapped onto the candidate's own endpoints.
  */
final class CacheApplier(
    cache: AdjudicationCache,
    details: Map[String, EntityDetail],
    promptVersion: String,
    model: String,
    policyVersion: String,
    counters: Counters
) {

  /** An entry applies when its key equals the key recomputed for this candidate, whichever
    * candidate it was first written for: two candidates with the same canonical input share one
    * entry (`adjudicate` hits by key). When this candidate ID has entries but none matches the
    * recomputed key, the entries are stale and nothing is applied.
    */
  private val applied = scala.collection.mutable.TreeSet.empty[String]

  /** The cache keys that `apply` has used so far. */
  def appliedKeys: Set[String] = applied.toSet

  def apply(c: MatchCandidate): Option[Adjudicated] = {
    val prepared = Prepared.of(details, c)
    // a candidate in the unresolved band whose details could not be loaded is counted, not dropped
    if (prepared.isEmpty) counters.inc("adjudication.details_missing")
    val current = prepared.map(_.key(promptVersion, model, policyVersion))
    current.flatMap(cache.get) match {
      case Some(e) =>
        val shared = e.candidateId != c.candidateId
        if (shared) counters.inc("adjudication.applied_by_shared_key")
        applied += e.key
        Some(map(e, shared))
      case None =>
        if (cache.forCandidate(c.candidateId).nonEmpty)
          counters.inc("adjudication.stale_cache_entry")
        None
    }
  }

  private def map(e: CacheEntry, shared: Boolean): Adjudicated = {
    val a = mapEntry(e)
    if (shared) a.copy(reasons = a.reasons :+ "llm_shared_key_from:" + e.candidateId) else a
  }

  private def mapEntry(e: CacheEntry): Adjudicated = {
    val tag = "prompt:" + e.promptVersion + " model:" + e.model
    if (e.status == CacheEntry.InvalidResponse) {
      counters.inc("adjudication.applied.invalid_response")
      Adjudicated(
        MatchOutcome.Unresolved,
        0.0,
        List("llm:invalid_response", "llm_detail:" + e.detail.take(80), tag)
      )
    } else
      e.decision match {
        case "accept" =>
          counters.inc("adjudication.applied.accept")
          Adjudicated(
            MatchOutcome.Accepted,
            e.confidence,
            List("llm:accept", "llm_reasons:" + e.reasonCodes.mkString(","), tag)
          )
        case "reject" =>
          counters.inc("adjudication.applied.reject")
          Adjudicated(
            MatchOutcome.Rejected,
            e.confidence,
            List("llm:reject", "llm_reasons:" + e.reasonCodes.mkString(","), tag)
          )
        case _ =>
          counters.inc("adjudication.applied.abstain")
          Adjudicated(
            MatchOutcome.Unresolved,
            e.confidence,
            List("llm:abstain", "llm_reasons:" + e.reasonCodes.mkString(","), tag)
          )
      }
  }
}
