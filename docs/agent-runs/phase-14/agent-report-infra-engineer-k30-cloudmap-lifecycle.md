STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 14, decision K30. Add lifecycle ignore_changes on health_check_custom_config for aws_service_discovery_service.this, so the Cloud Map service is not replaced.

FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/infra/terraform/modules/runtime_compute/main.tf (lines 158-163 now; only the lifecycle block and its one-line comment were added. The `health_check_custom_config {}` block is kept.)

COMMANDS RUN:
- grep -rn "service_discovery_service|aws_apigatewayv2_integration" --include=*.tf, in infra/terraform
- terraform fmt -check -recursive, in infra/terraform: exit 0, no files listed
- terraform init -backend=false -input=false, in infra/terraform/envs/course: succeeded
- terraform validate, in infra/terraform/envs/course: "Success! The configuration is valid."
- git diff and git status --short: only main.tf is modified
- No plan was run. No AWS call was made.

TEST RESULTS: not applicable (Terraform only).

VALIDATION RESULTS:
1. fmt, init and validate results are as listed above.
2. Dependency of the API Gateway integration, checked in the code:
   - /home/majorandres/scholarchain/infra/terraform/modules/runtime_compute/main.tf:295 reads `integration_uri = aws_service_discovery_service.this[var.ingress_service].arn`.
   - That is the only reference to the Cloud Map service from the integration (grep shows no other).
   - The ARN is a known value in state. With no replacement it does not change, so the knock-on update of `aws_apigatewayv2_integration.ingress` goes away.
   - Plan 12 showed the update because the replaced service's ARN would have been unknown until apply.
   - Related references:
     - main.tf:193 is the ECS service `registry_arn`, which also uses the ARN only.
     - main.tf:317 is the route target, which uses the integration id.
3. Full git diff:
```
diff --git a/infra/terraform/modules/runtime_compute/main.tf b/infra/terraform/modules/runtime_compute/main.tf
index af397f9..53fac65 100644
--- a/infra/terraform/modules/runtime_compute/main.tf
+++ b/infra/terraform/modules/runtime_compute/main.tf
@@ -156,6 +156,11 @@ resource "aws_service_discovery_service" "this" {
   }
 
   health_check_custom_config {}
+
+  # The provider shows a perpetual replace diff on the deprecated custom health check; a replacement would delete a Cloud Map service with a registered task.
+  lifecycle {
+    ignore_changes = [health_check_custom_config]
+  }
 }
 
 resource "aws_ecs_service" "this" {
```

Prediction for plan 13 (`scripts/plan.sh --analytics off --runtime on --require-clean`, after the commit and the image-tag change). This is inferred from the code and plan 12, not observed.
- I expect 5 to add, 2 to change, 4 to destroy, which matches the human's expectation.
- Add (5):
  - module.network.aws_vpc_security_group_egress_rule.neptune_to_s3 (the K29 rule, not yet applied)
  - 4 ECS task definitions, as the replacement creates
- Destroy (4): the 4 old ECS task definition revisions. These are in the replace pairs, so the plan reports 4 must-be-replaced.
- Change in place (2): the 2 ECS services, which point at the new task definition ARNs.
- Gone from plan 12:
  - aws_service_discovery_service.this["api"] replacement
  - the aws_apigatewayv2_integration.ingress update
- Anything else that could show up:
  - Namespace, `aws_service_discovery_private_dns_namespace.this`: I know of no provider read-diff for it. Its inputs (name, vpc, description) are plain. Plan 12 did not list it as changing, per the work order.
  - API Gateway resources: the integration's other attributes were not flagged in plan 12 beyond the ARN knock-on, so I expect no diff. I have not verified this against a plan.
  - Cloud Map service: ignore_changes covers only health_check_custom_config. A different attribute diff, for example dns_config, would still show. Plan 12 listed none.
  - ECS services: the in-place changes may also show diffs on the task definition reference or on fields such as the registry. I cannot rule this out without a plan.
  - Image tag: the task definitions are replaced because of the changed tag. If the human changes the tag again, the counts stay the same.
  - Check the plan summary for any extra destroy or any replacement of a stateful resource. Either blocks the plan.

ASSUMPTIONS:
- Plan 12's resource list is as the work order states, and the human's expected counts are based on it.
- The provider version pinned in the lock file has the perpetual diff described.

RISKS:
- ignore_changes on health_check_custom_config also hides any future intentional change to that block. It is deprecated and empty, so the risk is low.
- The comment line is long (about 150 characters). fmt accepts it.
- Plan 13 is a prediction and has not been run.

MANUAL ACTION REQUIRED: the human commits this change, then runs `scripts/plan.sh --analytics off --runtime on --require-clean`, reviews it against the prediction above, and applies it with the admin profile in a separate terminal.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: human review of plan 13 (checksum, counts, stateful replacements, IAM changes). code-reviewer review is not required, because there is no IAM, KMS, security group or bucket policy change in this diff.

Plan summary: plan not run (the work order forbids it). The prediction is above.
Environment variables: none (names only).
Human approval points: commit the change; review and sign plan 13; run apply with the admin profile.

---
Orchestrator notes (not part of the agent's report):
- The diff is exactly the ordered change: a lifecycle block plus a one-line comment, nothing else. fmt and validate
  pass.
- The agent says code-reviewer review is not required. The human ordered it anyway, so it runs (review-report-k30.md).
- The plan 13 prediction of 5/2/4 matches the human's.
