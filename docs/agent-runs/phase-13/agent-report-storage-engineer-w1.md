STATUS: COMPLETE
OWNER: storage-engineer
WORK ORDER: Phase 13, wave 1, storage items 1 to 6 (G15, V-H17 items 1, 3 and 4, the item 4 rag seam, G11, V01)

FILES CREATED:
- /home/majorandres/scholarchain/modules/storage/src/test/scala/org/scholarchain/storage/Phase13LoaderSpec.scala

FILES MODIFIED (all under /home/majorandres/scholarchain/modules/storage/):
- README.md
- src/main/scala/org/scholarchain/storage/DynamoPorts.scala
- src/main/scala/org/scholarchain/storage/Embedding.scala
- src/main/scala/org/scholarchain/storage/EmbeddingQueue.scala
- src/main/scala/org/scholarchain/storage/LoadMain.scala
- src/main/scala/org/scholarchain/storage/LoadService.scala
- src/main/scala/org/scholarchain/storage/NeptuneLoading.scala
- src/test/scala/org/scholarchain/storage/EmbeddingQueueSpec.scala
- src/test/scala/org/scholarchain/storage/RepairR1Spec.scala (the test `WrapLedger` gained the two new `RunLedger` methods)

OUTPUTS (logs, not repo files; all under /tmp/claude-1001/-home-majorandres-scholarchain/b3f0759e-f37b-49f5-b11f-cde8af984cc7/scratchpad/):
- red-w1-embedding.log: 7 tests failed before the queue change
- red-w1-g15.log: 8 of 9 failed under mutation
- red-w1-g11.log: 1 failed
- green1.log, green2.log, green3.log: the later green runs
- check-w1.log: final `sbt check`
- fmt.log

COMMANDS RUN:
- `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt -batch "storage/testOnly ..."`, several times. Plain `sbt` fails in this sandbox with `AccessDeniedException: /run/user/1001`, which does not exist. A long XDG path fails on the unix socket length. `/tmp/claude-1001/x` works. The orchestrator may want to pass this to later agents.
- `sbt -batch "storage/scalafmt" "storage/Test/scalafmt"`: reformatted 2 main and 2 test files of mine.
- `sbt -batch check`, once, after the last change.
- Read-only `git status`, `pgrep` and `grep`. No AWS, Anthropic or Voyage call. Nothing committed. No process is left running.

TEST RESULTS:
Final `sbt check` ended `[success] Total time: 1369 s (0:22:49.0), completed Nov 22, 2026, 11:36:01 PM`, with the line "Test marker updated after 9 passing test tasks". Counts (all Failed 0, Errors 0):
- Per-module totals in the log, in the order they print: 212, 353, 57, 390 (1 ignored), 435, 107, then 503, 201, 375. I did not map these to module names; the storage count is not separately identified in the log.
- AWS-free contract step: 50 passed, 1 ignored.
- The log prints the whole set twice, once for `test` and once for the integration step. The totals were identical both times.

Red then green:
1. V-H17 items 1, 3 and 4 and the seam (before the queue change; new tests plus the changed put-failure test, `EmbeddingQueueSpec`). Total 39, Failed 7:
   - "a vector put that fails is a failure, not a plain reject": `rejected` was 2, expected 0 (`EmbeddingQueueSpec.scala:360`).
   - "a vector lookup failure and an embedding failure are failed units, never rejects".
   - "a data reject beside a store failure keeps both counts".
   - "max concurrency 2: failures are counted in batch order, S F, F F, S S stops at the third". `stopReason` was `None`, so the run never stopped.
   - "max concurrency 2: a success in the middle of a group resets only what came before it".
   - "a failed call that was billed adds its tokens to the cap and to unusableTokens".
   - "a TokenCapReached refusal is a token-cap stop".
   - After the change all 39 pass, with the old tests updated to the one rule.
2. G15 (`Phase13LoaderSpec`). I made the three fixes temporarily inert (marked MUTATION, then restored; `grep MUTATION` finds none): Total 9, Failed 8. The load ID is not in the record while the job runs; the load ID is not in the record after a cut-off; the unrecorded-ID report is missing; `--reload` is not refused; the guard stays FAILED or SUCCEEDED after a reload (two tests). Restored: 9 of 9 pass.
3. G11: "plan on a local manifest needs no SCHOLARCHAIN_* variable" failed with exit 2 before the change. After it, 3 of 3 G11 tests pass.

VALIDATION RESULTS:
- Counts rule check: `accounted` is now `units == written + skipped + rejected + failedUnits + notReached`. It is checked per batch, per index and at the end of the run. Every queue test goes through the updated `accounted` helper.
- The V-H13 behaviour is kept. A persistent store failure counts toward `maxConsecutiveFailures`, stops the run, and exits 1 (the existing "consecutive put failures stop the run" test passes).

ASSUMPTIONS:
- G11 CHOICE: I made `plan` require only what it reads. `LoadMain plan --manifest <local path>` now needs no `SCHOLARCHAIN_*` variable. The `--fake` placeholders fill what is missing, and a variable that is set still wins (a malformed one is refused with exit 2). `plan` on an `s3://` manifest still needs the full environment and fails closed with exit 2 without it. `plan-chunks`, `load` and `load-chunks` are unchanged and still need the environment or `--fake`. infra-engineer's `run-bounded-pipeline.sh` can therefore call `plan` on a local manifest with no environment, but must supply the full environment for an `s3://` manifest and for `load`. This is stated in the module README and the `LoadMain` scaladoc.
- V-H17 item 1 rule (one rule, in code, tests, scaladoc and README):
  - A reject is a data problem with the unit. It goes to `rejected` and the reject file.
  - A failure is a problem of a service or store: an embedding call, a lookup, a text write or a vector put. The operation counts in `failures`, the units it hit in the new `failedUnits`. They are never `rejected` and never in the reject file. The reason is in the ledger error text.
  - I applied this to embedding-call failures too, not only storage failures, so there is one rule. This changes what the reject file holds. It is now only data problems. A rerun embeds failed units because nothing of them was stored.
  - The ledger gains the counts `failedUnits` and `unusableTokens`.
- Reload while a job runs (G15): `--reload` is refused for a Neptune job stage when the latest attempt is RUNNING and its recorded load is queued or in progress. It is also refused when Neptune cannot be asked (fail closed). It is NOT refused when Neptune reports the job finished, or when the RUNNING record has no load ID (the process died before `StartLoaderJob` returned). I chose that so that a dead loader cannot block reloads forever, since I may not delete or overwrite records. A reload there is idempotent, but a Neptune job that was started and never recorded would not be seen.
- The Neptune `LOAD_*` status strings are not verified here. They are as the existing decoder knows them. Any unknown status is read as a finished job (`Failed(status)`), so such a status would not block a reload.
- The guard record follows the latest reload through a new conditional `restate`. A guard that cannot be updated is printed as a WARNING line (it never fails the stage).
- V01 (item 6): I added a comment saying the fake ARN is fixed on purpose because it is a placeholder naming no real account (`000000000000`). I did not move it into configuration. No behaviour change.

SEAM FOR rag-engineer (V-H17 item 3, in `EmbeddingQueue` and `Embedding.scala`; rag's side is NOT done):
- `EmbeddingFailure.Transient` and `.Permanent` gained a 4th field `billedTokens: Long = 0L`. Existing 3-argument calls still compile. Where rag's `Voyage.scala` returns `Permanent` for a billed but unusable 2xx answer, it should pass the billed tokens. The queue then adds them to its token cap and to the new `EmbedCounts.unusableTokens` and ledger count `unusableTokens`. It does not add them to `tokens`, so billed total = `tokens + unusableTokens`.
- New `EmbeddingFailure.TokenCapReached(billed, cap)`. At the `billed >= maxTokensPerRun` refusal in `Voyage.scala` (about lines 182 to 189), return this instead of `Permanent("token cap reached ...")`. The queue then:
  - sets the stop reason `token cap reached: <billed> of <cap> billed tokens`;
  - counts the batch's units `notReached`;
  - takes the call back out of `calls`;
  - counts no failure and no `failedUnits`, and does not touch the in-a-row count.
  `billed` is the port's own total. The queue does not add it again.
- `EmbedCounts` has two new trailing fields, `failedUnits` and `unusableTokens`. `EmbedMain`'s summary line does not print them yet. rag should add `failedUnits` to the `counts(...)` summary line and the `rejected > 0` exit logic if wanted. Its tests that match the exact line `units=40 ... rejected=0 notReached=0 tokens=400` still pass as they are, and will need updating if the line changes.
- V-H17 items 2 (`rateMeans`) and 5 (current-vector filter) are rag's, untouched.

RISKS:
- Because embedding-call failures now count as `failedUnits`, not `rejected`, rag's `EmbedMain` exit code 3 ("REJECTS") no longer appears for them. A failure still gives exit 1 through `outcome.exitCode`, so this is only a labelling change.
- With `maxConcurrency = 2`, lookup failures no longer stop dispatch inside the same group. They are applied in `commit`. The cost is bounded by `maxConcurrency` extra calls. This is what V-H17 item 4 asks for.
- A RUNNING Neptune attempt with no load ID does not block `--reload` (see ASSUMPTIONS). The AWS adapter path of `annotate` and `restate` is one more conditional `UpdateItem` on the RunLedger, the same kind `finish` uses. The loader role already holds `UpdateItem` on the RunLedger table, but I did not check the IAM policy. `restate` writes an empty `error` string to clear it, and `fromItem` maps it back to `None`. DynamoDB accepts empty strings in non-key attributes, but this is untested against real DynamoDB.
- `RunLedger` is a trait with two new abstract methods. Only `TableRunLedger` and the test `WrapLedger` implement it in this repo. Another module that implements it would break, and I found none by grep.

MANUAL ACTION REQUIRED: none from me. No bounded AWS test was written or run. The first real load and first real embedding remain human-run in Phase 14.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: rag-engineer wave 1 (V-H17 items 2, 3 and 5 using the seam above). Tell infra-engineer the G11 choice. Pass `XDG_RUNTIME_DIR=/tmp/claude-1001/x` to later agents that run `sbt`.

Store schemas and keys:
- The RunLedger table is unchanged: partition key `run_id`, sort key `stage`. The new methods write to existing attributes only (`a#loadId`, `status`, `finished_at`, `error`, `c#...`).
- The guard record is `run_id = table#EntityLinkCache`, `stage = er-run`. It is updated in place by `restate` and keeps `er_run_id`.
- New ledger counts on embedding stages: `c#failedUnits` and `c#unusableTokens`.
- Vector metadata, S3 layout and table keys are unchanged.

Idempotency and retry:
- `annotate` is conditional on `status = RUNNING`. `restate` is conditional on `status = <the status that was read>`. Neither creates or deletes a record.
- A retried `annotate` adds the same attribute again, which is harmless. A lost response on `restate` surfaces as `IllegalTransition`, printed as a WARNING.
- Retry policy is unchanged: `StartLoaderJob` retries only "not accepted" errors, and DynamoDB writes use the existing transient-error retry in `DynamoItemTable.update`.
- A rerun of the embedding queue re-reads each batch and skips what exists, so failed units are re-embedded on the next run.
- Batch sizes are unchanged. I made no new AWS calls.

Service limits:
- None newly recorded. The Neptune loader `LOAD_*` status strings are unverified (see ASSUMPTIONS). I verified no AWS limit in this run.

Human-run AWS commands:
- None required for this change. For Phase 14, the first load is `LoadMain load --manifest ... --stores s3,dynamodb,neptune`, run by the human with the loader role. The wave-1 changes need no extra command. Read-only check after that load (scholarchain-ro): `aws dynamodb get-item` on the run-ledger table for `load#neptune#vertices`, confirming the `a#loadId` attribute is present on the record.
