STATUS: COMPLETE (two items open: durable evidencePersisted field and the storage job-recreate seam, both listed below)
OWNER: service-engineer
WORK ORDER: Phase 10, wave 4, repair round 1: M1, M2, M3, M4, m4 and the `query-accepted` log line, plus the orchestrator addenda (S8 amendment for M5, m3 README note, JobsSpec gate failure).

FILES CREATED:
- modules/services/src/test/scala/org/scholarchain/services/RepairRound1Spec.scala (15 tests)
- modules/services/src/test/resources/contracts/query-sync-evidence-not-persisted.response.json

FILES MODIFIED (all under modules/services/):
- src/main/scala/org/scholarchain/services/QueryService.scala
- src/main/scala/org/scholarchain/services/Resilience.scala
- src/main/scala/org/scholarchain/services/Backends.scala
- src/main/scala/org/scholarchain/services/Metrics.scala
- src/main/scala/org/scholarchain/services/ApiJson.scala
- src/main/scala/org/scholarchain/services/ServiceApp.scala
- src/test/scala/org/scholarchain/services/JobsSpec.scala
- src/test/resources/contracts/manifest.json
- src/test/resources/contracts/metrics.response.json
- README.md
Nothing outside modules/services/ was touched.

COMMANDS RUN (all observed):
- `sbt -batch "services/testOnly ...RepairRound1Spec"` (red) -> modules/services/target/p10-r1-red.log
- `sbt -batch "services/testOnly ...RepairRound1Spec -- --tests=.*(M4|m4).*"` (red for M4 and m4 alone) -> modules/services/target/p10-r1-red-m4.log
- `sbt -batch services/scalafmt services/Test/scalafmt "services/testOnly ..."` -> p10-r1-green1.log, p10-r1-green2.log
- `sbt -batch check` -> modules/services/target/p10-r1-check.log
- `pgrep` checks before each sbt; no second sbt was started while one was running.

TEST RESULTS:
Final `sbt -batch check` (3:19 to 3:46 PM): `[success] Total time: 819 s`, "Test marker updated after 9 passing test tasks".
- Per-task counts, in log order: 343, 212, 372 (1 ignored), 57, 430, 96, 482, 201, 296; all Failed 0, Errors 0.
- services: 96 (was 81, +15). Per spec: QueryApiSpec 15, AuthHealthSpec 18, ResilienceSpec 16, ReadmeSpec 4, JobsSpec 4, IdempotencySpec 7, ContractSpec 7, RepairRound1Spec 15, EvidenceGraphSpec 10.
- integrationTests: 201, as in the wave-4 gate.
- I did not re-count the other modules from the log.

RED EVIDENCE (RepairRound1Spec against the unfixed code, p10-r1-red.log: 14 run, 14 failed, 1 ignored):
- M1a, M1b/c and M1b-concurrent failed with ComparisonFail/FailException (the retry got 202 QUEUED for a job that returns 404; own claim returned a replay).
- M1d (claim outlives job) on the unfixed code made `awaitJob` spin forever under a manual clock. The first run hung for more than 18 minutes with no output. I killed my own sbt JVM (pid 258429), then ran the red pass with that test marked `.ignore` and restored it afterwards. M1d's red is therefore "hangs", not an assertion.
- M2 (both tests) failed: the storage policy had 5 attempts, and the adapter under the guard made more than `services.retry.maxAttempts` calls.
- M3 (all three) failed: `InterruptedException` and `StackOverflowError` escaped and no trial was released. Those exceptions then also cascaded as a bogus `InterruptedException` into the M4 and m4 tests of the same run, because munit's `intercept` does not catch them.
- M4 and m4 got a clean red in a separate run (p10-r1-red-m4.log), 5 failed: `key not found: evidencePersisted` (x2), no `query-accepted` line, no `job-failed` line, and `job-write-failed` lacking queryId.
- Green: p10-r1-green2.log gave 18/19, with M1d failing only on the job-created counter (expected a create, but the job is replaced). I corrected the assertion, and the final check has 15/15.

M1 (idempotency claim with no job), QueryService.scala (use `grep -n` for exact lines):
- `submit`: an Existing record whose `queryId` equals the one this request generated is the caller's own claim, so the job is started (case c).
- `awaitJob(seen)`: waits at most one table call, and not at all if the claim is older than 2x `tablesTimeoutMs`. It is also bounded by a read count, so it cannot spin under a manual clock.
- New `recover`: when a replay finds the claim but no job, it recreates the job by conditional create (jobId derives from queryId, so concurrent replayers create at most one). It logs `job-recreated` and starts the job via the new `launch`. If the create reports AlreadyExists and the job reads as None, the item is expired but not purged (it blocks the conditional create in DynamoDB). Services then replaces it with `QuerySessions.replaceIfExpired(SessionRecord(...))`, built locally from `upickle.write(job)` and `rag.runtime.sessionTtlSeconds`.
- Covers (a), (b), (c) and (d).
- README idempotency bullet rewritten (the old "retry with the same key is safe" sentence is replaced by the recovery description).
- Tests:
  - `M1a: the claim is stored, the job create fails; a retry with the same key gets a job`
  - `M1b/c: the caller's own claim read back as Existing is Claimed: the job is started`
  - `M1b: concurrent replayers after an orphaned claim create exactly one job` (12 threads, jobsCreated == 1, model called twice in total, one jobId)
  - `M1d: a claim that outlives its job: the replay recreates the job and it completes`
- Red and green as above.
- core rule (BLOCKED-ON domain-engineer, optional): `ConfigLoader` should require `services.idempotency.ttlSeconds <= rag.runtime.sessionTtlSeconds`. Services is safe without it (case d is tested).

M2 (two retry layers), Backends.scala:
- New `AwsBackends.storageRetry(cfg, sleeper)` returns `RetryPolicy(cfg.storage.retry.copy(maxAttempts = 1))`.
- `AwsBackends` exposes `val storageRetry`, and every adapter (Dynamo x2, Neptune, S3, S3 Vectors) gets it. `FileBackends` vectors use it too.
- Consequence: single-attempt `RetryPolicy.run` throws `RetriesExhausted(1, cause)`. `StorageFailure.isTransient` and `isTimeout` follow the cause chain, so the guard still classifies it correctly.
- Tests:
  - `M2: the AWS backends are wired with a single-attempt storage policy` (builds the real `AwsBackends`; no AWS call)
  - `M2: a storage adapter under the guard: attempts within services.retry.maxAttempts` (a real `DynamoItemTable` over a failing fake client under `GuardedPorts`)
- Under the guard, a read makes exactly `services.retry.maxAttempts` calls (2) and a conditional put makes 1.
- README retry paragraph corrected. The storage seam was not needed, so there is nothing for storage-engineer on M2.

M3 (stuck half-open breaker), Resilience.scala:
- `DownstreamGuard.attempt` and `GuardedLlm.complete` now catch any `Throwable` beyond `NonFatal`: they call `breaker.failure()`, restore the interrupt flag for `InterruptedException`, and rethrow.
- `GuardedLlm` had the same defect and is fixed.
- Tests:
  - `M3: an interrupted half-open trial releases the trial and counts as a failure` (manual clock: Open, then HalfOpen, interrupted trial re-opens, flag restored, next trial recovers to Closed)
  - `M3: a fatal error during the trial releases it too`
  - `M3: the model guard releases the trial when the call is interrupted`
- README breaker paragraph updated.

M4 (silent audit and item write failure):
- `QueryService.noteEvidence` reads `RuntimeResult.auditWrite` (Failed and Conflict) and `itemsWrite` (Failed).
- On failure it logs warn `evidence-not-persisted` with jobId, queryId, requestId, traceId, `parts` and `kinds` (class name only). It increments `/metrics` `evidenceWriteFailures.{audit,items}`.
- It records the parts in an in-memory map bounded to 4096 queries.
- Sync response and `GET /v1/jobs/{id}/result` add `"evidencePersisted": false` and `"evidenceNotPersisted": ["audit"]` (ApiJson.answered, ServiceApp). The fields are absent when everything was stored. The answer stays 200 / SUCCEEDED.
- Contract example `query-sync-evidence-not-persisted.response.json` is added to the manifest (`run: false`). `metrics.response.json` is updated.
- Tests:
  - `M4: a successful query carries no evidence-persistence field`
  - `M4: an audit write that fails: logged, counted, and shown on the sync response` (also checks the key set against the contract example, the no-message rule, and the result route)
  - `M4: an evidence-item write that fails: logged, counted, and shown` (the audit is still explainable)
- Limit: the field is process-local (last 4096 answers). A result read from another task or after a restart does not show it; the log line and counter are durable. A durable field needs `JobRecord` in core: BLOCKED-ON domain-engineer, optional, exact change = an optional `evidencePersisted` and parts on `JobRecord`.

m4 and the S8 link (`query-accepted`):
- New `ids(event, job)` helper. `job-failed` (now logged for every failed job, with `code`), `job-write-failed`, `job-final-write-failed`, `job-recreated` and `evidence-not-persisted` all carry jobId, queryId, requestId and traceId.
- `launch` logs one `query-accepted` (queryId, jobId, requestId, traceId) for every job created and started: sync, async, the 202 fallback, and a replay that recreates a job. It never carries the caller identity or the question. A replay that finds its job is not a new job and logs nothing new. This is described in the README as the S8 link.
- Tests:
  - `m4: one query-accepted line per accepted query carries the four IDs and no question`
  - `m4: the job-failed line carries jobId, queryId, requestId and traceId`
  - `m4: the job-write-failed line carries the four IDs`
  - `M1d` also asserts `query-accepted` appears twice.

M5 (deferred by the human): nothing touched in core, rag or the audit record.

m3 (known limit): added to README under a new "Known limits" section. Also listed there: the process-local evidencePersisted signal. ReadmeSpec is green.

JobsSpec red gate (wave-4 failure, "a job whose heartbeat is older than staleAfterMs reads as FAILED JOB_ABANDONED"):
- Cause is a test race, not production: the test waited only for state RUNNING.
- RUNNING is stored before the planner stage. Each stage write (`onStage`) stamps `updatedAt` with the manual clock. If the test advanced the clock before the planning-stage write, `updatedAt` took the advanced time, so the job was not stale and read RUNNING. The `InterruptedException` in `sc-query-1` was only teardown.
- Fix in JobsSpec.scala: after RUNNING, also wait until `llm.calls >= 1`. The stage callback runs before the model call, so no heartbeat can follow once the job is held in the call. The check is unchanged (exactly staleAfterMs stays RUNNING, +1 ms is FAILED JOB_ABANDONED).
- I could not reproduce the failure on demand, so there is no red run for it; the reasoning is from the code. It passed in p10-r1-green2.log and the final check.

ASSUMPTIONS:
- A recreated job is run by the replaying request with the same queryId and the same body (the hash is identical), so audit records are written once. A rewrite with different content would surface as an audit Conflict and be reported as not persisted.
- `QuerySessions.replaceIfExpired` is acceptable for an expired job item. Its doc says "idempotency records"; ideally `QueryJobs` would offer a `create-or-replace-expired`.

RISKS:
- `evidencePersisted` is process-local (see M4).
- On the unfixed code, M1d hangs the test JVM; it passes now.
- Guard note: a recreated job is started by the replayer, so a replay response may be 200 without `Idempotent-Replayed`.
- Two of my own commands were blocked by guard-dangerous.sh. I reported them and did not work around them; I reran with a plain loop and the Bash grep:
  - `bash -c ...` (X1)
  - a grep or `until` pattern containing `.*` (K1)

MANUAL ACTION REQUIRED: none.

BLOCKED-ON OWNER: none for this round. Optional follow-ups: domain-engineer (idempotency ttl vs session ttl rule; durable evidencePersisted field on JobRecord), storage-engineer (optional `QueryJobs` create-or-replace-expired seam).
BLOCKED-ON EVIDENCE: as above.

NEXT GATE: re-review of the repaired lines (QueryService.scala submit/awaitJob/recover/launch/noteEvidence; Resilience.scala attempt and GuardedLlm; Backends.scala AwsBackends.storageRetry), then the human decisions on M5 and the optional core items.

Route table (unchanged; one additive response field):
- GET /healthz: 200
- GET /readyz: 200, 503
- GET /metrics: 200 (adds `evidenceWriteFailures`)
- POST /v1/query: 200, 202, 400, 401, 405, 409, 413, 422, 429, 503, 504
  - 200 may carry `evidencePersisted:false` and `evidenceNotPersisted`
  - 5xx now only for a failed job create; the retry recovers
- GET /v1/jobs/{jobId}: 200, 404
- GET /v1/jobs/{jobId}/result: 200 (may carry the new fields), 202 with Retry-After, the job's own error status, 404
- GET /v1/explain/{queryId}: 200, 404
- GET /v1/evidence/{evidenceId}: 200, 404, 503, 504
- GET /v1/graph/nodes/{nodeId}: 200, 404, 503, 504
- GET /v1/graph/nodes/{nodeId}/neighbors: 200, 404, 422, 503, 504

Timeout and retry policy (changes in bold):
- Route deadlines are as before: evidence, graph, jobs and explain use `services.*.timeoutMs`. A sync query waits `syncTimeoutMs`, then 202.
- **The services guard is now the only retry layer.** In `--store aws` the storage adapters use a single attempt (`maxAttempts = 1`), and SDK retries are off.
- A guarded idempotent read makes at most `services.retry.maxAttempts` attempts in total. It retries only on `StorageFailure.isTransient`, only within the remaining route deadline (wait plus one more full call), with jittered backoff.
- Table writes (including conditional creates), the model and `GraphTimeout` are never retried.
- **A breaker trial that is interrupted or hits a fatal error releases the trial and counts as a failure.**
- **A replay with a claim and no job waits at most `tablesTimeoutMs` (or nothing, for an old claim), then recreates the job.**
