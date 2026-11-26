#!/usr/bin/env bash
# async-probe.sh: the HTTP side of experiment F-api (the api-task stop, L10). curl and the shell only. It sends
# a LIGHT ASYNC load to POST /v1/query, polls the jobs, samples /readyz, and replays idempotency keys. It never
# stops anything and makes no AWS call except the credential export for --aws. The ecs stop-task is the human's
# (experiments/runners/api-task-stop.sh prints the block). It never prints a response body or a credential.
#
# Usage:
#   load-tests/async-probe.sh (--local http://127.0.0.1:PORT | --aws https://<api-id>.execute-api.<region>.amazonaws.com)
#       --phase load|ready-loop|poll-loop|replay|ready-once --out-dir DIR [phase options]
#
#   --local   127.0.0.1 only, unsigned, allowed inside an agent session (for tests against a loopback stub).
#   --aws     SigV4-signed like load-client.sh (credentials only on curl's standard input); refused inside an
#             agent session (CLAUDECODE).
#
# Phases (each is one process; the runner starts them, some in the background):
#   load        --clients N (1 to 10) --interval S (1 to 60 s between a client's requests) --duration D (1 to
#               300 s) --max-requests M (1 to 200) [--questions-file F] [--request-timeout T (default 30)].
#               Each client sends async requests ({question, mode: async}) one at a time, each with its own
#               Idempotency-Key fapi-<tag>-w<client>-<k>. Creates DIR (must not exist). Writes
#               requests-w<k>.tsv: start_epoch_s start_utc worker seq question_index idempotency_key http_status
#               curl_exit time_total_s job_id query_id state error_code; and probe-meta.json (tag, settings).
#               Only IDs, states and codes are kept from a response, never its body.
#   ready-loop  --every S (2 to 60) --until-epoch E [--stop-file F]: GET /readyz every S seconds until E or until
#               F exists. Appends ready-samples.tsv: utc epoch http_status curl_exit time_total_s.
#   poll-loop   --every S --until-epoch E [--stop-file F] [--until-all-terminal]: every S seconds GET
#               /v1/jobs/<jobId> for every request that returned a job ID. Appends job-polls.tsv: utc job_id
#               http_status state stage error_code. A job that is still QUEUED or RUNNING long after its task
#               stopped reads as FAILED JOB_ABANDONED (services QueryService.job, stale after
#               services.jobs.staleAfterMs, 300000 ms by default). With --until-all-terminal the loop ends when
#               every polled job is SUCCEEDED or FAILED AND the load phase has finished (it writes
#               load-finished.txt in DIR when it ends), so a quiet moment between two requests cannot end it early.
#   replay      [--until-epoch E]: stops sending at E and writes a DEADLINE-REACHED row. Replays EVERY recorded request with the SAME key and the same body (rebuilt from the question
#               index) once. Appends replays.tsv: utc idempotency_key original_job_id http_status curl_exit
#               idempotent_replayed job_id state error_code same_job. A key whose original never reached the
#               service (a 503 or a connection error during the outage) may start a NEW job: that is recorded
#               as observed (the Phase 10 G3 known limit).
#   ready-once  one GET /readyz, prints the HTTP status code and exits 0 (or 1 on a curl failure).
#
# Output files other than the TSVs are the runner's. The TSV logs grow while the loops run; the runner makes
# them read-only and writes SHA256SUMS when everything has finished.
# Exit codes: 0 done; 1 could not run or a one-shot call failed; 2 refused; 3 bad usage.
# Rollback: none. It writes only DIR.

set -euo pipefail
export LC_ALL=C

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
phase=""
out_dir=""
clients=3
interval=5
duration=90
max_requests=60
every=5
until_epoch=""
stop_file=""
until_all_terminal="no"
questions_file="${root}/load-tests/questions-default.txt"
request_timeout=30

while [[ $# -gt 0 ]]; do
  case "$1" in
    --local | --aws)
      [[ $# -ge 2 ]] || usage_error "$1 needs a URL"
      [[ -z "${mode}" ]] || usage_error "give exactly one of --local and --aws"
      mode="${1#--}"
      base_url="$2"
      shift 2
      ;;
    --phase)
      [[ $# -ge 2 ]] || usage_error "--phase needs a value"
      phase="$2"
      shift 2
      ;;
    --out-dir)
      [[ $# -ge 2 ]] || usage_error "--out-dir needs a value"
      out_dir="$2"
      shift 2
      ;;
    --clients)
      [[ $# -ge 2 ]] || usage_error "--clients needs a value"
      clients="$2"
      shift 2
      ;;
    --interval)
      [[ $# -ge 2 ]] || usage_error "--interval needs a value"
      interval="$2"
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
    --every)
      [[ $# -ge 2 ]] || usage_error "--every needs a value"
      every="$2"
      shift 2
      ;;
    --until-epoch)
      [[ $# -ge 2 ]] || usage_error "--until-epoch needs a value"
      until_epoch="$2"
      shift 2
      ;;
    --stop-file)
      [[ $# -ge 2 ]] || usage_error "--stop-file needs a value"
      stop_file="$2"
      shift 2
      ;;
    --until-all-terminal)
      until_all_terminal="yes"
      shift
      ;;
    --questions-file)
      [[ $# -ge 2 ]] || usage_error "--questions-file needs a value"
      questions_file="$2"
      shift 2
      ;;
    --request-timeout)
      [[ $# -ge 2 ]] || usage_error "--request-timeout needs a value"
      request_timeout="$2"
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
case "${phase}" in
  load | ready-loop | poll-loop | replay | ready-once) ;;
  *) usage_error "--phase must be load, ready-loop, poll-loop, replay or ready-once" ;;
esac
[[ -n "${out_dir}" ]] || usage_error "--out-dir is required"
[[ "${request_timeout}" =~ ^[0-9]+$ && "${request_timeout}" -ge 1 && "${request_timeout}" -le 120 ]] || usage_error "--request-timeout must be 1 to 120"
case "${phase}" in
  load)
    [[ "${clients}" =~ ^[0-9]+$ && "${clients}" -ge 1 && "${clients}" -le 10 ]] || usage_error "--clients must be 1 to 10"
    [[ "${interval}" =~ ^[0-9]+$ && "${interval}" -ge 1 && "${interval}" -le 60 ]] || usage_error "--interval must be 1 to 60"
    [[ "${duration}" =~ ^[0-9]+$ && "${duration}" -ge 1 && "${duration}" -le 300 ]] || usage_error "--duration must be 1 to 300"
    [[ "${max_requests}" =~ ^[0-9]+$ && "${max_requests}" -ge "${clients}" && "${max_requests}" -le 200 ]] || usage_error "--max-requests must be at least --clients and at most 200"
    if [[ -n "${SC_MAX_CONCURRENCY:-}" ]]; then
      [[ "${SC_MAX_CONCURRENCY}" =~ ^[0-9]+$ ]] || refuse "SC_MAX_CONCURRENCY is not an integer"
      [[ "${clients}" -le "${SC_MAX_CONCURRENCY}" ]] || refuse "--clients ${clients} exceeds the manifest's maxConcurrency ${SC_MAX_CONCURRENCY}"
    fi
    [[ -f "${questions_file}" ]] || refuse "questions file not found: ${questions_file}"
    ;;
  ready-loop | poll-loop)
    [[ "${every}" =~ ^[0-9]+$ && "${every}" -ge 2 && "${every}" -le 60 ]] || usage_error "--every must be 2 to 60"
    [[ "${until_epoch}" =~ ^[0-9]+$ ]] || usage_error "--until-epoch must be an epoch second"
    ;;
  replay)
    [[ -z "${until_epoch}" || "${until_epoch}" =~ ^[0-9]+$ ]] || usage_error "--until-epoch must be an epoch second"
    ;;
esac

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

if [[ "${phase}" == "load" ]]; then
  [[ ! -e "${out_dir}" ]] || refuse "the output folder already exists: raw results are never overwritten"
  [[ -d "$(dirname "${out_dir}")" ]] || refuse "the parent of the output folder does not exist"
  mkdir "${out_dir}" || die "cannot create the output folder"
elif [[ "${phase}" != "ready-once" ]]; then
  [[ -d "${out_dir}" ]] || refuse "the output folder does not exist (run the load phase first): ${out_dir}"
fi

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

# Credentials for --aws: curl config lines held only in this shell's memory (never exported), handed to curl on
# standard input (-K -) through a pipe from printf, a builtin, so no process lists them.
creds_conf=""
if [[ "${mode}" == "aws" ]]; then
  creds_json="$(timeout 30 aws --cli-read-timeout 20 --cli-connect-timeout 10 configure export-credentials --format process 2> /dev/null)" \
    || refuse "could not export credentials for the active profile"
  creds_conf="$(jq -r '"user = \"\(.AccessKeyId):\(.SecretAccessKey)\"", (if (.SessionToken // "") != "" then "header = \"x-amz-security-token: \(.SessionToken)\"" else empty end)' <<< "${creds_json}")" \
    || refuse "the exported credentials were not in the expected form"
  unset creds_json
  [[ -n "${creds_conf}" ]] || refuse "no credentials were exported"
fi

# call METHOD PATH IDEM BODY_FILE RESP_FILE HDR_FILE: prints "http_code<TAB>time_total"; returns curl's exit code.
call() {
  local method="$1" path="$2" idem="$3" body="$4" resp="$5" hdr="$6"
  local args=(-s --max-time "${request_timeout}" --connect-timeout 10 -X "${method}" -o "${resp}" -D "${hdr}" -w '%{http_code}\t%{time_total}')
  [[ -z "${idem}" ]] || args+=(-H "Idempotency-Key: ${idem}")
  [[ -z "${body}" ]] || args+=(-H 'Content-Type: application/json' --data-binary "@${body}")
  if [[ "${mode}" == "aws" ]]; then
    printf '%s\n' "${creds_conf}" | curl "${args[@]}" --aws-sigv4 "aws:amz:${sigv4_region}:execute-api" -K - "${base_url}${path}" 2> /dev/null
  else
    curl "${args[@]}" "${base_url}${path}" 2> /dev/null
  fi
}

# fields RESP_FILE: "jobId|queryId|state|errorCode" from a response (IDs, a state and a code only).
fields() {
  [[ -s "$1" ]] || {
    printf '|||'
    return 0
  }
  jq -r '[(.jobId // ""), (.queryId // ""), (.state // ""), (.error.code // "")] | map(tostring) | join("|")' "$1" 2> /dev/null || printf '|||'
}

append_line() { # FILE LINE: one append, one write
  printf '%s\n' "$2" >> "$1"
}

new_log() { # FILE HEADER: create once
  (
    set -o noclobber
    printf '%s\n' "$2" > "$1"
  ) || die "raw results are never overwritten: $1"
}

mapfile -t questions < <(grep -v -E '^[[:space:]]*(#|$)' "${questions_file}" 2> /dev/null | cut -c1-500 || true)
nq="${#questions[@]}"

case "${phase}" in
  ready-once)
    rc=0
    out="$(call GET /readyz "" "" "${work}/r" "${work}/h")" || rc=$?
    printf '%s\n' "${out%%$'\t'*}"
    [[ "${rc}" -eq 0 ]] || exit 1
    ;;

  load)
    [[ "${nq}" -gt 0 ]] || refuse "the questions file holds no question"
    tag="$(date -u +%Y%m%dT%H%M%S)-$$"
    start_utc="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
    end_epoch=$(($(date +%s) + duration))
    (
      set -o noclobber
      jq -n --arg tag "${tag}" --arg qf "$(basename "${questions_file}")" --argjson nq "${nq}" --argjson c "${clients}" \
        --argjson i "${interval}" --argjson d "${duration}" --argjson m "${max_requests}" --arg s "${start_utc}" \
        --arg exp "${SC_EXPERIMENT_ID:-}" --arg cm "${SC_COMMIT:-}" \
        '{schema: "async-probe-meta@1", experimentId: $exp, commit: $cm, tag: $tag, questionsFile: $qf, questionCount: $nq,
          clients: $c, intervalSeconds: $i, durationSeconds: $d, maxRequests: $m, startedUtc: $s, requestMode: "async"}' > "${out_dir}/probe-meta.json"
    ) || die "cannot write probe-meta.json"
    worker() {
      local id="$1" quota="$2" k=0 qi body resp hdr idem f rc jid qid st ec
      local tsv="${out_dir}/requests-w${id}.tsv"
      body="${work}/body-w${id}"
      resp="${work}/resp-w${id}"
      hdr="${work}/hdr-w${id}"
      new_log "${tsv}" $'start_epoch_s\tstart_utc\tworker\tseq\tquestion_index\tidempotency_key\thttp_status\tcurl_exit\ttime_total_s\tjob_id\tquery_id\tstate\terror_code'
      while [[ "${k}" -lt "${quota}" && "$(date +%s)" -lt "${end_epoch}" ]]; do
        qi=$(((k * clients + id) % nq))
        jq -n --arg q "${questions[${qi}]}" '{question: $q, mode: "async"}' > "${body}"
        idem="fapi-${tag}-w${id}-${k}"
        rc=0
        req_start="$(date +%s.%N)"
        req_utc="$(date -u +%Y-%m-%dT%H:%M:%S.%3NZ)"
        f="$(call POST /v1/query "${idem}" "${body}" "${resp}" "${hdr}")" || rc=$?
        [[ -n "${f}" ]] || f=$'000\t0'
        IFS='|' read -r jid qid st ec <<< "$(fields "${resp}")" || true
        append_line "${tsv}" "$(printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s' "${req_start}" "${req_utc}" "${id}" "${k}" "${qi}" "${idem}" \
          "${f%%$'\t'*}" "${rc}" "${f#*$'\t'}" "${jid:-}" "${qid:-}" "${st:-}" "${ec:-}")"
        rm -f "${resp}" "${hdr}"
        k=$((k + 1))
        sleep "${interval}"
      done
    }
    base=$((max_requests / clients))
    rem=$((max_requests % clients))
    for ((w = 0; w < clients; w++)); do
      quota="${base}"
      [[ "${w}" -ge "${rem}" ]] || quota=$((base + 1))
      worker "${w}" "${quota}" &
      pids+=("$!")
    done
    for p in "${pids[@]}"; do
      wait "${p}" || true
    done
    pids=()
    (
      set -o noclobber
      date -u +%Y-%m-%dT%H:%M:%SZ > "${out_dir}/load-finished.txt"
    ) || true
    echo "ASYNC-PROBE load finished: $(cat "${out_dir}"/requests-w*.tsv | grep -c -v '^start_epoch_s' || true) request(s) recorded, ${clients} client(s)"
    ;;

  ready-loop)
    log="${out_dir}/ready-samples.tsv"
    new_log "${log}" $'utc\tepoch\thttp_status\tcurl_exit\ttime_total_s'
    while [[ "$(date +%s)" -lt "${until_epoch}" && ( -z "${stop_file}" || ! -e "${stop_file}" ) ]]; do
      rc=0
      f="$(call GET /readyz "" "" "${work}/r" "${work}/h")" || rc=$?
      [[ -n "${f}" ]] || f=$'000\t0'
      append_line "${log}" "$(printf '%s\t%s\t%s\t%s\t%s' "$(date -u +%Y-%m-%dT%H:%M:%S.%3NZ)" "$(date +%s)" "${f%%$'\t'*}" "${rc}" "${f#*$'\t'}")"
      sleep "${every}"
    done
    ;;

  poll-loop)
    log="${out_dir}/job-polls.tsv"
    new_log "${log}" $'utc\tjob_id\thttp_status\tstate\tstage\terror_code'
    while [[ "$(date +%s)" -lt "${until_epoch}" && ( -z "${stop_file}" || ! -e "${stop_file}" ) ]]; do
      mapfile -t jobs < <(cat "${out_dir}"/requests-w*.tsv 2> /dev/null | awk -F'\t' '$1 != "start_epoch_s" && $10 != "" {print $10}' | sort -u)
      pending=0
      for j in "${jobs[@]:-}"; do
        [[ -n "${j}" ]] || continue
        # a slow call (up to --request-timeout) must not carry the loop past the deadline
        [[ "$(date +%s)" -lt "${until_epoch}" ]] || break
        [[ "${j}" =~ ^[A-Za-z0-9:_.-]+$ ]] || continue
        rc=0
        f="$(call GET "/v1/jobs/${j}" "" "" "${work}/r" "${work}/h")" || rc=$?
        [[ -n "${f}" ]] || f=$'000\t0'
        row="$(jq -r '[(.state // ""), (.stage // ""), (.error.code // "")] | map(tostring) | join("|")' "${work}/r" 2> /dev/null || printf '||')"
        IFS='|' read -r st stg ec <<< "${row}" || true
        append_line "${log}" "$(printf '%s\t%s\t%s\t%s\t%s\t%s' "$(date -u +%Y-%m-%dT%H:%M:%S.%3NZ)" "${j}" "${f%%$'\t'*}" "${st:-}" "${stg:-}" "${ec:-}")"
        if [[ "${st:-}" != "SUCCEEDED" && "${st:-}" != "FAILED" ]]; then
          pending=$((pending + 1))
        fi
      done
      # never end while the load is still sending: load-finished.txt is written when the load phase ends
      if [[ "${until_all_terminal}" == "yes" && -e "${out_dir}/load-finished.txt" && "${#jobs[@]}" -gt 0 && "${pending}" -eq 0 ]]; then
        break
      fi
      sleep "${every}"
    done
    ;;

  replay)
    [[ -s "${out_dir}/probe-meta.json" ]] || refuse "probe-meta.json is missing: run the load phase first"
    [[ "${nq}" -gt 0 ]] || refuse "the questions file holds no question"
    log="${out_dir}/replays.tsv"
    new_log "${log}" $'utc\tidempotency_key\toriginal_job_id\thttp_status\tcurl_exit\tidempotent_replayed\tjob_id\tstate\terror_code\tsame_job'
    while IFS=$'\t' read -r qi key orig; do
      [[ -n "${key}" ]] || continue
      if [[ -n "${until_epoch}" && "$(date +%s)" -ge "${until_epoch}" ]]; then
        append_line "${log}" "$(printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s' "$(date -u +%Y-%m-%dT%H:%M:%S.%3NZ)" "DEADLINE-REACHED-REMAINING-REPLAYS-NOT-SENT" "" "" "" "" "" "" "" "")"
        break
      fi
      jq -n --arg q "${questions[${qi}]}" '{question: $q, mode: "async"}' > "${work}/body"
      rc=0
      f="$(call POST /v1/query "${key}" "${work}/body" "${work}/r" "${work}/h")" || rc=$?
      [[ -n "${f}" ]] || f=$'000\t0'
      IFS='|' read -r jid _ st ec <<< "$(fields "${work}/r")" || true
      replayed="$(grep -i '^idempotent-replayed:' "${work}/h" 2> /dev/null | tr -d '\r' | cut -d: -f2 | tr -d ' ' || true)"
      same="n/a"
      if [[ -n "${orig}" && -n "${jid:-}" ]]; then
        if [[ "${orig}" == "${jid}" ]]; then same="yes"; else same="no"; fi
      fi
      append_line "${log}" "$(printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s' "$(date -u +%Y-%m-%dT%H:%M:%S.%3NZ)" "${key}" "${orig}" \
        "${f%%$'\t'*}" "${rc}" "${replayed:-}" "${jid:-}" "${st:-}" "${ec:-}" "${same}")"
    done < <(cat "${out_dir}"/requests-w*.tsv | awk -F'\t' '$1 != "start_epoch_s" {print $5 "\t" $6 "\t" $10}')
    echo "ASYNC-PROBE replay finished: $(grep -c -v '^utc' "${log}" || true) replay(s) recorded"
    ;;
esac
