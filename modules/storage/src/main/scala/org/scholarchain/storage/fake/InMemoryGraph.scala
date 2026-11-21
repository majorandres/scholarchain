package org.scholarchain.storage.fake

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
final class InMemoryGraph(maxPathLength: Int) extends GraphReader {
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
