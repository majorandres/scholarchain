STATUS: COMPLETE
OWNER: spark-engineer
WORK ORDER: Phase 06, repair-02, wave S3. Cleanup check, real run r4, comparison with r3, P6-15 acceptance, evidence.

Summary: r4 finished with all 33 invariants at 0 and `allInvariantsHold` true. Every graph table equals r3. The only differences are the oversize counters and labels, 591 researcher summary texts, the methods text, and the checkpoint/output paths in the manifest. Nothing outside the P6-15 list differed. The run ID is the same as r3's. The r4 checkpoint data is on disk and needs your cleanup (below).

FILES CREATED:
- /home/majorandres/scholarchain/modules/spark/src/test/scala/org/scholarchain/spark/R4Tools.scala. It holds the test-source tool `R4Hand` for the hand comparison. It issues only aggregate or LIMITed queries. `CompareR3` needed no change for r3 against r4, because the schemas are equal and it then projects nothing.
- Evidence: /home/majorandres/scholarchain/modules/spark/target/r4-evidence/ (50 files, `SHA256SUMS` covers all). It contains:
  - `r4-run-manifest.json`, `r4-load-manifest.json`
  - `comparison-r3-vs-r4.json`
  - `hand/` (manifest-keys.json and the hand-query outputs)
  - `queries-r4/`, `event-log-r4/` (stages, jobs, pipeline-jobs CSV)
  - the filtered logs `r4-log-without-info.txt` (5000-line cap) and `r4-log-key-lines.txt` (26 lines)
  - `compare-`, `hand-` and `queries-log-without-info.txt`
- Logs: /home/majorandres/scholarchain/modules/spark/target/ `w3-r4.log` (the real run, with INFO), `r4-compare.log`, `r4-hand.log`, `r4-queries.log`, `r4-eventlog.log`, `r4-copy.log`, `s3-fmt-compile.log`, `s3-check.log`.
- Run outputs: /home/majorandres/scholarchain/modules/spark/target/w3-r4/{out,event-log,spark-local,checkpoints}.

FILES MODIFIED: only R4Tools.scala, which I created and edited during this wave. No main source changed. Nothing outside modules/spark/**.

COMMANDS RUN (observed; sbt as `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt -batch`):
- Cleanup check: `ls`, `find -iname '*checkpoint*'`, `du -sh`, `df -h`, `free -g`, `pgrep`.
- `mkdir -p` of the `w3-r4/{out,event-log,spark-local,checkpoints}` directories.
- r4 run. The first attempt failed in 2 s at config load, because my env placeholders lacked `SCHOLARCHAIN_ANTHROPIC_SECRET_ID` and `SCHOLARCHAIN_VOYAGE_SECRET_ID`. I reran with them:
  `sbt -batch 'set sparkAnalytics / Test / javaOptions += "-Xmx9g"' "sparkAnalytics/Test/runMain org.scholarchain.spark.Main --j09 …/run-a3/j09-graph-candidate-export/snapshot=dblp.xml.2026-11-01/run=sc-run-v1-6b315eb3… --er modules/entity-resolution/target/resolve-b3d/er-policy-v2 --out …/w3-r4/out --master local[*] --event-log-dir …/w3-r4/event-log --commit-sha eba7e8b17d85e9c89ac6a9ba1520380af425de7d"`
  - Environment: the `SCHOLARCHAIN_*` placeholders (`local-placeholder`, `EMBEDDING_DIMENSION=1024`, `NEPTUNE_PORT=8182`) and `SCHOLARCHAIN_SPARK_CHECKPOINT_DIR` and `SPARK_LOCAL_DIRS` under `w3-r4/`. This is the same as r3, plus the two secret-id placeholders. I could not read r3's exact environment, so I inferred the placeholder set.
- `sbt sparkAnalytics/Test/scalafmt` and `Test/compile`.
- `Test/runMain` of `CompareR3`, `R4Hand` (twice; the first run failed on a correlated subquery, which I fixed), `RunQueries` (reusing r3-evidence/queries.sql), `EventLogSummary` and `CopyEvidence`.
- `sbt -batch check` into `modules/spark/target/s3-check.log`.
- Shell beyond the role list:
  - `tail --pid` waits.
  - `python3 -I` reading manifests.
  - `grep | cut | head > file` to write `r4-log-key-lines.txt`.
  - `find | xargs sha256sum > SHA256SUMS`.
  - One pointless `rm -f /dev/null` of mine, which was denied and changed nothing.
- Two guard blocks, neither worked around:
  - an awk `$` pattern (X1);
  - a `python -I` block containing `set(` (K2, a known false positive; I rewrote it without `set(`).
- No AWS call. Nothing committed. Nothing deleted. I did not touch `r3-evidence/`, `w3-evidence/`, `w3-r1/`, `w3-r2/` or `w3-r3/`.

TEST RESULTS: `sbt check` passed after my last file change (`R4Tools.scala`), log s3-check.log.
- Totals: 183, 212, 57, 296, 201 and 191 passed, 0 failed, 0 errors. The log says "Test marker updated after 9 passing test tasks" (735 s, finished 11:03:10).
- The R4 tools add no unit tests. They are evidence tools that run on the real data.

VALIDATION RESULTS:

Step 1, cleanup (P6-17): confirmed, nothing remains from earlier runs. The orchestrator's earlier look was right.
- `w3-r1`, `w3-r2` and `w3-r3` hold only `event-log/`, `out/` and an empty `spark-local/` (4.7, 4.7 and 4.9 GB).
- `find` found no `*checkpoint*` directory anywhere under the repository.
- `modules/spark/target/checkpoints` (the default dir) is absent. `w3-run2/` and `w3-final2/` are gone.
- Disk before r4: 887 GB free. Memory: 15 GB total, 12 GB free.

Step 2, r4:
- sbt time 3166 s (52 min 46 s; r3 was 3055 s). The log says "all invariants hold: true".
- Run ID: **UNCHANGED**. r4 is `sc-run:v1:08187dc437c8d6af50d513c6b44ed4368472efc7430096fbfdc45703cf718231`, equal to r3 (`runIdsEqual` true in `comparison-r3-vs-r4.json`).
- Metric version: unchanged, `spark-metrics-v1` on every metrics row, 0 rows with a changed version.
- Commit SHA in the manifest is eba7e8b17d85e9c89ac6a9ba1520380af425de7d, plus the uncommitted Phase 6 tree.

Step 3, comparison with `CompareR3` (r3 first, r4 second; "R2" in its JSON field names means r3, "R3" means r4). 32 tables compared, 30 equal, 2 different, 0 not comparable.
- The two different tables:
  - `metrics/type=collaboration`: 2,327 rows on each side differ (of 533,910).
  - `semantic-summaries/summaryType=researcher`: 591 rows on each side differ (of 4,000).
- Equal tables, with row counts:
  - communities, both scopes together: community 135,654; membership 966,459; cross-edges 1,694,610; summary 6
  - components: component 41,649; membership 966,459; summary 6
  - edges: affiliated-with 280,736; authored 575,629; coauthored-with 2,600,504; has-topic 227,637
  - metrics: bridge 533,910; kcore 533,910; temporal-comparison 234,591
  - nodes: institution 34,676; researcher 241,088; topic 1,728; venue 654; work 101,964
  - paths: diameter 1; pair 50; step 270
  - rejects/affiliations 3,966
  - summaries: community 500; path 50; work 5,000
  - Neptune CSV: authored-by 575,829; coauthor 2,600,704; researcher 241,288; work 102,164

Hand comparison (R4Hand; outputs in `hand/`):
- Metrics row counts per window are equal: all 241,088, 2023 130,865, 2024 161,957. Every column except `oversizeWorkCount` is equal in all of them, so 0 rows have another column changed.
- `oversizeWorkCount` per window, r3 against r4:

| Window | Rows changed | Increased | Decreased | To zero | Incidences r3 → r4 | Max r3 → r4 |
|---|---|---|---|---|---|---|
| all | 1,151 | 0 | 1,151 | 868 | 5,583 → 4,333 | 28 → 20 |
| 2023 | 421 | 0 | 421 | 360 | 2,680 → 2,235 | 12 → 9 |
| 2024 | 755 | 0 | 755 | 647 | 2,903 → 2,098 | 16 → 11 |

  - Direction: every change is a decrease.
  - Multi-source works: every changed row (1,151, 421 and 755) belongs to a researcher who authored at least one multi-source canonical work (a work node with more than one source work ID). The same holds for a multi-source work inside the window. The count of changed rows without one is 0 in all windows.
- Resolved-scope community rows, r3 against r4 (multiset difference, 0 rows only on either side):

| Table | Rows |
|---|---|
| community | 63,058 |
| membership | 432,549 |
| cross-edges | 766,802 |
| summary | 3 |

- Counters in `hand/manifest-keys.json`: 306 keys are equal and 7 changed, all `job3` and `job4`. There are 3 new counters and no counter was removed. Ratios (7) are all equal. Inputs (9) and configuration (18) are equal.
  - Changed:

| Key | r3 → r4 |
|---|---|
| `job3.metricRowsWithOversizeWorks[window=2023]` | 2264 → 1904 |
| `job3.metricRowsWithOversizeWorks[window=2024]` | 2448 → 1801 |
| `job3.metricRowsWithOversizeWorks[window=all]` | 4392 → 3524 |
| `job4.singletonsWithOnlyOversizeWorks[window=all,scope=all]` | 1485 → 1417 |
| `job4.singletonsWithOnlyOversizeWorks[window=all,scope=resolved]` | 956 → 950 |
| `job4.singletonsWithOnlyOversizeWorks[window=2024,scope=all]` | 909 → 838 |
| `job4.singletonsWithOnlyOversizeWorks[window=2024,scope=resolved]` | 583 → 574 |

  - New: `job3.researchersAllOversizeWithCoauthors[window=all|2023|2024]`, all 0.
  - The `job4` singleton counters for window 2023 are unchanged, at 957 (`scope=all`) and 754 (`scope=resolved`).
  - No `job6` counter changed and none is new.
- Researcher summaries (one window only: `all`; 4,000 subjects in both runs, 0 only on one side, rank and content hash consistent):
  - 591 texts differ. Before the oversize sentence, the text is identical in all 591 (0 differ).
  - 313 of them have a changed `oversizeWorkCount`. 189 of these lost the sentence (the count went to 0).
  - 278 have an unchanged positive count and only the sentence is reworded to "in every source version".
  - 0 differ with no oversize anywhere. 0 have equal text with a changed or positive oversize count.
  - Sentence rewordings total 402, matching the 402 summaries that now carry the sentence. Rank changed in 0 rows.
- Methods text changes (manifest `methods`):
  - the per-source rule, `capSource`, the invariant name and 4 limits (all new);
  - the oversize wording in the edges, communities and summary sentences;
  - the checkpoint path.
  - `outputs` differ only by `w3-r3` against `w3-r4` in the paths.

Step 4, acceptance (P6-15):
- Invariants: MET. 33 keys, all 0, `allInvariantsHold` true. The 3 new keys `job3.allOversizeWorksWithCoauthors[window=all|2023|2024]` are 0.
- Graph tables, components, communities (both scopes), k-core, paths, path evidence and Neptune CSV equal r3: MET (30 tables equal, counts above).
- The only differences are the oversize labels and counters, the affected summary texts, the methods text and the run ID: MET.
  - Each of the 591 changed summary texts traces to the oversize sentence (dropped in 189, reworded in 402), and 313 of them also to a changed `oversizeWorkCount`.
  - The run ID is unchanged.
  - The manifest `outputs`, the `checkpointDir` in the configuration, `timingsMillis` and the counters also differ, from the paths and the run itself. No graph table differs.
  - No other difference was found.
- Researchers whose works are all oversize equal `job4.singletonsWithOnlyOversizeWorks[scope=all]`, in every window (rows with `oversizeWorkCount > 0` and equal to `publicationCount`). MET.

| Window | r3: all-oversize / counter | r4: all-oversize / counter |
|---|---|---|
| all | 1,823 / 1,485 | 1,417 / 1,417 |
| 2023 | 1,143 / 957 | 957 / 957 |
| 2024 | 1,161 / 909 | 838 / 838 |

- Researchers with all works oversize and C > 0: r3 had 338, 186 and 252 (all, 2023, 2024). r4 has 0 in all windows.

ASSUMPTIONS:
- The environment placeholders match r3's. I inferred them, because r3's exact list is not recorded.
- "Touches a multi-source canonical work" means the researcher has an authored edge to a work node whose `sourceWorkIds` has more than one entry. I used the r4 graph, which equals r3's.

RISKS:
- **The r4 checkpoint data is on disk, 83 GB at `/home/majorandres/scholarchain/modules/spark/target/w3-r4/checkpoints`, with 799 GB of disk free.** P6-17 deletes checkpoints of finished runs. I deleted nothing, so the human or orchestrator needs to remove it. Nothing needs it for the comparison or the evidence.
- The 5000-line filtered log `r4-log-without-info.txt` is mostly `[rdd_N_N]` noise, as in r3. Use `r4-log-key-lines.txt` for the result lines.
- The `R4Tools.scala` tool is an evidence tool without unit tests.

MANUAL ACTION REQUIRED:
- Copy `modules/spark/target/r4-evidence/` to `docs/agent-runs/phase-06/r4-results/` (I may not write there).
- Human: delete `w3-r4/checkpoints` (83 GB) when the evidence is accepted.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none

NEXT GATE: wave S4. Run `sbt check` into `logs/phase-06-repair-02-validation.log`, then `git status --short`, then the code-reviewer re-review.

Background tasks and processes (N5): I started these and none are running:
- the failed r4 attempt, which ended in 2 s;
- the real r4 run (sbt pid 255351, forked JVM 255612, ended at 10:30:58);
- the sbt jobs for CompareR3, R4Hand, RunQueries, EventLogSummary, CopyEvidence and `sbt check`;
- several `tail --pid` wait helpers. Some were moved to the background by the harness and have ended by timeout or completion.

`pgrep -a java` and `pgrep -a sbt` returned nothing at the end. The orchestrator can confirm with `pgrep`.

Graph and metric counts (run `sc-run:v1:08187dc437c8d6af50d513c6b44ed4368472efc7430096fbfdc45703cf718231`, `spark-metrics-v1`, snapshot dblp.xml.2026-11-01, windows all (1 to 9999), 2023, 2024):
- Researchers and coauthor edges:

| Window | Researchers (resolved + unresolved) | Coauthor edges | Joint publications | Both-resolved edges |
|---|---|---|---|---|
| all | 189,661 + 51,427 = 241,088 | 1,270,406 | 1,631,208 | 1,014,561 |
| 2023 | 110,792 + 20,073 = 130,865 | 566,597 | 674,862 | 470,891 |
| 2024 | 132,096 + 29,861 = 161,957 | 763,501 | 903,745 | 609,962 |

- Other node counts: 101,964 works, 34,676 institutions, 654 venues, 1,728 topics.
- Components (scope all / resolved):

| Window | Components | Largest component | Singletons |
|---|---|---|---|
| all | 8,373 / 7,431 | 212,578 / 164,505 | 2,402 / 1,925 |
| 2023 | 6,433 / 6,059 | 106,064 / 88,164 | 1,516 / 1,385 |
| 2024 | 6,958 / 6,395 | 134,594 / 107,863 | 1,522 / 1,299 |

- Communities (scope all / resolved):

| Window | Communities | Largest community | Singleton communities |
|---|---|---|---|
| all | 30,409 / 25,763 | 828 / 713 | 2,581 / 2,105 |
| 2023 | 19,503 / 17,478 | 349 / 314 | 1,634 / 1,509 |
| 2024 | 22,684 / 19,817 | 423 / 352 | 1,631 / 1,426 |

- Paths: 50 benchmark pairs, all FOUND, and 270 steps. Diameter, window all, largest component 212,578: sample 64 (not exact), average path length 5.667, effective diameter 7, maximum observed 17.
- Oversize counters (all-oversize researchers, same as `job4.singletonsWithOnlyOversizeWorks[scope=all]`):

| Window | Rows with oversize works r3 → r4 | Incidences r3 → r4 | All-oversize researchers r3 → r4 |
|---|---|---|---|
| all | 4,392 → 3,524 | 5,583 → 4,333 | 1,823 → 1,417 |
| 2023 | 2,264 → 1,904 | 2,680 → 2,235 | 1,143 → 957 |
| 2024 | 2,448 → 1,801 | 2,903 → 2,098 | 1,161 → 838 |

- Rejects: 3,966 in stage affiliations.
- Invariants: 33 keys, all 0, including 3 new.
- Job timings (ms, from the manifest, r4 against r3 in brackets):

| Job | r4 (r3) |
|---|---|
| job1-canonical | 167,188 (140,690) |
| job2-coauthor-graph | 102,364 (94,724) |
| job3-collaboration-metrics | 25,597 (32,557) |
| job4-components | 84,631 (73,739) |
| job5-paths | 638,191 (755,005) |
| job6-communities | 358,623 (307,986) |
| job7-bridges | 29,367 (22,909) |
| job8-kcore | 1,785,794 (1,697,082) |
| job9-temporal-comparison | 39,547 (41,167) |
| job10-semantic-summaries | 38,880 (40,978) |
| job11-exports | 95,547 (102,748) |

Partitioning and shuffle (from `event-log-r4/pipeline-jobs.csv`; `local[*]` on 12 cores, 9 GiB driver heap):

| Job | Spark jobs | Stages | Tasks | Shuffle boundaries | Max partitions |
|---|---|---|---|---|---|
| job1-canonical | 127 | 127 | 23,820 | 54 | 2,012 |
| job2-coauthor-graph | 62 | 61 | 6,607 | 35 | 600 |
| job3-collaboration-metrics | 22 | 22 | 3,246 | 10 | 400 |
| job4-components | 216 | 480 | 22,154 | 288 | 208 |
| job6-communities | 250 | 250 | 22,616 | 176 | 400 |
| job7-bridges | 19 | 19 | 3,031 | 12 | 400 |
| job8-kcore | 3,982 | 3,979 | 510,220 | 1,457 | 400 |
| job5-paths | 233 | 235 | 23,626 | 131 | 575 |
| job9-temporal-comparison | 41 | 41 | 5,946 | 32 | 400 |
| job10-semantic-summaries | 62 | 72 | 10,708 | 37 | 800 |
| job11-exports | 87 | 87 | 17,671 | 29 | 2,012 |

- Shuffle read of the largest jobs: job8 22.55 GB, job5 21.9 GB, job6 9.9 GB.
- The driver collected no full table. The comparison and hand tools use aggregates or LIMITed queries only.

Output paths:
- Run output: /home/majorandres/scholarchain/modules/spark/target/w3-r4/out/run=sc-run-v1-08187dc437c8d6af50d513c6b44ed4368472efc7430096fbfdc45703cf718231/ (1.6 GB; manifests `run-manifest.json` and `load-manifest.json` inside).
- Event log: /home/majorandres/scholarchain/modules/spark/target/w3-r4/event-log/local-1795189096693 (3.3 GB).
- Run log: /home/majorandres/scholarchain/modules/spark/target/w3-r4.log.
- Evidence for the orchestrator to copy: /home/majorandres/scholarchain/modules/spark/target/r4-evidence/ (with SHA256SUMS).
- Check log: /home/majorandres/scholarchain/modules/spark/target/s3-check.log.
