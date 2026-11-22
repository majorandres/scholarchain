package org.scholarchain.rag

import org.scholarchain.core.{
  EvidenceBundle,
  EvidenceItem,
  EvidenceType,
  Hashing,
  Ids,
  Provenance,
  SourceType,
  StableIds,
  TimeWindow,
  TruncationNote,
  TruncationReason
}

/** EvidenceBuilder (stage 7, deterministic, phase-09 Q7, K3, D1, D3): assembles the core
  * `EvidenceBundle` from the facts of the graph stages and the semantic entries.
  *
  *   - IDs are `StableIds.evidenceId` (hashed `sc-evidence` IDs), so the same fact in the same
  *     window gives the same ID on every run, and a repeated fact is one item.
  *   - Types: METRIC, PATH, COAUTHOR_EDGE, COMMUNITY or BRIDGE, PUBLICATION, IDENTITY and SEMANTIC.
  *     `PROFILE` is not used (D5). Graph evidence and SEMANTIC evidence are kept apart by type, and
  *     the verifier's rules key on it.
  *   - Bounded: items are kept in order (graph facts first, then semantic entries) until
  *     `rag.limits.maxEvidenceItems` or `rag.limits.maxContextChars` (the characters of the item
  *     texts together) would be passed. The first item that does not fit and every later one are
  *     dropped, and the bundle's `truncation` says which limit was reached and how many items of
  *     each type were dropped. The semantic part has its own budget inside this one,
  *     `rag.semanticContext.maxChars`, which the SemanticContext stage applies.
  *   - Provenance: each item points to its source (`s3Pointer` when the store has one, and the
  *     source record ID in its provenance). The item text is the compact JSON fact, never a full
  *     retrieved document.
  */
final class EvidenceBuilder(cfg: org.scholarchain.core.ScholarChainConfig, served: ServedRun) {

  private val Policy = "evidence-builder@1"
  private val limits = cfg.rag.limits

  private def provenance(record: String): Provenance =
    Provenance(SourceType.ScholarChain, served.datasetSnapshot, record, served.runId, Policy, 1)

  def item(d: EvidenceDraft): EvidenceItem = {
    val text = d.text
    val hash = Hashing.contentHash(text)
    val subjects = d.subjectIds.filter(Ids.isAnyNodeId).distinct
    val metricVersion =
      if (d.evidenceType == EvidenceType.Semantic) None else Some(served.metricVersion)
    EvidenceItem(
      1,
      StableIds.evidenceId(d.evidenceType, hash, d.window, metricVersion, subjects),
      d.evidenceType,
      subjects,
      text,
      hash,
      d.pointer,
      d.window,
      metricVersion,
      provenance(d.sourceRecordId)
    )
  }

  def build(
      planIds: List[String],
      windows: List[TimeWindow],
      graph: List[EvidenceDraft],
      semantic: List[EvidenceDraft]
  ): EvidenceBundle = {
    val all = (graph ++ semantic).map(item)
    val unique = all
      .foldLeft(List.empty[EvidenceItem]) { (acc, i) =>
        if (acc.exists(_.evidenceId == i.evidenceId)) acc else i :: acc
      }
      .reverse

    var kept = List.empty[EvidenceItem]
    var chars = 0L
    var cut = false
    val reasons = scala.collection.mutable.LinkedHashSet.empty[TruncationReason]
    var dropped = List.empty[EvidenceItem]
    unique.foreach { i =>
      if (cut) dropped = i :: dropped
      else if (kept.size >= limits.maxEvidenceItems) {
        cut = true
        reasons += TruncationReason.MaxEvidenceItems
        dropped = i :: dropped
      } else if (chars + i.text.length > limits.maxContextChars) {
        cut = true
        reasons += TruncationReason.MaxContextChars
        dropped = i :: dropped
      } else {
        kept = i :: kept
        chars += i.text.length
      }
    }
    val items = kept.reverse
    val truncation =
      if (dropped.isEmpty) None
      else
        Some(
          TruncationNote(
            reasons.toList,
            dropped.groupBy(_.evidenceType.wire).map { case (k, v) => k -> v.size }
          )
        )
    bundle(planIds, windows, items, truncation)
  }

  def bundle(
      planIds: List[String],
      windows: List[TimeWindow],
      items: List[EvidenceItem],
      truncation: Option[TruncationNote]
  ): EvidenceBundle =
    EvidenceBundle(
      1,
      StableIds.bundleId(planIds, items.map(_.evidenceId)),
      planIds,
      windows,
      served.metricVersion,
      served.runId,
      items,
      truncation,
      provenance("question")
    )

  /** The bundle of an answer that abstains before any evidence exists. */
  def empty(planIds: List[String], windows: List[TimeWindow]): EvidenceBundle =
    bundle(planIds, windows, Nil, None)
}
