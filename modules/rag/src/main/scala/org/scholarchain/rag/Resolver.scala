package org.scholarchain.rag

import org.scholarchain.core.{
  AbstentionReason,
  CoauthorContext,
  Hashing,
  Ids,
  MatchPath,
  Provenance,
  QueryOperation,
  ResearcherCandidate,
  ScholarChainConfig,
  SourceType
}
import org.scholarchain.storage.{
  CypherTemplates,
  GraphReader,
  GraphTimeout,
  MalformedItem,
  MatchVia,
  NameCandidate,
  NameMatch,
  ResearcherProfile
}

/** A graph read that cannot finish gives an abstention, never an empty answer: a timeout (D18) and
  * a refused read are typed errors in storage, and here they stop the question with
  * INSUFFICIENT_EVIDENCE and a fixed sentence (no echo of any value).
  */
object GraphGuard {
  def apply[A](what: String)(body: => A): A =
    try body
    catch {
      case t: GraphTimeout =>
        throw new AbstainException(
          AbstentionSpec(
            AbstentionReason.InsufficientEvidence,
            "The graph read for " + what + " did not finish within " + t.timeoutMs +
              " ms, so no answer is given."
          )
        )
      case _: MalformedItem =>
        throw new AbstainException(
          AbstentionSpec(
            AbstentionReason.InsufficientEvidence,
            "The graph read for " + what + " was refused as malformed, so no answer is given."
          )
        )
    }
}

/** One researcher the question names, resolved to one graph vertex. `matches` is how the name
  * matched (directly, or through an author mention that resolves to the vertex), and `profile` the
  * stored properties of the vertex.
  */
final case class ResolvedResearcher(
    researcherId: String,
    displayName: String,
    resolved: Boolean,
    queryName: String,
    matches: List[NameMatch],
    profile: Option[ResearcherProfile],
    unresolvedNameMatches: Int = 0,
    unresolvedResearchers: Int = 0,
    skippedHints: List[String] = Nil
)

/** What the question states about the researcher, apart from the name. Only these narrow a name;
  * popularity never does.
  */
final case class Hints(
    institution: Option[String],
    topic: Option[String],
    coauthor: Option[String],
    window: Option[String]
) {
  def any: Boolean =
    institution.isDefined || topic.isDefined || coauthor.isDefined || window.isDefined
}

/** ResearcherResolver (stage 2, deterministic, phase-09 Q4, D9, D17).
  *
  * The name is normalized with `Hashing.normalizeKey`, the function that produced the Phase 4 to 6
  * names, and looked up through `GraphReader.researchersByNameKey` (the `nameKey` and `baseNameKey`
  * of the vertex, directly or through an `AuthorMention` that `RESOLVES_TO` it, so name variants
  * count). Then:
  *   - none found: RESEARCHER_NOT_FOUND;
  *   - the matches fall in three tiers (Phase 9, wave 3R): resolved researchers, unresolved real
  *     researchers (`sc-researcher:` vertices), and mention-only vertices (`sc-mention:`, which are
  *     never a candidate). A page of `maxCandidates + 1` rows that holds a mention-only vertex is
  *     read again with the largest limit, because mention vertices could hide a resolved
  *     researcher;
  *   - one resolved researcher is chosen. The other matches (unresolved or mention-only) are
  *     counted in `unresolvedNameMatches`, shown as a limit of the answer and recorded in the
  *     audit;
  *   - no resolved researcher: one unresolved real researcher is chosen and shown as unresolved;
  *     only mention-only vertices give RESEARCHER_NOT_FOUND;
  *   - more than one in the tier: narrowed only by what the question states (institution, topic,
  *     coauthor, window), a hint that matches nobody is ignored. If exactly one remains it is
  *     resolved. If more remain, the answer abstains AMBIGUOUS_RESEARCHER with up to
  *     `rag.limits.maxCandidates` candidates and says when more exist. It never picks by
  *     popularity. No name problem is INSUFFICIENT_EVIDENCE; only a graph read that fails is.
  *
  * Entity-resolution status in a candidate is what the graph stores: the resolved flag and the
  * match paths of the resolving mentions. No numeric confidence is stored in the Phase 5 outputs
  * (D9), so `confidence` is empty.
  *
  * Chosen researcher IDs (Phase 10, P4; `QueryConstraints.researcherIds`) are how a caller settles
  * an ambiguity. For each name, the IDs among the chosen ones that are matches of that name (a
  * resolved or unresolved real researcher) replace the narrowing: one chosen match is the
  * researcher, several stay ambiguous with those as the candidates. A stated hint does not override
  * the caller's choice, and a name with no chosen match resolves as before. Every chosen ID must be
  * used by some name:
  *   - an ID that is not a researcher vertex of the graph: RESEARCHER_NOT_FOUND ("is not in the
  *     graph"), checked before any name is read;
  *   - an ID that is in the graph but matches no name in the question (also when the question names
  *     nobody): RESEARCHER_NOT_FOUND ("matches no name in the question"), after the names resolve.
  *     If a name stops earlier (it is itself ambiguous or unknown), that abstention is the answer.
  *
  * The IDs are validated by the caller (`QueryConstraints`); they are shown in a message only when
  * they have the shape of a researcher ID. A name problem is never INSUFFICIENT_EVIDENCE (H9).
  */
final class ResearcherResolver(
    reader: GraphReader,
    cfg: ScholarChainConfig,
    served: ServedRun,
    chosen: Set[String] = Set.empty
) {

  private val limits = cfg.rag.limits
  private val Policy = "researcher-resolver@1"
  private val used = scala.collection.mutable.Set.empty[String]

  private def shownId(id: String): String =
    if (Ids.isResearcherId(id)) "\"" + id + "\"" else "a given ID"

  private def notFound(msg: String): Nothing =
    throw new AbstainException(AbstentionSpec(AbstentionReason.ResearcherNotFound, msg))

  /** Every chosen ID must exist as a researcher vertex, before any name is looked up. */
  private def checkChosenExist(): Unit =
    chosen.toList.sorted.foreach { id =>
      val known =
        Ids.isResearcherId(id) &&
          GraphGuard("the researcher ID")(reader.researcherProfile(id, 1)).isDefined
      if (!known) notFound("The researcher ID " + shownId(id) + " is not in the graph.")
    }

  private def checkChosenUsed(): Unit =
    chosen.toList.sorted.filterNot(used.contains).headOption.foreach { id =>
      notFound(
        "The researcher ID " + shownId(id) + " matches no name in the question, so it cannot " +
          "settle one."
      )
    }

  private def lookup(key: String, limit: Int): List[NameCandidate] =
    GraphGuard("the researcher name")(reader.researchersByNameKey(key, limit))

  private def hintsOf(p: ValidPlan): Hints =
    Hints(
      p.institution.filter(_ => p.operation != QueryOperation.InstitutionFilter),
      p.topic.filter(_ => p.operation != QueryOperation.TopicFilter),
      p.coauthor,
      if (p.windowStated) Some(p.firstWindow) else None
    )

  /** The researchers of every plan, in the order of the plan's names. A name that appears in
    * several plans with the same hints is looked up once.
    */
  def resolve(plans: List[ValidPlan]): Map[String, List[ResolvedResearcher]] = {
    used.clear()
    checkChosenExist()
    val cache = scala.collection.mutable.Map.empty[(String, Hints, String), ResolvedResearcher]
    val out = plans.map { p =>
      val hints = hintsOf(p)
      p.plan.planId -> p.names.map { n =>
        cache.getOrElseUpdate((Hashing.normalizeKey(n), hints, p.firstWindow), one(n, p, hints))
      }
    }.toMap
    checkChosenUsed()
    out
  }

  private def one(name: String, plan: ValidPlan, hints: Hints): ResolvedResearcher = {
    val key = Hashing.normalizeKey(name)
    val shown = "\"" + Facts.clean(name, 80) + "\""
    val first = if (key.isEmpty) Nil else lookup(key, limits.maxCandidates + 1)
    if (first.isEmpty)
      throw new AbstainException(
        AbstentionSpec(
          AbstentionReason.ResearcherNotFound,
          "No researcher named " + shown + " is in the graph."
        )
      )
    // A full page that holds a mention-only vertex may hide a resolved researcher (the rows are
    // ordered by ID, and `sc-mention:` sorts before `sc-researcher:`), so it is read again. So is a
    // full page when the question states hints, as before.
    // A chosen ID may lie beyond a full first page, so it too reads the largest page.
    val (rows, complete) =
      if (first.size <= limits.maxCandidates) (first, true)
      else if (first.exists(isMention) || chosen.nonEmpty) {
        val big = lookup(key, CypherTemplates.MaxLimit)
        (big, big.size < CypherTemplates.MaxLimit)
      } else if (hints.any) {
        val big = lookup(key, limits.maxResults + 1)
        (big, big.size <= limits.maxResults)
      } else (first, false)
    val resolvedReal = rows.filter(c => isReal(c) && c.resolved)
    val unresolvedReal = rows.filter(c => isReal(c) && !c.resolved)
    val mentionOnly = rows.filter(isMention)
    // the caller's choice (P4): the chosen IDs among this name's matches, resolved or not
    val picked = (resolvedReal ++ unresolvedReal).filter(c => chosen.contains(c.researcherId))
    picked.foreach(c => used += c.researcherId)
    // resolved researchers first; unresolved real ones only when no resolved one matches
    val real =
      if (picked.nonEmpty) picked
      else if (resolvedReal.nonEmpty) resolvedReal
      else unresolvedReal
    if (real.isEmpty)
      throw new AbstainException(
        AbstentionSpec(
          AbstentionReason.ResearcherNotFound,
          "No researcher named " + shown + " is in the graph. Only " + mentionOnly.size +
            (if (complete) "" else " or more") +
            " unresolved author mention(s) carry that name, and none resolves to a researcher."
        )
      )
    val (narrowed, skipped) =
      if (picked.isEmpty && real.size > 1 && hints.any && complete) narrow(real, hints)
      else (real, Nil)
    val skippedNote =
      if (skipped.isEmpty) ""
      else
        " The question's " + skipped.mkString(", ") +
          " hint could not be used, because the graph read for it returned its full limit."
    // a chosen ID is known whatever the page: the set of matches is the caller's choice
    val cutRead = !complete && picked.isEmpty
    if (narrowed.size == 1 && cutRead) {
      // The set of matches is cut: a second match may exist beyond the rows read, so the one
      // researcher seen is not chosen (review finding 3).
      val pool = (resolvedReal ++ unresolvedReal).distinct
      val message =
        "The name " + shown + " matches more than " + (rows.size - 1) + " graph entries, too " +
          "many to read in full, and the question does not say which researcher it means. None " +
          "was chosen. Say which you mean, for example by institution, topic or a coauthor." +
          skippedNote
      if (pool.size >= 2)
        throw new AbstainException(
          AbstentionSpec(
            AbstentionReason.AmbiguousResearcher,
            message,
            candidatesOf(pool.take(limits.maxCandidates), plan)
          )
        )
      else
        // an AMBIGUOUS_RESEARCHER abstention must list two candidates (core rule), and this is a
        // name problem, not a lack of evidence (R4): no researcher could be settled for the name
        throw new AbstainException(
          AbstentionSpec(AbstentionReason.ResearcherNotFound, message)
        )
    } else if (narrowed.size == 1) {
      val c = narrowed.head
      make(
        c,
        name,
        (unresolvedReal ++ mentionOnly).count(_.researcherId != c.researcherId),
        unresolvedReal.count(_.researcherId != c.researcherId),
        skipped
      )
    } else {
      val more = cutRead || narrowed.size > limits.maxCandidates
      val candidates = candidatesOf(narrowed.take(limits.maxCandidates), plan)
      val count =
        if (more) "more than " + limits.maxCandidates else narrowed.size.toString
      val message =
        "The name " + shown + " matches " + count + " researchers, and the question does not " +
          "say which one. None was chosen. Say which you mean, for example by institution, " +
          "topic or a coauthor." + skippedNote
      throw new AbstainException(
        AbstentionSpec(AbstentionReason.AmbiguousResearcher, message, candidates)
      )
    }
  }

  private def isReal(c: NameCandidate): Boolean = Ids.isResearcherId(c.researcherId)
  private def isMention(c: NameCandidate): Boolean = !isReal(c)

  private def make(
      c: NameCandidate,
      queryName: String,
      unresolvedNameMatches: Int,
      unresolvedResearchers: Int,
      skippedHints: List[String]
  ): ResolvedResearcher =
    ResolvedResearcher(
      c.researcherId,
      c.displayName,
      c.resolved,
      queryName,
      c.matches,
      GraphGuard("the researcher profile")(
        reader.researcherProfile(c.researcherId, limits.maxCandidates)
      ),
      unresolvedNameMatches,
      unresolvedResearchers,
      skippedHints
    )

  // ------------------------------------------------------------------------ narrowing

  /** The candidates the hints leave, and the hints that could not be used because their graph read
    * came back full (its limit reached): a cut read may omit the very match, so it must not remove
    * a candidate.
    */
  private def narrow(
      pool: List[NameCandidate],
      h: Hints
  ): (List[NameCandidate], List[String]) = {
    var cur = pool
    val skipped = scala.collection.mutable.ListBuffer.empty[String]
    def step(next: List[NameCandidate]): Unit = if (next.nonEmpty) cur = next

    h.institution.foreach { inst =>
      val needle = Hashing.normalizeKey(inst)
      val profiles = GraphGuard("the affiliations")(
        reader.researcherProfiles(cur.map(_.researcherId).toSet, limits.maxResults)
      )
      if (profiles.values.exists(_.affiliations.size >= limits.maxResults))
        skipped += "institution"
      else
        step(cur.filter { c =>
          profiles
            .get(c.researcherId)
            .exists(
              _.affiliations
                .exists(a => a.name.exists(n => Hashing.normalizeKey(n).contains(needle)))
            )
        })
    }
    h.topic.foreach { t =>
      val topics = GraphGuard("the topic")(reader.findTopics(t, limits.maxCandidates))
      val chosen = if (topics.exists(_.exact)) topics.filter(_.exact) else topics
      // equal names come first, so a full page cuts the exact ones only when all of them are exact
      val topicsCut =
        topics.size >= limits.maxCandidates && (chosen.size == topics.size || chosen.isEmpty)
      val window = h.window.getOrElse(Windows.widest(cfg.spark.windows))
      var readCut = false
      val ids = chosen.flatMap { topic =>
        val rs = GraphGuard("the topic researchers")(
          reader.researchersWithTopic(topic.entityId, window, CypherTemplates.MaxLimit)
        )
        if (rs.size >= CypherTemplates.MaxLimit) readCut = true
        rs.map(_.researcherId)
      }.toSet
      if (topicsCut || readCut) skipped += "topic"
      else if (chosen.nonEmpty) step(cur.filter(c => ids.contains(c.researcherId)))
    }
    h.coauthor.foreach { co =>
      val coRows = lookup(Hashing.normalizeKey(co), limits.maxCandidates + 1)
      val coIds = coRows.map(_.researcherId).toSet
      val window = h.window.getOrElse(Windows.widest(cfg.spark.windows))
      if (coRows.size > limits.maxCandidates) skipped += "coauthor"
      else if (coIds.nonEmpty) {
        var readCut = false
        val keep = cur.filter { c =>
          val ns = GraphGuard("the coauthors")(
            reader.strongestCoauthors(c.researcherId, window, CypherTemplates.MaxLimit)
          )
          if (ns.size >= CypherTemplates.MaxLimit) readCut = true
          ns.exists(n => coIds.contains(n.researcherId))
        }
        if (readCut) skipped += "coauthor" else step(keep)
      }
    }
    h.window.foreach { w =>
      val profiles = GraphGuard("the window")(
        reader.researcherProfiles(cur.map(_.researcherId).toSet, 1)
      )
      step(cur.filter { c =>
        profiles
          .get(c.researcherId)
          .exists(_.windows.exists(m => m.window == w && m.publicationCount.exists(_ > 0)))
      })
    }
    (cur, skipped.toList)
  }

  // ------------------------------------------------------------------------ candidates

  private val ExternalSplit = "[;,| ]+"

  private def candidatesOf(
      cands: List[NameCandidate],
      plan: ValidPlan
  ): List[ResearcherCandidate] = {
    val label = plan.firstWindow
    val window = plan.windowRange(label)
    val usable = cands.filter(c => Ids.isResearcherId(c.researcherId))
    val profiles = GraphGuard("the candidates")(
      reader.researcherProfiles(usable.map(_.researcherId).toSet, limits.maxCandidates)
    )
    val coauthors = usable.map { c =>
      c.researcherId -> GraphGuard("the candidate coauthors")(
        reader.strongestCoauthors(c.researcherId, label, limits.maxCandidates)
      )
    }.toMap
    val coNames = GraphGuard("the coauthor names")(
      reader.researcherProfiles(
        coauthors.values.flatten.map(_.researcherId).toSet,
        1
      )
    )
    usable.map { c =>
      val p = profiles.get(c.researcherId)
      val ext = p.flatMap(_.externalIds).map(_.split(ExternalSplit).toList).getOrElse(Nil)
      val matchPath = c.matches.flatMap(_.matchPaths).flatMap(m => MatchPath.fromWire(m)).headOption
      ResearcherCandidate(
        1,
        c.researcherId,
        if (c.displayName.trim.nonEmpty) Facts.clean(c.displayName) else c.researcherId,
        Some(c.researcherId).filter(Ids.isDblpResearcher).orElse(ext.find(Ids.isDblpResearcher)),
        Some(c.researcherId).filter(Ids.isOrcid).orElse(ext.find(Ids.isOrcid)),
        p.toList
          .flatMap(_.affiliations)
          .map(a => Facts.clean(a.name.getOrElse(a.institutionId)))
          .filter(_.nonEmpty),
        window,
        coauthors(c.researcherId).map { n =>
          CoauthorContext(
            n.researcherId,
            coNames
              .get(n.researcherId)
              .map(x => Facts.clean(x.displayName))
              .filter(_.nonEmpty)
              .getOrElse(n.researcherId),
            math.min(n.edge.jointPublicationCount, Int.MaxValue.toLong).toInt
          )
        },
        p.flatMap(_.windows.find(_.window == label))
          .flatMap(_.publicationCount)
          .getOrElse(0L)
          .toInt,
        matchPath,
        None,
        c.resolved,
        None,
        Provenance(
          SourceType.ScholarChain,
          served.datasetSnapshot,
          c.researcherId,
          served.runId,
          Policy,
          1
        )
      )
    }
  }
}

object ResearcherResolver {

  /** The way a name matched, as the identity fact reports it. */
  def matchedVia(ms: List[NameMatch]): List[String] =
    ms.map(m => m.property.property).distinct.sorted

  def viaMention(ms: List[NameMatch]): Boolean = ms.exists(_.via == MatchVia.ByMention)

  def matchPaths(ms: List[NameMatch]): List[String] = ms.flatMap(_.matchPaths).distinct.sorted
}
