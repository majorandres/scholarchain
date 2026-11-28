# Phase 15 — window 1 runbook (experiment A, 10k), 2026-11-26

Merged by the orchestrator from experiment-engineer's draft (L1) and the Phase 14 runbook. Every AWS write is yours, in a
plain shell. Report back at each step marked **report**. HEAD must stay ce13354 with a clean tree until the last EMR run
of Phase 15 has finished (decision W1-3 below).

## Decisions for this window (orchestrator, from experiment-engineer's flags)
- **W1-1. Two plans, not one.** The EMR cluster auto-terminates after 30 idle minutes; a combined plan would leave it
  idle through the 25-35 min Neptune create. Plan 1 = analytics on only (`--emr-core-nodes 2`); plan 2 = analytics OFF +
  runtime ON + db.r6g.large (the same apply terminates EMR, L11).
- **W1-2. Runtime off at the end of window 1, whatever the gap to window 2.** The runtime serves the smallest runId among
  the DatasetSnapshot vertices in Neptune (Runtime.scala:163-175). Window 2 must start on a fresh Neptune that holds only
  the B-4core run, or D, E and the demo could be served from A. This overrides L12's "keep the runtime on if window 2
  starts within about 3 h".
- **W1-3. No repo writes from package.sh until the last EMR run of the phase.** run-bounded-pipeline.sh and
  run-experiment.sh refuse a dirty tree (untracked files count) and need package tag = HEAD[:12]. Records, results and
  notes stay in /tmp until then. (docs/agent-runs/phase-15 is in .git/info/exclude, so the orchestrator's notes there do
  not dirty the tree.)
- **W1-4. A's retrieval check and the window-1 queries are human-run checks, not experiments** (no manifest covers them;
  L2), recorded like the Phase 14 smoke gate. A's L4 retrieval check must happen in this window (A-tagged vectors are
  visible only while A is served).

## 0. Setup, clock offset (L5)
```bash
cd ~/scholarchain
set -o pipefail
export SCHOLARCHAIN_STATE_BUCKET=<yours>  TF_VAR_budget_email=<yours>
R=/tmp/claude-1001/phase-15-records; P=/tmp/claude-1001/phase-15-plans; X=/tmp/claude-1001/phase-15-results
mkdir -p "$R" "$P" "$X"
git rev-parse HEAD; git status --short        # expect ce13354..., and no status output
{ date -u +%Y-%m-%dT%H:%M:%SZ; curl -sI "https://sts.us-east-1.amazonaws.com/" | grep -i '^date:'; date -u +%Y-%m-%dT%H:%M:%SZ; } \
  | tee "$R/clock-offset-w1.txt"
```
L11 is already checked for this window (cost-log.md: $13.85 typical, $15.45 worst, with tax, under $20).

## 1. Package and upload the jars (no cluster needed) — report
```bash
bash scripts/package.sh --out-dir "$R"; echo "package exit=$?"
jq '{commit, tag, tree}' "$R/package-record.json"
AWS_PROFILE=scholarchain bash scripts/run-bounded-pipeline.sh --upload-only \
  --package-record "$R/package-record.json" --out-dir "$R"; echo "upload exit=$?"
RAW="$(terraform -chdir=infra/terraform/envs/course output -json bucket_names | jq -r .raw)"
AWS_PROFILE=scholarchain aws s3 cp "s3://${RAW}/raw/dblp/dblp.xml.2026-11-01/subsets/tier-tiny/dblp-tier-tiny.xml.bz2" - | sha256sum
```
Expect `package exit=0` (tree clean, tag ce133547e453), `upload exit=0`, and sha256
a37c46b7416cf047568051b4ebbe3dfbb14d95e8284cf0090f1c2a217fdc8739. Stop on anything else. Do not repackage or commit
until the B runs are done (W1-3).

## 2. Plan 1: EMR on, pinned at 2 core nodes — report sha256 and counts
```bash
AWS_PROFILE=scholarchain-ro bash scripts/plan.sh --analytics on --runtime off --emr-core-nodes 2 \
  --emr-primary-type m5.xlarge --name p15-w1-analytics-on --out-dir "$P" --require-clean
```
Expect creates only: the EMR module (security configuration, cluster, managed scaling policy) and the NAT gateway, its
EIP and the app egress route (Phase 14's first analytics-on plan was 6 to add); 0 change, 0 destroy; record
`emr_core_nodes=2`. Send me the sha256 and counts; I check the action lines and route deploy-engineer's preflight, then:
```bash
AWS_PROFILE=scholarchain bash scripts/deploy.sh --plan-record "$P/p15-w1-analytics-on.record" \
  --approved-sha256 <sha256> --package-record "$R/package-record.json" --out-dir "$R" --no-push \
  2>&1 | tee "$R/deploy-stdout-p15-w1-analytics-on.log"; echo "deploy exit=$?"
export SCHOLARCHAIN_EMR_CLUSTER_ID="$(terraform -chdir=infra/terraform/envs/course output -raw emr_cluster_id)"
AWS_PROFILE=scholarchain-ro aws emr describe-cluster --cluster-id "$SCHOLARCHAIN_EMR_CLUSTER_ID" --query 'Cluster.Status.State' --output text
AWS_PROFILE=scholarchain-ro aws emr get-managed-scaling-policy --cluster-id "$SCHOLARCHAIN_EMR_CLUSTER_ID" --query 'ManagedScalingPolicy.ComputeLimits' --output json
AWS_PROFILE=scholarchain-ro aws emr describe-cluster --cluster-id "$SCHOLARCHAIN_EMR_CLUSTER_ID" \
  --query 'Cluster.InstanceGroups[].{type:InstanceGroupType,requested:RequestedInstanceCount,running:RunningInstanceCount}' --output json
# (corrected 2026-11-26: the installed CLI has no `emr list-instance-groups`; deploy-engineer preflight toggles-off-1)
# SUPERSEDED for the fixed-size runs by W1-K1: there is no managed-scaling policy; the step is re-issued after the fix.
```
Expect deploy exit 0; WAITING; the policy minimum 2 and maximum 2 (this is the first live test of the pinned policy: if
EMR rejected min = max, the apply fails at the policy, so stop and send me the output); MASTER 1, CORE 2, no TASK group.
Never set SCHOLARCHAIN_EXP_SET_SCALING. Go straight to step 3: the idle timer is 30 minutes.

## 3. Experiment A — report `exp-a exit`, the run folder and the pipeline-record fields
```bash
export AWS_PROFILE=scholarchain SCHOLARCHAIN_PACKAGE_RECORD="$R/package-record.json" \
  SCHOLARCHAIN_EXP_EMR_NODE_HOURLY=0.24 SCHOLARCHAIN_EXPERIMENT_RESULTS_DIR="$X"
bash scripts/run-experiment.sh --manifest experiments/manifests/exp-a-baseline.json --check-only
bash scripts/run-experiment.sh --manifest experiments/manifests/exp-a-baseline.json --approved-ceiling-usd 2 \
  2>&1 | tee "$R/exp-a-stdout.log"; echo "exp-a exit=$?"
RUN="$(ls -d "$X"/exp-a-baseline/run-* | tail -1)"; echo "$RUN"
jq '{finalState, profile, slice, runIdsFound, runIdsWithoutPhase6Manifest, commit}' "$RUN/metrics/pipeline/pipeline-record.json"
GRAPH_RUN="$(jq -r '.runIdsFound[0]' "$RUN/metrics/pipeline/pipeline-record.json")"; echo "$GRAPH_RUN"
```
- The runner starts the pipeline itself (do not run run-bounded-pipeline.sh separately). Estimate 25-30 min of pipeline
  (unmeasured for 10k works); cap 5400 s.
- Expect exit 0, finalState SUCCEEDED, exactly one runIdsFound, runIdsWithoutPhase6Manifest empty.
- Exit 4 (FAILED, TIMED_OUT or cap): stop and send the last 50 lines; a failed run is a result and is not retried in this
  window without a decision.
- While the pipeline runs, make plan 2 (step 5): a plan is read-only.

## 4. Read-only collection (experiment-engineer), then EMR off at once
When you report exp-a exit 0, I route experiment-engineer's read-only collection (Step Functions history, EMR steps and
times, CloudWatch YARN series, export report, clock offset) into a folder outside the repo. You then apply plan 2 right
away: it terminates EMR (L11) and turns the runtime on.

## 5. Plan 2: EMR off, runtime on with db.r6g.large — report sha256 and counts
```bash
AWS_PROFILE=scholarchain-ro bash scripts/plan.sh --analytics off --runtime on --neptune-instance-class db.r6g.large \
  --name p15-w1-runtime-on --out-dir "$P" --require-clean
```
Expect: the EMR cluster, its scaling policy and security configuration destroyed; the Neptune module (writer
`instance_class = "db.r6g.large"`) and runtime_compute created (about 28 to add); the NAT stays (no network change);
record `neptune_instance_class=db.r6g.large`. Send me the sha256 and counts; after my check and the preflight:
```bash
AWS_PROFILE=scholarchain bash scripts/deploy.sh --plan-record "$P/p15-w1-runtime-on.record" \
  --approved-sha256 <sha256> --package-record "$R/package-record.json" --out-dir "$R" --smoke-health-only \
  2>&1 | tee "$R/deploy-stdout-p15-w1-runtime-on.log"; echo "deploy exit=$?"
```
Expect about 25-35 min and `deploy exit=5` (readyz 503 GRAPH_UNAVAILABLE, empty Neptune; checks 1 and 6 pass). Do not run
the rollback hint. Neptune bills from here ($0.3287/h plus NAT and Fargate).

## 6. Variables, loader, embed — report each
```bash
export AWS_PROFILE=scholarchain
TF=infra/terraform/envs/course
CLUSTER="$(terraform -chdir=$TF output -raw ecs_cluster_name)"
PREFIX="$(terraform -chdir=$TF output -raw name_prefix)"
SUBNETS="$(terraform -chdir=$TF output -json app_subnet_ids | jq -r 'join(",")')"
SG_L="$(terraform -chdir=$TF output -json security_group_ids | jq -r .loader)"
SG_W="$(terraform -chdir=$TF output -json security_group_ids | jq -r .worker)"
GRAPH="$(terraform -chdir=$TF output -json bucket_names | jq -r .graph)"
API="$(terraform -chdir=$TF output -raw api_endpoint)"
MANIFEST="s3://${GRAPH}/graph/run=${GRAPH_RUN}/load-manifest.json"
UNITS="s3://${GRAPH}/graph/run=${GRAPH_RUN}/export/semantic-units/paper-abstract.jsonl"
run_task() {
  local t; t="$(aws ecs run-task --cluster "$CLUSTER" --launch-type FARGATE --task-definition "$1" \
    --network-configuration "awsvpcConfiguration={subnets=[${SUBNETS}],securityGroups=[$2],assignPublicIp=DISABLED}" \
    --overrides "$3" --query 'tasks[0].taskArn' --output text)"
  # (2026-11-26, the human's guard) stop at once when run-task started nothing, instead of polling while Neptune bills;
  # print only the short task ID (the ARN carries the account number)
  if [ -z "$t" ] || [ "$t" = "None" ]; then echo "run-task started no task (got '${t}'): stopping" >&2; return 1; fi
  echo "task ${t##*/}"
  until [ "$(aws ecs describe-tasks --cluster "$CLUSTER" --tasks "$t" --query 'tasks[0].lastStatus' --output text)" = STOPPED ]; do sleep 60; done
  aws ecs describe-tasks --cluster "$CLUSTER" --tasks "$t" --query 'tasks[0].[stoppedReason,containers[0].exitCode]' --output text
}
logs() {
  local lg; lg="$(aws ecs describe-task-definition --task-definition "$1" \
    --query 'taskDefinition.containerDefinitions[0].logConfiguration.options."awslogs-group"' --output text)"
  aws logs tail "$lg" --since 3h --format short | sed -e "s/${GRAPH}/<graph>/g" -e 's/[0-9]\{12\}/<account-id>/g'
  # (2026-11-26 revision: 3 h window for a long load; account numbers masked as well)
}
```
**Loader** (fresh run ID: plain `load`, no `--reload`, no `--confirm-no-neptune-job`):
```bash
OV="$(jq -nc --arg m "$MANIFEST" '{containerOverrides:[{name:"loader",
  command:["load","--manifest",$m,"--stores","s3,dynamodb,neptune"],
  environment:[{name:"SCHOLARCHAIN_NEPTUNE_LOAD_TIMEOUT_SECONDS",value:"10800"}]}]}')"
run_task "${PREFIX}-loader" "$SG_L" "$OV"
logs "${PREFIX}-loader" | grep -E 'manifest ok|load#|verification|REFUSED|FAILED|failed:|timed out'
bash scripts/smoke-test.sh --aws "$API" --health-only; echo "health exit=$?"
```
Expect exit 0; vertices, edges and verify LOADED; verification failures 0; health exit 0 (readyz 200). Stop on REFUSED,
StartLoaderJob failed, timed out, parse/insert errors or OUT_OF_MEMORY.

**A embed** (paper-abstract, `--max-units 2000`, manifest vectorBudget):
```bash
aws s3 cp "$UNITS" - | wc -l        # units in A's file; fewer than 2000 means the run completes without the cap
OV="$(jq -nc --arg u "$UNITS" '{containerOverrides:[{name:"worker",command:["run","--units",$u,"--max-units","2000"]}]}')"
run_task "${PREFIX}-worker" "$SG_W" "$OV"
logs "${PREFIX}-worker" | grep -E 'maxUnits=|notReached=|unitCapOnly|stopReason|furtherStops|embedded|written|skipped|rejected|failedUnits|tokens|result:' | tail -30
```
Read the summary, not the exit code: capped = exit 0, unitCapOnly=true, notReached>0, stopReason "unit cap reached:
maxUnits=2000"; complete = exit 0, notReached=0 (if the file has fewer than 2,000 lines); 3 = rejects; 1 = failure.
Send me the summary lines. Then count A's vectors read-only (index names carry `-v1`; the CLI follows pagination
itself; filter on metadata.runId client-side):
```bash
VB="$(AWS_PROFILE=scholarchain-ro aws s3vectors list-vector-buckets --query 'vectorBuckets[0].vectorBucketName' --output text)"
AWS_PROFILE=scholarchain-ro aws s3vectors list-vectors --vector-bucket-name "$VB" --index-name paper-abstract-v1 \
  --return-metadata --output json \
  | jq --arg r "$(echo "$GRAPH_RUN" | sed 's/^sc-run-v1-/sc-run:v1:/')" '{total: (.vectors|length), runIds: ([.vectors[].metadata.runId] | unique), forGraphRun: ([.vectors[] | select(.metadata.runId == $r)] | length)}'
```
Expect total = written, one runId, forGraphRun = total (if forGraphRun is 0, the runId format differs from
GRAPH_RUN: send me both).

## 7. Smoke gate and A's retrieval check — report
```bash
aws s3 cp "$UNITS" - | head -n 3 | jq -r '[.fields.title, (.fields.authors[0].displayName // "")] | @tsv'
# write one question about an embedded paper or its first author to $R/a-questions.txt
SCHOLARCHAIN_SMOKE_QUERY_WAIT_SECONDS=180 bash scripts/smoke-test.sh --aws "$API" \
  --question "<question about a researcher in A>" --out-dir "$R/smoke-p15-w1"; echo "smoke exit=$?"
for M in vector fused; do
  bash load-tests/load-client.sh --aws "$API" --concurrency 1 --duration 120 --max-requests 3 --retrieval-mode "$M" \
    --questions-file "$R/a-questions.txt" --out-dir "$R/a-retrieval-$M"
done
bash load-tests/summarize-load.sh "$R"/a-retrieval-vector "$R"/a-retrieval-fused
```
The field names in the first command are read from the code, not from a real file; if jq prints nulls, send me the first
line's keys. Expect smoke exit 0 and HTTP 200 answers. About 7 to 10 model calls in total, a few cents.

## 8. End of window 1 — report
1. Send me the results; experiment-engineer reads the audit records and vector counts read-only.
2. Toggles off (W1-2): `plan.sh --analytics off --runtime off --name p15-w1-toggles-off --out-dir "$P" --require-clean`;
   expect destroys only (Neptune, runtime_compute, NAT, EIP, route); I check, preflight, then deploy with `--no-push`.
3. Billed total later (L11 for window 2). archive-evidence.sh for window 1 can wait until after the last EMR run (W1-3);
   DynamoDB and S3 persist.

Estimate (pre-tax): about $1.3 to $1.8 for the window.
