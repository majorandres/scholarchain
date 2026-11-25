STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 14, decision K22, round-2 re-review (read-only). Checks the round-2 fixes for round-1 findings 1, 2, 3, 6 and 7, and the infra README part of finding 5, plus the K21 README paragraph and regressions.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: Reported, not observed. I read /tmp/claude-1001/k22r2-check.log and it matches the work order:
- line 5752 "Passed: Total 520" (sparkAnalytics)
- line 5755 "Test marker updated after 9 passing test tasks"
- line 5756 "[success] Total time: 1028 s ... 2:26:28 AM"
- K22CorenessSpec: "0 failed, 0 ignored, 3 total" in both passes (lines 2361 and 5249)

One correction to the timing: the check did not start at about 02:09. The log's first lines are the scalafmt checks at 01:52:14 to 01:52:17, and the first test pass ends at 02:09:19 (line 2867). The reported last Spark write at 01:51:37 is still before the check started, so the conclusion holds.

VALIDATION RESULTS:

Finding 1 (the manifest names the wrong method):
- Pipeline.scala:421 now emits `KCoreJob.MethodText` (KCoreJob.scala:53-55). The text names the "distributed h-index iteration (Lu et al. 2016)" and says `job8.rounds` counts the degree pass plus every h-index sweep, including the final one.
- The new test (K22CorenessSpec.scala:47-54) reads the value through `RunManifestWriter.methods(ctx)("kcore")("method")`. That is the same function the manifest writer calls at Pipeline.scala:523, so the test reads the real emitted value, not the constant.
- The old string "iterative degree pruning, checkpointed each round" contains "pruning" and lacks "h-index iteration", so the test fails on it.
- A repo-wide grep for "degree pruning" outside docs/agent-runs finds nothing. Every remaining "peeling" in modules/spark describes the replaced method or the test oracle, not the production method.

Finding 2 (the unmeasured "tens of rounds" claim):
- A repo-wide grep for "tens of rounds" outside docs/agent-runs finds nothing.
- MethodLimits.scala:75-77, KCoreJob.scala:34-38 and README:333-334 now give the O(n) worst case and say real-graph rounds are "not yet measured".
- MethodLimits.KCore still contains "clique" (line 69) and "oversize" (line 71), as R2MinorSpec.scala:155-156 requires.

Finding 3 (the per-round log line):
- KCoreJob.scala:111 prints only the round number (an Int) and the changed-row count (a Long, from `count()`). Nothing graph-sized reaches the driver.
- The module has no logger, and its other driver output is also `println` (Pipeline.scala:717, ExportJob.scala:850), so the new line matches.
- The check log shows the lines, for example the lollipop fixture at lines 2353-2357: 4, 2, 2, 2, 0 rows changed, which is 6 rounds.

Finding 6 (the peeling oracle in production code):
- `PeelingOracle.corenessByPeeling` is now in src/test (PeelingOracle.scala:14-60). Grep finds no main code that references `corenessByPeeling` or `resultPartitions`.
- I cannot diff it against the old text. What I can check is consistent with my round-1 read:
  - It reads `resultPartitions` from `spark.sql.shuffle.partitions`.
  - It uses the same `restrictTo` joins and does a k-level remove-below-k pass in an inner stable loop.
  - It returns `CorenessRun(done, rounds, k - 1)`.
  - It is the same code as phase-06 diff-spark.patch:2878-2889.
  - Tracing it on disjoint K2..K8 gives 1 + 7×2 = 15 rounds and maxK 7, which matches my round-1 trace.
- Imports: PeelingOracle uses functions._ (col, lit, count, coalesce), DataFrame and StorageLevel. KCoreJob still uses StorageLevel (line 109), SparkSession (`build`) and functions._. No unused import.

Finding 7 (wording):
- The `CorenessRun` scaladoc (KCoreJob.scala:7-9) now defines rounds correctly.
- The test name (K22CorenessSpec.scala:56) says "disjoint cliques", and its scaladoc (line 9) says "disjoint (not nested)".

K21 README paragraph:
- README:24-27 matches Inputs.load (Inputs.scala:216-233):
  - The manifest decides which datasets exist.
  - `Some(0L)` gives an empty frame with the dataset's schema, and the path is not read.
  - `Some(_)` is read with FAILFAST, so a missing path fails with Spark's "Path does not exist" error, which names the path.
  - `None` throws, naming the manifest.
- This closes K21 review finding 4.

Infra README:
- Lines 424-425 (3600 s per step; the `spark` stage sets 5400 s) match variables.tf:19 and :51 and main.tf:36. No envs root overrides `stages` or `step_timeout_seconds`.
- Line 442 and lines 447-450 match: only scripts/emr/stage-args/dblp-only/spark.json:24 passes `--shuffle-partitions 64`, and the enriched spark.json does not.

Regressions:
- The `coreness` logic (KCoreJob.scala:60-120) matches my round-1 read, with only the `println` added.
- The output columns and the `CorenessRun` shape are unchanged.
- RunContext/SparkVersions is not in git status.
- The only new or changed test files are K22CorenessSpec and PeelingOracle, so no existing expected value moved.
- The session-start git status matches the six Spark files in the spark round-2 report, the three infra-engineer files, and the untracked .terraform.lock.hcl.
- I had no diff, so the claim that Pipeline.scala changed only at line 421 rests on the spark-engineer's report.

ASSUMPTIONS:
- I did not check the O(n) worst-case bound for the h-index iteration against the literature. It is consistent with the path example, which I traced at about n/2 rounds.
- The orchestrator again supplied no textual diff. This review rests on full-file reads plus the session-start git status.

RISKS:
- With `--deploy-mode cluster`, the per-round line goes to the driver container's `stdout`. The human read the run-6 diagnosis from `stderr.gz`, so the run-7 convergence lines will be in the other file.
- There is still no round cap (carried by design). A long tail runs until the 5400 s step timeout, and then `job8.rounds` is never written.
- The h-index sweep cost on tier-small is unmeasured. Run 7 is the first real measurement.

MANUAL ACTION REQUIRED:
- Human: decide the 5400 s budget (finding 4, carried).
- Human: delete the untracked infra/terraform/modules/workflow/.terraform.lock.hcl and .terraform/ before the commit and `plan.sh --require-clean`.
- Human: run the EMR spark stage.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none (the diff was not supplied; see ASSUMPTIONS)
NEXT GATE: The human's commit review, with finding 8 below either fixed by spark-engineer (documentation only) or accepted. Then package, plan p14-ap7-analytics-on-9, and run 7.

VERDICT: APPROVE

ROUND-1 FINDING STATUS
- 1 (MAJOR, manifest names the wrong method): closed.
- 2 (MINOR, "tens of rounds"): closed. A related, separate unmeasured claim is new finding 8.
- 3 (MINOR, no per-round log or cap): closed for the log line. The configured round cap is carried by design (domain-engineer and human, if ever chosen).
- 4 (MINOR, 5400 s budget): carried to the human.
- 5 (MINOR, stale `--shuffle-partitions` docs): the infra/terraform/README.md part is closed. The experiments/manifests/exp-b-burst.json:5 part is carried (still present; experiment-engineer, at the gate).
- 6 (MINOR, oracle in main): closed.
- 7 (MINOR, wording): closed.
- K21 finding 4 (README input rule): closed.

FINDINGS (ranked, most severe first)
| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 8 | MINOR | /home/majorandres/scholarchain/modules/spark/README.md:324-325; /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/KCoreJob.scala:22-23; /home/majorandres/scholarchain/modules/spark/src/test/scala/org/scholarchain/spark/PeelingOracle.scala:8-9; /home/majorandres/scholarchain/modules/spark/src/test/scala/org/scholarchain/spark/K22CorenessSpec.scala:5 | A reader of the README or scaladoc. The README says peeling "took about 1000 rounds, about 16 hours, on the dblp-only tier-small run". | The claim is stated as a measurement, but it is a projection attributed to the wrong run. In run 6, k-core started at 06:35Z at about 1 round per minute, and the step was cancelled at 06:44:43Z, so about 9 rounds ran. The "1000 rounds, 16 h" comes from an old code comment ("about 1000 rounds" on the phase-06 local real run). The measured peeling count is 438 rounds on local tier-main. This is the same class as round-1 finding 2: a documentation claim not supported by evidence (review item 11). It is not emitted into the run manifest, so it is MINOR. I missed it in round 1. | spark-engineer | decisions.md:409-412 ("from 06:35Z at about 1 round per minute"; "The code comment ... says about 1000 rounds on real data, so about 16 h"). decisions.md:390-391 (cancelled 06:44:43Z). phase-06/diff-spark.patch:2884 ("about 1000 rounds" on the phase-06 real run). phase-06/r4-results/r4-run-manifest.json:745 and r3, w3 run1 and run2: `"job8.rounds": 438`. |
| 4 | MINOR (carried) | /home/majorandres/scholarchain/infra/terraform/modules/workflow/variables.tf:51 | See round 1. | See round 1. | infra-engineer (value); human decision | Unchanged since round 1, by design. |
| 5b | MINOR (carried) | /home/majorandres/scholarchain/experiments/manifests/exp-b-burst.json:5 | A reader of the exp-b-burst manifest (profile dblp-only). | It still states that the committed stage files pass no `--shuffle-partitions`, which is now false for dblp-only spark.json:24. | experiment-engineer | Grep of experiments/ for "shuffle-partitions" still hits exp-b-burst.json:5. |

FINDINGS BY OWNER
spark-engineer: 8
infra-engineer: 4 (carried)
experiment-engineer: 5b (carried)
human: 4 (timeout budget decision)
domain-engineer: none (only if a configured round cap is chosen later)

---
Orchestrator notes (not part of the verdict):
- I accept the timing correction: the round-2 check started at 01:52:14 local (scalafmt check), not at about
  02:09. The last Spark write (01:51:37) still comes before it.
- Finding 8 goes to spark-engineer now. It is documentation and comments only, followed by `sbt check` and a
  narrow re-check, so the commit set is clean by morning.
- The "about 16 h" projection in decisions.md is the human's own reading of the code comment, and it stays as
  the human's words. A note is added there with the measured peeling count, 438 rounds on the local phase-06
  tier-main runs.
