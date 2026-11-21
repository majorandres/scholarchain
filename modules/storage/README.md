# storage

Ports, fakes, AWS adapters and loaders for the four stores. Phase 7, waves 1 and 2. Scala 3, depends on `core`
only. Code is in `org.scholarchain.storage` (ports, logic, `LoadMain`), `.fake` (in-memory and file-backed
fakes) and `.aws` (SDK adapters).

## What exists

| Port | File | Fake | AWS adapter |
|---|---|---|---|
| `ObjectStore` (+ `RunObjectWriter`, `ObjectRunManifest`) | `ObjectStore.scala` | `InMemoryObjectStore`, `FileObjectStore` | `S3ObjectStore` |
| `RunLedger`, `EntityLinkCache`, `QuerySessions`, `EvidenceBundles`, `ArtifactRegistry` | `DynamoPorts.scala` | `InMemoryItemTable`, `FileBackedItemTable` under the ports | `DynamoItemTable` under the ports |
| `VectorStore` (+ `BackedVectorStore`, `VectorValidator`, `VectorIndexBackend`) | `Vectors.scala` | `InMemoryVectorBackend` | `S3VectorsBackend`, `S3VectorsStore.create` |
| `GraphLoader` | `Graph.scala` | `FakeGraphLoader` over `InMemoryGraph` (fixtures), `FileGraph.loader` (the real export) | `NeptuneBulkLoader` |
| `GraphReader` (read only) | `Graph.scala` | `InMemoryGraph`, `FileGraph.reader` | `CypherGraphReader` over `NeptuneCypherExecutor`, texts in `CypherTemplates` |

Design rule: the logic of a port is written once, over a small low-level interface, so the fake and the AWS
adapter cannot drift: the five DynamoDB ports are `Table*` classes over `ItemTable`; `BackedVectorStore` holds
validation, skip, reject, batching and retry over `VectorIndexBackend`; `CypherGraphReader` holds the queries
over `CypherExecutor`; the Gremlin CSV rules (`GremlinCsv`) are shared by both graph fakes.

Loaders: `LoadMain` (`plan`, `load`), `LoadService` (the stages), `LoadManifest` and `LoadManifestCheck` (L1),
`NeptuneLoadRunner` (jobs, polling, the run guard), `GraphVerifier` (the spec gate), `SemanticUnit` (L9 units to
vector keys and metadata).

## Loader command (phase-07 L11)

```text
sbt "storage/runMain org.scholarchain.storage.LoadMain plan --manifest <path|file://|s3://...>/load-manifest.json [--er <dir>]"
sbt "storage/runMain org.scholarchain.storage.LoadMain load --manifest <...> --stores s3,dynamodb,neptune --fake <dir> [--reload] [--er <dir>] [--sample N] [--seed N]"
```

Memory: run the real export with `sbt -J-Xmx4g` (the sbt default heap is about 1 GiB). The file-backed graph keeps
1.2 M vertex IDs and 4.7 M edge hashes, which the author estimates at a few hundred MB (an estimate, not measured on
the real export yet), plus the index of the EntityLinkCache table file.

- `plan` checks `schemaVersion == 2`, that only CSV and JSONL files under `export/` are listed, then streams every
  file and compares its rows, bytes and sha256 with the manifest. It prints per store what would be written and
  writes nothing (it opens no store). Exit 2 on any problem.
- `load` runs, in this order, stopping at the first failed stage: (1) S3 evidence objects, (2) ArtifactRegistry,
  then EntityLinkCache, (3) Neptune vertices, then edges, (4) verification, (5) a `load#run` ledger record. A
  second load of the same run skips every stage whose ledger record is SUCCEEDED and writes nothing. A stage whose
  record is FAILED or RUNNING is refused until `--reload`, which redoes every requested stage under
  `#attemptN` ledger stages (every write is idempotent).
- `--fake <dir>` keeps objects under `<dir>/objects/<bucket>/`, tables under `<dir>/tables/*.jsonl`, and the graph
  state in `<dir>/graph/jobs.jsonl`. The graph loads straight from the export directory (`file://` sources). Bucket
  and table names are placeholders (`LoadMain.FakeEnv`); real `SCHOLARCHAIN_*` variables override them.
- Without `--fake` it uses the AWS adapters with the default credential chain: a human step (the loader role writes).
- Exit codes: 0 ok or nothing to do, 1 a stage failed or was refused, 2 bad arguments or an invalid manifest.

Ledger stages per run: `load#s3#evidence`, `load#dynamodb#artifacts`, `load#dynamodb#entity-links`,
`load#neptune#vertices`, `load#neptune#edges`, `load#neptune#verify`, `load#run`. The ER guard record is
`run_id = table#EntityLinkCache`, `stage = er-run`.

Repair 01 (wave R1) rules of the loader:

- The loader's manifest is `<graph prefix>run=<id>/loader-run-manifest.json`, never Spark's `run-manifest.json`. A
  conflict on it fails the stage. Prefixes come from `storage.prefixes.graph` and `.reports` (a trailing `/` is
  handled once, in `ObjectKeys.purposeSegment`).
- Only the latest attempt of a stage decides: SUCCEEDED skips, FAILED or RUNNING is REFUSED (use `--reload`). The
  ledger is read with one page of `storage.load.ledgerPageSize`; more records than that refuses the stage.
- A manifest with `allInvariantsHold` not `true`, or a non-zero `invariantFailures` value, is refused by `plan` and
  `load`. Before each `StartLoaderJob` the files under the prefix must equal the manifest's files by name and size.
- The ledger stage is created before `StartLoaderJob` and carries the loader run ID (`loadMainId`); the Neptune load
  ID is added when the stage ends. A start that finds another loader's record refuses the stage, a finish that does
  not move a RUNNING record fails it.
- Rejected entity links: at most `storage.load.rejectListCap` lines, then `{"truncated":true,"omitted":N}`, in
  `<reports prefix>run=<id>/rejected-entity-links-<stage>.jsonl` (create-only, never read first). Any reject fails
  the stage and the ER guard. Chunks of `storage.load.entityLinkChunkSize`; verification sample
  `storage.load.verifySample`; `GetVectors` batch `storage.batch.getVectors`.
- `mention_key` also holds work entities (r4: 888,493 mentions plus 180,817 works). The name is fixed by Terraform.

## Neptune (phase-07 L6)

- Order and settings: a vertices job, then an edges job, each its own `StartLoaderJob`: `format=csv`,
  `mode=AUTO`, `failOnError=TRUE`, `updateSingleCardinalityProperties=TRUE`, `queueRequest=TRUE`,
  `parallelism = storage.neptune.loaderParallelism` (default `MEDIUM`), `iamRoleArn = storage.neptuneLoadRoleArn`,
  `s3BucketRegion = storage.region`, `source = s3://<graph bucket>/graph/run=<id>/export/neptune/{vertices,edges}/`.
  Polls `GetLoaderJobStatus` (`details`, `errors`) every `pollIntervalSeconds` up to `loadTimeoutSeconds`. On a
  timeout the stage is FAILED with the load ID and nothing is cancelled (a human decision).
- Client: `NeptunedataClient` with `endpointOverride("https://<neptuneEndpoint>:<neptunePort>")`, the URL-connection
  HTTP client, SDK retries off. Only `storage.retry.*` retries. `StartLoaderJob` is not idempotent, so only
  throttling is retried; a timeout or IO error is returned (the job may have started).
- Run guard: before loading, `DatasetSnapshot.runId` of every snapshot vertex must equal the run. Otherwise the
  load is refused and recorded FAILED in the ledger. Clearing the graph is a human action.
- Verification: counts by label equal the manifest's rows, then a seeded reservoir sample of `COAUTHORED_WITH`
  edges (default 200, seed from the run ID) is traced: the edge exists, endpoints, window, `supportingWorkCount`,
  the inline sorted prefix and `evidencePointer` equal the evidence record, and both researchers have `AUTHORED`
  edges to every supporting work of the record.
- `GraphReader` has no write method, every query is a constant text from `CypherTemplates`, and caller values go
  only in the `parameters` JSON. A label or hop count cannot be a parameter, so labels come from the core
  `graphLabel` allowlist and there is one constant text per hop count `1..algorithms.bridge.maxPathLength`. Each
  text is an explicit chain of exactly h `COAUTHORED_WITH` relationships with `window` tested on every one, and
  `boundedPath` runs hop counts 1, 2, ... k and stops at the first answer (no `*1..k`, no `ORDER BY length(p)`).
- Unresolved mentions have no AuthorMention vertex: a `COAUTHORED_WITH` endpoint can be an `sc-mention:` ID, which
  is a `Researcher` vertex. `SUPPORTED_BY` needs `TextChunk` nodes and comes in Phase 8.
- The file-backed graph (`FileGraph`) refuses what Neptune would (arrays and cardinalities on edges, ragged rows,
  wrong types, missing endpoints, a `~id` reused with another label or endpoints) and what the project requires
  (vertex properties without `(single)`). A failed job changes nothing (stricter than Neptune, which may keep rows
  committed before the error: unverified). Edge IDs are held as 64-bit hashes.

## S3 Vectors (phase-07 L9)

- Key `<documentType>:<entityId>:<window>`; text in the rag bucket at `textS3Uri`, hash in `textHash` (both
  non-filterable); `embeddingModel` in the filterable metadata.
- Filterable metadata: `documentType, runId, embeddingModel, windowStartYear, windowEndYear, researcherId,
  communityId, topicId, institutionId, workId, year, venueId, source, startResearcherId, endResearcherId,
  pathLength`. `source` is a JSON array in the units and is stored as one string, the sorted distinct names joined
  by `,` (the service's rules for list values are unverified here).
- Validator before sending: filterable JSON at most 2 KB, at most 50 keys, each value at most 256 characters,
  dimension equal to `embedding.dimension`. The deployed dimension is 1024 (Terraform `dimension`, decision T9); the
  validator takes the configured value, and `S3VectorsBackend.preflight` compares every deployed index with it
  (`GetIndex`: dimension, float32, non-filterable keys `textS3Uri` and `textHash`).
- Before each batch `GetVectors` reads the existing keys (`storage.batch.getVectors`, default 100, validated 1..100; the service limit is unverified): same `textHash` and
  `embeddingModel` skips, other text is rejected ("key reused with different text") unless a replace reason is
  given. Batches of at most `storage.batch.s3VectorsPut` (500) vectors and 20 MiB. Throttling, 5xx and timeouts
  are retried with exponential backoff and jitter; the rest goes to the rejected list
  (`RejectedVector.toJsonLine` is one line of `rejected-vectors.jsonl`). Vectors load in Phase 8.

## Contract suite

`StoresContract` is one body of tests: object store, ledger, the five table ports, graph (load, reads, spec gate,
run guard, missing endpoint) and vectors (put, skip, reuse, replace, query, validator). It runs as
`InMemoryStoresContractSuite` and `FileBackedStoresContractSuite` in `sbt check`, and as `AwsStoresContractSuite`
under the integration profile: tag `AwsIntegration`, excluded from `sbt check`, skipped unless both
`SCHOLARCHAIN_AWS_IT=1` and `AWS_PROFILE` are set. Every ID starts with `it-`, at most 20 items per store, and the
harness removes only its own items (it refuses any other key). Human command: `sbt storageAwsIt`. The Neptune
cleanup (a parameterized `DETACH DELETE` on `runId`) lives only in the test class.

No test containers and no Docker. The AWS adapters are tested without network by in-process stubs of the SDK
client interfaces (`AwsAdapterSpec`, `CypherReaderSpec`, `NeptuneLoaderSpec`, `S3VectorsAdapterSpec`).

## DynamoDB access patterns and keys

| Table | Pattern | Operation | Key | Index |
|---|---|---|---|---|
| RunLedger | start a stage of a run | PutItem, `attribute_not_exists(run_id)` | `run_id` (HASH) + `stage` (RANGE) | table |
| RunLedger | finish a stage | UpdateItem, `attribute_exists(run_id) AND status = RUNNING` | same | table |
| RunLedger | read one stage | GetItem, consistent | same | table |
| RunLedger | all stages of a run | Query `run_id = :r` | `run_id` | table |
| RunLedger | which ER run owns EntityLinkCache | GetItem / PutItem on `run_id = table#EntityLinkCache`, `stage = er-run` | same | table |
| EntityLinkCache | link of one mention | GetItem | `mention_key` (HASH) | table |
| EntityLinkCache | bulk load of an ER run | BatchWriteItem (25), deterministic items | `mention_key` | table |
| QuerySession | create a session | PutItem, `attribute_not_exists(session_id)` | `session_id` (HASH) | table, TTL `expires_at` (epoch seconds) |
| QuerySession | read / replace a session | GetItem (reader also checks `expires_at`) / PutItem | `session_id` | table |
| EvidenceBundle | write a bundle | PutItem, `attribute_not_exists(query_id)`, never replaced | `query_id` (HASH) + `bundle_id` (RANGE) | table |
| EvidenceBundle | read one bundle / all bundles of a query | GetItem / Query `query_id = :q` | same | table |
| ArtifactRegistry | register an artifact version | PutItem, `attribute_not_exists(artifact_id)`, same key with another sha256 is refused | `artifact_id` (HASH) + `version` (RANGE) | table |
| ArtifactRegistry | artifacts of a run | Query `run_id = :r` | `run_id` (HASH) + `artifact_id` (RANGE) | GSI `by-run`, projection ALL |

These equal the defaults of `infra/terraform/modules/dynamodb/variables.tf`. No key changes, so
infra-engineer changes nothing. `AwsAdapterSpec` and `RetryAndSerializationSpec` pin the schemas.

Item layouts: RunLedger has `run_id, stage, status, started_at, [finished_at], [error]`, and free-form
`a#<name>` (string) and `c#<name>` (number) attributes. EntityLinkCache has
`mention_key, er_run_id, canonical_id, match_path, cluster_size, policy_version, record_json`
(`record_json` is the Phase 5 assignment line, verbatim). QuerySession has
`session_id, created_at, expires_at, payload`. EvidenceBundle has
`query_id, bundle_id, sha256, created_at, bundle_json`. ArtifactRegistry has
`artifact_id, version, run_id, sha256, uri, size_bytes, source_ref`. The loader registers one artifact per
manifest file (`artifact_id` = the path relative to the run root, `version` = the run ID) and one for
`load-manifest.json`.

## Retry policy

One policy (`RetryPolicy`, from `storage.retry.*`): exponential backoff from `baseDelayMs`, capped at
`maxDelayMs`, equal jitter, at most `maxAttempts` attempts. The SDK's own retries are switched off in
`AwsClients`, so attempts are not multiplied. Retried: throttling, 5xx, `RequestTimeout`, API-call
timeouts, IO errors, and BatchWriteItem unprocessed items. Everything else is returned as an outcome
(a failed condition, a 412) or rejected with its reason, never retried. Exception: `StartLoaderJob` retries
throttling only.

## Idempotency

- S3: `If-None-Match: *`. A 412 reads the existing `sha256` metadata (or hashes the body when an
  object has none): same is `Skipped`, different is `Conflict` (counted, run manifest refused).
- DynamoDB: conditional puts and updates as in the table. BatchWriteItem cannot carry a condition,
  so bulk loads write deterministic items, and the table-level guard is `EntityLinkCacheGuard`.
- Neptune: stable IDs from Spark; the same CSV again changes nothing; the run guard refuses another run.
- S3 Vectors: `BackedVectorStore` reads existing keys first. Same `textHash` and `embeddingModel`
  is skipped. Different text or model is rejected unless `replace` has a reason.
- The loader: a RunLedger record per stage (`attribute_not_exists` on start, RUNNING to SUCCEEDED or FAILED only).
