package org.scholarchain.rag

import scala.collection.mutable.ListBuffer

/** One chunk of a longer text: the ID `<key>#<n>` (n counts from 1), its position, and its text. */
final case class Chunk(id: String, index: Int, text: String)

/** The chunking policy for text longer than one chunk (phase-08 V6).
  *
  * PROFILES AND SUMMARIES ARE NOT CHUNKED. Every template of [[Templates]] writes at most about
  * 1,500 characters, one chunk, and its vector key is the chunk ID. This policy is written and
  * tested for text that may be added later (for example paper abstracts, which the pipeline does
  * not store today). Nothing in the embedding run calls it yet.
  *
  * The policy:
  *   - the text is split into sentences: after `.`, `!` or `?` that is followed by white space, and
  *     at every line break. A sentence longer than a chunk is split at word boundaries, and a word
  *     longer than a chunk at the chunk size;
  *   - sentences are packed in order, a chunk being as full as it can be without passing the
  *     maximum of `maxTokens`;
  *   - the next chunk starts with the last sentences of the previous one, as many whole sentences
  *     as fit in `overlapTokens`, so context is not cut at a boundary. If the overlap and the next
  *     sentence together are over the maximum, the overlap is shortened until they fit. Every chunk
  *     holds at least one sentence that the previous chunk did not;
  *   - the sentences of a chunk are joined with one space, so white space is normalized;
  *   - chunk IDs are `<key>#1`, `<key>#2`, and so on.
  *
  * TOKENS ARE ESTIMATED. There is no tokenizer in the project. One token is taken as 4 characters,
  * so a limit of `n` tokens is `4 * n` characters. For English text a real tokenizer gives more
  * characters per token than 4, so this estimate makes chunks smaller than the limit, not larger.
  * For text in other scripts the estimate can be too small, and Voyage is called with
  * `truncation = false`, so an over-long chunk then fails loudly instead of being cut.
  */
object Chunker {

  /** Characters per token in the estimate. */
  val CharsPerToken: Int = 4

  /** The estimated tokens of `s`: its length divided by 4, rounded up. An ESTIMATE. */
  def estimateTokens(s: String): Int = (s.length + CharsPerToken - 1) / CharsPerToken

  def chunkId(key: String, n: Int): String = key + "#" + n

  /** The sentences of `text`, each trimmed and not empty. */
  def sentences(text: String): List[String] = {
    val out = ListBuffer.empty[String]
    text.split("\\R").foreach { line =>
      val l = line.trim
      if (l.nonEmpty) {
        var start = 0
        var i = 0
        while (i < l.length) {
          val c = l.charAt(i)
          if (
            (c == '.' || c == '!' || c == '?') && i + 1 < l.length && l.charAt(i + 1).isWhitespace
          ) {
            out += l.substring(start, i + 1).trim
            start = i + 1
          }
          i += 1
        }
        val rest = l.substring(start).trim
        if (rest.nonEmpty) out += rest
      }
    }
    out.toList.filter(_.nonEmpty)
  }

  /** A sentence that is over `maxChars` as pieces of at most `maxChars`, at word boundaries. */
  private def split(sentence: String, maxChars: Int): List[String] =
    if (sentence.length <= maxChars) List(sentence)
    else {
      val out = ListBuffer.empty[String]
      val cur = new StringBuilder
      def flush(): Unit = if (cur.nonEmpty) { out += cur.toString; cur.clear() }
      sentence.split("\\s+").filter(_.nonEmpty).foreach { w0 =>
        var w = w0
        while (w.length > maxChars) {
          flush()
          out += w.take(maxChars)
          w = w.drop(maxChars)
        }
        if (cur.nonEmpty && cur.length + 1 + w.length > maxChars) flush()
        if (cur.nonEmpty) cur.append(' ')
        cur.append(w)
      }
      flush()
      out.toList
    }

  /** The chunks of `text` for the vector `key`. An empty text gives no chunk. A text that fits in
    * one chunk gives one chunk, `<key>#1`.
    */
  def chunk(key: String, text: String, maxTokens: Int, overlapTokens: Int): List[Chunk] = {
    require(maxTokens >= 1, "maxTokens must be at least 1")
    require(
      overlapTokens >= 0 && overlapTokens < maxTokens,
      "overlapTokens must be in [0, maxTokens)"
    )
    val maxChars = maxTokens * CharsPerToken
    val overlapChars = overlapTokens * CharsPerToken
    val units = sentences(text).flatMap(split(_, maxChars)).toVector
    def size(xs: Seq[String]): Int = if (xs.isEmpty) 0 else xs.map(_.length).sum + xs.size - 1

    val chunks = ListBuffer.empty[List[String]]
    var i = 0
    var carry = List.empty[String]
    while (i < units.size) {
      var overlap = carry
      while (overlap.nonEmpty && size(overlap :+ units(i)) > maxChars) overlap = overlap.tail
      val cur = ListBuffer.from(overlap)
      cur += units(i)
      i += 1
      while (i < units.size && size(cur.toList :+ units(i)) <= maxChars) {
        cur += units(i)
        i += 1
      }
      val done = cur.toList
      chunks += done
      // the next chunk's overlap: the last whole sentences of this chunk that fit in overlapChars
      var tail = List.empty[String]
      var rest = done.reverse
      while (rest.nonEmpty && size(rest.head :: tail) <= overlapChars) {
        tail = rest.head :: tail
        rest = rest.tail
      }
      // never carry the whole chunk: the next chunk must not repeat a chunk it follows
      carry = if (tail.size == done.size) tail.tail else tail
    }
    chunks.toList.zipWithIndex.map { case (ss, n) =>
      Chunk(chunkId(key, n + 1), n + 1, ss.mkString(" "))
    }
  }
}
