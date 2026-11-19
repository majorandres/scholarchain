package org.scholarchain.entityresolution.keys

class CompatibleNamesSpec extends munit.FunSuite {

  private def c(a: String, b: String): Boolean = Names.compatible(Names.parse(a), Names.parse(b))

  test("same family key and compatible initials are compatible, in either order") {
    assert(c("Yoshua Bengio", "Bengio, Yoshua"))
    assert(c("Y. Bengio", "Yoshua Bengio"))
    assert(c("Yoshua Bengio", "Y. Bengio"))
    assert(c("Zhi Wei Wang", "Z. Wang")) // shorter sequence decides
    assert(c("Wei Wang 0003", "Wei Wang"))
  }

  test("different family, different initials or a bare surname are not compatible") {
    assert(!c("Yoshua Bengio", "Samy Bengio"))
    assert(!c("Yoshua Bengio", "Yoshua Benglo"))
    assert(!c("Bengio", "Yoshua Bengio"))
    assert(!c("Bengio", "Bengio"))
    assert(!c("", ""))
  }

  test("compatible agrees with the feature f1.given_initials_compatible and is symmetric") {
    val names = List("Wei Wang", "W. Wang", "Wen Wang", "Zhi-Wei Wang", "Z. W. Wang", "Wang")
    for (a <- names; b <- names) {
      val pa = Names.parse(a)
      val pb = Names.parse(b)
      assertEquals(Names.compatible(pa, pb), Names.compatible(pb, pa), a + " / " + b)
      val f = MatchFeatures.researcherFeatures(
        ResearcherProfile(a, None, None, Nil, None, Nil),
        ResearcherProfile(b, None, None, Nil, None, Nil)
      )
      f.get(MatchFeatures.Name.GivenInitialsCompatible).foreach { v =>
        assertEquals(Names.initialsCompatible(pa, pb), v == 1.0, a + " / " + b)
      }
    }
  }
}
