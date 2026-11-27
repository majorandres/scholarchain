#!/usr/bin/env bash
# failure-recovery.sh: the runner of experiment F, one safe failure. HUMAN USE ONLY, through
# scripts/run-experiment.sh.
#
# The failure: one embedding run-task job (a small units file) is stopped part-way with `aws ecs stop-task`
# (a planned worker termination of the experiment's own one-off task). The recovery: the same job, the same
# units file, is started again. The embedding job is idempotent (units already written are skipped), so the
# second run's logs show the resume and no duplicates. Nothing is deleted, scaled or repaired, and no
# infrastructure changes, so it is safe in the course account. A poison message or dead-letter demonstration
# is not possible: no module consumes the embedding-work queue (decision H1 known gap). The worker-service
# does not change this experiment: it never embeds, and the runner refuses its task definition.
#
# Usage (as the manifest's runner array):
#   experiments/runners/failure-recovery.sh --stop-after-seconds N --sample-seconds S --max-units M
# --max-units M (required) is the per-run vector budget (L4), passed to both worker runs as `--max-units M`;
# EmbedMain requires the flag and fails closed without it. A run stopped by the cap alone exits 0.
#
# AWS writes: `ecs run-task` twice (one attempt each) and `ecs stop-task` once. Reads: describe-tasks, logs.
# Raw files under $SC_RUN_DIR/metrics (each created once): context.json, queue-metrics-note.txt,
#   task-launch.jsonl, task-samples.jsonl, stop-task.json, task-final.json (both runs), worker-logs.json.
#
# Required environment (names only): AWS_PROFILE (scholarchain), SCHOLARCHAIN_STATE_BUCKET,
#   SCHOLARCHAIN_ECS_CLUSTER, SCHOLARCHAIN_WORKER_TASK_DEF, SCHOLARCHAIN_APP_SUBNETS,
#   SCHOLARCHAIN_WORKER_SECURITY_GROUP, SCHOLARCHAIN_WORKER_LOG_GROUP, SCHOLARCHAIN_EMBED_UNITS_URI.
# Optional: SCHOLARCHAIN_WORKER_CONTAINER (default worker).
# Exit codes: 0 the first task was stopped by the experiment and the second ran to exit code 0; 1 anything else
#   (everything is recorded); 2 refused; 3 bad usage.
# Rollback: nothing to undo. The embedding outputs are the job's own idempotent writes.

set -euo pipefail

# shellcheck source=experiments/runners/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

stop_after=60
sample_seconds=10
max_units=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    --max-units)
      [[ $# -ge 2 ]] || sc_usage_error "--max-units needs a value"
      max_units="$2"
      shift 2
      ;;
    --stop-after-seconds)
      [[ $# -ge 2 ]] || sc_usage_error "--stop-after-seconds needs a value"
      stop_after="$2"
      shift 2
      ;;
    --sample-seconds)
      [[ $# -ge 2 ]] || sc_usage_error "--sample-seconds needs a value"
      sample_seconds="$2"
      shift 2
      ;;
    *) sc_usage_error "unknown argument: $1" ;;
  esac
done
[[ "${stop_after}" =~ ^[0-9]+$ && "${stop_after}" -ge 10 && "${stop_after}" -le 600 ]] || sc_usage_error "--stop-after-seconds must be 10 to 600"
[[ "${sample_seconds}" =~ ^[0-9]+$ && "${sample_seconds}" -ge 5 ]] || sc_usage_error "--sample-seconds must be an integer of at least 5"
[[ "${max_units}" =~ ^[1-9][0-9]*$ ]] || sc_usage_error "--max-units N is required (the per-run vector budget, passed to the worker as --max-units)"

exp_init
sc_need_tool aws
[[ "${SC_ECS_MAX_TASKS}" -ge 1 ]] || sc_refuse "the manifest allows no ECS task"
exp_ecs_env
uri="${SCHOLARCHAIN_EMBED_UNITS_URI:-}"
exp_need_var SCHOLARCHAIN_EMBED_UNITS_URI "${uri}"
deadline="$(exp_deadline_epoch 60)"

sc_step "1/6 context" "run settings and the queue-metrics note"
exp_context "$(jq -cn --arg u "${uri}" --argjson s "${stop_after}" '{experiment: "failure-recovery", unitsUri: $u, stopAfterSeconds: $s}')"
exp_queue_note
exp_new_log task-launch.jsonl
exp_new_log task-samples.jsonl

sc_step "2/6 start" "the first embedding job (an AWS write, one attempt)"
first_rc=0
first="$(exp_ecs_run_job "${uri}" "run-1-to-be-stopped" "${max_units}")" || first_rc=$?
# Stop at once, before any polling or stop-task, when run-task returned no task (empty ARN or None, rc 3) or failed.
[[ "${first_rc}" -eq 0 && -n "${first}" && "${first}" != "None" ]] || sc_fail "the first run-task returned no task (code ${first_rc}; recorded in task-launch.jsonl): nothing is polled or stopped"
echo "first task ID: ${first##*/}"

sc_step "3/6 wait" "until the first task is RUNNING, then ${stop_after}s (bounded to 180s)"
running_deadline=$(($(date +%s) + 180))
while :; do
  desc="$(exp_ecs_describe "${first}" 2> /dev/null || echo '{}')"
  exp_log_line task-samples.jsonl "$(jq -c --arg t "$(sc_utc_now)" '{utc: $t, value: .}' <<< "${desc}" 2> /dev/null || echo '{}')"
  [[ "$(jq -r '.tasks[0].lastStatus // ""' <<< "${desc}" 2> /dev/null)" != "RUNNING" ]] || break
  [[ "$(date +%s)" -lt "${running_deadline}" ]] || break
  sleep "${sample_seconds}"
done
sleep "${stop_after}"

sc_step "4/6 failure" "stop that one task (a planned worker termination)"
stop_rc=0
stop_out="$(sc_aws_write ecs stop-task --cluster "${SCHOLARCHAIN_ECS_CLUSTER}" --task "${first}" \
  --reason "experiment F planned termination" --output json \
  --query 'task.{lastStatus: lastStatus, desiredStatus: desiredStatus, stopCode: stopCode, stoppedReason: stoppedReason}')" || stop_rc=$?
if [[ "${stop_rc}" -eq 0 ]]; then
  # the query leaves out the task ARN (it holds the account number); the short task ID is recorded instead
  jq --arg t "$(sc_utc_now)" --arg id "${first##*/}" '{stoppedByExperimentAtUtc: $t, taskId: $id, result: .}' <<< "${stop_out}" | exp_put stop-task.json
else
  jq -n --arg t "$(sc_utc_now)" --argjson rc "${stop_rc}" '{attemptedAtUtc: $t, error: "stop-task failed", exitCode: $rc}' | exp_put stop-task.json
fi
wait_rc=0
exp_ecs_wait_stopped "${sample_seconds}" "${deadline}" "${first}" || wait_rc=$?

sc_step "5/6 recovery" "the same job, the same units file, started again"
second=""
if [[ "${wait_rc}" -eq 0 ]]; then
  # an empty or None task from run-task (rc 3) or any failure leaves second empty: it is never polled
  second="$(exp_ecs_run_job "${uri}" "run-2-recovery" "${max_units}")" || second=""
  [[ "${second}" != "None" ]] || second=""
  [[ -z "${second}" ]] || echo "second task ID: ${second##*/}"
fi
if [[ -n "${second}" ]]; then
  exp_ecs_wait_stopped "${sample_seconds}" "${deadline}" "${second}" || wait_rc=$?
fi

sc_step "6/6 collect" "final state and logs of both runs (read-only)"
arns=("${first}")
[[ -z "${second}" ]] || arns+=("${second}")
final="$(exp_ecs_describe "${arns[@]}" 2> /dev/null || echo '{"error":"final describe-tasks failed"}')"
printf '%s\n' "${final}" | exp_put task-final.json
logs_json="$(jq -cn --argjson a "$(exp_ecs_logs run-1-stopped "${first}")" '[$a]')"
[[ -z "${second}" ]] || logs_json="$(jq -c --argjson b "$(exp_ecs_logs run-2-recovery "${second}")" '. + [$b]' <<< "${logs_json}")"
printf '%s\n' "${logs_json}" | exp_put worker-logs.json

second_ok="$(jq -r --arg a "${second}" 'if $a == "" then "no" else ([.tasks[]? | select(.taskId == ($a | split("/") | last)) | (.exitCodes // []) | all(. == 0)] | first // false | tostring) end' <<< "${final}" 2> /dev/null || echo no)"
if [[ "${stop_rc}" -ne 0 || "${wait_rc}" -ne 0 || -z "${second}" || "${second_ok}" != "true" ]]; then
  recovery_state="not started"
  [[ -z "${second}" ]] || recovery_state="started"
  sc_fail "experiment F recorded a problem: stop-task code ${stop_rc}, wait code ${wait_rc}, recovery run ${recovery_state}, recovery exit codes all zero: ${second_ok} (all recorded; raw results stay)"
fi
sc_pass "experiment ${SC_EXPERIMENT_ID}: first task stopped, recovery run exited 0"
