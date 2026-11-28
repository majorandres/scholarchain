STATUS: COMPLETE
OWNER: spark-engineer
WORK ORDER: Decision D4 read-only question for Phase 15 planning. Do two same-input, same-jar, same-config pipeline runs on different EMR core counts get distinct Spark run IDs and output locations?
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: read-only `grep`, `sed`, `ls` and `wc` through Bash. The Grep tool was not available in this session. No sbt, AWS or git commands. Nothing was executed.
TEST RESULTS: not run
VALIDATION RESULTS: static trace only, nothing executed. Evidence is below.

ANSWER (short): `--run-label` keeps the two runs apart end to end. The Spark run ID is not hashed from the label directly. The label feeds the pipeline hash `RUN_HEX`, and that becomes the Hadoop J09 run ID, which Spark hashes. A second run with a new label gets a new Spark run ID, new Hadoop, ER and graph directories, and a new RunLedger key. No code or manifest change is needed for the Spark and exports stages. Two things need attention: the cluster-size guard (item 5) and the S3 Vectors keys, which are not run-scoped (item 3).

1. Spark run ID derivation
- `modules/spark/src/main/scala/org/scholarchain/spark/RunContext.scala:158-172`, `deriveRunId`, calls `Hashing.hashedId("sc-run", parts)` and gives `sc-run:v1:<hash>`. The parts are:
  - the literal `spark-graph`
  - `SparkVersions.Graph` and `SparkVersions.Metric`
  - `identity.j09RunId`
  - `identity.j09ExportManifestSha256`
  - `identity.erRunId`
  - `identity.erPolicyVersion`
  - `identity.adjudicationCacheSha256`
  - `contentHash(configText(cfg, params))`
- Its doc comment (`RunContext.scala:154-157`) says it uses no clock, no commit SHA and no output location.
- `configText` (`RunContext.scala:122-142`) covers window rules, comparison, summary split, benchmark, label-propagation steps, diameter sampling, `maxPathHops`, `maxTeamSize` and similar. It leaves out the checkpoint dir. It has no cluster, executor or partition settings, so cluster size is not hashed.
- Not in the hash: the jar, the commit (the `--commit-sha` argument is passed but not hashed), the run label as such, the execution ID, timestamps and the EMR cluster size.
- `InputIdentity` is read from the inputs at `Inputs.scala:265-312`. `j09RunId` comes from `_export-manifest.json` `runId`. `erRunId` comes from ER `summary.json` `runId`. The manifest sha256 is of the manifest text.
- `StableIds.runId` (`modules/core/.../StableIds.scala:423-434`) hashes commit, configHash, stage, attempt and snapshots. It is the generic manifest run ID for `RunManifest`, not the Spark graph ID. Its doc comment says it is timestamp-free.

2. Upstream per-run prefixes
- `scripts/run-bounded-pipeline.sh:333` sets `run_hex = sha256("sc-pipeline-run-v1" + commit + run_label + slice + dblp_label + tier_main_sha + manifest_sha + stage-arg file hashes)`.
- Lines 334-335 give `run_seg = sc-run-v1-<hex>` and print the run ID `sc-run:v1:<hex>`. The comment at lines 326-327 says the same inputs under the same label give the same run ID, and a new label gives a new one.
- Every stage-args file passes `--run-id sc-run:v1:@RUN_HEX@` and uses `.../snapshot=@SNAPSHOT_DBLP@/run=@RUN_SEG@` for its inputs and outputs. Examples are `scripts/emr/stage-args/enriched/j07-publication-team.json:7`, `j09-graph-candidate-export.json:7-14` and `entity-resolution.json:6,8`.
- So the label changes the J09 run ID and the ER run ID. That changes `j09RunId`, `j09ExportManifestSha256` and `erRunId`, and so the Spark hash.
- I did not check the Hadoop or ER sources to confirm that the J09 manifest `runId` and the ER `summary.json` `runId` are the `--run-id` and `--run-seg` values. I inferred it from the stage-args files.
- The default label is `bounded-<commit12>-<UTC yyyymmdd>` (`run-bounded-pipeline.sh:178`). Two runs on the same day with the same commit and no label would get the same hash.
- The execution name `pipeline-<tag>-<UTC timestamp>` (line 427) is not hashed.

3. Is `--run-label` enough end to end?
- Spark output root: `Pipeline.scala:209-210`, `<out>/run=<runSegment(runId)>`. This is distinct per run ID. `spark.json:22-24` passes `--out s3://<graph bucket>/<prefix graph>`, the same for both runs. The run subdirectory separates them.
- Exports stage: `ExportsMain` discovery (`RunDiscovery.scala:72-95`) lists `<out>/run=*`. It selects the one run whose recorded `j09Dir` and `erDir` equal `--j09` and `--er`. Those include `@RUN_SEG@`, so each run matches only its own directory. Run 1's directory stays in the candidate list but does not match run 2's inputs, so there is no "several match" refusal. It refuses only when two runs record identical inputs, and that cannot happen with distinct labels.
- Load manifest at the run root, and `export/` under the run: both are under `run=<seg>`, so they are per run. This follows from `ExportJob.scala:337-350`, which backs up the manifest at the run root and checks the run directory name equals `run=<runSegment(info.runId)>`.
- RunLedger: `TableSchemas.RunLedger` is keyed `run_id` (HASH) and `stage` (RANGE) (`modules/storage/.../Items.scala:67`). A new `run_id` means new items.
- S3 Vectors: the vector key is `<documentType>:<entityId>:<window>` (`modules/storage/.../Vectors.scala:71-73`). It has no run component, and `runId` is only a metadata field. With the same input and a deterministic Spark output, run 2's units should have identical text. The embedding queue (`EmbeddingQueue.scala:175-178`) skips a key when the text hash and model match, and rejects it as "key reused with different text" otherwise. This does not affect Spark wall time. If A6 also loads the results, the second load re-embeds nothing and may be counted as skipped. I did not verify that the entity IDs and text are run-independent.

4. Identical inputs, same run ID
- This applies only if both runs use the same label, which is not the intended A6 design. The pipeline script's own comments say Hadoop refuses an existing output path.
- The Spark side also refuses. Table writes use `SaveMode.ErrorIfExists` (`Pipeline.scala:224`; `Exports.scala:103`). The doc comment at `Pipeline.scala:205` says a run never overwrites an earlier one. Exports refuse if the backup exists (`ExportJob.scala:337`).
- Nothing short-circuits silently and nothing overwrites. The second run fails and does not measure anything. That would break A6, so distinct labels are required.

5. Conclusion
- `--run-label` is sufficient. Use a different label for each run, for example `a6-core2` and `a6-core4`. It changes `RUN_HEX`, then the Hadoop, ER and Spark run IDs, and then every output path, the exports discovery and the RunLedger key.
- No Spark code or manifest change is needed.
- Non-obvious consequence for the A6 comparison: the two runs have different run IDs, so run IDs cannot be compared across them. The outputs should still be semantically identical, because cluster size is not in the Spark hash and the config text is identical. An output-equality check can compare counts and Parquet contents. It cannot compare run-ID-bearing fields or file paths.
- Cluster size is a separate blocker. `infra/terraform/modules/emr/variables.tf:65-73` caps `core_instance_count` at 2 and says that above 2 is an expensive scale change needing human approval and a change to the guard. The script's `--run-label` does not set the cluster size (I did not see how it is set). Core counts of 2 and 4 therefore need a human-approved change to that Terraform validation and a way to set the count per run. Owner: infra-engineer, with human cost approval. Terraform in `infra/terraform/**` is outside spark-engineer's paths.
- Optional hardening, only if the human wants it: a separate run-label naming convention is documented for experiment-engineer (`experiments/**`). That is not a code change.

ASSUMPTIONS: The stage-args files in `scripts/emr/stage-args/enriched/` are representative of the profile D4 will use. I read `spark.json`, `exports.json` and some of the Hadoop stage files, and grepped the rest. Hadoop and ER write the `--run-id` and `--run-seg` values into their manifests (see item 2).
RISKS:
- The default label can collide on a same-day rerun of the same commit. Always pass explicit, distinct labels.
- Run 2's ER and Hadoop stages run in the same S3 bucket as run 1's. Both runs share the `prefix_graph/` listing. Script step 7 selects the run by manifest timestamp with a 120 s allowance (`run-bounded-pipeline.sh:462-478`). Running the two executions back to back inside that window could mis-attribute a graph prefix. I did not read the lines after 478. Sequential runs with a gap longer than 120 s avoid it.
- S3 Vectors keys are not run-scoped (see item 3).
MANUAL ACTION REQUIRED: none for this answer. For Phase 15 the human would need to approve the cluster-size change and run the pipelines (AWS writes are human-only).
BLOCKED-ON OWNER: none for this question. The core-count change would need infra-engineer plus human approval.
BLOCKED-ON EVIDENCE: `infra/terraform/modules/emr/variables.tf:65-73`
NEXT GATE: the human decides on D4 and on the core-count cap. If approved, orchestrator routes the Terraform change to infra-engineer and the labelled runs to experiment-engineer.

Graph and metric counts: not applicable (no run executed; time window and run ID not applicable).
Partitioning and shuffle: not applicable.
Output paths (by static derivation): `s3://<graph bucket>/<prefix graph>/run=sc-run-v1-<hex>/` per run. Hadoop and ER paths are `<prefix>/<job>/snapshot=<dblp snapshot>/run=sc-run-v1-<hex>/`.

---
Orchestrator notes (not part of the agent's report):
- Read-only planning answer for D4 (2026-11-25/26, before any Phase 15 work; the human asked for answers first).
- The orchestrator confirmed infra/terraform/modules/emr/variables.tf:65-73 (core_instance_count validation 1..2).
- The experiment runner makes labels `<id>-<commit12>-<UTC>` (experiment-engineer, emr-pipeline.sh:90), so two B
  manifests with distinct ids get distinct labels without extra steps.
