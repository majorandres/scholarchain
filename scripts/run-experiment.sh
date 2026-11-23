#!/usr/bin/env bash
# run-experiment.sh: run one approved experiment manifest and record the run. HUMAN USE ONLY for a real
# run (admin profile, plain shell); --check-only validates the manifest and Git state, calls no AWS,
# and may run anywhere.
#
# Usage:
#   scripts/run-experiment.sh --manifest experiments/manifests/NAME.json --approved-ceiling-usd N
#                             [--results-dir DIR] [--upload-s3]
#   scripts/run-experiment.sh --manifest experiments/manifests/NAME.json --check-only
#
# It runs ONLY a manifest that is committed and unchanged (decision U8): `git ls-files` lists it, no
# staged or unstaged change touches it, and the whole tree is clean (so the commit it records is what
# runs). Anything else is refused. The manifest schema is experiments/manifest.schema.json. The keys
# this script reads (experiment-engineer writes the schema; these are the names to match):
#   id                    string, [A-Za-z0-9._-]+
#   purpose               string
#   approvedCommit        the commit the manifest was approved at; must be HEAD or an ancestor of it
#   limits.emrMinUnits, limits.emrMaxUnits, limits.ecsMaxTasks, limits.maxConcurrency   integers
#   cost.estimateUsd, cost.hardCeilingUsd   numbers; the estimate may not exceed the ceiling
#   durationCapSeconds    integer; the runner is killed when it passes (exit 124 is recorded)
#   metrics               array of metric names the runner writes under <run folder>/metrics/
#   outputPrefix          relative path ([A-Za-z0-9._/-]+, no ..) under the results directory
#   runner                array: a tracked, unchanged .sh file under experiments/ or load-tests/, then its
#                         arguments. It runs with SC_RUN_DIR (the new run folder), SC_EXPERIMENT_ID,
#                         SC_DURATION_CAP_SECONDS, SC_MAX_CONCURRENCY, SC_ECS_MAX_TASKS, SC_EMR_MIN_UNITS,
#                         SC_EMR_MAX_UNITS, SC_OUTPUT_PREFIX, SC_REGION and SC_COMMIT in its environment.
# The cost approval: the human types --approved-ceiling-usd, which must be at least the manifest's
# hard ceiling. Nothing else authorises the spend.
#
# Each run writes raw results to a NEW run folder, RESULTS_DIR/OUTPUT_PREFIX/run-<UTC>-<commit12>, created
# with mkdir (never overwritten; an existing folder fails), plus run-record.json there: commit SHA,
# Region, start and end times, limits, cost, exit status and the metric locations.
#
# Required environment (names only; never printed):
#   AWS_PROFILE                       must be scholarchain for a real run (inherited by the runner)
#   SCHOLARCHAIN_STATE_BUCKET         name of the state bucket (account check)
#   SCHOLARCHAIN_BUCKET_REPORTS       --upload-s3 only: the reports bucket
#   SCHOLARCHAIN_EXPERIMENT_RESULTS_DIR  default for --results-dir (default /tmp/scholarchain-experiments)
#   Prerequisites: git, jq, timeout; aws CLI v2 for --upload-s3 and the account check.
#
# Output: the run folder. Markers: STEP, RUN-RECORD, RESULT.
# Exit codes: 0 PASS (runner exit 0); 1 a step failed; 2 REFUSED; 3 bad usage;
#             4 the runner failed or hit the duration cap (the record says which; raw results stay).
# Rollback: nothing outside the run folder (and the optional new S3 prefix) is written by this script.
#           What the runner changes in AWS is the experiment's own load; this script changes no
#           infrastructure. Stop a run with Ctrl-C (the runner is a child) or wait for the duration cap.

set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/lib/common.sh
source "${script_dir}/lib/common.sh"
repo_root="$(sc_repo_root "${BASH_SOURCE[0]}")"
env_dir="${repo_root}/infra/terraform/envs/course"
readonly EXIT_RUN_FAILED=4

manifest=""
approved_ceiling=""
results_dir="${SCHOLARCHAIN_EXPERIMENT_RESULTS_DIR:-/tmp/scholarchain-experiments}"
check_only="no"
upload_s3="no"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --manifest)
      [[ $# -ge 2 ]] || sc_usage_error "--manifest needs a value"
      manifest="$2"
      shift 2
      ;;
    --approved-ceiling-usd)
      [[ $# -ge 2 ]] || sc_usage_error "--approved-ceiling-usd needs a value"
      approved_ceiling="$2"
      shift 2
      ;;
    --results-dir)
      [[ $# -ge 2 ]] || sc_usage_error "--results-dir needs a value"
      results_dir="$2"
      shift 2
      ;;
    --check-only)
      check_only="yes"
      shift
      ;;
    --upload-s3)
      upload_s3="yes"
      shift
      ;;
    -h | --help)
      sc_usage "${BASH_SOURCE[0]}"
      exit 0
      ;;
    *) sc_usage_error "unknown argument: $1" ;;
  esac
done
[[ -n "${manifest}" ]] || sc_usage_error "--manifest is required"

sc_step "1/6 preflight" "tools and the manifest path"
sc_need_tool git jq timeout
manifest_abs="$(cd "$(dirname "${manifest}")" 2> /dev/null && pwd)/$(basename "${manifest}")" || sc_refuse "manifest directory not found"
[[ -f "${manifest_abs}" ]] || sc_refuse "manifest not found: ${manifest}"
case "${manifest_abs}" in
  "${repo_root}"/experiments/manifests/*.json) ;;
  *) sc_refuse "the manifest must be experiments/manifests/*.json inside this repository" ;;
esac
manifest_rel="${manifest_abs#"${repo_root}"/}"

sc_step "2/6 git" "the manifest is committed and unchanged; the tree is clean"
git -C "${repo_root}" ls-files --error-unmatch -- "${manifest_rel}" > /dev/null 2>&1 || sc_refuse "the manifest is not tracked by Git (git ls-files does not list it)"
git -C "${repo_root}" diff --quiet -- "${manifest_rel}" || sc_refuse "the manifest has unstaged changes"
git -C "${repo_root}" diff --cached --quiet -- "${manifest_rel}" || sc_refuse "the manifest has staged changes"
[[ "$(sc_tree_state "${repo_root}")" == "clean" ]] || sc_refuse "the tree is dirty (tracked changes or untracked files): commit or clean it"
commit="$(git -C "${repo_root}" rev-parse HEAD)"

sc_step "3/6 manifest" "required keys, limits, cost, approved commit"
req() { jq -e "$1" "${manifest_abs}" > /dev/null 2>&1 || sc_refuse "manifest check failed: $2"; }
req '.id | type == "string" and test("^[A-Za-z0-9._-]+$")' "id must be a string of letters, digits, dot, underscore, hyphen"
req '.purpose | type == "string" and length > 0' "purpose must be a non-empty string"
req '.approvedCommit | type == "string" and test("^[0-9a-f]{7,40}$")' "approvedCommit must be a hex commit"
req '[.limits.emrMinUnits, .limits.emrMaxUnits, .limits.ecsMaxTasks, .limits.maxConcurrency] | all(type == "number" and . >= 0 and . == floor)' "limits.emrMinUnits, emrMaxUnits, ecsMaxTasks and maxConcurrency must be non-negative integers"
req '.limits.emrMinUnits <= .limits.emrMaxUnits' "limits.emrMinUnits must not exceed limits.emrMaxUnits"
req '[.cost.estimateUsd, .cost.hardCeilingUsd] | all(type == "number" and . >= 0)' "cost.estimateUsd and cost.hardCeilingUsd must be numbers"
req '.cost.estimateUsd <= .cost.hardCeilingUsd' "cost.estimateUsd must not exceed cost.hardCeilingUsd"
req '.durationCapSeconds | type == "number" and . > 0 and . == floor' "durationCapSeconds must be a positive integer"
req '.metrics | type == "array" and all(.[]; type == "string" and test("^[A-Za-z0-9._-]+$"))' "metrics must be an array of metric names"
req '.outputPrefix | type == "string" and test("^[A-Za-z0-9._/-]+$") and (test("\\.\\.") | not) and (startswith("/") | not)' "outputPrefix must be a relative path with no .."
req '.runner | type == "array" and length > 0 and all(.[]; type == "string")' "runner must be a non-empty array of strings"
exp_id="$(jq -r '.id' "${manifest_abs}")"
approved_commit="$(jq -r '.approvedCommit' "${manifest_abs}")"
git -C "${repo_root}" merge-base --is-ancestor "${approved_commit}" "${commit}" 2> /dev/null \
  || sc_refuse "approvedCommit ${approved_commit} is not HEAD or an ancestor of it"
runner_rel="$(jq -r '.runner[0]' "${manifest_abs}")"
case "${runner_rel}" in
  experiments/*.sh | load-tests/*.sh) ;;
  *) sc_refuse "runner[0] must be a .sh file under experiments/ or load-tests/" ;;
esac
[[ "${runner_rel}" != *..* ]] || sc_refuse "runner[0] must not contain .."
git -C "${repo_root}" ls-files --error-unmatch -- "${runner_rel}" > /dev/null 2>&1 || sc_refuse "the runner is not tracked by Git"
git -C "${repo_root}" diff --quiet -- "${runner_rel}" || sc_refuse "the runner has unstaged changes"
cap_s="$(jq -r '.durationCapSeconds' "${manifest_abs}")"
ceiling="$(jq -r '.cost.hardCeilingUsd' "${manifest_abs}")"
printf 'experiment=%s approvedCommit=%s HEAD=%s costEstimateUsd=%s costHardCeilingUsd=%s durationCapSeconds=%s\n' \
  "${exp_id}" "${approved_commit}" "${commit:0:12}" "$(jq -r '.cost.estimateUsd' "${manifest_abs}")" "${ceiling}" "${cap_s}"

if [[ "${check_only}" == "yes" ]]; then
  sc_pass "manifest ${manifest_rel} is committed, unchanged and valid (--check-only: nothing was run)"
  exit 0
fi

sc_step "4/6 approval" "agent session, profile, cost ceiling, account"
sc_require_human_write
[[ -n "${approved_ceiling}" ]] || sc_refuse "--approved-ceiling-usd is required: the human states the spend they approve"
[[ "${approved_ceiling}" =~ ^[0-9]+(\.[0-9]+)?$ ]] || sc_usage_error "--approved-ceiling-usd must be a number"
jq -n -e --argjson a "${approved_ceiling}" --argjson c "${ceiling}" '$a >= $c' > /dev/null \
  || sc_refuse "the approved ceiling (${approved_ceiling}) is below the manifest's hard cost ceiling (${ceiling})"
[[ -n "${SCHOLARCHAIN_STATE_BUCKET:-}" ]] || sc_refuse "SCHOLARCHAIN_STATE_BUCKET is not set"
sc_need_tool aws
account_match="$(sc_account_matches_bootstrap)"
echo "matches the bootstrap state bucket: ${account_match}"
[[ "${account_match}" == "yes" ]] || sc_refuse "the caller's account does not match the bootstrap state bucket"
if [[ "${upload_s3}" == "yes" ]]; then
  [[ -n "${SCHOLARCHAIN_BUCKET_REPORTS:-}" ]] || sc_refuse "--upload-s3 needs SCHOLARCHAIN_BUCKET_REPORTS"
fi
region="$(sed -n 's/^region *= *"\(.*\)"/\1/p' "${env_dir}/terraform.tfvars" | head -n 1)"
# No fixed Region fallback (review finding 19): terraform.tfvars, else the environment, else refuse.
region="${region:-${AWS_REGION:-${AWS_DEFAULT_REGION:-}}}"
[[ -n "${region}" ]] || sc_refuse "the Region is unknown: set region in infra/terraform/envs/course/terraform.tfvars, or AWS_REGION"

sc_step "5/6 run" "a new run folder, then the runner under the duration cap"
output_prefix="$(jq -r '.outputPrefix' "${manifest_abs}")"
run_name="run-$(date -u +%Y%m%dT%H%M%SZ)-${commit:0:12}"
parent="${results_dir}/${output_prefix}"
mkdir -p "${parent}"
run_dir="${parent}/${run_name}"
mkdir "${run_dir}" || sc_fail "the run folder already exists or cannot be created: results are never overwritten"
mkdir "${run_dir}/metrics"
started="$(sc_utc_now)"
mapfile -t runner_cmd < <(jq -r '.runner[]' "${manifest_abs}")
runner_cmd[0]="${repo_root}/${runner_cmd[0]}"
run_rc=0
(
  cd "${repo_root}"
  SC_RUN_DIR="${run_dir}" SC_EXPERIMENT_ID="${exp_id}" SC_DURATION_CAP_SECONDS="${cap_s}" \
    SC_MAX_CONCURRENCY="$(jq -r '.limits.maxConcurrency' "${manifest_abs}")" SC_ECS_MAX_TASKS="$(jq -r '.limits.ecsMaxTasks' "${manifest_abs}")" \
    SC_EMR_MIN_UNITS="$(jq -r '.limits.emrMinUnits' "${manifest_abs}")" SC_EMR_MAX_UNITS="$(jq -r '.limits.emrMaxUnits' "${manifest_abs}")" \
    SC_OUTPUT_PREFIX="${output_prefix}" SC_REGION="${region}" SC_COMMIT="${commit}" \
    timeout --signal=TERM --kill-after=30 "${cap_s}" bash "${runner_cmd[@]}"
) > "${run_dir}/runner.log" 2>&1 || run_rc=$?
ended="$(sc_utc_now)"
if [[ "${run_rc}" -eq 0 ]]; then
  run_state="COMPLETED"
elif [[ "${run_rc}" -eq 124 ]]; then
  run_state="DURATION-CAP"
else
  run_state="RUNNER-FAILED"
fi
echo "runner finished: ${run_state} (exit ${run_rc}) after the cap of ${cap_s}s at most"

sc_step "6/6 record" "run-record.json with the metric locations"
metric_locations="$(jq -c --arg dir "${run_dir}/metrics" '[.metrics[] | {name: ., path: ($dir + "/" + .)}]' "${manifest_abs}")"
present="[]"
for entry in "${run_dir}"/metrics/*; do
  [[ -e "${entry}" ]] || continue
  present="$(jq -c --arg n "$(basename "${entry}")" '. + [$n]' <<< "${present}")"
done
metric_locations="$(jq -c --argjson p "${present}" 'map(. + {present: (.name as $n | any($p[]; . == $n or startswith($n + ".")))})' <<< "${metric_locations}")"
s3_location=""
if [[ "${upload_s3}" == "yes" ]]; then
  s3_key="experiments/${output_prefix}/${run_name}"
  existing="$(sc_aws_read s3api list-objects-v2 --bucket "${SCHOLARCHAIN_BUCKET_REPORTS}" --prefix "${s3_key}/" --max-items 1 --query 'Contents[0].Key' --output text 2> /dev/null || true)"
  if [[ -n "${existing}" && "${existing}" != "None" ]]; then
    sc_fail "the S3 prefix for this run already holds objects: never overwritten" "${EXIT_RUN_FAILED}"
  fi
  s3_location="<bucket:reports>/${s3_key}/"
fi
jq -n --arg id "${exp_id}" --arg manifest "${manifest_rel}" --arg msha "$(sc_sha256 "${manifest_abs}")" --arg commit "${commit}" \
  --arg approved "${approved_commit}" --arg region "${region}" --arg started "${started}" --arg ended "${ended}" \
  --arg state "${run_state}" --argjson rc "${run_rc}" --argjson limits "$(jq -c '.limits' "${manifest_abs}")" \
  --argjson cost "$(jq -c '.cost' "${manifest_abs}")" --argjson cap "${cap_s}" --arg approvedCeiling "${approved_ceiling}" \
  --arg dir "${run_dir}" --argjson metrics "${metric_locations}" --arg s3 "${s3_location}" \
  '{schema: "run-record@1", experimentId: $id, manifest: $manifest, manifestSha256: $msha, commit: $commit,
    approvedCommit: $approved, region: $region, startedUtc: $started, endedUtc: $ended, state: $state,
    runnerExitCode: $rc, limits: $limits, cost: $cost, approvedCeilingUsd: ($approvedCeiling | tonumber),
    durationCapSeconds: $cap, runFolder: $dir, runnerLog: ($dir + "/runner.log"), metricLocations: $metrics,
    s3Location: $s3}' > "${run_dir}/run-record.json"
echo "RUN-RECORD ${run_dir}/run-record.json state=${run_state}"

if [[ "${upload_s3}" == "yes" ]]; then
  SC_AWS_WRITE_TIMEOUT=900 sc_aws_write s3 cp --recursive --only-show-errors "${run_dir}" "s3://${SCHOLARCHAIN_BUCKET_REPORTS}/${s3_key}/" \
    || sc_fail "S3 upload of the run folder failed (the local folder is intact)" "${EXIT_RUN_FAILED}"
  echo "uploaded to ${s3_location}"
fi

if [[ "${run_state}" != "COMPLETED" ]]; then
  sc_fail "the run ended ${run_state} (recorded; raw results stay in the run folder)" "${EXIT_RUN_FAILED}"
fi
sc_pass "experiment ${exp_id} completed; run folder ${run_name}"
