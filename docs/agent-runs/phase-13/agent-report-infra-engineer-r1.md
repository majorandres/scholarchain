STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 13 repair round, review findings 1, 3, 4, 5, 8, 9, 10, 11, 15 (infra part), 16 (infra part), 18, 19. Findings 12, 13, 14, 17 and 21 recorded with no change.

FILES CREATED: none
FILES MODIFIED (all Write or Edit, no sed -i):
- /home/majorandres/scholarchain/scripts/lib/common.sh
- /home/majorandres/scholarchain/scripts/plan.sh
- /home/majorandres/scholarchain/scripts/deploy.sh
- /home/majorandres/scholarchain/scripts/cleanup.sh
- /home/majorandres/scholarchain/scripts/run-bounded-pipeline.sh
- /home/majorandres/scholarchain/scripts/run-experiment.sh
- /home/majorandres/scholarchain/scripts/archive-evidence.sh
- /home/majorandres/scholarchain/scripts/check.sh
- /home/majorandres/scholarchain/scripts/emr/hadoop-job.sh, er-resolve.sh, fetch-and-run.sh
- /home/majorandres/scholarchain/infra/terraform/envs/course/variables.tf
- /home/majorandres/scholarchain/infra/terraform/envs/course/main.tf
- /home/majorandres/scholarchain/infra/terraform/README.md

COMMANDS RUN:
- `bash -n` on every file in scripts/*.sh, scripts/lib, scripts/emr, experiments/*/*.sh and load-tests/*.sh.
- `shellcheck -x --source-path=SCRIPTDIR` on the same set.
- `bash scripts/{plan,deploy,cleanup,run-bounded-pipeline,run-experiment,archive-evidence,check}.sh --help`.
- `terraform fmt -check -recursive infra/terraform`.
- `terraform init -backend=false` and `terraform validate` in envs/course, envs/emulator and bootstrap.
- `grep`, `find` and `git status` for inspection.
- No sbt, no plan, no apply, no AWS call.

TEST RESULTS: no sbt run (not asked for). The stop hook did not name modules/**.

VALIDATION RESULTS (observed):
- `bash -n`: no failures.
- shellcheck: rc 0 on the full set, including experiments/ and load-tests/. One SC2034 on SC_TF_TIMEOUT in common.sh was fixed with a disable comment.
- `--help` rc 0 on all seven changed scripts.
- `terraform fmt -check`: rc 0.
- `terraform validate`: "Success! The configuration is valid." in all three roots.
- NOT verified at run time: the masking filter on sample text. Two attempts to pipe sample text through it were blocked by guard-dangerous.sh. One was an X1 shell-string block on `bash -c`. The other was an X1 "indirect-execution" block on a `printf | sed` pipe. I did not work around either. The masking is checked by reading only. The behaviour that is unconfirmed: the second substitution pass handling two 12-digit numbers one character apart. The first account-ID substitution is the unchanged existing sed.
- Not run: plan.sh, deploy.sh, run-bounded-pipeline.sh, cleanup.sh. The new pipeline code (this execution's graph run, the PIPESTATUS handling around `tee | sc_mask_registry`) is unexercised.

PER-FINDING OUTCOME
- 1 fixed.
  - deploy.sh step 2 refuses a record whose `tree_infra_scripts` or `tree_all` is not `clean`, or is missing. This applies in every mode, `--no-push` included, because the check sits before the no-push branch.
  - plan.sh `--require-clean` now refuses when either `tree_infra_scripts` or `tree_all` is dirty. Before, it checked only infra and scripts.
  - The README "Human steps" 4, 5 and 7 and the AP7 sequence use `--require-clean`. The README says plain `plan.sh` is for review only.
- 3 fixed. See "New plan.sh option" below.
- 4 fixed.
  - Mask: `sc_mask_registry` now runs the account substitution twice, so two numbers one character apart are both masked.
  - plan.sh: the terminal copy of init and plan (stdout and stderr) is masked. NAME.txt keeps the raw plan text, and stderr is not in NAME.txt, as before. The PLAN-SUMMARY and PLAN-CHECKSUM lines are unchanged. Two lines were added: an `EMR primary instance type` summary line, which also shows the two tree states, and `emr_primary_instance_type` in the record.
  - deploy.sh: the apply output is masked on the terminal. The raw output goes to `OUT_DIR/apply-NAME.log` (0600). Init failure output is masked too.
  - cleanup.sh: it now sources common.sh. Bucket names, plan output and apply output are masked on the terminal. Raw text stays in the plan text files and in `apply-change.log` and `apply-destroy.log` (the out-dir is umask 077). The listing of bucket names now shows `<account-id>`.
- 5 fixed. The AP7 text keeps `--smoke-health-only` at step 6 and states that step 8, the full `smoke-test.sh --aws`, is the Phase 14 smoke gate. It cites J8, which amends J3. The same citation is in the "Two-step deploy" paragraph.
- 8 fixed.
  - The new variable is `SCHOLARCHAIN_TF_TIMEOUT_SECONDS` (default 7200, `SC_TF_TIMEOUT` in common.sh).
  - It bounds every Terraform call that reaches AWS in plan.sh (init, plan), deploy.sh (init, every output, apply), run-bounded-pipeline.sh (init, outputs), archive-evidence.sh (init, outputs) and cleanup.sh (init, state list, output, plans, applies).
  - It is documented in each script's header and in the README. The README now says "wraps every AWS call in a timeout" with that bound.
- 9 fixed. The three scripts/emr/*.sh refuse when `CLAUDECODE` is set (exit 2). Each header says an empty `AWS_PROFILE` is legitimate on the node (instance profile).
- 10 fixed. check.sh gate 2 adds `find experiments load-tests -name '*.sh'`: 10 files, which shellcheck and `bash -n` pass.
- 11 fixed.
  - `runIdsFound` now lists only the graph run prefixes whose `run-manifest.json` (or `export/load-manifest.json`) has LastModified at or after the execution start minus 120 s.
  - `graphPrefixes` still lists all prefixes.
  - The script prints a count, and a WARNING when the count is not 1.
  - The NEXT-STEP text, AP7 step 5 and step 7 are updated to match.
  - This is unverified until a real run. It needs `s3:GetObject` on the graph bucket for `head-object`, which the admin profile has.
- 15 text corrected (infra README).
  - It now says the plan text shows `container_definitions` as `(known after apply)`.
  - Integrity holds through the saved plan file, the sha256 and the `image_tag` output. The environment is checkable in the committed Terraform and, after the apply, in the task definition revision.
  - No plan-visible output was added, because the environment holds apply-time values (the Neptune endpoint), so any hash of it would also be unknown at plan time.
  - The top-level README.md line 406 belongs to documentation-engineer.
- 16 fixed (infra README). The ER heap is no longer an open decision: m5.xlarge for AP7 (J1). The "Expect and check" paragraph is updated too. README.md:401 and :483 belong to documentation-engineer.
- 18 fixed. deploy.sh re-hashes the plan file immediately before the apply and exits 4 with "nothing was applied" on a mismatch.
- 19 fixed. The `us-east-1` fallbacks are removed from run-bounded-pipeline.sh (both places) and run-experiment.sh. The Region comes from `terraform.tfvars`, then `AWS_REGION`, then `AWS_DEFAULT_REGION`, and the script refuses (exit 2) when none is set. `region = "us-east-1"` is in terraform.tfvars today, so behaviour is unchanged. Side effect: `--upload-only` now also needs a known Region. The only remaining `us-east-1` is emulator-check.sh, a deliberate emulator constant, left alone.
- 12, 13, 14, 17 recorded, not changed, because each is a design or policy question rather than a one-line safe fix:
  - 12: `--stage-args-dir` is not tied to the commit.
  - 13: an existing ECR tag is not digest-checked against the local image.
  - 14: the experiment `approvedCommit` check does not bind the manifest content.
  - 17: the unused `sqs:SendMessage` and `PublishMetrics` grants on the api and worker roles. This is IAM, which needs code-reviewer review and human approval.
- 21 recorded. The `sed -i` use in wave 2 was disclosed, and this round used no `sed -i`.

New plan.sh option and record field
- Option: `--emr-primary-type m5.large|m5.xlarge` (default `m5.large`). A bad value is exit 3. It is passed as `-var master_instance_type=...` on every plan.
- Record field: `emr_primary_instance_type=` in NAME.record. It also appears in the plan step marker and in a `PLAN-SUMMARY EMR primary instance type: ...` line.
- Terraform: a new root variable `master_instance_type` (default `m5.large`, validation allowlist `m5.large` and `m5.xlarge`), wired to `module.emr`.
- Cost: m5.xlarge adds about $0.12 per hour (EC2 $0.192 plus EMR fee $0.048, against $0.12). A row was added to the README cost table. The prices are from memory, like the rest of that table.

Predicted effect on the human's plan reruns
- Defaults (primary type `m5.large`, the same value as the module default): add, change and destroy counts stay 160 and 194 with 0 changes and 0 destroys. No resource content changes from my edits (`-var master_instance_type=m5.large` equals the default). The only difference is the `image_tag` output if HEAD moves.
- Rerun both plans with `--require-clean` on a committed tree. The old records are tree-dirty and deploy.sh will now refuse them.
- With `--emr-primary-type m5.xlarge` and analytics on, the counts stay the same. Only the primary instance group's `instance_type` in `aws_emr_cluster` shows `m5.xlarge`. The count and the EMR add/replace behaviour are unchanged, because the cluster is created from scratch.

FINAL AP7 COMMAND SEQUENCE (copied from infra/terraform/README.md, "Phase 14 AP7 command sequence")
Preamble in the README: every plan is made with `--require-clean` on a committed tree; the primary node is m5.xlarge (J1); step 6 uses `--smoke-health-only` (J8, amends J3); step 8 is the Phase 14 smoke gate.
```text
# 0. parameters
export SLICE=tier-small
export RUN_LABEL=ap7-${SLICE}-1          # a rerun needs a new label

# 1. package (jars, including the entity-resolution assembly, and the image; no AWS call)
bash scripts/package.sh

# 2. EMR on: a signed analytics-on, runtime-off plan, then apply exactly that plan
AWS_PROFILE=scholarchain-ro bash scripts/plan.sh --analytics on --runtime off --name ap7-analytics-on --require-clean \
  --emr-primary-type m5.xlarge
#    read the plan (the account number is masked on screen; the raw text is /tmp/scholarchain-plans/ap7-analytics-on.txt), then:
AWS_PROFILE=scholarchain bash scripts/deploy.sh --plan-record /tmp/scholarchain-plans/ap7-analytics-on.record \
  --approved-sha256 <sha256 that plan.sh printed> --no-push

# 3. put the slice's DBLP file in the raw bucket (once; the file is cut by datasets/scripts/make_dblp_subsets.py)
RAW="$(terraform -chdir=infra/terraform/envs/course output -json bucket_names | jq -r .raw)"
AWS_PROFILE=scholarchain aws s3 cp \
  "datasets/raw/dblp/2026-11-01/subsets/${SLICE}/dblp-${SLICE}.xml.bz2" \
  "s3://${RAW}/raw/dblp/dblp.xml.2026-11-01/subsets/${SLICE}/dblp-${SLICE}.xml.bz2"

# 4. upload the three jars and the two wrappers to the artifacts bucket
AWS_PROFILE=scholarchain bash scripts/run-bounded-pipeline.sh --upload-only

# 5. start the pipeline on the slice (eleven EMR steps; waits at most 2 hours; stop it with --stop-on-timeout)
AWS_PROFILE=scholarchain bash scripts/run-bounded-pipeline.sh --profile dblp-only --slice "${SLICE}" --run-label "${RUN_LABEL}"
#    the record is /tmp/scholarchain-records/pipeline-record.json; runIdsFound holds the one Spark graph run
#    that this execution wrote (graphPrefixes lists every graph run in the bucket, for reference)

# 6. runtime on: Neptune, the ECS cluster and the API (a second signed plan, then push and apply).
#    --smoke-health-only: no data is loaded yet (decision J8); step 8 is the full smoke gate.
#    Planning with analytics off removes the EMR cluster; the primary type is irrelevant then.
AWS_PROFILE=scholarchain-ro bash scripts/plan.sh --analytics off --runtime on --name ap7-runtime-on --require-clean
AWS_PROFILE=scholarchain bash scripts/deploy.sh --plan-record /tmp/scholarchain-plans/ap7-runtime-on.record \
  --approved-sha256 <sha256 that plan.sh printed> --smoke-health-only

# 7. the loader step: plan, then load, as one-off Fargate tasks of the loader task definition
cd infra/terraform/envs/course
CLUSTER="$(terraform output -raw ecs_cluster_name)"
FAMILY="$(terraform output -raw name_prefix)-loader"
SUBNETS="$(terraform output -json app_subnet_ids | jq -r 'join(",")')"
SG="$(terraform output -json security_group_ids | jq -r .loader)"
GRAPH="$(terraform output -json bucket_names | jq -r .graph)"
cd ../../../..
GRAPH_RUN="<the single entry of runIdsFound in pipeline-record.json>"   # looks like sc-run-v1-<64 hex>; if it holds none or several, stop and read the Spark step output
MANIFEST="s3://${GRAPH}/graph/run=${GRAPH_RUN}/export/load-manifest.json"
OV_PLAN="$(jq -nc --arg m "${MANIFEST}" '{containerOverrides:[{name:"loader",command:["plan","--manifest",$m]}]}')"
OV_LOAD="$(jq -nc --arg m "${MANIFEST}" '{containerOverrides:[{name:"loader",command:["load","--manifest",$m,"--stores","s3,dynamodb,neptune"]}]}')"
for OV in "${OV_PLAN}" "${OV_LOAD}"; do
  TASK="$(AWS_PROFILE=scholarchain aws ecs run-task --cluster "${CLUSTER}" --launch-type FARGATE --task-definition "${FAMILY}" \
    --network-configuration "awsvpcConfiguration={subnets=[${SUBNETS}],securityGroups=[${SG}],assignPublicIp=DISABLED}" \
    --overrides "${OV}" --query 'tasks[0].taskArn' --output text)"
  AWS_PROFILE=scholarchain timeout 3600 aws ecs wait tasks-stopped --cluster "${CLUSTER}" --tasks "${TASK}"
  CODE="$(AWS_PROFILE=scholarchain aws ecs describe-tasks --cluster "${CLUSTER}" --tasks "${TASK}" --query 'tasks[0].containers[0].exitCode' --output text)"
  echo "loader exit code ${CODE}"; [ "${CODE}" = "0" ] || break      # stop after a failed plan
done

# 8. the Phase 14 smoke gate: the full smoke test with the data loaded (one model call; decision J8)
AWS_PROFILE=scholarchain bash scripts/smoke-test.sh --aws "$(terraform -chdir=infra/terraform/envs/course output -raw api_endpoint)"
```
Then (README): step 8 is followed by planning and deploying the toggles-off plan (Human steps 7). In step 3, `terraform ... output -json bucket_names | jq -r .raw` is a command-substitution into a variable, not printed.

ASSUMPTIONS:
- The EMR price for m5.xlarge (EC2 $0.192 plus EMR fee $0.048 per hour) is from memory, like the other non-Neptune prices in the table.
- The Spark graph run writes `run=<seg>/run-manifest.json` at the run root (modules/spark README). The code falls back to `export/load-manifest.json`.
- A 120 s allowance covers the clock difference between the local machine and S3 timestamps.

RISKS:
- Masking is verified by reading only (see VALIDATION RESULTS).
- An apply with `-no-color` and `tee` now runs through a pipeline. `PIPESTATUS[0]` is the `timeout` rc, so a timeout is rc 124 and is reported.
- deploy.sh now refuses every existing plan record (the old records are tree-dirty), by design. The human must rerun both plans with `--require-clean` after committing.
- A tree with any untracked path (for example `docs/agent-runs/phase-14`) makes `plan.sh --require-clean` refuse. Commit or clean first.
- The default timeout of 7200 s per Terraform call is generous. Lower it with the variable if a hung call should fail sooner.
- The recorded findings 12, 13, 14 and 17 remain open as low-risk items. Finding 17 (IAM) needs code-reviewer review and human approval before any change.
- Security-relevant changes in this round: none to IAM, KMS, security groups or bucket policies.

MANUAL ACTION REQUIRED:
- The human commits, then reruns `plan.sh --require-clean` for p13-off and p13-on, and the AP7 analytics-on plan with `--emr-primary-type m5.xlarge`, per J1.
- The human re-runs `scripts/check.sh`. gate 2 now includes experiments and load-tests, and gates 1, 3, 4 and 5 were not run by me.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none. The guard blocked two sample-text masking tests (X1 rules). These were not retried, and they are not blocking the work.
NEXT GATE: `scripts/check.sh`, then the human reruns both plans (J1), then code-reviewer re-review.

Plan summary: plan not run (no plan or AWS call was permitted in this round). Checksum, counts, stateful replacements, IAM changes and high-cost resources come from the human's reruns. Predicted: 160 and 194, all adds, and no resource content change at the default primary type.

Environment variables (names only): SCHOLARCHAIN_TF_TIMEOUT_SECONDS (new, default 7200), SCHOLARCHAIN_STATE_BUCKET, TF_VAR_budget_email, AWS_PROFILE, AWS_REGION and AWS_DEFAULT_REGION (read as a Region fallback only when terraform.tfvars has none), SCHOLARCHAIN_RECORDS_DIR, SCHOLARCHAIN_MAX_PLAN_AGE_HOURS, SCHOLARCHAIN_STABLE_TIMEOUT_SECONDS, CLAUDECODE (read by the refusal checks).

Human approval points:
- The two plan reruns, and the signed plan's sha256 typed to deploy.sh.
- The AP7 deploys: steps 2 and 6.
- The m5.xlarge primary cost (about $0.12 per hour more), already approved in principle by J1.
- Finding 17 (IAM least privilege) if the human wants it changed: code-reviewer review plus human approval.
