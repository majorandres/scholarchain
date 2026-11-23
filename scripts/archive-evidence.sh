#!/usr/bin/env bash
# archive-evidence.sh: gather the run records, plan records and checksums, test reports, experiment raw
# data, selected CloudWatch metric exports and the DynamoDB rows grading needs into
# docs/agent-runs/phase-NN/evidence/<label>/, with the account ID redacted. HUMAN USE ONLY: it writes
# under docs/agent-runs/ (which agents never write) and may read AWS. It refuses inside an agent
# session. It never prompts.
#
# Usage:
#   scripts/archive-evidence.sh --phase NN [--label LABEL] [--records-dir DIR] [--plans-dir DIR]
#                               [--experiments-dir DIR] [--include FILE]... [--cloudwatch --start ISO --end ISO]
#                               [--export-dynamodb] [--s3-copy]
#
# What is copied (decision U9), each as plain text only (json, jsonl, txt, log, csv, md, sha256, record,
# yaml, tsv; a .tfplan or any other file is SKIPped by name, never copied):
#   --records-dir      package-record.json, deploy-record.json, rollback-record.json, pipeline-record.json,
#                      smoke-record.json, check-record.json (every *-record.json), default
#                      SCHOLARCHAIN_RECORDS_DIR (/tmp/scholarchain-records)
#   --plans-dir        the plan records (*.record: commit, counts, sha256) and plan texts (*.txt) of
#                      scripts/plan.sh, default /tmp/scholarchain-plans. The .tfplan files are never copied.
#   --experiments-dir  the experiment run folders (run-record.json, raw results, runner logs)
#   --include FILE     any other file: the `sbt check` log, test reports (repeatable)
#   --cloudwatch       with --start and --end (UTC, ISO 8601): ECS api CPU and memory, Neptune CPU and API
#                      Gateway count, latency and 5xx to cloudwatch/metrics.json (read-only calls)
#   --export-dynamodb  the RunLedger and EvidenceBundle table rows to dynamodb/<table>.json (read-only
#                      Scan, bounded by SCHOLARCHAIN_EXPORT_MAX_ITEMS, default 100000). Decision I-15
#                      note 5: this script, not run-bounded-pipeline.sh, exports them, because the rows
#                      that grading needs exist only after the load and the queries, and the export must
#                      run before cleanup.sh.
#   --s3-copy          also copy the redacted result to the reports bucket under evidence/phase-NN/<label>/
#                      (a write: admin profile; refused when that prefix already holds objects)
#
# Redaction: every account number (the caller's, and any 12-digit number bounded by non-alphanumeric
# characters) becomes <account-id> in every copied file. The script fails, and copies nothing, if a
# 12-digit account-shaped number remains. Nothing is staged in a repository path until it has passed.
#
# Required environment (names only; never printed):
#   AWS_PROFILE                       --cloudwatch and --export-dynamodb: scholarchain-ro or scholarchain;
#                                     --s3-copy: scholarchain
#   SCHOLARCHAIN_STATE_BUCKET         those same options (terraform outputs and the account check)
#   SCHOLARCHAIN_BUCKET_REPORTS       --s3-copy only
#   SCHOLARCHAIN_RECORDS_DIR, SCHOLARCHAIN_EXPORT_MAX_ITEMS, SCHOLARCHAIN_ARCHIVE_MAX_FILE_BYTES (default 52428800)
#   Prerequisites: git, jq, sha256sum, sed, find; terraform and the aws CLI v2 for the AWS options.
#
# Output: docs/agent-runs/phase-NN/evidence/<label>/ with archive-record.json and evidence-manifest.sha256.
# Markers: STEP, COPY, SKIP, ARCHIVE-RECORD, RESULT.
# Exit codes: 0 PASS; 1 a step failed (nothing is left in docs/agent-runs); 2 REFUSED; 3 bad usage.
# Rollback: the evidence folder is new (an existing one is refused). To undo, delete that folder by hand;
#           the script deletes nothing. The S3 copy, if made, is a new prefix.

set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/lib/common.sh
source "${script_dir}/lib/common.sh"
repo_root="$(sc_repo_root "${BASH_SOURCE[0]}")"
env_dir="${repo_root}/infra/terraform/envs/course"

phase_no=""
label=""
records_dir="${SCHOLARCHAIN_RECORDS_DIR:-/tmp/scholarchain-records}"
plans_dir="/tmp/scholarchain-plans"
experiments_dir=""
includes=()
do_cloudwatch="no"
cw_start=""
cw_end=""
do_dynamo="no"
do_s3="no"
max_file="${SCHOLARCHAIN_ARCHIVE_MAX_FILE_BYTES:-52428800}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --phase)
      [[ $# -ge 2 ]] || sc_usage_error "--phase needs a value"
      phase_no="$2"
      shift 2
      ;;
    --label)
      [[ $# -ge 2 ]] || sc_usage_error "--label needs a value"
      label="$2"
      shift 2
      ;;
    --records-dir)
      [[ $# -ge 2 ]] || sc_usage_error "--records-dir needs a value"
      records_dir="$2"
      shift 2
      ;;
    --plans-dir)
      [[ $# -ge 2 ]] || sc_usage_error "--plans-dir needs a value"
      plans_dir="$2"
      shift 2
      ;;
    --experiments-dir)
      [[ $# -ge 2 ]] || sc_usage_error "--experiments-dir needs a value"
      experiments_dir="$2"
      shift 2
      ;;
    --include)
      [[ $# -ge 2 ]] || sc_usage_error "--include needs a value"
      includes+=("$2")
      shift 2
      ;;
    --cloudwatch)
      do_cloudwatch="yes"
      shift
      ;;
    --start)
      [[ $# -ge 2 ]] || sc_usage_error "--start needs a value"
      cw_start="$2"
      shift 2
      ;;
    --end)
      [[ $# -ge 2 ]] || sc_usage_error "--end needs a value"
      cw_end="$2"
      shift 2
      ;;
    --export-dynamodb)
      do_dynamo="yes"
      shift
      ;;
    --s3-copy)
      do_s3="yes"
      shift
      ;;
    -h | --help)
      sc_usage "${BASH_SOURCE[0]}"
      exit 0
      ;;
    *) sc_usage_error "unknown argument: $1" ;;
  esac
done
[[ "${phase_no}" =~ ^[0-9]{2}$ ]] || sc_usage_error "--phase NN (two digits) is required"
if [[ "${do_cloudwatch}" == "yes" ]]; then
  [[ -n "${cw_start}" && -n "${cw_end}" ]] || sc_usage_error "--cloudwatch needs --start and --end"
fi

sc_step "1/7 preflight" "agent session, tools, destination"
[[ -z "${CLAUDECODE:-}" ]] || sc_refuse "this script writes under docs/agent-runs: run it in a plain shell, not inside an agent session"
sc_need_tool git jq sha256sum sed find
phase_dir="${repo_root}/docs/agent-runs/phase-${phase_no}"
[[ -d "${phase_dir}" ]] || sc_refuse "docs/agent-runs/phase-${phase_no} does not exist"
commit="$(git -C "${repo_root}" rev-parse HEAD)"
[[ -n "${label}" ]] || label="${commit:0:12}-$(date -u +%Y%m%dT%H%M%SZ)"
[[ "${label}" =~ ^[A-Za-z0-9._-]+$ ]] || sc_usage_error "--label may contain only letters, digits, dot, underscore, hyphen"
target="${phase_dir}/evidence/${label}"
[[ ! -e "${target}" ]] || sc_refuse "${target#"${repo_root}"/} already exists: evidence is never overwritten"
aws_needed="no"
if [[ "${do_cloudwatch}" == "yes" || "${do_dynamo}" == "yes" || "${do_s3}" == "yes" ]]; then aws_needed="yes"; fi
account=""
prefix=""
if [[ "${aws_needed}" == "yes" ]]; then
  sc_need_tool aws terraform
  [[ -n "${SCHOLARCHAIN_STATE_BUCKET:-}" ]] || sc_refuse "SCHOLARCHAIN_STATE_BUCKET is not set"
  if [[ "${do_s3}" == "yes" ]]; then
    sc_require_human_write
    [[ -n "${SCHOLARCHAIN_BUCKET_REPORTS:-}" ]] || sc_refuse "--s3-copy needs SCHOLARCHAIN_BUCKET_REPORTS"
  else
    [[ "${AWS_PROFILE:-}" == "${SC_RO_PROFILE}" || "${AWS_PROFILE:-}" == "${SC_ADMIN_PROFILE}" ]] || sc_refuse "AWS_PROFILE must be ${SC_RO_PROFILE} or ${SC_ADMIN_PROFILE}"
  fi
  account="$(sc_aws_read sts get-caller-identity --query Account --output text)" || sc_fail "could not read the caller identity"
  [[ "${SCHOLARCHAIN_STATE_BUCKET}" == *"-${account}" ]] || sc_refuse "the caller's account does not match the bootstrap state bucket"
  echo "matches the bootstrap state bucket: yes"
fi

stage="$(mktemp -d)"
trap 'rm -rf "${stage}"' EXIT
chmod 700 "${stage}"

# stage_copy SRC DEST_RELATIVE: one plain-text file into the stage.
copied=0
skipped=0
stage_copy() {
  local src="$1" dest="${stage}/$2"
  case "${src##*.}" in
    json | jsonl | txt | log | csv | md | sha256 | record | yaml | yml | tsv) ;;
    *)
      echo "SKIP ${src##*/} (not a plain-text evidence type)"
      skipped=$((skipped + 1))
      return 0
      ;;
  esac
  if [[ "$(stat -c %s "${src}")" -gt "${max_file}" ]]; then
    echo "SKIP ${src##*/} (larger than ${max_file} bytes)"
    skipped=$((skipped + 1))
    return 0
  fi
  mkdir -p "$(dirname "${dest}")"
  cp -- "${src}" "${dest}"
  echo "COPY $2"
  copied=$((copied + 1))
}

sc_step "2/7 records" "run records and plan records"
if [[ -d "${records_dir}" ]]; then
  for f in "${records_dir}"/*-record.json; do
    [[ -f "${f}" ]] || continue
    stage_copy "${f}" "records/$(basename "${f}")"
  done
else
  echo "no records directory (${records_dir}): none copied"
fi
if [[ -d "${plans_dir}" ]]; then
  for f in "${plans_dir}"/*.record "${plans_dir}"/*.txt; do
    [[ -f "${f}" ]] || continue
    stage_copy "${f}" "plans/$(basename "${f}")"
  done
  for f in "${plans_dir}"/*.tfplan; do
    [[ -f "${f}" ]] || continue
    echo "SKIP $(basename "${f}") (a plan file holds sensitive values; its sha256 is in the .record)"
    skipped=$((skipped + 1))
  done
else
  echo "no plans directory (${plans_dir}): none copied"
fi

sc_step "3/7 experiments and included files" "raw results, test reports, logs"
if [[ -n "${experiments_dir}" ]]; then
  [[ -d "${experiments_dir}" ]] || sc_refuse "experiments directory not found: ${experiments_dir}"
  while IFS= read -r -d '' f; do
    stage_copy "${f}" "experiments/${f#"${experiments_dir}"/}"
  done < <(find "${experiments_dir}" -type f -print0 | sort -z)
fi
for f in ${includes[@]+"${includes[@]}"}; do
  [[ -f "${f}" ]] || sc_refuse "--include file not found: ${f}"
  stage_copy "${f}" "included/$(basename "${f}")"
done

sc_step "4/7 aws exports" "CloudWatch metrics and DynamoDB rows (read-only calls)"
if [[ "${aws_needed}" == "yes" && ( "${do_cloudwatch}" == "yes" || "${do_dynamo}" == "yes" ) ]]; then
  # Each terraform call is bounded by SCHOLARCHAIN_TF_TIMEOUT_SECONDS (default 7200).
  init_out="$(timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" init -input=false -reconfigure -backend-config="bucket=${SCHOLARCHAIN_STATE_BUCKET}" 2>&1)" || {
    printf '%s\n' "${init_out}" | sc_mask_registry >&2
    sc_fail "terraform init failed"
  }
  prefix="$(timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" output -json name_prefix | jq -r '.')" || sc_fail "no name_prefix output in the state"
  if [[ "${do_cloudwatch}" == "yes" ]]; then
    api_url="$(timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" output -json api_endpoint 2> /dev/null | jq -r '. // empty')" || api_url=""
    api_id="${api_url#https://}"
    api_id="${api_id%%.*}"
    queries="$(jq -n --arg cluster "${prefix}-cluster" --arg graph "${prefix}-graph" --arg api "${api_id}" '
      def q($id; $ns; $metric; $dims; $stat): {Id: $id, MetricStat: {Metric: {Namespace: $ns, MetricName: $metric, Dimensions: $dims}, Period: 60, Stat: $stat}};
      [q("ecs_api_cpu"; "AWS/ECS"; "CPUUtilization"; [{Name: "ClusterName", Value: $cluster}, {Name: "ServiceName", Value: "api"}]; "Average"),
       q("ecs_api_memory"; "AWS/ECS"; "MemoryUtilization"; [{Name: "ClusterName", Value: $cluster}, {Name: "ServiceName", Value: "api"}]; "Average"),
       q("neptune_cpu"; "AWS/Neptune"; "CPUUtilization"; [{Name: "DBClusterIdentifier", Value: $graph}]; "Average")]
      + (if $api == "" then [] else
         [q("apigw_count"; "AWS/ApiGateway"; "Count"; [{Name: "ApiId", Value: $api}]; "Sum"),
          q("apigw_latency_p95"; "AWS/ApiGateway"; "Latency"; [{Name: "ApiId", Value: $api}]; "p95"),
          q("apigw_5xx"; "AWS/ApiGateway"; "5xx"; [{Name: "ApiId", Value: $api}]; "Sum")] end)')"
    mkdir -p "${stage}/cloudwatch"
    timeout 120 aws --cli-read-timeout 60 --cli-connect-timeout 10 cloudwatch get-metric-data --start-time "${cw_start}" --end-time "${cw_end}" \
      --metric-data-queries "${queries}" --output json > "${stage}/cloudwatch/metrics.json" || sc_fail "CloudWatch get-metric-data failed"
    echo "COPY cloudwatch/metrics.json"
    copied=$((copied + 1))
  fi
  if [[ "${do_dynamo}" == "yes" ]]; then
    mkdir -p "${stage}/dynamodb"
    for logical in RunLedger EvidenceBundle; do
      SC_AWS_READ_TIMEOUT=600 sc_aws_read dynamodb scan --table-name "${prefix}-${logical}" --max-items "${SCHOLARCHAIN_EXPORT_MAX_ITEMS:-100000}" \
        --output json > "${stage}/dynamodb/${logical}.json" || sc_fail "scan of table ${logical} failed"
      printf 'COPY dynamodb/%s.json items=%s truncated=%s\n' "${logical}" \
        "$(jq '.Items | length' "${stage}/dynamodb/${logical}.json")" "$(jq 'has("NextToken")' "${stage}/dynamodb/${logical}.json")"
      copied=$((copied + 1))
    done
  fi
else
  echo "no AWS export requested"
fi

sc_step "5/7 redact" "account numbers become <account-id>; fail if one remains"
[[ "${copied}" -gt 0 ]] || sc_refuse "nothing was copied: give at least one source"
while IFS= read -r -d '' f; do
  if [[ -n "${account}" ]]; then
    sed -i -f <(printf 's/%s/<account-id>/g\n' "${account}") "${f}"
  fi
  for _ in 1 2 3; do
    sed -i -E 's/(^|[^0-9A-Za-z])[0-9]{12}([^0-9A-Za-z]|$)/\1<account-id>\2/g' "${f}"
  done
done < <(find "${stage}" -type f -print0)
leaks=0
while IFS= read -r -d '' f; do
  if ! sc_assert_no_account_id "${f}"; then
    echo "LEAK ${f#"${stage}"/}: a 12-digit account-shaped number remains"
    leaks=$((leaks + 1))
  fi
  if [[ -n "${account}" ]] && grep -q -F -- "${account}" "${f}"; then
    echo "LEAK ${f#"${stage}"/}: the caller's account number remains"
    leaks=$((leaks + 1))
  fi
done < <(find "${stage}" -type f -print0)
[[ "${leaks}" -eq 0 ]] || sc_fail "${leaks} file(s) still hold an account number: nothing was copied into docs/agent-runs"

sc_step "6/7 record" "archive-record.json and the checksum manifest"
jq -n --arg commit "${commit}" --arg run_label "${label}" --arg phase "${phase_no}" --arg ts "$(sc_utc_now)" \
  --argjson copied "${copied}" --argjson skipped "${skipped}" --arg cw "${do_cloudwatch}" --arg ddb "${do_dynamo}" --arg s3 "${do_s3}" \
  '{schema: "archive-record@1", phase: $phase, label: $run_label, commit: $commit, createdUtc: $ts, filesCopied: $copied,
    filesSkipped: $skipped, cloudwatchExport: ($cw == "yes"), dynamodbExport: ($ddb == "yes"), s3Copy: ($s3 == "yes"),
    accountRedaction: "every 12-digit account-shaped number replaced by <account-id>; none remains"}' > "${stage}/archive-record.json"
(cd "${stage}" && find . -type f ! -name evidence-manifest.sha256 -print0 | sort -z | xargs -0 sha256sum > "${stage}/evidence-manifest.sha256")
mkdir -p "${phase_dir}/evidence"
mkdir "${target}" || sc_fail "could not create ${target#"${repo_root}"/}"
cp -a "${stage}/." "${target}/"
echo "ARCHIVE-RECORD ${target#"${repo_root}"/}/archive-record.json files=${copied} skipped=${skipped}"

sc_step "7/7 s3" "optional copy to the reports bucket"
if [[ "${do_s3}" == "yes" ]]; then
  s3_key="evidence/phase-${phase_no}/${label}"
  existing="$(sc_aws_read s3api list-objects-v2 --bucket "${SCHOLARCHAIN_BUCKET_REPORTS}" --prefix "${s3_key}/" --max-items 1 --query 'Contents[0].Key' --output text 2> /dev/null || true)"
  if [[ -n "${existing}" && "${existing}" != "None" ]]; then
    sc_fail "the S3 prefix evidence/phase-${phase_no}/${label}/ already holds objects: never overwritten (the local copy was made)"
  fi
  SC_AWS_WRITE_TIMEOUT=900 sc_aws_write s3 cp --recursive --only-show-errors "${target}" "s3://${SCHOLARCHAIN_BUCKET_REPORTS}/${s3_key}/" \
    || sc_fail "S3 copy failed (the local copy is intact)"
  echo "copied to <bucket:reports>/${s3_key}/"
else
  echo "skipped (pass --s3-copy to copy to the reports bucket)"
fi
sc_pass "evidence archived in ${target#"${repo_root}"/}"
