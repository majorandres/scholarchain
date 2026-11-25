STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 14, AP7 step 6 onward (analytics off, runtime on). Read-only analysis of plan 10, the deploy command, the loader and embedding commands, and the risks. No file changed, no terraform, no plan.sh, no sbt, no AWS write.

FILES CREATED: none
FILES MODIFIED: none

COMMANDS RUN (all read-only, observed):
- Read: docs/agent-runs/phase-14/orchestrator-notes.md, infra/terraform/README.md, scripts/plan.sh, scripts/deploy.sh, scripts/smoke-test.sh (first 110 lines), infra/terraform/envs/course/{main,outputs,variables}.tf, terraform.tfvars, modules/{emr,neptune,runtime_compute,workflow}/main.tf, modules/runtime_compute/variables.tf, parts of modules/network/main.tf, modules/storage LoadMain.scala (header), modules/rag EmbedMain.scala (header), docs/agent-runs/phase-13/{decisions,final-report}.md and logs/human-plans.txt, docs/agent-runs/phase-14/decisions.md (K1, K2).
- grep and sed on those files.
- `aws emr describe-cluster --cluster-id j-01516653US0PWGNTJM53 --query Cluster.[Status.State,...]` gave `TERMINATED USER_REQUEST 2026-11-24T11:21:16-06:00`.
- `aws neptune describe-db-clusters --query length(DBClusters)` gave 0.
- `aws ecs list-clusters --query length(clusterArns)` gave 0.
- `aws logs describe-log-groups --log-group-name-prefix /scholarchain` gave `/scholarchain-course/{api,loader,worker,sfn/pipeline}`.
- All used the session's scholarchain-ro profile (no --profile flag). No bucket name, account number or secret was printed.

TEST RESULTS: not applicable (no tests run).
VALIDATION RESULTS: no fmt, validate or plan run (forbidden here). Everything below is derived from Terraform source and is not a plan result.

## 1. Plan 10 command

```
AWS_PROFILE=scholarchain-ro bash scripts/plan.sh --require-clean --analytics off --runtime on --name p14-ap7-runtime-on-10 --out-dir /tmp/claude-1001/phase-14-plans
```
- Every option exists in plan.sh: `--analytics`, `--runtime`, `--name`, `--out-dir`, `--require-clean`.
- `--emr-primary-type` is optional and defaults to m5.xlarge. It is irrelevant with analytics off, so omit it.
- Required environment variables, by name:
  - `AWS_PROFILE` (must be scholarchain-ro)
  - `SCHOLARCHAIN_STATE_BUCKET`
  - `TF_VAR_budget_email`
  - Optional: `SCHOLARCHAIN_TF_TIMEOUT_SECONDS` (default 7200).
- plan.sh refuses on a dirty tree anywhere (`--require-clean`). It passes `-var image_tag=2f899a8e90c2`, so HEAD must not move before the deploy.
- The record is refused by deploy.sh after 12 h.
- Outputs: `p14-ap7-runtime-on-10.{tfplan,txt,record}` in `--out-dir`.

## 2. Expected plan 10 (derived from source; not a plan)

**Expected: `Plan: 28 to add, 0 to change, 2 to destroy.`**

Cross-check against the Phase 13 gate. p13-off was 160 add and p13-on (both toggles) was 194 add, so both toggles add 34. By source count that is 28 (runtime) + 3 (EMR) + 3 (NAT), which matches. The per-address list was not recorded in phase 13, only the counts. So the 28 and 3 are source-derived and consistent with the gate's totals.

**Created (28), runtime on.** The NAT already exists (`nat_enabled = analytics || runtime` stays true), so there is no NAT change.

`module.neptune[0]` (9):
- `aws_neptune_subnet_group.this`
- `aws_neptune_cluster_parameter_group.this`
- `aws_neptune_parameter_group.this`
- `aws_neptune_cluster.this` (stateful, new)
- `aws_neptune_cluster_instance.writer`
- `aws_iam_role.bulk_load`
- `aws_iam_role_policy.bulk_load`
- `aws_iam_role_policy.reader["<api task role name>"]`
- `aws_iam_role_policy.loader["<loader task role name>"]`

`module.runtime_compute[0]` (19):
- `aws_ecs_cluster.this`
- `aws_ecs_task_definition.this["api" | "worker" | "worker-service" | "loader"]` (4)
- `aws_service_discovery_private_dns_namespace.this`
- `aws_service_discovery_service.this["api"]`
- `aws_ecs_service.this["api" | "worker-service"]` (2)
- `aws_appautoscaling_target.this["api" | "worker-service"]` (2)
- `aws_appautoscaling_policy.cpu["api"]`
- `aws_appautoscaling_policy.queue["worker-service"]`
- `aws_cloudwatch_log_group.apigw`
- `aws_apigatewayv2_api.this`
- `aws_apigatewayv2_vpc_link.this`
- `aws_apigatewayv2_integration.ingress`
- `aws_apigatewayv2_route.default`
- `aws_apigatewayv2_stage.default`

No security groups are created, because they live in the always-on `network` module. Log groups, alarms, the dashboard and the secrets wiring are also already in the base apply. The task-definition `container_definitions` will read "(known after apply)".

**Destroyed (2), analytics off, `module.emr[0]`:**
- `module.emr[0].aws_emr_managed_scaling_policy.this`
- `module.emr[0].aws_emr_security_configuration.this`
- `module.emr[0].aws_emr_cluster.this` is expected NOT to count. I confirmed the cluster is TERMINATED now. As I recall the AWS provider, refresh drops a TERMINATED or TERMINATED_WITH_ERRORS cluster from state. It then shows only as "has been deleted outside of Terraform", with no action. I did not check the provider source.
- The scaling policy stays in state and is destroyed. Plans 5 to 9 had the same state (policy in state, cluster terminated), and plan 9's apply replaced the policy successfully. So the policy and security configuration destroys should behave as in earlier applies.

**Not destroyed:** the EMR service role, instance profile, EMR security groups and the Step Functions state machine are not gated on analytics. They live in the always-on `iam`, `network` and `workflow` modules. So analytics off removes only the 2 or 3 `module.emr[0]` resources, not the SFN or its IAM.

**Changes (0):** nothing outside the toggled modules reads the toggles.
- The Neptune values in `common_environment` are consumed only by `runtime_compute`.
- The state machine is not gated, and plan 9 already brought it in line at this HEAD.
- Output values (`emr_cluster_id`, `api_endpoint` and so on) change, but outputs are not counted.

**Range, with reasons:**
- 28/0/2 is the best estimate.
- 28/0/3 if refresh does not drop the cluster. This happens if it is still TERMINATING when you plan (it is TERMINATED now), or if the provider does not drop it. The destroy of a terminated cluster is a no-op, so this is harmless.
- 28/0/1 if refresh also drops the scaling policy. This is unlikely given plans 5 to 9.
- Risk: the notes record that scholarchain-ro gets AccessDenied on `GetAutoTerminationPolicy` and `GetManagedScalingPolicy` when called directly. If the refresh of those two reads errors, plan.sh fails (exit 1) before any plan exists. Plans 5 to 9 refreshed the same state under scholarchain-ro and worked, so I expect it to work. If it fails, that is a `BLOCKED-ON` human result, not a counts surprise.

**IAM changes, to flag for review.** There are 4 creates and 0 destroys. plan.sh's IAM grep will list the 4 `aws_iam_` lines.
- `aws_iam_role.bulk_load`: a new role that Neptune assumes (rds.amazonaws.com, aws:SourceAccount condition).
- `aws_iam_role_policy.bulk_load`: `s3:GetObject` on the graph bucket, plus `s3:ListBucket` and `s3:GetBucketLocation`.
- `aws_iam_role_policy.reader[api role]`: an inline policy on the existing `api` task role, with neptune-db read actions scoped to the cluster resource ID.
- `aws_iam_role_policy.loader[loader role]`: an inline policy on the existing `loader` role, with neptune-db read, write, delete and loader-job actions scoped to the cluster resource ID.
- These are the same IAM resources as in the Phase 13 gate's p13-on plan, which code-reviewer reviewed. This is by source reading, because the gate log has no per-address listing.
- AWS also creates service-linked roles for Neptune or ECS if the account lacks them. That is outside Terraform and not shown in the plan.

**Stateful resources:**
- The only stateful create is `aws_neptune_cluster.this` (new, `skip_final_snapshot = true`, `deletion_protection = false` in course).
- No stateful destroy or replace is expected. The 2 or 3 destroys are the EMR security configuration, the scaling policy and possibly the cluster. None of them matches plan.sh's stateful regex (bucket, s3vectors, dynamodb, neptune cluster, secret, ecr).
- Any other destroy, replace or change would be unexplained and should stop the phase under AP3. That includes any change to a bucket, table, vector index, secret or ECR repository.

**Cost (hourly, estimates except Neptune).**

| Item | Cost |
|---|---|
| Neptune `db.t4g.medium` (confirmed price) | $0.093/h. Up to +$0.30/h T4g surcharge under sustained CPU, so the bulk load may add some. Storage and I/O are minor. |
| NAT gateway plus Elastic IP | About $0.05/h, already billing since analytics came on, plus $0.045/GB. |
| api Fargate task (0.5 vCPU, 1 GB) | About $0.025/h, 1 task, autoscaling max 2. |
| `worker-service` | Desired 0, so $0. |
| Cloud Map, API Gateway | Negligible. |
| EMR | Billing stops: the cluster is TERMINATED. |
| Total | About $0.17 to $0.19/h, up to about $0.47/h under the full Neptune surcharge. |

One-off Fargate tasks (loader 0.5 vCPU, worker 0.25 vCPU) cost cents.

## 3. Deploy command (runtime on, push, health smoke only)

```
SCHOLARCHAIN_RECORDS_DIR=/tmp/claude-1001/phase-14-records AWS_PROFILE=<admin profile> \
bash scripts/deploy.sh \
  --plan-record /tmp/claude-1001/phase-14-plans/p14-ap7-runtime-on-10.record \
  --approved-sha256 <plan-10 sha256> \
  --package-record /tmp/claude-1001/phase-14-records/package-record.json \
  --out-dir /tmp/claude-1001/phase-14-records \
  --smoke-health-only
```
- `SCHOLARCHAIN_STATE_BUCKET` must also be exported.
- `--package-record` and `--out-dir` default to `$SCHOLARCHAIN_RECORDS_DIR`, so both can be dropped if that variable is exported. They are listed explicitly here.
- Do not pass `--no-push`: it is refused for a runtime-on plan.
- Preflight checks deploy.sh makes, so the following must still be true:
  - Clean tree, with plan-record commit equal to HEAD 2f899a8e90c2.
  - Record `tree_*=clean`.
  - Approved sha256 equals the plan file's sha256.
  - Plan file not newer than its record, and record under 12 h old.
  - The package record has tag 2f899a8e90c2, `tree` clean and the same commit.
  - The local Docker image `scholarchain/services:2f899a8e90c2` has the id the package record names. Docker must have it.
  - Caller account matches the bootstrap state bucket.
- Sequence: push the image to the 3 ECR repositories (tags are immutable, so an existing tag is not pushed again), then re-hash the plan and `terraform apply` of the saved plan. Then it waits on the ECS services (`SCHOLARCHAIN_STABLE_TIMEOUT_SECONDS`, default 900), writes the record, and runs the health smoke.
- Health smoke (`smoke-test.sh --aws <api_endpoint> --health-only`, SigV4-signed with the active admin profile, no model call):
  - check 1: `GET /healthz` is 200
  - check 2: `GET /readyz` is 200
  - check 6: `POST /v1/query` with non-JSON gives 400 INVALID_JSON with a trace ID
  - It skips the query, evidence and idempotency checks (3 to 5).
- Exit codes: 0 PASS, 2 refused, 4 failed after a write began, 5 deployed and stable but the smoke failed.
- Records overwritten in `/tmp/claude-1001/phase-14-records`:
  - `deploy-record.json` is always overwritten (plan 9's). **Set it aside first.**
  - `smoke-record.json` is overwritten if it exists (set it aside if present).
  - `apply-p14-ap7-runtime-on-10.log` is new (named by the plan name), and `package-record.json` is only read.
  - The record's `apiUrl` and `cluster` fields are filled for the first time here.

## 4. Loader steps (AP7 step 7)

All in the human's shell with the admin profile exported (N8), and Terraform initialised (deploy.sh just ran `init`). Variables are assigned, never echoed, so no bucket name reaches the session.

```
cd infra/terraform/envs/course
CLUSTER="$(terraform output -raw ecs_cluster_name)"
FAMILY="$(terraform output -raw name_prefix)-loader"
SUBNETS="$(terraform output -json app_subnet_ids | jq -r 'join(",")')"
SG_LOADER="$(terraform output -json security_group_ids | jq -r .loader)"
GRAPH="$(terraform output -json bucket_names | jq -r .graph)"
cd ../../../..
GRAPH_RUN="$(jq -er '.runIdsFound | if length==1 then .[0] else error("not exactly one run") end' /tmp/claude-1001/phase-14-records/pipeline-record.json)"
MANIFEST="s3://${GRAPH}/graph/run=${GRAPH_RUN}/export/load-manifest.json"
```
- Output names, which exist in `envs/course/outputs.tf`: `ecs_cluster_name`, `name_prefix`, `app_subnet_ids`, `security_group_ids` (keys include `loader` and `worker`), `bucket_names` (key `graph`), `api_endpoint`.
- `GRAPH_RUN` comes from `pipeline-record.json` (`runIdsFound`) of the successful run. Check that the file is the successful run's record, not an older set-aside one.

Step 7a, `plan` (writes nothing, validates the manifest hashes and counts):
```
OV_PLAN="$(jq -nc --arg m "${MANIFEST}" '{containerOverrides:[{name:"loader",command:["plan","--manifest",$m]}]}')"
TASK_PLAN="$(aws ecs run-task --cluster "${CLUSTER}" --launch-type FARGATE --task-definition "${FAMILY}" \
  --network-configuration "awsvpcConfiguration={subnets=[${SUBNETS}],securityGroups=[${SG_LOADER}],assignPublicIp=DISABLED}" \
  --overrides "${OV_PLAN}" --query 'tasks[0].taskArn' --output text)"
```
Step 7b, `load`, only after the plan exits 0:
```
OV_LOAD="$(jq -nc --arg m "${MANIFEST}" '{containerOverrides:[{name:"loader",command:["load","--manifest",$m,"--stores","s3,dynamodb,neptune"]}]}')"
TASK_LOAD="$(aws ecs run-task ... same flags ... --overrides "${OV_LOAD}" --query 'tasks[0].taskArn' --output text)"
```
- If `taskArn` is `None`, run-task failed to place the task. Read `failures[]` before waiting.

Waiting and the exit code (the human, admin profile):
```
aws ecs wait tasks-stopped --cluster "${CLUSTER}" --tasks "${TASK_PLAN}"
aws ecs describe-tasks --cluster "${CLUSTER}" --tasks "${TASK_PLAN}" --query 'tasks[0].[lastStatus,stoppedReason,containers[0].exitCode,containers[0].reason]' --output text
```
- The README wraps the wait in `timeout 3600`, but the CLI waiter itself gives up after about 10 minutes (100 attempts at 6 s) with "Max attempts exceeded". A Neptune bulk load can take longer. If it does, that is not a task failure: repeat the wait, or poll `lastStatus` in `describe-tasks`.
- LoadMain exit codes: 0 ok (or nothing to do), 1 a stage failed or was refused, 2 bad arguments or an invalid manifest.

Logs, read-only with scholarchain-ro (I confirmed it can list log groups):
- Log group `/scholarchain-course/loader`, stream `loader/loader/<task id>`. The task id is the last segment of the task ARN.
```
aws logs get-log-events --log-group-name /scholarchain-course/loader --log-stream-name loader/loader/<task id> --limit 200 --query 'events[].message' --output text
```
- I did not check that `logs:GetLogEvents` is allowed for the ro profile, only `describe-log-groups`.
- The loader prints `plan` and `load` summaries, which may contain the bucket name. Keep the raw output out of the session (N2).

## 5. K1 embedding step (one worker run-task)

The units file must be in the graph bucket, not the rag bucket. The worker task role may `GetObject` only under `graph/run=*/export/`, and may `ListBucket` only on that prefix and the embedding prefix, in the graph bucket. A rag-bucket path would be AccessDenied.

```
UNITS="s3://${GRAPH}/graph/run=${GRAPH_RUN}/export/semantic-units/collaboration-community.jsonl"
SG_WORKER="$(terraform -chdir=infra/terraform/envs/course output -json security_group_ids | jq -r .worker)"
FAMILY_W="$(terraform -chdir=infra/terraform/envs/course output -raw name_prefix)-worker"
OV_EMB="$(jq -nc --arg u "${UNITS}" '{containerOverrides:[{name:"worker",command:["run","--units",$u]}]}')"
TASK_EMB="$(aws ecs run-task --cluster "${CLUSTER}" --launch-type FARGATE --task-definition "${FAMILY_W}" \
  --network-configuration "awsvpcConfiguration={subnets=[${SUBNETS}],securityGroups=[${SG_WORKER}],assignPublicIp=DISABLED}" \
  --overrides "${OV_EMB}" --query 'tasks[0].taskArn' --output text)"
```
- Then wait and read the exit code as above. Logs are in `/scholarchain-course/worker`, stream `worker/worker/<task id>`.
- EmbedMain exit codes: 0 done, 1 failure, 2 usage or key problem, 3 finished but some units were rejected (read the reject file named in the summary).
- The container name is `worker`. ECS injects `VOYAGE_API_KEY` from the secret. The call to Voyage goes out through the NAT on port 443.
- Bound: at most 500 units (`summarySplit.community`), within `embedding.maxTokensPerRun` (5,000,000).
- Only the community index gets vectors. The researcher-profile index stays empty (K1), so the smoke question about Radu Timofte's coauthors rests on graph facts, not vectors.

## 6. Differences from the README sequence, missing values, risks

- **No embedding step in the README.** The README AP7 sequence goes from step 7 (load) straight to step 8 (smoke). K1 inserts the embedding between them, as in your order.
- **Plan and record names.** The README uses `/tmp/scholarchain-plans/ap7-runtime-on.*` and the default records dir. Your names and dirs differ, so pass `--out-dir` to plan.sh and `--plan-record`, `--package-record` and `--out-dir` (or `SCHOLARCHAIN_RECORDS_DIR`) to deploy.sh.
- **README step 7 uses a for-loop with `break`.** I gave straight-line commands instead.
- **Values you do not have yet:**
  - the `<plan-10 sha256>` (from the plan)
  - `<admin profile>` and `SCHOLARCHAIN_STATE_BUCKET`
  - `GRAPH_RUN` (from the successful run's pipeline-record.json)
  - the loader and worker task ids (from run-task)
  - the api endpoint (from `terraform output -raw api_endpoint`)
- **Step 8 full smoke:** the README form is `smoke-test.sh --aws "$(terraform -chdir=infra/terraform/envs/course output -raw api_endpoint)"`. It needs `AWS_PROFILE=<admin profile>`, because scholarchain-ro is not known to hold `execute-api:Invoke`.

Risks:
1. **Neptune creation time.** About 10 to 20 minutes for the cluster plus instance. The apply holds until the instance is available. The apply timeout bound is 7200 s. The api service is created in parallel and its container health check is only the local `/healthz`. deploy.sh's 900 s stability wait covers the tasks, not Neptune.
2. **`/readyz` is unverified.** With empty tables and no data loaded, it may depend on Neptune or on stores. If it needs data, the health smoke fails (exit 5) even though the deploy is fine. That is the reason for `--smoke-health-only`, but I did not read the readiness code. The README also lists as unverified until the first apply: the API Gateway parameter mapping, the container health check (busybox wget), and run-task of the loader and worker with `main_class`.
3. **NAT is already billing and shared.** The api, loader and worker need it for ECR pulls and for Anthropic and Voyage. Neptune is in data subnets with no route out, reaching S3 only through the gateway endpoint (present). Neptune's bulk load from S3 and the loader's DynamoDB access therefore work via the gateway endpoints.
4. **K6, the API Gateway 25 s sync limit.** The api answers 202 with a job reference after 25 s (`SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS=25000`, under the 30 s integration limit). The full smoke follows a 202 for up to 90 s (`SCHOLARCHAIN_SMOKE_QUERY_WAIT_SECONDS`). A cold `db.t4g.medium` with a model call may exceed that, so consider raising it (for example 180) for step 8. Check the api task definition revision's environment after the deploy (K6 check).
5. **N1.** This is the first load, so N1 does not apply. But the RunLedger row (DynamoDB, not destroyed with the runtime) says the run is loaded. If runtime is turned off after smoke and on again later (Phase 15), the new empty Neptune cluster makes the loader refuse the run, with no easy way to reload. Per J13, N1 needs fixing before any reload on a recreated cluster. Do not retry a failed `load` after recreating Neptune. After a partial first load on the same cluster, a `load --reload` option exists (with `--confirm-no-neptune-job`), but I did not check its safety.
6. **Neptune surcharge.** Sustained CPU on `db.t4g.medium` triggers the T4g unlimited surcharge, up to about $0.30/h. This matters for the bulk load, not for idle time.
7. **Scaling policy refresh under scholarchain-ro** (see section 2): small risk of a plan failure, with precedent from plans 5 to 9 that it works.
8. **ECS wait limit** (section 4): the waiter's 10 minute cap is not the load's timeout.
9. **Plan staleness.** Any new commit, even in docs, invalidates the plan (HEAD moves) and the package record. The 12 h record age also applies.

ASSUMPTIONS:
- The Phase 14 HEAD tree equals the one at plan 9 apart from nothing, so the state machine needs no further update.
- The provider behaviour on a TERMINATED cluster (dropped from state) is from memory of the AWS provider and is supported by plans 5 to 9, not read from source here.
- `name_prefix` is `scholarchain-course`, inferred from the log group names.
- The `runIdsFound` field name comes from the README.

RISKS: see section 6. Counts are source-derived estimates and are not a substitute for the plan.

MANUAL ACTION REQUIRED (human):
1. Set aside `deploy-record.json` (and `smoke-record.json` if present) from `/tmp/claude-1001/phase-14-records` before the deploy.
2. Run plan 10 with the command above and report the plan's counts, IAM lines, replacements and sha256.
3. Run the deploy, loader and embedding commands with the admin profile.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none

NEXT GATE: human reads plan 10. Compare against 28/0/2 (range 28/0/1 to 28/0/3). Any change, replace or non-EMR destroy, or any stateful destroy, is unexplained and stops the phase (AP3). The 4 IAM creates are security-relevant. They duplicate the Phase 13 gate's reviewed plan, so use your judgement on whether code-reviewer needs to review them again. The human approves the sha256, then runs the deploy.

## Plan summary
Plan not run: read-only analysis only; terraform and plan.sh are excluded by this work order. Expected counts (source-derived): 28 to add, 0 to change, 2 to destroy (range 28/0/1 to 28/0/3). Checksum: none. Stateful replacements: none expected (Neptune cluster is a new create). IAM changes: 4 creates (Neptune bulk-load role and policy, two inline neptune-db policies on the existing api and loader roles), 0 destroys. High-cost resources: Neptune cluster and instance, NAT (already present), api ECS service. Hourly total about $0.17 to $0.19.

## Environment variables (names only)
`AWS_PROFILE`, `SCHOLARCHAIN_STATE_BUCKET`, `TF_VAR_budget_email`, `SCHOLARCHAIN_RECORDS_DIR`, `SCHOLARCHAIN_TF_TIMEOUT_SECONDS` (optional), `SCHOLARCHAIN_STABLE_TIMEOUT_SECONDS` (optional), `SCHOLARCHAIN_SMOKE_QUERY_WAIT_SECONDS` (optional), `SCHOLARCHAIN_MAX_PLAN_AGE_HOURS` (optional).

## Human approval points
- Reading and approving plan 10: counts, destroys, the 4 IAM creates, cost. The sha256 is typed into `--approved-sha256`.
- Running deploy.sh with the admin profile (image push and apply).
- Running the loader `plan`, then `load`, and the worker embedding run-task (AWS writes).
- Running the full smoke (spends model credits) in step 8.
- The Neptune and runtime teardown plan and approval after the smoke gate.

---
Orchestrator notes (not part of the agent's report):
- deploy-engineer's read of run 7 (`agent-report-deploy-engineer-run7-result.md`) found no `export/` prefix and
  no `semantic-units/*.jsonl` under the graph run: `load-manifest.json` is at the run root and the summaries are
  Parquet under `semantic-summaries/`. So the loader `MANIFEST` and the K1 `UNITS` paths in sections 4 and 5, and
  the worker IAM prefix `graph/run=*/export/`, are not yet confirmed against what the code writes. That question
  went to spark-engineer (read-only) before any loader or embedding command goes to the human.
- Plan 10 itself does not depend on that answer.
