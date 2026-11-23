STATUS: COMPLETE
OWNER: storage-engineer
WORK ORDER: Phase 13 repair round, review finding 2 (G15 incomplete: --reload must refuse while a recorded Neptune load may still run)

FILES CREATED: none
FILES MODIFIED:
- modules/storage/src/main/scala/org/scholarchain/storage/NeptuneLoading.scala (reloadBlock rewritten)
- modules/storage/src/main/scala/org/scholarchain/storage/LoadService.scala (LoadOptions and ChunkLoadOptions gain `confirmNoNeptuneJob: Boolean = false`; resolveJob passes it; both callers updated)
- modules/storage/src/main/scala/org/scholarchain/storage/LoadMain.scala (new flag `--confirm-no-neptune-job` for load and load-chunks; usage text)
- modules/storage/src/test/scala/org/scholarchain/storage/Phase13LoaderSpec.scala (6 new tests; the "left no load ID" half of the old test now uses the confirmation flag)
- modules/storage/README.md (G15 paragraph)

COMMANDS RUN:
- `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt "storage/testOnly *Phase13LoaderSpec"` (red) -> /tmp/claude-1001/p13storage-r1-red.log
- `sbt storage/scalafmt storage/Test/scalafmt "storage/testOnly *Phase13LoaderSpec"` (green) -> /tmp/claude-1001/p13storage-r1-green.log
- `sbt check` (background, one run) -> /tmp/claude-1001/p13storage-r1-check.log
- One mistaken `sed -i` on LoadService.scala was attempted and blocked by the guard before it changed anything (W1 fence). I redid the edit with Edit. No other shell write.

TEST RESULTS:
- Red, quoted from the log: `[error] Failed: Total 18, Failed 5, Errors 0, Passed 13`. The 5 failures were: "G15 case 1/2: a FAILED attempt whose Neptune job still runs refuses --reload" (ComparisonFailException, the stage was not Refused), "G15 case 2: a FAILED attempt whose job status cannot be asked refuses --reload", "G15 case 1/2: a FAILED attempt whose job Neptune reports finished does not block", "G15 case 3: a RUNNING attempt with no load ID refuses --reload, and names the way out", and "G15 case 3: LoadMain parses --confirm-no-neptune-job" (`error: unknown or incomplete option --confirm-no-neptune-job`). In this red run the `confirmNoNeptuneJob` field already existed as an inert default, so the file compiled and the old behavior was exercised. The "does not block" and confirm-does-not-override-live-ID tests passed in red because the old code did not block. The existing G15 tests stayed green.
- Green: `[info] Passed: Total 18, Failed 0, Errors 0, Passed 18`.
- `sbt check`: exit=0. Last lines: `[info] Passed: Total 375, Failed 0, Errors 0, Passed 375`, `[info] Test marker updated after 9 passing test tasks`, `[success] Total time: 1035 s (0:17:15.0)`. I read these lines myself. No sbt process is left running (the original pid ended).

VALIDATION RESULTS: scalafmt applied to storage main and test; `sbt check` includes the format check and passed.

ASSUMPTIONS:
- A SUCCEEDED attempt never blocks, even with a loadId (a finished job cannot be running).
- A FAILED attempt with no loadId (StartLoaderJob itself failed) does not block.
- Neptune loader status strings are as before (unverified against live Neptune).

RISKS:
- Case 3 now refuses by default. The way out is a human decision: the `--confirm-no-neptune-job` flag. The refusal message and the README tell the human to check the loader jobs first (`aws neptunedata list-loader-jobs --profile scholarchain-ro`). I did not run that command. The flag never overrides a recorded loadId. Dead-loader case: a RUNNING record with a loadId clears as soon as Neptune reports the job finished or failed, so no record deletion is ever needed.
- A recorded loadId that Neptune no longer knows (status call throws) fails closed and refuses. The human cannot override this. This is conservative. I did not verify how Neptune reports an expired or unknown loadId.
- Any caller outside storage that constructs LoadOptions positionally still compiles, since the new field has a default. I did not search outside modules/storage.

MANUAL ACTION REQUIRED: none for this repair. Human-run AWS commands: none required. Optional read-only check for the case-3 escape: `aws neptunedata list-loader-jobs --profile scholarchain-ro` against the cluster endpoint (not run by me).

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: re-review of finding 2, with the infra and other repairs.

Store schemas and keys: unchanged. The ledger stage key is (runId, stage), where stage is `load#neptune#vertices#attemptN` and the `loadId` attribute is written by `annotate` at job start (G15).

Idempotency and retry: Unchanged, except `--reload` over an attempt (RUNNING or FAILED) with a recorded loadId now asks Neptune for that job first. It refuses if the job is Queued or InProgress, or if Neptune cannot be asked. It proceeds on Succeeded or Failed. RUNNING with no loadId refuses unless `--confirm-no-neptune-job` is given. The same applies to load-chunks.

Service limits: none recorded in this change (none supplied; unverified).

Human-run AWS commands: none.
