package org.scholarchain.rag

import org.scholarchain.core.{
  Abstention,
  AbstentionReason,
  AnswerClaim,
  AnswerResponse,
  EvidenceBundle,
  Hashing,
  Ids,
  Provenance,
  QueryConstraints,
  QueryPlan,
  RetrievalMode,
  ScholarChainConfig,
  SourceType,
  StableIds,
  TimeWindow,
  VerificationStatus
}
import org.scholarchain.storage.{EvidenceBundles, GraphReader, QuerySessions}

import java.time.Instant
import scala.util.control.NonFatal

/** The wall clock of one question. `nanos` times the stages, `instant` stamps the audit record.
  * Tests inject fixed values.
  */
final case class RuntimeClock(nanos: () => Long, instant: () => Instant) {
  def millis: () => Long = () => nanos() / 1000000L
}
object RuntimeClock {
  val system: RuntimeClock = RuntimeClock(() => System.nanoTime(), () => Instant.now())
}

/** Settings of the workflow, read from `cfg.rag.runtime.*` (Phase 9, H3). No value is a code
  * default: [[RuntimeOptions.fromConfig]] is the only way the runtime gets them, unless a caller
  * passes its own.
  *   - `maxQuestionChars`: a longer question abstains (NO_VALID_PLAN);
  *   - `sessionTtlSeconds`: how long the `QuerySessions` entry of a question lives;
  *   - `restrictSemanticToRun`: search only vectors of the served run (used where the semantic
  *     stage is built, see [[SemanticRetrieval.forRuntime]]).
  */
final case class RuntimeOptions(
    maxQuestionChars: Int,
    sessionTtlSeconds: Long,
    restrictSemanticToRun: Boolean
)

object RuntimeOptions {
  def fromConfig(cfg: ScholarChainConfig): RuntimeOptions =
    RuntimeOptions(
      cfg.rag.runtime.maxQuestionChars,
      cfg.rag.runtime.sessionTtlSeconds,
      cfg.rag.runtime.restrictSemanticToRun
    )
}

/** The audit ports of a runtime (none: no audit record is written). */
final case class AuditPorts(bundles: EvidenceBundles, sessions: QuerySessions)

/** Everything the runtime needs, injected. Nothing here knows about HTTP. */
final case class RuntimeDeps(
    cfg: ScholarChainConfig,
    assets: PromptAssets,
    llm: LlmPort,
    reader: GraphReader,
    semantic: SemanticRetrieval,
    audit: Option[AuditPorts],
    clock: RuntimeClock = RuntimeClock.system,
    options: Option[RuntimeOptions] = None
)

/** Evidence gathered for a list of plans: what the graph layer of the benchmark checks. */
final case class Gathered(
    served: ServedRun,
    plans: List[ValidPlan],
    researchers: Map[String, List[ResolvedResearcher]],
    bundle: EvidenceBundle,
    semanticSkipped: Option[String],
    semantic: List[SemanticHit],
    semanticQueryTokens: Long
)

/** What one question produced: the answer, the evidence it rests on, and the trace. */
final case class RuntimeResult(
    queryId: String,
    response: AnswerResponse,
    bundle: EvidenceBundle,
    plans: List[QueryPlan],
    claims: List[(AnswerClaim, Verdict)],
    calls: List[CallRecord],
    latenciesMs: List[(String, Long)],
    semanticSkipped: Option[String],
    audit: AuditRecord,
    auditWrite: Option[AuditWriteResult],
    itemsWrite: Option[ItemsWriteResult] = None
) {
  def tokens: (Long, Long) = (calls.map(_.inputTokens).sum, calls.map(_.outputTokens).sum)
}

/** The graph holds no run to report with. A caller maps it to its own error. */
final class NoServedRun(msg: String) extends RuntimeException(msg)

/** One question as the service asks it (Phase 10, R-1, R-3, P4). Nothing here knows about HTTP.
  *   - `queryId`: made by the caller (`StableIds.newQueryId`) before the job starts, so the
  *     idempotency record and the job can name it. The audit record and the session summary use it.
  *     It must be a query ID;
  *   - `constraints`: applied after planning, never in a prompt (see [[Runtime.answer]]);
  *   - `onStage`: called with the stage's name when each stage starts, before its work. The stage
  *     names are `plan`, `resolve`, `retrieve`, `semantic`, `evidence`, `synthesis`, `verify` (only
  *     the stages that start) and `audit` (always last). A listener that throws is ignored;
  *   - `plans`: plans given instead of planned by the model (tests and the graph layer of the
  *     benchmark). They pass through the same validator and the same constraints;
  *   - `retrievalMode` (Phase 13): `Fused` (the default) runs the graph and the semantic retrieval
  *     as before; `Graph` skips the semantic retrieval (no question embedding, no vector search);
  *     `Vector` skips the graph retrieval stages (metrics, paths, communities). Researcher
  *     resolution always runs, so an ambiguous or unknown name still abstains. The mode is written
  *     to the audit record when it is not `Fused`;
  *   - `requestId`, `traceId`: the caller's request and trace IDs, copied into the audit record
  *     when present (Phase 10, M5). They are never used in any decision.
  */
final case class RuntimeRequest(
    question: String,
    queryId: String,
    constraints: QueryConstraints = QueryConstraints.empty,
    onStage: String => Unit = _ => (),
    plans: Option[List[PlanDraft]] = None,
    retrievalMode: RetrievalMode = RetrievalMode.Default,
    requestId: Option[String] = None,
    traceId: Option[String] = None
)

/** The collaboration-analysis workflow (phase-09 Q1, Q2): ten stages in a fixed order, each with
  * typed input and output, called by [[Runtime.answer]]. The model never chooses a tool or a query.
  *
  * {{{
  *  1 QueryPlanner         model   question          -> plans (validated, one operation each)
  *  2 ResearcherResolver   code    names             -> researcher IDs, or an abstention
  *  3 CollaborationMetrics code    plans             -> metric facts
  *  4 PathFinder           code    plans             -> path and edge facts
  *  5 CommunityAnalyst     code    plans             -> community and bridge facts
  *  6 SemanticContext      code    question          -> semantic entries
  *  7 EvidenceBuilder      code    facts             -> bounded EvidenceBundle
  *  8 AnswerSynthesis      model   bundle            -> typed claims
  *  9 ClaimVerification    code    claims, bundle    -> a verdict per claim, the final text
  * 10 Audit                code    everything        -> one audit record
  * }}}
  *
  * Only stages 1 and 8 call the model. An abstention (no valid plan, an ambiguous or unknown
  * researcher, insufficient evidence, a model failure, an exceeded token budget) is an answer with
  * an `Abstention`, not an exception.
  */
final class Runtime(deps: RuntimeDeps) {

  private val cfg = deps.cfg
  private val clock = deps.clock
  private val options: RuntimeOptions = deps.options.getOrElse(RuntimeOptions.fromConfig(cfg))

  /** The configuration the workflow runs with. */
  def config: ScholarChainConfig = cfg

  private def served(): ServedRun = {
    val snaps =
      try deps.reader.snapshots()
      catch {
        case NonFatal(e) =>
          throw new NoServedRun("the graph snapshot could not be read: " + e.getClass.getSimpleName)
      }
    snaps.sortBy(_.runId).headOption match {
      case None =>
        throw new NoServedRun("the graph holds no DatasetSnapshot, so no run can be reported")
      case Some(s) =>
        ServedRun(
          s.runId,
          s.datasetSnapshot.getOrElse("unknown"),
          s.graphVersion.getOrElse("unknown"),
          s.metricVersion.getOrElse("unknown")
        )
    }
  }

  /** The answer to a question. The planner calls the model. */
  def answer(question: String): RuntimeResult = run(question, None)

  /** The answer to a question as the service asks it: with the caller's query ID, constraints and
    * stage listener (see [[RuntimeRequest]]). With no constraint it is exactly `answer(question)`
    * but for the query ID.
    *
    * Constraints are applied after planning, in plan validation and name resolution, never in a
    * prompt, so no prompt hash and no recording changes:
    *   - `window` forces that window on every plan (a temporal comparison, which needs two windows,
    *     is removed);
    *   - `topK` caps each plan's k;
    *   - `operations` keeps only the plans whose operation is listed; if none remains, or the
    *     window is not a configured label, the answer is the NO_VALID_PLAN abstention;
    *   - `researcherIds` settle a name ([[ResearcherResolver]]). An ID that is not in the graph, or
    *     that matches no name in the question, abstains RESEARCHER_NOT_FOUND, never
    *     INSUFFICIENT_EVIDENCE (H9).
    *
    * A malformed query ID is a programming error: it throws `IllegalArgumentException` before any
    * work.
    */
  def answer(request: RuntimeRequest): RuntimeResult = {
    if (!Ids.isQueryId(request.queryId))
      throw new IllegalArgumentException("the query ID is not a well-formed sc-query ID")
    run(
      request.question,
      request.plans,
      Some(request.queryId),
      request.constraints,
      request.onStage,
      request.retrievalMode,
      request.requestId,
      request.traceId
    )
  }

  /** The answer with the plans given instead of planned by the model. The plans pass through the
    * same [[PlanValidator]]. For the graph layer of the benchmark and for tests; it calls the model
    * once, for the synthesis.
    */
  def answerWithPlans(question: String, drafts: List[PlanDraft]): RuntimeResult =
    run(question, Some(drafts))

  /** Stages 2 to 7 only, for plans given directly: no model call. Returns the abstention when one
    * of them stops.
    */
  def gather(
      question: String,
      drafts: List[PlanDraft],
      constraints: QueryConstraints = QueryConstraints.empty,
      mode: RetrievalMode = RetrievalMode.Default
  ): Either[AbstentionSpec, Gathered] = {
    val s = served()
    val timer = new StageTimer(clock.millis)
    try {
      val plans = constrained(s, drafts, constraints) match {
        case Left(spec) => throw new AbstainException(spec)
        case Right(p)   => p
      }
      Right(gatherPlans(question, s, plans, timer, constraints.researcherIds.toSet, mode))
    } catch { case a: AbstainException => Left(a.spec) }
  }

  /** Validated, then constrained (see [[PlanValidator.constrain]]). */
  private def constrained(
      s: ServedRun,
      drafts: List[PlanDraft],
      constraints: QueryConstraints
  ): Either[AbstentionSpec, List[ValidPlan]] =
    validate(s, drafts).flatMap(new PlanValidator(cfg, s).constrain(_, constraints))

  private def validate(
      s: ServedRun,
      drafts: List[PlanDraft]
  ): Either[AbstentionSpec, List[ValidPlan]] =
    if (drafts.isEmpty)
      Left(
        AbstentionSpec(
          AbstentionReason.NoValidPlan,
          "The question cannot be answered with the allowed operations."
        )
      )
    else
      new PlanValidator(cfg, s).validate(drafts) match {
        case Right(p) => Right(p)
        case Left(_)  =>
          Left(
            AbstentionSpec(
              AbstentionReason.NoValidPlan,
              "No valid query plan could be made from the question."
            )
          )
      }

  private def gatherPlans(
      question: String,
      s: ServedRun,
      plans: List[ValidPlan],
      timer: StageTimer,
      chosen: Set[String] = Set.empty,
      mode: RetrievalMode = RetrievalMode.Default
  ): Gathered = {
    def guarded[A](what: String)(body: => A): A =
      try body
      catch {
        case a: AbstainException => throw a
        case NonFatal(e)         =>
          throw new AbstainException(
            AbstentionSpec(
              AbstentionReason.InsufficientEvidence,
              "An internal error stopped " + what + " (" + e.getClass.getSimpleName + ")."
            )
          )
      }
    val resolver = new ResearcherResolver(deps.reader, cfg, s, chosen)
    val who = timer.time("resolve")(guarded("name resolution")(resolver.resolve(plans)))
    val retrieval = new GraphRetrieval(deps.reader, cfg, s)
    val graph = timer.time("retrieve")(
      if (mode == RetrievalMode.Vector) Nil
      else
        guarded("graph retrieval")(plans.flatMap(p => retrieval.retrieve(p, who(p.plan.planId))))
    )
    val sem = timer.time("semantic")(
      if (mode == RetrievalMode.Graph)
        SemanticOutcome.Skipped("semantic retrieval was not run: the retrieval mode is graph")
      else deps.semantic.retrieve(question, s.runId)
    )
    val (semDrafts, skipped, hits, tokens) = sem match {
      case rt @ SemanticOutcome.Retrieved(ctx, tk, failed) =>
        val notes = List(
          if (failed > 0) Some(failed.toString + " index search(es) failed") else None,
          if (rt.staleExcluded > 0)
            Some(
              rt.staleExcluded.toString + " vector(s) of another embedding model or template version left out"
            )
          else None
        ).flatten
        (
          deps.semantic.drafts(ctx),
          if (notes.isEmpty) None else Some(notes.mkString("; ")),
          ctx.entries.map(_.hit),
          tk
        )
      case SemanticOutcome.Skipped(why) => (Nil, Some(why), Nil, 0L)
    }
    val builder = new EvidenceBuilder(cfg, s)
    val bundle = timer.time("evidence")(
      builder.build(
        plans.map(_.plan.planId),
        windowsOf(plans),
        graph,
        semDrafts
      )
    )
    Gathered(s, plans, who, bundle, skipped, hits, tokens)
  }

  /** One deterministic limits note per resolved researcher that had unresolved name matches: the
    * unresolved author mentions and unresolved researchers that share the name are not counted as
    * researchers. It is added to the answer text; the synthesis input does not change.
    */
  private def unresolvedNotes(who: Map[String, List[ResolvedResearcher]]): List[String] =
    who.toList
      .sortBy(_._1)
      .flatMap(_._2)
      .filter(_.unresolvedNameMatches > 0)
      .map(r => (r.queryName.trim.toLowerCase, r))
      .distinctBy(_._1)
      .map { case (_, r) =>
        val mentions = r.unresolvedNameMatches - r.unresolvedResearchers
        val parts = List(
          if (r.unresolvedResearchers > 0)
            Some(r.unresolvedResearchers.toString + " unresolved researcher record(s)")
          else None,
          if (mentions > 0) Some(mentions.toString + " unresolved author mention(s)") else None
        ).flatten
        parts.mkString(" and ") + " with the name \"" +
          Facts.clean(r.queryName, 80) + "\" exist in the graph and are not counted as researchers."
      } ++ skippedHintNotes(who)

  /** One note per hint of the question that the resolver could not use, because the graph read for
    * it came back full (its limit reached).
    */
  private def skippedHintNotes(who: Map[String, List[ResolvedResearcher]]): List[String] =
    who.toList
      .sortBy(_._1)
      .flatMap(_._2)
      .flatMap(_.skippedHints)
      .distinct
      .map(h =>
        "Note: the question's " + h + " hint was not used to pick the researcher, because the " +
          "graph read for it returned its full limit."
      )

  private def windowsOf(plans: List[ValidPlan]): List[TimeWindow] =
    plans.flatMap(p => p.windowLabels.map(p.windowRange)).distinct

  private def abstention(
      s: ServedRun,
      spec: AbstentionSpec,
      planIds: List[String],
      windows: List[TimeWindow],
      bundle: EvidenceBundle,
      claims: List[AnswerClaim] = Nil
  ): AnswerResponse = {
    val prov = Provenance(
      SourceType.ScholarChain,
      s.datasetSnapshot,
      "answer",
      s.runId,
      "runtime-answer@1",
      1
    )
    val abst = Abstention(
      1,
      spec.reason,
      spec.message,
      spec.candidates,
      Provenance(
        SourceType.ScholarChain,
        s.datasetSnapshot,
        "abstention",
        s.runId,
        "runtime-answer@1",
        1
      )
    )
    AnswerResponse(
      1,
      StableIds.responseId(
        planIds,
        bundle.bundleId,
        spec.message,
        Some(spec.reason),
        claims.map(_.claimId)
      ),
      planIds,
      bundle.bundleId,
      windows,
      s.metricVersion,
      s.runId,
      spec.message,
      VerificationStatus.weakestKept(claims.map(_.status)),
      claims,
      Some(abst),
      prov
    )
  }

  private def run(
      question: String,
      fixedPlans: Option[List[PlanDraft]],
      givenQueryId: Option[String] = None,
      constraints: QueryConstraints = QueryConstraints.empty,
      onStage: String => Unit = _ => (),
      mode: RetrievalMode = RetrievalMode.Default,
      requestId: Option[String] = None,
      traceId: Option[String] = None
  ): RuntimeResult = {
    val s = served()
    val timer = new StageTimer(clock.millis, onStage)
    val caller = new LlmCaller(deps.llm, cfg.llm.maxTokensPerQuery.toLong, clock.millis)
    val started = clock.instant()
    val queryId = givenQueryId.getOrElse(
      Hashing.hashedId("sc-query", List(question, started.toEpochMilli.toString))
    )
    val builder = new EvidenceBuilder(cfg, s)

    var plans = List.empty[ValidPlan]
    var gathered: Option[Gathered] = None
    var claims = List.empty[(AnswerClaim, Verdict)]
    var stated = List.empty[String]
    var abstainClaims = List.empty[AnswerClaim]
    var limitsKept = 0
    var limitsDropped = 0

    val response: AnswerResponse =
      try {
        val planned: List[ValidPlan] = timer.time("plan") {
          val proposed = fixedPlans match {
            case Some(drafts) =>
              validate(s, drafts) match {
                case Left(spec) => throw new AbstainException(spec)
                case Right(p)   => p
              }
            case None =>
              val planner = new QueryPlanner(
                deps.assets,
                cfg,
                new PlanValidator(cfg, s),
                caller,
                options.maxQuestionChars
              )
              planner.plan(question) match {
                case Left(spec) => throw new AbstainException(spec)
                case Right(pq)  => pq.plans
              }
          }
          // the caller's constraints, after planning and never in a prompt (R-3)
          new PlanValidator(cfg, s).constrain(proposed, constraints) match {
            case Left(spec) => throw new AbstainException(spec)
            case Right(p)   => p
          }
        }
        plans = planned
        val g = gatherPlans(question, s, planned, timer, constraints.researcherIds.toSet, mode)
        gathered = Some(g)
        if (g.bundle.items.isEmpty)
          throw new AbstainException(
            AbstentionSpec(
              AbstentionReason.InsufficientEvidence,
              "No evidence was found for this question, so no answer is given."
            )
          )
        val synth = new AnswerSynthesis(deps.assets, cfg, caller)
        val out = timer.time("synthesis")(synth.synthesize(question, planned, g.bundle)) match {
          case Left(spec) => throw new AbstainException(spec)
          case Right(o)   => o
        }
        stated = out.claims.map(_.claimType.wire)
        val verifier = new ClaimVerifier(cfg)
        val verdicts = timer.time("verify")(verifier.verify(out.claims, g.bundle))
        val notes = List(
          if (planned.exists(!_.windowStated))
            Some(
              "Window: " + planned
                .filterNot(_.windowStated)
                .map(_.firstWindow)
                .distinct
                .mkString(", ") +
                " (the question named no window, so the widest configured window was used)."
            )
          else None
        ).flatten ++ unresolvedNotes(g.researchers) ++ List(
          g.bundle.truncation.map(t =>
            "Note: the evidence bundle was truncated; items dropped by type: " +
              t.droppedByType.toList
                .sortBy(_._1)
                .map { case (k, n) => k + "=" + n }
                .mkString(", ") + "."
          )
        ).flatten
        val assembled = AnswerAssembler.assemble(out, verdicts, cfg.spark.windows, s, notes)
        // the effective verdicts: a claim the core validator downgraded carries its own code
        claims = assembled.claims.zip(assembled.verdicts)
        limitsKept = assembled.limitationsKept
        limitsDropped = assembled.droppedLimitations
        if (assembled.claims.forall(c => !VerificationStatus.requiresEvidence(c.status))) {
          // nothing is dropped: the abstaining response keeps the removed claims and their status
          abstainClaims = assembled.claims
          throw new AbstainException(
            AbstentionSpec(
              AbstentionReason.InsufficientEvidence,
              "No claim of the answer could be verified against the evidence, so no answer is given."
            )
          )
        }
        val planIds = planned.map(_.plan.planId)
        val prov = Provenance(
          SourceType.ScholarChain,
          s.datasetSnapshot,
          "answer",
          s.runId,
          "runtime-answer@1",
          1
        )
        AnswerResponse(
          1,
          StableIds.responseId(
            planIds,
            g.bundle.bundleId,
            assembled.text,
            None,
            assembled.claims.map(_.claimId)
          ),
          planIds,
          g.bundle.bundleId,
          windowsOf(planned),
          s.metricVersion,
          s.runId,
          assembled.text,
          assembled.status,
          assembled.claims,
          None,
          prov
        )
      } catch {
        case a: AbstainException =>
          val planIds = plans.map(_.plan.planId)
          val bundle = gathered.map(_.bundle).getOrElse(builder.empty(planIds, windowsOf(plans)))
          abstention(s, a.spec, planIds, windowsOf(plans), bundle, abstainClaims)
      }

    val bundle = gathered
      .map(_.bundle)
      .getOrElse(
        builder.empty(plans.map(_.plan.planId), windowsOf(plans))
      )
    val resolvedIds =
      gathered.map(_.researchers.values.flatten.map(_.researcherId).toList.distinct).getOrElse(Nil)
    val input = AuditInput(
      queryId,
      started,
      question,
      plans.map(_.plan),
      resolvedIds,
      s,
      bundle,
      deps.assets,
      cfg,
      caller.calls,
      timer.latencies,
      claims,
      response,
      gathered.flatMap(_.semanticSkipped),
      gathered.map(_.semantic).getOrElse(Nil),
      gathered.map(_.semanticQueryTokens).getOrElse(0L),
      gathered.map(_.researchers.toList.sortBy(_._1).flatMap(_._2)).getOrElse(Nil),
      stated,
      limitsKept,
      limitsDropped,
      gathered.flatMap(g => ScoreComponents.of(g.plans, g.researchers, g.bundle)),
      mode,
      requestId,
      traceId
    )
    timer.announce("audit")
    val rec = AuditRecords.build(input)
    val written = deps.audit.map { ports =>
      new AuditWriter(ports.bundles, ports.sessions, options.sessionTtlSeconds, clock.instant)
        .writeAll(input, rec)
    }
    RuntimeResult(
      queryId,
      response,
      bundle,
      plans.map(_.plan),
      claims,
      caller.calls,
      timer.latencies,
      gathered.flatMap(_.semanticSkipped),
      rec,
      written.map(_.audit),
      written.map(_.items)
    )
  }
}
