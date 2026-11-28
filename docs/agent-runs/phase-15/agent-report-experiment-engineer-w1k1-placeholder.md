STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: Phase 15 W1-K1 final step. Reset approvedCommit to the placeholder in all 9 experiments/manifests/*.json.
FILES CREATED: none
FILES MODIFIED: all 9 files in /home/majorandres/scholarchain/experiments/manifests/. Each had only the approvedCommit value changed, from "3a15d71b83c8158102b8a67b86eca601463ab28b" to "0000000000000000000000000000000000000000". The files are exp-a-baseline, exp-b-scale-2core, exp-b-scale-4core, exp-c-embedding-backlog, exp-d-query-load, exp-d-query-load-c100, exp-e-retrieval-modes, exp-f-api-task-stop and exp-f-failure-recovery.
COMMANDS RUN: Edit on each of the 9 files. Also grep, `python3 -B -I experiments/scripts/validate_manifests.py`, `jq empty` on each file, `git diff --stat -- experiments/manifests`, and `git diff -U0` on the 6 untouched manifests. No sbt, no AWS, no commits.
TEST RESULTS: not applicable (sbt not run, as instructed).
VALIDATION RESULTS:
- validate_manifests.py printed "RESULT: PASS 9 manifest(s) valid". Each manifest got the NOTE "approvedCommit is the placeholder: run-experiment.sh will refuse it until the human fills it". The sum of hard ceilings is 18.50 USD (total ceiling 25 USD).
- `jq empty` passed on all 9 files.
- The grep for `"approvedCommit": "0000000000000000000000000000000000000000"` matched exactly once in each of the 9 files. A grep for 3a15d71 found no file carrying it. The spacing is the exact `"approvedCommit": "<value>"` form the script expects.
- `git diff --stat -- experiments/manifests` shows 9 files changed, 20 insertions and 17 deletions:
  - exp-a-baseline: 11 lines (includes the earlier W1-K1 text and metrics edits)
  - exp-b-scale-2core: 7 lines (includes the earlier W1-K1 edits)
  - exp-b-scale-4core: 7 lines (includes the earlier W1-K1 edits)
  - exp-c, exp-d-query-load, exp-d-query-load-c100, exp-e, exp-f-api-task-stop, exp-f-failure-recovery: 2 lines each
- The `git diff -U0` of each of those 6 untouched manifests is exactly one removed line and one added line. The removed line is the 3a15d71... approvedCommit and the added line is the 0000... placeholder.
ASSUMPTIONS: The diff for exp-a, exp-b-2core and exp-b-4core is larger than one line because it also includes the earlier W1-K1 text and metrics changes, which I did not touch. I did not diff those three against anything to confirm that. They were edited only by the single approvedCommit replacement in this step.
RISKS: The manifests are not runnable until the human commits W1-K1 and runs experiments/scripts/set-approved-commit.sh. run-experiment.sh refuses the placeholder.
MANUAL ACTION REQUIRED: The human commits W1-K1, then runs experiments/scripts/set-approved-commit.sh to re-pin all 9 manifests to that commit.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The human commits W1-K1 and re-pins with set-approved-commit.sh. The human's `sbt check` result is also pending.

Run record: no run was made in this step. The commit SHA, snapshot, run IDs, Region and times do not apply.
Raw result locations: none
Observed measurements: none
Failed runs: none
