package org.scholarchain.entityresolution.keys

/** Raw attributes of one researcher mention. Strings are untrusted source text. */
final case class ResearcherProfile(
    name: String,
    year: Option[Int],
    venue: Option[String],
    coauthors: List[String],
    affiliation: Option[String],
    externalIds: List[String]
)

/** Raw attributes of one work. `authors` are in author order. */
final case class WorkProfile(
    title: String,
    year: Option[Int],
    venue: Option[String],
    authors: List[String],
    externalIds: List[String]
)

/** A researcher profile parsed once, so that block-internal pair loops do not re-parse. */
final case class PreparedResearcher(
    name: ParsedName,
    nameText: String,
    year: Option[Int],
    venue: Option[String],
    coauthorKeys: Set[String],
    affiliation: Option[String],
    affiliationTokens: Set[String],
    ids: Map[String, Set[String]]
)

final case class PreparedWork(
    titleNorm: String,
    titleTokens: Set[String],
    year: Option[Int],
    venue: Option[String],
    authorKeys: Vector[String],
    ids: Map[String, Set[String]]
)

/** Deterministic match features (feature version `f1`). Each function returns a
  * `Map[String, Double]` for `MatchCandidate.features`. Every feature is finite and symmetric:
  * `f(a, b) == f(b, a)`.
  *
  * A feature whose inputs are unknown on either side is absent from the map; absence means
  * "unknown", never zero. Only the exact-ID and flag features whose zero is a real fact (no shared
  * ID, no conflict) are always present. There is no score, threshold or decision here (Phase 5).
  */
object MatchFeatures {

  /** Feature definition version. Every feature name starts with `f1.`. */
  val FeatureVersion: String = "f1"

  private def n(s: String): String = FeatureVersion + "." + s

  private def flag(b: Boolean): Double = if (b) 1.0 else 0.0

  // ----- feature names ---------------------------------------------------------------------

  object Name {
    val NameFamilyExact: String = n("name_family_exact")
    val NameFamilyJw: String = n("name_family_jw")
    val NameGivenJw: String = n("name_given_jw")
    val NameTrigramDice: String = n("name_trigram_dice")
    val NameExact: String = n("name_exact")
    val NameSingleToken: String = n("name_single_token")
    val GivenInitialMatch: String = n("given_initial_match")
    val GivenInitialsCompatible: String = n("given_initials_compatible")
    val GivenFullConflict: String = n("given_full_conflict")
    val DblpSuffixEqual: String = n("dblp_suffix_equal")
    val DblpSuffixConflict: String = n("dblp_suffix_conflict")
    val DblpSuffixOneSided: String = n("dblp_suffix_one_sided")
    val YearDistance: String = n("year_distance")
    val VenueEqual: String = n("venue_equal")
    val CoauthorOverlapCount: String = n("coauthor_overlap_count")
    val CoauthorJaccard: String = n("coauthor_jaccard")
    val AffiliationEqual: String = n("affiliation_equal")
    val AffiliationTokenJaccard: String = n("affiliation_token_jaccard")
    val TitleExact: String = n("title_exact")
    val TitleTokenJaccard: String = n("title_token_jaccard")
    val TitleTrigramDice: String = n("title_trigram_dice")
    val TitleLengthRatio: String = n("title_length_ratio")
    val FirstAuthorKeyEqual: String = n("first_author_key_equal")
    val AuthorKeyJaccard: String = n("author_key_jaccard")
    val AuthorCountEqual: String = n("author_count_equal")
    val IdAnyAgree: String = n("id_any_agree")
    val IdAnyConflict: String = n("id_any_conflict")
    def idAgree(ns: String): String = n("id_" + ns + "_agree")
    def idConflict(ns: String): String = n("id_" + ns + "_conflict")
  }

  private val IdNames: List[String] =
    ExactIds.Namespaces.toList.flatMap(ns => List(Name.idAgree(ns), Name.idConflict(ns))) ++
      List(Name.IdAnyAgree, Name.IdAnyConflict)

  /** Every name `researcherFeatures` can emit, sorted. */
  val ResearcherFeatureNames: List[String] = (List(
    Name.NameFamilyExact,
    Name.NameFamilyJw,
    Name.NameGivenJw,
    Name.NameTrigramDice,
    Name.NameExact,
    Name.NameSingleToken,
    Name.GivenInitialMatch,
    Name.GivenInitialsCompatible,
    Name.GivenFullConflict,
    Name.DblpSuffixEqual,
    Name.DblpSuffixConflict,
    Name.DblpSuffixOneSided,
    Name.YearDistance,
    Name.VenueEqual,
    Name.CoauthorOverlapCount,
    Name.CoauthorJaccard,
    Name.AffiliationEqual,
    Name.AffiliationTokenJaccard
  ) ++ IdNames).sorted

  /** Every name `workFeatures` can emit, sorted. */
  val WorkFeatureNames: List[String] = (List(
    Name.TitleExact,
    Name.TitleTokenJaccard,
    Name.TitleTrigramDice,
    Name.TitleLengthRatio,
    Name.YearDistance,
    Name.VenueEqual,
    Name.FirstAuthorKeyEqual,
    Name.AuthorKeyJaccard,
    Name.AuthorCountEqual
  ) ++ IdNames).sorted

  // ----- exact identifiers -------------------------------------------------------------------

  /** Agreement and conflict per namespace. Agree: a shared canonical ID. Conflict: both sides have
    * IDs in the namespace and share none. These are facts for the policy; this function does not
    * merge or reject.
    */
  def exactIdFeatures(
      a: Map[String, Set[String]],
      b: Map[String, Set[String]]
  ): Map[String, Double] = {
    val per = ExactIds.Namespaces.toList.map { ns =>
      val x = a.getOrElse(ns, Set.empty[String])
      val y = b.getOrElse(ns, Set.empty[String])
      val agree = x.intersect(y).nonEmpty
      val conflict = x.nonEmpty && y.nonEmpty && !agree
      (ns, agree, conflict)
    }
    per.flatMap { case (ns, ag, co) =>
      List(Name.idAgree(ns) -> flag(ag), Name.idConflict(ns) -> flag(co))
    }.toMap ++ Map(
      Name.IdAnyAgree -> flag(per.exists(_._2)),
      Name.IdAnyConflict -> flag(per.exists(_._3))
    )
  }

  // ----- researchers -------------------------------------------------------------------------

  def prepare(p: ResearcherProfile): PreparedResearcher = {
    val parsed = Names.parse(p.name)
    val cos = p.coauthors
      .map(Names.parse(_))
      .filter(_.family.nonEmpty)
      .map(c => c.familyKey + ":" + c.firstInitial.getOrElse(Names.NoInitial))
      .toSet
    val aff = p.affiliation.map(Text.normalizeLabel).filter(_.nonEmpty)
    PreparedResearcher(
      parsed,
      (parsed.family ++ parsed.givenNames).mkString(" "),
      p.year,
      p.venue.map(Text.normalizeLabel).filter(_.nonEmpty),
      cos,
      aff,
      aff.map(_.split(" ").toSet).getOrElse(Set.empty),
      ExactIds.byNamespace(p.externalIds)
    )
  }

  private def ownKey(n: ParsedName): String =
    n.familyKey + ":" + n.firstInitial.getOrElse(Names.NoInitial)

  def researcherFeatures(a: ResearcherProfile, b: ResearcherProfile): Map[String, Double] =
    researcherFeatures(prepare(a), prepare(b))

  def researcherFeatures(a: PreparedResearcher, b: PreparedResearcher): Map[String, Double] = {
    val out = scala.collection.mutable.Map.empty[String, Double]
    val na = a.name
    val nb = b.name

    if (na.family.nonEmpty && nb.family.nonEmpty) {
      out(Name.NameFamilyExact) = flag(na.familyKey == nb.familyKey)
      out(Name.NameFamilyJw) = Similarity.jaroWinkler(na.familyKey, nb.familyKey)
      out(Name.NameExact) = flag(na.familyKey == nb.familyKey && na.givenKey == nb.givenKey)
      Similarity.dice(Similarity.trigrams(a.nameText), Similarity.trigrams(b.nameText)).foreach {
        out(Name.NameTrigramDice) = _
      }
      out(Name.NameSingleToken) = flag(na.givenNames.isEmpty || nb.givenNames.isEmpty)
    }
    if (na.givenNames.nonEmpty && nb.givenNames.nonEmpty) {
      out(Name.NameGivenJw) = Similarity.jaroWinkler(na.givenKey, nb.givenKey)
      out(Name.GivenInitialMatch) = flag(na.initials.head == nb.initials.head)
      val ia = na.initials
      val ib = nb.initials
      val k = math.min(ia.size, ib.size)
      out(Name.GivenInitialsCompatible) = flag(ia.take(k) == ib.take(k))
      val fa = na.givenNames.head
      val fb = nb.givenNames.head
      val fullA = fa.codePointCount(0, fa.length) > 1
      val fullB = fb.codePointCount(0, fb.length) > 1
      out(Name.GivenFullConflict) = flag(fullA && fullB && fa != fb)
    }
    out(Name.DblpSuffixEqual) = flag(na.dblpSuffix.nonEmpty && na.dblpSuffix == nb.dblpSuffix)
    out(Name.DblpSuffixConflict) = flag(
      na.dblpSuffix.nonEmpty && nb.dblpSuffix.nonEmpty && na.dblpSuffix != nb.dblpSuffix
    )
    out(Name.DblpSuffixOneSided) = flag(na.dblpSuffix.isEmpty != nb.dblpSuffix.isEmpty)

    for (x <- a.year; y <- b.year) out(Name.YearDistance) = math.abs(x.toLong - y.toLong).toDouble
    for (x <- a.venue; y <- b.venue) out(Name.VenueEqual) = flag(x == y)

    val selfKeys = Set(ownKey(na), ownKey(nb))
    val ca = a.coauthorKeys -- selfKeys
    val cb = b.coauthorKeys -- selfKeys
    if (ca.nonEmpty && cb.nonEmpty) {
      out(Name.CoauthorOverlapCount) = ca.intersect(cb).size.toDouble
      Similarity.jaccard(ca, cb).foreach(out(Name.CoauthorJaccard) = _)
    }

    for (x <- a.affiliation; y <- b.affiliation) out(Name.AffiliationEqual) = flag(x == y)
    Similarity.jaccard(a.affiliationTokens, b.affiliationTokens).foreach {
      out(Name.AffiliationTokenJaccard) = _
    }

    out ++= exactIdFeatures(a.ids, b.ids)
    out.toMap
  }

  // ----- works -------------------------------------------------------------------------------

  /** Titles longer than this many code points are truncated for the trigram measure only. */
  private val TrigramTitleCap = 1024

  def prepare(w: WorkProfile): PreparedWork = {
    val toks = Text.titleTokens(w.title)
    PreparedWork(
      toks.mkString(" "),
      toks.toSet,
      w.year,
      w.venue.map(Text.normalizeLabel).filter(_.nonEmpty),
      w.authors.map(Names.parse(_)).filter(_.family.nonEmpty).map(ownKey).toVector,
      ExactIds.byNamespace(w.externalIds)
    )
  }

  def workFeatures(a: WorkProfile, b: WorkProfile): Map[String, Double] =
    workFeatures(prepare(a), prepare(b))

  def workFeatures(a: PreparedWork, b: PreparedWork): Map[String, Double] = {
    val out = scala.collection.mutable.Map.empty[String, Double]
    if (a.titleNorm.nonEmpty && b.titleNorm.nonEmpty) {
      out(Name.TitleExact) = flag(a.titleNorm == b.titleNorm)
      Similarity.jaccard(a.titleTokens, b.titleTokens).foreach(out(Name.TitleTokenJaccard) = _)
      Similarity
        .dice(
          Similarity.trigrams(Text.clip(a.titleNorm, TrigramTitleCap)),
          Similarity.trigrams(Text.clip(b.titleNorm, TrigramTitleCap))
        )
        .foreach(out(Name.TitleTrigramDice) = _)
      val la = a.titleNorm.codePointCount(0, a.titleNorm.length).toDouble
      val lb = b.titleNorm.codePointCount(0, b.titleNorm.length).toDouble
      out(Name.TitleLengthRatio) = math.min(la, lb) / math.max(la, lb)
    }
    for (x <- a.year; y <- b.year) out(Name.YearDistance) = math.abs(x.toLong - y.toLong).toDouble
    for (x <- a.venue; y <- b.venue) out(Name.VenueEqual) = flag(x == y)
    for (x <- a.authorKeys.headOption; y <- b.authorKeys.headOption)
      out(Name.FirstAuthorKeyEqual) = flag(x == y)
    Similarity.jaccard(a.authorKeys.toSet, b.authorKeys.toSet).foreach {
      out(Name.AuthorKeyJaccard) = _
    }
    if (a.authorKeys.nonEmpty && b.authorKeys.nonEmpty)
      out(Name.AuthorCountEqual) = flag(a.authorKeys.size == b.authorKeys.size)
    out ++= exactIdFeatures(a.ids, b.ids)
    out.toMap
  }
}
