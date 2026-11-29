# Phase 16, wave 3 — code-reviewer verdicts (saved verbatim by the orchestrator)

Two code-reviewer runs, split by scope (`orchestrator-notes.md`, "Wave 3 dispatched"). Part A covers groups 1 to 4.
Part B covers the shared tooling, groups 5 to 7 and document sections 6 to 11. The combined verdict is at the end.

## Part A: groups 1 to 4

STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 16 Wave 3, review part A (decision Y11). This is a read-only adversarial review of groups 1 to 4: the scripts g1_entity_resolution.py, g1_common.py, g1_stats.py, g2_graph.py, g3_retrieval.py, g4_answers.py and g4_util.py; the raw outputs in experiments/results/phase-16/1-entity-resolution to 4-answers; docs/evaluation.md sections 1 to 5; and the section 9 and 10 entries for groups 1 to 4. HEAD is 062bc7b, and the Phase 16 work is untracked.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). I used only Read, Grep and Glob.
TEST RESULTS: Reported, not observed. Per orchestrator-notes.md, the clean-checkout `sbt clean check` passed (validation log section 1). Regeneration was ALL EQUAL: 86 of 86 after the freeze, and 85 of 85 in pre-freeze run 2. I did not see any of these runs.
VALIDATION RESULTS:
- I read all 7 scripts in full, plus inputcheck.py (only to check the doc's claim that each script refuses to run on a changed input).
- I read every CSV and summary.json measure of groups 1 to 4 that docs/evaluation.md sections 1 to 5 cite.
- I checked the doc numbers by hand against the raw files (list below), and the Wilson formula and its values (40/40, 40/90, 8/8, 16/16) by hand.
- I checked code claims at Runtime.scala:115-119 and :297-309, and ExportTables.scala:282-300.
- I checked the AWS graph run IDs directly in p15-w2/dynamodb/EvidenceBundle.json.
- Security scan of my scope (12-digit numbers, email patterns, AWS keys, Anthropic keys, ARNs with account IDs): no hits in the g1 to g4 scripts, the 1-4 result folders or docs/evaluation.md.
ASSUMPTIONS: phase-11/review-report.md uses the BLOCKER/MAJOR/MINOR/NIT/NOTE labels but gives no written definitions. I applied them this way:
- MAJOR: misstates what a group measured.
- MINOR: a wrong or misleading statement, interval or provenance gap with limited effect on the reported numbers.
- NIT: cosmetic.
RISKS: The verdict depends on F1, which is a severity judgment. If the human accepts that 4.3's "cannot tell the three modes apart" covers it, F1 drops to MINOR and the verdict becomes APPROVE. No finding changes a reported point value. F3, F4 and F5 change reported intervals or add fields, so fixing them in the raw outputs needs a -v2 folder (Y9).
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Wave 4, one repair round.
- documentation-engineer: F1, F2, F6, F7, F8, the doc parts of F4 and F5, and the NITs.
- experiment-engineer: decides whether F3, F4 and F5 get a -v2 folder, or are carried as stated limits (human decision).
- Then review-report-2.md.

VERDICT: REQUEST_CHANGES

FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| F1 | MAJOR | docs/evaluation.md:277-284 (table), :305-310 (4.3) | The fused and vector-only rows are presented as two separate measurements, one per retrieval mode. 4.3 says "The test cannot tell the three modes apart" (put down to the ceiling) and "The data cannot say whether fusion helps elsewhere." | Fused retrieval does not re-rank the semantic entries. Runtime.scala:115-117 documents Fused as graph retrieval plus semantic retrieval, run side by side. Runtime.scala:305-308 calls `deps.semantic.retrieve(question, s.runId)`, which does not depend on the graph results. So fused recall@K and MRR equal vector-only by construction on any question set; only embedding nondeterminism could make them differ. In ranked-results.csv, rows 2-17 (fused) and 34-49 (vector) hold the identical 10-key list in identical order for all 16 (question, repeat) pairs. The spec's "fused retrieval" result is therefore a duplicate of vector-only, and the Interpretation implies an open empirical question that the code already answers. Fusion's real effect is on answers (group 4: E fused 0.813 against vector-only 0.000 support), not on retrieval ranking. No number changes. Fix in the doc only: say this in 4.1 or 4.3 and in section 10. | documentation-engineer | I read Runtime.scala:115-119 and :297-309. I compared all 16 pairs of lists in ranked-results.csv. Grep finds no mention of this in evaluation.md. |
| F2 | MINOR | docs/evaluation.md:926-927 (10.1, "single served graph run") | "All 48 E bundles cite one graph run (sc-run:v1:2966a78ff0e0...). The retrieval and AWS answer figures describe that one graph." | This is false for the AWS answer set. The window-1 audit bundles (createdAt 2026-11-26, 7 kept answers: W1 load 6 and W1 smoke 1, 42 claims, per aws-by-source.csv) cite graph run `sc-run:v1:29e274d2eb2f...`, the 10k window-1 run (C-3). Example: EvidenceBundle.json lines 2183, 3776 and 5306 (createdAt 19:42:38.977Z, 19:41:34.914Z and 19:40:29.564Z) carry that runId. Also, "48 E bundles" are the 48 linked T bundles out of E's 96 (g3_retrieval.py:182 computes graphRunIds over the linked bundles only). The required Y10 threat is stated wrongly. No number changes. | documentation-engineer | Grep for runId and createdAt in EvidenceBundle.json; aws-by-source.csv rows 10-11; g3 summary.json `graphRunIds`. |
| F3 | MINOR | experiments/evaluation/g4_answers.py:238-253 (`answers_from_audit` drops `run.runId`), :810-811 (aws-answers.csv columns), :785 | The AWS answer set pools answers from two graph runs, 29e274d2... (10k) and 2966a78f... (50k). | No AWS answer row, aws.* measure or aws-set-definition.json records the graph run. This breaks the CLAUDE.md provenance rule "Report every result with its time window, metric version, and run ID", and it is how F2 went unseen. No reported value changes. Adding the field needs a -v2 folder. | experiment-engineer | The script lines were read; aws-answers.csv has no run column; aws-set-definition.json has no run list. |
| F4 | MINOR | g4_answers.py:451-457 (`interval_for`), g4_util.py:83-91; docs/evaluation.md:1011-1014 (10.9) | Any claim measure with k=0 or k=n. Examples: aws.validity.coauthor_edge 636/636 gives Wilson low 0.993996 on n=636 claims; replay.validity.coauthor_edge 22/22 gives 0.851345; aws.contradiction_rate 0/1518 gives high 0.002524; aws.accuracy.identifier 155/155 gives 0.975816. | The script switches to claim-level Wilson ("claims treated as independent") exactly when the cluster bootstrap would have zero width. It still says claims cluster within answers, which is why it bootstraps the other measures. The switch depends on the outcome, not on whether the claims cluster, so the all-success and all-failure intervals are narrower than a cluster-aware bound. 10.9 describes the rule as "cluster bootstrap ... where claims cluster, and Wilson otherwise", which is not what the code does. 5.1 line 337 discloses the independence assumption but not that it narrows the intervals. Fixing the intervals needs -v2; the doc wording can be fixed alone. | experiment-engineer (script); documentation-engineer (10.9 wording) | The code was read; the values were taken from 4-answers/summary.json. |
| F5 | MINOR | g3_retrieval.py:330-333 (`S.wilson(tot, 2 * len(qs))`), :413-419; docs/evaluation.md:296, also :281 and :284 "(n=16)" | found_target_rate pools 16/16 as n=16 and reports Wilson 0.806392 to 1.000 for each mode. | The 16 are the same 8 questions asked twice; the raw note itself says "Repeats are not independent samples". Using n=16 halves the interval width that n=8 gives (0.676, the bound the doc uses for recall). The doc's "mean of 2 repeats (n=16)" rows have the same n=16 labelling, though they show only a range. Fixing the interval needs -v2. | experiment-engineer (interval); documentation-engineer (n labels) | The code was read; found-target-rate.csv; g3 summary `g3.found_target_rate.graph`; Wilson(16,16) low recomputed as 0.8064 and Wilson(8,8) low as 0.6756. |
| F6 | MINOR | docs/evaluation.md:330; g4_answers.py:478 (method string) | "Answers that abstain contribute no claims." | This is false in two sets. AWS: aws-answers.csv:87 (E vector, INSUFFICIENT_EVIDENCE, 1 claim); aws.answers counts 246 answers with claims but only 245 that did not abstain. local-live: ask-audit EvidenceBundle.jsonl row 6 is INSUFFICIENT_EVIDENCE with a non-empty verification list (12 answers with claims, 11 that did not abstain). The claims are counted, so no rate changes; the definition is misstated. The raw string can only be changed in a -v2 folder. | documentation-engineer (doc); experiment-engineer (raw string, optional) | Grep of aws-answers.csv and of the abstention and verification fields in EvidenceBundle.jsonl; live.answers and aws.contradiction_rate notes. |
| F7 | MINOR | docs/evaluation.md:123 | LLM-path F1 "0.049 (0.043 to 0.162; 6,433 defined replicates)". | That interval conditions on the 64 % of resamples that contain at least one accepted pair; 3,567 of 10,000 had none (expected about (58/59)^59 ≈ 0.36). The raw file also reports a zero-filled sensitivity of 0.000 to 0.150 (scope-table.csv:6 `f1_zero_filled_*`; g1 summary f1 note), and the doc drops it. For a result kept as a negative result, the shown interval misleadingly excludes 0. No number changes. | documentation-engineer | scope-table.csv:6; g1_stats.py:55-106 (the primary interval drops undefined replicates). |
| F8 | MINOR | docs/evaluation.md:333, :354, :379, :396 | "Coauthor-edge validity" is reported for replay (n=22), live (n=9) and AWS (n=636) as one measure. | The rule differs by set (claim-type-mapping.json:2-9; g4_answers.py:521-526). The replay counts one-hop PATH_HOP claims only, because the log lists no cited evidence; the audit sets count METRIC or PATH_HOP claims that cite a COAUTHOR_EDGE item. The replay figure is a proxy on a subset, and the raw file's word "lower bound" is a misnomer, since a subset rate is not a bound on the rate. The doc does not say the rules differ, so the sets read as comparable. No number changes. | documentation-engineer | claim-type-mapping.json; g4_answers.py:521-526. |
| N1 | NIT | g1_entity_resolution.py:180, :353, :498-499 | Every g1 "Equals Phase 5 (...)" note. | The pointer is doubled: `evaluation.json#docs/.../evaluation.json#/resolutionBefore/...` (ptr already starts with EVAL_JSON#). Cosmetic. Changing it needs -v2. | experiment-engineer | g1 summary.json notes, e.g. line 273. |
| N2 | NIT | docs/evaluation.md:484 | "Every answer with claims was rated 5 for usefulness. Clarity ranged from 2 to 4." | Read in context, the second sentence is about answers with claims, whose clarity was 3 to 4 (ratings-joined.csv). The 2s are the abstentions. | documentation-engineer | ratings-joined.csv. |
| N3 | NIT | docs/evaluation.md:311-312 | "The target profile competes with non-profile entries and still ranks first." | In all 32 bundles, ranks 1-5 are researcher-profile and ranks 6-10 paper-abstract (ranked-results.csv), so the abstracts never ranked above any profile. The interpretation overstates. | documentation-engineer | ranked-results.csv. |
| N4 | NIT | docs/evaluation.md:425 against :928-929; g4 `aws.e.repeat_agreement` note | A Wilson interval is shown for repeat agreement. | The raw note and 10.1 both say "variability ... not an interval". The doc is inconsistent with itself. | documentation-engineer | 4-answers/summary.json. |
| N5 | NIT | docs/evaluation.md:178 | "the Neptune load CSVs (1,046 files ...) and the coauthor evidence shards" | The 1,046 files include the evidence shards (g2 summary `neptuneAndEvidenceFiles` 1046 = `manifestFiles`). | documentation-engineer | 2-graph/summary.json. |
| N6 | NIT | docs/evaluation.md:145-152 | The population-context table. | The table has no A11 label of its own; only 2.1 states `local` for the group. Y10 asks for a label in every table. | documentation-engineer | Read. |
| O1 | NOTE | 1-entity-resolution/summary.json `limitsOf289Pairs.evidence` (quote of phase-05/human-gate.md:40) | The labeller's personal name is copied into a raw output. | This is not an account ID, email or key, and the text is copied from an already committed file. Whether to keep it is the human's call. | experiment-engineer | Read. |
| O2 | NOTE (outside my scope, for reviewer B) | docs/evaluation.md:1004-1005 (10.8) | "byte sizes of 16 prefixes, the graph total, and the graph/communities object count" | replay-differences.csv:91-108 shows the graph-total object count also differs (3,787 against 3,803), as C-7a says, and the byte leaves are 15 prefixes plus the graph total. Section 8.3 (line 834) mentions the object total; 10.8 does not. | documentation-engineer | replay-differences.csv:91-108. |

FINDINGS BY OWNER
- documentation-engineer: F1, F2, F4 (10.9 wording), F5 (n=16 labels), F6, F7, F8, N2, N3, N4, N5, N6, O2
- experiment-engineer: F3, F4 (interval method), F5 (interval), F6 (raw method string, optional), N1, O1

Requirements confirmed (not findings):
- **No leakage (A8).** g1 reads the gold labels only to count them; nothing is tuned.
- **K, rank and MRR are correct.** rank = index + 1, a hit is rank ≤ K, and MRR scores a missing target as 0 (g3_retrieval.py:248, :284, :288).
- **Wilson (g1_stats.py:18-27) and the percentile bootstrap are correct.** The bootstrap uses seed "160001:<type>:<scope>" and 10,000 resamples. Undefined replicates are counted, and a zero-filled sensitivity is computed.
- **Joins hold.**
  - g3 is keyed on queryId, with uniqueness checked: 0 link problems, 0 differences against 06b in 192 checks.
  - g4 dedupes on (bundle_id, query_id): 273 bundles, 85 distinct bundle IDs. 0 answers are unattributed. Both wildcard and fallback checks agree.
  - Every row in the window-1 scan is already in the window-2 scan (9 of 9).
  - The 20 local-live query IDs are distinct.
- **A11 labels** are local, local-live, fixture and aws, used as Y6 names them. The doc qualifies the replay as "local (fixture world)".
- **Required statements are present:** H-11 (5.4, 10.4), H-13 (4.1, 10.6), H-14 (4.3, 10.5) and H-16 (10.7, with g4-06 correctly added per D-W1E-1).
- **Negative results are kept:** LLM recall 0.025, work F1 undefined, TEAM_SIZE 15 of 21, abstention precision 8 of 11, and the low ratings of abstentions.
- **Section 9.1 covers every status in groups 1 to 4:** undefined, not measured, not applicable, and not implemented.

NUMBERS CHECKED (all equal unless a finding is named)
Group 1 (scope-table.csv, confusion-matrices.csv, 1-entity-resolution/summary.json):
1. Researcher `all`: 159/90/69, hard negatives 69. Precision 1.000 [0.912, 1.000], n=40. Recall 0.444 [0.346, 0.547], n=90. F1 0.615 [0.509, 0.707]. Coverage 0.704, unresolved 0.296. Recomputed from the cells 40/2/11/37 and 0/59/0/10, and the Wilson intervals by hand.
2. deterministic_bibliographic: 20/20/0; 1.000 [0.832], n=19; 0.950 [0.764, 0.991]; F1 0.974 [0.919, 1.000].
3. probabilistic: 70/30/40; 1.000 [0.839], n=20; 0.667 [0.488, 0.808]; F1 0.800 [0.655, 0.906].
4. llm_adjudicated: 59/40/19; recall 0.025 [0.004, 0.129]; F1 0.049 [0.043, 0.162] over 6,433 defined replicates (see F7); coverage 0.203, unresolved 0.797; recall among decided pairs 0.333 [0.061, 0.792], n=3.
5. exact_group_check: 9/7/2, hard negatives 0; precision 0.778 [0.453, 0.937]; recall 1.000 [0.646]; F1 0.875 [0.615, 1.000]. The 2 false positives are the only ones in the gold set.
6. Work:
   - `all` 96/1/95: recall 0.000 [0, 0.793]; coverage 0.823, unresolved 0.177; 78 REJECTED and 17 UNRESOLVED.
   - exact_id 23; probabilistic 13; llm 60 (coverage 0.717, unresolved 0.283).
   - exact_group_check 25: precision and recall 1.000 [0.867].
7. Label totals: 289 = 159 + 9 + 96 + 25. Labels 123 match, 166 non-match and 5 unsure, equal to human-gate.md:42.
8. Population rates: 0.003989 (47,883 of 12,002,394) and 0.066148 (17 of 257). LLM abstention 0.838174 (202 of 241) and 0.283333 (17 of 60).

Group 2 (2-graph/*.csv, summary.json):
9. Referential integrity is 1.0 for all 7 labels. The doc's per-label counts equal referential-integrity.csv, and they sum to 4,725,500.
10. Duplicate, self-pair and canonical-order checks are 0 or 1.0 (duplicates.csv).
11. Orphans: Venue 224 of 654 = 0.342508; Institution 1,616 of 34,676 = 0.046603; no coauthor edge 2,402 of 241,088 = 0.009963.
12. Coauthor support: 2,600,504 of 2,600,504 edges pass. 3,209,815 works were examined (direct author checks 6,419,630 = 2 × 3,209,815). Negative control: 13 of 200,000.
13. Provenance audit: 30 of 30 edges trace fully (provenance-audit-edges.csv, all "yes").
14. Recount against export-report.json: 34 of 34 items equal; 1,046 files.
15. sbt log results: KnownGraphReadSpec 18, P11EmptyInputSpec 11, R2OversizeSpec 10, Wave1Spec 20 and Wave2Spec 23 tests, 0 failed, each run seen twice (summary `sbtLogResults`).
16. AWS 50k: 12, 200, 0, 8,306,611 and 19,796,466, equal to g2 summary.json. In RunLedger.json I only counted 4 occurrences of these totals.

Group 3 (3-retrieval):
17. recall@1, 3, 5 and 10 = 1.000 for fused and vector, both repeats, Wilson [0.676, 1.000]. MRR 1.000.
18. Entries returned: 10, 10 and 0 in 16 bundles per mode. Document types: 80 paper-abstract and 80 researcher-profile per mode.
19. Found-target rate 16 of 16 with Wilson low 0.806 (equals the raw file; see F5).
20. HTTP 200 for 48 of 48; 48 of 48 linked; 0 of 192 differences against 06b; rank order holds in 32 of 32.
21. Fixture 9 of 10 and 10 of 10 (summary only, not the log).

Group 4 (4-answers):
22. Replay:
   - 52 questions, 243 claims; 219 of 243 = 0.901 [0.850, 0.945]; VERIFIED or partial 0.918 [0.879, 0.954]; contradiction Wilson high 0.016.
   - Identifier 39 of 41, 0.951 [0.846]; numerical 125 of 140, 0.893 [0.818, 0.952], with all 15 misses TEAM_SIZE.
   - Coauthor edge 22 of 22 [0.851]; path 30 of 31 [0.880], whole-path form 8 of 8; publication 5 of 5 [0.566].
   - Planner 49 of 52 [0.844, 0.980], failing b21, b37, b38.
   - Abstention precision 8 of 11 [0.434, 0.903]; recall 8 of 8 [0.676]; false abstentions b37, b38, b44; reason agreement 8 of 8.
   - By type (9 types) equal to claims-by-type.csv.
23. Live:
   - 20 answers, 9 abstained, 102 claims; 87 of 102 = 0.853 [0.653, 0.979]; VERIFIED or partial 0.873 [0.689, 1.0]; contradiction high 0.036.
   - Identifier 12 of 13 [0.600]; numerical 66 of 66 [0.945]; coauthor edge 9 of 9 [0.701]; path 4 of 4 [0.510]; DESCRIPTIVE 5 of 19 = 0.263.
24. AWS:
   - 271 answers, 1,518 claims, 1,427 VERIFIED = 0.940 [0.921, 0.957]; VERIFIED or partial 0.982 [0.971, 0.989]; contradiction 0 of 1,518, high 0.0025.
   - Identifier 155 of 155 [0.976]; numerical 965 of 973 = 0.992 [0.980, 0.999].
   - Coauthor edge 636 of 636 [0.994]; path 121 of 121 [0.969]; publication 8 of 8 [0.676].
   - 4 claims demoted; 26 abstentions (20 INSUFFICIENT_EVIDENCE, 6 NO_VALID_PLAN).
   - By type: METRIC 810 of 815 = 0.994; DESCRIPTIVE 41 of 124 = 0.331.
25. AWS by source: all 12 rows equal the CSV, and the answers, claims and VERIFIED columns sum to 271, 1,518 and 1,427.
26. E repeat agreement: 43 of 48 = 0.896 [0.778, 0.955].
27. AWS set definition: 787 = 273 audit bundles + 514 evidence rows; 85 distinct bundle IDs; by date 7, 139 and 125; 2 excluded bundles from 2026-11-25.
28. Ratings (from ratings-joined.csv and human-ratings.csv):
   - Phase 15: mean over items 3.7 and 3.4; mean over groups 3.25 and 3.5; median 5.0 and 4.0; min to max 1-5 and 2-4; sample stdev 1.703 and 0.966 (recomputed by hand).
   - Phase 15 by verifier status: abstentions 1.75 and 2.5 (n=4); PARTIALLY_SUPPORTED 5 and 4; VERIFIED 5 and 4 (n=5).
   - Phase 14: 5.0 and 3.0.
   - Item-to-group mapping equals H-11. 4 answers carry "claim(s) were removed" and 1 carries "[partially supported". Questions: 9 from a committed file, 3 reconstructed.
29. Section 1.2: SHA256SUMS has 88 lines and INPUTS.sha256 has 1,814 (counted with Grep). The pins for the labels, benchmark-v1, world.json, recording-v1 and questions-e.txt equal the orchestrator's pinned hashes.

NOT CHECKED
- I re-ran no bootstrap and did not compute the sha256 of SHA256SUMS (no shell).
- I did not stream the r4 Neptune CSVs or evidence shards. The group 2 recomputation is accepted from the script and checked only against the export-report crosscheck.
- I did not open the replay log, the sbt log at lines 2019-2020, the RunLedger items 108-110, link-check.csv, the claims CSVs in full, or the PNG plots.
- Out of my scope: doc sections 6 to 8 and 11, groups 5 to 7, and the shared tooling (inputs.py, freeze.py, regenerate.py). I read inputcheck.py only to confirm the claim in doc 1.4.
- Unrelated to this review: the aws-api MCP server shows an upstream deprecation notice, already recorded as known limit V-H15 in docs/agents.md.

Relevant paths:
- /home/majorandres/scholarchain/docs/evaluation.md
- /home/majorandres/scholarchain/experiments/evaluation/g3_retrieval.py
- /home/majorandres/scholarchain/experiments/evaluation/g4_answers.py
- /home/majorandres/scholarchain/experiments/evaluation/g4_util.py
- /home/majorandres/scholarchain/experiments/evaluation/g1_entity_resolution.py
- /home/majorandres/scholarchain/experiments/results/phase-16/3-retrieval/ranked-results.csv
- /home/majorandres/scholarchain/experiments/results/phase-16/4-answers/aws-answers.csv
- /home/majorandres/scholarchain/experiments/results/phase-16/4-answers/claim-type-mapping.json
- /home/majorandres/scholarchain/experiments/results/phase-16/1-entity-resolution/scope-table.csv
- /home/majorandres/scholarchain/modules/rag/src/main/scala/org/scholarchain/rag/Runtime.scala
- /home/majorandres/scholarchain/docs/agent-runs/phase-15/evidence/p15-w2/dynamodb/EvidenceBundle.json

Orchestrator check of part A (2026-11-29):
- F1: `Runtime.scala:115-117` (the mode comment) and `:305-308` (`deps.semantic.retrieve(question, s.runId)`, with no
  input from the graph stage) were read. Confirmed.
- F2: `EvidenceBundle.json` holds `sc-run:v1:29e274d2` 27 times and `sc-run:v1:2966a78f` 740 times (grep -c).
  Confirmed that the AWS set cites two graph runs.

## Part B: shared tooling, groups 5 to 7, document sections 6 to 11

STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: phase-16 Wave 3, review part B (Y11). Read-only adversarial review at HEAD 062bc7b of the untracked Phase 16 work. Scope: shared tooling (inputs.py, inputcheck.py, regenerate.py, freeze.py), the scripts for groups 5 to 7 (g5_performance.py, g6_factory.py, g6_lib.py, g7_reproducibility.py, g7_compare.py, g7_masked.py, plus g4_util.py, which g5 uses), the raw outputs in 5-performance/, 6-factory/ and 7-reproducibility/, and docs/evaluation.md sections 6 to 11.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). I used only Read, Grep and Glob.
TEST RESULTS: Reported, not observed. Per docs/agent-runs/phase-16/logs/phase-16-validation.log: the clean-checkout `sbt -batch clean check` PASSED (exit 0; 2,775 tests, 0 failed), the pre-freeze regenerations were ALL EQUAL (80/80, 85/85, 86/86), and post-freeze-1 against SHA256SUMS was ALL EQUAL 86/86. I ran none of these.
VALIDATION RESULTS:
- I read every in-scope script in full, plus the shared helpers they call and the g5/g6/g7 lists.
- I read the 5, 6 and 7 summary.json files, the CSVs listed under "Numbers checked", and evaluation.md lines 1-90 and 488-1034.
- I checked the inputs the findings rest on: the D/C/F/EMR records, cost-log.md, the 06-s3-prefix-sizes files of both runs, the pipeline records, the phase-01/14/15 gates, the phase-15 agent reports and the human-factory-counts.csv.
- All 26 pinned hashes are in INPUTS.sha256 with equal values.
- I re-read every finding below against the cited lines.
ASSUMPTIONS:
- The frozen files on disk equal SHA256SUMS. I could not hash them.
- The INPUTS.sha256 line count (1,814) is as reported.
- The g4-06 row modes are as given in the spend TSV, which I read.
RISKS:
- MAJOR 1 and MAJOR 2 concern the factory section's headline counts. Gate readers would take the 35 guard blocks and the "definite" first-pass rates as facts.
- The other reviewer covers groups 1 to 4. Group-4 values cited in section 10 were spot-checked only.
MANUAL ACTION REQUIRED:
- The human decides the repair-round basis for phases 14 and 15 (finding 9) and whether the guard-block recount (finding 2) gets a -v2 folder.
- Billed totals are still a placeholder (H-5); I confirmed it holds no number.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Wave 4 repair round (one round). documentation-engineer takes the doc findings. experiment-engineer takes the script and raw findings: any change to a frozen number or note goes to a -v2 folder under Y9. Then review-report-2.md.

VERDICT: REQUEST_CHANGES

FINDINGS (ranked, most severe first). Paths are under /home/majorandres/scholarchain/.

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MAJOR | docs/evaluation.md:678-683 (also 870 and 687); root rule in experiments/evaluation/g6_factory.py:323-329 | incident-responder's phase-15 unit is NOT-COMPLETE only because agent-report-incident-responder-n1-citations.md:1 is `STATUS: BLOCKED-ON`, and the cause was a missing Edit tool (lines 32-33). experiment-engineer's phase-14 unit rests on BLOCKED-ON/FAILED reports from AP7 run monitoring (evidence-1.csv:214-221), in a phase the human records as 0 repair rounds. | The doc says first pass is "not derived", then calls "experiment-engineer 0 of 3, incident-responder 0 of 1, infra-engineer 0 of 4" definite, and calls "0 to 32 of 76" the known bounds. Those values come from a heuristic that treats any non-COMPLETE status, or any repair-named report in a (phase, agent) unit, as not first pass. Y8 defines first pass per wave gate without a repair round. Y8 and H-12 forbid guessed factory counts. 9.1:870 repeats "every phase had a repair round", which the human's phase-14 value of 0 contradicts. | documentation-engineer | Doc fix only, no -v2: call these script-rule bounds, mark them not derived. Lines read. |
| 2 | MAJOR | experiments/evaluation/g6_lib.py:143 (`BLOCKED by`, case-sensitive); g6_factory.py:174-180; docs/evaluation.md:625, 640, 871 | Phase-15 reports record guard blocks in other wording that is never matched: exp-f-api-collection.md:21 ("The guard blocked three of my commands"), exp-a-collection.md:35 (two), w2e1.md:29 (three), w1-runtime-collection.md:19 (three), exp-c-collection.md:78 (two, "blocked by the guard"). That is 13 blocks in 5 lines, none counted. evidence-7.csv has only 4 phase-15 rows. | The guard-block count of 35 and the count-7 candidate list are a large undercount. They feed Y8's "guard blocks" and the spec item "hooks that prevented an unsafe action". The doc gives 35 with no lower-bound caveat, so a human classifying count 7 would work from an incomplete list. | experiment-engineer (rule; a recount changes 35 and evidence-7.csv, so it needs -v2). documentation-engineer (mark 35 as a lower bound now, no -v2). | Grep over phase-15 reports: 4 "BLOCKED by" lines against more than 15 block records. |
| 3 | MINOR | docs/evaluation.md:508-510, 575-595 | cost-log.md:26-27 (A's cluster about $0.80 against the runner's $0.49 "covers only the pipeline's 41 min", plus a failed cluster $0.43), :57-59 (B-2core about $0.86, B-4core about $1.44, "+$0.3"), :104-105 (F-api model spend $0.3254). | Method says costs come "from the run manifests and the cost log", but no cost-log figure appears. The EMR table's "Estimated EMR cost" (0.492/0.696/0.700) drops the raw caveat "pipeline window only; excludes EBS, NAT and cluster time" (g5_performance.py:600), so it understates B4 by about 2x against the cost log. The B-4core cost overrun, a negative result, is not mentioned. Y8 asks for cost per run from the Phase 15 cost records. | documentation-engineer | Doc fix, no -v2. cost-per-run.csv and cost-log.md read. |
| 4 | MINOR | docs/evaluation.md:530; experiments/evaluation/g5_performance.py:670 (raw note in 5-performance/summary.json `cost.model_spend.D`) | d.c1/c10/c50.requests = 8 + 60 + 200 = 268 requests recorded. 280 is the sum of the request caps (20/60/200; manifests-prep report :113). | "only 42 of 280 requests were admitted" has the wrong denominator: it is 42 of 268. The doc contradicts its own D table. The error was copied from Phase 15 summary.md:227. | documentation-engineer (doc). experiment-engineer (raw note text; no measure value changes, so -v2 only if the note itself is corrected). | Values read. |
| 5 | MINOR | experiments/evaluation/g6_factory.py:362, :520 (hardcoded notes), :367 (`phases_without_repair` computed and never used), :323-329 | human-factory-counts.csv:3 says phase 14 = 0 rounds. | The raw notes "no phase 00-15 ended without a repair round" and "all of phases 00-15 had at least one repair round" are hardcoded claims that contradict the human's value. The unit rule counts BLOCKED-ON or FAILED as not first pass (see finding 1). No number changes (the values are null or "not derived"); correcting the notes needs -v2. | experiment-engineer | Lines read. |
| 6 | MINOR | docs/evaluation.md:494-496, 508, 868; g5_performance.py:697 (`variability` note) | `c.run2.state` = RUNNER-FAILED. `d.api_cpu_max_percent` note: "not recomputed from the raw datapoints". | (a) "one successful C run" contradicts 6.2:549 and 1.5:79. (b) "recomputed each figure … checked against Phase 15 (recon.*)" overclaims: recon.* covers only a subset (C 5 intervals, D lat200/span/rate, EMR, F 5 values). (c) Pipeline seconds come from pipeline-record.json, not "the EMR step records". | documentation-engineer (doc). experiment-engineer (variability note; -v2 only if corrected). | Lines read. |
| 7 | MINOR | docs/evaluation.md:501, 516-520 | c50: "Completed per s" 13.665 is 188 HTTP 429 plus 10 HTTP 202. The "all completed" percentiles include fast 429 refusals. | The doc does not define "completed" and drops the raw caveat (g5_performance.py:168-169): this figure measures the refusal rate, not served throughput. Readers may take 13.665/s as throughput. | documentation-engineer | Raw method and notes read. |
| 8 | MINOR | docs/evaluation.md:556-570, 75-84 | `f.load_requests`: 60 requests, 52×202, 8×500. `f.replays`: 51 "200 SUCCEEDED", 1 "202 FAILED", 8 "202 QUEUED". | The client-visible F-api errors (8 of 60 got HTTP 500 during the outage) and the replay outcome are measured but not reported. Y8 lists errors. The 1.5 negative-results list also omits these and the 50k replay size differences. | documentation-engineer | summary.json read; doc grep found no mention. |
| 9 | MINOR | docs/evaluation.md:658-672, 687, 1016-1020 | Phase 14: review-report-k22.md:41 and review-report-k31-k32.md:29 are REQUEST_CHANGES, followed by *-k27-repair, *-k31-repair and *-k32-repair reports and re-reviews (evidence-4-reports.csv rows 42 and 48). Phase 15: REQUEST_CHANGES in review-report.md, -experiments, -experiments-r2 (×3), -w1k1, -embed-cap and -d3, while the human's note covers only the results-summary review. | This is the open item, and it is not resolved. The "Repair rounds" row mixes gate-line counts with human gate-recorded values. "Fifteen of the 16 phases have one or more repair rounds; phase 14 has 0" reads as "phase 14 had no repairs". The doc should state the basis of each value and the in-wave REQUEST_CHANGES cycles. The human's values stand (H-12). | documentation-engineer (the basis needs the human's confirmation) | Files read. |
| 10 | MINOR | experiments/evaluation/g7_reproducibility.py (raw note at :268 is neutral); docs/evaluation.md:833-838, 1004-1007 | In both 06-s3-prefix-sizes.txt files, the object counts of j01/j03/j04/j05/j07/j08/j09, resolved and 6 graph subprefixes are equal (20, 5, 5, 24, 11, 7, 28, 9, 262, …), but their bytes differ. graph/export and graph/neptune are equal in bytes and objects. | The part-file guess is labelled unverified, as H-15 requires. But the doc omits the on-disk evidence that a different number of part files cannot explain 14 of the 16 byte differences, and that the Neptune export sizes are identical. The uncertainty is understated. | documentation-engineer | Both 06 files read line by line. |
| 11 | MINOR | docs/evaluation.md:846-903; 6-factory/not-derived.csv | phase-15/human-gate.md:41-42 lists as not run by decision: worker F (exp-f-failure-recovery) and the 4-repeat E. The spec item "Number of ownership violations caught" has no value. evidence-3.csv has 51 ownership-phrase candidates marked not classified, and not-derived.csv has no count-3 row. | Section 9 lists D c100 but not the worker-F recovery or the 4-repeat E. 9.3:903 points to 9.2 for the ownership-violation classification, but 9.2 has no such row. Y10 asks for every not-measured item. | documentation-engineer (doc). experiment-engineer (count-3 row; -v2 if added to the raw output). | Files read. |
| 12 | MINOR | experiments/evaluation/g5_performance.py:682-687, g6_factory.py:112-115, g7_reproducibility.py:124-127, inputs.py:65 and :98, freeze.py:45-47 | Any rerun after the freeze without `--out-root`, or `inputs.py build` or `inputs.py environment`. | freeze.py protects only SHA256SUMS. The group scripts and inputs.py write into the frozen folder without checking for SHA256SUMS. A post-freeze bug fix rerun with defaults overwrites frozen outputs instead of writing -v2 (Y9). Only `sha256sum -c` would detect it. No number changes. | experiment-engineer | Code read. |
| 13 | MINOR | experiments/evaluation/inputcheck.py:68-81, 109-140 | Delete one listed `requests-w*.tsv` file under a g5 `tree` entry. | verify() hashes only the files present now. A deleted file listed in INPUTS.sha256 is not detected, and g5 silently reads fewer rows. g7_masked's union check and `inputs.py check` catch it, but the group script does not (gap in Y3). No number changes. | experiment-engineer | Code read. |
| 14 | NIT | g5_performance.py:604-607 | `emr.b2_over_b4.pipeline_ratio` | The sources cite emr-steps.json, but the value comes from pipeline-record.json. No number changes. | experiment-engineer | Read. |
| 15 | NIT | g5_performance.py:169 | d.c1 | The note "most requests at c10 and c50 were refused" is attached to c1, where all 8 requests got 200. | experiment-engineer | Read. |
| 16 | NIT | g5_performance.py:624 | `recon.emr` | The note text with the figures is hardcoded, not computed (the check itself is computed). | experiment-engineer | Read. |
| 17 | NIT | g7_masked.py:414-418 against g7_reproducibility.py:113-114 | The commit and approvedPlanSha256 equality checks between deploy and plan records. | These checks are missing from the join inventory. Both inputs hold no token (g7-04 row: 0 of 13 and 0 of 27 files), so the outcome would be "not exposed". I found no missing or misclassified affected join. | experiment-engineer | Read. |
| 18 | NIT | docs/evaluation.md:947 | "gate line 62" | Dead-letter is phase-15/human-gate.md:87. Line 62 is A10. | documentation-engineer | Read. |
| 19 | NIT | docs/evaluation.md:777-782 | INPUTS.sha256 lines 510/527 and 531/714 | Two pairs of Phase 15 deploy records are byte-identical copies, so "6 of 6" counts 4 distinct records. | documentation-engineer | Read. |
| 20 | NIT | docs/evaluation.md:644; g6_lib.py:282-293 | phase-01/human-gate.md:168 ("No constitutional file was edited by hand") | This line is counted as one of the 18 "Manual changes" entries. The docstring says a 'None' section gives 0, but a "- None" bullet would count as 1. | experiment-engineer / documentation-engineer | Read. |
| 21 | NIT | docs/evaluation.md:1004 | "the graph total" | Ambiguous. It means the object count, 3,787 against 3,803 (8.3 says this correctly). | documentation-engineer | Read. |

NOTES (no change requested):
- **Restored hashes in masked-key-resolution.csv.** The file restores 12-digit runs: 635323300444, 445287680577 and 872354793179.
  - All three appear unmasked 22 times in docs/agent-runs/phase-15/evidence/p15-w2/dynamodb/EvidenceBundle.json, which archive-evidence.sh masks for the account number anywhere. So none of them is the account ID.
  - The full values are already in pinned inputs. No security problem.
- **Wave 2 entries in orchestrator-notes.md.** Lines 207-211 put W1-E events under "Wave 2 result": the heredoc edit of g6_factory.py, the Wilson wording, and the 85/85 regeneration. agent-report-experiment-engineer-w1-e.md:163 and :219 show these were W1-E. documentation-engineer edited no script. The owner is the human (docs/agent-runs).
- **Masking already found in Phase 15.** phase-15/review-report.md:41 already reported `<account-id>` spliced into E hex IDs (75 in 5 files, on a different counting basis than 162 in 4 input files).
- **Requirements met:**
  - The doc labels the C-7 guess as unverified (H-15).
  - The billed-total placeholders hold no number (evaluation.md:595, 869, 901).
  - A11 labels are present in sections 6 to 8.
  - Section 10 covers every item of Y10, H-6, H-8, H-11, H-14, H-15, H-16, and the interval caveats.
- **Security scan.** I scanned evaluation.md, experiments/evaluation/, and the 5, 6 and 7 results folders for 12-digit numbers, email addresses and AKIA/sk- keys: none found. The only /mnt/ hit is evidence-4.csv:149, already accepted by the orchestrator.
- **Replay comparison.** Nothing material is hidden. For the pipeline outputs, only the runId and the 9 timingsMillis leaves of 08 are set aside. The run-record set-asides are run-ID-bearing paths and timestamps.

FINDINGS BY OWNER
- documentation-engineer: 1, 3, 4 (doc), 6 (doc), 7, 8, 9, 10, 11 (doc), 18, 19, 20 (doc), 21. All can be fixed in docs/evaluation.md without a -v2 folder.
- experiment-engineer: 2 (rule; a recount changes 35 and evidence-7.csv, so it needs -v2), 4 (note), 5, 6 (note), 11 (not-derived.csv), 12, 13, 14, 15, 16, 17, 20.
- Human: the decision on finding 9, and whether finding 2 gets a -v2 recount.

NUMBERS CHECKED (doc value against raw file; result)
- **Section 6, D** (5-performance/summary.json, d-per-level.csv):
  - requests 8/60/200, 200 counts 8/3/0, 202 counts 0/21/10, app 429 0/36/168, gateway 429 0/0/20, HTTP 000 0/0/2: OK.
  - wall time 125.896/27.346/14.490 s, completed/s 0.0635/2.194/13.665: OK.
  - lat200 17.431/22.855/22.946 and 18.865/19.867/19.956 s: OK.
  - all-completed latency 0.331/15.212/22.998 and 1.757/7.519/11.707 s (n=198): OK.
  - error rates and Wilson intervals (0.600 [0.474, 0.714]; 0.950 [0.910, 0.973]; 0.840 [0.783, 0.884]; 0.100 [0.066, 0.149]): OK.
  - 2xx throughput 0.878/s (24 responses), 200 answers 0.110/s: OK.
  - 14 samples, CPU 22.15 % against target 60: OK.
  - spend 0.1159 USD for 42 jobs: OK. "of 280": WRONG (268 recorded).
- **Section 6, C:** 264.481, 0.197, 6.452, 37.519, 0.209/360.183, 10.676/363.463, 404.698 s; purge 19:51Z; RUNNER-FAILED: all OK.
- **Section 6, F-api** (f-recovery.csv): 34.033 s, 15 5xx (14×500, 1×503), 36.232, 4.758/32.021/36.779, 73.677, 35.112/36.920 s, 4 jobs in flight (3 SUCCEEDED, 1 abandoned), 844 polls with 403: all OK.
- **Section 6, EMR** (emr-runs.csv): 2,453/3,467/2,069 s pipeline; 1,200.117/1,966.202/842.113 s Spark; 1,843.692/2,967.825/1,689.674 s step sums; 2.050/2.900/2.917 node-hours; 0.492/0.696/0.700 USD; ratios 1.676/2.335/1.413: all OK.
- **Section 6, cost** (cost-per-run.csv): 0.55/0.83/1.12/0.65/1.14/0.68/0.30 and 0.1159/0.2026: all OK (incomplete, see finding 3).
- **Section 7** (6-factory/summary.json, counts.csv, evidence-4-reports.csv, plot-*.csv):
  - 46 BLOCKED-ON events and their per-phase split; 25 routing refusals; 35 guard-block lines; 2 W1: OK (35 is an undercount, see finding 2).
  - 60 review reports (4 unparsed); 424 finding rows = 1+0+64+288+60+11; BLOCKER in phase 01; 18 manual-changes entries (6 of 16 phases): OK.
  - Repair-round row and cross-check table; phase 07 example 1/4/8: OK.
  - 76/44/32 units; three agents at 0/3, 0/1, 0/4: values match, validity disputed (finding 1).
- **Section 8** (7-reproducibility/*.csv and summary.json, validation log):
  - clean checkout: PASS, 46 min 52 s, 2,775/0/0/8/1, 50/0/1, log sha256 10c94065…: OK.
  - replay table 40/22/0/18, 73/63/10/0, 5/5/0/0, totals 118/90/10/18: OK. All 16 rows of 06 differences: OK.
  - 2,856/5,766 and 11/116 leaves: OK.
  - deploy table: OK.
  - regeneration 80/85/86/86: OK.
  - masked values 68/34/2, 13,716 tokens in 82 files (13,679 `<account-id>`), 162 hex-adjacent, 8 of 8 keys, only-W1-A false: OK. g4-06 rows fused/G/q1/r0 and vector/G/q1/r0: OK.
- **Section 9:** every null, "not measured", "not applicable", "failed" and "see validation log" status in all seven summary.json files is covered (22/8/6/5/9/4/2 nulls). 9.2 rows 32/10/16/1/16 = 75 equal not-derived.csv. Gaps outside summary.json: finding 11.
- **Section 10:**
  - ratings 3.7/3.25/3.4/3.5: OK.
  - E repeat agreement 5 of 48, 0.896: OK.
  - masked-audit figures and 18 of 40 (659 against 675): OK.
  - source lines: phase-15 gate :4, :60-62 OK and :62 for dead-letter WRONG (finding 18); final report :36, :38, :68, :70, :89, :125 OK; phase-11 gate :53-54 and notes :57 OK; phase-05 gate :29 OK.

NOT CHECKED
- Groups 1 to 4 and doc sections 1 to 5 (the other reviewer).
- 10.1 group-1 numbers (289 breakdown, 0.912) and "32 of 32 at rank 1".
- The PNG plots, which I did not view.
- File hashes, which I could not compute.
- The INPUTS.sha256 line count.
- Phase-15 final-report.md:92, the A10 line, whose text did not display.
- g4_answers.py and g3_retrieval.py in full; I read only the join sites relevant to the H-16 inventory.

Orchestrator check of part B (2026-11-29):
- Finding 2 confirmed: a grep of `docs/agent-runs/phase-15/*.md` for "guard blocked" or "blocked by the guard" finds
  block records in at least 9 report lines (for example `exp-f-api-collection.md:21`,
  `w1-runtime-collection.md:18-19`, `deploy-engineer-w2-preflight-runtime-on.md:96`), while `evidence-7.csv` has 4
  phase-15 rows.
- The note on `orchestrator-notes.md` lines 207-211 does not hold. Those lines are the end of "Wave 2 result" (C-7a
  and the open phase-14 item) and the start of "Wave 3 dispatched". The W1-E events (the heredoc denial, the Wilson
  wording, the 85/85 regeneration) are in the section "W1-E result and orchestrator decisions" (from line 157). No
  change.

## Combined verdict
**REQUEST_CHANGES.** Part A: 1 MAJOR, 7 MINOR, 6 NIT, 2 NOTE. Part B: 2 MAJOR, 11 MINOR, 8 NIT. No reported point
value is wrong. Raw-output findings (A: F3, F4, F5; B: 2, 5, 11, 12, 13) touch frozen files or the scripts, so a fix
to the outputs needs a `-v2` folder under Y9. The Wave 4 scope is decided with the human (see `orchestrator-notes.md`).
