package org.scholarchain.storage.fake

import org.scholarchain.storage._

import scala.collection.mutable

/** In-memory vector index. Like the service it overwrites an existing key on put and refuses a
  * batch above the batch limit, so the store logic above it must stay within the limits. Distance
  * is cosine distance (1 - cosine similarity), smaller is nearer ([[VectorSearch]], shared with
  * [[FileVectorBackend]]).
  */
class InMemoryVectorBackend(maxBatchVectors: Int = VectorLimits.MaxBatchVectors)
    extends VectorIndexBackend {
  private val indexes = mutable.Map.empty[String, mutable.LinkedHashMap[String, VectorRecord]]

  /** Batches the backend received, in order. For tests. */
  val batchSizes: mutable.ListBuffer[Int] = mutable.ListBuffer.empty

  def getVectors(index: String, keys: Seq[String]): Map[String, VectorMetadata] = synchronized {
    val m = indexes.getOrElse(index, mutable.LinkedHashMap.empty[String, VectorRecord])
    keys.flatMap(k => m.get(k).map(v => k -> v.metadata)).toMap
  }

  def putVectors(index: String, batch: Seq[VectorRecord]): Unit = synchronized {
    if (batch.isEmpty || batch.size > maxBatchVectors)
      throw new IllegalArgumentException(
        "PutVectors takes 1 to " + maxBatchVectors + " vectors, got " + batch.size
      )
    batchSizes += batch.size
    val m = indexes.getOrElseUpdate(index, mutable.LinkedHashMap.empty)
    batch.foreach(v => m(v.key) = v)
  }

  def query(
      index: String,
      vector: IndexedSeq[Float],
      topK: Int,
      filter: Option[MetaFilter]
  ): List[VectorHit] = synchronized {
    val m = indexes.getOrElse(index, mutable.LinkedHashMap.empty[String, VectorRecord])
    VectorSearch.query(m.values, vector, topK, filter)
  }

  def count(index: String): Int = synchronized(indexes.get(index).map(_.size).getOrElse(0))
}
