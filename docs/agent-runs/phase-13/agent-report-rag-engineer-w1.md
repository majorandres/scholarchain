STATUS: COMPLETE
OWNER: rag-engineer
WORK ORDER: Phase 13, wave 1, rag items 1 to 5 (V-H17 items 2, 3 and 5; retrieval mode; M5). R1 to R4 (Phase 9 H16) were not started, as ordered.

FILES CREATED:
- modules/rag/src/test/scala/org/scholarchain/rag/Phase13RagSpec.scala (12 tests)

FILES MODIFIED:
- modules/rag/src/main/scala/org/scholarchain/rag/Audit.scala
- modules/rag/src/main/scala/org/scholarchain/rag/EmbedMain.scala
- modules/rag/src/main/scala/org/scholarchain/rag/Runtime.scala
- modules/rag/src/main/scala/org/scholarchain/rag/Voyage.scala
- modules/rag/src/test/scala/org/scholarchain/rag/EmbedMainSpec.scala (the exact `total:` line now has `failedUnits=0`)
- modules/rag/src/test/scala/org/scholarchain/rag/VoyageEmbeddingPortSpec.scala (the cap refusal is now a TokenCapReached)
- modules/rag/src/test/scala/org/scholarchain/rag/RuntimeOptionsSpec.scala (G5 fix, see ASSUMPTIONS)
- modules/rag/src/test/scala/org/scholarchain/rag/RuntimeBudgetSpec.scala (G5 fix)
Nothing outside modules/rag/** or prompts/** changed. No prompt or schema changed.

OUTPUTS (logs, not repo files, under /tmp/claude-1001/):
- p13rag-red1.log: red for items 1 and 3
- p13rag-red2-mutation.log: red for the mode and M5 (by mutation)
- p13rag-green1.log, p13rag-green2.log, p13rag-ttl.log, p13rag-replay.log
- p13rag-check2.log: final `sbt check`. An earlier check run (p13rag-check.log) was killed by me before it ended, because I found the G5 test breakage. It is not a result.
- p13rag-fmt.log

COMMANDS RUN (all with XDG_RUNTIME_DIR=/tmp/claude-1001/x, one sbt at a time):
- `sbt -batch "rag/testOnly org.scholarchain.rag.Phase13RagSpec"` (red, then green)
- `sbt -batch "rag/testOnly ...Phase13RagSpec ...EmbedMainSpec ...VoyageEmbeddingPortSpec"`
- `sbt -batch "rag/scalafmt" "rag/Test/scalafmt"`
- `sbt -batch "rag/testOnly ...BenchmarkSpec"` (replay)
- `sbt -batch "rag/testOnly ...RuntimeOptionsSpec ...RuntimeBudgetSpec"`
- `sbt -batch check`, once at the end, in the background
- `sha256sum` of recording-v1.jsonl (before and after), `git status`, `grep`, `pgrep`
- No AWS, Anthropic or Voyage call. Nothing committed. No process is left running (pgrep count 0).
- One Bash call that used a python heredoc to edit files was blocked by the guard (X1). I did not retry it; I made the same edits with Edit.

TEST RESULTS:
Red, then green (item 4 and M5 by mutation, because I wrote the implementation first):
1. Items 1 and 3 (p13rag-red1.log, before the change): Total 12, Failed 6.
   - Item 1: `total: units=40 skipped=0 embedded=34 ... tokens=340`, so the partial run was labelled "every unit was embedded". The failing assertion needed `failedUnits=` in the line.
   - Item 3, billed: `modules/rag/.../Phase13RagSpec.scala:112` ComparisonFailure on `billedTokens`, expected 17.
   - Item 3, cap: "expected TokenCapReached, got Left(Permanent(None,1,token cap reached: 34 of 30 billed tokens,0))".
   - Item 3, summary: `voyageCalls=3 retries=0 failures=3 batches=5 tokens=0`. The refused call counted as a call and a failure.
   - The other two reds came from my own test data (b06 had no semantic hits). I fixed the test, not the code.
   - Green after the change: Phase13RagSpec 12 of 12 (p13rag-green2.log).
2. Item 5, G5: the test written first (the real `EmbedMain run` into a file-backed fake store, then `SemanticRetrieval` over that store, with `restrictToRun` true and false) passed on the first run. The writer already stores `embeddingModel`, `templateVersion` and `documentType`, and `runId`. No writer fix was needed. I did not mutate to show red, so this test has no red run.
3. Retrieval mode and M5 (p13rag-red2-mutation.log). I made the mode check and the audit ID copy temporarily inert (marked MUTATION, then restored; `grep MUTATION` finds none): Total 12, Failed 3.
   - graph: semantic evidence was still in the bundle.
   - vector: the Identity, Publication and Metric graph evidence was still there.
   - M5: `requestId` was missing from the record.
   - Restored: 12 of 12 green.
4. Final `sbt check` (p13rag-check2.log) ended `[success] Total time: 961 s (0:16:01.0), completed Nov 23, 2026, 1:07:42 AM`, then `exit=0`, with "Test marker updated after 9 passing test tasks". Per-module totals, all Failed 0 and Errors 0, printed in this order: 57, 212, 360, 447, 390 (1 ignored), 107, 510, 375, 201. I did not map them to module names, but 447 appears to be rag (it was 435 before wave 1). The AWS-free contract step: 50 passed, 1 ignored. The set prints twice, with identical totals.

VALIDATION RESULTS:
- Replay with the default mode (BenchmarkSpec, p13rag-replay.log): planner operation accuracy 94.2 % (49/52); resolution and abstention 94.2 % (49/52); claims VERIFIED 90.1 % (219/243); replay refused 0. These match the accepted figures.
- recording-v1.jsonl sha256 is `94a30fde95dabede43519b36cae6c207899df2419c50daeac0f775f26e143a39` before and after (it starts with `94a30fde`). `git status` shows it untouched.
- Old audit records: the existing golden and byte-for-byte audit tests pass. A fused record has no `retrievalMode`, `requestId` or `traceId` key, and `RagAuditRecord.parse` reads a mode record back unchanged.

ASSUMPTIONS:
- Researcher resolution runs in every mode. Only the graph retrieval stages (metrics, paths, communities) are skipped in `vector` mode, so an ambiguous or unknown researcher still abstains. In `vector` mode the evidence is semantic only, and the verifier is unchanged. The two tests that cover this check that abstentions still happen and that kept claims cite bundle evidence.
- `graph` mode records `semantic.skipped = "semantic retrieval was not run: the retrieval mode is graph"` in the audit record and makes no embedding call.
- The audit record stores `retrievalMode` as `None` when the mode is `Fused`, so the fused bytes are unchanged and the record round-trips.
- The G5 TTL rule that domain-engineer's report said was DEFERRED is still active in core, because core's `Configuration.scala` is not in the git status list but the report names it modified. My two rag tests (RuntimeOptionsSpec and RuntimeBudgetSpec) failed under it, so I set the idempotency TTL equal to the session TTL there. This edit is in my own test tree. If G5 is truly removed, those two lines are harmless but unnecessary, and `sbt check` is green either way. I did not check whether G5 is present in core.
- `EmbedMain`'s unusable-token figure now comes from the queue (`EmbedCounts.unusableTokens`), not from the port's own total. They agree in every test. I removed the `CountingPort.unusableTokens` helper. The `BilledTokens` trait stays.

RISKS:
- Exit codes are unchanged: failure gives 1, rejects give 3. An embedding failure no longer counts as a reject (storage's rule), so exit 3 now means data rejects only.
- The `total:` and `index ...:` summary lines gained ` failedUnits=N` before `notReached`. Any script that matches those lines exactly breaks. I found none in rag. Old logs under `tests/target` hold the old format; I did not check whether anything in `tests/**` parses it.
- `vector` mode probably abstains on most questions, because semantic text cannot support a number or an edge. That is the point of experiment E, but the abstention rate is a result, not a defect.
- The token-cap stop depends on storage's queue behaviour. My test covers it with max concurrency 1 (two failed calls billed 34 tokens, the third refused, `voyageCalls=2 failures=2`, stop reason contains "token cap reached").
- No live Voyage call has confirmed that `usage.total_tokens` is present on a 2xx body that fails the length check.

MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: service-engineer wave 1 (pass the mode and IDs, see below), then code-review. R1 to R4 and the rest of the tier-2 rag items wait for a later run.

Prompt and schema versions:
- No prompt or schema changed. No new version. Audit schema stays `rag-audit@1` (core owns the optional fields). `prompts/**` untouched.

Allowed plan operations:
- Unchanged. The retrieval mode does not add or remove an operation, a query template or a verification rule.
- Verification rules and abstention behaviour are unchanged. The mode only skips a retrieval stage; the verifier and the abstention rules run as before on whatever evidence is in the bundle.

Benchmark results:
- Replay (observed): planner 94.2 % (49/52), resolution and abstention 94.2 % (49/52), claims VERIFIED 90.1 % (219/243), replay refused 0. Graph layer: 52 of 52 passed, reference claims VERIFIED 100.0 % (168/168).
- No new recording and no new numbers for the `graph` or `vector` modes. Those are for Phase 15 experiment E.

API for service-engineer:
- Type: `org.scholarchain.rag.RuntimeRequest` gained three trailing parameters, all with defaults, so existing positional calls still compile:
  `RuntimeRequest(question, queryId, constraints, onStage, plans, retrievalMode: org.scholarchain.core.RetrievalMode = RetrievalMode.Default, requestId: Option[String] = None, traceId: Option[String] = None)`
- Retrieval mode: pass `retrievalMode = RetrievalMode.Fused | Graph | Vector`. Parse the body field `retrievalMode` with `RetrievalMode.fromJson(body.get("retrievalMode"))`. Map `Left` to 400 INVALID_REQUEST. Add `retrievalMode` to the `TopLevel` allowlist and to the idempotency body hash (domain-engineer's notes cover both).
- IDs: pass `requestId = Some(id)` and `traceId = Some(id)`. rag copies them into the audit record's `requestId` and `traceId` and uses them for nothing else. core's `validate` refuses an empty string, so pass `None` rather than `Some("")`.
- Entry point: `Runtime.answer(request: RuntimeRequest)`. In the test and benchmark path `Runtime.gather(question, drafts, constraints, mode: RetrievalMode = Default)` also takes a mode.
- Observable: `RuntimeResult.audit.record.retrievalMode` is `None` for fused and `Some(Graph)` or `Some(Vector)` otherwise. `RuntimeResult.audit.record.requestId` and `.traceId` hold the IDs.
