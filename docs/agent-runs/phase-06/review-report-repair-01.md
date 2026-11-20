STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 06, repair-01, wave R4. A read-only adversarial re-review covering:
- the repair diffs (`diff-core-repair-01.patch`, `diff-spark-repair-01.patch`, both against pre-r/);
- findings 1 to 15 of `review-report.md`, checked against decisions P6-01 to P6-12;
- that the export is unchanged and nothing under entity-resolution changed;
- the r3 acceptance, the README and the test-first evidence.
Scope is from `docs/agent-runs/phase-06/repair-01-prompt.md`, section "Wave R4".
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS (reported, not observed):
- `logs/r2-check.log`: success; totals 279 (sparkAnalytics), 201 and 191; 0 failed.
- `logs/r3-check.log`: success; totals 183, 212, 57, 279, 201 and 191; "Test marker updated after 9 passing test tasks".
- I read the red-log failure lines myself: r2-red-2 has 1 of 1 failed, r2-red-3 8 of 10, r2-red-4 12 of 47, r2-red-5 7 of 9; r2-red-6 and r1-red are compile errors.
- I did not cite the validation log, as instructed.
VALIDATION RESULTS:
- I read both repair diffs in full, plus the live CommunitiesJob, CollaborationMetrics, CanonicalBuilder, ComponentsJob, PathsJob, RunContext, Pipeline (Main and neptuneInvariants), R3Tools.scala and Wave3Fs.
- I read the Hadoop J07/J08 cap code (TeamAndPairJobs.scala:172-173, 473-480) and the J09 manifest writer (GraphCandidateExportJob.scala:348-367).
- I read the r3 manifest, the comparison, the trace, the compare log, the query outputs and the README sections.
- I recomputed the resolved-scope LPA on the main fixture by hand (window all: converged at step 4; communities {R01..R05} 5, {R06,R07,R08} 3, {R09,R10,R12} 3, {R11} 1). It matches R2CommunitiesSpec.
- On real data, resolved internal plus cross edges equal the both-resolved edge counts in every window (609,806+404,755 = 1,014,561; 314,662+156,229 = 470,891; 404,144+205,818 = 609,962).
- I checked the scope-all job6 counters against r2 one by one. All are equal.
ASSUMPTIONS:
- I took "no file under modules/entity-resolution changed" from two sources: the session-start git status, which shows no entity-resolution, gold or adjudications path, and the orchestrator's `diff -rq` against pre-r (orchestrator-notes.md:174). I did not diff files one by one.
- I could not recompute SHA256SUMS (no shell). The orchestrator reports that `sha256sum -c` passes.
RISKS:
- `scholarchain-defaults.conf:50-54` still has PROVISIONAL `algorithms.community.maxIterations=10` and `algorithms.bridge.maxPathLength=4`. Spark does not read them, yet they sit next to the new `spark.*` keys. This predates the repair and is not a finding, but a reader could set the wrong key.
- K-core is still about 1,700 s per local run. The checkpoints of r3 take 83 GB (human cleanup).
MANUAL ACTION REQUIRED: The human decides two things:
- whether N1 is repaired now, or accepted as a stated limit with corrected text;
- whether the MINOR findings go to the gate record.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Route N1 to spark-engineer, and N3 to domain-engineer if wanted. Rerun `sbt check`. Rerun or re-derive the oversize counters on r3 data. Then a new code-reviewer pass. Alternatively, the human records an explicit disposition of N1 at the phase-06 gate.

VERDICT: REQUEST_CHANGES

PER-FINDING STATUS (review-report.md, findings 1 to 15)
| # | Status | Evidence |
|---|---|---|
| 1 | Deferred (P6-02), unchanged | `Exports.scala:94` reads `supportingWorkIds:String[]`, the same as pre-r/Exports.scala:94. The only Exports hunk is the LoadManifest Spec (`Exports.scala:137-150`, which adds `scope` to the community keys). The RunSpec Neptune test (RunSpec.scala:328-343, the `;`-joined W01;W02 row) is in no diff hunk. The r3 Neptune CSV tables equal r2's (compare log lines 36-39). |
| 2 | Partly fixed | The column, summary sentence, methods rule, job-4 counter and fixtures all exist. But the label is computed on a different basis from what Hadoop did, so it is wrong for at least 338 rows on real data. See N1. |
| 3 | Fixed | `CommunitiesJob.scala:308-363` runs LPA a second time on `resolved` nodes and `bothResolved` edges, with the same maxSteps. The `scope` column and the `[window,scope]` counters are present. Bridges filter scope all (`BridgesJob.scala:51`), as do summaries (`SemanticSummaries.scala:134-135, 249`) and the temporal comparison (`TemporalComparison.scala:156`). The README no longer claims S2 (README.md:160-165). r3 has `scope=resolved` for every window. |
| 4 | Fixed (see N2, N4) | `JobParams` has no defaults (`RunContext.scala:48-55`). `PregelCheckpointInterval` is gone (`RunContext.scala:237-238`). `PathsJob.poolSize` is removed and the pool comes from `cfg.benchmark.poolSize` (`PathsJob.scala:237`). The interval is read before the session (`Pipeline.scala:595-604`). `configText` hashes pool, checkpointInterval and maxTeamSize (`RunContext.scala:134-146`). The core keys are validated (diff-core lines 131-148). |
| 5 | Fixed | Allow-list in `CanonicalBuilder.scala:40-46, 109`. Unknown path counted in `job1.assignments.unknownMatchPath` (`:91-96`). Test R2MinorSpec "unknown match path", which was red. |
| 6 | Fixed | The three disjoint filters at `CanonicalBuilder.scala:231-257` plus `apMapped` give one row per author-paper row. Hand count: job1 total 8, all 10. |
| 7 | Deferred, recorded | README "Limits" covers it (README.md:484-489). |
| 8 | Fixed (but see N1) | `MethodLimits.scala` gives `methods.*.limits` for components, communities, bridges, kcore, paths, temporalComparison and semanticSummaries, and Pipeline adds `methods.oversizeWorks`. One limit sentence (MethodLimits.scala:11-13) is false on the r3 data (N1). |
| 9 | Fixed | `Inputs.scala:228-235` fails if the snapshot is missing. `Pipeline.scala:462`. r3-run-manifest.json:23 shows `dblp.xml.2026-11-01`. |
| 10 | Fixed | Pool 64. `job5.benchmark.distinctResearchers[window=all]` = 53 (r3-run-manifest.json:516-517). |
| 11 | Fixed | MiniFixtures.rejectParts covers all five reasons, hand-counted in R2MinorSpec. The LPA test runs with 1 and 7 shuffle partitions (Wave2Spec.scala:260-298). It is not red, which is disclosed and expected. |
| 12 | Fixed | `Pipeline.scala:251-254`. The test was red and r3 shows 0. |
| 13 | Fixed | Configuration.scala doc (diff-core lines 88-89) and the defaults conf comment (`scholarchain-defaults.conf:110`). See N3 for a separate new doc error. |
| 14 | Recorded (P6-09) | The repair rules restate Write or Edit only. No new `sed -i` was reported. |
| 15 | Recorded (P6-07) | decisions.md:51 is the correction. |

NEW FINDINGS (ranked, most severe first)
| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| N1 | MAJOR | `CollaborationMetrics.scala:58-59` (rule); `CanonicalBuilder.scala:196-206, 303-305` (team size); `Pipeline.scala:353, 606`; `SemanticSummaries.scala:104-109`; `MethodLimits.scala:11-13`; README.md:131-145; RunContext.scala:44-46 | See "N1 detail" below | See "N1 detail" below | spark-engineer (the human decides whether to accept it as a stated limit) | Verified (code path, plus the run's own counters) |
| N2 | MINOR | `Pipeline.scala:572-589` | `--checkpoint-interval 0`, `--max-path-hops 0`, `--effective-diameter-percentile 1.5`, `--summary-list-size 0`, `--checkpoint-interval -1` | The CLI overrides skip core's validation; nothing in modules/spark validates them (no `require`). A value that core's config would reject is hashed into a run ID and used. Expected effects: interval 0 should fail GraphX Pregel checkpointing in job 4, after jobs 1 to 3 have already run (plausible, from Spark's PeriodicCheckpointer `updateCount % interval`). Interval -1 silently turns checkpointing off. The bypass itself predates the repair for three flags; `--checkpoint-interval` is new. | spark-engineer | Verified (no validation); the crash is plausible |
| N3 | MINOR | `Configuration.scala` SparkConfig doc (diff-core line 95); `scholarchain-defaults.conf:118` | Documentation | Both say checkpointInterval means "iterations between checkpoints of iterative algorithms". Only GraphX Pregel (job 4) reads it (`RunContext.scala:237-238`; it has no other use). Jobs 5, 6 and 8 checkpoint every step (README.md:271). So setting it does not change LPA, k-core or BFS checkpointing, against what the contract says. | domain-engineer | Verified |
| N4 | MINOR | `R2ConfigSpec.scala` test "the checkpoint interval of the Spark session is the configured value" (diff lines 2417-2423) | `Main.main` passing a literal `5` to `SparkSupport.session` | The test checks `sparkConf(7)` as a Map and `Main.checkpointInterval` as a pure function. It never checks the order inside `Main.main`, or the session's effective `spark.graphx.pregel.checkpointInterval`. It would still pass if `main` regressed to a literal. The code itself is correct today (`Pipeline.scala:598-604`). | spark-engineer | Verified |
| N5 | MINOR (process) | agent-report-spark-engineer-r3.md:31-32 against orchestrator-notes.md:148 | Report completeness | The R3 report says a busy-wait loop "was denied". The orchestrator then found a background `until … pgrep -f sbt` loop, plus a `tail --pid`, still running after the agent finished, and stopped them with TaskStop. The report does not disclose a loop left running. Separately, R3 used `python3 -I` on stdin (disclosed, read-only), which is outside the known-items list. Impact was nil in both cases. | spark-engineer | Verified (from the documents) |

N1 detail.

Failing input: a canonical work that merges several source works (or several mentions at one position) whose distinct researcher nodes exceed 50, while every source team J08 expanded has 50 or fewer authors. Example: two source versions of one paper, each with 30 author mentions, where most mentions of one version stay unresolved, so the canonical work has 55 distinct nodes.

Mechanism:
- J07/J08 apply the cap per source-work team (TeamAndPairJobs.scala:172-173, 473-480), so pairs are made.
- Spark labels the canonical work as oversize, because `teamSize` is the distinct `authored` nodes over all merged source works.
- Multi-source canonical works are common: 888,493 mentions map to 575,629 authored rows, and `job1.works.yearConflict` = 8,978 (r3-run-manifest.json:438-451).
- The cap is also read from Spark-time `hadoop.maxTeamSize` (Pipeline.scala:606). The cap J08 actually used is recorded nowhere in J09's manifest (GraphCandidateExportJob.scala:348-367). So a J09 built with `--max-team-size` is mislabelled too.

Evidence from the run itself:
- `oversize_rows_per_window.jsonl` counts the rows whose works are all oversize: 1,823 (all), 1,143 (2023) and 1,161 (2024).
- `job4.singletonsWithOnlyOversizeWorks[scope=all]` is only 1,485, 957 and 909 (r3-run-manifest.json:504-508).
- So exactly 338, 186 and 252 researchers have every work labelled oversize and still have C_r > 0. Each of those rows has a component larger than 1, which needs an edge.

Impact:
- For those rows, and an unknown share of the 4,392 mixed rows, `oversizeWorkCount` claims an exclusion that did not happen.
- The summary text going to S3 Vectors states falsely that these works were "left out of the coauthor counts … adds nothing to the distinct coauthors". That is an unsupported evidence claim.
- The run manifest's own `methods.components.limits[0]` ("a researcher whose works in the window are all oversize is a singleton", r3-run-manifest.json:108) is contradicted by its own counters.
- The README (lines 131-132, 137) states the same false rule. Its "known limit" (lines 142-145) names only the opposite direction.
- The fixture (MiniFixtures.oversizeWorks) has only single-source works, so no test can see this.
- P6-03 asked that the inconsistency be made explicit. The label adds a new inconsistency.

Suggested repair direction (owner's call):
- Derive the label from what Hadoop actually expanded. Options are the source-team size from author-papers grouped by source `workId` and position, or presence in `coauthor-pair-candidates-oversize`, plus the cap J08 used.
- Add an invariant "all works oversize and C_r > 0 = 0", and a merged-work fixture.

FINDINGS BY OWNER
- spark-engineer: N1, N2, N4, N5
- domain-engineer: N3
- human: whether N1 is repaired now or accepted with corrected limit text; the dispositions of findings 1, 7 and 15 stay as decided (P6-02, P6-07)

R3 ACCEPTANCE, ITEM BY ITEM
1. **All integrity invariants are 0, including the cross-file check: met.** There are 30 keys, all 0, and `allInvariantsHold: true` (r3-run-manifest.json:758-790). This includes `job1.assignments.unknownMatchPath` and `job11.neptune.vertexIdsSharedAcrossFiles`. No invariant tests oversize consistency (see N1).
2. **Every difference from r2 is on the allowed list: met.**
   - 28 of 32 tables are equal. Only `path-evidence` pair and step and `semantic-summaries` path and researcher differ. Counter changes are only the renamed or new job6, job3, job4 and job5 keys, plus `job5.bfs.roots` 77 to 98, which follows from the pool. The inputs add only `datasetSnapshot`, and the configuration adds only the three new keys.
   - The trace shows that all 591 changed researcher texts are r2 plus the appended oversize sentence, with 0 other differences and 0 rank or hash anomalies. It also shows that the 2 shared path pairs are identical.
3. **CompareR3 cannot hide a real difference: confirmed, with one caveat.**
   - Projection: it drops only columns that exist only in r3 (only `oversizeWorkCount`). It filters `scope=all` only where r2 had no scope column. It reports columns that exist only in r2, and there are none.
   - Run-ID mask: the regex `sc-run[:-]v1[:-][0-9a-f]{64}` touches only run-ID tokens. The input run IDs it also masks are compared separately under `inputs`.
   - Tables are found by listing directories, so a new table would show as not comparable; there are 0.
   - Gaps I closed by hand: the tool does not compare the values of renamed counters. I checked every scope-all job6 counter against r2 and all are equal.
   - Caveat: by design, the r3-only column `oversizeWorkCount` and the resolved-scope rows are not validated by the comparison. N1 is exactly in that gap.
4. **`job6.communities[window=…,scope=resolved]` exists for every window: met.** The values are 17,478, 19,817 and 25,763.
5. **The benchmark pairs touch more than 17 researchers: met.** They touch 53, with a pool of 64.
6. **Evidence archive: present.** `r3-results/` has 36 SHA256SUMS entries; the `sha256sum -c` result is reported by the orchestrator, not observed by me. `w3-results/` is untouched.

README AND TEST-FIRST
- **README.** Finding 7 is at README.md:484-489. LPA non-convergence with the change counts (189, 159 and 512, at most 0.2%) is at README.md:249-256 and 490-491. The README no longer claims S2 compliance for communities (README.md:160-165). Its oversize rule text is wrong (N1).
- **Red logs.** They exist for R1 (compile) and for R2 items 1 to 6. `r2-red-2-pool.log` was produced by temporarily restoring the old formula (disclosed). The first finding-5 red log, a compile error, was overwritten (disclosed). The LPA partition test was never red, which is expected. No red or green test covers the session order in `Main.main` (N4).

Relevant files:
- /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/CollaborationMetrics.scala
- /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/CanonicalBuilder.scala
- /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/MethodLimits.scala
- /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/Pipeline.scala
- /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/SemanticSummaries.scala
- /home/majorandres/scholarchain/modules/spark/README.md
- /home/majorandres/scholarchain/modules/spark/src/test/scala/org/scholarchain/spark/R2ConfigSpec.scala
- /home/majorandres/scholarchain/modules/spark/src/test/scala/org/scholarchain/spark/R3Tools.scala
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/Configuration.scala
- /home/majorandres/scholarchain/modules/core/src/main/resources/scholarchain-defaults.conf
- /home/majorandres/scholarchain/modules/hadoop/src/main/scala/org/scholarchain/hadoop/TeamAndPairJobs.scala
- /home/majorandres/scholarchain/docs/agent-runs/phase-06/r3-results/r3-run-manifest.json
- /home/majorandres/scholarchain/docs/agent-runs/phase-06/r3-results/queries-r3/oversize_rows_per_window.jsonl
