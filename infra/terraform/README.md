# ScholarChain infrastructure (Terraform)

Phase 12, wave 1. One environment, `course`, in us-east-1 (decision T2). This directory only
*describes* infrastructure. Nothing here has been applied. Only the human applies, with the admin
profile, in a separate terminal.

## Layout

```text
infra/terraform/
  bootstrap/            local state; one S3 bucket that will hold the course state (T6)
  modules/
    foundation/         required tags and name prefix (no resources)
    network/            VPC, 2 AZs, subnets, routes, NAT (toggled), gateway endpoints, security groups
    iam/                roles (runtime, batch, orchestration, deployment), Secrets Manager containers
    data_lake/          raw, curated, graph, rag, artifacts, logs, reports buckets (the course root calls it
                        twice: the regenerable five, and module.data_lake_evidence for logs and reports)
    emr/                EMR 7.14.0 cluster, managed scaling, security configuration
    dynamodb/           on-demand tables from a variable map
    neptune/            cluster, instance, parameter and subnet groups, loader and read-only IAM
    s3_vectors/         vector bucket and the five indexes
    ecr/                immutable-tag repositories, scan on push, lifecycle
    runtime_compute/    ECS cluster, Fargate tasks and services, Cloud Map, API Gateway HTTP API ingress
    messaging/          SQS queues with dead-letter queues
    workflow/           Step Functions batch pipeline (EMR steps)
    observability/      log groups, one dashboard, a few alarms
    budget_audit/       monthly budget with alerts, CloudTrail management-event trail
  envs/
    course/             S3 backend, two toggles, every module
    emulator/           local state, emulator-supported modules only (T14)
scripts/                plan.sh, cleanup.sh, emulator-check.sh (T13)
```

The spec's 13 areas map onto the modules like this. Foundation: `foundation`. Network: `network`.
Identity and encryption: `iam` (and AWS-managed encryption, below). Data lake: `data_lake`. EMR:
`emr`. DynamoDB: `dynamodb`. Neptune: `neptune`. S3 Vectors: `s3_vectors`. Optional OpenSearch:
not deployed. Runtime compute: `ecr` plus `runtime_compute`. Workflow and messaging: `messaging`
plus `workflow`. Observability: `observability`. Cost and safety: `budget_audit`, the bounded
defaults, the toggles, and `scripts/cleanup.sh` (see "Cleanup" below: it keeps the evidence).

Versions: Terraform `>= 1.11.0, < 2.0.0`; AWS provider `~> 6.73`, locked in each root's committed
`.terraform.lock.hcl` (see the version recorded there). `use_lockfile` needs Terraform 1.10 or
newer.

## State design

- `bootstrap/` uses **local state** (it cannot keep its own state in the bucket it creates). It
  creates exactly one resource group: the bucket `scholarchain-tfstate-<account id>`, versioned,
  SSE-S3, all four public-access blocks, bucket-owner-enforced ownership, a TLS-only bucket policy,
  noncurrent versions expiring after 90 days, and `prevent_destroy`. Its local state file is
  ignored by Git. If it is lost, the bucket is simply imported or left alone: it is one bucket.
- `envs/course/` uses the **S3 backend** with `use_lockfile = true`: native S3 locking, no
  DynamoDB lock table. The bucket name contains the account ID, so it is **not in any file**. It is
  supplied when you initialise: `terraform init -backend-config="bucket=<name>"`.
- `scripts/plan.sh` runs `plan -lock=false` with the read-only profile, because the read-only
  identity cannot write the lock object.
- The emulator root (AWS Emulator) uses local state and a provider locked to account `000000000000`.

### Threat: Terraform state compromise

State holds resource IDs, ARNs, endpoints and sometimes secret material. Someone who can read it
learns the architecture. Someone who can write it can make Terraform destroy, recreate or point
resources somewhere else on the next apply.

| Control | Where |
|---|---|
| No secret value ever enters state: Secrets Manager holds containers only, there is no `aws_secretsmanager_secret_version`, and the budget email is a sensitive variable supplied through `TF_VAR_budget_email` | `modules/iam`, `modules/budget_audit` |
| Bucket private (four public-access blocks), TLS only, SSE-S3 | `bootstrap/` |
| Versioning keeps 90 days of earlier state, so a bad or malicious write can be rolled back by the human | `bootstrap/` |
| Only the human's admin profile writes state. `scholarchain-ro` can read it for plans but cannot write or lock | profile rule in `CLAUDE.md` |
| State bucket survives `cleanup.sh`; its deletion is a separate human act and blocked by `prevent_destroy` | `bootstrap/`, `scripts/cleanup.sh` |
| CloudTrail records every state-bucket and Terraform-driven API call (management events) | `modules/budget_audit` |
| `*.tfstate`, `*.tfplan` and `.terraform/` are Git-ignored; plan files and state are never put in evidence | `.gitignore`, `scripts/plan.sh` |

Residual risk: a principal with S3 write on the state bucket can still tamper with state. The
course account has one human administrator, so there is no separation of duties beyond the
read-only profile.

## The two toggles (decision T3)

Both default to `false` in `variables.tf` and in `envs/course/terraform.tfvars`.

| State | What exists |
|---|---|
| Both off | Buckets, DynamoDB tables, the S3 Vectors bucket and 5 indexes, ECR, SQS, Step Functions, log groups, dashboard and alarms, IAM, 2 empty Secrets Manager containers, the budget, the CloudTrail trail, and the free network parts (VPC, subnets, route tables, gateway endpoints, security groups). **No NAT gateway.** |
| `analytics_enabled = true` | The EMR cluster (1 primary and 2 core, `m5.large`, on demand; managed scaling may add up to 4 core and task nodes, never counting the primary, so the cap is 1 primary plus 4 scaled nodes; idle auto-termination after 30 minutes). Also the NAT gateway. |
| `runtime_enabled = true` | Neptune (one `db.t4g.medium` instance), the ECS cluster, services and task definitions, Cloud Map, the API Gateway HTTP API and VPC link. Also the NAT gateway. |
| Either on | One NAT gateway and its Elastic IP: `nat_enabled = analytics_enabled || runtime_enabled`. |

The human turns a toggle on for a run window and off right after. Neptune is torn down after each
run: turning `runtime_enabled` off destroys the cluster, and it is created with
`skip_final_snapshot = true` and `deletion_protection = false` because `course` is ephemeral (the
cleanup-mode choice, decision T11). Graph data is rebuilt from the S3 outputs by the loader. Always
pass **both** toggles on the command line so one run never flips the other by accident.

## Cost table (decision T2)

The ceiling is $25 for everything, including usage paid by credits. Prices are my estimates for
us-east-1 on-demand from memory, with no web access in this run: **the human must verify them
against the AWS pricing pages before applying** (ASSUMPTION). Daily figures are 24 hours. A run
window of N hours costs about N times the hourly figure.

| Resource | Unit price | Toggles off, per day | Only `analytics_enabled`, per day | Only `runtime_enabled`, per day | Both on, per day |
|---|---|---|---|---|---|
| S3 buckets (7), a few GB | $0.023 per GB-month | $0.00 to 0.01 | same | same | same |
| DynamoDB, on demand, PITR on 3 tables | $0.625 per M writes, $0.125 per M reads, $0.25 per GB-month beyond 25 GB free, PITR $0.20 per GB-month | about $0.00 | same | same | same |
| S3 Vectors bucket and 5 indexes (at most 10,000 vectors) | storage $0.06 per GB-month, queries about $2.5 per M | about $0.00 | same | same | same |
| ECR (3 repositories) | $0.10 per GB-month | about $0.00 | same | same | same |
| SQS (2 queues and 2 DLQs) | $0.40 per M requests, 1M free | $0.00 | same | same | same |
| Step Functions (standard) | $0.025 per 1,000 transitions | $0.00 | same | same | same |
| CloudWatch (logs, 1 dashboard, 4 alarms: api CPU, Neptune CPU, one per dead-letter queue) | logs $0.50 per GB ingested; first 3 dashboards and 10 alarms free | $0.00 to 0.01 | same | same | same |
| Secrets Manager (2 secrets) | $0.40 per secret-month | $0.03 | $0.03 | $0.03 | $0.03 |
| IAM, KMS (none created), VPC, subnets, security groups, S3 and DynamoDB gateway endpoints | free | $0.00 | $0.00 | $0.00 | $0.00 |
| Budgets (1), CloudTrail (1 trail, first management-event copy) | free | $0.00 | $0.00 | $0.00 | $0.00 |
| NAT gateway, 1, plus its Elastic IP | $0.045 per hour plus $0.005 per hour for the public IPv4, plus $0.045 per GB processed | $0.00 (not created) | $1.20 | $1.20 | $1.20 (shared) |
| EMR: 3 `m5.large` nodes (1 primary, 2 core) | per node: EC2 $0.096 per hour plus EMR fee $0.024 per hour, so $0.36 per hour for the cluster. The managed-scaling cap excludes the primary: 1 primary plus up to 4 scaled nodes is 5 nodes, $0.60 per hour ($14.40 per 24 hours) at the cap; EBS about $0.02 per hour per node on top | $0.00 | $8.64 if left running 24 hours (about $0.42 per hour all-in with the NAT) | $0.00 | $8.64 |
| Neptune `db.t4g.medium` (pick) | $0.076 per hour; storage $0.10 per GB-month; I/O $0.20 per M | $0.00 | $0.00 | $1.82 | $1.82 |
| Neptune serverless at 1 NCU minimum (not picked) | $0.1608 per NCU-hour | n/a | n/a | $3.86 | n/a |
| ECS Fargate: api 0.5 vCPU 1 GB, worker 0.25 vCPU 0.5 GB, 1 task each | vCPU $0.04048 per hour, GB $0.004445 per hour: $0.037 per hour for both | $0.00 | $0.00 | $0.89 (up to $1.78 at max 2 each) | $0.89 |
| API Gateway HTTP API and VPC link | $1.00 per M requests; no hourly VPC link charge | $0.00 | $0.00 | about $0.00 | about $0.00 |
| Cloud Map namespace (private hosted zone) and 1 registered instance | about $0.50 and about $1.00 per month | $0.00 | $0.00 | about $0.05 | about $0.05 |
| Interface VPC endpoints | none by default; $0.01 per AZ-hour each (about $0.48 per day per endpoint in 2 AZs) plus $0.01 per GB | $0.00 | $0.00 | $0.00 | $0.00 |
| **Total (typical)** | | **about $0.04** | **about $9.9** (EMR 24 hours); about $0.42 per run hour | **about $4.0** (up to about $4.9) | **about $12.7**; a 4-hour window of both is about $2.1 |

Reading the table against the $25 ceiling: one 4-hour window with both toggles on is about $2.1, so
the budget allows a handful of windows. Leaving EMR on for 24 hours costs about $9.9 (about $16
with the NAT and EBS if it scaled to the 5-node cap the whole day), which is why it self-terminates after 30
idle minutes and why the toggle goes off right after the run. The NAT
gateway is the largest always-possible hourly item once anything is on, and it is created only
while a toggle is on.

### Neptune: provisioned versus serverless (decision T11)

| Option | Hourly | Per day | Notes |
|---|---|---|---|
| Provisioned `db.t4g.medium`, 1 instance, no replica | $0.076 | $1.82 | Smallest class orderable for engine 1.4.8.1 in us-east-1 (checked with a read-only `describe-orderable-db-instance-options`). Burstable CPU. |
| Serverless, 1 NCU minimum | $0.1608 | $3.86 | Scales to a 4 NCU cap, but the minimum alone costs twice the provisioned instance. |

**Pick: provisioned `db.t4g.medium`.** It is the cheapest configuration the bounded runtime can
use. `capacity_mode = "serverless"` is implemented in the module and can be selected through the
`neptune_capacity_mode` variable if a load test needs it. The engine is pinned to `1.4.8.1`, IAM
authentication is on, backups last 1 day, the server query timeout is 120 seconds, and storage is
encrypted with the AWS-managed key.

## Encryption: AWS-managed keys are the approved choice (decision T5)

No customer-managed KMS key is created (each costs $1 per month). Encryption at rest uses
AWS-managed or service-owned keys: SSE-S3 on every bucket, the DynamoDB default (AWS-owned key),
the Neptune default (`aws/rds`), SQS-managed SSE, S3 Vectors SSE-S3, ECR AES256, and EMRFS SSE-S3.
Secrets Manager uses its default `aws/secretsmanager` key. Everything in transit uses TLS: bucket and
queue policies deny non-TLS requests, and the API Gateway endpoint is HTTPS only.

Known gaps from that choice: EMR in-transit encryption and local-disk encryption need certificates
and a customer key, so they are off. Cluster traffic stays inside private subnets and
security-group-chained groups. Key policies cannot be used to restrict who may decrypt. Recorded
for the reviewer.

## Network (decision T4)

- VPC `10.20.0.0/16` in two AZs. Public subnets are used only for the NAT gateway. Application
  subnets (private) hold tasks, the VPC link and the EMR cluster. Data subnets (private) hold Neptune
  and have **no route to the internet at all**.
- Gateway endpoints for S3 and DynamoDB (free). Interface endpoints only through the
  `interface_endpoints` variable, empty by default. Each would cost about $0.48 per day for two
  AZs; ECR and CloudWatch Logs together would need three, about $1.44 per day, more than the shared
  NAT gateway, so none is justified.
- **Single NAT gateway, in one AZ.** A second one would double the hourly cost. If that AZ fails, the
  application subnets lose outbound internet (model-provider and ECR traffic) until the NAT is
  recreated. The cost of the course ceiling outweighs availability, and runs are short and
  attended. Data subnets and the gateway endpoints are unaffected.
- Security groups chain by role: `vpclink` to `api` to `neptune`, with `worker` and `loader` also
  reaching `neptune`; EMR primary, core and service-access groups chain on 8443 and 9443. No inbound
  rule uses a CIDR. The only CIDR rules are HTTPS (443) egress for AWS and model-provider APIs.

## Ingress (decision T10)

An **API Gateway HTTP API with a VPC link to the `api` ECS service through Cloud Map**
(`ingress_service`). That gives HTTPS on the default `execute-api` endpoint without a domain or a
certificate, and no hourly load balancer. The route uses `AWS_IAM` authorization by default, so
requests must be SigV4-signed (for example with `awscurl`): without it, an open endpoint could be
used to spend model credits. The stage is throttled to 10 requests per second (burst 20). The ALB
fallback was not needed, so it is not coded. If it is ever needed: an ALB costs about $0.0225 per
hour (about $0.54 per day) plus LCUs, and gives only HTTP unless a domain and an ACM certificate are
added, which would break the TLS-everywhere rule.

The default services are one consolidated `api` (query, graph retrieval, vector retrieval, ranking,
synthesis and verification as modules, max 2 tasks) and one SQS-fed `worker` (max 2 tasks, scaled on
queue depth), plus a `loader` task definition run on demand. `desired_count` and `min_count` default
to 0: the images do not exist until Phase 13's `deploy.sh` pushes them, which then registers the
task definition revision and sets the count. Terraform ignores `task_definition`, `desired_count`
and `container_definitions` afterwards. Phase 10 replaces the map with the real list.

Ports and tuning come from root variables, so later phases change values, not structure. `api_port`
(default 8080) feeds the api service's container port (when its entry sets none), the api security
group and the VPC link rule; a services entry with a different ingress port is refused at plan time.
`neptune_port` (default 8182) feeds the Neptune cluster and the security group rules. Scaling targets
and cooldowns (`cpu_scaling_target_percent`, `queue_scaling_target_messages`, the four
`*_cooldown_seconds`) and alarm thresholds, periods and evaluation periods (`cpu_alarm_*`,
`dlq_alarm_*`) are root variables whose defaults are the values the stack was designed with. Worker
scaling is target tracking on the queue's total visible messages: any backlog above the target keeps
scaling out until `max_count`, the hard cap.

## Optional OpenSearch: not deployed

No implemented and evaluated hot or hybrid tier uses OpenSearch, and the spec forbids an
always-on cluster without one. There is no OpenSearch module. When Phase 10 or 11 implements and
measures such a tier, it gets its own module with access, encryption, logging and capacity policy,
and an entry in this cost table.

Also not used, so not created: Glue Data Catalog (no Athena or Glue workload exists) and
EventBridge rules (no scheduled or event-driven trigger is implemented). The Step Functions role
only carries the AWS-managed EMR synchronization rule name that the `.sync` integration needs.

## IAM

Separate roles for runtime and deployment: `ecs-execution` (pull images, write logs, inject the two
secrets), `api` (read-only runtime reader), `worker` (SQS consumer), `loader` (writes the stores),
`emr-service`, `emr-ec2` (project buckets only), `sfn` (EMR steps), and `deployment` (assumed by the
human; pushes images, updates services, starts the state machine; it does not run Terraform).
Resource scoping is by ARN wherever the API supports it. Wildcard resources remain only where AWS
offers no resource-level permission: `ecr:GetAuthorizationToken`, ECS task-definition registration,
`cloudwatch:PutMetricData` (restricted by namespace condition), Step Functions log delivery, and EMR
cluster ARNs (`cluster/*` in this account and Region, because the cluster ID does not exist until
the toggle is on). Neptune data-plane policies are attached by the `neptune` module to the
cluster's resource ID. The EMR service role uses AWS's tag-scoped managed policy
`AmazonEMRServicePolicy_v2`; the `network` module tags only the VPC, subnets and the three EMR
security groups accordingly (the runtime `api` group is not tagged). The EMR instance role may
`s3:DeleteObject` on the curated, graph and reports buckets only (the prefixes the jobs write: EMRFS
commits by copy then delete, and an overwrite deletes old output); raw, artifacts and logs get no
delete. The `loader` role reads and writes only the tables it loads (RunLedger, EntityLinkCache and
ArtifactRegistry, the batch-load bookkeeping tables the storage design assigns to loaders), and has
no write on `EvidenceBundle` or `QuerySession`, which only the `api` writes (`loader_writable_tables`
in the `iam` module). Whether the EMR instance role needs further actions after the first real run is
unverified (ASSUMPTION), as is the exact content of that managed policy.

Secrets: `scholarchain/anthropic-api-key` and `scholarchain/voyage-api-key` are created empty. The
human puts values; tasks receive them by ARN through the task definition `secrets` field.

## Cleanup (decision I-8, item 1)

`scripts/cleanup.sh` is human-only (admin profile, plain shell; it refuses inside an agent session).
It prints what it will delete and what it keeps before it changes anything.

| Command | Effect |
|---|---|
| `--list-only` | Inventory, the DELETE and KEEP listing, the change plan and the destroy plan. Changes nothing. |
| `--yes-destroy-course` | Deletes every hourly and costly resource and the regenerable buckets (raw, curated, graph, rag, artifacts). **Keeps the `reports` and `logs` buckets with all their objects, and the state bucket.** |
| `--yes-destroy-course --delete-evidence-buckets --archive-location TEXT --archive-manifest FILE` | Also deletes the reports and logs buckets. Refuses unless the archive check passes. |

How the evidence is kept: the root creates `reports` and `logs` in their own module instance,
`module.data_lake_evidence`. Every plan the script makes is targeted at the resource addresses in the
course state minus that module (addresses come from the read-only `terraform state list`; the script
uses no `state rm`, `state mv` or `import`). The evidence buckets also have no `force_destroy` unless
the flag is given, so an untargeted destroy would fail on a non-empty bucket instead of deleting
objects. The kept buckets stay in the course state. A later `terraform apply` of `envs/course` recreates
everything else (including the CloudTrail trail) and finds the evidence buckets already there.

No unlisted apply runs. The only change before the destroy (cleanup mode on, deletion protection off,
the toggles kept at their current values) is a saved plan printed in full. The script refuses the run
if that plan adds, destroys or replaces anything (in-place updates only), then applies that exact
plan file. The destroy is also a saved plan, printed in full and applied as that file; the script
refuses it if it would touch the evidence module.

The archive check (what the script verifies, and only that): `--archive-location` is non-empty text
(recorded, not contacted); `--archive-manifest` is a non-empty file where every line is in `sha256sum`
format, no path is absolute or contains `..`, at least one path is under `reports/` and one under
`logs/`, and `sha256sum --check` passes from the manifest's directory (so the archived copy must still
be there). It cannot prove the archive is complete or that the location is the approved one.

The human produces the manifest after the default cleanup (the CloudTrail trail is gone then, so logs
stop growing):

```text
mkdir -p ARCHIVE/reports ARCHIVE/logs
aws s3 sync s3://REPORTS_BUCKET ARCHIVE/reports   # names: terraform output bucket_names
aws s3 sync s3://LOGS_BUCKET ARCHIVE/logs
(cd ARCHIVE && find reports logs -type f -print0 | sort -z | xargs -0 sha256sum > manifest.sha256)
```

`sync` copies current object versions only. Copy ARCHIVE to the instructor-approved location, then run
`scripts/cleanup.sh --yes-destroy-course --delete-evidence-buckets --archive-location "<where>"
--archive-manifest ARCHIVE/manifest.sha256`.

## Emulator (decision T14, bonus)

`envs/emulator/` uses the same modules with local state. The emulator is **AWS Emulator**
(github.com/aws/aws-emulator, the instructor's bonus; decision I-2).

**Confirmed** (from its documentation, checked 2026-11-18, decision I-2):

- The endpoint is `https://127.0.0.1:9297`. Use 127.0.0.1, not localhost: S3 needs path-style
  requests, so only the emulator root sets `s3_use_path_style = true`.
- Credentials come from files, not key variables: `AWS_SHARED_CREDENTIALS_FILE` and
  `AWS_CONFIG_FILE`. The check script also accepts key variables, and refuses any real-account profile.
- The TLS certificate is self-signed: set `AWS_CA_BUNDLE` for the CLI and the provider.
- Set `AWS_EC2_METADATA_DISABLED=true` and `AWS_DISABLE_HOST_PREFIX_INJECTION=true`. Region
  `us-east-1`. `aws sts get-caller-identity` returns `000000000000`.
- It keeps state **in memory only** (everything is lost when it stops), has **one Region and one
  account**, and does **no IAM policy evaluation**, so it cannot validate the IAM policies. Terraform
  support varies by service.
- Neptune, S3 Vectors and EMR support is **unconfirmed**, so they stay out of the emulator root.
  The human starts it with telemetry off.

**Assumed, not confirmed** (the human prunes modules the emulator rejects):

| Module | In emulator root | Support |
|---|---|---|
| foundation | yes | n/a (no resources) |
| network (no NAT) | yes | assumed partly (VPC, subnets, security groups; gateway endpoints uncertain) |
| data_lake | yes | assumed (S3) |
| dynamodb | yes | assumed |
| messaging | yes | assumed (SQS) |
| ecr | yes | uncertain |
| iam (with Secrets Manager) | yes | assumed (created, not evaluated) |
| observability | yes | assumed for alarms and log groups; dashboard uncertain |
| workflow | yes | assumed (Step Functions) |
| neptune, s3_vectors, emr, runtime_compute, budget_audit | **no** | unconfirmed or irrelevant |

Safety: the emulator root carries the fixed local endpoint as the `emulator_endpoint` variable
(default `https://127.0.0.1:9297`, validated as a 127.0.0.1 address); no module has an endpoint. The
provider skips credential validation and the metadata lookup, has
`allowed_account_ids = ["000000000000"]`, and sends every service call to the emulator.
`scripts/emulator-check.sh` only checks that variables are set (it never reads or prints a
credential file), and refuses unless the endpoint is exactly the 127.0.0.1 address, `AWS_CA_BUNDLE`
and credentials are present, no real-account profile is set, and `aws sts get-caller-identity`
returns `000000000000`.

The human's commands, in a plain shell (the paths are documentation text for the human's own
machine; agents never read them):

```text
export AWS_SHARED_CREDENTIALS_FILE=~/.aws/emulator/9297/emulator_credentials
export AWS_CONFIG_FILE=~/.aws/emulator/9297/config
export AWS_CA_BUNDLE=~/.aws/emulator/9297/ca.pem
export AWS_EC2_METADATA_DISABLED=true
export AWS_DISABLE_HOST_PREFIX_INJECTION=true
export AWS_REGION=us-east-1
export AWS_ENDPOINT_URL=https://127.0.0.1:9297
scripts/emulator-check.sh
```

## Known limits and accepted gaps

- **Deployment role trusts the account (decision I-4).** The `deployment` role's trust policy names
  the account, so any principal in the account that is allowed `sts:AssumeRole` can assume it. This is
  accepted for a single-user course account. code-reviewer checks it in wave 3.
- **Prices are estimates (decision I-6).** The cost table is from memory. The real cost is measured
  from Cost Explorer and the budget after each run, before and after credits.
- **EMR encryption gap (decision I-7).** EMR in-transit encryption and at-rest encryption of local
  disks stay off (decision T5: no customer key).
- **Versioning stays on 4 buckets (decision I-10).** raw, rag, artifacts and reports are versioned.
  Curated and graph data are regenerable from the pipeline. The logs bucket is protected by the
  cleanup rule (it is kept), not by versioning.
- **Deletion protection stays off for DynamoDB and Neptune in `course` (decision I-11).** The
  environment is torn down after each run, and cleanup keeps the evidence.
- **CloudTrail is free only if it is the account's only trail (decision I-9, item 16).** Logs expire
  after 30 days. The human checks with `aws cloudtrail describe-trails --profile scholarchain-ro`
  that no other trail exists before applying.
- **The api task role can read its secrets at runtime (decision I-9, item 12, deferred).** Phase 10
  decides how the application reads secrets and may remove that grant.
- `scripts/plan.sh` sets `umask 077`, so the plan files in its out-dir are owner-only.
  `scripts/emulator-check.sh --apply` refuses inside an agent session.

## Security scans (decision T15)

`terraform fmt -check`, `terraform validate` and `shellcheck` were run (see the validation log).
Checkov, tflint and tfsec are **not installed: not run**. If the human installs checkov before wave
2, the infra-engineer runs it and reports the findings. code-reviewer covers IAM scope and public
access by reading.

## Human steps

All commands run from a plain shell, not inside an agent session.

1. **Bootstrap (once, admin profile).** From the repository root:

   ```text
   cd infra/terraform/bootstrap
   AWS_PROFILE=scholarchain terraform init
   AWS_PROFILE=scholarchain terraform plan -out=bootstrap.tfplan
   AWS_PROFILE=scholarchain terraform apply bootstrap.tfplan
   terraform output -raw state_bucket_name
   ```

   Note the printed bucket name: it feeds the next step. Then
   `export SCHOLARCHAIN_STATE_BUCKET=<that name>`.
2. **Optional: install checkov** (for wave 2), for example `pipx install checkov`.
3. **Initialise the course stack.** `export TF_VAR_budget_email=<your address>` (never put it in a
   file), then `cd infra/terraform/envs/course` and
   `terraform init -backend-config="bucket=${SCHOLARCHAIN_STATE_BUCKET}"`.
4. **Plan with the read-only profile.** `AWS_PROFILE=scholarchain-ro scripts/plan.sh` (toggles off),
   then again with `--analytics on --runtime on`. Review the counts, IAM changes, replacements,
   high-cost resources and checksum. code-reviewer must also review the security-relevant changes.
5. **Apply (admin profile, toggles off first).**
   `AWS_PROFILE=scholarchain terraform apply -var analytics_enabled=false -var runtime_enabled=false`
6. **Put the secret values** (admin profile; read each value silently, never put it in a file):
   `read -rs V; aws secretsmanager put-secret-value --secret-id scholarchain/anthropic-api-key --secret-string "$V"`
   and the same for `scholarchain/voyage-api-key`.
7. **Run window.** Apply with a toggle on, run the work, then apply with both off:
   `terraform apply -var analytics_enabled=true -var runtime_enabled=false`
8. **Cleanup (end of the course).** `scripts/cleanup.sh --list-only`, review, then
   `AWS_PROFILE=scholarchain scripts/cleanup.sh --yes-destroy-course`. The reports and logs buckets
   and the state bucket are kept. Deleting the evidence buckets is a separate, archive-gated run (see
   "Cleanup").

The scripts are committed without the executable bit (the infra-engineer cannot set it). Run them
with `bash scripts/plan.sh ...` or `chmod +x scripts/*.sh` once.

## Assumptions and open items

- Prices, the emulator's per-module support, and the EMR managed policy's content are from memory or
  assumed and need human confirmation (see above).
- The application's configuration contract (`modules/core`) names a single `dataBucket` plus
  prefixes, while this stack creates seven purpose buckets (spec: "buckets or prefixes"). The tasks
  get one environment variable per bucket (`SCHOLARCHAIN_BUCKET_{RAW,CURATED,GRAPH,RAG,ARTIFACTS,LOGS,REPORTS}`),
  plus `SCHOLARCHAIN_VECTOR_BUCKET`, `SCHOLARCHAIN_TABLE_PREFIX`, `SCHOLARCHAIN_AWS_REGION` and, when
  the runtime is enabled, `SCHOLARCHAIN_NEPTUNE_ENDPOINT`, `SCHOLARCHAIN_NEPTUNE_PORT` and
  `SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN` (Phase 7 names; `SCHOLARCHAIN_DATA_BUCKET` and
  `SCHOLARCHAIN_DYNAMODB_TABLE_*` are gone). The model IDs, the embedding dimension and the secret IDs
  the application requires are not set by Terraform yet (open item).
- DynamoDB table keys, queue names, service shapes and environment variable names are assumptions
  taken from the spec, held in variables so Phases 7 to 10 change values, not structure.
- `expiration_date` is `2026-12-31` in the tfvars files; adjust it to the real course end date.
