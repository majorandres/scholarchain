package org.scholarchain.core

import upickle.default.{macroRW, ReadWriter}

/*
 * Wire contract, schema version 1 (SchemaVersions.Records).
 *  - JSON object per record, field names are the Scala field names.
 *  - Option[T] is the bare value for Some and null (or an absent field) for None (uPickle 4.x
 *    default).
 *  - Enums are JSON strings (see Enums.scala). Lists are JSON arrays. Maps with String keys are
 *    JSON objects.
 *  - Every record has `schemaVersion` and `provenance`.
 */

/** Closed range of years. Invalid when startYear > endYear. */
final case class TimeWindow(startYear: Int, endYear: Int)

object TimeWindow {
  implicit val rw: ReadWriter[TimeWindow] = macroRW
  implicit val validator: Validator[TimeWindow] = new Validator[TimeWindow] {
    def validate(w: TimeWindow): List[String] =
      if (w.startYear <= w.endYear) Nil
      else List("time window start year " + w.startYear + " is after end year " + w.endYear)
  }
}

/** A dataset snapshot used by a run. */
final case class DatasetSnapshot(source: SourceType, snapshot: String)

object DatasetSnapshot {
  implicit val rw: ReadWriter[DatasetSnapshot] = macroRW
  implicit val validator: Validator[DatasetSnapshot] = new Validator[DatasetSnapshot] {
    def validate(s: DatasetSnapshot): List[String] = Checks.nonEmpty("snapshot", s.snapshot)
  }
}

/** Where a run wrote an output. The URI is a configured location, never a literal in code. */
final case class OutputLocation(name: String, uri: String)

object OutputLocation {
  implicit val rw: ReadWriter[OutputLocation] = macroRW
  implicit val validator: Validator[OutputLocation] = new Validator[OutputLocation] {
    def validate(o: OutputLocation): List[String] =
      Checks.all(Checks.nonEmpty("name", o.name), Checks.nonEmpty("uri", o.uri))
  }
}

/** Provenance: source dataset, snapshot, source record ID, run ID, and the policy or schema version
  * that produced the record.
  */
final case class Provenance(
    sourceDataset: SourceType,
    snapshot: String,
    sourceRecordId: String,
    runId: String,
    policyVersion: String,
    schemaVersion: Int
)

object Provenance {
  implicit val rw: ReadWriter[Provenance] = macroRW
  implicit val validator: Validator[Provenance] = new Validator[Provenance] {
    def validate(p: Provenance): List[String] = Checks.all(
      Checks.nonEmpty("provenance.snapshot", p.snapshot),
      Checks.nonEmpty("provenance.sourceRecordId", p.sourceRecordId),
      Checks.idCheck("provenance.runId", p.runId, Ids.isRunId),
      Checks.nonEmpty("provenance.policyVersion", p.policyVersion),
      Checks.schema(p.schemaVersion)
    )
  }
}

final case class WorkRecord(
    schemaVersion: Int,
    workId: String,
    title: String,
    year: Option[Int],
    venueId: Option[String],
    workType: String,
    externalIds: List[String],
    provenance: Provenance
)

object WorkRecord {
  implicit val rw: ReadWriter[WorkRecord] = macroRW
  implicit val validator: Validator[WorkRecord] = new Validator[WorkRecord] {
    def validate(r: WorkRecord): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck("workId", r.workId, Ids.isWorkId),
      Checks.nonEmpty("title", r.title),
      r.venueId.toList.flatMap(v => Checks.idCheck("venueId", v, Ids.isVenueId)),
      Checks.nonEmpty("workType", r.workType),
      Checks.idsCheck("externalIds", r.externalIds, Ids.isWorkId),
      Checks.nested("provenance", r.provenance)
    )
  }
}

final case class AuthorMention(
    schemaVersion: Int,
    mentionId: String,
    workId: String,
    position: Int,
    rawName: String,
    normalizedName: String,
    externalIds: List[String],
    affiliation: Option[String],
    provenance: Provenance
)

object AuthorMention {
  implicit val rw: ReadWriter[AuthorMention] = macroRW
  implicit val validator: Validator[AuthorMention] = new Validator[AuthorMention] {
    def validate(r: AuthorMention): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck("mentionId", r.mentionId, Ids.isMentionId),
      Checks.idCheck("workId", r.workId, Ids.isWorkId),
      Checks.nonNegative("position", r.position),
      Checks.nonEmpty("rawName", r.rawName),
      Checks.nonEmpty("normalizedName", r.normalizedName),
      Checks.idsCheck("externalIds", r.externalIds, Ids.isResearcherId),
      Checks.nested("provenance", r.provenance)
    )
  }
}

final case class CanonicalResearcher(
    schemaVersion: Int,
    researcherId: String,
    displayName: String,
    externalIds: List[String],
    nameVariants: List[String],
    provenance: Provenance
)

object CanonicalResearcher {
  implicit val rw: ReadWriter[CanonicalResearcher] = macroRW
  implicit val validator: Validator[CanonicalResearcher] = new Validator[CanonicalResearcher] {
    def validate(r: CanonicalResearcher): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck("researcherId", r.researcherId, Ids.isResearcherId),
      Checks.nonEmpty("displayName", r.displayName),
      Checks.idsCheck("externalIds", r.externalIds, Ids.isResearcherId),
      Checks.nested("provenance", r.provenance)
    )
  }
}

final case class AuthorshipRecord(
    schemaVersion: Int,
    workId: String,
    researcherId: String,
    mentionId: String,
    position: Int,
    matchConfidence: Double,
    provenance: Provenance
)

object AuthorshipRecord {
  implicit val rw: ReadWriter[AuthorshipRecord] = macroRW
  implicit val validator: Validator[AuthorshipRecord] = new Validator[AuthorshipRecord] {
    def validate(r: AuthorshipRecord): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck("workId", r.workId, Ids.isWorkId),
      Checks.idCheck("researcherId", r.researcherId, Ids.isResearcherId),
      Checks.idCheck("mentionId", r.mentionId, Ids.isMentionId),
      Checks.nonNegative("position", r.position),
      Checks.unit("matchConfidence", r.matchConfidence),
      Checks.nested("provenance", r.provenance)
    )
  }
}

/** The authors of one work. researcherIds are byte-order sorted and distinct. */
final case class PublicationTeam(
    schemaVersion: Int,
    workId: String,
    year: Option[Int],
    researcherIds: List[String],
    provenance: Provenance
)

object PublicationTeam {
  implicit val rw: ReadWriter[PublicationTeam] = macroRW
  implicit val validator: Validator[PublicationTeam] = new Validator[PublicationTeam] {
    def validate(r: PublicationTeam): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck("workId", r.workId, Ids.isWorkId),
      Checks.idsCheck("researcherIds", r.researcherIds, Ids.isResearcherId),
      if (r.researcherIds == ByteOrder.sortedDistinct(r.researcherIds)) Nil
      else List("researcherIds must be sorted by byte order and distinct"),
      Checks.nested("provenance", r.provenance)
    )
  }
}

/** An undirected coauthor pair from one work. researcherA sorts before researcherB (C4).
  *
  * Before identity resolution the endpoints are author mention IDs (`sc-mention:v1:...`); after it
  * they are researcher IDs. Both endpoints must be the same kind. positionA and positionB are the
  * 0-based author positions in the work's author sequence of the endpoint held in researcherA and
  * researcherB, so each position travels with its endpoint when the pair is ordered. Build pairs
  * with `UndirectedPair.canonicalWithPositions`.
  */
final case class CoauthorPairCandidate(
    schemaVersion: Int,
    researcherA: String,
    researcherB: String,
    workId: String,
    year: Option[Int],
    positionA: Int,
    positionB: Int,
    provenance: Provenance
)

object CoauthorPairCandidate {
  implicit val rw: ReadWriter[CoauthorPairCandidate] = macroRW
  implicit val validator: Validator[CoauthorPairCandidate] = new Validator[CoauthorPairCandidate] {
    def validate(r: CoauthorPairCandidate): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck(
        "researcherA",
        r.researcherA,
        id => Ids.isMentionId(id) || Ids.isResearcherId(id)
      ),
      Checks.idCheck(
        "researcherB",
        r.researcherB,
        id => Ids.isMentionId(id) || Ids.isResearcherId(id)
      ),
      if (
        r.researcherA != null && r.researcherB != null &&
        Ids.isMentionId(r.researcherA) != Ids.isMentionId(r.researcherB)
      )
        List("researcherA and researcherB must both be mention IDs or both be researcher IDs")
      else Nil,
      Checks.pair("researcherA", r.researcherA, "researcherB", r.researcherB),
      Checks.idCheck("workId", r.workId, Ids.isWorkId),
      if (r.positionA >= 0) Nil else List("positionA must be >= 0, got " + r.positionA),
      if (r.positionB >= 0) Nil else List("positionB must be >= 0, got " + r.positionB),
      if (r.positionA != r.positionB) Nil
      else List("positionA and positionB must differ, got " + r.positionA),
      Checks.nested("provenance", r.provenance)
    )
  }
}

/** Hadoop to entity resolution hand-off: a candidate pair from blocking. leftId sorts before
  * rightId. Both endpoints are the same kind: two mention IDs, two researcher IDs (researcher
  * blocking), or two work IDs (work blocking). A mixed pair is invalid. Not only "mention or
  * researcher": work-work endpoints are ratified inside schemaVersion 1 (P4-25); no schema version
  * or stable-ID formula changes.
  */
final case class MatchCandidate(
    schemaVersion: Int,
    candidateId: String,
    leftId: String,
    rightId: String,
    blockingKey: String,
    features: Map[String, Double],
    provenance: Provenance
)

object MatchCandidate {
  implicit val rw: ReadWriter[MatchCandidate] = macroRW
  private def endpoint(id: String): Boolean = Ids.entityKindOf(id).isDefined
  implicit val validator: Validator[MatchCandidate] = new Validator[MatchCandidate] {
    def validate(r: MatchCandidate): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck("candidateId", r.candidateId, Ids.isHashed("sc-candidate", _)),
      Checks.idCheck("leftId", r.leftId, endpoint),
      Checks.idCheck("rightId", r.rightId, endpoint),
      Checks.sameKind("leftId", r.leftId, "rightId", r.rightId),
      Checks.pair("leftId", r.leftId, "rightId", r.rightId),
      Checks.nonEmpty("blockingKey", r.blockingKey),
      r.features.toList.sortBy(_._1).flatMap { case (k, v) =>
        if (v.isNaN || v.isInfinity) List("feature " + k + " must be finite") else Nil
      },
      Checks.nested("provenance", r.provenance)
    )
  }
}

/** Entity-resolution decision. chosenId, when present, is the matched identifier and must be one of
  * leftId or rightId: a decision never creates an identifier outside the candidates. leftId and
  * rightId are two IDs of the same kind: two mention IDs, two researcher IDs or two work IDs
  * (ratified inside schemaVersion 1, P4-25); a mixed-kind pair is invalid.
  */
final case class MatchDecision(
    schemaVersion: Int,
    decisionId: String,
    leftId: String,
    rightId: String,
    outcome: MatchOutcome,
    confidence: Double,
    reasons: List[String],
    adjudicated: Boolean,
    chosenId: Option[String],
    provenance: Provenance
)

object MatchDecision {
  implicit val rw: ReadWriter[MatchDecision] = macroRW
  private def endpoint(id: String): Boolean = Ids.entityKindOf(id).isDefined
  implicit val validator: Validator[MatchDecision] = new Validator[MatchDecision] {
    def validate(r: MatchDecision): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck("decisionId", r.decisionId, Ids.isHashed("sc-decision", _)),
      Checks.idCheck("leftId", r.leftId, endpoint),
      Checks.idCheck("rightId", r.rightId, endpoint),
      Checks.sameKind("leftId", r.leftId, "rightId", r.rightId),
      Checks.pair("leftId", r.leftId, "rightId", r.rightId),
      Checks.unit("confidence", r.confidence),
      r.chosenId.toList.flatMap { c =>
        if (c == r.leftId || c == r.rightId) Nil
        else List("chosenId " + c + " is not one of the candidates")
      },
      if (r.outcome == MatchOutcome.Accepted && r.chosenId.isEmpty)
        List("an ACCEPTED decision needs a chosenId")
      else Nil,
      if (r.outcome != MatchOutcome.Accepted && r.chosenId.isDefined)
        List("a " + r.outcome.wire + " decision must not have a chosenId")
      else Nil,
      Checks.nested("provenance", r.provenance)
    )
  }
}

final case class CoauthorEdge(
    schemaVersion: Int,
    edgeId: String,
    researcherA: String,
    researcherB: String,
    window: TimeWindow,
    policyVersion: String,
    weight: Double,
    workCount: Int,
    evidenceIds: List[String],
    provenance: Provenance
)

object CoauthorEdge {
  implicit val rw: ReadWriter[CoauthorEdge] = macroRW
  implicit val validator: Validator[CoauthorEdge] = new Validator[CoauthorEdge] {
    def validate(r: CoauthorEdge): List[String] = {
      val pairErrors = Checks.pair("researcherA", r.researcherA, "researcherB", r.researcherB)
      val windowErrors = Checks.nested("window", r.window)
      val idErrors =
        if (pairErrors.isEmpty && windowErrors.isEmpty)
          Checks.recomputed(
            "edgeId",
            r.edgeId,
            StableIds.coauthorEdgeId(r.researcherA, r.researcherB, r.window, r.policyVersion)
          )
        else Nil
      Checks.all(
        Checks.schema(r.schemaVersion),
        Checks.idCheck("edgeId", r.edgeId, Ids.isHashed("sc-edge", _)),
        Checks.idCheck("researcherA", r.researcherA, Ids.isResearcherId),
        Checks.idCheck("researcherB", r.researcherB, Ids.isResearcherId),
        pairErrors,
        windowErrors,
        idErrors,
        Checks.nonEmpty("policyVersion", r.policyVersion),
        Checks.finiteNonNegative("weight", r.weight),
        Checks.nonNegative("workCount", r.workCount),
        Checks.idsCheck("evidenceIds", r.evidenceIds, Ids.isEvidenceId),
        Checks.nested("provenance", r.provenance)
      )
    }
  }
}

/** The six metrics for one researcher in one window. They are never combined. */
final case class ResearcherMetrics(
    schemaVersion: Int,
    researcherId: String,
    window: TimeWindow,
    metricVersion: String,
    pR: Double,
    cR: Double,
    tR: Double,
    aR: Double,
    mR: Double,
    wR: Double,
    provenance: Provenance
)

object ResearcherMetrics {
  implicit val rw: ReadWriter[ResearcherMetrics] = macroRW
  implicit val validator: Validator[ResearcherMetrics] = new Validator[ResearcherMetrics] {
    def validate(r: ResearcherMetrics): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck("researcherId", r.researcherId, Ids.isResearcherId),
      Checks.nested("window", r.window),
      Checks.nonEmpty("metricVersion", r.metricVersion),
      Checks.finiteNonNegative("pR", r.pR),
      Checks.finiteNonNegative("cR", r.cR),
      Checks.finiteNonNegative("tR", r.tR),
      Checks.finiteNonNegative("aR", r.aR),
      Checks.finiteNonNegative("mR", r.mR),
      Checks.finiteNonNegative("wR", r.wR),
      Checks.nested("provenance", r.provenance)
    )
  }
}

final case class Venue(
    schemaVersion: Int,
    venueId: String,
    name: String,
    venueType: String,
    provenance: Provenance
)

object Venue {
  implicit val rw: ReadWriter[Venue] = macroRW
  implicit val validator: Validator[Venue] = new Validator[Venue] {
    def validate(r: Venue): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck("venueId", r.venueId, Ids.isVenueId),
      Checks.nonEmpty("name", r.name),
      Checks.nonEmpty("venueType", r.venueType),
      Checks.nested("provenance", r.provenance)
    )
  }
}

final case class Institution(
    schemaVersion: Int,
    institutionId: String,
    name: String,
    country: Option[String],
    provenance: Provenance
)

object Institution {
  implicit val rw: ReadWriter[Institution] = macroRW
  implicit val validator: Validator[Institution] = new Validator[Institution] {
    def validate(r: Institution): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck("institutionId", r.institutionId, Ids.isInstitutionId),
      Checks.nonEmpty("name", r.name),
      Checks.nested("provenance", r.provenance)
    )
  }
}

final case class Topic(
    schemaVersion: Int,
    topicId: String,
    label: String,
    provenance: Provenance
)

object Topic {
  implicit val rw: ReadWriter[Topic] = macroRW
  implicit val validator: Validator[Topic] = new Validator[Topic] {
    def validate(r: Topic): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck("topicId", r.topicId, Ids.isTopicId),
      Checks.nonEmpty("label", r.label),
      Checks.nested("provenance", r.provenance)
    )
  }
}

final case class GraphNode(
    schemaVersion: Int,
    nodeId: String,
    nodeType: NodeType,
    label: String,
    properties: Map[String, String],
    provenance: Provenance
)

object GraphNode {
  implicit val rw: ReadWriter[GraphNode] = macroRW
  implicit val validator: Validator[GraphNode] = new Validator[GraphNode] {
    def validate(r: GraphNode): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck("nodeId", r.nodeId, id => Ids.isNodeId(r.nodeType, id)),
      Checks.nonEmpty("label", r.label),
      Checks.nested("provenance", r.provenance)
    )
  }
}

/** A graph edge. An undirected edge has canonically ordered endpoints (C4). */
final case class GraphEdge(
    schemaVersion: Int,
    edgeId: String,
    edgeType: EdgeType,
    source: String,
    target: String,
    directed: Boolean,
    window: Option[TimeWindow],
    policyVersion: String,
    evidenceIds: List[String],
    provenance: Provenance
)

object GraphEdge {
  implicit val rw: ReadWriter[GraphEdge] = macroRW
  implicit val validator: Validator[GraphEdge] = new Validator[GraphEdge] {
    def validate(r: GraphEdge): List[String] = {
      val pairErrors =
        if (r.directed) Nil else Checks.pair("source", r.source, "target", r.target)
      val idErrors =
        if (pairErrors.isEmpty)
          Checks.recomputed(
            "edgeId",
            r.edgeId,
            StableIds.graphEdgeId(
              r.edgeType,
              r.directed,
              r.source,
              r.target,
              r.policyVersion,
              r.window,
              r.evidenceIds
            )
          )
        else Nil
      Checks.all(
        Checks.schema(r.schemaVersion),
        Checks.idCheck("edgeId", r.edgeId, Ids.isHashed("sc-gedge", _)),
        Checks.idCheck("source", r.source, Ids.isAnyNodeId),
        Checks.idCheck("target", r.target, Ids.isAnyNodeId),
        pairErrors,
        idErrors,
        r.window.toList.flatMap(w => Checks.nested("window", w)),
        Checks.nonEmpty("policyVersion", r.policyVersion),
        Checks.idsCheck("evidenceIds", r.evidenceIds, Ids.isEvidenceId),
        Checks.nested("provenance", r.provenance)
      )
    }
  }
}

/** One piece of evidence. contentHash is `sha256:` + hash of `text` (Hashing.contentHash). Long
  * text lives in S3: s3Pointer then points at it and `text` holds the excerpt that was hashed.
  */
final case class EvidenceItem(
    schemaVersion: Int,
    evidenceId: String,
    evidenceType: EvidenceType,
    subjectIds: List[String],
    text: String,
    contentHash: String,
    s3Pointer: Option[String],
    window: Option[TimeWindow],
    metricVersion: Option[String],
    provenance: Provenance
)

object EvidenceItem {
  implicit val rw: ReadWriter[EvidenceItem] = macroRW
  implicit val validator: Validator[EvidenceItem] = new Validator[EvidenceItem] {
    def validate(r: EvidenceItem): List[String] = {
      val hashErrors =
        if (!Ids.isContentHash(r.contentHash)) List("contentHash must be sha256:<64 hex>")
        else if (r.contentHash != Hashing.contentHash(r.text))
          List("contentHash does not match the text")
        else Nil
      val idErrors =
        if (hashErrors.isEmpty)
          Checks.recomputed(
            "evidenceId",
            r.evidenceId,
            StableIds.evidenceId(
              r.evidenceType,
              r.contentHash,
              r.window,
              r.metricVersion,
              r.subjectIds
            )
          )
        else Nil
      Checks.all(
        Checks.schema(r.schemaVersion),
        Checks.idCheck("evidenceId", r.evidenceId, Ids.isEvidenceId),
        Checks.idsCheck("subjectIds", r.subjectIds, Ids.isAnyNodeId),
        r.metricVersion.toList.flatMap(m => Checks.nonEmpty("metricVersion", m)),
        Checks.nonEmpty("text", r.text),
        hashErrors,
        idErrors,
        r.window.toList.flatMap(w => Checks.nested("window", w)),
        Checks.nested("provenance", r.provenance)
      )
    }
  }
}

/** What a bounded bundle dropped (Phase 9, D3). `reasons` are the limits that were reached (at
  * least one). `droppedByType` maps an [[EvidenceType]] wire string to the number of items of that
  * type that were dropped (each count at least 1).
  */
final case class TruncationNote(
    reasons: List[TruncationReason],
    droppedByType: Map[String, Int]
)

object TruncationNote {
  implicit val rw: ReadWriter[TruncationNote] = macroRW
  implicit val validator: Validator[TruncationNote] = new Validator[TruncationNote] {
    def validate(r: TruncationNote): List[String] = Checks.all(
      if (r.reasons.isEmpty) List("truncation.reasons must not be empty") else Nil,
      Checks.unique("truncation.reasons", r.reasons.map(_.wire)),
      if (r.droppedByType.isEmpty) List("truncation.droppedByType must not be empty") else Nil,
      r.droppedByType.toList.sortBy(_._1).flatMap { case (k, n) =>
        (if (EvidenceType.fromWire(k).isDefined) Nil
         else List("truncation.droppedByType has unknown evidence type " + k)) ++
          (if (n >= 1) Nil
           else List("truncation.droppedByType." + k + " must be >= 1, was " + n))
      }
    )
  }
}

/** A bounded evidence bundle for one question (Phase 9, D1 and D3). `planIds` are the ordered plan
  * IDs of the question (empty when no valid plan exists). `windows` are the time windows the plans
  * span (two for a temporal comparison; empty when there is no plan). Each item keeps its own
  * window. `metricVersion` and `runId` are single: one served run. `truncation` says what a bounded
  * bundle dropped, or is absent when nothing was dropped.
  */
final case class EvidenceBundle(
    schemaVersion: Int,
    bundleId: String,
    planIds: List[String],
    windows: List[TimeWindow],
    metricVersion: String,
    runId: String,
    items: List[EvidenceItem],
    truncation: Option[TruncationNote],
    provenance: Provenance
)

object EvidenceBundle {
  implicit val rw: ReadWriter[EvidenceBundle] = macroRW
  implicit val validator: Validator[EvidenceBundle] = new Validator[EvidenceBundle] {
    def validate(r: EvidenceBundle): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck("bundleId", r.bundleId, Ids.isHashed("sc-bundle", _)),
      Checks.idsCheck("planIds", r.planIds, Ids.isHashed("sc-plan", _)),
      Checks.unique("planIds", r.planIds),
      Checks.recomputed(
        "bundleId",
        r.bundleId,
        StableIds.bundleId(r.planIds, r.items.map(_.evidenceId))
      ),
      Checks.each("windows", r.windows),
      Checks.nonEmpty("metricVersion", r.metricVersion),
      Checks.idCheck("runId", r.runId, Ids.isRunId),
      if (r.runId == r.provenance.runId) Nil else List("runId must equal provenance.runId"),
      Checks.unique("items.evidenceId", r.items.map(_.evidenceId)),
      Checks.each("items", r.items),
      r.truncation.toList.flatMap(t => Checks.nested("truncation", t)),
      Checks.nested("provenance", r.provenance)
    )
  }
}

/** A runtime query plan: an allowlisted operation plus parameters for a fixed template. */
final case class QueryPlan(
    schemaVersion: Int,
    planId: String,
    operation: QueryOperation,
    templateId: String,
    parameters: Map[String, String],
    window: Option[TimeWindow],
    provenance: Provenance
)

object QueryPlan {
  implicit val rw: ReadWriter[QueryPlan] = macroRW
  implicit val validator: Validator[QueryPlan] = new Validator[QueryPlan] {
    def validate(r: QueryPlan): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck("planId", r.planId, Ids.isHashed("sc-plan", _)),
      Checks.recomputed(
        "planId",
        r.planId,
        StableIds.queryPlanId(r.operation, r.templateId, r.window, r.parameters)
      ),
      Checks.nonEmpty("templateId", r.templateId),
      r.window.toList.flatMap(w => Checks.nested("window", w)),
      Checks.nested("provenance", r.provenance)
    )
  }
}

/** Numeric claim values (Phase 9, D2). A claim's `value` is a plain decimal literal such as `12`,
  * `-3` or `0.4285714285714286`: no exponent, no sign other than a leading minus, no separators.
  * Integer counts and doubles both go through [[BigDecimal]], so `12` equals `12.0` and a double
  * written with [[ClaimValues.fromDouble]] compares exactly with the stored double. The verifier
  * compares a claimed value with the cited record's value exactly ([[equalExact]]), or at the
  * record's stated precision in decimal places ([[equalAtPrecision]]).
  */
object ClaimValues {

  private val Plain = "^-?[0-9]+(\\.[0-9]+)?$"
  val MaxLength: Int = 40

  def isValid(s: String): Boolean = s != null && s.length <= MaxLength && s.matches(Plain)

  def parse(s: String): Option[java.math.BigDecimal] =
    if (isValid(s)) Some(new java.math.BigDecimal(s)) else None

  def fromLong(n: Long): String = java.lang.Long.toString(n)

  /** The shortest decimal literal that reads back as the same double. Throws for NaN or infinity.
    */
  def fromDouble(d: Double): String = {
    if (d.isNaN || d.isInfinity)
      throw new IllegalArgumentException("a claim value must be finite, was " + d)
    new java.math.BigDecimal(java.lang.Double.toString(d)).toPlainString
  }

  /** True when both are valid and numerically equal (`12` equals `12.0`). */
  def equalExact(claimed: String, recorded: String): Boolean =
    (parse(claimed), parse(recorded)) match {
      case (Some(a), Some(b)) => a.compareTo(b) == 0
      case _                  => false
    }

  /** True when both are valid and equal after rounding to `decimals` places (half up). Use it when
    * the cited record states a rounded value, for example `0.4286` with 4 decimals.
    */
  def equalAtPrecision(claimed: String, recorded: String, decimals: Int): Boolean =
    decimals >= 0 && ((parse(claimed), parse(recorded)) match {
      case (Some(a), Some(b)) =>
        a.setScale(decimals, java.math.RoundingMode.HALF_UP)
          .compareTo(b.setScale(decimals, java.math.RoundingMode.HALF_UP)) == 0
      case _ => false
    })
}

/** One claim in an answer (Phase 9, D2). Besides the text it carries the typed fields the verifier
  * compares with the cited evidence. Which fields a claim type needs:
  *   - IDENTITY: `subjectIds`;
  *   - METRIC and BRIDGE: `subjectIds`, `metricName`, `window`, `value`;
  *   - TEAM_SIZE: `subjectIds`, `window`, `value`;
  *   - PATH_HOP: `hopFrom` and `hopTo` (two different researcher IDs);
  *   - COMMUNITY: `subjectIds`, `metricName`, `window` (`value` optional);
  *   - PUBLICATION: `workId`;
  *   - WINDOW: `window`;
  *   - DESCRIPTIVE: none.
  * Any typed field that is present must be well formed, whatever the claim type. A VERIFIED or
  * PARTIALLY_SUPPORTED claim cites at least one evidence ID.
  */
final case class AnswerClaim(
    schemaVersion: Int,
    claimId: String,
    text: String,
    claimType: ClaimType,
    subjectIds: List[String],
    metricName: Option[String],
    window: Option[TimeWindow],
    value: Option[String],
    hopFrom: Option[String],
    hopTo: Option[String],
    workId: Option[String],
    evidenceIds: List[String],
    status: VerificationStatus,
    provenance: Provenance
)

object AnswerClaim {
  implicit val rw: ReadWriter[AnswerClaim] = macroRW
  implicit val validator: Validator[AnswerClaim] = new Validator[AnswerClaim] {

    private def need(present: Boolean, claimType: ClaimType, field: String): List[String] =
      if (present) Nil else List("a " + claimType.wire + " claim needs " + field)

    private def typeRules(r: AnswerClaim): List[String] = {
      val t = r.claimType
      val subjects = need(r.subjectIds.nonEmpty, t, "subjectIds")
      val metric = need(r.metricName.isDefined, t, "metricName")
      val window = need(r.window.isDefined, t, "window")
      val value = need(r.value.isDefined, t, "value")
      t match {
        case ClaimType.IdentityClaim => subjects
        case ClaimType.MetricClaim   => Checks.all(subjects, metric, window, value)
        case ClaimType.BridgeClaim   => Checks.all(subjects, metric, window, value)
        case ClaimType.TeamSizeClaim => Checks.all(subjects, window, value)
        case ClaimType.PathHopClaim  =>
          Checks.all(
            need(r.hopFrom.isDefined, t, "hopFrom"),
            need(r.hopTo.isDefined, t, "hopTo"),
            if (r.hopFrom.isDefined && r.hopFrom == r.hopTo) List("hopFrom and hopTo must differ")
            else Nil
          )
        case ClaimType.CommunityClaim   => Checks.all(subjects, metric, window)
        case ClaimType.PublicationClaim => need(r.workId.isDefined, t, "workId")
        case ClaimType.WindowClaim      => window
        case ClaimType.DescriptiveClaim => Nil
      }
    }

    def validate(r: AnswerClaim): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck("claimId", r.claimId, Ids.isHashed("sc-claim", _)),
      Checks.recomputed(
        "claimId",
        r.claimId,
        StableIds.claimId(
          r.text,
          r.claimType,
          r.subjectIds,
          r.metricName,
          r.window,
          r.value,
          r.hopFrom,
          r.hopTo,
          r.workId,
          r.evidenceIds
        )
      ),
      Checks.nonEmpty("text", r.text),
      Checks.idsCheck("subjectIds", r.subjectIds, Ids.isAnyNodeId),
      r.metricName.toList.flatMap(m => Checks.nonEmpty("metricName", m)),
      r.window.toList.flatMap(w => Checks.nested("window", w)),
      r.value.toList.flatMap(v =>
        if (ClaimValues.isValid(v)) Nil else List("value must be a plain decimal literal, was " + v)
      ),
      r.hopFrom.toList.flatMap(h => Checks.idCheck("hopFrom", h, Ids.isResearcherId)),
      r.hopTo.toList.flatMap(h => Checks.idCheck("hopTo", h, Ids.isResearcherId)),
      r.workId.toList.flatMap(w => Checks.idCheck("workId", w, Ids.isWorkId)),
      typeRules(r),
      Checks.idsCheck("evidenceIds", r.evidenceIds, Ids.isEvidenceId),
      if (VerificationStatus.requiresEvidence(r.status) && r.evidenceIds.isEmpty)
        List("a " + r.status.wire + " claim must cite at least one evidence ID")
      else Nil,
      Checks.nested("provenance", r.provenance)
    )
  }
}

/** A coauthor shown with a candidate: the coauthor's ID and name, and the number of works the two
  * share in the candidate's window.
  */
final case class CoauthorContext(researcherId: String, displayName: String, sharedWorkCount: Int)

object CoauthorContext {
  implicit val rw: ReadWriter[CoauthorContext] = macroRW
  implicit val validator: Validator[CoauthorContext] = new Validator[CoauthorContext] {
    def validate(r: CoauthorContext): List[String] = Checks.all(
      Checks.idCheck("researcherId", r.researcherId, Ids.isResearcherId),
      Checks.nonEmpty("displayName", r.displayName),
      Checks.nonNegative("sharedWorkCount", r.sharedWorkCount)
    )
  }
}

/** One researcher the resolver found for a name (Phase 9, D3, Q4), shown when the answer abstains
  * because the name is ambiguous. `window` is the window of `topCoauthors` and `publicationCount`.
  * The entity-resolution status is `matchPath`, `clusterSize` and `resolved` as the graph stores
  * them; no numeric confidence is stored, so `confidence` is absent unless a source states one.
  */
final case class ResearcherCandidate(
    schemaVersion: Int,
    researcherId: String,
    displayName: String,
    dblpKey: Option[String],
    orcid: Option[String],
    affiliations: List[String],
    window: TimeWindow,
    topCoauthors: List[CoauthorContext],
    publicationCount: Int,
    matchPath: Option[MatchPath],
    clusterSize: Option[Int],
    resolved: Boolean,
    confidence: Option[Double],
    provenance: Provenance
)

object ResearcherCandidate {
  implicit val rw: ReadWriter[ResearcherCandidate] = macroRW
  implicit val validator: Validator[ResearcherCandidate] = new Validator[ResearcherCandidate] {
    def validate(r: ResearcherCandidate): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck("researcherId", r.researcherId, Ids.isResearcherId),
      Checks.nonEmpty("displayName", r.displayName),
      r.dblpKey.toList.flatMap(k => Checks.idCheck("dblpKey", k, Ids.isDblpResearcher)),
      r.orcid.toList.flatMap(o => Checks.idCheck("orcid", o, Ids.isOrcid)),
      r.affiliations.flatMap(a => Checks.nonEmpty("affiliations", a)),
      Checks.nested("window", r.window),
      Checks.each("topCoauthors", r.topCoauthors),
      Checks.nonNegative("publicationCount", r.publicationCount),
      r.clusterSize.toList.flatMap(n => Checks.positive("clusterSize", n)),
      r.confidence.toList.flatMap(c => Checks.unit("confidence", c)),
      Checks.nested("provenance", r.provenance)
    )
  }
}

/** An abstention (Phase 9, D3): why the answer gives no analysis, a message, and the candidates for
  * an ambiguous name. AMBIGUOUS_RESEARCHER lists at least two distinct candidates.
  * RESEARCHER_NOT_FOUND lists none.
  */
final case class Abstention(
    schemaVersion: Int,
    reason: AbstentionReason,
    message: String,
    candidates: List[ResearcherCandidate],
    provenance: Provenance
)

object Abstention {
  implicit val rw: ReadWriter[Abstention] = macroRW
  implicit val validator: Validator[Abstention] = new Validator[Abstention] {
    def validate(r: Abstention): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.nonEmpty("message", r.message),
      Checks.each("candidates", r.candidates),
      Checks.unique("candidates.researcherId", r.candidates.map(_.researcherId)),
      if (r.reason == AbstentionReason.AmbiguousResearcher && r.candidates.size < 2)
        List("an AMBIGUOUS_RESEARCHER abstention must list at least two candidates")
      else Nil,
      if (r.reason == AbstentionReason.ResearcherNotFound && r.candidates.nonEmpty)
        List("a RESEARCHER_NOT_FOUND abstention must list no candidates")
      else Nil,
      Checks.nested("provenance", r.provenance)
    )
  }
}

/** The runtime answer (Phase 9, D1 and D3). Reports its time windows, metric version and run ID.
  *   - `planIds` are the ordered plan IDs of the question and `windows` the windows they span; both
  *     are empty for an abstention with no valid plan.
  *   - `answerText` is the final text (for an abstention, the abstention message).
  *   - `claims` lists every claim the model made, each with its own status. Claims removed from the
  *     answer text (UNSUPPORTED and CONFLICTING, Q8) stay in the list; nothing is dropped.
  *   - `answerStatus` is the weakest status over the claims kept in the answer (those for which
  *     [[VerificationStatus.isKept]] holds: VERIFIED and PARTIALLY_SUPPORTED), and is absent
  *     exactly when no claim is kept (H14). It describes the answer the client receives; a removed
  *     claim does not lower it.
  *   - `abstention` is present exactly when the answer abstains. An answer that does not abstain
  *     has at least one plan, one window and one claim.
  */
final case class AnswerResponse(
    schemaVersion: Int,
    responseId: String,
    planIds: List[String],
    bundleId: String,
    windows: List[TimeWindow],
    metricVersion: String,
    runId: String,
    answerText: String,
    answerStatus: Option[VerificationStatus],
    claims: List[AnswerClaim],
    abstention: Option[Abstention],
    provenance: Provenance
)

object AnswerResponse {
  implicit val rw: ReadWriter[AnswerResponse] = macroRW
  implicit val validator: Validator[AnswerResponse] = new Validator[AnswerResponse] {
    def validate(r: AnswerResponse): List[String] = Checks.all(
      Checks.schema(r.schemaVersion),
      Checks.idCheck("responseId", r.responseId, Ids.isHashed("sc-response", _)),
      Checks.idsCheck("planIds", r.planIds, Ids.isHashed("sc-plan", _)),
      Checks.unique("planIds", r.planIds),
      Checks.idCheck("bundleId", r.bundleId, Ids.isHashed("sc-bundle", _)),
      Checks.recomputed(
        "responseId",
        r.responseId,
        StableIds.responseId(
          r.planIds,
          r.bundleId,
          r.answerText,
          r.abstention.map(_.reason),
          r.claims.map(_.claimId)
        )
      ),
      Checks.each("windows", r.windows),
      Checks.nonEmpty("metricVersion", r.metricVersion),
      Checks.idCheck("runId", r.runId, Ids.isRunId),
      if (r.runId == r.provenance.runId) Nil else List("runId must equal provenance.runId"),
      Checks.nonEmpty("answerText", r.answerText),
      Checks.each("claims", r.claims),
      if (r.answerStatus == VerificationStatus.weakestKept(r.claims.map(_.status))) Nil
      else
        List(
          "answerStatus must be the weakest status over the kept claims " +
            "(VERIFIED or PARTIALLY_SUPPORTED), and absent when no claim is kept"
        ),
      r.abstention.toList.flatMap(a => Checks.nested("abstention", a)),
      if (r.abstention.isEmpty) {
        Checks.all(
          if (r.planIds.isEmpty) List("an answer that does not abstain needs at least one plan")
          else Nil,
          if (r.windows.isEmpty) List("an answer that does not abstain needs at least one window")
          else Nil,
          if (r.claims.isEmpty) List("an answer that does not abstain needs at least one claim")
          else Nil
        )
      } else Nil,
      Checks.nested("provenance", r.provenance)
    )
  }

  /** Cross-check: every evidence ID cited by a claim must be in the bundle. Unsupported cites are
    * violations.
    */
  def citationsResolve(response: AnswerResponse, bundle: EvidenceBundle): List[String] = {
    val known = bundle.items.map(_.evidenceId).toSet
    if (response.bundleId != bundle.bundleId) List("response.bundleId does not match the bundle")
    else
      response.claims.flatMap(c =>
        c.evidenceIds
          .filterNot(known.contains)
          .map(e => "claim " + c.claimId + " cites unknown evidence " + e)
      )
  }
}

/** Immutable run manifest. The run ID hashes commit SHA, configHash, stage, attempt and dataset
  * snapshots (StableIds.runId), so it is independent of any timestamp. Output locations are
  * recorded but not hashed.
  */
final case class RunManifest(
    schemaVersion: Int,
    runId: String,
    commitSha: String,
    configHash: String,
    stage: String,
    attempt: Int,
    datasetSnapshots: List[DatasetSnapshot],
    outputLocations: List[OutputLocation],
    provenance: Provenance
)

object RunManifest {
  implicit val rw: ReadWriter[RunManifest] = macroRW
  implicit val validator: Validator[RunManifest] = new Validator[RunManifest] {
    def validate(r: RunManifest): List[String] = {
      val shaErrors =
        if (r.commitSha.matches("^[0-9a-f]{40}$")) Nil
        else List("commitSha must be 40 lowercase hex characters")
      val cfgErrors =
        if (Ids.isContentHash(r.configHash)) Nil else List("configHash must be sha256:<64 hex>")
      val idErrors =
        if (shaErrors.isEmpty && cfgErrors.isEmpty && r.attempt >= 1)
          Checks.recomputed(
            "runId",
            r.runId,
            StableIds.runId(
              r.commitSha,
              r.configHash,
              r.stage,
              r.attempt,
              r.datasetSnapshots
            )
          )
        else Nil
      Checks.all(
        Checks.schema(r.schemaVersion),
        Checks.idCheck("runId", r.runId, Ids.isRunId),
        shaErrors,
        cfgErrors,
        Checks.nonEmpty("stage", r.stage),
        Checks.positive("attempt", r.attempt),
        if (r.datasetSnapshots.isEmpty) List("datasetSnapshots must not be empty") else Nil,
        idErrors,
        Checks.each("datasetSnapshots", r.datasetSnapshots),
        Checks.each("outputLocations", r.outputLocations),
        if (r.runId == r.provenance.runId) Nil else List("runId must equal provenance.runId"),
        Checks.nested("provenance", r.provenance)
      )
    }
  }
}
