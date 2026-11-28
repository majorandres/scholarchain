STATUS: BLOCKED-ON
OWNER: code-reviewer
WORK ORDER: Phase 15 preparation, decisions D3 and D5. Read-only review of infra-engineer's uncommitted change set (modules/emr variables.tf and main.tf header, envs/course variables.tf and main.tf, infra/terraform/README.md, scripts/plan.sh, scripts/cleanup.sh) before the human's commit.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: These are reported, not observed. From the agent report: `terraform fmt -check -recursive` exit 0; `terraform validate` "Success!"; `bash -n` and `shellcheck -x` on plan.sh and cleanup.sh exit 0; `plan.sh --emr-core-nodes 3`, `default` and no value each exit 3 before preflight; `terraform console -var emr_core_nodes=3` fails the root validation. No plan was run against AWS, and the cleanup.sh state-show parsing was never run against a real state.
VALIDATION RESULTS: I read all seven files in full, plus scripts/lib/common.sh, experiments/runners/emr-pipeline.sh:60-139, terraform.tfvars, every required_version, docs/service-limits.md:110, reports/deployments/2026-11-23-course.md:115-214 (the Phase 14 live EMR shape and plans after termination), and the experiment-engineer planning report (the cost and duration table). I found no CRITICAL or MAJOR finding in the files as they stand. I found four MINOR findings.
ASSUMPTIONS:
- I could not check that EMR accepts MinimumCapacityUnits = MaximumCapacityUnits. Decision 3 gives agents no MCP tools, so I had no docs access. If EMR rejected it, the apply would create the cluster and then fail on the policy. The runner's `get-managed-scaling-policy` would then fail, and the runner refuses. That is safe, but costs one cluster start.
- The primary node is not counted in the capacity units. My evidence is the EMR docs as I recall them and the experiment-engineer report ("TotalNodes counts core and task only"). I did not check this against AWS.
- The sed ranges in cleanup.sh assume that `terraform state show` prints a block's attributes before its nested blocks, so `instance_count` comes before `ebs_config`'s closing `}`. I believe that is how Terraform 1.11 renders state, but I did not observe it.
RISKS:
- Run lengths. The per-run estimates assume a cluster life of 1 h (2 core) and 0.83 h (4 core). The Phase 14 tier-small run-6 cluster lived 1.68 h. A longer run costs the hourly rate ($0.83 or $1.35) for each extra hour.
- Resizing a live cluster. Changing between 2 and 4 core on a live cluster resizes the core group in place and replaces the policy. The README run-order note (lines 586-587) tells the human to plan analytics off between the two sizes. The per-plan PLAN-SUMMARY replacement section would show the policy replacement.
MANUAL ACTION REQUIRED: The human reviews the cost-bound raise from 2 to 4 core nodes (modules/emr/variables.tf:71), which D3 approved. The human reviews each later signed plan.
BLOCKED-ON OWNER: orchestrator
BLOCKED-ON EVIDENCE: The work order did not include the diff. The agent report says "Full diff: shown in the git diff output above" (agent report line 94), but no diff is in the archived report or the work order. I have no shell, so I cannot run `git diff`. Without the diff I reviewed the full current contents of the seven files. That is enough for checks 1 to 7. It is not enough to confirm that no other hunk changed in these files, for example elsewhere in the ~600-line README or in cleanup.sh outside lines 73-76 and 328-355. Missing: the output of `git diff -- infra/terraform scripts` at the tree under review. With that diff, I can confirm the hunks match the files I read and turn this into APPROVE, unless the diff shows changes I have not seen.
NEXT GATE: The orchestrator supplies the diff and I re-check only the hunks. The four MINOR findings below do not block. Then the human approves and commits. Then experiment-engineer aligns the manifests: SC_EMR_MIN_UNITS = SC_EMR_MAX_UNITS = N.

VERDICT: REQUEST_CHANGES. The gate is not cleared because the diff was not supplied, and the only blocker is the orchestrator. In the files as read, no CRITICAL or MAJOR finding remains, so the change would qualify for APPROVE once the diff confirms it has no hunks I have not seen.

Answers to the seven checks:
1. Pinned mode fixes capacity. Holds.
   - With N in {2,4}, the root (envs/course/main.tf:201-203) passes core_instance_count = min = max = N.
   - The module (modules/emr/main.tf:93-99) sets unit_type "Instances", minimum = maximum = N, maximum_core = core_instance_count = N, and maximum_ondemand = max = N.
   - The core group starts with N nodes (main.tf:69-72). core ≤ N and core + task = N, so the task count is 0.
   - The primary is not counted (see assumption 2). The Phase 14 live default was 2 core with 2..4 and scaled to a TASK node. Pinning removes that headroom.
   - emr-pipeline.sh:98-101 compares MinimumCapacityUnits and MaximumCapacityUnits with the manifest. Manifests with min = max = N match without a put.
2. Omitted flag. No diff. emr_core_nodes defaults to null, so the root passes 2, 2 and 4. These equal the module defaults (variables.tf:68, 79, 90) and the Phase 14 live shape (deployment report line 115: core 2, min 2, max 4, max core 2, max on-demand 4). No attribute changes. The new min ≤ max validation passes for 2 ≤ 4. I cannot confirm the prior root block text without the diff.
3. Allowlist at both layers. Holds.
   - plan.sh:132-134 exits 3 before preflight at line 142, so no AWS call is made.
   - The root validation is at variables.tf:268-271.
   - The -var is passed only when the option is given (plan.sh:185-186). The record value is only 2, 4 or the literal "default".
   - `sc_record_value` (common.sh:163-168) matches the key exactly, so deploy.sh is unaffected. One spoofing path remains: finding 1.
4. Module guard. The module is called only from envs/course/main.tf:185, and only with values from {2,4} or the defaults 2/2/4. The cross-variable validation at variables.tf:82 is correct and needs Terraform ≥ 1.9. Every required_version in the repo is ">= 1.11.0, < 2.0.0".
5. cleanup.sh carry.
   - It uses only read-only `state show`.
   - The regexes cannot confuse maximum_capacity_units with maximum_core_ or maximum_ondemand_.
   - An unparsable value or a missing policy gives REFUSED (exit 2).
   - It is independent of the K31 Neptune block, which runs first and may refuse first.
   - Under set -e and pipefail, a failing `state show` aborts the script with terraform's exit code and no RESULT line. The Neptune block already had the same pattern.
   - The default 2 / 2..4 case passes nothing.
   - In a Phase 14-style state (cluster idle-terminated but still in state), the carry itself does not refuse, because state show reads the stored values. The run still refuses later at the change plan: see finding 2.
6. README cost figures. They are consistent:
   - 2 core: 0.72 + 0.06 + 0.05 = $0.83 per hour, times 1 h = $0.83.
   - 4 core: 1.20 + 0.10 + 0.05 = $1.35 per hour, times 0.83 h ≈ $1.12.
   - Both match the experiment-engineer table (lines 97-98) and the per-run wording at plan.sh:26-27.
   - Row 122's table layout is malformed: see finding 3.
7. Replacements. A change of emr_core_nodes affects only module.emr. aws_emr_managed_scaling_policy is replaced, which also happened in every Phase 14 analytics-on plan. The core instance_count updates in place. Nothing feeds a stateful or unrelated resource.

FINDINGS (ranked, most severe first)
| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MINOR | /home/majorandres/scholarchain/scripts/plan.sh:185-186, 184, 231, 243 | `export TF_VAR_emr_core_nodes=4` is left in the human's shell after a B run. Then `scripts/plan.sh --analytics on --runtime off --name x --require-clean` is run without `--emr-core-nodes`. | plan.sh passes no -var, so Terraform reads the environment variable. It passes the validation at variables.tf:269, and the plan builds 4 core nodes pinned 4..4. The signed record, the step-5 line and the PLAN-SUMMARY all say `emr_core_nodes=default`, described as "2 core with managed scaling 2..4". The record misstates the cluster size, which breaks the provenance of experiment A and B evidence. The cost stays within the approved bound. emr_core_nodes is the only plan.sh variable not always passed with -var; the -var always overrides TF_VAR_* for the others. In the same state, cleanup.sh's default path fails safe: the policy replacement is refused at line 378. A suggested fix is to refuse when `TF_VAR_emr_core_nodes` is set, in plan.sh and in cleanup.sh. | infra-engineer | Re-read plan.sh:68-69, 107-112, 132-134, 185-196 and 243. terraform.tfvars does not set the variable. No other `TF_VAR_` handling exists in scripts/ besides budget_email. |
| 2 | MINOR (pre-existing behaviour; the new comment implies otherwise) | /home/majorandres/scholarchain/scripts/cleanup.sh:328-334 (comment); 284-287 and 372-381 (logic) | `--list-only` or `--yes-destroy-course` while module.emr is still in state after the cluster idle-terminated. | The carry reads the stored 2 and 2..4, so it passes. The change plan then refreshes, and the terminated cluster drops out of state. With analytics_enabled=true, the plan shows the cluster "will be created" (n_add ≥ 1), so the run is REFUSED at step 5. Phase 14 plans 7 to 9 show this exact refresh result: cluster "will be created", policy "must be replaced". So the comment's premise that module.emr can be in state at cleanup time, and that the carry handles it, does not lead to a working cleanup. The run fails safe, and nothing is changed. The workaround is the Phase 14 practice of planning and deploying analytics off first. | infra-engineer | Re-read cleanup.sh:284-287, 335-355 and 371-381, and reports/deployments/2026-11-23-course.md:128, 144 and 208. |
| 3 | MINOR | /home/majorandres/scholarchain/infra/terraform/README.md:122 (also :121) | Rendering or parsing the cost table. | Row 122 has 8 cells against the 6-column header: `| $0.00 | n/a |` is duplicated at the end. GFM drops extra cells, so it renders correctly only by chance, and stricter parsers mis-render it. Rows 121 and 122 also put "per run hour" figures in the "Only analytics_enabled, per day" column. Row 121's label names only experiment B, but D5 also uses it for experiment A. | infra-engineer | I counted the cells on line 122 against the header at line 107. |
| 4 | MINOR | /home/majorandres/scholarchain/docs/service-limits.md:110 | A reader looks up the EMR core-count limit. | The line says "validation allows at most 2" core nodes. The limit is now at most 4 (modules/emr/variables.tf:71). The line also still says `m5.large`, which was already stale before K9. The documentation drifts from the implementation. This file is outside the change set, but this change makes it false. | documentation-engineer | Grep of docs/ excluding agent-runs. Line 110 is the only hit. |

FINDINGS BY OWNER
infra-engineer: 1, 2, 3
documentation-engineer: 4
orchestrator (not a finding, gate blocker): supply `git diff -- infra/terraform scripts` for the tree under review.

Ownership: every changed file is under infra/terraform/** or scripts/**, which infra-engineer owns. git status shows no constitutional file modified. The datasets/** and modules/storage/** changes were excluded as instructed.

---
Orchestrator notes (not part of the agent's report):
- The diff was missing from the work order (my omission). Findings 1 to 3 were sent back to infra-engineer for a
  repair round; after it, the orchestrator writes `git diff -- infra/terraform scripts` to
  docs/agent-runs/phase-15/diff-d3.patch and asks for a re-review of the hunks only.
- Finding 4 (docs/service-limits.md:110) goes to the Phase 17 Part B list (documentation-engineer), with the K9
  m5.large drift already listed there.

## Re-review (round 2, with diff-d3.patch), verbatim

STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 15 D3/D5 re-review (read-only). Three tasks: confirm that the diff `docs/agent-runs/phase-15/diff-d3.patch` matches what I reviewed in round 1, re-check infra-engineer's repairs of findings 1 to 3, and give the final verdict.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: All results here are as reported, not observed, and I never saw a command pass.
- infra-engineer reports that `plan.sh` exits 3 when `TF_VAR_emr_core_nodes` is set, both with and without `--emr-core-nodes`.
- The new refusal in `cleanup.sh` was not run.
- Round 1 results, also reported only: `fmt -check` exit 0, `validate` success, `bash -n` and `shellcheck -x` exit 0, and the `plan.sh` refusals exit 3.
VALIDATION RESULTS:
- I read all 284 lines of `/home/majorandres/scholarchain/docs/agent-runs/phase-15/diff-d3.patch`. I also compared the current files against it at `plan.sh:132-134`, `cleanup.sh:209`, README rows 119-122 and README line 684.
- **The diff matches what I reviewed. There are no hunks I had not seen.** Every hunk is either a part I read in full in round 1, or one of the three repairs.
  - The README has 3 hunks: the cost rows, the step-2 run-order note, and the new Cleanup paragraph at about line 679.
  - `envs/course/main.tf` adds only the D3 comment and the three module arguments.
  - `variables.tf` adds only the `emr_core_nodes` variable.
  - `modules/emr/main.tf` changes only the 2-line header comment.
  - `modules/emr/variables.tf` changes only the guard (2 to 4), one description, and the new check that the minimum does not exceed the maximum.
  - `cleanup.sh` adds the header comment, the `TF_VAR` refusal and the EMR carry block.
  - `plan.sh` adds the usage text, the option, the `TF_VAR` refusal, the allowlist, `core_var`, the step-5 line, the PLAN-SUMMARY text and the record line.
  - No constitutional file and no file outside infra-engineer's paths is in the diff.
- **Check 2 is now confirmed from the diff.** Before this change, the `emr` call in the root module passed no core or scaling arguments, so it used the module defaults of 2 core nodes and scaling 2 to 4. The new default path passes those same values explicitly. That means no attribute changes when the flag is omitted, which matches the Phase 14 live shape.
- **Repair 1 (TF_VAR spoofing) is verified.**
  - `plan.sh:134` runs `[[ -z "${TF_VAR_emr_core_nodes+x}" ]] || sc_usage_error`. It sits in the argument-validation block, before the step-1 preflight and before any AWS call, and exits 3. The `+x` test also catches a variable that is set but empty. It refuses whether or not the option is given.
  - `cleanup.sh:209` makes the same test in preflight, before `init`, and exits 2 with nothing changed. It also applies in list mode.
  - The README states both refusals at line 684.
- **Repair 2 (the idle-terminated cluster) is verified.** The header comment (`cleanup.sh` diff lines 133-134), the block comment (diff lines 152-160) and the README Cleanup paragraph now say three things. The carry only helps while the cluster is live. After an idle termination, cleanup still refuses at the change plan. The human must plan and deploy analytics off first. This matches the code in `cleanup.sh` (steps at lines 284-287 and 378-381), which is unchanged, and the evidence from Phase 14 plans 7 to 9.
- **Repair 3 (README rows) is verified.** Rows 121 and 122 now have 6 cells each, matching the header. Row 121 names experiment A. The per-day column now says "run-window mode, not a full day". The cost arithmetic is unchanged and consistent: about $0.83/h × 1 h ≈ $0.83, and about $1.35/h × 0.83 h ≈ $1.12.
ASSUMPTIONS:
- These carry over from round 1 and remain unverified: EMR accepts a scaling policy with minimum equal to maximum; the primary node is not counted in the capacity units; and `terraform state show` prints attributes before nested blocks, which the `cleanup.sh` parsing relies on.
- If EMR rejected minimum = maximum, the apply would fail at the scaling policy, and the experiment runner would refuse when it cannot read the policy. That fails safe, at the cost of one cluster start.
RISKS:
- **Other override routes (residual, not new).** `TF_CLI_ARGS` and `TF_CLI_ARGS_plan` can inject a `-var` for any root variable, including the toggles, and neither script checks them. This was true before this change and is not specific to it. A `*.auto.tfvars` file in `envs/course` would show up as an untracked file and fail `--require-clean`, unless it were ignored by git. No rule in `.gitignore` names tfvars.
- **Run length.** The per-run cost figures assume cluster lives of 1 h and 0.83 h. The Phase 14 tier-small cluster lived 1.68 h.
- **Cosmetic.** `cleanup.sh` diff line 158 is one comment line that is longer than the surrounding wrap.
- **Finding 4** (`docs/service-limits.md:110` says core nodes are capped at 2) is deferred to Phase 17 Part B with documentation-engineer, as the coordinator routed it.
MANUAL ACTION REQUIRED:
- The human reviews the cost-bound raise from 2 to 4 core nodes (`modules/emr/variables.tf:71`), which decision D3 approved, and reads each later signed plan.
- Before planning or cleaning up, unset `TF_VAR_emr_core_nodes` if it is set.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The human approves and commits this change set. Then experiment-engineer aligns the manifests so the minimum and maximum scaling units both equal N (`SC_EMR_MIN_UNITS = SC_EMR_MAX_UNITS = N`). Finding 4 goes to documentation-engineer in Phase 17 Part B.

VERDICT: APPROVE

FINDINGS (ranked, most severe first)
| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | closed | `/home/majorandres/scholarchain/scripts/plan.sh:132-134`; `/home/majorandres/scholarchain/scripts/cleanup.sh:209` | `export TF_VAR_emr_core_nodes=4`, then run `plan.sh` without the flag | Now refused (exit 3 and exit 2) before any AWS call, so the plan record can no longer say "default" while the plan uses 4 core nodes. | infra-engineer | Re-read the diff hunks and the current lines |
| 2 | closed | `/home/majorandres/scholarchain/scripts/cleanup.sh` header and EMR block comments; README Cleanup paragraph (README line 684 area) | Cleanup run after an idle termination while `module.emr` is still in state | The behaviour (refuses at the change plan) is unchanged and fails safe. The documentation now states it and gives the human step (plan analytics off first). | infra-engineer | Re-read the diff lines 133-134, 152-160 and 32-37 |
| 3 | closed | `/home/majorandres/scholarchain/infra/terraform/README.md:121-122` | Rendering the cost table | 6 cells per row, matching the header; row 121 names experiment A; the column wording is fixed. | infra-engineer | Counted the cells against the header at line 107 |
| 4 | MINOR (open, deferred) | `/home/majorandres/scholarchain/docs/service-limits.md:110` | A reader looks up the EMR core-node limit | It still says "validation allows at most 2", which is now stale. | documentation-engineer | Unchanged since round 1; routed to Phase 17 Part B |

FINDINGS BY OWNER
infra-engineer: 1, 2, 3 (all closed)
documentation-engineer: 4 (open, MINOR, deferred to Phase 17 Part B)

Orchestrator note: D3 APPROVE. Residual risk (TF_CLI_ARGS overrides, pre-existing) and the unverified EMR
min = max acceptance go to the gate list; the first B plan and apply verify the latter.
