package org.scholarchain.services

import org.scholarchain.core.{
  AnswerResponse,
  EvidenceItem,
  JobRecord,
  JobState,
  RagAuditRecord,
  TimeWindow
}
import org.scholarchain.storage.{
  AuthoredEdge,
  CoauthorEdge,
  EvidenceItemRecord,
  GraphNode,
  NeighborEdge,
  NeighborPage
}

import scala.util.control.NonFatal

/** Text that goes into an error message: control characters are replaced and the length is bounded.
  * Used where a message names something the caller sent (a field name, a rejected value).
  */
object Safe {
  val MaxMessageChars: Int = 300

  def text(s: String): String =
    s.map(c => if (c >= ' ' && c != '\u007f') c else ' ').take(MaxMessageChars)

  /** A field or parameter name, only when it looks like one. */
  def name(s: String): String =
    if (s.matches("^[A-Za-z0-9_.\\-]{1,64}$")) s else "<invalid name>"
}

/** The JSON bodies of the API. Every body is built here from core and storage records, so a
  * contract change is one file. Options are written as JSON `null`.
  */
object ApiJson {

  private def nul(v: Option[String]): ujson.Value =
    v.map(x => ujson.Str(x): ujson.Value).getOrElse(ujson.Null)

  private def window(w: Option[TimeWindow]): ujson.Value =
    w.map(x => ujson.Obj("startYear" -> x.startYear, "endYear" -> x.endYear): ujson.Value)
      .getOrElse(ujson.Null)

  def jobLink(jobId: String): String = "/v1/jobs/" + jobId
  def resultLink(jobId: String): String = "/v1/jobs/" + jobId + "/result"
  def explainLink(queryId: String): String = "/v1/explain/" + queryId

  /** `202`: the job reference. */
  def jobReference(
      queryId: String,
      jobId: String,
      state: String,
      stage: Option[String]
  ): ujson.Value =
    ujson.Obj(
      "queryId" -> queryId,
      "jobId" -> jobId,
      "state" -> state,
      "stage" -> nul(stage),
      "jobLink" -> jobLink(jobId),
      "resultLink" -> resultLink(jobId)
    )

  def jobReference(job: JobRecord): ujson.Value =
    jobReference(job.queryId, job.jobId, job.state.wire, job.stage)

  /** `200`: the answer with its query and job IDs. `answer.answerStatus` is the weakest status over
    * the claims kept in the answer; removed claims stay in `answer.claims` with their own status
    * (P9, H14).
    */
  def answered(
      queryId: String,
      jobId: String,
      answer: AnswerResponse,
      notPersisted: List[String] = Nil
  ): ujson.Value = {
    val body = ujson.Obj(
      "queryId" -> queryId,
      "jobId" -> jobId,
      "state" -> JobState.Succeeded.wire,
      "answer" -> upickle.default.writeJs(answer)
    )
    // present only when the audit record or the evidence items were not stored (M4): then
    // `GET /v1/explain/{queryId}` or `GET /v1/evidence/{id}` can answer 404 for this answer
    if (notPersisted.nonEmpty) {
      body("evidencePersisted") = false
      body("evidenceNotPersisted") = ujson.Arr.from(notPersisted.map(p => ujson.Str(p)))
    }
    body
  }

  def jobStatus(job: JobRecord): ujson.Value =
    ujson.Obj(
      "jobId" -> job.jobId,
      "queryId" -> job.queryId,
      "state" -> job.state.wire,
      "createdAt" -> job.createdAt,
      "updatedAt" -> job.updatedAt,
      "stage" -> nul(job.stage),
      "error" -> job.error
        .map(e => ujson.Obj("code" -> e.code, "message" -> e.message): ujson.Value)
        .getOrElse(ujson.Null),
      "resultLink" -> resultLink(job.jobId),
      "explainLink" -> explainLink(job.queryId)
    )

  // ------------------------------------------------------------------------------ evidence

  /** Prefix of at most `max` characters that does not end inside a surrogate pair. */
  private def capped(text: String, max: Int): String = {
    val cut = text.take(max)
    if (cut.nonEmpty && Character.isHighSurrogate(cut.last) && text.length > cut.length)
      cut.dropRight(1)
    else cut
  }

  /** The pointer a graph fact carries in its own JSON, when it has one. */
  private def evidencePointer(text: String): Option[String] =
    try ujson.read(text).objOpt.flatMap(_.get("evidencePointer")).flatMap(_.strOpt)
    catch { case NonFatal(_) => None }

  def evidence(rec: EvidenceItemRecord, maxSupportChars: Int): ujson.Value = {
    val i: EvidenceItem = rec.item
    val shown = capped(i.text, maxSupportChars)
    ujson.Obj(
      "evidenceId" -> i.evidenceId,
      "evidenceType" -> i.evidenceType.wire,
      "subjectIds" -> ujson.Arr.from(i.subjectIds.map(s => ujson.Str(s): ujson.Value)),
      "window" -> window(i.window),
      "metricVersion" -> nul(i.metricVersion),
      "provenance" -> upickle.default.writeJs(i.provenance),
      "sourceRecordId" -> i.provenance.sourceRecordId,
      "sourceUri" -> nul(i.s3Pointer),
      "evidencePointer" -> nul(evidencePointer(i.text)),
      "contentHash" -> i.contentHash,
      "support" -> ujson.Obj(
        "text" -> shown,
        "truncated" -> ujson.Bool(shown.length < i.text.length),
        "totalChars" -> i.text.length
      )
    )
  }

  // ------------------------------------------------------------------------------ graph

  def node(n: GraphNode): ujson.Value =
    ujson.Obj(
      "id" -> n.id,
      "label" -> n.label,
      "properties" -> ujson.Obj.from(n.properties.toList.sortBy(_._1).map { case (k, v) =>
        k -> (ujson.Str(v): ujson.Value)
      })
    )

  private def coauthor(e: CoauthorEdge): ujson.Value =
    ujson.Obj(
      "researcherA" -> e.researcherA,
      "researcherB" -> e.researcherB,
      "window" -> e.window,
      "jointPublicationCount" -> e.jointPublicationCount.toDouble,
      "firstCollaborationYear" -> e.firstCollaborationYear,
      "lastCollaborationYear" -> e.lastCollaborationYear,
      "supportingWorkIds" -> ujson.Arr.from(
        e.supportingWorkIds.map(s => ujson.Str(s): ujson.Value)
      ),
      "supportingWorkCount" -> e.supportingWorkCount.toDouble,
      "evidencePointer" -> e.evidencePointer
    )

  private def authored(a: AuthoredEdge): ujson.Value =
    ujson.Obj(
      "position" -> a.position.map(x => ujson.Num(x.toDouble): ujson.Value).getOrElse(ujson.Null),
      "year" -> a.year.map(x => ujson.Num(x.toDouble): ujson.Value).getOrElse(ujson.Null),
      "mentionCount" -> a.mentionCount
        .map(x => ujson.Num(x.toDouble): ujson.Value)
        .getOrElse(ujson.Null),
      "resolved" -> a.resolved.map(x => ujson.Bool(x): ujson.Value).getOrElse(ujson.Null)
    )

  private def edge(e: NeighborEdge): ujson.Value =
    ujson.Obj(
      "edgeId" -> e.edgeId,
      "edgeType" -> e.edgeType.wire,
      "neighborId" -> e.neighborId,
      "neighborLabel" -> e.neighborLabel,
      "coauthor" -> e.coauthor.map(coauthor).getOrElse(ujson.Null),
      "authored" -> e.authored.map(authored).getOrElse(ujson.Null)
    )

  def neighbors(page: NeighborPage, limit: Int, nextCursor: Option[String]): ujson.Value =
    ujson.Obj(
      "nodeId" -> page.nodeId,
      "edgeType" -> page.edgeType.wire,
      "window" -> page.window,
      "limit" -> limit,
      "edges" -> ujson.Arr.from(page.edges.map(edge)),
      "hasMore" -> ujson.Bool(page.hasMore),
      "nextCursor" -> nul(nextCursor)
    )

  // ------------------------------------------------------------------------------ explain

  /** The explain body (S11): plans, stages with latency, prompt and schema versions with sha256,
    * model, evidence IDs, score components, token counts and the verification status of each claim
    * and of the answer. It is built from the audit record, which holds no thinking text, no full
    * retrieved text, no question text and no key.
    */
  def explain(r: RagAuditRecord): ujson.Value = {
    val j = RagAuditRecord.toJson(r)
    ujson.Obj(
      "queryId" -> r.queryId,
      "auditVersion" -> r.auditVersion,
      "createdAt" -> r.createdAt,
      "run" -> j("run"),
      "questionChars" -> r.questionChars,
      "plans" -> j("plans"),
      "resolvedResearcherIds" -> j("resolvedResearcherIds"),
      "stages" -> ujson.Arr.from(
        r.latencyMs.map(l =>
          ujson.Obj("stage" -> l.stage, "latencyMs" -> l.ms.toDouble): ujson.Value
        )
      ),
      "prompts" -> j("prompts"),
      "schemas" -> j("schemas"),
      "models" -> j("models"),
      "calls" -> j("calls"),
      "tokens" -> j("tokens"),
      "bundleId" -> r.bundleId,
      "evidenceIds" -> ujson.Arr.from(r.evidence.map(e => ujson.Str(e.evidenceId): ujson.Value)),
      "evidence" -> j("evidence"),
      "truncation" -> j("truncation"),
      "scoreComponents" -> j.value.getOrElse("scoreComponents", ujson.Arr()),
      "semantic" -> j("semantic"),
      "claims" -> j("verification"),
      "answerStatus" -> j("answerStatus"),
      "abstention" -> j("abstention"),
      "responseId" -> r.responseId
    )
  }
}
