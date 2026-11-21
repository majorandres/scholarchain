# Phase 08 — wave 4 work order: code-reviewer

Agent: code-reviewer (read-only). Owner of nothing. Return a verified verdict, APPROVE or REQUEST_CHANGES, with findings ranked by severity. Each finding gives file, line, the failing input or state, the impact, and the owning agent. Do not fix anything.

## Scope

The whole Phase 8 change against HEAD `67439fc`. You have no git; the exact change is in these patches, made against a pre-phase snapshot of `modules/core`, `modules/storage`, `modules/rag`, `prompts/`, `build.sbt` and `project/` (the last two unchanged):

- `docs/agent-runs/phase-08/diff-core.patch`
- `docs/agent-runs/phase-08/diff-storage.patch`
- `docs/agent-runs/phase-08/diff-rag.patch`
- `docs/agent-runs/phase-08/diff-prompts.patch`

Read the current files too; the patches are current except for one later file, `modules/rag/src/test/resources/fixture/vectors.jsonl`, written by the human's wave-3 `record-fixture` at 2026-11-21 10:09 -06:00.

Out of scope: `.claude/**`, `.mcp.json`, `docs/agents.md`, `README.md`, `datasets/**` (side wave E and housekeeping-02, already reviewed and ratified, V-H4, V-H7).

## Specification

- `docs/agent-runs/phase-08/prompt.md`: the spec text, decisions V1 to V14, the waves, the spec gate, the rules.
- `docs/agent-runs/phase-08/decisions.md`: the human's decisions V-H1 to V-H11. V-H1 settles the vector-key question H1; V-H2 confirms `requestTimeoutSeconds = 60` and `rag.semanticContext.maxChars = 12000` as the total budget of one context.
- `docs/agent-runs/phase-08/orchestrator-notes.md`: reconciliations D1 to D13 between `prompt.md` and the accepted Phase 7 code (accepted code wins where they differ).
- `docs/agent-runs/phase-08/morning-report.md`: findings table O1 to O4, S1 to S4, R1 to R3.
- Agent reports: `agent-report-domain-engineer-w0.md`, `agent-report-domain-engineer-r1.md`, `agent-report-storage-engineer-w1.md`, `agent-report-rag-engineer-w1.md`, `agent-report-rag-engineer-w2.md`.
- `CLAUDE.md` and `docs/agents.md` (ownership, architecture and security invariants, version compatibility).

## Evidence to check

- Gate logs in `docs/agent-runs/phase-08/logs/`: `w0-check.log`, `w1-storage-check.log`, `r1-core-check.log`, `w1-check.log`, `w2-check.log`, and the wave-4 check `w4-check.log`. Red runs `*-red*.log`.
- Wave 3 (the human's real Voyage runs): `logs/w3-run1.log` and `logs/w3-run2.log`. Run 1: 9,550 units embedded, 77 Voyage calls, 2,964,658 tokens, 0 rejected. Run 2 against the same file-backed fake store: 9,550 skipped, `voyageCalls=0`, but it prints `batches=77`.
- The recorded fixture header (first line of `modules/rag/src/test/resources/fixture/vectors.jsonl`): 40 units, 10 queries, 5,872 tokens, and the sha256 of `units.jsonl` and `expectations.json`.
- Frozen fixture copies with `SHA256SUMS` in `docs/agent-runs/phase-08/fixture-frozen-w1/`. The orchestrator re-hashed the live `units.jsonl` and `expectations.json` after wave 3: unchanged.
- Fixture timing (orchestrator notes, wave 1): `units.jsonl` 01:33:42 and `expectations.json` 01:33:49 -06:00 on 2026-11-21; `vectors.jsonl` 10:09 the same day.

## What to check

1. The spec gate in `prompt.md`, and V1 to V14 as refined by D1 to D13 and V-H1 to V-H2.
2. No text and no key in logs, ledger records or vector metadata. `VOYAGE_API_KEY` is read only at runtime from the environment, never logged, written, or put in an exception message; the HTTP layer never logs request or response bodies.
3. The skip path (unchanged `textHash` and model version: no Voyage call) and the refusal path (a reused key with different text or a different model is refused, never overwritten). Resume after a partial run. The token cap.
4. The templates take every number from the unit's `fields`; no LLM call; determinism (fixed order, formatting, sorted lists); the run-ID disclaimer.
5. The fixture expectations were written before the recording: check the file history in the reports and the evidence above, and whether the replay test refuses a vectors file whose recorded hashes differ.
6. No AWS call and no Voyage call in `sbt check`. The 3 replay tests in `FixtureReplaySpec` ran and passed in `logs/w4-check.log` (not skipped), per V-H3.
7. **O2:** `EmbedOptions.maxConsecutiveFailures` in `modules/storage/src/main/scala/org/scholarchain/storage/EmbeddingQueue.scala` keeps a default argument of `3`, while `EmbedMain` passes `cfg.embedding.maxConsecutiveFailures`. Judge it against the "no hardcoded thresholds" invariant.
8. **The run-2 `batches=77` counter:** run 2 skipped all 9,550 units and made 0 Voyage calls, yet reports `batches=77`. Determine from the code what `batches` counts, what goes into the RunLedger `embed#<index>#<batchNo>` records on a fully skipped run, and whether the printed value and the ledger records are correct and unambiguous for the report's throughput and cost figures.
9. Ownership: every changed path is inside its author's fence (domain-engineer `modules/core/**`, storage-engineer `modules/storage/**`, rag-engineer `modules/rag/**` and `prompts/**`), and no change under `modules/entity-resolution/**`, `build.sbt` or `project/**`.
10. Tests that would pass on broken behaviour; hardcoded endpoints, thresholds or model IDs; `core` cross-build subset rules if `core` changed.

## Output

End with the report contract from `CLAUDE.md`. The orchestrator saves your verdict verbatim as `docs/agent-runs/phase-08/review-report.md`.
