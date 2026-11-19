# Phase 12 repair-01: infra-engineer summaries of the re-run plans (verbatim)

The human re-ran both plans after repair-01, with the read-only profile, into
`/tmp/claude-1001/phase-12-plans/`. The earlier files were overwritten. infra-engineer summarized
them read-only. The raw plan files hold the account ID and stay out of the repository.

```text
STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: ScholarChain Phase 12, REPAIR-01 plan summaries (read-only; no file created or modified, no terraform/aws/sbt run)
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: read-only only. `sha256sum` on the two .tfplan files; `cat` of the two .record files; many `grep -E` / `grep -c` / `comm` (process substitution, no files) / `sed -n` reads of the two plan .txt files; reads of agent-report-infra-r1.md and agent-report-infra-w2b.md (grep). Three of my Bash calls were blocked by the guard (X1 for a shell loop with a variable command word; K1 for a `.*` regex segment; W4 for a relative scratch write target). Each blocked call wrote nothing. I rewrote them as simple commands. The Grep tool was not available in this session, so all searches used `grep` through Bash.
TEST RESULTS: not applicable (no infra unit tests)
VALIDATION RESULTS: the plan files were inspected only. Nothing was re-planned, applied or validated in this run.
ASSUMPTIONS: The old plan text is no longer available. Delta statements are reasoned from my w2b summary (data_lake 46, network 55, iam 20, 158 and 191 totals) and from the repair-01 report.
RISKS: See FINDINGS.
MANUAL ACTION REQUIRED: code-reviewer re-review (I-12). Human signs both new checksums and reviews the security-relevant parts of the plans (IAM, SGs, bucket policies, DLQ policies) before any apply (law 7).
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer re-review, then human sign-off of the two checksums.

Environment variables (names only): none read. The plan.sh variables SCHOLARCHAIN_STATE_BUCKET and TF_VAR_budget_email were used by the human's run, not by me.
Human approval points: both plan checksums; IAM changes (EMR DeleteJobOutputs, loader scoping, DLQ policies, deployment-role trust); the `api` security group change; the module split of the buckets; the cleanup design.

Counting convention: every count below comes from a grep I ran on the .txt files. Each pattern is quoted, with `\S+` meaning "one non-space token".
- C = `^  # \S+ will be created`
- R = `^  # \S+ will be read`
- X = `will be destroyed|must be replaced|will be updated|forces replacement|# \(moved from`

PLAN SUMMARY: toggles off (course-analytics-off-runtime-off)
(1) Counts, commit and tree
- Text: grep `^Plan:` gives "160 to add, 0 to change, 0 to destroy". The record says the same.
- grep -c C gives 160 created resources.
- Commit is 1ddef6ba2da7b3351185d8988176e51c1f1d40ef (the phase-05 commit). tree_infra_scripts=dirty. That is expected, because the phase-12 files are uncommitted. analytics_enabled=false, runtime_enabled=false.
- grep -c for "will be read" gives 18, all `data.aws_iam_policy_document` data sources (5 data_lake, 2 evidence, 7 iam, 2 dlq_tls_only, 2 tls_only). They are not counted as adds.
(2) Checksum
- sha256sum of the .tfplan is da17557b34aaede743007f71896ec2b485a5c6636f6df07d1107994ba0457972.
- The record plan_sha256 is the same value. They MATCH.
(3) Created resources by module (grep C, grouped by address)
- `module.data_lake` has 33: 5 each of bucket, lifecycle configuration, ownership controls, bucket policy, public access block and SSE configuration, plus 3 versioning.
  - The bucket keys are exactly artifacts, curated, graph, rag, raw.
  - Versioning is on artifacts, rag and raw.
- `module.data_lake_evidence` has 13: 2 each of bucket, lifecycle configuration, ownership controls, bucket policy, public access block and SSE configuration, plus 1 versioning.
  - The bucket keys are exactly logs and reports.
  - Versioning is on reports.
  - CONFIRMED: logs and reports are in the evidence module. raw, curated, graph, rag and artifacts are in `module.data_lake`.
  - Grep for `^  # module\.data_lake\S*\.aws_s3_bucket\.this` lists the 7 bucket addresses.
- `module.dynamodb` has 5 tables: ArtifactRegistry, EntityLinkCache, EvidenceBundle, QuerySession and RunLedger.
- `module.ecr` has 6: 3 repositories and 3 lifecycle policies.
- `module.iam` has 20:
  - 8 roles: deployment, emr_ec2, emr_service, sfn, and ecs[api, ecs-execution, loader, worker].
  - 8 inline role policies: api, deployment, ecs_execution, emr_ec2, emr_service_extra, loader, sfn, worker.
  - 1 policy attachment, 1 instance profile, and 2 Secrets Manager secrets.
- `module.messaging` has 10: 2 queues, 2 DLQs, 2 queue policies, 2 DLQ queue policies, 2 redrive-allow policies.
- `module.network` has 55: 1 VPC, 1 IGW, 6 subnets, 3 route tables with 6 associations and 1 route, 2 gateway VPC endpoints (S3 and DynamoDB), 1 default SG, 8 SGs, and the SG rules.
  - There is no NAT gateway and no EIP.
- `module.observability` has 9: 1 dashboard, 4 log groups (3 service plus sfn), 4 alarms (api_cpu, neptune_cpu, 2 dlq_not_empty).
- `module.s3_vectors` has 6: 1 vector bucket and 5 indexes.
- `module.workflow` has 1 state machine. `module.budget_audit` has 2: 1 budget and 1 CloudTrail.
- Sum: 2+33+13+5+6+20+10+55+9+6+1 = 160.
(4) Destroys and replacements
- grep -c X gives 0. grep `forces replacement` gives 0. grep `will be destroyed|must be replaced` gives 0. None, as expected.
(5) IAM
- Roles and trust:
  - The five `ecs[*]` roles trust ecs-tasks.amazonaws.com, per the grep `Service = ` after the `sts:AssumeRole` lines. I read the first one inline and the others by the same pattern.
  - emr_ec2 trusts ec2.amazonaws.com, emr_service trusts elasticmapreduce.amazonaws.com, and sfn trusts states.amazonaws.com.
  - The `deployment` role trusts the account root principal (`arn:aws:iam::<account-id>:root`).
  - emr_service has the managed policy AmazonEMRServicePolicy_v2 attached.
- Inline policy bodies:
  - Seven of the eight inline `aws_iam_role_policy` resources have `policy = (known after apply)`. Only `sfn` is rendered with jsonencode.
  - The sfn policy covers EMR steps on cluster/*, one events rule, and logs delivery on `*` (this is the ExecutionLogDelivery statement).
- DeleteJobOutputs and loader scoping, which I was asked about specifically:
  - The statements are visible in the plan, as the config of the `module.iam.data.aws_iam_policy_document.emr_ec2` and `.loader` data sources (R lines 2165 and 2261).
  - The action lists are visible. The resource ARNs inside them are "known after apply".
  - `DeleteJobOutputs` appears once, with the single action `s3:DeleteObject` and 3 resources.
  - The grep `s3:DeleteObject` finds exactly 1 occurrence in the whole plan.
  - The loader's `WriteLoadedTables` statement lists `dynamodb:BatchWriteItem`, `GetItem`, `PutItem`, `Query` and `UpdateItem` over 6 resources. That fits 3 tables plus 3 index ARNs.
  - Which tables and which three buckets those ARNs point at cannot be confirmed from the plan, because they are unknown. The final policy JSON is also unknown.
  - In short: the statements and action sets are visible. The resource scoping is known-after-apply and still rests on the code (modules/iam/main.tf:438-446 per the orchestrator's check).
(6) High-cost resources
- None in this configuration.
- Billable but small: the Secrets Manager secrets (2), the CloudWatch dashboard and 4 alarms, the CloudTrail trail, and S3 Vectors usage.
(7) Stateful resources and protection
- PITR: grep -c `point_in_time_recovery` gives 5 blocks, one per table. Their `enabled` values are:
  - ArtifactRegistry true
  - EntityLinkCache false
  - EvidenceBundle true
  - QuerySession false
  - RunLedger true
  - So PITR is on 3 of 5 tables. This matches the README, and w2b was wrong.
- DynamoDB `deletion_protection_enabled = false` on all 5, grep count 5. QuerySession also has TTL enabled.
- Buckets: all 7 have `force_destroy = false`, grep count 7.
  - The public access blocks and SSE configurations are present, 7 each (SSE appears at lines 847-921 and 1321-1338; I did not itemize each flag).
- S3 Vectors bucket has `force_destroy = false` and SSE AES256.
- Nothing carries an explicit deletion-protection setting beyond these. This is the course environment, which is ephemeral by design.
(8) Toggles-off: no hourly-billed resource
- No `aws_nat_gateway`, `aws_eip`, EMR, Neptune, ECS, API Gateway or VPC link appears in this plan. The two VPC endpoints are of type Gateway (free).
(9) Secrets
- grep -c `secret_string|secret_version|secret_binary` gives 0. Only the 2 `aws_secretsmanager_secret` containers are planned, with no secret version.
- Budget: the 4 `notification` blocks show "At least one attribute in this block is (or was) sensitive, so its contents will not be displayed."
- grep -ciE `@[a-z0-9-]+\.[a-z]{2,}` gives 0. No email appears in the plan.
- grep -ciE `tfstate|state-bucket` gives 0.

PLAN SUMMARY: both toggles on (course-analytics-on-runtime-on)
(1) Counts, commit and tree
- Text `^Plan:` gives "193 to add, 0 to change, 0 to destroy". The record says the same.
- grep -c C gives 193. grep -c X gives 0. The plan has 21 "will be read" data sources, which are the 18 above plus 3.
- Commit is 1ddef6ba2da7b3351185d8988176e51c1f1d40ef, tree dirty. analytics_enabled=true, runtime_enabled=true.
(2) Checksum
- sha256sum of the .tfplan is b2ad5cbdf82b0835c71d943d60bbf47dc1ceb07b4fe520eaa1bb881d9948b29d.
- The record plan_sha256 is the same value. They MATCH.
(3) Created resources by module
- It is a strict superset of the toggles-off plan: `comm -23` (off-only minus on) is empty.
- All 160 off-plan addresses are present. The other 33 come from `comm -13`:
  - `module.emr[0]` has 3: cluster, managed scaling policy, security configuration.
  - `module.neptune[0]` has 9: cluster, one writer instance, cluster and instance parameter groups, subnet group, bulk_load role and its policy, and 2 reader/loader role policies.
  - `module.network` has 3: EIP, NAT gateway, app egress route.
  - `module.runtime_compute[0]` has 18:
    - API Gateway v2: api, integration, route, stage, VPC link.
    - ECS: cluster, 2 services, 3 task definitions.
    - Autoscaling: 2 targets, a CPU policy and a queue policy.
    - Plus the apigw log group, a service-discovery namespace and a service.
- Bucket placement is the same as in the off plan (data_lake 33, data_lake_evidence 13).
(4) Destroys and replacements: none (grep X gives 0).
(5) IAM
- The same 8 roles and 8 inline policies, plus the 4 Neptune-related IAM resources above.
- The `DeleteJobOutputs` statement, the loader `WriteLoadedTables` statement and the DLQ policy documents show the same way as in the off plan. The grep for `DeleteJobOutputs|s3:DeleteObject|WriteLoadedTables|dynamodb:PutItem` returns 6 hits in each file. Actions are visible and resource ARNs are known after apply.
(6) High-cost resources, from the plan text
- EMR cluster: release emr-7.14.0, 1 primary (instance_count 1, m5.large) and core instance_count 2 (m5.large). EBS config is known after apply.
  - Managed scaling caps are maximum_capacity_units 4, maximum_core_capacity_units 2, maximum_ondemand_capacity_units 4.
  - Idle auto-termination is 1800 s. termination_protection is false.
- Neptune: 1 writer, db.t4g.medium, publicly_accessible false, storage_encrypted true, iam_database_authentication_enabled true, backup_retention_period 1, deletion_protection false, skip_final_snapshot true.
- NAT gateway plus EIP: a single NAT.
- API Gateway VPC link.
- ECS Fargate: desired_count 0, and autoscaling min 0 / max 2 on both services. Task sizes are cpu/memory 512/1024 (two tasks) and 256/512 (one).
(7) Stateful resources and protection
- The 5 DynamoDB tables are the same as in the off plan, with PITR true, false, true, false, true. Counted with grep `point_in_time_recovery`, 5 blocks.
- The buckets are the same as in the off plan, all with `force_destroy = false`.
- Neptune has deletion_protection=false and skip_final_snapshot=true, as above.
(8) Toggles-off: not applicable to this plan.
(9) Secrets
- Same as off: 2 containers, no secret value, no secret version. The budget notification blocks are redacted as sensitive. No email and no 12-digit ID leaks (I redacted account IDs in my own output).

DELTA VS PRE-REPAIR
- Add counts rose by exactly 2 per plan: 158 to 160 and 191 to 193. The old totals come from my w2b report.
- The 2 new resources are the same in both plans:
  - `module.messaging.aws_sqs_queue_policy.dlq["embedding-work"]`
  - `module.messaging.aws_sqs_queue_policy.dlq["graph-load"]`
  - Both DLQs have a queue policy. grep of `^  # \S+aws_sqs_queue_policy\.dlq\S* will` finds exactly these two, in each plan.
  - The `dlq_tls_only` policy documents are data sources and are not counted as adds.
- The module split changes only addresses, not the count:
  - w2b said data_lake had 46 resources (7 buckets with 6 sub-resources each, plus 4 versioning).
  - The new plan has 33 + 13 = 46. The same count has moved between two modules. Versioning is on the same 4 buckets (artifacts, rag, raw, reports).
  - Network is still 55 in the off plan, as in w2b. IAM is still 20.
- Resource addresses present in the new toggles-off plan but not derivable from the old plan by the data_lake split: only the 2 DLQ policies. Caveat: I no longer have the old plan text, so this is reasoning from w2b and from the arithmetic above (158 + 2 = 160), not a diff.
- The `api` security group no longer has the tag `for-use-with-amazon-emr-managed-policies`:
  - Grep gives 12 hits in each plan, which are `tags` plus `tags_all` on 6 resources.
  - Those 6 are the VPC, the 2 app subnets (`app[0]`, `app[1]`), and the three EMR security groups (emr_core, emr_master, emr_service).
  - `aws_security_group.api` is not among them (it is at line 3451 in the off plan and 3920 in the on plan).
- Not visible as plan differences, and so not confirmable from the text: the ingress port variable, scaling variables and alarm variables. The values show up unchanged (alarm settings and scaling targets). The EMR DeleteJobOutputs and loader scoping appear only in the data sources, as described above.

FINDINGS
1. Note-only. The statements `DeleteJobOutputs` and `WriteLoadedTables` are visible with their actions, but their resource ARNs and the rendered policy JSON are "known after apply" (R lines 2165 and 2261 in the off plan, 3 and 6 unknown resource entries respectively). The scoping to curated/graph/reports and to the 3 tables is therefore verified only by code review (modules/iam/main.tf:438-446 for the first), not by the plan. A post-apply read-only check would close this.
2. Note-only. The `deployment` role trusts the whole account root (`arn:aws:iam::<account-id>:root`). Principals in the account still need their own sts:AssumeRole permission. It is flagged here as a security-relevant item for the code-reviewer and the human.
3. Note-only. Persistent-environment protection is off in this plan: DynamoDB deletion_protection false (5 tables), Neptune deletion_protection false with skip_final_snapshot true, EMR termination_protection false, and every bucket and the vector bucket `force_destroy = false`. This is consistent with the course environment's cleanup design. The human should confirm it is intentional for the course env.
4. Note-only. The w2b claim "PITR enabled on all 5" was wrong. The plan has 3 true and 2 false (EntityLinkCache and QuerySession are off). The README's "PITR on 3 tables" is correct.
5. Note-only. Four CloudWatch alarms are created in the toggles-off plan, including `neptune_cpu` and `api_cpu` while Neptune and the runtime are off. They are not hourly compute resources and cost only a few cents a month. Not a defect.
6. Note-only. Nothing in the plan text shows a needs-fix item, so I list none. I also found no unexplained destroy or stateful replacement.
```
