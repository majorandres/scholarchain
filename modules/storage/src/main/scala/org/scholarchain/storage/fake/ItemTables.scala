package org.scholarchain.storage.fake

import org.scholarchain.storage._
import Items.Item

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, StandardOpenOption}
import scala.collection.mutable

/** One item as one JSON line: `{"name":{"S":"..."},"count":{"N":"12"}}`. */
object ItemJson {
  def toLine(item: Item): String = {
    val o = ujson.Obj()
    item.toList.sortBy(_._1).foreach { case (k, v) =>
      o(k) = v match {
        case Attr.S(s) => ujson.Obj("S" -> s)
        case Attr.N(n) => ujson.Obj("N" -> n.toString)
      }
    }
    ujson.write(o)
  }

  def fromLine(line: String): Item =
    ujson
      .read(line)
      .obj
      .toList
      .map { case (k, v) =>
        val o = v.obj
        val a: Attr =
          if (o.contains("S")) Attr.S(o("S").str)
          else if (o.contains("N")) Attr.N(o("N").str.toLong)
          else throw new MalformedItem("item attribute " + k + " is neither S nor N")
        k -> a
      }
      .toMap
}

/** In-memory DynamoDB table with the semantics the ports rely on: `attribute_not_exists` puts,
  * conditional updates, BatchWriteItem chunks of at most `batchSize` that reject a repeated key,
  * and partition and GSI queries. `sink` is called with every item that is stored, so a file-backed
  * table can persist them. TTL items are not removed (DynamoDB removes them lazily too).
  */
class InMemoryItemTable(
    val schema: TableSchema,
    batchSize: Int,
    sink: Seq[Item] => Unit = _ => (),
    initial: Seq[Item] = Nil
) extends ItemTable {
  require(
    batchSize >= 1 && batchSize <= 25,
    "BatchWriteItem takes 1 to 25 items per request, got " + batchSize
  )

  private type K = (String, String)
  private val items = mutable.TreeMap.empty[K, Item]
  initial.foreach(i => items(slot(schema.keyOf(i))) = i)

  private def slot(k: Key): K = (k.hash, k.range.getOrElse(""))

  def putIfAbsent(item: Item): PutOutcome = synchronized {
    val key = schema.keyOf(item)
    items.get(slot(key)) match {
      case Some(existing) => PutOutcome.Exists(Some(existing))
      case None           =>
        items(slot(key)) = item
        sink(Seq(item))
        PutOutcome.Created
    }
  }

  def put(item: Item): Unit = synchronized {
    val key = schema.keyOf(item)
    items(slot(key)) = item
    sink(Seq(item))
  }

  def get(key: Key): Option[Item] = synchronized {
    if (key.range.isDefined != schema.rangeKey.isDefined)
      throw new MalformedItem("key does not match the table's key schema")
    items.get(slot(key))
  }

  def update(key: Key, set: Item, expect: Item): UpdateOutcome = synchronized {
    if (set.contains(schema.hashKey) || schema.rangeKey.exists(set.contains))
      throw new MalformedItem("an update cannot change a key attribute")
    items.get(slot(key)) match {
      case Some(cur) if expect.forall { case (k, v) => cur.get(k).contains(v) } =>
        val next = cur ++ set
        items(slot(key)) = next
        sink(Seq(next))
        UpdateOutcome.Updated
      case other => UpdateOutcome.ConditionFailed(other)
    }
  }

  def batchPut(batch: Seq[Item]): BatchPutResult = synchronized {
    var written = 0
    val rejected = mutable.ListBuffer.empty[RejectedItem]
    batch.foreach(schema.keyOf) // malformed items fail the whole call, before any write
    batch.grouped(batchSize).foreach { chunk =>
      val keys = chunk.map(i => slot(schema.keyOf(i)))
      if (keys.distinct.size != keys.size)
        chunk
          .foreach(i => rejected += RejectedItem(i, "duplicate keys in one BatchWriteItem request"))
      else {
        chunk.foreach(i => items(slot(schema.keyOf(i))) = i)
        sink(chunk)
        written += chunk.size
      }
    }
    BatchPutResult(written, rejected.toList, 0)
  }

  def queryPartition(hashValue: String, limit: Int): List[Item] = synchronized {
    items.iterator.collect { case ((h, _), i) if h == hashValue => i }.take(limit).toList
  }

  def queryIndex(index: String, hashValue: String, limit: Int): List[Item] = synchronized {
    val ix = schema.index(index)
    items.values
      .filter(i => Items.str(i, ix.hashKey).contains(hashValue))
      .toList
      .sortBy(i => ix.rangeKey.flatMap(r => Items.str(i, r)).getOrElse(""))
      .take(limit)
  }

  def size: Int = synchronized(items.size)

  def all: List[Item] = synchronized(items.values.toList)
}

/** DynamoDB table over one append-only file `<dir>/<logical name>.jsonl`, with the same semantics
  * as [[InMemoryItemTable]]. Only an index of key to (offset, length) is kept in memory, so the
  * 888k EntityLinkCache items of the real export (about 450 MB of JSON) do not sit in the heap.
  * Every stored item is appended as one line. On open the lines are replayed and the last line of a
  * key wins. A line is at most 16 MiB (DynamoDB's own item limit is 400 KB).
  */
final class FileBackedItemTable(val schema: TableSchema, batchSize: Int, file: Path)
    extends ItemTable {
  require(
    batchSize >= 1 && batchSize <= 25,
    "BatchWriteItem takes 1 to 25 items per request, got " + batchSize
  )

  private type K = (String, String)
  private val LenBits = 24
  private val LenMask = (1L << LenBits) - 1
  private val index = mutable.HashMap.empty[K, Long]
  private var end = 0L
  private val channel: FileChannel = {
    Files.createDirectories(file.getParent)
    FileChannel.open(
      file,
      StandardOpenOption.CREATE,
      StandardOpenOption.READ,
      StandardOpenOption.WRITE
    )
  }
  replay()

  private def slot(k: Key): K = (k.hash, k.range.getOrElse(""))

  private def replay(): Unit = {
    val in = new java.io.BufferedInputStream(Files.newInputStream(file), 1 << 16)
    try {
      val line = new java.io.ByteArrayOutputStream(1024)
      var offset = 0L
      var lineStart = 0L
      var c = in.read()
      while (c != -1) {
        offset += 1
        if (c == '\n') {
          if (line.size > 0) {
            val item = ItemJson.fromLine(new String(line.toByteArray, StandardCharsets.UTF_8))
            index(slot(schema.keyOf(item))) = pack(lineStart, line.size)
          }
          line.reset()
          lineStart = offset
        } else line.write(c)
        c = in.read()
      }
      end = offset
    } finally in.close()
  }

  private def pack(offset: Long, len: Int): Long = {
    if (len.toLong > LenMask) throw new MalformedItem("item line is longer than 16 MiB")
    (offset << LenBits) | len.toLong
  }

  private def read(packed: Long): Item = {
    val len = (packed & LenMask).toInt
    val offset = packed >>> LenBits
    val bb = ByteBuffer.allocate(len)
    var pos = offset
    while (bb.hasRemaining) {
      val n = channel.read(bb, pos)
      if (n < 0) throw new java.io.EOFException("table file is shorter than its index")
      pos += n
    }
    ItemJson.fromLine(new String(bb.array(), StandardCharsets.UTF_8))
  }

  /** Appends the items as lines and indexes them, in one write. */
  private def append(items: Seq[Item]): Unit = {
    val out = new java.io.ByteArrayOutputStream
    val packs = items.map { i =>
      val bytes = ItemJson.toLine(i).getBytes(StandardCharsets.UTF_8)
      val p = pack(end + out.size, bytes.length)
      out.write(bytes)
      out.write('\n')
      (schema.keyOf(i), p)
    }
    val bb = ByteBuffer.wrap(out.toByteArray)
    var pos = end
    while (bb.hasRemaining) pos += channel.write(bb, pos)
    end = pos
    packs.foreach { case (k, p) => index(slot(k)) = p }
  }

  def putIfAbsent(item: Item): PutOutcome = synchronized {
    val key = schema.keyOf(item)
    index.get(slot(key)) match {
      case Some(p) => PutOutcome.Exists(Some(read(p)))
      case None    => append(Seq(item)); PutOutcome.Created
    }
  }

  def put(item: Item): Unit = synchronized {
    schema.keyOf(item)
    append(Seq(item))
  }

  def get(key: Key): Option[Item] = synchronized {
    if (key.range.isDefined != schema.rangeKey.isDefined)
      throw new MalformedItem("key does not match the table's key schema")
    index.get(slot(key)).map(read)
  }

  def update(key: Key, set: Item, expect: Item): UpdateOutcome = synchronized {
    if (set.contains(schema.hashKey) || schema.rangeKey.exists(set.contains))
      throw new MalformedItem("an update cannot change a key attribute")
    index.get(slot(key)).map(read) match {
      case Some(cur) if expect.forall { case (k, v) => cur.get(k).contains(v) } =>
        append(Seq(cur ++ set))
        UpdateOutcome.Updated
      case other => UpdateOutcome.ConditionFailed(other)
    }
  }

  def batchPut(batch: Seq[Item]): BatchPutResult = synchronized {
    var written = 0
    val rejected = mutable.ListBuffer.empty[RejectedItem]
    batch.foreach(schema.keyOf) // malformed items fail the whole call, before any write
    batch.grouped(batchSize).foreach { chunk =>
      val keys = chunk.map(i => slot(schema.keyOf(i)))
      if (keys.distinct.size != keys.size)
        chunk
          .foreach(i => rejected += RejectedItem(i, "duplicate keys in one BatchWriteItem request"))
      else {
        append(chunk)
        written += chunk.size
      }
    }
    BatchPutResult(written, rejected.toList, 0)
  }

  def queryPartition(hashValue: String, limit: Int): List[Item] = synchronized {
    index.toList
      .collect { case ((h, r), p) if h == hashValue => (r, p) }
      .sortBy(_._1)
      .take(limit)
      .map { case (_, p) => read(p) }
  }

  def queryIndex(indexName: String, hashValue: String, limit: Int): List[Item] = synchronized {
    val ix = schema.index(indexName)
    index.values.iterator
      .map(read)
      .filter(i => Items.str(i, ix.hashKey).contains(hashValue))
      .toList
      .sortBy(i => ix.rangeKey.flatMap(r => Items.str(i, r)).getOrElse(""))
      .take(limit)
  }

  def size: Int = synchronized(index.size)

  def close(): Unit = channel.close()
}

object FileItemTable {

  /** Opens (or creates) the table file `<dir>/<logical name>.jsonl`. */
  def open(schema: TableSchema, batchSize: Int, dir: Path): FileBackedItemTable =
    new FileBackedItemTable(schema, batchSize, dir.resolve(schema.logicalName + ".jsonl"))
}
