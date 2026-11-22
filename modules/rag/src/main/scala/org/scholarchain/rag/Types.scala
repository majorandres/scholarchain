package org.scholarchain.rag

import org.scholarchain.core.{AbstentionReason, ResearcherCandidate, TimeWindow}

import scala.collection.mutable.ListBuffer

/** The run that the graph holds and the answer is reported with (every result carries the run ID,
  * the metric version and its window). It comes from the `DatasetSnapshot` vertex.
  */
final case class ServedRun(
    runId: String,
    datasetSnapshot: String,
    graphVersion: String,
    metricVersion: String
)

/** Why an answer abstains, with the message shown to the user and the candidates of an ambiguous
  * name. The message is a fixed sentence plus names and counts; it holds no model text.
  */
final case class AbstentionSpec(
    reason: AbstentionReason,
    message: String,
    candidates: List[ResearcherCandidate] = Nil
)

/** Stops the workflow early with an abstention. Internal: [[Runtime.answer]] turns it into an
  * abstaining answer, so no caller sees it.
  */
final class AbstainException(val spec: AbstentionSpec)
    extends RuntimeException(spec.reason.wire + ": " + spec.message, null, false, false)

/** One model call, as the audit and the benchmark report it. `outcome` is `ok`, `invalid` (the
  * reply failed validation), `failed` (no reply) or `over-budget`.
  */
final case class CallRecord(
    stage: String,
    attempt: Int,
    model: String,
    effort: String,
    inputTokens: Long,
    outputTokens: Long,
    stopReason: String,
    latencyMs: Long,
    outcome: String
)

/** Makes the model calls of one question and keeps its token budget (`llm.maxTokensPerQuery`).
  *   - Before a call: if the tokens used already reach the budget, or the request alone (estimated
  *     at one token per three characters, which over-counts) could not fit in what is left, the
  *     call is not made and the answer abstains with TOKEN_BUDGET_EXCEEDED.
  *   - After a call: if the tokens used now pass the budget, the reply is discarded and the answer
  *     abstains the same way.
  *   - A failed call abstains with MODEL_FAILURE and the status code, never any text.
  */
final class LlmCaller(port: LlmPort, maxTokensPerQuery: Long, nowMillis: () => Long) {
  private val log = ListBuffer.empty[CallRecord]
  private var usedTokens = 0L

  def used: Long = usedTokens
  def calls: List[CallRecord] = log.toList

  private def over(stage: String, why: String): AbstentionSpec =
    AbstentionSpec(
      AbstentionReason.TokenBudgetExceeded,
      "The token budget of " + maxTokensPerQuery + " tokens for one question was exceeded " + why +
        " (stage " + stage + ", " + usedTokens + " tokens used). No answer was produced."
    )

  def call(request: LlmRequest, attempt: Int): Either[AbstentionSpec, LlmReply] = {
    val estimate = (request.system.length + request.user.length) / 3L + 1L
    if (usedTokens >= maxTokensPerQuery || usedTokens + estimate > maxTokensPerQuery) {
      log += CallRecord(
        request.stage,
        attempt,
        request.model,
        request.effort,
        0,
        0,
        "none",
        0,
        "over-budget"
      )
      Left(over(request.stage, "before the call"))
    } else {
      val t0 = nowMillis()
      val r = port.complete(request)
      val ms = nowMillis() - t0
      r match {
        case Left(f) =>
          log += CallRecord(
            request.stage,
            attempt,
            request.model,
            request.effort,
            0,
            0,
            "none",
            ms,
            "failed"
          )
          Left(
            AbstentionSpec(
              AbstentionReason.ModelFailure,
              f.describe + " (stage " + request.stage + ")"
            )
          )
        case Right(rep) =>
          usedTokens += rep.inputTokens + rep.outputTokens
          val overBudget = usedTokens > maxTokensPerQuery
          log += CallRecord(
            request.stage,
            attempt,
            request.model,
            request.effort,
            rep.inputTokens,
            rep.outputTokens,
            rep.stopReason,
            ms,
            if (overBudget) "over-budget" else "ok"
          )
          if (overBudget) Left(over(request.stage, "by the call")) else Right(rep)
      }
    }
  }

  /** Marks the last call as `invalid`: its reply came back but failed validation. */
  def markInvalid(): Unit =
    if (log.nonEmpty && log.last.outcome == "ok")
      log(log.size - 1) = log.last.copy(outcome = "invalid")
}

/** The wall time of each stage of one question, in milliseconds, in the order the stages ran.
  * `onStart` is told the stage's name when it starts, before its work (Phase 10: the service keeps
  * the job's stage and heartbeat). A listener that throws is ignored: it must not break the answer.
  */
final class StageTimer(nowMillis: () => Long, onStart: String => Unit = _ => ()) {
  private val log = ListBuffer.empty[(String, Long)]

  /** Tells the listener a stage starts, without timing it (the audit stage is not timed). */
  def announce(stage: String): Unit =
    try onStart(stage)
    catch { case scala.util.control.NonFatal(_) => () }

  def time[A](stage: String)(body: => A): A = {
    announce(stage)
    val t0 = nowMillis()
    try body
    finally log += (stage -> (nowMillis() - t0))
  }

  def latencies: List[(String, Long)] = log.toList
}

object Windows {

  /** The label with the widest year range (ties by label): the default window of a question that
    * names none. Stated in the answer.
    */
  def widest(windows: Map[String, TimeWindow]): String =
    windows.toList.sortBy { case (l, w) => (-(w.endYear.toLong - w.startYear.toLong), l) }.head._1
}
