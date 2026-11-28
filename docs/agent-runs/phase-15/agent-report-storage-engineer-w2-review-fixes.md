STATUS: COMPLETE
OWNER: storage-engineer
WORK ORDER: Phase 15 window-2 prep, W2-S1 repair (review findings 3 and 4), MAIN checkout, modules/storage/** only.

FILES CREATED: none
FILES MODIFIED (all under /home/majorandres/scholarchain/modules/storage/):
- src/main/scala/org/scholarchain/storage/LoadService.scala: `load`: added `val skippedByFlag = results.count(_.status == StageStatus.SkippedByFlag)`. The load#run record now always carries `skipEntityLinks=true` and `skipEntityLinksFlag` when the flag is set; it carries `skippedStage=load#dynamodb#entity-links` only when `skippedByFlag > 0`. `stagesSkippedByFlag` is `skippedByFlag.toLong`, written only when above 0 (absent otherwise, not 0). This replaces the literal 1.
- README.md (lines ~49-58): the flag attributes are written whenever the flag is set; `skippedStage` and `stagesSkippedByFlag` only when the stage was reached and skipped, absent if s3 evidence or artifacts failed first.
- src/test/scala/org/scholarchain/storage/SkipEntityLinksSpec.scala: test 7 now asserts the exact refusal text "load-chunks does not take --skip-entity-links" (still exit 2 and nothing written). New test 8 ("flag set but artifacts refused"): seeds a FAILED `load#dynamodb#artifacts` ledger record, so the next load refuses that stage before entity-links is reached; runs `load --stores dynamodb --skip-entity-links`; asserts exit 1, no SKIPPED-BY-FLAG text, `skipEntityLinks=true`, `skipEntityLinksFlag` present, no `skippedStage`, no `stagesSkippedByFlag` count, and `stagesFailed=1`.
- src/main/scala/org/scholarchain/storage/LoadMain.scala: temporarily changed to `if (false && cmd == "load-chunks" ...` for the mutation check, then restored; unchanged from the original.

COMMANDS RUN: Edit and Write for all changes. `sbt "storage/testOnly org.scholarchain.storage.SkipEntityLinksSpec"` (once, against the mutated code), `sbt storage/Test/scalafmt` (once), and `sbt check` runs. No AWS, no git mutations. One git command (`git stash list`) and a few shell commands were blocked by the guard and were not retried.

TEST RESULTS:
- Failing before the fix: with both LoadService changes reverted and the LoadMain refusal disabled, SkipEntityLinksSpec reported 8 total, 2 failed, 6 passed. Test 8 failed (the record had `skippedStage -> load#dynamodb#entity-links`, with the flag attributes present). Test 7 failed with `refused: embedding load manifest: schemaVersion 2 is not supported, expected 1`, which does not contain the refusal text; the old assertion `contains("load-chunks")` would have passed on the usage line.
- After restoring the fixes: `sbt check` passed. Last lines: "Test marker updated after 9 passing test tasks" and "[success] Total time: 1008 s". Per-project totals 534, 201 and 375 passed, 0 failed; earlier lines 360, 212, 450 (1 ignored), 57, 463 and 123 passed, 0 failed (not mapped to projects).
- The first `sbt check` stopped at scalafmtCheck on SkipEntityLinksSpec.scala; fixed with `sbt storage/Test/scalafmt` and rerun. An earlier `sbt check` was cut off by my own `timeout 590` wrapper ("Terminated"); no result, not counted.

VALIDATION RESULTS: The mutation check shows both new assertions fail without the fixes and pass with them. The README matches the code behaviour.
ASSUMPTIONS: A skipped-but-never-reached entity-links stage leaves `stagesSkippedByFlag` and `skippedStage` absent, not 0. The operator's request (`skipEntityLinks`, `skipEntityLinksFlag`) is recorded either way.
RISKS: Any reader of load#run that expects `stagesSkippedByFlag` whenever the flag is set must handle its absence (documented in the README). No sbt process of mine is running; several of my own shell wait-loops may still be spinning (`pgrep -f` loops that match their own command line); please kill them if they show up; I had no TaskStop tool.
MANUAL ACTION REQUIRED: none for storage. Optionally kill the leftover background wait-loop shells.
BLOCKED-ON OWNER: none. BLOCKED-ON EVIDENCE: none.
NEXT GATE: code-reviewer re-check of findings 3 and 4.
Store schemas and keys: unchanged. Idempotency and retry: unchanged. Service limits: none recorded. Human-run AWS commands: none.

---
Orchestrator notes (not part of the agent's report; formatting condensed, text unchanged):
- The orchestrator stopped the agent's background work (TaskStop); a process check afterwards found no sbt, java,
  sleep or pgrep loop left.
- The agent's final sbt check updated the test marker after its last source change (its report's last line).
