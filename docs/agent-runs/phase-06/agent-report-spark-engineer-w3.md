STATUS: COMPLETE
OWNER: spark-engineer
WORK ORDER: Phase 06, wave 3. Run the full Spark pipeline on the S1 inputs with local[*] twice, compare the two outputs, and report per the spec's last line.

Summary: both runs finished with all invariants holding, and they gave the same run ID and equal outputs in all 32 tables. To get there I had to fix two cost defects in my own k-core job, found on the first real-data attempt (see "Fixes and disclosures"). `sbt check` passed after the last source change.

FILES CREATED:
- /home/majorandres/scholarchain/modules/spark/src/test/scala/org/scholarchain/spark/Wave3Tools.scala (test sources). It holds `CompareRuns`, `RunQueries`, `EventLogSummary` and `CopyEvidence`.

FILES MODIFIED:
- /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/KCoreJob.scala (cost fix, see below)
- /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/RunContext.scala (`RunReport.timed` now sets the Spark job group to the pipeline job name, so the event log attributes each Spark job to its job; no behaviour change otherwise)
- /home/majorandres/scholarchain/modules/spark/README.md (wave 3 section, the verified run command, the k-core change, the observed partition facts)

COMMANDS RUN (all observed; sbt with `XDG_RUNTIME_DIR=/tmp/claude-1001/x` and `-batch`):
- `sbt sparkAnalytics/scalafmt sparkAnalytics/Test/scalafmt sparkAnalytics/Test/compile`, several times.
- `sbt check`. The final one is at `modules/spark/target/w3-check.log`: success, "Test marker updated after 9 passing test tasks", total 563 s, completed 20:48:53.
- Run 1 and run 2: `sbt 'set sparkAnalytics / Test / javaOptions += "-Xmx9g"' "sparkAnalytics/Test/runMain org.scholarchain.spark.Main --j09 <J09 run dir> --er modules/entity-resolution/target/resolve-b3d/er-policy-v2 --out <abs>/w3-rN/out --master local[*] --event-log-dir <abs>/w3-rN/event-log --commit-sha eba7e8b17d85e9c89ac6a9ba1520380af425de7d"`.
  - Environment per run: the `SCHOLARCHAIN_*` placeholders (`local-placeholder`, `EMBEDDING_DIMENSION=1024`), `SCHOLARCHAIN_SPARK_CHECKPOINT_DIR` and `SPARK_LOCAL_DIRS`, both under `w3-rN/`.
  - No `build.sbt` edit was needed. The heap came from the sbt `set` on the command line.
- `Test/runMain` of `EventLogSummary` (both runs), `CompareRuns`, `RunQueries` and `CopyEvidence`.
- `kill` of my own aborted runs, and `python3 -I` on a scratchpad script that summarises the stage CSVs.
- No AWS, S3 or EMR command. No `.env*` or credential file read. Nothing committed.

TEST RESULTS:
- `sbt check` passed after my last source change. The log is `modules/spark/target/w3-check.log`; a copy without INFO lines is in the evidence directory.
- The existing wave 1 and wave 2 fixture tests, including the hand-checked k-core values, passed with the changed k-core code.
- No new unit tests. The wave 3 tools run on the real data; the k-core change is covered by the existing hand-value fixture tests.

VALIDATION RESULTS:
- Both runs: "all invariants hold: true", with 0 violations on all 27 invariants. Run 1 took 54 min 24 s of sbt time and run 2 57 min 46 s.
- Run ID, equal in both runs (S9): `sc-run:v1:b63545edcb48261e1fc961bdca3c1bb7b4ac14940d04c82678e3e5d0c104679a`.
- Run comparison (`comparison-run1-vs-run2.json`): runIdsEqual is true. The manifest sections `inputs`, `configuration`, `counters`, `ratios` and `invariantFailures` are equal. 32 of 32 tables are equal, 0 different. The check is the row count plus `exceptAll` in both directions on each row's JSON.
- Tables compared, all equal: communities (community, cross-edges, membership, summary); components (component, membership, summary); edges (affiliated-with, authored, coauthored-with, has-topic); metrics (bridge, collaboration, kcore, temporal-comparison); the four Neptune CSV directories; nodes (institution, researcher, topic, venue, work); path-evidence (diameter, pair, step); rejects/stage=affiliations; semantic-summaries for community, path, researcher and work.
- `load-manifest.json` has `missingTables: []` in both runs.
- Inputs recorded in the manifest:
  - J09 run `sc-run:v1:6b315eb3…`, export manifest sha256 `b9b07af4…`.
  - ER run `sc-run:v1:f0c9d0c8…`, policy `er-policy-v2`.
  - Adjudication cache sha256 `eed227cd…`.
- `commitSha` in the manifest is eba7e8b17d85e9c89ac6a9ba1520380af425de7d. This is the actual `git rev-parse HEAD`, not 1ddef6b… as the work order said. HEAD is the recent "phase-12 human: record accepted commit hash" commit. The tree had uncommitted Phase 6 changes (`build.sbt`, core config, `project/Dependencies.scala`, `modules/spark/`, `docs/agent-runs/`). The manifest has no notes field, so this is stated here.

ASSUMPTIONS:
- 9 GiB heap on the 15 GiB host, with the default `local[*]` (12 cores) and 200 shuffle partitions.
- Windows `all` (1 to 9999), `2023` and `2024`, rule `publication-year`, all configured defaults. Oversize pairs are excluded (default). Nothing was tuned.
- The path, diameter and summary jobs use window `all`, as designed.
- "Time each job took" is taken from the manifest `timingsMillis`, not the event log. The event-log wall sums for a pipeline job can exceed it because some actions run concurrently.

RISKS:
- Label propagation did not converge in 10 steps in any window (see counts). The communities and bridge values are the partitions after `maxSteps`. This is reported as a limit, and I did not raise the parameter.
- K-core takes 33 minutes of each ~55 minute run (438 rounds), with one set of Spark jobs per round. It is the dominant cost and a risk for the later EMR run.
- The Spark event log is 3.4 GB per run (about 5000 Spark jobs). It stays under `target/`, and only the summaries are in the evidence.
- The path job's BFS state is roots x reached nodes. At 77 roots it used the 9 GiB heap, with the host at about 13 GB used. A larger root set would not fit this host.
- "Time each job took" in the event log may be attributed to "(no group)" for 37 Spark jobs (input reads, seals, counts outside a timed job).

MANUAL ACTION REQUIRED:
- The orchestrator copies `modules/spark/target/w3-evidence/` into the phase evidence.
- Aborted attempts left unneeded files under `modules/spark/target/` (`w3-run1*`, `w3-final1*`, `w3-run1.log`, `w3-final1.log`). They contain event logs of about 2 GB each. I cannot delete them (no shell writes), so the human may remove them.
- Phase-12 files under `infra/` and `scripts/` are untouched. No stop-hook message named them.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: wave 4, `sbt check` then the code-reviewer pass. The EMR run stays deferred (S11).

Fixes and disclosures (law: disclose any fix and rerun both runs from scratch):
1. Attempt 1 of run 1 was a failure. The k-core result table was a checkpointed union that gained one round's partitions per round (a stage with 9600 tasks by round 48), so each round got slower. I stopped the run. Fix: `coalesce(spark.sql.shuffle.partitions)` on the result table.
2. Attempt 2 of run 1 was also stopped. Each round still joined the whole edge set (about 12 s per round, about 525 rounds in 30 min, with an unknown total).
   - Fix: the directed edge table is restricted after each removal round to edges between remaining nodes, so a round aggregates over a shrinking table.
   - Neither change alters the coreness values, only the cost; the hand-value fixture tests passed.
3. Both final runs (`w3-r1`, `w3-r2`) were then run from scratch with the final code. `sbt check` was run after the last source change.
4. The aborted attempts are the directories `w3-run1` and `w3-final1`. I used `w3-r1` and `w3-r2` instead of the suggested `w3-run1` and `w3-run2` so the old partial event logs and checkpoints would not be mixed in.
5. A guard block on a `$VAR` write target (W4) was resolved by writing the literal absolute paths, as the guard documentation says. Two other greps with brackets were also blocked, and I used simpler commands.
6. The first `CompareRuns` pass checked manifest keys that did not exist (`invariants`). I fixed the key list to `invariantFailures` and `ratios` and reran it; the result above is from the rerun.

## Graph and metric counts (run ID `sc-run:v1:b63545ed…679a`, windows `all`, `2023`, `2024`, metric version `spark-metrics-v1`, graph version `spark-graph-v1`)

Nodes, works and edges:
- Researcher nodes: 241,088, of which 189,661 resolved and 51,427 unresolved.
  - Per window (resolved / unresolved): `all` 189,661 / 51,427; `2023` 110,792 / 20,073; `2024` 132,096 / 29,861.
- Works: 101,964. By year: 2014: 1, 2020: 34, 2021: 858, 2022: 3,341, 2023: 44,769, 2024: 52,951, 2025: 5, 2026: 5.
  - `all` is every year; `2023` and `2024` are those years only.
  - 8,978 works had a year conflict (the smallest year is used). 0 works had no year.
- Authored edges: 575,629. Has-topic edges: 227,637. Affiliated-with edges: 280,736. Venues: 654. Topics: 1,728. Institutions: 34,676.
- Coauthor edges, joint publications, edges with both ends resolved, and the highest joint publication count for a pair:

| Window | Edges | Joint publications | Both ends resolved | Max joint pubs |
|---|---|---|---|---|
| all | 1,270,406 | 1,631,208 | 1,014,561 | 65 |
| 2023 | 566,597 | 674,862 | 470,891 | 34 |
| 2024 | 763,501 | 903,745 | 609,962 | 38 |

- Pairs: 2,282,289 read, 651,081 duplicate rows collapsed, 1,631,208 distinct (pair, work). Self-pairs dropped: **0**. Pairs without a year: 0.
- Mentions: 888,493. Assignments: 1,069,310 (one per entity, no duplicate rows).

Components, scope all (scope resolved-only in brackets). All components have the same largest component ID, `dblp:homepages/00/10104`.

| Window | Nodes | Edges | Components | Largest | Largest fraction | Singletons |
|---|---|---|---|---|---|---|
| all | 241,088 (189,661) | 1,270,406 (1,014,561) | 8,373 (7,431) | 212,578 (164,505) | 0.8817 (0.8674) | 2,402 (1,925) |
| 2023 | 130,865 (110,792) | 566,597 (470,891) | 6,433 (6,059) | 106,064 (88,164) | 0.8105 (0.7958) | 1,516 (1,385) |
| 2024 | 161,957 (132,096) | 763,501 (609,962) | 6,958 (6,395) | 134,594 (107,863) | 0.8310 (0.8166) | 1,522 (1,299) |

Communities (label propagation, scope all, maxSteps 10, 10 steps run in every window):
- None of the three windows converged (`job6.lpa.converged` is 0). The nodes still changing in the last step were 512 in `all`, 189 in 2023 and 159 in 2024.
- Counts, largest size, singleton communities, and internal and cross edges:

| Window | Communities | Largest | Singletons | Internal edges | Cross edges |
|---|---|---|---|---|---|
| all | 30,409 | 828 | 2,581 | 778,597 | 491,809 |
| 2023 | 19,503 | 349 | 1,634 | 381,922 | 184,675 |
| 2024 | 22,684 | 423 | 1,631 | 512,177 | 251,324 |

- Fully resolved communities: 15,751 in `all`, 11,472 in 2023 and 12,035 in 2024.
- Community size p50/p90/p99: `all` 4/15/69, 2023 4/13/49, 2024 4/14/50.

K-core:
- 438 rounds in total. The maximum coreness is 49 in `all` and 2023, and 48 in 2024.
- The coreness histogram per window is in the manifest counters.

Metric distributions (min / p50 / p90 / p99 / max). The full table, with n, is `queries-run1/distributions.jsonl`. Values are those of each window's metric rows.

| Metric | Window | min | p50 | p90 | p99 | max |
|---|---|---|---|---|---|---|
| P_r | all | 1 | 1 | 5 | 19 | 183 |
| P_r | 2023 | 1 | 1 | 3 | 12 | 97 |
| P_r | 2024 | 1 | 1 | 3 | 12 | 115 |
| C_r | all | 0 | 6 | 21 | 77 | 874 |
| C_r | 2023 | 0 | 6 | 17 | 56 | 340 |
| C_r | 2024 | 0 | 6 | 19 | 62 | 658 |
| T_r | all | 0 | 8 | 35 | 181 | 3478 |
| T_r | 2023 | 0 | 7 | 26 | 148 | 1470 |
| T_r | 2024 | 0 | 7 | 28 | 125.44 | 2003 |
| A_r | all | 0 | 5.6 | 11 | 51.04 | 449 |
| A_r | 2023 | 0 | 5 | 11 | 59.79 | 449 |
| A_r | 2024 | 0 | 6 | 12 | 45 | 181 |
| M_r | all | 0 | 6 | 14 | 85 | 449 |
| M_r | 2023 | 0 | 6 | 12 | 99 | 449 |
| M_r | 2024 | 0 | 6 | 13 | 70 | 181 |
| W_r | all | 0 | 6 | 28 | 119 | 1633 |
| W_r | 2023 | 0 | 6 | 21 | 77 | 543 |
| W_r | 2024 | 0 | 6 | 23 | 84 | 1082 |
| coreness | all | 0 | 5 | 12 | 33 | 49 |
| coreness | 2023 | 0 | 5 | 10 | 26 | 49 |
| coreness | 2024 | 0 | 5 | 11 | 33 | 48 |
| participation coefficient | all | 0 | 0.375 | 0.75 | 0.893 | 0.982 |
| participation coefficient | 2023 | 0 | 0.32 | 0.710 | 0.868 | 0.977 |
| participation coefficient | 2024 | 0 | 0.32 | 0.716 | 0.868 | 0.980 |

- Participation coefficient is null for researchers with no coauthor (n = 238,686 in `all`, 129,349 in 2023 and 160,435 in 2024).
- Resolved-only C_r and W_r distributions are in `distributions_resolved_only.jsonl`. For example C_r in `all` has p50/p90/p99/max of 7/25/86/874 over 189,661 resolved researchers.
- Cross-community degree and external communities touched are also in the distributions file. In `all`, the maximum cross-community degree is 753 and the maximum external communities touched is 219.

Paths and diameter (window `all`, largest component `dblp:homepages/00/10104`, 212,578 nodes):
- All 50 benchmark pairs have status FOUND. Hop histogram of the pairs: 4 hops: 6, 5: 24, 6: 15, 7: 4, 8: 1.
- 270 evidence steps. 77 BFS roots, 18 hops run, `bfsExhausted` true, `maxPathHops` 20.
- Diameter (sampled): requested and actual sample size 64, seed 441, `exact` false (the sample is not the whole component).
  - 13,604,928 reachable (sample, node) pairs. Effective diameter (90th percentile) 7. Average path length 5.667. Maximum observed distance 17.
  - Hop histogram (distance: pairs): 1: 584; 2: 10,058; 3: 209,433; 4: 1,910,217; 5: 4,531,342; 6: 3,993,363; 7: 1,911,822; 8: 669,654; 9: 262,100; 10: 80,104; 11: 19,720; 12: 4,784; 13: 1,312; 14: 345; 15: 68; 16: 18; 17: 4.

Temporal comparison, 2023 against 2024 (234,591 rows, inclusion rule `publication-year`):
- Presence: both 58,231; baselineOnly 72,634; targetOnly 103,726.
- Coauthors across all rows: retained 194,230, gained 1,332,772, lost 938,964.
- Totals over each window's own metric rows: baseline 2023 has P 248,037, C 1,133,194, T 1,938,142, W 1,349,724 (mean A 7.97, M max 449). Target 2024 has P 305,697, C 1,527,002, T 2,267,870, W 1,807,490 (mean A 7.40, M max 181).
- Deltas over the 58,231 nodes in both windows: P +16,536, C +135,160, T +91,157, W +176,201. Mean A delta -0.196. Average coreness delta +0.868 and average participation delta +0.0279.
- Only 194 of the nodes in both windows kept exactly the same component members, and 344 kept exactly the same community members.
- Component and community IDs are window-local, so the shared-member counts are the comparable ones.

Semantic summaries by type (total 9,550 of at most 10,000): community 500, path 50, researcher 4,000, work 5,000. The content hashes are all distinct. Researcher text is 417 to 477 characters, community 223 to 275, path 426 to 838, work 130 to 419.

Rejected integrity violations, counted and not dropped:
- Total 3,966. Stage `affiliations`, reason `RESEARCHER_NODE_MISSING` (an affiliation link names a researcher the graph does not hold): 3,966.
- Self-pairs 0. The P5-18 check count `job1.p5_18.canonicalIdsHeldByMoreThanOneCluster` is 0.
- All other invariants are 0, including the neptune edge and duplicate-ID checks and the path and component checks.

Time each job took (manifest `timingsMillis`, run 1 / run 2, in seconds):

| Job | Run 1 | Run 2 |
|---|---|---|
| job1 canonical | 225.4 | 146.8 |
| job2 coauthor graph | 138.1 | 157.3 |
| job3 metrics | 35.4 | 30.1 |
| job4 components | 111.3 | 111.8 |
| job6 communities | 254.7 | 239.9 |
| job7 bridges | 27.7 | 32.5 |
| job8 k-core | 1949.8 | 2198.2 |
| job5 paths | 615.8 | 657.6 |
| job9 temporal comparison | 47.3 | 55.0 |
| job10 summaries | 46.8 | 50.1 |
| job11 exports | 102.8 | 99.8 |

## Partitioning and shuffle (from the event log; run 1, and run 2 matches except for time)

Totals, identical in the two runs: 4,993 Spark jobs, 635,731 tasks, shuffle read about 54.27 GB, shuffle write about 53.67 GB, input bytes about 37.6 GB. Per pipeline job (run 1):

| Pipeline job | Spark jobs | Tasks | Shuffle boundaries (stages that wrote shuffle) | Max partitions | Shuffle read | Shuffle write |
|---|---|---|---|---|---|---|
| job1 canonical | 116 | 21,973 | 48 | 1,812 | 1.27 GB | 1.12 GB |
| job2 coauthor graph | 62 | 6,607 | 35 | 600 | 4.65 GB | 4.31 GB |
| job3 metrics | 20 | 2,846 | 10 | 400 | 0.30 GB | 0.30 GB |
| job4 components | 212 | 21,744 | 286 | 208 | 0.61 GB | 0.51 GB |
| job6 communities | 127 | 11,313 | 88 | 400 | 6.01 GB | 6.01 GB |
| job7 bridges | 19 | 2,631 | 12 | 400 | 0.52 GB | 0.50 GB |
| job8 k-core | 3,982 | 510,220 | 1,457 | 400 | 22.55 GB | 22.19 GB |
| job5 paths | 228 | 22,579 | 129 | 532 | 17.52 GB | 17.93 GB |
| job9 temporal comparison | 41 | 5,146 | 32 | 400 | 0.35 GB | 0.35 GB |
| job10 summaries | 62 | 9,908 | 37 | 800 | 0.21 GB | 0.18 GB |
| outside a timed job (input reads, seals, counts) | 37 | 5,093 | 23 | 1,812 | 0.29 GB | 0.29 GB |
| job11 exports | 87 | 15,671 | 29 | 1,812 | 0.45 MB | 0.45 MB |

Partition counts:
- Post-shuffle stages run on 200 tasks (the default `spark.sql.shuffle.partitions`). AQE coalesces many small shuffles to 1 to 13 tasks.
- The widest stages are the gzip input and export scans, at 1,812 tasks (one task per file). Other counts are 400, 600 and 800, from joins, unions and the summary window functions.
- Job1: the 200-task stages are 70 of 116. In k-core, 2,486 of 3,979 stages have 200 tasks and none exceeds 400, so the partition-growth defect is gone.

Example DAGs:
- Job 4 components, Spark job 342, six stages (5 shuffle boundaries):
  - 2406 `mapPartitions at VertexRDD` (200 tasks, shuffle write 5.5 MB);
  - 2409 `map at ComponentsJob:52` (1 task);
  - 2410 and 2411 `mapPartitions at VertexRDDImpl` (parents 2406 and 2409; 2411 reads 6.3 MB and writes 10.6 MB);
  - 2412 `mapPartitions at GraphImpl` (200 tasks; parents 2410 and 2411; reads 10.7 MB);
  - 2413 `isEmpty at Pregel` (1 task; parents 2406, 2409, 2412).
- Other jobs: a typical iterative step is two to three parent stages feeding a `count`, `collect` or `checkpoint` stage, for example job 6 stage 3547 with parents 3535, 3538 and 3546 (200 tasks, 302 MB read, 340 MB write).
- The heaviest single shuffle is a job 5 checkpoint stage (stage 12268, 13 tasks), which wrote 1.80 GB.

## Output paths
- Run 1 parquet and CSV: /home/majorandres/scholarchain/modules/spark/target/w3-r1/out/run=sc-run-v1-b63545edcb48261e1fc961bdca3c1bb7b4ac14940d04c82678e3e5d0c104679a/ (1.5 GB). Run 2 is the same under /home/majorandres/scholarchain/modules/spark/target/w3-r2/out/.
- Event logs, 3.4 GB each: /home/majorandres/scholarchain/modules/spark/target/w3-r1/event-log/local-1795134142148 and /home/majorandres/scholarchain/modules/spark/target/w3-r2/event-log/local-1795137535092.
- Checkpoints: /home/majorandres/scholarchain/modules/spark/target/w3-r1/checkpoints/ and w3-r2/checkpoints/.
- Run logs: w3-r1.log, w3-r2.log, w3-compare.log, w3-analysis.log, w3-queries.log and w3-check.log, all in /home/majorandres/scholarchain/modules/spark/target/.
- Evidence, 2.6 MB: /home/majorandres/scholarchain/modules/spark/target/w3-evidence/
  - `run1-run-manifest.json`, `run1-load-manifest.json`, `run2-run-manifest.json`, `run2-load-manifest.json`
  - `comparison-run1-vs-run2.json`
  - `queries.sql` and `queries-run1/*.jsonl` (distributions, components, communities, paths, diameter, comparison, summaries, rejects, nodes, edges and table schemas)
  - `event-log-run1/` and `event-log-run2/` (`stages.csv`, `jobs.csv`, `pipeline-jobs.csv`, `dag-summary.txt`)
  - Run, compare and check logs without INFO lines: `run1-log-without-info.txt`, `run2-log-without-info.txt`, `compare-log-without-info.txt`, `check-log-without-info.txt`.
- Aborted attempts, for the human to clean up: modules/spark/target/w3-run1/, w3-final1/, w3-run1.log and w3-final1.log.
