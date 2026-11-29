STATUS: BLOCKED-ON
OWNER: experiment-engineer
WORK ORDER: phase-16 W1-E (ratings join, human factory counts, masked-value join audit, Wilson wording, inputs and regeneration). No freeze was run and no SHA256SUMS exists.

SUMMARY: Tasks 1, 2, 4 and 5 are done. Task 3 found a second affected join besides W1-A's. It is group 4 (join g4-06): 2 masked queryId values in the E spend table. Your order was to stop and return BLOCKED-ON orchestrator in that case. Nothing in group 4's logic was changed. `only_w1a_affected` is false.

FILES CREATED:
- experiments/evaluation/g7_masked.py (the audit helper; `g7_reproducibility.py` calls it, so `regenerate.py` still finds exactly one entry script per group)

FILES MODIFIED:
- experiments/evaluation/g4_answers.py
- experiments/evaluation/g4_util.py
- experiments/evaluation/g5_performance.py
- experiments/evaluation/g6_factory.py
- experiments/evaluation/g7_reproducibility.py
- experiments/evaluation/inputs/g4.list (added `file docs/agent-runs/phase-16/human-ratings.csv`; updated the header comment)
- experiments/evaluation/inputs/g6.list (added `file docs/agent-runs/phase-16/human-factory-counts.csv`)
- experiments/results/phase-16/INPUTS.sha256 (rebuilt: 1,814 entries)

OUTPUTS (regenerated or new under experiments/results/phase-16/):
- New: 4-answers/ratings-groups.csv, 4-answers/ratings-joined.csv, 6-factory/not-derived.csv, 7-reproducibility/masked-values.csv, 7-reproducibility/masked-values-hex.csv, 7-reproducibility/masked-joins.csv
- Changed: 4-answers/summary.json, 5-performance/summary.json, 6-factory/{counts.csv, evidence-1.csv, evidence-1-summary.csv, evidence-3.csv, plot-repair-rounds.csv, plot-repair-rounds.png, summary.json}, 7-reproducibility/summary.json
- Removed (stale, made obsolete by my change): experiments/results/phase-16/6-factory/human-fill.csv. No other file was removed.
- Left alone: the 29 group 1 to 3 output files, `rating-sheet.csv`, `rating-key.csv`.

COMMANDS RUN:
- Read the work-order files.
- Python scratch scripts under /tmp/claude-1001/p16-w1e/: sheet-versus-ratings comparison, token exploration, line-number check of the join inventory, verification of the two affected joins, output scan.
- `python3 -B experiments/evaluation/inputs.py build` and `check`.
- `sha256sum -c --quiet experiments/results/phase-16/INPUTS.sha256`.
- `g4_answers.py`, `g5_performance.py`, `g6_factory.py` and `g7_reproducibility.py` twice into /tmp/claude-1001/p16-w1e/a and /b, then `diff -r`.
- The same four scripts into the default out-root.
- `rm experiments/results/phase-16/6-factory/human-fill.csv`.
- `python3 -B experiments/evaluation/regenerate.py pre-freeze-2 --against tree`.
- No AWS, Anthropic or Voyage call, no sbt, no git write.

TEST RESULTS:

1. Ratings (group 4)
- The human file's 12 rows match `rating-sheet.csv` in item_id, question and answer (0 differences). The sheet sha256 is still 85ebdd9c…ccebbf.
- The H-11 groups each have identical usefulness and clarity (the script exits 2 otherwise).
- ratings-groups.csv: G1 R01/R11 (phase 15, 5, 4); G2 R02/R12 (phase 14, 5, 3); G3 R03/R04/R07/R08 (phase 15, 5, 4); G4 R05/R09/R10 (phase 15, 2, 2); G5 R06 (phase 15, 1, 4).
- Per figure (the two phases are never pooled):

| figure | items | groups | usefulness: mean over items / over groups | clarity: mean over items / over groups |
|---|---|---|---|---|
| phase15 (primary) | 10 | 4 | 3.7 / 3.25 | 3.4 / 3.5 |
| phase14 (separate) | 2 | 1 | 5.0 / 5.0 | 3.0 / 3.0 |

- Every ratings measure's note says the 12 ratings are not independent (H-11), and states the H-8 limit (24 h TTL, export not made in time). The H-8 text was already in `rating_sheet.items`.

2. Repair rounds (group 6, H-12)
- Human values: phase 05 = 3, phase 14 = 0, phase 15 = 1.
- They are marked human-supplied in counts.csv, in the `stated_rounds_source` column of plot-repair-rounds.csv (the PNG has hatched bars), and in summary.json (`g6.repair_rounds_human_supplied` and `g6.repair_rounds_by_phase`).
- A row outside the script's own slots is an error (exit 2).
- Cross-checks (exact equality; the human values are not changed):

| phase | human | file-name max `repair-NN` | repair-named agent reports |
|---|---|---|---|
| 05 | 3 | 2 (DISAGREE) | 3 (agree) |
| 14 | 0 | 0 (agree) | 4 (DISAGREE) |
| 15 | 1 | 1 (agree) | 7 (DISAGREE) |

- HAG is now "not derived (needs human judgment)". No "HUMAN AT GATE" or "at the gate" wording remains in the group 6 outputs.
- `not-derived.csv` has 75 rows; the columns are count_id, phase, agent, needs, where_to_look. `human-fill.csv` is gone from the results folder.
- Unchanged figures: first-pass upper bound 32/76, BLOCKED-ON 46, guard-block lines 35, finding counts (MAJOR 64 and the rest).

3. Masked-values scan
- The tokens come from `scripts/archive-evidence.sh` step 5/7 and `sc_mask_registry` in `scripts/lib/common.sh`: `<account-id>`, `<registry>`, `<bucket:NAME>`. The `<bucket:NAME>` token is from `run-bounded-pipeline.sh`.
- 1,814 files were scanned (all 8 group lists hash-verified; the union equals INPUTS.sha256). 82 files hold a token.
- 13,716 occurrences:
  - by token: `<account-id>` 13,679; `<bucket:*>` 35; `<registry>` 2.
  - by context: hex-adjacent 162; account-context 47; other 13,507.
- The 162 hex-adjacent occurrences are in 4 group E files:
  - `02-per-mode-group.json` 9 (jobId 7, queryId 2)
  - `04-spend-E-per-request.tsv` 2
  - `04-spend-E.json` 2
  - `05-audit-scan-masked.json` 149 (evidenceId, contentHash, textHash, planId, claimId, answerSha256, questionSha256 and others)
- `EvidenceBundle.json` has no hex-adjacent token. It holds the full queryIds unmasked, while the E collection files hold them masked. That is why the E queryId link in group 4 broke.
- The three new files contain 0 unmasked 12-digit numbers.

4. Masked-join table
- It has 68 joins from a manual inventory (stated in the CSV column `inventory_method`, in `summary.json` and in the module text). The masked-key counts are computed from the data.
- Totals: joins inventoried 68; exposed 34; affected 2; hex-adjacent occurrences 162; `only_w1a_affected` = false.
- Outcomes: not exposed 34; exposed, no masked key 32; affected, handled 2; affected, unhandled 0.
- Format of the table: id | script:line | key | token in an input? | masked key values left/right | outcome. Key texts are abbreviated here; the full text is in the CSV.
- Group 1 (not exposed):
  - g1-01 | g1_entity_resolution.py:151 | file name | no | 0/0 | not exposed
  - g1-02 | g1_entity_resolution.py:439 | entity type | no | 0/0 | not exposed
  - g1-03 | g1_entity_resolution.py:163 | label class | no | 0/0 | not exposed
  - g1-04 | g1_entity_resolution.py:416 | entity type | no | 0/0 | not exposed
- Group 2 (the r4 export holds no token; the RunLedger does):
  - g2-01 | g2_graph.py:167 | file path | no | 0/0 | not exposed
  - g2-02 | g2_graph.py:310 | vertex id | no | 0/0 | not exposed
  - g2-03 | g2_graph.py:337 | (researcher id, work id) | no | 0/0 | not exposed
  - g2-04 | g2_graph.py:456 | edge id | no | 0/0 | not exposed
  - g2-05 | g2_graph.py:360 | window label | no | 0/0 | not exposed
  - g2-06 | g2_graph.py:341 | work vertex id | no | 0/0 | not exposed
  - g2-07 | g2_graph.py:497 | work id | no | 0/0 | not exposed
  - g2-08 | g2_graph.py:555 | vertex id | no | 0/0 | not exposed
  - g2-09 | g2_graph.py:600 | work vertex id | no | 0/0 | not exposed
  - g2-10 | g2_graph.py:618 | counter name | no | 0/0 | not exposed
  - g2-11 | g2_graph.py:577 | run id | no | 0/0 | not exposed
  - g2-12 | g2_graph.py:690 | spec name | no | 0/0 | not exposed
  - g2-13 | g2_graph.py:695 | spec name | no | 0/0 | not exposed
  - g2-14 | g2_graph.py:713 | run id prefix and stage | yes | 0/0 | exposed, no masked key
  - g2-15 | g2_graph.py:1027 | run id prefix | yes | 0/0 | exposed, no masked key
- Group 3:
  - g3-01 | g3_retrieval.py:88 | question sha256 / T number | no | 0/0 | not exposed
  - **g3-02 | g3_retrieval.py:156 | questionSha256 against question hash | yes | 6/0 | affected, handled (12-character wildcard, each masked hash matches exactly one question; W1-A)**
  - g3-03 | g3_retrieval.py:169 | (mode, question index) plus time; the index comes from g3-02 | yes | 0/0 | exposed, no masked key
  - g3-04 | g3_retrieval.py:191 | (qidx, mode, repeat) | no | 0/0 | not exposed
  - g3-05 | g3_retrieval.py:212 | (mode, qidx, repeat) | no | 0/0 | not exposed
  - g3-06 | g3_retrieval.py:248 | target vector key | yes | 0/0 | exposed, no masked key
  - g3-07 | g3_retrieval.py:250 | target researcher id | yes | 0/0 | exposed, no masked key
- Group 4:
  - g4-01 | g4_answers.py:211 | benchmark question id | no | 0/0 | not exposed
  - g4-02 | g4_answers.py:238 | evidenceId | yes | 0/0 | exposed, no masked key
  - g4-03 | g4_answers.py:562 | questionSha256 against committed question hash | yes | 0/0 | exposed, no masked key
  - g4-04 | g4_answers.py:310 | (bundle_id, query_id) | yes | 0/0 | exposed, no masked key
  - g4-05 | g4_answers.py:348 | queryId (window 1) | yes | 0/0 | exposed, no masked key
  - **g4-06 | g4_answers.py:357 | queryId, E spend row against the audit bundles | yes | 2/0 | affected, handled (fallback by nearest start time, join g4-07)**
  - g4-07 | g4_answers.py:376 | start time against createdAt | yes | 0/0 | exposed, no masked key
  - g4-08 | g4_answers.py:387 | createdAt (D) | yes | 0/0 | exposed, no masked key
  - g4-09 | g4_answers.py:392 | queryId (F) | yes | 0/0 | exposed, no masked key
  - g4-10 | g4_answers.py:402 | queryId (smoke, block C) | yes | 0/0 | exposed, no masked key
  - g4-11 | g4_answers.py:548 | queryId (session scan against masked copy) | yes | 0/0 | exposed, no masked key
  - g4-12 | g4_answers.py:558 | queryId (rating item) | yes | 0/0 | exposed, no masked key
  - g4-13 | g4_answers.py:810 | (mode, group) cell | yes | 0/0 | exposed, no masked key
  - g4-14 | g4_answers.py:831 | (mode, group, qidx, repeat) | yes | 0/0 | exposed, no masked key
  - g4-15 | g4_answers.py:915 | item_id | no | 0/0 | not exposed
  - g4-16 | g4_answers.py:927 | item_id (groups) | no | 0/0 | not exposed
- Group 5:
  - g5-01 | g5_performance.py:141 | concurrency level | no | 0/0 | not exposed
  - g5-02 | g5_performance.py:218 | gateway status and length | no | 0/0 | not exposed
  - g5-03 | g5_performance.py:273 | alarm name | no | 0/0 | not exposed
  - g5-04 | g5_performance.py:360 | interval label | no | 0/0 | not exposed
  - g5-05 | g5_performance.py:480 | task id | yes | 0/0 | exposed, no masked key
  - g5-06 | g5_performance.py:514 | attempt, source and time | yes | 0/0 | exposed, no masked key
  - g5-07 | g5_performance.py:551 | run label F2 | no | 0/0 | not exposed
  - g5-08 | g5_performance.py:552 | summary phrase | yes | 0/0 | exposed, no masked key
  - g5-09 | g5_performance.py:612 | run label | yes | 0/0 | exposed, no masked key
  - g5-10 | g5_performance.py:615 | (label, step name) | yes | 0/0 | exposed, no masked key
  - g5-11 | g5_performance.py:656 | cost-log phrase | no | 0/0 | not exposed
- Group 6:
  - g6-01 | g6_factory.py:107 | agent name | yes | 0/0 | exposed, no masked key
  - g6-02 | g6_factory.py:143 | agent name | yes | 0/0 | exposed, no masked key
  - g6-03 | g6_factory.py:310 | (phase, agent) | yes | 0/0 | exposed, no masked key
  - g6-04 | g6_factory.py:318 | (phase, agent) | yes | 0/0 | exposed, no masked key
  - g6-05 | g6_factory.py:263 | phase number | yes | 0/0 | exposed, no masked key
  - g6-06 | g6_factory.py:272 | phase against `repair-NN` | yes | 0/0 | exposed, no masked key
  - g6-07 | g6_factory.py:297 | (count_id, phase, agent) | no | 0/0 | not exposed
  - g6-08 | g6_lib.py:9 | phase number in path | yes | 0/0 | exposed, no masked key
- Group 7:
  - g7-01 | g7_reproducibility.py:133 | two-digit file prefix | yes | 0/0 | exposed, no masked key
  - g7-02 | g7_reproducibility.py:144 | relative path | yes | 0/0 | exposed, no masked key
  - g7-03 | g7_compare.py:89 | JSON leaf path | yes | 0/0 | exposed, no masked key
  - g7-04 | g7_reproducibility.py:103 | planName | no | 0/0 | not exposed
  - g7-05 | g7_reproducibility.py:228 | file name | no | 0/0 | not exposed
  - g7-06 | g7_reproducibility.py:212 | pair id extra/08 | no | 0/0 | not exposed
  - g7-07 | g7_reproducibility.py:194 | line prefix | no | 0/0 | not exposed

5. Wilson wording (task 4). I changed no value. `g4_util.wilson` now takes a `unit` argument; the default stays "claims".
- Group 5, 15 measures `d.cN.error_rate.*`: "requests" (was "claims").
- Group 4, 4 measures: "questions" (replay planner operation accuracy, replay resolution and abstention accuracy, abstention precision, abstention recall).
- Group 4, 1 measure `aws.e.repeat_agreement`: "answer pairs".
- Group 4, 13 measures keep "claims", which is correct.
- Groups 1 and 3 intervals name no unit.

6. Inputs, determinism, regeneration
- `inputs.py build`: 1,814 files. `check`: 0 differences. `sha256sum -c --quiet`: OK.
- g4, g5, g6 and g7 run twice into scratch: `diff -r` identical.
- `regenerate.py pre-freeze-2 --against tree`, full stdout:
```
regenerate: label=pre-freeze-2 against=tree groups=g1,g2,g3,g4,g5,g6,g7
g1: g1_entity_resolution.py rc=0
g2: g2_graph.py rc=0
g3: g3_retrieval.py rc=0
g4: g4_answers.py rc=0
g5: g5_performance.py rc=0
g6: g6_factory.py rc=0
g7: g7_reproducibility.py rc=0
files regenerated: 85
files in baseline (tree): 85
equal: 85
differing: 0
missing in baseline (regenerated only): 0
missing in regenerated (baseline only): 0
RESULT: ALL EQUAL
```
- Output scan (81 non-PNG files, 6 PNGs skipped), using my own re-implementation of the W1-D checks because the W1-D `scan.py` is in another scratch folder I may not touch:
  - 12-digit numbers outside hashes 0
  - emails 0
  - `/home/` 0
  - `/tmp/` 0
  - `/mnt/` 1 (6-factory/evidence-4.csv:149, the known hit, left in place)
  - ANTHROPIC 0
  - VOYAGE_API 0
  - AKIA 0
  - key-shaped `sk-` 0

VALIDATION RESULTS: The ratings join, the groups check, the human-counts slot check and the join-line check (all 68 cited lines contain their code text) pass. For both affected joins I checked the figures:
- g4-06: the two spend rows are fused/G/q1/r0 and vector/G/q1/r0 (2 of 96 E rows). The wildcard match of each masked queryId against `EvidenceBundle.json` gives exactly one bundle, and it is the same queryId that the time-based fallback attributed in `aws-answers.csv` (rule "nearest start time", 0.30 s and 1.40 s). The figures are unchanged. The 2 answers carry the weaker rule text, and `aws-set-definition.json` lists them as notes. The cause is that the E collection files were masked with a looser rule than `EvidenceBundle.json`, which keeps the unmasked ID.
- g3-02: 6 audit bundles (question 11) are handled by the wildcard in `qidx_of`; no change.

ASSUMPTIONS:
- Mask tokens are `<account-id>`, `<registry>` and `<bucket:NAME>`. The third masks bucket names, not account numbers; I included it as part of the full set.
- Hex-adjacent takes priority over account-context when both apply.
- Joins are inventoried at one row per distinct place. Within-file grouping, de-duplication and sorting, and line citations found by text search, are not joins (stated in the file).
- Masked-key counts are computed only in files that hold a token. A side with no token file has 0 by construction.
- For the audit's file set, I chose to verify all 8 group lists through `inputcheck` and require their union to equal INPUTS.sha256, rather than extend `g7.list`. This avoids changing g7's input set.
- Phase 14 means `createdAt` before 2026-11-26, as before.

RISKS:
- Guard blocks, none worked around:
  1. K2 on a `grep` whose pattern held `set(` (I used the Read tool).
  2. K1 on a relative `[` glob in a shell loop (I used a script file).
  3. X1 on a `python3 -` heredoc that read output files (I used a script file).
- The auto-mode classifier also denied one `python3` heredoc that I tried in order to edit `g6_factory.py`. That was my error against the Write/Edit-only rule. No change was made, and I redid the edit with Edit. All source files were changed only with Write or Edit.
- Stale scratch trees under /tmp/claude-1001/p16-regen (pre-freeze-1, t1, t3, t4) still hold a `human-fill.csv` from earlier runs. I did not touch them because they are not my scratch folders. The new regenerated tree pre-freeze-2 and the results folder hold none.
- In `evidence-7.csv`, the empty columns `human_unsafe_or_false_block` and `human_note` keep their old names. I did not rename them because the order did not list them.
- The "handled" label for g4-06 rests on my check above. The CSV text describes the fallback rule only, and the check is not part of the regenerated output.
- Line numbers in the join inventory are valid for the current scripts. Any edit to a cited script before the freeze needs them re-checked. The order of the join lines in `g7_reproducibility.py` was kept stable by a local import.
- The ratings are 12 non-independent ratings (5 groups) from one rater; this is stated in every ratings measure.

MANUAL ACTION REQUIRED: Decide how the write-up states the g4-06 finding. Then order the freeze (`freeze.py`, then `regenerate.py post-freeze-1 --against sha256sums`) in a separate run.

BLOCKED-ON OWNER: orchestrator

BLOCKED-ON EVIDENCE: experiments/results/phase-16/7-reproducibility/masked-joins.csv, row g4-06 (experiments/evaluation/g4_answers.py:357, `if r["queryId"] in by_q:`), with 2 masked queryId values in docs/agent-runs/phase-15/evidence/p15-w2/experiments/exp-e-retrieval-modes-2rep-extra/04-spend-E-per-request.tsv (fused/G/q1/r0 and vector/G/q1/r0). `summary.json` measure `g7.masked.only_w1a_affected` = false and `g7.masked.joins_affected` = 2 (g3-02, g4-06). I did not change the logic of group 4.

NEXT GATE: Orchestrator check of this report and of the 7-reproducibility outputs; then the freeze run (W1-F).

Run record:
- Repository HEAD 062bc7b; working tree has only the untracked experiments/evaluation/ and experiments/results/phase-16/.
- Inputs: human-ratings.csv sha256 bf40762b…1f0b (12 rows); human-factory-counts.csv sha256 cdcdd28f…faff5 (3 rows); rating-sheet.csv 85ebdd9c…ccebbf.
- INPUTS.sha256: 1,814 entries.
- Run IDs: regenerate label pre-freeze-2 (scratch /tmp/claude-1001/p16-regen/pre-freeze-2); determinism runs in /tmp/claude-1001/p16-w1e/a and /b.
- Region: not applicable, local only (no AWS). Date: 2026-11-29.

Raw result locations: experiments/results/phase-16/{1-entity-resolution, 2-graph, 3-retrieval, 4-answers, 5-performance, 6-factory, 7-reproducibility}/, INPUTS.sha256, ENVIRONMENT.txt. The inputs are read-only under docs/agent-runs/.

Observed measurements: see TEST RESULTS above.

Failed runs: none. The one error-and-fix is the denied heredoc attempt listed under RISKS.

---
Orchestrator check (2026-11-29):
- sha256 recomputed: `human-ratings.csv` bf40762b…1f0b, `human-factory-counts.csv` cdcdd28f…faff5,
  `rating-sheet.csv` 85ebdd9c…ccebbf. `6-factory/human-fill.csv` no longer exists.
- Ratings means recomputed by hand from `human-ratings.csv`: Phase 15 usefulness 37/10 = 3.7 over items and
  13/4 = 3.25 over groups; clarity 34/10 = 3.4 and 14/4 = 3.5. Phase 14 5 and 3. Equal to the report.
- g4-06, checked independently. In `04-spend-E-per-request.tsv` lines 4 and 68, each queryId has `<account-id>`
  in place of a 12-digit run. Each one, with that run restored, is the full queryId on `4-answers/aws-answers.csv`
  lines 10 and 74, which the nearest-start-time fallback attributed. So the fallback picked the right bundle for
  both rows, and no figure changes. Orchestrator decision D-W1E-1: g4-06 is "affected, handled". The write-up states
  that two joins were affected (g3-02, g4-06), both handled, no figure changed. W1-F adds the wildcard cross-check
  to the regenerated outputs before the freeze, so the confirmation is frozen evidence, not only this check.
