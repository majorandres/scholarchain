# Phase 08 — repair round 01, R3: code-reviewer re-review

Read-only review of the **repair diff only** (`repair-01-prompt.md`, R1 and R2), against the wave-4 findings in `review-report.md` and the human's rulings `decisions.md` V-H12 to V-H15. Return a verdict: APPROVE or REQUEST_CHANGES, with ranked findings (file:line, failing input, impact, owning agent, how verified). The orchestrator saves it verbatim as `review-report-2.md`.

## Inputs
- Work order: `docs/agent-runs/phase-08/repair-01-prompt.md`.
- Diffs (against the pre-repair tree, which was rebuilt from HEAD plus the wave-2 patches `diff-storage.patch`, `diff-rag.patch` and `diff-prompts.patch`):
  - `diff-r1-storage.patch` (7 files, storage-engineer);
  - `diff-r1-rag.patch` (7 files, rag-engineer). It excludes `modules/rag/src/test/resources/fixture/vectors.jsonl`, the human's wave-3 recording, which this round did not change.
- Reports: `agent-report-storage-engineer-r1.md` and `agent-report-rag-engineer-r1.md`.
- Red runs: `logs/red-r1-storage-vector-failed-list.log`, `logs/red-r1-storage-queue-failures.log`, `logs/red-r1-rag-unusable-tokens.log`, `logs/red-r1-rag-summary-usage.log` and `logs/red-r1-rag-replay-and-sha.log`.
- Agent checks: `logs/r1-storage-check.log` and `logs/r1-rag-check.log`.
- The gate check: `logs/phase-08-validation-r1.log`. It is one `sbt check`, run by the orchestrator after every source edit.
- Orchestrator notes: `orchestrator-notes.md`, section "Repair round 01".
- Read the current source files too, for any context the diffs leave out.

## Check
1. **Finding 1 (V-H13).**
   - A vector lookup or put that still fails after retries, including AccessDenied, counts as a failure, not a reject.
   - It counts toward `maxConsecutiveFailures`, stops the run, and gives exit code 1.
   - Rejects are only data problems: an invalid vector, a reused key, or a duplicate key in one batch.
   - The test that was at `EmbeddingQueueSpec.scala:361` now asserts this.
   - A test shows consecutive put failures stopping the run before every batch is embedded.
   - The contract suites are green.
   - Check that R1's choice to also list failed units in `rejected` is consistent with exit code 1 and with the docs.
2. **Finding 2.** `maxConsecutiveFailures` has no default argument, every caller passes the configuration value, and the storage README is correct.
3. **Finding 3.**
   - The ledger records the call count.
   - `batches` is defined the same way in the storage README, the rag README and the `EmbedMain` summary.
   - `voyageCalls` is the call count.
   - A rate measured on skipped units is labelled as such (V-H14).
4. **Finding 4.**
   - The billed tokens of a 2xx Voyage answer that cannot be used count toward `embedding.maxTokensPerRun` and the reported cost, and the answer is then treated as a failure.
   - Judge rag-engineer's design. It uses a client-side `BilledTokens` counter with a cap per client instance, and the RunLedger `tokens` leaves out unusable tokens. Is that enough for the finding and for V4/V13 cost reporting? If not, which owner should fix it?
5. **Finding 5.**
   - The replay tests fail, and do not skip, when `vectors.jsonl` is missing, and the message names `record-fixture`.
   - The FixtureSpec sha test pins the full hashes.
   - The fixture files are unchanged: see the sha256 values in the orchestrator notes and `fixture-frozen-w1/SHA256SUMS`.
6. **Finding 6.** `modules/rag/README.md` states V-H1 correctly.
7. **Exit codes.** The `EmbedMain` usage text and the rag README list 0, 1, 2 and 3, and exit 1 includes a storage failure. Check that the code matches the text.
8. **Tests and red runs.**
   - Each behaviour change has a test, and that test fails in its red log for the intended reason.
   - No test passes on broken behaviour.
9. **Rules.**
   - No AWS, Voyage or Anthropic call in `sbt check`.
   - No key read, printed or logged.
   - No hardcoded threshold.
   - Every file is inside its owner's fence: `modules/storage/**` for storage-engineer, `modules/rag/**` for rag-engineer.
   - No change to `prompts/`, `modules/entity-resolution/**`, `build.sbt` or `project/**`.
10. **The gate log.** It has the final `[success]`, "Test marker updated", 0 failures, and rag with 0 skipped.

Do not review unchanged Phase 8 code, except where the repair interacts with it.
