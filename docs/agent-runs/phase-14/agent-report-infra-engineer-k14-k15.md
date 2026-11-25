# infra-engineer — K14 and K15 (verbatim reports)

The first K14 report (one rule, audit table from memory) was superseded by the follow-up below after
the orchestrator quoted the AWS page; its diff is contained in the follow-up's cumulative diff.

## K14 follow-up

STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 14, decision K14 follow-up. Add the core and task TCP 9443 egress to the service-access group, and rebuild the audit table from the quoted AWS text.

FILES CREATED: none
FILES MODIFIED:
- infra/terraform/modules/network/main.tf
- infra/terraform/README.md
Exact paths for `git add`:
- infra/terraform/modules/network/main.tf
- infra/terraform/README.md
Note: this diff is cumulative with the uncommitted first K14 change, so it holds both new egress rules and the README line.

COMMANDS RUN (observed):
- `terraform fmt -check -recursive infra/terraform` exited 0 and printed nothing.
- `terraform -chdir=infra/terraform/envs/course validate -no-color` printed "Success! The configuration is valid." The earlier `init -backend=false` is still in place, and I changed no provider or module sources.
- `git status --porcelain` shows only the 2 files above, each as ` M`.
- `git diff`.

TEST RESULTS: not applicable.
VALIDATION RESULTS: fmt and validate pass, as above. No plan, no AWS call.

Exact git diff (uncommitted state against HEAD):
```
--- a/infra/terraform/README.md
+++ b/infra/terraform/README.md
@@ -177,6 +177,8 @@ for the reviewer.
   rule uses a CIDR. The only CIDR rules are HTTPS (443) egress for AWS and model-provider APIs.
+  The EMR rules follow the documented private-subnet tables, including the TCP 9443 egress from the
+  primary and from the core and task group to the service-access group (decision K14).

--- a/infra/terraform/modules/network/main.tf
+++ b/infra/terraform/modules/network/main.tf
@@ -444,6 +444,27 @@ resource "aws_vpc_security_group_egress_rule" "emr_service_to_core" {
   description                  = "Service access to core and task nodes"
 }
 
+# Decision K14: the documented private-subnet rule "primary outbound TCP 9443 to the service access group" was missing.
+resource "aws_vpc_security_group_egress_rule" "emr_master_to_service" {
+  security_group_id            = aws_security_group.emr_master.id
+  referenced_security_group_id = aws_security_group.emr_service.id
+  ip_protocol                  = "tcp"
+  from_port                    = 9443
+  to_port                      = 9443
+  description                  = "Primary node to the service-access group"
+}
+
+# Decision K14: the EMR Management Guide (EMR-managed security groups, core and task in private subnets, "Editing outbound rules")
+# lists outbound TCP 9443 to the service access group as a minimum for releases 7.x and earlier.
+resource "aws_vpc_security_group_egress_rule" "emr_core_to_service" {
+  security_group_id            = aws_security_group.emr_core.id
+  referenced_security_group_id = aws_security_group.emr_service.id
+  ip_protocol                  = "tcp"
+  from_port                    = 9443
+  to_port                      = 9443
+  description                  = "Core and task nodes to the service-access group"
+}
+
 resource "aws_vpc_security_group_egress_rule" "emr_master_https" {
```

Corrected audit table. It is built from the page text you quoted, for emr-7.14.0 (the 7.x rows). All addresses are `aws_vpc_security_group_<ingress|egress>_rule.<name>` in modules/network/main.tf.

| Group | Documented rule (quoted text) | Terraform | Change |
|---|---|---|---|
| Primary out | All traffic, 0.0.0.0/0 (default) | Not present as such. Covered by the narrower rules below plus 443 to 0.0.0.0/0, and not added (widening) | none |
| Primary out | TCP 9443 to service access (minimum if the all-traffic rule is removed) | `egress.emr_master_to_service` | ADDED |
| Primary out | TCP 443 to service access (minimum for S3 over HTTPS if the all-traffic rule is removed) | Covered by a wider existing rule: `egress.emr_master_https` (443 to 0.0.0.0/0) | none |
| Primary out | (all traffic to primary and core, from the managed defaults) | `egress.emr_master_self`, `egress.emr_master_to_core` | none |
| Primary in | All traffic from primary, from core and task | `ingress.emr_master_self`, `ingress.emr_master_from_core` | none |
| Primary in | TCP 8443 from service access | `ingress.emr_master_from_service` | none |
| Core out | TCP all ports to the S3 prefix list (pl-...) | Covered by a wider existing rule: `egress.emr_core_https` (443 to 0.0.0.0/0). No prefix-list rule added | none |
| Core out | All traffic to the core group | `egress.emr_core_self` | none |
| Core out | All traffic to the primary group | `egress.emr_core_to_master` | none |
| Core out | TCP 9443 to service access (7.x and earlier) | `egress.emr_core_to_service` | ADDED |
| Core in | All traffic from primary and from core; TCP 8443 from service access | `ingress.emr_core_from_master`, `ingress.emr_core_self`, `ingress.emr_core_from_service` | none |
| Service in | TCP 9443 from the primary group | `ingress.emr_service_from_master` | none |
| Service out | TCP 8443 to primary; TCP 8443 to core and task | `egress.emr_service_to_master`, `egress.emr_service_to_core` | none |

I also did not use the first K14 audit table. This one replaces it. Two rows differ from it: the core 9443 egress row (added now) and the "covered by a wider rule" notes for 443 and the S3 prefix list.

ASSUMPTIONS: the quoted page text is accurate and current. I did not fetch it myself.

RISKS:
- Security change (security groups): it needs code-reviewer review and human approval before plan. Both new rules are scoped to TCP 9443 between two groups, with no CIDR. They are no wider than the documented minimums.
- I did NOT add a service-access inbound from the core group. The page lists only the primary as a 9443 source, and EMR creates missing inbound rules itself (the page text you quoted). If EMR adds such a rule outside Terraform at cluster start, that rule is not in Terraform's state. It may show as drift on a later plan, or be removed with `revoke_rules_on_delete` when the group is deleted. This is my expectation, not a fact.
- The existing 443 to 0.0.0.0/0 egress on primary and core was kept. It is wider than the documented 443-to-service-access and S3 rows (accepted in Phase 12).
- Expected next plan (an expectation): two security group egress rules are created (`emr_master_to_service`, `emr_core_to_service`). The terminated cluster is recreated, because the human terminated it outside Terraform (K13). I expect nothing else to be replaced. Any other destroy or replacement stops the plan.
- NAT gateway billing continues until the toggles go off.

MANUAL ACTION REQUIRED: after code-reviewer review, the human commits the 2 paths by explicit path, runs package.sh at the new HEAD, makes a new `scripts/plan.sh --require-clean` plan, reviews and signs it, and applies with the admin profile in a separate terminal.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer review (security change), then human approval and commit by explicit path. Every later plan is made at that HEAD.

Plan summary: plan not run (the work order forbids it).
Environment variables (names only): none.
Human approval points: code-reviewer and human approval of the security group changes; commit by explicit path; review and sign the plan; apply with the admin profile.

## K15

STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 14, decision K15, added to the uncommitted K14 change (one commit). A jq variable named `label` is a keyword, so I renamed it to `run_label` in the two record writers.

FILES CREATED: none in the repo. Scratch only: /tmp/claude-1001/phase-14-exp/jqcheck.py, plus a small .json temp file there.
FILES MODIFIED (whole uncommitted change):
- infra/terraform/modules/network/main.tf (K14, two egress rules)
- infra/terraform/README.md (K14, one sentence)
- scripts/run-bounded-pipeline.sh (K15)
- scripts/archive-evidence.sh (K15)
Exact paths for `git add`:
- infra/terraform/modules/network/main.tf
- infra/terraform/README.md
- scripts/run-bounded-pipeline.sh
- scripts/archive-evidence.sh

COMMANDS RUN (observed):
- Edits with the Edit tool. My first attempt to create the check script with a shell heredoc was blocked by the guard (X1 false block, body line with `$`). I did not work around it. I wrote the file with the Write tool under /tmp/claude-1001/phase-14-exp/ and ran it with `python3 -I`.
- `bash -n` exited 0 on both scripts.
- `shellcheck -x` exited 0 with no findings on both scripts.
- `bash scripts/run-bounded-pipeline.sh --help` exited 0. `bash scripts/archive-evidence.sh --help` exited 0.
- `terraform fmt -check` and `validate` were last run before the K15 edits. K15 touched no .tf file.
- `git status --porcelain` shows only the 4 files above, each as ` M`.

Exact diff of the K15 files. The two K14 files are unchanged since my previous report (cumulative, same text).
```
--- a/scripts/archive-evidence.sh
+++ b/scripts/archive-evidence.sh
@@ -293,6 +293,6 @@ sc_step "6/7 record" ...
-jq -n --arg commit "${commit}" --arg label "${label}" --arg phase "${phase_no}" --arg ts "$(sc_utc_now)" \
+jq -n --arg commit "${commit}" --arg run_label "${label}" --arg phase "${phase_no}" --arg ts "$(sc_utc_now)" \
-  '{schema: "archive-record@1", phase: $phase, label: $label, commit: $commit, createdUtc: $ts, filesCopied: $copied,
+  '{schema: "archive-record@1", phase: $phase, label: $run_label, commit: $commit, createdUtc: $ts, filesCopied: $copied,

--- a/scripts/run-bounded-pipeline.sh
+++ b/scripts/run-bounded-pipeline.sh
@@ -487,7 +487,7 @@ record="${out_dir}/pipeline-record.json"
-jq -n --arg commit "${commit}" --arg tag "${tag}" --arg label "${run_label}" --arg name "${exec_name}" \
+jq -n --arg commit "${commit}" --arg tag "${tag}" --arg run_label "${run_label}" --arg name "${exec_name}" \
@@ -496,7 +496,7 @@
-  '{schema: "pipeline-record@2", commit: $commit, imageTag: $tag, runLabel: $label, region: $region,
+  '{schema: "pipeline-record@2", commit: $commit, imageTag: $tag, runLabel: $run_label, region: $region,
```
The JSON keys `runLabel` and `label` are unchanged. These are the only changed lines in the two scripts, 2 per file.

Network and README diff (K14, unchanged from the previous report):
- modules/network/main.tf adds `aws_vpc_security_group_egress_rule.emr_master_to_service` and `aws_vpc_security_group_egress_rule.emr_core_to_service`. Both are TCP 9443 to `aws_security_group.emr_service`, with K14 comments.
- README.md adds the 2-line sentence naming both 9443 egress rules (K14).

Parse check. The method:
- /tmp/claude-1001/phase-14-exp/jqcheck.py finds every `jq` invocation in the scripts. It replaces each `--arg` value with a dummy string, each `--argjson` value with `null`, and each `--slurpfile` with a temp file. It then runs `jq -n` with the same program text and flags any "compile error" in jq's stderr.
- It ran over run-bounded-pipeline.sh, archive-evidence.sh, deploy.sh, smoke-test.sh, package.sh, plan.sh, rollback.sh, cleanup.sh, check.sh and run-experiment.sh.
- Result: 118 invocations checked, 111 compile fine, 7 flagged as non-ok.
- All 7 non-ok lines are false positives. They match the word "jq" in a comment or a tool list, for example "needs jq sha256sum timeout" at run-bounded-pipeline.sh:172, archive-evidence.sh:139, deploy.sh:163, package.sh:62, rollback.sh:81, check.sh:61 and run-experiment.sh:98. None of those lines is a jq program.
- The record writers all compile:
  - run-bounded-pipeline.sh:302 (upload-record) and :487 (pipeline-record, now with `run_label`)
  - archive-evidence.sh:293 (archive-record, now with `run_label`)
  - deploy.sh:137 (deploy-record)
  - smoke-test.sh:229 (smoke record)
  - package.sh:106 (package record)
  - rollback.sh:139 (rollback-record)
  - check.sh:70 (check record)
  - run-experiment.sh:215 (experiment record)
- plan.sh and cleanup.sh have no jq in them (grep count 0). plan.sh writes its record with echo lines.
- I found no other jq keyword used as an `--arg` or `--argjson` name. I did not check the full jq keyword list against every name by hand. The compile check covers every name actually in use.
- The check does not run the programs against real data. It confirms only that they compile.

TEST RESULTS: not applicable.
VALIDATION RESULTS: as above. fmt and validate on the Terraform side are as in the previous report.

ASSUMPTIONS: jq 1.6 on this host (as the coordinator reproduced) behaves like the jq that the human's shell uses.

RISKS:
- Same risks as the K14 report (security group change needs code-reviewer review and human approval). Expected plan: two egress rules created, and the cluster terminated outside Terraform (K13) recreated. Nothing else is expected to be replaced. This is an expectation, not a fact.
- No service-access ingress from the core group was added (the page lists only the primary as a 9443 source, and EMR adds missing inbound rules itself).
- The K15 change is script-only. No plan is affected. The human reruns the pipeline at the new HEAD after packaging.

MANUAL ACTION REQUIRED: after code-reviewer review, the human commits the 4 paths by explicit path, runs package.sh at the new HEAD, makes a new `--require-clean` plan, reviews and signs it, and applies it with the admin profile.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer reviews the whole change (security group rules plus the two script edits), then human approval and a commit by explicit path. Every later plan is made at that HEAD.

Plan summary: plan not run (the work order forbids it).
Environment variables (names only): none added.
Human approval points: code-reviewer and human approval of the security group changes; commit by explicit path; review and sign the plan; apply with the admin profile.
