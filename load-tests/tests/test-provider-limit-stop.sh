#!/usr/bin/env bash
# Offline test of the provider-limit stop of load-tests/load-client.sh (experiments D and E; phase-15 decision "Anthropic
# hard cap"). The client runs with --local against a loopback stub (load-tests/tests/stub-query-server.py, 127.0.0.1 only,
# a free port, self-terminating). No AWS call, no network beyond 127.0.0.1, no credential.
#
# It asserts a clean stop (exit 10, stop-record.json, run-meta stopped = true, SHA256SUMS verified) for:
#   - an abstention MODEL_FAILURE "model call failed (status 400)"  (the credit-balance-too-low answer)
#   - an abstention MODEL_FAILURE "model call failed (status 429)"  (enforced_spend_limit_reached), array and object shapes
#   - the 503 DEPENDENCY_UNAVAILABLE "the llm dependency is unavailable" circuit breaker
# and that these do NOT stop the run (exit 0, no stop-record.json, no provider signal):
#   - a validation MODEL_FAILURE without a status, and a refusal-shaped abstention (no status)
#   - a MODEL_FAILURE with status 503 (a server error, not a limit) and a non-MODEL_FAILURE reason that names status 400
#   - a run with only normal answers
# The client counts by status number only, never by message text; the stub shapes are read from the code, not recorded
# from the deployed API.
#
# Run: bash load-tests/tests/test-provider-limit-stop.sh   (exit 0 when every case passes)
# LOAD_CLIENT=/path/to/load-client.sh runs the same cases against another copy (used to check the test fails when the
# client is broken).
set -uo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
client="${LOAD_CLIENT:-${root}/load-tests/load-client.sh}"
stub="${root}/load-tests/tests/stub-query-server.py"
questions="${root}/load-tests/questions-fixture.txt"
work="$(mktemp -d)"
stub_pid=""
cleanup() {
  [[ -z "${stub_pid}" ]] || kill "${stub_pid}" 2> /dev/null || true
  rm -rf "${work}"
}
trap cleanup EXIT

pass=0
fail=0
ok() {
  pass=$((pass + 1))
  echo "ok   $1"
}
bad() {
  fail=$((fail + 1))
  echo "FAIL $1"
}
expect() { # NAME COMMAND...: passes when the command succeeds
  local name="$1"
  shift
  if "$@" > /dev/null 2>&1; then ok "${name}"; else bad "${name}"; fi
}

max_requests=12
# run_case NAME MODE FROM_K: starts the stub, runs the client, leaves its exit code in case_rc and its folder in case_dir.
run_case() {
  local name="$1" mode="$2" from_k="$3" port
  case_dir="${work}/${name}"
  rm -f "${work}/port"
  python3 -B -I "${stub}" "${work}/port" "${mode}" "${from_k}" 60 &
  stub_pid=$!
  for _ in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20; do
    [[ -s "${work}/port" ]] && break
    sleep 0.25
  done
  port="$(tr -d '[:space:]' < "${work}/port" 2> /dev/null)"
  if [[ ! "${port}" =~ ^[0-9]+$ ]]; then
    case_rc=99
    return
  fi
  case_rc=0
  bash "${client}" --local "http://127.0.0.1:${port}" --concurrency 2 --duration 30 --max-requests "${max_requests}" \
    --stop-on-provider-limit 3 --request-timeout 10 --questions-file "${questions}" --out-dir "${case_dir}" > "${work}/client.out" 2>&1 || case_rc=$?
  kill "${stub_pid}" 2> /dev/null || true
  wait "${stub_pid}" 2> /dev/null || true
  stub_pid=""
}

# stops NAME MODE SIGNAL [HTTP_STATUS]: a clean stop on the rule, with the named provider signal.
stops() {
  local name="$1" mode="$2" signal="$3" http="${4:-200}"
  run_case "${name}" "${mode}" 2
  if [[ "${case_rc}" -eq 10 ]]; then ok "${name}: exit 10"; else bad "${name}: exit ${case_rc}, wanted 10 ($(head -c 200 "${work}/client.out" 2> /dev/null))"; fi
  # shellcheck disable=SC2016  # jq programs, the $ names are jq variables
  expect "${name}: stop-record.json, schema and signal ${signal}" jq -e --arg s "${signal}" '.schema == "load-stop-record@1" and .signal == $s and .consecutiveThreshold == 3 and .reason == "model provider limit"' "${case_dir}/stop-record.json"
  # shellcheck disable=SC2016
  expect "${name}: run-meta stopped = true, stopReason set, fewer than ${max_requests} requests" jq -e --argjson m "${max_requests}" '.stopped == true and .stopReason == "model provider limit" and .requestsRecorded < $m and .requestsWithProviderSignal >= 3' "${case_dir}/run-meta.json"
  expect "${name}: SHA256SUMS verifies and lists stop-record.json" bash -c "cd '${case_dir}' && sha256sum -c SHA256SUMS && grep -q stop-record.json SHA256SUMS"
  expect "${name}: provider_signal ${signal} on at least 3 rows, HTTP ${http}" bash -c "cat '${case_dir}'/requests-w*.tsv | awk -F'\t' -v s='${signal}' -v h='${http}' '\$16 == s && \$7 == h {n++} END {exit !(n >= 3)}'"
  expect "${name}: raw files are read-only" bash -c "[[ ! -w '${case_dir}/run-meta.json' && ! -w '${case_dir}/stop-record.json' ]]"
}

# continues NAME MODE ERROR_CODE: the run is NOT stopped and no provider signal is counted.
continues() {
  local name="$1" mode="$2" err="$3"
  run_case "${name}" "${mode}" 2
  if [[ "${case_rc}" -eq 0 ]]; then ok "${name}: exit 0"; else bad "${name}: exit ${case_rc}, wanted 0 ($(head -c 200 "${work}/client.out" 2> /dev/null))"; fi
  expect "${name}: no stop-record.json" bash -c "[[ ! -e '${case_dir}/stop-record.json' ]]"
  # shellcheck disable=SC2016
  expect "${name}: all ${max_requests} requests recorded, stopped = false, no provider signal" jq -e --argjson m "${max_requests}" '.stopped == false and .requestsRecorded == $m and .requestsWithProviderSignal == 0' "${case_dir}/run-meta.json"
  expect "${name}: SHA256SUMS verifies" bash -c "cd '${case_dir}' && sha256sum -c SHA256SUMS"
  if [[ -n "${err}" ]]; then
    expect "${name}: failing rows carry error_code ${err}, empty provider_signal" bash -c "cat '${case_dir}'/requests-w*.tsv | awk -F'\t' -v e='${err}' 'NR > 0 && \$1 != \"start_epoch_s\" && \$14 == e && \$16 == \"\" {n++} END {exit !(n >= 3)}'"
  fi
}

[[ -f "${client}" && -f "${stub}" && -f "${questions}" ]] || {
  echo "FAIL missing the client, the stub or the questions file"
  exit 1
}

stops "400 credit balance too low" abst400 provider-status-400
stops "429 enforced_spend_limit_reached (array)" abst429 provider-status-429
stops "429 (object shape)" abst429-object provider-status-429
stops "503 llm circuit breaker" dep503 llm-dependency-unavailable 503

continues "validation MODEL_FAILURE without status" validation MODEL_FAILURE
continues "refusal-shaped abstention" refusal MODEL_FAILURE
continues "MODEL_FAILURE with status 503" abst503 MODEL_FAILURE
continues "other reason naming status 400" other-reason-400 INSUFFICIENT_EVIDENCE
continues "normal answers only" normal ""

echo "passed ${pass}, failed ${fail}"
[[ "${fail}" -eq 0 ]]
