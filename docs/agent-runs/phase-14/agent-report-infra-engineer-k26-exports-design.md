STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 14, decision K26 step 1. Read-only design answers for an `exports` stage after `spark`: how it gets `--run`, timeout, stage-arg files per profile, the expected plan 11 diff, the IAM read check, and the run-bounded-pipeline.sh:469 check.

FILES CREATED: none
FILES MODIFIED: none

COMMANDS RUN (observed, all read-only):
- ls, grep, sed, diff, cat and the Read tool on: scripts/run-bounded-pipeline.sh; scripts/emr/{fetch-and-run,hadoop-job,er-resolve}.sh; scripts/emr/stage-args/{dblp-only,enriched}/*; infra/terraform/modules/workflow/{main,variables}.tf; infra/terraform/modules/iam/{main,variables}.tf; infra/terraform/README.md; modules/spark Pipeline.scala and ExportJob.scala; modules/storage LoadService.scala, LoadMain.scala and fake/FileSource.scala; modules/rag EmbedMain.scala; docs/agent-runs/phase-14/{decisions,human-approvals,cost-log}.md and the plan-10 analysis report.
- No terraform command, no AWS call, no file write. The guard blocked nothing.

TEST RESULTS: not applicable.
VALIDATION RESULTS: nothing validated or planned. Everything below is read from source and records, and none of it is a plan result.

ASSUMPTIONS:
- The current Terraform state is unknown to me, and I ran no terraform command. The records show plan 9 applied (analytics on, cluster created) and the cluster terminated by hand at 17:21Z. They do not show plan 10 (analytics off, runtime on) applied. I assume it is not, so item 4 assumes the state after plan 9.
- spark-engineer's parallel answers (ExportsMain `--er`, shuffle partitions, runtime, rerun behaviour) override my guesses on those points.

---------------------------------------------------------------------
## 1. How the exports stage gets the `--run` root

### What exists today
- All placeholders are filled once, in memory, before the execution starts (scripts/run-bounded-pipeline.sh:335-359 builds `subst`, :369-371 `fill`). There are no run-time placeholders. The full list is in the header, lines 29-38.
- `@RUN_SEG@` is NOT the graph run. It is `sc-run-v1-<sha256>` of the commit, run label, slice, manifest values and the stage-arg file hashes (run-bounded-pipeline.sh:326-332). It names the Hadoop and ER outputs (the `run=@RUN_SEG@` in the j09 and er paths of spark.json). The Spark graph run ID comes from `Pipeline.execute`: `Inputs.identity`, then `RunContext.create`, then `deriveRunId(identity, cfg, params)` (Pipeline.scala:187-194, RunContext.scala:174). The shell cannot compute it.
- The execution input holds one args array per stage (`$.<args_key>`, run-bounded-pipeline.sh:383-393). The state machine passes it as `"Args.$" = "$.${s.args_key}"` (workflow/main.tf:31). The addStep.sync result goes to `$.<args_key>Result` (main.tf:35), and nothing reads it. The EMR step result holds a step ID, not output. So no state can pass a value to the next: Step Functions has no way to learn the run ID, and nothing in the current design would carry it.
- There is no existing mechanism for the graph run, only for the ER run segment, which is known up front (`@RUN_SEG@`).
- After the execution, the script finds the run by listing `graph/run=*/` and checking the LastModified of one leaf against `started` minus 120 s (run-bounded-pipeline.sh:463-482). That is after the fact, so the stage cannot use it.
- The graph run's `run-manifest.json` records `inputs.j09Dir` and `inputs.erDir`, the full S3 paths that include `run=<RUN_SEG>` (Pipeline.scala:471-481). So a run can be matched exactly to this pipeline run by those two strings, with no timestamps.

### Feasible mechanisms, smallest first

**Option A (smallest, a spark-engineer change): ExportsMain finds the run itself.**
- ExportsMain would take `--out s3://@BUCKET_GRAPH@/@PREFIX_GRAPH@`, `--j09 <same as spark.json>` and `--er <same as spark.json>` (option names are spark-engineer's choice). It would list `<out>/run=*/run-manifest.json` and choose the run whose `inputs.j09Dir` and `inputs.erDir` equal the two arguments. It would refuse on zero or on more than one match.
- Infra files touched: only the two new `exports.json` files, `workflow/variables.tf`, README text, and the small run-bounded-pipeline.sh edits in item 6. There is no new wrapper and no script mechanism.
- Failure modes:
  - Two runs under one prefix: earlier runs (4, 6, 7) have other `run=<RUN_SEG>` values, so they do not match. Two matches are possible only if the same inputs ran under different Spark parameters, and ExportsMain must refuse then.
  - A stale run: excluded by the exact path match, which is stronger than the timestamp test.
  - A rerun of the exports stage: ExportJob refuses when `load-manifest.phase6.json` already exists (ExportJob.scala:336). So a second exports run on the same graph run fails, which is right (no overwrite). The recovery is a new `--run-label`. What a half-finished first attempt leaves behind is for spark-engineer to say (the backup copy is made late, ExportJob.scala:644-681).
- Variant: spark-engineer could instead add an opt-in `--exports` flag to `Main`, which calls `ExportJob.run` on its own run root. That needs no discovery and no new stage. It would conflict with the human's chosen "stage" design, so I list it only for completeness.

**Option B (infra-only, larger): a wrapper step that resolves the run, then spark-submits ExportsMain.**
- A new `scripts/emr/exports-run.sh`, referenced as `@WRAPPER:exports-run.sh@`. The wrapper:
  1. lists `graph/run=*/run-manifest.json` on the node;
  2. matches `inputs.erDir` and `inputs.j09Dir` against `--er` and `--j09` arguments that exports.json passes (the same strings as spark.json, so they are known);
  3. refuses on zero or several matches;
  4. runs the `spark-submit ... ExportsMain <jar> --run <resolved>` that follows `--` in its arguments.
- Files touched: the new wrapper; run-bounded-pipeline.sh (the wrapper upload loop at :289, the two wrapper maps at :365-366, the pipeline-record fields at :494-495 and :503-504); exports.json for each profile; variables.tf; README. The wrapper adds a hashed artifact and a dependency on `aws s3api` on the node (the instance profile already reads `graph/*`, iam/main.tf:486).
- Failure modes are the same as A. In addition the wrapper has to be right in bash, and it is one more thing to review.

**Option C (rejected): "newest run=" by listing.** It can pick the wrong run when two executions overlap or when a stale run is newer than the match. Do not use it.

**Option D (rejected): a placeholder or Step Functions passing.** The run ID does not exist when the execution input is built, and the state machine cannot read a step's output (see above).

Recommendation: Option A. It is the smallest, exact, and keeps the stage file identical in shape to spark.json. It needs a spark-engineer change, which the orchestrator must route before the infra files are written. If the human will not wait for that, Option B is the infra-only fallback.

### Does it need `--er`, and `--shuffle-partitions 64`?
spark-engineer answers these. My reading: the run manifest already records `erDir`, so `--er` (ExportJob override, ExportJob.scala:826-828) is not needed for the run itself. Under Option A it would be passed only as a matching key. For `--shuffle-partitions`, ExportsMain accepts it (ExportJob.scala:837-841). dblp-only spark.json passes 64 and enriched passes none (see item 3), so exports.json would mirror each profile unless spark-engineer says otherwise.

---------------------------------------------------------------------
## 2. Timeout

- Today: `step_timeout_seconds` defaults to 3600 (variables.tf:16-19). A stage's `timeout_seconds` wins: `coalesce(s.timeout_seconds, var.step_timeout_seconds)` (main.tf:36). The spark stage sets 9000 (variables.tf:51). An exports stage with no `timeout_seconds` gets 3600.
- Recommended: `timeout_seconds = 1800`, explicit. Basis: ExportsMain starts a new YARN application (a few minutes of startup) and re-reads the run's Parquet. The in-Main exports took 95 s (your figure), and the whole Spark step took 20 m 10 s. I have no measured ExportsMain time, so spark-engineer's estimate overrides this number. If it is under about 10 minutes, 1800 s is generous, and it is half the default, so a hung stage is stopped sooner. I advise against inheriting 3600.
- Does the 10800 s wait cover everything? Expected run: Hadoop plus ER about 900 s, Spark about 1210 s (run 7), exports about 300 to 600 s (unmeasured), total roughly 2400 to 2700 s, which 10800 covers about four times over. Worst case by stage caps: 900 + 9000 + 1800 = 11700 s, which is above 10800. That only matters if the Spark step takes close to its cap. With `--stop-on-timeout`, the script then stops the execution at 10800 s, and the exports stage would never have run. If the human wants the cap fully covered, pass `--timeout-seconds 12600` at run time (no file change; the script's default is 7200, run-bounded-pipeline.sh:94, and README:425 already says the human uses 10800). That is more waiting, not more spend, in the normal case. The cluster's cost exposure at the worst case is about 3.5 h at $0.72 to $0.96 per hour.
- The Step Functions state machine has no overall timeout, only the per-stage ones.

---------------------------------------------------------------------
## 3. Profiles and exports.json

- Stage-arg directories: exactly two, `scripts/emr/stage-args/dblp-only/` and `scripts/emr/stage-args/enriched/`, each with the 11 step files plus `profile.json`. The script refuses a run when a step of the state machine has no file in the profile directory, or a file has no matching step (run-bounded-pipeline.sh:245-256). So both profiles need `exports.json` in the same change as the variables.tf stage.
- The two spark.json files differ in one respect only: dblp-only has `"--shuffle-partitions", "64"` and enriched has none (diff of the two files).

exports.json for dblp-only, shown only (Option A; the three marked names are tentative, spark-engineer decides them; `--commit-sha` is dropped because ExportsMain has no use for it, although `Main.parse` would accept any `--key value`):

```
[
  "spark-submit",
  "--deploy-mode", "cluster",
  "--class", "org.scholarchain.spark.ExportsMain",
  "--conf", "spark.yarn.appMasterEnv.SCHOLARCHAIN_AWS_REGION=@REGION@",
  "--conf", "spark.yarn.appMasterEnv.SCHOLARCHAIN_BUCKET_RAW=@BUCKET_RAW@",
  "--conf", "spark.yarn.appMasterEnv.SCHOLARCHAIN_BUCKET_CURATED=@BUCKET_CURATED@",
  "--conf", "spark.yarn.appMasterEnv.SCHOLARCHAIN_BUCKET_GRAPH=@BUCKET_GRAPH@",
  "--conf", "spark.yarn.appMasterEnv.SCHOLARCHAIN_BUCKET_RAG=@BUCKET_RAG@",
  "--conf", "spark.yarn.appMasterEnv.SCHOLARCHAIN_BUCKET_ARTIFACTS=@BUCKET_ARTIFACTS@",
  "--conf", "spark.yarn.appMasterEnv.SCHOLARCHAIN_BUCKET_LOGS=@BUCKET_LOGS@",
  "--conf", "spark.yarn.appMasterEnv.SCHOLARCHAIN_BUCKET_REPORTS=@BUCKET_REPORTS@",
  "--conf", "spark.yarn.appMasterEnv.SCHOLARCHAIN_VECTOR_BUCKET=@VECTOR_BUCKET@",
  "--conf", "spark.yarn.appMasterEnv.SCHOLARCHAIN_TABLE_PREFIX=@TABLE_PREFIX@",
  "--conf", "spark.yarn.appMasterEnv.SCHOLARCHAIN_NEPTUNE_ENDPOINT=not-used-by-the-spark-stage.invalid",
  "--conf", "spark.yarn.appMasterEnv.SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN=not-used-by-the-spark-stage",
  "--conf", "spark.yarn.appMasterEnv.SCHOLARCHAIN_ANTHROPIC_SECRET_ID=not-used-by-the-spark-stage",
  "--conf", "spark.yarn.appMasterEnv.SCHOLARCHAIN_VOYAGE_SECRET_ID=not-used-by-the-spark-stage",
  "--conf", "spark.yarn.appMasterEnv.SCHOLARCHAIN_SPARK_CHECKPOINT_DIR=hdfs:///user/hadoop/scholarchain-checkpoints",
  "@JAR_SPARK@",
  "--out", "s3://@BUCKET_GRAPH@/@PREFIX_GRAPH@",
  "--j09", "s3://@BUCKET_CURATED@/@PREFIX_HADOOP@/j09-graph-candidate-export/snapshot=@SNAPSHOT_DBLP@/run=@RUN_SEG@",
  "--er", "s3://@BUCKET_CURATED@/@PREFIX_RESOLVED@/er-resolve/snapshot=@SNAPSHOT_DBLP@/run=@RUN_SEG@",
  "--shuffle-partitions", "64"
]
```
The enriched file is the same without the last line pair. Note: the script's output-prefix report reads `--out` (run-bounded-pipeline.sh:413), so the exports stage would show its output prefix in the record. The checkpoint conf is probably not needed by ExportsMain, but the K18 and K21 lessons say keep the environment identical to spark.json. Under Option B the first element becomes `@WRAPPER:exports-run.sh@`, followed by wrapper options, `--`, and the spark-submit line.

---------------------------------------------------------------------
## 4. Expected plan 11 diff

The change in code: one new object in `var.stages` (variables.tf default list after line 51) with `{ state = "ExportsStage", step = "exports", args_key = "exportsArgs", timeout_seconds = 1800 }`. The root `pipeline_stages` output (envs/course/outputs.tf:29-31) is derived from the module, and envs/course/main.tf passes no `stages` override (grep found none), so the default applies.

- Assuming the state after plan 9's apply (analytics on, runtime off, cluster terminated, plan 10 not applied) and the same flags as plans 5 to 9 (`--analytics on --runtime off`): the expected pattern is the same as plan 9, which was "2 to add, 1 to change, 1 to destroy" (human-approvals.md, row 10):
  - add: `module.emr[0].aws_emr_cluster.this` (new cluster, the TERMINATED one drops out of state on refresh);
  - replace (1 add + 1 destroy): `module.emr[0].aws_emr_managed_scaling_policy.this` (the K13 pattern);
  - in place (1 change): `module.workflow.aws_sfn_state_machine.pipeline`, the definition gains the `ExportsStage` state and `SparkStage.Next` changes from `PipelineSucceeded` to `ExportsStage`.
  - So `Plan: 2 to add, 1 to change, 1 to destroy.` IAM changes: none. Stateful replacements: none. High-cost resource: the EMR cluster (about $0.72 per hour for 3 m5.xlarge nodes, managed scaling to 1 plus 4).
- If plan 10 is applied first (analytics off, runtime on), plan 11 would be an analytics-on plan against a different state and the counts would differ (Neptune and ECS present or not, scaling policy and security configuration gone). I cannot know that without a plan, so I give no number for it. `scripts/plan.sh` prints the counts to the human.
- Other places that will change with it (not resource changes): `image_tag` is passed to plan.sh as the commit tag, but with runtime off no task definition uses it, which matches plans 8 and 9.
- Any unexplained destroy beyond the one scaling-policy replacement, or any stateful replacement, would block the plan.

---------------------------------------------------------------------
## 5. IAM read on the export paths

- Loader task role: `ReadBatchOutputs` allows `s3:GetObject` on `<graph bucket>/*` (infra/terraform/modules/iam/main.tf:333-338) and `ListBucket` on the graph bucket with no prefix condition (iam/main.tf:340-344). That covers `graph/run=*/load-manifest.json` at the run root and everything under `graph/run=*/export/**`. No IAM change is needed.
- Embedding worker role: `ReadEmbeddingInputsAndChunkFiles` allows `GetObject` on `graph/run=*/export/*` and `graph/run=*/embedding/*` (iam/main.tf:282-288, prefix defaults at iam/variables.tf:110-111). `ListEmbeddingInputs` allows `ListBucket` on the graph bucket with `s3:prefix` limited to those two prefixes (iam/main.tf:290-301). The worker reads `--units` (rag EmbedMain.scala:334), and the units are under `export/semantic-units/`, so they are covered. The worker does NOT have read on `graph/run=*/load-manifest.json` at the run root. EmbedMain takes only `--units`, so it does not read it, and no change is needed.
- EMR EC2 role (writes the exports): `PutObject` and `DeleteObject` on `graph/*` (iam/main.tf:486-509). No change.
- `LoadService` derives the run root from the manifest URI: `readManifest` returns `UriFileSource.parent(uri)` (LoadService.scala:119-125), and `parent` is the URI up to and including the last `/` (storage fake/FileSource.scala:114-118). File paths in the manifest are resolved with `UriFileSource.child(runRoot, e.path)` (LoadManifest.scala:267). So the manifest must sit at the run root, and its entries are relative to the run root (`export/...`). ExportJob writes the schema-2 manifest at `root + "/load-manifest.json"` (ExportJob.scala:158 and :673) and the backup beside it (:157).
- README fix: infra/terraform/README.md:598 should read `MANIFEST="s3://${GRAPH}/graph/run=${GRAPH_RUN}/load-manifest.json"`. The same wrong path is in the NEXT-STEP text of run-bounded-pipeline.sh:521 and :523. Also the "eleven EMR steps" text (README:401, :577; script header line 18 area) becomes twelve, README:424-425 gets the exports timeout, and the variables.tf description at :22-33 ("then entity resolution, then Spark" and "There is no load stage") needs the new stage mentioned.

---------------------------------------------------------------------
## 6. run-bounded-pipeline.sh:469

The loop checks the leaves `run-manifest.json` and `export/load-manifest.json` in that order and stops at the first one that exists (:469-479). Today it is satisfied by `run-manifest.json`, which Main writes at the run root, so it works for finding the run. The second leaf was wrong from the start: that path does not exist (the manifest is at the run root), so it never matched. With the new stage:
- The leaf should be the run-root `load-manifest.json`, not `export/load-manifest.json`. Recommended change: `for leaf in "run-manifest.json" "load-manifest.json"`.
- The check should also show that exports ran. The cheapest evidence is `load-manifest.phase6.json`, which ExportJob writes only after the export (ExportJob.scala:157, :670). Recommend a head-object on `<run root>/load-manifest.phase6.json`, and a WARNING when it is missing, since a run that has only Main's schema-1 manifest cannot be loaded. That is an optional hardening; the leaf change is the minimum.
- Both Main's write and the exports' rewrite of `load-manifest.json` come after `started`, so the 120 s cutoff test still holds.
- The pipeline-record's `nextStep`, the NEXT-STEP text (:516-526), the "eleven" counts, and the header comment (:12-18, "then spark ... The loader is NOT a step") also need the exports stage added.

---------------------------------------------------------------------
## Recommended design (short)
1. Route to spark-engineer first: ExportsMain gets `--out` plus `--j09` and `--er` (or similar) and picks the single `run=*` whose `run-manifest.json` has matching `inputs.j09Dir` and `inputs.erDir`, refusing on zero or several matches. Keep `--run` as the explicit override. Add a test.
2. Then infra-engineer writes: `exports.json` for dblp-only (with `--shuffle-partitions 64`) and enriched; the `ExportsStage` entry in workflow/variables.tf (`timeout_seconds = 1800`, plus its comment); README:598 and the other README edits; the run-bounded-pipeline.sh leaf, NEXT-STEP and header edits. No IAM and no Terraform resource change beyond the state machine definition.
3. Expected plan 11, assuming the plan-9 state: 2 to add, 1 to change, 1 to destroy (cluster create, scaling-policy replacement, state machine in place), no IAM, no stateful replacement.
4. Run 8 with `--timeout-seconds 10800` covers the expected total about four times over. Pass 12600 if the stage caps must be covered in full.

RISKS:
- The plan 11 counts depend on a state I could not read. If plan 10 was applied, the diff differs.
- Option A needs a spark-engineer change that is not yet written or tested, so the stage cannot run until it lands.
- A rerun of the exports stage on the same graph run is refused by ExportJob (backup exists), so a failed execution needs a new `--run-label`.
- The 1800 s timeout is a judgment; ExportsMain has no measured time yet.
- The worst-case stage caps (11700 s) exceed the 10800 s wait.

MANUAL ACTION REQUIRED: none yet. After the files are written and reviewed, the human runs the plan (`scripts/plan.sh`) and applies the signed plan, as for plans 5 to 9.
BLOCKED-ON OWNER: spark-engineer (for Option A only; Option B needs no other owner). The orchestrator decides.
BLOCKED-ON EVIDENCE: the run ID is derived inside `Pipeline.execute` (modules/spark/src/main/scala/org/scholarchain/spark/Pipeline.scala:187-194) and ExportsMain has no discovery option (ExportJob.scala:837-860), which sits under modules/spark/** (spark-engineer).
NEXT GATE: the human's decision between Option A and Option B, then the infra-engineer write order, then code-reviewer (state machine and README only; no IAM, KMS, security-group or bucket-policy change), then the human's commit, `package.sh`, plan 11 and its approval.

Plan summary: plan not run (this was a read-only design question; no terraform command was allowed). Expected, from source only: 2 add, 1 change, 1 destroy; stateful replacements none; IAM changes none; high-cost resource the EMR cluster; checksum none.
Environment variables (names only): none new. The existing ones are SCHOLARCHAIN_STATE_BUCKET, SCHOLARCHAIN_RECORDS_DIR, SCHOLARCHAIN_TF_TIMEOUT_SECONDS, AWS_REGION, AWS_PROFILE, TF_VAR_budget_email. exports.json would carry the same SCHOLARCHAIN_* names as spark.json.
Human approval points: the choice of Option A or B; the plan 11 checksum and counts; apply with the admin profile in a separate terminal; the run 8 command and its `--timeout-seconds`; the loader and embedding commands afterwards.

---
Orchestrator notes (not part of the agent's report):
- The agent assumed plan 10 was not applied. That is correct: plan 10 was held at K26 and has not been run.
- This report and spark-engineer's (`agent-report-spark-engineer-k26-exports-args.md`) agree on `--er` (optional for
  the export itself), `--shuffle-partitions 64` (dblp-only only, mirroring spark.json), and a timeout of about
  30 minutes (spark-engineer estimates 5 to 15 min).
- The two reports differ on what a retry needs:
  - infra-engineer says "a new `--run-label`";
  - spark-engineer adds that a failed half-run leaves `export/` on that graph run, which blocks any retry on the
    same graph run.
  A new run label gives a new `RUN_SEG`, so new Hadoop and ER outputs and a new graph run root; the old partial
  `export/` stays as an orphan. Both are consistent, and the cost of a retry is a full rerun.
- Option A versus B, which K26 option 1 did not decide: presented to the human.
