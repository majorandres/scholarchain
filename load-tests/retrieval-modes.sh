#!/usr/bin/env bash
# retrieval-modes.sh: the runner of experiment E (graph-only, vector-only and fused retrieval). HUMAN USE ONLY,
# through scripts/run-experiment.sh. For each mode it sends the same questions, REPEATS times each, as signed
# POST /v1/query requests with the optional body field retrievalMode set to that mode, at the manifest's
# concurrency. It changes no infrastructure. OpenSearch is not implemented, so there is no fourth mode.
#
# Usage (as the manifest's runner array):
#   load-tests/retrieval-modes.sh --modes fused,graph,vector --questions-file FILE --repeats N --concurrency C
#                                 [--request-timeout 90] [--stop-on-provider-limit N]
#
# --stop-on-provider-limit N (default 0 = off; 1 to 20) is passed to every load-client.sh call, as in D (load-tests/query-load.sh).
# When one client sees N consecutive responses with the model-provider-limit signal (an abstention MODEL_FAILURE with provider
# status 400, 401, 402, 403 or 429, or 503 DEPENDENCY_UNAVAILABLE naming the llm dependency), that mode stops cleanly (client
# exit 10; its raw files, stop-record.json and SHA256SUMS are written), the remaining modes are NOT started, and the runner
# writes metrics/stop-record.json (retrieval-modes-stop@1: stoppedAtMode, modesRun, modesSkipped) and exits 0, the same as D:
# a recorded result, not a crash. The mode loop is in load-tests/modes-loop.sh (tested by load-tests/tests/).
#
# Raw files under $SC_RUN_DIR/metrics (each created once): context.json and one folder per mode,
# load-<mode>/ (requests-w*.tsv with start time, latency, HTTP status, answer status and claim count per
# request, and run-meta.json), from load-tests/load-client.sh --aws. The modes run one after another, in the order
# given, so they do not compete for the model provider's rate limit.
# Derived tables: load-tests/summarize-load.sh <run folder>/metrics/load-*.
# Per-request requests = (non-blank, non-comment lines of the questions file) x REPEATS, at most 5000.
#
# Required environment (names only): AWS_PROFILE (scholarchain), SCHOLARCHAIN_STATE_BUCKET, SCHOLARCHAIN_API_URL.
# Exit codes: 0 every mode ran, or the run stopped on the provider-limit rule (a recorded result); 1 a mode failed to run (request errors are results, not failures); 2 refused;
#   3 bad usage.
# Rollback: none.

set -euo pipefail

# shellcheck source=experiments/runners/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/../experiments/runners/lib.sh"

modes_arg=""
questions_file=""
repeats=""
concurrency=""
request_timeout=90
stop_limit=0
while [[ $# -gt 0 ]]; do
  case "$1" in
    --modes)
      [[ $# -ge 2 ]] || sc_usage_error "--modes needs a value"
      modes_arg="$2"
      shift 2
      ;;
    --questions-file)
      [[ $# -ge 2 ]] || sc_usage_error "--questions-file needs a value"
      questions_file="$2"
      shift 2
      ;;
    --repeats)
      [[ $# -ge 2 ]] || sc_usage_error "--repeats needs a value"
      repeats="$2"
      shift 2
      ;;
    --concurrency)
      [[ $# -ge 2 ]] || sc_usage_error "--concurrency needs a value"
      concurrency="$2"
      shift 2
      ;;
    --request-timeout)
      [[ $# -ge 2 ]] || sc_usage_error "--request-timeout needs a value"
      request_timeout="$2"
      shift 2
      ;;
    --stop-on-provider-limit)
      [[ $# -ge 2 ]] || sc_usage_error "--stop-on-provider-limit needs a value"
      stop_limit="$2"
      shift 2
      ;;
    *) sc_usage_error "unknown argument: $1" ;;
  esac
done
[[ "${modes_arg}" =~ ^(fused|graph|vector)(,(fused|graph|vector))*$ ]] || sc_usage_error "--modes must be a comma-separated list of fused, graph, vector"
[[ "${repeats}" =~ ^[1-9][0-9]*$ ]] || sc_usage_error "--repeats must be a positive integer"
[[ "${concurrency}" =~ ^[1-9][0-9]*$ ]] || sc_usage_error "--concurrency must be a positive integer"
[[ "${request_timeout}" =~ ^[0-9]+$ ]] || sc_usage_error "--request-timeout must be an integer"
[[ "${stop_limit}" =~ ^[0-9]+$ && "${stop_limit}" -le 20 ]] || sc_usage_error "--stop-on-provider-limit must be 0 (off) to 20"
[[ -n "${questions_file}" ]] || sc_usage_error "--questions-file is required"
IFS=',' read -r -a modes <<< "${modes_arg}"

exp_init
sc_need_tool aws curl
[[ "${concurrency}" -le "${SC_MAX_CONCURRENCY}" ]] || sc_refuse "--concurrency ${concurrency} exceeds the manifest's maxConcurrency ${SC_MAX_CONCURRENCY}"
case "${questions_file}" in
  load-tests/* | experiments/*) ;;
  *) sc_refuse "the questions file must be a tracked file under load-tests/ or experiments/" ;;
esac
[[ "${questions_file}" != *..* ]] || sc_refuse "the questions file must not contain .."
qpath="${exp_repo_root}/${questions_file}"
[[ -f "${qpath}" ]] || sc_refuse "questions file not found: ${questions_file}"
git -C "${exp_repo_root}" ls-files --error-unmatch -- "${questions_file}" > /dev/null 2>&1 || sc_refuse "the questions file is not tracked by Git"
nq="$(grep -c -v -E '^[[:space:]]*(#|$)' "${qpath}" || true)"
[[ "${nq}" -gt 0 ]] || sc_refuse "the questions file holds no question"
per_mode=$((nq * repeats))
[[ "${per_mode}" -le 5000 && "${per_mode}" -ge "${concurrency}" ]] || sc_refuse "${per_mode} requests per mode is outside the client's bounds"
api_url="${SCHOLARCHAIN_API_URL:-}"
exp_need_var SCHOLARCHAIN_API_URL "${api_url}"
# The duration bound per mode: enough for the requests at the observed 15 to 34 s per answer, within the cap.
mode_seconds=$(((per_mode + concurrency - 1) * (request_timeout + 1) / concurrency))
[[ "${mode_seconds}" -le 900 ]] || mode_seconds=900
need=$((${#modes[@]} * (mode_seconds + request_timeout + 30) + 300))
[[ "${need}" -le "${SC_DURATION_CAP_SECONDS}" ]] || sc_refuse "the modes could need ${need}s in the worst case, above the duration cap ${SC_DURATION_CAP_SECONDS}s"

sc_step "1/2 context" "run settings"
exp_context "$(jq -cn --arg m "${modes_arg}" --arg q "${questions_file}" --argjson nq "${nq}" --argjson r "${repeats}" --argjson c "${concurrency}" \
  '{experiment: "retrieval-modes", modes: $m, questionsFile: $q, questionCount: $nq, repeats: $r, concurrency: $c}')"

sc_step "2/2 modes" "${modes_arg}: ${per_mode} requests each, concurrency ${concurrency}"
# shellcheck source=load-tests/modes-loop.sh
source "$(dirname "${BASH_SOURCE[0]}")/modes-loop.sh"
rm_run_modes --aws "${api_url}" "${concurrency}" "${mode_seconds}" "${per_mode}" "${request_timeout}" "${stop_limit}" "${qpath}"

[[ "${rm_failed}" -eq 0 ]] || sc_fail "a mode did not run completely (recorded; raw results stay)"
if [[ "${rm_stopped}" -eq 1 ]]; then
  sc_pass "experiment ${SC_EXPERIMENT_ID}: stopped on the provider-limit rule (model provider limit), a recorded result; see metrics/stop-record.json"
else
  sc_pass "experiment ${SC_EXPERIMENT_ID}: ${#modes[@]} modes run"
fi
