package org.scholarchain.services

import org.scholarchain.core.{RetryConfig, ScholarChainConfig}
import org.scholarchain.rag.{LlmFailure, LlmPort, LlmReply, LlmRequest}
import org.scholarchain.storage.{
  CorruptRecord,
  ItemTooLarge,
  MalformedItem,
  StorageFailure,
  VectorStore
}

import java.lang.reflect.{InvocationHandler, InvocationTargetException, Method, Proxy}
import scala.util.control.NonFatal

/** The four downstreams of the service, each with its own timeout and circuit breaker (S12). */
sealed abstract class Downstream(val wire: String)
object Downstream {
  case object Graph extends Downstream("graph")
  case object Vectors extends Downstream("vectors")
  case object Tables extends Downstream("tables")
  case object Llm extends Downstream("llm")

  val all: List[Downstream] = List(Graph, Vectors, Tables, Llm)
}

/** CLOSED: calls pass. OPEN: calls fail fast until `openMs` has passed. HALF_OPEN: `openMs` has
  * passed; one trial call is let through, and its result closes or re-opens the breaker.
  */
sealed abstract class BreakerState(val wire: String)
object BreakerState {
  case object Closed extends BreakerState("CLOSED")
  case object Open extends BreakerState("OPEN")
  case object HalfOpen extends BreakerState("HALF_OPEN")
}

/** A circuit breaker (S12): it opens after `threshold` consecutive failures and stays open for
  * `openMs`. While open, [[tryAcquire]] is false and the caller fails fast with
  * `503 DEPENDENCY_UNAVAILABLE`. Time comes from the injected [[Clock]].
  */
final class CircuitBreaker(val name: String, threshold: Int, openMs: Long, clock: Clock) {
  require(threshold >= 1, "failureThreshold must be at least 1")
  require(openMs >= 1, "openMs must be at least 1")

  private var consecutiveFailures = 0
  private var openedAtMs = -1L
  private var trialInFlight = false

  def state: BreakerState = synchronized {
    if (openedAtMs < 0) BreakerState.Closed
    else if (clock.nowMillis() - openedAtMs >= openMs) BreakerState.HalfOpen
    else BreakerState.Open
  }

  /** True when a call may go to the downstream. In HALF_OPEN exactly one caller gets the trial. */
  def tryAcquire(): Boolean = synchronized {
    if (openedAtMs < 0) true
    else if (clock.nowMillis() - openedAtMs >= openMs && !trialInFlight) {
      trialInFlight = true
      true
    } else false
  }

  def success(): Unit = synchronized {
    consecutiveFailures = 0
    openedAtMs = -1L
    trialInFlight = false
  }

  def failure(): Unit = synchronized {
    if (openedAtMs >= 0) {
      // the trial failed (or a call that started before the breaker opened failed): stay open
      openedAtMs = clock.nowMillis()
      trialInFlight = false
    } else {
      consecutiveFailures += 1
      if (consecutiveFailures >= threshold) openedAtMs = clock.nowMillis()
    }
  }
}

/** The thread-local deadline of a route (D-1). A retry starts only when the remaining time can hold
  * the wait and another full downstream call. Query jobs set no deadline, so they never retry.
  */
object Deadline {
  private val current = new ThreadLocal[java.lang.Long]()

  def within[T](atMs: Long)(body: => T): T = {
    val previous = current.get()
    current.set(java.lang.Long.valueOf(atMs))
    try body
    finally if (previous == null) current.remove() else current.set(previous)
  }

  /** Milliseconds left, or `None` when the thread has no deadline. */
  def remainingMs(clock: Clock): Option[Long] =
    Option(current.get()).map(_.longValue() - clock.nowMillis())
}

object Backoff {

  /** The wait before retry number `attempt` (1 for the first retry): jittered between `baseMs` and
    * `min(maxMs, baseMs * 2^(attempt-1))`. `random` is in [0, 1).
    */
  def delayMs(attempt: Int, baseMs: Long, maxMs: Long, random: Double): Long = {
    val shift = math.min(math.max(attempt - 1, 0), 20)
    val upper = math.min(maxMs, baseMs * (1L << shift))
    val top = math.max(upper, baseMs)
    baseMs + math.floor(random * (top - baseMs)).toLong
  }
}

/** One downstream's guard: its breaker, its retry policy and its single-call timeout. */
final class DownstreamGuard(
    val downstream: Downstream,
    val breaker: CircuitBreaker,
    retry: RetryConfig,
    callTimeoutMs: Long,
    clock: Clock,
    sleep: Long => Unit,
    random: () => Double
) {

  /** A failure that counts against the breaker. Data-shape errors do not: the downstream answered.
    */
  private def countsAsFailure(t: Throwable): Boolean = t match {
    case _: MalformedItem | _: CorruptRecord | _: ItemTooLarge | _: IllegalArgumentException =>
      false
    case _ => true
  }

  /** Runs `body` through the breaker. With `idempotentRead`, a transient failure
    * ([[StorageFailure.isTransient]], which is never true for a graph timeout) is retried up to
    * `retry.maxAttempts` attempts in total, with jittered backoff, and only while the route's
    * deadline can hold the wait and one more full downstream call.
    */
  def call[T](idempotentRead: Boolean)(body: => T): T =
    attempt(idempotentRead, writeOnce = false, 1, () => body)

  /** Runs a write-once put (the audit record, the evidence items) through the breaker. A transient
    * failure is retried up to `retry.maxAttempts` attempts in total, with jittered backoff. It does
    * not need a route deadline, because it runs inside a query job. The repeat is safe: a duplicate
    * that already landed reads as `Unchanged`. No other write uses this (N7, G4).
    */
  def callWriteOnce[T](body: => T): T =
    attempt(idempotentRead = false, writeOnce = true, 1, () => body)

  @scala.annotation.tailrec
  private def attempt[T](idempotentRead: Boolean, writeOnce: Boolean, n: Int, body: () => T): T = {
    if (!breaker.tryAcquire()) throw new DependencyUnavailable(downstream.wire)
    val outcome: Either[Throwable, T] =
      try {
        val r = body()
        breaker.success()
        Right(r)
      } catch {
        case NonFatal(t) =>
          if (countsAsFailure(t)) breaker.failure() else breaker.success()
          Left(t)
        case t: Throwable =>
          // an interrupt (the route watchdog's cancel(true)) or a fatal error: the trial must be
          // released, or the breaker would refuse every later call (M3)
          breaker.failure()
          if (t.isInstanceOf[InterruptedException]) Thread.currentThread().interrupt()
          throw t
      }
    outcome match {
      case Right(r) => r
      case Left(t)  =>
        val wait = Backoff.delayMs(n, retry.baseDelayMs, retry.maxDelayMs, random())
        val fits = writeOnce || Deadline.remainingMs(clock).exists(_ >= wait + callTimeoutMs)
        if (
          (idempotentRead || writeOnce) && n < retry.maxAttempts &&
          StorageFailure.isTransient(t) && fits
        ) {
          sleep(wait)
          attempt(idempotentRead, writeOnce, n + 1, body)
        } else throw t
    }
  }
}

/** The four guards, built from the configuration. */
final class Guards(
    cfg: ScholarChainConfig,
    clock: Clock,
    sleep: Long => Unit = ms => Thread.sleep(ms),
    random: () => Double = () => java.util.concurrent.ThreadLocalRandom.current().nextDouble()
) {
  private val s = cfg.services

  private def timeoutOf(d: Downstream): Long = d match {
    case Downstream.Graph   => cfg.rag.limits.graphTimeoutMs.toLong
    case Downstream.Vectors => s.downstream.vectorsTimeoutMs.toLong
    case Downstream.Tables  => s.downstream.tablesTimeoutMs.toLong
    case Downstream.Llm     => s.downstream.llmTimeoutMs.toLong
  }

  val byName: Map[Downstream, DownstreamGuard] = Downstream.all.map { d =>
    d -> new DownstreamGuard(
      d,
      new CircuitBreaker(d.wire, s.breaker.failureThreshold, s.breaker.openMs.toLong, clock),
      s.retry,
      timeoutOf(d),
      clock,
      sleep,
      random
    )
  }.toMap

  def apply(d: Downstream): DownstreamGuard = byName(d)
  def breaker(d: Downstream): CircuitBreaker = byName(d).breaker
}

/** Wraps a port (any Scala trait) so that every call goes through a [[DownstreamGuard]]. It is a
  * JDK dynamic proxy, so a method added to the port later is guarded without a change here. Methods
  * in `reads` are idempotent reads and may be retried; methods in `writeOnce` are write-once puts
  * and are retried in a job (N7); every other method is breaker-only.
  */
object GuardedPorts {

  def wrap[T](
      iface: Class[T],
      target: T,
      guard: DownstreamGuard,
      reads: String => Boolean,
      writeOnce: String => Boolean = _ => false
  ): T = {
    val handler = new InvocationHandler {
      def invoke(proxy: Object, m: Method, args: Array[Object]): Object =
        m.getName match {
          case "toString" if m.getParameterCount == 0 => "Guarded(" + guard.downstream.wire + ")"
          case "hashCode" if m.getParameterCount == 0 =>
            Integer.valueOf(System.identityHashCode(proxy))
          case "equals" if m.getParameterCount == 1 =>
            java.lang.Boolean.valueOf(proxy eq args(0))
          case name =>
            val a: Array[Object] = if (args == null) Array.empty[Object] else args
            def invoke0(): Object =
              try m.invoke(target, a*)
              catch { case e: InvocationTargetException => throw e.getCause }
            if (writeOnce(name)) guard.callWriteOnce(invoke0())
            else guard.call(reads(name))(invoke0())
        }
    }
    Proxy
      .newProxyInstance(iface.getClassLoader, Array[Class[?]](iface), handler)
      .asInstanceOf[T]
  }

  /** The vector store of the semantic stage: both of its read methods are idempotent. */
  def vectors(store: VectorStore, guard: DownstreamGuard): VectorStore =
    wrap(classOf[VectorStore], store, guard, n => n == "query" || n == "getMetadata")
}

/** The model port behind the `llm` breaker. A call that returns a failure counts as a failure; a
  * reply closes the breaker. Never retried here: the SDK policy already retries 429 and 5xx (S12).
  * While the breaker is open the call throws [[DependencyUnavailable]], so the job fails with
  * `DEPENDENCY_UNAVAILABLE`, not with a model-failure abstention.
  */
final class GuardedLlm(inner: LlmPort, guard: DownstreamGuard) extends LlmPort {
  def complete(request: LlmRequest): Either[LlmFailure, LlmReply] = {
    if (!guard.breaker.tryAcquire()) throw new DependencyUnavailable(guard.downstream.wire)
    val result =
      try inner.complete(request)
      catch {
        case t: Throwable =>
          guard.breaker.failure() // also an interrupt or a fatal error: release the trial (M3)
          if (t.isInstanceOf[InterruptedException]) Thread.currentThread().interrupt()
          throw t
      }
    result match {
      case Right(_) => guard.breaker.success()
      case Left(_)  => guard.breaker.failure()
    }
    result
  }
}
