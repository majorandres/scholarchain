STATUS: COMPLETE
OWNER: service-engineer
WORK ORDER: Phase 10 wave 2, `modules/services/**` (docs/agent-runs/phase-10/prompt.md S1 to S14, P1 to P9; orchestrator-notes R-1 to R-12, D-1 to D-3).

FILES CREATED (all under modules/services/, nothing outside it was changed):
- modules/services/README.md
- modules/services/src/main/resources/logback.xml
- modules/services/src/main/scala/org/scholarchain/services/ApiJson.scala
- modules/services/src/main/scala/org/scholarchain/services/Backends.scala
- modules/services/src/main/scala/org/scholarchain/services/ErrorModel.scala
- modules/services/src/main/scala/org/scholarchain/services/HttpLayer.scala
- modules/services/src/main/scala/org/scholarchain/services/Infra.scala
- modules/services/src/main/scala/org/scholarchain/services/Metrics.scala
- modules/services/src/main/scala/org/scholarchain/services/QueryService.scala
- modules/services/src/main/scala/org/scholarchain/services/ReadServices.scala
- modules/services/src/main/scala/org/scholarchain/services/Resilience.scala
- modules/services/src/main/scala/org/scholarchain/services/ServiceApp.scala
- modules/services/src/main/scala/org/scholarchain/services/ServiceMain.scala
- modules/services/src/test/scala/org/scholarchain/services/AuthHealthSpec.scala
- modules/services/src/test/scala/org/scholarchain/services/ContractSpec.scala
- modules/services/src/test/scala/org/scholarchain/services/EvidenceGraphSpec.scala
- modules/services/src/test/scala/org/scholarchain/services/IdempotencySpec.scala
- modules/services/src/test/scala/org/scholarchain/services/JobsSpec.scala
- modules/services/src/test/scala/org/scholarchain/services/QueryApiSpec.scala
- modules/services/src/test/scala/org/scholarchain/services/ReadmeSpec.scala
- modules/services/src/test/scala/org/scholarchain/services/ResilienceSpec.scala
- modules/services/src/test/scala/org/scholarchain/services/TestKit.scala
- Contract examples, all in modules/services/src/test/resources/contracts/: manifest.json, healthz.response.json, readyz-ready.response.json, readyz-not-ready.response.json, query-sync.request.json, query-sync.response.json, query-idempotent.request.json, query-idempotent-first.response.json, query-async.request.json, query-async.response.json, query-abstention.request.json, query-abstention.response.json, query-unsupported-constraint.request.json, job.response.json, job-result.response.json, job-result-pending.response.json, explain.response.json, evidence.response.json, graph-node.response.json, graph-neighbors.response.json, metrics.response.json, error-invalid-json.response.json, error-invalid-request.response.json, error-unsupported-constraint.response.json, error-payload-too-large.response.json, error-idempotency-key-reused.response.json, error-not-found.response.json, error-method-not-allowed.response.json, error-overloaded.response.json, error-dependency-unavailable.response.json, error-job-abandoned.response.json, error-timeout.response.json, error-internal.response.json, error-unauthenticated.response.json
FILES MODIFIED: none.

OUTPUTS (logs, not part of the change), all under modules/services/target/:
- p10-w2-services-check.log (final full `sbt check`, exit file p10-w2-services-check.exit = exit=0)
- p10-w2-services-red1.log (red, 25 of 80 fail), p10-w2-services-red2.log (red, 10 of 80 fail), p10-w2-services-red3.log (red, JobsSpec, the backwards-clock test)
- p10-w2-services-iter1.log to iter3.log, testcompile1.log, compile1.log to compile3.log, fmt1.log (iteration runs)
- Smoke run: p10-w2-smoke-server.log, p10-w2-smoke-healthz.txt, p10-w2-smoke-readyz.txt, p10-w2-smoke-query.txt, p10-w2-smoke-evidence.txt, p10-w2-smoke-explain.txt, p10-w2-smoke-replay.txt, p10-w2-smoke-metrics.txt (each holds the curl -si response)
- p10-w2-services-cp.log (the runtime classpath that the smoke command uses)

COMMANDS RUN (all observed):
- `sbt -batch services/compile`, `services/Test/compile`, `services/test` (3 iterations), `services/testOnly ...ContractSpec`, `services/scalafmtAll`, `services/testOnly ...JobsSpec`, `export services/Runtime/fullClasspath`.
- Red runs: temporary mutations made with Edit, then `services/test`; every mutation was reverted with Edit (`grep -rn MUTATION modules/services/src` is empty).
- Smoke: `java -cp <classpath> org.scholarchain.services.ServiceMain --store fixture` in the background on 127.0.0.1:18080, and `curl` to 127.0.0.1 only. I stopped the process with `kill` of my own java process. No ServiceMain or sbt process is running now.
- Final: `sbt -batch check`, one run, no timeout wrapper, started after my last source change. It ended `[info] Test marker updated after 9 passing test tasks` and `[success] Total time: 849 s`, exit 0.
- `sha256sum` of the benchmark files, read only.
- Blocked by the guard: one command that wrote to `$O` (W4). Not worked around; I reran with literal paths. No AWS, Anthropic or Voyage call, no key read. I changed files only with Write and Edit.

TEST RESULTS:
- Final `sbt check`, per test task (all 0 failed, 0 errors): core 343; storage 372 (1 ignored); entityResolution 212; entityResolutionKeys 57; rag 430; **services 81**; hadoop 482; spark-related 201 and 291 (not attributed by project, as in earlier reports); integrationTests 50 (1 ignored). `scalafmtCheckAll` ran inside check and passed.
- services 81 = QueryApiSpec 15, AuthHealthSpec 18, ResilienceSpec 16, EvidenceGraphSpec 10, IdempotencySpec 7, ContractSpec 7, JobsSpec 4, ReadmeSpec 4. Tests use real HTTP on 127.0.0.1 with an ephemeral port.
- Each spec test and the test that covers it (names are the munit titles):
  - Successful synchronous query: QueryApiSpec "successful synchronous query: 200 with an evidence-backed answer".
  - Asynchronous path: QueryApiSpec "asynchronous query path: 202, then the job SUCCEEDED, then the result", plus "a job that is not finished: its result is 202, an unknown or malformed job is 404".
  - Invalid JSON: QueryApiSpec "invalid JSON: 400 INVALID_JSON with both IDs", plus "a body of the wrong shape: 400 INVALID_REQUEST".
  - Unsupported constraint: QueryApiSpec "unsupported query constraint: 422 UNSUPPORTED_CONSTRAINT names the field", plus "constraints are applied by the runtime ...".
  - Missing evidence: EvidenceGraphSpec "missing evidence: 404 NOT_FOUND for an unknown and a malformed ID, with both IDs".
  - Idempotent repeated request: IdempotencySpec "the same key and the same body replay the original ...", "a replay of a job that is still running ...", "the same key with a different body: 409 ...", "different callers with the same key do not share a record (gateway mode)", "a POST without Idempotency-Key gets a fresh query ID every time", "a malformed Idempotency-Key: 400 INVALID_REQUEST", and "concurrent identical requests start exactly one job" (12 parallel requests: one query ID, one job ID, one request without the replay header, 11 with it, and the model called exactly twice, once for the planner and once for the synthesis).
  - Timeout and downstream failure: ResilienceSpec "an evidence lookup that is too slow: 504 TIMEOUT ...", "a graph read that is too slow: 504 TIMEOUT", "a graph timeout from the adapter is 504 and is not retried", "a timeout of a table call is 504", "a transient failure is retried ...", "a transient failure that persists: at most maxAttempts, then 503", "a downstream failure that is not transient is 500 INTERNAL ...", "the breaker opens, calls fail fast with 503, /readyz reflects it, then it recovers", "the graph breaker opens ...", "a model that keeps failing opens the llm breaker ...", "the front pool and the bulkheads are bounded: a full evidence queue is 429", "bulkheads isolate the groups". The slow fake LLM (P5) is QueryApiSpec "a slow model: a sync query returns 202 and the job still succeeds (P5, no cancellation)".
  - Unauthorized: AuthHealthSpec "gateway mode: every /v1 request without the caller header is 401 UNAUTHENTICATED with both IDs".
  - Health versus readiness: AuthHealthSpec "health versus readiness: a missing prompt file is 503 on /readyz with a reason code, 200 on /healthz", "a prompt file that is not what its name says is PROMPTS_INVALID", "no prompts directory at all is PROMPTS_MISSING", "a missing key variable is a reason code with the variable NAME, never a value", "the startup check: an unreadable graph is not ready, and recovers".
  - Full lifecycle with fakes: EvidenceGraphSpec "full lifecycle with fakes: POST sync, explain, every cited evidence ID resolves" (at least one VERIFIED claim that cites evidence), and "the lifecycle through the async path ...".
  - Extras: AuthHealthSpec "local mode refuses a public bind address at startup", "a fixture store or a substitute model is refused in gateway mode, so key checks stay on", "ServiceMain refuses a bad start with exit code 2 ...", "every error path carries the request ID and the trace ID" (nine error statuses, and each one is in the access log with both IDs), "no key value, full caller identity or environment value appears in any response or log line" (fake key and env values in the env map, 15 responses and every captured log line scanned), "request and trace IDs: ...". QueryApiSpec "a body over maxBodyBytes: 413 ..." (fixed length and chunked) and "a declared body length over the limit is refused before the body is read" (raw socket: 50 MB declared, 20 bytes sent, 413 within 3 s). EvidenceGraphSpec "graph pagination is deterministic across pages and bounded by the page size", "bad graph parameters: 422 ... naming the parameter", "the cursor round trip rejects tampering". ContractSpec and ReadmeSpec check the examples, the error table and the README against the code.
- Red evidence (the tests were written after the implementation, so I ran mutations, as rag-engineer did in wave 0; a real fail-first run against absent code does not exist for this wave):
  - red1.log: 13 behaviours disabled (idempotent replay, admission permit, stale-job read, both body-size checks, route timeout, breaker threshold, retry, key checks, support cap, request-ID reuse, cursor binding). **25 of 80 failed.**
  - red2.log: 6 more disabled (gateway auth, local-mode refusal, error-message leak, group gating, 409, llm breaker). **10 of 80 failed.**
  - red3.log: the backwards-clock fix disabled. 1 of 4 JobsSpec tests failed (the log shows every job write failing with MalformedItem). This is a real defect that the smoke run found, described under RISKS.
  - After the red1 and red2 runs I found that the local-mode refusal test passed with the first rule removed. A fixture backend was also refused by the second rule, so the test could not tell the rules apart. I added a real-provider case to that test (AuthHealthSpec). I did not re-run the mutation after that change. It was covered by the final check only.

VALIDATION RESULTS:
- Benchmark files read by path, read only, not copied. sha256 now: recording-v1.jsonl 94a30fde95dabede43519b36cae6c207899df2419c50daeac0f775f26e143a39, benchmark-v1.jsonl 248e35fc...8d34 and world.json d7593aef...c841. The last two equal docs/agent-runs/phase-09/benchmark-frozen-w2/SHA256SUMS. No new recording.
- Smoke run in fixture mode (final run): /healthz 200, /readyz 200, sync query 200 (status VERIFIED), evidence lookup 200, explain 200, the same Idempotency-Key replayed gives a 200 with `Idempotent-Replayed: true`, /metrics 200. The server log had no `job-` warning. In the first smoke run the replay answered 202 and the job record was stuck at stage `resolve`. I traced this to the wall clock moving backwards while a job ran (`updatedAt` before `createdAt` made every later write invalid). Job times are now monotonic and the new JobsSpec test covers it. I could not reproduce the clock step on demand, so the link between that first smoke run and this cause is inferred from the identical symptom in red3.log.
- No secret appears in any response or captured log: tested with fake key values, a fake environment value and a full caller identity.

ASSUMPTIONS (decisions I made where the work order was open; each is in the README):
1. Error codes added to the S7 list: `INVALID_REQUEST` (400: a body or parameter that is valid JSON but of the wrong shape, a bad Idempotency-Key, a malformed query string) and `METHOD_NOT_ALLOWED` (405, with `Allow`). `JOB_ABANDONED` is 503, retryable.
2. `mode` is required. Unknown top-level fields, constraint problems and a too-long question are 422 `UNSUPPORTED_CONSTRAINT` naming the field. A malformed Idempotency-Key is 400.
3. GET /v1/jobs/{id}/result while the job is not finished is **202** with the job status and `Retry-After: 1` (not 409). A FAILED job returns its own error with the status of its code.
4. /readyz and /healthz are status documents, not error bodies. The 503 body is `{"status":"not_ready","reasons":[{"code","subjects"}],"requestId","traceId"}`.
5. `services.retry.maxAttempts` counts total attempts (default 2 means one retry).
6. The query group's executor runs only the workflow jobs. POST validation, admission and hand-off, and the job, result and explain reads, run on a front pool sized from the three groups. Reason: polling must not queue behind a 60-second job. Those reads use `services.evidence.timeoutMs` as their deadline. A sync request that finds all query threads busy while the queue has room answers 202 at once; a full queue is 429. Admission uses a permit count equal to threads plus queue, taken before the idempotency claim, so an admitted job is never rejected by the executor and a refused request leaves no record.
7. The idempotency record stores status 202 always (there is no replace); the replay status comes from the job state.
8. A replay while the service is not ready or a breaker is open is 503 before any claim (a retry with the same key stays safe).
9. A graph neighbour page of an unknown node is 404 (checked only when the page is empty); a cursor is base64url of `["v1", edgeType, window, lastEdgeId]` and is bound to that edge type and window. `limit` defaults to the maximum page size, `window` to the widest.
10. `/readyz` requirements follow the running groups. Query needs prompts, keys (unless the model is a substitute), the graph snapshot check and the graph, tables and llm breakers. HALF_OPEN counts as ready so traffic can probe. Key checks are skipped only for the substitute model (the `fixture` store), and `ServiceApp` refuses to start `fixture` or a substitute model unless `auth.mode=local` on a loopback address, so they cannot be switched off in gateway mode.
11. `ServiceMain`: `file` is built in services from the same classes as `LocalWiring.fileBacked` (the layout check is `LocalWiring.layoutProblems`), not by calling it, because `fileBacked` needs the prompts at construction and builds an unguarded runtime. `aws` is composed from configuration (DynamoDB, Neptune, S3, S3 Vectors, model, Voyage), construction only, no AWS call (tested without calling readiness). So `aws` is supported; nothing is left as a "not yet supported" error. It has never run against AWS.
12. The Voyage embedder is not behind a breaker (the `vectors` breaker covers the vector store only). A graph or vector failure inside a running job becomes a labelled abstention, because `rag` catches it (Runtime.gatherPlans); only the LLM breaker and the pre-admission check give 503 for a query. The model path throws `DependencyUnavailable` when open, which fails the job.

RISKS:
- **S8 gap (route to domain-engineer then rag-engineer):** the audit record (`rag-audit@1`) has no request ID or trace ID field. They are in the job record and the access log. Adding them needs a core and rag change; I did not touch either.
- The JDK `HttpServer` has no read timeouts for slow clients. A client that declares a body and stalls holds one front thread. Front threads are bounded, with a caller-runs fallback. API Gateway in front limits this, but I did not set `sun.net.httpserver.maxReqTime`.
- A QUEUED job that waits longer than `jobs.staleAfterMs` in the queue reads as FAILED `JOB_ABANDONED` while it is still queued (the heartbeat starts when it runs). With the default queue of 16 and 4 threads this takes minutes of queue wait.
- Job updates are read-check-write with one writer (storage R1); the guard proxy is a JDK dynamic proxy over storage ports (a port method added later is guarded without a code change, but every method not listed as a read is breaker-only).
- The AWS adapters and the new openCypher templates are proven only against fakes and stubs (storage R2, Phase 14 live check). The fixture's AUTHORED edges carry no year, so an AUTHORED page is empty there (the test only shows the edge type is accepted).
- tests/adversarial/Q15Support.scala still has the stale forwarding wrapper that rag-engineer reported. It compiles and the integrationTests task passed; I did not touch it.
- The final-write retry and the job-write failure lines log class names only.

MANUAL ACTION REQUIRED: none. (The optional human r4 run: see the commands below.)
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: wave 3 (test-engineer `tests/integration/**` against `ServiceMain` fixture mode or `ServiceApp`/`Harness`-style construction, then service-engineer's smoke run, which I have already done once), then wave 4 code-reviewer. The full `sbt check` after my last change is green.

## Route table
| Method | Path | Group | Status codes |
|---|---|---|---|
| GET | /healthz | always on | 200 |
| GET | /readyz | always on | 200, 503 |
| GET | /metrics | always on | 200 |
| POST | /v1/query | query | 200, 202, 400, 401, 404 (group off), 405, 409, 413, 422, 429, 503 |
| GET | /v1/jobs/{jobId} | query | 200, 401, 404, 503 |
| GET | /v1/jobs/{jobId}/result | query | 200, 202 (not finished), 401, 404, the job's own error status when FAILED (500, 503, 504) |
| GET | /v1/explain/{queryId} | query | 200, 401, 404, 500 |
| GET | /v1/evidence/{evidenceId} | evidence | 200, 401, 404, 429, 500, 503, 504 |
| GET | /v1/graph/nodes/{nodeId} | graph | 200, 401, 404, 429, 500, 503, 504 |
| GET | /v1/graph/nodes/{nodeId}/neighbors | graph | 200, 401, 404, 422, 429, 500, 503, 504 |
Every response carries `X-Request-Id` and `X-Trace-Id`. IDs in a path are percent-encoded (`dblp%3Ahomepages%2Fr%2FR03`); a malformed or unknown ID is 404. 405 is returned (with `Allow`) for a known path with another method; an unknown path is 404.

## Status-code mapping (one table, `ErrorCode.table`, checked against the README by ReadmeSpec)
| Code | Status | Retryable |
|---|---|---|
| INVALID_JSON | 400 | false |
| INVALID_REQUEST | 400 | false |
| UNAUTHENTICATED | 401 | false |
| NOT_FOUND | 404 | false |
| METHOD_NOT_ALLOWED | 405 | false |
| IDEMPOTENCY_KEY_REUSED | 409 | false |
| PAYLOAD_TOO_LARGE | 413 | false |
| UNSUPPORTED_CONSTRAINT | 422 | false |
| OVERLOADED | 429 | true |
| INTERNAL | 500 | false |
| DEPENDENCY_UNAVAILABLE | 503 | true |
| JOB_ABANDONED | 503 | true |
| TIMEOUT | 504 | true |
Every error body is exactly `{"error":{"code","message","requestId","traceId","retryable"}}`; the message is fixed text. An abstention is an answer: 200 or a SUCCEEDED job, never an error status. `answer.answerStatus` is the weakest status over the claims kept; removed claims stay in `answer.claims` (P9, in the README).

## Timeout and retry policy
- Evidence route `services.evidence.timeoutMs` and graph routes `services.graph.timeoutMs`: a watchdog answers `504 TIMEOUT` and cancels the worker. Job, result and explain reads use `services.evidence.timeoutMs` as their deadline.
- Sync query: `services.query.syncTimeoutMs` is the wait; after it, `202` with the job reference, and the job is never cancelled and never 504.
- Per downstream: graph `rag.limits.graphTimeoutMs` (Neptune adapter, typed `GraphTimeout`, never retried); tables `services.downstream.tablesTimeoutMs` and vectors/S3 text `vectorsTimeoutMs` (SDK call timeouts through `AwsClients`); model `llmTimeoutMs` (adapter parameter, never retried by the service). D-1: each route timeout exceeds its single longest downstream call (validated by the config loader).
- Retries: at most `services.retry.maxAttempts` attempts in total, only for idempotent reads (graph reads, table `get`, evidence reads), only when `StorageFailure.isTransient`, jittered backoff between `baseDelayMs` and `maxDelayMs`, and only when the route's remaining deadline holds the wait plus one more full downstream call. Table writes, the model and `GraphTimeout` are never retried. A query job has no route deadline, so the service retries nothing inside it.
- Breakers (graph, vectors, tables, llm): open after `services.breaker.failureThreshold` consecutive failures for `services.breaker.openMs`, then one trial call. Open means fail fast with `503 DEPENDENCY_UNAVAILABLE`. An injectable clock makes this deterministic in tests. A data-shape error (a corrupt record) does not count as a failure.
- Bulkheads: one bounded `ThreadPoolExecutor` per group (`services.<group>.threads` and `queue`); a full queue is `429 OVERLOADED`.

## Dependency graph
services -> core, rag, storage. Not hadoop, entityResolution or sparkAnalytics. Downstreams: graph (Neptune), tables (DynamoDB QuerySession and EvidenceBundle), vectors (S3 Vectors and S3 text), llm (Anthropic or Bedrock; Voyage for the question vector). No new dependency was added. The build and `integrationTests` edge to services compiled unchanged.

## Authentication
`services.auth.mode`. `gateway`: every `/v1/*` request needs a non-empty `x-scholarchain-caller` header (at most 512 characters, no control characters), else 401 UNAUTHENTICATED; the value is the caller for the idempotency record (stored only as `sha256:<hex>`) and appears in logs only as the first 8 hex characters of that hash. `local`: every request is caller `local`, and startup refuses a non-loopback bind address with exit code 2. /healthz, /readyz and /metrics need no auth and return no identity, configuration or environment value.

## ServiceMain
```text
ServiceMain [--groups query,evidence,graph] --store fixture|file|aws
            [--prompts DIR] [--root DIR] [--fake GRAPH_DIR --vectors DIR --audit DIR]
```
- `--groups`: any subset (default all); a route of a group that is not running is 404; health, readiness and metrics are always on.
- `--store fixture`: benchmark-v1 world on in-memory fakes, `recording-v1.jsonl` as the model (a recorded question can be asked repeatedly: the replay restarts when it has no further reply), in-memory tables. Only with auth local on loopback.
- `--store file`: the file-backed stores of `ask`; `--fake`, `--vectors`, `--audit` are all required (nothing defaults to a kept store); only `--audit` is written; real model and Voyage from the environment (presence checked only). For the large r4 stores run it with `-J-Xmx9g` (P8).
- `--store aws`: AWS adapters from configuration.
- `--prompts`: default is the nearest `prompts` above the working directory (`/app/prompts` in the image). Exit code 0 after a clean stop, 2 for a refused start.
- Local smoke command, fixture mode (the placeholder values are the ones I used; port 18080), after `sbt services/compile`:
```sh
env SCHOLARCHAIN_AWS_REGION=smoke-region-1 SCHOLARCHAIN_BUCKET_RAW=smoke-raw SCHOLARCHAIN_BUCKET_CURATED=smoke-curated SCHOLARCHAIN_BUCKET_GRAPH=smoke-graph SCHOLARCHAIN_BUCKET_RAG=smoke-rag SCHOLARCHAIN_BUCKET_ARTIFACTS=smoke-artifacts SCHOLARCHAIN_BUCKET_LOGS=smoke-logs SCHOLARCHAIN_BUCKET_REPORTS=smoke-reports SCHOLARCHAIN_VECTOR_BUCKET=smoke-vectors SCHOLARCHAIN_TABLE_PREFIX=smoke SCHOLARCHAIN_NEPTUNE_ENDPOINT=neptune.smoke.invalid SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN=arn:aws:iam::000000000000:role/smoke SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID=smoke-model SCHOLARCHAIN_ANTHROPIC_SECRET_ID=smoke/anthropic SCHOLARCHAIN_VOYAGE_SECRET_ID=smoke/voyage SCHOLARCHAIN_SERVICES_AUTH_MODE=local SCHOLARCHAIN_SERVICES_HTTP_BIND_ADDRESS=127.0.0.1 SCHOLARCHAIN_SERVICES_HTTP_PORT=18080 \
  sbt "services/run --store fixture"        # or: java -cp "<classpath>" org.scholarchain.services.ServiceMain --store fixture
curl -si http://127.0.0.1:18080/healthz
curl -si http://127.0.0.1:18080/readyz
curl -si -X POST http://127.0.0.1:18080/v1/query -H 'Content-Type: application/json' -H 'Idempotency-Key: smoke-1' -d '{"question":"Who are Alice Archer'"'"'s direct coauthors?","mode":"sync"}'
curl -si "http://127.0.0.1:18080/v1/evidence/<an evidenceId from the answer>"
```
The smoke I ran used the `java -cp` form (sbt prints `[success]` at once for `run` only when the server stops; `services/run` is unforked per the build). The exact classpath used is the last line of p10-w2-services-cp.log. Optional human run on the r4 stores: same placeholders plus real keys (checked for presence only), `--store file --fake modules/storage/target/w3-fake-r1 --vectors modules/rag/target/w3-store --audit <a NEW directory>` and `-J-Xmx9g` through sbt, and the `XDG_RUNTIME_DIR` export you used for `ask`. I did not run this.

## Readiness reason codes
PROMPTS_MISSING (subjects: file names under prompts), PROMPTS_INVALID (the file), ANTHROPIC_KEY_MISSING (`ANTHROPIC_API_KEY`), VOYAGE_KEY_MISSING (`VOYAGE_API_KEY`), GRAPH_UNAVAILABLE (no subject; the snapshot check, repeated until it passes), BREAKER_OPEN (subjects: required downstream names). Names only, never values or host paths.

## Metrics shape (GET /metrics, also logged as one JSON line every `services.metrics.logIntervalMs`)
`{"requests":[{"route","status","count"}], "latencyMs":{"<group>":{"count","p50","p95","p99","max"}}, "jobs":{"QUEUED","RUNNING","SUCCEEDED","FAILED"}, "breakers":{"graph","vectors","tables","llm"}, "executors":{"<group>":{"threads","active","queueDepth","queueCapacity"}}}`. Percentiles are over the last 1024 requests of a group (groups: query, evidence, graph, ops). Jobs QUEUED and RUNNING are current; SUCCEEDED and FAILED are since start; all from this process. No identity or configuration value.

## Phase 13 items (infra-engineer; I changed no Terraform)
1. **API Gateway parameter mapping.** On the `aws_apigatewayv2_integration` of the `api` route, set `request_parameters = { "overwrite:header.x-scholarchain-caller" = "$context.identity.userArn" }`, so the header is the authenticated IAM identity and any client-sent value is overwritten. I could not check the exact context variable and `overwrite:` syntax against the AWS documentation; infra-engineer should verify. With an assumed role `userArn` includes the session name, so idempotency keys are then per session.
2. **ECS task:** container `command` `["--store","aws"]` (add `--groups` to split), `SCHOLARCHAIN_SERVICES_AUTH_MODE=gateway`, the existing `SCHOLARCHAIN_*` settings, port 8080 (= `services.http.port`), container health check `/healthz`, readiness `/readyz`, stdout to CloudWatch (logs are one JSON object per line).
3. **IAM of the runtime role (tables):** `dynamodb:GetItem`, `PutItem` and `UpdateItem` on QuerySession (jobs, idempotency records, audit summary; `UpdateItem` is conditional on `expires_at`), `GetItem` and `PutItem` on EvidenceBundle (audit records and evidence items). Also the Neptune read, S3 read of the text objects, S3 Vectors query/read, and model access; the Voyage call needs outbound internet.
4. Nothing else changes in Terraform: ports, queues and tables are as they are. The groups stay in one `api` service for the course deployment (a split is configuration, README S2 note). No SQS query queue (a Phase 13 option, README S3 note). Add the new openCypher templates (node and neighbour page) to the Phase 14 live Neptune check (storage R2).
