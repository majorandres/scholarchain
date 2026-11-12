package org.scholarchain.entityresolution.keys

import org.scholarchain.entityresolution.keys.KeyResult.{Keys, Missing}

class BlockingKeysSpec extends munit.FunSuite {

  private val R = BlockingKeys.ResearcherV1
  private val W = BlockingKeys.WorkV1

  private def rin(
      name: String,
      year: Option[Int] = None,
      venue: Option[String] = None,
      co: List[String] = Nil,
      aff: Option[String] = None
  ): ResearcherKeyInput = ResearcherKeyInput(name, year, venue, co, aff)

  private def keys(r: KeyResult): List[String] = r match {
    case Keys(ks)   => ks
    case Missing(m) => fail("unexpected missing key: " + m)
  }

  test("researcher level 0: stable format with version prefix") {
    assertEquals(keys(R.keysAt(0, rin("Wei Wang"))), List("rk1|0|wang|w"))
    assertEquals(BlockingKeys.KeyVersion, "k1")
  }

  test("researcher level 0 is equal across name order, suffix, case and Unicode form") {
    val expected = keys(R.keysAt(0, rin("Wei Wang")))
    for (n <- List("Wang, Wei", "Wei Wang 0001", "WEI WANG", "wei  wang", "W. Wang", "Wang, W."))
      assertEquals(keys(R.keysAt(0, rin(n))), expected, n)
    assertEquals(
      keys(R.keysAt(0, rin("Marc Boullé"))),
      keys(R.keysAt(0, rin("Marc Boullé")))
    )
    assertEquals(
      keys(R.keysAt(0, rin("ＷＥＩ Wang"))),
      expected
    )
  }

  test("single-token names get a defined key with a placeholder initial") {
    assertEquals(keys(R.keysAt(0, rin("Plato"))), List("rk1|0|plato|_"))
  }

  test("empty or whitespace-only names are Missing at every level, never an empty key") {
    for (n <- List("", "   ", "\t\n", ", ", "0001 ")) {
      for (l <- 0 until R.levelCount)
        n match {
          case "0001 " => () // a bare number is a token
          case _       =>
            assertEquals(
              R.keysAt(l, rin(n, Some(2020), Some("VLDB"), List("A B"), Some("MIT"))),
              Missing(MissingReason.EmptyName),
              n + " level " + l
            )
        }
    }
  }

  test("finer levels report why they are missing") {
    val base = rin("Wei Wang")
    assertEquals(R.keysAt(1, base), Missing(MissingReason.NoYear))
    assertEquals(R.keysAt(2, base.copy(year = Some(2020))), Missing(MissingReason.NoVenue))
    assertEquals(R.keysAt(2, base.copy(venue = Some("VLDB"))), Missing(MissingReason.NoYear))
    assertEquals(R.keysAt(3, base), Missing(MissingReason.NoCoauthors))
    assertEquals(
      R.keysAt(3, base.copy(coauthors = List("Wei Wang", "  "))),
      Missing(MissingReason.NoCoauthors)
    )
    assertEquals(R.keysAt(4, base), Missing(MissingReason.NoAffiliation))
    assertEquals(
      R.keysAt(4, base.copy(affiliation = Some("The University of"))),
      Missing(MissingReason.NoAffiliation)
    )
    assertEquals(R.keysAt(9, base), Missing(MissingReason.NoSuchLevel))
  }

  test("year buckets overlap: years at most 2 apart share a key, distant years do not") {
    def ys(y: Int) = keys(R.keysAt(1, rin("Wei Wang", Some(y)))).toSet
    assert(ys(2018).intersect(ys(2020)).nonEmpty)
    assert(ys(2017).intersect(ys(2019)).nonEmpty)
    assert(ys(2010).intersect(ys(2020)).isEmpty)
    assert(ys(2020).forall(_.startsWith("rk1|1|wang|w|")))
  }

  test("venue, coauthor and affiliation levels") {
    val in = rin(
      "Wei Wang 0001",
      Some(2020),
      Some("Proc. VLDB Endowment"),
      List("Jiawei Han", "Wei Wang", "Philip S. Yu", "Han, Jiawei"),
      Some("University of California, Berkeley")
    )
    assertEquals(
      keys(R.keysAt(2, in)).map(_.split("\\|").last).distinct,
      List("proc-vldb-endowment")
    )
    // self ("wang:w") is excluded; duplicates collapse; sorted
    assertEquals(
      keys(R.keysAt(3, in)),
      List("rk1|3|wang|w|han:j", "rk1|3|wang|w|yu:p")
    )
    assertEquals(keys(R.keysAt(4, in)), List("rk1|4|wang|w|berkeley"))
  }

  test("coauthor fan-out is capped by the parameter, smallest keys first") {
    val scheme = BlockingKeys.researcherScheme(KeyParams.V1.copy(maxCoauthorKeys = 3))
    val co = (1 to 20)
      .map(i => "Given" + ('a' + i).toChar.toString * 3 + " Person" + ('z' - i).toChar)
      .toList
    val ks = keys(scheme.keysAt(3, rin("Wei Wang", co = co)))
    assertEquals(ks.size, 3)
    assertEquals(ks, ks.sorted)
  }

  test("a common name: the fallback levels split a block that level 0 cannot") {
    val venues = Vector("VLDB", "SIGMOD", "ICDE", "KDD", "WWW", "CIKM")
    val mentions = (0 until 300).map { i =>
      rin(
        if (i % 3 == 0) "Wei Wang 000" + (i % 7) else if (i % 3 == 1) "Wang, Wei" else "Wei Wang",
        Some(1995 + (i % 30)),
        Some(venues(i % venues.size)),
        List("Ann Smith" + (i % 40), "Bob Jones" + (i % 11)),
        Some("Univ " + ('a' + (i % 20)).toChar + "lpha Institute")
      )
    }
    def largest(level: Int): Int = {
      val groups = mentions.flatMap(m => keys(R.keysAt(level, m)).map(_ -> m)).groupBy(_._1)
      groups.values.map(_.size).max
    }
    assertEquals(largest(0), 300)
    assert(largest(1) < 150, "year level: " + largest(1))
    assert(largest(2) < largest(1), "venue level: " + largest(2))
    assert(largest(3) < 300)
    assert(largest(4) < 300)
    // refine picks the first applicable finer level
    val m = mentions.head
    assertEquals(R.refine(m, 0).map(_._1), Some(1))
    assertEquals(R.refine(m, 1).map(_._1), Some(2))
    assertEquals(R.refine(m, 4), None)
    // a record with only a name has no finer key: it goes to the oversize output
    assertEquals(R.refine(rin("Wei Wang"), 0), None)
    // a record without year and venue skips to the coauthor level
    assertEquals(R.refine(rin("Wei Wang", co = List("A Smith")), 0).map(_._1), Some(3))
  }

  test("keys are bounded, and contain no separator or empty component") {
    val long = rin(
      "A " + "x" * 10000,
      Some(2020),
      Some("v" * 10000),
      List("B " + "y" * 5000),
      Some("z" * 5000)
    )
    for (l <- 0 until R.levelCount) {
      val ks = keys(R.keysAt(l, long))
      ks.foreach { k =>
        assert(k.length < 400, k.length.toString)
        assert(k.startsWith("rk1|" + l + "|"))
        assert(!k.contains('\u001F'))
        assert(k.split("\\|", -1).forall(_.nonEmpty), k)
      }
    }
  }

  test("deterministic: repeated calls give equal results") {
    val in = rin("Wei Wang", Some(2020), Some("VLDB"), List("A B", "C D"), Some("MIT"))
    for (l <- 0 until R.levelCount) assertEquals(R.keysAt(l, in), R.keysAt(l, in))
  }

  test("KeyParams rejects nonsense") {
    intercept[IllegalArgumentException](KeyParams(1, 8, 4, 48))
    intercept[IllegalArgumentException](KeyParams(5, 0, 4, 48))
  }

  // ----- works ---------------------------------------------------------------------------

  private def win(
      title: String,
      year: Option[Int] = Some(2009),
      venue: Option[String] = None,
      fa: Option[String] = None
  ) = WorkKeyInput(title, year, venue, fa)

  test("work level 0: title prefix tokens and year") {
    assertEquals(
      keys(
        W.keysAt(
          0,
          win("A Bayesian Criterion for Evaluating the Robustness of Classification Rules.")
        )
      ),
      List("wk1|0|bayesian-criterion-evaluating-robustness|2009")
    )
    assertEquals(
      keys(W.keysAt(0, win("Neural Nets", year = None))),
      List("wk1|0|neural-nets|ny")
    )
  }

  test("work keys ignore markup, case, punctuation and Unicode form") {
    val plain = keys(W.keysAt(0, win("O-Notation")))
    assertEquals(keys(W.keysAt(0, win("<i>O</i>-Notation."))), plain)
    assertEquals(keys(W.keysAt(0, win("  o-NOTATION  "))), plain)
    assertEquals(
      keys(W.keysAt(3, win("Café society"))),
      keys(W.keysAt(3, win("Café society")))
    )
  }

  test("work fallback levels") {
    val in = win("Machine Learning at Scale", Some(2020), Some("Proc. VLDB"), Some("Wei Wang 0001"))
    assertEquals(
      keys(W.keysAt(1, in)),
      List("wk1|1|machine-learning-scale|2020|proc-vldb")
    )
    assertEquals(keys(W.keysAt(2, in)), List("wk1|2|machine-learning-scale|2020|wang:w"))
    val l3 = keys(W.keysAt(3, in))
    assertEquals(l3.size, 1)
    assert(l3.head.matches("^wk1\\|3\\|[0-9a-f]{16}\\|2020$"), l3.head)
    assertEquals(W.keysAt(1, win("T")), Missing(MissingReason.NoVenue))
    assertEquals(W.keysAt(2, win("T")), Missing(MissingReason.NoFirstAuthor))
  }

  test("empty or markup-only titles are Missing at every work level") {
    for (t <- List("", "  ", "<i></i>", "...")) for (l <- 0 until W.levelCount)
      assertEquals(
        W.keysAt(l, win(t, venue = Some("v"), fa = Some("A B"))),
        Missing(MissingReason.EmptyTitle)
      )
  }

  test("a very long title gives bounded keys, and the full-title level separates long titles") {
    val a = win("word " * 100000 + "alpha", venue = Some("v"), fa = Some("A B"))
    val b = win("word " * 100000 + "beta", venue = Some("v"), fa = Some("A B"))
    for (l <- 0 until W.levelCount) assert(keys(W.keysAt(l, a)).forall(_.length < 400))
    assertEquals(W.keysAt(0, a), W.keysAt(0, b)) // same prefix
    assertNotEquals(W.keysAt(3, a), W.keysAt(3, b)) // full title differs
  }

  test("a block of works sharing a title prefix is split by the next levels") {
    val ws = (0 until 100).map { i =>
      win(
        "Introduction to Graph " + (if (i % 2 == 0) "Theory" else "Mining"),
        Some(2015),
        Some("Venue" + (i % 5)),
        Some("Ann Smith" + (i % 10))
      )
    }
    def largest(level: Int): Int =
      ws.flatMap(w => keys(W.keysAt(level, w)).map(_ -> w)).groupBy(_._1).values.map(_.size).max
    // significant tokens: introduction graph theory/mining -> prefix of 4 includes the last word
    assertEquals(largest(0), 50)
    assert(largest(1) < 50)
    assert(largest(2) < 50)
    assertEquals(W.refine(ws.head, 0).map(_._1), Some(1))
    assertEquals(
      W.refine(win("Introduction to Graph Theory", venue = None, fa = None), 0).map(_._1),
      Some(3)
    )
  }
}
