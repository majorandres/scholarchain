STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 15 review of change set W1-K1 (uncommitted working tree on HEAD ce13354): fixed-size EMR with no managed-scaling policy, and the runner's describe-cluster capacity read.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: All reported by the authors, none observed by me. infra-engineer: `terraform test` in modules/emr passed 5/5; fmt -check, validate, bash -n and shellcheck were clean; three review plans (2, 4, default) on a dirty tree. experiment-engineer: test-fixed-size.sh passed 18/0; validate_manifests.py PASS (9 manifests); bash -n and shellcheck clean. Neither author ran its test against the old code.
VALIDATION RESULTS: Everything below comes from reading these files: diff-w1k1.patch, modules/emr/{main,variables}.tf, envs/course/main.tf:195-205, envs/course/variables.tf:263-270, scaling_mode.tftest.hcl, scripts/cleanup.sh:200-435, scripts/plan.sh, scripts/check.sh, scripts/lib/common.sh, scripts/run-experiment.sh, experiments/runners/{emr-pipeline.sh,lib.sh}, experiments/tests/test-fixed-size.sh, and the three manifests. I also grepped scripts/**, experiments/**, load-tests/**, infra/**, docs/*.md, README.md and reports/**.
ASSUMPTIONS:
- `terraform state list` prints a counted resource with its index (`...aws_emr_managed_scaling_policy.this[0]`).
- When `count` is added to an existing resource, Terraform moves `this` to `this[0]` on its own.
- Finding 1 depends on both. Both are standard Terraform behaviour, but I did not observe them here.
RISKS:
- (a) Not verified by me, and not caused by this diff. infra-engineer reports `os_release_label -> null # forces replacement` on the live cluster. If that holds, cleanup.sh step 5 refuses for any live cluster, whatever the fix to finding 1.
- (b) run-experiment.sh:128-130 accepts an approvedCommit that is HEAD or an ancestor of it. The old pin 3a15d71 will therefore still pass after this commit, even though the manifests' text and metrics changed. The re-pin is a human step that nothing enforces.
- (c) The fixed-size gate reads describe-cluster once, with no retry (exp_aws_once). A transient error refuses the run. That fails closed, but it may need a re-run.
- (d) exp-b-scale-4core refuses until all 4 core nodes are running. Start it once the cluster is WAITING.
MANUAL ACTION REQUIRED: Remove the stray infra/terraform/modules/emr/.terraform.lock.hcl (a human step; see finding 6). Re-pin approvedCommit after the commit.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: infra-engineer fixes finding 1, ideally with a stubbed-terraform fixture test (finding 2). Then a code-reviewer re-review of scripts/cleanup.sh, then the human commit.

VERDICT: REQUEST_CHANGES

FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MAJOR | /home/majorandres/scholarchain/scripts/cleanup.sh:343 (classification at 354-361) | A live default-mode cluster created or applied under the new config. The state list holds `module.emr[0].aws_emr_managed_scaling_policy.this[0]` (the resource now has `count`, modules/emr/main.tf:95). The regex `'^module\.emr\[[0-9]+\]\.aws_emr_managed_scaling_policy\.this$'` needs `this` at the end of the line, so it never matches `this[0]`. | emr_policy is empty, so the default branch (354) fails (pmin ""). The elif at 356 (core 2 and `-z emr_policy`) then classifies the default cluster as FIXED. It prints "fixed size, no managed-scaling policy in state" and passes `-var emr_core_nodes=2`. The change plan then destroys policy `this[0]`, because managed_scaling_enabled becomes false, so step 5 always refuses (n_destroy != 0). The same misclassification applies to 4 core plus a policy. It fails closed and nothing is deleted. But the precheck no longer "accepts exactly the default shape": its default branch can only match a state written before this change. Cleanup can no longer handle the most common live shape, and --list-only reports the wrong shape. The README Cleanup paragraph (infra/terraform/README.md:680-682) describes behaviour that no longer holds. Fix: match `\.this(\[0\])?$`. | infra-engineer | I re-read lines 342-361, the `count` at main.tf:95, and the fact that before_file is `terraform state list` (line 249). |
| 2 | MINOR | /home/majorandres/scholarchain/scripts/cleanup.sh:342-361 (no test) | Any precheck change | Nothing tests the EMR precheck. A fixture with a stubbed `terraform` on PATH that returns a state list containing `...this[0]` would have caught finding 1. My judgement: leaving it untested is not acceptable, because the script is human-only, destructive and gated on cost. | infra-engineer | infra-engineer's report says no fixture test exists, and I confirmed it: there is no scripts/tests/. |
| 3 | MINOR | /home/majorandres/scholarchain/experiments/tests/test-fixed-size.sh:61-68, 108-109 | Change emr-pipeline.sh:111 from `==` to `!=`, or drop the SET_SCALING refusal at lines 113-114 while keeping its message text in a comment | The test still passes 18/18. `step2` copies the runner's step-2 glue. The branch selection and the SET_SCALING refusal are checked only by `grep -q` for text in the file. The lib functions (exp_emr_capacity, exp_check_fixed_size) are the real code. I verified by reading that the `\|\| exit $?` glue works: sc_refuse writes to stderr and exits 2 in the subshell, the assignment returns 2, the runner exits 2, and the EXIT trap still runs. No test exercises that path. | experiment-engineer | I re-read the test, emr-pipeline.sh:104-135 and common.sh:36-39. |
| 4 | MINOR | /home/majorandres/scholarchain/infra/terraform/modules/emr/tests/scaling_mode.tftest.hcl (whole file) vs /home/majorandres/scholarchain/infra/terraform/envs/course/main.tf:202 | Invert line 202 to `managed_scaling_enabled = var.emr_core_nodes != null` | The module test still passes. Fixed mode would then create a 2..4 policy, and default mode would have none. Only the reported review plans cover the root wiring. The module test is real (not a copy) and would fail on the old module: there is no such variable there, the resource has no count, and the old `<=` validation lets min = max through. | infra-engineer | I re-read the test and the root lines 195-205. |
| 5 | MINOR | /home/majorandres/scholarchain/scripts/check.sh:107-138 | `scripts/check.sh` | Neither new test runs in the validation gate. Gate 2 runs only bash -n and shellcheck on experiments/**/*.sh. Gate 3 runs fmt and validate on the roots only, with no `terraform test`. A regression in either path passes check.sh. | infra-engineer | I re-read check.sh gates 2 and 3. |
| 6 | MINOR | /home/majorandres/scholarchain/infra/terraform/modules/emr/.terraform.lock.hcl (untracked) | `plan.sh --require-clean`, `deploy.sh`, or `run-experiment.sh` on the next commit, if the file is still present | The untracked file makes the tree dirty. plan.sh:155-163, deploy.sh:168 and run-experiment.sh:111 then refuse. That fails closed, but it blocks the clean plan and the runs. .gitignore ignores only `.terraform/`. | infra-engineer created it as a side effect; removal is a human step | git status, .gitignore:37, and the tree checks I grepped |

Other checks the work order asked about. None of these produced a finding:
- Terraform:
  - Fixed mode (`emr_core_nodes` 2 or 4) sets count 0 on the policy. The cluster has no task group and no `autoscaling_policy` on the core group.
  - Default mode is unchanged: core 2, policy 2..4, max core 2, on-demand max 4.
  - The cost guards are intact in both modes: the root allowlist is {2, 4}, module core is 1..4, and max units are at most 4.
  - A min = max policy is impossible: the module validation is now strict `<`, and the root passes the constants 2 and 4.
  - In plan.sh only comments and the PLAN-SUMMARY echo changed. The record field (line 246) and the refusals (lines 132-136 and 163) are unchanged.
- Runner:
  - Fixed mode is chosen only when the manifest min equals max.
  - It fails closed when describe-cluster fails or returns no groups or empty groups.
  - It makes no AWS write in fixed mode, and SET_SCALING is refused.
  - The min < max body is byte-identical to before.
  - The jq at lib.sh:297 parses as intended, because `|` binds loosest.
  - The sampler now records MASTER and CORE running counts. Failed reads are visible through readError, and they are counted in samplesWithoutInstanceGroups.
- Manifests: the diff changes only the title, purpose, emrScaling, dependencies and one metrics entry. Limits, ceilings, caps and approvedCommit are unchanged. The validator pass is reported, not observed.
- No code left in scripts/**, experiments/**, load-tests/** or infra/** calls `list-instance-groups` or assumes a pinned policy. What remains is historical text in reports/deployments/2026-11-23-course.md, and in exp-c-embedding-backlog.json:58 ("A and B are pinned"), which still reads correctly as "fixed".
- Ownership: experiments/** belongs to experiment-engineer, and infra/terraform/** and scripts/** belong to infra-engineer. No constitutional file and no IAM, KMS or security-group change is touched.

FINDINGS BY OWNER
infra-engineer: 1, 2, 4, 5, 6 (for 6, the human removes the file)
experiment-engineer: 3

---
Orchestrator notes (not part of the agent's report):
- Finding 1 confirmed by the orchestrator: scripts/cleanup.sh:343 anchors `\.this$`.
- Routed: infra-engineer (1, 2, 4, 5, and the os_release_label question from risk (a), investigate and report);
  experiment-engineer (3) after its read-only docs check finishes (its files are disjoint from infra-engineer's).
- Risk (b) (an old approvedCommit still passes as an ancestor): the human re-pins after the commit as planned; noted
  for the gate.
