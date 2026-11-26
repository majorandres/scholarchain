#!/usr/bin/env bash
# emr-pipeline.sh: the runner of experiments A (baseline) and B (scale: two fixed EMR sizes). HUMAN USE ONLY, through
# scripts/run-experiment.sh (which sets the SC_* variables, the run folder and the duration cap).
#
# Usage (as the manifest's runner array):
#   experiments/runners/emr-pipeline.sh baseline|scale|burst --profile NAME --slice SLICE
# The mode is only a label recorded in context.json; "burst" is the retired label of exp-b-burst.
# --profile and --slice are passed to scripts/run-bounded-pipeline.sh (decision H2). Profile dblp-only runs on
# any DBLP tier slice; profile enriched only on tier-main. The manifest's runner array and its configuration
# name the same values, so the approved manifest decides the input.
#
# What it does, in order. Raw files go under $SC_RUN_DIR/metrics, each created once:
#   1. context.json: commit, Region, limits, dataset manifest sha256.
#   2. Reads the live EMR managed-scaling policy (scaling-policy-before.json). If it differs from the manifest's
#      emrMinUnits and emrMaxUnits it refuses, unless SCHOLARCHAIN_EXP_SET_SCALING=yes: then it applies exactly
#      the manifest's limits (an AWS write that Terraform will show as drift) and records the policy after
#      (scaling-policy-after.json). The limits are never exceeded and the policy is not restored.
#   3. Samples cluster state and instance-group counts every SCHOLARCHAIN_EXP_SAMPLE_SECONDS (default 30)
#      into emr-capacity-samples.jsonl (requested and running capacity over time, so scale-out and scale-in
#      show), until the pipeline ends.
#   4. Runs scripts/run-bounded-pipeline.sh once (never retried) with the stage argument files; its
#      pipeline-record.json lands in metrics/pipeline/.
#   5. Collects emr-steps.json (steps with their timings), emr-cloudwatch.json (EMR CloudWatch metrics for the
#      window) and cost-inputs.json (node-hours from the samples; an estimate, Cost Explorer is the measure).
# A failed pipeline is recorded, not hidden: the runner still collects, then exits with the pipeline's code.
#
# Required environment (names only): AWS_PROFILE (must be scholarchain), SCHOLARCHAIN_STATE_BUCKET,
#   SCHOLARCHAIN_EMR_CLUSTER_ID, SCHOLARCHAIN_PACKAGE_RECORD (a clean package record for HEAD). The stage
#   argument files are the committed ones under scripts/emr/stage-args/<profile>/.
# ER note (superseded): the entity-resolution step runs on the primary node, now an m5.xlarge (16 GiB, decision
#   K9). Run 8 (tier-small) passed it in 56 s. It may still fail with an out-of-memory exit on a larger slice;
#   that is recorded as a result, and nothing here resizes the node.
# Optional: SCHOLARCHAIN_EXP_SET_SCALING=yes, SCHOLARCHAIN_EXP_SAMPLE_SECONDS, SCHOLARCHAIN_EXP_EMR_NODE_HOURLY
#   (default 0.24: m5.xlarge EC2 $0.192 + EMR fee $0.048 per node-hour, infra/terraform/README.md; it was 0.12 for
#   m5.large before Phase 15. The run commands also set it explicitly, so the recorded value never depends on the default).
# Exit codes: 0 pipeline SUCCEEDED; 2 refused; 3 bad usage; otherwise the pipeline script's code
#   (1 failed, 4 execution FAILED or TIMED_OUT, 5 still running).
# Rollback: nothing is deleted. The EMR policy change (only with SCHOLARCHAIN_EXP_SET_SCALING=yes) is undone by
#   Terraform (plan, then the human applies) or by put-managed-scaling-policy with scaling-policy-before.json.

set -euo pipefail

# shellcheck source=experiments/runners/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

usage="usage: emr-pipeline.sh baseline|scale|burst --profile dblp-only|enriched --slice SLICE"
mode="${1:-}"
case "${mode}" in
  baseline | scale | burst) shift ;;
  *) sc_usage_error "${usage}" ;;
esac
profile=""
slice=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    --profile)
      [[ $# -ge 2 ]] || sc_usage_error "--profile needs a value"
      profile="$2"
      shift 2
      ;;
    --slice)
      [[ $# -ge 2 ]] || sc_usage_error "--slice needs a value"
      slice="$2"
      shift 2
      ;;
    *) sc_usage_error "${usage}" ;;
  esac
done
case "${profile}" in
  dblp-only | enriched) ;;
  *) sc_usage_error "--profile must be dblp-only or enriched" ;;
esac
[[ "${slice}" =~ ^tier-[a-z]+$ ]] || sc_usage_error "--slice must look like tier-small, tier-main or tier-large"
[[ "${profile}" != "enriched" || "${slice}" == "tier-main" ]] || sc_refuse "profile enriched runs only on slice tier-main (the enrichment files hold the tier-main DOIs)"

exp_init
sc_need_tool aws

cluster="${SCHOLARCHAIN_EMR_CLUSTER_ID:-}"
exp_need_var SCHOLARCHAIN_EMR_CLUSTER_ID "${cluster}"
[[ "${cluster}" =~ ^j-[A-Z0-9]+$ ]] || sc_refuse "SCHOLARCHAIN_EMR_CLUSTER_ID must look like j-XXXXXXXX"
[[ -d "${exp_repo_root}/scripts/emr/stage-args/${profile}" ]] || sc_refuse "no stage argument directory for profile ${profile} under scripts/emr/stage-args"
package_record="${SCHOLARCHAIN_PACKAGE_RECORD:-}"
exp_need_var SCHOLARCHAIN_PACKAGE_RECORD "${package_record}"
sample_seconds="${SCHOLARCHAIN_EXP_SAMPLE_SECONDS:-30}"
[[ "${sample_seconds}" =~ ^[0-9]+$ && "${sample_seconds}" -ge 10 ]] || sc_usage_error "SCHOLARCHAIN_EXP_SAMPLE_SECONDS must be an integer of at least 10"
node_hourly="${SCHOLARCHAIN_EXP_EMR_NODE_HOURLY:-0.24}"
[[ "${node_hourly}" =~ ^[0-9]+(\.[0-9]+)?$ ]] || sc_usage_error "SCHOLARCHAIN_EXP_EMR_NODE_HOURLY must be a number"
[[ "${SC_DURATION_CAP_SECONDS}" -gt 900 ]] || sc_refuse "the duration cap must exceed 900 seconds for a pipeline run"

sc_step "1/5 context" "run settings"
run_label="${SC_EXPERIMENT_ID}-${SC_COMMIT:0:12}-$(date -u +%Y%m%dT%H%M%SZ)"
exp_context "$(jq -cn --arg mode "${mode}" --arg cluster "${cluster}" --arg p "${profile}" --arg s "${slice}" --arg l "${run_label}" \
  '{experiment: $mode, emrClusterId: $cluster, pipelineProfile: $p, pipelineSlice: $s, pipelineRunLabel: $l}')"

sc_step "2/5 scaling-policy" "the live managed-scaling policy against the manifest limits"
policy="$(sc_aws_read emr get-managed-scaling-policy --cluster-id "${cluster}" --output json)" \
  || sc_fail "could not read the managed-scaling policy"
printf '%s\n' "${policy}" | exp_put scaling-policy-before.json
live_min="$(jq -r '.ManagedScalingPolicy.ComputeLimits.MinimumCapacityUnits // -1' <<< "${policy}")"
live_max="$(jq -r '.ManagedScalingPolicy.ComputeLimits.MaximumCapacityUnits // -1' <<< "${policy}")"
echo "live policy: min=${live_min} max=${live_max}; manifest: min=${SC_EMR_MIN_UNITS} max=${SC_EMR_MAX_UNITS}"
if [[ "${live_min}" != "${SC_EMR_MIN_UNITS}" || "${live_max}" != "${SC_EMR_MAX_UNITS}" ]]; then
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
sc_aws_read emr get-managed-scaling-policy --cluster-id "${cluster}" --output json | exp_put scaling-policy-after.json

emr_snapshot() {
  local groups fleets state
  state="$(exp_aws_once emr describe-cluster --cluster-id "${cluster}" --query 'Cluster.Status.State' --output text)" || state="unknown"
  groups="$(exp_aws_once emr list-instance-groups --cluster-id "${cluster}" --output json \
    --query 'InstanceGroups[].{type: InstanceGroupType, requested: RequestedInstanceCount, running: RunningInstanceCount, state: Status.State}' 2> /dev/null)" || groups="null"
  fleets="$(exp_aws_once emr list-instance-fleets --cluster-id "${cluster}" --output json \
    --query 'InstanceFleets[].{type: InstanceFleetType, target: TargetOnDemandCapacity, provisioned: ProvisionedOnDemandCapacity, state: Status.State}' 2> /dev/null)" || fleets="null"
  jq -cn --arg s "${state}" --argjson g "${groups:-null}" --argjson f "${fleets:-null}" '{clusterState: $s, instanceGroups: $g, instanceFleets: $f}'
}

sc_step "3/5 sampling" "capacity every ${sample_seconds}s until the pipeline ends"
window_start="$(sc_utc_now)"
exp_sampler_start emr-capacity-samples.jsonl "${sample_seconds}" emr_snapshot

sc_step "4/5 pipeline" "scripts/run-bounded-pipeline.sh, once, never retried"
pipeline_timeout=$((SC_DURATION_CAP_SECONDS - 600))
rc=0
bash "${exp_repo_root}/scripts/run-bounded-pipeline.sh" --profile "${profile}" --slice "${slice}" --run-label "${run_label}" \
  --package-record "${package_record}" --timeout-seconds "${pipeline_timeout}" --stop-on-timeout \
  --out-dir "${SC_RUN_DIR}/metrics/pipeline" || rc=$?
window_end="$(sc_utc_now)"
exp_sampler_stop
echo "pipeline exit code: ${rc}"

sc_step "5/5 collect" "steps, CloudWatch metrics and the cost inputs (read-only calls)"
if steps="$(sc_aws_read emr list-steps --cluster-id "${cluster}" --output json)"; then
  printf '%s\n' "${steps}" | exp_put emr-steps.json
else
  echo '{"error":"list-steps failed"}' | exp_put emr-steps.json
fi
dims="$(jq -cn --arg c "${cluster}" '[{Name: "JobFlowId", Value: $c}]')"
exp_cw_window emr-cloudwatch.json "${window_start}" "${window_end}" \
  "$(exp_cw_q m1 AWS/ElasticMapReduce TotalNodesRunning Maximum 60 "${dims}")" \
  "$(exp_cw_q m2 AWS/ElasticMapReduce TotalNodesRequested Maximum 60 "${dims}")" \
  "$(exp_cw_q m3 AWS/ElasticMapReduce CoreNodesRunning Maximum 60 "${dims}")" \
  "$(exp_cw_q m4 AWS/ElasticMapReduce TaskNodesRunning Maximum 60 "${dims}")" \
  "$(exp_cw_q m5 AWS/ElasticMapReduce ContainerPending Maximum 60 "${dims}")" \
  "$(exp_cw_q m6 AWS/ElasticMapReduce YARNMemoryAvailablePercentage Minimum 60 "${dims}")" \
  "$(exp_cw_q m7 AWS/ElasticMapReduce AppsRunning Maximum 60 "${dims}")" \
  "$(exp_cw_q m8 AWS/ElasticMapReduce AppsFailed Maximum 60 "${dims}")" \
  "$(exp_cw_q m9 AWS/ElasticMapReduce AppsCompleted Maximum 60 "${dims}")"

# Node-hours from the samples: running core and task nodes, plus the primary, held until the next sample.
jq -s --arg ws "${window_start}" --arg we "${window_end}" --argjson hourly "${node_hourly}" --argjson interval "${sample_seconds}" '
  ([.[] | select(.value != null) | ([.value.instanceGroups[]? | .running] | add // 0)]) as $n
  | {windowStart: $ws, windowEnd: $we, sampleIntervalSeconds: $interval, samples: ($n | length),
     nodeHours: ((($n | add // 0) * $interval) / 3600),
     assumedNodeHourlyUsd: $hourly,
     estimatedEmrUsd: (((($n | add // 0) * $interval) / 3600) * $hourly),
     note: "An estimate from sampled running instances (EC2 plus EMR fee; excludes EBS, NAT and the other toggles). The measured cost is read from Cost Explorer."}
' "${SC_RUN_DIR}/metrics/emr-capacity-samples.jsonl" | exp_put cost-inputs.json

[[ "${rc}" -eq 0 ]] || sc_fail "the pipeline ended with exit code ${rc} (recorded; raw results stay)" "${rc}"
sc_pass "experiment ${SC_EXPERIMENT_ID} (${mode}) collected"
