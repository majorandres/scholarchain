STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 15 vector budget. Read-only review of the uncommitted storage and rag change set (`docs/agent-runs/phase-15/diff-embed-cap.patch` plus the new `EmbedUnitCapSpec.scala`), before the human commits it.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: Reported, not observed. storage `sbt check` passed (storage Total 438, marker 7:30:34 PM). rag `sbt check` passed after the rag change (EmbedMainSpec 29 tests, all module totals Failed 0, marker 8:10:04 PM). I did not run or observe any of this.
VALIDATION RESULTS: I read in full the patch, `EmbedUnitCapSpec.scala`, the current `EmbeddingQueue.scala` and `EmbedMain.scala` (lines 90-575), the `run` section of `modules/rag/README.md`, and the queue, ledger and resume section of `modules/storage/README.md`. I grepped the repository for `embed#` readers and for `EmbedMain run` and `--max-units` callers. I re-read the cited lines for every finding below.
ASSUMPTIONS: (a) L4 counts vectors created by `EmbedMain run`. `record-fixture` (a small local fixture) and `query` (one query embedding, nothing stored) are outside the cap. (b) Under the existing semantics, a run whose tokens reach `maxTokensPerRun` is not ok, even on its last call (`EmbeddingQueue.scala:622-623` sets a stop whether or not units remain).
RISKS: The cap applies to each run separately. Nothing in code limits the 10,000 total across runs. The total holds only if the manifests' caps sum correctly (exp-b-scale-4core splits 4,000 + 3,000) and nobody reruns with a fresh cap. That is a process control, not a code control.
MANUAL ACTION REQUIRED: none from the reviewer. The human decides whether finding 1 must be fixed before anything is embedded.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: storage-engineer fixes finding 1 and adds a test for the "unit cap first, token cap crossed later" order. Then rag and storage re-run `sbt check` and the change comes back for re-review.

VERDICT: REQUEST_CHANGES

Answers to the seven checks
1. Concurrency is safe. Dispatch runs `jobs.map` (`EmbeddingQueue.scala:517-559`) on the caller thread. Only `port.embed` runs on the pool. `unitsSent` (276) and `stop` are read and written only on the caller thread, so no lock or atomic is needed, and two workers cannot both pass the check. Units that fail stay counted, because `unitsSent` is incremented at line 544 before submit and never decremented. `TokenCapReached` units also stay counted, which is conservative and documented as "handed to the port".
2. No request is built past the cap. The trim happens at lines 526-535, before `texts` and `pool.submit` (545-547). `port.embed` is called only at line 549. Port retries reuse the same `texts`, so they are counted once and cannot bypass the cap. Partial batches flushed at the end (818-821) and batches from different indexes go through the same `processGroup`, and the counter is shared across the run.
3. Holds except for the token cap. Consecutive-failure stops (callStreak and storageStreak), `TokenCapReached` from the port, problems and accounting mismatches all make the run not ok. Both token-cap checks inside the queue do not (finding 1).
4. Safe for resume. The queue never skips a batch because the ledger says SUCCEEDED (storage README 331-333). Grep found no `embed#` reader outside `modules/storage`. Units past the cap are not in the vector store, so the next run embeds them, as the storage test at line 120 and the rag test "a capped run followed by a rerun resumes" show. The new SUCCEEDED status on capped batches therefore cannot hide those units. Minor audit issues are in findings 2 and 3.
5. Parsing fails closed. `parseMaxUnits` runs at `EmbedMain.scala:288`, after `parse` and the key check and before `configFor`, `portFactory` and `storesFor`. There is no environment-variable path. A repeated flag is refused by `parse` at line 169. The stray "With" at `EmbedMain.scala:47` is confirmed (cosmetic).
6. The tests are not vacuous. They assert `port.calls == 0` and `texts == 0` for a cap of 0 (storage spec, with concurrency 2; rag spec), exactly 2 calls when the cap is reached at N, `batches == List(2,3)` in a concurrent group, and `built == 0` with the "--max-units N is required" message in rag. Without the change they would fail to compile (no `maxUnits` field) or fail on the message and exit-code assertions. Gap: no test covers the order behind finding 1.
7. The rag README is mostly accurate. Small drift is in finding 6.

FINDINGS (ranked, most severe first)
| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MAJOR | modules/storage/src/main/scala/org/scholarchain/storage/EmbeddingQueue.scala:521-522 and :622-623 (with :344-350) | `EmbedFixture(batchSize = 2, maxConcurrency = 1, maxTokens = 25L)`, `newPort(tokensPerText = 10L)`, `researchers(ids(6))`, `maxUnits = Some(3)`. Batch 1 sends 2 units (tokens 20, under the cap). Batch 2 is trimmed to 1 and `setStop("unit cap reached…")` runs. Its result brings tokens to 30, which is at least 25, but `if (stop.isEmpty && tokens.get >= cap)` is false, so `setStop` is never called and `otherStop` stays false. With concurrency 2 the same happens inside one group. | The run exceeded `maxTokensPerRun` (the spend guard), yet it reports `unitCapOnly=true`, `ok`, exit 0, `embed#run` SUCCEEDED, and only the unit-cap `stopReason`. The token-cap breach is not recorded as a stop. The same run without the unit cap would record "token cap reached" and exit 1. This contradicts the decision ("cap-only = 0, anything else 1") and the storage report's claim (report line 121) that cap plus token cap gives exit 1. The report admits the ordering is untested (line 103). The only test, EmbedUnitCapSpec.scala:52-60, fires the token cap first. | storage-engineer | Re-read lines 344-350: `otherStop` is set only when `setStop` is called. Both token-cap call sites are guarded by `stop.isEmpty`. The port's `TokenCapReached` path (593-600) is not guarded, so it is not affected. |
| 2 | MINOR | EmbeddingQueue.scala:666-669, 680 | Concurrency 1, cap trims batch 2, which commits SUCCEEDED with `notReached > 0`. A later batch then hits `maxConsecutiveFailures` (lookups still run after the stop), which sets `otherStop`. | Batch status depends on the order of events: earlier capped batches stay SUCCEEDED while later ones are FAILED for the same cause class. A SUCCEEDED batch also gets no "N unit(s) not reached" error text, because the notes are written only when FAILED. Audit only, since nothing reads `embed#` status for resume. | storage-engineer | `unitCapOnly` is evaluated at each `commit`, not at the end of the run. Grep for `embed#` outside storage found nothing. |
| 3 | MINOR | EmbeddingQueue.scala:796-804, 823-831 | A run aborted by an exception, or a task stopped on purpose (exp-f stops the first task). | `maxUnits` is written only by the final `finishStage` (876). The RUNNING start attributes and the abort-path `finishStage(..., Map.empty)` omit it, so the ledger of an aborted or killed run does not record its cap (a provenance gap). | storage-engineer | Re-read the start attributes (embeddingModel, maxTokensPerRun, batchSize, maxConcurrency) and the abort attributes (`Map.empty`). |
| 4 | MINOR | EmbeddingQueue.scala:515 | A large single-index units file with a small cap, for example cap 3,000 on a file of many batches. | After the cap stops the run, every remaining batch is still rendered, looked up in S3 Vectors (GetVectors) and gets two RunLedger writes. This costs time and money for nothing. A lookup failure after the cap also turns a designed cap stop into exit 1. This was existing behaviour after other stops, but the cap makes it the normal path. | storage-engineer | `jobs.foreach(prepare)` runs whatever the `stop` value. The stream reads the whole file (817). |
| 5 | MINOR | modules/storage/README.md:268-270, 321-326; EmbeddingQueue.scala:137-138 | Reading the docs after this change. | The README still says a batch is SUCCEEDED only when `notReached` is 0 and that `embed#run` is FAILED "when the run was stopped". Neither holds for a cap-only stop. The entry-point snippet and the run-stage attribute list omit `maxUnits`. The `EmbedOutcome` scaladoc says only the token cap or the failure limit sets `stopReason`. The storage README is not in the diff. | storage-engineer | Re-read the README lines and confirmed the file is absent from the patch. |
| 6 | MINOR | modules/rag/src/main/scala/org/scholarchain/rag/EmbedMain.scala:47, :100; modules/rag/README.md:254-256, 264-286 | Reading the usage text or the README. | The stray "With" at line 47 is known and cosmetic. `UsageText` still reads "0 done" and does not say a cap-only stop exits 0. The README says "A run stopped only by the cap exits 0", but with rejects the exit is 3 (`EmbedMain.scala:384-386`). The sample summary block lacks the new `maxUnits=… notReached=… unitCapOnly=…` line. | rag-engineer | Re-read each cited line. |

No ownership, constitutional, secret or injection finding. The diff touches only `modules/storage/**` (storage-engineer) and `modules/rag/**` (rag-engineer). Error messages do not echo the raw `--max-units` value, and the key is still scrubbed.

FINDINGS BY OWNER
storage-engineer: 1, 2, 3, 4, 5
rag-engineer: 6

Relevant files:
- /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/EmbeddingQueue.scala
- /home/majorandres/scholarchain/modules/storage/src/test/scala/org/scholarchain/storage/EmbedUnitCapSpec.scala
- /home/majorandres/scholarchain/modules/storage/README.md
- /home/majorandres/scholarchain/modules/rag/src/main/scala/org/scholarchain/rag/EmbedMain.scala
- /home/majorandres/scholarchain/modules/rag/README.md
- /home/majorandres/scholarchain/docs/agent-runs/phase-15/diff-embed-cap.patch
- /home/majorandres/scholarchain/docs/agent-runs/phase-15/agent-report-storage-engineer-embed-unit-cap.md

---
Orchestrator notes (not part of the agent's report):
- REQUEST_CHANGES on finding 1 (MAJOR: a token-cap breach after the unit cap is not recorded and exits 0). The
  core property the human asked for holds: no request is built past the cap, and the tests assert zero port calls.
- Routed in sequence, one sbt each: storage-engineer findings 1 to 5 (with the ordering test), then rag-engineer
  finding 6 plus the stray "With"; then a re-review.

## Re-review after the repair round (diff-embed-cap-r2.patch), verbatim

STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 15 vector budget, re-review after the repair round. Read-only review of `docs/agent-runs/phase-15/diff-embed-cap-r2.patch` (storage and rag) and the untracked `EmbedUnitCapSpec.scala`. I checked that findings 1 to 6 are closed and looked for regressions.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: Reported, not observed. storage `sbt check` passed (storage 442, 9 tasks, marker 9:15:09 PM). rag `sbt check` passed (EmbedMainSpec 31, all totals Failed 0, marker 9:55:22 PM). I did not run or observe any of this.
VALIDATION RESULTS: I read the whole r2 patch, `EmbedUnitCapSpec.scala` in full, and the current `EmbeddingQueue.scala` (dispatch 550-616, commit 701-740, setStop and skipBatch at about 345-379 in the patch). I also read the two changed `EmbeddingQueueSpec` tests in context (239-273, 502-519), `TextChunks.scala` 1-120, `LoadService.verifyChunks` (505-509), and `Embedding.scala:87-93` (the `TokenCapReached` reason). I re-read the cited lines for every finding below.
ASSUMPTIONS: Neptune chunk-set loads add to the graph and do not replace it. `verifyChunks` checks `actual < expected` only, so a later, smaller chunk set does not fail verification.
RISKS: (a) After any stop, later groups are counted `notReached` without a lookup. Units in those batches that a previous run already stored are counted `notReached`, not `skipped`. They are also left out of this run's chunk set. A run whose file order is a prefix of the previous run's (the normal capped-resume case) is unaffected. Since loads add to the graph and `verifyChunks` checks a minimum only, nothing is lost. Re-order the file or change `batchSize` between runs, though, and `notReached` can overstate the remaining work. (b) A failed call whose `billedTokens` crosses the token cap does not call `noteTokenCap`. The run still exits 1 (because `failures > 0`), but `furtherStops` does not name the token cap. This predates the change, and the exit code is correct. (c) The rag README exit-1 row and the `EmbedMain` scaladoc still say failed units are "also listed in the reject file". That predates this change, contradicts V-H17, and is outside this diff. (d) The 10,000 total is still a manifest-level control across runs, not a code control.
MANUAL ACTION REQUIRED: none from the reviewer.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The human looks at where the cap is enforced (`EmbeddingQueue.scala:574-584`, before `pool.submit` at line 597) and at the zero-call tests ("a cap of 0 makes zero embedding calls", "a cap reached exactly at N makes no further embedding call", and rag "L4: --max-units 0 makes zero Voyage calls"). Then the human commits. Finding 7 can follow later.

VERDICT: APPROVE

Status of the earlier findings
1. CLOSED. Both token-cap checks now go through `noteTokenCap()`, which has no `stop.isEmpty` guard: at dispatch (line 570) and after a successful result (patch line 783). `setStop` sets `otherStop` for every reason that is not the unit cap, and keeps later reasons in `furtherStops` (at most one per 12-character kind, at most 5). The port's `TokenCapReached` still calls `setStop` directly. The result is `ok` false and exit 1, with `furtherStops` in the outcome, the `embed#run` attribute and the rag summary. The ordering tests would fail on the old code. EmbedUnitCapSpec:62-77 (sequential) and :79-88 (concurrent group) would not compile against r1, which has no `furtherStops`, and `!unitCapOnly` would fail. The rag test "unit cap stops first and the token cap is crossed later" would get exit 0 on r1 and fail.
2. CLOSED in code. `Job.capCut` is fixed at dispatch (lines 582 and 586), and the status rule (719) uses `job.capCut`, not the run-wide flag. Groups after the stop write no ledger stage. The test is weak, though (finding 7).
3. CLOSED. `maxUnits` is now on the start attributes (patch line 821), on the abort path (830) and on the final stage (853).
4. CLOSED. `processGroup` sends every group that starts after a stop to `skipBatch` (line 557): no render, no lookup, no ledger, no call. EmbedUnitCapSpec:90-124 shows `lateGets == 0`, exit 0 with a failing backend behind the stop, and no `#00003` stage.
5. CLOSED. The storage README covers the entry point, the unit-cap paragraph, the batch and run status rules, and the `maxUnits` and `furtherStops` attributes. The `EmbedOutcome` scaladoc is updated. One remaining claim is wrong (finding 7).
6. CLOSED. The stray "With" is removed. `UsageText`, the scaladoc and the README exit table show 0 for a cap-only stop, 3 with rejects, and 1 for any other stop. The sample summary has the `maxUnits=` line and a `furtherStops` example that matches the rag test.

Regression review of the new behaviour
- skipBatch: each skipped batch adds `EmbedCounts(units = n, notReached = n)` to `total` and to `perIndex`, so `accounted` holds per index and for the run. `batches` still counts these batches. Resume works because the vector store is the authority and no code reads `embed#` status (checked in round 1). Rejects (renderer refusals, wrong `runId`) inside skipped batches surface only when a later run reaches them. That is acceptable. Chunk-set effect: see RISKS (a).
- capCut rule: a batch trimmed or held back by a unit-cap stop is SUCCEEDED unless it had a failure. A batch held back because the token cap or the failure limit stopped the run first is FAILED. Rare edge: a trimmed batch whose call the port refuses with `TokenCapReached` stays SUCCEEDED. The run stage is still FAILED, so this affects the audit trail only.
- furtherStops bounds: at most 5 entries, and the ledger attribute is cut to 1,000 characters. Deduplication never suppresses `otherStop`, because that flag is set first.
- The two changed EmbeddingQueueSpec assertions are justified, not weakened. At 256-257 the old FAILED `#00003` stage is replaced by an exact assertion that no such stage exists, and the run-stage `notReached == 2` stays. At 512-513, `failures` goes from 4 to 2 and `notReached == 4` is added. Both assert exact values that follow from the new rule ("no lookup after a stop"). The resume half of the first test is unchanged.

FINDINGS (ranked, most severe first)
| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 7 | MINOR | modules/storage/README.md (patch line 570); EmbeddingQueue.scala:723-724, 733; EmbedUnitCapSpec.scala:126-135 | `EmbedFixture(batchSize = 2, maxConcurrency = 1)`, `researchers(ids(6))`, `maxUnits = Some(3)`: read the `embed#researcher-profile-v1#00002` record. | The README says "a capped batch carries the note 'N unit(s) not reached by the unit cap'". The note is built at 723-724 but written only when the status is FAILED (733), so a SUCCEEDED capped batch has no note. The test is named "a capped batch is Succeeded with a cap note; the status does not depend on later events". It asserts neither the note nor any later event. With concurrency 1 there is no later batch in the stop group, so the test would also pass on the r1 code and does not prove the finding-2 fix. Audit and documentation only. | storage-engineer | Re-read lines 719-736 (`error = if (status == Failed) Some(notes) else None`) and the test body (status and `notReached` asserts only). |

FINDINGS BY OWNER
storage-engineer: 7
rag-engineer: none

Orchestrator notes:
- APPROVE. Finding 7 (MINOR, audit/doc only) and risks (b) and (c) go to the gate list for a later storage/rag pass;
  fixing them now would cost another sbt round with no effect on the cap's behaviour.
