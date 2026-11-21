package org.scholarchain.storage

/** Runs one parameterized openCypher query and returns its rows (column name to JSON value). The
  * Neptune adapter implements it with `ExecuteOpenCypherQuery`. Tests implement it with a stub.
  */
trait CypherExecutor {
  def run(query: OpenCypherQuery): List[Map[String, ujson.Value]]
}

object ParamsJson {

  /** The `parameters` field of `ExecuteOpenCypherQuery`: one JSON object. Values are escaped by the
    * JSON writer, so a quote or a brace in a value cannot change the structure.
    */
  def write(params: Map[String, ParamValue]): String = {
    val o = ujson.Obj()
    params.toList.sortBy(_._1).foreach { case (k, v) =>
      o(k) = v match {
        case ParamValue.Text(s)  => ujson.Str(s)
        case ParamValue.Whole(n) => ujson.Num(n.toDouble)
      }
    }
    ujson.write(o)
  }
}

/** [[GraphReader]] over a [[CypherExecutor]], with the constant texts of [[CypherTemplates]]. It
  * has no write method, and the templates have no write keyword.
  */
final class CypherGraphReader(executor: CypherExecutor, templates: CypherTemplates)
    extends GraphReader {

  private def rows(q: OpenCypherQuery): List[Map[String, ujson.Value]] = executor.run(q)

  private def str(r: Map[String, ujson.Value], n: String): String = r.get(n) match {
    case Some(ujson.Str(s)) => s
    case other              => throw new MalformedItem("column " + n + " is not a string: " + other)
  }

  private def optStr(r: Map[String, ujson.Value], n: String): Option[String] = r.get(n) match {
    case Some(ujson.Str(s))      => Some(s)
    case Some(ujson.Null) | None => None
    case other => throw new MalformedItem("column " + n + " is not a string: " + other)
  }

  private def whole(r: Map[String, ujson.Value], n: String): Long = r.get(n) match {
    case Some(ujson.Num(d)) if d.isWhole => d.toLong
    case other => throw new MalformedItem("column " + n + " is not a whole number: " + other)
  }

  private def edge(r: Map[String, ujson.Value]): CoauthorEdge =
    CoauthorEdge(
      str(r, "edgeId"),
      str(r, "fromId"),
      str(r, "toId"),
      str(r, "window"),
      whole(r, "jointPublicationCount"),
      whole(r, "firstCollaborationYear").toInt,
      whole(r, "lastCollaborationYear").toInt,
      optStr(r, "supportingWorkIds").getOrElse("").split(";").toList.filter(_.nonEmpty),
      whole(r, "supportingWorkCount"),
      str(r, "evidencePointer")
    )

  def snapshotRunIds(): List[String] =
    rows(templates.snapshotRunIds).map(str(_, "runId"))

  def countByLabel(label: String): Long =
    rows(templates.count(label)).headOption.map(whole(_, "c")).getOrElse(0L)

  def neighbors(researcherId: String, window: String, limit: Int): List[CoauthorNeighbor] = {
    val out = rows(templates.neighborsOut(researcherId, window, limit)).map(edge)
    val in = rows(templates.neighborsIn(researcherId, window, limit)).map(edge)
    (out ++ in)
      .groupBy(_.edgeId)
      .values
      .map(_.head)
      .toList
      .sortBy(_.edgeId)
      .take(limit)
      .map(e =>
        CoauthorNeighbor(if (e.researcherA == researcherId) e.researcherB else e.researcherA, e)
      )
  }

  def coauthorEdge(edgeId: String): Option[CoauthorEdge] =
    rows(templates.coauthorEdge(edgeId)).headOption.map(edge)

  def authoredWorks(researcherId: String): Set[String] =
    rows(templates.authoredWorks(researcherId)).map(str(_, "workId")).toSet

  def boundedPath(
      fromResearcherId: String,
      toResearcherId: String,
      window: String,
      maxHops: Int
  ): Option[GraphPath] = {
    if (maxHops < 1 || maxHops > templates.maxPathLength)
      throw new MalformedItem(
        "maxHops must be 1 to " + templates.maxPathLength + ", was " + maxHops
      )
    // Search by increasing depth: the template for 1 hop, then 2, ... up to maxHops, and stop at
    // the first one that returns a path. That path is a shortest one, and no query ever
    // enumerates the paths of every length at once.
    var hops = 1
    var found: Option[GraphPath] = None
    while (found.isEmpty && hops <= maxHops) {
      found = rows(templates.path(fromResearcherId, toResearcherId, window, hops)).headOption
        .map(toPath)
      hops += 1
    }
    found
  }

  private def toPath(r: Map[String, ujson.Value]): GraphPath = {
    def ids(n: String): List[String] = r.get(n) match {
      case Some(ujson.Arr(items)) =>
        items.toList.map {
          case ujson.Str(s) => s
          case other => throw new MalformedItem("column " + n + " has a non-string: " + other)
        }
      case other => throw new MalformedItem("column " + n + " is not a list: " + other)
    }
    val researchers = ids("researcherIds")
    val edgeIds = ids("edgeIds")
    if (researchers.size != edgeIds.size + 1)
      throw new MalformedItem(
        "path has " + researchers.size + " nodes and " + edgeIds.size + " edges"
      )
    GraphPath(
      researchers,
      edgeIds.map(i =>
        coauthorEdge(i).getOrElse(throw new MalformedItem("path edge " + i + " is not readable"))
      )
    )
  }
}
