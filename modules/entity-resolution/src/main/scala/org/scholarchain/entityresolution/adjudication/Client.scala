package org.scholarchain.entityresolution.adjudication

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.models.messages.{JsonOutputFormat, MessageCreateParams, OutputConfig}

import scala.jdk.CollectionConverters._
import scala.util.control.NonFatal

/** One adjudication call. `schemaJson` is the strict output schema; `user` holds the input JSON
  * (data only).
  */
final case class ClientRequest(
    system: String,
    user: String,
    schemaJson: String,
    model: String,
    effort: String,
    maxOutputTokens: Int
)

/** What came back. `stopReason` is the API's stop reason in lower case (`end_turn`, `max_tokens`,
  * `refusal`, ...). `text` is the concatenated text blocks (empty for a refusal).
  */
final case class ClientReply(
    text: String,
    stopReason: String,
    inputTokens: Long,
    outputTokens: Long
)

/** A transport or API failure. The pair stays unadjudicated and nothing is cached. */
final class ClientError(message: String) extends RuntimeException(message)

/** The seam in front of the model. Tests use a fake. */
trait AdjudicationClient {
  def complete(request: ClientRequest): ClientReply
}

/** The real client, built on the official Java SDK (`com.anthropic:anthropic-java`). The API key is
  * read from the process environment variable `ANTHROPIC_API_KEY` when the client is constructed,
  * and nowhere else. The key is never printed, logged or stored.
  */
final class AnthropicAdjudicationClient private (underlying: AnthropicClient)
    extends AdjudicationClient {

  def complete(request: ClientRequest): ClientReply =
    try {
      val schemaProps = new java.util.LinkedHashMap[String, JsonValue]()
      ujson.read(request.schemaJson).obj.foreach { case (k, v) =>
        schemaProps.put(k, JsonValue.from(AnthropicAdjudicationClient.toJava(v)))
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
      val params = MessageCreateParams
        .builder()
        .model(request.model)
        .maxTokens(request.maxOutputTokens.toLong)
        .system(request.system)
        .addUserMessage(request.user)
        .outputConfig(config)
        .build()
      val msg = underlying.messages().create(params)
      val text = msg
        .content()
        .asScala
        .filter(_.isText)
        .map(_.text().get().text())
        .mkString
      val stop = msg.stopReason().map[String](_.asString()).orElse("unknown")
      ClientReply(text, stop, msg.usage().inputTokens(), msg.usage().outputTokens())
    } catch {
      case NonFatal(e) => throw new ClientError(e.getClass.getSimpleName + ": " + e.getMessage)
    }
}

object AnthropicAdjudicationClient {

  val KeyVariable: String = "ANTHROPIC_API_KEY"

  /** Builds the client from the environment. Only whether the variable is set is checked here
    * (never its value); the SDK reads the value itself.
    */
  def fromEnvironment(env: Map[String, String]): Either[String, AnthropicAdjudicationClient] =
    if (!env.get(KeyVariable).exists(_.nonEmpty))
      Left(KeyVariable + " is not set; real adjudication calls need it in the environment")
    else
      try Right(new AnthropicAdjudicationClient(AnthropicOkHttpClient.fromEnv()))
      catch { case NonFatal(e) => Left("cannot construct the client: " + e.getClass.getSimpleName) }

  /** ujson to plain Java values (maps, lists, strings, numbers, booleans) for `JsonValue.from`. */
  private[adjudication] def toJava(v: ujson.Value): AnyRef = v match {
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
}
