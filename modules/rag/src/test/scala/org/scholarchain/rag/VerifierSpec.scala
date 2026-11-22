package org.scholarchain.rag

import org.scholarchain.core.{
  AnswerClaim,
  AnswerResponse,
  ClaimType,
  EvidenceBundle,
  Provenance,
  SourceType,
  StableIds,
  VerificationStatus,
  Wire
}

class VerifierSpec extends munit.FunSuite {

  import VerificationStatus._

  private val verifier = new ClaimVerifier(RT.cfg)
  private val R01 = "dblp:homepages/r/R01"
  private val R03 = "dblp:homepages/r/R03"

  private def idOf(b: EvidenceBundle, expect: ujson.Value): String =
    b.items
      .find(i => Facts.matches(expect, ujson.read(i.text)))
      .getOrElse(fail("no item for " + ujson.write(expect)))
      .evidenceId

  private def metricId(b: EvidenceBundle, r: String, metric: String, w: String): String =
    idOf(b, ujson.Obj("kind" -> "metric", "researcherId" -> r, "metric" -> metric, "window" -> w))

  private def claim(
      t: ClaimType,
      cites: List[String],
      text: String = "claim",
      subjects: List[String] = Nil,
      metric: Option[String] = None,
      window: Option[String] = None,
      value: Option[String] = None,
      from: Option[String] = None,
      to: Option[String] = None,
      work: Option[String] = None
  ): RawClaim = RawClaim(text, t, subjects, metric, window, value, from, to, work, cites)

  private def verdict(b: EvidenceBundle, c: RawClaim): Verdict = verifier.verify(List(c), b).head

  // ---------------------------------------------------------------- the four verdicts

  test("a typed value equal to the cited record is VERIFIED, exactly: 2 equals 2.0") {
    val b = RT.bundleOf("b09")
    val id = metricId(b, R01, "C_r", "all")
    assertEquals(
      verdict(
        b,
        claim(
          ClaimType.MetricClaim,
          List(id),
          subjects = List(R01),
          metric = Some("C_r"),
          window = Some("all"),
          value = Some("2")
        )
      ).status,
      Verified
    )
    assertEquals(
      verdict(
        b,
        claim(
          ClaimType.MetricClaim,
          List(id),
          subjects = List(R01),
          metric = Some("C_r"),
          window = Some("all"),
          value = Some("2.0")
        )
      ).status,
      Verified
    )
    // the property stem and the metric name are the same metric
    assertEquals(
      verdict(
        b,
        claim(
          ClaimType.MetricClaim,
          List(id),
          subjects = List(R01),
          metric = Some("distinctCoauthorCount"),
          window = Some("all"),
          value = Some("2")
        )
      ).status,
      Verified
    )
  }

  test("a typed value that differs from the cited record is CONFLICTING") {
    val b = RT.bundleOf("b09")
    val id = metricId(b, R01, "C_r", "all")
    val v = verdict(
      b,
      claim(
        ClaimType.MetricClaim,
        List(id),
        subjects = List(R01),
        metric = Some("C_r"),
        window = Some("all"),
        value = Some("3")
      )
    )
    assertEquals(v, Verdict(Conflicting, "value-differs"))
    // not even a rounding is accepted: 2.1 is not 2
    assertEquals(
      verdict(
        b,
        claim(
          ClaimType.MetricClaim,
          List(id),
          subjects = List(R01),
          metric = Some("C_r"),
          window = Some("all"),
          value = Some("2.1")
        )
      ).status,
      Conflicting
    )
  }

  test("a decimal metric is compared at the stored precision: 0.4444444444444444 is not 0.4444") {
    val b = RT.bundleOf("b26")
    val id = idOf(
      b,
      ujson.Obj(
        "kind" -> "bridge",
        "researcherId" -> "dblp:homepages/x/X03",
        "metric" -> "participationCoefficient"
      )
    )
    def c(v: String) = claim(
      ClaimType.BridgeClaim,
      List(id),
      subjects = List("dblp:homepages/x/X03"),
      metric = Some("participationCoefficient"),
      window = Some("all"),
      value = Some(v)
    )
    assertEquals(verdict(b, c("0.4444444444444444")).status, Verified)
    assertEquals(verdict(b, c("0.4444")).status, Conflicting)
  }

  test("a cited ID that is not in the bundle is UNSUPPORTED, even beside a real one") {
    val b = RT.bundleOf("b09")
    val real = metricId(b, R01, "C_r", "all")
    val fake = "sc-evidence:v1:" + "ab" * 32
    val c = claim(
      ClaimType.MetricClaim,
      List(real, fake),
      subjects = List(R01),
      metric = Some("C_r"),
      window = Some("all"),
      value = Some("2")
    )
    assertEquals(verdict(b, c), Verdict(Unsupported, "unknown-evidence-id"))
    assertEquals(verdict(b, c.copy(evidenceIds = List("E1"))).status, Unsupported)
    assertEquals(verdict(b, c.copy(evidenceIds = Nil)), Verdict(Unsupported, "no-evidence-cited"))
  }

  test("a typed claim with no matching evidence is UNSUPPORTED") {
    val b = RT.bundleOf("b09")
    val id = metricId(b, R01, "C_r", "all")
    // another researcher
    assertEquals(
      verdict(
        b,
        claim(
          ClaimType.MetricClaim,
          List(id),
          subjects = List(R03),
          metric = Some("C_r"),
          window = Some("all"),
          value = Some("2")
        )
      ).status,
      Unsupported
    )
    // another metric
    assertEquals(
      verdict(
        b,
        claim(
          ClaimType.MetricClaim,
          List(id),
          subjects = List(R01),
          metric = Some("T_r"),
          window = Some("all"),
          value = Some("3")
        )
      ).status,
      Unsupported
    )
    // an unknown metric name
    assertEquals(
      verdict(
        b,
        claim(
          ClaimType.MetricClaim,
          List(id),
          subjects = List(R01),
          metric = Some("betweenness"),
          window = Some("all"),
          value = Some("2")
        )
      ).status,
      Unsupported
    )
    // missing typed fields
    assertEquals(
      verdict(b, claim(ClaimType.MetricClaim, List(id), subjects = List(R01))).status,
      Unsupported
    )
  }

  test(
    "a claim that names another window than the cited record is CONFLICTING; an unknown window is UNSUPPORTED"
  ) {
    val b = RT.bundleOf("b09")
    val id = metricId(b, R01, "C_r", "all")
    assertEquals(
      verdict(
        b,
        claim(
          ClaimType.MetricClaim,
          List(id),
          subjects = List(R01),
          metric = Some("C_r"),
          window = Some("2023"),
          value = Some("2")
        )
      ),
      Verdict(Conflicting, "window-differs")
    )
    assertEquals(
      verdict(
        b,
        claim(
          ClaimType.MetricClaim,
          List(id),
          subjects = List(R01),
          metric = Some("C_r"),
          window = Some("1999"),
          value = Some("2")
        )
      ),
      Verdict(Unsupported, "unknown-window")
    )
  }

  test("a metric absent from a window is not zero: a value claim is CONFLICTING") {
    val b = RT.bundleOf("b29")
    val absent = idOf(
      b,
      ujson.Obj(
        "kind" -> "metricAbsent",
        "researcherId" -> "dblp:homepages/r/R05",
        "window" -> "2023"
      )
    )
    val v = verdict(
      b,
      claim(
        ClaimType.MetricClaim,
        List(absent),
        subjects = List("dblp:homepages/r/R05"),
        metric = Some("C_r"),
        window = Some("2023"),
        value = Some("0")
      )
    )
    assertEquals(v, Verdict(Conflicting, "absent-in-window"))
  }

  // ---------------------------------------------------------------- semantic evidence is not proof

  test("a descriptive claim that cites only SEMANTIC items is PARTIALLY_SUPPORTED") {
    val b = RT.bundleOf("b37")
    val sem = b.items.head.evidenceId
    assertEquals(
      verdict(b, claim(ClaimType.DescriptiveClaim, List(sem))),
      Verdict(PartiallySupported, "semantic-only")
    )
  }

  test("SEMANTIC items never support a number, an edge, a path hop or a team size") {
    val b = RT.bundleOf("b37")
    val sem = b.items.head.evidenceId
    List(
      claim(
        ClaimType.MetricClaim,
        List(sem),
        subjects = List(R01),
        metric = Some("C_r"),
        window = Some("all"),
        value = Some("2")
      ),
      claim(ClaimType.PathHopClaim, List(sem), from = Some(R01), to = Some(R03)),
      claim(
        ClaimType.TeamSizeClaim,
        List(sem),
        subjects = List(R01),
        window = Some("all"),
        value = Some("3")
      ),
      claim(ClaimType.IdentityClaim, List(sem), subjects = List(R01)),
      claim(
        ClaimType.CommunityClaim,
        List(sem),
        subjects = List(R01),
        metric = Some("communitySize"),
        window = Some("all"),
        value = Some("6")
      )
    ).foreach(c => assertEquals(verdict(b, c).status, Unsupported, c.claimType.wire))
  }

  test("a descriptive claim that cites graph evidence, with no figure problem, is VERIFIED") {
    val g = RT.bundleOf("b09")
    val id = metricId(g, R01, "C_r", "all")
    assertEquals(verdict(g, claim(ClaimType.DescriptiveClaim, List(id))).status, Verified)
  }

  // ---------------------------------------------------------------- team size is not M_r

  test("TEAM_SIZE is checked against the work's team size; M_r is a different number") {
    val b = RT.bundleOf("b06")
    val work = idOf(b, ujson.Obj("kind" -> "work", "workId" -> "dblp:conf/t/W01"))
    val mr = metricId(b, R01, "M_r", "all")
    def team(v: String, cites: List[String]) =
      claim(
        ClaimType.TeamSizeClaim,
        cites,
        subjects = List(R01),
        window = Some("all"),
        value = Some(v),
        work = Some("dblp:conf/t/W01")
      )
    assertEquals(verdict(b, team("3", List(work))).status, Verified) // three authors
    assertEquals(verdict(b, team("2", List(work))), Verdict(Conflicting, "value-differs"))
    // M_r is 2 (coauthors): presenting it as a team size is not supported
    assertEquals(verdict(b, team("2", List(mr))), Verdict(Unsupported, "m_r-is-not-team-size"))
    // and M_r itself is a METRIC claim
    assertEquals(
      verdict(
        b,
        claim(
          ClaimType.MetricClaim,
          List(mr),
          subjects = List(R01),
          metric = Some("M_r"),
          window = Some("all"),
          value = Some("2")
        )
      ).status,
      Verified
    )
  }

  // ---------------------------------------------------------------- path hops

  test(
    "a path hop that is in a cited path or edge is VERIFIED, one that is not in the bundle is UNSUPPORTED"
  ) {
    val b = RT.bundleOf("b13")
    val path = idOf(b, ujson.Obj("kind" -> "path"))
    val u1 = "sc-researcher:v1:1111111111111111222222222222222233333333333333334444444444444444"
    def hop(a: String, z: String, w: Option[String] = Some("all")) =
      claim(ClaimType.PathHopClaim, List(path), from = Some(a), to = Some(z), window = w)
    assertEquals(verdict(b, hop(R01, R03)).status, Verified)
    assertEquals(verdict(b, hop(R03, R01)).status, Verified) // undirected
    assertEquals(verdict(b, hop("dblp:homepages/r/R05", u1)).status, Verified)
    // a shortcut that the path does not contain
    assertEquals(verdict(b, hop(R01, u1)), Verdict(Unsupported, "hop-not-in-bundle"))
    assertEquals(verdict(b, hop(R01, "dblp:homepages/r/R04")).status, Unsupported)
    assertEquals(verdict(b, hop(R01, R03, Some("2023"))), Verdict(Conflicting, "window-differs"))
    // an edge item also holds its hop
    val edge = idOf(b, ujson.Obj("kind" -> "edge", "a" -> R01, "b" -> R03))
    assertEquals(verdict(b, hop(R01, R03).copy(evidenceIds = List(edge))).status, Verified)
  }

  test("a path that was not found holds no hop") {
    val b = RT.bundleOf("b15")
    val path = idOf(b, ujson.Obj("kind" -> "path", "found" -> false))
    val c = claim(
      ClaimType.PathHopClaim,
      List(path),
      from = Some(R01),
      to = Some("dblp:homepages/r/R06"),
      window = Some("all")
    )
    assertEquals(verdict(b, c).status, Unsupported)
    assertEquals(
      verdict(b, claim(ClaimType.DescriptiveClaim, List(path), text = "no path was found")).status,
      Verified
    )
  }

  // ---------------------------------------------------------------- community, identity, publication, window

  test("community claims: membership, size, and the edges between two communities") {
    val b = RT.bundleOf("b22")
    val x03 = "dblp:homepages/x/X03"
    val ids = b.items
      .filter(i => i.evidenceType == org.scholarchain.core.EvidenceType.Community)
      .map(_.evidenceId)
    def community(name: String, subjects: List[String], v: Option[String], w: String = "all") =
      claim(
        ClaimType.CommunityClaim,
        ids,
        subjects = subjects,
        metric = Some(name),
        window = Some(w),
        value = v
      )
    assertEquals(
      verdict(b, community("communitySize", List(x03, "dblp:homepages/x/X01"), Some("3"))).status,
      Verified
    )
    assertEquals(
      verdict(b, community("communitySize", List(x03, "dblp:homepages/x/X01"), Some("4"))).status,
      Conflicting
    )
    assertEquals(
      verdict(b, community("communityId", List(x03, "dblp:homepages/x/X01"), None)).status,
      Verified
    )
    assertEquals(
      verdict(b, community("communityId", List(x03, "dblp:homepages/y/Y01"), None)).status,
      Conflicting
    )
    assertEquals(
      verdict(
        b,
        community("communitySize", List(x03, "dblp:homepages/x/X01"), Some("3"), "2023")
      ).status,
      Conflicting
    )
    assertEquals(
      verdict(
        b,
        community(
          "crossCommunityEdgeCount",
          List("dblp:homepages/x/X01", "dblp:homepages/y/Y01"),
          Some("1")
        )
      ).status,
      Verified
    )
    assertEquals(
      verdict(
        b,
        community(
          "crossCommunityEdgeCount",
          List("dblp:homepages/x/X01", "dblp:homepages/y/Y01"),
          Some("2")
        )
      ).status,
      Conflicting
    )
    assertEquals(verdict(b, community("diameter", List(x03), Some("3"))).status, Unsupported)
  }

  test("identity, publication and window claims") {
    val b = RT.bundleOf("b35")
    val identity = idOf(b, ujson.Obj("kind" -> "identity", "researcherId" -> R01))
    val work = idOf(b, ujson.Obj("kind" -> "work", "workId" -> "dblp:conf/t/W01"))
    assertEquals(
      verdict(b, claim(ClaimType.IdentityClaim, List(identity), subjects = List(R01))).status,
      Verified
    )
    assertEquals(
      verdict(b, claim(ClaimType.IdentityClaim, List(identity), subjects = List(R03))).status,
      Unsupported
    )
    assertEquals(
      verdict(
        b,
        claim(ClaimType.PublicationClaim, List(work), work = Some("dblp:conf/t/W01"))
      ).status,
      Verified
    )
    assertEquals(
      verdict(
        b,
        claim(ClaimType.PublicationClaim, List(work), work = Some("dblp:conf/t/W02"))
      ).status,
      Unsupported
    )
    assertEquals(
      verdict(b, claim(ClaimType.WindowClaim, List(work), window = Some("all"))).status,
      Verified
    )
    assertEquals(
      verdict(b, claim(ClaimType.WindowClaim, List(work), window = Some("2023"))).status,
      Conflicting
    )
  }

  // ---------------------------------------------------------------- every number in the text

  test("a figure in the text that the cited evidence lacks makes the claim UNSUPPORTED") {
    val b = RT.bundleOf("b09")
    val id = metricId(b, R01, "C_r", "all")
    def c(text: String) = claim(
      ClaimType.MetricClaim,
      List(id),
      text = text,
      subjects = List(R01),
      metric = Some("C_r"),
      window = Some("all"),
      value = Some("2")
    )
    assertEquals(
      verdict(b, c("Alice Archer has 2 distinct coauthors over all time.")).status,
      Verified
    )
    assertEquals(
      verdict(b, c("Alice Archer has 99 distinct coauthors.")),
      Verdict(Unsupported, "figure-not-in-evidence")
    )
    assertEquals(verdict(b, c("Alice Archer has 2 coauthors and 17 papers.")).status, Unsupported)
    // a descriptive claim cannot carry a figure past the check
    assertEquals(
      verdict(
        b,
        claim(
          ClaimType.DescriptiveClaim,
          List(id),
          text = "She is the top researcher with 500 papers."
        )
      ).status,
      Unsupported
    )
  }

  test("a conflicting typed value stays CONFLICTING even if the text also has a figure problem") {
    val b = RT.bundleOf("b09")
    val id = metricId(b, R01, "C_r", "all")
    val v = verdict(
      b,
      claim(
        ClaimType.MetricClaim,
        List(id),
        text = "She has 99 coauthors",
        subjects = List(R01),
        metric = Some("C_r"),
        window = Some("all"),
        value = Some("99")
      )
    )
    assertEquals(v.status, Conflicting)
  }

  test("figures in semantic text are not evidence for a claim") {
    val b = RT.bundleOf("b37")
    val sem = b.items.head.evidenceId
    val v = verdict(
      b,
      claim(ClaimType.DescriptiveClaim, List(sem), text = "The researcher has 30 coauthors.")
    )
    assertEquals(v.status, Unsupported)
  }

  // ---------------------------------------------------------------- the answer

  private def assemble(b: EvidenceBundle, claims: List[RawClaim], limits: List[String] = Nil) = {
    val vs = verifier.verify(claims, b)
    (
      AnswerAssembler.assemble(
        SynthesisOutput(claims, limits),
        vs,
        RT.cfg.spark.windows,
        RT.served,
        Nil
      ),
      vs
    )
  }

  test(
    "UNSUPPORTED and CONFLICTING claims are removed from the text, and the status covers the kept claims (H14)"
  ) {
    val b = RT.bundleOf("b09")
    val id = metricId(b, R01, "C_r", "all")
    val good = claim(
      ClaimType.MetricClaim,
      List(id),
      text = "Alice Archer has 2 distinct coauthors over all time.",
      subjects = List(R01),
      metric = Some("C_r"),
      window = Some("all"),
      value = Some("2")
    )
    val wrong =
      good.copy(text = "Alice Archer has 5 distinct coauthors over all time.", value = Some("5"))
    val invented = good.copy(
      text = "She won a prize.",
      claimType = ClaimType.DescriptiveClaim,
      evidenceIds = List("sc-evidence:v1:" + "cd" * 32)
    )
    val (a, vs) = assemble(b, List(good, wrong, invented))
    assertEquals(vs.map(_.status), List(Verified, Conflicting, Unsupported))
    assertEquals(a.claims.map(_.status), List(Verified, Conflicting, Unsupported))
    assert(a.text.contains("Alice Archer has 2 distinct coauthors"))
    assert(!a.text.contains("5 distinct"), a.text)
    assert(!a.text.contains("prize"), a.text)
    assert(
      a.text.contains("2 claim(s) were removed because the evidence does not support them"),
      a.text
    )
    // H14: the removed claims stay in `claims` with their own status; the answer status covers the kept claim
    assertEquals(a.status, Some(Verified))
    assertEquals(a.removed, 2)
  }

  private def h14Claims(b: EvidenceBundle) = {
    val id = metricId(b, R01, "C_r", "all")
    val good = claim(
      ClaimType.MetricClaim,
      List(id),
      text = "Alice Archer has 2 distinct coauthors over all time.",
      subjects = List(R01),
      metric = Some("C_r"),
      window = Some("all"),
      value = Some("2")
    )
    val wrong =
      good.copy(text = "Alice Archer has 5 distinct coauthors over all time.", value = Some("5"))
    val invented = good.copy(
      text = "She won a prize.",
      claimType = ClaimType.DescriptiveClaim,
      evidenceIds = List("sc-evidence:v1:" + "cd" * 32)
    )
    (good, wrong, invented)
  }

  test("H14: a VERIFIED kept claim and an UNSUPPORTED removed claim give VERIFIED") {
    val b = RT.bundleOf("b09")
    val (good, _, invented) = h14Claims(b)
    val (a, _) = assemble(b, List(good, invented))
    assertEquals(a.claims.map(_.status), List(Verified, Unsupported))
    assertEquals(a.status, Some(Verified))
    assertEquals(a.removed, 1)
    assert(!a.text.contains("prize"), a.text)
    assert(a.text.contains("1 claim(s) were removed"), a.text)
  }

  test("H14: a CONFLICTING removed claim and a VERIFIED kept claim give VERIFIED") {
    val b = RT.bundleOf("b09")
    val (good, wrong, _) = h14Claims(b)
    val (a, _) = assemble(b, List(good, wrong))
    assertEquals(a.claims.map(_.status), List(Verified, Conflicting))
    assertEquals(a.status, Some(Verified))
    assert(!a.text.contains("5 distinct"), a.text)
  }

  test("H14: a kept PARTIALLY_SUPPORTED claim and a kept VERIFIED claim give PARTIALLY_SUPPORTED") {
    val graph = RT.bundleOf("b09")
    val semantic = RT.bundleOf("b37")
    val b = graph.copy(items = graph.items ++ semantic.items)
    val sem = semantic.items.head.evidenceId
    val partial = claim(
      ClaimType.DescriptiveClaim,
      List(sem),
      text = "The context describes a researcher profile."
    )
    val (good, _, _) = h14Claims(b)
    val (a, _) = assemble(b, List(good, partial))
    assertEquals(a.claims.map(_.status), List(Verified, PartiallySupported))
    assertEquals(a.status, Some(PartiallySupported))
    assertEquals(a.removed, 0)
  }

  test("a PARTIALLY_SUPPORTED claim stays in the text with a label, and weakens the status") {
    val b = RT.bundleOf("b37")
    val sem = b.items.head.evidenceId
    val (a, _) = assemble(
      b,
      List(
        claim(
          ClaimType.DescriptiveClaim,
          List(sem),
          text = "The context describes a researcher profile."
        )
      )
    )
    assert(a.text.contains("[partially supported: descriptive context, not graph proof]"), a.text)
    assertEquals(a.status, Some(PartiallySupported))
    assertEquals(a.partial, 1)
  }

  test("limitations are kept only when they hold no figure") {
    val b = RT.bundleOf("b09")
    val id = metricId(b, R01, "C_r", "all")
    val good = claim(
      ClaimType.MetricClaim,
      List(id),
      text = "Alice Archer has 2 distinct coauthors over all time.",
      subjects = List(R01),
      metric = Some("C_r"),
      window = Some("all"),
      value = Some("2")
    )
    val (a, _) = assemble(
      b,
      List(good),
      List("The window is all time only.", "She surely has 400 more coauthors elsewhere.")
    )
    assert(
      a.text.contains(
        "Model notes (not verified against the evidence): The window is all time only."
      ),
      a.text
    )
    assert(!a.text.contains("400"), a.text)
    assertEquals(a.droppedLimitations, 1)
  }

  test("the core claims are valid wire records, even for a claim with malformed typed fields") {
    val b = RT.bundleOf("b09")
    val id = metricId(b, R01, "C_r", "all")
    val malformed = claim(
      ClaimType.PathHopClaim,
      List("not-an-id", id),
      text = "A hop.",
      from = Some("x"),
      to = Some("y")
    )
    val (a, _) = assemble(b, List(malformed))
    a.claims.foreach { c =>
      assertEquals(AnswerClaim.validator.validate(c), Nil)
      assertEquals(c.status, Unsupported)
    }
    assert(Wire.read[AnswerClaim](Wire.write(a.claims.head)).isRight)
  }

  test("an answer built from verified claims is a valid AnswerResponse whose citations resolve") {
    val q = RT.question("b09")
    val rt = RT.runtime(new FaithfulModel(RT.questions))
    val r = rt.answer(q.question)
    assertEquals(AnswerResponse.validator.validate(r.response), Nil)
    assertEquals(AnswerResponse.citationsResolve(r.response, r.bundle), Nil)
    assertEquals(r.response.answerStatus, Some(Verified))
    assert(Wire.read[AnswerResponse](Wire.write(r.response)).isRight)
    assert(Wire.read[EvidenceBundle](Wire.write(r.bundle)).isRight)
  }

  test(
    "every claim of the verifier carries a rule code, never text of the claim or of the evidence"
  ) {
    val b = RT.bundleOf("b09")
    val id = metricId(b, R01, "C_r", "all")
    val vs = verifier.verify(
      List(
        claim(
          ClaimType.MetricClaim,
          List(id),
          text = "SECRET-TEXT 7",
          subjects = List(R01),
          metric = Some("C_r"),
          window = Some("all"),
          value = Some("7")
        ),
        claim(ClaimType.DescriptiveClaim, Nil, text = "SECRET-TEXT")
      ),
      b
    )
    vs.foreach(v => assert(v.reason.matches("[a-z_-]+"), v.reason))
  }
}
