package org.scholarchain.storage

import org.scholarchain.core.{EvidenceItem, Hashing, Ids, Validator}

import java.time.Instant
import scala.util.control.NonFatal
import Items.Item

/** Result of writing an item that must never change once written. */
sealed trait WriteOnceResult
object WriteOnceResult {
  case object Written extends WriteOnceResult

  /** The key holds an item with the same sha256: a second write of identical content is a no-op. */
  case object Unchanged extends WriteOnceResult

  /** The key holds an item with a different sha256. Nothing was written. */
  final case class Conflict(existingSha256: String, attemptedSha256: String) extends WriteOnceResult
}

private[storage] object WriteOnce {
  def put(table: ItemTable, item: Item, shaAttr: String): WriteOnceResult = {
    val key = table.schema.keyOf(item)
    val attempted = Items.requireStr(item, shaAttr)
    table.putIfAbsent(item) match {
      case PutOutcome.Created       => WriteOnceResult.Written
      case PutOutcome.Exists(found) =>
        val existing = found.orElse(table.get(key))
        val existingSha = existing.flatMap(i => Items.str(i, shaAttr)).getOrElse("")
        if (existingSha == attempted) WriteOnceResult.Unchanged
        else WriteOnceResult.Conflict(existingSha, attempted)
    }
  }
}

// ---------------------------------------------------------------------------------------------
// RunLedger: run_id (HASH) / stage (RANGE)
// ---------------------------------------------------------------------------------------------

sealed abstract class RunStatus(val wire: String) {
  def isTerminal: Boolean = this != RunStatus.Running
}
object RunStatus {
  case object Running extends RunStatus("RUNNING")
  case object Succeeded extends RunStatus("SUCCEEDED")
  case object Failed extends RunStatus("FAILED")
  val all: List[RunStatus] = List(Running, Succeeded, Failed)

  def parse(s: String): RunStatus =
    all.find(_.wire == s).getOrElse(throw new MalformedItem("unknown run status: " + s))
}

/** One ledger record. `attributes` and `counts` are free-form, for example `er_run_id`, `loadId`,
  * rows loaded.
  */
final case class LedgerRecord(
    runId: String,
    stage: String,
    status: RunStatus,
    startedAt: String,
    finishedAt: Option[String],
    attributes: Map[String, String],
    counts: Map[String, Long],
    error: Option[String]
)

sealed trait StartResult
object StartResult {
  final case class Started(record: LedgerRecord) extends StartResult

  /** A record for this run and stage exists. A second start never overwrites it. */
  final case class AlreadyExists(existing: LedgerRecord) extends StartResult
}

sealed trait FinishResult
object FinishResult {
  final case class Finished(record: LedgerRecord) extends FinishResult

  /** The record is absent or not RUNNING. Status moves only from RUNNING. */
  final case class IllegalTransition(current: Option[LedgerRecord]) extends FinishResult
}

/** What a caller may do with a [[StartResult]]. A stage is started by this process only when the
  * record was created now, or when it is the caller's own RUNNING record (a `PutItem` that was
  * committed, whose response was lost, and that was then retried and found its own item).
  */
object LedgerStart {

  /** Attribute that holds the ID of the loader run (one per `LoadMain` run) that created a stage.
    */
  val OwnerAttr = "loadMainId"

  /** `None`: this process owns the stage and may go on. `Some(reason)`: refuse the stage. */
  def refusal(result: StartResult, stage: String, owner: Option[String]): Option[String] =
    result match {
      case StartResult.Started(_)             => None
      case StartResult.AlreadyExists(current) =>
        val mine = owner.isDefined && current.status == RunStatus.Running &&
          current.attributes.get(OwnerAttr) == owner
        if (mine) None
        else
          Some(
            "ledger stage " + stage + " already exists for this run (" + current.status.wire +
              current.attributes
                .get(OwnerAttr)
                .map(o => ", started by loader run " + o)
                .getOrElse("") +
              ")"
          )
    }

  /** `Some(reason)` when the record was not RUNNING, so the result was not recorded. */
  def finishProblem(result: FinishResult, stage: String): Option[String] =
    result match {
      case FinishResult.Finished(_)                => None
      case FinishResult.IllegalTransition(current) =>
        Some(
          "ledger stage " + stage + " is " + current
            .map(_.status.wire)
            .getOrElse("absent") + ", not RUNNING, so its result was not recorded"
        )
    }
}

object LedgerStages {

  /** `base` for attempt 1, `base#attemptN` for later attempts (a `--reload` after a failure). */
  def attempt(base: String, n: Int): String = if (n <= 1) base else base + "#attempt" + n
}

trait RunLedger {

  /** Creates a RUNNING record with `attribute_not_exists`. Never overwrites. */
  def start(runId: String, stage: String, attributes: Map[String, String]): StartResult

  /** RUNNING to SUCCEEDED or FAILED, under the condition `status = RUNNING`. `attributes` are added
    * to the record (for example the Neptune load ID, known only after the stage started).
    */
  def finish(
      runId: String,
      stage: String,
      status: RunStatus,
      counts: Map[String, Long],
      error: Option[String],
      attributes: Map[String, String] = Map.empty
  ): FinishResult

  /** Adds attributes to a RUNNING record, under the condition `status = RUNNING`, and changes
    * nothing else. It is how the Neptune load ID is recorded the moment the job starts (G15), so a
    * stage that is stopped half way still names its job. A record that is not RUNNING is
    * [[FinishResult.IllegalTransition]].
    */
  def annotate(runId: String, stage: String, attributes: Map[String, String]): FinishResult

  /** Moves a record from the TERMINAL status `expected` to the terminal status `status`, under the
    * condition `status = expected`, with the new counts and error. It is for records that follow
    * the latest of several attempts, such as the EntityLinkCache guard (G15): never for a stage.
    * `error = None` clears the error. [[FinishResult.IllegalTransition]] when the record is absent
    * or its status is not `expected`.
    */
  def restate(
      runId: String,
      stage: String,
      expected: RunStatus,
      status: RunStatus,
      counts: Map[String, Long],
      error: Option[String]
  ): FinishResult

  def get(runId: String, stage: String): Option[LedgerRecord]

  /** Every stage of one run, in stage order. */
  def stages(runId: String, limit: Int): List[LedgerRecord]
}

object RunLedgerItems {
  val AttrPrefix = "a#"
  val CountPrefix = "c#"

  def toItem(r: LedgerRecord): Item = {
    val base = Map[String, Attr](
      "run_id" -> Attr.S(r.runId),
      "stage" -> Attr.S(r.stage),
      "status" -> Attr.S(r.status.wire),
      "started_at" -> Attr.S(r.startedAt)
    )
    val fin = r.finishedAt.map(v => "finished_at" -> Attr.S(v)).toMap[String, Attr]
    val err = r.error.map(v => "error" -> Attr.S(v)).toMap[String, Attr]
    val attrs = r.attributes.map { case (k, v) => (AttrPrefix + k) -> (Attr.S(v): Attr) }
    val cnts = r.counts.map { case (k, v) => (CountPrefix + k) -> (Attr.N(v): Attr) }
    base ++ fin ++ err ++ attrs ++ cnts
  }

  def fromItem(item: Item): LedgerRecord = LedgerRecord(
    Items.requireStr(item, "run_id"),
    Items.requireStr(item, "stage"),
    RunStatus.parse(Items.requireStr(item, "status")),
    Items.requireStr(item, "started_at"),
    Items.str(item, "finished_at"),
    item.collect {
      case (k, Attr.S(v)) if k.startsWith(AttrPrefix) => k.drop(AttrPrefix.length) -> v
    },
    item.collect {
      case (k, Attr.N(v)) if k.startsWith(CountPrefix) => k.drop(CountPrefix.length) -> v
    },
    Items.str(item, "error").filter(_.nonEmpty)
  )

  def requireNames(names: Iterable[String]): Unit =
    names.foreach(n => if (n.isEmpty) throw new MalformedItem("empty ledger attribute name"))
}

final class TableRunLedger(table: ItemTable, clock: () => Instant) extends RunLedger {
  require(table.schema == TableSchemas.RunLedger, "table is not shaped like RunLedger")

  def start(runId: String, stage: String, attributes: Map[String, String]): StartResult = {
    RunLedgerItems.requireNames(attributes.keys)
    val record =
      LedgerRecord(
        runId,
        stage,
        RunStatus.Running,
        clock().toString,
        None,
        attributes,
        Map.empty,
        None
      )
    val item = RunLedgerItems.toItem(record)
    table.schema.keyOf(item)
    table.putIfAbsent(item) match {
      case PutOutcome.Created       => StartResult.Started(record)
      case PutOutcome.Exists(found) =>
        val existing = found.orElse(table.get(Key(runId, stage)))
        StartResult.AlreadyExists(RunLedgerItems.fromItem(existing.getOrElse(item)))
    }
  }

  def finish(
      runId: String,
      stage: String,
      status: RunStatus,
      counts: Map[String, Long],
      error: Option[String],
      attributes: Map[String, String] = Map.empty
  ): FinishResult = {
    if (!status.isTerminal)
      throw new MalformedItem("finish needs SUCCEEDED or FAILED, not " + status.wire)
    RunLedgerItems.requireNames(counts.keys)
    RunLedgerItems.requireNames(attributes.keys)
    val set: Item = Map[String, Attr](
      "status" -> Attr.S(status.wire),
      "finished_at" -> Attr.S(clock().toString)
    ) ++ error.map(e => "error" -> (Attr.S(e): Attr)) ++
      counts.map { case (k, v) => (RunLedgerItems.CountPrefix + k) -> (Attr.N(v): Attr) } ++
      attributes.map { case (k, v) => (RunLedgerItems.AttrPrefix + k) -> (Attr.S(v): Attr) }
    val key = Key(runId, stage)
    table.update(key, set, Map("status" -> Attr.S(RunStatus.Running.wire))) match {
      case UpdateOutcome.Updated =>
        FinishResult.Finished(RunLedgerItems.fromItem(table.get(key).getOrElse(Map.empty)))
      case UpdateOutcome.ConditionFailed(current) =>
        FinishResult.IllegalTransition(current.map(RunLedgerItems.fromItem))
    }
  }

  def annotate(runId: String, stage: String, attributes: Map[String, String]): FinishResult = {
    RunLedgerItems.requireNames(attributes.keys)
    if (attributes.isEmpty) throw new MalformedItem("annotate needs at least one attribute")
    val set: Item = attributes.map { case (k, v) =>
      (RunLedgerItems.AttrPrefix + k) -> (Attr.S(v): Attr)
    }
    updateWhen(runId, stage, RunStatus.Running, set)
  }

  def restate(
      runId: String,
      stage: String,
      expected: RunStatus,
      status: RunStatus,
      counts: Map[String, Long],
      error: Option[String]
  ): FinishResult = {
    if (!expected.isTerminal || !status.isTerminal)
      throw new MalformedItem("restate moves a terminal status to a terminal status")
    RunLedgerItems.requireNames(counts.keys)
    // an empty error text means "no error": fromItem reads it back as None
    val set: Item = Map[String, Attr](
      "status" -> Attr.S(status.wire),
      "finished_at" -> Attr.S(clock().toString),
      "error" -> Attr.S(error.getOrElse(""))
    ) ++ counts.map { case (k, v) => (RunLedgerItems.CountPrefix + k) -> (Attr.N(v): Attr) }
    updateWhen(runId, stage, expected, set)
  }

  private def updateWhen(
      runId: String,
      stage: String,
      expected: RunStatus,
      set: Item
  ): FinishResult = {
    val key = Key(runId, stage)
    table.update(key, set, Map("status" -> Attr.S(expected.wire))) match {
      case UpdateOutcome.Updated =>
        FinishResult.Finished(RunLedgerItems.fromItem(table.get(key).getOrElse(Map.empty)))
      case UpdateOutcome.ConditionFailed(current) =>
        FinishResult.IllegalTransition(current.map(RunLedgerItems.fromItem))
    }
  }

  def get(runId: String, stage: String): Option[LedgerRecord] =
    table.get(Key(runId, stage)).map(RunLedgerItems.fromItem)

  def stages(runId: String, limit: Int): List[LedgerRecord] =
    table.queryPartition(runId, limit).map(RunLedgerItems.fromItem)
}

// ---------------------------------------------------------------------------------------------
// EntityLinkCache: mention_key (HASH)
// ---------------------------------------------------------------------------------------------

/** One Phase 5 assignment, copied as it is (A8, L15). `recordJson` is the original JSONL line. */
final case class EntityLinkEntry(
    mentionKey: String,
    erRunId: String,
    canonicalId: String,
    matchPath: String,
    clusterSize: Long,
    policyVersion: String,
    recordJson: String
)

object EntityLinkEntry {

  /** Parses one line of of the `er-policy-v2` assignments. The mention key is `entityId`, the ER
    * run ID is `provenance.runId`. A missing or wrongly typed field is a [[MalformedItem]].
    */
  def fromAssignmentLine(line: String): EntityLinkEntry = {
    val json =
      try ujson.read(line)
      catch {
        case NonFatal(e) =>
          throw new MalformedItem("assignment line is not JSON: " + e.getMessage)
      }
    def field(o: ujson.Value, name: String): ujson.Value = o match {
      case obj: ujson.Obj =>
        obj.value.getOrElse(name, throw new MalformedItem("assignment has no field " + name))
      case _ => throw new MalformedItem("assignment is not a JSON object")
    }
    def text(v: ujson.Value, name: String): String = v match {
      case ujson.Str(s) if s.nonEmpty => s
      case _ => throw new MalformedItem("assignment field " + name + " is not a non-empty string")
    }
    val size = field(json, "clusterSize") match {
      case ujson.Num(n) if n.isWhole && n >= 0 => n.toLong
      case _ => throw new MalformedItem("assignment field clusterSize is not a whole number")
    }
    EntityLinkEntry(
      text(field(json, "entityId"), "entityId"),
      text(field(field(json, "provenance"), "runId"), "provenance.runId"),
      text(field(json, "canonicalId"), "canonicalId"),
      text(field(json, "matchPath"), "matchPath"),
      size,
      text(field(json, "policyVersion"), "policyVersion"),
      line
    )
  }

  def toItem(e: EntityLinkEntry): Item = Map(
    // mention_key also holds work entities (r4: 888,493 mentions plus 180,817 works); the
    // attribute name is defined by Terraform and stays.
    "mention_key" -> Attr.S(e.mentionKey),
    "er_run_id" -> Attr.S(e.erRunId),
    "canonical_id" -> Attr.S(e.canonicalId),
    "match_path" -> Attr.S(e.matchPath),
    "cluster_size" -> Attr.N(e.clusterSize),
    "policy_version" -> Attr.S(e.policyVersion),
    "record_json" -> Attr.S(e.recordJson)
  )

  def fromItem(i: Item): EntityLinkEntry = EntityLinkEntry(
    Items.requireStr(i, "mention_key"),
    Items.requireStr(i, "er_run_id"),
    Items.requireStr(i, "canonical_id"),
    Items.requireStr(i, "match_path"),
    Items.requireNum(i, "cluster_size"),
    Items.requireStr(i, "policy_version"),
    Items.requireStr(i, "record_json")
  )
}

trait EntityLinkCache {

  /** Bulk write with BatchWriteItem. Items are deterministic, so a reload rewrites identical
    * content. The table-level ER run guard is [[EntityLinkCacheGuard]].
    */
  def putAll(entries: Seq[EntityLinkEntry]): BatchPutResult

  def get(mentionKey: String): Option[EntityLinkEntry]
}

final class TableEntityLinkCache(table: ItemTable) extends EntityLinkCache {
  require(table.schema == TableSchemas.EntityLinkCache, "table is not shaped like EntityLinkCache")

  def putAll(entries: Seq[EntityLinkEntry]): BatchPutResult =
    table.batchPut(entries.map(EntityLinkEntry.toItem))

  def get(mentionKey: String): Option[EntityLinkEntry] =
    table.get(Key(mentionKey)).map(EntityLinkEntry.fromItem)
}

/** What the loader may do with the EntityLinkCache table for one ER run. */
sealed trait GuardDecision
object GuardDecision {

  /** No record yet: this load claimed the table for the ER run. */
  case object Claimed extends GuardDecision

  /** The table is already owned by the same ER run, in this status. */
  final case class OwnedBySameRun(status: RunStatus) extends GuardDecision

  /** The table holds a different ER run. The load is refused. */
  final case class Refused(existingErRunId: String) extends GuardDecision
}

/** Refuses an EntityLinkCache table that holds a different ER run, through one RunLedger record.
  * The record is `run_id = table#EntityLinkCache`, `stage = er-run`, attribute `er_run_id`.
  * Changing the ER run of a populated table is a human action, like clearing the graph.
  */
object EntityLinkCacheGuard {
  val LedgerRunId = "table#EntityLinkCache"
  val Stage = "er-run"

  /** `ledgerRunId` is a parameter only so the bounded AWS integration test can use an `it-` ID. */
  def claim(ledger: RunLedger, erRunId: String, ledgerRunId: String = LedgerRunId): GuardDecision =
    ledger.start(ledgerRunId, Stage, Map("er_run_id" -> erRunId)) match {
      case StartResult.Started(_)              => GuardDecision.Claimed
      case StartResult.AlreadyExists(existing) =>
        val owner = existing.attributes.getOrElse("er_run_id", "")
        if (owner == erRunId) GuardDecision.OwnedBySameRun(existing.status)
        else GuardDecision.Refused(owner)
    }

  /** The record follows the LATEST load (G15): a first load moves it from RUNNING, a reload moves
    * it from whatever the earlier load left (SUCCEEDED or FAILED) to the new result. The
    * `er_run_id` is never changed, only the status, the counts and the error.
    */
  private def settle(
      ledger: RunLedger,
      ledgerRunId: String,
      status: RunStatus,
      counts: Map[String, Long],
      error: Option[String]
  ): FinishResult =
    ledger.finish(ledgerRunId, Stage, status, counts, error) match {
      case FinishResult.IllegalTransition(Some(current)) if current.status.isTerminal =>
        ledger.restate(ledgerRunId, Stage, current.status, status, counts, error)
      case other => other
    }

  def complete(
      ledger: RunLedger,
      counts: Map[String, Long],
      ledgerRunId: String = LedgerRunId
  ): FinishResult = settle(ledger, ledgerRunId, RunStatus.Succeeded, counts, None)

  def fail(ledger: RunLedger, error: String, ledgerRunId: String = LedgerRunId): FinishResult =
    settle(ledger, ledgerRunId, RunStatus.Failed, Map.empty, Some(error))
}

// ---------------------------------------------------------------------------------------------
// QuerySession: session_id (HASH), TTL expires_at (epoch seconds)
// ---------------------------------------------------------------------------------------------

final case class SessionRecord(
    sessionId: String,
    createdAtEpochSec: Long,
    expiresAtEpochSec: Long,
    payloadJson: String
)

sealed trait CreateResult
object CreateResult {
  case object Created extends CreateResult
  case object AlreadyExists extends CreateResult
}

trait QuerySessions {

  /** `attribute_not_exists(session_id)`. */
  def create(session: SessionRecord): CreateResult

  /** Replaces the whole session. Sessions are mutable and disposable. */
  def save(session: SessionRecord): Unit

  /** DynamoDB deletes expired items lazily, so a read filters on `expires_at` itself. */
  def get(sessionId: String): Option[SessionRecord]

  /** Phase 10 (S4). Replaces a session that still exists but has expired (DynamoDB has not purged
    * it yet), and only such a session. The write is conditional on the stored `expires_at` being
    * the value that was read, so of several concurrent callers exactly one gets `true`. `false`: no
    * such item, the item has not expired, or another caller replaced it first. Only for disposable
    * records whose key is reused after their lifetime (idempotency records).
    */
  def replaceIfExpired(session: SessionRecord): Boolean
}

final class TableQuerySessions(table: ItemTable, clock: () => Instant) extends QuerySessions {
  require(table.schema == TableSchemas.QuerySession, "table is not shaped like QuerySession")

  private def toItem(s: SessionRecord): Item = TableQuerySessions.itemOf(s)

  def create(session: SessionRecord): CreateResult = {
    val item = toItem(session)
    table.schema.keyOf(item)
    table.putIfAbsent(item) match {
      case PutOutcome.Created   => CreateResult.Created
      case PutOutcome.Exists(_) => CreateResult.AlreadyExists
    }
  }

  def save(session: SessionRecord): Unit = {
    val item = toItem(session)
    table.schema.keyOf(item)
    table.put(item)
  }

  /** Reads the stored item, and only when it is expired (`expires_at <= now`, as `get` reads it)
    * replaces it with `UpdateItem` conditional on `expires_at` being the value read. Of several
    * concurrent callers one succeeds: the others find another `expires_at` and the condition fails.
    */
  def replaceIfExpired(session: SessionRecord): Boolean = {
    val item = toItem(session)
    val key = table.schema.keyOf(item)
    table.get(key) match {
      case None      => false
      case Some(cur) =>
        val stored = Items.requireNum(cur, "expires_at")
        if (stored > clock().getEpochSecond) false
        else
          table.update(
            key,
            item - table.schema.hashKey,
            Map("expires_at" -> Attr.N(stored))
          ) == UpdateOutcome.Updated
    }
  }

  def get(sessionId: String): Option[SessionRecord] =
    table.get(Key(sessionId)).flatMap { i =>
      val rec = SessionRecord(
        Items.requireStr(i, "session_id"),
        Items.requireNum(i, "created_at"),
        Items.requireNum(i, "expires_at"),
        Items.requireStr(i, "payload")
      )
      if (rec.expiresAtEpochSec <= clock().getEpochSecond) None else Some(rec)
    }
}

object TableQuerySessions {

  /** The stored item of a session. Also used to size-check a payload before it is written. */
  private[storage] def itemOf(s: SessionRecord): Item = {
    if (s.expiresAtEpochSec <= s.createdAtEpochSec)
      throw new MalformedItem("expires_at must be after created_at")
    Map(
      "session_id" -> Attr.S(s.sessionId),
      "created_at" -> Attr.N(s.createdAtEpochSec),
      "expires_at" -> Attr.N(s.expiresAtEpochSec),
      "payload" -> Attr.S(s.payloadJson)
    )
  }
}

// ---------------------------------------------------------------------------------------------
// EvidenceBundle: query_id (HASH) / bundle_id (RANGE), written once
// ---------------------------------------------------------------------------------------------

final case class BundleRecord(
    queryId: String,
    bundleId: String,
    sha256: String,
    createdAt: String,
    bundleJson: String
)

trait EvidenceBundles {

  /** `attribute_not_exists`. The same content again is `Unchanged`, different content `Conflict`.
    */
  def write(bundle: BundleRecord): WriteOnceResult
  def get(queryId: String, bundleId: String): Option[BundleRecord]
  def forQuery(queryId: String, limit: Int): List[BundleRecord]

  // ------------------------------------------------------------------------------------------
  // Phase 10 (S9, R-4): the evidence items of a bundle, readable by evidence ID. The defaults
  // refuse, so a stand-in written before Phase 10 still compiles; `TableEvidenceBundles`
  // overrides them.
  // ------------------------------------------------------------------------------------------

  /** Stores each core `EvidenceItem` once under its evidence ID. Every item is validated and
    * size-checked first, and any bad item fails the whole call with nothing written. Evidence IDs
    * are content-addressed, so many queries may write the same ID: identical content is
    * `Unchanged`, different content (for example other provenance) keeps the first and is reported
    * as `KeptFirst`, never thrown. `queryId` and `bundleId` are recorded on a new item as the place
    * it was first written.
    */
  def writeItems(
      queryId: String,
      bundleId: String,
      items: List[EvidenceItem]
  ): EvidenceItemsResult =
    throw new UnsupportedOperationException("this EvidenceBundles has no evidence-item write")

  /** The stored item with where it was first written. An evidence ID that is not well formed, or
    * not stored, is `None`. A stored payload that is not a valid item for its ID throws
    * [[CorruptRecord]].
    */
  def evidenceItemRecord(evidenceId: String): Option[EvidenceItemRecord] =
    throw new UnsupportedOperationException("this EvidenceBundles has no evidence-item read")

  def evidenceItem(evidenceId: String): Option[EvidenceItem] =
    evidenceItemRecord(evidenceId).map(_.item)
}

final class TableEvidenceBundles(table: ItemTable, clock: () => Instant = () => Instant.now())
    extends EvidenceBundles {
  require(table.schema == TableSchemas.EvidenceBundle, "table is not shaped like EvidenceBundle")

  private def fromItem(i: Item): BundleRecord = BundleRecord(
    Items.requireStr(i, "query_id"),
    Items.requireStr(i, "bundle_id"),
    Items.requireStr(i, "sha256"),
    Items.requireStr(i, "created_at"),
    Items.requireStr(i, "bundle_json")
  )

  def write(bundle: BundleRecord): WriteOnceResult = {
    if (bundle.sha256 != Hashing.sha256Hex(bundle.bundleJson.getBytes("UTF-8")))
      throw new MalformedItem("bundle sha256 is not the SHA-256 of bundleJson")
    if (Ids.isEvidenceId(bundle.queryId))
      throw new MalformedItem("a bundle's query ID cannot be in the evidence-item key space")
    WriteOnce.put(
      table,
      Map(
        "query_id" -> Attr.S(bundle.queryId),
        "bundle_id" -> Attr.S(bundle.bundleId),
        "sha256" -> Attr.S(bundle.sha256),
        "created_at" -> Attr.S(bundle.createdAt),
        "bundle_json" -> Attr.S(bundle.bundleJson)
      ),
      "sha256"
    )
  }

  def get(queryId: String, bundleId: String): Option[BundleRecord] =
    table.get(Key(queryId, bundleId)).map(fromItem)

  def forQuery(queryId: String, limit: Int): List[BundleRecord] =
    table.queryPartition(queryId, limit).map(fromItem)

  // ------------------------------------------------------------------ evidence items (Phase 10)

  private val itemValidator: Validator[EvidenceItem] = implicitly[Validator[EvidenceItem]]

  private def itemJson(item: EvidenceItem): String = upickle.default.write(item)

  private def itemOf(
      item: EvidenceItem,
      json: String,
      queryId: String,
      bundleId: String
  ): Item = Map(
    "query_id" -> Attr.S(item.evidenceId),
    "bundle_id" -> Attr.S(EvidenceItemKeys.SortKey),
    "sha256" -> Attr.S(Hashing.sha256Hex(json.getBytes("UTF-8"))),
    "created_at" -> Attr.S(clock().toString),
    "bundle_json" -> Attr.S(json),
    "first_query_id" -> Attr.S(queryId),
    "first_bundle_id" -> Attr.S(bundleId)
  )

  override def writeItems(
      queryId: String,
      bundleId: String,
      items: List[EvidenceItem]
  ): EvidenceItemsResult = {
    if (queryId == null || queryId.isEmpty) throw new MalformedItem("queryId is empty")
    if (bundleId == null || bundleId.isEmpty) throw new MalformedItem("bundleId is empty")
    if (Ids.isEvidenceId(queryId))
      throw new MalformedItem("a query ID cannot be in the evidence-item key space")
    val errors = items.zipWithIndex.flatMap { case (it, i) =>
      itemValidator.validate(it).map(e => "evidence item " + i + " (" + it.evidenceId + "): " + e)
    }
    if (errors.nonEmpty) throw new MalformedItem(errors.mkString("; "))
    val prepared = items.map { it =>
      val stored = itemOf(it, itemJson(it), queryId, bundleId)
      ItemLimits.check(it.evidenceId, stored)
      it.evidenceId -> stored
    }
    // every item is valid and fits: now write, one conditional put each
    EvidenceItemsResult(prepared.map { case (id, stored) =>
      EvidenceItemWrite(
        id,
        WriteOnce.put(table, stored, "sha256") match {
          case WriteOnceResult.Written        => EvidenceItemOutcome.Written
          case WriteOnceResult.Unchanged      => EvidenceItemOutcome.Unchanged
          case WriteOnceResult.Conflict(e, a) => EvidenceItemOutcome.KeptFirst(e, a)
        }
      )
    })
  }

  override def evidenceItemRecord(evidenceId: String): Option[EvidenceItemRecord] =
    if (evidenceId == null || !Ids.isEvidenceId(evidenceId)) None
    else table.get(Key(evidenceId, EvidenceItemKeys.SortKey)).map(parseItem(evidenceId, _))

  /** Reads one stored item back. Anything that is not a valid item for this ID is a
    * [[CorruptRecord]]. The reasons are fixed texts: the payload is never repeated.
    */
  private def parseItem(id: String, i: Item): EvidenceItemRecord = {
    def corrupt(reasons: String*): Nothing = throw new CorruptRecord(id, reasons.toList)
    def need(name: String): String =
      Items.str(i, name).filter(_.nonEmpty).getOrElse(corrupt("attribute " + name + " is missing"))
    val json = need("bundle_json")
    val sha = need("sha256")
    val created = need("created_at")
    val firstQuery = need("first_query_id")
    val firstBundle = need("first_bundle_id")
    if (sha != Hashing.sha256Hex(json.getBytes("UTF-8")))
      corrupt("sha256 is not the hash of the stored item")
    val item =
      try upickle.default.read[EvidenceItem](json)
      catch { case NonFatal(_) => corrupt("the stored item is not an evidence item") }
    val keyErrors =
      if (item.evidenceId == id) Nil else List("evidenceId does not match the key")
    val errors = keyErrors ++ itemValidator.validate(item)
    if (errors.nonEmpty) corrupt(errors: _*)
    EvidenceItemRecord(item, sha, firstQuery, firstBundle, created)
  }
}

// ---------------------------------------------------------------------------------------------
// ArtifactRegistry: artifact_id (HASH) / version (RANGE), GSI by-run (run_id, artifact_id)
// ---------------------------------------------------------------------------------------------

final case class ArtifactRecord(
    artifactId: String,
    version: String,
    runId: String,
    sha256: String,
    uri: String,
    sizeBytes: Long,
    sourceRef: String
)

trait ArtifactRegistry {

  /** `attribute_not_exists`. The same sha256 again is `Unchanged`, a different one `Conflict`. */
  def register(artifact: ArtifactRecord): WriteOnceResult
  def get(artifactId: String, version: String): Option[ArtifactRecord]

  /** Through the `by-run` index. */
  def byRun(runId: String, limit: Int): List[ArtifactRecord]
}

final class TableArtifactRegistry(table: ItemTable) extends ArtifactRegistry {
  require(
    table.schema == TableSchemas.ArtifactRegistry,
    "table is not shaped like ArtifactRegistry"
  )

  private def fromItem(i: Item): ArtifactRecord = ArtifactRecord(
    Items.requireStr(i, "artifact_id"),
    Items.requireStr(i, "version"),
    Items.requireStr(i, "run_id"),
    Items.requireStr(i, "sha256"),
    Items.requireStr(i, "uri"),
    Items.requireNum(i, "size_bytes"),
    Items.requireStr(i, "source_ref")
  )

  def register(a: ArtifactRecord): WriteOnceResult = {
    if (a.sizeBytes < 0) throw new MalformedItem("sizeBytes is negative")
    WriteOnce.put(
      table,
      Map(
        "artifact_id" -> Attr.S(a.artifactId),
        "version" -> Attr.S(a.version),
        "run_id" -> Attr.S(a.runId),
        "sha256" -> Attr.S(a.sha256),
        "uri" -> Attr.S(a.uri),
        "size_bytes" -> Attr.N(a.sizeBytes),
        "source_ref" -> Attr.S(a.sourceRef)
      ),
      "sha256"
    )
  }

  def get(artifactId: String, version: String): Option[ArtifactRecord] =
    table.get(Key(artifactId, version)).map(fromItem)

  def byRun(runId: String, limit: Int): List[ArtifactRecord] =
    table.queryIndex(TableSchemas.ByRun, runId, limit).map(fromItem)
}

/** Collects the five table-backed ports over five tables. */
final case class DynamoPorts(
    runLedger: RunLedger,
    entityLinkCache: EntityLinkCache,
    querySessions: QuerySessions,
    evidenceBundles: EvidenceBundles,
    artifactRegistry: ArtifactRegistry
)

object DynamoPorts {
  def over(
      runLedger: ItemTable,
      entityLinkCache: ItemTable,
      querySession: ItemTable,
      evidenceBundle: ItemTable,
      artifactRegistry: ItemTable,
      clock: () => Instant
  ): DynamoPorts = DynamoPorts(
    new TableRunLedger(runLedger, clock),
    new TableEntityLinkCache(entityLinkCache),
    new TableQuerySessions(querySession, clock),
    new TableEvidenceBundles(evidenceBundle, clock),
    new TableArtifactRegistry(artifactRegistry)
  )
}
