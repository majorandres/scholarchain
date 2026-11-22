package org.scholarchain.storage

import org.scholarchain.storage.aws.{AwsErrors, NeptuneCypherExecutor}

/** How a failure that left a storage call should be treated by a caller that retries and breaks
  * circuits (the Phase 10 service, S12). It adds no second classification: it is the one the AWS
  * adapters already retry on ([[AwsErrors.isTransient]]), read through the cause chain, plus the
  * typed storage errors, which are never transient.
  *
  * The adapters retry transient errors themselves with `storage.retry.*`; a [[RetriesExhausted]] is
  * therefore a transient failure that already used that budget. The service decides whether its own
  * retry fits its deadline (D-1).
  */
object StorageFailure {
  private val MaxDepth = 8

  /** `t` and its causes, outermost first, at most `MaxDepth`, without following a cycle. */
  private def chain(t: Throwable): List[Throwable] = {
    val seen = new java.util.IdentityHashMap[Throwable, java.lang.Boolean]()
    var out = List.empty[Throwable]
    var c = t
    var depth = 0
    while (c != null && depth < MaxDepth && !seen.containsKey(c)) {
      seen.put(c, java.lang.Boolean.TRUE)
      out = c :: out
      c = c.getCause
      depth += 1
    }
    out.reverse
  }

  /** True for throttling, 5xx, service-side timeouts, SDK call timeouts and IO errors, which a
    * repeat of an idempotent read can cure. False for everything else, in particular:
    *   - [[GraphTimeout]], anywhere in the cause chain (P5: a graph query that ran out of its
    *     budget is not repeated);
    *   - [[MalformedItem]], [[CorruptRecord]], [[ItemTooLarge]] and conditional-write outcomes;
    *   - access, validation and not-found errors.
    */
  def isTransient(t: Throwable): Boolean = {
    val c = chain(t)
    !c.exists(_.isInstanceOf[GraphTimeout]) && c.exists(AwsErrors.isTransient)
  }

  /** True for a [[GraphTimeout]], an SDK call or attempt timeout, or the service's own time limit
    * (a timeout is also what a per-call client timeout raises).
    */
  def isTimeout(t: Throwable): Boolean =
    chain(t).exists(e => e.isInstanceOf[GraphTimeout] || NeptuneCypherExecutor.isTimeout(e))
}
