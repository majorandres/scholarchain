package org.scholarchain.entityresolution.keys

import java.text.Normalizer
import java.util.Locale

/** Pure text normalization (normalization policy `n1`). Deterministic, locale-independent, no I/O.
  *
  * Folding policy ([[fold]]), applied in this order:
  *   1. NFKC (compatibility composition: fullwidth forms, ligatures, non-breaking spaces).
  *   2. Lower-casing with `Locale.ROOT`.
  *   3. NFD, then removal of combining marks that follow a Latin, Greek or Cyrillic base letter.
  *      Marks on other scripts (Devanagari vowel signs, Thai, ...) are kept, because they carry
  *      meaning there. Format characters (zero-width joiners, soft hyphen) are always removed.
  *   4. Fixed letter folds that NFD does not decompose: ss for sharp s, ae, oe, o with stroke, d
  *      with stroke, eth, l with stroke, dotless i, thorn, and final sigma to sigma.
  *   5. NFC.
  *
  * Not folded, by decision: cross-script confusables (Cyrillic "a" stays different from Latin "a"),
  * because folding them would merge distinct strings; and German umlaut transliteration ("Mueller"
  * stays different from "Muller"). Both are visible to Phase 5 as lower similarity, not hidden.
  */
object Text {

  /** Version of the normalization policy. A change here changes keys and features. */
  val NormalizationVersion: String = "n1"

  private val MarkupTag = "</?[A-Za-z][^<>]*>".r
  private val EntityRef = "&(#[0-9]{1,7}|#[xX][0-9A-Fa-f]{1,6}|amp|lt|gt|quot|apos);".r

  private val Special: Map[Int, String] = Map(
    0x00df -> "ss", // sharp s
    0x00e6 -> "ae", // ae ligature
    0x0153 -> "oe", // oe ligature
    0x00f8 -> "o", // o with stroke
    0x0111 -> "d", // d with stroke
    0x00f0 -> "d", // eth
    0x0142 -> "l", // l with stroke
    0x0131 -> "i", // dotless i
    0x00fe -> "th", // thorn
    0x03c2 -> "σ" // final sigma to sigma
  )

  private def isCombiningMark(cp: Int): Boolean = {
    val t = Character.getType(cp)
    t == Character.NON_SPACING_MARK.toInt || t == Character.ENCLOSING_MARK.toInt ||
    t == Character.COMBINING_SPACING_MARK.toInt
  }

  private def isFormat(cp: Int): Boolean = Character.getType(cp) == Character.FORMAT.toInt

  private def foldsMarks(base: Int): Boolean = {
    val s = Character.UnicodeScript.of(base)
    s == Character.UnicodeScript.LATIN || s == Character.UnicodeScript.GREEK ||
    s == Character.UnicodeScript.CYRILLIC
  }

  /** See the object documentation. Whitespace and punctuation are left as they are. */
  def fold(s: String): String = {
    val lower = Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
    val nfd = Normalizer.normalize(lower, Normalizer.Form.NFD)
    val sb = new java.lang.StringBuilder(nfd.length)
    var lastBase = -1
    var i = 0
    while (i < nfd.length) {
      val cp = nfd.codePointAt(i)
      i += Character.charCount(cp)
      if (isFormat(cp)) ()
      else if (isCombiningMark(cp)) {
        if (!(lastBase >= 0 && foldsMarks(lastBase))) sb.appendCodePoint(cp)
      } else {
        lastBase = cp
        Special.get(cp) match {
          case Some(r) => sb.append(r)
          case None    => sb.appendCodePoint(cp)
        }
      }
    }
    Normalizer.normalize(sb.toString, Normalizer.Form.NFC)
  }

  private def isApostrophe(cp: Int): Boolean =
    cp == '\''.toInt || cp == 0x2019 || cp == 0x2018 || cp == 0x02bc

  private def isWordChar(cp: Int): Boolean =
    Character.isLetterOrDigit(cp) || isCombiningMark(cp)

  /** Folds, drops apostrophes (O'Brien becomes obrien), turns every other non-letter, non-digit
    * character (spaces, hyphens, dots, commas, brackets) into a separator, and splits.
    */
  def words(s: String): Vector[String] = {
    val f = fold(s)
    val sb = new java.lang.StringBuilder(f.length)
    var i = 0
    while (i < f.length) {
      val cp = f.codePointAt(i)
      i += Character.charCount(cp)
      if (isApostrophe(cp)) ()
      else if (isWordChar(cp)) sb.appendCodePoint(cp)
      else sb.append(' ')
    }
    sb.toString.split(" ").iterator.filter(_.nonEmpty).toVector
  }

  /** `words` joined by one space: folded, punctuation-free, whitespace-collapsed. */
  def normalizeLabel(s: String): String = words(s).mkString(" ")

  /** Removes inline markup tags (`<i>`, `<sub>`, `<sup>`, `<tt>`, ...) without adding a space, so
    * `H<sub>2</sub>O` becomes `H2O`, then decodes one level of the five XML entities and numeric
    * character references that a parser may have left (`&amp;`). The input is untrusted text and is
    * never interpreted.
    */
  def stripMarkup(s: String): String = {
    val noTags = MarkupTag.replaceAllIn(s, "")
    EntityRef.replaceAllIn(
      noTags,
      m => {
        val body = m.group(1)
        val decoded: String = body match {
          case "amp"  => "&"
          case "lt"   => "<"
          case "gt"   => ">"
          case "quot" => "\""
          case "apos" => "'"
          case num    =>
            val cp =
              if (num.charAt(1) == 'x' || num.charAt(1) == 'X')
                Integer.parseInt(num.substring(2), 16)
              else Integer.parseInt(num.substring(1))
            if (Character.isValidCodePoint(cp) && cp != 0 && !Character.isSurrogate(cp.toChar))
              new String(Character.toChars(cp))
            else ""
        }
        scala.util.matching.Regex.quoteReplacement(decoded)
      }
    )
  }

  /** Title normalization: markup stripped, then `normalizeLabel`. */
  def normalizeTitle(s: String): String = normalizeLabel(stripMarkup(s))

  /** All title tokens, in order. */
  def titleTokens(s: String): Vector[String] = words(stripMarkup(s))

  private val TitleStopwords: Set[String] = Set(
    "a",
    "an",
    "and",
    "as",
    "at",
    "by",
    "for",
    "from",
    "in",
    "into",
    "of",
    "on",
    "or",
    "the",
    "to",
    "with"
  )

  /** Title tokens without the fixed stopword list. If that leaves nothing, all tokens. */
  def significantTitleTokens(s: String): Vector[String] = {
    val all = titleTokens(s)
    val sig = all.filterNot(TitleStopwords.contains)
    if (sig.nonEmpty) sig else all
  }

  /** First code point of a token, as a string; "" for an empty token. */
  def firstCodePoint(token: String): String =
    if (token.isEmpty) "" else new String(Character.toChars(token.codePointAt(0)))

  /** Truncates to at most `n` code points, never splitting a surrogate pair. */
  def clip(s: String, n: Int): String =
    if (s.codePointCount(0, s.length) <= n) s else s.substring(0, s.offsetByCodePoints(0, n))
}
