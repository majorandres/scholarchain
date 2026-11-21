package org.scholarchain.storage.fake

import org.scholarchain.storage._

import java.io.InputStream
import java.net.URI
import java.nio.file.{Files, Path, Paths}
import scala.jdk.CollectionConverters._

/** Reads files named by URI: `s3://bucket/key` through an [[ObjectStore]], `file:///abs/path` from
  * the local disk. A plain absolute path is taken as `file://`. The loaders read the Spark export
  * and the ER assignments through it, so the same code runs on local fixtures (`--fake`) and on S3.
  */
final class UriFileSource(objects: ObjectStore) {

  def list(prefixUri: String): List[String] =
    UriFileSource.parse(prefixUri) match {
      case UriFileSource.S3(bucket, key) =>
        objects
          .list(bucket, key, Int.MaxValue)
          .map(e => "s3://" + bucket + "/" + e.key)
          .filterNot(_.endsWith("/"))
          .sorted
      case UriFileSource.Local(path) =>
        if (Files.isRegularFile(path)) List(path.toUri.toString)
        else if (!Files.isDirectory(path)) Nil
        else {
          val s = Files.walk(path)
          try
            s.iterator().asScala.filter(Files.isRegularFile(_)).map(_.toUri.toString).toList.sorted
          finally s.close()
        }
    }

  /** Every file under the prefix with its size in bytes, as `(uri, size)` sorted by URI. A Neptune
    * bulk load reads every object under a prefix, so the loader compares this listing with the
    * manifest before it starts a job.
    */
  def listSized(prefixUri: String): List[(String, Long)] =
    UriFileSource.parse(prefixUri) match {
      case UriFileSource.S3(bucket, key) =>
        objects
          .list(bucket, key, Int.MaxValue)
          .filterNot(_.key.endsWith("/"))
          .map(e => ("s3://" + bucket + "/" + e.key, e.sizeBytes))
          .sortBy(_._1)
      case UriFileSource.Local(path) =>
        if (Files.isRegularFile(path)) List((path.toUri.toString, Files.size(path)))
        else if (!Files.isDirectory(path)) Nil
        else {
          val s = Files.walk(path)
          try
            s.iterator()
              .asScala
              .filter(Files.isRegularFile(_))
              .map(p => (p.toUri.toString, Files.size(p)))
              .toList
              .sortBy(_._1)
          finally s.close()
        }
    }

  def open(uri: String): InputStream =
    UriFileSource.parse(uri) match {
      case UriFileSource.S3(bucket, key) =>
        objects
          .openStream(bucket, key)
          .getOrElse(throw new MalformedItem("object not found: " + uri))
      case UriFileSource.Local(path) =>
        if (!Files.isRegularFile(path)) throw new MalformedItem("file not found: " + uri)
        Files.newInputStream(path)
    }

  def exists(uri: String): Boolean =
    UriFileSource.parse(uri) match {
      case UriFileSource.S3(bucket, key) => objects.head(bucket, key).isDefined
      case UriFileSource.Local(path)     => Files.isRegularFile(path)
    }

  def readText(uri: String): String = {
    val in = open(uri)
    try new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
    finally in.close()
  }
}

object UriFileSource {
  sealed trait Location
  final case class S3(bucket: String, key: String) extends Location
  final case class Local(path: Path) extends Location

  def parse(uri: String): Location =
    if (uri.startsWith("s3://")) {
      val rest = uri.drop(5)
      val i = rest.indexOf('/')
      if (i <= 0) throw new MalformedItem("S3 URI has no key: " + uri)
      S3(rest.take(i), rest.drop(i + 1))
    } else if (uri.startsWith("file:")) Local(Paths.get(new URI(uri)))
    else if (uri.startsWith("/")) Local(Paths.get(uri))
    else throw new MalformedItem("not an s3://, file:// or absolute path URI: " + uri)

  /** The same location as a `file://` or `s3://` URI, with `relative` appended under it. */
  def child(baseUri: String, relative: String): String = {
    val base = if (baseUri.endsWith("/")) baseUri else baseUri + "/"
    parse(base) match {
      case S3(_, _) => base + relative
      case Local(p) => p.resolve(relative).toUri.toString
    }
  }

  /** The directory part of an object or file URI (everything before the last `/`), with a final
    * `/`.
    */
  def parent(uri: String): String = {
    val i = uri.lastIndexOf('/')
    if (i < 0) throw new MalformedItem("URI has no directory: " + uri)
    uri.take(i + 1)
  }

  def normalize(s: String): String =
    if (s.startsWith("s3://") || s.startsWith("file:")) s
    else Paths.get(s).toAbsolutePath.normalize.toUri.toString
}
