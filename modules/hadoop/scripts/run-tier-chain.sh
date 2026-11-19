#!/bin/bash
# Real-scale smoke run of the DBLP-only chain (decision P4-15): J01, J03, J04, J07, J08, then J05,
# J06 and J09, with no J02. It reads a DBLP tier file and writes only below
# modules/hadoop/target/tier-chain/. It submits nothing to AWS and uses no network.
#
# usage: bash modules/hadoop/scripts/run-tier-chain.sh LABEL RUNHEX64 TIERFILE [MAXTEAM [MAXBLOCK [REDUCERS]]]
#   TIERFILE  for example datasets/raw/dblp/2026-11-01/subsets/tier-small/dblp-tier-small.xml.bz2
# The input label is the manifest label of the dump and the tiers cut from it: dblp.xml.2026-11-01.
# The script times each job: it runs one sbt command per job and prints the wall seconds.
set -euo pipefail

if [ "$#" -lt 3 ]; then
  echo "usage: bash modules/hadoop/scripts/run-tier-chain.sh LABEL RUNHEX64 TIERFILE [MAXTEAM [MAXBLOCK [REDUCERS]]]" >&2
  exit 2
fi
LABEL="$1"
HEX="$2"
TIER="$3"
TEAM="${4:-}"
BLOCK="${5:-}"
REDUCERS="${6:-2}"

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
OUT="$ROOT/modules/hadoop/target/tier-chain/run-$LABEL"
SNAP="dblp.xml.2026-11-01"
RUNID="sc-run:v1:$HEX"
SEG="sc-run-v1-$HEX"

COMMON="--snapshot $SNAP --run-id $RUNID --output-base $OUT --reducers $REDUCERS"
[ -n "$TEAM" ] && COMMON="$COMMON --max-team-size $TEAM"
[ -n "$BLOCK" ] && COMMON="$COMMON --max-block-size $BLOCK"

d() { echo "$OUT/$1/snapshot=$SNAP/run=$SEG"; }
M=org.scholarchain.hadoop
cd "$ROOT"

step() {
  local name="$1"
  shift
  local t0
  t0=$(date +%s)
  echo "=== $name start $(date -u +%H:%M:%S)"
  sbt "$@"
  echo "=== $name wall_seconds $(( $(date +%s) - t0 ))"
}
T0=$(date +%s)

step J01 "hadoop/Test/runMain $M.DblpExtractJob $COMMON --input $TIER --input-snapshots $SNAP"
step J03 "hadoop/Test/runMain $M.ExactIdentifierIndexJob $COMMON --works $(d j01-dblp-extract)/works --mentions $(d j01-dblp-extract)/author-mentions --researchers $(d j01-dblp-extract)/researchers --non-person-homepages $(d j01-dblp-extract)/non-person-homepages --work-links $(d j01-dblp-extract)/work-links"
step J04 "hadoop/Test/runMain $M.ExactIdentifierJoinJob $COMMON --index $(d j03-exact-identifier-index)/identifier-index"
step J07 "hadoop/Test/runMain $M.PublicationTeamJob $COMMON --works $(d j01-dblp-extract)/works --mentions $(d j01-dblp-extract)/author-mentions"
step J08 "hadoop/Test/runMain $M.CoauthorPairExpansionJob $COMMON --teams $(d j07-publication-team)/publication-teams"
step J05 "hadoop/Test/runMain $M.BlockingKeyJob $COMMON --mention-inputs $(d j07-publication-team)/mention-blocking-inputs --work-inputs $(d j07-publication-team)/work-blocking-inputs --venues $(d j01-dblp-extract)/venues --j04-output $(d j04-exact-identifier-join)"
step J06 "hadoop/Test/runMain $M.CandidateJoinJob $COMMON --j05-output $(d j05-blocking-key)"
step J09 "hadoop/Test/runMain $M.GraphCandidateExportJob $COMMON --j01 $(d j01-dblp-extract) --j04 $(d j04-exact-identifier-join) --j06 $(d j06-candidate-join) --j07 $(d j07-publication-team) --j08 $(d j08-coauthor-pair-expansion)"

echo "=== TOTAL wall_seconds $(( $(date +%s) - T0 ))"
