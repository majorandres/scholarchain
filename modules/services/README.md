# services: the RESTful microservices (Phase 10)

`services` is the runtime composition root. Routes are thin: a handler parses the request, calls
one application service and maps the result. Retrieval, ranking, synthesis and verification stay
in `rag` (`Runtime.answer`) and in the `storage` ports. One image serves three route groups.

Everything is JDK `com.sun.net.httpserver.HttpServer` with uPickle JSON and bounded
`ThreadPoolExecutor`s (decision S1: no new dependency). Versioning is by path: every API route
starts with `/v1`.

## Routes

<!-- route-table:begin -->
| Method | Path | Group | Success | Execution |
|---|---|---|---|---|
| GET | `/healthz` | always on | 200 | front thread |
| GET | `/readyz` | always on | 200, 503 | front thread |
| GET | `/metrics` | always on | 200 | front thread |
| POST | `/v1/query` | query | 200, 202 | front thread validates and admits; the job runs on the query executor |
| GET | `/v1/jobs/{jobId}` | query | 200 | front thread, deadline `services.evidence.timeoutMs` |
| GET | `/v1/jobs/{jobId}/result` | query | 200, 202 | front thread, deadline `services.evidence.timeoutMs` |
| GET | `/v1/explain/{queryId}` | query | 200 | front thread, deadline `services.evidence.timeoutMs` |
| GET | `/v1/evidence/{evidenceId}` | evidence | 200 | evidence executor, `services.evidence.timeoutMs` |
| GET | `/v1/graph/nodes/{nodeId}` | graph | 200 | graph executor, `services.graph.timeoutMs` |
| GET | `/v1/graph/nodes/{nodeId}/neighbors` | graph | 200 | graph executor, `services.graph.timeoutMs` |
<!-- route-table:end -->

IDs contain `:` and, for researchers, `/` (`dblp:homepages/r/R03`). Percent-encode an ID in a path
(`dblp%3Ahomepages%2Fr%2FR03`). A malformed or unknown ID in a path is `404 NOT_FOUND`.

Request and response examples for every route, including every error code, are in
[`src/test/resources/contracts/`](src/test/resources/contracts/manifest.json). `ContractSpec`
parses every example, runs each one against the service with fakes, and compares the status and
the shape of the body, so `sbt check` fails when an example and the code differ.

### POST /v1/query

```json
{"question": "string", "mode": "sync" | "async", "retrievalMode": "fused" | "graph" | "vector", "constraints": {"window": "all", "topK": 10, "researcherIds": [], "operations": []}}
```

- `retrievalMode` is optional and defaults to `fused`. It is a top-level field, not a constraint.
  `graph` and `vector` run one retrieval path only (for experiments). Any other value, or a value
  that is not a string, is `400 INVALID_REQUEST` and the response never repeats it. The mode is
  part of the idempotency body hash, so the same `Idempotency-Key` with another mode is `409
  IDEMPOTENCY_KEY_REUSED`. The mode, and the request and trace IDs of the HTTP request, are
  recorded in the audit record (`rag-audit@1`).

- `question` is a non-empty string of at most `rag.runtime.maxQuestionChars`. `mode` is required
  and is exactly `sync` or `async`. `constraints` is optional and may hold only `window` (a
  `spark.windows` key), `topK` (1 to `rag.limits.maxResults`), `researcherIds` (the way a caller
  settles an ambiguous name: "Wei Wang" lists candidates, the caller asks again with the chosen ID)
  and `operations` (a list of `QueryOperation` names). Constraints are applied by `rag` after
  planning, never in a prompt.
- Validation order: body size (413, checked while reading, never buffering more than the limit,
  and refused before any byte is read when `Content-Length` is over it, or after `max + 1` bytes
  when no length is declared, with `Connection: close`), UTF-8 and JSON (400
  `INVALID_JSON`), the shape of the body (400 `INVALID_REQUEST`), then unknown top-level fields,
  constraints and the question length (422 `UNSUPPORTED_CONSTRAINT`, naming the field).
- **A query is a job from the start (P5).** `sync` waits up to `services.query.syncTimeoutMs` and
  answers `200` with the answer. When the time passes it answers `202` with the job reference, and
  the job keeps running; it is never cancelled and never `504`. `async`, or a `sync` request that
  finds every query thread busy while the queue has room, answers `202` at once. A full queue is
  `429 OVERLOADED`. A `202` carries `Location: /v1/jobs/{jobId}`.
- **An abstention is an answer (P4):** `200` (or a SUCCEEDED job), never an error status.
  `AMBIGUOUS_RESEARCHER` lists candidates; `RESEARCHER_NOT_FOUND`, `NO_VALID_PLAN`,
  `INSUFFICIENT_EVIDENCE` and `TOKEN_BUDGET_EXCEEDED` are answers too.
- **The answer status (P9, H14).** `answer.answerStatus` is the weakest verification status over
  the claims kept in the answer. Claims the verifier removed stay in `answer.claims` with their own
  status, so a reader sees both. The meaning is the Phase 9 one and has not changed.
- **Idempotency (S4).** With an `Idempotency-Key` header (1 to 128 characters from
  `A-Za-z0-9._~:=-`; anything else is 400 `INVALID_REQUEST`) the service claims a record keyed by
  the caller and the key (conditional create in the QuerySession table) before it creates the job.
  The same key with the same body (canonical JSON hash, so key order and spacing do not matter)
  replays the original: the same `queryId` and `jobId`, `200` with the answer when the job
  SUCCEEDED, otherwise `202`, with `Idempotent-Replayed: true`. The same key with another body is
  `409 IDEMPOTENCY_KEY_REUSED`. Concurrent identical requests start exactly one job. The record
  lives `services.idempotency.ttlSeconds`. **A POST without `Idempotency-Key` is allowed and gets
  fresh IDs every time**; nothing is recorded. The record stores a hash of the caller, never the
  identity. While the service is not ready or a breaker is open, a query is refused with 503 before
  any record is claimed. **A claim never leaves a caller with a job that does not exist.** The
  claim is stored before the job, so it can outlive a failed or never-run job creation (the create
  failed, the task died, or the job expired before its claim did). A request that finds a claim
  with the same body waits at most one table call for the job; if there is none, it creates the job
  again by the conditional create (the job ID is derived from the query ID, so concurrent replayers
  create at most one job), starts it, and logs `job-recreated`. A claim whose `queryId` is the one
  this very request generated is the caller's own claim (a retried conditional put that had
  landed), not a replay: the job is started. A job re-run this way gets the same `queryId`, so its
  audit record is written once and a later difference is reported as not persisted (below).
  `services.idempotency.ttlSeconds` should not exceed `rag.runtime.sessionTtlSeconds`; this is not
  validated (the loader is in `core`), and the recreation above keeps a longer claim safe.

### Jobs, explain, evidence, graph

- `GET /v1/jobs/{jobId}`: `state` (`QUEUED`, `RUNNING`, `SUCCEEDED`, `FAILED`), `createdAt`,
  `updatedAt`, `stage`, `error` (`code` and `message`), `resultLink` and the `queryId`. A running
  job refreshes `updatedAt` at each stage, so a QUEUED or RUNNING job whose `updatedAt` is older
  than `services.jobs.staleAfterMs` reads as `FAILED` with `JOB_ABANDONED` (its task died).
- `GET /v1/jobs/{jobId}/result`: the answer (`200`) when SUCCEEDED; the job's own error, with the
  status of its code, when FAILED; **`202` with the job status and `Retry-After: 1` while it is not
  finished** (not 409: the work is in progress).
- `GET /v1/explain/{queryId}`: the audit record (`rag-audit@1`): the query plans, the stages with
  latency, prompt and schema versions with sha256, the model, the token counts, the evidence IDs,
  the score components (the stored metric values a ranking used), and each claim's verification
  status and the answer status. Never thinking text, retrieved text, the question text or a key. A
  query that is unknown, expired or not audited yet is `404`.
- `GET /v1/evidence/{evidenceId}`: from the ID alone. The evidence type, subject IDs, window and
  metric version, the provenance and source record ID, the source URI (`s3Pointer`), the graph
  evidence pointer, the content hash, and the compact supporting content, capped at
  `services.evidence.maxSupportChars` (`support.truncated` says when it was cut).
- `GET /v1/graph/nodes/{nodeId}`: label, ID and display properties.
- `GET /v1/graph/nodes/{nodeId}/neighbors?edgeType=&window=&limit=&cursor=`: depth 1 only.
  `edgeType` is required (`COAUTHORED_WITH` or `AUTHORED`), `window` is a `spark.windows` key
  (default: the widest), `limit` is 1 to `services.graph.maxPageSize` (default: the maximum),
  `cursor` is the opaque `nextCursor` of the previous page, bound to its edge type and window.
  Edges are ordered by edge ID, so paging is deterministic. Every bad parameter is
  `422 UNSUPPORTED_CONSTRAINT` naming it. An unknown node is 404, a node with no such edge is an
  empty page.

## Errors

Every error body is exactly the following, and both IDs are also response headers
(`X-Request-Id`, `X-Trace-Id`) on every response, health and 404 included.

```json
{"error": {"code": "...", "message": "...", "requestId": "...", "traceId": "...", "retryable": false}}
```

The message is fixed text. It never holds a stack trace, stored query text, a key or an
environment value. `/readyz` is a status report, not an error: its 503 body is
`{"status": "not_ready", "reasons": [{"code", "subjects"}], "requestId", "traceId"}`.

<!-- status-table:begin -->
| Code | Status | Retryable |
|---|---|---|
| `INVALID_JSON` | 400 | false |
| `INVALID_REQUEST` | 400 | false |
| `UNAUTHENTICATED` | 401 | false |
| `NOT_FOUND` | 404 | false |
| `METHOD_NOT_ALLOWED` | 405 | false |
| `REQUEST_TIMEOUT` | 408 | true |
| `IDEMPOTENCY_KEY_REUSED` | 409 | false |
| `PAYLOAD_TOO_LARGE` | 413 | false |
| `UNSUPPORTED_CONSTRAINT` | 422 | false |
| `OVERLOADED` | 429 | true |
| `INTERNAL` | 500 | false |
| `DEPENDENCY_UNAVAILABLE` | 503 | true |
| `JOB_ABANDONED` | 503 | true |
| `TIMEOUT` | 504 | true |
<!-- status-table:end -->

This table is generated from the code's mapping (`ErrorCode.table`) and checked against it by
`ReadmeSpec`. `INVALID_REQUEST`, `METHOD_NOT_ALLOWED` and `REQUEST_TIMEOUT` are additions to the
examples of S7.

## Timeout, retry and circuit breaker policy

| Level | Setting | Behaviour |
|---|---|---|
| Evidence route | `services.evidence.timeoutMs` | `504 TIMEOUT` |
| Graph routes | `services.graph.timeoutMs` | `504 TIMEOUT` |
| Job and explain reads | `services.evidence.timeoutMs` | deadline for retries; the table client enforces its own timeout |
| Request read (line, headers, body) | `services.http.requestReadTimeoutMs` (1000 to 60000, default 5000) | the connection is closed. The body of every request, whatever its method, is consumed under this deadline. The interrupt that ends a blocked read closes the socket, so the client sees a closed connection. The access line and the metrics record `408` with `"outcome":"READ_TIMEOUT"` and `"delivered":false`. A deadline that expires just after a complete body is read gets a `408 REQUEST_TIMEOUT` (retryable) with `Connection: close` (`"delivered":true`), and the request is not run. A body over the size limit is not read to its end: see "Slow clients" |
| Synchronous query | `services.query.syncTimeoutMs` | `202` with the job reference; the job continues (P5) |
| Graph call | `rag.limits.graphTimeoutMs` (Neptune adapter) | typed `GraphTimeout`, never retried |
| Tables call | `services.downstream.tablesTimeoutMs` (SDK call timeout) | transient, retried when idempotent |
| Vectors and text objects | `services.downstream.vectorsTimeoutMs` (SDK call timeout) | transient, retried when idempotent |
| Model call | `services.downstream.llmTimeoutMs` (SDK request timeout) | never retried by the service (the SDK policy retries 429 and 5xx) |

A route timeout exceeds the single longest downstream call the route makes (decision D-1), which
`ConfigLoader` validates (`graph.timeoutMs` > `rag.limits.graphTimeoutMs`, `evidence.timeoutMs` >
`downstream.tablesTimeoutMs`, `jobs.staleAfterMs` > `2 * llmTimeoutMs`).

- **Retries:** at most `services.retry.maxAttempts` attempts in total, only for idempotent reads
  (graph reads, table `get`, evidence reads), only when `StorageFailure.isTransient`, with
  jittered backoff between `retry.baseDelayMs` and `retry.maxDelayMs` (doubling, capped), and only
  when the route's remaining deadline can hold the wait and one more full downstream call. The
  model and a `GraphTimeout` are never retried. Only these table writes are retried, and each in
  a bounded way: inside a query job, the write-once audit put (`EvidenceBundles.write`) and the
  evidence-item puts (`writeItems`), at most `services.retry.maxAttempts` attempts in all, on a
  transient failure only and without a route deadline (N7). That is safe because a duplicate that
  already landed reads as `Unchanged`. `persistFinal` retries the terminal job write within the
  same bound (N3). Every other table write (the job create and its progress updates, the
  idempotency claim, the session summary) is one attempt. Otherwise nothing in a query job is
  retried by the service (no route deadline): `rag` turns a failed graph read into a labelled
  abstention.
  **The services guard is the only retry layer.** In `--store aws` every storage adapter (tables,
  Neptune, S3, S3 Vectors) is built with a single-attempt `RetryPolicy`
  (`AwsBackends.storageRetry`: `storage.retry` with `maxAttempts = 1`), and the SDK's own retries
  are off, so one guarded read makes at most `services.retry.maxAttempts` calls and a conditional
  write makes one. `storage.retry.*` still governs the batch loaders.
- **Circuit breakers:** one each for `graph`, `vectors`, `tables` and `llm`. A breaker opens after
  `services.breaker.failureThreshold` consecutive failures and stays open `services.breaker.openMs`;
  then one trial call decides. While open, a call fails fast with `503 DEPENDENCY_UNAVAILABLE`.
  A data-shape error (a corrupt record) does not count as a failure. Any other `Throwable` during
  a call, including the `InterruptedException` of the route watchdog's `cancel(true)` and a fatal
  error, releases the half-open trial and counts as a failure (the thread's interrupt flag is
  restored), so a breaker cannot stay half-open with its trial taken.
- **Bulkheads:** each group has its own bounded executor (`services.<group>.threads` and `queue`).
  A full queue is `429 OVERLOADED`. The query group's executor runs the workflow jobs; its cheap
  table-backed routes (job status, result, explain) run on the front pool, so polling never queues
  behind a running job. The front pool is as wide as all group threads plus all group queues (see
  "Slow clients" below) and does only validation, admission and hand-off.

## Health, readiness, metrics

- `GET /healthz` is 200 whenever the process can serve HTTP.
- `GET /readyz` is 503 with reason codes, never values and never host paths, while any of these
  holds. Which apply depends on the groups that run (the query group needs all of them).

  | Code | Subjects | Meaning |
  |---|---|---|
  | `PROMPTS_MISSING` | prompt file names under `prompts` | a prompt or schema file is missing |
  | `PROMPTS_INVALID` | the file name | the file's declared version differs from its name, or it does not parse |
  | `ANTHROPIC_KEY_MISSING` | `ANTHROPIC_API_KEY` | `llm.provider` is anthropic and the variable is not set |
  | `VOYAGE_KEY_MISSING` | `VOYAGE_API_KEY` | `embedding.provider` is voyage and the variable is not set |
  | `GRAPH_UNAVAILABLE` | none | the graph snapshot cannot be read (a startup check, repeated until it passes) |
  | `BREAKER_OPEN` | `graph`, `vectors`, `tables`, `llm` (the required ones) | a required breaker is open; HALF_OPEN is ready, so traffic can probe |

  Key variables are checked for presence only. A value is never read into a response or a log.
  Key checks are skipped only for a replayed or fake model (the `fixture` store), and that mode
  refuses to start unless `auth.mode` is `local` on a loopback address, so they cannot be switched
  off in `gateway` mode.
- `GET /metrics` is JSON: `requests` (route, status, count), `latencyMs` per route group (count,
  p50, p95, p99, max over the last 1024 requests), `jobs` (QUEUED and RUNNING now, SUCCEEDED and
  FAILED since start, in this process), `breakers` (state per downstream) and `executors`
  (threads, active, queue depth and capacity per group). No identity and no configuration value.
  The same counters are logged as one JSON line every `services.metrics.logIntervalMs`.
- Logging: slf4j and logback, one JSON object per line. One access line per request (request ID,
  trace ID, route template, status, latency, and the first 8 hex characters of the sha256 of the
  caller). Never a key, a full caller identity, a question or a body.
- **The S8 link.** The audit record carries no request or trace ID. One `query-accepted` line per
  accepted query links them: `{"event":"query-accepted","queryId","jobId","requestId","traceId"}`.
  It is logged for every job that is created and started: sync and async, the `202` fallback of a
  sync request, and a replay that recreates a missing job. (A replay that finds its job is not a
  new job and logs nothing new.) The `job-failed`, `job-write-failed`, `job-final-write-failed`,
  `job-recreated` and `evidence-not-persisted` lines carry the same four IDs.
- **Evidence not persisted (M4).** When the audit record or the evidence items of an answer were
  not stored (a table failure, `ItemTooLarge`, an audit conflict), the answer is still `200` and
  SUCCEEDED, but `GET /v1/explain/{queryId}` and `GET /v1/evidence/{id}` can answer `404` for it.
  The service says so: a `warn` line `evidence-not-persisted` with the four IDs, the failing
  `parts` (`audit`, `items`) and the failure `kinds` (class names only); the counters
  `evidenceWriteFailures.audit` and `.items` in `/metrics`; and on the sync response and
  `GET /v1/jobs/{jobId}/result` the fields `"evidencePersisted": false` and
  `"evidenceNotPersisted": ["audit"]`. Both fields are absent when everything was stored. The
  field is kept in memory for the last 4096 answers of this process: a result read from another
  task or after a restart does not show it, the log line and the counter are the durable signal. A
  durable field on the job record belongs to `core` (reported, not changed here).

## Known limits

- **Evidence IDs do not include the run ID (m3).** `GET /v1/evidence/{id}` returns the provenance
  (`runId`) of the run that first stored the item. With one served graph run (V-H1) this matches
  the answer's run. Changing it would change the evidence IDs and break the Phase 9 recording
  replay.
- A job's `evidencePersisted` signal is process-local (see above).
- **A failed or abandoned job keeps its key (N2 with m5).** If a job's create reports an error
  after the item landed, or its task dies before the job starts, the same `Idempotency-Key`
  returns that FAILED job until the claim expires. The failure is visible, and the client
  recovers by sending a new `Idempotency-Key`.
- **Slow clients (D4).** The JDK HTTP server reads each request on a front thread. A per-request
  deadline (`services.http.requestReadTimeoutMs`) interrupts that thread, which closes the
  connection. The deadline covers the request line, the headers and the whole body of every
  method: a body within the limit, including a GET that declares a small one, is read to its end
  under the deadline before any reply, because closing an exchange with unread bytes makes the JDK
  server read them with no deadline of its own (F1). An over-limit body is not read to its end.
  For any method, a declared `Content-Length` over the limit gets `413 PAYLOAD_TOO_LARGE` with
  `Connection: close` before any byte is read, and an undeclared (chunked) body gets it after
  `max + 1` bytes. The reply is written on the front thread while the deadline is still armed, so
  the close-time drain of the unread rest is bounded by the deadline (N2). A POST gets this reply
  after authentication and routing, any other method before them. The front pool is as wide as all group threads plus all group queues, so stalled
  connections wait out their deadline without starving `/healthz`. More concurrent stalled
  connections than that width can still delay callers until the deadline passes. A connection
  limit belongs to API Gateway or the load balancer.

## Authentication

API Gateway authenticates the caller (`AWS_IAM`, SigV4); the service never sees credentials.
`services.auth.mode`:

- `gateway`: every `/v1/*` request needs a non-empty `x-scholarchain-caller` header (at most 512
  characters), else `401 UNAUTHENTICATED`. API Gateway sets the header from the caller's IAM
  identity and overwrites any value the client sends. The value is the caller for idempotency; it
  is logged only as a sha256 prefix.
- `local`: tests and local runs. Every request is the caller `local`, and the service refuses to
  start with a bind address that is not loopback.

`/healthz`, `/readyz` and `/metrics` need no header and return no identity.

## Dependency graph

```text
services -> core      (config, records, IDs, ServicesConfig, JobRecord, IdempotencyRecord, RagAuditRecord)
services -> rag       (Runtime.answer, Readiness, PromptAssets, LlmPort adapters, LocalWiring layout)
services -> storage   (GraphReader, QuerySessions, EvidenceBundles, QueryJobs, IdempotencyClaims, AWS adapters)

downstreams: graph (Neptune) | tables (DynamoDB: QuerySession, EvidenceBundle)
             vectors (S3 Vectors, S3 text) | llm (Anthropic or Bedrock; Voyage for the question vector)
```

`services` never depends on `hadoop`, `entityResolution` or `sparkAnalytics`.

## Deployment shape

- **Groups (S2).** The course deployment runs all three groups in the one `api` ECS service, as
  Terraform defines it. Splitting them into separate ECS services is a configuration change
  (`ServiceMain --groups query`, `--groups evidence,graph`), not a code change: a route of a group
  that is not running is `404 NOT_FOUND`. Phase 13 decides whether to split.
- **No query queue (S3).** The asynchronous path runs in-process on the query executor and its
  state is durable in the QuerySession table, so any task can answer `GET /v1/jobs/{jobId}`. No SQS
  queue is used. An SQS query queue is a Phase 13 option, not a change.

## ServiceMain

```text
ServiceMain [--groups query,evidence,graph] --store fixture|file|aws
            [--prompts DIR] [--root DIR] [--fake GRAPH_DIR --vectors DIR --audit DIR]
```

Settings come from `scholarchain.conf` and `SCHOLARCHAIN_*` variables (`SCHOLARCHAIN_SERVICES_*`).
Exit code 2 for a refused start.

- `--store fixture`: the `benchmark-v1` world on in-memory fakes, the recorded model
  (`recording-v1.jsonl`, asking only recorded questions) and in-memory tables. Only with
  `services.auth.mode=local` on a loopback address. For tests and the local smoke run.
- `--store file`: the file-backed stores of `AskMain ask` with the real model and Voyage from the
  environment (keys are checked for presence only). `--fake`, `--vectors` and `--audit` are all
  required; only `--audit` is written. On the large r4 stores run it with `-J-Xmx9g` (P8).
- `--store aws`: the AWS adapters built from configuration: DynamoDB tables, Neptune, S3, S3
  Vectors, and the model. Building them makes no AWS call.

Local smoke run, fixture mode (the `SCHOLARCHAIN_*` names are placeholders, none is a real
resource):

```sh
SCHOLARCHAIN_SERVICES_AUTH_MODE=local SCHOLARCHAIN_SERVICES_HTTP_BIND_ADDRESS=127.0.0.1 \
SCHOLARCHAIN_SERVICES_HTTP_PORT=18080 ... \
  sbt "services/runMain org.scholarchain.services.ServiceMain --store fixture"
```

## Phase 13 items (infra-engineer)

- **API Gateway parameter mapping.** The `api` integration must overwrite the caller header with
  the authenticated identity: in `aws_apigatewayv2_integration`,
  `request_parameters = { "overwrite:header.x-scholarchain-caller" = "$context.identity.userArn" }`.
  Verify the variable name against the HTTP API documentation; `userArn` of an assumed role
  includes the session name, so idempotency keys are then per session.
- **ECS task:** container `command` `["--store", "aws"]` (add `--groups` to split),
  `SCHOLARCHAIN_SERVICES_AUTH_MODE=gateway`, the `SCHOLARCHAIN_*` settings, port 8080, health check
  on `/healthz`, readiness on `/readyz`.
- **IAM of the runtime role (tables):** `dynamodb:GetItem`, `PutItem` and `UpdateItem` on the
  QuerySession table (jobs, idempotency records, audit summary; `UpdateItem` is conditional on
  `expires_at`), `dynamodb:GetItem` and `PutItem` on the EvidenceBundle table (audit records and
  evidence items). The role also needs the Neptune read, S3 read of the text objects, S3 Vectors
  query and read, and the model access it already has.
