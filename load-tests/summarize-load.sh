#!/usr/bin/env bash
# summarize-load.sh: a derived table from the raw files of load-client.sh. It reads and writes nothing in the
# raw folder: the result goes to standard output, so it is reproducible from the raw data at any time.
#
# Usage:
#   load-tests/summarize-load.sh DIR [DIR...]      DIR holds requests-w*.tsv (one load-client.sh run)
#
# Output: one JSON object per DIR, one per line: requests, per-status counts, error count and error rate (HTTP
# 4xx or 5xx, or curl failure status 000), throughput (requests per second over the span from the first start
# to the last end), and latency p50, p95, p99, min and max in seconds (nearest rank, over all recorded requests
# that got an HTTP status, and again over the 200 responses only). 202 means the sync wait timed out and a job
# was accepted: it is counted as its own status, not as an error and not as a completed answer.
# Exit codes: 0 done; 1 a folder has no records; 3 bad usage.

set -euo pipefail
export LC_ALL=C

[[ $# -ge 1 ]] || {
  echo "usage: summarize-load.sh DIR [DIR...]" >&2
  exit 3
}
command -v jq > /dev/null 2>&1 || {
  echo "jq is required" >&2
  exit 1
}

# pct FILE P: nearest-rank percentile of the sorted numbers in FILE, or null.
pct() {
  awk -v p="$2" '{a[NR] = $1} END {if (NR == 0) {print "null"; exit} i = p / 100 * NR; k = int(i); if (k < i) k++; if (k < 1) k = 1; printf "%.4f\n", a[k]}' "$1"
}

work="$(mktemp -d)"
trap 'rm -rf "${work}"' EXIT

for dir in "$@"; do
  files=("${dir}"/requests-w*.tsv)
  [[ -e "${files[0]}" ]] || {
    echo "no requests-w*.tsv in ${dir}" >&2
    exit 1
  }
  tail -q -n +2 "${files[@]}" > "${work}/all.tsv"
  n="$(wc -l < "${work}/all.tsv")"
  [[ "${n}" -gt 0 ]] || {
    echo "no request records in ${dir}" >&2
    exit 1
  }
  statuses="$(cut -f7 "${work}/all.tsv" | sort | uniq -c | awk '{printf "%s\"%s\":%s", (NR > 1 ? "," : ""), $2, $1}')"
  errors="$(awk -F'\t' '$7 ~ /^[45]/ || $7 == "000" {c++} END {print c + 0}' "${work}/all.tsv")"
  # column 16 (provider_signal) exists only in files written since phase 15; older files count 0
  provider_signals="$(awk -F'\t' '$16 != "" {c++} END {print c + 0}' "${work}/all.tsv")"
  throughput="$(awk -F'\t' '{s = $1 + 0; e = s + $9; if (NR == 1 || s < mn) mn = s; if (NR == 1 || e > mx) mx = e} END {span = mx - mn; if (span > 0) printf "%.4f", NR / span; else print "null"}' "${work}/all.tsv")"
  awk -F'\t' '$7 != "000" {print $9}' "${work}/all.tsv" | sort -g > "${work}/lat-all"
  awk -F'\t' '$7 == "200" {print $9}' "${work}/all.tsv" | sort -g > "${work}/lat-200"
  meta="{}"
  [[ ! -f "${dir}/run-meta.json" ]] || meta="$(jq -c '{experimentId, mode, concurrency, durationSeconds, retrievalMode, startedUtc, endedUtc}' "${dir}/run-meta.json")"
  jq -cn --arg dir "$(basename "${dir}")" --argjson meta "${meta}" --argjson n "${n}" --argjson st "{${statuses}}" \
    --argjson err "${errors}" --argjson thr "${throughput}" --argjson ps "${provider_signals}" \
    --argjson a50 "$(pct "${work}/lat-all" 50)" --argjson a95 "$(pct "${work}/lat-all" 95)" --argjson a99 "$(pct "${work}/lat-all" 99)" \
    --argjson amin "$(pct "${work}/lat-all" 0)" --argjson amax "$(pct "${work}/lat-all" 100)" \
    --argjson b50 "$(pct "${work}/lat-200" 50)" --argjson b95 "$(pct "${work}/lat-200" 95)" --argjson b99 "$(pct "${work}/lat-200" 99)" \
    '{folder: $dir, run: $meta, requests: $n, statusCounts: $st, errors: $err, errorRate: ($err / $n), providerSignals: $ps, throughputRps: $thr,
      latencySeconds: {allWithStatus: {p50: $a50, p95: $a95, p99: $a99, min: $amin, max: $amax}, status200Only: {p50: $b50, p95: $b95, p99: $b99}}}'
done
