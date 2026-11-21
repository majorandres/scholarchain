STATUS: COMPLETE
OWNER: spark-engineer
WORK ORDER: docs/agent-runs/phase-07/prompt.md, wave 0, spark-engineer (L6 and L9 exports-only job, Phase 6 gate carry-over F3 and F1, breakages from the core change, runs on the fixture and on r4)

FILES CREATED (all under modules/spark/):
- src/main/scala/org/scholarchain/spark/ExportJob.scala: ExportParams, RunInfo, ExportJob.run, ExportsMain (entry point)
- src/main/scala/org/scholarchain/spark/ExportTables.scala: Gremlin CSV tables for 7 vertex and 7 edge labels
- src/main/scala/org/scholarchain/spark/ExportIo.scala: executor-side CSV and sharded JSONL writers, shard function
- src/main/scala/org/scholarchain/spark/SemanticUnits.scala: the five document types
- src/test/scala/org/scholarchain/spark/ExportSpec.scala: 20 tests
- Evidence for the orchestrator to archive: modules/spark/target/p7-evidence/ (summary.txt, samples.txt, load-manifest.v2.json, load-manifest.phase6.json, export-report.json, r4-export.log without INFO lines). Logs in modules/spark/target/: p7-exportspec-1.log (red, 5 failures), p7-exportspec-2.log, p7-sparktest-1.log, p7-r4-export-full.log, p7-check-1.log (red, 1 failure), p7-check-2.log, p7-check-3.log (final green).

FILES MODIFIED (modules/spark/ only):
- src/main/scala/org/scholarchain/spark/RunContext.scala: the run-ID hash now includes the 5th split field.
- src/main/scala/org/scholarchain/spark/Pipeline.scala: the run manifest writes the 5th split field.
- src/test/scala/org/scholarchain/spark/Fixture.scala: new required env vars.
- src/test/scala/org/scholarchain/spark/Wave2Spec.scala: SummarySplit now has 5 arguments.
- src/test/scala/org/scholarchain/spark/RunSpec.scala: the Neptune CSV test is renamed "S8 (legacy Phase 6 export)" and now also asserts the legacy coauthor file keeps its `supportingWorkIds:String[]` column. See "RunSpec" below.
- README.md (modules/spark): F3 text, split text, env-var block, new "Job 12" section, a legacy note under Job 11.
No other path was touched. Root README.md, entity-resolution, build.sbt and core were not touched. Nothing committed.

DECISIONS
1. 5th split field. `RunContext.configText` hashes all five fields (researcher,community,path,work,topicInstitution). Job 10 ignores `topicInstitution`, so the Phase 6 summary text is unchanged. A new Phase 6 run with the Phase 7 defaults gets a different run ID from r4. That follows from the 5th field and from work 5000 to 4000, so it is by design. Test: "F1: the metric version is unchanged, and the split is in the run ID".
2. r4 identity. The exports job reads the run ID from run-manifest.json and never calls deriveRunId. The export parameters (k, shards, rows per file, split) are not in any run ID. `SparkVersions.Metric` stays spark-metrics-v1, because no metric changed. No run-manifest.json or Parquet file of r4 changed.
3. DatasetSnapshot `~id` = the run ID works for me. The test asserts `Ids.isNodeId(DatasetSnapshotNode, id)`.
4. AuthorMention. Phase 6 wrote no mention table. The job reads the ER assignments from `inputs.erDir` in the run manifest and checks `inputs.erRunId` against summary.json. It applies the job 1 rule (accepting match path resolves a mention). It is the only place the job reads a Phase 6 input instead of its output. If the ER output is missing or the run ID differs, AuthorMention and RESOLVES_TO go to `notExported` with the reason (tested with `--er /nonexistent/er`).
5. Unresolved mentions get no AuthorMention vertex. Their Researcher vertex already has the same ID (Neptune IDs are global). They are counted: `export.mentions.notExportedBecauseTheyAreTheirOwnResearcherVertex` = 51,427 on r4, which equals the Phase 6 unresolved researchers.
6. Edge IDs. COAUTHORED_WITH uses the job 2 `edgeId` (the window is hashed in, plus a `window` property). The other edges use `StableIds.graphEdgeId(type, directed, from, to, graphVersion)`. AUTHORED is now Researcher to Work, so its IDs differ from the legacy AUTHORED_BY IDs. The Phase 6 Parquet has no edge ID for authored, has-topic, affiliated-with, so only vertex and coauthor IDs are "Spark output identifiers" in the strict sense.
7. documentType values are the index names without `-v1`: researcher-profile, collaboration-community, paper-abstract, collaboration-path, topic-institution-summary. Vector key `<documentType>:<entityId>:<window>`; window is the widest ("all").
8. Unit `source` (paper-abstract) is a JSON array of dataset names, not a string, so a merged work matches every source. storage-engineer and rag-engineer need to know.
9. Topic and institution units. Topics are ranked by works in the window, institutions by researchers with a work in the window. The two ranks are interleaved (topic 1, institution 1, topic 2, ...) and the first `topicInstitution` are kept, so the code picks no ratio. Documented in SemanticUnits.scala and the README.
10. Evidence pointer is `export/evidence/coauthor/shard=<nnnn>.jsonl#<edgeId>`, relative to the run root. This is your design as ordered. A better design would be byte-offset pointers, but one shard is about 2,500 lines (~250 KB) on r4, so a full-shard read is cheap. I kept yours.
11. No ResearcherMetricCache. The vertex already carries the metrics (`<metric>_<window>`, for example `publicationCount_2023`: P_r, C_r, T_r, A_r, M_r, W_r, oversize, bridge, coreness, component and community scope all). One openCypher query on one vertex answers a runtime lookup, and the metrics are immutable per run. A second store would be a second source of truth with no access pattern of its own. M_r's work list is an array, so it is in the researcher unit, not on the vertex. A researcher absent from a window has an empty cell, not 0.
12. "The cache" is the ER adjudication cache: `modules/entity-resolution/adjudications/adjudications-v2.jsonl`, sha256 eed227cd...ab8de. I checked that sha256sum of that file today equals the manifest value. It is on the DatasetSnapshot vertex (`adjudicationCacheSha256`, `adjudicationCachePath`).

COMMANDS RUN (observed):
- sbt -batch sparkAnalytics/scalafmt, sparkAnalytics/Test/scalafmt, sparkAnalytics/compile
- sbt sparkAnalytics/testOnly org.scholarchain.spark.ExportSpec (twice)
- sbt sparkAnalytics/test
- sbt check (three times, see TEST RESULTS)
- sbt "sparkAnalytics/Test/runMain org.scholarchain.spark.ExportsMain --run <r4 run root> --master local[*] --shuffle-partitions 48" with -Xmx9g and local placeholder values for the required SCHOLARCHAIN_* env vars
- sbt sparkAnalytics/Test/runMain org.scholarchain.spark.CopyEvidence (existing test tool, for the evidence copies and the INFO-filtered log)
- read-only python3 -I checks (sha256 of all files, trace sample), git status, grep, ls, du, df

TEST RESULTS:
- `sbt check` PASSED after my last source change (run 3, log modules/spark/target/p7-check-3.log). Per project: sparkAnalytics 324 of 324, core 191, hadoop 212, entityResolutionKeys 57, others 201 and 191. No failed test in that log.
- `sbt check` run 1 failed once: Wave1Spec "job 2: oversize pairs are read only when asked for" hit its 10 minute timeout (log p7-check-1.log, red evidence). The same test takes about 35 s normally and passed in runs 2 and 3 with no source change in between (run 2) and after one test-only change (run 3). I did not find the cause. A likely contributor was machine load; ExportSpec took 274 s in that run against 47 s in isolation. I also found one real race in my own test: ExportSpec wrote the pipeline result of the shared `SparkTest.default`, whose report other suites read. I changed it to its own `SparkTest.runFixture()` before run 3. The Wave1Spec hang may be a pre-existing flake (P6-09 records a hung test in Phase 6). Unverified.
- ExportSpec, 20 of 20 pass. Hand-checked values in ExportSpec:
  - R01-R02 window all: ~id = `StableIds.coauthorEdgeId`, count 2, inline `W01` (k=1), pointer with a shard computed independently with BigInt, the exact shard line `{"edgeId":...,"supportingWorkIds":[W01,W02]}`.
  - R01 per-window metrics: 2023 P1 C2 T2 A2.0 M2 W2, 2024 P1 C1 T1 A1.0 M1 W1, all P2 C2 T3 A1.5 M2 W3, coreness 2/1/2, component 6, community 6.
  - R11 has an empty 2024 cell.
  - Row counts by label: 13 researchers, 10 works, 24 AuthorMention of 25 mentions, 23 coauthor edges (11, 7, 5), 21 AUTHORED, 9 PUBLISHED_IN (the S404 venue is missing and counted), 4 HAS_TOPIC.
  - Units: 13, 4, 15, 9 and 4 (T1, I1, T2, I2 in that order), total 45.
  - A test fails on any `[` or `]` in any CSV header, on any vertex property without `(single)`, on any edge property with a cardinality, and on any list-valued cell. It also asserts that the legacy Phase 6 file does contain `String[]`, so the test can fail.
  - Every coauthor pointer resolves; shards are sorted by edge ID.
  - Manifest: schemaVersion 2, only CSV and JSONL listed, nothing under `neptune/` listed, sha256 and bytes and rows recomputed per file, every file under export/ listed, SUPPORTED_BY in notExported.
  - The Phase 6 manifest is saved byte for byte; no Phase 6 file changed.
  - A second export of a copy gives byte-identical files and manifest.
  - Re-export is refused.
- Red evidence: `ExportSpec` cannot compile without the new classes. Its first run (p7-exportspec-1.log) failed 5 tests on real defects, now fixed: a venue ID that is not a vertex counted as a reference violation, and `.crc` side files in the comparisons. The F1 test (5th split field in the run ID) fails against the old 4-field hash; I did not capture a separate red log for it.
- RunSpec, what changed: the Neptune CSV test is renamed "(legacy Phase 6 export)" with a comment, and gains one assertion that the legacy coauthor file keeps `supportingWorkIds:String[]`. All its other assertions are unchanged and pass. The legacy file is still written by job 11 and still has the array column. It is not listed in the v2 manifest. Dropping it from the pipeline is a separate decision (about 1 GB on r4); I did not make it.
- Wave2Spec: SummarySplit(2,1,1,2,1) only.
- Other tests: no change.

VALIDATION RESULTS (r4, run ID sc-run:v1:08187dc437c8d6af50d513c6b44ed4368472efc7430096fbfdc45703cf718231, metric spark-metrics-v1, graph spark-graph-v1, export spark-exports-v1; windows 2023, 2024, all; unit window all):
- Job: 1,051 files, all invariants hold, 260 s in the job (sbt total 244 s), local[*], 48 shuffle partitions, -Xmx9g.
- All 23 export invariants are 0.
- Independent python check:
  - all 1,051 files: sha256, size and rows equal the manifest, 0 mismatches, 0 unlisted, no legacy `neptune/` file listed;
  - 5,000 random COAUTHORED_WITH edges: pointer resolves, inline = first 10 sorted IDs, supportingWorkCount = jointPublicationCount = list size, and both researchers have an AUTHORED edge to every listed work, 0 failures;
  - 2,600,504 distinct coauthor edge IDs; largest list 65 works.
- Only `load-manifest.json` was rewritten, and `load-manifest.phase6.json` was added. The saved copy is 20,889 bytes with sha256 59f1b5b6...c60ad, equal to the original. The new manifest records that hash.
- Not done: no second export of r4 (the job refuses to re-export), so byte-identical output is shown on the fixture only, not on r4. No Spark event log was captured for this run (no --event-log-dir), so there are no stage DAG or shuffle-byte numbers for it. See "Partitioning and shuffle" for what is known by design.
- Not verifiable here (no AWS, L16): that Neptune accepts empty cells as "no property", `;` inside a plain `String(single)` value, `Bool` as a type name, and the exact CSV dialect. These follow the documented Gremlin CSV format but were not loaded.

ASSUMPTIONS:
- Property names use window labels, so labels must match `^[A-Za-z0-9_]+$` (checked; the run fails otherwise).
- A Topic's text is the vertex property `name` (not `label`), so no property is called `label`.
- `csvRowsPerFile` (default 500,000) is a CLI-only layout parameter recorded in the manifest. There is no configuration key. domain-engineer could add one.
- The F3 sentence: I could not find a README sentence that says the invariant "always" reveals a cap mismatch. README line 162-164 already said it shows one only when Spark's cap is the smaller. I rewrote that paragraph to say the invariant can reveal one, does not always, and that zero violations does not prove the caps are equal. If the human meant another file or text, please point me to it.
- The 5th split field enters the run ID (decision 1).

RISKS:
- Wave1Spec hang in check run 1 (above). Unexplained. If it recurs, route a look at running suites concurrently on one 2-slot session.
- The legacy Phase 6 Neptune CSV (979 MB on r4; `neptune/` in the run root) still exists and the pipeline still writes it. Someone could load it by mistake. The v2 manifest does not list it.
- The v2 manifest is 340 KB (1,051 files). The `.crc` files that Hadoop's local file system writes next to the manifests exist locally. They are not listed and are not part of the load.
- Evidence shards are sorted in memory by one task, so the shard count must keep a shard small (1,024 shards, ~2,500 edges each on r4).
- The ER assignments are read from the path in the manifest (`inputs.erDir`). For an EMR run this must be an S3 URI that still exists, or `--er` must be given.
- On infra and dataset side (from the domain report, not mine): `infra/terraform/envs/course/main.tf`, `infra/terraform/README.md` and `datasets/scripts/validate_manifest.py` still use the removed env var names. This is infra-engineer and dataset-engineer work.

MANUAL ACTION REQUIRED: none from the human for my work. Decisions that need the orchestrator or human: (a) keep or drop the legacy Neptune CSV in job 11; (b) confirm the evidence pointer format and the `source` array in units for storage-engineer.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none (a scalafmtSbtCheck race with build-engineer did not occur in any of my three `sbt check` runs)
NEXT GATE: wave 0 gate `sbt check` is green for sparkAnalytics. Next is storage-engineer wave 1, which reads `export/` through the v2 `load-manifest.json`.

Graph and metric counts (time windows 2023, 2024, all; run ID above; no metric changed):
- Vertices: Researcher 241,088; Work 101,964; Venue 654; Institution 34,676; Topic 1,728; AuthorMention 837,066; DatasetSnapshot 1.
- Edges: AUTHORED 575,629; COAUTHORED_WITH 2,600,504 (1,270,406 all + 566,597 for 2023 + 763,501 for 2024); PUBLISHED_IN 101,964; AFFILIATED_WITH 280,736; HAS_TOPIC 227,637; RESOLVES_TO 837,066; DERIVED_FROM 101,964.
- Every Phase 6 row count equals the exported count. Mentions in the assignments: 888,493. Resolved: 837,066. Own researcher vertex: 51,427.
- notExported: SUPPORTED_BY only (Phase 8). Every other label had data.
- Units: researcher-profile 4,000; collaboration-community 500; paper-abstract 4,000; collaboration-path 50 (the benchmark pairs found, limit 500); topic-institution-summary 1,000; total 9,550 (limit 10,000).
- Integrity violations: 0 of 23 invariants.

Partitioning and shuffle:
- CSV: each label is hash-partitioned by `~id` into ceil(rows / 500,000) files and sorted within the partition, then written by the executors. This is one shuffle per label.
- Evidence: an RDD `partitionBy` with 1,024 partitions, one per shard, one file per task.
- Units: one partition per document type.
- Counts and invariants are distributed joins and counts; the driver collects only per-file records and counts.
- Shuffle partitions were 48 on r4.
- No stage DAG, task count or shuffle byte numbers were captured. These are by design only; I did not observe them.

Output paths:
- r4 run root: modules/spark/target/w3-r4/out/run=sc-run-v1-08187dc437c8d6af50d513c6b44ed4368472efc7430096fbfdc45703cf718231/
  - export/neptune/vertices/ and export/neptune/edges/: 22 CSV files, 2.0 GB
  - export/evidence/coauthor/: 1,024 JSONL shards, 639 MB
  - export/semantic-units/: 5 JSONL files, 22.8 MB
  - export/export-report.json (counters, invariants, timings)
  - load-manifest.json (schema 2)
  - load-manifest.phase6.json (original)
- Total under export/: 2.5 GB.
- Evidence copies: modules/spark/target/p7-evidence/.

Background tasks started: the r4 export run and the three `sbt check` runs and the sparkAnalytics test run (all finished), plus several "until grep" wait loops. Every wait loop ended because its condition was met. No task is still running to my knowledge. I could not call TaskStop (not available to me).
