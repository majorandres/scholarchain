STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 15 re-review of change set W1-K1 after repair round 1 (uncommitted working tree on HEAD ce13354). The review checks findings 1 to 5, the cleanup.sh extraction, the check.sh gates, exp_scaling_step, the new root test and outputs.tf, and any new pinned-policy assumption, ARN leak or AWS call in tests.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: Everything here is as reported by the authors. I observed none of it.
- infra-engineer:
  - test-cleanup-emr-precheck.sh passes 16/0. Against the unfixed regex it fails 6 of 16.
  - Root emr_wiring test passes 4/4. With main.tf:202 inverted, 3 of 4 runs fail.
  - Module test passes 5/5.
  - fmt, validate, bash -n and shellcheck are clean.
  - check.sh itself was NOT run end to end.
- experiment-engineer:
  - test-fixed-size.sh passes 29/0.
  - Mutation 1 (`==` changed to `!=`) gives 18 pass, 11 fail. Mutation 2 (the SET_SCALING refusal removed) gives 28 pass, 1 fail.
  - validate_manifests.py PASS.
VALIDATION RESULTS: All of this comes from reading. I read in full:
- review-report-w1k1.md and both repair reports
- diff-w1k1-r1.patch
- scripts/lib/emr-precheck.sh, scripts/cleanup.sh, scripts/check.sh, scripts/lib/common.sh
- scripts/tests/test-cleanup-emr-precheck.sh, scripts/tests/run-terraform-tests.sh
- infra/terraform/envs/course/tests/emr_wiring.tftest.hcl, modules/emr/tests/scaling_mode.tftest.hcl
- modules/emr/outputs.tf, envs/course/outputs.tf
- experiments/runners/lib.sh (1-120, 240-339), emr-pipeline.sh (45-119), experiments/tests/test-fixed-size.sh
- run-experiment.sh (185-237)

I also grepped:
- infra/terraform for providers, aliases and data sources
- .gitignore
- scripts/experiments/infra for `pinned`, `N..N`, `list-instance-groups` and SC_PRECHECK_LIB_OVERRIDE
- README.md for check.sh descriptions

Item 1: findings 1 to 5.
- Finding 1 is fixed. emr-precheck.sh:23 now matches `\.this(\[0\])?$`. Unit "default this[0] 2..4", "policy with 4 core" and "policy min = max" go down the fixed branch under the old `\.this$` regex. Their e2e twins fail the same way. That gives 6 failures, which matches the reported 6/16.
- Finding 2 is fixed. Both layers use a real stub: unit calls sc_emr_classify with a stubbed `terraform` on PATH, and e2e runs a scratch copy of the real cleanup.sh in --list-only mode. The e2e checks the PRECHECK line, the exit code (0 or 2) and the `-var emr_core_nodes=N` in the stub's call log. So deleting the sc_emr_classify call or the `tf_vars+=` line at cleanup.sh:346-347 would also fail it.
- Finding 3 is fixed. The test now calls the real exp_scaling_step through the same `source lib.sh`.
  - Mutation 1 explains the 11 failures. The fixed-mode cases reach the elif with live -1..-1 against N..N and are refused. "min = max, SET_SCALING=yes" then refuses with rc 2 only when a policy differs. Some of the min < max cases change outcome.
  - Mutation 2 explains the single failure (test-fixed-size.sh:119). Only the no-policy SET_SCALING=yes case isolates the refusal.
- Finding 4 is fixed. emr_wiring.tftest.hcl asserts `length(module.emr[0].managed_scaling_policy_ids)` as 1, 0 and 0. Inverting main.tf:202 flips all three runs, which matches the reported 3 of 4.
- Finding 5 is fixed. Gate 2 (check.sh:127-131) runs both shell tests. Gate 3 (check.sh:149) runs run-terraform-tests.sh.

Item 2: cleanup.sh after the extraction.
- The library path is `${script_dir}/lib/emr-precheck.sh`, with script_dir taken from BASH_SOURCE (cleanup.sh:90, 96). No environment variable can redirect it. SC_PRECHECK_LIB_OVERRIDE occurs only in test-cleanup-emr-precheck.sh:9 and :23.
- The function declares its locals on a separate line (emr-precheck.sh:19) and assigns them later. So `set -e` still stops the script on a failed `state show`, as the inline code did.
- EMR_TF_VARS is reset at line 21 before the early return at line 24. The expansion `${EMR_TF_VARS[@]+"${EMR_TF_VARS[@]}"}` at cleanup.sh:347 is safe under `set -u` when the array is empty.
- `refuse` is called in the main shell, not a subshell, so it still exits 2.
- The fixed branch (`-z emr_policy`) and the default branch are unchanged apart from the regex. Only the wording of the refusal message changed. No `emr_*` variable is used after line 347. Every other path is byte-identical in the diff.
- The precheck issues only `state show`. The e2e test runs --list-only, never destroy, and passes AWS_PROFILE=scholarchain-ro. cleanup.sh makes no `aws` call.

Item 3: check.sh.
- The gates, their order, the exit codes and the gate_fail wiring are unchanged. No AWS call is added.
- The module is tested in a mktemp copy (run-terraform-tests.sh:15-22). The root is tested in place, and that only touches the git-ignored `.terraform/` (.gitignore:37), which gate 3 already initialises.
- It works whether or not the module lock file is committed. A committed lock is copied along and pins the provider. Without one, the scratch init takes the newest provider allowed by the constraint.
- The network need is understated (finding 1 below).

Item 4: exp_scaling_step.
- The policy path (lib.sh:323-337) is identical to HEAD's emr-pipeline.sh lines apart from indentation.
- `work` is not declared local, and a `trap ... EXIT` set inside a function sets the shell's EXIT trap. No other `work=` exists in experiments/runners.
- The function is called directly at emr-pipeline.sh:108, not in `$(...)`. So `|| exit $?` at lib.sh:320 and sc_refuse still end the runner.
- The test runs each case in a `( ... )` subshell, so the function overwriting `work` cannot delete the test's own temporary directory.
- Nothing checks that line 108 calls the function (finding 2 below).

Item 5: the root test and the outputs.tf addition.
- There is one provider, `hashicorp/aws`, with no aliases. Every data source in the root and its modules is aws_caller_identity, aws_availability_zones or aws_iam_policy_document, and all three are mocked.
- Every `run` block has `command = plan`. `terraform plan` and `apply` do not load `tests/`.
- The new module output `managed_scaling_policy_ids` is not re-exported by envs/course/outputs.tf. It creates no resource and makes no change to the root's outputs.

Item 6: pinned policies, leaks and AWS calls.
- No new pinned-policy assumption. The remaining "pinned" text refers to the dataset snapshot, plus the old exp-c line already noted in round 1.
- The fixtures use 000000000000 and placeholder ARNs only.
- Both tests use stubs on PATH and make no AWS call (one caveat under RISKS).

Ownership: infra-engineer wrote only under scripts/** and infra/terraform/**, and experiment-engineer only under experiments/**. check.sh only invokes experiments/tests, it does not write there. No constitutional, IAM, KMS or security-group change.
ASSUMPTIONS:
- As in round 1, `terraform state list` prints a counted resource as `this[0]`.
- `terraform test` keeps its state in memory and writes nothing outside `.terraform/`. I did not verify this for the installed Terraform version.
- The size of the AWS provider binary in modules/emr/.terraform is not measured. I know only that it exists (v6.74.0).
RISKS:
- (a) os_release_label, unchanged. Per infra-engineer, cleanup step 5 refuses on any live cluster. It is carried as a follow-up proposal to add `ignore_changes`.
- (b) The root test does not assert the root's `core_instance_count` wiring (main.tf:199). The module test covers the module's side only.
- (c) test-fixed-size.sh runs under `set -uo pipefail` without `-e`. If writing the stub failed, the "applies once" case (line 128) would reach a real `aws emr put-managed-scaling-policy --cluster-id j-X`, because exp_init's human-write gate is not on that path. The fake cluster ID makes this harmless, but it would be an AWS call from a test. This needs a filesystem failure to happen.
- (d) Round-1 risk (b) still applies: the human must re-pin approvedCommit after the commit.
- (e) infra-engineer disclosed a process deviation: one `sed -i` on its own new file, corrected with Edit. It is not an ownership violation.
MANUAL ACTION REQUIRED:
- Human: commit or delete the untracked infra/terraform/modules/emr/.terraform.lock.hcl. Round-1 finding 6 stays open until then. Either choice works with run-terraform-tests.sh.
- Human: re-pin approvedCommit after the commit.
- Human: decide the os_release_label follow-up.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: An observed `scripts/check.sh` run (gates 2 and 3 have not run end to end), then the human commit. The minor findings below may be fixed in the same round or carried.

VERDICT: APPROVE

FINDINGS (ranked, most severe first)

1. MINOR. /home/majorandres/scholarchain/scripts/check.sh:31-32 and /home/majorandres/scholarchain/scripts/tests/run-terraform-tests.sh:19-21.
   - Failing input: a second or later `scripts/check.sh` run with no `TF_PLUGIN_CACHE_DIR` set.
   - Impact:
     - The header says registry access is needed for `init -backend=false` "the first time". But line 20 deletes the scratch copy's `.terraform` and line 21 runs init again, so gate 3 downloads the AWS provider on every run. On a machine without network access, gate 3 now fails where it used to pass.
     - Line 19 `cp -r` also copies the module's existing git-ignored `.terraform/` (the v6.74.0 provider binary is present) into /tmp before deleting it. That is wasted I/O and /tmp space on every run.
     - The infra-engineer report calls this "the same network need as before", and it is not.
   - Owner: infra-engineer.
   - Verification: I re-read check.sh:31-32 and run-terraform-tests.sh:15-22, and confirmed with Glob that modules/emr/.terraform/providers/... exists.

2. MINOR. /home/majorandres/scholarchain/experiments/runners/emr-pipeline.sh:108 (no test). The only grep check is test-fixed-size.sh:113, which looks for `list-instance-groups`.
   - Failing input: delete or comment out line 108 (`exp_scaling_step "${cluster}" "${policy}"`).
   - Impact:
     - All 29 cases still pass. bash -n and shellcheck do not warn about an unused sourced function.
     - The runner would then skip step 2 entirely: no fixed-size verification, no refusal of a differing policy, no SET_SCALING refusal.
     - The run would proceed on unverified capacity. The cost is still bounded, because Terraform caps the cluster at 4 units.
     - The only signal comes after the run: run-experiment.sh:199-205 records `present: false` for scaling-fixed-size-evidence.json.
   - My judgement: acceptable as MINOR and not blocking. The gap is one reviewed line, and its absence shows up in the run record. A one-line grep check in test-fixed-size.sh would close it.
   - Owner: experiment-engineer.
   - Verification: I re-read emr-pipeline.sh:104-109, the test, and run-experiment.sh:199-205.

3. MINOR. /home/majorandres/scholarchain/scripts/tests/test-cleanup-emr-precheck.sh:23, run by /home/majorandres/scholarchain/scripts/check.sh:127.
   - Failing input: `SC_PRECHECK_LIB_OVERRIDE=/path/to/other.sh scripts/check.sh`.
   - Impact: gate 2 then tests a different library, in both layers (the e2e copy uses it too), while the repository's scripts/lib/emr-precheck.sh is never exercised. The gate can pass with the real library broken. cleanup.sh itself does not honour the variable, so this affects only the validation gate. Fix: `unset SC_PRECHECK_LIB_OVERRIDE` in check.sh before line 127, or make the test print the overridden path and exit nonzero under check.sh.
   - Owner: infra-engineer.
   - Verification: I re-read line 23 and check.sh:127. The variable is not cleared anywhere.

4. MINOR. /home/majorandres/scholarchain/README.md:414.
   - Failing input: a reader replaying check.sh from the README.
   - Impact: the gate description lists bash -n and shellcheck for gate 2, and fmt -check and validate for gate 3. It omits the new offline shell tests and `terraform test`, and the per-run registry need from finding 1. "no AWS" is still accurate.
   - Owner: documentation-engineer.
   - Verification: I re-read README.md:414 against check.sh:12-17 and 125-149.

FINDINGS BY OWNER
- infra-engineer: 1, 3
- experiment-engineer: 2
- documentation-engineer: 4

---
Orchestrator notes (not part of the agent's report):
- The four MINOR findings are carried, not fixed before the W1-K1 commit (window 1 waits on this commit; none affects
  a live run): 1 and 3 (infra-engineer) and 2 (experiment-engineer) go into the window-2 prep change set with the
  docs-check fixes; 4 goes to the documentation-engineer Phase 17 Part B list. The human may overrule.
- Next gate: the orchestrator runs scripts/check.sh (observed) before the human commits.
