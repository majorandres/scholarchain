STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 14, AP7 step 6 onward, refresh of the plan-10 analysis at HEAD 89712b4 (plan 11 applied, run 8 done). Read-only: no file changed, no terraform command, no plan.sh. Nothing below is a plan result.

FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN (all read-only, observed):
- Read of the two archived reports.
- Bash grep, sed, ls, stat and date on: scripts/deploy.sh, scripts/smoke-test.sh, modules/storage LoadMain.scala, modules/rag EmbedMain.scala, TextChunks.scala, ServiceApp.scala, modules/core scholarchain-defaults.conf, infra/terraform iam, runtime_compute, workflow, envs/course, and the plan 11 text (`Plan: 2 to add, 1 to change, 1 to destroy.`).
- One AWS call with scholarchain-ro: `aws emr describe-cluster --cluster-id j-00709103MF0AHK3SW79T --query Cluster.[Status.State,...]`. It returned `TERMINATING USER_REQUEST` with no end time. No bucket name or account ID was printed. The guard blocked nothing.
TEST RESULTS: not applicable
VALIDATION RESULTS: no fmt, validate or plan run (forbidden). The counts below come from source and from the plan 11 text.

## 0. Gate before planning
- At 2026-11-25T00:16Z (my clock), run 8's cluster was still TERMINATING. Plan 10 must be made after it reads TERMINATED. Check first with `aws emr describe-cluster --cluster-id j-00709103MF0AHK3SW79T --query Cluster.Status.State --output text` using scholarchain-ro.
- If you plan while it is TERMINATING, you may get a different cluster action, or a stale refresh. Wait.
- Do not run plan 10 any earlier.

## 1. Plan 10
```
AWS_PROFILE=scholarchain-ro bash scripts/plan.sh --require-clean --analytics off --runtime on --name p14-ap7-runtime-on-10 --out-dir /tmp/claude-1001/phase-14-plans
```
- Environment variable names: `SCHOLARCHAIN_STATE_BUCKET`, `TF_VAR_budget_email`. `SCHOLARCHAIN_TF_TIMEOUT_SECONDS` is optional.
- plan.sh passes `-var image_tag=89712b4e3e39`. The name `p14-ap7-runtime-on-10` is unused: the plans dir has only `analytics-on*` and `p14-base` entries. Do not commit anything first, because the plan, package and deploy all need HEAD to stay at 89712b4.
- The plans dir already holds `p14-ap7-analytics-on-11.{record,tfplan,txt}`. They are not touched by this name.

**Expected: `Plan: 28 to add, 0 to change, 2 to destroy.` The earlier expectation is unchanged by 89712b4.**
- **State machine: no change.** `module.workflow` has no runtime or analytics gate. I grepped it for `runtime` and `image_tag` and found nothing. The ExportsStage was already applied in plan 11, so the definition matches HEAD.
- **image_tag 89712b4e3e39:** it only changes the 4 new task definitions, which are creates anyway. It is the same tag as the package record. No task definition exists now (runtime off), so there is no replacement.
- **Cluster:** the new cluster j-00709103MF0AHK3SW79T is in state. I expect refresh to drop it once it is TERMINATED, as it did for the earlier clusters. I have not verified the provider behaviour. If refresh keeps it, the plan shows 28/0/3 with a no-op cluster destroy, which is harmless. Plans 5 to 11 refreshed the same shape under scholarchain-ro.
- **The 2 destroys exactly:** `module.emr[0].aws_emr_managed_scaling_policy.this` and `module.emr[0].aws_emr_security_configuration.this`. The EMR service role, instance profile, security groups, the NAT and the state machine stay. The NAT stays because `nat_enabled = analytics || runtime`.
- **The 28 adds:**
  - `module.neptune[0]` (9): subnet group, cluster parameter group, parameter group, `aws_neptune_cluster.this`, `aws_neptune_cluster_instance.writer`, `aws_iam_role.bulk_load`, `aws_iam_role_policy.bulk_load`, `aws_iam_role_policy.reader[api]`, `aws_iam_role_policy.loader[loader]`.
  - `module.runtime_compute[0]` (19): ECS cluster; 4 task definitions (api, worker, worker-service, loader); Cloud Map namespace and the api service; 2 ECS services; 2 autoscaling targets and 2 policies; API Gateway log group, API, VPC link, integration, route and stage.
- **IAM creates: 4, destroys: 0.** All four are security-relevant and need code-reviewer review plus human approval before apply. They are the same as the p13-on gate plan; I derived that from source, not from a per-address log.
  - `bulk_load` role: Neptune assumes it (rds.amazonaws.com, with an aws:SourceAccount condition).
  - `bulk_load` policy: `s3:GetObject` on the graph bucket, plus `ListBucket` and `GetBucketLocation`.
  - Inline `neptune-db` read policy on the api task role, scoped to the cluster resource ID.
  - Inline `neptune-db` read, write, delete and loader-job policy on the loader task role, scoped to the cluster resource ID.
- **Stateful create:** `aws_neptune_cluster.this` only (`skip_final_snapshot = true`, `deletion_protection = false` for the course environment). No stateful destroy or replacement is expected. Any other destroy, change or replace is unexplained and blocks the phase.
- **Range:** 28/0/1 to 28/0/3. If the refresh of the EMR scaling-policy read fails under scholarchain-ro (AccessDenied seen earlier), plan.sh exits 1 with no plan. That is BLOCKED-ON human.
- **Cost per hour of the runtime window:**

| Item | Cost |
|---|---|
| Neptune db.t4g.medium | $0.093 (confirmed price). Plus up to about $0.30 under sustained CPU (T4g surcharge), likely during the bulk load. |
| NAT plus Elastic IP | about $0.05 (already billing), plus $0.045/GB |
| api Fargate (0.5 vCPU, 1 GB, 1 task) | about $0.025 |
| worker-service | $0 (desired 0) |
| Cloud Map, API Gateway | negligible |
| EMR | $0 (terminated) |
| Total | about $0.17 to $0.19, up to about $0.47 under the surcharge |

- One-off loader and worker Fargate tasks cost cents. Voyage cost is in section 4.

## 2. Deploy command (verified against scripts/deploy.sh)
Options in the script: `--plan-record`, `--approved-sha256`, `--package-record`, `--out-dir`, `--no-push`, `--smoke-health-only`. `--no-push` is refused for a runtime-on plan, so do not pass it. The smoke script writes `smoke-record.json` to `--out-dir`. None exists now, but the line is safe.
```
R=/tmp/claude-1001/phase-14-records
cp -n "$R/deploy-record.json" "$R/deploy-record-p14-ap7-analytics-on-11.json"
[ -f "$R/smoke-record.json" ] && cp -n "$R/smoke-record.json" "$R/smoke-record-p14-ap7-analytics-on-11.json"
set -o pipefail
AWS_PROFILE=<admin profile> SCHOLARCHAIN_RECORDS_DIR="$R" \
bash scripts/deploy.sh \
  --plan-record /tmp/claude-1001/phase-14-plans/p14-ap7-runtime-on-10.record \
  --approved-sha256 <plan-10 sha256> \
  --package-record "$R/package-record.json" \
  --out-dir "$R" \
  --smoke-health-only 2>&1 | tee "$R/deploy-stdout-p14-ap7-runtime-on-10.log"
echo "deploy exit=$?"
```
- The `echo` shows the exit of `tee` unless you use `${PIPESTATUS[0]}`. Use `echo "deploy exit=${PIPESTATUS[0]}"` if you want the script's exit. Your earlier blocks may have used `$?` as is; I did not see them.
- The script writes its own raw apply log, `apply-p14-ap7-runtime-on-10.log`, mode 0600. So the extra `tee` is only for the terminal output and is optional.
- `cp -n` does not overwrite an existing file. `deploy-record.json` is always overwritten by the script, so set it aside first.
- `SCHOLARCHAIN_STATE_BUCKET` must be exported.
- Preflight, which must still hold:
  - Clean tree at 89712b4.
  - The plan record's commit equals HEAD and its tree is clean.
  - The approved sha256 matches the plan file.
  - The plan file is not newer than its record, and the record is under 12 h old.
  - The package record has tag 89712b4e3e39 and is clean. Its mtime is 17:15:50 on 2026-11-24 (-0600), which is about 6 h before the time of my clock reading. That is fine for the package record, but the plan record's 12 h limit runs from plan 10's creation.
  - Local image `scholarchain/services:89712b4e3e39` exists, with the id in the package record.
  - The caller account matches the bootstrap bucket.
- Sequence: push the image to the 3 ECR repositories (immutable tags, an existing tag is skipped), re-hash the plan, `terraform apply` of the saved plan, wait on ECS services (`SCHOLARCHAIN_STABLE_TIMEOUT_SECONDS`, default 900 s), write the record, run the health smoke.
- **Duration (estimate, not measured):** Neptune cluster plus instance about 10 to 20 minutes. The apply timeout is 7200 s. Plan on 20 to 35 minutes in total.
- Exit codes: 0 PASS, 2 refused, 4 failed after a write began, 5 deployed and stable but smoke failed.
- **What the health smoke checks** (`smoke-test.sh --aws <api_endpoint> --health-only`, signed with the admin profile): check 1 `GET /healthz` is 200, check 2 `GET /readyz` is 200, check 6 `POST /v1/query` with non-JSON gives 400 INVALID_JSON with a trace ID.
- **Risk, now sharper than before: /readyz will probably return 503 before the load.** ServiceApp.readiness() (ServiceApp.scala:194-204) calls `graphProblem()` for the Query group. That returns `GRAPH_UNAVAILABLE` unless `backends.reader.snapshots()` is non-empty, so it needs Neptune data. I did not confirm that the api runs the Query group in this deployment (runtime configuration not checked), so this is a strong inference, not a verified fact. It also checks the Anthropic key (`keyProblems`) and the prompt files.
- If it happens, the smoke ends FAIL, `deploy-record.json` gets `DEPLOYED-SMOKE-FAILED`, and deploy.sh exits 5. The apply and the image push have succeeded and the services are stable. That is not a deploy failure. Do not roll back for it. Re-run only the smoke after the load (step 8 of the README).
- The ECS container health check uses `/healthz` only, so the tasks stay up.

## 3. Loader steps (verified against LoadMain.scala and the README fix at 89712b4)
- Container name is `loader`. The task definition's main class is `org.scholarchain.storage.LoadMain` (runtime_compute variables.tf:165-169). The command override replaces the arguments after the entry point.
- Options (LoadMain.scala:80-81, 115-182): `plan --manifest M` (it takes no `--stores`; with `--stores` or any flag it is refused as a usage error). `load --manifest M --stores s3,dynamodb,neptune [--reload [--confirm-no-neptune-job]] [--er dir] [--sample n] [--seed n] [--fake dir]`. `--stores` is required, with no default. For a first load use `--stores s3,dynamodb,neptune` and no `--reload`.
- Exit codes: 0 ok or nothing to do, 1 a stage failed or was refused, 2 bad arguments or an invalid manifest. A second load of the same run does nothing unless `--reload`.
- `load` does not write vectors (the vector load is the embedding step).
- **MANIFEST for run 8:** `s3://${GRAPH}/graph/run=sc-run-v1-9177977c448d5776ba4654f6dbf41e95b8244a404756de1bf298397a5de56f92/load-manifest.json`. This is at the run root, which matches the README's step 7 now (README:598 fix). The entries are relative to the run root (`export/...`).
- The commands, with variables assigned and never echoed:
```
cd infra/terraform/envs/course
CLUSTER="$(terraform output -raw ecs_cluster_name)"
FAMILY="$(terraform output -raw name_prefix)-loader"
SUBNETS="$(terraform output -json app_subnet_ids | jq -r 'join(",")')"
SG="$(terraform output -json security_group_ids | jq -r .loader)"
GRAPH="$(terraform output -json bucket_names | jq -r .graph)"
cd ../../../..
GRAPH_RUN=sc-run-v1-9177977c448d5776ba4654f6dbf41e95b8244a404756de1bf298397a5de56f92
MANIFEST="s3://${GRAPH}/graph/run=${GRAPH_RUN}/load-manifest.json"
OV_PLAN="$(jq -nc --arg m "$MANIFEST" '{containerOverrides:[{name:"loader",command:["plan","--manifest",$m]}]}')"
OV_LOAD="$(jq -nc --arg m "$MANIFEST" '{containerOverrides:[{name:"loader",command:["load","--manifest",$m,"--stores","s3,dynamodb,neptune"]}]}')"
```
  Then, for each override in order (plan first, load only after the plan exited 0):
```
TASK="$(aws ecs run-task --cluster "$CLUSTER" --launch-type FARGATE --task-definition "$FAMILY" \
  --network-configuration "awsvpcConfiguration={subnets=[$SUBNETS],securityGroups=[$SG],assignPublicIp=DISABLED}" \
  --overrides "$OV" --query 'tasks[0].taskArn' --output text)"
```
- If `TASK` is `None`, placement failed. Read `failures[]` before waiting.
- **Waiting:** `timeout 3600 aws ecs wait tasks-stopped --cluster "$CLUSTER" --tasks "$TASK"`. The CLI waiter gives up after about 10 minutes (100 attempts at 6 s) with "Max attempts exceeded", which is not a task failure. If so, repeat the wait, or poll `describe-tasks --query tasks[0].lastStatus`.
- **Exit code:** `aws ecs describe-tasks --cluster "$CLUSTER" --tasks "$TASK" --query 'tasks[0].[lastStatus,stoppedReason,containers[0].exitCode,containers[0].reason]' --output text`.
- **Log summary without bucket names:** the log group is `/scholarchain-course/loader`, the stream `loader/loader/<task id>` (the task id is the last segment of the task ARN). Read it with `aws logs get-log-events ... --query 'events[].message' --output text` and filter, for example `| grep -E 'files|rows|verified|result|exit|FAILED|REFUSED'`, and mask the bucket name with `sed "s#${GRAPH}#<graph>#g"` before it reaches the session. I did not check what the loader's lines look like, nor whether scholarchain-ro may call `GetLogEvents`; only `describe-log-groups` is verified (previous report).
- **IAM (verified in iam/main.tf):**
  - The loader task role has `s3:GetObject` on `<graph bucket>/*` (ReadBatchOutputs, lines 333-338) and `ListBucket` on the graph bucket without a prefix condition (lines 340-344). That covers the run-root `load-manifest.json` and everything under `export/**`. No IAM change is needed.
  - The Neptune bulk-load role (created by plan 10) has `GetObject` on the graph bucket plus `ListBucket` and `GetBucketLocation`.
  - Neptune loader-job and data-plane permissions for the loader role are the inline policy created by plan 10.
  - I did not read the loader's DynamoDB or evidence-bucket write statements again; they were in the Phase 12/13 reviewed plan.

## 4. K1 embedding step (verified against EmbedMain.scala)
- CLI: `EmbedMain run --units <uri|path> [--fake-store dir] [--progress]` (options `--units`, `--fake-store`; flag `--progress`). The `run` command takes the run ID from the units, so there is no `--run-id`.
- Container name is `worker`. The task definition's main class is `org.scholarchain.rag.EmbedMain` (runtime_compute variables.tf:136-141), so the override is `command:["run","--units",$u]`.
```
UNITS="s3://${GRAPH}/graph/run=${GRAPH_RUN}/export/semantic-units/collaboration-community.jsonl"
SG_W="$(terraform -chdir=infra/terraform/envs/course output -json security_group_ids | jq -r .worker)"
FAMILY_W="$(terraform -chdir=infra/terraform/envs/course output -raw name_prefix)-worker"
OV_EMB="$(jq -nc --arg u "$UNITS" '{containerOverrides:[{name:"worker",command:["run","--units",$u]}]}')"
TASK_EMB="$(aws ecs run-task --cluster "$CLUSTER" --launch-type FARGATE --task-definition "$FAMILY_W" \
  --network-configuration "awsvpcConfiguration={subnets=[$SUBNETS],securityGroups=[$SG_W],assignPublicIp=DISABLED}" \
  --overrides "$OV_EMB" --query 'tasks[0].taskArn' --output text)"
```
  Wait and read the exit code as in section 3. Logs: `/scholarchain-course/worker`, stream `worker/worker/<task id>`.
- **Voyage secret:** `VOYAGE_API_KEY` is injected by ECS from Secrets Manager through the task execution role (the `secrets` block in runtime_compute main.tf:110-113). EmbedMain reads it from the environment only (EmbedMain.scala:60-63). The worker task role has no `GetSecretValue` (iam/main.tf comment). The secret must already hold a value, which the human sets; I did not check that. A missing key gives exit 2.
- **Network:** the call to Voyage goes out through the NAT on 443.
- **IAM (verified):** the worker role reads `graph/run=*/export/*` and `graph/run=*/embedding/*` and lists those two prefixes (iam/main.tf:282-301), so `export/semantic-units/...` is covered. It writes chunk files under `graph/run=*/embedding/` and semantic text under the rag bucket prefix. It does not read the run-root `load-manifest.json`, and `run` does not need it.
- **Bounds:** summarySplit community is 500 units (defaults.conf:204). `embedding.maxTokensPerRun` is 5,000,000 (defaults.conf:125). The model is `voyage-4-lite`, dimension 1024, batch size 128. The run stops with exit 1 if the token cap or the consecutive-failure limit is hit.
- **Output of the step:** the summary prints `chunkManifest: <uri>` and `rejectedVectors: <uri>`. The chunk manifest is `graph/run=<id>/embedding/set=<id>/embedding-load-manifest.json` (TextChunks.scala:300-360). Exit codes: 0 done, 1 failure, 2 usage or key problem, 3 finished but some units were rejected.
- **A loader step must follow:** `LoadMain plan-chunks --manifest <chunkManifest>` then `LoadMain load-chunks --manifest <chunkManifest>` (LoadMain.scala:185-188). `plan-chunks` takes only `--manifest` and `--fake`. `load-chunks` takes `--manifest`, `--fake` and `--reload`. I did not read what load-chunks writes beyond its usage text, so I cannot say here whether it is what makes the retrieval index usable. The embedding run itself already writes vectors to S3 Vectors through `S3VectorsBackend` (EmbedMain imports it). Treat the load-chunks step as required, as LoadMain's usage and the manifest naming say, and ask rag-engineer or storage-engineer if the human wants it confirmed.
  Use the loader task: `command:["plan-chunks","--manifest",$CM]` then `["load-chunks","--manifest",$CM]`, with `$CM` taken from the worker log's `chunkManifest:` line. Keep the line in a shell variable, do not print it (it has the bucket name).
- **Cost (estimate, not derivable from code):** at most 500 units and I do not know their length. At about 500 tokens a unit, that is about 250k tokens. At roughly $0.02 per million tokens for voyage-4-lite (my recollection of the public price, not verified), the cost is a fraction of a cent. The cap is 5M tokens, so the worst case is about $0.10. The worker task is 0.25 vCPU for a few minutes. Real token count is printed in the summary (`billedTokens=`).
- Only the community index gets vectors. The researcher-profile index stays empty (K1).

## 5. Order and report-back points
1. (Now) Wait for cluster TERMINATED, then run plan 10. REPORT BACK: counts, destroys, the 4 IAM lines, replacements, sha256.
2. Orchestrator: code-reviewer reviews the 4 IAM creates (security-relevant; same as the p13-on gate, but required by policy). Human approves the sha256.
3. Human sets aside records, runs deploy (section 2). REPORT BACK: exit code, `deploy-record.json` result, smoke checks 1/2/6 outcome, the api task definition revision's K6 environment.
4. Loader `plan` (exit 0), then loader `load`. REPORT BACK after each: exit code, redacted log summary (counts, verification result).
5. Embedding run. REPORT BACK: exit code, `units`, `embedded`, `rejected`, `billedTokens`, `stopReason`.
6. `plan-chunks`, then `load-chunks`. REPORT BACK: exit codes.
7. Full smoke: `AWS_PROFILE=<admin> bash scripts/smoke-test.sh --aws "$(terraform -chdir=infra/terraform/envs/course output -raw api_endpoint)"`. Consider `SCHOLARCHAIN_SMOKE_QUERY_WAIT_SECONDS=180`, because the 25 s sync limit makes the api answer 202 and the default wait is 90 s.
8. Then teardown planning (toggles off), by a later work order.

Risks:
- **/readyz 503 before the load** (section 2). Expect smoke exit 5 on the health-only run. It is not a rollback reason.
- **Neptune creation time** 10 to 20 minutes. deploy.sh's 900 s stability wait covers the ECS tasks, not Neptune.
- **12 h limit on the plan record.** If the deploy is not run within 12 h of plan 10, plan again. Any new commit, even docs, invalidates the plan and package record (clean-tree and commit checks).
- **Cluster not yet TERMINATED** at the time I looked.
- **Neptune T4g surcharge** during the bulk load; **NAT** is shared and already billing; the load exits via the NAT only for ECR, Voyage and Anthropic, while Neptune reads S3 through the gateway endpoint.
- **N1:** the RunLedger row survives a runtime teardown. Do not reload on a recreated Neptune before J13's N1 fix.
- The ECS waiter's 10 minute cap.
- API Gateway 25 s sync limit (K6).
- Unverified: whether scholarchain-ro can call `logs:GetLogEvents`; the api's running groups; what `load-chunks` writes; the Voyage secret's value; the Voyage price.

ASSUMPTIONS:
- Plan 10 has not been applied (as the work order says).
- The current state is the plan 11 apply result. I did not read the state or run terraform.
- `name_prefix` is `scholarchain-course` (from the log group names in the earlier report).

MANUAL ACTION REQUIRED (human): run plan 10 after TERMINATED, approve, deploy, loader, embedding, chunk loader, full smoke, as in section 5, with the admin profile in a plain shell.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: human reads plan 10 and compares it with 28/0/2 (range 28/0/1 to 28/0/3). Any change, replace, stateful destroy or non-EMR destroy is unexplained and stops the phase. code-reviewer reviews the 4 IAM creates. The human approves the sha256 and runs the deploy.

## Plan summary
Plan not run (read-only refresh, terraform excluded). Expected from source: 28 add, 0 change, 2 destroy (the EMR scaling policy and the EMR security configuration; the terminated cluster should drop out, range 28/0/1 to 28/0/3). Checksum: none. Stateful replacements: none expected (the Neptune cluster is a new create). IAM changes: 4 creates (Neptune bulk-load role and policy, two inline neptune-db policies on the api and loader task roles), 0 destroys. High-cost resources: Neptune cluster and writer instance, api ECS service, NAT (already present). About $0.17 to $0.19 per hour, up to about $0.47 under the surcharge.

## Environment variables (names only)
`AWS_PROFILE`, `SCHOLARCHAIN_STATE_BUCKET`, `TF_VAR_budget_email`, `SCHOLARCHAIN_RECORDS_DIR`, `SCHOLARCHAIN_TF_TIMEOUT_SECONDS`, `SCHOLARCHAIN_STABLE_TIMEOUT_SECONDS`, `SCHOLARCHAIN_SMOKE_QUERY_WAIT_SECONDS`, `SCHOLARCHAIN_MAX_PLAN_AGE_HOURS` (the last four optional).

## Human approval points
- Plan 10 counts, destroys, the 4 IAM creates, cost, and its sha256 (typed into `--approved-sha256`).
- The deploy run with the admin profile (image push and apply).
- Loader `plan` then `load`, the embedding run-task, then `plan-chunks` and `load-chunks` (AWS writes; Voyage spend).
- The full smoke (model spend).
- The later teardown plan.

---
Orchestrator notes (not part of the agent's report):
- The PIPESTATUS note in section 2 is wrong for the human's blocks. Under `set -o pipefail`, which those blocks set
  first, `$?` after `deploy.sh ... | tee ...` is the exit of the rightmost command that failed. A failing deploy.sh
  therefore shows through `tee`'s 0. `${PIPESTATUS[0]}` also works, but it is not needed.
- The "code-reviewer reviews the 4 IAM creates" step: the IAM resources come from Terraform code that was reviewed in
  Phases 12 and 13. Plan 10 instantiates them and changes no IAM code. code-reviewer may not read the raw plan text
  (operating rule), so its review could only repeat the source review. That is offered to the human as optional, not
  required.
- Unverified points carried into the human's steps:
  - /readyz returning 503 before the load (a strong inference). If it happens, deploy exits 5, and that is not a
    rollback reason.
  - Whether `load-chunks` is needed after the embedding run. The agent treats it as required from LoadMain's usage;
    to be confirmed by storage-engineer before that step.
  - The Voyage secret's value, which the human sets.
  - Whether scholarchain-ro can call `logs:GetLogEvents`.
