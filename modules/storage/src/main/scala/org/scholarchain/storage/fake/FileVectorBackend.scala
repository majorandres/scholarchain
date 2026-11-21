package org.scholarchain.storage.fake

import org.scholarchain.storage._

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, StandardOpenOption}
import scala.collection.immutable.ArraySeq
import scala.collection.mutable

/** A vector index that persists under a directory (phase-08 D13): one append-only file
  * `<root>/vectors/<index>.jsonl` per index, one line per put vector. Another process, or a later
  * instance over the same directory, sees the vectors an earlier one wrote, so `EmbedMain run
  * --fake-store <dir>` twice skips the vectors of the first run.
  *
  * Semantics equal [[InMemoryVectorBackend]]: a put overwrites an existing key (the last line of a
  * key wins when the file is read), a batch above `maxBatchVectors` is refused, and a query is by
  * cosine distance with ties broken by key ([[VectorSearch]]).
  *
  * An index is read from its file the first time it is used, then served from memory. Embeddings
  * are held as unboxed float arrays. One writer at a time: two live instances over the same
  * directory do not see each other's later writes. The line of a vector is its key, the two
  * non-filterable pointers, the filterable metadata and the embedding (floats in their shortest
  * decimal form, which reads back to the same float).
  */
final class FileVectorBackend(root: Path, maxBatchVectors: Int = VectorLimits.MaxBatchVectors)
    extends VectorIndexBackend {
  private val dir = root.resolve("vectors")
  private val IndexName = "^[A-Za-z0-9][A-Za-z0-9._-]*$".r
  private val indexes = mutable.Map.empty[String, mutable.LinkedHashMap[String, VectorRecord]]

  private def fileOf(index: String): Path = {
    if (!IndexName.matches(index))
      throw new MalformedItem("vector index name is not a safe file name: " + index)
    dir.resolve(index + ".jsonl")
  }

  private def load(index: String): mutable.LinkedHashMap[String, VectorRecord] =
    indexes.getOrElseUpdate(
      index, {
        val m = mutable.LinkedHashMap.empty[String, VectorRecord]
        val f = fileOf(index)
        if (Files.exists(f)) {
          val br = Files.newBufferedReader(f, StandardCharsets.UTF_8)
          try {
            var n = 0L
            var line = br.readLine()
            while (line != null) {
              n += 1
              if (line.nonEmpty) {
                val v =
                  try FileVectorBackend.fromLine(line)
                  catch {
                    case scala.util.control.NonFatal(_) =>
                      throw new MalformedItem(
                        "vector file " + f.getFileName + " line " + n + " is malformed"
                      )
                  }
                m(v.key) = v
              }
              line = br.readLine()
            }
          } finally br.close()
        }
        m
      }
    )

  def getVectors(index: String, keys: Seq[String]): Map[String, VectorMetadata] = synchronized {
    val m = load(index)
    keys.flatMap(k => m.get(k).map(v => k -> v.metadata)).toMap
  }

  def putVectors(index: String, batch: Seq[VectorRecord]): Unit = synchronized {
    if (batch.isEmpty || batch.size > maxBatchVectors)
      throw new IllegalArgumentException(
        "PutVectors takes 1 to " + maxBatchVectors + " vectors, got " + batch.size
      )
    val m = load(index)
    val text = batch.map(FileVectorBackend.toLine).mkString("", "\n", "\n")
    Files.createDirectories(dir)
    Files.write(
      fileOf(index),
      text.getBytes(StandardCharsets.UTF_8),
      StandardOpenOption.CREATE,
      StandardOpenOption.APPEND
    )
    batch.foreach(v => m(v.key) = v)
  }

  def query(
      index: String,
      vector: IndexedSeq[Float],
      topK: Int,
      filter: Option[MetaFilter]
  ): List[VectorHit] = synchronized {
    VectorSearch.query(load(index).values, vector, topK, filter)
  }

  /** Vectors in the index. For tests and reports. */
  def count(index: String): Int = synchronized(load(index).size)
}

object FileVectorBackend {

  def open(root: Path): FileVectorBackend = new FileVectorBackend(root)

  private[fake] def toLine(v: VectorRecord): String = {
    val filterable = ujson.Obj()
    v.metadata.filterable.toList.sortBy(_._1).foreach { case (k, value) =>
      filterable(k) = value match {
        case MetaValue.Text(s)  => ujson.Str(s)
        case MetaValue.Whole(n) => ujson.Num(n.toDouble)
        case MetaValue.Flag(b)  => ujson.Bool(b)
      }
    }
    val head = ujson.write(
      ujson.Obj(
        "key" -> v.key,
        "textS3Uri" -> v.metadata.textS3Uri,
        "textHash" -> v.metadata.textHash,
        "filterable" -> filterable
      )
    )
    head.dropRight(1) + ",\"embedding\":[" + v.embedding
      .map(f => java.lang.Float.toString(f))
      .mkString(",") + "]}"
  }

  private[fake] def fromLine(line: String): VectorRecord = {
    val j = ujson.read(line)
    val filterable = j("filterable").obj.map {
      case (k, ujson.Str(s))  => k -> (MetaValue.Text(s): MetaValue)
      case (k, ujson.Num(d))  => k -> (MetaValue.Whole(d.toLong): MetaValue)
      case (k, ujson.Bool(b)) => k -> (MetaValue.Flag(b): MetaValue)
      case (k, _)             => throw new MalformedItem("metadata value of " + k + " has no type")
    }.toMap
    val embedding = ArraySeq.unsafeWrapArray(j("embedding").arr.map(_.num.toFloat).toArray)
    VectorRecord(
      j("key").str,
      embedding,
      VectorMetadata(filterable, j("textS3Uri").str, j("textHash").str)
    )
  }
}
