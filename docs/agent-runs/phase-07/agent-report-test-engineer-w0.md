STATUS: COMPLETE (the requested fix is done and integrationTests is green; `sbt check` itself FAILED, in spark-engineer's area, evidence below)
OWNER: test-engineer
WORK ORDER: Phase 07 wave 0 follow-up, decision L4. Update the integrationTests fake env map for core's replaced storage keys.
FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/tests/adversarial/AdvSupport.scala (FakeEnv map only)
COMMANDS RUN:
- grep over tests/ for DATA_BUCKET, VECTOR_INDEX, DYNAMODB_TABLE, dataBucket, vectorIndex, dynamoTable, test-data-bucket, test-vector-index, test-table. The only hits were the three removed env names in AdvSupport.scala (lines 78, 80, 82).
- XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt -batch integrationTests/test
- XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt -batch check (output redirected to the scratchpad file check.txt)
- ps, pgrep and `tail --pid` to wait for my own sbt run. No processes of mine remain.
TEST RESULTS:
- integrationTests/test: Passed: Total 191, Failed 0, Errors 0, Passed 191 (it was 121 failed of 191 before). Skipped/ignored: 0, as shown in the "0 ignored" lines I saw.
- sbt check: exit code 1, 29:59 total. Suite lines I observed in this run, in output order:
  - Total 212, Failed 0
  - Total 191, Failed 0 (integrationTests)
  - Total 57, Failed 0
  - Total 191, Failed 0 (I did not map this second 191 to a module)
  - Total 201, Failed 0
  - sparkAnalytics: "Failed: Total 324, Failed 1, Errors 0, Passed 323"
  - Failed test: org.scholarchain.spark.Wave1Spec, "job 2: oversize pairs are read only when asked for". It failed with "java.util.concurrent.TimeoutException: test timed out after 10 minutes" (661.875s). The Wave1Spec run finished with 1 failed, 0 ignored, 20 total.
  - Only the sparkAnalytics failure was reported as an error; I did not see any other failing suite. markTestRun did not run because check failed.
VALIDATION RESULTS: The check failure is not in tests/**. integrationTests is green inside check as well (191 of 191).
ASSUMPTIONS:
- The fake values are obviously fake, with no real names: test-bucket-raw, -curated, -graph, -rag, -artifacts, -logs, -reports, test-vector-bucket, test-table-prefix, neptune.test.invalid, and arn:aws:iam::000000000000:role/test-neptune-load.
- The Wave1Spec timeout comes from concurrent load: spark-engineer was running sbt and other sbt JVMs were active. I did not verify this and could not rerun in isolation. It may also be a real slow or hanging path in that test.
- The scratchpad check.txt is shared; it also holds other sessions' older output, but the lines above came from my own run's timestamps (4:10 to 4:40 PM).
RISKS: Wave1Spec may be flaky under load. Concurrent sbt runs by other agents slow every suite (SplitBoundarySpec took 139s). No assertion or expected value was weakened or changed.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: spark-engineer (for the `sbt check` failure only)
BLOCKED-ON EVIDENCE: /home/majorandres/scholarchain/modules/spark/src/test/scala/org/scholarchain/spark/Wave1Spec.scala, test "job 2: oversize pairs are read only when asked for". Observed: "java.util.concurrent.TimeoutException: test timed out after 10 minutes". Spark also logged "Encountered error while reading file file:///tmp/sc-bad-.../er/assignments/part-r-00001.json" in the same run, but that may be an intentional bad-input case (the log line could not tell). Full output is in /tmp/claude-1001/-home-majorandres-scholarchain/b7a733e3-2481-42a1-b140-7527aca83bd6/scratchpad/check.txt.
NEXT GATE: spark-engineer to rerun Wave1Spec in isolation and fix the timeout or the spec. Then `sbt check` must be rerun by an agent that observes it pass.

Counts (observed):
- integrationTests/test: passed 191, failed 0, ignored 0.
- check: see the suite totals above. The only failure is sparkAnalytics (323 passed, 1 failed).

Coverage by requirement: the existing integrationTests suites (191 tests) now load core configuration again through the fake env, so none of their requirement coverage was changed. Expected paths built from `test-data-bucket`: none exist in tests/**, so no expected value changed. Hadoop's output base now derives from `storage.buckets.curated`, which the fake env sets to test-bucket-curated.

Exposed defects: none in production code from my tests. The sparkAnalytics Wave1Spec timeout is the one failure, reported above.

Residual risk: the Wave1Spec timeout is unresolved and unverified in isolation. Also, tests/** does not assert that the new required env vars are individually required; that would belong in core's own config tests, and I did not add such a test.
