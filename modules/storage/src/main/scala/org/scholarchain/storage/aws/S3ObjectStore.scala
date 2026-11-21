package org.scholarchain.storage.aws

import org.scholarchain.storage._
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.{
  GetObjectRequest,
  HeadObjectRequest,
  ListObjectsV2Request,
  PutObjectRequest,
  S3Exception
}

import scala.collection.mutable.ListBuffer
import scala.jdk.CollectionConverters._

/** Ordinary S3 through the SDK. A write is `PutObject` with `If-None-Match: *`, so it never
  * replaces an object. On `412 Precondition Failed` the existing object's `sha256` metadata
  * decides: same content is `Skipped`, different content is `Conflict`. Only transient errors are
  * retried (the SDK's own retries are off, see [[AwsClients]]). A retry after a timed-out write
  * that did succeed gets 412 and then reads back as `Skipped`.
  */
final class S3ObjectStore(client: S3Client, retry: RetryPolicy) extends ObjectStore {
  import S3ObjectStore._

  def putIfAbsent(
      bucket: String,
      key: String,
      bytes: Array[Byte],
      sourceRef: String
  ): ObjectPutResult = {
    ObjectKeys.checkLocation(bucket, key)
    val sha = ContentHash.sha256(bytes)
    val request = putRequest(bucket, key, bytes.length.toLong, sha, sourceRef)
    try {
      retry.run(AwsErrors.isTransient)(client.putObject(request, RequestBody.fromBytes(bytes)))
      ObjectPutResult.Written(bucket, key, bytes.length.toLong, sha)
    } catch {
      case e: S3Exception if e.statusCode() == PreconditionFailed =>
        val existing = existingSha(bucket, key)
        if (existing._1 == sha) ObjectPutResult.Skipped(bucket, key, existing._2, sha)
        else ObjectPutResult.Conflict(bucket, key, existing._1, sha)
    }
  }

  /** The sha256 of the object that is there, and its size. Falls back to hashing the body when the
    * object has no `sha256` metadata (written by another writer, for example EMR).
    */
  private def existingSha(bucket: String, key: String): (String, Long) = {
    val meta = head(bucket, key).getOrElse(
      throw new IllegalStateException("S3 answered 412 but " + key + " is not there")
    )
    meta.sha256 match {
      case Some(s) => (s, meta.sizeBytes)
      case None    =>
        val body = get(bucket, key).get.bytes
        (ContentHash.sha256(body), body.length.toLong)
    }
  }

  def head(bucket: String, key: String): Option[ObjectMeta] =
    try {
      val r = retry.run(AwsErrors.isTransient)(client.headObject(headRequest(bucket, key)))
      val md = r.metadata().asScala
      Some(ObjectMeta(bucket, key, r.contentLength(), md.get(Sha256Meta), md.get(SourceRefMeta)))
    } catch {
      case e: S3Exception if e.statusCode() == NotFound => None
    }

  def get(bucket: String, key: String): Option[StoredObject] =
    try {
      val r = retry.run(AwsErrors.isTransient)(
        client.getObjectAsBytes(GetObjectRequest.builder().bucket(bucket).key(key).build())
      )
      val md = r.response().metadata().asScala
      val bytes = r.asByteArray()
      Some(
        StoredObject(
          ObjectMeta(bucket, key, bytes.length.toLong, md.get(Sha256Meta), md.get(SourceRefMeta)),
          bytes
        )
      )
    } catch {
      case e: S3Exception if e.statusCode() == NotFound => None
    }

  /** Opening is retried when transient. A failure while the stream is read is not (the caller
    * starts again from the beginning).
    */
  override def openStream(bucket: String, key: String): Option[java.io.InputStream] =
    try
      Some(
        retry.run(AwsErrors.isTransient)(
          client.getObject(GetObjectRequest.builder().bucket(bucket).key(key).build())
        )
      )
    catch {
      case e: S3Exception if e.statusCode() == NotFound => None
    }

  def list(bucket: String, prefix: String, limit: Int): List[ObjectEntry] = {
    val out = ListBuffer.empty[ObjectEntry]
    var token: Option[String] = None
    var more = true
    while (more && out.size < limit) {
      val builder = ListObjectsV2Request
        .builder()
        .bucket(bucket)
        .prefix(prefix)
        .maxKeys(math.min(limit - out.size, 1000))
      token.foreach(t => builder.continuationToken(t))
      val resp = retry.run(AwsErrors.isTransient)(client.listObjectsV2(builder.build()))
      resp.contents().asScala.foreach(o => out += ObjectEntry(o.key(), o.size()))
      more = resp.isTruncated
      token = Option(resp.nextContinuationToken())
    }
    out.toList
  }
}

object S3ObjectStore {
  val Sha256Meta = "sha256"
  val SourceRefMeta = "source-ref"
  private val PreconditionFailed = 412
  private val NotFound = 404

  /** S3 user metadata travels in HTTP headers: printable ASCII only. */
  private def checkMetadataValue(name: String, v: String): Unit =
    if (v.isEmpty || v.length > 1024 || v.exists(c => c < 0x20 || c > 0x7e))
      throw new MalformedItem(name + " must be 1 to 1024 printable ASCII characters")

  /** The request the adapter sends. Public so tests can inspect it without a network. */
  def putRequest(
      bucket: String,
      key: String,
      length: Long,
      sha256: String,
      sourceRef: String
  ): PutObjectRequest = {
    checkMetadataValue("source-ref", sourceRef)
    PutObjectRequest
      .builder()
      .bucket(bucket)
      .key(key)
      .ifNoneMatch("*")
      .contentLength(length)
      .metadata(Map(Sha256Meta -> sha256, SourceRefMeta -> sourceRef).asJava)
      .build()
  }

  def headRequest(bucket: String, key: String): HeadObjectRequest =
    HeadObjectRequest.builder().bucket(bucket).key(key).build()
}
