# Phase 16 — final report (orchestrator)

Status: **stopped at the human gate.** Base commit 062bc7b (the Phase 15 close). Nothing is committed; the human
commits by explicit paths (H-17). Phase 16 made no AWS, Anthropic or Voyage call (Y1, Y12).

The full write-up is [`docs/evaluation.md`](../../evaluation.md). The frozen raw outputs are in
[`experiments/results/phase-16/`](../../../experiments/results/phase-16/): `SHA256SUMS` covers 88 files, sha256
`b7caaad4d0869ff4b90a921571730df7be32137fa10160930f5958c4b0ec71fa`. `INPUTS.sha256` has 1,814 entries. The decisions
and corrections are in [`orchestrator-notes.md`](orchestrator-notes.md). The build and regeneration evidence is in
[`logs/phase-16-validation.log`](logs/phase-16-validation.log).

## 1. Waves
| Wave | Agent | Result | Report |
|---|---|---|---|
| 0 | orchestrator | reconcile; inputs per group; 26 pinned hashes; stop for the Y7 answer text (H-4, H-8) | `orchestrator-notes.md` |
| 1-0 | experiment-engineer | input tooling, `INPUTS.sha256`, `ENVIRONMENT.txt` | `agent-report-experiment-engineer-w1-0.md` |
| 1-A, 1-B, 1-C (parallel) | experiment-engineer | groups 1-3, 4-5 (and the rating sheet), 6-7 (and `regenerate.py`) | `-w1-a.md`, `-w1-b.md`, `-w1-c.md` |
| 1b (parallel) | test-engineer | clean checkout `sbt clean check` in `/tmp/claude-1001/p16-clean`: PASS | `agent-report-test-engineer-w1b.md` |
| 1-D | experiment-engineer | ratings split by phase; pre-freeze regeneration 80/80 | `-w1-d.md` |
| human stop | human | `human-ratings.csv` (12 rows), `human-factory-counts.csv` (3 rows), H-11 to H-17 | `orchestrator-notes.md` |
| 1-E | experiment-engineer | ratings join, human counts, masked-join audit; 2 affected joins found (BLOCKED-ON, decided D-W1E-1) | `-w1-e.md` |
| 1-F | experiment-engineer | masked-key cross-check; **the freeze**; post-freeze regeneration 86/86 | `-w1-f.md` |
| 2 | documentation-engineer | `docs/evaluation.md` | `agent-report-documentation-engineer-w2.md` |
| 3 | code-reviewer ×2 (split by scope) | REQUEST_CHANGES (3 MAJOR, all wording or presentation) | `review-report.md` |
| 4 | documentation-engineer | one repair round, doc only (H-18 to H-20) | `agent-report-documentation-engineer-w4.md` |
| 4 re-review | code-reviewer | see section 5 | `review-report-2.md` |

## 2. Headline numbers per group
Labels follow A11: **local** (the r4 run, the gold set), **local (fixture world)** (the Phase 9 replay),
**local-live** (the local ask audit), **fixture**, **aws** (archived Phase 15 evidence). Every value is in the raw
file named, and `docs/evaluation.md` links each one.

| Group | Measure | Value | Label | Raw file |
|---|---|---|---|---|
| 1 Entity resolution | researcher precision, all paths | 40 of 40 = 1.000, Wilson 95 % [0.912, 1.000] | local | `1-entity-resolution/summary.json` |
| | researcher recall, all paths | 0.444 [0.346, 0.547], n=90 | local | same |
| | researcher F1, all paths | 0.615, bootstrap [0.509, 0.707] | local | same |
| | **negative:** LLM-adjudicated path recall | 0.025 [0.004, 0.129] | local | same |
| | work precision and F1 | undefined (no accepted work pairs) | local | same |
| 2 Graph correctness | referential integrity, 7 edge labels | 1.000 each | local (r4) | `2-graph/referential-integrity.csv` |
| | duplicates, self-pairs | 0 | local (r4) | `2-graph/duplicates.csv` |
| | orphans | Venue 224 of 654; Institution 1,616 of 34,676 | local (r4) | `2-graph/orphans.csv` |
| | coauthor-edge support | 2,600,504 of 2,600,504 | local (r4) | `2-graph/coauthor-support.csv` |
| | provenance audit | 30 of 30 edges trace to DBLP | local (r4) | `2-graph/provenance-audit-edges.csv` |
| | 50k run | cited B loader verification 12/12 counts, 200/200 edges; other rates not measured (H-1) | aws | `2-graph/summary.json` |
| 3 Retrieval (8 T questions) | recall@1/3/5/10, MRR, fused and vector | 1.000 per repeat, Wilson [0.676, 1.000] (n=8) | aws | `3-retrieval/recall-at-k.csv` |
| | **caveat** | at ceiling: the T questions name the researcher, so this is close to a name lookup (H-14); fused equals vector-only by construction (review A-F1) | | `docs/evaluation.md` 4.3, 10.5 |
| | graph-only recall | not applicable; found-target 16 of 16 per mode (interval not reliable, H-18) | aws | `3-retrieval/found-target-rate.csv` |
| 4 Answer quality | claim support, replay | 219 of 243 = 0.901 [0.850, 0.945] | local (fixture world) | `4-answers/summary.json` |
| | **negative:** numerical accuracy, replay | 125 of 140 (all 15 misses TEAM_SIZE) | local (fixture world) | same |
| | **negative:** abstention precision, replay | 8 of 11 (recall 8 of 8) | local (fixture world) | same |
| | claim support, local live | 87 of 102 = 0.853 | local-live | same |
| | claim support, AWS | 1,427 of 1,518 = 0.940 [0.921, 0.957]; with partial 0.982 | aws | same |
| | contradiction rate, AWS | 0 of 1,518 (interval not reliable, H-18) | aws | same |
| | human ratings, Phase 15 (10 items, 4 independent judgements, one rater) | usefulness 3.7 over items, 3.25 over groups; clarity 3.4 and 3.5 | aws answers, human-rated | `4-answers/ratings-groups.csv`, `ratings-joined.csv` |
| | human ratings, Phase 14 (R02, R12; separate) | usefulness 5.0, clarity 3.0 | aws answers, human-rated | same |
| 5 Performance | D non-2xx rate at c10 and c50 | 0.600 and 0.950; app 429 36 and 168, gateway 429 0 and 20; no API scale-out (CPU max 22.15 %) | aws | `5-performance/d-per-level.csv`, `summary.json` |
| | C scale-out | alarm to scaling activity 0.197 s; to first sample with desired 2: 7.519 s; to 2 running: 37.519 s | aws | `5-performance/summary.json` |
| | F-api recovery | gateway outage 34.033 s; first readyz 200 after 36.232 s; 8 of 60 requests got HTTP 500; 844 job polls got 403 | aws | `5-performance/f-recovery.csv` |
| | EMR (resource scaling, A6) | Spark step 1,966.2 s (2 core) against 842.1 s (4 core), ratio 2.335 | aws | `5-performance/emr-runs.csv` |
| | cost | estimated per run, from the run records and the cost log; **billed totals: deferred to Phase 17, after the final AWS cleanup (H-22)** | aws (estimated) | `5-performance/cost-per-run.csv` |
| 6 Factory (phases 00-15) | BLOCKED-ON events | 46 | local (records) | `6-factory/summary.json` |
| | guard-block lines in reports | 35, **a lower bound** (the rule misses other wordings; at least 19 Phase 15 lines cited) | local (records) | same, `docs/evaluation.md` 7.2 |
| | reviewer findings | BLOCKER 1, MAJOR 64, MINOR 288, NIT 60, NOTE 11 | local (records) | same |
| | repair rounds | gate rounds per phase; 05 = 3, 14 = 0, 15 = 1 supplied by the human (H-12, H-19); in-wave cycles listed separately | local (records) + human | `6-factory/plot-repair-rounds.csv` |
| | first-pass acceptance, hook blocks of unsafe actions, human rewrites, ownership violations | not derived (needs human judgment), a known limit (H-12) | | `6-factory/not-derived.csv` |
| 7 Reproducibility | clean checkout of 062bc7b | `sbt clean check` PASS: 2,775 tests, 0 failed, 8 skipped, 1 ignored | local | validation log section 1 |
| | regeneration of all tables and plots | ALL EQUAL, 86 of 86 against `SHA256SUMS` | local | validation log section 2 |
| | replay of the bounded pipeline (B 2-core against 4-core) | unit files equal; **finding:** S3 sizes differ in 18 of 40 leaves (part-file explanation an unverified guess, H-15) | aws | `7-reproducibility/replay-differences.csv` |
| | deployment from the approved plan | Phase 14: commit and plan sha equal; Phase 15: 6 records (4 distinct) equal; `p15-w1-analytics-on` FAIL at apply and `p15-w2-runtime-on` DEPLOYED-SMOKE-FAILED reported | aws | `7-reproducibility/deploy-checks.csv` |
| | masked values in the Phase 15 archive | 68 joins inventoried, 2 affected (g3-02, g4-06), both handled, 8 of 8 keys resolve, no figure changed | local | `7-reproducibility/masked-joins.csv`, `masked-key-resolution.csv` |

## 3. Not measured or not derived (full list: `docs/evaluation.md` section 9)
- Retrieval on the 8 G questions (H-3); precision at K and nDCG (no graded labels); OpenSearch (not implemented).
- The 50k graph rates beyond the cited loader verification (H-1).
- Abstention quality for the AWS and local-live sets; whole-path validity where no such claims exist.
- D at c100 (not run by decision); worker F and the 4-repeat E (not run by decision); variability for performance
  and cost (one run per level).
- 75 factory counts "not derived (needs human judgment)" (H-12), and the ownership-violation count.
- Y7 asked for 20 rated answers; 12 exist (H-8: 24 h QuerySession TTL, export not made in time).
- Billed cost totals: deferred to Phase 17, after the final AWS cleanup (H-5, H-22).

## 4. Threats to validity (full list: `docs/evaluation.md` section 10)
- Y10: the gold-set size and selection (289 pairs, 5 unsure left out); the scaled-down runs; one benchmark written
  by the same project; two EMR sizes; the single served graph run (the AWS answers also include 7 window-1 answers
  on the 10k run); model nondeterminism; the reordered-author merge (Phase 11 G2).
- H-6: A10 NOT MET on the strict basis; the F-api job-poll 403 flaw; dead-letter behaviour not shown; the cold-start
  abstention; A6's configuration hash cannot match by construction.
- H-8, H-11: 12 rated answers, one rater, five groups of near-identical answers.
- H-14, review A-F1: retrieval at ceiling, close to a name lookup; fused equals vector-only by construction.
- H-13: recall@10 was first planned as not measured (a misread cap) and is measured.
- H-16: masked values; two joins affected, both handled.
- H-15: the 50k S3 size differences.
- H-18: intervals that are not reliable (claim-level Wilson at 0 %/100 %, pooled repeats) are given as plain counts.
- Known defects in the frozen raw outputs, not fixed under Y9 (section 10.11), carried to Phase 17.

## 5. Review
- `review-report.md` (Wave 3): **REQUEST_CHANGES.** Part A: 1 MAJOR (fused equals vector-only by construction,
  presented as two measurements). Part B: 2 MAJOR (first-pass figures shown as definite; 35 guard blocks an
  undercount). No reported point value was wrong.
- Wave 4: one repair round of `docs/evaluation.md` only (H-18: no `-v2` folder).
- `review-report-2.md` (re-review): **APPROVE.** Every finding of both parts is resolved in the form the human
  chose. No BLOCKER or MAJOR remains, and nothing blocks the gate.
  - New MINOR **N-1** (confirmed by the orchestrator): `docs/evaluation.md:84-85` (1.5) says 8 F-api replays "stayed
    '202 QUEUED'". The Phase 15 record (`agent-report-experiment-engineer-exp-f-api-collection.md:111`) says those 8
    jobs all SUCCEEDED, so a completed recovery is listed as a negative result.
  - New NITs N-2 to N-9: the method of the guard-line list and its per-line counts; two "same" source cells; the
    phase-05 in-wave row; an unlabelled causal sentence (fusion); two tables without their own A11 label; measured
    S3 facts placed in Interpretation; the B-4core overrun missing from 1.5; "E bundles" for "48 linked T bundles".
  - NOTE: an alternative, unverified explanation of the 50k byte differences: the run ID in compressed records
    changes sizes even when the content is equal.

## 6. Process record
- **Guard blocks, none worked around:**
  - Orchestrator: Wave 0 K1, K2 and X1 (×2); Wave 1 X1 (×2).
  - Agents: W1-A 3, W1-B 5, W1-C 6, W1-D 2, W1-E 3, Wave 2 4, test-engineer 1.
  - All are recorded in the reports.
- **Disclosed rule slips:**
  - W1-A edited `g2_graph.py` once with a `python3` heredoc instead of Edit.
  - In W1-E the auto-mode classifier denied a heredoc edit of `g6_factory.py`; it was redone with Edit.
- **Parallel scratch collision:** W1-C deleted a shared `/tmp/claude-1001/p16a` that W1-A was also using. W1-A reran;
  no output was affected.
- **test-engineer's final hand-back** was refused by the harness ("one report per result") and was obtained by
  message.
- **Corrections recorded as the evidence won:** C-1 to C-8, C-7a. The orchestrator told the human two wrong details at
  the ratings stop (C-7, all 8 Hadoop prefixes; and that W1-A's join was the only masked one) and corrected both.

## 7. For the human at the gate
0. **N-1, done at the gate (H-21).** The human authorized a one-line erratum outside the repair-round count.
   `docs/evaluation.md` 1.5 now says the 8 replays returned "202 QUEUED" as new jobs, which later SUCCEEDED (incident
   record timeline). They are no longer a negative result (`agent-report-documentation-engineer-erratum.md`).
1. **Billed totals (H-5, H-22):** deferred to Phase 17, after the final AWS cleanup. The placeholders in
   `docs/evaluation.md` (6.2, 9.1 and 9.3) stay and hold no number.
2. **Commit by explicit paths:**
   - `experiments/evaluation/` (the scripts and `inputs/*.list`, `pinned.sha256`);
   - `experiments/results/phase-16/` (88 files, including `SHA256SUMS`);
   - `docs/evaluation.md`;
   - `docs/agent-runs/phase-16/`.

   Note that `.git/info/exclude` line 19 lists `docs/agent-runs/phase-16/`, so `git add` of those paths needs `-f`,
   or the line must be removed first.
3. **Clean-checkout log (H-23):** archived by the human as `logs/p16-clean-check.log`. The sha256 `10c94065…64bc5` is
   verified.
4. **Restored hashes in `masked-key-resolution.csv`:** review part B found all three 12-digit runs unmasked in the
   archived `EvidenceBundle.json`, which the archive masks for the account number. So none is the account number.

## 8. Carried to Phase 17
- **experiment-engineer:** the known defects in `docs/evaluation.md` 10.11:
  - review A: F3 (graph-run field), F4 and F5 (intervals), F6 (method string), N1;
  - review B: 2 (guard-block rule), 4, 5, 6, 11 (count-3 row), 12 (freeze guard on default reruns), 13 (a deleted
    input is not detected), 14 to 17 and 20.

  Each fix to raw outputs writes a `-v2` folder (Y9).
- **documentation-engineer:**
  - the re-review nits N-2 to N-9 in `docs/evaluation.md` (N-1 was fixed at the gate, H-21). This includes 6.2 and
    the F-api interpretation, which still describe the 8 replays only as "202 QUEUED";
  - the billed totals in the placeholders after the final AWS cleanup (H-22).
  Also add the reviewer's alternative explanation of the 50k byte differences (run ID in compressed records) next to
  the part-file guess, both unverified.
- **build-engineer, observation only:** one `sbt check` runs the tests twice (validation log section 1).
- **Factory counts for phases 16 and 17** are added at the Phase 17 gate (Y8).
