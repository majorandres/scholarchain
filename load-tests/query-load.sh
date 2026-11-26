#!/usr/bin/env bash
# query-load.sh: the runner of experiment D (query load at several concurrency levels). HUMAN USE ONLY, through
# scripts/run-experiment.sh. The load is the experiment's own: signed POST /v1/query requests through API
# Gateway, one level after another, each bounded in time and in requests, never above the manifest's
# maxConcurrency. It changes no infrastructure and writes nothing in AWS except the load itself (which the
# service records in its own audit tables, as for any query).
#
# Usage (as the manifest's runner array):
#   load-tests/query-load.sh --levels 1,10,50 --stage-seconds 120 --max-requests 20,60,200 [--request-timeout 90]
#       [--stop-on-provider-limit N]
#
# --stop-on-provider-limit N (default 0 = off; 1 to 20): when the client of a level sees N consecutive refused or
# limited model calls (see load-client.sh, "Provider signal": abstention MODEL_FAILURE with a provider status
# 400/401/402/403/429, or 503 DEPENDENCY_UNAVAILABLE naming the llm dependency), that level stops cleanly, the
# remaining levels are skipped, the run writes metrics/stop-record.json (reason "model provider limit"), still
# collects CloudWatch, and EXITS 0: a recorded result, not a failure. The API cannot tell a spend limit from
# another refused model call, so the signal is the closest one.
#
# Raw files under $SC_RUN_DIR/metrics (each created once):
#   context.json                 commit, Region, limits, dataset manifest sha256, the levels.
#   load-c<N>/                   one folder per level: requests-w*.tsv (start time, latency, status per request)
#                                run-meta.json, SHA256SUMS and (on a provider-limit stop) stop-record.json, from
#                                load-tests/load-client.sh --aws.
#   stop-record.json             only when a level stopped on the provider-limit rule (level, reason, levels skipped).
#   ecs-service-samples.jsonl    ecs describe-services (desired, running, pending) every 15 s: the task count.
#   cloudwatch-window.json       CloudWatch for the whole window: ECS CPU and memory, API Gateway count, latency
#                                percentiles and 4xx/5xx, DynamoDB throttle events and consumed capacity, Neptune CPU.
# Application-side LLM, vector and graph latency are in the rag-audit records, exported for the window by
# scripts/archive-evidence.sh --export-dynamodb (the window start and end are in context.json and run-record.json).
# Derived tables: load-tests/summarize-load.sh <run folder>/metrics/load-c*.
#
# Required environment (names only): AWS_PROFILE (scholarchain), SCHOLARCHAIN_STATE_BUCKET, SCHOLARCHAIN_API_URL
#   (https://<api-id>.execute-api.<region>.amazonaws.com), SCHOLARCHAIN_API_ID, SCHOLARCHAIN_ECS_CLUSTER,
#   SCHOLARCHAIN_ECS_API_SERVICE, SCHOLARCHAIN_NEPTUNE_CLUSTER_ID, SCHOLARCHAIN_DYNAMODB_TABLES (space-separated).
# Exit codes: 0 every level ran, or the run stopped on the provider-limit rule (a recorded result); 1 a level
#   failed to run (request errors are results, not failures); 2 refused; 3 bad usage.
# Rollback: none. A level in progress at the duration cap is killed by run-experiment.sh; raw files stay.

set -euo pipefail

# shellcheck source=experiments/runners/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/../experiments/runners/lib.sh"

levels_arg=""
stage_seconds=""
max_arg=""
request_timeout=90
stop_limit=0
while [[ $# -gt 0 ]]; do
  case "$1" in
    --stop-on-provider-limit)
      [[ $# -ge 2 ]] || sc_usage_error "--stop-on-provider-limit needs a value"
      stop_limit="$2"
      shift 2
      ;;
    --levels)
      [[ $# -ge 2 ]] || sc_usage_error "--levels needs a value"
      levels_arg="$2"
      shift 2
      ;;
    --stage-seconds)
      [[ $# -ge 2 ]] || sc_usage_error "--stage-seconds needs a value"
      stage_seconds="$2"
      shift 2
      ;;
    --max-requests)
      [[ $# -ge 2 ]] || sc_usage_error "--max-requests needs a value"
      max_arg="$2"
      shift 2
      ;;
    --request-timeout)
      [[ $# -ge 2 ]] || sc_usage_error "--request-timeout needs a value"
      request_timeout="$2"
      shift 2
      ;;
    *) sc_usage_error "unknown argument: $1" ;;
  esac
done
[[ "${levels_arg}" =~ ^[0-9]+(,[0-9]+)*$ ]] || sc_usage_error "--levels must be comma-separated integers"
[[ "${max_arg}" =~ ^[0-9]+(,[0-9]+)*$ ]] || sc_usage_error "--max-requests must be comma-separated integers"
[[ "${stage_seconds}" =~ ^[0-9]+$ ]] || sc_usage_error "--stage-seconds must be an integer"
[[ "${request_timeout}" =~ ^[0-9]+$ ]] || sc_usage_error "--request-timeout must be an integer"
[[ "${stop_limit}" =~ ^[0-9]+$ && "${stop_limit}" -le 20 ]] || sc_usage_error "--stop-on-provider-limit must be 0 (off) to 20"
IFS=',' read -r -a levels <<< "${levels_arg}"
IFS=',' read -r -a maxreqs <<< "${max_arg}"
[[ "${#levels[@]}" -eq "${#maxreqs[@]}" ]] || sc_usage_error "--levels and --max-requests must have the same number of entries"

exp_init
sc_need_tool aws curl
for l in "${levels[@]}"; do
  [[ "${l}" -le "${SC_MAX_CONCURRENCY}" ]] || sc_refuse "level ${l} exceeds the manifest's maxConcurrency ${SC_MAX_CONCURRENCY}"
done
need=$(((${#levels[@]}) * (stage_seconds + request_timeout + 30) + 300))
[[ "${need}" -le "${SC_DURATION_CAP_SECONDS}" ]] || sc_refuse "the levels need about ${need}s but the duration cap is ${SC_DURATION_CAP_SECONDS}s"
api_url="${SCHOLARCHAIN_API_URL:-}"
exp_need_var SCHOLARCHAIN_API_URL "${api_url}"
exp_need_var SCHOLARCHAIN_API_ID "${SCHOLARCHAIN_API_ID:-}"
exp_need_var SCHOLARCHAIN_ECS_CLUSTER "${SCHOLARCHAIN_ECS_CLUSTER:-}"
exp_need_var SCHOLARCHAIN_ECS_API_SERVICE "${SCHOLARCHAIN_ECS_API_SERVICE:-}"
exp_need_var SCHOLARCHAIN_NEPTUNE_CLUSTER_ID "${SCHOLARCHAIN_NEPTUNE_CLUSTER_ID:-}"
exp_need_var SCHOLARCHAIN_DYNAMODB_TABLES "${SCHOLARCHAIN_DYNAMODB_TABLES:-}"
for v in "${SCHOLARCHAIN_API_ID}" "${SCHOLARCHAIN_ECS_CLUSTER}" "${SCHOLARCHAIN_ECS_API_SERVICE}" "${SCHOLARCHAIN_NEPTUNE_CLUSTER_ID}"; do
  [[ "${v}" =~ ^[A-Za-z0-9_.-]+$ ]] || sc_refuse "a name variable has unexpected characters"
done
read -r -a tables <<< "${SCHOLARCHAIN_DYNAMODB_TABLES}"
for t in "${tables[@]}"; do
  [[ "${t}" =~ ^[A-Za-z0-9_.-]+$ ]] || sc_refuse "SCHOLARCHAIN_DYNAMODB_TABLES has an unexpected name"
done

sc_step "1/4 context" "run settings"
exp_context "$(jq -cn --arg lv "${levels_arg}" --arg mr "${max_arg}" --argjson s "${stage_seconds}" \
  '{experiment: "query-load", levels: $lv, maxRequestsPerLevel: $mr, stageSeconds: $s, retrievalMode: "default (fused)"}')"

ecs_snapshot() {
  exp_aws_once ecs describe-services --cluster "${SCHOLARCHAIN_ECS_CLUSTER}" --services "${SCHOLARCHAIN_ECS_API_SERVICE}" --output json \
    --query 'services[0].{desired: desiredCount, running: runningCount, pending: pendingCount, deployments: length(deployments)}'
}

sc_step "2/4 sampling" "ECS task count every 15s until the levels end"
window_start="$(sc_utc_now)"
exp_sampler_start ecs-service-samples.jsonl 15 ecs_snapshot

sc_step "3/4 levels" "${levels_arg} concurrent clients, ${stage_seconds}s each"
failed=0
stopped=0
for i in "${!levels[@]}"; do
  lvl="${levels[${i}]}"
  echo "level ${lvl}: up to ${maxreqs[${i}]} requests in ${stage_seconds}s"
  rc=0
  bash "${exp_repo_root}/load-tests/load-client.sh" --aws "${api_url}" --concurrency "${lvl}" --duration "${stage_seconds}" \
    --max-requests "${maxreqs[${i}]}" --request-timeout "${request_timeout}" --stop-on-provider-limit "${stop_limit}" \
    --out-dir "${SC_RUN_DIR}/metrics/load-c${lvl}" || rc=$?
  if [[ "${rc}" -eq 10 ]]; then
    # the client stopped on the provider-limit rule: its raw files, stop-record.json and SHA256SUMS are written
    skipped="$(printf '%s\n' "${levels[@]:$((i + 1))}" | paste -sd, -)"
    jq -n --arg r "model provider limit" --argjson lvl "${lvl}" --arg sk "${skipped}" --argjson th "${stop_limit}" --arg t "$(sc_utc_now)" \
      '{schema: "query-load-stop@1", reason: $r, stoppedAtLevel: $lvl, levelsSkipped: ($sk | split(",") | map(select(. != ""))),
        consecutiveThreshold: $th, recordedUtc: $t,
        note: "A recorded result, not a failure. The level folder load-c<level>/ holds the client stop-record.json."}' | exp_put stop-record.json
    echo "level ${lvl}: stopped on the provider-limit rule (model provider limit); levels skipped: ${skipped:-none}. A recorded result." >&2
    stopped=1
    break
  fi
  if [[ "${rc}" -ne 0 ]]; then
    echo "level ${lvl}: the client exited ${rc} (recorded in the runner log; the next levels are skipped)" >&2
    failed=1
    break
  fi
  [[ "${i}" -eq $((${#levels[@]} - 1)) ]] || sleep 20
done
window_end="$(sc_utc_now)"
exp_sampler_stop

sc_step "4/4 collect" "CloudWatch for the window (read-only)"
queries=()
n=0
add_q() { # METRIC_ID_PREFIX NAMESPACE METRIC STAT DIMENSIONS_JSON
  n=$((n + 1))
  queries+=("$(exp_cw_q "$1${n}" "$2" "$3" "$4" 60 "$5")")
}
ecs_dims="$(jq -cn --arg c "${SCHOLARCHAIN_ECS_CLUSTER}" --arg s "${SCHOLARCHAIN_ECS_API_SERVICE}" '[{Name: "ClusterName", Value: $c}, {Name: "ServiceName", Value: $s}]')"
add_q ecscpuavg AWS/ECS CPUUtilization Average "${ecs_dims}"
add_q ecscpumax AWS/ECS CPUUtilization Maximum "${ecs_dims}"
add_q ecsmemavg AWS/ECS MemoryUtilization Average "${ecs_dims}"
add_q ecsmemmax AWS/ECS MemoryUtilization Maximum "${ecs_dims}"
api_dims="$(jq -cn --arg a "${SCHOLARCHAIN_API_ID}" '[{Name: "ApiId", Value: $a}]')"
add_q apicount AWS/ApiGateway Count Sum "${api_dims}"
add_q apilatp50 AWS/ApiGateway Latency p50 "${api_dims}"
add_q apilatp95 AWS/ApiGateway Latency p95 "${api_dims}"
add_q apilatp99 AWS/ApiGateway Latency p99 "${api_dims}"
add_q apiintp95 AWS/ApiGateway IntegrationLatency p95 "${api_dims}"
add_q api4xx AWS/ApiGateway 4xx Sum "${api_dims}"
add_q api5xx AWS/ApiGateway 5xx Sum "${api_dims}"
for t in "${tables[@]}"; do
  tdims="$(jq -cn --arg t "${t}" '[{Name: "TableName", Value: $t}]')"
  add_q ddbreadthrottle AWS/DynamoDB ReadThrottleEvents Sum "${tdims}"
  add_q ddbwritethrottle AWS/DynamoDB WriteThrottleEvents Sum "${tdims}"
  add_q ddbreadcap AWS/DynamoDB ConsumedReadCapacityUnits Sum "${tdims}"
  add_q ddbwritecap AWS/DynamoDB ConsumedWriteCapacityUnits Sum "${tdims}"
done
nep_dims="$(jq -cn --arg c "${SCHOLARCHAIN_NEPTUNE_CLUSTER_ID}" '[{Name: "DBClusterIdentifier", Value: $c}]')"
add_q neptunecpu AWS/Neptune CPUUtilization Average "${nep_dims}"
add_q neptunequeue AWS/Neptune MainRequestQueuePendingRequests Maximum "${nep_dims}"
exp_cw_window cloudwatch-window.json "${window_start}" "${window_end}" "${queries[@]}"

[[ "${failed}" -eq 0 ]] || sc_fail "a level did not run (recorded; raw results stay)"
if [[ "${stopped}" -eq 1 ]]; then
  sc_pass "experiment ${SC_EXPERIMENT_ID}: stopped on the provider-limit rule (model provider limit), a recorded result; see metrics/stop-record.json"
else
  sc_pass "experiment ${SC_EXPERIMENT_ID}: ${#levels[@]} levels run"
fi
