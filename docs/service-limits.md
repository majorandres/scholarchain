# ScholarChain service limits (us-east-1)

Status: Part B, 2026-11-29, checked against code commit `7fb89aa` (no code change in Phase 17). The
documented-limit values were read on 2026-11-23 and are not re-read. The Part A draft (`b29c6ef`) is revised
with what the Phase 14 and 15 runs showed on AWS (label `aws`). The deployed stack no longer exists
(toggles-off 2026-11-28).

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

- One documented limit conflicts with the application default: the API Gateway HTTP API's 30-second
  integration timeout against `services.query.syncTimeoutMs = 60000`. Terraform removes the conflict for the
  deployed service by setting the wait to 25000 ms (decision K6), and no request over 30 seconds was ever sent
  through the gateway in the Phase 14 or 15 runs. See
  [API Gateway 30-second integration timeout](#api-gateway-30-second-integration-timeout-verdict).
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
| Instance classes per Region | "see Amazon Neptune Pricing": not listed on the limits page | provisioned, engine `1.4.8.1`, `capacity_mode = "provisioned"`. The class is `db.t4g.medium` by default, or `db.r6g.large` (the only two allowed values, `neptune_instance_class` in `envs/course/variables.tf`). The Phase 14 bulk load ran out of memory on `db.t4g.medium` (FreeableMemory about 600 MB idle, 160 MB during the load) and passed on `db.r6g.large`, so every deployed load used `db.r6g.large` (decision K31; [Phase 14 final report](agent-runs/phase-14/final-report.md), section 3; label `aws`). The variable's description says orderability was checked with a read-only describe call (not repeated here) | `modules/neptune/variables.tf`, `envs/course/variables.tf` | S3 |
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
| `AddJobFlowSteps` replenishment rate | 0.5 per second (adjustable) | twelve steps per pipeline run (eleven in the Part A draft; the `exports` step was added in Phase 14, K27), submitted by Step Functions | `scripts/run-bounded-pipeline.sh`, `modules/workflow`, `scripts/emr/stage-args/` | S9 |
| `AddInstanceGroups` replenishment rate | 0.2 per second | not used by the project (the cluster is created by Terraform) | | S9 |
| Instance counts (EC2 On-Demand vCPU quota) | **not verified from the documentation lookup**: the EMR quota page lists API rates only. The account quota was read in Service Quotas during Phase 15 (label `aws`, account-specific): L-1216C47A "Running On-Demand Standard vCPUs" in us-east-1 was 16 on 2026-11-26 ([preflight report](agent-runs/phase-15/agent-report-deploy-engineer-w1-preflight-1.md), line 16). The 4-core experiment needs 20 vCPU (5 x `m5.xlarge`), so the human requested an increase and it was raised to 24 on 2026-11-26 ([orchestrator notes](agent-runs/phase-15/orchestrator-notes.md), lines 69 to 73; read back as 24 in [window-2 preflight](agent-runs/phase-15/agent-report-deploy-engineer-w2-preflight-runtime-on.md), line 60) | primary and core `m5.xlarge` (EMR rejects `m5.large`, decision K9), `core_instance_count` 1 to 4 (raised from 2 to 4 for the fixed-size experiment B), default managed scaling minimum 2 and maximum 4 units, idle termination 1800 s; Phase 15 ran fixed 2-core and 4-core clusters with no policy | `master_instance_type`, `core_instance_type`, `core_instance_count`, `managed_scaling_enabled`, `managed_scaling_min_units`, `managed_scaling_max_units`, `idle_timeout_seconds` in `modules/emr/variables.tf`; `emr_core_nodes` in `envs/course/variables.tf` | |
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
| **Maximum integration timeout** | **30 seconds, cannot be increased** | **No `timeout_milliseconds` is set on `aws_apigatewayv2_integration.ingress`** (re-read: the resource sets `api_id`, `integration_type`, `integration_method`, `connection_type`, `connection_id`, `integration_uri`, `request_parameters`). The application default `services.query.syncTimeoutMs` is 60000, `services.downstream.llmTimeoutMs` is 120000 and `services.jobs.staleAfterMs` is 300000. **The deployed api task overrides the first one: `SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS` = 25000** (variable `api_query_sync_timeout_ms`, default 25000, validated to stay below 30000, decision K6, commit `459e821`), set in `modules/runtime_compute/main.tf` line 38 (the Part A draft of this row missed it) | `modules/runtime_compute/main.tf` line 289 (the integration, at code commit `7fb89aa`); `scholarchain-defaults.conf` (`services`) | S4 |
| Default integration timeout | not in the lookup: **not verified** (S4 gives the maximum) | | | |
| Routes per API | 300 (adjustable) | 1 (`$default`) | `main.tf` line 314 | S4 |
| Integrations per API | 300 | 1 | `main.tf` line 289 | S4 |
| Stages per API | 10 (adjustable) | 1 (`$default`, `auto_deploy`) | `main.tf` line 321 | S4 |
| Account throttle per Region | 10,000 RPS, burst bucket 5,000 (adjustable) | stage rate 10 RPS, burst 20 | `throttle_rate_limit`, `throttle_burst_limit` in `modules/runtime_compute/variables.tf` lines 241 to 251 | S5 |

## API Gateway 30-second integration timeout: verdict

**Verdict (Part B, from the Phase 14 and 15 records).** The Part A draft called this a conflict reachable in
normal use. **That is refuted for the deployed configuration, and the gateway behaviour above 30 seconds is
"not exercised".** Two facts:

1. **The deployed wait was 25 s, not 60 s.** Terraform sets `SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS`
   to 25000 on the api task (decision K6, [phase-14 decisions.md](agent-runs/phase-14/decisions.md) line 47,
   commit `459e821`; [runtime_compute/variables.tf](../infra/terraform/modules/runtime_compute/variables.tf)
   lines 295 to 298; [main.tf](../infra/terraform/modules/runtime_compute/main.tf) line 38). The task
   definition `scholarchain-course-api:6` carried it
   ([exp-d collection report](agent-runs/phase-15/agent-report-experiment-engineer-exp-d-collection.md), line 99).
   The Part A draft read only `scholarchain-defaults.conf` (60000) and missed the override. The default of
   60000 still applies to any run that does not set the variable (local runs).
2. **No request over 30 s went through the gateway.** Observed (label `aws`):
   - Phase 14 full smoke, 2026-11-25T22:51:39Z: check 3 `POST /v1/query` returned `status=200`,
     `answerStatus=VERIFIED`; 6 of 6 checks passed
     ([smoke-record.json](agent-runs/phase-14/evidence/phase-14-close/records/smoke-record.json)). The
     record stores no latency.
   - Experiment D (sync, fused, c1 / c10 / c50), client latency: 200 responses at most 22.97 s (c1) and
     19.98 s (c10); the one `202 RUNNING` after 27.34 s (c10). 5xx at the gateway: 0
     ([phase-15 summary](../experiments/results/phase-15/summary.md), section 6, "Measured";
     [d-per-level.csv](../experiments/results/phase-15/derived/d-per-level.csv)).
   - Experiment E (sync): 200 responses at most 27.05 s (fused, group G); one fused request answered
     `202 RUNNING` after 27.11 s, "the 25 s sync wait"; the job then SUCCEEDED
     ([e-per-mode-group.csv](../experiments/results/phase-15/derived/e-per-mode-group.csv); summary section 7).
   - The other recorded Phase 15 runs (F-api and the smokes) show no request over 30 s in the sources read
     for this document; the F-api job polls all returned 403 and carry no latency of interest
     ([summary](../experiments/results/phase-15/summary.md), section 8). Not every raw request file was
     re-read for this check, so "no request over 30 s" means none in the records cited.

   So the longest observed response through the gateway was 27.34 s, and it was the service's own `202`
   with the job reference arriving as designed. This confirms the K6 mitigation: a slow `sync` query returned
   `202`, not a gateway timeout. It does **not** show what API Gateway returns to a client when an integration
   exceeds 30 s: no such request was made, and that status and body stay **not verified (not exercised)**.

**What the Part A text feared, kept for the record.** The HTTP API cannot wait more than 30 seconds for the
integration (S4), and the Terraform sets no `timeout_milliseconds`. If the wait were 60000, a `sync` query
running over 30 s would end at the gateway while the job kept running (the service never cancels a job,
decision P5), and the client would not receive the service's `202`. The model call alone may take up to
`services.downstream.llmTimeoutMs` (120000 ms). Phase 9 measured `ask` at 15 to 34 s per question
([phase-09 human-gate.md](agent-runs/phase-09/human-gate.md), line 31). That measurement was a local run on
the r4 output with the file-backed stores (label `local`), not a call through API Gateway, so it is a
plausibility argument only. The deployed per-question latencies for HTTP 200 were, in the derived tables, from a group median (p50) of 7.97 s (experiment E, graph mode, group T, `e-per-mode-group.csv` line 3) up to a maximum of 27.05 s (experiment E, fused mode, group G, line 8); the tables give group medians and maxima, not a per-question minimum.

**What the client does inside the existing API contract** (no code change; still the safe pattern):
- Send `"mode": "async"`. The service answers `202` at once with `Location: /v1/jobs/{jobId}`, and the
  client polls `GET /v1/jobs/{jobId}` and `GET /v1/jobs/{jobId}/result` ([api.md](api.md)).
- Or keep `sync`, but always send an `Idempotency-Key`. A client that lost the response resends the same
  request with the same key and gets the original job: `200` with the answer when it SUCCEEDED, otherwise
  `202` with `Idempotent-Replayed: true`. Without a key, every resend starts a new job.
- The Phase 14 smoke test (`scripts/smoke-test.sh --aws`, check 3) sends a `sync` query and follows a `202`
  to the job result. With the 25 s wait it passed on 2026-11-25 (above).
- Experiment D ([exp-d-query-load.json](../experiments/manifests/exp-d-query-load.json)) drove `sync`
  fused queries through the gateway at 1, 10 and 50 clients (c100 was not run). Its figures contain no gateway
  cut (5xx at the gateway: 0). They do contain gateway throttling: 20 `429` responses at c50 came from the
  stage throttle (rate 10, burst 20), not from the integration timeout.

**Residual known limits** (a change needs the human's decision; this phase changes no code, Terraform or
script, so none is made):
- The 60000 default in `scholarchain-defaults.conf` still exceeds the gateway limit. It is safe only because
  Terraform overrides it. A deployment that omitted the variable would reintroduce the conflict. Owner of a
  default change: service-engineer (`modules/services/**`) or domain-engineer
  (`modules/core/src/main/resources/scholarchain-defaults.conf`). The
  config validation rules also require `jobs.staleAfterMs` greater than `query.syncTimeoutMs` and greater
  than `2 * downstream.llmTimeoutMs`, and `evidence.timeoutMs` and `graph.timeoutMs` greater than the
  downstream timeouts they wrap.
- Setting the integration's `timeout_milliseconds` explicitly (at most 30000): infra-engineer
  (`infra/terraform/modules/runtime_compute/main.tf`). Setting it does not raise the limit; it only makes
  the value explicit and visible in the signed plan.
- Documentation of the limit: this file and [api.md](api.md).

**Confirmation.** Confirmed by the records above: the 25 s wait worked on AWS. Not exercised: the status and
body API Gateway returns when an integration exceeds 30 s.

## Not verified (carried forward)

- The default S3 Vectors index type (CLASSIC or ENHANCED) that `aws_s3vectors_index` creates.
- Neptune serverless NCU limits, and the `db.t4g.medium` WebSocket connection limit.
- The EC2 On-Demand Standard vCPU quota is account specific. Its Phase 15 value (16, then 24) is recorded
  in the EMR table above, not documented here as a limit.
- The default API Gateway integration timeout, and the exact error a client sees when it is exceeded (not
  exercised in Phases 14 to 16).
- The stage throttle's source: the summary notes where the 10 / 20 default route throttle is set "is not
  established in these sources" ([summary](../experiments/results/phase-15/summary.md), section 12). The
  Terraform variables hold rate 10 and burst 20.
- Any us-east-1 value not listed in the tables above.
- Fargate burst and sustained launch rates, tasks per service per minute: documented, but the
  configuration is far below them and no row compares them.

## Differences found between the source file's notes and the repository

| Item | Source file note | Re-check |
|---|---|---|
| `getVectors` comment | "the file's comment still says 'unverified (G7)'" | Confirmed: line 31 of `scholarchain-defaults.conf` says the service limit is unverified. S1 now documents 100. The comment is stale; the value is correct. Known limit, not fixed in Phase 17; owner of a fix: domain-engineer (`modules/core/**`). |
| API Gateway integration "near line 282" | | Confirmed: `modules/runtime_compute/main.tf` line 289 at code commit `7fb89aa` (re-read; the Part A draft's line 282 was the line at `b29c6ef`). |
| EMR primary node | "primary m5.large (or m5.xlarge, J1)" | Superseded (Part B): at `7fb89aa` the default of both primary and core is `m5.xlarge` in `modules/emr/variables.tf`, because EMR rejects `m5.large` (decision K9). |
| Neptune subnets in two AZs | "documentation-engineer to read the network module" | Done: two AZs by `slice(..., 0, 2)` in `envs/course/main.tf`; the module requires at least two. |
| DynamoDB table count | "documentation-engineer to count the module" | Done: five tables in the default of `tables`. |
