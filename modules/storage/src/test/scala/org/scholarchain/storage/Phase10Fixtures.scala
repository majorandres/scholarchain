package org.scholarchain.storage

import org.scholarchain.core._

import java.time.Instant

/** Deterministic records for the Phase 10 storage tests. Only well-formed IDs of the core formulas
  * are used, so core's validators accept every record built here.
  */
object P10 {
  val V: Int = SchemaVersions.Records
  val Researcher: String = StableIds.researcherIdFromExternal("dblp", "homepages/s/JSmith")

  def runId(tag: String): String = Hashing.hashedId("sc-run", List(tag))

  def prov(run: String = "run-a", record: String = "conf/x/Y20"): Provenance =
    Provenance(SourceType.Dblp, "dblp.test", record, runId(run), "policy-v1", V)

  /** A valid evidence item. The ID is the content-addressed formula, so equal text gives an equal
    * ID, and `run` changes only the provenance.
    */
  def evidence(text: String, run: String = "run-a"): EvidenceItem = {
    val hash = Hashing.contentHash(text)
    val subjects = List(Researcher)
    EvidenceItem(
      V,
      StableIds.evidenceId(EvidenceType.Publication, hash, None, None, subjects),
      EvidenceType.Publication,
      subjects,
      text,
      hash,
      None,
      None,
      None,
      prov(run)
    )
  }

  def queryId(n: Int): String = StableIds.newQueryId("nonce-" + n, 1000L + n)

  val T0: Instant = Instant.parse("2026-11-22T10:00:00Z")

  def queued(n: Int, at: Instant = T0): JobRecord =
    JobRecord.queued(queryId(n), at, "req-" + n, "trace-" + n)

  /** An abstaining answer with `text` as its message. It validates, and its size follows `text`. */
  def answer(text: String): AnswerResponse = {
    val bundleId = Hashing.hashedId("sc-bundle", List("bundle-1"))
    val reason = AbstentionReason.InsufficientEvidence
    AnswerResponse(
      V,
      StableIds.responseId(Nil, bundleId, text, Some(reason), Nil),
      Nil,
      bundleId,
      Nil,
      "metrics-v1",
      runId("run-a"),
      text,
      None,
      Nil,
      Some(Abstention(V, reason, "there is not enough evidence", Nil, prov())),
      prov()
    )
  }

  def succeeded(job: JobRecord, text: String = "short answer", at: Instant = T0.plusSeconds(5)) =
    JobRecord.succeeded(job, answer(text), at)

  def failed(job: JobRecord, at: Instant = T0.plusSeconds(5)): JobRecord =
    JobRecord.failed(job, JobError("INTERNAL_ERROR", "the job failed"), at)

  val CallerA: String = Hashing.callerHash("caller-a")
  val CallerB: String = Hashing.callerHash("caller-b")
  val BodyHash: String = Hashing.contentHash("{\"question\":\"Who?\"}")

  def idem(
      n: Int,
      key: String = "key-1",
      caller: String = CallerA,
      body: String = BodyHash,
      at: Instant = T0
  ): IdempotencyRecord = IdempotencyRecord.create(caller, key, body, queryId(n), 202, at)
}
