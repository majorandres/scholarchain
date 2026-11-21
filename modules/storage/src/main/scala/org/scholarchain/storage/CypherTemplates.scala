package org.scholarchain.storage

/** Every openCypher text the graph reader can send (phase-07 L6). The texts are constants: they are
  * built once, from this file and from the allowlist of core `graphLabel`s, and from the one
  * configured bound `algorithms.bridge.maxPathLength`. No caller value is ever put into a text.
  * Caller values travel only in `parameters` of `ExecuteOpenCypherQuery`. A label and a hop count
  * cannot be parameters in openCypher, so each label and each hop count has its own constant
  * template, and a value that is not on the allowlist is refused before any query is built.
  *
  * Only `MATCH ... RETURN` reads exist here. A test checks that no template holds a write keyword.
  *
  * Neptune ID rule (L6, orchestrator-verified in the Neptune openCypher data model page): vertex
  * and edge IDs loaded through Gremlin CSV are Strings, and openCypher matches them with `id(n)`.
  */
final class CypherTemplates(val maxPathLength: Int) {
  import CypherTemplates._

  require(
    maxPathLength >= 1 && maxPathLength <= AbsoluteMaxHops,
    "maxPathLength must be 1 to " + AbsoluteMaxHops + ", was " + maxPathLength
  )

  private val nodeCountText: Map[String, String] =
    GraphLabels.nodeLabels.map(l => l -> ("MATCH (n:" + l + ") RETURN count(n) AS c")).toMap
  private val edgeCountText: Map[String, String] =
    GraphLabels.edgeLabels
      .map(l => l -> ("MATCH ()-[r:" + l + "]->() RETURN count(r) AS c"))
      .toMap
  private val pathText: Map[Int, String] =
    (1 to maxPathLength).map(h => h -> pathTemplate(h)).toMap

  /** `runId` of every `DatasetSnapshot` vertex. */
  def snapshotRunIds: OpenCypherQuery =
    OpenCypherQuery(SnapshotRunIds, Map.empty)

  /** Count of vertices or edges of one label. The label must be on the allowlist. */
  def count(label: String): OpenCypherQuery =
    nodeCountText
      .get(label)
      .orElse(edgeCountText.get(label))
      .map(OpenCypherQuery(_, Map.empty))
      .getOrElse(throw new MalformedItem("label is not allowed: " + label))

  def neighborsOut(researcherId: String, window: String, limit: Int): OpenCypherQuery =
    OpenCypherQuery(
      NeighborsOut,
      Map("researcherId" -> text(researcherId), "window" -> text(window), "limit" -> lim(limit))
    )

  def neighborsIn(researcherId: String, window: String, limit: Int): OpenCypherQuery =
    OpenCypherQuery(
      NeighborsIn,
      Map("researcherId" -> text(researcherId), "window" -> text(window), "limit" -> lim(limit))
    )

  def coauthorEdge(edgeId: String): OpenCypherQuery =
    OpenCypherQuery(CoauthorEdgeById, Map("edgeId" -> text(edgeId)))

  def authoredWorks(researcherId: String): OpenCypherQuery =
    OpenCypherQuery(AuthoredWorks, Map("researcherId" -> text(researcherId)))

  /** The template for the paths of exactly `hops` relationships. One constant text per hop count.
    */
  def path(
      fromResearcherId: String,
      toResearcherId: String,
      window: String,
      hops: Int
  ): OpenCypherQuery =
    OpenCypherQuery(
      pathText.getOrElse(
        hops,
        throw new MalformedItem("hops must be 1 to " + maxPathLength + ", was " + hops)
      ),
      Map(
        "fromId" -> text(fromResearcherId),
        "toId" -> text(toResearcherId),
        "window" -> text(window)
      )
    )

  /** Every text this object can ever produce. For tests and review. */
  def allTexts: Set[String] =
    (Set(
      SnapshotRunIds,
      NeighborsOut,
      NeighborsIn,
      CoauthorEdgeById,
      AuthoredWorks
    ) ++ nodeCountText.values ++ edgeCountText.values ++ pathText.values)

  private def text(v: String): ParamValue = {
    if (v.isEmpty) throw new MalformedItem("a query parameter is empty")
    if (v.length > MaxParamChars)
      throw new MalformedItem("a query parameter is longer than " + MaxParamChars + " characters")
    ParamValue.Text(v)
  }

  private def lim(n: Int): ParamValue = {
    if (n < 1 || n > MaxLimit) throw new MalformedItem("limit must be 1 to " + MaxLimit)
    ParamValue.Whole(n.toLong)
  }
}

object CypherTemplates {

  /** No configuration may ask for more hops than this. */
  val AbsoluteMaxHops = 8
  val MaxLimit = 10000
  val MaxParamChars = 1024

  val SnapshotRunIds: String =
    "MATCH (s:DatasetSnapshot) RETURN s.runId AS runId ORDER BY runId"

  private val CoauthorColumns: String =
    "id(e) AS edgeId, id(x) AS fromId, id(y) AS toId, e.window AS window, " +
      "e.jointPublicationCount AS jointPublicationCount, " +
      "e.firstCollaborationYear AS firstCollaborationYear, " +
      "e.lastCollaborationYear AS lastCollaborationYear, " +
      "e.supportingWorkIds AS supportingWorkIds, e.supportingWorkCount AS supportingWorkCount, " +
      "e.evidencePointer AS evidencePointer"

  val NeighborsOut: String =
    "MATCH (x:Researcher)-[e:COAUTHORED_WITH]->(y:Researcher) " +
      "WHERE id(x) = $researcherId AND e.window = $window " +
      "RETURN " + CoauthorColumns + " ORDER BY edgeId LIMIT $limit"

  val NeighborsIn: String =
    "MATCH (x:Researcher)-[e:COAUTHORED_WITH]->(y:Researcher) " +
      "WHERE id(y) = $researcherId AND e.window = $window " +
      "RETURN " + CoauthorColumns + " ORDER BY edgeId LIMIT $limit"

  val CoauthorEdgeById: String =
    "MATCH (x:Researcher)-[e:COAUTHORED_WITH]->(y:Researcher) " +
      "WHERE id(e) = $edgeId " +
      "RETURN " + CoauthorColumns

  val AuthoredWorks: String =
    "MATCH (r:Researcher)-[:AUTHORED]->(w:Work) WHERE id(r) = $researcherId " +
      "RETURN id(w) AS workId ORDER BY workId"

  /** The paths of EXACTLY `hops` relationships, written as an explicit chain (no `*1..k` and no
    * `ORDER BY length(p)`, which would make Neptune enumerate every path before it picks one).
    * Every relationship `r1..rN` is tested against `$window`. The reader asks for 1, 2, ... k hops
    * in that order and stops at the first answer, so the shortest path is the one it returns. Each
    * hop count is its own constant text.
    */
  private def pathTemplate(hops: Int): String = {
    val nodeVars = "a" :: (1 until hops).map("n" + _).toList ::: List("b")
    val chain = (1 to hops)
      .map { i =>
        val to = if (i == hops) "(b:Researcher)" else "(n" + i + ":Researcher)"
        "-[r" + i + ":COAUTHORED_WITH]-" + to
      }
      .mkString("(a:Researcher)", "", "")
    val windows = (1 to hops).map(i => "r" + i + ".window = $window").mkString(" AND ")
    "MATCH " + chain + " WHERE id(a) = $fromId AND id(b) = $toId AND " + windows + " " +
      "RETURN [" + nodeVars.map("id(" + _ + ")").mkString(", ") + "] AS researcherIds, [" +
      (1 to hops).map("id(r" + _ + ")").mkString(", ") + "] AS edgeIds LIMIT 1"
  }

  /** Words that would write. No template may contain one. */
  val WriteWords: List[String] =
    List("CREATE", "MERGE", "DELETE", "DETACH", "SET", "REMOVE", "DROP", "CALL", "LOAD", "FOREACH")
}
