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

  protected def members: List[EvidenceType] =
    List(Publication, CoauthorEdge, Metric, PathEvidence, Community, Bridge, Profile)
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

/** Allowlisted runtime query operations (no free-form database code). */
sealed trait QueryOperation extends WireValue
object QueryOperation extends WireEnum[QueryOperation]("QueryOperation") {
  case object CoauthorLookup extends QueryOperation { val wire = "COAUTHOR_LOOKUP" }
  case object TopCollaborators extends QueryOperation { val wire = "TOP_COLLABORATORS" }
  case object ShortestPath extends QueryOperation { val wire = "SHORTEST_PATH" }
  case object CommunityOf extends QueryOperation { val wire = "COMMUNITY_OF" }
  case object BridgeResearchers extends QueryOperation { val wire = "BRIDGE_RESEARCHERS" }
  case object MetricLookup extends QueryOperation { val wire = "METRIC_LOOKUP" }
  case object ProfileSummary extends QueryOperation { val wire = "PROFILE_SUMMARY" }

  protected def members: List[QueryOperation] =
    List(
      CoauthorLookup,
      TopCollaborators,
      ShortestPath,
      CommunityOf,
      BridgeResearchers,
      MetricLookup,
      ProfileSummary
    )
}

/** Claim verification status. */
sealed trait VerificationStatus extends WireValue
object VerificationStatus extends WireEnum[VerificationStatus]("VerificationStatus") {
  case object Supported extends VerificationStatus { val wire = "SUPPORTED" }
  case object Weakened extends VerificationStatus { val wire = "WEAKENED" }
  case object Unsupported extends VerificationStatus { val wire = "UNSUPPORTED" }
  case object Removed extends VerificationStatus { val wire = "REMOVED" }

  protected def members: List[VerificationStatus] = List(Supported, Weakened, Unsupported, Removed)
}

/** Graph node type. */
sealed trait NodeType extends WireValue
object NodeType extends WireEnum[NodeType]("NodeType") {
  case object ResearcherNode extends NodeType { val wire = "RESEARCHER" }
  case object WorkNode extends NodeType { val wire = "WORK" }
  case object VenueNode extends NodeType { val wire = "VENUE" }
  case object InstitutionNode extends NodeType { val wire = "INSTITUTION" }
  case object TopicNode extends NodeType { val wire = "TOPIC" }

  protected def members: List[NodeType] =
    List(ResearcherNode, WorkNode, VenueNode, InstitutionNode, TopicNode)
}

/** Graph edge type. */
sealed trait EdgeType extends WireValue
object EdgeType extends WireEnum[EdgeType]("EdgeType") {
  case object Coauthor extends EdgeType { val wire = "COAUTHOR" }
  case object AuthoredBy extends EdgeType { val wire = "AUTHORED_BY" }
  case object PublishedIn extends EdgeType { val wire = "PUBLISHED_IN" }
  case object AffiliatedWith extends EdgeType { val wire = "AFFILIATED_WITH" }
  case object HasTopic extends EdgeType { val wire = "HAS_TOPIC" }

  protected def members: List[EdgeType] =
    List(Coauthor, AuthoredBy, PublishedIn, AffiliatedWith, HasTopic)
}
