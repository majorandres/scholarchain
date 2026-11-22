package org.scholarchain.storage

import org.scholarchain.core.{IdempotencyRecord, Ids, JobRecord, ScholarChainConfig, Validator}

import java.time.Instant
import scala.annotation.tailrec
import scala.util.control.NonFatal
import upickle.default.{read, write}

/** Job records over the `QuerySessions` port (Phase 10, S3). The item is the QuerySession item:
  * `session_id` = the job ID (`sc-job:v1:<64 hex>`), `created_at` and `expires_at` in epoch
  * seconds, `payload` = the core [[JobRecord]] JSON. Nothing is added to the table.
  *
  * Key namespace (R-7): the audit stage keys its summary by the query ID (`sc-query:v1:...`), a job
  * by `sc-job:v1:...` and an idempotency record by `sc-idem:v1:...`. The three prefixes are
  * distinct and each ID is the SHA-256 formula of its own prefix, so no key of one kind can equal a
  * key of another kind. No extra namespace is added. Every read here checks that the stored
  * record's own ID is the key, so a payload of another kind under a job key is [[CorruptRecord]],
  * never a job.
  *
  * TTL: `expires_at` is `createdAt + ttlSeconds` (`rag.runtime.sessionTtlSeconds`, P3). An update
  * does not move it.
  *
  * Writers: one task runs a job, so the finished-job rule is a read, check, then write (the port
  * has no conditional replace). A stale reader never writes (`JobRecord.effective` is a read-time
  * view). If two writers ever raced on one job, a late non-terminal write could in theory land
  * between the read and the write of a terminal one; the one-writer design rules that out.
  */
final class QueryJobs(sessions: QuerySessions, ttlSeconds: Long) {
  require(ttlSeconds >= 1, "ttlSeconds must be at least 1, was " + ttlSeconds)

  private val validator: Validator[JobRecord] = implicitly[Validator[JobRecord]]

  private def check(job: JobRecord): Unit = {
    val errors = validator.validate(job)
    if (errors.nonEmpty)
      throw new MalformedItem("job " + job.jobId + " is not valid: " + errors.mkString("; "))
  }

  private def sessionOf(job: JobRecord): SessionRecord = {
    val created = Instant.parse(job.createdAt).getEpochSecond
    val rec = SessionRecord(job.jobId, created, created + ttlSeconds, write(job))
    ItemLimits.check(job.jobId, TableQuerySessions.itemOf(rec))
    rec
  }

  /** `attribute_not_exists(session_id)`. The same job ID again is `AlreadyExists`, and nothing is
    * written. A job over the item limit is [[ItemTooLarge]].
    */
  def create(job: JobRecord): CreateResult = {
    check(job)
    sessions.create(sessionOf(job))
  }

  /** Replaces the stored job. `NotFound` when there is none (or it expired). A SUCCEEDED or FAILED
    * job is never replaced by a different record (`TerminalKept` returns it); the same record again
    * is accepted. `queryId` and `createdAt` cannot change (the TTL runs from `createdAt`). A
    * corrupt stored job is [[CorruptRecord]].
    */
  def update(job: JobRecord): JobUpdateResult = {
    check(job)
    get(job.jobId) match {
      case None      => JobUpdateResult.NotFound
      case Some(cur) =>
        if (cur.queryId != job.queryId || cur.createdAt != job.createdAt)
          throw new MalformedItem("a job's queryId and createdAt cannot change")
        if (cur == job) JobUpdateResult.Updated
        else if (cur.state.terminal) JobUpdateResult.TerminalKept(cur)
        else {
          sessions.save(sessionOf(job))
          JobUpdateResult.Updated
        }
    }
  }

  /** A key that is not a job ID (`sc-job:v1:...`) is `Absent` without a table read, so a query ID
    * or a record key is never read as a job.
    */
  def lookup(jobId: String): RecordLookup[JobRecord] =
    if (!Ids.isJobId(jobId)) RecordLookup.Absent
    else
      sessions.get(jobId) match {
        case None    => RecordLookup.Absent
        case Some(s) => QueryJobs.decode(validator, jobId, s.payloadJson)
      }

  /** The stored job, or `None`. A corrupt payload throws [[CorruptRecord]]. */
  def get(jobId: String): Option[JobRecord] = lookup(jobId) match {
    case RecordLookup.Found(j)     => Some(j)
    case RecordLookup.Absent       => None
    case RecordLookup.Corrupt(why) => throw new CorruptRecord(jobId, why)
  }
}

object QueryJobs {

  /** Uses `rag.runtime.sessionTtlSeconds`. */
  def fromConfig(sessions: QuerySessions, cfg: ScholarChainConfig): QueryJobs =
    new QueryJobs(sessions, cfg.rag.runtime.sessionTtlSeconds)

  private[storage] def decode(
      validator: Validator[JobRecord],
      jobId: String,
      text: String
  ): RecordLookup[JobRecord] =
    try {
      val job = read[JobRecord](text)
      val errors =
        (if (job.jobId == jobId) Nil else List("jobId does not match the key")) ++
          validator.validate(job)
      if (errors.isEmpty) RecordLookup.Found(job) else RecordLookup.Corrupt(errors)
    } catch {
      case NonFatal(_) => RecordLookup.Corrupt(List("the stored payload is not a job record"))
    }
}

/** Idempotency records over the `QuerySessions` port (Phase 10, S4): `session_id` = the record key
  * (`sc-idem:v1:...`, which already contains the caller hash), `payload` = the core
  * [[IdempotencyRecord]] JSON, `expires_at` = `createdAt + ttlSeconds`
  * (`services.idempotency.ttlSeconds`). See [[QueryJobs]] for the key namespace.
  *
  * `claim` is the conditional create of the port (`attribute_not_exists(session_id)`), so of any
  * number of concurrent requests with the same key exactly one is `Claimed`. A record that has
  * expired but that DynamoDB has not purged yet is replaced through the port's conditional
  * `replaceIfExpired`, which again lets exactly one caller win.
  */
final class IdempotencyClaims(sessions: QuerySessions, ttlSeconds: Long) {
  require(ttlSeconds >= 1, "ttlSeconds must be at least 1, was " + ttlSeconds)

  private val validator: Validator[IdempotencyRecord] = implicitly[Validator[IdempotencyRecord]]

  private def check(r: IdempotencyRecord): Unit = {
    val errors = validator.validate(r)
    if (errors.nonEmpty)
      throw new MalformedItem(
        "idempotency record " + r.recordKey + " is not valid: " + errors.mkString("; ")
      )
  }

  private def sessionOf(r: IdempotencyRecord): SessionRecord = {
    val created = Instant.parse(r.createdAt).getEpochSecond
    val rec = SessionRecord(r.recordKey, created, created + ttlSeconds, write(r))
    ItemLimits.check(r.recordKey, TableQuerySessions.itemOf(rec))
    rec
  }

  /** `Claimed`: this call stored `record`, and the caller owns the request. `Existing(r)`: a live
    * record already holds the key; the caller compares `r.bodyHash` (`IdempotencyRecord.sameBody`)
    * and replays `r` or reports a conflict. A corrupt existing record is [[CorruptRecord]].
    */
  def claim(record: IdempotencyRecord): ClaimResult = {
    check(record)
    settle(sessionOf(record), 3)
  }

  @tailrec private def settle(s: SessionRecord, left: Int): ClaimResult =
    sessions.create(s) match {
      case CreateResult.Created       => ClaimResult.Claimed
      case CreateResult.AlreadyExists =>
        lookup(s.sessionId) match {
          case RecordLookup.Found(existing) => ClaimResult.Existing(existing)
          case RecordLookup.Corrupt(why)    => throw new CorruptRecord(s.sessionId, why)
          case RecordLookup.Absent          =>
            // expired but not purged (or purged just now)
            if (sessions.replaceIfExpired(s)) ClaimResult.Claimed
            else if (left <= 1)
              throw new IllegalStateException("claim " + s.sessionId + " did not settle")
            else settle(s, left - 1)
        }
    }

  /** A key that is not a record key (`sc-idem:v1:...`) is `Absent` without a table read. */
  def lookup(recordKey: String): RecordLookup[IdempotencyRecord] =
    if (!Ids.isIdempotencyRecordKey(recordKey)) RecordLookup.Absent
    else
      sessions.get(recordKey) match {
        case None    => RecordLookup.Absent
        case Some(s) =>
          try {
            val r = read[IdempotencyRecord](s.payloadJson)
            val errors =
              (if (r.recordKey == recordKey) Nil else List("recordKey does not match the key")) ++
                validator.validate(r)
            if (errors.isEmpty) RecordLookup.Found(r) else RecordLookup.Corrupt(errors)
          } catch {
            case NonFatal(_) =>
              RecordLookup.Corrupt(List("the stored payload is not an idempotency record"))
          }
      }

  /** The live record, or `None`. A corrupt payload throws [[CorruptRecord]]. */
  def get(recordKey: String): Option[IdempotencyRecord] = lookup(recordKey) match {
    case RecordLookup.Found(r)     => Some(r)
    case RecordLookup.Absent       => None
    case RecordLookup.Corrupt(why) => throw new CorruptRecord(recordKey, why)
  }
}

object IdempotencyClaims {

  /** Uses `services.idempotency.ttlSeconds`. */
  def fromConfig(sessions: QuerySessions, cfg: ScholarChainConfig): IdempotencyClaims =
    new IdempotencyClaims(sessions, cfg.services.idempotency.ttlSeconds)
}
