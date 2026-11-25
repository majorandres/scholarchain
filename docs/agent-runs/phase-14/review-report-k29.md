STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 14, decision K29. Security review of the security group change in the working tree of /home/majorandres/scholarchain/infra/terraform/modules/network/main.tf. The new resource is `aws_vpc_security_group_egress_rule.neptune_to_s3`. The human commits, plans and applies after this review.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). No AWS calls.
TEST RESULTS: None were reported in the work order. Nobody reported `terraform fmt`, `validate` or `plan`, and I observed none.
VALIDATION RESULTS: Static read of the Terraform modules and roots, and the relevant storage code. Details are below.
ASSUMPTIONS:
- I did not get the diff as text, and I cannot run `git diff`. The git status snapshot shows this file as the only modified file. I reviewed the current file and took the change to be lines 342-353, as the work order describes. I could not confirm against HEAD that nothing else in the file changed.
- AWS provider behaviour (taken from the hashicorp/aws ~> 6.73 schema, not observed): `aws_vpc_endpoint.prefix_list_id` is set for Gateway endpoints. `aws_security_group` removes AWS's default allow-all egress rule when it creates a group, which matches the reported "no egress" state.
RISKS:
- The emulator root also uses the network module (/home/majorandres/scholarchain/infra/terraform/envs/emulator/main.tf:71-78), so it now creates this rule too. If the emulator does not return a `prefix_list_id` for a Gateway endpoint, or does not support prefix-list rules, applying the emulator root may fail. I could not check emulator behaviour from the files. This does not affect the course environment.
- `StartLoaderJob` is not idempotent, and it is sent with `queueRequest=TRUE`. The code returns a timeout to the caller because "the job may have started" (/home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/aws/NeptuneAdapters.scala:132-133, 155). Before rerunning the load after the apply, the human could check `ListLoaderJobs` read-only for a stale queued job from the timed-out attempt.
- The bulk-load role can read only the graph bucket (/home/majorandres/scholarchain/infra/terraform/modules/neptune/main.tf:111-123). The EMR exports stage sets SCHOLARCHAIN_BUCKET_GRAPH (/home/majorandres/scholarchain/scripts/emr/stage-args/*/exports.json:8). I did not trace every loader manifest `source` URI to that bucket. If a source points to any other bucket, the load fails with access denied, not a network error.
MANUAL ACTION REQUIRED: The human runs terraform plan and apply. Expected plan: 1 to add (`module.network.aws_vpc_security_group_egress_rule.neptune_to_s3`), 0 to change, 0 to destroy, and no replacement of the Neptune SG or cluster. Anything else in the plan means the diff is not what I reviewed.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: infra-engineer runs `terraform fmt -check`, `validate` and a non-destructive plan (scripts/plan.sh). The human then reviews the plan, applies it, and reruns the Neptune load.

VERDICT: APPROVE

The rule is as narrow as it can be, it is in the right place, and it works in every toggle state. Neither the bucket policy nor encryption blocks this path, and there are no NACLs.

FINDINGS (ranked, most severe first; "none" is valid)
none. No critical, major or minor finding survived checking.

Verification by check:

1. Least privilege. The rule at network/main.tf:344-353 is on `aws_security_group.neptune.id` (345), with `prefix_list_id = aws_vpc_endpoint.s3.prefix_list_id` (346), `ip_protocol = "tcp"` (347), and ports 443 to 443 (348-349). It sets no `cidr_ipv4`, `cidr_ipv6` or `referenced_security_group_id`, and it is not `-1`. `prefix_list_id` is the right attribute: it is the AWS-managed `com.amazonaws.<region>.s3` prefix list of a Gateway endpoint (157-160). It is also the only prefix-list reference in infra/terraform. The comment at 224-225 ("The only CIDR rules are HTTPS egress") is still accurate, because this rule uses a prefix list, not a CIDR.

2. Correctness of the path.
   - The endpoint exists with `vpc_endpoint_type = "Gateway"` and `route_table_ids = [aws_route_table.app.id, aws_route_table.data.id]` (network/main.tf:157-164).
   - The Neptune subnets are the data subnets. The course root passes `subnet_ids = module.network.data_subnet_ids` (envs/course/main.tf:208), and that output is `aws_subnet.data[*].id` (network/outputs.tf:13-15). It feeds `aws_neptune_subnet_group.this` (neptune/main.tf:22-25), which the cluster (49) and the writer instance (78) use.
   - The data subnets are associated with `aws_route_table.data` (network/main.tf:148-153), which has no default route (141-146) and is in the endpoint's `route_table_ids` (161).
   - The cluster uses the Neptune SG: `vpc_security_group_ids = [var.security_group_id]` (neptune/main.tf:51), set from `module.network.security_group_ids["neptune"]` (envs/course/main.tf:209; network/outputs.tf:28).
   - The bulk-load role is attached: `iam_roles = [aws_iam_role.bulk_load.arn]` (neptune/main.tf:54).

3. Conflicts and toggles.
   - `aws_security_group.neptune` (network/main.tf:259-265) has no inline `ingress` or `egress` block. No `aws_security_group_rule` exists anywhere in infra/terraform.
   - The other rules on this SG are ingress only: `neptune_from` on port `var.neptune_port` (327-340). The egress rule `to_neptune` (312-325) sits on api, worker and loader, not on the Neptune SG. Nothing duplicates or overlaps the new rule.
   - The network module has no `count`. The SG (259), the S3 endpoint (157) and the new rule (344) are all unconditional, and so is the module call in both roots (envs/course/main.tf:56-66; envs/emulator/main.tf:71-78).
   - The toggles gate only `module.emr` (`analytics_enabled`, course/main.tf:184), and `module.neptune` and `module.runtime_compute` (`runtime_enabled`, 202, 258). `nat_enabled` gates only the EIP, the NAT gateway and the app default route (network/main.tf:81, 89, 127).
   - So the rule and both resources it references exist in all four toggle states. With runtime off, the rule sits on a group that no ENI uses, which is harmless and costs nothing. A toggle-dependent plan failure is not possible.

4. Bucket policy and KMS.
   - The bucket policy has only `DenyInsecureTransport` (`aws:SecureTransport = false`; data_lake/main.tf:144-163), plus CloudTrail statements for the logs bucket only (165-213). It has no `aws:SourceVpce`, `aws:SourceVpc` or principal restriction that this path would fail. Port 443 is TLS, so it satisfies the deny.
   - The endpoint has no `policy`, so the default full-access endpoint policy applies (157-164). No `aws_vpc_endpoint_policy` exists.
   - Encryption is SSE-S3 (`sse_algorithm = "AES256"`; data_lake/main.tf:58-70). EMR writes with `EncryptionMode = "SSE-S3"` (emr/main.tf:16-27).
   - There is no KMS key, `kms_key` or `aws:kms` in any .tf file, and no `aws:kms` or SSE-KMS setting in modules/**/src/main.
   - kms:Decrypt: the bulk-load role has no kms:Decrypt. Its policy is `s3:GetObject` on `graph/*`, plus `s3:ListBucket` and `s3:GetBucketLocation` on the bucket (neptune/main.tf:111-123). That is enough, because the objects are SSE-S3. If anyone later moves the graph bucket, or any writer, to SSE-KMS, the role will need kms:Decrypt on that key, and this will be the next failure.
   - The role's trust is `rds.amazonaws.com` with `aws:SourceAccount` (87-103).

5. Rest of the network path. No `aws_network_acl` or `aws_default_network_acl` exists anywhere in infra/terraform, so the subnets use the VPC's default NACL. Its rules are unmodified AWS defaults, assumed allow-all rather than observed. Security groups are stateful, so return traffic needs no ingress rule. The DNS settings are on (network/main.tf:26-27). The loader passes `s3BucketRegion` from config (NeptuneAdapters.scala:149), and the gateway endpoint covers only same-Region S3, so the graph bucket must be in the stack Region. The course root creates it with the same provider Region.

FINDINGS BY OWNER
none

---
Orchestrator notes (not part of the agent's report):
- VERDICT APPROVE, no findings. The orchestrator confirmed the reviewer's assumption with `git status --porcelain` and
  `git diff --stat`: main.tf is the only modified file, with 13 insertions and no other changes. The diff text is in
  `agent-report-infra-engineer-k29-neptune-egress.md`.
- **Correction to the reviewer's expected plan.** The reviewer expects 1/0/0, but that does not account for image_tag
  following HEAD (plan.sh:119). The orchestrator's expectation is infra-engineer's: 5 to add, 2 to change, 4 to
  destroy, with 4 must-be-replaced, all ECS task definitions (`skip_destroy`). The 1 add is the egress rule and the 2
  changes are the api and worker-service services. No Neptune, IAM or SG replacement.
- Carried to the gate: the emulator root now also creates this rule, and its prefix-list support is unverified
  (infra-engineer, Phase 15 or 17 fresh-clone check).
- The ListLoaderJobs pre-check is dropped. The cluster endpoint is private, and an orphan job is harmless (upsert,
  queueRequest).
