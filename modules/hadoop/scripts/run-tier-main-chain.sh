#!/bin/bash
# Real-scale run of the full chain J01 to J09 on DBLP tier-main plus the three fetched enrichment
# sources (phase 5, decision E4). It reads files under datasets/raw/ and writes only below
# modules/hadoop/target/tier-main-chain/. It submits nothing to AWS and uses no network.
#
# usage: bash modules/hadoop/scripts/run-tier-main-chain.sh LABEL RUNHEX64 [MAXTEAM [MAXBLOCK [REDUCERS]]]
#   LABEL     name of the run directory: modules/hadoop/target/tier-main-chain/run-LABEL
#   RUNHEX64  64 hex digits; the run ID is sc-run:v1:RUNHEX64
# Environment:
#   CEILING_SECONDS  wall-time ceiling for the whole chain (default 14400, four hours). Each job
#                    gets what is left of it, and the script stops with exit 3 when it is used up.
#   SKIP_SAME_SOURCE_PAIRS  true or false: overrides hadoop.skipSameSourcePairs for J06 (default:
#                    core's configuration, true)
#
# Inputs (fixed paths; the script refuses to start when one is missing). Every input has its own
# snapshot label, verbatim from datasets/dataset-manifest.yaml (decision P4-3):
#   dblp.xml.2026-11-01                          datasets/raw/dblp/2026-11-01/subsets/tier-main/dblp-tier-main.xml.bz2
#   openalex-api.tier-main.v1                    datasets/raw/openalex/openalex-api.tier-main.v1/works.jsonl.gz
#   crossref-api.tier-main.v1                    datasets/raw/crossref/crossref-api.tier-main.v1/works.jsonl.gz
#   orcid-public-api-v3.0.tier-main.v1           datasets/raw/orcid/orcid-public-api-v3.0.tier-main.v1/records.jsonl.gz
# The three fetched files are multi-member gzip JSONL (fetch_enrichment.py appends one member per
# flush). They are not splittable, so each is read by one map task.
#
# The script times each job: it runs one sbt command per job and prints the wall seconds.
set -euo pipefail

if [ "$#" -lt 2 ]; then
  echo "usage: bash modules/hadoop/scripts/run-tier-main-chain.sh LABEL RUNHEX64 [MAXTEAM [MAXBLOCK [REDUCERS]]]" >&2
  exit 2
fi
LABEL="$1"
HEX="$2"
TEAM="${3:-}"
BLOCK="${4:-}"
REDUCERS="${5:-2}"
CEILING="${CEILING_SECONDS:-14400}"
SKIP_SOURCE="${SKIP_SAME_SOURCE_PAIRS:-}"

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
RAW="$ROOT/datasets/raw"
DBLP_IN="$RAW/dblp/2026-11-01/subsets/tier-main/dblp-tier-main.xml.bz2"
OA_IN="$RAW/openalex/openalex-api.tier-main.v1/works.jsonl.gz"
CR_IN="$RAW/crossref/crossref-api.tier-main.v1/works.jsonl.gz"
OR_IN="$RAW/orcid/orcid-public-api-v3.0.tier-main.v1/records.jsonl.gz"
for f in "$DBLP_IN" "$OA_IN" "$CR_IN" "$OR_IN"; do
  if [ ! -f "$f" ]; then
    echo "missing input: $f (the enrichment files come from datasets/scripts/fetch_enrichment.py)" >&2
    exit 2
  fi
done

OUT="$ROOT/modules/hadoop/target/tier-main-chain/run-$LABEL"
SNAP="dblp.xml.2026-11-01"
RUNID="sc-run:v1:$HEX"
SEG="sc-run-v1-$HEX"

COMMON="--snapshot $SNAP --run-id $RUNID --output-base $OUT --reducers $REDUCERS"
[ -n "$TEAM" ] && COMMON="$COMMON --max-team-size $TEAM"
[ -n "$BLOCK" ] && COMMON="$COMMON --max-block-size $BLOCK"
J06_EXTRA=""
[ -n "$SKIP_SOURCE" ] && J06_EXTRA="--skip-same-source-pairs $SKIP_SOURCE"

d() { echo "$OUT/$1/snapshot=$SNAP/run=$SEG"; }
M=org.scholarchain.hadoop
cd "$ROOT"

T0=$(date +%s)
step() {
  local name="$1"
  shift
  local t0 left
  t0=$(date +%s)
  left=$(( CEILING - (t0 - T0) ))
  if [ "$left" -le 0 ]; then
    echo "=== $name not started: the ceiling of $CEILING seconds is used up" >&2
    exit 3
  fi
  echo "=== $name start $(date -u +%H:%M:%S) ceiling_left_seconds $left"
  timeout "$left" sbt "$@"
  echo "=== $name wall_seconds $(( $(date +%s) - t0 ))"
}

J01="j01-dblp-extract"
J02="j02-source-normalize"

step J01 "hadoop/Test/runMain $M.DblpExtractJob $COMMON --input $DBLP_IN --input-snapshots $SNAP"
step J02 "hadoop/Test/runMain $M.SourceNormalizeJob $COMMON --openalex $OA_IN --crossref $CR_IN --orcid $OR_IN --snapshot-openalex openalex-api.tier-main.v1 --snapshot-crossref crossref-api.tier-main.v1 --snapshot-orcid orcid-public-api-v3.0.tier-main.v1"
step J03 "hadoop/Test/runMain $M.ExactIdentifierIndexJob $COMMON --works $(d $J01)/works,$(d $J02)/works --mentions $(d $J01)/author-mentions,$(d $J02)/author-mentions --researchers $(d $J01)/researchers,$(d $J02)/researchers --non-person-homepages $(d $J01)/non-person-homepages --work-links $(d $J01)/work-links,$(d $J02)/work-links"
step J04 "hadoop/Test/runMain $M.ExactIdentifierJoinJob $COMMON --index $(d j03-exact-identifier-index)/identifier-index"
step J07 "hadoop/Test/runMain $M.PublicationTeamJob $COMMON --works $(d $J01)/works,$(d $J02)/works --mentions $(d $J01)/author-mentions,$(d $J02)/author-mentions"
step J08 "hadoop/Test/runMain $M.CoauthorPairExpansionJob $COMMON --teams $(d j07-publication-team)/publication-teams"
step J05 "hadoop/Test/runMain $M.BlockingKeyJob $COMMON --mention-inputs $(d j07-publication-team)/mention-blocking-inputs --work-inputs $(d j07-publication-team)/work-blocking-inputs --venues $(d $J01)/venues,$(d $J02)/venues --j04-output $(d j04-exact-identifier-join)"
step J06 "hadoop/Test/runMain $M.CandidateJoinJob $COMMON --j05-output $(d j05-blocking-key) $J06_EXTRA"
step J09 "hadoop/Test/runMain $M.GraphCandidateExportJob $COMMON --j01 $(d $J01) --j02 $(d $J02) --j04 $(d j04-exact-identifier-join) --j06 $(d j06-candidate-join) --j07 $(d j07-publication-team) --j08 $(d j08-coauthor-pair-expansion)"

echo "=== TOTAL wall_seconds $(( $(date +%s) - T0 ))"
