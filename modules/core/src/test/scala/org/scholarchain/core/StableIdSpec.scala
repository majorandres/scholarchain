package org.scholarchain.core

import Samples._

/** Frozen stable ID formulas: known inputs and pinned outputs. Pins 1 to 5 were also recomputed
  * with sha256sum.
  */
class StableIdSpec extends munit.FunSuite {

  private def descriptiveClaimId(text: String, evidenceIds: List[String]): String =
    StableIds.claimId(
      text,
      ClaimType.DescriptiveClaim,
      Nil,
      None,
      None,
      None,
      None,
      None,
      None,
      evidenceIds
    )

  test("coauthor edge ID is pinned (sc-edge)") {
    assertEquals(
      StableIds.coauthorEdgeId(
        "dblp:homepages/s/JSmith",
        "orcid:0000-0002-1825-0097",
        TimeWindow(2020, 2024),
        "graph-policy-v1"
      ),
      "sc-edge:v1:305b3a968464fbe1e6f7749f2d23ed77e7cd86b7aa500f7359cbad4e0037c29a"
    )
  }

  test("content hash is pinned (sha256 over NFC UTF-8 text)") {
    assertEquals(
      Hashing.contentHash(EvidenceText),
      "sha256:9f0f9e99b4c78b91fa75013f0dc6b4448e10fafd659a1bfc314e26bc5bd754ff"
    )
  }

  test("chunk ID is pinned (sc-chunk)") {
    assertEquals(
      StableIds.chunkId(
        "dblp:homepages/s/JSmith",
        "dblp.xml.2026-11-01",
        "profile",
        Some(0),
        EvidenceHash
      ),
      "sc-chunk:v1:6c49ae345ac09390a246c2d891d45bb4d133c1905a6a8107b0330b090c598f94"
    )
  }

  test("fallback work ID is pinned (sc-work)") {
    assertEquals(
      StableIds.workIdFallback("  A Study  of X ", Some(2020), "J. Smith".replace(".", "")),
      "sc-work:v1:ff8deeedbc1887b763ce08687c1d1814f7a21985676835f65cef26d83ffba3dc"
    )
  }

  test("identity researcher ID is pinned and independent of member order (sc-researcher)") {
    val expected =
      "sc-researcher:v1:35a35e718e48aee805d60c9970573e6aed6ed0b099ecf8c460fad322e9f18eca"
    assertEquals(
      StableIds
        .researcherIdFromIdentity("er-policy-v1", List("sc-mention:v1:bbb", "sc-mention:v1:aaa")),
      expected
    )
    assertEquals(
      StableIds
        .researcherIdFromIdentity("er-policy-v1", List("sc-mention:v1:aaa", "sc-mention:v1:bbb")),
      expected
    )
  }

  test("venue ID is pinned (sc-venue)") {
    assertEquals(
      StableIds.venueId("Example Conference on X"),
      "sc-venue:v1:a9b8f4951c2c6852922991c812ff2da7e916416fc48bf7fc1d295aee72a7a570"
    )
    assertEquals(
      StableIds.venueId("  example   CONFERENCE on x "),
      StableIds.venueId("Example Conference on X")
    )
  }

  test("run ID, evidence ID, graph edge ID are pinned") {
    assertEquals(
      RunId,
      "sc-run:v1:d5b310d533a43665a80a70292e903e0d8722d8e991a12e1d0649d9440fdbf628"
    )
    assertEquals(
      EvidenceId,
      "sc-evidence:v1:3a8ca90d41b72b5f2f3a248d4f4164c78f459cfa2781525aff5e0c43b1b24fd6"
    )
    assertEquals(
      graphEdge.edgeId,
      "sc-gedge:v1:b3909048155499def4e4b4520905a410a7d5e5b919d4f95f001c3c541805ad10"
    )
  }

  test("Phase 9: the typed-claim, empty-bundle and abstention IDs are pinned") {
    assertEquals(
      metricClaim.claimId,
      "sc-claim:v1:9dbaf36283908269cc699bd30c7bfff9759866517516e50f910074d9bba51987"
    )
    assertEquals(
      EmptyBundleId,
      "sc-bundle:v1:71586417201c90693ab66d12e3a53e3ac27dc756a977caf40cb4a566949a51f0"
    )
    assertEquals(
      abstainingResponse.responseId,
      "sc-response:v1:7f2a5d85b25553195fa39685f9a52ae0d13f0c0456980fbb2180e26038a987b7"
    )
  }

  test("plan, bundle, claim, response, candidate, decision, mention IDs are pinned") {
    assertEquals(
      PlanId,
      "sc-plan:v1:12a5bdc6431be61a3170808073eda01d40d9008541b8e2775c3832deac281953"
    )
    assertEquals(
      BundleId,
      "sc-bundle:v1:7fc4015832d7da3b03d20957da77903c60d0e4bca0af2eb0665ced18a11e1851"
    )
    assertEquals(
      claim.claimId,
      "sc-claim:v1:30c684d61c4b824ca45340929c3054929f653ad81327d5e66d61d85bd08f04bf"
    )
    assertEquals(
      response.responseId,
      "sc-response:v1:f5043b3ebbc0addf7e78d55ab0e97399b20cc2bfea812588cc9d24d663e70178"
    )
    assertEquals(
      candidate.candidateId,
      "sc-candidate:v1:f0a19538091c76105860768ec4ca355c612db3267e8e50b9a00a3a10bc7a9582"
    )
    assertEquals(
      decision.decisionId,
      "sc-decision:v1:6358b867cd9e6f5af4af97cc14b30e568c024ef07c422f3460697a328be4d54e"
    )
    assertEquals(
      MentionIds.toSet,
      Set(
        "sc-mention:v1:7dfb653bd2ba85ac1a908c603e4261b5fa50b888c156144f07b54970d548d113",
        "sc-mention:v1:fdf425aabdb358c67c0ef9a627cdb65ff1fd5fa102d49f11c02ba7fe1cbe767b"
      )
    )
  }

  test("external IDs are used as-is with their namespace") {
    assertEquals(StableIds.workIdFromSource("dblp", "conf/x/Y20"), "dblp:conf/x/Y20")
    assertEquals(
      StableIds.workIdFromSource("doi", "https://doi.org/10.1000/ABC.1"),
      "doi:10.1000/abc.1"
    )
    assertEquals(
      StableIds.workIdFromSource("openalex", "https://openalex.org/W2741809807"),
      "openalex:W2741809807"
    )
    assertEquals(
      StableIds.researcherIdFromExternal("orcid", "https://orcid.org/0000-0002-1825-0097"),
      "orcid:0000-0002-1825-0097"
    )
  }

  test("external ID builders reject malformed input") {
    intercept[IllegalArgumentException](StableIds.workIdFromSource("openalex", "A123"))
    intercept[IllegalArgumentException](StableIds.workIdFromSource("isbn", "123"))
    intercept[IllegalArgumentException](
      StableIds.researcherIdFromExternal("orcid", "0000-0002-1825-0098")
    )
    intercept[IllegalArgumentException](StableIds.researcherIdFromExternal("doi", "10.1000/x"))
  }

  test("normalizeOrcid accepts https and http orcid.org forms and upper-cases the X") {
    assertEquals(
      StableIds.normalizeOrcid("http://orcid.org/0000-0002-1825-0097"),
      "0000-0002-1825-0097"
    )
    assertEquals(
      StableIds.normalizeOrcid("https://orcid.org/0000-0002-1694-233x"),
      "0000-0002-1694-233X"
    )
    assertEquals(StableIds.normalizeOrcid("0000-0002-1694-233x"), "0000-0002-1694-233X")
    assertEquals(
      StableIds.researcherIdFromExternal("orcid", "http://orcid.org/0000-0002-1694-233x"),
      "orcid:0000-0002-1694-233X"
    )
    intercept[IllegalArgumentException](
      StableIds.researcherIdFromExternal("orcid", "http://orcid.org/0000-0002-1694-2330")
    )
    intercept[IllegalArgumentException](
      StableIds.researcherIdFromExternal("orcid", "ftp://orcid.org/0000-0002-1825-0097")
    )
  }

  test("normalizeDoi percent-decodes URL forms only, strictly") {
    assertEquals(StableIds.normalizeDoi("https://doi.org/10.1000/ABC%3C1%3E"), "10.1000/abc<1>")
    assertEquals(StableIds.normalizeDoi("HTTP://DX.DOI.ORG/10.1000/A%3c1%3E"), "10.1000/a<1>")
    // plus stays plus
    assertEquals(StableIds.normalizeDoi("https://doi.org/10.1000/A+B"), "10.1000/a+b")
    // UTF-8 multi-byte
    assertEquals(StableIds.normalizeDoi("https://doi.org/10.1000/%C3%89"), "10.1000/é")
    // malformed, truncated, and invalid UTF-8 are rejected
    intercept[IllegalArgumentException](StableIds.normalizeDoi("https://doi.org/10.1000/a%ZZ"))
    intercept[IllegalArgumentException](StableIds.normalizeDoi("https://doi.org/10.1000/a%3"))
    intercept[IllegalArgumentException](StableIds.normalizeDoi("https://doi.org/10.1000/a%"))
    intercept[IllegalArgumentException](StableIds.normalizeDoi("https://doi.org/10.1000/a%FF"))
    // bare and doi: forms are not decoded
    assertEquals(StableIds.normalizeDoi("10.1000/A%3C1"), "10.1000/a%3c1")
    assertEquals(StableIds.normalizeDoi("doi:10.1000/A%ZZ"), "10.1000/a%zz")
  }

  test("ORCID check character: digit and X cases") {
    assert(Ids.isOrcid("orcid:0000-0002-1825-0097"))
    assert(Ids.isOrcid("orcid:0000-0002-1694-233X"))
    assert(!Ids.isOrcid("orcid:0000-0002-1694-2330"))
    assert(!Ids.isOrcid("orcid:0000-0002-1825-009"))
  }

  test("NFC: composed and decomposed forms hash identically") {
    val composed = "café"
    val decomposed = "café"
    assertNotEquals(composed, decomposed)
    assertEquals(
      StableIds.workIdFallback(composed, None, "x"),
      StableIds.workIdFallback(decomposed, None, "x")
    )
    assertEquals(Hashing.contentHash(composed), Hashing.contentHash(decomposed))
  }

  test("a part containing the separator is rejected") {
    intercept[IllegalArgumentException](Hashing.hashedId("sc-test", List("a\u001Fb")))
  }

  test("parts are not ambiguous: moving a character across the separator changes the ID") {
    assertNotEquals(
      Hashing.hashedId("sc-test", List("ab", "c")),
      Hashing.hashedId("sc-test", List("a", "bc"))
    )
  }

  test("evidence and bundle IDs ignore the order of subject and evidence lists") {
    assertEquals(
      StableIds
        .evidenceId(
          EvidenceType.Publication,
          EvidenceHash,
          Some(Window),
          Some(MetricVersion),
          List(ResearcherB, WorkId, ResearcherA)
        ),
      EvidenceId
    )
    assertEquals(StableIds.bundleId(List(PlanId), List(EvidenceId, EvidenceId)), BundleId)
  }

  test(
    "run ID is timestamp independent and changes with commit, config, stage, attempt and snapshots"
  ) {
    def run(
        c: String = Commit,
        h: String = ConfigHash,
        s: String = "hadoop-parse",
        a: Int = 1,
        sn: List[DatasetSnapshot] = Snapshots
    ) =
      StableIds.runId(c, h, s, a, sn)
    assertEquals(run(), RunId)
    assertEquals(run(), run())
    val others = List(
      run(c = "f" * 40),
      run(h = Hashing.contentHash("other")),
      run(s = "spark-graph"),
      run(a = 2),
      run(sn = List(DatasetSnapshot(SourceType.Dblp, "dblp.xml.2026-12-01")))
    )
    assertEquals((RunId :: others).distinct.size, 6)
  }

  test("coauthor and undirected graph edge IDs reject a reversed pair") {
    intercept[IllegalArgumentException](
      StableIds.coauthorEdgeId(ResearcherB, ResearcherA, Window, PolicyVersion)
    )
    intercept[IllegalArgumentException](
      StableIds.coauthorEdgeId(ResearcherA, ResearcherA, Window, PolicyVersion)
    )
    intercept[IllegalArgumentException](
      StableIds.graphEdgeId(
        EdgeType.Coauthor,
        false,
        ResearcherB,
        ResearcherA,
        PolicyVersion,
        None,
        Nil
      )
    )
    // a directed edge may point from the larger to the smaller ID
    StableIds.graphEdgeId(
      EdgeType.AuthoredBy,
      true,
      ResearcherB,
      ResearcherA,
      PolicyVersion,
      None,
      Nil
    )
  }

  test("graph edge ID hashes the window key after the policy version; none is empty (finding 1)") {
    def gid(w: Option[TimeWindow]) =
      StableIds.graphEdgeId(
        EdgeType.Coauthor,
        false,
        ResearcherA,
        ResearcherB,
        PolicyVersion,
        w,
        List(EvidenceId)
      )
    assertEquals(gid(Some(Window)), graphEdge.edgeId)
    assertEquals(
      gid(Some(Window)),
      Hashing.hashedId(
        "sc-gedge",
        List("COAUTHOR", "U", ResearcherA, ResearcherB, PolicyVersion, "2020-2024", EvidenceId)
      )
    )
    assertEquals(
      gid(None),
      Hashing.hashedId(
        "sc-gedge",
        List("COAUTHOR", "U", ResearcherA, ResearcherB, PolicyVersion, "", EvidenceId)
      )
    )
    assertEquals(
      List(gid(Some(Window)), gid(Some(TimeWindow(2015, 2019))), gid(None)).distinct.size,
      3
    )
  }

  test("evidence ID hashes window key and metric version after the content hash (finding 2)") {
    def eid(w: Option[TimeWindow], m: Option[String]) =
      StableIds.evidenceId(EvidenceType.Publication, EvidenceHash, w, m, List(WorkId))
    assertEquals(
      eid(Some(Window), Some(MetricVersion)),
      Hashing.hashedId(
        "sc-evidence",
        List("PUBLICATION", EvidenceHash, "2020-2024", MetricVersion, WorkId)
      )
    )
    assertEquals(
      eid(None, None),
      Hashing.hashedId("sc-evidence", List("PUBLICATION", EvidenceHash, "", "", WorkId))
    )
    assertEquals(
      List(
        eid(Some(Window), Some(MetricVersion)),
        eid(Some(TimeWindow(2015, 2019)), Some(MetricVersion)),
        eid(Some(Window), Some("metrics-v2")),
        eid(Some(Window), None),
        eid(None, Some(MetricVersion)),
        eid(None, None)
      ).distinct.size,
      6
    )
  }

  test("byte order is unsigned UTF-8 order and differs from String.compareTo") {
    val supplementary =
      new String(Character.toChars(0x1f600)) // UTF-16 D83D DE00, UTF-8 F0 9F 98 80
    val bmpHigh = "" // UTF-8 EE 80 80
    assert(supplementary.compareTo(bmpHigh) < 0, "String.compareTo orders surrogates first")
    assert(ByteOrder.compare(supplementary, bmpHigh) > 0, "UTF-8 unsigned bytes order U+E000 first")
    assert(ByteOrder.compare("a", "b") < 0)
    assert(ByteOrder.compare("a", "ab") < 0)
    assertEquals(ByteOrder.compare("same", "same"), 0)
    // bytes above 0x7F are unsigned: U+00E9 (C3 A9) sorts after "z" (7A)
    assert(ByteOrder.compare("z", "é") < 0)
  }

  test("pair canonicalization: orders, rejects self-pairs, and drops them on request") {
    assertEquals(UndirectedPair.canonical(ResearcherB, ResearcherA), (ResearcherA, ResearcherB))
    assertEquals(UndirectedPair.canonical(ResearcherA, ResearcherB), (ResearcherA, ResearcherB))
    intercept[IllegalArgumentException](UndirectedPair.canonical(ResearcherA, ResearcherA))
    assertEquals(UndirectedPair.canonicalOrDrop(ResearcherA, ResearcherA), None)
    assertEquals(
      UndirectedPair.canonicalOrDrop(ResearcherB, ResearcherA),
      Some((ResearcherA, ResearcherB))
    )
    assert(UndirectedPair.isCanonical(ResearcherA, ResearcherB))
    assert(!UndirectedPair.isCanonical(ResearcherB, ResearcherA))
    assert(!UndirectedPair.isCanonical(ResearcherA, ResearcherA))
  }

  test("DBLP IDs split by kind: homepages are researchers, other keys are works (finding 4)") {
    assert(Ids.isResearcherId("dblp:homepages/s/JSmith"))
    assert(!Ids.isResearcherId("dblp:conf/x/Y20"))
    assert(Ids.isWorkId("dblp:conf/x/Y20"))
    assert(!Ids.isWorkId("dblp:homepages/s/JSmith"))
    assert(Ids.isAnyNodeId("dblp:homepages/s/JSmith"))
    assert(Ids.isAnyNodeId("dblp:conf/x/Y20"))
    intercept[IllegalArgumentException](StableIds.researcherIdFromExternal("dblp", "conf/x/Y20"))
    intercept[IllegalArgumentException](StableIds.workIdFromSource("dblp", "homepages/s/JSmith"))
  }

  test("NFC is applied where IDs are built: composed and decomposed names agree (finding 5)") {
    val composed = "Jos\u00e9 Garc\u00eda"
    val decomposed = "Jose\u0301 Garci\u0301a"
    assertNotEquals(composed, decomposed)
    assertEquals(
      StableIds.researcherIdFromIdentity("er-policy-v1", List("sc-mention:v1:" + composed)),
      StableIds.researcherIdFromIdentity("er-policy-v1", List("sc-mention:v1:" + decomposed))
    )
    assertEquals(
      StableIds.mentionId(SourceType.Dblp, Snapshot, composed, 0),
      StableIds.mentionId(SourceType.Dblp, Snapshot, decomposed, 0)
    )
    assertEquals(
      descriptiveClaimId(composed, Nil),
      descriptiveClaimId(decomposed, Nil)
    )
  }

  test("pair order uses UTF-8 byte order, not UTF-16 order, through UndirectedPair (finding 5)") {
    val supplementary = new String(Character.toChars(0x1f600)) // UTF-16 D83D DE00, UTF-8 F0 ..
    val high = "\uff5e" // UTF-16 FF5E, UTF-8 EF BD 9E
    assert(high.compareTo(supplementary) > 0, "UTF-16 order puts the surrogate first")
    assert(UndirectedPair.isCanonical(high, supplementary))
    assert(!UndirectedPair.isCanonical(supplementary, high))
    assertEquals(UndirectedPair.canonical(supplementary, high), (high, supplementary))
    assertEquals(UndirectedPair.canonicalOrDrop(supplementary, high), Some((high, supplementary)))
    StableIds.coauthorEdgeId(high, supplementary, Window, PolicyVersion)
    intercept[IllegalArgumentException](
      StableIds.coauthorEdgeId(supplementary, high, Window, PolicyVersion)
    )
  }

  test("query plan parameters are encoded as key then value parts (finding 9)") {
    def plan(m: Map[String, String]) =
      StableIds.queryPlanId(QueryOperation.DirectCoauthors, "t", None, m)
    assertNotEquals(plan(Map("a=b" -> "c")), plan(Map("a" -> "b=c")))
    assertEquals(
      plan(Map("b" -> "2", "a" -> "1")),
      plan(Map("a" -> "1", "b" -> "2"))
    )
  }

  test("ORCID normalization: the five agreed inputs (finding 16)") {
    def id(raw: String): Either[String, String] =
      try Right(StableIds.researcherIdFromExternal("orcid", raw))
      catch { case e: IllegalArgumentException => Left(e.getMessage) }
    assertEquals(id("0000-0002-1825-0097"), Right("orcid:0000-0002-1825-0097"))
    assertEquals(id("HTTPS://ORCID.ORG/0000-0002-1825-0097"), Right("orcid:0000-0002-1825-0097"))
    assertEquals(id("http://www.orcid.org/0000-0002-1694-233x"), Right("orcid:0000-0002-1694-233X"))
    assertEquals(
      id("  https://orcid.org/0000-0002-1825-0097 "),
      Right("orcid:0000-0002-1825-0097")
    )
    assert(id("https://orcid.org/0000-0002-1825-009").isLeft)
    assertEquals(
      StableIds.normalizeOrcid("HTTPS://WWW.ORCID.ORG/0000-0002-1694-233x"),
      "0000-0002-1694-233X"
    )
    // ASCII whitespace only: a non-breaking space is not trimmed, so the ID is rejected
    assert(id("\u00a00000-0002-1825-0097").isLeft)
    assert(id("0000-0002-1825-0097\u2003").isLeft)
  }

  test("ORCID prefix matching is ASCII-only case-insensitive (N1)") {
    def rejected(raw: String): Boolean =
      try { StableIds.normalizeOrcid(raw); false }
      catch { case _: IllegalArgumentException => true }
    assert(rejected("http\u017f://orcid.org/0000-0002-1825-0097")) // long s folds to s
    assert(rejected("https://orc\u0131d.org/0000-0002-1825-0097")) // dotless i folds to i
    assert(rejected("https://orc\u0130d.org/0000-0002-1825-0097")) // dotted capital I folds to i
  }

  test("ORCID trim is ASCII whitespace only: a C0 control is not trimmed (N2)") {
    // String.trim would strip U+001C (any char <= U+0020); the ASCII-whitespace rule must not.
    def rejected(raw: String): Boolean =
      try { StableIds.normalizeOrcid(raw); false }
      catch { case _: IllegalArgumentException => true }
    assert(rejected("\u001c0000-0002-1825-0097"))
    assert(rejected("0000-0002-1825-0097\u001c"))
    assert(rejected("\u001chttps://orcid.org/0000-0002-1825-0097"))
    assertEquals(StableIds.normalizeOrcid("\u000b0000-0002-1825-0097\f"), "0000-0002-1825-0097")
  }

  test("list parts are NFC-normalized before sorting and de-duplication (N3)") {
    val composed = "doi:10.1000/\u00e1"
    val decomposed = "doi:10.1000/a\u0301"
    val b = "doi:10.1000/b"
    assertNotEquals(composed, decomposed)
    def ev(subjects: List[String]) =
      StableIds.evidenceId(EvidenceType.Publication, EvidenceHash, None, None, subjects)
    val one = ev(List(b, composed))
    assertEquals(ev(List(b, decomposed)), one)
    assertEquals(ev(List(decomposed, b)), one)
    assertEquals(ev(List(composed, decomposed, b)), one) // duplicates collapse after NFC
    assertEquals(ByteOrder.sortedDistinct(List(b, decomposed, composed)), List(b, composed))
    // the other list-valued IDs
    assertEquals(
      StableIds.bundleId(List(PlanId), List(b, decomposed)),
      StableIds.bundleId(List(PlanId), List(b, composed))
    )
    assertEquals(
      descriptiveClaimId("c", List(b, decomposed)),
      descriptiveClaimId("c", List(b, composed))
    )
    assertEquals(
      StableIds.responseId(List(PlanId), BundleId, "t", None, List(b, decomposed)),
      StableIds.responseId(List(PlanId), BundleId, "t", None, List(b, composed))
    )
    assertEquals(
      StableIds.graphEdgeId(
        EdgeType.Coauthor,
        false,
        ResearcherA,
        ResearcherB,
        PolicyVersion,
        None,
        List(b, decomposed)
      ),
      StableIds.graphEdgeId(
        EdgeType.Coauthor,
        false,
        ResearcherA,
        ResearcherB,
        PolicyVersion,
        None,
        List(b, composed)
      )
    )
    // plan parameter keys and values: map-key sorting happens after NFC
    def plan(m: Map[String, String]) =
      StableIds.queryPlanId(QueryOperation.DirectCoauthors, "t", None, m)
    assertEquals(
      plan(Map("b" -> "1", "a\u0301" -> "2")),
      plan(Map("b" -> "1", "\u00e1" -> "2"))
    )
    assertEquals(plan(Map("k" -> "a\u0301")), plan(Map("k" -> "\u00e1")))
  }
}
