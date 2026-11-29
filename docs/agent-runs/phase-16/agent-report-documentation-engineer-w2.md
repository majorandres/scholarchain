STATUS: COMPLETE
OWNER: documentation-engineer
WORK ORDER: phase-16 Wave 2. Write docs/evaluation.md (decision Y10) from the frozen Phase 16 raw outputs.
FILES CREATED:
- docs/evaluation.md
FILES MODIFIED: none
COMMANDS RUN: (read-only inspection, link check, number check, output scan; details below)
TEST RESULTS:
- Link check: 149 links in total. 130 file links all resolve, including 6 embedded PNGs. 19 in-page anchor links all resolve. 0 bad links.
- Number check: 64 checks across all seven groups. For 62, the exact string in the document equals the rounded raw value. The other 2 compare descriptive text (repair rounds for phase 07; the not-derived count ids); I verified them by hand against the CSVs. 0 mismatches. The checked items, each as measure id (raw file), are listed under "Number check list" below.
VALIDATION RESULTS:
- Freeze verified first: `sha256sum -c --quiet SHA256SUMS` gave rc=0. `sha256sum SHA256SUMS` gave b7caaad4d0869ff4b90a921571730df7be32137fa10160930f5958c4b0ec71fa. `SHA256SUMS` has 88 lines and `INPUTS.sha256` has 1,814. I re-ran the check at the end: rc=0, so the frozen folder is unchanged.
- Output scan of docs/evaluation.md: 12-digit numbers 0; email patterns 0 (the only `@` is "recall@K", 16 times); `/home/` 0; `/tmp/` 0; AKIA 0; key-shaped `sk-` 0; the key variable names ANTHROPIC_API_KEY and VOYAGE_API_KEY 0.
- git status: only docs/evaluation.md is new from me. The other untracked paths (experiments/evaluation/, experiments/results/phase-16/) were already untracked.
- H-7 was not needed. The write succeeded.
ASSUMPTIONS:
- Section numbers: groups 1 to 7 are sections 2 to 8, Missing data is section 9, Threats to validity is section 10, the source index is section 11. The headings are named as the brief asked.
- Raw files that disagree with the brief or with the orchestrator notes were followed. See RISKS.
- The 50k run's raw scope says "about 56k works". The document says so.
RISKS:
1. The raw files differ from the orchestrator notes in a few places. The document follows the raw files:
   - The 06-s3-prefix-sizes differences show 7 Hadoop prefixes differing (j01, j03, j04, j05, j07, j08, j09) plus `resolved/er-resolve` and the graph prefixes. C-7 said "all 8 Hadoop job prefixes".
   - The graph total object count also differs (3,787 against 3,803), not only `graph/communities`.
   - The document has the full 18-row table.
2. An inconsistency inside the group 6 raw file. The script's note says every phase 00 to 15 had at least one repair round, but the human-supplied value for phase 14 is 0. I reported both and did not resolve it.
3. The validation log's own sha256, observed now, is a80ab3bb... (the orchestrator appended section 2 after the first hash). The document cites only the full sbt log's sha256 10c94065...64bc5, copied from the log. If the log changes again, nothing in the document depends on its own hash.
4. Review of the document (Y11, Wave 3) has not happened. The document says so in 1.4.
5. I did not replay `regenerate.py` or `sbt`. The document labels them "not replayed by documentation-engineer" and cites the validation log.
6. No billed number appears. A clearly marked placeholder is in the cost table of 6.2 and in 9.1 and 9.3. The A10 threat cites the Phase 15 gate and final report by line and gives no dollar figure.
7. Guard blocks, none worked around. Each was rerun in the guard's documented form, writing scripts with the Write tool:
   - W4, a heredoc script write to the scratch folder (twice).
   - K2, a Python one-liner containing `set(` (known false block X-06-5).
   - X1, an `awk` field with `$` (known false block).
MANUAL ACTION REQUIRED: The human adds the billed cost totals at the gate (H-5), replacing the placeholder lines in docs/evaluation.md. documentation-engineer owns that file, so route it back for the edit.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Wave 3, code-reviewer, check every number in docs/evaluation.md against the raw files (Y11).

Replayed commands (observed):
- `cd experiments/results/phase-16 && sha256sum -c --quiet SHA256SUMS` -> rc=0, no output (twice, start and end).
- `sha256sum SHA256SUMS` -> b7caaad4d0869ff4b90a921571730df7be32137fa10160930f5958c4b0ec71fa.
- `wc -l SHA256SUMS INPUTS.sha256` -> 88 and 1,814.
- `sha256sum docs/agent-runs/phase-16/logs/phase-16-validation.log` -> a80ab3bbc0ebb01629e4ecdfc1f7ac4ade7da64ba74c198805d0e9add9ae81f7 (see RISKS 3).
- Python helper scripts in the scratch folder `/tmp/claude-1001/p16-w2/`: the link check, number check and output scan above, plus read-only summaries of the frozen JSON and CSV files. No frozen file was written.

Not replayed (document labels them; evidence source):
- `python3 -B experiments/evaluation/regenerate.py <label> --against sha256sums`: docs/agent-runs/phase-16/logs/phase-16-validation.log section 2. Post-freeze ALL EQUAL, 86 of 86. Pre-freeze runs: 80 of 80, 85 of 85, 86 of 86.
- `sbt -batch clean check` on the clean checkout: validation log section 1. PASS, exit 0; 2,775 tests, 0 failed, 8 skipped, 1 ignored; contract tests 50 passed, 1 ignored.
- Every AWS-side result: archived Phase 15 evidence only.

Link check: 149 links, 0 broken, 0 bad anchors (script: /tmp/claude-1001/p16-w2/linkcheck.py).

"Not measured" and similar items included (all under 9 Missing data, section 9.1 unless noted):
1. Researcher `exact_id`: precision, recall and F1 undefined.
2. Work `all` and `exact_id`: precision and F1 undefined.
3. Work `deterministic_bibliographic`: all measures undefined.
4. Work `probabilistic` and `llm_adjudicated`: precision, recall and F1 undefined.
5. 50k graph referential integrity, duplicate rate, orphan rate and coauthor-edge support rate: not measured (H-1, C-3; the 50k graph rates beyond the cited B loader verification).
6. Retrieval recall@K for graph-only: not applicable.
7. Retrieval on the 8 G questions: not measured (H-3).
8. Precision at K and nDCG: not measured, no graded labels.
9. OpenSearch: not implemented.
10. Abstention quality (AWS and local-live): not measured.
11. Whole-path graph validity (AWS, local-live) and supporting-publication validity (local-live): not measured, no claims of that kind.
12. C run 1: failed run.
13. F-api attempt 1 recovery: failed run.
14. API scaling delay in D: not observed.
15. D concurrency c100: not measured, not run by decision.
16. D latency of HTTP 200 at c50: not measured.
17. Variability (intervals) for performance and cost: not measured, one run per level.
18. Billed cost total: placeholder, no number (H-5).
19. First-pass acceptance by agent: not derived (needs human judgment).
20. Hook blocks that stopped an unsafe action: not derived.
21. Artifacts rewritten by the human: not derived.
22. Earlier accepted factory figures: not applicable.
23. Clean-checkout and regeneration measures in group 7: "see validation log".
24. Section 9.2: the 75 factory rows "not derived (needs human judgment)" by count id: 1 ×32, 6 ×10, 6b ×16, 7 ×1, 8 ×16.
25. Section 9.3: the rating sheet has 12 answers, not 20 (H-8, 24 h TTL).

Threats to validity included (all under 10 Threats to validity):
- 10.1 (Y10 list), bullets:
  - Gold-set size and selection.
  - Scaled-down runs.
  - One benchmark written by the same project.
  - Two EMR sizes only.
  - The single served graph run.
  - Model nondeterminism on live queries.
  - The reordered-author merge (Phase 11 G2).
- 10.2 (H-6 list), bullets:
  - A10 not met on the strict basis.
  - F-api job-poll 403 flaw (and F-api attempt 1 failed).
  - Dead-letter behaviour not shown.
  - The cold-start abstention.
  - A6's configuration hash cannot match by construction.
- 10.3 Only 12 answers could be rated (H-8).
- 10.4 The ratings (H-11):
  - One rater.
  - Shared scores in the five groups R01/R11, R02/R12, R03/R04/R07/R08, R05/R09/R10 and R06.
  - The 10 Phase 15 items are 4 independent judgements, with the means over items and over groups.
  - Phase 15 is primary and Phase 14 is separate, never pooled (C-6).
- 10.5 Retrieval at ceiling, "close to a name lookup", n=8 T questions (H-14, C-8).
- 10.6 The recall@10 plan correction (H-13, C-1).
- 10.7 Masked values (H-16, C-5): 68 joins inventoried by hand, 34 exposed, 2 affected (g3-02, g4-06) in a table, 0 unhandled, 8 of 8 keys resolve, fallback agrees 2 of 2, no figure changed, W1-A's was not the only one, three CSVs linked, no hash copied.
- 10.8 Reproducibility finding: the two 50k runs differ in S3 sizes (H-15, C-7), with the part-file explanation labelled an unverified guess.
- 10.9 Statistical intervals: Wilson treats units as independent; D at c10 and c50 were not independent.
- 10.10 Repair-round values from the human (05, 14, 15) next to the cross-check disagreements.

Number check list (doc value, raw file, measure id; all matched):
- Group 1 (1-entity-resolution/summary.json): g1.researcher.all.precision 1.000 and Wilson lo 0.912; g1.researcher.all.recall_candidate 0.444; g1.researcher.all.f1 0.615; g1.researcher.llm_adjudicated.recall_candidate 0.025; the F1 bootstrap defined replicates 6,433; g1.researcher.population_unresolved_rate 0.003989; g1.work.llm_abstention_rate 0.283333.
- Group 2 (2-graph/summary.json): g2.orphans.Venue 0.342508; g2.orphans.Institution 0.046603; g2.coauthor_support.negative_control 6.5e-05; g2.aws50k.vertices_loaded 8,306,611; g2.aws50k.edges_loaded 19,796,466; n for g2.referential_integrity.COAUTHORED_WITH 2,600,504.
- Group 3 (3-retrieval/summary.json): g3.recall_at_1.fused.repeat0 Wilson lo 0.676; g3.found_target_rate.fused lo 0.806; g3.fixture.recall_at_1 0.900; g3.crosscheck.06b_T_entities n=192.
- Group 4 (4-answers/summary.json): aws.claim_support_rate.verified 0.940; aws.accuracy.numerical 0.992; aws.claims 1,518; replay.claim_support_rate.verified 0.901; replay.accuracy.numerical 0.893; replay.abstention.precision 0.727 and Wilson lo 0.434; live.claim_support_rate.verified 0.853; aws.e.repeat_agreement 0.896; ratings.phase15.usefulness.mean 3.7; ratings.phase15.usefulness.mean_over_groups 3.25; ratings.phase15.usefulness.stdev 1.703; ratings.phase15.clarity.stdev 0.966; ratings.phase14.clarity.mean 3.0.
- Group 5 (5-performance/summary.json and d-per-level.csv): d.c10.error_rate.non_2xx 0.600; d.c50.error_rate.non_2xx 0.950; d.c50.throughput.completed_per_s 13.665; d.c1.latency.http200.p95 22.855; d.api_cpu_max_percent 22.15; c.scale_in.alarm_low_to_activity_desired0_start_s 360.183; c.scale_out.seed_end_to_alarm_high_s 264.481; f.gateway_outage_s 34.033; f.stop_to_service_steady_state_s 73.677; f.job_poll_403_flaw 844; emr.B4.spark_step_s 842.113; emr.b2_over_b4.spark_ratio 2.335; cost.model_spend.E 0.2026; cost.D.manifest_estimate_usd 1.14; app_429 at c50 = 168; HTTP 202 at c10 = 21.
- Group 6 (6-factory/summary.json, plot-repair-rounds.csv, not-derived.csv): g6.blocked_on_events 46; g6.findings_MAJOR 64; g6.findings_MINOR 288; g6.guard_block_lines_in_reports 35; g6.manual_changes_entries 18; the phase 07 repair row (stated 1, highest repair-NN 4, 8 repair-named reports); the not-derived row counts (1:32, 6:10, 6b:16, 7:1, 8:16, total 75).
- Group 7 (7-reproducibility/summary.json and replay-differences.csv): g7.masked.joins_inventoried 68; g7.masked.joins_exposed 34; g7.masked.occurrences 13,716; g7.masked.hex_adjacent_occurrences 162; g7.replay.environment_leaves_differ 2,856; g7.replay.pipeline_output_leaves_differ 18; the `graph/communities/objects` row 659 against 675; the `hadoop/j09-graph-candidate-export/bytes` row 153662641.

File for the human: /home/majorandres/scholarchain/docs/evaluation.md

---
Orchestrator check (2026-11-29):
- RISKS 1 confirmed against `7-reproducibility/replay-differences.csv` lines 91 to 108 (pair extra/06, 18 rows):
  16 byte-size rows (the graph total, 7 graph sub-prefixes, the 7 Hadoop prefixes j01, j03, j04, j05, j07, j08 and
  j09, and `resolved/er-resolve`) and 2 object-count rows (the graph total 3,787 against 3,803, and
  `graph/communities` 659 against 675). C-7's "all 8 Hadoop job prefixes" was wrong. The orchestrator also gave
  that wording to the human at the ratings stop, and corrects it in the next message (C-7a in
  `orchestrator-notes.md`).
- RISKS 2: phase 14 holds four repair-named agent reports (`k27-repair` for infra-engineer and spark-engineer,
  `k31-repair`, `k32-repair`). These are in-wave repairs. The human's 0 counts gate repair rounds. The two readings
  differ by definition, and the document shows both. Left for the review and the human.
- The required statements are present: "close to a name lookup" (lines 307 and 972), "unverified guess" (lines
  836 and 1006), "not the only affected one" (line 997), and the billed-total placeholders (lines 595, 869 and 901).
