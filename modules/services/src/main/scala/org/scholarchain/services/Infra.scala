package org.scholarchain.services

import org.scholarchain.core.{Hashing, Ids}
import org.slf4j.LoggerFactory

import java.time.Instant
import java.util.UUID

/** The clock of the service. Injectable, so breaker and job-staleness tests are deterministic. */
trait Clock {
  def nowMillis(): Long
  def instant(): Instant = Instant.ofEpochMilli(nowMillis())
}

object SystemClock extends Clock {
  def nowMillis(): Long = System.currentTimeMillis()
}

/** Where structured log lines go. One line is one JSON object. The default writes to slf4j (the
  * build wires logback); tests capture the lines. No line ever holds a key, a full caller identity,
  * a question or a body.
  */
trait LogSink {
  def info(line: String): Unit
  def warn(line: String): Unit
}

object Slf4jLogSink extends LogSink {
  private val log = LoggerFactory.getLogger("scholarchain.services")
  def info(line: String): Unit = log.info(line)
  def warn(line: String): Unit = log.warn(line)
}

/** The three route groups (S2). Each has its own bounded executor and timeout (a bulkhead). */
sealed abstract class Group(val wire: String)
object Group {
  case object Query extends Group("query")
  case object Evidence extends Group("evidence")
  case object Graph extends Group("graph")

  val all: List[Group] = List(Query, Evidence, Graph)

  /** `query,evidence,graph` in any order and subset. An empty list or an unknown name is an error.
    */
  def parseList(csv: String): Either[String, Set[Group]] = {
    val names = csv.split(",").toList.map(_.trim).filter(_.nonEmpty)
    if (names.isEmpty) Left("--groups is empty; use any of " + all.map(_.wire).mkString(","))
    else {
      val parsed = names.map(n => all.find(_.wire == n).toRight(n))
      parsed.collect { case Left(bad) => bad } match {
        case Nil => Right(parsed.collect { case Right(g) => g }.toSet)
        case bad =>
          Left(
            "unknown group " + bad.mkString(",") + "; use any of " + all.map(_.wire).mkString(",")
          )
      }
    }
  }
}

/** The caller identity (S6). `identity` is what API Gateway sets (or `local`). It is used for the
  * idempotency record and never printed: `toString` and the log prefix show a sha256 prefix only.
  */
final class Caller private (private val identity: String) {
  val hash: String = Hashing.callerHash(identity)
  def logPrefix: String = hash.stripPrefix("sha256:").take(Caller.PrefixChars)
  override def toString: String = "Caller(" + logPrefix + ")"
}

object Caller {

  /** Characters of the sha256 that appear in a log line. */
  val PrefixChars: Int = 8

  /** Longest identity accepted. An IAM ARN is far shorter. */
  val MaxIdentityChars: Int = 512

  val Local: String = "local"

  def of(identity: String): Caller = new Caller(identity)

  /** A usable identity: non-empty, not too long, no control character. */
  def valid(identity: String): Boolean =
    identity != null && identity.trim.nonEmpty && identity.length <= MaxIdentityChars &&
      identity.forall(c => c >= ' ' && c != '\u007f')
}

/** The identifiers of one request (S8). Both are returned as headers on every response, are in
  * every error body, and are in the job record and the access log line.
  */
final case class RequestContext(requestId: String, traceId: String)

object RequestIds {
  val RequestHeader: String = "X-Request-Id"
  val TraceHeader: String = "X-Trace-Id"

  private val AmznRoot = "^1-[0-9a-f]{8}-[0-9a-f]{24}$".r
  private val TraceParent = "^[0-9a-f]{2}-([0-9a-f]{32})-[0-9a-f]{16}-[0-9a-f]{2}$".r

  /** The caller's `X-Request-Id` when it is valid (1 to 128 characters of `A-Za-z0-9._~:=-`), else
    * a new one.
    */
  def requestId(header: Option[String]): String =
    header.map(_.trim).filter(Ids.isRequestId).getOrElse(UUID.randomUUID().toString)

  /** The trace ID: the `Root=` part of `X-Amzn-Trace-Id`, else the trace-id of the W3C
    * `traceparent`, each validated; otherwise a new 32-hex ID.
    */
  def traceId(amzn: Option[String], traceparent: Option[String]): String = {
    val fromAmzn = amzn.flatMap(
      _.split(";").toList
        .map(_.trim)
        .collectFirst { case p if p.startsWith("Root=") => p.stripPrefix("Root=") }
        .filter(r => AmznRoot.matches(r))
    )
    val fromW3c = traceparent.map(_.trim).flatMap {
      case TraceParent(id) if id != "0" * 32 => Some(id)
      case _                                 => None
    }
    fromAmzn.orElse(fromW3c).getOrElse(UUID.randomUUID().toString.replace("-", ""))
  }
}
