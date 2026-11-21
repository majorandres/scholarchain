package org.scholarchain.storage.fake

import org.scholarchain.storage._

import java.nio.file.{FileAlreadyExistsException, Files, Path}
import java.nio.charset.StandardCharsets
import scala.jdk.CollectionConverters._

private[fake] object ObjectChecks {
  def check(bucket: String, key: String): Unit = ObjectKeys.checkLocation(bucket, key)

  /** The shared decision once a key holds an object. */
  def decide(
      bucket: String,
      key: String,
      existingSha: String,
      existingSize: Long,
      attemptedSha: String
  ): ObjectPutResult =
    if (existingSha == attemptedSha)
      ObjectPutResult.Skipped(bucket, key, existingSize, existingSha)
    else ObjectPutResult.Conflict(bucket, key, existingSha, attemptedSha)
}

/** In-memory ObjectStore with the same conditional-write semantics as S3 `If-None-Match: *`. */
final class InMemoryObjectStore extends ObjectStore {
  private final case class Obj(bytes: Array[Byte], meta: ObjectMeta)
  private val objects = scala.collection.mutable.TreeMap.empty[(String, String), Obj]

  def putIfAbsent(
      bucket: String,
      key: String,
      bytes: Array[Byte],
      sourceRef: String
  ): ObjectPutResult = synchronized {
    ObjectChecks.check(bucket, key)
    val sha = ContentHash.sha256(bytes)
    objects.get((bucket, key)) match {
      case None =>
        objects((bucket, key)) = Obj(
          bytes.clone(),
          ObjectMeta(bucket, key, bytes.length.toLong, Some(sha), Some(sourceRef))
        )
        ObjectPutResult.Written(bucket, key, bytes.length.toLong, sha)
      case Some(o) =>
        val existing = o.meta.sha256.getOrElse(ContentHash.sha256(o.bytes))
        ObjectChecks.decide(bucket, key, existing, o.meta.sizeBytes, sha)
    }
  }

  /** Test support: an object written by another writer (EMR), with no `sha256` metadata. */
  def seedForeign(bucket: String, key: String, bytes: Array[Byte]): Unit = synchronized {
    objects((bucket, key)) =
      Obj(bytes.clone(), ObjectMeta(bucket, key, bytes.length.toLong, None, None))
  }

  def head(bucket: String, key: String): Option[ObjectMeta] = synchronized {
    objects.get((bucket, key)).map(_.meta)
  }

  def get(bucket: String, key: String): Option[StoredObject] = synchronized {
    objects.get((bucket, key)).map(o => StoredObject(o.meta, o.bytes.clone()))
  }

  def list(bucket: String, prefix: String, limit: Int): List[ObjectEntry] = synchronized {
    objects
      .collect {
        case ((b, k), o) if b == bucket && k.startsWith(prefix) =>
          ObjectEntry(k, o.meta.sizeBytes)
      }
      .take(limit)
      .toList
  }
}

/** ObjectStore over a directory: `<root>/<bucket>/<key>`, with metadata in `<root>/.meta/<bucket>/
  * <key>.json`. For `LoadMain --fake <dir>`. A key is created by a hard link that fails when the
  * file exists, so the conditional-write semantics hold across runs.
  */
final class FileObjectStore(root: Path) extends ObjectStore {
  private def dataPath(bucket: String, key: String): Path = root.resolve(bucket).resolve(key)
  private def metaPath(bucket: String, key: String): Path =
    root.resolve(".meta").resolve(bucket).resolve(key + ".json")

  private def writeMeta(m: ObjectMeta): Unit = {
    val p = metaPath(m.bucket, m.key)
    Files.createDirectories(p.getParent)
    val json = ujson.write(
      ujson.Obj(
        "sha256" -> m.sha256.getOrElse(""),
        "sourceRef" -> m.sourceRef.getOrElse("")
      )
    )
    Files.write(p, json.getBytes(StandardCharsets.UTF_8))
  }

  private def readMeta(bucket: String, key: String, size: Long): ObjectMeta = {
    val p = metaPath(bucket, key)
    if (Files.exists(p)) {
      val j = ujson.read(new String(Files.readAllBytes(p), StandardCharsets.UTF_8))
      def opt(n: String): Option[String] = Some(j(n).str).filter(_.nonEmpty)
      ObjectMeta(bucket, key, size, opt("sha256"), opt("sourceRef"))
    } else ObjectMeta(bucket, key, size, None, None)
  }

  def putIfAbsent(
      bucket: String,
      key: String,
      bytes: Array[Byte],
      sourceRef: String
  ): ObjectPutResult = synchronized {
    ObjectChecks.check(bucket, key)
    val sha = ContentHash.sha256(bytes)
    val target = dataPath(bucket, key)
    Files.createDirectories(target.getParent)
    val tmp = Files.createTempFile(target.getParent, ".put-", ".tmp")
    try {
      Files.write(tmp, bytes)
      // A hard link fails when the target exists. A rename would silently replace it on Linux.
      Files.createLink(target, tmp)
      writeMeta(ObjectMeta(bucket, key, bytes.length.toLong, Some(sha), Some(sourceRef)))
      ObjectPutResult.Written(bucket, key, bytes.length.toLong, sha)
    } catch {
      case _: FileAlreadyExistsException =>
        val meta = readMeta(bucket, key, Files.size(target))
        val existing = meta.sha256.getOrElse(ContentHash.sha256(Files.readAllBytes(target)))
        ObjectChecks.decide(bucket, key, existing, meta.sizeBytes, sha)
    } finally Files.deleteIfExists(tmp)
  }

  def head(bucket: String, key: String): Option[ObjectMeta] = {
    ObjectChecks.check(bucket, key)
    val p = dataPath(bucket, key)
    if (Files.isRegularFile(p)) Some(readMeta(bucket, key, Files.size(p))) else None
  }

  def get(bucket: String, key: String): Option[StoredObject] =
    head(bucket, key).map(m => StoredObject(m, Files.readAllBytes(dataPath(bucket, key))))

  override def openStream(bucket: String, key: String): Option[java.io.InputStream] = {
    ObjectChecks.check(bucket, key)
    val p = dataPath(bucket, key)
    if (Files.isRegularFile(p)) Some(Files.newInputStream(p)) else None
  }

  def list(bucket: String, prefix: String, limit: Int): List[ObjectEntry] = {
    val base = root.resolve(bucket)
    if (!Files.isDirectory(base)) Nil
    else {
      val stream = Files.walk(base)
      try
        stream
          .iterator()
          .asScala
          .filter(p => Files.isRegularFile(p) && !p.getFileName.toString.startsWith(".put-"))
          .map(p => base.relativize(p).toString.replace('\\', '/'))
          .filter(_.startsWith(prefix))
          .toList
          .sorted
          .take(limit)
          .map(k => ObjectEntry(k, Files.size(dataPath(bucket, k))))
      finally stream.close()
    }
  }
}
