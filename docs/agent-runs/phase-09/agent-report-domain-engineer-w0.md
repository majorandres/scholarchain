STATUS: COMPLETE
OWNER: domain-engineer
WORK ORDER: /home/majorandres/scholarchain/docs/agent-runs/phase-09/prompt.md, wave 0, domain-engineer scope (K1 to K3, D1 to D4, D6, K5, K6, configuration). All edits are under modules/core/**.

FILES CREATED (all under /home/majorandres/scholarchain/modules/core/):
- src/test/scala/org/scholarchain/core/Phase9Spec.scala
- src/test/resources/wire/AnswerClaimMetric.json
- src/test/resources/wire/ResearcherCandidate.json
- src/test/resources/wire/Abstention.json
- src/test/resources/wire/AnswerResponseAbstention.json
- target/p9-w0-red.log (red run), target/p9-w0-check.log (final sbt check). target/p9-w0-first.log, p9-w0-second.log and p9-w0-fmt.log are scratch.

FILES MODIFIED (under modules/core/):
- src/main/scala/org/scholarchain/core/Enums.scala, Records.scala, StableIds.scala, Configuration.scala
- src/main/resources/scholarchain-defaults.conf, scholarchain.conf
- src/test/scala/org/scholarchain/core/Samples.scala, WireContractSpec.scala, StableIdSpec.scala, ValidationSpec.scala, ConfigSpec.scala
- src/test/resources/wire/QueryPlan.json, EvidenceBundle.json, AnswerClaim.json, AnswerResponse.json (re-frozen)

COMMANDS RUN (all with XDG_RUNTIME_DIR=/tmp/claude-1001/x, fresh sbt):
- sbt core/test, run three times: first run showed the 4 expected wire-file gaps and pin changes; second run left only the 4 new wire files missing; the third is the red run below.
- sbt core/scalafmt core/Test/scalafmt (own files only; "Reformatted 4" main and "2" test sources).
- sbt core/test with 4 temporary mutations, output saved to modules/core/target/p9-w0-red.log. Mutations reverted by Edit; `grep -rn MUTATION modules/core/src` finds nothing.
- sbt check, final, to modules/core/target/p9-w0-check.log. One earlier attempt of mine was wrapped in `timeout 590` and was killed in the Spark tests. I discarded it and reran without a timeout.
- Guard block: one `timeout 540 bash -c '...'` wait loop was blocked as X1 (shell -c string). I did not work around it. I waited with direct commands instead. Nothing else was blocked.
- git status (read only).

TEST RESULTS:
- Final `sbt check` ran to completion: `[success] Total time: 737 s`, then "Test marker updated after 9 passing test tasks".
- Per-project totals (the log does not label the projects): 235 (core: Phase9Spec etc.), 212, 270 (1 ignored), 112, 57, 368, 201, 191. All Failed 0, Errors 0. The `sbt check` log also holds a pass over the aggregate and 9 projects with "Total 0".
- Spark (Scala 2.12.18) compiled core main and test sources and passed.
- Red run (p9-w0-red.log): 4 mutations applied, `Failed: Total 235, Failed 10`. The mutations:
  1. `VerificationStatus.requiresEvidence` returns false: failed the evidence-citation test in ValidationSpec.
  2. `bundleId` ignores the plan order and count: failed D1 in Phase9Spec, the N4 test in ValidationSpec, three wire tests and two ID pin tests.
  3. `ClaimValues.equalExact` compares strings: failed the D2 value test.
  4. `rag.limits.maxOperations` default 3: failed the K5 defaults test.
  The mutations are gone. The following sbt check was green.

VALIDATION RESULTS: See above. Wire examples are frozen for QueryPlan, EvidenceBundle, AnswerClaim, AnswerClaimMetric, AnswerResponse, ResearcherCandidate, Abstention and AnswerResponseAbstention. A frozen-enum test covers EvidenceType, QueryOperation, VerificationStatus, ClaimType, AbstentionReason and TruncationReason.

ASSUMPTIONS:
- Schema version: core has one global `SchemaVersions.Records = 1`, and `SupportedRecords = Set(1)`. A per-record bump is not possible, and a global bump would break every record. No persisted data uses these four records, so I kept schemaVersion 1 and re-froze their examples. Treat this as an in-place contract change. Say so if you want a bump to 2 (a build-wide change).
- Stable IDs that changed are pinned in StableIdSpec. The new pin values came from the implementation's output, not from an independent sha256sum (my role has no shell for that). The ID format is the existing `Hashing.hashedId`.
- "Weakest" status order: VERIFIED 3, PARTIALLY_SUPPORTED 2, UNSUPPORTED 1, CONFLICTING 0 (`VerificationStatus.strength`).
- `windows` is not hashed into bundleId or responseId, which matches the old formula (the old `window` was not hashed either). Plans carry their own window.
- A truncation note holds a list of reasons, not one reason: both limits can be hit in one bundle.
- `value` is a plain decimal string, not a JSON number. A string compares exactly for both integers and doubles through BigDecimal.
- maxStructuredRetries: I chose >= 0. 0 is a legitimate policy meaning "never retry", and the default is 1.
- `maxTokensPerQuery` and `runtimeMaxOutputTokens` are Int. No cross-check between them.

RISKS:
- rag-engineer (wave 2) and storage readers must adopt the new signatures. I found no use of the changed records outside core (grep over modules and tests). The `.rag`, EvidenceType and similar hits in modules/rag and modules/storage are unrelated names (config `rag` bucket and similar). modules/rag already reads `RagConfig.semanticContext`, which is unchanged. If any rag or storage code constructs `RagConfig(...)` or `LlmConfig(...)` positionally, it breaks. The full `sbt check` compiled every module and found none, so there is none today.
- `sbt fmt` was not run on the repository. I ran scalafmt only on core (`core/scalafmt`, `core/Test/scalafmt`).
- PROVISIONAL values (marked in the defaults comments): all of `rag.limits`, and `rag.ranking.bridgeMetric`.

MANUAL ACTION REQUIRED: Human to confirm the PROVISIONAL `rag.ranking.bridgeMetric = externalCommunitiesTouched` (D6) and the `rag.limits` defaults.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none. I found no reader of these records outside modules/core.
NEXT GATE: wave 0 continues with spark-engineer (name-key property, using the K6 function below), then build-engineer. The wave-0 gate is `sbt check` after the last wave-0 edit.

## Contract changes (schema version 1 kept; consuming modules: today only core. Future: rag wave 2, storage wave 1 (audit and fakes only if they parse these), services Phase 10)
- QueryOperation: 7 members replaced by 11 (see enums below). Consumer: rag.
- VerificationStatus: SUPPORTED, WEAKENED, UNSUPPORTED, REMOVED replaced by VERIFIED, PARTIALLY_SUPPORTED, UNSUPPORTED, CONFLICTING. Consumer: rag.
- EvidenceType: IDENTITY and SEMANTIC added. PROFILE kept (D5).
- EvidenceBundle: `planId` and `window` replaced by `planIds` and `windows`. Added `truncation`.
- AnswerClaim: typed fields added.
- AnswerResponse: `planId` and `window` replaced by `planIds` and `windows`. Added `answerText`, `answerStatus`, `abstention`.
- New records: TruncationNote, CoauthorContext, ResearcherCandidate, Abstention. New enums: ClaimType, AbstentionReason, TruncationReason. New helper object `ClaimValues`.
- QueryPlan: record unchanged (one operation each). Its `planId` values change because the operation wire strings changed.
- StableIds: bundleId, claimId and responseId signatures and formulas changed (below). The ID prefix, version v1 and byte encoding are unchanged.
- Configuration: new `LlmConfig` fields, new `RagLimitsConfig` and `RagRankingConfig` in `RagConfig`.

### Final enum shapes (wire strings)
- QueryOperation: ResearcherRanking RESEARCHER_RANKING, MaxTeamSize MAX_TEAM_SIZE, DirectCoauthors DIRECT_COAUTHORS, ShortestPath SHORTEST_PATH, ComponentLookup COMPONENT_LOOKUP, CommunityComparison COMMUNITY_COMPARISON, BridgeRanking BRIDGE_RANKING, TemporalComparison TEMPORAL_COMPARISON, TopicFilter TOPIC_FILTER, InstitutionFilter INSTITUTION_FILTER, SemanticExplanation SEMANTIC_EXPLANATION.
- VerificationStatus: Verified VERIFIED, PartiallySupported PARTIALLY_SUPPORTED, Unsupported UNSUPPORTED, Conflicting CONFLICTING. Has `strength: Int`, `VerificationStatus.weakest(List[VerificationStatus]): Option[VerificationStatus]`, `VerificationStatus.requiresEvidence(s)` (true for Verified and PartiallySupported).
- EvidenceType: Publication PUBLICATION, CoauthorEdge COAUTHOR_EDGE, Metric METRIC, PathEvidence PATH, Community COMMUNITY, Bridge BRIDGE, Profile PROFILE, Identity IDENTITY, Semantic SEMANTIC.
- ClaimType: IdentityClaim IDENTITY, MetricClaim METRIC, TeamSizeClaim TEAM_SIZE, PathHopClaim PATH_HOP, CommunityClaim COMMUNITY, BridgeClaim BRIDGE, PublicationClaim PUBLICATION, WindowClaim WINDOW, DescriptiveClaim DESCRIPTIVE.
- AbstentionReason: NoValidPlan NO_VALID_PLAN, AmbiguousResearcher AMBIGUOUS_RESEARCHER, ResearcherNotFound RESEARCHER_NOT_FOUND, InsufficientEvidence INSUFFICIENT_EVIDENCE, TokenBudgetExceeded TOKEN_BUDGET_EXCEEDED, ModelFailure MODEL_FAILURE.
- TruncationReason: MaxEvidenceItems MAX_EVIDENCE_ITEMS, MaxContextChars MAX_CONTEXT_CHARS.

### Final record shapes (field: type)
- TruncationNote(reasons: List[TruncationReason], droppedByType: Map[String, Int]). Validation: reasons non-empty and distinct. droppedByType non-empty, each key an EvidenceType wire string, each count >= 1.
- EvidenceBundle(schemaVersion: Int, bundleId: String, planIds: List[String], windows: List[TimeWindow], metricVersion: String, runId: String, items: List[EvidenceItem], truncation: Option[TruncationNote], provenance: Provenance). Validation: bundleId recomputed, planIds are sc-plan IDs and unique, windows valid, items unique, runId equals provenance.runId. planIds and windows may be empty.
- AnswerClaim(schemaVersion, claimId, text, claimType: ClaimType, subjectIds: List[String], metricName: Option[String], window: Option[TimeWindow], value: Option[String], hopFrom: Option[String], hopTo: Option[String], workId: Option[String], evidenceIds: List[String], status: VerificationStatus, provenance).
  - Format checks run on any field that is present: subjectIds are node IDs, hopFrom and hopTo are researcher IDs, workId is a work ID, value is a plain decimal (`^-?[0-9]+(\.[0-9]+)?$`, at most 40 chars), metricName is non-blank, window is valid.
  - Required per type: IDENTITY needs subjectIds. METRIC and BRIDGE need subjectIds, metricName, window, value. TEAM_SIZE needs subjectIds, window, value. PATH_HOP needs hopFrom and hopTo (two different researcher IDs). COMMUNITY needs subjectIds, metricName, window (value optional). PUBLICATION needs workId. WINDOW needs window. DESCRIPTIVE needs nothing.
  - VERIFIED and PARTIALLY_SUPPORTED must cite at least one evidence ID (D4).
- ClaimValues (object): `isValid`, `parse(String): Option[java.math.BigDecimal]`, `fromLong(Long)`, `fromDouble(Double)` (throws on NaN or Infinity; shortest plain decimal that reads back as the same double), `equalExact(claimed, recorded)` (numeric, so `12` equals `12.0`), `equalAtPrecision(claimed, recorded, decimals)` (both rounded half up to `decimals` places, false when decimals < 0).
- CoauthorContext(researcherId: String, displayName: String, sharedWorkCount: Int). A nested value, no provenance.
- ResearcherCandidate(schemaVersion, researcherId, displayName, dblpKey: Option[String], orcid: Option[String], affiliations: List[String], window: TimeWindow, topCoauthors: List[CoauthorContext], publicationCount: Int, matchPath: Option[MatchPath], clusterSize: Option[Int], resolved: Boolean, confidence: Option[Double], provenance). `confidence` is absent unless a source states one (D9). Window is the window of topCoauthors and publicationCount. dblpKey must be a DBLP researcher key and orcid a valid ORCID.
- Abstention(schemaVersion, reason: AbstentionReason, message: String, candidates: List[ResearcherCandidate], provenance). AMBIGUOUS_RESEARCHER needs at least 2 candidates. RESEARCHER_NOT_FOUND needs none. Candidates are distinct.
- AnswerResponse(schemaVersion, responseId, planIds: List[String], bundleId, windows: List[TimeWindow], metricVersion, runId, answerText: String, answerStatus: Option[VerificationStatus], claims: List[AnswerClaim], abstention: Option[Abstention], provenance).
  - `answerStatus` must equal the weakest claim status, and is absent exactly when there are no claims.
  - Without an abstention, the response needs at least one plan, one window and one claim.
  - With an abstention, it may have no plans, no windows and no claims, with an empty bundle. `answerText` is always non-empty. `AnswerResponse.citationsResolve(response, bundle)` is unchanged.

## Stable ID formulas (changed ones; prefix and v1 encoding unchanged)
- `StableIds.bundleId(planIds: List[String], evidenceIds: List[String]): String`. Parts: number of plan IDs, the plan IDs in the given order (order matters), then evidence IDs NFC-sorted by byte order and de-duplicated. Empty planIds is allowed.
- `StableIds.claimId(text: String, claimType: ClaimType, subjectIds: List[String], metricName: Option[String], window: Option[TimeWindow], value: Option[String], hopFrom: Option[String], hopTo: Option[String], workId: Option[String], evidenceIds: List[String]): String`. Parts: text, claimType.wire, windowKey or "", metricName or "", value or "", hopFrom or "", hopTo or "", workId or "", number of subject IDs, sorted distinct subject IDs, sorted distinct evidence IDs.
- `StableIds.responseId(planIds: List[String], bundleId: String, answerText: String, abstentionReason: Option[AbstentionReason], claimIds: List[String]): String`. Parts: number of plan IDs, plan IDs in order, bundleId, answerText, reason wire or "", sorted distinct claim IDs. The text and reason are hashed so two abstentions with an empty plan list and an empty bundle do not share an ID.
- `queryPlanId`, `evidenceId` and all other IDs are unchanged. Plan IDs change in value only because the operation wire strings changed.
- Pinned in StableIdSpec: plan 12a5bdc6...281953, bundle 7fc40158...1851, claim 30c684d6...04bf, response f5043b3e...0178, metric claim 9dbaf362...1987, empty bundle 71586417...51f0, abstaining response 7f2a5d85...87b7.
- Pair canonicalization is unchanged: byte order of UTF-8, self-pairs rejected.
- Sample serialized records are the eight frozen files under modules/core/src/test/resources/wire/ (None encodes as null, per the existing rule).

## Configuration keys (names only)
New in `LlmConfig` (appended after anthropicSecretId; positional order matters): llm.plannerEffort ("low"; env SCHOLARCHAIN_LLM_PLANNER_EFFORT; low, medium or high), llm.synthesisEffort ("medium"; SCHOLARCHAIN_LLM_SYNTHESIS_EFFORT; low, medium or high), llm.maxStructuredRetries (1; SCHOLARCHAIN_LLM_MAX_STRUCTURED_RETRIES; >= 0, where 0 means no retry), llm.maxTokensPerQuery (20000; SCHOLARCHAIN_LLM_MAX_TOKENS_PER_QUERY; > 0), llm.runtimeMaxOutputTokens (2048; SCHOLARCHAIN_LLM_RUNTIME_MAX_OUTPUT_TOKENS; > 0).
- llm.synthesisModelId now has the default "claude-haiku-5-5" and keeps SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID. It is still validated non-blank. It is no longer required in the environment, so I removed it from ConfigSpec's "must be required" list. The defaults-file header was updated.
- llm.maxOutputTokens = 1024 (entity resolution's) is left alone.
New `rag.limits` (class RagLimitsConfig, all > 0, PROVISIONAL): maxCandidates 5 (SCHOLARCHAIN_RAG_LIMITS_MAX_CANDIDATES), maxResults 50 (..._MAX_RESULTS), graphTimeoutMs 10000 (..._GRAPH_TIMEOUT_MS), maxEvidenceItems 60 (..._MAX_EVIDENCE_ITEMS), maxContextChars 24000 (..._MAX_CONTEXT_CHARS), maxOperations 4 (..._MAX_OPERATIONS). The path depth stays `algorithms.bridge.maxPathLength`.
New `rag.ranking.bridgeMetric` (class RagRankingConfig): default "externalCommunitiesTouched", env SCHOLARCHAIN_RAG_RANKING_BRIDGE_METRIC. Allowed values (`RagRankingConfig.AllowedBridgeMetrics`): crossCommunityDegree, externalCommunitiesTouched, participationCoefficient. PROVISIONAL comment in the defaults file. Fails validation otherwise.
`RagConfig` is now `RagConfig(semanticContext, limits: RagLimitsConfig, ranking: RagRankingConfig)`. Precedence is unchanged: defaults file, then scholarchain.conf, then SCHOLARCHAIN_* environment variables (only variables named in the versioned file).

## K6 finding: name normalization
- The function that produced `normalizedName` in Phases 4 to 6 is `Hashing.normalizeKey` in core, public as it stands. Signature: `def normalizeKey(s: String): String` in `object Hashing` (org.scholarchain.core, Hashing.scala:63). Behavior: `nfc(s).trim.replaceAll("\\s+", " ").toLowerCase(Locale.ROOT)`.
- `StableIds.normalizeDblpName` (StableIds.scala:130) is not it: it only trims and rejects blanks and control characters, with no case folding, and it feeds only the `dblpname:` identifier-index key.
- Evidence (read only; I changed nothing):
  - modules/hadoop/src/main/scala/org/scholarchain/hadoop/SourceNormalizers.scala:206 sets `Hashing.normalizeKey(rawName)` on the AuthorMention for OpenAlex, Crossref and ORCID.
  - modules/hadoop/src/main/scala/org/scholarchain/hadoop/dblp/DblpMapping.scala:255 sets `Hashing.normalizeKey(a.text)` on the DBLP AuthorMention.
  - modules/hadoop/src/main/scala/org/scholarchain/hadoop/TeamAndPairJobs.scala:209 copies `m.normalizedName` into `AuthorPaperRecord`.
  - modules/spark/src/main/scala/org/scholarchain/spark/Inputs.scala:58 and :75 only read the `normalizedName` column from the AuthorMention and AuthorPaper schemas. Spark computes no name key today.
  - modules/entity-resolution main does not use `normalizedName` or `Hashing.normalizeKey`. It parses `rawName` with its own `Names.parse` (ExactLinks.scala:332, Decider.scala:73-74), so ER's name logic is separate.
- Scala 2.12 safe: yes. It uses only `java.text.Normalizer`, `String.trim`, `replaceAll` and `toLowerCase(Locale.ROOT)`. core's main sources already compile under 2.12.18, and the final `sbt check` passed with sparkAnalytics.
- Note for spark-engineer and rag-engineer: normalizeKey keeps a DBLP disambiguation suffix ("wei wang 0003"), because it is a plain lower-case and whitespace collapse. A name key for user text typed without the suffix will not equal it. That decision belongs to the resolver and the export, not to core. A K6 test (Phase9Spec) pins the function's behavior. I wrote no new function and exposed nothing.
