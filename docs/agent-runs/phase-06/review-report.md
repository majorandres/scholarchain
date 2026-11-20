STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 06, wave 4. A read-only adversarial review of the whole Phase 6 change against HEAD eba7e8b. Scope: modules/spark/** (src, README), build.sbt and project/Dependencies.scala, and the four core configuration files. Work order: /home/majorandres/scholarchain/docs/agent-runs/phase-06/prompt.md.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: Reported, not observed. /home/majorandres/scholarchain/docs/agent-runs/phase-06/logs/w4-check.txt lines 3582-4002 show:
- Passed totals 179, 212, 57, 237, 201 and 191, with 0 failed and 0 errors.
- "Test marker updated after 9 passing test tasks".
I read the log. I did not run anything.
VALIDATION RESULTS:
- I read every main and test file in modules/spark/src, the README, the core diff, the build diff, all five agent reports, the orchestrator notes, the run manifest, the comparison file and the query outputs.
- I recomputed the fixture values by hand from Fixture.scala and found no mismatch. Details are in the "Checklist" section.
- Driver safety holds. Every collect, head and broadcast in src/main is bounded (list below).
- Version compatibility holds:
  - sparkAnalytics is Scala 2.12.18 (build.sbt:127). It uses spark-sql and spark-graphx `%%` at Versions.spark 3.5.8, both Provided (Dependencies.scala:60-63).
  - The core additions are plain case classes and companion objects, so they stay inside the Scala 2/3 common subset.
- Every Phase 6 file is inside its author's fence. The build-engineer diff adds a structural entry, not version values only, which R2 allows.
ASSUMPTIONS:
- The Neptune rule "edge properties are always single, with no arrays" is from the human's Phase 7 work order. That work order says it was fetched from AWS bulk-load-tutorial-format-gremlin.html on 2026-11-19 (/home/majorandres/scholarchain/docs/agent-runs/phase-07/prompt.md:100 and :195-198). I could not fetch the AWS page myself.
- I took the real-data numbers from the wave-3 evidence files. I did not query the Parquet output.
RISKS:
- The event logs are about 3.4 GB per run, and the aborted attempts left about 2 GB each, all under modules/spark/target. Cleanup is a human action.
- K-core takes about 33 of the 55 minutes per run (438 rounds). This is a cost risk for the deferred EMR run.
- Label propagation did not converge in any window. The community and bridge values are the state after maxSteps. This is documented.
MANUAL ACTION REQUIRED: The human decides findings 2 and 4 (policy and configuration source), and may treat finding 1 as carried into phase-07 L6, which already plans that fix.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Route the findings below to their owners through the orchestrator, then run `sbt check` and a new code-reviewer pass. Or the human records an explicit disposition for each major finding at the phase-06 human gate.

VERDICT: REQUEST_CHANGES

FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MAJOR (blocking) | modules/spark/src/main/scala/org/scholarchain/spark/Exports.scala:94; README.md:315-322; RunSpec.scala:318-326 | Any COAUTHOR edge row. The header declares `supportingWorkIds:String[]` on an edge file. | S8: the Neptune bulk loader takes only single-valued edge properties with no arrays, so `neptune/edges/coauthor` (1,270,406 + 566,597 + 763,501 rows on real data) will not load as written. The README says the export follows the Gremlin format. RunSpec asserts the array form, so the test encodes the defect. phase-07 L6 already lists this as "Defect in the Phase 6 export". | spark-engineer | Verified (code path, plus the human's phase-07 note of the AWS rule) |
| 2 | MAJOR (blocking) | CollaborationMetrics.scala:37-51 vs 62-72; Inputs.scala:196-199; scholarchain-defaults.conf:77 (`maxTeamSize = 50`); SemanticSummaries.scala:175-180 | A researcher whose works are all oversize teams. On real data A_r max = 449 (distributions.jsonl:10), so such rows exist. They get P=1, T=449, M=449, C=0, W=0, coreness 0, a singleton component and a null PC. Philip S. Yu's summary has M_r=70 > 50, so that work is missing from his C_r=673 and W_r. | T_r, A_r and M_r include oversize works, but C_r, W_r, components, singletons, LPA, bridges, k-core and paths exclude them. Rows and summary text state "Distinct coauthors: N" with no per-row flag or caveat, and M_r p99 = 85 (> 50) in `all`. So at least about 1% of nodes carry internally inconsistent, unlabeled facts that go to DynamoDB and S3 Vectors, and job4's singleton count (2,402) is biased. Only the README "Limits" and the global `includeOversizePairs=false` record it. The fixture's "oversize" pair (R01-R06 on W01, with R06 not a W01 author) does not exercise this case. | spark-engineer (labelling, a per-row `oversizeWorkCount` or flag, summary text, manifest `methods`, fixture test); the policy itself is a human decision | Verified |
| 3 | MAJOR (blocking) | CommunitiesJob.scala:146-232 (no scope dimension); README.md:118 | Any run. S2 requires community counts "over all nodes and over resolved nodes only". | Components have both scopes (ComponentsJob.scala:33-35, 87-90). Communities are computed and reported over all nodes only: the manifest counters have `job6.communities[window=…]` only. With 51,427 unresolved nodes (21%), the resolved-only community count S2 asks for is missing. The wave-3 report's "fully resolved communities" is a post-hoc query, a different measure, and not a pipeline output. The README presents the choice as following S2. It does not flag it as a deviation. | spark-engineer | Verified |
| 4 | MAJOR (blocking) | RunContext.scala:39-44 (`effectiveDiameterPercentile = 0.9`, `maxPathHops = 20`, `summaryListSize = 3`); Pipeline.scala:513-523; RunContext.scala:199 (`PregelCheckpointInterval = "5"`); PathsJob.scala:187 (pool formula constants) | A run with no CLI flags uses Scala-literal algorithm parameters. | Breaks the CLAUDE.md architecture invariant "No hardcoded … thresholds … or algorithm parameters. Use versioned configuration plus environment variables." CLI flags are neither of those. The values are hashed into the run ID, so reproducibility holds. The agent's reason was "core is not mine" (w2 assumption 5). Under the one-owner rule it should have returned BLOCKED-ON domain-engineer rather than hardcode them. | domain-engineer (add keys under `scholarchain.spark`); spark-engineer (read them) | Verified |
| 5 | MINOR | CanonicalBuilder.scala:40-42, 87 | A mention whose `matchPath` is a string outside the three no-link values (an unknown or future path). | The resolved test is a deny-list, so an unknown path counts as resolved and merges into `canonicalId`. This fails open against S2's "never merged". An allow-list of the four accepting paths would fail closed. | spark-engineer | Verified (code); no real-data impact seen |
| 6 | MINOR | CanonicalBuilder.scala:207-224 | An author-paper row whose mention and work both lack an ER assignment. | The row is written twice to rejects (MENTION_NOT_IN_ER and WORK_NOT_IN_ER), so `rejects.total` over-counts. Nothing is lost. | spark-engineer | Verified |
| 7 | MINOR | CanonicalBuilder.scala:412-427; hadoop DblpMapping.scala:366; SourceNormalizers.scala:633 | An affiliation whose subject is an ORCID or dblp-homepage record ID while the researcher's cluster has another E7 canonical ID. | Non-mention subjects are used verbatim as node IDs and never mapped through ER. So RESEARCHER_NODE_MISSING (3,966 on real data) mixes "researcher not in the graph" with "researcher present under another canonical ID". The rows are counted, not silent, but the split is unknown. | spark-engineer | Plausible (the mechanism is verified; the split of the 3,966 is not) |
| 8 | MINOR | Pipeline.scala:324-377 | The run manifest `methods`. | The parameters are recorded. The limits are mostly not: there are no bridge definitions or LPA dependency, no PC small-degree bias, no k-core clique and oversize limits, no path lower-bound or largest-component-only notes, and no oversize exclusion. The README has all of them, and the manifest points to it. | spark-engineer | Verified |
| 9 | MINOR | Inputs.scala:222-238; run1-run-manifest.json:22-31 | Any run. | The run manifest has no dataset-snapshot field. The export manifest's `snapshot` is read but discarded, and the snapshot appears only inside the `j09Dir` path. CLAUDE.md requires the snapshot in the run manifest. | spark-engineer | Verified |
| 10 | MINOR | PathsJob.scala:235-247; README.md:125-131 | Real run: the 50 benchmark pairs come from a pool of at most 17 nodes (13 distinct roots). | S5 says "50 pairs by sha256 of the pair inside the largest component". The pool pre-selection is a documented, scalable refinement, but it concentrates the benchmark on very few researchers. The human should accept it explicitly. | spark-engineer | Verified |
| 11 | MINOR | Wave1Spec.scala:136-145; Wave2Spec.scala:244-264 | Tests that would pass on broken behaviour. | The reject reasons WORK_NODE_MISSING, PAIR_WORK_NOT_IN_ER, PAIR_WORK_NODE_MISSING, works/WORK_NOT_IN_ER and affiliations/RESEARCHER_NODE_MISSING have no fixture case. That last reason is the only one seen on real data. The LPA determinism test runs twice in one session with the same partitioning, so partition independence is argued, not tested. | spark-engineer | Verified |
| 12 | MINOR | Pipeline.scala:249-253 | A researcher `~id` equal to a work `~id`. | The duplicate-ID invariant is per file, not across vertex files. Neptune vertex IDs are global. The risk is low given the ID prefixes. | spark-engineer | Plausible |
| 13 | MINOR | Configuration.scala (diff-core.patch:107) | Documentation. | "labelPropagationMaxSteps: Pregel steps", but LPA is DataFrame joins, not Pregel. | domain-engineer | Verified |
| 14 | MINOR (process) | agent-report-spark-engineer-w2.md:34 | One `sed -i` on its own Pipeline.scala (one import line). | Breaks the "Write or Edit only" rule. Impact is nil: it was inside the fence, scalafmt reformatted the file, and later gates passed (reported). domain-engineer's denied python edit attempt was also disclosed, and nothing changed through it. | spark-engineer | Verified (disclosed) |
| 15 | MINOR | agent-report-spark-engineer-w3.md:148 | Evidence text. | It says PC is null "for n = 238,686". That number is the non-null count. The nulls are 2,402, which equals the singleton count (distributions.jsonl:22). | spark-engineer | Verified |

FINDINGS BY OWNER
- spark-engineer: 1, 2, 3, 4 (reader side), 5, 6, 7, 8, 9, 10, 11, 12, 14, 15
- domain-engineer: 4 (configuration keys), 13
- human: the policy decision in 2 and the disposition of 1 (phase-07 L6), 3 and 4

Checklist results (passed items, with evidence)
- **Fixture values recomputed by hand from Fixture.scala:1-120. All match.**
  - Job 1: mentions per node; total of 25 mentions.
  - Team sizes: W03=2 and W08=2.
  - 21 authored edges and 5 rejects.
  - Job 2: 17 pairs read, 1 self-pair, 15 kept, 2 duplicate rows, 13 distinct (pair, work) rows. Edges per window 11, 7 and 5.
  - Job 3: P, C, T, A, M and W for all 29 rows; the C sum is 22 and the W sum is 24.
  - Components: all windows and both scopes, including the 2024 tie that reports R04.
  - LPA on G2: 7 changes in step 1, converged at step 3. On the fixture: steps 5, 3 and 3, traced step by step.
  - K-core: G2 gives 3, 2, 1 and 0. The fixture gives 2 for the triangles, 1 for the chains and 0 for R11.
  - Paths: G2 hop counts 11, 7, 7 and 3; 58 steps; histogram 22, 14, 14, 6; average 29/14; effective diameter 4. The fixture gives 6, 4, 3 and 2; 31 steps; average 31/15.
  - Participation coefficient: A4 = 0.375 and B1 = 4/9.
  - Comparison totals: 2, 12 and 8.
  - Summary ranks R10 = 9 and R11 = 13. The "(+3 more)" expectation (corrected after the code ran, and disclosed) is right by hand.
- **S2 identity.** Unresolved mentions keep their mention ID (CanonicalBuilder.scala:89-92). Self-pairs are dropped and counted (CoauthorGraphBuilder.scala:117-119). Pair order is canonical (lines 120-125) and checked by an invariant (lines 194-197).
- **No silent drops.** Every left join feeds an explicit reject, and `Rejects.split` partitions exhaustively. The later inner joins only meet keys that `split` or the node-set construction already guaranteed.
- **Window rule.** Publication year, inclusive range; a null year is in no window and is counted (CoauthorGraphBuilder.scala:41-45).
- **S9 run ID.** Derived from no clock and no path (RunContext.scala:120-134). The two real runs were equal in 32 of 32 tables (comparison-run1-vs-run2.json:6, 15-16).
- **LPA tie-break.** `min(struct(-votes, label))` is order-independent (CommunitiesJob.scala:106).
- **K-core after the wave-3 changes.** Correct peeling: restricting `dir` to active-to-active edges is exact, and `coalesce` changes partitions only (KCoreJob.scala:42-92).
- **BFS.** The parent is the smallest previous-hop neighbour. Path rebuild and the exhausted flag are correct (PathsJob.scala:70-104, 321-345).
- **S7 summaries.** Bounds are enforced by configuration validation and invariants. The text uses only computed fields and source records.
- **Load manifest.** Covers Neptune, DynamoDB, S3 Vectors and S3, with path, rows, schema version and keys, plus `missingTables`.
- **Driver safety.** Every collect is per window, per reason, per status, per coreness value, or a hop histogram bounded by maxPathHops. The `head()` calls return one row. The broadcasts are the window table and the configured-size sample. There is no toLocalIterator and no driver-side graph. The pair cross join is over at most 17 nodes.
- **Plausibility of the wave-3 numbers.**
  - 0 self-pairs follows from ER's `same_source_work` cannot-link (entity-resolution Clusterer.scala:94-97), because J08 pairs come from single source works. `pairs.read == keptBeforeDeduplication` and there are no pair rejects, so no mapping loss is hidden.
  - Non-convergence of LPA is plausible for synchronous LPA and is reported.
  - The 3,966 rejects: see finding 7.
  - Equal runs follow from the deterministic tie-breaks.
- **No secrets.** The SCHOLARCHAIN_SPARK_* names follow core's convention, and the README lists variable names only.
