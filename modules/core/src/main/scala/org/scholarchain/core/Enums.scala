package org.scholarchain.core

import upickle.default.{readwriter, ReadWriter}

/** A closed set of values with frozen wire strings. */
trait WireValue {
  def wire: String
}

/** Companion base: provides the uPickle ReadWriter (a JSON string) and the parser. The companion
  * lists its case objects in `members`.
  */
abstract class WireEnum[T <: WireValue](kind: String) {

  protected def members: List[T]

  lazy val values: List[T] = members

  def fromWire(s: String): Option[T] = values.find(_.wire == s)

  implicit val rw: ReadWriter[T] = readwriter[String].bimap[T](
    _.wire,
    s =>
      fromWire(s).getOrElse(
        throw new IllegalArgumentException(
          "unknown " + kind + " '" + s + "', expected one of " + values.map(_.wire).mkString(", ")
        )
      )
  )
}

/** Source dataset type. Wire strings: dblp, openalex, crossref, orcid, scholarchain (derived). */
sealed trait SourceType extends WireValue
object SourceType extends WireEnum[SourceType]("SourceType") {
  case object Dblp extends SourceType { val wire = "dblp" }
  case object OpenAlex extends SourceType { val wire = "openalex" }
  case object Crossref extends SourceType { val wire = "crossref" }
  case object Orcid extends SourceType { val wire = "orcid" }

  /** Internal source: records derived by ScholarChain's own stages (no external dataset). */
  case object ScholarChain extends SourceType { val wire = "scholarchain" }

  protected def members: List[SourceType] = List(Dblp, OpenAlex, Crossref, Orcid, ScholarChain)
}

/** Entity-resolution outcome. Wire strings: ACCEPTED, REJECTED, UNRESOLVED, CONFLICT. */
sealed trait MatchOutcome extends WireValue
object MatchOutcome extends WireEnum[MatchOutcome]("MatchOutcome") {
  case object Accepted extends MatchOutcome { val wire = "ACCEPTED" }
  case object Rejected extends MatchOutcome { val wire = "REJECTED" }
  case object Unresolved extends MatchOutcome { val wire = "UNRESOLVED" }
  case object Conflict extends MatchOutcome { val wire = "CONFLICT" }

  protected def members: List[MatchOutcome] = List(Accepted, Rejected, Unresolved, Conflict)
}

/** Kind of entity an identifier or a match refers to. Wire strings: WORK, MENTION, RESEARCHER. */
sealed trait EntityKind extends WireValue
object EntityKind extends WireEnum[EntityKind]("EntityKind") {
  case object WorkEntity extends EntityKind { val wire = "WORK" }
  case object MentionEntity extends EntityKind { val wire = "MENTION" }
  case object ResearcherEntity extends EntityKind { val wire = "RESEARCHER" }

  protected def members: List[EntityKind] = List(WorkEntity, MentionEntity, ResearcherEntity)
}

/** Evidence type. */
sealed trait EvidenceType extends WireValue
object EvidenceType extends WireEnum[EvidenceType]("EvidenceType") {
  case object Publication extends EvidenceType { val wire = "PUBLICATION" }
  case object CoauthorEdge extends EvidenceType { val wire = "COAUTHOR_EDGE" }
  case object Metric extends EvidenceType { val wire = "METRIC" }
  case object PathEvidence extends EvidenceType { val wire = "PATH" }
  case object Community extends EvidenceType { val wire = "COMMUNITY" }
  case object Bridge extends EvidenceType { val wire = "BRIDGE" }
  case object Profile extends EvidenceType { val wire = "PROFILE" }

  /** An identity-resolution record (Phase 9, K3). */
  case object Identity extends EvidenceType { val wire = "IDENTITY" }

  /** Descriptive semantic context. Never proof of a graph fact or a number (Phase 9, K3). */
  case object Semantic extends EvidenceType { val wire = "SEMANTIC" }

  protected def members: List[EvidenceType] =
    List(
      Publication,
      CoauthorEdge,
      Metric,
      PathEvidence,
      Community,
      Bridge,
      Profile,
      Identity,
      Semantic
    )
}

/** The six collaboration metrics. They stay separate. Wire strings: P_r, C_r, T_r, A_r, M_r, W_r.
  */
sealed trait CollaborationMetric extends WireValue
object CollaborationMetric extends WireEnum[CollaborationMetric]("CollaborationMetric") {
  case object PR extends CollaborationMetric { val wire = "P_r" }
  case object CR extends CollaborationMetric { val wire = "C_r" }
  case object TR extends CollaborationMetric { val wire = "T_r" }
  case object AR extends CollaborationMetric { val wire = "A_r" }
  case object MR extends CollaborationMetric { val wire = "M_r" }
  case object WR extends CollaborationMetric { val wire = "W_r" }

  protected def members: List[CollaborationMetric] = List(PR, CR, TR, AR, MR, WR)
}

/** Allowlisted runtime query operations (no free-form database code). The spec's eleven operations
  * (Phase 9, K1). The allowlist is this code, never configuration or model output.
  */
sealed trait QueryOperation extends WireValue
object QueryOperation extends WireEnum[QueryOperation]("QueryOperation") {
  case object ResearcherRanking extends QueryOperation { val wire = "RESEARCHER_RANKING" }
  case object MaxTeamSize extends QueryOperation { val wire = "MAX_TEAM_SIZE" }
  case object DirectCoauthors extends QueryOperation { val wire = "DIRECT_COAUTHORS" }
  case object ShortestPath extends QueryOperation { val wire = "SHORTEST_PATH" }
  case object ComponentLookup extends QueryOperation { val wire = "COMPONENT_LOOKUP" }
  case object CommunityComparison extends QueryOperation { val wire = "COMMUNITY_COMPARISON" }
  case object BridgeRanking extends QueryOperation { val wire = "BRIDGE_RANKING" }
  case object TemporalComparison extends QueryOperation { val wire = "TEMPORAL_COMPARISON" }
  case object TopicFilter extends QueryOperation { val wire = "TOPIC_FILTER" }
  case object InstitutionFilter extends QueryOperation { val wire = "INSTITUTION_FILTER" }
  case object SemanticExplanation extends QueryOperation { val wire = "SEMANTIC_EXPLANATION" }

  protected def members: List[QueryOperation] =
    List(
      ResearcherRanking,
      MaxTeamSize,
      DirectCoauthors,
      ShortestPath,
      ComponentLookup,
      CommunityComparison,
      BridgeRanking,
      TemporalComparison,
      TopicFilter,
      InstitutionFilter,
      SemanticExplanation
    )
}

/** Claim verification status (Phase 9, K2): the spec's four verdicts. `strength` orders them from
  * the strongest (VERIFIED, 3) to the weakest (CONFLICTING, 0): a conflicting claim contradicts the
  * evidence, which is worse than a claim the evidence does not support. The answer-level status is
  * the weakest status over the claims kept in the answer ([[VerificationStatus.weakestKept]]).
  */
sealed trait VerificationStatus extends WireValue {
  def strength: Int
}
object VerificationStatus extends WireEnum[VerificationStatus]("VerificationStatus") {
  case object Verified extends VerificationStatus {
    val wire = "VERIFIED"
    val strength = 3
  }
  case object PartiallySupported extends VerificationStatus {
    val wire = "PARTIALLY_SUPPORTED"
    val strength = 2
  }
  case object Unsupported extends VerificationStatus {
    val wire = "UNSUPPORTED"
    val strength = 1
  }
  case object Conflicting extends VerificationStatus {
    val wire = "CONFLICTING"
    val strength = 0
  }

  protected def members: List[VerificationStatus] =
    List(Verified, PartiallySupported, Unsupported, Conflicting)

  /** The weakest of the statuses, or None for an empty list. */
  def weakest(statuses: List[VerificationStatus]): Option[VerificationStatus] =
    if (statuses.isEmpty) None else Some(statuses.minBy(_.strength))

  /** True when a claim with this status must cite at least one evidence ID. */
  def requiresEvidence(s: VerificationStatus): Boolean = s == Verified || s == PartiallySupported

  /** True when a claim with this status is kept in the answer text (H14, Q8): VERIFIED and
    * PARTIALLY_SUPPORTED claims are kept, UNSUPPORTED and CONFLICTING claims are removed from the
    * text but stay in the response's claim list with their own status.
    */
  def isKept(s: VerificationStatus): Boolean = s == Verified || s == PartiallySupported

  /** The weakest status over the kept claims, or None when no claim is kept (H14). */
  def weakestKept(statuses: List[VerificationStatus]): Option[VerificationStatus] =
    weakest(statuses.filter(isKept))
}

/** The kind of a claim, which decides the typed fields it must carry (Phase 9, D2). */
sealed trait ClaimType extends WireValue
object ClaimType extends WireEnum[ClaimType]("ClaimType") {
  case object IdentityClaim extends ClaimType { val wire = "IDENTITY" }
  case object MetricClaim extends ClaimType { val wire = "METRIC" }
  case object TeamSizeClaim extends ClaimType { val wire = "TEAM_SIZE" }
  case object PathHopClaim extends ClaimType { val wire = "PATH_HOP" }
  case object CommunityClaim extends ClaimType { val wire = "COMMUNITY" }
  case object BridgeClaim extends ClaimType { val wire = "BRIDGE" }
  case object PublicationClaim extends ClaimType { val wire = "PUBLICATION" }
  case object WindowClaim extends ClaimType { val wire = "WINDOW" }
  case object DescriptiveClaim extends ClaimType { val wire = "DESCRIPTIVE" }

  protected def members: List[ClaimType] =
    List(
      IdentityClaim,
      MetricClaim,
      TeamSizeClaim,
      PathHopClaim,
      CommunityClaim,
      BridgeClaim,
      PublicationClaim,
      WindowClaim,
      DescriptiveClaim
    )
}

/** Why an answer abstains (Phase 9, D3). */
sealed trait AbstentionReason extends WireValue
object AbstentionReason extends WireEnum[AbstentionReason]("AbstentionReason") {
  case object NoValidPlan extends AbstentionReason { val wire = "NO_VALID_PLAN" }
  case object AmbiguousResearcher extends AbstentionReason { val wire = "AMBIGUOUS_RESEARCHER" }
  case object ResearcherNotFound extends AbstentionReason { val wire = "RESEARCHER_NOT_FOUND" }
  case object InsufficientEvidence extends AbstentionReason { val wire = "INSUFFICIENT_EVIDENCE" }
  case object TokenBudgetExceeded extends AbstentionReason { val wire = "TOKEN_BUDGET_EXCEEDED" }
  case object ModelFailure extends AbstentionReason { val wire = "MODEL_FAILURE" }

  protected def members: List[AbstentionReason] =
    List(
      NoValidPlan,
      AmbiguousResearcher,
      ResearcherNotFound,
      InsufficientEvidence,
      TokenBudgetExceeded,
      ModelFailure
    )
}

/** Why an evidence bundle was cut (Phase 9, D3): the configured limit that was reached. */
sealed trait TruncationReason extends WireValue
object TruncationReason extends WireEnum[TruncationReason]("TruncationReason") {
  case object MaxEvidenceItems extends TruncationReason { val wire = "MAX_EVIDENCE_ITEMS" }
  case object MaxContextChars extends TruncationReason { val wire = "MAX_CONTEXT_CHARS" }

  protected def members: List[TruncationReason] = List(MaxEvidenceItems, MaxContextChars)
}

/** Graph node type. `wire` is the frozen Phase 3 to 6 string. `graphLabel` is the label of the
  * vertex in the Neptune graph model (Phase 7, L6).
  */
sealed trait NodeType extends WireValue {
  def graphLabel: String
}
object NodeType extends WireEnum[NodeType]("NodeType") {
  case object ResearcherNode extends NodeType {
    val wire = "RESEARCHER"
    val graphLabel = "Researcher"
  }
  case object WorkNode extends NodeType {
    val wire = "WORK"
    val graphLabel = "Work"
  }
  case object VenueNode extends NodeType {
    val wire = "VENUE"
    val graphLabel = "Venue"
  }
  case object InstitutionNode extends NodeType {
    val wire = "INSTITUTION"
    val graphLabel = "Institution"
  }
  case object TopicNode extends NodeType {
    val wire = "TOPIC"
    val graphLabel = "Topic"
  }

  /** An author mention (linked to a researcher by a RESOLVES_TO edge). Added in Phase 7. */
  case object AuthorMentionNode extends NodeType {
    val wire = "AUTHOR_MENTION"
    val graphLabel = "AuthorMention"
  }

  /** One vertex per loaded run, carrying the run and input identifiers (the run guard). Its node ID
    * is the run ID. Added in Phase 7.
    */
  case object DatasetSnapshotNode extends NodeType {
    val wire = "DATASET_SNAPSHOT"
    val graphLabel = "DatasetSnapshot"
  }

  protected def members: List[NodeType] =
    List(
      ResearcherNode,
      WorkNode,
      VenueNode,
      InstitutionNode,
      TopicNode,
      AuthorMentionNode,
      DatasetSnapshotNode
    )

  def fromGraphLabel(s: String): Option[NodeType] = values.find(_.graphLabel == s)
}

/** Graph edge type. `wire` is the frozen Phase 3 to 6 string. `graphLabel` is the relationship
  * label in the Neptune graph model (Phase 7, L6). `sourceType` and `targetType` are the node types
  * at the two ends in the Neptune model; they are informational and not validated on [[GraphEdge]].
  * The Phase 6 export wrote AUTHORED_BY from the work to the researcher, while the Neptune AUTHORED
  * runs from the researcher to the work. SUPPORTED_BY (to TextChunk) is Phase 8 and is not defined
  * here.
  */
sealed trait EdgeType extends WireValue {
  def graphLabel: String
  def sourceType: NodeType
  def targetType: NodeType
}
object EdgeType extends WireEnum[EdgeType]("EdgeType") {
  case object Coauthor extends EdgeType {
    val wire = "COAUTHOR"
    val graphLabel = "COAUTHORED_WITH"
    def sourceType: NodeType = NodeType.ResearcherNode
    def targetType: NodeType = NodeType.ResearcherNode
  }
  case object AuthoredBy extends EdgeType {
    val wire = "AUTHORED_BY"
    val graphLabel = "AUTHORED"
    def sourceType: NodeType = NodeType.ResearcherNode
    def targetType: NodeType = NodeType.WorkNode
  }
  case object PublishedIn extends EdgeType {
    val wire = "PUBLISHED_IN"
    val graphLabel = "PUBLISHED_IN"
    def sourceType: NodeType = NodeType.WorkNode
    def targetType: NodeType = NodeType.VenueNode
  }
  case object AffiliatedWith extends EdgeType {
    val wire = "AFFILIATED_WITH"
    val graphLabel = "AFFILIATED_WITH"
    def sourceType: NodeType = NodeType.ResearcherNode
    def targetType: NodeType = NodeType.InstitutionNode
  }
  case object HasTopic extends EdgeType {
    val wire = "HAS_TOPIC"
    val graphLabel = "HAS_TOPIC"
    def sourceType: NodeType = NodeType.WorkNode
    def targetType: NodeType = NodeType.TopicNode
  }
  case object ResolvesTo extends EdgeType {
    val wire = "RESOLVES_TO"
    val graphLabel = "RESOLVES_TO"
    def sourceType: NodeType = NodeType.AuthorMentionNode
    def targetType: NodeType = NodeType.ResearcherNode
  }
  case object DerivedFrom extends EdgeType {
    val wire = "DERIVED_FROM"
    val graphLabel = "DERIVED_FROM"
    def sourceType: NodeType = NodeType.WorkNode
    def targetType: NodeType = NodeType.DatasetSnapshotNode
  }

  protected def members: List[EdgeType] =
    List(Coauthor, AuthoredBy, PublishedIn, AffiliatedWith, HasTopic, ResolvesTo, DerivedFrom)

  def fromGraphLabel(s: String): Option[EdgeType] = values.find(_.graphLabel == s)
}

/** How an entity got its canonical ID in entity resolution (Phase 5, E6 and E8). Wire strings are
  * lower-case snake case. The first four are the E6 match paths; the last three say why an entity
  * has no accepted link:
  *   - `exact_id`: E6 path 1, a complete exact-identifier group;
  *   - `deterministic_bibliographic`: E6 path 2, same work and compatible author position or name
  *     (mentions only);
  *   - `probabilistic`: E6 path 3, an accepted score;
  *   - `llm_adjudicated`: E6 path 4, accepted by bounded adjudication;
  *   - `singleton`: compared (or cluster-checked) and no link was accepted, including entities left
  *     apart by a conflict or by a rejected or unresolved decision;
  *   - `oversize_block_not_compared`: P4-9, a member of an oversize block that was never compared;
  *   - `missing_blocking_key`: P4-9, a missing-key reject that was never compared.
  * The last two are the P4-9 reasons, spelled exactly as in the decision, so the `never-compared/`
  * output is expressed by these paths.
  */
sealed trait MatchPath extends WireValue {

  /** True for the two P4-9 never-compared paths. */
  def neverCompared: Boolean = false
}
object MatchPath extends WireEnum[MatchPath]("MatchPath") {
  case object ExactId extends MatchPath { val wire = "exact_id" }
  case object DeterministicBibliographic extends MatchPath {
    val wire = "deterministic_bibliographic"
  }
  case object Probabilistic extends MatchPath { val wire = "probabilistic" }
  case object LlmAdjudicated extends MatchPath { val wire = "llm_adjudicated" }
  case object Singleton extends MatchPath { val wire = "singleton" }
  case object OversizeBlockNotCompared extends MatchPath {
    val wire = "oversize_block_not_compared"
    override def neverCompared: Boolean = true
  }
  case object MissingBlockingKey extends MatchPath {
    val wire = "missing_blocking_key"
    override def neverCompared: Boolean = true
  }

  protected def members: List[MatchPath] =
    List(
      ExactId,
      DeterministicBibliographic,
      Probabilistic,
      LlmAdjudicated,
      Singleton,
      OversizeBlockNotCompared,
      MissingBlockingKey
    )
}
