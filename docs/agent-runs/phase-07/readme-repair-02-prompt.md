# Phase 07 — Side wave D, repair 02 (documentation-engineer)

The re-review (`review-report-readme-2.md`) returned REQUEST_CHANGES with 2 blocking and 5 minor findings. documentation-engineer fixes all 7 in `README.md` only. Then code-reviewer re-reviews and saves `review-report-readme-3.md`. Every rule of `readme-prompt.md` and `readme-repair-01-prompt.md` still applies, including **run no sbt command**.

## Human rulings
- **DR3. Phase 07 wording that holds before and after its gate** (finding 1). The README never states Phase 07's decision itself, because the decision is not made yet and the README may not invent it.
  - **The accepted-phase table** says it lists the phases accepted before Phase 07. For Phase 07's decision it points to `docs/agent-runs/phase-07/human-gate.md`.
  - **Line 35** speaks only of `modules/rag` and `modules/services` having no source yet, and says that `modules/storage` is built in Phase 07.
  - **No sentence** may say Phase 07 has no `human-gate.md`, or that it is not accepted.
- **DR4. Claude Code version** (finding 5). The human observed `claude --version` in WSL on 2026-11-20: `2.1.329 (Claude Code)`.
  - **Record it** as the version used for the current work, and as the one to install for reproduction.
  - **The table's source:** cite it as "observed by the human, 2026-11-20". The phase records keep their own versions as already listed.
  - **The later-phases sentence:** correct line 315 so it does not claim that every later phase records a version (Phase 06 does not).

## Fixes
1. DR3.
2. **The code-reviewer row:** write "APPROVE or REQUEST_CHANGES" instead of the pipe inside the code span. Then grep the table rows for any other `|` inside a code span.
3. **Section 1:** a newline before the `scripts/` bullet.
4. **Repair work orders:** add one clause. Phase 03's repair-01 is recorded in `reconciliation.md`, and Phase 12's repair-01 in `decisions.md` (I-8). Note that `repair-*.md` also matches orchestrator notes and decision files. Or list the actual work-order files.
5. DR4.
6. **The "illustrative" rule:** reword line 120 to "no archived `Use the <agent> agent` sentence". Or cite `phase-04/prompt.md:159` for test-engineer and `phase-07/readme-prompt.md:7` for documentation-engineer, and drop their "Illustrative" labels. Prefer the citations.
7. **Line 321:** add `git` to the items the exercise needs.

## Verification
Rerun the checks of both earlier orders. Then add a check that the catalog table renders: every row of the catalog has the same number of unescaped `|` as the header row. Show the script and its output.

## Stop hook
Same as before: end once with STATUS: BLOCKED-ON if `verify-tests-ran.sh` blocks only because of the Phase 7 session's files.

Stop at the human gate. Commit nothing.
