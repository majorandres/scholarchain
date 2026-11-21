STATUS: COMPLETE for the hadoop change. `sbt check` did not pass; it failed only in `sparkAnalytics`, which spark-engineer owns.
OWNER: hadoop-engineer
WORK ORDER: Phase 07, wave 0 follow-up (decision L4). Update the hadoop test and README for core's new storage keys.

FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/modules/hadoop/src/test/scala/org/scholarchain/hadoop/UnitSpec.scala. In test "P4-26 8b", the fake env map now uses fake values for the new required variables. These are `SCHOLARCHAIN_BUCKET_RAW`, `_CURATED`, `_GRAPH`, `_RAG`, `_ARTIFACTS`, `_LOGS`, `_REPORTS`, `SCHOLARCHAIN_TABLE_PREFIX` and `SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN`. `SCHOLARCHAIN_VECTOR_BUCKET` and `SCHOLARCHAIN_NEPTUNE_ENDPOINT` were kept. `SCHOLARCHAIN_DATA_BUCKET`, `SCHOLARCHAIN_VECTOR_INDEX` and `SCHOLARCHAIN_DYNAMODB_TABLE` were removed. The assertions are unchanged, so the test still checks that core rejects look-behind ≤ markup.
- /home/majorandres/scholarchain/modules/hadoop/README.md, line 75 (the output-path table row) and lines 94-96. They now say `storage.buckets.curated` / `SCHOLARCHAIN_BUCKET_CURATED`, and `s3://<curated bucket>/...`.
- No production source was changed. My grep of `modules/hadoop` outside `target/` for `dataBucket`, `DATA_BUCKET`, `VECTOR_INDEX`, `DYNAMODB_TABLE`, `vectorIndex` and `dynamoTable` found only the lines above. It was run before the edits, and the one run after the edits (in the `hadoop/test` command) printed nothing.

COMMANDS RUN:
- grep over `modules/hadoop` for the removed names.
- One sed attempt on the two files, blocked by the guard (class X1) before it ran. I did not retry it or work around it. I made the edits with the Edit tool instead.
- `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt -batch hadoop/test`
- `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt -batch check` (output saved to /tmp/claude-1001/-home-majorandres-scholarchain/b7a733e3-2481-42a1-b140-7527aca83bd6/scratchpad/check.out)
- ps and grep to look at progress.

TEST RESULTS:
- `hadoop/test`: Passed 201, Failed 0, Errors 0.
- `sbt check`: exit 1 after 1742 s. Before the failure it printed "Passed: Total 212", "191", "57" and later "201", "191" (all with 0 failed). The hadoop 201 is among them. The log does not label which module produced each of the other counts.
- The failure is `[error] (sparkAnalytics / Test / test) sbt.TestsFailedException`. The forked Spark test JVM (`sbt.ForkMain`) ended with exit code 137, so it was killed (SIGKILL, most likely out of memory). It reported "Total 0, Failed 0, Errors 0, Passed 0".
- The log also holds a Spark `CANNOT_PARSE_JSON_FIELD` stack trace ("clusterSize", a string where an INT was expected). I did not trace its source, and it is not in the hadoop module. Spark tests were running in the same checkout while spark-engineer changed `modules/spark/**`.
- Because the `sparkAnalytics` tests failed, the later check stages did not run to completion. That includes `integrationTests`, where I saw `GiantTeamSpec` and `CommonNamesSpec` pass before the kill. `markTestRun` did not run, so `.claude/.last-test-run` is not updated.

VALIDATION RESULTS: The L4 fix is verified by `hadoop/test` (201 of 201). `sbt check` is not green, and that is not from my area.

ASSUMPTIONS:
- The fake values for the new variables are obviously fake. The role ARN uses account 000000000000.
- I read "other agent's in-progress area" to cover the `sparkAnalytics` kill, since the work order named `modules/spark` explicitly.

RISKS: Orchestrator or spark-engineer should rerun `sbt check` once `modules/spark` is stable and memory is free. The kill at exit 137 may also be memory pressure from several sbt and Spark JVMs running at once.

MANUAL ACTION REQUIRED: Rerun `sbt check` after spark-engineer finishes, to get a green run and the marker update.

BLOCKED-ON OWNER: none for the hadoop change. The `sbt check` failure is in spark-engineer's area (`sparkAnalytics`).
BLOCKED-ON EVIDENCE: `[error] (sparkAnalytics / Test / test) sbt.TestsFailedException: Tests unsuccessful`, with `sbt.ForkMain ... failed with exit code 137`, at line 2038-2039 of /tmp/claude-1001/-home-majorandres-scholarchain/b7a733e3-2481-42a1-b140-7527aca83bd6/scratchpad/check.out.

NEXT GATE: Rerun `sbt check` once `modules/spark` and `tests/**` are stable. Then code-reviewer review.

Job graph, Counters, Output paths: unchanged and not run. This was a test and docs fix only. The only output-path change is in the README text, which now names the curated bucket as the output base.

No background processes of mine remain. The wait loops I started all exited, as their completion notifications show. Nothing was committed, no AWS call was made, and nothing outside `modules/hadoop/**` was touched.
