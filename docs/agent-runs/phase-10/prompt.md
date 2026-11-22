# Phase 10 — RESTful microservices

Work order: the course specification's Phase 10 text (README.md "Phase 10"), quoted verbatim below. It is followed by the ScholarChain decisions S1 to S14, which refine the spec text and take precedence where the two differ.

Phases 7, 8 and 9 are accepted (their `human-gate.md`). Their ports, adapters, fakes, `Runtime.answer` and records are used here as they are. The instructor's approval (`docs/agent-runs/instructor-approval-2026-11-19.md`) applies.

```text
Use the service-engineer agent to implement ScholarChain RESTful microservices in Scala 3.

Required services:

1. Query API
- POST /v1/query
- Validate request.
- Create query ID and idempotency record.
- Start synchronous or asynchronous Graph-RAG workflow.
- Return answer or job reference.

2. Jobs API
- GET /v1/jobs/{jobId}
- GET /v1/jobs/{jobId}/result
- Report state, timestamps, stage, errors, and result link.

3. Evidence API
- GET /v1/evidence/{evidenceId}
- Return provenance, source record, source URI, graph path or text pointer, and compact supporting content.

4. Graph exploration API
- GET /v1/graph/nodes/{nodeId}
- GET /v1/graph/nodes/{nodeId}/neighbors
- Bound depth, edge types, result count, and timeout.

5. Explain and audit API
- GET /v1/explain/{queryId}
- Return QueryPlan, stages executed, prompt versions, model versions, evidence IDs, score components, counters, and verification status.
- Do not return hidden chain-of-thought.

6. Operations endpoints
- GET /healthz
- GET /readyz
- GET /metrics when the deployment model permits it

Required HTTP behavior:
- JSON request and response contracts.
- Path-based API versioning.
- Request IDs and trace IDs.
- Idempotency-Key support for POST operations.
- Pagination or cursoring for graph neighborhoods.
- Timeouts, bounded retries, and circuit breakers.
- Typed error model.
- Authentication and authorization appropriate to the course deployment.
- No secrets or raw credentials in responses or logs.
- Thin routes; application logic belongs in services and ports.

Required tests:
- Successful synchronous query.
- Asynchronous query path.
- Invalid JSON.
- Unsupported query constraint.
- Missing evidence.
- Idempotent repeated request.
- Timeout and downstream failure.
- Unauthorized request.
- Health and readiness distinction.
- Full query-to-evidence lifecycle with fakes.

Run sbt check.
Report route table, status-code mapping, timeout policy, dependency graph, authentication method, and exact test counts.
```

Spec gate:
- Routes do not embed retrieval algorithms.
- Error responses include trace IDs.
- Health checks do not expose secrets.
- Request and response examples match contract tests.
- At least one end-to-end API test reaches an evidence-backed answer using bounded fixtures.

## Reconcile first
Phase 9's accepted code is the source of truth. Before wave 0, the orchestrator reads:
- `phase-09/human-gate.md` and `phase-09/decisions.md`;
- the `rag` runtime entry point (`Runtime.answer` or whatever it was named);
- the `storage` ports (`GraphReader`, `QuerySessions`, `EvidenceBundles`, `VectorStore`);
- the section "Carried from Phase 9" below, P1 to P9, checked against that code.

Where this prompt names a class, method or key differently from that code, the code wins, and the difference goes in `orchestrator-notes.md`. Stop only if a difference changes a decision below.

## What already exists (checked 2026-11-21)
- **`build.sbt`:** the `services` project exists, depends on `core`, `rag` and `storage`, and has slf4j, logback and the assembly settings. `dockerBuildLocal` builds the image `scholarchain/services:local` from the services assembly. `modules/services` has no source yet.
- **Terraform** (`infra/terraform/modules/runtime_compute`):
  - **Services:** one ingress ECS service `api` on container port `8080` (`var.api_port`), reached through an API Gateway HTTP API (`$default` route) over a VPC link;
  - **Auth:** the route uses `AWS_IAM` authorization (SigV4);
  - **Secrets:** the `api` task gets `ANTHROPIC_API_KEY` and `VOYAGE_API_KEY` from Secrets Manager;
  - **Other tasks:** the `worker` service scales on the `embedding-work` queue, and `loader` is a one-off task.
- **Queues and tables:**
  - the queues are `embedding-work` and `graph-load`; there is no query queue;
  - the DynamoDB tables include query sessions (hash `session_id`, TTL `expires_at`) and evidence bundles (hash `query_id`, attribute `bundle_id`).

## Carried from Phase 9 (human, 2026-11-21)
These come from Phase 9's run: `phase-09/orchestrator-notes.md` (D10, D18, D20 to D22), `phase-09/decisions.md` (H3, H8, H9) and the human's wave-3 `ask` runs. The reconcile step checks each one against the accepted Phase 9 code. A name that differs follows the code.
- **P1. Prompts ship with the image (D22).**
  - **The problem:** `rag` loads the prompt and schema files from `prompts/` by path, relative to the working directory.
  - **Wave 0, build-engineer:** the `scholarchain/services:local` image contains `prompts/`, and the service starts in the directory where the loader finds it. The prompt sha256 values in the audit must stay the same as Phase 9's.
  - **The report shows:**
    - the image's file listing, if Docker is available to the agent;
    - otherwise the build lines that copy `prompts/`.
  - **At startup:** a missing prompt file makes `/readyz` fail.
- **P2. The audit record moves to core (D10).** D10 said the audit record moves to core once services must parse it, and S11 does.
  - **Wave 0:**
    - domain-engineer defines the audit record (`rag-audit@1`) in `core`;
    - rag-engineer then switches `rag` to it, with no change to the stored JSON. A test reads a Phase 9 audit file from `modules/rag/target/ask-audit/`, copied into test resources, and checks that it still parses.
- **P3. The runtime keys (H3) are reused, not duplicated.**
  - **`maxQuestionChars`:** S5 validates the question length against this key. Too long gives `422 UNSUPPORTED_CONSTRAINT` naming `question`.
  - **`sessionTtlSeconds`:** the job records of S3 use this key as their TTL.
- **P4. An abstention is an answer.** `Runtime.answer` returns an abstention as a normal answer: AMBIGUOUS_RESEARCHER with candidates, RESEARCHER_NOT_FOUND, NO_VALID_PLAN, INSUFFICIENT_EVIDENCE or TOKEN_BUDGET_EXCEEDED.
  - **The status:** the query API returns it with `200` (or as a job result), not as an error status. The S7 error codes are for failures of the request or the service only.
  - **`constraints.researcherIds` (S5)** is how a caller settles an ambiguity: "Wei Wang" lists candidates, and the caller asks again with the chosen ID.
  - **If `Runtime.answer` has no input for chosen researcher IDs:** rag-engineer adds one in wave 0, with a test that the ambiguous question resolves once an ID is given.
- **P5. Timeouts and the synchronous path (D18, H9).**
  - **The graph:** the Neptune adapter enforces `rag.limits.graphTimeoutMs` and raises a typed `GraphTimeout`, which is not retried. `services.graph.timeoutMs` stays longer than it.
  - **Synthesis is slower now:** H9 raised `llm.runtimeMaxOutputTokens` to 8192, so one question can take longer than `services.query.syncTimeoutMs`.
  - **The rule:** a sync query is a job from the start. When it passes `syncTimeoutMs`, the service returns `202` with the job reference and the job keeps running. It does not return `504`, and it does not cancel work that has already been paid for.
  - **The test:** a slow fake LLM shows this.
- **P6. Keys and readiness.**
  - **A missing key:** `ANTHROPIC_API_KEY` (or the Bedrock settings, if that provider is configured) or `VOYAGE_API_KEY` makes `/readyz` return 503 with a reason code, never a value.
  - **`/healthz`** still returns 200.
- **P7. Tests use no new recording.**
  - **The LLM in tests:** service and integration tests use either `ReplayLlm` with the Phase 9 recording, asking only its recorded questions, or a deterministic fake `LlmPort`.
  - **The recording file:** Sunday's re-recording is `recording-v1.jsonl`, and no Phase 10 agent changes it.
- **P8. The r4 stores need a large heap (D20).**
  - **The optional human run (wave 3):** on the r4 stores, the service needs `-J-Xmx9g`, or the equivalent `javaOptions` when forked, as `ask` did.
  - **The fixture-based tests** need nothing extra.
- **P9. The answer status keeps its Phase 9 meaning (H14).** `answerStatus` is the weakest status over the claims kept in the answer. Removed claims stay in `claims` with their own status. The API description says both, and the meaning does not change.

## Decisions
- **S1. No new dependency for HTTP.**
  - **The server:** the JDK's built-in `com.sun.net.httpserver.HttpServer`, with JSON through `upickle`, which is already in `core`.
  - **Routing:** a small route table keyed by method and path pattern.
  - **Concurrency:** bounded `ThreadPoolExecutor`s (Java 17: no virtual threads).
  - **Why not a framework:** this course deployment serves a handful of routes, and a framework would add a dependency and its review for little gain. If service-engineer finds a hard blocker, it stops and reports it, with the library and version it would need (build-engineer owns `build.sbt`).
- **S2. One image, independently scalable route groups.**
  - **The groups:** `query` (query, jobs, explain), `evidence` and `graph`. Each group has its own bounded executor, queue length and timeout: a bulkhead. A slow graph expansion cannot hold the threads that evidence lookups use. This is the spec's "Why".
  - **Running a subset:** `ServiceMain --groups query,evidence,graph` runs any subset. `/healthz`, `/readyz` and `/metrics` are always on.
  - **The course deployment** runs all groups in the one `api` ECS service, as Terraform defines it today. Splitting the groups into separate ECS services is a configuration change for Phase 13, not a code change. The README says this plainly.
- **S3. The async path runs in-process, and its state is durable.**
  - **Sync or async:**
    - `POST /v1/query` with `"mode": "sync"` runs `Runtime.answer` on the query executor, up to `services.query.syncTimeoutMs`;
    - `"mode": "async"`, or a sync request that cannot start because the executor is full, returns `202` with a job reference.
  - **Job state** (`QUEUED`, `RUNNING`, `SUCCEEDED`, `FAILED`, plus timestamps, stage and error) is stored through the `QuerySessions` port. Any `api` task can answer `GET /v1/jobs/{jobId}`.
  - **A dead task:** a job whose `updatedAt` is older than `services.jobs.staleAfterMs` reads as `FAILED` with error `JOB_ABANDONED`.
  - **No new queue.** An SQS query queue is not needed at this scale. Record that as a Phase 13 option, not a change.
- **S4. Query ID and idempotency.**
  - **The query ID** is a new `sc-query` ID made with core's ID helpers (domain-engineer adds the helper if missing).
  - **The idempotency record** is keyed by the caller identity (S6) and the `Idempotency-Key` header, and stored through `QuerySessions` with TTL `services.idempotency.ttlSeconds`.
  - **The key reused with the same body** (canonical JSON hash) returns the original response or job: `200` or `202` with the same IDs, and the header `Idempotent-Replayed: true`.
  - **The key reused with a different body** gives `409 IDEMPOTENCY_KEY_REUSED`.
  - **A POST without the header** is allowed and gets a fresh query ID. The README says so.
- **S5. Request contract and validation.**
  - **The body:** `{"question": string, "mode": "sync"|"async", "constraints": {...}}`.
  - **`constraints`** may hold only `window`, `topK`, `researcherIds` and `operations`, each validated against configuration and the Phase 9 enums. `window` must be among `spark.windows`. `operations` must be in `QueryOperation`.
  - **An unknown key or a bad value** gives `422 UNSUPPORTED_CONSTRAINT`, naming the field. That is the spec's "unsupported query constraint".
  - **Invalid JSON** gives `400 INVALID_JSON`.
  - **Bodies** larger than `services.http.maxBodyBytes` give `413`.
- **S6. Authentication.**
  - **At the edge:** API Gateway (`AWS_IAM`, SigV4) authenticates callers. The service never sees credentials.
  - **In the service:** `services.auth.mode` takes one of two values.
    - **`gateway`** (on AWS): every `/v1/*` request must carry the header `x-scholarchain-caller`. API Gateway sets that header from the caller's IAM identity and overwrites any value the client sends. A missing or empty header gives `401 UNAUTHENTICATED`. The value is the caller identity used for idempotency and audit, and it is never echoed in full in logs (log a sha256 prefix).
    - **`local`** (tests and local runs): the server binds to `127.0.0.1` only, and requests are treated as caller `local`.
  - **Startup refuses** `local` mode with a non-loopback bind address.
  - **Health and metrics** need no auth and return no identity, configuration, key, or environment value.
  - **Phase 13 item (infra-engineer):** add the API Gateway parameter mapping that overwrites `x-scholarchain-caller` with the caller identity. The report states the exact mapping needed.
- **S7. The typed error model.** Every error body is:

  ```json
  {"error": {"code": "...", "message": "...", "requestId": "...", "traceId": "...", "retryable": false}}
  ```

  - **Codes:** a closed enum, for example `INVALID_JSON`, `UNSUPPORTED_CONSTRAINT`, `UNAUTHENTICATED`, `NOT_FOUND`, `IDEMPOTENCY_KEY_REUSED`, `PAYLOAD_TOO_LARGE`, `TIMEOUT`, `DEPENDENCY_UNAVAILABLE`, `OVERLOADED`, `JOB_ABANDONED`, `INTERNAL`.
  - **One mapping table** gives each code its status (400, 401, 404, 409, 413, 422, 429, 503, 504, 500). The README and the contract tests use the same table.
  - **`message`** never includes stack traces, query text from storage, keys or environment values.
- **S8. Request and trace IDs.**
  - **The request ID** is `X-Request-Id`, used if valid (at most 128 safe characters) or generated.
  - **The trace ID** comes from `X-Amzn-Trace-Id`, or the W3C `traceparent`, when present, and is otherwise generated.
  - **Both** are returned as response headers on every response, appear in every error body, and go into the audit record and the log line.
- **S9. Evidence API.**
  - **The lookup:** `GET /v1/evidence/{evidenceId}` must work from the evidence ID alone.
  - **Storage (wave 1):** storage-engineer adds `EvidenceBundles.evidenceItem(evidenceId)`. It is backed by a pointer item written with the bundle, in the existing table, so nothing changes in Terraform.
  - **The response:**
    - the core `EvidenceItem` (type, subject IDs, window, metric version);
    - its provenance and the source record ID;
    - the source URI or `evidencePointer` (the Phase 7 `<shard>#<edgeId>` for graph evidence, the S3 text pointer for `SEMANTIC`);
    - compact supporting content, capped at `services.evidence.maxSupportChars`.
  - **An unknown ID** gives `404 NOT_FOUND`.
- **S10. Graph exploration API.**
  - **`GET /v1/graph/nodes/{nodeId}`:** the node's label, its ID and its display properties, through a new `GraphReader.node(id)`.
  - **`GET /v1/graph/nodes/{nodeId}/neighbors?edgeType=&window=&limit=&cursor=`:** depth 1 only. Deeper paths stay with the query API's bounded path template.
  - **`edgeType`** must be `COAUTHORED_WITH` or `AUTHORED`.
  - **`limit`** is at most `services.graph.maxPageSize`.
  - **`cursor`** is an opaque value encoding the last edge ID. Ordering is by edge ID, so paging is deterministic. storage-engineer adds `neighborsPage(nodeId, edgeType, window, afterEdgeId, limit)` with a constant template and the timeout.
- **S11. Explain API.**
  - **`GET /v1/explain/{queryId}`** reads the Phase 9 audit record and returns:
    - the `QueryPlan` list;
    - the stages run, with latency per stage;
    - the prompt versions and sha256;
    - the model IDs;
    - the evidence IDs;
    - the score components (the stored metric values a ranking used, and for any composite its components and weights);
    - the token counts;
    - each claim's verification status and the answer-level status.
  - **Never** the thinking text, the full retrieved text, or a key.
- **S12. Timeouts, retries and circuit breakers** (configuration in `services.*`, domain-engineer):
  - **timeouts:** one per route group, and one per downstream (graph, vectors, tables, LLM), and a route's timeout is longer than the sum of what it calls;
  - **retries:** at most `services.retry.maxAttempts` (default 2), only for idempotent reads and only on transient errors, with jittered backoff; never for the LLM, because the Phase 9 SDK policy already retries 429 and 5xx;
  - **circuit breaker:** one per downstream, opening after `services.breaker.failureThreshold` consecutive failures for `services.breaker.openMs`; while it is open, calls fail fast with `503 DEPENDENCY_UNAVAILABLE`;
  - **readiness:** `/readyz` is 503 while any required breaker is open or a startup check failed. `/healthz` is 200 whenever the process can serve HTTP.
- **S13. Metrics.** `GET /metrics` returns JSON counters:
  - requests by route and status;
  - latency percentiles per route group;
  - the jobs by state;
  - the breaker states;
  - the executor queue depths.
  
  No identity and no configuration values. On ECS the same counters are also logged once a minute as a structured line for CloudWatch.
- **S14. Contracts and examples.**
  - **Examples:** each route has request and response example files under `modules/services/src/test/resources/contracts/`.
  - **The contract tests** parse every example, run it against the server with fakes, and compare the shape and status. "Examples match contract tests" is then checked by `sbt check`.
  - **The README:** `modules/services/README.md` has the route table, the status-code table, the timeout policy and the dependency graph. It links to the examples instead of copying them.

## Configuration (domain-engineer, wave 0)
Under `services`, with these defaults (validated positive; the sums must hold):

| Key | Default |
|---|---|
| `http.port` | 8080 |
| `http.bindAddress` | `0.0.0.0` |
| `http.maxBodyBytes` | 16384 |
| `auth.mode` | `gateway` |
| `query.threads` / `query.queue` | 4 / 16 |
| `query.syncTimeoutMs` | 60000 |
| `evidence.threads` / `evidence.queue` | 4 / 64 |
| `evidence.timeoutMs` | 5000 |
| `evidence.maxSupportChars` | 2000 |
| `graph.threads` / `graph.queue` | 2 / 16 |
| `graph.timeoutMs` | 15000 |
| `graph.maxPageSize` | 50 |
| `jobs.staleAfterMs` | 300000 |
| `idempotency.ttlSeconds` | 86400 |
| `retry.maxAttempts` | 2 |
| `breaker.failureThreshold` / `breaker.openMs` | 5 / 30000 |

Each key gets an environment override in `scholarchain.conf`, in the existing `SCHOLARCHAIN_*` style. The port default must equal Terraform's `api_port` (8080).

## Waves
- **Wave 0,** in series, one sbt at a time:
  - **domain-engineer:**
    - the `services` configuration;
    - the `sc-query` and job ID helpers, if missing;
    - the error-code enum, if it belongs in `core`;
    - the audit record in core (P2).
  - **rag-engineer:**
    - switch to the core audit record (P2);
    - the researcher-ID input to `Runtime.answer`, if missing (P4).
  - **build-engineer:** `prompts/` in the image (P1).
  
  Gate: `sbt check`.
- **Wave 1, storage-engineer:**
  - `EvidenceBundles.evidenceItem`, through a pointer item (S9);
  - `GraphReader.node` and `neighborsPage` (S10): constant templates, entries in `allTexts`, the no-caller-text test extended, and both fakes;
  - job and idempotency records through `QuerySessions`, with TTL (S3, S4).
  
  Gate: `sbt check`.
- **Wave 2, service-engineer:** `modules/services/**`:
  - routes, the server, the route groups and executors;
  - the error model, IDs, idempotency, auth, breakers and metrics;
  - `ServiceMain`;
  - the contract examples;
  - every spec test, against the Phase 9 fixture fakes and the replayed LLM recordings, so there is no network.
  
  Gate: `sbt check`.
- **Wave 3:**
  - **test-engineer** (`tests/integration/**`): the end-to-end lifecycle test, `POST /v1/query` (sync), then `GET /v1/explain/{id}`, then `GET /v1/evidence/{each cited id}`, through real HTTP on `127.0.0.1` with fakes. Every material claim's evidence must resolve. A second test does the same through the async path.
  - **service-engineer:** a local smoke run. Start `ServiceMain` with the fixture fakes on `127.0.0.1`, run `curl` on `/healthz`, `/readyz`, one sync query and one evidence lookup, and save the output.
  - **Optional, the human, in a plain shell with both keys:** run the service against the r4 stores (Phase 9 K8 paths, read-only) and `curl` 2 questions. That gives realistic examples for the Phase 17 demo. The report gives the exact commands, including the `XDG_RUNTIME_DIR` export.
  
  Gate: `sbt check`.
- **Wave 4:** `sbt check`, then a **code-reviewer** pass on the whole Phase 10 change against HEAD. It checks:
  - the spec gate and S1 to S14;
  - that no route contains retrieval, ranking, synthesis or verification logic;
  - that every error path carries both IDs;
  - that no secret, key, caller identity or environment value reaches a response or log;
  - that `local` auth cannot bind publicly;
  - the bounded executors and timeouts;
  - that idempotency is correct under concurrent identical requests.
  
  Save it as `review-report.md`.

## Rules
- Files change only through Write or Edit. scalafmt on an agent's own files counts as a tool (P5-18).
- No AWS call. No Anthropic or Voyage call by any agent. `curl` only to `127.0.0.1`.
- No agent reads, prints or logs `ANTHROPIC_API_KEY` or `VOYAGE_API_KEY`.
- No change under `modules/entity-resolution/**` (A8). No Terraform change: Terraform items go in the report as Phase 13 items.
- No new library dependency without a stop and a human decision (S1).
- **Report file lists:** each `FILES CREATED` and `FILES MODIFIED` entry is a full repo-relative path, with no `...` shorthand and no `target/` paths. Build outputs and logs go under a separate `OUTPUTS` heading.
- Commit nothing.

## Evidence
- Reports: `agent-report-<agent>-w<N>.md`. service-engineer's report covers every item in the spec's last paragraph:
  - the route table;
  - the status-code mapping;
  - the timeout policy;
  - the dependency graph;
  - the authentication method;
  - exact test counts.
- Diffs: `diff-<area>.patch`, against a pre-phase snapshot of `modules/core`, `modules/storage`, `modules/services`, `tests/`, `build.sbt` and `project/`.
- Logs: `logs/phase-10-validation.log`, with `sbt check`, `git status --short`, the smoke-run `curl` output and the wave-3 test counts.
- Stop at the human gate.
