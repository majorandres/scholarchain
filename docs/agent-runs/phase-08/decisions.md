# Phase 08 — human decisions

## After the overnight run (morning report, 2026-11-21)
- **V-H1. Vector keys across runs: exactly one run is embedded per set of indexes.** The key stays `<documentType>:<entityId>:<window>`, with no code change.
  - **The plan:**
    - On AWS, only the run that the runtime serves is embedded. The instructor's approval caps it at 10k vectors.
    - The small run and the elasticity runs (A1, A6) are EMR compute and loads. They are not embedded.
  - **If a second run must be embedded,** the human first replaces the vector indexes with a listed Terraform `-replace` and a reviewed plan. The vectors can be regenerated, and the cost is small.
  - **The failure mode is safe:** an accidental second write is refused as "key reused with different text". Nothing is overwritten.
  - **Phase 14 runbook:** it states this rule.
- **V-H2. The provisional values are confirmed:**
  - `embedding.requestTimeoutSeconds = 60`;
  - `rag.semanticContext.maxChars = 12000` as the **total** budget of one semantic context, not a budget per entry. Phase 9's `rag.limits.maxContextChars` (24,000) bounds the whole evidence bundle, and the semantic context sits inside it.
- **V-H3. Wave 3 needs no separate `sbt check` after `record-fixture`.** The wave-4 `sbt check` must show the 3 replay tests **passed**, not skipped.
- **V-H4. Side wave E (housekeeping) is ratified by the human**:
  - the DT deny table and its 633 cases;
  - `.mcp.json` `${GITHUB_MCP_AUTHORIZATION}`;
  - the schema-version sections.

  Its minor findings HK-1 to HK-4 and the pre-existing launcher gap HK-7 go to `phase-07/housekeeping-02-prompt.md`.
- **V-H5. Carried to Phase 13 (infra-engineer):**
  - S2, the embedding job's S3 write scope: the rag bucket under `semantic-context/`, reports, and `graph/run=*/embedding/`;
  - the container settings of Phase 7 G13.
- **V-H6. Recorded, with no change:** S1, S3, S4, R2 and R3. O2 is for the wave-4 review.

## After housekeeping-02 (2026-11-21)
- **V-H7. Housekeeping-02 is ratified by the human** (`phase-07/review-report-housekeeping-02-r1.md`, APPROVE).
  - **Part 1 (factory-engineer):**
    - the launcher rows for `git.exe`, `aws.exe` and `python -m awscli`, and the five `settings.json` deny rules (HK-7, which also closes HK-1);
    - the P1 discrimination (HK-2);
    - known limits 8 and 9 (HK-3, HK-4);
    - 675 cases: 672 PASS, 0 FAIL, 3 OPEN, 0 STALE.
  - **Part 2 (documentation-engineer):** README lines 121, 154, 186 and 330.
- **V-H8. The 3 OPEN cases stay.** They record known limits, and the README describes OPEN cases.
- **V-H9. The two pre-existing gaps the reviewer rated MAJOR are accepted as known limits for now:**
  - a glob or brace in the command word;
  - other Windows launchers such as `cmd.exe /c aws …`.

  The backstop is that no session runs in bypass mode, so every unlisted command still needs a permission prompt. The human may turn off WSL interop outside the repository at an idle point.
- **V-H10. Carried to factory-engineer's Phase 13 pass:**
  - the open minor and nit findings of `review-report-housekeeping-02.md`: `-m runpy awscli`, ANSI-C quoting and launcher names in variables, adding the V-H9 gaps to the known-limits list, the wrong `before` value, the `settings.json` forms, and the two wording lines;
  - documentation-engineer's nit on README line 186;
  - the missing Grep tool in factory-engineer's session.
- **V-H11. Rule break noted:** documentation-engineer made one README edit with a Python script. It was redone with the Edit tool, and the reviewed diff covers it. Edits go through Edit or Write.

## After the wave-4 review (2026-11-21, REQUEST_CHANGES)
- **V-H12. Wave 3 and the wave-4 check are accepted as evidence:**
  - `record-fixture`: 2 calls, 5,872 tokens; the hashes match `fixture-frozen-w1/`.
  - Run 1: 9,550 units embedded, 77 calls, 2,964,658 tokens, 0 rejected.
  - Run 2: 9,550 units skipped, `voyageCalls=0`.
  - `sbt check`: 811 s, rag 104 passed, 0 skipped; all 10 replay queries have their expected unit in the top 3.
- **V-H13. One repair round fixes all six findings.** Each one is small, and finding 1 must be fixed before Phase 14.
  - **Finding 1, the required behaviour:**
    - A storage failure that is still there after retries counts as a **failure**, not a reject. This covers a lookup or put that throws, including AccessDenied.
    - It counts toward `maxConsecutiveFailures`, which stops the run. The exit code is 1.
    - Rejects stay for data problems only: an invalid vector, a reused key, or a duplicate key in one batch.
    - The test at `EmbeddingQueueSpec.scala:361` is changed to assert this.
  - **Why it matters:** in Phase 14 a missing S3 Vectors write permission (S2) must stop the run after a few batches, not pay for all of them.
- **V-H14. Throughput is reported from run 1 only.** Run 2's units per second is the speed of skipping.
- **V-H15. The AWS API MCP server is being retired.** No phase uses it, and no change is made now. Phase 13 decides whether `.mcp.json` drops it or moves to its replacement (factory-engineer).

## At the gate (2026-11-21, after repair-01)
- **V-H16. Phase 8 is accepted.**
  - `review-report-2.md` approves the repair, and the R3 `sbt check` is green (`logs/phase-08-validation-r1.log`, 812 s, 0 failures, rag 112 passed and 0 skipped).
  - No source file is newer than that log. This was checked at 13:55.
- **V-H17. The re-review's four minor findings are carried to Phase 13.** They must be fixed before the first real embedding run in Phase 14.
  - **Storage-engineer:**
    - storage failures are also counted as rejects, and the docs disagree on this;
    - with `maxConcurrency = 2`, alternating failures can reset the "in a row" count.
  - **Storage-engineer, then rag-engineer:** the ledger leaves out the billed tokens of unusable answers, and a refused call after the token cap counts as a call.
  - **Rag-engineer:** the `rateMeans` label is wrong on partial runs.
  
  The V-H13 case, a put that is denied every time, already stops the run. Nits 5 and 6 are recorded.
  - **Minor 4 was introduced by R1.** R1 moved the reset of the failure count into `commit`.
    - The remedy: apply the embedding and lookup failure events in `commit` as well, in batch order.
    - The test: one at `maxConcurrency = 2` with the reviewer's S F, F F, S S pattern.
  - **The reviewer could not rule out untracked files outside the two diffs.** The human checked the full `git status --untracked-files=all` at the gate. Outside `modules/core`, `modules/storage`, `modules/rag` and the docs, the only untracked file is Phase 8's own `prompts/schemas/semantic-context.v1.schema.json`. Nothing is under `modules/entity-resolution/**`, `build.sbt` or `project/**`.
- **V-H18. The repair diffs are accepted as evidence.** They were rebuilt from HEAD plus the wave-2 patches, because the restart lost the overnight snapshot.
- **V-H19. The resumed rag-engineer is closed with the session.** Nothing it does after 13:45 is part of Phase 8.
