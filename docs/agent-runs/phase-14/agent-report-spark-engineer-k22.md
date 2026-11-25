STATUS: COMPLETE
OWNER: spark-engineer
WORK ORDER: Phase 14, decision K22 item 1 (KCoreJob round count), read-only answers for item 2

RULE RULING
- Collecting a window's edges to the driver breaks the rule, even with a size guard, so I did not implement it.
- CLAUDE.md "Architecture invariants": "Spark never collects the full graph, or all-pairs paths, on the driver."
- KCoreJob scaladoc (old line 22): "The driver never holds the graph."
- modules/spark/README.md "What reaches the driver": "No table, graph, label table or path set is collected." and "There is no `toLocalIterator` and no driver-side graph build."
- The edge list of a window is the graph. A guard only bounds how often the rule is broken.
- I did not read the course specification. It is not in my read roots (no checkout found under /home/majorandres). The ruling rests on CLAUDE.md and the README.
- Alternative implemented: (a), the distributed h-index iteration (Lu et al. 2016).
- The new tests passed and the full `sbt check` passed after the change. I have not run anything on EMR.

CHOSEN METHOD AND ROUND BOUND
- Each node starts at its degree (0 without a coauthor). Each round sets it to the h-index of its neighbours' values, until nothing changes. The fixed point is exactly the coreness, so the values equal the peeling values.
- h-index is computed distributed: `collect_list` per (window, src), `sort_array` descending, then `array_max(transform(nvs, (x, i) -> least(x, i + 1)))`.
- Why (a) over (b) and (c): (b) still needs a pass per distinct k, and (c) only makes peeling's rounds cheaper without reducing them.
- Round bound: in practice the round count follows how far a node's degree is from its coreness, not the number of distinct k. I expect tens of rounds on collaboration graphs. This is not measured on real data. The EMR run will show it.
- Worst case is O(n) rounds, for example a path (about n/2). Peeling is equally bad there.
- A second limit: one node's neighbour values go into one array on one executor, so a single node's degree must fit in executor memory.
- Driver-held state: only the loop counters and one count per round. The edge list and node list never reach the driver.

WHAT `job8.rounds` MEANS NOW
- It is the degree pass (round 1) plus every h-index sweep, including the final sweep that changes nothing.
- Output schema (`window`, `nodeId`, `coreness`) and `CorenessRun(coreness, rounds, maxK)` are unchanged. `maxK` is the maximum coreness.
- The existing assertion `job8.rounds >= 3` (Wave2Spec:916) still passes unchanged.

FILES CREATED
- /home/majorandres/scholarchain/modules/spark/src/test/scala/org/scholarchain/spark/K22CorenessSpec.scala

FILES MODIFIED
- /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/KCoreJob.scala
  - Scaladoc rewritten at lines 10 to 43.
  - New `coreness` at line 52.
  - Old peeling kept as `private[spark] corenessByPeeling` at line 118, used by tests only.
- /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/MethodLimits.scala
  - Line 75: the limit text is reworded. This text is emitted in the manifest `limits` list. The "clique" and "oversize" strings that R2MinorSpec checks are untouched.
- /home/majorandres/scholarchain/modules/spark/README.md
  - "Job 8 (k-core)" section from line 319, its limits bullet, and the per-job table row.
  - I did not add the K21 README gap (the J09 manifest input rule, records 0 → empty frame). Leave it for the gate.
- git status also shows infra/terraform and scripts/emr/stage-args/dblp-only/spark.json as modified. Those are infra-engineer's parallel edits, not mine.

COMMANDS RUN
- `sbt sparkAnalytics/scalafmt sparkAnalytics/Test/scalafmt`: it reformatted 1 source file in each project.
- `sbt "sparkAnalytics/testOnly org.scholarchain.spark.K22CorenessSpec"`.
- `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt check` in the foreground, log in /tmp/claude-1001/k22-check.log.
- Read-only `grep`, `sed`, `git status`.
- One stray `python3 - <<EOF print(1)` as a no-op. I should not have run it. It touched no files.
- A `bash -c` wrapper for polling was blocked by guard class X1. I did not work around it. It is not an obstacle to this work.
- No AWS call. I did not touch `.claude/.last-test-run`.
- I started several background polling loops. Their processes have exited. `pgrep java` shows 0 processes at the end.

TEST RESULTS
- K22CorenessSpec: 2 passed, 0 failed.
- Final `sbt check`:
  - `[info] Test marker updated after 9 passing test tasks`
  - `[success] Total time: 1028 s (0:17:08.0), completed Nov 24, 2026, 1:41:45 AM`
- Per-project counts in the check log: 57, 396 (1 ignored), 360, 212, 451, 123 passed, 0 failed.
- The ERROR lines in the log (stage 32546) appear identically in both passes. They come from an existing test that expects a task failure, and that test passes.
- Existing KCore tests are unchanged and pass: Wave2Spec "job 8" tests, RunSpec, ExportSpec, R2OversizeSpec, P11EmptyInputSpec.

New tests (K22CorenessSpec)
- "K22: nested cliques K2..K8: coreness n - 1, in 2 rounds where peeling needs over 15"
  - The hand values are n - 1 for each clique Kn.
  - The test asserts new rounds <= 3 and old rounds >= 15.
  - It also asserts old rounds > 5 × new rounds.
- "K22: lollipop in two windows: hand values, equal to peeling, empty graph handled"
  - The graph is K5 plus a tail of 5 nodes plus an isolated node.
  - Values are 4, 1 and 0, with maxK 4.
  - The test asserts new rounds are between 4 and 8, equal to the peeling result, and an empty input is handled.
- Negative check: the first test runs `corenessByPeeling`, which is the old method. It gives the same values but at least 15 rounds. The test's assertions (new rounds <= 3 and old > 5 × new) fail if `coreness` were the old peeling code, so the test discriminates. I did not separately run the test against a reverted `coreness`.

ITEM 2 ANSWERS (spark.sql.shuffle.partitions about 64; read-only)
- Output content: no change. The h-index iteration and the other jobs are deterministic in their values regardless of partition count. Wave2Spec's partition-invariance test (about line 262 to 275, label propagation under 1 and 7 partitions) covers this for communities.
- Run ID: not affected. RunContext.scala about 154 to 183 hashes the J09 run ID, the ER run ID, the adjudication cache sha256 and the config and params text. `shufflePartitions` appears only at RunContext:247 and 260, as a session setting, and is not part of that text. I did not trace every hashed value to its source.
- Layout: it changes the file count and layout of the output tables, and the checkpoint tasks. Part-file names and row order within files can differ. Sorted contents are equal.
- Other readers:
  - The only reader in `modules/spark/src/main` is `KCoreJob.corenessByPeeling` (`resultPartitions`, line 120), now test-only. The new `coreness` no longer reads it.
  - Pipeline.scala and ExportJob.scala only parse and set `--shuffle-partitions`.
  - Tests set it explicitly.
  - Community labels are partition-invariant, as the Wave2Spec test shows.

VERSION ANSWER
- `SparkVersions.Metric` (RunContext.scala:12, "spark-metrics-v1"), Graph and Schema: no bump needed.
- Coreness values are identical by construction, because the h-index fixed point equals peeling coreness. The tests check this against hand values and against the peeling method.
- Only `job8.rounds` changes. It is a reported diagnostic count. Its meaning changed (peeling rounds to degree pass plus sweeps) and its magnitude drops. It is not a metric value and not in the output tables.
- The meaning change is documented in the scaladoc and README. A bump is optional. It would change the version label on every output row for no value change. Your call.

ASSUMPTIONS
- "Same output schema" means the columns `window`, `nodeId`, `coreness` (Int), with `maxK` as the maximum coreness.
- Edges are distinct pairs per window. As in peeling, degree counts rows, so a duplicate edge would count twice in both methods.

RISKS
- Real-data round count and per-round time on tier-small are untested. A round joins about 1.5M directed edges with the value table and does a `collect_list`.
- An extremely high-degree node holds its whole neighbour array in one task.
- The worst case is chain-like low-degree structure.
- Reading `jobN.rounds` from run 6 against run 7 compares different meanings.

MANUAL ACTION REQUIRED
- Human: review the choice of (a) at commit time.
- Human: run the EMR spark stage. I submitted nothing.
- Human or infra-engineer: `--shuffle-partitions 64` in scripts/emr/stage-args/dblp-only/spark.json. That file is infra-engineer's.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer review, then the human's commit review. The EMR run of the spark stage is the real-data check of the round count.

Graph and metric counts
- No pipeline-scale run was made. Local fixtures only.
- Window and run ID: fixture windows (all, 2023, 2024) in the check run.
- K22 test counts: 7 cliques (K2..K8, 35 nodes) gave coreness 1 to 7, in 2 rounds (peeling gave at least 15). Lollipop gave 11 nodes per window in 2 windows (22 in all), 6 to 8 rounds. I did not record the exact peeling round figures.

Partitioning and shuffle
- Per round: one shuffle join of the directed edges with the values, one `groupBy` on (window, src), one left join on (window, nodeId), and one reliable checkpoint of the value table (one per round, down from two).
- Partition count follows `spark.sql.shuffle.partitions`. Nothing in the new `coreness` reads it, and there is no `coalesce`.
- No EMR DAG was observed.

Output paths
- No outputs were written by me beyond local test temp dirs. Real output stays `metrics/type=kcore/window=…` under the run root. The full check log is /tmp/claude-1001/k22-check.log.

---
Orchestrator check (not part of the agent's report):
- `/tmp/claude-1001/k22-check.log` ends with `[info] Test marker updated after 9 passing test tasks` and
  `[success] Total time: 1028 s ... 1:41:45 AM` (local). The run started at about 01:24:37. The last change to
  the four Spark files was at 01:07:10 local, before the run. The final pass shows sparkAnalytics 519 passed
  (517 after K21 plus the 2 new tests). `pgrep -c java` is 0.
- `git status`: the three modified Spark files plus the new `K22CorenessSpec.scala`, infra-engineer's three
  files, and the untracked `.terraform.lock.hcl` (see `agent-report-infra-engineer-k22.md`).
- The agent ruled that driver-side Batagelj-Zaversnik breaks the CLAUDE.md invariant, and implemented the
  distributed alternative (a). The human chooses at commit time.
- `/tmp/claude-1001/run6-driver.log` (142 MB, written at 01:01 local) is not named in this report. Its
  writer is to be confirmed by the human. It is outside the repository.

## Round 2: code-reviewer findings 1, 2, 3 (log line only), 6 and 7 (verbatim)
STATUS: COMPLETE
OWNER: spark-engineer
WORK ORDER: Phase 14, decision K22, round 2: fix review findings 1, 2, 3 (log line only), 6 and 7.

FILES CREATED:
- /home/majorandres/scholarchain/modules/spark/src/test/scala/org/scholarchain/spark/PeelingOracle.scala: `PeelingOracle.corenessByPeeling` (finding 6). The body is moved over unchanged, apart from two comments I trimmed.

FILES MODIFIED (all under modules/spark):
- src/main/scala/org/scholarchain/spark/KCoreJob.scala
  - :7-9, the `CorenessRun` scaladoc now defines rounds as the degree pass plus h-index sweeps, including the final unchanged sweep (finding 7).
  - :34-36, "tens of rounds" removed. It now says the real-graph round count is not yet measured and that there is no round cap. The O(n) worst case, a path, is kept (finding 2).
  - :50-54, new `KCoreJob.MethodText`.
  - :111, `println("kcore round N: C rows changed")` once per round, after the changed-row count (finding 3).
  - `corenessByPeeling` removed from main (finding 6). The `StorageLevel` import is still used.
- src/main/scala/org/scholarchain/spark/Pipeline.scala:421: `methods.kcore.method` now uses `KCoreJob.MethodText` (finding 1). The text is "distributed h-index iteration (Lu et al. 2016), checkpointed each round; job8.rounds counts the degree pass plus the h-index sweeps, including the final sweep that changes nothing".
- src/main/scala/org/scholarchain/spark/MethodLimits.scala:75-77: the `KCore` limit text now says O(n), for example a path, and that real-graph rounds are not yet measured (finding 2).
- README.md
  - Job 8 paragraph: the "tens of rounds" claim is replaced with the O(n) worst case plus "not yet measured". It mentions the per-round driver line. It points to `PeelingOracle` in the test tree and says "disjoint cliques".
  - "Inputs (S1)": one short K21 paragraph. The J09 `_export-manifest.json` decides. Records 0 gives an empty frame with the dataset's schema. Records > 0 with a missing path is an error naming the path. An unlisted dataset is an error.
- src/test/scala/org/scholarchain/spark/K22CorenessSpec.scala
  - new test at :47.
  - The old test is renamed to "disjoint cliques K2..K8 ..." and its scaladoc says "disjoint (not nested)".
  - Both peeling comparisons now call `PeelingOracle`.

New test (finding 1): "K22: manifest methods.kcore names the h-index iteration and what job8.rounds counts". It reads the emitted text through `RunManifestWriter.methods(ctx)("kcore")("method")`, not through the constant. It asserts the text contains "h-index iteration", "2016", "job8.rounds counts the degree pass plus the h-index sweeps" and "final sweep that changes nothing", and that it does not contain "pruning". A stale string fails it.

COMMANDS RUN (all observed):
- `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt sparkAnalytics/scalafmt sparkAnalytics/Test/scalafmt "sparkAnalytics/testOnly org.scholarchain.spark.K22CorenessSpec"`
- `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt check`, in the foreground, logged to /tmp/claude-1001/k22r2-check.log. The shell moved it to the background after 180 s. I did not start a second copy and waited on the process until it finished.
- Without the `XDG_RUNTIME_DIR` prefix, sbt failed to start with AccessDeniedException on /run/user/1001. I reran with the prefix.
- Read-only greps and `pgrep`.

TEST RESULTS:
- K22CorenessSpec: 3 passed, 0 failed, with the new manifest test and the renamed test. It ran after scalafmt, which changed K22CorenessSpec.scala on disk (formatting only).
- `sbt check`, run after my last source change. Last lines of the log:
  - `[info] Test marker updated after 9 passing test tasks`
  - `[success] Total time: 1028 s (0:17:08.0), completed Nov 24, 2026, 2:26:28 AM`
- Two "job j FAILED" lines in the log are the output of expected-failure tests inside passing suites.

VALIDATION RESULTS:
- The algorithm, output schema, existing expected values and SparkVersions are untouched.
- Round counts in the log from K22CorenessSpec: the disjoint cliques ran 2 rounds, and the lollipop ran 6 rounds.
- No sbt or java process was left running after the check. The final `pgrep -a java` printed nothing.

ASSUMPTIONS:
- The module has no logger (no slf4j, log4j or getLogger). Its existing driver output is `println`, as in Pipeline.scala and ExportJob.scala, so the per-round line uses `println` to stdout. If you want a real logger, that is a separate change.
- I wrote "Lu" in ASCII, as the existing code comments do, not "Lü". The 2016 reference matches the existing citation.

RISKS:
- Round cap recommendation: no cap for now. The round count on real data is unmeasured, and a wrong cap would silently return values that are not the coreness. The per-round line now lets the human watch convergence on the next run. If run 7 shows a long tail, a cap would need a core config key (domain-engineer) and a human decision. If one is added, the run should fail or flag an invariant at the cap, not return partial values.
- Run 6 and run 7 `job8.rounds` meanings differ, and no version is bumped. The manifest text and the new test are the record of that.

MANUAL ACTION REQUIRED: None.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none. One guard block occurred: my own `ls` of .claude/.last-test-run was refused (class M1). I did not retry it, and I did not touch the marker directly. The sbt `markTestRun` task updated it.
NEXT GATE: code-reviewer re-review of K22 round 2.

Is /tmp/claude-1001/run6-driver.log (142 MB) written by me in round 1? No. I did not read it.

Graph and metric counts: not applicable. No pipeline run was done this round (window and run ID not applicable).
Partitioning and shuffle: unchanged from round 1. Each h-index sweep is one join, one aggregate and one count.
Output paths: none new. The checkpoint directory and the run-manifest path are unchanged.

Orchestrator check (round 2): `/tmp/claude-1001/k22r2-check.log` ends with "Test marker updated after 9 passing
test tasks" and "[success] Total time: 1028 s ... 2:26:28 AM" (so it started at about 02:09:20). The last
change to the six Spark files was at 01:51:37 local, before the run. No file under modules/spark, infra/terraform or
scripts is newer than the log. sparkAnalytics: 520 passed (519 plus the new manifest test). `pgrep -c java`: 0.
(Correction from code-reviewer round 2: the check started at 01:52:14, with the scalafmt check, not at about
02:09; the conclusion holds.)

## Round 3: code-reviewer finding 8, comments and docs only (verbatim)
STATUS: COMPLETE
OWNER: spark-engineer
WORK ORDER: Phase 14, decision K22, round 3. Fix review finding 8 (comments and docs only).

FILES CREATED: none
FILES MODIFIED (wording only, no code, test logic or expected values):
1. /home/majorandres/scholarchain/modules/spark/README.md:324-326. New text: "(decision K22; it replaced level-by-level peeling: on EMR run 6 (dblp-only tier-small) peeling ran at about one round per minute and was cancelled by the stage timeout after about 9 rounds; the phase-06 local tier-main runs needed 438 peeling rounds)."
2. /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/KCoreJob.scala:22-24. New text: "(Decision K22: on EMR run 6, dblp-only tier-small, peeling ran at about one round per minute and was cancelled by the stage timeout after about 9 rounds; the phase-06 local tier-main runs needed 438 peeling rounds.)"
3. /home/majorandres/scholarchain/modules/spark/src/test/scala/org/scholarchain/spark/PeelingOracle.scala:8-10. New text: "(438 on the phase-06 local tier-main runs; on EMR run 6 it was cancelled after about 9 rounds at about one per minute; which is why `KCoreJob.coreness` no longer uses it)". The semicolon before "which" is awkward. I did not change it.
4. /home/majorandres/scholarchain/modules/spark/src/test/scala/org/scholarchain/spark/K22CorenessSpec.scala:5-6. New text: "Decision K22 (phase 14, run 6): peeling needed 438 rounds on the phase-06 local tier-main runs and was cancelled after about 9 rounds on EMR run 6."
scalafmt reflowed one test file (it reported "Reformatted 1 Scala sources"). Wrapping only.

COMMANDS RUN:
- `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt sparkAnalytics/scalafmt sparkAnalytics/Test/scalafmt`
- `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt check`, logged to /tmp/claude-1001/k22r3-check.log. The shell moved it to the background after 180 s. I waited on that one process and started no second sbt.
- Read-only: grep of the four edited places, and `tail` and `pgrep` on the log.

TEST RESULTS: `sbt check` passed after my last change. The log has no `[error]` lines.
- "[info] Test marker updated after 9 passing test tasks"
- "[success] Total time: 1032 s (0:17:12.0), completed Nov 24, 2026, 3:06:08 AM"
K22CorenessSpec ran in that check: 3 total, 0 failed.

VALIDATION RESULTS: grep confirms 438 and "about 9" appear in all four places. The only other "438" in the module is README.md:715 ("438 rounds, maximum coreness 49"), which I did not touch. I introduced no numbers beyond those in the work order. `pgrep -c java` returned 0 after the run, so no java process is left.

ASSUMPTIONS: "About one round per minute" and "about 9 rounds" come from the work order's EMR run 6 evidence. I did not re-read the manifest or the EMR logs.
RISKS: none. The change is comments and docs only.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer re-check of finding 8, then the human phase gate.

Graph and metric counts: not applicable (no Spark run, no time window, no run ID).
Partitioning and shuffle: not applicable. No job logic changed.
Output paths: only the check log /tmp/claude-1001/k22r3-check.log. Nothing committed, no AWS call, and `.claude/.last-test-run` was updated only by sbt `markTestRun`.

Orchestrator check (round 3):
- The log's first step (the scalafmt check) completed at 02:31:32 local. The four files were last written at
  02:31:11 to 02:31:22, before it. The log ends with "Test marker updated after 9 passing test tasks" and
  "[success] Total time: 1032 s ... 3:06:08 AM". sparkAnalytics: 520 passed. No modules/spark file is newer than
  the log. `pgrep -c java`: 0.
- A grep of modules/spark (*.scala, *.md) for "1000 rounds" and "16 hours" finds nothing. KCoreJob.scala:22-24
  reads as quoted. The change is comment-only, so finding 8 is closed on the orchestrator's check. No
  further code-reviewer pass is run for it, which is disclosed here.
