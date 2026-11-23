# spark-engineer, wave 2 (repair round 1) — report (saved verbatim by the orchestrator)

STATUS: COMPLETE
OWNER: spark-engineer
WORK ORDER: Phase 11, wave 2, repair round 1, finding W2. Run the Spark jobs on empty input. Fix any defect that exposes.

FILES CREATED:
- modules/spark/src/test/scala/org/scholarchain/spark/P11EmptyInputSpec.scala

FILES MODIFIED:
- modules/spark/src/main/scala/org/scholarchain/spark/CanonicalBuilder.scala
- modules/spark/src/main/scala/org/scholarchain/spark/CoauthorGraphBuilder.scala
- modules/spark/src/main/scala/org/scholarchain/spark/CollaborationMetrics.scala
- modules/spark/src/main/scala/org/scholarchain/spark/TemporalComparison.scala
- modules/spark/src/main/scala/org/scholarchain/spark/Pipeline.scala

OUTPUTS (logs):
- /home/majorandres/scholarchain/modules/spark/target/p11-r1-spark-red.log (red run, before any fix)
- /home/majorandres/scholarchain/modules/spark/target/p11-r1-spark-iter2.log and /home/majorandres/scholarchain/modules/spark/target/p11-r1-spark-iter3.log (intermediate runs)
- /home/majorandres/scholarchain/modules/spark/target/p11-r1-fmt.log
- /home/majorandres/scholarchain/modules/spark/target/p11-r1-spark-check.log (final `sbt check`)

EMPTY-INPUT DECISION: an empty run SUCCEEDS with zero counts. It is not refused.
- Why: the code already treats a window with no rows as a valid result. Job 4 writes "one row per (window, scope), including windows with no node". Job 6 uses `getOrElse(0L)` per window. `S2OversizeSpec` already has a window with no rows.
- Refusing would make an empty period look like a code failure.
- Undefined ratios stay null, as the code's own convention says (`largestComponentFraction`, `participationCoefficient`, `averageCoauthorsPerPaper`). Nothing is NaN or Infinity.

COMMANDS RUN:
- `pgrep -af java`, before sbt, to confirm no other sbt process was running.
- `sbt "sparkAnalytics/testOnly org.scholarchain.spark.P11EmptyInputSpec"`, four times (the last-but-one run was the red log).
- `sbt sparkAnalytics/scalafmt sparkAnalytics/Test/scalafmt`, which reformatted 1 file.
- `sbt check`, once, alone, which ended in `[success]`.
- `git status --short modules/spark`.
- Stopped all my background wait commands. No `tail --pid` process remains.
- Two Bash calls were blocked by the guard (a relative log path after `cd`, and a command containing `set`-like text via sed). I did not work around them. I redid the work with absolute paths and the Edit tool.

TEST RESULTS:
- New spec `P11EmptyInputSpec`: 7 tests.
- Red run before any fix, from the first test run in `p11-r1-spark-red.log`:
  - That run died at compile (the `HadoopConfig` import was missing from the test). The red state below comes from the first real run, the one that compiled. Its result was 5 failed, 2 passed. Two of the failures were my test's own mistakes, not defects, and I fixed them in the test.
  - The mistakes were these. The test assumed the bridges table was empty, but it has one row per node with a null coefficient. It also asserted a counter name that was missing.
- Red tests that exposed real defects:
  1. "W2 empty: a run over no work, no pair and no researcher succeeds with zero counts". It crashed with `SparkException: Value at index 0 is null` at `CanonicalBuilder.scala:83`, where `sum` over no row is null.
  2. "W2 empty: the write and the export complete and the manifests have no NaN". Same crash.
  3. "W2 isolated: the write and the export complete, and the manifests have no NaN". `ExportJob.readTable` failed with `AnalysisException UNABLE_TO_INFER_SCHEMA`. A partitioned Parquet write of zero rows creates no file, so the table has no schema.
  4. "W2 isolated: summaries, invariants and rejects stay valid". The counter `job2.edges[window=all]` was missing when there were no edges.
- Defects found along the way, in the empty run, after the job 1 fix:
  - `TemporalComparison.scala:261` also read null sums (`Value at index 0 is null`).
  - `job3.metricRows[window=W]` and the related counters were missing for windows with no rows. This was fixed together with the `job2` counters.
- Green: all 7 `P11EmptyInputSpec` tests pass in the final run (0 failed, 7 total).
- Hand-computed expectations in the isolated graph, each checked in the tests:
  - Each node has P 1, C 0, T 0, A 0.0, M 0, W 0 and degree 0.
  - Each node is a component of size 1: 3 components, largest size 1, 3 singletons, fraction 1/3.
  - Coreness is 0 for every node.
  - Communities: 3 distinct communities.
  - Bridges: crossCommunityDegree 0, communitiesTouched 0, participationCoefficient null.
  - Paths: no FOUND status, and every listed pair is NO_PATH or SELF_PAIR.
  - Steps: 0 rows.
  - The write, the export and the manifests complete, with no `NaN` or `Infinity` in any JSON file.
- Full empty input (no works, no mentions, no pairs, no researchers, no assignments): jobs 1 to 10, the write and the export complete.
  - Every data table has 0 rows.
  - Components summary: nodeCount 0, componentCount 0, `largestComponentFraction` null.
  - No NaN or Infinity in any table. All invariants hold.
- Not tested: the "NO_PATH for isolated nodes" case is checked only through the status set, not through a specific listed pair. The path pair sampling on the isolated fixture lists none of its own.
- Existing Spark tests are still green. The 13 suites sum to 146 tests: `R2SnapshotSpec` 4, `R2MinorSpec` 9, `S2OversizeSpec` 7, `P11EmptyInputSpec` 7, `S2LaunchSpec` 10, `R2OversizeSpec` 10, `ExportSpec` 20, `NameKeySpec` 6, `R2ConfigSpec` 5, `Wave1Spec` 20, `RunSpec` 17, `Wave2Spec` 23, `R2CommunitiesSpec` 8.

VALIDATION RESULTS: final `sbt check`, saved to `p11-r1-spark-check.log`. It ended with `[info] Test marker updated after 9 passing test tasks` and `[success] Total time: 925 s (0:15:25.0), completed Nov 22, 2026, 7:18:36 PM`. No failure lines. Per-task `Passed` totals, in the log order, excluding the 0-total tasks:
- 372 (1 ignored)
- 353
- 212
- 57
- 435
- 100
- 499
- 201
- 375

The log prints a second summary block after these: 50 (1 ignored), 353, 372 (1 ignored), 57, 212, 435, 100, 499, 201, 375. These are duplicates of the same tasks, plus the 50. All have Failed 0 and Errors 0.

The sbt summary lines do not name their projects. I attribute the 146 above to `sparkAnalytics` by the "Test run org.scholarchain.spark.*" lines, not by a labelled total.

METRIC VERSION: `SparkVersions.Metric` is unchanged.
- No value that non-empty input produces has changed. The fixes only turn a crash or a missing counter into a defined result on empty input: null-safe sums, and zero counters for windows with no row.
- Run IDs for the existing non-empty fixtures are unchanged (existing tests with hand-fixed run values pass).
- No test checks "run ID changes", because the metric definition did not change.

ASSUMPTIONS:
- A window with no rows in job 2 or job 3 should report counter value 0, not an absent key. This follows law 5 (report counts).
- An empty Parquet table is written unpartitioned. The load manifest then records `partitionedBy` as empty for that table.
- `ctx.windows` includes the widest window "all". The tests confirm it for the isolated case.

RISKS:
- Layout change for empty tables (`Pipeline.scala`, `GraphOutputs.table`): a zero-row table that is normally partitioned by `window` or `scope` is now unpartitioned. A downstream loader that assumes the partition directories exist would find a flat file. `ExportJob.readTable` handles it (the column is a plain column and is cast to string). The storage loaders were not checked, because they are outside my paths. storage-engineer or test-engineer should confirm that no loader requires partition directories for an empty table.
- New counters now exist with value 0 for windows with no rows (`job2.edges`, `job2.jointPublications`, `job3.metricRows`, `job3.nodesWithEdgesButNoPublications`, `job3.metricRowsWithOversizeWorks`). Any consumer that treated "key absent" as "window empty" would change. No test in `modules/spark` or `tests/` referenced such behaviour.
- I did not run a local Spark run on the repository fixtures beyond the tests, and no EMR step.

MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none.
BLOCKED-ON EVIDENCE: none.
NEXT GATE: test-engineer reruns `sbt check` and records the counts (wave 2 step), then the code-reviewer wave.

Graph and metric counts (isolated fixture, windows all, 2024, 2023, run ID `sc-run:v1:` derived by `RunContext.create` for each fixture):
- 3 researcher nodes (R01, R02, R03).
- 0 edges, 0 pairs.
- Window all: 3 metric rows. Window 2024: R01 and R02, 2 rows. Window 2023: R03, 1 row.
- 3 components of size 1, 3 singletons.
- Counters for window `all` are in the test's `res.report`. The exact run ID differs per run and is not hard-coded.

Partitioning and shuffle: tests run with `shuffle-partitions` 2 and `local[2]`. Nothing was collected on the driver beyond the fixture-sized test reads and the existing per-window bounded collects. The new code adds one bounded collect per window (job 2, job 3), no new shuffle.

Output paths: test outputs go to temp directories created by the test (`Fixture.tempDir`), not into the repository. The Parquet and JSON they write are `run=<segment>/` trees with `load-manifest.json`, `run-manifest.json` and `export/`.
