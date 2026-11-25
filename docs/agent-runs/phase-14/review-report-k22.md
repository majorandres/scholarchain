STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 14, decision K22. Read-only adversarial review of the uncommitted changes (KCoreJob h-index iteration, MethodLimits, spark README, K22CorenessSpec, dblp-only spark.json, workflow variables.tf, infra README).
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: Reported, not observed. I did not watch any command run. I read /tmp/claude-1001/k22-check.log, and it matches the reports: K22CorenessSpec 2 of 2 passed in both passes (log lines 2323 and 5173), sparkAnalytics "Passed: Total 519" (line 5677), "Test marker updated after 9 passing test tasks" (5679), and "[success] Total time: 1028 s ... 1:41:45 AM" (5680). The infra-engineer's terraform fmt and validate results and its jq check are also reported, not observed.
VALIDATION RESULTS:
- The textual diff was not in the work order, and I cannot run `git diff`. Instead I read every changed file in full, plus Iterative.scala, Pipeline.scala (Main.parse, Main.resolve, the manifest `methods`), RunContext.scala, workflow main.tf, run-bounded-pipeline.sh, Wave2Spec (job 8), and the phase-06 r4 evidence. I checked that existing tests are unchanged against the session-start git status: only K22CorenessSpec.scala is new, and no other test file is modified, so no existing expected value moved. The claim that the variables.tf diff is one line rests on the orchestrator's check. main.tf is unmodified and already applies `coalesce(s.timeout_seconds, var.step_timeout_seconds)` at line 36.
- h-index correctness (KCoreJob.scala:52-111):
  - The update is synchronous. `h` and `next` are built from the `values` DataFrame object of the current round. `next` is persisted, counted, and then eagerly checkpointed (`Iterative.cp` = `checkpoint(true)`) before `values` is reassigned and `next` is unpersisted.
  - The formula `max_i min(a_i, i+1)` over a descending sort is the standard h-index. An empty array cannot occur, because rows come from an inner join. `nv` is never null.
  - Isolated nodes, and nodes in `nodes` with no edge, get degree 0 through the left join and `coalesce`, and then 0 again through `coalesce(h, 0)`.
  - Edges are unique per (window, nodeA, nodeB) and contain no self-pairs (CoauthorGraphBuilder.scala:116-136), so degree matches the old method's.
  - Every join and groupBy includes `window`.
  - Values are non-increasing integers of at least 0, and `least` enforces this, so the loop terminates. The pure synchronous sequence from degree is already non-increasing, so `least` does not change the fixed point, which is the coreness (Lü et al.).
  - Output type is Int, with the same columns and rows. `maxK` is the maximum coreness, 0 when empty, as before. `maxK` is read only by tests.
  - I checked the tests' discrimination by hand. With the old peeling code as `coreness`, test 1 gives 15 rounds (more than 3) and test 2 gives 12 rounds (more than 8), so both fail. I traced the lollipop to 6 rounds under the new code. A wrong sort direction would fail Wave2Spec G2 (node B3 would stay at 3).
- Driver: only scalars reach it (one count per round, `values.agg(max).head()`, and the existing bounded per-window collects in `build`). There is no collect, toLocalIterator or broadcast of the graph. Each round does one eager checkpoint into `ctx.checkpointDir`.
- Rule ruling: I agree that driver-side Batagelj-Zaversnik on a window's edge list breaks CLAUDE.md "Spark never collects the full graph ... on the driver".
- No hardcoded thresholds were added. The higher-order functions go through `expr`, which works on Spark 3.5 with Scala 2.12, and the reported 2.12 compile passed.
- Spark arguments: `Main.parse` (Pipeline.scala:575-584) does not depend on order, so `--shuffle-partitions 64` between `--out` and `--commit-sha` is accepted. Main.resolve checks that it is an integer of at least 1 (643, 656-659).
- Run ID: Spark's `deriveRunId` (RunContext.scala:158-172) does not hash the partition count. However, run-bounded-pipeline.sh:326-331 hashes every stage-args file into run_hex, which feeds the Hadoop run IDs, then J09, then the Spark run ID. So the actual Spark run ID of a dblp-only run does change, as it does with any commit. The rules are unchanged, which meets the human's condition. The spark-engineer's claim "not affected" holds only for the Spark derivation rule.
- Partition invariance: every `limit` in spark main is preceded by a total-order `orderBy` on a hash and an ID, and every `collect_list` that reaches an output is sorted. I found nothing whose content depends on the partition count.
- Infra: only SparkStage sets `timeout_seconds`. The 7200 s wait margin is about 14 min (16 min of Hadoop and ER from run 6, plus 90 min).
- `job8.rounds` is not read by storage, rag, services, tests/** or experiments. Only the spark module and archived evidence read it.
ASSUMPTIONS:
- tier-small round counts are unknown. Neither author measured them.
- The phase-06 r4 evidence (docs/agent-runs/phase-06/r4-results/event-log-r4/pipeline-jobs.csv) was a local tier-main run, not EMR tier-small. I use it only as an order-of-magnitude guide.
- `SparkVersions.Metric` does not need a bump, because coreness values are identical by theorem. That holds on condition that finding 1 is fixed, so each run's manifest says which method produced `job8.rounds`.
RISKS:
- The human's order was to "say so and propose the alternative". spark-engineer also implemented the alternative. That is the human's call at commit time.
- Under 64 partitions, job 5 (BFS) partitions grow larger. Spill is possible but not observed.
- Spark's run-manifest does not record the shuffle partition count. Only the pipeline record's stage-args hash does. This predates the change.
- The left-over `.terraform.lock.hcl` and `.terraform/` are ignored per the work order. The human deletes them.
MANUAL ACTION REQUIRED: Human: decide on the 5400 s budget given finding 4. Human: run the EMR spark stage, which is the only real check of the round count.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: The orchestrator did not supply the diff. The review rests on full-file reads and the session-start git status (see VALIDATION RESULTS).
NEXT GATE: spark-engineer fixes finding 1, with a test, and re-runs `sbt check`. Then a re-review of that change, then the human's commit review and plan 9.

VERDICT: REQUEST_CHANGES

FINDINGS (ranked, most severe first)
| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MAJOR | /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/Pipeline.scala:421 | Any post-K22 run, for example AP7 run 7 (dblp-only, tier-small). Its run-manifest.json writes `methods.kcore.method = "iterative degree pruning, checkpointed each round"`, while the same object's `limits[3]` says "The h-index iteration ..." and `job8.rounds` now means "degree pass plus sweeps". | The run's provenance record names the wrong algorithm and contradicts itself. `SparkVersions.Metric` is deliberately not bumped, so this string is the only per-run field that would tell run 6 and run 7 `job8.rounds` meanings apart. A human comparing them is misled. The author says the meaning change is "documented in the scaladoc and README", but not in the manifest. No test asserts the string, so the stale value passes `sbt check`. | spark-engineer | Read Pipeline.scala:420-424 (not in git status, so unchanged by K22). docs/agent-runs/phase-06/r4-results/r4-run-manifest.json:159 shows this exact string is emitted. Grep finds no test that asserts it. |
| 2 | MINOR | /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/MethodLimits.scala:75-77; KCoreJob.scala:34-35; modules/spark/README.md:330-331 | The manifest `limits` text of every run, and the docs, say "on collaboration graphs it takes tens of rounds". | This is an unmeasured claim stated as fact and emitted into every run manifest. The author's own report says "This is not measured on real data." CLAUDE.md requires unsupported claims to be removed, weakened or labelled. | spark-engineer | Read the three locations. Report line 19: "not measured on real data". |
| 3 | MINOR | /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/KCoreJob.scala:77-105 | A window whose convergence takes hundreds of rounds, such as chain-like periphery. | There is no round bound and no per-round driver log of (round, changed). The stage runs until the 5400 s Step Functions timeout, and `job8.rounds` is never written, because the manifest is written at the end. Diagnosis again needs the raw driver log. The old code had the same gap, so this is not a regression. A fail-fast cap must be a configured key, not a literal (domain-engineer for the core key). A per-round log line of two scalars needs no configuration. | spark-engineer (domain-engineer if a config key is added) | Read the loop. It has no cap, no logging, and `report.count("job8.rounds")` only at line 193, after `coreness` returns. |
| 4 | MINOR | /home/majorandres/scholarchain/infra/terraform/modules/workflow/variables.tf:51 | A dblp-only tier-small run in which the jobs before KCore again take about 50 min (run 6). | 5400 s leaves about 40 min for KCore plus jobs 5, 9, 10 and 11, none of which has run on EMR tier-small. In the local r4 evidence those four took about 21.5 min of summed Spark-job wall time (job5-paths 698 s, job9 317 s, job10 191 s, job11 87 s). On EMR, run 6 was about 2.6x slower than r4 before KCore. Neither report estimates whether the stage fits, so a 90-min failed run is plausible. The value was ordered by the human. This is a cost and evidence gap, not a code defect. | infra-engineer (value); human decision | Read pipeline-jobs.csv (r4), the infra report's arithmetic (it covers only the 7200 s outer wait), and the README job order (1, 2, 3, 4, 6, 7, 8, 5, 9, 10, 11). |
| 5 | MINOR | /home/majorandres/scholarchain/infra/terraform/README.md:442 and :448; /home/majorandres/scholarchain/experiments/manifests/exp-b-burst.json:5 | A reader of the docs for the dblp-only spark stage. | Line 448 still lists `--shuffle-partitions` under "Not passed, so the configured defaults hold". The line 442 spark row omits it. exp-b-burst (profile dblp-only) states that "the committed stage files pass no --reducers or --shuffle-partitions". All three are now false. | infra-engineer (README); experiment-engineer (exp-b-burst.json) | Read README:440-448. spark.json:24 now passes the flag. Grep of exp-b-burst.json:5. |
| 6 | MINOR | /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/KCoreJob.scala:118-168 | None at runtime. | `corenessByPeeling` is about 50 lines of production code shipped in the EMR jar and used only as a test oracle. Keeping it is defensible as an oracle, but it belongs in `modules/spark/src/test/**`, which spark-engineer also owns. | spark-engineer | Grep: the only callers are in K22CorenessSpec.scala:59 and 79. |
| 7 | MINOR | /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/KCoreJob.scala:7; K22CorenessSpec.scala:47 | None at runtime. | The `CorenessRun` scaladoc still says "the number of peeling rounds". The test name says "nested cliques", but its scaladoc (line 9) and the code build disjoint cliques. Wording only. | spark-engineer | Read both lines. |

FINDINGS BY OWNER
spark-engineer: 1, 2, 3, 6, 7
infra-engineer: 4, 5
experiment-engineer: 5
domain-engineer: 3 (only if a configured round cap is chosen)
human: 4 (timeout budget decision)

---
Orchestrator routing (not part of the verdict):
- Round 2 goes to spark-engineer now, so the human's commit is ready in the morning. It covers finding 1 with a
  test, finding 2 (weaken or label the claim), finding 3's per-round log line only (no cap and no new config
  key, which would need domain-engineer and the human), finding 6 (move the oracle to src/test), and finding 7.
- infra-engineer fixes finding 5 in the infra README, at the same time, with no terraform init.
- The exp-b-burst.json part of finding 5 (experiment-engineer, a committed experiment manifest) is carried to
  the gate.
- Finding 4 (the 5400 s budget) is for the human.
