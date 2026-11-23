package org.scholarchain.rag

import org.scholarchain.core.{
  AnswerClaim,
  AnswerResponse,
  AuditAbstention,
  AuditAsset,
  AuditCall,
  AuditEvidence,
  AuditLimitations,
  AuditModels,
  AuditNameResolution,
  AuditPlanScores,
  AuditRun,
  AuditSemantic,
  AuditSemanticEntry,
  AuditStageLatency,
  AuditTokens,
  AuditVerification,
  EvidenceBundle,
  Hashing,
  QueryPlan,
  RagAuditRecord,
  RetrievalMode,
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

/** What the audit stage records about one question (phase-09 Q12, D10). Phase 10 (P2): the record
  * itself is the core type [[RagAuditRecord]], which services parses for the explain API; this is
  * only the runtime's input to it. `scoreComponents` is the Phase 10 addition (S11): the stored
  * metric values a ranking used, or none when no plan was ordered by a stored metric.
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
    limitationsDropped: Int = 0,
    scoreComponents: Option[List[AuditPlanScores]] = None,
    retrievalMode: RetrievalMode = RetrievalMode.Default,
    requestId: Option[String] = None,
    traceId: Option[String] = None
)

/** The audit record of one question: the core record, its JSON object, the text, and the sha256 of
  * that text. `json` and `text` are what [[RagAuditRecord.toJson]] and [[RagAuditRecord.write]]
  * give for `record`; no JSON is built in this module any more.
  */
final case class AuditRecord(
    json: ujson.Obj,
    text: String,
    sha256: String,
    record: RagAuditRecord
)

/** `rag-audit@1`. One record per question, with every field the specification lists:
  *   - the query plans, the resolved researcher IDs, the evidence IDs (with type, window, pointer
  *     and content hash), the bundle ID and what a truncated bundle dropped;
  *   - the metric version and the graph run ID;
  *   - the prompt and schema versions with their sha256, the provider, the model ID and the effort
  *     of each stage;
  *   - the input and output tokens of every model call, the tokens used against the budget, and the
  *     latency of each stage;
  *   - the verification result of each claim (status and rule code) and the answer status;
  *   - the sha256 of the final answer text, and the response ID;
  *   - Phase 10: the score components of a ranking (absent when no plan has one).
  *
  * It holds no thinking text, no key, and no full retrieved text: evidence is listed by ID, hash
  * and pointer only, semantic entries by key, S3 pointer and text hash, and the question by its
  * sha256 and length. The abstention message is a fixed sentence and holds no model text.
  *
  * The bytes are the bytes of Phase 9: `nameResolution`, `limitations` and each verification's
  * `statedClaimType` are always written (as `Some`), as the Phase 9 code did, and a record without
  * `scoreComponents` is identical to a Phase 9 record. The golden files in
  * `src/test/resources/audit-golden/` freeze that.
  */
object AuditRecords {

  val Version: String = RagAuditRecord.Version

  private def sha(s: String): String = Hashing.sha256Hex(s.getBytes(StandardCharsets.UTF_8))

  private def asset(a: Asset): AuditAsset = AuditAsset(a.name, a.version, a.file, a.sha256)

  /** The core record for one question. */
  def record(in: AuditInput): RagAuditRecord = {
    val r = in.response
    val inTokens = in.calls.map(_.inputTokens).sum
    val outTokens = in.calls.map(_.outputTokens).sum
    RagAuditRecord(
      Version,
      in.queryId,
      in.createdAt.toString,
      sha(in.question),
      in.question.length,
      in.plans,
      in.resolvedResearcherIds,
      Some(
        in.resolutions.map(x =>
          AuditNameResolution(
            x.researcherId,
            x.resolved,
            x.unresolvedNameMatches,
            x.unresolvedResearchers,
            x.skippedHints
          )
        )
      ),
      Some(AuditLimitations(in.limitationsKept, in.limitationsDropped)),
      AuditRun(
        in.served.runId,
        in.served.datasetSnapshot,
        in.served.graphVersion,
        in.served.metricVersion
      ),
      in.bundle.bundleId,
      in.bundle.items.map(i =>
        AuditEvidence(
          i.evidenceId,
          i.evidenceType,
          i.subjectIds,
          i.contentHash,
          i.s3Pointer,
          i.window
        )
      ),
      in.bundle.truncation,
      List(asset(in.assets.plannerPrompt), asset(in.assets.answerPrompt)),
      List(
        asset(in.assets.planSchema),
        asset(in.assets.answerSchema),
        asset(in.assets.bundleSchema)
      ),
      AuditModels(
        in.cfg.llm.provider.wire,
        in.cfg.llm.synthesisModelId,
        in.cfg.llm.plannerEffort,
        in.cfg.llm.synthesisEffort,
        in.cfg.llm.runtimeMaxOutputTokens
      ),
      in.calls.map(c =>
        AuditCall(
          c.stage,
          c.attempt,
          c.inputTokens,
          c.outputTokens,
          c.stopReason,
          c.latencyMs,
          c.outcome
        )
      ),
      AuditTokens(inTokens, outTokens, in.cfg.llm.maxTokensPerQuery, in.semanticQueryTokens),
      in.latenciesMs.map { case (k, v) => AuditStageLatency(k, v) },
      AuditSemantic(
        in.semanticSkipped,
        in.semanticEntries.map(h =>
          AuditSemanticEntry(h.key, h.documentType, h.score, h.textS3Uri, h.textHash)
        )
      ),
      in.claims.zipWithIndex.map { case ((c, v), i) =>
        AuditVerification(
          c.claimId,
          c.claimType,
          // the type the model wrote, before the core validator may have downgraded the claim
          Some(in.statedClaimTypes.lift(i)),
          c.status,
          v.reason,
          c.evidenceIds
        )
      },
      r.answerStatus,
      r.abstention.map(a => AuditAbstention(a.reason, a.candidates.size)),
      r.responseId,
      sha(r.answerText),
      in.scoreComponents,
      in.requestId,
      in.traceId,
      // the default mode is not written, so a fused record is a Phase 9 record
      if (in.retrievalMode == RetrievalMode.Default) None else Some(in.retrievalMode)
    )
  }

  def build(in: AuditInput): AuditRecord = {
    val rec = record(in)
    val json = RagAuditRecord.toJson(rec)
    val text = ujson.write(json)
    AuditRecord(json, text, sha(text), rec)
  }
}

sealed trait AuditWriteResult
object AuditWriteResult {
  case object Written extends AuditWriteResult
  case object Unchanged extends AuditWriteResult
  final case class Conflict(existingSha256: String) extends AuditWriteResult
  final case class Failed(kind: String) extends AuditWriteResult
}

/** What the audit stage did with the bundle's evidence items (Phase 10, S9). It is separate from
  * [[AuditWriteResult]] so that result keeps its shape: a caller sees both outcomes.
  */
sealed trait ItemsWriteResult
object ItemsWriteResult {

  /** There were no items to write (an abstention with an empty bundle). */
  case object NoItems extends ItemsWriteResult

  /** Every item was stored or already stored. `keptFirst` counts items whose ID was already stored
    * with other provenance: a normal outcome, not a failure.
    */
  final case class Stored(written: Int, unchanged: Int, keptFirst: Int) extends ItemsWriteResult

  /** The item write failed; the answer is unaffected. */
  final case class Failed(kind: String) extends ItemsWriteResult
}

/** Both outcomes of the audit stage. */
final case class AuditOutcome(audit: AuditWriteResult, items: ItemsWriteResult)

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

  /** The audit write, then the evidence items the answer rests on (S9). The two outcomes are
    * independent: a failing item write is reported in `items` and never changes `audit`, and an
    * audit write that failed does not stop the items being tried. An empty bundle writes none.
    */
  def writeAll(in: AuditInput, rec: AuditRecord): AuditOutcome = {
    val audit = write(in, rec)
    val items =
      if (in.bundle.items.isEmpty) ItemsWriteResult.NoItems
      else
        try {
          val r = bundles.writeItems(in.queryId, in.bundle.bundleId, in.bundle.items)
          ItemsWriteResult.Stored(r.written, r.unchanged, r.keptFirst.size)
        } catch { case NonFatal(e) => ItemsWriteResult.Failed(e.getClass.getSimpleName) }
    AuditOutcome(audit, items)
  }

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
