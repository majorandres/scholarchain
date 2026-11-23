#!/usr/bin/env bash
# deploy.sh: deploy the approved commit. HUMAN USE ONLY, with the admin profile, in a plain shell.
# It refuses inside an agent session and with the read-only profile. It never prompts.
#
# Usage:
#   scripts/deploy.sh --plan-record NAME.record --approved-sha256 HEX64 [--package-record FILE]
#                     [--out-dir DIR] [--smoke-health-only]
#   scripts/deploy.sh --plan-record NAME.record --approved-sha256 HEX64 --no-push [--out-dir DIR]
#
# The approval mechanism (decision U4, the spec's "documented human-approval mechanism"): the human
# reads the full plan printed by scripts/plan.sh, then types the plan file's sha256 as
# --approved-sha256. Nothing else authorises an AWS write here.
#
# Refuses (exit 2, before anything changes) when: the tree is dirty; the plan record's commit is not
# HEAD; the plan record says its tree was not clean (tree_infra_scripts or tree_all: plan with
# scripts/plan.sh --require-clean, in every mode including --no-push); the approved sha256 differs from the plan file's actual sha256 (or the record's); the plan
# file is newer than its record, or the record is older than SCHOLARCHAIN_MAX_PLAN_AGE_HOURS (default
# 12); the package record is missing, dirty, or for another tag, or the local image is not the
# packaged one; the caller's account does not match the bootstrap state bucket.
#
# Then, in order (deploy path (a): Terraform registers the task definition revisions, the signed plan
# names the image tag):
#   1 push the image, tagged by the commit, to each ECR repository (an existing tag is not pushed
#     again: tags are immutable) and record the digests;
#   2 `terraform apply` of the saved plan file, exactly that file, never a fresh apply;
#   3 wait for the ECS services to be stable within a bound;
#   4 record the image digests and the task definition revisions (before and after) in
#     deploy-record.json;
#   5 run scripts/smoke-test.sh --aws against the deployed API.
# Two-step deploy (--no-push): the first apply of a stack creates the ECR repositories, so the images
# cannot be pushed before it. Step one is a signed plan with --runtime off (no service exists yet):
# deploy.sh --no-push applies only that saved plan. Step two is a second signed plan with --runtime on:
# deploy.sh pushes the image, then applies it. --no-push is refused for a runtime-on plan.
#
# Required environment (names only; never printed):
#   AWS_PROFILE                       must be scholarchain (the human's admin profile)
#   SCHOLARCHAIN_STATE_BUCKET         name of the state bucket (output of infra/terraform/bootstrap)
#   SCHOLARCHAIN_RECORDS_DIR          default for --out-dir and the package record's directory
#                                     (default /tmp/scholarchain-records)
#   SCHOLARCHAIN_MAX_PLAN_AGE_HOURS   default 12
#   SCHOLARCHAIN_STABLE_TIMEOUT_SECONDS  bound of the service stability wait (default 900)
#   SCHOLARCHAIN_TF_TIMEOUT_SECONDS   bound of each terraform call that reaches AWS: init, output and
#                                     apply (default 7200)
#   Prerequisites: git, terraform, aws CLI v2, docker, jq, sha256sum, timeout, curl.
#
# Output: OUT_DIR/deploy-record.json (also written on a failure after the first write, with the
# failing step), and OUT_DIR/apply-PLANNAME.log (0600: the raw terraform apply output). The terminal
# copy of the apply output has the account number masked as <account-id> (decision U2).
# Markers: STEP, DEPLOY-RECORD, RESULT.
# Exit codes: 0 PASS; 1 a step failed before any write; 2 REFUSED; 3 bad usage;
#             4 FAILED after a write began (an image was pushed, the apply ran, or the wait failed:
#             the state may have changed; read the record and the output);
#             5 deployed and stable, but the smoke test failed.
# Rollback: scripts/rollback.sh --deploy-record OUT_DIR/deploy-record.json points each ECS service back
#           at the task definition revision this record shows as "before". It never runs Terraform.
#           Afterwards, plan again with the earlier commit (so the image tag in the plan is the
#           earlier tag) to bring Terraform back in line with the services.

set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/lib/common.sh
source "${script_dir}/lib/common.sh"
repo_root="$(sc_repo_root "${BASH_SOURCE[0]}")"
env_dir="${repo_root}/infra/terraform/envs/course"
readonly EXIT_WRITE_FAILED=4
readonly EXIT_SMOKE_FAILED=5
readonly IMAGE_REPO="scholarchain/services"

plan_record=""
approved_sha=""
package_record=""
out_dir="${SCHOLARCHAIN_RECORDS_DIR:-/tmp/scholarchain-records}"
no_push="no"
smoke_health_only="no"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --plan-record)
      [[ $# -ge 2 ]] || sc_usage_error "--plan-record needs a value"
      plan_record="$2"
      shift 2
      ;;
    --approved-sha256)
      [[ $# -ge 2 ]] || sc_usage_error "--approved-sha256 needs a value"
      approved_sha="$2"
      shift 2
      ;;
    --package-record)
      [[ $# -ge 2 ]] || sc_usage_error "--package-record needs a value"
      package_record="$2"
      shift 2
      ;;
    --out-dir)
      [[ $# -ge 2 ]] || sc_usage_error "--out-dir needs a value"
      out_dir="$2"
      shift 2
      ;;
    --no-push)
      no_push="yes"
      shift
      ;;
    --smoke-health-only)
      smoke_health_only="yes"
      shift
      ;;
    -h | --help)
      sc_usage "${BASH_SOURCE[0]}"
      exit 0
      ;;
    *) sc_usage_error "unknown argument: $1" ;;
  esac
done
[[ -n "${plan_record}" ]] || sc_usage_error "--plan-record is required"
[[ -n "${approved_sha}" ]] || sc_usage_error "--approved-sha256 is required"
[[ -n "${package_record}" ]] || package_record="${out_dir}/package-record.json"

# ---- state for the record ----------------------------------------------------------------------
phase="preflight"
writes_started="no"
record_written="no"
started_utc="$(sc_utc_now)"
commit=""
tag=""
plan_name=""
plan_sha=""
images_json="[]"
before_json="[]"
after_json="[]"
smoke_result="NOT-RUN"
api_url=""
cluster_name=""

write_record() {
  # write_record RESULT
  sc_make_private_dir "${out_dir}"
  jq -n --arg result "$1" --arg phase "${phase}" --arg commit "${commit}" --arg tag "${tag}" \
    --arg plan "${plan_name}" --arg sha "${plan_sha}" --arg started "${started_utc}" --arg ended "$(sc_utc_now)" \
    --argjson images "${images_json}" --argjson before "${before_json}" --argjson after "${after_json}" \
    --arg smoke "${smoke_result}" --arg url "${api_url}" --arg cluster "${cluster_name}" \
    '{schema: "deploy-record@1", result: $result, lastStep: $phase, commit: $commit, imageTag: $tag,
      planName: $plan, approvedPlanSha256: $sha, startedUtc: $started, endedUtc: $ended,
      images: $images, cluster: $cluster, services: {before: $before, after: $after},
      apiUrl: $url, smoke: $smoke}' > "${out_dir}/deploy-record.json"
  chmod 644 "${out_dir}/deploy-record.json"
  record_written="yes"
  echo "DEPLOY-RECORD ${out_dir}/deploy-record.json result=$1 lastStep=${phase}"
}

on_exit() {
  local rc=$?
  if [[ "${rc}" -ne 0 && "${writes_started}" == "yes" && "${record_written}" == "no" ]]; then
    write_record "FAIL" || true
  fi
  exit "${rc}"
}
trap on_exit EXIT

# ---- preflight ---------------------------------------------------------------------------------
sc_step "1/8 preflight" "agent session, profile, tools, environment"
sc_require_human_write
[[ -n "${SCHOLARCHAIN_STATE_BUCKET:-}" ]] || sc_refuse "SCHOLARCHAIN_STATE_BUCKET is not set"
sc_need_tool git terraform aws docker jq sha256sum timeout curl
[[ "${approved_sha}" =~ ^[0-9a-f]{64}$ ]] || sc_refuse "--approved-sha256 must be 64 lower-case hex digits"
[[ -f "${plan_record}" ]] || sc_refuse "plan record not found: ${plan_record}"

sc_step "2/8 source tree" "a clean tree, and the record's commit is HEAD"
[[ "$(sc_tree_state "${repo_root}")" == "clean" ]] || sc_refuse "the tree is dirty (tracked changes or untracked files): commit or clean it"
commit="$(git -C "${repo_root}" rev-parse HEAD)"
tag="${commit:0:12}"
rec_commit="$(sc_record_value "${plan_record}" commit)"
[[ "${rec_commit}" == "${commit}" ]] || sc_refuse "the plan record is for another commit than HEAD: plan again at HEAD"
rec_tag="$(sc_record_value "${plan_record}" image_tag)"
[[ "${rec_tag}" == "${tag}" ]] || sc_refuse "the plan names image tag ${rec_tag:-none}, not ${tag}"
# A plan made on a dirty tree was built from code that no commit holds: it can never be deployed, even
# when the tree is clean now (review finding 1). A record without these fields is refused as well.
rec_tree_infra="$(sc_record_value "${plan_record}" tree_infra_scripts)"
rec_tree_all="$(sc_record_value "${plan_record}" tree_all)"
[[ "${rec_tree_infra}" == "clean" && "${rec_tree_all}" == "clean" ]] \
  || sc_refuse "the plan record was made on a tree that was not clean (tree_infra_scripts=${rec_tree_infra:-missing}, tree_all=${rec_tree_all:-missing}): commit, then plan again with scripts/plan.sh --require-clean"

sc_step "3/8 approval" "the approved sha256 must equal the plan file's"
plan_name="$(sc_record_value "${plan_record}" name)"
plan_file="$(sc_record_value "${plan_record}" plan_file)"
rec_sha="$(sc_record_value "${plan_record}" plan_sha256)"
runtime_on="$(sc_record_value "${plan_record}" runtime_enabled)"
region="$(sc_record_value "${plan_record}" region)"
[[ -f "${plan_file}" ]] || sc_refuse "the plan file named in the record does not exist"
actual_sha="$(sc_sha256 "${plan_file}")"
[[ "${actual_sha}" == "${rec_sha}" ]] || sc_refuse "the plan file's sha256 differs from the one in its record: the file was replaced after planning"
[[ "${approved_sha}" == "${actual_sha}" ]] || sc_refuse "the approved sha256 differs from the plan file's actual sha256"
plan_sha="${actual_sha}"
plan_mtime="$(stat -c %Y "${plan_file}")"
rec_mtime="$(stat -c %Y "${plan_record}")"
[[ "${plan_mtime}" -le $((rec_mtime + 2)) ]] || sc_refuse "the plan file is newer than its record: it was written after the record"
max_age_s=$((${SCHOLARCHAIN_MAX_PLAN_AGE_HOURS:-12} * 3600))
[[ $(($(date +%s) - rec_mtime)) -le "${max_age_s}" ]] || sc_refuse "the plan record is older than SCHOLARCHAIN_MAX_PLAN_AGE_HOURS: plan again"
printf 'plan=%s sha256=%s runtime_enabled=%s\n' "${plan_name}" "${plan_sha}" "${runtime_on}"
if [[ "${no_push}" == "yes" && "${runtime_on}" == "true" ]]; then
  sc_refuse "--no-push is only for a runtime-off plan (step one of the two-step deploy): a runtime-on plan needs its image pushed first"
fi

sc_step "4/8 package" "the package record and the local image"
if [[ "${no_push}" == "no" ]]; then
  [[ -f "${package_record}" ]] || sc_refuse "package record not found: ${package_record} (run scripts/package.sh)"
  [[ "$(jq -r '.tree' "${package_record}")" == "clean" ]] || sc_refuse "the package record is labelled dirty"
  [[ "$(jq -r '.tag' "${package_record}")" == "${tag}" ]] || sc_refuse "the package record is for another tag than ${tag}"
  [[ "$(jq -r '.commit' "${package_record}")" == "${commit}" ]] || sc_refuse "the package record is for another commit"
  want_id="$(jq -r '.image.localImageId' "${package_record}")"
  have_id="$(docker image inspect --format '{{.Id}}' "${IMAGE_REPO}:${tag}" 2> /dev/null || true)"
  [[ -n "${have_id}" && "${have_id}" == "${want_id}" ]] || sc_refuse "the local image ${IMAGE_REPO}:${tag} is missing or is not the packaged one"
else
  echo "skipped: --no-push"
fi

sc_step "5/8 account" "the caller must be in the bootstrap account"
account_match="$(sc_account_matches_bootstrap)"
echo "matches the bootstrap state bucket: ${account_match}"
[[ "${account_match}" == "yes" ]] || sc_refuse "the caller's account does not match the bootstrap state bucket"

init_out="$(timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" init -input=false -reconfigure -backend-config="bucket=${SCHOLARCHAIN_STATE_BUCKET}" 2>&1)" || {
  printf '%s\n' "${init_out}" | sc_mask_registry >&2
  sc_fail "terraform init failed"
}

# tf_output NAME: the JSON of one Terraform output (bounded; nothing is printed here).
tf_output() { timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" output -json "$1" 2> /dev/null; }

# services_state: JSON array of {key, name, revision, desired, running, rollout} for the services
# in the Terraform outputs (null cluster or no service gives []).
services_state() {
  local cluster names_json names
  cluster="$(tf_output ecs_cluster_name | jq -r '. // empty')" || cluster=""
  names_json="$(tf_output ecs_service_names | jq -c '. // {}')" || names_json="{}"
  names="$(jq -r 'to_entries[] | .value' <<< "${names_json}")"
  if [[ -z "${cluster}" || -z "${names}" ]]; then
    echo "[]"
    return 0
  fi
  # shellcheck disable=SC2086 # the service names are plain words
  sc_aws_read ecs describe-services --cluster "${cluster}" --services ${names} --output json \
    | jq -c --argjson m "${names_json}" '[.services[] | . as $s
        | {key: ($m | to_entries | map(select(.value == $s.serviceName)) | .[0].key // $s.serviceName),
           name: $s.serviceName,
           revision: ($s.taskDefinition | split("/") | last),
           desired: $s.desiredCount, running: $s.runningCount,
           rollout: ((($s.deployments // []) | map(select(.status == "PRIMARY")) | .[0].rolloutState) // "NONE")}]'
}

sc_step "6/8 before" "service revisions currently running (for rollback)"
before_json="$(services_state)" || before_json="[]"
jq -r '.[] | "service \(.key) revision=\(.revision) desired=\(.desired) running=\(.running)"' <<< "${before_json}"
[[ "$(jq 'length' <<< "${before_json}")" -gt 0 ]] || echo "no ECS service exists yet (nothing to roll back to)"

# ---- push images (first AWS write) ----------------------------------------------------------------
sc_step "7/8 push-and-apply" "push images, then apply the saved plan"
if [[ "${no_push}" == "no" ]]; then
  phase="push"
  urls_json="$(tf_output ecr_repository_urls | jq -c '. // {}')" || urls_json="{}"
  [[ "$(jq 'length' <<< "${urls_json}")" -gt 0 ]] \
    || sc_refuse "no ECR repository exists yet: do the two-step deploy (a runtime-off plan with --no-push first)"
  first_url="$(jq -r 'to_entries[0].value' <<< "${urls_json}")"
  registry_host="${first_url%%/*}"
  writes_started="yes"
  echo "ECR login (the registry host is not printed)"
  { timeout 60 aws ecr get-login-password --region "${region}" | docker login --username AWS --password-stdin "${registry_host}" > /dev/null 2>&1; } \
    || sc_fail "ECR login failed" "${EXIT_WRITE_FAILED}"
  while IFS=$'\t' read -r key url; do
    repo_name="${url#*/}"
    ref="${url}:${tag}"
    digest="$(timeout 60 aws ecr describe-images --region "${region}" --repository-name "${repo_name}" --image-ids "imageTag=${tag}" \
      --query 'imageDetails[0].imageDigest' --output text 2> /dev/null || true)"
    if [[ -n "${digest}" && "${digest}" != "None" ]]; then
      echo "repository ${key}: tag ${tag} already present (tags are immutable); not pushed again"
      pushed="no"
    else
      docker tag "${IMAGE_REPO}:${tag}" "${ref}"
      echo "repository ${key}: pushing tag ${tag}"
      push_rc=0
      timeout 1800 docker push "${ref}" 2>&1 | sc_mask_registry || push_rc="${PIPESTATUS[0]}"
      [[ "${push_rc}" -eq 0 ]] || sc_fail "docker push failed for repository ${key}" "${EXIT_WRITE_FAILED}"
      digest="$(timeout 60 aws ecr describe-images --region "${region}" --repository-name "${repo_name}" --image-ids "imageTag=${tag}" \
        --query 'imageDetails[0].imageDigest' --output text)" || sc_fail "could not read the pushed digest for ${key}" "${EXIT_WRITE_FAILED}"
      pushed="yes"
    fi
    echo "image ${key} tag=${tag} digest=${digest}"
    images_json="$(jq -c --arg k "${key}" --arg t "${tag}" --arg d "${digest}" --arg p "${pushed}" '. + [{repository: $k, tag: $t, digest: $d, pushedByThisRun: ($p == "yes")}]' <<< "${images_json}")"
  done < <(jq -r 'to_entries[] | "\(.key)\t\(.value)"' <<< "${urls_json}")
else
  echo "images: skipped (--no-push)"
fi

phase="apply"
writes_started="yes"
echo "terraform apply of the saved plan ${plan_name} (sha256 ${plan_sha}; terminal copy has the account number masked)"
# Re-hash right before the apply: the pushes above can take a long time (review finding 18).
[[ "$(sc_sha256 "${plan_file}")" == "${plan_sha}" ]] \
  || sc_fail "the plan file changed after it was approved (its sha256 no longer matches): nothing was applied" "${EXIT_WRITE_FAILED}"
sc_make_private_dir "${out_dir}"
apply_log="${out_dir}/apply-${plan_name}.log"
: > "${apply_log}"
chmod 600 "${apply_log}"
apply_rc=0
timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" apply -input=false -no-color "${plan_file}" 2>&1 \
  | tee "${apply_log}" | sc_mask_registry || apply_rc="${PIPESTATUS[0]}"
[[ "${apply_rc}" -eq 0 ]] \
  || sc_fail "terraform apply of the saved plan failed (exit ${apply_rc}; 124 means the SCHOLARCHAIN_TF_TIMEOUT_SECONDS bound was hit): the state may have changed. Raw output: ${apply_log}" "${EXIT_WRITE_FAILED}"

# ---- wait, record, smoke -------------------------------------------------------------------------
sc_step "8/8 stable-record-smoke" "wait for the services, record revisions, smoke test"
phase="wait"
after_json="$(services_state)" || after_json="[]"
cluster_name="$(tf_output ecs_cluster_name | jq -r '. // empty')" || cluster_name=""
if [[ "$(jq 'length' <<< "${after_json}")" -gt 0 ]]; then
  names="$(jq -r '.[].name' <<< "${after_json}" | tr '\n' ' ')"
  # shellcheck disable=SC2086 # the service names are plain words
  timeout "${SCHOLARCHAIN_STABLE_TIMEOUT_SECONDS:-900}" aws --cli-read-timeout 60 --cli-connect-timeout 10 ecs wait services-stable \
    --cluster "${cluster_name}" --services ${names} \
    || sc_fail "the ECS services did not become stable in time (the circuit breaker may have rolled back): read the service events" "${EXIT_WRITE_FAILED}"
  after_json="$(services_state)"
  jq -r '.[] | "service \(.key) revision=\(.revision) desired=\(.desired) running=\(.running) rollout=\(.rollout)"' <<< "${after_json}"
else
  echo "no ECS service in the state: nothing to wait for"
fi

api_url="$(tf_output api_endpoint | jq -r '. // empty')" || api_url=""

phase="smoke"
if [[ -n "${api_url}" ]]; then
  smoke_args=(--aws "${api_url}" --out-dir "${out_dir}")
  [[ "${smoke_health_only}" == "no" ]] || smoke_args+=(--health-only)
  smoke_rc=0
  bash "${script_dir}/smoke-test.sh" "${smoke_args[@]}" || smoke_rc=$?
  if [[ "${smoke_rc}" -eq 0 ]]; then
    if [[ "${smoke_health_only}" == "yes" ]]; then smoke_result="PASS-HEALTH-ONLY"; else smoke_result="PASS"; fi
  else
    smoke_result="FAIL"
  fi
else
  smoke_result="NOT-APPLICABLE"
  echo "no API endpoint in the state (runtime is off): smoke test not applicable"
fi

phase="done"
if [[ "${smoke_result}" == "FAIL" ]]; then
  write_record "DEPLOYED-SMOKE-FAILED"
  sc_fail "deployed and stable, but the smoke test failed (see above). To go back: scripts/rollback.sh --deploy-record ${out_dir}/deploy-record.json" "${EXIT_SMOKE_FAILED}"
fi
write_record "PASS"
sc_pass "deployed ${tag} with the approved plan ${plan_name}"
