package org.scholarchain.storage.fake

import org.scholarchain.core.TimeWindow
import org.scholarchain.storage._

import scala.collection.mutable

final case class GVertex(id: String, label: String, props: Map[String, List[String]])
final case class GEdge(
    id: String,
    label: String,
    from: String,
    to: String,
    props: Map[String, String]
)

/** In-memory property graph with the load semantics of the Neptune Gremlin CSV format (L14): vertex
  * properties default to `set` cardinality and `(single)` ones are overwritten, rows with the same
  * `~id` apply to one element, edge properties are single and arrays are refused, and an edge whose
  * endpoint vertex does not exist fails the load. It also answers the [[GraphReader]] queries. For
  * fixtures only: the real export goes through [[FileGraph]].
  */
final class InMemoryGraph(
    maxPathLength: Int,
    windowRanges: Map[String, TimeWindow] = Map.empty,
    graphTimeoutMs: Option[Long] = None
) extends GraphReader {

  /** The configured windows. An in-memory read is not interruptible and finishes at once, so
    * `graphTimeoutMs` (`rag.limits.graphTimeoutMs`) is accepted and has no effect here. The timeout
    * is enforced by the Neptune adapter and, opt-in, by [[FileGraph]].
    */
  private val windows = new GraphWindows(windowRanges)
  private val vertices = mutable.TreeMap.empty[String, GVertex]
  private val edges = mutable.TreeMap.empty[String, GEdge]
  private val coauthorAt = mutable.Map.empty[String, mutable.TreeSet[String]]
  private val authored = mutable.Map.empty[String, mutable.TreeSet[String]]

  private[fake] def upsertVertex(v: GVertex): Unit = synchronized {
    vertices(v.id) = v
  }
  def vertex(id: String): Option[GVertex] = synchronized(vertices.get(id))
  def edge(id: String): Option[GEdge] = synchronized(edges.get(id))
  private[fake] def upsertEdge(e: GEdge): Unit = synchronized {
    edges(e.id) = e
    if (e.label == GraphLabels.Coauthored) {
      coauthorAt.getOrElseUpdate(e.from, mutable.TreeSet.empty) += e.id
      coauthorAt.getOrElseUpdate(e.to, mutable.TreeSet.empty) += e.id
    }
    if (e.label == "AUTHORED") authored.getOrElseUpdate(e.from, mutable.TreeSet.empty) += e.to
  }

  def vertexCount: Int = synchronized(vertices.size)
  def edgeCount: Int = synchronized(edges.size)

  def snapshotRunIds(): List[String] = synchronized {
    vertices.values
      .filter(_.label == GraphLabels.DatasetSnapshot)
      .flatMap(_.props.get("runId").flatMap(_.headOption))
      .toList
  }

  def countByLabel(label: String): Long = synchronized {
    if (GraphLabels.isNodeLabel(label)) vertices.values.count(_.label == label).toLong
    else if (GraphLabels.isEdgeLabel(label)) edges.values.count(_.label == label).toLong
    else throw new MalformedItem("label is not allowed: " + label)
  }

  private def toCoauthor(e: GEdge): CoauthorEdge =
    GremlinCsv.coauthorEdge(e.id, e.from, e.to, e.props.get)

  def neighbors(researcherId: String, window: String, limit: Int): List[CoauthorNeighbor] =
    synchronized {
      coauthorAt
        .getOrElse(researcherId, mutable.TreeSet.empty[String])
        .iterator
        .map(edges)
        .filter(_.props.get("window").contains(window))
        .map { e =>
          val other = if (e.from == researcherId) e.to else e.from
          CoauthorNeighbor(other, toCoauthor(e))
        }
        .take(limit)
        .toList
    }

  def coauthorEdge(edgeId: String): Option[CoauthorEdge] = synchronized {
    edges.get(edgeId).filter(_.label == GraphLabels.Coauthored).map(toCoauthor)
  }

  def authoredWorks(researcherId: String): Set[String] = synchronized {
    authored.get(researcherId).map(_.toSet).getOrElse(Set.empty)
  }

  // ------------------------------------------------------------------ phase 9 reads

  private def prop(v: GVertex, n: String): Option[String] =
    v.props.get(n).flatMap(_.headOption).filter(_.nonEmpty)

  private def eprop(e: GEdge, n: String): Option[String] = e.props.get(n).filter(_.nonEmpty)

  private def vertexOf(id: String, label: String): Option[GVertex] =
    vertices.get(id).filter(_.label == label)

  private def labelled(label: String): Iterator[GVertex] =
    vertices.valuesIterator.filter(_.label == label)

  private def edgesOf(label: String): Iterator[GEdge] =
    edges.valuesIterator.filter(_.label == label)

  private def nameOf(v: GVertex): String = prop(v, "displayName").getOrElse("")

  private def inYears(v: GVertex, range: TimeWindow): Boolean =
    prop(v, "year").exists { y =>
      val n = y.toInt
      n >= range.startYear && n <= range.endYear
    }

  def snapshots(): List[SnapshotInfo] = synchronized {
    labelled(GraphLabels.DatasetSnapshot).toList
      .flatMap(v =>
        prop(v, "runId").map(r =>
          SnapshotInfo(
            r,
            prop(v, "datasetSnapshot"),
            prop(v, "graphVersion"),
            prop(v, "metricVersion"),
            prop(v, "exportVersion")
          )
        )
      )
      .sortBy(_.runId)
  }

  def researchersByNameKey(key: String, limit: Int): List[NameCandidate] = synchronized {
    GraphReads.checkParam(key)
    GraphReads.checkLimit(limit)
    val direct = labelled("Researcher").toList.flatMap { v =>
      def hit(p: NameProperty) =
        GraphReads.NameHit(
          v.id,
          nameOf(v),
          resolvedOf(v),
          NameMatch(MatchVia.Direct, p, 0L, None, Nil)
        )
      (if (prop(v, "nameKey").contains(key)) List(hit(NameProperty.NameKey)) else Nil) ++
        (if (prop(v, "baseNameKey").contains(key)) List(hit(NameProperty.BaseNameKey)) else Nil)
    }
    def mentions(p: NameProperty): List[GraphReads.NameHit] = {
      val held =
        labelled("AuthorMention").filter(m => prop(m, p.property).contains(key)).map(_.id).toSet
      val resolved = edgesOf("RESOLVES_TO").filter(e => held.contains(e.from)).toList.flatMap { e =>
        vertexOf(e.to, "Researcher").map(r => (r, e))
      }
      resolved.groupBy(_._1.id).toList.map { case (_, es) =>
        val r = es.head._1
        GraphReads.NameHit(
          r.id,
          nameOf(r),
          resolvedOf(r),
          NameMatch(
            MatchVia.ByMention,
            p,
            es.size.toLong,
            Some(es.map(_._2.from).min),
            es.flatMap(x => eprop(x._2, "matchPath")).distinct.sorted
          )
        )
      }
    }
    GraphReads.assemble(
      direct ++ mentions(NameProperty.NameKey) ++ mentions(NameProperty.BaseNameKey),
      limit
    )
  }

  private def resolvedOf(v: GVertex): Boolean = prop(v, "resolved").contains("true")

  private def profileOf(v: GVertex, affiliationLimit: Int): ResearcherProfile = {
    val affs = edgesOf("AFFILIATED_WITH").filter(_.from == v.id).toList.flatMap { e =>
      vertexOf(e.to, "Institution").map { i =>
        Affiliation(
          i.id,
          prop(i, "name"),
          prop(i, "country"),
          GraphReads
            .whole("affiliationRecordCount", eprop(e, "affiliationRecordCount"))
            .getOrElse(0L)
        )
      }
    }
    GraphReads.profile(
      v.id,
      prop(v, _),
      windows,
      GraphReads.orderAffiliations(affs, affiliationLimit)
    )
  }

  def researcherProfile(researcherId: String, affiliationLimit: Int): Option[ResearcherProfile] =
    synchronized {
      GraphReads.checkParam(researcherId)
      GraphReads.checkLimit(affiliationLimit)
      vertexOf(researcherId, "Researcher").map(profileOf(_, affiliationLimit))
    }

  def topResearchers(metric: String, window: String, k: Int): List[RankedResearcher] =
    synchronized {
      val stem = GraphReads.rankingStem(metric)
      windows.range(window)
      GraphReads.checkLimit(k)
      val p = GraphReads.property(stem, window)
      val rows = labelled("Researcher").toList.flatMap { v =>
        GraphReads
          .decimal(p, prop(v, p))
          .map(d => (v.id, nameOf(v), resolvedOf(v), d))
      }
      GraphReads.rank(rows, stem, window, k)
    }

  def strongestCoauthors(researcherId: String, window: String, k: Int): List[CoauthorNeighbor] =
    synchronized {
      GraphReads.checkParam(researcherId)
      GraphReads.checkParam(window)
      GraphReads.checkLimit(k)
      neighbors(researcherId, window, Int.MaxValue)
        .sortBy(n => GraphReads.strongestOrder(n.edge))
        .take(k)
    }

  def largestTeams(researcherId: String, window: String, k: Int): List[TeamWork] = synchronized {
    GraphReads.checkParam(researcherId)
    val range = windows.range(window)
    GraphReads.checkLimit(k)
    authored
      .get(researcherId)
      .map(_.toList)
      .getOrElse(Nil)
      .flatMap(vertexOf(_, "Work"))
      .filter(inYears(_, range))
      .flatMap { w =>
        GraphReads
          .whole("teamSize", prop(w, "teamSize"))
          .map(t => TeamWork(w.id, prop(w, "title").getOrElse(""), prop(w, "year").map(_.toInt), t))
      }
      .sortBy(GraphReads.teamOrder)
      .take(k)
  }

  private def members(
      idStem: String,
      sizeStem: String,
      groupId: String,
      window: String,
      limit: Int
  ): GroupView = {
    GraphReads.checkParam(groupId)
    windows.range(window)
    GraphReads.probe(limit)
    val idp = GraphReads.property(idStem, window)
    val sizep = GraphReads.property(sizeStem, window)
    val hits = labelled("Researcher").filter(prop(_, idp).contains(groupId)).toList
    GraphReads.groupView(
      groupId,
      window,
      hits.headOption.flatMap(h => GraphReads.whole(sizep, prop(h, sizep))),
      hits.map(h => GroupMember(h.id, nameOf(h))),
      limit
    )
  }

  def componentMembers(componentId: String, window: String, limit: Int): GroupView =
    synchronized(members("componentId", "componentSize", componentId, window, limit))

  def communityMembers(communityId: String, window: String, limit: Int): GroupView =
    synchronized(members("communityId", "communitySize", communityId, window, limit))

  private def communityOf(id: String, window: String): Option[String] =
    vertices.get(id).flatMap(prop(_, GraphReads.property("communityId", window)))

  private def windowEdges(window: String): List[GEdge] =
    edgesOf(GraphLabels.Coauthored).filter(_.props.get("window").contains(window)).toList

  def crossCommunityEdges(
      communityA: String,
      communityB: String,
      window: String,
      sampleLimit: Int
  ): CrossCommunityEdges = synchronized {
    GraphReads.checkParam(communityA)
    GraphReads.checkParam(communityB)
    if (communityA == communityB) throw new MalformedItem("two different communities are needed")
    windows.range(window)
    GraphReads.checkLimit(sampleLimit)
    val between = windowEdges(window).filter { e =>
      val (cx, cy) = (communityOf(e.from, window), communityOf(e.to, window))
      (cx.contains(communityA) && cy.contains(communityB)) ||
      (cx.contains(communityB) && cy.contains(communityA))
    }
    CrossCommunityEdges(
      communityA,
      communityB,
      window,
      between.size.toLong,
      between.map(toCoauthor).sortBy(GraphReads.strongestOrder).take(sampleLimit)
    )
  }

  def neighboringCommunities(communityId: String, window: String, k: Int): List[NeighborCommunity] =
    synchronized {
      GraphReads.checkParam(communityId)
      windows.range(window)
      GraphReads.checkLimit(k)
      val counts = mutable.Map.empty[String, Long]
      windowEdges(window).foreach { e =>
        val (cx, cy) = (communityOf(e.from, window), communityOf(e.to, window))
        def count(inside: Option[String], other: Option[String]): Unit =
          if (inside.contains(communityId))
            other.filter(_ != communityId).foreach(o => counts(o) = counts.getOrElse(o, 0L) + 1)
        count(cx, cy)
        count(cy, cx)
      }
      counts.toList
        .map { case (c, n) => NeighborCommunity(c, n) }
        .sortBy(GraphReads.neighborOrder)
        .take(k)
    }

  private def find(label: String, name: String, limit: Int): List[NamedEntity] = {
    val n = GraphReads.needle(name)
    GraphReads.checkLimit(limit)
    labelled(label).toList
      .flatMap { v =>
        val nm = prop(v, "name").getOrElse("")
        if (GraphReads.lower(nm).contains(n))
          List(NamedEntity(v.id, nm, GraphReads.lower(nm) == n, prop(v, "country")))
        else Nil
      }
      .sortBy(GraphReads.namedOrder)
      .take(limit)
  }

  def findTopics(name: String, limit: Int): List[NamedEntity] =
    synchronized(find("Topic", name, limit))

  def findInstitutions(name: String, limit: Int): List[NamedEntity] =
    synchronized(find("Institution", name, limit))

  def researchersAtInstitution(institutionId: String, limit: Int): List[AffiliatedResearcher] =
    synchronized {
      GraphReads.checkParam(institutionId)
      GraphReads.checkLimit(limit)
      edgesOf("AFFILIATED_WITH")
        .filter(e => e.to == institutionId && vertexOf(e.to, "Institution").isDefined)
        .toList
        .flatMap { e =>
          vertexOf(e.from, "Researcher").map(r =>
            AffiliatedResearcher(
              r.id,
              nameOf(r),
              GraphReads
                .whole("affiliationRecordCount", eprop(e, "affiliationRecordCount"))
                .getOrElse(0L)
            )
          )
        }
        .sortBy(GraphReads.affiliatedOrder)
        .take(limit)
    }

  def researchersWithTopic(topicId: String, window: String, limit: Int): List[TopicResearcher] =
    synchronized {
      GraphReads.checkParam(topicId)
      val range = windows.range(window)
      GraphReads.checkLimit(limit)
      val topicWorks = edgesOf("HAS_TOPIC")
        .filter(_.to == topicId)
        .flatMap(e => vertexOf(e.from, "Work"))
        .filter(inYears(_, range))
        .map(_.id)
        .toSet
      val counts = mutable.Map.empty[String, mutable.Set[String]]
      authored.foreach { case (r, ws) =>
        ws.filter(topicWorks.contains)
          .foreach(w => counts.getOrElseUpdate(r, mutable.Set.empty) += w)
      }
      counts.toList
        .flatMap { case (r, ws) =>
          vertexOf(r, "Researcher").map(v => TopicResearcher(r, nameOf(v), ws.size.toLong))
        }
        .sortBy(GraphReads.topicResearcherOrder)
        .take(limit)
    }

  def worksByIds(workIds: Set[String]): List[WorkSupport] = synchronized {
    GraphReads.checkIds(workIds).flatMap(vertexOf(_, "Work")).map { w =>
      WorkSupport(
        w.id,
        prop(w, "title").getOrElse(""),
        prop(w, "year").map(_.toInt),
        GraphReads.whole("teamSize", prop(w, "teamSize")),
        prop(w, "venueId")
      )
    }
  }

  // ------------------------------------------------------------------ phase 10 reads

  override def node(id: String): Option[GraphNode] = synchronized {
    if (!GraphNodes.plausible(id)) None
    else
      vertices
        .get(id)
        .filter(v => GraphNodes.Labels.contains(v.label))
        .map(v => GraphNodes.decode(v.id, v.label, prop(v, _), windows))
  }

  override def neighborsPage(
      nodeId: String,
      edgeType: NeighborEdgeType,
      window: String,
      afterEdgeId: Option[String],
      limit: Int
  ): NeighborPage = synchronized {
    GraphPages.check(nodeId, afterEdgeId, limit)
    val range = windows.range(window)
    val candidates: List[NeighborEdge] = edgeType match {
      case NeighborEdgeType.Coauthored =>
        // the template pattern is (Researcher)-[COAUTHORED_WITH]->(Researcher), either end
        coauthorAt
          .getOrElse(nodeId, mutable.TreeSet.empty[String])
          .iterator
          .map(edges)
          .filter(e =>
            e.props.get("window").contains(window) &&
              vertexOf(e.from, "Researcher").isDefined && vertexOf(e.to, "Researcher").isDefined
          )
          .map(e => GraphPages.coauthorNeighbor(nodeId, toCoauthor(e)))
          .toList
      case NeighborEdgeType.Authored =>
        // (Researcher)-[AUTHORED]->(Work), the node being either end
        edgesOf("AUTHORED")
          .filter(e => e.from == nodeId || e.to == nodeId)
          .filter(e => vertexOf(e.from, "Researcher").isDefined && vertexOf(e.to, "Work").isDefined)
          .map(e => e -> GraphPages.authoredEdge(eprop(e, _)))
          .filter { case (_, a) => GraphPages.yearInWindow(a.year, range) }
          .map { case (e, a) => GraphPages.authoredNeighbor(e.id, e.from, e.to, nodeId, a) }
          .toList
    }
    GraphPages.page(nodeId, edgeType, window, afterEdgeId, candidates, limit)
  }

  def boundedPath(
      fromResearcherId: String,
      toResearcherId: String,
      window: String,
      maxHops: Int
  ): Option[GraphPath] = synchronized {
    if (maxHops < 1 || maxHops > maxPathLength)
      throw new MalformedItem("maxHops must be 1 to " + maxPathLength)
    val via = mutable.Map[String, (String, GEdge)]() // node -> (previous node, edge)
    var frontier = List(fromResearcherId)
    val seen = mutable.Set(fromResearcherId)
    var hops = 0
    while (hops < maxHops && !seen.contains(toResearcherId) && frontier.nonEmpty) {
      val next = mutable.ListBuffer.empty[String]
      frontier.foreach { n =>
        coauthorAt
          .getOrElse(n, mutable.TreeSet.empty[String])
          .iterator
          .map(edges)
          .filter(_.props.get("window").contains(window))
          .map(e => (if (e.from == n) e.to else e.from, e))
          .toList
          .sortBy { case (o, e) => (o, e.id) }
          .foreach { case (o, e) =>
            if (seen.add(o)) { via(o) = (n, e); next += o }
          }
      }
      frontier = next.toList
      hops += 1
    }
    if (!seen.contains(toResearcherId)) None
    else {
      var nodes = List(toResearcherId)
      var es = List.empty[CoauthorEdge]
      var cur = toResearcherId
      while (cur != fromResearcherId) {
        val (prev, e) = via(cur)
        es = toCoauthor(e) :: es
        nodes = prev :: nodes
        cur = prev
      }
      Some(GraphPath(nodes, es))
    }
  }
}

/** A [[GraphLoader]] that reads the CSV files under an `s3://bucket/prefix` source URI from an
  * [[ObjectStore]] and applies them to an [[InMemoryGraph]]. Like Neptune with `failOnError=TRUE`
  * it stops at the first error, and the rows before it stay loaded.
  */
final class FakeGraphLoader(
    graph: InMemoryGraph,
    objects: ObjectStore,
    updateSingleCardinalityProperties: Boolean = true,
    strictSingle: Boolean = false
) extends GraphLoader {
  private val statuses = mutable.LinkedHashMap.empty[String, GraphLoadStatus]
  private var counter = 0

  /** The requests received, in order. For tests. */
  val requests: mutable.ListBuffer[GraphLoadRequest] = mutable.ListBuffer.empty

  def startLoad(request: GraphLoadRequest): String = synchronized {
    requests += request
    counter += 1
    val loadId = "fake-load-" + counter
    statuses(loadId) = run(loadId, request)
    loadId
  }

  def status(loadId: String): GraphLoadStatus = synchronized {
    statuses.getOrElse(loadId, throw new MalformedItem("unknown load ID " + loadId))
  }

  private def run(loadId: String, req: GraphLoadRequest): GraphLoadStatus = {
    var total = 0L
    try {
      val (bucket, prefix) = parseUri(req.sourceUri)
      val files = objects.list(bucket, prefix, Int.MaxValue).map(_.key).filter(_.endsWith(".csv"))
      if (files.isEmpty) throw new GremlinError("no CSV file under " + req.sourceUri)
      files.sorted.foreach { key =>
        val text = new String(objects.get(bucket, key).get.bytes, "UTF-8")
        val rows = Csv.rows(text)
        if (rows.isEmpty) throw new GremlinError("empty file " + key)
        val header = GremlinCsv.parseHeader(rows.head)
        GremlinCsv.validateHeader(header, req.kind, key, strictSingle)
        rows.tail.zipWithIndex.foreach { case (cells, n) =>
          GremlinCsv.checkRowWidth(cells, header, key, n + 2L)
          req.kind match {
            case GraphLoadKind.Vertices => applyVertex(header, cells, key)
            case GraphLoadKind.Edges    => applyEdge(header, cells, key)
          }
          total += 1
        }
      }
      GraphLoadStatus(loadId, GraphLoadState.Succeeded, total, 0, 0, Nil)
    } catch {
      case e: GremlinError =>
        GraphLoadStatus(
          loadId,
          GraphLoadState.Failed(e.getMessage),
          total,
          0,
          1,
          List(e.getMessage)
        )
    }
  }

  private def parseUri(uri: String): (String, String) = {
    if (!uri.startsWith("s3://")) throw new GremlinError("source is not an s3:// URI: " + uri)
    val rest = uri.drop(5)
    val i = rest.indexOf('/')
    if (i <= 0) throw new GremlinError("source has no key prefix: " + uri)
    (rest.take(i), rest.drop(i + 1))
  }

  private def applyVertex(h: List[Column], cells: Array[String], file: String): Unit = {
    val m = h.zip(cells)
    val id = m.collectFirst { case (c, v) if c.name == "~id" => v }.get
    val label = m.collectFirst { case (c, v) if c.name == "~label" => v }.get
    if (id.isEmpty || label.isEmpty) throw new GremlinError(file + ": empty ~id or ~label")
    val existing = graph.vertex(id)
    var props = existing.map(_.props).getOrElse(Map.empty)
    m.filterNot(_._1.system).filter(_._2.nonEmpty).foreach { case (c, raw) =>
      val values = if (c.array) raw.split(";").toList else List(raw)
      values.foreach(GremlinCsv.checkCell(c, _, file))
      if (c.single) {
        if (!updateSingleCardinalityProperties && props.get(c.name).exists(_ != values))
          throw new GremlinError(
            file + ": single cardinality property " + c.name + " of " + id + " would change"
          )
        props = props.updated(c.name, values)
      } else props = props.updated(c.name, (props.getOrElse(c.name, Nil) ++ values).distinct.sorted)
    }
    graph.upsertVertex(GVertex(id, label, props))
  }

  private def applyEdge(h: List[Column], cells: Array[String], file: String): Unit = {
    val m = h.zip(cells)
    def sys(n: String): String = m.collectFirst { case (c, v) if c.name == n => v }.get
    val (id, from, to, label) = (sys("~id"), sys("~from"), sys("~to"), sys("~label"))
    if (id.isEmpty || label.isEmpty) throw new GremlinError(file + ": empty ~id or ~label")
    if (graph.vertex(from).isEmpty || graph.vertex(to).isEmpty)
      throw new GremlinError(file + ": FROM_OR_TO_VERTEX_ARE_MISSING for edge " + id)
    val props = m
      .filterNot(_._1.system)
      .filter(_._2.nonEmpty)
      .map { case (c, v) =>
        GremlinCsv.checkCell(c, v, file)
        c.name -> v
      }
      .toMap
    val merged = graph.edge(id).map(_.props).getOrElse(Map.empty) ++ props
    graph.upsertEdge(GEdge(id, label, from, to, merged))
  }
}
