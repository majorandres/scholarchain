# ScholarChain evaluation (Phase 16)

This document reports the Phase 16 evaluation of ScholarChain, written from the frozen raw outputs in
[`experiments/results/phase-16/`](../experiments/results/phase-16/). It follows decision Y10 in
[`agent-runs/phase-16/prompt.md`](agent-runs/phase-16/prompt.md). Every group has three parts, kept apart:

- **Method**: what was measured and how.
- **Measured**: numbers, intervals and plots. Facts only, each linked to its raw file.
- **Interpretation**: what the facts may mean. Anything not shown by the data is labelled HYPOTHESIS or unverified.

Missing data (section 9) and threats to validity (section 10) follow the seven groups, which are sections 2 to 8.

## 1. Introduction

### 1.1 What was evaluated

| Group | Subject | Main inputs |
|---|---|---|
| 1 | Entity resolution on the frozen Phase 5 gold set | `docs/agent-runs/phase-05/b3-results-final/` |
| 2 | Graph correctness of the Neptune load export of the local 102k-work run (r4) | `modules/spark/target/w3-r4/` export |
| 3 | Retrieval (recall at K, MRR) in Phase 15 experiment E | Phase 15 archive, E audit scan |
| 4 | Answer quality: the Phase 9 recorded replay, the Phase 9 live runs, and the Phase 15 AWS queries | replay log, audit tables, Phase 15 archive |
| 5 | Performance and elasticity (experiments B, C, D, F-api) | Phase 15 archive |
| 6 | The agentic software factory, mined from `docs/agent-runs/phase-00` to `phase-15` | Markdown reports |
| 7 | Reproducibility | clean-checkout log, pipeline replay, deploy records, regeneration |

Phase 16 made no AWS, Anthropic or Voyage call (decisions Y1 and Y12, cost $0). Every input was already on disk. A
measure that needed data nobody collected is listed as "not measured" in [section 9](#9-missing-data), and was not
estimated.

### 1.2 The freeze

| Item | Value | Source |
|---|---|---|
| Frozen files | 88 | [`SHA256SUMS`](../experiments/results/phase-16/SHA256SUMS) |
| sha256 of `SHA256SUMS` | `b7caaad4d0869ff4b90a921571730df7be32137fa10160930f5958c4b0ec71fa` | observed by documentation-engineer (below); same value in the [validation log](agent-runs/phase-16/logs/phase-16-validation.log), section 2 |
| Input hashes | 1,814 entries | [`INPUTS.sha256`](../experiments/results/phase-16/INPUTS.sha256) |
| Repository commit | `062bc7b` | work order; validation log section 1 |
| Environment | Python 3.10.12; Linux 6.18.58.1 (WSL2, x86_64); matplotlib 3.10.6; numpy 2.2.6; jq 1.6 | [`ENVIRONMENT.txt`](../experiments/results/phase-16/ENVIRONMENT.txt) |

Replayed by documentation-engineer on 2026-11-29: `sha256sum -c --quiet SHA256SUMS` in the results folder gave exit
code 0 (no output), and `sha256sum SHA256SUMS` gave the value above. `wc -l` gave 88 lines for `SHA256SUMS` and 1,814
for `INPUTS.sha256`.

To regenerate every table and plot and compare it with the freeze (not replayed by documentation-engineer; its
archived result is in [section 8](#8-group-7-reproducibility), 8.2):

```text
python3 -B experiments/evaluation/regenerate.py <label> --against sha256sums
```

### 1.3 Evidence labels (instructor condition A11)

| Label | Meaning in this document |
|---|---|
| `local` | Computed from local files: the Phase 5 gold set, the r4 export, the Phase 9 recorded replay. The raw files call the replay `local`; its world is a fixture world (see 5.1). |
| `local-live` | The human's live Phase 9 `ask` runs on the r4 graph. Never pooled with the replay. |
| `fixture` | A figure from a test fixture, cited and not recomputed (Phase 8 `BenchmarkSpec`, the known-graph tests). |
| `aws` | Evidence archived from the Phase 15 AWS runs. Nothing was fetched from AWS in Phase 16. |

A11 also says the 102k local run is extra evidence only
([instructor approval](agent-runs/instructor-approval-2026-11-19.md), row A11).

### 1.4 How the spec gate is met

| Gate item | How | Limit |
|---|---|---|
| Evaluation data is not produced by the prompt that wrote the answer, without independent review | The deterministic verifier (code, not a prompt) gives the claim verdicts in group 4. On top of it, a human rated usefulness and clarity ([5.4](#54-measured-human-ratings)). | One rater, 12 answers (H-8, H-11). See [section 10](#10-threats-to-validity). |
| Benchmark questions and labels are versioned | [`INPUTS.sha256`](../experiments/results/phase-16/INPUTS.sha256) holds the hash of every input, including `labels-v2-corrected.csv`, `benchmark-v1.jsonl`, `world.json`, `recording-v1.jsonl` and `load-tests/questions-e.txt`. Each script refuses to run if a hash differs. | |
| Measured facts apart from interpretation | Each group has separate Measured and Interpretation subsections. | |
| Negative results stay | See the list in 1.5. | |

The review of this document against the raw files (decision Y11, Wave 3) has happened: the verdict in
[`review-report.md`](agent-runs/phase-16/review-report.md) is REQUEST_CHANGES (parts A and B, no reported point value
wrong). This text is the Wave 4 repair round. The re-review is saved as
[`review-report-2.md`](agent-runs/phase-16/review-report-2.md) (APPROVE; its findings N-2 to N-9 were applied in
Phase 17 Part B, wave B1-c). Raw outputs stay frozen (decision H-18, no `-v2` folder), so the defects the review
found in them are listed in [10.11](#1011-known-defects-in-the-frozen-raw-outputs-not-fixed-y9) as **known limits,
not fixed in Phase 17** (the human's decision: no script change, no `-v2` folder, no experiment-engineer wave).

### 1.5 Negative results kept in this document

- LLM-adjudicated researcher recall 0.025 ([2.2](#22-measured)); work precision and F1 undefined.
- Experiment D: 429 responses and shedding at c10 and c50, and no API scale-out ([6.2](#62-measured)).
- F-api attempt 1 failed; C run 1 failed; C run 2 ended RUNNER-FAILED ([6.2](#62-measured)).
- F-api attempt 2: 8 of the 60 load requests got HTTP 500 during the outage, and of the 60 replays 1 ended
  "202 FAILED". The other 8 returned "202 QUEUED" as new jobs, which later SUCCEEDED
  ([incident record](incidents/2026-11-28-f-api-task-stop.md), timeline; [6.2](#62-measured)).
- The two 50k runs differ in S3 sizes in 18 of 40 leaves ([8.2](#82-measured), [10.8](#108-a-reproducibility-finding-the-two-50k-runs-differ-in-s3-sizes-h-15-c-7)).
- Deploy checks `p15-w1-analytics-on` FAIL at apply and `p15-w2-runtime-on` DEPLOYED-SMOKE-FAILED ([8.2](#82-measured)).
- 15 TEAM_SIZE numerical misses and abstention precision 8 of 11 in the replay ([5.2](#52-measured)).
- Low ratings for the abstentions ([5.4](#54-measured-human-ratings), [5.5](#55-interpretation-of-the-ratings)).
- The reviewer findings, including one BLOCKER ([7.2](#72-measured)).
- Instructor condition A10 not met on the strict basis ([section 10](#10-threats-to-validity)).
- The B-4core cluster cost about $0.3 more than its manifest estimate (cost log line 59, "about +$0.3"; an
  overrun, kept as a negative result in [6.2](#62-measured)).

---

## 2. Group 1: Entity resolution

### 2.1 Method

Label: `local`. Nothing in entity resolution was rerun, tuned or changed (A8). The scripts read the frozen Phase 5
evaluation (`evaluation.json`, `labels-v2-corrected.csv`, `llm-path.json`) and its checksums. Per-pair rows were not
read. The F1 bootstrap resamples from the confusion-matrix multiset.
Definitions are in [`summary.json`](../experiments/results/phase-16/1-entity-resolution/summary.json):

- Precision = accepted labelled matches / accepted pairs. Interval: Wilson 95 %.
- Recall (candidate pairs) = accepted labelled matches / labelled matches that have a decision record. Interval: Wilson 95 %.
- Recall (decided) = accepted labelled matches / labelled matches that are not UNRESOLVED.
- F1 = harmonic mean of precision and recall among candidate pairs. Interval: percentile bootstrap, 10,000 resamples,
  seed 160001 plus the scope name; the number of defined replicates is stated where it is below 10,000.
- Hard negative = a labelled non-match that reached the candidate stage (it has a decision record, any outcome).
  Pairs in `exact_group_check` have no decision record and are reported apart.
- Coverage = (labelled pairs - UNRESOLVED) / labelled pairs. Unresolved rate = UNRESOLVED / labelled pairs.

The gold set has 294 labelled pairs; 5 labelled "unsure" (2 researcher, 3 work) were left out of every confusion
matrix cell and every denominator, and were not imputed. 289 pairs were scored: 159 researcher, 9 researcher
`exact_group_check`, 96 work and 25 work `exact_group_check`
(`limitsOf289Pairs` and `unsurePairs` in the summary). The script found the results equal to Phase 5 (`equalsPhase5`
true) and the frozen Phase 5 files equal to their checksums.

### 2.2 Measured

Researcher pairs, label `local`. Source: [`scope-table.csv`](../experiments/results/phase-16/1-entity-resolution/scope-table.csv)
and [`summary.json`](../experiments/results/phase-16/1-entity-resolution/summary.json) (ids `g1.researcher.<scope>.<measure>`).

| Path | Pairs | Pos. | Neg. | Hard neg. | Precision (Wilson 95 %, n accepted) | Recall, candidate (Wilson 95 %, n) | F1 (bootstrap 95 %) | Coverage | Unresolved |
|---|---|---|---|---|---|---|---|---|---|
| all | 159 | 90 | 69 | 69 | 1.000 (0.912 to 1.000, n=40) | 0.444 (0.346 to 0.547, n=90) | 0.615 (0.509 to 0.707) | 0.704 | 0.296 |
| exact_id | 10 | 0 | 10 | 10 | undefined (0 accepted) | undefined (0 positives) | undefined | 1.000 | 0.000 |
| deterministic_bibliographic | 20 | 20 | 0 | 0 | 1.000 (0.832 to 1.000, n=19) | 0.950 (0.764 to 0.991, n=20) | 0.974 (0.919 to 1.000) | 1.000 | 0.000 |
| probabilistic | 70 | 30 | 40 | 40 | 1.000 (0.839 to 1.000, n=20) | 0.667 (0.488 to 0.808, n=30) | 0.800 (0.655 to 0.906) | 1.000 | 0.000 |
| llm_adjudicated | 59 | 40 | 19 | 19 | 1.000 (0.207 to 1.000, n=1) | **0.025** (0.004 to 0.129, n=40) | 0.049 (0.043 to 0.162 over the 6,433 defined replicates; zero-filled sensitivity 0.000 to 0.150) | 0.203 | 0.797 |
| exact_group_check | 9 | 7 | 2 | 0 | 0.778 (0.453 to 0.937, n=9) | 1.000 (0.646 to 1.000, n=7) | 0.875 (0.615 to 1.000) | 1.000 | 0.000 |

The primary F1 interval of the `llm_adjudicated` row conditions on the 6,433 of 10,000 bootstrap resamples that have a
defined F1 (at least one accepted pair and one match); 3,567 resamples had none and are dropped. The raw file's
sensitivity, which counts a resample with matches but no accepted pair as F1 = 0, gives 0.000 to 0.150
([`scope-table.csv`](../experiments/results/phase-16/1-entity-resolution/scope-table.csv) columns `f1_zero_filled_*`;
`g1.researcher.llm_adjudicated.f1`). The primary interval therefore excludes 0 only because of that conditioning.

In `exact_group_check` the 2 accepted non-matches are the only 2 false positives in the gold set (`crossChecks` in the
summary). The LLM path's recall among decided pairs is 0.333 (0.061 to 0.792, n=3, `g1.researcher.llm_adjudicated.recall_decided`).

Work pairs, label `local`. Source: same files (ids `g1.work.<scope>.<measure>`).

| Path | Pairs | Pos. | Neg. | Hard neg. | Precision | Recall, candidate (Wilson 95 %, n) | F1 | Coverage | Unresolved |
|---|---|---|---|---|---|---|---|---|---|
| all | 96 | 1 | 95 | 95 | undefined (0 accepted) | 0.000 (0.000 to 0.793, n=1) | undefined | 0.823 | 0.177 |
| exact_id | 23 | 1 | 22 | 22 | undefined | 0.000 (0.000 to 0.793, n=1) | undefined | 1.000 | 0.000 |
| deterministic_bibliographic | 0 | 0 | 0 | 0 | undefined | undefined | undefined | undefined | undefined |
| probabilistic | 13 | 0 | 13 | 13 | undefined | undefined (0 positives) | undefined | 1.000 | 0.000 |
| llm_adjudicated | 60 | 0 | 60 | 60 | undefined | undefined (0 positives) | undefined | 0.717 | 0.283 |
| exact_group_check | 25 | 25 | 0 | 0 | 1.000 (0.867 to 1.000, n=25) | 1.000 (0.867 to 1.000, n=25) | 1.000 (1.000 to 1.000) | 1.000 | 0.000 |

The single labelled work match in the `all` scope was REJECTED. 78 labelled work non-matches were REJECTED and 17
were UNRESOLVED ([`confusion-matrices.csv`](../experiments/results/phase-16/1-entity-resolution/confusion-matrices.csv)).
Researcher confusion matrix (`all`, label `local`): matches ACCEPTED 40, REJECTED 2, CONFLICT 11, UNRESOLVED 37;
non-matches ACCEPTED 0, REJECTED 59, CONFLICT 0, UNRESOLVED 10. The full matrices for every scope are in that file.

Population context, label `local` (not the labelled sample; the review queue over-samples the uncertain band):

| Measure | Value | Source id |
|---|---|---|
| Researcher unresolved rate over all decisions of the resolve run | 0.003989 (47,883 of 12,002,394) | `g1.researcher.population_unresolved_rate` |
| Work unresolved rate over all decisions | 0.066148 (17 of 257) | `g1.work.population_unresolved_rate` |
| LLM abstention rate, researcher (abstain plus invalid response, of 241 answers applied) | 0.838174 | `g1.researcher.llm_abstention_rate` |
| LLM abstention rate, work (n=60) | 0.283333 | `g1.work.llm_abstention_rate` |

![Researcher precision and recall per path, with Wilson 95 % intervals (local)](../experiments/results/phase-16/1-entity-resolution/researcher-precision-recall-by-path.png)

Plot data: [`researcher-precision-recall-by-path.csv`](../experiments/results/phase-16/1-entity-resolution/researcher-precision-recall-by-path.csv).

### 2.3 Interpretation

- Where the system accepts a researcher pair it is right on this sample: 40 of 40 accepted, but the lower bound is
  0.912 and the set is small.
- Recall among candidate pairs is low overall (0.444) because 37 of 90 labelled researcher matches are UNRESOLVED and
  11 are CONFLICT. The system keeps uncertainty instead of merging.
- The LLM-adjudicated path is a negative result: 1 of 40 labelled matches accepted (recall 0.025). The raw file does
  not say why. It does show 37 of 40 UNRESOLVED and the population abstention rate of 0.838.
- Work precision, recall and F1 are mostly undefined. The gold set has one labelled work match in the scored paths,
  so the work results say little about work matching.
- The 25-pair work `exact_group_check` result (1.000) is a cluster-level check without decision records. It is not
  comparable to the candidate-pair metrics.

---

## 3. Group 2: Graph correctness

### 3.1 Method

Label: `local` (r4 run, graph run `sc-run:v1:08187dc4...`, dataset snapshot `dblp.xml.2026-11-01`, export
`export/neptune`, not the older `export.phase7`). The scripts read the Neptune load CSVs and the coauthor evidence shards, streaming
(1,046 files in all, including the evidence shards, all equal to `load-manifest.json`; `neptuneAndEvidenceFiles` in the
[group 2 summary](../experiments/results/phase-16/2-graph/summary.json)). Checks:

- referential integrity: every edge endpoint exists, per edge label, and endpoint labels conform to the export code;
- duplicate vertex IDs, edge IDs, and `(unordered pair, window)` repeats; self-pairs; canonical order of coauthor pairs;
- orphans: vertices with no incident edge;
- coauthor-edge support: for each `COAUTHORED_WITH` edge, the full supporting-work list from its evidence shard is
  non-empty, has no duplicate, matches `supportingWorkCount`, every work exists as a Work vertex with a year inside
  the window, and both endpoints are authors of every work. A negative control pairs each edge with a work taken from
  the previous evidence line;
- provenance audit: 30 edges, the 30 with the smallest sha256 of `p16-g2-provenance-v1:` plus the edge ID (fixed rule),
  traced through 7 steps from the edge row to the DBLP source key and the dataset snapshot;
- a recount of 34 items against `export-report.json`;
- known-graph tests: cited from `docs/agent-runs/phase-11/coverage-map.md` rows 7 and 8, not rerun;
- the 50k AWS run: only the loader verification, cited (H-1; the 50k export is not on disk).

The task text said an edge endpoint may be a Researcher or an AuthorMention. In this export every `COAUTHORED_WITH`
endpoint is a Researcher vertex. The 51,427 unresolved mentions are their own Researcher vertices with `sc-mention:`
IDs (C-2; [`coauthor-endpoint-classes.csv`](../experiments/results/phase-16/2-graph/coauthor-endpoint-classes.csv)).

### 3.2 Measured

Sources: [`summary.json`](../experiments/results/phase-16/2-graph/summary.json) and the CSVs named below. Label `local`
unless stated.

| Check | Result | n | Source |
|---|---|---|---|
| Referential integrity, all 7 edge labels | 1.0 for each (0 missing endpoints; `COAUTHORED_WITH` 2,600,504; `AUTHORED` 575,629; `RESOLVES_TO` 837,066; `AFFILIATED_WITH` 280,736; `HAS_TOPIC` 227,637; `DERIVED_FROM` 101,964; `PUBLISHED_IN` 101,964) | edges per label | `g2.referential_integrity.*`, [`referential-integrity.csv`](../experiments/results/phase-16/2-graph/referential-integrity.csv) |
| Endpoint label conformance, 7 labels | 1.0 each | same | `g2.endpoint_label_conformance.*`, [`endpoint-label-crosstab.csv`](../experiments/results/phase-16/2-graph/endpoint-label-crosstab.csv) |
| Duplicate rate: vertex IDs (7 labels), edge IDs (7 labels), `(pair, window)`, from-to | 0.0 each | up to 4,725,500 | `g2.duplicates.*`, [`duplicates.csv`](../experiments/results/phase-16/2-graph/duplicates.csv) |
| Self-pairs in `COAUTHORED_WITH` | 0.0 | 2,600,504 | `g2.self_pairs.coauthored_with` |
| Canonical order of coauthor pairs | 1.0 | 2,600,504 | `g2.canonical_order.coauthored_with` |
| Orphan rate: Researcher, AuthorMention, Work, Topic, DatasetSnapshot | 0.0 each | 241,088; 837,066; 101,964; 1,728; 1 | `g2.orphans.*`, [`orphans.csv`](../experiments/results/phase-16/2-graph/orphans.csv) |
| Orphan rate: Venue | **0.342508** (224 of 654) | 654 | `g2.orphans.Venue` |
| Orphan rate: Institution | **0.046603** | 34,676 | `g2.orphans.Institution` |
| Researchers with no coauthor edge | 0.009963 (2,402 of 241,088) | 241,088 | `g2.orphans.researcher_no_coauthor_edge` |
| Coauthor-edge support rate (all checks pass) | **1.0**: 2,600,504 of 2,600,504 edges; 3,209,815 supporting works examined | 2,600,504 | `g2.coauthor_support.all_checks`, [`coauthor-support.csv`](../experiments/results/phase-16/2-graph/coauthor-support.csv) |
| Support by window | listed per window | | [`coauthor-support-by-window.csv`](../experiments/results/phase-16/2-graph/coauthor-support-by-window.csv) |
| Negative control (mismatched edge and work) | 6.5e-05: 13 of 200,000 mismatched pairs pass the author check | 200,000 | `g2.coauthor_support.negative_control` |
| `AUTHORED` year equals Work year | 1.0 | 575,629 | `g2.authored.year_equals_work_year` |
| Provenance audit, complete 7-step traces | **30 of 30** | 30 | `g2.provenance_audit.complete_traces`, [`provenance-audit-edges.csv`](../experiments/results/phase-16/2-graph/provenance-audit-edges.csv), [`provenance-audit-works.csv`](../experiments/results/phase-16/2-graph/provenance-audit-works.csv) |
| Recount against `export-report.json` | 34 of 34 items equal | 34 | `g2.crosscheck.export_report`, [`crosscheck-export-report.csv`](../experiments/results/phase-16/2-graph/crosscheck-export-report.csv) |

Label `fixture` (cited, not rerun): known-graph tests for degree, component, path, community, bridge and k-core. The
18 named tests are listed in [`known-graph-tests.csv`](../experiments/results/phase-16/2-graph/known-graph-tests.csv)
(`g2.known_graph_tests.degree_component_path_community_bridge_kcore`). The Phase 15 block-A `sbt check` log shows
KnownGraphReadSpec 0 failed of 18, P11EmptyInputSpec 0 of 11, R2OversizeSpec 0 of 10, Wave1Spec 0 of 20 and Wave2Spec
0 of 23 (each seen twice in the log).

Label `aws` (cited from the loader's own verification, not computed in Phase 16):

| Item | Value | Source id |
|---|---|---|
| 50k B-4core load, labels checked | 12 of 12 counts equal | `g2.aws50k.verify_labels_checked` |
| 50k B-4core load, edges sampled | 200, with 0 failures | `g2.aws50k.verify_edges_sampled`, `g2.aws50k.verify_failures` |
| 50k B-4core load, vertices and edges loaded | 8,306,611 and 19,796,466 | `g2.aws50k.vertices_loaded`, `g2.aws50k.edges_loaded` |

These come from `docs/agent-runs/phase-15/human-approvals.md` line 101 and the run ledger. Line 163 of that file is
the window-1 (10k) loader, not the 50k run (C-3; `g2.aws10k.window1_loader_verification`, described only).

### 3.3 Interpretation

- On the r4 export, referential integrity, duplicates and coauthor support show no defect. The negative control shows
  that the author check can fail: 13 of 200,000 mismatched pairs passed, against all true pairs.
- The Venue orphans (224 of 654) are venues that no exported work uses. The raw note says the venue table is exported
  unfiltered. This is a property of the export, not shown here to be an error.
- The support check proves that the stored evidence agrees with the stored authorship. It does not check the
  authorship against the DBLP XML, which is not an input. The provenance audit checks the DBLP source key for
  presence and form only.
- The checks cover the local 102k-work run, which is extra evidence only (A11). For the 50k AWS graph only the
  loader's own count and sampled-edge verification exist. The structural checks were not run on it.

---

## 4. Group 3: Retrieval

### 4.1 Method

Label: `aws`. Experiment E (run `run-20261127T192158Z-69d41a627267`, 2026-11-27 19:21:58Z to 19:32:31Z, state
COMPLETED, commit `69d41a6`) asked 8 "T" questions twice (2 repeats) in each of 3 retrieval modes: graph-only,
vector-only and fused. Each T question names a researcher. The label is the target vector key in the header of
`load-tests/questions-e.txt` (`researcher-profile:<id>:all`). The script reads the ranked semantic entries from the
audit scan. Each request is linked to exactly one audit bundle by mode, question hash, time and repeat order.

- recall@K = share of the 8 T questions whose target key is within the first K returned entries, per repeat. Wilson
  95 % interval, n=8. The mean is over the 2 repeats; its "interval" is the range of the two repeat values.
- MRR = mean reciprocal rank of the target.
- recall@10 is measured. The code caps the entries at 2 x `maxCandidates` = 10, and every fused and vector bundle
  holds 10 entries (C-1; this corrects the plan, which had said recall@10 was not measured).
- Graph-only returns no semantic entries by design, so recall@K is "not applicable" for it. The separate
  "found-target rate" says only that the name resolver found the named researcher. It is never pooled with recall@K.
- Retrieval on the 8 G questions is not measured (H-3, no labels). The T questions are the only labelled set.
- The two repeats are the same 8 questions asked twice, so they are not independent samples. No interval is given
  for the pooled 16 question-repeats (decision H-18; see 4.2).
- Fused and vector-only ranking are the same by construction. In fused mode the runtime runs the graph retrieval and the
  semantic retrieval side by side (`modules/rag/src/main/scala/org/scholarchain/rag/Runtime.scala` lines 115 to 117).
  The semantic call is `deps.semantic.retrieve(question, s.runId)` (lines 305 to 308), which takes nothing from the graph
  stage. The semantic entries of a fused bundle therefore equal those of a vector-only bundle. In
  [`ranked-results.csv`](../experiments/results/phase-16/3-retrieval/ranked-results.csv) the key lists of the fused and the
  vector-only bundle are identical, in the same order, for all 16 (question, repeat) pairs. Two rows of the table below
  are one measurement, not two. Fusion's effect shows in the answers (group 4), not in the ranking.

### 4.2 Measured

Label `aws`. Sources: [`recall-at-k.csv`](../experiments/results/phase-16/3-retrieval/recall-at-k.csv),
[`recall-mrr-by-mode-repeat.csv`](../experiments/results/phase-16/3-retrieval/recall-mrr-by-mode-repeat.csv),
[`summary.json`](../experiments/results/phase-16/3-retrieval/summary.json) (ids `g3.recall_at_<K>.<mode>.<repeat>`, `g3.mrr.<mode>.<repeat>`).

| Mode | recall@1 | recall@3 | recall@5 | recall@10 | MRR |
|---|---|---|---|---|---|
| fused, repeat 0 (n=8) | 1.000 (Wilson 0.676 to 1.000) | 1.000 (same) | 1.000 (same) | 1.000 (same) | 1.000 |
| fused, repeat 1 (n=8) | 1.000 (0.676 to 1.000) | 1.000 | 1.000 | 1.000 | 1.000 |
| fused, mean of the 2 repeats (same 8 questions twice; the raw file labels it n=16) | 1.000 (range of the two repeat values 1.000 to 1.000) | 1.000 | 1.000 | 1.000 | 1.000 |
| vector-only, repeat 0 (n=8) | 1.000 (0.676 to 1.000) | 1.000 | 1.000 | 1.000 | 1.000 |
| vector-only, repeat 1 (n=8) | 1.000 (0.676 to 1.000) | 1.000 | 1.000 | 1.000 | 1.000 |
| vector-only, mean of the 2 repeats (same 8 questions twice; the raw file labels it n=16) | 1.000 (range of the two repeat values 1.000 to 1.000) | 1.000 | 1.000 | 1.000 | 1.000 |
| graph-only | not applicable (no semantic entries in any of 16 bundles) | | | | |

![recall@K for fused and vector-only retrieval, E T questions (aws)](../experiments/results/phase-16/3-retrieval/recall-at-k.png)

Plot data: [`recall-at-k.csv`](../experiments/results/phase-16/3-retrieval/recall-at-k.csv).

| Other measure (label `aws`) | Value | Source |
|---|---|---|
| Entries returned per bundle | fused 10 (16 bundles), vector 10 (16), graph 0 (16) | [`entries-returned.csv`](../experiments/results/phase-16/3-retrieval/entries-returned.csv) |
| Entries by document type (fused and vector, each) | paper-abstract 80, researcher-profile 80 | [`entries-by-document-type.csv`](../experiments/results/phase-16/3-retrieval/entries-by-document-type.csv) |
| Bundles whose entry scores are non-increasing in array order | 32 of 32 | `g3.rank_order_evidence` |
| Found-target rate (name resolver; separate figure), graph, fused, vector | 1.000 each, 16 of 16 (interval not reliable: the 16 are the same 8 questions asked twice, so the repeats are not independent; the raw file's pooled n=16 Wilson interval is not used) | [`found-target-rate.csv`](../experiments/results/phase-16/3-retrieval/found-target-rate.csv), `g3.found_target_rate.*` |
| T requests with HTTP 200 | 48 of 48 | `g3.http_status.T_requests` |
| Requests linked to exactly one audit bundle | 48 of 48 | `g3.link.bundles_linked`, [`link-check.csv`](../experiments/results/phase-16/3-retrieval/link-check.csv) |
| Derived `06b-T-entities.json` against the audit scan | 0 differences in 192 field checks | `g3.crosscheck.06b_T_entities`, [`crosscheck-06b-T-entities.csv`](../experiments/results/phase-16/3-retrieval/crosscheck-06b-T-entities.csv) |
| Target at rank 1 | every fused and vector bundle (32 of 32) | [`ranked-results.csv`](../experiments/results/phase-16/3-retrieval/ranked-results.csv) |
| Phase 8 fixture, semantic retrieval (label `fixture`, cited, not recomputed) | recall@1 0.900 (9 of 10); recall@3 1.000 (10 of 10) | `g3.fixture.recall_at_1`, `g3.fixture.recall_at_3` (block-A `sbt check` log line 2019) |

Not measured: see [section 9](#9-missing-data) (precision at K, nDCG, OpenSearch, G questions).

### 4.3 Interpretation

- Retrieval is at ceiling. The T questions name the researcher, so the 1.0 scores are close to a name lookup (H-14,
  C-8). The test cannot tell the three modes apart, and cannot show how retrieval behaves on questions that do not
  name the target. There are only 8 T questions, so even a perfect score has a Wilson lower bound of 0.676 per repeat.
- The fused and vector-only rows are one measurement, because the runtime builds the semantic entries the same way in
  both modes (4.1). Fusion cannot change the ranking. Whether fusion helps is a question about the answers, and group 4
  is where it shows (for example the E fused and vector-only rows of 5.2).
- In all 32 fused and vector-only bundles, ranks 1 to 5 are researcher-profile entries and ranks 6 to 10 are
  paper-abstract entries ([`ranked-results.csv`](../experiments/results/phase-16/3-retrieval/ranked-results.csv)). So the
  abstracts never ranked above a profile, and the target competed only with the other profiles.
- The found-target figure for graph-only mode (16 of 16) says the name resolver found the named researcher. It is not a
  retrieval result.

---

## 5. Group 4: Answer quality

### 5.1 Method

Three answer sets, never pooled (A11). The verifier is deterministic code (`Verifier.scala`).

| Set | Label | What it is |
|---|---|---|
| Recorded replay | `local` | The Phase 9 replay of `benchmark-v1` (52 questions) from `recording-v1.jsonl`, parsed from its saved log. A fixture world: the benchmark and its world file are test resources written by this project. |
| Live Phase 9 runs | `local-live` | 20 answers from the human's Phase 9 `ask` runs on the r4 graph (the local audit table). |
| Phase 15 AWS queries | `aws` | 271 audit bundles created 2026-11-26 to 2026-11-28 (windows 1 and 2), deduplicated by the pair (bundle ID, query ID), with 1,518 claims. The 273 audit bundles had only 85 distinct bundle IDs, because identical evidence gives an identical ID. The key is the query ID. Two bundles from 2026-11-25 (Phase 14 run 8) are excluded (C-4). |

Definitions (in [`claim-type-mapping.json`](../experiments/results/phase-16/4-answers/claim-type-mapping.json) and each measure's method):

- Claim support rate = VERIFIED claims / all claims. An abstaining answer usually has no claims, but not always: one AWS
  answer (E vector, INSUFFICIENT_EVIDENCE, 1 claim; [`aws-answers.csv`](../experiments/results/phase-16/4-answers/aws-answers.csv))
  and one local-live answer carry claims, and those claims are counted. Interval: percentile cluster bootstrap over
  answers (2,000 resamples, seed per measure).
- Identifier accuracy = VERIFIED / IDENTITY claims. Numerical accuracy = VERIFIED / (METRIC, BRIDGE and TEAM_SIZE) claims.
- Coauthor-edge validity, graph-path validity and supporting-publication validity = VERIFIED / claims of that kind.
  The rule for "claims of that kind" differs by set
  ([`claim-type-mapping.json`](../experiments/results/phase-16/4-answers/claim-type-mapping.json)). In the audit sets
  (local-live, aws) it is the METRIC or PATH_HOP claims that cite a COAUTHOR_EDGE evidence item. In the replay it is the
  one-hop PATH_HOP claims only, because the replay log lists no cited evidence. The replay figure is therefore a proxy on
  a subset, and the raw file's word "lower bound" for it is a misnomer: the rate on a subset does not bound the rate on
  the whole. The three sets are not comparable on this measure.
- Contradiction rate = claims with status CONFLICTING / all claims (field `verification[].status`;
  `VerificationStatus.Conflicting` in the code).
- Abstention quality is measured only against the benchmark's expected abstentions, so only in the replay.
- Wilson intervals in this group treat claims, questions or answer pairs as independent. The raw method string says so.
  For the claim measures, the script switches from the cluster bootstrap to a claim-level Wilson interval exactly when
  all claims or none have the status (0 % or 100 %), because the bootstrap would have zero width. Claims cluster within
  answers, so these claim-level intervals are narrower than a cluster-aware bound would be. **This document does not
  present them as valid** (decision H-18). Each is marked "interval not reliable" in 5.2 and the plain count is given
  instead. No replacement interval is computed. The question-level Wilson intervals (planner accuracy, abstention
  precision and recall, resolution and abstention accuracy) and the intervals from the cluster bootstrap are kept.

### 5.2 Measured

Replay, label `local` (fixture world). Source: [`summary.json`](../experiments/results/phase-16/4-answers/summary.json)
(ids `replay.*`), [`claims-replay.csv`](../experiments/results/phase-16/4-answers/claims-replay.csv),
[`replay-questions.csv`](../experiments/results/phase-16/4-answers/replay-questions.csv),
[`claims-by-type.csv`](../experiments/results/phase-16/4-answers/claims-by-type.csv).

| Measure | Value (interval; n) |
|---|---|
| Answers, claims | 52 questions, 243 claims |
| Claim support (VERIFIED) | 0.901 (0.850 to 0.945, cluster bootstrap; n=243) |
| VERIFIED or PARTIALLY_SUPPORTED | 0.918 (0.879 to 0.954; n=243) |
| Contradiction rate | 0.000: 0 of 243 claims (interval not reliable: claims cluster within answers) |
| Identifier accuracy | 0.951 (0.846 to 1.000, bootstrap; n=41, 2 UNSUPPORTED) |
| **Numerical accuracy** | **0.893** (0.818 to 0.952, bootstrap; n=140, **15 UNSUPPORTED**) |
| Coauthor-edge validity (a proxy on a subset, see 5.1) | 22 of 22 (interval not reliable: claims cluster within answers) |
| Graph-path validity | 0.968 (0.880 to 1.000, bootstrap; n=31, 1 UNSUPPORTED); whole-path form 8 of 8 (interval not reliable) |
| Supporting-publication validity | 5 of 5 (interval not reliable: claims cluster within answers) |
| Planner operation accuracy | 0.942 (Wilson 0.844 to 0.980; n=52); failing questions b21, b37, b38 |
| Resolution and abstention accuracy | 0.942 (0.844 to 0.980; n=52) |
| **Abstention precision** | **0.727** (8 of 11 abstentions were expected; Wilson 0.434 to 0.903) |
| Abstention recall | 1.000 (8 of 8 expected abstentions; Wilson 0.676 to 1.000) |
| False abstentions | 3 (b37, b38, b44); missed abstentions: none |
| Reason agreement on correct abstentions | 8 of 8 |

Replay claims by type (all `local`): BRIDGE 19 claims, 1.000; COMMUNITY 17, 0.941; DESCRIPTIVE 7, 0.286; IDENTITY 41,
0.951; METRIC 100, 1.000; PATH_HOP 31, 0.968; PUBLICATION 5, 1.000; **TEAM_SIZE 21, 0.286 (6 VERIFIED, 15 UNSUPPORTED)**;
WINDOW 2, 1.000. All 15 numerical misses are TEAM_SIZE claims. The recomputed counts equal the replay log's own
summary line (`recon.replay.*` all true).

Live Phase 9 runs, label `local-live` (ids `live.*`, [`claims-local-live.csv`](../experiments/results/phase-16/4-answers/claims-local-live.csv)):

| Measure | Value (interval; n) |
|---|---|
| Answers, abstained, claims | 20 answers, 9 abstained, 102 claims (12 answers carry claims, so one abstaining answer carries claims) |
| Claim support (VERIFIED) | 0.853 (0.653 to 0.979, bootstrap; n=102) |
| VERIFIED or PARTIALLY_SUPPORTED | 0.873 (0.689 to 1.000; n=102) |
| Contradiction rate | 0.000: 0 of 102 claims (interval not reliable: claims cluster within answers) |
| Identifier accuracy | 0.923 (0.600 to 1.000, bootstrap; n=13) |
| Numerical accuracy | 66 of 66 (interval not reliable: claims cluster within answers) |
| Coauthor-edge validity | 9 of 9 (interval not reliable: claims cluster within answers) |
| Graph-path validity | 4 of 4 (interval not reliable: claims cluster within answers) |
| DESCRIPTIVE claims | 0.263 supported (n=19) |
| Abstention quality | not measured (no expected-abstention labels) |

Phase 15 AWS queries, label `aws` (ids `aws.*`, [`aws-answers.csv`](../experiments/results/phase-16/4-answers/aws-answers.csv),
[`claims-aws.csv`](../experiments/results/phase-16/4-answers/claims-aws.csv),
[`aws-set-definition.json`](../experiments/results/phase-16/4-answers/aws-set-definition.json)):

| Measure | Value (interval; n) |
|---|---|
| Answers, claims | 271 answers, 1,518 claims |
| Claim support (VERIFIED) | 0.940 (0.921 to 0.957, cluster bootstrap; n=1,518) |
| VERIFIED or PARTIALLY_SUPPORTED | 0.982 (0.971 to 0.989; n=1,518) |
| Contradiction rate | 0.000: 0 of 1,518 claims, no CONFLICTING claim in any answer (interval not reliable: claims cluster within answers) |
| Identifier accuracy | 155 of 155 (interval not reliable: claims cluster within answers) |
| Numerical accuracy | 0.992 (0.980 to 0.999, bootstrap; n=973, 8 UNSUPPORTED) |
| Coauthor-edge validity | 636 of 636 (interval not reliable: claims cluster within answers) |
| Graph-path validity | 121 of 121 (interval not reliable: claims cluster within answers) |
| Supporting-publication validity | 8 of 8 (interval not reliable: claims cluster within answers) |
| Claims demoted to DESCRIPTIVE after a core-validation refusal | 4 |
| Abstentions | 26 of 271 (INSUFFICIENT_EVIDENCE 20, NO_VALID_PLAN 6); abstention quality not measured (no expected-abstention labels). One abstaining answer (E vector-only, INSUFFICIENT_EVIDENCE) carries 1 claim, which is counted. |
| Graph run of each answer | not recorded in the answer rows (known defect, 10.11). The set includes 7 window-1 answers (W1 load 6, W1 smoke 1) whose bundles cite the 10k window-1 graph run (`sc-run:v1:29e274d2...`, review finding A-F2). The 48 linked E bundles (the T-group questions) cite the 50k run (`sc-run:v1:2966a78f...`, `g3` summary, "Graph run(s) in the 48 linked bundles"); the graph run of the other 48 E answers is not established by the raw files ([10.1](#101-threats-listed-in-decision-y10)). The set is therefore not from one graph. |

AWS claims by type: BRIDGE 155, 1.000; COMMUNITY 137, 1.000; **DESCRIPTIVE 124, 0.331**; IDENTITY 155, 1.000; METRIC 815,
0.994; PATH_HOP 121, 1.000; PUBLICATION 8, 1.000; **TEAM_SIZE 3, 0.000 (3 UNSUPPORTED)**
([`claims-by-type.csv`](../experiments/results/phase-16/4-answers/claims-by-type.csv)).

AWS answers by source ([`aws-by-source.csv`](../experiments/results/phase-16/4-answers/aws-by-source.csv), label `aws`):

| Source | Answers | Abstained | Claims | VERIFIED | Partly | Unsupp. | VERIFIED rate |
|---|---|---|---|---|---|---|---|
| D, c1 | 8 | 0 | 57 | 56 | 1 | 0 | 0.982 |
| D, c10 | 24 | 1 | 153 | 151 | 2 | 0 | 0.987 |
| D, c50 | 10 | 1 | 73 | 71 | 2 | 0 | 0.973 |
| E, fused | 32 | 0 | 187 | 152 | 19 | 16 | 0.813 |
| E, graph-only | 32 | 0 | 152 | 150 | 0 | 2 | 0.987 |
| E, vector-only | 32 | 13 | 40 | 0 | 33 | 7 | **0.000** |
| F-api, attempt 1 | 60 | 5 | 387 | 387 | 0 | 0 | 1.000 |
| F-api, attempt 2 | 62 | 2 | 398 | 393 | 5 | 0 | 0.987 |
| W1 load | 6 | 3 | 31 | 28 | 1 | 2 | 0.903 |
| W1 smoke | 1 | 0 | 11 | 10 | 0 | 1 | 0.909 |
| Block C demo | 1 | 0 | 8 | 8 | 0 | 0 | 1.000 |
| Smoke (window 2) | 3 | 1 | 21 | 21 | 0 | 0 | 1.000 |

E repeat variability ([`aws-e-repeat-variability.csv`](../experiments/results/phase-16/4-answers/aws-e-repeat-variability.csv),
`aws.e.repeat_agreement`, label `aws`): the answer status of repeat 0 equals repeat 1 in 43 of 48 (mode, question) pairs
(0.896). 5 pairs differ. This is variability between two draws, not an interval: the raw note says "one run per
repeat", so no interval is given here.

### 5.3 Interpretation

- Verified claims are highly accurate on identifiers, edges, paths and publications in the AWS set. Metrics are close to
  1.0 on the AWS and replay sets.
- The weak spots are TEAM_SIZE (15 of 21 UNSUPPORTED in the replay, 3 of 3 on AWS) and DESCRIPTIVE claims (0.331 on
  AWS, 0.286 in the replay, 0.263 live). The raw files record these rates. They do not explain the TEAM_SIZE failures.
- E vector-only has a support rate of 0.0 by design. The raw note says vector-only retrieval returns no graph facts,
  so its claims are DESCRIPTIVE and cannot be VERIFIED (`descriptive()` in `Verifier.scala`). It is not a defect found
  by this evaluation. E fused has a lower rate (0.813) than graph-only (0.987). The raw files do not say why.
- The abstention precision of 8 of 11 in the replay comes from 3 false abstentions (b37, b38, b44). The same two
  questions b37 and b38 also fail the planner check. Whether these are one fault is not shown.
- The contradiction rate is 0 in all three sets (0 of 243, 0 of 102, 0 of 1,518 claims), but the rate depends on the
  verifier ever labelling a claim CONFLICTING. This evaluation did not test that it can.
- The E fused rows (0.813) and the E vector-only rows (0.000) differ although fused and vector-only retrieval return the
  same semantic entries (4.1). HYPOTHESIS, unverified: fusion's effect on the answers comes from the graph facts
  the fused mode adds. This is the reading of the code comment in 4.1; the raw answer files do not test it
  separately.
- The AWS set mixes load, smoke and experiment answers. Overall AWS rates describe that mix, not a user workload.

### 5.4 Measured: human ratings

Label `aws`. One rater rated 12 answers on a 1 to 5 scale for usefulness and clarity, without seeing the verifier's
verdict. The sheet has 12 answers instead of the 20 that decision Y7 asked for ([section 9](#9-missing-data)). The rater
judged near-identical answers together, so the items of a group share scores (H-11).

| Group (items) | Phase | Usefulness | Clarity | Verifier status of the items |
|---|---|---|---|---|
| G1: R01, R11 | 15 | 5 | 4 | VERIFIED (both) |
| G3: R03, R04, R07, R08 | 15 | 5 | 4 | VERIFIED (R03, R04, R07); PARTIALLY_SUPPORTED (R08) |
| G4: R05, R09, R10 | 15 | 2 | 2 | abstention, INSUFFICIENT_EVIDENCE (all three) |
| G5: R06 | 15 | 1 | 4 | abstention, INSUFFICIENT_EVIDENCE (the answer text says a graph read did not finish within 10,000 ms) |
| G2: R02, R12 | 14 | 5 | 3 | VERIFIED (both) |

Source: [`ratings-groups.csv`](../experiments/results/phase-16/4-answers/ratings-groups.csv),
[`ratings-joined.csv`](../experiments/results/phase-16/4-answers/ratings-joined.csv),
[`rating-key.csv`](../experiments/results/phase-16/4-answers/rating-key.csv),
[`rating-sheet.csv`](../experiments/results/phase-16/4-answers/rating-sheet.csv) (the sheet the rater saw), the ratings
file [`human-ratings.csv`](agent-runs/phase-16/human-ratings.csv). Statuses in the table are read from `ratings-joined.csv`;
the item-to-group mapping is the human's (H-11).

| Figure (label `aws`) | Usefulness | Clarity |
|---|---|---|
| **Phase 15 items, primary** (10 items, 4 independent judgements): mean over items | 3.7 (`ratings.phase15.usefulness.mean`) | 3.4 (`ratings.phase15.clarity.mean`) |
| Phase 15: mean over the 4 groups | 3.25 (`...mean_over_groups`) | 3.5 |
| Phase 15: median, min, max, sample stdev | 5.0, 1, 5, 1.703 | 4.0, 2, 4, 0.966 |
| Phase 15 by verifier status: ABSTAIN (n=4) | 1.75 | 2.5 |
| Phase 15 by verifier status: PARTIALLY_SUPPORTED (n=1) | 5.0 | 4.0 |
| Phase 15 by verifier status: VERIFIED (n=5) | 5.0 | 4.0 |
| **Phase 14 items, separate** (R02, R12; 2 items, 1 judgement), mean over items and groups | 5.0 | 3.0 |

The Phase 14 items were created on 2026-11-25 during Phase 14's full smoke on run 8. They are not Phase 15 queries and
are never pooled with the Phase 15 items (C-6). Four rated answers carry the verifier's own in-text note "claim(s)
were removed" and one carries "[partially supported", shown as the service returned them
(`rating_sheet.items` note). Three of the 12 questions are not in any
committed file; each was reconstructed and proved by its full SHA-256 against the audit record
(`rating_sheet.question_recovery`: 9 from a committed file, 3 reconstructed).

### 5.5 Interpretation of the ratings

- The two lowest-rated groups are the abstentions (R05, R09, R10: usefulness 2, clarity 2; R06: usefulness 1). The
  deterministic verdict "abstain" and the human's low usefulness agree. The abstentions did not help the reader.
- Every answer with claims was rated 5 for usefulness, and clarity 3 or 4 (G1, G3 4; G2 3). The clarity of 2 belongs
  to the abstentions R05, R09 and R10 (`ratings-joined.csv`).
- With one rater, near-identical answers and 4 independent judgements for the Phase 15 items, these ratings show a
  pattern only. They support no statistical statement.

---

## 6. Group 5: Performance and elasticity

### 6.1 Method

Label `aws`, all from the Phase 15 archive. One run per concurrency level, per EMR size, one F-api run that completed
(attempt 2), and one C run (run 2) that ended RUNNER-FAILED but was observed afterwards by read-only polls, so no
interval is given for any latency, delay, throughput or cost (`variability`: not measured; the raw note there says "one
successful C run", which is not right for a RUNNER-FAILED run, see 10.11). Phase 16 recomputed a subset of the figures
from the raw request and event files and checked them against Phase 15: the `recon.*` measures (C durations, D per-level
counts and the 429 attribution, the EMR pipeline and step seconds, the F outage), all true. The other figures are read
from the raw files without that cross-check. The D CPU maximum is read from the Phase 15 CloudWatch export, not
recomputed from raw datapoints (`d.api_cpu_max_percent`).

- **D (query load).** Run `run-20261127T195349Z-60cd923344d3`, synchronous requests, concurrency c1, c10 and c50
  (a fourth level c100 was not run, by decision). Latency is the client's `time_total_s`. Percentiles use linear
  interpolation (numpy default); with n below 100, p99 only interpolates between the two largest values.
  "Completed" means an HTTP status was received (curl exit 0, status other than 000), whatever the status, so a fast
  429 refusal counts as completed. Throughput = completed requests (or HTTP 2xx) / wall time. At c10 and c50 most
  requests were refused within seconds, so "completed per s" there measures the refusal rate, not served throughput.
- **C (embedding backlog).** Run 2 (`run-20261127T193336Z-60cd923344d3`) tests the SQS target-tracking scaling policy
  (target 10 messages). It does not measure drain time: the seeded messages are markers the workers do not consume.
  Scale-out delay = alarm breach to desired count 2 and to the first sample with 2 tasks running (sampled every 30 s,
  so an upper bound).
- **F-api.** Attempt 2 (`run-20261128T033117Z-60cd923344d3`): the human stopped the one running API task. Outage =
  first gateway 5xx to the first 200 after the last 5xx, from the gateway access log.
- **EMR (B and A).** Pipeline seconds from `pipeline-record.json`, the 12 step seconds from the EMR step records,
  node-hours from capacity samples, cost at an assumed $0.24 per node-hour. This is resource scaling on fixed-size
  clusters, not automatic elasticity (A6).
- **Cost.** Estimates only: the run manifests' pre-run estimates, the runner's EMR estimate, and the Phase 15 cost
  log ([`cost-log.md`](agent-runs/phase-15/cost-log.md)). Not billed amounts.

### 6.2 Measured

D, label `aws` ([`d-per-level.csv`](../experiments/results/phase-16/5-performance/d-per-level.csv), ids `d.<level>.*`):

| Level | Requests | HTTP 200 | HTTP 202 | App 429 (OVERLOADED) | Gateway 429 | HTTP 000 | Wall (s) | Completed per s (counts refusals, see below) | p50 / p95 / p99 of HTTP 200 (s) | p50 / p95 / p99 of all completed (s) (includes fast 429 refusals) |
|---|---|---|---|---|---|---|---|---|---|---|
| c1 | 8 | 8 | 0 | 0 | 0 | 0 | 125.896 | 0.0635 | 17.431 / 22.855 / 22.946 | 17.431 / 22.855 / 22.946 |
| c10 | 60 | 3 | 21 | 36 | 0 | 0 | 27.346 | 2.194 | 18.865 / 19.867 / 19.956 (n=3) | 0.331 / 15.212 / 22.998 |
| c50 | 200 | **0** | 10 | 168 | 20 | 2 | 14.490 | 13.665 | not measured (no HTTP 200) | 1.757 / 7.519 / 11.707 (n=198) |

Error rates (Wilson 95 %, requests treated as independent; at c10 and c50 they were not independent, because it was a
burst against one admission limit): non-2xx c1 0.000 (0.000 to 0.324, n=8); c10 **0.600** (0.474 to 0.714, n=60); c50
**0.950** (0.910 to 0.973, n=200). App 429 at c50 0.840 (0.783 to 0.884); gateway 429 at c50 0.100 (0.066 to 0.149).
HTTP 202 means a job was accepted, not that an answer was served: 2xx throughput at c10 was 0.878 per s (24 responses),
200 answers 0.110 per s. The "completed per s" figure at c50 (13.665) is 188 HTTP 429 refusals plus 10 HTTP 202 (198
completed). The raw note says it "measures the refusal rate, not served throughput". At c50 the served throughput was
0 answers per s (`d.c50.throughput.http200_answers_per_s`).

The API did **not** scale out in D: desired = running = 1 on all 14 runner samples, no scaling activity, maximum 1-minute
CPU 22.15 percent (target 60), AlarmHigh stayed OK (`d.api_scaling_delay` not observed, `d.api_cpu_max_percent`).
Model spend of D (estimated): 0.1159 USD for 42 admitted jobs. D recorded 268 requests (8 + 60 + 200), so 42 of 268 were
admitted. The raw note says "42 of 280", which is the sum of the request caps (20, 60, 200) and was copied from the Phase 15
summary (see 10.11).

![D latency percentiles against concurrency (aws; one run per level)](../experiments/results/phase-16/5-performance/plot-latency-vs-concurrency.png)

Plot data: [`plot-latency-vs-concurrency.csv`](../experiments/results/phase-16/5-performance/plot-latency-vs-concurrency.csv).

C run 2, label `aws` (ids `c.*`, [`plot-c-markers.csv`](../experiments/results/phase-16/5-performance/plot-c-markers.csv)):

| Measure | Seconds |
|---|---|
| Seed end to AlarmHigh (detection delay) | 264.481 |
| AlarmHigh to "set desired count 2" | 0.197 |
| AlarmHigh to 2 ECS tasks started | 6.452 |
| AlarmHigh to first sample with 2 running (upper bound, 30 s sampling) | 37.519 |
| AlarmLow to "desired 1" / to "desired 0" | 0.209 / 360.183 |
| AlarmLow to first and last task stopped | 10.676 / 363.463 |
| AlarmLow to first poll with desired 0 and running 0 (upper bound) | 404.698 |

The queue stayed at 30 until the human's manual purge (first zero minute 2026-11-27 19:51Z). C run 2's state is
**RUNNER-FAILED**: the runner's purge and reset hit read timeouts, and the scale-in was observed afterwards by
read-only polls. C run 1 failed on a runner fault (the sampler file already existed) and has no measurement.

![C run 2 queue and service timeline (aws)](../experiments/results/phase-16/5-performance/plot-c-timeline.png)

Plot data: [`plot-c-timeline.csv`](../experiments/results/phase-16/5-performance/plot-c-timeline.csv).

F-api attempt 2, label `aws` ([`f-recovery.csv`](../experiments/results/phase-16/5-performance/f-recovery.csv),
[`f-jobs-at-stop.csv`](../experiments/results/phase-16/5-performance/f-jobs-at-stop.csv)):

| Measure | Seconds |
|---|---|
| Gateway outage (first 5xx to first success), 15 gateway 5xx (14 HTTP 500, 1 HTTP 503) | 34.033 |
| Stop to first application `/readyz` 200 | 36.232 |
| Stop to replacement task created / created to started / stop to started | 4.758 / 32.021 / 36.779 |
| Stop to service steady state | 73.677 |
| Runner view: first non-200 to first 200 / stop marker to first 200 | 35.112 / 36.920 |

Client-visible errors in attempt 2 (`f.load_requests`, `f.replays`): of the 60 load requests, 52 got HTTP 202 and 8
got HTTP 500, refused by API Gateway during the outage and replayed afterwards. Of the 60 replays (same idempotency key
and body), 51 returned "200 SUCCEEDED" on the same job, 1 returned "202 FAILED" on the same job, and 8 returned "202
QUEUED" (same-job comparison not applicable).

Jobs in flight at the stop: 4. 3 are stored SUCCEEDED; 1 is stored RUNNING and reads as FAILED `JOB_ABANDONED`, with no
audit row (`f.jobs_in_flight_at_stop`). All 844 job polls by the runner returned HTTP 403 and none carried a job state
(`f.job_poll_403_flaw`), so the runner's own job observation is not valid. Job outcomes come from QuerySession rows read
afterwards. F-api attempt 1 (`run-20261128T032630Z-60cd923344d3`) failed on a runner fault; nothing was stopped.

EMR, label `aws` ([`emr-runs.csv`](../experiments/results/phase-16/5-performance/emr-runs.csv),
[`emr-steps.csv`](../experiments/results/phase-16/5-performance/emr-steps.csv)):

| Run | Core nodes | Scale | Pipeline (s) | Spark step (s) | Sum of 12 steps (s) | Node-hours | Runner's EMR estimate (USD; pipeline window only, see the cost table) |
|---|---|---|---|---|---|---|---|
| A | 2 | 10k works | 2,453 | 1,200.117 | 1,843.692 | 2.050 | 0.492 |
| B2 | 2 | about 56k works (the 50k run) | 3,467 | 1,966.202 | 2,967.825 | 2.900 | 0.696 |
| B4 | 4 | about 56k works (the 50k run) | 2,069 | 842.113 | 1,689.674 | 2.917 | 0.700 |

Ratios: B2 over B4 pipeline 1.676 and Spark step 2.335 (`emr.b2_over_b4.*`); B2 over A pipeline 1.413 (not a clean
comparison: A ran at a different commit with a different entity-resolution jar). All 12 steps COMPLETED in each run.

Cost, label `aws`, estimated, not billed ([`cost-per-run.csv`](../experiments/results/phase-16/5-performance/cost-per-run.csv)):

| Run | Manifest estimate (USD) | Model spend, estimated (USD) |
|---|---|---|
| A (EMR) | 0.55 | |
| B2 (EMR) | 0.83 | |
| B4 (EMR) | 1.12 | |
| C run 2 | 0.65 | |
| D | 1.14 | 0.1159 (42 jobs) |
| E | 0.68 | 0.2026 (96 requests) |
| F-api attempt 2 | 0.30 | |
| **Billed total** | **50.87 AWS before credits for all of November month to date, label `aws`, billed, as posted (not the sum of the rows above; see below)** | |

Billed totals, label `aws`, billed, as posted. Source: the human's reading of the provider consoles on 2026-11-29 after
13:38 CST, recorded verbatim in [`billed-totals.md`](agent-runs/phase-17/billed-totals.md); no agent made a cloud or
provider call. Time window: November 2026 month to date. Metric: the Billing console cost-by-service view.
AWS before credits **$50.87**: Neptune $31.05, EC2 compute $6.90, EC2 other $2.92, EMR $1.55, others $1.88 ($44.30 before
tax), tax $6.57. Anthropic **$0.95** (console "data as of Nov 29, 6:33 PM UTC"). Voyage **$0.00** (voyage-4-lite).
Caveat: the figures lag about a day and may not include the hours of the 2026-11-29 cleanup; the November invoice is
final only in December. The bill covers the whole account month, so it is not the sum of the per-run estimates above.

The runner's EMR estimate in the EMR table (A 0.492, B2 0.696, B4 0.700) covers the pipeline window only: it excludes
EBS, NAT and cluster time outside the pipeline (`emr.A.estimated_emr_usd` note). The Phase 15 cost log
([`cost-log.md`](agent-runs/phase-15/cost-log.md)), a named Phase 15 record, gives larger cluster-time estimates, all pre-tax and
estimated (table label `aws`, estimated, not billed):

| Item | Cost log (USD, estimated) | Manifest estimate (USD) | Cost log line |
|---|---|---|---|
| A cluster (about 1.1 h x 3 nodes x $0.24); the runner's $0.49 "covers only the pipeline's 41 min" | about 0.80 | 0.55 | 26 to 27 |
| EMR failed cluster (0.6 h x 3 x $0.24) | 0.43 | | 26 |
| B-2core cluster (about 1.2 h x 3 nodes) | about 0.86 | 0.83 | 57 |
| **B-4core cluster (about 1.2 h x 5 nodes, including the collection and runtime-plan wait)** | **about 1.44** | 1.12 | 58 to 59 |
| F-api model spend, both attempts (audit tokens) | 0.3254 | 0.30 | 104 to 105 |

The cost log agrees with the 0.1159 for D (line 89) and puts the window-2 model spend total at $0.3225 after D (line 90)
and at about $0.65 once the F-api spend is added (line 106), tracked separately and not billed. The B-4core cluster cost about $0.3 more than its manifest estimate (cost log line 59, "about +$0.3"). This is a cost
overrun, kept as a negative result. The cost log and the runner use different bases (cluster time and node counts as the
cost log states them, against the runner's node-hours over the pipeline window), so the two columns are not
interchangeable.

### 6.3 Interpretation

- The API did not scale out under D, so the API's scaling delay is unmeasured. The load ended before CPU stayed above
  target for the 3 x 60 s the policy needs. The admission limit (HTTP 429 OVERLOADED) shed 36 of 60 requests at c10 and
  168 of 200 at c50, and the gateway added 20 more 429. In this run, overload protection acted before scaling could.
- The only scale-out measured is the worker service in C: from the alarm to desired 2 in 0.2 s, and to 2 tasks running
  within 37.5 s (upper bound), after a detection delay of 264.5 s. Scale-in took 360 s from the low alarm to desired 0.
  This is one run that ended RUNNER-FAILED, with a manual purge.
- The 2-node to 4-node EMR comparison shows a 1.68x faster pipeline and a 2.33x faster Spark step for 2x the nodes.
  HYPOTHESIS (Phase 15 H1, unverified): the Spark step gained more than the node ratio because B2 had 1 executor
  (4 slots) and B4 had 3 (12 slots). Two points on fixed-size clusters do not establish a scaling law, and this is
  resource scaling, not elasticity (A6).
- The F-api outage was 34 s at the gateway, with one job lost and 8 of 60 load requests refused with HTTP 500. The
  runner's own job observations are invalid.
- The EMR estimates are lower bounds on cluster cost: the runner's figures cover the pipeline window only, and the
  cost log's cluster-time figures are larger (about 1.44 against 0.700 for B-4core). B-4core ran over its manifest
  estimate.

---

## 7. Group 6: The agentic software factory

### 7.1 Method

Label `local`. The script reads Markdown files under `docs/agent-runs/phase-00` to `phase-15` (logs, patches and JSON are
not read). Phases 16 and 17 are not in the count (they are added at the Phase 17 gate, if at all). Each count lists its source lines in
[`evidence-1.csv`](../experiments/results/phase-16/6-factory/evidence-1.csv) to
[`evidence-8.csv`](../experiments/results/phase-16/6-factory/evidence-8.csv), so a reader can check it.

- BLOCKED-ON events = reports whose line starts `STATUS: BLOCKED-ON`.
- Ownership refusals = BLOCKED-ON events that name a different agent as owner. This is a routing refusal, not an
  ownership violation caught.
- Guard blocks = report lines containing the exact, case-sensitive text "BLOCKED by". Agents also recorded guard
  blocks in other wording ("the guard blocked three of my commands"), which this rule does not match. So the count is a
  lower bound (see 7.2).
- Findings = parsed finding rows by severity word. Reports whose layout the parser does not recognise show 0 rows.
- Repair rounds = the number of repair rounds recorded at the phase gate: the number stated on the gate decision line,
  or, for the three phases that state none (05, 14, 15), the value the human supplied (H-12, H-19). In-wave
  review-and-repair cycles are a separate figure and are listed apart (7.2).
- A count that needs human judgment is marked "not derived (needs human judgment)" and is not guessed.

### 7.2 Measured

Label `local`. Source: [`summary.json`](../experiments/results/phase-16/6-factory/summary.json),
[`counts.csv`](../experiments/results/phase-16/6-factory/counts.csv).

| Count | Value | Id and source |
|---|---|---|
| BLOCKED-ON events | 46 | `g6.blocked_on_events`, [`evidence-2.csv`](../experiments/results/phase-16/6-factory/evidence-2.csv) |
| of which name a different owner (routing refusals) | 25 | `g6.ownership_refusals_blocked_on` |
| Guard "BLOCKED by" lines in reports | 35, **a lower bound** (see below) | `g6.guard_block_lines_in_reports`, [`evidence-3.csv`](../experiments/results/phase-16/6-factory/evidence-3.csv) |
| of which class W1 (the path fence, the guard's ownership check) | 2 | `g6.guard_w1_path_fence_lines` |
| Review report files | 60 (4 yielded no parsed rows) | `g6.review_reports`, [`evidence-4-reports.csv`](../experiments/results/phase-16/6-factory/evidence-4-reports.csv) |
| Reviewer findings, 424 parsed rows | BLOCKER **1**, CRITICAL 0, MAJOR 64, MINOR 288, NIT 60, NOTE 11 | `g6.findings_*`, [`evidence-4.csv`](../experiments/results/phase-16/6-factory/evidence-4.csv) |
| "Manual changes" entries in human gates | 18 (only 6 of 16 phases have such a section; the count includes at least one entry that states no manual change was made, `phase-01/human-gate.md` line 168, so it is approximate) | `g6.manual_changes_entries`, [`evidence-6.csv`](../experiments/results/phase-16/6-factory/evidence-6.csv) |

**The 35 guard-block lines are a lower bound.** The rule matches only the text "BLOCKED by". The Phase 15 reports record
guard blocks in other wording that the rule did not count. Found by searching `docs/agent-runs/phase-15/*.md` for
guard-block wording and reading the lines by hand. The wording varies ("guard blocked", "blocked by the guard",
"Guard blocks", "Guard block:", "One guard block", "Three guard blocks"), so **the search is not reproducible from
a single stated pattern** (review N-2); the 19 lines below are the hand-read result, at least these (all in
`docs/agent-runs/phase-15/`, none containing "BLOCKED by"). The count in brackets is the number of blocks the cited
line itself records or lists, as read in Phase 17 Part B; no count means one:

| Report | Lines |
|---|---|
| [`agent-report-experiment-engineer-exp-f-api-collection.md`](agent-runs/phase-15/agent-report-experiment-engineer-exp-f-api-collection.md) | 21 (three) |
| [`agent-report-experiment-engineer-exp-a-collection.md`](agent-runs/phase-15/agent-report-experiment-engineer-exp-a-collection.md) | 35 (two) |
| [`agent-report-experiment-engineer-w2e1.md`](agent-runs/phase-15/agent-report-experiment-engineer-w2e1.md) | 29 (three: W4, X1 awk, X1 python heredoc) |
| [`agent-report-experiment-engineer-w1-runtime-collection.md`](agent-runs/phase-15/agent-report-experiment-engineer-w1-runtime-collection.md) | 19 (three) |
| [`agent-report-experiment-engineer-exp-c-collection.md`](agent-runs/phase-15/agent-report-experiment-engineer-exp-c-collection.md) | 78 (two) |
| [`agent-report-deploy-engineer-w2-preflight-runtime-on.md`](agent-runs/phase-15/agent-report-deploy-engineer-w2-preflight-runtime-on.md) | 96 |
| [`agent-report-dataset-engineer-d1-d2-prep.md`](agent-runs/phase-15/agent-report-dataset-engineer-d1-d2-prep.md) | 37 (two) |
| [`agent-report-experiment-engineer-exp-e2rep-collection.md`](agent-runs/phase-15/agent-report-experiment-engineer-exp-e2rep-collection.md) | 32 |
| [`agent-report-experiment-engineer-l13-summary.md`](agent-runs/phase-15/agent-report-experiment-engineer-l13-summary.md) | 39 (two) |
| [`agent-report-experiment-engineer-exp-b4-collection.md`](agent-runs/phase-15/agent-report-experiment-engineer-exp-b4-collection.md) | 147 |
| [`agent-report-experiment-engineer-exp-b2-collection.md`](agent-runs/phase-15/agent-report-experiment-engineer-exp-b2-collection.md) | 45 (two: W4, X1) |
| [`agent-report-experiment-engineer-w2e3-d-questions.md`](agent-runs/phase-15/agent-report-experiment-engineer-w2e3-d-questions.md) | 13 (two: K1, X1; the line also names ugrep complexity errors, which are not guard blocks) |
| [`agent-report-deploy-engineer-w2-post-toggles-off.md`](agent-runs/phase-15/agent-report-deploy-engineer-w2-post-toggles-off.md) | 12 |
| [`agent-report-infra-engineer-w2i1-blocked.md`](agent-runs/phase-15/agent-report-infra-engineer-w2i1-blocked.md) | 9 |
| [`agent-report-experiment-engineer-manifests-prep.md`](agent-runs/phase-15/agent-report-experiment-engineer-manifests-prep.md) | 75 |
| [`agent-report-infra-engineer-w1k1-fixed-size.md`](agent-runs/phase-15/agent-report-infra-engineer-w1k1-fixed-size.md) | 34 (two) |
| [`agent-report-incident-responder-w2-smoke-after-start.md`](agent-runs/phase-15/agent-report-incident-responder-w2-smoke-after-start.md) | 14 (three) |
| [`agent-report-service-engineer-f-api-stop-look.md`](agent-runs/phase-15/agent-report-service-engineer-f-api-stop-look.md) | 11 (three: a relative target after `cd`, and two G1 false blocks on the word "shutdown"; lines 11 to 13) |
| [`agent-report-rag-engineer-max-units.md`](agent-runs/phase-15/agent-report-rag-engineer-max-units.md) | 209 |

This list is not a recount. No total is added to the 35, and `evidence-7.csv` (35 candidate lines) was not changed. The
count of guard blocks that stopped an unsafe action is not derived (9.2).

The single BLOCKER is in phase 01 (phase 01 row of [`plot-findings-by-severity.csv`](../experiments/results/phase-16/6-factory/plot-findings-by-severity.csv)).

BLOCKED-ON events by phase (from `counts.csv`, id `2.blocked_on_events`): 00: 0; 01: 1; 02: 2; 03: 0; 04: 7; 05: 7;
06: 0; 07: 1; 08: 0; 09: 5; 10: 0; 11: 1; 12: 1; 13: 1; 14: 11; 15: 9.

![Reviewer findings by severity and phase (local)](../experiments/results/phase-16/6-factory/plot-findings-by-severity.png)

Plot data: [`plot-findings-by-severity.csv`](../experiments/results/phase-16/6-factory/plot-findings-by-severity.csv).

Repair rounds per phase, label `local` ([`plot-repair-rounds.csv`](../experiments/results/phase-16/6-factory/plot-repair-rounds.csv)).
The human-supplied rows (05, 14, 15) are shown with the script's two file-name cross-checks. The human's values stand.

| Phase | 00 | 01 | 02 | 03 | 04 | 05 | 06 | 07 | 08 | 09 | 10 | 11 | 12 | 13 | 14 | 15 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| Repair rounds (gate line or human) | 1 | 7 | 2 | 3 | 2 | 3 (human) | 2 | 1 | 1 | 1 | 1 | 2 | 1 | 1 | 0 (human) | 1 (human) |

| Phase | Human value | Highest `repair-NN` file name | Repair-named agent reports | Cross-check |
|---|---|---|---|---|
| 05 | 3 | 2 | 3 | **disagrees** with the file-name maximum, agrees with the report count |
| 14 | 0 | 0 | 4 | agrees with the file-name maximum, **disagrees** with the report count |
| 15 | 1 | 1 | 7 | agrees with the file-name maximum, **disagrees** with the report count |

(`g6.repair_rounds_human_supplied`, [`human-factory-counts.csv`](agent-runs/phase-16/human-factory-counts.csv).) The rounds
column for 13 phases is read from the gate decision line (`g6.repair_rounds_stated_phases` = 13). The CSV also lists,
for every phase, the highest `repair-NN` file name and the number of repair-named agent reports. These differ from the
stated rounds in several phases (for example phase 07: stated 1, highest `repair-NN` 4, 8 repair-named reports). The gate
decision line is used.

**Basis of the repair-round values (H-19).** The row above counts repair rounds *recorded at the phase gate*: the
number on the gate decision line, or the human's value for phases 05, 14 and 15. It does not count the review-and-repair
cycles inside a wave. For example "phase 14 = 0" means the gate records no repair round. It does not mean that phase 14
had no repairs. The in-wave cycles are a separate figure and are listed here with their files, from
[`evidence-4-reports.csv`](../experiments/results/phase-16/6-factory/evidence-4-reports.csv) (verdict lines) and
[`evidence-5.csv`](../experiments/results/phase-16/6-factory/evidence-5.csv) (repair-named files). The human's values
stay.

Table label `local` (read from the archived reports; no AWS measurement):

| Phase | In-wave REQUEST_CHANGES review verdicts (file: line) | Repair-named agent reports |
|---|---|---|
| 14 (gate value 0) | `phase-14/review-report-k22.md`: 41; `phase-14/review-report-k31-k32.md`: 29. Re-reviews: `review-report-k22-r2.md`, `review-report-k27-rereview.md`, `review-report-k31-k32-rereview.md` (APPROVE) | `agent-report-infra-engineer-k27-repair.md`, `agent-report-spark-engineer-k27-repair.md`, `agent-report-infra-engineer-k31-repair.md`, `agent-report-storage-engineer-k32-repair.md` |
| 15 (gate value 1) | `phase-15/review-report.md`: 30; `review-report-experiments.md`: 31; `review-report-experiments-r2.md`: 27, 94, 155; `review-report-w1k1.md`: 23; `review-report-embed-cap.md`: 16; `review-report-d3.md`: 21 | `agent-report-experiment-engineer-l13-repair.md`, `-w1k1-repair-1.md`, `-w2-review-fixes.md`, `-w2c1-fix.md`; `agent-report-infra-engineer-w1k1-repair-1.md`, `-w2-review-fixes.md`; `agent-report-storage-engineer-w2-review-fixes.md` (all in `phase-15/`) |
| 05 (gate value 3) | `phase-05/review-report.md`: 16 (REQUEST_CHANGES; [`evidence-4-reports.csv`](../experiments/results/phase-16/6-factory/evidence-4-reports.csv) line 15). Re-review: `review-report-repair-01.md`: 27 (APPROVE; line 14) | `agent-report-domain-r1.md`, `agent-report-entity-resolution-r1.md`, `agent-report-entity-resolution-r2.md` (`phase-05/`) |

The Phase 15 value of 1 comes from the human's note on the results-summary review (REQUEST_CHANGES, then one repair
round, then APPROVE; `review-report.md` and `review-report-2.md`). The other Phase 15 files in the table are in-wave
review cycles that the gate value does not count. Each is followed by an APPROVE verdict line or a later re-review file
in `evidence-4-reports.csv`.

![Repair rounds per phase (local)](../experiments/results/phase-16/6-factory/plot-repair-rounds.png)

Plot data: [`plot-repair-rounds.csv`](../experiments/results/phase-16/6-factory/plot-repair-rounds.csv).

**First-pass acceptance by agent is not derived.** Spec item Y8 defines first pass per wave gate, as a gate passed without
a repair round. The script cannot decide that. It applies a heuristic rule: a (phase, agent) unit is "not first pass" when
the agent has a repair-named report in the phase, or when an initial report is not `STATUS: COMPLETE` (a BLOCKED-ON or
FAILED status counts). So the figures below are script-rule bounds, not first-pass rates. Of 76 units, 44 are
marked not first pass by that rule and 32 are undetermined. The bounds over all 76 units are 0 to 32.
For three agents the lower and upper script-rule bound coincide: experiment-engineer 0 of 3, incident-responder 0 of 1,
infra-engineer 0 of 4 (`g6.first_pass_rate_by_agent`, [`counts.csv`](../experiments/results/phase-16/6-factory/counts.csv)).
These three values rest on the rule, not on a judgment of the gate. For example, incident-responder's phase 15 unit is
marked not first pass only because one report in it starts `STATUS: BLOCKED-ON` (a missing Edit tool, `agent-report-incident-responder-n1-citations.md`
lines 1 and 32 to 33), and experiment-engineer's phase 14 unit rests on BLOCKED-ON or FAILED reports from run monitoring
(`evidence-1.csv` lines 214 to 221), in a phase the human records as 0 repair rounds. The script's own note says every
phase had at least one repair round. The human's phase 14 value of 0 contradicts that note, and the raw file keeps both.

### 7.3 Interpretation

- Fifteen of the 16 phases have one or more repair rounds recorded at the gate; phase 14 has 0 by the human's value,
  although phase 14 has in-wave REQUEST_CHANGES reviews and repair-named reports (table above). The gate value and the
  in-wave cycles measure different things. No agent's first-pass rate could be derived, so this data does not show how
  often an agent's first output was accepted.
- The 25 routing refusals show that the ownership rule produced `BLOCKED-ON` routes. They are not counted as ownership
  violations. Whether a guard block stopped an unsafe action or was a false block is not classified here (known limit).
  The 35 guard-block lines understate the blocks recorded in the reports (7.2).
- The reviewer findings include 1 BLOCKER and 64 MAJOR. The severity scale differs between phases (the Phase 11 scale
  is critical, major, minor), so counts across phases are approximate.
- The repair-round cross-checks disagree for phases 05, 14 and 15, so file names are a poor proxy. The human's values
  are the ones used.

---

## 8. Group 7: Reproducibility

### 8.1 Method

- **Clean checkout.** test-engineer ran `sbt -batch clean check` in a copy made by the human with `git archive HEAD`
  (commit `062bc7b`), never in the main checkout (H-9). It was the only sbt process.
- **Bounded pipeline replay.** The two 50k runs (B-2core, B-4core: same input, jar and configuration under A6) are
  compared leaf by leaf in the pipeline output files `06` (S3 prefix sizes), `08` (export report) and `09` (semantic
  unit line counts), with run ID, timing, timestamp, path and cluster-ID fields set aside
  ([`replay-setaside-rules.csv`](../experiments/results/phase-16/7-reproducibility/replay-setaside-rules.csv)). The
  semantic-unit files themselves are not on disk, so the Phase 15 check
  (`15-determinism-b4-vs-b2.txt`) is cited.
- **Deployment from the approved plan.** The deploy record's approved plan checksum is compared with the plan record's
  checksum, and the commit and the clean-tree field.
- **Regeneration.** Every group script is rerun and its output compared with the frozen checksums.
- **Masked values.** The Phase 15 archive masked 12-digit runs as `<account-id>`. The audit inventories every join in
  the Phase 16 scripts that could match on a masked value (H-16).

### 8.2 Measured

**Clean checkout** (label `local`; source: [validation log](agent-runs/phase-16/logs/phase-16-validation.log), section 1;
`g7.clean_checkout_build` points there):

| Item | Observed |
|---|---|
| Result | **PASS**, exit code 0, 46 min 52 s |
| Toolchain | openjdk 17.0.21.1; sbt.version 1.13.1 |
| Tests | Total 2,775; Failed 0; Errors 0; Skipped 8; Ignored 1 |
| AWS-free contract tests | Passed 50, Failed 0, Ignored 1 |
| `[error]` lines in the log | 0 |
| Full sbt log | 5,840 lines, sha256 `10c94065b113fee7d6d54bdea1c85ac54f3b008310eb0f0704528e00a8964bc5` (computed by the orchestrator; the log is outside the repository and not committed) |

The log notes that the tests run twice in one `sbt check` (lines 2091 to 2944 and 5133 to 5838), which is for
build-engineer to confirm as intended, and that the per-project mapping of the test totals is partly inferred. The
sbt run was not replayed by documentation-engineer.

**Pipeline replay** (label `aws`; sources [`replay-files.csv`](../experiments/results/phase-16/7-reproducibility/replay-files.csv),
[`replay-differences.csv`](../experiments/results/phase-16/7-reproducibility/replay-differences.csv),
[`replay-cited-check.json`](../experiments/results/phase-16/7-reproducibility/replay-cited-check.json), ids `g7.replay.*`):

| File pair | Leaves | Equal raw | Set aside | Differ |
|---|---|---|---|---|
| `06-s3-prefix-sizes.txt` | 40 | 22 | 0 | **18** |
| `08-export-report.json` | 73 | 63 | 10 (run ID and `timingsMillis`) | 0 |
| `09-semantic-units-line-counts.txt` | 5 | 5 | 0 | 0 |
| Total of the three pipeline-output files | 118 | 90 | 10 | **18** |

The 08 result equals the Phase 15 figure (10 of 73 raw-unequal leaves, all run ID and timing). The Phase 15 check also
found all five semantic-unit files identical after dropping the run ID (cited, not recomputed: the unit files are not on
disk). The 18 differing leaves of file `06` (B-2core value, then B-4core value, from `replay-differences.csv`):

| Prefix | Leaf | B-2core | B-4core |
|---|---|---|---|
| `graph` (run total) | bytes / objects | 2004615979 / 3787 | 2005555219 / 3803 |
| `graph/communities` | bytes / objects | 81197453 / 659 | 82106438 / 675 |
| `graph/components` | bytes | 10324204 | 10340888 |
| `graph/edges` | bytes | 151937282 | 151938877 |
| `graph/metrics` | bytes | 38372041 | 38384027 |
| `graph/nodes` | bytes | 18688605 | 18688607 |
| `graph/path-evidence` | bytes | 637437 | 637414 |
| `graph/semantic-summaries` | bytes | 4162559 | 4162574 |
| `hadoop/j01-dblp-extract` | bytes | 37356616 | 37359081 |
| `hadoop/j03-exact-identifier-index` | bytes | 30829111 | 30834113 |
| `hadoop/j04-exact-identifier-join` | bytes | 15725004 | 15727284 |
| `hadoop/j05-blocking-key` | bytes | 14597681 | 14597581 |
| `hadoop/j07-publication-team` | bytes | 58791341 | 58795085 |
| `hadoop/j08-coauthor-pair-expansion` | bytes | 52369891 | 52368799 |
| `hadoop/j09-graph-candidate-export` | bytes | 153662641 | 153665510 |
| `resolved/er-resolve` | bytes | 17771984 | 17773700 |

The cluster, step, CloudWatch, cost and sampling files differ in 2,856 of 5,766 leaves, and the run records in 11 of 116;
these are expected, because cluster size is the experiment's variable. The Phase 15 check covered only the five unit
files.

Measured, from the two `06-s3-prefix-sizes.txt` files (label `aws`; moved here from 8.3, review N-7;
[2-core](agent-runs/phase-15/evidence/p15-w2/experiments/exp-b-scale-2core-extra/06-s3-prefix-sizes.txt),
[4-core](agent-runs/phase-15/evidence/p15-w2/experiments/exp-b-scale-4core-extra/06-s3-prefix-sizes.txt)): of the 16
byte differences, the object counts are equal for 14 (for example `hadoop/j01-dblp-extract` has 20 objects in both runs,
with 37,356,616 against 37,359,081 bytes) and differ for two (graph total 3,787 against 3,803, `graph/communities`
659 against 675). The sizes of the Neptune export prefixes (`graph/export`: 1,044 objects, 1,200,245,351 bytes;
`graph/neptune`: 260 objects, 498,646,460 bytes) are identical in both runs.

**Deployment from the approved plan** (label `aws`; [`deploy-checks.csv`](../experiments/results/phase-16/7-reproducibility/deploy-checks.csv)):

| Deploy record | Plan | Result | Plan checksum equals approved | Commit equal | Clean tree (plan record) |
|---|---|---|---|---|---|
| Phase 14 close (primary) | `p14-toggles-off-17` | PASS | yes | yes | yes |
| Phase 15, 6 records (4 distinct) | `p15-w1-analytics-on` | **FAIL at apply** | yes | yes | yes |
| | `p15-w1-toggles-off` (2 records) | PASS | yes | yes | yes |
| | `p15-w2-runtime-on` | **DEPLOYED-SMOKE-FAILED** | yes | yes | yes |
| | `p15-w2-toggles-off` (2 records) | PASS | yes | yes | yes |

The plan checksum matched the approved checksum in 1 of 1 Phase 14 record and 6 of 6 Phase 15 records
(`g7.deploy.phase14_plan_sha_match`, `g7.deploy.phase15_plan_sha_match`). The 6 Phase 15 records are 4 distinct records:
the two `toggles-off` deploy records of window 1 are byte-identical copies, and so are the two of window 2 (equal hashes
on [`INPUTS.sha256`](../experiments/results/phase-16/INPUTS.sha256) lines 510 and 527, and 531 and 714). The deploy records carry no clean-tree field;
the clean tree comes from the plan records. The Phase 15 gate lists the runtime-on result as closed, with the note that the
deploy's own smoke ran before the load ([Phase 15 gate](agent-runs/phase-15/human-gate.md)). The FAIL of
`p15-w1-analytics-on` is a result at the apply step, as the raw file records it.

**Regeneration of tables and plots** (label `local`; [validation log](agent-runs/phase-16/logs/phase-16-validation.log),
section 2; `g7.regenerate_tables_and_plots` points there). The orchestrator's observed results, not replayed by
documentation-engineer:

| Run | Against | Files regenerated | Equal | Differing |
|---|---|---|---|---|
| `pre-freeze-1` | tree | 80 | 80 | 0 |
| `pre-freeze-2` | tree | 85 | 85 | 0 |
| `pre-freeze-3` | tree | 86 | 86 | 0 |
| **`post-freeze-1`** | `SHA256SUMS` | 86 | **86** | **0** |

Result `ALL EQUAL` after the freeze: 86 of 86. The 86 files are the 88 frozen files minus `INPUTS.sha256` and
`ENVIRONMENT.txt`, which the scripts do not regenerate. Each group script also gave byte-identical output across two
output folders in its own run.

**Masked values** (label `local`; [`masked-joins.csv`](../experiments/results/phase-16/7-reproducibility/masked-joins.csv),
[`masked-key-resolution.csv`](../experiments/results/phase-16/7-reproducibility/masked-key-resolution.csv),
[`masked-values.csv`](../experiments/results/phase-16/7-reproducibility/masked-values.csv); also
[`masked-values-hex.csv`](../experiments/results/phase-16/7-reproducibility/masked-values-hex.csv)):

| Measure | Value | Id |
|---|---|---|
| Joins inventoried (by hand from the code) | 68 | `g7.masked.joins_inventoried` |
| Joins that read a file holding a mask token ("exposed") | 34 | `g7.masked.joins_exposed` |
| Joins that matched on a masked value ("affected") | **2** | `g7.masked.joins_affected` |
| Mask tokens in all 1,814 inputs | 13,716 in 82 files (`<account-id>` 13,679) | `g7.masked.occurrences` |
| Mask tokens with a hex digit directly before or after | 162 occurrences (the mask landed inside a hash or hex ID) | `g7.masked.hex_adjacent_occurrences` |
| Affected keys that resolve to exactly one value on the other side | 8 of 8 | `g7.masked.affected_keys_resolved_uniquely` |
| W1-A's join was the only affected one | **false** | `g7.masked.only_w1a_affected` |

The two affected joins:

| Join | Group, script line | Masked keys | How handled | Result |
|---|---|---|---|---|
| g3-02 | group 3, question 11 | 6 (6 bundles) | the masked hash is read as a pattern with the token as 12 unknown characters, and must match exactly one question hash (a wildcard match) | each of 6 keys matched exactly one question |
| g4-06 | group 4, E spend rows | 2 of 96 rows (fused/G/question 1/repeat 0 and vector/G/question 1/repeat 0) | linked by the nearest request start time inside the E run window (5 s tolerance) | the wildcard match equals the fallback attribution in 2 of 2 (`aws.e.masked_queryid_fallback_agrees_with_wildcard`) |

Result: 0 joins unhandled. 8 of 8 masked keys resolve uniquely. The fallback agrees with the wildcard match 2 of 2. No
figure changed (D-W1E-1). The mask also landed inside hashes in four E files (`02-per-mode-group.json`,
`04-spend-E-per-request.tsv`, `04-spend-E.json`, `05-audit-scan-masked.json`). No hash value is copied into this document.

### 8.3 Interpretation

- A clean tree of commit `062bc7b` builds and passes all tests, and every reported table and plot regenerates byte for
  byte from the listed inputs, before and after the freeze.
- The pipeline replay is **partly** shown. The export report and the unit line counts are equal. The Phase 15 check
  found the five unit files identical (cited). But the S3 byte sizes of 16 prefixes (the graph total counted as one)
  differ between the two cluster sizes, and so do the object counts of the graph total (3,787 against 3,803) and of
  `graph/communities` (659 against 675). The raw files do not give a cause.
  Two unverified explanations (both HYPOTHESIS, neither checked, because the output records are not on disk).
  (1) Part files, H-15: the number of part files may depend on cluster size, so byte sizes and object counts
  differ even when the records are equal. (2) The code-reviewer's alternative (review-report-2, NOTE): equal object
  counts with different byte sizes do not by themselves show that the record content differs. If the records carry
  the run ID (the provenance rule in `CLAUDE.md`) and the files are compressed, the run ID alone changes the
  compressed size even when the content is otherwise equal. Whether the files are compressed and which record
  fields carry the run ID was not verified. Explanation (2) would fit the 14 prefixes with equal object counts,
  which (1) cannot. Neither is shown. The on-disk evidence (measured in 8.2) makes explanation (1) weaker, not
  stronger: the object counts are equal for 14 of the 16 byte differences, so a different number of part files cannot
  explain those 14, and the Neptune export prefixes are identical in bytes and objects in both runs. Explanation (1)
  therefore covers at most the two prefixes whose object counts differ. Equality of the output records is shown
  only for the five unit files.
- All deploy records show matching plan checksums. Two Phase 15 deploys did not pass (`p15-w1-analytics-on` at apply,
  `p15-w2-runtime-on` at the deploy's own smoke). A passing deploy record does not show that every run was clean.
- The masked-value audit shows the Phase 15 masking did affect two Phase 16 joins. Both were handled, and no figure
  changed. The inventory was made by hand, so a join missed by hand is not excluded.

---

## 9. Missing data

### 9.1 Not measured, not applicable, or null in a `summary.json`

| Item | Status | Reason given in the raw file | Source |
|---|---|---|---|
| Researcher `exact_id`: precision, recall, F1 | undefined | 0 accepted pairs and 0 positives | [group 1](../experiments/results/phase-16/1-entity-resolution/summary.json) |
| Work `all` and `exact_id`: precision, F1 | undefined | 0 accepted pairs | same |
| Work `deterministic_bibliographic`: every measure | undefined | 0 labelled pairs | same |
| Work `probabilistic` and `llm_adjudicated`: precision, recall, F1 | undefined | 0 positives and 0 accepted pairs | same |
| 50k graph: referential integrity, duplicate rate, orphan rate, coauthor-edge support rate | not measured | the 50k export is not on disk, and nothing was copied from S3 (H-1). Only the cited B-4core loader verification exists (12 of 12 counts, 200 of 200 edges, 0 failures; C-3). No other 50k graph rate is available. | [group 2](../experiments/results/phase-16/2-graph/summary.json) |
| Retrieval recall@K for graph-only | not applicable | graph mode returns no semantic entries by design | [group 3](../experiments/results/phase-16/3-retrieval/summary.json) |
| Retrieval on the 8 G questions | not measured | no retrieval labels (H-3) | same |
| Precision at K and nDCG | not measured | no graded labels: one relevant unit per question | same |
| OpenSearch comparison | not implemented | OpenSearch was not built | same |
| Abstention quality, AWS and local-live sets | not measured | no expected-abstention labels | [group 4](../experiments/results/phase-16/4-answers/summary.json) |
| Whole-path graph validity, AWS and local-live; supporting-publication validity, local-live | not measured | no claims of that kind in the set | same |
| C run 1 | failed run | runner fault (the sampler file already existed); no measurement | [group 5](../experiments/results/phase-16/5-performance/summary.json) |
| F-api attempt 1 recovery | failed run | runner fault (the gate timed out; nothing was stopped) | same |
| API scaling delay in D | not observed | the API did not scale out | same |
| D concurrency c100 | not measured | not run, by decision; D has three levels, one fewer than the spec's "at least four" | same |
| D latency of HTTP 200 at c50 | not measured | no HTTP 200 response at that level | same |
| Worker failure recovery (experiment F of the worker, `exp-f-failure-recovery`) | not run, by decision | listed as not run in the Phase 15 gate ([`human-gate.md`](agent-runs/phase-15/human-gate.md) lines 41 to 42) | Phase 15 record |
| The 4-repeat variant of experiment E | not run, by decision | same lines (the cut order; the 2-repeat E was run) | Phase 15 record |
| Variability (interval) of any latency, delay, throughput or cost | not measured | one run per level and per EMR size; one C run (run 2) that ended RUNNER-FAILED and one completed F-api run (attempt 2) | [group 5](../experiments/results/phase-16/5-performance/summary.json) (`variability`) |
| Billed cost total | not yet available in the frozen group 5 output | label `aws`, billed, as posted (read 2026-11-29 after 13:38 CST, November month to date, lag about a day, final only in December): AWS $50.87 before credits, Anthropic $0.95, Voyage $0.00; see [`billed-totals.md`](agent-runs/phase-17/billed-totals.md) and section 6.2 | [group 5](../experiments/results/phase-16/5-performance/summary.json) (`cost.billed_total`) |
| First-pass acceptance by agent | not derived (needs human judgment) | the script's rule gives bounds only (0 to 32 of 76 units); 32 of 76 units undetermined. The script's note "every phase had a repair round" is contradicted by the human's phase 14 value of 0 (7.2) | [group 6](../experiments/results/phase-16/6-factory/summary.json) |
| Hook blocks that stopped an unsafe action | not derived (needs human judgment) | the file lists 35 candidate lines (`evidence-7.csv`), and the 35 is a lower bound (7.2); classifying each needs judgment | same |
| Ownership violations caught | not derived | no count-3 row exists in `not-derived.csv`. [`evidence-3.csv`](../experiments/results/phase-16/6-factory/evidence-3.csv) has 51 ownership-phrase candidate lines marked not classified; the 25 routing refusals (7.2) are not ownership violations | same |
| Artifacts substantially rewritten by the human | not derived (needs human judgment) | candidates only (`evidence-8.csv`) | same |
| Earlier accepted figures for the factory counts | not applicable | none is cited in the evidence | same |
| Clean-checkout build and regeneration (`g7.*` ids) | see the validation log | these are not computed by the script | [group 7](../experiments/results/phase-16/7-reproducibility/summary.json) |

### 9.2 Factory counts "not derived (needs human judgment)"

This is a known limit and is not asked for again at the gate (H-12). Only the 3 repair-round rows (count 5, phases 05,
14 and 15) were filled by the human. The 75 rows below are in
[`not-derived.csv`](../experiments/results/phase-16/6-factory/not-derived.csv), grouped by count id:

| Count id | What it needs | Rows |
|---|---|---|
| 1 | Did this agent's wave pass its gate without a repair round? (first-pass acceptance) | 32 |
| 6 | Manual interventions in the phase, for the phases without a "Manual changes" section | 10 |
| 6b | Human decisions that changed an agent's output | 16 |
| 7 | Classification of each hook-block candidate (stopped an unsafe action, or a false block) | 1 |
| 8 | Artifacts that needed substantial human rewrite | 16 |
| **Total** | | **75** |

### 9.3 Other missing data

- **Rating sheet has 12 answers, not the 20 that Y7 asked for (H-8).** Only 12 full answers from the Phase 15 AWS
  queries were archived. The answer text lives only in QuerySession rows, whose TTL is 24 hours. The human's read-only
  scan on 2026-11-29 at about 05:15Z found 0 items. The export was not made in time. The ratings are limited to those
  12 answers (see [section 10](#10-threats-to-validity)).
- **Retrieval on the 8 G questions is not measured (H-3).** No new labels were written.
- **Precision at K and nDCG: not measured: no graded labels.**
- **OpenSearch: not implemented.**
- **The 50k graph rates beyond the cited B loader verification are not measured (H-1, C-3).**
- **Billed cost totals:** AWS $50.87 before credits (label `aws`, billed, as posted; November month to date, read
  2026-11-29 after 13:38 CST), Anthropic $0.95 and Voyage $0.00, from [`billed-totals.md`](agent-runs/phase-17/billed-totals.md)
  (section 6.2). They lag about a day, may miss the hours of the cleanup, and the November invoice is final only in
  December. The frozen group 5 output has no billed field; no frozen value was changed.
- **A hook-block classification and the first-pass rate:** see 9.2.
- **The number of ownership violations caught is not derived.** The group 6 output has no count-3 row for it (9.2 does
  not list it either), so it is not asked for in `not-derived.csv`. This is a known limit (10.11). The 51 candidate lines
  in `evidence-3.csv` are not classified.
- **Worker F and the 4-repeat E were not run, by decision** (9.1).

---

## 10. Threats to validity

Each bullet names its source.

### 10.1 Threats listed in decision Y10

- **Gold-set size and selection.** 289 scored pairs (159 researcher, 9 researcher exact-group checks, 96 work, 25 work
  exact-group checks), with 5 "unsure" pairs left out of every cell and denominator. 40 accepted researcher pairs give
  precision intervals as wide as 0.912 to 1.000. The queue over-samples the uncertain band, so labelled-sample rates
  are not population rates. One human labelled all pairs. Sources: [group 1 summary](../experiments/results/phase-16/1-entity-resolution/summary.json)
  (`limitsOf289Pairs`, `unsurePairs`), [Phase 5 gate](agent-runs/phase-05/human-gate.md) lines 29, 40 and 95. The work
  half has 1 labelled match in the scored paths.
- **Scaled-down runs.** 10k and about 50k works on AWS (the 50k run is about 56k works in the raw scope), at most 10k
  vectors, and the 102k-work local run. Results at these sizes may not carry over to larger runs. Sources: [group 5](../experiments/results/phase-16/5-performance/summary.json), A11.
- **One benchmark, written by the same project.** The replay uses `benchmark-v1` (52 questions) and its fixture world,
  written by this project. The E questions and their T labels were generated by a project script (`generate_e_questions.py`).
  No independent benchmark was used. Sources: [group 4](../experiments/results/phase-16/4-answers/summary.json), [group 3](../experiments/results/phase-16/3-retrieval/summary.json).
- **Two EMR sizes only.** 2 and 4 core nodes, one run each, fixed size. No interval, and no managed scaling was exercised.
  Source: [group 5](../experiments/results/phase-16/5-performance/summary.json) (`variability`, `emr.*`).
- **The single served graph run.** The 48 E retrieval bundles that group 3 linked (48 of E's 96 audit bundles) cite one
  graph run, the 50k run `sc-run:v1:2966a78ff0e0...` (`g3.run_record`). The retrieval figures describe that one graph.
  The AWS answer set is not from one graph: its 7 window-1 answers (W1 load 6, W1 smoke 1) cite the 10k window-1 graph run
  (`sc-run:v1:29e274d2...`), and the answer rows do not record their graph run (review finding A-F2; defect A-F3 in 10.11).
  So the AWS answer figures pool answers from two graph runs. Sources: [group 3 run record](../experiments/results/phase-16/3-retrieval/summary.json),
  [`aws-by-source.csv`](../experiments/results/phase-16/4-answers/aws-by-source.csv).
- **Model nondeterminism on live queries.** Repeated E queries changed their answer status in 5 of 48 pairs
  (`aws.e.repeat_agreement` 0.896). One draw per repeat gives variability, not an interval. Source:
  [`aws-e-repeat-variability.csv`](../experiments/results/phase-16/4-answers/aws-e-repeat-variability.csv).
- **The reordered-author merge that entity resolution keeps (Phase 11 G2).** Two works with the same title and year and
  reversed author order are ACCEPTED (score 0.9866) under er-policy v1 and v2. It is not fixable under A8 and is a known
  limit. Phase 16 did not measure it. Sources: [Phase 11 gate](agent-runs/phase-11/human-gate.md) lines 53 and 54,
  [Phase 11 notes](agent-runs/phase-11/orchestrator-notes.md) line 57.

### 10.2 Threats added by the human (H-6)

- **A10 is NOT MET on the strict basis.** The instructor's ceiling is "AWS before credits plus all API costs". The
  Phase 15 gate recorded this and gave the project-only basis next to it. Billed figures (label `aws`, billed, as posted,
  read 2026-11-29 after 13:38 CST, lag about a day; [`billed-totals.md`](agent-runs/phase-17/billed-totals.md)).
  Strict basis, AWS before credits plus all API costs: $50.87 + $0.95 + $0.00 = **$51.82**, above the $25 ceiling:
  **A10 NOT MET**. Project-only basis: the bill includes the 2026-11-21 to 22 accidental Neptune deploy outside the
  project ($27.86 before tax, per the Phase 15 gate); without it AWS is about $18.9 with tax, about $19.85 with the API
  costs. The instructor has not agreed to that exclusion, and this document does not claim it. Credits (A11): $50.87
  before credits; $49.43 of a $50.00 promotional credit applied; about $1.44 out of pocket. Sources: [Phase 15 gate](agent-runs/phase-15/human-gate.md) lines 4 and 62 to 66,
  [Phase 15 final report](agent-runs/phase-15/final-report.md) line 92.
- **The F-api job-poll 403 flaw.** All 844 job polls returned 403 (174 in attempt 1, 670 in attempt 2). The runner's job
  observation is invalid. The signing of the colon in the job path is the Phase 15 HYPOTHESIS, by elimination, not
  reproduced. Job outcomes come from rows read afterwards. Sources: `f.job_poll_403_flaw`,
  [incident record](incidents/2026-11-28-f-api-task-stop.md), [Phase 15 final report](agent-runs/phase-15/final-report.md) lines 36 and 68.
  F-api attempt 1 also failed, because its gate block went only to the runner log.
- **Dead-letter behaviour is not shown.** No consumer reads the queues ([Phase 15 final report](agent-runs/phase-15/final-report.md) line 125, [gate](agent-runs/phase-15/human-gate.md) line 87).
- **The cold-start abstention.** The first smoke after the Neptune start abstained on a 10 s graph timeout (probable
  cold start). The same answer is item R06 in the ratings (usefulness 1). Sources: [Phase 15 final report](agent-runs/phase-15/final-report.md) lines 38 and 70.
- **A6's configuration hash cannot match by construction.** The B manifests' literal `configurationHash` rule is not
  met, because the hash covers the cluster ID, run paths and run label. A6 is met in substance. Sources:
  [Phase 15 gate](agent-runs/phase-15/human-gate.md) lines 60 to 61, [final report](agent-runs/phase-15/final-report.md) line 89.

### 10.3 Only 12 answers could be rated (H-8)

The rating sheet holds 12 answers instead of 20, because the QuerySession TTL (24 h) had deleted the rest before the
export. See [9.3](#93-other-missing-data).

### 10.4 The ratings (H-11)

- **One rater.** There is no inter-rater agreement.
- **Shared scores in five groups.** The human rated near-identical answers together, so the items in a group share their
  scores: **R01/R11, R02/R12, R03/R04/R07/R08, R05/R09/R10 and R06.**
- **Fewer independent judgements than items.** The 10 Phase 15 items are 4 independent judgements (R01/R11,
  R03/R04/R07/R08, R05/R09/R10, R06). Usefulness is 3.7 over items and 3.25 over groups; clarity is 3.4 and 3.5 (both in
  `ratings.phase15.*`). The mean over items weights large groups more.
- **Phase 15 is the primary figure.** The 2 Phase 14 items (R02, R12) are a separate figure, one judgement, and are
  never pooled with the Phase 15 items (C-6).

### 10.5 Retrieval at ceiling (H-14, C-8)

The T questions name the researcher, so the 1.0 scores are close to a name lookup. The target is at rank 1 in 32 of 32
fused and vector bundles. The set is small: 8 T questions, 2 repeats of the same questions. The result gives no
estimate for questions that do not name the target.

Fused retrieval equals vector-only retrieval by construction: the semantic retrieval call does not depend on the graph
results (`modules/rag/src/main/scala/org/scholarchain/rag/Runtime.scala` lines 115 to 117 and 305 to 308), and the key
lists are identical in all 16 (question, repeat) pairs. The fused and vector-only rows in group 3 are one measurement, so
this evaluation provides no separate "fused retrieval" result. Fusion's effect shows in the answers (group 4), not in the
ranking (review finding A-F1; [4.1](#41-method)).

### 10.6 The recall@10 plan correction (H-13, C-1)

The plan said recall@10 was not measured, because the cap was misread from a derived file that kept 5 keys. The code cap
is 2 x `maxCandidates` = 10, and every fused and vector bundle holds 10 entries, so recall@10 is measured
(`decisions` in the [group 3 summary](../experiments/results/phase-16/3-retrieval/summary.json)).

### 10.7 Masked values in the Phase 15 archive (H-16, C-5)

A known limit. The Phase 15 archive masked 12-digit runs as `<account-id>`, and in some files the mask landed inside
hashes (162 occurrences with a hex digit next to the token, in four E files). The audit of the Phase 16 joins:

- 68 joins were inventoried, and the inventory was made by hand from the code.
- 34 read masked files.
- 2 matched on a masked value.

| Affected join | Where | Masked keys | Method |
|---|---|---|---|
| g3-02 | group 3, question 11 | 6 bundles | wildcard match |
| g4-06 | group 4, E spend rows | 2 of 96 rows | nearest-start-time fallback |

Result: 0 unhandled. 8 of 8 masked keys resolve uniquely. The fallback agrees with the wildcard match 2 of 2. No figure
changed. W1-A's join (g3-02) was not the only affected one: g4-06 was affected too (D-W1E-1). The data is in
[`masked-joins.csv`](../experiments/results/phase-16/7-reproducibility/masked-joins.csv),
[`masked-key-resolution.csv`](../experiments/results/phase-16/7-reproducibility/masked-key-resolution.csv) and
[`masked-values.csv`](../experiments/results/phase-16/7-reproducibility/masked-values.csv). No hash value is copied here.

### 10.8 A reproducibility finding: the two 50k runs differ in S3 sizes (H-15, C-7)

`06-s3-prefix-sizes.txt` differs between B-2core and B-4core in 18 of 40 leaves: the byte sizes of 16 prefixes (15
prefixes and the graph total), and the object counts of the graph total (3,787 against 3,803) and of `graph/communities`
(659 against 675). The Phase 15 check covered only the five unit files, which are identical. The part-file explanation
is an **unverified guess**: the number of part files may depend on cluster size. It cannot be checked, because the
records are not on disk. The on-disk evidence weakens it: the object counts are equal for 14 of the 16 byte differences,
and the Neptune export prefixes are identical in bytes and objects (8.2, 8.3). A second explanation, also
**unverified**, is the reviewer's alternative (review-report-2, NOTE): if the records carry the run ID and the files
are compressed, the compressed size can differ even when the content is otherwise equal (as 8.3 states it). Compression and
the record fields were not checked. The table is in [8.2](#82-measured).

### 10.9 Statistical intervals

The Wilson intervals treat requests, claims, questions or answer pairs as independent. The raw note for experiment D says
that at c10 and c50 the requests were not independent (a burst against one admission limit), so those intervals are too
narrow.

Intervals this document does not present as valid (decision H-18):

- **Group 4 claim-level Wilson intervals at 0 % or 100 %.** For a claim measure the script uses a cluster bootstrap over
  answers, but switches to a claim-level Wilson interval when all claims or none have the status (because the bootstrap
  would have zero width). The switch depends on the outcome, not on whether claims cluster, and claims do cluster within
  answers, so these intervals are too narrow. They are marked "interval not reliable" in 5.2 with the plain count: AWS
  identifier 155 of 155, contradiction 0 of 1,518, coauthor edge 636 of 636, graph path 121 of 121, supporting
  publication 8 of 8; replay contradiction 0 of 243, coauthor edge 22 of 22, whole-path form 8 of 8, supporting
  publication 5 of 5; local-live numerical 66 of 66, contradiction 0 of 102, coauthor edge 9 of 9, graph path 4 of 4.
- **Group 3 intervals that pool the two E repeats as n=16** (the found-target rate and the "n=16" mean rows). The repeats
  are the same 8 questions asked twice, so they are not independent. The pooled intervals are not used. The per-repeat
  intervals at n=8 are kept.

Kept as they are: the group 1 Wilson intervals over gold pairs (as in Phase 5, decision Y5), the group 4 cluster-bootstrap
intervals, the question-level Wilson intervals in group 4, and the F1 bootstrap, which resamples from the confusion
matrix, not from the pairs.

### 10.10 Repair-round values (H-12)

The repair rounds for phases 05, 14 and 15 come from the human (05 = 3, 14 = 0, 15 = 1). They count repair rounds
recorded at the phase gate (H-19). In-wave review-and-repair cycles are a separate figure: phase 14 has two
REQUEST_CHANGES reviews (k22, k31-k32) and four repair-named reports, and phase 15 has more REQUEST_CHANGES reviews than
its one gate-recorded round (files in [7.2](#72-measured)). "Phase 14 = 0" therefore means no repair round at the gate,
not no repairs. The script's file-name cross-checks disagree for all three values (05 against the highest `repair-NN`;
14 and 15 against the count of repair-named agent reports); see the tables in [7.2](#72-measured). The human's values
stand.

### 10.11 Known defects in the frozen raw outputs (not fixed, Y9)

The raw outputs stay frozen: decision H-18 chose no `-v2` folder. The code review
([`review-report.md`](agent-runs/phase-16/review-report.md)) found the defects below in the scripts or in the frozen
outputs. None is fixed. They are **known limits, not fixed in Phase 17**: the human's decision was no script change,
no `-v2` folder and no experiment-engineer wave. The owner of a fix, if the human ever routes one, is
experiment-engineer. For each, the effect on the reported values is stated. Where the text of this document differs from the raw file because of a defect, this document follows the
correction named in the row.

| Review id | Defect | Effect on reported values |
|---|---|---|
| A-F3 | No AWS answer row, `aws.*` measure or `aws-set-definition.json` records the graph run (`g4_answers.py` drops `run.runId`). The AWS set pools answers from two graph runs (10k and 50k). | No reported value changes. The provenance field is missing. This document states the two runs in 5.2 and 10.1. |
| A-F4 | The group 4 claim measures switch to a claim-level Wilson interval at 0 % or 100 % (`interval_for`, `g4_util.py`), which is too narrow because claims cluster within answers. | Point values do not change. The intervals are not presented as valid; this document gives the plain counts (5.2, 10.9). |
| A-F5 | The group 3 found-target rate pools the two E repeats as n=16 (`S.wilson(tot, 2 * len(qs))`), and the "mean" rows are labelled n=16. | Point values do not change. The pooled intervals are not used (4.2, 10.9). |
| A-F6 | The raw method string says "answers that abstain contribute no claims". 1 AWS answer and 1 local-live answer abstain and carry claims. | No rate changes: the claims are counted. This document states the correct definition (5.1). |
| A-N1 | Every group 1 "Equals Phase 5 (...)" note has a doubled pointer (`evaluation.json#docs/.../evaluation.json#/...`). | Cosmetic. No value changes. |
| B-2 | The guard-block rule is the case-sensitive text "BLOCKED by" (`g6_lib.py`). Phase 15 reports record guard blocks in other wording that is never matched. | The count of 35 and the candidate list in `evidence-7.csv` are a lower bound. The 35 is reported as such (7.2). No other value changes. |
| B-4 | The raw note of `cost.model_spend.D` says "42 of 280 requests were admitted". D recorded 268 requests (8 + 60 + 200); 280 is the sum of the request caps. | No measure value changes. This document says 42 of 268 (6.2). |
| B-5 | `g6_factory.py` has hardcoded notes ("no phase 00-15 ended without a repair round", "all of phases 00-15 had at least one repair round") that contradict the human's phase 14 value of 0, and the unit rule counts BLOCKED-ON or FAILED as not first pass. | The first-pass values are "not derived" or rule bounds, so no reported value changes. This document marks them as script-rule bounds (7.2). |
| B-6 | The `variability` note says "one successful C run", but C run 2 ended RUNNER-FAILED. `recon.*` covers only a subset of the figures. | No value changes. This document corrects the wording (6.1). |
| B-11 | `not-derived.csv` has no count-3 row (ownership violations caught). | The count is missing, not wrong. It is listed as not derived (9.1, 9.3). |
| B-12 | The group scripts and `inputs.py` write into the frozen folder without checking for `SHA256SUMS`, and `freeze.py` protects only `SHA256SUMS`. A rerun with default options after the freeze overwrites frozen outputs instead of writing `-v2` (decision Y9). | No value changes. Only `sha256sum -c` detects an overwrite. The post-freeze check passed (1.2). |
| B-13 | `inputcheck.py` hashes only the files present, so a deleted listed input (for example one `requests-w*.tsv` under a group 5 tree entry) is not detected by the group script (a gap in decision Y3). | No value changes: `inputs.py check` and the masked-join union check catch a deletion, and `inputs.py check` found 0 differences (validation log section 2). |
| B-14 | `emr.b2_over_b4.pipeline_ratio` cites `emr-steps.json` as its source, but the value comes from `pipeline-record.json`. | Source note only. No value changes. |
| B-15 | The note "most requests at c10 and c50 were refused" is attached to `d.c1`, where all 8 requests got HTTP 200. | Note text only. No value changes. |
| B-16 | The note text of `recon.emr` with the figures is hardcoded, not computed (the check itself is computed). | No value changes. |
| B-17 | The commit and `approvedPlanSha256` equality checks between deploy and plan records are missing from the masked-join inventory. Both inputs hold no mask token. | No affected join was missed (the outcome would be "not exposed"). No value changes. |
| B-20 | The count of 18 "Manual changes" entries includes `phase-01/human-gate.md` line 168 ("No constitutional file was edited by hand"). The docstring says a "None" section gives 0, but a "- None" bullet would count as 1. | The count of 18 is approximate (7.2). No other value changes. |

Defects in the raw files that this document corrects in its own text and that need no row of their own are the doubled
n=16 labels (A-F5), the "lower bound" word for the replay coauthor-edge rule (A-F8, 5.1) and the ambiguous "graph
total" (B-21, 8.3). The group 1 output keeps the labeller's name in a quoted line (A-O1; decision H-20, no change).

---

## 11. Source index

| Item | Path |
|---|---|
| Decisions Y1 to Y12 | [`agent-runs/phase-16/prompt.md`](agent-runs/phase-16/prompt.md) |
| Human decisions H-1 to H-17, corrections C-1 to C-8, D-W1E-1 and D-W1E-2 | [`agent-runs/phase-16/orchestrator-notes.md`](agent-runs/phase-16/orchestrator-notes.md) |
| Validation log | [`agent-runs/phase-16/logs/phase-16-validation.log`](agent-runs/phase-16/logs/phase-16-validation.log) |
| Code review (parts A and B), Wave 3 | [`agent-runs/phase-16/review-report.md`](agent-runs/phase-16/review-report.md) |
| Cost log (Phase 15) | [`agent-runs/phase-15/cost-log.md`](agent-runs/phase-15/cost-log.md) |
| Agent reports | [`agent-runs/phase-16/`](agent-runs/phase-16/) |
| Frozen results | [`experiments/results/phase-16/`](../experiments/results/phase-16/) |
| Human ratings and factory counts | [`human-ratings.csv`](agent-runs/phase-16/human-ratings.csv), [`human-factory-counts.csv`](agent-runs/phase-16/human-factory-counts.csv) |
