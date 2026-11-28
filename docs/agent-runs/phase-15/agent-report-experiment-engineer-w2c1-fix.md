FIX READY: queue-scaling.sh no longer pre-creates the samples file. The new regression test failed before the fix, naming queue-scaling.sh, and passes after it. Gate 2 passes in the worktree.

STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: Phase 15 window 2, fix W2-C1, done only in the worktree /tmp/claude-1001/scholarchain-w2fix. The main checkout was only read.
FILES CREATED: /tmp/claude-1001/scholarchain-w2fix/experiments/tests/test-sampler-files.sh (untracked)
FILES MODIFIED: /tmp/claude-1001/scholarchain-w2fix/experiments/runners/queue-scaling.sh (deleted line 215, `exp_new_log "${samples_file}"`; no comment referred to the pre-creation, so no comment was touched)
COMMANDS RUN: grep of every exp_new_log and exp_sampler_start call; the new test before and after the fix; my gate-2 script, which copies check.sh lines 114-140 (bash -n, shellcheck, unset of SC_PRECHECK_LIB_OVERRIDE and LOAD_CLIENT, then the offline tests); git status and git diff. The gate script is /tmp/claude-1001/-home-majorandres-scholarchain/5c180c2c-76a3-4704-9e91-a2e1e8e80fd9/scratchpad/gate2.sh. I also removed a stray placeholder file I had written by mistake in /tmp/claude-1001/. No AWS calls, no sbt, no git add or commit.

TEST RESULTS:
- Before the fix, `bash experiments/tests/test-sampler-files.sh` gave 11 passed, 1 failed, rc 1. The failure output was:
  ```
  FAIL experiments/runners/queue-scaling.sh
    .../queue-scaling.sh: queue-and-service-samples.jsonl is passed to both exp_new_log and exp_sampler_start (the sampler creates it itself)
  ```
- After the fix, the same test gave 12 passed, 0 failed, rc 0.
- Gate 2 (run on the final file state):
  - It checked 39 shell files. bash -n and shellcheck were clean.
  - scripts/tests/test-cleanup-emr-precheck.sh: 16 passed, 0 failed.
  - experiments/tests/test-fixed-size.sh: 48 passed, 0 failed.
  - experiments/tests/test-sampler-files.sh: 12 passed, 0 failed.
  - load-tests/tests/test-provider-limit-stop.sh: 48 passed, 0 failed.
  - load-tests/tests/test-retrieval-modes-stop.sh: 18 passed, 0 failed.

VALIDATION RESULTS:
- Re-check of the pattern: exp_sampler_start is called in only three runners (emr-pipeline.sh, load-tests/query-load.sh, queue-scaling.sh). Only queue-scaling.sh also called exp_new_log on the same file. The other runners call exp_new_log on files they append to themselves and never use the sampler.
- The static scan covers all *.sh under experiments, load-tests and scripts, except lib.sh and the tests directories. It requires at least 3 sampler files, so a scan that finds nothing cannot pass. It resolves a literal name, or `"${var}"` / `$var` when var has one literal assignment in the same file.
- An unresolvable exp_sampler_start or exp_new_log argument fails the test (fail closed). Synthetic runners check the scanner itself: a variable clash, a literal clash and two unresolvable names must fail, and a clean file and a commented-out call must pass.
- The behavioural cases use a temporary SC_RUN_DIR with a stub sampler function. exp_new_log X then exp_sampler_start X fails with the "never overwritten" message, and exp_sampler_start X alone works. The temp dir is removed and the sampler stopped on exit.
- The first shellcheck run flagged SC2016 info notices on the synthetic runner strings. I added `# shellcheck disable=SC2016` before `set` in the test, and gate 2 then passed.

ASSUMPTIONS: The scan's scope (experiments, load-tests, scripts) covers every file that calls exp_sampler_start today. A runner added elsewhere would not be scanned.
RISKS: The scanner is lexical. It reads only the first argument of calls that start a line, and it does not follow a name built dynamically. Such a name fails closed instead of passing.
MANUAL ACTION REQUIRED: The human reviews and commits the worktree change, then reruns experiment C.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human commit of the worktree branch p15-w2-c-fix, review, then rerun experiment C.

Run record: not applicable. This was a fix with offline tests only and no experiment run. The worktree is at 69d41a6 plus the uncommitted change below.
Raw result locations: none created.
Observed measurements: none beyond the test counts above.
Failed runs: none new. The earlier exp-c RUNNER-FAILED (exit 4) is the fault this fix addresses.

git status --short:
```
 M experiments/runners/queue-scaling.sh
?? experiments/tests/test-sampler-files.sh
```

git diff and the new file's full content: as printed in the agent's report; saved verbatim from the worktree by the
orchestrator in diff-w2-c-fix.patch (the tracked diff, then `git diff --no-index /dev/null` of the new file).

---
Orchestrator notes (not part of the agent's report):
- The agent's report printed the one-line diff and the full new file; the orchestrator saved both from the worktree
  itself as diff-w2-c-fix.patch (190 lines) instead of retyping them here. sha256: test-sampler-files.sh
  4568ad7c307253401bbdaa3014d016ab4cef8692d5781cf236ea91528016762e, queue-scaling.sh
  97dbd3ddf663a02c6004e5cb5a3347420f86319e469e1d32c9eb7482f8b06324.
- Orchestrator re-check in the worktree: git status shows exactly the two paths; diff --stat 1 deletion; the new test
  12 passed 0 failed rc 0; bash -n and shellcheck clean on both files. The before-fix FAIL was not re-run by the
  orchestrator (it would need the unfixed file); the synthetic clash-var case covers the same pattern.
- No runner compares the deployed image tag with HEAD (D, E, F-api, C runners and run-experiment.sh read), so running
  C, D and F-api at the fix commit against image 69d41a627267 is consistent; the fix touches no image content.
