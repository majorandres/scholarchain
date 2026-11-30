# ScholarChain API reference

Status: Part B, 2026-11-29, checked against code commit `7fb89aa` (no code change in Phase 17; the Part A
draft was `b29c6ef`). The deployed API no longer exists (runtime destroyed 2026-11-28). Routes, fields and error codes were checked against
[modules/services/src/main/scala/org/scholarchain/services/](../modules/services/src/main/scala/org/scholarchain/services/)
(`ServiceApp.scala`, `ErrorModel.scala`, `ApiJson.scala`, `QueryService.scala`, `ReadServices.scala`) and
against the contract examples. No request in this document was sent: the examples are the committed
contract files, which the test `ContractSpec` runs against the service with fakes, and the shell snippets
are labelled **not replayed**.

Sources: [modules/services/README.md](../modules/services/README.md) (the route reference this document
extends), the contract examples in
[modules/services/src/test/resources/contracts/](../modules/services/src/test/resources/contracts/)
(index: [manifest.json](../modules/services/src/test/resources/contracts/manifest.json)), and
[infra/terraform/README.md](../infra/terraform/README.md) ("Ingress"). Related:
[architecture.md](architecture.md), [service-limits.md](service-limits.md),
[threat-model.md](threat-model.md), [data-lineage.md](data-lineage.md).

## 1. Base URL and versions

- **Base URL (deployed, label `aws`):** the `api_endpoint` Terraform output of the deployment: the default
  `execute-api` HTTPS endpoint of the API Gateway HTTP API, of the form
  `https://<api-id>.execute-api.us-east-1.amazonaws.com`, with the `$default` stage (no path prefix). Each
  runtime window created a new API, so the host differed per window. **No live URL is written here: the API
  was destroyed by the toggles-off on 2026-11-28.** The Phase 14 smoke was recorded against it
  ([smoke-record.json](agent-runs/phase-14/evidence/phase-14-close/records/smoke-record.json)).
- **Local (fixture) base URL:** `http://127.0.0.1:<port>` when `ServiceMain --store fixture` runs with
  `services.auth.mode=local` ([modules/services/README.md](../modules/services/README.md), "ServiceMain").
- **Version.** Versioning is by path: every API route starts with `/v1`. `/healthz`, `/readyz` and
  `/metrics` are unversioned.
- **Format.** JSON in and out (`Content-Type: application/json`), UTF-8. Every response carries
  `X-Request-Id` and `X-Trace-Id` headers, health and 404 included. A caller may send its own
  `X-Request-Id` (1 to 128 characters of `A-Za-z0-9._~:=-`); otherwise the service generates one.

## 2. Routes

The route table is generated from the code and checked by `ReadmeSpec`
([ReadmeSpec.scala](../modules/services/src/test/scala/org/scholarchain/services/ReadmeSpec.scala)). All ten
routes below exist in `ServiceApp.scala` (lines 448 to 480). The code registers no other route. An unknown
path is `404 NOT_FOUND`, and a known path with another method is `405 METHOD_NOT_ALLOWED`.

| Method | Path | Group | Success | Example files (in `contracts/`) |
|---|---|---|---|---|
| GET | `/healthz` | always on | 200 | [healthz.response.json](../modules/services/src/test/resources/contracts/healthz.response.json) |
| GET | `/readyz` | always on | 200, 503 | [readyz-ready.response.json](../modules/services/src/test/resources/contracts/readyz-ready.response.json), [readyz-not-ready.response.json](../modules/services/src/test/resources/contracts/readyz-not-ready.response.json) |
| GET | `/metrics` | always on | 200 | [metrics.response.json](../modules/services/src/test/resources/contracts/metrics.response.json) |
| POST | `/v1/query` | query | 200, 202 | requests: [query-sync](../modules/services/src/test/resources/contracts/query-sync.request.json), [query-async](../modules/services/src/test/resources/contracts/query-async.request.json), [query-idempotent](../modules/services/src/test/resources/contracts/query-idempotent.request.json), [query-retrieval-mode](../modules/services/src/test/resources/contracts/query-retrieval-mode.request.json), [query-abstention](../modules/services/src/test/resources/contracts/query-abstention.request.json); responses: [query-sync](../modules/services/src/test/resources/contracts/query-sync.response.json), [query-async](../modules/services/src/test/resources/contracts/query-async.response.json), [query-idempotent-first](../modules/services/src/test/resources/contracts/query-idempotent-first.response.json), [query-abstention](../modules/services/src/test/resources/contracts/query-abstention.response.json), [query-sync-evidence-not-persisted](../modules/services/src/test/resources/contracts/query-sync-evidence-not-persisted.response.json) |
| GET | `/v1/jobs/{jobId}` | query | 200 | [job.response.json](../modules/services/src/test/resources/contracts/job.response.json) |
| GET | `/v1/jobs/{jobId}/result` | query | 200, 202 | [job-result.response.json](../modules/services/src/test/resources/contracts/job-result.response.json), [job-result-pending.response.json](../modules/services/src/test/resources/contracts/job-result-pending.response.json) |
| GET | `/v1/explain/{queryId}` | query | 200 | [explain.response.json](../modules/services/src/test/resources/contracts/explain.response.json) |
| GET | `/v1/evidence/{evidenceId}` | evidence | 200 | [evidence.response.json](../modules/services/src/test/resources/contracts/evidence.response.json) |
| GET | `/v1/graph/nodes/{nodeId}` | graph | 200 | [graph-node.response.json](../modules/services/src/test/resources/contracts/graph-node.response.json) |
| GET | `/v1/graph/nodes/{nodeId}/neighbors` | graph | 200 | [graph-neighbors.response.json](../modules/services/src/test/resources/contracts/graph-neighbors.response.json) |

**Route groups.** One image serves three groups, `query`, `evidence` and `graph`, each with its own
bounded executor (`services.<group>.threads`, `queue`). The course deployment runs all three in the one
`api` ECS service. A route of a group that is not running is `404 NOT_FOUND`.

**IDs in paths.** IDs contain `:` and, for researchers, `/` (`dblp:homepages/r/R03`). Percent-encode an ID in
a path (`dblp%3Ahomepages%2Fr%2FR03`). A malformed or unknown ID in a path is `404 NOT_FOUND`.

## 3. Authentication

| Mode | When | Behaviour |
|---|---|---|
| **Gateway IAM** (`services.auth.mode = gateway`, the default and the deployed mode) | behind API Gateway | The `$default` route uses `AWS_IAM`, so requests must be SigV4-signed (service `execute-api`). The gateway overwrites the `x-scholarchain-caller` header with `$context.identity.userArn`. Every `/v1/*` request needs a non-empty caller header of at most 512 characters, else `401 UNAUTHENTICATED`. The value is the caller for idempotency. The service never sees credentials, and logs only the first 8 hex characters of the caller's sha256. With an assumed role the ARN includes the session name, so idempotency is per session |
| **Local** (`services.auth.mode = local`) | tests and local runs | Every request is the caller `local`. The service refuses to start on a bind address that is not loopback |

`/healthz`, `/readyz` and `/metrics` need no caller header and return no identity. Through the gateway they
are also behind IAM, because the gateway has one `$default` route with `AWS_IAM` (a route-level fact from
[runtime_compute/main.tf](../infra/terraform/modules/runtime_compute/main.tf) line 314, at code commit `7fb89aa`). The gateway
parameter mapping (`overwrite:header.x-scholarchain-caller`) is confirmed by its effect on AWS (label
`aws`): the signed `/v1/query` and `/v1/evidence/{id}` calls of the full smoke on 2026-11-25 returned 200,
and the service answers 401 on `/v1/*` without the header
([smoke-record.json](agent-runs/phase-14/evidence/phase-14-close/records/smoke-record.json)). The header
value itself was not recorded. There is no authorization model in the service: any caller that passes IAM may
call every route ([threat-model.md](threat-model.md), threat 4). **Not known to hold the grant:** the
read-only profile `scholarchain-ro` is not known to hold `execute-api:Invoke` on this API
([infra/terraform/README.md](../infra/terraform/README.md), "Ingress"), so agents cannot diagnose through
the gateway; the human calls it (a grant would be a reviewed Terraform change by infra-engineer).

## 4. POST /v1/query

Request body (JSON, at most `services.http.maxBodyBytes` = 16384 bytes):

| Field | Type | Required | Rule |
|---|---|---|---|
| `question` | string | yes | non-empty, at most `rag.runtime.maxQuestionChars` (2000) characters |
| `mode` | string | yes | exactly `sync` or `async` (lower case) |
| `retrievalMode` | string | no | `fused` (default), `graph` or `vector`. Top-level, not a constraint. `graph` and `vector` run one retrieval path only (for experiments). Any other value, or a non-string, is `400 INVALID_REQUEST`, and the response never repeats the value. The mode is part of the idempotency body hash |
| `constraints` | object | no | only `window`, `topK`, `researcherIds`, `operations` |
| `constraints.window` | string | no | a key of `spark.windows` (`all`, `2023`, `2024`) |
| `constraints.topK` | integer | no | 1 to `rag.limits.maxResults` (50) |
| `constraints.researcherIds` | array of strings | no | how a caller settles an ambiguous name: "Wei Wang" lists candidates, and the caller asks again with the chosen ID |
| `constraints.operations` | array of strings | no | `QueryOperation` names (for example `DIRECT_COAUTHORS`) |

Constraints are applied by `rag` after planning, never in a prompt. Unknown top-level fields, unknown
constraints and an over-long question are `422 UNSUPPORTED_CONSTRAINT` and name the field.

Validation order: body size (413, checked while reading), UTF-8 and JSON (400 `INVALID_JSON`), the shape of
the body (400 `INVALID_REQUEST`), then unknown fields, constraints and the question length (422).

**Sync, async and the job model.** A query is a job from the start. `sync` waits up to
`services.query.syncTimeoutMs` (60000 ms in the application default; **25000 ms in the deployed
service**, set by Terraform, decision K6) and answers `200` with the answer. When the time passes it
answers `202` with the job reference, and the job keeps running (it is never cancelled and never `504`).
`async`, or a `sync` request that finds every query thread busy while the queue has room, answers `202`
at once. A full queue is `429 OVERLOADED`. A `202` carries `Location: /v1/jobs/{jobId}`.

**API Gateway limit.** The HTTP API's integration timeout is 30 seconds and cannot be increased. With the
default 60000 ms wait, a `sync` query running over 30 seconds would end at the gateway and the client would not
see the service's `202`. Terraform therefore sets the deployed wait to 25000 ms. Observed on AWS (label
`aws`): a slow `sync` query came back as `202 RUNNING` with the job reference after 27.11 s (experiment E) and
27.34 s (experiment D), and no response over 30 s was recorded, so the gateway was never observed cutting a
call. What the gateway returns when an integration does exceed 30 s is **not exercised**. See
[service-limits.md](service-limits.md), "API Gateway 30-second integration timeout: verdict". A client that
must be safe against any wait uses `mode: async`, or sends an `Idempotency-Key` and resends to recover the job.

Responses:

| Status | When | Body (example) |
|---|---|---|
| 200 | `sync` finished in time, or the job already SUCCEEDED on an idempotent replay | `queryId`, `jobId`, `state` (`SUCCEEDED`), `answer` ([query-sync.response.json](../modules/services/src/test/resources/contracts/query-sync.response.json)). When the audit record or evidence items were not stored, also `evidencePersisted: false` and `evidenceNotPersisted: ["audit"]` and/or `["items"]` |
| 202 | `async`, a `sync` that passed the sync timeout, a busy `sync`, or a replay of a job not yet finished | `queryId`, `jobId`, `state` (`QUEUED` or `RUNNING`), `stage`, `jobLink`, `resultLink`; header `Location` ([query-async.response.json](../modules/services/src/test/resources/contracts/query-async.response.json)) |
| 4xx, 5xx | see section 9 | the error body |

**The answer object** (`answer`): `schemaVersion`, `responseId`, `planIds`, `bundleId`, `windows`,
`metricVersion`, `runId`, `answerText`, `answerStatus`, `claims[]`, `abstention`, `provenance`. Each claim
has `claimId`, `text`, `claimType`, `subjectIds`, `metricName`, `window`, `value`, `hopFrom`, `hopTo`,
`workId`, `evidenceIds`, `status` and `provenance`.

- `answer.answerStatus` is the weakest verification status over the claims kept in the answer. Claims the
  verifier removed stay in `answer.claims` with their own status, so a reader sees both.
- **An abstention is an answer, never an error status.** It is `200` (or a SUCCEEDED job). `answer.abstention`
  gives the reason. `AMBIGUOUS_RESEARCHER` lists candidates. `RESEARCHER_NOT_FOUND`, `NO_VALID_PLAN`,
  `INSUFFICIENT_EVIDENCE` and `TOKEN_BUDGET_EXCEEDED` are answers too
  ([query-abstention.response.json](../modules/services/src/test/resources/contracts/query-abstention.response.json)).
- The IDs in the answer are traced in [data-lineage.md](data-lineage.md), step 7.

**Idempotency.** Send an `Idempotency-Key` header of 1 to 128 characters from `A-Za-z0-9._~:=-` (anything
else is `400 INVALID_REQUEST`). The service claims a record keyed by the caller and the key (a conditional
create in the QuerySession table) before it creates the job. The same key with the same body (compared by
canonical JSON hash, so key order and spacing do not matter) replays the original: the same `queryId` and
`jobId`, `200` with the answer when the job SUCCEEDED, otherwise `202`, with the response header
`Idempotent-Replayed: true`. The same key with another body is `409 IDEMPOTENCY_KEY_REUSED`. Concurrent
identical requests start exactly one job. The record lives `services.idempotency.ttlSeconds` (86400). A POST
without the header is allowed and gets fresh IDs every time; nothing is recorded. While the service is not
ready or a breaker is open, a query is refused with `503` before any record is claimed. A failed or
abandoned job keeps its key until the claim expires, so the client recovers by sending a new key.

## 5. Jobs

| Route | Fields and behaviour |
|---|---|
| `GET /v1/jobs/{jobId}` | `jobId`, `queryId`, `state` (`QUEUED`, `RUNNING`, `SUCCEEDED`, `FAILED`), `createdAt`, `updatedAt`, `stage`, `error` (`code`, `message`, or null), `resultLink`, `explainLink`. A running job refreshes `updatedAt` at each stage. A QUEUED or RUNNING job whose `updatedAt` is older than `services.jobs.staleAfterMs` (300000) reads as `FAILED` with `JOB_ABANDONED` |
| `GET /v1/jobs/{jobId}/result` | `200` with the answer when SUCCEEDED; the job's own error, with the status of its code, when FAILED; `202` with the job status and `Retry-After: 1` while it is not finished (not 409) |

## 6. Explain and evidence

| Route | Fields and behaviour |
|---|---|
| `GET /v1/explain/{queryId}` | The audit record `rag-audit@1`: `queryId`, `auditVersion`, `createdAt`, `run` (run ID, snapshot, graph and metric versions), `plans`, `resolvedResearcherIds`, `stages` with latency, `prompts` and `schemas` with version and sha256, `models`, `calls` with token counts, `tokens`, `questionChars` (the question's length, never its text), `truncation`, `bundleId`, `evidenceIds`, `evidence`, `scoreComponents` (the stored metric values a ranking used), `semantic`, `claims` with each one's verification status and reason, `answerStatus`, `abstention`, `responseId`. Never hidden reasoning text, retrieved text, the question text or a key. A query that is unknown, expired or not audited yet is `404` |
| `GET /v1/evidence/{evidenceId}` | From the ID alone: `evidenceId`, `evidenceType`, `subjectIds`, `window`, `metricVersion`, `provenance`, `sourceRecordId`, `sourceUri`, `evidencePointer`, `contentHash`, and `support` (`text`, `truncated`, `totalChars`), the compact supporting content capped at `services.evidence.maxSupportChars` (2000) |

An evidence ID does not include the run ID, so `provenance.runId` is the run that first stored the item.

## 7. Graph

| Route | Fields and behaviour |
|---|---|
| `GET /v1/graph/nodes/{nodeId}` | `id`, `label`, `properties` (display name and the stored metrics per window, kept as separate properties) |
| `GET /v1/graph/nodes/{nodeId}/neighbors?edgeType=&window=&limit=&cursor=` | Depth 1 only. Response: `nodeId`, `edgeType`, `window`, `limit`, `edges[]` (`edgeId`, `edgeType`, `neighborId`, `neighborLabel`, `coauthor` or `authored`), `hasMore`, `nextCursor` |

**Pagination** (neighbors). `edgeType` is required (`COAUTHORED_WITH` or `AUTHORED`). `window` is a
`spark.windows` key (default: the widest). `limit` is 1 to `services.graph.maxPageSize` (50; default: the
maximum). `cursor` is the opaque `nextCursor` of the previous page, bound to its edge type and window. Edges
are ordered by edge ID, so paging is deterministic. Every bad parameter is `422 UNSUPPORTED_CONSTRAINT`
naming it. An unknown node is `404`. A node with no such edge is an empty page.

## 8. Health, readiness, metrics

| Route | Behaviour |
|---|---|
| `GET /healthz` | `200` `{"status":"alive","requestId","traceId"}` whenever the process can serve HTTP |
| `GET /readyz` | `200` `{"status":"ready",...}`, or `503` `{"status":"not_ready","reasons":[{"code","subjects"}],"requestId","traceId"}`. It is a status report, not an error body. Reason codes: `PROMPTS_MISSING`, `PROMPTS_INVALID`, `ANTHROPIC_KEY_MISSING`, `VOYAGE_KEY_MISSING`, `GRAPH_UNAVAILABLE`, `BREAKER_OPEN`. Key variables are checked for presence only, and the subject is the variable name, never a value |
| `GET /metrics` | JSON: `requests` (route, status, count), `latencyMs` per group (count, p50, p95, p99, max over the last 1024 requests), `jobs`, `evidenceWriteFailures` (`audit`, `items`), `breakers` (per downstream), `executors` (threads, active, queue depth and capacity). No identity and no configuration value |

## 9. Errors

Every error body is exactly this, and both IDs are also response headers:

```json
{"error": {"code": "...", "message": "...", "requestId": "...", "traceId": "...", "retryable": false}}
```

The message is fixed text. It never holds a stack trace, stored query text, a key or an environment value.
The table below is `ErrorCode.table` in
[ErrorModel.scala](../modules/services/src/main/scala/org/scholarchain/services/ErrorModel.scala), which
`ReadmeSpec` checks against the services README.

| Code | Status | Retryable | Example file |
|---|---|---|---|
| `INVALID_JSON` | 400 | false | [error-invalid-json](../modules/services/src/test/resources/contracts/error-invalid-json.response.json) |
| `INVALID_REQUEST` | 400 | false | [error-invalid-request](../modules/services/src/test/resources/contracts/error-invalid-request.response.json) |
| `UNAUTHENTICATED` | 401 | false | [error-unauthenticated](../modules/services/src/test/resources/contracts/error-unauthenticated.response.json) |
| `NOT_FOUND` | 404 | false | [error-not-found](../modules/services/src/test/resources/contracts/error-not-found.response.json) |
| `METHOD_NOT_ALLOWED` | 405 | false | [error-method-not-allowed](../modules/services/src/test/resources/contracts/error-method-not-allowed.response.json) |
| `REQUEST_TIMEOUT` | 408 | true | [error-request-timeout](../modules/services/src/test/resources/contracts/error-request-timeout.response.json) |
| `IDEMPOTENCY_KEY_REUSED` | 409 | false | [error-idempotency-key-reused](../modules/services/src/test/resources/contracts/error-idempotency-key-reused.response.json) |
| `PAYLOAD_TOO_LARGE` | 413 | false | [error-payload-too-large](../modules/services/src/test/resources/contracts/error-payload-too-large.response.json) |
| `UNSUPPORTED_CONSTRAINT` | 422 | false | [error-unsupported-constraint](../modules/services/src/test/resources/contracts/error-unsupported-constraint.response.json) |
| `OVERLOADED` | 429 | true | [error-overloaded](../modules/services/src/test/resources/contracts/error-overloaded.response.json) |
| `INTERNAL` | 500 | false | [error-internal](../modules/services/src/test/resources/contracts/error-internal.response.json) |
| `DEPENDENCY_UNAVAILABLE` | 503 | true | [error-dependency-unavailable](../modules/services/src/test/resources/contracts/error-dependency-unavailable.response.json) |
| `JOB_ABANDONED` | 503 | true | [error-job-abandoned](../modules/services/src/test/resources/contracts/error-job-abandoned.response.json) |
| `TIMEOUT` | 504 | true | [error-timeout](../modules/services/src/test/resources/contracts/error-timeout.response.json) |

`/readyz` returns 503 with its own body (section 8). `INVALID_REQUEST`, `METHOD_NOT_ALLOWED` and
`REQUEST_TIMEOUT` are additions to the original examples. Which examples ran against the service: those
without `"run": false` in the manifest; `error-overloaded`, `error-dependency-unavailable`,
`error-job-abandoned`, `error-request-timeout`, `error-timeout`, `error-internal`, `job-result-pending` and
`query-sync-evidence-not-persisted` are response shapes that need a failing dependency, parsed and checked
against the status table but not run.

## 10. Timeouts, retries and limits

| Level | Setting (value in `scholarchain-defaults.conf`) | Behaviour |
|---|---|---|
| API Gateway integration | 30 seconds, fixed by AWS, not set in Terraform | the gateway ends the call; never observed in the deployed runs; see [service-limits.md](service-limits.md) |
| API Gateway stage throttle | 10 requests per second, burst 20 | gateway throttling (`429` from the gateway, not the service) |
| Request read | `services.http.requestReadTimeoutMs` = 5000 | the connection is closed; a deadline just after a complete body gets `408 REQUEST_TIMEOUT` |
| Body size | `services.http.maxBodyBytes` = 16384 | `413 PAYLOAD_TOO_LARGE`, with `Connection: close` |
| Synchronous query | `services.query.syncTimeoutMs` = 60000 (default); 25000 in the deployed task (env `SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS`, decision K6) | `202` with the job reference; the job continues |
| Evidence route | `services.evidence.timeoutMs` = 5000 | `504 TIMEOUT` |
| Graph routes | `services.graph.timeoutMs` = 15000 | `504 TIMEOUT` |
| Model call | `services.downstream.llmTimeoutMs` = 120000 | never retried by the service |
| Retries | `services.retry.maxAttempts` = 2 | idempotent reads, and inside a query job the write-once audit put, the evidence-item puts and the terminal job write (`persistFinal`), on transient failures only; the model and a graph timeout are never retried ([services README](../modules/services/README.md), retry section) |
| Circuit breakers | open after 5 consecutive failures for 30000 ms | `503 DEPENDENCY_UNAVAILABLE` while open |

Each group's bounded executor answers `429 OVERLOADED` when its queue is full. Full policy:
[modules/services/README.md](../modules/services/README.md), "Timeout, retry and circuit breaker policy".

## 11. Example calls (not replayed)

The live endpoint existed only inside the Phase 14 and 15 run windows and is destroyed. The snippets show the
shape only. `<api-endpoint>` stands for the `execute-api` URL form in section 1.
Signing uses the same mechanism as `scripts/smoke-test.sh --aws` (`curl --aws-sigv4`, service
`execute-api`), which the human runs with the admin profile.

```text
# not replayed: needs the live stack and signed credentials
POST <api-endpoint>/v1/query
Content-Type: application/json
Idempotency-Key: demo-1

{"question": "Who are Alice Archer's direct coauthors?", "mode": "async"}
```

Then `GET <api-endpoint>/v1/jobs/{jobId}`, `GET <api-endpoint>/v1/jobs/{jobId}/result`,
`GET <api-endpoint>/v1/explain/{queryId}` and `GET <api-endpoint>/v1/evidence/{evidenceId}`. The fixture
researcher in this question exists only in the local `benchmark-v1` world. The deployed runs used real DBLP
data, and their questions named real researchers (for example the smoke default, Radu Timofte). The recorded
live calls (label `aws`): the Phase 14 smoke (6 of 6, `answerStatus=VERIFIED`), and the demonstration
(async `POST /v1/query` answered with 8 of 8 claims VERIFIED, then `GET /v1/evidence/{id}` and
`GET /v1/explain/{queryId}` both 200; [phase-15 decisions.md](agent-runs/phase-15/decisions.md), "Block C
recorded"). The raw response bodies were not archived as files in the repository, so this document does not
reproduce a live body.

## 12. Differences found between the services README, the contract examples and the code

| # | Difference | Where |
|---|---|---|
| 1 | The README says a job status has `resultLink` and the `queryId`. The code and the [job example](../modules/services/src/test/resources/contracts/job.response.json) also return `explainLink` (`ApiJson.jobStatus`, line 108). The README does not list it | README "Jobs, explain, evidence, graph" |
| 2 | The README says a `202` carries `Location`. The code and example also put `jobLink`, `resultLink`, `state` and `stage` in the body of a `202` | README "A query is a job from the start" |
| 3 | The invalid `Idempotency-Key` message in the code says the allowed characters are `A-Za-z0-9._~:=`, without `-`, although the check (`Ids.isSafeToken`, `^[A-Za-z0-9._~:=\-]{1,128}$`) and the README both allow `-` | `ServiceApp.scala` line 316; `StableIds.scala` line 670 |
| 4 | The example [query-sync-evidence-not-persisted.response.json](../modules/services/src/test/resources/contracts/query-sync-evidence-not-persisted.response.json) shows `"answer": null`. The README and `ApiJson.answered` return the answer object together with `evidencePersisted: false`. The example is a shape that is not run (`"run": false`), so the test does not catch it | contract manifest, `ApiJson.scala` |
| 5 | The README's "Phase 13 items" section still lists, as to-do items for infra-engineer, work that Terraform now contains (the parameter mapping, `["--store","aws"]`, the table permissions). Those items are done in `infra/terraform/**`; the first is unverified until the first smoke run | README "Phase 13 items" |
| 6 | The README says `INVALID_REQUEST`, `METHOD_NOT_ALLOWED` and `REQUEST_TIMEOUT` are "additions to the examples of S7". S7 is the typed error model of the Phase 10 work order ([docs/agent-runs/phase-10/prompt.md](agent-runs/phase-10/prompt.md) line 171), which a reader of the README alone cannot resolve | README "Errors" |
| 7 | The README says nothing about the API Gateway limits (30-second integration timeout, 10 requests per second stage throttle). They are in this document and in [service-limits.md](service-limits.md) | |

None of these changes behaviour. They are known limits, not fixed in Phase 17 (no change to
`modules/services/**`, which is service-engineer's): items 1, 2, 5 and 6 are README drift, and items 3 and 4
are for service-engineer if the human routes them. Item 7 is covered by this document.

Added in Part B, from the Phase 15 incident record
([INC-2026-11-28-F-API](incidents/2026-11-28-f-api-task-stop.md)): the api has no graceful shutdown. A job
interrupted when an api task is stopped gets no terminal write; it stays `RUNNING` and reads as `FAILED`
`JOB_ABANDONED` after `services.jobs.staleAfterMs`. The client recovers by resending with a new
`Idempotency-Key` (known limit, owner service-engineer, not fixed in Phase 17).
