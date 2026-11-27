#!/usr/bin/env bash
# load-client.sh: a bounded closed-loop load client for POST /v1/query (experiments D and E). curl and the
# shell only. It records, per request, the start time, latency and HTTP status in raw files, and nothing else
# about the response except the answer status and the claim count. It never prints a response body or a
# credential.
#
# Usage:
#   load-tests/load-client.sh (--local http://127.0.0.1:PORT | --aws https://<api-id>.execute-api.<region>.amazonaws.com)
#       --concurrency N --duration SECONDS --max-requests M --out-dir DIR
#       [--questions-file FILE] [--retrieval-mode fused|graph|vector] [--request-mode sync|async]
#       [--constraints-json JSON] [--request-timeout SECONDS] [--stop-on-provider-limit N]
#
#   --stop-on-provider-limit N   (default 0 = off) stop the level cleanly when one client sees N CONSECUTIVE
#             responses that carry the model-provider-limit signal (see "Provider signal" below). The client
#             finishes the requests in flight, writes its raw files, stop-record.json and SHA256SUMS, and exits
#             10. 1 to 20.
#
#   --local   127.0.0.1 only (any other host is refused). No credentials. Allowed inside an agent session.
#   --aws     SigV4-signed like scripts/smoke-test.sh --aws: credentials come from `aws configure
#             export-credentials` for the active AWS_PROFILE and reach curl only through `-K -` on standard
#             input (a printf pipe), never on a command line, in output or in a file. Refused inside an agent
#             session (CLAUDECODE): a signed run is the human's, normally through scripts/run-experiment.sh.
#
# Bounds (all enforced): concurrency 1 to 100 and at most SC_MAX_CONCURRENCY when that is set; duration 1 to 900
# seconds; max requests N to 5000 (at least one per client); request timeout 1 to 120 seconds (default 90). No
# new request starts after the duration, so the run lasts at most duration plus the request timeout. Each
# client sends its share of the max requests, one at a time.
#
# Questions: one per line in the questions file (blank lines and lines starting with # are skipped; default
# load-tests/questions-default.txt). Request i of client w uses question (i * concurrency + w) mod count, so
# every question is used evenly. Every request has its own Idempotency-Key, so none is replayed.
#
# Output: DIR must not exist; it is created and never overwritten. In it:
#   requests-w<k>.tsv   one file per client, header line first, then one line per request:
#                       start_epoch_s  start_utc  worker  seq  question_index  retrieval_mode  http_status
#                       curl_exit  time_total_s  time_connect_s  time_starttransfer_s  answer_status  claims
#                       error_code  provider_status  provider_signal
#                       (http_status 000 means curl failed; curl_exit is its exit code, 28 is a timeout;
#                       the last three columns were appended in phase 15: error_code is the API error code or
#                       the abstention reason, provider_status the HTTP status the model provider returned when
#                       the abstention message says so, provider_signal the classification below)
#   run-meta.json       settings, start and end times, number of requests recorded, stopped and stopReason
#                       (no URL, no credential).
#   stop-record.json    only when the client stopped on the provider-limit rule (see below).
#   SHA256SUMS          sha256 of the files above, written last (never overwritten).
# Provider signal. The model provider DOES tell the limit cases apart, but our API does not pass that on: the runtime
#   keeps only the HTTP status number of a refused model call, never the provider's message or error code. At the
#   provider (Anthropic API documentation, checked 2026-11-26): a usage limit you set returns HTTP 400 with a message
#   that starts "You have reached your specified API usage limits" (or "... workspace API usage limits"); an
#   exhausted prepaid balance returns HTTP 400 "Your credit balance is too low ..."; the tier cap and the ramp limit
#   return HTTP 429 with error.details.error_code enforced_spend_limit_reached or ramp_limit_exceeded. So the client
#   counts by status number only (400, 401, 402, 403, 429): it cannot tell which of those cases it saw, and it also
#   counts a 400 for another malformed request. Counting the status alone is on purpose: the runtime stores no
#   message text, and the stop must work without it. The human's prepaid balance (auto-reload off) is the hard cap
#   on model spend, and its exhaustion returns the counted 400.
#   A refused or rate-limited model call (the SDK has already retried 429 and 5xx) reaches the client as HTTP 200 with
#   an abstention MODEL_FAILURE whose message holds "model call failed (status N)" (Llm.scala:148 and :65,
#   Types.scala:101-106, Runtime.scala:396-398); after 5 consecutive failures the service's llm circuit breaker
#   opens and the answer is 503 DEPENDENCY_UNAVAILABLE with the message "the llm dependency is unavailable"
#   (Resilience.scala:263, HttpLayer.scala:41-44; breaker threshold 5, scholarchain-defaults.conf:256). The
#   client sets provider_signal to provider-status-N (N in 400, 401, 402, 403, 429) or llm-dependency-unavailable.
#   That is the closest signal, not proof of a spend limit. A MODEL_FAILURE without a status (validation failure,
#   or a provider refusal, which is HTTP 200 with stop_reason refusal) and any other status (500, 503, 529) is not
#   counted. Only the status number is recorded, never the message. Offline test of this rule, with the 400, 429 and
#   503 cases and the cases that must not stop: load-tests/tests/test-provider-limit-stop.sh.
# Derived tables: load-tests/summarize-load.sh DIR (reproducible from the raw files; it writes nothing).
# Exit codes: 0 finished (individual request failures are recorded, not hidden, and do not fail the run);
#   10 stopped cleanly on the provider-limit rule (a recorded result, not a failure; the caller decides);
#   1 the client could not run; 2 refused; 3 bad usage.
# Rollback: none; it writes only DIR.

set -euo pipefail

die() {
  printf 'RESULT: FAIL %s\n' "$1" >&2
  exit "${2:-1}"
}
refuse() {
  printf 'RESULT: REFUSED %s\n' "$1" >&2
  exit 2
}
usage_error() {
  printf 'RESULT: FAIL usage: %s\n' "$1" >&2
  exit 3
}

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
mode=""
base_url=""
concurrency=""
duration=""
max_requests=""
out_dir=""
questions_file="${root}/load-tests/questions-default.txt"
retrieval=""
request_mode="sync"
constraints="null"
request_timeout=90
stop_limit=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --local | --aws)
      [[ $# -ge 2 ]] || usage_error "$1 needs a URL"
      [[ -z "${mode}" ]] || usage_error "give exactly one of --local and --aws"
      mode="${1#--}"
      base_url="$2"
      shift 2
      ;;
    --concurrency)
      [[ $# -ge 2 ]] || usage_error "--concurrency needs a value"
      concurrency="$2"
      shift 2
      ;;
    --duration)
      [[ $# -ge 2 ]] || usage_error "--duration needs a value"
      duration="$2"
      shift 2
      ;;
    --max-requests)
      [[ $# -ge 2 ]] || usage_error "--max-requests needs a value"
      max_requests="$2"
      shift 2
      ;;
    --out-dir)
      [[ $# -ge 2 ]] || usage_error "--out-dir needs a value"
      out_dir="$2"
      shift 2
      ;;
    --questions-file)
      [[ $# -ge 2 ]] || usage_error "--questions-file needs a value"
      questions_file="$2"
      shift 2
      ;;
    --retrieval-mode)
      [[ $# -ge 2 ]] || usage_error "--retrieval-mode needs a value"
      retrieval="$2"
      shift 2
      ;;
    --request-mode)
      [[ $# -ge 2 ]] || usage_error "--request-mode needs a value"
      request_mode="$2"
      shift 2
      ;;
    --constraints-json)
      [[ $# -ge 2 ]] || usage_error "--constraints-json needs a value"
      constraints="$2"
      shift 2
      ;;
    --request-timeout)
      [[ $# -ge 2 ]] || usage_error "--request-timeout needs a value"
      request_timeout="$2"
      shift 2
      ;;
    --stop-on-provider-limit)
      [[ $# -ge 2 ]] || usage_error "--stop-on-provider-limit needs a value"
      stop_limit="$2"
      shift 2
      ;;
    -h | --help)
      sed -n '2,/^$/p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
      exit 0
      ;;
    *) usage_error "unknown argument: $1" ;;
  esac
done

command -v curl > /dev/null 2>&1 || refuse "required tool not found: curl"
command -v jq > /dev/null 2>&1 || refuse "required tool not found: jq"
[[ -n "${mode}" ]] || usage_error "one of --local URL and --aws URL is required"
[[ "${concurrency}" =~ ^[0-9]+$ && "${concurrency}" -ge 1 && "${concurrency}" -le 100 ]] || usage_error "--concurrency must be 1 to 100"
[[ "${duration}" =~ ^[0-9]+$ && "${duration}" -ge 1 && "${duration}" -le 900 ]] || usage_error "--duration must be 1 to 900 seconds"
[[ "${max_requests}" =~ ^[0-9]+$ && "${max_requests}" -ge 1 && "${max_requests}" -le 5000 ]] || usage_error "--max-requests must be 1 to 5000"
[[ "${max_requests}" -ge "${concurrency}" ]] || usage_error "--max-requests must be at least --concurrency (one request per client)"
[[ "${stop_limit}" =~ ^[0-9]+$ && "${stop_limit}" -le 20 ]] || usage_error "--stop-on-provider-limit must be 0 (off) to 20"
[[ "${request_timeout}" =~ ^[0-9]+$ && "${request_timeout}" -ge 1 && "${request_timeout}" -le 120 ]] || usage_error "--request-timeout must be 1 to 120 seconds"
[[ -n "${out_dir}" ]] || usage_error "--out-dir is required"
case "${request_mode}" in sync | async) ;; *) usage_error "--request-mode must be sync or async" ;; esac
case "${retrieval}" in "" | fused | graph | vector) ;; *) usage_error "--retrieval-mode must be fused, graph or vector" ;; esac
jq . > /dev/null 2>&1 <<< "${constraints}" || usage_error "--constraints-json is not valid JSON"
if [[ -n "${SC_MAX_CONCURRENCY:-}" ]]; then
  [[ "${SC_MAX_CONCURRENCY}" =~ ^[0-9]+$ ]] || refuse "SC_MAX_CONCURRENCY is not an integer"
  [[ "${concurrency}" -le "${SC_MAX_CONCURRENCY}" ]] || refuse "--concurrency ${concurrency} exceeds the manifest's maxConcurrency ${SC_MAX_CONCURRENCY}"
fi
[[ -f "${questions_file}" ]] || refuse "questions file not found: ${questions_file}"
mapfile -t questions < <(grep -v -E '^[[:space:]]*(#|$)' "${questions_file}" | cut -c1-500)
[[ "${#questions[@]}" -gt 0 ]] || refuse "the questions file holds no question"
nq="${#questions[@]}"

sigv4_region=""
case "${mode}" in
  local)
    re_local='^http://127\.0\.0\.1:[0-9]{1,5}$'
    [[ "${base_url}" =~ ${re_local} ]] || refuse "--local accepts only http://127.0.0.1:PORT"
    ;;
  aws)
    [[ -z "${CLAUDECODE:-}" ]] || refuse "--aws sends signed requests to AWS: run it in a plain shell, not inside an agent session"
    re_aws='^https://[a-z0-9]+\.execute-api\.([a-z0-9-]+)\.amazonaws\.com$'
    [[ "${base_url}" =~ ${re_aws} ]] || refuse "--aws accepts only https://<api-id>.execute-api.<region>.amazonaws.com"
    sigv4_region="${BASH_REMATCH[1]}"
    command -v aws > /dev/null 2>&1 || refuse "required tool not found: aws"
    [[ -n "${AWS_PROFILE:-}" ]] || refuse "AWS_PROFILE is not set: --aws needs a profile with execute-api:Invoke on this API"
    ;;
esac

[[ ! -e "${out_dir}" ]] || refuse "the output folder already exists: raw results are never overwritten"
[[ -d "$(dirname "${out_dir}")" ]] || refuse "the parent of the output folder does not exist"
mkdir "${out_dir}" || die "cannot create the output folder"

work="$(mktemp -d)"
pids=()
cleanup() {
  local p
  for p in "${pids[@]:-}"; do
    [[ -z "${p}" ]] || kill "${p}" 2> /dev/null || true
  done
  rm -rf "${work}"
}
trap cleanup EXIT

# Credentials for --aws: curl config lines held only in this shell's memory (never exported), handed to curl
# on standard input (`-K -`) through a pipe from printf, a builtin, so no process lists them.
creds_conf=""
if [[ "${mode}" == "aws" ]]; then
  creds_json="$(timeout 30 aws --cli-read-timeout 20 --cli-connect-timeout 10 configure export-credentials --format process 2> /dev/null)" \
    || refuse "could not export credentials for the active profile"
  creds_conf="$(jq -r '"user = \"\(.AccessKeyId):\(.SecretAccessKey)\"", (if (.SessionToken // "") != "" then "header = \"x-amz-security-token: \(.SessionToken)\"" else empty end)' <<< "${creds_json}")" \
    || refuse "the exported credentials were not in the expected form"
  unset creds_json
  [[ -n "${creds_conf}" ]] || refuse "no credentials were exported"
fi

run_tag="$(date -u +%Y%m%dT%H%M%S)-$$"
start_epoch="$(date +%s)"
start_utc="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
end_epoch=$((start_epoch + duration))
header=$'start_epoch_s\tstart_utc\tworker\tseq\tquestion_index\tretrieval_mode\thttp_status\tcurl_exit\ttime_total_s\ttime_connect_s\ttime_starttransfer_s\tanswer_status\tclaims\terror_code\tprovider_status\tprovider_signal'

# worker ID QUOTA: one client. Sends QUOTA requests one after another, or fewer when the duration ends.
worker() {
  local id="$1" quota="$2" k=0 qi body resp out req_start req_utc idem fields curl_rc extra
  local a_status a_claims err_code prov_status llm_dep signal consecutive=0
  local tsv="${out_dir}/requests-w${id}.tsv"
  body="${work}/body-w${id}"
  resp="${work}/resp-w${id}"
  (
    set -o noclobber
    printf '%s\n' "${header}" > "${tsv}"
  )
  while [[ "${k}" -lt "${quota}" && "$(date +%s)" -lt "${end_epoch}" && ! -e "${work}/stop" ]]; do
    qi=$(((k * concurrency + id) % nq))
    jq -n --arg q "${questions[${qi}]}" --arg m "${request_mode}" --arg r "${retrieval}" --argjson c "${constraints}" \
      '{question: $q, mode: $m} + (if $r != "" then {retrievalMode: $r} else {} end) + (if $c != null then {constraints: $c} else {} end)' > "${body}"
    idem="load-${run_tag}-w${id}-${k}"
    local args=(-s --max-time "${request_timeout}" --connect-timeout 10 -X POST -H 'Content-Type: application/json'
      -H "Idempotency-Key: ${idem}" --data-binary "@${body}" -o "${resp}"
      -w '%{http_code}\t%{time_total}\t%{time_connect}\t%{time_starttransfer}')
    req_start="$(date +%s.%N)"
    req_utc="$(date -u +%Y-%m-%dT%H:%M:%S.%3NZ)"
    curl_rc=0
    if [[ "${mode}" == "aws" ]]; then
      fields="$(printf '%s\n' "${creds_conf}" | curl "${args[@]}" --aws-sigv4 "aws:amz:${sigv4_region}:execute-api" -K - "${base_url}/v1/query" 2> /dev/null)" || curl_rc=$?
    else
      fields="$(curl "${args[@]}" "${base_url}/v1/query" 2> /dev/null)" || curl_rc=$?
    fi
    [[ -n "${fields}" ]] || fields=$'000\t0\t0\t0'
    a_status=""
    a_claims=0
    err_code=""
    prov_status=""
    llm_dep="no"
    if [[ -s "${resp}" ]]; then
      # answer status, claim count, error code or abstention reason, provider status (from the abstention message
      # "model call failed (status N)"), and whether the 503 names the llm dependency, joined with "|" (a tab
      # would collapse empty fields in read). The message text itself is never kept. An Option is an array in the
      # answer JSON, so the abstention is read both ways.
      extra="$(jq -r 'def ab: (.answer.abstention // null) | if type == "array" then (.[0] // null) else . end;
        def msg: ((ab | .message?) // .answer.answerText? // .error.message? // "");
        [(.answer.answerStatus // .state // ""), ((.answer.claims // []) | length),
         (.error.code? // (ab | .reason? // "") // ""),
         ((try (msg | capture("model call failed \\(status (?<s>[0-9]+)\\)") | .s) catch "") // ""),
         (if ((.error.code? // "") == "DEPENDENCY_UNAVAILABLE") and ((.error.message? // "") | test("the llm dependency")) then "yes" else "no" end)] | map(tostring) | join("|")' "${resp}" 2> /dev/null)" || extra=""
      if [[ -n "${extra}" ]]; then
        IFS='|' read -r a_status a_claims err_code prov_status llm_dep <<< "${extra}" || true
      fi
    fi
    rm -f "${resp}"
    signal=""
    if [[ "${llm_dep}" == "yes" ]]; then
      signal="llm-dependency-unavailable"
    elif [[ "${err_code}" == "MODEL_FAILURE" && "${prov_status}" =~ ^(400|401|402|403|429)$ ]]; then
      signal="provider-status-${prov_status}"
    fi
    extra="$(printf '%s\t%s\t%s\t%s\t%s' "${a_status}" "${a_claims:-0}" "${err_code}" "${prov_status}" "${signal}")"
    # the provider-limit rule: N consecutive signals in this client raise the stop flag for every client
    if [[ -n "${signal}" ]]; then
      consecutive=$((consecutive + 1))
      if [[ "${stop_limit}" -gt 0 && "${consecutive}" -ge "${stop_limit}" && ! -e "${work}/stop" ]]; then
        printf '%s\t%s\t%s\t%s\n' "${req_utc}" "${id}" "${k}" "${signal}" > "${work}/stop-info" 2> /dev/null || true
        : > "${work}/stop"
      fi
    else
      consecutive=0
    fi
    out="$(printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s' "${req_start}" "${req_utc}" "${id}" "${k}" "${qi}" "${retrieval:-default}" "${fields%%$'\t'*}" "${curl_rc}" "${fields#*$'\t'}")"
    printf '%s\t%s\n' "${out}" "${extra}" >> "${tsv}"
    k=$((k + 1))
  done
}

base=$((max_requests / concurrency))
rem=$((max_requests % concurrency))
for ((w = 0; w < concurrency; w++)); do
  quota="${base}"
  [[ "${w}" -ge "${rem}" ]] || quota=$((base + 1))
  worker "${w}" "${quota}" &
  pids+=("$!")
done
for p in "${pids[@]}"; do
  wait "${p}" || true
done
pids=()

end_utc="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
recorded="$(cat "${out_dir}"/requests-w*.tsv | grep -c -v '^start_epoch_s' || true)"
signals="$(cat "${out_dir}"/requests-w*.tsv | awk -F'\t' '$1 != "start_epoch_s" && $16 != "" {c++} END {print c + 0}')"
stopped=false
if [[ -e "${work}/stop" ]]; then
  stopped=true
  first_utc=""
  first_worker=0
  first_seq=0
  first_signal=""
  if [[ -s "${work}/stop-info" ]]; then
    IFS=$'\t' read -r first_utc first_worker first_seq first_signal < "${work}/stop-info" || true
  fi
  (
    set -o noclobber
    jq -n --arg r "model provider limit" --argjson th "${stop_limit}" --arg fu "${first_utc}" --argjson fw "${first_worker:-0}" \
      --argjson fs "${first_seq:-0}" --arg fsig "${first_signal}" --argjson n "${recorded}" --argjson sg "${signals}" \
      --argjson c "${concurrency}" --arg e "${end_utc}" --arg exp "${SC_EXPERIMENT_ID:-}" \
      '{schema: "load-stop-record@1", experimentId: $exp, reason: $r,
        rule: "stopped when one client saw N consecutive responses with the provider signal",
        consecutiveThreshold: $th, triggeredAtUtc: $fu, triggeredByClient: $fw, triggeredAtRequestIndex: $fs,
        signal: $fsig, concurrency: $c, requestsRecorded: $n, requestsWithSignal: $sg, endedUtc: $e,
        note: "The provider distinguishes the limit cases (400 usage limit or credit balance too low; 429 enforced_spend_limit_reached or ramp_limit_exceeded) but the API keeps only the status number, so the client counts the status alone and the signal is the closest one, not proof (abstention MODEL_FAILURE with a provider status 400/401/402/403/429, or 503 DEPENDENCY_UNAVAILABLE naming the llm dependency). A stop is a recorded result, not a failure."}' > "${out_dir}/stop-record.json"
  )
fi
(
  set -o noclobber
  jq -n --arg mode "${mode}" --argjson c "${concurrency}" --argjson d "${duration}" --argjson m "${max_requests}" \
    --argjson t "${request_timeout}" --arg rm "${request_mode}" --arg r "${retrieval:-default}" --arg qf "$(basename "${questions_file}")" \
    --argjson nq "${nq}" --arg s "${start_utc}" --arg e "${end_utc}" --argjson n "${recorded}" --arg reg "${sigv4_region}" \
    --arg cm "${SC_COMMIT:-}" --arg exp "${SC_EXPERIMENT_ID:-}" --argjson sl "${stop_limit}" --argjson st "${stopped}" \
    --argjson sg "${signals}" \
    '{schema: "load-run-meta@1", experimentId: $exp, commit: $cm, mode: $mode, sigv4Region: $reg, concurrency: $c, durationSeconds: $d,
      maxRequests: $m, requestTimeoutSeconds: $t, requestMode: $rm, retrievalMode: $r, questionsFile: $qf, questionCount: $nq,
      startedUtc: $s, endedUtc: $e, requestsRecorded: $n, stopOnProviderLimit: $sl, requestsWithProviderSignal: $sg,
      stopped: $st, stopReason: (if $st then "model provider limit" else null end)}' > "${out_dir}/run-meta.json"
)
chmod a-w "${out_dir}"/requests-w*.tsv "${out_dir}/run-meta.json"
[[ ! -e "${out_dir}/stop-record.json" ]] || chmod a-w "${out_dir}/stop-record.json"
(
  set -o noclobber
  cd "${out_dir}"
  sumfiles=(requests-w*.tsv run-meta.json)
  [[ ! -e stop-record.json ]] || sumfiles+=(stop-record.json)
  sha256sum "${sumfiles[@]}" > SHA256SUMS
)
chmod a-w "${out_dir}/SHA256SUMS"
if [[ "${stopped}" == "true" ]]; then
  echo "LOAD-CLIENT stopped on the rule (model provider limit): ${recorded} request(s) recorded, ${signals} with the signal, concurrency ${concurrency}, mode ${mode}"
  exit 10
fi
echo "LOAD-CLIENT finished: ${recorded} request(s) recorded, concurrency ${concurrency}, mode ${mode}"
