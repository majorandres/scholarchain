# shellcheck shell=bash
# Shared helpers for the experiment runners under experiments/runners/ and load-tests/. Sourced, never run.
# It prints nothing by itself. It builds on scripts/lib/common.sh (sc_refuse, sc_fail, sc_aws_read,
# sc_aws_write, sc_require_human_write, sc_utc_now, sc_sha256).
#
# Rules every runner follows through these helpers:
#   - refuse inside an agent session (CLAUDECODE) and without the SC_* variables run-experiment.sh exports;
#   - write raw files only under $SC_RUN_DIR/metrics, each created once (noclobber) and then made read-only;
#     a sample file that grows is created once and only appended to;
#   - never print a credential, a response body or the account number; ECS task ARNs are never printed or
#     recorded (they hold the account number): raw files carry the SHORT task ID. Other ARNs that may still sit in
#     raw files are redacted later by scripts/archive-evidence.sh, never by editing the raw file;
#   - every loop is bounded by the duration cap, and every background sampler is stopped on exit.

_exp_lib_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
exp_repo_root="$(cd "${_exp_lib_dir}/../.." && pwd)"
# shellcheck source-path=SCRIPTDIR
# shellcheck source=../../scripts/lib/common.sh
source "${exp_repo_root}/scripts/lib/common.sh"

exp_started_epoch="$(date +%s)"
exp_sampler_pids=()

exp_need_var() {
  [[ -n "$2" ]] || sc_refuse "$1 is not set: run through scripts/run-experiment.sh (and set the documented variables)"
}

# exp_init: the refusals and the common setup. Call first.
exp_init() {
  [[ -z "${CLAUDECODE:-}" ]] || sc_refuse "this runner can write to AWS: run it through scripts/run-experiment.sh in a plain shell, not inside an agent session"
  exp_need_var SC_RUN_DIR "${SC_RUN_DIR:-}"
  exp_need_var SC_EXPERIMENT_ID "${SC_EXPERIMENT_ID:-}"
  exp_need_var SC_DURATION_CAP_SECONDS "${SC_DURATION_CAP_SECONDS:-}"
  exp_need_var SC_MAX_CONCURRENCY "${SC_MAX_CONCURRENCY:-}"
  exp_need_var SC_ECS_MAX_TASKS "${SC_ECS_MAX_TASKS:-}"
  exp_need_var SC_EMR_MIN_UNITS "${SC_EMR_MIN_UNITS:-}"
  exp_need_var SC_EMR_MAX_UNITS "${SC_EMR_MAX_UNITS:-}"
  exp_need_var SC_OUTPUT_PREFIX "${SC_OUTPUT_PREFIX:-}"
  exp_need_var SC_REGION "${SC_REGION:-}"
  exp_need_var SC_COMMIT "${SC_COMMIT:-}"
  [[ -d "${SC_RUN_DIR}/metrics" ]] || sc_refuse "${SC_RUN_DIR}/metrics does not exist: run through scripts/run-experiment.sh"
  sc_need_tool jq timeout date
  sc_require_human_write
  export AWS_DEFAULT_REGION="${SC_REGION}"
  trap exp_cleanup EXIT
}

exp_cleanup() {
  exp_sampler_stop
}

# exp_deadline_epoch [MARGIN_SECONDS]: the epoch second after which loops must stop.
exp_deadline_epoch() {
  echo $((exp_started_epoch + SC_DURATION_CAP_SECONDS - ${1:-60}))
}

# exp_put NAME: stdin becomes metrics/NAME. Never overwrites; the file is then read-only.
exp_put() {
  local name="$1" f
  [[ "${name}" =~ ^[A-Za-z0-9._-]+$ ]] || sc_fail "bad metric file name: ${name}"
  f="${SC_RUN_DIR}/metrics/${name}"
  (
    set -o noclobber
    cat > "${f}"
  ) || sc_fail "raw results are never overwritten: ${name} exists or cannot be written"
  chmod a-w "${f}"
}

# exp_new_log NAME: create an empty append-only sample file, once.
exp_new_log() {
  local f="${SC_RUN_DIR}/metrics/$1"
  [[ "$1" =~ ^[A-Za-z0-9._-]+$ ]] || sc_fail "bad metric file name: $1"
  (
    set -o noclobber
    : > "${f}"
  ) || sc_fail "raw results are never overwritten: $1 exists"
}

# exp_log_line NAME JSON: append one JSON line to a file made by exp_new_log.
exp_log_line() {
  printf '%s\n' "$2" >> "${SC_RUN_DIR}/metrics/$1"
}

# exp_context EXTRA_JSON_OBJECT: context.json, the run settings the Phase 15 rules ask for (commit, dataset
# snapshot by checksum, configuration, limits, Region, start time). Run IDs are added by the runner through
# EXTRA_JSON_OBJECT or by the files it records.
exp_context() {
  local extra="${1:-}"
  [[ -n "${extra}" ]] || extra='{}'
  jq -n --arg id "${SC_EXPERIMENT_ID}" --arg commit "${SC_COMMIT}" --arg region "${SC_REGION}" \
    --arg started "$(sc_utc_now)" --arg cap "${SC_DURATION_CAP_SECONDS}" --arg conc "${SC_MAX_CONCURRENCY}" \
    --arg ecs "${SC_ECS_MAX_TASKS}" --arg emin "${SC_EMR_MIN_UNITS}" --arg emax "${SC_EMR_MAX_UNITS}" \
    --arg dsha "$(sc_sha256 "${exp_repo_root}/datasets/dataset-manifest.yaml")" --argjson extra "${extra}" \
    '{schema: "experiment-context@1", experimentId: $id, commit: $commit, region: $region, startedUtc: $started,
      datasetManifest: "datasets/dataset-manifest.yaml", datasetManifestSha256: $dsha,
      limits: {durationCapSeconds: ($cap | tonumber), maxConcurrency: ($conc | tonumber),
               ecsMaxTasks: ($ecs | tonumber), emrMinUnits: ($emin | tonumber), emrMaxUnits: ($emax | tonumber)}} + $extra' \
    | exp_put context.json
}

# exp_aws_once ARGS...: one read call with a timeout and no retry (samplers must not stall).
exp_aws_once() {
  AWS_MAX_ATTEMPTS=1 timeout 40 aws --cli-read-timeout 30 --cli-connect-timeout 10 "$@"
}

# exp_sampler_start FILE INTERVAL_SECONDS FUNCTION [ARGS...]: every INTERVAL seconds, until the duration cap, run
# FUNCTION (a shell function that prints one JSON value) and append {utc, value} or {utc, error} to FILE.
# The loop is bounded by the cap and stopped by exp_sampler_stop (also on exit).
exp_sampler_start() {
  local file="$1" interval="$2" end
  shift 2
  end="$(exp_deadline_epoch 30)"
  exp_new_log "${file}"
  (
    while [[ "$(date +%s)" -lt "${end}" ]]; do
      out="$("$@" 2> /dev/null)" || out=""
      if [[ -n "${out}" ]] && jq -e . > /dev/null 2>&1 <<< "${out}"; then
        jq -cn --arg t "$(sc_utc_now)" --argjson v "${out}" '{utc: $t, value: $v}' >> "${SC_RUN_DIR}/metrics/${file}"
      else
        jq -cn --arg t "$(sc_utc_now)" '{utc: $t, error: "sample call failed or returned no JSON"}' >> "${SC_RUN_DIR}/metrics/${file}"
      fi
      sleep "${interval}"
    done
  ) &
  exp_sampler_pids+=("$!")
}

exp_sampler_stop() {
  local p
  for p in "${exp_sampler_pids[@]:-}"; do
    [[ -z "${p}" ]] || kill "${p}" 2> /dev/null || true
  done
  exp_sampler_pids=()
}

# exp_cw_q ID NAMESPACE METRIC STAT PERIOD DIMENSIONS_JSON: one get-metric-data query object.
exp_cw_q() {
  jq -cn --arg id "$1" --arg ns "$2" --arg m "$3" --arg s "$4" --argjson p "$5" --argjson d "$6" \
    '{Id: $id, MetricStat: {Metric: {Namespace: $ns, MetricName: $m, Dimensions: $d}, Period: $p, Stat: $s}, ReturnData: true}'
}

# exp_cw_window FILE START_ISO END_ISO QUERY_JSON...: get-metric-data for the window into metrics/FILE.
# A failed call is recorded as an error object: a missing metric is a result, not a reason to stop.
exp_cw_window() {
  local file="$1" start="$2" end="$3" queries out
  shift 3
  queries="$(printf '%s\n' "$@" | jq -cs '.')"
  if out="$(sc_aws_read cloudwatch get-metric-data --start-time "${start}" --end-time "${end}" \
    --metric-data-queries "${queries}" --scan-by TimestampAscending --output json)"; then
    printf '%s\n' "${out}" | exp_put "${file}"
  else
    jq -n --arg s "${start}" --arg e "${end}" '{error: "get-metric-data failed", start: $s, end: $e}' | exp_put "${file}"
  fi
}

# ---- ECS one-off embedding jobs (experiments C and F) ----------------------------------------------------

exp_ecs_env() {
  exp_need_var SCHOLARCHAIN_ECS_CLUSTER "${SCHOLARCHAIN_ECS_CLUSTER:-}"
  exp_need_var SCHOLARCHAIN_WORKER_TASK_DEF "${SCHOLARCHAIN_WORKER_TASK_DEF:-}"
  exp_need_var SCHOLARCHAIN_APP_SUBNETS "${SCHOLARCHAIN_APP_SUBNETS:-}"
  exp_need_var SCHOLARCHAIN_WORKER_SECURITY_GROUP "${SCHOLARCHAIN_WORKER_SECURITY_GROUP:-}"
  exp_need_var SCHOLARCHAIN_WORKER_LOG_GROUP "${SCHOLARCHAIN_WORKER_LOG_GROUP:-}"
  [[ "${SCHOLARCHAIN_ECS_CLUSTER}" =~ ^[A-Za-z0-9_-]+$ ]] || sc_refuse "SCHOLARCHAIN_ECS_CLUSTER has unexpected characters"
  [[ "${SCHOLARCHAIN_WORKER_TASK_DEF}" =~ ^[A-Za-z0-9_:-]+$ ]] || sc_refuse "SCHOLARCHAIN_WORKER_TASK_DEF has unexpected characters"
  # The worker-service task definition (decision H1) runs sh -c with a hold and no application; a command
  # override meant for the embedding job would be passed to that shell. Jobs use the worker definition only.
  [[ "${SCHOLARCHAIN_WORKER_TASK_DEF}" != *worker-service* ]] || sc_refuse "SCHOLARCHAIN_WORKER_TASK_DEF is the worker-service definition: the embedding job uses the worker task definition"
  [[ "${SCHOLARCHAIN_APP_SUBNETS}" =~ ^subnet-[a-z0-9]+(,subnet-[a-z0-9]+)*$ ]] || sc_refuse "SCHOLARCHAIN_APP_SUBNETS must be comma-separated subnet IDs"
  [[ "${SCHOLARCHAIN_WORKER_SECURITY_GROUP}" =~ ^sg-[a-z0-9]+$ ]] || sc_refuse "SCHOLARCHAIN_WORKER_SECURITY_GROUP must be one security group ID"
  [[ "${SCHOLARCHAIN_WORKER_LOG_GROUP}" =~ ^[A-Za-z0-9_./#-]+$ ]] || sc_refuse "SCHOLARCHAIN_WORKER_LOG_GROUP has unexpected characters"
  exp_worker_container="${SCHOLARCHAIN_WORKER_CONTAINER:-worker}"
  [[ "${exp_worker_container}" =~ ^[A-Za-z0-9_-]+$ ]] || sc_refuse "SCHOLARCHAIN_WORKER_CONTAINER has unexpected characters"
}

# exp_ecs_run_job UNITS_URI LABEL MAX_UNITS: starts one embedding job (an AWS write) and prints its task ARN on
# standard output, for the caller's variable only (a caller never prints it). The ARN holds the account number, so
# no file and no message here carries it: task-launch.jsonl records the SHORT task ID (taskId), and messages print
# the short ID only.
# MAX_UNITS is the per-run vector budget passed as `--max-units N` (phase-15 L4; EmbedMain requires the flag
# and fails closed without it). It is required here too: a missing or non-numeric value refuses before any
# AWS call.
# One attempt only. The launch is recorded in task-launch.jsonl (created by the caller with exp_new_log).
# Returns 1 when the call failed or reported failures, and 3 when the call returned no task: an empty task ARN or
# the text "None" (the CLI prints None for a missing value). In both cases the caller must stop and never poll.
exp_ecs_run_job() {
  local uri="$1" label="$2" max_units="${3:-}" overrides netcfg out arn short nfail
  [[ "${uri}" =~ ^s3://[a-z0-9.-]+/[A-Za-z0-9._/=:-]+$ ]] || sc_refuse "the units location must be an s3:// URI"
  [[ "${max_units}" =~ ^[0-9]+$ ]] || sc_refuse "the embedding job needs --max-units N (the per-run vector budget)"
  overrides="$(jq -cn --arg c "${exp_worker_container}" --arg u "${uri}" --arg m "${max_units}" \
    '{containerOverrides: [{name: $c, command: ["run", "--units", $u, "--max-units", $m, "--progress"]}]}')"
  netcfg="awsvpcConfiguration={subnets=[${SCHOLARCHAIN_APP_SUBNETS}],securityGroups=[${SCHOLARCHAIN_WORKER_SECURITY_GROUP}],assignPublicIp=DISABLED}"
  out="$(sc_aws_write ecs run-task --cluster "${SCHOLARCHAIN_ECS_CLUSTER}" --task-definition "${SCHOLARCHAIN_WORKER_TASK_DEF}" \
    --launch-type FARGATE --count 1 --started-by "${SC_EXPERIMENT_ID}" --network-configuration "${netcfg}" \
    --overrides "${overrides}" --output json)" || {
    exp_log_line task-launch.jsonl "$(jq -cn --arg l "${label}" --arg t "$(sc_utc_now)" '{label: $l, utc: $t, launched: false, error: "run-task call failed"}')"
    return 1
  }
  nfail="$(jq '.failures | length' <<< "${out}" 2> /dev/null || echo 0)"
  [[ "${nfail}" =~ ^[0-9]+$ ]] || nfail=0
  arn="$(jq -r '.tasks[0].taskArn // empty' <<< "${out}" 2> /dev/null || true)"
  [[ "${arn}" != "None" && "${arn}" != "null" ]] || arn=""
  short="${arn##*/}"
  exp_log_line task-launch.jsonl "$(jq -cn --arg l "${label}" --arg t "$(sc_utc_now)" --arg a "${short}" --arg u "${uri}" --arg m "${max_units}" --argjson f "${nfail}" \
    '{label: $l, utc: $t, launched: ($a != ""), taskId: $a, unitsUri: $u, maxUnits: ($m | tonumber), failures: $f}')"
  if [[ -z "${arn}" ]]; then
    echo "run-task returned no task (empty or None) for ${label}: stopping, nothing is polled (failures reported: ${nfail})" >&2
    return 3
  fi
  [[ "${nfail}" -eq 0 ]] || return 1
  printf '%s\n' "${arn}"
}

# exp_ecs_describe ARN...: a compact JSON description of the tasks (no response is printed). The answer carries the
# SHORT task ID (taskId), never the ARN: the ARN holds the account number and these answers are raw files.
exp_ecs_describe() {
  exp_aws_once ecs describe-tasks --cluster "${SCHOLARCHAIN_ECS_CLUSTER}" --tasks "$@" --output json \
    --query '{tasks: tasks[].{taskArn: taskArn, lastStatus: lastStatus, desiredStatus: desiredStatus, createdAt: createdAt, startedAt: startedAt, stoppedAt: stoppedAt, stopCode: stopCode, stoppedReason: stoppedReason, exitCodes: containers[].exitCode}, failures: failures}' \
    | jq -c '.tasks |= ((. // []) | map(.taskId = (.taskArn | split("/") | last) | del(.taskArn))) | .failures |= ((. // []) | map(del(.arn)))'
}

# exp_ecs_wait_stopped INTERVAL DEADLINE_EPOCH ARN...: sample into task-samples.jsonl until every task is
# STOPPED. Returns 0 when all stopped, 124 at the deadline. Bounded; no unbounded polling.
exp_ecs_wait_stopped() {
  local interval="$1" deadline="$2" out running
  shift 2
  while :; do
    if out="$(exp_ecs_describe "$@" 2> /dev/null)" && [[ -n "${out}" ]]; then
      exp_log_line task-samples.jsonl "$(jq -c --arg t "$(sc_utc_now)" '{utc: $t, value: .}' <<< "${out}")"
      running="$(jq '[.tasks[] | select(.lastStatus != "STOPPED")] | length' <<< "${out}")"
      [[ "${running}" -gt 0 ]] || return 0
    else
      exp_log_line task-samples.jsonl "$(jq -cn --arg t "$(sc_utc_now)" '{utc: $t, error: "describe-tasks failed"}')"
    fi
    [[ "$(date +%s)" -lt "${deadline}" ]] || return 124
    sleep "${interval}"
  done
}

# exp_ecs_logs LABEL ARN: the task's log events as one JSON object on stdout (messages and timestamps only).
# The stream is found by the task ID at the end of the stream name; at most 10000 events are read, and the
# object says when that cap was hit.
exp_ecs_logs() {
  local label="$1" arn="$2" task_id stream events
  task_id="${arn##*/}"
  stream="$(sc_aws_read logs describe-log-streams --log-group-name "${SCHOLARCHAIN_WORKER_LOG_GROUP}" --order-by LastEventTime --descending \
    --max-items 100 --query "logStreams[?ends_with(logStreamName, '/${task_id}')].logStreamName | [0]" --output text 2> /dev/null || true)"
  if [[ -z "${stream}" || "${stream}" == "None" ]]; then
    jq -cn --arg l "${label}" --arg t "${task_id}" '{label: $l, taskId: $t, stream: null, events: [], note: "no log stream found"}'
    return 0
  fi
  events="$(sc_aws_read logs get-log-events --log-group-name "${SCHOLARCHAIN_WORKER_LOG_GROUP}" --log-stream-name "${stream}" \
    --start-from-head --limit 10000 --query 'events[].{timestamp: timestamp, message: message}' --output json 2> /dev/null || echo '[]')"
  jq -cn --arg l "${label}" --arg t "${task_id}" --argjson e "${events}" \
    '{label: $l, taskId: $t, events: $e, eventCap: 10000, capReached: (($e | length) >= 10000)}'
}

exp_queue_note() {
  cat << 'EOF' | exp_put queue-metrics-note.txt
Queue metrics (SQS depth, desired and running task counts of a queue-scaled service, dead-letter count)
are NOT part of this run. The code has no SQS consumer: the real embedding job is a run-task job, not a
service that drains a queue. The queue-scaled worker-service exists (decision H1) and its scaling policy is
tested by experiment C (experiments/runners/queue-scaling.sh), which is a separate run. A poison message or
a dead-letter count cannot be shown, because nothing reads the queue.
EOF
}

# exp_emr_capacity_json DESCRIBE_CLUSTER_JSON: pure. Reads the instance groups and fleets from the output of
# `aws emr describe-cluster` (Cluster.InstanceGroups, Cluster.InstanceFleets, Cluster.InstanceCollectionType). The
# installed AWS CLI has no `emr list-instance-groups` operation (ParamValidation: invalid choice), so
# describe-cluster is the one source for the capacity sampler and for the fixed-size check. instanceGroups is
# null, never silently empty, when the key is missing.
exp_emr_capacity_json() {
  jq -c '{
    clusterState: (.Cluster.Status.State // "unknown"),
    collectionType: (.Cluster.InstanceCollectionType // null),
    instanceGroups: (if (.Cluster.InstanceGroups // null) == null then null
      else [.Cluster.InstanceGroups[] | {type: .InstanceGroupType, requested: .RequestedInstanceCount, running: .RunningInstanceCount, state: .Status.State}] end),
    instanceFleets: (if (.Cluster.InstanceFleets // null) == null then null
      else [.Cluster.InstanceFleets[] | {type: .InstanceFleetType, target: .TargetOnDemandCapacity, provisioned: .ProvisionedOnDemandCapacity, state: .Status.State}] end)
  }' <<< "$1"
}

# exp_emr_capacity CLUSTER_ID: one describe-cluster call (no retry), printed as exp_emr_capacity_json. A failed
# read is visible: it prints {clusterState: "unknown", instanceGroups: null, readError: ...} and returns 0.
exp_emr_capacity() {
  local out
  if out="$(exp_aws_once emr describe-cluster --cluster-id "$1" --output json 2> /dev/null)" && [[ -n "${out}" ]]; then
    exp_emr_capacity_json "${out}" 2> /dev/null && return 0
  fi
  jq -cn '{clusterState: "unknown", instanceGroups: null, instanceFleets: null, readError: "emr describe-cluster failed or returned unreadable JSON"}'
}

# exp_check_fixed_size N POLICY_JSON CAPACITY_JSON: fixed-size mode (manifest emrMinUnits = emrMaxUnits = N). Requires NO
# managed-scaling policy ({} or a missing ManagedScalingPolicy key; AWS rejects a policy with min = max), exactly one
# CORE group with requested = running = N, no TASK group and no instance fleets. Refuses (exit 2 through sc_refuse,
# nothing written) otherwise and when the groups cannot be read. On success prints the evidence JSON.
exp_check_fixed_size() {
  local n="$1" policy="$2" cap="$3"
  [[ "${n}" =~ ^[0-9]+$ && "${n}" -ge 1 ]] || sc_refuse "fixed-size mode needs emrMinUnits = emrMaxUnits >= 1"
  jq -e . > /dev/null 2>&1 <<< "${policy}" || sc_refuse "the managed-scaling policy read is not JSON; refusing (fixed size needs proof that no policy exists)"
  jq -e . > /dev/null 2>&1 <<< "${cap}" || sc_refuse "the instance-group read is not JSON; refusing"
  if jq -e '.readError != null or .instanceGroups == null or (.instanceGroups | length) == 0' > /dev/null <<< "${cap}"; then
    sc_refuse "the instance groups could not be read from describe-cluster; fixed size cannot be verified"
  fi
  jq -e '(.ManagedScalingPolicy // null) == null' > /dev/null <<< "${policy}" \
    || sc_refuse "a managed-scaling policy exists on the cluster; fixed size requires none (plan with --emr-core-nodes ${n}, which creates no policy). SCHOLARCHAIN_EXP_SET_SCALING never applies in fixed mode"
  jq -e '((.instanceFleets // []) | length) == 0 and (.collectionType // "INSTANCE_GROUP") != "INSTANCE_FLEET"' > /dev/null <<< "${cap}" \
    || sc_refuse "the cluster uses instance fleets; fixed size requires instance groups"
  jq -e '[.instanceGroups[] | select(.type == "TASK")] | length == 0' > /dev/null <<< "${cap}" \
    || sc_refuse "a TASK instance group exists; fixed size requires none"
  jq -e --argjson n "${n}" '[.instanceGroups[] | select(.type == "CORE")] | length == 1 and .[0].requested == $n and .[0].running == $n' > /dev/null <<< "${cap}" \
    || sc_refuse "the CORE group is not requested = running = ${n} (one CORE group expected)"
  jq -cn --argjson n "${n}" --argjson c "${cap}" '{
    mode: "fixed-size, no managed-scaling policy", expectedCoreNodes: $n, managedScalingPolicyPresent: false,
    source: "emr describe-cluster (Cluster.InstanceGroups); raw policy read in scaling-policy-before.json",
    clusterState: $c.clusterState, instanceGroups: $c.instanceGroups, instanceFleets: ($c.instanceFleets // [])}'
}

# exp_scaling_step CLUSTER_ID POLICY_JSON: step 2 of emr-pipeline.sh, called by it and by
# experiments/tests/test-fixed-size.sh. POLICY_JSON is the live get-managed-scaling-policy answer. Needs SC_EMR_MIN_UNITS,
# SC_EMR_MAX_UNITS and SC_RUN_DIR (exp_init). Fixed size (min = max): refuse SCHOLARCHAIN_EXP_SET_SCALING=yes, verify
# with exp_check_fixed_size, never write. Policy mode (min < max): refuse a differing live policy unless
# SCHOLARCHAIN_EXP_SET_SCALING=yes, then apply the manifest limits (one write, not retried).
exp_scaling_step() {
  local cluster="$1" policy="$2" live_min live_max capacity evidence
  # The real CLI prints 0 bytes (not {}) for get-managed-scaling-policy on a cluster with no policy, and exits 0
  # (the caller has already checked the exit code). Zero bytes or whitespace only is "no policy", said out loud.
  if [[ -z "${policy//[[:space:]]/}" ]]; then
    echo "live policy read: 0 bytes (the CLI's answer for a cluster with no managed-scaling policy); treated as no policy"
    policy='{}'
  fi
  live_min="$(jq -r '.ManagedScalingPolicy.ComputeLimits.MinimumCapacityUnits // -1' <<< "${policy}")"
  live_max="$(jq -r '.ManagedScalingPolicy.ComputeLimits.MaximumCapacityUnits // -1' <<< "${policy}")"
  echo "live policy: min=${live_min} max=${live_max}; manifest: min=${SC_EMR_MIN_UNITS} max=${SC_EMR_MAX_UNITS}"
  if [[ "${SC_EMR_MIN_UNITS}" == "${SC_EMR_MAX_UNITS}" ]]; then
    # Fixed size: AWS rejects a policy with min = max, so the cluster has none. Verify, never write.
    [[ "${SCHOLARCHAIN_EXP_SET_SCALING:-}" != "yes" ]] \
      || sc_refuse "SCHOLARCHAIN_EXP_SET_SCALING=yes is refused in fixed-size mode (emrMinUnits = emrMaxUnits = ${SC_EMR_MAX_UNITS}): AWS rejects a policy with min = max and the cluster must have none"
    capacity="$(exp_emr_capacity "${cluster}")"
    evidence="$(exp_check_fixed_size "${SC_EMR_MAX_UNITS}" "${policy}" "${capacity}")" || exit $?
    printf '%s\n' "${evidence}" | exp_put scaling-fixed-size-evidence.json
    echo "fixed size verified: no managed-scaling policy, CORE requested = running = ${SC_EMR_MAX_UNITS}, no TASK group, no fleets"
  elif [[ "${live_min}" != "${SC_EMR_MIN_UNITS}" || "${live_max}" != "${SC_EMR_MAX_UNITS}" ]]; then
    [[ "${SCHOLARCHAIN_EXP_SET_SCALING:-}" == "yes" ]] \
      || sc_refuse "the live policy (${live_min}..${live_max}) differs from the manifest limits (${SC_EMR_MIN_UNITS}..${SC_EMR_MAX_UNITS}); set SCHOLARCHAIN_EXP_SET_SCALING=yes to apply the manifest limits, or fix the cluster"
    work="$(mktemp -d)"
    trap 'exp_cleanup; rm -rf "${work}"' EXIT
    jq --argjson mn "${SC_EMR_MIN_UNITS}" --argjson mx "${SC_EMR_MAX_UNITS}" '
      .ManagedScalingPolicy
      | .ComputeLimits.MinimumCapacityUnits = $mn
      | .ComputeLimits.MaximumCapacityUnits = $mx
      | (if .ComputeLimits | has("MaximumOnDemandCapacityUnits") then .ComputeLimits.MaximumOnDemandCapacityUnits = ([.ComputeLimits.MaximumOnDemandCapacityUnits, $mx] | min) else . end)
      | (if .ComputeLimits | has("MaximumCoreCapacityUnits") then .ComputeLimits.MaximumCoreCapacityUnits = ([.ComputeLimits.MaximumCoreCapacityUnits, $mx] | min) else . end)
    ' <<< "${policy}" > "${work}/policy.json"
    sc_aws_write emr put-managed-scaling-policy --cluster-id "${cluster}" --managed-scaling-policy "file://${work}/policy.json" > /dev/null \
      || sc_fail "put-managed-scaling-policy failed (one attempt, not retried)"
    echo "applied the manifest limits to the EMR managed-scaling policy"
  fi
}
