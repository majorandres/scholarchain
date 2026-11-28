# Phase 15, window 1: experiment A command lines (draft by experiment-engineer, 2026-11-26)

Draft only. Nothing here was run except `run-experiment.sh --check-only` on exp-a-baseline.json (PASS at HEAD ce13354,
approvedCommit 3a15d71, ceiling 2 USD, cap 5400 s). The human runs every AWS write in a plain shell. Values the human
reads at run time are written as `<...>`. No bucket name or account number appears here.

## FLAGS first (things that conflict with the manifests or L1 to L14, or that the plan did not know)

F1. ONE combined plan (analytics on + runtime on) argues against itself: the EMR cluster has `idle_timeout` of 1800 s
    (infra/terraform/modules/emr/main.tf:48-53). The same apply creates Neptune db.r6g.large, which took 25 to 35 min in
    Phase 14 (runbook-2026-11-25.md step 3). The cluster is ready after about 5 to 10 min and then idles through the rest of
    the apply, so it is likely to be 20 to 28 min idle when the apply returns, and EMR would terminate itself at 30 min idle
    before the pipeline starts (the pipeline then refuses: cluster not WAITING/RUNNING). It also bills EMR idle
    (about $0.83 per hour) and Neptune/NAT/Fargate during the pipeline (about $0.43 per hour for about 1 h), which L11/L12
    (EMR off when no step runs) discourage. RECOMMENDED instead (Phase 14 pattern, same total time):
      plan 1 = analytics on, runtime off, `--emr-core-nodes 2`  (about 8 min apply, no image push);
      plan 2 = analytics OFF + runtime ON + `--neptune-instance-class db.r6g.large`  (this single apply terminates the
               EMR cluster and creates Neptune, so "cluster termination right after the pipeline" and "runtime on" are one
               deploy).
    If you still want one plan: do EVERYTHING else first (package, jar upload, tier-tiny sha check, --check-only), apply,
    and start run-experiment within a minute of the apply returning; check the cluster is still WAITING first. I cannot
    change the idle timeout (Terraform, not mine). I recommend not doing it.

F2. The runtime's SERVED RUN is the smallest runId among the DatasetSnapshot vertices in Neptune:
    `snaps.sortBy(_.runId).headOption` (modules/rag/src/main/scala/org/scholarchain/rag/Runtime.scala:163-175). So:
    - Window 1 (fresh r6g Neptune holding only A): A is served, A-tagged vectors are visible (restrictSemanticToRun = true).
    - Window 2 MUST start on a FRESH Neptune holding only B-4core. If the runtime stays on between windows and B is loaded
      next to A, the served run is whichever runId sorts first, possibly A, and B's window-2 queries (D, E, demo) would
      be served from A (and B-tagged vectors would be invisible). This contradicts L12's "runtime off unless window 2 starts
      within about 3 h": the runtime must go OFF at the end of window 1 whatever the gap (the toggles-off plan destroys the
      Neptune cluster; DynamoDB, S3 and S3 Vectors keep their data), or Neptune must be emptied, which no script does.

F3. The tree must stay CLEAN from package.sh until the last EMR run has finished (run-bounded-pipeline.sh refuses a dirty
    tree, requires the package tag to equal HEAD[:12], and run-experiment.sh requires a clean tree). Untracked files count.
    So no repo write by anyone in that period: not docs/agent-runs notes, not cost-log edits, not results copied under
    experiments/results. Keep notes in /tmp until A (and later both B runs) are done. This also means L6's
    `experiments/results/phase-15/...` copy happens after the last EMR run, not per run.

F4. No manifest covers A's L4 retrieval check or the window-1 queries (they are not experiment runs). Under L2 only committed
    manifests run; I treat them like the Phase 14 smoke gate (human-run checks, results recorded in the report, not
    experiments). If you want them as an experiment, they need a committed manifest first (cannot be added after the commit
    without a new commit and a new approvedCommit step).

F5. The default smoke question (Radu Timofte's coauthors) may not be in tier-tiny (a 10,000-work sample of 2024). Use
    `--question` with a researcher from A's own data (section 6), or smoke check 3 can fail for a data reason.

F6. Unverified: that `scholarchain-ro` may read the graph bucket, call Step Functions get-execution-history and CloudWatch
    get-metric-data (the Phase 14 monitors used some of these; the graph-bucket read I did not confirm). If a read is denied
    I will say so, not work around it.

F7. Expected A numbers are estimates, not measurements: pipeline about 25 to 30 min, run folder total about 35 to 45 min;
    estimate $0.55, ceiling $2.00 (raised and approved). A's exports stage output size for 10,000 works is unmeasured.

## 0. Setup, clock offset (L5) and cost gate (same shell for everything below)

```bash
cd ~/scholarchain
set -o pipefail
export SCHOLARCHAIN_STATE_BUCKET=<read it, never print it>
export TF_VAR_budget_email=<read it>
R=/tmp/claude-1001/phase-15-records
P=/tmp/claude-1001/phase-15-plans
X=/tmp/claude-1001/phase-15-results
mkdir -p "$R" "$P" "$X"
git rev-parse HEAD; git status --short        # expect ce13354..., and NO output from status
# L5: host clock against an AWS response Date header (three lines, saved outside the repo)
{ date -u +%Y-%m-%dT%H:%M:%SZ; curl -sI "https://sts.<region>.amazonaws.com/" | grep -i '^date:'; date -u +%Y-%m-%dT%H:%M:%SZ; } \
  | tee "$R/clock-offset-w1.txt"
```
The offset is Date minus the midpoint of the two host times (resolution 1 s). Repeat at the start of window 2. Also:
read the billed total (L11) and report it; the orchestrator's check is already in cost-log.md.

## 1. Package at HEAD ce13354 and the upload (needs no cluster)

```bash
bash scripts/package.sh --out-dir "$R"; echo "package exit=$?"
jq '{commit, tag, tree}' "$R/package-record.json"
AWS_PROFILE=scholarchain bash scripts/run-bounded-pipeline.sh --upload-only \
  --package-record "$R/package-record.json" --out-dir "$R"; echo "upload exit=$?"
jq . "$R/upload-record.json" | head -30
```
- Expect `package exit=0` (about 5 to 10 min), `tree` "clean", `tag` the first 12 characters of
  ce13354 (git rev-parse --short=12 HEAD), then `upload exit=0`: three jars and two wrappers under `jars/<tag>/` and
  `wrappers/<tag>/` in the artifacts bucket (an object already there with the same size is skipped). This is the
  "upload jars and wrappers" step of the Phase 14 AP7 sequence (infra README, "Phase 14 AP7 command sequence", step 4;
  docs/runbook.md section 3.3); the script header says --upload-only needs no cluster.
- `SCHOLARCHAIN_PACKAGE_RECORD` for the runner is `$R/package-record.json`. Do NOT repackage and do NOT commit
  until A (and the B runs) are finished (F3).
- Stop on any exit other than 0.

Verify the tier-tiny object (the manifest's sha, read back; ContentLength 1809697 you already saw):
```bash
RAW="$(terraform -chdir=infra/terraform/envs/course output -json bucket_names | jq -r .raw)"
AWS_PROFILE=scholarchain aws s3 cp "s3://${RAW}/raw/dblp/dblp.xml.2026-11-01/subsets/tier-tiny/dblp-tier-tiny.xml.bz2" - | sha256sum
```
Expect `a37c46b7416cf047568051b4ebbe3dfbb14d95e8284cf0090f1c2a217fdc8739`. (The pipeline record does not hold the slice
checksum, so this is the only check; write the result in your notes.) Do not print the bucket name.

## 2. EMR on, fixed 2 core nodes (plan 1, recommended; see F1)

```bash
AWS_PROFILE=scholarchain-ro bash scripts/plan.sh --analytics on --runtime off --emr-core-nodes 2 \
  --emr-primary-type m5.xlarge --name p15-w1-analytics-on --out-dir "$P" --require-clean
```
Approve only if: the record shows `emr_core_nodes=2` and `emr_primary_instance_type=m5.xlarge`; the plan creates the EMR
module (and the NAT gateway) with 0 destroys and 0 replacements; nothing stateful beyond that; no IAM change you do not
expect. Send me the sha256 and counts if you want them checked. Then:
```bash
AWS_PROFILE=scholarchain bash scripts/deploy.sh --plan-record "$P/p15-w1-analytics-on.record" \
  --approved-sha256 <sha256 plan.sh printed> --package-record "$R/package-record.json" --out-dir "$R" --no-push \
  2>&1 | tee "$R/deploy-stdout-p15-w1-analytics-on.log"; echo "deploy exit=$?"
```
Expect exit 0 after about 8 to 12 min (cluster WAITING). Then, read-only (profile `scholarchain-ro` can do these):
```bash
export SCHOLARCHAIN_EMR_CLUSTER_ID="$(terraform -chdir=infra/terraform/envs/course output -raw emr_cluster_id)"
AWS_PROFILE=scholarchain-ro aws emr describe-cluster --cluster-id "$SCHOLARCHAIN_EMR_CLUSTER_ID" --query 'Cluster.Status.State' --output text
AWS_PROFILE=scholarchain-ro aws emr get-managed-scaling-policy --cluster-id "$SCHOLARCHAIN_EMR_CLUSTER_ID" \
  --query 'ManagedScalingPolicy.ComputeLimits' --output json
AWS_PROFILE=scholarchain-ro aws emr list-instance-groups --cluster-id "$SCHOLARCHAIN_EMR_CLUSTER_ID" \
  --query 'InstanceGroups[].{type:InstanceGroupType,requested:RequestedInstanceCount,running:RunningInstanceCount,state:Status.State}' --output json
```
Expect WAITING; the policy minimum 2 and maximum 2 (the runner refuses any other pair, and then it would need
SCHOLARCHAIN_EXP_SET_SCALING=yes, an AWS write outside Terraform: do not do that, replan instead); MASTER 1, CORE 2, no
TASK group. Start the experiment at once: the idle timer is 30 min. Do not run the runtime plan yet.

## 3. Experiment A through run-experiment.sh

```bash
export AWS_PROFILE=scholarchain
export SCHOLARCHAIN_PACKAGE_RECORD="$R/package-record.json"
export SCHOLARCHAIN_EXP_EMR_NODE_HOURLY=0.24
export SCHOLARCHAIN_EXPERIMENT_RESULTS_DIR="$X"
# SCHOLARCHAIN_EMR_CLUSTER_ID and SCHOLARCHAIN_STATE_BUCKET are already exported above
bash scripts/run-experiment.sh --manifest experiments/manifests/exp-a-baseline.json --check-only
bash scripts/run-experiment.sh --manifest experiments/manifests/exp-a-baseline.json --approved-ceiling-usd 2 \
  2>&1 | tee "$R/exp-a-stdout.log"; echo "exp-a exit=$?"
```
- `--check-only` (I ran it): "RESULT: PASS manifest ... is committed, unchanged and valid", experiment=exp-a-baseline
  approvedCommit=3a15d71..., costEstimateUsd=0.55, costHardCeilingUsd=2, durationCapSeconds=5400.
- Do NOT set SCHOLARCHAIN_EXP_SET_SCALING: the live policy is already 2..2, so the runner makes no put. The run makes no
  AWS write of its own other than starting the Step Functions execution (run-bounded-pipeline.sh).
- The runner starts run-bounded-pipeline.sh itself (profile dblp-only, slice tier-tiny, run label
  `exp-a-baseline-<commit12>-<UTC>`); you do NOT run run-bounded-pipeline.sh separately for A. Its timeout is 4800 s
  (cap 5400 minus 600) with --stop-on-timeout.
- Expect about 25 to 30 min of pipeline (estimate; unmeasured for 10k works), 11 steps; the runner samples EMR capacity
  every 30 s. Exit 0 = pipeline SUCCEEDED. Exit 4 = pipeline FAILED/TIMED_OUT or the cap hit: STOP, send me the last
  50 lines and the run folder name; a failed run is a result and is not retried inside this window without a decision.
- Outputs: `$X/exp-a-baseline/run-<UTC>-ce133547e453/` with `run-record.json` and `metrics/`: context.json,
  scaling-policy-before.json, scaling-policy-after.json, pipeline/ (pipeline-record.json and more), emr-capacity-samples.jsonl,
  emr-steps.json, emr-cloudwatch.json, cost-inputs.json.
- Find A's graph run ID (read-only):
```bash
RUN="$(ls -d "$X"/exp-a-baseline/run-* | tail -1)"; echo "$RUN"
jq '{finalState, profile, slice, runIdsFound, runIdsWithoutPhase6Manifest, commit}' "$RUN/metrics/pipeline/pipeline-record.json"
GRAPH_RUN="$(jq -r '.runIdsFound[0]' "$RUN/metrics/pipeline/pipeline-record.json")"; echo "$GRAPH_RUN"
```
  `finalState` SUCCEEDED, `runIdsFound` exactly one entry (looks like sc-run-v1-<64 hex>), `runIdsWithoutPhase6Manifest`
  empty (a listed run was not exported: do not load it). Check `export/export-report.json` of that run before the loader:
  `allInvariantsHold` true, `notExported` and `export.mentions.*` as in the Phase 14 runs (infra README step 5).
  Also record `export.units.total` and the line count of `export/semantic-units/paper-abstract.jsonl` (unmeasured for
  tier-tiny; run 8 had 4,000 for tier-small) with `aws s3 cp ... - | wc -l`.
- Tell me when exp-a exits; I then collect (section 4).

## 4. After the run: my read-only collection (L3/A3, L5), then EMR off

The human reports "exp-a exit=0" and the run folder. I collect, with `scholarchain-ro`, into a NEW folder outside the repo
(`/tmp/claude-1001/phase-15-results/exp-a-baseline-extra/` with SHA256SUMS, read-only; raw never edited):
1. Step Functions per-stage times: `aws stepfunctions get-execution-history --execution-arn <from pipeline-record
   executionName and the state machine ARN> --output json` (state entered/exited events with timestamps), and
   `describe-execution`.
2. EMR: `aws emr list-steps --cluster-id ... --output json` and `describe-step` per step (start, end, state), the
   cluster `describe-cluster` (create, ready, end times), `list-instance-groups`.
3. CloudWatch `get-metric-data` (AWS/ElasticMapReduce, ClusterId dimension) for the run window, period 60 s: YARNMemoryAvailablePercentage,
   ContainerPending, ContainerAllocated, AppsRunning, MemoryTotalMB, TotalNodesRunning/Requested, CoreNodesRunning,
   HDFSUtilization, IsIdle. (The runner's emr-cloudwatch.json is the primary; mine adds the YARN series.)
4. S3 sizes of the run's output prefixes (`aws s3 ls --summarize` on hadoop/resolved/graph prefixes) if the ro profile
   may read them (F6), and the run's `export/export-report.json` fields.
5. cost-inputs.json (already by the runner): node-hours x 0.24; labelled ESTIMATED; Cost Explorer later.
6. Clock offset note from section 0.
Derived tables and plots come later from these raw files by scripts (not now).

THEN EMR off (human), as soon as the exports check is done: this is the next plan (section 5, plan 2), which sets
analytics OFF and runtime ON in one apply, so the cluster terminates in that apply (L11: EMR off when no step runs).
Do not leave the cluster idle while you prepare plan 2: plan it BEFORE the pipeline finishes if you can (a plan is read-only
and the analytics-on state is already known), then apply right after the exports check.

## 5. Runtime on with db.r6g.large (plan 2), then the loader for A

```bash
AWS_PROFILE=scholarchain-ro bash scripts/plan.sh --analytics off --runtime on --neptune-instance-class db.r6g.large \
  --name p15-w1-runtime-on --out-dir "$P" --require-clean
```
Approve only if: EMR module destroyed (the cluster only), Neptune writer `db.r6g.large`, record
`neptune_instance_class=db.r6g.large`, the Phase 14 pattern of creates for runtime_compute/Neptune/network (about 31 adds,
see runbook-2026-11-25.md step 2) and 1 EMR destroy set; no replacement of stateful data buckets or tables. Then:
```bash
AWS_PROFILE=scholarchain bash scripts/deploy.sh --plan-record "$P/p15-w1-runtime-on.record" \
  --approved-sha256 <sha256> --package-record "$R/package-record.json" --out-dir "$R" --smoke-health-only \
  2>&1 | tee "$R/deploy-stdout-p15-w1-runtime-on.log"; echo "deploy exit=$?"
```
Expect about 25 to 35 min (image push, Neptune create, ECS stability) and `deploy exit=5` (DEPLOYED-SMOKE-FAILED):
`/readyz` 503 GRAPH_UNAVAILABLE because Neptune is empty; checks 1 and 6 pass; do not run the rollback hint. Stop on any
other exit or if check 1 or 6 fails. Neptune bills from here (db.r6g.large $0.3287 per hour plus NAT and Fargate).

Variables for the next steps (as runbook-2026-11-25.md step 4; same shell, admin profile):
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
# run_task FAMILY SG OVERRIDES and logs FAMILY: the two functions of runbook-2026-11-25.md step 4, unchanged
```
Loader (fresh run ID, so a plain `load`, NO `--reload`, NO `--confirm-no-neptune-job`):
```bash
OV="$(jq -nc --arg m "$MANIFEST" '{containerOverrides:[{name:"loader",command:["plan","--manifest",$m]}]}')"
run_task "${PREFIX}-loader" "$SG_L" "$OV"       # optional dry plan first: expect exit 0
OV="$(jq -nc --arg m "$MANIFEST" '{containerOverrides:[{name:"loader",
  command:["load","--manifest",$m,"--stores","s3,dynamodb,neptune"],
  environment:[{name:"SCHOLARCHAIN_NEPTUNE_LOAD_TIMEOUT_SECONDS",value:"10800"}]}]}')"
run_task "${PREFIX}-loader" "$SG_L" "$OV"
logs "${PREFIX}-loader" | grep -E 'manifest ok|load#|verification|REFUSED|FAILED|failed:|timed out'
```
- Expect exit 0 and `load#neptune#vertices ... LOADED`, `load#neptune#edges ... LOADED`, `verification: counts ... failures 0`,
  `load#neptune#verify: LOADED`. Duration: unmeasured for 10k works (Phase 14's 56k load took 30 to 90 min planned); this is
  smaller, I guess 10 to 40 min.
- Stop on REFUSED, StartLoaderJob failed, timed out, any parse/datatype/insert errors, OUT_OF_MEMORY. Send the lines.
- `bash scripts/smoke-test.sh --aws "$API" --health-only; echo "smoke exit=$?"` expect 0 (readyz 200 now that A's
  DatasetSnapshot exists).

### A embed (paper-abstract units, 2,000 cap; manifest vectorBudget)
```bash
OV="$(jq -nc --arg u "$UNITS" '{containerOverrides:[{name:"worker",command:["run","--units",$u,"--max-units","2000"]}]}')"
run_task "${PREFIX}-worker" "$SG_W" "$OV"
logs "${PREFIX}-worker" | grep -E 'maxUnits=|notReached=|unitCapOnly|stopReason|embedded|written|skipped|rejected|failedUnits|tokens|chunkManifest:|rejectedVectors' | tail -30
```
- The units file is `export/semantic-units/paper-abstract.jsonl` of A's run (single index, so the budget is deterministic:
  the first 2,000 valid lines in file order). The cap counts units sent to Voyage; skipped (none on a first run) and rejected
  units do not count.
- Read the SUMMARY, not the exit code (manifest resultRule): exit 0 with `unitCapOnly=true` and `notReached > 0` and a
  `stopReason=unit cap reached: maxUnits=2000 ...` = capped (expected only if the file has more than 2,000 units); exit 0 with
  `notReached=0` and no stopReason = complete (expected if the tier-tiny file has fewer than 2,000 lines); exit 3 = rejects (report
  rejected/skipped/written); exit 1 = failure; exit 2 = usage (a missing `--max-units`). Record maxUnits, notReached,
  unitCapOnly, embedded, written, skipped, rejected, failedUnits, tokens. They count toward the 10,000 (A is allotted 2,000;
  500 were used in Phase 14).
- A-tagged vectors are visible only while A is the served run (F2); A's retrieval check is therefore HERE, in window 1.

## 6. A's L4 retrieval check and the window-1 queries (human-run, not manifests: F4)

How the runtime picks the run: Runtime.scala:163-175, the smallest runId among DatasetSnapshot vertices; with a fresh Neptune
holding only A, A is served; semantic retrieval is restricted to vectors tagged with that run (restrictSemanticToRun =
true, SemanticStage.scala:108-110, scholarchain-defaults.conf:167).

1. Pick a question from A's own data (read-only, no model call):
```bash
aws s3 cp "$UNITS" - | head -n 3 | jq -r '[.fields.title, (.fields.authors[0].displayName // "")] | @tsv'
```
   (field names from SemanticUnits.paperUnits; unverified against a real file.) Make a one-line questions file at
   `/tmp/claude-1001/phase-15-records/a-questions.txt` with a question about one embedded paper or its first author.
2. The full smoke gate for window 1 (one model call; Phase 14 smoke checks 1 to 6):
```bash
SCHOLARCHAIN_SMOKE_QUERY_WAIT_SECONDS=180 bash scripts/smoke-test.sh --aws "$API" --question "<question about a researcher in A>" \
  --out-dir "$R/smoke-p15-w1"; echo "smoke exit=$?"
```
3. The retrieval check, each mode with a few requests through the signed load client (3 requests per mode, concurrency 1,
   about 6 to 9 model calls, a few cents; records HTTP status, answer status, claim count per request, no bodies):
```bash
for M in vector fused; do
  bash load-tests/load-client.sh --aws "$API" --concurrency 1 --duration 120 --max-requests 3 --retrieval-mode "$M" \
    --questions-file /tmp/claude-1001/phase-15-records/a-questions.txt --out-dir "$R/a-retrieval-$M"
done
bash load-tests/summarize-load.sh "$R"/a-retrieval-vector "$R"/a-retrieval-fused
```
   Expect HTTP 200, answer status other than an error; for the vector mode a non-empty semantic hit set is the retrieval
   evidence (the audit record of the query shows it; I can read it read-only afterwards from DynamoDB). The load client
   is a human run (it signs); a 429 or 503 is a result.
4. Tell me the results; I record "retrieval check A: count of A-tagged vectors, the queries, the outcome".

## 7. End of window 1: order only (you write the plan/deploy blocks)

1. Finish the checks above; make sure the evidence reads that need Neptune or the runtime are done.
2. `archive-evidence.sh` for window 1 reads AWS (DynamoDB export, CloudWatch) and must run before cleanup; DynamoDB and S3
   persist across the toggles, so it can also wait until after the window if you prefer, but the Neptune audit/graph reads
   cannot (Neptune is destroyed by runtime off).
3. Read-only verification by me of state before turning off.
4. Toggles off: plan `--analytics off --runtime off` (EMR is already off after plan 2), apply. Neptune is destroyed. By F2
   this is REQUIRED before window 2 whatever the gap, so that window 2 starts on a fresh Neptune holding only B-4core.
   (L12's "keep runtime on if window 2 starts within about 3 h" would serve A in window 2: do not.)
5. Cost: read the billed total; I add the EMR cost-inputs and runtime hours to cost-log.md AFTER the last EMR run (F3).

Estimates (pre-tax, labelled ESTIMATED): EMR A about $0.55 (3 nodes about $0.83 per hour, about 40 min incl. start), runtime
about 1 to 1.5 h at about $0.43 per hour, Voyage 2,000 units and about 6 to 9 queries a few cents; total about $1.3 to $1.8
with the recommended two-plan sequence (about 0.4 less runtime and about 0.3 less idle EMR than one combined plan).
