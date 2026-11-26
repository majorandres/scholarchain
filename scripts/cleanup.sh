#!/usr/bin/env bash
# cleanup.sh: explicit teardown of the course environment. HUMAN USE ONLY, with the admin profile,
# from a plain shell. It never prompts. It lists what it will delete and what it keeps before it
# changes anything, and it refuses to destroy unless --yes-destroy-course is on the command line.
#
# Usage:
#   scripts/cleanup.sh --list-only [--delete-evidence-buckets] [--out-dir DIR]
#   scripts/cleanup.sh --yes-destroy-course [--out-dir DIR]
#   scripts/cleanup.sh --yes-destroy-course --delete-evidence-buckets \
#       --archive-location TEXT --archive-manifest FILE [--out-dir DIR]
#
# Required environment (names only; values are never printed except the bucket names the listing shows):
#   SCHOLARCHAIN_STATE_BUCKET   name of the state bucket (output of infra/terraform/bootstrap)
#   TF_VAR_budget_email         the configuration needs it, even to destroy
#   AWS_PROFILE                 --list-only: scholarchain-ro.  --yes-destroy-course: the admin
#                               profile (the human's own; this script refuses any other value)
#
# Default cleanup (--yes-destroy-course alone) DELETES every hourly and costly resource and the
# regenerable buckets (raw, curated, graph, rag, artifacts, with their contents), and KEEPS the
# evidence buckets: the reports and logs buckets, and the state bucket. The kept buckets still
# expire objects by their lifecycle rules (logs: objects after 30 days; reports: noncurrent versions
# after 30 days), so copy the evidence you need first with scripts/archive-evidence.sh.
#
# Greppable markers and exit codes (decision U2): STEP, INVENTORY, DELETE, KEEP, RETAINED, PRECHECK,
# RESULT: PASS|FAIL|REFUSED. Exit 0 PASS; 1 FAIL (a step failed); 2 REFUSED (no mode, wrong profile,
# inside an agent session, an archive check or a plan check refused, nothing was changed).
# Rollback: none. A destroy is final; the evidence buckets and the state bucket are kept.
#
# How the evidence is kept without a Terraform state command: the root configuration creates the
# reports and logs buckets in their own module instance, module.data_lake_evidence. Every Terraform
# step of this script is targeted at the resource addresses in the course state minus that module
# (the addresses come from the read-only `terraform state list`), so the evidence module is never in a
# plan. Its buckets also lack force_destroy unless the archive-gated flag is given, so even an
# untargeted destroy would fail on them (BucketNotEmpty) instead of deleting objects. The kept
# buckets stay in the course state. A later `terraform apply` of envs/course recreates everything
# else and finds the evidence buckets already there (no change, the CloudTrail trail is recreated and
# writes into the same logs bucket). No `terraform state rm`, `mv` or `import` is used anywhere.
#
# Deleting the evidence buckets too (--delete-evidence-buckets) is separate and explicit. It
# refuses unless BOTH are given and pass:
#   --archive-location TEXT   where the evidence was archived (an instructor-approved place; free
#                             text, recorded in the output, not contacted by this script)
#   --archive-manifest FILE   a checksum listing of the archive, in `sha256sum` format
#                             (64 hex digits, two spaces, relative path). The script checks that the
#                             file is non-empty, every line has that format, no path is absolute or
#                             contains "..", at least one path is under reports/ and one under logs/,
#                             and that `sha256sum --check` passes for every line, run from the
#                             manifest's own directory. So the archived copy must still exist there.
# The human produces the manifest after the default cleanup has run (the CloudTrail trail is then
# gone and logs no longer grow):
#   mkdir -p ARCHIVE/reports ARCHIVE/logs
#   aws s3 sync s3://REPORTS_BUCKET ARCHIVE/reports      (bucket names: terraform output bucket_names)
#   aws s3 sync s3://LOGS_BUCKET ARCHIVE/logs
#   (cd ARCHIVE && find reports logs -type f -print0 | sort -z | xargs -0 sha256sum > manifest.sha256)
# sync copies current object versions only. The script cannot check that the archive is complete or
# that the location is the approved one: those stay the human's responsibility.
#
# Order of work (cleanup mode): preflight (flags, archive check), init, inventory, listing of what is
# deleted and what is kept, the pre-destroy change plan, destroy plan, destroy.
#  - Any change before the destroy (cleanup_mode on, deletion protection off) is a saved plan that is
#    printed in full. The script refuses a plan that adds, destroys or replaces anything (only
#    in-place updates are allowed), then applies that exact saved plan file. No unlisted apply runs.
#  - The destroy is a saved destroy plan, printed in full, that is applied as that file. The script
#    refuses it if it would destroy anything in the evidence module (default mode).
#
# Greppable markers: lines starting with STEP, INVENTORY, DELETE, KEEP, RETAINED, PRECHECK, RESULT.
#
# Neptune class (K31): when module.neptune is in the state, the script reads the writer's current
# instance_class with a read-only `terraform state show` (db.t4g.medium or db.r6g.large, else REFUSED;
# serverless is skipped) and passes -var neptune_instance_class=<it>, so the change plan never resizes
# the writer back to the default class before the destroy.
#
# EMR size (decision D3): when module.emr is in the state, the script reads the cluster's core count and
# the managed-scaling policy limits with read-only `terraform state show`. 2 core with policy 2..4 is the
# default and is not passed; N core with policy N..N (N = 2 or 4) is passed as -var emr_core_nodes=N, so
# the change plan never resizes or unpins the cluster before the destroy. Any other state is REFUSED.
# This serves a live cluster only: if it already auto-terminated, cleanup still refuses at the change
# plan (the cluster "will be created"); plan and deploy analytics off first.
#
# The terminal copy of every plan and apply output, and of the bucket names, has the account number
# masked as <account-id>. The raw plan text is kept in the 0600 files of --out-dir.
# SCHOLARCHAIN_TF_TIMEOUT_SECONDS (default 7200) bounds each Terraform call that reaches AWS.

set -euo pipefail

readonly READ_ONLY_PROFILE="scholarchain-ro"
readonly ADMIN_PROFILE="scholarchain"
readonly EVIDENCE_MODULE="module.data_lake_evidence"

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd "${script_dir}/.." && pwd)"
env_dir="${repo_root}/infra/terraform/envs/course"
# shellcheck source=scripts/lib/common.sh
source "${script_dir}/lib/common.sh"
# From common.sh: sc_mask_registry hides the 12-digit account number and ECR registry hosts in every
# terminal copy of Terraform output (decision U2); the raw text stays only in the 0600 files of out_dir.
# SC_TF_TIMEOUT (SCHOLARCHAIN_TF_TIMEOUT_SECONDS, default 7200) bounds each Terraform call.

mode=""
delete_evidence="no"
archive_checked="no"
archive_location=""
archive_manifest=""
out_dir="/tmp/scholarchain-cleanup"

step() { printf 'STEP %s: %s\n' "$1" "$2"; }
fail() {
  printf 'RESULT: FAIL %s\n' "$1" >&2
  exit 1
}
refuse() {
  printf 'RESULT: REFUSED %s\n' "$1" >&2
  exit 2
}

usage() {
  sed -n '2,/^$/p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --list-only)
      mode="list"
      shift
      ;;
    --yes-destroy-course)
      mode="destroy"
      shift
      ;;
    --delete-evidence-buckets)
      delete_evidence="yes"
      shift
      ;;
    --archive-location)
      [[ $# -ge 2 ]] || fail "--archive-location needs a value"
      archive_location="$2"
      shift 2
      ;;
    --archive-manifest)
      [[ $# -ge 2 ]] || fail "--archive-manifest needs a value"
      archive_manifest="$2"
      shift 2
      ;;
    --out-dir)
      [[ $# -ge 2 ]] || fail "--out-dir needs a value"
      out_dir="$2"
      shift 2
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

if [[ -z "${mode}" ]]; then
  usage >&2
  refuse "no mode given: pass --list-only or --yes-destroy-course"
fi

if [[ "${delete_evidence}" == "no" && ( -n "${archive_location}" || -n "${archive_manifest}" ) ]]; then
  fail "--archive-location and --archive-manifest only make sense with --delete-evidence-buckets"
fi

# check_archive: the gate in front of deleting the evidence buckets.
check_archive() {
  [[ -n "${archive_location//[[:space:]]/}" ]] || refuse "--delete-evidence-buckets needs --archive-location (where the evidence was archived)"
  [[ -n "${archive_manifest}" ]] || refuse "--delete-evidence-buckets needs --archive-manifest (a sha256sum listing of the archive)"
  [[ -f "${archive_manifest}" ]] || refuse "archive manifest is not a file: ${archive_manifest}"
  [[ -s "${archive_manifest}" ]] || refuse "archive manifest is empty: ${archive_manifest}"
  command -v sha256sum > /dev/null || fail "sha256sum not found"

  # sha256sum output: 64 hex digits, a space, then a space (text mode) or * (binary mode), then the path.
  local line_re='^[0-9a-f]{64} [ *][^[:space:]].*$'
  local line path lines=0 reports=0 logs=0
  while IFS= read -r line || [[ -n "${line}" ]]; do
    [[ -n "${line//[[:space:]]/}" ]] || continue
    [[ "${line}" =~ ${line_re} ]] || refuse "archive manifest has a line that is not in sha256sum format"
    path="${line:66}"
    [[ "${path}" != /* && "${path}" != *..* ]] || refuse "archive manifest has an absolute path or a path with '..'"
    path="${path#./}"
    lines=$((lines + 1))
    case "${path}" in
      reports/*) reports=$((reports + 1)) ;;
      logs/*) logs=$((logs + 1)) ;;
      *) ;;
    esac
  done < "${archive_manifest}"
  [[ "${lines}" -gt 0 ]] || refuse "archive manifest has no checksum lines"
  [[ "${reports}" -gt 0 ]] || refuse "archive manifest lists nothing under reports/"
  [[ "${logs}" -gt 0 ]] || refuse "archive manifest lists nothing under logs/"

  local manifest_dir manifest_name
  manifest_dir="$(cd "$(dirname "${archive_manifest}")" && pwd)"
  manifest_name="$(basename "${archive_manifest}")"
  (cd "${manifest_dir}" && sha256sum --check --quiet -- "${manifest_name}") || refuse "sha256sum --check failed: the archived files are missing or differ from the manifest"
  printf 'PRECHECK archive OK: location=%s manifest=%s lines=%s (reports=%s logs=%s), sha256sum --check passed\n' \
    "${archive_location}" "${archive_manifest}" "${lines}" "${reports}" "${logs}"
}

step "1/9 preflight" "mode=${mode} delete_evidence_buckets=${delete_evidence}"
command -v terraform > /dev/null || fail "terraform not found"
[[ -n "${SCHOLARCHAIN_STATE_BUCKET:-}" ]] || fail "SCHOLARCHAIN_STATE_BUCKET is not set"
[[ -n "${TF_VAR_budget_email:-}" ]] || fail "TF_VAR_budget_email is not set"
# Terraform would read it behind the script's back and the carried EMR size would be overridden.
[[ -z "${TF_VAR_emr_core_nodes+x}" ]] || refuse "TF_VAR_emr_core_nodes is set in the environment: unset it; cleanup carries the EMR size from the state itself"
[[ -d "${env_dir}" ]] || fail "missing ${env_dir}"

if [[ "${mode}" == "destroy" ]]; then
  # An agent session sets CLAUDECODE. Cleanup is a human act.
  [[ -z "${CLAUDECODE:-}" ]] || refuse "cleanup must be run by the human in a plain shell, not inside an agent session"
  [[ "${AWS_PROFILE:-}" == "${ADMIN_PROFILE}" ]] || refuse "destroy needs AWS_PROFILE=${ADMIN_PROFILE} (the human's admin profile)"
  if [[ "${delete_evidence}" == "yes" ]]; then
    check_archive
    archive_checked="yes"
  fi
else
  [[ "${AWS_PROFILE:-}" == "${READ_ONLY_PROFILE}" || "${AWS_PROFILE:-}" == "${ADMIN_PROFILE}" ]] || fail "AWS_PROFILE must be ${READ_ONLY_PROFILE} or ${ADMIN_PROFILE}"
  if [[ "${delete_evidence}" == "yes" && -n "${archive_manifest}${archive_location}" ]]; then
    check_archive
    archive_checked="yes"
  fi
fi

lock_arg=()
if [[ "${mode}" == "list" ]]; then
  lock_arg=(-lock=false)
fi

umask 077
mkdir -p "${out_dir}"
before_file="${out_dir}/inventory-before.txt"
after_file="${out_dir}/inventory-after.txt"
delete_file="${out_dir}/will-delete.txt"
keep_file="${out_dir}/will-keep.txt"
change_plan_file="${out_dir}/pre-destroy-change.tfplan"
change_text_file="${out_dir}/pre-destroy-change.txt"
destroy_plan_file="${out_dir}/destroy.tfplan"
destroy_text_file="${out_dir}/destroy-plan.txt"

step "2/9 init" "terraform init against the S3 backend"
timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" init -input=false -reconfigure \
  -backend-config="bucket=${SCHOLARCHAIN_STATE_BUCKET}" 2> >(sc_mask_registry >&2) | sc_mask_registry

step "3/9 inventory-before" "every resource in the course state"
timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" state list > "${before_file}"
cat "${before_file}"
printf 'INVENTORY before: %s entries, saved to %s\n' "$(wc -l < "${before_file}")" "${before_file}"
[[ -s "${before_file}" ]] || fail "the course state is empty: nothing to clean up"

step "4/9 listing" "what will be deleted and what is kept (nothing has been changed yet)"
# Managed resources only: data sources are read, never destroyed.
{ grep -v -E '(^|\.)data\.' "${before_file}" || true; } > "${out_dir}/managed.txt"
if [[ "${delete_evidence}" == "yes" ]]; then
  cp "${out_dir}/managed.txt" "${delete_file}"
  : > "${keep_file}"
else
  { grep -v -F "${EVIDENCE_MODULE}." "${out_dir}/managed.txt" || true; } > "${delete_file}"
  { grep -F "${EVIDENCE_MODULE}." "${out_dir}/managed.txt" || true; } > "${keep_file}"
fi
[[ -s "${delete_file}" ]] || fail "nothing to delete in the course state"

while IFS= read -r addr; do
  printf 'DELETE %s\n' "${addr}"
done < "${delete_file}"
while IFS= read -r addr; do
  printf 'KEEP %s\n' "${addr}"
done < "${keep_file}"
printf 'DELETE total: %s resources (listing saved to %s)\n' "$(wc -l < "${delete_file}")" "${delete_file}"
printf 'KEEP total: %s resources (listing saved to %s)\n' "$(wc -l < "${keep_file}")" "${keep_file}"
echo "RETAINED: the state bucket (infra/terraform/bootstrap) is not part of this state and is always kept"
if [[ "${delete_evidence}" == "yes" ]]; then
  if [[ "${archive_checked}" == "yes" ]]; then
    echo "DELETE evidence buckets (reports and logs) with all their objects and versions: archive checked above"
  else
    echo "DELETE evidence buckets (reports and logs) with all their objects and versions: NO archive check ran (list mode without --archive-location and --archive-manifest); a real run would REFUSE unless both are given and pass"
  fi
else
  echo "KEEP evidence buckets (reports and logs): the buckets stay, and so do their objects, except what the lifecycle rules expire (logs bucket: objects after 30 days; reports bucket: noncurrent versions after 30 days; both are module defaults). Copy the evidence you need into docs/agent-runs with scripts/archive-evidence.sh before then"
fi
echo "Bucket names (from the state outputs, account number masked):"
{ timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" output -json bucket_names | sc_mask_registry; } || echo "  (outputs not available)"

# Toggle values currently in the state, so the change plan never adds or removes hourly resources.
analytics_tf="false"
runtime_tf="false"
if grep -q '^module\.emr\[' "${before_file}"; then analytics_tf="true"; fi
if grep -q -E '^module\.(neptune|runtime_compute)\[' "${before_file}"; then runtime_tf="true"; fi

evidence_tf="false"
if [[ "${delete_evidence}" == "yes" ]]; then evidence_tf="true"; fi

# Every plan is targeted at the resources the listing shows, so config that was never applied is
# not planned (and cannot be added), and the evidence module is never in a default-mode plan.
targets=()
while IFS= read -r addr; do
  targets+=("-target=${addr}")
done < "${delete_file}"

tf_vars=(
  -var "cleanup_mode=true"
  -var "cleanup_delete_evidence_buckets=${evidence_tf}"
  -var "deletion_protection=false"
  -var "analytics_enabled=${analytics_tf}"
  -var "runtime_enabled=${runtime_tf}"
)

# The Neptune writer's instance class currently in the state (decision K31 load windows apply
# db.r6g.large). Without it the change plan would resize the writer back to the default class
# before the destroy: a useless reboot. Read-only `terraform state show`; refuse on an unknown class.
neptune_writer="$(grep -E '^module\.neptune\[[0-9]+\]\.aws_neptune_cluster_instance\.writer$' "${before_file}" || true)"
if [[ -n "${neptune_writer}" ]]; then
  neptune_class="$(timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" state show -no-color "${neptune_writer}" \
    | sed -n 's/^ *instance_class *= *"\([^"]*\)".*$/\1/p' | head -n 1)"
  case "${neptune_class}" in
    db.t4g.medium | db.r6g.large)
      tf_vars+=(-var "neptune_instance_class=${neptune_class}")
      printf 'PRECHECK neptune writer class in state: %s (carried into the plans)\n' "${neptune_class}"
      ;;
    db.serverless)
      printf 'PRECHECK neptune writer is serverless: neptune_instance_class does not apply\n'
      ;;
    *)
      refuse "neptune writer instance class in state is '${neptune_class}', not db.t4g.medium or db.r6g.large; nothing was changed"
      ;;
  esac
fi

# The EMR core count and scaling policy currently in the state (decision D3, experiment B: a fixed
# cluster of 2 or 4 core nodes with the policy pinned min = max). Without it the change plan would
# resize the cluster or unpin the policy before the destroy. This carry serves a LIVE cluster. After
# the cluster has auto-terminated (30 idle minutes) while module.emr is still in the state, the
# refreshed change plan shows the cluster "will be created", and cleanup still REFUSES at step 5
# (as in the Phase 14 plans 7 to 9): the human first plans and deploys analytics off, which removes
# module.emr from the state, and then runs cleanup. Read-only `terraform state show`; refuse on any combination the plans cannot
# reproduce. 2 core with policy 2..4 is the default (nothing is passed); N core with policy N..N
# passes -var emr_core_nodes=N.
emr_cluster="$(grep -E '^module\.emr\[[0-9]+\]\.aws_emr_cluster\.this$' "${before_file}" || true)"
emr_policy="$(grep -E '^module\.emr\[[0-9]+\]\.aws_emr_managed_scaling_policy\.this$' "${before_file}" || true)"
if [[ -n "${emr_cluster}" ]]; then
  emr_core="$(timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" state show -no-color "${emr_cluster}" \
    | sed -n '/^ *core_instance_group {/,/^ *}/ s/^ *instance_count *= *\([0-9][0-9]*\).*$/\1/p' | head -n 1)"
  emr_pmin=""
  emr_pmax=""
  if [[ -n "${emr_policy}" ]]; then
    emr_policy_text="$(timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" state show -no-color "${emr_policy}")"
    emr_pmin="$(printf '%s\n' "${emr_policy_text}" | sed -n 's/^ *minimum_capacity_units *= *\([0-9][0-9]*\).*$/\1/p' | head -n 1)"
    emr_pmax="$(printf '%s\n' "${emr_policy_text}" | sed -n 's/^ *maximum_capacity_units *= *\([0-9][0-9]*\).*$/\1/p' | head -n 1)"
  fi
  if [[ "${emr_core}" == "2" && "${emr_pmin}" == "2" && "${emr_pmax}" == "4" ]]; then
    printf 'PRECHECK emr: 2 core nodes, managed scaling 2..4 in state (the default; nothing carried)\n'
  elif [[ ( "${emr_core}" == "2" || "${emr_core}" == "4" ) && "${emr_pmin}" == "${emr_core}" && "${emr_pmax}" == "${emr_core}" ]]; then
    tf_vars+=(-var "emr_core_nodes=${emr_core}")
    printf 'PRECHECK emr: %s core nodes, managed scaling pinned %s..%s in state (carried into the plans as emr_core_nodes)\n' "${emr_core}" "${emr_pmin}" "${emr_pmax}"
  else
    refuse "emr cluster in state has core count '${emr_core}' and scaling policy '${emr_pmin}..${emr_pmax}', which is neither 2 core with 2..4 nor N core pinned N..N for N in 2 or 4; nothing was changed"
  fi
fi

# plan_counts FILE: prints "ADD CHANGE DESTROY" from a plan text, or "0 0 0" for no changes.
plan_counts() {
  local re='Plan: ([0-9]+) to add, ([0-9]+) to change, ([0-9]+) to destroy'
  local summary
  summary="$(grep -E '^Plan: ' "$1" | tail -n 1 || true)"
  if [[ "${summary}" =~ ${re} ]]; then
    printf '%s %s %s\n' "${BASH_REMATCH[1]}" "${BASH_REMATCH[2]}" "${BASH_REMATCH[3]}"
  elif grep -q -E '^No changes\.' "$1"; then
    echo "0 0 0"
  else
    return 1
  fi
}

step "5/9 change-plan" "saved plan of the changes before the destroy (full output follows)"
timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" plan -input=false -no-color ${lock_arg[@]+"${lock_arg[@]}"} \
  "${tf_vars[@]}" "${targets[@]}" -out="${change_plan_file}" 2> >(sc_mask_registry >&2) | tee "${change_text_file}" | sc_mask_registry
counts="$(plan_counts "${change_text_file}")" || fail "could not read the plan summary of ${change_text_file}"
read -r n_add n_change n_destroy <<< "${counts}"
printf 'PRECHECK change plan: %s to add, %s to change, %s to destroy\n' "${n_add}" "${n_change}" "${n_destroy}"
change_ok="yes"
if [[ "${n_add}" != "0" || "${n_destroy}" != "0" ]] || grep -q -E 'must be replaced|will be replaced' "${change_text_file}"; then
  change_ok="no"
  printf 'PRECHECK the change plan adds, destroys or replaces something: only in-place updates are allowed\n'
fi

if [[ "${mode}" == "list" ]]; then
  step "6/9 destroy-plan" "what a destroy would remove (full output follows, nothing is applied)"
  timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" plan -destroy -input=false -no-color -lock=false \
    "${tf_vars[@]}" "${targets[@]}" 2> >(sc_mask_registry >&2) | tee "${destroy_text_file}" | sc_mask_registry
  if [[ "${change_ok}" == "no" ]]; then
    printf 'RESULT: PASS list only, nothing was changed. A real run would REFUSE at the change plan (see PRECHECK above). Inventory in %s\n' "${before_file}"
  else
    printf 'RESULT: PASS list only, nothing was changed (inventory in %s, listing in %s and %s)\n' "${before_file}" "${delete_file}" "${keep_file}"
  fi
  exit 0
fi

[[ "${change_ok}" == "yes" ]] || refuse "the change plan adds, destroys or replaces resources; read ${change_text_file}, fix the cause, and run again"

if [[ "${n_change}" != "0" ]]; then
  step "6/9 apply-change-plan" "applying exactly the saved plan ${change_plan_file} (in-place updates only)"
  timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" apply -input=false -no-color "${change_plan_file}" 2>&1 \
    | tee "${out_dir}/apply-change.log" | sc_mask_registry
else
  step "6/9 apply-change-plan" "skipped: the change plan has no changes"
fi

step "7/9 destroy-plan" "saved destroy plan (full output follows)"
timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" plan -destroy -input=false -no-color \
  "${tf_vars[@]}" "${targets[@]}" -out="${destroy_plan_file}" 2> >(sc_mask_registry >&2) | tee "${destroy_text_file}" | sc_mask_registry
if [[ "${delete_evidence}" == "no" ]] && grep -q -E '^ *# module\.data_lake_evidence\..* (will be destroyed|must be replaced|will be replaced)' "${destroy_text_file}"; then
  refuse "the destroy plan would destroy or replace something in ${EVIDENCE_MODULE}; the evidence would not be kept. Nothing was destroyed. Read ${destroy_text_file}"
fi
if grep -q -E 'must be replaced|will be replaced' "${destroy_text_file}"; then
  refuse "the destroy plan replaces a resource; nothing was destroyed. Read ${destroy_text_file}"
fi

step "8/9 destroy" "applying exactly the saved destroy plan ${destroy_plan_file}"
timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" apply -input=false -no-color "${destroy_plan_file}" 2>&1 \
  | tee "${out_dir}/apply-destroy.log" | sc_mask_registry

step "9/9 inventory-after" "what remains in the course state"
timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" state list > "${after_file}" || true
cat "${after_file}"
printf 'INVENTORY after: %s entries, saved to %s\n' "$(wc -l < "${after_file}")" "${after_file}"
echo "RETAINED: the state bucket (infra/terraform/bootstrap)"
if [[ "${delete_evidence}" == "no" ]]; then
  echo "RETAINED: the reports and logs buckets (${EVIDENCE_MODULE} stays in the course state). Their objects stay until the lifecycle rules expire them: logs after 30 days, noncurrent reports versions after 30 days"
fi
printf 'RESULT: PASS cleanup finished, inventories in %s\n' "${out_dir}"
