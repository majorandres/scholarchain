# ScholarChain service limits (us-east-1)

Status: Part A draft, 2026-11-23, checked against commit `b29c6efdc8662aa519fd832f6f750460d28b25c7`
(branch `phase-17-part-a`).

**Where the documented values come from.** Every "documented value" below was read on **2026-11-23** by
the orchestrator through the `aws-docs` MCP server
(`awslabs.aws-documentation-mcp-server@1.2.4`) and recorded verbatim in
[docs/agent-runs/phase-17/service-limits-sources.md](agent-runs/phase-17/service-limits-sources.md).
Agents hold no MCP tools (decision 3 in [docs/agents.md](agents.md)), so documentation-engineer did not
query the pages. This document uses only that file for documented values. A limit that is not in that
file is marked **not verified**. The source key (S1 to S10) names the page.

**Where the configuration values come from.** Each "configuration value" was re-read from the file named
in the same row, at the commit above. Where a re-check differs from the source file's note, the row says
so.

Sources (all read 2026-11-23):

| Key | Page |
|---|---|
| S1 | https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors-limitations.html |
| S2 | https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors-regions-quotas.html |
| S3 | https://docs.aws.amazon.com/neptune/latest/userguide/limits.html |
| S4 | https://docs.aws.amazon.com/apigateway/latest/developerguide/http-api-quotas.html |
| S5 | https://docs.aws.amazon.com/apigateway/latest/developerguide/limits.html |
| S6 | https://docs.aws.amazon.com/general/latest/gr/ecs-service.html (tables "Service quotas" and "AWS Fargate quotas") |
| S7 | https://docs.aws.amazon.com/amazondynamodb/latest/developerguide/ServiceQuotas.html |
| S8 | https://docs.aws.amazon.com/amazondynamodb/latest/APIReference/API_BatchWriteItem.html (search excerpt) |
| S9 | https://docs.aws.amazon.com/general/latest/gr/emr.html |
| S10 | https://docs.aws.amazon.com/emr/latest/ReleaseGuide/emr-7140-release.html |

Related: [architecture.md](architecture.md), [api.md](api.md), [threat-model.md](threat-model.md),
[runbook.md](runbook.md).

## Summary

- One documented limit conflicts with the configuration and is reachable in normal use: the API Gateway
  HTTP API's 30-second integration timeout against `services.query.syncTimeoutMs = 60000`. See
  [Known conflict](#known-conflict-api-gateway-30-second-integration-timeout).
- Every other configured value in the tables is at or inside the documented limit, with the exceptions
  that the tables flag as "not verified".
- No Region other than us-east-1 is used. Region availability of S3 Vectors, Neptune and the other
  services in us-east-1 comes from S2 and S3 (see each table). EMR 7.14.0 availability in us-east-1 was
  confirmed by the human on 2026-11-11 ([CLAUDE.md](../CLAUDE.md), decision X-06-1), not by the lookup.

## S3 Vectors (S1, S2)

Configuration files: [modules/s3_vectors](../infra/terraform/modules/s3_vectors/variables.tf),
[scholarchain-defaults.conf](../modules/core/src/main/resources/scholarchain-defaults.conf),
[Vectors.scala](../modules/storage/src/main/scala/org/scholarchain/storage/Vectors.scala).

| Limit | Documented value | Configuration value (re-checked) | Where | Source |
|---|---|---|---|---|
| Region availability | us-east-1 listed; endpoint `s3vectors.us-east-1.api.aws` | `region = "us-east-1"` | `infra/terraform/envs/course/terraform.tfvars` | S2 |
| Vector indexes per vector bucket | 10,000 | 5 (`researcher-profile-v1`, `collaboration-community-v1`, `paper-abstract-v1`, `collaboration-path-v1`, `topic-institution-summary-v1`) | `index_names` in `modules/s3_vectors/variables.tf` | S1 |
| Vector buckets per Region per account | 10,000 | 1 | `modules/s3_vectors` (one bucket resource) | S1 |
| Vectors per index | up to 2 billion | at most 10,000 in total, split 4000 / 500 / 500 / 4000 / 1000 (instructor approval A5) | `spark.maxSemanticSummaries`, `spark.summarySplit` in `scholarchain-defaults.conf` | S1 |
| Dimension | 1 to 4,096 | 1024, float32 (`voyage-4-lite`); the module validates 1 to 4096 | `dimension` in `modules/s3_vectors`; `vector_dimension` in `envs/course/variables.tf` (default 1024); `embedding.dimension = 1024` | S1 |
| Vectors per `PutVectors` call | up to 500 | 500 | `storage.batch.s3VectorsPut` in `scholarchain-defaults.conf`; `VectorLimits.MaxBatchVectors = 500` | S1 |
| Vectors per `GetVectors` call | up to 100 | 100. The comment on this key in `scholarchain-defaults.conf` still says the service limit is "unverified (G7)"; S1 now documents 100, so the comment is stale | `storage.batch.getVectors`; `StorageConfig.MaxGetVectors` | S1 |
| Top-K per `QueryVectors` | up to 10,000 | the storage port accepts 1 to 10,000 (`VectorLimits.MaxTopK`); the runtime's `topK` constraint is capped by `rag.limits.maxResults = 50`; `EmbedMain query --top-k` accepts 1 to 100 | `Vectors.scala` line 172; `scholarchain-defaults.conf`; `EmbedMain.scala` line 446 | S1 |
| Results per page in a `QueryVectors` response | up to 100 | not checked | | S1 |
| Total metadata keys per vector | up to 50 | the validator allows at most 50 (filterable plus the two non-filterable keys) | `VectorLimits.MaxMetadataKeys = 50` | S1 |
| Non-filterable metadata keys per index | up to 10 | 2 (`textS3Uri`, `textHash`) | `non_filterable_metadata_keys` in `modules/s3_vectors/variables.tf` | S1 |
| Total metadata per vector | 100 KB (ENHANCED), 40 KB (CLASSIC) | compact fields plus S3 pointers; each value at most 256 characters | `VectorLimits.MaxValueChars = 256` | S1 |
| Filterable metadata per vector | 40 KB (ENHANCED), 2 KB (CLASSIC) | the validator caps the filterable JSON at 2,048 bytes, which equals the CLASSIC value | `VectorLimits.MaxFilterableBytes = 2048` | S1 |
| Request payload | up to 20 MiB | batches of at most 20 MiB | `VectorLimits.MaxBatchBytes` | S1 |
| `PutVectors` plus `DeleteVectors` requests per second per index | up to 1,000 | not checked (the embedding run is one bounded batch job) | | S1 |
| Vectors inserted and deleted per second per index | up to 2,500 | not checked | | S1 |

Not verified: the index type (CLASSIC or ENHANCED) that `aws_s3vectors_index` creates. The Terraform sets
none explicitly, so the metadata-size rows above cannot be assigned to one type. The configured values
(2 KB filterable, compact fields) fit the smaller CLASSIC limits, so the choice does not change whether
the configuration is inside the limit.

## Neptune (S3)

Configuration files: [modules/neptune](../infra/terraform/modules/neptune/variables.tf),
[modules/network](../infra/terraform/modules/network/variables.tf),
[envs/course/main.tf](../infra/terraform/envs/course/main.tf).

| Limit | Documented value | Configuration value (re-checked) | Where | Source |
|---|---|---|---|---|
| Region availability | us-east-1 listed | `us-east-1` | `terraform.tfvars` | S3 |
| VPC only; TLS 1.2 required | yes | cluster in private data subnets with no internet route; port 8182; the client uses `https://<endpoint>:<port>` | `modules/neptune`, `neptune_port` default 8182; `NeptunedataClient` in the storage module | S3 |
| DB subnet group needs subnets in at least two AZs | yes | two AZs: the course root uses `slice(data.aws_availability_zones.available.names, 0, 2)`, and the network module refuses fewer than two | `envs/course/main.tf` line 35; `modules/network/variables.tf` (`azs` validation) | S3 |
| Instance classes per Region | "see Amazon Neptune Pricing": not listed on the limits page | provisioned `db.t4g.medium`, engine `1.4.8.1`, `capacity_mode = "provisioned"`. The variable's description says orderability was checked with a read-only describe call (not repeated here) | `modules/neptune/variables.tf` | S3 |
| Serverless capacity | not on this page: **not verified** | `serverless_min_ncu = 1`, `serverless_max_ncu = 4`, used in serverless mode only (not selected) | same file | |
| Bulk load jobs queued at once | 64 | one load at a time (the loader submits a vertices job, then an edges job, and polls) | `modules/storage` (`NeptuneLoadRunner`) | S3 |
| Bulk load jobs tracked | most recent 1,024 | not checked | | S3 |
| Error details kept per load job | last 10,000 | not checked | | S3 |
| HTTP request payload (Gremlin and SPARQL) | under 150 MB | not checked (the service sends openCypher with small JSON parameters) | | S3 |
| Size of one property or label | 55 MB | not checked (long text lives in S3) | | S3 |
| Null characters in strings | not supported | not checked | | S3 |
| Cluster volume | 128 TiB | not checked | | S3 |

Not verified: Neptune serverless NCU limits, and the WebSocket connection limit of `db.t4g.medium`.

## Amazon EMR (S9, S10)

Configuration files: [modules/emr/variables.tf](../infra/terraform/modules/emr/variables.tf),
[envs/course/variables.tf](../infra/terraform/envs/course/variables.tf).

| Limit | Documented value | Configuration value (re-checked) | Where | Source |
|---|---|---|---|---|
| Release | 7.14.0, initial release 2026-09-08, standard support until 2028-09-08; Spark and Hadoop default to Corretto 17 | `release_label = "emr-7.14.0"` | `modules/emr/variables.tf` | S10 |
| `AddJobFlowSteps` replenishment rate | 0.5 per second (adjustable) | eleven steps per pipeline run, submitted by Step Functions | `scripts/run-bounded-pipeline.sh`, `modules/workflow`, `scripts/emr/stage-args/` | S9 |
| `AddInstanceGroups` replenishment rate | 0.2 per second | not used by the project (the cluster is created by Terraform) | | S9 |
| Instance counts (EC2 On-Demand vCPU quota) | **not verified**: the EMR quota page lists API rates only, and the EC2 quota was not found through the MCP server. It is account-specific; the human reads it in Service Quotas | primary `m5.large` (or `m5.xlarge` for the first run, decision J1), 2 core `m5.large` (validation allows at most 2), managed scaling minimum 2 and maximum 4 units, idle termination 1800 s | `master_instance_type`, `core_instance_type`, `core_instance_count`, `managed_scaling_min_units`, `managed_scaling_max_units`, `idle_timeout_seconds` in `modules/emr/variables.tf` | |
| EMR 7.14.0 availability in us-east-1 | the What's New page says new releases roll out over several days; not confirmed for us-east-1 by the lookup | confirmed by the human on 2026-11-11 (decision X-06-1 in [CLAUDE.md](../CLAUDE.md)) | | S10 |

## ECS on Fargate (S6)

Configuration file: [modules/runtime_compute/variables.tf](../infra/terraform/modules/runtime_compute/variables.tf)
(the `services` variable, defaults near lines 76 to 190).

| Limit | Documented value (us-east-1 is covered by "each of the other supported Regions") | Configuration value (re-checked) | Where | Source |
|---|---|---|---|---|
| Fargate On-Demand vCPU count | 6 (adjustable) | `api` 0.5 vCPU (cpu 512) with `max_count` 2; `worker-service` 0.25 vCPU with `max_count` 2; one-off `worker` 0.25 vCPU (cpu 256) and `loader` 0.5 vCPU (cpu 512). All four were re-read. Sum at the maxima: 2 x 0.5 + 2 x 0.25 + 0.25 + 0.5 = 2.25 vCPU if everything ran at once, against the documented 6 | `services` in `modules/runtime_compute/variables.tf` | S6 |
| Fargate On-Demand burst launch rate | 100 | not checked | | S6 |
| Fargate On-Demand sustained launch rate | 20 per second | not checked | | S6 |
| Tasks launched per service per minute | 500 | not checked (at most 2 tasks per service) | | S6 |
| Project rule on tasks per service | n/a | a validation refuses `max_count` above 4 | `modules/runtime_compute/variables.tf` line 189 | |

## DynamoDB (S7, S8)

Configuration files: [modules/dynamodb](../infra/terraform/modules/dynamodb/variables.tf),
[scholarchain-defaults.conf](../modules/core/src/main/resources/scholarchain-defaults.conf).

| Limit | Documented value | Configuration value (re-checked) | Where | Source |
|---|---|---|---|---|
| Tables per Region | 2,500 initial | 5: `RunLedger`, `EntityLinkCache`, `QuerySession`, `EvidenceBundle`, `ArtifactRegistry` | default of `tables` in `modules/dynamodb/variables.tf` | S7 |
| On-demand throughput per table | 40,000 read and 40,000 write request units (adjustable) | `billing_mode = "PAY_PER_REQUEST"` | `modules/dynamodb/main.tf` line 20 | S7 |
| `BatchWriteItem` | up to 25 put or delete operations, up to 16 MB per call | 25 | `storage.batch.dynamoWrite` in `scholarchain-defaults.conf` | S8 |
| Item size | up to 400 KB stored | long text lives in ordinary S3; an oversize item is refused as `ItemTooLarge` | storage module | S7 |

## API Gateway, HTTP API (S4, S5)

Configuration files: [modules/runtime_compute/main.tf](../infra/terraform/modules/runtime_compute/main.tf)
(lines 270 to 330), [modules/runtime_compute/variables.tf](../infra/terraform/modules/runtime_compute/variables.tf),
[scholarchain-defaults.conf](../modules/core/src/main/resources/scholarchain-defaults.conf).

| Limit | Documented value | Configuration value (re-checked) | Where | Source |
|---|---|---|---|---|
| **Maximum integration timeout** | **30 seconds, cannot be increased** | **No `timeout_milliseconds` is set on `aws_apigatewayv2_integration.ingress`** (re-read: the resource sets `api_id`, `integration_type`, `integration_method`, `connection_type`, `connection_id`, `integration_uri`, `request_parameters`). The service's `services.query.syncTimeoutMs` is 60000, `services.downstream.llmTimeoutMs` is 120000 and `services.jobs.staleAfterMs` is 300000 | `modules/runtime_compute/main.tf` line 282; `scholarchain-defaults.conf` (`services`) | S4 |
| Default integration timeout | not in the lookup: **not verified** (S4 gives the maximum) | | | |
| Routes per API | 300 (adjustable) | 1 (`$default`) | `main.tf` line 307 | S4 |
| Integrations per API | 300 | 1 | `main.tf` line 282 | S4 |
| Stages per API | 10 (adjustable) | 1 (`$default`, `auto_deploy`) | `main.tf` line 314 | S4 |
| Account throttle per Region | 10,000 RPS, burst bucket 5,000 (adjustable) | stage rate 10 RPS, burst 20 | `throttle_rate_limit`, `throttle_burst_limit` in `modules/runtime_compute/variables.tf` lines 241 to 251 | S5 |

## Known conflict: API Gateway 30-second integration timeout

**The conflict.** The HTTP API cannot wait more than 30 seconds for the integration (S4). The Terraform
sets no integration timeout. The service's synchronous query waits up to
`services.query.syncTimeoutMs`, which is 60000 ms, before it answers `202` with a job reference
([modules/services/README.md](../modules/services/README.md), "POST /v1/query" and the timeout table).
The model call alone may take up to `services.downstream.llmTimeoutMs`, 120000 ms.

**Is it reachable?** Yes, by the evidence of earlier phases. The orchestrator's notes record that Phase 9
measured `ask` at 15 to 34 seconds per question
([docs/agent-runs/phase-17/orchestrator-notes.md](agent-runs/phase-17/orchestrator-notes.md), item 3), so a
question that takes longer than 30 seconds is plausible. This author did not re-measure it.

**What happens.** A `sync` query that runs longer than 30 seconds behind API Gateway ends at the gateway.
The job keeps running in the service, because the service never cancels a job (decision P5), but the client
never receives the service's `202` with the job reference, because the gateway answers first. The exact
status and body the client sees from the gateway are **not verified**. The documented value is the limit
only (S4).

**What the client can do today, inside the existing API contract** (no code change):
- Send `"mode": "async"`. The service answers `202` at once with `Location: /v1/jobs/{jobId}`, and the
  client polls `GET /v1/jobs/{jobId}` and `GET /v1/jobs/{jobId}/result` ([api.md](api.md)).
- Or keep `sync`, but always send an `Idempotency-Key`. A client that lost the response resends the same
  request with the same key and gets the original job: `200` with the answer when it SUCCEEDED, otherwise
  `202` with `Idempotent-Replayed: true`. Without a key, every resend starts a new job.
- The Phase 14 smoke test (`scripts/smoke-test.sh --aws`, check 3) sends a `sync` query and follows a `202`
  to the job result. If the gateway cuts the call first, check 3 can fail on a slow question. Phase 14
  should use short questions or `async` until this is resolved
  ([orchestrator-notes.md](agent-runs/phase-17/orchestrator-notes.md), item 3).
- Experiment D ([exp-d-query-load.json](../experiments/manifests/exp-d-query-load.json), `purpose`) drives
  `POST /v1/query` in `sync` mode, fused retrieval, through API Gateway at 1, 10, 50 and 100 concurrent
  clients. Any request that runs over 30 seconds there is cut by the gateway, so the measured latency and
  error figures can include gateway cuts. The manifest does not mention this limit. Its results are
  `(Part B)`, and the records should say which failures were gateway cuts.

**Who owns a fix** (a change needs the human's decision; this phase changes no code, Terraform or
script, so none is made):
- `services.query.syncTimeoutMs` below 30000: service-engineer (`modules/services/**`) or
  domain-engineer (the default in `modules/core/src/main/resources/scholarchain-defaults.conf`). The
  config validation rules also require `jobs.staleAfterMs` greater than `query.syncTimeoutMs` and greater
  than `2 * downstream.llmTimeoutMs`, and `evidence.timeoutMs` and `graph.timeoutMs` greater than the
  downstream timeouts they wrap.
- Setting the integration's `timeout_milliseconds` explicitly (at most 30000): infra-engineer
  (`infra/terraform/modules/runtime_compute/main.tf`). Setting it does not raise the limit; it only makes
  the value explicit and visible in the signed plan.
- Documentation of the limit: this file and [api.md](api.md).

**Confirmation.** The AWS behaviour (the status the client sees, and whether a slow `sync` query is cut at
30 seconds) is not yet observed on AWS. **`(Part B)`** confirms or refutes it from the Phase 14 smoke
records and the Phase 15 query load results.

## Not verified (carried forward)

- The default S3 Vectors index type (CLASSIC or ENHANCED) that `aws_s3vectors_index` creates.
- Neptune serverless NCU limits, and the `db.t4g.medium` WebSocket connection limit.
- The EC2 On-Demand Standard vCPU quota of the account, which bounds the EMR cluster. It is account
  specific; the human reads it in Service Quotas.
- The default API Gateway integration timeout, and the exact error a client sees when it is exceeded.
- Any us-east-1 value not listed in the tables above.
- Fargate burst and sustained launch rates, tasks per service per minute: documented, but the
  configuration is far below them and no row compares them.

## Differences found between the source file's notes and the repository

| Item | Source file note | Re-check |
|---|---|---|
| `getVectors` comment | "the file's comment still says 'unverified (G7)'" | Confirmed: line 31 of `scholarchain-defaults.conf` says the service limit is unverified. S1 now documents 100. The comment is stale; the value is correct. Owner of a fix: domain-engineer (`modules/core/**`). |
| API Gateway integration "near line 282" | | Confirmed: `modules/runtime_compute/main.tf` line 282. |
| EMR primary node | "primary m5.large (or m5.xlarge, J1)" | Confirmed: default `m5.large` in `modules/emr/variables.tf`; the `m5.xlarge` override is the plan option `--emr-primary-type` in `scripts/plan.sh`. |
| Neptune subnets in two AZs | "documentation-engineer to read the network module" | Done: two AZs by `slice(..., 0, 2)` in `envs/course/main.tf`; the module requires at least two. |
| DynamoDB table count | "documentation-engineer to count the module" | Done: five tables in the default of `tables`. |
