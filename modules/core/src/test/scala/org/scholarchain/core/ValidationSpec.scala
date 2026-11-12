package org.scholarchain.core

import Samples._

class ValidationSpec extends munit.FunSuite {

  private def errs[T](t: T)(implicit v: Validator[T]): List[String] = v.validate(t)

  private def assertRejected[T](t: T, fragment: String)(implicit v: Validator[T]): Unit = {
    val es = v.validate(t)
    assert(
      es.exists(_.contains(fragment)),
      "expected a violation containing '" + fragment + "', got " + es
    )
  }

  private val badProv = prov("conf/x/Y20")

  test("all sample records are valid") {
    assertEquals(
      errs(work) ++ errs(mention) ++ errs(researcher) ++ errs(authorship) ++ errs(team),
      Nil
    )
    assertEquals(
      errs(pair) ++ errs(candidate) ++ errs(decision) ++ errs(edge) ++ errs(metrics),
      Nil
    )
    assertEquals(
      errs(venue) ++ errs(institution) ++ errs(topic) ++ errs(node) ++ errs(graphEdge),
      Nil
    )
    assertEquals(
      errs(evidence) ++ errs(bundle) ++ errs(plan) ++ errs(claim) ++ errs(response) ++ errs(
        manifest
      ),
      Nil
    )
  }

  // ----- missing provenance -------------------------------------------------------------------

  test("rejects JSON with a missing provenance field") {
    val obj = ujson.read(Wire.write(work)).obj
    obj.remove("provenance")
    val result = Wire.read[WorkRecord](ujson.write(obj))
    assert(result.isLeft, result.toString)
  }

  test("rejects blank provenance fields and a malformed provenance run ID") {
    assertRejected(work.copy(provenance = badProv.copy(snapshot = " ")), "provenance.snapshot")
    assertRejected(
      work.copy(provenance = badProv.copy(sourceRecordId = "")),
      "provenance.sourceRecordId"
    )
    assertRejected(
      work.copy(provenance = badProv.copy(policyVersion = "")),
      "provenance.policyVersion"
    )
    assertRejected(work.copy(provenance = badProv.copy(runId = "run-1")), "provenance.runId")
  }

  test("every record type validates its provenance") {
    val bad = badProv.copy(runId = "")
    assertRejected(mention.copy(provenance = bad), "provenance")
    assertRejected(researcher.copy(provenance = bad), "provenance")
    assertRejected(authorship.copy(provenance = bad), "provenance")
    assertRejected(team.copy(provenance = bad), "provenance")
    assertRejected(pair.copy(provenance = bad), "provenance")
    assertRejected(candidate.copy(provenance = bad), "provenance")
    assertRejected(decision.copy(provenance = bad), "provenance")
    assertRejected(edge.copy(provenance = bad), "provenance")
    assertRejected(metrics.copy(provenance = bad), "provenance")
    assertRejected(venue.copy(provenance = bad), "provenance")
    assertRejected(institution.copy(provenance = bad), "provenance")
    assertRejected(topic.copy(provenance = bad), "provenance")
    assertRejected(node.copy(provenance = bad), "provenance")
    assertRejected(graphEdge.copy(provenance = bad), "provenance")
    assertRejected(evidence.copy(provenance = bad), "provenance")
    assertRejected(bundle.copy(provenance = bad), "provenance")
    assertRejected(plan.copy(provenance = bad), "provenance")
    assertRejected(claim.copy(provenance = bad), "provenance")
    assertRejected(response.copy(provenance = bad), "provenance")
    assertRejected(manifest.copy(provenance = bad), "provenance")
  }

  // ----- confidence ----------------------------------------------------------------------------

  test("rejects confidence outside [0, 1]") {
    assertRejected(authorship.copy(matchConfidence = 1.01), "matchConfidence")
    assertRejected(authorship.copy(matchConfidence = -0.01), "matchConfidence")
    assertRejected(authorship.copy(matchConfidence = Double.NaN), "matchConfidence")
    assertRejected(decision.copy(confidence = 1.5), "confidence")
    assertRejected(decision.copy(confidence = -1.0), "confidence")
    assertEquals(errs(authorship.copy(matchConfidence = 0.0)), Nil)
    assertEquals(errs(authorship.copy(matchConfidence = 1.0)), Nil)
  }

  // ----- schema version ------------------------------------------------------------------------

  test("rejects unsupported schema versions on records and provenance") {
    assertRejected(work.copy(schemaVersion = 2), "unsupported schemaVersion")
    assertRejected(work.copy(schemaVersion = 0), "unsupported schemaVersion")
    assertRejected(
      work.copy(provenance = badProv.copy(schemaVersion = 2)),
      "unsupported schemaVersion"
    )
    assertRejected(manifest.copy(schemaVersion = 99), "unsupported schemaVersion")
  }

  test("rejects an unsupported schema version when reading JSON") {
    val obj = ujson.read(Wire.write(work)).obj
    obj("schemaVersion") = ujson.Num(2)
    assert(Wire.read[WorkRecord](ujson.write(obj)).isLeft)
  }

  // ----- stable IDs ----------------------------------------------------------------------------

  test("rejects malformed stable IDs") {
    assertRejected(work.copy(workId = "W123"), "workId")
    assertRejected(work.copy(workId = "doi:10.1000/ABC"), "workId")
    assertRejected(work.copy(workId = "openalex:A123"), "workId")
    assertRejected(work.copy(venueId = Some("venue-1")), "venueId")
    assertRejected(authorship.copy(researcherId = "orcid:0000-0002-1825-0098"), "researcherId")
    assertRejected(authorship.copy(researcherId = "sc-researcher:v1:abc"), "researcherId")
    assertRejected(authorship.copy(researcherId = "sc-researcher:v2:" + "a" * 64), "researcherId")
    assertRejected(authorship.copy(researcherId = "sc-researcher:v1:" + "A" * 64), "researcherId")
    assertRejected(authorship.copy(mentionId = "mention"), "mentionId")
    assertRejected(evidence.copy(evidenceId = "ev-1"), "evidenceId")
    assertRejected(claim.copy(evidenceIds = List("nope")), "evidenceIds")
  }

  test("rejects an edge ID that does not match the formula") {
    assertRejected(edge.copy(edgeId = "sc-edge:v1:" + "0" * 64), "does not match")
    assertRejected(edge.copy(policyVersion = "graph-policy-v2"), "does not match")
    assertRejected(graphEdge.copy(edgeId = "sc-gedge:v1:" + "0" * 64), "does not match")
    assertRejected(manifest.copy(attempt = 2), "does not match")
  }

  // ----- undirected pairs ----------------------------------------------------------------------

  test("rejects a reversed undirected pair") {
    assertRejected(
      pair.copy(researcherA = ResearcherB, researcherB = ResearcherA),
      "must sort before"
    )
    assertRejected(
      edge.copy(researcherA = ResearcherB, researcherB = ResearcherA),
      "must sort before"
    )
    assertRejected(candidate.copy(leftId = MentionHigh, rightId = MentionLow), "must sort before")
    assertRejected(decision.copy(leftId = MentionHigh, rightId = MentionLow), "must sort before")
    assertRejected(graphEdge.copy(source = ResearcherB, target = ResearcherA), "must sort before")
  }

  test("rejects a self-pair") {
    assertRejected(pair.copy(researcherB = ResearcherA), "self-pair")
    assertRejected(edge.copy(researcherB = ResearcherA), "self-pair")
    assertRejected(candidate.copy(rightId = MentionLow), "self-pair")
    assertRejected(graphEdge.copy(target = ResearcherA), "self-pair")
  }

  test("a directed graph edge may run from the larger to the smaller ID") {
    val id =
      StableIds.graphEdgeId(
        EdgeType.AuthoredBy,
        true,
        WorkId,
        ResearcherA,
        PolicyVersion,
        Some(Window),
        Nil
      )
    val directed = graphEdge.copy(
      edgeId = id,
      edgeType = EdgeType.AuthoredBy,
      directed = true,
      source = WorkId,
      target = ResearcherA,
      evidenceIds = Nil
    )
    assertEquals(errs(directed), Nil)
  }

  test("publication team must be sorted and distinct") {
    assertRejected(
      team.copy(researcherIds = List(ResearcherB, ResearcherA)),
      "sorted by byte order"
    )
    assertRejected(
      team.copy(researcherIds = List(ResearcherA, ResearcherA)),
      "sorted by byte order"
    )
  }

  // ----- time windows --------------------------------------------------------------------------

  test("rejects a time window whose start year is after its end year") {
    assertRejected(TimeWindow(2025, 2020), "after end year")
    assertEquals(errs(TimeWindow(2020, 2020)), Nil)
    assertRejected(edge.copy(window = TimeWindow(2025, 2020)), "after end year")
    assertRejected(metrics.copy(window = TimeWindow(2025, 2020)), "after end year")
    assertRejected(bundle.copy(window = TimeWindow(2025, 2020)), "after end year")
    assertRejected(response.copy(window = TimeWindow(2025, 2020)), "after end year")
    assertRejected(plan.copy(window = Some(TimeWindow(2025, 2020))), "after end year")
    assertRejected(graphEdge.copy(window = Some(TimeWindow(2025, 2020))), "after end year")
  }

  // ----- match outcome and decisions -----------------------------------------------------------

  test("MatchOutcome is limited to ACCEPTED, REJECTED, UNRESOLVED and CONFLICT") {
    val obj = ujson.read(Wire.write(decision)).obj
    obj("outcome") = ujson.Str("MAYBE")
    assert(Wire.read[MatchDecision](ujson.write(obj)).isLeft)
    obj("outcome") = ujson.Str("accepted")
    assert(Wire.read[MatchDecision](ujson.write(obj)).isLeft)
    obj("outcome") = ujson.Str("CONFLICT")
    obj("chosenId") = ujson.Null
    assert(Wire.read[MatchDecision](ujson.write(obj)).isRight)
  }

  test("a decision never names an identifier outside its candidates") {
    assertRejected(decision.copy(chosenId = Some(ResearcherA)), "not one of the candidates")
    assertRejected(decision.copy(chosenId = None), "needs a chosenId")
    assertEquals(errs(decision.copy(outcome = MatchOutcome.Unresolved, chosenId = None)), Nil)
  }

  test("a decision other than ACCEPTED must not name a chosenId (P3-1, finding 3)") {
    List(MatchOutcome.Conflict, MatchOutcome.Rejected, MatchOutcome.Unresolved).foreach { o =>
      assertRejected(
        decision.copy(outcome = o, chosenId = Some(MentionLow)),
        "must not have a chosenId"
      )
      assertEquals(errs(decision.copy(outcome = o, chosenId = None)), Nil)
    }
  }

  test("graph edge ID covers the window (P3-1, finding 1)") {
    val other = Some(TimeWindow(2015, 2019))
    assertRejected(graphEdge.copy(window = other), "does not match")
    assertRejected(graphEdge.copy(window = None), "does not match")
    val noWindow = graphEdge.copy(
      window = None,
      edgeId = StableIds.graphEdgeId(
        EdgeType.Coauthor,
        false,
        ResearcherA,
        ResearcherB,
        PolicyVersion,
        None,
        List(EvidenceId)
      )
    )
    assertEquals(errs(noWindow), Nil)
    assertNotEquals(noWindow.edgeId, graphEdge.edgeId)
  }

  test("evidence ID covers the window and the metric version (P3-1, finding 2)") {
    assertRejected(
      evidence.copy(window = Some(TimeWindow(2015, 2019))),
      "evidenceId does not match"
    )
    assertRejected(evidence.copy(window = None), "evidenceId does not match")
    assertRejected(evidence.copy(metricVersion = Some("metrics-v2")), "evidenceId does not match")
    assertRejected(evidence.copy(metricVersion = None), "evidenceId does not match")
  }

  test("an empty metricVersion is invalid; None is the only absent form (N5)") {
    // the ID is recomputed for the empty value, so only the empty-metricVersion rule can reject it
    def withMetric(m: String): EvidenceItem =
      evidence.copy(
        metricVersion = Some(m),
        evidenceId = StableIds.evidenceId(
          evidence.evidenceType,
          evidence.contentHash,
          evidence.window,
          Some(m),
          evidence.subjectIds
        )
      )
    assertEquals(errs(withMetric(MetricVersion)), Nil)
    assertRejected(withMetric(""), "metricVersion must be non-empty")
    assertRejected(withMetric("  "), "metricVersion must be non-empty")
    assertEquals(errs(evidence.copy(metricVersion = None, evidenceId = evidenceIdNoMetric)), Nil)
  }

  private val OtherPlanId: String =
    StableIds.queryPlanId(QueryOperation.CoauthorLookup, "other", None, Map.empty)

  private def evidenceIdNoMetric: String =
    StableIds.evidenceId(
      evidence.evidenceType,
      evidence.contentHash,
      evidence.window,
      None,
      evidence.subjectIds
    )

  test("plan, bundle, claim and response IDs are recomputed from their fields (N4)") {
    assertRejected(
      plan.copy(parameters = Map("researcherId" -> ResearcherB)),
      "planId does not match"
    )
    assertRejected(plan.copy(templateId = "other-template"), "planId does not match")
    assertRejected(plan.copy(window = None), "planId does not match")
    assertRejected(bundle.copy(items = Nil), "bundleId does not match")
    assertRejected(bundle.copy(planId = OtherPlanId), "bundleId does not match")
    assertRejected(claim.copy(text = "A different claim."), "claimId does not match")
    assertRejected(claim.copy(evidenceIds = Nil), "claimId does not match")
    assertRejected(response.copy(claims = Nil), "responseId does not match")
    assertRejected(response.copy(planId = OtherPlanId), "responseId does not match")
    // a field that cannot be an ID part is a violation, not an exception
    assertRejected(claim.copy(text = "bad\u001fclaim"), "claimId cannot be recomputed")
    assertRejected(
      plan.copy(parameters = Map("k" -> "a\u001fb")),
      "planId cannot be recomputed"
    )
  }

  test("DBLP researcher IDs and work IDs are not interchangeable (P3-2, finding 4)") {
    assertRejected(authorship.copy(researcherId = WorkId), "researcherId")
    assertRejected(work.copy(workId = ResearcherA), "workId")
    assertRejected(
      work.copy(externalIds = List(ResearcherA)),
      "externalIds"
    )
    assertRejected(researcher.copy(externalIds = List(WorkId)), "externalIds")
    assertRejected(node.copy(nodeType = NodeType.WorkNode), "nodeId")
  }

  // ----- evidence and answers ------------------------------------------------------------------

  test("evidence content hash must match the text") {
    assertRejected(evidence.copy(text = "tampered"), "does not match the text")
    assertRejected(evidence.copy(contentHash = "md5:abc"), "contentHash")
  }

  test("a bundle must not repeat an evidence ID") {
    assertRejected(bundle.copy(items = List(evidence, evidence)), "duplicates")
  }

  test("a supported claim must cite evidence") {
    assertRejected(claim.copy(evidenceIds = Nil), "at least one evidence ID")
    assertRejected(
      claim.copy(status = VerificationStatus.Weakened, evidenceIds = Nil),
      "at least one evidence ID"
    )
    assertEquals(
      errs(
        claim.copy(
          claimId = StableIds.claimId(ClaimText, Nil),
          status = VerificationStatus.Unsupported,
          evidenceIds = Nil
        )
      ),
      Nil
    )
  }

  test("citations resolve against the evidence bundle") {
    assertEquals(AnswerResponse.citationsResolve(response, bundle), Nil)
    val other =
      StableIds.evidenceId(
        EvidenceType.Metric,
        Hashing.contentHash("x"),
        None,
        None,
        List(ResearcherA)
      )
    val bad = response.copy(claims = List(claim.copy(evidenceIds = List(other))))
    assertEquals(AnswerResponse.citationsResolve(bad, bundle).size, 1)
    assertEquals(
      AnswerResponse
        .citationsResolve(response.copy(bundleId = StableIds.bundleId(PlanId, Nil)), bundle)
        .size,
      1
    )
  }

  test("run manifest validation") {
    assertRejected(manifest.copy(commitSha = "abc"), "commitSha")
    assertRejected(manifest.copy(configHash = "abc"), "configHash")
    assertRejected(manifest.copy(datasetSnapshots = Nil), "datasetSnapshots must not be empty")
    assertRejected(manifest.copy(attempt = 0), "attempt")
    assertRejected(
      manifest.copy(provenance =
        manifest.provenance.copy(runId = StableIds.runId(Commit, ConfigHash, "other", 1, Snapshots))
      ),
      "runId must equal"
    )
  }

  test("answers report window, metric version and run ID") {
    assertRejected(response.copy(metricVersion = ""), "metricVersion")
    assertRejected(
      response.copy(runId = StableIds.runId(Commit, ConfigHash, "other", 1, Snapshots)),
      "runId must equal"
    )
  }

  test("metrics must be finite and non-negative") {
    assertRejected(metrics.copy(pR = -1.0), "pR")
    assertRejected(metrics.copy(wR = Double.PositiveInfinity), "wR")
  }

  test("graph nodes must have an ID of their node type") {
    assertRejected(node.copy(nodeType = NodeType.VenueNode), "nodeId")
  }

  test("None options are omitted or null on the wire and read back as None") {
    val noYear = work.copy(year = None, venueId = None)
    val json = Wire.write(noYear)
    assertEquals(Wire.read[WorkRecord](json), Right(noYear))
  }
}
