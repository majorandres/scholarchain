# Phase 05 — Part A repair 02 (A5, before labeling)

Read docs/agent-runs/phase-05/decisions.md first, P5-10 to P5-14. P5-4 to P5-9 and prompt.md (E1 to E16) still apply, except where these decisions change them.

## Rules
- Files change only through Write or Edit. No `sed -i`, heredoc, `python -` or redirect into a source, test, sample or manifest file. A shell write is a reported deviation.
- Every behaviour change comes with a test.
- No label file and no adjudication cache may be created.
- J04 and the rest of modules/hadoop/** are not changed. There is no hadoop rerun.

## Wave 1 (parallel)
- **domain-engineer** (modules/core/**): P5-12, the ER policy default becomes `er-policy-v2`. Keep the environment override. Update the ConfigSpec test. Nothing else.
- **entity-resolution-engineer** (modules/entity-resolution/**):
  - P5-10: under policy v2, a conflict group whose `conflictNamespaces` are all `openalex` is read as a complete exact group: must-links, then the P5-6 guard. Other conflict groups and truncated groups are unchanged. v1 is unchanged.
    - Tests: an orcid group clashing only on openalex gives ACCEPTED pairs; one clashing on orcid or dblpname stays CONFLICT; v1 still gives CONFLICT.
  - P5-14: first run the new test against the A4 code and record the assertion failure. Then implement and run it green. Keep both runs in `logs/a5-red-green.log`.
  - Update the README, including the P5-11 limit.

## Wave 2, after wave 1 passes `sbt check`
- **entity-resolution-engineer:**
  - P5-13: trace the +1,489 researcher exact-ID ACCEPTED and the 132-against-126 guard members. Give one paragraph each, with the counts.
  - Run `resolve` (v2, now the default) on run-a3, then `queue` (v2). Overwrite the A4 v2 outputs.
  - Report:
    - the A4-against-A5 counts per kind, path and outcome;
    - the unresolved rates;
    - conflicts by reason;
    - the suspect groups and members, the rate, and each new suspect group's family keys;
    - the queue size per stratum;
    - a check that the labeler CSV has no feature, score, path, outcome or stratum column.
  - If the suspect rate is above 1% of complete groups, stop after resolve and report. Do not write the queue.

## Evidence
- Save reports as `agent-report-<agent>-a5.md` and diffs against a pre-A5 snapshot as `diff-<area>-a5.patch`.
- Save `logs/a5-validation.log`, with `sbt check` and `git status --short`.
- Then stop at the labeling gate. Commit nothing.
