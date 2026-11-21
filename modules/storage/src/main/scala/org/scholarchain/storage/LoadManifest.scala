package org.scholarchain.storage

import org.scholarchain.storage.fake.{Csv, UriFileSource}

import java.security.MessageDigest
import scala.collection.mutable.ListBuffer
import scala.util.control.NonFatal

/** One file of the Spark export, as `load-manifest.json` lists it. `path` is relative to the run
  * root. `rows` counts data rows (a CSV header is not a row).
  */
final case class ManifestEntry(
    path: String,
    format: String,
    kind: String,
    label: String,
    rows: Long,
    bytes: Long,
    sha256: String
)

/** The Phase 6 export manifest, schemaVersion 2 (phase-07 L1, L6). Only version 2 is accepted: the
  * legacy version 1 lists a `neptune/` directory with `String[]` columns, which must never load.
  * Only CSV and JSONL files are accepted (L2: storage reads no Parquet).
  */
final case class LoadManifest(
    runId: String,
    exportVersion: String,
    graphVersion: String,
    metricVersion: String,
    datasetSnapshot: String,
    supportingWorkIdsInline: Int,
    evidenceShards: Int,
    neptuneLoadOrder: List[String],
    neptune: List[ManifestEntry],
    s3: List[ManifestEntry],
    semanticUnits: List[ManifestEntry],
    labelRows: Map[String, Long],
    notExported: List[String]
) {
  def vertexFiles: List[ManifestEntry] = neptune.filter(_.kind == "vertex")
  def edgeFiles: List[ManifestEntry] = neptune.filter(_.kind == "edge")
  def allFiles: List[ManifestEntry] = neptune ++ s3 ++ semanticUnits
}

object LoadManifest {
  val SupportedSchemaVersion = 2
  val FileName = "load-manifest.json"

  private def fail(msg: String): Nothing = throw new MalformedItem("load manifest: " + msg)

  private type Fields = upickle.core.LinkedHashMap[String, ujson.Value]

  private def obj(v: ujson.Value, what: String): Fields =
    v match {
      case o: ujson.Obj => o.value
      case _            => fail(what + " is not an object")
    }

  private def str(o: Fields, n: String): String =
    o.get(n) match {
      case Some(ujson.Str(s)) if s.nonEmpty => s
      case _                                => fail("field " + n + " is missing or not a string")
    }

  private def whole(o: Fields, n: String): Long =
    o.get(n) match {
      case Some(ujson.Num(d)) if d.isWhole && d >= 0 => d.toLong
      case _ => fail("field " + n + " is missing or not a whole number")
    }

  private val Sha = "^[0-9a-f]{64}$".r

  private def entry(v: ujson.Value): ManifestEntry = {
    val o = obj(v, "a file entry")
    val e = ManifestEntry(
      str(o, "path"),
      str(o, "format"),
      str(o, "kind"),
      str(o, "label"),
      whole(o, "rows"),
      whole(o, "bytes"),
      str(o, "sha256")
    )
    if (!Sha.matches(e.sha256)) fail("sha256 of " + e.path + " is not 64 lowercase hex digits")
    if (e.format != "CSV" && e.format != "JSONL")
      fail("file " + e.path + " has format " + e.format + "; only CSV and JSONL are loaded (L2)")
    val parts = e.path.split("/", -1).toList
    if (
      e.path.startsWith("/") || e.path.contains("\\") ||
      parts.exists(p => p.isEmpty || p == "." || p == "..")
    ) fail("path is not a clean relative path: " + e.path)
    if (!e.path.startsWith("export/"))
      fail("file " + e.path + " is outside export/; the legacy Phase 6 files are never loaded")
    e
  }

  private def files(o: Fields, store: String): List[ManifestEntry] =
    obj(o.getOrElse(store, fail("no stores." + store)), "stores." + store).get("files") match {
      case Some(ujson.Arr(a)) => a.toList.map(entry)
      case _                  => fail("stores." + store + ".files is missing")
    }

  /** An export whose invariants did not all hold is never loaded (phase-07 repair 01, finding 5).
    * `allInvariantsHold` must be the JSON value `true`. A missing field, any other value, or a
    * non-zero (or non-numeric) value in `invariantFailures` refuses the manifest, naming the keys.
    */
  private def checkInvariants(root: Fields): Unit = {
    val failing: List[String] = root.get("invariantFailures") match {
      case Some(o: ujson.Obj) =>
        o.value.toList.collect {
          case (k, ujson.Num(d)) if d != 0.0        => k + "=" + ujson.write(ujson.Num(d))
          case (k, v) if !v.isInstanceOf[ujson.Num] => k + "=" + ujson.write(v)
        }
      case None    => Nil
      case Some(_) => List("invariantFailures is not an object")
    }
    if (failing.nonEmpty)
      fail("invariants failed in the export: " + failing.sorted.mkString(", "))
    root.get("allInvariantsHold") match {
      case Some(ujson.True)  => ()
      case Some(ujson.False) =>
        fail("allInvariantsHold is false; the export is not loaded")
      case other =>
        fail(
          "field allInvariantsHold is " + other.map(ujson.write(_)).getOrElse("missing") +
            ", not true; the export is not loaded"
        )
    }
  }

  /** Parses and checks the structure. File contents are checked by [[LoadManifestCheck]]. */
  def parse(text: String): LoadManifest = {
    val root = obj(
      try ujson.read(text)
      catch { case NonFatal(e) => fail("not JSON: " + e.getMessage) },
      "the manifest"
    )
    root.get("schemaVersion") match {
      case Some(ujson.Num(d)) if d.toInt == SupportedSchemaVersion && d.isWhole => ()
      case other                                                                =>
        fail(
          "schemaVersion " + other
            .map(ujson.write(_))
            .getOrElse("(missing)") + " is not supported" +
            ", expected " + SupportedSchemaVersion
        )
    }
    checkInvariants(root)
    val stores = obj(root.getOrElse("stores", fail("no stores")), "stores")
    val neptuneObj = obj(stores.getOrElse("neptune", fail("no stores.neptune")), "stores.neptune")
    val order = neptuneObj.get("loadOrder") match {
      case Some(ujson.Arr(a)) => a.toList.map(_.str)
      case _                  => fail("stores.neptune.loadOrder is missing")
    }
    if (order != List("vertices", "edges"))
      fail("stores.neptune.loadOrder must be vertices, edges, got " + order.mkString(", "))
    val params =
      obj(root.getOrElse("exportParameters", fail("no exportParameters")), "exportParameters")
    val labels = obj(root.getOrElse("labels", fail("no labels")), "labels")
    val labelRows = labels.toList.map { case (name, v) =>
      name -> whole(obj(v, "label " + name), "rows")
    }.toMap
    val neptune = files(stores, "neptune")
    val s3 = files(stores, "s3")
    val units = files(stores, "s3Vectors")
    neptune.foreach { e =>
      if (e.kind != "vertex" && e.kind != "edge" || e.format != "CSV")
        fail("neptune file " + e.path + " must be a CSV vertex or edge file")
      if (
        e.kind == "vertex" && !e.path.startsWith("export/neptune/vertices/") ||
        e.kind == "edge" && !e.path.startsWith("export/neptune/edges/")
      )
        fail("neptune file " + e.path + " is not under its kind's directory")
    }
    s3.foreach(e =>
      if (e.format != "JSONL" || !e.path.startsWith("export/evidence/"))
        fail("s3 file " + e.path + " must be an evidence JSONL shard")
    )
    if (neptune.map(_.path).distinct.size != neptune.size) fail("a neptune path is listed twice")
    val notExported = root.get("notExported") match {
      case Some(ujson.Arr(a)) => a.toList.map(x => str(obj(x, "notExported entry"), "label"))
      case _                  => Nil
    }
    LoadManifest(
      str(root, "runId"),
      str(root, "exportVersion"),
      str(root, "graphVersion"),
      str(root, "metricVersion"),
      str(root, "datasetSnapshot"),
      whole(params, "supportingWorkIdsInline").toInt,
      whole(params, "evidenceShards").toInt,
      order,
      neptune,
      s3,
      units,
      labelRows,
      notExported
    )
  }
}

/** Result of checking the bytes of the files against the manifest. */
final case class ManifestCheckResult(checked: Int, problems: List[String]) {
  def ok: Boolean = problems.isEmpty
}

/** Feeds every byte that is read to a digest and counts them. */
private final class DigestingStream(in: java.io.InputStream, digest: MessageDigest)
    extends java.io.FilterInputStream(in) {
  var bytes = 0L
  override def read(): Int = {
    val c = super.read()
    if (c >= 0) { digest.update(c.toByte); bytes += 1 }
    c
  }
  override def read(b: Array[Byte], off: Int, len: Int): Int = {
    val n = super.read(b, off, len)
    if (n > 0) { digest.update(b, off, n); bytes += n }
    n
  }
}

/** Streams each listed file once, and compares its row count, size and sha256 with the manifest
  * (phase-07 L1). Nothing is skipped silently: every difference is a problem line. CSV rows are
  * counted with the quote-aware reader (a line break inside quotes is not a row), JSONL rows are
  * non-empty lines.
  */
object LoadManifestCheck {

  private def hex(b: Array[Byte]): String = b.map(x => f"${x & 0xff}%02x").mkString

  /** Rows, bytes and sha256 of one file. */
  def measure(files: UriFileSource, uri: String, csv: Boolean): (Long, Long, String) = {
    val digest = MessageDigest.getInstance("SHA-256")
    val counting = new DigestingStream(files.open(uri), digest)
    try {
      var rows = 0L
      if (csv) {
        val r = Csv.reader(counting)
        if (r.hasNext) { r.next(); while (r.hasNext) { r.next(); rows += 1 } }
      } else {
        val br = new java.io.BufferedReader(
          new java.io.InputStreamReader(counting, java.nio.charset.StandardCharsets.UTF_8),
          1 << 16
        )
        var line = br.readLine()
        while (line != null) { if (line.nonEmpty) rows += 1; line = br.readLine() }
      }
      // drain, so the digest covers the whole file even after a parser stopped early
      val sink = new Array[Byte](1 << 16)
      while (counting.read(sink) >= 0) ()
      (rows, counting.bytes, hex(digest.digest()))
    } finally counting.close()
  }

  def check(
      manifest: LoadManifest,
      files: UriFileSource,
      runRoot: String,
      onFile: ManifestEntry => Unit = _ => ()
  ): ManifestCheckResult = {
    val problems = ListBuffer.empty[String]
    var n = 0
    manifest.allFiles.foreach { e =>
      onFile(e)
      val uri = UriFileSource.child(runRoot, e.path)
      if (!files.exists(uri)) problems += (e.path + ": file is missing")
      else {
        val (rows, bytes, sha) = measure(files, uri, e.format == "CSV")
        if (rows != e.rows) problems += (e.path + ": " + rows + " rows, manifest says " + e.rows)
        if (bytes != e.bytes)
          problems += (e.path + ": " + bytes + " bytes, manifest says " + e.bytes)
        if (sha != e.sha256) problems += (e.path + ": sha256 differs from the manifest")
        n += 1
      }
    }
    ManifestCheckResult(n, problems.toList)
  }
}
