STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 15 window 1 repair W1-K1 (infra part): fixed-size EMR with no managed-scaling policy, because EMR rejects min = max.

FILES CREATED:
- /home/majorandres/scholarchain/infra/terraform/modules/emr/tests/scaling_mode.tftest.hcl (5 offline `terraform test` runs using `mock_provider "aws"`)
- /home/majorandres/scholarchain/infra/terraform/modules/emr/.terraform.lock.hcl is an unintended artifact of my `terraform init` in the module directory (untracked in git status). I cannot delete files under my rules (law 8). The human can remove it, or the build can ignore it. The module's `.terraform/` directory is not listed in git status.

FILES MODIFIED (approximate line numbers; I did not re-read the files after the edits):
- infra/terraform/modules/emr/main.tf
  - Lines 3-5: header comment rewritten. Fixed mode now means no policy, no task group, no automatic scaling.
  - About lines 90-98: the policy resource now has `count = var.managed_scaling_enabled ? 1 : 0`, with a comment explaining EMR's 400 on min = max. The core group is unchanged (`instance_count = var.core_instance_count`). The cluster has no task group and no automatic-scaling resource, so fixed mode creates neither.
- infra/terraform/modules/emr/variables.tf
  - New `managed_scaling_enabled` (bool, default true), at about lines 76-81.
  - The `managed_scaling_min_units` validation changed from `<=` to strictly `<`, so a min = max policy is rejected at validation time.
  - The cost guards are unchanged: `core_instance_count` is 1..4 and `managed_scaling_max_units` is at most 4.
- infra/terraform/envs/course/main.tf, about lines 198-204: `managed_scaling_enabled = var.emr_core_nodes == null`. `core_instance_count` is still 2 or N. The scaling min and max are now the constants 2 and 4. The default (null) is still 2 core with policy 2..4.
- infra/terraform/envs/course/variables.tf, line 264: the `emr_core_nodes` description now says no policy, no task group, no automatic scaling.
- scripts/cleanup.sh
  - Lines 73-76 (header), 332-342 (comment) and 353-360 (logic).
  - The fixed shape is now "core 2 or 4 AND no policy in state". It passes `-var emr_core_nodes=N` and prints `PRECHECK emr: N core nodes, fixed size, no managed-scaling policy in state ...`.
  - The default shape (2 core with policy 2..4) is unchanged.
  - A policy with N core in fixed shape, a policy with min = max, or any other combination is refused. The refuse message names the policy in state.
- scripts/plan.sh: the help text at about lines 20-22 and the PLAN-SUMMARY line at about line 234 now say "fixed size, no managed-scaling policy". The `emr_core_nodes` record field is unchanged.
- infra/terraform/README.md: the cost-table rows at about lines 121-122, the comment at about line 584 and the cleanup paragraph at about line 681 now say "no managed-scaling policy". The "pinned min = max" and "N..N" wording is gone.

COMMANDS RUN:
- `terraform fmt -check -recursive` in infra/terraform
- `terraform validate` in envs/course
- `terraform -chdir=modules/emr init -backend=false` and `terraform -chdir=modules/emr test`
- `bash -n` and `shellcheck -x` on scripts/plan.sh and scripts/cleanup.sh
- Three `scripts/plan.sh` review plans (2, 4 and no `--emr-core-nodes`) with `AWS_PROFILE=scholarchain-ro`, `--out-dir /tmp/claude-1001/phase-15-plans-review`, names `w1k1-review-2core`, `w1k1-review-4core` and `w1k1-review-default`. I set `SCHOLARCHAIN_STATE_BUCKET` from a read-only `aws s3api list-buckets` call and `TF_VAR_budget_email` to a dummy `.invalid` address.
- Read-only `git status`, `git show`-free inspection and greps.
- Two of my own Bash attempts were blocked by the guard under rule W4 (an unresolvable `$VAR` write target). Both were scratch-copy and log-redirect commands, so I did not retry them or work around the block.

TEST RESULTS:
- `terraform test` in modules/emr passed 5 of 5 runs:
  - `fixed_2_core_has_no_policy`: policy count 0, core count 2.
  - `fixed_4_core_has_no_policy`: policy count 0, core count 4.
  - `default_has_policy_2_to_4`: policy count 1, core count 2, policy 2..4.
  - `policy_min_equal_max_is_rejected`: the variable validation fails for min = max.
  - `core_above_4_is_rejected`: the variable validation fails for 5 core.
- I did not run the test against the old module, so I have not shown it fails without the change. The attempt was blocked by the guard (see above). Reasoning only: the old module has no `managed_scaling_enabled` variable and always creates one policy, so those runs cannot pass there.

VALIDATION RESULTS:
- fmt -check: exit 0. validate: "The configuration is valid." `bash -n`: ok. `shellcheck -x`: clean, no output.
- Review plans, on a dirty tree and review-only. The state still holds the live window-1 cluster, which the human said is being destroyed. Each plan therefore shows `module.emr[0].aws_emr_cluster.this must be replaced`. The reason shown is `os_release_label = "2023.12.20261117.0" -> null # forces replacement`. Each plan also shows `budget_audit ... monthly will be updated in-place`, which is only my dummy email.
  - 2core: `Plan: 1 to add, 1 to change, 1 to destroy`. No `aws_emr_managed_scaling_policy` line appears. Checksum sha256=2bdce1b15760f00065e800e806a3900b4dd57b4f55c219fefbd452fe3ac80127.
  - 4core: `Plan: 1 to add, 1 to change, 1 to destroy`. The core group shows `instance_count = 2 -> 4` and no policy line. Checksum sha256=2516b05f925b1d58f02c19c665101476817d78308dc7d3c8f3e30e9dc59605cb.
  - default: `Plan: 2 to add, 1 to change, 1 to destroy`. It creates `aws_emr_managed_scaling_policy.this[0]` with minimum_capacity_units 2 and maximum_capacity_units 4. Checksum sha256=4cf4c9867341b1b9da587c09f68be1398bf6feb3a5b7e4f7b77a6649f66f35e2.
  - All three plans: no TASK group and no autoscaling resource.
  - These plans are not deployable (dirty tree), and they are not the plan to apply. Re-plan clean after the commit and after the old cluster is gone.
- cleanup.sh fixture check: not done. The precheck reads live `terraform state show` output, and the script has no hook for a fake state listing. The change is verified by `bash -n` and `shellcheck -x` only. A real test would need a stubbed `terraform` on PATH, which I did not build.

ASSUMPTIONS:
- With no policy, an instance-group cluster stays at its created size. This is the human's stated direction, and window 1 observed CORE 2/2 with no policy.
- The experiment-engineer runner `emr-pipeline.sh` already expects no policy in fixed mode. Its comments at lines 16 and 112 say "the cluster has NO policy" and refuse set-scaling in fixed mode. I did not verify the rest of that file.

RISKS:
- The plan on a live cluster wants to replace it, because of `os_release_label ... forces replacement`. I did not investigate it, and it is probably pre-existing provider behaviour: the config leaves the label null and the live cluster reports one. It matters for `cleanup.sh`. After a live apply, its change plan may show a cluster replacement. The existing step-5 refusal logic comes from the Phase 14 plans, which I did not re-read. Consider an `os_release_label` `ignore_changes` entry in a follow-up. That is an infra change I did not make, because it was out of scope.
- A fixed cluster created before this change would have no policy. Terraform would plan to add one only in default mode. The cleanup precheck handles it.
- The `.terraform.lock.hcl` artifact described above.

STILL ASSUMING A PINNED POLICY (listed only, not edited):
- experiments/manifests/exp-a-baseline.json:53, exp-b-scale-2core.json:52 and exp-b-scale-4core.json:52: the `emrScaling` text. Earlier grep context suggested these now say no autoscaling or no policy, but I did not read the `emrMinUnits` and `emrMaxUnits` fields. Check that those fields and the runner's live-policy comparison at emr-pipeline.sh around line 98 fit "no policy" (lib.sh:280 says `{}` or a missing key).
- docs/agent-runs/phase-15/* (decisions.md, review-report-d3.md, review-report-experiments.md, the diff patches, the agent reports and the window1 draft line 140, which says "live policy is already 2..2"): historical records. They are the human's and the orchestrator's, not mine.
- No matches under docs/ outside agent-runs, README.md, reports/ or .claude/commands in my grep. The grep patterns were min = max, N..N, 2..2, 4..4 and "pinned".

MANUAL ACTION REQUIRED:
- After the window-1 cluster is destroyed and the change is reviewed and committed, run a clean `scripts/plan.sh --analytics on --runtime off --emr-core-nodes 2 --emr-primary-type m5.xlarge --require-clean` for a signed plan.
- The human applies that plan and reviews it for any replacement.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none (the two W4 guard blocks above were only my own scratch commands)
NEXT GATE: code-reviewer review of the module, the root, `cleanup.sh` and `plan.sh`. Nothing here is IAM, KMS or security-group related. Then a clean-tree plan and the human's apply.

Plan summary: no signed plan was made. The three review-only plans above carry checksums and are not deployable. None has any destroy beyond the live-cluster replacement shown, and none has IAM changes.
Environment variables (names only): AWS_PROFILE, SCHOLARCHAIN_STATE_BUCKET, TF_VAR_budget_email
Human approval points: apply of the clean signed plan; removal of the stray lock file; decision on the `os_release_label` replacement noise.

---
Orchestrator notes (not part of the agent's report):
- The untracked infra/terraform/modules/emr/.terraform.lock.hcl dirties the tree (run-bounded-pipeline.sh and
  run-experiment.sh count untracked files). The human removes it or commits it before the pin commit; the orchestrator
  recommends removing it (the env root's lock file pins the providers for real plans; the module test re-creates it).
- The os_release_label replacement appears only because the review plans ran against the live window-1 cluster; a
  fresh create after toggles-off is unaffected. It matters only if a plan is ever made against a live cluster (e.g.
  between the B runs if analytics were not toggled off). Carried as an infra follow-up.
