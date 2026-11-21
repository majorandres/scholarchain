package org.scholarchain.storage.aws

import org.scholarchain.storage._
import software.amazon.awssdk.services.dynamodb.DynamoDbClient
import software.amazon.awssdk.services.dynamodb.model.{
  AttributeValue,
  BatchWriteItemRequest,
  ConditionalCheckFailedException,
  GetItemRequest,
  PutItemRequest,
  PutRequest,
  QueryRequest,
  UpdateItemRequest,
  WriteRequest
}
import Items.Item

import scala.collection.mutable.ListBuffer
import scala.jdk.CollectionConverters._
import scala.util.control.NonFatal

/** One DynamoDB table through the SDK. The conditions are:
  *   - `putIfAbsent`: `attribute_not_exists(<hash key>)`. Because the hash key is part of every
  *     primary key, this means the whole key is free.
  *   - `update`: `attribute_exists(<hash key>) AND <attr> = :v` for every expected attribute.
  *   - `batchPut`: none, because BatchWriteItem cannot carry a condition. Items must be
  *     deterministic.
  *
  * Only transient errors (throttling, 5xx, timeouts, and unprocessed batch items) are retried, with
  * the policy of `storage.retry.*`. A `ConditionalCheckFailedException` is an outcome, not an
  * error.
  */
final class DynamoItemTable(
    client: DynamoDbClient,
    val tableName: String,
    val schema: TableSchema,
    batchSize: Int,
    retry: RetryPolicy
) extends ItemTable {
  require(
    batchSize >= 1 && batchSize <= 25,
    "BatchWriteItem takes 1 to 25 items per request, got " + batchSize
  )
  import DynamoItemTable._

  // ------------------------------ requests (public for no-network tests) ----------------------

  def putIfAbsentRequest(item: Item): PutItemRequest = {
    schema.keyOf(item)
    PutItemRequest
      .builder()
      .tableName(tableName)
      .item(toAv(item))
      .conditionExpression("attribute_not_exists(#h)")
      .expressionAttributeNames(Map("#h" -> schema.hashKey).asJava)
      .build()
  }

  def putRequest(item: Item): PutItemRequest = {
    schema.keyOf(item)
    PutItemRequest.builder().tableName(tableName).item(toAv(item)).build()
  }

  def getRequest(key: Key): GetItemRequest =
    GetItemRequest.builder().tableName(tableName).key(keyAv(key)).consistentRead(true).build()

  def updateRequest(key: Key, set: Item, expect: Item): UpdateItemRequest = {
    if (set.isEmpty) throw new MalformedItem("an update needs at least one attribute to set")
    if (set.contains(schema.hashKey) || schema.rangeKey.exists(set.contains))
      throw new MalformedItem("an update cannot change a key attribute")
    val names = scala.collection.mutable.LinkedHashMap[String, String]("#h" -> schema.hashKey)
    val values = scala.collection.mutable.LinkedHashMap.empty[String, AttributeValue]
    val sets = set.toList.sortBy(_._1).zipWithIndex.map { case ((k, v), i) =>
      names("#s" + i) = k; values(":s" + i) = toAv(v); "#s" + i + " = :s" + i
    }
    val conds = expect.toList.sortBy(_._1).zipWithIndex.map { case ((k, v), i) =>
      names("#e" + i) = k; values(":e" + i) = toAv(v); "#e" + i + " = :e" + i
    }
    UpdateItemRequest
      .builder()
      .tableName(tableName)
      .key(keyAv(key))
      .updateExpression("SET " + sets.mkString(", "))
      .conditionExpression((("attribute_exists(#h)") :: conds).mkString(" AND "))
      .expressionAttributeNames(names.asJava)
      .expressionAttributeValues(values.asJava)
      .build()
  }

  def batchRequest(items: Seq[Item]): BatchWriteItemRequest = {
    if (items.isEmpty || items.size > batchSize)
      throw new MalformedItem("a batch has 1 to " + batchSize + " items, got " + items.size)
    val writes = items.map(i => writeRequest(i))
    BatchWriteItemRequest.builder().requestItems(Map(tableName -> writes.asJava).asJava).build()
  }

  private def writeRequest(i: Item): WriteRequest =
    WriteRequest.builder().putRequest(PutRequest.builder().item(toAv(i)).build()).build()

  def queryRequest(
      indexName: Option[String],
      hashAttr: String,
      hashValue: String,
      limit: Int,
      exclusiveStart: Option[java.util.Map[String, AttributeValue]]
  ): QueryRequest = {
    val b = QueryRequest
      .builder()
      .tableName(tableName)
      .keyConditionExpression("#h = :h")
      .expressionAttributeNames(Map("#h" -> hashAttr).asJava)
      .expressionAttributeValues(Map(":h" -> AttributeValue.builder().s(hashValue).build()).asJava)
      .limit(limit)
    indexName match {
      case Some(n) => b.indexName(n) // a GSI cannot be read with a consistent read
      case None    => b.consistentRead(true)
    }
    exclusiveStart.foreach(k => b.exclusiveStartKey(k))
    b.build()
  }

  private def keyAv(key: Key): java.util.Map[String, AttributeValue] = {
    if (key.range.isDefined != schema.rangeKey.isDefined)
      throw new MalformedItem("key does not match the key schema of " + schema.logicalName)
    val m = Map(schema.hashKey -> AttributeValue.builder().s(key.hash).build()) ++
      schema.rangeKey.zip(key.range).map { case (n, v) =>
        n -> AttributeValue.builder().s(v).build()
      }
    m.asJava
  }

  // ------------------------------ operations --------------------------------------------------

  def putIfAbsent(item: Item): PutOutcome = {
    val request = putIfAbsentRequest(item)
    val key = schema.keyOf(item)
    try {
      retry.run(AwsErrors.isTransient)(client.putItem(request))
      PutOutcome.Created
    } catch {
      case _: ConditionalCheckFailedException => PutOutcome.Exists(get(key))
    }
  }

  def put(item: Item): Unit = {
    val request = putRequest(item)
    retry.run(AwsErrors.isTransient)(client.putItem(request))
    ()
  }

  def get(key: Key): Option[Item] = {
    val r = retry.run(AwsErrors.isTransient)(client.getItem(getRequest(key)))
    if (r.hasItem && !r.item().isEmpty) Some(fromAv(r.item())) else None
  }

  def update(key: Key, set: Item, expect: Item): UpdateOutcome = {
    val request = updateRequest(key, set, expect)
    try {
      retry.run(AwsErrors.isTransient)(client.updateItem(request))
      UpdateOutcome.Updated
    } catch {
      case _: ConditionalCheckFailedException => UpdateOutcome.ConditionFailed(get(key))
    }
  }

  def batchPut(items: Seq[Item]): BatchPutResult = {
    items.foreach(schema.keyOf) // malformed items fail the whole call, before any write
    var written = 0
    var retries = 0
    val rejected = ListBuffer.empty[RejectedItem]
    items.grouped(batchSize).foreach { chunk =>
      val slots = chunk.map(i => schema.keyOf(i))
      if (slots.distinct.size != slots.size)
        chunk
          .foreach(i => rejected += RejectedItem(i, "duplicate keys in one BatchWriteItem request"))
      else {
        val (w, rej, r) = writeChunk(chunk)
        written += w; rejected ++= rej; retries += r
      }
    }
    BatchPutResult(written, rejected.toList, retries)
  }

  /** One chunk: send, and resend the unprocessed items with backoff, up to `maxAttempts` sends. */
  private def writeChunk(chunk: Seq[Item]): (Int, List[RejectedItem], Int) = {
    var pending: Seq[Item] = chunk
    var attempt = 1
    var rounds = 0
    var done = false
    var rejected: List[RejectedItem] = Nil
    while (!done) {
      val unprocessed: Seq[Item] =
        try {
          val resp = client.batchWriteItem(batchRequest(pending))
          resp
            .unprocessedItems()
            .asScala
            .get(tableName)
            .map(_.asScala.toSeq.map(w => fromAv(w.putRequest().item())))
            .getOrElse(Nil)
        } catch {
          case NonFatal(t) if AwsErrors.isTransient(t) => pending
          case NonFatal(t)                             =>
            rejected = pending
              .map(i =>
                RejectedItem(i, "not retried: " + t.getClass.getSimpleName + ": " + t.getMessage)
              )
              .toList
            done = true
            Nil
        }
      if (!done) {
        if (unprocessed.isEmpty) { pending = Nil; done = true }
        else if (attempt >= retry.maxAttempts) {
          rejected = unprocessed
            .map(i => RejectedItem(i, "still unprocessed after " + attempt + " attempts"))
            .toList
          pending = Nil
          done = true
        } else {
          retry.backoff(attempt)
          attempt += 1
          rounds += 1
          pending = unprocessed
        }
      }
    }
    (chunk.size - rejected.size, rejected, rounds)
  }

  def queryPartition(hashValue: String, limit: Int): List[Item] =
    queryAll(None, schema.hashKey, hashValue, limit)

  def queryIndex(index: String, hashValue: String, limit: Int): List[Item] =
    queryAll(Some(index), schema.index(index).hashKey, hashValue, limit)

  private def queryAll(
      indexName: Option[String],
      hashAttr: String,
      hashValue: String,
      limit: Int
  ): List[Item] = {
    val out = ListBuffer.empty[Item]
    var start: Option[java.util.Map[String, AttributeValue]] = None
    var more = true
    while (more && out.size < limit) {
      val request = queryRequest(indexName, hashAttr, hashValue, limit - out.size, start)
      val r = retry.run(AwsErrors.isTransient)(client.query(request))
      r.items().asScala.foreach(i => out += fromAv(i))
      more = r.hasLastEvaluatedKey && !r.lastEvaluatedKey().isEmpty
      start = if (more) Some(r.lastEvaluatedKey()) else None
    }
    out.take(limit).toList
  }
}

object DynamoItemTable {
  def toAv(a: Attr): AttributeValue = a match {
    case Attr.S(v) => AttributeValue.builder().s(v).build()
    case Attr.N(v) => AttributeValue.builder().n(v.toString).build()
  }

  def toAv(item: Item): java.util.Map[String, AttributeValue] =
    item.map { case (k, v) => k -> toAv(v) }.asJava

  def fromAv(m: java.util.Map[String, AttributeValue]): Item =
    m.asScala.map { case (k, v) =>
      val a: Attr =
        if (v.s() != null) Attr.S(v.s())
        else if (v.n() != null)
          Attr.N(
            try v.n().toLong
            catch {
              case _: NumberFormatException =>
                throw new MalformedItem("attribute " + k + " is not a whole number")
            }
          )
        else throw new MalformedItem("attribute " + k + " has a type other than S or N")
      k -> a
    }.toMap
}
