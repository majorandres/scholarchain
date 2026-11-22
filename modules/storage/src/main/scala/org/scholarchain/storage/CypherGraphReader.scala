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
        case ParamValue.Text(s)      => ujson.Str(s)
        case ParamValue.Whole(n)     => ujson.Num(n.toDouble)
        case ParamValue.TextList(vs) => ujson.Arr.from(vs.map(ujson.Str(_)))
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

  // ------------------------------------------------------------------------ phase 9 reads

  private type Row = Map[String, ujson.Value]

  private def optWhole(r: Row, n: String): Option[Long] = r.get(n) match {
    case Some(ujson.Num(d)) if d.isWhole => Some(d.toLong)
    case Some(ujson.Null) | None         => None
    case other => throw new MalformedItem("column " + n + " is not a whole number: " + other)
  }

  private def flag(r: Row, n: String): Boolean = r.get(n) match {
    case Some(ujson.Bool(b))     => b
    case Some(ujson.Null) | None => false
    case other => throw new MalformedItem("column " + n + " is not a boolean: " + other)
  }

  private def decimalOf(r: Row, n: String): BigDecimal = r.get(n) match {
    case Some(ujson.Num(d)) => if (d.isWhole) BigDecimal(d.toLong) else BigDecimal.decimal(d)
    case other              => throw new MalformedItem("column " + n + " is not a number: " + other)
  }

  /** A stored property as text, for the shared decoders. A missing, null or empty one is `None`. */
  private def raw(r: Row): String => Option[String] =
    n =>
      r.get(n) match {
        case Some(ujson.Str(s)) if s.nonEmpty => Some(s)
        case Some(ujson.Num(d))  => Some(if (d.isWhole) d.toLong.toString else d.toString)
        case Some(ujson.Bool(b)) => Some(b.toString)
        case _                   => None
      }

  private def names(r: Row): (String, String, Boolean) =
    (str(r, "researcherId"), optStr(r, "displayName").getOrElse(""), flag(r, "resolved"))

  private def strings(r: Row, n: String): List[String] = r.get(n) match {
    case Some(ujson.Arr(items)) =>
      items.toList.map {
        case ujson.Str(s) => s
        case other        => throw new MalformedItem("column " + n + " has a non-string: " + other)
      }
    case Some(ujson.Null) | None => Nil
    case other => throw new MalformedItem("column " + n + " is not a list: " + other)
  }

  def snapshots(): List[SnapshotInfo] =
    rows(templates.snapshotInfo).map { r =>
      SnapshotInfo(
        str(r, "runId"),
        optStr(r, "datasetSnapshot"),
        optStr(r, "graphVersion"),
        optStr(r, "metricVersion"),
        optStr(r, "exportVersion")
      )
    }

  def researchersByNameKey(key: String, limit: Int): List[NameCandidate] = {
    val direct = rows(templates.nameDirect(key, limit)).flatMap { r =>
      val (id, name, resolved) = names(r)
      def hit(p: NameProperty) =
        GraphReads.NameHit(
          id,
          name,
          resolved,
          NameMatch(MatchVia.Direct, p, 0L, None, Nil)
        )
      (if (flag(r, "byNameKey")) List(hit(NameProperty.NameKey)) else Nil) ++
        (if (flag(r, "byBaseNameKey")) List(hit(NameProperty.BaseNameKey)) else Nil)
    }
    def mention(q: OpenCypherQuery, p: NameProperty): List[GraphReads.NameHit] =
      rows(q).map { r =>
        val (id, name, resolved) = names(r)
        GraphReads.NameHit(
          id,
          name,
          resolved,
          NameMatch(
            MatchVia.ByMention,
            p,
            whole(r, "mentionHits"),
            optStr(r, "firstMentionId"),
            strings(r, "matchPaths").distinct.sorted
          )
        )
      }
    val byName = mention(templates.nameMentionsByNameKey(key, limit), NameProperty.NameKey)
    val byBase = mention(templates.nameMentionsByBaseNameKey(key, limit), NameProperty.BaseNameKey)
    GraphReads.assemble(direct ++ byName ++ byBase, limit)
  }

  private def affiliation(r: Row): Affiliation =
    Affiliation(
      str(r, "institutionId"),
      optStr(r, "name"),
      optStr(r, "country"),
      whole(r, "affiliationRecordCount")
    )

  def researcherProfile(researcherId: String, affiliationLimit: Int): Option[ResearcherProfile] = {
    GraphReads.checkLimit(affiliationLimit)
    rows(templates.profile(researcherId)).headOption.map { r =>
      val affs = rows(templates.affiliations(researcherId, affiliationLimit)).map(affiliation)
      GraphReads.profile(
        str(r, "researcherId"),
        raw(r),
        templates.windows,
        GraphReads.orderAffiliations(affs, affiliationLimit)
      )
    }
  }

  def topResearchers(metric: String, window: String, k: Int): List[RankedResearcher] = {
    val stem = GraphReads.rankingStem(metric)
    val found = rows(templates.ranking(metric, window, k)).map { r =>
      val (id, name, resolved) = names(r)
      (id, name, resolved, decimalOf(r, "value"))
    }
    GraphReads.rank(found, stem, window, k)
  }

  def strongestCoauthors(researcherId: String, window: String, k: Int): List[CoauthorNeighbor] = {
    val out = rows(templates.strongestOut(researcherId, window, k)).map(edge)
    val in = rows(templates.strongestIn(researcherId, window, k)).map(edge)
    (out ++ in)
      .groupBy(_.edgeId)
      .values
      .map(_.head)
      .toList
      .sortBy(GraphReads.strongestOrder)
      .take(k)
      .map(e =>
        CoauthorNeighbor(if (e.researcherA == researcherId) e.researcherB else e.researcherA, e)
      )
  }

  def largestTeams(researcherId: String, window: String, k: Int): List[TeamWork] =
    rows(templates.largestTeams(researcherId, window, k))
      .map(r =>
        TeamWork(
          str(r, "workId"),
          optStr(r, "title").getOrElse(""),
          optWhole(r, "year").map(_.toInt),
          whole(r, "teamSize")
        )
      )
      .sortBy(GraphReads.teamOrder)
      .take(k)

  private def group(
      q: OpenCypherQuery,
      groupId: String,
      window: String,
      limit: Int
  ): GroupView = {
    val rs = rows(q)
    GraphReads.groupView(
      groupId,
      window,
      rs.headOption.flatMap(optWhole(_, "size")),
      rs.map(r => GroupMember(str(r, "researcherId"), optStr(r, "displayName").getOrElse(""))),
      limit
    )
  }

  def componentMembers(componentId: String, window: String, limit: Int): GroupView =
    group(
      templates.componentMembers(componentId, window, GraphReads.probe(limit)),
      componentId,
      window,
      limit
    )

  def communityMembers(communityId: String, window: String, limit: Int): GroupView =
    group(
      templates.communityMembers(communityId, window, GraphReads.probe(limit)),
      communityId,
      window,
      limit
    )

  def crossCommunityEdges(
      communityA: String,
      communityB: String,
      window: String,
      sampleLimit: Int
  ): CrossCommunityEdges = {
    val n = rows(templates.crossCount(communityA, communityB, window)).headOption
      .map(whole(_, "c"))
      .getOrElse(0L)
    val sample =
      if (n == 0L) Nil
      else {
        val out = rows(templates.crossSampleOut(communityA, communityB, window, sampleLimit))
        val in = rows(templates.crossSampleIn(communityA, communityB, window, sampleLimit))
        (out ++ in)
          .map(edge)
          .groupBy(_.edgeId)
          .values
          .map(_.head)
          .toList
          .sortBy(GraphReads.strongestOrder)
          .take(sampleLimit)
      }
    CrossCommunityEdges(communityA, communityB, window, n, sample)
  }

  def neighboringCommunities(communityId: String, window: String, k: Int): List[NeighborCommunity] =
    rows(templates.neighborCommunities(communityId, window, k))
      .map(r => NeighborCommunity(str(r, "communityId"), whole(r, "edgeCount")))
      .sortBy(GraphReads.neighborOrder)
      .take(k)

  private def named(rs: List[Row]): List[NamedEntity] =
    rs.map(r =>
      NamedEntity(
        str(r, "entityId"),
        optStr(r, "name").getOrElse(""),
        optWhole(r, "matchRank").contains(0L),
        optStr(r, "country")
      )
    )

  def findTopics(name: String, limit: Int): List[NamedEntity] =
    named(rows(templates.findTopics(name, limit))).sortBy(GraphReads.namedOrder).take(limit)

  def findInstitutions(name: String, limit: Int): List[NamedEntity] =
    named(rows(templates.findInstitutions(name, limit))).sortBy(GraphReads.namedOrder).take(limit)

  def researchersAtInstitution(institutionId: String, limit: Int): List[AffiliatedResearcher] =
    rows(templates.researchersAtInstitution(institutionId, limit))
      .map(r =>
        AffiliatedResearcher(
          str(r, "researcherId"),
          optStr(r, "displayName").getOrElse(""),
          whole(r, "affiliationRecordCount")
        )
      )
      .sortBy(GraphReads.affiliatedOrder)
      .take(limit)

  def researchersWithTopic(topicId: String, window: String, limit: Int): List[TopicResearcher] =
    rows(templates.researchersWithTopic(topicId, window, limit))
      .map(r =>
        TopicResearcher(
          str(r, "researcherId"),
          optStr(r, "displayName").getOrElse(""),
          whole(r, "workCount")
        )
      )
      .sortBy(GraphReads.topicResearcherOrder)
      .take(limit)

  def worksByIds(workIds: Set[String]): List[WorkSupport] =
    if (GraphReads.checkIds(workIds).isEmpty) Nil
    else
      rows(templates.worksByIds(workIds))
        .map(r =>
          WorkSupport(
            str(r, "workId"),
            optStr(r, "title").getOrElse(""),
            optWhole(r, "year").map(_.toInt),
            optWhole(r, "teamSize"),
            optStr(r, "venueId")
          )
        )
        .sortBy(_.workId)

  // ------------------------------------------------------------------------ phase 10 reads

  override def node(id: String): Option[GraphNode] =
    if (!GraphNodes.plausible(id)) None
    else
      rows(templates.node(id)).headOption.flatMap { r =>
        // the first label that is a graph API node type; a TextChunk or an unlabelled row is no node
        strings(r, "labels").find(GraphNodes.Labels.contains).map { label =>
          GraphNodes.decode(str(r, "nodeId"), label, raw(r), templates.windows)
        }
      }

  override def neighborsPage(
      nodeId: String,
      edgeType: NeighborEdgeType,
      window: String,
      afterEdgeId: Option[String],
      limit: Int
  ): NeighborPage = {
    val probe = GraphPages.check(nodeId, afterEdgeId, limit)
    val found: List[NeighborEdge] = edgeType match {
      case NeighborEdgeType.Coauthored =>
        val out = rows(templates.neighborsPageCoauthorOut(nodeId, window, afterEdgeId, probe))
        val in = rows(templates.neighborsPageCoauthorIn(nodeId, window, afterEdgeId, probe))
        (out ++ in).map(r => GraphPages.coauthorNeighbor(nodeId, edge(r)))
      case NeighborEdgeType.Authored =>
        val out = rows(templates.neighborsPageAuthoredOut(nodeId, window, afterEdgeId, probe))
        val in = rows(templates.neighborsPageAuthoredIn(nodeId, window, afterEdgeId, probe))
        (out ++ in).map { r =>
          GraphPages.authoredNeighbor(
            str(r, "edgeId"),
            str(r, "fromId"),
            str(r, "toId"),
            nodeId,
            GraphPages.authoredEdge(raw(r))
          )
        }
    }
    GraphPages.page(nodeId, edgeType, window, afterEdgeId, found, limit)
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
