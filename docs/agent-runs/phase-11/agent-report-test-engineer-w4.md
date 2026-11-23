# test-engineer, wave 4 (repair round 2) — report (saved verbatim by the orchestrator)

STATUS: COMPLETE
OWNER: test-engineer
WORK ORDER: Phase 11, wave 4 (repair round 2): m3, the 408 review, the round's lone `sbt check`, T10 counts.
FILES CREATED: none under tests/ besides helper scripts and logs in tests/target/ (build-output dir, not deliverables).
FILES MODIFIED:
- /home/majorandres/scholarchain/tests/adversarial/StaleVectorSpec.scala (m3 only; scalafmt applied through `sbt integrationTests/Test/scalafmt`)
OUTPUTS (not deliverables):
- /home/majorandres/scholarchain/tests/target/p11-r2-te-check.log (the full check log)
- /home/majorandres/scholarchain/tests/target/p11-parse.py, p11-parse.out, p11-map.py, p11-map.out (the count scripts and their results; I could not delete them, no shell writes allowed)

COMMANDS RUN:
- `pgrep -af java`: no sbt java process (the only match was my own shell).
- `sbt check`, run once to completion with output to the log. The first attempt stopped after 4 s at `integrationTests / Test / scalafmtCheck`: my edited StaleVectorSpec was not formatted. I ran `sbt "integrationTests/Test/scalafmt"` (Reformatted 1 source), checked that no sbt or java process remained, then reran `sbt check` alone. Only the second run counts below. No timeout wrapper.
- Waits were `until grep` loops on the log file (not `pgrep`), plus the harness's background tasks. No watcher is left running (pgrep confirmed none).
- `python3 -I` on two parser scripts I wrote under tests/target/, to count from the log.
- One command was blocked by the guard (class K1, the `.*` in a sed `s/\x1b\[[0-9;]*m//g` expression: "pattern segment '.*' can match the .aws directory"). I did not work around it. I used the Grep-free approach below instead. Also one earlier call was blocked by W4 (a relative `mkdir tests/target`), not retried.

TEST RESULTS (second `sbt check`):
The run is complete: the log has "[info] Test marker updated after 9 passing test tasks" followed by "[success] Total time: 1041 s (0:17:21.0), completed Nov 22, 2026, 10:13:05 PM". Exit code 0. No failures, no errors.

Counts per sbt task, from the "[info] Passed: Total ..." lines (the same 9 totals appear in two passes of the check, lines 2066-2803 and 4806-5626, with identical numbers; sbt ran the tests twice):
- 353 passed, 0 failed, 0 ignored
- 57 passed, 0 failed, 0 ignored
- 212 passed, 0 failed, 0 ignored
- 435 passed, 0 failed, 0 ignored
- 372 passed, 0 failed, 1 ignored
- 107 passed, 0 failed, 0 ignored
- 503 passed, 0 failed, 0 ignored
- 375 passed, 0 failed, 0 ignored
- 201 passed, 0 failed, 0 ignored
- sum of the 9: 2615 passed, 0 failed, 1 ignored. Failed: 0, Errors: 0 in each.
- Storage contract pass (between the two passes, "Passed: Total 50, Failed 0, Errors 0, Passed 50, Ignored 1"): InMemoryStoresContractSuite 25, FileBackedStoresContractSuite 25, AwsStoresContractSuite 0 run, 1 ignored.
- Nine "No tests to run for ... testOnly" lines (Total 0) are the other projects in that contract-test step.

Mapping the unlabelled totals to projects (method: the log has no project label on the "[info] Passed" lines, and tests run in parallel, so I matched each "Test run <class> finished: N total" line to its source file's package and directory, then summed per directory over the first pass; the sums match the task totals exactly):
- 353 = core (modules/core). The core suites appear twice in the log (706 = 2 x 353) because core is cross-built; the 503 task below runs the Scala 2.12 copy.
- 57 = entityResolutionKeys (modules/entity-resolution/keys)
- 212 = entityResolution (modules/entity-resolution)
- 435 = rag
- 372 = storage (1 ignored)
- 107 = services
- 503 = 353 (core suites under Scala 2.12) + 150 (modules/spark suites), by arithmetic: the sparkAnalytics task includes the core 2.12 suites
- 375 = integrationTests (278 adversarial + 7 contracts + 90 integration)
- 201 = hadoop
- The 503 split is inferred from the arithmetic and suite counts, not from a label. Distinct tests = 2615 - 353 = 2262.

Counts per tests/ folder (one run, inside the 375): adversarial 278 (23 suites), contracts 7 (1 suite), integration 90 (8 suites). All passed.

Excluded by tag: build.sbt line 35 sets `--exclude-tags=Aws,AwsIntegration`. Observed effect: `AwsStoresContractSuite` shows "ignored", 1 ignored, 0 total (that is the storage task's 1 ignored). The AWS integration suite stays excluded (T6). No other ignored test in the log.

New tests in this phase, per file (passed, 0 failed):
- tests/ (my nine files, 79 total): CompressedInputSpec 13; ConfigOmissionSpec 9; MissingMetadataRuntimeSpec 6; ReorderedAuthorsSpec 7; StaleVectorSpec 6; UnicodeQuestionSpec 9; KnownGraphReadSpec 18; LogRedactionHttpSpec 7; SlowClientSpec 4.
- module specs: Round1ConfigSpec 10 (the log shows 20 because core runs for both Scala versions); ReadTimeoutSpec 11; StaleVectorsSpec 5; P11EmptyInputSpec 11 (spark, run once).

VALIDATION RESULTS:
- m3: STALE-1 "no model or template metadata" test strengthened. The old condition `embeddingModel != "unknown" || render.contains("unknown") || render.contains("stale")` could not fail, because `SemanticHit.from` (SemanticContext.scala:43) maps a missing model to "unknown" and `metaLine` always renders `embeddingModel=unknown`. The new test, using the same stripping store (drops embeddingModel and templateVersion), asserts all of these:
  1. the control served hits (at least one);
  2. `Retrieved.context.entries` is `Nil`, and none of the served keys is in the rendered context;
  3. `staleExcluded >= number of served keys`;
  4. through `runtime.gather(...)`: no SEMANTIC evidence item carries a served key, and `semanticSkipped` contains "left out" (the limits note built at Runtime.scala:292-294).
  Code-level argument that it fails without the D3 filter: `SemanticStage.retrieve` partitions hits by `isCurrent`, which needs `m.embeddingModel.contains(queryModel)` and a template version equal to `Templates.versions`. With the partition removed, every stripped hit goes to `best`, so `entries` is non-empty (assertion 2 fails), `staleExcluded` is 0 (3 fails), `drafts(ctx)` makes SEMANTIC items for them (4 fails), and no "left out" note is built (4 fails). I could not show it red in a wrapper: `SemanticRetrieval` is a final class in rag, and a wrapper that reimplements an unfiltered retrieval would only prove itself. It passes with the filter present (observed in the check).
- Task 2 (408): no change needed. SlowClientSpec asserts only liveness of other callers (health 200, query 200) and that the server acts on a stalled socket (answers or closes it). It never asserts a 400, so the 408 outcome changes nothing there. LogRedactionHttpSpec concerns hostile headers and bodies and secret redaction; its 400 and 200 assertions are for requests that complete, not read timeouts. The 408 READ_TIMEOUT log and metrics behaviour is covered by ReadTimeoutSpec (RT-8, RT-9). No cross-module behaviour is uncovered, so I added nothing.

ASSUMPTIONS:
- A passed task total is a per-project test run. The per-project mapping above is my derivation, as described.
- Duplicate runs in the log are the check running the project tests twice (once for `test`, once more before `markTestRun`); both runs agree.

RISKS:
- The strengthened m3 test was shown red only by argument, not by execution.
- The 503/353/150 split relies on arithmetic over suite totals.
- Spark job logs print ERROR lines (e.g. JacksonParser, "Task 1 in stage ... failed 1 times; aborting job"). These come from the spark malformed-input tests, which pass (0 failed); they are expected-failure noise, not check failures.
- The two script files and outputs in tests/target/ remain (outside git tracking as build output).

MANUAL ACTION REQUIRED: none. The human commits the phase.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none (the K1 and W4 guard blocks above were my own command forms, reported, not worked around)
NEXT GATE: code-reviewer re-review of repair round 2.

Counts
- sbt check: Passed 2615 across the 9 tasks, Failed 0, Errors 0, Ignored 1 (AWS-tagged suite). Contract pass: 50 passed, 1 ignored.
- integrationTests: 375 passed, 0 failed, 0 skipped (adversarial 278, contracts 7, integration 90).

Coverage by requirement
- STALE-1 (no-metadata case): now fails if the D3 filter is removed (by the argument above); the model and template cases already fail without the filter, because stale entries would render with no "stale" mark.
- STALE-2, STALE-3, SLOW-1 to SLOW-4, LOG-x: unchanged and passing.

Coverage update: no verdict in docs/agent-runs/phase-11/coverage-map.md changes. I did not edit it (not mine). The m3 weakness is closed; row 11c can keep its verdict, which now rests on a test that can fail.

Exposed defects: none in this run. F1, m1, m2 (service-engineer) and m4, m5 (spark-engineer) are covered by their module tests per their reports; all pass in this check (ReadTimeoutSpec 11, P11EmptyInputSpec 11).

Residual risk
- Nothing in the 408 path is tested end to end across modules beyond ReadTimeoutSpec.
- Neptune templates still unverified against live Neptune (known item).
- ER same-title reordered-author acceptance (A8) remains a known limit for the human to confirm.
