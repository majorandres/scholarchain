package org.scholarchain.entityresolution.keys

class NamesSpec extends munit.FunSuite {

  test("dblp suffix is detected, stripped for matching and kept as a feature") {
    val p = Names.parse("Wei Wang 0001")
    assertEquals(p.family, Vector("wang"))
    assertEquals(p.givenNames, Vector("wei"))
    assertEquals(p.dblpSuffix, Some("0001"))
    assertEquals(p.canonical, "wang, wei")
    assertEquals(p.canonicalWithSuffix, "wang, wei 0001")
    assertNotEquals(p.canonicalWithSuffix, Names.parse("Wei Wang 0002").canonicalWithSuffix)
  }

  test("a name without suffix, and with suffix detection off") {
    assertEquals(Names.parse("Wei Wang").dblpSuffix, None)
    assertEquals(Names.parse("Wei Wang 0001", detectDblpSuffix = false).family, Vector("0001"))
    assertEquals(Names.parse("Plato 0001").family, Vector("plato"))
    assertEquals(Names.parse("2020").dblpSuffix, None)
  }

  test("Family, Given and Given Family give the same parse") {
    assertEquals(Names.parse("Wang, Wei"), Names.parse("Wei Wang"))
    assertEquals(Names.parse("Wang, Zhi-Wei"), Names.parse("Zhi-Wei Wang"))
    assertEquals(Names.parse("Garcia-Lopez, Ana"), Names.parse("Ana Garcia-Lopez"))
    assertEquals(Names.parse("Wang, Wei 0001"), Names.parse("Wei Wang 0001"))
  }

  test("hyphen variants share a given key") {
    assertEquals(Names.parse("Zhi-Wei Wang").givenKey, Names.parse("Zhiwei Wang").givenKey)
    assertEquals(Names.parse("Zhi-Wei Wang").initials, Vector("z", "w"))
    assertEquals(Names.parse("Zhiwei Wang").initials, Vector("z"))
  }

  test("particles join the family only when lower-case in the source") {
    assertEquals(Names.parse("Marc van der Berg").family, Vector("van", "der", "berg"))
    assertEquals(Names.parse("Berg, Marc van der").family, Vector("berg"))
    assertEquals(Names.parse("Fernando Fernandes dos Santos").family, Vector("dos", "santos"))
    assertEquals(Names.parse("Hoang Van Nam").family, Vector("nam"))
    assertEquals(Names.parse("Hoang Van Nam").givenNames, Vector("hoang", "van"))
    // at least one chunk always stays a given name
    assertEquals(Names.parse("van der Berg").family, Vector("der", "berg"))
    assertEquals(Names.parse("van der Berg").givenNames, Vector("van"))
  }

  test("initials with dots") {
    val p = Names.parse("Istvan S. N. Berkeley")
    assertEquals(p.family, Vector("berkeley"))
    assertEquals(p.givenNames, Vector("istvan", "s", "n"))
    assertEquals(Names.parse("S.N. Berkeley").givenNames, Vector("s", "n"))
  }

  test("single-token names have a family and no given name") {
    val p = Names.parse("Plato")
    assertEquals(p.family, Vector("plato"))
    assertEquals(p.givenNames, Vector.empty[String])
    assertEquals(p.familyInitialKey, "plato|_")
    assertEquals(Names.parse("王伟").familyKey, "王伟")
  }

  test("empty and whitespace-only names are empty") {
    assert(Names.parse("").isEmpty)
    assert(Names.parse("   \t ").isEmpty)
    assert(Names.parse(", ").isEmpty)
    assert(Names.parse("0001").family.nonEmpty) // a bare number is a token, not a suffix
  }

  test("generational suffixes are dropped") {
    assertEquals(Names.parse("John Smith Jr.").family, Vector("smith"))
    assertEquals(Names.parse("Smith, John Jr.").givenNames, Vector("john"))
  }

  test("decomposed and precomposed names parse equally; diacritics fold") {
    assertEquals(Names.parse("Marc Boullé"), Names.parse("Marc Boullé"))
    assertEquals(Names.parse("Marc Boullé").family, Vector("boulle"))
    assertEquals(Names.parse("Müller, Hans"), Names.parse("Müller, Hans"))
  }

  test("very long names parse") {
    val p = Names.parse("A " * 20000 + "Smith")
    assertEquals(p.family, Vector("smith"))
    assertEquals(p.givenNames.size, 20000)
  }
}
