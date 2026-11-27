#!/usr/bin/env bash
# embedding-backlog.sh: OPTIONAL, separate measurement of the real embedding run (decision H1). It is NOT
# experiment C: C is the scaling-policy test of the worker-service (experiments/runners/queue-scaling.sh).
# No committed manifest uses this runner yet; a run needs its own manifest, human approval and a Voyage
# cost estimate (this runner calls Voyage through the worker task). No SQS consumer exists, so the embedding
# worker is a run-task job. This runner starts N parallel run-task jobs, each embedding its own units file,
# and measures them. It does not invent a queue or a consumer, and it records that queue metrics are not
# available.
#
# Usage (as the manifest's runner array):
#   experiments/runners/embedding-backlog.sh --jobs N --sample-seconds S --max-units M
# --max-units M (required) is each job's vector budget, passed to the worker as `--max-units M`.
#
# AWS writes (the human runs them by running this through run-experiment.sh): `aws ecs run-task`, N times,
# one attempt each, never more than N and never more than the manifest's ecsMaxTasks or maxConcurrency.
# Everything else is read-only (describe-tasks, logs).
# Raw files under $SC_RUN_DIR/metrics (each created once): context.json, queue-metrics-note.txt,
#   task-launch.jsonl, task-samples.jsonl (describe-tasks every S seconds until all tasks stopped),
#   task-final.json (the last description, with start, stop, exit codes and drain time), worker-logs.json
#   (each task's log events: progress, throughput, retries as the job logs them).
#
# Required environment (names only): AWS_PROFILE (scholarchain), SCHOLARCHAIN_STATE_BUCKET,
#   SCHOLARCHAIN_ECS_CLUSTER, SCHOLARCHAIN_WORKER_TASK_DEF, SCHOLARCHAIN_APP_SUBNETS (comma-separated),
#   SCHOLARCHAIN_WORKER_SECURITY_GROUP, SCHOLARCHAIN_WORKER_LOG_GROUP,
#   SCHOLARCHAIN_EMBED_UNITS_URIS (N s3:// units locations, separated by spaces, one per job).
# Optional: SCHOLARCHAIN_WORKER_CONTAINER (default worker).
# Exit codes: 0 all tasks stopped and every exit code 0; 1 a task failed, a launch failed or the cap was hit
#   (everything is recorded); 2 refused; 3 bad usage.
# Rollback: nothing is deleted or scaled. A task still running at the cap is stopped by the human
#   (aws ecs stop-task); the runner stops nothing.

set -euo pipefail

# shellcheck source=experiments/runners/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

jobs=""
sample_seconds=15
max_units=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    --max-units)
      [[ $# -ge 2 ]] || sc_usage_error "--max-units needs a value"
      max_units="$2"
      shift 2
      ;;
    --jobs)
      [[ $# -ge 2 ]] || sc_usage_error "--jobs needs a value"
      jobs="$2"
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
[[ "${jobs}" =~ ^[1-9][0-9]*$ ]] || sc_usage_error "--jobs must be a positive integer"
[[ "${max_units}" =~ ^[1-9][0-9]*$ ]] || sc_usage_error "--max-units N is required (the per-job vector budget)"
[[ "${sample_seconds}" =~ ^[0-9]+$ && "${sample_seconds}" -ge 5 ]] || sc_usage_error "--sample-seconds must be an integer of at least 5"

exp_init
sc_need_tool aws
[[ "${jobs}" -le "${SC_ECS_MAX_TASKS}" ]] || sc_refuse "--jobs ${jobs} exceeds the manifest's ecsMaxTasks ${SC_ECS_MAX_TASKS}"
[[ "${jobs}" -le "${SC_MAX_CONCURRENCY}" ]] || sc_refuse "--jobs ${jobs} exceeds the manifest's maxConcurrency ${SC_MAX_CONCURRENCY}"
exp_ecs_env
exp_need_var SCHOLARCHAIN_EMBED_UNITS_URIS "${SCHOLARCHAIN_EMBED_UNITS_URIS:-}"
read -r -a uris <<< "${SCHOLARCHAIN_EMBED_UNITS_URIS}"
[[ "${#uris[@]}" -eq "${jobs}" ]] || sc_refuse "SCHOLARCHAIN_EMBED_UNITS_URIS holds ${#uris[@]} locations; --jobs is ${jobs}"
deadline="$(exp_deadline_epoch 60)"

sc_step "1/4 context" "run settings and the queue-metrics note"
exp_context "$(jq -cn --argjson j "${jobs}" --args '{experiment: "embedding-backlog", jobs: $j, unitsUris: $ARGS.positional}' "${uris[@]}")"
exp_queue_note
exp_new_log task-launch.jsonl
exp_new_log task-samples.jsonl

sc_step "2/4 launch" "${jobs} run-task jobs (AWS writes, one attempt each)"
arns=()
launch_failed=0
t0="$(sc_utc_now)"
for i in "${!uris[@]}"; do
  launch_rc=0
  arn="$(exp_ecs_run_job "${uris[${i}]}" "job-$((i + 1))" "${max_units}")" || launch_rc=$?
  if [[ "${launch_rc}" -eq 0 && -n "${arn}" && "${arn}" != "None" ]]; then
    arns+=("${arn}")
    echo "launched job-$((i + 1)), task ID ${arn##*/}"
  else
    launch_failed=$((launch_failed + 1))
    echo "launch of job-$((i + 1)) failed (code ${launch_rc}; recorded in task-launch.jsonl)" >&2
    if [[ "${launch_rc}" -eq 3 || "${arn}" == "None" ]]; then
      # run-task returned no task (empty ARN or None): stop launching at once, the later jobs are not started
      echo "run-task returned no task: the remaining jobs are not started" >&2
      break
    fi
  fi
done

rc=0
if [[ "${#arns[@]}" -gt 0 ]]; then
  sc_step "3/4 observe" "sample every ${sample_seconds}s until all tasks stop or the cap"
  exp_ecs_wait_stopped "${sample_seconds}" "${deadline}" "${arns[@]}" || rc=$?
  t1="$(sc_utc_now)"
  final="$(exp_ecs_describe "${arns[@]}" 2> /dev/null || echo '{"error":"final describe-tasks failed"}')"
  jq --arg a "${t0}" --arg b "${t1}" --argjson lf "${launch_failed}" \
    '{launchStartedUtc: $a, observedUntilUtc: $b, launchFailures: $lf, final: .}' <<< "${final}" | exp_put task-final.json

  sc_step "4/4 logs" "each task's log events (read-only)"
  logs_json="[]"
  n=0
  for arn in "${arns[@]}"; do
    n=$((n + 1))
    logs_json="$(jq -c --argjson o "$(exp_ecs_logs "job-${n}" "${arn}")" '. + [$o]' <<< "${logs_json}")"
  done
  printf '%s\n' "${logs_json}" | exp_put worker-logs.json
else
  echo '{"error":"no task was launched"}' | exp_put task-final.json
  echo '[]' | exp_put worker-logs.json
  rc=1
fi

bad="$(jq '[.final.tasks[]? | select((.exitCodes // []) | any(. != 0))] | length' "${SC_RUN_DIR}/metrics/task-final.json" 2> /dev/null || echo 1)"
if [[ "${rc}" -ne 0 || "${launch_failed}" -gt 0 || "${bad}" -gt 0 ]]; then
  sc_fail "experiment C recorded a problem: wait code ${rc}, ${launch_failed} failed launch(es), ${bad} task(s) with a non-zero exit (all recorded; raw results stay)"
fi
sc_pass "experiment ${SC_EXPERIMENT_ID}: ${#arns[@]} jobs stopped with exit code 0"
