STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 14, decision K9. EMR rejects m5.large, so m5.xlarge is now the only EMR instance type. I read K9 in docs/agent-runs/phase-14/decisions.md. The K6 report was already delivered earlier. Its commit is HEAD 459e821.

FILES CREATED: none
FILES MODIFIED:
- infra/terraform/modules/emr/variables.tf
- infra/terraform/envs/course/variables.tf
- scripts/plan.sh
- infra/terraform/README.md

Exact paths for `git add`:
- infra/terraform/modules/emr/variables.tf
- infra/terraform/envs/course/variables.tf
- scripts/plan.sh
- infra/terraform/README.md

COMMANDS RUN (all observed):
- `terraform fmt -check -recursive infra/terraform` exited 0 and printed nothing.
- `terraform -chdir=infra/terraform/envs/course init -backend=false -input=false -no-color` and then `validate` printed "Success! The configuration is valid."
- `bash -n scripts/plan.sh` exited 0.
- `shellcheck scripts/plan.sh` exited 1 with one SC1091 info message, "Not following scripts/lib/common.sh". The line it flags (`source "${script_dir}/lib/common.sh"`, line 44) is untouched by this change. `shellcheck -x scripts/plan.sh` exited 0 with no findings.
- `bash scripts/plan.sh --help` exited 0. The usage shows `[--emr-primary-type m5.xlarge]` and "Default m5.xlarge (decisions J1 and K9: EMR rejects m5.large). Only m5.xlarge passes the Terraform validation."
- `git status --porcelain` shows only the 4 files above, each as ` M`.
- A first grep with `$` in its pattern was blocked by the guard (X1 false positive). I did not work around it and used the Read tool instead. The guard's block message told me to report it as BLOCKED-ON, but no needed operation was lost.

TEST RESULTS: not applicable (no sbt, as ordered).
VALIDATION RESULTS: as above. No plan was run and there was no AWS call. The allowlist `contains(["m5.xlarge"], ...)` was not exercised with a failing value.

Findings on other instance types:
- The `emr` module has only the `master_instance_type` and `core_instance_type` variables.
- There is no task group. Managed scaling uses `unit_type = "Instances"`, not instance types.
- The course root passes only `master_instance_type` (envs/course/main.tf line 196). It passes no core type, so the module's new default applies.
- I made both module defaults m5.xlarge. `core_instance_count` and every other value are unchanged.

README changes, all citing K9:
- Toggle table: m5.xlarge is the only type.
- Cost table: the m5.large row and the separate J1 m5.xlarge row are merged into one row, "3 m5.xlarge nodes".
  - Per node: $0.192 EC2 plus $0.048 EMR fee, so $0.24 per node and $0.72 per hour for 3 nodes.
  - 5-node cap: $1.20 per hour, or $28.80 per 24 hours.
  - 24 hours of EMR: $17.28.
  - All-in per run hour: about $0.83 (with the NAT and EBS).
- Totals row and "Reading the table" paragraph:
  - EMR on for 24 hours with the NAT: about $18.5.
  - Both toggles on for 24 hours: about $21.4. I derived this as the old $12.8 minus $8.64 plus $17.28 (about $21.4).
  - A 4-hour window with both toggles on: about $3.6, or about $4.8 at the full Neptune surcharge. The combined rate is $0.89 per hour.
  - EMR at the 5-node cap for a full day: $32.40 in all, which is above the $25 ceiling. I stated that in the text.
- AP7 sequence text, the J1 known-limit entry (now "J1, made the only type by K9"), and the human-steps line. The `--emr-primary-type m5.xlarge` option is now optional because it is the default.
- The 8 GiB heap figures remain only as history in the known limit.

ASSUMPTIONS:
- Prices are your estimates from memory (I-6). I did not verify them.
- Terraform `validate` on the course root does not catch a missing instance-type default in the module. That is by design.

RISKS:
- m5.large mentions remaining in other owners' files, which I did not touch:
  - experiments/manifests/exp-a-baseline.json
  - experiments/manifests/exp-b-burst.json
  - experiments/runners/emr-pipeline.sh
  - README.md:483 (documentation-engineer)
  - reports/deployments/2026-11-23-course.md (deploy-engineer record, historical)
  - docs/agent-runs/** (excluded from my search, human-owned)
- The experiment manifests and runner may pass m5.large to EMR. That would fail the same way until experiment-engineer fixes them.
- Cost is higher than before: EMR on for 24 hours is about $17.28, up from $8.64. The 5-node cap case exceeds the $25 budget ceiling if left running a full day. The 30-minute idle auto-termination limits this.
- Terraform changes: the EMR instance groups change type, which forces replacement of the EMR cluster resource. No cluster exists per K9 (the apply failed at RunJobFlow), so there should be no stateful loss. The next plan must show only an EMR create and no unexplained destroy. The partially applied NAT gateway, Elastic IP and route are already in state.
- Not security-relevant (no IAM, KMS, security group, or bucket policy change).

MANUAL ACTION REQUIRED: the human commits the 4 paths above by explicit path. The human then reruns package.sh at the new HEAD and makes a fresh plan with `scripts/plan.sh --require-clean`. The human applies after reviewing the plan, with the admin profile in a separate terminal.

BLOCKED-ON OWNER: none for my own paths. experiment-engineer and documentation-engineer own the other m5.large mentions.
BLOCKED-ON EVIDENCE: none
NEXT GATE: the human commits by explicit path. Every later plan is made at that HEAD. The plan is reviewed for the checksum, counts, an EMR create with no stateful destroy, and cost.

Plan summary: plan not run (the work order forbids it).
Environment variables (names only): none added. AWS_PROFILE stayed scholarchain-ro and was not needed for validate.
Human approval points: commit by explicit path; review the next plan; apply with the admin profile.

Full git diff for the .tf and .sh files (exact). The README diff is condensed in the list above.
```
--- a/infra/terraform/envs/course/variables.tf
+++ b/infra/terraform/envs/course/variables.tf
@@ -240,13 +240,13 @@ variable "deployment_trusted_principal_arns" {
 variable "master_instance_type" {
-  description = "Instance type of the single EMR primary node (analytics_enabled only). The default is the Phase 12 value. m5.xlarge (about 0.096 USD per hour more than m5.large) gives the entity-resolution driver a larger heap (decision J1). Set it through scripts/plan.sh --emr-primary-type so the plan record shows it."
+  description = "Instance type of the single EMR primary node (analytics_enabled only). m5.xlarge is the only allowed type: EMR rejects m5.large (ValidationException, decision K9) and the larger heap helps the entity-resolution driver (decision J1). Set it through scripts/plan.sh --emr-primary-type so the plan record shows it."
   type        = string
-  default     = "m5.large"
+  default     = "m5.xlarge"
 
   validation {
-    condition     = contains(["m5.large", "m5.xlarge"], var.master_instance_type)
-    error_message = "master_instance_type must be m5.large or m5.xlarge (an allowlist: a larger type is a cost change that needs approval)."
+    condition     = contains(["m5.xlarge"], var.master_instance_type)
+    error_message = "master_instance_type must be m5.xlarge (an allowlist: EMR rejects m5.large, decision K9; a larger type is a cost change that needs approval)."
   }

--- a/infra/terraform/modules/emr/variables.tf
+++ b/infra/terraform/modules/emr/variables.tf
@@ -51,15 +51,15 @@
 variable "master_instance_type" {
-  description = "Instance type of the single primary node (on demand)."
+  description = "Instance type of the single primary node (on demand). m5.xlarge is EMR's smallest supported m5 type; EMR rejects m5.large (decision K9)."
   type        = string
-  default     = "m5.large"
+  default     = "m5.xlarge"
 }
 variable "core_instance_type" {
-  description = "Instance type of the core nodes (on demand)."
+  description = "Instance type of the core nodes (on demand). m5.xlarge is EMR's smallest supported m5 type; EMR rejects m5.large (decision K9)."
   type        = string
-  default     = "m5.large"
+  default     = "m5.xlarge"
 }

--- a/scripts/plan.sh
+++ b/scripts/plan.sh
@@ -4,14 +4,14 @@
-#                   [--out-dir DIR] [--require-clean] [--emr-primary-type m5.large|m5.xlarge]
+#                   [--out-dir DIR] [--require-clean] [--emr-primary-type m5.xlarge]
-#   the record (emr_primary_instance_type) and to the PLAN-SUMMARY. Default m5.large (decision J1:
-#   m5.xlarge for the Phase 14 AP7 run). Only m5.large and m5.xlarge pass the Terraform validation.
+#   the record (emr_primary_instance_type) and to the PLAN-SUMMARY. Default m5.xlarge (decisions J1
+#   and K9: EMR rejects m5.large). Only m5.xlarge passes the Terraform validation.
@@ -50,7 +50,7 @@
-emr_primary_type="m5.large"
+emr_primary_type="m5.xlarge"
@@ -79,7 +79,7 @@
-      [[ $# -ge 2 ]] || sc_usage_error "--emr-primary-type needs m5.large or m5.xlarge"
+      [[ $# -ge 2 ]] || sc_usage_error "--emr-primary-type needs m5.xlarge"
@@ -98,8 +98,8 @@
-[[ "${emr_primary_type}" == "m5.large" || "${emr_primary_type}" == "m5.xlarge" ]] \
-  || sc_usage_error "--emr-primary-type must be m5.large or m5.xlarge"
+[[ "${emr_primary_type}" == "m5.xlarge" ]] \
+  || sc_usage_error "--emr-primary-type must be m5.xlarge"
```
`git diff --stat` shows README.md 47 changed lines, course variables.tf 8, emr variables.tf 8, plan.sh 14 (39 insertions, 38 deletions).
