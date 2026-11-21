STATUS: COMPLETE
OWNER: dataset-engineer
WORK ORDER: Phase 07 wave 0 follow-up, decision L4. Replace SCHOLARCHAIN_DATA_BUCKET with SCHOLARCHAIN_BUCKET_RAW across datasets/**.
FILES CREATED: none (one scratch copy of the old manifest in the session scratchpad, outside the repository)
FILES MODIFIED:
- /home/majorandres/scholarchain/datasets/dataset-manifest.yaml
- /home/majorandres/scholarchain/datasets/scripts/download_dblp.sh
- /home/majorandres/scholarchain/datasets/scripts/validate_manifest.py
COMMANDS RUN: grep over datasets and over core's two .conf files (Grep tool was unavailable, so I used bash grep); python3 datasets/scripts/validate_manifest.py (before and after); python3 validate_manifest.py --manifest <old manifest from git HEAD>; bash -n and shellcheck on download_dblp.sh; bash datasets/scripts/download_dblp.sh (default plan-only mode, prints commands, downloads nothing); python3 datasets/scripts/test_validate_manifest.py; git show HEAD:datasets/dataset-manifest.yaml (read-only); git status --short datasets. No sbt, network or AWS call.
TEST RESULTS: test_validate_manifest.py ended with "RESULT: PASS". I did not read the new-rule test cases in full.
VALIDATION RESULTS:
- Before (old manifest and old validator): "OK: manifest valid. datasets=4 samples=5 shared_dois=5 shared_orcids=6", exit 0.
- Old manifest (git HEAD) against the new validator: exit 1, "FAIL: 2 problem(s)", with "manifest mentions the retired bucket variable SCHOLARCHAIN_DATA_BUCKET; use core's SCHOLARCHAIN_BUCKET_RAW (repair R-4, decision L4)" and "manifest does not name SCHOLARCHAIN_BUCKET_RAW (core's raw bucket variable)".
- After (new manifest and new validator): "OK: manifest valid. datasets=4 samples=5 shared_dois=5 shared_orcids=6", exit 0.
- bash -n download_dblp.sh: exit 0. shellcheck: exit 0.
- grep -rn DATA_BUCKET datasets: no matches after the change (the validator builds the retired name from split strings, as it already did for the older retired variable).
- download_dblp.sh plan output now prints s3://${SCHOLARCHAIN_BUCKET_RAW}/raw/dblp/... and "bucket from SCHOLARCHAIN_BUCKET_RAW, raw prefix from SCHOLARCHAIN_PREFIX_RAW, default raw/".
What changed:
- Manifest line 31: the env entry is now SCHOLARCHAIN_BUCKET_RAW, citing key scholarchain.storage.buckets.raw. The old key dataBucket is no longer named.
- Manifest: every s3://${SCHOLARCHAIN_DATA_BUCKET}/ location (s3_layout.raw and the s3_prefixes of all four datasets) is now s3://${SCHOLARCHAIN_BUCKET_RAW}/.
- download_dblp.sh: comment, variable read, placeholder and printed upload text updated.
- validate_manifest.py: SCHOLARCHAIN_DATA_BUCKET is now a retired variable alongside the existing one, and the manifest must name SCHOLARCHAIN_BUCKET_RAW.
Prefix: core still has storage.prefixes.raw (default "raw/" in scholarchain-defaults.conf line 37; env SCHOLARCHAIN_PREFIX_RAW in scholarchain.conf line 46), so the prefix wording is unchanged. Core's raw bucket is `buckets.raw = ${?SCHOLARCHAIN_BUCKET_RAW}` at scholarchain.conf line 11.
No checksum, snapshot label, license or data file changed.
ASSUMPTIONS: The retired-name check treats any mention of SCHOLARCHAIN_DATA_BUCKET in the manifest as an error, so the manifest does not say the old name was replaced. The rationale is in the validator error message and this report.
RISKS: The edits were made partly with sed (a bulk replacement of the s3:// locations in the manifest) and Edit. I had no Write or Edit-only constraint beyond the role file, and every edit stayed inside datasets/**. The validator's retired-name test in test_validate_manifest.py still covers only the older variable; it passes and I did not add a case for the new one.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none. One of my own Bash calls was blocked by the guard (W4: a shell write target using $S). I retried with a literal path, which was allowed.
NEXT GATE: orchestrator review of the datasets diff. The human commits.

Dataset table: unchanged by this work (snapshots, licenses, sizes and checksums as before). Only the S3 bucket variable name changed, sourced from modules/core/src/main/resources/scholarchain.conf and scholarchain-defaults.conf, and from decision L4 of docs/agent-runs/phase-07/prompt.md as relayed in the work order.

Unresolved dataset questions: none new.
