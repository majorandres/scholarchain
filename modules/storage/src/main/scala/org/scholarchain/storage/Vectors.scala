package org.scholarchain.storage

import scala.collection.mutable.ListBuffer
import scala.util.control.NonFatal

/** A filterable metadata value. */
sealed trait MetaValue
object MetaValue {
  final case class Text(value: String) extends MetaValue
  final case class Whole(value: Long) extends MetaValue
  final case class Flag(value: Boolean) extends MetaValue
}

/** Vector metadata (L9). `filterable` holds compact fields. The long text is never here: it lives
  * in ordinary S3 at `textS3Uri`, and `textHash` is its content hash. `textS3Uri` and `textHash`
  * are the non-filterable keys.
  */
final case class VectorMetadata(
    filterable: Map[String, MetaValue],
    textS3Uri: String,
    textHash: String
) {
  def text(key: String): Option[String] = filterable.get(key) match {
    case Some(MetaValue.Text(v)) => Some(v)
    case _                       => None
  }
  def embeddingModel: Option[String] = text(VectorMetadata.EmbeddingModel)
  def templateVersion: Option[String] = text(VectorMetadata.TemplateVersion)
  def documentType: Option[String] = text(VectorMetadata.DocumentType)
}

object VectorMetadata {
  val DocumentType = "documentType"
  val RunId = "runId"
  val EmbeddingModel = "embeddingModel"

  /** Version of the rendering template that produced the text (phase-08 D3,
    * `researcher-profile@1`). A filterable text key, so no index change is needed. Required on
    * vectors that the embedding queue writes (the queue enforces it). It is not in [[Required]]:
    * vectors of Phase 7 have none.
    */
  val TemplateVersion = "templateVersion"
  val NonFilterable: Set[String] = Set("textS3Uri", "textHash")

  /** Required filterable keys. */
  val Required: List[String] = List(DocumentType, RunId, EmbeddingModel)

  /** Filterable string keys (L9). */
  val TextKeys: Set[String] = Set(
    DocumentType,
    RunId,
    EmbeddingModel,
    TemplateVersion,
    "researcherId",
    "communityId",
    "topicId",
    "institutionId",
    "workId",
    "venueId",
    "source",
    "startResearcherId",
    "endResearcherId"
  )

  /** Filterable whole-number keys (L9). */
  val WholeKeys: Set[String] =
    Set("windowStartYear", "windowEndYear", "year", "pathLength")

  val FilterableKeys: Set[String] = TextKeys ++ WholeKeys

  /** The vector key: `<documentType>:<entityId>:<window>`. */
  def vectorKey(documentType: String, entityId: String, window: String): String =
    documentType + ":" + entityId + ":" + window

  /** Compact JSON of the filterable part, the size the 2 KB limit is checked against. */
  def filterableJson(m: Map[String, MetaValue]): String = {
    val obj = ujson.Obj()
    m.toList.sortBy(_._1).foreach { case (k, v) =>
      obj(k) = v match {
        case MetaValue.Text(s)  => ujson.Str(s)
        case MetaValue.Whole(n) => ujson.Num(n.toDouble)
        case MetaValue.Flag(b)  => ujson.Bool(b)
      }
    }
    ujson.write(obj)
  }
}

final case class VectorRecord(key: String, embedding: IndexedSeq[Float], metadata: VectorMetadata)

final case class VectorHit(key: String, distance: Float, metadata: VectorMetadata)

/** A conjunction of conditions on filterable keys. */
sealed trait MetaFilter
object MetaFilter {
  final case class Eq(key: String, value: MetaValue) extends MetaFilter
  final case class In(key: String, values: List[MetaValue]) extends MetaFilter

  /** Inclusive bounds on a whole-number key, for the year window. */
  final case class Range(key: String, atLeast: Option[Long], atMost: Option[Long])
      extends MetaFilter
  final case class And(clauses: List[MetaFilter]) extends MetaFilter

  def keys(f: MetaFilter): List[String] = f match {
    case Eq(k, _)       => List(k)
    case In(k, _)       => List(k)
    case Range(k, _, _) => List(k)
    case And(cs)        => cs.flatMap(keys)
  }
}

final case class RejectedVector(key: String, reason: String) {

  /** One line of `rejected-vectors.jsonl`. */
  def toJsonLine: String =
    ujson.write(ujson.Obj("key" -> key, "reason" -> reason))
}

final case class ReplacedVector(key: String, reason: String)

/** Outcome of a batch of vectors. Nothing is dropped silently: every input key is in exactly one
  * list.
  *   - rejected: data problems only (an invalid vector, a reused key, a duplicate key in the call).
  *   - failed: a storage failure. The lookup or the put of the key still failed after the retries
  *     (or was not transient). The vector may be absent or, after a partial failure, present. A
  *     caller counts these as failures, never as rejects (phase-08 V-H13). A separate list, not an
  *     exception, so the keys written by earlier batches of the same call stay reported.
  */
final case class VectorPutResult(
    written: List[String],
    skipped: List[String],
    replaced: List[ReplacedVector],
    rejected: List[RejectedVector],
    failed: List[RejectedVector] = Nil
)

trait VectorStore {

  /** Writes vectors into one index. For an existing key with the same `textHash` and
    * `embeddingModel` the vector is skipped. For different text it is rejected ("key reused with
    * different text"), unless `replace` carries a non-empty reason. Invalid vectors are rejected
    * before anything is sent.
    */
  def put(index: String, vectors: Seq[VectorRecord], replace: Option[String]): VectorPutResult

  /** The metadata of the keys that exist in the index, read BEFORE embedding (phase-08 D2), so that
    * an unchanged unit is never sent to the embedding service. Absent keys are absent from the map.
    * Read in batches of `storage.batch.getVectors` with the store's retry policy. A failure that
    * the retries do not clear is thrown: the caller must not treat a failed read as "absent".
    */
  def getMetadata(index: String, keys: Seq[String]): Map[String, VectorMetadata]

  /** Nearest vectors. `filter` may use filterable keys only (checked before sending). */
  def query(
      index: String,
      vector: IndexedSeq[Float],
      topK: Int,
      filter: Option[MetaFilter]
  ): List[VectorHit]
}

/** Service limits that apply to S3 Vectors, from the AWS documentation page
  * `s3-vectors-limitations.html`, fetched 2026-11-19 (phase-07 L14). The dimension comes from
  * configuration.
  */
object VectorLimits {
  val MaxFilterableBytes: Int = 2048
  val MaxMetadataKeys: Int = 50
  val MaxValueChars: Int = 256
  val MaxBatchVectors: Int = 500
  val MaxBatchBytes: Long = 20L * 1024 * 1024
  val MaxTopK: Int = 10000

  // The `GetVectors` key count per call is not a constant here: it is `storage.batch.getVectors`
  // (default 100, validated 1 to StorageConfig.MaxGetVectors; the service limit is UNVERIFIED).
}

/** Checks one vector before it is sent. */
final class VectorValidator(val dimension: Int) {
  import VectorLimits._

  /** Reasons the vector is invalid. Empty means valid. */
  def problems(v: VectorRecord): List[String] = {
    val out = ListBuffer.empty[String]
    val md = v.metadata
    if (v.key.isEmpty) out += "vector key is empty"
    if (v.embedding.size != dimension)
      out += "dimension " + v.embedding.size + " is not " + dimension
    if (v.embedding.exists(f => f.isNaN || f.isInfinite))
      out += "embedding has NaN or infinite values"
    VectorMetadata.Required.foreach { k =>
      if (!md.filterable.contains(k)) out += "missing required metadata key " + k
    }
    md.filterable.foreach { case (k, value) =>
      if (VectorMetadata.NonFilterable.contains(k))
        out += "key " + k + " is non-filterable and must not be in the filterable map"
      else if (!VectorMetadata.FilterableKeys.contains(k)) out += "unknown metadata key " + k
      else
        value match {
          case MetaValue.Text(s) =>
            if (!VectorMetadata.TextKeys.contains(k)) out += "key " + k + " must be a whole number"
            if (s.isEmpty) out += "value of " + k + " is empty"
            if (s.length > MaxValueChars)
              out += "value of " + k + " has " + s.length + " characters, over " + MaxValueChars
          case MetaValue.Whole(_) =>
            if (!VectorMetadata.WholeKeys.contains(k)) out += "key " + k + " must be text"
          case MetaValue.Flag(_) => out += "key " + k + " has a boolean value, which is not allowed"
        }
    }
    if (md.filterable.size + VectorMetadata.NonFilterable.size > MaxMetadataKeys)
      out += "more than " + MaxMetadataKeys + " metadata keys"
    val size = VectorMetadata.filterableJson(md.filterable).getBytes("UTF-8").length
    if (size > MaxFilterableBytes)
      out += "filterable metadata is " + size + " bytes, over " + MaxFilterableBytes
    if (!md.textS3Uri.startsWith("s3://") || md.textS3Uri.length <= "s3://".length)
      out += "textS3Uri is not an s3:// URI"
    if (md.textS3Uri.length > MaxValueChars) out += "textS3Uri is longer than " + MaxValueChars
    if (md.textHash.isEmpty) out += "textHash is empty"
    md.documentType.foreach { dt =>
      if (!v.key.startsWith(dt + ":")) out += "key does not start with <documentType>:"
    }
    out.toList
  }

  /** Reasons the filter is invalid: only filterable keys may be used. */
  def filterProblems(f: MetaFilter): List[String] =
    MetaFilter.keys(f).distinct.collect {
      case k if !VectorMetadata.FilterableKeys.contains(k) =>
        "filter key " + k + " is not filterable"
    }

  /** Estimated request size of one vector: float data plus the JSON of the metadata and the key. An
    * estimate, so a batch stays under the 20 MiB limit with margin.
    */
  def estimatedBytes(v: VectorRecord): Long =
    v.embedding.size.toLong * 4 +
      VectorMetadata.filterableJson(v.metadata.filterable).length +
      v.metadata.textS3Uri.length + v.metadata.textHash.length + v.key.length + 64
}

/** The low-level index operations. The fake and the S3 Vectors adapter (wave 2) implement it. */
trait VectorIndexBackend {

  /** Metadata of the keys that exist. Absent keys are absent from the map. */
  def getVectors(index: String, keys: Seq[String]): Map[String, VectorMetadata]

  /** PutVectors. The service overwrites an existing key. The caller has already decided. */
  def putVectors(index: String, batch: Seq[VectorRecord]): Unit

  def query(
      index: String,
      vector: IndexedSeq[Float],
      topK: Int,
      filter: Option[MetaFilter]
  ): List[VectorHit]
}

/** The [[VectorStore]] logic, written once over a backend: validate, read existing keys, skip or
  * reject, batch, retry transient errors, record rejects.
  */
final class BackedVectorStore(
    backend: VectorIndexBackend,
    indexes: Set[String],
    validator: VectorValidator,
    maxBatchVectors: Int,
    getBatchSize: Int,
    retry: RetryPolicy,
    isTransient: Throwable => Boolean
) extends VectorStore {
  require(
    maxBatchVectors >= 1 && maxBatchVectors <= VectorLimits.MaxBatchVectors,
    "batch size must be 1 to " + VectorLimits.MaxBatchVectors
  )
  require(
    getBatchSize >= 1 && getBatchSize <= org.scholarchain.core.StorageConfig.MaxGetVectors,
    "getBatchSize must be 1 to " + org.scholarchain.core.StorageConfig.MaxGetVectors
  )

  def put(index: String, vectors: Seq[VectorRecord], replace: Option[String]): VectorPutResult = {
    if (!indexes.contains(index)) throw new MalformedItem("unknown vector index: " + index)
    if (replace.exists(_.trim.isEmpty)) throw new MalformedItem("replace needs a non-empty reason")
    val written = ListBuffer.empty[String]
    val skipped = ListBuffer.empty[String]
    val replaced = ListBuffer.empty[ReplacedVector]
    val rejected = ListBuffer.empty[RejectedVector]
    val failed = ListBuffer.empty[RejectedVector]

    // 1. Validate, and collapse repeated keys inside this call.
    val seen = scala.collection.mutable.LinkedHashMap.empty[String, VectorRecord]
    vectors.foreach { v =>
      val problems = validator.problems(v)
      if (problems.nonEmpty) rejected += RejectedVector(v.key, problems.mkString("; "))
      else
        seen.get(v.key) match {
          case None => seen(v.key) = v
          case Some(first)
              if first.metadata.textHash == v.metadata.textHash &&
                first.metadata.embeddingModel == v.metadata.embeddingModel =>
            skipped += v.key
          case Some(_) =>
            rejected += RejectedVector(v.key, "duplicate key in the batch with different text")
        }
    }

    // 2. Read the existing keys. Same text and model: skip. Different text: reject unless replace.
    val existing = scala.collection.mutable.Map.empty[String, VectorMetadata]
    var lookupFailure: Option[String] = None
    seen.keys.grouped(getBatchSize).foreach { keys =>
      if (lookupFailure.isEmpty)
        try existing ++= retry.run(isTransient)(backend.getVectors(index, keys.toSeq))
        catch { case NonFatal(e) => lookupFailure = Some(failureText("lookup", e)) }
    }
    val toWrite = ListBuffer.empty[VectorRecord]
    seen.values.foreach { v =>
      if (lookupFailure.nonEmpty) failed += RejectedVector(v.key, lookupFailure.get)
      else
        existing.get(v.key) match {
          case None => toWrite += v
          case Some(old)
              if old.textHash == v.metadata.textHash &&
                old.embeddingModel == v.metadata.embeddingModel =>
            skipped += v.key
          case Some(old) =>
            replace match {
              case Some(reason) =>
                replaced += ReplacedVector(v.key, reason)
                toWrite += v
              case None =>
                val why =
                  if (old.textHash != v.metadata.textHash) "key reused with different text"
                  else "key reused with a different embedding model"
                rejected += RejectedVector(v.key, why)
            }
        }
    }

    // 3. Batches of at most maxBatchVectors vectors and MaxBatchBytes bytes.
    batches(toWrite.toList).foreach { batch =>
      try {
        retry.run(isTransient)(backend.putVectors(index, batch))
        written ++= batch.map(_.key)
      } catch {
        case NonFatal(e) =>
          val reason = failureText("put", e)
          batch.foreach(v => failed += RejectedVector(v.key, reason))
          replaced --= replaced.filter(r => batch.exists(_.key == r.key))
      }
    }
    VectorPutResult(written.toList, skipped.toList, replaced.toList, rejected.toList, failed.toList)
  }

  def getMetadata(index: String, keys: Seq[String]): Map[String, VectorMetadata] = {
    if (!indexes.contains(index)) throw new MalformedItem("unknown vector index: " + index)
    val out = scala.collection.mutable.Map.empty[String, VectorMetadata]
    keys.distinct.grouped(getBatchSize).foreach { group =>
      out ++= retry.run(isTransient)(backend.getVectors(index, group))
    }
    out.toMap
  }

  private def failureText(what: String, e: Throwable): String = e match {
    case r: RetriesExhausted =>
      "transient failure in " + what + " after " + r.attempts + " attempts"
    case other => "non-transient failure in " + what + ": " + other.getClass.getSimpleName
  }

  private def batches(vs: List[VectorRecord]): List[List[VectorRecord]] = {
    val out = ListBuffer.empty[List[VectorRecord]]
    val cur = ListBuffer.empty[VectorRecord]
    var bytes = 0L
    vs.foreach { v =>
      val b = validator.estimatedBytes(v)
      if (cur.nonEmpty && (cur.size >= maxBatchVectors || bytes + b > VectorLimits.MaxBatchBytes)) {
        out += cur.toList
        cur.clear()
        bytes = 0L
      }
      cur += v
      bytes += b
    }
    if (cur.nonEmpty) out += cur.toList
    out.toList
  }

  def query(
      index: String,
      vector: IndexedSeq[Float],
      topK: Int,
      filter: Option[MetaFilter]
  ): List[VectorHit] = {
    if (!indexes.contains(index)) throw new MalformedItem("unknown vector index: " + index)
    if (topK < 1 || topK > VectorLimits.MaxTopK)
      throw new MalformedItem("topK must be 1 to " + VectorLimits.MaxTopK)
    if (vector.size != validator.dimension)
      throw new MalformedItem("query dimension " + vector.size + " is not " + validator.dimension)
    filter.foreach { f =>
      val p = validator.filterProblems(f)
      if (p.nonEmpty) throw new MalformedItem(p.mkString("; "))
    }
    retry.run(isTransient)(backend.query(index, vector, topK, filter))
  }
}
