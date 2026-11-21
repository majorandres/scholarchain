STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: docs/agent-runs/phase-08/review-prompt-2.md (Phase 8 repair round 01, R3: read-only re-review of diff-r1-storage.patch and diff-r1-rag.patch against review-report.md findings 1 to 6 and decisions.md V-H12 to V-H15)
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: Reported, not observed. I read the logs myself; I did not run anything.
- `logs/phase-08-validation-r1.log`: `[info] Test marker updated after 9 passing test tasks` (line 4423), `[success] Total time: 812 s ... 1:45:37 PM` (4424), `exit=0` (4425). Totals 204, 57, 212, 270 (Ignored 1, AwsStoresContractSuite), 112 (rag), 337, 191, 201, plus integration 50 (Ignored 1). There are no `==> X` or `==> s` lines; the only `==> i` is AwsStoresContractSuite. FixtureReplaySpec shows "0 failed, 0 ignored, 10 total" (1804, 2391). FixtureSpec prints dcff6bc7…1bde3 and a464e79a…fb682 and passes (86 to 90). Replay ranks: q01=2, every other query 1 (195). InMemory and FileBacked contract suites: 25/25 each (52, 70).
- Red logs: storage vector 4 fail, storage queue 4 fail, rag unusable-tokens 2 fail, rag summary-usage 3 fail, rag replay-and-sha 2 fail. Each was read; see finding 5 for how two of them were made.
VALIDATION RESULTS:
- Ownership. `diff-r1-storage.patch` touches only `modules/storage/**` (7 files). `diff-r1-rag.patch` touches only `modules/rag/**` (7 files). Neither diff touches `prompts/`, `modules/entity-resolution/**`, `build.sbt` or `project/**`. The session git status shows no tracked change there, but its untracked list is truncated, so I cannot rule out untracked files.
- Fixture. The `vectors.jsonl` header holds unitsSha256 dcff6bc7…1bde3 and expectationsSha256 a464e79a…fb682. These equal `fixture-frozen-w1/SHA256SUMS` and the new `FixtureSpec` pins, and FixtureSpec passed in the gate log. I could not hash the files myself.
- No AWS, Voyage or Anthropic call in `sbt check`:
  - the new EmbedMainSpec billed-tokens run uses `--fake-store` and a fake `HttpTransport`;
  - the usage test exits at `--units is required` (EmbedMain.scala:339), before `storesFor` (:340);
  - VoyageEmbeddingPortSpec uses `FakeTransport`.
- Keys. No new read or print of a key. `BilledTokens` holds only counters, and `toString` is unchanged.
- Hardcoded values. The `batchesMeans` line uses `cfg.embedding.batchSize`, and the client cap uses `emb.maxTokensPerRun`. "128" appears only in README prose.
- Callers of `EmbedOptions`. Production: only `EmbedMain.scala:357`, which passes `cfg.embedding.maxConsecutiveFailures`. Tests: `EmbedFixture.scala:113` (test default 3) and `TextChunkSpec.scala:231` (literal 3). Core default 3 is at `scholarchain-defaults.conf:122`.
- `VectorStore.put` has one production caller, `EmbeddingQueue.scala:622`, so no other caller ignores the new `failed` list.
ASSUMPTIONS: The two patches are the exact repair change, against the rebuilt pre-repair tree described in orchestrator-notes "Repair round 01". The current files under `modules/storage` and `modules/rag` match the patched state (I spot-checked every hunk against the live files). File timestamps and the orchestrator's post-gate sha checks are taken as reported.
RISKS:
- After a stop, every remaining batch still calls `getMetadata`. With a dead store, each call runs the full retry backoff, which costs time but no tokens. This is documented behaviour.
- A text-object write failure now feeds the consecutive-failure streak once per unit. So one batch with `maxConsecutiveFailures` failed text writes stops the run. storage-engineer disclosed this; I judge it acceptable as fail-fast.
MANUAL ACTION REQUIRED: none from the reviewer. The human decides at the gate whether the MINOR findings below go into a follow-up.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human phase-08 gate (no MAJOR finding remains). The MINOR and NIT findings are follow-up candidates.

VERDICT: APPROVE

FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MINOR | `modules/storage/src/main/scala/org/scholarchain/storage/Vectors.scala:126`; `EmbeddingQueue.scala:28-30` and `:635-638`; `modules/storage/README.md:266-268` | A Phase 14 run whose S3 Vectors PutVectors is denied (or the test `FailingPut`, `EmbeddingQueueSpec.scala:351`) | See note 1 below the table. | storage-engineer (scaladoc, README, and a separate failed-unit count if the human wants one); rag-engineer (summary wording, if counts change) | Read `commit`, `storageFailure`, `writeTextsAndVectors`, `EmbedMain.runUnits:361-363`, and the test at :351-367 (asserts `rejected == 2` with `failures == 1` and exit 1). |
| 2 | MINOR | `modules/rag/src/main/scala/org/scholarchain/rag/EmbedMain.scala:409-419`; `modules/rag/README.md:277-278` | (a) A run stopped by the token cap or the failure limit, with skipped=0, embedded=12 and notReached=28. (b) A run where every call fails: `red-r1-rag-summary-usage.log:73` shows skipped=0, rejected=34, notReached=6, embedded=0. | See note 2 below the table. | rag-engineer | Read the three branches of `rateMeans` and the red log line 73. |
| 3 | MINOR | `modules/rag/src/main/scala/org/scholarchain/rag/Voyage.scala:182-189` and `:289-295`; `EmbedMain.scala:396-399`; `EmbeddingQueue.scala:451` | A 2xx Voyage answer that is billed but unusable (for example a wrong dimension, with `usage.total_tokens`). Also the next call after the client's `billed >= maxTokensPerRun`. | See note 3 below the table. | storage-engineer (add a token field to `EmbeddingFailure`, and a count to `EmbedCounts` and the ledger), then rag-engineer (populate it) | Read `parse`, `embed`, `CountingPort.unusableTokens`, `summary`, `handleResult`, and `processGroup:450-451`. The tests at `VoyageEmbeddingPortSpec` :287-340 and `EmbedMainSpec` :259-305 cover the client counters and the printed line only. |
| 4 | MINOR | `modules/storage/src/main/scala/org/scholarchain/storage/EmbeddingQueue.scala:465-469` (all `handleResult` calls, then all `commit` calls) with `:552` (reset in `commit`) and `:389` (lookup failure counted in `prepare`) | Default `embedding.maxConcurrency = 2` (`scholarchain-defaults.conf:112`) and limit 3. Batches in order: S F, F F, S S, repeated (S = embedded and stored, F = failed embedding call or lookup). | See note 4 below the table. | storage-engineer | Traced `processGroup`, `handleResult`, `commit` and `storageFailure` by hand. Every new queue test uses `maxConcurrency = 1` (`EmbeddingQueueSpec.scala:374, 392, 406`), so none covers this. |
| 5 | NIT | `docs/agent-runs/phase-08/agent-report-rag-engineer-r1.md:53` against `logs/red-r1-rag-summary-usage.log:51, 63, 73`; `agent-report-storage-engineer-r1.md:29` | none (evidence) | See note 5 below the table. | rag-engineer (report accuracy); the orchestrator may annotate the archive | Read all five red logs and both reports. |
| 6 | NIT | `Voyage.scala:120`; `VectorStoreSpec.scala:211`; `modules/storage/README.md:267` and `:274`; `EmbedMain.scala:98-101`; `modules/rag/README.md:298` | none (documentation) | Stale or imprecise text. See note 6 below the table. | rag-engineer (Voyage scaladoc, UsageText, rag README); storage-engineer (test name, storage README) | Read each cited line. |

Note 1 (finding 1). V-H13 is met in effect: the failure is counted, it feeds the streak, the run is not ok, and the exit code is 1. But the queue also counts every key in `VectorPutResult.failed` in `EmbedCounts.rejected`, and writes a `RejectedVector` line for it to the reject file (`reject(job, r.key, r.reason)`). The docs contradict each other on this:
- `VectorPutResult` says "A caller counts these as failures, never as rejects".
- The storage README says "A storage failure is not a `RejectedVector` ... A `RejectedVector` stays for data problems only", and does not say that the queue also counts failed units as rejected.
- The `EmbedCounts` scaladoc says both "never a reject" and "also counted as `rejected`".

Effects:
- The per-index lines and the RunLedger show `rejected=N` that mixes data rejects and storage failures. A reader must check the reasons to tell them apart.
- V-H13's "rejects stay for data problems only" holds at the store level but not in the queue's `rejected` count or the reject file.
- The exit code is still 1 (`failures > 0` makes `ok` false), so the behaviour is consistent. The text and the count semantics are not.

Remedy: either document the choice consistently, or add a separate failed-unit count, so that `units == written + skipped + rejected + failedUnits + notReached`.

Note 2 (finding 2). The `rateMeans` label is wrong for partial and failed runs:
- The `else` branch prints "every unit was embedded, so unitsPerSecond is embedding throughput" whenever skipped=0 and embedded>0, even when units were rejected or not reached. `unitsPerSecond` divides all units, including the notReached ones that cost no call, so case (a) is labelled as embedding throughput when it is inflated.
- The `embedded == 0` branch prints "the speed of skipping" for case (b), where nothing was skipped.
- The README says "embedding throughput only when skipped=0", which repeats the error.

The accepted run-1 figure is unaffected (0 rejected, 0 notReached). The risk is a later experiment that reports a mislabelled rate (V-H14). A correct condition is `embedded == units`, or report `embedded / seconds`.

Note 3 (finding 3). Finding 4 is closed for the cap within one process and for the printed cost (`unusableTokens` and `billedTokens`). It is not closed for the durable record:
- The RunLedger `tokens` (batch and `embed#run`) omits the unusable tokens, and no ledger field holds them, so cost rebuilt from the ledger alone is under-reported (V13: "tokens used per run").
- When the client refuses with "token cap reached", the queue still counts a `call` (`voyageCalls` then overstates the HTTP calls actually sent).
- That refusal counts as a failed embedding call, and its batches' units become `rejected` with "embedding failed: …token cap reached", not `notReached`.
- The ledger stop reason then reads "3 embedding calls failed in a row; the last was: …token cap reached…", not a token-cap stop.

The amounts are bounded and visible on stdout, so this is MINOR. Is the design enough? It is enough for the cap and the summary, but not for the ledger.

Note 4 (finding 4). Moving the streak reset from `handleResult` into `commit` changed the order in which streak events are applied within a group:
- An embedding failure (or lookup failure) of a later job in a group is applied first, then erased when an earlier job in the same group commits successfully.
- With the input in the table, batch order holds 3 failures in a row each cycle. Before R1 the queue stops at the third. After R1 the streak peaks at 2 and is reset, so the run never stops.
- Put failures are applied in batch order (in `commit`), so the main V-H13 case (persistent PutVectors denial) still stops. With the default concurrency it stops after at most 4 embedded batches, and this is not affected.
- The cost is bounded per streak by `maxConcurrency` calls, but the "in a row" rule is weaker than before for interleaved failures.

Remedy: apply the streak events in `commit`, in batch order, for embedding and lookup failures too.

Note 5 (finding 5). The rag report says the summary and usage red run was "Produced before the EmbedMain change". The log contradicts this: the run already prints `unusableTokens=… billedTokens=…` and the new `UsageText` content, with mutated labels (`batchesXMeans`, `rateXMeans`, `exitXcodes`). So it is a label-mutation run, not a run against the pre-change code. By reading the old `EmbedMain` (no `batchesMeans` line, no `exit codes:` line), the tests would also fail on the pre-change code, so the TDD gate is met in substance; only the provenance statement is wrong.

Similarly, the storage lookup test's red run failed on an assertion (`failures == 2`) that was later changed to 4. The storage report discloses this. The final test would still fail before the fix, at the `stopReason` assertion (:398-401), because the old queue never incremented the streak for lookups.

Note 6 (finding 6). The stale or imprecise text:
- The Voyage scaladoc says "it holds no mutable state". It now holds two `AtomicLong`s, which are thread-safe.
- The test name at `VectorStoreSpec.scala:211` still says "then the batch is rejected"; the test now asserts `rejected == Nil`.
- The storage README Accounting list omits `calls` (:274), and says the queue counts "each" key in `failures`. It counts one per lookup or put call, and one per failed text write (:267).
- `UsageText` and the rag README exit-1 row name lookup and put failures, but not a text-object write failure, which also gives exit 1.

FINDINGS BY OWNER
storage-engineer: 1, 3 (the `EmbeddingFailure`, `EmbedCounts` and ledger part), 4, 6 (test name, storage README)
rag-engineer: 2, 3 (populate the token field, `voyageCalls` wording), 5 (report accuracy), 6 (Voyage scaladoc, UsageText, rag README)
domain-engineer: none
build-engineer: none

STATUS OF THE ORIGINAL FINDINGS (review-report.md)
- Finding 1 (MAJOR): CLOSED.
  - `BackedVectorStore.put` puts lookup and put failures in `VectorPutResult.failed` (`Vectors.scala:315`, `:345`). Data problems stay in `rejected`.
  - The queue calls `storageFailure` for a lookup exception, a text-write exception, a put exception and a non-empty `res.failed`. That adds to `failures` and the streak, and sets the stop "N operations failed in a row".
  - The streak no longer resets on a successful embedding.
  - The test at `EmbeddingQueueSpec.scala:351-367` asserts `failures == 1`, `!ok` and exit 1.
  - The new test at :369-385 shows 2 calls of 4 batches, notReached 4 and exit 1. Its red run shows 4 calls before the fix.
  - The contract suites are green.
  - Follow-ups: findings 1 and 4 (MINOR).
- Finding 2 (MINOR): CLOSED. `EmbedOptions.maxConsecutiveFailures` has no default (`EmbeddingQueue.scala:103`). The only production caller passes the configuration value. The README names `embedding.maxConsecutiveFailures`, default 3 in core.
- Finding 3 (MINOR): CLOSED.
  - `EmbedCounts.calls` is in the ledger per batch and per run (tested at :405-420).
  - `voyageCalls` is `c.calls`.
  - `batches` is defined the same way in the storage README (:283-284), the `EmbedOutcome` scaladoc, the rag README (:270-273) and the `batchesMeans:` line.
  - A fully skipped run is labelled as the speed of skipping.
  - A new labelling defect for partial and failed runs is finding 2 above (MINOR).
- Finding 4 (MINOR): CLOSED FOR THE CAP AND THE PRINTED COST, residual open. Billed tokens of unusable 2xx answers are counted in the client and refuse the next call at `maxTokensPerRun`, and they are printed as `unusableTokens` and `billedTokens`. The RunLedger still omits them; see finding 3 above (MINOR; storage-engineer, then rag-engineer).
- Finding 5 (MINOR): CLOSED.
  - `FixtureReplay.load` throws `AssertionError` (a failure, not a skip) with a message naming `record-fixture`, and it is tested.
  - The three real-file tests use it, and no `assume` is left in `FixtureReplaySpec`.
  - FixtureSpec pins both full hashes, and they equal `SHA256SUMS` and the vectors header.
  - The gate shows 10 of 10 FixtureReplaySpec tests passed, 0 ignored.
- Finding 6 (MINOR): CLOSED. `modules/rag/README.md:101-107` states V-H1:
  - one embedded run per set of indexes, with the keys unchanged;
  - a second run needs a human Terraform `-replace` with a reviewed plan;
  - an accidental write is refused as "key reused with different text".
- Exit codes (item 7): consistent.
  - `UsageText` (`EmbedMain.scala:94-104`, printed for every `Usage` error) and the rag README table list 0, 1, 2 and 3, and exit 1 includes a lookup or put failure.
  - The code matches: `runUnits:361-363` gives 1 when `outcome.exitCode != 0` (`failures > 0`, a stop, problems or an accounting mismatch), 3 when the run is ok with rejects, else 0.
  - The omission of text-write failures from the wording is in finding 6 (NIT).

Key files:
- /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/EmbeddingQueue.scala
- /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/Vectors.scala
- /home/majorandres/scholarchain/modules/storage/README.md
- /home/majorandres/scholarchain/modules/rag/src/main/scala/org/scholarchain/rag/EmbedMain.scala
- /home/majorandres/scholarchain/modules/rag/src/main/scala/org/scholarchain/rag/Voyage.scala
- /home/majorandres/scholarchain/modules/rag/README.md
- /home/majorandres/scholarchain/docs/agent-runs/phase-08/logs/phase-08-validation-r1.log
- /home/majorandres/scholarchain/docs/agent-runs/phase-08/logs/red-r1-rag-summary-usage.log
