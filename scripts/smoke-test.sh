#!/usr/bin/env bash
# smoke-test.sh: check a running ScholarChain service end to end with a small bounded workload.
#
# Usage:
#   scripts/smoke-test.sh --local URL [--health-only] [--question TEXT] [--out-dir DIR]
#   scripts/smoke-test.sh --aws URL   [--health-only] [--question TEXT] [--out-dir DIR]
#   scripts/smoke-test.sh --self-test   (offline SigV4 signer check: no network, no AWS)
#
# Modes (decision U6):
#   --local URL  URL is http://127.0.0.1[:PORT] (anything else is refused): ServiceMain with the fixture
#                fakes (`ServiceMain --store fixture`, auth mode local). An agent may run it. The default
#                question is the recorded fixture question, so it needs no model call.
#   --aws URL    URL is the https execute-api invoke URL of the deployed API. Requests are SigV4-signed
#                with an in-script SigV4 signer (decision K34; bash and openssl; service execute-api, Region
#                from the host name), because curl 7.81 --aws-sigv4 mis-canonicalises %3A in paths.
#                Credentials come from `aws configure export-credentials` (profile AWS_PROFILE), stay in
#                shell variables, and the signed headers reach curl only through `-K -` on standard input:
#                never a command line, never output, never a file.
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
#   Prerequisites: curl, jq, and for --aws the aws CLI v2 plus openssl, od, tr, sed, sort, paste.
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

# ---- In-script SigV4 signer (decision K34) ----------------------------------------------------------
# curl 7.81's --aws-sigv4 does not double-encode reserved characters in the canonical URI the way
# execute-api requires (a sent path with %3A must canonicalise to %253A), so API Gateway answered 403.
# This signer needs only bash and openssl. HMAC is built from `openssl dgst -sha256` reading standard
# input, with the key bytes made by the printf builtin, so no key or secret ever reaches a process
# argument list (unlike `openssl -macopt hexkey:`). Nothing here writes a file or prints a secret.

# sigv4_hex2bin HEX: write the bytes to standard output (printf is a builtin, so NUL bytes are fine).
sigv4_hex2bin() {
  local h="$1" i
  for ((i = 0; i < ${#h}; i += 2)); do
    # shellcheck disable=SC2059
    printf "\\x${h:i:2}"
  done
}

# sigv4_str2hex STRING: lowercase hex of the string's bytes.
sigv4_str2hex() { printf '%s' "$1" | od -An -v -tx1 | tr -d ' \n'; }

# sigv4_sha256_hex_stdin: hex SHA-256 of standard input.
sigv4_sha256_hex_stdin() {
  local out
  out="$(openssl dgst -sha256 -r)"
  printf '%s' "${out%% *}"
}

# sigv4_hmac_hex KEY_HEX MESSAGE: hex HMAC-SHA256 (RFC 2104, block size 64).
sigv4_hmac_hex() {
  local key_hex="$1" msg="$2" i t ipad="" opad="" inner outer
  if ((${#key_hex} > 128)); then
    key_hex="$(sigv4_hex2bin "${key_hex}" | sigv4_sha256_hex_stdin)"
  fi
  while ((${#key_hex} < 128)); do key_hex+="00"; done
  for ((i = 0; i < 128; i += 2)); do
    printf -v t '%02x' $((0x${key_hex:i:2} ^ 0x36))
    ipad+="${t}"
    printf -v t '%02x' $((0x${key_hex:i:2} ^ 0x5c))
    opad+="${t}"
  done
  inner="$({
    sigv4_hex2bin "${ipad}"
    printf '%s' "${msg}"
  } | sigv4_sha256_hex_stdin)"
  outer="$({
    sigv4_hex2bin "${opad}"
    sigv4_hex2bin "${inner}"
  } | sigv4_sha256_hex_stdin)"
  printf '%s' "${outer}"
}

# sigv4_uri_encode_path PATH: encode every byte except A-Z a-z 0-9 - . _ ~ as %XX (uppercase), keeping '/'.
# Applied to an already-encoded request path it is the second encoding that execute-api canonicalises.
sigv4_uri_encode_path() {
  local LC_ALL=C s="$1" out="" c i
  for ((i = 0; i < ${#s}; i++)); do
    c="${s:i:1}"
    case "${c}" in
      [A-Za-z0-9._~/-]) out+="${c}" ;;
      *)
        printf -v c '%%%02X' "'${c}"
        out+="${c}"
        ;;
    esac
  done
  printf '%s' "${out}"
}

# sigv4_signing_key_hex SECRET DATE8 REGION SERVICE: hex kSigning.
sigv4_signing_key_hex() {
  local k
  k="$(sigv4_hmac_hex "$(sigv4_str2hex "AWS4$1")" "$2")"
  k="$(sigv4_hmac_hex "${k}" "$3")"
  k="$(sigv4_hmac_hex "${k}" "$4")"
  sigv4_hmac_hex "${k}" "aws4_request"
}

# sigv4_authorization METHOD TARGET HOST PAYLOAD_SHA256_HEX CONTENT_TYPE AMZ_DATE ACCESS_KEY SECRET TOKEN REGION SERVICE
# Sets sigv4_header to the Authorization header value. TARGET is the exact path as sent, with an optional
# ?query whose pairs are already encoded. CONTENT_TYPE and TOKEN may be empty (then not signed).
# Signed headers: content-type (if given), host, x-amz-date, x-amz-security-token (if given).
sigv4_header=""
sigv4_authorization() {
  local method="$1" target="$2" host="$3" payload_hash="$4" ctype="$5" amzdate="$6"
  local akid="$7" secret="$8" token="$9" region="${10}" service="${11}"
  local path="${target%%\?*}" query="" date8="${amzdate%%T*}"
  [[ "${target}" != *\?* ]] || query="${target#*\?}"
  local canon_uri canon_query="" canon_headers="" signed=""
  canon_uri="$(sigv4_uri_encode_path "${path:-/}")"
  if [[ -n "${query}" ]]; then
    canon_query="$(printf '%s\n' "${query//&/$'\n'}" | sed -E 's/^([^=]*)$/\1=/' | LC_ALL=C sort | paste -sd '&' -)"
  fi
  if [[ -n "${ctype}" ]]; then
    canon_headers+="content-type:${ctype}"$'\n'
    signed+="content-type;"
  fi
  canon_headers+="host:${host}"$'\n'"x-amz-date:${amzdate}"$'\n'
  signed+="host;x-amz-date"
  if [[ -n "${token}" ]]; then
    canon_headers+="x-amz-security-token:${token}"$'\n'
    signed+=";x-amz-security-token"
  fi
  local canon_request creq_hash sts key sig
  canon_request="${method}"$'\n'"${canon_uri}"$'\n'"${canon_query}"$'\n'"${canon_headers}"$'\n'"${signed}"$'\n'"${payload_hash}"
  creq_hash="$(printf '%s' "${canon_request}" | sigv4_sha256_hex_stdin)"
  sts="AWS4-HMAC-SHA256"$'\n'"${amzdate}"$'\n'"${date8}/${region}/${service}/aws4_request"$'\n'"${creq_hash}"
  key="$(sigv4_signing_key_hex "${secret}" "${date8}" "${region}" "${service}")"
  sig="$(sigv4_hmac_hex "${key}" "${sts}")"
  sigv4_header="AWS4-HMAC-SHA256 Credential=${akid}/${date8}/${region}/${service}/aws4_request, SignedHeaders=${signed}, Signature=${sig}"
}

sigv4_empty_hash="e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"

# self_test: offline, no AWS. Returns the number of mismatches.
self_test() {
  local bad=0 got secret="wJalrXUtnFEMI/K7MDENG+bPxRfiCYEXAMPLEKEY"
  _st() {
    # _st NAME GOT WANT
    if [[ "$2" == "$3" ]]; then
      printf 'SELF-TEST %s PASS\n' "$1"
    else
      printf 'SELF-TEST %s FAIL got=%s want=%s\n' "$1" "$2" "$3"
      bad=$((bad + 1))
    fi
  }
  # RFC 4231 test case 2 (HMAC-SHA256, key "Jefe"): checks the HMAC primitive itself.
  got="$(sigv4_hmac_hex "$(sigv4_str2hex Jefe)" "what do ya want for nothing?")"
  _st hmac-rfc4231-2 "${got}" "5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843"
  # (a) AWS SigV4 test suite, get-vanilla (the expected signature is the orchestrator's recollection).
  sigv4_authorization GET / example.amazonaws.com "${sigv4_empty_hash}" "" 20150830T123600Z AKIDEXAMPLE "${secret}" "" us-east-1 service
  _st get-vanilla "${sigv4_header##*Signature=}" "5fa00fa31553b73ebf1942676e86291e8372ff2a2260956d9b8aae1d763fbf31"
  # (b) AWS documented signing-key derivation example (the expected key is the orchestrator's recollection).
  got="$(sigv4_signing_key_hex "${secret}" 20120215 us-east-1 iam)"
  _st signing-key-iam "${got}" "f4780e2d9f65fa895f9c67b32ce1baf0b0d8a43505a000a1a9e090d414db404d"
  # (c) canonical URI.
  _st canon-uri-reserved "$(sigv4_uri_encode_path '/v1/jobs/sc-job%3Av1%3Aabc/result')" '/v1/jobs/sc-job%253Av1%253Aabc/result'
  _st canon-uri-plain "$(sigv4_uri_encode_path '/v1/jobs/abc-1_2.3~x/result')" '/v1/jobs/abc-1_2.3~x/result'
  _st canon-uri-root "$(sigv4_uri_encode_path '/')" '/'
  # (d) independent cross-check against botocore, when it is importable.
  local body='{"question":"q","mode":"sync"}' py_out="" py_rc=0
  if command -v python3 > /dev/null 2>&1; then
    py_out="$(python3 -I "${script_dir}/lib/sigv4_botocore_check.py" 2> /dev/null)" || py_rc=$?
  else
    py_rc=3
  fi
  if [[ "${py_rc}" -eq 0 ]]; then
    sigv4_authorization POST /v1/jobs/sc-job%3Av1%3Aabc/result abc123.execute-api.us-east-1.amazonaws.com \
      "$(printf '%s' "${body}" | sigv4_sha256_hex_stdin)" application/json 20260101T000000Z AKIDEXAMPLE "${secret}" TESTSESSIONTOKEN us-east-1 execute-api
    _st botocore-crosscheck "${sigv4_header}" "${py_out}"
  else
    printf 'SELF-TEST botocore-crosscheck SKIP botocore not importable (python3 exit %s)\n' "${py_rc}"
  fi
  return "${bad}"
}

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
    --self-test)
      sc_need_tool openssl od tr sed sort paste
      sc_step "self-test" "SigV4 signer, offline (no network, no AWS)"
      if self_test; then
        sc_pass "signer self-test"
        exit 0
      fi
      sc_fail "signer self-test mismatch"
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
sigv4_host=""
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
    sigv4_host="${base_url#https://}"
    sc_need_tool aws openssl od tr sed sort paste
    [[ -n "${AWS_PROFILE:-}" ]] || sc_refuse "AWS_PROFILE is not set: --aws needs a profile with execute-api:Invoke on this API"
    default_aws_question="Who are Radu Timofte's strongest coauthors?"
    [[ -n "${question}" ]] || question="${SCHOLARCHAIN_SMOKE_QUESTION:-${default_aws_question}}"
    ;;
  *) sc_usage_error "internal: unknown mode" ;;
esac

work="$(mktemp -d)"
trap 'rm -rf "${work}"' EXIT

# Credentials for --aws, held only in this shell's variables (never a file, never printed). jq reads
# them from a here-string (no argv). The signer is a shell function, so they reach no process argument
# list; the signed headers reach curl on standard input (`-K -`) through a pipe from printf, a builtin.
sig_akid=""
sig_secret=""
sig_token=""
if [[ "${mode}" == "aws" ]]; then
  creds_json="$(timeout 30 aws --cli-read-timeout 20 --cli-connect-timeout 10 configure export-credentials --format process 2> /dev/null)" \
    || sc_refuse "could not export credentials for the active profile"
  sig_akid="$(jq -r '.AccessKeyId // empty' <<< "${creds_json}")" \
    || sc_refuse "the exported credentials were not in the expected form"
  sig_secret="$(jq -r '.SecretAccessKey // empty' <<< "${creds_json}")" \
    || sc_refuse "the exported credentials were not in the expected form"
  sig_token="$(jq -r '.SessionToken // empty' <<< "${creds_json}")" \
    || sc_refuse "the exported credentials were not in the expected form"
  unset creds_json
  [[ -n "${sig_akid}" && -n "${sig_secret}" ]] || sc_refuse "no credentials were exported"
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
    local amzdate payload_hash ctype=""
    amzdate="$(date -u +%Y%m%dT%H%M%SZ)"
    if [[ -n "${body_file}" ]]; then
      payload_hash="$(sigv4_sha256_hex_stdin < "${body_file}")"
      ctype="application/json"
    else
      payload_hash="${sigv4_empty_hash}"
    fi
    sigv4_authorization "${method}" "${path}" "${sigv4_host}" "${payload_hash}" "${ctype}" "${amzdate}" \
      "${sig_akid}" "${sig_secret}" "${sig_token}" "${sigv4_region}" execute-api
    args+=(--path-as-is -K -)
    status="$({
      printf 'header = "Authorization: %s"\n' "${sigv4_header}"
      printf 'header = "X-Amz-Date: %s"\n' "${amzdate}"
      [[ -z "${sig_token}" ]] || printf 'header = "X-Amz-Security-Token: %s"\n' "${sig_token}"
    } | curl "${args[@]}" "${base_url}${path}")" || status="000"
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
