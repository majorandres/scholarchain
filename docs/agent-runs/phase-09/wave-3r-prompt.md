# Phase 09 — wave 3R (overnight, 2026-11-21)

Continue Phase 9. First read `docs/agent-runs/phase-09/decisions.md`. H8 to H10 hold the human's wave-3 results, the three defects, and the repair order.

1. **Record wave 3 in `orchestrator-notes.md`.**
   - Copy these logs into `docs/agent-runs/phase-09/logs/`: `modules/rag/target/w3-record-benchmark.log`, `w3-replay-test.log`, `w3-ask-q1.log` and `w3-ask.log`.
   - Record the tokens, cost, latency, verdicts and abstentions.
   - Read the audit records in `modules/rag/target/ask-audit/` for the seven failing `ask` questions.
2. **Wave 3R: one repair round for defects 1 to 3 (H9).**
   - **Order:**
     - domain-engineer: the configuration defaults (defect 1), the H3 keys, and any new claim type (defect 3);
     - then storage-engineer, only if the resolver needs a new read;
     - then rag-engineer.
   - **Before any fix:** each owner diagnoses from the recording and the audit records, and writes the cause into its report.
   - **Tests:** every fix gets a test shown failing first. The frozen `benchmark-v1` is not changed.
3. **test-engineer** runs the Q15 suite under `tests/**`.
4. **Gate:**
   - Apply the H9 rule for a stale recording, then run one `sbt check`.
   - A red check gets at most 2 fixes by its owner.
   - Regenerate the `diff-*.patch` files against `0888372`.
5. **Stop.** Write `docs/agent-runs/phase-09/morning-report.md` with the human's re-recording commands. Use the same commands as `stop-report.md`, with these changes:
   - the `chmod 700` after the `mkdir`;
   - `-J-Xmx9g` on the `ask` command;
   - the same 10 questions.

   Wave 4 (the full `sbt check` with the replay passing, then the code review) waits for that recording.

**Rules:**
- The standing gate rules of `phase-08/overnight-prompt.md` apply.
- No commit, and no AWS, Anthropic or Voyage call. No agent runs `ask` or `record-benchmark` in any form.
- Do not delete or change any of these:
  - `modules/spark/target/w3-r4`, including `export.phase7/`;
  - `modules/storage/target/w3-fake-r1`;
  - `modules/rag/target/w3-store`;
  - `modules/rag/target/ask-audit`.
- No change under `modules/entity-resolution/**`.
- One sbt process at a time.
- In reports, write every path in full, relative to the repository root.
