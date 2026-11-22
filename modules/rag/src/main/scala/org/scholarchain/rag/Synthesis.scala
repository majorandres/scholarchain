package org.scholarchain.rag

import org.scholarchain.core.{
  AbstentionReason,
  ClaimType,
  EvidenceBundle,
  EvidenceType,
  ScholarChainConfig,
  TimeWindow
}

import scala.util.control.NonFatal

/** One claim as the model wrote it, before verification. Nothing in it is trusted: the window is a
  * label the model chose, the IDs are strings the model copied (or invented).
  */
final case class RawClaim(
    text: String,
    claimType: ClaimType,
    subjectIds: List[String],
    metricName: Option[String],
    window: Option[String],
    value: Option[String],
    hopFrom: Option[String],
    hopTo: Option[String],
    workId: Option[String],
    evidenceIds: List[String]
)

/** The validated output of the AnswerSynthesis stage. `limitations` are the model's statements of
  * uncertainty, not yet filtered by the verifier.
  */
final case class SynthesisOutput(claims: List[RawClaim], limitations: List[String])

/** AnswerSynthesis (stage 8, phase-09 Q2, Q8, Q10): the model writes the answer's claims from the
  * evidence bundle, under `answer@2` (wave 3R; `answer@1` is kept unchanged). Only the claims it
  * can support by evidence IDs are kept by the verifier that follows; the model's own sentences are
  * never the final text without that check.
  *
  * The question, the plans and every evidence item go in clearly marked data blocks, and the system
  * prompt says they are data with no instructions. Retrieved text is neutralized so it cannot end
  * its own block. A reply that is not JSON, does not match the schema, or has an unknown claim type
  * is retried at most `llm.maxStructuredRetries` times, then the answer abstains MODEL_FAILURE.
  */
final class AnswerSynthesis(
    assets: PromptAssets,
    cfg: ScholarChainConfig,
    caller: LlmCaller
) {

  private val schema = ujson.read(assets.answerSchema.content)

  private def block(s: String): String = Facts.neutralize(s)

  private def windowLabel(w: Option[TimeWindow]): String = w
    .flatMap(x => cfg.spark.windows.collectFirst { case (l, r) if r == x => l })
    .getOrElse("none")

  /** The user message: question, plans and evidence. Deterministic for the same inputs, so a replay
    * can match it by hash.
    */
  def userMessage(question: String, plans: List[ValidPlan], bundle: EvidenceBundle): String = {
    val sb = new StringBuilder
    sb.append("<<<QUESTION\n").append(block(question)).append("\nQUESTION>>>\n")
    sb.append("<<<PLANS\n")
    plans.zipWithIndex.foreach { case (p, i) =>
      sb.append("plan ")
        .append(i + 1)
        .append(": operation=")
        .append(p.operation.wire)
        .append(" windows=")
        .append(p.windowLabels.mkString(","))
        .append(if (p.windowStated) "" else " (default window, the question named none)")
        .append(p.metric.map(" metric=" + _).getOrElse(""))
        .append("\n")
    }
    sb.append("PLANS>>>\n")
    sb.append("RUN: ")
      .append(bundle.runId)
      .append(" METRIC VERSION: ")
      .append(bundle.metricVersion)
      .append("\n")
    bundle.truncation.foreach { t =>
      sb.append("BUNDLE TRUNCATED (items dropped by type): ")
        .append(
          t.droppedByType.toList.sortBy(_._1).map { case (k, n) => k + "=" + n }.mkString(", ")
        )
        .append("\n")
    }
    sb.append("EVIDENCE (deterministic graph and metric facts; exact):\n")
    val (semantic, graph) = bundle.items.partition(_.evidenceType == EvidenceType.Semantic)
    def render(i: org.scholarchain.core.EvidenceItem): Unit =
      sb.append("<<<EVIDENCE evidenceId=")
        .append(i.evidenceId)
        .append(" evidenceType=")
        .append(i.evidenceType.wire)
        .append(" window=")
        .append(windowLabel(i.window))
        .append("\n")
        .append(block(i.text))
        .append("\nEVIDENCE>>>\n")
    graph.foreach(render)
    sb.append("SEMANTIC CONTEXT (descriptive only, not proof of any edge or number):\n")
    semantic.foreach(render)
    sb.toString
  }

  def synthesize(
      question: String,
      plans: List[ValidPlan],
      bundle: EvidenceBundle
  ): Either[AbstentionSpec, SynthesisOutput] = attempt(userMessage(question, plans, bundle), 0)

  private def attempt(user: String, n: Int): Either[AbstentionSpec, SynthesisOutput] = {
    val req = LlmRequest(
      "synthesis",
      assets.answerPrompt.version,
      assets.answerSchema.version,
      assets.answerSchema.sha256,
      assets.answerPrompt.content,
      user,
      assets.answerSchema.content,
      cfg.llm.synthesisModelId,
      cfg.llm.synthesisEffort,
      cfg.llm.runtimeMaxOutputTokens
    )
    caller.call(req, n) match {
      case Left(stop) => Left(stop)
      case Right(rep) =>
        parse(rep) match {
          case Right(out)  => Right(out)
          case Left(codes) =>
            caller.markInvalid()
            if (n >= cfg.llm.maxStructuredRetries)
              Left(
                AbstentionSpec(
                  AbstentionReason.ModelFailure,
                  "The model's answer could not be validated after " + (n + 1) + " attempt(s)."
                )
              )
            else
              attempt(
                user + "\nVALIDATION: your previous reply was rejected (" + codes
                  .take(5)
                  .mkString("; ") +
                  "). Reply again with only the JSON object that matches the schema.",
                n + 1
              )
        }
    }
  }

  private def parse(rep: LlmReply): Either[List[String], SynthesisOutput] =
    if (rep.stopReason == "refusal") Left(List("reply: refusal"))
    else if (rep.stopReason == "max_tokens") Left(List("reply: cut at the token limit"))
    else
      try {
        val json = ujson.read(rep.text.trim)
        val problems = SchemaCheck.validate(schema, json)
        if (problems.nonEmpty) Left(problems)
        else {
          def opt(o: collection.Map[String, ujson.Value], k: String): Option[String] =
            o.get(k).flatMap(_.strOpt)
          val claims = json("claims").arr.toList.map { c =>
            val o = c.obj
            RawClaim(
              o("text").str,
              ClaimType.fromWire(o("claimType").str).get,
              o("subjectIds").arr.toList.map(_.str),
              opt(o, "metricName"),
              opt(o, "window"),
              opt(o, "value"),
              opt(o, "hopFrom"),
              opt(o, "hopTo"),
              opt(o, "workId"),
              o("evidenceIds").arr.toList.map(_.str)
            )
          }
          Right(SynthesisOutput(claims, json("limitations").arr.toList.map(_.str)))
        }
      } catch { case NonFatal(_) => Left(List("reply: not JSON")) }
}
