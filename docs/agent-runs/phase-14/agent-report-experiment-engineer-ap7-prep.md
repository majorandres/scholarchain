STATUS: BLOCKED-ON human
OWNER: experiment-engineer
WORK ORDER: Phase 14 AP7, small real-DBLP run (condition A1), routed as /run-pipeline. This is the preparation step only. Nothing was started in AWS.

FILES CREATED: none
FILES MODIFIED: none

COMMANDS RUN (all read-only, inside the repository or scholarchain-ro):
- `git status --short` printed nothing, so the tree is clean.
- `git rev-parse HEAD` printed 459e82147ada440eedcc0e6b9c242bd5399a0296.
- `sha256sum` of the slice file printed 4f923f3adc2bb2802136316667ebc443584afde921985b800cc0b139ede5f128.
- `ls scripts/emr/stage-args/dblp-only/`, plus a `grep` of the Terraform outputs.
- `ls /tmp/claude-1001/phase-14-records` shows apply-p14-base.log, deploy-record.json, package-record.json and storageAwsIt.log.
- `AWS_PROFILE=scholarchain-ro timeout 30 aws emr list-clusters --active` returned nothing, so no EMR cluster exists yet.
- I read the files you listed with the Read tool. I did not run `run-bounded-pipeline.sh`.

TEST RESULTS: not applicable.

VALIDATION RESULTS (item 1)
- HEAD is the approved commit and the tree is clean.
- The slice sha256 matches the approved value.
- `scripts/emr/stage-args/dblp-only/` holds 13 JSON files: 11 stage files plus `profile.json` and no other. The 11 stage files are j01, j02, j03, j04, j05, j06, j07, j08, j09, entity-resolution and spark. The "eleven EMR steps" statement in `infra/terraform/README.md` and the script header agree with this. `profile.json` has `slices: null` (any slice is allowed) and is skipped by the script's file-versus-stage check.
- Terraform's root output `pipeline_stages` is `module.workflow.stages`. The script refuses at its preflight if a stage has no file or a file has no stage. It will check this against the live output once the cluster exists. I did not read the live output, because I have no read-only Terraform output path.
- The raw key the j01 stage reads is `s3://<raw>/raw/dblp/dblp.xml.2026-11-01/subsets/tier-small/dblp-tier-small.xml.bz2`. This is the same key as the README step 3 upload target. Snapshot label: `dblp.xml.2026-11-01`.

ASSUMPTIONS
- The cluster will be WAITING after the analytics-on apply (the script refuses otherwise).
- The human's shell is the same one that holds `/tmp/claude-1001/phase-14-records/package-record.json`. It is for tag 459e82147ada and tree clean, as the orchestrator recorded.
- `scholarchain-ro` can read the logs bucket and the Step Functions and EMR describes. I have not tested this, because there is no cluster or execution yet.

RISKS
- Entity resolution is the heap risk (README "Known limits"). It ends with exit 3 on out-of-memory. The slice is 56,345 works, which is larger than the roughly 10k of the instructor's approval. If ER runs out of memory, a smaller slice is a dataset-engineer change and a new run label.
- Each step has a 3600 s timeout. The pipeline wait bound is 7200 s. EMR auto-terminates after 30 idle minutes. Cost is about $0.59 per hour, so the 2 h bound is about $1.2.
- `--profile dblp-only` makes the guard block any Bash command of mine whose text contains it. I never put it in a command. It appears only in the human commands below.

MANUAL ACTION REQUIRED (the human, in a plain shell, with the admin profile)

Run these after the analytics-on apply reports PASS and the cluster is WAITING. They are README "Phase 14 AP7 command sequence" steps 3, 4 and 5, with your adjustments. Run from the repository root.

Step 0, shell setup:
```
cd /home/majorandres/scholarchain
export AWS_PROFILE=scholarchain
export SCHOLARCHAIN_RECORDS_DIR=/tmp/claude-1001/phase-14-records
export SCHOLARCHAIN_STATE_BUCKET=<the state bucket, exactly as in your earlier plan.sh and deploy.sh shell>
export SLICE=tier-small
export RUN_LABEL=ap7-tier-small-1
git status --short ; git rev-parse HEAD      # expect nothing, then 459e82147ada440eedcc0e6b9c242bd5399a0296
```
`git status --short` must print nothing. The script refuses a dirty tree. It also checks for untracked paths, so keep `docs/agent-runs/phase-14/` and `reports/deployments/` as the only extra paths.

Step 3, slice upload. This is an S3 write, and the upload is once only.
```
RAW="$(terraform -chdir=infra/terraform/envs/course output -json bucket_names | jq -r .raw)"
aws s3 cp \
  "datasets/raw/dblp/2026-11-01/subsets/${SLICE}/dblp-${SLICE}.xml.bz2" \
  "s3://${RAW}/raw/dblp/dblp.xml.2026-11-01/subsets/${SLICE}/dblp-${SLICE}.xml.bz2"
echo "s3 cp exit ${?}"
```
- Expected output: one progress line, then `exit 0`. The file is 7,189,056 bytes.
- Paste back: the exit code, and nothing that contains the bucket name. The `RAW=` line and the `s3 cp` source and target lines must not be pasted.
- To verify, I will read the object size with scholarchain-ro. You do not need to paste anything for that.

Step 4, upload the jars and wrappers:
```
bash scripts/run-bounded-pipeline.sh --upload-only
echo "upload exit ${?}"
```
- Expected output: preflight with `matches the bootstrap state bucket: yes`, then `manifest sha256=... dblp_snapshot=dblp.xml.2026-11-01`, and `prefixes raw=raw hadoop=... resolved=... graph=...`.
- Then, depending on what is already in the artifacts bucket, five lines: three `jar <hadoop|er|spark>: uploaded ...` (or `already in the artifacts bucket ... not uploaded`) and two `wrapper <name>: ...` lines.
- It ends with `UPLOAD-RECORD /tmp/claude-1001/phase-14-records/upload-record.json tag=459e82147ada`, then a RESULT PASS line, and exit 0.
- Paste back: the RESULT line, the UPLOAD-RECORD line, the exit code, and the five upload lines (they have no bucket names).

Step 5, the pipeline:
```
bash scripts/run-bounded-pipeline.sh --profile dblp-only --slice "${SLICE}" --run-label "${RUN_LABEL}" \
  --timeout-seconds 7200 --poll-seconds 60 --stop-on-timeout
echo "pipeline exit ${?}"
```
- Expected output: `matches ... yes`, `EMR cluster state: WAITING`, and the manifest and prefix lines.
- Then one `input ok: raw/dblp/dblp.xml.2026-11-01/subsets/tier-small/dblp-tier-small.xml.bz2 (7189056 bytes)` line, and eleven `stage ready: <step> (N arguments)` lines in order j01, j02, j03, j04, j07, j08, j05, j06, j09, entity-resolution, spark.
- Then `run ID sc-run:v1:<64 hex>` and `configuration hash ... = <hex>`.
- Then `execution started: pipeline-459e82147ada-<UTC time> (the ARN is not printed)`.
- Then a `STATUS <execution name> RUNNING` line every 60 s, ending in `STATUS ... SUCCEEDED` (or FAILED, TIMED_OUT, ABORTED).
- Then `Spark graph runs written by this execution: 1 (all graph run prefixes in the bucket: 1)`, `PIPELINE-RECORD /tmp/claude-1001/phase-14-records/pipeline-record.json finalState=SUCCEEDED`, the NEXT-STEP (human) block, and a RESULT PASS line with exit 0.
- Exit codes for the other outcomes: 2 REFUSED, 3 bad usage, 4 the execution ended FAILED, TIMED_OUT or ABORTED (recorded), 5 the wait timed out (with `--stop-on-timeout` the execution is stopped).
- Paste back, whole and unedited: the `run ID` line, the `configuration hash` line, the `EMR cluster state` line, the `input ok` line, the `execution started` line, every `STATUS` line (or the first, every change and the last), the `Spark graph runs` line and any `WARNING` line, the PIPELINE-RECORD line, the NEXT-STEP header line, the RESULT line, and the exit code. A refusal message or failure line is also pasted. I will not need bucket names, ARNs or account numbers. Do not paste lines that echo them. Stage-ready lines are safe.
- If the loop prints `WARNING: expected exactly one graph run`, do not guess the run. Paste the warning and I will read the Spark step output.

Start the run as soon as you can after the cluster is WAITING. The idle auto-termination of 30 min applies from the cluster's idle start. Do not leave a gap of more than a few minutes between steps 3, 4 and 5. If the upload or the cluster check fails, paste the error text and stop.

Tell me when step 5 has started (the `execution started` line). I will monitor from that point on.

READ-ONLY MONITORING PLAN (item 3)

I use `AWS_PROFILE=scholarchain-ro` and `timeout 30` on every call. No sleep longer than a few seconds. I check once for each re-invocation. About every 5 min for the first 15 min (through the j01 to j04 steps), then about every 10 to 15 min. The human or the orchestrator re-invokes me. The `<account-id>` in ARNs is not printed: queries select names, states and times only. State machine ARN comes from `terraform output`, which I cannot call without the admin profile. So I ask the human once to paste the state machine name (not the ARN with account id), or I find it with `aws stepfunctions list-state-machines --query 'stateMachines[].name'` and take the ARN from `--query` into a shell variable that is never echoed.

1. Cluster: `aws emr list-clusters --active --query 'Clusters[].[Id,Status.State,Status.Timeline.CreationDateTime]' --output text`, then `aws emr describe-cluster --cluster-id <id> --query 'Cluster.[Status.State,Status.StateChangeReason.Code,Status.Timeline,InstanceCollectionType,LogUri]'` (the LogUri holds a bucket name, so I do not print it, only whether it is set).
2. Step Functions: `aws stepfunctions list-executions --state-machine-arn "$SM" --max-results 5 --query 'executions[].[name,status,startDate,stopDate]' --output text`. For the history of a running one, `aws stepfunctions get-execution-history --execution-arn "$EX" --reverse-order --max-items 20 --query 'events[].[timestamp,type,stateEnteredEventDetails.name]'`. It names the state and avoids the input (which holds bucket names).
3. EMR steps and durations: `aws emr list-steps --cluster-id <id> --query 'Steps[].[Name,Id,Status.State,Status.Timeline.StartDateTime,Status.Timeline.EndDateTime]' --output text`. Durations are End minus Start.
4. Failure reasons: `aws emr describe-step --cluster-id <id> --step-id <sid> --query 'Step.Status.[State,FailureDetails.Reason,FailureDetails.Message,FailureDetails.LogFile]'` (I do not print the LogFile bucket part), and the Step Functions `describe-execution --query '[status,error,cause]'`.
5. Step logs: stdout, stderr and syslog sit in the logs bucket under `<LogUri prefix>/<cluster-id>/steps/<step-id>/` (gzip). I can very likely read them with `aws s3 cp <that uri> - | gunzip | grep ...`, since scholarchain-ro has S3 read. This is not yet verified. I would try one object once the first step has finished, and say so in the next report if it is denied. I would not store the output in the repository (scratch in `/tmp/claude-1001/phase-14-exp/` only). Hadoop job counters appear at the end of each step's syslog or stderr (the `Counters:` block, including the reject and malformed counters). I extract those, and print only counter names and numbers.
6. Spark and YARN: failure reasons for the spark step come from the step's stderr and `containers/application_*` logs if present (aggregated YARN logs). `list-steps` and `describe-step` come first.
7. Cost watch: the cluster's elapsed time. If the execution is still RUNNING at the 2 h bound, the script stops it itself (`--stop-on-timeout`). I would then check the cluster state and report it. I would not terminate anything (that is an AWS write): the cluster auto-terminates after 30 idle min, and the human's analytics-off plan removes it.

WHAT I WILL RECORD WHEN IT ENDS (item 4, AP7)
- From `pipeline-record.json` (I can read it, since the records dir is on the shared filesystem): `commit`, `imageTag`, `runLabel`, `region`, `profile`, `slice`, `pipelineRunId` (the Hadoop and ER run ID, `sc-run:v1:<hex>`), `runIdsFound` (the single Spark graph run, `sc-run-v1-<hex>`), `graphPrefixes`, `dataset.manifestSha256` and `dblpSnapshotLabel`, `configurationHash`, `stageArgumentFileSha256`, `artifactSha256` (three jars, two wrappers, bootstrap), `startedUtc`, `endedUtc`, `finalState`, `stoppedByScript`, `error`, `cause`, and `outputPrefixes` (already with `<bucket:PURPOSE>` in place of bucket names). Also `upload-record.json`.
- Per-step durations from `list-steps` (11 steps), and the Step Functions execution start and stop times. The EMR cluster runtime for the cost log is `Status.Timeline` CreationDateTime to EndDateTime (read after the cluster is terminated), times about $0.59 per hour. The human also tells me the time the analytics-on apply finished, because the cost clock starts there.
- Counters per Hadoop job from the logs, if readable: records read, records written, rejected or malformed records, and the rejects output prefix. The Spark `run-manifest.json` under `graph/run=<id>/` (read with `aws s3 cp - | head` or `jq`) gives the graph counts, if scholarchain-ro can read it. I record the S3 prefixes as `s3://<graph bucket>/graph/run=<id>/`, plus `export/load-manifest.json` and `export/semantic-units/collaboration-community.jsonl` (K1; I check that the file exists and count its lines, at most 500) with `aws s3api head-object` and `aws s3 cp - | wc -l`.
- Start and end time (UTC), Region (us-east-1, from the record), commit SHA and the dataset snapshot.
- A failed or stopped run is recorded in full and never discarded: the failed step, the error, the cause, the log lines, and the durations up to the failure, plus the partial output prefixes. A rerun needs a new `--run-label` (for example `ap7-tier-small-2`) and the human's decision.
- I write no file in the repository. The results go in my report.

NEXT GATE: the human runs steps 3, 4 and 5 once the cluster is WAITING, and pastes back the lines listed above. Then I am re-invoked to monitor. After SUCCEEDED, the next steps are the human's analytics-off and runtime-on plan, the loader plan and load, and K1's embedding. The embedding unit file is `export/semantic-units/collaboration-community.jsonl` of the run in `runIdsFound`, which I will name.

BLOCKED-ON OWNER: human
BLOCKED-ON EVIDENCE: Gate 0 item 3 needs the analytics-on apply (PASS) and a WAITING cluster. Steps 3 to 5 above are AWS writes (S3 upload, Step Functions execution, EMR steps) under decision F. No cluster exists yet (`aws emr list-clusters --active` returned nothing).

Run record (so far)
- Manifest: no experiment manifest applies to AP7. The committed configuration is `scripts/emr/stage-args/dblp-only/` (11 stage files plus `profile.json`) and `datasets/dataset-manifest.yaml`.
- Commit: 459e82147ada440eedcc0e6b9c242bd5399a0296. Snapshot: `dblp.xml.2026-11-01`, slice `tier-small` (56,345 works, rule dblp-subset-v2), sha256 4f923f3a...f128 (verified). Region us-east-1. Run label ap7-tier-small-1.
- Run IDs, start and end times: not yet, nothing has run.

Raw result locations: none yet. The raw records will be `/tmp/claude-1001/phase-14-records/upload-record.json` and `/tmp/claude-1001/phase-14-records/pipeline-record.json`, and the outputs under the S3 prefixes named in `outputPrefixes`.
Observed measurements: none yet.
Failed runs: none.
