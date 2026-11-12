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
  check("AuthorshipRecord", Samples.authorship)
  check("PublicationTeam", Samples.team)
  check("CoauthorPairCandidate", Samples.pair)
  check("MatchCandidate", Samples.candidate)
  check("MatchDecision", Samples.decision)
  check("CoauthorEdge", Samples.edge)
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
      List("PUBLICATION", "COAUTHOR_EDGE", "METRIC", "PATH", "COMMUNITY", "BRIDGE", "PROFILE")
    )
    assertEquals(
      CollaborationMetric.values.map(_.wire),
      List("P_r", "C_r", "T_r", "A_r", "M_r", "W_r")
    )
    assertEquals(
      QueryOperation.values.map(_.wire),
      List(
        "COAUTHOR_LOOKUP",
        "TOP_COLLABORATORS",
        "SHORTEST_PATH",
        "COMMUNITY_OF",
        "BRIDGE_RESEARCHERS",
        "METRIC_LOOKUP",
        "PROFILE_SUMMARY"
      )
    )
    assertEquals(
      VerificationStatus.values.map(_.wire),
      List("SUPPORTED", "WEAKENED", "UNSUPPORTED", "REMOVED")
    )
    assertEquals(
      NodeType.values.map(_.wire),
      List("RESEARCHER", "WORK", "VENUE", "INSTITUTION", "TOPIC")
    )
    assertEquals(
      EdgeType.values.map(_.wire),
      List("COAUTHOR", "AUTHORED_BY", "PUBLISHED_IN", "AFFILIATED_WITH", "HAS_TOPIC")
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

  test("a renamed field is rejected on read") {
    val text = resource("WorkRecord").getOrElse(fail("missing WorkRecord example"))
    val renamed = text.replace("\"title\"", "\"name\"")
    assert(Wire.read[WorkRecord](renamed).isLeft)
  }
}
