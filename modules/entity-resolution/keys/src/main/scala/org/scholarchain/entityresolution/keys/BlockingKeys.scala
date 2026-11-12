package org.scholarchain.entityresolution.keys

import org.scholarchain.core.Hashing

/** The result of one key level for one record. Never an empty key: a record that cannot produce a
  * key at a level gets [[KeyResult.Missing]] with a stable reason, which the job counts.
  */
sealed trait KeyResult

object KeyResult {

  /** One or more keys: non-empty, distinct, sorted by `String.compareTo`. A record is emitted under
    * every key. Candidate pairs found under several keys must be de-duplicated by the pair.
    */
  final case class Keys(keys: List[String]) extends KeyResult

  /** No key at this level. `reason` is one of [[MissingReason]]. */
  final case class Missing(reason: String) extends KeyResult
}

object MissingReason {
  val EmptyName = "empty-name"
  val NoYear = "no-year"
  val NoVenue = "no-venue"
  val NoCoauthors = "no-coauthors"
  val NoAffiliation = "no-affiliation"
  val EmptyTitle = "empty-title"
  val NoFirstAuthor = "no-first-author"
  val NoSuchLevel = "no-such-level"
}

/** One level of a scheme. Level 0 is the coarsest. */
final case class KeyLevel[I](index: Int, name: String, keysFor: I => KeyResult)

/** An ordered list of key levels. J05 starts at level 0. A block above `maxBlockSize` (a
  * configuration value, never a constant here) is re-keyed with [[refine]]; a record that has no
  * finer key, or a block that is still oversize at the last level, goes to the oversize output.
  */
final class BlockingScheme[I](val kind: String, val levels: Vector[KeyLevel[I]]) {

  def levelCount: Int = levels.size

  def keysAt(level: Int, input: I): KeyResult =
    if (level < 0 || level >= levels.size) KeyResult.Missing(MissingReason.NoSuchLevel)
    else levels(level).keysFor(input)

  def hasNextLevel(level: Int): Boolean = level + 1 < levels.size

  /** The keys at the first level after `afterLevel` that produces any, with that level's index.
    * None when no finer level applies to this record.
    */
  def refine(input: I, afterLevel: Int): Option[(Int, List[String])] = {
    var l = afterLevel + 1
    var out: Option[(Int, List[String])] = None
    while (out.isEmpty && l < levels.size) {
      levels(l).keysFor(input) match {
        case KeyResult.Keys(ks) => out = Some((l, ks))
        case _                  => ()
      }
      l += 1
    }
    out
  }
}

/** Parameters of a key scheme. They are part of the key definition: changing one changes the keys
  * and needs a new [[BlockingKeys.KeyVersion]]. `V1` is the definition of key version `k1`. Tests
  * and jobs may pass others for low-cap fixtures.
  *
  * @param yearBucketWidth
  *   width of a researcher year bucket, at least 2. Two overlapping bucketings are emitted, so
  *   years at most `width / 2` apart share a key.
  * @param maxCoauthorKeys
  *   at most this many coauthor keys per mention (smallest first)
  * @param titlePrefixTokens
  *   number of leading significant title tokens in work keys
  * @param componentMaxCodePoints
  *   each key component is clipped to this many code points, so keys stay bounded
  */
final case class KeyParams(
    yearBucketWidth: Int,
    maxCoauthorKeys: Int,
    titlePrefixTokens: Int,
    componentMaxCodePoints: Int
) {
  require(yearBucketWidth >= 2, "yearBucketWidth must be >= 2")
  require(maxCoauthorKeys >= 1, "maxCoauthorKeys must be >= 1")
  require(titlePrefixTokens >= 1, "titlePrefixTokens must be >= 1")
  require(componentMaxCodePoints >= 4, "componentMaxCodePoints must be >= 4")
}

object KeyParams {
  val V1: KeyParams = KeyParams(5, 8, 4, 48)
}

final case class ResearcherKeyInput(
    name: String,
    year: Option[Int],
    venue: Option[String],
    coauthors: List[String],
    affiliation: Option[String]
)

final case class WorkKeyInput(
    title: String,
    year: Option[Int],
    venue: Option[String],
    firstAuthor: Option[String]
)

/** Blocking keys. Pure and deterministic. Every key starts with a version prefix (`rk1` for
  * researchers, `wk1` for works) and the level index, then `|`-separated components that contain no
  * `|`. Key level definitions are in the README.
  */
object BlockingKeys {

  /** Key definition version. Appears in every key as the second and third character. */
  val KeyVersion: String = "k1"
  val ResearcherPrefix: String = "r" + KeyVersion
  val WorkPrefix: String = "w" + KeyVersion

  private val AffiliationStopwords: Set[String] = Set(
    "the",
    "and",
    "for",
    "univ",
    "university",
    "universite",
    "universitat",
    "institute",
    "inst",
    "department",
    "dept",
    "school",
    "college",
    "laboratory",
    "lab",
    "labs",
    "center",
    "centre",
    "research",
    "national",
    "faculty"
  )

  private def mk(prefix: String, level: Int, comps: Seq[String]): String =
    comps.mkString(prefix + "|" + level + "|", "|", "")

  private def comp(p: KeyParams, s: String): String =
    Text.clip(s.replace("|", ""), p.componentMaxCodePoints)

  private def sortedKeys(ks: Iterable[String]): KeyResult =
    KeyResult.Keys(ks.toList.distinct.sorted)

  // ----- researchers -----------------------------------------------------------------------

  /** Researcher scheme, levels in order:
    *   - 0 `fi`: family key and first initial. `rk1|0|wang|w`.
    *   - 1 `fi+year`: level 0 plus a year bucket; two keys per mention.
    *   - 2 `fi+year+venue`: level 1 keys plus the normalized venue.
    *   - 3 `fi+coauthor`: level 0 plus one key per coauthor (family:initial), smallest first, at
    *     most `maxCoauthorKeys`.
    *   - 4 `fi+affiliation`: level 0 plus the smallest significant affiliation token.
    */
  def researcherScheme(p: KeyParams): BlockingScheme[ResearcherKeyInput] = {
    def base(in: ResearcherKeyInput): Either[String, ParsedName] = {
      val n = Names.parse(in.name)
      if (n.family.isEmpty) Left(MissingReason.EmptyName) else Right(n)
    }
    def core(n: ParsedName): Seq[String] =
      Seq(comp(p, n.familyKey), comp(p, n.firstInitial.getOrElse(Names.NoInitial)))
    def yearTokens(y: Int): List[String] = {
      val a = Math.floorDiv(y, p.yearBucketWidth) * p.yearBucketWidth
      val shifted = y + p.yearBucketWidth / 2
      val b = Math.floorDiv(shifted, p.yearBucketWidth) * p.yearBucketWidth
      List(a.toString, b.toString + "h").distinct
    }
    def venueToken(v: String): Option[String] =
      Some(Text.normalizeLabel(v).replace(' ', '-')).filter(_.nonEmpty).map(comp(p, _))

    val l0 = KeyLevel[ResearcherKeyInput](
      0,
      "fi",
      in =>
        base(in) match {
          case Left(r)  => KeyResult.Missing(r)
          case Right(n) => KeyResult.Keys(List(mk(ResearcherPrefix, 0, core(n))))
        }
    )
    val l1 = KeyLevel[ResearcherKeyInput](
      1,
      "fi+year",
      in =>
        base(in) match {
          case Left(r)  => KeyResult.Missing(r)
          case Right(n) =>
            in.year match {
              case None    => KeyResult.Missing(MissingReason.NoYear)
              case Some(y) =>
                sortedKeys(yearTokens(y).map(t => mk(ResearcherPrefix, 1, core(n) :+ t)))
            }
        }
    )
    val l2 = KeyLevel[ResearcherKeyInput](
      2,
      "fi+year+venue",
      in =>
        base(in) match {
          case Left(r)  => KeyResult.Missing(r)
          case Right(n) =>
            (in.year, in.venue.flatMap(venueToken)) match {
              case (None, _)          => KeyResult.Missing(MissingReason.NoYear)
              case (_, None)          => KeyResult.Missing(MissingReason.NoVenue)
              case (Some(y), Some(v)) =>
                sortedKeys(yearTokens(y).map(t => mk(ResearcherPrefix, 2, core(n) ++ Seq(t, v))))
            }
        }
    )
    val l3 = KeyLevel[ResearcherKeyInput](
      3,
      "fi+coauthor",
      in =>
        base(in) match {
          case Left(r)  => KeyResult.Missing(r)
          case Right(n) =>
            val own = n.familyInitialKey
            val cos = in.coauthors
              .map(c => Names.parse(c))
              .filter(_.family.nonEmpty)
              .map(c => c.familyKey + ":" + c.firstInitial.getOrElse(Names.NoInitial))
              .filter(_ != own.replace('|', ':'))
              .distinct
              .sorted
              .take(p.maxCoauthorKeys)
            if (cos.isEmpty) KeyResult.Missing(MissingReason.NoCoauthors)
            else sortedKeys(cos.map(c => mk(ResearcherPrefix, 3, core(n) :+ comp(p, c))))
        }
    )
    val l4 = KeyLevel[ResearcherKeyInput](
      4,
      "fi+affiliation",
      in =>
        base(in) match {
          case Left(r)  => KeyResult.Missing(r)
          case Right(n) =>
            val tok = in.affiliation.toList
              .flatMap(Text.words)
              .filter(t => t.codePointCount(0, t.length) >= 3 && !AffiliationStopwords.contains(t))
              .sorted
              .headOption
            tok match {
              case None    => KeyResult.Missing(MissingReason.NoAffiliation)
              case Some(t) => KeyResult.Keys(List(mk(ResearcherPrefix, 4, core(n) :+ comp(p, t))))
            }
        }
    )
    new BlockingScheme("researcher", Vector(l0, l1, l2, l3, l4))
  }

  val ResearcherV1: BlockingScheme[ResearcherKeyInput] = researcherScheme(KeyParams.V1)

  // ----- works -----------------------------------------------------------------------------

  /** Work scheme, levels in order:
    *   - 0 `title+year`: the first `titlePrefixTokens` significant title tokens joined by `-`, and
    *     the year (`ny` when unknown). `wk1|0|bayesian-criterion-evaluating-robustness|2009`.
    *   - 1 `title+year+venue`: level 0 plus the normalized venue.
    *   - 2 `title+year+author`: level 0 plus the first author's family key and initial.
    *   - 3 `fulltitle+year`: first 16 hex characters of the SHA-256 of the whole normalized title,
    *     and the year. It splits any prefix block into groups of identical titles.
    */
  def workScheme(p: KeyParams): BlockingScheme[WorkKeyInput] = {
    def prefix(in: WorkKeyInput): Option[String] = {
      val toks = Text.significantTitleTokens(in.title).take(p.titlePrefixTokens)
      if (toks.isEmpty) None else Some(comp(p, toks.mkString("-")))
    }
    def yr(in: WorkKeyInput): String = in.year.map(_.toString).getOrElse("ny")

    val l0 = KeyLevel[WorkKeyInput](
      0,
      "title+year",
      in =>
        prefix(in) match {
          case None    => KeyResult.Missing(MissingReason.EmptyTitle)
          case Some(t) => KeyResult.Keys(List(mk(WorkPrefix, 0, Seq(t, yr(in)))))
        }
    )
    val l1 = KeyLevel[WorkKeyInput](
      1,
      "title+year+venue",
      in =>
        prefix(in) match {
          case None    => KeyResult.Missing(MissingReason.EmptyTitle)
          case Some(t) =>
            in.venue.map(v => Text.normalizeLabel(v).replace(' ', '-')).filter(_.nonEmpty) match {
              case None    => KeyResult.Missing(MissingReason.NoVenue)
              case Some(v) =>
                KeyResult.Keys(List(mk(WorkPrefix, 1, Seq(t, yr(in), comp(p, v)))))
            }
        }
    )
    val l2 = KeyLevel[WorkKeyInput](
      2,
      "title+year+author",
      in =>
        prefix(in) match {
          case None    => KeyResult.Missing(MissingReason.EmptyTitle)
          case Some(t) =>
            val a = in.firstAuthor.map(Names.parse(_)).filter(_.family.nonEmpty)
            a match {
              case None    => KeyResult.Missing(MissingReason.NoFirstAuthor)
              case Some(n) =>
                KeyResult.Keys(
                  List(
                    mk(
                      WorkPrefix,
                      2,
                      Seq(
                        t,
                        yr(in),
                        comp(p, n.familyKey) + ":" + n.firstInitial.getOrElse(Names.NoInitial)
                      )
                    )
                  )
                )
            }
        }
    )
    val l3 = KeyLevel[WorkKeyInput](
      3,
      "fulltitle+year",
      in => {
        val norm = Text.normalizeTitle(in.title)
        if (norm.isEmpty) KeyResult.Missing(MissingReason.EmptyTitle)
        else {
          val h = Hashing
            .sha256Hex(norm.getBytes(java.nio.charset.StandardCharsets.UTF_8))
            .substring(0, 16)
          KeyResult.Keys(List(mk(WorkPrefix, 3, Seq(h, yr(in)))))
        }
      }
    )
    new BlockingScheme("work", Vector(l0, l1, l2, l3))
  }

  val WorkV1: BlockingScheme[WorkKeyInput] = workScheme(KeyParams.V1)
}
