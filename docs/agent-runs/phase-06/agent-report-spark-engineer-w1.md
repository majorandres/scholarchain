STATUS: COMPLETE
OWNER: spark-engineer
WORK ORDER: Phase 06 wave 1, jobs 1 to 4 (canonical tables, coauthorship graph, collaboration metrics, connected components), the hand-checkable fixture, and the S9 run-manifest plumbing. Work order: docs/agent-runs/phase-06/prompt.md.

FILES CREATED (all under /home/majorandres/scholarchain/modules/spark/):
- src/main/scala/org/scholarchain/spark/RunContext.scala: `SparkVersions`, `JobParams`, `InputIdentity`, `WindowSpec`, `RunContext` (S9 run ID), `RunReport` (counters, ratios, invariants, timings) and `SparkSupport.session` (Pregel checkpoint interval, event log, shuffle partitions).
- src/main/scala/org/scholarchain/spark/Inputs.scala: explicit `Schemas` for the S1 inputs, FAILFAST readers, J09 and ER identity readers.
- src/main/scala/org/scholarchain/spark/Rejects.scala: the shared rejects table and the `split` helper (endpoint existence check).
- src/main/scala/org/scholarchain/spark/CanonicalBuilder.scala: job 1.
- src/main/scala/org/scholarchain/spark/CoauthorGraphBuilder.scala: job 2, plus `windowsFrame` and `withWindows`.
- src/main/scala/org/scholarchain/spark/CollaborationMetrics.scala: job 3.
- src/main/scala/org/scholarchain/spark/ComponentsJob.scala: job 4 (GraphX).
- src/main/scala/org/scholarchain/spark/Pipeline.scala: `Pipeline.run` and `execute`, `GraphOutputs` (S8 Parquet layout), `RunManifestWriter`, and `Main` (URI-based command line).
- src/test/scala/org/scholarchain/spark/Fixture.scala: the fixture graph written in the J09 and ER wire formats, and the shared local Spark session.
- src/test/scala/org/scholarchain/spark/Wave1Spec.scala: 20 tests.
- src/test/scala/org/scholarchain/spark/RunSpec.scala: 13 tests.
- README.md: inputs, S9 run ID, identity and window rules, job semantics, partitioning and shuffle table, what reaches the driver, limits.

FILES MODIFIED: none outside my own new files. I did not touch build.sbt, core, infra/ or scripts/.

How wave 2 extends this: add jobs 5 to 11 as new objects in the same package. Add fields to `PipelineResult` and calls in `Pipeline.run`. Add `table(...)` lines in `GraphOutputs.write` for the new tables. Add counters through the same `RunReport`. The run ID, windows and versions come only from `RunContext`. New parameters go into `JobParams`, which is hashed into the run ID.

COMMANDS RUN (all with XDG_RUNTIME_DIR=/tmp/claude-1001/x and sbt -batch):
- `sbt sparkAnalytics/compile`
- `sbt sparkAnalytics/scalafmt sparkAnalytics/Test/scalafmt sparkAnalytics/Test/compile`
- `sbt "sparkAnalytics/testOnly org.scholarchain.spark.*"` three times. Run 1 had 2 munit timeouts, because the 30 s default was too short for a first test that starts Spark. Run 2 had 1 failure: the malformed-line test used `count()`, which does not parse fields, so I changed it to `collect()`. I did not re-run `testOnly` after that fix. The `sbt check` below ran after it.
- `sbt sparkAnalytics/scalafmt sparkAnalytics/Test/scalafmt`, then `sbt -batch check`. This was the last command and ran after my last source change.

TEST RESULTS:
- `sbt check` succeeded: "Test marker updated after 9 passing test tasks", total time 8 min 35 s. Observed totals: core 179, entityResolution 212, sparkAnalytics 212 (core 179 + 33 spark), hadoop 201, integrationTests 191, entityResolutionKeys 57. No failures.
- Wave1Spec: 20 tests, 0 failed. RunSpec: 13 tests, 0 failed. These are the two spark suites.
- Wave1Spec passed on its first complete run, 20 of 20. In the earlier run, 18 of 20 passed and the other 2 only hit the munit timeout. No expectation needed changing after the code ran.
- Red evidence is by inspection only: there was no earlier source, so every test fails without the change.

VALIDATION RESULTS:
- Invariants on the fixture: all hold (`report.allInvariantsHold`, 0 violations for every invariant). The P5-18 check returns 1 when I give one R01 mention a wrong cluster size, so it does detect a violation.
- Two runs over the same fixture inputs give the same run ID, counters, ratios and sorted Parquet rows for every table. This is tested.
- Not run: a run on the real J09 and ER inputs (wave 3), an event-log run (S10), `packageJobs`, an EMR run (S11, deferred).

ASSUMPTIONS (decisions I took that you may want to override):
1. Singleton, `oversize_block_not_compared` and `missing_blocking_key` match paths mean "unresolved". Such a mention's node is its own mention ID (S2), not the ER `canonicalId` that the singleton assignment holds. Two unresolved mentions of one real person are two nodes.
2. "A canonical ID the ER output does not hold" is implemented as a mention or work with no ER assignment, or a canonical work with no work record. The reject codes are `MENTION_NOT_IN_ER`, `WORK_NOT_IN_ER`, `WORK_NODE_MISSING`, `RESEARCHER_NODE_MISSING`, `TOPIC_NOT_FOUND`, `INSTITUTION_NOT_FOUND` and `PAIR_*`. The fixture exercises it with a mention and a work that have no assignment.
3. A canonical work's year is the smallest year of its source works. A conflict is counted, and a work with no year is in no window (not even `all`). The window of a pair is the canonical work's year, not the candidate's year.
4. Team size is the number of distinct researcher nodes of the canonical work. Coauthors on a paper is team size minus 1.
5. Oversize pair candidates are excluded by default, behind the job parameter `--include-oversize-pairs` (hashed into the run ID). Consequence: T_r, A_r and M_r include oversize works, but C_r and W_r do not unless the flag is set. This is in the README under Limits.
6. Components use ranks of node IDs in byte order as GraphX vertex IDs. The component ID is the smallest member node ID. Ties for the largest component report the smallest ID. The resolved scope is the induced subgraph with components recomputed.
7. The vertex set of a window is the nodes with a work in that window. `averageCoauthorsPerPaper` is null when P_r is 0 (edge-only nodes).
8. The run ID excludes the commit SHA and any output path (S9). The commit SHA is recorded in the manifest but not hashed.

RISKS:
- Test speed. Spark specs add about 1.5 min to `sbt check`. They need `spark.sql.codegen.wholeStage=false` and AQE off in the test session; with those off the whole-stage compilation was the cost. The test session is the only place these are set.
- The P5-18 check assumes the assignment rows of a resolved canonical ID do not exceed its cluster size. If a cluster also counts non-mention members such as researcher records, `n < size` is allowed. Real data may still flag some IDs. Wave 3 will report the count, not drop it.
- `Main` loads configuration through `ConfigLoader.loadFromProcessEnvironment()`, which requires the `SCHOLARCHAIN_*` variables (region, buckets and so on) even for a local run. Wave 3 has to set placeholders in the command's environment.
- The local run in wave 3 cannot use `sbt run` (Spark is Provided). Options: `sparkAnalytics/Test/runMain org.scholarchain.spark.Main ...` or spark-submit. I did not try either.
- J09 pair candidates carry source work IDs. Pairs from works that have no ER work assignment are rejected and counted, not repaired.

MANUAL ACTION REQUIRED: none. The human should note the provisional configuration defaults from wave 0 and assumption 5 above.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Wave 2 (spark-engineer, jobs 5 to 11). A Stop or SubagentStop check might name files under infra/ or scripts/. They are not mine; I did not touch them.

## Graph and metric counts (fixture, run ID derived from the fixture inputs; the manifest records it, I did not copy it into this report)
Fixture inputs are 11 source works (10 canonical), 26 author-paper rows, 17 pair candidates, 25 mentions with ER assignments, 13 researcher nodes. The windows are `all` (1 to 9999), `2023` and `2024`, from `cfg.spark.windows`, inclusion rule `publication-year`. Every value below is hand-counted in Wave1Spec from the fixture table in the Fixture.scala doc comment. None was pasted from code output.

Fixture table (source works and their authors, in author order):
- W01 2023: R01 R02 R03 and a ghost mention (no ER assignment).
- W02 2024: R01 R02. W03 2023: R03 R04, which also exists as openalex W3 (same canonical work). W04 2024: R04 R05.
- W05 2023: R06 R07 R08. W06 2024: R09 R10 (venue S404 is not in the venue table).
- W07 2023: R11 alone. W08 2024: R12 (mention a), R12 (mention b), R10.
- W09 2024: R05 and U1 (U1 is one unresolved mention).
- W10 no year: R11 R03. GHOSTW: R01, with no work record and no assignment.

Job 1:
- Researcher nodes: 13 = 12 resolved + 1 unresolved (U1, node ID = its mention ID, `resolved=false`). Mentions with assignments: 25 (26 author-paper rows minus the ghost mention).
- Mention counts: R01 3, R03 4, R04 3, R10 2, R11 2, R12 2, U1 1.
- R12 has no researcher record, so its display name is the smallest raw name in byte order, "R. Twelve" ('.' sorts before 'a').
- Canonical works: 10. W03's `sourceWorkIds` has 2 entries. Works with no year: 1 (W10). Works whose venue ID is not in the venue table: 1.
- Team sizes: W01 3, W02 2, W03 2, W04 2, W05 3, W06 2, W07 1, W08 2, W09 2, W10 2.
- AUTHORED edges: 21 = 26 rows - 2 rejected - 3 collapsed duplicates (the W3 copies of R03 and R04, and R12's second mention in W08).
- Topic edges: 4 distinct (W01-T1, W01-T2, W02-T1, W03-T1 from two source works). Affiliations: 2 distinct (R01-I1 from two mentions, R02-I2). 2 venues, 2 topics, 2 institutions.
- Rejects, 5 in total (0 silently dropped): authored `MENTION_NOT_IN_ER` 1, authored `WORK_NOT_IN_ER` 1, workTopic `TOPIC_NOT_FOUND` 1 (T9), affiliations `INSTITUTION_NOT_FOUND` 1 (I9), coauthor-graph `PAIR_MENTION_NOT_IN_ER` 1 (the ghost's pair).

Job 2 (pair candidates):
- 17 read, 1 rejected, 1 self-pair dropped (R12 mention a with R12 mention b), 15 kept, 2 duplicate rows collapsed, 13 distinct (pair, work) rows, 1 of them without a year, excluded from every window.
- Edges: `all` 11, `2023` 7, `2024` 5. Joint publications: `all` 12, 2023 7, 2024 5.
- R01-R02 is repeated: in `all` it has joint count 2, first year 2023, last year 2024, supporting works W01 and W02. In 2023 and in 2024 it has joint count 1.
- U1's edge (R05-U1) has `bothResolved=false`. 10 of the 11 `all` edges have both ends resolved. Every `all` edge has `nodeA` < `nodeB`.
- Edge ID = `StableIds.coauthorEdgeId(nodeA, nodeB, window, "spark-graph-v1")`.
- With `--include-oversize-pairs`, the one oversize pair adds an edge: `all` 12, 2023 8, 2024 5. The run ID changes.

Job 3 (P C T A M W, works responsible for M):
- Window `all`, 13 nodes. Coauthor sum is 22 and W sum is 24, equal to 2 times 11 edges and 2 times 12 joint publications.
  - R01 and R02: P2 C2 T3 A1.5 M2 [W01] W3.
  - R03: P2 C3 T3 A1.5 M2 [W01] W3.
  - R04: P2 C2 T2 A1.0 M1 [W03, W04] W2.
  - R05: P2 C2 T2 A1.0 M1 [W04, W09] W2.
  - R06, R07, R08: P1 C2 T2 A2.0 M2 [W05] W2.
  - R09: P1 C1 T1 A1.0 M1 [W06] W1.
  - R10: P2 C2 T2 A1.0 M1 [W06, W08] W2.
  - R11: P1 C0 T0 A0.0 M0 [W07] W0. R12: P1 C1 T1 A1.0 M1 [W08] W1. U1: P1 C1 T1 A1.0 M1 [W09] W1.
- Window 2023, 8 nodes: R01 and R02 P1 C2 T2 A2.0 M2 W2. R03 P2 C3 T3 A1.5 M2 W3. R04 P1 C1 T1 A1.0 M1 [W03] W1. R06, R07, R08 P1 C2 T2 A2.0 M2 [W05] W2. R11 P1 C0 T0 A0.0 M0 [W07] W0.
- Window 2024, 8 nodes: R01, R02, R04, R09, R12, U1 each P1 C1 T1 A1.0 M1 W1. R05 P2 C2 T2 A1.0 M1 [W04, W09] W2. R10 P2 C2 T2 A1.0 M1 [W06, W08] W2.
- Rows: 13 + 8 + 8 = 29. Every row carries `window`, `windowStart`, `windowEnd`, `metricVersion` and `runId`. The six measures are separate columns, and no combined score column exists.

Job 4 (connected components, GraphX):

| Window | Scope | Nodes | Edges | Components | Largest | Fraction | Singletons | Largest ID |
|---|---|---|---|---|---|---|---|---|
| all | all | 13 | 11 | 4 | 6 | 6/13 | 1 | R01 |
| all | resolved | 12 | 10 | 4 | 5 | 5/12 | 1 | R01 |
| 2023 | all | 8 | 7 | 3 | 4 | 0.5 | 1 | R01 |
| 2023 | resolved | 8 | 7 | 3 | 4 | 0.5 | 1 | R01 |
| 2024 | all | 8 | 5 | 3 | 3 | 3/8 | 0 | R04 (tie of two size-3 components) |
| 2024 | resolved | 7 | 4 | 3 | 3 | 3/7 | 0 | R09 |

- Components in `all`/`all`: {R01 R02 R03 R04 R05 U1}, {R06 R07 R08}, {R09 R10 R12}, {R11}.
- Component IDs are the smallest member node ID, for example U1's component ID is R01.

## Partitioning and shuffle
Full detail is in /home/majorandres/scholarchain/modules/spark/README.md.
- Input gzip JSON is few and not splittable, so the first stage has one task per file (J09 has 2 parts per directory, ER has 1 gzip file). Later stages use `spark.sql.shuffle.partitions` (`--shuffle-partitions`, Spark default 200). AQE is on in production.
- Shuffle boundaries:
  - Hash exchange plus aggregate on `entityId`, `mentionId`, `workNodeId`, (`nodeId`, `workNodeId`) and (`window`, `nodeA`, `nodeB`).
  - Joins on `mentionId` and `workId` (two joins for pair mapping on `researcherA` and `researcherB`).
  - A `distinct` on (`nodeA`, `nodeB`, work, year).
  - A full outer join on (`window`, `nodeId`) for metrics.
  - A range-partitioned sort plus `zipWithIndex` for GraphX ranks.
  - GraphX Pregel supersteps (checkpoint interval 5, in `cfg.spark.checkpointDir/run=<run>`).
- Windowing is a broadcast of the window table (a handful of rows), with no shuffle. Components run as one GraphX graph per (window, scope), so 6 runs.
- Driver-side data is bounded: `head()` of one aggregate row, `count()` scalars, `collect()` of `groupBy` aggregates (reject reasons under 20 rows, per-window sums, summaries of windows x 2 scopes), and the small JSON manifests. There is no `toLocalIterator`, no graph or full-table collect, and no driver-side graph build. The tests collect fixture-sized tables.
- Stage DAGs, partition counts and shuffle bytes from the event log: not run yet (wave 3, S10).

## Output paths
- Parquet layout under `<out>/run=<runSegment>/` (written by `GraphOutputs.write`, mode `errorifexists`):
  - nodes: `nodes/type=researcher|work|venue|topic|institution`
  - edges: `edges/type=authored`, `edges/type=has-topic`, `edges/type=affiliated-with`, `edges/type=coauthored-with/window=…`
  - metrics: `metrics/type=collaboration/window=…`
  - components: `components/type=membership/window=…/scope=…`, `components/type=component/window=…/scope=…`, `components/type=summary`
  - rejects: `rejects/stage=…`
  - `run-manifest.json`
- The tests write to temp directories. The fixture integration test (`RunSpec`) reads them back: researchers 13, authored 21, coauthored-with 23 (11 + 7 + 5), metrics 29, rejects 5, and 14 outputs listed in the manifest.
- No real-data output exists yet.
- Test and check logs: /home/majorandres/scholarchain/modules/spark/target/w1-test2.log and /home/majorandres/scholarchain/modules/spark/target/w1-check.log. `w1-test.log` is the first run, which hit the munit timeout.
- Nothing was written to S3, and no AWS or EMR commands were run.
