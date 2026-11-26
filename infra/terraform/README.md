# ScholarChain infrastructure (Terraform)

One environment, `course`, in us-east-1 (decision T2). This directory only *describes*
infrastructure. Only the human applies, with the admin profile, in a plain shell (never inside an
agent session). Phase 13 added the scripts that plan, deploy and check it; see "Scripts and the
human-approval mechanism" below.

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
scripts/                check, package, plan, deploy, rollback, smoke-test, run-bounded-pipeline,
                        run-experiment, archive-evidence, cleanup, emulator-check (all *.sh), lib/common.sh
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
| `analytics_enabled = true` | The EMR cluster (1 primary and 2 core, `m5.xlarge`, on demand, the only type: EMR rejects `m5.large`, decision K9; managed scaling's `maximum_capacity_units` of 4 is the total of core and task nodes, so it may add 2 beyond the 2 core nodes, and the cap is 1 primary plus 4 nodes; idle auto-termination after 30 minutes). Also the NAT gateway. |
| `runtime_enabled = true` | Neptune (one `db.t4g.medium` instance), the ECS cluster, the `api` service, the `worker-service` (desired 0, queue-scaled, see "Embedding workers") and the four task definitions (api, worker, worker-service, loader), Cloud Map, the API Gateway HTTP API and VPC link. Also the NAT gateway. |
| Either on | One NAT gateway and its Elastic IP: `nat_enabled = analytics_enabled || runtime_enabled`. |

The human turns a toggle on for a run window and off right after. Neptune is torn down after each
run: turning `runtime_enabled` off destroys the cluster, and it is created with
`skip_final_snapshot = true` and `deletion_protection = false` because `course` is ephemeral (the
cleanup-mode choice, decision T11). Graph data is rebuilt from the S3 outputs by the loader. Always
pass **both** toggles on the command line so one run never flips the other by accident.

## Cost table (decision T2)

The ceiling is $25 for everything, including usage paid by credits. **Only the Neptune
`db.t4g.medium` price below is confirmed**: the human confirmed it on 2026-11-22 from the AWS Price
List API (standard storage $0.093 per hour; I/O-Optimized would be $0.125, and this configuration sets
no `storage_type`, so it is standard). Every other unit price is still my estimate for us-east-1
on-demand and is not confirmed (I-6); the real cost is measured from Cost Explorer after each run.
Daily figures are 24 hours. A run window of N hours costs about N times the hourly figure.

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
| EMR: 3 `m5.xlarge` nodes (1 primary, 2 core; decision K9: the only type, because EMR rejects `m5.large`; J1 had chosen `m5.xlarge` for the primary; prices from memory, to be confirmed like the rest) | per node: EC2 $0.192 per hour plus EMR fee $0.048 per hour, so $0.24 per node and $0.72 per hour for the cluster. The managed-scaling cap (`maximum_capacity_units` 4) is the total of core and task nodes, so EMR can add only 2 beyond the 2 core nodes: 1 primary plus 4 is 5 nodes, $1.20 per hour ($28.80 per 24 hours) at the cap; EBS about $0.02 per hour per node on top | $0.00 | $17.28 if left running 24 hours; about $0.83 per hour all-in with the NAT ($0.72 + $0.05) and EBS (3 x $0.02) | $0.00 | $17.28 |
| EMR fixed size, used by experiment A and the 2-core run of experiment B (decision D3, `scripts/plan.sh --emr-core-nodes 2`): 1 primary + 2 core `m5.xlarge`, fixed size with no managed-scaling policy, no task nodes | Hourly rate about $0.83 (3 nodes x $0.24 = $0.72, EBS 3 x $0.02 = $0.06, NAT $0.05). Estimated cost per run, assuming a cluster life of about 1 hour: about $0.83 (approved, D3) | $0.00 | run-window mode, not a full day: about $0.83 per run hour | $0.00 | n/a |
| EMR fixed size for experiment B (decision D3, `scripts/plan.sh --emr-core-nodes 4`): 1 primary + 4 core `m5.xlarge`, fixed size with no managed-scaling policy, no task nodes | Hourly rate about $1.35 (5 nodes x $0.24 = $1.20, EBS 5 x $0.02 = $0.10, NAT $0.05). Estimated cost per run, assuming a cluster life of about 0.83 hour: about $1.12 (approved, D3) | $0.00 | run-window mode, not a full day: about $1.35 per run hour | $0.00 | n/a |
| Neptune `db.t4g.medium` (pick, price confirmed 2026-11-22) | $0.093 per hour, standard storage ($0.125 per hour if I/O-Optimized, not used); storage $0.10 per GB-month; I/O $0.20 per M. **Plus the T4g unlimited surcharge** when CPU stays above the baseline: $0.15 per vCPU-hour, up to $0.30 per hour for the 2 vCPUs, so up to $0.393 per hour under sustained load (experiment D) | $0.00 | $0.00 | $2.23 (up to $9.43 under sustained load for 24 hours) | $2.23 |
| Neptune `db.r6g.large` (bulk-load windows only, decision K31; 16 GiB; price verified: AWS Price List bulk file for Amazon Neptune, us-east-1, publicationDate 2026-09-11, SKU RVRXTXGRCHV39AZZ, recorded in `docs/agent-runs/phase-14/cost-log.md`) | $0.3287 per hour, standard storage ($0.443 per hour if I/O-Optimized, not used) | $0.00 | $0.00 | not a full-day class: plan back to `db.t4g.medium` after the load ($7.89 if left on 24 h) | n/a |
| Neptune serverless at 1 NCU minimum (not picked) | $0.1608 per NCU-hour | n/a | n/a | $3.86 | n/a |
| ECS Fargate: api 0.5 vCPU 1 GB, 1 task (the api service starts with 1 and may scale to 2); the worker and the loader are one-off tasks, billed only while a run lasts; the `worker-service` runs 0 tasks and at most 2 idle ones (about $0.012 per hour each) while a scaling test runs | vCPU $0.04048 per hour, GB $0.004445 per hour: $0.025 per hour for one api task, $0.037 per hour with a worker task running | $0.00 | $0.00 | $0.60 for the api (up to $1.20 at max 2); about $0.89 while a worker task also runs all day | $0.60 |
| API Gateway HTTP API and VPC link | $1.00 per M requests; no hourly VPC link charge | $0.00 | $0.00 | about $0.00 | about $0.00 |
| Cloud Map namespace (private hosted zone) and 1 registered instance | about $0.50 and about $1.00 per month | $0.00 | $0.00 | about $0.05 | about $0.05 |
| Interface VPC endpoints | none by default; $0.01 per AZ-hour each (about $0.48 per day per endpoint in 2 AZs) plus $0.01 per GB | $0.00 | $0.00 | $0.00 | $0.00 |
| **Total (typical)** | | **about $0.04** | **about $18.5** (EMR 24 hours, with the NAT; about $0.83 per run hour with EBS) | **about $4.1** (up to about $4.7 with 2 api tasks) | **about $21.4**; a 4-hour window of both is about $3.6, and about $4.8 if Neptune runs at the full surcharge |

Reading the table against the $25 ceiling (EMR figures follow decision K9, `m5.xlarge`): one 4-hour
window with both toggles on is about $3.6 (EMR $0.72, NAT $0.05, Neptune $0.093 and one api task
$0.025 per hour, about $0.89 per hour), so the budget allows a few windows, not many. Experiment D
(sustained load) can add the T4g surcharge, up to $0.30 per hour on top. Leaving EMR on for 24 hours
costs about $18.5. If it scaled to the 5-node cap the whole day it would cost $28.80 for EMR, $1.20
for the NAT and $2.40 for EBS (5 x $0.02 x 24), $32.40 in all, above the ceiling, which is why it self-terminates after 30 idle minutes and why the toggle goes off right after
the run. The NAT gateway is the largest always-possible hourly item once anything is on, and it is
created only while a toggle is on.

### Neptune: provisioned versus serverless (decision T11)

| Option | Hourly | Per day | Notes |
|---|---|---|---|
| Provisioned `db.t4g.medium`, 1 instance, no replica | $0.093 (confirmed 2026-11-22; plus up to $0.30 per hour of T4g surcharge above the CPU baseline) | $2.23 | Smallest class orderable for engine 1.4.8.1 in us-east-1 (checked with a read-only `describe-orderable-db-instance-options`). Burstable CPU. |
| Serverless, 1 NCU minimum | $0.1608 (not re-confirmed) | $3.86 | Scales to a 4 NCU cap, but the minimum alone costs more than the provisioned instance (about 1.7 times at $0.093). |

**Pick: provisioned `db.t4g.medium`.** It is the cheapest configuration the bounded runtime can
use. `capacity_mode = "serverless"` is implemented in the module and can be selected through the
`neptune_capacity_mode` variable if a load test needs it. `neptune_instance_class` (allowlist
`db.t4g.medium`, `db.r6g.large`; `scripts/plan.sh --neptune-instance-class`) selects the larger class
for a bulk-load window (decision K31). The engine is pinned to `1.4.8.1`, IAM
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
  The EMR rules follow the documented private-subnet tables, including the TCP 9443 egress from the
  primary and from the core and task group to the service-access group (decision K14), except that the
  default all-traffic egress and the S3 prefix-list row are replaced by TCP 443 egress to 0.0.0.0/0
  (S3 over HTTPS through the gateway endpoint).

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
synthesis and verification as modules; starts with 1 task, at most 2), the queue-scaled
`worker-service` (see "Embedding workers"), and two task definitions run on demand, never as
services: the `worker` (the embedding job, rag `EmbedMain`) and the `loader` (the store and Neptune
loader, storage `LoadMain`). The one application image holds every main class; a task definition
picks its class with `main_class`, and the human passes the arguments as a `run-task` command
override. The `api` runs `["--store","aws"]` with
`SCHOLARCHAIN_SERVICES_AUTH_MODE=gateway` and `SCHOLARCHAIN_SERVICES_HTTP_PORT` equal to `api_port`
(8080, which equals `services.http.port` in `modules/core`: one value feeds the container port, the
security groups, the VPC link and the application's port). Its container health check is
`GET /healthz` (busybox `wget`, local); readiness is `/readyz`. An API Gateway HTTP API ends an integration after 30 s (hard limit), so the api gets `SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS` = 25000 (`api_query_sync_timeout_ms`, must be below 30000) and answers 202 with a job reference instead of timing out (decision K6). Stdout is JSON lines, shipped by the
`awslogs` driver to the role's log group. There is no environment variable for the request read
timeout (`requestReadTimeoutMs` keeps its default; Phase 11 G7).

Two options are recorded and **not changed** (Phase 10 S2, S3): the three route groups stay in the one
`api` service (splitting is `ServiceMain --groups`, a configuration change, not a code change), and
there is no SQS query queue (the asynchronous path runs in-process and its state is durable in the
QuerySession table, so any task can answer `GET /v1/jobs/{jobId}`).

**Caller identity at the gateway.** The `$default` route is `AWS_IAM`. The `api` integration has a
parameter mapping `overwrite:header.x-scholarchain-caller` = `$context.identity.userArn`, so the
service always sees the authenticated identity and a client cannot choose its own caller (the
idempotency scope). With an assumed role, `userArn` includes the session name, so idempotency keys are
per session. **Unverified**: the `overwrite:header.` key syntax and the `$context.identity.userArn`
variable are from AWS's HTTP API parameter-mapping documentation as I recall it; the Terraform
documentation search was not available and the provider schema only confirms that the integration
accepts `request_parameters` (`terraform validate` passes). The first smoke run (`smoke-test.sh --aws`)
proves it: without the header the service answers 401 on `/v1/*`.

Ports and tuning come from root variables, so later phases change values, not structure. `api_port`
(default 8080) feeds the api service's container port (when its entry sets none), the api security
group and the VPC link rule; a services entry with a different ingress port is refused at plan time.
`neptune_port` (default 8182) feeds the Neptune cluster and the security group rules. Scaling targets
and cooldowns (`cpu_scaling_target_percent`, `queue_scaling_target_messages`, the four
`*_cooldown_seconds`) and alarm thresholds, periods and evaluation periods (`cpu_alarm_*`,
`dlq_alarm_*`) are root variables whose defaults are the values the stack was designed with.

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
secrets), `api` (the runtime reader; it writes only the QuerySession and EvidenceBundle tables),
`worker` (the embedding job; the idle `worker-service` runs under the same role), `loader` (writes the stores),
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

Phase 13 changes, all least privilege and scoped to the named tables and prefixes:

- **api tables.** Read (`GetItem`, `BatchGetItem`, `Query`, with indexes) only on `QuerySession` and
  `EvidenceBundle` (`api_readable_tables`); `PutItem` on both (`api_put_tables`); `UpdateItem` on
  `QuerySession` only (`api_update_tables`, the code makes it conditional on `expires_at`). No delete,
  and no access to the batch-load tables. The `loader_writable_tables` variable has a `validation` that
  refuses `EvidenceBundle` and `QuerySession`.
- **No task role reads a secret.** The application reads `ANTHROPIC_API_KEY` and `VOYAGE_API_KEY` from
  its environment and never calls Secrets Manager (`grep` of `modules/*/src/main` finds no SDK call).
  So the task-definition `secrets` injection is the path in use, and the `GetSecretValue` statements on
  the `api` and `worker` task roles were removed. Only `ecs-execution` may read the two secrets, to
  inject them at task start.
- **Embedding job (worker task role), Phase 8 S2.** `s3:PutObject` under `semantic-context/` in the rag
  bucket; `s3:PutObject` under `graph/run=*/embedding/` in the graph bucket (chunk manifests and CSV
  files; `GetObject` there too, for the create-only comparison); `s3:GetObject` under
  `graph/run=*/export/` (its input units) with `s3:ListBucket` limited to those two prefixes;
  `GetObject` and `PutObject` under `reports/` in the reports bucket (reject lists). No delete. IAM does
  not stop an overwrite under a prefix a role may write; the code writes create-only (`If-None-Match`).
  The role already had the S3 Vectors write and the `RunLedger` and `ArtifactRegistry` tables.
- **Left as before, unused by the code (review item):** `sqs:SendMessage` on the api role and
  `cloudwatch:PutMetricData` (namespace-conditioned) on the api and worker roles.
- **Model access.** `llm.provider` is `anthropic` (Bedrock quotas are 0 on this account), so the model
  call is outbound HTTPS to Anthropic and Voyage through the NAT (the api, worker and loader security
  groups allow egress 443). No Bedrock permission is granted.

Secrets: `scholarchain/anthropic-api-key` and `scholarchain/voyage-api-key` are created empty. The
human puts values; tasks receive them as environment variables through the task definition `secrets`
field (by ARN).

## Container settings (Phase 7 G13)

The task environment (`locals.common_environment` in `envs/course/main.tf`) names the buckets, the
vector bucket, the table prefix, the queue URLs, the Neptune endpoint, port and load role (runtime on),
and, new in Phase 13: `SCHOLARCHAIN_EMBEDDING_DIMENSION` (always `vector_dimension`, so the application's
preflight cannot disagree with the S3 Vectors indexes), `SCHOLARCHAIN_ANTHROPIC_SECRET_ID` and
`SCHOLARCHAIN_VOYAGE_SECRET_ID` (the secret ARNs; the application requires them as configuration but
reads the key values from the injected environment variables). The synthesis and embedding model IDs
have defaults in `modules/core` (`claude-haiku-5-5`, `voyage-4-lite`), so Terraform sets them only
when a root variable is given: `synthesis_model_id` (`SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID`) and
`embedding_model_id` (`SCHOLARCHAIN_EMBEDDING_MODEL_ID`), both `null` by default.

## Scripts and the human-approval mechanism (decisions U1 to U11)

The scripts under `scripts/` are the authoritative interface; no GitHub Actions workflow exists (U11).
Run them with `bash scripts/NAME.sh` (they are committed without the executable bit). Every script
prints `STEP`, one record marker, and `RESULT: PASS|FAIL|REFUSED`, has a `--help`, uses `set -euo
pipefail`, never prompts, wraps every AWS call in a timeout, retries only reads, and never prints a
key, a secret value, the budget email or the account number (records say `matches the bootstrap state
bucket: yes|no`). The terminal copy of Terraform output (the plan text of `plan.sh` and `cleanup.sh`,
the apply output and the outputs block of `deploy.sh` and `cleanup.sh`) goes through a masking filter
that shows a 12-digit account number as `<account-id>` and an ECR registry host as `<registry>`; the raw
text is kept only in the 0600 files (`NAME.txt`, `apply-NAME.log`, the cleanup out-dir). Every
Terraform call that reaches AWS runs under `timeout`, bounded by `SCHOLARCHAIN_TF_TIMEOUT_SECONDS`
(default 7200: an apply that creates Neptune and EMR can take a long time).

| Script | Who runs it | Writes to AWS? | Record |
|---|---|---|---|
| `check.sh` | anyone (agent or human) | no | `check-record.json` |
| `package.sh` | anyone | no (local build and local image tag; never pushes) | `package-record.json` |
| `plan.sh` | the human (needs `TF_VAR_budget_email`), `scholarchain-ro` | no | `NAME.record`, `NAME.txt`, `NAME.tfplan` |
| `deploy.sh` | **the human only**, `AWS_PROFILE=scholarchain` | yes | `deploy-record.json` |
| `rollback.sh` | **the human only**, `AWS_PROFILE=scholarchain` | yes (ECS service update only) | `rollback-record.json` |
| `smoke-test.sh --local` | anyone | no | `smoke-record.json` |
| `smoke-test.sh --aws` | the human (spends model credits) | no (it calls the API) | `smoke-record.json` |
| `run-bounded-pipeline.sh` | **the human only** | yes (jar and wrapper upload, state machine execution) | `pipeline-record.json`, `upload-record.json` (`--upload-only`) |
| `run-experiment.sh` | **the human only** (`--check-only` anyone) | yes | `run-record.json` in the run folder |
| `archive-evidence.sh` | **the human only** (it writes `docs/agent-runs`) | reads; `--s3-copy` writes | `archive-record.json` |
| `cleanup.sh` | **the human only** (`--list-only` may use `scholarchain-ro`) | yes | inventories |

Every AWS-writing script refuses when `CLAUDECODE` is set (an agent session) and with the
`scholarchain-ro` profile, and requires `AWS_PROFILE=scholarchain`. Exit codes: 0 PASS, 1 FAIL, 2
REFUSED (a FAIL subtype: a precondition refused the run before anything changed), 3 bad usage; codes
from 4 up are per script and documented in each header.

**The approval mechanism (U4).** `plan.sh` prints the full plan and its sha256. The human reads it
(counts, replacements, IAM changes, high-cost resources, stateful replacements) and types the sha256
as `--approved-sha256` to `deploy.sh`. **A plan that is meant to be deployed is made with
`plan.sh --require-clean`.** `plan.sh` without it is for review only: it records `tree_infra_scripts`
and `tree_all`, and `deploy.sh` refuses any plan record whose value is not `clean`, in every mode
(`--no-push` too), even when the tree is clean at deploy time (the plan was built from code no commit
holds). `deploy.sh` refuses unless: the tree is clean; the plan record says the plan was made on a
clean tree; the plan
record's commit is HEAD (and its image tag is HEAD's first 12 characters); the approved sha256 equals
the plan file's actual sha256 and the record's; the plan file is not newer than its record and the
record is not older than 12 hours; the package record is clean, for this tag, and the local image is
the packaged one; the caller's account matches the bootstrap state bucket. Then, in order: push the
image, re-hash the plan file and refuse on a mismatch, `terraform apply` of that saved plan file (never a fresh apply), wait for the services to be
stable, write `deploy-record.json` (image digests, task definition revisions before and after), and run
`smoke-test.sh --aws`. Nothing else in `deploy.sh` writes to AWS.

**Deploy path (a): Terraform registers the revision.** `aws_ecs_task_definition` has no
`ignore_changes`; its image is `<ecr repository>:<image_tag>`, `image_tag` is a root variable, and
`plan.sh` always passes `-var image_tag=<first 12 characters of HEAD>`. So the signed plan names the
tag (the `image_tag` output), and a change to the image or to the task environment is a new task
definition revision in the plan (shown as "must be replaced": that is expected for a task definition and
is not a stateful resource). **What the plan text does not show:** `container_definitions` of a task
definition reads `(known after apply)` in the plan text, because the environment holds values that
exist only after the apply (the Neptune endpoint, for example). So the signed plan does not name the
task environment in readable form. Integrity holds anyway: `deploy.sh` applies only the saved plan
file whose sha256 the human typed, and the file is built from the committed Terraform. To see the
environment, read the committed `modules/runtime_compute`; to check it after the apply, read the
task definition revision in `deploy-record.json` and `aws ecs describe-task-definition`. (No
plan-visible hash output was added: it would be unknown at plan time too.) The service follows the new revision, with the deployment circuit breaker and rollback
turned on. Only `desired_count` is ignored (autoscaling owns it; the api starts at 1). Replaced
revisions stay ACTIVE (`skip_destroy`), so `rollback.sh` can point back at one. **How a change to the
task environment reaches a running service:** edit Terraform, commit, run `plan.sh --runtime on`, read
the plan (a task definition replaced and the service updated in place), sign it, `deploy.sh`. There is
no other path. (Rejected: `deploy.sh` registering revisions itself, because an unsigned write would
then sit outside the plan.)

**Two-step deploy (the ECR repositories must exist before an image can be pushed).** The first apply
of a stack creates the repositories, so a runtime-on plan cannot push first. Step one: `plan.sh
--runtime off`, then `deploy.sh --plan-record ... --approved-sha256 ... --no-push` (applies that signed
plan only; refused for a runtime-on plan). Step two: package, `plan.sh --runtime on` (a second signed
plan), then `deploy.sh` (push, apply, wait, smoke). Both applies are of signed plans; there is never an
unsigned apply. A deploy before any data is loaded passes `--smoke-health-only` (health, readiness and
the error path; no model call), and the full `smoke-test.sh --aws` runs after the load (decision J8).

**The rollback (`rollback.sh`).** It points each ECS service at the revision the deploy record shows as
`before` (or `after`), checks it is ACTIVE, waits for stability, verifies, and records. It never runs
Terraform, never changes the count and never deletes anything. Terraform then shows the task definition
as drift: plan again at the earlier commit and apply that signed plan.

**The pipeline and the load (decision A.10, H2).** `run-bounded-pipeline.sh` starts the Step Functions
pipeline (twelve EMR steps, one for each job; see "The EMR pipeline") with the stage arguments of a
committed profile under `scripts/emr/stage-args/` and a `--slice`, polls with a bound, and records the
commit, the dataset snapshot, the slice, the configuration hash, the output prefixes and the final
state. It does **not** start the loader. The load is the `loader` ECS task (`LoadMain`), which needs
Neptune and the ECS cluster (`runtime_enabled`), a different toggle from the EMR cluster, and its cost:
the script prints the next human step instead, and "Phase 14 AP7 command sequence" has the exact
commands (a `run-task` with `["plan", ...]` then `["load", ...]`). The state machine therefore has no
load stage. The `RunLedger` and `EvidenceBundle` rows that grading needs are exported by
`archive-evidence.sh --export-dynamodb` (decision I-15 note 5), before `cleanup.sh`.

**The AWS smoke test identity.** `smoke-test.sh --aws` signs with the credentials of the active
`AWS_PROFILE` (read through `aws configure export-credentials` and handed to curl on standard input
only). The human's admin profile `scholarchain` signs it, and an administrator is assumed to hold
`execute-api:Invoke` already (not checked: reading the profile's policies is outside what I may do).
No IAM change is made for it. `scholarchain-ro` is not known to hold
`execute-api:Invoke` on this API (the grant, if wanted, is `execute-api:Invoke` on
`arn:aws:execute-api:<region>:<account>:<api id>/*`, which needs a Terraform change reviewed at the
gate).

## The EMR pipeline (decision H2)

One Step Functions state machine (`modules/workflow`) submits one EMR step for each job, in this order
(the order of `modules/hadoop/scripts/run-tier-main-chain.sh`, then entity resolution, then Spark, then
exports, decision K27). Each
step runs through `command-runner.jar`, has the per-step timeout (`step_timeout_seconds`, 3600 seconds;
a stage may set `timeout_seconds`, and the `spark` stage sets 9000 seconds, decisions K22 and K24, and the `exports` stage sets 1800 seconds, decision K27; the per-stage limits are 3600 for each of the ten Hadoop and entity-resolution stages, 9000 for `spark` and 1800 for `exports`, which sum to 46800 seconds; run 7 measured about 15 minutes for Hadoop and entity resolution and 20 m 10 s for `spark`, and run 8 is expected to take about 45 minutes, with `exports` not yet measured; run 8 uses `--timeout-seconds 12600`, above the default of 7200 of `run-bounded-pipeline.sh`, which covers the expected run with a wide margin and covers the `spark` and `exports` limits plus run 7's measured Hadoop and entity-resolution time, but not the sum of all stage limits; with `--stop-on-timeout`, an execution still running at 12600 seconds is stopped, `exports` may then not run, and recovery is a new `--run-label`) and the same failure path (`ActionOnFailure` `CANCEL_AND_WAIT`, and a
`Catch` that ends the execution in `PipelineFailed`). The stage list is the `stages` variable; the root
output `pipeline_stages` hands it to `run-bounded-pipeline.sh`, which refuses when a stage has no
argument file or a file has no stage. `check.sh` gate 4 checks the same against the variable's default.

The `exports` stage (`ExportsMain`, decision K27) runs after `spark`. It takes the same `--out`, `--j09`
and `--er` values as the `spark` stage and finds the one Spark graph run whose `run-manifest.json` records
those inputs (it refuses on none or several). It writes the schema-2 `load-manifest.json` at the graph
run root (`graph/run=<RUN_ID>/load-manifest.json`, not under `export/`), the backup
`load-manifest.phase6.json` beside it, and the files under `export/`. It needs no IAM change: the EMR
instance role already writes `graph/*`. ExportJob refuses to run when `load-manifest.phase6.json` exists,
and a failed exports stage leaves a partial `export/` on that graph run. There is no retry on the same
graph run: recovery is a new `--run-label`, which gives new Hadoop, entity-resolution and graph outputs
(the partial `export/` stays as an orphan). After a successful run, check
`graph/run=<RUN_ID>/export/export-report.json` before loading: read `notExported` and `export.mentions.*`.

| # | Step name | Runs | Main arguments (full text: `scripts/emr/stage-args/<profile>/<step>.json`) |
|---|---|---|---|
| 1 | `j01-dblp-extract` | `hadoop-job.sh`, class `DblpExtractJob` | `--input` the DBLP tier file of the slice, `--input-snapshots` the DBLP label |
| 2 | `j02-source-normalize` | `hadoop-job.sh`, `SourceNormalizeJob` (profile `enriched`); a recorded no-op in `dblp-only` | `--openalex`, `--crossref`, `--orcid` and their three labels |
| 3 | `j03-exact-identifier-index` | `hadoop-job.sh`, `ExactIdentifierIndexJob` | `--works`, `--mentions`, `--researchers`, `--non-person-homepages`, `--work-links` (J01, and J02 when it ran) |
| 4 | `j04-exact-identifier-join` | `hadoop-job.sh`, `ExactIdentifierJoinJob` | `--index` the J03 `identifier-index` |
| 5 | `j07-publication-team` | `hadoop-job.sh`, `PublicationTeamJob` | `--works`, `--mentions` |
| 6 | `j08-coauthor-pair-expansion` | `hadoop-job.sh`, `CoauthorPairExpansionJob` | `--teams` the J07 `publication-teams` |
| 7 | `j05-blocking-key` | `hadoop-job.sh`, `BlockingKeyJob` | `--mention-inputs`, `--work-inputs` (J07), `--venues`, `--j04-output` |
| 8 | `j06-candidate-join` | `hadoop-job.sh`, `CandidateJoinJob` | `--j05-output` |
| 9 | `j09-graph-candidate-export` | `hadoop-job.sh`, `GraphCandidateExportJob` | `--j01`, `--j02` (enriched only), `--j04`, `--j06`, `--j07`, `--j08` |
| 10 | `entity-resolution` | `er-resolve.sh` | `--source-prefix`, `--jobs` (the J01, J02, J04, J05, J06, J07 run directories), `--out-s3` |
| 11 | `spark` | `spark-submit --deploy-mode cluster --class org.scholarchain.spark.Main` | `--j09`, `--er`, `--out`, `--commit-sha`, `--shuffle-partitions 64` (profile `dblp-only` only, decision K22), and the `SCHOLARCHAIN_*` driver environment |
| 12 | `exports` | `spark-submit --deploy-mode cluster --class org.scholarchain.spark.ExportsMain` (decision K27) | `--out`, `--j09`, `--er` (the same strings as `spark`; it finds its run by matching the run manifest's inputs), `--shuffle-partitions 64` (profile `dblp-only` only), timeout 1800 s |

Every Hadoop step also passes `--snapshot` (the DBLP snapshot label), `--run-id sc-run:v1:<64 hex>` and
`--output-base s3://<curated bucket>/<hadoop prefix>`, as the local drivers do, so a job's output is
`<base>/<job>/snapshot=<snapshot>/run=sc-run-v1-<64 hex>/`. No option is invented: each is in the
module README or in the local chain script that the argument file mirrors. Not passed, so the
configured defaults hold: `--reducers`, `--max-team-size`, `--max-block-size`, and, in profile `enriched`,
the Spark `--shuffle-partitions`. Profile `dblp-only` passes `--shuffle-partitions 64` to the `spark` and `exports` stages
(decisions K22 and K27).

**Profiles and the slice.** The snapshot is a parameter, never a path in a file: `--slice` names the
DBLP tier file (`s3://<raw>/<raw prefix>/dblp/<dblp label>/subsets/<slice>/dblp-<slice>.xml.bz2`, the
layout of `datasets/dataset-manifest.yaml`). Profile `dblp-only` runs any slice with no enrichment (Phase
14 AP7 starts here). Profile `enriched` adds the three tier-main enrichment files and is allowed for the
slice `tier-main` only, because those files hold the DOIs of tier-main. The script checks that every raw
input exists before it starts the execution, and that every snapshot label in the arguments is in the
dataset manifest verbatim.

**How the wrappers reach the node.** `run-bounded-pipeline.sh` uploads the three jars and the two wrappers
(`scripts/emr/hadoop-job.sh`, `scripts/emr/er-resolve.sh`) to the artifacts bucket under
`jars/<tag>/` and `wrappers/<tag>/` (tag = the first 12 characters of the commit; the tree must be clean).
A wrapper step is `bash -c <text of scripts/emr/fetch-and-run.sh> emr-stage <wrapper uri> <wrapper sha256>
<wrapper arguments>`: the node copies the wrapper (a read, retried three times, each under a timeout),
checks its sha256 against the file at the commit, and runs it. `hadoop-job.sh` copies the Hadoop jar
(`hadoop jar` reads local jars only), checks its sha256 against the package record, and runs
`hadoop jar <jar> org.scholarchain.hadoop.<Job> <arguments>`; the job reads and writes `s3://` itself.

**Entity resolution reads only local paths (decision A8: no code change).** `er-resolve.sh` copies the
run directory of each listed job from S3 into a chain directory in `/mnt` (or the temporary directory) in
the layout `--chain-root` expects, checks the object count and byte total of every copy, runs
`java -cp <er jar> org.scholarchain.entityresolution.cli.Main resolve --chain-root <dir> --out <dir>` (no
`--run-id`, no `--adjudications`, no model call; java is `/usr/lib/jvm/jre-17/bin/java`, else
`$JAVA_HOME/bin/java`, else `java` on PATH, because the bare `java` on the EMR 7.14.0 primary node is
Java 8, and the wrapper stops before any download when the major version is below 17, decision K17),
refuses a destination prefix that already holds objects, copies the output back to `s3://<curated>/<resolved prefix>/er-resolve/snapshot=<s>/run=<seg>/`
and checks the count and bytes there. Spark's `--er` is that prefix. The ER assembly jar
(`entityResolution/assembly`, built by `sbt packageJobs`, about 78 MiB) is uploaded beside the other two.

**Timeouts and retries.** Every AWS call in the scripts and wrappers runs under `timeout` with the CLI's
read and connect timeouts. Only reads are retried (three tries). The wrapper's own limit is 3300 seconds
(below the 3600 second step timeout), so a runaway job is killed on the node. The copy of the ER output
back to S3 is one attempt: a failed copy leaves a partial prefix that a rerun refuses until the human
deletes it.

**The Spark stage.** `ConfigLoader` requires the full `SCHOLARCHAIN_*` set although this stage uses
none of the Neptune and secret values (`modules/spark/README.md`, "Local run"). The argument file passes
region, the seven bucket names, the vector bucket, the table prefix and the checkpoint directory
(`hdfs:///user/hadoop/scholarchain-checkpoints`) as `spark.yarn.appMasterEnv.*` for the driver, and
passes the literal `not-used-by-the-spark-stage` (the endpoint ends in `.invalid`) for the Neptune
endpoint, the Neptune load role and the two secret IDs, so no account number or secret reference is in
an EMR step. This relies on `ConfigLoader.validate` checking only that these values are non-empty
(read from `Configuration.scala`, not run).

**IAM: no change.** The EMR instance role already reads the artifacts, raw and curated buckets,
lists every project bucket and writes the curated, graph and reports buckets, which is all the
wrappers need (`modules/iam`, `emr_ec2`). The state machine's role is unchanged.

## Embedding workers (decision H1)

The embedding job is the `worker` task definition (rag `EmbedMain`), run once as a one-off task: this is
how real embedding runs, with its own secret (`VOYAGE_API_KEY`) and the token cap and ledger of
`EmbedMain`. `--max-units N` is required: it bounds the units sent to Voyage in one run (the L4 total
is 10,000), and a run without it exits 2 before any client is created (see `modules/rag/README.md`):

```text
aws ecs run-task --cluster <cluster> --launch-type FARGATE --task-definition <name prefix>-worker \
  --network-configuration "awsvpcConfiguration={subnets=[<app subnets>],securityGroups=[<worker group>],assignPublicIp=DISABLED}" \
  --overrides '{"containerOverrides":[{"name":"worker","command":["run","--units","s3://<units file>","--max-units","<N>"]}]}'
```

The queue-scaled service is a separate entry, `worker-service`, as Phase 12 accepted it: desired 0,
`min_count` 0, `max_count` 2 (the cost cap), target tracking on the `embedding-work` queue's
`ApproximateNumberOfMessagesVisible` with the existing variables `queue_scaling_target_messages` (10),
`queue_scale_out_cooldown_seconds` (60) and `queue_scale_in_cooldown_seconds` (300). It is created only
when `runtime_enabled` is on, with no task running.

**What a scaled-out task does (choice (ii): it never calls Voyage).** A `worker-service` task runs
`sh -c "echo ...; sleep 1800"` from the same image and the same worker task role. It has no
`VOYAGE_API_KEY` (no secret is injected into this task definition), it does not start the application
jar, and a variable validation refuses a queue-scaled service that sets a secret or runs
`main_class`. So it cannot embed a vector or make a Voyage call, whatever the queue holds; the bound on
vectors is the one of the real embedding run (the token cap, the units file and the run ledger of the
one-off task), and a scaled-out task adds none.

**What happens when the task exits.** A service keeps its desired count, so ECS starts a replacement
each time a task exits. The hold makes that a restart every 30 minutes at most for each task, not a
tight loop; there are never more than 2 tasks (`max_count`), each billed Fargate time of about $0.012
per hour (0.25 vCPU and 0.5 GB at the unit prices of the cost table, an estimate) while it runs.
Scale-in to 0 comes from the policy once the queue falls below the target (after the 300 second
cooldown). An idle SQS queue stops reporting its metrics after a while, and target tracking does not
scale in on missing data, so run the test while the queue is active, and if a task is still running when
you are done, set the count to 0 yourself (`aws ecs update-service --desired-count 0`, an AWS write for
the human; Terraform ignores `desired_count`).

**Known gap.** No module consumes the queue (a search of `modules/*/src/main` for `ReceiveMessage` or an
SQS client finds nothing). So Phase 15 experiment C is a scaling-policy test only: seed the queue,
watch the service scale out toward 2, purge the queue, watch it scale in. Queue depth and task count are
measured; **drain time is not measured**, because nothing drains the queue.

## Phase 14 AP7 command sequence

AP7 runs the pipeline on a small slice of real DBLP (profile `dblp-only`, slice `tier-small`, the
smallest tier of the manifest: change `SLICE` if AP7 names another) and then loads the result. Run
everything in a plain shell, from the repository root, on a clean committed tree. It assumes the
toggles-off stack, the ECR repositories and the two secret values exist (see "Human steps" 1 to 6).
Names only: `SCHOLARCHAIN_STATE_BUCKET` and `TF_VAR_budget_email` must be exported (neither is printed).
Every plan is made with `--require-clean` on a committed tree (`deploy.sh` refuses a plan made on a dirty
tree). Every EMR node is an `m5.xlarge` (decision K9: EMR rejects `m5.large`; J1 had chosen it for the
primary, slice size kept; see the cost table). Smoke tests (decision J8, which amends J3): step 6 deploys with
`--smoke-health-only`, because no data exists before the loader runs in step 7; step 8, the full
`smoke-test.sh --aws` after the load, is the Phase 14 smoke gate.

```text
# 0. parameters
export SLICE=tier-small
export RUN_LABEL=ap7-${SLICE}-1          # a rerun needs a new label

# 1. package (jars, including the entity-resolution assembly, and the image; no AWS call)
bash scripts/package.sh

# 2. EMR on: a signed analytics-on, runtime-off plan, then apply exactly that plan
AWS_PROFILE=scholarchain-ro bash scripts/plan.sh --analytics on --runtime off --name ap7-analytics-on --require-clean \
  --emr-primary-type m5.xlarge
#    Experiment B (decision D3): add --emr-core-nodes 2 or --emr-core-nodes 4 for a FIXED cluster (that many core
#    nodes at creation, no managed-scaling policy (EMR rejects min = max), so no task node is ever added; use a different
#    --name per size). Experiment A (10k) uses --emr-core-nodes 2. Without the option the plan keeps the
#    Phase 14 behaviour: 2 core nodes, managed scaling 2..4. The record states emr_core_nodes=2|4|default.
#    Switching between 2 and 4 on a live cluster resizes the core group in place; to run both sizes
#    cleanly, plan analytics off between them. Any other value is refused (exit 3) before any AWS call.
#    read the plan (the account number is masked on screen; the raw text is /tmp/scholarchain-plans/ap7-analytics-on.txt), then:
AWS_PROFILE=scholarchain bash scripts/deploy.sh --plan-record /tmp/scholarchain-plans/ap7-analytics-on.record \
  --approved-sha256 <sha256 that plan.sh printed> --no-push

# 3. put the slice's DBLP file in the raw bucket (once; the file is cut by datasets/scripts/make_dblp_subsets.py)
RAW="$(terraform -chdir=infra/terraform/envs/course output -json bucket_names | jq -r .raw)"
AWS_PROFILE=scholarchain aws s3 cp \
  "datasets/raw/dblp/2026-11-01/subsets/${SLICE}/dblp-${SLICE}.xml.bz2" \
  "s3://${RAW}/raw/dblp/dblp.xml.2026-11-01/subsets/${SLICE}/dblp-${SLICE}.xml.bz2"

# 4. upload the three jars and the two wrappers to the artifacts bucket
AWS_PROFILE=scholarchain bash scripts/run-bounded-pipeline.sh --upload-only

# 5. start the pipeline on the slice (twelve EMR steps, the last one is exports; the stage limits sum to 46800 s,
#    but the expected run is about 45 min, so wait at most 12600 s; --stop-on-timeout stops a run still going then)
AWS_PROFILE=scholarchain bash scripts/run-bounded-pipeline.sh --profile dblp-only --slice "${SLICE}" --run-label "${RUN_LABEL}" \
  --timeout-seconds 12600 --stop-on-timeout
#    the record is /tmp/scholarchain-records/pipeline-record.json; runIdsFound holds the one Spark graph run
#    that this execution wrote (graphPrefixes lists every graph run in the bucket, for reference);
#    runIdsWithoutPhase6Manifest must be empty (a listed run was not exported: do not load it)
#    after the run, read s3://<graph bucket>/graph/run=<RUN_ID>/export/export-report.json and check
#    notExported and export.mentions.* before the loader

# 6. runtime on: Neptune, the ECS cluster and the API (a second signed plan, then push and apply).
#    --smoke-health-only: no data is loaded yet (decision J8); step 8 is the full smoke gate.
#    Planning with analytics off removes the EMR cluster; the primary type is irrelevant then.
#    Bulk-load window (decision K31): add --neptune-instance-class db.r6g.large (16 GiB; the default
#    db.t4g.medium ran out of memory in the bulk load). The signed record states the class. Afterwards
#    plan again without the option (back to db.t4g.medium) or with --runtime off. A class change on a
#    live cluster is an in-place modify of the writer with a reboot (apply_immediately), not a replace.
AWS_PROFILE=scholarchain-ro bash scripts/plan.sh --analytics off --runtime on --neptune-instance-class db.r6g.large --name ap7-runtime-on --require-clean
AWS_PROFILE=scholarchain bash scripts/deploy.sh --plan-record /tmp/scholarchain-plans/ap7-runtime-on.record \
  --approved-sha256 <sha256 that plan.sh printed> --smoke-health-only

# 7. the loader step: plan, then load, as one-off Fargate tasks of the loader task definition
cd infra/terraform/envs/course
CLUSTER="$(terraform output -raw ecs_cluster_name)"
FAMILY="$(terraform output -raw name_prefix)-loader"
SUBNETS="$(terraform output -json app_subnet_ids | jq -r 'join(",")')"
SG="$(terraform output -json security_group_ids | jq -r .loader)"
GRAPH="$(terraform output -json bucket_names | jq -r .graph)"
cd ../../../..
GRAPH_RUN="<the single entry of runIdsFound in pipeline-record.json>"   # looks like sc-run-v1-<64 hex>; if it holds none or several, stop and read the Spark step output
MANIFEST="s3://${GRAPH}/graph/run=${GRAPH_RUN}/load-manifest.json"
OV_PLAN="$(jq -nc --arg m "${MANIFEST}" '{containerOverrides:[{name:"loader",command:["plan","--manifest",$m]}]}')"
OV_LOAD="$(jq -nc --arg m "${MANIFEST}" '{containerOverrides:[{name:"loader",command:["load","--manifest",$m,"--stores","s3,dynamodb,neptune"]}]}')"
for OV in "${OV_PLAN}" "${OV_LOAD}"; do
  TASK="$(AWS_PROFILE=scholarchain aws ecs run-task --cluster "${CLUSTER}" --launch-type FARGATE --task-definition "${FAMILY}" \
    --network-configuration "awsvpcConfiguration={subnets=[${SUBNETS}],securityGroups=[${SG}],assignPublicIp=DISABLED}" \
    --overrides "${OV}" --query 'tasks[0].taskArn' --output text)"
  AWS_PROFILE=scholarchain timeout 3600 aws ecs wait tasks-stopped --cluster "${CLUSTER}" --tasks "${TASK}"
  CODE="$(AWS_PROFILE=scholarchain aws ecs describe-tasks --cluster "${CLUSTER}" --tasks "${TASK}" --query 'tasks[0].containers[0].exitCode' --output text)"
  echo "loader exit code ${CODE}"; [ "${CODE}" = "0" ] || break      # stop after a failed plan
done

# 8. the Phase 14 smoke gate: the full smoke test with the data loaded (one model call; decision J8)
AWS_PROFILE=scholarchain bash scripts/smoke-test.sh --aws "$(terraform -chdir=infra/terraform/envs/course output -raw api_endpoint)"
```

Expect and check: step 5 fails fast with a REFUSED result if the raw file is missing, the profile does not
allow the slice, or the cluster is not up. The entity-resolution step needs a large heap (see "Known
limits"): AP7 already uses the `m5.xlarge` primary node (decisions J1 and K9). If it still ends with an
out-of-memory exit, the slice is too big: the choice is then a smaller slice (dataset-engineer). After
step 8, plan and deploy the toggles-off plan (Human steps 7).

## Cleanup (decision I-8, item 1)

`scripts/cleanup.sh` is human-only (admin profile, plain shell; it refuses inside an agent session).
It prints what it will delete and what it keeps before it changes anything.

| Command | Effect |
|---|---|
| `--list-only` | Inventory, the DELETE and KEEP listing, the change plan and the destroy plan. Changes nothing. |
| `--yes-destroy-course` | Deletes every hourly and costly resource and the regenerable buckets (raw, curated, graph, rag, artifacts). **Keeps the `reports` and `logs` buckets, and the state bucket.** The kept buckets still expire objects by their lifecycle rules: logs after 30 days, noncurrent reports versions after 30 days. Run `scripts/archive-evidence.sh` first (it also exports the `RunLedger` and `EvidenceBundle` rows). |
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
refuses it if it would touch the evidence module. The Neptune writer's current instance class is read
from the state (read-only `terraform state show`; `db.t4g.medium` or `db.r6g.large`, else the script
refuses) and passed as `neptune_instance_class`, so a writer left at `db.r6g.large` after a K31 load
window is not resized back before the destroy. The EMR core count and the managed-scaling limits are
carried the same way (decision D3): 2 core with 2..4 passes nothing, N core (2 or 4) with no policy in
the state passes `emr_core_nodes`, anything else refuses. The policy is found in the state as `this[0]`
(written since the policy got a `count`) or as `this` (older state); both count. The classification is
`sc_emr_classify` in `scripts/lib/emr-precheck.sh`, tested against a stubbed `terraform` by
`scripts/tests/test-cleanup-emr-precheck.sh`. This serves a live cluster only. If the cluster has already
auto-terminated while `module.emr` is still in the state, the refreshed change plan shows it "will be
created" and cleanup refuses at the change plan; first plan and deploy analytics off, then clean up.
Both `plan.sh` and `cleanup.sh` refuse when `TF_VAR_emr_core_nodes` is set in the environment.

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
- **Prices are mostly estimates (decision I-6).** Only the Neptune `db.t4g.medium` figure is confirmed
  (2026-11-22, AWS Price List API). The rest of the cost table is still my estimate. The real cost is
  measured from Cost Explorer and the budget after each run, before and after credits.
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
- **Task roles hold no secret read (decision I-9, item 12, closed in Phase 13).** The application reads
  its keys from injected environment variables, so only the execution role may read the two secrets.
- `scripts/plan.sh` sets `umask 077`, makes its out-dir owner-only, chmods existing output files of the
  same name to 600, and refuses an out-dir owned by another user. `scripts/emulator-check.sh --apply`
  refuses inside an agent session.
- **Unverified until the first apply (Phase 14):** the API Gateway parameter mapping (see "Ingress"),
  the container health check (`wget` in the Alpine image), `ecs:RunTask` of the `loader` and `worker`
  task definitions with a `main_class` entry point, and the Neptune templates on live Neptune.
- **The EMR pipeline is written but has never run (decision H2).** The step arguments, the two
  wrappers and the entity-resolution assembly exist (see "The EMR pipeline"), and nothing has run them
  on a cluster. Unverified until the first run (Phase 14 AP7): `hadoop jar` of the assembly jar on the
  node (class-path clashes with EMR's own jars are possible), the `spark.yarn.appMasterEnv.*`
  environment reaching the Spark driver, the placeholder values for the Neptune and secret settings
  that `ConfigLoader` requires but the Spark stage does not use, `aws` and `java` on the primary node's
  path for the `hadoop` user, and the `/mnt` work directory.
- **Entity resolution runs on the primary node and needs a large heap.** `resolve` holds the mention
  and work tables in memory: the entity-resolution README gives `-Xmx8g` for tier-main and `-Xmx7g`
  was enough for tier-small. The primary node also runs the Hadoop
  daemons, and the wrapper refuses a heap above 85 percent of the node's memory (default 70 percent;
  on an `m5.large` (8 GiB) that was about 5.6 GB). A slice as large as tier-small could fail with an
  out-of-memory exit (exit code 3, reported) on 8 GiB. **Decided (J1, made the only type by K9):
  the primary node is an `m5.xlarge` (16 GiB, about 11 GB default heap), slice size kept.** EMR
  rejects `m5.large` (`ValidationException: Instance type 'm5.large' is not supported`, AP7), so the
  root variable `master_instance_type` (default `m5.xlarge`, allowlist `m5.xlarge` only) and the `emr`
  module's core and master defaults are all `m5.xlarge`. `scripts/plan.sh --emr-primary-type m5.xlarge`
  (the default) records it in `NAME.record` (`emr_primary_instance_type`) and in the PLAN-SUMMARY. The
  cost is in the cost table.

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
4. **Plan with the read-only profile.** `AWS_PROFILE=scholarchain-ro bash scripts/plan.sh` (toggles off),
   then again with `--analytics on --runtime on`. Review the counts, IAM changes, replacements,
   high-cost resources and checksum. code-reviewer must also review the security-relevant changes.
   These plans are for review only. A plan you mean to deploy is made on a committed tree with
   `--require-clean` (`deploy.sh` refuses any plan record made on a dirty tree), and the AP7 plan adds
   `--emr-primary-type m5.xlarge` (J1; the default since K9, so the option is optional).
5. **Apply a signed plan (admin profile, toggles off first), never a fresh apply.** Package first on a
   clean tree (`bash scripts/package.sh`), then
   `AWS_PROFILE=scholarchain-ro bash scripts/plan.sh --require-clean`, then
   `AWS_PROFILE=scholarchain bash scripts/deploy.sh --plan-record /tmp/scholarchain-plans/course-analytics-off-runtime-off.record --approved-sha256 <the sha256 plan.sh printed> --no-push`
   (the toggles-off plan creates the ECR repositories; see "Two-step deploy"). A later runtime-on
   deploy is the same command without `--no-push`.
6. **Put the secret values** (admin profile; read each value silently, never put it in a file):
   `read -rs V; aws secretsmanager put-secret-value --secret-id scholarchain/anthropic-api-key --secret-string "$V"`
   and the same for `scholarchain/voyage-api-key`.
7. **Run window.** Plan with the toggle on (`scripts/plan.sh --analytics on --runtime off --require-clean`;
   the Phase 14 AP7 sequence above is the exact list), sign and deploy it, run the work (`run-bounded-pipeline.sh`, the loader, `smoke-test.sh --aws`,
   `run-experiment.sh`), then plan and deploy the toggles-off plan. Use the scripts, not a hand-typed
   `terraform apply`.
8. **Cleanup (end of the course).** `scripts/cleanup.sh --list-only`, review, then
   `AWS_PROFILE=scholarchain scripts/cleanup.sh --yes-destroy-course`. The reports and logs buckets
   and the state bucket are kept. Deleting the evidence buckets is a separate, archive-gated run (see
   "Cleanup").

The scripts are committed without the executable bit (the infra-engineer cannot set it). Run them
with `bash scripts/NAME.sh ...` or `chmod +x scripts/*.sh` once. A clean checkout runs `bash
scripts/check.sh` after the prerequisites in its header are installed.

## Assumptions and open items

- Prices (except Neptune), the emulator's per-module support, and the EMR managed policy's content are
  from memory or assumed and need human confirmation (see above).
- The application's configuration contract (`modules/core`) names a single `dataBucket` plus
  prefixes, while this stack creates seven purpose buckets (spec: "buckets or prefixes"). The tasks
  get one environment variable per bucket (`SCHOLARCHAIN_BUCKET_{RAW,CURATED,GRAPH,RAG,ARTIFACTS,LOGS,REPORTS}`),
  plus `SCHOLARCHAIN_VECTOR_BUCKET`, `SCHOLARCHAIN_TABLE_PREFIX`, `SCHOLARCHAIN_AWS_REGION` and, when
  the runtime is enabled, `SCHOLARCHAIN_NEPTUNE_ENDPOINT`, `SCHOLARCHAIN_NEPTUNE_PORT` and
  `SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN` (Phase 7 names; `SCHOLARCHAIN_DATA_BUCKET` and
  `SCHOLARCHAIN_DYNAMODB_TABLE_*` are gone). The embedding dimension, the secret IDs and the optional
  model IDs are set since Phase 13 (see "Container settings").
- DynamoDB table keys, queue names, service shapes and environment variable names are assumptions
  taken from the spec, held in variables so Phases 7 to 10 change values, not structure.
- `expiration_date` is `2026-12-31` in the tfvars files; adjust it to the real course end date.
