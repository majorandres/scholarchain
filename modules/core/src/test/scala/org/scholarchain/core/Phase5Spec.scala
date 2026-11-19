package org.scholarchain.core

import Samples._

/** Phase 5, part A: the E5 identifier namespaces and the E8 entity assignment record. */
class Phase5Spec extends munit.FunSuite {

  private def rejects(f: => Any, label: String): Unit =
    intercept[IllegalArgumentException](f);
  ()

  // ----- dblpname (E1, E5) --------------------------------------------------------------------

  test("dblpname keeps the exact decoded name, four-digit suffix included") {
    assertEquals(StableIds.normalizeDblpName("Wei Wang 0003"), "Wei Wang 0003")
    assertEquals(StableIds.normalizeDblpName("  Wei Wang 0003\t\n"), "Wei Wang 0003")
    assertEquals(StableIds.identifierKey("dblpname", "Wei Wang 0003"), "dblpname:Wei Wang 0003")
    assertEquals(StableIds.normalizeDblpName("José Müller"), "José Müller")
  }

  test("dblpname does not fold case, accents, internal spaces or Unicode form") {
    assertNotEquals(StableIds.normalizeDblpName("wei wang 0003"), "Wei Wang 0003")
    assertNotEquals(StableIds.normalizeDblpName("Jose Muller"), "José Müller")
    assertEquals(StableIds.normalizeDblpName("A  B"), "A  B")
    val nfc = "é"
    val nfd = "é"
    assertNotEquals(StableIds.normalizeDblpName(nfc), StableIds.normalizeDblpName(nfd))
  }

  test("dblpname rejects null, blank and control characters") {
    rejects(StableIds.normalizeDblpName(null), "null")
    rejects(StableIds.normalizeDblpName(""), "empty")
    rejects(StableIds.normalizeDblpName("  \t\n"), "blank")
    rejects(StableIds.normalizeDblpName("Wei\nWang"), "newline")
    rejects(StableIds.normalizeDblpName("Wei\tWang"), "tab")
    rejects(StableIds.normalizeDblpName("Wei\u0000Wang"), "nul")
    rejects(StableIds.normalizeDblpName("Wei\u007fWang"), "del")
  }

  // ----- arxiv --------------------------------------------------------------------------------

  test("arxiv accepts new-style, old-style, prefix, URL and version forms") {
    val cases = List(
      "2301.12345" -> "2301.12345",
      "2301.12345v3" -> "2301.12345",
      "arXiv:2301.12345" -> "2301.12345",
      "ARXIV:2301.12345V2" -> "2301.12345",
      "  arXiv:2301.12345v1 " -> "2301.12345",
      "https://arxiv.org/abs/2301.12345" -> "2301.12345",
      "http://www.arxiv.org/abs/2301.12345v2" -> "2301.12345",
      "https://arxiv.org/pdf/2301.12345.pdf" -> "2301.12345",
      "https://arxiv.org/pdf/2301.12345v2.pdf" -> "2301.12345",
      "https://export.arxiv.org/abs/2301.12345" -> "2301.12345",
      "HTTPS://ARXIV.ORG/PDF/2301.12345V2.PDF" -> "2301.12345",
      "0704.0001" -> "0704.0001",
      "1412.9999" -> "1412.9999",
      "1501.00001" -> "1501.00001",
      "hep-th/9901001" -> "hep-th/9901001",
      "math/0309136v2" -> "math/0309136",
      "math.GT/0309136" -> "math.GT/0309136",
      "math.gt/0309136" -> "math.GT/0309136",
      "arXiv:math.GT/0309136v1" -> "math.GT/0309136",
      "https://arxiv.org/abs/math.GT/0309136" -> "math.GT/0309136",
      "https://arxiv.org/pdf/cond-mat/0001001.pdf" -> "cond-mat/0001001"
    )
    cases.foreach { case (in, out) =>
      assertEquals(StableIds.normalizeArxiv(in), out, in)
      assertEquals(StableIds.normalizeArxiv(out), out, "idempotent " + out)
      assertEquals(StableIds.identifierKey("arxiv", in), "arxiv:" + out)
      assert(Ids.isCanonicalPhase5Key("arxiv:" + out), out)
    }
  }

  test("arxiv rejects malformed, out-of-range and foreign input") {
    List(
      "",
      "   ",
      "2301.1234", // 4 digits after 1412
      "1412.12345", // 5 digits before 1501
      "0703.0001", // before the new scheme
      "2313.12345", // month 13
      "2300.12345", // month 00
      "2301.123456",
      "2301.123",
      "230.12345",
      "math/030913", // 6 digits
      "math/0313136", // month 13
      "math/03091366",
      "Math/0309136x",
      "math.G/0309136",
      "math.GTX/0309136",
      "/0309136",
      "arxiv:",
      "https://example.org/abs/2301.12345",
      "https://arxiv.org/html/2301.12345",
      "10.48550/arXiv.2301.12345",
      "2301.12345 extra",
      "v2"
    ).foreach(in => rejects(StableIds.normalizeArxiv(in), in))
    rejects(StableIds.normalizeArxiv(null), "null")
  }

  // ----- s2 -----------------------------------------------------------------------------------

  test("s2 accepts a 40-hex paper ID (lower-cased) and a CorpusId (corpusid:<digits>)") {
    val hex = "649def34f8be52c8b66281af98ae884c09aef38b"
    assertEquals(StableIds.normalizeS2(hex), hex)
    assertEquals(StableIds.normalizeS2(hex.toUpperCase), hex)
    assertEquals(StableIds.normalizeS2(" s2:" + hex + " "), hex)
    assertEquals(StableIds.identifierKey("s2", hex.toUpperCase), "s2:" + hex)
    assertEquals(StableIds.normalizeS2("CorpusId:215416146"), "corpusid:215416146")
    assertEquals(StableIds.normalizeS2("corpusid:215416146"), "corpusid:215416146")
    assertEquals(StableIds.normalizeS2("s2:CORPUSID:7"), "corpusid:7")
    assertEquals(StableIds.identifierKey("s2", "CorpusId:215416146"), "s2:corpusid:215416146")
    assertEquals(StableIds.normalizeS2("corpusid:0012"), "corpusid:0012")
    assert(Ids.isCanonicalPhase5Key("s2:corpusid:215416146"))
    assert(Ids.isCanonicalPhase5Key("s2:" + hex))
  }

  test("s2 rejects wrong lengths, non-hex, empty and non-numeric CorpusIds") {
    val hex = "649def34f8be52c8b66281af98ae884c09aef38b"
    List(
      "",
      hex.drop(1),
      hex + "0",
      hex.dropRight(1) + "g",
      "corpusid:",
      "corpusid:12a",
      "corpusid:-1",
      "corpusid:1234567890123", // 13 digits
      "215416146",
      "corpus:1",
      "paper:" + hex
    ).foreach(in => rejects(StableIds.normalizeS2(in), in))
    rejects(StableIds.normalizeS2(null), "null")
  }

  // ----- repo ---------------------------------------------------------------------------------

  test("repo normalizes to lower-case host plus path") {
    val cases = List(
      "https://github.com/Apache/Spark" -> "github.com/apache/spark",
      "http://www.GitHub.com/Apache/Spark.git" -> "github.com/apache/spark",
      "github.com/apache/spark/" -> "github.com/apache/spark",
      "https://github.com/apache/spark.git/" -> "github.com/apache/spark",
      "  HTTPS://GITHUB.COM/a/b-c_d.e  " -> "github.com/a/b-c_d.e",
      "https://gitlab.com/group/project" -> "gitlab.com/group/project",
      "https://gitlab.com/group/sub/project.git" -> "gitlab.com/group/sub/project",
      "https://bitbucket.org/Team/Repo" -> "bitbucket.org/team/repo",
      "www.bitbucket.org/team/repo" -> "bitbucket.org/team/repo"
    )
    cases.foreach { case (in, out) =>
      assertEquals(StableIds.normalizeRepo(in), out, in)
      assertEquals(StableIds.normalizeRepo(out), out, "idempotent " + out)
      assertEquals(StableIds.identifierKey("repo", in), "repo:" + out)
      assert(Ids.isCanonicalPhase5Key("repo:" + out), out)
    }
  }

  test("repo rejects other hosts, bad paths, ports, user info, query and fragment") {
    List(
      "",
      "https://example.com/a/b",
      "https://github.com.evil.com/a/b",
      "https://evilgithub.com/a/b",
      "https://github.com",
      "https://github.com/",
      "https://github.com/owner",
      "https://github.com/owner/repo/tree/main",
      "https://github.com//repo",
      "https://github.com/owner//repo",
      "https://github.com/../repo",
      "https://github.com/./repo",
      "https://gitlab.com/group",
      "https://github.com:443/a/b",
      "https://user@github.com/a/b",
      "git@github.com:a/b.git",
      "ssh://git@github.com/a/b",
      "https://github.com/a/b?tab=readme",
      "https://github.com/a/b#readme",
      "https://github.com/a b/c",
      "ftp://github.com/a/b"
    ).foreach(in => rejects(StableIds.normalizeRepo(in), in))
    rejects(StableIds.normalizeRepo(null), "null")
  }

  // ----- the single entry point and the index-record rule -------------------------------------

  test("identifierKey covers every namespace and keeps the four original behaviours") {
    assertEquals(StableIds.identifierKey("doi", "https://doi.org/10.1000/ABC"), "doi:10.1000/abc")
    assertEquals(
      StableIds.identifierKey("orcid", "https://orcid.org/0000-0002-1825-009x"),
      "orcid:0000-0002-1825-009X"
    )
    assertEquals(
      StableIds.identifierKey("openalex", "https://openalex.org/W2741809807"),
      "openalex:W2741809807"
    )
    assertEquals(StableIds.identifierKey("dblp", " conf/x/Y20 "), "dblp:conf/x/Y20")
    rejects(StableIds.identifierKey("isbn", "x"), "unknown namespace")
    assertEquals(Ids.IdentifierNamespaces.size, 8)
    Ids.IdentifierNamespaces.foreach(ns => assert(Ids.IdentifierNamespaces.contains(ns)))
    assertEquals(Ids.Phase5Namespaces, List("dblpname", "arxiv", "s2", "repo"))
  }

  test("isCanonicalPhase5Key rejects non-canonical and old-namespace keys") {
    assert(!Ids.isCanonicalPhase5Key("arxiv:2301.12345v2"))
    assert(!Ids.isCanonicalPhase5Key("arxiv:arXiv:2301.12345"))
    assert(!Ids.isCanonicalPhase5Key("repo:GitHub.com/A/B"))
    assert(!Ids.isCanonicalPhase5Key("s2:CORPUSID:1"))
    assert(!Ids.isCanonicalPhase5Key("dblpname: Wei Wang"))
    assert(!Ids.isCanonicalPhase5Key("dblpname:"))
    assert(!Ids.isCanonicalPhase5Key("doi:10.1000/x"))
    assert(!Ids.isCanonicalPhase5Key(null))
  }

  test("an IdentifierIndexEntry with a Phase 5 namespace needs a canonical key") {
    def entry(ns: String, key: String): IdentifierIndexEntry =
      indexEntry.copy(identifierKey = key, namespace = ns)
    val v = implicitly[Validator[IdentifierIndexEntry]]
    assertEquals(v.validate(entry("arxiv", "arxiv:2301.12345")), Nil)
    assertEquals(v.validate(entry("dblpname", "dblpname:Wei Wang 0003")), Nil)
    assertEquals(v.validate(entry("repo", "repo:github.com/a/b")), Nil)
    assertEquals(v.validate(entry("s2", "s2:corpusid:1")), Nil)
    assert(v.validate(entry("arxiv", "arxiv:2301.12345v2")).exists(_.contains("canonical")))
    assert(v.validate(entry("repo", "repo:https://github.com/a/b")).exists(_.contains("canonical")))
    assert(v.validate(entry("s2", "s2:ABC")).exists(_.contains("canonical")))
    assert(v.validate(entry("dblpname", "dblpname: x")).exists(_.contains("canonical")))
    assert(v.validate(entry("isbn", "isbn:1")).nonEmpty)
  }

  // ----- E8 EntityAssignment ------------------------------------------------------------------

  private val av = implicitly[Validator[EntityAssignment]]

  private def assertBad(a: EntityAssignment, fragment: String): Unit = {
    val es = av.validate(a)
    assert(es.exists(_.contains(fragment)), "expected '" + fragment + "', got " + es)
  }

  test("E8: the sample assignments are valid") {
    assertEquals(av.validate(assignment), Nil)
    assertEquals(av.validate(neverComparedAssignment), Nil)
  }

  test("E8: every match path has a valid assignment for the kinds it applies to") {
    val mentionLinked = List(
      MatchPath.ExactId,
      MatchPath.DeterministicBibliographic,
      MatchPath.Probabilistic,
      MatchPath.LlmAdjudicated
    )
    mentionLinked.foreach(p =>
      assertEquals(av.validate(assignment.copy(matchPath = p)), Nil, p.wire)
    )
    List(MatchPath.ExactId, MatchPath.Probabilistic, MatchPath.LlmAdjudicated).foreach { p =>
      val w =
        neverComparedAssignment.copy(matchPath = p, clusterSize = 2, canonicalId = OtherWorkId)
      assertEquals(av.validate(w), Nil, p.wire)
    }
    List(MatchPath.Singleton, MatchPath.OversizeBlockNotCompared, MatchPath.MissingBlockingKey)
      .foreach { p =>
        assertEquals(
          av.validate(assignment.copy(matchPath = p, clusterSize = 1, decisionIds = Nil)),
          Nil
        )
      }
  }

  test("E8: rejects missing provenance fields, bad schema version and policy mismatch") {
    assertBad(assignment.copy(schemaVersion = 99), "schemaVersion")
    assertBad(assignment.copy(provenance = provEr("").copy(sourceRecordId = "")), "provenance")
    assertBad(assignment.copy(provenance = provEr("x").copy(runId = "run-1")), "provenance")
    assertBad(assignment.copy(policyVersion = "er-policy-v2"), "policyVersion must equal")
    assertBad(
      assignment.copy(policyVersion = " ", provenance = provEr("x").copy(policyVersion = " ")),
      "policyVersion"
    )
  }

  test("E8: entity and canonical IDs must be of the right kind") {
    assertBad(assignment.copy(entityId = ResearcherA), "entityId must be a mention ID or a work ID")
    assertBad(assignment.copy(entityId = "nonsense"), "entityId")
    // a mention's canonical ID is a researcher ID, not a work or mention ID
    assertBad(assignment.copy(canonicalId = WorkId), "canonicalId")
    assertBad(assignment.copy(canonicalId = MentionHigh), "canonicalId")
    // a work's canonical ID is a work ID
    assertBad(neverComparedAssignment.copy(canonicalId = ResearcherA), "canonicalId")
    assertBad(neverComparedAssignment.copy(canonicalId = "doi:not-a-doi"), "canonicalId")
  }

  test("E8: cluster size, decision IDs, reasons and path rules") {
    assertBad(assignment.copy(clusterSize = 0), "clusterSize")
    assertBad(assignment.copy(matchPath = MatchPath.Singleton), "clusterSize 1")
    assertBad(assignment.copy(matchPath = MatchPath.Singleton, clusterSize = 1), "no decisionIds")
    assertBad(
      neverComparedAssignment.copy(matchPath = MatchPath.MissingBlockingKey, clusterSize = 3),
      "clusterSize 1"
    )
    assertBad(assignment.copy(decisionIds = List("sc-decision:v1:abc")), "decisionIds")
    val d2 = StableIds.matchDecisionId(MentionLow, MentionHigh, "other")
    val sorted = List(decision.decisionId, d2).sorted
    assertEquals(av.validate(assignment.copy(decisionIds = sorted)), Nil)
    assertBad(assignment.copy(decisionIds = sorted.reverse), "sorted")
    assertBad(assignment.copy(decisionIds = List(d2, d2)), "distinct")
    assertBad(assignment.copy(reasons = List("ok", " ")), "reasons")
    assertBad(
      neverComparedAssignment
        .copy(matchPath = MatchPath.DeterministicBibliographic, clusterSize = 2),
      "mentions only"
    )
  }

  test("E8: unknown match path wire strings are rejected on read") {
    val json = Wire.write(assignment).replace("\"probabilistic\"", "\"fuzzy\"")
    val rejected = scala.util.Try(Wire.read[EntityAssignment](json)) match {
      case scala.util.Success(r) => r.isLeft
      case scala.util.Failure(_) => true
    }
    assert(rejected)
  }
}
