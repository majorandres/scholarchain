# Phase 04 — repair-02 work order (review-report-2 findings 1 to 10)

Read first:
- docs/agent-runs/phase-04/review-report-2.md;
- docs/agent-runs/phase-04/decisions.md, P4-21 to P4-30. Earlier decisions still apply where these do not change them.

## Rules
- The orchestrator runs the waves in order and delegates the agents inside a wave in parallel.
- **Files change only through Write or Edit.** No `sed -i`, heredoc, `python -` or redirect into a source, test, sample or manifest file (P4-29). Redirecting sbt and run output to `target/` or a scratchpad is allowed and disclosed.
- Every behaviour fix comes with a test. The report says it failed before the fix and passes after it.
- A defect found in another agent's paths returns BLOCKED-ON that owner.
- Archive the repair-02 diffs against a snapshot taken before wave A, as in repair-01.

### Wave A (parallel)
- **dataset-engineer** (datasets/**): for P4-24, add one `publtype="disambiguation"` homepage record and one `publtype="group"` homepage record to `dblp_real_sample.xml`. Copy them byte-for-byte from the pinned dump, staying within the 60-record limit. Update the checksum and the manifest. Run the manifest validation and the dataset tests.
- **domain-engineer** (modules/core/**):
  - P4-25: the scaladoc, and a WORK-WORK wire example if one is missing.
  - P4-26 8b: validate that look-behind is greater than the markup limit, and make the defaults come from HOCON only.
  - Add ConfigSpec tests.

### Wave B, after wave A passes `sbt check`
- **hadoop-engineer** (modules/hadoop/**):
  - P4-21: a collapse is final only in a block that ends within the cap. Memory stays bounded. Add the reviewer's cap-2 example as a test.
  - P4-22: read `oversize-groups/`, and fix the README rule.
  - P4-23: one label per input for more than one input; the label test checks command lines only.
  - P4-24: `non-person-homepages/`, with per-`publtype` counters. Test it on the new real-sample records.
  - P4-26: items 5, 6, 7 (second step, after wave C's first step; if wave C's removal is not done yet, do it in wave D) and 8a.
  - P4-28: a block-size histogram in the job summary, if one is missing.
  - Update the README for every changed contract.

### Wave C, after wave B passes `sbt check`
- **test-engineer** (tests/**):
  - P4-22: the ADV-9.04 fixture. It must fail when `exact-truncated` is removed from the never-dropped list; show that failure with a temporary local edit that you then revert, and report it.
  - P4-26 item 7, first step.
  - A collapse-in-a-spilled-block case at the integration level.
  - Run the whole adversarial suite.

### Wave D
- **hadoop-engineer:**
  - Delete the `requireLabels` field (P4-26 item 7).
  - Rerun the sample runs A to D with `run-local-chain.sh`: A and B must be equal, and C must differ.
  - Then, per P4-27, start the full DBLP-only chain on tier-small with `run-tier-chain.sh` in the background, with a ceiling of 3 hours. Report:
    - the wall time of each job;
    - every counter;
    - the largest team, pair expansion and block;
    - the block-size histogram;
    - the candidate count;
    - the `exact-*` and `non-person-homepages/` counts.

    If it hits the ceiling, report how far it got.

## Evidence
The orchestrator:
- saves each report verbatim as `agent-report-<agent>-repair-02.md`, with the wave D runs as `agent-report-hadoop-repair-02-runs.md`;
- saves the diffs as `diff-<area>-repair-02.patch`;
- after wave D, runs these on the combined tree and saves the output to `logs/repair-02-validation.log`:
  - `sbt check`;
  - the manifest validation and the dataset tests;
  - the `.pyc` check;
  - `git status --short`.

---

## Follow-up: fresh review by code-reviewer
Read-only, on the whole Phase 4 change against HEAD 45d7747.
- Give CLOSED or OPEN for review-report-2 findings 1 to 10, and for P4-21 to P4-28.
- Recheck review-report.md findings 1 to 4, and P4-1 to P4-4, against the new code.
- Confirm that the stable-ID formulas are unchanged, and list any wire change beyond P4-7 and P4-25.
- Rank the new findings, then give APPROVE or REQUEST_CHANGES.

The orchestrator saves the review verbatim as `docs/agent-runs/phase-04/review-report-3.md`. Commit nothing. Stop at the human gate.
