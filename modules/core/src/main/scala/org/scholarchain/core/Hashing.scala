package org.scholarchain.core

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

/** Canonical byte encoding and hashing used by every stable ID (contract: ID format v1).
  *
  * Encoding of a hashed ID `prefix:v1:<hex>`:
  *   1. tag = prefix + ":v1" (for example `sc-edge:v1`).
  *   2. Every part is NFC-normalized (java.text.Normalizer, Form.NFC). A part must not contain the
  *      separator U+001F.
  *   3. S = tag + U+001F + part1 + U+001F + part2 ... (the tag is always the first field).
  *   4. bytes = UTF-8 encoding of S.
  *   5. hex = lowercase hexadecimal SHA-256 of bytes (64 characters).
  *   6. ID = tag + ":" + hex.
  *
  * Optional parts are encoded as an empty string. Lists that are sets (evidence IDs, member IDs)
  * are NFC-normalized, then sorted by [[ByteOrder]] and de-duplicated, before they are appended.
  */
object Hashing {

  /** Field separator: the ASCII unit separator U+001F. */
  val Separator: Char = '\u001F'

  /** The ID format version carried in every hashed ID. */
  val IdVersion: String = "v1"

  def nfc(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFC)

  def sha256Hex(bytes: Array[Byte]): String = {
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    val sb = new StringBuilder(64)
    digest.foreach(b => sb.append("%02x".format(b & 0xff)))
    sb.toString
  }

  /** The canonical string S of step 3 above. */
  def canonicalString(tag: String, parts: List[String]): String = {
    parts.foreach { p =>
      if (p.indexOf(Separator.toInt) >= 0)
        throw new IllegalArgumentException("ID part contains the reserved separator U+001F")
    }
    (tag :: parts).map(nfc).mkString(Separator.toString)
  }

  def canonicalBytes(tag: String, parts: List[String]): Array[Byte] =
    canonicalString(tag, parts).getBytes(StandardCharsets.UTF_8)

  /** `prefix:v1:<64 hex>` over the canonical encoding of `parts`. */
  def hashedId(prefix: String, parts: List[String]): String = {
    val tag = prefix + ":" + IdVersion
    tag + ":" + sha256Hex(canonicalBytes(tag, parts))
  }

  /** Content hash of text: `sha256:` plus SHA-256 over the UTF-8 bytes of the NFC-normalized text.
    */
  def contentHash(text: String): String =
    "sha256:" + sha256Hex(nfc(text).getBytes(StandardCharsets.UTF_8))

  /** Hash of a caller identity (Phase 10, S4, S6): the [[contentHash]] of the identity string, so
    * `sha256:<64 hex>`. The raw identity is never stored or logged; only this hash is.
    */
  def callerHash(identity: String): String = contentHash(identity)

  /** Canonical JSON text (Phase 10, S4): no whitespace; object keys sorted by [[ByteOrder]] at
    * every depth; array order kept; strings and numbers rendered by uPickle's `ujson.write` (a
    * number with no fraction is written without one, so `1` and `1.0` give the same text). Equal
    * documents with different key order or spacing give the same text.
    */
  def canonicalJson(v: ujson.Value): String = {
    val sb = new StringBuilder
    def go(x: ujson.Value): Unit = x match {
      case o: ujson.Obj =>
        sb.append('{')
        o.value.toList.sortBy(_._1)(ByteOrder.ordering).zipWithIndex.foreach { case ((k, c), i) =>
          if (i > 0) sb.append(',')
          sb.append(ujson.write(ujson.Str(k))).append(':')
          go(c)
        }
        sb.append('}')
      case a: ujson.Arr =>
        sb.append('[')
        a.value.toList.zipWithIndex.foreach { case (c, i) =>
          if (i > 0) sb.append(',')
          go(c)
        }
        sb.append(']')
      case other => sb.append(ujson.write(other))
    }
    go(v)
    sb.toString
  }

  /** The request-body hash of an idempotency record: [[contentHash]] of [[canonicalJson]]. Throws
    * ujson's parse exception for text that is not JSON.
    */
  def canonicalJsonHash(v: ujson.Value): String = contentHash(canonicalJson(v))
  def canonicalJsonTextHash(text: String): String = canonicalJsonHash(ujson.read(text))

  /** Lenient key for fallback identity IDs: NFC, trimmed, whitespace collapsed, lower-cased. */
  def normalizeKey(s: String): String =
    nfc(s).trim.replaceAll("\\s+", " ").toLowerCase(Locale.ROOT)
}

/** Byte-order comparison (decision C4): strings are compared by their UTF-8 bytes, each byte read
  * as an unsigned value (0 to 255), shorter-prefix first. This equals Unicode code point order. It
  * is NOT the same as java.lang.String.compareTo, which compares UTF-16 code units: a supplementary
  * character (surrogates 0xD800 to 0xDFFF) sorts before a BMP character above U+E000 under
  * String.compareTo, and after it under byte order.
  */
object ByteOrder {

  def compare(a: String, b: String): Int = {
    val x = a.getBytes(StandardCharsets.UTF_8)
    val y = b.getBytes(StandardCharsets.UTF_8)
    val n = math.min(x.length, y.length)
    var i = 0
    while (i < n) {
      val d = (x(i) & 0xff) - (y(i) & 0xff)
      if (d != 0) return d
      i += 1
    }
    x.length - y.length
  }

  val ordering: Ordering[String] = new Ordering[String] {
    def compare(a: String, b: String): Int = ByteOrder.compare(a, b)
  }

  /** NFC-normalizes every element first, then de-duplicates and sorts by byte order, so canonically
    * equivalent inputs give one list (N3).
    */
  def sortedDistinct(xs: List[String]): List[String] =
    xs.map(Hashing.nfc).distinct.sorted(ordering)
}

/** Canonical ordering of undirected pairs (decision C4): the pair (a, b) is canonical when
  * `ByteOrder.compare(a, b) < 0`. Self-pairs are never canonical.
  */
object UndirectedPair {

  def isCanonical(a: String, b: String): Boolean = ByteOrder.compare(a, b) < 0

  /** Orders the pair, or throws for a self-pair. */
  def canonical(a: String, b: String): (String, String) = {
    val c = ByteOrder.compare(a, b)
    if (c == 0) throw new IllegalArgumentException("self-pair is not a valid coauthor pair")
    if (c < 0) (a, b) else (b, a)
  }

  /** Orders the pair; None for a self-pair (self-pairs created by identity resolution are dropped).
    */
  def canonicalOrDrop(a: String, b: String): Option[(String, String)] =
    if (a == b) None else Some(canonical(a, b))

  /** Orders (idA, posA) and (idB, posB) by ID in byte order, keeping each position with its ID.
    * None for a self-pair (equal IDs). The result is ((firstId, firstPos), (secondId, secondPos)).
    */
  def canonicalWithPositions(
      idA: String,
      posA: Int,
      idB: String,
      posB: Int
  ): Option[((String, Int), (String, Int))] =
    if (idA == idB) None
    else if (ByteOrder.compare(idA, idB) < 0) Some(((idA, posA), (idB, posB)))
    else Some(((idB, posB), (idA, posA)))
}
