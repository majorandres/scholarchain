STATUS: COMPLETE
OWNER: storage-engineer
WORK ORDER: Phase 10 wave 1, storage-engineer (items 1 to 4: evidence items by ID, graph node and neighbour pages, job and idempotency records, failure classification and call timeouts). I ran the full `sbt check` myself after my last change, as the corrected instruction says.

FILES CREATED:
- modules/storage/src/main/scala/org/scholarchain/storage/GraphPages.scala
- modules/storage/src/main/scala/org/scholarchain/storage/StoredRecords.scala
- modules/storage/src/main/scala/org/scholarchain/storage/QueryJobs.scala (QueryJobs and IdempotencyClaims)
- modules/storage/src/main/scala/org/scholarchain/storage/StorageFailure.scala
- modules/storage/src/test/scala/org/scholarchain/storage/Phase10Fixtures.scala
- modules/storage/src/test/scala/org/scholarchain/storage/Phase10EvidenceItemsSpec.scala
- modules/storage/src/test/scala/org/scholarchain/storage/Phase10GraphSpec.scala
- modules/storage/src/test/scala/org/scholarchain/storage/Phase10JobsSpec.scala
- modules/storage/src/test/scala/org/scholarchain/storage/Phase10FailureSpec.scala
- modules/storage/src/test/scala/org/scholarchain/storage/R4Phase10Smoke.scala

FILES MODIFIED:
- modules/storage/README.md
- modules/storage/src/main/scala/org/scholarchain/storage/DynamoPorts.scala
- modules/storage/src/main/scala/org/scholarchain/storage/Graph.scala
- modules/storage/src/main/scala/org/scholarchain/storage/CypherTemplates.scala
- modules/storage/src/main/scala/org/scholarchain/storage/CypherGraphReader.scala
- modules/storage/src/main/scala/org/scholarchain/storage/fake/InMemoryGraph.scala
- modules/storage/src/main/scala/org/scholarchain/storage/fake/FileGraphReads.scala
- modules/storage/src/main/scala/org/scholarchain/storage/aws/AwsClients.scala
- modules/storage/src/test/scala/org/scholarchain/storage/GraphStubExecutor.scala (lazy Phase 10 handlers)
- modules/storage/src/test/scala/org/scholarchain/storage/Phase9ReadsSpec.scala (the no-caller-text test now also calls `node` and `neighborsPage`)

OUTPUTS (not part of the change):
- modules/storage/target/p10-w1-storage-red1.log (red run)
- modules/storage/target/p10-w1-storage-iter1.log, p10-w1-storage-iter2.log, p10-w1-storage-iter3.log (iteration runs)
- modules/storage/target/p10-w1-storage-check.log (final full `sbt check`)
- modules/storage/target/p10-w1-r4-smoke.log (read-only smoke on the r4 graph)

COMMANDS RUN:
- `sbt -batch storage/test` for the red run, then `storage/test` and `storage/scalafmtAll storage/test` for the iterations.
- `sbt -batch check`, one run, no timeout wrapper, ending `[success] Total time: 872 s`, "Test marker updated after 9 passing test tasks", exit 0, with 0 `[error]` lines.
- `sbt -batch -J-Xmx9g "storage/Test/runMain org.scholarchain.storage.R4Phase10Smoke modules/storage/target/w3-fake-r1"`, run twice (the second after the unresolved-author fix). The first attempt with a long scratchpad `XDG_RUNTIME_DIR` failed on unix-socket path length. I reran it with `/tmp/claude-1001/x`.
- Read-only `ps` and `grep`. No AWS call. Files were changed only with Write and Edit.

TEST RESULTS:
- Red run (`p10-w1-storage-red1.log`): types, trait defaults and stubs existed, so everything compiled. The result was `storage/test` Total 371, Failed 61, Passed 310, Ignored 1.
  - The 61 failures are all in Phase10GraphSpec, Phase10JobsSpec, Phase10EvidenceItemsSpec, Phase10FailureSpec and the extended hostile-value test in Phase9ReadsSpec.
  - All 310 earlier tests passed.
- Final `sbt check` per test task: core 343, entityResolutionKeys 57, 212, storage 372 (1 ignored; 0 failed), rag 422, 482, 291, 201, and integrationTests 50 (1 ignored). Every task shows 0 failed and 0 errors.
- Storage went from 310 to 372 (+62 tests):
  - Phase10GraphSpec: 23 (the red run counted 24 new tests, of which 1 is the extended Phase9ReadsSpec hostile test).
  - Phase10JobsSpec: 18
  - Phase10EvidenceItemsSpec: 13
  - Phase10FailureSpec: 12
- Concurrency: 24 threads claim the same idempotency key. Exactly one gets `Claimed` and the rest get `Existing`. This holds with identical records, with different query IDs, and for an expired-but-unpurged record. It runs on the in-memory and the file-backed table.

VALIDATION RESULTS:
- Read-only r4 smoke on `w3-fake-r1`:
  - `topResearchers` returned dblp:homepages/q/YuQiao1.
  - `node(researcher)` returned label Researcher with 49 display properties (584 ms), and none of nameKey, baseNameKey, externalIds, runId, graphVersion.
  - COAUTHORED_WITH page 1 returned 5 edges with hasMore true (about 5.4 s). Page 2 followed the cursor, and edge IDs were ordered and disjoint (about 5.5 s).
  - AUTHORED page returned 5 edges (0.78 s) with years and positions.
  - `node(work)` was 104 ms, and an unknown node returned None in about 2.4 s.
  - Neighbour IDs can be `sc-mention:...` IDs of unresolved authors. They are Researcher vertices, and `node` finds them.
- The `FileGraph` only reads. There is a test that the state directory is unchanged by the new reads. I did not write to or delete the r4 stores.
- The SubagentStop hook has not been tested yet. The marker was updated by my own `sbt check`.

ASSUMPTIONS:
- A1: `GraphReader.node` and `neighborsPage`, and `EvidenceBundles.writeItems` and `evidenceItemRecord`, have default bodies that throw `UnsupportedOperationException`. This is so the forwarding wrappers outside my paths still compile (the anonymous `EvidenceBundles` in rag's RuntimeSpec, `ForwardingReader` in rag's RuntimeTestSupport, `Forwarding` in tests/adversarial/Q15Support.scala). Every real implementation in storage overrides them.
- A2: `QuerySessions` gained one abstract method, `replaceIfExpired`. Its only implementor is `TableQuerySessions`. I found no other implementors by grep.
- A3: The node read does not check the stable-ID format. An unknown, empty or over-long ID gives None. The service validates path-parameter formats first, and the existing fixtures use IDs like "R1".
- A4: The window for `AUTHORED` means the work year range applied to the edge's `year`. An edge with no year is in no window, `all` included, which matches how `largestTeams` already treats yearless works.
- A5: Neighbour `neighborLabel` comes from the template pattern: Researcher for COAUTHORED_WITH. For AUTHORED it is Work from a researcher, and Researcher into a work.
- A6: `externalIds` is not returned by `node`, because it is an identity detail and not a display property. It can be added to the allowlist if the API needs it.
- The 400 KB DynamoDB item limit is the figure from the work order and is not verified against the service. The size check is an estimate: bytes of names and strings, plus 21 per number.

RISKS:
- R1: Job update is read, check, then write, because the port has no conditional replace. This is safe with one writer per job (the single task that runs it). A second racing writer could land a non-terminal write after a terminal one.
- R2: The openCypher texts (`labels(n)`, string comparison `id(e) > $afterEdgeId`, the single untyped `MATCH (n)` node template) are proven only against stubs. Only a live Neptune can show they are correct. Add them to the Phase 14 human checks.
- R3: Evidence write is not atomic across items. Each item is validated and size-checked first, so a bad item writes nothing. Then each item is written with its own conditional put. A crash midway leaves a prefix written. A reload is safe because identical items are `Unchanged`.
- R4: File graph `node` of an unknown ID scans every vertex label, about 2.4 s on r4. A `neighborsPage` is a full edge scan, about 5.5 s on r4 for COAUTHORED_WITH. This is a local fake, not Neptune.
- R5: `TableEvidenceBundles.write` now refuses a query ID shaped like an evidence ID (`sc-evidence:v1:...`). This is a small behaviour change that guards the key space. No existing test or caller used one.

MANUAL ACTION REQUIRED: None for this wave. No AWS write or live call was made.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none

NEXT GATE: wave 1b (rag-engineer): the audit stage calls `EvidenceBundles.writeItems(queryId, bundleId, bundle.items)`. Forwarding wrappers in rag tests and `tests/adversarial/Q15Support.scala` should forward `node` and `neighborsPage`. They compile today and throw `UnsupportedOperationException` if used. The orchestrator then runs the wave gate.

## Store schemas and keys
- EvidenceBundle table, no Terraform change.
  - Audit item (unchanged): `query_id` HASH = `sc-query:v1:...`, `bundle_id` RANGE = bundle ID.
  - Evidence item (new): `query_id` HASH = the evidence ID `sc-evidence:v1:<64 hex>`, `bundle_id` RANGE = the constant `item#v1` (`EvidenceItemKeys.SortKey`). Attributes: `sha256` (of the JSON), `created_at`, `bundle_json` (the core `EvidenceItem` JSON), `first_query_id`, `first_bundle_id`. No TTL.
  - The key spaces cannot collide because the two prefixes differ. `write(bundle)` also refuses an evidence-ID-shaped query ID. One evidence ID is one item however many queries cite it, so there is no hot partition.
- QuerySession table (`session_id` HASH, TTL `expires_at` in epoch seconds), no Terraform change.
  - Audit summary stays under `sc-query:v1:...`, job under `sc-job:v1:...`, idempotency record under `sc-idem:v1:...`. The three prefixes are distinct SHA-256 formulas, so no extra namespace was needed.
  - `payload` is the core record JSON. The job and claim reads return Absent for a key that is not of their own prefix, without a table read.
  - A payload that does not belong to its key, or fails core validation, gives `CorruptRecord` (by `get`) or `RecordLookup.Corrupt` (by `lookup`).
- New port signatures:
  - `EvidenceBundles.writeItems(queryId: String, bundleId: String, items: List[EvidenceItem]): EvidenceItemsResult`
  - `EvidenceBundles.evidenceItemRecord(evidenceId: String): Option[EvidenceItemRecord]`
  - `EvidenceBundles.evidenceItem(evidenceId: String): Option[EvidenceItem]`
  - `EvidenceItemsResult(writes: List[EvidenceItemWrite])` with `written`, `unchanged`, `keptFirst`. The outcome is `Written | Unchanged | KeptFirst(existingSha256, attemptedSha256)`.
  - `GraphReader.node(id: String): Option[GraphNode]`
  - `GraphReader.neighborsPage(nodeId: String, edgeType: NeighborEdgeType, window: String, afterEdgeId: Option[String], limit: Int): NeighborPage`
  - `GraphNode(id, label, properties: Map[String, String])`
  - `NeighborEdgeType` is `Coauthored` ("COAUTHORED_WITH") or `Authored` ("AUTHORED"), with `parse` and `all`.
  - `NeighborEdge(edgeId, edgeType, neighborId, neighborLabel, coauthor: Option[CoauthorEdge], authored: Option[AuthoredEdge])`
  - `AuthoredEdge(position, year, mentionCount, resolved)`
  - `NeighborPage(nodeId, edgeType, window, afterEdgeId, edges, hasMore)` with `nextAfter`.
  - `QueryJobs(sessions, ttlSeconds)` with `create(job): CreateResult`, `update(job): JobUpdateResult`, `get(jobId): Option[JobRecord]`, `lookup(jobId): RecordLookup[JobRecord]`, and `QueryJobs.fromConfig(sessions, cfg)`.
  - `JobUpdateResult` is `Updated | NotFound | TerminalKept(current)`.
  - `IdempotencyClaims(sessions, ttlSeconds)` with `claim(record): ClaimResult`, `get(recordKey)`, `lookup(recordKey)`, and `IdempotencyClaims.fromConfig(sessions, cfg)`.
  - `ClaimResult` is `Claimed | Existing(record)`.
  - `QuerySessions.replaceIfExpired(session): Boolean`
  - `TableEvidenceBundles(table, clock = () => Instant.now())`, and `DynamoPorts.over` passes its clock to it.
- Typed errors:
  - `CorruptRecord(key, reasons)`, which never repeats the payload.
  - `ItemTooLarge(key, bytes, limit)`.
  - `MalformedItem` for an invalid item or record.
  - `GraphTimeout`, unchanged.
- Template names (all in `CypherTemplates` and in `allTexts`; `phase10Texts` is the set of the five):
  - `node(...)` uses the instance text `nodeText`, built from the `GraphNodes` allowlist and the window labels.
  - `NeighborsPageCoauthorOut`, `NeighborsPageCoauthorIn`, `NeighborsPageAuthoredOut`, `NeighborsPageAuthoredIn`.
  - Caller values travel only as parameters (nodeId, window or startYear/endYear, afterEdgeId, limit). No cursor is sent as the empty-string parameter.
  - Hostile values are tested to reach only parameters.
  - The Neptune executor already applies `rag.limits.graphTimeoutMs` and the typed `GraphTimeout`. Tests show the timeout is carried and is not retried for the new reads.
- Node allowlist (`GraphNodes.Scalar`):
  - Researcher: displayName, resolved, mentionCount, hasResearcherRecord, plus every `stem_window` metric property.
  - Work: title, year, yearConflict, venueId, workType, teamSize.
  - Venue: name, venueType. Institution: name, country. Topic: name. AuthorMention: matchPath, clusterSize.
  - DatasetSnapshot: datasetSnapshot, graphVersion, metricVersion, exportVersion, runId.
  - `TextChunk` is not a node.

## Idempotency and retry
- Evidence items: write-once with `attribute_not_exists`. The same sha256 is `Unchanged`. A different sha256 keeps the first and is reported as `KeptFirst`, never thrown. Everything is validated and size-checked before any write.
- Jobs:
  - Create is conditional, so a second create returns `AlreadyExists`.
  - Update validates, requires the same `queryId` and `createdAt`, and rejects a different record over a terminal job (`TerminalKept`).
  - The same terminal record again is accepted as a no-op.
  - TTL is `rag.runtime.sessionTtlSeconds` from `createdAt` and does not move on update.
  - The update has the single-writer limitation described in R1.
- Idempotency claim: the conditional create of `QuerySessions`.
  - `AlreadyExists` followed by a live record gives `Existing`.
  - `AlreadyExists` followed by an expired but unpurged record is replaced through `replaceIfExpired`. That is an `UpdateItem` conditional on the stored `expires_at`, so one caller wins and the others see that record.
  - The settle loop makes at most 3 attempts, then throws `IllegalStateException`.
  - TTL is `services.idempotency.ttlSeconds`. A test uses distinct config values, 1234 and 5678, to prove each adapter reads its own key.
- Retry: the adapters still use `storage.retry.*`. The SDK's own retries stay off.
- Transient classification (`StorageFailure`), which the service can use:
  - `isTransient(t)` is true for throttling, 5xx, transient codes, SDK call and attempt timeouts, and IO errors.
  - It follows the cause chain to depth 8 without looping.
  - A `GraphTimeout` anywhere in the chain gives false (P5).
  - `RetriesExhausted` counts as transient when its cause is transient.
  - `MalformedItem`, `CorruptRecord`, `ItemTooLarge`, access, validation, not-found and conditional-check errors are not transient.
  - It reuses `AwsErrors.isTransient`. A test checks it equals the existing classification.
  - `isTimeout(t)` is true for `GraphTimeout`, the SDK timeouts and `TimeLimitExceededException`.
- Timeout parameters: `AwsClients.dynamoDb(region, callTimeoutMs: Option[Long] = None)`, `s3Vectors(region, callTimeoutMs = None)`, `s3(region, callTimeoutMs = None)`, `neptuneData(region, endpoint, port, callTimeoutMs = None)`.
  - Some(ms) sets both the API call timeout and the attempt timeout, and the client keeps `maxAttempts == 1`.
  - None keeps today's behaviour. A value below 1 ms is refused.
  - Tests read the setting back from `serviceClientConfiguration().overrideConfiguration()` with no AWS call.
  - The service should pass `services.downstream.tablesTimeoutMs` and `vectorsTimeoutMs`.

## Service limits
- DynamoDB item size 400 KB: from the work order, not re-verified. The size check is an estimate (A, above).
- No other service limit is recorded in this wave. Neptune query timeout, S3 Vectors and DynamoDB request limits are unverified here and unchanged.

## Human-run AWS commands
- None. No test or load in this wave writes to AWS, and no live call was run.
- Phase 13 and 14 items, none needing Terraform:
  - No Terraform change is needed (existing EvidenceBundle and QuerySession tables and keys).
  - Check the new openCypher templates on a live Neptune (R2).
  - If the services runtime role reads evidence items, jobs and idempotency records and writes jobs and claims, it needs `dynamodb:GetItem` on both tables and `PutItem` and `UpdateItem` on QuerySession.
  - `UpdateItem` with a condition on `expires_at` is used by `replaceIfExpired`.
  - DynamoDB TTL deletion is lazy. An expired but unpurged idempotency record is handled by the replace path.
- Cleanup: nothing was created in AWS. Local test state is temp directories only.
