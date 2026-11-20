# Phase 06 — Repair-01 (after the wave-4 review)

Read `docs/agent-runs/phase-06/decisions.md` first (P6-01 to P6-12), then `review-report.md`. The rules of `prompt.md` still apply. In particular:
- Files change only through Write or Edit. Running `sbt scalafmt` on an agent's own files is allowed. No `sed -i`, no shell redirection into source files (P6-09).
- No file under `modules/entity-resolution/**`, `gold/` or `adjudications/` changes (instructor condition A8).
- The Neptune export stays as it is. Finding 1 belongs to Phase 7 L6 (P6-02).
- No AWS call. Commit nothing.
- sbt runs with `XDG_RUNTIME_DIR=/tmp/claude-1001/x`, as before.

Before anything changes, take a pre-repair snapshot by the same rule as wave 0, for the diffs.

## Wave R1 — domain-engineer (modules/core/**)
1. Add the keys of P6-05 under `scholarchain.spark` with their defaults and validation:
   - `diameter.percentile`, `paths.maxHops`, `summaries.listSize`, `checkpointInterval`, `benchmark.poolSize`.
   - Add ConfigSpec cases for each rejected value, including a pool too small for `pairCount`.
2. Remove the "PROVISIONAL" wording of the Spark section (P6-08). State in a comment that the values were confirmed at the Phase 6 gate.
3. Finding 13: correct the `labelPropagationMaxSteps` doc. LPA uses DataFrame joins, not Pregel.

Gate: `sbt core/test` passes.

## Wave R2 — spark-engineer (modules/spark/**), after R1
Every behaviour change gets a test that fails on the current code first. Keep each red log.
1. **P6-05 / finding 4:** read the new keys. Remove the Scala defaults in `JobParams`, `SparkSupport.PregelCheckpointInterval` and `PathsJob.poolSize`. The checkpoint interval must be read before the SparkSession is built. CLI overrides may stay, and every value is still hashed into the run ID.
2. **P6-06 / finding 10:** the pool size comes from `benchmark.poolSize`. Add a manifest counter for the distinct researchers the benchmark pairs touch.
3. **P6-03 / finding 2:**
   - `oversizeWorkCount` on every metrics row;
   - the summary sentence when it is above 0;
   - the oversize rule in manifest `methods`;
   - the job-4 counter of oversize-only singletons;
   - fixture cases: one researcher whose works are all oversize, and one with mixed works. Write the expected values by hand in the test, before running the code.
4. **P6-04 / finding 3:**
   - Communities for scope `resolved` too, with a `scope` column and counters `job6.communities[window=…,scope=…]`.
   - Bridges, participation coefficient and summaries filter scope `all` explicitly.
   - Add fixture expectations for the resolved scope, by hand.
   - Update the README so it no longer claims S2 was followed where it wasn't.
5. **Minor findings (P6-07):**
   - 5: allow-list of accepting `matchPath` values;
   - 6: one reject row per author-paper row, `MENTION_AND_WORK_NOT_IN_ER`;
   - 8: limits in manifest `methods`;
   - 9: the dataset snapshot in the run manifest;
   - 11: fixture cases for `WORK_NODE_MISSING`, `PAIR_WORK_NOT_IN_ER`, `PAIR_WORK_NODE_MISSING`, works/`WORK_NOT_IN_ER` and affiliations/`RESEARCHER_NODE_MISSING`, plus an LPA test under two different partition counts;
   - 12: a cross-file vertex-ID invariant.
6. Add to the README "Limits": finding 7 (the mixed `RESEARCHER_NODE_MISSING` causes) and LPA non-convergence with the change count.

Gate: `sbt check` passes. Save it as `logs/r2-check.log`.

## Wave R3 — one real local run (spark-engineer), after R2
1. First confirm that the human has deleted `modules/spark/target/w3-run1/` and `w3-final1/` (P6-12). If not, stop and ask, because the disk space is needed.
2. Say in the report what `w3-run2/` and `w3-final2/` are, and whether they can be deleted. Delete nothing.
3. Run r3 with the same inputs, command and driver memory as r2, into `modules/spark/target/w3-r3/`, logging to `w3-r3.log`.
4. Compare r3 with r2 using the wave-3 comparison, ignoring run ID.
5. **Acceptance:**
   - all integrity invariants are 0, including the new cross-file check;
   - every difference from r2 is one of these: the run ID, `oversizeWorkCount`, the community `scope` rows, the benchmark pairs and path rows, the new counters, the manifest. Any other difference is traced and reported, not fixed;
   - `job6.communities[window=…,scope=resolved]` exists for every window;
   - the benchmark pairs touch more than 17 distinct researchers.
6. Archive the small outputs (manifest, counters, comparison, distributions, query outputs) in `docs/agent-runs/phase-06/r3-results/` with `SHA256SUMS`. Leave `w3-results/` untouched as the pre-repair evidence.

## Wave R4
- `sbt check` into `logs/phase-06-repair-01-validation.log`, then `git status --short`.
- **code-reviewer** re-review, saved as `review-report-repair-01.md`. It covers:
  - the repair diff;
  - findings 2, 3, 4, 5, 6, 8 to 13 of `review-report.md`;
  - that finding 1 and the export are unchanged (Phase 7);
  - that no file under `modules/entity-resolution/**` changed;
  - the r3 acceptance above.

## Evidence
- **Reports:** `agent-report-domain-engineer-r1.md`, `agent-report-spark-engineer-r2.md`, `agent-report-spark-engineer-r3.md`.
- **Diffs:** `diff-core-repair-01.patch` and `diff-spark-repair-01.patch` against the pre-repair snapshot. Regenerate `diff-spark.patch`, `diff-build.patch` and `diff-core.patch` against HEAD.
- **Logs:** the red logs, the green logs and the validation log.

Stop at the human gate. Commit nothing.
