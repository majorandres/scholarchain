# Phase 09 — human decisions

## At the stop before wave 3 (2026-11-21 evening)
The human checked the stop report, `orchestrator-notes.md` and the three gate logs. Each has its `[success]` line and "Test marker updated after 9 passing test tasks". `git-status-after-w2.txt` shows nothing under `modules/entity-resolution/**`. The prices of `claude-haiku-5-5` ($0.10 and $0.50 per million input and output tokens) match the bundled Claude API reference.

- **H1. D6 and `rag.limits` are accepted.**
  - `rag.ranking.bridgeMetric = externalCommunitiesTouched` stays the default, for the reason in D6.
  - The `rag.limits` defaults stand. They change only if the wave-3 recording shows `stopReason=max_tokens` or budget abstentions. In that case the human decides before wave 4 whether to raise `llm.runtimeMaxOutputTokens` and record again.
- **H2. Core keeps `schemaVersion = 1`** for the changed `EvidenceBundle`, `AnswerClaim` and `AnswerResponse`. No stored data uses these records, and Phase 10 is their first consumer.
- **H3. D21: the three runtime options become configuration keys:** `maxQuestionChars`, `sessionTtlSeconds` and `restrictSemanticToRun`.
  - The defaults stay 2000, 86400 and true, so the wave-3 recording stays valid.
  - The work: domain-engineer adds the keys and their validation in core. rag-engineer then reads them in `AskMain` and the runtime.
  - This is done in wave 3, after the human's recording and before the wave-4 `sbt check`.
  - Reason: CLAUDE.md does not allow hardcoded thresholds.
- **H4. D18 is accepted.** `ask` on the file-backed graph runs without the 10 s timeout. The timeout stays on the Neptune adapter and is tested in the runtime.
- **H5. D8: keep until the Phase 9 gate:**
  - `export.phase7/` and `load-manifest.phase7.json` under the r4 run root;
  - `w3-r4`, `w3-fake-r1` and `w3-store` (K8).
- **H6. Known review points** (stop report, decisions item 6) go to the wave-4 reviewer as they stand. No change before the review.
- **H7. The wave-3 commands run with two changes:**
  - `chmod 700 "$XDG_RUNTIME_DIR"` after the `mkdir`;
  - the first `ask` question runs alone as a heap and timing check, before the other nine.

## After the human's wave-3 runs (2026-11-21, 18:47)
Evidence: `modules/rag/target/w3-record-benchmark.log`, `w3-replay-test.log`, `w3-ask-q1.log`, `w3-ask.log`, and the audit records in `modules/rag/target/ask-audit/`.

- **H8. Wave-3 results are accepted as evidence of three defects.**
  - **The recording:** 52 questions, 0 failed calls, 383,651 input and 65,162 output tokens, $0.070946.
  - **The replay test:** 14 passed. Planner operation 94.2 % (49/52); resolution and abstention 84.6 % (44/52); claims VERIFIED 86.5 % (147/170).
  - **`ask` on r4:** 10 questions, each 11 to 37 s, so `-J-Xmx9g` is enough.
    - Q1 (top coauthors) and the Oxford question are fully VERIFIED.
    - "Wei Wang" abstains as AMBIGUOUS_RESEARCHER, as expected.
    - The other seven fail through the three defects below.
  - **The three defects:**
    1. **Output cap.** Synthesis stops at `stopReason=max_tokens` with `llm.runtimeMaxOutputTokens = 2048`, because adaptive thinking counts against it. The benchmark: b22, b27, b28, b47. `ask`: Wei Wang 0115, Dahua Lin 2023 vs 2024, bridge ranking. The pre-call budget check then refuses the retry.
    2. **Name resolution.** "Radu Timofte" gives "matches 3 researchers" with reason INSUFFICIENT_EVIDENCE and no candidates, on both questions that name him. One `Researcher` with that name exists (Q1 ranks him second with C_r 845). The likely cause is unresolved `sc-mention` matches being counted as candidates (D24). Two things are wrong: the resolution itself and the reason code.
    3. **Unverifiable claims.** On TOPIC_FILTER answers, every claim is DESCRIPTIVE, and the verifier rejects it as `missing-field` or `figure-not-in-evidence`. The INSTITUTION_FILTER answer used IDENTITY claims and verified. The benchmark shows the same pattern: 13 answers are UNSUPPORTED from one claim each, most of them on path questions (b11, b13, b15 to b18).
- **H9. One repair round (wave 3R) fixes all three defects before wave 4.** No API calls are allowed; the work uses the recording and the audit records.
  - **Defect 1:**
    - `llm.runtimeMaxOutputTokens = 8192`;
    - `llm.maxTokensPerQuery = 50000`.

    The worst case is $0.025 per question, and $1.30 for a full benchmark recording. Effort levels are unchanged.
  - **Defect 2, the required behaviour:**
    - Matches that lead to the same resolved `Researcher` count as one candidate. This covers a direct `nameKey` or `baseNameKey` match and a mention that `RESOLVES_TO` that researcher.
    - When exactly one resolved researcher matches the name, it is chosen. Unresolved mentions with the same name are noted under limits, not counted as candidates.
    - A real ambiguity abstains as AMBIGUOUS_RESEARCHER with the candidates listed. INSUFFICIENT_EVIDENCE is never used for a name problem.
    - D24 is settled by this rule: an unresolved mention is shown under limits, not as a `ResearcherCandidate`.
  - **Defect 3:**
    - rag-engineer finds, per failing claim, whether the verifier or the synthesis prompt is at fault.
    - Topic membership claims must be typed so they can be checked, the same way the Oxford answer's IDENTITY claims were. The same applies to the path-answer claim that fails on b11, b13 and b15 to b18.
    - A new claim type is a domain-engineer change in core.
  - **Tests:** every fix gets a test shown failing first. These are unit tests. The frozen `benchmark-v1` is not changed.
  - **The old recording:** if a prompt or schema change makes `recording-v1.jsonl` stale, the orchestrator does two things before the gate check:
    - moves it to `modules/rag/target/recording-v1-attempt1.jsonl`;
    - copies it to `docs/agent-runs/phase-09/evidence/`.

    The model-layer replay is then skipped, as it was before wave 3.
- **H10. The order from here:**
  1. **Overnight:** wave 3R, then test-engineer's Q15 suite, then an `sbt check` gate.
  2. **Morning:** the human records again (`record-benchmark`, the replay test, and `ask` on the same 10 questions).
  3. **Then:** wave 4, a full `sbt check` with the replay passing, and the review.

## At the stop after wave 3R (2026-11-21, 22:30)
The human checked `morning-report.md` and these facts:
- `logs/w3r-gate-check.log` ends `[success]` at 795 s, with "Test marker updated after 9 passing test tasks" and no failed suite.
- `logs/git-status-after-w3r.txt` shows nothing under `modules/entity-resolution/**`.
- The sha256 of `benchmark-v1.jsonl` and `world.json` matches `benchmark-frozen-w2/SHA256SUMS`.
- Both copies of `recording-v1-attempt1.jsonl` have sha256 `50634a07…`, and `recording-v1.jsonl` is no longer in the benchmark folder.

- **H11. Planner prompt v2 is not adopted in Phase 9.**
  - The planner scored 94.2 %, and its three misses (b37, b38, b44) are not among the H8 defects.
  - Another prompt change now would make a third recording likely.
  - The misses are recorded as a known limit in the wave-4 review and the Phase 9 report.
- **H12. The answer-level status stays the weakest of all claims, removed ones included.**
  - Core's validator already requires this, and the response lists every claim with its own status. A client can therefore see which claims were removed and why.
  - The conservative reading is intended: a removed unsupported claim still lowers the answer's status.
  - Phase 10 documents this meaning in the API description. It does not change it.
- **H13. The re-recording runs with the `morning-report.md` commands unchanged** (H10 step 2), tonight or in the morning. Wave 4 follows.

## After the re-recording (2026-11-21, 22:36)
Evidence: `modules/rag/target/w3r-record-benchmark.log`.
- **Result:** 52 questions, 0 failed calls, 433,469 input and 66,107 output tokens, $0.076400, 319 s.
- **Stops and failures:** no `stop=max_tokens`, no `MODEL_FAILURE`, no budget refusal.
- **Claims:** 222 VERIFIED, 4 PARTIALLY_SUPPORTED, 17 UNSUPPORTED, 0 CONFLICTING. That is 91.4 % verified, up from 86.5 %.
- **Path claims now verify** (`path-length-equals-record`, `hop-in-evidence`).

- **H14. H12 is replaced: the answer status covers the claims kept in the answer.**
  - **The new evidence:** 11 answers report UNSUPPORTED although every sentence they show is verified. Examples are b11 and b16 to b18. The model adds TEAM_SIZE claims to path answers, the verifier removes them correctly as `no-matching-evidence`, and the removed claims alone set the status.
  - **An API status should describe the answer the client receives.** The removed claims stay in `claims` with their own status, and the answer text already says how many were removed. Nothing is hidden.
  - **The new rule:** `answerStatus` is the weakest status over the claims kept in the answer. It is absent when no claim is kept.
  - **The work, in wave 4 before the full `sbt check`:**
    - domain-engineer changes the `AnswerResponse` validator and its doc in core;
    - rag-engineer computes the status the same way;
    - each change gets a test shown failing first (an answer with a VERIFIED kept claim and an UNSUPPORTED removed one reports VERIFIED).
  - **The recording stays valid,** because the status is computed after the model call and the replay does not compare it.

## After the replay and `ask` runs (2026-11-21, 22:43)
Evidence: `modules/rag/target/w3r-replay-test.log` and `modules/rag/target/w3r-ask.log`.

- **H15. The re-recording is accepted as the Phase 9 recording.**
  - **The replay:** 14 passed, and the model-layer test ran (not skipped).
    - Planner operation: 94.2 % (49/52), unchanged.
    - Resolution and abstention: 94.2 % (49/52), up from 84.6 %.
    - Claims VERIFIED: 91.4 % (222/243). Replay refused: 0.
  - **`ask` on r4, 10 questions:**
    - Each run took 15 to 34 s and exited 0. No `stop=max_tokens`, no failed call.
    - Tokens: 127,773 in and 22,341 out, about $0.024.
    - Six answers are fully VERIFIED: top coauthors, Radu Timofte's coauthors (now resolved to `dblp:homepages/24/8616`), adversarial robustness 2024, Oxford, Dahua Lin 2023 vs 2024, and graph neural networks. Their topic claims verify as METRIC.
    - The bridge answer is PARTIALLY_SUPPORTED, from one `semantic-only` DESCRIPTIVE claim. This is by design.
    - "Wei Wang" abstains as AMBIGUOUS_RESEARCHER, as expected.
    - "Wei Wang 0115" reports UNSUPPORTED from two removed claims: an IDENTITY claim (`unknown-evidence-id`) and a DESCRIPTIVE claim with reason `hop-in-evidence`. Under H14 it becomes VERIFIED.
    - The path question abstains as AMBIGUOUS_RESEARCHER because "Dacheng Tao" matches 2 researchers.
  - **Questions for the wave-4 reviewer (read-only):**
    1. Are the two "Dacheng Tao" candidates real homonyms or one person, given that Q1 ranks a single "Dacheng Tao" fourth?
    2. Is `hop-in-evidence` a correct reason code for a DESCRIPTIVE claim?
    3. Which ID did the removed IDENTITY claim cite?

## At the gate (2026-11-22)
- **H16. Phase 9 is accepted.** The reasons and dispositions are in `human-gate.md`.
  - The orchestrator's three wave-4 decisions are confirmed: the model-note label, the generic reason code, and the figure-check exemptions.
  - R1 to R4 go to Phase 13 (rag-engineer).
  - Finding 5, finding 6, H11, the `sc-mention` hop endpoints and the "Dacheng Tao" split are known limits.
  - H5 is extended: the r4 stores and `ask-audit` are kept until the Phase 10 gate.
