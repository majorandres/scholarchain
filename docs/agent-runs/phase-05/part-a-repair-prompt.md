# Phase 05 — Part A repair (before labeling)

Read docs/agent-runs/phase-05/decisions.md, P5-4 to P5-9, first. prompt.md (E1 to E16) still applies, except where those decisions change it.

## Rules
- Files change only through Write or Edit. No `sed -i`, heredoc, `python -` or redirect into a source, test, sample or manifest file. A shell write is a reported deviation.
- Every behaviour change comes with a test that fails before it and passes after it.
- No label file and no adjudication cache may be created.

## Wave 1 (parallel)
- **domain-engineer** (modules/core/**): add the core key `entityResolution.maxFamilyNameKeysPerIdGroup`, default 2, with validation and a ConfigSpec test (P5-6). Nothing else.
- **entity-resolution-engineer** (modules/entity-resolution/**):
  - P5-4: different ORCIDs or DOIs on a candidate give REJECTED on path 1 (`id_differs:*`), not scored. CONFLICT stays for J04 conflict groups, candidates inside one, and cannot-link demotions.
  - P5-5: the OpenAlex author-ID cannot-link holds only within one work.
  - P5-6: report the top-ORCID measurements first, then add the suspect-identifier guard. It reads the key once domain-engineer's wave-1 change is in. Until then, the test may pass the value explicitly.
  - P5-7 and P5-8: the queue-v2 generator, with the labeler and features files split.
  - Policy version `er-policy-v2`. Update the README.

## Wave 2, after wave 1 passes `sbt check`
- **entity-resolution-engineer:**
  - Run `resolve` (v2) on the existing tier-main chain outputs (run-a3; no hadoop rerun), then `queue` (v2).
  - Report:
    - the v1-against-v2 counts per kind, path and outcome;
    - the unresolved rate;
    - the conflict count by reason;
    - the suspect-identifier groups and members;
    - the queue size per stratum.

## Evidence
- Save the reports verbatim as `agent-report-<agent>-a4.md`, and the diffs against a pre-repair snapshot as `diff-<area>-a4.patch`.
- Save `logs/a4-validation.log` with `sbt check` and `git status --short`.
- Then stop at the labeling gate. Commit nothing.
