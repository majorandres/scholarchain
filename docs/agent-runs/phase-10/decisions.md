# Phase 10 — human decisions

## During the phase (2026-11-22)
- **HD-process. The per-agent test change is cancelled.** It was announced during wave 1 and cancelled before it took effect. The SubagentStop hook requires a full `sbt check` from every writing agent, so each one ran it. Both messages are in `orchestrator-notes.md`.
- **HD-M5. S8 is amended, and M5 is deferred by human decision.**
  - The request and trace IDs are required in every response, error body and log line.
  - The audit record is linked to them through the query ID by the `query-accepted` log line. The repair round added that line, and the re-review closed it.
  - Optional `requestId` and `traceId` fields in `rag-audit@1` are carried to Phase 13: domain-engineer, then rag-engineer, then service-engineer passes the IDs (tier 2).
- **HD-m3. The evidence provenance across graph runs is a known limit.** With one served graph run (V-H1), an evidence item's provenance matches the answer's run. A fix would change the evidence IDs and break the Phase 9 recording replay. It is in `modules/services/README.md`, "Known limits", and goes in the project README limits in Phase 13.
- **HD-minors.** The other wave-4 minors are recorded for the gate and were not repaired in the round.

## At the gate (2026-11-22, 16:15)
- **G1. Phase 10 is accepted.** The checks are in `human-gate.md`.
- **G2. Domain A1 is confirmed.** `QueryConstraints`, `JobRecord` and `IdempotencyRecord` carry query, job, request and trace IDs and no `Provenance`.
  - They are request and service state with a TTL, not data derived from a graph run, and a job has no run ID when it is created.
  - The durable record of an answer is the audit record, which has the run's provenance.
- **G3. N2 is folded into m5 and kept as a known limit.**
  - The behavior: if a job's create reports an error after the item landed, or its task dies before the job starts, the same idempotency key returns that FAILED job until the claim expires.
  - The failure is visible, and the client recovers by sending a new `Idempotency-Key`.
  - Carried to Phase 13, service-engineer, tier 3: state this in the services README "Known limits", together with the N3 correction (`persistFinal` retries the terminal job write).
- **G4. N7 is accepted for this gate and carried to Phase 13, service-engineer, tier 2.**
  - Inside a job, the write-once audit put and the evidence-item puts get one attempt each. One DynamoDB throttle then leaves that answer's evidence lookups at 404.
  - The fix to carry: a bounded retry of only those write-once puts inside jobs, at most `services.retry.maxAttempts` attempts. It is safe because the write-once store reports a duplicate that already landed as Unchanged.
  - Reason: Phase 15 experiment D sends concurrent queries, and a cited evidence item that returns 404 breaks the evidence chain the demo shows.
- **G5. The optional follow-ups from the repair round:**
  - the config rule `services.idempotency.ttlSeconds <= rag.runtime.sessionTtlSeconds`: carried to Phase 13, domain-engineer, tier 3;
  - a durable `evidencePersisted` field on `JobRecord`: not done. The field lives in the serving process's memory, as the services README discloses;
  - a `QueryJobs` create-or-replace-expired seam (NIT-1): not done.
- **G6. The other open minors are recorded and not carried:** m1, m2, m6, m7, N1, N4, N5, N6, n1 to n3 and NIT-1, and the earlier W0-a to W0-d, W3-b to W3-d, storage R1, R2, R5 and A1. Phase 11 treats them as known items.
  - m1 (a queued job read as abandoned after 300 s) cannot occur at the configured limits: at most 20 queries are admitted, 4 run at once, and answers take 15 to 34 s on the r4 graph, so the longest queue wait is about 140 s.
  - Storage R2 (the openCypher templates against live Neptune) is checked in Phase 14.
- **G7. The JobsSpec race fix is accepted without a red run.** The race could not be reproduced on demand, and the re-review verified the fix by reading the code. It is a process minor in the m6 family.
- **G8. The optional human run on the r4 stores is skipped.** Phase 14's smoke test sends a real-model query through the deployed API, which covers the same path.
- **G9. Kept after the gate, until the Phase 16 gate:** `modules/spark/target/w3-r4` (with `export.phase7/` and `load-manifest.phase7.json`), `modules/storage/target/w3-fake-r1`, `modules/rag/target/w3-store` and `modules/rag/target/ask-audit`. Local evaluation in Phase 16 may use them. They are under `target/` and are never committed. Deleting them is the human's action.
- **G10. Phase 13 carry additions,** from `final-report.md` "Phase 13 items":
  - infra-engineer, tier 1: the API Gateway mapping that overwrites `x-scholarchain-caller` (item 1, already listed), the ECS task command, environment, port and checks (item 2), and the runtime-role IAM (item 3);
  - the optional audit fields (item 4): HD-M5;
  - the live Neptune check of the node and neighbor-page templates (item 5): Phase 14;
  - one `api` service and no SQS query queue (item 6): unchanged.
