STATUS: COMPLETE
OWNER: spark-engineer
WORK ORDER: Phase 06, repair-02, wave S2: N1 (P6-13), N2 and N4 (P6-14), modules/spark/** only.

FILES CREATED (all under /home/majorandres/scholarchain/modules/spark/):
- src/test/scala/org/scholarchain/spark/S2OversizeSpec.scala (N1, 7 tests)
- src/test/scala/org/scholarchain/spark/S2LaunchSpec.scala (N2 and N4, 10 tests)
- target/ logs: s2-red-1-n1.log, s2-red-2-n2-n4.log, s2-green-1-n1.log, s2-green-2-n2-n4.log, s2-fmt.log, s2-check.log

FILES MODIFIED (all under /home/majorandres/scholarchain/modules/spark/):
- src/main/scala/org/scholarchain/spark/CanonicalBuilder.scala
- src/main/scala/org/scholarchain/spark/CollaborationMetrics.scala
- src/main/scala/org/scholarchain/spark/Pipeline.scala (seal, methods text, Main)
- src/main/scala/org/scholarchain/spark/SemanticSummaries.scala
- src/main/scala/org/scholarchain/spark/MethodLimits.scala
- src/main/scala/org/scholarchain/spark/RunContext.scala
- src/main/scala/org/scholarchain/spark/ComponentsJob.scala (comment only)
- src/test/scala/org/scholarchain/spark/MiniFixtures.scala
- src/test/scala/org/scholarchain/spark/Fixture.scala
- src/test/scala/org/scholarchain/spark/R2OversizeSpec.scala
- README.md

COMMANDS RUN:
- `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt -batch "sparkAnalytics/testOnly ..."` four times: red N1, red N2/N4, green N1, green N2/N4.
- `sbt -batch sparkAnalytics/scalafmt sparkAnalytics/Test/scalafmt`.
- `sbt -batch check`, output in modules/spark/target/s2-check.log.
- Read-only shell use: `sed -n`, `grep`, `ls`, `pgrep` and `tail --pid` for waiting.
- Disclosure of shell use outside the role list:
  - I used bash `grep` and `sed -n` because the Grep tool was not available in this session.
  - I ran one pointless `python3` heredoc that only printed "no-op". It touched nothing.
  - I used `tail --pid=<sbt pid> -f /dev/null` as a foreground wait on sbt.

TEST RESULTS:

Hadoop rule confirmation (read-only, before coding). It matches "distinct author positions per source workId":
- TeamAndPairJobs.scala J07 groups a work's mentions by `position`, keeps one per position, and sets `size = members.size`.
- J07 writes one author-papers row per kept member, and J08 caps on `team.members.size > params.maxTeamSize`.
- Author-papers rows have `workId` and `position`, so Spark counts `countDistinct(position)` per source `workId`.

Item 1, N1:
- Files: CanonicalBuilder.scala, CollaborationMetrics.scala, SemanticSummaries.scala, MethodLimits.scala, Pipeline.scala (methods and seal), MiniFixtures.scala, S2OversizeSpec.scala, README.md.
- Implementation:
  - Job 1 builds an internal table `workOversize` (workNodeId, sourceWorkCount, oversizeSourceCount, oversize). It is not written to the output, so the graph tables are unchanged.
  - A canonical work is oversize when every source work it merges has more than `maxTeamSize` distinct positions. A source with no author-papers row has team 0.
  - The cap is still `hadoop.maxTeamSize`.
  - Job 3's `oversizeWorkCount` now uses that flag.
  - T_r and M_r still use the distinct-node team size.
- New invariant, per window, counted in `allInvariantsHold`:
  - Key: `job3.allOversizeWorksWithCoauthors[window=W]`, written for every configured window. In r4 that is 3 more invariant keys (all, 2023, 2024).
  - It counts researchers with oversizeWorkCount > 0, oversizeWorkCount == P and C > 0.
  - The same number is also a counter, `job3.researchersAllOversizeWithCoauthors[window=W]`.
  - With `--include-oversize-pairs` the invariant is recorded as 0, because oversize works then do make pairs.
- Red log: s2-red-1-n1.log. It is an assertion red, 6 of 7 failed:
  - metrics: `os` obtained 1 for R02 to R05 and 0 for R11 and R12
  - `metricRowsWithOversizeWorks[window=all]`: obtained 10, expected 8
  - invariant key `job3.allOversizeWorksWithCoauthors[window=all]`: obtained `None`
  - summary text for R02 contained "left out"
  - methods rule lacked "every source work"
  - The first test also failed. Its team sizes (5, 5, 3) passed and only the oversize column differed.
- Green: s2-green-2-n2-n4.log ran S2LaunchSpec, S2OversizeSpec, R2OversizeSpec and R2ConfigSpec, 32 of 32 passed. s2-green-1-n1.log is an earlier attempt with 1 of 17 failing. That was a wrong expectation of mine in the components-limit test, since fixed. The final green for N1 is in s2-green-2 and in s2-check.log.
- Hand-computed fixture (cap 3, all works in 2024, so windows all and 2024 are identical and 2023 is empty):
  - M1 = M1a {R01 R02 R03} + M1b {R01 R04 R05}.
    - Each source has 3 positions, which is not over 3, so Hadoop made 6 pairs: R01-R02, R01-R03, R02-R03, R01-R04, R01-R05, R04-R05.
    - It has 5 nodes, so team size is 5 and each author has 4 coauthors. Not oversize.
  - Z1 = Z1a {R06 R07 R08 R09} + Z1b {R06 R07 R08 R10}.
    - Both sources have 4 positions, so there are no pairs. 5 nodes. Oversize.
  - D1 is one source {R11, R12a, R12b, R01}. It has 4 positions but 3 nodes (R12a and R12b are one researcher). Oversize by positions, no pairs.
  - Expected (P, C, T, A, M, W, os):
    - R01 = (2, 4, 6, 3.0, 4, 4, 1). T is 4 from M1 plus 2 from D1. The oversize count is D1 only.
    - R02 to R05 = (1, 2, 4, 4.0, 4, 2, 0).
    - R06 to R10 = (1, 0, 4, 4.0, 4, 0, 1).
    - R11 and R12 = (1, 0, 2, 2.0, 2, 0, 1).
    - 12 rows per window, 24 in total.
  - Counters:
    - rows with oversize works: 8 (current code gave 10)
    - singletons R06..R12: 7
    - job-4 singletons-with-only-oversize-works counter: 7 in scopes all and resolved (current code gave 5)
    - new invariant: 0 in each of all, 2023 and 2024
  - Cap-mismatch fixture: pairs are made with cap 10 but Spark's cap is 3, on the old X1..X5 works. R02, R03 and R04 have only X1 and X2, both oversize, and C > 0. The invariant is 3 in each of all, 2023 and 2024, and `allInvariantsHold` is false. Green.
- Edge case (a mention in a non-oversize merged work that comes only from an over-cap source version): it is real. That source made no pair, so the researcher has no coauthor from that work, although the work is not labelled and their oversizeWorkCount does not count it. The P6-13 rule is unchanged. It is stated as a limit in `MethodLimits.OversizeWorks` (shown in `methods.oversizeWorks.limits`) and in the README. The invariant cannot see it.
- Also stated: the J09 `_export-manifest.json` does not record J08's cap, so `hadoop.maxTeamSize` must equal it, and the invariant only catches the case where Spark's cap is the smaller one. This is in manifest `methods.oversizeWorks` (keys `rule`, `capSource`, `invariant`, `limits`), `MethodLimits`, and the README under "Identity rules" and "Limits".
- Corrected text: the summary sentence, the components limit (now true under the per-source rule, and it says "while the cap equals the one Hadoop used"), the community, k-core and summaries limits, and the README.

Item 2, N2:
- Files: Pipeline.scala (`Main.resolve`, `Main.OverrideFlags`, `Main.start`), S2LaunchSpec.scala.
- Implementation:
  - `Main.resolve` first checks that each numeric flag parses, giving a clean message with the flag name.
  - It then applies the overrides to a copy of `ScholarChainConfig` and calls core's `ConfigLoader.validate` on it. The bounds are not copied.
  - It returns `Left(all errors)`, and `Main.start` throws `IllegalArgumentException` before the session builder is called.
- Flags that override a validated value: `--effective-diameter-percentile` (spark.diameter.percentile), `--max-path-hops` (spark.paths.maxHops), `--summary-list-size` (spark.summaries.listSize), `--checkpoint-interval` (spark.checkpointInterval).
- `--shuffle-partitions` is a Spark setting, not a core key. It gets its own check, a positive integer.
- No other flag overrides a validated `scholarchain.spark` or `hadoop` value. `maxTeamSize` has no flag. `--master`, `--event-log-dir`, `--commit-sha` and `--include-oversize-pairs` are unvalidated and unchanged. Unknown `--k v` flags are still silently accepted, as before.
- Tests, one per flag with a value core rejects:
  - checkpoint interval 0 and -1
  - max-path-hops 0
  - percentile 1.5 and 0
  - summary-list-size 0
  - shuffle-partitions 0
  - non-numeric values for three flags
  - all errors reported together
  - a valid override works and reaches `JobParams`
  - a bad override stops `Main.start` before the session builder runs
- Red log: s2-red-2-n2-n4.log.
  - Pure compile red was avoided. I added a temporary skeleton `Main.resolve` that did not validate, and an `openSession` with a literal 5, so the tests compile and fail by assertion.
  - 9 of 10 failed. Examples: "expected the override to be rejected, got JobParams(false,0.9,20,3,5,50)"; `NumberFormatException: For input string: "abc"`; "expected exception of type IllegalArgumentException"; the N4 comparison.
  - The valid-override test passed on the skeleton, as expected.
  - Without the skeleton the tests would not have compiled (`Main.resolve` is new).
  - The skeleton was then replaced by the real code.
- Green: s2-green-2-n2-n4.log, 32 of 32 together with the other three specs.

Item 3, N4:
- `Main.start` and `Main.openSession` hold the whole session path. `Main.main` calls `start(a, full, openSession(a, _))`.
- `SparkTest.spark`, the shared test session, is now built by `Main.start` from `SparkTest.sessionArgs`:
  - master local[2]
  - shuffle-partitions 2
  - checkpoint-interval 7, against a configured value of 5
  - local-only settings go through a new `extra` parameter of `SparkSupport.session`, which cannot override the interval.
- The test asserts `SparkTest.spark.sparkContext.getConf.get("spark.graphx.pregel.checkpointInterval") == "7"`, so a regression of `main` to a literal or to the configured value fails it. Red with the literal-5 skeleton, obtained 5 vs expected 7 (comparison failure at S2LaunchSpec.scala:114). Green afterwards.
- The shared test session now runs with interval 7. That only changes how often Pregel checkpoints and not results, and all tests pass.

Existing test expectations changed (R2OversizeSpec.scala, all from the corrected summary sentence):
- The `note` head changed from " Works with more than 3 authors left out of the coauthor counts: " to " Works with more than 3 authors in every source version, left out of the coauthor counts: ".
- The tail changed from "(a work that large makes no coauthor pairs, ..." to "(such a work makes no coauthor pairs, ...". This is 2 occurrences.
- The include-oversize-pairs sentence changed from " Works with more than 3 authors: 2 (their pairs ..." to " Works with more than 3 authors in every source version: 2 (their pairs ...".
- Reason: the label is now per source version, so the old wording "a work that large" would be false. Wave-1 and wave-2 expected values and the other R2OversizeSpec values are unchanged.
- R3Tools' comparison query matches the prefix " Works with more than %", and the new text keeps it.
- No other existing expectation was edited.

Gate: `sbt -batch check` passed after my last file change, log modules/spark/target/s2-check.log, exit 0.
- "Passed: Total" lines, in the order printed in the log: 183, 212, 57, 296, 201, 191. A second pass printed the same set again: 183, 212, 57, 296, 201, 191.
- The log does not label which line belongs to which project. I did not map them.
- The spark specs ran, with these results:
  - S2OversizeSpec 7/7
  - S2LaunchSpec 10 of 10
  - R2OversizeSpec 10 of 10
  - R2ConfigSpec 5 of 5
  - R2MinorSpec 9 of 9
  - R2SnapshotSpec 4 of 4
  - R2CommunitiesSpec 8 of 8
  - Wave1Spec 20 of 20
  - Wave2Spec 23/23
  - RunSpec 17/17
- Marker line: "Test marker updated after 9 passing test tasks".
- One line, "No tests to run for sparkAnalytics / Test / testOnly", appeared in the log. It was a filter message from the check task, and the spark specs ran as listed above.

VALIDATION RESULTS:
- No real-data run was done (wave S3 does r4).
- No change to graph, component, community, k-core or path logic, and no change to the Neptune export columns. `workOversize` is internal and not written. I have not verified table equality on real data. S3 does that.
- All hand values were written into the tests before the red run, and the red logs show them failing against the then-current code.

ASSUMPTIONS:
- A source work's team is `countDistinct(position)` over `in.authorPapers` per source `workId`.
- The source works of a canonical work are the J09 work records that map to it through the ER assignments.
- The new invariant is recorded as 0 when `--include-oversize-pairs` is set, because the check does not apply then. The counter still shows the raw number.
- `Main.params` and `Main.checkpointInterval` were kept, unvalidated, because the existing tests use them. `resolve` validates on top of them.

RISKS:
- A temporary skeleton existed in `Main` for the assertion red (a non-validating `resolve` and a literal 5 in `openSession`). It was replaced by the real code before the green and check runs.
- The README says in the Limits section that the A_r and M_r figures come from the old real run. Those are historical and unchanged.
- r4 will have 33 invariant keys instead of 30, and new counters `job3.researchersAllOversizeWithCoauthors[...]`. The S3 comparison must expect this.
- Expected r4 differences from r3, which S3 should check by hand: `oversizeWorkCount`, `job3.metricRowsWithOversizeWorks`, the job-4 oversize-only singleton counters, the affected summary texts, the methods text and the run ID.
- The run ID also changes, because the configuration digest is unchanged but the run manifest `methods` text is new. It is not part of the run ID derivation, so I expect the run ID to be unchanged. Verify in S3.

MANUAL ACTION REQUIRED: none from the human in this wave. Wave S3 needs the checkpoint cleanup (P6-17) confirmed first.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none

NEXT GATE: Wave S3, the r4 real run, after the human confirms the cleanup of the w3-r1, w3-r2 and w3-r3 checkpoints. Then the S4 `sbt check` and the code-reviewer re-review.

Graph and metric counts (fixture runs, no real data; time windows all, 2023, 2024; run ID is the fixture-derived `sc-run:v1:...` per run, not reported as a single value):
- Merged fixture: 12 metric rows in window all, 12 in 2024, 0 in 2023. 6 edges. The oversize-labelled works are Z1 and D1. Singletons: 7. All invariants 0, including the 3 new ones.
- Cap-mismatch fixture: the new invariant is 3 in each of the three windows, so `allInvariantsHold` is false by design.

Partitioning and shuffle: not measured in this wave (fixture runs only). Job 1 adds one small groupBy on the author-papers input by `workId`, plus a distinct and groupBy over the work-to-source mapping. The result is checkpointed through `Iterative.cp` like the other canonical tables. I did not measure the shuffle size on real data.

Output paths: no pipeline outputs written. Logs are in /home/majorandres/scholarchain/modules/spark/target/: s2-red-1-n1.log, s2-red-2-n2-n4.log, s2-green-1-n1.log, s2-green-2-n2-n4.log, s2-fmt.log, s2-check.log.

Background tasks: I started one background `sbt -batch check` (bydhj5d0e) and several foreground `tail --pid` waits that were moved to the background (br1k2goap, b0xlpqmpn, bvd0t2etl, bnmt48xlf, bqoswsuzk, ba1xphvz2, bxmjy5zpx, byfgl3tnm). I saw a completion notification for each. A final `pgrep` showed no sbt or `tail --pid` process left, only my own shell.
