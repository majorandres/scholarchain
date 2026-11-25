STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 14, decision K29: add one S3-prefix-list HTTPS egress rule on the Neptune security group so the Neptune bulk loader can reach S3.

FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/infra/terraform/modules/network/main.tf (one new resource, `aws_vpc_security_group_egress_rule.neptune_to_s3`, placed after `neptune_from`)

COMMANDS RUN:
- grep over infra/terraform for `prefix_list`, `aws_vpc_endpoint`, inline `egress {}`/`ingress {}` blocks, and `image_tag` and task-definition references
- `terraform fmt -check -recursive` (in infra/terraform)
- `terraform init -backend=false -input=false` and `terraform validate` (in envs/course)
- `git diff`
- Read of modules/runtime_compute/main.tf and variables.tf, scripts/plan.sh lines 100-135, and the network module
- No AWS calls. No plan run, because the tree is dirty and the plan needs the admin and state setup.

TEST RESULTS: not applicable (Terraform only).

VALIDATION RESULTS:
- `terraform fmt -check -recursive`: exit 0, no files listed.
- `terraform validate` in envs/course: "Success! The configuration is valid."
- No wiring was needed. `aws_vpc_endpoint.s3` and `aws_security_group.neptune` are in the same module (modules/network), so the rule uses `aws_vpc_endpoint.s3.prefix_list_id` directly. No new outputs or inputs.
- Item 2, inline blocks: `aws_security_group.neptune` has no inline `egress {}` or `ingress {}` block. The grep found no inline blocks anywhere in infra/terraform. Neptune ingress is already standalone (`aws_vpc_security_group_ingress_rule.neptune_from`). Nothing else references the Neptune SG with egress rules, so a standalone rule cannot conflict. Terraform removes AWS's default allow-all egress when it creates the group, which is why the group currently has no egress.
- Full diff:

```
diff --git a/infra/terraform/modules/network/main.tf b/infra/terraform/modules/network/main.tf
index 5ff881a..a0cefb9 100644
--- a/infra/terraform/modules/network/main.tf
+++ b/infra/terraform/modules/network/main.tf
@@ -339,6 +339,19 @@ resource "aws_vpc_security_group_ingress_rule" "neptune_from" {
   description                  = "From ${each.key}"
 }
 
+# The Neptune bulk loader reads from S3 using the cluster's own ENIs, so the Neptune group needs
+# HTTPS egress to S3. It goes through the S3 gateway endpoint, scoped to its managed prefix list.
+resource "aws_vpc_security_group_egress_rule" "neptune_to_s3" {
+  security_group_id = aws_security_group.neptune.id
+  prefix_list_id    = aws_vpc_endpoint.s3.prefix_list_id
+  ip_protocol       = "tcp"
+  from_port         = 443
+  to_port           = 443
+  description       = "HTTPS to S3 through the gateway endpoint (Neptune bulk load)"
+
+  tags = { Name = "${var.name_prefix}-neptune-to-s3" }
+}
+
 # ---- EMR security groups (managed-SG form needed for private-subnet clusters) ----------------
```

Item 3, bulk-loader prerequisites (from my knowledge of the Neptune documentation, not re-fetched):
- Neptune's loader prerequisites are an IAM role attached to the cluster with S3 read access and a trust policy for rds.amazonaws.com, and an S3 VPC endpoint, which must be a gateway endpoint on the route table of the cluster's subnets. The endpoint here has an allow-all policy and is on the data route table, and the role is ACTIVE.
- The loader makes the S3 calls from the Neptune instance ENIs and honours the cluster's security group. So an SG with no egress blocks S3 even with a correct endpoint and role. This one 443 rule to the S3 prefix list is the missing piece and should be enough for the S3 path.
- RISK, not implemented: the loader also assumes the role through STS from the instance. Neptune documentation lists no STS endpoint as a requirement for the load, and I believe the credential exchange is handled by the service, not through the instance's SG. This is not certain. If the next load fails with an access or credential error after S3 is reachable, the next suspects are, in order: the bucket or KMS key policy (a bucket in the same Region, and a KMS grant for the role if the objects are SSE-KMS), the role's trust policy, and a possible STS or NAT path. The Neptune subnets' route table has no NAT unless the data route table has one, which I did not check.
- RISK: the original symptom was the client's "Read timed out" from StartLoaderJob, with no load ID. That call goes from the loader task to the Neptune endpoint on port 8182. The loader SG already has egress to the Neptune SG on the Neptune port, and the Neptune SG already allows ingress from the loader. So that timeout may be caused by the bulk-load request blocking on something else, or by the client read timeout being too short, instead of by S3 reachability. Neptune validates the S3 connection when it accepts the job. If the egress rule fixes it, that fits. If the timeout persists after apply, look at the loader client's read timeout (application code, not mine) before adding more rules.

Item 5, predicted next runtime-on plan after the human commits, `scripts/plan.sh --analytics off --runtime on --require-clean`. This assumes the currently applied runtime state carries the previous image tag. The services in this env are the module defaults: api (service), worker (task definition only), worker-service (service), loader (task definition only). I did not see any override in terraform.tfvars.
- `aws_ecs_task_definition.this` for api, worker, worker-service and loader (4 resources): `image_tag` feeds `container_definitions`, which forces a new task definition. This is a replace (-/+). `skip_destroy = true` keeps the old revisions ACTIVE in AWS, so the "destroy" half of each replace is state-only.
- `aws_ecs_service.this` for api and worker-service (2 resources): the `task_definition` ARN changes, so each is updated in place (~). `desired_count` is ignored.
- New: `aws_vpc_security_group_egress_rule.neptune_to_s3`, 1 add.
- Nothing else references the task definition ARNs (outputs only).
- Expected: Plan: 5 to add, 2 to change, 4 to destroy. Resources that must be replaced: 4, all ECS task definitions.
- Not touched (my prediction): Neptune cluster and instances (no replacement), the Neptune SG itself (the egress rule is a separate resource), IAM (0 changes), the autoscaling and API Gateway resources, and the loader and worker SGs.
- If the last applied tag already equals the new HEAD's first 12 characters, which cannot happen for a new commit, there would be no task-definition changes. If the state was applied from a commit other than 89712b4, the counts stay the same, because the tag still changes.
- Caveat: if the human applied with a prior tag and also made drift changes (for example `scripts/rollback.sh` moving a service's task definition), the plan may show extra service changes. I cannot see state.
- High-cost resources in the plan: none new. The rule is free. The ECS services already run.
- Plan checksum: not available, plan not run.

Item 6, plan command line, run by the human after committing so the tree is clean (flags only):
`scripts/plan.sh --analytics off --runtime on --require-clean`
`plan.sh` needs the usual environment, with `AWS_PROFILE=scholarchain-ro` as its preflight requires. The human exports it as before.

ASSUMPTIONS:
- The runtime is currently applied with the previous commit's image tag, and the state has the default four services.
- Neptune's loader uses the cluster ENIs' security group for S3 traffic through the gateway endpoint.
- The Neptune subnets use the "data" route table, which has the S3 gateway endpoint attached (seen in `route_table_ids` of `aws_vpc_endpoint.s3`).

RISKS: see item 3 (STS and other prerequisites, possible loader client timeout cause). The change is security-group scoped to the S3 prefix list on tcp 443 only. It is a security group change, so code-reviewer review and human approval are required before apply (law 7).

MANUAL ACTION REQUIRED: the human commits, runs the plan command above, reviews it against the predicted counts, and applies with the admin profile in a separate terminal after code-reviewer review of the security group change.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer review of the SG change, then human commit, plan, and apply.

Plan summary: plan not run (the tree is dirty and a plan needs the human's setup). Predicted: 5 add, 2 change, 4 destroy (4 task-definition replacements, 2 in-place service updates, 1 new egress rule). No Neptune replacement, no IAM change, no stateful replacement.

Environment variables (names only): AWS_PROFILE, SCHOLARCHAIN_STATE_BUCKET, TF_VAR_budget_email (the last two are plan.sh preflight requirements).

Human approval points: security group change review and approval, plan checksum review, and apply by the human with the admin profile.

---
Orchestrator notes (not part of the agent's report):
- The orchestrator checked `git status --porcelain`: only infra/terraform/modules/network/main.tf is modified (13 insertions).
- Predicted plan: 5 to add, 2 to change, 4 to destroy (4 ECS task-definition replacements because the image tag
  follows HEAD, 2 in-place service updates, 1 new egress rule). No Neptune, IAM or stateful change.
- The agent's second RISK (the timeout may be the loader client's read timeout rather than S3 reachability) went to
  storage-engineer's read-only K29 question, item 4, and code-reviewer was asked about KMS and the bucket policy.
