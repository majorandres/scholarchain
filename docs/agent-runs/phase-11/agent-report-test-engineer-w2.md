# test-engineer, wave 2 (repair round 1 close) — report (saved verbatim by the orchestrator)

STATUS: COMPLETE
OWNER: test-engineer
WORK ORDER: Phase 11, wave 2, repair round 1 close: (1) cross-module check of spark's unpartitioned empty-table layout, (2) one full `sbt check`, (3) T10 counts, (4) coverage-map update.

FILES CREATED: none
FILES MODIFIED: none
OUTPUTS (logs, not repo artifacts): /home/majorandres/scholarchain/tests/target/p11-r1-te-check.log (raw sbt output of the full check; my ANSI-stripped copy is /tmp/p11clean.log)

COMMANDS RUN:
- `pgrep -af java`: only the pgrep shell itself, so no sbt process was running.
- `sbt check > tests/target/p11-r1-te-check.log`, once, alone. It was started in a detached subshell and I waited with bounded `until grep -q '^done$' <log>` loops. When the check ended, `pgrep` showed no sbt or waiter process left.
- Read-only inspection with bash `grep`, `sed`, `ls`, `tail` and `date` over modules/storage, rag, services and tests. The Grep tool was not available in this session.
- The guard blocked two of my analysis commands (X1 "variable as command word" on a `for` loop, then K1 on a regex containing `.*`). I did not work around them. I reran the same questions as plain fixed-string greps.

TEST RESULTS (T10), all from p11-r1-te-check.log:

Result: `[success] Total time: 1016 s`, with `[info] Test marker updated after 9 passing test tasks`. No failed test and no error. The text "job j FAILED" in the log is an expected-failure line printed by a Hadoop test (the Hadoop suites report 0 failed).

Per sbt task. The summary lines do not name their project, so I list them in log order. The log has two summary blocks, because `check` runs the test tasks twice. Both blocks agree:
| task (log order) | passed | failed | ignored |
|---|---|---|---|
| 1 | 353 | 0 | 0 |
| 2 | 57 | 0 | 0 |
| 3 | 212 | 0 | 0 |
| 4 | 372 | 0 | 1 |
| 5 | 435 | 0 | 0 |
| 6 | 100 | 0 | 0 |
| 7 | 499 | 0 | 0 |
| 8 | 201 | 0 | 0 |
| 9 | 375 | 0 | 0 |
Block 1 also has nine 0-total tasks and one task with 50 passed and 1 ignored. Block 2 has the order 353, 212, 372, 57, 435, 100, 499, 201, 375. Task 9 (375) is `integrationTests`: its per-suite totals below sum to exactly 375.

Per `tests/` folder (final run, "Test run ... finished" lines, all 0 failed, 0 ignored):
- adversarial: 278 tests in 23 suites.
- integration: 90 tests in 8 suites (PipelineDeterminism 11, ErPolicyV2Rules 12, ErConflictNeverMerges 13, SlowClient 4, ErAdjudication 22, KnownGraphRead 18, LogRedactionHttp 7, QueryLifecycle 3).
- contracts: 7 tests in 1 suite (ErLabelerQueueSpec).
- end-to-end: no folder exists.
- Sum: 278 + 90 + 7 = 375.

Excluded by tag: `build.sbt` lines 33 to 36 (`commonSettings`) pass `--exclude-tags=Aws,AwsIntegration` to every project's tests. The only tagged suite in the repo is `AwsStoresContractSuite` (modules/storage/src/test/.../StoresContractSuites.scala). It is the only ignored test: "0 failed, 1 ignored, 0 total". It needs live AWS and is left for Phase 14.

New tests in this phase, all green:
- My nine files, 79 tests: CompressedInputSpec 13, ConfigOmissionSpec 9, MissingMetadataRuntimeSpec 6, ReorderedAuthorsSpec 7, StaleVectorSpec 6, UnicodeQuestionSpec 9, KnownGraphReadSpec 18, LogRedactionHttpSpec 7, SlowClientSpec 4.
- Owner specs, 26 tests: `Round1ConfigSpec` (core) 10, `ReadTimeoutSpec` (services) 4, `StaleVectorsSpec` (rag) 5, `P11EmptyInputSpec` (spark) 7. `Round1ConfigSpec` runs twice in the log (core is cross-built for Scala 3 and 2.12), 10 each time.
- Total 105 new tests, 0 failed.

The 8 wave-1 red tests are green:
1. ConfigOmissionSpec "CFG-1 a blank or whitespace-only value is never accepted for a required variable" (D1)
2. ConfigOmissionSpec "CFG-3 a secret-looking value is never echoed in a refusal message" (D2)
3. StaleVectorSpec "STALE-1 hits of another embedding model are excluded or labelled stale" (D3)
4. StaleVectorSpec "STALE-1 hits of an old template version are excluded or labelled stale" (D3)
5. StaleVectorSpec "STALE-3 the current hits next to a stale one are kept" (D3)
6. SlowClientSpec "SLOW-1 stalled request bodies do not take the service away from other callers" (D4)
7. SlowClientSpec "SLOW-2 a stalled body does not stay open forever: the server answers or closes it" (D4)
8. SlowClientSpec "SLOW-3 many connections with an unfinished header do not block a normal call" (D4)
The suites that hold them finished with ConfigOmissionSpec 0 failed of 9, StaleVectorSpec 0 failed of 6, and SlowClientSpec 0 failed of 4 (10.6 s, down from about 50 s while red). I read the suite totals from the log. I did not re-check each test name in the log, because MUnit prints only suite lines at this verbosity.

VALIDATION RESULTS:
Task 1, the layout check. No reader depends on partition directories or on `partitionedBy`, so I added no test.
- `grep -rn "partitionedBy"` over modules/*/src/main and tests/: no match. `partition` in storage, rag, services and tests matched only unrelated code: `Items.scala:137/140` (DynamoDB partition-key queries), `ItemTables.scala:43` and `SemanticStage.scala:125` (`hits.partition`).
- `modules/storage/src/main/scala/org/scholarchain/storage/LoadManifest.scala`: its doc comment at line 24 says "L2: storage reads no Parquet". The entry parser (lines 75 to 95) accepts only format CSV or JSONL and only paths under `export/`. It rejects anything else with "only CSV and JSONL are loaded". `rows` only has to be a whole number >= 0 (`whole`, lines 60 to 64), so a zero-row export file is accepted. The manifest has no `partitionedBy` field.
- Storage never lists a directory. `FileGraph.scala`, `FileGraphReads.scala` and `LoadService.scala` have no `Files.list`, `Files.walk`, `newDirectoryStream`, `listFiles`, `window=` or `.parquet`. The `FileGraph` and Neptune and DynamoDB loaders read only the files the manifest names under `export/`.
- Layout change vs readers. The change affects only the Parquet tables and the Spark-internal `load-manifest.json` partition metadata. Spark's own reader (`ExportJob.readTable`) handles it. spark-engineer's `P11EmptyInputSpec` covers that, 7 of 7 green.
- Not tested, and not testable from `tests/**`: an empty Spark run followed by a storage load of its real export. T4 forbids a `sparkAnalytics` dependency, and an empty-export fixture would only repeat the "rows = 0" case the manifest parser already accepts. I did not write that test.

ASSUMPTIONS:
- The second summary block and the second round of "Test run" lines are the repeated test pass inside `check`. I took the per-folder counts from the final run. The first run has the same suite count (175 versus 176 lines in the final one, with `Round1ConfigSpec` and the 2.12 core cross-run explaining the difference), and every line in both has 0 failed.
- "Which task is which project" is unverified. Only task 9 (375) is attributed, by the exact suite sum.

RISKS:
- `QueryLifecycleSpec` printed a negative duration (-1.204 s) in its finished line. This is a clock quirk in the output, not a failure. All 3 tests passed.
- `SplitBoundarySpec` takes 145.7 s and dominates the integrationTests time. `check` takes about 17 minutes and runs the tests twice.
- The empty-run to storage-load path is covered only in two halves: spark by `P11EmptyInputSpec`, storage by the manifest's accepting zero-row files.

MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none.
BLOCKED-ON EVIDENCE: none (the two guard blocks above were not retried in blocked form).
NEXT GATE: code-reviewer wave for Phase 11 repair round 1. The orchestrator applies the coverage update below to `coverage-map.md`.

Counts (summary): passed 375 in integrationTests (278 adversarial, 90 integration, 7 contracts), 0 failed, 0 skipped. All other tasks 0 failed. The only ignored test is `AwsStoresContractSuite` (1, AWS-tagged).

Coverage by requirement (the nine files, rows as numbered in the map): 1b CompressedInputSpec; 2b UnicodeQuestionSpec; 4b ReorderedAuthorsSpec; 7d and 8 KnownGraphReadSpec; 10b MissingMetadataRuntimeSpec; 11c StaleVectorSpec and `StaleVectorsSpec`; 19e SlowClientSpec and `ReadTimeoutSpec`; 20 LogRedactionHttpSpec; 21 ConfigOmissionSpec and `Round1ConfigSpec`; 7c `P11EmptyInputSpec`.

Coverage update (final verdicts for `coverage-map.md`):
- Row 11c, stale model or template on the read side: GAP becomes COVERED. StaleVectorSpec STALE-1 (model), STALE-1 (template) and STALE-3 are green after rag-engineer's fix (D3). The control STALE-0 and STALE-2 stay green. rag's own `StaleVectorsSpec` adds 5 tests.
- Row 19e, timeouts and stalled clients: GAP becomes COVERED. SlowClientSpec SLOW-1 to SLOW-3 are green after service-engineer's read timeout (D4), with `ReadTimeoutSpec` 4 tests.
- Row 21, configuration omissions: COVERED for 11 variables, and the blank-value part (D1) and the secret-echo part (D2) are now COVERED too. The "full-environment omission, consumer exit" sub-gap and W1 stay as the map had them, since I made no change there. W1 is mitigated by CFG-1 and `Round1ConfigSpec`.
- Row 7c, empty input to Spark's own logic: GAP becomes COVERED by spark-engineer's `P11EmptyInputSpec` (7 tests, green). The coverage sits in `modules/spark`, not in `tests/**`. The gap was a WEAK finding for spark-engineer, and its fixes (D5 to D7) are in.
- Other rows: no change. The layout check found no reader that needs a new test, so no row is added or changed for it. The rows my wave-1 report already marked COVERED (1b, 2b, 4b, 7d, 8, 10b, 20) stay COVERED, and all their tests are green in this run.

Exposed defects: none in this run. All 8 wave-1 defects (D1 to D4) are fixed and green. D5 to D7 were found and fixed by spark-engineer in its own wave.

Residual risk:
- Verdicts rest on reading test bodies and on green runs, not on mutation runs.
- Real Spark output feeding a real storage load is not run end to end. The two sides are tested separately, with local fixtures.
- AWS-tagged tests are never run in `check` and remain for Phase 14.
