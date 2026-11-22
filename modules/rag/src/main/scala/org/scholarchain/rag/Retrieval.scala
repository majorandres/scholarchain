package org.scholarchain.rag

import org.scholarchain.core.{
  AbstentionReason,
  CollaborationMetric,
  EvidenceType,
  QueryOperation,
  RagRankingConfig,
  ScholarChainConfig,
  TimeWindow
}
import org.scholarchain.storage.{
  CoauthorEdge,
  CoauthorNeighbor,
  GraphPath,
  GraphReader,
  GraphReads,
  GroupView,
  NamedEntity,
  ResearcherProfile,
  WindowMetrics,
  WorkSupport
}

/** Builds the JSON facts that become evidence items (the contract is in [[Facts]]). Every figure is
  * a stored value, written as the store holds it: no rounding, no arithmetic, no LLM.
  */
final class FactKit(val windows: Map[String, TimeWindow], served: ServedRun) {

  def range(label: String): TimeWindow = windows(label)

  private def dec(d: BigDecimal): String = d.bigDecimal.toPlainString

  /** The metric names this module can state, in the order they are reported. */
  val SixMetrics: List[String] = CollaborationMetric.values.map(_.wire)
  val BridgeStems: List[String] = RagRankingConfig.AllowedBridgeMetrics

  /** `(name, isBridge, stored value)` of every metric of one window, in report order. */
  def values(wm: WindowMetrics): List[(String, Boolean, Option[String])] = List(
    ("P_r", false, wm.publicationCount.map(n => n.toString)),
    ("C_r", false, wm.distinctCoauthorCount.map(n => n.toString)),
    ("T_r", false, wm.totalCoauthorOccurrences.map(n => n.toString)),
    ("A_r", false, wm.averageCoauthorsPerPaper.map(dec)),
    ("M_r", false, wm.maxCoauthorsOnOnePaper.map(n => n.toString)),
    ("W_r", false, wm.weightedDegree.map(n => n.toString)),
    ("crossCommunityDegree", true, wm.crossCommunityDegree.map(n => n.toString)),
    ("externalCommunitiesTouched", true, wm.externalCommunitiesTouched.map(n => n.toString)),
    ("participationCoefficient", true, wm.participationCoefficient.map(dec))
  )

  def identity(r: ResolvedResearcher): EvidenceDraft = {
    val ext = r.profile.flatMap(_.externalIds).map(_.split("[;,| ]+").toList).getOrElse(Nil)
    val fact = ujson.Obj(
      "kind" -> "identity",
      "researcherId" -> r.researcherId,
      "displayName" -> Facts.clean(r.displayName),
      "resolved" -> r.resolved,
      "queryName" -> Facts.clean(r.queryName),
      "matchedVia" -> ujson.Arr.from(ResearcherResolver.matchedVia(r.matches).map(ujson.Str(_))),
      "viaMention" -> ResearcherResolver.viaMention(r.matches),
      "matchPaths" -> ujson.Arr.from(ResearcherResolver.matchPaths(r.matches).map(ujson.Str(_))),
      "mentionCount" -> Facts.opt(r.profile.flatMap(_.mentionCount)),
      "dblpKey" -> Facts.str(ext.find(_.startsWith("dblp:homepages/"))),
      "orcid" -> Facts.str(ext.find(_.startsWith("orcid:")))
    )
    EvidenceDraft(
      EvidenceType.Identity,
      List(r.researcherId),
      None,
      fact,
      None,
      r.researcherId
    )
  }

  def metric(
      researcherId: String,
      displayName: String,
      name: String,
      bridge: Boolean,
      label: String,
      value: String,
      rank: Option[Int]
  ): EvidenceDraft = {
    val fact = ujson.Obj(
      "kind" -> (if (bridge) "bridge" else "metric"),
      "researcherId" -> researcherId,
      "displayName" -> Facts.clean(displayName),
      "metric" -> name,
      "window" -> label,
      "value" -> value,
      "rank" -> rank.map(n => ujson.Num(n.toDouble)).getOrElse(ujson.Null),
      "metricVersion" -> served.metricVersion,
      "runId" -> served.runId
    )
    EvidenceDraft(
      if (bridge) EvidenceType.Bridge else EvidenceType.Metric,
      List(researcherId),
      Some(range(label)),
      fact,
      None,
      researcherId + "#" + name + "_" + label
    )
  }

  def absent(researcherId: String, displayName: String, label: String): EvidenceDraft =
    EvidenceDraft(
      EvidenceType.Metric,
      List(researcherId),
      Some(range(label)),
      ujson.Obj(
        "kind" -> "metricAbsent",
        "researcherId" -> researcherId,
        "displayName" -> Facts.clean(displayName),
        "window" -> label,
        "note" -> "no metric is stored for this researcher in this window"
      ),
      None,
      researcherId + "#absent_" + label
    )

  /** The stored values of `names` for one researcher in one window, or one `metricAbsent` fact when
    * the researcher has no metric in the window (a work-less window; absent is not zero).
    */
  def metricsOf(
      researcherId: String,
      displayName: String,
      profile: Option[ResearcherProfile],
      label: String,
      names: List[String]
  ): List[EvidenceDraft] = {
    val wm = profile.flatMap(_.windows.find(_.window == label)).filter(_.publicationCount.isDefined)
    wm match {
      case None    => List(absent(researcherId, displayName, label))
      case Some(m) =>
        val all = values(m)
        names.flatMap(n =>
          all.find(_._1 == n).flatMap { case (name, bridge, v) =>
            v.map(metric(researcherId, displayName, name, bridge, label, _, None))
          }
        )
    }
  }

  def edge(e: CoauthorEdge, names: Map[String, String]): EvidenceDraft = {
    val fact = ujson.Obj(
      "kind" -> "edge",
      "edgeId" -> e.edgeId,
      "a" -> e.researcherA,
      "b" -> e.researcherB,
      "aName" -> Facts.clean(names.getOrElse(e.researcherA, "")),
      "bName" -> Facts.clean(names.getOrElse(e.researcherB, "")),
      "window" -> e.window,
      "jointPublicationCount" -> Facts.num(e.jointPublicationCount),
      "firstYear" -> e.firstCollaborationYear,
      "lastYear" -> e.lastCollaborationYear,
      "supportingWorkIds" -> ujson.Arr.from(e.supportingWorkIds.map(ujson.Str(_))),
      "supportingWorkCount" -> Facts.num(e.supportingWorkCount),
      "evidencePointer" -> e.evidencePointer
    )
    EvidenceDraft(
      EvidenceType.CoauthorEdge,
      List(e.researcherA, e.researcherB),
      Some(range(e.window)),
      fact,
      Some(e.evidencePointer).filter(_.nonEmpty),
      e.edgeId
    )
  }

  def work(
      w: WorkSupport,
      subject: Option[String],
      label: String
  ): EvidenceDraft = {
    val fact = ujson.Obj(
      "kind" -> "work",
      "workId" -> w.workId,
      "title" -> Facts.clean(w.title, 160),
      "year" -> w.year.map(y => ujson.Num(y.toDouble)).getOrElse(ujson.Null),
      "teamSize" -> Facts.opt(w.teamSize),
      "subject" -> Facts.str(subject),
      "window" -> label,
      "venueId" -> Facts.str(w.venueId)
    )
    EvidenceDraft(
      EvidenceType.Publication,
      subject.toList :+ w.workId,
      Some(range(label)),
      fact,
      None,
      w.workId
    )
  }
}

/** CollaborationMetrics (stage 3, deterministic): the stored per-window metrics of a researcher or
  * a ranking, exactly as stored, with the metric version and run ID of the bundle. The six metrics
  * stay separate; no score combines them. Breadth is C_r and intensity is W_r.
  *
  * Team size and M_r are different numbers (D19). `Work.teamSize` is the number of authors of one
  * work. M_r is the maximum number of coauthors on one paper, which Phase 6 counts as the team size
  * minus one (modules/spark/README.md). They are separate facts and separate claim types.
  */
final class CollaborationMetrics(reader: GraphReader, cfg: ScholarChainConfig, kit: FactKit) {

  private val limits = cfg.rag.limits

  /** RESEARCHER_RANKING: the top `limit` researchers by one metric in one window. */
  def ranking(plan: ValidPlan): List[EvidenceDraft] = {
    val label = plan.firstWindow
    val name = plan.metric.get
    val rows =
      GraphGuard("the ranking")(reader.topResearchers(name, label, plan.limit))
    rows.map(r =>
      kit.metric(
        r.researcherId,
        r.displayName,
        name,
        bridge = false,
        label,
        r.value.bigDecimal.toPlainString,
        Some(r.rank)
      )
    )
  }

  /** BRIDGE_RANKING: the top researchers by the bridge measure, each with C_r and W_r from the same
    * window, so degree and bridge importance can be told apart.
    */
  def bridgeRanking(plan: ValidPlan): List[EvidenceDraft] = {
    val label = plan.firstWindow
    val stem = plan.metric.get
    val rows = GraphGuard("the bridge ranking")(reader.topResearchers(stem, label, plan.limit))
    val bridge = rows.map(r =>
      kit.metric(
        r.researcherId,
        r.displayName,
        stem,
        bridge = true,
        label,
        r.value.bigDecimal.toPlainString,
        Some(r.rank)
      )
    )
    val profiles = GraphGuard("the ranked researchers")(
      reader.researcherProfiles(rows.map(_.researcherId).toSet, 1)
    )
    val degree = rows.flatMap(r =>
      kit.metricsOf(
        r.researcherId,
        r.displayName,
        profiles.get(r.researcherId),
        label,
        List("C_r", "W_r")
      )
    )
    bridge ++ degree
  }

  /** TEMPORAL_COMPARISON: the requested metric (or all six) of one researcher in each window. */
  def temporal(plan: ValidPlan, who: ResolvedResearcher): List[EvidenceDraft] = {
    val names = plan.metric.map(List(_)).getOrElse(kit.SixMetrics)
    plan.windowLabels.flatMap(l =>
      kit.metricsOf(who.researcherId, who.displayName, who.profile, l, names)
    )
  }

  /** The metrics a profile read gives for a list of metric names, in one window. */
  def of(who: ResolvedResearcher, label: String, names: List[String]): List[EvidenceDraft] =
    kit.metricsOf(who.researcherId, who.displayName, who.profile, label, names)

  /** MAX_TEAM_SIZE: the largest works of the researcher in the window (`teamSize` is the number of
    * authors of the work) and the stored M_r, kept as two different facts.
    */
  def teamSize(plan: ValidPlan, who: ResolvedResearcher): List[EvidenceDraft] = {
    val label = plan.firstWindow
    val works =
      GraphGuard("the largest teams")(reader.largestTeams(who.researcherId, label, plan.limit))
    val workFacts = works.map(w =>
      kit.work(
        WorkSupport(w.workId, w.title, w.year, Some(w.teamSize), None),
        Some(who.researcherId),
        label
      )
    )
    workFacts ++ of(who, label, List("M_r"))
  }
}

/** PathFinder (stage 4, deterministic): direct collaborators and the shortest coauthorship path,
  * through the bounded parameterized templates of the `GraphReader`. A path is bounded by
  * `algorithms.bridge.maxPathLength`; "no path within N hops" is a fact, not an empty result (D7).
  * Every hop carries the edge weight, the supporting publication IDs, the years and the evidence
  * pointer.
  */
final class PathFinder(reader: GraphReader, cfg: ScholarChainConfig, kit: FactKit) {

  private val limits = cfg.rag.limits
  private val maxHops = cfg.algorithms.bridge.maxPathLength

  private def namesOf(ids: Set[String]): Map[String, String] =
    GraphGuard("the researcher names")(reader.researcherProfiles(ids, 1))
      .map { case (k, v) => k -> v.displayName }

  /** The works behind a list of edges (at most `maxCandidates` of them), as publication facts. */
  def supportingWorks(edges: List[CoauthorEdge], label: String): List[EvidenceDraft] = {
    val ids = edges.flatMap(_.supportingWorkIds).distinct.take(limits.maxCandidates)
    if (ids.isEmpty) Nil
    else {
      val byId = GraphGuard("the supporting works")(reader.worksByIds(ids.toSet))
        .map(w => w.workId -> w)
        .toMap
      ids.flatMap(byId.get).map(kit.work(_, None, label))
    }
  }

  /** DIRECT_COAUTHORS: the strongest coauthors in the window with their edges, C_r and W_r. */
  def directCoauthors(
      plan: ValidPlan,
      who: ResolvedResearcher,
      metrics: CollaborationMetrics
  ): List[EvidenceDraft] = {
    val label = plan.firstWindow
    val neighbors: List[CoauthorNeighbor] = GraphGuard("the direct coauthors")(
      reader.strongestCoauthors(who.researcherId, label, plan.limit)
    )
    val names = namesOf(neighbors.map(_.researcherId).toSet) + (who.researcherId -> who.displayName)
    val edges = neighbors.map(_.edge)
    edges.map(kit.edge(_, names)) ++
      metrics.of(who, label, List("C_r", "W_r")) ++
      supportingWorks(edges, label)
  }

  /** SHORTEST_PATH between two resolved researchers in one window. */
  def shortestPath(
      plan: ValidPlan,
      from: ResolvedResearcher,
      to: ResolvedResearcher
  ): List[EvidenceDraft] = {
    val label = plan.firstWindow
    val found: Option[GraphPath] =
      if (from.researcherId == to.researcherId)
        Some(GraphPath(List(from.researcherId), Nil))
      else
        GraphGuard("the shortest path")(
          reader.boundedPath(from.researcherId, to.researcherId, label, maxHops)
        )
    val pathFact = found match {
      case Some(p) =>
        ujson.Obj(
          "kind" -> "path",
          "from" -> from.researcherId,
          "to" -> to.researcherId,
          "window" -> label,
          "found" -> true,
          "maxHops" -> maxHops,
          "hops" -> p.edges.size,
          "researchers" -> ujson.Arr.from(p.researchers.map(ujson.Str(_))),
          "edgeIds" -> ujson.Arr.from(p.edges.map(e => ujson.Str(e.edgeId)))
        )
      case None =>
        ujson.Obj(
          "kind" -> "path",
          "from" -> from.researcherId,
          "to" -> to.researcherId,
          "window" -> label,
          "found" -> false,
          "maxHops" -> maxHops,
          "hops" -> ujson.Null,
          "researchers" -> ujson.Arr(),
          "edgeIds" -> ujson.Arr()
        )
    }
    val pathDraft = EvidenceDraft(
      EvidenceType.PathEvidence,
      List(from.researcherId, to.researcherId).distinct,
      Some(kit.range(label)),
      pathFact,
      None,
      from.researcherId + "->" + to.researcherId + "#" + label
    )
    val edges = found.map(_.edges).getOrElse(Nil)
    val names = namesOf(found.map(_.researchers.toSet).getOrElse(Set.empty)) +
      (from.researcherId -> from.displayName) + (to.researcherId -> to.displayName)
    pathDraft :: (edges.map(kit.edge(_, names)) ++ supportingWorks(edges, label))
  }
}

/** CommunityAnalyst (stage 5, deterministic): component and community membership and size, the
  * cross-community edges, the neighboring communities and the bridge measures. A researcher's
  * direct degree (C_r, W_r) and bridge importance (the three bridge stems) are separate facts: a
  * researcher with many coauthors inside one community has a bridge measure of 0.
  */
final class CommunityAnalyst(
    reader: GraphReader,
    cfg: ScholarChainConfig,
    kit: FactKit,
    metrics: CollaborationMetrics
) {

  private val limits = cfg.rag.limits

  private def wmOf(who: ResolvedResearcher, label: String): Option[WindowMetrics] =
    who.profile.flatMap(_.windows.find(_.window == label)).filter(_.publicationCount.isDefined)

  private def membership(
      who: ResolvedResearcher,
      scope: String,
      groupId: String,
      size: Option[Long],
      label: String
  ): EvidenceDraft =
    EvidenceDraft(
      EvidenceType.Community,
      List(who.researcherId, groupId).distinct,
      Some(kit.range(label)),
      ujson.Obj(
        "kind" -> "membership",
        "researcherId" -> who.researcherId,
        "scope" -> scope,
        "groupId" -> groupId,
        "groupSize" -> Facts.opt(size),
        "window" -> label
      ),
      None,
      who.researcherId + "#" + scope + "_" + label
    )

  private def group(scope: String, v: GroupView, label: String): EvidenceDraft =
    EvidenceDraft(
      EvidenceType.Community,
      List(v.groupId),
      Some(kit.range(label)),
      ujson.Obj(
        "kind" -> "group",
        "scope" -> scope,
        "groupId" -> v.groupId,
        "window" -> label,
        "size" -> Facts.opt(v.size),
        "members" -> ujson.Arr.from(
          v.members.map(m =>
            ujson.Obj("id" -> m.researcherId, "name" -> Facts.clean(m.displayName)): ujson.Value
          )
        ),
        "membersTruncated" -> v.truncated
      ),
      None,
      v.groupId + "#" + scope + "_" + label
    )

  /** COMPONENT_LOOKUP: the component of the researcher in the window, its stored size and its first
    * members.
    */
  def component(plan: ValidPlan, who: ResolvedResearcher): List[EvidenceDraft] = {
    val label = plan.firstWindow
    wmOf(who, label).flatMap(m => m.componentId.map(_ -> m.componentSize)) match {
      case None               => List(kit.absent(who.researcherId, who.displayName, label))
      case Some((cid, csize)) =>
        val view =
          GraphGuard("the component")(reader.componentMembers(cid, label, limits.maxCandidates))
        List(membership(who, "component", cid, csize, label), group("component", view, label))
    }
  }

  /** COMMUNITY_COMPARISON for one or two researchers: each one's community, its stored size and
    * members, the bridge measures and C_r and W_r, the edges between the two communities when they
    * differ, and the neighboring communities of each.
    */
  def community(plan: ValidPlan, who: List[ResolvedResearcher]): List[EvidenceDraft] = {
    val label = plan.firstWindow
    val homes: List[(ResolvedResearcher, Option[(String, Option[Long])])] =
      who.map(w => w -> wmOf(w, label).flatMap(m => m.communityId.map(_ -> m.communitySize)))
    val memberFacts = homes.flatMap {
      case (w, Some((cid, size))) => List(membership(w, "community", cid, size, label))
      case (w, None)              => List(kit.absent(w.researcherId, w.displayName, label))
    }
    val ids = homes.flatMap(_._2.map(_._1)).distinct
    val groups = ids.map(cid =>
      group(
        "community",
        GraphGuard("the community")(reader.communityMembers(cid, label, limits.maxCandidates)),
        label
      )
    )
    val cross = ids match {
      case a :: b :: _ =>
        val c = GraphGuard("the cross-community edges")(
          reader.crossCommunityEdges(a, b, label, limits.maxCandidates)
        )
        List(
          EvidenceDraft(
            EvidenceType.Community,
            List(a, b),
            Some(kit.range(label)),
            ujson.Obj(
              "kind" -> "crossEdges",
              "communityA" -> c.communityA,
              "communityB" -> c.communityB,
              "window" -> label,
              "edgeCount" -> Facts.num(c.edgeCount),
              "sampleEdgeIds" -> ujson.Arr.from(c.sample.map(e => ujson.Str(e.edgeId)))
            ),
            None,
            a + "|" + b + "#cross_" + label
          )
        )
      case _ => Nil
    }
    val neighbors = ids.map { cid =>
      val ns = GraphGuard("the neighboring communities")(
        reader.neighboringCommunities(cid, label, limits.maxCandidates)
      )
      EvidenceDraft(
        EvidenceType.Community,
        List(cid),
        Some(kit.range(label)),
        ujson.Obj(
          "kind" -> "neighbors",
          "communityId" -> cid,
          "window" -> label,
          "neighbors" -> ujson.Arr.from(
            ns.map(n =>
              ujson.Obj(
                "communityId" -> n.communityId,
                "edgeCount" -> Facts.num(n.edgeCount)
              ): ujson.Value
            )
          )
        ),
        None,
        cid + "#neighbors_" + label
      )
    }
    val bridgeAndDegree =
      who.flatMap(w => metrics.of(w, label, kit.BridgeStems ++ List("C_r", "W_r")))
    memberFacts ++ groups ++ cross ++ neighbors ++ bridgeAndDegree
  }
}

/** The graph stages in one place: for each plan, the facts that its operation needs. Each operation
  * calls only the `GraphReader` reads named in [[PlanValidator.TemplateIds]]; no text of the
  * question reaches query text, because the reader's queries are constant and every value is a
  * parameter.
  */
final class GraphRetrieval(reader: GraphReader, cfg: ScholarChainConfig, served: ServedRun) {

  private val limits = cfg.rag.limits
  val kit = new FactKit(cfg.spark.windows, served)
  val metrics = new CollaborationMetrics(reader, cfg, kit)
  val paths = new PathFinder(reader, cfg, kit)
  val communities = new CommunityAnalyst(reader, cfg, kit, metrics)

  private def stop(reason: AbstentionReason, msg: String): Nothing =
    throw new AbstainException(AbstentionSpec(reason, msg))

  /** The identity facts of the plan's researchers, then the facts of its operation. */
  def retrieve(plan: ValidPlan, who: List[ResolvedResearcher]): List[EvidenceDraft] = {
    val ident = who.map(kit.identity)
    val body: List[EvidenceDraft] = plan.operation match {
      case QueryOperation.ResearcherRanking   => metrics.ranking(plan)
      case QueryOperation.BridgeRanking       => metrics.bridgeRanking(plan)
      case QueryOperation.MaxTeamSize         => metrics.teamSize(plan, who.head)
      case QueryOperation.DirectCoauthors     => paths.directCoauthors(plan, who.head, metrics)
      case QueryOperation.ShortestPath        => paths.shortestPath(plan, who.head, who(1))
      case QueryOperation.ComponentLookup     => communities.component(plan, who.head)
      case QueryOperation.CommunityComparison => communities.community(plan, who)
      case QueryOperation.TemporalComparison  => metrics.temporal(plan, who.head)
      case QueryOperation.TopicFilter         => topic(plan)
      case QueryOperation.InstitutionFilter   => institution(plan)
      case QueryOperation.SemanticExplanation => Nil
    }
    ident ++ body
  }

  private def shown(s: String): String = "\"" + Facts.clean(s, 80) + "\""

  private def names(es: List[NamedEntity]): String =
    es.take(limits.maxCandidates).map(e => Facts.clean(e.name, 60)).mkString(", ")

  private def topic(plan: ValidPlan): List[EvidenceDraft] = {
    val label = plan.firstWindow
    val wanted = plan.topic.get
    val found = GraphGuard("the topic")(reader.findTopics(wanted, limits.maxCandidates))
    val exact = found.filter(_.exact)
    val chosen =
      if (exact.size == 1) exact
      else if (exact.isEmpty && found.size == 1) found
      else Nil
    if (chosen.isEmpty) {
      if (found.isEmpty)
        stop(
          AbstentionReason.InsufficientEvidence,
          "No topic named " + shown(wanted) + " is in the graph."
        )
      else
        stop(
          AbstentionReason.InsufficientEvidence,
          "The topic name " + shown(wanted) + " matches several topics (" + names(
            found
          ) + "); none was chosen."
        )
    }
    val t = chosen.head
    val rows = GraphGuard("the topic researchers")(
      reader.researchersWithTopic(t.entityId, label, plan.limit)
    )
    if (rows.isEmpty)
      stop(
        AbstentionReason.InsufficientEvidence,
        "No researcher has a work on the topic " + shown(t.name) + " in the window " + label + "."
      )
    rows.zipWithIndex.map { case (r, i) =>
      EvidenceDraft(
        EvidenceType.Publication,
        List(r.researcherId, t.entityId),
        Some(kit.range(label)),
        ujson.Obj(
          "kind" -> "topicResearcher",
          "researcherId" -> r.researcherId,
          "displayName" -> Facts.clean(r.displayName),
          "topicId" -> t.entityId,
          "topicName" -> Facts.clean(t.name),
          "window" -> label,
          "workCount" -> Facts.num(r.workCount),
          "rank" -> (i + 1)
        ),
        None,
        r.researcherId + "#topic_" + t.entityId + "_" + label
      )
    }
  }

  private def institution(plan: ValidPlan): List[EvidenceDraft] = {
    val wanted = plan.institution.get
    val found = GraphGuard("the institution")(reader.findInstitutions(wanted, limits.maxCandidates))
    val exact = found.filter(_.exact)
    val chosen =
      if (exact.nonEmpty) exact
      else if (found.size == 1) found
      else Nil
    if (chosen.isEmpty) {
      if (found.isEmpty)
        stop(
          AbstentionReason.InsufficientEvidence,
          "No institution named " + shown(wanted) + " is in the graph."
        )
      else
        stop(
          AbstentionReason.InsufficientEvidence,
          "The institution name " + shown(wanted) + " matches several institutions (" + names(
            found
          ) + "); none was chosen."
        )
    }
    val rows = chosen
      .flatMap { inst =>
        GraphGuard("the institution researchers")(
          reader.researchersAtInstitution(inst.entityId, plan.limit)
        ).map(r => (inst, r))
      }
      .sortBy { case (inst, r) => (-r.affiliationRecordCount, r.researcherId, inst.entityId) }
      .take(plan.limit)
    if (rows.isEmpty)
      stop(
        AbstentionReason.InsufficientEvidence,
        "No researcher is affiliated with " + shown(wanted) + "."
      )
    rows.zipWithIndex.map { case ((inst, r), i) =>
      EvidenceDraft(
        EvidenceType.Identity,
        List(r.researcherId, inst.entityId),
        None,
        ujson.Obj(
          "kind" -> "affiliation",
          "researcherId" -> r.researcherId,
          "displayName" -> Facts.clean(r.displayName),
          "institutionId" -> inst.entityId,
          "institutionName" -> Facts.clean(inst.name),
          "affiliationRecordCount" -> Facts.num(r.affiliationRecordCount),
          "rank" -> (i + 1)
        ),
        None,
        r.researcherId + "#affiliation_" + inst.entityId
      )
    }
  }
}
