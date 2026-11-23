STATUS: COMPLETE
OWNER: service-engineer
WORK ORDER: Phase 13 wave 1, tier 1 (retrievalMode on POST /v1/query) and M5 (request and trace IDs into the audit record). N1, N2, N7 and the G3 README items were not started, as ordered.

FILES CREATED:
- modules/services/src/test/scala/org/scholarchain/services/Phase13Spec.scala
- modules/services/src/test/resources/contracts/query-retrieval-mode.request.json

FILES MODIFIED:
- modules/services/src/main/scala/org/scholarchain/services/QueryService.scala
- modules/services/src/test/resources/contracts/manifest.json
- modules/services/README.md

OUTPUTS (logs, not repo files):
- /tmp/claude-1001/red.log
- /tmp/claude-1001/green.log
- /tmp/claude-1001/check-svc.log

COMMANDS RUN (all with XDG_RUNTIME_DIR=/tmp/claude-1001/x, one sbt at a time):
- sbt "services/testOnly org.scholarchain.services.Phase13Spec" (red)
- sbt "services/testOnly org.scholarchain.services.Phase13Spec org.scholarchain.services.ContractSpec org.scholarchain.services.ReadmeSpec" (green)
- sbt check (background; I read its final lines myself)

TEST RESULTS:
- RED, before the change: Phase13Spec "Total 7, Failed 7, Errors 0, Passed 0". The refusal was `UNSUPPORTED_CONSTRAINT "unknown field 'retrievalMode'"` on the retrievalMode tests. The M5 tests failed because the audit record had no IDs.
- GREEN, after the change: Phase13Spec + ContractSpec + ReadmeSpec "Total 18, Failed 0, Errors 0, Passed 18".
- Final `sbt check`: success, "Total time: 966 s (0:16:06.0)", "Test marker updated after 9 passing test tasks". The services module total was 201 tests (second-to-last of the nine non-empty totals: 360, 390 (1 ignored), 57, 212, 447, 114, 510, 201, 375), all passed, 0 failed. The last test summary line was "Passed: Total 375, Failed 0, Errors 0, Passed 375". Final lines were that summary, the marker line, the success line, then my "done" sentinel. I did not map each total to its module except services, so the 201 for services is my reading of the log order.
- Phase13Spec has 7 tests: invalid and non-string values give 400 and the value is not echoed; valid values accepted; same key with a different mode gives 409 and the same mode replays; mode reaches the audit record on sync and on async; request and trace IDs are in the audit record on sync and on async.

VALIDATION RESULTS:
- Behaviour:
  - `retrievalMode` is added to the top-level allowlist and parsed with `RetrievalMode.fromJson`.
  - A `Left` gives 400 `INVALID_REQUEST` with the fixed `RetrievalMode.Violation` text, which never echoes the input. The check runs before the unknown-field check.
  - The mode is in the idempotency body hash (the hash is over the whole body).
  - The mode, `requestId` and `traceId` are passed to `RuntimeRequest` in `runJob`, which is the single path for both sync and async. IDs are passed as `Some(id).filter(_.nonEmpty)`, so never `Some("")`.
- Audit-record test: the test reads the audit record through the fixture backends' session and bundle stores. Audit `retrievalMode` is `None` for fused or absent and `Some(Graph)` or `Some(Vector)` otherwise. Audit `requestId` and `traceId` equal the `X-Request-Id` and `X-Trace-Id` response headers.
- Contract: new example `query-retrieval-mode` (run, 202), which reuses `query-async.response.json`.
- README: the POST /v1/query body shape and a bullet for the field were edited by hand. The tables are not generated, and ReadmeSpec passes.

ASSUMPTIONS:
- A JSON `null` for `retrievalMode` is treated as the default `fused`, because `RetrievalMode.fromJson` does so.
- The explain response body was NOT changed. It does not show `requestId`, `traceId` or `retrievalMode`; they live in the audit record only. Exposing them in explain would be a contract change that was not requested.

RISKS:
- Sending `"retrievalMode":"fused"` hashes differently from omitting it, so the same key with and without an explicit "fused" is a 409. This is consistent with "mode is part of the body hash".
- On an idempotent recovery (a replay that recreates a lost job), the audit record carries the replayer's request and trace IDs. The job record already behaves this way.
- Vector-mode behaviour against the fixture store was only checked as "200 accepted and audited". No live Voyage or Neptune call was made.

MANUAL ACTION REQUIRED: None.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer, and test-engineer if wanted. The Phase 11 N1, N2, N7 and G3 items are deferred as ordered.

Route table (POST /v1/query only changed):
- POST /v1/query: 200 (sync answer), 202 (job accepted or sync timeout), 400 (INVALID_JSON, INVALID_REQUEST including a bad `retrievalMode`), 401/403 (auth), 409 (IDEMPOTENCY_KEY_REUSED), 413, 422 (UNSUPPORTED_CONSTRAINT), 429 (OVERLOADED), 5xx as before. Other routes are unchanged.

Timeout and retry policy: unchanged (the sync wait is `services.query.syncTimeoutMs`, then 202 and the job keeps running; final job writes retry within `retry.maxAttempts` with jittered backoff).

Request and response shape for one retrievalMode query (for smoke-test.sh and the load client):
Request: POST /v1/query, `Content-Type: application/json`, optional header `Idempotency-Key: <key>`, plus the auth header for gateway mode. Body:
`{"question":"Who had the most distinct coauthors in 2023?","mode":"sync","retrievalMode":"graph"}`
`mode` is required (sync or async). `retrievalMode` is optional: fused (the default), graph or vector.
Response, sync, 200 (headers X-Request-Id and X-Trace-Id):
`{"queryId":"sc-query:v1:...","jobId":"sc-job:v1:...","state":"SUCCEEDED","answer":{"responseId":...,"answerStatus":"VERIFIED|...","claims":[{"claimId":...,"evidenceIds":[...],"status":...}],...},...}`
Async, or a sync timeout: 202 with a `Location: /v1/jobs/{jobId}` header and a body with `queryId`, `jobId`, `state` (QUEUED or RUNNING) and links.
Bad mode: 400 `{"error":{"code":"INVALID_REQUEST","message":"retrievalMode must be one of: fused, graph, vector","requestId":"...","traceId":"...","retryable":false}}`
The chosen mode is visible in `GET /v1/explain/{queryId}` only through the audit store, not in the explain body.
