# Phase 08 — Repair round 01

The wave-4 review (`review-report.md`) asked for changes. The human's rulings are `decisions.md` V-H12 to V-H15. Every rule of `prompt.md` applies. **No Voyage, Anthropic or AWS call.** The fixture `vectors.jsonl`, `units.jsonl` and `expectations.json` do not change.

Each fix comes with a test, and the test's red run before the fix is saved in `logs/red-r1-*.log`.

## R1: storage-engineer (`modules/storage/**`)
1. **Finding 1 (MAJOR), as V-H13 specifies.**
   - A lookup or put that still fails after retries is a failure, not a `RejectedVector`, at `Vectors.scala:308` and `:338`.
   - The embedding queue counts it in `failures` and applies `maxConsecutiveFailures`. The run ends with exit code 1.
   - Data problems stay rejects: an invalid vector, a reused key, or a duplicate key in one batch.
   - Change the test at `EmbeddingQueueSpec.scala:361` to assert the new behaviour. Add a test where consecutive put failures stop the run before every batch is embedded.
   - Choose the shape: an exception, or a separate failed list in `VectorPutResult`. Keep the existing contract suite green.
2. **Finding 2 (O2).** Remove the default argument `maxConsecutiveFailures = 3`. Every caller passes the config value. Correct the storage README where it says there is no config key.
3. **Finding 3, the storage part.**
   - The run ledger records the Voyage call count.
   - Document `batches` as input batches of up to 128 units, skipped or not.

Report: `agent-report-storage-engineer-r1.md`.

## R2: rag-engineer (`modules/rag/**`), after R1
1. **Finding 3, the rag part.** `EmbedMain`'s summary and docs describe `batches` the same way as R1, and `voyageCalls` stays the call count.
2. **Finding 4.** When Voyage answers with success but the body is unusable, count the billed tokens it reports toward the token cap and the cost, then treat the response as a failure.
3. **Finding 5.** The replay tests fail if `vectors.jsonl` is missing; they no longer skip. The failure message names the `record-fixture` command.
4. **Finding 6.** `modules/rag/README.md:104` states the V-H1 rule: exactly one run is embedded per set of indexes.
5. **Exit codes.** `EmbedMain` usage text and the rag README list the exit codes, where 1 includes a storage failure.

Report: `agent-report-rag-engineer-r1.md`.

## R3: gate
1. **Check:** one `sbt check`, logged in full to `logs/phase-08-validation-r1.log`. Green means:
   - the final `[success]` line;
   - "Test marker updated";
   - 0 failures;
   - rag shows 0 skipped.
2. **Re-review:** code-reviewer reviews the repair diff only, read-only, and saves `review-report-2.md`.
3. **Standing rule:**
   - APPROVE, or minor findings only: stop at the human gate.
   - A major finding: stop at the human gate.
4. **Diffs:** save them as `diff-r1-storage.patch` and `diff-r1-rag.patch`.

Commit nothing.
