package org.scholarchain.rag

import org.scholarchain.core.{
  AnswerClaim,
  ClaimType,
  ClaimValues,
  EvidenceBundle,
  EvidenceItem,
  EvidenceType,
  Ids,
  Provenance,
  RagRankingConfig,
  ScholarChainConfig,
  SourceType,
  StableIds,
  TimeWindow,
  VerificationStatus
}
import org.scholarchain.storage.GraphReads

import scala.util.control.NonFatal

/** The names a claim may carry in `metricName` besides P_r to W_r and the bridge stems (Phase 9,
  * wave 3R, defect 3; D25). METRIC and PATH_HOP are reused for facts that are not collaboration
  * metrics, so the extra names are a CLOSED list, each tied to one kind of fact:
  *
  *   - `topicWorkCount`, `topicRank`: a `topicResearcher` fact (METRIC, subjects researcher and
  *     topic);
  *   - `jointPublicationCount`: an `edge` fact (METRIC, subjects the two researchers);
  *   - `pathLength`, `noPathWithin`: a `path` fact (PATH_HOP).
  *
  * They are matched case-insensitively with a small alias table. The sets of names are disjoint by
  * construction (a test checks it): an extra name never verifies against a metric or bridge fact,
  * and P_r to W_r never verify against any other kind of fact. The six metrics keep their own
  * names; nothing here combines them or renames them.
  */
object ClaimMetricNames {

  val TopicWorkCount = "topicWorkCount"
  val TopicRank = "topicRank"
  val JointPublicationCount = "jointPublicationCount"
  val PathLength = "pathLength"
  val NoPathWithin = "noPathWithin"

  /** The METRIC names that are not collaboration metrics. */
  val Auxiliary: List[String] = List(TopicWorkCount, TopicRank, JointPublicationCount)

  /** The PATH_HOP names for a whole path. */
  val PathForms: List[String] = List(PathLength, NoPathWithin)

  private def key(n: String): String = n.trim.toLowerCase.replaceAll("[\\s_-]+", "")

  /** alias (lower case, no spaces, underscores or hyphens) to canonical name */
  val Aliases: Map[String, String] = Map(
    "topicworkcount" -> TopicWorkCount,
    "topicworkscount" -> TopicWorkCount,
    "topicworks" -> TopicWorkCount,
    "topicpublicationcount" -> TopicWorkCount,
    "workcount" -> TopicWorkCount,
    "workscount" -> TopicWorkCount,
    "worksontopic" -> TopicWorkCount,
    "topicrank" -> TopicRank,
    "topicranking" -> TopicRank,
    "rankintopic" -> TopicRank,
    "rank" -> TopicRank,
    "jointpublicationcount" -> JointPublicationCount,
    "jointpublicationscount" -> JointPublicationCount,
    "jointpublications" -> JointPublicationCount,
    "jointworkcount" -> JointPublicationCount,
    "jointworks" -> JointPublicationCount,
    "coauthoredworks" -> JointPublicationCount,
    "coauthoredpublications" -> JointPublicationCount,
    "edgeweight" -> JointPublicationCount,
    "coauthorshipweight" -> JointPublicationCount,
    "pathlength" -> PathLength,
    "pathhops" -> PathLength,
    "pathlengthhops" -> PathLength,
    "shortestpathlength" -> PathLength,
    "hopcount" -> PathLength,
    "hops" -> PathLength,
    "nopathwithin" -> NoPathWithin,
    "nopathwithinbound" -> NoPathWithin,
    "nopathwithinmaxhops" -> NoPathWithin,
    "nopathfound" -> NoPathWithin,
    "nopath" -> NoPathWithin,
    "pathnotfound" -> NoPathWithin
  )

  /** The canonical extra METRIC name, if `n` is one (or an alias of one). */
  def auxiliary(n: String): Option[String] =
    Aliases.get(key(n)).filter(Auxiliary.contains)

  /** The canonical PATH_HOP name of a whole-path claim, if `n` is one (or an alias of one). */
  def pathForm(n: String): Option[String] =
    Aliases.get(key(n)).filter(PathForms.contains)

  private val collaboration: Map[String, String] = {
    val six = List("P_r", "C_r", "T_r", "A_r", "M_r", "W_r").map(n => n.toLowerCase -> n)
    val stems = GraphReads.MetricStems.map { case (n, stem) => stem.toLowerCase -> n }
    val bridge = RagRankingConfig.AllowedBridgeMetrics.map(s => s.toLowerCase -> s)
    (six ++ stems ++ bridge).toMap
  }

  /** `C_r`, `distinctCoauthorCount` or `c_r` gives `C_r`; a bridge stem gives itself. Nothing else:
    * an extra name is never one of these.
    */
  def collaborationMetric(n: String): Option[String] = collaboration.get(n.trim.toLowerCase)

  /** The canonical name of any metric name: a collaboration metric, an extra METRIC name or a
    * PATH_HOP whole-path name.
    */
  def canonical(n: String): Option[String] = collaborationMetric(n).orElse(Aliases.get(key(n)))

  /** The canonical metrics that a claim text names, as whole words: a wire name (`C_r`), a property
    * or bridge stem, or an alias of one to four words (`topic work count`).
    */
  def namedIn(text: String): Set[String] = {
    val tokens = text.split("[^A-Za-z0-9_]+").toList.filter(_.nonEmpty)
    val single = tokens.flatMap(collaborationMetric)
    val grams = for {
      n <- (1 to 4).toList
      g <- tokens.sliding(n).toList if g.size == n
      c <- Aliases.get(key(g.mkString)).toList
    } yield c
    (single ++ grams).toSet
  }

  /** Every spelling that a collaboration metric accepts. */
  def collaborationSpellings: Set[String] = collaboration.keySet
}

/** The verdict on one claim and the rule that gave it. `reason` is a fixed code (for the audit and
  * the benchmark), never text taken from the claim or the evidence.
  */
final case class Verdict(status: VerificationStatus, reason: String)

/** ClaimVerification (stage 9): deterministic, no model (phase-09 Q2, Q8, K2, D4). The rules key on
  * the claim type and on the type of the cited evidence items:
  *
  *   1. A claim that cites nothing, or cites an ID that is not in the bundle, is UNSUPPORTED.
  *   2. Only deterministic evidence (everything except SEMANTIC) can support a typed value.
  *      SEMANTIC items are descriptive context and never evidence for a number, a rank, an edge or
  *      a path.
  *   3. A typed value that differs from the cited record is CONFLICTING. Metrics, team sizes,
  *      counts and sizes compare with `ClaimValues.equalExact`: the stored values carry full
  *      precision, and no record states a rounded precision, so `equalAtPrecision` is not needed. A
  *      claim that names another window than the cited record is CONFLICTING.
  *   4. A typed claim with no matching evidence is UNSUPPORTED: a metric with no cited metric
  *      record of that researcher and metric, a TEAM_SIZE claim with no cited work of that
  *      researcher (M_r is not a team size), a path hop that no cited path or edge has, a
  *      membership or size that no cited community fact states, a work that no cited publication
  *      fact names, an identity that no cited identity fact states.
  *   5. A descriptive claim that cites only SEMANTIC items is PARTIALLY_SUPPORTED, because semantic
  *      text is not graph proof. A descriptive claim that cites graph evidence is VERIFIED when its
  *      text states no figure the evidence lacks; one that mixes both is PARTIALLY_SUPPORTED.
  *   6. Every figure in a claim's text must be a numeric field of a cited deterministic fact (a
  *      value, count, size, rank, hop count, year or window bound), a typed field of the claim
  *      (`value`, `window`), or a window label. IDs, hashes, pointers, DOIs, titles and names
  *      contribute nothing. A claim that states a figure the evidence lacks is UNSUPPORTED,
  *      whatever its type, unless a typed rule already made it CONFLICTING. A claim whose text
  *      names a metric other than its `metricName` is UNSUPPORTED (`metric-label-differs`).
  *   7. Claim forms for facts that have no claim type of their own (wave 3R), all with existing
  *      core types, each read only against its own kind of fact (see [[ClaimMetricNames]]): METRIC
  *      `topicWorkCount` and `topicRank` (`topicResearcher` fact, subjects researcher and topic),
  *      METRIC `jointPublicationCount` (`edge` fact, subjects the two researchers), PATH_HOP
  *      `pathLength` and `noPathWithin` (`path` fact, endpoints in either order), WINDOW with a
  *      researcher (`metricAbsent` fact: VERIFIED `metric-absent-in-evidence`; a stored metric in
  *      the window: CONFLICTING `metric-present-in-evidence`), and COMMUNITY
  *      `crossCommunityEdgeCount` also from a `neighbors` fact.
  *
  * Not checked, and so a known limit: figures written as words ("three"), names and titles in the
  * claim text that are not typed fields, and any relation the claim text states beyond its typed
  * fields.
  */
final class ClaimVerifier(cfg: ScholarChainConfig) {
  import VerificationStatus._

  private val windowLabels: Map[String, TimeWindow] = cfg.spark.windows

  private final case class Parsed(item: EvidenceItem, fact: ujson.Obj) {
    def kind: String = fact.value.get("kind").flatMap(_.strOpt).getOrElse("")
    def str(k: String): Option[String] = fact.value.get(k).flatMap(_.strOpt)
    def window: Option[String] = str("window")
    def isSemantic: Boolean = item.evidenceType == EvidenceType.Semantic
  }

  private def parseItem(i: EvidenceItem): Parsed =
    Parsed(
      i,
      try ujson.read(i.text).obj
      catch { case NonFatal(_) => ujson.Obj() }
    )

  private val FigureRe = "[0-9]+(?:\\.[0-9]+)?".r
  private def norm(t: String): String =
    try new java.math.BigDecimal(t).stripTrailingZeros.toPlainString
    catch { case NonFatal(_) => t }
  private def figures(s: String): Set[String] = FigureRe.findAllIn(s).map(norm).toSet

  private val BridgeStems = RagRankingConfig.AllowedBridgeMetrics

  /** `C_r`, `distinctCoauthorCount` or `c_r` gives `C_r`; a bridge stem gives itself. */
  private def canonMetric(n: String): Option[String] = ClaimMetricNames.collaborationMetric(n)

  private def sameValue(claimed: String, recorded: ujson.Value): Boolean = recorded match {
    case ujson.Str(s) => ClaimValues.equalExact(claimed, s)
    case ujson.Num(d) =>
      scala.util.Try(ClaimValues.fromDouble(d)).toOption.exists(ClaimValues.equalExact(claimed, _))
    case _ => false
  }

  /** One verdict per claim, in order. */
  def verify(claims: List[RawClaim], bundle: EvidenceBundle): List[Verdict] = {
    val byId = bundle.items.map(i => i.evidenceId -> parseItem(i)).toMap
    // display names anywhere in the bundle's graph facts (R1): a claim may name a researcher whose
    // name the cited fact does not carry
    val bundleNames =
      byId.values.toList.filterNot(_.isSemantic).flatMap(p => namesOf(p.fact, None)).distinct
    claims.map(c => verifyOne(c, byId, bundleNames))
  }

  private def verifyOne(
      c: RawClaim,
      byId: Map[String, Parsed],
      bundleNames: List[String]
  ): Verdict = {
    if (c.evidenceIds.isEmpty) Verdict(Unsupported, "no-evidence-cited")
    else if (c.evidenceIds.exists(id => !byId.contains(id)))
      Verdict(Unsupported, "unknown-evidence-id")
    else if (c.window.exists(l => !windowLabels.contains(l))) Verdict(Unsupported, "unknown-window")
    else {
      val cited = c.evidenceIds.distinct.map(byId)
      val graph = cited.filterNot(_.isSemantic)
      val typed = byType(c, graph, cited)
      typed.status match {
        case Verified | PartiallySupported if !figuresOk(c, graph, bundleNames) =>
          Verdict(Unsupported, "figure-not-in-evidence")
        case Verified | PartiallySupported if metricLabelDiffers(c) =>
          Verdict(Unsupported, "metric-label-differs")
        case _ => typed
      }
    }
  }

  /** The claim text names a metric (a wire name, a property stem, a bridge stem or an alias) and
    * none of the names it uses is the metric of `metricName`: the label and the typed claim
    * disagree (review finding 8). A text that names no metric, or also names the right one, passes.
    */
  private def metricLabelDiffers(c: RawClaim): Boolean =
    c.metricName.flatMap(ClaimMetricNames.canonical).exists { own =>
      val named = ClaimMetricNames.namedIn(c.text)
      named.nonEmpty && !named.contains(own)
    }

  private def numberOf(d: Double): Set[String] =
    if (d.isNaN || d.isInfinite) Set.empty
    else Set(new java.math.BigDecimal(d).stripTrailingZeros.toPlainString)

  /** The figures a stored fact states as numbers: JSON numbers (values, counts, sizes, ranks, hops,
    * years) and the decimal string of `value`. IDs, hashes, pointers, DOIs, titles and names are
    * JSON strings under other keys, so they contribute nothing (review finding 1).
    */
  private def numbersOf(v: ujson.Value, key: Option[String]): Set[String] = v match {
    case ujson.Num(d)                          => numberOf(d)
    case ujson.Str(s) if key.contains("value") => figures(s)
    case a: ujson.Arr                          => a.value.flatMap(numbersOf(_, key)).toSet
    case o: ujson.Obj => o.value.flatMap { case (k, x) => numbersOf(x, Some(k)) }.toSet
    case _            => Set.empty
  }

  /** The figures of a configured window label (`2023`, or the years in `w2015_2019`). The bounds
    * are not used: the window `all` has the bounds 1 and 9999, which are not figures of any fact.
    */
  private def windowFigures(label: String): Set[String] =
    if (windowLabels.contains(label)) figures(label) else Set.empty[String]

  /** The labels of the window that an evidence item holds. */
  private def itemWindowFigures(i: EvidenceItem): Set[String] =
    i.window.toList
      .flatMap(w => windowLabels.collect { case (l, x) if x == w => l })
      .toSet
      .flatMap(windowFigures)

  /** An identifier quoted in a claim text: a namespace, a colon or slash, and the rest. */
  private val IdTokenRe =
    ("(?i)\\b(?:dblp|dblpname|orcid|openalex|doi|arxiv|s2|repo|sc-[a-z]+)[:/][^\\s,;()\\[\\]\"']*").r

  /** The keys that hold a researcher's display name in a fact. */
  private val NameKeys = Set("displayName", "aName", "bName", "queryName")

  /** A name that ends in a DBLP homonym number: a space and exactly four digits. */
  private val HomonymRe = "^(.*\\S) ([0-9]{4})$".r

  private def namesOf(v: ujson.Value, key: Option[String]): List[String] = v match {
    case ujson.Str(s) if key.exists(NameKeys.contains) => List(s)
    case a: ujson.Arr                                  => a.value.toList.flatMap(namesOf(_, key))
    case o: ujson.Obj => o.value.toList.flatMap { case (k, x) => namesOf(x, Some(k)) }
    case _            => Nil
  }

  /** The figures a claim text states. An identifier it quotes (`dblp:homepages/r/R01`) is a name,
    * not a figure. Of a researcher display name quoted from a cited fact only a trailing DBLP
    * homonym number (`Wei Wang 0115`) is exempt; any other digit of a name counts. A title or any
    * other quoted string has no exemption, so a retrieved title cannot carry a false count into an
    * answer. What is allowed is only the numbers of the facts (see [[numbersOf]]).
    */
  private def textFigures(
      c: RawClaim,
      graph: List[Parsed],
      bundleNames: List[String]
  ): Set[String] = {
    val homonyms = (graph.flatMap(g => namesOf(g.fact, None)) ++ bundleNames).distinct
      .collect { case n @ HomonymRe(base, _) => n -> base }
      .sortBy(p => -p._1.length)
    val plain = homonyms.foldLeft(c.text) { case (t, (full, base)) => t.replace(full, base) }
    // only an identifier that a cited fact (or the claim's own typed IDs) holds is a name (R2)
    val known =
      graph
        .flatMap(g => stringsOf(g.fact))
        .toSet ++ c.subjectIds ++ c.hopFrom ++ c.hopTo ++ c.workId
    figures(
      IdTokenRe.replaceAllIn(
        plain,
        m => {
          val t = m.matched
          val isKnown = known.contains(t) || known.contains(t.stripSuffix("."))
          if (isKnown) " " else java.util.regex.Matcher.quoteReplacement(t)
        }
      )
    )
  }

  private def stringsOf(v: ujson.Value): List[String] = v match {
    case ujson.Str(s) => List(s)
    case a: ujson.Arr => a.value.toList.flatMap(stringsOf)
    case o: ujson.Obj => o.value.values.toList.flatMap(stringsOf)
    case _            => Nil
  }

  private def figuresOk(c: RawClaim, graph: List[Parsed], bundleNames: List[String]): Boolean = {
    val used = textFigures(c, graph, bundleNames)
    if (used.isEmpty) true
    else {
      val allowed =
        graph.flatMap { g =>
          numbersOf(g.fact, None).toList ++
            itemWindowFigures(g.item) ++ g.window.toList.flatMap(windowFigures)
        }.toSet ++
          c.value.toList.flatMap(figures) ++ c.window.toList.flatMap(windowFigures)
      used.subsetOf(allowed)
    }
  }

  private def worst(vs: List[Verdict]): Verdict =
    vs.minBy(v => v.status.strength)

  private def byType(c: RawClaim, graph: List[Parsed], cited: List[Parsed]): Verdict =
    c.claimType match {
      case ClaimType.IdentityClaim    => identity(c, graph)
      case ClaimType.MetricClaim      => metric(c, graph, bridgeOnly = false)
      case ClaimType.BridgeClaim      => metric(c, graph, bridgeOnly = true)
      case ClaimType.TeamSizeClaim    => teamSize(c, graph)
      case ClaimType.PathHopClaim     => hop(c, graph)
      case ClaimType.CommunityClaim   => community(c, graph)
      case ClaimType.PublicationClaim => publication(c, graph)
      case ClaimType.WindowClaim      => window(c, graph)
      case ClaimType.DescriptiveClaim => descriptive(graph, cited)
    }

  // ---------------------------------------------------------------------------- identity

  private def identity(c: RawClaim, g: List[Parsed]): Verdict =
    if (c.subjectIds.isEmpty) Verdict(Unsupported, "missing-field")
    else {
      val ok = c.subjectIds.forall(s =>
        g.exists(p =>
          p.item.evidenceType == EvidenceType.Identity && p.str("researcherId").contains(s)
        )
      )
      if (ok) Verdict(Verified, "identity-in-evidence")
      else Verdict(Unsupported, "no-matching-evidence")
    }

  // ---------------------------------------------------------------------------- metrics

  private def metric(c: RawClaim, g: List[Parsed], bridgeOnly: Boolean): Verdict =
    c.metricName.flatMap(ClaimMetricNames.auxiliary) match {
      case Some(aux) =>
        if (bridgeOnly) Verdict(Unsupported, "not-a-bridge-measure") else auxMetric(c, g, aux)
      case None => collaborationMetric(c, g, bridgeOnly)
    }

  /** A topic count or rank, or an edge weight: compared with the one kind of fact that holds it.
    * These are not collaboration metrics: they never read a `metric` or `bridge` fact.
    */
  private def auxMetric(c: RawClaim, g: List[Parsed], aux: String): Verdict =
    (c.subjectIds.distinct, c.window, c.value) match {
      case (Nil, _, _) | (_, None, _) | (_, _, None) =>
        Verdict(Unsupported, "missing-or-unknown-field")
      case (subjects, Some(w), Some(v)) =>
        if (subjects.size != 2) Verdict(Unsupported, "needs-two-subjects")
        else {
          val (facts, key) = aux match {
            case ClaimMetricNames.JointPublicationCount =>
              (
                g.filter(p =>
                  p.kind == "edge" && Set(p.str("a"), p.str("b")).flatten == subjects.toSet
                ),
                "jointPublicationCount"
              )
            case other =>
              (
                g.filter(p =>
                  p.kind == "topicResearcher" &&
                    p.str("researcherId").exists(subjects.contains) &&
                    p.str("topicId").exists(subjects.contains) &&
                    p.str("researcherId") != p.str("topicId")
                ),
                if (other == ClaimMetricNames.TopicRank) "rank" else "workCount"
              )
          }
          compareField(facts, key, w, v)
        }
    }

  /** No fact: UNSUPPORTED. A fact of another window: CONFLICTING. The wrong value: CONFLICTING. */
  private def compareField(facts: List[Parsed], key: String, w: String, v: String): Verdict =
    if (facts.isEmpty) Verdict(Unsupported, "no-matching-evidence")
    else {
      val inWindow = facts.filter(_.window.contains(w))
      if (inWindow.isEmpty) Verdict(Conflicting, "window-differs")
      else if (inWindow.exists(p => p.fact.value.get(key).exists(sameValue(v, _))))
        Verdict(Verified, "value-equals-record")
      else Verdict(Conflicting, "value-differs")
    }

  private def collaborationMetric(c: RawClaim, g: List[Parsed], bridgeOnly: Boolean): Verdict = {
    val name = c.metricName.flatMap(canonMetric)
    (c.subjectIds, name, c.window, c.value) match {
      case (Nil, _, _, _) | (_, None, _, _) | (_, _, None, _) | (_, _, _, None) =>
        Verdict(Unsupported, "missing-or-unknown-field")
      case (subjects, Some(m), Some(w), Some(v)) =>
        if (bridgeOnly && !BridgeStems.contains(m)) Verdict(Unsupported, "not-a-bridge-measure")
        else
          worst(subjects.map { s =>
            val facts = g.filter(p =>
              (p.kind == "metric" || p.kind == "bridge") && p.str("researcherId").contains(s) &&
                p.str("metric").contains(m)
            )
            if (facts.isEmpty) {
              if (
                g.exists(p =>
                  p.kind == "metricAbsent" && p.str("researcherId").contains(s) && p.window
                    .contains(w)
                )
              )
                Verdict(Conflicting, "absent-in-window")
              else Verdict(Unsupported, "no-matching-evidence")
            } else {
              val inWindow = facts.filter(_.window.contains(w))
              if (inWindow.isEmpty) Verdict(Conflicting, "window-differs")
              else if (inWindow.exists(p => p.fact.value.get("value").exists(sameValue(v, _))))
                Verdict(Verified, "value-equals-record")
              else Verdict(Conflicting, "value-differs")
            }
          })
    }
  }

  // ---------------------------------------------------------------------------- team size

  private def teamSize(c: RawClaim, g: List[Parsed]): Verdict =
    (c.subjectIds, c.window, c.value) match {
      case (Nil, _, _) | (_, None, _) | (_, _, None) => Verdict(Unsupported, "missing-field")
      case (subjects, Some(w), Some(v))              =>
        val works = g.filter(p =>
          p.kind == "work" && p.fact.value.get("teamSize").exists(_ != ujson.Null) &&
            p.item.subjectIds.exists(subjects.contains) &&
            c.workId.forall(id => p.str("workId").contains(id))
        )
        if (works.isEmpty) {
          val sameAsMr = g.exists(p =>
            p.kind == "metric" && p.str("metric").contains("M_r") &&
              p.fact.value.get("value").exists(sameValue(v, _))
          )
          Verdict(Unsupported, if (sameAsMr) "m_r-is-not-team-size" else "no-matching-evidence")
        } else {
          val inWindow = works.filter(_.window.contains(w))
          if (inWindow.isEmpty) Verdict(Conflicting, "window-differs")
          else if (c.workId.isEmpty) {
            // no work named: the claim speaks of the researcher's teams, so it is the largest one
            // among the cited works (review finding 8)
            val sizes =
              inWindow.flatMap(_.fact.value.get("teamSize")).collect { case ujson.Num(d) =>
                d
              }
            if (sizes.nonEmpty && sameValue(v, ujson.Num(sizes.max)))
              Verdict(Verified, "value-equals-record")
            else Verdict(Conflicting, "value-differs")
          } else if (inWindow.exists(p => p.fact.value.get("teamSize").exists(sameValue(v, _))))
            Verdict(Verified, "value-equals-record")
          else Verdict(Conflicting, "value-differs")
        }
    }

  // ---------------------------------------------------------------------------- path hop

  private def hop(c: RawClaim, g: List[Parsed]): Verdict =
    c.metricName.flatMap(ClaimMetricNames.pathForm) match {
      case Some(form) => wholePath(c, g, form)
      case None       => singleHop(c, g)
    }

  /** A whole path as one claim: `pathLength` (endpoints, window, number of hops) or `noPathWithin`
    * (endpoints, window, the hop bound). Only a `path` fact decides it, in either direction.
    */
  private def wholePath(c: RawClaim, g: List[Parsed], form: String): Verdict =
    (c.hopFrom, c.hopTo, c.window, c.value) match {
      case (Some(a), Some(b), Some(w), Some(v)) =>
        val paths = g.filter(p =>
          p.item.evidenceType == EvidenceType.PathEvidence && p.kind == "path" &&
            Set(p.str("from"), p.str("to")).flatten == Set(a, b)
        )
        def isFound(p: Parsed): Boolean = p.fact.value.get("found").contains(ujson.True)
        val found = paths.filter(isFound)
        val notFound = paths.filterNot(isFound)
        if (paths.isEmpty) Verdict(Unsupported, "no-matching-evidence")
        else if (form == ClaimMetricNames.PathLength) {
          val f = found.filter(_.window.contains(w))
          if (f.nonEmpty) {
            if (f.exists(p => p.fact.value.get("hops").exists(sameValue(v, _))))
              Verdict(Verified, "path-length-equals-record")
            else Verdict(Conflicting, "value-differs")
          } else if (notFound.exists(_.window.contains(w)))
            Verdict(Conflicting, "path-not-found-in-evidence")
          else Verdict(Conflicting, "window-differs")
        } else {
          val n = notFound.filter(_.window.contains(w))
          if (n.nonEmpty) {
            if (n.exists(p => p.fact.value.get("maxHops").exists(sameValue(v, _))))
              Verdict(Verified, "no-path-within-bound")
            else Verdict(Conflicting, "value-differs")
          } else if (found.exists(_.window.contains(w)))
            Verdict(Conflicting, "path-found-in-evidence")
          else Verdict(Conflicting, "window-differs")
        }
      case _ => Verdict(Unsupported, "missing-field")
    }

  private def singleHop(c: RawClaim, g: List[Parsed]): Verdict =
    (c.hopFrom, c.hopTo) match {
      case (Some(a), Some(b)) =>
        def pairs(p: Parsed): List[(String, String)] =
          if (
            p.item.evidenceType == EvidenceType.PathEvidence && p.fact.value
              .get("found")
              .contains(ujson.True)
          ) {
            val rs = p.fact.value
              .get("researchers")
              .flatMap(_.arrOpt)
              .map(_.toList.map(_.str))
              .getOrElse(Nil)
            rs.zip(rs.drop(1))
          } else if (p.item.evidenceType == EvidenceType.CoauthorEdge)
            (for { x <- p.str("a"); y <- p.str("b") } yield (x, y)).toList
          else Nil
        val holding =
          g.filter(p => pairs(p).exists { case (x, y) => (x == a && y == b) || (x == b && y == a) })
        if (holding.isEmpty) Verdict(Unsupported, "hop-not-in-bundle")
        else if (c.window.forall(w => holding.exists(_.window.contains(w))))
          Verdict(Verified, "hop-in-evidence")
        else Verdict(Conflicting, "window-differs")
      case _ => Verdict(Unsupported, "missing-field")
    }

  // ---------------------------------------------------------------------------- community

  private def community(c: RawClaim, g: List[Parsed]): Verdict = {
    val name = c.metricName.map(_.trim.toLowerCase)
    (c.subjectIds, name, c.window) match {
      case (Nil, _, _) | (_, None, _) | (_, _, None) => Verdict(Unsupported, "missing-field")
      case (subjects, Some(n), Some(w))              =>
        def scopeOf(n: String): Option[String] =
          if (n.startsWith("community")) Some("community")
          else if (n.startsWith("component")) Some("component")
          else None
        val items = g.filter(_.item.evidenceType == EvidenceType.Community)
        n match {
          case "communityid" | "componentid" =>
            val scope = scopeOf(n).get
            val mem = items.filter(p =>
              p.kind == "membership" && p.str("scope").contains(scope) &&
                p.str("researcherId").exists(subjects.contains)
            )
            if (mem.isEmpty) {
              val grp = items.filter(p =>
                p.kind == "group" && p.str("scope").contains(scope) && p
                  .str("groupId")
                  .exists(subjects.contains)
              )
              if (grp.exists(_.window.contains(w))) Verdict(Verified, "group-in-evidence")
              else if (grp.nonEmpty) Verdict(Conflicting, "window-differs")
              else Verdict(Unsupported, "no-matching-evidence")
            } else {
              val inWindow = mem.filter(_.window.contains(w))
              if (inWindow.isEmpty) Verdict(Conflicting, "window-differs")
              else if (inWindow.exists(p => p.str("groupId").exists(subjects.contains)))
                Verdict(Verified, "group-equals-record")
              else Verdict(Conflicting, "group-differs")
            }
          case "communitysize" | "componentsize" =>
            val scope = scopeOf(n).get
            c.value match {
              case None    => Verdict(Unsupported, "missing-field")
              case Some(v) =>
                val sized = items.flatMap { p =>
                  val matchesSubject =
                    if (p.kind == "membership")
                      p.str("scope").contains(scope) &&
                      (p.str("researcherId")
                        .exists(subjects.contains) || p.str("groupId").exists(subjects.contains))
                    else if (p.kind == "group")
                      p.str("scope").contains(scope) && p.str("groupId").exists(subjects.contains)
                    else false
                  val key = if (p.kind == "group") "size" else "groupSize"
                  if (matchesSubject)
                    p.fact.value.get(key).filter(_ != ujson.Null).map(sz => (p, sz)).toList
                  else Nil
                }
                if (sized.isEmpty) Verdict(Unsupported, "no-matching-evidence")
                else {
                  val inWindow = sized.filter(_._1.window.contains(w))
                  if (inWindow.isEmpty) Verdict(Conflicting, "window-differs")
                  else if (inWindow.exists { case (_, sz) => sameValue(v, sz) })
                    Verdict(Verified, "value-equals-record")
                  else Verdict(Conflicting, "value-differs")
                }
            }
          case "crosscommunityedgecount" =>
            c.value match {
              case None    => Verdict(Unsupported, "missing-field")
              case Some(v) =>
                val subs = subjects.distinct
                // a crossEdges fact for the pair, or a neighbors fact of one community that lists
                // the other with its edge count
                val cross: List[(Parsed, Option[ujson.Value])] =
                  if (subs.size != 2) Nil
                  else
                    items
                      .filter(p =>
                        p.kind == "crossEdges" &&
                          Set(p.str("communityA"), p.str("communityB")).flatten == subs.toSet
                      )
                      .map(p => p -> p.fact.value.get("edgeCount")) ++
                      items
                        .filter(p =>
                          p.kind == "neighbors" && p.str("communityId").exists(subs.contains)
                        )
                        .flatMap { p =>
                          val other = subs.find(s => !p.str("communityId").contains(s)).get
                          p.fact.value
                            .get("neighbors")
                            .flatMap(_.arrOpt)
                            .toList
                            .flatMap(_.toList)
                            .filter(n =>
                              n.objOpt
                                .exists(_.get("communityId").flatMap(_.strOpt).contains(other))
                            )
                            .map(n => p -> n.obj.get("edgeCount"))
                        }
                if (cross.isEmpty) Verdict(Unsupported, "no-matching-evidence")
                else {
                  val inWindow = cross.filter(_._1.window.contains(w))
                  if (inWindow.isEmpty) Verdict(Conflicting, "window-differs")
                  else if (inWindow.exists(_._2.exists(sameValue(v, _))))
                    Verdict(Verified, "value-equals-record")
                  else Verdict(Conflicting, "value-differs")
                }
            }
          case _ => Verdict(Unsupported, "unknown-community-metric")
        }
    }
  }

  // ---------------------------------------------------------------------------- publication, window

  private def publication(c: RawClaim, g: List[Parsed]): Verdict =
    c.workId match {
      case None     => Verdict(Unsupported, "missing-field")
      case Some(id) =>
        if (
          g.exists(p =>
            p.item.evidenceType == EvidenceType.Publication && p.str("workId").contains(id)
          )
        )
          Verdict(Verified, "work-in-evidence")
        else Verdict(Unsupported, "no-matching-evidence")
    }

  private def window(c: RawClaim, g: List[Parsed]): Verdict =
    c.window match {
      case None                             => Verdict(Unsupported, "missing-field")
      case Some(w) if c.subjectIds.nonEmpty => absentMetric(c.subjectIds, w, g)
      case Some(w)                          =>
        val withWindow = g.flatMap(_.window)
        if (withWindow.isEmpty) Verdict(Unsupported, "no-matching-evidence")
        else if (withWindow.contains(w)) Verdict(Verified, "window-in-evidence")
        else Verdict(Conflicting, "window-differs")
    }

  /** A WINDOW claim with researchers is the "no metric is stored" form: a `metricAbsent` fact of
    * one of them in that window verifies it, a stored metric of one of them in that window
    * contradicts it.
    */
  private def absentMetric(subjects: List[String], w: String, g: List[Parsed]): Verdict =
    // every subject must be absent in the window; one with a stored metric there contradicts it
    worst(subjects.distinct.map { s =>
      val absent = g.filter(p => p.kind == "metricAbsent" && p.str("researcherId").contains(s))
      val present = g.filter(p =>
        (p.kind == "metric" || p.kind == "bridge") && p.str("researcherId").contains(s)
      )
      if (absent.exists(_.window.contains(w))) Verdict(Verified, "metric-absent-in-evidence")
      else if (present.exists(_.window.contains(w)))
        Verdict(Conflicting, "metric-present-in-evidence")
      else if (absent.nonEmpty || present.nonEmpty) Verdict(Conflicting, "window-differs")
      else Verdict(Unsupported, "no-matching-evidence")
    })

  // ---------------------------------------------------------------------------- descriptive

  private def descriptive(graph: List[Parsed], cited: List[Parsed]): Verdict =
    if (graph.isEmpty) Verdict(PartiallySupported, "semantic-only")
    else if (graph.size < cited.size) Verdict(PartiallySupported, "mixed-semantic")
    else Verdict(Verified, "descriptive-with-graph-evidence")
}

/** What the verified claims become: the core claims (all of them, each with its status), and the
  * final text. Pure functions of the claims, the verdicts and the bundle.
  */
final case class AssembledAnswer(
    claims: List[AnswerClaim],
    text: String,
    status: Option[VerificationStatus],
    removed: Int,
    partial: Int,
    droppedLimitations: Int,
    verdicts: List[Verdict] = Nil,
    limitationsKept: Int = 0
)

object AnswerAssembler {

  private val PartialLabel = " [partially supported: descriptive context, not graph proof]"

  /** The label of the model's own limitations: they are free text that no evidence backs. */
  val ModelNotesLabel = "Model notes (not verified against the evidence): "

  /** The fixed reason of a claim that the core validator refused (review finding 4). */
  val CoreValidationFailed = "core-validation-failed"

  private val NumberWords: List[String] = List(
    "zero",
    "one",
    "two",
    "three",
    "four",
    "five",
    "six",
    "seven",
    "eight",
    "nine",
    "ten",
    "eleven",
    "twelve",
    "thirteen",
    "fourteen",
    "fifteen",
    "sixteen",
    "seventeen",
    "eighteen",
    "nineteen",
    "twenty",
    "thirty",
    "forty",
    "fifty",
    "sixty",
    "seventy",
    "eighty",
    "ninety",
    "hundred",
    "thousand",
    "million",
    "dozen",
    "hundreds",
    "thousands",
    "millions",
    "dozens",
    "first",
    "second",
    "third",
    "fourth",
    "fifth",
    "sixth",
    "seventh",
    "eighth",
    "ninth",
    "tenth",
    "once",
    "twice",
    "half"
  )
  private val NumberWordRe =
    ("(?i)\\b(?:" + NumberWords.mkString("|") + ")\\b").r

  /** A figure in a model note: a digit, or a number word as a whole word, in any case. */
  def hasFigure(s: String): Boolean = s.exists(_.isDigit) || NumberWordRe.findFirstIn(s).isDefined

  /** `labelOf` maps a TimeWindow back to its label; `notes` are deterministic sentences appended to
    * the text (default window, truncation).
    */
  def assemble(
      out: SynthesisOutput,
      verdicts: List[Verdict],
      windows: Map[String, TimeWindow],
      served: ServedRun,
      notes: List[String]
  ): AssembledAnswer = {
    val prov = Provenance(
      SourceType.ScholarChain,
      served.datasetSnapshot,
      "answer-synthesis",
      served.runId,
      "claim-verifier@1",
      1
    )
    val pairs = out.claims.zip(verdicts).map { case (c, v) => toCore(c, v, windows, prov) }
    val core = pairs.map(_._1)
    val kept = core.filter(c => VerificationStatus.requiresEvidence(c.status))
    val removed = core.size - kept.size
    val partial = core.count(_.status == VerificationStatus.PartiallySupported)

    val lines = kept.map { c =>
      if (c.status == VerificationStatus.PartiallySupported) c.text + PartialLabel else c.text
    }
    val usable = out.limitations.map(_.trim).filter(_.nonEmpty)
    // The model's limitations are free text that no evidence backs (review finding 2): one that
    // holds a figure, in digits or in words, is dropped; the others stay under an explicit label.
    val limitations = usable.filterNot(hasFigure).map(Facts.clean(_, 300)).filter(_.nonEmpty)
    val droppedLimits = usable.size - limitations.size

    val sb = new StringBuilder(lines.mkString(" "))
    if (limitations.nonEmpty)
      sb.append("\n\n").append(ModelNotesLabel).append(limitations.mkString(" "))
    notes.foreach(n => sb.append("\n\n").append(n))
    if (removed > 0)
      sb.append("\n\nNote: ")
        .append(removed)
        .append(
          " claim(s) were removed because the evidence does not support them."
        )
    if (droppedLimits > 0)
      sb.append("\n\nNote: ")
        .append(droppedLimits)
        .append(
          " statement(s) of uncertainty were left out because they contained figures."
        )
    AssembledAnswer(
      core,
      sb.toString,
      // H14: the status describes the answer the client receives, so it covers the kept claims only
      VerificationStatus.weakestKept(core.map(_.status)),
      removed,
      partial,
      droppedLimits,
      pairs.map(_._2),
      limitations.size
    )
  }

  private def toCore(
      c: RawClaim,
      v: Verdict,
      windows: Map[String, TimeWindow],
      prov: Provenance
  ): (AnswerClaim, Verdict) = {
    val text = Some(Facts.clean(c.text, 600)).filter(_.nonEmpty).getOrElse("(empty claim)")
    val window = c.window.flatMap(windows.get)
    def build(
        t: ClaimType,
        subjects: List[String],
        m: Option[String],
        w: Option[TimeWindow],
        value: Option[String],
        from: Option[String],
        to: Option[String],
        work: Option[String],
        ev: List[String],
        status: VerificationStatus
    ): AnswerClaim =
      AnswerClaim(
        1,
        StableIds.claimId(text, t, subjects, m, w, value, from, to, work, ev),
        text,
        t,
        subjects,
        m,
        w,
        value,
        from,
        to,
        work,
        ev,
        status,
        prov
      )
    val goodIds = c.evidenceIds.distinct.filter(Ids.isEvidenceId)
    val full = build(
      c.claimType,
      c.subjectIds.distinct.filter(Ids.isAnyNodeId),
      c.metricName.map(_.trim).filter(_.nonEmpty),
      window,
      c.value.filter(ClaimValues.isValid),
      c.hopFrom.filter(Ids.isResearcherId),
      c.hopTo.filter(Ids.isResearcherId),
      c.workId.filter(Ids.isWorkId),
      goodIds,
      v.status
    )
    if (AnswerClaim.validator.validate(full).isEmpty) (full, v)
    else {
      // typed fields that fail the core rules: keep the claim as an untyped, unsupported record,
      // with a fixed reason (not the typed rule's, which no longer describes the record)
      (
        build(
          ClaimType.DescriptiveClaim,
          Nil,
          None,
          None,
          None,
          None,
          None,
          None,
          goodIds,
          VerificationStatus.Unsupported
        ),
        // a kept verdict is overturned here, and its status follows the claim's (R3); a rejection
        // the verifier gave stays as it was
        if (VerificationStatus.requiresEvidence(v.status))
          Verdict(VerificationStatus.Unsupported, CoreValidationFailed)
        else v
      )
    }
  }
}
