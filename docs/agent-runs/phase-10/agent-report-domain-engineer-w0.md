STATUS: COMPLETE
OWNER: domain-engineer
WORK ORDER: Phase 10 wave 0, domain-engineer (`docs/agent-runs/phase-10/prompt.md` S3 to S14, P2 to P5, "Configuration"; notes R-3, R-5, R-6, R-7, R-10). Items 1 to 5, all in `modules/core/**`.

FILES CREATED:
- modules/core/src/main/scala/org/scholarchain/core/ServiceRecords.scala
- modules/core/src/main/scala/org/scholarchain/core/AuditRecords.scala
- modules/core/src/test/scala/org/scholarchain/core/Phase10Spec.scala
- modules/core/src/test/resources/wire/JobRecordQueued.json
- modules/core/src/test/resources/wire/JobRecordSucceeded.json
- modules/core/src/test/resources/wire/JobRecordFailed.json
- modules/core/src/test/resources/wire/IdempotencyRecord.json
- modules/core/src/test/resources/wire/QueryConstraints.json
- modules/core/src/test/resources/audit/phase9-answered-old.jsonl
- modules/core/src/test/resources/audit/phase9-abstain-old.jsonl
- modules/core/src/test/resources/audit/phase9-answered-new.jsonl
- modules/core/src/test/resources/audit/phase9-ambiguous-new.jsonl

FILES MODIFIED:
- modules/core/src/main/scala/org/scholarchain/core/Configuration.scala
- modules/core/src/main/scala/org/scholarchain/core/StableIds.scala
- modules/core/src/main/scala/org/scholarchain/core/Hashing.scala
- modules/core/src/main/resources/scholarchain-defaults.conf
- modules/core/src/main/resources/scholarchain.conf

OUTPUTS (not part of the change):
- modules/core/target/p10-w0-domain-check.log (final `sbt check`, green)
- modules/core/target/p10-w0-domain-red.log (red run, see TEST RESULTS)
- modules/core/target/p10-w0-domain-iter.log (scalafmtAll plus core/test, 343 pass)

COMMANDS RUN:
- `sbt -batch core/Test/compile`: first run failed on a nested-comment bug (my `/v1/*` in a doc comment), then green.
- `sbt -batch core/test`: red run, 11 of 343 failed (details below).
- `sbt -batch "core/scalafmtAll" "core/test"`: 343 passed.
- `sbt -batch check`: first attempt was killed by my own `timeout 598` wrapper (exit 124, not a test failure). Rerun with no timeout: `[success] Total time: 848 s`, "Test marker updated after 9 passing test tasks".
- Read-only: grep, sed -n, wc and git status. One `sed -i` attempt was blocked by the guard (W4) and nothing ran. All edits were made with Write or Edit.

TEST RESULTS:
- Final `sbt check`, per test task: core 343 (0 failed), 57, 212, 357, 306 (1 ignored), 482, 201, 291 and integrationTests 50 (1 ignored). Every task shows 0 failed, 0 errors.
- Core was 238 before this change. Phase10Spec adds 105 (343 total).
- Core's tests also ran in the 2.12 build: the log shows `core.Phase10Spec ... 0 failed, 105 total` inside the `sparkAnalytics` run, so the new code compiles on Scala 3 and 2.12.
- Red run (`p10-w0-domain-red.log`): this was NOT a run without the implementation. The implementation was written before the tests. The log is the first `core/test` run with Phase10Spec: 11 failures, all in Phase10Spec. Five were wire examples not yet frozen (`missing wire/...`), one a dependent frozen-ID test, and five were my own test mistakes. The mistakes were: an override count of 25 where it is 26, a byte-order expectation I had wrong (the writer was right), the uPickle reader needing all four keys, a substring check that matched the `callerHash` field name, and an evidence count of 16 where it is 15. I fixed the tests, froze the wire files from the printed output, and reran green. All 238 existing tests stayed green throughout.

VALIDATION RESULTS:
- Byte-equality (P2): all four copied Phase 9 records parse, pass `RagAuditRecord.validate`, and `RagAuditRecord.write` returns the exact stored text. The sha256 of the written text equals the `sha256` attribute rag stored in the table item. Each resource file is one raw `EvidenceBundle.jsonl` item, so that attribute is a built-in check on my copy.
- The records are answered-old (query `sc-query:v1:62762d5d...`), abstain-old (INSUFFICIENT_EVIDENCE), answered-new (with `nameResolution` and `statedClaimType`) and ambiguous-new (AMBIGUOUS_RESEARCHER, 5 candidates).
- Old records lack `nameResolution`, `limitations` and `statedClaimType`. They read as absent and are written back absent.
- No sample record has a non-null `truncation`, a non-empty `nameResolution`, or a `limitations` key. For those, tests assert the writer's key order, which I took from the source of `AuditRecords.build` in rag rather than from stored data, and check that the records round-trip.

ASSUMPTIONS:
- A1: No `Provenance` on `QueryConstraints`, `JobRecord` or `IdempotencyRecord`. They are request and service state, not data-transformation outputs, and a job has no graph run ID when it is created. They carry query ID, job ID, request ID and trace ID instead, and the `AnswerResponse` inside a finished job keeps its own provenance. This departs from "every record carries provenance" (my law 2). The reasoning is written in the file header of ServiceRecords.scala. Please confirm or tell me to add an optional provenance.
- A2: `QueryConstraints` has no `schemaVersion`, because callers send a `constraints` object with four keys and no version. `JobRecord` and `IdempotencyRecord` do carry `schemaVersion` 1.
- A3: Time fields are ISO-8601 strings (`Instant.toString`, like the audit `createdAt`), validated by `Instant.parse`.
- A4: Job `result` is inline (`Option[AnswerResponse]`), not a reference. DynamoDB's 400 KB item limit is storage's concern.
- A5: Job error codes are an upper-case string (`^[A-Z][A-Z0-9_]{0,63}$`). The error-code enum stays in services (R-11). `JOB_ABANDONED` is the constant `JobRecord.AbandonedCode`. The message is at most 500 characters.
- A6: `http.port` equals `api_port` in all three Terraform declarations (`modules/network/variables.tf`, `modules/runtime_compute/variables.tf`, `envs/course/variables.tf`). The test finds the files by walking up from `user.dir`, which works under unforked sbt. If core tests were ever forked into a directory outside the repo, the test fails with a clear message rather than skipping.
- A7: Millisecond keys are `Int`, to match `rag.limits.graphTimeoutMs`. `idempotency.ttlSeconds` is `Long`, like `sessionTtlSeconds`.

RISKS:
- R1: `ScholarChainConfig` gains a field, `services`. I found no other module that calls its constructor, and the build is green. A downstream module that builds one by hand would need the new argument.
- R2: `ConfigLoader.configHash` covers every resolved key, so the new `services.*` keys change the config hash. No existing test froze it, but any stored run manifest that records a config hash will differ from now on.
- R3: Writer key order (`nameResolution`, `limitations`, `scoreComponents` positions) is verified against rag's current source, not against stored records, for the keys no sample has. rag-engineer's switch must keep a test that rag's records still parse and write back byte for byte.
- R4: `statedClaimType` is `Option[Option[String]]` (outer None means the key is absent, as in older records). rag must fill it with `Some(in.statedClaimTypes.lift(i))` to keep today's JSON null. See Contract changes.
- R5: The macro `ReadWriter[QueryConstraints]` needs all four keys and ignores unknown ones. Services must not use it on request bodies (see Contract changes).
- R6: The red log is not a pre-implementation run (see TEST RESULTS).

MANUAL ACTION REQUIRED: None.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none

NEXT GATE: wave 0 continues with rag-engineer (switch rag to the core audit record, add the chosen-researcher input and the constraints overload, fill `scoreComponents`) and build-engineer (prompts in the image). Gate: `sbt check`, which is green for core now.

## Contract changes (consuming modules)

| Item | Schema or format | Consumers |
|---|---|---|
| `ServicesConfig` under `ScholarChainConfig.services`, `AuthMode`, `ServicesConfig.isLoopback` | config layout 1, additive | services, rag, storage, integrationTests |
| `QueryConstraints` | no schemaVersion, additive | services (builds it), rag (applies it), integrationTests |
| `JobState`, `JobError`, `JobRecord` | schemaVersion 1 | services, storage (QuerySessions), integrationTests |
| `IdempotencyRecord` | schemaVersion 1 | services, storage |
| `RagAuditRecord` and `Audit*` types | auditVersion `rag-audit@1`, stored JSON unchanged | rag (writer), services (explain reader), storage (stores the text unchanged) |
| `StableIds.newQueryId`, `StableIds.jobId`, `StableIds.idempotencyRecordKey`; `Ids.isQueryId`, `isJobId`, `isIdempotencyRecordKey`, `isSafeToken`, `isRequestId`, `isIdempotencyKey` | new ID prefixes `sc-query`, `sc-job`, `sc-idem` (`sc-query` is unchanged from Phase 9) | services, storage, rag |
| `Hashing.callerHash`, `Hashing.canonicalJson`, `Hashing.canonicalJsonHash`, `Hashing.canonicalJsonTextHash` | helpers | services, storage |

No existing wire format or ID formula changed. All 238 earlier core tests are unchanged and pass.

Audit-record type names: `RagAuditRecord`, `AuditAsset`, `AuditRun`, `AuditNameResolution`, `AuditLimitations`, `AuditEvidence`, `AuditModels`, `AuditCall`, `AuditTokens`, `AuditStageLatency`, `AuditSemanticEntry`, `AuditSemantic`, `AuditVerification`, `AuditAbstention`, `AuditScoreValue`, `AuditScoreWeight`, `AuditRankedScore`, `AuditPlanScores`. `plans` use the existing `QueryPlan`; `truncation` uses the existing `TruncationNote`.

API: `RagAuditRecord.write(r): String` (same bytes as rag writes today), `toJson(r): ujson.Obj`, `parse(text)` and `fromJson(v)` returning `Either[List[String], RagAuditRecord]`, `validate(r): List[String]`, `Version = "rag-audit@1"`.

Notes for rag-engineer:
- Name clash: rag still has its own `AuditRecord(json, text, sha256)` and `AuditRecords`. The core type is `RagAuditRecord`, so there is no collision.
- The core optional fields are: `nameResolution: Option[List[...]]` (write `Some` always), `limitations: Option[...]` (write `Some` always), `statedClaimType: Option[Option[String]]` (write `Some(lift(i))`), and `scoreComponents: Option[List[AuditPlanScores]]`.
- Today's records always carry `nameResolution`, `limitations` and `statedClaimType`, so a faithful port sets all of them to `Some`.
- rag must sort `droppedByType` by key; the writer sorts it.

Notes for service-engineer:
- Read request `constraints` with `QueryConstraints.parse(ujson.Value, cfg)`. It rejects unknown keys and wrong types, then validates values, with every error starting `constraints.<field>`.
- Do not use `read[QueryConstraints]` on a body.
- An absent key means no constraint.
- `QueryConstraints.parse` also covers `window` as a `spark.windows` key.

## Stable ID formulas (ID format v1: NFC parts joined by U+001F, tag `<prefix>:v1`, SHA-256, `<prefix>:v1:<64 hex>`)
- `sc-query` = `StableIds.newQueryId(nonce, createdAtMillis)`: parts = nonce (non-empty), createdAtMillis as a decimal string. The nonce is supplied by the caller, for example a random UUID. Same prefix and shape as Phase 9's runtime query ID.
- `sc-job` = `StableIds.jobId(queryId)`: parts = query ID. It is 1:1, and throws for a malformed query ID.
- `sc-idem` = `StableIds.idempotencyRecordKey(callerHash, idempotencyKey)`: parts = caller hash (`sha256:<hex>`), the Idempotency-Key header value (validated, 1 to 128 characters from `A-Za-z0-9._~:=-`).
- Caller hash = `Hashing.callerHash(identity)` = `Hashing.contentHash(identity)` = `sha256:<hex>` of the NFC UTF-8 identity. The raw identity is never stored.
- Format checks usable on untrusted path parameters: `Ids.isQueryId`, `isJobId`, `isEvidenceId` (existed), `isIdempotencyRecordKey`. For graph node IDs, `Ids.isAnyNodeId` and the per-type `Ids.isNodeId` (existed, covers researcher, work, venue, institution, topic, mention and snapshot IDs). `Ids.isRequestId` and `Ids.isIdempotencyKey` accept 1 to 128 characters from `A-Za-z0-9._~:=-`.

Canonical body hash (S4): `Hashing.canonicalJsonHash(v: ujson.Value)` = `contentHash(canonicalJson(v))`. `canonicalJson` writes no whitespace, sorts object keys by byte order (`ByteOrder`, UTF-8 bytes, not UTF-16) at every depth, keeps array order, and renders strings and numbers with `ujson.write` (so `3` and `3.0` give the same text). `canonicalJsonTextHash(text)` parses the text first. Body key order and spacing do not change the hash. A frozen example is in `wire/IdempotencyRecord.json` (bodyHash `sha256:723d1a4e...` for `{"question":"Who?","mode":"sync"}`).

## Job and idempotency record shapes
- `JobRecord` (schemaVersion 1): `jobId, queryId, state (QUEUED|RUNNING|SUCCEEDED|FAILED), createdAt, updatedAt (ISO-8601), stage: Option[String], error: Option[{code, message}], result: Option[AnswerResponse], requestId, traceId`.
- `JobRecord` validation:
  - the job ID is well formed and equals `jobId(queryId)`;
  - `updatedAt >= createdAt`;
  - SUCCEEDED has a result and no error, FAILED has an error and no result, QUEUED and RUNNING have neither;
  - the nested result and error validate;
  - request ID and trace ID are non-empty.
- Helpers: `queued`, `running`, `succeeded`, `failed`.
- `JobRecord.effective(r, now: Instant, staleAfterMs: Long)`: a QUEUED or RUNNING job whose `updatedAt` is more than `staleAfterMs` before `now` reads as FAILED with `JOB_ABANDONED` (strictly greater; `updatedAt` unchanged, result None). Finished jobs are returned unchanged.
- `IdempotencyRecord` (schemaVersion 1): `recordKey, callerHash, idempotencyKey, bodyHash, queryId, jobId, status (200|202), createdAt`.
- `IdempotencyRecord` validation: `recordKey` is recomputed from the caller hash and key, `jobId` from the query ID, the hashes are `sha256:<64 hex>`, and `status` is 200 or 202. Helpers: `create(...)` and `sameBody(r, bodyHash)`.
- Both hold no raw caller identity; a test checks this.

## Constraint validation rules (`QueryConstraints.validate(c, cfg)` and `parse(json, cfg)`)
- `constraints.window` must be a key of `spark.windows` (all, 2023, 2024 by default; graph.windows labels are not accepted).
- `constraints.topK` is 1 to `rag.limits.maxResults`.
- `constraints.researcherIds`: each ID well formed (`Ids.isResearcherId`), no duplicates, at most `rag.limits.maxCandidates`.
- `constraints.operations`: no duplicates, at most `rag.limits.maxOperations`; unknown wire names are caught by the strict reader as `constraints.operations[i]`.
- The strict reader also gives `constraints.<key>: unknown constraint` for unknown keys and `constraints.<field> must be ...` for wrong JSON types (window string, topK integer, lists of strings). A non-object value gives `constraints must be a JSON object`.
- All errors are reported together, each starting with `constraints.`.

## Configuration keys (final names and defaults; each has an env override in scholarchain.conf)
Defaults are in `scholarchain-defaults.conf` under `scholarchain.services`. Env names are `SCHOLARCHAIN_SERVICES_<PATH_UPPER_SNAKE>`.

| Key | Default | Env override |
|---|---|---|
| `services.http.port` | 8080 | `SCHOLARCHAIN_SERVICES_HTTP_PORT` |
| `services.http.bindAddress` | `0.0.0.0` | `SCHOLARCHAIN_SERVICES_HTTP_BIND_ADDRESS` |
| `services.http.maxBodyBytes` | 16384 | `SCHOLARCHAIN_SERVICES_HTTP_MAX_BODY_BYTES` |
| `services.auth.mode` | `gateway` (or `local`) | `SCHOLARCHAIN_SERVICES_AUTH_MODE` |
| `services.query.threads` | 4 | `SCHOLARCHAIN_SERVICES_QUERY_THREADS` |
| `services.query.queue` | 16 | `SCHOLARCHAIN_SERVICES_QUERY_QUEUE` |
| `services.query.syncTimeoutMs` | 60000 | `SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS` |
| `services.evidence.threads` | 4 | `SCHOLARCHAIN_SERVICES_EVIDENCE_THREADS` |
| `services.evidence.queue` | 64 | `SCHOLARCHAIN_SERVICES_EVIDENCE_QUEUE` |
| `services.evidence.timeoutMs` | 5000 | `SCHOLARCHAIN_SERVICES_EVIDENCE_TIMEOUT_MS` |
| `services.evidence.maxSupportChars` | 2000 | `SCHOLARCHAIN_SERVICES_EVIDENCE_MAX_SUPPORT_CHARS` |
| `services.graph.threads` | 2 | `SCHOLARCHAIN_SERVICES_GRAPH_THREADS` |
| `services.graph.queue` | 16 | `SCHOLARCHAIN_SERVICES_GRAPH_QUEUE` |
| `services.graph.timeoutMs` | 15000 | `SCHOLARCHAIN_SERVICES_GRAPH_TIMEOUT_MS` |
| `services.graph.maxPageSize` | 50 | `SCHOLARCHAIN_SERVICES_GRAPH_MAX_PAGE_SIZE` |
| `services.downstream.vectorsTimeoutMs` (R-10) | 5000 | `SCHOLARCHAIN_SERVICES_DOWNSTREAM_VECTORS_TIMEOUT_MS` |
| `services.downstream.tablesTimeoutMs` (R-10) | 3000 | `SCHOLARCHAIN_SERVICES_DOWNSTREAM_TABLES_TIMEOUT_MS` |
| `services.downstream.llmTimeoutMs` (R-10) | 120000 | `SCHOLARCHAIN_SERVICES_DOWNSTREAM_LLM_TIMEOUT_MS` |
| `services.jobs.staleAfterMs` | 300000 | `SCHOLARCHAIN_SERVICES_JOBS_STALE_AFTER_MS` |
| `services.idempotency.ttlSeconds` | 86400 | `SCHOLARCHAIN_SERVICES_IDEMPOTENCY_TTL_SECONDS` |
| `services.retry.maxAttempts` | 2 | `SCHOLARCHAIN_SERVICES_RETRY_MAX_ATTEMPTS` |
| `services.retry.baseDelayMs` (R-10) | 100 | `SCHOLARCHAIN_SERVICES_RETRY_BASE_DELAY_MS` |
| `services.retry.maxDelayMs` (R-10) | 1000 | `SCHOLARCHAIN_SERVICES_RETRY_MAX_DELAY_MS` |
| `services.breaker.failureThreshold` | 5 | `SCHOLARCHAIN_SERVICES_BREAKER_FAILURE_THRESHOLD` |
| `services.breaker.openMs` | 30000 | `SCHOLARCHAIN_SERVICES_BREAKER_OPEN_MS` |
| `services.metrics.logIntervalMs` (R-10) | 60000 | `SCHOLARCHAIN_SERVICES_METRICS_LOG_INTERVAL_MS` |

- The graph downstream timeout is not duplicated; it is the existing `rag.limits.graphTimeoutMs`.
- Config precedence is unchanged: built-in defaults, then the versioned file `scholarchain.conf`, then environment variables.
- Types: `ServicesConfig` has `http, auth, query, evidence, graph, downstream, jobs, idempotency, retry (the existing RetryConfig), breaker, metrics`. `AuthMode` is a closed `WireEnum` (`GatewayAuth` "gateway", `LocalAuth` "local").
- Validation (messages name the key):
  - `http.port` is 1 to 65535;
  - `auth.mode` is exactly `gateway` or `local`; any other value fails the load naming `services.auth.mode`;
  - `bindAddress` is non-empty;
  - every other numeric key is positive;
  - `retry.baseDelayMs <= retry.maxDelayMs`;
  - `graph.timeoutMs > rag.limits.graphTimeoutMs` (P5);
  - `evidence.timeoutMs > downstream.tablesTimeoutMs`;
  - `jobs.staleAfterMs > query.syncTimeoutMs` and `> 2 * downstream.llmTimeoutMs`.
- D-1 is documented in `scholarchain-defaults.conf` and on `ServicesConfig`. Retries run inside the route's remaining deadline, so a route's timeout must exceed its single longest downstream call, not `maxAttempts` times it. A sync query that passes `syncTimeoutMs` answers 202 while the job keeps running (P5), so `syncTimeoutMs` may be shorter than `llmTimeoutMs`. I added no `syncTimeoutMs` versus `llmTimeoutMs` rule for that reason.
- Helper for the S6 startup refusal: `ServicesConfig.isLoopback(address)`. It is lexical, no DNS: `localhost`, `::1`, `[::1]` and `127.x.y.z` are true; `0.0.0.0` is false. Services applies the local-mode refusal itself. I added no config rule, since the default bind is `0.0.0.0` with `gateway`.
- The `http.port` default equals Terraform's `api_port` default (8080); a test reads all three Terraform declarations.

Score components (S11, additive field `scoreComponents` in `rag-audit@1`):
- Shape per ranking plan: `{planId, metric, window, weights:[{metric,weight}], ranked:[{researcherId, rank, value, components:[{metric,value}]}]}`. IDs, names and numbers only; the value is the stored metric fact, never model-computed.
- Absent in Phase 9 records; the writer omits it when None and writes it last when present.
