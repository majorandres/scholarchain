# Phase 17 Part A: AWS service limits looked up by the orchestrator

Written by the orchestrator, wave A1 preparation, 2026-11-23. Region: us-east-1.

Decision 3 (`docs/agents.md`, "MCP servers") gives MCP tools only to the main thread. Z1 asks for
the service limits to come from the `aws-docs` MCP server, so the orchestrator ran the lookups and
records them here verbatim for documentation-engineer. Every value below was read on
**2026-11-23** from the page named in its row, through the `aws-docs` MCP server
(`awslabs.aws-documentation-mcp-server@1.2.4`). Anything not in this file is "not verified".

The "configuration value" column was read from the repository at the worktree HEAD (`b29c6ef`,
the Phase 13 gate commit `a35a919` plus the human's manifest commit). documentation-engineer
re-checks each configuration value against the file named before using it.

## Sources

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

## Values

### S3 Vectors (S1, S2)
| Limit | Documented value | Configuration value | Where configured |
|---|---|---|---|
| Region availability | us-east-1 listed, endpoint `s3vectors.us-east-1.api.aws` (S2) | us-east-1 | `infra/terraform/envs/course/terraform.tfvars` |
| Vector indexes per vector bucket | 10,000 | 5 | `infra/terraform/modules/s3_vectors/variables.tf` `index_names` |
| Vector buckets per Region per account | 10,000 | 1 | `infra/terraform/modules/s3_vectors/main.tf` |
| Vectors per index | up to 2 billion | at most 10,000 in total (instructor A5) | `modules/core/src/main/resources/scholarchain-defaults.conf` (the 10000 cap comment near line 201) |
| Dimension | 1 to 4,096 | 1024 (voyage-4-lite) | `vector_dimension` in `infra/terraform/envs/course/variables.tf`; `dimension` in the s3_vectors module |
| Vectors per PutVectors call | up to 500 | 500 | `batch.s3VectorsPut` in `scholarchain-defaults.conf` |
| Vectors per GetVectors call | up to 100 | 100 (the file's comment still says "unverified (G7)") | `batch.getVectors` in `scholarchain-defaults.conf` |
| Top-K per QueryVectors | up to 10,000 | see `rag` configuration (documentation-engineer to read) | `scholarchain-defaults.conf` |
| Results per page in QueryVectors response | up to 100 | not checked | |
| Total metadata keys per vector | up to 50 | see storage vector metadata | `modules/storage/**` |
| Non-filterable metadata keys per index | up to 10 | 2 (`textS3Uri`, `textHash`) | `non_filterable_metadata_keys` in the s3_vectors module |
| Total metadata per vector | 100 KB ENHANCED, 40 KB CLASSIC | compact fields plus S3 pointers | which index type the Terraform creates is not set explicitly and **not verified** |
| Filterable metadata per vector | 40 KB ENHANCED, 2 KB CLASSIC | | as above |
| Request payload | up to 20 MiB | | |
| PutVectors + DeleteVectors requests per second per index | up to 1,000 | | |
| Vectors inserted and deleted per second per index | up to 2,500 | | |

### Neptune (S3)
| Limit | Documented value | Configuration value | Where configured |
|---|---|---|---|
| Region availability | us-east-1 listed | us-east-1 | tfvars |
| VPC only; TLS 1.2 required | yes | private data subnets, port 8182 | `infra/terraform/modules/neptune/**`, `neptune_port` |
| DB subnet group needs subnets in at least two AZs | yes | documentation-engineer to read the network module | `infra/terraform/modules/network/**` |
| Instance classes per Region | "see Amazon Neptune Pricing" (not listed on the page) | `db.t4g.medium` provisioned, engine `1.4.8.1` (the variable says it was verified orderable with a read-only describe call) | `infra/terraform/modules/neptune/variables.tf` |
| Serverless capacity | not on this page: **not verified** | min 1, max 4 NCU (serverless mode only) | same file |
| Bulk load jobs queued at once | 64 | one load at a time (loader) | `modules/storage/**` |
| Bulk load jobs tracked | most recent 1,024 | | |
| Error details kept per load job | last 10,000 | | |
| HTTP request payload (Gremlin and SPARQL) | under 150 MB | | |
| Size of one property or label | 55 MB | | |
| Null characters in strings | not supported | | |
| Cluster volume | 128 TiB | | |

### API Gateway, HTTP API (S4, S5)
| Limit | Documented value | Configuration value | Where configured |
|---|---|---|---|
| **Maximum integration timeout** | **30 seconds, cannot be increased** | **no `timeout_milliseconds` is set on `aws_apigatewayv2_integration.ingress`, so the gateway's limit applies; the service's `services.query.syncTimeoutMs` is 60000 and `downstream.llmTimeoutMs` is 120000** | `infra/terraform/modules/runtime_compute/main.tf` (integration near line 282); `scholarchain-defaults.conf` (`services.query`, `services.downstream`) |
| Routes per API | 300 (adjustable) | 1 default route | `runtime_compute/main.tf` |
| Integrations per API | 300 | 1 | same |
| Stages per API | 10 (adjustable) | 1 | same |
| Account throttle per Region | 10,000 RPS, burst bucket 5,000 (adjustable) | stage rate 10 RPS, burst 20 | `throttle_rate_limit`, `throttle_burst_limit` in `runtime_compute/variables.tf` |

### ECS on Fargate (S6)
| Limit | Documented value (us-east-1 = "each of the other supported Regions") | Configuration value | Where configured |
|---|---|---|---|
| Fargate On-Demand vCPU count | 6 (adjustable) | api 0.5 vCPU x max 2, worker-service 0.25 x max 2, one-off worker 0.25 and loader 0.5: about 2.25 vCPU at most if all ran at once | `infra/terraform/modules/runtime_compute/variables.tf` `services` |
| Fargate On-Demand burst launch rate | 100 | | |
| Fargate On-Demand sustained launch rate | 20 per second | | |
| Tasks launched per service per minute | 500 | | |
| ECS max tasks per service guard (project rule) | n/a | `max_count <= 4` validation | same file |

### DynamoDB (S7, S8)
| Limit | Documented value | Configuration value | Where configured |
|---|---|---|---|
| Tables per Region | 2,500 initial | five tables (RunLedger, EntityLinkCache, QuerySession, EvidenceBundle, ArtifactRegistry); documentation-engineer to count the module | `infra/terraform/modules/dynamodb/**` |
| On-demand throughput per table | 40,000 read and 40,000 write request units (adjustable) | `PAY_PER_REQUEST` | `infra/terraform/modules/dynamodb/main.tf` |
| BatchWriteItem | up to 25 put or delete operations, up to 16 MB per call | 25 | `batch.dynamoWrite` in `scholarchain-defaults.conf` |
| Item size | up to 400 KB stored | long text in ordinary S3 | storage module |

### EMR (S9, S10)
| Limit | Documented value | Configuration value | Where configured |
|---|---|---|---|
| Release | 7.14.0, initial release 2026-09-08, standard support until 2028-09-08; Spark and Hadoop default to Corretto 17 | `emr-7.14.0` | `infra/terraform/modules/emr/variables.tf` `release_label` |
| AddJobFlowSteps replenishment rate | 0.5 per second (adjustable) | eleven steps per pipeline run | `scripts/run-bounded-pipeline.sh`, `scripts/emr/**` |
| AddInstanceGroups replenishment rate | 0.2 per second | | |
| Instance counts | the EMR quota page lists API rates only; the EC2 On-Demand vCPU quota that bounds the cluster was **not found** through the MCP server: **not verified** | primary m5.large (or m5.xlarge, J1), 2 core m5.large, managed scaling 2 to 4 units, 30-minute idle termination | `infra/terraform/modules/emr/variables.tf`, `infra/terraform/envs/course/variables.tf` |
| EMR 7.14.0 regional availability | the What's New page says new releases roll out over several days; us-east-1 availability for 7.14.0 was confirmed by the human on 2026-11-11 (CLAUDE.md, X-06-1), not by this lookup | | |

## Not verified
- The default S3 Vectors index type (CLASSIC or ENHANCED) that `aws_s3vectors_index` creates.
- Neptune serverless NCU limits and the db.t4g.medium WebSocket connection limit (the table row was not fetched).
- The EC2 On-Demand Standard vCPU quota for the account (it is account-specific in any case; the human reads it in Service Quotas).
- Any us-east-1 value not listed above.
