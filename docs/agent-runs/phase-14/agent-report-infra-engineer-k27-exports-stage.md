STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 14, decision K27 step 2. Write the `exports` EMR stage: stage-arg files for both profiles, the workflow stage, the run-bounded-pipeline.sh fixes, and the README fixes.

FILES CREATED:
- /home/majorandres/scholarchain/scripts/emr/stage-args/dblp-only/exports.json
- /home/majorandres/scholarchain/scripts/emr/stage-args/enriched/exports.json

FILES MODIFIED:
- /home/majorandres/scholarchain/infra/terraform/modules/workflow/variables.tf. Added the stage `{ state = "ExportsStage", step = "exports", args_key = "exportsArgs", timeout_seconds = 1800 }` after SparkStage. Updated the description text.
- /home/majorandres/scholarchain/infra/terraform/modules/workflow/main.tf. Header comment only ("then exports"). No logic change.
- /home/majorandres/scholarchain/scripts/run-bounded-pipeline.sh
- /home/majorandres/scholarchain/infra/terraform/README.md

COMMANDS RUN:
- Read, Edit and Write for all changes.
- `bash -n scripts/run-bounded-pipeline.sh`
- `shellcheck scripts/run-bounded-pipeline.sh`
- `diff` of each exports.json against its spark.json, and `jq -e type` on each exports.json
- `terraform fmt -check -recursive` in infra/terraform
- `git status --short` and `git diff --stat`
- No terraform init, validate, plan or apply (validate needs init and a backend, so I skipped it). No AWS call. No commit.
- One guard block: a compound `grep -rn ... | grep -v "stage-args/.*json"` was blocked by K1 (the `.*json` pattern could match `.credentials.json`). I did not retry it or work around it. I searched again with a plain `grep -rniE` over the .md, .sh and .tf files instead, which was allowed. That also means JSON files were not searched by that second grep.

TEST RESULTS: none. The sbt tests are not in my fence.

VALIDATION RESULTS (observed):
- `bash -n` printed BASHN_OK.
- shellcheck's only finding is `SC1091 (info): Not following: scripts/lib/common.sh` at line 80. That `source` line was not changed by me.
- `terraform fmt -check -recursive` returned exit 0 with no files listed.
- `jq -e type` returns "array" for both exports.json files.
- exports.json vs spark.json, dblp-only (`diff spark.json exports.json`):
  - Line 4: `--class org.scholarchain.spark.Main` becomes `org.scholarchain.spark.ExportsMain`.
  - `--out` moved to directly after `@JAR_SPARK@`, so it is now before `--j09` and `--er`. The string is the same.
  - `--commit-sha @COMMIT@` removed.
  - `--j09`, `--er` and `--shuffle-partitions 64` are unchanged. The conf block and `@JAR_SPARK@` are identical.
- exports.json vs spark.json, enriched:
  - Line 4: the same class change.
  - `--out` moved to before `--j09` and `--er`, with the same strings.
  - `--commit-sha` removed.
  - No `--shuffle-partitions`, as in its spark.json. The conf block is identical.
- `--out`, `--j09` and `--er` are byte-identical to each profile's spark.json. Only their order changed. `--run` is not passed.
- git diff --stat for my paths:
  - infra/terraform/README.md: 31 changed lines
  - infra/terraform/modules/workflow/main.tf: 2
  - infra/terraform/modules/workflow/variables.tf: 8
  - scripts/run-bounded-pipeline.sh: 34
  - Total: 54 insertions, 21 deletions across 4 tracked files. The two exports.json files are untracked and new.

Item-by-item answers:
- Item 2, state chaining. main.tf line 42 sets `Next = i < last_index ? var.stages[i+1].state : "PipelineSucceeded"`, so it follows list order. SparkStage.Next becomes ExportsStage and ExportsStage.Next becomes PipelineSucceeded, with no logic change in main.tf. The timeout comes from `coalesce(s.timeout_seconds, ...)`, which gives 1800.
- Item 3, how the script learns the stages:
  - It reads the Terraform output `pipeline_stages` (script lines 226-255). There is no hardcoded list.
  - Stage-file and step matching, arg filling and the loop over steps (lines 245-256 and 417) pick up `exports` from the state machine and the profile directory. I made no change there.
  - `check.sh` gate 4 compares against the variable's default, per the README. I did not read check.sh, so that is unverified.
- Item 3, other script edits:
  - The leaf check is now `run-manifest.json`, then `load-manifest.json` at the run root.
  - New read-only head-object on `<run root>/load-manifest.phase6.json` for each run found. When it is missing, the script prints a WARNING and does not fail.
  - The pipeline record gains `runIdsWithoutPhase6Manifest` (a list). Its `nextStep` now mentions `export/export-report.json`, `notExported`, `export.mentions.*`, and the manifest at the run root.
  - NEXT-STEP text has a new step 0 to check the export report and the WARNING. The manifest paths in steps 1 and 2 are the run-root `load-manifest.json`.
  - The header comment now names the exports stage.
  - The script has no "eleven" or stage-count wording, so nothing to change there.
- Item 4, README edits:
  - "eleven" became "twelve", at the old lines 401 and 577. There were no other occurrences.
  - The timeout text adds exports at 1800 s, says the stage limits sum to about 11700 s, and says run 8 uses `--timeout-seconds 12600`.
  - A new paragraph describes the exports stage: the run-root manifest, `load-manifest.phase6.json`, no IAM change, a partial `export/` on failure, and recovery with a new `--run-label` (no retry on the same graph run).
  - The AP7 step 5 command now passes `--timeout-seconds 12600 --stop-on-timeout`, with the after-run check of `export/export-report.json` (`notExported`, `export.mentions.*`) and of `runIdsWithoutPhase6Manifest`.
  - The manifest path at the old line 598 is now `.../run=${GRAPH_RUN}/load-manifest.json`.
  - I made the step 5 command change on my own judgment, because its comment said "waits at most 2 hours", which contradicts 12600. Review it.
- Item 5, other assumptions:
  - The grep over scripts/ and infra/terraform/ (*.md, *.sh, *.tf) found no other `export/load-manifest.json` or eleven-stage text.
  - I did not search scripts/smoke-test.sh, the experiments runners or other files outside my fence. The orchestrator should check those for `export/load-manifest.json` assumptions.

ASSUMPTIONS:
- The Terraform state is the one after plan 9. Plan 10 (analytics off, runtime on) has not been applied, as the orchestrator stated.
- The same flags apply as for plans 5 to 9 (`--analytics on --runtime off`).
- The README now states that the `exports` stage finds the Spark run itself by `--out`, `--j09` and `--er`. I took that from spark-engineer's report.

RISKS:
- The 1800 s exports timeout is a judgment. No ExportsMain time has been measured.
- Stage limits sum to about 11700 s. Run 8 needs `--timeout-seconds 12600`, which is not the script's default of 7200.
- Two executions with identical `--out`, `--j09` and `--er` would make ExportsMain refuse with several matches.
- A failed exports stage leaves a partial `export/` on that graph run. Recovery is a new `--run-label`, which is a full rerun.
- `terraform validate` was not run, because it needs init and a backend. Only `fmt -check` was observed.
- The new head-object adds one read-only S3 call per found graph run. It needs `s3:GetObject` on the graph bucket for the human's admin profile, which already has it.

MANUAL ACTION REQUIRED: after code-reviewer review, the human commits and runs package.sh. Then the human runs `scripts/plan.sh --analytics on --runtime off ...` for plan 11 and reviews it. The human applies the signed plan with the admin profile in a separate terminal. Then run 8 with `--timeout-seconds 12600`.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none (the one guard block is described under COMMANDS RUN)
NEXT GATE: code-reviewer (state machine, scripts and README; no IAM, KMS, security group or bucket policy change was made). Then human commit, package, plan 11 and approval.

Plan summary: plan not run (no terraform init or plan allowed in this task). Expected plan 11 counts, from the plan-9 state and from source only: 2 to add, 1 to change, 1 to destroy.
- Add 2: a new `module.emr[0].aws_emr_cluster.this` and the re-created `module.emr[0].aws_emr_managed_scaling_policy.this`.
- Destroy 1: the old managed scaling policy. It is a replacement, the same pattern as plan 9.
- Change 1: `module.workflow.aws_sfn_state_machine.pipeline`, in place. The definition gains the `ExportsStage` state, and `SparkStage.Next` changes from `PipelineSucceeded` to `ExportsStage`.
- Stateful replacements: none. IAM changes: none. High-cost resource: the EMR cluster, about $0.72 per hour at 3 m5.xlarge nodes (the design report's figure).
- Checksum: none.
- If the state differs from the plan-9 state, for example if plan 10 was applied, the counts differ. Any unexplained destroy blocks the plan.

Environment variables (names only): none new. The exports.json files carry the same SCHOLARCHAIN_* names as spark.json: SCHOLARCHAIN_AWS_REGION, SCHOLARCHAIN_BUCKET_RAW, SCHOLARCHAIN_BUCKET_CURATED, SCHOLARCHAIN_BUCKET_GRAPH, SCHOLARCHAIN_BUCKET_RAG, SCHOLARCHAIN_BUCKET_ARTIFACTS, SCHOLARCHAIN_BUCKET_LOGS, SCHOLARCHAIN_BUCKET_REPORTS, SCHOLARCHAIN_VECTOR_BUCKET, SCHOLARCHAIN_TABLE_PREFIX, SCHOLARCHAIN_NEPTUNE_ENDPOINT, SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN, SCHOLARCHAIN_ANTHROPIC_SECRET_ID, SCHOLARCHAIN_VOYAGE_SECRET_ID, SCHOLARCHAIN_SPARK_CHECKPOINT_DIR.

Human approval points: review of plan 11 (counts, checksum, no IAM change); apply with the admin profile in a separate terminal; the run 8 command with `--timeout-seconds 12600`; the export-report check (`notExported`, `export.mentions.*`) before the loader.

---
Orchestrator notes (not part of the agent's report):
- The orchestrator checked `git status --short`: ten paths, which are this agent's six plus spark-engineer's four.
  There is nothing else.
- check.sh gate 4, which the agent left unverified, was read by the orchestrator at `scripts/check.sh:146-160`.
  It takes the step names from `variables.tf` with sed and requires one JSON array per step in each profile.
  The new `step = "exports"` and both `exports.json` files satisfy it.
- A read-only grep by the orchestrator over `scripts/`, `experiments/` and `tests/`, and the storage and rag main
  sources, found no other `export/load-manifest.json` assumption. The only hits were the storage code's own
  `load-manifest.json` constants and `embedding-load-manifest.json` lines in old test logs.
- The agent's K1 block is the documented `.*` false-block class. It searched again with a plain grep, which is
  the documented workaround class.
- The agent changed the README's AP7 step 5 command on its own judgment (it now uses `--timeout-seconds 12600`).
  That matches the human's run-8 order. code-reviewer is asked to check it.
