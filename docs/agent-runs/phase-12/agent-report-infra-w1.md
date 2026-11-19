# Phase 12 wave 1: infra-engineer report (verbatim)

```text
STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: ScholarChain Phase 12, wave 1: bootstrap stack, modules, envs/course, envs/emulator, T13 scripts, README. Authoring and static checks only. Nothing was planned, applied or deployed.

FILES CREATED (all under /home/majorandres/scholarchain)
(a) File tree. Everything is untracked (`git status --short -- infra scripts` shows `?? infra/` and `?? scripts/`).
infra/terraform/README.md
infra/terraform/bootstrap/{versions,variables,main,outputs}.tf, terraform.tfvars, .terraform.lock.hcl
infra/terraform/envs/course/{versions,variables,main,outputs}.tf, terraform.tfvars, .terraform.lock.hcl
infra/terraform/envs/emulator/{versions,variables,main,outputs}.tf, terraform.tfvars, .terraform.lock.hcl
infra/terraform/modules/<m>/{main,variables,outputs}.tf for m in:
  foundation network iam data_lake emr dynamodb neptune s3_vectors ecr
  runtime_compute messaging workflow observability budget_audit
scripts/plan.sh  scripts/cleanup.sh  scripts/emulator-check.sh
Gitignored `.terraform/` directories exist in the three roots. No state or plan files were created.

FILES MODIFIED: none.

COMMANDS RUN
- `terraform version` (v1.17.1) and `which terraform shellcheck`.
- `terraform init -backend=false` and `terraform validate` in each of the three roots.
- `terraform providers schema -json`, filtered with grep and a short `python3 -I` reader for resource attributes. Only the local-backend roots (bootstrap and envs/emulator) allow it.
- `terraform fmt -check -recursive`.
- `bash -n` and `shellcheck -x` on the three scripts.
- Read-only `aws neptune describe-orderable-db-instance-options` and `describe-db-engine-versions`, `--profile scholarchain-ro`, us-east-1. This was used to pick Neptune engine 1.4.8.1 on db.t4g.medium.
- `git status`.
- I also ran `terraform init` (no `-backend=false`) in envs/emulator. It uses a local backend, so no remote write happens and no state file is created.
- No sbt, plan, apply, destroy, import or state command.
- Three Bash calls were blocked by the guard (W4, X1, K1 glob on `$?`) and were not worked around. Two were scratch or grep commands and one was a compound loop. I re-ran each as simpler literal commands.

TEST RESULTS: not applicable (no sbt, no application code).

VALIDATION RESULTS: see "VALIDATION OUTPUT" below. fmt passes, all three roots validate, `bash -n` and `shellcheck` are clean. Checkov, tflint and tfsec: not run (not installed, T15).

ASSUMPTIONS
- The emulator is LocalStack (account 000000000000). The README support table is from memory and needs human confirmation. Neptune, S3 Vectors, EMR, runtime_compute and budget_audit are left out of the emulator root.
- All prices in the cost table are my estimates from memory (no web access). The human must verify them before apply.
- `AmazonEMRServicePolicy_v2` is used for the EMR service role, plus a PassRole inline policy on the instance role. I could not verify its content, or whether the EMR instance role needs more actions after a first real run.
- `expiration_date = 2026-12-31` in the tfvars files is a guess at the course end date. The owner tag is the role name `course-infra-owner`.
- App config mismatch: `modules/core` expects a single `SCHOLARCHAIN_DATA_BUCKET` plus prefixes. Infra creates 7 purpose buckets and passes one env var per bucket. `DATA_BUCKET` points at curated. Phases 7 and 10 must settle this.
- DynamoDB keys, SQS queue names, the service map (api, worker, loader), env var names and custom metric names are assumed from the spec. All are in variables.
- Neptune engine `1.4.8.1` is orderable for db.t4g.medium in us-east-1 per the read-only describe call.

RISKS
- No `terraform plan` has run, so resource-level API errors (for example EMR, Neptune or API Gateway argument rules) are not yet caught. Static validate only. Wave 2 will find them.
- The API Gateway route uses `AWS_IAM` authorization by default. Smoke tests in Phase 13 must SigV4-sign requests. Setting `route_authorization = NONE` would expose a public endpoint that spends model credits.
- Wildcards remain only where AWS has no resource-level support. They are listed in the README: `ecr:GetAuthorizationToken`, ECS RegisterTaskDefinition, PutMetricData (namespace-conditioned), Step Functions log delivery, and EMR `cluster/*` in this account and Region.
- Security-relevant (IAM, security groups, bucket policies): code-reviewer review and human approval are required before apply (law 7).
- Deployment role trust defaults to the account root when `deployment_trusted_principal_arns` is empty. Prefer listing the human's principal.
- The single NAT gateway is in one AZ (trade-off documented in the README).
- EMR in-transit and local-disk encryption are off (needs certificates and a customer key; T5 gap documented).
- EMR defaults to m5.large to fit the $25 ceiling. Spark may be tight on 8 GB nodes.
- `envs/course` cannot run `terraform providers schema` without a real backend. The S3 Vectors check was done in the emulator and bootstrap roots, which use the same provider constraint and lock.
- Phase 6 is running in parallel. No Stop or SubagentStop refusal occurred.

MANUAL ACTION REQUIRED
(d) Exact bootstrap commands (human, plain shell, admin profile `scholarchain`; do not run in the agent session):
  cd /home/majorandres/scholarchain/infra/terraform/bootstrap
  AWS_PROFILE=scholarchain terraform init
  AWS_PROFILE=scholarchain terraform plan -out=bootstrap.tfplan
  AWS_PROFILE=scholarchain terraform apply bootstrap.tfplan
  terraform output -raw state_bucket_name
- Note the printed bucket name, `scholarchain-tfstate-<account id>`. Later, in `infra/terraform/envs/course`, run `terraform init -backend-config="bucket=<name>"`, with `SCHOLARCHAIN_STATE_BUCKET=<name>` exported for `scripts/plan.sh`.
- Optional checkov install before wave 2: `pipx install checkov` (or `pip install --user checkov`).
- The scripts have no executable bit, because I could not chmod without a shell write. Run `chmod +x /home/majorandres/scholarchain/scripts/*.sh` once, or invoke them with `bash`.
- Verify the cost table prices and the LocalStack support list.
- For wave 2, set `TF_VAR_budget_email` in the shell (never in a file) and `SCHOLARCHAIN_STATE_BUCKET`.
- Commit `.terraform.lock.hcl` in the three roots. They are not ignored. The plan.sh `.tfplan` output suffix is already ignored.
- No `.gitignore` entry is needed (no BLOCKED-ON build-engineer item). The `terraform.tfvars` files hold non-secret values only and are meant to be committed.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human applies the bootstrap stack, then wave 2 (`scripts/plan.sh` twice with `scholarchain-ro`), then wave 3 code-reviewer review of `infra/**` and `scripts/**`.

Plan summary: plan not run (wave 1 by design; needs the state bucket from the bootstrap apply).

Environment variables (names only): `AWS_PROFILE`, `SCHOLARCHAIN_STATE_BUCKET`, `TF_VAR_budget_email`, `AWS_ENDPOINT_URL`, `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` (emulator), `CLAUDECODE` (read by cleanup.sh to refuse in an agent session).

Human approval points
- Bootstrap apply.
- Review and signing of the wave-2 plans.
- code-reviewer approval of IAM, security groups and bucket policies.
- Apply of `envs/course`, with toggles off first.
- Each toggle-on window.
- Putting the secret values.
- Verifying prices and the emulator support list.
- `cleanup.sh --yes-destroy-course` (human only).

(b) Version pins
- Terraform `>= 1.11.0, < 2.0.0` in every root and module (local binary: v1.17.1). `use_lockfile` needs 1.10 or later.
- AWS provider `~> 6.73`. Lock files in all three roots pin `registry.terraform.io/hashicorp/aws` to 6.73.0.
- S3 Vectors resource types found in the 6.73.0 schema: `aws_s3vectors_vector_bucket`, `aws_s3vectors_index`, `aws_s3vectors_vector_bucket_policy`. The index has a `metadata_configuration` block with `non_filterable_metadata_keys`; the bucket has `force_destroy`. (T9 confirmed.)
- Other pins: EMR `emr-7.14.0`, Neptune `1.4.8.1` (family `neptune1.4`).

(c) Cost table (faithful copy of the README's; estimates, to be verified; per day = 24 hours)

| Resource | Unit price | Off | Only analytics | Only runtime | Both |
|---|---|---|---|---|---|
| S3 buckets (7), a few GB | $0.023/GB-mo | $0.00-0.01 | same | same | same |
| DynamoDB on-demand, PITR on 3 tables | $0.625/M writes, $0.125/M reads, $0.25/GB-mo beyond 25 GB free, PITR $0.20/GB-mo | ~$0 | same | same | same |
| S3 Vectors bucket plus 5 indexes (at most 10k vectors) | $0.06/GB-mo, queries ~$2.5/M | ~$0 | same | same | same |
| ECR (3 repos) | $0.10/GB-mo | ~$0 | same | same | same |
| SQS (2 queues plus 2 DLQs) | $0.40/M, 1M free | $0 | same | same | same |
| Step Functions (standard) | $0.025/1k transitions | $0 | same | same | same |
| CloudWatch (logs, 1 dashboard, 3 alarms) | logs $0.50/GB; 3 dashboards and 10 alarms free | $0-0.01 | same | same | same |
| Secrets Manager (2) | $0.40/secret-mo | $0.03 | $0.03 | $0.03 | $0.03 |
| IAM, VPC, subnets, SGs, S3 and DynamoDB gateway endpoints | free | $0 | $0 | $0 | $0 |
| Budgets (1), CloudTrail (1 trail, first copy) | free | $0 | $0 | $0 | $0 |
| NAT gateway plus EIP | $0.045/h plus $0.005/h IPv4 plus $0.045/GB | $0 (not created) | $1.20 | $1.20 | $1.20 (shared) |
| EMR, 3x m5.large | EC2 $0.096/h plus EMR $0.024/h per node = $0.36/h ($0.48/h at 4-instance cap); EBS ~$0.02/h | $0 | $8.64 (24 h); ~$0.42/h all-in with NAT | $0 | $8.64 |
| Neptune db.t4g.medium (pick) | $0.076/h; storage $0.10/GB-mo; I/O $0.20/M | $0 | $0 | $1.82 | $1.82 |
| Neptune serverless, 1 NCU min (not picked) | $0.1608/NCU-h | n/a | n/a | $3.86 | n/a |
| ECS Fargate, api 0.5 vCPU/1 GB and worker 0.25 vCPU/0.5 GB, 1 task each | $0.04048/vCPU-h, $0.004445/GB-h; $0.037/h for both | $0 | $0 | $0.89 (max $1.78) | $0.89 |
| API Gateway HTTP API plus VPC link | $1.00/M requests; no hourly VPC link charge | $0 | $0 | ~$0 | ~$0 |
| Cloud Map namespace plus 1 instance | ~$0.50 and ~$1.00 per month | $0 | $0 | ~$0.05 | ~$0.05 |
| Interface VPC endpoints | none by default; $0.01/AZ-h each (~$0.48/day per endpoint in 2 AZs) plus $0.01/GB | $0 | $0 | $0 | $0 |
| **Total (typical)** | | **~$0.04** | **~$9.9** (~$0.42/run-hour) | **~$4.0** (up to ~$4.9) | **~$12.7**; a 4-hour window of both is ~$2.1 |

Neptune pick: provisioned db.t4g.medium ($0.076/h, $1.82/day) over serverless at the 1 NCU minimum ($0.1608/h, $3.86/day). `neptune_capacity_mode` can switch to serverless. No interface endpoints by default: ECR plus Logs would need 3, about $1.44/day, which is more than the shared NAT. Ingress is the API Gateway HTTP API plus VPC link plus Cloud Map. The ALB fallback is not coded (about $0.54/day plus LCUs, HTTP only without a domain) and is described in the README.
```

The VALIDATION OUTPUT section of this report is saved as `logs/phase-12-validation.log`.

## Orchestrator notes

- The orchestrator's Stop hook refused once during wave 1, naming `build.sbt` and `project/Dependencies.scala`. Those changes are Phase 6's work in progress. Per T1, no sbt command was run in this phase.
- The orchestrator read `infra/terraform/bootstrap/*` and confirmed it defines one bucket. The bucket is versioned, SSE-S3 encrypted, public-access blocked and TLS-only, with `prevent_destroy` set. The account ID is derived at apply time.
- An orchestrator sweep of `infra/` and `scripts/` found no email address, no `aws_secretsmanager_secret_version`, and no 12-digit account ID other than the emulator's `000000000000`.
