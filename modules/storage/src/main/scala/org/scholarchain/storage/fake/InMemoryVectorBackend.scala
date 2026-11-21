package org.scholarchain.storage.fake

import org.scholarchain.storage._

import scala.collection.mutable

/** In-memory vector index. Like the service it overwrites an existing key on put and refuses a
  * batch above the batch limit, so the store logic above it must stay within the limits. Distance
  * is cosine distance (1 - cosine similarity), smaller is nearer.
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
    m.values
      .filter(v => filter.forall(matches(v.metadata, _)))
      .map(v => VectorHit(v.key, cosineDistance(vector, v.embedding), v.metadata))
      .toList
      .sortBy(h => (h.distance, h.key))
      .take(topK)
  }

  def count(index: String): Int = synchronized(indexes.get(index).map(_.size).getOrElse(0))

  private def matches(md: VectorMetadata, f: MetaFilter): Boolean = f match {
    case MetaFilter.Eq(k, v)         => md.filterable.get(k).contains(v)
    case MetaFilter.In(k, vs)        => md.filterable.get(k).exists(vs.contains)
    case MetaFilter.Range(k, lo, hi) =>
      md.filterable.get(k) match {
        case Some(MetaValue.Whole(n)) => lo.forall(n >= _) && hi.forall(n <= _)
        case _                        => false
      }
    case MetaFilter.And(cs) => cs.forall(matches(md, _))
  }

  private def cosineDistance(a: IndexedSeq[Float], b: IndexedSeq[Float]): Float = {
    var dot = 0.0
    var na = 0.0
    var nb = 0.0
    var i = 0
    while (i < a.size && i < b.size) {
      dot += a(i).toDouble * b(i)
      na += a(i).toDouble * a(i)
      nb += b(i).toDouble * b(i)
      i += 1
    }
    if (na == 0.0 || nb == 0.0) 1.0f else (1.0 - dot / (math.sqrt(na) * math.sqrt(nb))).toFloat
  }
}
