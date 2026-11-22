package org.scholarchain.storage.fake

import org.scholarchain.core.{Ids, NodeType}
import org.scholarchain.storage._

import scala.collection.mutable

/** The Phase 9 runtime reads of [[FileGraph]] (Q5). The file-backed graph keeps no properties in
  * memory, by design, so every read streams the loaded CSV files, once per pass, and keeps only
  * what the answer needs (a bounded top list, a set of IDs). Columns are read by header name. An
  * empty cell is a missing property: such a vertex never matches a key and is never dropped.
  * Nothing here writes.
  *
  * What each read costs on the r4 export is measured and reported by the Phase 9 wave 1 smoke
  * (`p9-w1-r4-smoke.log`); the passes are listed on each method.
  */
private[fake] trait FileGraphReads extends GraphReader {

  /** The configured windows (`spark.windows`). */
  protected def windows: GraphWindows

  /** Streams the data rows of the loaded files that hold `label`; `f` returns false to stop. */
  protected def scanLabel(kind: GraphLoadKind, label: String)(
      f: (Map[String, Int], Array[String]) => Boolean
  ): Unit

  /** Runs one read under the graph's lock and, when a timeout is set, its deadline. A read that
    * runs past it throws [[GraphTimeout]].
    */
  protected def guarded[A](body: => A): A

  private def cell(n: Map[String, Int], c: Array[String], name: String): Option[String] =
    n.get(name).map(c(_)).filter(_.nonEmpty)

  private def idOf(n: Map[String, Int], c: Array[String]): String = c(n("~id"))

  private def edgeOf(n: Map[String, Int], c: Array[String]): CoauthorEdge =
    GremlinCsv.coauthorEdge(c(n("~id")), c(n("~from")), c(n("~to")), name => cell(n, c, name))

  private def inYears(
      n: Map[String, Int],
      c: Array[String],
      range: org.scholarchain.core.TimeWindow
  ) =
    cell(n, c, "year").exists { y =>
      val v = y.toInt
      v >= range.startYear && v <= range.endYear
    }

  /** Display names of researchers: one Researcher pass. */
  private def displayNames(ids: Set[String]): Map[String, String] = {
    val out = mutable.Map.empty[String, String]
    if (ids.nonEmpty)
      scanLabel(GraphLoadKind.Vertices, "Researcher") { (n, c) =>
        val id = idOf(n, c)
        if (ids.contains(id)) out(id) = cell(n, c, "displayName").getOrElse("")
        out.size < ids.size
      }
    out.toMap
  }

  // ------------------------------------------------------------------------------ snapshots

  /** One pass over the DatasetSnapshot file (one row). */
  def snapshots(): List[SnapshotInfo] = guarded {
    val out = mutable.ListBuffer.empty[SnapshotInfo]
    scanLabel(GraphLoadKind.Vertices, GraphLabels.DatasetSnapshot) { (n, c) =>
      cell(n, c, "runId").foreach(r =>
        out += SnapshotInfo(
          r,
          cell(n, c, "datasetSnapshot"),
          cell(n, c, "graphVersion"),
          cell(n, c, "metricVersion"),
          cell(n, c, "exportVersion")
        )
      )
      true
    }
    out.toList.distinct.sortBy(_.runId)
  }

  // ------------------------------------------------------------------------------ name lookup

  /** Three passes: AuthorMention (the mentions that hold the key), RESOLVES_TO (only when a mention
    * held it), Researcher (direct matches and display names).
    */
  def researchersByNameKey(key: String, limit: Int): List[NameCandidate] = guarded {
    GraphReads.checkParam(key)
    GraphReads.checkLimit(limit)
    val byName = mutable.Set.empty[String]
    val byBase = mutable.Set.empty[String]
    scanLabel(GraphLoadKind.Vertices, "AuthorMention") { (n, c) =>
      val id = idOf(n, c)
      if (cell(n, c, "nameKey").contains(key)) byName += id
      if (cell(n, c, "baseNameKey").contains(key)) byBase += id
      true
    }
    // researcher -> (mentions, matchPaths) per property
    final class Acc { var hits = 0L; var first = ""; val paths = mutable.Set.empty[String] }
    val accName = mutable.Map.empty[String, Acc]
    val accBase = mutable.Map.empty[String, Acc]
    if (byName.nonEmpty || byBase.nonEmpty)
      scanLabel(GraphLoadKind.Edges, "RESOLVES_TO") { (n, c) =>
        val from = c(n("~from"))
        def add(held: mutable.Set[String], acc: mutable.Map[String, Acc]): Unit =
          if (held.contains(from)) {
            val a = acc.getOrElseUpdate(c(n("~to")), new Acc)
            a.hits += 1
            if (a.first.isEmpty || from < a.first) a.first = from
            cell(n, c, "matchPath").foreach(a.paths += _)
          }
        add(byName, accName)
        add(byBase, accBase)
        true
      }
    val wanted = accName.keySet ++ accBase.keySet
    val hits = mutable.ListBuffer.empty[GraphReads.NameHit]
    val mentionRows = mutable.Map.empty[String, (String, Boolean)]
    scanLabel(GraphLoadKind.Vertices, "Researcher") { (n, c) =>
      val id = idOf(n, c)
      val name = cell(n, c, "displayName").getOrElse("")
      val resolved = cell(n, c, "resolved").contains("true")
      def direct(p: NameProperty): Unit =
        hits += GraphReads.NameHit(id, name, resolved, NameMatch(MatchVia.Direct, p, 0L, None, Nil))
      if (cell(n, c, "nameKey").contains(key)) direct(NameProperty.NameKey)
      if (cell(n, c, "baseNameKey").contains(key)) direct(NameProperty.BaseNameKey)
      if (wanted.contains(id)) mentionRows(id) = (name, resolved)
      true
    }
    def mention(acc: mutable.Map[String, Acc], p: NameProperty): Unit =
      acc.foreach { case (r, a) =>
        mentionRows.get(r).foreach { case (name, resolved) =>
          hits += GraphReads.NameHit(
            r,
            name,
            resolved,
            NameMatch(MatchVia.ByMention, p, a.hits, Some(a.first), a.paths.toList.sorted)
          )
        }
      }
    mention(accName, NameProperty.NameKey)
    mention(accBase, NameProperty.BaseNameKey)
    GraphReads.assemble(hits.toList, limit)
  }

  // ------------------------------------------------------------------------------ profile

  def researcherProfile(researcherId: String, affiliationLimit: Int): Option[ResearcherProfile] =
    researcherProfiles(Set(researcherId), affiliationLimit).get(researcherId)

  /** Three passes for any number of researchers: Researcher, AFFILIATED_WITH, Institution. */
  override def researcherProfiles(
      researcherIds: Set[String],
      affiliationLimit: Int
  ): Map[String, ResearcherProfile] = guarded {
    researcherIds.foreach(GraphReads.checkParam)
    GraphReads.checkLimit(affiliationLimit)
    val props = mutable.Map.empty[String, Map[String, String]]
    if (researcherIds.nonEmpty)
      scanLabel(GraphLoadKind.Vertices, "Researcher") { (n, c) =>
        val id = idOf(n, c)
        if (researcherIds.contains(id))
          props(id) = n.collect {
            case (name, i) if !name.startsWith("~") && c(i).nonEmpty => name -> c(i)
          }
        props.size < researcherIds.size
      }
    val affs = mutable.Map.empty[String, mutable.ListBuffer[(String, Long)]]
    if (props.nonEmpty)
      scanLabel(GraphLoadKind.Edges, "AFFILIATED_WITH") { (n, c) =>
        val from = c(n("~from"))
        if (props.contains(from))
          affs.getOrElseUpdate(from, mutable.ListBuffer.empty) +=
            ((c(n("~to")), cell(n, c, "affiliationRecordCount").map(_.toLong).getOrElse(0L)))
        true
      }
    val kept: Map[String, List[(String, Long)]] = affs.map { case (r, l) =>
      r -> l.toList.sortBy { case (i, k) => (-k, i) }.take(affiliationLimit)
    }.toMap
    val wantedInst = kept.values.flatten.map(_._1).toSet
    val inst = mutable.Map.empty[String, (Option[String], Option[String])]
    if (wantedInst.nonEmpty)
      scanLabel(GraphLoadKind.Vertices, "Institution") { (n, c) =>
        val id = idOf(n, c)
        if (wantedInst.contains(id)) inst(id) = (cell(n, c, "name"), cell(n, c, "country"))
        inst.size < wantedInst.size
      }
    props.toMap.map { case (id, p) =>
      id -> GraphReads.profile(
        id,
        p.get,
        windows,
        kept
          .getOrElse(id, Nil)
          .flatMap { case (i, k) =>
            inst.get(i).map { case (name, country) => Affiliation(i, name, country, k) }
          }
      )
    }
  }

  // ------------------------------------------------------------------------------ ranking

  /** One pass over Researcher, with a top-k list of `k` rows in memory. */
  def topResearchers(metric: String, window: String, k: Int): List[RankedResearcher] = guarded {
    val stem = GraphReads.rankingStem(metric)
    windows.range(window)
    GraphReads.checkLimit(k)
    val p = GraphReads.property(stem, window)
    val ord: Ordering[(BigDecimal, String, String, Boolean)] =
      Ordering.by { case (v, id, _, _) => (-v, id) }
    val top = mutable.TreeSet.empty[(BigDecimal, String, String, Boolean)](ord)
    scanLabel(GraphLoadKind.Vertices, "Researcher") { (n, c) =>
      GraphReads.decimal(p, cell(n, c, p)).foreach { v =>
        top += ((
          v,
          idOf(n, c),
          cell(n, c, "displayName").getOrElse(""),
          cell(n, c, "resolved").contains("true")
        ))
        if (top.size > k) top -= top.last
      }
      true
    }
    GraphReads.rank(top.toList.map { case (v, id, name, r) => (id, name, r, v) }, stem, window, k)
  }

  // ------------------------------------------------------------------------------ coauthors

  /** One pass over COAUTHORED_WITH (the same cost as `neighbors`). */
  def strongestCoauthors(researcherId: String, window: String, k: Int): List[CoauthorNeighbor] =
    guarded {
      GraphReads.checkParam(researcherId)
      GraphReads.checkParam(window)
      GraphReads.checkLimit(k)
      val found = mutable.ListBuffer.empty[CoauthorNeighbor]
      scanLabel(GraphLoadKind.Edges, GraphLabels.Coauthored) { (n, c) =>
        val (from, to) = (c(n("~from")), c(n("~to")))
        if ((from == researcherId || to == researcherId) && cell(n, c, "window").contains(window))
          found += CoauthorNeighbor(if (from == researcherId) to else from, edgeOf(n, c))
        true
      }
      found.toList.sortBy(x => GraphReads.strongestOrder(x.edge)).take(k)
    }

  // ------------------------------------------------------------------------------ team size

  /** Two passes: AUTHORED (the researcher's works), Work (year, title, team size). */
  def largestTeams(researcherId: String, window: String, k: Int): List[TeamWork] = guarded {
    GraphReads.checkParam(researcherId)
    val range = windows.range(window)
    GraphReads.checkLimit(k)
    val works = mutable.Set.empty[String]
    scanLabel(GraphLoadKind.Edges, "AUTHORED") { (n, c) =>
      if (c(n("~from")) == researcherId) works += c(n("~to"))
      true
    }
    val out = mutable.ListBuffer.empty[TeamWork]
    if (works.nonEmpty)
      scanLabel(GraphLoadKind.Vertices, "Work") { (n, c) =>
        val id = idOf(n, c)
        if (works.contains(id) && inYears(n, c, range))
          GraphReads
            .whole("teamSize", cell(n, c, "teamSize"))
            .foreach(t =>
              out += TeamWork(
                id,
                cell(n, c, "title").getOrElse(""),
                cell(n, c, "year").map(_.toInt),
                t
              )
            )
        true
      }
    out.toList.sortBy(GraphReads.teamOrder).take(k)
  }

  // ------------------------------------------------------------------------------ groups

  /** One pass over Researcher, keeping the first `limit + 1` members by ID. */
  private def groupOf(
      idStem: String,
      sizeStem: String,
      groupId: String,
      window: String,
      limit: Int
  ): GroupView = {
    GraphReads.checkParam(groupId)
    windows.range(window)
    val keep = GraphReads.probe(limit)
    val idp = GraphReads.property(idStem, window)
    val sizep = GraphReads.property(sizeStem, window)
    val first = mutable.TreeMap.empty[String, (String, Option[String])]
    scanLabel(GraphLoadKind.Vertices, "Researcher") { (n, c) =>
      if (cell(n, c, idp).contains(groupId)) {
        first(idOf(n, c)) = (cell(n, c, "displayName").getOrElse(""), cell(n, c, sizep))
        if (first.size > keep) first -= first.lastKey
      }
      true
    }
    GraphReads.groupView(
      groupId,
      window,
      first.headOption.flatMap { case (_, (_, s)) => GraphReads.whole(sizep, s) },
      first.toList.map { case (id, (name, _)) => GroupMember(id, name) },
      limit
    )
  }

  def componentMembers(componentId: String, window: String, limit: Int): GroupView =
    guarded(groupOf("componentId", "componentSize", componentId, window, limit))

  def communityMembers(communityId: String, window: String, limit: Int): GroupView =
    guarded(groupOf("communityId", "communitySize", communityId, window, limit))

  /** Researcher ID to community of the window, by one pass. */
  private def communities(window: String): Map[String, String] = {
    val p = GraphReads.property("communityId", window)
    val m = mutable.Map.empty[String, String]
    scanLabel(GraphLoadKind.Vertices, "Researcher") { (n, c) =>
      cell(n, c, p).foreach(cm => m(idOf(n, c)) = cm.intern())
      true
    }
    m.toMap
  }

  /** Two passes: Researcher (communities), COAUTHORED_WITH (the window's edges). */
  def crossCommunityEdges(
      communityA: String,
      communityB: String,
      window: String,
      sampleLimit: Int
  ): CrossCommunityEdges = guarded {
    GraphReads.checkParam(communityA)
    GraphReads.checkParam(communityB)
    if (communityA == communityB) throw new MalformedItem("two different communities are needed")
    windows.range(window)
    GraphReads.checkLimit(sampleLimit)
    val comm = communities(window)
    var count = 0L
    val ord: Ordering[CoauthorEdge] = Ordering.by(GraphReads.strongestOrder)
    val sample = mutable.TreeSet.empty[CoauthorEdge](ord)
    scanLabel(GraphLoadKind.Edges, GraphLabels.Coauthored) { (n, c) =>
      if (cell(n, c, "window").contains(window)) {
        val (cx, cy) = (comm.get(c(n("~from"))), comm.get(c(n("~to"))))
        if (
          (cx.contains(communityA) && cy.contains(communityB)) ||
          (cx.contains(communityB) && cy.contains(communityA))
        ) {
          count += 1
          sample += edgeOf(n, c)
          if (sample.size > sampleLimit) sample -= sample.last
        }
      }
      true
    }
    CrossCommunityEdges(communityA, communityB, window, count, sample.toList)
  }

  /** Two passes: Researcher (communities), COAUTHORED_WITH. */
  def neighboringCommunities(communityId: String, window: String, k: Int): List[NeighborCommunity] =
    guarded {
      GraphReads.checkParam(communityId)
      windows.range(window)
      GraphReads.checkLimit(k)
      val comm = communities(window)
      val counts = mutable.Map.empty[String, Long]
      scanLabel(GraphLoadKind.Edges, GraphLabels.Coauthored) { (n, c) =>
        if (cell(n, c, "window").contains(window)) {
          val (cx, cy) = (comm.get(c(n("~from"))), comm.get(c(n("~to"))))
          def count(inside: Option[String], other: Option[String]): Unit =
            if (inside.contains(communityId))
              other.filter(_ != communityId).foreach(o => counts(o) = counts.getOrElse(o, 0L) + 1)
          count(cx, cy)
          count(cy, cx)
        }
        true
      }
      counts.toList
        .map { case (cm, v) => NeighborCommunity(cm, v) }
        .sortBy(GraphReads.neighborOrder)
        .take(k)
    }

  // ------------------------------------------------------------------------------ topics

  /** One pass over the Topic or Institution file. */
  private def find(label: String, name: String, limit: Int): List[NamedEntity] = {
    val needle = GraphReads.needle(name)
    GraphReads.checkLimit(limit)
    val out = mutable.ListBuffer.empty[NamedEntity]
    scanLabel(GraphLoadKind.Vertices, label) { (n, c) =>
      val nm = cell(n, c, "name").getOrElse("")
      val low = GraphReads.lower(nm)
      if (low.contains(needle))
        out += NamedEntity(idOf(n, c), nm, low == needle, cell(n, c, "country"))
      true
    }
    out.toList.sortBy(GraphReads.namedOrder).take(limit)
  }

  def findTopics(name: String, limit: Int): List[NamedEntity] = guarded(find("Topic", name, limit))

  def findInstitutions(name: String, limit: Int): List[NamedEntity] =
    guarded(find("Institution", name, limit))

  /** Two passes: AFFILIATED_WITH, then Researcher for the display names of the answer. */
  def researchersAtInstitution(institutionId: String, limit: Int): List[AffiliatedResearcher] =
    guarded {
      GraphReads.checkParam(institutionId)
      GraphReads.checkLimit(limit)
      val found = mutable.ListBuffer.empty[(String, Long)]
      scanLabel(GraphLoadKind.Edges, "AFFILIATED_WITH") { (n, c) =>
        if (c(n("~to")) == institutionId)
          found += ((
            c(n("~from")),
            cell(n, c, "affiliationRecordCount").map(_.toLong).getOrElse(0L)
          ))
        true
      }
      val top = found.toList.sortBy { case (r, k) => (-k, r) }.take(limit)
      val names = displayNames(top.map(_._1).toSet)
      top.map { case (r, k) => AffiliatedResearcher(r, names.getOrElse(r, ""), k) }
    }

  /** Four passes: HAS_TOPIC, Work (years), AUTHORED, then Researcher for the names of the answer.
    */
  def researchersWithTopic(topicId: String, window: String, limit: Int): List[TopicResearcher] =
    guarded {
      GraphReads.checkParam(topicId)
      val range = windows.range(window)
      GraphReads.checkLimit(limit)
      val withTopic = mutable.Set.empty[String]
      scanLabel(GraphLoadKind.Edges, "HAS_TOPIC") { (n, c) =>
        if (c(n("~to")) == topicId) withTopic += c(n("~from"))
        true
      }
      val inWindow = mutable.Set.empty[String]
      if (withTopic.nonEmpty)
        scanLabel(GraphLoadKind.Vertices, "Work") { (n, c) =>
          if (withTopic.contains(idOf(n, c)) && inYears(n, c, range)) inWindow += idOf(n, c)
          true
        }
      val counts = mutable.Map.empty[String, mutable.Set[String]]
      if (inWindow.nonEmpty)
        scanLabel(GraphLoadKind.Edges, "AUTHORED") { (n, c) =>
          val w = c(n("~to"))
          if (inWindow.contains(w)) counts.getOrElseUpdate(c(n("~from")), mutable.Set.empty) += w
          true
        }
      val top = counts.toList
        .map { case (r, ws) => (r, ws.size.toLong) }
        .sortBy { case (r, v) => (-v, r) }
        .take(limit)
      val names = displayNames(top.map(_._1).toSet)
      top.map { case (r, v) => TopicResearcher(r, names.getOrElse(r, ""), v) }
    }

  // ------------------------------------------------------------------------------ phase 10

  /** The node labels in the order their files are searched: first those whose stable-ID format the
    * ID has, then every other label (an unresolved mention is a `Researcher` vertex with a
    * `sc-mention` ID, and a fixture ID has no format). The scan stops at the first match.
    */
  private def candidateLabels(id: String): List[String] = {
    val byFormat = NodeType.values.filter(t => Ids.isNodeId(t, id)).map(_.graphLabel)
    byFormat ++ GraphNodes.Labels.filterNot(byFormat.contains)
  }

  /** At most one pass over each label's vertex files, stopping at the match. An unknown ID scans
    * every label.
    */
  override def node(id: String): Option[GraphNode] = guarded {
    if (!GraphNodes.plausible(id)) None
    else {
      var found: Option[GraphNode] = None
      candidateLabels(id).foreach { label =>
        if (found.isEmpty)
          scanLabel(GraphLoadKind.Vertices, label) { (n, c) =>
            if (idOf(n, c) == id)
              found = Some(
                GraphNodes.decode(id, label, name => cell(n, c, name), windows)
              )
            found.isEmpty
          }
      }
      found
    }
  }

  /** One pass over the `COAUTHORED_WITH` or the `AUTHORED` edges, keeping the edges of the node. */
  override def neighborsPage(
      nodeId: String,
      edgeType: NeighborEdgeType,
      window: String,
      afterEdgeId: Option[String],
      limit: Int
  ): NeighborPage = guarded {
    GraphPages.check(nodeId, afterEdgeId, limit)
    val range = windows.range(window)
    val found = mutable.ListBuffer.empty[NeighborEdge]
    edgeType match {
      case NeighborEdgeType.Coauthored =>
        scanLabel(GraphLoadKind.Edges, GraphLabels.Coauthored) { (n, c) =>
          if (
            (c(n("~from")) == nodeId || c(n("~to")) == nodeId) && cell(n, c, "window").contains(
              window
            )
          ) found += GraphPages.coauthorNeighbor(nodeId, edgeOf(n, c))
          true
        }
      case NeighborEdgeType.Authored =>
        scanLabel(GraphLoadKind.Edges, "AUTHORED") { (n, c) =>
          val (from, to) = (c(n("~from")), c(n("~to")))
          if (from == nodeId || to == nodeId) {
            val a = GraphPages.authoredEdge(name => cell(n, c, name))
            if (GraphPages.yearInWindow(a.year, range))
              found += GraphPages.authoredNeighbor(idOf(n, c), from, to, nodeId, a)
          }
          true
        }
    }
    GraphPages.page(nodeId, edgeType, window, afterEdgeId, found.toList, limit)
  }

  // ------------------------------------------------------------------------------ works

  /** One pass over Work. */
  def worksByIds(workIds: Set[String]): List[WorkSupport] = guarded {
    val ids = GraphReads.checkIds(workIds).toSet
    val out = mutable.ListBuffer.empty[WorkSupport]
    if (ids.nonEmpty)
      scanLabel(GraphLoadKind.Vertices, "Work") { (n, c) =>
        val id = idOf(n, c)
        if (ids.contains(id))
          out += WorkSupport(
            id,
            cell(n, c, "title").getOrElse(""),
            cell(n, c, "year").map(_.toInt),
            GraphReads.whole("teamSize", cell(n, c, "teamSize")),
            cell(n, c, "venueId")
          )
        out.size < ids.size
      }
    out.toList.sortBy(_.workId)
  }
}
