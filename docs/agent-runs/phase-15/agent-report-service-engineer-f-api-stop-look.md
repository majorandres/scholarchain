STATUS: COMPLETE
OWNER: service-engineer
WORK ORDER: Phase 15 close, read-only diagnosis of the F-api sc-query-2 exception and of job handling at task stop. Report only.
FILES CREATED: none in the repository. Scratch only, in /tmp/claude-1001/phase-15-w2-results/exp-f-api-task-stop-extra/svc-look/: events.py, show.py, cwl.json (the one CloudWatch result), cwl.err (empty).
FILES MODIFIED: none. 04-api-log.json was only read.
COMMANDS RUN:
- Read of the collection report and source files; grep and sed -n on docs and modules (read-only).
- python3 -I events.py on 04-api-log.json.
- One CloudWatch call: `AWS_PROFILE=scholarchain-ro aws logs filter-log-events`, Region us-east-1, group /scholarchain-course/api, the old task's stream only, 03:33:30Z to 03:34:30Z. It returned rc=0 and 7 events, and no nextToken.
- python3 -I show.py on cwl.json, with account-ID masking.
- Guard blocks, not worked around, each followed by a rewrite that avoided the trigger:
  - a relative `cwl.err` target after `cd`;
  - two compound greps blocked as G1 "system power state change". The text in both was the word "shutdown", a false positive.
- No sbt, build or test. No stop hook named `sbt check`.
TEST RESULTS: none run.
VALIDATION RESULTS: see answers. Anything marked hypothesis is not proved.
ASSUMPTIONS:
- The CloudWatch timestamps are the AWS clock.
- The thread name "sc-query-N" comes from the query group's Bulkhead. Its name is assumed to be "query".
RISKS: the time SIGTERM reached the JVM is not recorded anywhere. Everything about the order of events at the app depends on it (hypothesis below).
MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: the orchestrator passes the findings to the incident record. The human decides whether to fix them or record them as Phase 17 known limits.

Q1. The exception

All events of the old task (stream api/api/bc820b80...), 03:33:30Z to 03:34:30Z. The captured file and CloudWatch agree. The captured file holds only the last two of these events. Nothing is masked beyond the stream name. Account IDs were not present.
- 03:33:31.780 `{"event":"query-accepted","queryId":"sc-query:v1:0e567d33...","jobId":"sc-job:v1:6c5205af3030...","requestId":"cffd4b9e-...","traceId":"1-6b0a4b8b-29f5e8b3000ac0dc585130aa"}`
- 03:33:31.781 `{"event":"access",...,"route":"POST /v1/query","status":202,"latencyMs":11,"caller":"7cf0cfab"}`
- 03:33:31.803 `{"event":"query-accepted","queryId":"sc-query:v1:b205230d...","jobId":"sc-job:v1:75e8b9da46633cf8...","requestId":"10f18636-...","traceId":"1-6b0a4b8b-1e89f801281fee9b23ea14cf"}`
- 03:33:31.803 access POST /v1/query 202, 13 ms.
- 03:33:33.267 access GET /readyz 200, 0 ms.
- 03:33:46.809 `{"event":"access","requestId":"fc2e5659-...","traceId":"0821c42f...","method":"GET","route":"GET /healthz","status":200,"latencyMs":0,"caller":null}`
- 03:33:48.741 `Exception in thread "sc-query-2" ` (33 characters, ending in a space).

In the order's 03:33:36Z to 03:34:00Z window, only the last two events fall inside. Nothing follows 03:33:48.741 in the stream through 03:34:30Z. The trace was cut off, and no stack lines, class name or message were logged.

- **Why there is a trailing space.**
  - This is the JDK default handler's first print: `Exception in thread "<name>" ` is written, then `printStackTrace` follows.
  - The first write reached the log. The rest never did.
  - Why the rest was lost is a hypothesis: the container log pipe closed during the stop. It is unproved. The text cannot be recovered, and the log expires about 2026-12-11.
- **What it is, from the code. The exact class is not proved.**
  - The line comes from an uncaught throwable that ended a pool worker thread.
  - `runJob` catches only `NonFatal` (QueryService.scala:508-510), and Scala's `NonFatal` excludes `InterruptedException`. So an interrupt in rag stage code, or in the final write's retry sleep (QueryService.scala:471), escapes `runJob` and kills the worker.
  - `GuardedLlm` rethrows the interrupt and re-sets the flag (Resilience.scala:267-270). The `DownstreamGuard.attempt` guard on storage calls does the same (Resilience.scala:160-165).
  - Best hypothesis: `java.lang.InterruptedException`, from `bulkhead.pool.shutdownNow()` in the shutdown hook (see Q2).
- **Is `sc-query-2` the thread that ran job 75e8b9da?** Not provable. The logs carry no thread name next to a job ID.
  - Thread names come from `Bulkhead.factory` (HttpLayer.scala:288-294). It numbers workers 1 to 4 in creation order.
  - The pool is fixed (HttpLayer.scala:273-281). After the first four jobs ever run, any task can land on any worker.
  - Circumstantial support: 75e8b9da's last update was in stage synthesis at 03:33:46.285. The exception came 2.5 s later. It was the only sc-query exception logged, and 75e8b9da is the only in-flight job with no terminal write.
  - Treat the link as a hypothesis.

Q2. SIGTERM behaviour, from the code

1. **Shutdown hook.** There is one.
   - ServiceMain.scala:148-151 runs `running.server.stop()` and then counts down the latch that `main` waits on.
   - `ApiServer.stop` (HttpLayer.scala:400-404) does three things in order:
     - `server.stop(0)`: the listener closes at once with a 0 s delay;
     - `app.shutdown()` (ServiceApp.scala:262-265): `timers.shutdownNow()` and `bulkheads.values.foreach(_.stop())`;
     - `front.shutdownNow()`.
   - `Bulkhead.stop` is `pool.shutdownNow()` (HttpLayer.scala:284). That interrupts every worker, including `sc-query-N`, and drops queued tasks.
   - There is no drain: no readiness flip, no stop to new work, and no wait for running jobs.
2. **Bounded wait.** None in the app. There is no `awaitTermination` anywhere in `modules/services/src/main` or `modules/rag/src/main`. The only bound is ECS's own container stop timeout, which is the 30 s default. `grep stopTimeout|stop_timeout` over infra/terraform found nothing, so the default applies. The worker threads are daemons (HttpLayer.scala:291-292), so they never hold the JVM open.
3. **Is any in-flight job marked FAILED at shutdown? No.**
   - Nothing in the hook touches `JobRecord`.
   - The interrupted thread throws out of `runJob` (QueryService.scala:481-516). It skips `persistFinal` (:511), `metrics.jobFinished` (:512), `permits.release()` (:513) and `done.complete` (:514).
   - The row stays RUNNING with the stage's last `updatedAt`.
   - A reader sees FAILED `JOB_ABANDONED` only through `JobRecord.effective` (core ServiceRecords.scala:294-307), called from `QueryService.job` (QueryService.scala:523-529) and from the replay paths (:271, :302, :315). It applies once `updatedAt` is older than `staleAfterMs` (300000). The stored row is never rewritten.
   - This matches the 2026-11-28 observation: row RUNNING, reads as FAILED from 03:38:46Z.
4. **Why 3 jobs finished and 1 did not.**
   - **Evidence that the app kept running normally after STOPPING.** Healthz was served at 03:33:46.809. That means `server.stop(0)` had not run by then, so the hook had not run.
   - **Hypothesis: SIGTERM reached the JVM only between 03:33:46.8 and 03:33:48.7.** ECS stoppingAt was 03:33:36.287, so SIGTERM arrived about 10 to 12 s later. The delay is unexplained and not recorded.
   - **Hypothesis on the other three jobs.** If it holds, the three jobs (updates at :37.5, :41.9, :44.8) simply completed under normal operation. That includes their final write, `persistFinal` at QueryService.scala:511. No graceful drain was involved.
   - **Hypothesis on 75e8b9da.** It was in synthesis, waiting on the model call, when the hook's `shutdownNow` interrupted it (hook code at HttpLayer.scala:400-404 and :284). The interrupt path is described under Q1.
   - **If SIGTERM had arrived at 36.3 instead,** more than one job would have been interrupted. The three finished jobs argue against that, but they do not prove the SIGTERM time.
   - Nothing in the code orders or selects which jobs survive. It depends on whether a job finishes before the hook runs.

Q3. Designed or defect?

Verdict: partly designed, partly a defect. File:line evidence is below.
- **Designed.**
  - The read-time staleness rule is documented: docs/api.md:141, README.md:98, runbook.md:229.
  - docs/service-limits.md:192 gives the rule `staleAfterMs` greater than `2 * llmTimeoutMs`.
  - The Phase 10 G3 known limit (docs/agent-runs/phase-10/decisions.md:17-20, review m5 and N2) says a failed or abandoned job keeps its key until the claim expires. The run matches it: the replay of 75e8b9da at 03:40:10Z returned 202 with state FAILED and the same job, and the client must send a new `Idempotency-Key` (docs/api.md:135, README.md:257-260).
  - Task death leaves the row RUNNING by design, because the lost process cannot write.
- **Defect (the SIGTERM path is neither designed nor documented).**
  - A graceful stop, where ECS gives the app 30 s, is not handled gracefully.
    - Hook order: `server.stop(0)`, then `shutdownNow`, with no drain (ServiceMain.scala:148-151, HttpLayer.scala:400-404).
    - A job that an interrupt kills never gets a terminal write, even though the process is alive for several more seconds.
    - Its permit and metrics counters are never released (QueryService.scala:511-514).
    - The Phase 10 review's N6 class (a throwable that is not NonFatal skips the final write, review-report.md:152) was only treated as a fatal-error case. The interrupt at stop was not considered.
  - The interrupted job's audit row and token spend are lost. The collection report confirms 75e8b9da has no audit row.
  - I found no test or doc for SIGTERM or hook behaviour. README.md "Known limits" (:250) has no entry for it. This is stated from grep, not from a full test-tree read.
- **Smallest fix (not made).**
  - `runJob` catches `InterruptedException` separately. It restores the interrupt flag, writes `JobRecord.failed` (a retryable code, for example `JOB_ABANDONED` or a new shutdown code) with `persistFinal`, and releases the permit.
  - The write needs a brief non-interrupted window, because the interrupt flag makes the DynamoDB call fail. Do the write on a cleared flag, or give the hook a bounded drain: stop admitting new work, `awaitTermination` for about 20 s (below ECS's 30 s), then `shutdownNow`.
  - The hook should flip readiness to not ready before stopping the listener.
  - Test: a services test (JobsSpec style, ControlledLlm holding a job in the model call) calls `ApiServer.stop()`. It asserts that the stored job is terminal FAILED with the chosen code within the bound, and that the permit is released. It fails without the change, because the job stays RUNNING.
  - A second case: a job that finishes inside the drain window ends SUCCEEDED.
  - The same change alone does not fix the unexplained SIGTERM delay or the log truncation. Those need infra or log-driver investigation.

Q4. For the incident record

- **Timing of the old task.**
  - It kept serving healthz after STOPPING, so its liveness stayed 200 until at least 03:33:46.8. There is no readiness flip at stop, so the app never reported not ready.
  - The 14 gateway 500s and the 503 are from API Gateway with no target (collection Q2). The old app logged no 5xx.
  - The old app's metrics line stopped too. Its metrics timer is cancelled in the hook (ServiceApp.scala:263), and I saw no metrics line after 03:33:48.
  - Only the last log events were captured, so no later `job-failed`, `job-write-failed` or shutdown line exists for the old task. Only the one truncated line exists.
- **Replacement task.** No startup sweep of stranded jobs exists. In the code I read, abandoned jobs surface only through the read-time rule.
- **Retryability.** JOB_ABANDONED is 503 and retryable (ErrorModel.scala:29). A client that retries with the same key gets the same FAILED job, and with a new key it pays for the query twice. See Phase 10 m1 and N2.
- **Spend.** The lost job's planner and synthesis calls were issued but are unrecorded, as the collection report says.
- **Caveats.** The state RUNNING stays in the table. Anything that counts RUNNING rows will count 75e8b9da forever.
- **Open items I could not close.**
  - the SIGTERM arrival time;
  - the thread-to-job link;
  - the exception class and message;
  - why the stack lines were not logged.

Route table / timeout policy: not applicable. This diagnosis changed no route. The only relevant policy is the 30 s ECS container stop default, with no `stopTimeout` set in Terraform (grep found none). The app has no bounded wait of its own.

---
Orchestrator notes (not part of the agent's report):
- Archived verbatim; only the harness's two-space indent was removed.
- The human's decision (decisions.md W2-X): no code changes before submission. The SIGTERM defect (the hook has no
  drain; an interrupted job gets no terminal write; its permit, metrics and audit row are lost) becomes a Phase 17
  known limit with file:line. Owner of a later fix: service-engineer (modules/services), with a feature test as
  described.
- The guard's G1 false block on the word "shutdown" in a grep pattern is noted for factory-engineer's false-block list
  at the gate. It is not in docs/agents.md's false-block list.
- Routed next: incident-responder's incident record, which uses this report, the F-api collection and the
  smoke-after-start diagnosis.
