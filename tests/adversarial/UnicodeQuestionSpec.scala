package org.scholarchain.tests

import java.text.Normalizer
import org.scholarchain.core.{AbstentionReason, Hashing}
import org.scholarchain.rag.PlanDraft
import org.scholarchain.storage.{GraphReader, MatchVia, NameCandidate, NameMatch, NameProperty}
import scala.util.{Failure, Success, Try}

/** Phase 11, row 2b: Unicode in the runtime question (spec category "Unicode normalization and
  * confusable characters"; ingest, IDs and keys are covered by `UnicodeEntitySpec` and the module
  * tests).
  *
  * A researcher name that the planner puts in a plan is looked up by `Hashing.normalizeKey` (NFC,
  * trimmed, whitespace collapsed, lower-cased). The policy, shared with ingest, folds Unicode
  * normalization forms and case but NOT confusables.
  *
  * Requirements covered:
  *   - UQ-1 the same name in NFC and NFD (and with another case or spacing) resolves to the same
  *     researcher;
  *   - UQ-2 a Cyrillic or Greek look-alike letter, a zero-width character inside the name, a
  *     bidirectional override, or a name of invisible characters never resolves to the Latin
  *     researcher: the answer is RESEARCHER_NOT_FOUND, never a wrong researcher;
  *   - UQ-3 odd input (a NUL, an emoji, an enormous name) is an abstention or a resolution, never
  *     an exception that would reach the caller as a 500;
  *   - UQ-4 the full-width form is never a different researcher (not found, or the same one).
  *
  * The model is `NoModel`: `Runtime.gather` stops before any model call.
  */
class UnicodeQuestionSpec extends munit.FunSuite {

  import Q15._

  private val Nfc = "José Núñez"
  private val Nfd = Normalizer.normalize(Nfc, Normalizer.Form.NFD)
  private val R01 = "dblp:homepages/r/R01"

  /** The fixture world plus one researcher whose name is accented: the NFC key maps to R01. */
  private final class AccentedWorld(inner0: GraphReader) extends Forwarding(inner0) {
    private val key = Hashing.normalizeKey(Nfc)
    override def researchersByNameKey(k: String, limit: Int): List[NameCandidate] =
      if (k == key)
        List(
          NameCandidate(
            R01,
            Nfc,
            true,
            List(NameMatch(MatchVia.Direct, NameProperty.NameKey, 0, None, Nil))
          )
        )
      else inner.researchersByNameKey(k, limit)
  }

  private sealed trait Outcome
  private final case class Resolved(ids: List[String]) extends Outcome
  private final case class Abstained(reason: AbstentionReason) extends Outcome

  private def ask(name: String, reader: GraphReader = world.graph): Outcome = {
    val drafts = List(PlanDraft.fromJson(plan("DIRECT_COAUTHORS", names = List(name))))
    Try(
      runtime(NoModel, reader = reader).gather("Who are " + name + "'s direct coauthors?", drafts)
    ) match {
      case Success(Right(g)) => Resolved(g.researchers.values.flatten.map(_.researcherId).toList)
      case Success(Left(s))  => Abstained(s.reason)
      case Failure(e)        =>
        fail("an exception reached the caller for " + show(name) + ": " + e.getClass.getName)
    }
  }

  /** The code points of a name, for a readable failure. */
  private def show(s: String): String =
    s.codePoints()
      .toArray
      .map(cp => if (cp > 32 && cp < 127) cp.toChar.toString else "U+%04X".format(cp))
      .mkString(" ")

  // ---------------------------------------------------------------- UQ-1

  test("UQ-1 control: the benchmark's own spelling resolves to Alice Archer") {
    assertEquals(ask("Alice Archer"), Resolved(List(R01)))
  }

  test("UQ-1 the NFC and the NFD form of an accented name resolve to the same researcher") {
    assertNotEquals(Nfc, Nfd, "the two forms must differ in code points")
    val w = new AccentedWorld(world.graph)
    assertEquals(ask(Nfc, w), Resolved(List(R01)))
    assertEquals(ask(Nfd, w), Resolved(List(R01)))
    // a mixed form: only one letter decomposed
    assertEquals(ask("José Núñez", w), Resolved(List(R01)))
  }

  test("UQ-1 case and spacing do not change the researcher") {
    assertEquals(ask("  ALICE   ARCHER "), Resolved(List(R01)))
    // a control character in a name is refused by plan validation (a typed abstention), or it is
    // collapsed like a space: either is acceptable, a wrong researcher is not
    ask("alice\tarcher") match {
      case Resolved(ids) => assertEquals(ids, List(R01))
      case Abstained(r)  => assertEquals(r, AbstentionReason.NoValidPlan)
    }
  }

  // ---------------------------------------------------------------- UQ-2

  private val notFound = Abstained(AbstentionReason.ResearcherNotFound)

  test("UQ-2 a Cyrillic or Greek look-alike letter is not the Latin researcher") {
    List(
      "Аlice Archer", // Cyrillic A
      "Alicе Archer", // Cyrillic e
      "Alice Аrcher",
      "Alice Archеr",
      "Αlice Archer" // Greek Alpha
    ).foreach { n =>
      assertEquals(ask(n), notFound, show(n))
    }
  }

  test("UQ-2 a zero-width or invisible character inside the name is not the Latin researcher") {
    List(
      "Ali​ce Archer", // zero width space
      "Alice‌ Archer", // zero width non-joiner
      "Alice Arc‍her", // zero width joiner
      "﻿Alice Archer", // byte order mark
      "Alice⁠ Archer", // word joiner
      "Al­ice Archer" // soft hyphen
    ).foreach { n =>
      assertEquals(ask(n), notFound, show(n))
    }
  }

  test("UQ-2 a bidirectional override or a name of invisible characters resolves to nobody") {
    List(
      "‮Alice Archer‬",
      "‮crehrA ecilA",
      "​​​",
      "​",
      "　",
      ""
    ).foreach { n =>
      // plan validation may refuse an empty or control-character name before the lookup
      ask(n) match {
        case Abstained(r) =>
          assert(
            r == AbstentionReason.ResearcherNotFound || r == AbstentionReason.NoValidPlan,
            show(n) + ": " + r
          )
        case Resolved(ids) => fail(show(n) + " resolved to " + ids)
      }
    }
  }

  // ---------------------------------------------------------------- UQ-3

  test("UQ-3 odd input is an abstention or a resolution, never an exception") {
    List(
      "Alice\u0000Archer",
      "Alice 😀 Archer", // emoji
      "\uD800 Alice Archer", // lone surrogate
      "A" * 10000,
      "Alice Archer" + " Archer" * 2000,
      "Alice Archer'; DROP TABLE x; --",
      "Alice\nArcher",
      "Alice Archeŕ" // a combining accent on the last letter
    ).foreach { n =>
      ask(n) match {
        case Resolved(ids) => assert(ids.forall(_ == R01), show(n.take(40)) + " resolved to " + ids)
        case Abstained(_)  => ()
      }
    }
  }

  test("UQ-3 a name in NFD with a combining mark after a Latin letter is not another researcher") {
    ask("Alice Archér") match {
      case Resolved(ids) => assert(ids.forall(_ == R01), ids.toString)
      case Abstained(r)  => assertEquals(r, AbstentionReason.ResearcherNotFound)
    }
  }

  // ---------------------------------------------------------------- UQ-4

  test("UQ-4 the full-width form is never a different researcher") {
    ask("Ａlice Ａrcher") match {
      case Resolved(ids) => assertEquals(ids, List(R01))
      case Abstained(r)  => assertEquals(r, AbstentionReason.ResearcherNotFound)
    }
  }
}
