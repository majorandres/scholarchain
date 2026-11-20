# Phase 06 — Human decisions at the gate (2026-11-19)

These rule on the wave-4 review (`review-report.md`, verdict REQUEST_CHANGES) and on the orchestrator's open questions. The repair work order is `repair-01-prompt.md`.

## P6-01 — Repair before the gate, do not accept as is
Findings 2, 3 and 4 are fixed in one repair round. They touch the spark-analytics deliverable directly: consistent metrics, the S2 scopes, and the CLAUDE.md rule against hardcoded algorithm parameters. The round is small (no new job), so it costs a few hours, not a day.

## P6-02 — Finding 1 (Neptune edge array) goes to Phase 7
The `supportingWorkIds:String[]` edge column is replaced in Phase 7 decision L6 (a `;`-joined string of the first k IDs, plus `supportingWorkCount` and `evidencePointer`). Phase 6 does not touch the export, and RunSpec keeps its current assertion until Phase 7 changes it. The human gate lists this as a known defect handed to Phase 7. Nothing is loaded into Neptune before Phase 7.

## P6-03 — Oversize teams: keep the cut-off, label it everywhere
- Policy: `maxTeamSize = 50` stays. A work with more than 50 authors makes no coauthor pairs. One 1,000-author paper alone would add about 500,000 edges and would dominate every graph measure.
- So C_r, W_r and every graph measure (components, LPA, bridges, k-core, paths) exclude such works, as now. T_r, A_r and M_r keep counting them, because they describe the researcher's own works, not the coauthor graph.
- The inconsistency becomes explicit:
  - every metrics row gets `oversizeWorkCount`, the number of the researcher's works in that window whose team size exceeds `maxTeamSize`;
  - when it is above 0, the summary text says how many works were left out of the coauthor counts and why;
  - the run manifest `methods` states the rule;
  - job 4 adds a counter of singletons whose only works in the window are oversize, so the 2,402 singletons can be split;
  - a fixture test covers a researcher whose works are all oversize, and one with mixed works.

## P6-04 — Communities get the resolved-only scope (S2)
LPA runs a second time on the resolved-only subgraph of each window, with the same `maxSteps` and tie-break, the same way ComponentsJob already does both scopes. The community output gains a `scope` column (`all`, `resolved`), and the counters become `job6.communities[window=…,scope=…]`. Bridges, participation coefficient and summaries stay on scope `all`, and say so. The post-hoc "fully resolved communities" figure in the wave-3 report is not used as the S2 measure.

## P6-05 — Algorithm parameters move to configuration
domain-engineer adds these keys under `scholarchain.spark`, with validation and ConfigSpec cases. The defaults equal the values the real runs used, except the pool (P6-06):

| Key | Default | Validation |
|---|---|---|
| `diameter.percentile` | 0.9 | 0 < p ≤ 1 |
| `paths.maxHops` | 20 | ≥ 1 |
| `summaries.listSize` | 3 | ≥ 1 |
| `checkpointInterval` | 5 | ≥ 1 |
| `benchmark.poolSize` | 64 | ≥ 2, and poolSize·(poolSize−1)/2 ≥ pairCount |

spark-engineer reads them and removes the Scala defaults in `JobParams`, `SparkSupport.PregelCheckpointInterval` and `PathsJob.poolSize`. Existing CLI flags may stay as overrides. Every value is hashed into the run ID, as now. domain-engineer also fixes finding 13: LPA uses DataFrame joins, not Pregel.

## P6-06 — Benchmark pool of 64, not 17 (finding 10)
The pool formula drew the 50 benchmark pairs from at most 17 researchers. The pool becomes `benchmark.poolSize = 64`, the same count as the diameter sample, which the real runs already showed is affordable. The pool remains the first nodes of the largest component by sha256, and the 50 pairs are still the smallest pair hashes, as S5 says. A manifest counter records how many distinct researchers the pairs touch.

## P6-07 — Minor findings
- **Fixed in the repair:**
  - 5: an allow-list of the accepting `matchPath` values, so an unknown path fails closed;
  - 6: one reject row per author-paper row (reason `MENTION_AND_WORK_NOT_IN_ER` when both are missing);
  - 8: the limits in manifest `methods`;
  - 9: the dataset snapshot in the run manifest;
  - 11: fixture cases for the five untested reject reasons, and an LPA test that runs under two different partition counts;
  - 12: a cross-file vertex-ID invariant;
  - 13: see P6-05.
- **Deferred, recorded:**
  - 7: the 3,966 `RESEARCHER_NODE_MISSING` affiliation rows mix "not in the graph" with "present under another canonical ID". They are counted and not silent. The report states the limit. Mapping ORCID and homepage subjects through ER would change how the entity-resolution output is used, which A8 rules out this late.
  - 15: a wording error in the wave-3 report. The participation coefficient is null for 2,402 researchers (the singletons). 238,686 is the non-null count. This record is the correction.

## P6-08 — Choices accepted
- **Neptune labels:** the export uses core's names (`AUTHORED_BY`, `COAUTHOR`). This holds for Phase 6. Phase 7 L6 adds `graphLabel` and the final label names.
- **Summary ID prefix:** `sc-summary` is defined in Spark. Phase 6 summaries are evidence only. Phase 7 L9 and Phase 8 define the semantic-unit keys.
- **Wave-0 defaults confirmed for Phase 6:**
  - summary split 4000/500/500/5000 (Phase 7 changes it to `work = 4000, topicInstitution = 1000`);
  - LPA `maxSteps = 10`;
  - diameter sample 64 with seed 441.
  The "PROVISIONAL" comment in `scholarchain-defaults.conf` is removed.
- **LPA non-convergence:** synchronous LPA does not guarantee convergence. At most 512 of 241,088 researchers (about 0.2%) were still changing at step 10. Communities are reported as the state after `maxSteps`, with the change count, as now.

## P6-09 — Process deviations, recorded
- spark-engineer edited one import line of its own `Pipeline.scala` with `sed -i` (finding 14). It was disclosed, stayed inside its fence, and had no effect. The repair order restates the Write-or-Edit rule.
- spark-engineer stopped a hung test process that its own run had started. Stopping a process the agent itself started is accepted. Any other process stays the human's call.
- domain-engineer's denied python edit attempt changed nothing.

No constitutional change follows from these.

## P6-10 — One more real run after the repair, not two
Two identical runs (r1 = r2 in 32 of 32 tables) already show determinism, and the repair keeps the deterministic tie-breaks. One run, r3, on the same inputs gives the post-repair real-data evidence.
- **Changes expected on purpose:** the run ID (the configuration is hashed in), the new columns and scope, the benchmark pairs, and the manifest.
- **Everything else must match r2.** Any other difference is traced, not fixed.

## P6-11 — Environment notes
- The run manifests record commit `eba7e8b`. The Phase 12 commit landed during wave 3 and touched no Phase 6 file, so the code that ran is the Phase 6 working tree on top of `eba7e8b`.
- sbt needs `XDG_RUNTIME_DIR=/tmp/claude-1001/x` inside the agent sandbox, which denies `/run/user/1001`. This affects the sandbox only, not a fresh clone.
- The EMR run stays deferred, as S11 planned. It happens in Phase 13 on the approved real-DBLP runs (instructor conditions A1, A2).
- K-core takes about 33 of 55 minutes per local run (438 rounds). This feeds the Phase 13 EMR time and cost estimate.

## P6-12 — Cleanup (human)
The aborted attempts `modules/spark/target/w3-run1/` and `w3-final1/` and their logs are deleted by the human before r3. `w3-r1/` and `w3-r2/` stay until the gate is closed.

# Decisions after the repair-01 re-review (2026-11-20)

These rule on `review-report-repair-01.md` (REQUEST_CHANGES on N1). The work order is `repair-02-prompt.md`.

## P6-13 — N1 is repaired, using the rule Hadoop applied
The oversize label has to describe what actually happened, because the summary text that goes to S3 Vectors states it as a fact.
- **The rule:** a canonical work counts as oversize in Spark only when **every one of its source works** had a team larger than the cap. A source work's team size is its count of distinct author positions in the author-papers input, which is what J07 and J08 apply the cap to.
- **A known limit:** the J09 manifest does not record the cap J08 used. Spark keeps reading `hadoop.maxTeamSize`, and the manifest `methods`, the README and the report state that the two must agree.
- **New invariant:** zero researchers whose works in a window are all oversize while C_r > 0.
- **Merged-work fixture:**
  - one canonical work from two source versions, each with 50 or fewer authors but more than 50 distinct researchers together, which is not oversize;
  - one whose source versions all exceed the cap, which is oversize.

  The expected values are written by hand first.
- The summary sentence, `MethodLimits`, and the README change to the per-source rule.

## P6-14 — The minor findings are fixed in the same round
- **N2:** the command-line overrides go through the same bounds as core's configuration. A bad value fails before job 1.
- **N3:** the `checkpointInterval` doc says it controls GraphX Pregel checkpointing in job 4 only, and that jobs 5, 6 and 8 checkpoint every step. domain-engineer also marks `algorithms.community.maxIterations` and `algorithms.bridge.maxPathLength` as not read by Phase 6 Spark, pointing to the `spark.*` keys. Nothing is deleted.
- **N4:** the test checks the checkpoint interval of the session that the main path really builds.
- **N5:** recorded. An agent stops every background task it started before it reports. The report lists any it started.

## P6-15 — One more real run, r4, compared with r3
The graph tables, components, communities, k-core, paths and every invariant from r3 must stay equal. Only these may change:
- the oversize labels and counters;
- the researcher summary texts of the affected rows;
- the methods text;
- the run ID.

Any other difference is traced, not fixed.

## P6-16 — This is the last repair round of Phase 6
If the next review finds only minor issues, each one gets a disposition in `human-gate.md` and the gate passes. Another round happens only for a major finding about a number the pipeline reports.

## P6-17 — Cleanup (human, before r4)
The Spark checkpoints of finished runs are intermediate data. They are deleted for r1, r2 and r3 (about 83 GB each), along with the empty `w3-run2/` and `w3-final2/`. The `out/` and `event-log/` folders of r2 and r3 stay until the gate.
