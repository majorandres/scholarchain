package org.scholarchain.services

/** The closed set of error codes of the API (Phase 10, S7). Each code has exactly one HTTP status
  * and one `retryable` flag, in this table and nowhere else: the README and the contract tests read
  * [[ErrorCode.table]], so the documentation cannot drift from the code.
  *
  * A code is a request or service failure. An abstention of the workflow (ambiguous researcher, no
  * valid plan, insufficient evidence, ...) is an answer and never an error (P4).
  *
  * `METHOD_NOT_ALLOWED` (405), `INVALID_REQUEST` (400, a well-formed JSON body or parameter of the
  * wrong shape) and `REQUEST_TIMEOUT` (408, retryable: the read deadline expired just after a
  * complete body) are additions to the examples of S7, which says the enum is open for them.
  */
sealed abstract class ErrorCode(val wire: String, val status: Int, val retryable: Boolean)

object ErrorCode {
  case object InvalidJson extends ErrorCode("INVALID_JSON", 400, false)
  case object InvalidRequest extends ErrorCode("INVALID_REQUEST", 400, false)
  case object Unauthenticated extends ErrorCode("UNAUTHENTICATED", 401, false)
  case object NotFound extends ErrorCode("NOT_FOUND", 404, false)
  case object MethodNotAllowed extends ErrorCode("METHOD_NOT_ALLOWED", 405, false)
  case object RequestTimeout extends ErrorCode("REQUEST_TIMEOUT", 408, true)
  case object IdempotencyKeyReused extends ErrorCode("IDEMPOTENCY_KEY_REUSED", 409, false)
  case object PayloadTooLarge extends ErrorCode("PAYLOAD_TOO_LARGE", 413, false)
  case object UnsupportedConstraint extends ErrorCode("UNSUPPORTED_CONSTRAINT", 422, false)
  case object Overloaded extends ErrorCode("OVERLOADED", 429, true)
  case object Internal extends ErrorCode("INTERNAL", 500, false)
  case object DependencyUnavailable extends ErrorCode("DEPENDENCY_UNAVAILABLE", 503, true)
  case object JobAbandoned extends ErrorCode("JOB_ABANDONED", 503, true)
  case object Timeout extends ErrorCode("TIMEOUT", 504, true)

  val all: List[ErrorCode] = List(
    InvalidJson,
    InvalidRequest,
    Unauthenticated,
    NotFound,
    MethodNotAllowed,
    RequestTimeout,
    IdempotencyKeyReused,
    PayloadTooLarge,
    UnsupportedConstraint,
    Overloaded,
    Internal,
    DependencyUnavailable,
    JobAbandoned,
    Timeout
  )

  def fromWire(s: String): Option[ErrorCode] = all.find(_.wire == s)

  /** The one mapping table: code, HTTP status, retryable. */
  def table: List[(String, Int, Boolean)] = all.map(c => (c.wire, c.status, c.retryable))
}

/** A failure that a handler or application service reports to the caller. `text` is written for the
  * caller: it never holds a stack trace, stored query text, a key or an environment value.
  * `headers` are added to the error response (for example `Allow`).
  */
final class ApiException(
    val code: ErrorCode,
    val text: String,
    val headers: List[(String, String)] = Nil
) extends RuntimeException(code.wire + ": " + text, null, false, false)

/** A breaker is open for a downstream, or the service is not ready to start the work. Mapped to
  * `503 DEPENDENCY_UNAVAILABLE`.
  */
final class DependencyUnavailable(val downstream: String)
    extends RuntimeException("dependency unavailable: " + downstream, null, false, false)

/** The typed error body of S7. Exactly these five fields. */
object ErrorBody {

  def of(code: ErrorCode, message: String, requestId: String, traceId: String): ujson.Value =
    ujson.Obj(
      "error" -> ujson.Obj(
        "code" -> code.wire,
        "message" -> message,
        "requestId" -> requestId,
        "traceId" -> traceId,
        "retryable" -> ujson.Bool(code.retryable)
      )
    )
}
