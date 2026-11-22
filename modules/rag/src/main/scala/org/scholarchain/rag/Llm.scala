package org.scholarchain.rag

import com.anthropic.backends.Backend
import com.anthropic.bedrock.backends.BedrockMantleBackend
import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.models.messages.{JsonOutputFormat, MessageCreateParams, OutputConfig}
import org.scholarchain.core.Hashing
import software.amazon.awssdk.auth.credentials.{AwsCredentialsProvider, DefaultCredentialsProvider}
import software.amazon.awssdk.regions.Region

import scala.jdk.CollectionConverters._
import scala.util.control.NonFatal

/** One model call (phase-09 Q9, Q11). `system` is the prompt file, `user` holds the data blocks,
  * `schemaJson` is the stage's output schema. `promptVersion`, `schemaVersion` and `schemaSha256`
  * identify the files that built the request; a recording is replayed only for a request that has
  * the same three and the same input hash ([[LlmRequest.fingerprint]]).
  */
final case class LlmRequest(
    stage: String,
    promptVersion: String,
    schemaVersion: String,
    schemaSha256: String,
    system: String,
    user: String,
    schemaJson: String,
    model: String,
    effort: String,
    maxOutputTokens: Int
) {

  /** Hash of everything the model reads: the system prompt and the user message. */
  def inputSha256: String =
    Hashing.sha256Hex((system + "\u0000" + user).getBytes(java.nio.charset.StandardCharsets.UTF_8))

  /** The identity of the request for a replay. */
  def fingerprint: RequestFingerprint =
    RequestFingerprint(stage, promptVersion, schemaSha256, inputSha256)
}

final case class RequestFingerprint(
    stage: String,
    promptVersion: String,
    schemaSha256: String,
    inputSha256: String
)

/** What came back. `text` is the concatenated text blocks and nothing else: thinking content is
  * never read, stored, logged or returned. `stopReason` is the API's, in lower case.
  */
final case class LlmReply(text: String, stopReason: String, inputTokens: Long, outputTokens: Long)

/** A call that did not give a reply. It never carries text of the request or of the response:
  * `kind` is the exception class name, `statusCode` the HTTP status when there was one.
  */
sealed trait LlmFailure {
  def statusCode: Option[Int]
  def describe: String
}
object LlmFailure {
  final case class Api(statusCode: Option[Int], kind: String) extends LlmFailure {
    def describe: String = "model call failed" + statusCode.map(" (status " + _ + ")").getOrElse("")
  }

  /** A replay was asked for a request that the recording does not hold. */
  final case class ReplayRefused(reason: String) extends LlmFailure {
    def statusCode: Option[Int] = None
    def describe: String = "replay refused: " + reason
  }
}

/** The seam in front of the model. Only QueryPlanner and AnswerSynthesis call it. Tests, the
  * benchmark replay and the recorder implement it. It returns a failure instead of throwing.
  */
trait LlmPort {
  def complete(request: LlmRequest): Either[LlmFailure, LlmReply]
}

/** Builds the SDK request. Public so the request can be checked without sending it. Effort goes
  * through `output_config`, the JSON schema through `output_config.format` (structured output), and
  * no assistant prefill is added (the model rejects it).
  */
object LlmRequests {

  private[rag] def toJava(v: ujson.Value): AnyRef = v match {
    case ujson.Null   => null
    case ujson.True   => java.lang.Boolean.TRUE
    case ujson.False  => java.lang.Boolean.FALSE
    case ujson.Str(s) => s
    case ujson.Num(d) =>
      if (d == math.rint(d) && math.abs(d) < 1e15) java.lang.Long.valueOf(d.toLong)
      else java.lang.Double.valueOf(d)
    case ujson.Arr(a) => a.map(toJava).toList.asJava
    case ujson.Obj(o) =>
      val m = new java.util.LinkedHashMap[String, AnyRef]()
      o.foreach { case (k, x) => m.put(k, toJava(x)) }
      m
  }

  /** `modelId` is the id to send (see [[BedrockLlm.modelId]] for Bedrock). */
  def params(request: LlmRequest, modelId: String): MessageCreateParams = {
    val schemaProps = new java.util.LinkedHashMap[String, JsonValue]()
    ujson.read(request.schemaJson).obj.foreach { case (k, v) =>
      schemaProps.put(k, JsonValue.from(toJava(v)))
    }
    val format = JsonOutputFormat
      .builder()
      .schema(JsonOutputFormat.Schema.builder().additionalProperties(schemaProps).build())
      .build()
    val config = OutputConfig
      .builder()
      .effort(OutputConfig.Effort.of(request.effort))
      .format(format)
      .build()
    MessageCreateParams
      .builder()
      .model(modelId)
      .maxTokens(request.maxOutputTokens.toLong)
      .system(request.system)
      .addUserMessage(request.user)
      .outputConfig(config)
      .build()
  }
}

/** The adapter over an SDK client (Anthropic API or Bedrock). It reads text blocks only. 429 and
  * 5xx are retried by the SDK's own policy; any other failure becomes a [[LlmFailure.Api]] with the
  * status code, and no text is kept.
  */
final class SdkLlm(client: AnthropicClient, modelId: String => String) extends LlmPort {

  def complete(request: LlmRequest): Either[LlmFailure, LlmReply] =
    try {
      val msg = client.messages().create(LlmRequests.params(request, modelId(request.model)))
      val text = msg
        .content()
        .asScala
        .filter(_.isText)
        .map(_.text().get().text())
        .mkString
      val stop = msg.stopReason().map[String](_.asString()).orElse("unknown")
      Right(LlmReply(text, stop, msg.usage().inputTokens(), msg.usage().outputTokens()))
    } catch {
      case e: AnthropicServiceException =>
        Left(LlmFailure.Api(Some(e.statusCode()), e.getClass.getSimpleName))
      case NonFatal(e) => Left(LlmFailure.Api(None, e.getClass.getSimpleName))
    }
}

object AnthropicLlm {

  val KeyVariable: String = "ANTHROPIC_API_KEY"

  /** Builds the client for the Anthropic API. Only whether the variable is set is checked here, in
    * the injected map (never its value); the SDK reads the value from the process environment
    * itself when the client is built. Only `AskMain` calls this.
    */
  def fromEnvironment(
      env: Map[String, String],
      timeout: Option[java.time.Duration] = None
  ): Either[String, LlmPort] =
    if (!env.get(KeyVariable).exists(_.nonEmpty))
      Left(KeyVariable + " is not set; real model calls need it in the environment")
    else
      try {
        val b = AnthropicOkHttpClient.builder().fromEnv()
        timeout.foreach(t => b.timeout(t))
        Right(new SdkLlm(b.build(), identity))
      } catch { case NonFatal(e) => Left("cannot build the client: " + e.getClass.getSimpleName) }

  /** For a test: a client that sends to `baseUrl` with an explicit dummy key. `timeout` is the
    * per-request timeout (Phase 10, S12): the service passes `services.downstream.llmTimeoutMs`;
    * none keeps the SDK default. The SDK retry policy is not changed (`maxRetries(0)` here is the
    * test seam's own).
    */
  def forBaseUrl(
      baseUrl: String,
      apiKey: String,
      timeout: Option[java.time.Duration] = None
  ): LlmPort =
    new SdkLlm(clientForBaseUrl(baseUrl, apiKey, timeout), identity)

  /** The SDK client behind [[forBaseUrl]], so a test can inspect its options without sending. */
  def clientForBaseUrl(
      baseUrl: String,
      apiKey: String,
      timeout: Option[java.time.Duration] = None
  ): AnthropicClient = {
    val b = AnthropicOkHttpClient.builder().baseUrl(baseUrl).apiKey(apiKey).maxRetries(0)
    timeout.foreach(t => b.timeout(t))
    b.build()
  }
}

/** The Bedrock adapter, built on the SDK's `BedrockMantleBackend` (the Messages API on Bedrock),
  * not on the legacy `BedrockBackend`. A Bedrock model id carries the `anthropic.` prefix. The
  * model id stays configuration (`llm.synthesisModelId`); the prefix is added here when missing.
  *
  * It has never run: this account's Bedrock quotas are 0 (instructor approval A9). Only the request
  * construction is unit-tested.
  */
object BedrockLlm {

  val ModelPrefix: String = "anthropic."

  def modelId(configured: String): String =
    if (configured.startsWith(ModelPrefix)) configured else ModelPrefix + configured

  def backend(region: String, credentials: AwsCredentialsProvider): Backend =
    BedrockMantleBackend
      .builder()
      .region(Region.of(region))
      .awsCredentialsProvider(credentials)
      .build()

  def client(
      region: String,
      credentials: AwsCredentialsProvider,
      timeout: Option[java.time.Duration] = None
  ): AnthropicClient = {
    val b = AnthropicOkHttpClient.builder().backend(backend(region, credentials))
    timeout.foreach(t => b.timeout(t))
    b.build()
  }

  /** The default AWS credential chain: the runtime role on AWS, never a key in configuration.
    * `timeout` is the per-request timeout (Phase 10, S12); none keeps the SDK default.
    */
  def port(region: String, timeout: Option[java.time.Duration] = None): LlmPort =
    new SdkLlm(client(region, DefaultCredentialsProvider.builder().build(), timeout), modelId)

  /** For a test: the SDK request params, without sending them. */
  def params(request: LlmRequest): MessageCreateParams =
    LlmRequests.params(request, modelId(request.model))
}

/** Writes every call to a sink as one JSON line, then returns the answer unchanged. It is the
  * recorder of `AskMain record-benchmark`. A line holds the request fingerprint, the answer text
  * (model output, never thinking), the tokens and the latency, so a later replay needs no network.
  * No key and no prompt text is written, only hashes.
  */
final class RecordingLlm(inner: LlmPort, sink: String => Unit, clock: () => Long) extends LlmPort {

  /** The benchmark question the next calls belong to. */
  @volatile var questionId: String = ""

  def complete(request: LlmRequest): Either[LlmFailure, LlmReply] = {
    val t0 = clock()
    val r = inner.complete(request)
    val ms = clock() - t0
    val base = ujson.Obj(
      "kind" -> "call",
      "questionId" -> questionId,
      "stage" -> request.stage,
      "promptVersion" -> request.promptVersion,
      "schemaVersion" -> request.schemaVersion,
      "schemaSha256" -> request.schemaSha256,
      "inputSha256" -> request.inputSha256,
      "model" -> request.model,
      "effort" -> request.effort,
      "latencyMs" -> ms.toDouble
    )
    r match {
      case Right(rep) =>
        base("ok") = true
        base("text") = rep.text
        base("stopReason") = rep.stopReason
        base("inputTokens") = rep.inputTokens.toDouble
        base("outputTokens") = rep.outputTokens.toDouble
      case Left(f) =>
        base("ok") = false
        base("statusCode") = f.statusCode.map(c => ujson.Num(c.toDouble)).getOrElse(ujson.Null)
    }
    sink(ujson.write(base))
    r
  }
}

/** One recorded call. */
final case class RecordedCall(
    questionId: String,
    fingerprint: RequestFingerprint,
    reply: Option[LlmReply],
    statusCode: Option[Int],
    latencyMs: Long
)

object Recording {

  val Format: String = "benchmark-recording@1"

  def parse(lines: Iterator[String]): (ujson.Obj, List[RecordedCall]) = {
    val parsed = lines.filter(_.trim.nonEmpty).map(l => ujson.read(l).obj).toList
    if (parsed.isEmpty || parsed.head.get("kind").map(_.str) != Some("header"))
      throw new IllegalArgumentException("recording: the first line is not the header")
    if (parsed.head.get("format").map(_.str) != Some(Format))
      throw new IllegalArgumentException("recording: unknown format")
    val calls = parsed.tail.map { o =>
      val fp = RequestFingerprint(
        o("stage").str,
        o("promptVersion").str,
        o("schemaSha256").str,
        o("inputSha256").str
      )
      val ok = o("ok").bool
      RecordedCall(
        o("questionId").str,
        fp,
        if (ok)
          Some(
            LlmReply(
              o("text").str,
              o("stopReason").str,
              o("inputTokens").num.toLong,
              o("outputTokens").num.toLong
            )
          )
        else None,
        o.get("statusCode").flatMap(_.numOpt).map(_.toInt),
        o("latencyMs").num.toLong
      )
    }
    (parsed.head, calls)
  }
}

/** Replays a recording through the [[LlmPort]] seam, with no network. It refuses a request that the
  * recording does not hold: a different prompt version, schema sha256 or input hash is a
  * [[LlmFailure.ReplayRefused]], never a guess. A request that was recorded twice (a retry) is
  * answered with the first record, then the second, in order.
  */
final class ReplayLlm(calls: List[RecordedCall]) extends LlmPort {
  private val queues = scala.collection.mutable.Map.empty[RequestFingerprint, List[RecordedCall]]
  calls.groupBy(_.fingerprint).foreach { case (k, v) => queues(k) = v }

  /** Replies served so far. For the report. */
  @volatile var served: Int = 0

  def complete(request: LlmRequest): Either[LlmFailure, LlmReply] = synchronized {
    val fp = request.fingerprint
    queues.get(fp) match {
      case Some(head :: tail) =>
        queues(fp) = tail
        served += 1
        head.reply match {
          case Some(r) => Right(r)
          case None    => Left(LlmFailure.Api(head.statusCode, "RecordedFailure"))
        }
      case Some(Nil) =>
        Left(LlmFailure.ReplayRefused("the recording holds no further reply for this request"))
      case None =>
        val sameStage = calls.filter(_.fingerprint.stage == fp.stage)
        val why =
          if (!sameStage.exists(_.fingerprint.promptVersion == fp.promptVersion))
            "prompt version " + fp.promptVersion + " is not in the recording"
          else if (!sameStage.exists(_.fingerprint.schemaSha256 == fp.schemaSha256))
            "schema sha256 differs from the recording"
          else "input hash differs from the recording"
        Left(LlmFailure.ReplayRefused(why))
    }
  }
}
