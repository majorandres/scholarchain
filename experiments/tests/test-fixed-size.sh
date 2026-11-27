#!/usr/bin/env bash
# Offline test of the fixed-size check and the capacity read in experiments/runners/lib.sh (work order W1-K1).
# No AWS call: a stub `aws` on PATH answers from fixtures. The stub has NO `emr list-instance-groups` operation, as
# in the installed AWS CLI, so a runner that still used it would record null groups and this test would fail.
# It also covers (phase 15 window-2 prep): the real CLI's 0-byte answer for get-managed-scaling-policy on a cluster with
# no policy, the runner's call of exp_scaling_step, and the ECS task identifiers (run-task's "None" or empty ARN stops at
# once, and task-launch.jsonl and describe-tasks output carry the short task ID, never an ARN).
# Run: bash experiments/tests/test-fixed-size.sh   (exit 0 when every case passes)
set -uo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "${work}"' EXIT
mkdir -p "${work}/bin"
export STUB_LOG="${work}/calls.log"
: > "${STUB_LOG}"

cat > "${work}/bin/aws" << 'STUB'
#!/usr/bin/env bash
# stub aws: records the operation, answers from $STUB_DESCRIBE (describe-cluster) and $STUB_POLICY.
args=("$@")
for a in "${args[@]}"; do
  [[ "${a}" == "--cli-read-timeout" || "${a}" == "--cli-connect-timeout" ]] && continue
done
echo "$*" >> "${STUB_LOG}"
case "$*" in
  *"emr describe-cluster"*)
    [[ -f "${STUB_DESCRIBE:-/nonexistent}" ]] || { echo "describe failed" >&2; exit 254; }
    cat "${STUB_DESCRIBE}" ;;
  *"emr get-managed-scaling-policy"*) cat "${STUB_POLICY}" ;;
  *"emr put-managed-scaling-policy"*) echo '{}' ;;
  *"emr list-instance-groups"*) echo "argument operation: Found invalid choice 'list-instance-groups'" >&2; exit 252 ;;
  *"ecs run-task"*) cat "${STUB_RUNTASK}" ;;
  *"ecs describe-tasks"*) cat "${STUB_DESCTASKS}" ;;
  *) echo "stub: unexpected call" >&2; exit 253 ;;
esac
STUB
chmod +x "${work}/bin/aws"
export PATH="${work}/bin:${PATH}"

# shellcheck source=experiments/runners/lib.sh
source "${root}/experiments/runners/lib.sh"

mk_describe() { # FILE CORE_REQ CORE_RUN [extra groups JSON array]
  jq -n --argjson rq "$2" --argjson rn "$3" --argjson extra "${4:-[]}" '{Cluster: {Status: {State: "WAITING"}, InstanceGroups: ([
    {InstanceGroupType: "MASTER", RequestedInstanceCount: 1, RunningInstanceCount: 1, Status: {State: "RUNNING"}},
    {InstanceGroupType: "CORE", RequestedInstanceCount: $rq, RunningInstanceCount: $rn, Status: {State: "RUNNING"}}] + $extra)}}' > "$1"
}

pass=0
fail=0
# check NAME EXPECTED_RC COMMAND...: runs in a subshell (sc_refuse exits).
check() {
  local name="$1" want="$2" rc
  shift 2
  ( "$@" ) > "${work}/out.txt" 2> "${work}/err.txt"
  rc=$?
  if [[ "${rc}" -eq "${want}" ]]; then
    pass=$((pass + 1))
    echo "ok   ${name} (rc ${rc})"
  else
    fail=$((fail + 1))
    echo "FAIL ${name}: rc ${rc}, wanted ${want}; $(head -c 300 "${work}/err.txt")"
  fi
}

# scale MIN MAX POLICY_FILE DESCRIBE_FILE [SET_SCALING]: runs the runner's real step 2 (exp_scaling_step in lib.sh, the
# function emr-pipeline.sh calls) against the stub aws, with a fresh run directory and an empty call log.
scale() {
  local policy
  export STUB_POLICY="$3" STUB_DESCRIBE="$4"
  export SC_EMR_MIN_UNITS="$1" SC_EMR_MAX_UNITS="$2" SC_RUN_DIR="${work}/run"
  if [[ -n "${5:-}" ]]; then export SCHOLARCHAIN_EXP_SET_SCALING="$5"; else unset SCHOLARCHAIN_EXP_SET_SCALING; fi
  rm -rf "${SC_RUN_DIR}"
  mkdir -p "${SC_RUN_DIR}/metrics"
  : > "${STUB_LOG}"
  policy="$(aws emr get-managed-scaling-policy --cluster-id j-X --output json)" || return 1
  exp_scaling_step j-X "${policy}"
}
# step2 N POLICY_FILE DESCRIBE_FILE: fixed mode (min = max = N), no SET_SCALING.
step2() { scale "$1" "$1" "$2" "$3"; }
no_put() { ! grep -q 'put-managed-scaling-policy' "${STUB_LOG}"; }

echo '{}' > "${work}/policy-none.json"
echo '{"ManagedScalingPolicy": null}' > "${work}/policy-null.json"
echo '{"ManagedScalingPolicy":{"ComputeLimits":{"UnitType":"Instances","MinimumCapacityUnits":2,"MaximumCapacityUnits":4}}}' > "${work}/policy-present.json"

mk_describe "${work}/d-22.json" 2 2
mk_describe "${work}/d-21.json" 2 1
mk_describe "${work}/d-44.json" 4 4
mk_describe "${work}/d-task.json" 2 2 '[{"InstanceGroupType":"TASK","RequestedInstanceCount":0,"RunningInstanceCount":0,"Status":{"State":"RUNNING"}}]'
jq -n '{Cluster: {Status: {State: "WAITING"}}}' > "${work}/d-nogroups.json"
jq '.Cluster.InstanceCollectionType = "INSTANCE_FLEET" | .Cluster.InstanceFleets = [{InstanceFleetType: "CORE", TargetOnDemandCapacity: 2, ProvisionedOnDemandCapacity: 2, Status: {State: "RUNNING"}}]' "${work}/d-22.json" > "${work}/d-fleet.json"

check "no policy ({}) + CORE 2/2 -> pass" 0 step2 2 "${work}/policy-none.json" "${work}/d-22.json"
check "policy null + CORE 2/2 -> pass" 0 step2 2 "${work}/policy-null.json" "${work}/d-22.json"
check "no policy + CORE 4/4 for N=4 -> pass" 0 step2 4 "${work}/policy-none.json" "${work}/d-44.json"
check "policy present -> refuse" 2 step2 2 "${work}/policy-present.json" "${work}/d-22.json"
check "CORE 2 requested / 1 running -> refuse" 2 step2 2 "${work}/policy-none.json" "${work}/d-21.json"
check "CORE 2/2 but N=4 -> refuse" 2 step2 4 "${work}/policy-none.json" "${work}/d-22.json"
check "TASK group present -> refuse" 2 step2 2 "${work}/policy-none.json" "${work}/d-task.json"
check "instance fleets -> refuse" 2 step2 2 "${work}/policy-none.json" "${work}/d-fleet.json"
check "no InstanceGroups key -> refuse" 2 step2 2 "${work}/policy-none.json" "${work}/d-nogroups.json"
check "describe-cluster fails -> refuse (fail closed)" 2 step2 2 "${work}/policy-none.json" "${work}/missing.json"
check "N=0 -> refuse" 2 step2 0 "${work}/policy-none.json" "${work}/d-22.json"

# The evidence names the groups; the sampler value carries them (the cost estimate sums .running).
ev="$( (step2 2 "${work}/policy-none.json" "${work}/d-22.json" > /dev/null 2>&1; cat "${work}/run/metrics/scaling-fixed-size-evidence.json") 2> /dev/null)"
check "evidence: CORE running 2, policy absent" 0 jq -e '.managedScalingPolicyPresent == false and ([.instanceGroups[] | select(.type == "CORE")][0].running == 2)' <<< "${ev}"
export STUB_DESCRIBE="${work}/d-22.json"
cap="$(exp_emr_capacity j-X)"
check "sampler value: running sum is 3 (1 MASTER + 2 CORE), not 0" 0 jq -e '([.instanceGroups[].running] | add) == 3 and .readError == null' <<< "${cap}"
export STUB_DESCRIBE="${work}/missing.json"
cap="$(exp_emr_capacity j-X)"
check "sampler failed read is visible (readError, null groups)" 0 jq -e '.readError != null and .instanceGroups == null' <<< "${cap}"

# The runner source must not call list-instance-groups any more.
check "runner and lib do not call list-instance-groups" 0 bash -c "! grep -n 'emr list-instance-groups' '${root}/experiments/runners/emr-pipeline.sh' '${root}/experiments/runners/lib.sh' | grep -v '^[^:]*:[0-9]*:#'"
check "stub never saw list-instance-groups" 0 bash -c "! grep -q 'list-instance-groups' '${STUB_LOG}'"

# Branch selection and the SET_SCALING refusal, through the runner's real function.
check "min = max, no policy -> pass" 0 scale 2 2 "${work}/policy-none.json" "${work}/d-22.json"
check "  ... and no put-managed-scaling-policy call" 0 no_put
check "min = max, SET_SCALING=yes -> refuse (exit 2)" 2 scale 2 2 "${work}/policy-none.json" "${work}/d-22.json" yes
check "  ... and no put-managed-scaling-policy call" 0 no_put
check "min = max, SET_SCALING=yes, policy present -> refuse (exit 2)" 2 scale 2 2 "${work}/policy-present.json" "${work}/d-22.json" yes
check "  ... and no put-managed-scaling-policy call" 0 no_put
check "min < max, matching policy -> pass" 0 scale 2 4 "${work}/policy-present.json" "${work}/d-22.json"
check "  ... and no write" 0 no_put
check "min < max, differing policy, no SET_SCALING -> refuse (exit 2)" 2 scale 1 4 "${work}/policy-present.json" "${work}/d-22.json"
check "  ... and no write" 0 no_put
check "min < max, no policy, no SET_SCALING -> refuse (exit 2)" 2 scale 2 4 "${work}/policy-none.json" "${work}/d-22.json"
check "min < max, differing policy, SET_SCALING=yes -> applies once" 0 scale 1 4 "${work}/policy-present.json" "${work}/d-22.json" yes
check "  ... exactly one put-managed-scaling-policy call" 0 bash -c "[[ \$(grep -c 'put-managed-scaling-policy' '${STUB_LOG}') -eq 1 ]]"

# The real CLI prints 0 BYTES (not {}) for get-managed-scaling-policy on a cluster with no policy, and exits 0.
: > "${work}/policy-empty.json"
printf '\n  \n' > "${work}/policy-blank.json"
check "EMPTY (0 bytes) policy + CORE 2/2 for N=2 -> pass (treated as no policy)" 0 step2 2 "${work}/policy-empty.json" "${work}/d-22.json"
check "  ... and no put-managed-scaling-policy call" 0 no_put
check "whitespace-only policy + CORE 4/4 for N=4 -> pass" 0 step2 4 "${work}/policy-blank.json" "${work}/d-44.json"
check "EMPTY policy but CORE 2/2 for N=4 -> refuse (the capacity check still runs)" 2 step2 4 "${work}/policy-empty.json" "${work}/d-22.json"
check "EMPTY policy, min = max, SET_SCALING=yes -> refuse (exit 2)" 2 scale 2 2 "${work}/policy-empty.json" "${work}/d-22.json" yes
check "EMPTY policy, min < max, no SET_SCALING -> refuse (no policy differs from 2..4)" 2 scale 2 4 "${work}/policy-empty.json" "${work}/d-22.json"
check "  ... and no put-managed-scaling-policy call" 0 no_put
ev0="$( (step2 2 "${work}/policy-empty.json" "${work}/d-22.json" > /dev/null 2>&1; cat "${work}/run/metrics/scaling-fixed-size-evidence.json") 2> /dev/null)"
check "evidence with an EMPTY policy read: policy absent, CORE running 2" 0 jq -e '.managedScalingPolicyPresent == false and ([.instanceGroups[] | select(.type == "CORE")][0].running == 2)' <<< "${ev0}"
say="$( (step2 2 "${work}/policy-empty.json" "${work}/d-22.json") 2> /dev/null)"
check "  ... the step prints the 0-byte note" 0 grep -q '0 bytes' <<< "${say}"

# The runner must call exp_scaling_step (review-report-w1k1-r2 finding 2): without this call the fixed-size
# verification and the SET_SCALING refusal would be skipped and every case above would still pass.
check "emr-pipeline.sh calls exp_scaling_step with the cluster and the policy read (non-comment line)" 0 bash -c "grep -v '^[[:space:]]*#' '${root}/experiments/runners/emr-pipeline.sh' | grep -q -F 'exp_scaling_step \"\${cluster}\" \"\${policy}\"'"
check "  ... and it comes after the policy read and before the pipeline start" 0 bash -c "f='${root}/experiments/runners/emr-pipeline.sh'; a=\$(grep -n 'get-managed-scaling-policy' \"\$f\" | head -n1 | cut -d: -f1); b=\$(grep -n -F 'exp_scaling_step \"\${cluster}\"' \"\$f\" | head -n1 | cut -d: -f1); c=\$(grep -n 'run-bounded-pipeline.sh' \"\$f\" | grep -v ':#' | head -n1 | cut -d: -f1); [[ -n \"\$a\" && -n \"\$b\" && -n \"\$c\" && \"\$a\" -lt \"\$b\" && \"\$b\" -lt \"\$c\" ]]"

# ---- ECS task identifiers: run-task "None" guard, short task IDs in raw files --------------------------------------
export SC_RUN_DIR="${work}/ecsrun" SC_EXPERIMENT_ID="test-exp"
export SCHOLARCHAIN_ECS_CLUSTER="testcluster" SCHOLARCHAIN_WORKER_TASK_DEF="worker:1" SCHOLARCHAIN_APP_SUBNETS="subnet-aaa"
export SCHOLARCHAIN_WORKER_SECURITY_GROUP="sg-aaa" exp_worker_container="worker"
arn_real="arn:aws:ecs:us-east-1:000000000000:task/testcluster/0123456789abcdef0123456789abcdef"
id_real="0123456789abcdef0123456789abcdef"
printf '{"tasks":[{"taskArn":"%s"}],"failures":[]}\n' "${arn_real}" > "${work}/rt-real.json"
echo '{"tasks":[{"taskArn":"None"}],"failures":[]}' > "${work}/rt-none.json"
echo '{"tasks":[{"taskArn":null}],"failures":[]}' > "${work}/rt-null.json"
echo '{"tasks":[],"failures":[{"reason":"MISSING"}]}' > "${work}/rt-empty.json"
printf '{"tasks":[{"taskArn":"%s"}],"failures":[{"reason":"X"}]}\n' "${arn_real}" > "${work}/rt-fail.json"
launch="${SC_RUN_DIR}/metrics/task-launch.jsonl"
fresh_run() {
  rm -rf "${SC_RUN_DIR}"
  mkdir -p "${SC_RUN_DIR}/metrics"
  exp_new_log task-launch.jsonl
}
# runjob FIXTURE: one exp_ecs_run_job against the stub; stdout and stderr go to ${work}/rj.out and rj.err; returns its code.
runjob() {
  export STUB_RUNTASK="$1"
  fresh_run
  exp_ecs_run_job "s3://bucket/units/x.jsonl" "job-1" 10 > "${work}/rj.out" 2> "${work}/rj.err"
}
case_real() {
  runjob "${work}/rt-real.json" || return 1
  [[ "$(cat "${work}/rj.out")" == "${arn_real}" ]] \
    && jq -e --arg i "${id_real}" '.launched == true and .taskId == $i and (has("taskArn") | not)' "${launch}" > /dev/null \
    && ! grep -q 'arn:' "${launch}" "${work}/rj.err"
}
case_stops() { # FIXTURE: rc 3, no stdout, launched false, no ARN anywhere
  local rc=0
  runjob "$1" || rc=$?
  [[ "${rc}" -eq 3 && ! -s "${work}/rj.out" ]] \
    && jq -e '.launched == false and .taskId == ""' "${launch}" > /dev/null \
    && grep -q 'returned no task' "${work}/rj.err" && ! grep -q 'arn:' "${launch}" "${work}/rj.err"
}
case_failures() { # a task plus a reported failure: rc 1, nothing printed on stdout
  local rc=0
  runjob "${work}/rt-fail.json" || rc=$?
  [[ "${rc}" -eq 1 && ! -s "${work}/rj.out" ]] && ! grep -q 'arn:' "${launch}"
}
check "run-task with a real ARN: ARN on stdout for the caller, launch record holds the short ID only" 0 case_real
check "run-task answers taskArn None -> rc 3, stops, nothing on stdout, no ARN recorded" 0 case_stops "${work}/rt-none.json"
check "run-task answers taskArn null -> rc 3, stops" 0 case_stops "${work}/rt-null.json"
check "run-task answers no task (failures only) -> rc 3, stops" 0 case_stops "${work}/rt-empty.json"
check "run-task answers a task with a reported failure -> rc 1, no ARN recorded" 0 case_failures
case_describe() { # describe-tasks output (the stub answers the query's projection, with ARNs) carries taskId, no ARN
  printf '{"tasks":[{"taskArn":"%s","lastStatus":"STOPPED","exitCodes":[0]}],"failures":[]}\n' "${arn_real}" > "${work}/dt.json"
  export STUB_DESCTASKS="${work}/dt.json"
  local out
  out="$(exp_ecs_describe "${arn_real}")" || return 1
  jq -e --arg i "${id_real}" '.tasks[0].taskId == $i and (.tasks[0] | has("taskArn") | not) and .tasks[0].lastStatus == "STOPPED"' <<< "${out}" > /dev/null \
    && ! grep -q 'arn:' <<< "${out}"
}
check "describe-tasks output: short taskId, no taskArn, no ARN text" 0 case_describe
check "failure-recovery.sh and embedding-backlog.sh stop on rc 3 / None (guard text present, non-comment)" 0 bash -c "grep -v '^[[:space:]]*#' '${root}/experiments/runners/embedding-backlog.sh' | grep -q 'launch_rc}\" -eq 3' && grep -v '^[[:space:]]*#' '${root}/experiments/runners/failure-recovery.sh' | grep -q 'first_rc}\" -eq 0'"
check "no experiment runner records or prints a task ARN field (taskArn only in queries that jq converts)" 0 bash -c "! grep -n 'taskArn: \$a\|taskId: taskArn\|{taskArn: taskArn, lastStatus: lastStatus, desiredStatus: desiredStatus, stopCode' '${root}/experiments/runners/'*.sh"

echo "passed ${pass}, failed ${fail}"
[[ "${fail}" -eq 0 ]]
