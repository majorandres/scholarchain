# Phase 05 — Part B (after the labeling gate)

Read docs/agent-runs/phase-05/decisions.md first, P5-1 to P5-16. prompt.md (E1 to E16) applies, except where those decisions change it.

The v2 names apply everywhere Part B of prompt.md says v1:
- policy `er-policy-v2` (the core default since P5-12);
- `gold/review-queue-v2.csv`, `gold/review-queue-v2-features.csv` and `gold/labels-v2.csv` (frozen, P5-16).

## Rules
- Files change only through Write or Edit. A shell write into a source, test, sample or manifest file is a reported deviation.
- No agent reads, prints or logs `ANTHROPIC_API_KEY`, and no agent makes a real API call (E11).
- No agent writes or edits anything under `gold/`.
- Commit nothing.

## Wave 1 (parallel)
- **test-engineer** (tests/**), the B1 list of prompt.md, plus:
  - the labeler CSV has no `f1.*`, score, path, outcome or stratum column (P5-8);
  - a pair with different ORCIDs is REJECTED `id_differs:orcid` and never scored (P5-4);
  - an ORCID group that clashes only on openalex gives a must-link, but one that clashes on orcid or dblpname does not (P5-10).
- **domain-engineer** (modules/core/**): remove `llm.adjudicationModelId` if nothing reads it (P5-9). If something reads it, report the reader and change nothing.
- **entity-resolution-engineer** (modules/entity-resolution/**):
  - Confirm that `evaluate` reads `labels-v2.csv` and the features file.
  - Confirm that it reports exact-path REJECTED separately from scored REJECTED (P5-4).
  - Confirm that unsure labels are left out and counted.
  - Fix what is missing, with tests.
  - Write in the README the exact B2 command for the human: `SCHOLARCHAIN_LLM_MAX_TOKENS_PER_RUN=400000`, `--max 300`, and the cache path under `modules/entity-resolution/adjudications/`, named for policy v2.

After wave 1 passes `sbt check`, **stop and give the human the exact B2 command**, copied from the README.

## B2 (the human, in a plain shell with the key set)
The human runs the command and tells the orchestrator when it is done. The orchestrator then reads only the output files: the cache, and the printed or logged calls, tokens and dollars.

## Wave 2
- **entity-resolution-engineer (B3):**
  - Run `resolve` (v2) on run-a3 with the adjudication cache, then `evaluate` with `labels-v2.csv`.
  - Report everything in E14, per entity kind and per path:
    - precision, recall, F1, the confusion matrix and coverage;
    - the threshold table;
    - 10 false positives and 10 false negatives with traced source IDs, where that many exist;
    - blocking recall on silver pairs;
    - exact-path REJECTED apart from scored REJECTED;
    - the number of unsure labels left out;
    - the LLM path's results;
    - the real calls, tokens and dollars.
  - Name the P5-11 limit (suspect groups) in the report.
  - Keep the raw results as files for Phase 16.
- **B4:** run `sbt check`, then a **code-reviewer** pass on the whole Phase 5 change against HEAD (the phase-04 commit.txt: eaf54f8). It checks:
  - E1 to E16 and P5-1 to P5-16;
  - the spec gate;
  - no label leakage into matching (E13), and no secret read or logged (E11);
  - the Crossref record reject that drops a whole record for one bad author (P5-9);
  - the two A5 numbers flagged for Part B: the `two_orcids` split rise (10,241 to 11,527) and exact_id UNRESOLVED (131 to 167).

  Save it as `review-report.md`.

## Evidence
- Reports: `agent-report-<agent>-b<N>.md`.
- Diffs: `diff-<area>-part-b.patch`, against a pre-Part-B snapshot.
- Logs: `logs/part-b-validation.log`, with `sbt check` and `git status --short`.
- Stop at the human gate. Commit nothing.
