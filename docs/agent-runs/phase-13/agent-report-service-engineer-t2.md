STATUS: COMPLETE
OWNER: service-engineer
WORK ORDER: Phase 13, deferred tier-2 run after wave 2. Four items: Phase 11 N1, Phase 11 N2, Phase 10 N7 (G4), and tier 3 G3 (README only).

FILES CREATED:
- modules/services/src/test/scala/org/scholarchain/services/WriteOnceRetrySpec.scala
- modules/services/src/test/resources/contracts/error-request-timeout.response.json

FILES MODIFIED:
- modules/services/src/main/scala/org/scholarchain/services/ErrorModel.scala
- modules/services/src/main/scala/org/scholarchain/services/HttpLayer.scala
- modules/services/src/main/scala/org/scholarchain/services/Resilience.scala
- modules/services/src/main/scala/org/scholarchain/services/ServiceApp.scala
- modules/services/src/test/scala/org/scholarchain/services/ReadTimeoutSpec.scala
- modules/services/src/test/resources/contracts/manifest.json
- modules/services/README.md
Nothing outside modules/services/**. No change under modules/core was needed: `ErrorCode` is in services (`ErrorModel.scala`), so no BLOCKED-ON.

COMMANDS RUN (all observed):
- `sbt "services/testOnly WriteOnceRetrySpec ReadTimeoutSpec"` (red run, log /tmp/claude-1001/p13svc-t2-red.log)
- `sbt services/scalafmt services/Test/scalafmt "services/testOnly WriteOnceRetrySpec ReadTimeoutSpec ContractSpec ReadmeSpec"` (green run 1, log /tmp/claude-1001/p13svc-t2-green.log)
- `sbt services/Test/scalafmt "services/testOnly ReadTimeoutSpec"` (green run 2, log /tmp/claude-1001/p13svc-t2-green2.log)
- `sbt check` in the background (log /tmp/claude-1001/p13svc-t2-check.log)
- All with XDG_RUNTIME_DIR=/tmp/claude-1001/x, one sbt at a time. No curl, no AWS, Anthropic or Voyage call.
- No sbt, ServiceMain or test JVM was left running; I checked with pgrep after the final sbt exit.

TEST RESULTS:
- Red run (new tests against the old code, with a no-retry `callWriteOnce` stub so the spec compiled): "Total 20, Failed 8, Errors 0, Passed 12".
  - N1 test failed. ReadTimeoutSpec.scala:253 saw the code was not `REQUEST_TIMEOUT`.
  - The N2 chunked-POST test failed: "no 413, got: " (empty).
  - The N2 GET-with-huge-declared-length test failed: "no 413, got: " (empty).
  - The N2 POST-declared-over-limit test failed, because the reply had no `Connection: close`.
  - N7 audit put failed once: the answer showed `evidencePersisted:false, evidenceNotPersisted:["audit"]`.
  - N7 items put failed once: the answer showed `evidenceNotPersisted:["items"]`.
  - N7 always-failing put: the call count was 1 each, not `maxAttempts`.
  - N7 guard `callWriteOnce` test: 1 attempt instead of `maxAttempts`.
  - The N7 "not transient is not retried" test passed on both old and new code, as designed.
- Green: 31 of 31 on the first targeted run except one. I then changed the N2 chunked test input, and ReadTimeoutSpec passed 15 of 15.
- Exception to red-first: the chunked N2 test was first written with a chunk of exactly `max + 1` bytes. It failed on the new code too, because the JDK chunked stream waits for the next chunk header after a finished chunk. I changed the input to a chunk that declares `2*max` and sends `max + 1`, the RT-7b shape. The old code closes that input silently at the deadline, the same failure as in the red run. I did not rerun the old code against the revised input. A chunked body that ends exactly at `max + 1` bytes and then stalls is still closed at the deadline (RT-7 regression guard). The README says "after max + 1 bytes" without this nuance.
- `sbt check`: `[success] Total time: 957 s`, "Test marker updated after 9 passing test tasks".
- Per-task totals from the log: 360, 57, 390 (1 ignored), 212, 451, 123, 510, 201 and 375 passed, with 0 failed. The 123 follows the services ReadTimeoutSpec lines (the first of those two services lines is "ReadTimeoutSpec ... 15 total"), so it is most likely the services total, but I did not map each total to a project name.
- The log shows Spark stack traces from the Spark tests' negative cases. The run ended in success.

VALIDATION RESULTS:
- Contract tests: the one-example-per-code check, the example-versus-table check and ReadmeSpec's status-table check all pass with `REQUEST_TIMEOUT`.
- scalafmt ran on my own files only.

ASSUMPTIONS:
- A non-POST over-limit body is refused with 413 before authentication and routing, on the front thread. A POST is still refused in `route`, after authentication, as before.
- The N7 retry sits in `GuardedPorts.wrap`, driven by a new `writeOnce` predicate. It matches `EvidenceBundles.write` and `writeItems` on the tables guard. Both are only called from the runtime's audit writer. They are retried only on `StorageFailure.isTransient`, without needing a route deadline, and only inside jobs.

RISKS:
- The README G3 wording follows `phase-10/decisions.md`. I did not add a separate test for the claim-expiry behaviour; it was already covered in the earlier phases.
- The over-limit 413 path now sets `Connection: close` on the POST path as well. The existing 413 contract example runs and passes.
- Retried puts add backoff sleeps inside a job, at most `maxAttempts` per put, in the existing job thread.

MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer review of the Phase 13 services diff, then the human gate.

OUTPUTS (logs): /tmp/claude-1001/p13svc-t2-red.log, /tmp/claude-1001/p13svc-t2-green.log, /tmp/claude-1001/p13svc-t2-green2.log, /tmp/claude-1001/p13svc-t2-check.log

Route table: no route was added or removed, and no route's status set changed except as follows.
- `REQUEST_TIMEOUT` 408 is a new error code. It is sent by any route when the read deadline expires just after a complete body. It is in the README status table and has a contract example (`error-request-timeout`, `run:false`).
- 413 `PAYLOAD_TOO_LARGE` now also applies to every method, with `Connection: close`:
  - A declared `Content-Length` over the limit gets it before any byte is read.
  - An undeclared body gets it after `max + 1` bytes.
  - A non-POST gets it before authentication, and a POST after authentication and routing.
- Other routes and status codes are unchanged from wave 1: `/healthz`, `/readyz`, `/metrics`, `POST /v1/query`, the job, result, explain, evidence and graph reads. The retrieval mode and M5 behaviour are unchanged.

Error codes changed:
- Added `REQUEST_TIMEOUT` (408, retryable true) in `ErrorModel.scala`. `Reply.readTimedOut` now sends it instead of `INVALID_REQUEST`.
- `PAYLOAD_TOO_LARGE` stays 413, non-retryable, and now carries `Connection: close`.

Timeout and retry policy as it now stands:
- Read deadline: `services.http.requestReadTimeoutMs` (1000 to 60000, default 5000) covers the request line, the headers and the body of every method.
  - A body within the limit is read to its end under the deadline. An expiry just after a complete body gives 408 `REQUEST_TIMEOUT` with `Connection: close`, and the request is not run.
  - An over-limit body is not read to its end. The 413 is written on the front thread with the deadline still armed, so the JDK close-time drain is bounded by the deadline.
  - Any other expiry closes the connection. The logs and metrics record 408 with `READ_TIMEOUT` and `delivered:false`.
- Route timeouts are unchanged: graph routes 504 `TIMEOUT`, synchronous query 202 with the job continuing, and the others as in the README.
- Retries:
  - At most `services.retry.maxAttempts` attempts, only on `StorageFailure.isTransient`, with jittered backoff between `retry.baseDelayMs` and `retry.maxDelayMs`.
  - Idempotent reads are retried only while the route deadline can hold the wait plus one more call.
  - New (N7): the write-once audit put (`EvidenceBundles.write`) and the evidence-item puts (`writeItems`) are retried in a job, with no route deadline needed. A duplicate that already landed reads as `Unchanged`.
  - `persistFinal` retries the terminal job write (N3) within the same bound.
  - Every other table write is one attempt: job create and progress updates, the idempotency claim, and the session summary.
  - The model and a `GraphTimeout` are never retried by the service.
- README updates: the error table and its note, the validation-order sentence, the request-read row, the retries bullet (it no longer says table writes are never retried), "Slow clients" (the over-limit sentence is corrected), and "Known limits" with the G3 text (a failed or abandoned job keeps its key until the claim expires, and a new `Idempotency-Key` recovers it).
