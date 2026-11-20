STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 06, repair-02, wave S4. Read-only adversarial re-review of:
- the repair-02 diffs against `pre-r2/` (`diff-core-repair-02.patch`, 2 files; `diff-spark-repair-02.patch`, 14 files);
- findings N1 to N5 against P6-13 and P6-14;
- the test-first evidence;
- the r4 acceptance (P6-15, S3 item 4) against r3;
- that nothing outside N1 to N4 changed;
- process, including the N5 rule and the unchanged run ID.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS (reported, not observed):
- I read the log lines myself:
  - `logs/s2-red-1-n1.log`: "Failed: Total 7, Failed 6" (assertion reds at S2OversizeSpec.scala:69, 78, 91, 102 and 132).
  - `logs/s2-red-2-n2-n4.log`: "Failed: Total 10, Failed 9". The N4 red is at S2LaunchSpec.scala:114. This red used the disclosed non-validating skeleton.
  - `logs/s2-green-1-n1.log`: 1 of 17 failed (the components-limit expectation, since corrected).
  - `logs/s2-green-2-n2-n4.log`: "Passed: Total 32".
  - `logs/s2-check.log`: totals 183, 212, 57, 296, 201 and 191, 0 failed.
- `s3-check.log` passed, according to the S3 report and the orchestrator (orchestrator-notes.md:263).
- I did not read or cite `logs/phase-06-repair-02-validation.log`, as instructed.
VALIDATION RESULTS:
- I read both patches in full, and these live files:
  - CanonicalBuilder.scala:100-343
  - Pipeline.scala:570-714
  - RunContext.scala:12-22 and 60-240
  - the summary-ID code in SemanticSummaries.scala
  - Fixture builders (authorPapersOf, pairsOf, assignmentsOf) and MiniFixtures
  - the core validate bounds in Configuration.scala:587-625
  - Hadoop TeamAndPairJobs.scala:142-224 and 470-518, and the GraphCandidateExportJob dataset list
- I recomputed the merged-work fixture by hand from MiniFixtures.mergedWorks. Positions are list indices (Fixture.authorPapersOf), and pairs are made only when the team has at most 3 members (Fixture.pairsOf).
  - M1: two sources of 3 positions each, 5 nodes. Not oversize; 6 pairs.
  - Z1: two sources of 4 positions each, 5 nodes. Oversize.
  - D1: 4 positions, 3 nodes (R12a and R12b are one researcher). Oversize.
  - Rows (P, C, T, A, M, W, os): R01 = (2, 4, 6, 3.0, 4, 4, 1); R02 to R05 = (1, 2, 4, 4.0, 4, 2, 0); R06 to R10 = (1, 0, 4, 4.0, 4, 0, 1); R11 and R12 = (1, 0, 2, 2.0, 2, 0, 1).
  - Counts: 24 rows; 8 rows with oversize works; 7 singletons, all oversize-only.
  - Cap-mismatch case: 3 in each window (R02 to R04 have only X1 and X2).
  - Every value equals S2OversizeSpec.
- Cross-checks I made on the r4 evidence:
  - The collaboration rows that changed per window (hand/oversize-rows-per-window), 1,151 + 421 + 755 = 2,327, equal CompareR3's `rowsOnlyInR2/R3` for `metrics/type=collaboration`.
  - hand/metrics-other-columns-changed shows 0 rows with any other column changed (null-safe `<=>` over every column), and `metricVersion` unchanged.
  - r3 run-manifest line 3 and r4 run-manifest line 3 carry the same `runId`. Line 473 (r3) gives `metricRowsWithOversizeWorks[window=all]` = 4392; line 481 (r4) gives 3524.
ASSUMPTIONS:
- "Unchanged outside N1 to N4" rests on two things: the 14-file patch list I read, and the orchestrator's `diff -rq -x target` (orchestrator-notes.md:285). I did not diff hadoop, entity-resolution, build.sbt, project/ or tests file by file.
- That J09's `_export-manifest.json` does not record J08's cap comes from my repair-01 reading (GraphCandidateExportJob.scala:348-367). I did not re-read it this round.
- I did not recompute SHA256SUMS. The orchestrator reports that `sha256sum -c` passes for 50 entries.
RISKS:
- The J09 export already carries what Hadoop actually did: `mention-teams` with its `oversize` flag, and `coauthor-pair-candidates-oversize` (GraphCandidateExportJob.scala:93, 99-102). A label derived from those would not depend on `hadoop.maxTeamSize` matching J08's cap. P6-13 chose the cap-based rule, so this is a note, not a finding.
- The r4 checkpoints (83 GB at `modules/spark/target/w3-r4/checkpoints`) are waiting for the human's cleanup.
- r3's exact environment was not recorded, so S3 inferred the placeholder set (agent-report-spark-engineer-s3.md:26, 142). The configuration and inputs in the manifests compare equal, so the effect on outputs is nil.
MANUAL ACTION REQUIRED:
- Human: decide F1 (below). The fix is small, but under P6-16 it is a MAJOR finding about reported numbers.
- Human: record dispositions for F2 to F5 in `human-gate.md`.
- Human: delete `w3-r4/checkpoints` when accepted.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The human decides on F1, either a repair by spark-engineer (bump the metric version, and a fresh run or an explicit re-stamping decision) or an explicit disposition. Then the phase-06 human gate.

VERDICT: REQUEST_CHANGES

Is any finding MAJOR under P6-16? **Yes, exactly one: F1.** It concerns reported numbers: `oversizeWorkCount` on 533,910 metrics rows, the `job3.metricRowsWithOversizeWorks` and `job4.singletonsWithOnlyOversizeWorks` counters, and 591 researcher summary texts. Each is now reported under a (run ID, metric version) pair that also identifies different r3 values. N1 itself is fixed. Everything else is MINOR.

PER-FINDING STATUS (N1 to N5)
| # | Status | Evidence |
|---|---|---|
| N1 | **Fixed** | The rule matches Hadoop. J07 keeps one mention per position (TeamAndPairJobs.scala:155-169), sets `size = members.size` (:172), and writes one author-papers row per member (:200-224). J08 caps on `team.members.size > params.maxTeamSize` (:473, 480). Spark counts `countDistinct("position")` per source `workId` over `in.authorPapers`, and labels a canonical work oversize only when every mapped source is over the cap (CanonicalBuilder.scala:325-343). Job 3 uses that flag through a left join on a key that is unique per work, so no row is duplicated (CollaborationMetrics diff hunk at :52-66). The direction is safe: author-papers positions can only be at most J08's team size, so a labelled work never claims an exclusion that did not happen when the caps are equal. The invariant is written for every window and fires on the cap-mismatch fixture. The merged-work fixture is correct by my hand count. The summary sentence, `MethodLimits.OversizeWorks`, `methods.oversizeWorks` (`rule`, `capSource`, `invariant`, `limits`; r4-run-manifest.json:82-86, 116) and README "Identity rules" state the per-source rule and both required limits. On real data, all-oversize researchers with C > 0 went from 338/186/252 to 0/0/0. Residual issues: F2, F3, F5. |
| N2 | **Fixed** | `Main.resolve` (Pipeline.scala:631-660) checks that each flag parses, applies the overrides to a copy of the config, and calls core's `ConfigLoader.validate`, which holds the bounds (Configuration.scala:621-625). `--shuffle-partitions` must be at least 1. `Main.start` throws before `open` is called (:683-693), and `main` calls `start` before any job (:700). There is one test per flag plus a test that no session is built; all were red on the skeleton. NaN and infinity are rejected by core's `0 < p <= 1`. |
| N3 | **Fixed** | Configuration.scala:211-214 and scholarchain-defaults.conf:121-123 are now true: only ComponentsJob (GraphX Pregel) uses the interval, and Paths, Communities and KCore call `Iterative.cp` every step (PathsJob.scala:336, CommunitiesJob.scala:119, KCoreJob.scala:75-84). The legacy `algorithms.*` keys are marked not read (defaults.conf:52-54, Configuration.scala:68-71), and nothing in `modules/spark/src/main` reads them (grep). Nothing was deleted. The gate was the orchestrator's `core/test`, 183 of 183 (reported). |
| N4 | **Fixed, with a residual (F4)** | The shared test session is built by `Main.start` and `Main.openSession` with `--checkpoint-interval 7` (Fixture.scala SparkTest). The test asserts the live SparkContext conf is "7" (S2LaunchSpec, N4 test), and it was red against a literal 5 in `openSession`. It fails on any regression inside `resolve`, `params`, `openSession` or `SparkSupport.session`. It would not fail if `Main.main` stopped calling `start` and `openSession` (F4). |
| N5 | **Met** | The S1 report lists background tasks bd2ly6u9u and bqsluho90, both completed. The S2 report lists bydhj5d0e and eight `tail --pid` helpers, with a final `pgrep` showing none left. The S3 report lists its runs and helpers, and `pgrep -a java/sbt` was empty. The orchestrator confirmed with `pgrep` after S2 and S3 (orchestrator-notes.md:234, 262). |

NEW FINDINGS (ranked, most severe first)
| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| F1 | **MAJOR** | RunContext.scala:15-18 (`SparkVersions.Graph`/`Metric` unchanged); RunContext.scala:157-171 (run ID = inputs + config + version labels, no code identity); SemanticSummaries.scala:51-54 (`summaryId` = type, subject, window, metricVersion) | r3 and r4: same inputs and configuration, different code (P6-13 rule) | (1) Two different values of the same reported numbers carry an identical (run ID, metric version, window): `sc-run:v1:08187dc4…8231`, `spark-metrics-v1`. Examples: `job3.metricRowsWithOversizeWorks[window=all]` is 4392 in r3-run-manifest.json:473 and 3524 in r4-run-manifest.json:481; 2,327 collaboration rows differ only in `oversizeWorkCount` under the same `runId`/`metricVersion`; 591 researcher summaries keep identical `summaryId`s with different text and content hashes. (2) This breaks CLAUDE.md provenance ("the policy or schema version that produced them"; "report every result with its … metric version, and run ID") and the S9 contract that one run ID means equal outputs. (3) Both manifests also record the same `commitSha` eba7e8b, so nothing in either manifest identifies the code that produced it. (4) The output prefix `run=sc-run-v1-08187…` is the same for both. A Phase 7 loader that is idempotent on run ID or summary ID would treat r4 as already loaded, or overwrite r3 silently. The archived `r3-results/` now holds superseded oversize values under the live run ID. (5) The metric definition changed (P6-13), which is what the version label in the run-ID hash exists for, and P6-15 listed the run ID among the expected changes. | spark-engineer (repair: bump `SparkVersions.Metric`, for example to `spark-metrics-v2`, or add a hashed oversize-policy version, plus a test that the run ID changes with it); human (decide whether to rerun for evidence or record r4 as superseded-ID evidence) | Verified (code plus both manifests) |
| F2 | MINOR | CanonicalBuilder.scala:321-343 (source with no author-papers row = team 0; mixed versions not labelled); README.md:149-163; MethodLimits.scala:281-287 (limits 3 and 4) | Real data, r3 → r4 counters: `job4.singletonsWithOnlyOversizeWorks[all,scope=all]` 1485 → 1417; `[2024,scope=all]` 909 → 838; `[all,resolved]` 956 → 950; `[2024,resolved]` 583 → 574 | The graph is identical and labels only decreased. So exactly 68 (all) and 71 (2024) singletons, which have no coauthor at all, lost the all-oversize label: each has a work that is not labelled but gave them no pair. These are the disclosed limits (an over-cap version merged with an under-cap or author-less version) showing up in practice. The limits are stated, but their size on real data is not, and the P6-03 split of singletons is understated by at least these counts. Also, acceptance item 4 ("all-oversize researchers = oversize-only singletons") is logically equivalent to the new invariant (a node with C = 0 is exactly a singleton), so it adds no independent evidence. The behaviour follows the ratified P6-13 rule, so this finding is about disclosure. | spark-engineer (README and report text), human disposition | Verified (manifest counters and hand/all-oversize-researchers-per-window.jsonl) |
| F3 | MINOR | README.md:163 | Spark cap smaller than J08's, where every affected researcher also has a work that is not mislabelled | The README says the invariant "shows it when Spark's cap is the smaller one". It fires only when some researcher has every window work mislabelled and C > 0. The cap-mismatch fixture passes because R02 to R04 happen to have only X1 and X2. MethodLimits.scala:13 hedges correctly ("can show it"). The README overstates the detection. | spark-engineer | Verified |
| F4 | MINOR | Pipeline.scala:695-700; Fixture.scala `SparkTest.started`; S2LaunchSpec N4 test | `Main.main` changed to `SparkSupport.session(…, full.spark.checkpointInterval)` without calling `start`/`openSession` | Every test still passes, because the tests call `Main.start` and `Main.openSession` directly. The S2 report's claim (line 118) that "a regression of `main` to a literal or to the configured value fails it" holds only for regressions inside those functions. The risk is small: `main` is a 3-line composition, and the work order allowed this remedy. | spark-engineer | Verified |
| F5 | MINOR | CanonicalBuilder.scala:328-333 (sources = J09 `works` rows joined to `workMap`) against :226-233 (authored edges come from author-papers joined to `workMap`) | A source work that has an ER assignment and author-papers rows but no surviving J09 `works` row (for example, a works line rejected by J09 validation) and was under the cap | That source's pairs exist, but the label ignores it, so the canonical work can be labelled oversize and the summary claims an exclusion that did not happen. The invariant catches this only when it leaves a researcher with all works oversize and C > 0; r4 shows 0, so it is not seen on this data. Taking the sources from `workMap` (or from author-papers `workId`s) would close it. A related, safe-direction case: a rejected J07 author-paper row lowers `countDistinct(position)` below J08's team size, which can only under-label. | spark-engineer | Plausible (the code path is verified; no real-data occurrence is shown) |

FINDINGS BY OWNER
- spark-engineer: F1, F2 (text), F3, F4, F5
- human: decision on F1 under P6-16; dispositions for F2 to F5

R4 ACCEPTANCE, ITEM BY ITEM (P6-15, S3 item 4)
1. **All invariants are 0, including the new N1 invariant: met.** 33 keys, `allInvariantsHold` true. The 3 new `job3.allOversizeWorksWithCoauthors[window=…]` keys are 0 (r4-run-manifest.json:783-785; manifest-keys.json shows 30 equal plus 3 new, all 0). See F2: this invariant cannot see under-labelling.
2. **Every graph table, components, communities (both scopes), k-core and paths equal r3: met.** CompareR3 reports 30 of 32 equal, 0 not comparable. Both runs have the same schemas, so no projection or scope filter applied, and resolved-scope rows were compared in full. R4Hand also shows 0 resolved-scope differences in all four community tables (432,549 membership rows each). Bridge, kcore, temporal-comparison, path-evidence, Neptune CSV, nodes and edges are equal.
3. **The only differences are oversize labels and counters, affected summaries, methods text and run ID: met.**
   - `metrics/type=collaboration`: 2,327 rows differ, all only in `oversizeWorkCount` (0 rows with another column changed). Every change is a decrease.
   - `semantic-summaries/researcher`: 591 differ, all at or after the oversize sentence (0 differ before it): 189 dropped and 402 reworded. Rank and hash are consistent.
   - Counters: 7 changed, all job3/job4 oversize keys, plus 3 new. Ratios, inputs and configuration are equal.
   - The run ID did not change. P6-15 allows that ("may change"), but see F1.
   - One small inconsistency: the S3 report (line 129) says the configuration's `checkpointDir` differs, but manifest-keys.json shows configuration 18 of 18 equal. The difference is in `methods` and `outputs` paths. No effect.
4. **All-oversize researchers equal the oversize-only singleton counter in every window: met** (1,417, 957 and 838; hand/all-oversize-researchers-per-window.jsonl against the counters). As noted in F2, this is the same check as item 1, not independent evidence.

Could the comparison and hand tools hide a real difference? I judge no, for the items checked:
- CompareR3 compares whole rows, with only run-ID tokens masked. The run IDs are equal anyway, so the mask hides nothing here. Its 2,327 and 591 match R4Hand's independent per-column and per-text counts.
- R4Hand uses null-safe `<=>` over every metrics column, and anti-joins on summary subjects.
- The summary trace strips text from " Works with more than" to the end, so a change after that point would be hidden. The tail is the oversize sentence by construction, and the change was expected there.
- Gaps: `methods` and `outputs` are not machine-compared (checked by hand in S3). The internal `workOversize` table is not written, so it is not compared.

SCOPE AND PROCESS
- Unchanged areas: the spark patch touches only the 14 listed files, and the core patch only comments in 2 files. The main-code changes are CanonicalBuilder (`workOversize` added, not output), CollaborationMetrics (oversize source and invariant), ComponentsJob (comment), MethodLimits, Pipeline (seal, methods, Main), RunContext (doc plus `extra`) and SemanticSummaries (sentence). There is no graph, component, community, k-core, path or Neptune export logic change, which r4's table equality confirms. For hadoop, entity-resolution, build.sbt, project/, tests and CLAUDE.md I rely on the orchestrator's `diff -rq` (assumption above).
- Test-first: N1, N2 and N4 each have assertion reds. The N2/N4 red depended on a temporary non-validating skeleton (disclosed); the valid-override test was green on it, as expected. Changed existing expectations are limited to the R2OversizeSpec sentence strings, which the rule change requires.
- Disclosed deviations, none material:
  - S2 used bash `grep`/`sed -n`, stating that the Grep tool was unavailable, plus a no-op `python3` heredoc.
  - S3 used `python3 -I` reads and redirects into `target/`, and hit two guard blocks it did not work around.
  - S1's first check reported a sparkAnalytics scalafmt complaint that did not recur. modules/spark was unchanged by S1, according to the orchestrator. It is unexplained but has no effect.

Relevant files:
- /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/RunContext.scala
- /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/CanonicalBuilder.scala
- /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/CollaborationMetrics.scala
- /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/SemanticSummaries.scala
- /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/Pipeline.scala
- /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/MethodLimits.scala
- /home/majorandres/scholarchain/modules/spark/README.md
- /home/majorandres/scholarchain/modules/spark/src/test/scala/org/scholarchain/spark/S2OversizeSpec.scala
- /home/majorandres/scholarchain/modules/spark/src/test/scala/org/scholarchain/spark/S2LaunchSpec.scala
- /home/majorandres/scholarchain/modules/spark/src/test/scala/org/scholarchain/spark/Fixture.scala
- /home/majorandres/scholarchain/modules/spark/src/test/scala/org/scholarchain/spark/MiniFixtures.scala
- /home/majorandres/scholarchain/modules/spark/src/test/scala/org/scholarchain/spark/R4Tools.scala
- /home/majorandres/scholarchain/modules/hadoop/src/main/scala/org/scholarchain/hadoop/TeamAndPairJobs.scala
- /home/majorandres/scholarchain/docs/agent-runs/phase-06/r3-results/r3-run-manifest.json
- /home/majorandres/scholarchain/docs/agent-runs/phase-06/r4-results/r4-run-manifest.json
- /home/majorandres/scholarchain/docs/agent-runs/phase-06/r4-results/comparison-r3-vs-r4.json
- /home/majorandres/scholarchain/docs/agent-runs/phase-06/r4-results/hand/all-oversize-researchers-per-window.jsonl
- /home/majorandres/scholarchain/modules/spark/README.md
