# Phase 12 wave 2, run B: infra-engineer plan summaries (verbatim)

The human ran `scripts/plan.sh` twice in a separate terminal with the read-only profile, into
`/tmp/claude-1001/phase-12-plans/`. infra-engineer summarized the plans read-only. The raw plan
files hold the account ID and stay out of the repository.

```text
STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 12, WAVE 2 part B (plan summaries, read-only). Summarize the two human-run plans: toggles off and both toggles on.
FILES CREATED: none. (A few scratch files were written under the scratchpad directory by the first diff command. They are not project files. I did not mean to create any file; this is disclosed here.)
FILES MODIFIED: none
COMMANDS RUN: read-only shell inspection only. `sha256sum`, `cat` of the two `.record` files, `grep`, `sed`, `sort`, `comm` and `wc` on the plan `.txt` files and on `infra/terraform/**` sources. No terraform, aws or sbt command. Several of my commands were blocked by the guard (X1, K1), mostly over `$VAR` or `.*` in the command text. I rewrote them with literal paths and did not work around the guard.
TEST RESULTS: not applicable (no tests run)
VALIDATION RESULTS: both checksums match (below). Plan text counts and record counts agree. Neither plan has a change or destroy.
ASSUMPTIONS:
- Plan text is the tee'd `terraform plan` output. It has no plan.sh STEP, PLAN-SUMMARY, PLAN-CHECKSUM or RESULT lines, so the `.record` is the only source for sha256, commit and tree state.
- Prices are the README's estimates (I-6).
RISKS: see FINDINGS. The main one is that 9 of the 10 IAM policy bodies are "known after apply" in the plan. The IAM scope was therefore checked from source, not from the plan (F-1).
MANUAL ACTION REQUIRED: human approval of both plans after code-reviewer review (IAM, security groups and bucket policies are security-relevant, law 7). The human, not an agent, applies.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer review (wave 3), then the human reviews and signs the plan checksums.

=== PLAN SUMMARY: toggles off (course-analytics-off-runtime-off) ===
1. Counts: plan text "158 to add, 0 to change, 0 to destroy". The record says 158 to add, 0 to change, 0 to destroy. They agree. Record: commit 1ddef6ba2da7b3351185d8988176e51c1f1d40ef, tree_infra_scripts=dirty, analytics_enabled=false, runtime_enabled=false. The dirty state is expected, because infra and scripts are untracked. The plan is bound to HEAD plus uncommitted infra changes, so the human must not edit infra or scripts after this plan and before the apply.
2. Checksum: sha256 of the .tfplan is a57b8d824f77ba7ca6b5510ed2d05eb477e8087d348d211cbe5351b7b2fc28b8. The `.record` plan_sha256 is the same. MATCH.
3. Created resources by module (158):
- budget_audit 2: monthly budget (limit 25 USD), CloudTrail trail (single-region, log file validation on).
- data_lake 46: 7 buckets (artifacts, curated, graph, logs, rag, raw, reports), each with lifecycle, ownership controls, bucket policy, public access block (all four flags true) and SSE-S3. Versioning on 4 (artifacts, rag, raw, reports).
- dynamodb 5: ArtifactRegistry, EntityLinkCache, EvidenceBundle, QuerySession, RunLedger.
- ecr 6: 3 repositories (api, loader, worker) and 3 lifecycle policies.
- iam 20: 8 roles (deployment, 4 ECS roles named api, ecs-execution, loader and worker, emr_ec2, emr_service, sfn), 1 instance profile, 8 inline role policies, 1 managed-policy attachment, 2 Secrets Manager secrets.
- messaging 8: 2 queues, 2 DLQs, 2 queue policies, 2 redrive-allow policies.
- network 55: VPC, internet gateway, 6 subnets, 3 route tables with 6 associations, public route, default SG, 8 SGs, 2 gateway endpoints (S3 and DynamoDB), 15 egress rules, 11 ingress rules.
- observability 9: dashboard, 4 log groups, 4 alarms (the plan text shows api_cpu, 2 DLQ alarms and neptune_cpu).
- s3_vectors 6: 1 vector bucket and 5 indexes.
- workflow 1: Step Functions state machine.
- Not created, as designed: KMS keys, Secrets Manager versions, interface endpoints, NAT.
4. Destroys and replacements: none. The text has zero "destroyed", "replaced", "forces replacement" or "updated" matches. No stateful resource (S3, S3 Vectors, DynamoDB, Neptune, Secrets Manager, ECR) is destroyed or replaced. All of them are new creates.
5. IAM, from the plan plus source. A caveat: in the plan only the sfn policy is expanded. The others are `data.aws_iam_policy_document` values "known after apply", so I read the actions from `modules/iam/main.tf` and `modules/neptune/main.tf`.
- deployment: trust is the account root (known limit I-4, listed in the README). Policy covers: ECR push and pull on the 3 repository ARNs; ECS service update and RunTask scoped to the name prefix; iam:PassRole on the 4 ECS roles only, with a condition; states:Start, Describe and Stop on the state machines; S3 get and put on the artifacts bucket only; log reads on the project log groups. It has no Terraform or IAM-write actions. Wildcard resources: ecr:GetAuthorizationToken and the ECS task-definition read and register actions. Both are justified in the README ("IAM" section).
- ecs-execution, api, worker and loader roles: trust is ecs-tasks.amazonaws.com with an aws:SourceAccount condition. ecs-execution has ECR pull on the repository ARNs, log writes on the log-group pattern, and GetSecretValue on the two secret ARNs. api has S3 read on rag and curated, DynamoDB read (Get, BatchGet, Query) on tables and indexes, optional writes on 2 audit and session tables, s3vectors query, SQS send, and PutMetricData. worker has SQS consume, S3 read on rag, DynamoDB writes on run-state tables, s3vectors put, and PutMetricData. loader has S3 read on curated, graph and rag, S3 PutObject on rag, DynamoDB writes, s3vectors, and SQS send. All are scoped to ARNs. Wildcard: cloudwatch:PutMetricData with a namespace condition, justified in the README.
- emr_service: trust is elasticmapreduce.amazonaws.com with aws:SourceAccount. It has the AWS-managed AmazonEMRServicePolicy_v2 plus an inline iam:PassRole on the emr_ec2 role with a condition. The README flags the managed policy's content as unverified.
- emr_ec2: trust is ec2.amazonaws.com with no Condition (normal for instance roles). The inline policy is S3 get, put, list and multipart on the project buckets only.
- sfn: trust is states.amazonaws.com with aws:SourceAccount. Actions are EMR AddJobFlowSteps, Describe and Cancel on `cluster/*` in this account and Region (the README justifies it: the cluster ID does not exist until the toggle is on). Also three events actions on the single EMR-sync rule, and log-delivery actions on `*`, which the README justifies.
- Wildcard flags overall: the 4 `*`-resource items above, plus EMR `cluster/*`. All are justified in README "IAM". No `*` action appears anywhere.
- Secrets Manager: 2 empty secrets with no version. Both use the default AWS-managed key.
6. High-cost resources: none. No hourly-billed resource is in this plan (see 8). The only recurring costs are the cost-table lines at about $0.04 per day: S3, DynamoDB on demand, Secrets Manager $0.03, and a few cents of CloudWatch.
7. Stateful resources and protection:
- S3 (7): force_destroy=false, versioning on 4 of 7 (artifacts, rag, raw, reports; not curated, graph or logs), public access block on, SSE-S3.
- DynamoDB (5): PAY_PER_REQUEST, PITR enabled on all 5, deletion_protection_enabled=false, AWS-owned-key SSE.
- S3 Vectors: force_destroy=false, SSE-S3.
- ECR: force_delete=false, IMMUTABLE tags, scan on push, AES256.
- Secrets: recovery_window_in_days=7.
- No Neptune in this plan.
8. No hourly-billed resource appears. In the resource list there is no NAT gateway, EIP, EMR cluster or its security configuration, Neptune cluster or instance, ECS cluster or service, VPC link, interface endpoint, load balancer or Cloud Map namespace. The only VPC endpoints are the two free gateway endpoints. All five checks pass.
9. Secrets: zero matches for AKIA, ASIA, sk-ant, private key or "password". There is no `aws_secretsmanager_secret_version`. The budget notification blocks print "At least one attribute in this block is (or was) sensitive, so its contents will not be displayed", and no email-shaped string appears in the file. So the budget email is hidden. Wording differs from the literal "(sensitive value)", which is note-only. The plan text does contain the 12-digit account ID (in role conditions and in the vector bucket name). The plan files are therefore sensitive local artifacts and must not be committed or pasted.
10. Contradictions: none found. See FINDINGS for notes.

=== PLAN SUMMARY: both toggles on (course-analytics-on-runtime-on) ===
1. Counts: plan text "191 to add, 0 to change, 0 to destroy". The record agrees. Record: commit 1ddef6ba2da7b3351185d8988176e51c1f1d40ef, tree_infra_scripts=dirty, analytics_enabled=true, runtime_enabled=true.
2. Checksum: sha256 of the .tfplan is ff14472836325f2ec2d68d457f51e81198a2435765e3c76ea2c3bdd33656380b. The `.record` plan_sha256 is the same. MATCH.
3. Created resources: the 158 above plus 33 (see TOGGLE DIFF). Per module in the toggles-on plan: emr 3, neptune 9, network 58 (55 plus 3), runtime_compute 18, all other modules unchanged. Totals: iam 20 (the neptune-owned bulk-load role is counted under neptune), 191 in all.
4. Destroys and replacements: none (zero matches for destroyed, replaced, forces replacement or updated). No stateful resource is destroyed or replaced. The new Neptune cluster and instance are creates.
5. IAM changes: the same 8 roles and 8 inline policies as the toggles-off plan, plus these in the neptune module:
- aws_iam_role.bulk_load: trust is rds.amazonaws.com with aws:SourceAccount. Policy read-graph-bucket: s3:GetObject on graph bucket objects, and s3:ListBucket and GetBucketLocation on the graph bucket.
- Inline policy neptune-load on the loader role, and neptune-read-only on the api role. These come from `modules/neptune/main.tf` lines 140 to 164. Both are scoped to the cluster's data resource ID, with no `*` resource. I did not list their actions in full, so reviewers should check that the read-only policy has no write actions.
- No new `*` action or `*` resource beyond the toggles-off list.
6. High-cost resources and their cost-table lines:
- NAT gateway plus Elastic IP: $0.045 plus $0.005 per hour, about $1.20 per day (README "NAT gateway" line). Single NAT; the plan adds only 1 NAT, 1 EIP and 1 route (app egress).
- EMR cluster: 1 primary and 2 core, m5.large, on demand, release emr-7.14.0, idle auto-termination 1800 s, managed scaling min 2 and max 4 instances (max core 2, max on-demand 4), termination_protection=false. About $0.36 to $0.48 per hour ("EMR 3 m5.large nodes" line).
- Neptune db.t4g.medium, 1 instance, no replica: about $0.076 per hour ("Neptune db.t4g.medium" line).
- ECS Fargate: api and worker services have desired_count=0, autoscaling min 0 and max 2, no public IP. They cost $0 until deploy sets a count; at 1 task each it is about $0.037 per hour. The 3 task definitions are free.
- API Gateway HTTP API plus VPC link: no hourly charge. Cloud Map private DNS namespace: about $0.50 per month.
7. Stateful additions: Neptune cluster storage_encrypted=true (AWS-managed key), backup_retention_period=1, deletion_protection=false, skip_final_snapshot=true, publicly_accessible=false, IAM database authentication on, engine 1.4.8.1. This is the documented ephemeral choice (README T11). The stateful resources from the toggles-off plan are unchanged.
8. Not applicable here (toggles-off only).
9. Secrets: same as toggles-off. No secret value, no secret version, and the budget notification contents are hidden. The ECS task definitions reference secrets by ARN (valueFrom).
10. The toggles-on plan has no 0.0.0.0/0 inbound rule. The 7 occurrences are the 5 HTTPS (443) egress rules plus the 2 default routes: public to internet gateway, and app subnets to NAT. The data subnets have no internet route.

=== TOGGLE DIFF ===
Resources in the toggles-off plan but not in the toggles-on plan: none. The toggles-on plan is a strict superset of the toggles-off plan: 158 plus 33 equals 191, with 0 changes and 0 destroys. The toggles add exactly these 33:
- analytics (3): module.emr[0] aws_emr_cluster.this, aws_emr_managed_scaling_policy.this, aws_emr_security_configuration.this.
- runtime, Neptune (9): module.neptune[0] aws_neptune_cluster.this, aws_neptune_cluster_instance.writer, aws_neptune_subnet_group.this, aws_neptune_cluster_parameter_group.this, aws_neptune_parameter_group.this, aws_iam_role.bulk_load, aws_iam_role_policy.bulk_load, aws_iam_role_policy.loader["scholarchain-course-loader"], aws_iam_role_policy.reader["scholarchain-course-api"].
- runtime, compute (18): module.runtime_compute[0] aws_ecs_cluster, 2 ecs_service (api and worker), 3 ecs_task_definition (api, loader and worker), 2 appautoscaling_target, 2 appautoscaling_policy (api cpu and worker queue), aws_apigatewayv2_api, integration, route, stage and vpc_link, aws_cloudwatch_log_group.apigw, aws_service_discovery_private_dns_namespace and aws_service_discovery_service.
- either toggle (3): module.network aws_eip.nat[0], aws_nat_gateway.this[0], aws_route.app_egress[0].

=== FINDINGS ===
F-1 note-only: 9 of the 10 IAM policy documents are "known after apply" because the `data.aws_iam_policy_document` values are read during apply. The plan checksum therefore does not pin the policy actions as text. I reviewed them from source (`infra/terraform/modules/iam/main.tf` and `infra/terraform/modules/neptune/main.tf`). The reviewer should read the source, not the plan, for IAM scope. A needs-fix change is only needed if the human wants the plan to show the policy text: the policy documents would have to be built from values known at plan time. Not recommended.
F-2 note-only: the README cost table (line 105) says "PITR on 3 tables", but the plan has PITR on all 5 DynamoDB tables. The PITR cost is still small. The README line should say 5. It is documentation inside `infra/terraform/README.md`, so it is mine to fix in a later run. Line 110 says "3 alarms", while the plan shows 4 CloudWatch alarms (api_cpu, 2 DLQ, neptune_cpu). Within the free tier; fix with the line above.
F-3 note-only: versioning is on 4 of 7 buckets (not curated, graph or logs). This was not in the work order and is not contradicted by T1 to T15 as I read them, but the reviewer should confirm it is intentional. The curated and graph outputs are rebuilt from raw by the pipeline. Evidence logs are in `reports`, which is versioned. A fix would be in `infra/terraform/envs/course` or the `data_lake` bucket map, if the human wants versioning on curated.
F-4 note-only: stateful deletion protection is off. The 5 DynamoDB tables have deletion_protection_enabled=false. Neptune has deletion_protection=false and skip_final_snapshot=true. Law 4 asks for protection in persistent environments. The README (line 91) states `course` is ephemeral and tied to the cleanup-mode decision (T11, I-3). S3 buckets (force_destroy=false), ECR and S3 Vectors are not set to be force-deleted. This is a documented, accepted deviation.
F-5 note-only: the deployment role's trust is the account root (I-4), as recorded in the README.
F-6 note-only: the plan text and tfplan files hold the 12-digit account ID. The vector bucket name embeds it. They are not secrets, but they must not be committed or pasted verbatim into reports.
F-7 note-only: Secrets Manager secrets are named `scholarchain/anthropic-api-key` and `scholarchain/voyage-api-key`, with no environment prefix. This is fine in a single-environment account. A second environment would collide.
F-8 note-only: the Neptune and EMR resources, and every other module in the toggles-on plan, carry the five tags (course, environment, expiration, owner, project) on every resource type that supports tags. No missing tag found. Resources without tags are types that cannot be tagged (S3 sub-resources, routes, associations, integration and route, dashboard, ECR lifecycle, EMR scaling and security configuration, inline policies).
F-9 note-only: no public bucket, no inbound CIDR rule, no unbounded capacity. The toggles-on plan has these bounds: EMR max 4 instances with idle termination at 30 minutes; ECS max 2 per service, with desired count 0; API Gateway throttle as documented. EMR in-transit encryption is off (I-7), as accepted.
F-10 note-only: the plan text files carry no plan.sh STEP, PLAN-SUMMARY, PLAN-CHECKSUM or RESULT lines. Only the `.record` carries the checksum and tree state. If the gate expects those marker lines in the `.txt`, `scripts/plan.sh` would need to tee them (`scripts/plan.sh`, in the output section). I did not inspect that script in this run.
Needs-fix: none. No contradiction with T1 to T15 or I-1 to I-7 was found.

Plan summary: toggles off, checksum a57b8d824f77ba7ca6b5510ed2d05eb477e8087d348d211cbe5351b7b2fc28b8, 158 add, 0 change, 0 destroy, 0 stateful replacements, 8 IAM roles with 8 inline policies and 1 attachment, no high-cost resources. Both toggles on, checksum ff14472836325f2ec2d68d457f51e81198a2435765e3c76ea2c3bdd33656380b, 191 add, 0 change, 0 destroy, 0 stateful replacements, 1 more IAM role (Neptune bulk-load) and 2 more inline policies, and NAT, EMR and Neptune as high-cost items.

Environment variables (names only): none were set or required for this run. The human's plan runs use the read-only profile `scholarchain-ro`.

Human approval points:
1. code-reviewer review of IAM, security groups and bucket policies (law 7) before any apply.
2. The human accepts F-2 to F-5, in particular the deletion-protection decisions (F-4) and the account-root trust (F-5).
3. The human signs the checksum for the plan they intend to apply, and applies with the admin profile in a separate terminal. The toggles-on plan is the one for a run window, and the human turns the toggles off right after it.
4. The tree is dirty and infra is untracked (commit 1ddef6b plus uncommitted files). If infra or scripts change before the apply, both plans must be redone.
```
