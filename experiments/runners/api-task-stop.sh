#!/usr/bin/env bash
# api-task-stop.sh: the runner of experiment F-api (L10), the stop of ONE running api task during a light async
# load. HUMAN USE ONLY, through scripts/run-experiment.sh (which sets the SC_* variables, the run folder and the
# duration cap). It refuses under CLAUDECODE.
#
# THIS RUNNER MAKES NO AWS WRITE. The `aws ecs stop-task` is the human's command (decision F): the runner picks
# the task READ-ONLY, prints the exact short task ID and the exact stop block, and waits (bounded) for the human
# to signal that the command was run. Everything else it does is read-only.
#
# Usage (as the manifest's runner array):
#   experiments/runners/api-task-stop.sh --clients N --interval S --load-seconds D --max-requests M
#       --gate-after-seconds G --gate-wait-seconds W --recovery-wait-seconds R --abandon-wait-seconds A
#       --sample-seconds S2
#
# Timeline (all UTC times are in events.jsonl):
#   1. Refusals before any AWS call (bad arguments exit 3, missing variables exit 2), then read-only baseline:
#      the api service has desired >= 1 and running >= 1, desired <= the manifest's ecsMaxTasks, /readyz is
#      200 (load-tests/async-probe.sh --phase ready-once). The running task IDs are the baseline set.
#   2. Start, in the background: the readiness loop (every S2 s), the job poll loop (every 20 s), and the light
#      async load (load-tests/async-probe.sh --phase load: N clients, one request every S seconds each, at most M
#      requests, D seconds). Start the ECS sampler (this runner's own loop).
#      The load OUTLASTS the gate wait (load seconds >= G + W + 30, enforced), so jobs are in flight whenever the
#      human stops the task within W. The stop-signalled event records loadRunningAtStop and the number of jobs
#      not yet terminal at the stop; a stop with no such jobs is labelled "no in-flight jobs" (recorded, exit 1).
#   3. THE GATE, G seconds after the load starts (so jobs are in flight): the runner lists the api tasks whose desired
#      status is RUNNING, reads each one's lastStatus with describe-tasks (read-only), keeps only those whose
#      lastStatus is RUNNING (a PENDING or PROVISIONING task is never chosen), picks the first by short task ID, and
#      REFUSES (records no-running-task-at-gate, exit 1) when there is none. It PRINTS the stop block with that short
#      task ID only: the block looks the full task ARN up inside the human's own terminal when it runs, so the ARN
#      (which holds the account number) is never printed, recorded or written to a file. The human
#      runs the block in a separate terminal with the admin profile. The block writes the stop-task response and
#      a marker file whose content is the UTC time the command returned. The runner polls for the marker every 2 s
#      for at most W seconds. No marker: recorded as "no stop signalled", the run ends (exit 1), nothing is
#      stopped by the runner.
#   4. After the marker: sample ECS every S2 s and /readyz; record when a REPLACEMENT task (a running task ID not
#      in the baseline set) is first seen and when readiness returns, for at most R seconds. Readiness is
#      confirmed by two 200s in a row after the last non-200: the event records secondConsecutive200Utc (the
#      confirming one), first200Utc (the first of the two) and readinessLost. It is accepted only after a loss was
#      seen or after a 90 s grace; a loss first seen after the grace is still visible in ready-samples.tsv.
#   5. Keep polling the jobs until every job is terminal or A seconds after the stop (a job in flight when the
#      task died reads as FAILED JOB_ABANDONED only after services.jobs.staleAfterMs, 300000 ms, so A should be
#      at least 330). JOB_ABANDONED is recorded as observed.
#   6. REPLAY: every recorded request is sent again with the SAME idempotency key and body
#      (load-tests/async-probe.sh --phase replay); each response is recorded as observed (L10, Phase 10 G3).
#   7. Collect read-only: the service description with its events, the running and stopped tasks of the service
#      with start and stop times and stop codes. Make every raw file read-only and write SHA256SUMS.
#
# Raw files under $SC_RUN_DIR/metrics: context.json, events.jsonl (every step with its UTC time),
#   ecs-samples.jsonl (every S2 s: desired, running, pending, deployments, running task IDs, taskStatuses = each
#   listed task's short ID and lastStatus, the latest service events),
#   api-probe/ (requests-w*.tsv, ready-samples.tsv, job-polls.tsv, replays.tsv, probe-meta.json),
#   stop-task-response.json (the human's block response with the short task ID, never an ARN), stop-marker.txt,
#   service-final.json, tasks-final.json (short taskId, never an ARN), SHA256SUMS. The control files (marker, stop files) are in $SC_RUN_DIR/control, outside
#   metrics. The run folder is outside the repository (scripts/run-experiment.sh default results directory).
#
# Required environment (names only): AWS_PROFILE (scholarchain, the human's), SCHOLARCHAIN_STATE_BUCKET,
#   SCHOLARCHAIN_API_URL (https://<api-id>.execute-api.<region>.amazonaws.com), SCHOLARCHAIN_ECS_CLUSTER,
#   SCHOLARCHAIN_ECS_API_SERVICE.
# Exit codes: 0 the stop was signalled, a replacement task was seen, readiness returned, the jobs were polled
#   and the replays were recorded; 1 anything else (every outcome is recorded, a missing stop signal or no
#   replacement is a result); 2 refused; 3 bad usage.
# Rollback: nothing is created or deleted in AWS by this runner. If the replacement task does not come up,
#   the human forces a new deployment of the service (a human AWS write, not part of this runner).

set -euo pipefail

# shellcheck source=experiments/runners/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

clients=2
interval=8
load_seconds=240
max_requests=60
gate_after=25
gate_wait=150
recovery_wait=420
abandon_wait=360
sample_seconds=5
while [[ $# -gt 0 ]]; do
  case "$1" in
    --clients | --interval | --load-seconds | --max-requests | --gate-after-seconds | --gate-wait-seconds | --recovery-wait-seconds | --abandon-wait-seconds | --sample-seconds)
      [[ $# -ge 2 ]] || sc_usage_error "$1 needs a value"
      case "$1" in
        --clients) clients="$2" ;;
        --interval) interval="$2" ;;
        --load-seconds) load_seconds="$2" ;;
        --max-requests) max_requests="$2" ;;
        --gate-after-seconds) gate_after="$2" ;;
        --gate-wait-seconds) gate_wait="$2" ;;
        --recovery-wait-seconds) recovery_wait="$2" ;;
        --abandon-wait-seconds) abandon_wait="$2" ;;
        --sample-seconds) sample_seconds="$2" ;;
      esac
      shift 2
      ;;
    -h | --help)
      sed -n '2,/^$/p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
      exit 0
      ;;
    *) sc_usage_error "unknown argument: $1" ;;
  esac
done
for v in clients interval load_seconds max_requests gate_after gate_wait recovery_wait abandon_wait sample_seconds; do
  [[ "${!v}" =~ ^[0-9]+$ ]] || sc_usage_error "the value of --${v//_/-} must be an integer"
done
[[ "${clients}" -ge 1 && "${clients}" -le 10 ]] || sc_usage_error "--clients must be 1 to 10"
[[ "${interval}" -ge 1 && "${interval}" -le 60 ]] || sc_usage_error "--interval must be 1 to 60"
[[ "${load_seconds}" -ge 30 && "${load_seconds}" -le 300 ]] || sc_usage_error "--load-seconds must be 30 to 300"
[[ "${max_requests}" -ge "${clients}" && "${max_requests}" -le 200 ]] || sc_usage_error "--max-requests must be at least --clients and at most 200"
[[ "${gate_after}" -ge 10 ]] || sc_usage_error "--gate-after-seconds must be at least 10"
# the load must outlast the whole gate wait, or a slow human stops a task with no jobs in flight (Q1)
[[ $((gate_after + gate_wait + 30)) -le "${load_seconds}" ]] || sc_usage_error "--load-seconds must be at least --gate-after-seconds + --gate-wait-seconds + 30 (the load must outlast the gate wait so jobs are in flight at the stop)"
[[ "${gate_wait}" -ge 30 && "${gate_wait}" -le 900 ]] || sc_usage_error "--gate-wait-seconds must be 30 to 900"
[[ "${recovery_wait}" -ge 60 && "${recovery_wait}" -le 1200 ]] || sc_usage_error "--recovery-wait-seconds must be 60 to 1200"
[[ "${abandon_wait}" -ge 330 && "${abandon_wait}" -le 900 ]] || sc_usage_error "--abandon-wait-seconds must be 330 to 900 (jobs read as abandoned only after 300 s)"
[[ "${sample_seconds}" -ge 3 && "${sample_seconds}" -le 60 ]] || sc_usage_error "--sample-seconds must be 3 to 60"

exp_init
sc_need_tool aws curl
cluster="${SCHOLARCHAIN_ECS_CLUSTER:-}"
service="${SCHOLARCHAIN_ECS_API_SERVICE:-}"
api_url="${SCHOLARCHAIN_API_URL:-}"
exp_need_var SCHOLARCHAIN_ECS_CLUSTER "${cluster}"
exp_need_var SCHOLARCHAIN_ECS_API_SERVICE "${service}"
exp_need_var SCHOLARCHAIN_API_URL "${api_url}"
[[ "${cluster}" =~ ^[A-Za-z0-9_-]+$ ]] || sc_refuse "SCHOLARCHAIN_ECS_CLUSTER has unexpected characters"
[[ "${service}" =~ ^[A-Za-z0-9_-]+$ ]] || sc_refuse "SCHOLARCHAIN_ECS_API_SERVICE has unexpected characters"
[[ "${clients}" -le "${SC_MAX_CONCURRENCY}" ]] || sc_refuse "--clients ${clients} exceeds the manifest's maxConcurrency ${SC_MAX_CONCURRENCY}"
[[ "${SC_ECS_MAX_TASKS}" -ge 1 ]] || sc_refuse "the manifest allows no ECS task"
[[ -f "${exp_repo_root}/load-tests/async-probe.sh" ]] || sc_refuse "load-tests/async-probe.sh is missing"
probe="${exp_repo_root}/load-tests/async-probe.sh"
need=$((60 + gate_after + gate_wait + recovery_wait + abandon_wait + 180))
[[ "${need}" -le $((SC_DURATION_CAP_SECONDS - 200)) ]] || sc_refuse "the phases need up to about ${need}s but the duration cap is ${SC_DURATION_CAP_SECONDS}s and the loops stop 200 s before it"

control="${SC_RUN_DIR}/control"
mkdir "${control}" || sc_refuse "the control folder already exists: ${control} (a run folder is used once)"
marker="${control}/human-stop-done"
stop_resp="${control}/stop-task-response.json"
probe_dir="${SC_RUN_DIR}/metrics/api-probe"
# the loops, the recovery wait and the replay cut stop 200 s before the duration cap, so the final collect calls
# (up to 4 reads of 40 s each) and the hashing cannot run past the cap
deadline="$(exp_deadline_epoch 200)"

ev() { # EVENT [JSON_OBJECT]: one line in events.jsonl with the UTC time
  local extra="${2:-}"
  [[ -n "${extra}" ]] || extra='{}'
  exp_log_line events.jsonl "$(jq -cn --arg t "$(sc_utc_now)" --arg e "$1" --argjson x "${extra}" '{utc: $t, event: $e} + $x')"
}

load_pid=""
ready_pid=""
poll_pid=""
stop_background() {
  local p
  for p in "${load_pid}" "${ready_pid}" "${poll_pid}"; do
    [[ -z "${p}" ]] || kill "${p}" 2> /dev/null || true
  done
}
trap 'exp_cleanup; stop_background' EXIT

ecs_desc() { # service description JSON (read-only, one try)
  exp_aws_once ecs describe-services --cluster "${cluster}" --services "${service}" --output json \
    --query 'services[0].{desired: desiredCount, running: runningCount, pending: pendingCount, status: status,
      deployments: deployments[].{status: status, rollout: rolloutState, desired: desiredCount, running: runningCount, pending: pendingCount},
      events: events[0:5].{at: createdAt, message: message}}'
}

running_ids() { # short task IDs of running tasks, sorted, one per line
  exp_aws_once ecs list-tasks --cluster "${cluster}" --service-name "${service}" --desired-status RUNNING --output text --query 'taskArns[]' \
    | tr '\t' '\n' | sed 's#.*/##' | sed '/^$/d' | sort
}

running_status_json() { # JSON array [{taskId, lastStatus}] sorted by short task ID, for the tasks list-tasks reports as desired RUNNING
  # list-tasks --desired-status RUNNING also lists tasks whose lastStatus is still PROVISIONING or PENDING, so the
  # status comes from describe-tasks (read-only, one try each). Only short task IDs leave this function.
  local arns
  arns="$(exp_aws_once ecs list-tasks --cluster "${cluster}" --service-name "${service}" --desired-status RUNNING --output text --query 'taskArns[]' \
    | tr '\t' '\n' | sed '/^$/d' | head -n 50)" || return 1
  if [[ -z "${arns}" ]]; then
    printf '[]\n'
    return 0
  fi
  # shellcheck disable=SC2086
  exp_aws_once ecs describe-tasks --cluster "${cluster}" --tasks ${arns} --output json --query 'tasks[].{taskArn: taskArn, lastStatus: lastStatus}' \
    | jq -c 'map({taskId: (.taskArn | split("/") | last), lastStatus: .lastStatus}) | sort_by(.taskId)'
}

sc_step "1/7 context and baseline" "refusals, then read-only checks"
exp_context "$(jq -cn --arg c "${cluster}" --arg s "${service}" --argjson n "${clients}" --argjson i "${interval}" --argjson d "${load_seconds}" \
  --argjson m "${max_requests}" --argjson g "${gate_after}" --argjson w "${gate_wait}" --argjson r "${recovery_wait}" --argjson a "${abandon_wait}" \
  '{experiment: "api-task-stop", ecsCluster: $c, ecsService: $s, clients: $n, intervalSeconds: $i, loadSeconds: $d, maxRequests: $m,
    gateAfterSeconds: $g, gateWaitSeconds: $w, recoveryWaitSeconds: $r, abandonWaitSeconds: $a, requestMode: "async"}')"
exp_new_log events.jsonl
exp_new_log ecs-samples.jsonl
base_desc="$(ecs_desc)" || sc_fail "could not read the api service"
printf '%s\n' "${base_desc}" | exp_put service-baseline.json
desired="$(jq -r '.desired' <<< "${base_desc}")"
running="$(jq -r '.running' <<< "${base_desc}")"
[[ "${desired}" =~ ^[0-9]+$ && "${desired}" -ge 1 ]] || sc_refuse "the api service has desired ${desired}: nothing to stop"
[[ "${running}" =~ ^[0-9]+$ && "${running}" -ge 1 ]] || sc_refuse "the api service has no running task"
[[ "${desired}" -le "${SC_ECS_MAX_TASKS}" ]] || sc_refuse "the api service desired ${desired} exceeds the manifest's ecsMaxTasks ${SC_ECS_MAX_TASKS}"
mapfile -t base_ids < <(running_ids)
[[ "${#base_ids[@]}" -ge 1 ]] || sc_refuse "no running api task found"
ready0="$(bash "${probe}" --aws "${api_url}" --phase ready-once --out-dir "${SC_RUN_DIR}/metrics/unused" 2> /dev/null)" || ready0="000"
[[ "${ready0}" == "200" ]] || sc_refuse "/readyz answered ${ready0}: the api must be ready before the experiment"
ev baseline "$(jq -cn --argjson d "${desired}" --argjson r "${running}" --argjson ids "$(printf '%s\n' "${base_ids[@]}" | jq -R . | jq -cs .)" \
  '{desired: $d, running: $r, runningTaskIds: $ids}')"

sc_step "2/7 load" "light async load, readiness loop, job poll loop, ECS sampler"
load_start="$(date +%s)"
ev load-start
bash "${probe}" --aws "${api_url}" --phase load --out-dir "${probe_dir}" --clients "${clients}" --interval "${interval}" \
  --duration "${load_seconds}" --max-requests "${max_requests}" > "${control}/load.log" 2>&1 &
load_pid=$!
# the load phase creates the probe folder; the loops need it to exist
for _ in 1 2 3 4 5 6 7 8 9 10; do
  [[ -d "${probe_dir}" ]] && break
  sleep 1
done
[[ -d "${probe_dir}" ]] || sc_fail "the load phase did not create ${probe_dir}"
bash "${probe}" --aws "${api_url}" --phase ready-loop --out-dir "${probe_dir}" --every "${sample_seconds}" --until-epoch "${deadline}" --request-timeout 15 \
  --stop-file "${control}/ready.stop" > "${control}/ready.log" 2>&1 &
ready_pid=$!
bash "${probe}" --aws "${api_url}" --phase poll-loop --out-dir "${probe_dir}" --every 20 --until-epoch "${deadline}" --request-timeout 15 \
  --stop-file "${control}/poll.stop" --until-all-terminal > "${control}/poll.log" 2>&1 &
poll_pid=$!

sample_ecs() { # one ECS sample line with the running task IDs
  local d ids st
  d="$(ecs_desc 2> /dev/null)" || d='{"error":"describe-services failed"}'
  ids="$(running_ids 2> /dev/null | jq -R . | jq -cs . 2> /dev/null)" || ids="null"
  [[ -n "${ids}" ]] || ids="null"
  # lastStatus per listed task (PROVISIONING, PENDING, RUNNING ...), so "replacement RUNNING" is observed, not inferred
  st="$(running_status_json 2> /dev/null)" || st="null"
  [[ -n "${st}" ]] || st="null"
  exp_log_line ecs-samples.jsonl "$(jq -cn --arg t "$(sc_utc_now)" --argjson d "${d}" --argjson ids "${ids}" --argjson st "${st}" \
    '{utc: $t, service: $d, runningTaskIds: $ids, taskStatuses: $st}')"
  printf '%s\n' "${ids}"
}

# sample until the gate time
while [[ "$(date +%s)" -lt $((load_start + gate_after)) ]]; do
  sample_ecs > /dev/null
  sleep "${sample_seconds}"
done

sc_step "3/7 the gate" "the human stops one api task; the runner does not"
# Only a task whose lastStatus is RUNNING is chosen (list-tasks --desired-status RUNNING also lists PROVISIONING and
# PENDING tasks, and stopping one of those would test nothing). The status comes from describe-tasks.
gate_status="$(running_status_json 2> /dev/null)" || gate_status=""
jq -e 'type == "array"' > /dev/null 2>&1 <<< "${gate_status}" || gate_status="[]"
gate_listed="$(jq 'length' <<< "${gate_status}")"
mapfile -t gate_ids < <(jq -r '.[] | select(.lastStatus == "RUNNING") | .taskId' <<< "${gate_status}" | sort)
if [[ "${#gate_ids[@]}" -lt 1 ]]; then
  ev no-running-task-at-gate "$(jq -cn --argjson n "${gate_listed}" --argjson s "${gate_status}" '{listedDesiredRunning: $n, taskStatuses: $s, note: "no listed task has lastStatus RUNNING (or the read failed): nothing is offered to stop"}')"
  sc_fail "no api task with lastStatus RUNNING at the gate (${gate_listed} listed as desired RUNNING): refused, nothing was offered to stop"
fi
chosen="${gate_ids[0]}"
[[ "${chosen}" =~ ^[a-f0-9]{16,64}$ ]] || sc_fail "the chosen task ID has an unexpected form"
ev gate-printed "$(jq -cn --arg t "${chosen}" --argjson n "${#gate_ids[@]}" --argjson l "${gate_listed}" --argjson s "${gate_status}" \
  '{chosenTaskId: $t, runningTasks: $n, listedDesiredRunning: $l, chosenLastStatus: "RUNNING", taskStatuses: $s}')"
# The block resolves the task ARN INSIDE THE HUMAN'S TERMINAL when it runs: the ARN holds the account number, so it is
# never printed here, never written to a file and never part of a recorded command text. The escaped dollar signs and
# quotes below print literally; the human's shell expands them.
cat << EOF

==================== HUMAN ACTION: stop ONE api task now ====================
Chosen read-only from the tasks whose lastStatus is RUNNING (${#gate_ids[@]} of ${gate_listed} listed). Short task ID: ${chosen}
To re-check the choice yourself (read-only; the ARN is not printed, only its status):
  AWS_PROFILE=scholarchain-ro aws ecs list-tasks --region ${SC_REGION} --cluster ${cluster} --service-name ${service} --desired-status RUNNING --query "length(taskArns[?ends_with(@, '/${chosen}')])" --output text
Run THIS block in a separate terminal with the admin profile (an AWS write, decision F). It looks the ARN up in your
terminal and refuses when the lookup finds nothing (empty or None):
  T="\$(AWS_PROFILE=scholarchain-ro aws ecs list-tasks --region ${SC_REGION} --cluster ${cluster} --service-name ${service} --desired-status RUNNING --query "taskArns[?ends_with(@, '/${chosen}')]|[0]" --output text)"; [ -n "\$T" ] && [ "\$T" != None ] && AWS_PROFILE=scholarchain aws ecs stop-task --region ${SC_REGION} --cluster ${cluster} --task "\$T" --reason "experiment F-api planned api task stop" --output json --query 'task.{lastStatus: lastStatus, desiredStatus: desiredStatus, stopCode: stopCode}' > ${stop_resp} && date -u +%Y-%m-%dT%H:%M:%SZ > ${marker}; unset T
Do not paste the ARN anywhere. The runner waits up to ${gate_wait} s for the file ${marker}. The load keeps running.
============================================================================

EOF
gate_end=$(($(date +%s) + gate_wait))
signalled="no"
tick=0
while [[ "$(date +%s)" -lt "${gate_end}" && "$(date +%s)" -lt "${deadline}" ]]; do
  if [[ -s "${marker}" ]]; then
    signalled="yes"
    break
  fi
  tick=$((tick + 1))
  [[ $((tick % 3)) -ne 0 ]] || sample_ecs > /dev/null
  sleep 2
done
if [[ "${signalled}" != "yes" ]]; then
  ev no-stop-signalled "$(jq -cn --argjson w "${gate_wait}" '{waitedSeconds: $w}')"
  touch "${control}/ready.stop" "${control}/poll.stop"
  wait "${load_pid}" 2> /dev/null || true
  wait "${ready_pid}" "${poll_pid}" 2> /dev/null || true
  sc_fail "no stop signal within ${gate_wait}s: recorded as 'no stop signalled'; nothing was stopped"
fi
stop_time="$(tr -d '[:space:]' < "${marker}")"
stop_epoch="$(date -d "${stop_time}" +%s 2> /dev/null || date +%s)"
printf '%s\n' "${stop_time}" | exp_put stop-marker.txt
# The human's block asks for no ARN. Whatever the file holds, a task ARN field is dropped and the short task ID of the
# chosen task is added, so no raw file carries the account number.
if [[ -s "${stop_resp}" ]]; then
  if jq -e 'type == "object"' "${stop_resp}" > /dev/null 2>&1; then
    jq --arg id "${chosen}" 'del(.taskArn, .taskId) | {stoppedTaskId: $id, response: .}' "${stop_resp}" | exp_put stop-task-response.json
  else
    jq -n --arg id "${chosen}" '{stoppedTaskId: $id, response: null, note: "the stop response file was not a JSON object; its text is not copied"}' | exp_put stop-task-response.json
  fi
fi
load_running="no"
if kill -0 "${load_pid}" 2> /dev/null && [[ ! -e "${probe_dir}/load-finished.txt" ]]; then
  load_running="yes"
fi
# jobs submitted before the stop whose latest poll at or before the stop is not terminal, or that were not polled
# yet (the poll loop runs every 20 s, so this is an estimate with that resolution)
inflight="$(awk -F'\t' -v s="${stop_epoch}" -v st="${stop_time}" '
  FILENAME ~ /requests-w/ { if ($1 != "start_epoch_s" && $10 != "" && $1 + 0 <= s) jobs[$10] = 1; next }
  FILENAME ~ /job-polls/ { if ($1 != "utc" && $1 <= st) state[$2] = $4; next }
  END { n = 0; for (j in jobs) if (state[j] != "SUCCEEDED" && state[j] != "FAILED") n++; print n }
' "${probe_dir}"/requests-w*.tsv "${probe_dir}/job-polls.tsv" 2> /dev/null || echo 0)"
[[ "${inflight}" =~ ^[0-9]+$ ]] || inflight=0
ev stop-signalled "$(jq -cn --arg t "${stop_time}" --arg id "${chosen}" --arg lr "${load_running}" --argjson n "${inflight}" \
  '{humanStopReturnedAtUtc: $t, stoppedTaskId: $id, loadRunningAtStop: ($lr == "yes"), nonTerminalJobsAtStop: $n, resolutionNote: "UPPER-BOUND estimate from job polls every 20 s: a job may have finished between its last poll and the stop. Exit 0 does not require abandonedJobsObserved > 0; state the JOB_ABANDONED result from jobs-polled.abandonedJobsObserved and job-polls.tsv"}')"
if [[ "${load_running}" != "yes" || "${inflight}" -eq 0 ]]; then
  ev no-in-flight-jobs "$(jq -cn --arg lr "${load_running}" --argjson n "${inflight}" '{loadRunningAtStop: ($lr == "yes"), nonTerminalJobsAtStop: $n}')"
fi

sc_step "4/7 recovery" "replacement task and readiness, bounded by ${recovery_wait}s"
replacement=""
ready_back=""
ready_lost="false"
rec_end=$((stop_epoch + recovery_wait))
[[ "${rec_end}" -le "${deadline}" ]] || rec_end="${deadline}"
while [[ "$(date +%s)" -lt "${rec_end}" ]]; do
  ids_json="$(sample_ecs)"
  if [[ -z "${replacement}" ]]; then
    new_id="$(jq -r --argjson b "$(printf '%s\n' "${base_ids[@]}" | jq -R . | jq -cs .)" '(((. // []) - $b) | .[0]) // empty' <<< "${ids_json}" 2> /dev/null || true)"
    if [[ -n "${new_id}" && "${new_id}" != "${chosen}" ]]; then
      replacement="${new_id}"
      # list-tasks --desired-status RUNNING also lists tasks still PROVISIONING or PENDING: this is when the
      # replacement was first SEEN, not when it ran. Its running time is startedAt in tasks-final.json.
      ev replacement-started "$(jq -cn --arg t "${replacement}" '{replacementTaskId: $t, note: "first seen in list-tasks RUNNING (may be PENDING); running time is startedAt in tasks-final.json"}')"
    fi
  fi
  if [[ -z "${ready_back}" ]]; then
    # readiness returns when two consecutive 200s follow a loss; the event records the SECOND 200 (the one that
    # confirms it) and the first 200 after the last non-200. readinessLost is false when no sample after the stop
    # was non-200 (the stop was not seen by readiness at this sampling resolution).
    ok="$(awk -F'\t' -v s="${stop_epoch}" '$2 >= s {if ($3 == "200") {n++; if (n == 1) f = $1; if (n >= 2 && second == "") {second = $1; first200 = f}} else {n = 0; lost = 1; second = ""; first200 = ""}} END {print second "|" first200 "|" (lost ? "true" : "false")}' "${probe_dir}/ready-samples.tsv" 2> /dev/null || true)"
    IFS='|' read -r r_second r_first r_lost <<< "${ok}" || true
    # accept only after a loss was seen, or after a 90 s grace (a stop that readiness never showed is then recorded
    # with readinessLost false, not mistaken for a recovery that came before the loss)
    if [[ -n "${r_second:-}" && ( "${r_lost:-false}" == "true" || "$(date +%s)" -ge $((stop_epoch + 90)) ) ]]; then
      ready_back="${r_second}"
      ready_lost="${r_lost:-false}"
      ev readiness-returned "$(jq -cn --arg t "${r_second}" --arg f "${r_first:-}" --argjson l "${ready_lost}" \
        '{secondConsecutive200Utc: $t, first200Utc: $f, readinessLost: $l, note: "samples every 5 s; calls that time out make the interval longer (each row has its own time)"}')"
    fi
  fi
  [[ -z "${replacement}" || -z "${ready_back}" ]] || break
  sleep "${sample_seconds}"
done
[[ -n "${replacement}" ]] || ev replacement-not-seen "$(jq -cn --argjson r "${recovery_wait}" '{waitedSeconds: $r}')"
[[ -n "${ready_back}" ]] || ev readiness-not-back "$(jq -cn --argjson r "${recovery_wait}" '{waitedSeconds: $r}')"

sc_step "5/7 jobs" "poll until every job is terminal or ${abandon_wait}s after the stop"
ab_end=$((stop_epoch + abandon_wait))
[[ "${ab_end}" -le "${deadline}" ]] || ab_end="${deadline}"
while kill -0 "${poll_pid}" 2> /dev/null && [[ "$(date +%s)" -lt "${ab_end}" ]]; do
  sample_ecs > /dev/null
  sleep 10
done
touch "${control}/poll.stop" "${control}/ready.stop"
wait "${load_pid}" 2> /dev/null || true
wait "${poll_pid}" "${ready_pid}" 2> /dev/null || true
abandoned="$(awk -F'\t' '$1 != "utc" && $6 == "JOB_ABANDONED" {a[$2] = 1} END {n = 0; for (j in a) n++; print n}' "${probe_dir}/job-polls.tsv" 2> /dev/null || echo 0)"
[[ "${abandoned}" =~ ^[0-9]+$ ]] || abandoned=0
ev jobs-polled "$(jq -cn --argjson n "${abandoned}" '{abandonedJobsObserved: $n}')"

sc_step "6/7 replay" "same idempotency key, same body, once each; stops sending 90 s before the duration cap"
ev replay-start
replay_rc=0
bash "${probe}" --aws "${api_url}" --phase replay --out-dir "${probe_dir}" --request-timeout 20 --until-epoch $((deadline - 90)) \
  > "${control}/replay.log" 2>&1 || replay_rc=$?
ev replay-end "$(jq -cn --argjson rc "${replay_rc}" '{exitCode: $rc, note: "a replay phase cut by the deadline writes a deadline row in replays.tsv"}')"
ev collect-start

sc_step "7/7 collect" "service and task records (read-only), then read-only raw files and SHA256SUMS"
exp_aws_once ecs describe-services --cluster "${cluster}" --services "${service}" --output json \
  --query 'services[0].{desired: desiredCount, running: runningCount, pending: pendingCount, events: events[0:50].{at: createdAt, message: message}}' \
  | exp_put service-final.json || sc_fail "service-final.json was not written"
all_arns="$( (
  exp_aws_once ecs list-tasks --cluster "${cluster}" --service-name "${service}" --desired-status RUNNING --output text --query 'taskArns[]'
  exp_aws_once ecs list-tasks --cluster "${cluster}" --service-name "${service}" --desired-status STOPPED --output text --query 'taskArns[]'
) | tr '\t' '\n' | sed '/^$/d' | head -n 50)" || all_arns=""
if [[ -n "${all_arns}" ]]; then
  # shellcheck disable=SC2086
  exp_aws_once ecs describe-tasks --cluster "${cluster}" --tasks ${all_arns} --output json \
    --query 'tasks[].{taskArn: taskArn, lastStatus: lastStatus, desiredStatus: desiredStatus, createdAt: createdAt, startedAt: startedAt, stoppedAt: stoppedAt, stopCode: stopCode, stoppedReason: stoppedReason, exitCodes: containers[].exitCode}' \
    | jq 'map(.taskId = (.taskArn | split("/") | last) | del(.taskArn))' \
    | exp_put tasks-final.json || sc_fail "tasks-final.json was not written"
else
  printf '[]\n' | exp_put tasks-final.json
fi
cp "${control}/load.log" "${control}/ready.log" "${control}/poll.log" "${control}/replay.log" "${SC_RUN_DIR}/metrics/" 2> /dev/null || true
for f in "${probe_dir}"/* "${SC_RUN_DIR}"/metrics/*.log "${SC_RUN_DIR}"/metrics/*.jsonl; do
  [[ -f "${f}" ]] && chmod a-w "${f}"
done
(
  set -o noclobber
  cd "${SC_RUN_DIR}/metrics"
  : > "${SC_RUN_DIR}/control/sums.list"
  while IFS= read -r -d '' f; do
    printf '%s\n' "${f}" >> "${SC_RUN_DIR}/control/sums.list"
  done < <(find . -type f ! -name SHA256SUMS -print0 | sort -z)
  while IFS= read -r f; do
    sha256sum "${f}"
  done < "${SC_RUN_DIR}/control/sums.list" > SHA256SUMS
)
chmod a-w "${SC_RUN_DIR}/metrics/SHA256SUMS"

problems=0
[[ -n "${replacement}" ]] || problems=1
[[ -n "${ready_back}" ]] || problems=1
[[ "${replay_rc}" -eq 0 ]] || problems=1
if [[ "${load_running}" != "yes" || "${inflight}" -eq 0 ]]; then
  # nothing was in flight: the JOB_ABANDONED observation is missing, a recorded result and not a pass
  sc_fail "experiment ${SC_EXPERIMENT_ID}: NO IN-FLIGHT JOBS at the stop (loadRunningAtStop ${load_running}, non-terminal jobs ${inflight}): the JOB_ABANDONED observation is missing; replacement '${replacement:-none}', readiness back '${ready_back:-no}', readinessLost ${ready_lost}. A recorded result, not a pass."
fi
if [[ "${problems}" -ne 0 ]]; then
  sc_fail "experiment ${SC_EXPERIMENT_ID} recorded a problem: replacement '${replacement:-none}', readiness back '${ready_back:-no}', replay exit ${replay_rc} (all recorded)"
fi
sc_pass "experiment ${SC_EXPERIMENT_ID}: task ${chosen} stopped by the human, replacement ${replacement}, readiness back at ${ready_back}, replays recorded"
