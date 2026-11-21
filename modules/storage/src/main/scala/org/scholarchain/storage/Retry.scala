package org.scholarchain.storage

import org.scholarchain.core.RetryConfig

import java.util.concurrent.ThreadLocalRandom
import scala.util.control.NonFatal

/** Injectable sleep, so retry tests do not sleep. */
trait Sleeper {
  def sleep(millis: Long): Unit
}

object Sleeper {
  val Real: Sleeper = new Sleeper {
    def sleep(millis: Long): Unit = Thread.sleep(millis)
  }
}

/** The transient failure budget ran out. `cause` is the last transient error. */
final class RetriesExhausted(val attempts: Int, cause: Throwable)
    extends RuntimeException(
      "gave up after " + attempts + " attempts: " + cause.getClass.getSimpleName + ": " +
        cause.getMessage,
      cause
    )

/** A request or item that is not valid for the store. It is never retried. */
final class MalformedItem(message: String) extends IllegalArgumentException(message)

/** Retry policy (storage.retry.*): exponential backoff with "equal jitter". The ceiling of the
  * delay after failed attempt n (1-based) is `min(maxDelayMs, baseDelayMs * 2^(n-1))`. The actual
  * delay is half the ceiling plus a random part up to the other half. At most `maxAttempts`
  * attempts are made in total. Only errors for which `isTransient` returns true are retried. Every
  * other error propagates at once.
  *
  * @param jitter
  *   returns a value in `[0, bound)`. Injected so tests are deterministic.
  */
final class RetryPolicy(
    val maxAttempts: Int,
    val baseDelayMs: Long,
    val maxDelayMs: Long,
    sleeper: Sleeper,
    jitter: Long => Long
) {
  require(maxAttempts >= 1, "maxAttempts must be at least 1")
  require(baseDelayMs >= 1, "baseDelayMs must be at least 1")
  require(maxDelayMs >= baseDelayMs, "maxDelayMs must be at least baseDelayMs")

  /** Upper bound of the delay after failed attempt `attempt` (1-based). */
  def ceilingMs(attempt: Int): Long = {
    val shift = math.min(attempt - 1, 30)
    val raw = baseDelayMs.toDouble * math.pow(2.0, shift.toDouble)
    if (raw >= maxDelayMs.toDouble) maxDelayMs else raw.toLong
  }

  def delayMs(attempt: Int): Long = {
    val c = ceilingMs(attempt)
    val half = c / 2
    half + jitter(c - half + 1)
  }

  /** Waits before the next attempt. Used by callers that drive their own loop (BatchWriteItem). */
  def backoff(attempt: Int): Unit = sleeper.sleep(delayMs(attempt))

  def run[A](isTransient: Throwable => Boolean)(op: => A): A = {
    var attempt = 1
    var result: Option[A] = None
    while (result.isEmpty) {
      try result = Some(op)
      catch {
        case NonFatal(t) if isTransient(t) =>
          if (attempt >= maxAttempts) throw new RetriesExhausted(attempt, t)
          backoff(attempt)
          attempt += 1
      }
    }
    result.get
  }
}

object RetryPolicy {
  private val randomJitter: Long => Long = bound => ThreadLocalRandom.current().nextLong(bound)

  def apply(
      cfg: RetryConfig,
      sleeper: Sleeper = Sleeper.Real,
      jitter: Long => Long = randomJitter
  ): RetryPolicy =
    new RetryPolicy(cfg.maxAttempts, cfg.baseDelayMs, cfg.maxDelayMs, sleeper, jitter)
}
