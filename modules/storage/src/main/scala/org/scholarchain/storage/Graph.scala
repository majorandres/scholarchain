package org.scholarchain.storage

import org.scholarchain.core.{EdgeType, NodeType}

/** A value of an openCypher query parameter. Values travel only in `parameters`. */
sealed trait ParamValue
object ParamValue {
  final case class Text(value: String) extends ParamValue
  final case class Whole(value: Long) extends ParamValue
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

/** Write access to the graph, for the loader role only. */
trait GraphLoader {

  /** Starts a bulk-load job and returns its load ID. */
  def startLoad(request: GraphLoadRequest): String

  def status(loadId: String): GraphLoadStatus
}
