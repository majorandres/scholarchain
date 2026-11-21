package org.scholarchain.storage

import org.scholarchain.core.{Hashing, ScholarChainConfig}
import org.scholarchain.storage.fake.{Csv, UriFileSource}

import java.io.{BufferedReader, InputStreamReader}
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.zip.GZIPInputStream
import scala.collection.mutable.ListBuffer
import scala.util.control.NonFatal

/** Everything a load needs, so the same code runs over the file-backed fakes (`--fake`) and over
  * the AWS adapters.
  */
final case class LoadEnv(
    cfg: ScholarChainConfig,
    objects: ObjectStore,
    files: UriFileSource,
    ports: DynamoPorts,
    graphLoader: GraphLoader,
    graphReader: GraphReader,
    sleeper: Sleeper,
    clock: () => Instant
)

/** The ledger stage names of one load (phase-07 L7, L11). A `--reload` uses `#attemptN` suffixes
  * ([[LedgerStages.attempt]]).
  */
object LoadStages {
  val S3Evidence = "load#s3#evidence"
  val Artifacts = "load#dynamodb#artifacts"
  val EntityLinks = "load#dynamodb#entity-links"
  val NeptuneVertices = "load#neptune#vertices"
  val NeptuneEdges = "load#neptune#edges"
  val NeptuneVerify = "load#neptune#verify"
  val Run = "load#run"
  val Stores: Set[String] = Set("s3", "dynamodb", "neptune")
}

final case class LoadOptions(
    manifest: String,
    stores: Set[String],
    reload: Boolean,
    er: Option[String],
    sample: Int,
    seed: Option[Long]
)

/** How one stage ended. `Skipped` means the RunLedger already has it SUCCEEDED and nothing was
  * written (a second load of the same run).
  */
sealed trait StageStatus
object StageStatus {
  case object Loaded extends StageStatus
  case object Skipped extends StageStatus
  case object Failed extends StageStatus
  case object Refused extends StageStatus
}

final case class StageResult(
    stage: String,
    status: StageStatus,
    counts: Map[String, Long],
    message: Option[String]
)

final case class LoadOutcome(stages: List[StageResult]) {
  def ok: Boolean =
    stages.forall(s => s.status == StageStatus.Loaded || s.status == StageStatus.Skipped)
  def exitCode: Int = if (ok) 0 else 1
  def written: Long =
    stages.filter(_.status == StageStatus.Loaded).flatMap(_.counts.get("written")).sum
}

/** The loaders of phase 7, in the order of L11: (1) S3 evidence objects, (2) ArtifactRegistry and
  * EntityLinkCache, (3) Neptune vertices then edges, (4) verification, (5) RunLedger. Every write
  * is idempotent or refuses. A second load of the same run is a no-op unless `reload`.
  */
final class LoadService(
    env: LoadEnv,
    out: String => Unit,
    /** One ID per `LoadMain` run. Every ledger stage this run creates carries it
      * ([[LedgerStart.OwnerAttr]]), so a retried `start` that finds its own record is told apart
      * from a stage that another loader created.
      */
    val loadMainId: String = java.util.UUID.randomUUID().toString
) {
  // lazy: `plan` has no stores and never touches the ledger
  private lazy val ledger = env.ports.runLedger
  private val ExportRoot = "export/"
  private val loadCfg = env.cfg.storage.load

  /** `storage.prefixes.graph` and `storage.prefixes.reports` as one segment each (one place for the
    * trailing `/`).
    */
  private lazy val graphPrefix = ObjectKeys.purposeSegment(env.cfg.storage.prefixes.graph)
  private lazy val reportsPrefix = ObjectKeys.purposeSegment(env.cfg.storage.prefixes.reports)

  /** The manifest, the run root URI (the manifest's directory) and the sha256 of the manifest. */
  def readManifest(manifestUri: String): (LoadManifest, String, String) = {
    val uri = UriFileSource.normalize(manifestUri)
    val text = env.files.readText(uri)
    (
      LoadManifest.parse(text),
      UriFileSource.parent(uri),
      Hashing.sha256Hex(text.getBytes(StandardCharsets.UTF_8))
    )
  }

  // ------------------------------------------------------------------------------------ plan

  /** Validates (schemaVersion, then every file's rows, bytes and sha256) and prints what each store
    * would get. Writes nothing and does not open any store.
    */
  def plan(manifestUri: String, er: Option[String]): Boolean = {
    val (m, root, _) = readManifest(manifestUri)
    out(
      "manifest ok: run " + m.runId + ", export " + m.exportVersion + ", graph " + m.graphVersion +
        ", metric " + m.metricVersion + ", snapshot " + m.datasetSnapshot
    )
    val check = LoadManifestCheck.check(m, env.files, root)
    out(
      "files checked: " + check.checked + " of " + m.allFiles.size + ", problems " + check.problems.size
    )
    check.problems.take(20).foreach(p => out("  PROBLEM " + p))
    val graphBucket = env.cfg.storage.buckets.graph
    val evBytes = m.s3.map(_.bytes).sum
    out(
      "store s3: " + m.s3.size + " evidence objects (" + evBytes + " bytes) to " + graphBucket +
        " under " + ObjectKeys.runKey(
          graphPrefix,
          m.runId,
          "export/evidence/coauthor"
        ) + "/..., plus " +
        ObjectKeys.runKey(graphPrefix, m.runId, ObjectRunManifest.LoaderFileName) +
        "; semantic text objects are Phase 8"
    )
    out("store dynamodb:")
    out(
      "  ArtifactRegistry: " + (m.allFiles.size + 1) + " items (artifact_id = relative path, version = run ID, " +
        m.allFiles.size + " files and " + LoadManifest.FileName + ")"
    )
    val (erDir, erProblem) = resolveEr(root, er)
    val erInfo = erDir.map(d => assignmentSummary(d))
    erInfo match {
      case Some(Right((n, erRun))) =>
        val snap = snapshotErRunId(m, root)
        out(
          "  EntityLinkCache: " + n + " items from " + erDir.get + ", ER run " + erRun +
            (if (snap.contains(erRun)) " (equals DatasetSnapshot.erRunId)"
             else " (PROBLEM: DatasetSnapshot.erRunId is " + snap.getOrElse("missing") + ")")
        )
      case Some(Left(msg)) => out("  EntityLinkCache: PROBLEM " + msg)
      case None            =>
        out("  EntityLinkCache: not planned (" + erProblem.getOrElse("no ER directory") + ")")
    }
    out(
      "  RunLedger: one record per stage: " + List(
        LoadStages.S3Evidence,
        LoadStages.Artifacts,
        LoadStages.EntityLinks,
        LoadStages.NeptuneVertices,
        LoadStages.NeptuneEdges,
        LoadStages.NeptuneVerify
      ).mkString(", ")
    )
    out(
      "store neptune: vertices job then edges job, format=csv, updateSingleCardinalityProperties=TRUE, " +
        "failOnError=TRUE, queueRequest=TRUE, parallelism=" + env.cfg.storage.neptune.loaderParallelism +
        ", wait at most " + env.cfg.storage.neptune.loadTimeoutSeconds + " s"
    )
    out("  source " + UriFileSource.child(root, "export/neptune/vertices/"))
    perLabel(m.vertexFiles).foreach { case (l, (rows, files)) =>
      out("    vertex " + l + ": " + rows + " rows in " + files + " file(s)")
    }
    out("  source " + UriFileSource.child(root, "export/neptune/edges/"))
    perLabel(m.edgeFiles).foreach { case (l, (rows, files)) =>
      out("    edge " + l + ": " + rows + " rows in " + files + " file(s)")
    }
    out(
      "  verification: counts by label equal the manifest, then a seeded sample of COAUTHORED_WITH edges is traced to AUTHORED edges"
    )
    out(
      "  not exported (Phase 8): " + (if (m.notExported.isEmpty) "none"
                                      else m.notExported.mkString(", "))
    )
    out(
      "store s3 vectors: not loaded in Phase 7. Semantic units for Phase 8: " +
        m.semanticUnits.map(u => u.label + "=" + u.rows).mkString(", ")
    )
    check.ok && erInfo.forall(_.isRight)
  }

  private def perLabel(es: List[ManifestEntry]): List[(String, (Long, Int))] =
    es.groupBy(_.label).toList.sortBy(_._1).map { case (l, xs) =>
      l -> ((xs.map(_.rows).sum, xs.size))
    }

  // ------------------------------------------------------------------------------------ load

  def load(opts: LoadOptions): LoadOutcome = {
    val unknown = opts.stores -- LoadStages.Stores
    if (unknown.nonEmpty)
      throw new MalformedItem(
        "unknown store(s) " + unknown.toList.sorted.mkString(", ") + ". Phase 7 loads " +
          LoadStages.Stores.toList.sorted.mkString(", ") + " (vectors load in Phase 8)"
      )
    val (m, root, manifestSha) = readManifest(opts.manifest)
    val check = LoadManifestCheck.check(m, env.files, root)
    out("manifest ok: run " + m.runId + "; " + check.checked + " files checked")
    if (!check.ok) {
      check.problems.take(20).foreach(p => out("  PROBLEM " + p))
      return LoadOutcome(
        List(
          StageResult(
            "manifest",
            StageStatus.Refused,
            Map.empty,
            Some(s"${check.problems.size} files differ from the manifest")
          )
        )
      )
    }
    val results = ListBuffer.empty[StageResult]
    def stop: Boolean =
      results.exists(r => r.status == StageStatus.Failed || r.status == StageStatus.Refused)
    def add(r: StageResult): Unit = { results += r; out(describe(r)) }

    if (opts.stores.contains("s3") && !stop) add(s3Evidence(m, root, opts.reload))
    if (opts.stores.contains("dynamodb") && !stop) {
      add(artifacts(m, root, manifestSha, opts.reload))
      if (!stop) add(entityLinks(m, root, opts.er, opts.reload))
    }
    if (opts.stores.contains("neptune") && !stop) neptune(m, root, opts).foreach(add)

    val ran = results.count(_.status == StageStatus.Loaded)
    val skipped = results.count(_.status == StageStatus.Skipped)
    val failed =
      results.count(r => r.status == StageStatus.Failed || r.status == StageStatus.Refused)
    if (ran + failed > 0) {
      // (5) the run record: one line for the whole invocation
      val stage = nextStage(m.runId, LoadStages.Run, reload = true)
      val problem = record(
        m.runId,
        stage,
        Map("stores" -> opts.stores.toList.sorted.mkString(","), "reload" -> opts.reload.toString),
        if (failed == 0) RunStatus.Succeeded else RunStatus.Failed,
        Map(
          "stagesLoaded" -> ran.toLong,
          "stagesSkipped" -> skipped.toLong,
          "stagesFailed" -> failed.toLong
        ),
        if (failed == 0) None
        else
          Some(
            results
              .filter(r => r.status == StageStatus.Failed || r.status == StageStatus.Refused)
              .map(r => r.stage + ": " + r.message.getOrElse(""))
              .mkString("; ")
              .take(1000)
          )
      )
      problem.foreach(p => add(StageResult(stage, StageStatus.Failed, Map.empty, Some(p))))
    }
    LoadOutcome(results.toList)
  }

  /** A ledger record written in one step (start, then finish), for the run record and the guard.
    * `Some(problem)` when the start was refused or the finish did not move a RUNNING record.
    */
  private def record(
      runId: String,
      stage: String,
      attrs: Map[String, String],
      status: RunStatus,
      counts: Map[String, Long],
      error: Option[String]
  ): Option[String] =
    LedgerStart.refusal(
      ledger.start(runId, stage, attrs + (LedgerStart.OwnerAttr -> loadMainId)),
      stage,
      Some(loadMainId)
    ) match {
      case Some(reason) => Some(reason)
      case None         =>
        LedgerStart.finishProblem(ledger.finish(runId, stage, status, counts, error), stage)
    }

  private def describe(r: StageResult): String =
    r.stage + ": " + r.status.toString.toUpperCase + r.message.map(" - " + _).getOrElse("") +
      (if (r.counts.isEmpty) ""
       else " " + r.counts.toList.sortBy(_._1).map { case (k, v) => k + "=" + v }.mkString(" "))

  // ------------------------------------------------------------------------------------ stages

  private sealed trait Plan
  private case object SkipStage extends Plan
  private final case class RunStage(stage: String) extends Plan
  private final case class RefuseStage(reason: String) extends Plan

  private def attemptNumber(base: String, stage: String): Int =
    if (stage == base) 1 else stage.drop((base + "#attempt").length).toInt

  private def isAttemptOf(base: String, stage: String): Boolean = {
    val suffix = stage.drop((base + "#attempt").length)
    stage == base || (stage.startsWith(base + "#attempt") && suffix.nonEmpty &&
      suffix.length <= 9 && suffix.forall(_.isDigit))
  }

  /** Raised when the ledger holds more records for the run than one page, so the attempts could not
    * all be seen. A stage name is never reused on a partial view.
    */
  private final class LedgerPageFull(msg: String) extends IllegalStateException(msg)

  /** Every ledger record of the run that belongs to `base`. The port reads one page of
    * `storage.load.ledgerPageSize` records and has no continuation key, so a run with more records
    * than that is refused instead of being read partially (one more record is requested to tell
    * "exactly full" from "more").
    */
  private def existing(runId: String, base: String): List[LedgerRecord] = {
    val page = loadCfg.ledgerPageSize
    val all = ledger.stages(runId, page + 1)
    if (all.size > page)
      throw new LedgerPageFull(
        "the RunLedger holds more than " + page + " records for run " + runId +
          " (storage.load.ledgerPageSize); the attempts cannot all be read, so no stage name is reused"
      )
    all.filter(r => isAttemptOf(base, r.stage))
  }

  private def nextStage(runId: String, base: String, reload: Boolean): String = {
    val ex = existing(runId, base)
    if (ex.isEmpty) base
    else LedgerStages.attempt(base, ex.map(r => attemptNumber(base, r.stage)).max + 1)
  }

  /** Only the LATEST attempt decides. Skip when it SUCCEEDED. When it FAILED or is still RUNNING,
    * refuse with the `--reload` message. Never reuse a stage name.
    */
  private def resolve(runId: String, base: String, reload: Boolean): Plan =
    try {
      val ex = existing(runId, base)
      if (ex.isEmpty) RunStage(base)
      else {
        val latest = ex.maxBy(r => attemptNumber(base, r.stage))
        if (reload) RunStage(LedgerStages.attempt(base, attemptNumber(base, latest.stage) + 1))
        else if (latest.status == RunStatus.Succeeded) SkipStage
        else
          RefuseStage(
            "the latest attempt is " + latest.stage + " " + latest.status.wire +
              "; run with --reload to redo it (every write is idempotent)"
          )
      }
    } catch { case e: LedgerPageFull => RefuseStage(e.getMessage) }

  /** Creates the ledger stage, runs `body`, records the end. An exception becomes a FAILED stage.
    * The stage goes on only when this process started it ([[LedgerStart.refusal]]), and a finish
    * that did not move a RUNNING record makes the stage FAILED, never LOADED.
    */
  private def runStage(runId: String, base: String, reload: Boolean, attrs: Map[String, String])(
      body: String => (Map[String, Long], Option[String])
  ): StageResult =
    resolve(runId, base, reload) match {
      case SkipStage =>
        StageResult(
          base,
          StageStatus.Skipped,
          Map.empty,
          Some("already SUCCEEDED in the RunLedger")
        )
      case RefuseStage(reason) => StageResult(base, StageStatus.Refused, Map.empty, Some(reason))
      case RunStage(stage)     =>
        LedgerStart.refusal(
          ledger.start(runId, stage, attrs + (LedgerStart.OwnerAttr -> loadMainId)),
          stage,
          Some(loadMainId)
        ) match {
          case Some(reason) => StageResult(stage, StageStatus.Refused, Map.empty, Some(reason))
          case None         =>
            def finish(status: RunStatus, counts: Map[String, Long], err: Option[String]) =
              LedgerStart.finishProblem(
                ledger.finish(runId, stage, status, counts, err.map(_.take(1000))),
                stage
              )
            try {
              val (counts, problem) = body(stage)
              problem match {
                case None =>
                  finish(RunStatus.Succeeded, counts, None) match {
                    case None    => StageResult(stage, StageStatus.Loaded, counts, None)
                    case Some(p) => StageResult(stage, StageStatus.Failed, counts, Some(p))
                  }
                case Some(p) =>
                  val extra = finish(RunStatus.Failed, counts, Some(p))
                  StageResult(
                    stage,
                    StageStatus.Failed,
                    counts,
                    Some(p + extra.map("; " + _).getOrElse(""))
                  )
              }
            } catch {
              case NonFatal(e) =>
                val msg = e.getClass.getSimpleName + ": " + e.getMessage
                val extra = finish(RunStatus.Failed, Map.empty, Some(msg))
                StageResult(
                  stage,
                  StageStatus.Failed,
                  Map.empty,
                  Some(msg + extra.map("; " + _).getOrElse(""))
                )
            }
        }
    }

  // ---- (1) S3 evidence objects

  private def s3Evidence(m: LoadManifest, root: String, reload: Boolean): StageResult =
    runStage(
      m.runId,
      LoadStages.S3Evidence,
      reload,
      Map("bucket" -> env.cfg.storage.buckets.graph)
    ) { _ =>
      val writer =
        new RunObjectWriter(env.objects, env.cfg.storage.buckets.graph, graphPrefix, m.runId)
      m.s3.foreach { e =>
        val in = env.files.open(UriFileSource.child(root, e.path))
        val bytes = try in.readAllBytes()
        finally in.close()
        writer.write(e.path, bytes, LoadManifest.FileName + "#" + e.path)
      }
      val counts = Map(
        "written" -> writer.written.toLong,
        "skipped" -> writer.skipped.toLong,
        "conflicts" -> writer.conflicts.size.toLong
      )
      if (writer.conflicts.nonEmpty)
        (
          counts,
          Some(
            s"${writer.conflicts.size} evidence object(s) already hold different content, for example ${writer.conflicts.head.key}; nothing was overwritten and the run manifest was not written"
          )
        )
      else {
        // the loader's own manifest, never Spark's run-manifest.json. Only Written or Skipped is
        // success: a Conflict (the key holds other content) fails the stage.
        writer.writeManifest(LoadManifest.FileName, ObjectRunManifest.LoaderFileName) match {
          case Right(_: ObjectPutResult.Written)  => (counts, None)
          case Right(_: ObjectPutResult.Skipped)  => (counts, None)
          case Right(c: ObjectPutResult.Conflict) =>
            (
              counts + ("conflicts" -> (counts("conflicts") + 1L)),
              Some(
                s"the loader run manifest ${c.key} already holds different content (sha256 ${c.existingSha256
                    .take(12)}, attempted ${c.attemptedSha256.take(12)}); nothing was overwritten"
              )
            )
          case Left(cs) => (counts, Some(s"${cs.size} conflicts"))
        }
      }
    }

  // ---- (2a) ArtifactRegistry

  private def artifacts(
      m: LoadManifest,
      root: String,
      manifestSha: String,
      reload: Boolean
  ): StageResult =
    runStage(m.runId, LoadStages.Artifacts, reload, Map("table" -> "ArtifactRegistry")) { _ =>
      val registry = env.ports.artifactRegistry
      val manifestEntry = ArtifactRecord(
        LoadManifest.FileName,
        m.runId,
        m.runId,
        manifestSha,
        UriFileSource.child(root, LoadManifest.FileName),
        env.files
          .readText(UriFileSource.child(root, LoadManifest.FileName))
          .getBytes(StandardCharsets.UTF_8)
          .length
          .toLong,
        LoadManifest.FileName
      )
      val records = manifestEntry :: m.allFiles.map(e =>
        ArtifactRecord(
          e.path,
          m.runId,
          m.runId,
          e.sha256,
          UriFileSource.child(root, e.path),
          e.bytes,
          LoadManifest.FileName + "#" + e.path
        )
      )
      var written = 0L; var unchanged = 0L; var conflicts = 0L
      val conflictMsgs = ListBuffer.empty[String]
      records.foreach { r =>
        registry.register(r) match {
          case WriteOnceResult.Written        => written += 1
          case WriteOnceResult.Unchanged      => unchanged += 1
          case WriteOnceResult.Conflict(a, b) =>
            conflicts += 1
            if (conflictMsgs.size < 3)
              conflictMsgs += (r.artifactId + " holds sha256 " + a.take(12) + ", attempted " + b
                .take(12))
        }
      }
      val counts = Map("written" -> written, "unchanged" -> unchanged, "conflicts" -> conflicts)
      (
        counts,
        if (conflicts == 0) None
        else Some(s"$conflicts artifact(s) refused: ${conflictMsgs.mkString("; ")}")
      )
    }

  // ---- (2b) EntityLinkCache

  private def resolveEr(root: String, er: Option[String]): (Option[String], Option[String]) =
    er match {
      case Some(e) => (Some(UriFileSource.normalize(e)), None)
      case None    =>
        val rm = UriFileSource.child(root, "run-manifest.json")
        if (!env.files.exists(rm))
          (None, Some("no --er given and no run-manifest.json next to the load manifest"))
        else
          try {
            val j = ujson.read(env.files.readText(rm))
            val dir = j("inputs")("erDir").str
            (Some(UriFileSource.normalize(dir.stripSuffix("/") + "/assignments/")), None)
          } catch {
            case NonFatal(e) =>
              (None, Some("run-manifest.json has no inputs.erDir: " + e.getMessage))
          }
    }

  private def assignmentFiles(dir: String): List[String] =
    env.files.list(dir).filter(u => u.endsWith(".gz") || u.endsWith(".jsonl"))

  private def lines(uri: String)(f: Iterator[String] => Unit): Unit = {
    val raw = env.files.open(uri)
    val in = if (uri.endsWith(".gz")) new GZIPInputStream(raw, 1 << 16) else raw
    val br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8), 1 << 16)
    try f(Iterator.continually(br.readLine()).takeWhile(_ != null).filter(_.nonEmpty))
    finally br.close()
  }

  /** Number of assignment lines and the ER run ID of the first one. */
  private def assignmentSummary(dir: String): Either[String, (Long, String)] = {
    val fs = assignmentFiles(dir)
    if (fs.isEmpty) Left("no assignment files (.gz or .jsonl) under " + dir)
    else
      try {
        var n = 0L
        var first: Option[String] = None
        fs.foreach(u =>
          lines(u) { it =>
            it.foreach { l =>
              if (first.isEmpty) first = Some(EntityLinkEntry.fromAssignmentLine(l).erRunId)
              n += 1
            }
          }
        )
        first.map(r => (n, r)).toRight("assignment files are empty")
      } catch { case e: MalformedItem => Left(e.getMessage) }
  }

  /** `erRunId` of the DatasetSnapshot vertex file, as Spark wrote it. */
  private def snapshotErRunId(m: LoadManifest, root: String): Option[String] =
    m.vertexFiles.find(_.label == GraphLabels.DatasetSnapshot).flatMap { e =>
      val in = env.files.open(UriFileSource.child(root, e.path))
      try {
        val r = Csv.reader(in)
        if (!r.hasNext) None
        else {
          val h = r.next().map(_.takeWhile(_ != ':')).toList
          val i = h.indexOf("erRunId")
          if (i < 0 || !r.hasNext) None else Some(r.next()(i)).filter(_.nonEmpty)
        }
      } finally in.close()
    }

  private def entityLinks(
      m: LoadManifest,
      root: String,
      er: Option[String],
      reload: Boolean
  ): StageResult =
    runStage(m.runId, LoadStages.EntityLinks, reload, Map("table" -> "EntityLinkCache")) { stage =>
      val (dirOpt, why) = resolveEr(root, er)
      val dir = dirOpt.getOrElse(throw new MalformedItem(why.getOrElse("no ER directory")))
      val (total, erRunId) =
        assignmentSummary(dir).fold(msg => throw new MalformedItem(msg), identity)
      val snap = snapshotErRunId(m, root)
      if (!snap.contains(erRunId))
        (
          Map("assignments" -> total),
          Some(
            "the assignments are ER run " + erRunId + " but the DatasetSnapshot says " + snap
              .getOrElse("(nothing)")
          )
        )
      else
        EntityLinkCacheGuard.claim(ledger, erRunId) match {
          case GuardDecision.Refused(other) =>
            (
              Map("assignments" -> total),
              Some(
                "the EntityLinkCache table holds ER run " + other + ", not " + erRunId + ". Refused. Changing it is a human action."
              )
            )
          case _ =>
            val cache = env.ports.entityLinkCache
            val cap = loadCfg.rejectListCap
            val chunkSize = loadCfg.entityLinkChunkSize
            var written = 0L; var rejected = 0L
            val rejects = ListBuffer.empty[String]
            var omitted = 0L
            var lineNo = 0L
            val chunk = ListBuffer.empty[EntityLinkEntry]
            // lists at most `storage.load.rejectListCap` rejects; the rest are counted (omitted)
            def listReject(line: ujson.Value): Unit =
              if (rejects.size < cap) rejects += ujson.write(line) else omitted += 1
            def flush(): Unit = if (chunk.nonEmpty) {
              val r = cache.putAll(chunk.toList)
              written += r.written
              r.rejected.foreach { ri =>
                rejected += 1
                listReject(
                  ujson.Obj(
                    "key" -> Items.str(ri.item, "mention_key").getOrElse("?"),
                    "reason" -> ri.reason
                  )
                )
              }
              chunk.clear()
            }
            assignmentFiles(dir).foreach(u =>
              lines(u) { it =>
                it.foreach { l =>
                  lineNo += 1
                  try {
                    val e = EntityLinkEntry.fromAssignmentLine(l)
                    if (e.erRunId != erRunId)
                      throw new MalformedItem("ER run " + e.erRunId + " differs from " + erRunId)
                    chunk += e
                    if (chunk.size >= chunkSize) flush()
                  } catch {
                    case e: MalformedItem =>
                      rejected += 1
                      listReject(ujson.Obj("line" -> lineNo.toDouble, "reason" -> e.getMessage))
                  }
                }
              }
            )
            flush()
            val listed = rejects.size.toLong
            val counts = Map(
              "assignments" -> total,
              "written" -> written,
              "rejected" -> rejected,
              "rejectsListed" -> listed,
              "rejectsOmitted" -> omitted
            )
            if (rejected == 0) {
              EntityLinkCacheGuard.complete(ledger, counts)
              (counts, None)
            } else {
              // Any reject fails the stage. The reject file is create-only (If-None-Match: *),
              // never read first (the loader role cannot list the reports bucket), and its key
              // holds the stage name, attempt included, so a reload writes its own file.
              if (omitted > 0) rejects += ("{\"truncated\":true,\"omitted\":" + omitted + "}")
              val key = ObjectKeys.runKey(
                reportsPrefix,
                m.runId,
                "rejected-entity-links-" + stage.replace('#', '-') + ".jsonl"
              )
              val uri = "s3://" + env.cfg.storage.buckets.reports + "/" + key
              val fileNote: String =
                try
                  env.objects.putIfAbsent(
                    env.cfg.storage.buckets.reports,
                    key,
                    (rejects.mkString("\n") + "\n").getBytes(StandardCharsets.UTF_8),
                    LoadManifest.FileName
                  ) match {
                    case _: ObjectPutResult.Written | _: ObjectPutResult.Skipped =>
                      s"$listed reject(s) listed in $uri" +
                        (if (omitted > 0) s", $omitted omitted (cap $cap)" else "")
                    case c: ObjectPutResult.Conflict =>
                      s"the reject file $uri already holds different content (sha256 ${c.existingSha256
                          .take(12)}); the rejects were NOT stored"
                  }
                catch {
                  case NonFatal(e) =>
                    "the reject file " + uri + " was not written: " + e.getClass.getSimpleName +
                      ": " + e.getMessage
                }
              val message = s"$rejected assignment(s) rejected. $fileNote"
              EntityLinkCacheGuard.fail(ledger, message.take(1000))
              (counts, Some(message))
            }
        }
    }

  // ---- (3) Neptune and (4) verification

  private def neptune(m: LoadManifest, root: String, opts: LoadOptions): List[StageResult] = {
    val cfg = env.cfg.storage
    val runner = new NeptuneLoadRunner(
      env.graphLoader,
      env.graphReader,
      ledger,
      env.sleeper,
      cfg.neptune.pollIntervalSeconds,
      cfg.neptune.loadTimeoutSeconds
    )
    val out = ListBuffer.empty[StageResult]

    def job(base: String, kind: GraphLoadKind, dir: String): StageResult =
      resolve(m.runId, base, opts.reload) match {
        case SkipStage =>
          StageResult(
            base,
            StageStatus.Skipped,
            Map.empty,
            Some("already SUCCEEDED in the RunLedger")
          )
        case RefuseStage(reason) => StageResult(base, StageStatus.Refused, Map.empty, Some(reason))
        case RunStage(stage)     =>
          val prefixUri = UriFileSource.child(root, dir)
          // Neptune loads every object under the prefix, so before each StartLoaderJob the
          // listing must equal the manifest's files for it, by name and size.
          strayFiles(m, root, dir, kind, prefixUri) match {
            case Some(problem) => StageResult(stage, StageStatus.Refused, Map.empty, Some(problem))
            case None          =>
              val o = runner.runJob(m.runId, stage, kind, prefixUri, Some(loadMainId))
              StageResult(
                stage,
                if (o.ok) StageStatus.Loaded else StageStatus.Failed,
                Map("totalRecords" -> o.totalRecords),
                o.message.orElse(o.loadId.map("load " + _))
              )
          }
      }

    // run guard: before anything is loaded, unless both load stages are already done
    val needsLoad = List(LoadStages.NeptuneVertices, LoadStages.NeptuneEdges).exists(b =>
      opts.reload || resolve(m.runId, b, false) != SkipStage
    )
    val guard = if (needsLoad) runner.guard(m.runId) else None
    guard match {
      case Some(reason) =>
        val stage = nextStage(m.runId, LoadStages.NeptuneVertices, reload = true)
        val extra = record(
          m.runId,
          stage,
          Map("kind" -> "guard"),
          RunStatus.Failed,
          Map.empty,
          Some(reason.take(1000))
        )
        List(
          StageResult(
            stage,
            StageStatus.Refused,
            Map.empty,
            Some(reason + extra.map("; " + _).getOrElse(""))
          )
        )
      case None =>
        val v = job(LoadStages.NeptuneVertices, GraphLoadKind.Vertices, "export/neptune/vertices/")
        out += v
        if (v.status == StageStatus.Loaded || v.status == StageStatus.Skipped) {
          val e = job(LoadStages.NeptuneEdges, GraphLoadKind.Edges, "export/neptune/edges/")
          out += e
          if (e.status == StageStatus.Loaded || e.status == StageStatus.Skipped)
            out += verify(m, root, opts)
        }
        out.toList
    }
  }

  /** `Some(problem)` when the objects under the prefix are not exactly the manifest's files of this
    * kind, by name and size. Names the extra, the missing and the differing files.
    */
  private def strayFiles(
      m: LoadManifest,
      root: String,
      dir: String,
      kind: GraphLoadKind,
      prefixUri: String
  ): Option[String] = {
    val wanted = (if (kind == GraphLoadKind.Vertices) m.vertexFiles else m.edgeFiles)
      .map(e => UriFileSource.child(root, e.path) -> e.bytes)
      .toMap
    val found = env.files.listSized(prefixUri).toMap
    val extra = (found.keySet -- wanted.keySet).toList.sorted
    val missing = (wanted.keySet -- found.keySet).toList.sorted
    val differ =
      wanted.keySet.intersect(found.keySet).toList.sorted.filter(u => wanted(u) != found(u))
    def names(us: List[String]): String =
      us.take(5).map(_.drop(prefixUri.length)).mkString(", ") +
        (if (us.size > 5) s" (and ${us.size - 5} more)" else "")
    if (extra.isEmpty && missing.isEmpty && differ.isEmpty) None
    else
      Some(
        s"the files under $dir are not the manifest's files, so no load job was started" +
          (if (extra.nonEmpty) s"; extra: ${names(extra)}" else "") +
          (if (missing.nonEmpty) s"; missing: ${names(missing)}" else "") +
          (if (differ.nonEmpty)
             "; size differs: " + differ
               .take(5)
               .map(u =>
                 u.drop(prefixUri.length) + " (" + found(u) + " bytes, manifest " + wanted(u) + ")"
               )
               .mkString(", ")
           else "")
      )
  }

  private def verify(m: LoadManifest, root: String, opts: LoadOptions): StageResult =
    runStage(
      m.runId,
      LoadStages.NeptuneVerify,
      opts.reload,
      Map("sample" -> opts.sample.toString)
    ) { _ =>
      val seed = opts.seed.getOrElse(
        java.nio.ByteBuffer
          .wrap(
            java.security.MessageDigest
              .getInstance("SHA-256")
              .digest(m.runId.getBytes(StandardCharsets.UTF_8))
          )
          .getLong
      )
      val picked = GraphVerifier.reservoir(evidenceLines(m, root), opts.sample, seed)
      val sample = picked.map { case (path, line) => EvidenceRecord.parse(line, path) }
      val report =
        GraphVerifier.verify(env.graphReader, m.labelRows, sample, m.supportingWorkIdsInline)
      out("verification: " + report.summary + " (seed " + seed + ")")
      report.failures.foreach(f => out("  FAIL " + f))
      (
        Map(
          "labelsChecked" -> report.countChecks.size.toLong,
          "edgesSampled" -> report.edgesSampled.toLong,
          "edgesChecked" -> report.edgesChecked.toLong,
          "failures" -> report.failureCount.toLong
        ),
        if (report.ok) None
        else
          Some(
            s"${report.failureCount} verification failure(s); first: ${report.failures.headOption.getOrElse("")}"
          )
      )
    }

  /** Every evidence line with the shard path it came from, in shard order, without parsing. */
  private def evidenceLines(m: LoadManifest, root: String): Iterator[(String, String)] =
    m.s3.sortBy(_.path).iterator.flatMap { e =>
      val in = env.files.open(UriFileSource.child(root, e.path))
      val br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8), 1 << 16)
      Iterator
        .continually(br.readLine())
        .takeWhile { l =>
          if (l == null) br.close()
          l != null
        }
        .filter(_.nonEmpty)
        .map(l => (e.path, l))
    }
}
