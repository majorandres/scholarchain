package org.scholarchain.rag

import org.scholarchain.core.{AbstentionReason, ClaimType, EvidenceBundle, VerificationStatus}
import org.scholarchain.storage.{
  CypherTemplates,
  GraphReader,
  MatchVia,
  NameCandidate,
  NameMatch,
  NameProperty
}

/** Phase 13, tier 2 (Phase 9 review items R1 to R4). Code only: no prompt, schema or recording. */
class Phase13Tier2Spec extends munit.FunSuite {

  import VerificationStatus._

  private val verifier = new ClaimVerifier(RT.cfg)
  private val R01 = "dblp:homepages/r/R01"
  private val R02 = "dblp:homepages/r/R02"

  private def hex(n: Int): String = "%064x".format(n)

  private def idOf(b: EvidenceBundle, expect: ujson.Value): String =
    b.items
      .find(i => Facts.matches(expect, ujson.read(i.text)))
      .getOrElse(fail("no item for " + ujson.write(expect)))
      .evidenceId

  private def claim(
      t: ClaimType,
      cites: List[String],
      text: String,
      subjects: List[String] = Nil,
      from: Option[String] = None,
      to: Option[String] = None,
      window: Option[String] = None
  ): RawClaim = RawClaim(text, t, subjects, None, window, None, from, to, None, cites)

  private def verdict(b: EvidenceBundle, c: RawClaim): Verdict = verifier.verify(List(c), b).head

  private def withFact(b: EvidenceBundle, id: String)(f: ujson.Obj => Unit): EvidenceBundle =
    b.copy(items = b.items.map { i =>
      if (i.evidenceId != id) i
      else {
        val o = ujson.read(i.text) match {
          case x: ujson.Obj => x
          case _            => fail("the fact is not an object")
        }
        f(o)
        i.copy(text = ujson.write(o))
      }
    })

  // ------------------------------------------------------------------------ R1

  test("R1: a homonym number of a researcher named elsewhere in the bundle is not a figure") {
    val b0 = RT.bundleOf("b09")
    val identity = idOf(b0, ujson.Obj("kind" -> "identity", "researcherId" -> R01))
    val edge = idOf(b0, ujson.Obj("kind" -> "edge", "a" -> R01, "b" -> R02, "window" -> "all"))
    val b = withFact(b0, identity)(_("displayName") = "Wei Wang 0115")
    // the claim cites only the edge, which carries no name field
    val c = claim(
      ClaimType.DescriptiveClaim,
      List(edge),
      "Wei Wang 0115 and Bob Baker wrote 2 papers together."
    )
    assertEquals(verdict(b, c).status, Verified)
    // a figure beside the name is still checked, and so is a suffix the bundle does not name
    assertEquals(
      verdict(b, c.copy(text = "Wei Wang 0115 and Bob Baker wrote 115 papers together.")).status,
      Unsupported
    )
    assertEquals(
      verdict(b, c.copy(text = "Wei Wang 0116 and Bob Baker wrote 2 papers together.")).status,
      Unsupported
    )
  }

  // ------------------------------------------------------------------------ R2

  test("R2: an ID-shaped token that is in no cited fact does not hide a figure") {
    val b = RT.bundleOf("b09")
    val edge = idOf(b, ujson.Obj("kind" -> "edge", "a" -> R01, "b" -> R02, "window" -> "all"))
    def c(t: String) = claim(ClaimType.DescriptiveClaim, List(edge), t)
    List("doi:7", "s2/7", "repo:7", "sc-x:7", "orcid:7").foreach { tok =>
      assertEquals(
        verdict(b, c("Alice Archer and Bob Baker wrote " + tok + " papers together.")),
        Verdict(Unsupported, "figure-not-in-evidence"),
        tok
      )
    }
    // an ID that a cited fact holds is still a name, with or without a closing full stop
    assertEquals(
      verdict(b, c("The pair " + R01 + " and " + R02 + " wrote 2 papers together.")).status,
      Verified
    )
    assertEquals(verdict(b, c("They are " + R01 + " and " + R02 + ".")).status, Verified)
  }

  // ------------------------------------------------------------------------ R3

  test("R3: a claim the core validator refuses has an UNSUPPORTED verdict, not VERIFIED") {
    val b = RT.bundleOf("b09")
    val edge = idOf(b, ujson.Obj("kind" -> "edge", "a" -> R01, "b" -> R02, "window" -> "all"))
    val hop = claim(
      ClaimType.PathHopClaim,
      List(edge),
      "A hop to a mention.",
      from = Some(R01),
      to = Some("sc-mention:v1:" + hex(7)),
      window = Some("all")
    )
    val a = AnswerAssembler.assemble(
      SynthesisOutput(List(hop), Nil),
      List(Verdict(Verified, "hop-in-evidence")),
      RT.cfg.spark.windows,
      RT.served,
      Nil
    )
    assertEquals(a.claims.map(_.status), List(Unsupported))
    assertEquals(a.verdicts, List(Verdict(Unsupported, "core-validation-failed")))
  }

  // ------------------------------------------------------------------------ R4

  private val Key = "radu timofte"

  private def row(id: String, resolved: Boolean): NameCandidate =
    NameCandidate(
      id,
      "Radu Timofte",
      resolved,
      List(NameMatch(MatchVia.Direct, NameProperty.NameKey, 0, None, Nil))
    )

  private final class Rows(rows: List[NameCandidate]) extends ForwardingReader(RT.world.graph) {
    private val all = rows.sortBy(_.researcherId)
    override def researchersByNameKey(key: String, limit: Int): List[NameCandidate] =
      if (key == Key) all.take(limit) else inner.researchersByNameKey(key, limit)
  }

  test("R4: one researcher among more than MaxLimit name matches is not 'insufficient evidence'") {
    val max = CypherTemplates.MaxLimit
    val mentions = (1 to max - 1).map(i => row("sc-mention:v1:" + hex(i), false)).toList
    val resolved = row("sc-researcher:v1:" + hex(1), true)
    val d = RT.draft("DIRECT_COAUTHORS", List("Radu Timofte"))
    val p = new PlanValidator(RT.cfg, RT.served).validate(List(d)).toOption.get.head
    val spec =
      try {
        new ResearcherResolver(new Rows(mentions :+ resolved), RT.cfg, RT.served).resolve(List(p))
        fail("a researcher was chosen")
      } catch { case a: AbstainException => a.spec }
    assertEquals(spec.reason, AbstentionReason.ResearcherNotFound)
    assert(spec.message.contains("more than"), spec.message)
    assert(spec.candidates.isEmpty)
  }
}
