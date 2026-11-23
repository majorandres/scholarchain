# service-engineer, wave 4 (repair round 2) — report (saved verbatim by the orchestrator)

STATUS: COMPLETE
OWNER: service-engineer
WORK ORDER: Phase 11 wave 4, repair round 2 (T5, T8): findings F1 (major), m1, m2, and the README sentence at lines 184-186.

FILES CREATED: none
FILES MODIFIED:
- modules/services/src/main/scala/org/scholarchain/services/HttpLayer.scala
- modules/services/src/test/scala/org/scholarchain/services/ReadTimeoutSpec.scala
- modules/services/README.md

COMMANDS RUN:
- sbt "services/testOnly org.scholarchain.services.ReadTimeoutSpec", twice before the fix. The second run's output is the red log.
- sbt services/scalafmt, services/Test/scalafmt and the same testOnly (plus QueryApiSpec after the second fix) after the fix.
- sbt check. See VALIDATION RESULTS for an overlap problem.
- pgrep, ps, grep and tail, for inspection only.

TEST RESULTS:
- Red run (before the fix, saved as modules/services/target/p11-r2-services-red.log): ReadTimeoutSpec Total 11, Failed 5, Passed 6. The failures were RT-5, RT-6, RT-7b, RT-8 and RT-9.
- Green run after the fix: ReadTimeoutSpec plus QueryApiSpec Total 26, Failed 0.
- sbt check, final state of modules/services/target/p11-r2-services-check.log: all test tasks report Failed 0. The services task is Total 107, Failed 0, Passed 107, and ReadTimeoutSpec shows 11 total, 0 failed.
- The other per-task totals in the final run are 353, 57, 372 (1 ignored), 212, 435, 499, 201 and 375. The log does not label them by project.
- In tests/integration, SlowClientSpec (4 tests, 0 failed) and LogRedactionHttpSpec (7 tests, 0 failed) stayed green.
- The log ends with "Test marker updated after 9 passing test tasks" and "[success] Total time: 970 s, completed Nov 22, 2026, 8:46:42 PM".

VALIDATION RESULTS:
- Overlap in the check log. I started `sbt check` twice by mistake: I took the first run's early "[success]" lines for completion and started a second. Both wrote to the same `p11-r2-services-check.log`, so the log holds two interleaved runs. A third apparent sbt client (pid 1316657) also appeared while the log was being written; I did not start it and could not identify it.
- Every run in the log ended with no failures. An earlier run, before my second fix, had failed QueryApiSpec; that failure is no longer in the log.
- The orchestrator should rerun `sbt check` alone for a clean log if it needs one. I stopped none of the processes because none of mine were left running.
- The sbt server pid 1176941 is still alive.

F1 (a) FIXED. Red tests: RT-5 and RT-6. Green after the fix.
- Red evidence: RT-5 (a GET to /healthz with Content-Length: 1 and no body) stayed open past 4 s. RT-6 (graph.threads + 1 such GETs to /v1/graph/nodes/{id}, then a normal graph GET) got HttpTimeoutException instead of 200. So the reviewer's JDK drain-on-close reasoning is confirmed, and the graph threads were pinned.
- Mechanism: `readRequestBody` runs for every request, whatever the method or route, before auth and routing. It keeps up to maxBodyBytes+1 bytes. If the body is over the limit, it reads and discards the rest. All of this happens under the read deadline. The deadline is marked complete only after the body has ended. Replies therefore never close an exchange with unread bytes. This also covers POSTs to unmatched routes and POSTs that fail authentication.

F1 (b) PARTLY REFUTED.
- RT-7 is the case as described: a chunked POST, one chunk of max+1 bytes, no last chunk. It passes on the old code, so it is kept as a regression guard. In that case the JDK did not block on close.
- A variant does reproduce it. RT-7b declares a chunk of 2×max but sends only max+1 bytes. The connection stayed open before the fix and closes within the timeout after it.
- RT-7c (a POST that declares an over-limit Content-Length and sends nothing) passed before the fix. It is also a guard.
- A POST declaring a length over the limit still gets 413 at once without reading the body, as QueryApiSpec "declared body length over the limit is refused before the body is read" requires. For that case the deadline stays armed through the reply and its close. Those replies are always written on the front thread.
- Non-POST requests with an over-limit declared length are read and discarded under the deadline.

m1 FIXED. Red test RT-8, green after the fix.
- `ReadDeadline.complete()` now returns false when the deadline had expired.
- After the body is read, a late expiry clears the interrupt flag and throws `ReadTimedOut`. The client gets 408 with Connection: close, and the query is not run.
- I added a test seam `ApiServer.afterBodyRead`, private[services], which makes the late expiry deterministic. RT-8 also checks that the next requests on the service are normal (the flag does not leak).
- The non-POST window no longer exists, because every method now completes the deadline only after its body is consumed.

m2 FIXED. Red test RT-9, green after the fix.
- A read timeout now goes through `Reply.readTimedOut()`. The access line and the metrics record status 408 with `"outcome":"READ_TIMEOUT"` and `"delivered":false` when the interrupt closed the socket (`"delivered":true` for the late-expiry case).
- RT-9 asserts that no 400 appears in the access log or the metrics, and that 408 appears in both.
- I corrected the README table row at line 153. I also corrected the front-pool sentence at 184-186 and extended the "Slow clients" note with the F1 coverage.
- Note for the orchestrator: the 408 body carries `"code":"INVALID_REQUEST"`, because `ErrorCode` has no 408 entry. The README status table is generated from `ErrorCode.table`, so 408 is not in it. It is documented only in the timeout row.

ASSUMPTIONS:
- An over-limit non-POST body is read and discarded until the deadline expires. This is bounded by time, not by bytes.
- An over-limit POST body that is actually sent in full gets its 413, but the client may see a closed connection if the sending takes longer than the deadline.

RISKS:
- The check log is interleaved, as described above.
- A stalled over-limit non-POST body reads until the deadline expires, then the connection is closed with no reply.
- The 408 is a new status in the access log and the metrics. No test under `tests/**` broke, but the status table in the README does not list it.

MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none.
BLOCKED-ON EVIDENCE: none.
NEXT GATE: Reviewer rereads the full diff (review-report-2.md). A clean solo `sbt check` rerun is advisable because the log is interleaved.

OUTPUTS (logs):
- modules/services/target/p11-r2-services-red.log
- modules/services/target/p11-r2-services-green.log
- modules/services/target/p11-r2-services-check.log

Route table: unchanged by this round. The only addition is the status 408 on any route when the read deadline passes. The status table in the README is generated and unchanged.

Timeout and retry policy:
- The read deadline (`services.http.requestReadTimeoutMs`) now covers the request line, the headers and the whole body of every method.
- When it passes, the thread is interrupted and the connection is closed. The log and metrics record 408 READ_TIMEOUT.
- A late expiry after a complete body gets 408 and the request is not run.
- No retries were added or changed.
