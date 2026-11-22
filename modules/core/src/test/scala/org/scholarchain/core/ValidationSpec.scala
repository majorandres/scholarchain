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
    assertEquals(
      errs(metricClaim) ++ errs(candidates.head) ++ errs(abstention) ++ errs(abstainingResponse),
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
    assertRejected(abstention.copy(provenance = bad), "provenance")
    assertRejected(candidates.head.copy(provenance = bad), "provenance")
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

  test("pair positions travel with their endpoints when canonically ordered") {
    val swapped = UndirectedPair.canonicalWithPositions(ResearcherB, 3, ResearcherA, 1)
    assertEquals(swapped, Some(((ResearcherA, 1), (ResearcherB, 3))))
    assertEquals(
      UndirectedPair.canonicalWithPositions(ResearcherA, 1, ResearcherB, 3),
      swapped
    )
    assertEquals(UndirectedPair.canonicalWithPositions(ResearcherA, 0, ResearcherA, 1), None)
    val p = swapped.get
    val rec = pair.copy(
      researcherA = p._1._1,
      positionA = p._1._2,
      researcherB = p._2._1,
      positionB = p._2._2
    )
    assertEquals(errs(rec), Nil)
    val back = Wire.read[CoauthorPairCandidate](Wire.write(rec))
    assertEquals(back.map(_.positionA), Right(1))
    assertEquals(back.map(_.positionB), Right(3))
  }

  test("rejects negative or equal pair positions") {
    assertRejected(pair.copy(positionA = -1), "positionA must be >= 0")
    assertRejected(pair.copy(positionB = -1), "positionB must be >= 0")
    assertRejected(pair.copy(positionA = 2, positionB = 2), "must differ")
  }

  test("accepts a mention-mention pair and rejects a mixed mention-researcher pair") {
    assertEquals(errs(pair.copy(researcherA = MentionLow, researcherB = MentionHigh)), Nil)
    val mixed = pair.copy(researcherA = MentionLow, researcherB = ResearcherB)
    assertRejected(mixed, "both be mention IDs or both be researcher IDs")
    assertRejected(
      pair.copy(researcherA = ResearcherA, researcherB = MentionHigh),
      "both be mention IDs or both be researcher IDs"
    )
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
    assertRejected(bundle.copy(windows = List(TimeWindow(2025, 2020))), "after end year")
    assertRejected(response.copy(windows = List(TimeWindow(2025, 2020))), "after end year")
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
    StableIds.queryPlanId(QueryOperation.DirectCoauthors, "other", None, Map.empty)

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
    assertRejected(bundle.copy(planIds = List(OtherPlanId)), "bundleId does not match")
    assertRejected(
      bundle.copy(planIds = List(PlanId, OtherPlanId)),
      "bundleId does not match"
    )
    assertRejected(claim.copy(text = "A different claim."), "claimId does not match")
    assertRejected(claim.copy(evidenceIds = Nil), "claimId does not match")
    assertRejected(response.copy(claims = Nil), "responseId does not match")
    assertRejected(response.copy(planIds = List(OtherPlanId)), "responseId does not match")
    // a field that cannot be an ID part is a violation, not an exception
    assertRejected(claim.copy(text = "bad\u001fclaim"), "claimId cannot be recomputed")
    assertRejected(
      plan.copy(parameters = Map("k" -> "a\u001fb")),
      "planId cannot be recomputed"
    )
  }

  // F1 (P3-20): a field containing the hashing separator U+001F is a violation, never an exception

  test("CoauthorEdge reports a U+001F field as a validation problem (F1)") {
    val bad = edge.copy(policyVersion = "graph\u001fpolicy")
    assertRejected(bad, "edgeId cannot be recomputed")
    assert(Wire.read[CoauthorEdge](Wire.write(bad)).isLeft)
  }

  test("GraphEdge reports a U+001F field as a validation problem (F1)") {
    assertRejected(
      graphEdge.copy(policyVersion = "graph\u001fpolicy"),
      "edgeId cannot be recomputed"
    )
  }

  test("EvidenceItem reports a U+001F field as a validation problem (F1)") {
    assertRejected(
      evidence.copy(metricVersion = Some("metrics\u001fv1")),
      "evidenceId cannot be recomputed"
    )
  }

  test("RunManifest reports a U+001F field as a validation problem (F1)") {
    assertRejected(manifest.copy(stage = "hadoop\u001fparse"), "runId cannot be recomputed")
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
      claim.copy(status = VerificationStatus.PartiallySupported, evidenceIds = Nil),
      "at least one evidence ID"
    )
    // UNSUPPORTED and CONFLICTING claims may cite nothing
    List(VerificationStatus.Unsupported, VerificationStatus.Conflicting).foreach { s =>
      assertEquals(
        errs(claimOf(ClaimText, ClaimType.DescriptiveClaim, evidenceIds = Nil, status = s)),
        Nil
      )
    }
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
        .citationsResolve(response.copy(bundleId = StableIds.bundleId(List(PlanId), Nil)), bundle)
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

  // ----- repair-01: hand-off records ------------------------------------------------------------

  test("hand-off sample records are valid and validate their provenance (repair-01)") {
    assertEquals(
      errs(mentionTeam) ++ errs(authorPaper) ++ errs(indexEntry) ++ errs(exactMatch) ++
        errs(exactConflict) ++ errs(oversizeMember) ++ errs(details) ++ errs(workTopic) ++
        errs(affiliation) ++ errs(researcherAffiliation) ++ errs(workLink) ++ errs(workCandidate),
      Nil
    )
    val bad = badProv.copy(runId = "")
    assertRejected(mentionTeam.copy(provenance = bad), "provenance")
    assertRejected(authorPaper.copy(provenance = bad), "provenance")
    assertRejected(indexEntry.copy(provenance = bad), "provenance")
    assertRejected(exactMatch.copy(provenance = bad), "provenance")
    assertRejected(oversizeMember.copy(provenance = bad), "provenance")
    assertRejected(details.copy(provenance = bad), "provenance")
    assertRejected(workTopic.copy(provenance = bad), "provenance")
    assertRejected(affiliation.copy(provenance = bad), "provenance")
    assertRejected(workLink.copy(provenance = bad), "provenance")
    assertRejected(mentionTeam.copy(schemaVersion = 2), "unsupported schemaVersion")
    assertRejected(exactMatch.copy(schemaVersion = 2), "unsupported schemaVersion")
    assertRejected(details.copy(schemaVersion = 2), "unsupported schemaVersion")
  }

  test("a mention team keeps author order, positions and size (repair-01)") {
    // author order is not byte order of the mention IDs
    assert(MentionIds.head != MentionLow)
    assertEquals(errs(mentionTeam), Nil)
    assertEquals(mentionTeam.members.map(_.mentionId), MentionIds)
    val back = Wire.read[MentionTeam](Wire.write(mentionTeam))
    assertEquals(back.map(_.members.map(_.position)), Right(List(0, 1)))
    assertRejected(mentionTeam.copy(teamSize = 3), "teamSize")
    assertRejected(
      mentionTeam.copy(members = mentionTeam.members.reverse),
      "positions must strictly increase"
    )
    assertRejected(
      mentionTeam.copy(members =
        List(TeamMember(0, MentionIds.head, "a"), TeamMember(0, MentionIds(1), "b"))
      ),
      "strictly increase"
    )
    assertRejected(
      mentionTeam.copy(members =
        List(TeamMember(0, MentionIds.head, "a"), TeamMember(1, MentionIds.head, "b"))
      ),
      "duplicates"
    )
    assertRejected(
      mentionTeam.copy(members =
        List(TeamMember(0, ResearcherA, "a"), TeamMember(1, MentionIds(1), "b"))
      ),
      "mentionId"
    )
    // an empty team is a valid retained work
    assertEquals(errs(mentionTeam.copy(teamSize = 0, members = Nil)), Nil)
    assertRejected(mentionTeam.copy(workId = "dblp:homepages/a/B"), "workId")
  }

  test("author-paper records are keyed by mention and work (repair-01)") {
    assertRejected(authorPaper.copy(mentionId = ResearcherA), "mentionId")
    assertRejected(authorPaper.copy(workId = "x"), "workId")
    assertRejected(authorPaper.copy(position = -1), "position")
    assertRejected(authorPaper.copy(teamSize = 0), "teamSize")
    assertRejected(authorPaper.copy(venueId = Some("v")), "venueId")
    assertRejected(authorPaper.copy(normalizedName = " "), "normalizedName")
  }

  test("an index entry links works as well as people (repair-01)") {
    assertEquals(indexEntry.entityKind, EntityKind.WorkEntity)
    val orcid = indexEntry.copy(
      identifierKey = OrcidKey,
      namespace = "orcid",
      entityKind = EntityKind.MentionEntity,
      entityId = MentionLow,
      entityExternalIds = List(ResearcherB)
    )
    assertEquals(errs(orcid), Nil)
    assertRejected(indexEntry.copy(entityKind = EntityKind.MentionEntity), "entityId")
    assertRejected(indexEntry.copy(entityId = MentionLow), "entityId")
    assertRejected(indexEntry.copy(namespace = "isbn"), "namespace")
    assertRejected(indexEntry.copy(identifierKey = "orcid:0000-0002-1825-0097"), "identifierKey")
    assertRejected(indexEntry.copy(entityExternalIds = List(ResearcherA)), "entityExternalIds")
    assertRejected(orcid.copy(entityExternalIds = List(WorkId)), "entityExternalIds")
  }

  test("an unknown entity kind on the wire is rejected (repair-01)") {
    val json = Wire.write(indexEntry).replace("\"WORK\"", "\"PAPER\"")
    assert(Wire.read[IdentifierIndexEntry](json).isLeft)
  }

  test("exact groups are sorted, counted, and a conflict is marked, never merged (repair-01)") {
    assert(!exactMatch.isConflict)
    assert(exactConflict.isConflict)
    assertEquals(exactMatch.members.map(_.entityKind).distinct, List(EntityKind.WorkEntity))
    assertRejected(exactMatch.copy(members = exactMatch.members.reverse), "sorted")
    assertRejected(exactMatch.copy(members = exactMatch.members.take(1)), "at least two")
    assertRejected(
      exactMatch.copy(members = List(exactMatch.members.head, exactMatch.members.head)),
      "distinct"
    )
    assertRejected(exactMatch.copy(memberCount = 1), "memberCount")
    assertRejected(exactMatch.copy(memberCount = 5), "truncated")
    assertEquals(errs(exactMatch.copy(memberCount = 5, truncated = true)), Nil)
    assertRejected(exactMatch.copy(truncated = true), "truncated")
    assertRejected(exactMatch.copy(sourceDatasets = Nil), "sourceDatasets")
    assertRejected(
      exactMatch.copy(sourceDatasets = List(SourceType.Dblp, SourceType.Dblp)),
      "duplicates"
    )
    assertRejected(exactConflict.copy(conflictNamespaces = List("zzz")), "unknown namespace")
    assertRejected(
      exactConflict.copy(conflictNamespaces = List("orcid", "dblp")),
      "sorted and distinct"
    )
    assertRejected(
      exactMatch.copy(members =
        List(GroupMember(EntityKind.WorkEntity, ResearcherA), exactMatch.members(1))
      ),
      "entityId"
    )
    assertRejected(exactMatch.copy(namespace = "orcid"), "identifierKey")
    assertRejected(oversizeMember.copy(entityId = WorkId), "entityId")
  }

  test("match candidates and decisions accept work pairs of one kind only (repair-01)") {
    assertEquals(workCandidate.leftId, WorkId)
    assert(Ids.isWorkId(workCandidate.rightId))
    assertEquals(errs(workCandidate), Nil)
    val workDecision = decision.copy(
      decisionId = StableIds.matchDecisionId(WorkId, OtherWorkId, "er-policy-v1"),
      leftId = WorkId,
      rightId = OtherWorkId,
      chosenId = Some(WorkId)
    )
    assertEquals(errs(workDecision), Nil)
    // a mention against a work, a work against a researcher
    assertRejected(workCandidate.copy(leftId = MentionLow), "same entity kind")
    assertRejected(workCandidate.copy(rightId = ResearcherB), "same entity kind")
    assertRejected(workDecision.copy(rightId = ResearcherB), "same entity kind")
    assertRejected(candidate.copy(rightId = ResearcherB), "same entity kind")
    // work pairs are ordered and may not be self-pairs
    assertRejected(workCandidate.copy(leftId = OtherWorkId, rightId = WorkId), "must sort before")
    assertRejected(workCandidate.copy(rightId = WorkId), "self-pair")
    assertRejected(workCandidate.copy(rightId = "doi:not a doi"), "rightId")
  }

  test("source details refuse abstracts and raw affiliation strings (privacy rule, repair-01)") {
    List(
      "abstract",
      "Abstract",
      "abstract_inverted_index",
      "crossref:abstract",
      "raw_affiliation_strings"
    )
      .foreach(k =>
        assertRejected(
          details.copy(fields = details.fields + (k -> List("text"))),
          "is not allowed"
        )
      )
    assertRejected(details.copy(fields = Map("" -> List("x"))), "field name")
    assertRejected(details.copy(fields = Map("pages" -> List(" "))), "blank value")
    assertRejected(details.copy(recordKey = ""), "recordKey")
    assertEquals(errs(details.copy(fields = Map("pages" -> List("1-10"), "volume" -> Nil))), Nil)
  }

  test("topic, affiliation and link records check their IDs (repair-01)") {
    assertRejected(workTopic.copy(topicId = "topic"), "topicId")
    assertRejected(workTopic.copy(workId = ResearcherA), "workId")
    assertRejected(workTopic.copy(score = Some(Double.NaN)), "score")
    assertEquals(errs(workTopic.copy(score = None)), Nil)
    assertRejected(affiliation.copy(workId = None), "workId is required")
    assertRejected(researcherAffiliation.copy(workId = Some(WorkId)), "workId must be absent")
    assertRejected(affiliation.copy(subjectId = WorkId), "subjectId")
    assertRejected(affiliation.copy(institutionId = "inst"), "institutionId")
    assertRejected(workLink.copy(linkType = "EE"), "linkType")
    assertRejected(workLink.copy(value = " "), "value")
    assertRejected(workLink.copy(workId = MentionLow), "workId")
  }
}
