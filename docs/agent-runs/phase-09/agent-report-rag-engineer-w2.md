STATUS: COMPLETE
OWNER: rag-engineer
WORK ORDER: /home/majorandres/scholarchain/docs/agent-runs/phase-09/prompt.md, wave 2 (Q1 to Q14, K1 to K8, D1 to D19)

FILES CREATED
- Main, in /home/majorandres/scholarchain/modules/rag/src/main/scala/org/scholarchain/rag/: Assets, SchemaCheck, Llm, Types, Facts, Planner, Resolver, Retrieval, SemanticStage, EvidenceBuilder, Synthesis, Verifier, Audit, Runtime, BenchmarkWorld, Benchmark, AskMain (each .scala).
- Tests, in modules/rag/src/test/scala/org/scholarchain/rag/: RuntimeTestSupport, AssetsSpec, PlannerSpec (includes SchemaCheckSpec), ResolverSpec, EvidenceBuilderSpec, VerifierSpec, RuntimeSpec, StagesSpec (OperationReadsSpec and SemanticStageSpec), LlmSpec, BenchmarkSpec, AskMainSpec.
- Test resources, written FIRST: modules/rag/src/test/resources/benchmark/benchmark-v1.jsonl (52 questions) and world.json (the fixture world).
  - sha256: benchmark-v1.jsonl 248e35fccbedf6b65059b47c9012e4caaa4d0de5b9486d0722d0ef6fff998d34; world.json d7593aef84ea26ce4817391bb20856b8d7f1cf0864c4346c05473839b444c841.
  - mtimes: 17:19:29 and 17:17:19 -06:00 on 2026-11-21. Both are before the first prompt file (17:20:27) and before the first compile (17:35). Neither was edited afterwards.
- Prompts and schemas, in /home/majorandres/scholarchain/prompts/: runtime/query-planner.v1.md, runtime/answer-synthesis.v1.md, schemas/query-plan.v1.schema.json, schemas/answer.v1.schema.json, schemas/evidence-bundle.v1.schema.json.
- Logs, in modules/rag/target/: p9-w2-red1.log, p9-w2-red2.log, p9-w2-check.log (and compile and test scratch logs).

FILES MODIFIED
- modules/rag/src/main/scala/org/scholarchain/rag/SemanticContext.scala: `SemanticHit` gets `subjectIds` (default Nil), read from the filterable metadata. Existing tests are unchanged.
- modules/rag/README.md: new "Phase 9" section.
- Nothing under fixture/*, nothing under modules/entity-resolution, no storage or core change. I did not touch w3-fake-r1, w3-store or w3-r4.

COMMANDS RUN
- `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt` with:
  - rag/compile, rag/Test/compile, rag/testOnly and rag/test (several runs);
  - two red runs of rag/test with temporary mutations;
  - rag/scalafmt rag/Test/scalafmt;
  - the final `sbt check`.
- Read-only: sha256sum, stat, ls, git status, grep, pgrep, `tail --pid` (used to wait for sbt).
- Guard: one false block (K1, a grep whose pattern contained the word "key"). I did not work around it; I edited with the Edit tool instead.
- Not run, by rule: AskMain ask or record-benchmark in any form. No model call, no Voyage call, no AWS call, no Neptune query.

TEST RESULTS
- Final `sbt check`, log modules/rag/target/p9-w2-check.log, run after my last source edit (the scalafmt pass). Result: `[success] Total time: 836 s`, completed 6:17:24 PM, and the line "Test marker updated after 9 passing test tasks".
- Totals (the log does not label projects): 235, 57, 212, 306 (1 ignored), 275 (274 passed, 1 skipped), 374, 201, 191, 50 (1 ignored). 0 failures, 0 errors.
- rag's 275 tests include roughly 220 new ones. The 1 skipped test is the model-layer replay of the human's recording.
- The check log also contains the benchmark summary lines quoted below.
- Red run 1 (p9-w2-red1.log): 11 mutations applied together, `Failed: Total 275, Failed 32`. The mutations:
  - M1: a cited ID missing from the bundle is no longer flagged;
  - M2: a differing metric value verifies;
  - M3: the plan-count limit is raised;
  - M4: the resolver picks the first candidate;
  - M5: a semantic-only descriptive claim becomes VERIFIED;
  - M6: the token budget is never over;
  - M7: unsupported claims are kept in the text;
  - M8: the question block is not neutralized;
  - M9: the audit includes evidence text;
  - M10: replay does not refuse a mismatched request;
  - M11: the evidence-item limit is ignored.
- Red run 2 (p9-w2-red2.log): 3 retrieval mutations, `Failed: Total 275, Failed 6`. The mutations were the path hop bound set to 2, W_r read from the C_r property, and no identity facts. The graph layer failed 50-odd questions.
- All mutations were reverted by Edit. `grep MUTATION modules/rag/src prompts` finds nothing.

VALIDATION RESULTS (observed, in `sbt check`)
- Graph layer: 52 of 52 questions passed. Expected-value matches 123/123 (100.0%). Reference claims VERIFIED 137/137. It passed on the first run, with expectations written before the code.
- Semantic retrieval, apart, on the Phase 8 fixture: recall@1 90.0% (9/10), recall@3 100.0% (10/10).
- Model layer against the human's recording: skipped. The skip message names the human's command.
- Model layer harness check: a faithful scripted model through the real `AskMain record-benchmark` then `replay-benchmark` gives planner operation accuracy 100.0%, resolution and abstention accuracy 100.0%, replay refused 0.
  - This is not a real model result.
  - Claims VERIFIED is below 100% by design. Semantic-only descriptive claims are PARTIALLY_SUPPORTED.
- Replay refusal is tested for a changed prompt version, schema sha256 and input hash.

ASSUMPTIONS
- Prompts load from `prompts/` by file path (found upward from the working directory, or `--prompts`), not from the classpath. Phase 10 must make `prompts/` available at runtime (Docker image or resource).
- The benchmark world and fixtures are read by path from `modules/rag/src/test/resources`. They are not on any classpath, so `AskMain record-benchmark`, `replay-benchmark` and `BenchmarkWorld.load` need the repository root as the working directory.
- `RuntimeOptions(maxQuestionChars = 2000, sessionTtlSeconds = 86400, restrictSemanticToRun = true)` are explicit parameters, not configuration. A core key for them would be a request to domain-engineer.
- The default result count is `rag.limits.maxCandidates`.
- `QueryPlan.window` is the first window label's range. A temporal plan's full list is in its `windows` parameter.
- Descriptive claims that cite only graph evidence and have no figure problem are VERIFIED. This is my reading of Q8.
- Thinking is not disabled. Haiku 5.5's default adaptive thinking tokens count against `llm.runtimeMaxOutputTokens` (2048). If a real call stops at `max_tokens`, it is treated as invalid output.
- `BenchmarkWorld` extends the Phase 6 fixture with two DBLP homonyms, Wei Wang 0001 and 0002. It also adds a two-community subgraph (X01 to X03 and Y01, Y02), because the Phase 6 fixture has no cross-community edge. The extension's metrics are hand-counted.

RISKS
- The real r4 `ask` runs `FileGraph` without a timeout (D18). Calls take 4 to 19 seconds each, and one question makes several. Expect minutes per question.
- r4 "Wei Wang" has 134 candidates. The resolver asks for `maxCandidates + 1` rows, so it says "more than 5", not 134.
- Narrowing by topic or coauthor on large homonym sets uses reads with a limit of 10,000.
- Neptune openCypher behaviour of the storage templates is still unverified (Phase 14).
- The `anthropic-java` structured-output schema subset was respected (no minimum, pattern or `$ref`), but acceptance of the schemas by the live API is unverified until the human's recording.
- The Bedrock adapter has never run (quota 0, A9). Only its request construction is unit-tested.
- The figure guard is conservative. A claim text with a digit that is not in the cited evidence is removed, for example a stated "top 5". Figures written as words are not checked.
- A semantic-only SEMANTIC_EXPLANATION answer can only reach PARTIALLY_SUPPORTED.
- A name that resolves to an unresolved `sc-mention` ID cannot be listed as a core `ResearcherCandidate`, because the core validator requires a researcher ID.
- The audit includes plan names typed by the user.

MANUAL ACTION REQUIRED
Human wave-3 commands. Run each in a plain shell from the repository root. Set the key names in your shell; do not paste values anywhere.

1. record-benchmark (fixture fakes, needs only ANTHROPIC_API_KEY set; about 52 questions, 2 calls each):
```
export XDG_RUNTIME_DIR=/tmp/sbt-run-$(id -u); mkdir -p "$XDG_RUNTIME_DIR"
export ANTHROPIC_API_KEY=...   # your key, never written to a file
sbt "rag/runMain org.scholarchain.rag.AskMain record-benchmark --out modules/rag/src/test/resources/benchmark/recording-v1.jsonl --price-in 0.10 --price-out 0.50" 2>&1 | tee modules/rag/target/w3-record-benchmark.log
```
- The recording must be saved at modules/rag/src/test/resources/benchmark/recording-v1.jsonl. The replay test finds it there, and the command refuses to overwrite an existing file.
- Prices are $0.10 and $0.50 per million tokens, from the bundled API reference, cached 2026-11-03.
- Then run the replay test:
```
sbt "rag/testOnly org.scholarchain.rag.BenchmarkSpec"
```
Alternatively run the replay without tests:
```
sbt "rag/runMain org.scholarchain.rag.AskMain replay-benchmark --in modules/rag/src/test/resources/benchmark/recording-v1.jsonl"
```

2. ask on 10 questions (needs both keys; r4 run on w3-fake-r1 and w3-store, read only; audit goes to modules/rag/target/ask-audit):
```
export XDG_RUNTIME_DIR=/tmp/sbt-run-$(id -u); mkdir -p "$XDG_RUNTIME_DIR"
export ANTHROPIC_API_KEY=...   # your key
export VOYAGE_API_KEY=...      # your key
A='rag/runMain org.scholarchain.rag.AskMain ask --question'
sbt \
 "$A \"Which researchers have the most distinct coauthors overall?\"" \
 "$A \"Who are Radu Timofte's strongest coauthors?\"" \
 "$A \"What is the shortest coauthorship path between Radu Timofte and Dacheng Tao?\"" \
 "$A \"Who does Wei Wang coauthor with?\"" \
 "$A \"Who are Wei Wang 0115's coauthors?\"" \
 "$A \"Who works most on Adversarial Robustness in Machine Learning papers in 2024?\"" \
 "$A \"Which researchers are affiliated with the University of Oxford?\"" \
 "$A \"How did Dahua Lin's collaboration change between 2023 and 2024?\"" \
 "$A \"Who are the top bridge researchers between communities?\"" \
 "$A \"Which researchers work on graph neural networks?\"" \
 2>&1 | tee modules/rag/target/w3-ask.log
```
If sbt rejects the nested quotes, run the ten `sbt "rag/runMain ... ask --question ..."` commands one at a time.
- Exit codes: 0 done (an abstention is an answer), 1 failure, 2 usage, key or configuration problem.
- Also for the human: confirm PROVISIONAL `rag.ranking.bridgeMetric`, and decide whether rag needs configuration keys for the RuntimeOptions above.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: wave 3 (test-engineer Q15 suite in tests/**, plus the human's record-benchmark and ask runs), then the orchestrator's `sbt check`, and the wave-4 code-reviewer pass.

## Prompt and schema versions (sha256 of the file bytes)
- query-planner@1: prompts/runtime/query-planner.v1.md, 60324d87158e527a88aa94c3d86e2bef8efc65a7788ef20e8eaa6953075dd794
- answer-synthesis@1: prompts/runtime/answer-synthesis.v1.md, 29f27bdd84509fdb61ba20789a496135f7ccb88724e775266cafefef7efbff67
- query-plan@1: prompts/schemas/query-plan.v1.schema.json, 7b13dd08ae380794087bba0445dc2d9fcf4481b04315e48bf13b1e48f13472a1
- answer@1: prompts/schemas/answer.v1.schema.json, 89f0b10f4770907ea92527411ccea68342735c44b58de87ea8816d3383070b7f
- evidence-bundle@1: prompts/schemas/evidence-bundle.v1.schema.json, 1c89eba69f81a5094c44bf3660f34865917ea0539ca492791b424305cb0e750d
- Audit record version: rag-audit@1. Semantic context: semantic-context@1 (unchanged).
- Each file's declared title must equal the version implied by its file name, or loading fails.

## Allowed plan operations
The closed enum `QueryOperation` has exactly 11 members:
- RESEARCHER_RANKING
- MAX_TEAM_SIZE
- DIRECT_COAUTHORS
- SHORTEST_PATH
- COMPONENT_LOOKUP
- COMMUNITY_COMPARISON
- BRIDGE_RANKING
- TEMPORAL_COMPARISON
- TOPIC_FILTER
- INSTITUTION_FILTER
- SEMANTIC_EXPLANATION

The planner schema enum equals this enum (a test asserts it). The allowlist is code, so raising `rag.limits.maxOperations` does not add an operation (tested). `PlanValidator` also checks:
- at most `maxOperations` plans, and identical plans collapse to one;
- windows must be configured labels, exactly;
- the metric kind must fit the operation;
- names must be the right count and clean;
- limits are clamped to `maxResults`.

## Graph query templates (GraphReader reads) per operation
`OperationReadsSpec` checks these with a logging proxy. Every named researcher first uses `researchersByNameKey` and `researcherProfile`.

| Operation | Reads |
|---|---|
| RESEARCHER_RANKING | topResearchers |
| BRIDGE_RANKING | topResearchers, researcherProfiles |
| MAX_TEAM_SIZE | largestTeams (and M_r from the profile) |
| DIRECT_COAUTHORS | strongestCoauthors, researcherProfiles, worksByIds |
| SHORTEST_PATH | boundedPath (bound `algorithms.bridge.maxPathLength`), researcherProfiles, worksByIds |
| COMPONENT_LOOKUP | componentMembers |
| COMMUNITY_COMPARISON | communityMembers, crossCommunityEdges, neighboringCommunities |
| TEMPORAL_COMPARISON | researcherProfile |
| TOPIC_FILTER | findTopics, researchersWithTopic |
| INSTITUTION_FILTER | findInstitutions, researchersAtInstitution |
| SEMANTIC_EXPLANATION | none |

## Identity resolution behaviour
- Normalization is `Hashing.normalizeKey`, matched on `nameKey` and `baseNameKey`, directly or through a mention that RESOLVES_TO the researcher (name variants).
- Outcomes:
  - none found: RESEARCHER_NOT_FOUND;
  - one found: resolved (an unresolved vertex is shown as `resolved:false`);
  - more than one: narrowed only by the question's institution, topic, coauthor or stated window;
  - a hint that matches nobody is ignored;
  - popularity never decides.
- If more than one remains, the answer abstains AMBIGUOUS_RESEARCHER with at most 5 core `ResearcherCandidate`s and "more than 5" when more exist.
- ER status shown: the resolved flag, and the match paths of the resolving mentions. No numeric confidence exists in the Phase 5 outputs, so `confidence` is empty (D9).
- D19: `Work.teamSize` is the number of authors. M_r is the maximum number of coauthors on one paper. They are separate facts and claim types. TEAM_SIZE cites a work. A TEAM_SIZE claim that cites only M_r is UNSUPPORTED (m_r-is-not-team-size).
- D7: "no path within 4 hops" is a PATH fact with found false.

## Verification rules (deterministic)
- No citation, or a cited ID not in the bundle: UNSUPPORTED.
- Another window, or a differing typed value: CONFLICTING. The comparison is exact; no record states a rounded precision, so `equalAtPrecision` is unused.
- A typed claim with no matching evidence: UNSUPPORTED. Examples: a metric of another researcher, a hop in no cited path or edge, an unknown community metric.
- A metric absent from a window cited with a value: CONFLICTING.
- SEMANTIC items never support a number, edge, hop, team size, identity or community fact.
- A descriptive claim:
  - citing only SEMANTIC items: PARTIALLY_SUPPORTED;
  - citing graph evidence only: VERIFIED;
  - mixing graph and SEMANTIC: PARTIALLY_SUPPORTED.
- Every figure in a claim's text must appear in the cited graph evidence or in a typed field, else UNSUPPORTED. A typed CONFLICTING verdict wins over this.
- UNSUPPORTED and CONFLICTING claims are removed from the final text, with a count note. PARTIALLY_SUPPORTED claims stay, labelled. The answer status is the weakest claim status.
- If no claim verifies, the answer abstains INSUFFICIENT_EVIDENCE. Limitation statements containing digits are dropped.
- Verdict reasons are fixed codes with no text.

## Abstention behaviour
- Reasons:
  - NO_VALID_PLAN (empty or invalid plan after the bounded retry, an empty or over-long question);
  - AMBIGUOUS_RESEARCHER;
  - RESEARCHER_NOT_FOUND;
  - INSUFFICIENT_EVIDENCE (no evidence, a graph timeout or refused read, a missing or ambiguous topic or institution, no verified claim, an internal retrieval error naming only the class);
  - TOKEN_BUDGET_EXCEEDED (said with its reason, `llm.maxTokensPerQuery` 20000: a request that cannot fit is not sent, and a reply that overshoots is discarded);
  - MODEL_FAILURE (the status code only, never text; or output still invalid after `llm.maxStructuredRetries`, default 1).
- An abstention is an `AnswerResponse` with an `Abstention`.
- `NoServedRun` is thrown when the graph has no snapshot.

## Benchmark results
- Graph layer, from the check log: 52 of 52 passed, expected values 123/123, reference claims VERIFIED 137/137.
- Semantic recall@1 90.0%, recall@3 100.0%, reported apart.
- Model layer against the human's recording: skipped until recording-v1.jsonl exists. The harness was verified with a scripted faithful model only.
- Suite composition: 52 questions. Categories:
  - coauthor-breadth, collaboration-intensity, publication-count, average-team-size;
  - maximum-team-size;
  - direct-collaboration;
  - shortest-path and temporal-path;
  - component and community;
  - bridge and degree-versus-bridge;
  - temporal-change;
  - topic and institution;
  - evidence and semantic;
  - 3 ambiguous-name, 5 disambiguation or name-variant, and 5 abstain (not found, injection, out of scope, no topic, no institution).
- Every one of the 11 operations is planned by some question.

## Known failure modes
- A real model may emit claims with digits in the text that the evidence lacks, so they are removed.
- A real model may stop at `max_tokens` because of adaptive thinking tokens.
- A real model may confuse M_r with team size; the verifier catches this.
- Resolver narrowing by topic or coauthor is incomplete on large homonym sets.
- Open items: the venue field is recorded in the plan but no operation filters by it, and the unresolved `sc-mention` candidate limit (see RISKS).

## Class and file map, signature, audit shape
- Ten stages: QueryPlanner (Planner.scala), ResearcherResolver (Resolver.scala), CollaborationMetrics, PathFinder and CommunityAnalyst (Retrieval.scala), SemanticRetrieval (SemanticStage.scala), EvidenceBuilder, AnswerSynthesis (Synthesis.scala), ClaimVerifier and AnswerAssembler (Verifier.scala), AuditRecords and AuditWriter (Audit.scala). `Runtime` (Runtime.scala) provides `answer`, `answerWithPlans` and `gather` (stages 2 to 7, no model).
- LlmPort:
  - `trait LlmPort { def complete(request: LlmRequest): Either[LlmFailure, LlmReply] }`
  - `LlmRequest(stage, promptVersion, schemaVersion, schemaSha256, system, user, schemaJson, model, effort, maxOutputTokens)`
  - `LlmReply(text, stopReason, inputTokens, outputTokens)`
  - `LlmFailure.Api(statusCode, kind)` and `LlmFailure.ReplayRefused(reason)`
  - Adapters: `SdkLlm` (Anthropic API, `AnthropicLlm.fromEnvironment` or `forBaseUrl`, and Bedrock via `BedrockLlm.port`), `RecordingLlm`, `ReplayLlm`.
- For test-engineer, to run `Runtime.answer` on the fixture fakes with a scripted `LlmPort` from tests/**:
  - `val cfg = ...` (the test configuration, default embedding dimension)
  - `val world = BenchmarkWorld.load(BenchmarkWorld.repoRoot(), cfg)`
  - `val assets = PromptAssets.load(PromptAssets.find(root).get)`
  - `new Runtime(RuntimeDeps(cfg, assets, llm, world.graph, new SemanticRetrieval(Some(world.embedder), Some(world.vectors), Some(world.objects), cfg, false), auditPortsOrNone))`
  - It needs the repository root as the working directory.
- Audit record (`rag-audit@1` JSON, written once via `EvidenceBundles`, summary via `QuerySessions`): auditVersion, queryId, createdAt, questionSha256, questionChars, plans, resolvedResearcherIds, run{runId, datasetSnapshot, graphVersion, metricVersion}, bundleId, evidence[{evidenceId, evidenceType, subjectIds, contentHash, s3Pointer, window}], truncation, prompts, schemas (version, file, sha256), models{provider, modelId, efforts, maxOutputTokensPerCall}, calls[{stage, attempt, inputTokens, outputTokens, stopReason, latencyMs, outcome}], tokens, latencyMs per stage, semantic{skipped, entries (key, S3 pointer, text hash)}, verification[{claimId, claimType, status, reason, evidenceIds}], answerStatus, abstention, responseId, answerSha256. It holds no thinking, no key and no retrieved text (tested).
