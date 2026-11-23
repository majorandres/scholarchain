#!/usr/bin/env bash
# fetch-and-run.sh: the text of the `bash -c` bootstrap of every wrapper step of the EMR pipeline.
# scripts/run-bounded-pipeline.sh reads this file and puts its text, as one argument, in front of the
# wrapper arguments of a step, so a step is:
#   command-runner.jar  bash -c "<this text>" emr-stage <s3 uri of the wrapper> <wrapper sha256> <wrapper arguments...>
# It is never run from the repository and never fetched. Under `bash -c TEXT NAME ARG...` the
# positional parameters are $0 = emr-stage, $1 = the wrapper's S3 URI, $2 = its sha256, $@ after
# `shift 2` = the arguments of the wrapper. It copies the wrapper to a private temporary directory,
# refuses it unless its sha256 is the one the pipeline script computed from the committed file, and
# runs it with bash. This text holds no secret, no account number and no bucket name.
#
# Reads only: the copy is retried (up to three tries, each under a timeout). Nothing is written to S3.
# Exit codes: the wrapper's own, or 1 for a failed fetch or a sha256 mismatch, or 2 inside an agent session.
#
# Credentials and the agent refusal (decisions U1, review finding 9): this text runs on the EMR node,
# where the AWS CLI uses the node's instance profile. AWS_PROFILE is therefore EMPTY on the node, and
# that is legitimate: no profile is required or checked. It refuses only when CLAUDECODE is set.

set -euo pipefail
if [ -n "${CLAUDECODE:-}" ]; then
  echo "RESULT: REFUSED run on the EMR node, not inside an agent session" >&2
  exit 2
fi
work_dir="$(mktemp -d)"
trap 'rm -rf "${work_dir}"' EXIT
uri="$1"
want_sha="$2"
shift 2
echo "STEP 1/2 fetch: copying the wrapper from the artifacts bucket"
tries=0
until timeout 120 aws --cli-read-timeout 30 --cli-connect-timeout 10 s3 cp --only-show-errors "${uri}" "${work_dir}/wrapper.sh"; do
  tries=$((tries + 1))
  if [ "${tries}" -ge 3 ]; then
    echo "RESULT: FAIL could not fetch the wrapper after 3 tries" >&2
    exit 1
  fi
  sleep $((tries * 2))
done
got_sha="$(sha256sum "${work_dir}/wrapper.sh" | cut -d' ' -f1)"
if [ "${got_sha}" != "${want_sha}" ]; then
  echo "RESULT: FAIL the wrapper's sha256 differs from the committed one: refusing to run it" >&2
  exit 1
fi
echo "STEP 2/2 run: the wrapper's sha256 matches"
bash "${work_dir}/wrapper.sh" "$@"
