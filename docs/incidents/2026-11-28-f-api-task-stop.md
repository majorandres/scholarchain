# Incident record: INC-2026-11-28-F-API, planned api task stop (Experiment F-api)

Written by incident-responder for Phase 15 close, L10. All facts come from the Phase 15 reports
named under "Sources". Times are UTC on the AWS clock unless marked "runner clock". Nothing here
was re-measured. The runtime was destroyed at 04:45Z, so no live check is possible.

## 1. Summary

| Field | Value |
|---|---|
| Incident ID | INC-2026-11-28-F-API |
| Type | Planned safe failure exercise (spec "Incident and rollback requirements": "A runtime service task is terminated and ECS replaces it"). Not a real outage. |
| Trigger | The human ran `aws ecs stop-task` on the one running api task (short ID `bc820b80`, stop code UserInitiated). |
| Run of record | Attempt 2, `run-20261128T033117Z-60cd923344d3` (runner exit 0, PASS, 03:31:17Z to 03:40:31Z). |
| Attempt 1 | `run-20261128T032630Z-60cd923344d3`, runner exit 4 (FAIL). A runner fault. Nothing was stopped (section 5). Kept as a failed run. |
| Commit | `60cd923344d3` (approved commit `ec167a281bf3`), manifest `exp-f-api-task-stop` (manifestSha256 `68b6b2da6091`), Region us-east-1. |
| Limits | ecsMaxTasks 2, maxConcurrency 3, cost ceiling $1.50. |

## 2. Start and end time

- Start: 03:33:36.287Z, ECS STOPPING of the api task (the stop command; the human's marker says
  03:33:38Z on the WSL clock, about 1.7 s ahead of ECS, a hypothesis).
- User-visible start: 03:33:38.044Z, the first gateway 500.
- End of the user-visible outage: 03:34:12.077Z, the first successful gateway request (readyz 200).
- Service back to steady state: 03:34:49.964Z (ECS "reached a steady state").
- The one lost job (75e8b9da) is not recovered. It has no end time (section 8).

## 3. Detection source

- The runner's readiness loop (`/readyz` samples every 5 s): last 200 at 03:33:34.534 (runner clock),
  first non-200 at 03:33:39.808, first 200 at 03:34:14.920. It reported readinessLost = true.
- The API Gateway access log, which holds the 14 HTTP 500s and the 1 HTTP 503.
- The stop was planned, so there was no alarm. ECS service events and task data were read afterwards.

## 4. User-visible impact

Outage length, three views:

| View | Length |
|---|---|
| API Gateway: first 500 (03:33:38.044) to first 200 (03:34:12.077) | 34.0 s |
| ECS STOPPING (03:33:36.287) to the app's first readyz 200 (03:34:12.519) | 36.2 s |
| Runner, from the human's stop marker (03:33:38) to its first 200 (03:34:14.920) | about 37 s (36.9 s) |

Use the AWS-side times. Runner and gateway timestamps differ by 0.4 to 2.8 s with no constant offset;
the cause is unexplained (WSL clock behaviour is a hypothesis).

Errors seen by clients:

- 14 HTTP 500s, 03:33:38.044 to 03:34:02.422. Each has integrationErr "No target endpoints found for
  integration" (the Cloud Map integration), latency 23 to 58 ms, and a 35-byte body (the text
  `{"message":"Internal Server Error"}` is inferred from the length). 8 were load requests and 6 were
  readiness samples.
- 1 HTTP 503 at 03:34:07.260, latency 38 ms, 33-byte body (inferred `{"message":"Service Unavailable"}`).
  It matches the runner's readiness 503. The trigger (a registered target not yet listening) is a
  hypothesis. The new app began listening at 03:34:09.011.
- All 14 500s and the 503 came from API Gateway, not from the app. The app log has no 5xx in the window.
- The old task kept answering `/healthz` after STOPPING (200 at 03:33:46.809). The app never
  reported not-ready, because the shutdown hook has no readiness flip.

Jobs:

- 4 jobs were in flight at the stop (created before STOPPING with a row update after it).
  - 3 SUCCEEDED (20bc4784, d78221d8, 52c5037f; last updates 03:33:37.5, 03:33:41.9, 03:33:44.8).
  - 1 (75e8b9da) was lost. It was accepted at 03:33:31.803, last updated 03:33:46.285 in stage
    `synthesis`, and left RUNNING. A read shows FAILED `JOB_ABANDONED` from 03:38:46.285 (the 300000 ms
    staleness rule). The replay at 03:40:10.445 returned HTTP 202, state FAILED, the same job.
- No job was created on the old task after the stop. The first job on the replacement was created at 03:34:12.517.
- 8 requests were refused during the outage (the 8 load 500s, w0 and w1, #18 to #21). They never
  created a job. They were replayed at 03:40:08 to 03:40:21 into 8 new jobs, all SUCCEEDED, stage audit, VERIFIED.
- The other 51 replays (same Idempotency-Key) returned the original SUCCEEDED job (HTTP 200).
- Other effects: replacement start-up CPU 95.0 % max at 03:34 (task 0.5 vCPU, 1 GiB). 7 abstentions
  occurred in the two attempts; none was caused by the stop.

## 5. Trace and run IDs

- Run IDs: attempt 2 `run-20261128T033117Z-60cd923344d3`; attempt 1 `run-20261128T032630Z-60cd923344d3`.
- Stopped task: `bc820b80` (stoppingAt 03:33:36.287, executionStoppedAt 03:33:59.780, stoppedAt
  03:34:26.613, exit code 143). Replacement task: `de366061` (created 03:33:41.045, startedAt 03:34:13.066).
- Lost job: `sc-job:v1:75e8b9da46633cf8...`, queryId `sc-query:v1:b205230d...`, requestId `10f18636-...`,
  trace ID `1-6b0a4b8b-1e89f801281fee9b23ea14cf` (all truncated in the source). Accepted by the old app at
  03:33:31.803, HTTP 202, 13 ms.
- Job 6c5205af (trace `1-6b0a4b8b-29f5e8b3000ac0dc585130aa`) finished at 03:33:34.2, before the stop. It
  was not in flight.
- Per-job table: the experiment-engineer's `12-job-table.txt` (and `16-inflight-at-stop.txt`) in the
  raw collection folder `exp-f-api-task-stop-extra/`. Raw files are archived only through
  `scripts/archive-evidence.sh`.

Attempt 1, for the record: runner exit 4. The gate timed out because the HUMAN ACTION block went only
to `runner.log` and never reached the human's console. No api task stopped between 03:26:30Z and
03:31:17Z. The only stop in the data is attempt 2's. All 60 requests got 202 and all 60 jobs SUCCEEDED.

## 6. Timeline (AWS clock)

| Time (UTC) | Event |
|---|---|
| 03:31:17 | Attempt 2 starts. |
| 03:33:31.8 | POST 202 for job 75e8b9da on the old task (and 6c5205af at 03:33:31.78). |
| 03:33:33.2 | Last good gateway response before the stop (readyz 200). |
| 03:33:36.287 | ECS STOPPING of `bc820b80`, stopCode UserInitiated. |
| 03:33:37.5 to 03:33:44.8 | 3 in-flight jobs finish and are written SUCCEEDED. |
| 03:33:38.044 | First gateway 500 (outage begins for clients). |
| 03:33:41.045 | Replacement task created. Service event "started 1 tasks" at 03:33:41.091. |
| 03:33:45.231 | Replacement network attachment connected. |
| 03:33:46.285 | Last row update of job 75e8b9da (stage synthesis). |
| 03:33:46.809 | Old app still serves `/healthz` 200. |
| 03:33:48.741 | Old app's last log line: `Exception in thread "sc-query-2" ` (truncated, 33 characters). |
| 03:33:53.050 | Replacement image pull started. |
| 03:33:59.780 | Old task executionStoppedAt. |
| 03:34:02.422 | Last gateway 500. |
| 03:34:07.260 | The one gateway 503. |
| 03:34:09.011 | New app listening on 0.0.0.0:8080. 03:34:11.892 "ready". |
| 03:34:12.077 | First successful gateway request (readyz 200). Outage over. |
| 03:34:13.066 | Replacement startedAt. |
| 03:34:26.613 | Old task stoppedAt. |
| 03:34:49.964 | Service reached steady state. |
| 03:38:46.285 | Job 75e8b9da begins to read as FAILED JOB_ABANDONED (staleness rule). |
| 03:40:03 to 03:40:25 | Replays: 51 SUCCEEDED (200), 1 FAILED (202, 75e8b9da), 8 new QUEUED jobs (202) that later SUCCEEDED. |
| 03:40:31 | Attempt 2 ends. |
| 04:45 | The human destroyed the runtime (toggles off). |

## 7. Root cause and contributing factors

Proved (from logs, ECS data, DynamoDB rows and code):

1. The trigger is the planned `stop-task`. This is the designed trigger of the exercise.
2. The client-visible errors are API Gateway's. While the single api task was stopping, the Cloud Map
   integration had no target. This is the 14 500s and the 1 503. The app returned no 5xx. With one task
   running (desired count 1), a stop is a full outage until the replacement is ready.
3. The shutdown hook has no drain, and this is the defect part.
   - The hook (`ServiceMain.scala:148-151`) calls `ApiServer.stop` (`HttpLayer.scala:400-404`): `server.stop(0)`,
     then `app.shutdown()` (`ServiceApp.scala:262-265`), then `front.shutdownNow()`.
   - `Bulkhead.stop` is `pool.shutdownNow()` (`HttpLayer.scala:284`). It interrupts every worker and drops queued tasks.
   - There is no readiness flip, no stop to new work, and no `awaitTermination` anywhere in
     `modules/services/src/main` or `modules/rag/src/main`.
   - `runJob` catches only `NonFatal` (`QueryService.scala:508-510`), and `NonFatal` excludes
     `InterruptedException`. An interrupted job skips `persistFinal` (`:511`), `metrics.jobFinished` (`:512`),
     `permits.release()` (`:513`) and `done.complete` (`:514`). Its row stays RUNNING.
   - No test or doc covers SIGTERM or hook behaviour, and `modules/services/README.md` "Known limits" (`:250`) has no entry.
     This is stated from grep, not from a full test-tree read.
4. The read-time staleness rule is designed and documented (`docs/api.md` section "5. Jobs" (line 155),
   `modules/services/README.md:95-98`, `docs/runbook.md` section "6. Common failures", row "A job reads
   `FAILED` with `JOB_ABANDONED`" (line 339), `docs/service-limits.md` section "API Gateway 30-second
   integration timeout: verdict", decision P5 and the `jobs.staleAfterMs` rule (lines 195-196 and 221-222)). A lost process cannot write, so a RUNNING row
   that reads as FAILED `JOB_ABANDONED` after 300000 ms is by design. The replay behaviour (the failed job
   keeps its key; the client needs a new `Idempotency-Key`) is the Phase 10 G3 known limit
   (`docs/agent-runs/phase-10/decisions.md:17-20`, `docs/api.md` section "4. POST /v1/query", paragraph
   "Idempotency", last sentence (lines 148-149)).
5. The lost job has no audit row. It is the only tracked job without one, so its token spend was never recorded.
6. ECS has no `stopTimeout` in Terraform (grep over `infra/terraform` found none), so the 30 s default applies.

Hypotheses, not proved:

- SIGTERM reached the JVM late, about 10 to 12 s after ECS STOPPING, between 03:33:46.8 and 03:33:48.7.
  Basis: `/healthz` was served at 03:33:46.809, so `server.stop(0)` had not run. The delay is unexplained
  and the SIGTERM time is recorded nowhere. If true, the 3 finished jobs completed under normal operation,
  not through a graceful drain. Nothing in the code decides which jobs survive.
- The line `Exception in thread "sc-query-2" ` is the JDK default handler's first print. The rest of the
  trace was lost, possibly because the container log pipe closed during the stop (unproved). The class
  is probably `java.lang.InterruptedException` from `shutdownNow`, but the line is truncated and
  the class and message are not logged. The text cannot be recovered. The log group keeps it until about 2026-12-11.
- The thread-to-job link is not proved. The logs carry no thread name next to a job ID. Circumstantial
  support: job 75e8b9da was in synthesis, last updated 2.5 s before the exception, and it is the only
  in-flight job with no terminal write.

Verdict (service-engineer): partly designed, partly a defect.

## 8. Measurement flaw in the exercise (the 403s)

All 844 job polls got HTTP 403 from API Gateway (174 in attempt 1, 670 in attempt 2). The polls are `GET /v1/jobs/{id}`
and every job ID contains `:`.

- Evidence: every 403 has responseLength 23 (`{"message":"Forbidden"}`), integrationErr "-" and latency
  0 to 3 ms (one 36 ms). That is a rejection before the integration. Polls still got 403, not 500, during
  the outage. The app log has no 403 and no `GET /v1/jobs` line.
- Colon-free paths with the same signer worked: `/readyz` and `POST /v1/query` had no 403.
- Cause, by elimination and not reproduced: `curl --aws-sigv4` (curl 7.81.0) signs paths with `:`
  wrongly. Poll path `load-tests/async-probe.sh:353`; signing `load-tests/async-probe.sh:236`. It is the same
  failure as decision K34 (`scripts/smoke-test.sh:14-16` and `:54-58`). Alternatives are not excluded.
- Consequence: the runner's numbers are not measurements.
  - "36 non-terminal at the stop" (`api-task-stop.sh:313-319`, written `:321-322`) counts jobs submitted
    before the stop, because every poll state was empty.
  - "0 abandoned observed" (`api-task-stop.sh:375`, written `:377`) is zero because nothing was observed.
  - Polling ran the full 360 s because a 403 poll counts as pending (`async-probe.sh:356-358`).
  - The JOB_ABANDONED code was captured in no recorded response.
  - The true numbers come from QuerySession: 4 in flight, 3 SUCCEEDED, 1 abandoned.
- The runner exit 0 therefore does not carry the job result (the manifest's resultRule says so).

## 9. Recovery action

- None needed from the incident side. ECS replaced the task by itself, on the same task definition
  revision. No rollback was run, and none was needed. `scripts/rollback.sh` was not used.
- No AWS write was made by this agent. The only AWS write was the human's `stop-task`.
- Client action for the lost job: a retry with the same `Idempotency-Key` returns the same FAILED job. A new key
  starts a new query and pays for it twice (Phase 10 m1 and N2). The 8 refused requests were replayed by the experiment.
- Nothing is recovered now. The runtime was destroyed at 04:45Z.

## 10. Data-integrity assessment

- No data was lost or corrupted beyond the one job. No data store was touched by the exercise
  other than the application's own writes (QuerySession job rows, EvidenceBundle audit rows) during normal operation.
- Job 75e8b9da: no audit row, and its planner and synthesis token spend was never recorded (about one
  query, about $0.0027 on average, a hypothesis). Its stored row stays RUNNING for good. The stored row is never rewritten.
  Anything that counts RUNNING rows will count it forever.
- The stopped task's permit and metrics counters for that job were never released, but they died with the process.
- Replays were idempotent: 51 returned the original job, 1 returned the FAILED job, and 8 created new jobs. No duplicate model calls
  were made for existing jobs.
- Model spend from the audit rows: $0.325380 for both attempts ($0.161773 for attempt 2, 59 bundles), against a $0.30
  estimate and a $1.50 ceiling. Audit tokens are not billed dollars. Cost Explorer is the cross-check.
- The five audit rows in the window that belong to no F request (two before, three after) are excluded.
- No data store was modified by incident handling. The Neptune graph, vectors and loaded data were not touched.

## 11. Follow-up owners and preventive controls

The human decided: no code changes before submission (decision W2-X, 2026-11-28). These are recorded
as Phase 17 known limits, with file:line, for documentation-engineer to list. Nothing below is applied.

| Owner | Follow-up | Where | Preventive control |
|---|---|---|---|
| service-engineer | Graceful shutdown: readiness flip before the listener stops, a bounded drain (stop admitting work, `awaitTermination` about 20 s, below ECS's 30 s, then `shutdownNow`), and a terminal write for an interrupted job (catch `InterruptedException` in `runJob`, restore the flag, write `JobRecord.failed` with a retryable code, release the permit, do the write on a cleared flag) | `ServiceMain.scala:148-151`, `HttpLayer.scala:400-404` and `:284`, `QueryService.scala:508-514`, `ServiceApp.scala:262-265` | A services test (JobsSpec style, ControlledLlm holding a job in the model call) calls `ApiServer.stop()` and asserts the stored job is terminal FAILED within the bound and the permit is released. It fails without the change, because the job stays RUNNING. A second case: a job that finishes inside the drain window ends SUCCEEDED. |
| experiment-engineer | Colon signing: sign `GET /v1/jobs/{id}` with a SigV4 that double-encodes `:` (as `scripts/smoke-test.sh` does), and treat a poll that returns no state as an error | `load-tests/async-probe.sh:236`, `:353`, `:356-358` | A self-test with a colon path. The runner fails or flags a run whose polls return no state. |
| experiment-engineer | The gate block reaches the console. Option 1: also write the block to the console from the runner. Option 2 (scripts/** is infra-engineer's): `2>&1 \| tee` in the wrapper | `experiments/runners/api-task-stop.sh:265-277`, with `scripts/run-experiment.sh:180-187` | A runner self-test that the HUMAN ACTION block appears on the console, not only in `runner.log`. |
| infra-engineer | An explicit ECS `stopTimeout`, only if wanted. None is set, so the 30 s default applies. Also the SIGTERM delay and the log truncation need a log-driver or infra look. | `infra/terraform/**` (no stopTimeout found by grep) | A Terraform check or an explicit value, with a documented relation to the drain bound. |
| experiment-engineer (related, outside this incident) | The queue-scaling step-6 retry: one-attempt reads, and a failed purge skips the scale-in wait | `experiments/runners/queue-scaling.sh:108-124`, `:156-190`, `:277-285` | Already listed in decision W2-X. |

Other control: documentation. `modules/services/README.md` "Known limits" (`:250`, owned by service-engineer) has no
entry for task stop, and that file is not changed in Phase 17. documentation-engineer adds the entry to the
project-level list, root `README.md` section 9 "Known limits", in Phase 17.

## 12. Spec Experiment F coverage

Against "Trigger one safe failure" and "Show retry, dead-letter, idempotency, and recovery behavior":

- Safe failure: yes. Recovery: yes (ECS replaced the task, readiness returned). Idempotency: yes (replays).
- Retry: client-side idempotent replay only.
- Dead-letter: not shown. The redrive policies exist in Terraform (`modules/messaging`, max_receive_count 5),
  but no consumer reads the queues, so no message can reach a DLQ. The worker variant (`exp-f-failure-recovery`) never ran,
  and it could not have shown it either.

## 13. Related context (not part of this incident)

At 03:26:40Z, in attempt 1's window, two queries abstained with INSUFFICIENT_EVIDENCE after a 10 s graph
timeout (stage retrieve 10001 and 10002 ms). My earlier diagnosis
(`agent-report-incident-responder-w2-smoke-after-start.md`) judged a cold Neptune cache probable but not
proved, and noted that timeouts also occur under heavier concurrent load. Neither is caused by the task stop.

## Sources

- `docs/agent-runs/phase-15/agent-report-experiment-engineer-exp-f-api-collection.md`
- `docs/agent-runs/phase-15/agent-report-service-engineer-f-api-stop-look.md`
- `docs/agent-runs/phase-15/decisions.md`, sections W2-F, W2-D, W2-X (W2-R not needed beyond context)
- `docs/agent-runs/phase-15/agent-report-incident-responder-w2-smoke-after-start.md`
- `experiments/manifests/exp-f-api-task-stop.json`
- Spec: "Incident and rollback requirements", course specification README.
