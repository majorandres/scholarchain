package org.scholarchain.entityresolution.io

import java.io.{BufferedReader, BufferedWriter, InputStreamReader, OutputStreamWriter}
import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}
import java.util.zip.{GZIPInputStream, GZIPOutputStream}

import scala.jdk.CollectionConverters._

/** Streaming readers for the Hadoop outputs (JSON lines, one gzip file per task) and for this
  * module's own outputs. Nothing is held in memory beyond one line.
  */
object JsonLines {

  private def visible(p: Path): Boolean = {
    val n = p.getFileName.toString
    !n.startsWith("_") && !n.startsWith(".") && Files.isRegularFile(p)
  }

  /** The data files of an output: the file itself, or the visible files directly in the directory
    * (sorted by name). A missing path has no files.
    */
  def partFiles(path: Path): List[Path] =
    if (Files.isRegularFile(path)) List(path)
    else if (Files.isDirectory(path)) {
      val s = Files.list(path)
      try s.iterator().asScala.filter(visible).toList.sortBy(_.getFileName.toString)
      finally s.close()
    } else Nil

  def open(file: Path): BufferedReader = {
    val raw = Files.newInputStream(file)
    val in =
      if (file.getFileName.toString.endsWith(".gz")) new GZIPInputStream(raw, 1 << 16) else raw
    new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8), 1 << 16)
  }

  /** Calls `f` for every non-blank line of every data file of `path`. */
  def foreachLine(path: Path)(f: String => Unit): Unit =
    partFiles(path).foreach { file =>
      val r = open(file)
      try {
        var line = r.readLine()
        while (line != null) {
          if (line.nonEmpty) f(line)
          line = r.readLine()
        }
      } finally r.close()
    }

  def foreachLine(paths: Iterable[Path])(f: String => Unit): Unit =
    paths.foreach(p => foreachLine(p)(f))

  /** All lines (for small inputs only). */
  def readAll(path: Path): List[String] = {
    val b = List.newBuilder[String]
    foreachLine(path)(b += _)
    b.result()
  }
}

/** A gzip JSON-lines writer for one output directory: `<dir>/part-00000.gz`. The directory must not
  * hold data already (outputs are never overwritten).
  */
final class JsonlOut(val dir: Path) extends AutoCloseable {
  Files.createDirectories(dir)
  private val file = dir.resolve("part-00000.gz")
  if (Files.exists(file))
    throw new IllegalStateException("output exists and is never overwritten: " + file)
  private val w = new BufferedWriter(
    new OutputStreamWriter(
      new GZIPOutputStream(Files.newOutputStream(file), 1 << 16),
      StandardCharsets.UTF_8
    ),
    1 << 16
  )
  private var n = 0L

  def write(line: String): Unit = {
    w.write(line)
    w.write('\n')
    n += 1
  }

  def count: Long = n

  override def close(): Unit = w.close()
}

/** Guards the output location (E8): outputs go under a `target/` directory or a base outside the
  * repository, never into tracked repository paths.
  */
object OutputGuard {

  /** The repository root: the nearest ancestor of `p` that holds a `build.sbt`. */
  def repoRoot(p: Path): Option[Path] = {
    var cur = p.toAbsolutePath.normalize()
    while (cur != null) {
      if (Files.exists(cur.resolve("build.sbt"))) return Some(cur)
      cur = cur.getParent
    }
    None
  }

  /** Right when `out` is allowed. An output inside the repository must have a `target` path segment
    * below the repository root.
    */
  def check(out: Path): Either[String, Path] = {
    val abs = out.toAbsolutePath.normalize()
    repoRoot(abs) match {
      case None       => Right(abs)
      case Some(root) =>
        val rel = root.relativize(abs)
        val segs = rel.iterator().asScala.map(_.toString).toList
        if (segs.contains("target")) Right(abs)
        else
          Left(
            "output " + abs + " is inside the repository and not below a target/ directory; " +
              "outputs never go into tracked repository paths"
          )
    }
  }
}
