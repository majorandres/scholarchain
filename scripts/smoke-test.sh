#!/usr/bin/env bash
# smoke-test.sh: check a running ScholarChain service end to end with a small bounded workload.
#
# Usage:
#   scripts/smoke-test.sh --local URL [--health-only] [--question TEXT] [--out-dir DIR]
#   scripts/smoke-test.sh --aws URL   [--health-only] [--question TEXT] [--out-dir DIR]
#
# Modes (decision U6):
#   --local URL  URL is http://127.0.0.1[:PORT] (anything else is refused): ServiceMain with the fixture
#                fakes (`ServiceMain --store fixture`, auth mode local). An agent may run it. The default
#                question is the recorded fixture question, so it needs no model call.
#   --aws URL    URL is the https execute-api invoke URL of the deployed API. Requests are SigV4-signed
#                with `curl --aws-sigv4` (service execute-api, Region from the host name). Credentials
#                come from `aws configure export-credentials` (profile AWS_PROFILE) and reach curl only
#                through `-K -` on standard input: never a command line, never output, never a file.
#                The signing identity needs execute-api:Invoke on this API. The default question
#                spends model credits (one call), so it is the human's run.
#
# Checks, in order (each prints SMOKE-CHECK n name PASS|FAIL):
#   1 healthz            GET /healthz is 200
#   2 readyz             GET /readyz is 200
#   3 query              POST /v1/query (sync) returns an answer with at least one VERIFIED claim that
#                        cites evidence (a 202 is followed to the job result within a bounded wait)
#   4 evidence           GET /v1/evidence/{id} is 200 for the first cited evidence ID
#   5 idempotency        the same body and Idempotency-Key sent again returns Idempotent-Replayed: true
#   6 invalid-json       POST /v1/query with a body that is not JSON is 400 INVALID_JSON with a trace ID
# --health-only runs checks 1, 2 and 6 only (no model call): for a deploy before any data is loaded.
# Response bodies are never printed: only status codes, error codes and the request and trace IDs.
#
# Environment (names only):
#   AWS_PROFILE                       --aws only: the profile that signs (not printed). Must not be an
#                                     agent-session profile for a deployed API: run it as the human.
#   SCHOLARCHAIN_SMOKE_QUESTION       default question for --aws (overridden by --question)
#   SCHOLARCHAIN_SMOKE_QUERY_WAIT_SECONDS  bound for following a 202 job (default 90)
#   SCHOLARCHAIN_RECORDS_DIR          default for --out-dir (default /tmp/scholarchain-records)
#   Prerequisites: curl 7.75 or newer (--aws-sigv4), jq, and for --aws the aws CLI v2.
#
# Output: OUT_DIR/smoke-record.json. Markers: STEP, SMOKE-CHECK, SMOKE-RECORD, RESULT.
# Exit codes: 0 PASS (every check passed); 1 a check failed; 2 REFUSED (bad URL, missing tool or
#             credentials); 3 bad usage.
# Rollback: none needed. It sends reads, one query and one idempotent replay (it writes an audit record
#           and a session row to the service's own tables, as any query does).

set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/lib/common.sh
source "${script_dir}/lib/common.sh"
repo_root="$(sc_repo_root "${BASH_SOURCE[0]}")"

mode=""
base_url=""
health_only="no"
question=""
out_dir="${SCHOLARCHAIN_RECORDS_DIR:-/tmp/scholarchain-records}"
query_wait="${SCHOLARCHAIN_SMOKE_QUERY_WAIT_SECONDS:-90}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --local | --aws)
      [[ $# -ge 2 ]] || sc_usage_error "$1 needs a URL"
      [[ -z "${mode}" ]] || sc_usage_error "give one of --local and --aws"
      mode="${1#--}"
      base_url="${2%/}"
      shift 2
      ;;
    --health-only)
      health_only="yes"
      shift
      ;;
    --question)
      [[ $# -ge 2 ]] || sc_usage_error "--question needs a value"
      question="$2"
      shift 2
      ;;
    --out-dir)
      [[ $# -ge 2 ]] || sc_usage_error "--out-dir needs a value"
      out_dir="$2"
      shift 2
      ;;
    -h | --help)
      sc_usage "${BASH_SOURCE[0]}"
      exit 0
      ;;
    *) sc_usage_error "unknown argument: $1" ;;
  esac
done
[[ -n "${mode}" ]] || sc_usage_error "give --local URL or --aws URL"

sc_step "1/3 preflight" "mode=${mode} health_only=${health_only}"
sc_need_tool curl jq
sigv4_region=""
case "${mode}" in
  local)
    re_local='^http://127\.0\.0\.1(:[0-9]{1,5})?$'
    [[ "${base_url}" =~ ${re_local} ]] || sc_refuse "--local accepts only http://127.0.0.1[:PORT] (curl goes to 127.0.0.1 only)"
    [[ -n "${question}" ]] || question="Who are Alice Archer's direct coauthors?"
    ;;
  aws)
    re_aws='^https://[a-z0-9]+\.execute-api\.([a-z0-9-]+)\.amazonaws\.com$'
    [[ "${base_url}" =~ ${re_aws} ]] || sc_refuse "--aws accepts only https://<api-id>.execute-api.<region>.amazonaws.com"
    sigv4_region="${BASH_REMATCH[1]}"
    sc_need_tool aws
    [[ -n "${AWS_PROFILE:-}" ]] || sc_refuse "AWS_PROFILE is not set: --aws needs a profile with execute-api:Invoke on this API"
    default_aws_question="Who are Radu Timofte's strongest coauthors?"
    [[ -n "${question}" ]] || question="${SCHOLARCHAIN_SMOKE_QUESTION:-${default_aws_question}}"
    ;;
  *) sc_usage_error "internal: unknown mode" ;;
esac

work="$(mktemp -d)"
trap 'rm -rf "${work}"' EXIT

# Credentials for --aws, as curl config lines held only in this shell's memory. The lines reach curl
# on standard input (`-K -`) through a pipe from printf, a builtin, so no process lists them.
creds_conf=""
if [[ "${mode}" == "aws" ]]; then
  creds_json="$(timeout 30 aws --cli-read-timeout 20 --cli-connect-timeout 10 configure export-credentials --format process 2> /dev/null)" \
    || sc_refuse "could not export credentials for the active profile"
  creds_conf="$(jq -r '"user = \"\(.AccessKeyId):\(.SecretAccessKey)\"", (if (.SessionToken // "") != "" then "header = \"x-amz-security-token: \(.SessionToken)\"" else empty end)' <<< "${creds_json}")" \
    || sc_refuse "the exported credentials were not in the expected form"
  unset creds_json
  [[ -n "${creds_conf}" ]] || sc_refuse "no credentials were exported"
fi

# request METHOD PATH [BODY_FILE [IDEMPOTENCY_KEY]]: sets status, resp_headers, resp_body.
status=""
resp_headers="${work}/headers"
resp_body="${work}/body"
request() {
  local method="$1" path="$2" body_file="${3:-}" idem="${4:-}"
  local args=(-s -S --max-time 90 --connect-timeout 10 -X "${method}" -D "${resp_headers}" -o "${resp_body}" -w '%{http_code}')
  [[ -z "${body_file}" ]] || args+=(-H 'Content-Type: application/json' --data-binary "@${body_file}")
  [[ -z "${idem}" ]] || args+=(-H "Idempotency-Key: ${idem}")
  if [[ "${mode}" == "aws" ]]; then
    args+=(--aws-sigv4 "aws:amz:${sigv4_region}:execute-api" -K -)
    status="$(printf '%s\n' "${creds_conf}" | curl "${args[@]}" "${base_url}${path}")" || status="000"
  else
    status="$(curl "${args[@]}" "${base_url}${path}")" || status="000"
  fi
}
header_value() { grep -i -m1 "^$1:" "${resp_headers}" | sed -E 's/^[^:]*:[[:space:]]*//; s/\r$//' || true; }

failures=0
checks_json="[]"
record_check() {
  # record_check N NAME PASS|FAIL DETAIL
  printf 'SMOKE-CHECK %s %s %s %s\n' "$1" "$2" "$3" "$4"
  checks_json="$(jq -c --argjson n "$1" --arg name "$2" --arg r "$3" --arg d "$4" '. + [{n: $n, name: $name, result: $r, detail: $d}]' <<< "${checks_json}")"
  [[ "$3" != "FAIL" ]] || failures=$((failures + 1))
}

sc_step "2/3 checks" "against ${mode} service (response bodies are not printed)"

# 1 and 2: health and readiness.
request GET /healthz
if [[ "${status}" == "200" ]]; then record_check 1 healthz PASS "status=200"; else record_check 1 healthz FAIL "status=${status}"; fi
request GET /readyz
if [[ "${status}" == "200" ]]; then record_check 2 readyz PASS "status=200"; else record_check 2 readyz FAIL "status=${status} reason=$(jq -r '.reasons // .reason // "unknown" | tostring' "${resp_body}" 2> /dev/null | head -c 200)"; fi

evidence_id=""
if [[ "${health_only}" == "no" ]]; then
  # 3: one sync query.
  jq -n --arg q "${question}" --arg m "${mode}" \
    'if $m == "local" then {question: $q, mode: "sync", constraints: {operations: ["DIRECT_COAUTHORS"]}} else {question: $q, mode: "sync"} end' > "${work}/query.json"
  idem_key="smoke-$(date -u +%Y%m%dT%H%M%SZ)-$$"
  request POST /v1/query "${work}/query.json" "${idem_key}"
  query_status="${status}"
  if [[ "${query_status}" == "202" ]]; then
    job_id="$(jq -r '.jobId // empty' "${resp_body}")"
    if [[ -n "${job_id}" ]]; then
      job_path="/v1/jobs/${job_id//:/%3A}/result"
      deadline=$((SECONDS + query_wait))
      while [[ "${SECONDS}" -lt "${deadline}" ]]; do
        sleep 5
        request GET "${job_path}"
        [[ "${status}" == "200" ]] && break
      done
      query_status="${status}"
    fi
  fi
  if [[ "${query_status}" == "200" ]] \
    && jq -e '(.answer // .) | (.claims // []) | map(select(.status == "VERIFIED" and ((.evidenceIds // []) | length) > 0)) | length > 0' "${resp_body}" > /dev/null 2>&1; then
    evidence_id="$(jq -r '(.answer // .) | .claims | map(select(.status == "VERIFIED" and ((.evidenceIds // []) | length) > 0)) | .[0].evidenceIds[0]' "${resp_body}")"
    answer_status="$(jq -r '(.answer // .) | .answerStatus // "unknown"' "${resp_body}")"
    record_check 3 query PASS "status=200 answerStatus=${answer_status} requestId=$(header_value x-request-id) traceId=$(header_value x-trace-id)"
  else
    record_check 3 query FAIL "status=${query_status} (needs 200 with a VERIFIED claim that cites evidence) requestId=$(header_value x-request-id)"
  fi

  # 4: evidence for one cited claim.
  if [[ -n "${evidence_id}" ]]; then
    request GET "/v1/evidence/${evidence_id//:/%3A}"
    if [[ "${status}" == "200" ]]; then record_check 4 evidence PASS "status=200"; else record_check 4 evidence FAIL "status=${status}"; fi
  else
    record_check 4 evidence FAIL "no cited evidence ID from check 3"
  fi

  # 5: the same key and body again.
  request POST /v1/query "${work}/query.json" "${idem_key}"
  replayed="$(header_value idempotent-replayed)"
  if [[ "${replayed,,}" == "true" && ( "${status}" == "200" || "${status}" == "202" ) ]]; then
    record_check 5 idempotency PASS "status=${status} Idempotent-Replayed=true"
  else
    record_check 5 idempotency FAIL "status=${status} Idempotent-Replayed=${replayed:-absent}"
  fi
else
  record_check 3 query SKIP "health-only"
  record_check 4 evidence SKIP "health-only"
  record_check 5 idempotency SKIP "health-only"
fi

# 6: the error path.
printf '%s' '{"question": ' > "${work}/bad.json"
request POST /v1/query "${work}/bad.json"
err_code="$(jq -r '.error.code // empty' "${resp_body}" 2> /dev/null || true)"
err_trace="$(jq -r '.error.traceId // empty' "${resp_body}" 2> /dev/null || true)"
if [[ "${status}" == "400" && "${err_code}" == "INVALID_JSON" && -n "${err_trace}" ]]; then
  record_check 6 invalid-json PASS "status=400 code=INVALID_JSON traceId=${err_trace}"
else
  record_check 6 invalid-json FAIL "status=${status} code=${err_code:-none} traceId=${err_trace:-none}"
fi

sc_step "3/3 record" "writing smoke-record.json"
sc_make_private_dir "${out_dir}"
record="${out_dir}/smoke-record.json"
if [[ "${failures}" -eq 0 ]]; then overall="PASS"; else overall="FAIL"; fi
# The URL host of --aws names the API ID only (no account number).
jq -n --arg mode "${mode}" --arg url "${base_url}" --arg commit "$(git -C "${repo_root}" rev-parse HEAD)" \
  --arg ts "$(sc_utc_now)" --arg ho "${health_only}" --arg overall "${overall}" --argjson checks "${checks_json}" \
  '{schema: "smoke-record@1", mode: $mode, url: $url, commit: $commit, createdUtc: $ts, healthOnly: ($ho == "yes"), result: $overall, checks: $checks}' > "${record}"
chmod 644 "${record}"
echo "SMOKE-RECORD ${record} result=${overall}"

if [[ "${failures}" -ne 0 ]]; then
  sc_fail "${failures} smoke check(s) failed"
fi
sc_pass "all smoke checks passed"
