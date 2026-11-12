# Phase 03 — repair-03 work order (re-review findings N1 to N6)

Read docs/agent-runs/phase-03/review-report-2.md (N1 to N6) and docs/agent-runs/phase-03/decisions.md (P3-15 to P3-18) first.

## Execution: two agents in parallel
The orchestrator delegates both at once.

Change files only with Write or Edit. Any shell write is a deviation and must be reported.

## domain-engineer (modules/core/**)
Implement P3-15 N1 (the Scala test), N2, N3, N4 and N5.
- Keep the `:v1` tags.
- N3 may change pinned hashes for non-ASCII inputs only. List every pinned value that changed, with its old and new value. If an ASCII-only pinned value changes, stop and report it, because that would be a defect.
- For each item, add the test that fails before the fix and passes after it, and say that it did.
- Run `sbt check`, observed after the last change.

## dataset-engineer (datasets/**)
Implement P3-15 N1 (`re.ASCII` and the matching rejections in test_validate_manifest.py or the script's own tests) and N6.
- Run every script as `python3 -B datasets/scripts/<script>.py`.
- Fetch nothing.
- Run validate_manifest.py and test_validate_manifest.py, observed after the last change.

## Reports
Each agent uses the standard report contract, with its full diff. The orchestrator saves them verbatim as agent-report-domain-repair-03.md and agent-report-dataset-repair-03.md.

After both finish, the orchestrator runs these on the combined tree and saves the output to logs/repair-03-validation.log:
- `sbt check`;
- the manifest validation and its test;
- `find . -name '*.pyc' -not -path './.git/*'`;
- `git status --short`.

It also saves raw diffs, against a snapshot taken before the repair, as diff-core-repair-03.patch and diff-dataset-repair-03.patch.

---

## Follow-up in the same session: re-review by code-reviewer
Use the code-reviewer agent, read-only.
- Give CLOSED or OPEN for N1 to N6, and for finding 16 / P3-4 under the exact order in P3-16.
- Check that no ASCII-only pinned ID changed.
- Then give APPROVE or REQUEST_CHANGES.

The orchestrator saves the verdict verbatim as docs/agent-runs/phase-03/review-report-3.md. Commit nothing. Stop at the human gate.
