package org.scholarchain.storage

import org.scholarchain.core.{EdgeType, NodeType, TimeWindow}

// ---------------------------------------------------------------------------------------------
// Phase 10 wave 1 (S10, R-8): the node read and the neighbour page of the graph API. The types
// and the helpers that all three implementations of [[GraphReader]] share, so they cannot drift.
// Nothing here writes.
// ---------------------------------------------------------------------------------------------

/** The edge types a neighbour page can walk. A closed set, not free text: the wire names are the
  * graph relationship labels. Each has its own constant templates.
  */
sealed abstract class NeighborEdgeType(val wire: String)
object NeighborEdgeType {
  case object Coauthored extends NeighborEdgeType(EdgeType.Coauthor.graphLabel)
  case object Authored extends NeighborEdgeType(EdgeType.AuthoredBy.graphLabel)

  val all: List[NeighborEdgeType] = List(Coauthored, Authored)

  /** `COAUTHORED_WITH` or `AUTHORED`, exactly. Anything else is `None`. */
  def parse(s: String): Option[NeighborEdgeType] = all.find(_.wire == s)
}

/** One vertex with its display properties only. `properties` holds the stored text of each
  * allowlisted property that has a value ([[GraphNodes]]): no long text, no internal load field. A
  * missing or empty property is absent.
  */
final case class GraphNode(id: String, label: String, properties: Map[String, String])

/** The properties of an `AUTHORED` edge. `year` is the work's year as the export writes it. */
final case class AuthoredEdge(
    position: Option[Int],
    year: Option[Int],
    mentionCount: Option[Long],
    resolved: Option[Boolean]
)

/** One edge of a neighbour page. `neighborId` is the vertex at the other end and `neighborLabel`
  * its vertex label. Exactly one of `coauthor` and `authored` is set, as `edgeType` says.
  */
final case class NeighborEdge(
    edgeId: String,
    edgeType: NeighborEdgeType,
    neighborId: String,
    neighborLabel: String,
    coauthor: Option[CoauthorEdge],
    authored: Option[AuthoredEdge]
)

/** One page of depth-1 neighbours, ordered by edge ID, every edge strictly after `afterEdgeId`.
  * `hasMore` is true when at least one more edge follows `edges`. The cursor of the next page is
  * [[nextAfter]].
  */
final case class NeighborPage(
    nodeId: String,
    edgeType: NeighborEdgeType,
    window: String,
    afterEdgeId: Option[String],
    edges: List[NeighborEdge],
    hasMore: Boolean
) {
  def nextAfter: Option[String] = if (hasMore) edges.lastOption.map(_.edgeId) else None
}

/** The display-property allowlist per vertex label. The label comes from the graph, the names come
  * from this file. The export's other properties (`nameKey`, `baseNameKey`, `externalIds`,
  * `sourceWorkIds`, `sourceDatasets`, `graphVersion`, the run and ER fields) are never returned.
  */
object GraphNodes {

  /** Scalar properties per label, as the Phase 7 export names them. */
  val Scalar: Map[String, List[String]] = Map(
    NodeType.ResearcherNode.graphLabel ->
      List("displayName", "resolved", "mentionCount", "hasResearcherRecord"),
    NodeType.WorkNode.graphLabel ->
      List("title", "year", "yearConflict", "venueId", "workType", "teamSize"),
    NodeType.VenueNode.graphLabel -> List("name", "venueType"),
    NodeType.InstitutionNode.graphLabel -> List("name", "country"),
    NodeType.TopicNode.graphLabel -> List("name"),
    NodeType.AuthorMentionNode.graphLabel -> List("matchPath", "clusterSize"),
    NodeType.DatasetSnapshotNode.graphLabel ->
      List("datasetSnapshot", "graphVersion", "metricVersion", "exportVersion", "runId")
  )

  /** The labels a node read answers: the core node types. (`TextChunk` is not a graph API node.) */
  val Labels: List[String] = NodeType.values.map(_.graphLabel)

  /** The allowlisted property names of one label. A `Researcher` also has each window's metric
    * stems, named `stem_window` as stored.
    */
  def allowed(label: String, windows: GraphWindows): List[String] =
    Scalar.getOrElse(label, Nil) ++
      (if (label == NodeType.ResearcherNode.graphLabel)
         windows.labels.flatMap(l => GraphReads.WindowStems.map(GraphReads.property(_, l)))
       else Nil)

  /** Every property name any label allows: the columns of the one node template. */
  def columns(windows: GraphWindows): List[String] =
    Labels.flatMap(allowed(_, windows)).distinct

  /** Builds a node from the stored properties of one vertex (`get` returns the stored text, or
    * `None` for a missing or empty one). Only the allowlist of the label is read.
    */
  def decode(
      id: String,
      label: String,
      get: String => Option[String],
      windows: GraphWindows
  ): GraphNode =
    GraphNode(
      id,
      label,
      allowed(label, windows).flatMap(n => get(n).filter(_.nonEmpty).map(n -> _)).toMap
    )

  /** An ID that cannot name a vertex (empty, or longer than a query parameter may be) is simply
    * unknown: a node read answers `None` and sends no query.
    */
  def plausible(id: String): Boolean =
    id != null && id.nonEmpty && id.length <= CypherTemplates.MaxParamChars
}

/** Helpers of the neighbour page, shared by the in-memory, file-backed and Cypher readers. */
object GraphPages {

  /** The `window` of a page for `AUTHORED` edges is the work year range of the configured window:
    * an edge is in the window when its `year` is in the inclusive range. An edge with no year is in
    * no window, `all` included (the Phase 6 rule that `largestTeams` already follows).
    */
  def yearInWindow(year: Option[Int], range: TimeWindow): Boolean =
    year.exists(y => y >= range.startYear && y <= range.endYear)

  def authoredEdge(get: String => Option[String]): AuthoredEdge = {
    def prop[A](name: String)(f: String => A): Option[A] =
      get(name).filter(_.nonEmpty).map { v =>
        try f(v)
        catch {
          case _: NumberFormatException =>
            throw new MalformedItem("AUTHORED edge property " + name + " is not a number: " + v)
        }
      }
    AuthoredEdge(
      prop("position")(_.toInt),
      prop("year")(_.toInt),
      prop("mentionCount")(_.toLong),
      get("resolved").filter(_.nonEmpty).map(_ == "true")
    )
  }

  /** Checks the arguments of a neighbour page and returns the `limit + 1` probe size. */
  def check(nodeId: String, afterEdgeId: Option[String], limit: Int): Int = {
    GraphReads.checkParam(nodeId)
    afterEdgeId.foreach(GraphReads.checkParam)
    GraphReads.probe(limit)
  }

  /** The page of `candidates`: distinct by edge ID, ordered by edge ID, strictly after the cursor,
    * at most `limit`. `hasMore` is true when another edge follows.
    */
  def page(
      nodeId: String,
      edgeType: NeighborEdgeType,
      window: String,
      afterEdgeId: Option[String],
      candidates: Seq[NeighborEdge],
      limit: Int
  ): NeighborPage = {
    val ordered = candidates
      .filter(e => afterEdgeId.forall(a => e.edgeId > a))
      .groupBy(_.edgeId)
      .values
      .map(_.head)
      .toList
      .sortBy(_.edgeId)
    NeighborPage(
      nodeId,
      edgeType,
      window,
      afterEdgeId,
      ordered.take(limit),
      ordered.size > limit
    )
  }

  def coauthorNeighbor(nodeId: String, e: CoauthorEdge): NeighborEdge =
    NeighborEdge(
      e.edgeId,
      NeighborEdgeType.Coauthored,
      if (e.researcherA == nodeId) e.researcherB else e.researcherA,
      NodeType.ResearcherNode.graphLabel,
      Some(e),
      None
    )

  /** When the node is the `from` (researcher) end of the edge the neighbour is the work, else the
    * researcher.
    */
  def authoredNeighbor(
      edgeId: String,
      from: String,
      to: String,
      nodeId: String,
      a: AuthoredEdge
  ): NeighborEdge =
    if (from == nodeId)
      NeighborEdge(
        edgeId,
        NeighborEdgeType.Authored,
        to,
        NodeType.WorkNode.graphLabel,
        None,
        Some(a)
      )
    else
      NeighborEdge(
        edgeId,
        NeighborEdgeType.Authored,
        from,
        NodeType.ResearcherNode.graphLabel,
        None,
        Some(a)
      )
}
