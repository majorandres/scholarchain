# Phase 09 — wave 4 (2026-11-21 night)

Continue Phase 9. First read `docs/agent-runs/phase-09/decisions.md`, H11 to H15. The human re-recorded tonight with the `morning-report.md` commands. The recording at `modules/rag/src/test/resources/benchmark/recording-v1.jsonl` is the Phase 9 recording (H15).

1. **Record the re-recording in `orchestrator-notes.md`.**
   - Copy these logs into `docs/agent-runs/phase-09/logs/`: `modules/rag/target/w3r-record-benchmark.log`, `w3r-replay-test.log` and `w3r-ask.log`.
   - Scan them first for any key-shaped string or thinking text.
   - Record the tokens, cost, latency, verdicts and abstentions per question.
2. **H14: the answer status covers the claims kept in the answer.**
   - **Order:** domain-engineer (the `AnswerResponse` validator and its doc in `modules/core`), then rag-engineer (computes the status the same way).
   - **Test first:** each change gets a test shown failing first. Example: an answer with a VERIFIED kept claim and an UNSUPPORTED removed claim reports VERIFIED.
   - **Recording:** this change must not make the recording stale. If any change in this wave would change a prompt, a schema or a model request, stop and report it. Do not move the recording.
3. **Gate:** one `sbt check`. The model-layer replay must run and pass, not skip. A red check gets at most 2 fixes by its owner.
4. **code-reviewer: the whole Phase 9 change against `0888372`,** as `prompt.md` wave 4 says, with the spec gate. Saved as `docs/agent-runs/phase-09/review-report.md`, ending in APPROVE or REQUEST_CHANGES.
   - **Also review these points:**
     - `morning-report.md`, "Decisions waiting on you", item 3;
     - `stop-report.md`, "Decisions waiting on you", item 6;
     - H11 (the three planner misses, a known limit);
     - the three questions in H15.
   - **H15 question 1 is read-only.** The reviewer may read the r4 stores to check whether the two "Dacheng Tao" candidates are distinct researchers. It must not run `ask`.
5. **If REQUEST_CHANGES:**
   - one repair round by each finding's owner, with tests shown failing first;
   - then one `sbt check`;
   - then one re-review of the changed code, appended to `review-report.md`.

   A finding that needs a prompt or schema change, a new recording, or a decision outside the wave goes to the human. It is not fixed.
6. **Stop.**
   - Regenerate the `diff-*.patch` files against `0888372`, and write `logs/git-status-after-w4.txt`.
   - Complete `logs/phase-09-validation.log` as `prompt.md` "Evidence" says.
   - Write `docs/agent-runs/phase-09/final-report.md`: what Phase 9 delivered, each spec-gate line with its evidence, the review result, the known limits, and anything left for the human.

**Rules:**
- The rules of `wave-3r-prompt.md` apply.
- No commit, and no AWS, Anthropic or Voyage call. No agent runs `ask` or `record-benchmark` in any form.
- Do not move, change or delete `modules/rag/src/test/resources/benchmark/recording-v1.jsonl`.
- No change under `modules/entity-resolution/**`.
- One sbt process at a time.
- In reports, write every path in full, relative to the repository root.
