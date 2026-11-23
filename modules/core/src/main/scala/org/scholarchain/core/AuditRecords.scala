package org.scholarchain.core

import scala.collection.mutable.ListBuffer
import scala.util.control.NonFatal

/*
 * `rag-audit@1` (Phase 10, P2, D10): the audit record of one runtime question, as core types.
 *
 * The record is JSON text, written once per question by `rag` and read by `services` (the explain
 * API). The writer here produces the same bytes `rag` wrote in Phase 9 (`AuditRecords.build`): the
 * same keys in the same order, the same number rendering. The reader accepts every Phase 9 record,
 * including the older ones that lack `nameResolution`, `limitations` or a verification's
 * `statedClaimType`. A key that was absent when read is written absent again, so an old record
 * reads and writes back byte for byte.
 *
 * It holds no thinking text, no key and no full retrieved text: evidence is listed by ID, hash and
 * pointer, semantic entries by key, S3 pointer and text hash, the question by its sha256 and
 * length, and the answer by its sha256.
 *
 * Optional parts (Option):
 *   - nameResolution, limitations: additive in Phase 9, absent in older records;
 *   - AuditVerification.statedClaimType: Option[Option[String]]. None means the key is absent (an
 *     older record); Some(None) is JSON null (the model stated no type); Some(Some(t)) is the type
 *     the model wrote before the validator may have downgraded the claim;
 *   - scoreComponents: additive in Phase 10 (S11), absent in Phase 9 records, and omitted by the
 *     writer when None;
 *   - requestId, traceId, retrievalMode: additive in Phase 13 (Phase 10 M5, experiment E), written
 *     after scoreComponents, in that order. requestId and traceId are omitted when None.
 *     retrievalMode is omitted when None or when it is the default `fused`, so a record of a
 *     default query is byte for byte what it was before; a record that carries `"fused"` reads as
 *     Some(Fused) and writes back without the key.
 *
 * The schema version stays `rag-audit@1`: all three fields are optional and additive, an older
 * record reads and writes back unchanged, and an older reader ignores unknown keys.
 */

/** A prompt or schema file used: name, version, file name and its sha256. */
final case class AuditAsset(name: String, version: String, file: String, sha256: String)

/** The served run: run ID, dataset snapshot, graph version and metric version. */
final case class AuditRun(
    runId: String,
    datasetSnapshot: String,
    graphVersion: String,
    metricVersion: String
)

/** Per resolved researcher, the name matches that were not counted. */
final case class AuditNameResolution(
    researcherId: String,
    resolved: Boolean,
    unresolvedNameMatches: Int,
    unresolvedResearchers: Int,
    skippedHints: List[String]
)

/** The model's limitations that the answer kept (under a label) and dropped (they held a figure).
  */
final case class AuditLimitations(kept: Int, dropped: Int)

/** One evidence item of the bundle: ID, type, subjects, content hash, S3 pointer (SEMANTIC only)
  * and window.
  */
final case class AuditEvidence(
    evidenceId: String,
    evidenceType: EvidenceType,
    subjectIds: List[String],
    contentHash: String,
    s3Pointer: Option[String],
    window: Option[TimeWindow]
)

/** Provider, model ID, the effort of each stage and the output-token limit of one call. */
final case class AuditModels(
    provider: String,
    modelId: String,
    plannerEffort: String,
    synthesisEffort: String,
    maxOutputTokensPerCall: Int
)

/** One model call: stage, attempt, tokens, stop reason, latency and outcome. */
final case class AuditCall(
    stage: String,
    attempt: Int,
    inputTokens: Long,
    outputTokens: Long,
    stopReason: String,
    latencyMs: Long,
    outcome: String
)

/** Tokens used (model calls), the per-question budget, and the semantic query embedding tokens. */
final case class AuditTokens(input: Long, output: Long, budget: Int, semanticQueryEmbedding: Long)

/** Latency of one stage, in milliseconds. The list keeps the order of the stages. */
final case class AuditStageLatency(stage: String, ms: Long)

/** One semantic hit: key, document type, score, S3 pointer and text hash. No text. */
final case class AuditSemanticEntry(
    key: String,
    documentType: String,
    score: Double,
    textS3Uri: String,
    textHash: String
)

final case class AuditSemantic(skipped: Option[String], entries: List[AuditSemanticEntry])

/** The verification result of one claim: the claim type and status, the rule code, and the evidence
  * it cites. See the note above on `statedClaimType`.
  */
final case class AuditVerification(
    claimId: String,
    claimType: ClaimType,
    statedClaimType: Option[Option[String]],
    status: VerificationStatus,
    reason: String,
    evidenceIds: List[String]
)

/** The abstention reason and the number of candidates it listed. */
final case class AuditAbstention(reason: AbstentionReason, candidates: Int)

/** A stored metric value a ranking used (the metric name and the number). */
final case class AuditScoreValue(metric: String, value: Double)

/** The weight of one component in a composite ranking score. */
final case class AuditScoreWeight(metric: String, weight: Double)

/** One ranked researcher: ID, 1-based rank, the value the ranking used and, for a composite, the
  * stored component values.
  */
final case class AuditRankedScore(
    researcherId: String,
    rank: Int,
    value: Double,
    components: List[AuditScoreValue]
)

/** The score components of one ranking plan (Phase 10, S11): the plan, the metric name (for a
  * composite, its name), the window, the weights of a composite (empty for a single stored metric)
  * and the ranked researchers. Only IDs, names and numbers; the values are the stored metric facts
  * the ranking used, never computed by a model.
  */
final case class AuditPlanScores(
    planId: String,
    metric: String,
    window: Option[TimeWindow],
    weights: List[AuditScoreWeight],
    ranked: List[AuditRankedScore]
)

/** The `rag-audit@1` record. Field order here is not the JSON order; see [[RagAuditRecord.toJson]].
  */
final case class RagAuditRecord(
    auditVersion: String,
    queryId: String,
    createdAt: String,
    questionSha256: String,
    questionChars: Int,
    plans: List[QueryPlan],
    resolvedResearcherIds: List[String],
    nameResolution: Option[List[AuditNameResolution]],
    limitations: Option[AuditLimitations],
    run: AuditRun,
    bundleId: String,
    evidence: List[AuditEvidence],
    truncation: Option[TruncationNote],
    prompts: List[AuditAsset],
    schemas: List[AuditAsset],
    models: AuditModels,
    calls: List[AuditCall],
    tokens: AuditTokens,
    latencyMs: List[AuditStageLatency],
    semantic: AuditSemantic,
    verification: List[AuditVerification],
    answerStatus: Option[VerificationStatus],
    abstention: Option[AuditAbstention],
    responseId: String,
    answerSha256: String,
    scoreComponents: Option[List[AuditPlanScores]],
    requestId: Option[String] = None,
    traceId: Option[String] = None,
    retrievalMode: Option[RetrievalMode] = None
)

object RagAuditRecord {

  /** The audit version string this reader and writer support. */
  val Version: String = "rag-audit@1"

  // ----- writer ------------------------------------------------------------------------------

  private def num(n: Long): ujson.Value = ujson.Num(n.toDouble)
  private def num(n: Int): ujson.Value = ujson.Num(n.toDouble)
  private def str(s: String): ujson.Value = ujson.Str(s)
  private def optStr(s: Option[String]): ujson.Value = s.map(x => str(x)).getOrElse(ujson.Null)
  private def strs(xs: List[String]): ujson.Value = ujson.Arr.from(xs.map(x => str(x)))
  private def obj(fields: (String, ujson.Value)*): ujson.Value = ujson.Obj.from(fields.toList)

  private def windowJson(w: TimeWindow): ujson.Value =
    obj("startYear" -> num(w.startYear), "endYear" -> num(w.endYear))
  private def optWindow(w: Option[TimeWindow]): ujson.Value =
    w.map(windowJson).getOrElse(ujson.Null)

  private def assetJson(a: AuditAsset): ujson.Value =
    obj(
      "name" -> str(a.name),
      "version" -> str(a.version),
      "file" -> str(a.file),
      "sha256" -> str(a.sha256)
    )

  private def verificationJson(v: AuditVerification): ujson.Value = {
    val stated: List[(String, ujson.Value)] = v.statedClaimType match {
      case None    => Nil
      case Some(s) => List("statedClaimType" -> optStr(s))
    }
    ujson.Obj.from(
      List[(String, ujson.Value)](
        "claimId" -> str(v.claimId),
        "claimType" -> str(v.claimType.wire)
      ) ++ stated ++ List[(String, ujson.Value)](
        "status" -> str(v.status.wire),
        "reason" -> str(v.reason),
        "evidenceIds" -> strs(v.evidenceIds)
      )
    )
  }

  private def scoresJson(p: AuditPlanScores): ujson.Value =
    obj(
      "planId" -> str(p.planId),
      "metric" -> str(p.metric),
      "window" -> optWindow(p.window),
      "weights" -> ujson.Arr.from(
        p.weights.map(w => obj("metric" -> str(w.metric), "weight" -> ujson.Num(w.weight)))
      ),
      "ranked" -> ujson.Arr.from(
        p.ranked.map(r =>
          obj(
            "researcherId" -> str(r.researcherId),
            "rank" -> num(r.rank),
            "value" -> ujson.Num(r.value),
            "components" -> ujson.Arr.from(
              r.components.map(c => obj("metric" -> str(c.metric), "value" -> ujson.Num(c.value)))
            )
          )
        )
      )
    )

  /** The JSON object, keys in this order: auditVersion, queryId, createdAt, questionSha256,
    * questionChars, plans, resolvedResearcherIds, [nameResolution], [limitations], run, bundleId,
    * evidence, truncation, prompts, schemas, models, calls, tokens, latencyMs, semantic,
    * verification, answerStatus, abstention, responseId, answerSha256, [scoreComponents],
    * [requestId], [traceId], [retrievalMode] (omitted when `fused`). Keys in brackets are written
    * only when the record has them. `droppedByType` is sorted by key.
    */
  def toJson(r: RagAuditRecord): ujson.Obj = {
    val fields = ListBuffer.empty[(String, ujson.Value)]
    fields += "auditVersion" -> str(r.auditVersion)
    fields += "queryId" -> str(r.queryId)
    fields += "createdAt" -> str(r.createdAt)
    fields += "questionSha256" -> str(r.questionSha256)
    fields += "questionChars" -> num(r.questionChars)
    fields += "plans" -> ujson.Arr.from(r.plans.map(p => upickle.default.writeJs(p)))
    fields += "resolvedResearcherIds" -> strs(r.resolvedResearcherIds)
    r.nameResolution.foreach { ns =>
      fields += "nameResolution" -> ujson.Arr.from(
        ns.map(n =>
          obj(
            "researcherId" -> str(n.researcherId),
            "resolved" -> (if (n.resolved) ujson.True else ujson.False),
            "unresolvedNameMatches" -> num(n.unresolvedNameMatches),
            "unresolvedResearchers" -> num(n.unresolvedResearchers),
            "skippedHints" -> strs(n.skippedHints)
          )
        )
      )
    }
    r.limitations.foreach { l =>
      fields += "limitations" -> obj("kept" -> num(l.kept), "dropped" -> num(l.dropped))
    }
    fields += "run" -> obj(
      "runId" -> str(r.run.runId),
      "datasetSnapshot" -> str(r.run.datasetSnapshot),
      "graphVersion" -> str(r.run.graphVersion),
      "metricVersion" -> str(r.run.metricVersion)
    )
    fields += "bundleId" -> str(r.bundleId)
    fields += "evidence" -> ujson.Arr.from(
      r.evidence.map(i =>
        obj(
          "evidenceId" -> str(i.evidenceId),
          "evidenceType" -> str(i.evidenceType.wire),
          "subjectIds" -> strs(i.subjectIds),
          "contentHash" -> str(i.contentHash),
          "s3Pointer" -> optStr(i.s3Pointer),
          "window" -> optWindow(i.window)
        )
      )
    )
    fields += "truncation" -> r.truncation
      .map(t =>
        obj(
          "reasons" -> strs(t.reasons.map(_.wire)),
          "droppedByType" -> ujson.Obj.from(
            t.droppedByType.toList.sortBy(_._1).map { case (k, n) => k -> num(n) }
          )
        )
      )
      .getOrElse(ujson.Null)
    fields += "prompts" -> ujson.Arr.from(r.prompts.map(assetJson))
    fields += "schemas" -> ujson.Arr.from(r.schemas.map(assetJson))
    fields += "models" -> obj(
      "provider" -> str(r.models.provider),
      "modelId" -> str(r.models.modelId),
      "plannerEffort" -> str(r.models.plannerEffort),
      "synthesisEffort" -> str(r.models.synthesisEffort),
      "maxOutputTokensPerCall" -> num(r.models.maxOutputTokensPerCall)
    )
    fields += "calls" -> ujson.Arr.from(
      r.calls.map(c =>
        obj(
          "stage" -> str(c.stage),
          "attempt" -> num(c.attempt),
          "inputTokens" -> num(c.inputTokens),
          "outputTokens" -> num(c.outputTokens),
          "stopReason" -> str(c.stopReason),
          "latencyMs" -> num(c.latencyMs),
          "outcome" -> str(c.outcome)
        )
      )
    )
    fields += "tokens" -> obj(
      "input" -> num(r.tokens.input),
      "output" -> num(r.tokens.output),
      "budget" -> num(r.tokens.budget),
      "semanticQueryEmbedding" -> num(r.tokens.semanticQueryEmbedding)
    )
    fields += "latencyMs" -> ujson.Obj.from(r.latencyMs.map(l => l.stage -> num(l.ms)))
    fields += "semantic" -> obj(
      "skipped" -> optStr(r.semantic.skipped),
      "entries" -> ujson.Arr.from(
        r.semantic.entries.map(h =>
          obj(
            "key" -> str(h.key),
            "documentType" -> str(h.documentType),
            "score" -> ujson.Num(h.score),
            "textS3Uri" -> str(h.textS3Uri),
            "textHash" -> str(h.textHash)
          )
        )
      )
    )
    fields += "verification" -> ujson.Arr.from(r.verification.map(verificationJson))
    fields += "answerStatus" -> r.answerStatus.map(s => str(s.wire)).getOrElse(ujson.Null)
    fields += "abstention" -> r.abstention
      .map(a => obj("reason" -> str(a.reason.wire), "candidates" -> num(a.candidates)))
      .getOrElse(ujson.Null)
    fields += "responseId" -> str(r.responseId)
    fields += "answerSha256" -> str(r.answerSha256)
    r.scoreComponents.foreach { ps =>
      fields += "scoreComponents" -> ujson.Arr.from(ps.map(scoresJson))
    }
    r.requestId.foreach(x => fields += "requestId" -> str(x))
    r.traceId.foreach(x => fields += "traceId" -> str(x))
    r.retrievalMode.filterNot(_ == RetrievalMode.Default).foreach { m =>
      fields += "retrievalMode" -> str(m.wire)
    }
    ujson.Obj.from(fields.toList)
  }

  /** The record's JSON text (`ujson.write`, compact). The audit stage hashes this text. */
  def write(r: RagAuditRecord): String = ujson.write(toJson(r))

  // ----- reader ------------------------------------------------------------------------------

  private def fail(path: String, what: String): Nothing =
    throw new IllegalArgumentException(path + ": " + what)

  private def field(m: scala.collection.Map[String, ujson.Value], path: String, k: String) =
    m.getOrElse(k, fail(path + "." + k, "missing"))

  private def asObj(v: ujson.Value, path: String): scala.collection.Map[String, ujson.Value] =
    v match {
      case o: ujson.Obj => o.value
      case _            => fail(path, "must be an object")
    }

  private def asArr(v: ujson.Value, path: String): List[ujson.Value] =
    v match {
      case a: ujson.Arr => a.value.toList
      case _            => fail(path, "must be an array")
    }

  private def asStr(v: ujson.Value, path: String): String =
    v match {
      case s: ujson.Str => s.value
      case _            => fail(path, "must be a string")
    }

  private def asDouble(v: ujson.Value, path: String): Double =
    v match {
      case n: ujson.Num => n.value
      case _            => fail(path, "must be a number")
    }

  private def asLong(v: ujson.Value, path: String): Long = {
    val d = asDouble(v, path)
    if (d.isWhole && math.abs(d) < 9.0e15) d.toLong else fail(path, "must be an integer")
  }

  private def asInt(v: ujson.Value, path: String): Int = {
    val l = asLong(v, path)
    if (l >= Int.MinValue && l <= Int.MaxValue) l.toInt else fail(path, "is out of range")
  }

  private def asBool(v: ujson.Value, path: String): Boolean =
    v match {
      case ujson.True  => true
      case ujson.False => false
      case _           => fail(path, "must be a boolean")
    }

  private type Obj = scala.collection.Map[String, ujson.Value]

  private def str(m: Obj, p: String, k: String): String = asStr(field(m, p, k), p + "." + k)
  private def int(m: Obj, p: String, k: String): Int = asInt(field(m, p, k), p + "." + k)
  private def long(m: Obj, p: String, k: String): Long = asLong(field(m, p, k), p + "." + k)
  private def strList(m: Obj, p: String, k: String): List[String] =
    asArr(field(m, p, k), p + "." + k).zipWithIndex.map { case (x, i) =>
      asStr(x, p + "." + k + "[" + i + "]")
    }
  private def isNull(v: ujson.Value): Boolean = v == ujson.Null
  private def optStrField(m: Obj, p: String, k: String): Option[String] =
    m.get(k).filterNot(isNull).map(v => asStr(v, p + "." + k))
  private def list[T](m: Obj, p: String, k: String)(f: (ujson.Value, String) => T): List[T] =
    asArr(field(m, p, k), p + "." + k).zipWithIndex.map { case (x, i) =>
      f(x, p + "." + k + "[" + i + "]")
    }

  private def readWindow(v: ujson.Value, p: String): TimeWindow = {
    val m = asObj(v, p)
    TimeWindow(int(m, p, "startYear"), int(m, p, "endYear"))
  }
  private def optWindowField(m: Obj, p: String, k: String): Option[TimeWindow] =
    m.get(k).filterNot(isNull).map(v => readWindow(v, p + "." + k))

  private def wireOf[T <: WireValue](e: WireEnum[T], s: String, p: String): T =
    e.fromWire(s)
      .getOrElse(fail(p, "unknown value '" + s + "'"))

  private def readAsset(v: ujson.Value, p: String): AuditAsset = {
    val m = asObj(v, p)
    AuditAsset(str(m, p, "name"), str(m, p, "version"), str(m, p, "file"), str(m, p, "sha256"))
  }

  private def readScores(v: ujson.Value, p: String): AuditPlanScores = {
    val m = asObj(v, p)
    AuditPlanScores(
      str(m, p, "planId"),
      str(m, p, "metric"),
      optWindowField(m, p, "window"),
      list(m, p, "weights") { (x, q) =>
        val w = asObj(x, q)
        AuditScoreWeight(str(w, q, "metric"), asDouble(field(w, q, "weight"), q + ".weight"))
      },
      list(m, p, "ranked") { (x, q) =>
        val r = asObj(x, q)
        AuditRankedScore(
          str(r, q, "researcherId"),
          int(r, q, "rank"),
          asDouble(field(r, q, "value"), q + ".value"),
          list(r, q, "components") { (y, z) =>
            val c = asObj(y, z)
            AuditScoreValue(str(c, z, "metric"), asDouble(field(c, z, "value"), z + ".value"))
          }
        )
      }
    )
  }

  /** Reads a parsed record. Absent `nameResolution`, `limitations`, `scoreComponents` and
    * `statedClaimType` read as None. An unknown `auditVersion`, a missing required key, a wrong
    * JSON type or an unknown enum wire string is a violation that names the path. Unknown extra
    * keys are ignored (a later additive field does not break an older reader). Values are not
    * validated beyond their type; see [[validate]].
    */
  def fromJson(v: ujson.Value): Either[List[String], RagAuditRecord] =
    try {
      val p = "audit"
      val m = asObj(v, p)
      val version = str(m, p, "auditVersion")
      if (version != Version)
        fail(p + ".auditVersion", "unsupported '" + version + "', supported " + Version)
      val run = asObj(field(m, p, "run"), p + ".run")
      val models = asObj(field(m, p, "models"), p + ".models")
      val tokens = asObj(field(m, p, "tokens"), p + ".tokens")
      val semantic = asObj(field(m, p, "semantic"), p + ".semantic")
      Right(
        RagAuditRecord(
          auditVersion = version,
          queryId = str(m, p, "queryId"),
          createdAt = str(m, p, "createdAt"),
          questionSha256 = str(m, p, "questionSha256"),
          questionChars = int(m, p, "questionChars"),
          plans = list(m, p, "plans") { (x, q) =>
            try upickle.default.read[QueryPlan](x)
            catch { case NonFatal(e) => fail(q, "not a query plan: " + e.getMessage) }
          },
          resolvedResearcherIds = strList(m, p, "resolvedResearcherIds"),
          nameResolution = m.get("nameResolution").map { _ =>
            list(m, p, "nameResolution") { (x, q) =>
              val n = asObj(x, q)
              AuditNameResolution(
                str(n, q, "researcherId"),
                asBool(field(n, q, "resolved"), q + ".resolved"),
                int(n, q, "unresolvedNameMatches"),
                int(n, q, "unresolvedResearchers"),
                strList(n, q, "skippedHints")
              )
            }
          },
          limitations = m.get("limitations").map { x =>
            val l = asObj(x, p + ".limitations")
            AuditLimitations(
              int(l, p + ".limitations", "kept"),
              int(l, p + ".limitations", "dropped")
            )
          },
          run = AuditRun(
            str(run, p + ".run", "runId"),
            str(run, p + ".run", "datasetSnapshot"),
            str(run, p + ".run", "graphVersion"),
            str(run, p + ".run", "metricVersion")
          ),
          bundleId = str(m, p, "bundleId"),
          evidence = list(m, p, "evidence") { (x, q) =>
            val e = asObj(x, q)
            AuditEvidence(
              str(e, q, "evidenceId"),
              wireOf(EvidenceType, str(e, q, "evidenceType"), q + ".evidenceType"),
              strList(e, q, "subjectIds"),
              str(e, q, "contentHash"),
              optStrField(e, q, "s3Pointer"),
              optWindowField(e, q, "window")
            )
          },
          truncation = m.get("truncation").filterNot(isNull).map { x =>
            val q = p + ".truncation"
            val t = asObj(x, q)
            TruncationNote(
              strList(t, q, "reasons").zipWithIndex.map { case (w, i) =>
                wireOf(TruncationReason, w, q + ".reasons[" + i + "]")
              },
              asObj(field(t, q, "droppedByType"), q + ".droppedByType").toList.map { case (k, n) =>
                k -> asInt(n, q + ".droppedByType." + k)
              }.toMap
            )
          },
          prompts = list(m, p, "prompts")(readAsset),
          schemas = list(m, p, "schemas")(readAsset),
          models = AuditModels(
            str(models, p + ".models", "provider"),
            str(models, p + ".models", "modelId"),
            str(models, p + ".models", "plannerEffort"),
            str(models, p + ".models", "synthesisEffort"),
            int(models, p + ".models", "maxOutputTokensPerCall")
          ),
          calls = list(m, p, "calls") { (x, q) =>
            val c = asObj(x, q)
            AuditCall(
              str(c, q, "stage"),
              int(c, q, "attempt"),
              long(c, q, "inputTokens"),
              long(c, q, "outputTokens"),
              str(c, q, "stopReason"),
              long(c, q, "latencyMs"),
              str(c, q, "outcome")
            )
          },
          tokens = AuditTokens(
            long(tokens, p + ".tokens", "input"),
            long(tokens, p + ".tokens", "output"),
            int(tokens, p + ".tokens", "budget"),
            long(tokens, p + ".tokens", "semanticQueryEmbedding")
          ),
          latencyMs = asObj(field(m, p, "latencyMs"), p + ".latencyMs").toList.map { case (k, n) =>
            AuditStageLatency(k, asLong(n, p + ".latencyMs." + k))
          },
          semantic = AuditSemantic(
            optStrField(semantic, p + ".semantic", "skipped"),
            list(semantic, p + ".semantic", "entries") { (x, q) =>
              val h = asObj(x, q)
              AuditSemanticEntry(
                str(h, q, "key"),
                str(h, q, "documentType"),
                asDouble(field(h, q, "score"), q + ".score"),
                str(h, q, "textS3Uri"),
                str(h, q, "textHash")
              )
            }
          ),
          verification = list(m, p, "verification") { (x, q) =>
            val c = asObj(x, q)
            AuditVerification(
              str(c, q, "claimId"),
              wireOf(ClaimType, str(c, q, "claimType"), q + ".claimType"),
              c.get("statedClaimType").map(s => if (isNull(s)) None else Some(asStr(s, q))),
              wireOf(VerificationStatus, str(c, q, "status"), q + ".status"),
              str(c, q, "reason"),
              strList(c, q, "evidenceIds")
            )
          },
          answerStatus = optStrField(m, p, "answerStatus").map(s =>
            wireOf(VerificationStatus, s, p + ".answerStatus")
          ),
          abstention = m.get("abstention").filterNot(isNull).map { x =>
            val q = p + ".abstention"
            val a = asObj(x, q)
            AuditAbstention(
              wireOf(AbstentionReason, str(a, q, "reason"), q + ".reason"),
              int(a, q, "candidates")
            )
          },
          responseId = str(m, p, "responseId"),
          answerSha256 = str(m, p, "answerSha256"),
          scoreComponents =
            m.get("scoreComponents").map(_ => list(m, p, "scoreComponents")(readScores)),
          requestId = m.get("requestId").map(v => asStr(v, p + ".requestId")),
          traceId = m.get("traceId").map(v => asStr(v, p + ".traceId")),
          retrievalMode = m.get("retrievalMode").map { v =>
            wireOf(RetrievalMode, asStr(v, p + ".retrievalMode"), p + ".retrievalMode")
          }
        )
      )
    } catch {
      case e: IllegalArgumentException => Left(List(e.getMessage))
      case NonFatal(e)                 => Left(List("cannot read audit record: " + e.getMessage))
    }

  /** Parses JSON text, then [[fromJson]]. */
  def parse(text: String): Either[List[String], RagAuditRecord] =
    try fromJson(ujson.read(text))
    catch { case NonFatal(e) => Left(List("cannot parse audit JSON: " + e.getMessage)) }

  // ----- validation --------------------------------------------------------------------------

  /** Form checks on a read record: stable IDs, content hashes, evidence IDs cited by a claim exist
    * in `evidence`, rank and weight sanity. Phase 9 records pass.
    */
  def validate(r: RagAuditRecord): List[String] = {
    val known = r.evidence.map(_.evidenceId).toSet
    Checks.all(
      if (r.auditVersion == Version) Nil else List("unsupported auditVersion " + r.auditVersion),
      Checks.idCheck("queryId", r.queryId, Ids.isQueryId),
      Checks.idCheck("bundleId", r.bundleId, Ids.isHashed("sc-bundle", _)),
      Checks.idCheck("responseId", r.responseId, Ids.isHashed("sc-response", _)),
      Checks.idCheck("run.runId", r.run.runId, Ids.isRunId),
      Checks.idsCheck("plans.planId", r.plans.map(_.planId), Ids.isHashed("sc-plan", _)),
      Checks.idsCheck("evidence.evidenceId", r.evidence.map(_.evidenceId), Ids.isEvidenceId),
      Checks.idsCheck(
        "verification.claimId",
        r.verification.map(_.claimId),
        Ids.isHashed("sc-claim", _)
      ),
      r.verification.flatMap(_.evidenceIds).filterNot(known.contains).distinct.map { e =>
        "verification cites evidence " + e + ", which is not in the record's evidence list"
      },
      r.scoreComponents.toList.flatten.flatMap { p =>
        Checks.idCheck("scoreComponents.planId", p.planId, Ids.isHashed("sc-plan", _)) ++
          Checks.idsCheck(
            "scoreComponents.researcherId",
            p.ranked.map(_.researcherId),
            Ids.isResearcherId
          ) ++
          p.ranked.flatMap(x => Checks.positive("scoreComponents.rank", x.rank))
      },
      r.requestId.toList.flatMap(x => Checks.nonEmpty("requestId", x)),
      r.traceId.toList.flatMap(x => Checks.nonEmpty("traceId", x)),
      Checks.nonEmpty("createdAt", r.createdAt)
    )
  }
}
