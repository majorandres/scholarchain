#!/usr/bin/env bash
# queue-scaling.sh: the runner of experiment C, the scaling-policy test of decision H1. HUMAN USE ONLY,
# through scripts/run-experiment.sh (which sets the SC_* variables, the run folder and the duration cap).
# The runner refuses under CLAUDECODE.
#
# What it tests: the restored queue-scaled `worker-service` ECS service (desired 0, min 0, max 2, SQS backlog
# target tracking on the embedding-work queue's ApproximateNumberOfMessagesVisible). Its tasks hold for
# 30 minutes and never call Voyage (infra/terraform/README.md, "Embedding workers"). No module consumes the
# queue, so this is a scaling-policy test only: seed, scale out, purge, scale in.
# MEASURED: queue depth (visible, in flight, delayed) and the service's desired, running and pending task
#   counts over time, sampled together with one timestamp per sample. NOT MEASURED: drain time, because
#   nothing drains the queue.
#
# Usage (as the manifest's runner array):
#   experiments/runners/queue-scaling.sh --messages N --sample-seconds S --scale-out-wait-seconds A
#       --hold-seconds H --scale-in-wait-seconds B
#
# Steps (every AWS write is made by this runner, so only the human runs it, through run-experiment.sh):
#   1. context.json, then read-only checks: the queue is empty (the runner never purges messages it did not
#      send), the service has desired 0 and running 0, and the scalable target has min 0 and a max that does
#      not exceed the manifest's ecsMaxTasks.
#   2. Start the sampler (queue-and-service-samples.jsonl, every S seconds, until the end). Baseline samples.
#   3. SEED (AWS write: sqs send-message-batch): N messages, each a harmless test marker. Nothing reads them.
#   4. Observe scale-out until running reaches the target-tracking maximum or A seconds pass; then hold H
#      seconds at that level.
#   5. PURGE (AWS write: sqs purge-queue, once). It empties only the experiment's own messages, because step 1
#      refused a non-empty queue.
#   6. Observe scale-in until desired and running are 0, or B seconds pass. Target tracking scales in only
#      after its low alarm has seen enough low data points, and an idle queue stops reporting metrics, which
#      can leave it without scale-in (infra README): that outcome is recorded, not hidden.
#   7. If the service is still above 0 at the end, set the desired count to 0 (AWS write:
#      ecs update-service --desired-count 0) and observe until the tasks stop. This reset also runs on exit,
#      and the purge runs on exit if it had not happened (a killed or failed run leaves nothing behind that
#      costs money). Both are recorded in events.jsonl.
#   8. Collect read-only: CloudWatch (SQS and ECS metrics), the scaling activities, the scaling configuration
#      and the target-tracking alarm states.
#
# Raw files under $SC_RUN_DIR/metrics (each created once, or only appended to): context.json,
#   events.jsonl (the UTC time of every step and AWS write), queue-and-service-samples.jsonl,
#   scaling-config.json, scaling-activities.json, scaling-alarms.json, cloudwatch-window.json.
#
# Required environment (names only): AWS_PROFILE (scholarchain), SCHOLARCHAIN_STATE_BUCKET,
#   SCHOLARCHAIN_ECS_CLUSTER, SCHOLARCHAIN_WORKER_SERVICE (the service name of worker-service),
#   SCHOLARCHAIN_EMBED_QUEUE_URL (the embedding-work queue URL; never printed or recorded, only its name).
# Exit codes: 0 scale-out reached the maximum, the seeded messages were purged and the service came back to 0
#   (by the policy or by the reset); 1 anything else (everything is recorded); 2 refused; 3 bad usage.
# Rollback: nothing is deleted except the experiment's own test messages. The final reset sets the desired
#   count to 0 (Terraform ignores desired_count). A task still running after a failure of this runner is
#   stopped by the human with: aws ecs update-service --desired-count 0.

set -euo pipefail

# shellcheck source=experiments/runners/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

messages=30
sample_seconds=30
out_wait=1200
hold_seconds=180
in_wait=2400
while [[ $# -gt 0 ]]; do
  [[ $# -ge 2 ]] || sc_usage_error "$1 needs a value"
  case "$1" in
    --messages) messages="$2" ;;
    --sample-seconds) sample_seconds="$2" ;;
    --scale-out-wait-seconds) out_wait="$2" ;;
    --hold-seconds) hold_seconds="$2" ;;
    --scale-in-wait-seconds) in_wait="$2" ;;
    *) sc_usage_error "unknown argument: $1" ;;
  esac
  shift 2
done
[[ "${messages}" =~ ^[0-9]+$ && "${messages}" -ge 1 && "${messages}" -le 100 ]] || sc_usage_error "--messages must be 1 to 100"
[[ "${sample_seconds}" =~ ^[0-9]+$ && "${sample_seconds}" -ge 10 ]] || sc_usage_error "--sample-seconds must be an integer of at least 10"
for v in "${out_wait}" "${hold_seconds}" "${in_wait}"; do
  [[ "${v}" =~ ^[0-9]+$ && "${v}" -ge 30 ]] || sc_usage_error "the wait and hold seconds must be integers of at least 30"
done

exp_init
sc_need_tool aws
[[ "${SC_ECS_MAX_TASKS}" -ge 1 ]] || sc_refuse "the manifest allows no ECS task"
exp_need_var SCHOLARCHAIN_ECS_CLUSTER "${SCHOLARCHAIN_ECS_CLUSTER:-}"
exp_need_var SCHOLARCHAIN_WORKER_SERVICE "${SCHOLARCHAIN_WORKER_SERVICE:-}"
exp_need_var SCHOLARCHAIN_EMBED_QUEUE_URL "${SCHOLARCHAIN_EMBED_QUEUE_URL:-}"
cluster="${SCHOLARCHAIN_ECS_CLUSTER}"
service="${SCHOLARCHAIN_WORKER_SERVICE}"
queue_url="${SCHOLARCHAIN_EMBED_QUEUE_URL}"
[[ "${cluster}" =~ ^[A-Za-z0-9_-]+$ ]] || sc_refuse "SCHOLARCHAIN_ECS_CLUSTER has unexpected characters"
[[ "${service}" =~ ^[A-Za-z0-9_-]+$ ]] || sc_refuse "SCHOLARCHAIN_WORKER_SERVICE has unexpected characters"
[[ "${queue_url}" =~ ^https://sqs\.[a-z0-9-]+\.amazonaws\.com/[0-9]+/[A-Za-z0-9_-]+$ ]] \
  || sc_refuse "SCHOLARCHAIN_EMBED_QUEUE_URL must be a standard SQS queue URL (a FIFO queue is refused)"
queue_name="${queue_url##*/}"
resource_id="service/${cluster}/${service}"
max_tasks="${SC_ECS_MAX_TASKS}"
samples_file="queue-and-service-samples.jsonl"

# The deadline for the observation loops leaves room for the reset and the collection.
deadline="$(exp_deadline_epoch 300)"
seeded=0
purged=0
reset_done=0

event() {
  exp_log_line events.jsonl "$(jq -cn --arg t "$(sc_utc_now)" --arg e "$1" --arg d "${2:-}" '{utc: $t, event: $e, detail: $d}')"
}

# One sample: the queue depth and the service counts, with one timestamp added by the sampler.
sample_scaling() {
  local q s
  q="$(exp_aws_once sqs get-queue-attributes --queue-url "${queue_url}" --output json \
    --attribute-names ApproximateNumberOfMessages ApproximateNumberOfMessagesNotVisible ApproximateNumberOfMessagesDelayed \
    --query 'Attributes' 2> /dev/null)" || q=""
  s="$(exp_aws_once ecs describe-services --cluster "${cluster}" --services "${service}" --output json \
    --query 'services[0].{desired: desiredCount, running: runningCount, pending: pendingCount, status: status}' 2> /dev/null)" || s=""
  jq -cn --argjson q "${q:-null}" --argjson s "${s:-null}" '
    {queue: (if $q == null then null else
       {visible: ($q.ApproximateNumberOfMessages | tonumber), inFlight: ($q.ApproximateNumberOfMessagesNotVisible | tonumber),
        delayed: ($q.ApproximateNumberOfMessagesDelayed | tonumber)} end),
     service: $s}'
}

# last_field FIELD: the latest sample's service.FIELD, or "x" when unknown.
last_field() {
  tail -n 1 "${SC_RUN_DIR}/metrics/${samples_file}" 2> /dev/null | jq -r --arg f "$1" '.value.service[$f] // "x"' 2> /dev/null || echo x
}

# nap SECONDS: a bounded sleep in short pieces, so a TERM from the duration cap reaches the exit trap quickly.
nap() {
  local end
  end=$(($(date +%s) + $1))
  [[ "${end}" -le "${deadline}" ]] || end="${deadline}"
  while [[ "$(date +%s)" -lt "${end}" ]]; do
    sleep 5
  done
}

# wait_until DESCRIPTION CONDITION_FUNCTION SECONDS: bounded; returns 0 when the condition holds, 1 at the limit.
wait_until() {
  local end now
  now="$(date +%s)"
  end=$((now + $3))
  [[ "${end}" -le "${deadline}" ]] || end="${deadline}"
  while [[ "$(date +%s)" -lt "${end}" ]]; do
    if "$2"; then
      return 0
    fi
    sleep 5
  done
  return 1
}
at_max() {
  local r
  r="$(last_field running)"
  [[ "${r}" =~ ^[0-9]+$ && "${r}" -ge "${max_tasks}" ]]
}
at_zero() {
  local r d
  r="$(last_field running)"
  d="$(last_field desired)"
  [[ "${r}" == "0" && "${d}" == "0" ]]
}

purge_queue() {
  [[ "${purged}" -eq 0 ]] || return 0
  purged=1
  event "purge" "sqs purge-queue on ${queue_name} (AWS write, one attempt)"
  if sc_aws_write sqs purge-queue --queue-url "${queue_url}" > /dev/null; then
    event "purge-ok" ""
  else
    event "purge-failed" "the human purges the queue: aws sqs purge-queue"
    return 1
  fi
}

reset_desired() {
  [[ "${reset_done}" -eq 0 ]] || return 0
  reset_done=1
  local d
  d="$(exp_aws_once ecs describe-services --cluster "${cluster}" --services "${service}" --query 'services[0].desiredCount' --output text 2> /dev/null || echo unknown)"
  if [[ "${d}" == "0" ]]; then
    event "reset-not-needed" "desired count is already 0"
    return 0
  fi
  event "reset-desired-zero" "desired count was ${d}; ecs update-service --desired-count 0 (AWS write, one attempt)"
  if sc_aws_write ecs update-service --cluster "${cluster}" --service "${service}" --desired-count 0 --output json --query 'service.desiredCount' > /dev/null; then
    event "reset-ok" ""
  else
    event "reset-failed" "the human sets the count to 0: aws ecs update-service --desired-count 0"
    return 1
  fi
}

# On every exit: purge the experiment's own messages if that has not happened, set the count to 0 if needed,
# then stop the sampler. Failures here are recorded and never hidden.
safety_cleanup() {
  trap - EXIT
  # Before the seed the runner changed nothing, so it touches nothing (a refusal must not reset a service
  # or purge a queue that someone else uses).
  if [[ "${seeded}" -eq 1 ]]; then
    purge_queue || true
    reset_desired || true
  fi
  exp_sampler_stop
}
trap safety_cleanup EXIT
trap 'exit 143' TERM INT

sc_step "1/8 context" "run settings and read-only checks"
exp_context "$(jq -cn --arg q "${queue_name}" --arg s "${service}" --arg c "${cluster}" --argjson m "${messages}" \
  --argjson o "${out_wait}" --argjson h "${hold_seconds}" --argjson i "${in_wait}" --argjson sm "${sample_seconds}" \
  '{experiment: "queue-scaling", queueName: $q, workerService: $s, ecsCluster: $c, seedMessages: $m,
    scaleOutWaitSeconds: $o, holdAtMaxSeconds: $h, scaleInWaitSeconds: $i, sampleSeconds: $sm,
    notMeasured: "drain time: no module consumes the queue"}')"
exp_new_log events.jsonl
exp_new_log "${samples_file}"
event "start" "queue ${queue_name}, service ${service}"

target="$(sc_aws_read application-autoscaling describe-scalable-targets --service-namespace ecs --resource-ids "${resource_id}" \
  --scalable-dimension ecs:service:DesiredCount --output json --query 'ScalableTargets[0].{min: MinCapacity, max: MaxCapacity}')" \
  || sc_fail "could not read the scalable target"
printf '%s\n' "${target}" | exp_put scaling-config.json
t_min="$(jq -r '.min // "x"' <<< "${target}")"
t_max="$(jq -r '.max // "x"' <<< "${target}")"
[[ "${t_min}" == "0" ]] || sc_refuse "the scalable target's minimum is ${t_min}, expected 0"
[[ "${t_max}" =~ ^[0-9]+$ && "${t_max}" -ge 1 && "${t_max}" -le "${SC_ECS_MAX_TASKS}" ]] \
  || sc_refuse "the scalable target's maximum (${t_max}) is missing or above the manifest's ecsMaxTasks (${SC_ECS_MAX_TASKS})"
max_tasks="${t_max}"
first="$(sample_scaling)"
[[ "$(jq -r '.service.desired // "x"' <<< "${first}")" == "0" && "$(jq -r '.service.running // "x"' <<< "${first}")" == "0" ]] \
  || sc_refuse "the service must start with desired 0 and running 0"
[[ "$(jq -r '(.queue.visible // -1) + (.queue.inFlight // -1) + (.queue.delayed // -1)' <<< "${first}")" == "0" ]] \
  || sc_refuse "the queue is not empty or could not be read: the runner never purges messages it did not send"

sc_step "2/8 sampler" "queue depth and task counts every ${sample_seconds}s"
exp_sampler_start "${samples_file}" "${sample_seconds}" sample_scaling
nap $((sample_seconds * 2 + 5))
event "baseline-done" "two or more samples before the seed"

sc_step "3/8 seed" "${messages} test markers (AWS write: send-message-batch)"
seeded=1
event "seed-start" "${messages} messages"
sent=0
failed=0
while [[ "${sent}" -lt "${messages}" ]]; do
  batch=$((messages - sent))
  [[ "${batch}" -le 10 ]] || batch=10
  entries="$(jq -cn --arg id "${SC_EXPERIMENT_ID}" --argjson from "${sent}" --argjson n "${batch}" \
    '[range($n) | {Id: (. | tostring), MessageBody: ({marker: "scholarchain-exp-c-scaling-test", experiment: $id, seq: ($from + .), note: "harmless test marker, no consumer reads it"} | tojson)}]')"
  if out="$(sc_aws_write sqs send-message-batch --queue-url "${queue_url}" --entries "${entries}" --output json)"; then
    f="$(jq '.Failed // [] | length' <<< "${out}")"
    failed=$((failed + f))
    sent=$((sent + batch - f))
    [[ "${f}" -eq 0 ]] || break
  else
    failed=$((failed + batch))
    break
  fi
done
event "seed-end" "sent ${sent}, failed ${failed}"
[[ "${failed}" -eq 0 ]] || sc_fail "the seed did not complete (${sent} sent, ${failed} failed): recorded; the exit trap purges and resets"

sc_step "4/8 scale-out" "until running reaches ${max_tasks} or ${out_wait}s"
out_rc=0
wait_until scale-out at_max "${out_wait}" || out_rc=$?
if [[ "${out_rc}" -eq 0 ]]; then
  event "scale-out-reached" "running reached ${max_tasks}; holding ${hold_seconds}s"
  nap "${hold_seconds}"
else
  event "scale-out-not-reached" "running did not reach ${max_tasks} within ${out_wait}s or the deadline"
fi

sc_step "5/8 purge" "the experiment's own messages (AWS write, once)"
purge_rc=0
purge_queue || purge_rc=$?

sc_step "6/8 scale-in" "until desired and running are 0, or ${in_wait}s"
in_rc=0
if [[ "${purge_rc}" -eq 0 ]]; then
  wait_until scale-in at_zero "${in_wait}" || in_rc=$?
else
  in_rc=1
fi
if [[ "${in_rc}" -eq 0 ]]; then
  event "scale-in-by-policy" "desired and running are 0 without the reset"
else
  event "scale-in-not-observed" "desired and running did not reach 0 within ${in_wait}s or the deadline (a result)"
fi

sc_step "7/8 reset" "set the desired count to 0 if the policy did not"
deadline="$(exp_deadline_epoch 60)" # the observation deadline is over; the reset confirmation may use the margin
reset_rc=0
reset_desired || reset_rc=$?
if [[ "${in_rc}" -ne 0 ]]; then
  wait_until reset at_zero 240 || event "reset-not-confirmed" "running did not reach 0 within 240s"
fi
event "end" ""
exp_sampler_stop

sc_step "8/8 collect" "CloudWatch, scaling activities and alarms (read-only)"
window_start="$(jq -r '.startedUtc' "${SC_RUN_DIR}/metrics/context.json")"
window_end="$(sc_utc_now)"
qdim="$(jq -cn --arg q "${queue_name}" '[{Name: "QueueName", Value: $q}]')"
sdim="$(jq -cn --arg c "${cluster}" --arg s "${service}" '[{Name: "ClusterName", Value: $c}, {Name: "ServiceName", Value: $s}]')"
exp_cw_window cloudwatch-window.json "${window_start}" "${window_end}" \
  "$(exp_cw_q m1 AWS/SQS ApproximateNumberOfMessagesVisible Maximum 60 "${qdim}")" \
  "$(exp_cw_q m2 AWS/SQS ApproximateNumberOfMessagesNotVisible Maximum 60 "${qdim}")" \
  "$(exp_cw_q m3 AWS/SQS NumberOfMessagesSent Sum 60 "${qdim}")" \
  "$(exp_cw_q m4 AWS/ECS CPUUtilization Average 60 "${sdim}")" \
  "$(exp_cw_q m5 ECS/ContainerInsights RunningTaskCount Maximum 60 "${sdim}")"
if act="$(sc_aws_read application-autoscaling describe-scaling-activities --service-namespace ecs --resource-id "${resource_id}" \
  --scalable-dimension ecs:service:DesiredCount --output json --query 'ScalingActivities[].{start: StartTime, end: EndTime, status: StatusCode, cause: Cause, description: Description}')"; then
  printf '%s\n' "${act}" | exp_put scaling-activities.json
else
  echo '{"error":"describe-scaling-activities failed"}' | exp_put scaling-activities.json
fi
if alarms="$(sc_aws_read cloudwatch describe-alarms --alarm-name-prefix "TargetTracking-${resource_id}" --output json \
  --query 'MetricAlarms[].{name: AlarmName, state: StateValue, reason: StateReason, updated: StateUpdatedTimestamp, metric: MetricName, period: Period, evaluationPeriods: EvaluationPeriods, threshold: Threshold}')"; then
  printf '%s\n' "${alarms}" | exp_put scaling-alarms.json
else
  echo '{"error":"describe-alarms failed"}' | exp_put scaling-alarms.json
fi

over="$(jq -s --argjson m "${max_tasks}" '[.[] | select((.value.service.running // 0) > $m)] | length' "${SC_RUN_DIR}/metrics/${samples_file}" 2> /dev/null || echo 1)"
problems=""
[[ "${out_rc}" -eq 0 ]] || problems="${problems} scale-out-not-reached"
[[ "${purge_rc}" -eq 0 ]] || problems="${problems} purge-failed"
[[ "${in_rc}" -eq 0 ]] || problems="${problems} scale-in-not-by-policy"
[[ "${reset_rc}" -eq 0 ]] || problems="${problems} reset-failed"
[[ "${over}" -eq 0 ]] || problems="${problems} running-above-max"
if [[ -n "${problems}" ]]; then
  sc_fail "experiment C recorded:${problems} (all recorded in events.jsonl and the samples; raw results stay)"
fi
sc_pass "experiment ${SC_EXPERIMENT_ID}: scaled out to ${max_tasks}, purged, scaled in by the policy"
