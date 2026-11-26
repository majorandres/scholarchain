package org.scholarchain.storage

import org.scholarchain.core.ScholarChainConfig
import org.scholarchain.storage.fake.UriFileSource

import java.nio.charset.StandardCharsets
import java.util.concurrent.{Callable, ExecutionException, Executors, Future, ThreadFactory}
import java.util.concurrent.atomic.{AtomicInteger, AtomicLong}
import scala.collection.mutable
import scala.collection.mutable.ListBuffer
import scala.util.control.NonFatal

/** What the renderer (rag) returns for one unit: the text to embed, the version of the template
  * that made it (`researcher-profile@1`), and the IDs of the graph vertices (Researcher, Work,
  * Topic, Institution) its facts came from, most important first. A community or a path lists its
  * member researchers.
  */
final case class RenderedUnit(text: String, templateVersion: String, supportIds: List[String])

/** Counts of the embedding run. Every input unit ends in exactly one of `written`, `skipped`,
  * `rejected`, `failedUnits` or `notReached`, so `units == written + skipped + rejected +
  * failedUnits + notReached`.
  *
  * The one rule (V-H17): a REJECT is a data problem with the unit (a bad line, a refused render, an
  * invalid vector, a reused key, a duplicate key, a text conflict). It is in `rejected` and in the
  * reject file. A FAILURE is a problem of a service or a store (an embedding call, a vector lookup,
  * a text write or a vector put that failed after its retries). The operation is counted in
  * `failures`, the units it hit are counted in `failedUnits`, and the reason is in the ledger error
  * text. A failed unit is never in `rejected` and never in the reject file. A rerun embeds it,
  * since nothing of it was stored.
  *   - rendered: units the renderer accepted.
  *   - embedded: texts that came back from the embedding service as vectors.
  *   - textsWritten, textsSkipped: text objects written to ordinary S3, or already there with the
  *     same sha256.
  *   - retries: HTTP retries reported by the embedding port (store and object retries are inside
  *     those adapters and are not visible here).
  *   - failures: operations that failed (see above): embedding calls, lookups, text writes and
  *     vector puts. One per failed operation, not per unit.
  *   - failedUnits: units that a failed operation hit.
  *   - calls: embedding calls sent to the port (the Voyage call count). A retry inside the port is
  *     not a call; it is in `retries`.
  *   - unusableTokens: tokens the provider billed for answers the queue could not use (reported by
  *     the port in [[EmbeddingFailure.billedTokens]]). They are not in `tokens`, they count toward
  *     the token cap, and the total billed is `tokens + unusableTokens`.
  */
final case class EmbedCounts(
    units: Long = 0,
    rendered: Long = 0,
    skipped: Long = 0,
    embedded: Long = 0,
    written: Long = 0,
    rejected: Long = 0,
    notReached: Long = 0,
    tokens: Long = 0,
    retries: Long = 0,
    failures: Long = 0,
    textsWritten: Long = 0,
    textsSkipped: Long = 0,
    calls: Long = 0,
    failedUnits: Long = 0,
    unusableTokens: Long = 0
) {
  def +(o: EmbedCounts): EmbedCounts = EmbedCounts(
    units + o.units,
    rendered + o.rendered,
    skipped + o.skipped,
    embedded + o.embedded,
    written + o.written,
    rejected + o.rejected,
    notReached + o.notReached,
    tokens + o.tokens,
    retries + o.retries,
    failures + o.failures,
    textsWritten + o.textsWritten,
    textsSkipped + o.textsSkipped,
    calls + o.calls,
    failedUnits + o.failedUnits,
    unusableTokens + o.unusableTokens
  )

  def accounted: Boolean = units == written + skipped + rejected + failedUnits + notReached

  /** The `c#` counts of a RunLedger record. */
  def toLedger: Map[String, Long] = Map(
    "units" -> units,
    "rendered" -> rendered,
    "skipped" -> skipped,
    "embedded" -> embedded,
    "written" -> written,
    "rejected" -> rejected,
    "notReached" -> notReached,
    "tokens" -> tokens,
    "retries" -> retries,
    "failures" -> failures,
    "textsWritten" -> textsWritten,
    "textsSkipped" -> textsSkipped,
    "calls" -> calls,
    "failedUnits" -> failedUnits,
    "unusableTokens" -> unusableTokens
  )

  def line: String = toLedger.toList.map { case (k, v) => k + "=" + v }.sorted.mkString(" ")
}

/** One embedding run.
  *   - runId: the Spark run the units belong to. It is the RunLedger `run_id`, the `runId` of every
  *     vector, and the run directory of every object. A unit that carries another `runId` is
  *     rejected.
  *   - unitsUri: a `semantic-units/` directory, or one `.jsonl` file (`file://`, a path, or
  *     `s3://`).
  *   - maxConsecutiveFailures: the run stops embedding after this many failures in a row: failed
  *     embedding calls, and vector lookups, text writes or vector puts that failed after the
  *     retries (a wrong key or a broken store would otherwise fail every batch). Units that are not
  *     embedded are counted as not reached. No default: the caller passes the configuration value
  *     `embedding.maxConsecutiveFailures` (rag's `EmbedMain` does).
  *   - writeChunkManifest: write the TextChunk and SUPPORTED_BY CSV with the run's own manifest.
  *   - maxUnits: the per-run vector budget (phase-15 L4). At most this many units are handed to the
  *     embedding port in the whole run, in input order (batches in the order they fill; units in
  *     file order inside a batch). It is checked before a request is built, so a batch is trimmed
  *     to what is left and nothing past the cap is ever sent. Units skipped as already embedded do
  *     not count (no Voyage spend); units sent but failed do count (they were billed or at risk).
  *     Units past the cap are counted as `notReached` and the run stops with reason "unit cap
  *     reached". A run stopped by the cap and nothing else is ok (exit code 0); the cap plus any
  *     other stop or failure is not. `Some(0)` makes no call at all. `None` is no cap. A negative
  *     value is refused.
  */
final case class EmbedOptions(
    runId: String,
    unitsUri: String,
    maxConsecutiveFailures: Int,
    writeChunkManifest: Boolean = true,
    maxUnits: Option[Int] = None
)

/** How an embedding run ended. `batches` is the number of input batches of up to
  * `embedding.batchSize` units of one index, counted whether the batch was skipped (nothing to
  * embed) or not. It is not the call count: see `counts.calls`. `stopReason` is the first reason
  * that stopped the embedding: the unit cap ("unit cap reached: ..."), the token cap ("token cap
  * reached: ...") or the failure limit. `furtherStops` are other reasons that came after it (at
  * most one per kind), for example a token cap crossed after the unit cap. `unitCapOnly` is true
  * when the unit cap was the only stop; such a run is `ok`. `problems` are ledger, reject-file and
  * manifest write problems, in safe text (no text of a unit, no vector key).
  */
final case class EmbedOutcome(
    runId: String,
    runStage: String,
    embeddingModel: String,
    counts: EmbedCounts,
    perIndex: Map[String, EmbedCounts],
    batches: Int,
    stopReason: Option[String],
    rejectedUri: Option[String],
    chunkSet: Option[WrittenChunkSet],
    problems: List[String],
    maxUnits: Option[Int] = None,
    unitCapOnly: Boolean = false,
    furtherStops: List[String] = Nil
) {

  /** A run stopped only by the unit cap is ok (exit 0): the cap is a designed budget, and the units
    * past it are `counts.notReached` with `stopReason` "unit cap reached ...". Any other stop, a
    * failure, a problem or an accounting mismatch is not ok.
    */
  def ok: Boolean =
    (stopReason.isEmpty || unitCapOnly) && problems.isEmpty && counts.failures == 0 &&
      counts.accounted
  def exitCode: Int = if (ok) 0 else 1
}

object EmbeddingQueue {

  /** rag's renderer: the parsed unit with its `fields` to text, or `Left(reason)` when it refuses
    * the unit (the unit is rejected with that reason). The reason must not hold text of the unit.
    * It must be deterministic and safe to call from the queue's thread.
    */
  type Renderer = SemanticUnitRecord => Either[String, RenderedUnit]

  /** Ledger stage of one batch: `embed#<index>#<batchNo>` (batchNo has 5 digits). */
  def batchStage(index: String, batchNo: Int): String = "embed#" + index + "#" + f"$batchNo%05d"

  /** Start of the stop reason when the per-run unit cap (`EmbedOptions.maxUnits`) ended the run. */
  val UnitCapReason = "unit cap reached"

  /** Ledger stage of the run summary. */
  val RunStage = "embed#run"

  /** Most `#attemptN` stage names tried for one stage before the queue gives up. */
  val MaxStageAttempts = 1000

  /** The reject file name for attempt `n` of the run. */
  def rejectFileName(n: Int): String =
    if (n <= 1) "rejected-vectors.jsonl" else "rejected-vectors-attempt" + n + ".jsonl"
}

/** The manifest-driven embedding work queue (phase-08 V4). There is no SQS: one bounded batch job
  * needs none. The units file is the queue, the RunLedger holds the state, and the vector store is
  * the authority on what is already done.
  *
  * Per batch of `embedding.batchSize` units of one index: render (rag), hash the text (sha256 of
  * its UTF-8 bytes), read the existing keys from the vector store BEFORE embedding, then
  *   - same `textHash` and same `embeddingModel`: skipped, no call to the embedding port;
  *   - the key exists with other text or another model: rejected ("key reused with different
  *     text"), never overwritten and not embedded (the queue has no replace path);
  *   - otherwise: embedded. Text objects are written first (create-only, in the rag bucket), then
  *     the vectors with `textS3Uri`, `textHash`, `embeddingModel`, `templateVersion` and `runId`.
  *
  * At most `embedding.maxConcurrency` embedding calls run at once. The token cap
  * `embedding.maxTokensPerRun` is checked before each call is sent: once the tokens used reach it,
  * no further call is made and the reason is recorded. Calls already in flight when it is crossed
  * finish, so the tokens can pass the cap by at most one call per concurrent slot.
  *
  * Nothing in a log line, a ledger value or an error message holds a unit's text or a vector key.
  * Reject lines (a file in the reports bucket) hold keys and reasons, never text.
  */
final class EmbeddingQueue(
    cfg: ScholarChainConfig,
    objects: ObjectStore,
    files: UriFileSource,
    vectors: VectorStore,
    ledger: RunLedger,
    port: EmbeddingPort,
    render: EmbeddingQueue.Renderer,
    log: String => Unit = _ => (),
    /** One ID per queue instance. Stages it creates carry it ([[LedgerStart.OwnerAttr]]). */
    owner: String = java.util.UUID.randomUUID().toString
) {
  import EmbeddingQueue._

  def run(opts: EmbedOptions): EmbedOutcome = new Execution(opts).execute()

  private sealed trait Embedded
  private case object NothingToEmbed extends Embedded
  private case object NotSent extends Embedded
  private final case class Got(vectors: IndexedSeq[IndexedSeq[Float]]) extends Embedded
  private final case class CallFailed(description: String) extends Embedded

  private final case class Cand(
      rec: SemanticUnitRecord,
      key: String,
      text: String,
      textHash: String,
      templateVersion: String,
      supportIds: List[String]
  )

  private final class Job(
      val index: String,
      val batchNo: Int,
      val items: List[SemanticUnitRecord]
  ) {
    var stage: String = ""
    var counts: EmbedCounts = EmbedCounts(units = items.size.toLong)
    var toEmbed: List[Cand] = Nil
    var embedded: Embedded = NothingToEmbed
    var storageFailed: Boolean = false

    /** Some units of this batch were not reached because the unit cap had stopped the run, fixed
      * when the batch is dispatched (it does not change with later events).
      */
    var capCut: Boolean = false

    /** Failure events found before `commit` (the lookup, the embedding call). `commit` applies them
      * to the in-a-row count in batch order (V-H17), so the order does not depend on how a group
      * was processed.
      */
    var pendingLookupFailure: Option[String] = None
    var pendingCallFailure: Option[String] = None
    val errors: ListBuffer[String] = ListBuffer.empty
    val templateVersions: mutable.TreeSet[String] = mutable.TreeSet.empty
  }

  private final class Execution(opts: EmbedOptions) {
    private val emb = cfg.embedding
    private val model = emb.modelVersion
    private val cap = emb.maxTokensPerRun
    private val ragBucket = ObjectPurpose.SemanticContext.bucket(cfg.storage.buckets)
    private val graphSegment = ObjectKeys.purposeSegment(cfg.storage.prefixes.graph)
    private val reportsSegment = ObjectKeys.purposeSegment(cfg.storage.prefixes.reports)
    private val rejectCap = cfg.storage.load.rejectListCap

    private val tokens = new AtomicLong(0)
    private var stop: Option[String] = None

    /** Units handed to the embedding port so far. Skipped units never count, failed ones do. */
    private var unitsSent = 0L
    private var consecutiveFailures = 0
    private var total = EmbedCounts()
    private val perIndex = mutable.LinkedHashMap.empty[String, EmbedCounts]
    private val rejects = ListBuffer.empty[RejectedVector]
    private var rejectsOmitted = 0L
    private val problems = ListBuffer.empty[String]
    private val seen = mutable.HashMap.empty[String, String]
    private val chunks = mutable.LinkedHashMap.empty[String, ChunkRow]
    private val buffers = mutable.LinkedHashMap.empty[String, ListBuffer[SemanticUnitRecord]]
    private val batchCounters = mutable.HashMap.empty[String, Int]
    private val group = ListBuffer.empty[Job]
    private var batches = 0
    private var pool: java.util.concurrent.ExecutorService = null

    // ------------------------------------------------------------------ ledger

    /** Creates the stage, or the first free `#attemptN` name. A stage that already exists is never
      * overwritten (`attribute_not_exists`). The record of this queue instance (a retried start
      * that found its own RUNNING record) counts as started.
      */
    private def startStage(base: String, attrs: Map[String, String]): (String, Int) = {
      def attempt(n: Int): (String, Int) = {
        if (n > MaxStageAttempts)
          throw new MalformedItem(
            "the RunLedger holds " + MaxStageAttempts + " attempts of stage " + base
          )
        val stage = LedgerStages.attempt(base, n)
        val started =
          ledger.start(opts.runId, stage, attrs + (LedgerStart.OwnerAttr -> owner))
        if (LedgerStart.refusal(started, stage, Some(owner)).isEmpty) (stage, n)
        else attempt(n + 1)
      }
      attempt(1)
    }

    private def finishStage(
        stage: String,
        status: RunStatus,
        counts: EmbedCounts,
        batchCount: Option[Int],
        error: Option[String],
        attrs: Map[String, String]
    ): Unit = {
      val c = counts.toLedger ++ batchCount.map("batches" -> _.toLong)
      LedgerStart
        .finishProblem(
          ledger.finish(opts.runId, stage, status, c, error.map(_.take(1000)), attrs),
          stage
        )
        .foreach(problems += _)
    }

    // ------------------------------------------------------------------ accounting

    private def reject(job: Job, key: String, reason: String): Unit = {
      job.counts = job.counts.copy(rejected = job.counts.rejected + 1)
      addReject(key, reason)
    }

    private def addReject(key: String, reason: String): Unit =
      if (rejects.size < rejectCap) rejects += RejectedVector(key, reason) else rejectsOmitted += 1

    /** True once any stop other than the unit cap was asked for, even if the unit cap stopped the
      * run first (the first reason is the one kept in `stop`).
      */
    private var otherStop = false

    /** Stop reasons asked for after the first one, one per kind (at most 5). `stop` keeps the
      * first. They are in the outcome and in the run stage's `furtherStops` attribute, so a token
      * cap crossed after the unit cap stopped the run is recorded, not lost.
      */
    private val furtherStops = ListBuffer.empty[String]

    private def setStop(reason: String): Unit = {
      if (!reason.startsWith(UnitCapReason)) otherStop = true
      stop match {
        case None        => stop = Some(reason)
        case Some(first) =>
          val kind = reason.take(12)
          if (
            !first.startsWith(kind) && !furtherStops.exists(_.startsWith(kind)) &&
            furtherStops.size < 5
          )
            furtherStops += reason
      }
    }

    /** The token cap is crossed. It is noted even when another stop came first. */
    private def noteTokenCap(): Unit =
      if (tokens.get >= cap)
        setStop("token cap reached: " + tokens.get + " of " + cap + " tokens used")

    /** The run was stopped by the unit cap and by nothing else. A designed, expected stop. */
    private def unitCapOnly: Boolean = !otherStop && stop.exists(_.startsWith(UnitCapReason))

    /** The units of a batch that came after the stop: no rendering, no lookup, no ledger stage, no
      * call. They are counted as not reached.
      */
    private def skipBatch(job: Job): Unit = {
      val n = job.items.size.toLong
      val c = EmbedCounts(units = n, notReached = n)
      total = total + c
      perIndex(job.index) = perIndex.getOrElse(job.index, EmbedCounts()) + c
      log("batch " + batchStage(job.index, job.batchNo) + " not reached after the stop: " + c.line)
    }

    private def className(e: Throwable): String = e.getClass.getSimpleName

    /** `n` units that a failed operation hit. They are not rejects and not in the reject file. */
    private def failUnits(job: Job, n: Int): Unit =
      job.counts = job.counts.copy(failedUnits = job.counts.failedUnits + n)

    /** A lookup, text write or vector put that failed after the retries. It is a failure, counts
      * toward `maxConsecutiveFailures` and makes the run not ok (V-H13). The units it hit are
      * counted with [[failUnits]], not as rejects. The in-a-row count changes here, except for the
      * lookup, which `commit` applies in batch order (`deferStreak`).
      */
    private def storageFailure(job: Job, what: String, deferStreak: Boolean = false): Unit = {
      job.counts = job.counts.copy(failures = job.counts.failures + 1)
      job.errors += what
      job.storageFailed = true
      if (deferStreak) job.pendingLookupFailure = Some(what)
      else storageStreak(what)
    }

    private def storageStreak(what: String): Unit = {
      consecutiveFailures += 1
      if (consecutiveFailures >= opts.maxConsecutiveFailures)
        setStop(s"$consecutiveFailures operations failed in a row; the last was: $what")
    }

    private def callStreak(description: String): Unit = {
      consecutiveFailures += 1
      if (consecutiveFailures >= opts.maxConsecutiveFailures)
        setStop(
          s"$consecutiveFailures embedding calls failed in a row; the last was: $description"
        )
    }

    // ------------------------------------------------------------------ input

    private def accept(item: Either[BadUnitLine, SemanticUnitRecord]): Unit = item match {
      case Left(bad) =>
        total = total.copy(units = total.units + 1, rejected = total.rejected + 1)
        val c = perIndex.getOrElse("(malformed)", EmbedCounts())
        perIndex("(malformed)") = c.copy(units = c.units + 1, rejected = c.rejected + 1)
        addReject(
          bad.file + ":" + bad.line,
          "malformed unit line " + bad.line + " of " + bad.file + ": " + bad.reason
        )
      case Right(rec) =>
        val index =
          VectorIndexNames.forDocumentType(rec.unit.documentType, cfg.storage.vectorIndexes)
        val buf = buffers.getOrElseUpdate(index, ListBuffer.empty)
        buf += rec
        if (buf.size >= emb.batchSize) {
          val items = buf.toList
          buf.clear()
          emit(index, items)
        }
    }

    private def emit(index: String, items: List[SemanticUnitRecord]): Unit = {
      val n = batchCounters.getOrElse(index, 0) + 1
      batchCounters(index) = n
      group += new Job(index, n, items)
      if (group.size >= emb.maxConcurrency) processGroup()
    }

    // ------------------------------------------------------------------ batches

    private def renderOf(rec: SemanticUnitRecord): Either[String, RenderedUnit] =
      try
        render(rec) match {
          case Left(why) =>
            Left(
              "renderer refused the unit: " + why.filter(c => c >= ' ' && c != '\u007f').take(200)
            )
          case Right(r) if r.text.isEmpty                 => Left("renderer returned empty text")
          case Right(r) if r.templateVersion.trim.isEmpty =>
            Left("renderer returned no templateVersion")
          case Right(r) => Right(r)
        }
      catch { case NonFatal(e) => Left("renderer failed (" + className(e) + ")") }

    private def prepare(job: Job): Unit = {
      val (stage, _) = startStage(
        batchStage(job.index, job.batchNo),
        Map("index" -> job.index, "batchNo" -> job.batchNo.toString, "embeddingModel" -> model)
      )
      job.stage = stage
      val cands = ListBuffer.empty[Cand]
      job.items.foreach { rec =>
        val key = rec.unit.vectorKey
        if (rec.runId.exists(_ != opts.runId)) reject(job, key, "unit runId differs from the run")
        else
          renderOf(rec) match {
            case Left(why) => reject(job, key, why)
            case Right(r)  =>
              job.counts = job.counts.copy(rendered = job.counts.rendered + 1)
              val hash = ContentHash.sha256(r.text.getBytes(StandardCharsets.UTF_8))
              seen.get(key) match {
                case Some(first) =>
                  reject(
                    job,
                    key,
                    if (first == hash) "duplicate key in the input (same text)"
                    else "duplicate key in the input with different text"
                  )
                case None =>
                  seen(key) = hash
                  job.templateVersions += r.templateVersion
                  cands += Cand(rec, key, r.text, hash, r.templateVersion, r.supportIds)
              }
          }
      }
      if (cands.nonEmpty) {
        val existing: Option[Map[String, VectorMetadata]] =
          try Some(vectors.getMetadata(job.index, cands.map(_.key).toList))
          catch {
            case NonFatal(e) =>
              storageFailure(job, "vector lookup failed (" + className(e) + ")", deferStreak = true)
              None
          }
        val toEmbed = ListBuffer.empty[Cand]
        cands.foreach { c =>
          existing match {
            case None     => failUnits(job, 1) // the key was not checked: a failure, not a reject
            case Some(ex) =>
              ex.get(c.key) match {
                case None =>
                  // Checked BEFORE embedding and before any object is written, so an invalid
                  // vector costs no tokens and leaves no orphan text. The store checks again at put.
                  val problems = validator.problems(
                    VectorRecord(
                      c.key,
                      zeroVector,
                      metadataOf(c, "s3://" + ragBucket + "/" + textKey(job.index, c.key))
                    )
                  )
                  if (problems.isEmpty) toEmbed += c
                  else reject(job, c.key, "invalid vector metadata: " + problems.mkString("; "))
                case Some(old) =>
                  if (old.textHash == c.textHash && old.embeddingModel.contains(model)) {
                    job.counts = job.counts.copy(skipped = job.counts.skipped + 1)
                    chunks(c.key) = ChunkRow(
                      c.key,
                      c.rec.unit.documentType,
                      old.textS3Uri,
                      old.textHash,
                      model,
                      old.templateVersion.getOrElse(c.templateVersion),
                      c.supportIds
                    )
                  } else if (old.textHash != c.textHash)
                    reject(job, c.key, "key reused with different text")
                  else reject(job, c.key, "key reused with a different embedding model")
              }
          }
        }
        job.toEmbed = toEmbed.toList
      }
    }

    private def processGroup(): Unit = {
      val jobs = group.toList
      group.clear()
      if (jobs.nonEmpty) {
        batches += jobs.size
        // A group that starts after the run was stopped does no rendering, lookup or ledger write.
        // (The batches of the group in which the stop happens were already looked up.)
        if (stop.nonEmpty) jobs.foreach(skipBatch)
        else dispatchGroup(jobs)
      }
    }

    private def dispatchGroup(jobs: List[Job]): Unit = {
      {
        jobs.foreach(prepare)
        // dispatch: at most one call per job, so at most maxConcurrency run at once
        val futures: List[Option[Future[Either[EmbeddingFailure, EmbeddingResult]]]] =
          jobs.map { job =>
            if (job.toEmbed.isEmpty) None
            else {
              noteTokenCap()
              // The unit cap is applied BEFORE any request is built, so a batch can never
              // overshoot it: the batch is trimmed to what is left, the rest is not reached.
              var trimmed = false
              if (stop.isEmpty) opts.maxUnits.foreach { m =>
                val left = math.max(0L, m.toLong - unitsSent).toInt
                if (left < job.toEmbed.size) {
                  val cut = job.toEmbed.size - left
                  job.toEmbed = job.toEmbed.take(left)
                  job.counts = job.counts.copy(notReached = job.counts.notReached + cut)
                  setStop(UnitCapReason + ": maxUnits=" + m + " units sent to the embedding port")
                  trimmed = true
                  job.capCut = true
                }
              }
              if (stop.nonEmpty && !trimmed) {
                job.capCut = stop.exists(_.startsWith(UnitCapReason))
                job.embedded = NotSent
                job.counts = job.counts.copy(notReached = job.toEmbed.size.toLong)
                None
              } else if (job.toEmbed.isEmpty) {
                job.embedded = NotSent
                None
              } else {
                unitsSent += job.toEmbed.size
                val texts = job.toEmbed.map(_.text)
                job.counts = job.counts.copy(calls = job.counts.calls + 1)
                Some(pool.submit(new Callable[Either[EmbeddingFailure, EmbeddingResult]] {
                  def call(): Either[EmbeddingFailure, EmbeddingResult] =
                    try port.embed(texts, InputType.Document)
                    catch {
                      case NonFatal(_) =>
                        Left(
                          EmbeddingFailure.Permanent(None, 1, "embedding port threw an exception")
                        )
                    }
                }))
              }
            }
          }
        jobs.zip(futures).foreach {
          case (job, Some(f)) => handleResult(job, awaitResult(f))
          case _              => ()
        }
        jobs.foreach(commit)
      }
    }

    private def awaitResult(
        f: Future[Either[EmbeddingFailure, EmbeddingResult]]
    ): Either[EmbeddingFailure, EmbeddingResult] =
      try f.get()
      catch {
        case _: ExecutionException | _: InterruptedException =>
          Left(EmbeddingFailure.Permanent(None, 1, "embedding call did not complete"))
      }

    private def handleResult(job: Job, res: Either[EmbeddingFailure, EmbeddingResult]): Unit = {
      // The in-a-row count is applied in `commit`, in batch order, so a later batch of the group
      // cannot be reset by an earlier one, or the other way round (V-H17).
      def failed(f: EmbeddingFailure): Unit = {
        // tokens billed for an answer that could not be used count toward the cap
        tokens.addAndGet(f.billedTokens)
        job.counts = job.counts.copy(
          failures = job.counts.failures + 1,
          retries = job.counts.retries + math.max(0, f.attempts - 1),
          unusableTokens = job.counts.unusableTokens + f.billedTokens
        )
        job.errors += f.describe
        job.embedded = CallFailed(f.describe)
        job.pendingCallFailure = Some(f.describe)
      }
      res match {
        case Left(cap: EmbeddingFailure.TokenCapReached) =>
          // the port sent nothing: not a call, not a failure, a token-cap stop
          job.counts = job.counts.copy(
            calls = job.counts.calls - 1,
            notReached = job.counts.notReached + job.toEmbed.size
          )
          job.embedded = NotSent
          setStop(cap.reason)
        case Left(f)  => failed(f)
        case Right(r) =>
          // billed tokens count toward the cap even when the answer is unusable
          tokens.addAndGet(r.tokens)
          job.counts = job.counts.copy(
            tokens = job.counts.tokens + r.tokens,
            retries = job.counts.retries + math.max(0, r.attempts - 1)
          )
          if (r.vectors.size != job.toEmbed.size)
            failed(
              EmbeddingFailure.Permanent(None, r.attempts, "vector count differs from text count")
            )
          else if (r.modelVersion != model)
            failed(
              EmbeddingFailure
                .Permanent(None, r.attempts, "model version differs from the configured one")
            )
          else {
            // the streak resets in commit, once the vectors of this batch are stored too
            job.embedded = Got(r.vectors)
            job.counts = job.counts.copy(embedded = job.counts.embedded + r.vectors.size)
            noteTokenCap()
          }
      }
    }

    private def textKey(index: String, vectorKey: String): String =
      ObjectKeys.runKey(
        ObjectPurpose.SemanticContext.prefix,
        opts.runId,
        index + "/" + ContentHash.sha256(vectorKey.getBytes(StandardCharsets.UTF_8)) + ".txt"
      )

    private val validator = new VectorValidator(emb.dimension)
    private val zeroVector: IndexedSeq[Float] = Vector.fill(emb.dimension)(0f)

    /** The vector's metadata: the unit's filterable fields, plus the model version, the template
      * version and the run, and the two non-filterable pointers.
      */
    private def metadataOf(c: Cand, textS3Uri: String): VectorMetadata =
      VectorMetadata(
        c.rec.unit.filterable ++ Map[String, MetaValue](
          VectorMetadata.EmbeddingModel -> MetaValue.Text(model),
          VectorMetadata.TemplateVersion -> MetaValue.Text(c.templateVersion),
          VectorMetadata.RunId -> MetaValue.Text(opts.runId)
        ),
        textS3Uri,
        c.textHash
      )

    private def commit(job: Job): Unit = {
      // The failure events of the batch, in batch order: the lookup first (it ran first), then
      // the embedding call, then the store writes (inside writeTextsAndVectors).
      job.pendingLookupFailure.foreach(storageStreak)
      job.embedded match {
        case Got(vecs) =>
          writeTextsAndVectors(job, vecs)
          if (!job.storageFailed) consecutiveFailures = 0
        case CallFailed(description) =>
          failUnits(job, job.toEmbed.size)
          job.pendingCallFailure.foreach(callStreak)
        case NotSent | NothingToEmbed => ()
      }
      val c = job.counts
      // Batch status rule: Failed when the batch had a failure, or when units were not reached for
      // a reason other than the unit cap. Units left by the unit cap are a designed stop. `capCut`
      // is fixed at dispatch, so the status does not depend on events after this batch.
      val status =
        if (c.failures > 0 || (c.notReached > 0 && !job.capCut)) RunStatus.Failed
        else RunStatus.Succeeded
      val notes =
        job.errors.toList ++
          (if (c.notReached > 0 && job.capCut)
             List(s"${c.notReached} unit(s) not reached by the unit cap")
           else if (c.notReached > 0)
             List(s"${c.notReached} unit(s) not reached: ${stop.getOrElse("stopped")}")
           else Nil)
      finishStage(
        job.stage,
        status,
        c,
        None,
        if (status == RunStatus.Failed) Some(notes.mkString("; ")) else None,
        if (job.templateVersions.isEmpty) Map.empty
        else Map("templateVersions" -> job.templateVersions.mkString(",").take(1000))
      )
      total = total + c
      perIndex(job.index) = perIndex.getOrElse(job.index, EmbedCounts()) + c
      log("batch " + job.stage + ": " + c.line)
    }

    private def writeTextsAndVectors(job: Job, vecs: IndexedSeq[IndexedSeq[Float]]): Unit = {
      // 1. text objects first, create-only
      val ready = ListBuffer.empty[(Cand, String, IndexedSeq[Float])]
      job.toEmbed.zip(vecs).foreach { case (c, v) =>
        val key = textKey(job.index, c.key)
        try
          objects.putIfAbsent(
            ragBucket,
            key,
            c.text.getBytes(StandardCharsets.UTF_8),
            "semantic-units#" + c.rec.unit.documentType
          ) match {
            case _: ObjectPutResult.Written =>
              job.counts = job.counts.copy(textsWritten = job.counts.textsWritten + 1)
              ready += ((c, "s3://" + ragBucket + "/" + key, v))
            case _: ObjectPutResult.Skipped =>
              job.counts = job.counts.copy(textsSkipped = job.counts.textsSkipped + 1)
              ready += ((c, "s3://" + ragBucket + "/" + key, v))
            case _: ObjectPutResult.Conflict =>
              reject(job, c.key, "text object for this key already holds different text")
          }
        catch {
          case NonFatal(e) =>
            storageFailure(job, "text object write failed (" + className(e) + ")")
            failUnits(job, 1)
        }
      }
      // 2. then the vectors
      if (ready.nonEmpty) {
        val byKey = ready.map { case (c, uri, _) => c.key -> ((c, uri)) }.toMap
        val records = ready.toList.map { case (c, uri, v) =>
          VectorRecord(c.key, v, metadataOf(c, uri))
        }
        def chunkOf(c: Cand, uri: String): ChunkRow =
          ChunkRow(
            c.key,
            c.rec.unit.documentType,
            uri,
            c.textHash,
            model,
            c.templateVersion,
            c.supportIds
          )
        try {
          val res = vectors.put(job.index, records, None)
          res.written.foreach { k =>
            byKey.get(k).foreach { case (c, uri) => chunks(k) = chunkOf(c, uri) }
          }
          res.skipped.foreach { k =>
            byKey.get(k).foreach { case (c, uri) => chunks(k) = chunkOf(c, uri) }
          }
          job.counts = job.counts.copy(
            written = job.counts.written + res.written.size,
            skipped = job.counts.skipped + res.skipped.size
          )
          res.rejected.foreach(r => reject(job, r.key, r.reason))
          res.replaced.foreach(r => reject(job, r.key, "unexpected replace by the queue"))
          if (res.failed.nonEmpty) {
            storageFailure(job, "vector store failed for " + res.failed.size + " unit(s)")
            failUnits(job, res.failed.size)
          }
        } catch {
          case NonFatal(e) =>
            storageFailure(job, "vector put failed (" + className(e) + ")")
            failUnits(job, records.size)
        }
      }
    }

    // ------------------------------------------------------------------ the run

    private def writeRejects(runAttempt: Int): Option[String] =
      if (rejects.isEmpty) None
      else {
        val lines = rejects.toList.map(_.toJsonLine) ++
          (if (rejectsOmitted > 0) List("{\"truncated\":true,\"omitted\":" + rejectsOmitted + "}")
           else Nil)
        val bytes = (lines.mkString("\n") + "\n").getBytes(StandardCharsets.UTF_8)
        val bucket = cfg.storage.buckets.reports
        def attempt(n: Int): Option[String] = {
          val key = ObjectKeys.runKey(reportsSegment, opts.runId, rejectFileName(n))
          try
            objects.putIfAbsent(bucket, key, bytes, "embedding-run") match {
              case _: ObjectPutResult.Written | _: ObjectPutResult.Skipped =>
                Some("s3://" + bucket + "/" + key)
              case _: ObjectPutResult.Conflict =>
                if (n >= runAttempt) {
                  problems += ("the reject file " + rejectFileName(
                    n
                  ) + " holds different content; the rejects were NOT stored")
                  None
                } else attempt(n + 1)
            }
          catch {
            case NonFatal(e) =>
              problems += ("the reject file was not written (" + className(e) + ")")
              None
          }
        }
        attempt(1)
      }

    def execute(): EmbedOutcome = {
      if (opts.maxConsecutiveFailures < 1)
        throw new MalformedItem("maxConsecutiveFailures must be at least 1")
      if (opts.maxUnits.exists(_ < 0))
        throw new MalformedItem("maxUnits must be 0 or more")
      val (runStage, runAttempt) = startStage(
        RunStage,
        Map(
          "embeddingModel" -> model,
          "maxTokensPerRun" -> cap.toString,
          "batchSize" -> emb.batchSize.toString,
          "maxConcurrency" -> emb.maxConcurrency.toString
        ) ++ opts.maxUnits.map("maxUnits" -> _.toString)
      )
      val counter = new AtomicInteger(0)
      pool = Executors.newFixedThreadPool(
        emb.maxConcurrency,
        new ThreadFactory {
          def newThread(r: Runnable): Thread = {
            val t = new Thread(r, "embed-call-" + counter.incrementAndGet())
            t.setDaemon(true)
            t
          }
        }
      )
      try {
        SemanticUnitReader.stream(files, opts.unitsUri)(accept)
        buffers.toList.foreach { case (index, buf) =>
          if (buf.nonEmpty) { val items = buf.toList; buf.clear(); emit(index, items) }
        }
        processGroup()
      } catch {
        case NonFatal(e) =>
          finishStage(
            runStage,
            RunStatus.Failed,
            total,
            Some(batches),
            Some("the run was aborted (" + className(e) + ")"),
            Map.empty[String, String] ++ opts.maxUnits.map("maxUnits" -> _.toString)
          )
          throw e
      } finally pool.shutdown()

      val rejectedUri = writeRejects(runAttempt)
      val chunkSet: Option[WrittenChunkSet] =
        if (!opts.writeChunkManifest) None
        else
          TextChunks.write(
            objects,
            cfg.storage.buckets.graph,
            graphSegment,
            opts.runId,
            model,
            chunks.values.toList,
            emb.maxSupportEdges
          ) match {
            case Right(ws) => ws
            case Left(p)   => problems += p; None
          }
      if (!total.accounted)
        problems += ("accounting mismatch: units " + total.units + " are not written + skipped + rejected + failedUnits + notReached")
      val outcome = EmbedOutcome(
        opts.runId,
        runStage,
        model,
        total,
        perIndex.toMap,
        batches,
        stop,
        rejectedUri,
        chunkSet,
        problems.toList,
        opts.maxUnits,
        unitCapOnly,
        furtherStops.toList
      )
      val notes = stop.toList ++ furtherStops.toList ++ problems.toList ++
        (if (total.failures > 0) List(s"${total.failures} failure(s)") else Nil)
      finishStage(
        runStage,
        if (outcome.ok) RunStatus.Succeeded else RunStatus.Failed,
        total,
        Some(batches),
        if (outcome.ok) None else Some(notes.mkString("; ")),
        Map.empty[String, String] ++
          opts.maxUnits.map("maxUnits" -> _.toString) ++
          stop.map("stopReason" -> _.take(1000)) ++
          (if (furtherStops.isEmpty) None
           else Some("furtherStops" -> furtherStops.mkString("; ").take(1000))) ++
          rejectedUri.map("rejectedUri" -> _) ++
          chunkSet.map("chunkManifest" -> _.manifestUri)
      )
      // problems found while finishing the run stage are reported too
      outcome.copy(problems = problems.toList)
    }
  }
}
