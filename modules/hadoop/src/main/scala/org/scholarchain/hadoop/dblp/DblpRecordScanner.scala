package org.scholarchain.hadoop.dblp

import java.io.{ByteArrayOutputStream, InputStream}

/** One frame found in a byte stream: a record, or a notice about markup that could not be skipped.
  *
  * @param ownerPosition
  *   the stream position that decides which split owns the frame: the position of the `<` of the
  *   start tag (see [[DblpRecordScanner]])
  * @param bytes
  *   the record, from `<` of the start tag to `>` of the end tag. When the record is longer than
  *   the limit it holds only the first bytes and `oversizeBytes` is set. For a markup notice it
  *   holds the first bytes of the markup.
  * @param oversizeBytes
  *   the full length of a record that was longer than the limit, else None
  * @param terminated
  *   false when the record ran into the next record or the end of the stream without its end tag
  * @param markup
  *   `Some("comment")` or `Some("declaration")` when this frame is a notice that a comment or
  *   declaration had no end within the markup limit and was read as plain text, so the records
  *   after it were still read. None for a record.
  */
final case class RecordFrame(
    ownerPosition: Long,
    bytes: Array[Byte],
    oversizeBytes: Option[Long],
    terminated: Boolean,
    markup: Option[String] = None
)

object DblpRecordScanner {

  /** A comment, declaration or CDATA section longer than this is not treated as markup. */
  val DefaultMaxMarkupBytes: Int = 64 * 1024
}

/** Finds complete top-level DBLP records in a byte stream by tag, never by line. A closing tag may
  * be followed by the next record's start tag on the same line (`</incollection><incollection
  * ...>`), so only tags count.
  *
  * Markup that can hide a record-like text is skipped, and it is the same markup whichever byte the
  * scan starts at (once the scan has a few bytes of look-behind, see `ownFrom`):
  *   - between records, a comment (`<!-- -->`) or a declaration (`<!DOCTYPE ... [...]>`);
  *   - inside a record, a comment and a CDATA section (`<![CDATA[ ... ]]>`), so `</article>` inside
  *     a CDATA section does not end the record and a start tag inside it is not a record.
  *
  * Markup is bounded by `maxMarkupBytes`. Markup with no end inside that bound (an unterminated
  * `<!--`) is not allowed to swallow the rest of the file: it is read as plain text, the records
  * after it are read, and a [[RecordFrame]] with `markup` set reports it, so the job can reject it
  * with a counter.
  *
  * Bytes are scanned as ASCII. ISO-8859-1 and UTF-8 keep the ASCII range unchanged, and the record
  * text is decoded as a whole by the caller. Byte offsets and character offsets therefore never
  * need to agree.
  *
  * The scanner is for one task and holds mutable state; it is never shared.
  *
  * @param in
  *   the byte stream
  * @param firstPosition
  *   the position of the first byte of `in`; for an uncompressed split it is the split start, or
  *   the start of the look-behind window
  * @param positionOfRefill
  *   for a stream whose byte offsets cannot be counted (a compressed split), a function giving the
  *   position to attribute to the chunk that was just read; None to count bytes
  * @param maxRecordBytes
  *   records longer than this are not buffered; they are returned truncated and flagged
  * @param ownFrom
  *   frames that start before this position are read (so the markup state is right) but not
  *   returned. A split that starts at S passes a stream that starts a few bytes before S and
  *   `ownFrom = S`: a split that starts inside a comment then knows it is in a comment.
  * @param maxMarkupBytes
  *   the longest comment, declaration or CDATA section that counts as markup
  */
final class DblpRecordScanner(
    in: InputStream,
    firstPosition: Long,
    positionOfRefill: Option[() => Long],
    maxRecordBytes: Int,
    ownFrom: Long = Long.MinValue,
    maxMarkupBytes: Int = DblpRecordScanner.DefaultMaxMarkupBytes
) {
  private val buf = new Array[Byte](1 << 16)
  private var len = 0
  private var idx = 0
  private var chunkPosition = firstPosition // position attributed to buf(0) (counting mode)
  private var chunkOwner = firstPosition // position attributed to the whole chunk (refill mode)
  private var eof = false
  private var pushedBack = -2
  private var pushedBackPosition = 0L
  private var lastPosition = firstPosition

  // Bytes to read again before the stream: markup that turned out to have no end.
  private var rB = new Array[Byte](0)
  private var rP = new Array[Long](0)
  private var rIdx = 0
  private var rLen = 0

  // Bytes read while looking for the end of a markup, with their positions.
  private var hB = new Array[Byte](256)
  private var hP = new Array[Long](256)
  private var hLen = 0

  // While > 0 the next bytes are plain text: they follow a markup start that has no end.
  private var markupOff = 0

  /** Position of the byte most recently returned by `read()`. */
  private def positionOf(index: Int): Long =
    if (positionOfRefill.isDefined) chunkOwner else chunkPosition + index

  private def fill(): Boolean =
    if (eof) false
    else {
      chunkPosition += len
      len = 0
      idx = 0
      val n = in.read(buf, 0, buf.length)
      if (n <= 0) {
        eof = true
        false
      } else {
        len = n
        positionOfRefill.foreach(f => chunkOwner = f())
        true
      }
    }

  /** Returns the next byte (0 to 255), or -1 at the end. Sets `lastPosition`. */
  private def read(): Int =
    if (pushedBack != -2) {
      val b = pushedBack
      pushedBack = -2
      lastPosition = pushedBackPosition
      b
    } else if (rIdx < rLen) {
      val b = rB(rIdx) & 0xff
      lastPosition = rP(rIdx)
      rIdx += 1
      if (markupOff > 0) markupOff -= 1
      b
    } else if (idx < len || fill()) {
      val b = buf(idx) & 0xff
      lastPosition = positionOf(idx)
      idx += 1
      if (markupOff > 0) markupOff -= 1
      b
    } else -1

  private def unread(b: Int): Unit = {
    pushedBack = b
    pushedBackPosition = lastPosition
  }

  private def isNameChar(b: Int): Boolean = (b >= 'a' && b <= 'z') || (b >= 'A' && b <= 'Z')

  private def isDelimiter(b: Int): Boolean =
    b == ' ' || b == '\t' || b == '\n' || b == '\r' || b == '>' || b == '/'

  /** Position of the most recently read byte; with `limit` the caller can decide ownership. */
  def currentPosition: Long = lastPosition

  // ----- markup ------------------------------------------------------------------------------

  /** Recognizes the end of one kind of markup, one byte at a time. */
  private abstract class Markup {
    def feed(b: Int): Boolean // true when `b` ends the markup
  }

  private final class CommentMarkup extends Markup {
    private var dashes = 0
    def feed(b: Int): Boolean =
      if (b == '-') {
        dashes += 1
        false
      } else {
        val end = b == '>' && dashes >= 2
        dashes = 0
        end
      }
  }

  private final class CdataMarkup extends Markup {
    private var brackets = 0
    def feed(b: Int): Boolean =
      if (b == ']') {
        brackets += 1
        false
      } else {
        val end = b == '>' && brackets >= 2
        brackets = 0
        end
      }
  }

  /** A declaration: ends at the first `>` outside square brackets (a DOCTYPE internal subset). */
  private final class DeclMarkup extends Markup {
    private var depth = 0
    def feed(b: Int): Boolean =
      if (b == '[') {
        depth += 1
        false
      } else if (b == ']') {
        depth -= 1
        false
      } else b == '>' && depth <= 0
  }

  private def readHeld(): Int = {
    val b = read()
    if (b >= 0) {
      if (hLen == hB.length) {
        hB = java.util.Arrays.copyOf(hB, hB.length * 2)
        hP = java.util.Arrays.copyOf(hP, hP.length * 2)
      }
      hB(hLen) = b.toByte
      hP(hLen) = lastPosition
      hLen += 1
    }
    b
  }

  /** Reads more bytes into the held buffer until the markup ends, the stream ends, or the buffer is
    * `maxMarkupBytes` long. True when the markup ended.
    */
  private def holdUntilClosed(m: Markup): Boolean = {
    var closed = false
    var atEnd = false
    while (!closed && !atEnd && hLen < maxMarkupBytes) {
      val b = readHeld()
      if (b < 0) atEnd = true else closed = m.feed(b)
    }
    closed
  }

  /** Puts the held bytes back in front of the unread input and empties the held buffer. */
  private def pushBackHeld(): Unit = {
    val rest = rLen - rIdx
    val nb = new Array[Byte](hLen + rest)
    val np = new Array[Long](hLen + rest)
    System.arraycopy(hB, 0, nb, 0, hLen)
    System.arraycopy(hP, 0, np, 0, hLen)
    System.arraycopy(rB, rIdx, nb, hLen, rest)
    System.arraycopy(rP, rIdx, np, hLen, rest)
    rB = nb
    rP = np
    rIdx = 0
    rLen = hLen + rest
    hLen = 0
  }

  /** After `<!` between records: skip a comment or a declaration. Markup with no end inside the
    * bound is read again as plain text, and reported.
    */
  private def skipDeclaration(tagPosition: Long): Option[MarkupNotice] = {
    hLen = 0
    val a = readHeld()
    val b = readHeld()
    val isComment = a == '-' && b == '-'
    val m: Markup = if (isComment) new CommentMarkup else new DeclMarkup
    var closed = false
    if (!isComment) {
      if (a >= 0) closed = m.feed(a)
      if (!closed && b >= 0) closed = m.feed(b)
    }
    if (!closed) closed = holdUntilClosed(m)
    if (closed) {
      hLen = 0
      None
    } else {
      val excerpt = new Array[Byte](2 + math.min(hLen, 200))
      excerpt(0) = '<'.toByte
      excerpt(1) = '!'.toByte
      System.arraycopy(hB, 0, excerpt, 2, excerpt.length - 2)
      val n = hLen
      pushBackHeld()
      markupOff = n
      Some(MarkupNotice(tagPosition, excerpt, if (isComment) "comment" else "declaration"))
    }
  }

  /** After `<!` inside a record: a comment or CDATA section is copied as it is (so that nothing in
    * it ends the record), anything else is plain text. Markup with no end inside the bound is read
    * again as plain text; the XML parser then rejects the record.
    */
  private def bodyMarkup(emit: Int => Unit): Unit = {
    hLen = 0
    val a = readHeld()
    val b = readHeld()
    var special: Option[Markup] = None
    if (a == '-' && b == '-') special = Some(new CommentMarkup)
    else if (a == '[' && b == 'C') {
      val rest = "DATA["
      var ok = true
      var k = 0
      while (ok && k < rest.length) {
        if (readHeld() != rest.charAt(k).toInt) ok = false
        k += 1
      }
      if (ok) special = Some(new CdataMarkup)
    }
    emit('<')
    emit('!')
    special match {
      case None    => pushBackHeld()
      case Some(m) =>
        if (holdUntilClosed(m)) {
          var i = 0
          while (i < hLen) {
            emit(hB(i) & 0xff)
            i += 1
          }
          hLen = 0
        } else {
          val n = hLen
          pushBackHeld()
          markupOff = n
        }
    }
  }

  // ----- finding frames ----------------------------------------------------------------------

  private sealed trait Found {
    def position: Long
  }
  private final case class StartTag(position: Long, name: String) extends Found
  private final case class MarkupNotice(position: Long, excerpt: Array[Byte], kind: String)
      extends Found

  /** Skips to the next record start tag and returns its position and name; the stream is positioned
    * just after the tag name (the delimiter is pushed back). Comments and declarations are skipped.
    * Returns a notice for markup that has no end. Returns None at the end of the stream.
    */
  private def findNext(): Option[Found] = {
    var result: Option[Found] = None
    var done = false
    while (!done) {
      val b = read()
      if (b < 0) done = true
      else if (b == '<') {
        val tagPosition = lastPosition
        val c = read()
        if (c < 0) done = true
        else if (c == '!') {
          if (markupOff == 0)
            skipDeclaration(tagPosition) match {
              case Some(n) =>
                result = Some(n)
                done = true
              case None => ()
            }
        } else if (isNameChar(c)) {
          val name = new java.lang.StringBuilder()
          var d = c
          while (isNameChar(d) && name.length < 24) {
            name.append(d.toChar)
            d = read()
          }
          if (d < 0) done = true
          else {
            // d is the first byte after the name (or a name character of an overlong name)
            unread(d)
            val s = name.toString
            if (DblpRecordTypes.AllSet.contains(s) && isDelimiter(d)) {
              result = Some(StartTag(tagPosition, s))
              done = true
            } else if (d == '<') () // the next loop turn handles it
          }
        } else if (c == '<') unread(c)
      }
    }
    result
  }

  /** Reads the next frame that starts at a position below `limit` and at or after `ownFrom`. A
    * record that starts below `limit` is read to its end tag even when that lies beyond `limit`.
    * Returns None when the stream ends or the next frame is at or beyond `limit`.
    *
    * @param inclusive
    *   true when a start tag at exactly `limit` still belongs to this split (compressed splits)
    */
  def next(limit: Long, inclusive: Boolean): Option[RecordFrame] = {
    var result: Option[RecordFrame] = None
    var done = false
    while (!done) {
      val found: Option[Found] = carryName match {
        case Some(n) =>
          carryName = None
          Some(StartTag(carryPosition, n))
        case None => findNext()
      }
      found match {
        case None    => done = true
        case Some(f) =>
          if (f.position > limit || (!inclusive && f.position == limit)) done = true
          else
            f match {
              case t: StartTag =>
                val frame = readBody(t)
                if (t.position >= ownFrom) {
                  result = Some(frame)
                  done = true
                }
              case n: MarkupNotice =>
                if (n.position >= ownFrom) {
                  result = Some(RecordFrame(n.position, n.excerpt, None, false, Some(n.kind)))
                  done = true
                }
            }
      }
    }
    result
  }

  // A record start tag found inside an unterminated record is carried to the next call.
  private var carryName: Option[String] = None
  private var carryPosition = 0L

  /** Reads from just after the tag name to the end of the element. */
  private def readBody(tag: StartTag): RecordFrame = {
    val out = new ByteArrayOutputStream(512)
    var total = 0L
    var truncated = false
    def emit(b: Int): Unit = {
      total += 1
      if (!truncated) {
        if (out.size() < maxRecordBytes) out.write(b) else truncated = true
      }
    }
    "<".foreach(c => emit(c))
    tag.name.foreach(c => emit(c))

    // 1. rest of the start tag, up to '>' outside quotes
    var quote = 0
    var prev = 0
    var selfClosing = false
    var tagDone = false
    var terminated = true
    while (!tagDone) {
      val b = read()
      if (b < 0) {
        tagDone = true
        terminated = false
      } else {
        emit(b)
        if (quote != 0) {
          if (b == quote) quote = 0
        } else if (b == '"' || b == '\'') quote = b
        else if (b == '>') {
          selfClosing = prev == '/'
          tagDone = true
        }
        if (b != ' ' && b != '\t' && b != '\n' && b != '\r') prev = b
      }
    }
    if (!terminated || selfClosing) finish(out, total, truncated, terminated, tag.position)
    else {
      // 2. content, up to the matching end tag
      var done = false
      while (!done) {
        val b = read()
        if (b < 0) {
          done = true
          terminated = false
        } else if (b == '<') {
          val tagPos = lastPosition
          val c = read()
          if (c < 0) {
            emit(b)
            done = true
            terminated = false
          } else if (c == '!' && markupOff == 0) {
            bodyMarkup(emit)
          } else if (c == '/') {
            emit(b)
            emit(c)
            val name = new java.lang.StringBuilder()
            var d = read()
            while (d >= 0 && isNameChar(d)) {
              name.append(d.toChar)
              emit(d)
              d = read()
            }
            if (name.toString == tag.name) {
              // skip to '>'
              var e = d
              while (e >= 0 && e != '>') {
                emit(e)
                e = read()
              }
              if (e == '>') emit(e)
              else terminated = false
              done = true
            } else if (d >= 0) unread(d)
            else {
              done = true
              terminated = false
            }
          } else if (isNameChar(c)) {
            // a nested start tag: a record start means this record has no end tag
            val name = new java.lang.StringBuilder()
            var d = c
            while (d >= 0 && isNameChar(d) && name.length < 24) {
              name.append(d.toChar)
              d = read()
            }
            val s = name.toString
            if (d >= 0 && DblpRecordTypes.AllSet.contains(s) && isDelimiter(d)) {
              // the next record starts here: carry it over and report this one as unterminated
              unread(d)
              carryName = Some(s)
              carryPosition = tagPos
              done = true
              terminated = false
            } else {
              emit(b)
              s.foreach(ch => emit(ch))
              if (d >= 0) unread(d)
              else {
                done = true
                terminated = false
              }
            }
          } else {
            emit(b)
            unread(c)
          }
        } else emit(b)
      }
      finish(out, total, truncated, terminated, tag.position)
    }
  }

  private def finish(
      out: ByteArrayOutputStream,
      total: Long,
      truncated: Boolean,
      terminated: Boolean,
      position: Long
  ): RecordFrame =
    RecordFrame(
      position,
      out.toByteArray,
      if (truncated) Some(total) else None,
      terminated
    )
}
