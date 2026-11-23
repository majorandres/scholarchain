package org.scholarchain.core

import upickle.default.{macroRW, ReadWriter}

import java.time.Instant
import scala.util.control.NonFatal

/*
 * Phase 10 records that cross services <-> rag and services <-> storage.
 *
 * Provenance note. QueryConstraints, JobRecord and IdempotencyRecord are operational request and
 * service state, not outputs of a data transformation, so they carry no `Provenance` (it needs a
 * source dataset, snapshot and graph run that a request does not have at creation time). They carry
 * what ties them to the request instead: query ID, job ID, request ID and trace ID. The
 * AnswerResponse inside a finished job keeps its own provenance.
 */

/** The constraints a caller may put on a query (Phase 10, S5): a window label, a result count,
  * chosen researcher IDs (how a caller settles an ambiguous name) and an operation allowlist.
  * `services` validates them with [[QueryConstraints.parse]] and hands the record to `rag`, which
  * applies it after planning. No `schemaVersion`: this record is the body's `constraints` object,
  * and callers do not send a version.
  *
  * The uPickle ReadWriter is for the internal hand-off to `rag` only. It silently ignores unknown
  * keys and needs all four keys present (`null` and `[]` for none), so a request body must be read
  * with [[QueryConstraints.fromJson]] or [[QueryConstraints.parse]], which reject unknown keys and
  * wrong types and treat an absent key as no constraint.
  */
final case class QueryConstraints(
    window: Option[String],
    topK: Option[Int],
    researcherIds: List[String],
    operations: List[QueryOperation]
)

object QueryConstraints {
  implicit val rw: ReadWriter[QueryConstraints] = macroRW

  /** The only keys a `constraints` object may hold. */
  val Keys: List[String] = List("window", "topK", "researcherIds", "operations")

  val empty: QueryConstraints = QueryConstraints(None, None, Nil, Nil)

  private def strings(
      name: String,
      v: Option[ujson.Value]
  ): (List[String], List[String]) =
    v match {
      case None               => (Nil, Nil)
      case Some(a: ujson.Arr) =>
        val items = a.value.toList
        val errs = items.zipWithIndex.collect {
          case (x, i) if !x.isInstanceOf[ujson.Str] =>
            "constraints." + name + "[" + i + "] must be a string"
        }
        (items.collect { case s: ujson.Str => s.value }, errs)
      case Some(_) => (Nil, List("constraints." + name + " must be an array of strings"))
    }

  /** Strict reader for a request body's `constraints` value. An absent key means no constraint.
    * Unknown keys, a wrong JSON type and an unknown operation each give a violation that starts
    * with `constraints.<field>`. It checks shape only; [[validate]] checks values against the
    * configuration.
    */
  def fromJson(v: ujson.Value): Either[List[String], QueryConstraints] =
    v match {
      case o: ujson.Obj =>
        val m = o.value
        val unknown = m.keys.toList
          .filterNot(Keys.contains)
          .sorted(ByteOrder.ordering)
          .map(k => "constraints." + k + ": unknown constraint")
        val (window, windowErrs) = m.get("window") match {
          case None | Some(ujson.Null) => (None, Nil)
          case Some(s: ujson.Str)      => (Some(s.value), Nil)
          case Some(_)                 => (None, List("constraints.window must be a string"))
        }
        val (topK, topKErrs) = m.get("topK") match {
          case None | Some(ujson.Null) => (None, Nil)
          case Some(n: ujson.Num) if n.value.isWhole && math.abs(n.value) <= 2147483647.0 =>
            (Some(n.value.toInt), Nil)
          case Some(_) => (None, List("constraints.topK must be an integer"))
        }
        val (ids, idErrs) = strings("researcherIds", m.get("researcherIds"))
        val (opNames, opErrs) = strings("operations", m.get("operations"))
        val ops = opNames.zipWithIndex.map { case (w, i) =>
          QueryOperation.fromWire(w) match {
            case Some(op) => Right(op)
            case None     =>
              Left(
                "constraints.operations[" + i + "]: unknown operation '" + w + "', expected one of " +
                  QueryOperation.values.map(_.wire).mkString(", ")
              )
          }
        }
        val errs = unknown ++ windowErrs ++ topKErrs ++ idErrs ++ opErrs ++
          ops.collect { case Left(e) => e }
        if (errs.nonEmpty) Left(errs)
        else Right(QueryConstraints(window, topK, ids, ops.collect { case Right(op) => op }))
      case _ => Left(List("constraints must be a JSON object"))
    }

  /** Value rules against the configuration. Every violation names its field:
    *   - `constraints.window`: a key of `spark.windows`;
    *   - `constraints.topK`: 1 to `rag.limits.maxResults`;
    *   - `constraints.researcherIds`: each a well-formed researcher ID, no duplicates, at most
    *     `rag.limits.maxCandidates`;
    *   - `constraints.operations`: no duplicates, at most `rag.limits.maxOperations`.
    */
  def validate(c: QueryConstraints, cfg: ScholarChainConfig): List[String] = {
    val lim = cfg.rag.limits
    Checks.all(
      c.window.toList.flatMap { w =>
        if (cfg.spark.windows.contains(w)) Nil
        else
          List(
            "constraints.window '" + w + "' is not one of: " +
              cfg.spark.windows.keys.toList.sorted(ByteOrder.ordering).mkString(", ")
          )
      },
      c.topK.toList.flatMap { k =>
        if (k >= 1 && k <= lim.maxResults) Nil
        else List("constraints.topK must be between 1 and " + lim.maxResults + ", was " + k)
      },
      c.researcherIds.zipWithIndex.collect {
        case (id, i) if !Ids.isResearcherId(id) =>
          "constraints.researcherIds[" + i + "] is not a well-formed researcher ID"
      },
      if (c.researcherIds.distinct.size == c.researcherIds.size) Nil
      else List("constraints.researcherIds must not contain duplicates"),
      if (c.researcherIds.size <= lim.maxCandidates) Nil
      else
        List(
          "constraints.researcherIds lists " + c.researcherIds.size + " IDs, at most " +
            lim.maxCandidates + " are allowed"
        ),
      if (c.operations.distinct.size == c.operations.size) Nil
      else List("constraints.operations must not contain duplicates"),
      if (c.operations.size <= lim.maxOperations) Nil
      else
        List(
          "constraints.operations lists " + c.operations.size + " operations, at most " +
            lim.maxOperations + " are allowed"
        )
    )
  }

  /** [[fromJson]] then [[validate]]. */
  def parse(v: ujson.Value, cfg: ScholarChainConfig): Either[List[String], QueryConstraints] =
    fromJson(v).flatMap(c =>
      validate(c, cfg) match {
        case Nil  => Right(c)
        case errs => Left(errs)
      }
    )
}

/** Which retrievals a query uses (Phase 13, experiment E). Wire strings: `fused` (graph and
  * semantic retrieval, the default), `graph` (graph retrieval only), `vector` (semantic retrieval
  * only). It is the optional top-level `retrievalMode` field of the `POST /v1/query` body, beside
  * `constraints`, not a constraint. Read it with [[RetrievalMode.fromJson]] or
  * [[RetrievalMode.parse]].
  */
sealed trait RetrievalMode extends WireValue
object RetrievalMode extends WireEnum[RetrievalMode]("RetrievalMode") {
  case object Fused extends RetrievalMode { val wire = "fused" }
  case object Graph extends RetrievalMode { val wire = "graph" }
  case object Vector extends RetrievalMode { val wire = "vector" }

  protected def members: List[RetrievalMode] = List(Fused, Graph, Vector)

  /** The mode when the caller sends none. The audit record omits it. */
  val Default: RetrievalMode = Fused

  /** The violation text for any refused value. It never repeats the caller's text. */
  val Violation: String = "retrievalMode must be one of: fused, graph, vector"

  /** Exact, case-sensitive parse of a wire string. */
  def parse(s: String): Either[String, RetrievalMode] =
    fromWire(s) match {
      case Some(m) => Right(m)
      case None    => Left(Violation)
    }

  /** Reads the body's `retrievalMode` value: absent or `null` is [[Default]], a string goes to
    * [[parse]], anything else is refused with [[Violation]].
    */
  def fromJson(v: Option[ujson.Value]): Either[String, RetrievalMode] =
    v match {
      case None | Some(ujson.Null) => Right(Default)
      case Some(s: ujson.Str)      => parse(s.value)
      case Some(_)                 => Left(Violation)
    }
}

/** State of an asynchronous job (Phase 10, S3). Wire strings: QUEUED, RUNNING, SUCCEEDED, FAILED.
  */
sealed trait JobState extends WireValue {
  def terminal: Boolean
}
object JobState extends WireEnum[JobState]("JobState") {
  case object Queued extends JobState { val wire = "QUEUED"; val terminal = false }
  case object Running extends JobState { val wire = "RUNNING"; val terminal = false }
  case object Succeeded extends JobState { val wire = "SUCCEEDED"; val terminal = true }
  case object Failed extends JobState { val wire = "FAILED"; val terminal = true }

  protected def members: List[JobState] = List(Queued, Running, Succeeded, Failed)
}

/** The error of a failed job: a code and a short message, never a stack trace. `code` is the
  * services error code (for example `JOB_ABANDONED`, `TIMEOUT`, `INTERNAL`) as an upper-case
  * string; the code enum stays in `services`.
  */
final case class JobError(code: String, message: String)

object JobError {
  implicit val rw: ReadWriter[JobError] = macroRW

  /** Longest message in characters. */
  val MaxMessageChars: Int = 500

  implicit val validator: Validator[JobError] = new Validator[JobError] {
    def validate(e: JobError): List[String] = Checks.all(
      if (e.code != null && e.code.matches("^[A-Z][A-Z0-9_]{0,63}$")) Nil
      else List("code must be upper-case letters, digits and underscores, was " + e.code),
      Checks.nonEmpty("message", e.message),
      if (e.message == null || e.message.length <= MaxMessageChars) Nil
      else List("message must be at most " + MaxMessageChars + " characters")
    )
  }
}

/** One asynchronous query job, stored through the `QuerySessions` port (Phase 10, S3). `jobId` is
  * [[StableIds.jobId]] of `queryId`. `createdAt` and `updatedAt` are ISO-8601 instants
  * (`Instant.toString`). `stage` names the workflow stage while the job runs. A SUCCEEDED job has
  * the `result` and no error; a FAILED job has the `error` and no result; a QUEUED or RUNNING job
  * has neither. `requestId` and `traceId` are those of the request that created the job. The record
  * holds no caller identity.
  */
final case class JobRecord(
    schemaVersion: Int,
    jobId: String,
    queryId: String,
    state: JobState,
    createdAt: String,
    updatedAt: String,
    stage: Option[String],
    error: Option[JobError],
    result: Option[AnswerResponse],
    requestId: String,
    traceId: String
)

object JobRecord {
  implicit val rw: ReadWriter[JobRecord] = macroRW

  /** Error code of a job whose `updatedAt` is older than `services.jobs.staleAfterMs`. */
  val AbandonedCode: String = "JOB_ABANDONED"

  private def parse(s: String): Option[Instant] =
    try Some(Instant.parse(s))
    catch { case NonFatal(_) => None }

  /** A new QUEUED job for `queryId` (the job ID is derived). */
  def queued(queryId: String, at: Instant, requestId: String, traceId: String): JobRecord =
    JobRecord(
      SchemaVersions.Records,
      StableIds.jobId(queryId),
      queryId,
      JobState.Queued,
      at.toString,
      at.toString,
      None,
      None,
      None,
      requestId,
      traceId
    )

  def running(r: JobRecord, stage: Option[String], at: Instant): JobRecord =
    r.copy(state = JobState.Running, stage = stage, updatedAt = at.toString)

  def succeeded(r: JobRecord, result: AnswerResponse, at: Instant): JobRecord =
    r.copy(state = JobState.Succeeded, error = None, result = Some(result), updatedAt = at.toString)

  def failed(r: JobRecord, error: JobError, at: Instant): JobRecord =
    r.copy(state = JobState.Failed, error = Some(error), result = None, updatedAt = at.toString)

  /** The state a reader reports at `now` (Phase 10, S3): a QUEUED or RUNNING job whose `updatedAt`
    * is more than `staleAfterMs` before `now` reads as FAILED with the error `JOB_ABANDONED` (its
    * task died). Any other job is returned unchanged. `updatedAt` is not changed, so the stored
    * record is not rewritten by a read.
    */
  def effective(r: JobRecord, now: Instant, staleAfterMs: Long): JobRecord =
    if (r.state.terminal) r
    else
      parse(r.updatedAt) match {
        case Some(u) if now.toEpochMilli - u.toEpochMilli > staleAfterMs =>
          r.copy(
            state = JobState.Failed,
            error = Some(
              JobError(AbandonedCode, "the task running this job stopped before it finished")
            ),
            result = None
          )
        case _ => r
      }

  implicit val validator: Validator[JobRecord] = new Validator[JobRecord] {
    def validate(r: JobRecord): List[String] = {
      val created = parse(r.createdAt)
      val updated = parse(r.updatedAt)
      Checks.all(
        Checks.schema(r.schemaVersion),
        Checks.idCheck("jobId", r.jobId, Ids.isJobId),
        Checks.idCheck("queryId", r.queryId, Ids.isQueryId),
        if (Ids.isQueryId(r.queryId))
          Checks.recomputed("jobId", r.jobId, StableIds.jobId(r.queryId))
        else Nil,
        if (created.isDefined) Nil else List("createdAt must be an ISO-8601 instant"),
        if (updated.isDefined) Nil else List("updatedAt must be an ISO-8601 instant"),
        (for (c <- created; u <- updated)
          yield if (u.isBefore(c)) List("updatedAt must not be before createdAt") else Nil)
          .getOrElse(Nil),
        r.stage.toList.flatMap(s => Checks.nonEmpty("stage", s)),
        Checks.nonEmpty("requestId", r.requestId),
        Checks.nonEmpty("traceId", r.traceId),
        r.error.toList.flatMap(e => Checks.nested("error", e)),
        r.result.toList.flatMap(a => Checks.nested("result", a)),
        r.state match {
          case JobState.Succeeded =>
            Checks.all(
              if (r.result.isDefined) Nil else List("a SUCCEEDED job must have a result"),
              if (r.error.isEmpty) Nil else List("a SUCCEEDED job must have no error")
            )
          case JobState.Failed =>
            Checks.all(
              if (r.error.isDefined) Nil else List("a FAILED job must have an error"),
              if (r.result.isEmpty) Nil else List("a FAILED job must have no result")
            )
          case _ =>
            Checks.all(
              if (r.result.isEmpty) Nil
              else List("a " + r.state.wire + " job must have no result"),
              if (r.error.isEmpty) Nil else List("a " + r.state.wire + " job must have no error")
            )
        }
      )
    }
  }
}

/** The record that makes `POST /v1/query` idempotent (Phase 10, S4). `recordKey` is
  * [[StableIds.idempotencyRecordKey]] of `callerHash` and `idempotencyKey`, so one caller's key
  * never reaches another caller's record. `callerHash` is [[Hashing.callerHash]], never the raw
  * identity. `bodyHash` is [[Hashing.canonicalJsonHash]] of the request body: the same key with the
  * same body replays `queryId`, `jobId` and `status`; a different body is a conflict. `status` is
  * the HTTP status first returned, 200 or 202. `createdAt` is an ISO-8601 instant. The record lives
  * `services.idempotency.ttlSeconds`.
  */
final case class IdempotencyRecord(
    schemaVersion: Int,
    recordKey: String,
    callerHash: String,
    idempotencyKey: String,
    bodyHash: String,
    queryId: String,
    jobId: String,
    status: Int,
    createdAt: String
)

object IdempotencyRecord {
  implicit val rw: ReadWriter[IdempotencyRecord] = macroRW

  val AllowedStatuses: List[Int] = List(200, 202)

  /** Builds the record; the record key and the job ID are derived. */
  def create(
      callerHash: String,
      idempotencyKey: String,
      bodyHash: String,
      queryId: String,
      status: Int,
      at: Instant
  ): IdempotencyRecord =
    IdempotencyRecord(
      SchemaVersions.Records,
      StableIds.idempotencyRecordKey(callerHash, idempotencyKey),
      callerHash,
      idempotencyKey,
      bodyHash,
      queryId,
      StableIds.jobId(queryId),
      status,
      at.toString
    )

  /** True when a repeated request carries the same body as the first one. */
  def sameBody(r: IdempotencyRecord, bodyHash: String): Boolean = r.bodyHash == bodyHash

  implicit val validator: Validator[IdempotencyRecord] = new Validator[IdempotencyRecord] {
    def validate(r: IdempotencyRecord): List[String] =
      Checks.all(
        Checks.schema(r.schemaVersion),
        Checks.idCheck("recordKey", r.recordKey, Ids.isIdempotencyRecordKey),
        if (Ids.isContentHash(r.callerHash)) Nil else List("callerHash must be sha256:<64 hex>"),
        if (Ids.isIdempotencyKey(r.idempotencyKey)) Nil
        else List("idempotencyKey must be 1 to 128 characters from A-Za-z0-9._~:=-"),
        if (Ids.isContentHash(r.bodyHash)) Nil else List("bodyHash must be sha256:<64 hex>"),
        if (Ids.isContentHash(r.callerHash) && Ids.isIdempotencyKey(r.idempotencyKey))
          Checks.recomputed(
            "recordKey",
            r.recordKey,
            StableIds.idempotencyRecordKey(r.callerHash, r.idempotencyKey)
          )
        else Nil,
        Checks.idCheck("queryId", r.queryId, Ids.isQueryId),
        Checks.idCheck("jobId", r.jobId, Ids.isJobId),
        if (Ids.isQueryId(r.queryId))
          Checks.recomputed("jobId", r.jobId, StableIds.jobId(r.queryId))
        else Nil,
        if (AllowedStatuses.contains(r.status)) Nil
        else List("status must be 200 or 202, was " + r.status),
        if (
          try { Instant.parse(r.createdAt); true }
          catch { case NonFatal(_) => false }
        ) Nil
        else List("createdAt must be an ISO-8601 instant")
      )
  }
}
