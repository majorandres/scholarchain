package org.scholarchain.rag

import org.scholarchain.core.{
  AbstentionReason,
  CollaborationMetric,
  Hashing,
  Provenance,
  QueryConstraints,
  QueryOperation,
  QueryPlan,
  RagRankingConfig,
  ScholarChainConfig,
  SourceType,
  StableIds,
  TimeWindow
}
import org.scholarchain.storage.GraphReads

import scala.util.control.NonFatal

/** What the model proposed for one operation (the `plans[i]` object of `query-plan@1`). It is
  * untrusted until [[PlanValidator]] has checked it.
  */
final case class PlanDraft(
    operation: String,
    researcherNames: List[String],
    windows: List[String],
    metric: Option[String],
    topic: Option[String],
    institution: Option[String],
    venue: Option[String],
    coauthor: Option[String],
    limit: Option[Long]
)

object PlanDraft {

  private def optStr(o: collection.Map[String, ujson.Value], k: String): Option[String] =
    o.get(k).flatMap(_.strOpt)

  /** Reads a draft from a plan object that has already passed the schema check. */
  def fromJson(v: ujson.Value): PlanDraft = {
    val o = v.obj
    PlanDraft(
      o("operation").str,
      o("researcherNames").arr.toList.map(_.str),
      o("windows").arr.toList.map(_.str),
      optStr(o, "metric"),
      optStr(o, "topic"),
      optStr(o, "institution"),
      optStr(o, "venue"),
      optStr(o, "coauthor"),
      o.get("limit").flatMap(_.numOpt).map(_.toLong)
    )
  }

  def toJson(d: PlanDraft): ujson.Obj =
    ujson.Obj(
      "operation" -> d.operation,
      "researcherNames" -> ujson.Arr.from(d.researcherNames.map(ujson.Str(_))),
      "windows" -> ujson.Arr.from(d.windows.map(ujson.Str(_))),
      "metric" -> Facts.str(d.metric),
      "topic" -> Facts.str(d.topic),
      "institution" -> Facts.str(d.institution),
      "venue" -> Facts.str(d.venue),
      "coauthor" -> Facts.str(d.coauthor),
      "limit" -> d.limit.map(n => ujson.Num(n.toDouble)).getOrElse(ujson.Null)
    )
}

/** A plan that passed validation: the core [[QueryPlan]] plus the checked values the stages use.
  * `windowLabels` are configured labels, defaulted when the question named none (`windowStated`
  * says which). `limit` is already clamped to `rag.limits.maxResults`.
  */
final case class ValidPlan(
    plan: QueryPlan,
    operation: QueryOperation,
    names: List[String],
    windowLabels: List[String],
    windowStated: Boolean,
    metric: Option[String],
    topic: Option[String],
    institution: Option[String],
    venue: Option[String],
    coauthor: Option[String],
    limit: Int,
    windows: Map[String, TimeWindow]
) {
  def firstWindow: String = windowLabels.head
  def windowRange(label: String): TimeWindow = windows(label)
}

/** The deterministic check of a model's plans (phase-09 Q3, K1, D6, D15).
  *
  * The allowlist is code: the operation must be a member of the closed [[QueryOperation]] enum, and
  * nothing in configuration or in the model's output can add one. It also checks:
  *   - at most `rag.limits.maxOperations` plans;
  *   - every window is a configured `spark.windows` label (case-sensitive, exact), and the count
  *     fits the operation (two for a temporal comparison, at most one otherwise);
  *   - every metric is `P_r`..`W_r`, the property stem of one of them, or one of the three bridge
  *     stems; a ranking operation takes the kind of metric that fits it;
  *   - the number of researcher names fits the operation, and a name or filter text is not blank,
  *     is at most [[PlanValidator.MaxTextChars]] characters and has no control character;
  *   - `limit` is at least 1 and is clamped to `rag.limits.maxResults`; without one the default is
  *     `rag.limits.maxCandidates`.
  *
  * Errors name a rule and a field, never a value. A plan that fails is not repaired or guessed.
  */
final class PlanValidator(cfg: ScholarChainConfig, served: ServedRun) {
  import PlanValidator._

  private val windowMap = cfg.spark.windows
  private val limits = cfg.rag.limits

  /** Each name or stem of an allowed metric, lower case, to the canonical name and whether it is a
    * bridge measure.
    */
  private val metricNames: Map[String, (String, Boolean)] = {
    val six = CollaborationMetric.values.map(_.wire)
    val byName = six.map(n => n.toLowerCase(java.util.Locale.ROOT) -> (n, false))
    val byStem = GraphReads.MetricStems.map { case (n, stem) =>
      stem.toLowerCase(java.util.Locale.ROOT) -> (n, false)
    }
    val bridge = RagRankingConfig.AllowedBridgeMetrics.map { s =>
      s.toLowerCase(java.util.Locale.ROOT) -> (s, true)
    }
    (byName ++ byStem ++ bridge).toMap
  }

  private def text(label: String, s: String): Either[String, String] = {
    val t = s.trim
    if (t.isEmpty) Left(label + ": blank")
    else if (t.length > MaxTextChars) Left(label + ": too long")
    else if (t.exists(c => c < ' ' || c == '\u007f')) Left(label + ": control character")
    else Right(t)
  }

  private def optText(label: String, s: Option[String]): Either[String, Option[String]] =
    s.map(_.trim).filter(_.nonEmpty) match {
      case None    => Right(None)
      case Some(v) => text(label, v).map(Some(_))
    }

  private def sequence[A](xs: List[Either[String, A]]): Either[List[String], List[A]] = {
    val errs = xs.collect { case Left(e) => e }
    if (errs.nonEmpty) Left(errs) else Right(xs.collect { case Right(a) => a })
  }

  private def nameCount(op: QueryOperation): (Int, Int) = op match {
    case QueryOperation.ResearcherRanking | QueryOperation.BridgeRanking |
        QueryOperation.TopicFilter | QueryOperation.InstitutionFilter =>
      (0, 0)
    case QueryOperation.MaxTeamSize | QueryOperation.DirectCoauthors |
        QueryOperation.ComponentLookup | QueryOperation.TemporalComparison =>
      (1, 1)
    case QueryOperation.ShortestPath        => (2, 2)
    case QueryOperation.CommunityComparison => (1, 2)
    case QueryOperation.SemanticExplanation => (0, 2)
  }

  /** The caller's constraints applied to validated plans (Phase 10, R-3). This is plan validation,
    * not a prompt: the model never sees a constraint, so the prompt hashes and the recordings stay
    * valid. With no constraint the plans come back untouched.
    *   - `operations`: keeps the plans whose operation is listed;
    *   - `window`: forces that window label on every plan. A temporal comparison needs two windows,
    *     so it cannot take one forced window and is removed;
    *   - `topK`: caps each plan's `limit` (a larger topK changes nothing).
    *
    * A plan whose window or limit changes is validated again from its fields, so its plan ID
    * follows its new parameters (the ID formula is the same one) and a forced window counts as
    * stated. No plan left, or a window that is not a configured label, is a NO_VALID_PLAN
    * abstention with a fixed sentence. `researcherIds` are applied by the resolver, not here.
    */
  def constrain(
      plans: List[ValidPlan],
      c: QueryConstraints
  ): Either[AbstentionSpec, List[ValidPlan]] = {
    def none(msg: String) = Left(AbstentionSpec(AbstentionReason.NoValidPlan, msg))
    if (c.window.isEmpty && c.topK.isEmpty && c.operations.isEmpty) Right(plans)
    else if (c.window.exists(w => !windowMap.contains(w)))
      none("The window constraint is not a configured window, so no plan can be made.")
    else {
      val byOperation =
        if (c.operations.isEmpty) plans else plans.filter(p => c.operations.contains(p.operation))
      val byWindow =
        if (c.window.isEmpty) byOperation
        else byOperation.filter(_.operation != QueryOperation.TemporalComparison)
      if (byWindow.isEmpty)
        none("No query plan is left after the constraints, so the question cannot be answered.")
      else {
        val rebuilt = byWindow.map { p =>
          val newLimit = c.topK.map(k => math.min(k, p.limit)).getOrElse(p.limit)
          val windowChanges =
            c.window.exists(w => !(p.windowStated && p.windowLabels == List(w)))
          if (!windowChanges && newLimit == p.limit) Right(p)
          else {
            val draft = PlanDraft(
              p.operation.wire,
              p.names,
              c.window.map(List(_)).getOrElse(if (p.windowStated) p.windowLabels else Nil),
              p.metric,
              p.topic,
              p.institution,
              p.venue,
              p.coauthor,
              Some(newLimit.toLong)
            )
            validate(List(draft)).map(_.head)
          }
        }
        if (rebuilt.exists(_.isLeft))
          none("No valid query plan could be made under the constraints.")
        else Right(rebuilt.collect { case Right(p) => p }.distinctBy(_.plan.planId))
      }
    }
  }

  /** The validated plans, or the list of rule violations (no value of the draft in them). */
  def validate(drafts: List[PlanDraft]): Either[List[String], List[ValidPlan]] =
    if (drafts.size > limits.maxOperations) Left(List("plans: more than the allowed operations"))
    else {
      val results = drafts.zipWithIndex.map { case (d, i) => one(d, "plans[" + i + "]") }
      val errs = results.collect { case Left(e) => e }.flatten
      // two identical plans are one plan: the bundle's plan IDs are distinct
      if (errs.nonEmpty) Left(errs)
      else Right(results.collect { case Right(p) => p }.distinctBy(_.plan.planId))
    }

  private def one(d: PlanDraft, at: String): Either[List[String], ValidPlan] = {
    val op = QueryOperation.fromWire(d.operation)
    if (op.isEmpty) Left(List(at + ".operation: not an allowed operation"))
    else {
      val o = op.get
      val errors = scala.collection.mutable.ListBuffer.empty[String]

      val names = sequence(d.researcherNames.map(text(at + ".researcherNames", _))) match {
        case Right(ns) => ns
        case Left(es)  => errors ++= es; Nil
      }
      val (minN, maxN) = nameCount(o)
      if (errors.isEmpty && (names.size < minN || names.size > maxN))
        errors += at + ".researcherNames: wrong count for the operation"
      if (names.map(Hashing.normalizeKey).distinct.size != names.size)
        errors += at + ".researcherNames: the same name twice"

      val labels = d.windows.map(_.trim)
      labels.foreach { l =>
        if (!windowMap.contains(l)) errors += at + ".windows: not a configured window label"
      }
      if (labels.distinct.size != labels.size) errors += at + ".windows: the same window twice"
      if (o == QueryOperation.TemporalComparison) {
        if (labels.size != 2) errors += at + ".windows: a temporal comparison needs two windows"
      } else if (labels.size > 1) errors += at + ".windows: more than one window"

      val metricCanon: Option[(String, Boolean)] =
        d.metric.map(_.trim).filter(_.nonEmpty).flatMap { m =>
          val found = metricNames.get(m.toLowerCase(java.util.Locale.ROOT))
          if (found.isEmpty) errors += at + ".metric: not an allowed metric"
          found
        }
      val metric: Option[String] = o match {
        case QueryOperation.ResearcherRanking =>
          metricCanon match {
            case Some((n, false)) => Some(n)
            case Some((_, true))  =>
              errors += at + ".metric: a bridge measure needs BRIDGE_RANKING"
              None
            case None => Some(CollaborationMetric.CR.wire)
          }
        case QueryOperation.BridgeRanking =>
          metricCanon match {
            case Some((n, true))  => Some(n)
            case Some((_, false)) =>
              errors += at + ".metric: BRIDGE_RANKING needs a bridge measure"
              None
            case None => Some(cfg.rag.ranking.bridgeMetric)
          }
        case QueryOperation.TemporalComparison => metricCanon.map(_._1)
        case _                                 => None
      }

      def opt(label: String, s: Option[String]): Option[String] =
        optText(at + "." + label, s) match {
          case Right(v) => v
          case Left(e)  => errors += e; None
        }
      val topic = opt("topic", d.topic)
      val institution = opt("institution", d.institution)
      val venue = opt("venue", d.venue)
      val coauthor = opt("coauthor", d.coauthor)
      if (o == QueryOperation.TopicFilter && topic.isEmpty)
        errors += at + ".topic: required for TOPIC_FILTER"
      if (o == QueryOperation.InstitutionFilter && institution.isEmpty)
        errors += at + ".institution: required for INSTITUTION_FILTER"

      d.limit.foreach(n => if (n < 1) errors += at + ".limit: must be at least 1")
      val limit: Int = d.limit match {
        case Some(n) if n >= 1 => math.min(n, limits.maxResults.toLong).toInt
        case _                 => limits.maxCandidates
      }

      if (errors.nonEmpty) Left(errors.toList)
      else {
        val stated = labels.nonEmpty
        val finalLabels = if (stated) labels else List(Windows.widest(windowMap))
        val params = scala.collection.mutable.LinkedHashMap.empty[String, String]
        names.zipWithIndex.foreach { case (n, i) => params("name." + i) = n }
        params("windows") = finalLabels.mkString(",")
        metric.foreach(params("metric") = _)
        topic.foreach(params("topic") = _)
        institution.foreach(params("institution") = _)
        venue.foreach(params("venue") = _)
        coauthor.foreach(params("coauthor") = _)
        params("limit") = limit.toString
        val window = Some(windowMap(finalLabels.head))
        val templateId = TemplateIds(o)
        val plan = QueryPlan(
          1,
          StableIds.queryPlanId(o, templateId, window, params.toMap),
          o,
          templateId,
          params.toMap,
          window,
          Provenance(
            SourceType.ScholarChain,
            served.datasetSnapshot,
            "query-planner",
            served.runId,
            PlanValidator.PolicyVersion,
            1
          )
        )
        Right(
          ValidPlan(
            plan,
            o,
            names,
            finalLabels,
            stated,
            metric,
            topic,
            institution,
            venue,
            coauthor,
            limit,
            windowMap
          )
        )
      }
    }
  }
}

object PlanValidator {

  val PolicyVersion: String = "query-plan-validator@1"
  val MaxTextChars: Int = 200

  /** The constant graph or vector template (the storage read) that serves each operation, and
    * nothing else. It is a label for the plan, not query text.
    */
  val TemplateIds: Map[QueryOperation, String] = Map(
    QueryOperation.ResearcherRanking -> "graph.topResearchers",
    QueryOperation.MaxTeamSize -> "graph.largestTeams",
    QueryOperation.DirectCoauthors -> "graph.strongestCoauthors",
    QueryOperation.ShortestPath -> "graph.boundedPath",
    QueryOperation.ComponentLookup -> "graph.componentMembers",
    QueryOperation.CommunityComparison ->
      "graph.communityMembers+crossCommunityEdges+neighboringCommunities",
    QueryOperation.BridgeRanking -> "graph.topResearchers.bridge",
    QueryOperation.TemporalComparison -> "graph.researcherProfile",
    QueryOperation.TopicFilter -> "graph.findTopics+researchersWithTopic",
    QueryOperation.InstitutionFilter -> "graph.findInstitutions+researchersAtInstitution",
    QueryOperation.SemanticExplanation -> "vector.query"
  )
}

/** The result of the QueryPlanner stage: the validated plans (one operation each). */
final case class PlannedQuestion(plans: List[ValidPlan])

/** QueryPlanner (stage 1): the model turns the question into a list of plans under `query-plan@1`,
  * then [[PlanValidator]] checks them.
  *
  * The question goes in a clearly marked data block, and the system prompt says it is data. A reply
  * that is not JSON, does not match the schema, or fails the validator is retried at most
  * `llm.maxStructuredRetries` times, with a note that names only the rules that failed; then the
  * answer abstains NO_VALID_PLAN. An empty plan list is a valid reply and abstains the same way:
  * the question cannot be answered with the allowed operations.
  */
final class QueryPlanner(
    assets: PromptAssets,
    cfg: ScholarChainConfig,
    validator: PlanValidator,
    caller: LlmCaller,
    maxQuestionChars: Int
) {

  private val schema = ujson.read(assets.planSchema.content)

  /** The user message: the window labels and the question inside its data block. */
  def userMessage(question: String): String =
    "CONFIGURED WINDOW LABELS: " + cfg.spark.windows.keys.toList.sorted.mkString(", ") + "\n" +
      "MAXIMUM PLANS: " + cfg.rag.limits.maxOperations + "\n" +
      "<<<QUESTION\n" + Facts.neutralize(question) + "\nQUESTION>>>"

  private def cleanQuestion(q: String): String =
    q.map(c => if (c >= ' ' && c != '\u007f' || c == '\n') c else ' ').trim

  def plan(question: String): Either[AbstentionSpec, PlannedQuestion] = {
    val q = cleanQuestion(question)
    if (q.isEmpty)
      Left(AbstentionSpec(AbstentionReason.NoValidPlan, "The question is empty."))
    else if (q.length > maxQuestionChars)
      Left(
        AbstentionSpec(
          AbstentionReason.NoValidPlan,
          "The question is longer than " + maxQuestionChars + " characters."
        )
      )
    else attempt(userMessage(q), 0)
  }

  private def attempt(user: String, n: Int): Either[AbstentionSpec, PlannedQuestion] = {
    val req = LlmRequest(
      "planner",
      assets.plannerPrompt.version,
      assets.planSchema.version,
      assets.planSchema.sha256,
      assets.plannerPrompt.content,
      user,
      assets.planSchema.content,
      cfg.llm.synthesisModelId,
      cfg.llm.plannerEffort,
      cfg.llm.runtimeMaxOutputTokens
    )
    caller.call(req, n) match {
      case Left(stop) => Left(stop)
      case Right(rep) =>
        parse(rep) match {
          case Right(Nil) =>
            Left(
              AbstentionSpec(
                AbstentionReason.NoValidPlan,
                "The question cannot be answered with the allowed operations."
              )
            )
          case Right(plans) => Right(PlannedQuestion(plans))
          case Left(codes)  =>
            caller.markInvalid()
            if (n >= cfg.llm.maxStructuredRetries)
              Left(
                AbstentionSpec(
                  AbstentionReason.NoValidPlan,
                  "No valid query plan could be made from the question (" +
                    (n + 1) + " attempt(s))."
                )
              )
            else
              attempt(
                user + "\nVALIDATION: your previous reply was rejected (" +
                  codes.take(5).mkString("; ") +
                  "). Reply again with only the JSON object that matches the schema.",
                n + 1
              )
        }
    }
  }

  private def parse(rep: LlmReply): Either[List[String], List[ValidPlan]] =
    if (rep.stopReason == "refusal") Left(List("reply: refusal"))
    else if (rep.stopReason == "max_tokens") Left(List("reply: cut at the token limit"))
    else
      try {
        val json = ujson.read(rep.text.trim)
        val problems = SchemaCheck.validate(schema, json)
        if (problems.nonEmpty) Left(problems)
        else validator.validate(json("plans").arr.toList.map(PlanDraft.fromJson))
      } catch { case NonFatal(_) => Left(List("reply: not JSON")) }
}
