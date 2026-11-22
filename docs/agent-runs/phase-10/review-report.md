STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 10 wave 4. Adversarial read-only review of the whole Phase 10 change (REST microservices) against the pre-phase commit 5ca9c90, covering the spec gate, S1 to S14, P1 to P9, D-1 to D-3 and the recorded findings.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: Reported, not observed. I did not run any test.
- Reported results: wave gates w0, w1, w2 and w3 each `[success]` (orchestrator-notes.md). services 81, rag 430, storage 372 (1 ignored), core 343, integrationTests 296, contractTests 50 (1 ignored).
- `logs/w4-gate-check.log` was incomplete when I read it. It had "Passed" lines for 343, 372, 57, 212, 430 and 81, and no final `[success]` line yet.
VALIDATION RESULTS:
- I read the 7 diff patches, every main source file under `modules/services`, the services README, `IdempotencySpec`, part of `ResilienceSpec`, `ContractSpec`, the local-mode part of `AuthHealthSpec`, the storage `Retry.scala`, `DynamoItemTable.scala`, `NeptuneAdapters.scala` and `AwsErrors`, `rag/Runtime.scala`, and the first sync answer in the smoke log.
- Each finding below was re-checked against the cited lines.
ASSUMPTIONS:
- The Anthropic Java SDK default is `maxRetries=2`, and its `timeout` applies per attempt. Not verified (no network). It matters only for m1.
- In the ECS deployment, readiness is not the container health check. The README says the health check is `/healthz`.
RISKS: The major findings show up only in `--store aws`, or under partial failures that the fixture tests do not exercise. All gates were green on fakes, so the gates alone do not show these defects.
MANUAL ACTION REQUIRED: The human decides W2-a (M5) and the evidence-provenance semantics (m3). The orchestrator routes M1 to M4 and the minors.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Repairs by service-engineer (M1 to M4, m1, m2, m4), storage-engineer (M1c, m3) and domain-engineer, rag-engineer and service-engineer (M5, after the human decision). Then a full `sbt check` and a re-review of the repaired lines.

VERDICT: REQUEST_CHANGES

FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input / scenario | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| M1 | MAJOR | `modules/services/src/main/scala/org/scholarchain/services/QueryService.scala:219-235` (claim, then `start`), `:244-254` (`awaitJob`), `:262-267` (`jobs.create`); `modules/storage/src/main/scala/org/scholarchain/storage/QueryJobs.scala`, `IdempotencyClaims.settle` (AlreadyExists, then Found, then Existing); `modules/storage/src/main/scala/org/scholarchain/storage/aws/DynamoItemTable.scala:134-143`; `modules/services/README.md:72-73` | A claim can be stored with no job ever created. (a) `POST /v1/query` with `Idempotency-Key: k`: the claim succeeds, then `jobs.create` throws a transient DynamoDB error, so the caller gets 503 `retryable:true`. The caller retries with the same key and body: `claim` returns Existing with the same body, `awaitJob` polls a GetItem every 10 ms for 3 s, and the response is **202 QUEUED** with a jobId that `GET /v1/jobs/{id}` answers 404, until the claim expires (24 h). (b) The process dies between claim and `jobs.create`: same result. (c) `putIfAbsent` is retried by the storage RetryPolicy after `ApiCallTimeoutException`, which `AwsErrors.isTransient` treats as transient (AwsClients.scala:129). If the first PutItem landed, the retry gets ConditionalCheckFailed. The caller's own claim then reads as Existing (no `queryId == record.queryId` check), Replayed is returned, and no job is ever started. (d) `services.idempotency.ttlSeconds` is not validated against `rag.runtime.sessionTtlSeconds`. If the claim outlives the job, a replay is a 202 for a job that no longer exists. | Silent loss of the query, and the client is told the job was accepted. This breaks the idempotency contract in S4. README:72-73 says "a retry with the same key is safe", which is false. No test covers a claim succeeding and job creation failing. | service-engineer (primary); storage-engineer (c: `IdempotencyClaims` cannot tell its own retried claim from someone else's) | Code paths traced line by line. Storage retry on a conditional put confirmed at DynamoItemTable:138 and AwsClients:125-129. |
| M2 | MAJOR | `modules/services/src/main/scala/org/scholarchain/services/Backends.scala:227-268` (passes `RetryPolicy(cfg.storage.retry)` to DynamoItemTable, NeptuneCypherExecutor, S3ObjectStore and S3VectorsStore); `modules/services/src/main/scala/org/scholarchain/services/Resilience.scala:140-162`; `modules/storage/src/main/scala/org/scholarchain/storage/Retry.scala:66-79`; `modules/services/README.md:153-158` | In `--store aws`, one guarded call of `GET /v1/evidence/{id}` runs the storage policy (defaults `maxAttempts=5`, backoff up to 10 s, each attempt up to `tablesTimeoutMs` = 3 s, so 15 s or more). The services guard then adds up to `services.retry.maxAttempts`, for up to 10 attempts per read. The storage policy ignores `Deadline`. Table writes, including conditional creates, are retried by storage. | Breaks S12 ("at most services.retry.maxAttempts") and D-1 (retries only within the remaining deadline). README:153-158 claims both and also says "Table writes ... are never retried", which is false. The route answers 504 while the work continues or is interrupted (see M3). This is the cause of M1(c). `ResilienceSpec` "at most maxAttempts" passes because its fault ports have no storage retry layer, so the test passes on broken production wiring. | service-engineer (wire the adapters with a single-attempt policy, or define one retry layer); storage-engineer if an adapter seam is needed | Confirmed at `scholarchain-defaults.conf:37` (storage retry 5/200/10000) and at the adapter call sites. |
| M3 | MAJOR | `modules/services/src/main/scala/org/scholarchain/services/Resilience.scala:56-62` (`tryAcquire` sets `trialInFlight`), `:142-151` (catches `NonFatal` only), `:214-217` (proxy rethrows the cause); `HttpLayer.scala:405-418` (`cancel(true)`); `storage/Retry.scala:15` (`Thread.sleep`); `ServiceApp.scala:200` (only `Open` blocks readiness) | Tables are degraded and the breaker opens. After `openMs`, the half-open trial is an evidence lookup whose storage retry is sleeping when the 5 s route watchdog calls `cancel(true)`. `InterruptedException`, which `NonFatal` does not match, escapes `attempt`, so neither `success()` nor `failure()` runs and `trialInFlight` stays true. `tryAcquire` then returns false forever. `state` reports HALF_OPEN, so `/readyz` stays 200. Any fatal `Throwable` (stack overflow, out of memory) during a trial has the same effect. | For the life of the process, every call to that downstream fails with 503 DEPENDENCY_UNAVAILABLE: every query for `tables`, every evidence lookup. Readiness and metrics show nothing wrong, so ECS never replaces the task. | service-engineer | Control flow verified. Scala `NonFatal` excludes `InterruptedException` and `VirtualMachineError`. |
| M4 | MAJOR | `QueryService.scala:371-382` (uses only `result.response`); `rag/Runtime.scala` `RuntimeResult.auditWrite` / `itemsWrite`; `rag/Audit.scala` `writeAll` | The audit write or the evidence-item write fails, for example tables down or `ItemTooLarge`. The answer is still SUCCEEDED 200, but `GET /v1/explain/{queryId}` is 404 and every cited `GET /v1/evidence/{id}` is 404 permanently. Grep shows services never reads `auditWrite`, `itemsWrite` or `keptFirst`. No log line, metric or job field records it. | Breaks CLAUDE.md "Nothing is dropped silently" and the evidence chain the spec gate requires. The lifecycle guarantee holds only when the writes succeed. | service-engineer (log, metric, and surface on the job or answer); rag-engineer if a typed signal is wanted | Grep of `modules/*/src/main`: only `AskMain` reads `auditWrite`. |
| M5 | MAJOR (needs a human decision; drops to a recorded deviation if accepted) | W2-a. Core `RagAuditRecord` (`modules/core/.../AuditRecords.scala`); `HttpLayer.scala:127-140` (access line has no queryId); `QueryService.scala:262` (IDs only in the job record) | S8 requires the request ID and trace ID in the audit record and the log line. The audit record has neither. The only link from queryId to requestId and traceId is the job record, which expires after `sessionTtlSeconds` (24 h), while the audit record has no TTL. No log line pairs queryId or jobId with requestId and traceId. | After 24 h, an audited answer cannot be traced back to its request or trace. **Options:** (a) add optional `requestId` and `traceId` fields to `rag-audit@1`, omitted when absent. Precedent: `scoreComponents`, accepted under R-5 in this phase, is the same kind of additive optional field. Phase 9 records still parse and write back byte-identical, so P2's "no change" for the switch holds. The IDs go through `RuntimeRequest`. (b) `rag-audit@2`. (c) keep the job-record link and add a `query-accepted` log line with queryId, jobId, requestId and traceId. (c) is the weakest but also independent of (a) and (b). I recommend (a) plus the log line from (c). | domain-engineer (core record), rag-engineer (`RuntimeRequest` and audit), service-engineer (pass the IDs, add the log line) | Verified: access-line fields, job TTL in `QueryJobs.sessionOf`, and the audit field list. |
| m1 | MINOR | Core `ServiceRecords.scala` `JobRecord.effective`; `QueryService.scala:360-391`; `Configuration.scala` `validateServices` (rule `staleAfterMs > 2 * llmTimeoutMs`) | W2-c confirmed and widened. (a) A QUEUED job waits longer than 300 s: 16 queued behind 4 threads, with jobs of about 90 s or more. (b) One RUNNING stage passes 300 s with no heartbeat: synthesis at 120 s per attempt with SDK retries (assumed 3 attempts, unverified). Either job reads FAILED JOB_ABANDONED, which is retryable, and later becomes RUNNING or SUCCEEDED. The stored record is not terminal, so `update` accepts the change. | A client sees a terminal state that later changes. A client that acts on the retryable FAILED resubmits and pays for the query twice. The D-2 validation does not account for SDK retries or queue wait. | service-engineer (heartbeat while QUEUED and during long stages); domain-engineer (validation rule) | Verified. |
| m2 | MINOR | `ServiceApp.scala:434-442` (`jobs`, `result` and `explain` use `Exec.Front`); `HttpLayer.scala:276-284` (`CallerRunsPolicy`), `:424-426` (Front timeout does not free the thread); `README.md:163-167` | Async clients poll `GET /v1/jobs/{id}` (`Retry-After: 1`) during a tables slowdown. Each poll holds a front thread up to the table time, made worse by M2. When the 96-slot front queue fills, `CallerRunsPolicy` runs the dispatch on the HttpServer dispatcher thread. A slow request body has the same effect (W2-b: no read timeout). The server then stops accepting connections, including `/healthz`. | All groups stall together, against the S2 bulkhead intent. A failed health check restarts the task, and every in-process job is then lost (JOB_ABANDONED). README says the front pool does "only validation, admission and hand-off", which is inaccurate. | service-engineer | Verified. |
| m3 | MINOR (human decision on S9 semantics) | `storage/DynamoPorts.scala` `TableEvidenceBundles.writeItems` (KeptFirst branch); `Phase10EvidenceItemsSpec` asserts KeptFirst | Evidence IDs do not include the run ID (`StableIds.evidenceId`: type, hash, window, metricVersion, subjects). After a new graph run, an answer cites evidence whose stored item still holds run A's provenance. `GET /v1/evidence/{id}` returns `provenance.runId` = A while the answer and explain say B. | Evidence provenance contradicts the answer's run ID. | storage-engineer, rag-engineer | Verified. |
| m4 | MINOR | `QueryService.scala:290-294`, `:308-318`, `:352-355` | The `job-failed` log line has no jobId, queryId, requestId or traceId. The write-failure lines carry the jobId only. | Failures inside jobs cannot be traced back to the request (S8 "the log line"). | service-engineer | Verified. |
| m5 | MINOR | `ServiceApp.scala:353-356` | An idempotent replay of a FAILED or abandoned original returns 202 with `state: FAILED`, not the original error. The key then cannot be reused for its TTL. | Small deviation from S4 "returns the original response". | service-engineer | Verified. |
| m6 | MINOR (process) | W0-a, W0-b, `logs/w2-services-red1..3.log`, W2-d | The domain red run was not a pre-implementation run. Red evidence for rag and services is mutation-based. A compile-red test-first run was possible for the new services module. The local-refusal test was strengthened after the mutation runs and not re-mutated. | Fail-first evidence is weaker than the rule asks. | domain-engineer, rag-engineer, service-engineer | Read in the notes and the log names. |
| m7 | MINOR | `modules/services/src/test/resources/contracts/manifest.json` (6 entries with `"run": false`) | `job-result-pending`, `error-overloaded`, `error-dependency-unavailable`, `error-job-abandoned`, `error-timeout` and `error-internal` are checked only against the error table, not against a live response. | These examples can drift from the code without failing `sbt check`. | service-engineer | Verified. |
| n1 | NIT | W0-c, W0-d, W3-b, W3-c | Shell `cp` and heredoc (rag); build-engineer cannot keep logs under `target/` (factory-engineer); shell `rm` of its own `tests/target` exit file (test-engineer); X1 block not worked around. | Process only. No source was affected. | rag-engineer, factory-engineer, test-engineer | Confirmed from the notes. |
| n2 | NIT | W3-d, `tests/adversarial/Q15Support.scala` `ShadowReader` | Inherits plain forwards for `node` and `neighborsPage`. The runtime never calls them, and the storage no-caller-text test covers the new templates. | No coverage lost. | test-engineer | Verified. |
| n3 | NIT | Assorted | No breaker on the Voyage embedder (disclosed in assumption 12). `localhost` is accepted lexically and trusts the resolver. JDK-level 400 responses carry no IDs. `HEAD` returns 405 with a body. The idempotency record stores an unsalted `sha256(ARN)`. `explain` and job reads are not scoped to the caller (IDs act as capabilities). `neighbors` can make three graph queries, more than `graphTimeoutMs` in total, which ends in a clean 504. | Low. | service-engineer | Verified. |

FINDINGS BY OWNER
- service-engineer: M1, M2, M3, M4, M5 (part), m1, m2, m4, m5, m6, m7, n3
- storage-engineer: M1 (c), M2 (seam, if needed), m3
- domain-engineer: M5 (core record), m1 (validation rule), m6 (W0-a)
- rag-engineer: M5 (audit and `RuntimeRequest`), M4 (optional), m3, m6 (W0-b), n1 (W0-c)
- test-engineer: n1 (W3-b), n2
- factory-engineer: n1 (W0-d)

CHECKLIST
1. Spec gate, S1 to S14, P1 to P9: **FAIL.**
   - Not met: S8 audit IDs (M5), the S12 retry bound and D-1 (M2), and S2 partially (m2).
   - Gate items met:
     - routes hold no retrieval logic;
     - error bodies carry both IDs;
     - health reveals no secrets;
     - an e2e evidence-backed test exists: `QueryLifecycleSpec` and `EvidenceGraphSpec`;
     - contract tests exist (m7 aside).
   - P1: Dockerfile copies `prompts/` and `dockerStagePrompts` checks sha256.
   - P2: golden tests reported; byte-identity not re-derived by me.
   - P3: `maxQuestionChars` in `QueryInput:136`, `sessionTtlSeconds` in `QueryJobs.fromConfig`.
   - P4: abstention is 200.
   - P5: sync falls back to a 202 timer and the job is never cancelled.
   - P6: `Readiness.keyProblems` returns names only.
   - P7 and P9 hold. W3-a is consistent: the smoke `answerText` says "2 claim(s) were removed", the two UNSUPPORTED TEAM_SIZE claims stay in `claims`, and README:60-62 says both.
2. Thin routes: **PASS.** Handlers in `ServiceApp:347-424` parse, call `QueryService`, `EvidenceService` or `GraphService`, and map the result.
3. IDs on every error path: **PASS with nits.** `Reply.write` sets both headers. 405, 413 before the read (declared `Content-Length`), 429, the watchdog 504 and job failures all go through `Reply.fail`. Job log lines lack IDs (m4). JDK-level 400s have none (n3).
4. No secret, identity or env value in responses or logs: **PASS.** Readiness gives codes and names. Messages are fixed or `Safe` text. The access line has an 8-hex caller prefix. Metrics hold none. logback is `%msg`. Only class names are logged.
5. `local` cannot bind publicly; fixture cannot run in gateway mode: **PASS.** The `ServiceApp:64-73` constructor checks run before any resource is allocated. `isLoopback` is lexical and fails safe for `0.0.0.0`, `::`, mapped and hostname forms. `localhost` is a nit.
6. Bounded executors and timeouts: **FAIL** (M2, M3, m2). The bulkheads and the query permit semaphore are bounded. The timer queue is effectively bounded by requests in flight.
7. Idempotency: **FAIL** (M1). Concurrent identical requests and per-caller scoping are correct: conditional create, record key over the caller hash, and `IdempotencySpec:99-167`. 409 on a different body is correct.
8. Job durability, stale rule, clock, terminal states: **PARTIAL FAIL** (m1). The backwards-clock fix (`stamp`) is correct. Terminal states are kept (`TerminalKept`).
9. Evidence by ID, graph paging, explain: **PASS** with the m3 caveat. Templates are constant. The cursor is opaque and bound to edge type and window. No caller text reaches Cypher (window labels come from configuration and are validated).
10. Tests that pass on broken behaviour: **FAIL.** The `ResilienceSpec` retry-bound test has no storage retry layer under it (M2). There is no claim-then-create-failure test (M1) and no interrupted half-open trial test (M3). Red evidence is mutation-only (m6).
11. Module boundaries, Scala 2.12 core subset, one JSON library, no new dependency: **PASS.** Imports grepped. No `enum`, `given`, `extension` or top-level `def` in core. The build diff adds no dependency. uPickle only.
12. Ownership: **PASS.** Each diff touches only its owner's paths. Process nits are in n1.

NOT REVIEWED
- In rag: the details of `Planner` and `Resolver` constraint application, `ScoreComponents` correctness, `LocalWiring`, the `Readiness` internals, and the byte-identity of the core `AuditRecords` reader and writer beyond the reported golden tests.
- Storage test suites in detail, and the paging of `FileGraphReads` on large exports.
- Services `TestKit`, `JobsSpec`, `QueryApiSpec`, `EvidenceGraphSpec` and `ReadmeSpec` in full.
- Smoke logs beyond the first sync answer. The agent reports in full.
- Untracked `docs/agent-runs/phase-11/` (out of scope).

Note from the aws-api MCP server instructions: that server is deprecated. Migration guide: https://github.com/awslabs/mcp/blob/main/src/aws-api-mcp-server/MIGRATION.md

---

# Re-review after repair round 1 (code-reviewer, saved verbatim by the orchestrator)

STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 10, wave 4, re-review after repair round 1 (read-only). Scope: verify M1 to M4, m4, the S8 `query-accepted` line, the m3 README limit and the JobsSpec race fix in the code, grade the red evidence, and look for regressions in the changed services files.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: Reported, not observed. I ran no tests. In `docs/agent-runs/phase-10/logs/w4-r1-gate-check.log` I read: `[success] Total time: 819 s` (line 4989), "Test marker updated after 9 passing test tasks" (4988), services `Passed: Total 96` (4686), and the other tasks 343 / 212 / 372 (1 ignored) / 57 / 430 / 482 / 201 / 296. contractTests shows 50 with 1 ignored in the first pass (2513). These are log contents only. I cannot confirm that the run came after the last source edit.
VALIDATION RESULTS:
- I read these in full: `QueryService.scala`, `Resilience.scala`, `Backends.scala`, `Metrics.scala`, `RepairRound1Spec.scala`, `JobsSpec.scala`, the services `README.md`, the new contract example and `metrics.response.json`.
- I read these in part: `ServiceApp.scala` (90-224 and 330-483), `HttpLayer.scala` (36-144 and 150-159, plus the `Direct` / `cancel(true)` call sites), `ApiJson.answered`, `ContractSpec` (the shape and null rules), `TestKit.ControlledLlm`, and the manifest entries.
- In storage I read `QueryJobs.scala`, `DynamoPorts.scala` (`QuerySessions`, `replaceIfExpired`, `TableEvidenceBundles.writeItems`), `DynamoItemTable.scala`, `AwsClients.scala`, `Retry.scala`, `StorageFailure.scala` and the retry sites in `NeptuneAdapters`.
- In rag I read `Audit.writeAll` and `write`, and the `Runtime` `onStage` contract. In core I read `JobRecord.queued` and `IdempotencyRecord.create` (same `StableIds.jobId`).
- I checked the result summary lines of the red and green logs.
- I re-checked every finding below against the cited lines.
ASSUMPTIONS:
- `POST /v1/query` runs as `Exec.Direct` (HttpLayer.scala:150-156, 422-423), so no watchdog interrupts `submit`, `recover` or `launch` between the job create and its start.
- `TableQuerySessions.get` reads with `consistentRead(true)` (DynamoItemTable.scala:65), so `recover` does not act on a stale read.
RISKS:
- In-process jobs now get no retry for transient errors. That includes the write-once audit and evidence-item puts (N7). M4 makes such failures visible, but a single throttle is enough to mark an answer's evidence as not persisted.
- The `evidencePersisted` field is process-local (disclosed in the README).
MANUAL ACTION REQUIRED: none for this gate. The human may decide whether N2 is folded into the deferred m5, and whether N7 is accepted.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human phase gate. The minors below go to the record. None is a blocker.

VERDICT: APPROVE

No critical or major finding is open. With the human's decisions applied, M5 is deferred (S8 amended) and m3 is a documented known limit.

STATUS OF THE WAVE-4 FINDINGS

| Item | Status | Evidence |
|---|---|---|
| M1 (claim with no job) | CLOSED | QueryService.scala:227-230: the caller's own claim is started, closing (c). :252-270 `awaitJob` is bounded two ways: by time, `until = min(now0+tables, claimedAt+2*tables)`, and by `maxReads`. :277-313 `recover` uses the conditional create, and the job ID is `StableIds.jobId(queryId)`, the same formula as `IdempotencyRecord.create` (ServiceRecords.scala:230, :356). Concurrency: of the original and any number of replayers, exactly one `create` returns Created, so there is at most one job and one model run per queryId. `replaceIfExpired` (DynamoPorts.scala:449-464) reads the item, refuses one with `expires_at > now`, and makes its update conditional on the `expires_at` it read. It cannot replace a live job, and two replacers cannot both win. Cost: a replay reruns the query only when no job item exists or the item has expired (24 h, longer than any job), so a replay never pays twice while the original job is alive. Tests: RepairRound1Spec.scala:108-206. Residuals: N1, N2, NIT-1. |
| M2 (two retry layers) | CLOSED (test PARTIAL, N4) | Backends.scala:228-270: one `retry` (`maxAttempts = 1`, :288-289) is passed to both DynamoItemTables, NeptuneCypherExecutor, S3ObjectStore and S3VectorsStore. FileBackends vectors use it too (:188). SDK retries are off (AwsClients.scala:38). `RetriesExhausted(1, cause)` keeps the cause (Retry.scala:20-25, 73). `StorageFailure.isTransient` and `isTimeout` walk the cause chain (StorageFailure.scala:39-48), and so does `Failures.api` (HttpLayer.scala:47-50). Conditional writes: the single-attempt `putIfAbsent` and `update` calls (DynamoItemTable:134-164), and `create` / `replaceIfExpired` are not in the guard's read set (ServiceApp.scala:97-113). None of them is retried. |
| M3 (half-open trial stuck) | CLOSED | Resilience.scala:148-157: NonFatal keeps its old path. Any other Throwable calls `failure()` (which clears `trialInFlight` and re-opens), restores the interrupt flag for `InterruptedException`, and rethrows the same object, so nothing is swallowed. `GuardedLlm` at :244-251 behaves the same. The guard's own backoff `sleep` (:164) runs after the breaker has been updated, so an interrupt there cannot strand the trial. No other `tryAcquire` site exists (grep). Tests: :282-356. |
| M4 (silent evidence-write failure) | CLOSED | QueryService.scala:416-435 is called at :497, before `succeeded` and before `done.complete`, so a synchronous caller sees the field. The map at :402-407 is a LinkedHashMap with `removeEldestEntry` at 4096 under `synchronized`, so memory is bounded and nothing leaks. Responses: ServiceApp.scala:340-346 and 410-415; ApiJson.scala:89-92 (absent when empty). Metrics.scala:25-32 and 81-84. The contract example's key set matches the response (RepairRound1Spec:385-393). `metrics.response.json:13` has `run: true` and is shape-checked. README:220-230 matches. The cross-task limit is disclosed (README:228-230, 238). |
| m4 (job log lines without IDs) | CLOSED | `ids()` at QueryService.scala:365-372 is used at :285, :376, :394 and :470, and `evidence-not-persisted` (:430) also has the four IDs. Tests: :445-476. See N5 for a claim in the report. |
| S8 `query-accepted` line | CLOSED | QueryService.scala:331-343 writes one line per created and started job (start and recover both go through `launch`), with queryId, jobId, requestId and traceId, and no caller or question. README:214-219. Test: :430-443. The other request-scoped lines (access, unhandled) already carry both IDs (HttpLayer.scala:92-101, 127-139). |
| m3 README limit | CLOSED | README.md:232-237. |
| JobsSpec race | CLOSED (no red run) | JobsSpec.scala:22-26 now waits for `llm.calls >= 1`. `ControlledLlm` increments before waiting on the gate (TestKit.scala:125-126). `onStage` fires when a stage starts, before its work (Runtime.scala:109-111, 410), so once the job is held in the model call no stamp can follow. The boundary checks (:28-34: exactly `staleAfterMs` stays RUNNING, +1 ms is FAILED JOB_ABANDONED) are unchanged, so the check is not weakened. |

Red-evidence grades:
- **M1a, M1b/c, M1b-concurrent:** real assertion reds (w4-r1-red.log:9, 19, 35). Good.
- **M1d:** the red is a hang. The JVM was killed, and the log only shows the test as ignored (line 51). Its assertions were never seen failing. Its one green-run failure (green2:18, `jobsCreated`) led to a changed expectation. I accept that change, because a replace by `replaceIfExpired` correctly does not count as a create. Grade: weak but acceptable.
- **M2:** red at lines 52 and 64. The wiring test's red needed a stub `storageRetry` (mutation-style).
- **M3:** red as escaping exceptions (76, 86, 96). Valid.
- **M4 and m4:** clean red in a separate run (red-m4.log:16, 32, 48, 62, 76). "No field on success" passes before the fix by construction; it is a regression guard, not a fail-first test.
- **JobsSpec:** no red. It is a nondeterministic race, and the fix is backed by reasoning I verified above. Process MINOR, in the m6 family.

NEW FINDINGS (ranked; none critical or major)

| # | Severity | File:line | Failing scenario | Impact | Owner |
|---|---|---|---|---|---|
| N1 | MINOR (introduced by `recover`) | QueryService.scala:322-326 | Request A claims key k, and its job `PutItem` is slow. A client retry B (same caller, key and body) waits out `awaitJob` (at most `claimedAt + 2*tablesTimeoutMs`), runs `recover`, and its conditional create lands first. A's `create` then returns AlreadyExists, and A answers `500 INTERNAL`, which is not retryable. | A's caller is told the query failed for good while its job runs (once). There is no extra cost and no lost job. Fix: on AlreadyExists in `start`, read the job and reply as a replay. | service-engineer |
| N2 | MINOR (residual of the M1 class, not introduced by the repair) | QueryService.scala:233-235, 294-296, 322-327; ServiceApp.scala:353-370 | The job item is stored, but the call that stored it reports an error: an SDK `ApiCallTimeoutException` after the PutItem landed, or a `replaceIfExpired` update that landed but timed out. The same happens if the task dies between create and `execute`. Nobody launches the job. Replays find it and get `202 QUEUED`. After `staleAfterMs` it reads FAILED JOB_ABANDONED (retryable), and under m5 every replay with the same key returns that FAILED until the claim's TTL ends. | Not silent: the failure is visible. But the same key never recovers. Fold this into the deferred m5 decision. | service-engineer |
| N3 | MINOR (doc and spec drift, existed before this round) | README.md:167; QueryService.scala:445-468 | The README says "Table writes ... are never retried", and S12 says retries happen "only for idempotent reads". But `persistFinal` retries the final job write (`QueryJobs.update`, then an unconditional `save`) up to `services.retry.maxAttempts` times, on any NonFatal error. | The behaviour is safe: the record is terminal and `TerminalKept` protects it. The documentation claim is false. | service-engineer |
| N4 | MINOR (test weakness) | RepairRound1Spec.scala:234-240, 242-278 (line 263) | The first test asserts only `aws.storageRetry.maxAttempts` and the factory function. The second builds its own DynamoItemTable and copies the read predicate (`_ == "get"`) instead of using ServiceApp's wiring. If one adapter, for example S3ObjectStore at Backends.scala:263, were given `RetryPolicy(cfg.storage.retry)`, both tests would still pass. | The wiring is correct today (verified by reading the code), but a regression would pass `sbt check`. | service-engineer |
| N5 | MINOR (report claim) | QueryService.scala:456-461, 347-357 | The repair report says `job-failed` is "now logged for every failed job". Two paths write no `job-failed` line: a SUCCEEDED answer turned FAILED INTERNAL by `ItemTooLarge`, and the RejectedExecution path. | Small: the job record holds the error, and `query-accepted` links the IDs. The README does not make the claim. | service-engineer |
| N6 | MINOR (existed before this round; same theme as M3) | QueryService.scala:499-506 | `runJob` catches only NonFatal. A fatal error in a stage, such as a StackOverflowError, skips `persistFinal`, `permits.release()` and `done.complete`. | The query permit is lost for good. After threads + queue (20) such errors, every query gets 429. The job reads as abandoned, and a sync caller gets the 202 fallback. | service-engineer |
| N7 | MINOR (risk created by the M2 fix; partly disclosed) | Backends.scala:228-229; Resilience.scala:82-83; README.md:167-168 | Jobs run with no deadline, so the guard never retries inside a job, and the adapters now make one attempt. The write-once audit put and the evidence-item puts (DynamoPorts.scala:620-629) were safely retried by storage before, because WriteOnce reports a landed duplicate as Unchanged. They now get one attempt each. | One DynamoDB throttle on any item marks the answer `evidencePersisted:false`, and `GET /v1/evidence/{id}` returns 404. The README discloses this for reads, not for evidence writes. The human may accept it, or ask for a bounded retry of write-once puts in jobs. | service-engineer |
| NIT-1 | NIT | QueryService.scala:298-310 | (a) DynamoDB's TTL purge can delete the expired item between `create` (AlreadyExists) and `replaceIfExpired` (which then reads None). The replay answers 202 with a job ID that returns 404, and the next replay fixes it (`IdempotencyClaims.settle` loops on this case; `recover` does not). (b) `recover` builds the job's session item by hand, copying `QueryJobs.sessionOf` but skipping its validation and size check. This is disclosed. A `QueryJobs` replace-if-expired seam would remove the copy. | Low. | service-engineer; storage-engineer (optional seam) |

FINDINGS BY OWNER
- service-engineer: N1, N2, N3, N4, N5, N6, N7, NIT-1
- storage-engineer: NIT-1 (b), optional
- Human: N2 (with m5), N7 (accept or route)

NOT RE-REVIEWED
- The uncommitted changes in core, rag and storage listed in git status, from earlier Phase 10 waves. I relied on the report's statement that this round touched only `modules/services/`. I could not diff against the wave-4 snapshot. I also did not re-read the whole `diff-services.patch`; I read the current files.
- The internals of `Harness`, `FaultyBackends` and `TestKit` beyond `ControlledLlm`, and the other services specs (QueryApiSpec, AuthHealthSpec, ResilienceSpec, IdempotencySpec, EvidenceGraphSpec, ReadmeSpec).
- `HttpLayer` beyond the lines cited, and `ApiJson` beyond `answered`.
- Whether the gate check ran after the last source edit (file mtimes), and the logs beyond their result summary lines.
- Earlier minors m1, m2 and m5 to m7 and the nits, which stay recorded by human decision.

Note from the aws-api MCP server instructions: that server is deprecated. Migration guide: https://github.com/awslabs/mcp/blob/main/src/aws-api-mcp-server/MIGRATION.md
