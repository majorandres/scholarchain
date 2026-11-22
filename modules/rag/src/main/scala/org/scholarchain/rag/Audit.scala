package org.scholarchain.rag

import org.scholarchain.core.{
  AnswerClaim,
  AnswerResponse,
  EvidenceBundle,
  Hashing,
  QueryPlan,
  ScholarChainConfig
}
import org.scholarchain.storage.{
  BundleRecord,
  EvidenceBundles,
  QuerySessions,
  SessionRecord,
  WriteOnceResult
}

import java.nio.charset.StandardCharsets
import java.time.Instant
import scala.util.control.NonFatal

/** What the audit stage records about one question (phase-09 Q12, D10). It is rag's own JSON; no
  * typed record crosses a module here. If Phase 10 services must parse it, it moves to core then.
  */
final case class AuditInput(
    queryId: String,
    createdAt: Instant,
    question: String,
    plans: List[QueryPlan],
    resolvedResearcherIds: List[String],
    served: ServedRun,
    bundle: EvidenceBundle,
    assets: PromptAssets,
    cfg: ScholarChainConfig,
    calls: List[CallRecord],
    latenciesMs: List[(String, Long)],
    claims: List[(AnswerClaim, Verdict)],
    response: AnswerResponse,
    semanticSkipped: Option[String],
    semanticEntries: List[SemanticHit],
    semanticQueryTokens: Long,
    resolutions: List[ResolvedResearcher] = Nil,
    statedClaimTypes: List[String] = Nil,
    limitationsKept: Int = 0,
    limitationsDropped: Int = 0
)

/** The audit record of one question: its JSON text and the sha256 of that text. */
final case class AuditRecord(json: ujson.Obj, text: String, sha256: String)

/** `rag-audit@1`. One record per question, with every field the specification lists:
  *   - the query plans, the resolved researcher IDs, the evidence IDs (with type, window, pointer
  *     and content hash), the bundle ID and what a truncated bundle dropped;
  *   - the metric version and the graph run ID;
  *   - the prompt and schema versions with their sha256, the provider, the model ID and the effort
  *     of each stage;
  *   - the input and output tokens of every model call, the tokens used against the budget, and the
  *     latency of each stage;
  *   - the verification result of each claim (status and rule code) and the answer status;
  *   - the sha256 of the final answer text, and the response ID.
  *
  * It holds no thinking text, no key, and no full retrieved text: evidence is listed by ID, hash
  * and pointer only, semantic entries by key, S3 pointer and text hash, and the question by its
  * sha256 and length. The abstention message is a fixed sentence and holds no model text.
  */
object AuditRecords {

  val Version: String = "rag-audit@1"

  private def sha(s: String): String = Hashing.sha256Hex(s.getBytes(StandardCharsets.UTF_8))

  private def assetJson(a: Asset): ujson.Value =
    ujson.Obj("name" -> a.name, "version" -> a.version, "file" -> a.file, "sha256" -> a.sha256)

  def build(in: AuditInput): AuditRecord = {
    val r = in.response
    val inTokens = in.calls.map(_.inputTokens).sum
    val outTokens = in.calls.map(_.outputTokens).sum
    val json = ujson.Obj(
      "auditVersion" -> Version,
      "queryId" -> in.queryId,
      "createdAt" -> in.createdAt.toString,
      "questionSha256" -> sha(in.question),
      "questionChars" -> in.question.length,
      "plans" -> ujson.Arr.from(in.plans.map(p => upickle.default.writeJs(p))),
      "resolvedResearcherIds" -> ujson.Arr.from(in.resolvedResearcherIds.map(ujson.Str(_))),
      // additive to rag-audit@1: per resolved researcher, the name matches that were not counted
      "nameResolution" -> ujson.Arr.from(
        in.resolutions.map(r =>
          ujson.Obj(
            "researcherId" -> r.researcherId,
            "resolved" -> r.resolved,
            "unresolvedNameMatches" -> r.unresolvedNameMatches,
            "unresolvedResearchers" -> r.unresolvedResearchers,
            "skippedHints" -> ujson.Arr.from(r.skippedHints.map(ujson.Str(_)))
          ): ujson.Value
        )
      ),
      // additive to rag-audit@1: the model's limitations that the answer kept (under a label) and
      // dropped (they held a figure), review finding 2
      "limitations" -> ujson.Obj(
        "kept" -> in.limitationsKept,
        "dropped" -> in.limitationsDropped
      ),
      "run" -> ujson.Obj(
        "runId" -> in.served.runId,
        "datasetSnapshot" -> in.served.datasetSnapshot,
        "graphVersion" -> in.served.graphVersion,
        "metricVersion" -> in.served.metricVersion
      ),
      "bundleId" -> in.bundle.bundleId,
      "evidence" -> ujson.Arr.from(
        in.bundle.items.map(i =>
          ujson.Obj(
            "evidenceId" -> i.evidenceId,
            "evidenceType" -> i.evidenceType.wire,
            "subjectIds" -> ujson.Arr.from(i.subjectIds.map(ujson.Str(_))),
            "contentHash" -> i.contentHash,
            "s3Pointer" -> Facts.str(i.s3Pointer),
            "window" -> i.window
              .map(w => ujson.Obj("startYear" -> w.startYear, "endYear" -> w.endYear): ujson.Value)
              .getOrElse(ujson.Null)
          ): ujson.Value
        )
      ),
      "truncation" -> in.bundle.truncation
        .map(t =>
          ujson.Obj(
            "reasons" -> ujson.Arr.from(t.reasons.map(x => ujson.Str(x.wire))),
            "droppedByType" -> ujson.Obj.from(
              t.droppedByType.toList.sortBy(_._1).map { case (k, n) =>
                k -> (ujson.Num(n.toDouble): ujson.Value)
              }
            )
          ): ujson.Value
        )
        .getOrElse(ujson.Null),
      "prompts" -> ujson.Arr(assetJson(in.assets.plannerPrompt), assetJson(in.assets.answerPrompt)),
      "schemas" -> ujson.Arr(
        assetJson(in.assets.planSchema),
        assetJson(in.assets.answerSchema),
        assetJson(in.assets.bundleSchema)
      ),
      "models" -> ujson.Obj(
        "provider" -> in.cfg.llm.provider.wire,
        "modelId" -> in.cfg.llm.synthesisModelId,
        "plannerEffort" -> in.cfg.llm.plannerEffort,
        "synthesisEffort" -> in.cfg.llm.synthesisEffort,
        "maxOutputTokensPerCall" -> in.cfg.llm.runtimeMaxOutputTokens
      ),
      "calls" -> ujson.Arr.from(
        in.calls.map(c =>
          ujson.Obj(
            "stage" -> c.stage,
            "attempt" -> c.attempt,
            "inputTokens" -> c.inputTokens.toDouble,
            "outputTokens" -> c.outputTokens.toDouble,
            "stopReason" -> c.stopReason,
            "latencyMs" -> c.latencyMs.toDouble,
            "outcome" -> c.outcome
          ): ujson.Value
        )
      ),
      "tokens" -> ujson.Obj(
        "input" -> inTokens.toDouble,
        "output" -> outTokens.toDouble,
        "budget" -> in.cfg.llm.maxTokensPerQuery,
        "semanticQueryEmbedding" -> in.semanticQueryTokens.toDouble
      ),
      "latencyMs" -> ujson.Obj.from(
        in.latenciesMs.map { case (k, v) => k -> (ujson.Num(v.toDouble): ujson.Value) }
      ),
      "semantic" -> ujson.Obj(
        "skipped" -> Facts.str(in.semanticSkipped),
        "entries" -> ujson.Arr.from(
          in.semanticEntries.map(h =>
            ujson.Obj(
              "key" -> h.key,
              "documentType" -> h.documentType,
              "score" -> h.score,
              "textS3Uri" -> h.textS3Uri,
              "textHash" -> h.textHash
            ): ujson.Value
          )
        )
      ),
      "verification" -> ujson.Arr.from(
        in.claims.zipWithIndex.map { case ((c, v), i) =>
          ujson.Obj(
            "claimId" -> c.claimId,
            "claimType" -> c.claimType.wire,
            // the type the model wrote, before the core validator may have downgraded the claim
            "statedClaimType" -> in.statedClaimTypes
              .lift(i)
              .map(t => ujson.Str(t): ujson.Value)
              .getOrElse(ujson.Null),
            "status" -> c.status.wire,
            "reason" -> v.reason,
            "evidenceIds" -> ujson.Arr.from(c.evidenceIds.map(ujson.Str(_)))
          ): ujson.Value
        }
      ),
      "answerStatus" -> r.answerStatus
        .map(s => ujson.Str(s.wire): ujson.Value)
        .getOrElse(ujson.Null),
      "abstention" -> r.abstention
        .map(a =>
          ujson.Obj("reason" -> a.reason.wire, "candidates" -> a.candidates.size): ujson.Value
        )
        .getOrElse(ujson.Null),
      "responseId" -> r.responseId,
      "answerSha256" -> sha(r.answerText)
    )
    val text = ujson.write(json)
    AuditRecord(json, text, sha(text))
  }
}

sealed trait AuditWriteResult
object AuditWriteResult {
  case object Written extends AuditWriteResult
  case object Unchanged extends AuditWriteResult
  final case class Conflict(existingSha256: String) extends AuditWriteResult
  final case class Failed(kind: String) extends AuditWriteResult
}

/** The audit stage's write: the record goes to the `EvidenceBundles` port (written once, keyed by
  * query ID and bundle ID) and a compact session summary goes to the `QuerySessions` port (it
  * expires `ttlSeconds` after creation). A failing store does not hide the answer: the result says
  * so.
  */
final class AuditWriter(
    bundles: EvidenceBundles,
    sessions: QuerySessions,
    ttlSeconds: Long,
    now: () => Instant
) {

  def write(in: AuditInput, rec: AuditRecord): AuditWriteResult =
    try {
      val created = in.createdAt
      val result = bundles.write(
        BundleRecord(in.queryId, in.bundle.bundleId, rec.sha256, created.toString, rec.text)
      ) match {
        case WriteOnceResult.Written        => AuditWriteResult.Written
        case WriteOnceResult.Unchanged      => AuditWriteResult.Unchanged
        case WriteOnceResult.Conflict(e, _) => AuditWriteResult.Conflict(e)
      }
      val summary = ujson.Obj(
        "queryId" -> in.queryId,
        "bundleId" -> in.bundle.bundleId,
        "responseId" -> in.response.responseId,
        "auditSha256" -> rec.sha256,
        "answerStatus" -> in.response.answerStatus
          .map(s => ujson.Str(s.wire): ujson.Value)
          .getOrElse(ujson.Null),
        "abstention" -> in.response.abstention
          .map(a => ujson.Str(a.reason.wire): ujson.Value)
          .getOrElse(ujson.Null)
      )
      val sec = created.getEpochSecond
      sessions.save(SessionRecord(in.queryId, sec, sec + ttlSeconds, ujson.write(summary)))
      result
    } catch { case NonFatal(e) => AuditWriteResult.Failed(e.getClass.getSimpleName) }
}
