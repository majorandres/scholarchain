# Phase 07 — storage adapters and loading

Work order: the course specification's Phase 7 text (README.md "Phase 7"), quoted verbatim below, plus "S3 Vectors design" and "Research graph model". It is followed by the ScholarChain decisions L1 to L16, which refine the spec text and take precedence where the two differ.

Phase 6 is accepted (docs/agent-runs/phase-06/human-gate.md). Phase 12 is accepted (docs/agent-runs/phase-12/human-gate.md), and its Terraform already defines the seven buckets, the five DynamoDB tables, the five vector indexes and the Neptune cluster. The instructor's approval (docs/agent-runs/instructor-approval-2026-11-19.md) applies, especially A5 (at most 10k vectors) and A8 (no change to entity resolution).

```text
Use the storage-engineer agent to implement ports, adapters, loaders, and contract tests for the ScholarChain storage layer.

Required adapters:

1. Ordinary S3
- Raw, curated, graph, semantic-context, reports, and logs prefixes.
- Versioned object keys and run manifests.
- Content hashes and source references.

2. Neptune
- Bulk loader manifests for Researcher, Work, Venue, Institution, Topic, and selected context nodes.
- Load AUTHORED, COAUTHORED_WITH, PUBLISHED_IN, AFFILIATED_WITH, HAS_TOPIC, RESOLVES_TO, DERIVED_FROM, and SUPPORTED_BY relationships as required by the implemented graph model.
- Store coauthor-edge properties including jointPublicationCount, firstCollaborationYear, lastCollaborationYear, selected time window, and evidence pointer.
- Store researcher collaboration metrics needed for bounded runtime lookup when appropriate.
- Use idempotent identifiers and parameterized openCypher queries.
- Give runtime services read-only graph credentials.

3. DynamoDB
- RunLedger table.
- EntityLinkCache table.
- QuerySession table.
- EvidenceBundle table.
- ArtifactRegistry table.
- Optional ResearcherMetricCache table when justified by access patterns.
- Explicit partition and sort keys.
- Conditional writes for idempotency.
- TTL only where data is genuinely disposable.

4. S3 Vectors
- Create and query vector-bucket and index abstractions.
- Store embeddings with stable vector keys and compact filterable metadata.
- Store long text or generated profiles in ordinary S3 and keep only references in vector metadata.
- Support metadata filters for researcher, year window, source, topic, institution, community, and document type when permitted by service limits.
- Batch writes, retry transient failures, and record rejected vectors.

5. Optional OpenSearch
- Only when the team implements hybrid lexical and vector retrieval or a measured hot tier.
- Define synchronization from durable S3 and S3 Vectors data.
- Do not make OpenSearch an undocumented second source of truth.

Required vector indexes:
- researcher-profile-v1
- collaboration-community-v1
- paper-abstract-v1
- collaboration-path-v1
- topic-institution-summary-v1

Required tests:
- Serialization and deserialization.
- Idempotent reload.
- Missing and malformed metadata.
- Duplicate vector keys.
- Neptune coauthor-edge endpoint and evidence validation.
- DynamoDB conditional-write behavior.
- Local fakes or test containers where possible.
- Bounded AWS integration tests behind an explicit profile.

Run sbt check and the bounded storage integration suite.
Report schemas, keys, indexes, metadata fields, batch sizes, retry policy, idempotency strategy, service limits captured from current documentation, and cleanup procedures.
```

## Decisions
- **L1. Inputs.** The loaders read only:
  - a Phase 6 run under `modules/spark/target/graph/run=<runId>/`, through its `load-manifest.json`;
  - the Phase 5 ER assignments `modules/entity-resolution/target/resolve-b3d/er-policy-v2/assignments/` (JSONL), for EntityLinkCache.

  On AWS the same inputs are S3 URIs. The loader refuses a manifest with an unknown `schemaVersion`, or a file whose row count or sha256 differs from the manifest.
- **L2. storage reads CSV and JSONL only, never Parquet.** `storage` is a Scala 3 project without Spark, and a Parquet reader would pull in Hadoop. Spark writes what the loaders need in those formats (L6, L9).
- **L3. AWS SDK for Java v2** (build-engineer, wave 0). Add these modules to `storage` only: `s3`, `dynamodb`, `s3vectors` and `neptunedata`.
  - Use one version through the SDK BOM, recorded in `project/Dependencies.scala`, and one sync HTTP client (`url-connection-client`, no Netty).
  - build-engineer checks that `sbt check` still passes, and that no SDK module reaches `sparkAnalytics` or `hadoop`. Today neither depends on `storage`; confirm it.
- **L4. Configuration** (domain-engineer, wave 0). The single `storage.dataBucket`, `vectorIndex` and `dynamoTable` keys do not fit the seven buckets, five indexes and five tables of Phase 12 (I-5). Replace them with:
  - `storage.buckets.{raw, curated, graph, rag, artifacts, logs, reports}`;
  - `storage.vectorBucket`, plus `storage.vectorIndexes.{researcherProfile, community, paperAbstract, path, topicInstitution}`, defaulting to the five `-v1` names;
  - `storage.tablePrefix`, with the five logical table names;
  - `storage.neptuneEndpoint` and `neptunePort`, and `storage.neptuneLoadRoleArn`;
  - `storage.batch.{s3VectorsPut = 500, dynamoWrite = 25}`;
  - `storage.retry.{maxAttempts, baseDelayMs, maxDelayMs}`.

  Names come from environment variables through `scholarchain.conf`, with no defaults. Hadoop's derived output base moves from `dataBucket` to `buckets.curated`. Update every reader of the removed keys (grep for them) and ConfigSpec. If any reader is under `modules/entity-resolution/**`, that key stays as it is, marked deprecated, because A8 forbids changing entity resolution.
- **L5. Ports first, then fakes, then AWS adapters.** `storage` defines four ports:
  - `ObjectStore`;
  - `GraphLoader` and a separate `GraphReader`;
  - one port per DynamoDB table;
  - `VectorStore`.

  Each port has an in-memory fake. One contract-test suite runs against the fakes in `sbt check`, and against AWS under the integration profile (L13). Requests built by the AWS adapters are unit-tested without network. No test containers or Docker, to save time; say so in the report.
- **L6. Neptune graph (spark-engineer, wave 0; storage-engineer, wave 2).**
  - **Labels follow the spec's graph model.** domain-engineer adds a `graphLabel` to `NodeType` and `EdgeType`, and keeps the existing `wire` values: Phases 3 to 6 data uses them.
    - Node labels: `Researcher`, `Work`, `Venue`, `Institution`, `Topic`, `AuthorMention`, `DatasetSnapshot`.
    - Edge labels: `AUTHORED` (Researcher to Work), `COAUTHORED_WITH`, `PUBLISHED_IN`, `AFFILIATED_WITH`, `HAS_TOPIC`, `RESOLVES_TO` (AuthorMention to Researcher), `DERIVED_FROM` (Work to DatasetSnapshot).
    - `SUPPORTED_BY` needs `TextChunk` nodes, which Phase 8 creates. It goes to Phase 8; state this.
  - **Defect in the Phase 6 export, fixed here:** `supportingWorkIds:String[]` on the coauthor edge. Neptune edge properties cannot hold arrays or set cardinality. Replace it with:
    - `supportingWorkIds:String`, the first `k` IDs in sorted order joined by `;`, with `k` from configuration;
    - `supportingWorkCount:Int`;
    - `evidencePointer:String`, the S3 key of the full supporting-work list for that edge.
  - **spark-engineer adds an exports-only job.** It reads an existing Phase 6 run's Parquet and writes the Gremlin CSV for every label above, without recomputing the graph. Requirements:
    - vertex properties declared `(single)`;
    - one `COAUTHORED_WITH` edge per pair per window, with a `window` property and the window in the edge ID;
    - researcher metrics on the `Researcher` vertex, one property per metric per window (for example `publicationCount_2023`), so runtime lookups need no extra table. No ResearcherMetricCache table; state why;
    - one `DatasetSnapshot` vertex per run, carrying `runId`, the input run IDs, the ER run ID and the cache sha256;
    - the semantic-summary JSONL of L9.

    It updates `load-manifest.json`, and the existing Phase 6 tests still pass.
  - **The loader (storage-engineer)** uses `neptunedata` `StartLoaderJob` from the graph bucket, in this order: vertices, then edges, each its own job. Settings:
    - `format=csv`, `updateSingleCardinalityProperties=TRUE`, `failOnError=TRUE`, `queueRequest=TRUE`;
    - `parallelism` from configuration, default `MEDIUM` for db.t4g.medium.

    It polls `GetLoaderJobStatus` with a bounded wait, and records load IDs, counts and errors in RunLedger.
  - **Run guard.** Before loading, the loader reads the `DatasetSnapshot` vertices. If one has a different `runId`, it refuses. Clearing the graph between experiments (a Neptune fast reset, or a new cluster) is a human action, documented in the cleanup procedure.
  - **Verification after the load.** Counts by label, from openCypher, equal the manifest. Then, for a seeded sample of `COAUTHORED_WITH` edges, both researchers have `AUTHORED` edges to every listed supporting work. This is the spec gate "traceable to supporting work evidence".
  - **`GraphReader` uses parameterized openCypher only.** Queries are constant text; values go only in the `parameters` field of `ExecuteOpenCypherQuery`. A test checks that no query text contains a caller value. Queries:
    - neighbors of a researcher in a window;
    - one coauthor edge with its evidence;
    - a bounded path between two researchers, at most `algorithms.bridge.maxPathLength` hops.
  - **Read-only credentials.** `GraphReader` has no write method. The api task role has only `neptune-db:ReadDataViaQuery` (Phase 12). The report confirms this against `infra/terraform/modules/neptune/main.tf`, read-only.
- **L7. DynamoDB.** The agent writes the access-pattern table (pattern, operation, key, index) and confirms or changes the keys Terraform assumed (Phase 12 `modules/dynamodb/variables.tf`):

  | Table | Keys | Write rule | TTL |
  |---|---|---|---|
  | RunLedger | `run_id` / `stage` (for example `spark#job3`, `load#neptune#edges`) | `attribute_not_exists` on start; status may move only from RUNNING to SUCCEEDED or FAILED | No |
  | EntityLinkCache | `mention_key` | Item carries `er_run_id`. A table holding a different ER run is refused, through a RunLedger record per load. | No |
  | QuerySession | `session_id` | — | `expires_at`: sessions are disposable |
  | EvidenceBundle | `query_id` / `bundle_id` | Written once (`attribute_not_exists`) | No: it is grading evidence |
  | ArtifactRegistry | `artifact_id` / `version`, GSI `by-run` | `attribute_not_exists`; same key with a different sha256 is refused | No |

  - Bulk loads use `BatchWriteItem` (25 items), retrying unprocessed items with backoff. Items are deterministic, so a reload writes identical content. The RunLedger record makes a second load of the same run a no-op unless `--reload` is given.
  - If any key differs from Terraform, the report gives the exact new `tables` value. infra-engineer changes only that default in wave 3. Phase 14 plans fresh anyway (I-14).
  - Phase 7 loads RunLedger, EntityLinkCache and ArtifactRegistry: the loader role may write only these (Phase 12 I-8 item 5). QuerySession and EvidenceBundle get adapters and tests only; the runtime writes them in Phases 9 and 10.
- **L8. Ordinary S3.**
  - Keys: `<purpose prefix>/run=<runId>/…`. A run's objects are immutable.
  - Writes use `If-None-Match: *`. If the key exists with the same sha256, the write is skipped. If it exists with a different sha256, the write is refused and counted.
  - Each object carries `sha256` and `source-ref` metadata.
  - Each loaded run gets a run manifest (files, sizes, sha256).
  - On AWS, EMR writes the Hadoop and Spark outputs directly. `ObjectStore` handles the manifests, the semantic text objects, the evidence lists of L6 and reports.
- **L9. S3 Vectors** (index creation is Terraform's; Phase 7 writes and queries).
  - **Vector key:** `<documentType>:<entityId>:<window>`. The text lives in the rag bucket at `textS3Uri`, with its sha256 in `textHash`.
  - **Before each batch, the adapter reads the existing keys (`GetVectors`):**
    - same `textHash` and `embeddingModel`: skip. This makes reloads free and avoids paying Voyage twice;
    - different text: recorded as a rejected vector ("key reused with different text"), unless `--replace` is given with a reason.
  - **Metadata** (filterable):
    - `documentType`, `runId`, `embeddingModel`;
    - `windowStartYear`, `windowEndYear`;
    - `researcherId`, `communityId`, `topicId`, `institutionId`, `workId`;
    - `year`, `venueId`, `source`;
    - `startResearcherId`, `endResearcherId`, `pathLength`.

    Non-filterable: `textS3Uri` and `textHash` (already set in Terraform). A validator rejects a vector before it is sent if:
    - its filterable metadata is over 2 KB;
    - it has more than 50 keys;
    - any value is over 256 characters;
    - its dimension is not 1024.
  - **Batches:** at most 500 vectors and 20 MiB per `PutVectors`. Retry throttling, 5xx and timeouts with exponential backoff and jitter, up to `retry.maxAttempts`. Anything else goes to `rejected-vectors.jsonl` with its reason, and is counted.
  - **`query`:** topK, a filter on filterable keys only (checked before sending), and returned metadata.
  - **Out of scope here:** embedding with Voyage, the embedding work queue and the vector count (A5) are Phase 8. Phase 7 gives the write path, with a fake embedding in tests.
  - **spark-engineer's semantic-unit JSONL** (L6) has one line per unit: `documentType`, `entityId`, `window`, the filter fields, and `fields`, the computed values a profile is built from (metrics, top coauthors, topics, institutions, representative work IDs and titles, path hops with supporting work IDs). It holds no rendered text: rag-engineer's templates render the text in Phase 8, as the spec assigns.
    - Units cover five document types, one per index. The fifth is topic and institution units (topic or institution, its researchers, communities and works per window).
    - domain-engineer changes `spark.summarySplit` to `researcher = 4000, community = 500, path = 500, work = 4000, topicInstitution = 1000`. The total stays 10,000 (A5).
    - Phase 6's own summary text stays as Phase 6 evidence. Nothing loads it.
- **L10. OpenSearch is not built.** It is optional, and nothing here needs hybrid search or a hot tier. Its cost does not fit the ceiling. The report says so in one line.
- **L11. Loader CLI.** `org.scholarchain.storage.LoadMain`:
  - `plan --manifest <uri>`: validates and prints what would be written per store, with counts, and writes nothing;
  - `load --manifest <uri> --stores s3,dynamodb,neptune [--fake <dir>] [--reload]`. Order:
    1. S3 evidence objects (the supporting-work lists of L6). The semantic text objects are written in Phase 8;
    2. ArtifactRegistry and EntityLinkCache;
    3. Neptune vertices, then edges;
    4. verification;
    5. RunLedger.

  `--fake` runs against file-backed fakes, so the whole path runs locally on real tier-main output. Vectors load in Phase 8. Packaging the loader into the loader task image is Phase 13.
- **L12. Tests:** the spec's list, on the fakes, plus:
  - the L6 array fix (no array or set property on any edge in the CSV);
  - the L6 run guard;
  - the L8 hash conflict;
  - the L9 metadata validator and key reuse;
  - the RunLedger status transitions;
  - the openCypher no-concatenation check.
- **L13. AWS integration suite.**
  - Tagged `AwsIntegration`, excluded from `sbt check`, enabled only when both `SCHOLARCHAIN_AWS_IT=1` and `AWS_PROFILE` are set.
  - Bounded: at most 20 items per store, under a run ID starting with `it-`. It removes only its own `it-` items.
  - The human runs it in Phase 14, after the apply (storage-engineer law 5). The agent writes the exact command in `Human-run AWS commands`.
- **L14. Service limits** (fetched 2026-11-19 from the AWS documentation; the agent reports these with their sources and marks anything else unverified):
  - S3 Vectors (`s3-vectors-limitations.html`):
    - 500 vectors and 20 MiB per `PutVectors`;
    - metadata: 40 KB per vector on classic indexes, 2 KB filterable, 50 keys, 10 non-filterable keys per index;
    - topK up to 10,000; dimension 1 to 4,096;
    - per index: 1,000 write requests per second and 2,500 vectors per second.
  - Neptune Gremlin CSV (`bulk-load-tutorial-format-gremlin.html`):
    - cardinality written `name:Type(single)`; the vertex default is `set`;
    - edge properties are always single, with no arrays;
    - rows with the same `~id` apply to one element.
  - Neptune loader (`load-api-reference-load.html`):
    - defaults: `updateSingleCardinalityProperties` FALSE, `failOnError` TRUE, `parallelism` HIGH, `queueRequest` FALSE, `mode` AUTO;
    - at most 64 queued jobs.
  - DynamoDB: 25 items per `BatchWriteItem`.
  - Unverified: openCypher `parameters` over HTTPS, and openCypher reading Gremlin-loaded data. The agent confirms both from the `neptunedata` SDK model and Neptune documentation, or marks them unverified.
- **L15. A8 holds.** No file under `modules/entity-resolution/**` changes. EntityLinkCache copies the Phase 5 assignments as they are.
- **L16. No AWS write and no cost in this phase.** Read-only `aws` inspection with `scholarchain-ro` only. Nothing is applied yet, so expect empty results.

## Waves
- **Wave 0 (parallel):**
  - **build-engineer:** the SDK (L3).
  - **domain-engineer:** the configuration (L4) and the `graphLabel` values and new enum cases (L6).
  - **spark-engineer:** the exports-only job and the edge fix (L6, L9). Then run it on the accepted Phase 6 tier-main run, and on the fixture.

  Gate: `sbt check`.
- **Wave 1, storage-engineer:** the ports, the fakes, the contract suite, and the S3 and DynamoDB adapters (L5, L7, L8). Gate: `sbt check`.
- **Wave 2, storage-engineer:** the Neptune loader and reader, the S3 Vectors adapter, and `LoadMain` (L6, L9, L11), with the L12 tests. Gate: `sbt check`.
- **Wave 3:**
  - **storage-engineer:** run `LoadMain plan`, then `load --fake` twice, on the tier-main export from wave 0. Report counts per store and label, rejects with reasons, verification results and time taken. The second load must write 0 new items.
  - **infra-engineer, only if L7 changed a key:** the `tables` default only. It runs `terraform fmt` and `validate`, with no plan and no apply.
- **Wave 4:** `sbt check`, then a **code-reviewer** pass on the whole Phase 7 change against HEAD. It checks:
  - the spec gate below, and L1 to L16;
  - no long text in vector metadata;
  - every write path is idempotent or refuses;
  - retries cover only transient errors;
  - Neptune queries are parameterized;
  - the reader cannot write;
  - no AWS call runs in `sbt check`.

  Save it as `review-report.md`.

Spec gate:
- Long text is not stuffed into vector metadata.
- Neptune graph identifiers match Spark output identifiers.
- COAUTHORED_WITH edges can be traced to supporting work evidence.
- DynamoDB keys support stated access patterns.
- Loaders are idempotent.
- AWS integration tests are bounded and separately enabled.
- The reviewer approves schema and failure-handling behavior.

## Rules
- Files change only through Write or Edit. scalafmt and `terraform fmt` on an agent's own files count as tools (P5-18, I-13).
- No AWS write, no Neptune load, no vector write, and no Voyage or Anthropic call.
- No change under `modules/entity-resolution/**` (A8).
- Commit nothing.

## Evidence
- Reports: `agent-report-<agent>-w<N>.md`.
- Diffs: `diff-<area>.patch`, against a pre-phase snapshot of `modules/storage`, `modules/spark`, `modules/core`, `build.sbt`, `project/` and, if touched, `infra/terraform/modules/dynamodb`.
- Logs: `logs/phase-07-validation.log`, with `sbt check`, `git status --short` and the wave-3 load logs. Keep the small outputs (plan output, counts, rejects, verification summary) for evidence.
- Stop at the human gate.

## Carried from the Phase 6 gate (2026-11-20)
- **Input run:** Phase 6 run r4, `modules/spark/target/w3-r4/out` (run ID `sc-run:v1:08187dc4…8231`, `spark-metrics-v1`). r1, r2 and r3 are superseded.
- **spark-engineer, together with the L6 export work:**
  - correct the README sentence in `modules/spark/README.md` that says the N1 invariant always reveals a cap mismatch. It *can* reveal one (Phase 6 gate, F3);
  - from now on, any change to a metric definition bumps `SparkVersions.Metric`, with a test that the run ID changes (F1). L6 changes exports only, so it does not bump the version unless a metric changes.
