package org.scholarchain.storage.fake

import org.scholarchain.storage._

/** The query semantics of the vector fakes, written once so the in-memory and the file-backed
  * backend cannot drift: cosine distance (1 - cosine similarity, smaller is nearer), ties broken by
  * key, and the metadata filter of [[MetaFilter]].
  */
private[fake] object VectorSearch {

  def query(
      records: Iterable[VectorRecord],
      vector: IndexedSeq[Float],
      topK: Int,
      filter: Option[MetaFilter]
  ): List[VectorHit] =
    records
      .filter(v => filter.forall(matches(v.metadata, _)))
      .map(v => VectorHit(v.key, cosineDistance(vector, v.embedding), v.metadata))
      .toList
      .sortBy(h => (h.distance, h.key))
      .take(topK)

  def matches(md: VectorMetadata, f: MetaFilter): Boolean = f match {
    case MetaFilter.Eq(k, v)         => md.filterable.get(k).contains(v)
    case MetaFilter.In(k, vs)        => md.filterable.get(k).exists(vs.contains)
    case MetaFilter.Range(k, lo, hi) =>
      md.filterable.get(k) match {
        case Some(MetaValue.Whole(n)) => lo.forall(n >= _) && hi.forall(n <= _)
        case _                        => false
      }
    case MetaFilter.And(cs) => cs.forall(matches(md, _))
  }

  def cosineDistance(a: IndexedSeq[Float], b: IndexedSeq[Float]): Float = {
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
