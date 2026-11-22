package org.scholarchain.storage

import org.scholarchain.core.{RagRankingConfig, TimeWindow}

// ---------------------------------------------------------------------------------------------
// Phase 9 runtime reads (Q5, K7). These are the result types of the new [[GraphReader]] methods.
// They are defined here, in storage, like CoauthorEdge and GraphPath (the accepted Phase 7 and 8
// pattern). Nothing here writes.
// ---------------------------------------------------------------------------------------------

/** How a name key matched a researcher. */
sealed trait MatchVia
object MatchVia {

  /** The `Researcher` vertex itself holds the key. */
  case object Direct extends MatchVia

  /** An `AuthorMention` that `RESOLVES_TO` the researcher holds the key (a name variant). */
  case object ByMention extends MatchVia
}

/** Which property held the key: `nameKey` (the full normalized name, with a DBLP homonym number if
  * there is one) or `baseNameKey` (the same without a trailing four-digit homonym number).
  */
sealed trait NameProperty { def property: String }
object NameProperty {
  case object NameKey extends NameProperty { val property = "nameKey" }
  case object BaseNameKey extends NameProperty { val property = "baseNameKey" }
}

/** One way a key matched one researcher. For `Direct`, `mentionHits` is 0, `firstMentionId` is
  * empty and `matchPaths` is empty. For `ByMention`, `mentionHits` counts the mentions of this
  * researcher that hold the key, `firstMentionId` is the smallest such mention ID, and `matchPaths`
  * lists the distinct `RESOLVES_TO.matchPath` values of those mentions, sorted.
  */
final case class NameMatch(
    via: MatchVia,
    property: NameProperty,
    mentionHits: Long,
    firstMentionId: Option[String],
    matchPaths: List[String]
)

/** A researcher that a name key matched, with every way it matched. */
final case class NameCandidate(
    researcherId: String,
    displayName: String,
    resolved: Boolean,
    matches: List[NameMatch]
)

/** The stored per-window metric, component, community and bridge properties of one researcher in
  * one window. A property the export did not write is `None`. The values are the stored ones.
  */
final case class WindowMetrics(
    window: String,
    publicationCount: Option[Long],
    distinctCoauthorCount: Option[Long],
    totalCoauthorOccurrences: Option[Long],
    averageCoauthorsPerPaper: Option[BigDecimal],
    maxCoauthorsOnOnePaper: Option[Long],
    weightedDegree: Option[Long],
    oversizeWorkCount: Option[Long],
    crossCommunityDegree: Option[Long],
    externalCommunitiesTouched: Option[Long],
    participationCoefficient: Option[BigDecimal],
    coreness: Option[Int],
    componentId: Option[String],
    componentSize: Option[Long],
    communityId: Option[String],
    communitySize: Option[Long]
)

final case class Affiliation(
    institutionId: String,
    name: Option[String],
    country: Option[String],
    affiliationRecordCount: Long
)

/** The vertex properties of one researcher, every configured window, and its affiliations (at most
  * the limit asked for, by `affiliationRecordCount` descending then institution ID).
  */
final case class ResearcherProfile(
    researcherId: String,
    displayName: String,
    resolved: Boolean,
    mentionCount: Option[Long],
    hasResearcherRecord: Option[Boolean],
    externalIds: Option[String],
    nameKey: Option[String],
    baseNameKey: Option[String],
    graphVersion: Option[String],
    runId: Option[String],
    windows: List[WindowMetrics],
    affiliations: List[Affiliation]
)

/** One row of a ranking. `value` is the stored value of `metricStem` in `window`. Rank starts at 1.
  * `resolved` is false for an unresolved mention node: a caller may label it.
  */
final case class RankedResearcher(
    rank: Int,
    researcherId: String,
    displayName: String,
    resolved: Boolean,
    metricStem: String,
    window: String,
    value: BigDecimal
)

/** One authored work with its team size. `year` is empty when the work has no year. */
final case class TeamWork(workId: String, title: String, year: Option[Int], teamSize: Long)

final case class GroupMember(researcherId: String, displayName: String)

/** A component or a community in one window. `size` is the stored size (`componentSize_<w>` or
  * `communitySize_<w>`), empty when no member exists. `members` is ordered by researcher ID and
  * holds at most the limit asked for. `truncated` is true when more members exist.
  */
final case class GroupView(
    groupId: String,
    window: String,
    size: Option[Long],
    members: List[GroupMember],
    truncated: Boolean
)

/** `COAUTHORED_WITH` edges of one window between two communities: the exact count, and a sample
  * (the strongest edges first: `jointPublicationCount` descending, then edge ID).
  */
final case class CrossCommunityEdges(
    communityA: String,
    communityB: String,
    window: String,
    edgeCount: Long,
    sample: List[CoauthorEdge]
)

/** Another community that the members of a community have edges to, with the edge count. */
final case class NeighborCommunity(communityId: String, edgeCount: Long)

/** A topic or institution found by name. `exact` is true for a case-insensitive equal name. */
final case class NamedEntity(
    entityId: String,
    name: String,
    exact: Boolean,
    country: Option[String]
)

final case class AffiliatedResearcher(
    researcherId: String,
    displayName: String,
    affiliationRecordCount: Long
)

/** A researcher with `workCount` distinct works in the window that have the topic. */
final case class TopicResearcher(researcherId: String, displayName: String, workCount: Long)

final case class WorkSupport(
    workId: String,
    title: String,
    year: Option[Int],
    teamSize: Option[Long],
    venueId: Option[String]
)

/** The run that a graph holds, from its `DatasetSnapshot` vertex. */
final case class SnapshotInfo(
    runId: String,
    datasetSnapshot: Option[String],
    graphVersion: Option[String],
    metricVersion: Option[String],
    exportVersion: Option[String]
)

/** A graph query that did not finish within `rag.limits.graphTimeoutMs`. It is a typed error: a
  * timeout is never an empty result.
  */
final class GraphTimeout(val timeoutMs: Long, cause: Throwable)
    extends RuntimeException("graph query timed out after " + timeoutMs + " ms", cause) {
  def this(timeoutMs: Long) = this(timeoutMs, null)
}

/** The configured windows (`spark.windows`): label to inclusive year range. A property name and a
  * template cannot take a parameter for the label, so every label must be a safe identifier. It is
  * checked here, before any template is built.
  */
final class GraphWindows(val ranges: Map[String, TimeWindow]) {
  ranges.keys.foreach(GraphWindows.requireSafe)

  def labels: List[String] = ranges.keys.toList.sorted

  /** The year range of a configured label, else a [[MalformedItem]]. */
  def range(label: String): TimeWindow =
    ranges.getOrElse(label, throw new MalformedItem("window is not allowed: " + label))
}

object GraphWindows {
  val SafeLabel: scala.util.matching.Regex = "[A-Za-z0-9_]{1,32}".r

  def requireSafe(label: String): Unit =
    require(
      SafeLabel.pattern.matcher(label).matches(),
      "window label is not a safe identifier: " + label
    )

  val empty: GraphWindows = new GraphWindows(Map.empty)
}

/** The closed allowlists of the runtime reads, and the helpers that the three implementations of
  * [[GraphReader]] share, so they cannot drift.
  */
object GraphReads {

  /** The six Phase 6 metrics and their Phase 7 property stems (checked against the r4 export header
    * of `Researcher`).
    */
  val MetricStems: List[(String, String)] = List(
    "P_r" -> "publicationCount",
    "C_r" -> "distinctCoauthorCount",
    "T_r" -> "totalCoauthorOccurrences",
    "A_r" -> "averageCoauthorsPerPaper",
    "M_r" -> "maxCoauthorsOnOnePaper",
    "W_r" -> "weightedDegree"
  )

  /** The three bridge measures (core `RagRankingConfig.AllowedBridgeMetrics`). */
  val BridgeStems: List[String] = RagRankingConfig.AllowedBridgeMetrics

  /** Every stem that may be ranked. */
  val RankingStems: List[String] = MetricStems.map(_._2) ++ BridgeStems

  /** Stems stored as decimals; every other ranked stem is a whole number. */
  val DecimalStems: Set[String] = Set("averageCoauthorsPerPaper", "participationCoefficient")

  /** `C_r` or `distinctCoauthorCount` gives `distinctCoauthorCount`. Anything else is refused. */
  def rankingStem(metricOrStem: String): String =
    MetricStems
      .collectFirst { case (name, stem) if name == metricOrStem => stem }
      .orElse(RankingStems.find(_ == metricOrStem))
      .getOrElse(throw new MalformedItem("ranking metric is not allowed: " + metricOrStem))

  /** All per-window `Researcher` property stems, in the order of the Phase 7 export header. */
  val WindowStems: List[String] = List(
    "publicationCount",
    "distinctCoauthorCount",
    "totalCoauthorOccurrences",
    "averageCoauthorsPerPaper",
    "maxCoauthorsOnOnePaper",
    "weightedDegree",
    "oversizeWorkCount",
    "crossCommunityDegree",
    "externalCommunitiesTouched",
    "participationCoefficient",
    "coreness",
    "componentId",
    "componentSize",
    "communityId",
    "communitySize"
  )

  /** Caps on list-valued reads. */
  val MaxWorkIds = 500
  val MaxNeedleChars = 200

  def property(stem: String, window: String): String = stem + "_" + window

  // ---------------------------------------------------------------------------- decoding

  private def num[A](what: String, raw: String)(f: String => A): A =
    try f(raw)
    catch {
      case _: NumberFormatException =>
        throw new MalformedItem("property " + what + " is not a number: " + raw)
    }

  def whole(what: String, raw: Option[String]): Option[Long] =
    raw.map(r => num(what, r)(_.toLong))

  def decimal(what: String, raw: Option[String]): Option[BigDecimal] =
    raw.map(r => num(what, r)(BigDecimal(_)))

  def bool(raw: Option[String]): Option[Boolean] = raw.map(_ == "true")

  /** `get` returns the stored value of a property of one `Researcher` by name (an empty or missing
    * property is `None`).
    */
  def windowMetrics(window: String, get: String => Option[String]): WindowMetrics = {
    def p(stem: String): Option[String] = get(property(stem, window))
    def w(stem: String): Option[Long] = whole(property(stem, window), p(stem))
    def d(stem: String): Option[BigDecimal] = decimal(property(stem, window), p(stem))
    WindowMetrics(
      window,
      w("publicationCount"),
      w("distinctCoauthorCount"),
      w("totalCoauthorOccurrences"),
      d("averageCoauthorsPerPaper"),
      w("maxCoauthorsOnOnePaper"),
      w("weightedDegree"),
      w("oversizeWorkCount"),
      w("crossCommunityDegree"),
      w("externalCommunitiesTouched"),
      d("participationCoefficient"),
      w("coreness").map(_.toInt),
      p("componentId"),
      w("componentSize"),
      p("communityId"),
      w("communitySize")
    )
  }

  def profile(
      researcherId: String,
      get: String => Option[String],
      windows: GraphWindows,
      affiliations: List[Affiliation]
  ): ResearcherProfile =
    ResearcherProfile(
      researcherId,
      get("displayName").getOrElse(""),
      bool(get("resolved")).getOrElse(false),
      whole("mentionCount", get("mentionCount")),
      bool(get("hasResearcherRecord")),
      get("externalIds"),
      get("nameKey"),
      get("baseNameKey"),
      get("graphVersion"),
      get("runId"),
      windows.labels.map(windowMetrics(_, get)),
      affiliations
    )

  /** The affiliations of one researcher in the order of the read: count descending, ID ascending.
    */
  def orderAffiliations(all: List[Affiliation], limit: Int): List[Affiliation] =
    all.sortBy(a => (-a.affiliationRecordCount, a.institutionId)).take(limit)

  // ---------------------------------------------------------------------------- name lookup

  /** One way a key matched, before the hits of one researcher are put together. */
  final case class NameHit(
      researcherId: String,
      displayName: String,
      resolved: Boolean,
      found: NameMatch
  )

  private val ViaOrder: Map[MatchVia, Int] = Map(MatchVia.Direct -> 0, MatchVia.ByMention -> 1)
  private val PropOrder: Map[NameProperty, Int] =
    Map(NameProperty.NameKey -> 0, NameProperty.BaseNameKey -> 1)

  /** Groups hits by researcher, orders by researcher ID, and keeps the first `limit` researchers.
    * Each reader returns, from each of its parts, the first `limit` researchers by ID, so the first
    * `limit` of the union is complete.
    */
  def assemble(hits: Seq[NameHit], limit: Int): List[NameCandidate] =
    hits
      .groupBy(_.researcherId)
      .toList
      .sortBy(_._1)
      .take(limit)
      .map { case (id, hs) =>
        NameCandidate(
          id,
          hs.head.displayName,
          hs.head.resolved,
          hs.map(_.found).sortBy(m => (ViaOrder(m.via), PropOrder(m.property))).toList
        )
      }

  // ---------------------------------------------------------------------------- orderings

  /** Ranking order: value descending, then researcher ID. */
  def rankOrder(valueAndId: (BigDecimal, String)): (BigDecimal, String) =
    (-valueAndId._1, valueAndId._2)

  def rank(
      rows: Seq[(String, String, Boolean, BigDecimal)],
      stem: String,
      window: String,
      k: Int
  ): List[RankedResearcher] =
    rows
      .sortBy { case (id, _, _, v) => rankOrder((v, id)) }
      .take(k)
      .zipWithIndex
      .map { case ((id, name, resolved, v), i) =>
        RankedResearcher(i + 1, id, name, resolved, stem, window, v)
      }
      .toList

  /** Strongest first: `jointPublicationCount` descending, then edge ID. */
  def strongestOrder(e: CoauthorEdge): (Long, String) = (-e.jointPublicationCount, e.edgeId)

  /** Largest team first, then work ID. */
  def teamOrder(w: TeamWork): (Long, String) = (-w.teamSize, w.workId)

  /** Edge count descending, then community ID. */
  def neighborOrder(n: NeighborCommunity): (Long, String) = (-n.edgeCount, n.communityId)

  def affiliatedOrder(a: AffiliatedResearcher): (Long, String) =
    (-a.affiliationRecordCount, a.researcherId)

  def topicResearcherOrder(t: TopicResearcher): (Long, String) = (-t.workCount, t.researcherId)

  /** `name` lowered for the needle comparison. Both sides are lowered with the root locale. */
  def lower(s: String): String = s.toLowerCase(java.util.Locale.ROOT)

  /** The needle of a name search: lower case, not empty, bounded. */
  def needle(name: String): String = {
    val n = lower(name.trim)
    if (n.isEmpty) throw new MalformedItem("a name to look up is empty")
    if (n.length > MaxNeedleChars)
      throw new MalformedItem("a name to look up is longer than " + MaxNeedleChars + " characters")
    n
  }

  /** Name search order: equal names first, then by name, then by ID. */
  def namedOrder(e: NamedEntity): (Int, String, String) =
    (if (e.exact) 0 else 1, e.name, e.entityId)

  def checkLimit(n: Int): Int = {
    if (n < 1 || n > CypherTemplates.MaxLimit)
      throw new MalformedItem("limit must be 1 to " + CypherTemplates.MaxLimit)
    n
  }

  /** The same parameter rule as the templates: not empty, at most `MaxParamChars`. */
  def checkParam(v: String): String = {
    if (v.isEmpty) throw new MalformedItem("a query parameter is empty")
    if (v.length > CypherTemplates.MaxParamChars)
      throw new MalformedItem(
        "a query parameter is longer than " + CypherTemplates.MaxParamChars + " characters"
      )
    v
  }

  def checkIds(ids: Set[String]): List[String] = {
    if (ids.size > MaxWorkIds)
      throw new MalformedItem("at most " + MaxWorkIds + " IDs may be asked for, was " + ids.size)
    ids.toList.sorted
  }

  /** `limit + 1` for the "is there more" probe. A limit of MaxLimit is refused, so the probe fits.
    */
  def probe(limit: Int): Int = {
    if (limit < 1 || limit > CypherTemplates.MaxLimit - 1)
      throw new MalformedItem("limit must be 1 to " + (CypherTemplates.MaxLimit - 1))
    limit + 1
  }

  /** Builds a [[GroupView]] from every member the read returned (at most `limit + 1`). */
  def groupView(
      groupId: String,
      window: String,
      size: Option[Long],
      members: Seq[GroupMember],
      limit: Int
  ): GroupView = {
    val sorted = members.sortBy(_.researcherId).toList
    GroupView(groupId, window, size, sorted.take(limit), sorted.size > limit)
  }
}
