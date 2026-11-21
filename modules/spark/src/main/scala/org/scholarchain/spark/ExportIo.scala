package org.scholarchain.spark

import org.apache.hadoop.fs.{ChecksumFileSystem, FileSystem, Path}
import org.apache.spark.Partitioner
import org.apache.spark.rdd.RDD
import org.apache.spark.sql.functions._
import org.apache.spark.sql.{DataFrame, SparkSession}
import org.apache.spark.util.SerializableConfiguration
import org.scholarchain.core.{ByteOrder, Hashing}

import java.io.{BufferedOutputStream, OutputStream}
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/** One file written by the exports job: its path relative to the run root, the number of data rows
  * (the CSV header is not a row), its size and the SHA-256 of its bytes.
  */
final case class ExportedFile(path: String, rows: Long, bytes: Long, sha256: String)

/** Maps a shard number to a file name: `<dir>/<prefix><number padded to width><suffix>`. */
final case class ShardNaming(dir: String, prefix: String, width: Int, suffix: String) {
  def relPath(shard: Int): String = dir + "/" + prefix + pad(shard) + suffix
  private def pad(i: Int): String = {
    val s = i.toString
    ("0" * math.max(0, width - s.length)) + s
  }
}

/** Sends key `k` to partition `k`. Keys are shard numbers below `parts`. */
private[spark] final class ShardPartitioner(val parts: Int) extends Partitioner {
  override def numPartitions: Int = parts
  override def getPartition(key: Any): Int = key.asInstanceOf[Int]
  override def equals(other: Any): Boolean = other match {
    case p: ShardPartitioner => p.parts == parts
    case _                   => false
  }
  override def hashCode: Int = parts
}

/** A file that is written line by line on an executor. The SHA-256 and the size are computed while
  * writing, so no second pass reads the bytes again.
  */
private[spark] final class HashedLines(out: OutputStream) {
  private val md = MessageDigest.getInstance("SHA-256")
  private val buf = new BufferedOutputStream(out, 1 << 16)
  private var size = 0L

  def line(s: String): Unit = {
    val b = (s + "\n").getBytes(StandardCharsets.UTF_8)
    md.update(b)
    buf.write(b)
    size += b.length
  }

  /** Closes the file. Returns its size and SHA-256 (hex). */
  def close(): (Long, String) = {
    buf.close()
    (size, md.digest().map(b => "%02x".format(b & 0xff)).mkString)
  }
}

/** Writers of the exports job (Phase 7, L6). Files are written by the executors with the Hadoop
  * file system API, with deterministic names and byte-identical content for equal input: rows are
  * placed by a hash of their ID, sorted inside the file, and written with one fixed CSV dialect.
  * The driver only collects one small record per file.
  */
object ExportIo {

  /** The shard of an edge: the first 8 bytes of the SHA-256 of its ID, as an unsigned number,
    * modulo the shard count. Deterministic across machines and runs.
    */
  def shardOf(id: String, shards: Int): Int = {
    require(shards >= 1, "shards must be >= 1")
    val hex = Hashing.sha256Hex(id.getBytes(StandardCharsets.UTF_8)).take(16)
    java.lang.Long.remainderUnsigned(java.lang.Long.parseUnsignedLong(hex, 16), shards.toLong).toInt
  }

  /** RFC 4180 quoting: a field with a comma, a quote, a line break or a leading or trailing space
    * is quoted, and quotes inside are doubled. A null is an empty field, which Neptune reads as no
    * property.
    */
  def csvField(s: String): String =
    if (s == null) ""
    else if (
      s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0 ||
      (s.nonEmpty && (s.head == ' ' || s.last == ' '))
    ) "\"" + s.replace("\"", "\"\"") + "\""
    else s

  def csvLine(values: Seq[String]): String = values.map(csvField).mkString(",")

  private def rawFs(p: Path, conf: org.apache.hadoop.conf.Configuration): FileSystem =
    p.getFileSystem(conf) match {
      case c: ChecksumFileSystem => c.getRawFileSystem // no `.crc` side files on a local disk
      case other                 => other
    }

  private def openFile(
      root: String,
      rel: String,
      conf: SerializableConfiguration
  ): HashedLines = {
    val p = new Path(root + "/" + rel)
    val fs = rawFs(p, conf.value)
    new HashedLines(fs.create(p, true))
  }

  /** The number of CSV files for `rows` rows. */
  def fileCount(rows: Long, rowsPerFile: Int): Int =
    math.max(1L, (rows + rowsPerFile - 1) / rowsPerFile).toInt

  /** Writes `df` as CSV files `<relDir>/<base>-<nnnnn>.csv` under `runRoot`. The first column of
    * `df` is the row ID. Every value is written as a string with line breaks replaced by a space.
    * Rows are placed in a file by a hash of the ID and sorted by ID within the file, so the files
    * are the same for the same data. A file that would have no rows is not written. `header` has
    * one entry per column of `df`. Nothing but a record per file reaches the driver.
    */
  def writeCsv(
      spark: SparkSession,
      df: DataFrame,
      header: Seq[String],
      runRoot: String,
      relDir: String,
      base: String,
      rowsPerFile: Int,
      rows: Long
  ): List[ExportedFile] = {
    require(df.columns.length == header.length, "header and columns differ in number")
    require(rowsPerFile >= 1, "rowsPerFile must be >= 1")
    val cols = df.columns.toList
    val idCol = cols.head
    val cleaned = df.select(
      cols.map(c => regexp_replace(col(c).cast("string"), "[\\r\\n]+", " ").as(c)): _*
    )
    val n = fileCount(rows, rowsPerFile)
    val laidOut = cleaned.repartition(n, col(idCol)).sortWithinPartitions(col(idCol))
    val conf = new SerializableConfiguration(spark.sparkContext.hadoopConfiguration)
    val headerLine = csvLine(header)
    val width = 5
    val width0 = width
    laidOut.rdd
      .mapPartitionsWithIndex { (idx, it) =>
        if (!it.hasNext) Iterator.empty
        else {
          val rel = relDir + "/" + base + "-" + ("0" * math.max(0, width0 - idx.toString.length)) +
            idx + ".csv"
          val f = openFile(runRoot, rel, conf)
          f.line(headerLine)
          var count = 0L
          while (it.hasNext) {
            val r = it.next()
            f.line(
              csvLine((0 until r.length).map(i => if (r.isNullAt(i)) null else r.getString(i)))
            )
            count += 1
          }
          val (size, sha) = f.close()
          Iterator(ExportedFile(rel, count, size, sha))
        }
      }
      .collect()
      .toList
      .sortBy(_.path)
  }

  /** Writes JSON lines. `lines` holds (shard, (sort key, line)). Shard `s` goes to the file
    * `naming(s)` (a path relative to the run root) and its lines are sorted by sort key in byte
    * order. `parts` is the number of shards. Every shard is held in memory by one task, so it must
    * be small (the exports job sizes the shard count for that).
    */
  def writeShardedLines(
      spark: SparkSession,
      lines: RDD[(Int, (String, String))],
      parts: Int,
      runRoot: String,
      naming: Int => String
  ): List[ExportedFile] = {
    val conf = new SerializableConfiguration(spark.sparkContext.hadoopConfiguration)
    lines
      .partitionBy(new ShardPartitioner(parts))
      .mapPartitionsWithIndex { (idx, it) =>
        if (!it.hasNext) Iterator.empty
        else {
          val sorted = it.map(_._2).toArray.sortBy(_._1)(ByteOrder.ordering)
          val rel = naming(idx)
          val f = openFile(runRoot, rel, conf)
          sorted.foreach(kv => f.line(kv._2))
          val (size, sha) = f.close()
          Iterator(ExportedFile(rel, sorted.length.toLong, size, sha))
        }
      }
      .collect()
      .toList
      .sortBy(_.path)
  }
}
