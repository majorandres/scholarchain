package org.scholarchain.storage

import org.scholarchain.core.EvidenceItem

import Items.Item

// ---------------------------------------------------------------------------------------------
// Phase 10 wave 1: typed results and errors shared by the evidence-item port and the job and
// idempotency adapters. DynamoDB service limits used here are the ones the work order states
// (400 KB per item); they are not re-verified against the service in this change.
// ---------------------------------------------------------------------------------------------

/** A stored payload that cannot be read back: it is not JSON for the record, the record fails core
  * validation, or it does not belong to its key. `reasons` never repeat the payload text.
  */
final class CorruptRecord(val key: String, val reasons: List[String])
    extends RuntimeException("stored record " + key + " is corrupt: " + reasons.mkString("; "))

/** An item that would be larger than DynamoDB's item limit. Nothing was written. */
final class ItemTooLarge(val key: String, val bytes: Long, val limit: Long)
    extends RuntimeException(
      "item " + key + " is " + bytes + " bytes, over the " + limit + " byte item limit"
    )

object ItemLimits {

  /** DynamoDB's maximum item size, 400 KB (the figure of the Phase 10 work order). */
  val MaxItemBytes: Long = 400L * 1024L

  /** An estimate of the item size: the UTF-8 bytes of every attribute name and string value, and 21
    * bytes for each number (the documented upper bound of a number's size is not re-verified here;
    * the constant is a deliberately generous allowance).
    */
  def sizeOf(item: Item): Long =
    item.iterator.map { case (name, v) =>
      name.getBytes("UTF-8").length.toLong + (v match {
        case Attr.S(s) => s.getBytes("UTF-8").length.toLong
        case Attr.N(_) => 21L
      })
    }.sum

  /** Throws [[ItemTooLarge]] when the item is over the limit. */
  def check(key: String, item: Item): Unit = {
    val n = sizeOf(item)
    if (n > MaxItemBytes) throw new ItemTooLarge(key, n, MaxItemBytes)
  }
}

/** What a typed read of a stored record found. */
sealed trait RecordLookup[+A]
object RecordLookup {
  final case class Found[A](record: A) extends RecordLookup[A]
  case object Absent extends RecordLookup[Nothing]
  final case class Corrupt(reasons: List[String]) extends RecordLookup[Nothing]
}

// ------------------------------------------------------------------------ evidence items

/** Where an evidence item lives in the EvidenceBundle table (`query_id` HASH, `bundle_id` RANGE, no
  * Terraform change). The hash key is the evidence ID itself (`sc-evidence:v1:<64 hex>`), the sort
  * key is the constant [[SortKey]]. An audit item has a query ID (`sc-query:v1:...`) as its hash
  * key, so the two key spaces cannot collide, and one evidence ID is one item however many queries
  * cite it. The write is write-once (`attribute_not_exists`), with no TTL.
  */
object EvidenceItemKeys {
  val SortKey: String = "item#v1"
}

/** One stored evidence item with where it was first written. `sha256` is the hash of its JSON. */
final case class EvidenceItemRecord(
    item: EvidenceItem,
    sha256: String,
    firstQueryId: String,
    firstBundleId: String,
    createdAt: String
)

sealed trait EvidenceItemOutcome
object EvidenceItemOutcome {

  /** The evidence ID was new: this write stored it. */
  case object Written extends EvidenceItemOutcome

  /** The evidence ID was stored before with the same content. Nothing changed. */
  case object Unchanged extends EvidenceItemOutcome

  /** The evidence ID was stored before with different content (for example other provenance). The
    * first item is kept and nothing was written.
    */
  final case class KeptFirst(existingSha256: String, attemptedSha256: String)
      extends EvidenceItemOutcome
}

final case class EvidenceItemWrite(evidenceId: String, outcome: EvidenceItemOutcome)

final case class EvidenceItemsResult(writes: List[EvidenceItemWrite]) {
  def written: Int = writes.count(_.outcome == EvidenceItemOutcome.Written)
  def unchanged: Int = writes.count(_.outcome == EvidenceItemOutcome.Unchanged)
  def keptFirst: List[EvidenceItemWrite] =
    writes.filter(_.outcome.isInstanceOf[EvidenceItemOutcome.KeptFirst])
}

// ------------------------------------------------------------------------ jobs and idempotency

sealed trait JobUpdateResult
object JobUpdateResult {

  /** The job was replaced (or was already exactly this record). */
  case object Updated extends JobUpdateResult

  /** There is no such (unexpired) job. */
  case object NotFound extends JobUpdateResult

  /** The stored job is SUCCEEDED or FAILED and the new record is not the same record: a finished
    * job is never replaced. `current` is the stored job.
    */
  final case class TerminalKept(current: org.scholarchain.core.JobRecord) extends JobUpdateResult
}

sealed trait ClaimResult
object ClaimResult {

  /** This call created the record: the caller owns the request. */
  case object Claimed extends ClaimResult

  /** A record already holds this key: the caller replays it or reports a conflict. */
  final case class Existing(record: org.scholarchain.core.IdempotencyRecord) extends ClaimResult
}
