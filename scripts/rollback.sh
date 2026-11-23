#!/usr/bin/env bash
# rollback.sh: point each ECS service back at a task definition revision recorded in an earlier
# deploy-record.json, and wait for stability. HUMAN USE ONLY, with the admin profile, in a plain shell
# (it refuses inside an agent session and with the read-only profile). It never prompts.
#
# Usage:
#   scripts/rollback.sh --deploy-record FILE [--to before|after] [--out-dir DIR] [--list]
#
# --to before (default) targets the revision each service ran before that deploy; --to after targets
# the revision that deploy created. --list only prints the revisions and checks them (read-only, no
# write, no admin profile needed beyond a read profile).
#
# What it does, per service in the record: checks the target revision is ACTIVE, calls
# `aws ecs update-service --task-definition FAMILY:REVISION` (one attempt), then waits for the services
# to be stable within a bound, and writes rollback-record.json.
# What it never does: run Terraform, deregister a task definition, change the desired count, push an
# image, or delete anything. A service with no earlier revision in the record (it was created by that
# deploy) is skipped with a message: take it down with the runtime toggle through Terraform instead.
#
# After a rollback the services no longer match the saved plan: Terraform shows the task definition as
# drift. Plan again at the earlier commit (the image tag in the plan is then the earlier tag) and apply
# that signed plan to bring Terraform back in line.
#
# Required environment (names only; never printed):
#   AWS_PROFILE                       must be scholarchain (the human's admin profile); --list may use
#                                     scholarchain-ro
#   SCHOLARCHAIN_STATE_BUCKET         name of the state bucket (account check)
#   SCHOLARCHAIN_RECORDS_DIR          default for --out-dir (default /tmp/scholarchain-records)
#   SCHOLARCHAIN_STABLE_TIMEOUT_SECONDS  bound of the stability wait (default 900)
#   Prerequisites: aws CLI v2, jq, timeout.
#
# Output: OUT_DIR/rollback-record.json. Markers: STEP, ROLLBACK-RECORD, RESULT.
# Exit codes: 0 PASS; 1 a step failed before any write; 2 REFUSED; 3 bad usage;
#             4 FAILED after an update was sent (read the record and the service events).
# Rollback of the rollback: run this script with --to after against the same record.

set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/lib/common.sh
source "${script_dir}/lib/common.sh"
readonly EXIT_WRITE_FAILED=4

deploy_record=""
target="before"
out_dir="${SCHOLARCHAIN_RECORDS_DIR:-/tmp/scholarchain-records}"
list_only="no"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --deploy-record)
      [[ $# -ge 2 ]] || sc_usage_error "--deploy-record needs a value"
      deploy_record="$2"
      shift 2
      ;;
    --to)
      [[ $# -ge 2 ]] || sc_usage_error "--to needs before or after"
      target="$2"
      shift 2
      ;;
    --out-dir)
      [[ $# -ge 2 ]] || sc_usage_error "--out-dir needs a value"
      out_dir="$2"
      shift 2
      ;;
    --list)
      list_only="yes"
      shift
      ;;
    -h | --help)
      sc_usage "${BASH_SOURCE[0]}"
      exit 0
      ;;
    *) sc_usage_error "unknown argument: $1" ;;
  esac
done
[[ -n "${deploy_record}" ]] || sc_usage_error "--deploy-record is required"
[[ "${target}" == "before" || "${target}" == "after" ]] || sc_usage_error "--to must be before or after"

sc_step "1/5 preflight" "profile, tools, record"
sc_need_tool aws jq timeout
if [[ "${list_only}" == "no" ]]; then
  sc_require_human_write
else
  [[ -z "${CLAUDECODE:-}" || "${AWS_PROFILE:-}" == "${SC_RO_PROFILE}" ]] || sc_refuse "inside an agent session --list needs AWS_PROFILE=${SC_RO_PROFILE}"
  [[ "${AWS_PROFILE:-}" == "${SC_RO_PROFILE}" || "${AWS_PROFILE:-}" == "${SC_ADMIN_PROFILE}" ]] || sc_refuse "AWS_PROFILE must be ${SC_RO_PROFILE} or ${SC_ADMIN_PROFILE}"
fi
[[ -n "${SCHOLARCHAIN_STATE_BUCKET:-}" ]] || sc_refuse "SCHOLARCHAIN_STATE_BUCKET is not set"
[[ -f "${deploy_record}" ]] || sc_refuse "deploy record not found: ${deploy_record}"
[[ "$(jq -r '.schema // empty' "${deploy_record}")" == "deploy-record@1" ]] || sc_refuse "not a deploy-record@1 file"
cluster="$(jq -r '.cluster // empty' "${deploy_record}")"
[[ -n "${cluster}" ]] || sc_refuse "the record names no ECS cluster (that deploy had no services)"
account_match="$(sc_account_matches_bootstrap)"
echo "matches the bootstrap state bucket: ${account_match}"
[[ "${account_match}" == "yes" ]] || sc_refuse "the caller's account does not match the bootstrap state bucket"

sc_step "2/5 targets" "revision each service goes back to (--to ${target})"
targets="[]"
while IFS=$'\t' read -r key name rev; do
  if [[ -z "${rev}" || "${rev}" == "null" ]]; then
    echo "service ${key}: no ${target} revision in the record; skipped"
    continue
  fi
  status="$(sc_aws_read ecs describe-task-definition --task-definition "${rev}" --query 'taskDefinition.status' --output text)" \
    || sc_fail "could not read task definition ${rev}"
  [[ "${status}" == "ACTIVE" ]] || sc_refuse "task definition ${rev} is ${status}, not ACTIVE: ECS cannot start tasks from it"
  echo "service ${key}: -> ${rev} (ACTIVE)"
  targets="$(jq -c --arg k "${key}" --arg n "${name}" --arg r "${rev}" '. + [{key: $k, name: $n, revision: $r}]' <<< "${targets}")"
done < <(jq -r --arg t "${target}" '.services[$t][] | [.key, .name, (.revision // "null")] | @tsv' "${deploy_record}")
[[ "$(jq 'length' <<< "${targets}")" -gt 0 ]] || sc_refuse "no service has a ${target} revision in the record"

if [[ "${list_only}" == "yes" ]]; then
  sc_pass "listed ${target} revisions only; nothing was changed"
  exit 0
fi

sc_step "3/5 update" "pointing the services at the recorded revisions (one attempt each)"
rec_tmp="${out_dir}"
sc_make_private_dir "${rec_tmp}"
started="$(sc_utc_now)"
while IFS=$'\t' read -r name rev; do
  sc_aws_write ecs update-service --cluster "${cluster}" --service "${name}" --task-definition "${rev}" --query 'service.serviceName' --output text > /dev/null \
    || sc_fail "update-service failed for ${name}; earlier services in this run may already have moved" "${EXIT_WRITE_FAILED}"
  echo "updated ${name} -> ${rev}"
done < <(jq -r '.[] | [.name, .revision] | @tsv' <<< "${targets}")

sc_step "4/5 stable" "waiting for stability (bounded)"
names="$(jq -r '.[].name' <<< "${targets}" | tr '\n' ' ')"
# shellcheck disable=SC2086 # the service names are plain words
timeout "${SCHOLARCHAIN_STABLE_TIMEOUT_SECONDS:-900}" aws --cli-read-timeout 60 --cli-connect-timeout 10 ecs wait services-stable \
  --cluster "${cluster}" --services ${names} \
  || sc_fail "the services did not become stable in time: read the service events" "${EXIT_WRITE_FAILED}"

sc_step "5/5 verify-record" "reading the services back"
# shellcheck disable=SC2086 # the service names are plain words
verified="$(sc_aws_read ecs describe-services --cluster "${cluster}" --services ${names} --output json \
  | jq -c '[.services[] | {name: .serviceName, revision: (.taskDefinition | split("/") | last), desired: .desiredCount, running: .runningCount}]')"
mismatch="$(jq -r --argjson t "${targets}" '[.[] | . as $v | select(($t | map(select(.name == $v.name))[0].revision) != $v.revision) | .name] | join(",")' <<< "${verified}")"
jq -n --arg started "${started}" --arg ended "$(sc_utc_now)" --arg src "$(basename "${deploy_record}")" --arg to "${target}" \
  --argjson targets "${targets}" --argjson verified "${verified}" --arg mismatch "${mismatch}" \
  '{schema: "rollback-record@1", startedUtc: $started, endedUtc: $ended, fromRecord: $src, to: $to,
    targets: $targets, verified: $verified, mismatch: $mismatch}' > "${out_dir}/rollback-record.json"
chmod 644 "${out_dir}/rollback-record.json"
echo "ROLLBACK-RECORD ${out_dir}/rollback-record.json"
[[ -z "${mismatch}" ]] || sc_fail "these services are not on the target revision: ${mismatch}" "${EXIT_WRITE_FAILED}"
sc_pass "services point at the recorded ${target} revisions and are stable"
