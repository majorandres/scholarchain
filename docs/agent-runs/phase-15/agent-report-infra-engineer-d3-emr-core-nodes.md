STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 15 preparation, decisions D3 and D5 (fixed EMR sizes 2 and 4 core for experiments A and B; raise the core_instance_count guard to 4; plan.sh --emr-core-nodes; cleanup.sh carry; README)

FILES CREATED: none
FILES MODIFIED (all by Edit):
- /home/majorandres/scholarchain/infra/terraform/modules/emr/variables.tf
- /home/majorandres/scholarchain/infra/terraform/modules/emr/main.tf (header comment only)
- /home/majorandres/scholarchain/infra/terraform/envs/course/variables.tf
- /home/majorandres/scholarchain/infra/terraform/envs/course/main.tf
- /home/majorandres/scholarchain/infra/terraform/README.md
- /home/majorandres/scholarchain/scripts/plan.sh
- /home/majorandres/scholarchain/scripts/cleanup.sh
(git status also lists datasets/** and modules/storage/** changes. They are not mine and were already in the tree.)

COMMANDS RUN:
- terraform fmt -check -recursive in infra/terraform
- terraform init -backend=false, then terraform validate in envs/course
- terraform console -var emr_core_nodes=3, a local check of the allowlist with no AWS and no state
- bash -n and shellcheck -x on plan.sh and cleanup.sh
- plan.sh with bad values and --help
- git status --short and git diff -- infra scripts
- Read, Grep and Bash greps on the scripts

TEST RESULTS: no unit test framework applies to Terraform or scripts. See VALIDATION RESULTS.

VALIDATION RESULTS (observed):
- fmt -check: exit 0.
- validate: "Success! The configuration is valid."
- bash -n plan.sh and cleanup.sh: OK. shellcheck -x on both: exit 0, no findings.
- plan.sh --emr-core-nodes 3 prints "RESULT: FAIL usage: --emr-core-nodes must be 2 or 4" and exits 3.
- plan.sh --emr-core-nodes default exits 3 with the same message.
- plan.sh --emr-core-nodes with no value exits 3 with "needs 2 or 4".
- All three refusals happen before preflight, so no AWS call is made.
- plan.sh --help shows the new option and its documentation.
- terraform console -var emr_core_nodes=3 fails with "Invalid value for variable emr_core_nodes", so the root allowlist works.
- Not run: plan.sh against AWS, and any terraform plan. The cleanup.sh EMR state-show parsing is not run against a real state, so its sed patterns rest on the usual `terraform state show` layout and are unverified.

ASSUMPTIONS:
- Fixed mode keeps a policy pinned min = max = N instead of removing the policy. Reasons:
  - experiments/runners/emr-pipeline.sh:94-117 calls `get-managed-scaling-policy` and refuses if it fails or differs from the manifest.
  - With no policy, the get call errors, so the runner would stop with "could not read the managed-scaling policy". A pinned policy also needs no put-managed-scaling-policy.
  - A pinned policy is also visible evidence of fixed capacity.
- Pinned policy limits (module main.tf:88-98, unchanged), for N = 2 or 4:
  - minimum_capacity_units = N, maximum_capacity_units = N.
  - maximum_core_capacity_units = core_instance_count = N.
  - maximum_ondemand_capacity_units = N.
  - So managed scaling can add no task nodes.
- Omitted flag keeps Phase 14 behaviour: emr_core_nodes defaults to null, so nothing is passed. The root then sets 2 core nodes with scaling 2..4, and the record says emr_core_nodes=default. Experiment A (10k) should pass --emr-core-nodes 2 to get the pin.
- The flag is accepted with --analytics off and is simply unused, as with the Neptune class.

RISKS:
- The 4-core cost line in the README states the approved figure of about $1.12. By the table's own prices (5 x $0.24 + NAT $0.05 + EBS 5 x $0.02) the run is about $1.35 per hour, so the human's $1.12 looks low. I wrote both numbers in the README. The human should confirm the figure.
- Changing between 2 and 4 on a live cluster changes the core group and the policy in place. The README advises planning analytics off between sizes for clean runs. I did not verify in-place resize behaviour of the AWS provider, so read the plan for replacements.
- There is a new IAM-free but cost-relevant change: the guard in modules/emr/variables.tf now allows core_instance_count up to 4. I also added a validation that managed_scaling_min_units <= managed_scaling_max_units. The root only reaches these values through emr_core_nodes in {2, 4}.
- The README's 4-core row cell for "all day" is "n/a", since this is a run-window mode.

MANUAL ACTION REQUIRED:
- The human reviews the diff. The change is not security-relevant (no IAM, KMS, security group or bucket policy), but it raises a cost bound.
- Per the decision text, the guard message mentions "a change to the guard", and the guard hook (constitutional) may need factory-engineer if its text is meant to change. I did not touch it.
- Plans are made later with `scripts/plan.sh --analytics on --runtime off --emr-core-nodes 2|4 --name <name> --require-clean`, then deploy.sh with the checksum, as before.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer read of the diff (the cost-bound change), then human approval; the human commits. After that, experiment-engineer aligns the manifest (below).

Plan summary: plan not run. The work order forbids running plan.sh against AWS. No checksum, no add/change/destroy counts, no IAM changes. Expected effect of a later plan with analytics on: an aws_emr_cluster and an aws_emr_managed_scaling_policy plus the NAT, which are high-cost resources.

How emr-pipeline.sh reads the live policy (for experiment-engineer; I did not edit it):
- emr-pipeline.sh:94-100 reads `emr get-managed-scaling-policy` into `live_min` (MinimumCapacityUnits) and `live_max` (MaximumCapacityUnits), and prints both beside the manifest limits (SC_EMR_MIN_UNITS, SC_EMR_MAX_UNITS).
- emr-pipeline.sh:101-116 refuses when either differs from the manifest, unless SCHOLARCHAIN_EXP_SET_SCALING=yes, in which case it calls put-managed-scaling-policy.
- To avoid the put, the manifests should set SC_EMR_MIN_UNITS = SC_EMR_MAX_UNITS = 2 for experiment A and for the 2-core B run, and = 4 for the 4-core run. These equal the units, because the pinned policy's units are Instances and count core plus task nodes, with 0 task nodes.
- Core and task nodes count the same toward these units, and the primary is not counted.

Record readers: no change needed.
- scripts/lib/common.sh:163-168 `sc_record_value` greps one exact key (`^KEY=`) and ignores all other keys.
- deploy.sh:171-187 reads only commit, image_tag, tree_infra_scripts, tree_all, name, plan_file, plan_sha256, runtime_enabled and region.
- archive-evidence.sh:203 copies records whole.
- The grep over scripts/*.sh found no use of the new key anywhere else, and none of run-bounded-pipeline.sh reads plan records (the only record greps are in deploy.sh and archive-evidence.sh).

cleanup.sh: the analytics module can be in state at cleanup time, because the cluster self-terminates after 30 idle minutes but its resources stay in state until a plan removes them. So I added a carry step after the Neptune one, in cleanup.sh near line 328:
- It reads `terraform state show` of module.emr[N].aws_emr_cluster.this for the core instance_count, and of aws_emr_managed_scaling_policy.this for minimum and maximum units. These are read-only.
- 2 core with 2..4 means nothing is passed.
- N core pinned N..N for N in 2 or 4 passes `-var emr_core_nodes=N`, and prints a PRECHECK line.
- Any other combination, including an unparsable value or a missing policy, makes it REFUSE with "nothing was changed".

Environment variables (names only): AWS_PROFILE, SCHOLARCHAIN_STATE_BUCKET, TF_VAR_budget_email, SCHOLARCHAIN_TF_TIMEOUT_SECONDS (unchanged; no new ones).

Human approval points:
- Review the diff, which includes the guard raise from 2 to 4 for the EMR core count.
- Confirm the 4-core cost figure ($1.12 approved against about $1.35 by the table's prices).
- Review each later signed plan and apply it with the admin profile in a separate terminal.

Full diff: shown in the git diff output above (infra/terraform/README.md, envs/course/main.tf, envs/course/variables.tf, modules/emr/main.tf, modules/emr/variables.tf, scripts/cleanup.sh, scripts/plan.sh). Key parts:
- modules/emr/variables.tf: core_instance_count validation `<= 2` becomes `<= 4`. managed_scaling_min_units gains a validation `>= 1 && <= managed_scaling_max_units`.
- envs/course/variables.tf: new variable `emr_core_nodes` (number, default null, validation `var.emr_core_nodes == null ? true : contains([2, 4], var.emr_core_nodes)`).
- envs/course/main.tf, module "emr": `core_instance_count` and `managed_scaling_min_units` are `var.emr_core_nodes == null ? 2 : var.emr_core_nodes`. `managed_scaling_max_units` is `var.emr_core_nodes == null ? 4 : var.emr_core_nodes`.
- scripts/plan.sh: new `--emr-core-nodes` option, allowlist 2|4 with exit 3, `-var emr_core_nodes=N` only when given, record field `emr_core_nodes=2|4|default`, the step 5 line, the PLAN-SUMMARY line, and the usage header.
- scripts/cleanup.sh: the EMR carry block and its header comment.
- infra/terraform/README.md: two cost table rows (2-core and 4-core) and the run-order note under step 2.

---
Orchestrator notes (not part of the agent's report):
- The "$1.12 looks low" risk is a per-hour versus per-run confusion: $1.12 is experiment-engineer's per-RUN estimate
  (about 0.83 h of cluster life at about $1.35 per hour), and $0.83 is the 2-core per-run estimate (about 1 h at
  about $0.83 per hour). The orchestrator sent the agent a README-only correction (follow-up below, when it reports).
- "The guard" in the decision text is the Terraform validation in modules/emr/variables.tf, not the constitutional
  guard hook; no factory-engineer change is needed.
- Note for the run order: switching between 2 and 4 core on a live cluster may resize in place; the plan between the
  B sizes is made with analytics off first (EMR off between runs, L11), so each size is a fresh cluster.

## Follow-up report (README cost-row correction), verbatim

STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 15 D3 and D5, plus the coordinator's correction of the two EMR cost rows in infra/terraform/README.md. The earlier report still stands except for the cost-figure items below.

FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/infra/terraform/README.md (the two cost rows, lines 121 and 122, by Edit). Nothing else changed in this correction.
COMMANDS RUN: one grep to locate the rows. Terraform was not re-run, because the README is not Terraform.
TEST RESULTS: not applicable.
VALIDATION RESULTS: none for this edit. Earlier validation (fmt, validate, bash -n, shellcheck, plan.sh refusals) is unchanged, and none of it touches the README.

New README text, the changed cells only (table row 121 = 2-core, row 122 = 4-core):
- 2-core, rate cell: "Hourly rate about $0.83 (3 nodes x $0.24 = $0.72, EBS 3 x $0.02 = $0.06, NAT $0.05). Estimated cost per run, assuming a cluster life of about 1 hour: about $0.83 (approved, D3)"
- 2-core, daily cell for the NAT-on column: "about $0.83 per run hour"
- 4-core, rate cell: "Hourly rate about $1.35 (5 nodes x $0.24 = $1.20, EBS 5 x $0.02 = $0.10, NAT $0.05). Estimated cost per run, assuming a cluster life of about 0.83 hour: about $1.12 (approved, D3)"
- 4-core, daily cell for the NAT-on column: "about $1.35 per run hour"
The row labels, the $0.00 columns and the "n/a" cells are as before. The "approved figure looks low" text is gone.

ASSUMPTIONS: the approved figures are per run, with cluster lives of about 1 hour (2-core) and about 0.83 hour (4-core), as the coordinator stated. These durations come from the coordinator's message (experiment-engineer's table). I did not check them against that table.
RISKS: the comment in scripts/plan.sh and the usage text say "about $0.83 for the 2-core run, about $1.12 for the 4-core run". That is already a per-run wording, so it needs no change. The per-run figures hold only if the cluster lives for the assumed time. A longer life costs the hourly rate per extra hour, and the cluster idles out after 30 minutes without steps.
MANUAL ACTION REQUIRED: the human reviews the diff, as in the earlier report. Correction to that report: its risk about the 4-core figure looking low is withdrawn. $1.12 is a per-run figure and $1.35 is the hourly rate, so they do not conflict.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer read of the diff, then human approval.

Plan summary: plan not run (the work order forbids planning against AWS).
Environment variables (names only): none new.
Human approval points: as in the earlier report.

## Repair round 1 (code-reviewer findings 1 to 3, review-report-d3.md), verbatim

STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 15 D3 follow-up, code-reviewer findings 1 to 3 (all MINOR), by Edit, no AWS, no commits.

FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/scripts/plan.sh, /home/majorandres/scholarchain/scripts/cleanup.sh, /home/majorandres/scholarchain/infra/terraform/README.md (on top of the earlier D3 edits)

COMMANDS RUN: bash -n and shellcheck -x on both scripts, plan.sh --help, two refusal runs with TF_VAR_emr_core_nodes=4 (one without the flag, one with --emr-core-nodes 4), and an awk cell count of the README table rows 119-123. The guard did not block the `${TF_VAR_emr_core_nodes+x}` form, because it appears only in script file content. The refusal runs set the variable with an env prefix.

TEST RESULTS: not applicable.

VALIDATION RESULTS (observed):
- bash -n on both scripts: OK. shellcheck -x on both: exit 0, no findings.
- plan.sh --help lists emr-core-nodes (2 matching lines).
- TF_VAR_emr_core_nodes=4 with no flag: "RESULT: FAIL usage: TF_VAR_emr_core_nodes is set in the environment: unset it and use --emr-core-nodes 2|4", exit 3. It happens in argument validation, before preflight, so no AWS call.
- TF_VAR_emr_core_nodes=4 with --emr-core-nodes 4: same refusal, exit 3.
- README rows 119-123 each count 6 cells, matching the 6-column header.
- Not run: the cleanup.sh refusal. It sits after the SCHOLARCHAIN_STATE_BUCKET and TF_VAR_budget_email checks and before any terraform call, but it is shell-checked only, not executed.

Finding 1 (exact changed lines):
- scripts/plan.sh, in argument validation, before the --emr-core-nodes value check:
  `[[ -z "${TF_VAR_emr_core_nodes+x}" ]] || sc_usage_error "TF_VAR_emr_core_nodes is set in the environment: unset it and use --emr-core-nodes 2|4"`
  It is preceded by a two-line comment. It refuses whether or not the option is given, and prints the name only.
- scripts/cleanup.sh, step 1 preflight, right after the TF_VAR_budget_email check (before any terraform call):
  `[[ -z "${TF_VAR_emr_core_nodes+x}" ]] || refuse "TF_VAR_emr_core_nodes is set in the environment: unset it; cleanup carries the EMR size from the state itself"`
  It uses cleanup's own refuse (exit 2, "RESULT: REFUSED").

Finding 2 (comments and README text only, no logic change):
- scripts/cleanup.sh comment above the carry block now says "This carry serves a LIVE cluster. After the cluster has auto-terminated (30 idle minutes) while module.emr is still in the state, the refreshed change plan shows the cluster 'will be created', and cleanup still REFUSES at step 5 (as in the Phase 14 plans 7 to 9): the human first plans and deploys analytics off, which removes module.emr from the state, and then runs cleanup." The header comment gained the same point in two lines.
- The README Cleanup section had no EMR text, so I added a paragraph after the Neptune sentence. It says the EMR core count and scaling limits are carried (2 core with 2..4 passes nothing, N core pinned N..N passes emr_core_nodes, anything else refuses). It says this serves a live cluster only, that an already auto-terminated cluster makes cleanup refuse at the change plan so the human plans and deploys analytics off first, and that both scripts refuse when TF_VAR_emr_core_nodes is set.

Finding 3 (README rows 121-122, now 6 cells each):
- Row 121 label: "EMR fixed size, used by experiment A and the 2-core run of experiment B (decision D3, `scripts/plan.sh --emr-core-nodes 2`): 1 primary + 2 core `m5.xlarge`, policy pinned 2..2, no task nodes". Unit price cell: "Hourly rate about $0.83 (3 nodes x $0.24 = $0.72, EBS 3 x $0.02 = $0.06, NAT $0.05). Estimated cost per run, assuming a cluster life of about 1 hour: about $0.83 (approved, D3)". Then `$0.00`, `run-window mode, not a full day: about $0.83 per run hour`, `$0.00`, `n/a`.
- Row 122, unit price cell as before (hourly about $1.35, per run about $1.12 at about 0.83 hour). Then `$0.00`, `run-window mode, not a full day: about $1.35 per run hour`, `$0.00`, `n/a`. The duplicated `| $0.00 | n/a |` is removed.

ASSUMPTIONS: the cleanup refusal sits in preflight for every mode, including --list-only, so a set TF_VAR_emr_core_nodes also blocks listing. I judged that the safer behaviour.
RISKS: the cleanup.sh refusal and the EMR state-show parsing have never run against a real state.
MANUAL ACTION REQUIRED: the human reviews the diff. No security-relevant change.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer re-read, then human approval; the human commits.

Plan summary: plan not run (forbidden by the work order). No checksum or counts.
Environment variables (names only): TF_VAR_emr_core_nodes (new, refused when set), AWS_PROFILE, SCHOLARCHAIN_STATE_BUCKET, TF_VAR_budget_email, SCHOLARCHAIN_TF_TIMEOUT_SECONDS.
Human approval points: review the diff; review and apply each later signed plan with the admin profile in a separate terminal.

Orchestrator note: the diff after this round is docs/agent-runs/phase-15/diff-d3.patch (284 lines), sent to
code-reviewer for the re-review.

## Docs follow-up (`--max-units` in the worker run examples), verbatim

STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 15 vector budget, docs-only follow-up: the worker run examples now carry the required `--max-units N`.
FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/infra/terraform/README.md, /home/majorandres/scholarchain/infra/terraform/modules/runtime_compute/variables.tf
COMMANDS RUN: a sed and grep read of the three locations, and `terraform fmt -check modules/runtime_compute`.
TEST RESULTS: not applicable.
VALIDATION RESULTS: terraform fmt -check on modules/runtime_compute: exit 0, no output. The README is not validated. The grep for `--units` over infra and scripts found only these two places, so no script or other file carries the old example.

Changed lines:
- infra/terraform/README.md, intro to the run example (the line ending in "`EmbedMain`:" is now two lines): "`EmbedMain`. `--max-units N` is required: it bounds the units sent to Voyage in one run (the L4 total is 10,000), and a run without it exits 2 before any client is created (see `modules/rag/README.md`):"
- infra/terraform/README.md, the run-task override line: `--overrides '{"containerOverrides":[{"name":"worker","command":["run","--units","s3://<units file>","--max-units","<N>"]}]}'`
- infra/terraform/modules/runtime_compute/variables.tf, comment line: `# one-off task with \`aws ecs run-task\` and a command override (run --units s3://... --max-units N; the cap is required). This is`

ASSUMPTIONS: the facts about the required cap, exit 2 before any client, and the L4 total of 10,000 come from the coordinator's message. I did not check them against modules/rag.
RISKS: none new. This is a comment and docs change only.
MANUAL ACTION REQUIRED: none beyond the earlier review of the D3 diff.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer, then human approval; the human commits.

Plan summary: plan not run (docs and comment change).
Environment variables (names only): none.
Human approval points: none new.

Orchestrator note: the facts match agent-report-rag-engineer-max-units.md (required flag, exit 2 before any client).
A comment change in variables.tf produces no plan diff. Included in the final experiments/infra re-review diff.
