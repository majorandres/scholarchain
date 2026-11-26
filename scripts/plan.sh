#!/usr/bin/env bash
# plan.sh: read-only Terraform plan of the course environment, with the plan file's sha256
# recorded and the full plan output shown. It never applies anything.
#
# Usage:
#   scripts/plan.sh [--analytics on|off] [--runtime on|off] [--name NAME]
#                   [--out-dir DIR] [--require-clean] [--emr-primary-type m5.xlarge]
#                   [--neptune-instance-class db.t4g.medium|db.r6g.large] [--emr-core-nodes 2|4]
#
# --require-clean: refuse when the tree has uncommitted or untracked changes (infra, scripts or anywhere). A plan that is meant to be
#   deployed MUST be made with it: scripts/deploy.sh refuses any plan record whose tree_infra_scripts or
#   tree_all is not "clean". Without the option plan.sh is for review only.
# --emr-primary-type TYPE: the EMR primary node type, passed as -var master_instance_type and written to
#   the record (emr_primary_instance_type) and to the PLAN-SUMMARY. Default m5.xlarge (decisions J1
#   and K9: EMR rejects m5.large). Only m5.xlarge passes the Terraform validation.
# --neptune-instance-class CLASS: the Neptune writer's instance class (decision K31), passed as
#   -var neptune_instance_class and written to the record (neptune_instance_class) and to the
#   PLAN-SUMMARY. Default db.t4g.medium. db.r6g.large (16 GiB) is for a bulk-load window only: plan
#   again with the default (or with the runtime off) afterwards. Any other value is refused (exit 3).
# --emr-core-nodes 2|4: a FIXED EMR size for experiment B (decision D3). Passed as -var emr_core_nodes,
#   which starts the cluster with that many core nodes at a fixed size, with no managed-scaling policy
#   (EMR rejects min = max), no task group and no automatic scaling, so capacity cannot change.
#   Written to the record as emr_core_nodes=2|4 and shown on the PLAN-SUMMARY. When the option is
#   omitted nothing is passed (emr_core_nodes stays null): 2 core nodes with managed scaling 2..4, the
#   Phase 14 behaviour, and the record says emr_core_nodes=default. Any other value is refused (exit 3)
#   before any AWS call. It applies only with --analytics on. Cost (m5.xlarge $0.24 per node-hour):
#   about $0.83 for the 2-core run, about $1.12 for the 4-core run.
#
# Required environment (names only; values are never printed):
#   AWS_PROFILE                 must be scholarchain-ro (read-only)
#   SCHOLARCHAIN_STATE_BUCKET   name of the state bucket (output of infra/terraform/bootstrap)
#   TF_VAR_budget_email         budget alert email (needed by the configuration; never printed)
# Optional: SCHOLARCHAIN_TF_TIMEOUT_SECONDS bounds terraform init and plan (default 7200).
#
# The terminal copy of the init and plan output has the 12-digit account number masked as <account-id>
# (and ECR registry hosts as <registry>). NAME.txt keeps the raw text, in a 0600 file.
#
# The image tag of the runtime task definitions is the first 12 characters of HEAD, passed as
# -var image_tag, so the signed plan names the tag that scripts/deploy.sh pushes (deploy path (a)).
#
# Output (in --out-dir, default /tmp/scholarchain-plans; the directory is made owner-only, existing
# files of the same name are chmod 600, and a directory owned by another user is refused):
#   NAME.tfplan   the plan file (the .tfplan suffix is ignored by Git; it holds sensitive values)
#   NAME.txt      the full plan text
#   NAME.record   key=value record: commit, tree state, toggles, image tag, counts, sha256 of NAME.tfplan
#
# Greppable markers: STEP, PLAN-SUMMARY, PLAN-CHECKSUM, RESULT.
# Exit codes: 0 PASS (exit 0 or 2 of terraform plan: no changes, or changes); 1 a step failed;
#             2 REFUSED (wrong profile, missing variable or tool, dirty tree with --require-clean,
#             out-dir owned by another user); 3 bad usage.
# Rollback: none needed. Nothing in AWS or in the state changes (the plan is made with -lock=false).

set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/lib/common.sh
source "${script_dir}/lib/common.sh"
repo_root="$(sc_repo_root "${BASH_SOURCE[0]}")"
env_dir="${repo_root}/infra/terraform/envs/course"

analytics="off"
runtime="off"
name=""
out_dir="/tmp/scholarchain-plans"
require_clean="no"
emr_primary_type="m5.xlarge"
neptune_instance_class="db.t4g.medium"
emr_core_nodes="default"
emr_core_given="no"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --analytics)
      [[ $# -ge 2 ]] || sc_usage_error "--analytics needs on or off"
      analytics="$2"
      shift 2
      ;;
    --runtime)
      [[ $# -ge 2 ]] || sc_usage_error "--runtime needs on or off"
      runtime="$2"
      shift 2
      ;;
    --name)
      [[ $# -ge 2 ]] || sc_usage_error "--name needs a value"
      name="$2"
      shift 2
      ;;
    --out-dir)
      [[ $# -ge 2 ]] || sc_usage_error "--out-dir needs a value"
      out_dir="$2"
      shift 2
      ;;
    --require-clean)
      require_clean="yes"
      shift
      ;;
    --emr-primary-type)
      [[ $# -ge 2 ]] || sc_usage_error "--emr-primary-type needs m5.xlarge"
      emr_primary_type="$2"
      shift 2
      ;;
    --neptune-instance-class)
      [[ $# -ge 2 ]] || sc_usage_error "--neptune-instance-class needs db.t4g.medium or db.r6g.large"
      neptune_instance_class="$2"
      shift 2
      ;;
    --emr-core-nodes)
      [[ $# -ge 2 ]] || sc_usage_error "--emr-core-nodes needs 2 or 4"
      emr_core_nodes="$2"
      emr_core_given="yes"
      shift 2
      ;;
    -h | --help)
      sc_usage "${BASH_SOURCE[0]}"
      exit 0
      ;;
    *)
      sc_usage_error "unknown argument: $1"
      ;;
  esac
done

for toggle in "${analytics}" "${runtime}"; do
  [[ "${toggle}" == "on" || "${toggle}" == "off" ]] || sc_usage_error "toggle values must be on or off"
done
analytics_tf="false"
runtime_tf="false"
[[ "${emr_primary_type}" == "m5.xlarge" ]] \
  || sc_usage_error "--emr-primary-type must be m5.xlarge"
[[ "${neptune_instance_class}" == "db.t4g.medium" || "${neptune_instance_class}" == "db.r6g.large" ]] \
  || sc_usage_error "--neptune-instance-class must be db.t4g.medium or db.r6g.large"
# Terraform reads TF_VAR_emr_core_nodes itself, so a value set in the environment would change the plan
# while the record and PLAN-SUMMARY said "default": refuse it, whether or not the option is given.
[[ -z "${TF_VAR_emr_core_nodes+x}" ]] || sc_usage_error "TF_VAR_emr_core_nodes is set in the environment: unset it and use --emr-core-nodes 2|4"
if [[ "${emr_core_given}" == "yes" ]]; then
  [[ "${emr_core_nodes}" == "2" || "${emr_core_nodes}" == "4" ]] || sc_usage_error "--emr-core-nodes must be 2 or 4"
fi
if [[ "${analytics}" == "on" ]]; then analytics_tf="true"; fi
if [[ "${runtime}" == "on" ]]; then runtime_tf="true"; fi
if [[ -z "${name}" ]]; then
  name="course-analytics-${analytics}-runtime-${runtime}"
fi
[[ "${name}" =~ ^[A-Za-z0-9._-]+$ ]] || sc_usage_error "--name may contain only letters, digits, dot, underscore, hyphen"

sc_step "1/6 preflight" "checking profile, environment and tools"
[[ "${AWS_PROFILE:-}" == "${SC_RO_PROFILE}" ]] || sc_refuse "AWS_PROFILE must be ${SC_RO_PROFILE}"
[[ -n "${SCHOLARCHAIN_STATE_BUCKET:-}" ]] || sc_refuse "SCHOLARCHAIN_STATE_BUCKET is not set"
[[ -n "${TF_VAR_budget_email:-}" ]] || sc_refuse "TF_VAR_budget_email is not set"
sc_need_tool terraform sha256sum git
[[ -d "${env_dir}" ]] || sc_fail "missing ${env_dir}"

sc_step "2/6 source tree" "recording the commit and tree state"
git_sha="$(git -C "${repo_root}" rev-parse HEAD)"
image_tag="${git_sha:0:12}"
if [[ -n "$(git -C "${repo_root}" status --porcelain -- infra scripts)" ]]; then
  tree_state="dirty"
else
  tree_state="clean"
fi
tree_all="$(sc_tree_state "${repo_root}")"
printf 'commit=%s image_tag=%s tree(infra,scripts)=%s tree(all)=%s\n' "${git_sha}" "${image_tag}" "${tree_state}" "${tree_all}"
if [[ "${require_clean}" == "yes" && ( "${tree_state}" != "clean" || "${tree_all}" != "clean" ) ]]; then
  sc_refuse "the tree has uncommitted or untracked changes (infra,scripts=${tree_state}, all=${tree_all}) and --require-clean was given: deploy.sh would refuse this plan"
fi

# A .tfplan holds sensitive values and the account ID in clear: owner-only files and directory.
umask 077
sc_make_private_dir "${out_dir}"
plan_file="${out_dir}/${name}.tfplan"
text_file="${out_dir}/${name}.txt"
record_file="${out_dir}/${name}.record"
# Files left by an earlier run keep their old mode when they are overwritten: tighten them now.
for existing in "${plan_file}" "${text_file}" "${record_file}"; do
  if [[ -e "${existing}" ]]; then
    [[ -O "${existing}" ]] || sc_refuse "${existing} is owned by another user"
    chmod 600 "${existing}"
  fi
done

sc_step "3/6 init" "terraform init against the S3 backend (read-only profile)"
timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" init -input=false -reconfigure \
  -backend-config="bucket=${SCHOLARCHAIN_STATE_BUCKET}" 2> >(sc_mask_registry >&2) | sc_mask_registry

sc_step "4/6 validate" "terraform validate"
terraform -chdir="${env_dir}" validate

sc_step "5/6 plan" "analytics_enabled=${analytics_tf} runtime_enabled=${runtime_tf} image_tag=${image_tag} emr_primary_instance_type=${emr_primary_type} neptune_instance_class=${neptune_instance_class} emr_core_nodes=${emr_core_nodes} (-lock=false, full output follows, account number masked)"
core_var=()
if [[ "${emr_core_given}" == "yes" ]]; then core_var=(-var "emr_core_nodes=${emr_core_nodes}"); fi
plan_rc=0
# The raw text goes to NAME.txt (0600); the terminal copy is masked.
timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" plan -input=false -lock=false -no-color -detailed-exitcode \
  -var "analytics_enabled=${analytics_tf}" \
  -var "runtime_enabled=${runtime_tf}" \
  -var "image_tag=${image_tag}" \
  -var "master_instance_type=${emr_primary_type}" \
  -var "neptune_instance_class=${neptune_instance_class}" \
  ${core_var[@]+"${core_var[@]}"} \
  -out="${plan_file}" 2> >(sc_mask_registry >&2) | tee "${text_file}" | sc_mask_registry || plan_rc="${PIPESTATUS[0]}"
if [[ "${plan_rc}" != "0" && "${plan_rc}" != "2" ]]; then
  sc_fail "terraform plan failed with exit code ${plan_rc} (124 means the SCHOLARCHAIN_TF_TIMEOUT_SECONDS bound was hit)"
fi
chmod 600 "${plan_file}" "${text_file}"

sc_step "6/6 summary" "counts, replacements, IAM, cost, checksum"
checksum="$(sha256sum "${plan_file}" | cut -d' ' -f1)"

if grep -q '^Plan: ' "${text_file}"; then
  counts="$(grep '^Plan: ' "${text_file}" | tail -n 1)"
else
  counts="Plan: 0 to add, 0 to change, 0 to destroy."
fi

stateful_re='aws_s3_bucket\.|aws_s3vectors_|aws_dynamodb_table\.|aws_neptune_cluster\.|aws_secretsmanager_secret\.|aws_ecr_repository\.'
cost_re='aws_nat_gateway|aws_eip\.|aws_emr_cluster|aws_neptune_cluster_instance|aws_neptune_cluster\.|aws_ecs_service|aws_vpc_endpoint\.interface|aws_apigatewayv2_vpc_link|aws_cloudwatch_dashboard'

echo "PLAN-SUMMARY ${counts}"
echo "PLAN-SUMMARY replacements (must be explained; an ECS task definition replaced for a new image tag or environment is the normal path of a deploy):"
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

account_match="$(sc_account_matches_bootstrap)"
region="$(sed -n 's/^region *= *"\(.*\)"/\1/p' "${env_dir}/terraform.tfvars" | head -n 1)"
region="${region:-default}"
echo "PLAN-SUMMARY target Region: ${region}; caller account matches the bootstrap state bucket: ${account_match}"
echo "PLAN-SUMMARY EMR primary instance type: ${emr_primary_type} (used only when analytics is on); Neptune instance class: ${neptune_instance_class} (used only when runtime is on); emr_core_nodes=${emr_core_nodes} (2 or 4 = fixed size, no managed-scaling policy; default = 2 core with managed scaling 2..4; used only when analytics is on); tree(infra,scripts)=${tree_state} tree(all)=${tree_all} (a plan on a dirty tree is for review only: deploy.sh refuses it)"

{
  echo "name=${name}"
  echo "commit=${git_sha}"
  echo "image_tag=${image_tag}"
  echo "tree_infra_scripts=${tree_state}"
  echo "tree_all=${tree_all}"
  echo "analytics_enabled=${analytics_tf}"
  echo "runtime_enabled=${runtime_tf}"
  echo "emr_primary_instance_type=${emr_primary_type}"
  echo "neptune_instance_class=${neptune_instance_class}"
  echo "emr_core_nodes=${emr_core_nodes}"
  echo "region=${region}"
  echo "account_matches_bootstrap=${account_match}"
  echo "${counts}"
  echo "plan_file=${plan_file}"
  echo "plan_sha256=${checksum}"
  echo "created_utc=$(sc_utc_now)"
} > "${record_file}"
chmod 600 "${record_file}"

printf 'RESULT: PASS plan recorded in %s (terraform plan exit code %s: 0 no changes, 2 changes)\n' "${record_file}" "${plan_rc}"
