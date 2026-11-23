package org.scholarchain.rag

import org.scholarchain.core.ScholarChainConfig
import org.scholarchain.storage.{
  EmbeddingFailure,
  EmbeddingPort,
  EmbeddingResult,
  InputType,
  RetriesExhausted,
  RetryPolicy
}

import java.io.IOException
import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse, HttpTimeoutException}
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.atomic.AtomicLong
import scala.util.control.NonFatal

/** The answer of the HTTP layer: a status and a body. */
final case class HttpReply(status: Int, body: String)

/** The HTTP layer did not get an answer: a timeout, or an I/O error. Always transient. `reason` is
  * a fixed phrase.
  */
final case class TransportError(reason: String)

/** The one HTTP call the Voyage client makes. It is an interface so that tests fake it: no test
  * touches the network.
  */
trait HttpTransport {

  /** POSTs `body` (JSON) to `url` with `headers`, waiting at most `timeoutSeconds`. */
  def post(
      url: String,
      headers: Map[String, String],
      body: String,
      timeoutSeconds: Int
  ): Either[TransportError, HttpReply]
}

/** The JDK `java.net.http.HttpClient` as the transport. The client is thread-safe. */
final class JdkHttpTransport(client: HttpClient = HttpClient.newHttpClient())
    extends HttpTransport {
  def post(
      url: String,
      headers: Map[String, String],
      body: String,
      timeoutSeconds: Int
  ): Either[TransportError, HttpReply] =
    try {
      val b = HttpRequest
        .newBuilder(URI.create(url))
        .timeout(Duration.ofSeconds(timeoutSeconds.toLong))
        .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
      headers.foreach { case (k, v) => b.header(k, v) }
      val r = client.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
      Right(HttpReply(r.statusCode(), r.body()))
    } catch {
      case _: HttpTimeoutException => Left(TransportError("timeout"))
      case _: IOException          => Left(TransportError("I/O error"))
      case _: InterruptedException =>
        Thread.currentThread().interrupt()
        Left(TransportError("interrupted"))
    }

  override def toString: String = "JdkHttpTransport"
}

/** A port that knows the tokens it was billed for answers it could not use (a 2xx answer with a
  * wrong embedding length, a bad index or a wrong count). In Phase 8 the queue never saw those
  * tokens, because a failure carried none in Phase 8. Since Phase 13 the failure carries them
  * (`EmbeddingFailure.billedTokens`) and `EmbedMain` reports the queue's count; this trait is the
  * port's own running total.
  */
trait BilledTokens {

  /** Tokens that `usage` reported on answers that were then refused as failures. */
  def unusableTokens: Long

  /** Every token the provider reported: usable answers and unusable ones. */
  def billedTokens: Long
}

/** The Voyage embeddings client (phase-08 V8), the [[EmbeddingPort]] of the embedding queue.
  *
  * Request: `POST cfg.embedding.voyageEndpoint`, headers `Authorization: Bearer <key>` and
  * `Content-Type: application/json`, body
  * `{model, input, input_type, output_dimension, output_dtype, truncation: false}` with the model,
  * dimension and dtype of the configuration. `truncation` is false, so an over-long text fails
  * loudly.
  *
  * Response (the Voyage documentation as summarized for this phase; the first real call confirms
  * it): `{"data":[{"embedding":[...],"index":i}, ...],"usage":{"total_tokens":N}}`. The vectors are
  * put in `index` order. The count, the indexes and the dimension are checked against the request.
  * `tokens` is `usage.total_tokens`.
  *
  * Failures, never an exception:
  *   - 429, any 5xx, a timeout or an I/O error are retried with the backoff of `retry`
  *     (`storage.retry.*`), and after the last attempt are [[EmbeddingFailure.Transient]] with the
  *     number of attempts;
  *   - any other status that is not 2xx, a body that is not the expected shape, a wrong count, a
  *     wrong dimension or a missing `usage` are [[EmbeddingFailure.Permanent]], not retried. A paid
  *     answer that cannot be used is still `Permanent`, not a guess.
  *
  * Billed tokens of an unusable answer (finding 4): when a 2xx body has a readable
  * `usage.total_tokens` but fails the count, index or dimension check, those tokens are added to
  * `billedTokens` and `unusableTokens` before the [[EmbeddingFailure.Permanent]] is returned. The
  * client refuses a new call, as [[EmbeddingFailure.TokenCapReached]] (not a call and not a failure
  * for the queue), once `billedTokens` has reached `embedding.maxTokensPerRun`. The unusable
  * answer's tokens are on the `Permanent` failure (`billedTokens`), so the queue counts them toward
  * its cap and in `EmbedCounts.unusableTokens`, and `EmbedMain` reports them.
  *
  * The `reason` of a failure is a fixed phrase. The response body and the request text are in no
  * failure, no exception and no log. The class does not log at all.
  *
  * The key: a constructor argument. The caller reads it from the `VOYAGE_API_KEY` environment
  * variable at runtime and nowhere else. This class keeps it in a private field, sends it only in
  * the Authorization header, and does not put it in `toString`, an error or a log. A key with white
  * space or control characters is refused when the client is made (the message does not hold it).
  *
  * Thread-safe: it holds no mutable state, and its transport is thread-safe, so up to
  * `embedding.maxConcurrency` calls may run at once.
  */
final class VoyageEmbeddingPort(
    cfg: ScholarChainConfig,
    apiKey: String,
    transport: HttpTransport,
    retry: RetryPolicy
) extends EmbeddingPort
    with BilledTokens {
  require(apiKey.nonEmpty, "the Voyage API key is empty")
  require(
    apiKey.forall(c => c > ' ' && c != '\u007f'),
    "the Voyage API key has white space or control characters"
  )

  private val emb = cfg.embedding
  private val key = apiKey
  private val billed = new AtomicLong(0)
  private val unusable = new AtomicLong(0)

  def unusableTokens: Long = unusable.get
  def billedTokens: Long = billed.get

  /** An attempt that is worth another try. */
  private final class TransientAttempt(val status: Option[Int], val reason: String)
      extends RuntimeException(reason, null, false, false)

  /** An answer that no retry can improve. */
  private final class PermanentAttempt(
      val status: Option[Int],
      val reason: String,
      val billedTokens: Long = 0L
  ) extends RuntimeException(reason, null, false, false)

  private def requestBody(texts: Seq[String], inputType: InputType): String =
    ujson.write(
      ujson.Obj(
        "model" -> emb.modelId,
        "input" -> ujson.Arr.from(texts.map(ujson.Str(_))),
        "input_type" -> inputType.wire,
        "output_dimension" -> emb.dimension,
        "output_dtype" -> emb.dtype,
        "truncation" -> false
      )
    )

  private def statusReason(status: Int): String = status match {
    case 400                      => "bad request"
    case 401 | 403                => "authentication or permission refused"
    case 404                      => "endpoint not found"
    case 413                      => "request too large"
    case 422                      => "request not processable"
    case s if s >= 300 && s < 400 => "unexpected redirect"
    case _                        => "client error"
  }

  def embed(
      texts: Seq[String],
      inputType: InputType
  ): Either[EmbeddingFailure, EmbeddingResult] = {
    val model = emb.modelVersion
    if (texts.isEmpty) Right(EmbeddingResult(Vector.empty, model, 0L, 0))
    else if (texts.size > org.scholarchain.core.EmbeddingConfig.MaxBatchSize)
      Left(EmbeddingFailure.Permanent(None, 1, "too many texts in one request"))
    else if (billed.get >= emb.maxTokensPerRun)
      // No request is sent: the queue records a token-cap stop, not a call and not a failure.
      Left(EmbeddingFailure.TokenCapReached(billed.get, emb.maxTokensPerRun))
    else {
      val body = requestBody(texts, inputType)
      val headers = Map(
        "Authorization" -> ("Bearer " + key),
        "Content-Type" -> "application/json",
        "Accept" -> "application/json"
      )
      var attempts = 0
      try {
        val vectors = retry.run(_.isInstanceOf[TransientAttempt]) {
          attempts += 1
          once(body, headers, texts.size)
        }
        Right(
          EmbeddingResult(vectors._1, model, vectors._2, attempts)
        )
      } catch {
        case e: RetriesExhausted =>
          e.getCause match {
            case t: TransientAttempt =>
              Left(EmbeddingFailure.Transient(t.status, attempts, t.reason))
            case _ => Left(EmbeddingFailure.Transient(None, attempts, "gave up"))
          }
        case p: PermanentAttempt =>
          Left(EmbeddingFailure.Permanent(p.status, attempts, p.reason, p.billedTokens))
        case NonFatal(_) =>
          Left(EmbeddingFailure.Permanent(None, math.max(1, attempts), "unexpected client error"))
      }
    }
  }

  /** One HTTP attempt. Returns the vectors in input order and the billed tokens, or throws a
    * [[TransientAttempt]] or a [[PermanentAttempt]].
    */
  private def once(
      body: String,
      headers: Map[String, String],
      count: Int
  ): (IndexedSeq[IndexedSeq[Float]], Long) =
    transport.post(emb.voyageEndpoint, headers, body, emb.requestTimeoutSeconds) match {
      case Left(e)                  => throw new TransientAttempt(None, e.reason)
      case Right(HttpReply(429, _)) => throw new TransientAttempt(Some(429), "rate limited")
      case Right(HttpReply(s, _)) if s >= 500 && s < 600 =>
        throw new TransientAttempt(Some(s), "server error")
      case Right(HttpReply(s, _)) if s < 200 || s >= 300 =>
        throw new PermanentAttempt(Some(s), statusReason(s))
      case Right(HttpReply(s, b)) => parse(s, b, count)
    }

  private def parse(
      status: Int,
      body: String,
      count: Int
  ): (IndexedSeq[IndexedSeq[Float]], Long) = {
    def bad(why: String): Nothing = throw new PermanentAttempt(Some(status), why)
    val json =
      try ujson.read(body)
      catch { case NonFatal(_) => bad("malformed response") }
    val obj = json match {
      case o: ujson.Obj => o
      case _            => bad("malformed response")
    }
    // The billed tokens are read first, so a refused answer still counts (finding 4).
    val usage: Option[Long] = obj.value.get("usage") match {
      case Some(u: ujson.Obj) =>
        u.value.get("total_tokens") match {
          case Some(ujson.Num(d)) if d.isWhole && d >= 0 => Some(d.toLong)
          case _                                         => None
        }
      case _ => None
    }
    try {
      val data = obj.value.get("data") match {
        case Some(ujson.Arr(a)) => a.toList
        case _                  => bad("malformed response")
      }
      if (data.size != count) bad("count mismatch")
      val indexed: List[(Int, IndexedSeq[Float])] = data.map {
        case o: ujson.Obj =>
          val idx = o.value.get("index") match {
            case Some(ujson.Num(d)) if d.isWhole && d >= 0 && d < count => d.toInt
            case _                                                      => bad("bad index")
          }
          val vec = o.value.get("embedding") match {
            case Some(ujson.Arr(v)) =>
              if (v.size != emb.dimension) bad("dimension mismatch")
              v.iterator.map {
                case ujson.Num(d) => d.toFloat
                case _            => bad("malformed response")
              }.toVector
            case _ => bad("malformed response")
          }
          (idx, vec)
        case _ => bad("malformed response")
      }
      if (indexed.map(_._1).distinct.size != count) bad("bad index")
      val tokens = usage.getOrElse(bad("response has no token usage"))
      billed.addAndGet(tokens)
      (indexed.sortBy(_._1).map(_._2).toVector, tokens)
    } catch {
      case p: PermanentAttempt =>
        usage.foreach { t =>
          billed.addAndGet(t)
          unusable.addAndGet(t)
        }
        // the billed tokens travel on the failure, so the queue counts them (V-H17 item 3)
        throw new PermanentAttempt(p.status, p.reason, usage.getOrElse(0L))
    }
  }

  override def toString: String =
    "VoyageEmbeddingPort(model=" + emb.modelVersion + ", key=<redacted>)"
}

object VoyageEmbeddingPort {

  /** The production client: the JDK HTTP client and the retry policy of `storage.retry.*`. */
  def apply(cfg: ScholarChainConfig, apiKey: String): VoyageEmbeddingPort =
    new VoyageEmbeddingPort(cfg, apiKey, new JdkHttpTransport(), RetryPolicy(cfg.storage.retry))
}
