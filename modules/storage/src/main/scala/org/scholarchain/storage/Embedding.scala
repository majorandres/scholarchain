package org.scholarchain.storage

/** What the text is embedded for. Voyage's `input_type`: `document` for units, `query` for
  * questions.
  */
sealed abstract class InputType(val wire: String)
object InputType {
  case object Document extends InputType("document")
  case object Query extends InputType("query")
  val all: List[InputType] = List(Document, Query)

  def parse(s: String): InputType =
    all.find(_.wire == s).getOrElse(throw new MalformedItem("unknown input type: " + s))
}

/** A successful embedding call (phase-08 V2).
  *   - `vectors`: one per input text, IN INPUT ORDER.
  *   - `modelVersion`: the one-string model version (`voyage-4-lite@1024:float:v1`, V7) that the
  *     vectors belong to. The queue refuses vectors whose version is not the configured one.
  *   - `tokens`: tokens the provider billed for the call (Voyage's `usage.total_tokens`).
  *   - `attempts`: HTTP attempts made, 1 when the first one worked. The queue records
  *     `attempts - 1` as retries in the RunLedger.
  */
final case class EmbeddingResult(
    vectors: IndexedSeq[IndexedSeq[Float]],
    modelVersion: String,
    tokens: Long,
    attempts: Int
)

/** A failed embedding call. It never carries request text: `reason` is a short fixed phrase chosen
  * by the port (for example "rate limited", "server error", "timeout", "dimension mismatch", "count
  * mismatch", "bad request"), never an echo of the provider's response body.
  *
  *   - [[EmbeddingFailure.Transient]]: 429, 5xx, a timeout or an I/O error, still failing after the
  *     port's own retries. The same call may succeed later.
  *   - [[EmbeddingFailure.Permanent]]: any other 4xx, or a response whose count or dimension does
  *     not match the request. Retrying the same call cannot help.
  */
sealed trait EmbeddingFailure {

  /** The HTTP status when there was a response. */
  def httpStatus: Option[Int]

  /** Attempts made before giving up (at least 1). */
  def attempts: Int
  def reason: String
  def isTransient: Boolean

  /** Tokens the provider billed for this failed call (a 2xx answer the port could not use, such as
    * a wrong dimension). 0 when nothing was billed. The queue adds it to the token cap and to
    * `EmbedCounts.unusableTokens`.
    */
  def billedTokens: Long

  /** One safe line for the RunLedger and the reject file: kind, status, attempts, reason. */
  def describe: String =
    (if (isTransient) "transient" else "permanent") + " embedding failure" +
      httpStatus.map(s => ", http " + s).getOrElse("") + ", " + attempts + " attempt(s): " +
      reason.filter(c => c >= ' ' && c != '\u007f').take(120)
}

object EmbeddingFailure {
  final case class Transient(
      httpStatus: Option[Int],
      attempts: Int,
      reason: String,
      billedTokens: Long = 0L
  ) extends EmbeddingFailure {
    def isTransient: Boolean = true
  }

  final case class Permanent(
      httpStatus: Option[Int],
      attempts: Int,
      reason: String,
      billedTokens: Long = 0L
  ) extends EmbeddingFailure {
    def isTransient: Boolean = false
  }

  /** The port refused to send the call because the token cap is reached (`billed` of `cap`). No
    * request was sent, so it is not a call and not a failure: the queue records a token-cap stop
    * and counts the batch's units as not reached. `billed` is the tokens billed so far by the port,
    * unusable answers included; the queue does not add it again.
    */
  final case class TokenCapReached(billed: Long, cap: Long) extends EmbeddingFailure {
    def httpStatus: Option[Int] = None
    def attempts: Int = 1
    def reason: String = "token cap reached: " + billed + " of " + cap + " billed tokens"
    def isTransient: Boolean = false
    def billedTokens: Long = 0L
  }
}

/** The embedding provider (phase-08 V2). `rag` implements it for Voyage (V8). It is called from up
  * to `embedding.maxConcurrency` threads at once, so an implementation must be thread-safe.
  *
  * The port does its own retries of transient errors with `storage.retry.*` (D1) and reports the
  * number of attempts, so the queue can record them. It returns a failure instead of throwing. The
  * queue still treats an exception from `embed` as a permanent failure with one attempt, and never
  * records its message.
  */
trait EmbeddingPort {
  def embed(texts: Seq[String], inputType: InputType): Either[EmbeddingFailure, EmbeddingResult]
}
