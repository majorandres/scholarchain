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
    QueryOperation.DirectCoauthors,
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

  /** H10: a DBLP person (`www` homepage) record. The researcher ID is the homepage key; the dblp
    * four-digit disambiguation suffix stays in the name variants; the ORCID, when present, is an
    * external ID.
    */
  val DblpPersonKey: String = "homepages/165/9102"
  val DblpPersonId: String = StableIds.researcherIdFromExternal("dblp", DblpPersonKey)
  val dblpPerson: CanonicalResearcher = CanonicalResearcher(
    V,
    DblpPersonId,
    "Wei Wang 0001",
    List(DblpPersonId, ResearcherB),
    List("Wei Wang 0001", "Wang Wei 0001"),
    prov(DblpPersonKey)
  )

  val authorship: AuthorshipRecord =
    AuthorshipRecord(V, WorkId, ResearcherA, MentionLow, 0, 0.97, prov("conf/x/Y20"))

  val team: PublicationTeam =
    PublicationTeam(V, WorkId, Some(2020), List(ResearcherA, ResearcherB), prov("conf/x/Y20"))

  val pair: CoauthorPairCandidate =
    CoauthorPairCandidate(V, ResearcherA, ResearcherB, WorkId, Some(2020), 0, 1, prov("conf/x/Y20"))

  val candidate: MatchCandidate = MatchCandidate(
    V,
    StableIds.matchCandidateId(MentionLow, MentionHigh, "jsmith"),
    MentionLow,
    MentionHigh,
    "jsmith",
    Map("nameJaroWinkler" -> 0.93, "sharedCoauthors" -> 2.0),
    prov("conf/x/Y20")
  )

  /** Work-level candidate (work blocking): two work IDs of the same kind. */
  val OtherWorkId: String = StableIds.workIdFromSource("doi", "10.1000/x.2020.1")
  val workCandidate: MatchCandidate = MatchCandidate(
    V,
    StableIds.matchCandidateId(WorkId, OtherWorkId, "wk1|a study of x"),
    WorkId,
    OtherWorkId,
    "wk1|a study of x",
    Map("titleJaccard" -> 1.0),
    prov("conf/x/Y20")
  )

  /** Provenance of a record derived by a ScholarChain stage (exact-identifier groups). */
  def provDerived(recordId: String): Provenance =
    Provenance(SourceType.ScholarChain, Snapshot, recordId, RunId, "hadoop-j04-v1", V)

  // ----- Hadoop hand-off records (Phase 4) -----------------------------------------------------

  /** Author order is position order (J. Smith first), not mention-ID byte order. */
  val mentionTeam: MentionTeam = MentionTeam(
    V,
    WorkId,
    Some(2020),
    2,
    false,
    List(TeamMember(0, MentionIds.head, "J. Smith"), TeamMember(1, MentionIds(1), "A. Jones")),
    prov("conf/x/Y20")
  )

  val authorPaper: AuthorPaperRecord = AuthorPaperRecord(
    V,
    MentionIds.head,
    WorkId,
    0,
    2,
    Some(2020),
    Some(VenueId),
    "j smith",
    prov("conf/x/Y20")
  )

  val OrcidKey: String = "orcid:0000-0002-1825-0097"
  val DoiKey: String = "doi:10.1000/x.2020.1"

  val indexEntry: IdentifierIndexEntry = IdentifierIndexEntry(
    V,
    DoiKey,
    "doi",
    EntityKind.WorkEntity,
    WorkId,
    List(WorkId, DoiKey),
    prov("conf/x/Y20")
  )

  /** A DOI shared by a DBLP work and an OpenAlex work: a work-to-work exact match. */
  val OpenAlexWorkId: String = StableIds.workIdFromSource("openalex", "W2741809807")
  val exactMatch: ExactIdentifierGroup = ExactIdentifierGroup(
    V,
    DoiKey,
    "doi",
    List(
      GroupMember(EntityKind.WorkEntity, WorkId),
      GroupMember(EntityKind.WorkEntity, OpenAlexWorkId)
    ),
    2,
    false,
    List(SourceType.Dblp, SourceType.OpenAlex),
    Nil,
    provDerived(DoiKey)
  )

  /** Two DBLP persons that share one ORCID: a conflict, never a merge. */
  val exactConflict: ExactIdentifierGroup = ExactIdentifierGroup(
    V,
    OrcidKey,
    "orcid",
    List(
      GroupMember(EntityKind.ResearcherEntity, DblpPersonId),
      GroupMember(EntityKind.ResearcherEntity, ResearcherA)
    ),
    2,
    false,
    List(SourceType.Dblp),
    List("dblp"),
    provDerived(OrcidKey)
  )

  val oversizeMember: OversizeGroupMember = OversizeGroupMember(
    V,
    OrcidKey,
    EntityKind.MentionEntity,
    MentionHigh,
    prov("conf/x/Y20")
  )

  // ----- Spark export carriers (J09) ------------------------------------------------------------

  val details: SourceRecordDetails = SourceRecordDetails(
    V,
    "conf/x/Y20",
    "inproceedings",
    Some("2023-01-02"),
    None,
    Map("ee" -> List("https://doi.org/10.1000/x.2020.1"), "pages" -> List("1-10")),
    prov("conf/x/Y20")
  )

  val workTopic: WorkTopicLink =
    WorkTopicLink(V, WorkId, TopicId, Some(0.82), prov("conf/x/Y20"))

  val affiliation: AffiliationLink =
    AffiliationLink(V, MentionIds.head, Some(WorkId), InstitutionId, prov("conf/x/Y20"))

  val researcherAffiliation: AffiliationLink =
    AffiliationLink(V, ResearcherB, None, InstitutionId, prov("orcid:0000-0002-1825-0097"))

  val workLink: WorkLink =
    WorkLink(V, WorkId, "ee", "https://doi.org/10.1000/x.2020.1", prov("conf/x/Y20"))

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

  /** Work-level decision (P4-25): two work IDs of the same kind. */
  val workDecision: MatchDecision = MatchDecision(
    V,
    StableIds.matchDecisionId(WorkId, OtherWorkId, "er-policy-v1"),
    WorkId,
    OtherWorkId,
    MatchOutcome.Accepted,
    0.9,
    List("same title and year"),
    false,
    Some(WorkId),
    prov("conf/x/Y20")
  )

  /** E8: provenance of an entity-resolution output (policy version is the ER policy). */
  val ErPolicy: String = "er-policy-v1"
  def provEr(recordId: String): Provenance =
    Provenance(SourceType.Dblp, Snapshot, recordId, RunId, ErPolicy, V)

  /** E8: a mention assigned to a canonical researcher by an accepted probabilistic decision. */
  val assignment: EntityAssignment = EntityAssignment(
    V,
    MentionLow,
    ResearcherA,
    MatchPath.Probabilistic,
    2,
    List(decision.decisionId),
    List("accepted at score 0.95"),
    ErPolicy,
    provEr("conf/x/Y20")
  )

  /** E8: a work that was never compared (P4-9): its own canonical entity, cluster of one. */
  val neverComparedAssignment: EntityAssignment = EntityAssignment(
    V,
    WorkId,
    WorkId,
    MatchPath.OversizeBlockNotCompared,
    1,
    Nil,
    Nil,
    ErPolicy,
    provEr("conf/x/Y20")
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

  val BundleId: String = StableIds.bundleId(List(PlanId), List(EvidenceId))

  val truncation: TruncationNote =
    TruncationNote(List(TruncationReason.MaxEvidenceItems), Map("PATH" -> 2, "SEMANTIC" -> 5))

  val bundle: EvidenceBundle =
    EvidenceBundle(
      V,
      BundleId,
      List(PlanId),
      List(Window),
      MetricVersion,
      RunId,
      List(evidence),
      Some(truncation),
      prov("conf/x/Y20")
    )

  val plan: QueryPlan = QueryPlan(
    V,
    PlanId,
    QueryOperation.DirectCoauthors,
    "coauthor-lookup-v1",
    Map("researcherId" -> ResearcherA),
    Some(Window),
    prov("query")
  )

  /** A claim with every typed field given explicitly (the ID is recomputed). */
  def claimOf(
      text: String,
      claimType: ClaimType,
      subjectIds: List[String] = Nil,
      metricName: Option[String] = None,
      window: Option[TimeWindow] = None,
      value: Option[String] = None,
      hopFrom: Option[String] = None,
      hopTo: Option[String] = None,
      workId: Option[String] = None,
      evidenceIds: List[String] = List(EvidenceId),
      status: VerificationStatus = VerificationStatus.Verified
  ): AnswerClaim = AnswerClaim(
    V,
    StableIds.claimId(
      text,
      claimType,
      subjectIds,
      metricName,
      window,
      value,
      hopFrom,
      hopTo,
      workId,
      evidenceIds
    ),
    text,
    claimType,
    subjectIds,
    metricName,
    window,
    value,
    hopFrom,
    hopTo,
    workId,
    evidenceIds,
    status,
    prov("query")
  )

  val ClaimText: String = "J. Smith and A. Jones coauthored one work between 2020 and 2024."
  val claim: AnswerClaim = claimOf(
    ClaimText,
    ClaimType.PublicationClaim,
    subjectIds = List(ResearcherA, ResearcherB),
    window = Some(Window),
    workId = Some(WorkId)
  )

  val MetricClaimText: String = "J. Smith has 12 distinct coauthors between 2020 and 2024."
  val metricClaim: AnswerClaim = claimOf(
    MetricClaimText,
    ClaimType.MetricClaim,
    subjectIds = List(ResearcherA),
    metricName = Some("C_r"),
    window = Some(Window),
    value = Some("12")
  )

  val AnswerText: String = "J. Smith and A. Jones coauthored one work between 2020 and 2024."

  def responseOf(
      planIds: List[String],
      bundleId: String,
      windows: List[TimeWindow],
      answerText: String,
      claims: List[AnswerClaim],
      abstention: Option[Abstention]
  ): AnswerResponse = AnswerResponse(
    V,
    StableIds.responseId(
      planIds,
      bundleId,
      answerText,
      abstention.map(_.reason),
      claims.map(_.claimId)
    ),
    planIds,
    bundleId,
    windows,
    MetricVersion,
    RunId,
    answerText,
    VerificationStatus.weakestKept(claims.map(_.status)),
    claims,
    abstention,
    prov("query")
  )

  val response: AnswerResponse =
    responseOf(List(PlanId), BundleId, List(Window), AnswerText, List(claim), None)

  /** Two researchers with the same display name: A (a DBLP person) and B (an ORCID person). */
  def researcherCandidate(
      id: String,
      name: String,
      coauthorId: String,
      coauthorName: String
  ): ResearcherCandidate = ResearcherCandidate(
    V,
    id,
    name,
    if (id.startsWith("dblp:")) Some(id) else None,
    if (id.startsWith("orcid:")) Some(id) else None,
    List("Example University"),
    Window,
    List(CoauthorContext(coauthorId, coauthorName, 1)),
    3,
    Some(MatchPath.ExactId),
    Some(2),
    true,
    None,
    prov("query")
  )

  val candidates: List[ResearcherCandidate] =
    List(
      researcherCandidate(ResearcherA, "J. Smith", ResearcherB, "A. Jones"),
      researcherCandidate(ResearcherB, "J. Smith", ResearcherA, "J. Smith")
    )

  val abstention: Abstention = Abstention(
    V,
    AbstentionReason.AmbiguousResearcher,
    "The name J. Smith matches two researchers.",
    candidates,
    prov("query")
  )

  /** An abstaining answer with no plan and no evidence (an ambiguous name). */
  val EmptyBundleId: String = StableIds.bundleId(Nil, Nil)
  val abstainingResponse: AnswerResponse =
    responseOf(Nil, EmptyBundleId, Nil, abstention.message, Nil, Some(abstention))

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
