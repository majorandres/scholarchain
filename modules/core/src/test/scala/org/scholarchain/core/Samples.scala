package org.scholarchain.core

/** Deterministic sample records. The frozen wire examples under src/test/resources/wire match them.
  */
object Samples {

  val V: Int = SchemaVersions.Records
  val Snapshot: String = "dblp.xml.2026-11-01"
  val Commit: String = "0123456789abcdef0123456789abcdef01234567"
  val ConfigHash: String = Hashing.contentHash("sample-config")
  val Window: TimeWindow = TimeWindow(2020, 2024)
  val PolicyVersion: String = "graph-policy-v1"
  val MetricVersion: String = "metrics-v1"

  val Snapshots: List[DatasetSnapshot] = List(DatasetSnapshot(SourceType.Dblp, Snapshot))
  val RunId: String = StableIds.runId(Commit, ConfigHash, "hadoop-parse", 1, Snapshots)

  def prov(recordId: String): Provenance =
    Provenance(SourceType.Dblp, Snapshot, recordId, RunId, PolicyVersion, V)

  val WorkId: String = StableIds.workIdFromSource("dblp", "conf/x/Y20")
  val ResearcherA: String = StableIds.researcherIdFromExternal("dblp", "homepages/s/JSmith")
  val ResearcherB: String = StableIds.researcherIdFromExternal("orcid", "0000-0002-1825-0097")
  val VenueId: String = StableIds.venueId("Example Conference on X")
  val InstitutionId: String = StableIds.institutionId("Example University")
  val TopicId: String = StableIds.topicId("Graph Mining")

  val MentionIds: List[String] =
    List(0, 1).map(i => StableIds.mentionId(SourceType.Dblp, Snapshot, "conf/x/Y20", i))
  private val mentionPair: (String, String) =
    UndirectedPair.canonical(MentionIds.head, MentionIds(1))
  val MentionLow: String = mentionPair._1
  val MentionHigh: String = mentionPair._2

  val EvidenceText: String = "J. Smith and A. Jones coauthored conf/x/Y20 in 2020."
  val EvidenceHash: String = Hashing.contentHash(EvidenceText)
  val EvidenceId: String =
    StableIds.evidenceId(
      EvidenceType.Publication,
      EvidenceHash,
      Some(Window),
      Some(MetricVersion),
      List(WorkId, ResearcherA, ResearcherB)
    )
  val EdgeId: String = StableIds.coauthorEdgeId(ResearcherA, ResearcherB, Window, PolicyVersion)

  val PlanId: String = StableIds.queryPlanId(
    QueryOperation.CoauthorLookup,
    "coauthor-lookup-v1",
    Some(Window),
    Map("researcherId" -> ResearcherA)
  )

  val work: WorkRecord = WorkRecord(
    V,
    WorkId,
    "A Study of X",
    Some(2020),
    Some(VenueId),
    "inproceedings",
    List("doi:10.1000/x.2020.1"),
    prov("conf/x/Y20")
  )

  /** A work with absent optional fields, to freeze the encoding of None (finding 7). */
  val workNoOptionals: WorkRecord = work.copy(year = None, venueId = None)

  val mention: AuthorMention = AuthorMention(
    V,
    MentionLow,
    WorkId,
    0,
    "J. Smith",
    "j smith",
    Nil,
    Some("Example University"),
    prov("conf/x/Y20")
  )

  val researcher: CanonicalResearcher = CanonicalResearcher(
    V,
    ResearcherB,
    "A. Jones",
    List(ResearcherB),
    List("A. Jones", "Alex Jones"),
    prov("orcid:0000-0002-1825-0097")
  )

  val authorship: AuthorshipRecord =
    AuthorshipRecord(V, WorkId, ResearcherA, MentionLow, 0, 0.97, prov("conf/x/Y20"))

  val team: PublicationTeam =
    PublicationTeam(V, WorkId, Some(2020), List(ResearcherA, ResearcherB), prov("conf/x/Y20"))

  val pair: CoauthorPairCandidate =
    CoauthorPairCandidate(V, ResearcherA, ResearcherB, WorkId, Some(2020), prov("conf/x/Y20"))

  val candidate: MatchCandidate = MatchCandidate(
    V,
    StableIds.matchCandidateId(MentionLow, MentionHigh, "jsmith"),
    MentionLow,
    MentionHigh,
    "jsmith",
    Map("nameJaroWinkler" -> 0.93, "sharedCoauthors" -> 2.0),
    prov("conf/x/Y20")
  )

  val decision: MatchDecision = MatchDecision(
    V,
    StableIds.matchDecisionId(MentionLow, MentionHigh, "er-policy-v1"),
    MentionLow,
    MentionHigh,
    MatchOutcome.Accepted,
    0.95,
    List("shared coauthors", "name similarity"),
    false,
    Some(MentionLow),
    prov("conf/x/Y20")
  )

  val edge: CoauthorEdge = CoauthorEdge(
    V,
    EdgeId,
    ResearcherA,
    ResearcherB,
    Window,
    PolicyVersion,
    1.5,
    1,
    List(EvidenceId),
    prov("conf/x/Y20")
  )

  val metrics: ResearcherMetrics = ResearcherMetrics(
    V,
    ResearcherA,
    Window,
    MetricVersion,
    3.0,
    2.0,
    0.5,
    0.25,
    0.0,
    1.0,
    prov("conf/x/Y20")
  )

  val venue: Venue = Venue(V, VenueId, "Example Conference on X", "conference", prov("conf/x"))
  val institution: Institution =
    Institution(V, InstitutionId, "Example University", Some("XX"), prov("openalex:I1"))
  val topic: Topic = Topic(V, TopicId, "Graph Mining", prov("openalex:T1"))

  val node: GraphNode = GraphNode(
    V,
    ResearcherA,
    NodeType.ResearcherNode,
    "J. Smith",
    Map("firstYear" -> "2020"),
    prov("conf/x/Y20")
  )

  val graphEdge: GraphEdge = GraphEdge(
    V,
    StableIds.graphEdgeId(
      EdgeType.Coauthor,
      false,
      ResearcherA,
      ResearcherB,
      PolicyVersion,
      Some(Window),
      List(EvidenceId)
    ),
    EdgeType.Coauthor,
    ResearcherA,
    ResearcherB,
    false,
    Some(Window),
    PolicyVersion,
    List(EvidenceId),
    prov("conf/x/Y20")
  )

  val evidence: EvidenceItem = EvidenceItem(
    V,
    EvidenceId,
    EvidenceType.Publication,
    List(WorkId, ResearcherA, ResearcherB),
    EvidenceText,
    EvidenceHash,
    Some("s3://${SCHOLARCHAIN_DATA_BUCKET}/evidence/conf-x-Y20.txt"),
    Some(Window),
    Some(MetricVersion),
    prov("conf/x/Y20")
  )

  val BundleId: String = StableIds.bundleId(PlanId, List(EvidenceId))

  val bundle: EvidenceBundle =
    EvidenceBundle(
      V,
      BundleId,
      PlanId,
      Window,
      MetricVersion,
      RunId,
      List(evidence),
      prov("conf/x/Y20")
    )

  val plan: QueryPlan = QueryPlan(
    V,
    PlanId,
    QueryOperation.CoauthorLookup,
    "coauthor-lookup-v1",
    Map("researcherId" -> ResearcherA),
    Some(Window),
    prov("query")
  )

  val ClaimText: String = "J. Smith and A. Jones coauthored one work between 2020 and 2024."
  val claim: AnswerClaim = AnswerClaim(
    V,
    StableIds.claimId(ClaimText, List(EvidenceId)),
    ClaimText,
    List(EvidenceId),
    VerificationStatus.Supported,
    prov("query")
  )

  val response: AnswerResponse = AnswerResponse(
    V,
    StableIds.responseId(PlanId, BundleId, List(claim.claimId)),
    PlanId,
    BundleId,
    Window,
    MetricVersion,
    RunId,
    List(claim),
    prov("query")
  )

  val manifest: RunManifest = RunManifest(
    V,
    RunId,
    Commit,
    ConfigHash,
    "hadoop-parse",
    1,
    Snapshots,
    List(OutputLocation("parsed", "s3://${SCHOLARCHAIN_DATA_BUCKET}/hadoop/parsed/")),
    Provenance(SourceType.ScholarChain, Snapshot, "run-manifest", RunId, "run-manifest-v1", V)
  )
}
