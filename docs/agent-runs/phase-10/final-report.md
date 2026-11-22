# Phase 10 final report: RESTful microservices

Orchestrator report for the human gate. Pre-phase snapshot: `5ca9c90` (Phase 9 accepted).
HEAD is still `5ca9c90c74cb9a611f3acf62345e2d66967a0922`. Nothing was committed or pushed.

## Outcome

- **Waves 0 to 4 ran.** Every wave gate passed on a full `sbt check` that updated the test marker.
  The wave-4 gate passed on fix attempt 1 after one red check.
- **Review:** the first review was REQUEST_CHANGES with five majors. One repair round followed, and
  the re-review was **APPROVE**. No major finding is open.
  - M5 is **deferred by human decision**, with S8 amended.
  - m3 is a documented known limit (human decision).
- **The optional human run on the r4 stores was not run** (as instructed). Its exact commands are
  in [human-run-commands.md](human-run-commands.md) and summarized below.
- **Final check:** `logs/w4-r1-gate-check.log` ended `[success] Total time: 819 s`, "Test marker
  updated after 9 passing test tasks", with 0 `[error]` lines. The orchestrator confirmed that no
  checked file (`modules/**`, `tests/**`, `build.sbt`, `project/**`, `prompts/**`, excluding
  `target/`) is newer than that log. No sbt or ServiceMain process is left running.

### Final test counts (all 0 failed, 0 errors)

| Task | After wave 0 (build-engineer's check) | Phase 10 final |
|---|---|---|
| core | 343 | 343 |
| entityResolutionKeys | 57 | 57 |
| entityResolution | 212 | 212 |
| storage | 306 (1 ignored) | 372 (1 ignored) |
| rag | 422 | 430 |
| services | 0 | **96** |
| integrationTests | 291 | **296** |
| the 482 and 201 tasks (not attributed by project) | 482, 201 | 482, 201 |
| contractTests run | 50 (1 ignored) | 50 (1 ignored) |

Correction recorded in the notes: earlier reports and notes labelled the "50 passed, 1 ignored"
line as integrationTests. Comparing the wave-2 and wave-3 gate logs shows that line is the
`contractTests` run, and integrationTests is the task that went from 291 to 296.

Replay figures are unchanged from Phase 9: planner 94.2 % (49/52), resolution 94.2 % (49/52),
VERIFIED 90.1 % (219/243), refused 0. The orchestrator read them from the wave-1 gate log.
`recording-v1.jsonl` (sha256 `94a30fde…3a39`), `benchmark-v1.jsonl`, `world.json` and all
prompt and schema files are unchanged. `prompts/**` has no diff.

## What was built, by wave

| Wave | Agent | Result | Report |
|---|---|---|---|
| 0 | domain-engineer | `services.*` config with `SCHOLARCHAIN_SERVICES_*` overrides, `AuthMode`, `QueryConstraints.parse`, `JobRecord`/`JobState`, `IdempotencyRecord`, `StableIds.newQueryId`/`jobId`/`idempotencyRecordKey`, `Hashing.callerHash`/`canonicalJsonHash`, `RagAuditRecord` moved to core (P2). | [w0](agent-report-domain-engineer-w0.md) |
| 0 | rag-engineer | `RuntimeRequest` (queryId, constraints, chosen researcher IDs, P4), core audit record with byte-identical Phase 9 JSON, optional `scoreComponents`, `Readiness` reason codes, `LocalWiring`, LLM timeouts. | [w0](agent-report-rag-engineer-w0.md) |
| 0 | build-engineer | `prompts/` in the image, root-owned and read-only, sha256-checked by `dockerStagePrompts` (P1); `ServiceMain` main class; unforked `services/run`. | [w0](agent-report-build-engineer-w0.md) |
| 1 | storage-engineer | `EvidenceBundles.evidenceItem` by ID alone (S9), `GraphReader.node` and `neighborsPage` with constant openCypher templates (S10), `QueryJobs`, `IdempotencyClaims`, `StorageFailure`, AWS call timeouts. | [w1](agent-report-storage-engineer-w1.md) |
| 1b | rag-engineer | The audit stage writes the bundle's evidence items (R-4), `AuditWriter.writeAll`, `RuntimeResult.itemsWrite`. | [w1b](agent-report-rag-engineer-w1b.md) |
| 2 | service-engineer | All of `modules/services`: JDK HttpServer, three bulkheaded route groups, typed error model, request and trace IDs, idempotency, gateway/local auth, breakers, retries, readiness, metrics, `ServiceMain` (`fixture`, `file`, `aws`), 35 contract examples, README. | [w2](agent-report-service-engineer-w2.md) |
| 3 | test-engineer | `QueryLifecycleSpec` (sync, async and idempotent replay end to end over real HTTP on 127.0.0.1), `Q15ForwardingSpec`, Q15Support forwards `node`/`neighborsPage`. | [w3](agent-report-test-engineer-w3.md) |
| 3 | service-engineer | Local smoke run, fixture mode, curl to 127.0.0.1 only. | [w3](agent-report-service-engineer-w3.md) |
| 4 | code-reviewer | REQUEST_CHANGES (M1 to M5), then APPROVE after repair. | [review-report.md](review-report.md) |
| 4 r1 | service-engineer | Repairs M1 to M4, m4, the `query-accepted` S8 link, the m3 README limit, and the JobsSpec race. | [w4-r1](agent-report-service-engineer-w4-r1.md) |

### Route table (final)

| Method | Path | Group | Status codes |
|---|---|---|---|
| GET | /healthz | always on | 200 |
| GET | /readyz | always on | 200, 503 (reason codes) |
| GET | /metrics | always on | 200 |
| POST | /v1/query | query | 200, 202, 400, 401, 404 (group off), 405, 409, 413, 422, 429, 503 |
| GET | /v1/jobs/{jobId} | query | 200, 401, 404, 503 |
| GET | /v1/jobs/{jobId}/result | query | 200, 202 (not finished), 401, 404, the job's own error status |
| GET | /v1/explain/{queryId} | query | 200, 401, 404, 500 |
| GET | /v1/evidence/{evidenceId} | evidence | 200, 401, 404, 429, 500, 503, 504 |
| GET | /v1/graph/nodes/{nodeId} | graph | 200, 401, 404, 429, 500, 503, 504 |
| GET | /v1/graph/nodes/{nodeId}/neighbors | graph | 200, 401, 404, 422, 429, 500, 503, 504 |

- Error codes: INVALID_JSON 400, INVALID_REQUEST 400, UNAUTHENTICATED 401, NOT_FOUND 404,
  METHOD_NOT_ALLOWED 405, IDEMPOTENCY_KEY_REUSED 409, PAYLOAD_TOO_LARGE 413,
  UNSUPPORTED_CONSTRAINT 422, OVERLOADED 429, INTERNAL 500, DEPENDENCY_UNAVAILABLE 503,
  JOB_ABANDONED 503, TIMEOUT 504.
- INVALID_REQUEST and METHOD_NOT_ALLOWED are additions to the S7 example list (service-engineer
  assumption 1).
- Every error body is `{"error":{"code","message","requestId","traceId","retryable"}}`.
- An abstention is a 200 answer (P4).
- After repair, a sync answer or job result whose audit or evidence-item write failed carries
  `"evidencePersisted": false` and `"evidenceNotPersisted": [...]`.

### Timeouts, retries and auth (final)

- **The services guard is the only retry layer.** In `--store aws` the storage adapters use a
  single attempt, and SDK retries are off. A guarded idempotent read makes at most
  `services.retry.maxAttempts` attempts in total, retries only transient failures, and retries
  only within the remaining route deadline (D-1). Table writes, the model and `GraphTimeout` are
  not retried (but see N3).
- **Sync queries:** a sync query waits `syncTimeoutMs`, then returns 202 with the job, which keeps
  running (P5).
- **Breakers:** graph, vectors, tables and llm. Since the repair, any Throwable in a trial
  releases it.
- **Auth:** `gateway` requires `x-scholarchain-caller`, set and overwritten by API Gateway, and
  stored only as a hash. `local` refuses a non-loopback bind, and the fixture store or a
  substitute model is refused outside `local`.

## Evidence

- **Diffs against `5ca9c90`:**
  - [diff-core.patch](diff-core.patch) (17 files)
  - [diff-storage.patch](diff-storage.patch) (20)
  - [diff-rag.patch](diff-rag.patch) (29)
  - [diff-services.patch](diff-services.patch) (58, all new; regenerated after repair round 1)
  - [diff-tests.patch](diff-tests.patch) (4)
  - [diff-build.patch](diff-build.patch) (`build.sbt`)
  - [diff-project.patch](diff-project.patch) (`project/docker/Dockerfile`)
  - `prompts/**` has no change, so there is no prompts patch. New files are included as
    `git diff --no-index /dev/null FILE`.
- **[logs/phase-10-validation.log](logs/phase-10-validation.log):** the final `sbt check`
  summary, every wave gate, the wave-3 test counts, `git status --short`, and the full smoke-run
  curl output and server log.
- **Wave gate logs:**
  - `logs/w1-gate-check.log`, `w2-gate-check.log`, `w3-gate-check.log`
  - `w4-gate-check.log` (red; see below)
  - `w4-r1-gate-check.log` (final)
- **Red and fail-first logs:** `logs/w0-*-red*.log`, `w1-storage-red1.log`, `w1b-rag-red.log`,
  `w2-services-red1..3.log`, `w3-tests-red1..2.log`, `w4-r1-red.log`, `w4-r1-red-m4.log`,
  `w4-r1-green2.log`.
- **Smoke run** (wave 3, fixture mode, 127.0.0.1:18080), in `logs/w3-smoke-curl.log` and
  `logs/w3-smoke-server.log`:
  - `/healthz` 200 and `/readyz` 200.
  - Sync query 200: VERIFIED, 9 claims, 7 VERIFIED, 2 removed claims kept in `claims` (P9).
  - Evidence 200, explain 200.
  - Replay 200 with `Idempotent-replayed: true`.
  - Unknown evidence 404 and invalid JSON 400, each with both IDs.
  - `/metrics` 200.
  - The server log has 0 WARN and 0 ERROR lines.
- **Orchestrator notes:** [orchestrator-notes.md](orchestrator-notes.md). They hold the reconcile
  items R-1 to R-12, decisions D-1 to D-3, every wave log, guard events and findings.

## Human decisions taken during the phase (recorded as given)

- **HD-M5 (S8 amended).** M5 is not repaired in this phase. It is recorded as "deferred by human
  decision", not as an open major.
  - Amendment to S8: the request and trace IDs are required in every response, error body and log
    line. The audit record is linked to them through the query ID by the `query-accepted` log
    line.
  - Optional `requestId` and `traceId` fields in the audit record are carried to Phase 13
    (domain-engineer, then rag-engineer, tier 2).
  - The repair round added the `query-accepted` line: one per created and started job, with
    queryId, jobId, requestId and traceId, and never the caller or the question. The re-review
    marks it CLOSED.
- **HD-m3 (known limit, no code change).** With one served graph run (V-H1), the evidence
  provenance matches the answer's run. Fixing it would change evidence IDs and break the Phase 9
  recording replay. It is in `modules/services/README.md`, "Known limits".
- **HD-minors.** The other minors stay recorded for the gate. None was repaired in this round.
- **Process change and its cancellation** (earlier in the phase): per-agent module tests were
  announced, then cancelled. Each writing agent ran the full `sbt check`, as the SubagentStop hook
  requires. Both are recorded in the notes.

## Decisions requested from the human at this gate

1. **Accept or reject Phase 10.**
2. **Domain A1 (wave 0):** `QueryConstraints`, `JobRecord` and `IdempotencyRecord` carry no
   `Provenance`. They hold query, job, request and trace IDs instead, because they are request
   and service state and a job has no run ID when it is created. Confirm, or ask for an optional
   provenance (domain-engineer).
3. **N2 (re-review):** a job item that is stored, but whose create reports an error (or whose
   task dies before launch), reads JOB_ABANDONED, and the same key returns that FAILED until the
   claim's TTL ends. The reviewer suggests folding it into the m5 decision.
4. **N7 (re-review):** since the M2 fix, the write-once audit and evidence-item puts inside a job
   get one attempt each. One DynamoDB throttle marks the answer `evidencePersisted:false`, and its
   evidence returns 404. Accept this, or route a bounded retry of write-once puts inside jobs
   (service-engineer).
5. **Optional follow-ups from the repair round** (not routed):
   - domain-engineer: a config rule `services.idempotency.ttlSeconds <=
     rag.runtime.sessionTtlSeconds`, and a durable `evidencePersisted` field on `JobRecord` (the
     current field is process-local).
   - storage-engineer: a `QueryJobs` create-or-replace-expired seam, to replace the use of
     `QuerySessions.replaceIfExpired` and the hand-built session item (NIT-1).

## Open findings (none major)

Detail is in [review-report.md](review-report.md).

- **From the first review, recorded by human decision:**
  - m1: a QUEUED job, or a RUNNING stage longer than `staleAfterMs` (300 s), reads FAILED
    JOB_ABANDONED and later changes.
  - m2: front-pool `CallerRunsPolicy` and slow clients can stall the dispatcher thread; no
    slow-client read timeout (W2-b).
  - m5: an idempotent replay of a FAILED original returns 202 with `state: FAILED`.
  - m6: red evidence is mutation-based for rag and services, and domain was not test-first.
  - m7: 6 contract examples are checked only against the error table.
  - n1 to n3.
- **From the re-review (new minors):**
  - N1: a slow original create racing a recovering replayer gives the original caller a
    non-retryable 500 while its job runs.
  - N2 and N7: above.
  - N3: `persistFinal` retries the final job write, while the README says table writes are never
    retried.
  - N4: the M2 wiring tests would not catch one adapter regressing to the storage policy.
  - N5: two failure paths write no `job-failed` line.
  - N6: `runJob` catches only NonFatal, so a fatal error leaks a query permit.
  - NIT-1.
- **Earlier recorded findings:**
  - W0-a: the domain red run was not test-first.
  - W0-b: rag red evidence is mutation-based.
  - W0-c: rag used shell `cp` and heredocs.
  - W0-d: build-engineer cannot keep logs under `target/` (fence).
  - Storage R1: job update is read-check-write.
  - Storage R2: openCypher is proven only against stubs (Phase 14 live check).
  - Storage R5: a write refuses an evidence-shaped query ID.
  - Storage A1: throwing default bodies on ports.
  - W3-b: test-engineer removed its own `target/` exit file with a shell `rm`.
  - W3-c and W3-d.

## Phase 13 items (infra-engineer and others; no Terraform was changed)

1. **API Gateway parameter mapping.** Overwrite `x-scholarchain-caller` with the authenticated
   caller identity, for example `request_parameters = { "overwrite:header.x-scholarchain-caller" =
   "$context.identity.userArn" }` on the `api` integration. service-engineer could not verify the
   context variable or the `overwrite:` syntax, so infra-engineer verifies them. With an assumed
   role, `userArn` includes the session name, so idempotency is scoped to the session.
2. **ECS task:**
   - command `["--store","aws"]`, plus `--groups` to split;
   - `SCHOLARCHAIN_SERVICES_AUTH_MODE=gateway` and the existing `SCHOLARCHAIN_*` settings;
   - port 8080;
   - health check `/healthz`, readiness `/readyz`;
   - JSON-lines stdout to CloudWatch.
3. **Runtime-role IAM:**
   - QuerySession: `dynamodb:GetItem`, `PutItem` and `UpdateItem` (conditional on `expires_at`);
   - EvidenceBundle: `GetItem` and `PutItem`;
   - Neptune read, S3 read of text objects, S3 Vectors query and read, and model access;
   - outbound internet for Voyage.
4. **Optional audit fields (HD-M5):** optional `requestId` and `traceId` in `rag-audit@1`
   (domain-engineer, then rag-engineer, tier 2).
5. **Phase 14 live Neptune check** of the new node and neighbour-page openCypher templates
   (storage R2).
6. **Unchanged:** the groups stay in one `api` service, and there is no SQS query queue. Both are
   Phase 13 options described in the services README.

## Optional human run (wave 3) — not run; exact commands

The full text, with expected results, is in [human-run-commands.md](human-run-commands.md).

- **Stores (read-only):** `modules/storage/target/w3-fake-r1` and `modules/rag/target/w3-store`.
- **Output:** the service writes only to the new `--audit` directory
  `modules/services/target/p10-human-audit`.
- **Model:** `SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID` is deliberately not set, so the default
  `claude-haiku-5-5` applies. The smoke placeholder `smoke-model` would make every model call
  fail.
- **Cost:** at most about $0.05, plus two Voyage query embeddings.

Terminal 1 (plain shell, repository root, fresh `sbt`; paste keys only at the hidden prompt):

```bash
cd /home/majorandres/scholarchain
export XDG_RUNTIME_DIR=/tmp/sbt-run-$(id -u)
mkdir -p "$XDG_RUNTIME_DIR"
chmod 700 "$XDG_RUNTIME_DIR"
read -rs ANTHROPIC_API_KEY && export ANTHROPIC_API_KEY
read -rs VOYAGE_API_KEY && export VOYAGE_API_KEY
env SCHOLARCHAIN_AWS_REGION=smoke-region-1 SCHOLARCHAIN_BUCKET_RAW=smoke-raw \
    SCHOLARCHAIN_BUCKET_CURATED=smoke-curated SCHOLARCHAIN_BUCKET_GRAPH=smoke-graph \
    SCHOLARCHAIN_BUCKET_RAG=smoke-rag SCHOLARCHAIN_BUCKET_ARTIFACTS=smoke-artifacts \
    SCHOLARCHAIN_BUCKET_LOGS=smoke-logs SCHOLARCHAIN_BUCKET_REPORTS=smoke-reports \
    SCHOLARCHAIN_VECTOR_BUCKET=smoke-vectors SCHOLARCHAIN_TABLE_PREFIX=smoke \
    SCHOLARCHAIN_NEPTUNE_ENDPOINT=neptune.smoke.invalid \
    SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN=arn:aws:iam::000000000000:role/smoke \
    SCHOLARCHAIN_ANTHROPIC_SECRET_ID=smoke/anthropic SCHOLARCHAIN_VOYAGE_SECRET_ID=smoke/voyage \
    SCHOLARCHAIN_SERVICES_AUTH_MODE=local \
    SCHOLARCHAIN_SERVICES_HTTP_BIND_ADDRESS=127.0.0.1 \
    SCHOLARCHAIN_SERVICES_HTTP_PORT=18080 \
  sbt -J-Xmx9g "services/run --store file --fake modules/storage/target/w3-fake-r1 --vectors modules/rag/target/w3-store --audit modules/services/target/p10-human-audit" \
  2>&1 | tee modules/services/target/p10-human-server.log
```

Wait for the `ready` line. Ctrl-C stops the server, and then run
`unset ANTHROPIC_API_KEY VOYAGE_API_KEY`.

Terminal 2:

```bash
cd /home/majorandres/scholarchain
curl -si http://127.0.0.1:18080/healthz
curl -si http://127.0.0.1:18080/readyz | tee modules/services/target/p10-human-readyz.txt
curl -si -X POST http://127.0.0.1:18080/v1/query \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: p10-human-q1' \
  -d '{"question":"Who are Radu Timofte'"'"'s strongest coauthors?","mode":"sync"}' \
  | tee modules/services/target/p10-human-q1.txt
curl -si -X POST http://127.0.0.1:18080/v1/query \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: p10-human-q2' \
  -d '{"question":"What is the shortest coauthorship path between Radu Timofte and Dacheng Tao?","mode":"sync"}' \
  | tee modules/services/target/p10-human-q2.txt
# If a POST returned 202: GET /v1/jobs/JOB_ID, then /v1/jobs/JOB_ID/result (':' as %3A).
# Per answer: GET /v1/explain/QUERY_ID and GET /v1/evidence/EVIDENCE_ID (':' as %3A).
```

## Incidents and process notes

- **Guard blocks**, each reported and not worked around:
  - X1: a heredoc append (orchestrator) and `bash -c` wait loops (test-engineer,
    service-engineer).
  - M1: a read naming the marker (orchestrator).
  - W4: `$VAR` write targets, several agents; each reran with literal paths.
  - W1: build-engineer's `target/` log.
  - K1: a `.*` pattern (service-engineer).
- **`/exit` mid-run (wave 1b):** the session ended during rag-engineer's check. rag-engineer was
  resumed and reran green. The cut-off log was overwritten.
- **Wave-4 red check:** the orchestrator's own check failed 1 of 81 services tests (a JobsSpec
  timing race) in its second test pass, while service-engineer had started repair edits. No
  recompile appears in the log, so it ran on the pre-repair code. The owner fixed the test race
  on fix attempt 1.
- **Hung test JVM:** during the repair round, the M1d red run hung for more than 18 minutes on
  the unfixed code. service-engineer killed its own sbt JVM and reran with that test ignored.
- **Stop-hook messages:** the orchestrator answered every one BLOCKED-ON the running agent. It
  never ran a second sbt and never touched `.claude/.last-test-run`.
- **Untouched:** no AWS, Anthropic or Voyage call by any agent; curl only to 127.0.0.1; no key
  read; no change under `modules/entity-resolution/**` or Terraform; no new dependency.
- **Unrelated:** the GitHub MCP server failed to connect ("Authorization header is badly
  formatted"). Phase 10 did not use it.

STATUS: stopped at the human gate.
