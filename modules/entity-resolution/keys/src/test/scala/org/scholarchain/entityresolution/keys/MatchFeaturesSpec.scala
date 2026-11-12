package org.scholarchain.entityresolution.keys

class MatchFeaturesSpec extends munit.FunSuite {

  import MatchFeatures.Name

  private def rp(
      name: String,
      year: Option[Int] = None,
      venue: Option[String] = None,
      co: List[String] = Nil,
      aff: Option[String] = None,
      ids: List[String] = Nil
  ): ResearcherProfile = ResearcherProfile(name, year, venue, co, aff, ids)

  private def wp(
      title: String,
      year: Option[Int] = None,
      venue: Option[String] = None,
      authors: List[String] = Nil,
      ids: List[String] = Nil
  ): WorkProfile = WorkProfile(title, year, venue, authors, ids)

  private val Orcid1 = "orcid:0000-0002-1825-0097"

  private val researchers: List[ResearcherProfile] = List(
    rp(""),
    rp("   "),
    rp("Plato"),
    rp("Wei Wang"),
    rp("Wei Wang 0001", Some(2018), Some("VLDB"), List("Jiawei Han", "Philip S. Yu"), Some("MIT")),
    rp(
      "Wei Wang 0002",
      Some(2020),
      Some("VLDB"),
      List("Jiawei Han"),
      Some("Massachusetts Institute of Technology")
    ),
    rp("Wang, W.", Some(2001), None, List("Xu Chen"), None, List(Orcid1)),
    rp(
      "Wen Wang",
      Some(2021),
      Some("KDD"),
      Nil,
      Some("Univ Zurich"),
      List("orcid:0000-0003-4790-136X")
    ),
    rp("Zhi-Wei Wang", None, None, Nil, None, List("https://orcid.org/0000-0002-1825-0097")),
    rp("Zhiwei Wang"),
    rp("Marc Boullé", Some(2009), None, Nil, None, List("dblp:homepages/b/MarcBoulle")),
    rp("Marc Boullé", Some(2010), None, Nil, None, List("dblp:homepages/b/MarcBoulle2")),
    rp(
      "Mueller, Hans",
      Some(2000),
      Some("ICDE"),
      List("A B", "Wei Wang"),
      Some("ETH"),
      List("doi:not an id", "bogus")
    ),
    rp("王伟", Some(2022)),
    rp("x " * 5000 + "Long", Some(1990))
  )

  private val works: List[WorkProfile] = List(
    wp(""),
    wp(
      "<i>O</i>-Notation.",
      Some(2009),
      Some("Proc. VLDB"),
      List("Burt Kaliski"),
      List("doi:10.1000/ABC")
    ),
    wp(
      "O-notation",
      Some(2010),
      Some("proc vldb"),
      List("Kaliski, Burt"),
      List("https://doi.org/10.1000/abc")
    ),
    wp("Machine Mentality?", Some(2005), None, List("Istvan S. N. Berkeley", "Claiborne Rice")),
    wp("Machine mentality", None, Some("Minds"), List("Claiborne Rice"), List("doi:10.1000/other")),
    wp("word " * 100000, Some(2020)),
    wp("word " * 100000 + "x", Some(2021), None, List("A B"), List("dblp:conf/x/Y20")),
    wp("Café", Some(1999)),
    wp("Café", Some(1999), None, Nil, List("dblp:conf/x/Z20"))
  )

  test("every researcher feature is symmetric, finite, versioned and documented") {
    for (a <- researchers; b <- researchers) {
      val ab = MatchFeatures.researcherFeatures(a, b)
      val ba = MatchFeatures.researcherFeatures(b, a)
      assertEquals(ab, ba, a.name.take(20) + " / " + b.name.take(20))
      ab.foreach { case (k, v) =>
        assert(k.startsWith("f1."), k)
        assert(!v.isNaN && !v.isInfinity && v >= 0.0, k + "=" + v)
        assert(MatchFeatures.ResearcherFeatureNames.contains(k), k)
      }
    }
  }

  test("every work feature is symmetric, finite, versioned and documented") {
    for (a <- works; b <- works) {
      val ab = MatchFeatures.workFeatures(a, b)
      val ba = MatchFeatures.workFeatures(b, a)
      assertEquals(ab, ba)
      ab.foreach { case (k, v) =>
        assert(k.startsWith("f1."), k)
        assert(!v.isNaN && !v.isInfinity && v >= 0.0, k + "=" + v)
        assert(MatchFeatures.WorkFeatureNames.contains(k), k)
      }
    }
  }

  test("similarity measures are symmetric on awkward strings") {
    val ss = List("", "a", "ab", "abab", "baba", "martha", "marhta", "dixon", "dicksonx", "王伟")
    for (a <- ss; b <- ss) assertEquals(Similarity.jaroWinkler(a, b), Similarity.jaroWinkler(b, a))
    assertEqualsDouble(Similarity.jaroWinkler("martha", "marhta"), 0.9611, 0.001)
    assertEqualsDouble(Similarity.jaroWinkler("dixon", "dicksonx"), 0.8133, 0.001)
    assertEquals(Similarity.jaroWinkler("same", "same"), 1.0)
    assertEquals(Similarity.jaroWinkler("abc", "xyz"), 0.0)
  }

  test("dblp suffix: two different persons must not look identical") {
    val f = MatchFeatures.researcherFeatures(rp("Wei Wang 0001"), rp("Wei Wang 0002"))
    assertEquals(f(Name.NameExact), 1.0)
    assertEquals(f(Name.DblpSuffixConflict), 1.0)
    assertEquals(f(Name.DblpSuffixEqual), 0.0)
    val same = MatchFeatures.researcherFeatures(rp("Wei Wang 0001"), rp("Wang, Wei 0001"))
    assertEquals(same(Name.DblpSuffixEqual), 1.0)
    assertEquals(same(Name.DblpSuffixConflict), 0.0)
    val one = MatchFeatures.researcherFeatures(rp("Wei Wang"), rp("Wei Wang 0001"))
    assertEquals(one(Name.DblpSuffixOneSided), 1.0)
    assertEquals(one(Name.DblpSuffixConflict), 0.0)
  }

  test("name order, case and Unicode form give identical name features") {
    val f = MatchFeatures.researcherFeatures(rp("Marc Boullé"), rp("BOULLE, marc"))
    assertEquals(f(Name.NameExact), 1.0)
    assertEquals(f(Name.NameFamilyJw), 1.0)
    assertEquals(f(Name.NameTrigramDice), 1.0)
    val g = MatchFeatures.researcherFeatures(rp("Marc Boullé"), rp("Marc Boullé"))
    assertEquals(g(Name.NameExact), 1.0)
  }

  test("initial compatibility and full given-name conflict") {
    val a = MatchFeatures.researcherFeatures(rp("W. Wang"), rp("Wei Wang"))
    assertEquals(a(Name.GivenInitialMatch), 1.0)
    assertEquals(a(Name.GivenInitialsCompatible), 1.0)
    assertEquals(a(Name.GivenFullConflict), 0.0)
    assertEquals(a(Name.NameExact), 0.0)
    val b = MatchFeatures.researcherFeatures(rp("Wei Wang"), rp("Wen Wang"))
    assertEquals(b(Name.GivenFullConflict), 1.0)
    assertEquals(b(Name.GivenInitialMatch), 1.0)
    val c = MatchFeatures.researcherFeatures(rp("Zhi-Wei Wang"), rp("Z. Wang"))
    assertEquals(c(Name.GivenInitialsCompatible), 1.0)
    val d = MatchFeatures.researcherFeatures(rp("Zhi-Wei Wang"), rp("Z. Q. Wang"))
    assertEquals(d(Name.GivenInitialsCompatible), 0.0)
    val e = MatchFeatures.researcherFeatures(rp("Li Wang"), rp("Wei Wang"))
    assertEquals(e(Name.GivenInitialMatch), 0.0)
  }

  test("single-token and empty names: given features are absent, never zero") {
    val f = MatchFeatures.researcherFeatures(rp("Plato"), rp("Wei Wang"))
    assertEquals(f(Name.NameSingleToken), 1.0)
    assert(!f.contains(Name.NameGivenJw))
    assert(!f.contains(Name.GivenInitialMatch))
    val e = MatchFeatures.researcherFeatures(rp(""), rp("   "))
    assert(!e.contains(Name.NameFamilyExact))
    assert(!e.contains(Name.NameTrigramDice))
    assertEquals(e(Name.IdAnyConflict), 0.0)
  }

  test("year, venue, coauthor and affiliation features; absent when unknown") {
    val a = rp(
      "Wei Wang",
      Some(2018),
      Some("Proc. VLDB"),
      List("Jiawei Han", "Philip S. Yu", "Wei Wang"),
      Some("MIT")
    )
    val b = rp("Wei Wang", Some(2021), Some("proc vldb"), List("Han, Jiawei", "X Y"), Some("mit"))
    val f = MatchFeatures.researcherFeatures(a, b)
    assertEquals(f(Name.YearDistance), 3.0)
    assertEquals(f(Name.VenueEqual), 1.0)
    assertEquals(f(Name.CoauthorOverlapCount), 1.0)
    assertEqualsDouble(f(Name.CoauthorJaccard), 1.0 / 3.0, 1e-12) // self name excluded
    assertEquals(f(Name.AffiliationEqual), 1.0)
    assertEquals(f(Name.AffiliationTokenJaccard), 1.0)
    val g = MatchFeatures.researcherFeatures(rp("Wei Wang"), b)
    assert(!g.contains(Name.YearDistance))
    assert(!g.contains(Name.VenueEqual))
    assert(!g.contains(Name.CoauthorJaccard))
    assert(!g.contains(Name.AffiliationEqual))
  }

  test("exact IDs: agreement, conflict, URL forms, malformed IDs are dropped") {
    val agree = MatchFeatures.researcherFeatures(
      rp("A B", ids = List(Orcid1)),
      rp("C D", ids = List("https://orcid.org/0000-0002-1825-0097"))
    )
    assertEquals(agree(Name.idAgree("orcid")), 1.0)
    assertEquals(agree(Name.idConflict("orcid")), 0.0)
    assertEquals(agree(Name.IdAnyAgree), 1.0)
    val conflict = MatchFeatures.researcherFeatures(
      rp("A B", ids = List(Orcid1)),
      rp("A B", ids = List("orcid:0000-0003-4790-136X"))
    )
    assertEquals(conflict(Name.idConflict("orcid")), 1.0)
    assertEquals(conflict(Name.idAgree("orcid")), 0.0)
    assertEquals(conflict(Name.IdAnyConflict), 1.0)
    val bad = MatchFeatures.researcherFeatures(
      rp("A B", ids = List("orcid:0000-0002-1825-0098", "junk", "doi:")),
      rp("A B", ids = List(Orcid1))
    )
    assertEquals(bad(Name.IdAnyConflict), 0.0) // invalid check digit is not an ID
    val one = MatchFeatures.researcherFeatures(rp("A B", ids = List(Orcid1)), rp("A B"))
    assertEquals(one(Name.IdAnyConflict), 0.0)
    assertEquals(one(Name.IdAnyAgree), 0.0)
  }

  test("ExactIds reuses core normalization") {
    assertEquals(ExactIds.canonical("https://doi.org/10.1000/ABC"), Some("doi:10.1000/abc"))
    assertEquals(ExactIds.canonical("DOI:10.1000/ABC"), Some("doi:10.1000/abc"))
    assertEquals(ExactIds.canonical("openalex:https://openalex.org/W123"), Some("openalex:W123"))
    assertEquals(ExactIds.canonical("https://openalex.org/A55"), Some("openalex:A55"))
    assertEquals(ExactIds.canonical("orcid:0000-0003-4790-136x"), Some("orcid:0000-0003-4790-136X"))
    assertEquals(ExactIds.canonical("orcid:nope"), None)
    assertEquals(ExactIds.canonical("doi:%zz"), None)
    assertEquals(ExactIds.canonical("https://doi.org/10.1000/%zz"), None)
    assertEquals(ExactIds.canonical(""), None)
    assertEquals(ExactIds.canonical("mailto:x"), None)
  }

  test("work features: markup, near-duplicate titles, ids, authors") {
    val a = works(1)
    val b = works(2)
    val f = MatchFeatures.workFeatures(a, b)
    assertEquals(f(Name.TitleExact), 1.0)
    assertEquals(f(Name.TitleTokenJaccard), 1.0)
    assertEquals(f(Name.TitleLengthRatio), 1.0)
    assertEquals(f(Name.YearDistance), 1.0)
    assertEquals(f(Name.VenueEqual), 1.0)
    assertEquals(f(Name.FirstAuthorKeyEqual), 1.0)
    assertEquals(f(Name.AuthorCountEqual), 1.0)
    assertEquals(f(Name.idAgree("doi")), 1.0)
    val g = MatchFeatures.workFeatures(works(3), works(4))
    assertEquals(g(Name.TitleExact), 1.0) // punctuation and case are normalized away
    assertEqualsDouble(g(Name.AuthorKeyJaccard), 0.5, 1e-12)
    assertEquals(g(Name.idConflict("doi")), 0.0)
    assert(!g.contains(Name.YearDistance))
    val h = MatchFeatures.workFeatures(works(4), works(1))
    assertEquals(h(Name.TitleExact), 0.0)
    assert(h(Name.TitleTokenJaccard) < 0.5)
    val dc = MatchFeatures.workFeatures(
      wp("A", ids = List("doi:10.1000/a")),
      wp("A", ids = List("doi:10.1000/b"))
    )
    assertEquals(dc(Name.idConflict("doi")), 1.0)
  }

  test("very long titles stay finite and fast") {
    val f = MatchFeatures.workFeatures(works(5), works(6))
    assert(f(Name.TitleTokenJaccard) > 0.0)
    assert(f(Name.TitleLengthRatio) <= 1.0)
  }

  test("feature names are unique, sorted and start with the version") {
    for (l <- List(MatchFeatures.ResearcherFeatureNames, MatchFeatures.WorkFeatureNames)) {
      assertEquals(l, l.sorted)
      assertEquals(l.distinct, l)
      assert(l.forall(_.startsWith(MatchFeatures.FeatureVersion + ".")))
    }
  }
}
