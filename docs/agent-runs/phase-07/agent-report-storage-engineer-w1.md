STATUS: COMPLETE
OWNER: storage-engineer
WORK ORDER: docs/agent-runs/phase-07/prompt.md, wave 1 (L5, L7, L8): ports, fakes, contract suite, S3 and DynamoDB adapters.

FILES CREATED (all under /home/majorandres/scholarchain/modules/storage/):
- src/main/scala/org/scholarchain/storage/: Retry.scala, Items.scala, ObjectStore.scala, DynamoPorts.scala, Graph.scala, Vectors.scala
- src/main/scala/org/scholarchain/storage/fake/: ObjectStores.scala (InMemoryObjectStore, FileObjectStore), ItemTables.scala (InMemoryItemTable, FileItemTable, ItemJson), InMemoryVectorBackend.scala, InMemoryGraph.scala (Csv, InMemoryGraph, FakeGraphLoader)
- src/main/scala/org/scholarchain/storage/aws/: AwsClients.scala (clients, AwsErrors), S3ObjectStore.scala, DynamoItemTable.scala
- src/test/scala/org/scholarchain/storage/: TestSupport.scala, StoreHarness.scala, StoresContract.scala, StoresContractSuites.scala, AwsAdapterSpec.scala, RetryAndSerializationSpec.scala, VectorStoreSpec.scala, GraphAndFileFakeSpec.scala
- README.md (design note for wave 2)
- Logs in modules/storage/target/: red-1-no-if-none-match.log, red-2-ledger-condition-and-retry-all.log, red-3-write-once-and-vector-skip.log, tag-1-check-excludes-aws-it.log, tag-2-awsit-selected-with-env.log, tag-3-awsit-without-env.log, check-1.log
FILES MODIFIED: none outside the new tree. Nothing under modules/entity-resolution, build.sbt, project/ or the root README.md was touched. Nothing committed.

COMMANDS RUN: sbt storage/compile, storage/test (several runs), storage/scalafmt, storage/Test/scalafmt, storage/testOnly AwsAdapterSpec (red), storageAwsIt (twice), sbt check (full), javap on the neptunedata and s3vectors SDK jars (read-only), git status, grep, ls. No aws CLI call. No AWS call from any test.

TEST RESULTS:
- sbt check PASSED after my last source change: log check-1.log ends with "Test marker updated after 9 passing test tasks" and [success]. Per project: storage 106 of 106 (1 class-level ignore, the AWS suite), core 191, hadoop 212, entityResolutionKeys 57, others 201 and 191, sparkAnalytics 324. contractTests step: 42 passed, 1 ignored.
- Storage suites: InMemoryStoresContractSuite 21, FileBackedStoresContractSuite 21, AwsAdapterSpec 18, VectorStoreSpec 18, GraphAndFileFakeSpec 14, RetryAndSerializationSpec 14, AwsStoresContractSuite 0 run (skipped).
- Red evidence (mutations, then restored; logs above): removing If-None-Match fails the S3 request test; ignoring the ledger's expected status fails the ledger contract test (in-memory and file-backed); retrying every error fails 6 more tests; write-once always Unchanged fails the evidence bundle and artifact registry contracts; vector reload never skipping fails the idempotent-reload test. The first storage/test run also showed a real defect, now fixed: a malformed assignment line raised a ujson TraceException instead of MalformedItem.
- AwsIntegration tag (comma form `--exclude-tags=Aws,AwsIntegration`), verified with SCHOLARCHAIN_AWS_IT=1 and AWS_PROFILE=scholarchain-ro set, SCHOLARCHAIN_* names unset:
  - `sbt storage/test`: the AwsStoresContractSuite ran 0 tests, so the tag is excluded (tag-1 log).
  - `sbt storageAwsIt` with the env: the 21 AWS tests were selected and all other suites were filtered out. They failed at configuration load, before any client was built, so no AWS call was made (tag-2 log).
  - `sbt storageAwsIt` without the env: 0 tests run, all skipped (tag-3 log).
  So the alias and the comma form work. No BLOCKED-ON build-engineer.

VALIDATION RESULTS: Keys equal infra/terraform/modules/dynamodb/variables.tf and main.tf (read-only). Neptune read-only path (infra/.../neptune/main.tf) not checked in wave 1; that is wave 2. No test containers, no Docker (L5): the AWS adapters are tested through in-process stubs of the SDK client interfaces that inspect the built requests.

ASSUMPTIONS:
- Service limits not in L14 are not asserted: GetVectors key count per call is a parameter (default 100, unverified). The 20 MiB batch is checked by an estimate, and no test reaches it (the count limit binds first at 1024 floats).
- S3 409 ConditionalRequestConflict is classed transient, and BatchWriteItem having no conditions and rejecting repeated keys are from my knowledge of the services, not re-fetched this session (unverified).
- The SDK's own retries are turned off (AwsRetryStrategy.doNotRetry) so storage.retry.* is the only policy.
- Vector metadata size is the UTF-8 size of the compact JSON of the filterable map (my approximation of the service's 2 KB).

RISKS:
- The AWS adapters have only been run against stubs. The real services are first exercised by the human-run suite.
- AwsStoreHarness.cleanup deletes the S3 objects and DynamoDB items the IT wrote (L13 requires removing its own `it-` items). It refuses any key not starting `it-` (S3 key must contain `/run=it-`). Flagging against law 7. It exists only in test code, run by the human.
- A retried PutItem that did succeed server-side reads back as Exists. For RunLedger.start this shows AlreadyExists with identical content.
- Graph fake is in memory only, and Csv.rows reads a whole file as a string. A file-backed graph and a streaming reader are needed for the 2 GB export (wave 2/3). Vector fake is not file-backed (vectors load in Phase 8).
- The guard blocked two shell forms of mine (a grep containing `.key`, and `${!v}`); I reran in compliant forms.

MANUAL ACTION REQUIRED: the human runs the AWS integration suite in Phase 14 (below).
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: wave 2 (storage-engineer, fresh context): Neptune loader and reader, S3 Vectors backend, LoadMain; then wave 3.

Background tasks: I started `sbt check` and three foreground-then-backgrounded wait loops. All have completed (notifications received); none is running.

## Store schemas and keys (access-pattern table)
Same table as modules/storage/README.md. Keys match Terraform, so NO change to the `tables` value; infra-engineer changes nothing for L7.
| Table | Pattern | Operation | Key | Index |
|---|---|---|---|---|
| RunLedger | start a stage | PutItem, attribute_not_exists(run_id) | run_id (HASH) + stage (RANGE) | table |
| RunLedger | finish a stage | UpdateItem, attribute_exists AND status = RUNNING (to SUCCEEDED or FAILED only) | same | table |
| RunLedger | read a stage / all stages of a run | GetItem consistent / Query run_id | same | table |
| RunLedger | which ER run owns EntityLinkCache | record run_id `table#EntityLinkCache`, stage `er-run`, attribute er_run_id | same | table |
| EntityLinkCache | link of a mention / bulk load | GetItem / BatchWriteItem (25) | mention_key (HASH) | table |
| QuerySession | create / read / replace | PutItem attribute_not_exists / GetItem (reader also filters expires_at) / PutItem | session_id (HASH) | table, TTL expires_at (epoch s) |
| EvidenceBundle | write once / read / list by query | PutItem attribute_not_exists / GetItem / Query query_id | query_id (HASH) + bundle_id (RANGE) | table |
| ArtifactRegistry | register / read / artifacts of a run | PutItem attribute_not_exists (same key, other sha256 refused) / GetItem / Query | artifact_id (HASH) + version (RANGE); run_id (HASH) + artifact_id (RANGE) | table; GSI by-run (ALL) |
Item attributes: RunLedger `run_id, stage, status, started_at, [finished_at], [error]` plus `a#<name>` (S) and `c#<name>` (N). EntityLinkCache `mention_key, er_run_id, canonical_id, match_path, cluster_size, policy_version, record_json` (the assignment line verbatim, A8/L15). QuerySession `session_id, created_at, expires_at, payload`. EvidenceBundle `query_id, bundle_id, sha256, created_at, bundle_json` (sha256 must equal the JSON's). ArtifactRegistry `artifact_id, version, run_id, sha256, uri, size_bytes, source_ref`. TTL only on QuerySession.
Table names: cfg.storage.runLedgerTable etc. (`<tablePrefix>-<logical>`).
S3: key `<purpose prefix>/run=<runId with : as ->/<relative>`; purposes raw, curated, graph, semantic-context (rag bucket), artifacts, logs, reports, buckets from cfg.storage.buckets.*. Metadata `sha256`, `source-ref` (printable ASCII). Run manifest `run-manifest.json` (schemaVersion 1, runId, purpose, files sorted by path with bytes and sha256, no clock).
Vector metadata (port defined, adapter in wave 2): filterable documentType, runId, embeddingModel (required), windowStartYear, windowEndYear, year, pathLength (whole numbers), researcherId, communityId, topicId, institutionId, workId, venueId, source, startResearcherId, endResearcherId (text, at most 256 chars); non-filterable textS3Uri, textHash. Validator: dimension from cfg.embedding.dimension, at most 50 keys, filterable JSON at most 2048 bytes, key must start with `<documentType>:`.

## Idempotency and retry
- S3: PutObject with If-None-Match: *. On 412: same sha256 gives Skipped, different gives Conflict (counted, manifest refused), no overwrite. An object with no sha256 metadata is hashed.
- DynamoDB: conditional put/update as above; WriteOnce returns Written, Unchanged or Conflict(existing, attempted sha256). BatchWriteItem (cfg.storage.batch.dynamoWrite, max 25) has no conditions, so only deterministic items go through it, guarded by EntityLinkCacheGuard (refuses a different ER run; a reload after FAILED uses LedgerStages.attempt).
- Retry: storage.retry.* (maxAttempts, baseDelayMs, maxDelayMs; defaults 5, 200, 10000), exponential, equal jitter, injectable sleeper and jitter. Retried only: throttling, 5xx, RequestTimeout, API-call timeouts, IO errors, ConditionalRequestConflict, and BatchWriteItem unprocessed items. A batch with unprocessed items left after maxAttempts, or a non-transient error, returns RejectedItem entries with the reason. Failed conditions and 412 are outcomes, never retried.
- Vectors (BackedVectorStore): validate, read existing keys, skip on same textHash and model, reject different text or model unless replace has a reason, batch at most cfg.storage.batch.s3VectorsPut and 20 MiB, retry transient, reject the rest into rejected-vectors lines.

## Service limits
- From the work order (L14, AWS docs fetched 2026-11-19, not re-fetched): S3 Vectors 500 vectors and 20 MiB per PutVectors, 2 KB filterable metadata, 50 keys, topK up to 10,000, dimension 1 to 4,096; Neptune Gremlin CSV and loader defaults; DynamoDB 25 items per BatchWriteItem.
- Verified read-only from the SDK jars (javap, 2.59.0): ExecuteOpenCypherQueryRequest has `parameters()` as a String; StartLoaderJobRequest has format, failOnError, parallelism, updateSingleCardinalityProperties, queueRequest; GetVectorsRequest has keys, returnData, returnMetadata. That the Neptune service honours `parameters` over HTTPS and reads Gremlin-loaded data in openCypher is still unverified.
- Unverified: GetVectors keys per call, S3 409 handling, BatchWriteItem rejecting repeated keys, DynamoDB 400 KB item limit (not enforced).

## Human-run AWS commands
Phase 14, after the apply, with a write-capable profile chosen by the human, and the SCHOLARCHAIN_* variables (buckets, SCHOLARCHAIN_TABLE_PREFIX, SCHOLARCHAIN_AWS_REGION, etc.) set from the deployed environment:
`SCHOLARCHAIN_AWS_IT=1 AWS_PROFILE=<human profile> sbt storageAwsIt`
Bounded: 21 tests, a few items per store, all IDs start `it-`, bucket = buckets.reports, objects under `reports/run=it-.../`. The harness deletes only what it wrote. Residual cleanup if a run is killed: items in the five tables whose hash key starts `it-` and objects under `reports/run=it-` in the reports bucket (QuerySession items also expire by TTL). Expected: 21 passed. Eventual consistency on the by-run GSI is waited out for up to 5 seconds.

## What wave 2 needs
See "For wave 2" in /home/majorandres/scholarchain/modules/storage/README.md: neptunedata client with endpointOverride and SDK retries off; constant-text openCypher templates (label allowlist GraphLabels, one template per hop count up to algorithms.bridge.maxPathLength) and the no-concatenation test; S3 Vectors backend implementing VectorIndexBackend; LoadMain with the L1 manifest checks, gz assignment reader and evidence shard upload; streaming CSV reader and file-backed graph fake; vector and graph contracts added to StoresContract. Also confirm the Neptune read-only role in infra/terraform/modules/neptune/main.tf.
