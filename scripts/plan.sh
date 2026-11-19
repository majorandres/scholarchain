#!/usr/bin/env bash
# plan.sh: read-only Terraform plan of the course environment, with the plan file's sha256
# recorded and the full plan output shown. It never applies anything.
#
# Usage:
#   scripts/plan.sh [--analytics on|off] [--runtime on|off] [--name NAME]
#                   [--out-dir DIR] [--require-clean]
#
# Required environment (names only; values are never printed):
#   AWS_PROFILE                 must be scholarchain-ro (read-only)
#   SCHOLARCHAIN_STATE_BUCKET   name of the state bucket (output of infra/terraform/bootstrap)
#   TF_VAR_budget_email         budget alert email (needed by the configuration; never printed)
#
# Output (in --out-dir, default /tmp/scholarchain-plans):
#   NAME.tfplan   the plan file (the .tfplan suffix is ignored by Git)
#   NAME.txt      the full plan text
#   NAME.record   git SHA, tree state, toggles, counts and the sha256 of NAME.tfplan
#
# Greppable markers: lines starting with STEP, PLAN-SUMMARY, PLAN-CHECKSUM, RESULT.

set -euo pipefail

readonly READ_ONLY_PROFILE="scholarchain-ro"

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd "${script_dir}/.." && pwd)"
env_dir="${repo_root}/infra/terraform/envs/course"

analytics="off"
runtime="off"
name=""
out_dir="/tmp/scholarchain-plans"
require_clean="no"

step() { printf 'STEP %s: %s\n' "$1" "$2"; }
fail() {
  printf 'RESULT: FAIL %s\n' "$1" >&2
  exit 1
}

usage() {
  sed -n '2,22p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --analytics)
      [[ $# -ge 2 ]] || fail "--analytics needs on or off"
      analytics="$2"
      shift 2
      ;;
    --runtime)
      [[ $# -ge 2 ]] || fail "--runtime needs on or off"
      runtime="$2"
      shift 2
      ;;
    --name)
      [[ $# -ge 2 ]] || fail "--name needs a value"
      name="$2"
      shift 2
      ;;
    --out-dir)
      [[ $# -ge 2 ]] || fail "--out-dir needs a value"
      out_dir="$2"
      shift 2
      ;;
    --require-clean)
      require_clean="yes"
      shift
      ;;
    -h | --help)
      usage
      exit 0
      ;;
    *)
      fail "unknown argument: $1"
      ;;
  esac
done

for toggle in "${analytics}" "${runtime}"; do
  [[ "${toggle}" == "on" || "${toggle}" == "off" ]] || fail "toggle values must be on or off"
done
analytics_tf="false"
runtime_tf="false"
if [[ "${analytics}" == "on" ]]; then analytics_tf="true"; fi
if [[ "${runtime}" == "on" ]]; then runtime_tf="true"; fi
if [[ -z "${name}" ]]; then
  name="course-analytics-${analytics}-runtime-${runtime}"
fi
[[ "${name}" =~ ^[A-Za-z0-9._-]+$ ]] || fail "--name may contain only letters, digits, dot, underscore, hyphen"

step "1/6 preflight" "checking profile, environment and tools"
[[ "${AWS_PROFILE:-}" == "${READ_ONLY_PROFILE}" ]] || fail "AWS_PROFILE must be ${READ_ONLY_PROFILE}"
[[ -n "${SCHOLARCHAIN_STATE_BUCKET:-}" ]] || fail "SCHOLARCHAIN_STATE_BUCKET is not set"
[[ -n "${TF_VAR_budget_email:-}" ]] || fail "TF_VAR_budget_email is not set"
command -v terraform > /dev/null || fail "terraform not found"
command -v sha256sum > /dev/null || fail "sha256sum not found"
command -v git > /dev/null || fail "git not found"
[[ -d "${env_dir}" ]] || fail "missing ${env_dir}"

step "2/6 source tree" "recording the commit and tree state"
git_sha="$(git -C "${repo_root}" rev-parse HEAD)"
if [[ -n "$(git -C "${repo_root}" status --porcelain -- infra scripts)" ]]; then
  tree_state="dirty"
else
  tree_state="clean"
fi
printf 'commit=%s tree(infra,scripts)=%s\n' "${git_sha}" "${tree_state}"
if [[ "${require_clean}" == "yes" && "${tree_state}" != "clean" ]]; then
  fail "infra or scripts have uncommitted changes and --require-clean was given"
fi

# A .tfplan holds sensitive values and the account ID in clear: owner-only files and directory.
umask 077
mkdir -p "${out_dir}"
plan_file="${out_dir}/${name}.tfplan"
text_file="${out_dir}/${name}.txt"
record_file="${out_dir}/${name}.record"

step "3/6 init" "terraform init against the S3 backend (read-only profile)"
terraform -chdir="${env_dir}" init -input=false -reconfigure \
  -backend-config="bucket=${SCHOLARCHAIN_STATE_BUCKET}"

step "4/6 validate" "terraform validate"
terraform -chdir="${env_dir}" validate

step "5/6 plan" "analytics_enabled=${analytics_tf} runtime_enabled=${runtime_tf} (-lock=false, full output follows)"
plan_rc=0
terraform -chdir="${env_dir}" plan -input=false -lock=false -no-color -detailed-exitcode \
  -var "analytics_enabled=${analytics_tf}" \
  -var "runtime_enabled=${runtime_tf}" \
  -out="${plan_file}" | tee "${text_file}" || plan_rc="${PIPESTATUS[0]}"
if [[ "${plan_rc}" != "0" && "${plan_rc}" != "2" ]]; then
  fail "terraform plan failed with exit code ${plan_rc}"
fi

step "6/6 summary" "counts, replacements, IAM, cost, checksum"
checksum="$(sha256sum "${plan_file}" | cut -d' ' -f1)"

if grep -q '^Plan: ' "${text_file}"; then
  counts="$(grep '^Plan: ' "${text_file}" | tail -n 1)"
else
  counts="Plan: 0 to add, 0 to change, 0 to destroy."
fi

stateful_re='aws_s3_bucket\.|aws_s3vectors_|aws_dynamodb_table\.|aws_neptune_cluster\.|aws_secretsmanager_secret\.|aws_ecr_repository\.'
cost_re='aws_nat_gateway|aws_eip\.|aws_emr_cluster|aws_neptune_cluster_instance|aws_neptune_cluster\.|aws_ecs_service|aws_vpc_endpoint\.interface|aws_apigatewayv2_vpc_link|aws_cloudwatch_dashboard'

echo "PLAN-SUMMARY ${counts}"
echo "PLAN-SUMMARY replacements (must be explained):"
grep -E '# .* must be replaced|# .* will be replaced' "${text_file}" || echo "  none"
echo "PLAN-SUMMARY destroyed resources (must be explained):"
grep -E '# .* will be destroyed' "${text_file}" || echo "  none"
echo "PLAN-SUMMARY stateful resources touched by destroy or replace (blocks the plan unless explained):"
{ grep -E '# .* (will be destroyed|must be replaced|will be replaced)' "${text_file}" | grep -E "${stateful_re}"; } || echo "  none"
echo "PLAN-SUMMARY IAM changes:"
{ grep -E '^  # .*aws_iam_' "${text_file}"; } || echo "  none"
echo "PLAN-SUMMARY high-cost resources in the plan:"
{ grep -E '^  # ' "${text_file}" | grep -E "${cost_re}"; } || echo "  none"
echo "PLAN-CHECKSUM sha256=${checksum} file=${plan_file}"

{
  echo "name=${name}"
  echo "commit=${git_sha}"
  echo "tree_infra_scripts=${tree_state}"
  echo "analytics_enabled=${analytics_tf}"
  echo "runtime_enabled=${runtime_tf}"
  echo "${counts}"
  echo "plan_sha256=${checksum}"
} > "${record_file}"

printf 'RESULT: OK plan recorded in %s (exit code %s: 0 no changes, 2 changes)\n' "${record_file}" "${plan_rc}"
