package org.scholarchain.rag

import org.scholarchain.core.{ClaimType, EvidenceBundle, VerificationStatus}

/** Phase 9, wave 3R, defect 3: claim forms for the facts that had none (a topic count and rank, an
  * edge weight, a whole path found or not found, an absent metric, a cross-community count read
  * from `neighbors`), all with existing core claim types.
  */
class VerifierFormsSpec extends munit.FunSuite {

  import VerificationStatus._

  private val verifier = new ClaimVerifier(RT.cfg)
  private val R01 = "dblp:homepages/r/R01"
  private val R02 = "dblp:homepages/r/R02"
  private val R03 = "dblp:homepages/r/R03"
  private val R04 = "dblp:homepages/r/R04"
  private val R05 = "dblp:homepages/r/R05"
  private val R06 = "dblp:homepages/r/R06"
  private val X01 = "dblp:homepages/x/X01"
  private val X02 = "dblp:homepages/x/X02"
  private val X03 = "dblp:homepages/x/X03"
  private val Y01 = "dblp:homepages/y/Y01"
  private val T102 = "openalex:T102"

  private def idOf(b: EvidenceBundle, expect: ujson.Value): String =
    b.items
      .find(i => Facts.matches(expect, ujson.read(i.text)))
      .getOrElse(fail("no item for " + ujson.write(expect)))
      .evidenceId

  private def claim(
      t: ClaimType,
      cites: List[String],
      subjects: List[String] = Nil,
      metric: Option[String] = None,
      window: Option[String] = None,
      value: Option[String] = None,
      from: Option[String] = None,
      to: Option[String] = None,
      text: String = "claim"
  ): RawClaim = RawClaim(text, t, subjects, metric, window, value, from, to, None, cites)

  private def verdict(b: EvidenceBundle, c: RawClaim): Verdict = verifier.verify(List(c), b).head

  // ------------------------------------------------------------------ topic count and rank

  private lazy val topic: EvidenceBundle = RT.bundleOf("b31")
  private def topicItem(r: String): String =
    idOf(topic, ujson.Obj("kind" -> "topicResearcher", "researcherId" -> r))

  private def count(
      r: String,
      v: String,
      w: String = "2024",
      name: String = "topicWorkCount",
      cites: Option[String] = None
  ) =
    claim(
      ClaimType.MetricClaim,
      List(cites.getOrElse(topicItem(r))),
      List(r, T102),
      Some(name),
      Some(w),
      Some(v)
    )

  test("a topic work count equal to the topicResearcher fact is VERIFIED") {
    assertEquals(verdict(topic, count(X03, "3")), Verdict(Verified, "value-equals-record"))
    assertEquals(verdict(topic, count(X01, "2")), Verdict(Verified, "value-equals-record"))
  }

  test("a topic work count: a different value or window is CONFLICTING, never VERIFIED") {
    assertEquals(verdict(topic, count(X03, "2")), Verdict(Conflicting, "value-differs"))
    assertEquals(verdict(topic, count(X03, "3", w = "all")), Verdict(Conflicting, "window-differs"))
  }

  test(
    "a topic work count for another researcher or topic, or with no fact cited, is UNSUPPORTED"
  ) {
    // X03's value, but the claim names X02 and cites X03's item
    assertEquals(
      verdict(topic, count(X02, "3", cites = Some(topicItem(X03)))),
      Verdict(Unsupported, "no-matching-evidence")
    )
    // the topic ID is not the one of the fact
    val wrongTopic = count(X03, "3").copy(subjectIds = List(X03, "openalex:T999"))
    assertEquals(verdict(topic, wrongTopic), Verdict(Unsupported, "no-matching-evidence"))
    // one subject only: the researcher and the topic are both needed
    assertEquals(
      verdict(topic, count(X03, "3").copy(subjectIds = List(X03))).status,
      Unsupported
    )
  }

  test("a topic work count that cites only SEMANTIC text is UNSUPPORTED") {
    val b = RT.bundleOf("b37")
    val sem = b.items.head.evidenceId
    assertEquals(
      verifier.verify(List(count(X03, "3", cites = Some(sem))), b).head.status,
      Unsupported
    )
  }

  test("a topic rank is checked against the rank of the fact, in the same window") {
    def rank(r: String, v: String, w: String = "2024") =
      claim(
        ClaimType.MetricClaim,
        List(topicItem(r)),
        List(r, T102),
        Some("topicRank"),
        Some(w),
        Some(v)
      )
    assertEquals(verdict(topic, rank(X03, "1")), Verdict(Verified, "value-equals-record"))
    assertEquals(verdict(topic, rank(X01, "2")), Verdict(Verified, "value-equals-record"))
    assertEquals(verdict(topic, rank(X01, "1")), Verdict(Conflicting, "value-differs"))
    assertEquals(verdict(topic, rank(X01, "2", "all")), Verdict(Conflicting, "window-differs"))
  }

  test(
    "the metric names of the new forms are matched case-insensitively, with a small alias table"
  ) {
    List("TOPICWORKCOUNT", "topicWorkcount", " topicworkcount ", "workCount", "WorkCount").foreach {
      n =>
        assertEquals(verdict(topic, count(X03, "3", name = n)).status, Verified, n)
    }
  }

  // ------------------------------------------------------------------ edge weight

  private lazy val edges: EvidenceBundle = RT.bundleOf("b09")
  private def edgeItem(a: String, b: String): String =
    idOf(edges, ujson.Obj("kind" -> "edge", "a" -> a, "b" -> b))

  private def weight(
      a: String,
      b: String,
      v: String,
      w: String = "all",
      name: String = "jointPublicationCount"
  ) =
    claim(
      ClaimType.MetricClaim,
      List(edgeItem(R01, R02)),
      List(a, b),
      Some(name),
      Some(w),
      Some(v)
    )

  test(
    "an edge weight equal to the edge fact is VERIFIED, in either order of the two researchers"
  ) {
    assertEquals(verdict(edges, weight(R01, R02, "2")), Verdict(Verified, "value-equals-record"))
    assertEquals(verdict(edges, weight(R02, R01, "2")), Verdict(Verified, "value-equals-record"))
    assertEquals(verdict(edges, weight(R01, R02, "2", name = "JointPublications")).status, Verified)
  }

  test("an edge weight with another value, window or pair is not VERIFIED") {
    assertEquals(verdict(edges, weight(R01, R02, "3")), Verdict(Conflicting, "value-differs"))
    assertEquals(
      verdict(edges, weight(R01, R02, "2", w = "2023")),
      Verdict(Conflicting, "window-differs")
    )
    // the cited fact is the R01-R02 edge, the claim names R01-R03
    assertEquals(
      verdict(edges, weight(R01, R03, "1")),
      Verdict(Unsupported, "no-matching-evidence")
    )
    // one researcher only
    assertEquals(
      verdict(edges, weight(R01, R02, "2").copy(subjectIds = List(R01))).status,
      Unsupported
    )
  }

  // ------------------------------------------------------------------ whole paths

  private def pathClaim(
      b: EvidenceBundle,
      a: String,
      z: String,
      name: String,
      v: String,
      w: String = "all"
  ) =
    claim(
      ClaimType.PathHopClaim,
      List(idOf(b, ujson.Obj("kind" -> "path"))),
      Nil,
      Some(name),
      Some(w),
      Some(v),
      Some(a),
      Some(z)
    )

  test("a path found: the length and the endpoints are checked, in either direction") {
    val b = RT.bundleOf("b17")
    assertEquals(
      verdict(b, pathClaim(b, R01, R04, "pathLength", "2", "2023")),
      Verdict(Verified, "path-length-equals-record")
    )
    assertEquals(
      verdict(b, pathClaim(b, R04, R01, "pathLength", "2", "2023")),
      Verdict(Verified, "path-length-equals-record")
    )
    assertEquals(
      verdict(b, pathClaim(b, R01, R04, "pathLength", "3", "2023")),
      Verdict(Conflicting, "value-differs")
    )
    assertEquals(
      verdict(b, pathClaim(b, R01, R04, "pathLength", "2", "all")),
      Verdict(Conflicting, "window-differs")
    )
    // endpoints that are not the ends of the cited path
    assertEquals(
      verdict(b, pathClaim(b, R01, R03, "pathLength", "2", "2023")).status,
      Unsupported
    )
    assertEquals(verdict(b, pathClaim(b, R01, R04, "PathLength", "2", "2023")).status, Verified)
  }

  test(
    "a path that was not found: noPathWithin states the bound, and a found path contradicts it"
  ) {
    val b = RT.bundleOf("b15")
    assertEquals(
      verdict(b, pathClaim(b, R01, R06, "noPathWithin", "4")),
      Verdict(Verified, "no-path-within-bound")
    )
    assertEquals(
      verdict(b, pathClaim(b, R01, R06, "noPathWithin", "5")),
      Verdict(Conflicting, "value-differs")
    )
    // a length claim against a path that was not found
    assertEquals(
      verdict(b, pathClaim(b, R01, R06, "pathLength", "2")),
      Verdict(Conflicting, "path-not-found-in-evidence")
    )
    val found = RT.bundleOf("b11")
    assertEquals(
      verdict(found, pathClaim(found, R01, R02, "noPathWithin", "4")),
      Verdict(Conflicting, "path-found-in-evidence")
    )
  }

  test("the single-hop form is unchanged: consecutive researchers of a found path") {
    val b = RT.bundleOf("b17")
    val path = idOf(b, ujson.Obj("kind" -> "path"))
    assertEquals(
      verdict(
        b,
        claim(
          ClaimType.PathHopClaim,
          List(path),
          from = Some(R01),
          to = Some(R03),
          window = Some("2023")
        )
      ),
      Verdict(Verified, "hop-in-evidence")
    )
    // R01 to R04 is not one hop, and the old form does not accept it
    assertEquals(
      verdict(
        b,
        claim(ClaimType.PathHopClaim, List(path), from = Some(R01), to = Some(R04))
      ).status,
      Unsupported
    )
  }

  // ------------------------------------------------------------------ absent metric

  test("a WINDOW claim with a researcher is the absent-metric form") {
    val b = RT.bundleOf("b29")
    val absent = idOf(b, ujson.Obj("kind" -> "metricAbsent", "researcherId" -> R05))
    assertEquals(
      verdict(b, claim(ClaimType.WindowClaim, List(absent), List(R05), window = Some("2023"))),
      Verdict(Verified, "metric-absent-in-evidence")
    )
    // another researcher
    assertEquals(
      verdict(
        b,
        claim(ClaimType.WindowClaim, List(absent), List(R03), window = Some("2023"))
      ).status,
      Unsupported
    )
    // another window
    assertNotEquals(
      verdict(
        b,
        claim(ClaimType.WindowClaim, List(absent), List(R05), window = Some("2024"))
      ).status,
      Verified
    )
  }

  test("a metric that is stored in the window contradicts an absence claim") {
    val b = RT.bundleOf("b09")
    val metric = idOf(
      b,
      ujson.Obj("kind" -> "metric", "researcherId" -> R01, "metric" -> "C_r", "window" -> "all")
    )
    assertEquals(
      verdict(b, claim(ClaimType.WindowClaim, List(metric), List(R01), window = Some("all"))),
      Verdict(Conflicting, "metric-present-in-evidence")
    )
  }

  test("a WINDOW claim with no researcher keeps its old rule: the window is in the evidence") {
    val b = RT.bundleOf("b09")
    val metric = idOf(
      b,
      ujson.Obj("kind" -> "metric", "researcherId" -> R01, "metric" -> "C_r", "window" -> "all")
    )
    assertEquals(
      verdict(b, claim(ClaimType.WindowClaim, List(metric), window = Some("all"))).status,
      Verified
    )
  }

  // ------------------------------------------------------------------ cross-community count from neighbors

  test("a cross-community edge count is also read from a neighbors fact") {
    val b = RT.bundleOf("b24")
    val nb = idOf(b, ujson.Obj("kind" -> "neighbors", "communityId" -> X01))
    def cross(v: String, w: String = "all") =
      claim(
        ClaimType.CommunityClaim,
        List(nb),
        List(X01, Y01),
        Some("crossCommunityEdgeCount"),
        Some(w),
        Some(v)
      )
    assertEquals(verdict(b, cross("1")), Verdict(Verified, "value-equals-record"))
    assertEquals(verdict(b, cross("2")), Verdict(Conflicting, "value-differs"))
    assertEquals(verdict(b, cross("1", "2023")), Verdict(Conflicting, "window-differs"))
    assertEquals(
      verdict(b, cross("1").copy(subjectIds = List(X01, X02))).status,
      Unsupported
    )
  }

  // ------------------------------------------------------------------ D25: the extra names are not P_r to W_r

  private val six = List("P_r", "C_r", "T_r", "A_r", "M_r", "W_r")
  private val extraNames =
    List(
      "topicWorkCount",
      "topicRank",
      "jointPublicationCount",
      "workCount",
      "TOPICRANK",
      "JointPublications"
    )

  test("D25: a claim named like an extra measure never verifies against a P_r to W_r fact") {
    val b = RT.bundleOf("b09")
    val metricItems = b.items.filter { i =>
      val f = ujson.read(i.text)
      f.obj.get("kind").exists(_.strOpt.contains("metric")) &&
      f("researcherId").str == R01
    }
    assert(metricItems.nonEmpty)
    metricItems.foreach { i =>
      val f = ujson.read(i.text)
      extraNames.foreach { n =>
        List(ClaimType.MetricClaim, ClaimType.BridgeClaim).foreach { t =>
          val v = verdict(
            b,
            claim(
              t,
              List(i.evidenceId),
              List(R01),
              Some(n),
              Some(f("window").str),
              Some(f("value").str)
            )
          )
          assertEquals(v.status, Unsupported, n + " " + t.wire + " vs " + f("metric").str)
        }
      }
    }
  }

  test("D25: a claim named P_r to W_r never verifies against a topic, edge or path fact") {
    six.foreach { n =>
      val c = claim(
        ClaimType.MetricClaim,
        List(topicItem(X03)),
        List(X03, T102),
        Some(n),
        Some("2024"),
        Some("3")
      )
      assertNotEquals(verdict(topic, c).status, Verified, n)
      val e = claim(
        ClaimType.MetricClaim,
        List(edgeItem(R01, R02)),
        List(R01, R02),
        Some(n),
        Some("all"),
        Some("2")
      )
      assertNotEquals(verdict(edges, e).status, Verified, n)
    }
  }

  test("D25: the six metrics keep their own names and still verify") {
    val b = RT.bundleOf("b09")
    six.foreach { n =>
      val items = b.items.filter { i =>
        val f = ujson.read(i.text)
        f.obj.get("kind").exists(_.strOpt.contains("metric")) &&
        f.obj.get("metric").exists(_.strOpt.contains(n)) && f("researcherId").str == R01
      }
      items.foreach { i =>
        val f = ujson.read(i.text)
        val c = claim(
          ClaimType.MetricClaim,
          List(i.evidenceId),
          List(R01),
          Some(n),
          Some(f("window").str),
          Some(f("value").str)
        )
        assertEquals(verdict(b, c), Verdict(Verified, "value-equals-record"), n)
      }
    }
  }

  // ------------------------------------------------------------------ the claims are valid core records

  test("the new forms stay METRIC, PATH_HOP, WINDOW and COMMUNITY records: no downgrade") {
    val claims = List(
      count(X03, "3"),
      weight(R01, R02, "2"),
      claim(
        ClaimType.WindowClaim,
        List(topicItem(X03)),
        List(R01),
        window = Some("all")
      )
    )
    val out = SynthesisOutput(claims, Nil)
    val verdicts = List.fill(claims.size)(Verdict(Verified, "x"))
    val a = AnswerAssembler.assemble(out, verdicts, RT.cfg.spark.windows, RT.served, Nil)
    assertEquals(
      a.claims.map(_.claimType),
      List(ClaimType.MetricClaim, ClaimType.MetricClaim, ClaimType.WindowClaim)
    )
    assertEquals(
      a.claims.map(_.metricName),
      List(Some("topicWorkCount"), Some("jointPublicationCount"), None)
    )
    val b = RT.bundleOf("b15")
    val p = pathClaim(b, R01, R06, "noPathWithin", "4")
    val a2 = AnswerAssembler.assemble(
      SynthesisOutput(List(p), Nil),
      List(Verdict(Verified, "x")),
      RT.cfg.spark.windows,
      RT.served,
      Nil
    )
    assertEquals(a2.claims.head.claimType, ClaimType.PathHopClaim)
    assertEquals(a2.claims.head.metricName, Some("noPathWithin"))
    assertEquals(a2.claims.head.value, Some("4"))
  }
}
