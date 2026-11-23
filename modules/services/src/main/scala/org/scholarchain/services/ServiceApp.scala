package org.scholarchain.services

import org.scholarchain.core.{
  AuthMode,
  Ids,
  JobRecord,
  JobState,
  ScholarChainConfig,
  ServicesConfig
}
import org.scholarchain.rag.{
  PromptAssetError,
  PromptAssets,
  Readiness,
  ReadinessProblem,
  Runtime,
  RuntimeClock,
  RuntimeDeps,
  AuditPorts
}
import org.scholarchain.storage.{
  EvidenceBundles,
  GraphReader,
  IdempotencyClaims,
  QueryJobs,
  QuerySessions
}

import java.nio.file.Path
import java.util.concurrent.{ScheduledFuture, ScheduledThreadPoolExecutor, TimeUnit}
import java.util.concurrent.atomic.AtomicReference
import scala.util.control.NonFatal

/** The composition root of the services (S1, S2). It wraps the stores in guards, builds the `rag`
  * runtime over the guarded ports, and holds the route table. A route handler parses, calls one
  * application service and maps the result; it contains no retrieval, ranking, synthesis or
  * verification, which stay in `rag` and the `storage` ports.
  *
  * Startup is refused (a [[StartupRefused]], which `ServiceMain` turns into a non-zero exit) when:
  *   - `auth.mode` is `local` and `http.bindAddress` is not a loopback address (S6);
  *   - the backends are the `fixture` mode or a substitute (replayed or fake) model, and
  *     `auth.mode` is not `local` on a loopback address. This is how the key checks of `/readyz`
  *     stay on for every real provider: they are skipped only for a substitute model, and a
  *     substitute model can only run locally.
  *
  * `promptsRoot` is the `prompts` directory. `env` is the environment the key checks look at, by
  * name only: no value is read into a response or a log.
  */
final class ServiceApp(
    val cfg: ScholarChainConfig,
    backends: Backends,
    val runningGroups: Set[Group],
    env: Map[String, String],
    promptsRoot: Option[Path],
    val clock: Clock = SystemClock,
    val log: LogSink = Slf4jLogSink,
    sleep: Long => Unit = ms => Thread.sleep(ms),
    random: () => Double = () => java.util.concurrent.ThreadLocalRandom.current().nextDouble()
) {
  private val sv = cfg.services
  private val localLoopback =
    sv.auth.mode == AuthMode.LocalAuth && ServicesConfig.isLoopback(sv.http.bindAddress)

  if (sv.auth.mode == AuthMode.LocalAuth && !ServicesConfig.isLoopback(sv.http.bindAddress))
    throw new StartupRefused(
      "services.auth.mode=local needs a loopback services.http.bindAddress (127.x.y.z, ::1 or " +
        "localhost). The service will not start on a public address without gateway authentication."
    )
  if ((backends.mode == "fixture" || backends.substituteLlm) && !localLoopback)
    throw new StartupRefused(
      "the fixture store mode and a replayed or fake model are only allowed with " +
        "services.auth.mode=local on a loopback services.http.bindAddress"
    )

  val CallerHeader: String = "x-scholarchain-caller"

  val metrics: Metrics = new Metrics
  val guards: Guards = new Guards(cfg, clock, sleep, random)

  val timers: ScheduledThreadPoolExecutor = {
    val t = new ScheduledThreadPoolExecutor(1, Bulkhead.factory("sc-timers"))
    t.setRemoveOnCancelPolicy(true)
    t
  }

  val bulkheads: Map[Group, Bulkhead] = runningGroups.map { g =>
    val (threads, queue) = g match {
      case Group.Query    => (sv.query.threads, sv.query.queue)
      case Group.Evidence => (sv.evidence.threads, sv.evidence.queue)
      case Group.Graph    => (sv.graph.threads, sv.graph.queue)
    }
    g -> new Bulkhead(g.wire, threads, queue)
  }.toMap

  // ------------------------------------------------------------------------------ guarded ports

  private val tableReads = Set("get", "forQuery", "evidenceItemRecord", "evidenceItem")
  private val reader: GraphReader =
    GuardedPorts.wrap(classOf[GraphReader], backends.reader, guards(Downstream.Graph), _ => true)
  private val sessions: QuerySessions =
    GuardedPorts.wrap(
      classOf[QuerySessions],
      backends.sessions,
      guards(Downstream.Tables),
      _ == "get"
    )
  private val bundles: EvidenceBundles =
    GuardedPorts.wrap(
      classOf[EvidenceBundles],
      backends.bundles,
      guards(Downstream.Tables),
      tableReads.contains,
      n => n == "write" || n == "writeItems" // the write-once puts of a job (N7)
    )

  // ------------------------------------------------------------------------------ runtime

  private val runtimeRef = new AtomicReference[Option[Runtime]](None)

  /** The workflow, built once the prompt files load. Until then a query is not started. */
  private def runtime(): Either[ApiException, Runtime] =
    runtimeRef.get() match {
      case Some(r) => Right(r)
      case None    =>
        synchronized {
          runtimeRef.get() match {
            case Some(r) => Right(r)
            case None    =>
              val root = promptsRoot.toRight(PromptAssetError.Missing(PromptAssets.allFiles))
              root.flatMap(PromptAssets.tryLoad) match {
                case Left(_) =>
                  Left(
                    new ApiException(
                      ErrorCode.DependencyUnavailable,
                      "the prompt files are not available"
                    )
                  )
                case Right(assets) =>
                  val rt = new Runtime(
                    RuntimeDeps(
                      cfg,
                      assets,
                      new GuardedLlm(backends.llm, guards(Downstream.Llm)),
                      reader,
                      backends.semantic(
                        cfg,
                        GuardedPorts.vectors(_, guards(Downstream.Vectors))
                      ),
                      Some(AuditPorts(bundles, sessions)),
                      RuntimeClock(() => System.nanoTime(), () => clock.instant())
                    )
                  )
                  runtimeRef.set(Some(rt))
                  Right(rt)
              }
          }
        }
    }

  // ------------------------------------------------------------------------------ readiness

  private val graphChecked = new java.util.concurrent.atomic.AtomicBoolean(false)

  /** The startup check: the graph snapshot can be read. Once it passes it is not repeated. */
  private def graphProblem(): List[ReadinessProblem] =
    if (graphChecked.get()) Nil
    else {
      val ok =
        try backends.reader.snapshots().nonEmpty
        catch { case NonFatal(_) => false }
      if (ok) {
        graphChecked.set(true)
        Nil
      } else List(ReadinessProblem("GRAPH_UNAVAILABLE", Nil))
    }

  private def promptProblems(): List[ReadinessProblem] =
    promptsRoot match {
      case Some(root) => Readiness.promptProblems(root)
      case None       => List(ReadinessProblem("PROMPTS_MISSING", PromptAssets.allFiles))
    }

  /** The downstreams the running groups need. */
  private def requiredDownstreams: List[Downstream] =
    (runningGroups.toList.flatMap {
      case Group.Query    => List(Downstream.Graph, Downstream.Tables, Downstream.Llm)
      case Group.Evidence => List(Downstream.Tables)
      case Group.Graph    => List(Downstream.Graph)
    }).distinct

  /** Why the service is not ready, as reason codes with subjects (file names, variable names,
    * downstream names). Never a value and never a host path. Empty when ready.
    */
  def readiness(): List[ReadinessProblem] = {
    val query = runningGroups.contains(Group.Query)
    val prompts = if (query) promptProblems() else Nil
    val keys =
      if (query && !backends.substituteLlm) Readiness.keyProblems(cfg, env) else Nil
    val graph =
      if (query || runningGroups.contains(Group.Graph)) graphProblem() else Nil
    val open = requiredDownstreams.filter(d => guards.breaker(d).state == BreakerState.Open)
    prompts ++ keys ++ graph ++
      (if (open.isEmpty) Nil else List(ReadinessProblem("BREAKER_OPEN", open.map(_.wire))))
  }

  // ------------------------------------------------------------------------------ services

  private val queries = new QueryService(
    cfg,
    clock,
    log,
    metrics,
    QueryJobs.fromConfig(sessions, cfg),
    IdempotencyClaims.fromConfig(sessions, cfg),
    sessions,
    bundles,
    () => runtime(),
    () => readiness(),
    bulkheads
      .getOrElse(Group.Query, new Bulkhead(Group.Query.wire, sv.query.threads, sv.query.queue)),
    sleep,
    random
  )
  private val evidence = new EvidenceService(bundles)
  private val graph = new GraphService(cfg, reader)

  // ------------------------------------------------------------------------------ auth

  def authenticate(header: Option[String]): Either[ApiException, Caller] =
    sv.auth.mode match {
      case AuthMode.LocalAuth   => Right(Caller.of(Caller.Local))
      case AuthMode.GatewayAuth =>
        header
          .filter(Caller.valid)
          .map(h => Caller.of(h.trim))
          .toRight(
            new ApiException(
              ErrorCode.Unauthenticated,
              "authentication is required: the caller identity header is missing or invalid"
            )
          )
    }

  // ------------------------------------------------------------------------------ metrics

  def metricsSnapshot(): ujson.Obj =
    metrics.snapshot(
      Downstream.all.map(d => d.wire -> guards.breaker(d).state.wire),
      Group.all.flatMap(g =>
        bulkheads.get(g).map(b => (g.wire, b.threads, b.active, b.depth, b.queue))
      )
    )

  /** One structured line of the counters, for CloudWatch. */
  def metricsLine(): String =
    ujson.write(
      ujson.Obj.from(
        ("event" -> (ujson.Str("metrics"): ujson.Value)) :: metricsSnapshot().value.toList
      )
    )

  def shutdown(): Unit = {
    timers.shutdownNow()
    bulkheads.values.foreach(_.stop())
  }

  // ------------------------------------------------------------------------------ routes

  private def ids(ctx: RequestContext): List[(String, ujson.Value)] =
    List("requestId" -> ujson.Str(ctx.requestId), "traceId" -> ujson.Str(ctx.traceId))

  private val health: Handler = (req, reply) =>
    reply.json(
      200,
      ujson.Obj.from(("status" -> (ujson.Str("alive"): ujson.Value)) :: ids(req.ctx))
    )

  private val ready: Handler = (req, reply) => {
    val problems = readiness()
    if (problems.isEmpty)
      reply.json(
        200,
        ujson.Obj.from(("status" -> (ujson.Str("ready"): ujson.Value)) :: ids(req.ctx))
      )
    else
      reply.json(
        503,
        ujson.Obj.from(
          List[(String, ujson.Value)](
            "status" -> "not_ready",
            "reasons" -> ujson.Arr.from(
              problems.map(p =>
                ujson.Obj(
                  "code" -> p.code,
                  "subjects" -> ujson.Arr.from(p.subjects.map(s => ujson.Str(s): ujson.Value))
                ): ujson.Value
              )
            )
          ) ++ ids(req.ctx)
        )
      )
  }

  private val metricsRoute: Handler = (_, reply) => reply.json(200, metricsSnapshot())

  private def callerOf(req: Request): Caller =
    req.caller.getOrElse(throw new ApiException(ErrorCode.Unauthenticated, "no caller"))

  private def idempotencyKey(req: Request): Option[String] =
    req.header("Idempotency-Key").map(_.trim) match {
      case None                               => None
      case Some(k) if Ids.isIdempotencyKey(k) => Some(k)
      case Some(_)                            =>
        throw new ApiException(
          ErrorCode.InvalidRequest,
          "Idempotency-Key must be 1 to 128 characters from A-Za-z0-9._~:="
        )
    }

  private def accepted(
      reply: Reply,
      queryId: String,
      jobId: String,
      state: String,
      stage: Option[String],
      replayed: Boolean
  ): Unit =
    reply.json(
      202,
      ApiJson.jobReference(queryId, jobId, state, stage),
      List("Location" -> ApiJson.jobLink(jobId)) ++
        (if (replayed) List("Idempotent-Replayed" -> "true") else Nil)
    )

  /** The response for a job in a given state: the answer, the job's own error, or the reference. */
  private def outcome(job: JobRecord, reply: Reply, replayed: Boolean): Unit = {
    val extra = if (replayed) List("Idempotent-Replayed" -> "true") else Nil
    job.state match {
      case JobState.Succeeded =>
        reply.json(
          200,
          ApiJson.answered(
            job.queryId,
            job.jobId,
            job.result.get,
            queries.evidenceNotPersisted(job.queryId)
          ),
          extra
        )
      case JobState.Failed =>
        val e = job.error.get
        reply.fail(ErrorCode.fromWire(e.code).getOrElse(ErrorCode.Internal), e.message, extra)
      case _ => accepted(reply, job.queryId, job.jobId, job.state.wire, job.stage, replayed)
    }
  }

  private val postQuery: Handler = (req, reply) => {
    val in = QueryInput.parse(req.body, cfg)
    val key = idempotencyKey(req)
    queries.submit(in, req.ctx, callerOf(req), key) match {
      case Submission.Replayed(rec, job) =>
        job match {
          case Some(j) if j.state != JobState.Queued && j.state != JobState.Running =>
            // a finished original: its answer (200), or 202 with the reference for a failed one
            if (j.state == JobState.Succeeded) outcome(j, reply, replayed = true)
            else accepted(reply, j.queryId, j.jobId, j.state.wire, j.stage, replayed = true)
          case Some(j) =>
            accepted(reply, j.queryId, j.jobId, j.state.wire, j.stage, replayed = true)
          case None =>
            accepted(reply, rec.queryId, rec.jobId, JobState.Queued.wire, None, replayed = true)
        }
      case Submission.Started(job, done, mustQueue) =>
        if (in.mode == QueryMode.Async || mustQueue)
          accepted(reply, job.queryId, job.jobId, job.state.wire, job.stage, replayed = false)
        else {
          // synchronous: answer when the job finishes, or 202 when syncTimeoutMs passes. The job is
          // never cancelled (P5).
          val wait: ScheduledFuture[?] = timers.schedule(
            new Runnable {
              def run(): Unit =
                if (!reply.isDone)
                  accepted(
                    reply,
                    job.queryId,
                    job.jobId,
                    JobState.Running.wire,
                    None,
                    replayed = false
                  )
            },
            sv.query.syncTimeoutMs.toLong,
            TimeUnit.MILLISECONDS
          )
          reply.onDone(() => wait.cancel(false))
          done.whenComplete((finished, _) =>
            if (finished != null) outcome(finished, reply, replayed = false)
          )
        }
    }
  }

  private val getJob: Handler = (req, reply) =>
    reply.json(200, ApiJson.jobStatus(queries.job(req.params("jobId"))))

  private val getResult: Handler = (req, reply) => {
    val job = queries.job(req.params("jobId"))
    job.state match {
      case JobState.Succeeded =>
        reply.json(
          200,
          ApiJson.answered(
            job.queryId,
            job.jobId,
            job.result.get,
            queries.evidenceNotPersisted(job.queryId)
          )
        )
      case JobState.Failed =>
        val e = job.error.get
        reply.fail(ErrorCode.fromWire(e.code).getOrElse(ErrorCode.Internal), e.message)
      case _ =>
        reply.json(202, ApiJson.jobStatus(job), List("Retry-After" -> "1"))
    }
  }

  private val getExplain: Handler = (req, reply) =>
    reply.json(200, ApiJson.explain(queries.explain(req.params("queryId"))))

  private val getEvidence: Handler = (req, reply) =>
    reply.json(
      200,
      ApiJson.evidence(evidence.item(req.params("evidenceId")), sv.evidence.maxSupportChars)
    )

  private val getNode: Handler = (req, reply) =>
    reply.json(200, ApiJson.node(graph.node(req.params("nodeId"))))

  private val getNeighbors: Handler = (req, reply) => {
    val q = graph.parse(req.query)
    val (page, next) = graph.neighbors(req.params("nodeId"), q)
    reply.json(200, ApiJson.neighbors(page, q.limit, next))
  }

  val routes: List[Route] = {
    val evidenceMs = sv.evidence.timeoutMs.toLong
    val graphMs = sv.graph.timeoutMs.toLong
    List(
      Route("GET", "/healthz", None, Exec.Direct, health),
      Route("GET", "/readyz", None, Exec.Direct, ready),
      Route("GET", "/metrics", None, Exec.Direct, metricsRoute),
      Route("POST", "/v1/query", Some(Group.Query), Exec.Direct, postQuery),
      Route("GET", "/v1/jobs/{jobId}", Some(Group.Query), Exec.Front(evidenceMs), getJob),
      Route(
        "GET",
        "/v1/jobs/{jobId}/result",
        Some(Group.Query),
        Exec.Front(evidenceMs),
        getResult
      ),
      Route("GET", "/v1/explain/{queryId}", Some(Group.Query), Exec.Front(evidenceMs), getExplain),
      Route(
        "GET",
        "/v1/evidence/{evidenceId}",
        Some(Group.Evidence),
        Exec.OnGroup(evidenceMs),
        getEvidence
      ),
      Route(
        "GET",
        "/v1/graph/nodes/{nodeId}",
        Some(Group.Graph),
        Exec.OnGroup(graphMs),
        getNode
      ),
      Route(
        "GET",
        "/v1/graph/nodes/{nodeId}/neighbors",
        Some(Group.Graph),
        Exec.OnGroup(graphMs),
        getNeighbors
      )
    )
  }
}
