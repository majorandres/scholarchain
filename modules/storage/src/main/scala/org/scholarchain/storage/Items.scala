package org.scholarchain.storage

/** A DynamoDB attribute value. Only the types the five tables use. */
sealed trait Attr
object Attr {
  final case class S(value: String) extends Attr
  final case class N(value: Long) extends Attr
}

object Items {
  type Item = Map[String, Attr]

  def str(item: Item, name: String): Option[String] = item.get(name) match {
    case Some(Attr.S(v)) => Some(v)
    case _               => None
  }

  def num(item: Item, name: String): Option[Long] = item.get(name) match {
    case Some(Attr.N(v)) => Some(v)
    case _               => None
  }

  /** The attribute must be present and a non-empty string. */
  def requireStr(item: Item, name: String): String = str(item, name) match {
    case Some(v) if v.nonEmpty => v
    case Some(_)               => throw new MalformedItem("attribute " + name + " is empty")
    case None => throw new MalformedItem("attribute " + name + " is missing or not a string")
  }

  def requireNum(item: Item, name: String): Long = num(item, name).getOrElse(
    throw new MalformedItem("attribute " + name + " is missing or not a number")
  )
}

import Items.Item

/** Primary key of one item. `range` is present exactly when the table has a sort key. */
final case class Key(hash: String, range: Option[String])

object Key {
  def apply(hash: String): Key = Key(hash, None)
  def apply(hash: String, range: String): Key = Key(hash, Some(range))
}

final case class IndexSchema(name: String, hashKey: String, rangeKey: Option[String])

/** Keys of one table. `logicalName` is the key of Terraform's `tables` variable. */
final case class TableSchema(
    logicalName: String,
    hashKey: String,
    rangeKey: Option[String],
    ttlAttribute: Option[String],
    indexes: List[IndexSchema]
) {

  /** The key of an item. Throws [[MalformedItem]] when a key attribute is missing or empty. */
  def keyOf(item: Item): Key =
    Key(Items.requireStr(item, hashKey), rangeKey.map(r => Items.requireStr(item, r)))

  def index(name: String): IndexSchema = indexes
    .find(_.name == name)
    .getOrElse(throw new MalformedItem("table " + logicalName + " has no index " + name))
}

/** The five table shapes, identical to the defaults of `infra/terraform/modules/dynamodb`. */
object TableSchemas {
  val RunLedger: TableSchema = TableSchema("RunLedger", "run_id", Some("stage"), None, Nil)
  // mention_key also holds work entities: r4 has 888,493 mention assignments plus 180,817 work
  // assignments, 1,069,310 rows in all. The name is fixed by Terraform, so it is not renamed.
  val EntityLinkCache: TableSchema = TableSchema("EntityLinkCache", "mention_key", None, None, Nil)
  val QuerySession: TableSchema =
    TableSchema("QuerySession", "session_id", None, Some("expires_at"), Nil)
  val EvidenceBundle: TableSchema =
    TableSchema("EvidenceBundle", "query_id", Some("bundle_id"), None, Nil)
  val ByRun = "by-run"
  val ArtifactRegistry: TableSchema = TableSchema(
    "ArtifactRegistry",
    "artifact_id",
    Some("version"),
    None,
    List(IndexSchema(ByRun, "run_id", Some("artifact_id")))
  )
  val all: List[TableSchema] =
    List(RunLedger, EntityLinkCache, QuerySession, EvidenceBundle, ArtifactRegistry)
}

sealed trait PutOutcome
object PutOutcome {
  case object Created extends PutOutcome

  /** The key already holds an item. `existing` is that item (read back after the failed condition).
    */
  final case class Exists(existing: Option[Item]) extends PutOutcome
}

sealed trait UpdateOutcome
object UpdateOutcome {
  case object Updated extends UpdateOutcome

  /** The item is absent or an expected attribute differs. `current` is the item as read back. */
  final case class ConditionFailed(current: Option[Item]) extends UpdateOutcome
}

final case class RejectedItem(item: Item, reason: String)

/** Result of a bulk write. `rejected` holds items that were not written, with the reason: a
  * non-transient error, or still unprocessed after `retry.maxAttempts`. Nothing is dropped.
  */
final case class BatchPutResult(written: Int, rejected: List[RejectedItem], unprocessedRetries: Int)

/** One DynamoDB table, reduced to the operations the ports need. The fake and the AWS adapter
  * implement it, and one contract suite proves both behave the same.
  */
trait ItemTable {
  def schema: TableSchema

  /** PutItem with `attribute_not_exists(<hash key>)`. Never overwrites. */
  def putIfAbsent(item: Item): PutOutcome

  /** Unconditional PutItem. Only for mutable or deterministic items (QuerySession). */
  def put(item: Item): Unit

  /** Consistent read of one item. */
  def get(key: Key): Option[Item]

  /** UpdateItem. Requires the item to exist and every attribute in `expect` to equal the given
    * value. Then it sets the attributes in `set`.
    */
  def update(key: Key, set: Item, expect: Item): UpdateOutcome

  /** BatchWriteItem in chunks of at most the configured size. Unconditional puts: DynamoDB cannot
    * attach a condition to an item in a batch. A key that appears twice in one chunk is rejected,
    * as the service does.
    */
  def batchPut(items: Seq[Item]): BatchPutResult

  /** Items of one partition, in sort-key order, at most `limit`. */
  def queryPartition(hashValue: String, limit: Int): List[Item]

  /** Items of one GSI partition, at most `limit`. */
  def queryIndex(index: String, hashValue: String, limit: Int): List[Item]
}
