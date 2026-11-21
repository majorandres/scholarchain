package org.scholarchain.storage

import scala.collection.mutable.ListBuffer
import scala.util.control.NonFatal

/** Decodes the payload of Neptune's `GetLoaderJobStatus` (a JSON document) into a
  * [[GraphLoadStatus]]. The status strings (`LOAD_COMPLETED`, `LOAD_IN_PROGRESS`, ...) are those of
  * the Neptune loader documentation as the author knows them. UNVERIFIED in this phase (not
  * fetched): anything other than `LOAD_COMPLETED`, `LOAD_NOT_STARTED`, `LOAD_IN_QUEUE` and
  * `LOAD_IN_PROGRESS` is treated as a failure, so an unknown status fails closed.
  */
object LoaderStatusDecoder {
  val Completed = "LOAD_COMPLETED"
  val Waiting: Set[String] = Set("LOAD_NOT_STARTED", "LOAD_IN_QUEUE")
  val Running = "LOAD_IN_PROGRESS"

  private def num(o: ujson.Value, name: String): Long = o match {
    case obj: ujson.Obj =>
      obj.value.get(name) match {
        case Some(ujson.Num(d)) => d.toLong
        case _                  => 0L
      }
    case _ => 0L
  }

  private def strOf(o: ujson.Value, name: String): Option[String] = o match {
    case obj: ujson.Obj =>
      obj.value.get(name) match {
        case Some(ujson.Str(s)) => Some(s)
        case _                  => None
      }
    case _ => None
  }

  def decode(loadId: String, payload: ujson.Value): GraphLoadStatus = {
    val overall = payload match {
      case o: ujson.Obj => o.value.getOrElse("overallStatus", ujson.Obj())
      case _            => ujson.Obj()
    }
    val status = strOf(overall, "status").getOrElse("UNKNOWN")
    val parse = num(overall, "parsingErrors") + num(overall, "datatypeMismatchErrors")
    val insert = num(overall, "insertErrors")
    val total = num(overall, "totalRecords")
    val errors = ListBuffer.empty[String]
    payload match {
      case o: ujson.Obj =>
        o.value.get("errors") match {
          case Some(e: ujson.Obj) =>
            e.value.get("errorLogs") match {
              case Some(ujson.Arr(logs)) =>
                logs.take(10).foreach { l =>
                  errors += (strOf(l, "errorCode").getOrElse("ERROR") + ": " +
                    strOf(l, "errorMessage").getOrElse(""))
                }
              case _ => ()
            }
          case _ => ()
        }
        o.value.get("failedFeeds") match {
          case Some(ujson.Arr(feeds)) =>
            feeds.take(10).foreach { f =>
              errors += ("feed " + strOf(f, "fullUri").getOrElse("?") + ": " +
                strOf(f, "status").getOrElse("?"))
            }
          case _ => ()
        }
      case _ => ()
    }
    val state: GraphLoadState =
      if (status == Completed)
        if (parse + insert > 0)
          GraphLoadState.Failed("completed with " + (parse + insert) + " errors")
        else GraphLoadState.Succeeded
      else if (Waiting.contains(status)) GraphLoadState.Queued
      else if (status == Running) GraphLoadState.InProgress
      else GraphLoadState.Failed(status)
    GraphLoadStatus(loadId, state, total, parse, insert, errors.toList)
  }
}

final case class NeptuneJobOutcome(
    stage: String,
    loadId: Option[String],
    ok: Boolean,
    totalRecords: Long,
    message: Option[String]
)

/** Runs the Neptune bulk-load jobs of one run (phase-07 L6): the run guard, then one job per kind,
  * each recorded in the RunLedger. Waiting is bounded by `timeoutSeconds`, in steps of
  * `pollSeconds`. The waited time is counted from the sleeps, so tests are deterministic.
  *
  * On a timeout the job is not cancelled (cancelling is a write that the human decides): the ledger
  * stage is FAILED with the load ID, and Neptune may still finish the job. A reload is safe,
  * because loading the same CSV again changes nothing.
  *
  * `StartLoaderJob` is not idempotent, so [[GraphLoader.startLoad]] must retry only errors that
  * mean "not accepted" (see `AwsErrors.isThrottling`). An ambiguous failure leaves a FAILED stage
  * and the human decides, through `--reload`.
  */
final class NeptuneLoadRunner(
    loader: GraphLoader,
    reader: GraphReader,
    ledger: RunLedger,
    sleeper: Sleeper,
    pollSeconds: Int,
    timeoutSeconds: Int
) {
  require(pollSeconds >= 1 && timeoutSeconds >= pollSeconds, "poll and timeout must be positive")

  /** Run guard: `Some(reason)` when the graph holds a different run. Never loads over another run.
    * Clearing the graph (a fast reset or a new cluster) is a human action.
    */
  def guard(runId: String): Option[String] = {
    val others = reader.snapshotRunIds().distinct.filterNot(_ == runId)
    if (others.isEmpty) None
    else
      Some(
        "the graph already holds run " + others.mkString(", ") + " and this load is for " + runId +
          ". Refused. Clearing the graph is a human action (Neptune fast reset or a new cluster)."
      )
  }

  private def clip(s: String): String = if (s.length <= 1000) s else s.take(1000) + "..."

  /** The ledger stage is created BEFORE `StartLoaderJob` (a job that Neptune runs is then never
    * unrecorded). The stage goes on only when this process started it: a created record, or an
    * existing RUNNING record that carries `owner` (a lost response that was retried). Anything else
    * is refused and no job is started. The Neptune load ID is recorded when the stage ends. Every
    * `FinishResult` is checked: a result that could not be recorded is not `ok`.
    */
  def runJob(
      runId: String,
      stage: String,
      kind: GraphLoadKind,
      sourceUri: String,
      owner: Option[String] = None
  ): NeptuneJobOutcome = {
    val kindName = if (kind == GraphLoadKind.Vertices) "vertices" else "edges"
    val base = Map("kind" -> kindName, "source" -> sourceUri) ++
      owner.map(o => LedgerStart.OwnerAttr -> o)

    def close(
        status: RunStatus,
        counts: Map[String, Long],
        error: Option[String],
        loadId: Option[String],
        total: Long,
        ok: Boolean,
        message: Option[String]
    ): NeptuneJobOutcome =
      LedgerStart.finishProblem(
        ledger.finish(
          runId,
          stage,
          status,
          counts,
          error.map(clip),
          loadId.map("loadId" -> _).toMap
        ),
        stage
      ) match {
        case None          => NeptuneJobOutcome(stage, loadId, ok, total, message)
        case Some(problem) =>
          NeptuneJobOutcome(
            stage,
            loadId,
            ok = false,
            total,
            Some(problem + message.map("; " + _).getOrElse(""))
          )
      }

    LedgerStart.refusal(ledger.start(runId, stage, base), stage, owner) match {
      case Some(reason) => NeptuneJobOutcome(stage, None, ok = false, 0, Some(reason))
      case None         =>
        val started =
          try Right(loader.startLoad(GraphLoadRequest(kind, sourceUri)))
          catch { case NonFatal(e) => Left("StartLoaderJob failed: " + e.getMessage) }
        started match {
          case Left(msg) =>
            close(RunStatus.Failed, Map.empty, Some(msg), None, 0, ok = false, Some(msg))
          case Right(loadId) =>
            var waited = 0
            var last: Either[String, GraphLoadStatus] = Left("never polled")
            var done = false
            while (!done) {
              last =
                try Right(loader.status(loadId))
                catch { case NonFatal(e) => Left("GetLoaderJobStatus failed: " + e.getMessage) }
              last match {
                case Left(_)   => done = true
                case Right(st) =>
                  st.state match {
                    case GraphLoadState.Succeeded | GraphLoadState.Failed(_) => done = true
                    case _                                                   =>
                      if (waited >= timeoutSeconds) done = true
                      else { sleeper.sleep(pollSeconds * 1000L); waited += pollSeconds }
                  }
              }
            }
            last match {
              case Left(msg) =>
                close(
                  RunStatus.Failed,
                  Map.empty,
                  Some(msg),
                  Some(loadId),
                  0,
                  ok = false,
                  Some(msg)
                )
              case Right(st) =>
                val counts = Map(
                  "totalRecords" -> st.totalRecords,
                  "parseErrors" -> st.parseErrors,
                  "insertErrors" -> st.insertErrors,
                  "waitedSeconds" -> waited.toLong
                )
                st.state match {
                  case GraphLoadState.Succeeded =>
                    close(
                      RunStatus.Succeeded,
                      counts,
                      None,
                      Some(loadId),
                      st.totalRecords,
                      ok = true,
                      None
                    )
                  case GraphLoadState.Failed(why) =>
                    val msg = (why :: st.errors).mkString("; ")
                    close(
                      RunStatus.Failed,
                      counts,
                      Some(msg),
                      Some(loadId),
                      st.totalRecords,
                      ok = false,
                      Some(msg)
                    )
                  case other =>
                    val msg = "timed out after " + waited + " s in state " + other +
                      "; load " + loadId + " may still be running in Neptune, and nothing was cancelled"
                    close(
                      RunStatus.Failed,
                      counts,
                      Some(msg),
                      Some(loadId),
                      st.totalRecords,
                      ok = false,
                      Some(msg)
                    )
                }
            }
        }
    }
  }
}

/** One edge of the evidence shards: the full list of supporting works of a `COAUTHORED_WITH` edge.
  * `shardPath` is the path relative to the run root, as in the edge's `evidencePointer`.
  */
final case class EvidenceRecord(
    edgeId: String,
    window: String,
    src: String,
    dst: String,
    supportingWorkIds: List[String],
    shardPath: String
) {
  def pointer: String = shardPath + "#" + edgeId
}

object EvidenceRecord {
  def parse(line: String, shardPath: String): EvidenceRecord = {
    val j =
      try ujson.read(line)
      catch {
        case NonFatal(e) => throw new MalformedItem("evidence line is not JSON: " + e.getMessage)
      }
    val fields = j match {
      case o: ujson.Obj => o.value
      case _            => throw new MalformedItem("evidence line is not a JSON object")
    }
    def s(n: String): String = fields.get(n) match {
      case Some(ujson.Str(v)) if v.nonEmpty => v
      case _ => throw new MalformedItem("evidence line has no string field " + n)
    }
    val works = fields.get("supportingWorkIds") match {
      case Some(ujson.Arr(a)) =>
        a.toList.map {
          case ujson.Str(v) if v.nonEmpty => v
          case _ => throw new MalformedItem("evidence supportingWorkIds has a non-string")
        }
      case _ => throw new MalformedItem("evidence line has no supportingWorkIds list")
    }
    EvidenceRecord(s("edgeId"), s("window"), s("src"), s("dst"), works, shardPath)
  }

  /** `export/evidence/coauthor/shard=0999.jsonl#<edgeId>` to its two parts. */
  def splitPointer(pointer: String): (String, String) = {
    val i = pointer.indexOf('#')
    if (i <= 0 || i == pointer.length - 1)
      throw new MalformedItem("evidence pointer has no #<edgeId>: " + pointer)
    (pointer.take(i), pointer.drop(i + 1))
  }
}

final case class VerificationReport(
    countChecks: List[(String, Long, Long)],
    edgesSampled: Int,
    edgesChecked: Int,
    failures: List[String],
    failureCount: Int
) {
  def ok: Boolean = failureCount == 0
  def summary: String =
    "counts " + countChecks.count(c => c._2 == c._3) + "/" + countChecks.size + " equal, " +
      "edges sampled " + edgesSampled + ", checked " + edgesChecked + ", failures " + failureCount
}

/** The checks after a Neptune load (phase-07 L6), run through [[GraphReader]]:
  *   1. the count of every label equals the manifest's row count;
  *   2. for a seeded sample of `COAUTHORED_WITH` edges, the edge exists, matches its evidence
  *      record (endpoints, window, supporting work count, inline prefix, evidence pointer), and
  *      both researchers have `AUTHORED` edges to every supporting work of the evidence record.
  *      This is the spec gate "COAUTHORED_WITH edges can be traced to supporting work evidence".
  */
object GraphVerifier {

  def verify(
      reader: GraphReader,
      expectedCounts: Map[String, Long],
      sample: List[EvidenceRecord],
      inlineK: Int
  ): VerificationReport = {
    val failures = ListBuffer.empty[String]
    var failureCount = 0
    def fail(msg: String): Unit = { failureCount += 1; if (failures.size < 20) failures += msg }

    val countChecks = expectedCounts.toList.sortBy(_._1).map { case (label, expected) =>
      val actual = reader.countByLabel(label)
      if (actual != expected)
        fail("label " + label + ": graph has " + actual + ", manifest " + expected)
      (label, expected, actual)
    }

    val edges = reader.coauthorEdges(sample.map(_.edgeId).toSet)
    val researchers = sample.flatMap(r => List(r.src, r.dst)).toSet
    val authored = reader.authoredWorksOf(researchers)
    var checked = 0
    sample.foreach { rec =>
      edges.get(rec.edgeId) match {
        case None    => fail("edge " + rec.edgeId + " is not in the graph")
        case Some(e) =>
          checked += 1
          if (e.researcherA != rec.src || e.researcherB != rec.dst)
            fail("edge " + rec.edgeId + " endpoints differ from the evidence record")
          if (e.window != rec.window) fail("edge " + rec.edgeId + " window differs")
          if (e.supportingWorkCount != rec.supportingWorkIds.size.toLong)
            fail(
              "edge " + rec.edgeId + " supportingWorkCount " + e.supportingWorkCount +
                " differs from the evidence list of " + rec.supportingWorkIds.size
            )
          if (e.supportingWorkIds != rec.supportingWorkIds.sorted.take(inlineK))
            fail("edge " + rec.edgeId + " inline supportingWorkIds is not the sorted prefix")
          if (e.evidencePointer != rec.pointer)
            fail("edge " + rec.edgeId + " evidencePointer is " + e.evidencePointer)
          List(rec.src, rec.dst).foreach { r =>
            val missing = rec.supportingWorkIds.filterNot(authored.getOrElse(r, Set.empty))
            if (missing.nonEmpty)
              fail(
                "edge " + rec.edgeId + ": researcher " + r + " has no AUTHORED edge to " +
                  missing.take(3).mkString(", ") + (if (missing.size > 3) " ..." else "")
              )
          }
      }
    }
    VerificationReport(countChecks, sample.size, checked, failures.toList, failureCount)
  }

  /** Reservoir sample of `n` records, in a fixed order, drawn with `seed`. The same input and seed
    * give the same sample.
    */
  def reservoir[A](items: Iterator[A], n: Int, seed: Long): List[A] = {
    val rnd = new java.util.SplittableRandom(seed)
    val res = scala.collection.mutable.ArrayBuffer.empty[A]
    var seen = 0L
    items.foreach { a =>
      seen += 1
      if (res.size < n) res += a
      else {
        val j = rnd.nextLong(seen)
        if (j < n) res(j.toInt) = a
      }
    }
    res.toList
  }
}
