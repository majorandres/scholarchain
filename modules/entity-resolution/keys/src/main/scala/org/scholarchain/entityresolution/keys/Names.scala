package org.scholarchain.entityresolution.keys

import java.text.Normalizer

/** A person name split for matching. All parts are folded with [[Text.fold]].
  *
  * @param family
  *   family-name tokens ("dos", "santos"); hyphenated families give several tokens
  * @param givenNames
  *   given-name tokens, initials included ("zhi", "wei"; or "s", "n" for "S. N.")
  * @param dblpSuffix
  *   the dblp four-digit disambiguation suffix ("0001"), kept as a feature. It is stripped from
  *   `family` and `givenNames`, so "Wei Wang 0001" and "Wei Wang" have equal family and given.
  */
final case class ParsedName(
    family: Vector[String],
    givenNames: Vector[String],
    dblpSuffix: Option[String]
) {
  def isEmpty: Boolean = family.isEmpty && givenNames.isEmpty

  /** Family tokens concatenated: "van der berg" and "vanderberg" give the same key. */
  def familyKey: String = family.mkString

  /** Given tokens concatenated: "zhi wei" and "zhiwei" give the same key. */
  def givenKey: String = givenNames.mkString

  /** One initial per given token. */
  def initials: Vector[String] = givenNames.map(Text.firstCodePoint)

  def firstInitial: Option[String] = initials.headOption

  /** Canonical form without the suffix: "family, given" or just "family". */
  def canonical: String =
    if (givenNames.isEmpty) family.mkString(" ")
    else family.mkString(" ") + ", " + givenNames.mkString(" ")

  /** Canonical form with the suffix kept, so two different "0001"/"0002" persons stay apart. */
  def canonicalWithSuffix: String = canonical + dblpSuffix.map(" " + _).getOrElse("")

  /** The pair (familyKey, firstInitial or "_"), the researcher block key core. */
  def familyInitialKey: String = familyKey + "|" + firstInitial.getOrElse(Names.NoInitial)
}

object Names {

  /** Placeholder initial in keys of single-token names. */
  val NoInitial: String = "_"

  /** True when the two given-name initial sequences agree over the shorter one. False when either
    * name has no given part (nothing to compare). This is the definition behind the feature
    * `f1.given_initials_compatible`.
    */
  def initialsCompatible(a: ParsedName, b: ParsedName): Boolean =
    a.givenNames.nonEmpty && b.givenNames.nonEmpty && {
      val ia = a.initials
      val ib = b.initials
      val k = math.min(ia.size, ib.size)
      ia.take(k) == ib.take(k)
    }

  /** Compatible names for the deterministic bibliographic path (Phase 5, E6 path 2): the same
    * non-empty family-name key and compatible given-name initials. Both names must have a given
    * part, so a bare surname is never compatible. The dblp suffix is ignored, as in matching.
    * Symmetric.
    */
  def compatible(a: ParsedName, b: ParsedName): Boolean =
    a.family.nonEmpty && a.familyKey == b.familyKey && initialsCompatible(a, b)

  private val DblpSuffix = "(?s)^(.*\\S)\\s+([0-9]{4})$".r

  private val Particles: Set[String] = Set(
    "van",
    "von",
    "der",
    "den",
    "de",
    "del",
    "della",
    "di",
    "da",
    "dos",
    "das",
    "do",
    "du",
    "la",
    "le",
    "bin",
    "ibn",
    "al",
    "el",
    "ter",
    "ten",
    "het",
    "op",
    "zu",
    "zur"
  )

  private val Generational: Set[String] = Set("jr", "sr", "ii", "iii", "iv")

  private def dropGenerational(tokens: Vector[String], minRemaining: Int): Vector[String] =
    if (tokens.size > minRemaining && Generational.contains(tokens.last)) tokens.init else tokens

  /** Parses a raw name.
    *
    *   - A trailing four-digit token is the dblp suffix when `detectDblpSuffix` is true and a
    *     letter remains. Pass false for sources that are not dblp.
    *   - A comma means "Family, Given". Otherwise the order is "Given Family": the family is the
    *     last whitespace-separated chunk plus directly preceding particles (van, von, de, dos, ...)
    *     that start with a lower-case letter in the raw text ("Hoang Van Nam" keeps "Van" as a
    *     given name). At least one chunk always stays a given name.
    *   - Hyphens and dots separate tokens inside a chunk ("Zhi-Wei", "S.N."), but a hyphenated
    *     chunk stays one family unit, so "Garcia-Lopez, Ana" and "Ana Garcia-Lopez" agree.
    *   - Trailing generational tokens (Jr, Sr, II, III, IV) are dropped.
    *   - A single token is a family name with no given name.
    *   - Known limit: "Wang Z." (family first, no comma) is read as "Given Family".
    */
  def parse(raw: String, detectDblpSuffix: Boolean = true): ParsedName = {
    val nfkc = Normalizer.normalize(raw, Normalizer.Form.NFKC).trim
    val (rest, suffix) =
      if (detectDblpSuffix) nfkc match {
        case DblpSuffix(r, s) if r.exists(Character.isLetter(_)) => (r, Some(s))
        case _                                                   => (nfkc, None)
      }
      else (nfkc, None)
    val comma = rest.indexOf(',')
    val famRaw = if (comma >= 0) rest.substring(0, comma) else ""
    val fam0 = Text.words(famRaw)
    if (comma >= 0 && fam0.nonEmpty) {
      val gs = dropGenerational(Text.words(rest.substring(comma + 1)), 1)
      ParsedName(fam0, gs, suffix)
    } else {
      val text = if (comma >= 0) rest.substring(comma + 1) else rest
      givenFamily(text, suffix)
    }
  }

  private def givenFamily(text: String, suffix: Option[String]): ParsedName = {
    val chunks: Vector[(String, Vector[String])] = text
      .split("\\s+")
      .iterator
      .filter(_.nonEmpty)
      .map(c => (c, Text.words(c)))
      .filter(_._2.nonEmpty)
      .toVector
    val trimmed =
      if (chunks.size >= 3 && Generational.contains(chunks.last._2.mkString)) chunks.init
      else chunks
    if (trimmed.isEmpty) ParsedName(Vector.empty, Vector.empty, suffix)
    else if (trimmed.size == 1) ParsedName(trimmed.head._2, Vector.empty, suffix)
    else {
      var start = trimmed.size - 1
      while (start - 1 >= 1 && isParticle(trimmed(start - 1))) start -= 1
      val family = trimmed.drop(start).flatMap(_._2)
      val gs = trimmed.take(start).flatMap(_._2)
      ParsedName(family, gs, suffix)
    }
  }

  private def isParticle(chunk: (String, Vector[String])): Boolean = {
    val (rawChunk, ws) = chunk
    ws.size == 1 && Particles.contains(ws.head) && Character.isLowerCase(rawChunk.codePointAt(0))
  }
}
