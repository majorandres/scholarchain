#!/usr/bin/env bash
# Offline test of the mode loop of experiment E (load-tests/modes-loop.sh, the loop that load-tests/retrieval-modes.sh runs):
# the clean stop on the provider-limit rule, the skipped modes and their record, and a normal run of all three modes.
# It runs against the loopback stub (load-tests/tests/stub-query-server.py, 127.0.0.1 only) through load-client.sh --local.
# No AWS call, no credential.
#
# Why not retrieval-modes.sh itself: it calls exp_init, which refuses inside an agent session (CLAUDECODE) and needs the
# human-write setup of run-experiment.sh, and it targets the signed --aws endpoint. So the loop is a sourced file, and this
# test sources it with --local. The few lines of retrieval-modes.sh around it (argument checks, the exit message) are not
# executed here: bash -n and shellcheck cover them, and the first real run is the evidence.
#
# Run: bash load-tests/tests/test-retrieval-modes-stop.sh   (exit 0 when every case passes)
set -uo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
stub="${root}/load-tests/tests/stub-query-server.py"
questions="${root}/load-tests/questions-fixture.txt"
work="$(mktemp -d)"
stub_pid=""
cleanup() {
  [[ -z "${stub_pid}" ]] || kill "${stub_pid}" 2> /dev/null || true
  rm -rf "${work}"
}
trap cleanup EXIT

# shellcheck source=experiments/runners/lib.sh
source "${root}/experiments/runners/lib.sh"
# shellcheck source=load-tests/modes-loop.sh
source "${root}/load-tests/modes-loop.sh"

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
expect() { # NAME COMMAND...
  local name="$1"
  shift
  if "$@" > /dev/null 2>&1; then ok "${name}"; else bad "${name}"; fi
}

per_mode=12
SC_DURATION_CAP_SECONDS=3600
export SC_RUN_DIR
# run_loop NAME STUB_MODE FROM_K: starts the stub, runs rm_run_modes for fused,graph,vector, sets SC_RUN_DIR to the run folder.
run_loop() {
  local name="$1" smode="$2" from_k="$3" port
  SC_RUN_DIR="${work}/${name}"
  mkdir -p "${SC_RUN_DIR}/metrics"
  rm -f "${work}/port"
  python3 -B -I "${stub}" "${work}/port" "${smode}" "${from_k}" 90 &
  stub_pid=$!
  for _ in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20; do
    [[ -s "${work}/port" ]] && break
    sleep 0.25
  done
  port="$(tr -d '[:space:]' < "${work}/port" 2> /dev/null)"
  [[ "${port}" =~ ^[0-9]+$ ]] || {
    bad "${name}: the stub did not start"
    return 1
  }
  modes=(fused graph vector)
  exp_started_epoch="$(date +%s)"
  rm_run_modes --local "http://127.0.0.1:${port}" 2 30 "${per_mode}" 10 3 "${questions}" > "${work}/${name}.out" 2> "${work}/${name}.err"
  kill "${stub_pid}" 2> /dev/null || true
  wait "${stub_pid}" 2> /dev/null || true
  stub_pid=""
}
m() { echo "${SC_RUN_DIR}/metrics/$1"; }

[[ -f "${stub}" && -f "${questions}" ]] || {
  echo "FAIL missing the stub or the questions file"
  exit 1
}

# 1. status-400 abstentions from the 3rd request on: the first mode (fused) stops, graph and vector are skipped.
run_loop stop-first abst400 2
if [[ "${rm_stopped}" -eq 1 && "${rm_failed}" -eq 0 ]]; then ok "stop in the first mode: rm_stopped 1, rm_failed 0"; else bad "stop in the first mode: rm_stopped ${rm_stopped}, rm_failed ${rm_failed}"; fi
expect "  ... load-fused has the client stop-record.json, SHA256SUMS verifies" bash -c "jq -e '.stopped == true' '$(m load-fused/run-meta.json)' && [[ -s '$(m load-fused/stop-record.json)' ]] && cd '$(m load-fused)' && sha256sum -c SHA256SUMS"
expect "  ... load-graph and load-vector were never started (no folder)" bash -c "[[ ! -e '$(m load-graph)' && ! -e '$(m load-vector)' ]]"
# shellcheck disable=SC2016
expect "  ... metrics/stop-record.json: stoppedAtMode fused, modesRun [fused], modesSkipped [graph,vector], threshold 3" jq -e '.schema == "retrieval-modes-stop@1" and .reason == "model provider limit" and .stoppedAtMode == "fused" and .modesRun == ["fused"] and .modesSkipped == ["graph","vector"] and .consecutiveThreshold == 3' "$(m stop-record.json)"
expect "  ... the runner log says a recorded result" grep -q 'modes skipped: graph,vector' "${work}/stop-first.err"

# 2. the stub is normal for the first 14 requests (all of fused and two of graph), then 400: graph stops, vector is skipped.
run_loop stop-middle abst400 14
if [[ "${rm_stopped}" -eq 1 && "${rm_failed}" -eq 0 ]]; then ok "stop in the second mode: rm_stopped 1, rm_failed 0"; else bad "stop in the second mode: rm_stopped ${rm_stopped}, rm_failed ${rm_failed}"; fi
expect "  ... fused completed (${per_mode} requests, not stopped); graph stopped; vector has no folder" bash -c "jq -e --argjson n ${per_mode} '.stopped == false and .requestsRecorded == \$n' '$(m load-fused/run-meta.json)' && jq -e '.stopped == true' '$(m load-graph/run-meta.json)' && [[ ! -e '$(m load-vector)' ]]"
# shellcheck disable=SC2016
expect "  ... metrics/stop-record.json: stoppedAtMode graph, modesRun [fused,graph], modesSkipped [vector]" jq -e '.stoppedAtMode == "graph" and .modesRun == ["fused","graph"] and .modesSkipped == ["vector"]' "$(m stop-record.json)"

# 3. a validation MODEL_FAILURE without a status is not a provider limit: all three modes complete.
run_loop no-signal validation 2
if [[ "${rm_stopped}" -eq 0 && "${rm_failed}" -eq 0 ]]; then ok "validation failures do not stop: rm_stopped 0, rm_failed 0"; else bad "validation failures: rm_stopped ${rm_stopped}, rm_failed ${rm_failed}"; fi
expect "  ... no stop-record.json" bash -c "[[ ! -e '$(m stop-record.json)' ]]"
for x in fused graph vector; do
  # shellcheck disable=SC2016
  expect "  ... load-${x} completed (${per_mode} requests, not stopped)" jq -e --argjson n "${per_mode}" '.stopped == false and .requestsRecorded == $n' "$(m load-${x}/run-meta.json)"
done

# 4. a normal run: all three modes complete, each with its folder, retrieval mode and request count, and no stop-record.json.
run_loop normal normal 0
if [[ "${rm_stopped}" -eq 0 && "${rm_failed}" -eq 0 ]]; then ok "normal run: rm_stopped 0, rm_failed 0"; else bad "normal run: rm_stopped ${rm_stopped}, rm_failed ${rm_failed}"; fi
for x in fused graph vector; do
  # shellcheck disable=SC2016
  expect "  ... load-${x}: ${per_mode} requests, retrievalMode ${x}, not stopped, SHA256SUMS verifies" bash -c "jq -e --arg x ${x} --argjson n ${per_mode} '.stopped == false and .requestsRecorded == \$n and .retrievalMode == \$x' '$(m load-${x}/run-meta.json)' && cd '$(m load-${x})' && sha256sum -c SHA256SUMS"
done
expect "  ... no stop-record.json in the run folder" bash -c "[[ ! -e '$(m stop-record.json)' ]]"

echo "passed ${pass}, failed ${fail}"
[[ "${fail}" -eq 0 ]]
