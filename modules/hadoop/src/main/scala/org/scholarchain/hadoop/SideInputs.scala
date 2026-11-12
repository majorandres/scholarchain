package org.scholarchain.hadoop

import java.io.{BufferedReader, InputStreamReader}
import java.nio.charset.StandardCharsets
import org.apache.hadoop.conf.Configuration
import org.apache.hadoop.fs.{FileStatus, FileSystem, Path}
import org.apache.hadoop.io.compress.CompressionCodecFactory

/** Small tables that a task reads from the file system when it starts: a map-side join with a
  * dimension table (J05 reads the venue names and the exact-matched entities this way). The table
  * is read-only after `setup`, so tasks share nothing mutable. Every use has a size cap and fails
  * loudly above it, so a table that outgrows memory is a visible job failure, not a slow one.
  */
object SideInputs {

  /** The paths in a comma-separated configuration value. */
  def paths(conf: Configuration, key: String): List[String] =
    Option(conf.get(key)).toList.flatMap(_.split(",").toList).map(_.trim).filter(_.nonEmpty)

  /** The files below one path, sorted by path: the path itself when it is a file, the part files
    * below it when it is a directory. Files whose name starts with `_` or `.` are skipped. A path
    * may hold a glob.
    */
  def files(conf: Configuration, path: String): List[Path] = {
    val p = new Path(path)
    val fs = p.getFileSystem(conf)
    val matched: Array[FileStatus] = Option(fs.globStatus(p)).getOrElse(Array.empty[FileStatus])
    matched.toList
      .flatMap { st =>
        if (st.isFile) List(st.getPath)
        else {
          val it = fs.listFiles(st.getPath, true)
          val out = scala.collection.mutable.ListBuffer.empty[Path]
          while (it.hasNext) out += it.next().getPath
          out.toList
        }
      }
      .filterNot(f => f.getName.startsWith("_") || f.getName.startsWith("."))
      .sortBy(_.toString)
  }

  /** Calls `f` for every non-blank line of every file below `paths`. Compressed files are read
    * through the codec of their extension.
    */
  def foreachLine(conf: Configuration, paths: Seq[String])(f: String => Unit): Unit = {
    val factory = new CompressionCodecFactory(conf)
    paths.foreach { path =>
      files(conf, path).foreach { file =>
        val fs: FileSystem = file.getFileSystem(conf)
        val raw = fs.open(file)
        val codec = factory.getCodec(file)
        val in = if (codec == null) raw else codec.createInputStream(raw)
        val r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))
        try {
          var line = r.readLine()
          while (line != null) {
            if (line.trim.nonEmpty) f(line)
            line = r.readLine()
          }
        } finally r.close()
      }
    }
  }
}
