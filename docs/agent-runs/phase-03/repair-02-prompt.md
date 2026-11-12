# Phase 03 — repair-02 work order (review findings 1 to 17, Phase 2 backlog)

Read docs/agent-runs/phase-03/review-report.md and docs/agent-runs/phase-03/decisions.md first. The decisions take precedence over the findings' suggested fixes.

## Execution: three agents in parallel
Their paths do not overlap, so the orchestrator delegates all three at once:
- domain-engineer: modules/core/**
- dataset-engineer: datasets/**
- build-engineer: .gitignore and build.sbt only

P3-4 (ORCID normalization) is one rule implemented twice. Both agents use the five sample inputs listed below, so their results can be compared without waiting for each other.

ORCID sample inputs (expected result after `orcid:`, or REJECT):
1. `0000-0002-1825-0097` → `0000-0002-1825-0097`
2. `HTTPS://ORCID.ORG/0000-0002-1825-0097` → `0000-0002-1825-0097`
3. `http://www.orcid.org/0000-0002-1694-233x` → `0000-0002-1694-233X`
4. `  https://orcid.org/0000-0002-1825-0097 ` (ASCII spaces) → `0000-0002-1825-0097`
5. `https://orcid.org/0000-0002-1825-009` → REJECT

## domain-engineer
Implement P3-1 (findings 1, 2 and 3), P3-2 (findings 4 to 9) and P3-4.
- Keep the `:v1` tags.
- Update the frozen JSON examples and the pinned hashes, and list each changed pinned value with its old and new value.
- For each finding, add the test that would have caught it. It must fail before your fix and pass after it; say so for each.
- Run `sbt check`, observed after the last change.

## dataset-engineer
Implement P3-3 (findings 10 to 15 and 17), P3-4 in fetch_samples.py, and P3-9 for the ORCID sample (drop biographies, keywords and contact fields).
- Run every script as `python3 -B datasets/scripts/<script>.py`, which matches the human's allow rule and writes no bytecode.
- Do not fetch anything new except what P3-9 needs to rebuild the ORCID sample, within the D8 caps. If you can rebuild it from the existing local cache, do not fetch at all.
- Update the sample checksums in the manifest.
- Run validate_manifest.py and test_validate_manifest.py, observed after the last change.

## build-engineer
Implement P3-5:
- `.gitignore`: `__pycache__/` and `*.pyc`, plus the M2 comment.
- build.sbt: the M3 wording and the M4 comment.
- No other change. Run `sbt check` afterwards.

## Reports
Each agent uses the standard report contract and includes its full diff (every changed hunk). The orchestrator saves the reports verbatim as:
- agent-report-domain-repair-02.md
- agent-report-dataset-repair-02.md
- agent-report-build-repair-02.md

After all three finish, the orchestrator runs these once more, on the combined tree:
- `sbt check`;
- the manifest validation and its test;
- `find . -name '*.pyc' -not -path './.git/*'` (it must print nothing);
- `git status --short`.

Save that output to logs/repair-02-validation.log.

---

## Follow-up in the same session: re-review by code-reviewer
Use the code-reviewer agent, read-only.
- Check each finding (1 to 17) and P3-4, P3-5 and P3-9 against decisions.md, and give each CLOSED or OPEN.
- Look for any new defect the repair introduced, especially in the changed ID formulas and frozen examples.
- Then give APPROVE or REQUEST_CHANGES.

The orchestrator saves the verdict verbatim as docs/agent-runs/phase-03/review-report-2.md. Commit nothing. Stop at the human gate.
