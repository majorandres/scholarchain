package org.scholarchain.core

import upickle.default.ReadWriter

/** Frozen wire examples (decision C7). Each example under src/test/resources/wire is read from the
  * classpath, parsed, validated and re-written. The test fails when a field is renamed, a value
  * changes, or the schema version changes.
  */
class WireContractSpec extends munit.FunSuite {

  private def resource(name: String): Option[String] = {
    val in = getClass.getClassLoader.getResourceAsStream("wire/" + name + ".json")
    if (in == null) None
    else
      try Some(scala.io.Source.fromInputStream(in, "UTF-8").mkString)
      finally in.close()
  }

  private def check[T](name: String, sample: T, hasSchemaVersion: Boolean = true)(implicit
      rw: ReadWriter[T],
      v: Validator[T]
  ): Unit =
    test("wire example " + name + " round-trips and is frozen") {
      val written = ujson.read(Wire.write(sample))
      val text = resource(name).getOrElse(
        fail("missing wire/" + name + ".json. Current output:\n" + ujson.write(written, indent = 2))
      )
      val frozen = ujson.read(text)
      assertEquals(frozen, written)
      assertEquals(Wire.read[T](text), Right(sample))
      assertEquals(v.validate(sample), Nil)
      if (hasSchemaVersion) assertEquals(frozen("schemaVersion").num.toInt, SchemaVersions.Records)
    }

  check("WorkRecord", Samples.work)
  check("WorkRecordNoOptionals", Samples.workNoOptionals)
  check("AuthorMention", Samples.mention)
  check("CanonicalResearcher", Samples.researcher)
  check("CanonicalResearcherDblpPerson", Samples.dblpPerson)
  check("AuthorshipRecord", Samples.authorship)
  check("PublicationTeam", Samples.team)
  check("CoauthorPairCandidate", Samples.pair)
  check("MatchCandidate", Samples.candidate)
  check("MatchCandidateWork", Samples.workCandidate)
  check("MentionTeam", Samples.mentionTeam)
  check("AuthorPaperRecord", Samples.authorPaper)
  check("IdentifierIndexEntry", Samples.indexEntry)
  check("ExactIdentifierGroup", Samples.exactMatch)
  check("ExactIdentifierGroupConflict", Samples.exactConflict)
  check("OversizeGroupMember", Samples.oversizeMember)
  check("SourceRecordDetails", Samples.details)
  check("WorkTopicLink", Samples.workTopic)
  check("AffiliationLink", Samples.affiliation)
  check("AffiliationLinkResearcher", Samples.researcherAffiliation)
  check("WorkLink", Samples.workLink)
  check("MatchDecision", Samples.decision)
  check("MatchDecisionWork", Samples.workDecision)
  check("CoauthorEdge", Samples.edge)
  check("EntityAssignment", Samples.assignment)
  check("EntityAssignmentNeverCompared", Samples.neverComparedAssignment)

  test("E8: MatchPath wire strings are frozen") {
    assertEquals(
      MatchPath.values.map(_.wire),
      List(
        "exact_id",
        "deterministic_bibliographic",
        "probabilistic",
        "llm_adjudicated",
        "singleton",
        "oversize_block_not_compared",
        "missing_blocking_key"
      )
    )
    assertEquals(MatchPath.values.filter(_.neverCompared).map(_.wire).size, 2)
    assertEquals(MatchPath.fromWire("EXACT_ID"), None)
  }

  test("P4-25: WORK-WORK pairs are valid and a mixed-kind pair is still rejected") {
    assertEquals(
      Wire.read[MatchCandidate](Wire.write(Samples.workCandidate)),
      Right(Samples.workCandidate)
    )
    assertEquals(
      Wire.read[MatchDecision](Wire.write(Samples.workDecision)),
      Right(Samples.workDecision)
    )
    val mixedCandidate = Samples.workCandidate.copy(rightId = Samples.ResearcherB)
    val mixedDecision = Samples.workDecision.copy(rightId = Samples.MentionLow)
    assert(Wire.read[MatchCandidate](Wire.write(mixedCandidate)).isLeft)
    assert(Wire.read[MatchDecision](Wire.write(mixedDecision)).isLeft)
  }
  check("ResearcherMetrics", Samples.metrics)
  check("Venue", Samples.venue)
  check("Institution", Samples.institution)
  check("Topic", Samples.topic)
  check("GraphNode", Samples.node)
  check("GraphEdge", Samples.graphEdge)
  check("EvidenceItem", Samples.evidence)
  check("EvidenceBundle", Samples.bundle)
  check("QueryPlan", Samples.plan)
  check("AnswerClaim", Samples.claim)
  check("AnswerResponse", Samples.response)
  check("AnswerClaimMetric", Samples.metricClaim)
  check("ResearcherCandidate", Samples.candidates.head)
  check("Abstention", Samples.abstention)
  check("AnswerResponseAbstention", Samples.abstainingResponse)
  check("RunManifest", Samples.manifest)
  check("Provenance", Samples.prov("conf/x/Y20"), hasSchemaVersion = false)

  test("schema version constants are frozen") {
    assertEquals(SchemaVersions.Records, 1)
    assertEquals(SchemaVersions.Config, 1)
    assertEquals(SchemaVersions.SupportedRecords, Set(1))
  }

  test("enum wire strings are frozen") {
    assertEquals(
      SourceType.values.map(_.wire),
      List("dblp", "openalex", "crossref", "orcid", "scholarchain")
    )
    assertEquals(
      MatchOutcome.values.map(_.wire),
      List("ACCEPTED", "REJECTED", "UNRESOLVED", "CONFLICT")
    )
    assertEquals(
      EvidenceType.values.map(_.wire),
      List(
        "PUBLICATION",
        "COAUTHOR_EDGE",
        "METRIC",
        "PATH",
        "COMMUNITY",
        "BRIDGE",
        "PROFILE",
        "IDENTITY",
        "SEMANTIC"
      )
    )
    assertEquals(
      CollaborationMetric.values.map(_.wire),
      List("P_r", "C_r", "T_r", "A_r", "M_r", "W_r")
    )
    assertEquals(
      QueryOperation.values.map(_.wire),
      List(
        "RESEARCHER_RANKING",
        "MAX_TEAM_SIZE",
        "DIRECT_COAUTHORS",
        "SHORTEST_PATH",
        "COMPONENT_LOOKUP",
        "COMMUNITY_COMPARISON",
        "BRIDGE_RANKING",
        "TEMPORAL_COMPARISON",
        "TOPIC_FILTER",
        "INSTITUTION_FILTER",
        "SEMANTIC_EXPLANATION"
      )
    )
    assertEquals(
      VerificationStatus.values.map(_.wire),
      List("VERIFIED", "PARTIALLY_SUPPORTED", "UNSUPPORTED", "CONFLICTING")
    )
    assertEquals(
      ClaimType.values.map(_.wire),
      List(
        "IDENTITY",
        "METRIC",
        "TEAM_SIZE",
        "PATH_HOP",
        "COMMUNITY",
        "BRIDGE",
        "PUBLICATION",
        "WINDOW",
        "DESCRIPTIVE"
      )
    )
    assertEquals(
      AbstentionReason.values.map(_.wire),
      List(
        "NO_VALID_PLAN",
        "AMBIGUOUS_RESEARCHER",
        "RESEARCHER_NOT_FOUND",
        "INSUFFICIENT_EVIDENCE",
        "TOKEN_BUDGET_EXCEEDED",
        "MODEL_FAILURE"
      )
    )
    assertEquals(
      TruncationReason.values.map(_.wire),
      List("MAX_EVIDENCE_ITEMS", "MAX_CONTEXT_CHARS")
    )
    assertEquals(
      NodeType.values.map(_.wire),
      List(
        "RESEARCHER",
        "WORK",
        "VENUE",
        "INSTITUTION",
        "TOPIC",
        "AUTHOR_MENTION",
        "DATASET_SNAPSHOT"
      )
    )
    assertEquals(
      NodeType.values.map(_.graphLabel),
      List(
        "Researcher",
        "Work",
        "Venue",
        "Institution",
        "Topic",
        "AuthorMention",
        "DatasetSnapshot"
      )
    )
    assertEquals(EntityKind.values.map(_.wire), List("WORK", "MENTION", "RESEARCHER"))
    assertEquals(
      EdgeType.values.map(_.wire),
      List(
        "COAUTHOR",
        "AUTHORED_BY",
        "PUBLISHED_IN",
        "AFFILIATED_WITH",
        "HAS_TOPIC",
        "RESOLVES_TO",
        "DERIVED_FROM"
      )
    )
    assertEquals(
      EdgeType.values.map(_.graphLabel),
      List(
        "COAUTHORED_WITH",
        "AUTHORED",
        "PUBLISHED_IN",
        "AFFILIATED_WITH",
        "HAS_TOPIC",
        "RESOLVES_TO",
        "DERIVED_FROM"
      )
    )
    assertEquals(EdgeType.fromGraphLabel("AUTHORED"), Some(EdgeType.AuthoredBy))
    assertEquals(NodeType.fromGraphLabel("DatasetSnapshot"), Some(NodeType.DatasetSnapshotNode))
    assertEquals(EdgeType.fromGraphLabel("SUPPORTED_BY"), None)
    assertEquals(
      (EdgeType.AuthoredBy.sourceType, EdgeType.AuthoredBy.targetType),
      (NodeType.ResearcherNode, NodeType.WorkNode)
    )
    assertEquals(
      (EdgeType.ResolvesTo.sourceType, EdgeType.ResolvesTo.targetType),
      (NodeType.AuthorMentionNode, NodeType.ResearcherNode)
    )
    assertEquals(
      (EdgeType.DerivedFrom.sourceType, EdgeType.DerivedFrom.targetType),
      (NodeType.WorkNode, NodeType.DatasetSnapshotNode)
    )
  }

  test("every enum value round-trips through JSON") {
    SourceType.values.foreach(s =>
      assertEquals(upickle.default.read[SourceType](upickle.default.write(s)), s)
    )
    MatchOutcome.values.foreach(s =>
      assertEquals(upickle.default.read[MatchOutcome](upickle.default.write(s)), s)
    )
    assertEquals(upickle.default.write[MatchOutcome](MatchOutcome.Conflict), "\"CONFLICT\"")
  }

  test("a DBLP person carries the homepage key, the disambiguated names and the ORCID (H10)") {
    val p = Samples.dblpPerson
    assertEquals(p.researcherId, "dblp:homepages/165/9102")
    assert(Ids.isDblpResearcher(p.researcherId))
    assert(!Ids.isWorkId(p.researcherId))
    assert(p.nameVariants.contains("Wei Wang 0001"))
    assertEquals(p.externalIds, ByteOrder.sortedDistinct(p.externalIds))
    assert(p.externalIds.contains("orcid:0000-0002-1825-0097"))
    // dblp keys may contain '=' escapes for non-ASCII letters and '-' suffixes
    List("homepages/g/Gr=uuml=nwald", "homepages/w/WeiWang-0001", "homepages/b/BjornLindqvist")
      .foreach(k =>
        assertEquals(
          StableIds.researcherIdFromExternal("dblp", k),
          "dblp:" + k
        )
      )
    // without an ORCID
    assertEquals(
      Wire
        .read[CanonicalResearcher](Wire.write(p.copy(externalIds = List(p.researcherId))))
        .isRight,
      true
    )
  }

  test("a renamed field is rejected on read") {
    val text = resource("WorkRecord").getOrElse(fail("missing WorkRecord example"))
    val renamed = text.replace("\"title\"", "\"name\"")
    assert(Wire.read[WorkRecord](renamed).isLeft)
  }

  test("P7 L6: node IDs of the new node types are recognised") {
    assert(Ids.isNodeId(NodeType.AuthorMentionNode, Samples.MentionIds.head))
    assert(!Ids.isNodeId(NodeType.AuthorMentionNode, Samples.RunId))
    assert(Ids.isNodeId(NodeType.DatasetSnapshotNode, Samples.RunId))
    assert(!Ids.isNodeId(NodeType.DatasetSnapshotNode, Samples.MentionIds.head))
    assert(Ids.isAnyNodeId(Samples.RunId))
  }
}
