# Phase 12 wave 3: code-reviewer report (verbatim)

Scope: `infra/**` and `scripts/**` against HEAD (1ddef6b); both trees are untracked. Reviewed
state: after wave 2 run A (the I-2 emulator fix), with the plans the human ran on 2026-11-19
(sha256 a57b8d82… toggles off and ff144728… both on).

```text
STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: ScholarChain Phase 12, Wave 3. Read-only adversarial review of `infra/**` and `scripts/**` against HEAD. Both trees are untracked, so every file in them is the diff. `.terraform/` caches were skipped.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). I used only Read, Grep and Glob.
TEST RESULTS: These are reported, not observed. Validation log and infra reports: `terraform fmt -check` passes, `validate` passes in all three roots, `bash -n` and `shellcheck` are clean, and checkov/tflint/tfsec were not run. Plans run by the human with scholarchain-ro: toggles off 158/0/0, sha256 a57b8d82…; both on 191/0/0, sha256 ff144728…. I did not recompute the checksums.
VALIDATION RESULTS: I read every `.tf`, tfvars and lock file in infra, the README and all three scripts. I checked the plan texts with Grep and partial reads.
- The toggles-off plan has no NAT gateway, EIP, EMR, Neptune, ECS, VPC link or interface endpoint.
- The both-on plan adds exactly 33 resources: emr 3, neptune 9, NAT/EIP/route 3, runtime_compute 18.
- There is no `0.0.0.0/0` or `::/0` ingress anywhere. No `@` string appears in either plan text.
- No account ID, state bucket name or email address is in any versioned file under infra/, scripts/ or docs/agent-runs/phase-12/.
ASSUMPTIONS:
- Findings 2 and 8 rely on documented AWS behaviour: EMRFS/Hadoop output commit semantics, AWS's minimal EMR instance-profile example, and the EMR managed-scaling limits excluding the primary node. I did not verify these in this repository.
- I could not verify that the bootstrap local state exists. The guard blocked my Glob for `*.tfstate*` (class K1). I did not retry, and that check is not needed for the verdict.
RISKS:
- Both plans were taken on a dirty, untracked tree at commit 1ddef6b. Any fix below invalidates both checksums, so the human must re-plan before signing.
- Nine of the ten IAM policy bodies are "known after apply" in the plans, so I reviewed IAM scope from source only.
MANUAL ACTION REQUIRED: The human re-runs both plans after the fixes and signs the new checksums. The human gate on plan signing still applies.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: infra-engineer fixes findings 1 and 2 (and the minor findings at the human's discretion). Then the human re-plans, a code-reviewer re-review follows, and the human signs the plan.

VERDICT: REQUEST_CHANGES

FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MAJOR | `scripts/cleanup.sh:22-23, 120-132`; `infra/terraform/modules/data_lake/main.tf:18,30` | `AWS_PROFILE=scholarchain scripts/cleanup.sh --yes-destroy-course` at course end. | Cleanup mode makes all 7 buckets `force_destroy`, then destroys them. That includes `reports` (versioned evidence) and `logs` (the CloudTrail audit trail and EMR logs), every object version is lost, and only the state bucket is kept. Nothing checks for an archive first. The spec "Cleanup requirements" says the script "must not delete evidence required for grading before the instructor approves its archival location" and must distinguish "S3 buckets and retained evidence". This is irreversible data loss. | infra-engineer | Re-read both files. The only RETAINED item is the bootstrap bucket. No archive flag or check exists. |
| 2 | MAJOR | `infra/terraform/modules/iam/main.tf:414-422` (also 432-443) | The first EMR step of a Hadoop MapReduce job (FileOutputCommitter) or a Spark `overwrite` write to the curated or graph bucket. | The instance role has `s3:PutObject` and `s3:AbortMultipartUpload` but no `s3:DeleteObject`. EMRFS implements rename as copy plus delete, the committer deletes `_temporary/`, and overwrite deletes old output, so each of these gets AccessDenied. The Phase 15 pipeline fails at its first commit while EMR hours are billed. AWS's own minimal EMR instance-profile example includes `s3:DeleteObject`. The README (lines 215-216) flags extra actions only as a vague assumption. Fix: add `s3:DeleteObject` scoped to `curated/*`, `graph/*` and `reports/*`. | infra-engineer | Re-read the policy document: there is no DeleteObject in any statement. The runtime effect is based on documented AWS behaviour and was not observed. |
| 3 | MINOR | `scripts/cleanup.sh:18-19, 120-125` | The configuration has changed since the last apply (for example new Phase 13 queues or tables), then `--yes-destroy-course` runs. | Step 5 is a full `apply -auto-approve` whose plan was never listed (step 4 lists a destroy plan, not this apply). It can create or replace resources before the destroy, contradicting the header's claim of "in-place changes only". | infra-engineer | Re-read. There is no target, no plan file and no check for zero adds. |
| 4 | MINOR | `infra/terraform/modules/network/main.tf:240` | Any EMR cluster under `AmazonEMRServicePolicy_v2`. | The `api` task security group carries `for-use-with-amazon-emr-managed-policies=true`, so the EMR service role's tag-conditioned EC2 permissions extend to the runtime security group, which EMR never uses. This is unneeded privilege. README lines 213-215 say only the VPC, subnets and EMR groups are tagged. | infra-engineer | Re-read. The tag is merged on `aws_security_group.api`. |
| 5 | MINOR | `infra/terraform/modules/iam/main.tf:296-306` | A loader task run (or a bug in it) that `PutItem`s into `EvidenceBundle` or `QuerySession`. | The loader role can write every table, including the runtime audit tables. This is the spec's "audit-record tampering" threat and is not least privilege. Scope it to the tables it actually loads. | infra-engineer | Re-read. The resource is `local.all_table_and_index_arns`. |
| 6 | MINOR | `infra/terraform/modules/network/variables.tf:39-49`; `infra/terraform/modules/runtime_compute/variables.tf:107`; `infra/terraform/envs/course/main.tf:52-60` | Phase 10 sets `services = { api = { port = 9000, … } }`. | The VPC link and api security-group rules stay on 8080, because the root never passes `api_port` or `neptune_port` to the network module. Ingress then fails (503). This breaks T1's promise that later phases change values, not structure. | infra-engineer | Re-read. The ports are two independent defaults and the root passes neither. |
| 7 | MINOR | `infra/terraform/modules/runtime_compute/main.tf:169-171, 190-192`; `infra/terraform/modules/observability/main.tf:38-41, 52-55` | Tuning scale or alarm behaviour per environment. | Scaling targets (60% CPU, 10 messages), cooldowns and alarm periods are literals in module code. CLAUDE.md forbids hardcoded thresholds. | infra-engineer | Re-read. |
| 8 | MINOR | `infra/terraform/README.md:85, 110, 115`; `infra/terraform/modules/emr/main.tf:85-95` | Reading the cost table against the both-on plan. | The README says "3 alarms"; the plan creates 4. It says EMR is "capped at 4 instances, $0.48/h". EMR managed-scaling limits cover core and task nodes only, so the cap is 1 primary plus 4, about $0.60/h plus EBS. This is a structural error in the estimate, separate from the price estimates accepted under I-6. | infra-engineer | The alarm count is verified in the plan (api_cpu, 2 DLQ alarms, neptune_cpu). The primary-node exclusion is from AWS documentation and is not verified here. |
| 9 | MINOR | `infra/terraform/bootstrap/.terraform.lock.hcl:6` against `infra/terraform/bootstrap/versions.tf:7` | `terraform init` in bootstrap. | The lock file records the constraint `~> 6.20`; the configuration says `~> 6.73`. The lock file is stale (the selected 6.73.0 still satisfies the constraint). Validation log lines 45-48 claim that all three roots show `~> 6.73`, which is false for bootstrap. | infra-engineer | Grep of all three lock files. |
| 10 | MINOR | `scripts/emulator-check.sh:115-117` | An agent runs `bash scripts/emulator-check.sh --apply`. | T14 says the human runs any apply against the emulator, but `--apply` has no `CLAUDECODE` refusal (cleanup.sh has one). The impact is local only, because the account check and `allowed_account_ids` still hold. | infra-engineer | Re-read. |
| 11 | NOTE | `scripts/plan.sh:32, 114-115` | Another local user reads `/tmp/scholarchain-plans/*.tfplan`. | A `.tfplan` holds sensitive values (the budget email) and the account ID in clear. The directory and files are created with the default umask. Suggest `umask 077`. | infra-engineer | Re-read. |
| 12 | NOTE | `infra/terraform/modules/iam/main.tf:171-179` | n/a | The api task role has `GetSecretValue` even though secrets are injected through the execution role. This is redundant unless the application fetches secrets at runtime. | infra-engineer | Re-read. |
| 13 | NOTE | `infra/terraform/modules/runtime_compute/main.tf:179-204` | A backlog of more than 10 messages. | The comment says "about 10 visible messages per task", but target tracking on the queue's total visible messages drives the worker to `max_count`. Cost stays bounded at 2 tasks. | infra-engineer | Re-read. |
| 14 | NOTE | `docs/agent-runs/phase-12/agent-report-infra-w2b.md:52, 90` | n/a | The report claims PITR on all 5 tables. The plan shows PITR on 3 (ArtifactRegistry, EvidenceBundle, RunLedger), which matches the README. This is a claim refuted by evidence, not a code defect. | infra-engineer (report content) | Plan lines 1428-1642. |
| 15 | NOTE | `infra/terraform/modules/messaging/main.tf:16-24` | n/a | The DLQs have no TLS-only deny policy; the main queues do. | infra-engineer | Re-read. |
| 16 | NOTE | `infra/terraform/modules/data_lake/main.tf:121-134`; `infra/terraform/modules/budget_audit/main.tf:56-68` | n/a | CloudTrail logs expire after 30 days in an unversioned bucket. The README calls the trail free, which holds only if no other trail exists in the account (unverified). | infra-engineer | Re-read. |

FINDINGS BY OWNER
infra-engineer: 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16

GATE CHECKLIST
- No unexplained destroy or replacement of stateful resources: PASS. Both plans show 0 to change and 0 to destroy.
- IAM scoped to actual resources and actions: PASS on scope, FAIL on correctness (finding 2). Minor scope issues: 4 and 5.
  - Every wildcard resource: `ecr:GetAuthorizationToken` (execution and deployment roles); `ecs:Describe/Register/ListTaskDefinitions` (deployment); `cloudwatch:PutMetricData` with a namespace condition (api and worker); Step Functions log-delivery actions; EMR `cluster/*` limited to this account and Region; DynamoDB `table/index/*`.
  - All are justified. No `*` action exists. The `Principal *` entries are only in TLS Deny statements.
  - PassRole is scoped (ECS roles with a `PassedToService` condition; the EMR EC2 role to ec2).
  - Trust policies use `aws:SourceAccount` where supported. The deployment role trusts the account root, which is I-4; the README states it at lines 281-283 and the code matches at iam main.tf:534.
  - Runtime and deployment roles are separate.
- Buckets and databases not public: PASS.
  - All 4 public-access-block flags on every bucket, plus TLS-only policies.
  - Neptune: `publicly_accessible=false`, in data subnets with no internet route.
  - No CIDR ingress.
  - The API route defaults to `AWS_IAM` with a stage throttle of rate 10 and burst 20.
  - The vector bucket has no resource policy.
- Default capacity bounded: PASS.
  - EMR: 1+2 nodes, managed scaling max 4 with a validation guard, 1800 s idle termination, no spot.
  - ECS: max 2, validation ≤4, desired 0.
  - DynamoDB: on demand.
  - Neptune: 1× db.t4g.medium; serverless max 4 NCU.
  - Log retention 14 days. SQS retention 4 days, DLQ 14 days.
- Secrets not in source or plan: PASS.
  - No `aws_secretsmanager_secret_version`.
  - The budget email is `sensitive`, has no default, and is hidden in the plan.
  - No account ID, state bucket name or email in versioned files.
- Human signs the plan: n/a (human gate; re-plan after the fixes).
- Code reviewer approves: FAIL (REQUEST_CHANGES).
- T1–T15:
  - 13 areas: PASS. OpenSearch, Glue and EventBridge are omitted with stated reasons.
  - Pins: PASS. Terraform `>=1.11,<2`, AWS `~> 6.73` locked at 6.73.0, `emr-7.14.0`, Neptune 1.4.8.1 (minor issue: finding 9).
  - Tags: PASS. Provider `default_tags` in every root; owner is a role name with an email check.
  - Budget: PASS. $25 limit; actual alerts at $10, $20 and $25; forecast at 25; `include_credit=false`.
  - CloudTrail: PASS.
  - Secrets containers: PASS.
  - S3 Vectors: PASS. 5 spec indexes, each `-v1`, dimension variable defaulting to 1024, cosine, `textS3Uri` and `textHash` non-filterable.
  - Neptune: PASS. IAM auth on, loader and read-only roles (the read-only policy has no write action), backups 1 day, deletion protection off, final snapshot skipped.
  - ECR: PASS. Immutable tags, scan on push, lifecycle rule.
  - Services: PASS. A variable map with max counts.
  - HTTP API with VPC link and Cloud Map: PASS.
  - State: PASS. `use_lockfile`, partial backend, bootstrap.
  - T13: PASS. Only the three scripts exist; the Phase 13 scripts are absent by design.
- Toggles remove every hourly resource: PASS. `count` on emr, neptune and runtime_compute, and on the NAT, EIP and route through `nat_enabled`. Interface endpoints default to empty. Confirmed in the toggles-off plan.
- Scripts:
  - Strict mode, no prompts, greppable markers: PASS.
  - `plan.sh` (full plan output, sha256 recorded, never applies): PASS.
  - `cleanup.sh` (lists first, needs the flag, refuses inside an agent session): PASS, but see findings 1 and 3.
  - `emulator-check.sh`: PASS. Profile refusal, exact endpoint regex and STS account check all happen before any terraform call, and the provider also has `allowed_account_ids`.
  - No word-splitting or injection bugs found. Every expansion is quoted and `--name` is validated.
- Emulator and I-2: PASS. Only the I-2 facts are stated as confirmed; everything else is labelled assumed. Neptune, S3 Vectors and EMR are excluded. The provider sets `s3_use_path_style` only in this root.
- Hardcoded values: MINOR (findings 6 and 7). No bucket names, endpoints or account IDs appear in module code. The backend `region` literal is unavoidable in a backend block.
- Cost table coverage: it covers every billed resource type in the both-on plan, including NAT, the EIP's IPv4, EMR EC2, fee and EBS, Neptune, Fargate, API Gateway, Cloud Map, Secrets, S3, DynamoDB/PITR, S3 Vectors, ECR, SQS, Step Functions, CloudWatch, the budget and CloudTrail. Only the counts are wrong (finding 8). Negligible items not listed: NAT internet egress, and Route 53 and KMS request charges.
- I-4, I-6, I-7: each is stated in the README and implemented as described.
```

(File paths in the findings table are shown relative to the repository root.)

## Orchestrator verification

The orchestrator checked findings 9 and 14 directly, read-only, on 2026-11-19:
- Finding 9 is confirmed. `infra/terraform/bootstrap/.terraform.lock.hcl:6` has
  `constraints = "~> 6.20"`. The envs/course and envs/emulator lock files have `~> 6.73`.
- Finding 14 is confirmed. The toggles-off plan has 5 `point_in_time_recovery` blocks, with
  `enabled = true` at lines 1429, 1534 and 1642 and `enabled = false` at 1479 and 1584. PITR is on
  3 tables, as the README says. The w2b report (F-2 and its PITR line) is wrong on this point.
