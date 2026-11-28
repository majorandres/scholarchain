STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: Phase 15, W1-K1 repair round 1 (runner part), finding 3 only. The test must exercise the runner's real step-2 code.
FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/experiments/runners/lib.sh
- /home/majorandres/scholarchain/experiments/runners/emr-pipeline.sh
- /home/majorandres/scholarchain/experiments/tests/test-fixed-size.sh
COMMANDS RUN:
- bash experiments/tests/test-fixed-size.sh, three times: baseline, mutation 1, mutation 2.
- bash experiments/tests/test-fixed-size.sh, once more after the reverts.
- bash -n over experiments/runners/*.sh and experiments/tests/*.sh.
- shellcheck -x over the same files.
- python3 -B -I experiments/scripts/validate_manifests.py
- git diff --stat -- experiments/runners
- grep -n exp_scaling_step experiments/runners/*.sh
No AWS calls (the tests use a stub aws on PATH), no sbt, no commits.
TEST RESULTS:
- Final run: "passed 29, failed 0". The earlier test had 18 cases.
- Mutation 1 (the `==` at lib.sh:~315 inverted to `!=`): FAILS, "passed 18, failed 11", exit 1.
  - The fixed-mode pass cases refused with "live policy differs".
  - "min = max, SET_SCALING=yes" returned rc 0 instead of 2.
  - min < max with a matching policy went down the fixed path and was refused.
  - The apply-once case was refused.
- Mutation 2 (the SET_SCALING refusal removed from the fixed branch, replaced by a comment): FAILS, "passed 28, failed 1" (exit 1).
  - The failing case is "min = max, SET_SCALING=yes -> refuse (exit 2): rc 0, wanted 2".
  - The policy-present variant still passed (it was refused by exp_check_fixed_size anyway). Only the no-policy variant isolates the SET_SCALING refusal, and it caught the mutation.
- Both mutations were reverted with Edit. The reverted lib.sh passes 29/29.
VALIDATION RESULTS:
- bash -n: no output (all clean).
- shellcheck -x: rc 0, no findings.
- validate_manifests.py: "RESULT: PASS 9 manifest(s) valid".
- git diff --stat for experiments/runners: emr-pipeline.sh 49 lines changed, lib.sh 88 insertions. These include the working-tree changes already present before this task.

Diff summary:
- lib.sh, new function `exp_scaling_step CLUSTER_ID POLICY_JSON`, appended after `exp_check_fixed_size` (starts at line 310, with its comment block at 305-309).
  - It is the former emr-pipeline.sh lines 108-134, moved over unchanged: the live_min/live_max read, the echo, the `==` branch selection, the SET_SCALING refusal in fixed mode, `exp_emr_capacity`, `exp_check_fixed_size ... || exit $?`, the evidence `exp_put`, and the `elif` policy path.
  - The policy path (min < max) is byte-for-byte the same: mktemp, the EXIT trap, the jq clamp, sc_aws_write put, and the same messages.
  - `work` is deliberately not local, so the EXIT trap still sees it.
  - sc_refuse still exits 2 inside the function, and the `|| exit $?` is kept.
- emr-pipeline.sh: lines 108-134 are replaced by the single call `exp_scaling_step "${cluster}" "${policy}"` at line 108. The policy read (105-107) and the `scaling-policy-before.json` put stay in the runner, and so does the `-after.json` put that follows.
- test-fixed-size.sh:
  - The copied `step2` glue and the two grep-based checks are removed.
  - New helper `scale MIN MAX POLICY DESCRIBE [SET]` (about lines 62-74) sets SC_EMR_*, SC_RUN_DIR and SET_SCALING, resets the stub call log, reads the policy through the stub, and calls the real `exp_scaling_step`.
  - `step2` is now a thin fixed-mode wrapper over `scale`, so the 11 old fixed-size cases and the evidence check run through the real function.
  - The stub aws now answers `emr put-managed-scaling-policy` with `{}` and logs it.
  - New cases (about lines 108-121), each followed by a no-put check on the stub log:
    - min = max, no policy: pass.
    - min = max with SET_SCALING=yes: refuse, rc 2.
    - min = max with SET_SCALING=yes and a policy present: refuse, rc 2.
    - min < max with a matching policy: pass, no write.
    - min < max with a differing policy and no SET_SCALING: refuse.
    - min < max with no policy and no SET_SCALING: refuse.
    - Extra: min < max, differing policy, SET_SCALING=yes: applies exactly one put.
ASSUMPTIONS:
- The test reaches `exp_scaling_step` through the same `source lib.sh` that the runner uses. emr-pipeline.sh itself is not executed. It only calls the function, so a mutation of the function body is caught but a deleted call line would not be.
RISKS:
- The "exp_scaling_step is called by the runner" link is not tested beyond my grep (emr-pipeline.sh:108). A reviewer may want a grep check for that one line.
- infra-engineer may add this test to scripts/check.sh. I did not touch scripts/** or infra/**.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer re-review of finding 3, then the later change set for the other fixes.

Run record: not applicable. No experiment run, no AWS, and the commit SHA was not checked because no run was done.
Raw result locations: none (the test writes only to a mktemp directory that is removed on exit).
Observed measurements: test counts as above (29/29 pass; mutation 1 gives 18 pass / 11 fail; mutation 2 gives 28 pass / 1 fail).
Failed runs: none. The two mutation failures were intended and temporary, and both mutations are reverted.
