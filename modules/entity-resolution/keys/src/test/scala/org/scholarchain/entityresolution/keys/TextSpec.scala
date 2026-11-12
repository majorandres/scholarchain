package org.scholarchain.entityresolution.keys

class TextSpec extends munit.FunSuite {

  test("decomposed and precomposed input fold to the same string") {
    assertEquals(Text.fold("Müller"), Text.fold("Müller"))
    assertEquals(Text.fold("Müller"), "muller")
    assertEquals(Text.fold("Marc Boullé"), Text.fold("Marc Boullé"))
  }

  test("compatibility forms: fullwidth, ligature, non-breaking space") {
    assertEquals(Text.fold("ＷＥＩ"), "wei")
    assertEquals(Text.fold("oﬃce"), "office")
    assertEquals(Text.words("Wei Wang"), Vector("wei", "wang"))
  }

  test("fixed letter folds and final sigma") {
    assertEquals(Text.fold("Straße"), "strasse")
    assertEquals(Text.fold("Ørsted"), "orsted")
    assertEquals(Text.fold("Łukasz"), "lukasz")
    assertEquals(Text.fold("İstanbul"), "istanbul")
    assertEquals(Text.fold("ΟΔΥΣΣΕΥΣ"), Text.fold("οδυσσευσ"))
  }

  test("cross-script confusables are not folded (policy)") {
    assertNotEquals(Text.fold("аdam"), Text.fold("adam")) // Cyrillic a
  }

  test("marks on non-Latin scripts are kept; format characters are removed") {
    assertEquals(Text.fold("कि").length, 2)
    assertEquals(Text.fold("wa​ng"), "wang")
  }

  test("words: apostrophes join, other punctuation separates") {
    assertEquals(Text.words("O'Brien-Smith, J."), Vector("obrien", "smith", "j"))
    assertEquals(Text.words("O’Brien"), Vector("obrien"))
  }

  test("empty and whitespace-only input") {
    assertEquals(Text.words(""), Vector.empty[String])
    assertEquals(Text.words(" \t\n  "), Vector.empty[String])
    assertEquals(Text.normalizeTitle("   "), "")
    assertEquals(Text.fold(""), "")
  }

  test("markup stripping: tags, sub and sup, entities decoded once") {
    assertEquals(Text.stripMarkup("<i>O</i>-Notation."), "O-Notation.")
    assertEquals(Text.stripMarkup("H<sub>2</sub>O and x<sup>2</sup>"), "H2O and x2")
    assertEquals(Text.stripMarkup("a &amp;lt; b"), "a &lt; b")
    assertEquals(Text.stripMarkup("&#x41;&#66;&quot;"), "AB\"")
    assertEquals(Text.stripMarkup("bad &#0; &#1114112; ref"), "bad   ref")
    assertEquals(Text.stripMarkup("1 < 2 and 3 > 2"), "1 < 2 and 3 > 2")
  }

  test("a title with markup normalizes like the plain title") {
    assertEquals(
      Text.normalizeTitle("<i>O</i>-Notation."),
      Text.normalizeTitle("O-notation")
    )
    assertEquals(Text.normalizeTitle("Codes for &quot;Spacetime&quot;."), "codes for spacetime")
  }

  test("significant tokens drop stopwords, but never return nothing for a non-empty title") {
    assertEquals(
      Text.significantTitleTokens("The Theory of the Firm"),
      Vector("theory", "firm")
    )
    assertEquals(Text.significantTitleTokens("To Be Or Not"), Vector("be", "not"))
    assertEquals(Text.significantTitleTokens("Of The"), Vector("of", "the"))
  }

  test("very long titles are handled and clip never splits a surrogate pair") {
    val long = ("alpha " * 50000).trim
    assertEquals(Text.titleTokens(long).size, 50000)
    val emoji = "😀" * 10
    assertEquals(Text.clip(emoji, 3), "😀" * 3)
    assertEquals(Text.clip("abc", 10), "abc")
  }

  test("normalization is idempotent") {
    val s = "  Müller’s <i>Big</i> Idea  "
    val once = Text.normalizeTitle(s)
    assertEquals(Text.normalizeTitle(once), once)
  }
}
