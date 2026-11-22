# Phase 10 — orchestrator notes

Session start: 2026-11-22 08:38 (-06:00). Pre-phase snapshot: HEAD `5ca9c90c74cb9a611f3acf62345e2d66967a0922`
(phase-09 accepted commit `f71f9d8` plus the commit-hash record). Working tree clean except the
untracked `docs/agent-runs/phase-10/`. Diffs are taken against this HEAD.

Standing rules: `phase-08/overnight-prompt.md` "Standing gate rules" and "Never" list. The human
asked for waves 0 to 4 without a stop for the optional wave-3 human run; its commands go into
`final-report.md`.

## Reconcile (before wave 0)

Read: `phase-09/human-gate.md`, `phase-09/decisions.md` H1 to H16, `rag/Runtime.scala`,
`rag/Audit.scala`, `rag/Assets.scala`, `rag/AskMain.scala`, `storage/Graph.scala`,
`storage/DynamoPorts.scala`, core `Configuration.scala`, `StableIds.scala`, `Enums.scala`,
`scholarchain-defaults.conf`, `build.sbt`, `project/docker/Dockerfile`.

Phase 9 facts that matter here:
- H14 replaced H12: `answerStatus` is the weakest status over the claims kept in the answer;
  removed claims stay in `claims`. That is P9 as written. No conflict.
- H16 confirmations and dispositions (R1 to R4 to Phase 13, known limits) do not touch Phase 10.
- The kept r4 stores (`modules/spark/target/w3-r4`, `modules/storage/target/w3-fake-r1`,
  `modules/rag/target/w3-store`, `modules/rag/target/ask-audit`) stay until this gate. No agent
  deletes or writes them (the optional human run only reads the graph and vectors; its audit
  goes to a new directory, see the wave-3 commands).

Differences between `prompt.md` and the accepted code. None changes a decision S1 to S14; each
is routed as below.

| # | Prompt says | Code has | Disposition |
|---|---|---|---|
| R-1 | `Runtime.answer` is the entry point | `Runtime.answer(question: String): RuntimeResult` (also `answerWithPlans`, `gather`). The query ID is made inside `run` as `Hashing.hashedId("sc-query", question, startMillis)`. | S4 makes the query ID in the service, before the job starts, so the idempotency record and job can name it. rag-engineer (wave 0) adds an overload that takes a caller-supplied query ID. The existing `answer(question)` keeps its behaviour. |
| R-2 | P4: researcher-ID input "if missing" | Missing. | rag-engineer adds it in wave 0 (P4), with the Wei Wang test. |
| R-3 | S5 constraints `window`, `topK`, `operations` | `Runtime` has no input for them. | Routes must not hold retrieval logic, so the constraints go into the runtime. A `QueryConstraints` record crosses services -> rag, so domain-engineer defines it in core (CLAUDE.md: every cross-module record is in core). rag-engineer applies it after planning (plan validation), never in a prompt, so prompt sha256 and `recording-v1.jsonl` stay valid. With no constraints the runtime behaves exactly as Phase 9. |
| R-4 | S9: "a pointer item written with the bundle" | The audit stage writes the **audit record** JSON into `EvidenceBundles` under (`queryId`, `bundleId`); the core `EvidenceBundle` with its items, text and provenance is never stored. | storage-engineer (wave 1) adds the evidence-item write and `evidenceItem(evidenceId)` in the existing EvidenceBundle table (no Terraform change). rag-engineer (wave 1b, new small step) makes the audit stage also write the bundle's items through it. Added step, not a changed decision. |
| R-5 | S11 "score components" | The audit record has no score components. | Additive optional field in the core audit record (domain-engineer, wave 0), filled by rag from the metric facts a ranking used (rag-engineer, wave 0). Phase 9 records parse with the field absent. |
| R-6 | P2: "a Phase 9 audit file from `modules/rag/target/ask-audit/`" | The audit records are items inside `ask-audit/tables/` (FileItemTable). | rag-engineer extracts one record's JSON into test resources. Read only on `ask-audit`. |
| R-7 | S3/S4: job and idempotency records through `QuerySessions` | `QuerySessions` has `create` (conditional), `save`, `get`; the audit summary already uses `sessionId = queryId`. | storage-engineer namespaces job and idempotency keys so they never collide with the audit summary. Conditional `create` is the basis for idempotency under concurrent identical requests. |
| R-8 | S10 `GraphReader.node`, `neighborsPage` | Absent; `neighbors(researcherId, window, limit)` exists. | wave 1 as planned. |
| R-9 | P1 | `PromptAssets.find(start)` walks up from the working directory for `prompts/runtime`. The Dockerfile has `WORKDIR /app`, copies only `app.jar`. | build-engineer copies `prompts/` to `/app/prompts` in the context and the Dockerfile (`project/docker/Dockerfile`, build-engineer's). |
| R-10 | S12 per-downstream timeouts, retry backoff, metrics log interval | Not in the prompt's config table. | domain-engineer adds them under `services.*` with validated sums. `services.graph.timeoutMs` (15000) must exceed `rag.limits.graphTimeoutMs` (10000), P5. |
| R-11 | Error-code enum "if it belongs in core" | — | It is a services-only contract (tests/ can depend on services), so it stays in `modules/services`. |
| R-12 | Fixture fakes for service tests | `BenchmarkWorld` (rag main) loads `world.json`; `ReplayLlm` (rag main) replays `recording-v1.jsonl`; both files are in `modules/rag/src/test/resources/benchmark/`. | service-engineer and test-engineer read them by path (read only), or copy them into their own test resources with a sha256 check. `recording-v1.jsonl` is never changed (P7). |

## Orchestrator decisions

- **D-1 (retries inside the deadline).** S12 asks that a route's timeout exceed the sum of what it
  calls, and that idempotent reads retry up to `services.retry.maxAttempts` (2). With
  `services.graph.timeoutMs` 15000 and `rag.limits.graphTimeoutMs` 10000, two full graph attempts
  (20000) cannot fit. A `GraphTimeout` is never retried (P5), and a retry starts only when the
  route's remaining deadline can hold the downstream timeout. The validated rule is therefore:
  each route-group timeout exceeds the single longest downstream call the route makes.
  Prompt defaults are unchanged.
- **D-2 (downstream timeouts).** The graph downstream timeout is `rag.limits.graphTimeoutMs`
  (reused, not duplicated). New keys: `services.downstream.vectorsTimeoutMs` 5000,
  `tablesTimeoutMs` 3000, `llmTimeoutMs` 120000; `services.retry.baseDelayMs` 100,
  `maxDelayMs` 1000; `services.metrics.logIntervalMs` 60000. `jobs.staleAfterMs` (300000) must
  exceed `2 * llmTimeoutMs`. A running job refreshes `updatedAt` at each stage, so staleness
  measures a missing heartbeat, not job length.
- **D-3 (job ID).** `jobId = sc-job` derived 1:1 from the query ID, so a replayed idempotent
  request and the explain route agree on both IDs.

## Guard events
- 08:5x orchestrator: a `cat >> notes <<'EOF'` append was blocked (X1, heredoc body read as
  commands). Documented false block; done with the Edit tool instead.

- 09:4x orchestrator: a read-only command that named the test marker path (`ls`, `find -newer`)
  was blocked (M1, protected generated file). Not worked around; the gate is judged from the sbt
  log's `[success]` and "Test marker updated" lines only.

## Wave 0
- 08:5x domain-engineer launched (config, IDs, QueryConstraints, job and idempotency records,
  core audit record with optional scoreComponents).
- 09:34 domain-engineer gate: `sbt check` `[success]` 848 s, "Test marker updated after 9 passing
  test tasks" (`logs/w0-domain-check.log`). Core 343 tests (105 new). Report saved verbatim.
  - **Finding W0-a (process, minor):** the red log is not a pre-implementation run; the
    implementation was written before the tests (the agent says so). For the reviewer.
  - **A1 accepted by the orchestrator, for human confirmation at the gate:** `QueryConstraints`,
    `JobRecord` and `IdempotencyRecord` carry no `Provenance`. They are request and service
    state, not transformation outputs; the `AnswerResponse` inside a job keeps its provenance.
  - Domain R2 (config hash now covers `services.*`) noted; no stored manifest is affected in
    this phase.
- 09:4x rag-engineer launched (core audit switch, `RuntimeRequest`-style entry with query ID,
  constraints and stage listener, scoreComponents, LLM timeout parameter, readiness helpers).
- 10:36 rag-engineer gate: `sbt check` `[success]` 823 s, "Test marker updated after 9 passing
  test tasks" (`logs/w0-rag-check.log`). rag 422 tests (+65). Replay ran: planner 94.2 %,
  resolution 94.2 %, VERIFIED 90.1 % (219/243), refused 0, as in Phase 9. Recording, benchmark,
  world and all prompt/schema sha256 unchanged. Report saved verbatim.
  - **Finding W0-b (process, minor):** tests and implementation written in one pass; red
    evidence is a mutation run (32 of 61 fail with seven behaviours disabled) and a golden
    pre-switch run. For the reviewer.
  - **Finding W0-c (process, minor):** one `cp` of a log under `modules/rag/target` and one
    scratchpad heredoc (self-reported shell writes, not source). Five idle `until … sleep`
    wait loops of rag-engineer remain (kill was denied); no sbt JVM is running. Later agents
    are told to identify sbt by the java process, not by text.
  - Rag's own choices recorded for the reviewer and human: researcher-ID semantics (unknown or
    unmatched chosen ID gives RESEARCHER_NOT_FOUND), `window` constraint removes
    TEMPORAL_COMPARISON, `topK` caps every plan's limit, DIRECT_COAUTHORS score-component edge
    case, Bedrock adds no key check.
- 10:4x build-engineer launched (P1: `prompts/` in the image at `/app/prompts`, sha256 check,
  services main class).
- 11:07 build-engineer gate: `sbt check` `[success]` 825 s, "Test marker updated after 9 passing
  test tasks". The full log was not saved: the guard blocked build-engineer's redirect into
  `target/` (W1 path fence; build-engineer owns no `target/` path) and it was not worked around.
  The grep-filtered output from the harness task file is archived as
  `logs/w0-build-check-filtered.log` (ends `[success]`, exit 0). Docker was available: image
  `scholarchain/services:local` built locally (not pushed); `/app/prompts` root-owned read-only,
  8 files, sha256 equal to the repository's.
  - **Finding W0-d (minor, fence):** build-engineer cannot keep sbt logs under `target/`.
    Possible factory-engineer amendment later; not needed for this phase.
- **Wave 0 gate: PASSED** (the 11:07 `sbt check` ran after all wave-0 changes).

## Process change from the human (2026-11-22, during wave 1)
Effective immediately, replacing the per-agent full gate:
- After each agent, only that agent's module tests run (e.g. `sbt storage/test`,
  `sbt services/test`), and that log is saved.
- The full `sbt check` runs once per wave, after the wave's last agent, saved as
  `logs/wN-gate-check.log`. The wave gate passes only on that full check.
- Everything else in the standing rules (`phase-08/overnight-prompt.md`) is unchanged: a red
  gate goes to the owner, two failed fixes on the same gate stop the run, one sbt at a time.

How the orchestrator applies it:
- Agents run `<module>/scalafmtCheckAll`, `<module>/Test/compile` and `<module>/test`
  (test-engineer: `integrationTests/test`), and save the log under their own `target/`.
- The module run does not update the test marker (only `markTestRun`, inside `check`, writes
  it). So an agent's SubagentStop hook refuses the first stop and names `sbt check`. Agents are
  told to quote that message in their report and stop again (the hook allows the second stop,
  `stop_hook_active`), not to run the full check. The main-thread Stop hook will likewise
  refuse between agents until the wave gate runs; the orchestrator records that and does not
  start a second sbt.
- The orchestrator runs the wave gate itself (`sbt -batch check`, output redirected to
  `docs/agent-runs/phase-10/logs/wN-gate-check.log`), only after the wave's last agent has
  stopped and no sbt JVM is running.
- Wave 0 already passed under the old rule (three full checks, the last at 11:07 after all
  wave-0 changes). It is not rerun.
- Wave 1 now has two agents: storage-engineer, then rag-engineer's R-4 step (audit stage writes
  the evidence items). The wave-1 gate runs after rag-engineer.
- storage-engineer was messaged with the change mid-run; if a full check of its own was already
  running it was allowed to finish.

**CANCELLED by the human a few minutes later (2026-11-22, during wave 1).** Reason given: the
SubagentStop hook (`.claude/hooks/verify-tests-ran.sh`) requires a full `sbt check` after every
agent that writes source. The original rule is back in force:
- every writing agent runs the full `sbt check` itself before it finishes, and saves the log;
- nobody touches the test marker or works around the hook (the "quote the hook message and stop
  again" instruction above is withdrawn and was never applied: no agent stopped under it);
- the wave gate is the last writing agent's full check, as in wave 0.
storage-engineer was messaged the cancellation mid-run, with the instruction to run the full
check before finishing even if it had already run only module tests.

## Wave 1
- 11:1x storage-engineer launched (evidence items by ID, `node` and `neighborsPage`, job and
  idempotency records, transient classification and call timeouts).
- 11:55 storage-engineer: full `sbt check` `[success]` 872 s, "Test marker updated after 9
  passing test tasks" (`logs/w1-storage-check.log`). Storage 372 tests (+62); red run 61 of 371
  failing before the implementation (`logs/w1-storage-red1.log`) — a real fail-first run. Read-only
  r4 smoke of `node`/`neighborsPage` on `w3-fake-r1` (`logs/w1-storage-r4-smoke.log`). Report
  saved verbatim.
  - For the reviewer: storage R1 (job update is read-check-write, single writer), R2 (new
    openCypher texts proven only on stubs; Phase 14 live check), R5 (`write` now refuses an
    evidence-ID-shaped query ID), A1 (new port methods have throwing default bodies so wrappers
    outside storage compile; `tests/adversarial/Q15Support.scala` forwarding goes to
    test-engineer in wave 3).
  - Phase 13 item: services runtime role needs `dynamodb:GetItem` on EvidenceBundle and
    QuerySession and `PutItem`/`UpdateItem` on QuerySession.
- 12:0x orchestrator: a `cp` loop with a `$f` write target was blocked (W4); redone with literal
  paths.
- 12:0x rag-engineer wave 1b launched (audit stage writes the bundle's evidence items; forward
  the new port methods in rag test wrappers). Its full `sbt check` is the wave-1 gate.
- 12:1x the human resumed the **wave-0** rag-engineer from its transcript view (harness
  notification). It now runs alongside the wave-1b rag-engineer on the same paths. The
  orchestrator does not relaunch or message it (the human is driving it). At the check, no sbt
  JVM was running. Watch item: two rag-engineer instances must not run sbt at the same time or
  edit the same files; any overlap is recorded here and in the review.
- ~12:16 the human ran `/exit`; the Claude Code session ended while the wave-1b rag-engineer's
  full `sbt check` was running. `modules/rag/target/p10-w1b-rag-check.log` ends mid-run (a
  Spark stack trace, no `[success]`). After restart no sbt JVM was running. The human said
  "resume everything you were doing". The orchestrator resumed the wave-1b rag-engineer with
  SendMessage to verify its files and rerun the full check. The wave-0 instance was not resumed.
- 12:44 rag-engineer wave 1b: full `sbt check` `[success]` 819 s, "Test marker updated after 9
  passing test tasks" (`logs/w1-gate-check.log`). rag 430 (+8, AuditItemsSpec; red run 6 of 8
  failing, `logs/w1b-rag-red.log`). Replay figures read from the log by the orchestrator:
  planner 94.2 % (49/52), resolution 94.2 % (49/52), VERIFIED 90.1 % (219/243), refused 0 —
  unchanged. Schema sha256 checked by the orchestrator: equal to build-engineer's list.
  The interrupted check log was overwritten (agent may not copy files by shell). No edits by
  the wave-0 instance were seen in wave-1b's files.
  - Carried to test-engineer (wave 3): `tests/adversarial/Q15Support.scala` `Forwarding` must
    forward `node`, `neighborsPage`, `writeItems`, `evidenceItemRecord`, `evidenceItem`.
- **Wave 1 gate: PASSED** (12:44 full check after all wave-1 changes).

## Wave 2
- 12:4x service-engineer launched (the whole `modules/services/**`: server, route groups,
  errors, IDs, idempotency, auth, breakers, metrics, `ServiceMain` modes, contracts, README,
  every spec test).
- 13:50 service-engineer wave 2: full `sbt check` `[success]` 849 s, exit 0, "Test marker
  updated after 9 passing test tasks", 0 `[error]` lines — verified by the orchestrator in the
  log (`logs/w2-gate-check.log`). services 81 tests; other tasks unchanged (core 343, ERK 57,
  ER 212, storage 372/1 ignored, rag 430, 482, 291, 201, integrationTests 50/1 ignored).
  Report saved verbatim (`agent-report-service-engineer-w2.md`). Red evidence is mutation-based
  (`logs/w2-services-red1..3.log`: 25/80, 10/80, 1/4 failing); same class as W0-b.
  No `modules/services/src` file is newer than the wave-2 smoke outputs (13:22), so that smoke
  ran against the final code. The 13:46 Stop-hook messages were answered BLOCKED-ON this run.
- Findings recorded for the reviewer and the human gate:
  - **W2-a (S8 vs P2, human decision):** the audit record `rag-audit@1` has no request or trace
    ID. S8 says both go "into the audit record"; P2 says the switch to core must not change the
    stored JSON. The job record (1:1 with the query ID, which keys the audit) carries both IDs.
    Not routed as a repair: adding fields changes `rag-audit@1` JSON, which conflicts with P2.
    The human decides (optional fields in `rag-audit@1`, a `rag-audit@2`, or the job-record link).
  - W2-b: JDK `HttpServer` has no slow-client read timeout (`sun.net.httpserver.maxReqTime` not set).
  - W2-c: a QUEUED job waiting longer than `jobs.staleAfterMs` reads as `JOB_ABANDONED`.
  - W2-d: the local-refusal test was strengthened after the mutation runs and not re-mutated.
  - W2-e: open assumptions 1 to 12 (e.g. new codes `INVALID_REQUEST`, `METHOD_NOT_ALLOWED`;
    job result while running is 202) — for the reviewer against S1 to S14.
  - W2-f: the first smoke run hit a backwards wall clock (job `updatedAt` before `createdAt`);
    fixed with monotonic job times, covered by JobsSpec.
  - Phase 13 items from service-engineer: API Gateway `overwrite:header.x-scholarchain-caller`
    mapping (unverified syntax), ECS command and env, runtime-role IAM on QuerySession and
    EvidenceBundle, Phase 14 live check of the new openCypher templates.
- **Wave 2 gate: PASSED** (13:50 full check after all wave-2 changes).

## Wave 3
- Order (one sbt at a time): service-engineer smoke run first (no sbt, no source change: the
  runtime classpath from `p10-w2-services-cp.log`), then test-engineer (`tests/**` lifecycle
  tests sync and async, Q15Support forwarding, full `sbt check` = wave-3 gate).
- ~14:0x both launched. Changed from strict series to overlap: the smoke run uses no sbt and
  no source change (`java -cp` with the wave-2 classpath on 127.0.0.1:18080), and test-engineer
  was told to use ephemeral ports and not to touch the smoke process. Still one sbt at a time.
- service-engineer smoke run done (report `agent-report-service-engineer-w3.md`). Verified by
  the orchestrator from the saved files: healthz 200, readyz 200, sync query 200, evidence 200,
  explain 200, replay 200 with `Idempotent-replayed: true`, unknown evidence 404, invalid JSON
  400, metrics 200; server log 0 WARN/ERROR; no ServiceMain process left. Archived as
  `logs/w3-smoke-curl.log` and `logs/w3-smoke-server.log`. No source change, no sbt.
  - Observation W3-a for the reviewer: answerStatus VERIFIED with 9 claims, 7 VERIFIED,
    2 UNSUPPORTED (TEAM_SIZE). Under P9 that is correct only if the 2 UNSUPPORTED claims are
    removed claims kept in `claims`; the reviewer checks the API description says so.
- 14:25 test-engineer wave 3: full `sbt check` `[success]` 837 s, "Test marker updated after 9
  passing test tasks", 0 `[error]` lines — verified by the orchestrator (`logs/w3-gate-check.log`).
  New: QueryLifecycleSpec 3 (sync, async, idempotent replay), Q15ForwardingSpec 2; Q15Support
  forwards `node` and `neighborsPage` (no forwarding EvidenceBundles wrapper exists there).
  Red: `logs/w3-tests-red1.log` (forwarding, 2 of 5 failing before the change),
  `logs/w3-tests-red2.log` (lifecycle, mutation-based, 3 of 5). Lifecycle: 9 claims, 7 VERIFIED,
  5 evidence IDs resolved in each of sync and async (b09, Alice Archer). Report saved verbatim.
  - **Count attribution corrected by the orchestrator** (comparing `w2-gate-check.log` and
    `w3-gate-check.log`): the task that went 291 → 296 (+5 = the new suites) is
    `integrationTests`; the "50 passed, 1 ignored" line is the `contractTests` run, not
    integrationTests as earlier notes and reports labelled it. Earlier "integrationTests 50"
    entries in these notes mean the contractTests run.
  - Finding W3-b (minor, process): test-engineer removed its own stale
    `tests/target/p10-w3-check.exit` with a shell `rm` (self-reported; rule "files change only
    through Write or Edit"). A target/ output, not a source file; nothing else removed.
  - Finding W3-c: a guard X1 block on a `bash -c` wait loop; not worked around.
  - Finding W3-d: Q15Support's `ShadowReader` does not record `node`/`neighborsPage` on its shadow
    Cypher reader (inherits plain forwards).
- **Wave 3 gate: PASSED** (14:25 full check after all wave-3 changes). Smoke run verified.
  Optional human run: commands in `human-run-commands.md` (not run).

## Wave 4
- No source change since the 14:25 wave-3 gate. The orchestrator runs the wave-4 `sbt check`
  (one sbt; nothing else running) to `logs/w4-gate-check.log`, in parallel with the read-only
  code-reviewer (no writes, no sbt).
- 14:3x diffs written against 5ca9c90 (HEAD = 5ca9c90c74cb…): `diff-core.patch` (17 files),
  `diff-storage.patch` (20), `diff-rag.patch` (29), `diff-services.patch` (56, all new),
  `diff-tests.patch` (4), `diff-build.patch` (build.sbt), `diff-project.patch` (Dockerfile).
  `prompts/**` unchanged (empty `git diff --stat`), so no `diff-prompts.patch`. Untracked files
  via `git diff --no-index /dev/null FILE`. To be regenerated if a repair round changes code.
- code-reviewer launched on the whole change with the 12-item checklist and every recorded
  finding (W0-a..W3-d, storage R1/R2/R5/A1, domain A1).
- 14:38 code-reviewer: **REQUEST_CHANGES**, saved verbatim as `review-report.md`. Majors:
  M1 (an idempotency claim can exist with no job: create failure, crash, or storage retry of the
  conditional put makes the caller's own claim read as Existing → 202 for a job that is 404),
  M2 (AWS adapters wired with the storage RetryPolicy, 5 attempts, deadline-blind, retries
  conditional writes → breaks S12 and D-1), M3 (half-open breaker trial interrupted by the route
  watchdog leaves `trialInFlight` true forever; NonFatal misses InterruptedException),
  M4 (services ignores `auditWrite`/`itemsWrite`; a failed audit or item write is silent and
  leaves explain/evidence 404), M5 (= W2-a, S8 audit IDs; human decision).
  Minors m1–m7, nits n1–n3.
  - Orchestrator spot-check (read-only grep): M2 confirmed (`Backends.scala:187`, `:227`
    `RetryPolicy(cfg.storage.retry)`; `RetryPolicy` accepts `maxAttempts = 1`); M3 confirmed
    (`Resilience.scala:148`, `:241` catch `NonFatal` only); M4 confirmed (no services reference to
    `auditWrite` or `itemsWrite`).
- **Repair round 1** (standing rule: one round per major, then a re-review):
  - service-engineer: M1 (incl. (c) on the services side: a claim whose stored queryId equals the
    caller's own is Claimed; a replay that finds no job recreates it by conditional create),
    M2, M3, M4; plus m4 and the M5 option-(c) `query-accepted` log line (both additive logging,
    independent of the human's M5 choice). Then a full `sbt check`.
  - M5 (a)/(b) not routed: it changes `rag-audit@1` JSON against P2's wording; the human decides.
    It stays open, so the phase stops at the human gate with M5 open by design.
  - Minors m1, m2, m3, m5, m6, m7 and nits: recorded for the human, not routed in this round.
  - The orchestrator's wave-4 check is still running; service-engineer must wait for it before
    starting sbt (one sbt at a time).
  - Contamination note: the wave-4 check started at ~14:26 on an unchanged tree, but
    service-engineer began editing `modules/services` while it ran, so later compile steps in it
    may include partial repair edits. `logs/w4-gate-check.log` is therefore evidence for the
    pre-repair tree only; the repair round's own full check is the wave-4 gate.

## Human decisions on the wave-4 review (received during repair round 1)
- **HD-M5 (S8 amended by the human):** M5 is **deferred by human decision**, not an open major.
  Amendment to S8: the request and trace IDs are required in every response, error body and log
  line, and the audit record is linked to them through the query ID by the `query-accepted` log
  line. Optional `requestId` and `traceId` fields in the audit record are carried to Phase 13
  (domain-engineer, then rag-engineer, tier 2). M5 is not sent to any agent now. The
  `query-accepted` line is already in service-engineer's repair-round-1 order; it is now the
  required S8 link.
- **HD-m3 (known limit, no code change):** with one served graph run (V-H1) the evidence
  provenance matches the answer's run. Fixing it would change evidence IDs and break the Phase 9
  recording replay. It goes in the README limits (routed to service-engineer for
  `modules/services/README.md`, within the current repair round, by message).
- **HD-minors:** m1, m2, m5, m6, m7 and the nits stay recorded for the gate; no repair this round.
- M1 to M4 repair round continues as planned.

## Wave-4 check (orchestrator)
- 14:56 `logs/w4-gate-check.log`: **RED**, exit 1, 865 s. The first `test` pass was all green
  (services 81). In the markTestRun pass, services JobsSpec "a job whose heartbeat is older than
  staleAfterMs reads as FAILED JOB_ABANDONED" failed (JobsSpec.scala:29, expected FAILED,
  obtained RUNNING), then `InterruptedException` in `sc-query-1`. No recompile appears in the
  log, and the stack lines match the wave-2 QueryService, so it ran on the pre-repair code: a
  nondeterministic test or stale rule (it passed at the w2 and w3 gates). The marker was not
  updated. Other tasks green: core 343, ERK 57, ER 212, storage 372/1, rag 430, 482, 296, 201,
  contractTests 50/1.
- Routed to service-engineer (owner) by message inside repair round 1: fix the race without
  weakening the test. Red-gate count for wave 4: fix attempt 1 of 2.

## Repair round 1 result
- 15:46 service-engineer: full `sbt check` `[success]` 819 s, "Test marker updated after 9
  passing test tasks", 0 `[error]` lines — verified by the orchestrator
  (`logs/w4-r1-gate-check.log`). No checked file is newer than that log. Counts: core 343,
  ER 212, storage 372/1, ERK 57, rag 430, **services 96** (+15, RepairRound1Spec), 482, 201,
  **integrationTests 296**, contractTests 50/1. (The report's line "integrationTests: 201" is a
  mislabel; 296 is integrationTests, per the w2/w3 comparison above.)
  This is the **wave-4 gate: PASSED on fix attempt 1** (the 14:56 red was the JobsSpec race).
- Report saved verbatim (`agent-report-service-engineer-w4-r1.md`); logs archived
  (`logs/w4-r1-red.log`, `w4-r1-red-m4.log`, `w4-r1-green2.log`). `diff-services.patch`
  regenerated (58 new files).
- Claimed: M1 (own-claim check, bounded `awaitJob`, `recover` recreating the job by conditional
  create, `replaceIfExpired` for an expired job item), M2 (single-attempt storage policy on every
  AWS adapter), M3 (Throwable releases the trial, interrupt flag restored; GuardedLlm too),
  M4 (log + metric + process-local `evidencePersisted:false` field), m4 and `query-accepted`
  (S8 link), m3 README "Known limits", JobsSpec race fixed in the test (no red run: not
  reproducible on demand).
- Process notes: M1d's red run hung >18 min on the unfixed code; the agent killed its own sbt
  JVM and reran with that test ignored (red = "hangs"). Two guard blocks (X1 `bash -c`, K1 `.*`),
  not worked around.
- Optional follow-ups (not routed; for the human/Phase 13): domain-engineer — config rule
  `services.idempotency.ttlSeconds <= rag.runtime.sessionTtlSeconds`, and a durable
  `evidencePersisted` on `JobRecord`; storage-engineer — a `QueryJobs` create-or-replace-expired
  seam instead of `QuerySessions.replaceIfExpired`.
- Re-review launched (code-reviewer) on the repaired lines, with the human decisions applied.
- 16:0x re-review: **APPROVE**. M1, M2, M3, M4, m4, the S8 `query-accepted` line, the m3 README
  limit and the JobsSpec race: CLOSED (M2's test PARTIAL, N4). New minors N1 to N7 and NIT-1,
  none major. Appended verbatim to `review-report.md` under "Re-review after repair round 1".
  The reviewer could not confirm the gate ran after the last edit; the orchestrator did
  (no checked file newer than `p10-r1-check.log`, checked at 15:47).
- Human decisions requested by the re-review: N2 (fold into the deferred m5) and N7 (accept a
  single attempt for write-once audit/evidence puts inside jobs, or route a bounded retry).
- **Phase 10 ends at the human gate**: no open major; M5 deferred by human decision; final
  report `final-report.md`.
