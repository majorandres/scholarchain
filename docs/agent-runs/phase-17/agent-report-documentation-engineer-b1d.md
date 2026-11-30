# Agent report: documentation-engineer, wave B1-d (Phase 17 Part B)

Saved verbatim by the orchestrator on 2026-11-29; only the harness's two-space indent was removed. Subagent tokens
112,468; 34 tool uses; 183 s.

```text
STATUS: COMPLETE
OWNER: documentation-engineer
WORK ORDER: Phase 17 Part B, wave B1-d: document every place `modules/spark/src/main/**` brings data to the driver, with its bound (autograder A01). Describes code commit 7fb89aa.
FILES CREATED: docs/spark-driver-collects.md
FILES MODIFIED: none
COMMANDS RUN: read-only grep and sed -n over modules/spark/src/main, modules/spark/src/test, scholarchain-defaults.conf and archived run files; git rev-parse --short HEAD (7fb89aa); git status --short modules (clean); one python3 -I-free path-existence and link scan of my own file. One Bash call was BLOCKED by guard-dangerous.sh (class X1, a shell function used as the command word). I did not retry or work around it. I used the Read tool and plain grep and sed instead. No sbt, Spark, AWS, Anthropic or Voyage call.
TEST RESULTS: not run (no sbt, by instruction). The test column in the document comes from a text search of modules/spark/src/test/**, not from a test run.
VALIDATION RESULTS: Link and path check of docs/spark-driver-collects.md: 0 markdown links; 5 backticked repo paths that are real files, all exist (the scholarchain-defaults.conf path twice, the phase-15 exp-b 08-export-report.json twice, the phase-06 r4-run-manifest.json once). The 3 other path-like matches are the globs `modules/spark/src/main/**` and `modules/spark/src/test/**`, which are patterns and not files. I checked config line numbers against the file (windows 193-197, maxSteps 214, sampleSize 216, maxHops 218, maxSemanticSummaries 202, evidenceShards 208) and fixed three that were off.
ASSUMPTIONS: Phase 6 r4 run is labelled local (Phase 6 had no AWS run). Phase 15 exp-b "scale-2core-extra" report is labelled aws. Text search of tests for bound names was limited to names such as poolSize, sampleSize, maxHops, evidenceShards. "No test" means none found by that search.
RISKS: The "approximately 76 .count() lines" figure is from a per-file `grep -c` on `.count()`, and includes a few `groupBy().count()` transformations. It is labelled "about". No collect result size is measured anywhere except the r4 local job8 and reject numbers and the Phase 15 B export file counts. The doc says "not measured" elsewhere.
MANUAL ACTION REQUIRED: B1-c should add the link to docs/spark-driver-collects.md from docs/architecture.md. The human should read the Known limits list below for the README's known-limits section.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: orchestrator review of the document, then the Part B reviewer on A01.

Findings
- 24 `.collect()` driver actions, 5 `.head()`, 1 `df.isEmpty`, about 76 `.count()` lines, 3 `broadcast(...)` join hints; 11 call sites that look like driver actions are local collection operations (Inputs.scala `Option.collect` x6, PathStats `.tail`, `ExportIo` `.take`/`.head`, `Seq[DataFrame].reduce` in Rejects.scala:54 and ComponentsJob.scala:95, local `.count {}` at ExportJob.scala:413 and ComponentsJob.scala:205). Not found: collectAsList, collectAsMap, takeAsList, first, toLocalIterator, takeOrdered, parallelize, sparkContext.broadcast. `.limit` calls are transformations.
- The four autograder sites: BridgesJob.scala:111 (one row per window), CanonicalBuilder.scala:535 (one row per fixed (stage, reason), under 20 groups; local r4: 1 group, 3966 rejects counted in Spark), CanonicalBuilder.scala:572 (2 rows), CoauthorGraphBuilder.scala:183 (3 reject reasons). All are driver actions on a groupBy result, all bounded by a constant or a window count.
- No driver action collects a graph table, BFS rows or a path set.

Summary table (file:line | kind | what | bound | holds? | test)
| BridgesJob.scala:111 | D collect | per-window aggregates | one row per window (3 in defaults) | yes | no |
| SemanticSummaries.scala:482 | D collect | count per summary type | 4 types | yes | no |
| TemporalComparison.scala:233 | D collect | count per presence value | 3 values | yes | no |
| TemporalComparison.scala:260 | D head | five sums | 1 row | yes | no |
| CanonicalBuilder.scala:82 | D head | rows and entities totals | 1 row | yes | no |
| CanonicalBuilder.scala:535 | D collect | rejects per (stage, reason) | fixed codes, under 20 | yes | no |
| CanonicalBuilder.scala:572 | D collect | count per resolved flag | 2 rows | yes | no |
| CoauthorGraphBuilder.scala:183 | D collect | rejects per reason | 3 reasons | yes | no |
| CoauthorGraphBuilder.scala:189 | D collect | edges and joint pubs per window | one row per window | yes | no |
| CommunitiesJob.scala:131, 263, 270, 276 | D collect | per-window counts and summary | one row per window (:131 once per LPA step, maxSteps 10) | yes | no |
| KCoreJob.scala:116 | D head | max coreness | 1 row | yes | no |
| KCoreJob.scala:150 | D collect | per-window rows and max coreness | one row per window | yes | no |
| KCoreJob.scala:159 | D collect | node count per (window, coreness) | windows x distinct coreness (at most max degree) | data-sized | no |
| PathsJob.scala:221, 331 | D head | largest component row; max hop idx | 1 row each | yes | no |
| PathsJob.scala:425 | D collect | hop histogram | at most maxPathHops (20) rows | yes | no (Wave2Spec:536 covers the hop limit behaviour, not the size) |
| PathsJob.scala:459 | D collect | count per pair status | at most 5 statuses | yes | no |
| CollaborationMetrics.scala:132, 136, 186 | D collect | per-window aggregates | one row per window | yes | no |
| ComponentsJob.scala:152, 179, 192, 199 | D collect | per (window, scope) or per window | windows x 2 scopes, or one row per window | yes | no |
| ExportIo.scala:161 | D collect (RDD) | one ExportedFile record per CSV file | ceil(rows/500000) per table | data-sized | ExportSpec:180 (validation only) |
| ExportIo.scala:192 | D collect (RDD) | one record per JSONL shard | evidenceShards 1024; 1 per unit file | yes | ExportSpec:180 (min 1 only) |
| ExportTables.scala:227 | D isEmpty | table has any row | at most 1 row | yes | no |
| about 76 `.count()` lines | D count | one Long each | one number | yes | no |
| CoauthorGraphBuilder:43, CollaborationMetrics:97, PathsJob:420 | D broadcast hint | window table; diameter sample | one row per window; at most 64 rows | yes | Wave2Spec:510 for the sample |
| Inputs.scala (6 sites), PathsJob.scala:121, ExportIo.scala:74/86/131, Rejects.scala:54, ComponentsJob.scala:95/205, ExportJob.scala:413 | L local collection | n/a | n/a | n/a | n/a |

Known limits (owner spark-engineer; not fixed in Phase 17)
1. KCoreJob.scala:159: rows = windows x distinct coreness values, at most windows x (max degree + 1). No config cap, no test. Local r4: 143 rows. AWS: not measured.
2. ExportIo.scala:161: ExportedFile records = ceil(rows / 500000) per table, grows with row count, no cap, no upper-bound test. AWS exp-b: 1 file per table label, 3 for COAUTHORED_WITH.
3. The number of windows is a configuration value (3 in defaults). The code has no cap, so a configuration with thousands of windows would multiply every "one row per window" collect.
4. No test asserts the size of any collected result. The bounds are read from code (groupBy keys, limit values).
5. Broadcast joins send their small side through the driver. Bounded by window count and diameterSampleSize (64) in defaults. The code has no check if config is raised.

Replayed commands
- git rev-parse --short HEAD: 7fb89aa.
- git status --short modules: no output (clean).
- grep and sed -n reads of the Spark sources, tests, defaults conf and archived manifests (read-only; observed output was used for every line citation).
- python3 path-existence scan of my file: all 5 backticked repo files exist.

Not replayed
- sbt check, any Spark job: not run by instruction. The r4 and Phase 15 numbers are cited from archived files (docs/agent-runs/phase-06/r4-results/r4-run-manifest.json, local; docs/agent-runs/phase-15/evidence/p15-w2/experiments/exp-b-scale-2core-extra/08-export-report.json, aws).

Link check: docs/spark-driver-collects.md has 0 markdown links, 5 path references to existing files, 0 broken.
```

---
Orchestrator check (2026-11-29): `grep -rn -F '.collect()' modules/spark/src/main | wc -l` = 24, as reported.
`KCoreJob.scala:154-159` and `BridgesJob.scala:105-111` read as described (a `groupBy` + `agg` + `collect()` with
the "bounded" comment). The known limits 1 to 5 are passed to B1-a for README section 9. The B3 reviewer checks
the rest of the table.
