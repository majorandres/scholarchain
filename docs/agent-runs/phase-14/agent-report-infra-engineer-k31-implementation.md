STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 14, decision K31, option 2a. Expose neptune_instance_class (allowlist db.t4g.medium and db.r6g.large), wire it through scripts/plan.sh, and update the README. No AWS calls, no plan run, nothing committed.

FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/infra/terraform/envs/course/variables.tf
- /home/majorandres/scholarchain/infra/terraform/envs/course/main.tf
- /home/majorandres/scholarchain/scripts/plan.sh
- /home/majorandres/scholarchain/infra/terraform/README.md

COMMANDS RUN:
- terraform fmt -check -recursive (in infra/terraform)
- terraform init -backend=false -input=false and terraform validate (in envs/course)
- bash -n scripts/plan.sh
- shellcheck scripts/plan.sh, and shellcheck -x scripts/plan.sh
- scripts/plan.sh --help
- scripts/plan.sh --neptune-instance-class db.r6g.xlarge
- scripts/plan.sh --neptune-instance-class (flag with no value)
- git diff --stat and git diff, limited to infra and scripts

TEST RESULTS: There are no tests of plan.sh under scripts/. I did not run sbt, since no Scala changed.

VALIDATION RESULTS (observed):
- fmt -check exited 0.
- init -backend=false exited 0. validate printed "Success! The configuration is valid."
- bash -n exited 0.
- Plain shellcheck reported only SC1091 (info, "not following lib/common.sh"). I did not check whether that note existed before my change. shellcheck -x exited 0 with no findings.
- --help prints the new usage line and the new option text.
- `--neptune-instance-class db.r6g.xlarge` printed "RESULT: FAIL usage: --neptune-instance-class must be db.t4g.medium or db.r6g.large" and exited 3.
- `--neptune-instance-class` with no value printed "RESULT: FAIL usage: ... needs db.t4g.medium or db.r6g.large" and exited 3.
- Both refusals happen before the preflight and before any AWS or terraform step. The guard blocked nothing.

CHANGES
1. variables.tf: new `neptune_instance_class`. It is a string, default db.t4g.medium, validated against exactly ["db.t4g.medium","db.r6g.large"]. The description names K31 and says the larger class is for bulk-load windows only. I also reworded the `neptune_capacity_mode` description, which hardcoded "db.t4g.medium".
2. main.tf: the neptune module call now passes `instance_class = var.neptune_instance_class`.
3. plan.sh:
   - The new flag has a default and an allowlist check that calls sc_usage_error (exit 3), including when the value is missing.
   - It is passed as `-var neptune_instance_class=...`.
   - It appears in the step-5 line and in the PLAN-SUMMARY line.
   - The record gets a new field `neptune_instance_class=<value>`, placed after emr_primary_instance_type.
   - The header and usage text are updated.
4. deploy.sh: unchanged. It applies the saved plan and reads only named record fields (name, plan_file, plan_sha256, runtime_enabled, region, tree states), so the new field does not affect it. It prints only `plan= sha256= runtime_enabled=`. Adding the class there would be a one-line change, but I judged it not clearly needed, because the signed record and the PLAN-SUMMARY already state it. Say if you want it.
5. README:
   - Step 6 shows `--neptune-instance-class db.r6g.large`, with a comment to plan back to the default or toggle off afterwards. The comment says a class change on a live cluster is an in-place modify with a reboot (apply_immediately), not a replace.
   - The cost table has a new db.r6g.large row, with the price marked "see the cost log" and "price not verified here". Please fill in the real price.
   - The "Neptune: provisioned versus serverless" paragraph mentions the variable and the flag.
6. Consistency check: I grepped for t4g.medium in scripts and infra/terraform. The remaining mentions are the module default (modules/neptune/variables.tf), correct README text about the default class, and the cost rows. cleanup.sh passes only the toggle variables and needs no change. There is no other Neptune-size validation or known-limits list to update.

ASSUMPTIONS:
- The module's `instance_class` input has no validation of its own, so the env-level allowlist is the only gate.
- db.r6g.large is orderable for engine 1.4.8.1. That comes from my earlier read-only check (count 2) and was not re-run today.

RISKS:
- Cost: db.r6g.large costs roughly 3 to 4 times the hourly rate of db.t4g.medium, going by my earlier unverified recollection. The cost log and the phase bound must account for it.
- If the plan is left on db.r6g.large past the load window, the cost keeps accruing. The default is db.t4g.medium, so a plan without the flag returns to it.
- The memory failure may come from the data's shape rather than from instance size. A larger instance may still fail on a bad record.
- No IAM, KMS, security group or policy change, so no code-reviewer security gate is triggered.

MANUAL ACTION REQUIRED:
- The human commits these changes. plan.sh --require-clean refuses a dirty tree.
- The human runs tomorrow's plan with scholarchain-ro, reviews it, then applies with the admin profile.
- The orchestrator or human fills in the db.r6g.large price in the README and the cost log.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human commit, then plan: `scripts/plan.sh --analytics off --runtime on --neptune-instance-class db.r6g.large --name <n> --require-clean`. After that, human review and approval, and a deploy.sh run by the human.

Plan summary: plan not run, as ordered. The prediction below comes from reading the code, not from a plan.
- Command (after the commit): scripts/plan.sh --analytics off --runtime on --neptune-instance-class db.r6g.large --name <n> --require-clean
- Expected counts, from the current state (both toggles off, runtime-gated resources destroyed last night): Plan: 31 to add, 0 to change, 0 to destroy.
  - 9 in the Neptune module
  - 3 in network (NAT gateway, EIP, app egress route)
  - 19 in runtime_compute
- The Neptune writer (aws_neptune_cluster_instance.writer) will show instance_class = "db.r6g.large". The cluster is created fresh, so the instance class is an add, not a modify.
- Stateful replacements: none expected. The Neptune cluster appears as an add only.
- IAM changes: the Neptune module and runtime_compute roles and policies come back as adds (the bulk-load role, the reader and loader attachments, and the ECS roles if they sit in the gated modules). They match what last night's destroy removed.
- High-cost resources: NAT gateway, EIP, Neptune cluster and instance, ECS services, API Gateway VPC link.
- Any change or destroy count above 0 is unexplained and should be investigated before approval. The Cloud Map health_check_custom_config ignore from K30 should keep that perpetual diff out.
- The checksum comes from the real plan.

Environment variables (names only): AWS_PROFILE, SCHOLARCHAIN_STATE_BUCKET, TF_VAR_budget_email, SCHOLARCHAIN_TF_TIMEOUT_SECONDS.

Human approval points: committing the change. Reviewing tomorrow's plan counts and the db.r6g.large cost. Applying with the admin profile. Planning back to the default or toggling off after the load window.

git diff --stat (infra, scripts):
 infra/terraform/README.md                | 11 +++++++++--
 infra/terraform/envs/course/main.tf      |  1 +
 infra/terraform/envs/course/variables.tf | 12 +++++++++++-
 scripts/plan.sh                          | 19 +++++++++++++++++--
 4 files changed, 38 insertions(+), 5 deletions(-)

Full diff (infra, scripts):

```diff
diff --git a/infra/terraform/README.md b/infra/terraform/README.md
@@ -119,6 +119,7 @@
 | Neptune `db.t4g.medium` (pick, price confirmed 2026-11-22) | ... (unchanged) |
+| Neptune `db.r6g.large` (bulk-load windows only, decision K31; 16 GiB; price not verified here, see the cost log) | see the cost log | $0.00 | $0.00 | not a full-day class: plan back to `db.t4g.medium` after the load | n/a |
 | Neptune serverless at 1 NCU minimum (not picked) | ... (unchanged) |
@@ -144,7 +145,9 @@
 **Pick: provisioned `db.t4g.medium`.** It is the cheapest configuration the bounded runtime can
 use. `capacity_mode = "serverless"` is implemented in the module and can be selected through the
-`neptune_capacity_mode` variable if a load test needs it. The engine is pinned to `1.4.8.1`, IAM
+`neptune_capacity_mode` variable if a load test needs it. `neptune_instance_class` (allowlist
+`db.t4g.medium`, `db.r6g.large`; `scripts/plan.sh --neptune-instance-class`) selects the larger class
+for a bulk-load window (decision K31). The engine is pinned to `1.4.8.1`, IAM
@@ -600,7 +603,11 @@
 #    Planning with analytics off removes the EMR cluster; the primary type is irrelevant then.
-AWS_PROFILE=scholarchain-ro bash scripts/plan.sh --analytics off --runtime on --name ap7-runtime-on --require-clean
+#    Bulk-load window (decision K31): add --neptune-instance-class db.r6g.large (16 GiB; the default
+#    db.t4g.medium ran out of memory in the bulk load). The signed record states the class. Afterwards
+#    plan again without the option (back to db.t4g.medium) or with --runtime off. A class change on a
+#    live cluster is an in-place modify of the writer with a reboot (apply_immediately), not a replace.
+AWS_PROFILE=scholarchain-ro bash scripts/plan.sh --analytics off --runtime on --neptune-instance-class db.r6g.large --name ap7-runtime-on --require-clean
diff --git a/infra/terraform/envs/course/main.tf b/infra/terraform/envs/course/main.tf
@@ -211,6 +211,7 @@ module "neptune" {
   capacity_mode       = var.neptune_capacity_mode
+  instance_class      = var.neptune_instance_class
   deletion_protection = var.deletion_protection
diff --git a/infra/terraform/envs/course/variables.tf b/infra/terraform/envs/course/variables.tf
@@ -125,11 +125,21 @@
 variable "neptune_capacity_mode" {
-  description = "provisioned (db.t4g.medium, the pick) or serverless (minimum capacity). See the cost comparison in the README."
+  description = "provisioned (the pick; class from neptune_instance_class) or serverless (minimum capacity). See the cost comparison in the README."
   type        = string
   default     = "provisioned"
 }
 
+variable "neptune_instance_class" {
+  description = "Neptune instance class in provisioned mode (decision K31). db.t4g.medium (default, 4 GiB) or db.r6g.large (16 GiB), which is for bulk-load windows only: plan back to the default afterwards. Set it through scripts/plan.sh --neptune-instance-class so the plan record shows it."
+  type        = string
+  default     = "db.t4g.medium"
+  validation {
+    condition     = contains(["db.t4g.medium", "db.r6g.large"], var.neptune_instance_class)
+    error_message = "neptune_instance_class must be db.t4g.medium or db.r6g.large."
+  }
+}
+
diff --git a/scripts/plan.sh b/scripts/plan.sh
@@ usage header
+#                   [--neptune-instance-class db.t4g.medium|db.r6g.large]
+# --neptune-instance-class CLASS: the Neptune writer's instance class (decision K31), passed as
+#   -var neptune_instance_class and written to the record (neptune_instance_class) and to the
+#   PLAN-SUMMARY. Default db.t4g.medium. db.r6g.large (16 GiB) is for a bulk-load window only: plan
+#   again with the default (or with the runtime off) afterwards. Any other value is refused (exit 3).
@@ defaults
+neptune_instance_class="db.t4g.medium"
@@ arg parsing
+    --neptune-instance-class)
+      [[ $# -ge 2 ]] || sc_usage_error "--neptune-instance-class needs db.t4g.medium or db.r6g.large"
+      neptune_instance_class="$2"
+      shift 2
+      ;;
@@ allowlist
+[[ "${neptune_instance_class}" == "db.t4g.medium" || "${neptune_instance_class}" == "db.r6g.large" ]] \
+  || sc_usage_error "--neptune-instance-class must be db.t4g.medium or db.r6g.large"
@@ step 5 line: appended " neptune_instance_class=${neptune_instance_class}"
@@ plan call
+  -var "neptune_instance_class=${neptune_instance_class}" \
@@ PLAN-SUMMARY line: appended "; Neptune instance class: ${neptune_instance_class} (used only when runtime is on)"
@@ record
+  echo "neptune_instance_class=${neptune_instance_class}"
```
(The README table row at line 121 and the elided unchanged context are abbreviated above. The exact diff is in `git diff -- infra scripts`.)

---
Orchestrator notes (not part of the agent's report):
- As ordered: a validated allowlist, the class written into the signed plan record and the PLAN-SUMMARY, and
  out-of-allowlist values refused with exit 3 before any AWS step (observed by the agent).
- The orchestrator sent a follow-up to fill in the verified db.r6g.large price in the README row: $0.3287 per hour,
  standard storage, from the AWS Price List bulk file (see the cost log).
- Predicted plan for tomorrow: 31 to add, 0 to change, 0 to destroy. That mirrors tonight's 31 destroys: Neptune 9,
  network 3, runtime_compute 19.

---
Follow-up report (README price row), verbatim:

STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 14, K31 follow-up. Replace the unverified db.r6g.large price in the README cost row with the verified price.

FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/infra/terraform/README.md (one table row, the db.r6g.large Neptune row only)
COMMANDS RUN: none (Edit tool only; I did not re-run fmt or validate, since only README text changed)
TEST RESULTS: not run
VALIDATION RESULTS: none for this edit. Earlier validation (fmt -check, validate, bash -n, shellcheck -x) is unaffected, as no .tf or .sh file changed in this follow-up.
ASSUMPTIONS: The price, SKU, source and date come from your message. I did not verify them against AWS or against docs/agent-runs/phase-14/cost-log.md.
RISKS: The $7.89 figure is 24 x $0.3287, which I computed from the price you gave.
MANUAL ACTION REQUIRED: none beyond the earlier report (human commit, plan, review, apply).
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Unchanged: human commit, then the runtime-on plan with --neptune-instance-class db.r6g.large.

Plan summary: plan not run. The prediction in my earlier report stands: 31 to add, 0 to change, 0 to destroy, with the writer at db.r6g.large.
Environment variables (names only): none for this edit.
Human approval points: unchanged from the earlier report.

Row diff (README.md):
```diff
-| Neptune `db.r6g.large` (bulk-load windows only, decision K31; 16 GiB; price not verified here, see the cost log) | see the cost log | $0.00 | $0.00 | not a full-day class: plan back to `db.t4g.medium` after the load | n/a |
+| Neptune `db.r6g.large` (bulk-load windows only, decision K31; 16 GiB; price verified: AWS Price List bulk file for Amazon Neptune, us-east-1, publicationDate 2026-09-11, SKU RVRXTXGRCHV39AZZ, recorded in `docs/agent-runs/phase-14/cost-log.md`) | $0.3287 per hour, standard storage ($0.443 per hour if I/O-Optimized, not used) | $0.00 | $0.00 | not a full-day class: plan back to `db.t4g.medium` after the load ($7.89 if left on 24 h) | n/a |
```

Orchestrator note: the guard blocked a heredoc append of this follow-up to this file (X1, the known heredoc false
block). It was not retried; the Edit tool was used instead.
