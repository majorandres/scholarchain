# Phase 04 repair-01 — orchestrator notes

Recorded by the orchestrator (main session), 2026-11-12. These notes record routing and one answer the human gave during the run. They do not change decisions.md.

## Human answer during the run

- **P4-1, over-cap group with a clash (asked after Wave B).** Hadoop-engineer found a case P4-1 does not cover: a J04 group over the cap whose kept (listed) members already clash on an authoritative ID. The human chose **conflict first**:
  - such a group goes to `exact-conflicts/` with `truncated=true`;
  - `exact-truncated/` holds only over-cap groups with no clash among the kept members;
  - neither directory is ever must-link, so nothing merges either way;
  - ADV-4.15 (`tests/adversarial/DuplicateIdentifierSpec.scala:398-423`) stays as it is.

  Hadoop-engineer documents this precedence in modules/hadoop/README.md.

## Routing notes

- **Wave A to B.** After Wave A, `sbt check` failed only on three hadoop tests: DblpParserSpec:175, DblpMappingSpec:36 and DblpExtractJobSpec:75 (log: `logs/repair-01-waveA-check.txt`). They broke because P4-14 replaced the undeclared `&mdash;` in the synthetic sample, so `GarciaB20` now parses.
  - Core, keys and integrationTests passed.
  - The orchestrator routed the three tests to hadoop-engineer in Wave B (P4-14: an undeclared entity is tested with a labelled hadoop fixture).
- **J01 label fallback.** Wave B kept a fallback to the run snapshot (`requireLabels=false`) for programmatic J01 runs only, because `tests/**` AdvSupport.params passes no `dblp` label. Every command-line path fails closed.
  - P4-3 says "no fallback". The orchestrator routes the AdvSupport label to test-engineer in Wave C.
  - The fallback is then removed by hadoop-engineer at the start of Wave D, before the runs.
- **Diff baseline.** Phase 4 is uncommitted, so `git diff` against HEAD shows the whole phase. The `diff-*-repair-01.patch` files are therefore repair-only diffs. Each one is made with `git diff --no-index` between a pre-repair snapshot of the non-ignored sources and the current files.
  - The snapshot was taken by the orchestrator before Wave A, in the session scratchpad. That is why the patch headers carry the scratchpad path.
- **Wave D.** Recorded here for the human gate.
  - **Label fallback removed.** The J01 fallback is gone (P4-3), and every J01 and J02 run without a label refuses. One item is left over:
    - `JobParams.requireLabels` stays as a `@deprecated` no-op field, because `tests/adversarial/AdvSupport.scala:137` still calls `.copy(requireLabels = true)`;
    - the cleanup is two small steps: test-engineer drops that call, then hadoop-engineer deletes the field;
    - the orchestrator has not routed it. It is left for the human to schedule.
  - **README cites "P4-20" (corrected).** An earlier version of this note said the README cites a P4-20 that does not exist. That was wrong. The human added P4-20 to decisions.md (lines 98-99, file time 09:22 on 2026-11-12, during Wave B), and it matches the "conflict first" answer above. The README citation is valid.
  - **Tier-small smoke run (P4-15).** It stopped at the 60-minute limit during J09.
    - J01 to J05 took 4 min 20 s. J06 took 30 min 49 s, writing 15,894,873 candidates (about 1.5 GB gzip) on the LocalJobRunner.
    - Every count checked against the dataset report matches: works, teams over 50, largest team, pairs and oversize pairs.
    - Whether the J06 candidate volume or J09 needs follow-up is a human decision.
- **Reported deviations (P4-16 style).** All writes stayed inside the writer's own paths:
  - dataset-engineer: a `python3 -B -` heredoc rewrote part of `datasets/dataset-manifest.yaml`;
  - hadoop-engineer: one `sed -i` on its own test file `ExactIdentifierSpec.scala`, and one `cp` of the pinned DTD into its resource. The `cp` was the fallback the work order permitted.

  The `heredoc` and the `sed -i` break the P3-18 rule that source files change only through Write or Edit. They are listed for the human gate.
