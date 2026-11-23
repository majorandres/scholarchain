# service-engineer, wave 2 (repair round 1) — report (saved verbatim by the orchestrator)

STATUS: COMPLETE
OWNER: service-engineer
WORK ORDER: Phase 11, wave 2 (repair round 1), finding D4 (stalled clients take the HTTP service away from other callers)

FILES CREATED:
- modules/services/src/test/scala/org/scholarchain/services/ReadTimeoutSpec.scala

FILES MODIFIED:
- modules/services/src/main/scala/org/scholarchain/services/HttpLayer.scala
- modules/services/README.md (timeout table row for the request read, plus a "Slow clients (D4)" entry under Known limits)

OUTPUTS (logs):
- modules/services/target/p11-r1-services-red.log
- modules/services/target/p11-r1-services-green.log
- modules/services/target/p11-r1-services-slow.log
- modules/services/target/p11-r1-services-check.log

COMMANDS RUN:
- pgrep -af java before each sbt start: no sbt java process.
- sbt "services/testOnly org.scholarchain.services.ReadTimeoutSpec", before the fix. The first attempt used unbounded test calls and hung until the shell timeout killed it, so I rewrote the test with 4 s call bounds. The second attempt gave the red log.
- sbt "services/scalafmt" "services/Test/scalafmt" "services/testOnly org.scholarchain.services.ReadTimeoutSpec", after the fix. This gave the green log.
- sbt "integrationTests/testOnly org.scholarchain.tests.SlowClientSpec".
- sbt check, run alone. My first run was killed by my own `timeout 590` mid-run and its log was overwritten. The valid run is a second one with no timeout, which took 854 s.
- No ServiceMain launched, no curl, no AWS, Anthropic or Voyage call.

TEST RESULTS:
- Red, before the fix: `ReadTimeoutSpec` had Total 4, Failed 3, Passed 1. The failing tests were RT-1 (a stalled body is not closed), RT-2 (an unfinished header is not closed) and RT-3 (stalled bodies and headers keep other callers away). RT-4 passed.
- Green, after the fix: `ReadTimeoutSpec` Total 4, Failed 0, Passed 4.
- `SlowClientSpec`: Total 4, Failed 0, Passed 4. SLOW-1 to SLOW-4 pass with the default 5000 ms. The suite took 10.4 s in `sbt check`, against about 50 s while red.
- `sbt check` ended with `[error] Total time: 854 s`, because `integrationTests / Test / test` failed. Per-task counts, in log order:
  - Passed: Total 212
  - Passed: Total 57
  - Passed: Total 353
  - Passed: Total 372, Ignored 1
  - Passed: Total 430
  - services: Passed: Total 100 (it includes the 4 new tests, `ReadTimeoutSpec` finished 0 failed, 4 total)
  - Passed: Total 492
  - Passed: Total 201
  - integrationTests: Failed: Total 375, Failed 3, Errors 0, Passed 372
- The only failures are the 3 `StaleVectorSpec` tests (rag-engineer's D3, routed next):
  - "STALE-1 hits of another embedding model are excluded or labelled stale"
  - "STALE-1 hits of an old template version are excluded or labelled stale"
  - "STALE-3 the current hits next to a stale one are kept"
- `contractTests` and `markTestRun` did not run, because the check aborted at `integrationTests`.

VALIDATION RESULTS:
Mechanism chosen: a per-request read deadline, taken from `cfg.http.requestReadTimeoutMs` (read from config, no constant).
- `ApiServer.start` now gives the JDK server an executor wrapper. When a front thread starts a request, it arms a timer of `requestReadTimeoutMs` against that thread. A `ReadDeadline` object (state: reading, complete, expired, under a lock) is stored in a ThreadLocal.
- Reading the request line and headers happens inside the wrapped Exchange task. The dispatch marks the deadline complete right after the headers for a non-POST request. For a POST, `readBody` marks it complete in a `finally` once the body is read.
- If the timer fires first, it interrupts the thread. The JDK server reads from a blocking `SocketChannel`, so the interrupt closes the channel and the read throws. The server's own `Exchange` handler closes the connection, and the thread is freed.
- For an expired body read, `readBody` throws `INVALID_REQUEST` (400). This is only visible if the socket can still be written.
- The task's `finally` clears the leftover interrupt flag, so a pool thread never keeps it. The `CallerRunsPolicy` path on the dispatcher thread is covered the same way.
- The deadline is armed when the thread starts the task, not at submission, so queue time does not count.
- The front pool is now `query + evidence + graph threads + all group queues` wide (106 with defaults). Stalled readers wait out their deadline without queueing `/healthz`, `/metrics` or `/v1` calls behind them. With a 10-thread pool, SLOW-3's 40 half-headers would have needed 4 rounds of 5 s.

Why not the JDK properties: I read the JDK 17 source from memory, not on a running JVM, so this part is not tested here.
- `sun.net.httpserver.maxReqTime` is in seconds, so 5000 ms would be 5 s.
- It is JVM-global and read once, when `ServerConfig` loads.
- It is enforced by a timer that ticks every `clockTick`, 10 s by default. It would also need a JVM flag in the Dockerfile or `build.sbt`, which belong to build-engineer.
- It covers the request-header phase only, not a stalled body.
- Because of that, I used the in-process deadline. No JVM option, no new library, and no build-engineer change is needed.

Interrupting a blocking `SocketChannel` read closes that channel. RT-1 to RT-3 and SLOW-1 to SLOW-3 confirm that the read does close the connection and free the thread. I did not reproduce the JDK-internal behaviour beyond those tests.

ASSUMPTIONS:
- The JDK server's header read runs on the executor thread with a blocking, interruptible channel. The tests confirm it for JDK 17.0.21.1.
- The pool width (all group threads plus all group queues) is the bound on concurrent stalled connections that cause no delay. Nothing in core bounds the connection count.

RISKS:
- More concurrent stalled connections than the pool width (106 with defaults) can still delay other callers until their deadlines pass, up to `requestReadTimeoutMs`. A connection limit belongs to API Gateway or the load balancer. This is written into the README Known limits.
- A stalled body usually gets only a connection close, not a 400, because the socket is already closed by the interrupt.
- I have not yet seen a SubagentStop hook refusal, so I have no message to quote. If it refuses, the cause is the 3 `StaleVectorSpec` failures. They keep the marker `.claude/.last-test-run` unwritten, and I did not touch it.
- Leftover background waiter shells from my polling loops may still exist. They only poll logs and hold no sbt or java processes (checked: no java running).

MANUAL ACTION REQUIRED: none.

BLOCKED-ON OWNER: none for D4. The remaining red is rag-engineer's D3 (`StaleVectorSpec`, 3 tests), routed next.
BLOCKED-ON EVIDENCE: none.
NEXT GATE: rag-engineer fixes D3. Then `sbt check` goes green and `markTestRun` runs. Then test-engineer reruns `sbt check` and records the counts.

Route table (unchanged by this repair; the table in modules/services/README.md is current):
- GET /healthz: 200
- GET /readyz: 200, 503
- GET /metrics: 200
- POST /v1/query: 200, 202, 400, 401, 404, 409, 413, 429, 503, 504
- GET /v1/jobs/{jobId}: 200, 404
- GET /v1/jobs/{jobId}/result: 200, 202
- GET /v1/explain/{queryId}: 200
- GET /v1/evidence/{evidenceId}: 200
- GET /v1/graph/nodes/{nodeId}: 200
- GET /v1/graph/nodes/{nodeId}/neighbors: 200
- Unknown route: 404 or 405.
These status codes are not newly verified in this run. The code-to-status mapping lives in `ErrorModel.scala`.

Timeout and retry policy:
- New: the request read (request line, headers and body) is bounded by `services.http.requestReadTimeoutMs` (default 5000, bounds 1000 to 60000). The connection is closed on expiry.
- Unchanged:
  - Evidence route: `services.evidence.timeoutMs`.
  - Graph routes: `services.graph.timeoutMs`.
  - Job and explain reads: `services.evidence.timeoutMs`.
  - Synchronous query: `services.query.syncTimeoutMs`, answering 202 with the job reference.
  - Retries: idempotent reads on transient errors only, inside the route's remaining deadline; the model call is never retried by the service.
