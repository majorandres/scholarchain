# shellcheck shell=bash
# shellcheck disable=SC2154  # modes, exp_started_epoch and exp_repo_root come from the sourcing script and lib.sh
# shellcheck disable=SC2034  # rm_failed and rm_stopped are the result variables the sourcing script reads
# modes-loop.sh: the mode loop of experiment E (load-tests/retrieval-modes.sh). Sourced, never run. It is a separate file so
# that load-tests/tests/test-retrieval-modes-stop.sh can run it against the loopback stub with --local: retrieval-modes.sh
# itself needs exp_init (which refuses inside an agent session) and a signed --aws target.
#
# Needs lib.sh's helpers (exp_put, sc_utc_now) and these variables: SC_RUN_DIR (with metrics/), exp_started_epoch,
# SC_DURATION_CAP_SECONDS, exp_repo_root, and the array `modes`.
#
# rm_run_modes TARGET_FLAG TARGET_URL CONCURRENCY MODE_SECONDS PER_MODE REQUEST_TIMEOUT STOP_LIMIT QUESTIONS_PATH
#   TARGET_FLAG is --aws (the runner) or --local (the test). For each mode in order it runs load-client.sh into
#   metrics/load-<mode>. Results: rm_failed=1 when a mode could not run, did not start before the duration cap, or the
#   client exited with anything but 0 or 10; rm_stopped=1 when a client exited 10 (the provider-limit rule, a recorded
#   result like D's): the remaining modes are skipped, and metrics/stop-record.json (retrieval-modes-stop@1) records the
#   mode that stopped, the modes that ran, and the modes skipped.
rm_run_modes() {
  local flag="$1" url="$2" conc="$3" secs="$4" per="$5" rto="$6" stop_limit="$7" qpath="$8"
  local i m rc end_by ran="" skipped
  rm_failed=0
  rm_stopped=0
  for i in "${!modes[@]}"; do
    m="${modes[${i}]}"
    end_by=$(($(date +%s) + secs))
    if [[ "${end_by}" -gt $((exp_started_epoch + SC_DURATION_CAP_SECONDS)) ]]; then
      echo "mode ${m}: not started, the duration cap would pass (recorded here, not hidden)" >&2
      rm_failed=1
      continue
    fi
    rc=0
    bash "${exp_repo_root}/load-tests/load-client.sh" "${flag}" "${url}" --concurrency "${conc}" --duration "${secs}" \
      --max-requests "${per}" --request-timeout "${rto}" --stop-on-provider-limit "${stop_limit}" --questions-file "${qpath}" \
      --retrieval-mode "${m}" --out-dir "${SC_RUN_DIR}/metrics/load-${m}" || rc=$?
    ran="${ran:+${ran},}${m}"
    if [[ "${rc}" -eq 10 ]]; then
      skipped="$(printf '%s\n' "${modes[@]:$((i + 1))}" | paste -sd, -)"
      jq -n --arg r "model provider limit" --arg at "${m}" --arg ran "${ran}" --arg sk "${skipped}" --argjson th "${stop_limit}" --arg t "$(sc_utc_now)" \
        '{schema: "retrieval-modes-stop@1", reason: $r, stoppedAtMode: $at, modesRun: ($ran | split(",") | map(select(. != ""))),
          modesSkipped: ($sk | split(",") | map(select(. != ""))), consecutiveThreshold: $th, recordedUtc: $t,
          note: "A recorded result, not a failure. The mode folder load-<mode>/ holds the client stop-record.json; the stopped mode is incomplete and the skipped modes have no folder."}' | exp_put stop-record.json
      echo "mode ${m}: stopped on the provider-limit rule (model provider limit); modes skipped: ${skipped:-none}. A recorded result." >&2
      rm_stopped=1
      break
    fi
    if [[ "${rc}" -ne 0 ]]; then
      echo "mode ${m}: the client exited ${rc} (recorded in the runner log)" >&2
      rm_failed=1
    fi
  done
}
