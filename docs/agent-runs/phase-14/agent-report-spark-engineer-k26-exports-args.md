STATUS: COMPLETE
OWNER: spark-engineer
WORK ORDER: Phase 14, decision K26 step 1. Read-only answer on the ExportsMain side. I changed no file, ran no sbt and made no AWS call. I used Read plus read-only shell greps/sed. The Grep tool was not tried. No command was blocked by the guard.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: Read of ExportJob.scala, Pipeline.scala, SemanticUnits.scala, Configuration.scala, spark.json and ExportTables.scala. Read-only grep/sed/ls over modules/spark, modules/core resources and docs/agent-runs/phase-14 (run-7 deploy report).
TEST RESULTS: not run (read-only question)
VALIDATION RESULTS: findings below come from source only. Nothing was executed.

ANSWERS (paths are under /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/ unless noted)

1. `--run`
- It is required. `required("run")` is at ExportJob.scala:849 and throws "missing --run" otherwise (ExportJob.scala:833-834).
- The value is the Phase 6 run root: `s3://<graph bucket>/<PREFIX_GRAPH>/run=sc-run-v1-<64 hex>`. The doc at ExportJob.scala:825-826 says the same. A trailing "/" is stripped (ExportJob.scala:324).
- Main builds the root as `<--out minus trailing slashes>/run=<HadoopConfig.runSegment(runId)>` (Pipeline.scala:209-210).
  - runSegment turns "sc-run:v1:<hex>" into "sc-run-v1-<hex>" by replacing ":" with "-" (core Configuration.scala:481-484).
  - So the run-7 root is `<out>/run=sc-run-v1-eab9ab34e0ad26ebb7e4437d3afe1013702754daccef11ecfd292505ebd5f9e8`.
- The run ID is a deterministic hash (RunContext.scala:140-153, `deriveRunId`) of these inputs:
  - the labels "spark-graph", SparkVersions.Graph and SparkVersions.Metric;
  - the J09 run ID and the sha256 of the J09 export manifest;
  - the ER run ID, the ER policy version and the adjudication cache sha256;
  - a content hash of configText (RunContext.scala:121-138). It covers the windows, comparison, summary split and maxSemanticSummaries, benchmark, labelPropagationMaxSteps, diameter sample size and seed, includeOversizePairs, effective-diameter percentile, maxPathHops, summaryListSize, checkpointInterval and maxTeamSize.
- It does not use the commit SHA, a clock, or an output location (RunContext.scala:140-142).
- A script could not compute it without extra work. It needs the J09 manifest hash, the ER summary and the adjudication cache hash, so it would need the same logic as Inputs.identity (Pipeline.scala:194) plus the config text. In practice the run ID is read after Main from `<out>/run=*/run-manifest.json` (field `runId`, 37 KB for run 7).
- Locating the run without being told:
  - ExportsMain has no `--out`, no pointer file and no "newest run" logic. `--run` is the only locator (ExportJob.scala:849).
  - What exists is the run's own files, which let a script read the ID after Main: `run-manifest.json` and `load-manifest.json` sit at the run root (Pipeline.scala:330, `RunManifestWriter.write(spark, root + "/run-manifest.json", ...)`, and the `load-manifest.json` write below it). The stage-args can supply the run segment only if the pipeline script lists `<out>/run=*/` after the spark stage and passes it in.
  - ExportJob reads the run ID from the manifest, never recomputes it (ExportJob.scala:59-61). It sets invariant `export.runRootDoesNotMatchRunId` if the directory name differs from `run=<segment of runId>` (ExportJob.scala:348-351). That invariant is counted, not fatal.

2. `--er`
- It is optional. The code is `a.get("er")` passed as `erOverride` (ExportJob.scala:849), and it is used as `erOverride.getOrElse(info.erDir)` (ExportJob.scala:417).
- `info.erDir` is `inputs.erDir` from the run manifest (ExportJob.scala:104). For run 7 that is the `--er` URI given to Main, so the spark stage-arg's ER URI is already recorded and `--er` can be omitted.
- ER is used for the resolved author mentions: `<er>/summary.json` and `<er>/assignments` (ExportJob.scala:200-249). It reads assignments whose entityId starts with MentionPrefix, keeps the accepting match paths, and adds a mention name from the J09 `author-mentions` dataset (`info.j09Dir`, ExportJob.scala:257-280). These feed the `AuthorMention` vertices and `RESOLVES_TO` edges in the Neptune CSV (ExportTables.scala:368 and 538-543).
- If the ER output is missing, or its summary run ID differs from the run's `erRunId`, `readMentions` returns Left (ExportJob.scala:209-216). The job does not fail. It lists AuthorMention and RESOLVES_TO under `notExported` in the manifest with the reason (ExportTables.scala:538-543). Export files for those two labels are then silently absent from the load manifest, so the loader would see no mentions.
- If the J09 author-mentions dataset is missing, mentions are still exported with null names, and invariant `export.mentions.nameSourceMissing` is 1 (ExportJob.scala:266-267).

3. `--shuffle-partitions` and `--rows-per-file`
- `--shuffle-partitions` is optional. It sets `spark.sql.shuffle.partitions` only when given (RunContext.scala:260). Otherwise the Spark/EMR default applies, and I did not read the cluster's EMR configuration. Stock Spark's default is 200, and adaptive query execution is on by default in Spark 3.5. The parse is not validated for the exports job (it is only `.toInt`, ExportJob.scala:844). Main validates it as >= 1 (Pipeline.scala:656-660).
- Is 64 appropriate for dblp-only? Nothing in the exports job contradicts it. I have no export run to measure, and the reasoning is the same as spark.json:24. It reads the same Parquet tables and does joins, distinct counts and repartitions of similar size.
  - CSV file counts do not depend on it. `writeCsv` repartitions to exactly `fileCount(rows, rowsPerFile)` partitions (ExportIo.scala:109-110 and 135-136).
  - Semantic-unit and evidence writes use explicit partitioners (1 and `evidenceShards`, ExportJob.scala:540-546 and 576).
- `--rows-per-file` defaults to 500000 (`DefaultCsvRowsPerFile`, ExportJob.scala:36 and 838). It is not a config key, only this flag.
- File counts follow `max(1, ceil(rows / rowsPerFile))` per label (ExportIo.scala:109-110). For tier-small, the loader sees 1 CSV file per label unless a label exceeds 500,000 rows. I could not confirm run 7's per-label row counts from the saved docs. The k-core run changed 78,572 rows in round 2, which suggests tens to low hundreds of thousands of researchers. Whether Work or AUTHORED_BY edges exceed 500,000 is therefore unverified. If they do, the loader sees 2 or more files for that label. There is no ExportJob config for this beyond the flag.
- The evidence JSONL is `evidenceShards` = 1024 (scholarchain-defaults.conf:208). It writes at most 1024 files, and fewer when a shard is empty (ExportIo.scala writeShardedLines skips empty partitions). On a small graph, many may be small.

4. Environment
- ExportsMain calls `ConfigLoader.loadFromProcessEnvironment()` (ExportJob.scala:835), the same as Main (Pipeline.scala:705). The full config is validated and must resolve, so the same required `SCHOLARCHAIN_*` variables must be set. That includes the bucket, vector bucket, table prefix and Neptune/secret placeholders, exactly as in spark.json:5-18.
- The values ExportsMain then uses are these:
  - `full.spark` windows and summary settings;
  - `exports.supportingWorkIdsInline`, `evidenceShards`, summarySplit and `maxSemanticSummaries` (ExportParams.fromConfig, ExportJob.scala:38-45);
  - `checkpointInterval`, which is only passed to the session (ExportJob.scala:845).
- It never writes to a checkpoint dir. `SCHOLARCHAIN_SPARK_CHECKPOINT_DIR` is not required by the exports job, but harmless.
- Overrides: `SCHOLARCHAIN_SPARK_MAX_SEMANTIC_SUMMARIES`, `SCHOLARCHAIN_SPARK_EXPORTS_SUPPORTING_WORK_IDS_INLINE` and `SCHOLARCHAIN_SPARK_EXPORTS_EVIDENCE_SHARDS` (scholarchain.conf:161, 170-171). None is in spark.json, so defaults apply (scholarchain-defaults.conf:202-208: 10000, split 4000/500/500/4000/1000, inline 10, shards 1024).
- Constraint: the config in force must match what Main used, otherwise the unit selection differs, but the run ID is not affected (ExportJob.scala:11-13). The windows come from the run manifest (ExportJob.scala:88-90, 109), not from config.
- Other differences from Main's args: it has no `--j09`, `--out` or `--commit-sha`. The flags are `--run`, `--er`, `--rows-per-file`, `--master`, `--shuffle-partitions` and `--event-log-dir` (ExportJob.scala:823-828). Any unknown "--x" is accepted as key/value by `Main.parse` (Pipeline.scala:575-584), but an odd argument throws.
- The stage-arg file should be spark.json with `--class org.scholarchain.spark.ExportsMain`, the same appMasterEnv conf block, the `--run` URI, and `--shuffle-partitions 64`, without j09/er/out/commit-sha. `--er` is optional.

5. Expected runtime
- This is a rough bound with a big uncertainty and no measured export number. Main's CSV "exports" job took 94.9 s on run 7, and it wrote 4 CSV tables.
- ExportJob does more:
  - 13 mandatory Parquet table reads plus count checks;
  - a wide metrics table;
  - mention resolution, which reads ER assignments;
  - about 10 or more CSV label tables, each counted and `distinct`-checked;
  - evidence shards (1024 JSONL files at most, each held in memory);
  - semantic units for 5 types, with a distinct over vector keys and anti-joins;
  - one sha256 pass per file.
- The driver does not collect the graph (only one record per file).
- I expect roughly 5 to 15 minutes on 1 primary + 2 core m5.xlarge, scaling to +1 task. Semantic summaries took 27.4 s and the path job 346 s, but the exports job reads those paths tables (`path-evidence/type=pair` and `type=step`) and sorts them for the evidence/path units. A bound of 20 minutes is safe, and 30 minutes is a generous step timeout. Spark stage timeouts exceeded this in run 7 (K22 set 9000 s for the spark stage) so no timeout change is needed for exports.
- The step cost is under about $0.20 at the $0.24 per m5.xlarge-hour rate, if the cluster is already up (4 nodes = about $0.96 per hour).

6. Rerun safety
- ExportJob refuses at these exact checks, in this order:
  - `require(!fs.exists(root + "/export"))`, message "the exports of this run already exist" (ExportJob.scala:331-334);
  - `require(!fs.exists(root + "/load-manifest.phase6.json"))`, message "the Phase 6 manifest backup already exists" (ExportJob.scala:335-338).
- Both checks run before anything is written. They come after `RunInfo.read` reads `run-manifest.json` (ExportJob.scala:328).
- It also requires, before writing, that `load-manifest.json` has `schemaVersion == 1` (ExportJob.scala:339-343) and `runId` equal to the run manifest's (ExportJob.scala:344-347). On a successful run, `load-manifest.json` is replaced with schemaVersion 2, so a later rerun would fail that check too.
- Write order in a run: the CSV files, then the evidence shards, then the units (all under `export/`), then `export/export-report.json` (ExportJob.scala:669), then the copy to `load-manifest.phase6.json` (ExportJob.scala:670-679), then the sha256 check of the copy (ExportJob.scala:680-683), then the new `load-manifest.json` is created with overwrite (ExportJob.scala:684-686).
- A failed half-run:
  - If it fails before `export-report.json` is written, it leaves a partial `export/` directory (some CSV, evidence or unit files) with no backup and the Phase 6 `load-manifest.json` intact. Any retry hits the `export/` exists check and refuses.
  - Cleaning that is a delete of `<run root>/export/` under S3 (and the `load-manifest.phase6.json` if it exists), which only the human can do (data destruction rule). I did not find any code in the job that cleans up.
  - If it fails after the backup copy and before the new manifest write, `export/` and the backup exist and `load-manifest.json` is the Phase 6 one. A retry would fail at both checks. Recovery needs the human to delete `export/` and `load-manifest.phase6.json`.
  - A failure inside `fs.create(..., true)` of the manifest at the very end could leave a truncated `load-manifest.json`. The Phase 6 original would still be in `load-manifest.phase6.json`.
- The job writes no files outside the run root. Empty files are not written, so an empty label produces no CSV.
- Retry needs: delete (by the human) the whole `export/` prefix and `load-manifest.phase6.json`, check `load-manifest.json` is the schemaVersion-1 original (or restore it from the backup), then rerun the same step. I did not run anything to confirm this.
- Note: the job is not atomic. Because it checks existence only at the start, two concurrent runs on one root could both pass.

7. Document types
- `SemanticUnits.CollaborationCommunity = "collaboration-community"` (SemanticUnits.scala:111).
- The five types are listed in `DocumentTypes` order (SemanticUnits.scala:110-123), and each file is `export/semantic-units/<documentType>.jsonl` (ExportJob.scala:574), relative to the run root:
  1. `researcher-profile.jsonl`
  2. `collaboration-community.jsonl`
  3. `paper-abstract.jsonl`
  4. `collaboration-path.jsonl`
  5. `topic-institution-summary.jsonl`
- Files are written only when a type has at least one unit. Empty partitions produce no file (ExportIo.writeShardedLines).
- The run-7 deploy report found `semantic-units/` absent and `semantic-summaries/` Parquet present for community, path, researcher and work (docs/agent-runs/phase-14/agent-report-deploy-engineer-run7-result.md:84-85). That is consistent with ExportsMain never having run.

ASSUMPTIONS:
- The run-7 `--er` URI is recorded as `inputs.erDir` in `run-manifest.json`. This follows from source (Pipeline.scala:194 and RunInfo.read at ExportJob.scala:104) but I did not read the S3 manifest.
- The runtime estimate is an engineering judgment, not measured.
- I did not verify the EMR cluster's default `spark.sql.shuffle.partitions`.

RISKS:
- A failed exports step leaves partial `export/` output that blocks retries, and the cleanup is a human S3 delete.
- If ER output or the run ID check fails, mention vertices and edges are silently omitted (listed only in the manifest `notExported`). The exports job still reports success. The human should check `notExported` and `export.mentions.*` in `export/export-report.json` after the run.
- 64 shuffle partitions is untested for ExportJob.
- The exports step replaces `load-manifest.json` in place. If the loader reads it before the stage ends, it sees the old format.
- ExportsMain needs the full set of `SCHOLARCHAIN_*` variables, like Main. Omitting one fails config validation at startup.

MANUAL ACTION REQUIRED: none from this answer. The human decides the exports stage-args and the retry procedure.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: infra-engineer adds the `exports` stage-arg (spark.json shape, class ExportsMain, `--run <out>/run=<segment>`, optional `--er`, `--shuffle-partitions 64`). The human then submits the step after review. Spark module tests and `sbt check` are unchanged, since no source changed.

Graph and metric counts: no run performed. Run under discussion: `sc-run-v1-eab9ab34e0ad26ebb7e4437d3afe1013702754daccef11ecfd292505ebd5f9e8` (commit 2f899a8e90c2). Per-label row counts for the export are not known until it runs. The time window is taken from `run-manifest.json` (the widest window is used for units, ExportJob.scala:352 and 755).

Partitioning and shuffle: CSV tables use `repartition(n = ceil(rows/rowsPerFile), id)` plus `sortWithinPartitions` (ExportIo.scala:135-136). Evidence uses `partitionBy` with `ShardPartitioner(1024)`, and units use 1 shard per type. Other shuffles follow `spark.sql.shuffle.partitions` (64 if passed).

Output paths: `<run root>/export/neptune/vertices/<Label>-<nnnnn>.csv`, `<run root>/export/neptune/edges/<LABEL>-<nnnnn>.csv`, `<run root>/export/evidence/coauthor/shard=<nnnn>.jsonl`, `<run root>/export/semantic-units/<documentType>.jsonl`, `<run root>/export/export-report.json`, `<run root>/load-manifest.phase6.json` (backup), and a new `<run root>/load-manifest.json` (schemaVersion 2).

---
Orchestrator notes (not part of the agent's report):
- The report answers the ExportsMain side of the human's K26 questions. Short form:
  - `--run` is required and is the only way to locate the run. The run ID is a deterministic hash of the inputs,
    but only Spark-side logic can compute it, so it has to be read after Main (`run=*/run-manifest.json`).
  - `--er` is optional, because the run manifest records the ER directory.
  - `--shuffle-partitions 64` is advised for dblp-only.
  - Runtime is about 5 to 15 min; spark-engineer calls 30 min a generous step timeout.
- The pipeline side (how the stage gets `--run`, the timeout value, plan 11 and IAM) is waiting on infra-engineer's
  parallel read.
- The retry risk matters for run 8: a failed exports step leaves `export/` behind, and a retry then needs an S3
  delete that only the human can do. A failure in the stages before exports produces a new run ID only if the
  inputs change.
