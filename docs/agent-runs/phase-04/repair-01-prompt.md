# Phase 04 — repair-01 work order (review findings 1 to 14, venue choice)

Before anything else, read:
- docs/agent-runs/phase-04/review-report.md (findings 1 to 14);
- docs/agent-runs/phase-04/decisions.md (P4-1 to P4-19).

prompt.md (H1 to H11) still applies, except where a P4 decision says otherwise.

## Execution: four waves in one session
The orchestrator runs the waves in order and delegates the agents inside a wave in parallel. Agents change files only with Write or Edit, and any shell write is a reported deviation.

A defect found in another agent's paths returns BLOCKED-ON that owner, and the orchestrator routes it.

Every fix that changes behaviour comes with a test. The report says, for each one, that the test failed before the fix and passes after it.

### Wave A (parallel)
- **domain-engineer** (modules/core/**): P4-10 core part.
  - Add HOCON keys to `scholarchain-defaults.conf`, using today's values, for:
    - the DBLP record, markup and look-behind limits;
    - the side-table limit;
    - the same-work skip.
  - Read the current values from the hadoop code (read-only) and list each one in the report.
  - Expose the new keys through `HadoopConfig`, with validation and ConfigSpec tests.
  - No wire-format change.
- **dataset-engineer** (datasets/**):
  - P4-4: homepage selection, using two passes, with the per-tier homepage counts and tests on the real sample.
  - P4-5: update `rule.yaml`:
    - the Option D keys from `venue-options.yaml`;
    - `venues.status: APPROVED`, citing P4-5;
    - the tiers `tier-small` 2024, `tier-main` 2023–2024 and `tier-large` 2010–2024;
    - `team_cap` 50, no longer a placeholder.
  - P4-13, item 10: count the selected-venue records that have no year.
  - P4-14: in the synthetic sample, replace `&mdash;` with an entity the pinned DTD declares. Update the checksum and the manifest.
  - Run the manifest validation and every dataset test.
  - Then P4-15: cut the three tiers with `make_dblp_subsets.py --write`. Report, for each tier:
    - works;
    - distinct author names;
    - pairs;
    - works over the cap;
    - works without a year;
    - homepage records, and those with an ORCID;
    - author names with no homepage;
    - file size and sha256;
    - wall time.

    Compare the works and pairs with the venue-proposal.md table, and explain any difference.
  - Run every Python script as `python3 -B datasets/scripts/<script>.py`. Fetch nothing.

### Wave B, after domain-engineer passes `sbt check`
- **hadoop-engineer** (modules/hadoop/**):
  - P4-1: `exact-truncated/`, and the fix for evicted duplicates.
  - P4-2: the J05 in-block collapse, J05 reading J04's output root, and the chained J04-to-J05 test.
  - P4-3: snapshot labels are required, with no fallback; one label per J01 input; and a test that checks the labels against the manifest.
  - P4-8: the `rejects/repeated_author_in_team/` output in J07.
  - P4-10, hadoop part: read the new keys through `HadoopSettings`, and run the drivers through ToolRunner.
  - P4-11: `_task-stats/` instead of the per-task counters.
  - P4-12: README run commands, and `modules/hadoop/scripts/run-local-chain.sh` as the committed local driver. It passes manifest labels and J04's output root.
  - P4-13: items 9, 11, 13 and 14.
  - P4-14: the bundled DTD is made byte-identical to the pinned file, with a sha256 test.
  - Update the README for every changed contract: directories, counters, inputs and configuration keys.

### Wave C, after wave B passes `sbt check`
- **test-engineer** (tests/**):
  - P4-13, item 12.
  - Then run the whole adversarial suite against the repaired jobs.
  - A test broken by a P4 decision is updated to the decided behaviour, and the report names each such change and its decision. A test that finds a defect returns BLOCKED-ON hadoop-engineer.

### Wave D, after wave C passes `sbt check`
- **hadoop-engineer**, using `run-local-chain.sh`:
  - Run the wave 3 local runs again on the repository samples:
    - A and B: the same input with two run IDs, which must be logically equivalent;
    - C: the negative control;
    - D: the low caps.
  - Report every counter, and the `_task-stats/` maximums.
  - Then run the P4-15 real-scale smoke run of the DBLP-only chain on `tier-small`. Use the default caps and 2 reducers, with output under `modules/hadoop/target/`. Report:
    - every counter;
    - the largest team, pair expansion and block;
    - the size of `exact-matches/`, `exact-conflicts/` and `exact-truncated/`;
    - the `oversize-blocks/` member count;
    - the wall time.

    Stop and report if it runs longer than 60 minutes.

## Reports and evidence
Each agent uses the standard report contract, with its full diff. The orchestrator:
- saves each report verbatim as `agent-report-<agent>-repair-01.md`, with the wave D run as `agent-report-hadoop-repair-01-runs.md`;
- archives diffs with `git diff` and `git diff --no-index /dev/null <file>`, as `diff-<area>-repair-01.patch`;
- after wave D, runs these on the combined tree and saves the output to `logs/repair-01-validation.log`:
  - `sbt check`;
  - the manifest validation and the dataset tests;
  - `find . -name '*.pyc' -not -path './.git/*'`;
  - `git status --short`.

---

## Follow-up in the same session: fresh review by code-reviewer
Use the code-reviewer agent, read-only, on the whole Phase 4 change against HEAD 45d7747. Check against:
- prompt.md;
- decisions.md;
- the spec Phase 4 gate.

In the review:
- Give CLOSED or OPEN for findings 1 to 14, and for each of P4-1 to P4-15.
- Check that no stable-ID formula changed, and that the wire changes are only those P4-7 ratifies, plus any additions a P4 decision requires. List those additions.
- Rank any new findings, then give APPROVE or REQUEST_CHANGES.

The orchestrator saves the verdict verbatim as `docs/agent-runs/phase-04/review-report-2.md`. Commit nothing. Stop at the human gate.
