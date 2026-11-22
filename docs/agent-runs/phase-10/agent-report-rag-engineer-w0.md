STATUS: COMPLETE
OWNER: rag-engineer
WORK ORDER: Phase 10 wave 0, rag-engineer (docs/agent-runs/phase-10/prompt.md items P1, P2, P4, P5, P6 and the rag parts of S3, S5, S11, S12; orchestrator-notes R-1, R-3, R-5, R-6). Items 1 to 6 are done. R-4 (evidence-item write) is not in this wave.

FILES CREATED:
- modules/rag/src/main/scala/org/scholarchain/rag/ScoreComponents.scala
- modules/rag/src/main/scala/org/scholarchain/rag/Readiness.scala
- modules/rag/src/main/scala/org/scholarchain/rag/LocalWiring.scala
- modules/rag/src/test/scala/org/scholarchain/rag/AuditGoldenSpec.scala
- modules/rag/src/test/scala/org/scholarchain/rag/RuntimeRequestSpec.scala
- modules/rag/src/test/scala/org/scholarchain/rag/ScoreComponentsSpec.scala
- modules/rag/src/test/scala/org/scholarchain/rag/ReadinessSpec.scala
- modules/rag/src/test/scala/org/scholarchain/rag/LlmTimeoutSpec.scala
- modules/rag/src/test/scala/org/scholarchain/rag/LocalWiringSpec.scala
- modules/rag/src/test/resources/audit/phase9-abstain-old.jsonl
- modules/rag/src/test/resources/audit/phase9-ambiguous-new.jsonl
- modules/rag/src/test/resources/audit/phase9-answered-new.jsonl
- modules/rag/src/test/resources/audit-golden/b06-answered.json
- modules/rag/src/test/resources/audit-golden/b06-unsupported.json
- modules/rag/src/test/resources/audit-golden/b40-ambiguous.json
- modules/rag/src/test/resources/audit-golden/b49-no-plan.json

FILES MODIFIED:
- modules/rag/src/main/scala/org/scholarchain/rag/Audit.scala
- modules/rag/src/main/scala/org/scholarchain/rag/Runtime.scala
- modules/rag/src/main/scala/org/scholarchain/rag/Planner.scala
- modules/rag/src/main/scala/org/scholarchain/rag/Resolver.scala
- modules/rag/src/main/scala/org/scholarchain/rag/Types.scala
- modules/rag/src/main/scala/org/scholarchain/rag/Llm.scala
- modules/rag/src/main/scala/org/scholarchain/rag/Assets.scala
- modules/rag/src/main/scala/org/scholarchain/rag/AskMain.scala
- modules/rag/src/test/scala/org/scholarchain/rag/RuntimeOptionsSpec.scala (its H3 check read AskMain for `SemanticRetrieval.forRuntime(`; that call moved to LocalWiring, so the test now checks AskMain calls `LocalWiring.fileBacked(` and LocalWiring holds the `forRuntime` call)
- modules/rag/README.md
No change under prompts/, modules/entity-resolution/**, core, storage, build or any path outside modules/rag/**.

OUTPUTS (logs, not part of the change):
- modules/rag/target/p10-w0-rag-check.log (final green `sbt check`)
- modules/rag/target/p10-w0-rag-red-golden.log (golden files missing, five failures; the log carries the Phase 9 builder's text I froze)
- modules/rag/target/p10-w0-rag-golden-pre-switch.log (7 of 7 golden and real-record tests pass on the Phase 9 code, BEFORE the builder was switched)
- modules/rag/target/p10-w0-rag-red-mutation.log (red run, see TEST RESULTS)
- modules/rag/target/p10-w0-rag-red-check1.log (first full `sbt check`: 2 failures, both fixed)
- modules/rag/target/p10-w0-rag-iter1.log, -iter2.log, -iter3.log, -iter4.log (iteration runs)

COMMANDS RUN:
- `sbt -batch "rag/testOnly org.scholarchain.rag.AuditGoldenSpec"` (red, then green pre-switch)
- `sbt -batch "rag/scalafmt" "rag/Test/scalafmt" "rag/Test/compile"`
- `sbt -batch "rag/testOnly <the six new specs>"` (65 of 65 green)
- mutation red run: seven behaviours disabled with Edit, `sbt -batch "rag/testOnly ..."` (32 of 61 failed), then every mutation reverted with Edit and `grep -rn MUTATION modules/rag/src` returned nothing
- `sbt -batch check` three times. Run 1 was killed by me (I wanted to finish the README first). Run 2 failed (2 tests, below). Run 3, no timeout wrapper, is green: "Test marker updated after 9 passing test tasks", `[success] Total time: 823 s`.
- read-only: sha256sum, grep, cmp, javap on the Anthropic SDK jars, git status.
- Commands that did not run: awk, a bare `.*` in sed and a command that named the test-marker file were blocked by the guard (known false blocks). `pkill` and `kill` of my own idle wait loops were denied by the permission classifier. Nothing ran from any of those.

TEST RESULTS (final `sbt check`, per test task, 0 failed and 0 errors in every one):
- core 343; 212; 57; 306 (1 ignored, AwsStoresContractSuite); rag 422; 482; 201; 291; integrationTests 50 (1 ignored). Which of 212, 57, 482, 201 and 291 is which module I did not attribute; the totals are as printed.
- rag went from 357 (the domain report's count) to 422: +65 = AuditGoldenSpec 9, RuntimeRequestSpec 23, ScoreComponentsSpec 10, ReadinessSpec 14, LlmTimeoutSpec 5, LocalWiringSpec 4.
- The model-layer replay test ran, not skipped: "benchmark model layer (replay): questions=52, planner operation accuracy 94.2% (49/52), resolution and abstention accuracy 94.2% (49/52), claims VERIFIED 90.1% (219/243), replay refused: 0". Same figures as Phase 9.
- Red evidence. I wrote the tests and the implementation in the same pass, so there is no run against the unmodified code for the new behaviours. What I have instead:
  - the red golden log (the golden files did not yet exist; the 7 characterization tests pass on the Phase 9 builder in the pre-switch log);
  - the mutation run: I disabled the resolver's chosen-ID logic, `constrain`, the stage listener, ScoreComponents, the timeout on the client builder, the `limitations` field in the audit record and the key check. 32 of 61 tests failed, in AuditGoldenSpec, RuntimeRequestSpec, ScoreComponentsSpec, ReadinessSpec and LlmTimeoutSpec. Every change this wave has a test that fails without it.
- Run 2 failures, both fixed: RuntimeOptionsSpec (moved code, see FILES MODIFIED) and a timing assertion in LlmTimeoutSpec (2966 ms on a loaded machine against a 2500 ms bound; now the server holds the request up to 15 s and the bound is 8 s). Measured on an idle machine: 1016 ms for a 300 ms timeout.

VALIDATION RESULTS:
- Byte equality, golden: AuditRecords.build after the switch equals, byte for byte, the text the Phase 9 code produced for four fixed inputs (b06 answered, b06 with a removed UNSUPPORTED claim, b40 AMBIGUOUS_RESEARCHER, b49 NO_VALID_PLAN). Fresh clock, FaithfulModel, benchmark world.
- Byte equality, real records: three Phase 9 records from modules/rag/target/ask-audit/tables/EvidenceBundle.jsonl (read only; copied unchanged, `grep -cxF` shows each is a line of that file; the abstain-old and ambiguous-new copies are also byte-identical to domain's copies in core). Each parses with `RagAuditRecord.parse`, passes `validate`, and `write` returns the exact stored text, whose sha256 equals the stored `sha256` attribute. Covers an old record with no nameResolution or statedClaimType, an ambiguous one and an answered one with 15 evidence items.
- `droppedByType` of a truncated bundle is written sorted by key (test with `max evidence items = 2`).
- sha256, before and after (equal): recording-v1.jsonl 94a30fde95dabede43519b36cae6c207899df2419c50daeac0f775f26e143a39; benchmark-v1.jsonl 248e35fc...8d34 and world.json d7593aef...c841, both equal to docs/agent-runs/phase-09/benchmark-frozen-w2/SHA256SUMS.
- Prompts and schemas, before and after (equal, `diff` of `sha256sum`, git shows no change under prompts/):
  - runtime/query-planner.v1.md 60324d87158e527a88aa94c3d86e2bef8efc65a7788ef20e8eaa6953075dd794
  - runtime/answer-synthesis.v2.md 90d0a21581c4107e153d82e971c3aa98b10922c62c8f457b3eb512dfbe0284d2
  - schemas/query-plan.v1.schema.json 7b13dd08ae380794087bba0445dc2d9fcf4481b04315e48bf13b1e48f13472a1
  - schemas/answer.v2.schema.json ba53eecaa6363da02b498e87f1d3daab7283d9a6046386fee5a4219e574e815f
  - schemas/evidence-bundle.v1.schema.json 1c89eba69f81a5094c44bf3660f34865917ea0539ca492791b424305cb0e750d
  (The other prompt and schema files, answer-synthesis.v1.md, answer.v1.schema.json and semantic-context.v1.schema.json, are also unchanged.)
- Constraints stay out of the prompts: a test shows the planner request (system, user, inputSha256, promptVersion) is identical with and without constraints.
- No Anthropic, Voyage or AWS call; no key read, printed or logged (ReadinessSpec checks no value reaches a result).

ASSUMPTIONS:
- Researcher-ID semantics (P4), chosen by me: among a name's matches (resolved or unresolved real researchers), the chosen IDs replace narrowing. One chosen match resolves; several stay AMBIGUOUS_RESEARCHER with those as candidates; a stated hint does not override the choice. Every chosen ID must be used: an ID not in the graph gives RESEARCHER_NOT_FOUND "...is not in the graph" (checked before any name is read); an existing ID that matches no name (also when the question names nobody) gives RESEARCHER_NOT_FOUND "...matches no name in the question". If a name stops earlier (itself ambiguous or unknown), that abstention is the answer, so the ID problem is not reported then. I chose RESEARCHER_NOT_FOUND for both because AMBIGUOUS_RESEARCHER needs two candidates and INSUFFICIENT_EVIDENCE is excluded by H9. The ID is echoed in the message only if it has the shape of a researcher ID.
- A temporal comparison needs two windows, so a `window` constraint removes it (NO_VALID_PLAN if nothing else is left). A larger `topK` changes nothing.
- A plan whose window or limit is changed is validated again from its fields, so it gets the plan ID of its new parameters. A forced window counts as stated.
- `topK` also lowers `limit` on operations that do not use it (the parameter, and so the plan ID, changes).
- Bedrock: the only "Bedrock settings" are the AWS role and `cfg.storage.region`, so it adds no key problem; only VOYAGE_KEY_MISSING applies. VOYAGE_KEY_MISSING is reported when `embedding.provider` is voyage.
- `scoreComponents` for DIRECT_COAUTHORS: the "value" is the stored jointPublicationCount, ranked in bundle (store) order.
- Item 6 was done: `LocalWiring.fileBacked` and `LocalWiring.layoutProblems` are public, `AskMain.ask` calls them, the output and the messages are unchanged (AskMainSpec green). It is a clean extraction, but no test runs a real `ask` (that needs keys and the 2 GB graph), so the claim of "no behaviour change" rests on AskMainSpec plus the LocalWiringSpec checks.

RISKS:
- DIRECT_COAUTHORS score components list every `edge` fact in the bundle that touches the resolved researcher in that window. If another plan of the same question put an edge of that researcher in the bundle (for example a SHORTEST_PATH plan), it is listed too. Documented in ScoreComponents and the README.
- Score components list only what the bundle holds; a truncated bundle lists the surviving rows.
- `AuditRecord` has a new 4th field `record` (the core type). Callers using `.json`, `.text`, `.sha256` (tests/adversarial, AskMain, Benchmark) are untouched; code that builds an `AuditRecord` by position would need the extra argument (none exists).
- The timeout covers a request; the SDK may retry on connection errors before giving up (measured about 1 s for a 300 ms timeout). The SDK retry policy is unchanged, as S12 requires.
- Five idle `until ... sleep` wait loops of my own are still running in the background. They match the string "sbt-launch" and were denied `kill`/`pkill`. They do nothing; they end with the session. A foreground wait on a real sbt run was auto-backgrounded several times; no sbt was ever run twice at once (checked by `ps` before each run).
- I used `cp` once on a log under modules/rag/target (red-check1.log) and a heredoc once to write a scratch file in the scratchpad. Neither is a source or owned-path change, but both are shell writes; flagging for the record.

MANUAL ACTION REQUIRED: None.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none

NEXT GATE: wave 0 continues with build-engineer (prompts/ in the image, P1; rag's `Readiness.promptProblems` and `PromptAssets.tryLoad` are ready for /readyz). Then storage-engineer wave 1; rag-engineer's R-4 step (write the bundle's evidence items through `EvidenceBundles.evidenceItem`) comes after it. Full `sbt check` is green with all rag changes.

## Prompt and schema versions
Unchanged: query-planner@1, answer-synthesis@2, query-plan@1, answer@2, evidence-bundle@1 (sha256 above, before equals after). Audit format still `rag-audit@1` (core `RagAuditRecord.Version`), with the optional `scoreComponents` key added by domain-engineer and written by rag. Validator policy `query-plan-validator@1` and resolver policy `researcher-resolver@1` unchanged.

## New entry point and constraint semantics
```scala
final case class RuntimeRequest(
    question: String,
    queryId: String,                                  // from StableIds.newQueryId; Ids.isQueryId or IllegalArgumentException
    constraints: QueryConstraints = QueryConstraints.empty,
    onStage: String => Unit = _ => (),
    plans: Option[List[PlanDraft]] = None             // tests/benchmark: plans instead of the planner
)
Runtime.answer(request: RuntimeRequest): RuntimeResult   // answer(question: String) is unchanged
Runtime.gather(question, drafts, constraints = QueryConstraints.empty)
PlanValidator.constrain(plans: List[ValidPlan], c: QueryConstraints): Either[AbstentionSpec, List[ValidPlan]]
ResearcherResolver(reader, cfg, served, chosen: Set[String] = Set.empty)
```
- No constraint: output equals `answer(question)` byte for byte, apart from the caller's query ID (tested).
- `window`: every plan gets that window (re-validated, new plan ID, counts as stated); TEMPORAL_COMPARISON is removed; a label not in `spark.windows` gives NO_VALID_PLAN.
- `topK`: caps each plan's `limit`.
- `operations`: keeps plans whose operation is listed; none left gives NO_VALID_PLAN (no model call after the planner; none at all with fixed plans).
- `researcherIds`: as under ASSUMPTIONS. Never in a prompt.
- Stage listener: called when each stage starts, before its work, via `StageTimer.announce`; a throwing listener is swallowed. Stage names, in order: `plan`, `resolve`, `retrieve`, `semantic`, `evidence`, `synthesis`, `verify` (only the stages that start) and `audit` (always last). An ambiguous name reports `plan, resolve, audit`.

## Allowed plan operations
Unchanged, the closed QueryOperation enum (11): RESEARCHER_RANKING, MAX_TEAM_SIZE, DIRECT_COAUTHORS, SHORTEST_PATH, COMPONENT_LOOKUP, COMMUNITY_COMPARISON, BRIDGE_RANKING, TEMPORAL_COMPARISON, TOPIC_FILTER, INSTITUTION_FILTER, SEMANTIC_EXPLANATION. Constraints can only remove plans or lower a window or limit; they cannot add an operation.

## Score components (item 3)
Per plan, in `scoreComponents` (absent when no plan qualifies, so Phase 9-shaped records are unchanged): RESEARCHER_RANKING (metric, window, rank and stored value per researcher), BRIDGE_RANKING (the bridge stem, plus the stored C_r and W_r of the same window as `components`), DIRECT_COAUTHORS (`jointPublicationCount`, ranked by store order). `weights` is always empty (no composite exists). Values are parsed from the bundle's metric facts; tests show a changed store value changes the record and a model that states other numbers changes nothing.

## Readiness reason codes
`PROMPTS_MISSING` (subjects: the missing file names, relative to prompts, all of them), `PROMPTS_INVALID` (subject: the file whose declared version differs from its name, or that does not parse), `ANTHROPIC_KEY_MISSING` (subject `ANTHROPIC_API_KEY`; only when llm.provider is anthropic), `VOYAGE_KEY_MISSING` (subject `VOYAGE_API_KEY`; when embedding.provider is voyage). API: `PromptAssets.tryLoad(root): Either[PromptAssetError, PromptAssets]` (`Missing(files)`, `Invalid(file, why)`), `Readiness.promptProblems(promptsRoot)`, `Readiness.keyProblems(cfg, env)`, `Readiness.requiredVariables(cfg)`, `Readiness.isSet(env, name)` (set and non-empty, the same test AskMain uses), `Readiness.ReasonCodes`, `ReadinessProblem(code, subjects)`. Subjects are file names or variable NAMES only, never a value or a host path.

## LLM timeout parameter
`AnthropicLlm.fromEnvironment(env, timeout: Option[java.time.Duration] = None)`, `AnthropicLlm.forBaseUrl(baseUrl, apiKey, timeout = None)`, `AnthropicLlm.clientForBaseUrl(...)` (test seam, returns the SDK client), `BedrockLlm.client(region, credentials, timeout = None)`, `BedrockLlm.port(region, timeout = None)`. The service passes `Some(Duration.ofMillis(cfg.services.downstream.llmTimeoutMs))`. `AskMain` passes none (SDK default, unchanged). Tests: the SDK client's `options().timeout()` carries the duration (request and read) for Anthropic and Bedrock, and is the SDK default when none is given; a stub server on 127.0.0.1 that holds the request makes a 300 ms client return a failure with no text. Retry policy untouched.

## Benchmark results
- Graph layer and model-layer replay ran inside the final green `sbt check` against the frozen files (hashes above): replay questions=52, planner operation accuracy 94.2% (49/52), resolution and abstention accuracy 94.2% (49/52), claims VERIFIED 90.1% (219/243), replay refused 0; the graph layer passes as in Phase 9. No new recording; recording-v1.jsonl is unchanged.
- Known failure modes: same as Phase 9 (planner misses b37, b38, b44). New in this wave: the DIRECT_COAUTHORS score-component edge case above, and a chosen researcher ID is only checked against the matches of the names in the question (not against hints).
