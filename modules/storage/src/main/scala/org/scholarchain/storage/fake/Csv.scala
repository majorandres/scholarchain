package org.scholarchain.storage.fake

import org.scholarchain.storage.MalformedItem

import scala.collection.mutable.ArrayBuffer

/** Streaming CSV reader for Gremlin load files: commas, double-quoted fields with `""` for a quote,
  * and line breaks inside quotes. A blank line is skipped. It holds one row and a 64 KiB buffer, so
  * it reads the 2 GB export without loading a file into memory. A file that ends inside a quoted
  * field is a [[MalformedItem]], raised when the iterator reaches that row.
  */
final class CsvReader(in: java.io.Reader) extends Iterator[Array[String]] {
  private val buf = new Array[Char](1 << 16)
  private var pos = 0
  private var len = 0
  private var eof = false
  private var pending: Array[String] = null
  private var finished = false

  private def fill(): Boolean =
    if (eof) false
    else {
      val n = in.read(buf, 0, buf.length)
      if (n <= 0) { eof = true; len = 0; pos = 0; false }
      else { len = n; pos = 0; true }
    }

  private def nextChar(): Int =
    if (pos < len || fill()) { val c = buf(pos); pos += 1; c.toInt }
    else -1

  private def peekChar(): Int =
    if (pos < len || fill()) buf(pos).toInt else -1

  private def readRow(): Array[String] = {
    val row = new ArrayBuffer[String]
    val field = new java.lang.StringBuilder
    var inQuotes = false
    var content = false
    var result: Array[String] = null
    var done = false
    while (!done) {
      val c = nextChar()
      if (c == -1) {
        if (inQuotes) throw new MalformedItem("CSV ends inside a quoted field")
        if (content || row.nonEmpty) { row += field.toString; result = row.toArray }
        done = true
      } else if (inQuotes) {
        if (c == '"') {
          if (peekChar() == '"') { nextChar(); field.append('"') }
          else inQuotes = false
        } else field.append(c.toChar)
      } else
        c match {
          case '"'  => inQuotes = true; content = true
          case ','  => row += field.toString; field.setLength(0); content = true
          case '\r' => ()
          case '\n' =>
            if (content || row.nonEmpty) {
              row += field.toString; result = row.toArray; done = true
            }
          case _ => field.append(c.toChar); content = true
        }
    }
    result
  }

  def hasNext: Boolean = {
    if (pending == null && !finished) {
      pending = readRow()
      if (pending == null) finished = true
    }
    pending != null
  }

  def next(): Array[String] = {
    if (!hasNext) throw new NoSuchElementException("no more CSV rows")
    val r = pending
    pending = null
    r
  }
}

object Csv {

  /** All rows of a small text. Large files use [[CsvReader]]. */
  def rows(text: String): List[Array[String]] =
    new CsvReader(new java.io.StringReader(text)).toList

  def reader(in: java.io.InputStream): CsvReader =
    new CsvReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8))
}
