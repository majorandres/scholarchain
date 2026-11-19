# Phase 12 — AWS infrastructure in Terraform (run early, in parallel with Phase 6)

Work order: the course specification's Phase 12 text (README.md "Phase 12"), quoted verbatim below. It is followed by the ScholarChain decisions T1 to T15, which refine the spec text and take precedence where the two differ. Read also the spec sections "S3 Vectors design", "Security requirements", "Cost controls" and "Runtime microservice graph" before you write a module.

```text
Use the infra-engineer agent to create the ScholarChain AWS infrastructure under infra/terraform and the approved operational scripts under scripts.

Required Terraform modules or equivalent organization:

1. Foundation
- Provider versions pinned.
- Remote state design documented.
- Required tags.
- Budget and cost-allocation tags where course accounts allow.

2. Network
- VPC in at least two Availability Zones.
- Public subnets only for approved ingress components.
- Private application and data subnets.
- Route tables, NAT or controlled egress, and VPC endpoints where justified.
- Security groups chained by service role rather than broad CIDR access.

3. Identity and encryption
- Least-privilege roles for EMR, ECS tasks, Step Functions, deployment execution, loaders, and runtime readers.
- Separate runtime and deployment permissions.
- KMS keys or approved AWS-managed encryption choices.
- Secrets Manager records referenced by ARN, never secret values in Terraform source or plans.

4. Data lake
- Raw, curated, graph, RAG, artifact, log, and report S3 buckets or prefixes.
- Versioning where needed.
- Encryption, public-access blocking, lifecycle rules, and deletion safeguards.
- Glue catalog resources when used.

5. EMR
- Hadoop and Spark applications.
- Managed scaling or instance-fleet policy.
- Log and bootstrap configuration.
- Bounded default capacity.
- Spot task capacity only when failure behavior is handled.

6. DynamoDB
- Required tables and indexes.
- On-demand or autoscaled provisioned capacity with justification.
- Point-in-time recovery where appropriate.

7. Neptune
- Cluster or serverless configuration.
- Subnet and parameter groups.
- Encryption, backups, deletion protection for non-ephemeral environments.
- Loader role and read-only runtime role.

8. S3 Vectors
- Vector bucket resources.
- Index resources for every required index.
- Encryption, tags, and access policies.
- Use current Terraform provider resources supported at implementation time and pin the provider version.

9. Optional OpenSearch
- Deploy only when used by an implemented and evaluated hot or hybrid tier.
- Define access, encryption, logging, and capacity policy.

10. Runtime compute
- ECR repositories with immutable Git SHA tags and scan-on-push.
- ECS cluster and Fargate task definitions.
- Services for query, graph retrieval, vector retrieval, ranking, answer synthesis, verification, and workers, or a justified consolidation that preserves independent scaling where needed.
- Internal service discovery and approved ingress.

11. Workflow and messaging
- Step Functions state machines.
- SQS queues and dead-letter queues.
- EventBridge rules when used.

12. Observability
- CloudWatch log groups.
- Dashboards and alarms.
- Metrics for EMR, ECS, SQS, Neptune, DynamoDB, S3 Vectors clients, API latency, LLM usage, and errors.

13. Cost and safety
- Bounded defaults.
- Environment-specific variable files without secrets.
- Deletion protection for stateful resources in persistent environments.
- Explicit cleanup mode for the course environment.

Required scripts:
- plan.sh
- deploy.sh
- rollback.sh
- smoke-test.sh
- run-bounded-pipeline.sh
- cleanup.sh

Script requirements:
- bash strict mode.
- No interactive prompts inside agent-run scripts.
- Refuse dirty source trees before deployment.
- Tag images by Git SHA.
- Print greppable step markers.
- Verify the deployed revision.
- Fail loudly with evidence.
- Never hide terraform plan output.
- Cleanup requires explicit human invocation and lists affected resources before deletion.

Run terraform fmt -check, terraform validate, a non-destructive plan, shell syntax checks, and security scans selected by the team.
Present the complete plan summary, add/change/destroy counts, estimated high-cost resources, stateful replacements, IAM changes, and required human actions. Do not apply.
```

## Decisions
- **T1. This phase runs early, in parallel with Phase 6, in the same checkout.**
  - It writes only `infra/terraform/**` and `scripts/**`. Phase 6 writes `modules/spark/**`, `modules/core/**`, `build.sbt` and `project/**` at the same time. Do not touch those.
  - Run no sbt command: Phase 6 runs sbt in this checkout, and two sbt runs collide. A Stop or SubagentStop refusal that names files under `modules/`, `build.sbt` or `project/` is Phase 6's work in progress: report it and go on.
  - Phases 7 to 10 are not built yet. Where Terraform needs their shape (DynamoDB tables, services, queues), take it from the spec and keep it in variables, so those phases change values, not structure.
- **T2. One environment, `course`, in us-east-1.** The $25 ceiling covers every provider and includes usage paid by credits (instructor, 2026-11-17).
  - Report a cost table: every billed resource, its hourly or monthly price, and the cost per day with the toggles off and with each toggle on.
  - Tags on every resource: course, project, environment, owner (a role name, never a person's name or email) and expiration date.
- **T3. Two toggles, both false by default.**
  - `analytics_enabled`: the EMR cluster.
  - `runtime_enabled`: Neptune, the ECS services, the ingress.
  - The NAT gateway exists only while either toggle is on.
  - With both off, `plan` creates only resources billed by use or close to zero: buckets, DynamoDB on-demand tables, the S3 Vectors bucket and indexes, ECR, SQS, Step Functions, log groups, IAM, the Secrets Manager containers, the budget and the trail.
  - The human turns a toggle on for a run window and off right after, and Neptune is torn down after each run.
- **T4. Network.**
  - VPC in two AZs. Public subnets hold only the NAT gateway (one, in one AZ; the single-AZ trade-off is stated).
  - Private app and data subnets.
  - Gateway endpoints for S3 and DynamoDB, which are free. An interface endpoint only with its cost in the table and a reason.
  - Security groups chained by role.
- **T5. Encryption uses AWS-managed keys** (SSE-S3, the DynamoDB and Neptune defaults, the S3 Vectors default), not customer-managed KMS keys. A customer key costs $1 a month each. Say so in the docs as the approved choice. TLS for everything in transit.
- **T6. State.**
  - `infra/terraform/bootstrap/`, with local state: one S3 state bucket, versioned, encrypted, public access blocked. The human applies it once.
  - The main stack `infra/terraform/envs/course/` uses the S3 backend with `use_lockfile = true` (native S3 locking, no DynamoDB lock table).
  - The state design and the threat "Terraform state compromise" are documented.
- **T7. Budget.** One monthly `aws_budgets_budget` of $25.
  - Alerts on actual cost at $10, $20 and $25, and on forecast cost at $25.
  - Credits are left out of the cost the budget counts, so it measures cost before credits.
  - The email comes from `TF_VAR_budget_email`, which the human sets in the shell. It never appears in a file, a default or a report.
  - Audit: one CloudTrail trail for management events into the log bucket. The first copy of management events is free.
- **T8. Secrets.**
  - Secrets Manager containers `scholarchain/anthropic-api-key` and `scholarchain/voyage-api-key`. There is no `aws_secretsmanager_secret_version`.
  - The human puts the values with the CLI. Tasks get them by ARN.
- **T9. S3 Vectors.**
  - Pin an AWS provider version that has the S3 Vectors bucket and index resources, and confirm it with `terraform providers schema -json` after `init`. Report the version.
  - The five indexes of the spec's "S3 Vectors design", each `-v1`.
  - Dimension as a variable, default 1024 for `voyage-4-lite`. Metric cosine.
  - Non-filterable metadata keys for the text pointer and the hash.
- **T10. Runtime compute.**
  - ECR repositories: immutable tags, scan on push, a lifecycle rule.
  - The services are a variable map, so Phase 10 sets the real list. The default is a justified consolidation: one `api` service (query, graph retrieval, vector retrieval, ranking, synthesis and verification as modules) and one `worker` service fed by SQS. Each has a maximum task count.
  - Ingress: prefer an API Gateway HTTP API with a VPC link to the ECS service through Cloud Map. That gives HTTPS without a domain and has no hourly load balancer. If it is blocked, an ALB is the fallback, with its cost and the TLS limit stated.
  - Everything here sits behind `runtime_enabled`, except ECR.
- **T11. Neptune.**
  - The cheapest configuration that the runtime can use: compare the smallest provisioned instance and serverless at minimum capacity in the cost table, and pick one.
  - Pin the engine version. IAM authentication on. A loader role and a read-only runtime role.
  - `course` is ephemeral, so deletion protection is off and the final snapshot is skipped, stated as the cleanup-mode choice. Backups 1 day.
- **T12. EMR.**
  - Release `emr-7.14.0` (Hadoop 3.4.2, Spark 3.5.8, Java 17), with the Hadoop and Spark applications.
  - 1 primary and 2 core nodes, small on-demand instances, managed scaling capped at 4 units.
  - Auto-termination after 30 idle minutes. Logs to the log bucket.
  - No spot.
  - Least-privilege service role and instance profile, scoped to the project buckets.
- **T13. Scripts in this phase:**
  - `plan.sh`: a read-only plan, with the plan's sha256 recorded and the full output shown;
  - `cleanup.sh`: lists every affected resource first, needs an explicit flag on the command line (no prompt), and refuses without it;
  - `emulator-check.sh` (T14).

  `deploy.sh`, `rollback.sh`, `smoke-test.sh` and `run-bounded-pipeline.sh` come in Phase 13, when the services and jobs they drive exist. The gate records that.
- **T14. AWS Emulator (course bonus, +5).** `infra/terraform/envs/emulator/` uses the same modules with local state and both toggles off.
  - `scripts/emulator-check.sh` refuses to go on unless `aws sts get-caller-identity` returns account `000000000000`, so nothing aimed at the emulator can reach the real account.
  - Document which modules the emulator supports, from its docs. Neptune, S3 Vectors and EMR are probably not supported; leave unsupported ones out of that root.
  - The emulator is not installed yet. The human installs it and runs any apply against it. The agent writes the files and stops.
- **T15. Security scans.** No scanner is installed (no tflint, checkov or tfsec). If the human installs checkov before wave 2, run it and report the findings. If not, record "not run", and code-reviewer covers IAM scope and public access by reading. `shellcheck` is installed: use it.

## Waves
- **Wave 1, infra-engineer:**
  - the bootstrap stack, the modules, `envs/course` and `envs/emulator`, and the T13 scripts;
  - `infra/terraform/README.md`: the state design, the toggles, the cost table and the human steps;
  - checks: `terraform fmt -check -recursive`, `terraform init -backend=false` and `terraform validate` in each root, `bash -n` and `shellcheck` on the scripts.

  Then **stop, and give the human the exact bootstrap commands**, with the admin profile, from a plain shell.
- **Human step:** apply the bootstrap stack (one S3 bucket). Optionally install checkov.
- **Wave 2, infra-engineer:** `scripts/plan.sh` with `scholarchain-ro` and `-lock=false`, twice: toggles off, and both toggles on. For each plan, report:
  - the add, change and destroy counts;
  - the IAM changes;
  - the high-cost resources;
  - the stateful resources;
  - the checksum.

  Plan files stay gitignored. The evidence holds the summaries, never the raw plan.
- **Wave 3:** a **code-reviewer** pass on `infra/**` and `scripts/**` against HEAD. It checks:
  - the spec gate and T1 to T15;
  - IAM scope;
  - no public bucket, database or index;
  - no secret value and no personal email anywhere;
  - the bounded defaults;
  - that the toggles really remove every hourly resource.

  Save it as `review-report.md`.

Spec gate:
- Terraform plan contains no unexplained destroy or replacement of stateful resources.
- IAM policies are scoped to actual resources and actions.
- Buckets and databases are not public.
- Default capacity is bounded.
- Secrets do not appear in source or plan output.
- Human reviews and signs the plan before any apply.
- Code reviewer approves the infrastructure diff.

## Rules
- Files change only through Write or Edit.
- No `terraform apply`, `destroy`, `import` or state command, and no AWS write. Only `scholarchain-ro`.
- Commit nothing.

## Evidence
- Reports: `agent-report-infra-w<N>.md`.
- Diffs: `diff-infra.patch` and `diff-scripts.patch`, against HEAD.
- Logs: `logs/phase-12-validation.log`, with the fmt, validate, shellcheck and plan summaries, and `git status --short -- infra scripts`.
- Stop at the human gate. Nothing is applied except the bootstrap, by the human.
