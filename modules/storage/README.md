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
sbt "storage/runMain org.scholarchain.storage.LoadMain load --manifest <...> --stores s3,dynamodb,neptune --fake <dir> [--reload] [--skip-entity-links] [--er <dir>] [--sample N] [--seed N]"
```

Memory: run the real export with `sbt -J-Xmx4g` (the sbt default heap is about 1 GiB). The file-backed graph keeps
1.2 M vertex IDs and 4.7 M edge hashes, which the author estimates at a few hundred MB (an estimate, not measured on
the real export yet), plus the index of the EntityLinkCache table file.

- `plan` checks `schemaVersion == 2`, that only CSV and JSONL files under `export/` are listed, then streams every
  file and compares its rows, bytes and sha256 with the manifest. It prints per store what would be written and
  writes nothing (it opens no store). Exit 2 on any problem. On a LOCAL manifest it needs no `SCHOLARCHAIN_*`
  variable at all (G11, phase 13): the `--fake` placeholders fill what the environment lacks, and a variable
  that is set still wins (a malformed one is refused). On an `s3://` manifest it needs the full environment, as
  `load` does, because it opens the AWS object store. `plan-chunks` and `load` always need the environment (or
  `--fake`).
- `load` runs, in this order, stopping at the first failed stage: (1) S3 evidence objects, (2) ArtifactRegistry,
  then EntityLinkCache, (3) Neptune vertices, then edges, (4) verification, (5) a `load#run` ledger record. A
  second load of the same run skips every stage whose ledger record is SUCCEEDED and writes nothing. A stage whose
  record is FAILED or RUNNING is refused until `--reload`, which redoes every requested stage under
  `#attemptN` ledger stages (every write is idempotent).
- `load --skip-entity-links` (phase-15 W2-S1, opt-in) turns off the EntityLinkCache stage
  (`load#dynamodb#entity-links`) so a run whose ER run differs from the one the table holds can still load its
  artifacts and graph. The stage prints `SKIPPED-BY-FLAG` and counts as ok. The EntityLinkCache table, its ER
  guard row and the cache port are neither read nor written, and the stage gets no ledger record (a SUCCEEDED
  record would make a later load without the flag skip it). The `load#run` record gets the attributes
  `skipEntityLinks=true` and `skipEntityLinksFlag=--skip-entity-links` whenever the flag is set (the operator's
  request; written only if some stage loaded or failed). `skippedStage=load#dynamodb#entity-links` and the count
  `stagesSkippedByFlag` (the number of SKIPPED-BY-FLAG stage results) are written only when the stage was actually
  reached and skipped; if s3 evidence or artifacts failed first, both are absent. The
  flag is refused (exit 2) when `--stores` lacks `dynamodb`, and on `load-chunks`. `--reload` applies to the other
  stages. `--er` is ignored with the flag. Without the flag nothing changes.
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
- The ledger stage is created before `StartLoaderJob` and carries the loader run ID (`loadMainId`). The Neptune load
  ID is added to the RUNNING record the moment `StartLoaderJob` returns (`RunLedger.annotate`, a conditional update
  on `status = RUNNING`; G15), so a stage that is cut off still names its job. If the ID cannot be recorded, the job
  is not awaited and the stage message carries the ID. A start that finds another loader's record refuses the stage,
  a finish that does not move a RUNNING record fails it.
- `--reload` is refused for a Neptune job stage while the latest attempt (RUNNING or FAILED) has a recorded
  Neptune load ID whose job is queued or in progress, or cannot be asked (G15, fail closed). A bounded wait or a
  failed status call closes the stage FAILED while the job may live on, so FAILED is checked too. A job that
  Neptune reports finished does not block. A RUNNING attempt with no load ID (cut off before the ID was recorded)
  cannot be checked, so it is refused as well. That is a human decision: check the Neptune loader status (for
  example `aws neptunedata list-loader-jobs --profile scholarchain-ro`), and when no job is queued or in
  progress run again with `--reload --confirm-no-neptune-job` (also on `load-chunks`). The flag lifts exactly two
  refusals (decision K32): (a) a RUNNING attempt with no load ID, and (b) a not-Succeeded attempt with a recorded
  load ID, ONLY when Neptune answers that the load ID is unknown (`BulkLoadIdNotFoundException`, HTTP 404, for
  example because the job ran on a cluster that no longer exists). Decision K33: a fresh cluster actually answers
  HTTP 400, so the same applies to a `NeptunedataException` with status 400, error code `InvalidParameterException`
  or `BadRequestException`, and a message containing exactly `The load with id = <this load ID> does not exist`
  (another load ID, other text, another status or error code do not match). The "GetLoaderJobStatus failed" refusal
  text now carries the exception class, and for AWS errors the HTTP status and error code. Every other status failure (timeout, network or
  IO error, access denied, throttling, any other error) and a Queued or InProgress answer still refuse, with the
  flag too. Without the flag everything refuses; the not-found refusal names the flag. No record is deleted. The
  `LOAD_*` status strings Neptune returns are as the author knows them (unverified here).
- The ER guard record (`table#EntityLinkCache` / `er-run`) follows the LATEST load: a first load moves it from
  RUNNING, a reload moves it from SUCCEEDED or FAILED to the new result (`RunLedger.restate`, conditional on the
  status that was read; the old error is cleared). `er_run_id` never changes. A guard that cannot be updated is
  printed as a WARNING, never dropped.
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
  is a `Researcher` vertex. `SUPPORTED_BY` needs `TextChunk` nodes and is written by the Phase 8 embedding run (below).
- The file-backed graph (`FileGraph`) refuses what Neptune would (arrays and cardinalities on edges, ragged rows,
  wrong types, missing endpoints, a `~id` reused with another label or endpoints) and what the project requires
  (vertex properties without `(single)`). A failed job changes nothing (stricter than Neptune, which may keep rows
  committed before the error: unverified). Edge IDs are held as 64-bit hashes.

## S3 Vectors (phase-07 L9)

- Key `<documentType>:<entityId>:<window>`; text in the rag bucket at `textS3Uri`, hash in `textHash` (both
  non-filterable); `embeddingModel` in the filterable metadata.
- Filterable metadata: `documentType, runId, embeddingModel, windowStartYear, windowEndYear, researcherId,
  communityId, topicId, institutionId, workId, year, venueId, source, startResearcherId, endResearcherId,
  pathLength, templateVersion` (`templateVersion` is new in Phase 8, D3; the queue requires it, Phase 7
  vectors have none). `source` is a JSON array in the units and is stored as one string, the sorted distinct names joined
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

## Phase 8: embedding queue, vector fakes, TextChunk (wave 1, storage part)

`rag` depends on `storage`, so everything rag-specific reaches the queue through interfaces or function
parameters: `EmbeddingPort` (the provider) and `EmbeddingQueue.Renderer` (templates). Storage has no Voyage, no
Anthropic and no network code.

### EmbeddingPort (`Embedding.scala`)

```scala
trait EmbeddingPort {
  def embed(texts: Seq[String], inputType: InputType): Either[EmbeddingFailure, EmbeddingResult]
}
final case class EmbeddingResult(vectors: IndexedSeq[IndexedSeq[Float]], modelVersion: String,
                                 tokens: Long, attempts: Int)
sealed trait EmbeddingFailure { httpStatus: Option[Int]; attempts: Int; reason: String; isTransient: Boolean }
EmbeddingFailure.Transient(httpStatus, attempts, reason, billedTokens = 0)   // 429, 5xx, timeout, I/O after the port's retries
EmbeddingFailure.Permanent(httpStatus, attempts, reason, billedTokens = 0)   // other 4xx, count or dimension mismatch
EmbeddingFailure.TokenCapReached(billed, cap)   // the port refused to send: a token-cap stop, not a call, not a failure
```

`billedTokens` is what the provider billed for a failed call (a 2xx answer the port could not use). The queue adds
it to the token cap and to `EmbedCounts.unusableTokens` (ledger count `unusableTokens`; `tokens + unusableTokens` is
the total billed). `TokenCapReached` makes the queue record the stop reason `token cap reached: <billed> of <cap>
billed tokens`, count the batch's units `notReached`, and take the refused call back out of `calls` (V-H17).

Vectors are in input order. `modelVersion` is the one-string version (`voyage-4-lite@1024:float:v1`); the queue
refuses vectors whose version is not `embedding.modelVersion`. `tokens` is Voyage's `usage.total_tokens`.
`attempts` is the HTTP attempts made (1 = no retry); the ledger records `attempts - 1` as `retries`. The port
does its own retries with `storage.retry.*` (D1), and is called from up to `embedding.maxConcurrency` threads, so
it must be thread-safe. A failure never carries request text: `reason` is a short fixed phrase. An exception
from `embed` is treated as a permanent failure with one attempt, and its message is never recorded.
`FakeEmbeddingPort` (`fake/`) counts calls, texts and the peak number of concurrent calls, gives deterministic
vectors (from the text's SHA-256), and can be told to fail or answer wrongly (`failWhen`, `answerWith`,
`respond`).

### Read before embedding (D2)

`VectorStore.getMetadata(index, keys)` returns the existing metadata for keys. It is implemented once in
`BackedVectorStore` over `backend.getVectors`, in batches of `storage.batch.getVectors`, with the store's retry. A
failure that the retries do not clear is thrown, never read as "absent". The put-time skip/reject check is
unchanged and stays as the second line of defence. `templateVersion` is a filterable text key (D3), required by
the queue, not by `VectorValidator` (Phase 7 vectors have none).

### Units with their fields (D7)

`SemanticUnit.parseRecord(line)` gives a `SemanticUnitRecord(unit, runId, graphVersion, metricVersion, fields,
source)`; `fields` is the unit's `fields` object (empty when absent). `SemanticUnit.parse` is unchanged.
`SemanticUnitReader.stream(files, uri)(consume)` reads a `semantic-units/` directory (its `.jsonl` files in name
order) or one `.jsonl` file, line by line, never whole. A malformed line reaches the consumer as
`BadUnitLine(file, lineNo, reason)` and ends in the reject file with the key `<file>:<lineNo>`.

### The queue: manifest-driven, no SQS

SQS is not used. One bounded batch job (at most 10,000 units, A5) needs no message queue: the units file is the
queue, RunLedger holds the state, and the vector store is the authority on what is already done. Entry point:

```scala
new EmbeddingQueue(cfg, objects, files, vectors, ledger, port, render, log = _ => (), owner = uuid)
  .run(EmbedOptions(runId, unitsUri, maxConsecutiveFailures = cfg.embedding.maxConsecutiveFailures, writeChunkManifest = true, maxUnits = Some(2000))): EmbedOutcome
type Renderer = SemanticUnitRecord => Either[String, RenderedUnit]
final case class RenderedUnit(text: String, templateVersion: String, supportIds: List[String])
```

Per batch of `embedding.batchSize` units of one index (units are grouped by document type, then by index):

1. Render (rag). `Left(reason)`, an exception, an empty text or a blank `templateVersion` rejects the unit. A unit
   whose `runId` is not the run's is rejected. A repeated key in the input is rejected (same text or different).
2. `textHash` = sha256 of the UTF-8 text (`ContentHash`).
3. `vectors.getMetadata` for the keys. Same `textHash` and same `embeddingModel`: skipped, no `EmbeddingPort`
   call. The key exists with other text: rejected ("key reused with different text"), never overwritten and not
   embedded. Other model: rejected ("key reused with a different embedding model"). The queue has no replace path.
4. The metadata of a new vector is validated BEFORE embedding (the same `VectorValidator`), so an invalid unit
   costs no tokens and leaves no orphan text object. The store checks again at put.
5. Embed the rest (`InputType.Document`). Count and model version of the answer are checked.
6. Text objects first: `ObjectPurpose.SemanticContext`, bucket `storage.buckets.rag`, key
   `semantic-context/run=<runId>/<index>/<sha256 of the vector key>.txt`, create-only `putIfAbsent`. A 412 with
   the same sha256 is skipped, a different one is a conflict and rejects the unit.
7. Then the vectors: `textS3Uri`, `textHash`, `embeddingModel` (= `embedding.modelVersion`), `templateVersion`,
   `runId`, and the unit's filterable fields.

Limits. At most `embedding.maxConcurrency` embedding calls run at once (a group of that many batches is
prepared, embedded in parallel, then committed in order). The hard cap `embedding.maxTokensPerRun` is checked
before each call: once the tokens used reach it, no further call is made and the reason is recorded. Calls
already in flight finish, so the tokens can pass the cap by at most one call per concurrent slot. The run also
stops embedding after `maxConsecutiveFailures` failures in a row (a wrong key would fail every batch). A failure
is a failed embedding call, or a vector lookup, text write or vector put that still failed after its retries.
The value is the configuration key `embedding.maxConsecutiveFailures` (default 3 in core); `EmbedOptions` has no
default, so the caller (rag's `EmbedMain`) passes it. The failures are applied to the in-a-row count in BATCH
ORDER, in `commit` (the lookup, then the embedding call, then the store writes), so with
`embedding.maxConcurrency = 2` a success in a later batch cannot erase an earlier failure, and a failure of a later
batch cannot be erased by an earlier success (V-H17). After a stop, a group of batches that starts later is not
rendered, not looked up in the vector store and gets no ledger stage: its units are counted `notReached` in the
run totals, with no S3 Vectors, Voyage or ledger call. (The batches of the group in which the stop happens were
already looked up.) A stop therefore cannot turn into a later lookup failure.

The unit cap (phase-15 L4, `EmbedOptions.maxUnits`, `None` = no cap). At most `maxUnits` units are handed to the
embedding port in the whole run, in input order (batches in the order they fill, file order inside a batch). It is
checked before a request is built: the batch that would pass the cap is trimmed to what is left, so a batch can
never overshoot, and `Some(0)` makes no call. Units skipped as already embedded do not count (no Voyage spend);
units that were sent and failed do count. The units past the cap are `notReached` and the run stops with the
reason `unit cap reached: maxUnits=N units sent to the embedding port`. A run stopped by the unit cap and by
nothing else is OK: `EmbedOutcome.ok` is true, exit code 0, `embed#run` SUCCEEDED, with `stopReason` "unit cap
reached ...", `notReached > 0`, `unitCapOnly = true` and the attribute `maxUnits`. A run stopped by the cap that
also crossed the token cap (even after the unit cap stopped it), hit the failure limit, had a failed batch or a
problem is not ok (exit 1). Later reasons are in `EmbedOutcome.furtherStops` and the run stage attribute
`furtherStops`. Capped runs resume: the next run skips what exists and embeds the units that were not reached.

The one rule for rejects and failures (V-H17). A REJECT is a data problem with the unit: a bad line, a refused
render, an invalid vector, a reused key, a duplicate key, a text conflict. It is counted in `rejected` and listed in
the reject file. A FAILURE is a problem of a service or a store: an embedding call, a vector lookup, a text write or
a vector put that still failed after its retries. The operation is counted in `failures` (one per operation), the
units it hit in `failedUnits`, and the reason is in the ledger error text. A failed unit is never `rejected` and is
never in the reject file, so the run is not ok and exits 1. A rerun embeds it, because nothing of it was stored.

Accounting. Every input unit ends in exactly one of `written`, `skipped`, `rejected`, `failedUnits` or `notReached`
(`units == written + skipped + rejected + failedUnits + notReached`, checked at the end of the run). `EmbedCounts`
also has `rendered, embedded, tokens, unusableTokens, retries, failures, textsWritten, textsSkipped, calls`. A
malformed line counts as one unit, rejected, under the pseudo-index `(malformed)`.

RunLedger. `run_id` is the Spark run ID. One stage per batch, `embed#<index>#<batchNo>` (5 digits, for example
`embed#researcher-profile-v1#00001`), counts `units, rendered, skipped, embedded, written, rejected, notReached,
tokens, retries, failures, textsWritten, textsSkipped, calls, failedUnits, unusableTokens` (`calls` is the
embedding, that is Voyage, call count of the batch or run), attributes `index, batchNo, embeddingModel,
templateVersions, loadMainId` (the queue's owner ID). A batch is SUCCEEDED when `failures` is 0 and any
`notReached` is caused by the unit cap alone (unit-level rejects are counts and file lines, not failures), else
FAILED with a safe error text. The cap cause is fixed when the batch is dispatched, so the status does not depend
on later events; a capped batch carries the note "N unit(s) not reached by the unit cap". The run summary
is `embed#run` with the same counts plus `batches` (input batches of up to `embedding.batchSize` units of one
index, counted whether skipped or not; not the call count, which is `calls`), and the attributes `embeddingModel, maxTokensPerRun, batchSize,
maxConcurrency` and, when set, `maxUnits` (also on the RUNNING start record and on the abort path),
`stopReason`, `furtherStops`, `rejectedUri`, `chunkManifest`. It is FAILED when the run was stopped by anything
other than the unit cap alone, had a failure, or could not write its outputs.

Resume and repeat. `RunLedger.start` is `attribute_not_exists`, so a stage that exists is never overwritten. The
queue uses an attempt suffix as the loader does: `embed#...` first, then `#attempt2`, `#attempt3`... (the first
free name, found by conditional create; a RUNNING record that carries this queue's own owner ID counts as its
own). It does NOT skip a batch because the ledger says SUCCEEDED: the vector store, not the ledger, is the
authority on what is written, so a ledger from another store or a half-lost write cannot hide a missing vector.
A resumed run therefore re-reads every batch and skips what exists (0 calls for it). A second identical run makes
0 `EmbeddingPort` calls and writes no text object, vector, reject file or chunk file; it adds `#attemptN` ledger
stages (the audit trail that it skipped everything).

No text and no key in any log line, ledger value or error message: counts, stage names, index names, model and
template versions only. The reject file holds keys and reasons, never text. Store and object-store retries happen
inside those adapters and are not visible, so `retries` counts the port's retries only. A text object written for
a unit whose vector is later rejected at put stays (there is no delete); a rerun finds it `Skipped`.

### Rejected vectors

`<reports prefix>/run=<runId>/rejected-vectors.jsonl`, one `RejectedVector.toJsonLine` per line, create-only. A
second run with identical rejects finds the same content (`Skipped`, nothing new). Different content goes to
`rejected-vectors-attempt<N>.jsonl` (first free name up to the run's own attempt number); the first file is never
replaced. More than `storage.load.rejectListCap` lines are cut and a `{"truncated":true,"omitted":N}` line says
how many.

### File-backed vector fake (D13)

`FileVectorBackend(root)` persists `<root>/vectors/<index>.jsonl` (append-only, one line per put vector, the last
line of a key wins; embeddings as shortest-decimal floats, which read back exactly; unboxed float arrays in
memory). It is a `VectorIndexBackend` with the semantics of `InMemoryVectorBackend` (overwrite on put, batch limit
refused), and both use the same `VectorSearch` for queries: cosine distance, ties by key, the same filters. One
writer at a time. `EmbedMain run --fake-store <dir>` passes `<dir>` as `root`, so a second run sees the first
run's vectors. It runs in the contract suite (`FileBackedStoresContractSuite` uses it).

### TextChunk and SUPPORTED_BY (V9, D10)

Each vector that the queue wrote, or found already present with the same text and model, becomes a `TextChunk`
vertex: ID = the vector key; properties `textS3Uri, textHash, embeddingModel, templateVersion, documentType,
runId`, all `(single)`. `SUPPORTED_BY` edges go from the chunk to each support vertex ID (distinct, in the
renderer's order, cut to `embedding.maxSupportEdges`); edge ID `sc-supported-by:v1:<sha256(chunk NUL target)>`,
properties `runId` only (no array, no cardinality). Rows are sorted, so the bytes do not depend on batch order or
concurrency. The number of edges cut is recorded (`supportEdgesCut`, `chunksWithCutEdges`). Spark's
`load-manifest.json` and every file Spark wrote are never read for this or changed.

Location (graph bucket, graph prefix), create-only, content-addressed:

```text
graph/run=<runId>/embedding/set=<16 hex>/embedding-load-manifest.json
graph/run=<runId>/embedding/set=<16 hex>/neptune/vertices/TextChunk.csv
graph/run=<runId>/embedding/set=<16 hex>/neptune/edges/SUPPORTED_BY.csv      (absent when no chunk has support)
```

`set` is a hash of both files, the model version and the run, so the same chunks always give the same directory
(a repeat writes nothing) and a resumed run that has more chunks gets its own directory. The manifest
(`EmbeddingLoadManifest`, schemaVersion 1, `kind: embedding-text-chunks`) holds `runId, embeddingModel, set,
maxSupportEdges, chunks, supportEdges, supportEdgesCut, chunksWithCutEdges, chunksPerDocumentType, labels (rows per
label)` and `files` (path relative to the manifest, CSV, kind, label, rows, bytes, sha256).

Loading (own loader, Phase 7 code of this module):

```text
sbt "storage/runMain org.scholarchain.storage.LoadMain plan-chunks --manifest <uri|path>/embedding-load-manifest.json [--fake <dir>]"
sbt "storage/runMain org.scholarchain.storage.LoadMain load-chunks --manifest <uri|path>/embedding-load-manifest.json [--fake <dir>] [--reload]"
```

`load-chunks` checks rows, bytes and sha256 of every listed file, then the run guard (the graph must hold a
`DatasetSnapshot` of this run and of no other run: load the run's export first), then before each
`StartLoaderJob` the files under `neptune/vertices/` and `neptune/edges/` must equal the manifest's by name and
size. Same job settings as the export load. Ledger stages: `load#chunks#<set>#vertices`, `#edges`, `#verify`,
`#run` (the set ID in the name, so a later, larger set is not skipped as "already loaded"; `--reload` and the
`#attemptN` rules are the loader's). Verification: the graph holds at least the manifest's TextChunk rows and
SUPPORTED_BY rows ("at least", because an earlier, smaller set of the same run may be loaded as well; IDs are
stable, so sets overlap). An edge to a vertex that is not in the loaded graph fails the edges job
(`FROM_OR_TO_VERTEX_ARE_MISSING` in the file-backed graph, `failOnError` in Neptune): `supportIds` must be IDs of
vertices the Spark export loaded.

Labels. core's `NodeType` and `EdgeType` do not list `TextChunk` and `SUPPORTED_BY` (its wire contract test pins
that), so `GraphLabels` (storage) adds them to the count allowlist. If core adds them, `distinct` keeps each once.

## Phase 10 (wave 1): evidence items, graph pages, job and idempotency records, failure classification

No Terraform change: every new record uses an existing table.

- **Evidence items by ID** (`EvidenceBundles.writeItems`, `evidenceItem`, `evidenceItemRecord`). Item key in the
  EvidenceBundle table: `query_id` = the evidence ID (`sc-evidence:v1:<hex>`), `bundle_id` = `item#v1`
  (`EvidenceItemKeys.SortKey`). An audit item has a query ID (`sc-query:v1:...`) as `query_id`, so the key spaces
  cannot meet, and `write(bundle)` refuses an evidence-ID-shaped query ID. Attributes: `sha256` (of the JSON),
  `created_at`, `bundle_json` (the core `EvidenceItem` JSON), `first_query_id`, `first_bundle_id`. No TTL. Write once:
  same content is `Unchanged`, other content (for example other provenance) keeps the first and is reported as
  `KeptFirst`. Every item is validated with core's validator and size-checked (400 KB, `ItemTooLarge`) before any
  write. A stored payload that is not a valid item for its key is `CorruptRecord`.
- **Graph reads** (`GraphReader.node`, `neighborsPage`). Constant templates `nodeText` (one text for any ID, display
  allowlist from `GraphNodes`), `NeighborsPageCoauthorOut/In`, `NeighborsPageAuthoredOut/In`. A page asks each
  direction for `limit + 1` after the cursor and merges by edge ID. `AUTHORED` windows apply to the edge `year`
  (an edge without a year is in no window, `all` included). Implemented in `InMemoryGraph`, `FileGraphReads` and
  `CypherGraphReader`; `Phase10GraphSpec` checks that they agree. Wrappers written before Phase 10 inherit refusing
  defaults and must forward both calls.
- **Jobs and idempotency** (`QueryJobs`, `IdempotencyClaims`) over `QuerySessions`: `session_id` = `sc-job:v1:...` or
  `sc-idem:v1:...`, payload = the core record JSON, TTL from `rag.runtime.sessionTtlSeconds` (jobs, from
  `createdAt`) and `services.idempotency.ttlSeconds` (claims). The audit summary stays under `sc-query:v1:...`.
  Claim = the port's conditional create; an expired but unpurged record is replaced by the port's conditional
  `replaceIfExpired` (a compare-and-set on `expires_at`).
- **Failure classification** (`StorageFailure.isTransient`, `isTimeout`) and the optional per-call client timeout
  (`AwsClients.dynamoDb(region, Some(ms))`, `s3Vectors`, `s3`, `neptuneData`).
- Read-only smoke on the kept r4 graph: `R4Phase10Smoke` (test scope, run by hand, see its header).
