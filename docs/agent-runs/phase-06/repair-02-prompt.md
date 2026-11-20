# Phase 06 — Repair-02 (after the repair-01 re-review)

Read `docs/agent-runs/phase-06/decisions.md` first, P6-13 to P6-17, then `review-report-repair-01.md`.

The rules of `prompt.md` and `repair-01-prompt.md` still apply:
- Files change only through Write or Edit.
- No file under `modules/entity-resolution/**`, `gold/` or `adjudications/` changes.
- The Neptune export stays as it is, because it belongs to Phase 7.
- No AWS call. Commit nothing.
- An agent stops every background task it started before it reports (P6-14, N5).

Take a pre-repair snapshot (`pre-r2/`) by the same rule as before.

## Wave S1 — domain-engineer (modules/core/**)
- **N3:** correct the `checkpointInterval` doc in `Configuration.scala` and in `scholarchain-defaults.conf`. It controls GraphX Pregel checkpointing in job 4 only.
- Mark `algorithms.community.maxIterations` and `algorithms.bridge.maxPathLength` as not read by Phase 6 Spark, pointing to the `spark.*` keys. Delete nothing.

Gate: `sbt core/test` passes.

## Wave S2 — spark-engineer (modules/spark/**), after S1
Every behaviour change gets a test that fails on the current code first. Keep each red log.
1. **N1 (P6-13):**
   - Compute the oversize label per source work: a canonical work is oversize only when every source work it merges has more than the cap of distinct author positions in the author-papers input.
   - Add the invariant: researchers whose works in a window are all oversize while C_r > 0 must be 0.
   - Add the merged-work fixture cases from P6-13, with the expected values written by hand before the code runs.
   - Correct the summary sentence, `MethodLimits` and the README. Add the known limit that J09's manifest does not record J08's cap.
2. **N2:** validate the CLI overrides with core's bounds. Reuse core's validation if it can be called. A bad value fails before job 1. Add one test per flag.
3. **N4:** the test checks `spark.graphx.pregel.checkpointInterval` on the session that the main path builds. If needed, move the session construction into a function that `main` and the test both call.

Gate: `sbt check` passes. Save it as `logs/s2-check.log`.

## Wave S3 — the r4 real run (spark-engineer), after S2
1. **Check the cleanup first.** Confirm that the human has deleted the checkpoints of `w3-r1`, `w3-r2` and `w3-r3` (P6-17). If not, stop and ask.
2. **Run r4.** Use the same inputs, command and driver memory as r3, into `modules/spark/target/w3-r4/`, logged to `w3-r4.log`.
3. **Compare r4 with r3** using the same comparison tool, ignoring the run ID. Also compare the values of `oversizeWorkCount` and of the resolved-scope rows by hand, since the tool does not cover them.
4. **Acceptance:**
   - all invariants are 0, including the new N1 invariant;
   - every graph table, plus components, communities (both scopes), k-core and paths, equals r3;
   - the only differences from r3 are the oversize labels and counters, the affected researcher summaries, the methods text and the run ID;
   - the number of researchers whose works are all oversize equals the oversize-only singleton counter in every window.
5. **Archive** the small outputs in `docs/agent-runs/phase-06/r4-results/` with `SHA256SUMS`. Leave `r3-results/` untouched.

## Wave S4
- `sbt check` into `logs/phase-06-repair-02-validation.log`, then `git status --short`.
- **code-reviewer** re-review, saved as `review-report-repair-02.md`. It covers:
  - the repair-02 diff;
  - N1 to N4;
  - the r4 acceptance;
  - that nothing outside N1 to N4 changed.

  Rank its findings. Per P6-16, minor findings go to the gate record.

## Evidence
- **Reports:** `agent-report-domain-engineer-s1.md`, `agent-report-spark-engineer-s2.md`, `agent-report-spark-engineer-s3.md`.
- **Diffs:** `diff-core-repair-02.patch` and `diff-spark-repair-02.patch` against `pre-r2/`. Regenerate the three phase diffs against HEAD.
- **Logs:** the red logs, the green logs and the validation log.

Stop at the human gate. Commit nothing.
