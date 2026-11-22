package org.scholarchain.core

import Samples._

/** Phase 9, wave 0: the runtime contracts (operations, verdicts, typed claims, several plans and
  * windows per answer, abstentions, truncation) and the runtime configuration.
  */
class Phase9Spec extends munit.FunSuite {

  private def errs[T](t: T)(implicit v: Validator[T]): List[String] = v.validate(t)

  private def assertRejected[T](t: T, fragment: String)(implicit v: Validator[T]): Unit = {
    val es = v.validate(t)
    assert(
      es.exists(_.contains(fragment)),
      "expected a violation containing '" + fragment + "', got " + es
    )
  }

  private val W = Some(Window)

  // ----- K1, K2, K3 ----------------------------------------------------------------------------

  test("K1: QueryOperation is exactly the spec's eleven operations") {
    assertEquals(QueryOperation.values.size, 11)
    assertEquals(QueryOperation.fromWire("COAUTHOR_LOOKUP"), None)
    assertEquals(
      QueryOperation.fromWire("TEMPORAL_COMPARISON"),
      Some(QueryOperation.TemporalComparison)
    )
  }

  test("K2: the verdicts are the spec's four, ordered from strongest to weakest") {
    assertEquals(
      VerificationStatus.values.sortBy(-_.strength).map(_.wire),
      List("VERIFIED", "PARTIALLY_SUPPORTED", "UNSUPPORTED", "CONFLICTING")
    )
    assertEquals(VerificationStatus.fromWire("SUPPORTED"), None)
    assertEquals(VerificationStatus.fromWire("REMOVED"), None)
    assertEquals(VerificationStatus.weakest(Nil), None)
    assertEquals(
      VerificationStatus.weakest(
        List(
          VerificationStatus.Verified,
          VerificationStatus.Conflicting,
          VerificationStatus.Unsupported
        )
      ),
      Some(VerificationStatus.Conflicting)
    )
    assertEquals(
      VerificationStatus.weakest(
        List(VerificationStatus.Verified, VerificationStatus.PartiallySupported)
      ),
      Some(VerificationStatus.PartiallySupported)
    )
  }

  test("K3: IDENTITY and SEMANTIC evidence types exist and PROFILE is kept") {
    assertEquals(EvidenceType.fromWire("IDENTITY"), Some(EvidenceType.Identity))
    assertEquals(EvidenceType.fromWire("SEMANTIC"), Some(EvidenceType.Semantic))
    assertEquals(EvidenceType.fromWire("PROFILE"), Some(EvidenceType.Profile))
  }

  // ----- D2: typed claims ----------------------------------------------------------------------

  test("D2: each claim type needs its typed fields") {
    def rejectedBare(t: ClaimType, fragment: String): Unit =
      assertRejected(claimOf("c", t), fragment)
    rejectedBare(ClaimType.IdentityClaim, "needs subjectIds")
    rejectedBare(ClaimType.MetricClaim, "needs subjectIds")
    rejectedBare(ClaimType.MetricClaim, "needs metricName")
    rejectedBare(ClaimType.MetricClaim, "needs value")
    rejectedBare(ClaimType.BridgeClaim, "needs metricName")
    rejectedBare(ClaimType.TeamSizeClaim, "needs window")
    rejectedBare(ClaimType.TeamSizeClaim, "needs value")
    rejectedBare(ClaimType.PathHopClaim, "needs hopFrom")
    rejectedBare(ClaimType.PathHopClaim, "needs hopTo")
    rejectedBare(ClaimType.CommunityClaim, "needs metricName")
    rejectedBare(ClaimType.PublicationClaim, "needs workId")
    rejectedBare(ClaimType.WindowClaim, "needs window")
    assertEquals(errs(claimOf("c", ClaimType.DescriptiveClaim)), Nil)
    assertEquals(errs(claimOf("c", ClaimType.WindowClaim, window = W)), Nil)
    assertEquals(
      errs(claimOf("c", ClaimType.IdentityClaim, subjectIds = List(ResearcherA))),
      Nil
    )
    assertEquals(
      errs(
        claimOf(
          "c",
          ClaimType.TeamSizeClaim,
          subjectIds = List(ResearcherA),
          window = W,
          value = Some("7")
        )
      ),
      Nil
    )
    assertEquals(
      errs(
        claimOf(
          "c",
          ClaimType.CommunityClaim,
          subjectIds = List(ResearcherA, ResearcherB),
          metricName = Some("communityId"),
          window = W
        )
      ),
      Nil
    )
  }

  test("D2: a path hop needs two different researcher IDs") {
    assertEquals(
      errs(
        claimOf(
          "hop",
          ClaimType.PathHopClaim,
          hopFrom = Some(ResearcherA),
          hopTo = Some(ResearcherB)
        )
      ),
      Nil
    )
    assertRejected(
      claimOf(
        "hop",
        ClaimType.PathHopClaim,
        hopFrom = Some(ResearcherA),
        hopTo = Some(ResearcherA)
      ),
      "must differ"
    )
    assertRejected(
      claimOf("hop", ClaimType.PathHopClaim, hopFrom = Some(WorkId), hopTo = Some(ResearcherB)),
      "hopFrom"
    )
  }

  test("D2: typed fields that are present must be well formed") {
    assertRejected(
      claimOf("c", ClaimType.DescriptiveClaim, subjectIds = List("not-an-id")),
      "subjectIds"
    )
    assertRejected(claimOf("c", ClaimType.DescriptiveClaim, workId = Some(ResearcherA)), "workId")
    assertRejected(
      claimOf("c", ClaimType.DescriptiveClaim, window = Some(TimeWindow(2025, 2020))),
      "after end year"
    )
    assertRejected(claimOf("c", ClaimType.DescriptiveClaim, metricName = Some(" ")), "metricName")
    List("1e3", "NaN", "0x10", "", "1,5", "+3", " 4", "1.").foreach { v =>
      assertRejected(
        claimOf("c", ClaimType.DescriptiveClaim, value = Some(v)),
        "plain decimal"
      )
    }
  }

  test("D2: the claim ID covers the typed fields") {
    val base = claimOf(
      "J. Smith has 12 coauthors.",
      ClaimType.MetricClaim,
      subjectIds = List(ResearcherA),
      metricName = Some("C_r"),
      window = W,
      value = Some("12")
    )
    assertEquals(errs(base), Nil)
    assertRejected(base.copy(value = Some("13")), "claimId does not match")
    assertRejected(base.copy(metricName = Some("P_r")), "claimId does not match")
    assertRejected(base.copy(window = Some(TimeWindow(2023, 2023))), "claimId does not match")
    assertRejected(base.copy(subjectIds = List(ResearcherB)), "claimId does not match")
    assertRejected(base.copy(claimType = ClaimType.BridgeClaim), "claimId does not match")
    assertRejected(base.copy(hopFrom = Some(ResearcherA)), "claimId does not match")
    assertRejected(base.copy(workId = Some(WorkId)), "claimId does not match")
  }

  test("D2: claim values compare exactly for integers and doubles") {
    assert(ClaimValues.equalExact("12", "12"))
    assert(ClaimValues.equalExact("12", "12.0"))
    assert(!ClaimValues.equalExact("12", "13"))
    assert(!ClaimValues.equalExact("12", "oops"))
    val d = 2.0 / 3.0
    val text = ClaimValues.fromDouble(d)
    assert(ClaimValues.isValid(text), text)
    assertEquals(java.lang.Double.parseDouble(text), d)
    assert(ClaimValues.equalExact(text, ClaimValues.fromDouble(d)))
    assert(!ClaimValues.equalExact("0.6667", text))
    assertEquals(ClaimValues.fromDouble(1.0e-7), "0.00000010")
    assertEquals(ClaimValues.fromLong(-4L), "-4")
    intercept[IllegalArgumentException](ClaimValues.fromDouble(Double.NaN))
    intercept[IllegalArgumentException](ClaimValues.fromDouble(Double.PositiveInfinity))
  }

  test("D2: claim values compare at the record's stated precision") {
    assert(ClaimValues.equalAtPrecision("0.6666666666666666", "0.6667", 4))
    assert(ClaimValues.equalAtPrecision("0.6667", "0.6666666666666666", 4))
    assert(!ClaimValues.equalAtPrecision("0.6668", "0.6667", 4))
    assert(ClaimValues.equalAtPrecision("12", "12.0000", 4))
    assert(!ClaimValues.equalAtPrecision("0.6667", "0.6667", -1))
  }

  // ----- D1, D3: plans, windows, answer text, abstention ---------------------------------------

  private val PlanB: String =
    StableIds.queryPlanId(QueryOperation.TemporalComparison, "temporal-v1", None, Map.empty)

  test("D1: the bundle and response IDs cover the ordered plan list") {
    assertNotEquals(
      StableIds.bundleId(List(PlanId, PlanB), Nil),
      StableIds.bundleId(List(PlanB, PlanId), Nil)
    )
    assertNotEquals(
      StableIds.bundleId(List(PlanId), Nil),
      StableIds.bundleId(List(PlanId, PlanB), Nil)
    )
    assertNotEquals(StableIds.bundleId(Nil, Nil), StableIds.bundleId(List(PlanId), Nil))
    assertNotEquals(
      StableIds.responseId(List(PlanId, PlanB), BundleId, "t", None, Nil),
      StableIds.responseId(List(PlanB, PlanId), BundleId, "t", None, Nil)
    )
  }

  test("D1: a bundle and a response carry several plans and two windows") {
    val windows = List(TimeWindow(2023, 2023), TimeWindow(2024, 2024))
    val plans = List(PlanId, PlanB)
    val b = bundle.copy(
      planIds = plans,
      windows = windows,
      bundleId = StableIds.bundleId(plans, List(EvidenceId))
    )
    assertEquals(errs(b), Nil)
    assertEquals(Wire.read[EvidenceBundle](Wire.write(b)), Right(b))
    val r = responseOf(plans, b.bundleId, windows, AnswerText, List(claim), None)
    assertEquals(errs(r), Nil)
    assertEquals(Wire.read[AnswerResponse](Wire.write(r)), Right(r))
    assertRejected(b.copy(planIds = List(PlanId, PlanId)), "planIds must not contain duplicates")
    assertRejected(b.copy(planIds = List("plan-1", PlanB)), "planIds")
    assertRejected(r.copy(planIds = List(PlanB, PlanId)), "responseId does not match")
  }

  test("H14: answerStatus is the weakest status over the kept claims, absent when none is kept") {
    val Msg = "answerStatus must be the weakest status over the kept claims"
    def removed(text: String, status: VerificationStatus): AnswerClaim =
      claimOf(text, ClaimType.DescriptiveClaim, evidenceIds = Nil, status = status)
    def of(claims: List[AnswerClaim]): AnswerResponse =
      responseOf(List(PlanId), BundleId, List(Window), AnswerText, claims, None)
    // a VERIFIED kept claim and an UNSUPPORTED removed claim: VERIFIED
    val mixed = of(List(claim, removed("u", VerificationStatus.Unsupported)))
    assertEquals(mixed.answerStatus, Some(VerificationStatus.Verified))
    assertEquals(errs(mixed), Nil)
    assertRejected(mixed.copy(answerStatus = Some(VerificationStatus.Unsupported)), Msg)
    // the same with a CONFLICTING removed claim
    val conflict = of(List(claim, removed("c", VerificationStatus.Conflicting)))
    assertEquals(conflict.answerStatus, Some(VerificationStatus.Verified))
    assertEquals(errs(conflict), Nil)
    // all claims removed: absent
    val none = of(List(removed("u", VerificationStatus.Unsupported)))
    assertEquals(none.answerStatus, None)
    assertEquals(errs(none), Nil)
    assertRejected(none.copy(answerStatus = Some(VerificationStatus.Unsupported)), Msg)
    // kept VERIFIED plus kept PARTIALLY_SUPPORTED: PARTIALLY_SUPPORTED
    val partial =
      claimOf("p", ClaimType.DescriptiveClaim, status = VerificationStatus.PartiallySupported)
    val kept = of(List(claim, partial))
    assertEquals(kept.answerStatus, Some(VerificationStatus.PartiallySupported))
    assertEquals(errs(kept), Nil)
    assertRejected(kept.copy(answerStatus = Some(VerificationStatus.Verified)), Msg)
    assertRejected(response.copy(answerStatus = None), Msg)
    assertRejected(
      abstainingResponse.copy(answerStatus = Some(VerificationStatus.Verified)),
      Msg
    )
    assertEquals(VerificationStatus.isKept(VerificationStatus.Verified), true)
    assertEquals(VerificationStatus.isKept(VerificationStatus.PartiallySupported), true)
    assertEquals(VerificationStatus.isKept(VerificationStatus.Unsupported), false)
    assertEquals(VerificationStatus.isKept(VerificationStatus.Conflicting), false)
  }

  test("D3: an answer that does not abstain needs a plan, a window and a claim") {
    def noAbstention(
        planIds: List[String],
        windows: List[TimeWindow],
        claims: List[AnswerClaim]
    ): AnswerResponse = responseOf(planIds, BundleId, windows, AnswerText, claims, None)
    assertRejected(noAbstention(Nil, List(Window), List(claim)), "at least one plan")
    assertRejected(noAbstention(List(PlanId), Nil, List(claim)), "at least one window")
    assertRejected(noAbstention(List(PlanId), List(Window), Nil), "at least one claim")
    assertRejected(response.copy(answerText = " "), "answerText")
  }

  test("D3: an abstaining answer with no plan and an empty bundle is representable") {
    val emptyBundle = EvidenceBundle(
      V,
      EmptyBundleId,
      Nil,
      Nil,
      MetricVersion,
      RunId,
      Nil,
      None,
      prov("query")
    )
    assertEquals(errs(emptyBundle), Nil)
    assertEquals(Wire.read[EvidenceBundle](Wire.write(emptyBundle)), Right(emptyBundle))
    assertEquals(errs(abstainingResponse), Nil)
    assertEquals(
      Wire.read[AnswerResponse](Wire.write(abstainingResponse)),
      Right(abstainingResponse)
    )
    AbstentionReason.values.foreach { reason =>
      val a = Abstention(V, reason, "no answer: " + reason.wire, Nil, prov("query"))
      val r = responseOf(Nil, EmptyBundleId, Nil, a.message, Nil, Some(a))
      val expected =
        if (reason == AbstentionReason.AmbiguousResearcher) "at least two candidates" else ""
      if (expected.isEmpty) assertEquals(errs(r), Nil) else assertRejected(r, expected)
    }
  }

  test("D3: abstentions with different reasons get different response IDs") {
    def abstain(reason: AbstentionReason): AnswerResponse = {
      val a = Abstention(V, reason, "same message", Nil, prov("query"))
      responseOf(Nil, EmptyBundleId, Nil, "same message", Nil, Some(a))
    }
    assertNotEquals(
      abstain(AbstentionReason.NoValidPlan).responseId,
      abstain(AbstentionReason.ModelFailure).responseId
    )
    assertRejected(
      abstain(AbstentionReason.NoValidPlan)
        .copy(abstention = abstain(AbstentionReason.ModelFailure).abstention),
      "responseId does not match"
    )
  }

  test("D3: an ambiguous abstention lists at least two distinct candidates") {
    assertEquals(errs(abstention), Nil)
    assertRejected(abstention.copy(candidates = candidates.take(1)), "at least two candidates")
    assertRejected(abstention.copy(candidates = Nil), "at least two candidates")
    assertRejected(
      abstention.copy(candidates = List(candidates.head, candidates.head)),
      "candidates.researcherId must not contain duplicates"
    )
    assertRejected(abstention.copy(message = " "), "message")
    assertRejected(
      Abstention(V, AbstentionReason.ResearcherNotFound, "none", candidates, prov("query")),
      "must list no candidates"
    )
  }

  test("D3: a researcher candidate carries the Q4 fields and validates them") {
    val c = candidates.head
    assertEquals(c.dblpKey, Some("dblp:homepages/s/JSmith"))
    assertEquals(c.orcid, None)
    assertEquals(candidates(1).orcid, Some("orcid:0000-0002-1825-0097"))
    assertEquals(errs(c.copy(orcid = Some("orcid:0000-0002-1825-0097"))), Nil)
    assertEquals(c.confidence, None)
    assertEquals(errs(c.copy(confidence = Some(0.75))), Nil)
    assertRejected(c.copy(confidence = Some(1.5)), "confidence")
    assertRejected(c.copy(confidence = Some(Double.NaN)), "confidence")
    assertRejected(c.copy(dblpKey = Some(WorkId)), "dblpKey")
    assertRejected(c.copy(orcid = Some("orcid:0000-0002-1825-0098")), "orcid")
    assertRejected(c.copy(publicationCount = -1), "publicationCount")
    assertRejected(c.copy(clusterSize = Some(0)), "clusterSize")
    assertRejected(c.copy(researcherId = "x"), "researcherId")
    assertRejected(c.copy(displayName = ""), "displayName")
    assertRejected(c.copy(window = TimeWindow(2025, 2020)), "after end year")
    assertRejected(
      c.copy(topCoauthors = List(CoauthorContext("x", "n", 1))),
      "topCoauthors"
    )
    assertRejected(
      c.copy(topCoauthors = List(CoauthorContext(ResearcherB, "n", -1))),
      "sharedWorkCount"
    )
    assertEquals(
      errs(c.copy(dblpKey = None, orcid = None, matchPath = None, clusterSize = None)),
      Nil
    )
  }

  test("D3: a truncation note says what was dropped and why") {
    assertEquals(errs(truncation), Nil)
    assertEquals(
      errs(
        TruncationNote(
          List(TruncationReason.MaxContextChars, TruncationReason.MaxEvidenceItems),
          Map("PATH" -> 1)
        )
      ),
      Nil
    )
    assertRejected(truncation.copy(reasons = Nil), "reasons must not be empty")
    assertRejected(
      truncation.copy(reasons =
        List(TruncationReason.MaxContextChars, TruncationReason.MaxContextChars)
      ),
      "must not contain duplicates"
    )
    assertRejected(truncation.copy(droppedByType = Map.empty), "droppedByType must not be empty")
    assertRejected(truncation.copy(droppedByType = Map("NOPE" -> 1)), "unknown evidence type")
    assertRejected(truncation.copy(droppedByType = Map("PATH" -> 0)), "must be >= 1")
    assertRejected(
      bundle.copy(truncation = Some(truncation.copy(reasons = Nil))),
      "reasons must not be empty"
    )
    assertEquals(errs(bundle.copy(truncation = None)), Nil)
  }

  // ----- configuration -------------------------------------------------------------------------

  private val baseEnv: Map[String, String] = Map(
    "SCHOLARCHAIN_AWS_REGION" -> "test-region-1",
    "SCHOLARCHAIN_BUCKET_RAW" -> "test-raw-bucket",
    "SCHOLARCHAIN_BUCKET_CURATED" -> "test-data-bucket",
    "SCHOLARCHAIN_BUCKET_GRAPH" -> "test-graph-bucket",
    "SCHOLARCHAIN_BUCKET_RAG" -> "test-rag-bucket",
    "SCHOLARCHAIN_BUCKET_ARTIFACTS" -> "test-artifacts-bucket",
    "SCHOLARCHAIN_BUCKET_LOGS" -> "test-logs-bucket",
    "SCHOLARCHAIN_BUCKET_REPORTS" -> "test-reports-bucket",
    "SCHOLARCHAIN_VECTOR_BUCKET" -> "test-vector-bucket",
    "SCHOLARCHAIN_TABLE_PREFIX" -> "test-prefix",
    "SCHOLARCHAIN_NEPTUNE_ENDPOINT" -> "neptune.test.invalid",
    "SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN" -> "arn:aws:iam::000000000000:role/test-load-role",
    "SCHOLARCHAIN_ANTHROPIC_SECRET_ID" -> "test/anthropic-secret-id",
    "SCHOLARCHAIN_VOYAGE_SECRET_ID" -> "test/voyage-secret-id"
  )

  private def loaded(env: Map[String, String]): ScholarChainConfig =
    ConfigLoader.load(env) match {
      case Right(c) => c
      case Left(es) => fail("expected a valid configuration, got " + es)
    }

  private def bad(k: String, v: String, key: String): Unit =
    ConfigLoader.load(baseEnv + (k -> v)) match {
      case Left(es) => assert(es.exists(_.contains(key)), k + "=" + v + " -> " + es)
      case Right(_) => fail(k + "=" + v + " must be rejected")
    }

  test("K5: the runtime defaults load with no model ID in the environment") {
    val c = loaded(baseEnv)
    assertEquals(c.llm.synthesisModelId, "claude-haiku-5-5")
    assertEquals(c.llm.plannerEffort, "low")
    assertEquals(c.llm.synthesisEffort, "medium")
    assertEquals(c.llm.maxStructuredRetries, 1)
    // H9 defect 1: adaptive thinking counts against max_tokens, so 2048 / 20000 were too low
    assertEquals(c.llm.maxTokensPerQuery, 50000)
    assertEquals(c.llm.runtimeMaxOutputTokens, 8192)
    // entity resolution's key is left alone
    assertEquals(c.llm.maxOutputTokens, 1024)
    assertEquals(c.llm.adjudicationModel, "claude-haiku-5-5")
    assertEquals(
      c.rag.limits,
      RagLimitsConfig(
        maxCandidates = 5,
        maxResults = 50,
        graphTimeoutMs = 10000,
        maxEvidenceItems = 60,
        maxContextChars = 24000,
        maxOperations = 4
      )
    )
    assertEquals(c.rag.ranking.bridgeMetric, "externalCommunitiesTouched")
    assertEquals(c.rag.semanticContext.maxChars, 12000)
  }

  test("K5: the synthesis model ID keeps its environment override") {
    val c = loaded(baseEnv + ("SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID" -> "test-synthesis-model"))
    assertEquals(c.llm.synthesisModelId, "test-synthesis-model")
    bad("SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID", " ", "llm.synthesisModelId")
  }

  test("every new runtime key has an environment override") {
    val c = loaded(
      baseEnv ++ Map(
        "SCHOLARCHAIN_LLM_PLANNER_EFFORT" -> "high",
        "SCHOLARCHAIN_LLM_SYNTHESIS_EFFORT" -> "low",
        "SCHOLARCHAIN_LLM_MAX_STRUCTURED_RETRIES" -> "0",
        "SCHOLARCHAIN_LLM_MAX_TOKENS_PER_QUERY" -> "9000",
        "SCHOLARCHAIN_LLM_RUNTIME_MAX_OUTPUT_TOKENS" -> "512",
        "SCHOLARCHAIN_RAG_LIMITS_MAX_CANDIDATES" -> "3",
        "SCHOLARCHAIN_RAG_LIMITS_MAX_RESULTS" -> "7",
        "SCHOLARCHAIN_RAG_LIMITS_GRAPH_TIMEOUT_MS" -> "250",
        "SCHOLARCHAIN_RAG_LIMITS_MAX_EVIDENCE_ITEMS" -> "11",
        "SCHOLARCHAIN_RAG_LIMITS_MAX_CONTEXT_CHARS" -> "999",
        "SCHOLARCHAIN_RAG_LIMITS_MAX_OPERATIONS" -> "2",
        "SCHOLARCHAIN_RAG_RANKING_BRIDGE_METRIC" -> "participationCoefficient"
      )
    )
    assertEquals(c.llm.plannerEffort, "high")
    assertEquals(c.llm.synthesisEffort, "low")
    assertEquals(c.llm.maxStructuredRetries, 0)
    assertEquals(c.llm.maxTokensPerQuery, 9000)
    assertEquals(c.llm.runtimeMaxOutputTokens, 512)
    assertEquals(c.rag.limits, RagLimitsConfig(3, 7, 250, 11, 999, 2))
    assertEquals(c.rag.ranking.bridgeMetric, "participationCoefficient")
  }

  test("the runtime efforts are among low, medium and high") {
    LlmConfig.AllowedEfforts.foreach { e =>
      assertEquals(loaded(baseEnv + ("SCHOLARCHAIN_LLM_PLANNER_EFFORT" -> e)).llm.plannerEffort, e)
      assertEquals(
        loaded(baseEnv + ("SCHOLARCHAIN_LLM_SYNTHESIS_EFFORT" -> e)).llm.synthesisEffort,
        e
      )
    }
    bad("SCHOLARCHAIN_LLM_PLANNER_EFFORT", "max", "llm.plannerEffort")
    bad("SCHOLARCHAIN_LLM_SYNTHESIS_EFFORT", "", "llm.synthesisEffort")
    bad("SCHOLARCHAIN_LLM_SYNTHESIS_EFFORT", "Medium", "llm.synthesisEffort")
  }

  test("maxStructuredRetries may be 0 (no retry) but not negative") {
    assertEquals(
      loaded(baseEnv + ("SCHOLARCHAIN_LLM_MAX_STRUCTURED_RETRIES" -> "0")).llm.maxStructuredRetries,
      0
    )
    bad("SCHOLARCHAIN_LLM_MAX_STRUCTURED_RETRIES", "-1", "llm.maxStructuredRetries")
  }

  test("the runtime token and limit keys are positive") {
    bad("SCHOLARCHAIN_LLM_MAX_TOKENS_PER_QUERY", "0", "llm.maxTokensPerQuery")
    bad("SCHOLARCHAIN_LLM_RUNTIME_MAX_OUTPUT_TOKENS", "0", "llm.runtimeMaxOutputTokens")
    bad("SCHOLARCHAIN_LLM_RUNTIME_MAX_OUTPUT_TOKENS", "-3", "llm.runtimeMaxOutputTokens")
    List(
      "SCHOLARCHAIN_RAG_LIMITS_MAX_CANDIDATES" -> "rag.limits.maxCandidates",
      "SCHOLARCHAIN_RAG_LIMITS_MAX_RESULTS" -> "rag.limits.maxResults",
      "SCHOLARCHAIN_RAG_LIMITS_GRAPH_TIMEOUT_MS" -> "rag.limits.graphTimeoutMs",
      "SCHOLARCHAIN_RAG_LIMITS_MAX_EVIDENCE_ITEMS" -> "rag.limits.maxEvidenceItems",
      "SCHOLARCHAIN_RAG_LIMITS_MAX_CONTEXT_CHARS" -> "rag.limits.maxContextChars",
      "SCHOLARCHAIN_RAG_LIMITS_MAX_OPERATIONS" -> "rag.limits.maxOperations"
    ).foreach { case (variable, key) =>
      bad(variable, "0", key)
      bad(variable, "-1", key)
    }
  }

  test("D6: the bridge metric is one of the three Phase 6 measures") {
    assertEquals(
      RagRankingConfig.AllowedBridgeMetrics,
      List("crossCommunityDegree", "externalCommunitiesTouched", "participationCoefficient")
    )
    RagRankingConfig.AllowedBridgeMetrics.foreach { m =>
      assertEquals(
        loaded(baseEnv + ("SCHOLARCHAIN_RAG_RANKING_BRIDGE_METRIC" -> m)).rag.ranking.bridgeMetric,
        m
      )
    }
    bad("SCHOLARCHAIN_RAG_RANKING_BRIDGE_METRIC", "degree", "rag.ranking.bridgeMetric")
    bad("SCHOLARCHAIN_RAG_RANKING_BRIDGE_METRIC", "", "rag.ranking.bridgeMetric")
  }

  // ----- H3 (D21): rag.runtime ---------------------------------------------------------------

  test("H3: the runtime options default to 2000, 86400 and true") {
    assertEquals(loaded(baseEnv).rag.runtime, RagRuntimeConfig(2000, 86400L, true))
  }

  test("H3: every rag.runtime key has an environment override") {
    val c = loaded(
      baseEnv ++ Map(
        "SCHOLARCHAIN_RAG_RUNTIME_MAX_QUESTION_CHARS" -> "500",
        "SCHOLARCHAIN_RAG_RUNTIME_SESSION_TTL_SECONDS" -> "60",
        "SCHOLARCHAIN_RAG_RUNTIME_RESTRICT_SEMANTIC_TO_RUN" -> "false"
      )
    )
    assertEquals(c.rag.runtime, RagRuntimeConfig(500, 60L, false))
    assertEquals(
      loaded(
        baseEnv + ("SCHOLARCHAIN_RAG_RUNTIME_RESTRICT_SEMANTIC_TO_RUN" -> "true")
      ).rag.runtime.restrictSemanticToRun,
      true
    )
  }

  test("H3: the runtime integers are positive and the boolean is strictly true or false") {
    List(
      "SCHOLARCHAIN_RAG_RUNTIME_MAX_QUESTION_CHARS" -> "rag.runtime.maxQuestionChars",
      "SCHOLARCHAIN_RAG_RUNTIME_SESSION_TTL_SECONDS" -> "rag.runtime.sessionTtlSeconds"
    ).foreach { case (variable, key) =>
      bad(variable, "0", key)
      bad(variable, "-1", key)
      bad(variable, "abc", key)
    }
    List("yes", "on", "1", "", "TRUE-ish", "no").foreach { v =>
      bad(
        "SCHOLARCHAIN_RAG_RUNTIME_RESTRICT_SEMANTIC_TO_RUN",
        v,
        "rag.runtime.restrictSemanticToRun"
      )
    }
  }

  // ----- K6 ------------------------------------------------------------------------------------

  test("K6: Hashing.normalizeKey is the name key (NFC, trim, collapse whitespace, lower-case)") {
    assertEquals(Hashing.normalizeKey("  Wei   WANG\t"), "wei wang")
    assertEquals(Hashing.normalizeKey("José García"), Hashing.normalizeKey("José García"))
    assertEquals(Hashing.normalizeKey("Wei Wang 0003"), "wei wang 0003")
  }
}
