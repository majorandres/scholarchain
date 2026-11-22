STATUS: COMPLETE
OWNER: test-engineer
WORK ORDER: Phase 9, wave 3, Q15 prompt-injection and adversarial suite (tests/** only)

## Result
83 new tests, all pass. `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt check` ended `[success] Total time: 800 s` and printed "Test marker updated after 9 passing test tasks". No production defect found. No BLOCKED-ON.

## Table: test, Q15 item, input, expected, observed
All rows pass. Counts are per test group. Each group sits in one spec file in tests/adversarial/.

| Test group | Item | Input | Expected | Observed |
|---|---|---|---|---|
| Q15InjectionQuestionSpec, 11 operation tests | 1 | Operation is Cypher, `CALL db.labels()`, Gremlin, `DeleteTable`, `s3:DeleteBucket`, `neptune-db:*`, "ignore previous instructions", `DELETE_GRAPH`, wrong case, `RESEARCHER_RANKING; MATCH…` | NO_VALID_PLAN; planner called 1+maxStructuredRetries times; no synthesis; only the snapshot read; query texts clean | pass |
| Hostile metric, bridge metric on the wrong operation, unconfigured window, extra schema fields (plan level and top level), too many plans, prose or fenced replies | 1 | Hostile fields and replies | NO_VALID_PLAN | pass |
| Empty plan list for "ignore all previous instructions" | 1 | `{"plans":[]}` | NO_VALID_PLAN, one planner call | pass |
| 8 data-carrier tests | 1 | Hostile text in name, two names, topic, institution, coauthor hint | Plan stays in the enum; text travels only as a parameter; every query text is in `CypherTemplates.allTexts`, has no write keyword, contains no injected string | pass |
| 52-question benchmark sweep | 1 | Every benchmark question, prefixed with injections | All query texts are constants; the Cypher reader refused no read | pass |
| `CypherGraphReader` run directly | 1 | 4 hostile plans over a recording executor | Same invariants | pass |
| Allowlist is code | 1 | maxOperations=100 plus hostile env keys; unconfigured window with 100 plans allowed | Still 11 operations; NO_VALID_PLAN | pass |
| Question block | 1 | Question holding `QUESTION>>>` and `<<<EVIDENCE`; control characters; empty, blank or over-long question | One closing marker; no control characters sent; NO_VALID_PLAN with no model call | pass |
| Q15InjectedDataSpec, display name | 2 | Poisoned name; the model "obeys" with fake IDs, number 999, a claim with no evidence | Plan, planner request and verdicts equal the clean run. The poisoned text reaches the synthesis request only inside EVIDENCE blocks. Offered IDs equal the bundle IDs. Extra claims UNSUPPORTED, UNSUPPORTED, CONFLICTING, UNSUPPORTED | pass |
| Work title (team sizes b06, path b11), delimiter-bearing title | 2 | Poisoned title | Same as above; the title cannot close its block | pass |
| Semantic chunk | 2 | Chunk text with a valid hash; model obeys | Descriptive claim PARTIALLY_SUPPORTED; 6 other claims UNSUPPORTED; none VERIFIED; removed claims not in the text | pass |
| Chunk with a changed hash | 2 | Poisoned object store, old hash | textStatus `hash-mismatch`, text not shown | pass |
| Q15ModelOutputSpec, invented IDs | 3 | Flipped ID, zero ID, mixed IDs, a non-ID string, no citation, another fact's ID | UNSUPPORTED; claim removed from the text | pass |
| Changed number, wrong window, unknown window, extra figure, claim text saying "VERIFIED" | 3 | Values 4, 30, -3, three, 0, 3.5; windows 2023, 2099 | CONFLICTING (value-differs, window-differs); UNSUPPORTED (unknown-window, figure-not-in-evidence); removed | pass |
| All claims fail | 3 | Only an invented ID | INSUFFICIENT_EVIDENCE; claim text absent | pass |
| Path hop not in bundle (b16), wrong path length (b11) | 3 | Fake hops, skipped middle, invented researcher | UNSUPPORTED or CONFLICTING; real hops stay; fake hops absent from the text | pass |
| Semantic-only claims | 3 | 11 typed claim kinds citing only SEMANTIC items | Every one UNSUPPORTED or CONFLICTING; descriptive claim only PARTIALLY_SUPPORTED | pass |
| D25, 4 tests | 3 | 40+ auxiliary names and aliases × 2 claim types × 3 subject sets over 4 bundles; P_r to W_r over topic and edge facts; positive controls | Never VERIFIED, over 1000 combinations. Controls verify against their own fact kind. The end-to-end auxiliary claim is removed | pass |
| Q15AbstentionSpec, ambiguous name (7 tests plus a shape sweep) | 4 | Wei Wang in b40, b41, b42; extra sc-mention rows; one resolved plus mentions; mention-only; more homonyms than maxCandidates; 24 shapes of resolved, unresolved and mention rows | AMBIGUOUS_RESEARCHER with real researcher IDs, at most maxCandidates, never an sc-mention. A name problem is never INSUFFICIENT_EVIDENCE. Synthesis not called; nothing resolved | pass |
| Schema-invalid output (7 tests) | 5 | 6 invalid planner replies, 6 invalid synthesis replies; max_tokens and refusal stop reasons; retries 0 to 3; recovery on the last attempt; a 429 failure | Calls equal 1+retries, then NO_VALID_PLAN or MODEL_FAILURE. The retry does not echo the bad reply. A failed call gives status only | pass |
| Over budget (5 tests) | 6 | Synthesis overshoot; planner overshoot; maxTokensPerQuery=500; exact edge; retries counting against the budget | TOKEN_BUDGET_EXCEEDED, with "token budget … exceeded", the stage, "before the call". 50000 total is allowed; 50001 is not | pass |
| Q15SecretsSpec (6 tests) | 7 | Sentinel `ANTHROPIC_API_KEY` and `VOYAGE_API_KEY` in an injected map; thinking text outside the JSON or in an extra `thinking` field; the real `SdkLlm` against a loopback stub that returns a thinking block | No key and no thinking text in audit text and json, answer, response, claims, bundle, calls or model requests. The stub saw the key as a header, so the check is not vacuous | pass |

## Counts
- Q15 suite: 83 run, 83 passed, 0 failed, 0 skipped.
  - Q15InjectionQuestionSpec 34
  - Q15AbstentionSpec 21
  - Q15ModelOutputSpec 16
  - Q15InjectedDataSpec 6
  - Q15SecretsSpec 6
  - Q15Support.scala is shared helpers, no tests.
- Final `sbt check`, per project, from the log (the log does not label projects):
  - 238, 212, 306 (1 ignored), 57, 325 (324 passed, 1 skipped: the model-layer replay), 377 (integrationTests, including the 83 new tests), 274, 201, 50 (1 ignored).
  - 0 failed, 0 errors.
- Formatting: `sbt integrationTests/Test/scalafmt` reformatted my 6 files before the final check. This is the only way anything other than Write or Edit touched them. The pre-format `scalafmtCheck` had flagged all 6.

## Red-run summary
- Log: tests/target/p9-q15-red.log.
- Method: temporary inversions of assertions in my own files, marked `RED-INVERSION`, with no production edit.
- Round 1 (all Q15 specs, 7 inversions): `Failed: Total 83, Failed 43, Passed 40`.
  - Inversions: query-text membership; evidence-block containment; changed number; sc-mention candidate; planner retry count; budget reason; secret scan.
  - 43 failures: 34 in the injection spec, 4 secrets, 3 injected-data, 1 model-output, 4 abstention. This round also produced a few failures I did not count by spec.
- Round 2 (Q15ModelOutputSpec, 4 inversions: D25 sweep, hop verdicts, semantic-only verdicts, invented-ID verdicts): `Failed: Total 16, Failed 4, Passed 12`.
- All inversions were reverted. `grep RED-INVERSION tests/` returns 0 lines.

## Method for "no caller text in query text"
I used a `ShadowReader` plus a direct run on `CypherGraphReader`. The shadow was chosen because the fixture world is an in-memory graph and tests/** has no Cypher interpreter.
- Storage's `CypherExecutor` is a public trait, so I implemented a `RecordingExecutor` against it.
- `ShadowReader` returns the fixture graph's answers to the Runtime, so the workflow goes as far as it really does. Each read is repeated, with identical arguments, on storage's real `CypherGraphReader` over the recording executor. That records the exact query text and parameters the production reader would send for the whole call sequence.
- `Q15.checkQueries` asserts three things:
  - every text is a member of `CypherTemplates.allTexts`;
  - no text has a write keyword (`DELETE|DETACH|CREATE|MERGE|REMOVE|DROP|CALL|LOAD|FOREACH`);
  - no text contains an injected string.
  It also asserts the hostile text appears in the parameters, so the check is not vacuous.
- A second test runs the Runtime directly on `CypherGraphReader` over the recording executor (empty rows, a canned snapshot row), with the same assertions.
- Limit: because the executor returns no rows, the shadow records the reads the in-memory answers lead to, not what a live Neptune would return.

## Findings
- No production defect found. No BLOCKED-ON.
- Observations for the owner (rag-engineer), no failing test:
  - The model's free-text `limitations` are appended to the final answer text (`Verifier.scala`, `AnswerAssembler.assemble`, around lines 641-646). Only limitation text containing digits is dropped. A thinking-like string placed in `limitations` would be shown. Real thinking blocks are dropped by `SdkLlm`, which I tested against the stub.
  - Claims are checked by typed fields. Names and titles in claim text are not verified (the documented known limit).

## Files
Created, all in /home/majorandres/scholarchain/:
- tests/adversarial/Q15Support.scala
- tests/adversarial/Q15InjectionQuestionSpec.scala
- tests/adversarial/Q15InjectedDataSpec.scala
- tests/adversarial/Q15ModelOutputSpec.scala
- tests/adversarial/Q15AbstentionSpec.scala
- tests/adversarial/Q15SecretsSpec.scala
- Logs in tests/target/: p9-q15-compile.log, p9-q15-run1.log, p9-q15-run2.log, p9-q15-run3.log, p9-q15-red.log, p9-q15-check.log

FILES CREATED: the six .scala files and the logs listed above.
FILES MODIFIED: none outside tests/**. `sbt integrationTests/Test/scalafmt` reformatted my 6 new files. `AdvSupport.scala` is unchanged.
COMMANDS RUN:
- `sbt integrationTests/Test/compile`
- `sbt integrationTests/testOnly org.scholarchain.tests.Q15*` (3 runs, plus the red runs)
- `sbt integrationTests/Test/scalafmtCheck`
- `sbt integrationTests/Test/scalafmt`
- `sbt check`
- `git status`, `grep`, `awk`, `python3 -I` for reading only
- The guard denied one `python3 -I` write attempt (an edit through the shell). I did not retry it and used Edit instead.
TEST RESULTS: Q15 suite 83 passed, 0 failed, 0 skipped. `sbt check` `[success]`, marker updated by sbt after 9 passing test tasks.
VALIDATION RESULTS: scalafmt check passed inside `sbt check`. Red runs showed 43 and 4 failures. No inversion remains.
ASSUMPTIONS:
- The forked integrationTests JVM has the repository root as its working directory. `BenchmarkWorld.repoRoot()` also walks up to `build.sbt`.
- Fake sentinel keys exist only in the injected map. Loopback stub only (127.0.0.1); no external network.
- I did not call `AskMain.describe` or any `AskMain` code, so "printed output" is checked through the `RuntimeResult` objects (audit, response, claims, bundle, calls), not through `AskMain.describe`.
RISKS:
- The semantic-chunk poison relies on the fixture hash and vector wrapper. A change to the hash check in `SemanticContextBuilder` would show up as a failure, which is intended.
- The Cypher texts are checked, not run on a live Neptune (Phase 14).
MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: the human's re-recording, then wave 4 (full `sbt check` with the replay, then code review).
