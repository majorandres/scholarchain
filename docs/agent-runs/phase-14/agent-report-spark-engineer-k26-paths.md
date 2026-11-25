STATUS: COMPLETE
OWNER: spark-engineer
WORK ORDER: Phase 14 read-only question after AP7 run 7. Where the run-7 graph layout comes from, whether any step turns summaries into semantic-units JSONL, which manifest path the loader takes, and which artifact is wrong.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: grep and sed over modules/spark, modules/storage, modules/rag, scripts, infra/terraform and docs/agent-runs/phase-14. No sbt, no AWS call, no file change. One first grep was blocked by the guard (K2, a false positive on the word "export" in a pattern). I did not work around it. I re-ran with a plain pattern.
TEST RESULTS: not run (read-only question)
VALIDATION RESULTS: findings below come from source reading only. I did not see the run-7 manifest contents. The statement that its load-manifest is schema 1 is inferred from the code and the file listing, and is unverified.

## 1. Where the Spark pipeline writes things

The run-7 layout is exactly what the committed `Pipeline` job produces. It does not indicate a skipped or failed export step.

- **`Main` (the job in `scripts/emr/stage-args/dblp-only/spark.json`) never writes `export/`.**
  - `spark.json` runs `--class org.scholarchain.spark.Main` with `--out s3://<graph>/<prefix>`. It has no export step.
  - `Pipeline.scala:209-210`: `runRoot(out, ctx) = out + "/run=" + runSegment(runId)`.
  - `Pipeline.scala:274-336`: `GraphOutputs.write` writes Parquet tables under that root.
    - Examples: `nodes/type=researcher`, `metrics/type=collaboration`, and `semantic-summaries` partitioned by `summaryType` (line 321).
    - It also writes Phase 6 Neptune CSVs, `run-manifest.json` (line 332) and `load-manifest.json` (line 333-335).
  - `Pipeline.scala:21` and `:54` call this "job 11 (exports)". That is the Phase 6 export, not the Phase 7 export.
  - `Pipeline.scala:212-226`: `table(...)` writes `root + "/" + name` with `SaveMode.ErrorIfExists`, so each table path is the absolute `s3://...` URI.
  - The `exports` 94.9 s and `semantic summaries` 27.4 s timings (`job10-semantic-summaries` and `job11-exports`) are these Phase 6 writes. Those stages match.
  - `all invariants hold: true` covers Main's own invariants only.
- **The Phase 6 `load-manifest.json` is schemaVersion 1.**
  - `RunContext.scala:21`: `SparkVersions.Schema = 1`.
  - `Exports.scala:111-205` (`LoadManifest.build`): it carries `runRoot` and, per store, `tables` entries with `path` set to the absolute `s3://.../run=<id>/<table>` URI. It also carries the note "Lists what each store will load. The loaders are Phase 7; nothing was loaded by this run."
  - The 20,356 bytes fit a v1 manifest of this kind.
- **`export/` and `semantic-units/*.jsonl` come only from a separate main, `ExportsMain` (job 12).**
  - `ExportJob.scala:837-860`: `ExportsMain --run <run root> [--er ...] [--rows-per-file N] [--master M] [--shuffle-partitions N] [--event-log-dir D]`.
  - `ExportJob.scala:132-152` (doc comment) and `:156` (`ExportDir = "export"`): it reads the Phase 6 Parquet and writes `export/neptune/{vertices,edges}/*.csv`, `export/evidence/coauthor/shard=*.jsonl`, `export/semantic-units/<documentType>.jsonl` (line 574) and `export/export-report.json`.
  - It copies the v1 manifest to `load-manifest.phase6.json` and writes a new schemaVersion 2 `load-manifest.json` at the run root. Its entries use `export/`-prefixed relative paths (`ExportJob.scala:574, 738`).
  - Documentation: `modules/spark/README.md:451-472`. The README names it "Job 12 (exports-only job, Phase 7 L6 and L9)".
- **No EMR stage or script invokes `ExportsMain`.**
  - Grep for `ExportsMain` over `scripts/`, `infra/` and `docs/agent-runs/phase-14` finds nothing.
  - `scripts/emr/stage-args/dblp-only/` has `spark.json` (`Main` only) and no export stage.
  - `scripts/run-bounded-pipeline.sh:17-18` lists the stages as hadoop, ER and spark only. It says the loader is not a step.
  - `modules/spark/README.md:722-745` ("EMR") shows only the `Main` spark-submit.
- **Conclusion on run 7.** A run with Main only has these properties:
  - `load-manifest.json` and `run-manifest.json` at the run root.
  - No `export/`.
  - No `load-manifest.phase6.json`.
  - No `semantic-units/`.
  - No `jsonl`.
  - `semantic-summaries/` Parquet.
- **The `semantic-summaries` part counts fit.** Community has 64 parts, path 24, researcher 64 and work 64. The partitions by `summaryType` match the 64-partition shuffle in `spark.json`. Nothing indicates a failure. The exports step was never submitted.

## 2. Is there a separate step that makes `semantic-units/*.jsonl`?

Yes. It is `ExportsMain` / `ExportJob` in `modules/spark/src/main/scala/org/scholarchain/spark/ExportJob.scala`. `SemanticUnits.build` (`SemanticUnits.scala`) builds the five document types. Its owner is spark-engineer.

- **Not in the rag or storage modules.** The rag `EmbedMain` and the storage `SemanticUnitReader` (`storage/.../SemanticUnit.scala:7, 168-177`) only read `semantic-units/<documentType>.jsonl`. Storage fails with "no .jsonl semantic unit files at ..." if none exist.
- **Nothing converts `semantic-summaries` Parquet to JSONL.** `SemanticUnits` builds its units from the Phase 6 run tables (`RunTables`), not from the summaries.
- **No step is wired into the AP7 sequence.** The gap is that none of the following includes an `ExportsMain` step:
  - `spark.json`
  - `run-bounded-pipeline.sh`
  - infra README AP7 steps (`infra/terraform/README.md`, around lines 585-620)

## 3. Manifest path for the loader, and the paths inside the manifest

- **The run-7 key the loader would need.**
  - Do not use `s3://<graph>/graph/run=<id>/load-manifest.json`. The key exists, but storage rejects it.
  - Do not use `.../export/load-manifest.json`. That key does not exist for run 7.
- **Why the root manifest fails.**
  - `LoadManifest.scala:47, 140-146`: only schemaVersion 2 is accepted. The run-7 root manifest is v1, so `plan` fails on the schema check.
  - Even if it were read, the paths are wrong for storage. The v1 paths are absolute `s3://` URIs, such as `s3://<graph>/graph/run=<id>/nodes/type=researcher`, and the formats are Parquet or Phase 6 CSV.
  - Storage requires `path` to be a clean relative path that starts with `export/` (lines 88-94). It resolves it as `UriFileSource.child(runRoot, e.path)` (line 267). It accepts only CSV and JSONL (line 87).
  - The loader has no run-7 manifest it can use until the exports step runs.
- **After `ExportsMain` runs on run 7, the manifest path is `s3://<graph>/graph/run=<run id>/export/load-manifest.json`?** No. This is a mismatch between the infra README and the code, shown below.
  - `ExportJob` writes the v2 manifest at the run root, `<run root>/load-manifest.json`, with the v1 original saved as `<run root>/load-manifest.phase6.json`.
  - Its entries are relative to the run root and start with `export/`. The corresponding keys will exist after export.
  - Storage resolves each entry against `runRoot`, which it derives from the manifest's URI directory (LoadService, `UriFileSource.child(runRoot, ...)`). I did not read the derivation in `LoadService`. Check it before relying on this. The README paths in `export/`-relative terms show the documented convention is the manifest at the run root (`modules/spark/README.md:468-469`).
  - So the loader manifest for run 7 after export is `s3://<graph>/graph/run=sc-run-v1-eab9ab34e0ad26ebb7e4437d3afe1013702754daccef11ecfd292505ebd5f9e8/load-manifest.json`, and the infra README's `.../export/load-manifest.json` does not match the code.
  - ExportJob confirms the location: `ExportJob.scala:332-345` reads and requires `root + "/" + ManifestName` (the run root) to be schema 1 before the export, and writes the v2 there.

## 4. Consistency of the docs and IAM with the code

- **Infra README AP7 step 7 (`infra/terraform/README.md:598`) is wrong on two counts.**
  - It points at `.../export/load-manifest.json`, which the code never writes. The correct location is the run root. Owner: infra-engineer.
  - It assumes `export/` exists, but nothing in AP7 creates it. The sequence has no `ExportsMain` stage. Owner: infra-engineer for the sequence, spark-engineer only if the stage is made a Main option.
- **`scripts/run-bounded-pipeline.sh:469` checks `export/load-manifest.json` and `run-manifest.json` as leaves for "this execution's run".** It happens to work through the `run-manifest.json` fallback (it `break`s on the first leaf found). Owner: infra-engineer. No change needed for run 7.
- **K1 and the orchestrator notes (`export/semantic-units/collaboration-community.jsonl`) are consistent with the code's output location after `ExportsMain`.**
  - `ExportJob.scala:574`: `export/semantic-units/<documentType>.jsonl`.
  - The community document type is `collaboration-community` (`SemanticUnits.CollaborationCommunity`). I did not read its constant. Confirm the exact string before use.
  - They are wrong only in assuming the export has happened.
- **Worker IAM `graph/run=*/export/` (`iam/variables.tf:111`, `iam/main.tf:268-285`) is consistent with the code.** The semantic units and evidence JSONL are under `export/`. It would not let the worker read the run-root `load-manifest.json`, but EmbedMain does not read that.
- **The loader task role's IAM prefix is not checked.** I did not read it. The loader must read both the run-root v2 manifest and `export/**`.

### Smallest fix options (nothing made)

1. **Run the exports step on run 7 (no code change).** Submit `ExportsMain --run s3://<graph>/graph/run=<id>` as an EMR Spark step.
   - Main class: `org.scholarchain.spark.ExportsMain`. Jar: the same `scholarchain-spark` jar.
   - It needs the same `SCHOLARCHAIN_*` environment as `spark.json`. It also needs `--er s3://<curated>/<resolved>/er-resolve/snapshot=<dblp>/run=<seg>` unless the run manifest already records the ER output (the `--er` override is optional).
   - `--shuffle-partitions 64` is advisable.
   - This is an EMR step submission, i.e. an AWS write. Per law 7 it needs the human. The cluster must be up. Run 7's cluster is presumably terminated, so the step needs a new or running cluster.
   - Owner: infra-engineer prepares `scripts/emr/stage-args/dblp-only/exports.json` and wires the stage into `run-bounded-pipeline.sh`. The human submits.
2. **Correct the manifest path in `infra/terraform/README.md:598`.** Drop `/export/`: `.../run=${GRAPH_RUN}/load-manifest.json`. Owner: infra-engineer. This matches the code and `modules/spark/README.md:468-469`.
3. **Add an exports stage to the AP7 sequence documentation.** It goes after the Spark step and before step 7, so the loader and embedding steps have `export/`. Owner: infra-engineer, with spark-engineer reviewing the arguments.
4. **Alternative to a separate stage (spark-engineer, code change):** make `Main` optionally call `ExportJob.run` after `GraphOutputs.write`, behind a flag such as `--with-exports`. This would change `Pipeline.scala` and `Main`, and needs tests. Option 1 needs no code, so it is the smaller fix. Option 4 is only worth it to avoid a second cluster step, and it adds a flag and is a behavior change.
5. **No fix is needed in storage-engineer or rag-engineer code.** Storage rejects v1 by design (`LoadManifest.scala:47`, "only version 2 is accepted", with `neptune/` String[] legacy not loadable). rag reads `semantic-units` as documented.

ASSUMPTIONS: The run-7 root `load-manifest.json` is the Phase 6 schema-1 manifest, based on the code path of the `Main` job and the byte size. I did not read it. I did not check where `LoadService` derives `runRoot` from the manifest URI.
RISKS: The run-7 cluster is probably terminated, so exporting needs a new cluster (cost, human gate). `ExportJob.run` refuses if `export/` or `load-manifest.phase6.json` already exists, so a half-completed export needs the human to clean it up. A failed attempt may leave partial files. It also rewrites `load-manifest.json` in place after the backup, and S3 has no atomic rename. I did not check whether the job handles that on S3 beyond the SHA-256 check in the README.
MANUAL ACTION REQUIRED: The human decides between options 1 and 4, and submits the EMR exports step (AWS write) if option 1. infra-engineer fixes the README path.
BLOCKED-ON OWNER: human for the EMR step submission. infra-engineer for the README path and the stage args and script wiring.
BLOCKED-ON EVIDENCE: no `ExportsMain` match in `scripts/` or `infra/`. `scripts/emr/stage-args/dblp-only/spark.json` runs `org.scholarchain.spark.Main` only. `infra/terraform/README.md:598` uses the `export/load-manifest.json` path.
NEXT GATE: the human decides on the exports step. Then re-list `graph/run=<id>/` read-only to confirm `export/`, `load-manifest.phase6.json` and a new schemaVersion 2 `load-manifest.json`. Then run the loader `plan` on the run-root manifest.

Graph and metric counts (time window and run ID): none read. The only counts are the facts you gave, for run ID `sc-run-v1-eab9ab34e0ad26ebb7e4437d3afe1013702754daccef11ecfd292505ebd5f9e8`. Time windows come from the manifest and were not read.

Partitioning and shuffle: Spark stage `--shuffle-partitions 64` (`spark.json`). The `semantic-summaries` part counts (64, 24, 64, 64) are consistent with that. The paths summary has 24 parts, so it came from a smaller table.

Output paths (from the code): `<graph>/<prefix>/run=<id>/{run-manifest.json, load-manifest.json (v1), nodes/, edges/, metrics/, semantic-summaries/summaryType=*/, ...}` from `Main`. `ExportsMain` adds `export/{neptune,evidence/coauthor,semantic-units}/`, `export/export-report.json`, `load-manifest.phase6.json` and a v2 `load-manifest.json` (run root).

---
Orchestrator notes (not part of the agent's report):
- The phase-14 work order says a defect found in Terraform, scripts or source "stops the phase for the human".
  The missing `ExportsMain` stage in the AP7 sequence is such a defect (scripts and Terraform, infra-engineer), and
  so is the README:598 manifest path. Presented to the human as K26; nothing routed for a change yet.
- Unchecked points carried into the decision: `LoadService`'s derivation of `runRoot` from the manifest URI, and
  the loader task role's S3 prefix (it must read the run-root manifest and `export/**`).
