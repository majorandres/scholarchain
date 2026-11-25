package org.scholarchain.storage

import org.scholarchain.core.{EdgeType, NodeType}

/** A value of an openCypher query parameter. Values travel only in `parameters`. */
sealed trait ParamValue
object ParamValue {
  final case class Text(value: String) extends ParamValue
  final case class Whole(value: Long) extends ParamValue

  /** A list of strings, for `IN $workIds`. It is bounded by [[GraphReads.MaxWorkIds]]. */
  final case class TextList(values: List[String]) extends ParamValue
}

/** A parameterized openCypher query. `text` is constant text chosen from a fixed template set, and
  * never contains a caller value. Every caller value is in `parameters`. The templates are in
  * [[CypherTemplates]].
  */
final case class OpenCypherQuery(text: String, parameters: Map[String, ParamValue])

/** Labels that may be counted. A label cannot be a query parameter, so it is checked against this
  * allowlist, which comes from the core enums.
  */
object GraphLabels {

  /** `TextChunk` vertices and `SUPPORTED_BY` edges are written by the Phase 8 embedding run
    * ([[TextChunks]]). core's `NodeType` and `EdgeType` do not list them (its wire contract test
    * pins that), so the storage allowlist adds them here. If core adds them later, `distinct` keeps
    * each label once.
    */
  val TextChunk: String = "TextChunk"
  val SupportedBy: String = "SUPPORTED_BY"

  val nodeLabels: List[String] = (NodeType.values.map(_.graphLabel) :+ TextChunk).distinct
  val edgeLabels: List[String] = (EdgeType.values.map(_.graphLabel) :+ SupportedBy).distinct
  val DatasetSnapshot: String = NodeType.DatasetSnapshotNode.graphLabel
  val Coauthored: String = EdgeType.Coauthor.graphLabel

  def isNodeLabel(s: String): Boolean = nodeLabels.contains(s)
  def isEdgeLabel(s: String): Boolean = edgeLabels.contains(s)
}

/** One `COAUTHORED_WITH` edge of one window, as the exports write it. `supportingWorkIds` is the
  * inline prefix (the first k IDs in sorted order). The full list is at `evidencePointer`.
  */
final case class CoauthorEdge(
    edgeId: String,
    researcherA: String,
    researcherB: String,
    window: String,
    jointPublicationCount: Long,
    firstCollaborationYear: Int,
    lastCollaborationYear: Int,
    supportingWorkIds: List[String],
    supportingWorkCount: Long,
    evidencePointer: String
)

/** A coauthor of one researcher in one window. */
final case class CoauthorNeighbor(researcherId: String, edge: CoauthorEdge)

/** A path of `COAUTHORED_WITH` edges between two researchers. `researchers` has `edges.size + 1`
  * entries, from the start to the end.
  */
final case class GraphPath(researchers: List[String], edges: List[CoauthorEdge])

/** Read-only graph access. It has no write method on purpose: the runtime holds only
  * `neptune-db:ReadDataViaQuery`. Every query is constant text with values in `parameters`.
  */
trait GraphReader {

  /** `runId` of every `DatasetSnapshot` vertex (the run guard reads this). */
  def snapshotRunIds(): List[String]

  /** Vertices or edges with this label. The label must be in [[GraphLabels]]. */
  def countByLabel(label: String): Long

  /** Coauthors in a window, ordered by edge ID, at most `limit`. */
  def neighbors(researcherId: String, window: String, limit: Int): List[CoauthorNeighbor]

  def coauthorEdge(edgeId: String): Option[CoauthorEdge]

  /** `AUTHORED` targets of one researcher: the verification step checks supporting works with it.
    */
  def authoredWorks(researcherId: String): Set[String]

  /** [[authoredWorks]] for several researchers. An adapter may answer it with one scan. */
  def authoredWorksOf(researcherIds: Set[String]): Map[String, Set[String]] =
    researcherIds.toList.sorted.map(r => r -> authoredWorks(r)).toMap

  /** [[coauthorEdge]] for several edge IDs. Absent edges are absent from the map. */
  def coauthorEdges(edgeIds: Set[String]): Map[String, CoauthorEdge] =
    edgeIds.toList.sorted.flatMap(i => coauthorEdge(i).map(i -> _)).toMap

  /** A shortest path of at most `maxHops` coauthor edges in one window. `maxHops` is at most
    * `algorithms.bridge.maxPathLength`, which the adapter is built with.
    */
  def boundedPath(
      fromResearcherId: String,
      toResearcherId: String,
      window: String,
      maxHops: Int
  ): Option[GraphPath]

  // ------------------------------------------------------------------------------------------
  // Phase 9 runtime reads (Q5). Each is backed by constant openCypher templates in
  // [[CypherTemplates]]. A `limit` or `k` is 1 to `CypherTemplates.MaxLimit`: a larger one is
  // refused with a MalformedItem (the callers cap at `rag.limits.*` first). A `window` is a label of
  // `spark.windows`, else a MalformedItem. A call that runs past `rag.limits.graphTimeoutMs` throws
  // [[GraphTimeout]], never an empty result.
  // ------------------------------------------------------------------------------------------

  /** The run, graph version and metric version of the `DatasetSnapshot` vertices (every read result
    * is reported with them).
    */
  def snapshots(): List[SnapshotInfo]

  /** Name lookup (QueryPlanner, ResearcherResolver). `key` is `Hashing.normalizeKey` of the user's
    * text. Returns the researchers whose `nameKey` or `baseNameKey` equals it, directly or through
    * an `AuthorMention` that `RESOLVES_TO` them, ordered by researcher ID, at most `limit`. To see
    * whether more exist, ask for `limit + 1`. A vertex without the property never matches.
    */
  def researchersByNameKey(key: String, limit: Int): List[NameCandidate]

  /** One researcher's properties for every configured window, and at most `affiliationLimit`
    * affiliations. Serves RESEARCHER_RANKING context, TEMPORAL_COMPARISON (every window is in the
    * profile), and the metric records.
    */
  def researcherProfile(researcherId: String, affiliationLimit: Int): Option[ResearcherProfile]

  /** [[researcherProfile]] for several researchers. An adapter may answer it with one scan. */
  def researcherProfiles(
      researcherIds: Set[String],
      affiliationLimit: Int
  ): Map[String, ResearcherProfile] =
    researcherIds.toList.sorted
      .flatMap(i => researcherProfile(i, affiliationLimit).map(i -> _))
      .toMap

  /** RESEARCHER_RANKING and BRIDGE_RANKING. The top `k` researchers in `window` by one stored
    * property. `metric` is a metric name (`P_r`, `C_r`, `T_r`, `A_r`, `M_r`, `W_r`) or a property
    * stem of [[GraphReads.RankingStems]] (including the three bridge stems). Value descending, ties
    * by researcher ID. A researcher without the property is not ranked.
    */
  def topResearchers(metric: String, window: String, k: Int): List[RankedResearcher]

  /** DIRECT_COAUTHORS. The strongest coauthors in a window: `jointPublicationCount` descending,
    * ties by edge ID, at most `k`, over both edge directions, with the full edge. ([[neighbors]]
    * keeps its edge ID order.)
    */
  def strongestCoauthors(researcherId: String, window: String, k: Int): List[CoauthorNeighbor]

  /** MAX_TEAM_SIZE. A researcher's authored works in a window by `teamSize` descending, ties by
    * work ID, at most `k`. A work is in a window when its `year` is in the window's inclusive
    * range. A work with no year is in no window, `all` included (as Phase 6 counts).
    */
  def largestTeams(researcherId: String, window: String, k: Int): List[TeamWork]

  /** COMPONENT_LOOKUP. The stored size of a component and its first `limit` members by ID. */
  def componentMembers(componentId: String, window: String, limit: Int): GroupView

  /** COMMUNITY_COMPARISON. The stored size of a community and its first `limit` members by ID. */
  def communityMembers(communityId: String, window: String, limit: Int): GroupView

  /** COMMUNITY_COMPARISON. The `COAUTHORED_WITH` edges of the window between two different
    * communities: the exact count and a sample of at most `sampleLimit` (strongest first).
    */
  def crossCommunityEdges(
      communityA: String,
      communityB: String,
      window: String,
      sampleLimit: Int
  ): CrossCommunityEdges

  /** COMMUNITY_COMPARISON. The other communities that the members of a community have edges to,
    * with the edge counts, count descending, ties by community ID, at most `k`.
    */
  def neighboringCommunities(communityId: String, window: String, k: Int): List[NeighborCommunity]

  /** TOPIC_FILTER. Topics whose name equals the text or contains it, ignoring case. Equal names
    * first, then by name and ID, at most `limit`.
    */
  def findTopics(name: String, limit: Int): List[NamedEntity]

  /** INSTITUTION_FILTER. As [[findTopics]], for institutions. */
  def findInstitutions(name: String, limit: Int): List[NamedEntity]

  /** INSTITUTION_FILTER. Researchers with an `AFFILIATED_WITH` edge to the institution:
    * `affiliationRecordCount` descending, ties by researcher ID, at most `limit`.
    */
  def researchersAtInstitution(institutionId: String, limit: Int): List[AffiliatedResearcher]

  /** TOPIC_FILTER. Researchers with works in the window that have the topic (`AUTHORED`, then
    * `HAS_TOPIC`): distinct work count descending, ties by researcher ID, at most `limit`.
    */
  def researchersWithTopic(topicId: String, window: String, limit: Int): List[TopicResearcher]

  /** Publication support. The works with these IDs, by ID. At most [[GraphReads.MaxWorkIds]] IDs.
    */
  def worksByIds(workIds: Set[String]): List[WorkSupport]

  // ------------------------------------------------------------------------------------------
  // Phase 10 reads (S10, R-8). The defaults refuse, so a wrapper written before Phase 10 still
  // compiles; every implementation in this module overrides both. A wrapper that forwards the
  // other reads must forward these too.
  // ------------------------------------------------------------------------------------------

  /** One vertex: its label, its ID and its display properties only ([[GraphNodes]]). An unknown or
    * implausible ID (empty, or longer than a query parameter) is `None`. The ID is not required to
    * have the stable-ID format: callers validate that first.
    */
  def node(id: String): Option[GraphNode] =
    throw new UnsupportedOperationException("this GraphReader has no node read")

  /** Depth-1 neighbours of `nodeId` over one edge type, ordered by edge ID, every edge strictly
    * after `afterEdgeId`, at most `limit` (`limit` is 1 to `CypherTemplates.MaxLimit - 1`; one more
    * is fetched to set `hasMore`). `window` is a label of `spark.windows`, else a MalformedItem.
    * For `COAUTHORED_WITH` it is the edge's own `window` (`nodeId` is a researcher). For `AUTHORED`
    * it is the work year range of the window, applied to the edge's `year` (`nodeId` is a
    * researcher, and the neighbours are works, or a work, and the neighbours are its researchers);
    * an edge with no year is in no window, `all` included. A node with no such edge, or no node at
    * all, gives an empty page. A run past `rag.limits.graphTimeoutMs` throws [[GraphTimeout]].
    */
  def neighborsPage(
      nodeId: String,
      edgeType: NeighborEdgeType,
      window: String,
      afterEdgeId: Option[String],
      limit: Int
  ): NeighborPage =
    throw new UnsupportedOperationException("this GraphReader has no neighbour page read")
}

sealed trait GraphLoadKind
object GraphLoadKind {
  case object Vertices extends GraphLoadKind
  case object Edges extends GraphLoadKind
}

/** Requests one Neptune bulk-load job. Vertices load first, then edges, each its own job. */
final case class GraphLoadRequest(kind: GraphLoadKind, sourceUri: String)

sealed trait GraphLoadState
object GraphLoadState {
  case object Queued extends GraphLoadState
  case object InProgress extends GraphLoadState
  case object Succeeded extends GraphLoadState
  final case class Failed(reason: String) extends GraphLoadState
}

final case class GraphLoadStatus(
    loadId: String,
    state: GraphLoadState,
    totalRecords: Long,
    parseErrors: Long,
    insertErrors: Long,
    errors: List[String]
)

/** The graph store answered that it does not know this load ID (Neptune
  * `BulkLoadIdNotFoundException`, HTTP 404, or, decision K33, an HTTP 400
  * `InvalidParameterException` or `BadRequestException` whose message is exactly "The load with id =
  * <this id> does not exist"). It is the only status failure that says "no such job"; every other
  * failure leaves the job's fate unknown. Decisions K32, K33.
  */
final class GraphLoadNotFound(val loadId: String, cause: Throwable)
    extends RuntimeException("the graph store does not know load ID " + loadId, cause)

/** Write access to the graph, for the loader role only. */
trait GraphLoader {

  /** Starts a bulk-load job and returns its load ID. */
  def startLoad(request: GraphLoadRequest): String

  /** The status of a load job. Throws [[GraphLoadNotFound]] when the store answers that the load ID
    * is unknown (Neptune: 404 `BulkLoadIdNotFoundException`, or the K33 400 naming this load ID),
    * and any other exception when the status cannot be read.
    */
  def status(loadId: String): GraphLoadStatus
}
