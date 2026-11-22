package org.scholarchain.services

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.{AtomicInteger, AtomicLong, LongAdder}

/** The counters behind `GET /metrics` (S13). They are per process. The snapshot holds no caller
  * identity, no configuration value and no environment value: only route templates, status codes,
  * counts, latencies, breaker states and queue sizes.
  */
final class Metrics {

  private val requests = new ConcurrentHashMap[(String, Int), LongAdder]()
  private val latency = new ConcurrentHashMap[String, Metrics.LatencyWindow]()

  private val queued = new AtomicInteger(0)
  private val running = new AtomicInteger(0)
  private val succeeded = new AtomicLong(0)
  private val failed = new AtomicLong(0)

  def request(route: String, group: String, status: Int, latencyMs: Long): Unit = {
    requests.computeIfAbsent((route, status), _ => new LongAdder()).increment()
    latency.computeIfAbsent(group, _ => new Metrics.LatencyWindow()).add(latencyMs)
  }

  private val auditFailures = new AtomicLong(0)
  private val itemFailures = new AtomicLong(0)

  /** An audit record or the evidence items of an answer that was not stored (M4). */
  def evidenceWriteFailed(part: String): Unit = {
    if (part == "audit") auditFailures.incrementAndGet() else itemFailures.incrementAndGet()
    ()
  }

  def jobQueued(): Unit = queued.incrementAndGet()
  def jobStarted(): Unit = {
    queued.decrementAndGet()
    running.incrementAndGet()
  }
  def jobFinished(ok: Boolean): Unit = {
    running.decrementAndGet()
    if (ok) succeeded.incrementAndGet() else failed.incrementAndGet()
  }

  /** `queues`: name, threads, active, queue depth, queue capacity. `breakers`: downstream, state.
    */
  def snapshot(
      breakers: List[(String, String)],
      queues: List[(String, Int, Int, Int, Int)]
  ): ujson.Obj = {
    val reqs = {
      val it = requests.entrySet().iterator()
      var rows = List.empty[(String, Int, Long)]
      while (it.hasNext) {
        val e = it.next()
        rows = (e.getKey._1, e.getKey._2, e.getValue.sum()) :: rows
      }
      rows.sortBy(r => (r._1, r._2))
    }
    val lat = {
      val it = latency.entrySet().iterator()
      var rows = List.empty[(String, ujson.Value)]
      while (it.hasNext) {
        val e = it.next()
        rows = (e.getKey, e.getValue.summary) :: rows
      }
      rows.sortBy(_._1)
    }
    ujson.Obj(
      "requests" -> ujson.Arr.from(
        reqs.map { case (route, status, n) =>
          ujson.Obj("route" -> route, "status" -> status, "count" -> n.toDouble)
        }
      ),
      "latencyMs" -> ujson.Obj.from(lat),
      "jobs" -> ujson.Obj(
        "QUEUED" -> queued.get().toDouble,
        "RUNNING" -> running.get().toDouble,
        "SUCCEEDED" -> succeeded.get().toDouble,
        "FAILED" -> failed.get().toDouble
      ),
      "evidenceWriteFailures" -> ujson.Obj(
        "audit" -> auditFailures.get().toDouble,
        "items" -> itemFailures.get().toDouble
      ),
      "breakers" -> ujson.Obj.from(breakers.map { case (n, s) => n -> (s: ujson.Value) }),
      "executors" -> ujson.Obj.from(queues.map { case (n, threads, active, depth, cap) =>
        n -> (ujson.Obj(
          "threads" -> threads,
          "active" -> active,
          "queueDepth" -> depth,
          "queueCapacity" -> cap
        ): ujson.Value)
      })
    )
  }
}

object Metrics {

  /** The latency percentiles of a group are computed over its most recent samples. */
  val SampleWindow: Int = 1024

  final class LatencyWindow {
    private val samples = new Array[Long](SampleWindow)
    private var next = 0
    private var total = 0L

    def add(ms: Long): Unit = synchronized {
      samples(next) = ms
      next = (next + 1) % SampleWindow
      total += 1
    }

    /** Nearest-rank percentile of `sorted`. */
    private def pct(sorted: Array[Long], p: Double): Long =
      if (sorted.isEmpty) 0L
      else sorted(math.max(0, math.min(sorted.length - 1, math.ceil(p * sorted.length).toInt - 1)))

    def summary: ujson.Value = synchronized {
      val n = math.min(total, SampleWindow.toLong).toInt
      val sorted = samples.take(n).sorted
      ujson.Obj(
        "count" -> total.toDouble,
        "p50" -> pct(sorted, 0.50).toDouble,
        "p95" -> pct(sorted, 0.95).toDouble,
        "p99" -> pct(sorted, 0.99).toDouble,
        "max" -> (if (sorted.isEmpty) 0L else sorted.last).toDouble
      )
    }
  }
}
