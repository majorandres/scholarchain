package org.scholarchain.storage

import org.scholarchain.core.TimeWindow

/** Every openCypher text the graph reader can send (phase-07 L6, phase-09 Q5). The texts are
  * constants: they are built once, from this file, from the allowlist of core `graphLabel`s, from
  * the closed ranking allowlists of [[GraphReads]], from the configured window labels
  * (`spark.windows`, each checked to be a safe identifier) and from the one configured bound
  * `algorithms.bridge.maxPathLength`. No caller value is ever put into a text. Caller values travel
  * only in `parameters` of `ExecuteOpenCypherQuery`. A label, a hop count and a property name
  * cannot be parameters in openCypher, so each has its own constant template, and a value that is
  * not on the allowlist is refused before any query is built.
  *
  * Only `MATCH ... RETURN` reads exist here. A test checks that no template holds a write keyword.
  * Every Phase 9 template has a `LIMIT`, and none walks more than the two relationships of
  * `researchersWithTopic`.
  *
  * Neptune ID rule (L6, orchestrator-verified in the Neptune openCypher data model page): vertex
  * and edge IDs loaded through Gremlin CSV are Strings, and openCypher matches them with `id(n)`.
  *
  * @param windowRanges
  *   the configured windows (`spark.windows`). Empty gives no window-dependent template, and every
  *   window is refused by the Phase 9 reads.
  */
final class CypherTemplates(
    val maxPathLength: Int,
    windowRanges: Map[String, TimeWindow] = Map.empty
) {
  import CypherTemplates._

  require(
    maxPathLength >= 1 && maxPathLength <= AbsoluteMaxHops,
    "maxPathLength must be 1 to " + AbsoluteMaxHops + ", was " + maxPathLength
  )

  /** The configured windows. Their labels are safe identifiers (checked here). */
  val windows: GraphWindows = new GraphWindows(windowRanges)

  private val nodeCountText: Map[String, String] =
    GraphLabels.nodeLabels.map(l => l -> ("MATCH (n:" + l + ") RETURN count(n) AS c")).toMap
  private val edgeCountText: Map[String, String] =
    GraphLabels.edgeLabels
      .map(l => l -> ("MATCH ()-[r:" + l + "]->() RETURN count(r) AS c"))
      .toMap
  private val pathText: Map[Int, String] =
    (1 to maxPathLength).map(h => h -> pathTemplate(h)).toMap

  private val labels: List[String] = windows.labels

  private val profileTexts: String = profileText(labels)
  private val nodeText: String = nodeTextOf(GraphNodes.columns(windows))
  private val rankingTexts: Map[(String, String), String] =
    (for {
      stem <- GraphReads.RankingStems
      l <- labels
    } yield (stem, l) -> rankingText(stem, l)).toMap
  private val componentTexts: Map[String, String] =
    labels.map(l => l -> groupMembersText("componentId", "componentSize", l)).toMap
  private val communityTexts: Map[String, String] =
    labels.map(l => l -> groupMembersText("communityId", "communitySize", l)).toMap
  private val crossCountTexts: Map[String, String] =
    labels.map(l => l -> crossCountText(l)).toMap
  private val crossSampleOutTexts: Map[String, String] =
    labels.map(l => l -> crossSampleText(l, "$communityA", "$communityB")).toMap
  private val crossSampleInTexts: Map[String, String] =
    labels.map(l => l -> crossSampleText(l, "$communityB", "$communityA")).toMap
  private val neighborCommunityTexts: Map[String, String] =
    labels.map(l => l -> neighborCommunityText(l)).toMap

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

  // ------------------------------------------------------------------------ phase 9 reads

  def snapshotInfo: OpenCypherQuery = OpenCypherQuery(SnapshotInfo, Map.empty)

  /** Researchers whose own `nameKey` or `baseNameKey` equals the key. */
  def nameDirect(key: String, limit: Int): OpenCypherQuery =
    OpenCypherQuery(NameDirect, Map("key" -> text(key), "limit" -> lim(limit)))

  /** Mentions with this `nameKey`, grouped by the researcher they resolve to. */
  def nameMentionsByNameKey(key: String, limit: Int): OpenCypherQuery =
    OpenCypherQuery(NameMentionsByNameKey, Map("key" -> text(key), "limit" -> lim(limit)))

  /** Mentions with this `baseNameKey`, grouped by the researcher they resolve to. */
  def nameMentionsByBaseNameKey(key: String, limit: Int): OpenCypherQuery =
    OpenCypherQuery(NameMentionsByBaseNameKey, Map("key" -> text(key), "limit" -> lim(limit)))

  def profile(researcherId: String): OpenCypherQuery =
    OpenCypherQuery(profileTexts, Map("researcherId" -> text(researcherId)))

  def affiliations(researcherId: String, limit: Int): OpenCypherQuery =
    OpenCypherQuery(
      Affiliations,
      Map("researcherId" -> text(researcherId), "limit" -> lim(limit))
    )

  /** The ranking template of one allowed stem (or metric name) in one configured window. */
  def ranking(metric: String, window: String, k: Int): OpenCypherQuery = {
    val stem = GraphReads.rankingStem(metric)
    OpenCypherQuery(
      rankingTexts.getOrElse(
        (stem, window),
        throw new MalformedItem("window is not allowed: " + window)
      ),
      Map("limit" -> lim(k))
    )
  }

  def strongestOut(researcherId: String, window: String, k: Int): OpenCypherQuery =
    OpenCypherQuery(
      StrongestOut,
      Map("researcherId" -> text(researcherId), "window" -> text(window), "limit" -> lim(k))
    )

  def strongestIn(researcherId: String, window: String, k: Int): OpenCypherQuery =
    OpenCypherQuery(
      StrongestIn,
      Map("researcherId" -> text(researcherId), "window" -> text(window), "limit" -> lim(k))
    )

  def largestTeams(researcherId: String, window: String, k: Int): OpenCypherQuery = {
    val range = windows.range(window)
    OpenCypherQuery(
      LargestTeams,
      Map(
        "researcherId" -> text(researcherId),
        "startYear" -> ParamValue.Whole(range.startYear.toLong),
        "endYear" -> ParamValue.Whole(range.endYear.toLong),
        "limit" -> lim(k)
      )
    )
  }

  def componentMembers(componentId: String, window: String, limit: Int): OpenCypherQuery =
    OpenCypherQuery(
      byWindow(componentTexts, window),
      Map("groupId" -> text(componentId), "limit" -> lim(limit))
    )

  def communityMembers(communityId: String, window: String, limit: Int): OpenCypherQuery =
    OpenCypherQuery(
      byWindow(communityTexts, window),
      Map("groupId" -> text(communityId), "limit" -> lim(limit))
    )

  private def twoCommunities(a: String, b: String): Map[String, ParamValue] = {
    if (a == b) throw new MalformedItem("two different communities are needed")
    Map("communityA" -> text(a), "communityB" -> text(b))
  }

  def crossCount(a: String, b: String, window: String): OpenCypherQuery =
    OpenCypherQuery(
      byWindow(crossCountTexts, window),
      twoCommunities(a, b) + ("window" -> text(window))
    )

  /** Edges stored from a member of A to a member of B. */
  def crossSampleOut(a: String, b: String, window: String, limit: Int): OpenCypherQuery =
    OpenCypherQuery(
      byWindow(crossSampleOutTexts, window),
      twoCommunities(a, b) + ("window" -> text(window)) + ("limit" -> lim(limit))
    )

  /** Edges stored from a member of B to a member of A. */
  def crossSampleIn(a: String, b: String, window: String, limit: Int): OpenCypherQuery =
    OpenCypherQuery(
      byWindow(crossSampleInTexts, window),
      twoCommunities(a, b) + ("window" -> text(window)) + ("limit" -> lim(limit))
    )

  def neighborCommunities(communityId: String, window: String, k: Int): OpenCypherQuery =
    OpenCypherQuery(
      byWindow(neighborCommunityTexts, window),
      Map("communityId" -> text(communityId), "window" -> text(window), "limit" -> lim(k))
    )

  def findTopics(name: String, limit: Int): OpenCypherQuery =
    OpenCypherQuery(
      FindTopics,
      Map("needle" -> text(GraphReads.needle(name)), "limit" -> lim(limit))
    )

  def findInstitutions(name: String, limit: Int): OpenCypherQuery =
    OpenCypherQuery(
      FindInstitutions,
      Map("needle" -> text(GraphReads.needle(name)), "limit" -> lim(limit))
    )

  def researchersAtInstitution(institutionId: String, limit: Int): OpenCypherQuery =
    OpenCypherQuery(
      ResearchersAtInstitution,
      Map("institutionId" -> text(institutionId), "limit" -> lim(limit))
    )

  def researchersWithTopic(topicId: String, window: String, limit: Int): OpenCypherQuery = {
    val range = windows.range(window)
    OpenCypherQuery(
      ResearchersWithTopic,
      Map(
        "topicId" -> text(topicId),
        "startYear" -> ParamValue.Whole(range.startYear.toLong),
        "endYear" -> ParamValue.Whole(range.endYear.toLong),
        "limit" -> lim(limit)
      )
    )
  }

  def worksByIds(workIds: Set[String]): OpenCypherQuery = {
    val ids = GraphReads.checkIds(workIds)
    if (ids.isEmpty) throw new MalformedItem("no work IDs given")
    ids.foreach(text)
    OpenCypherQuery(
      WorksByIds,
      Map("workIds" -> ParamValue.TextList(ids), "limit" -> lim(ids.size))
    )
  }

  // ------------------------------------------------------------------------ phase 10 reads

  /** One vertex by ID, any label: the ID, its labels, and every allowlisted display property of
    * every label ([[GraphNodes]]). A property the vertex does not have is null. The text is the
    * same for every ID.
    */
  def node(nodeId: String): OpenCypherQuery =
    OpenCypherQuery(nodeText, Map("nodeId" -> text(nodeId)))

  /** The cursor parameter. No cursor is the empty string, which sorts before every edge ID. */
  private def after(afterEdgeId: Option[String]): ParamValue =
    afterEdgeId.map(text).getOrElse(ParamValue.Text(""))

  private def coauthorPage(
      q: String,
      nodeId: String,
      window: String,
      afterEdgeId: Option[String],
      limit: Int
  ): OpenCypherQuery = {
    this.windows.range(window)
    OpenCypherQuery(
      q,
      Map(
        "nodeId" -> text(nodeId),
        "window" -> text(window),
        "afterEdgeId" -> after(afterEdgeId),
        "limit" -> lim(limit)
      )
    )
  }

  private def authoredPage(
      q: String,
      nodeId: String,
      window: String,
      afterEdgeId: Option[String],
      limit: Int
  ): OpenCypherQuery = {
    val range = this.windows.range(window)
    OpenCypherQuery(
      q,
      Map(
        "nodeId" -> text(nodeId),
        "startYear" -> ParamValue.Whole(range.startYear.toLong),
        "endYear" -> ParamValue.Whole(range.endYear.toLong),
        "afterEdgeId" -> after(afterEdgeId),
        "limit" -> lim(limit)
      )
    )
  }

  /** `COAUTHORED_WITH` edges stored from this researcher, after the cursor, in edge ID order. */
  def neighborsPageCoauthorOut(
      nodeId: String,
      window: String,
      afterEdgeId: Option[String],
      limit: Int
  ): OpenCypherQuery = coauthorPage(NeighborsPageCoauthorOut, nodeId, window, afterEdgeId, limit)

  /** `COAUTHORED_WITH` edges stored into this researcher. */
  def neighborsPageCoauthorIn(
      nodeId: String,
      window: String,
      afterEdgeId: Option[String],
      limit: Int
  ): OpenCypherQuery = coauthorPage(NeighborsPageCoauthorIn, nodeId, window, afterEdgeId, limit)

  /** `AUTHORED` edges of this researcher, to works, with the edge year in the window's range. */
  def neighborsPageAuthoredOut(
      nodeId: String,
      window: String,
      afterEdgeId: Option[String],
      limit: Int
  ): OpenCypherQuery = authoredPage(NeighborsPageAuthoredOut, nodeId, window, afterEdgeId, limit)

  /** `AUTHORED` edges into this work, from researchers, with the edge year in the window's range.
    */
  def neighborsPageAuthoredIn(
      nodeId: String,
      window: String,
      afterEdgeId: Option[String],
      limit: Int
  ): OpenCypherQuery = authoredPage(NeighborsPageAuthoredIn, nodeId, window, afterEdgeId, limit)

  /** The Phase 10 templates only. */
  def phase10Texts: Set[String] =
    Set(
      nodeText,
      NeighborsPageCoauthorOut,
      NeighborsPageCoauthorIn,
      NeighborsPageAuthoredOut,
      NeighborsPageAuthoredIn
    )

  /** Every text this object can ever produce. For tests and review. */
  def allTexts: Set[String] =
    (Set(
      SnapshotRunIds,
      NeighborsOut,
      NeighborsIn,
      CoauthorEdgeById,
      AuthoredWorks
    ) ++ nodeCountText.values ++ edgeCountText.values ++ pathText.values) ++ phase9Texts ++
      phase10Texts

  /** The Phase 9 templates only. */
  def phase9Texts: Set[String] =
    (Set(
      SnapshotInfo,
      NameDirect,
      NameMentionsByNameKey,
      NameMentionsByBaseNameKey,
      profileTexts,
      Affiliations,
      StrongestOut,
      StrongestIn,
      LargestTeams,
      FindTopics,
      FindInstitutions,
      ResearchersAtInstitution,
      ResearchersWithTopic,
      WorksByIds
    ) ++ rankingTexts.values ++ componentTexts.values ++ communityTexts.values ++
      crossCountTexts.values ++ crossSampleOutTexts.values ++ crossSampleInTexts.values ++
      neighborCommunityTexts.values)

  private def byWindow(m: Map[String, String], window: String): String =
    m.getOrElse(window, throw new MalformedItem("window is not allowed: " + window))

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

  // ---------------------------------------------------------------------- phase 9 constants

  val SnapshotInfo: String =
    "MATCH (s:DatasetSnapshot) RETURN s.runId AS runId, s.datasetSnapshot AS datasetSnapshot, " +
      "s.graphVersion AS graphVersion, s.metricVersion AS metricVersion, " +
      "s.exportVersion AS exportVersion ORDER BY runId LIMIT 100"

  /** `r.nameKey = $key AS byNameKey` is null when the vertex has no such property, which the reader
    * reads as false. A vertex without the property never matches the WHERE.
    */
  val NameDirect: String =
    "MATCH (r:Researcher) WHERE r.nameKey = $key OR r.baseNameKey = $key " +
      "RETURN id(r) AS researcherId, r.displayName AS displayName, r.resolved AS resolved, " +
      "r.nameKey = $key AS byNameKey, r.baseNameKey = $key AS byBaseNameKey " +
      "ORDER BY researcherId LIMIT $limit"

  private def nameMentions(prop: String): String =
    "MATCH (m:AuthorMention)-[rt:RESOLVES_TO]->(r:Researcher) WHERE m." + prop + " = $key " +
      "RETURN id(r) AS researcherId, r.displayName AS displayName, r.resolved AS resolved, " +
      "count(m) AS mentionHits, min(id(m)) AS firstMentionId, " +
      "collect(DISTINCT rt.matchPath) AS matchPaths ORDER BY researcherId LIMIT $limit"

  val NameMentionsByNameKey: String = nameMentions("nameKey")
  val NameMentionsByBaseNameKey: String = nameMentions("baseNameKey")

  val Affiliations: String =
    "MATCH (r:Researcher)-[a:AFFILIATED_WITH]->(i:Institution) WHERE id(r) = $researcherId " +
      "RETURN id(i) AS institutionId, i.name AS name, i.country AS country, " +
      "a.affiliationRecordCount AS affiliationRecordCount " +
      "ORDER BY affiliationRecordCount DESC, institutionId LIMIT $limit"

  /** One text for every configured window: the scalar properties, then every stem of every window,
    * each aliased by its property name.
    */
  private[storage] def profileText(labels: List[String]): String = {
    val windowCols = for {
      l <- labels
      s <- GraphReads.WindowStems
    } yield {
      val p = GraphReads.property(s, l)
      "r." + p + " AS " + p
    }
    val cols = List(
      "id(r) AS researcherId",
      "r.displayName AS displayName",
      "r.resolved AS resolved",
      "r.mentionCount AS mentionCount",
      "r.hasResearcherRecord AS hasResearcherRecord",
      "r.externalIds AS externalIds",
      "r.nameKey AS nameKey",
      "r.baseNameKey AS baseNameKey",
      "r.graphVersion AS graphVersion",
      "r.runId AS runId"
    ) ++ windowCols
    "MATCH (r:Researcher) WHERE id(r) = $researcherId RETURN " + cols.mkString(", ") + " LIMIT 1"
  }

  /** One text per allowed (stem, window label). The property name is built from two allowlisted
    * words. Rows without the property are not ranked (`IS NOT NULL`), because a null would sort
    * first in a descending order.
    */
  private[storage] def rankingText(stem: String, label: String): String = {
    val p = GraphReads.property(stem, label)
    "MATCH (r:Researcher) WHERE r." + p + " IS NOT NULL " +
      "RETURN id(r) AS researcherId, r.displayName AS displayName, r.resolved AS resolved, " +
      "r." + p + " AS value ORDER BY value DESC, researcherId LIMIT $limit"
  }

  val StrongestOut: String =
    "MATCH (x:Researcher)-[e:COAUTHORED_WITH]->(y:Researcher) " +
      "WHERE id(x) = $researcherId AND e.window = $window " +
      "RETURN " + CoauthorColumns + " ORDER BY jointPublicationCount DESC, edgeId LIMIT $limit"

  val StrongestIn: String =
    "MATCH (x:Researcher)-[e:COAUTHORED_WITH]->(y:Researcher) " +
      "WHERE id(y) = $researcherId AND e.window = $window " +
      "RETURN " + CoauthorColumns + " ORDER BY jointPublicationCount DESC, edgeId LIMIT $limit"

  /** The window is a year range in two parameters. A work without a year compares null and is
    * dropped, as Phase 6 puts it in no window.
    */
  val LargestTeams: String =
    "MATCH (r:Researcher)-[:AUTHORED]->(w:Work) WHERE id(r) = $researcherId " +
      "AND w.year >= $startYear AND w.year <= $endYear AND w.teamSize IS NOT NULL " +
      "RETURN id(w) AS workId, w.title AS title, w.year AS year, w.teamSize AS teamSize " +
      "ORDER BY teamSize DESC, workId LIMIT $limit"

  private[storage] def groupMembersText(idStem: String, sizeStem: String, label: String): String = {
    val idp = GraphReads.property(idStem, label)
    val sizep = GraphReads.property(sizeStem, label)
    "MATCH (r:Researcher) WHERE r." + idp + " = $groupId " +
      "RETURN id(r) AS researcherId, r.displayName AS displayName, r." + sizep + " AS size " +
      "ORDER BY researcherId LIMIT $limit"
  }

  /** Edges between two communities, either stored direction (the pattern has no arrow). */
  private[storage] def crossCountText(label: String): String = {
    val p = GraphReads.property("communityId", label)
    "MATCH (x:Researcher)-[e:COAUTHORED_WITH]-(y:Researcher) " +
      "WHERE x." + p + " = $communityA AND y." + p + " = $communityB AND e.window = $window " +
      "RETURN count(e) AS c LIMIT 1"
  }

  /** The sample keeps the stored direction, so the edge is read as the other reads read it: `x` is
    * the first parameter's community.
    */
  private[storage] def crossSampleText(
      label: String,
      fromParam: String,
      toParam: String
  ): String = {
    val p = GraphReads.property("communityId", label)
    "MATCH (x:Researcher)-[e:COAUTHORED_WITH]->(y:Researcher) " +
      "WHERE x." + p + " = " + fromParam + " AND y." + p + " = " + toParam +
      " AND e.window = $window " +
      "RETURN " + CoauthorColumns + " ORDER BY jointPublicationCount DESC, edgeId LIMIT $limit"
  }

  /** Undirected, so each edge from a member of the community to an outsider counts once. */
  private[storage] def neighborCommunityText(label: String): String = {
    val p = GraphReads.property("communityId", label)
    "MATCH (x:Researcher)-[e:COAUTHORED_WITH]-(y:Researcher) " +
      "WHERE x." + p + " = $communityId AND y." + p + " <> $communityId AND e.window = $window " +
      "RETURN y." + p + " AS communityId, count(e) AS edgeCount " +
      "ORDER BY edgeCount DESC, communityId LIMIT $limit"
  }

  /** Equality and containment on the lower-cased name; `$needle` is lower-cased by the reader. */
  val FindTopics: String =
    "MATCH (t:Topic) WHERE toLower(t.name) CONTAINS $needle " +
      "RETURN id(t) AS entityId, t.name AS name, " +
      "CASE WHEN toLower(t.name) = $needle THEN 0 ELSE 1 END AS matchRank " +
      "ORDER BY matchRank, name, entityId LIMIT $limit"

  val FindInstitutions: String =
    "MATCH (i:Institution) WHERE toLower(i.name) CONTAINS $needle " +
      "RETURN id(i) AS entityId, i.name AS name, i.country AS country, " +
      "CASE WHEN toLower(i.name) = $needle THEN 0 ELSE 1 END AS matchRank " +
      "ORDER BY matchRank, name, entityId LIMIT $limit"

  val ResearchersAtInstitution: String =
    "MATCH (r:Researcher)-[a:AFFILIATED_WITH]->(i:Institution) WHERE id(i) = $institutionId " +
      "RETURN id(r) AS researcherId, r.displayName AS displayName, " +
      "a.affiliationRecordCount AS affiliationRecordCount " +
      "ORDER BY affiliationRecordCount DESC, researcherId LIMIT $limit"

  val ResearchersWithTopic: String =
    "MATCH (r:Researcher)-[:AUTHORED]->(w:Work)-[:HAS_TOPIC]->(t:Topic) " +
      "WHERE id(t) = $topicId AND w.year >= $startYear AND w.year <= $endYear " +
      "RETURN id(r) AS researcherId, r.displayName AS displayName, " +
      "count(DISTINCT w) AS workCount ORDER BY workCount DESC, researcherId LIMIT $limit"

  val WorksByIds: String =
    "MATCH (w:Work) WHERE id(w) IN $workIds " +
      "RETURN id(w) AS workId, w.title AS title, w.year AS year, w.teamSize AS teamSize, " +
      "w.venueId AS venueId ORDER BY workId LIMIT $limit"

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

  // ---------------------------------------------------------------------- phase 10 constants

  /** The node template: the allowlisted display properties of every label as columns, each aliased
    * by its property name. Built from [[GraphNodes]] and the configured window labels, so it holds
    * no caller value.
    */
  private[storage] def nodeTextOf(columns: List[String]): String =
    "MATCH (n) WHERE id(n) = $nodeId RETURN id(n) AS nodeId, labels(n) AS labels, " +
      columns.map(c => "n." + c + " AS " + c).mkString(", ") + " LIMIT 1"

  private val AuthoredColumns: String =
    "id(e) AS edgeId, id(x) AS fromId, id(y) AS toId, e.position AS position, " +
      "e.year AS year, e.mentionCount AS mentionCount, e.resolved AS resolved"

  private def coauthorPageText(end: String): String =
    "MATCH (x:Researcher)-[e:COAUTHORED_WITH]->(y:Researcher) " +
      "WHERE id(" + end + ") = $nodeId AND e.window = $window AND id(e) > $afterEdgeId " +
      "RETURN " + CoauthorColumns + " ORDER BY edgeId LIMIT $limit"

  private def authoredPageText(end: String): String =
    "MATCH (x:Researcher)-[e:AUTHORED]->(y:Work) " +
      "WHERE id(" + end + ") = $nodeId AND e.year >= $startYear AND e.year <= $endYear " +
      "AND id(e) > $afterEdgeId RETURN " + AuthoredColumns + " ORDER BY edgeId LIMIT $limit"

  val NeighborsPageCoauthorOut: String = coauthorPageText("x")
  val NeighborsPageCoauthorIn: String = coauthorPageText("y")
  val NeighborsPageAuthoredOut: String = authoredPageText("x")
  val NeighborsPageAuthoredIn: String = authoredPageText("y")

  /** Words that would write. No template may contain one. */
  val WriteWords: List[String] =
    List("CREATE", "MERGE", "DELETE", "DETACH", "SET", "REMOVE", "DROP", "CALL", "LOAD", "FOREACH")
}
