package org.scholarchain.storage

import org.scholarchain.core.{BucketsConfig, Hashing}
import upickle.default.{ReadWriter, macroRW, read, write}

import java.nio.charset.StandardCharsets

/** Metadata of one stored object. `sha256` is the `sha256` user metadata (lowercase hex). It is
  * absent only on objects that another writer, such as EMR, created without it. `sourceRef` is the
  * `source-ref` user metadata.
  */
final case class ObjectMeta(
    bucket: String,
    key: String,
    sizeBytes: Long,
    sha256: Option[String],
    sourceRef: Option[String]
)

final case class StoredObject(meta: ObjectMeta, bytes: Array[Byte])

final case class ObjectEntry(key: String, sizeBytes: Long)

/** Result of a write. Objects of a run are immutable: a write never replaces an object. */
sealed trait ObjectPutResult
object ObjectPutResult {

  /** The key was free and the object was written. */
  final case class Written(bucket: String, key: String, sizeBytes: Long, sha256: String)
      extends ObjectPutResult

  /** The key held the same sha256. Nothing was written (idempotent reload). */
  final case class Skipped(bucket: String, key: String, sizeBytes: Long, sha256: String)
      extends ObjectPutResult

  /** The key holds different content. Nothing was written. The caller counts and reports it. */
  final case class Conflict(
      bucket: String,
      key: String,
      existingSha256: String,
      attemptedSha256: String
  ) extends ObjectPutResult
}

/** Ordinary S3, reduced to what the loaders need. There is no delete and no overwrite. */
trait ObjectStore {

  /** Writes `bytes` at `bucket`/`key` with `sha256` and `source-ref` metadata, only if the key is
    * free (`If-None-Match: *`). If the key exists, the same sha256 gives `Skipped` and a different
    * one gives `Conflict`.
    */
  def putIfAbsent(
      bucket: String,
      key: String,
      bytes: Array[Byte],
      sourceRef: String
  ): ObjectPutResult

  def head(bucket: String, key: String): Option[ObjectMeta]

  def get(bucket: String, key: String): Option[StoredObject]

  /** The body as a stream, for objects too large to hold in memory. The caller closes it. */
  def openStream(bucket: String, key: String): Option[java.io.InputStream] =
    get(bucket, key).map(o => new java.io.ByteArrayInputStream(o.bytes))

  /** Keys under `prefix` in key order, at most `limit`. */
  def list(bucket: String, prefix: String, limit: Int): List[ObjectEntry]
}

/** A purpose prefix and the bucket it lives in (`<purpose prefix>/run=<runId>/...`). */
final case class ObjectPurpose(prefix: String, bucketOf: BucketsConfig => String) {
  def bucket(b: BucketsConfig): String = bucketOf(b)
}

object ObjectPurpose {
  val Raw: ObjectPurpose = ObjectPurpose("raw", _.raw)
  val Curated: ObjectPurpose = ObjectPurpose("curated", _.curated)
  val Graph: ObjectPurpose = ObjectPurpose("graph", _.graph)
  val SemanticContext: ObjectPurpose = ObjectPurpose("semantic-context", _.rag)
  val Artifacts: ObjectPurpose = ObjectPurpose("artifacts", _.artifacts)
  val Reports: ObjectPurpose = ObjectPurpose("reports", _.reports)
  val Logs: ObjectPurpose = ObjectPurpose("logs", _.logs)
  val all: List[ObjectPurpose] =
    List(Raw, Curated, Graph, SemanticContext, Artifacts, Reports, Logs)
}

object ObjectKeys {
  private val Segment = "^[A-Za-z0-9._=-]+$".r

  /** A bucket and key a store accepts: no empty bucket, no leading slash, no empty or dot segment,
    * no backslash. Every store implementation checks this before it does anything.
    */
  def checkLocation(bucket: String, key: String): Unit = {
    if (bucket.isEmpty) throw new MalformedItem("bucket is empty")
    if (key.isEmpty || key.startsWith("/") || key.contains("//") || key.contains("\\"))
      throw new MalformedItem("object key is not clean: " + key)
    if (key.split("/").exists(p => p == "." || p == ".."))
      throw new MalformedItem("object key has a dot segment: " + key)
  }

  /** The run directory name. `:` becomes `-`, as in Spark's `run=sc-run-v1-...` directories. */
  def runSegment(runId: String): String = {
    val safe = runId.replace(':', '-')
    if (Segment.matches(safe)) "run=" + safe
    else
      throw new MalformedItem("run ID has characters that are not allowed in an S3 key: " + runId)
  }

  /** The one place where a configured purpose prefix (`storage.prefixes.graph`, `.reports`, for
    * example `graph/`) becomes the single path segment [[runKey]] needs: trailing `/` characters
    * are removed. An empty prefix, or one with an inner `/`, is refused.
    */
  def purposeSegment(configured: String): String = {
    val seg = configured.reverse.dropWhile(_ == '/').reverse
    if (seg.isEmpty || seg.contains("/"))
      throw new MalformedItem(
        "configured purpose prefix must be one segment with an optional trailing /: " + configured
      )
    seg
  }

  /** `<purpose prefix>/run=<runId>/<relative>`. `relative` has no leading slash, no empty segment,
    * no `.` or `..` segment and no backslash.
    */
  def runKey(purposePrefix: String, runId: String, relative: String): String = {
    if (purposePrefix.isEmpty || purposePrefix.contains("/"))
      throw new MalformedItem("purpose prefix must be one non-empty segment: " + purposePrefix)
    val parts = relative.split("/", -1).toList
    if (
      relative.isEmpty || relative.contains("\\") ||
      parts.exists(p => p.isEmpty || p == "." || p == "..")
    ) throw new MalformedItem("relative key is not a clean relative path: " + relative)
    purposePrefix + "/" + runSegment(runId) + "/" + relative
  }
}

final case class ManifestFile(path: String, bytes: Long, sha256: String)
object ManifestFile { implicit val rw: ReadWriter[ManifestFile] = macroRW }

/** The run manifest of one purpose prefix: every object the run holds there, with size and sha256.
  * Deterministic (sorted by path, no clock), so writing it twice is a no-op.
  */
final case class ObjectRunManifest(
    schemaVersion: Int,
    runId: String,
    purpose: String,
    files: List[ManifestFile]
)
object ObjectRunManifest {
  implicit val rw: ReadWriter[ObjectRunManifest] = macroRW
  val SchemaVersion = 1
  val FileName = "run-manifest.json"

  /** The loader's own manifest. It never uses [[FileName]]: on AWS the Spark run root already holds
    * Spark's `run-manifest.json` at that key (phase-07 repair 01, finding 1).
    */
  val LoaderFileName = "loader-run-manifest.json"

  def toJson(m: ObjectRunManifest): String = write(m, indent = 2)

  def fromJson(s: String): ObjectRunManifest = {
    val m =
      try read[ObjectRunManifest](s)
      catch {
        case scala.util.control.NonFatal(e) =>
          throw new MalformedItem("run manifest is malformed: " + e.getMessage)
      }
    if (m.schemaVersion != SchemaVersion)
      throw new MalformedItem("run manifest schemaVersion " + m.schemaVersion + " is not supported")
    m
  }
}

/** Writes the objects of one run under one purpose, counts the outcomes and writes the run
  * manifest. Idempotent: a second pass over the same content writes nothing.
  */
final class RunObjectWriter(
    store: ObjectStore,
    val bucket: String,
    val purposePrefix: String,
    val runId: String
) {
  private val held = scala.collection.mutable.LinkedHashMap.empty[String, ManifestFile]
  private val conflictList = scala.collection.mutable.ListBuffer.empty[ObjectPutResult.Conflict]
  private var writtenCount = 0
  private var skippedCount = 0

  def written: Int = writtenCount
  def skipped: Int = skippedCount
  def conflicts: List[ObjectPutResult.Conflict] = conflictList.toList

  def write(relative: String, bytes: Array[Byte], sourceRef: String): ObjectPutResult = {
    val key = ObjectKeys.runKey(purposePrefix, runId, relative)
    val result = store.putIfAbsent(bucket, key, bytes, sourceRef)
    result match {
      case r: ObjectPutResult.Written =>
        writtenCount += 1
        held(relative) = ManifestFile(relative, r.sizeBytes, r.sha256)
      case r: ObjectPutResult.Skipped =>
        skippedCount += 1
        held(relative) = ManifestFile(relative, r.sizeBytes, r.sha256)
      case c: ObjectPutResult.Conflict =>
        conflictList += c
    }
    result
  }

  def manifest: ObjectRunManifest = ObjectRunManifest(
    ObjectRunManifest.SchemaVersion,
    runId,
    purposePrefix,
    held.values.toList.sortBy(_.path)
  )

  /** Writes the manifest. Refused (Left) when any object of this run conflicted: the run's
    * immutable objects are then not what the caller meant to load.
    */
  def writeManifest(
      sourceRef: String,
      fileName: String = ObjectRunManifest.FileName
  ): Either[List[ObjectPutResult.Conflict], ObjectPutResult] =
    if (conflictList.nonEmpty) Left(conflicts)
    else {
      val bytes = ObjectRunManifest.toJson(manifest).getBytes(StandardCharsets.UTF_8)
      val key = ObjectKeys.runKey(purposePrefix, runId, fileName)
      Right(store.putIfAbsent(bucket, key, bytes, sourceRef))
    }
}

object ContentHash {
  def sha256(bytes: Array[Byte]): String = Hashing.sha256Hex(bytes)
}
