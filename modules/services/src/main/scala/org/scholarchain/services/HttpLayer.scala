package org.scholarchain.services

import com.sun.net.httpserver.{HttpExchange, HttpHandler, HttpServer}
import org.scholarchain.rag.NoServedRun
import org.scholarchain.storage.StorageFailure

import java.io.IOException
import java.net.{InetAddress, InetSocketAddress, URLDecoder}
import java.nio.charset.StandardCharsets
import java.util.concurrent.{
  ArrayBlockingQueue,
  Future,
  RejectedExecutionException,
  ScheduledFuture,
  ThreadFactory,
  ThreadPoolExecutor,
  TimeUnit
}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger}
import scala.util.control.NonFatal

/** One request as a handler sees it: validated headers are already read, the body is bounded. */
final case class Request(
    ctx: RequestContext,
    method: String,
    params: Map[String, String],
    query: Map[String, List[String]],
    header: String => Option[String],
    body: Array[Byte],
    caller: Option[Caller]
)

/** How a failure becomes a typed error. Messages are fixed text: never an exception message, which
  * could hold stored text or a value.
  */
object Failures {

  def api(t: Throwable): ApiException = t match {
    case a: ApiException          => a
    case d: DependencyUnavailable =>
      new ApiException(
        ErrorCode.DependencyUnavailable,
        "the " + d.downstream + " dependency is unavailable"
      )
    case _: NoServedRun =>
      new ApiException(ErrorCode.DependencyUnavailable, "the graph holds no readable run")
    case other if StorageFailure.isTimeout(other) =>
      new ApiException(ErrorCode.Timeout, "a dependency did not answer in time")
    case other if StorageFailure.isTransient(other) =>
      new ApiException(ErrorCode.DependencyUnavailable, "a dependency failed")
    case _ =>
      new ApiException(ErrorCode.Internal, "the service could not process the request")
  }
}

/** The one response of a request. The first call wins; later calls are ignored, so a watchdog
  * timeout and a late result cannot both answer. It records the metrics and writes the access line.
  */
final class Reply(
    ex: HttpExchange,
    val ctx: RequestContext,
    metrics: Metrics,
    log: LogSink,
    startNanos: Long
) {
  private val done = new AtomicBoolean(false)
  @volatile private var hooks: List[() => Unit] = Nil
  @volatile var route: String = "unrouted"
  @volatile var group: String = "ops"
  @volatile var callerPrefix: Option[String] = None

  def isDone: Boolean = done.get()

  /** Runs `f` once the response is written (or at once when it already is). */
  def onDone(f: () => Unit): Unit = {
    hooks = f :: hooks
    if (done.get()) f()
  }

  def json(status: Int, body: ujson.Value, headers: List[(String, String)] = Nil): Unit =
    if (done.compareAndSet(false, true)) write(status, body, headers)

  def fail(code: ErrorCode, message: String, headers: List[(String, String)] = Nil): Unit =
    json(code.status, ErrorBody.of(code, message, ctx.requestId, ctx.traceId), headers)

  def error(e: ApiException): Unit = fail(e.code, e.text, e.headers)

  /** An unexpected failure: the class name is logged, never the message. */
  def throwable(t: Throwable): Unit = {
    val a = Failures.api(t)
    if (a.code == ErrorCode.Internal)
      log.warn(
        ujson.write(
          ujson.Obj(
            "event" -> "unhandled",
            "requestId" -> ctx.requestId,
            "traceId" -> ctx.traceId,
            "route" -> route,
            "error" -> t.getClass.getSimpleName
          )
        )
      )
    error(a)
  }

  private def write(status: Int, body: ujson.Value, extra: List[(String, String)]): Unit = {
    val bytes = ujson.write(body).getBytes(StandardCharsets.UTF_8)
    try {
      val h = ex.getResponseHeaders
      h.set("Content-Type", "application/json; charset=utf-8")
      h.set("Cache-Control", "no-store")
      h.set(RequestIds.RequestHeader, ctx.requestId)
      h.set(RequestIds.TraceHeader, ctx.traceId)
      extra.foreach { case (k, v) => h.set(k, v) }
      ex.sendResponseHeaders(status, bytes.length.toLong)
      val os = ex.getResponseBody
      os.write(bytes)
      os.flush()
    } catch {
      case _: IOException => () // the client went away
    } finally {
      try ex.close()
      catch { case NonFatal(_) => () }
    }
    val ms = (System.nanoTime() - startNanos) / 1000000L
    metrics.request(route, group, status, ms)
    log.info(
      ujson.write(
        ujson.Obj(
          "event" -> "access",
          "requestId" -> ctx.requestId,
          "traceId" -> ctx.traceId,
          "method" -> ex.getRequestMethod,
          "route" -> route,
          "status" -> status,
          "latencyMs" -> ms.toDouble,
          "caller" -> callerPrefix.map(p => ujson.Str(p): ujson.Value).getOrElse(ujson.Null)
        )
      )
    )
    hooks.foreach { f =>
      try f()
      catch { case NonFatal(_) => () }
    }
  }
}

type Handler = (Request, Reply) => Unit

/** Where a route runs. `Direct`: on the front thread, no watchdog (it answers by itself, as the
  * synchronous query does). `Front`: on the front thread with a route timeout. `OnGroup`: on the
  * bulkhead of its group with a route timeout.
  */
sealed trait Exec
object Exec {
  case object Direct extends Exec
  final case class Front(timeoutMs: Long) extends Exec
  final case class OnGroup(timeoutMs: Long) extends Exec
}

final case class Route(
    method: String,
    template: String,
    group: Option[Group],
    exec: Exec,
    handler: Handler
) {
  val name: String = method + " " + template
  val segments: List[String] = template.split("/").toList.filter(_.nonEmpty)
}

/** Route matching on method and path pattern. `{name}` matches one non-empty path segment. */
object Router {
  sealed trait Match
  final case class Found(route: Route, params: Map[String, String]) extends Match
  final case class WrongMethod(allowed: List[String]) extends Match
  case object Missing extends Match

  private def params(route: Route, segs: List[String]): Option[Map[String, String]] =
    if (route.segments.size != segs.size) None
    else {
      val pairs = route.segments.zip(segs)
      if (
        pairs.forall { case (t, s) =>
          (t.startsWith("{") && t.endsWith("}") && s.nonEmpty) || t == s
        }
      )
        Some(pairs.collect {
          case (t, s) if t.startsWith("{") => t.drop(1).dropRight(1) -> s
        }.toMap)
      else None
    }

  def find(routes: List[Route], method: String, segs: List[String]): Match = {
    val byPath = routes.flatMap(r => params(r, segs).map(p => (r, p)))
    byPath.find(_._1.method == method) match {
      case Some((r, p)) => Found(r, p)
      case None         =>
        if (byPath.isEmpty) Missing else WrongMethod(byPath.map(_._1.method).distinct.sorted)
    }
  }

  /** The decoded path segments of a raw request path, or `None` when the path has an empty segment
    * or a bad percent escape. `%2F` stays inside one segment.
    */
  def segments(rawPath: String): Option[List[String]] =
    if (rawPath == null || !rawPath.startsWith("/")) None
    else {
      val parts = rawPath.split("/", -1).toList.drop(1)
      val trimmed = if (parts.lastOption.contains("")) parts.dropRight(1) else parts
      if (trimmed.exists(_.isEmpty)) None
      else
        try
          Some(trimmed.map(s => URLDecoder.decode(s.replace("+", "%2B"), StandardCharsets.UTF_8)))
        catch { case _: IllegalArgumentException => None }
    }

  /** The query string as name to values. A bad percent escape gives `None`. */
  def query(raw: String): Option[Map[String, List[String]]] =
    if (raw == null || raw.isEmpty) Some(Map.empty)
    else
      try {
        val pairs = raw.split("&", -1).toList.filter(_.nonEmpty).map { kv =>
          val i = kv.indexOf('=')
          val (k, v) = if (i < 0) (kv, "") else (kv.substring(0, i), kv.substring(i + 1))
          URLDecoder.decode(k, StandardCharsets.UTF_8) -> URLDecoder.decode(
            v,
            StandardCharsets.UTF_8
          )
        }
        Some(pairs.groupBy(_._1).map { case (k, vs) => k -> vs.map(_._2) })
      } catch { case _: IllegalArgumentException => None }
}

/** A bounded executor for one route group: `threads` workers and a queue of `queue` waiting tasks.
  * A full queue rejects, which the caller turns into `429 OVERLOADED`.
  */
final class Bulkhead(val name: String, val threads: Int, val queue: Int) {
  val pool: ThreadPoolExecutor = new ThreadPoolExecutor(
    threads,
    threads,
    0L,
    TimeUnit.MILLISECONDS,
    new ArrayBlockingQueue[Runnable](queue),
    Bulkhead.factory("sc-" + name),
    new ThreadPoolExecutor.AbortPolicy()
  )
  def active: Int = pool.getActiveCount
  def depth: Int = pool.getQueue.size()
  def stop(): Unit = pool.shutdownNow()
}

object Bulkhead {
  def factory(prefix: String): ThreadFactory = {
    val n = new AtomicInteger(0)
    (r: Runnable) => {
      val t = new Thread(r, prefix + "-" + n.incrementAndGet())
      t.setDaemon(true)
      t
    }
  }
}

/** The JDK HTTP server and the dispatch of a request: ids, authentication, routing, the bounded
  * body, then the route's execution. It holds no application logic.
  */
final class ApiServer(app: ServiceApp, bindAddress: String, port: Int) {

  private val cfg = app.cfg.services
  private val frontThreads =
    math.max(2, cfg.query.threads + cfg.evidence.threads + cfg.graph.threads)
  private val frontQueue = cfg.query.queue + cfg.evidence.queue + cfg.graph.queue

  // Cheap work only: it hands off at once. A full front queue runs the task on the dispatcher
  // thread, which is slower but never loses a connection.
  private val front = new ThreadPoolExecutor(
    frontThreads,
    frontThreads,
    0L,
    TimeUnit.MILLISECONDS,
    new ArrayBlockingQueue[Runnable](frontQueue),
    Bulkhead.factory("sc-front"),
    new ThreadPoolExecutor.CallerRunsPolicy()
  )
  private val timers = app.timers

  private var server: HttpServer = _

  /** The port the server listens on (after [[start]]). */
  def boundPort: Int = server.getAddress.getPort

  def start(): ApiServer = {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getByName(bindAddress), port), 0)
    server.createContext(
      "/",
      new HttpHandler {
        def handle(ex: HttpExchange): Unit = dispatch(ex)
      }
    )
    server.setExecutor(front)
    server.start()
    val every = cfg.metrics.logIntervalMs.toLong
    val logMetrics: Runnable = () => {
      try app.log.info(app.metricsLine())
      catch { case NonFatal(_) => () }
    }
    timers.scheduleAtFixedRate(logMetrics, every, every, TimeUnit.MILLISECONDS)
    this
  }

  def stop(): Unit = {
    if (server != null) server.stop(0)
    app.shutdown()
    front.shutdownNow()
  }

  // ------------------------------------------------------------------------------ dispatch

  private def dispatch(ex: HttpExchange): Unit = {
    val start = System.nanoTime()
    val hs = ex.getRequestHeaders
    def header(n: String): Option[String] = Option(hs.getFirst(n))
    val ctx = RequestContext(
      RequestIds.requestId(header(RequestIds.RequestHeader)),
      RequestIds.traceId(header("X-Amzn-Trace-Id"), header("traceparent"))
    )
    val reply = new Reply(ex, ctx, app.metrics, app.log, start)
    try route(ex, header, ctx, reply)
    catch {
      case NonFatal(t) => reply.throwable(t)
      case e: Error    =>
        reply.fail(ErrorCode.Internal, "the service could not process the request")
        throw e
    }
  }

  private def route(
      ex: HttpExchange,
      header: String => Option[String],
      ctx: RequestContext,
      reply: Reply
  ): Unit = {
    val method = ex.getRequestMethod.toUpperCase(java.util.Locale.ROOT)
    val raw = ex.getRequestURI.getRawPath
    val segs = Router.segments(raw)
    val isApi = segs.exists(_.headOption.contains("v1"))

    // authentication first: no caller learns which routes exist
    val caller: Option[Caller] =
      if (isApi)
        app.authenticate(header(app.CallerHeader)) match {
          case Left(e)  => reply.error(e); return
          case Right(c) => Some(c)
        }
      else None
    reply.callerPrefix = caller.map(_.logPrefix)

    val matched = segs.map(s => Router.find(app.routes, method, s)).getOrElse(Router.Missing)
    matched match {
      case Router.Missing =>
        reply.fail(ErrorCode.NotFound, "no such route")
      case Router.WrongMethod(allowed) =>
        reply.fail(
          ErrorCode.MethodNotAllowed,
          "this route does not allow " + method,
          List("Allow" -> allowed.mkString(", "))
        )
      case Router.Found(r, params) =>
        reply.route = r.name
        reply.group = r.group.map(_.wire).getOrElse("ops")
        if (r.group.exists(g => !app.runningGroups.contains(g)))
          reply.fail(ErrorCode.NotFound, "this route group is not running here")
        else {
          val query = Router.query(ex.getRequestURI.getRawQuery)
          query match {
            case None    => reply.fail(ErrorCode.InvalidRequest, "the query string is malformed")
            case Some(q) =>
              val body = if (method == "POST") readBody(ex) else Array.empty[Byte]
              execute(r, Request(ctx, method, params, q, header, body, caller), reply)
          }
        }
    }
  }

  /** The body, at most `maxBodyBytes`. A declared length over the limit is refused before any byte
    * is read; an undeclared (chunked) body is read up to the limit plus one byte, never more.
    */
  private def readBody(ex: HttpExchange): Array[Byte] = {
    val max = cfg.http.maxBodyBytes
    val declared =
      Option(ex.getRequestHeaders.getFirst("Content-Length")).flatMap(_.trim.toLongOption)
    if (declared.exists(_ > max)) throw tooLarge(max)
    val bytes = ex.getRequestBody.readNBytes(max + 1)
    if (bytes.length > max) throw tooLarge(max)
    bytes
  }

  private def tooLarge(max: Int): ApiException =
    new ApiException(ErrorCode.PayloadTooLarge, "the request body is larger than " + max + " bytes")

  private def runHandler(route: Route, req: Request, reply: Reply): Unit =
    try route.handler(req, reply)
    catch { case NonFatal(t) => reply.throwable(t) }

  private def watch(reply: Reply, timeoutMs: Long, task: Option[Future[?]]): Unit = {
    val timer: ScheduledFuture[?] = timers.schedule(
      new Runnable {
        def run(): Unit =
          if (!reply.isDone) {
            reply.fail(ErrorCode.Timeout, "the route did not finish within " + timeoutMs + " ms")
            task.foreach(_.cancel(true))
          }
      },
      timeoutMs,
      TimeUnit.MILLISECONDS
    )
    reply.onDone(() => timer.cancel(false))
  }

  private def execute(route: Route, req: Request, reply: Reply): Unit =
    route.exec match {
      case Exec.Direct =>
        runHandler(route, req, reply)
      case Exec.Front(timeoutMs) =>
        watch(reply, timeoutMs, None)
        Deadline.within(app.clock.nowMillis() + timeoutMs)(runHandler(route, req, reply))
      case Exec.OnGroup(timeoutMs) =>
        val bulkhead = app.bulkheads(route.group.get)
        val task = new Runnable {
          def run(): Unit =
            Deadline.within(app.clock.nowMillis() + timeoutMs)(runHandler(route, req, reply))
        }
        try {
          val future = bulkhead.pool.submit(task)
          watch(reply, timeoutMs, Some(future))
        } catch {
          case _: RejectedExecutionException =>
            reply.fail(ErrorCode.Overloaded, "the " + bulkhead.name + " group is at capacity")
        }
    }
}
