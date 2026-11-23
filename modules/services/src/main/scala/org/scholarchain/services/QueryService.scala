package org.scholarchain.services

import org.scholarchain.core.{
  Hashing,
  IdempotencyRecord,
  Ids,
  JobError,
  JobRecord,
  JobState,
  QueryConstraints,
  RagAuditRecord,
  RetrievalMode,
  ScholarChainConfig,
  StableIds
}
import org.scholarchain.rag.{ReadinessProblem, Runtime, RuntimeRequest}
import org.scholarchain.storage.{
  ClaimResult,
  CreateResult,
  EvidenceBundles,
  IdempotencyClaims,
  ItemTooLarge,
  JobUpdateResult,
  QueryJobs,
  QuerySessions,
  SessionRecord
}

import java.time.Instant
import java.nio.ByteBuffer
import java.nio.charset.{CharacterCodingException, CodingErrorAction, StandardCharsets}
import java.util.UUID
import java.util.concurrent.{CompletableFuture, RejectedExecutionException, Semaphore}
import scala.util.control.NonFatal

sealed abstract class QueryMode(val wire: String)
object QueryMode {
  case object Sync extends QueryMode("sync")
  case object Async extends QueryMode("async")
  def parse(s: String): Option[QueryMode] = List[QueryMode](Sync, Async).find(_.wire == s)
}

/** A validated `POST /v1/query` body (S5). `bodyHash` is the canonical JSON hash of the whole body,
  * which the idempotency record compares.
  */
final case class QueryInput(
    question: String,
    mode: QueryMode,
    constraints: QueryConstraints,
    bodyHash: String,
    retrievalMode: RetrievalMode = RetrievalMode.Default
)

object QueryInput {

  /** The deepest JSON nesting a body may have. A valid body has three levels. */
  val MaxJsonDepth: Int = 16

  private val TopLevel = Set("question", "mode", "constraints", "retrievalMode")

  private def utf8(bytes: Array[Byte]): Option[String] =
    try
      Some(
        StandardCharsets.UTF_8
          .newDecoder()
          .onMalformedInput(CodingErrorAction.REPORT)
          .onUnmappableCharacter(CodingErrorAction.REPORT)
          .decode(ByteBuffer.wrap(bytes))
          .toString
      )
    catch { case _: CharacterCodingException => None }

  /** Nesting of `[` and `{` outside strings. */
  private def depthOf(text: String): Int = {
    var depth = 0
    var max = 0
    var inString = false
    var escaped = false
    text.foreach { c =>
      if (inString) {
        if (escaped) escaped = false
        else if (c == '\\') escaped = true
        else if (c == '"') inString = false
      } else if (c == '"') inString = true
      else if (c == '[' || c == '{') {
        depth += 1
        max = math.max(max, depth)
      } else if (c == ']' || c == '}') depth -= 1
    }
    max
  }

  private def bad(code: ErrorCode, message: String): Nothing =
    throw new ApiException(code, message)

  /** Validation, in this order: UTF-8 and JSON (400 INVALID_JSON), the shape of the body (400
    * INVALID_REQUEST), then unknown fields, constraints and the question length (422
    * UNSUPPORTED_CONSTRAINT, naming the field).
    */
  def parse(bytes: Array[Byte], cfg: ScholarChainConfig): QueryInput = {
    val text = utf8(bytes).getOrElse(bad(ErrorCode.InvalidJson, "the body is not valid UTF-8"))
    if (text.trim.isEmpty) bad(ErrorCode.InvalidJson, "the body is empty")
    if (depthOf(text) > MaxJsonDepth)
      bad(ErrorCode.InvalidJson, "the body is nested more than " + MaxJsonDepth + " levels deep")
    val json =
      try ujson.read(text)
      catch {
        case NonFatal(_) | _: StackOverflowError =>
          bad(ErrorCode.InvalidJson, "the body is not valid JSON")
      }
    val obj = json match {
      case o: ujson.Obj => o
      case _            => bad(ErrorCode.InvalidRequest, "the body must be a JSON object")
    }
    val question = obj.value.get("question") match {
      case Some(ujson.Str(q)) if q.trim.nonEmpty => q
      case _ => bad(ErrorCode.InvalidRequest, "question must be a non-empty string")
    }
    val mode = obj.value.get("mode") match {
      case Some(ujson.Str(m)) =>
        QueryMode.parse(m).getOrElse(bad(ErrorCode.InvalidRequest, "mode must be sync or async"))
      case _ => bad(ErrorCode.InvalidRequest, "mode must be sync or async")
    }
    val retrievalMode = RetrievalMode.fromJson(obj.value.get("retrievalMode")) match {
      case Right(m) => m
      case Left(_)  => bad(ErrorCode.InvalidRequest, RetrievalMode.Violation)
    }
    val unknown = obj.value.keys.toList.filterNot(TopLevel.contains).sorted
    if (unknown.nonEmpty)
      bad(
        ErrorCode.UnsupportedConstraint,
        "unknown field " + unknown.map(Safe.name).map("'" + _ + "'").mkString(", ")
      )
    val constraints = obj.value.get("constraints") match {
      case None | Some(ujson.Null) => QueryConstraints.empty
      case Some(c)                 =>
        QueryConstraints.parse(c, cfg) match {
          case Right(qc)    => qc
          case Left(errors) =>
            bad(ErrorCode.UnsupportedConstraint, Safe.text(errors.mkString("; ")))
        }
    }
    if (question.length > cfg.rag.runtime.maxQuestionChars)
      bad(
        ErrorCode.UnsupportedConstraint,
        "question is longer than " + cfg.rag.runtime.maxQuestionChars + " characters"
      )
    QueryInput(question, mode, constraints, Hashing.canonicalJsonHash(json), retrievalMode)
  }
}

/** What `submit` did. */
sealed trait Submission
object Submission {

  /** A new job was created and handed to the query executor. `mustQueue`: every query thread was
    * busy, so a synchronous request answers 202 at once instead of waiting.
    */
  final case class Started(
      job: JobRecord,
      done: CompletableFuture[JobRecord],
      mustQueue: Boolean
  ) extends Submission

  /** The Idempotency-Key was seen with the same body: the original job (or just its IDs, when the
    * job record is not readable yet).
    */
  final case class Replayed(record: IdempotencyRecord, job: Option[JobRecord]) extends Submission
}

/** The application service behind the query, jobs and explain routes (S3, S4, S11). It holds the
  * workflow's bounded executor. The workflow itself is `Runtime.answer` in `rag`; nothing here
  * retrieves, ranks, synthesises or verifies.
  *
  * A query is a job from the start (P5). `submit` takes a permit (threads + queue of the query
  * group), so the executor can never reject a job that was admitted, and the idempotency record is
  * only claimed once there is room to run the job. The job keeps running when a synchronous caller
  * stops waiting.
  */
final class QueryService(
    cfg: ScholarChainConfig,
    clock: Clock,
    log: LogSink,
    metrics: Metrics,
    jobs: QueryJobs,
    claims: IdempotencyClaims,
    sessions: QuerySessions,
    bundles: EvidenceBundles,
    runtime: () => Either[ApiException, Runtime],
    notReady: () => List[ReadinessProblem],
    bulkhead: Bulkhead,
    sleep: Long => Unit,
    random: () => Double
) {
  private val capacity = bulkhead.threads + bulkhead.queue
  private val permits = new Semaphore(capacity)
  private val retry = cfg.services.retry
  private val staleAfterMs = cfg.services.jobs.staleAfterMs.toLong

  /** Admission of a query: 503 while the service is not ready for it, 429 when threads and queue
    * are full, else the job is created and started (or the idempotent original is replayed).
    */
  def submit(
      in: QueryInput,
      ctx: RequestContext,
      caller: Caller,
      idempotencyKey: Option[String]
  ): Submission = {
    val problems = notReady()
    if (problems.nonEmpty)
      throw new ApiException(
        ErrorCode.DependencyUnavailable,
        "the service is not ready for queries: " +
          problems
            .map(p =>
              p.code + (if (p.subjects.isEmpty) "" else "(" + p.subjects.mkString(",") + ")")
            )
            .mkString(", ")
      )
    val busy = capacity - permits.availablePermits() >= bulkhead.threads
    if (!permits.tryAcquire())
      throw new ApiException(ErrorCode.Overloaded, "the query group is at capacity")
    var started = false
    try {
      val queryId = StableIds.newQueryId(UUID.randomUUID().toString, clock.nowMillis())
      val result = idempotencyKey match {
        case None    => start(queryId, in, ctx, busy)
        case Some(k) =>
          val record =
            IdempotencyRecord.create(caller.hash, k, in.bodyHash, queryId, 202, clock.instant())
          claims.claim(record) match {
            case ClaimResult.Claimed => start(queryId, in, ctx, busy)
            case ClaimResult.Existing(seen) if seen.queryId == queryId =>
              // the record is the one this request just stored (a retried conditional put that
              // had landed): the claim is the caller's own, not a replay (M1c)
              start(queryId, in, ctx, busy)
            case ClaimResult.Existing(seen) =>
              if (IdempotencyRecord.sameBody(seen, in.bodyHash))
                awaitJob(seen) match {
                  case Some(j) => Submission.Replayed(seen, Some(j))
                  case None    => recover(seen, in, ctx, busy)
                }
              else
                throw new ApiException(
                  ErrorCode.IdempotencyKeyReused,
                  "this Idempotency-Key was used with a different request body"
                )
          }
      }
      started = result.isInstanceOf[Submission.Started]
      result
    } finally if (!started) permits.release()
  }

  /** The job of a replayed key. The claim is stored before the job, so the job may be a moment
    * away; wait for it up to the tables timeout, then give up and answer with the IDs alone.
    */
  private def awaitJob(seen: IdempotencyRecord): Option[JobRecord] = {
    val tables = cfg.services.downstream.tablesTimeoutMs.toLong
    val now0 = clock.nowMillis()
    // the claimer creates the job within one table call of storing the claim: a claim older than
    // that has no job coming (its creator failed or died), so there is nothing to wait for
    val claimedAt =
      try Instant.parse(seen.createdAt).toEpochMilli
      catch { case NonFatal(_) => now0 }
    val until = math.min(now0 + tables, claimedAt + 2L * tables)
    val maxReads = tables / 10L + 1L
    var found = Option.empty[JobRecord]
    var reads = 0L
    while (found.isEmpty && reads < maxReads && (reads == 0L || clock.nowMillis() < until)) {
      found = jobs.get(seen.jobId).map(j => JobRecord.effective(j, clock.instant(), staleAfterMs))
      reads += 1
      if (found.isEmpty) sleep(10L)
    }
    found
  }

  /** A replay found the claim and no job: the original request stored its claim and never created
    * the job (the create failed, the task died, or the job expired before its claim did). The job
    * is created again by the conditional create; its ID is derived from the query ID (D-3), so of
    * any number of replayers one creates it and starts it, and the others read it.
    */
  private def recover(
      seen: IdempotencyRecord,
      in: QueryInput,
      ctx: RequestContext,
      busy: Boolean
  ): Submission = {
    val job0 = JobRecord.queued(seen.queryId, clock.instant(), ctx.requestId, ctx.traceId)
    def recreated(): Submission = {
      log.warn(ujson.write(ids("job-recreated", job0)))
      launch(job0, in, busy)
    }
    jobs.create(job0) match {
      case CreateResult.Created       => recreated()
      case CreateResult.AlreadyExists =>
        // the item exists: a live job (read it), or an expired one that the table has not purged
        // yet, which blocks the conditional create. Only an expired item is replaced, and the
        // port's conditional replace lets exactly one caller win.
        jobs.get(seen.jobId) match {
          case Some(j) =>
            Submission.Replayed(seen, Some(JobRecord.effective(j, clock.instant(), staleAfterMs)))
          case None =>
            val created = Instant.parse(job0.createdAt).getEpochSecond
            val session = SessionRecord(
              job0.jobId,
              created,
              created + cfg.rag.runtime.sessionTtlSeconds,
              upickle.default.write(job0)
            )
            if (sessions.replaceIfExpired(session)) recreated()
            else
              Submission.Replayed(
                seen,
                jobs.get(seen.jobId).map(j => JobRecord.effective(j, clock.instant(), staleAfterMs))
              )
        }
    }
  }

  private def start(
      queryId: String,
      in: QueryInput,
      ctx: RequestContext,
      busy: Boolean
  ): Submission = {
    val job0 = JobRecord.queued(queryId, clock.instant(), ctx.requestId, ctx.traceId)
    jobs.create(job0) match {
      case CreateResult.Created       => ()
      case CreateResult.AlreadyExists =>
        throw new ApiException(ErrorCode.Internal, "the job could not be created")
    }
    launch(job0, in, busy)
  }

  /** The job is stored: count it, log the S8 link, and hand it to the query executor. */
  private def launch(job0: JobRecord, in: QueryInput, busy: Boolean): Submission = {
    metrics.jobQueued()
    log.info(
      ujson.write(
        ujson.Obj(
          "event" -> "query-accepted",
          "queryId" -> job0.queryId,
          "jobId" -> job0.jobId,
          "requestId" -> job0.requestId,
          "traceId" -> job0.traceId
        )
      )
    )
    val done = new CompletableFuture[JobRecord]()
    try bulkhead.pool.execute(() => runJob(job0, in, done))
    catch {
      case _: RejectedExecutionException =>
        // cannot happen while permits equal threads + queue; kept so no job is left QUEUED
        metrics.jobStarted()
        metrics.jobFinished(false)
        val failed = JobRecord.failed(
          job0,
          JobError(ErrorCode.Overloaded.wire, "the query group is at capacity"),
          stamp(job0)
        )
        persistFinal(failed)
        throw new ApiException(ErrorCode.Overloaded, "the query group is at capacity")
    }
    Submission.Started(job0, done, busy)
  }

  // ------------------------------------------------------------------------------ the job

  /** The IDs that link a log line of a job to its request (S8). */
  private def ids(event: String, job: JobRecord): ujson.Obj =
    ujson.Obj(
      "event" -> event,
      "jobId" -> job.jobId,
      "queryId" -> job.queryId,
      "requestId" -> job.requestId,
      "traceId" -> job.traceId
    )

  private def jobError(job: JobRecord, t: Throwable): JobError = {
    val a = Failures.api(t)
    val line = ids("job-failed", job)
    line("code") = a.code.wire
    line("error") = t.getClass.getSimpleName
    log.warn(ujson.write(line))
    JobError(a.code.wire, Safe.text(a.text))
  }

  /** The time of the next update of `job`: now, but never before its last update. A wall clock that
    * steps backwards (NTP, a VM resume) would otherwise make `updatedAt` older than `createdAt` and
    * every later write of the job invalid.
    */
  private def stamp(job: JobRecord): Instant = {
    val now = clock.instant()
    val last = Instant.parse(job.updatedAt)
    if (now.isBefore(last)) last else now
  }

  private def writeFailed(job: JobRecord, t: Throwable): Unit = {
    val line = ids("job-write-failed", job)
    line("state") = job.state.wire
    line("error") = t.getClass.getSimpleName
    log.warn(ujson.write(line))
  }

  // ------------------------------------------------------------------------------ M4

  private val unpersistedMax = 4096
  private val unpersisted =
    new java.util.LinkedHashMap[String, List[String]](16, 0.75f, false) {
      override def removeEldestEntry(e: java.util.Map.Entry[String, List[String]]): Boolean =
        size() > unpersistedMax
    }

  /** The parts of an answer's evidence that were not stored (`audit`, `items`), as far as this
    * process knows: a bounded in-memory record of the last 4096 answers. The log line and the
    * counter are the durable signal.
    */
  def evidenceNotPersisted(queryId: String): List[String] =
    unpersisted.synchronized(Option(unpersisted.get(queryId)).getOrElse(Nil))

  private def noteEvidence(job: JobRecord, result: org.scholarchain.rag.RuntimeResult): Unit = {
    import org.scholarchain.rag.{AuditWriteResult, ItemsWriteResult}
    val failed: List[(String, String)] =
      (result.auditWrite match {
        case Some(AuditWriteResult.Failed(kind)) => List("audit" -> kind)
        case Some(AuditWriteResult.Conflict(_))  => List("audit" -> "Conflict")
        case _                                   => Nil
      }) ++ (result.itemsWrite match {
        case Some(ItemsWriteResult.Failed(kind)) => List("items" -> kind)
        case _                                   => Nil
      })
    if (failed.nonEmpty) {
      unpersisted.synchronized { unpersisted.put(job.queryId, failed.map(_._1)); () }
      failed.foreach { case (part, _) => metrics.evidenceWriteFailed(part) }
      val line = ids("evidence-not-persisted", job)
      line("parts") = ujson.Arr.from(failed.map(f => ujson.Str(f._1)))
      line("kinds") = ujson.Arr.from(failed.map(f => ujson.Str(Safe.name(f._2))))
      log.warn(ujson.write(line))
    }
  }

  private def persistQuiet(job: JobRecord): Unit =
    try { jobs.update(job); () }
    catch { case NonFatal(t) => writeFailed(job, t) }

  /** The final write of a job. Retried within `retry.maxAttempts`, with jittered backoff; a job
    * that cannot be stored is left to read as abandoned, and the in-memory result is still handed
    * to a synchronous caller.
    */
  private def persistFinal(job: JobRecord): JobRecord = {
    var attempt = 1
    var result = Option.empty[JobRecord]
    var current = job
    while (result.isEmpty && attempt <= retry.maxAttempts) {
      try
        jobs.update(current) match {
          case JobUpdateResult.TerminalKept(kept) => result = Some(kept)
          case _                                  => result = Some(current)
        }
      catch {
        case _: ItemTooLarge if current.state == JobState.Succeeded =>
          current = JobRecord.failed(
            current,
            JobError(ErrorCode.Internal.wire, "the answer is too large to store"),
            stamp(current)
          )
        case NonFatal(t) =>
          writeFailed(current, t)
          if (attempt < retry.maxAttempts)
            sleep(Backoff.delayMs(attempt, retry.baseDelayMs, retry.maxDelayMs, random()))
          attempt += 1
      }
    }
    result.getOrElse {
      log.warn(ujson.write(ids("job-final-write-failed", current)))
      current
    }
  }

  private def runJob(job0: JobRecord, in: QueryInput, done: CompletableFuture[JobRecord]): Unit = {
    var cur = job0
    metrics.jobStarted()
    val finished: JobRecord =
      try {
        cur = JobRecord.running(cur, None, stamp(cur))
        persistQuiet(cur)
        val rt = runtime() match {
          case Right(r) => r
          case Left(e)  => throw e
        }
        val result = rt.answer(
          RuntimeRequest(
            in.question,
            cur.queryId,
            in.constraints,
            onStage = stage => {
              cur = JobRecord.running(cur, Some(stage), stamp(cur))
              persistQuiet(cur)
            },
            retrievalMode = in.retrievalMode,
            requestId = Some(cur.requestId).filter(_.nonEmpty),
            traceId = Some(cur.traceId).filter(_.nonEmpty)
          )
        )
        noteEvidence(cur, result)
        JobRecord.succeeded(cur, result.response, stamp(cur))
      } catch {
        case NonFatal(t) => JobRecord.failed(cur, jobError(cur, t), stamp(cur))
      }
    val stored = persistFinal(finished)
    metrics.jobFinished(stored.state == JobState.Succeeded)
    permits.release()
    done.complete(stored)
    ()
  }

  // ------------------------------------------------------------------------------ jobs and explain

  /** The job as a reader sees it: a stale QUEUED or RUNNING job reads as FAILED `JOB_ABANDONED`. A
    * malformed or unknown job ID is `404 NOT_FOUND`.
    */
  def job(jobId: String): JobRecord = {
    if (!Ids.isJobId(jobId)) throw notFound("job")
    jobs.get(jobId) match {
      case None    => throw notFound("job")
      case Some(j) => JobRecord.effective(j, clock.instant(), staleAfterMs)
    }
  }

  /** The audit record of a query, through the session summary (S11). A query that is unknown, has
    * expired, or has not been audited yet is `404 NOT_FOUND`.
    */
  def explain(queryId: String): RagAuditRecord = {
    if (!Ids.isQueryId(queryId)) throw notFound("query")
    val summary = sessions.get(queryId).getOrElse(throw notFound("query"))
    val bundleId =
      try ujson.read(summary.payloadJson)("bundleId").str
      catch {
        case NonFatal(_) =>
          throw new ApiException(ErrorCode.Internal, "the stored query summary is not readable")
      }
    val stored = bundles.get(queryId, bundleId).getOrElse(throw notFound("query"))
    RagAuditRecord.parse(stored.bundleJson) match {
      case Right(r) => r
      case Left(_)  =>
        throw new ApiException(ErrorCode.Internal, "the stored audit record is not readable")
    }
  }

  private def notFound(what: String): ApiException =
    new ApiException(ErrorCode.NotFound, "no such " + what)
}
