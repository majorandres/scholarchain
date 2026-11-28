STATUS: BLOCKED-ON
OWNER: storage-engineer
WORK ORDER: Phase 15 vector budget: per-run cap on units embedded (L4, 10,000 total)
FILES CREATED:
- /home/majorandres/scholarchain/modules/storage/src/test/scala/org/scholarchain/storage/EmbedUnitCapSpec.scala
FILES MODIFIED:
- /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/EmbeddingQueue.scala
- /home/majorandres/scholarchain/modules/storage/src/test/scala/org/scholarchain/storage/EmbedFixture.scala (run() gained a `maxUnits: Option[Int] = None` parameter)
COMMANDS RUN: grep and sed for inspection; `sbt fmt`; `sbt check` once with XDG_RUNTIME_DIR=/tmp/claude-1001; `git status --short`. I did not run AWS commands. I did not touch the marker.
TEST RESULTS: per the orchestrator's reading of the sbt log (I did not see these lines myself, because my session dropped): 9 passing test tasks, storage Total 436 (Failed 0, Ignored 1), "Test marker updated after 9 passing test tasks", [success] Total time 1152 s. I did not rerun sbt.
VALIDATION RESULTS: `sbt fmt` ran [success]. scalafmt reformatted EmbeddingQueue.scala after my edits.
ASSUMPTIONS:
- Skipped units do not count against the cap. The budget is about Voyage spend and vectors written, and skipped units cost neither.
- Units sent to Voyage that then fail do count against the cap, because the spend was risked.
- A stop caused by the cap exits 1, like any other stop. See RISKS.
RISKS:
- No unit cap existed. The only existing limits are the token cap `embedding.maxTokensPerRun` (checked before each call, but it can overshoot by one call per concurrent slot, so it is not a unit cap) and `maxConsecutiveFailures`.
- Until rag wires the flag, the real worker run cannot use the cap. The queue API has it, but `EmbedMain` never passes it.
- A capped run exits 1 with `stopReason` "unit cap reached" and `notReached>0`. experiment-engineer must treat exit 1 plus that reason as the expected outcome of a capped run. If you want exit 0 for a deliberate cap, that is a small follow-up to `EmbedOutcome.ok`, and it is mine to do.
- Selection order is input order. Units are buffered per index, in file order within an index. A batch is dispatched when it fills, and partial batches are flushed in index first-seen order. So across indexes the "first N" is not strictly file order. A Phase 14-style units file with many indexes could therefore spend the budget on whichever index fills first. For a deterministic per-document-type budget, pass a units file that holds only one index (K1 used `$UNITS` for collaboration-community only).
MANUAL ACTION REQUIRED: Human or orchestrator routes the rag wiring below, then ratifies the manifests.
BLOCKED-ON OWNER: rag-engineer
BLOCKED-ON EVIDENCE: /home/majorandres/scholarchain/modules/rag/src/main/scala/org/scholarchain/rag/EmbedMain.scala. The `run` command takes only `--units`, `--fake-store`, `--progress`: `Valued` at line 130 and `Flags` at line 136. It builds `EmbedOptions(runId, units, maxConsecutiveFailures = ...)` at line 352 without a cap. The cap enforcement itself is done and lives in storage.
NEXT GATE: rag-engineer adds `--max-units N` to `EmbedMain run`. It should be required, or fail closed when absent in the real worker, parsed as a non-negative Int and passed as `maxUnits = Some(n)`. It should also print `maxUnits=` in the run summary and add an EmbedMainSpec test. Then run `sbt check`, then code-reviewer.

1. Where the run is invoked today
- The Phase 14 worker ran `EmbedMain run --units <uri>`. In runbook step 7 (docs/agent-runs/phase-14/runbook-2026-11-25.md, around lines 136-141), the container override is `command:["run","--units",$u]` on container `worker`.
- EmbedMain is in modules/rag (EmbedMain.scala:76, `runUnits` at :326, queue construction at :339).
- The queue and worker logic is in modules/storage `EmbeddingQueue.scala`. It prints `voyageCalls` at EmbedMain.scala:389.

2. Existing cap
- None for units, vectors or batches.
- The token cap is checked at dispatch, before the call, but it can overshoot.
- No existing test covers a unit cap. I added one.

3. New cap, in storage (the owning module for the queue)
- API: `EmbedOptions.maxUnits: Option[Int] = None` (EmbeddingQueue.scala:131), mirrored on `EmbedOutcome.maxUnits` (:151). `None` means no cap. `Some(0)` means zero calls. A negative value throws `MalformedItem` at :769-770, before anything runs.
- Enforcement is in `processGroup`'s dispatch loop, with the unit-cap block at roughly lines 504-512, before `pool.submit` (:525) and `port.embed` (:527). The counter `unitsSent` is declared at :265 and incremented at :522, immediately before the request texts are built and submitted.
- Logic: `left = max(0, maxUnits - unitsSent)`. If `left < job.toEmbed.size`, the batch is trimmed to `take(left)` and the surplus is added to `notReached`. The run stop reason is set to "unit cap reached: maxUnits=N units sent to the embedding port".
- A trimmed batch with `left > 0` is sent with exactly `left` units. With `left == 0`, `toEmbed` is empty, so the job is marked NotSent and there is no call.
- Every later job sees `stop` set and is counted `notReached` without a call.
- So a 128-unit batch can never overshoot, and no Voyage request is built once the cap is hit.
- Skipped units are filtered earlier, in `prepare`, so they never reach the cap.
- The run summary shows it three ways: the ledger `embed#run` attribute `maxUnits=N`, `stopReason`, and the `notReached` count. The cap is also on `EmbedOutcome.maxUnits`, which EmbedMain can print.

4. Tests in EmbedUnitCapSpec.scala
Each test uses the counting FakeEmbeddingPort (`calls`, `texts`, `batches`, `embeddedTexts`). Without the change they would not compile, and the behavior would not exist.
- Cap reached exactly at N: batch 2, cap 4, 6 units. Expect 2 calls, 4 texts, the first 4 units embedded, notReached 2, stopReason "unit cap reached", exit 1, ledger attribute `maxUnits=4`.
- Cap 0: zero calls, zero texts, notReached 5.
- Input below cap (100 vs 5 units): 3 calls, all written, ok.
- Input exactly N: ok, no stop.
- Batch of 128, 300 units, cap 100: exactly 1 call with batch size 100, notReached 200. This proves the no-overshoot trim.
- Concurrent group (batch 3, concurrency 4, 12 units, cap 5): 5 texts in total, batches [2,3].
- Skipped units don't count: first run with cap 2, then a rerun with cap 2 skips R1 and R2 and embeds R3 and R4 only.
- Negative cap: refused with `MalformedItem`, 0 calls.
- `None` leaves behavior unchanged.

5. Flag and command shape (needs rag wiring first)
- Proposed flag: `--max-units N`, an integer of 0 or more. The environment variable name is open, since this is the rag-engineer's call. I recommend the flag only, so a manifest records it explicitly. No default exists in storage (`None` = uncapped), so rag should make it required for real runs.
- Worker run-task override, in the runbook step 7 form: `OV="$(jq -nc --arg u "$UNITS" --arg n "2000" '{containerOverrides:[{name:"worker",command:["run","--units",$u,"--max-units",$n]}]}')"`. Use 2000 for experiment A, 7000 for experiment B (one run only), and 500 for the reserve.
- Budget check: 500 (K1) + 2000 + 7000 + 500 = 10,000.
- Check the units file before the run. If it has fewer new units than the cap, the cap does not bind, so the vectors written are those units only.
- Guard against re-embedding across runs: skipped units are free but later experiments need disjoint units files, or the rerun cost is zero by design.

Store schemas and keys: no store schema changed. The vector key, text key and ledger keys are unchanged. The only addition is the ledger attribute `maxUnits` on the `embed#run` stage.

Idempotency and retry: unchanged. A rerun with the same units skips what is already embedded (same text hash and model), and the stage names get `#attemptN` suffixes. A capped run is resumable. Rerun with a fresh cap and the first N are skipped for free.

Service limits: none recorded. Voyage limits are unverified.

Human-run AWS commands: none for this change. Real embedding runs are AWS and Voyage writes. They are the human's, after the rag wiring above and ratified manifests.

git diff summary (main sources, EmbeddingQueue.scala): added `maxUnits` to `EmbedOptions` and `EmbedOutcome`, the `unitsSent` counter, the trim-and-stop block in `processGroup` before `pool.submit`, the negative-cap guard in `execute`, and `maxUnits` in the ledger run-stage attributes. `EmbedFixture.scala`: `run` takes `maxUnits`. `git status` also shows many modified files outside modules/storage (datasets, experiments, infra, scripts). None are mine.

---
Orchestrator notes (not part of the agent's report):
- The agent's first session ended on a network API error (EAI_AGAIN) after its sbt run; this report was written in
  a resumed session with no file change and no new sbt. The orchestrator read the log itself: storage Total 436,
  9 passing test tasks, marker updated, [success] 1152 s at 18:35 local; no checked file newer than the log.
- Follow-up (1) result, below. Follow-ups routed in sequence (one sbt at a time): (1) storage-engineer makes a cap-only stop exit 0 (otherwise
  every capped A and B run would exit 1 and hide real failures), with its test; (2) rag-engineer adds the required
  `--max-units N` flag to `EmbedMain run` (fail closed when absent), prints `maxUnits=` and `stopReason`, with an
  EmbedMainSpec test; then code-reviewer on storage and rag together.

## Follow-up 1 (a cap-only stop is ok, exit 0), verbatim

STATUS: COMPLETE
OWNER: storage-engineer
WORK ORDER: Phase 15 vector budget follow-up. A run stopped only by the unit cap is ok (exit 0).
FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/EmbeddingQueue.scala
- /home/majorandres/scholarchain/modules/storage/src/test/scala/org/scholarchain/storage/EmbedUnitCapSpec.scala
COMMANDS RUN: `sbt fmt` (once), `sbt check` (once, alone, XDG_RUNTIME_DIR=/tmp/claude-1001). I did not touch the marker and made no AWS calls.
TEST RESULTS (summary lines only): "Test marker updated after 9 passing test tasks". The per-project totals were Passed 212, 451, 123, 534, 201 and 375 with 0 failed and 0 errors; the first three (212, 451, 123) are not the storage project. The final line is "[success] Total time: 1195 s (0:19:55.0), completed Nov 25, 2026, 7:30:34 PM". I did not look at the storage total separately. EmbedUnitCapSpec appears in the log.
Full log path: /tmp/claude-1001/-home-majorandres-scholarchain/5c180c2c-76a3-4704-9e91-a2e1e8e80fd9/scratchpad/check2.log. The earlier run is check.log in the same directory.
VALIDATION RESULTS: `sbt fmt` ran [success].
ASSUMPTIONS:
- "Only stop reason is the cap" means no other `setStop` was ever requested, even one the cap pre-empted. Otherwise a token-cap stop that arrives after the unit cap would be hidden, because the first reason wins in `stop`.
- Batch ledger stages whose only shortfall is `notReached` from the cap now finish as Succeeded instead of Failed. The ledger would otherwise show every capped batch as failed. A batch with `failures > 0` is still Failed.
RISKS:
- The `embed#run` stage is Succeeded for a cap-only stop. It is told apart by `stopReason` "unit cap reached: maxUnits=N ...", `notReached > 0`, and the attribute `maxUnits=N`. Anything that reads only the exit code or the status cannot tell a capped run from a complete one. experiment-engineer must check `notReached` and `stopReason` to know how much was embedded.
- The test "cap plus token cap" has the token cap fire first, so it exercises "another stop => not ok" but not the "cap first, token cap later" ordering. That ordering is covered only by the `otherStop` flag logic. I did not add a dedicated test for it.
- Selection-order caveat from my earlier report still applies: with several indexes in one units file, "first N" follows batch fill order, not strict file order.
MANUAL ACTION REQUIRED: none for this change.
BLOCKED-ON OWNER: none for this task. The EmbedMain wiring remains rag-engineer's, as in my earlier report (the work order says not to wire it).
BLOCKED-ON EVIDENCE: n/a
NEXT GATE: rag-engineer wires `--max-units N` in EmbedMain.scala (run command: `Valued` at line 130, `EmbedOptions` at line 352). It prints `maxUnits` and `notReached` in the summary and exits with `outcome.exitCode`, which is now 0 for a cap-only stop. Then `sbt check` and code-reviewer.

Store schemas and keys: unchanged. The only addition is the ledger attribute `maxUnits` on `embed#run`, from the earlier change.

Idempotency and retry: unchanged. A capped run is resumable, because units already embedded are skipped for free and do not count against the cap.

Service limits: none recorded. Voyage limits are unverified.

Human-run AWS commands: none for this change.

Diff, behavior change (main source, EmbeddingQueue.scala):
- New constant `EmbeddingQueue.UnitCapReason = "unit cap reached"`. The stop message is now `UnitCapReason + ": maxUnits=N units sent to the embedding port"`, which is the same text as before.
- Execution has a new `otherStop` flag. `setStop` sets it for any reason that does not start with `UnitCapReason`, even when a stop was already recorded. `unitCapOnly = !otherStop && stop starts with UnitCapReason`.
- `EmbedOutcome` gets a new field `unitCapOnly: Boolean = false`. `ok` is now `(stopReason.isEmpty || unitCapOnly) && problems.isEmpty && counts.failures == 0 && counts.accounted`, so `exitCode` is 0 for a cap-only stop. The cap plus any failure, problem, accounting mismatch, token cap or consecutive-failure stop gives ok=false and exit 1.
- `commit`: batch stage status is Failed when `failures > 0 || (notReached > 0 && !unitCapOnly)`.
- The `embed#run` stage uses `outcome.ok`, so it is Succeeded for a cap-only stop. It keeps the `maxUnits` and `stopReason` attributes.
- Scaladoc on `maxUnits` updated.

Tests (EmbedUnitCapSpec.scala):
- Cap reached exactly at N: now asserts ok, exit 0, `unitCapOnly`, run stage Succeeded, `maxUnits=4`, a stopReason containing "unit cap reached", and notReached 2. It would fail without the change, because the exit was 1.
- Cap 0: now also asserts ok and exit 0, with zero calls.
- NEW cap plus a failed batch: the first call fails, `failedUnits` 2, `notReached` 2, stopReason is the cap, and not ok with exit 1.
- NEW cap plus token cap: not ok, `unitCapOnly` false, exit 1.
- All earlier cases are kept: below the cap, exactly N, the 128-unit batch trim (one call of 100), the concurrent group, skipped units not counted, a negative cap refused, and `None` unchanged.

Orchestrator note: the orchestrator read check2.log: storage Total 438 (Failed 0, Ignored 1), all 9 test tasks passed,
marker updated, [success] 1195 s at 7:30:34 PM local; no checked source newer than the log.

## Repair round (review-report-embed-cap.md findings 1 to 5), verbatim

STATUS: COMPLETE
OWNER: storage-engineer
WORK ORDER: Phase 15 vector budget, review fixes 1 to 5 from code-reviewer (docs/agent-runs/phase-15/review-report-embed-cap.md), modules/storage only.
FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/EmbeddingQueue.scala
- /home/majorandres/scholarchain/modules/storage/src/test/scala/org/scholarchain/storage/EmbedUnitCapSpec.scala
- /home/majorandres/scholarchain/modules/storage/src/test/scala/org/scholarchain/storage/EmbeddingQueueSpec.scala (two assertions updated for finding 4, see below)
- /home/majorandres/scholarchain/modules/storage/README.md
COMMANDS RUN: `sbt fmt` and `sbt check` twice, each alone with XDG_RUNTIME_DIR=/tmp/claude-1001. The first `sbt check` failed on one bug in a test I had just written. I fixed the test and ran fmt and check again. I did not touch the marker. I made no AWS calls. I did not touch modules/rag.
TEST RESULTS (summary lines only):
- Second run, log /tmp/claude-1001/-home-majorandres-scholarchain/5c180c2c-76a3-4704-9e91-a2e1e8e80fd9/scratchpad/check4.log: storage "Passed: Total 442, Failed 0, Errors 0, Passed 442, Ignored 1". Every module total shows Failed 0.
- "Test marker updated after 9 passing test tasks", then "[success] Total time: 1088 s (0:18:08.0), completed Nov 25, 2026, 9:15:09 PM".
- First run, log .../scratchpad/check3.log: storage Total 442, Failed 1, in EmbedUnitCapSpec only. The cause was my new lookup-counting test, which assumed one lookup per batch, but the vector put also reads the store. I rewrote it to count only lookups of the keys R5 to R8 and to compare with a 4-unit run. All other tests in that run passed, including the rag and integration modules.
VALIDATION RESULTS: `sbt fmt` ran [success] both times.
ASSUMPTIONS:
- A batch counts as "reached by the stop" at the start of its group. A group is up to `maxConcurrency` batches that are prepared together. The batches of the group in which the stop happens were already looked up before the stop, so "no lookup after the stop" holds from the next group on. With the production concurrency this means at most `maxConcurrency` batches are looked up in the stop group.
- A batch's cap cause is fixed when it is dispatched, from `stop` at that moment.
RISKS:
- Behavior change beyond the cap (finding 4, as you asked: "or any stop"). After any stop, later batches get no ledger stage, no render and no lookup, and are counted `notReached` in the run totals only. Two existing assertions followed from that, and I changed them in EmbeddingQueueSpec.scala:
  - The token-cap test no longer expects a Failed ledger stage `...#00003`. It now asserts the stage is absent.
  - The failing-lookup test expects `failures` 2 and `notReached` 4, where it expected 4 failures before.
  Rag and integration tests passed unchanged.
- The chunk manifest of a run that stopped early no longer lists the already-embedded units of batches after the stop. Before, those units were read and listed. A resumed run still writes the full set.
- Selection order across indexes is unchanged (batch fill order).
MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: n/a
NEXT GATE: rag-engineer (finding 6, plus any use of `furtherStops` and the new README wording in EmbedMain), then code-reviewer for the re-review.

Finding 1 (token cap after the unit cap): both token-cap checks now call one `noteTokenCap()`, with no `stop.isEmpty` guard. `setStop` always sets `otherStop` for any non-unit-cap reason. It keeps the first reason in `stopReason` and records later reasons, one per kind and at most 5, in `furtherStops`. `furtherStops` is a new `EmbedOutcome` field and a new `embed#run` attribute. `ok` stays `(stopReason empty or unitCapOnly) && no problems && no failures && accounted`, so cap plus token cap is not ok, exit 1. New tests:
- Your reviewer ordering test (batch 2, concurrency 1, maxTokens 25, tokensPerText 10, 6 units, cap 3): not ok, exit 1, `unitCapOnly` false, `furtherStops` has the token cap, run stage Failed.
- The concurrency-2 variant of it.
Both fail on the old code.

Finding 2 (batch status): a per-batch `capCut` flag is set at dispatch. It is true when the batch was trimmed by the cap, or was not reached while the cap was the active stop. The status rule is: Failed if `failures > 0`, or if `notReached > 0` and not `capCut`. A capped batch is Succeeded with the note "N unit(s) not reached by the unit cap". The rule no longer reads the run-wide `unitCapOnly`, so it cannot change with later events. Test: a capped batch is Succeeded with `notReached` 1.

Finding 3: `maxUnits` is now in the RUNNING start attributes of `embed#run` and in the abort-path `finishStage`, as well as the final one.

Finding 4: a group that starts after a stop calls `skipBatch` and does no render, no lookup and no ledger write, and makes no Voyage call. Its units are counted `notReached` in the run totals and per index, and a log line is emitted. New test: with a store that throws on any lookup of the keys of R5 to R8 (batches 3 and 4), 8 units and cap 2 give 0 late lookups, the same total lookup count as a 4-unit run, ok, exit 0, 0 failures, `notReached` 6, and no `#00003` stage.

Finding 5: the README documents the cap-only SUCCEEDED semantics, the batch status rule, `maxUnits` in the entry-point snippet and the run-stage attributes (also on the start record and the abort path), `stopReason` and `furtherStops`, and that stops skip later batches. The `EmbedOutcome` and `EmbedOptions` scaladoc says the same.

Store schemas and keys: unchanged. Ledger additions: `embed#run` attributes `maxUnits` (also on the RUNNING record and the abort path) and `furtherStops`.

Idempotency and retry: unchanged. Capped runs resume; units skipped as already embedded cost nothing and do not count against the cap.

Service limits: none recorded. Voyage limits are unverified.

Human-run AWS commands: none for this change.

Diff, behavior (EmbeddingQueue.scala): the new `furtherStops` list and `noteTokenCap()`; `setStop` keeps the first reason and records later ones; `skipBatch`; `processGroup` skips a group that starts after a stop and otherwise calls the new `dispatchGroup`; `Job.capCut` and the new status and notes rule in `commit`; `maxUnits` on the start and abort attributes; `furtherStops` attribute; `EmbedOutcome(..., maxUnits, unitCapOnly, furtherStops)`. Full diff: `git diff modules/storage` (README.md, EmbeddingQueue.scala, EmbedFixture.scala, EmbeddingQueueSpec.scala, plus the new EmbedUnitCapSpec.scala).

Orchestrator note: the orchestrator read check4.log: storage Total 442 (Failed 0, Ignored 1), all module totals Failed 0,
"Test marker updated after 9 passing test tasks", [success] 1088 s at 9:15:09 PM local; only build outputs under
tests/target are newer than the log. check4.log also contains the earlier failing run's tail (a [success] 1192 s
line at 8:57 PM belongs to a prior invocation in the same file; the marker line follows the 9:15 run).
