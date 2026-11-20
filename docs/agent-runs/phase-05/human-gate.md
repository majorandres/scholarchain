# Phase 05 — Human gate

- Phase: 05, entity resolution and the gold-set evaluation
- Reviewer: Andres Popoca
- Date: 2026-11-18
- Claude Code: 2.1.316 (native Linux install in WSL2 Ubuntu 22.04; auto-update disabled)
- Agents:
  - domain-engineer, dataset-engineer, hadoop-engineer, entity-resolution-engineer, test-engineer and build-engineer (all Sonnet 5.5);
  - code-reviewer (Opus 5.5);
  - orchestrator (Opus 5.5).
- LLM adjudication: `claude-haiku-5-5`, prompt `prompt-v1`, through the Anthropic API (E9, approved by the instructor in place of Bedrock).
- Work orders: prompt.md (spec Phase 5 text verbatim plus E1 to E16), part-a-repair-prompt.md, part-a-repair-02-prompt.md, part-b-prompt.md and part-b-repair-01-prompt.md. The human decisions are decisions.md, P5-1 to P5-24.

## What was reviewed
- Every agent report (`agent-report-*.md`) and both orchestrator notes.
- The archived diffs (`diff-*.patch`, including `diff-phase-05-tracked-vs-eaf54f8.patch`) and the logs under `logs/`, including every red and green test log.
- review-report.md: REQUEST_CHANGES, with 2 MAJOR, 8 MINOR and 7 NIT findings. Neither MAJOR was leakage, a secret or a wrong merge.
- review-report-repair-01.md: APPROVE, with 2 MINOR and 3 NIT new findings (N1 to N5).
- The two MAJOR findings were confirmed by reading the code before the repair (Evaluation.scala lookup, Resolver.deriveRunId).
- No constitutional file is in the change set.

## Spec gate
| Gate item | Result | Evidence |
|---|---|---|
| Exact-ID conflicts never merge silently | PASS | Different ORCIDs or DOIs are REJECTED `id_differs:*` before scoring (P5-4). Conflict groups become CONFLICT, demoted edges never merge, and two mentions kept apart never share a `canonicalId` (P5-18, CanonicalIdSpec red 3 of 7, then green). ErConflictNeverMergesSpec. |
| The LLM can abstain, and invalid responses become ABSTAIN | PASS | B2: abstain 219, invalid 1 (`cited_field_not_in_input`), recorded as abstain. ErAdjudicationSpec. |
| LLM only on a bounded band; strict schema; no new identifier; cache by input, prompt, model and policy | PASS | 300-call cap (core default now 300, `--max` clamped), 650k token bound (P5-18). DecisionSchema checks cited fields against the input. The cache key holds the four E10 parts. |
| Accepted, rejected, unresolved and conflict outputs; a review queue | PASS | The resolve outputs under `target/resolve-b3d/`; `gold/review-queue-v2.csv` (294 rows, raw fields only, P5-8). |
| At least 200 manually reviewed pairs | PASS | 294 labeled, 289 used (5 unsure left out). |
| Gold examples trace back to their source records | PASS | The queue carries source and source record IDs on both sides; the false-negative list carries traced IDs. |
| Gold labels are human-reviewed, the time is recorded, no agent wrote a label | PASS | P5-16. See "Labeling" below. |
| Precision, recall, F1, confusion matrix and coverage, per entity kind and per path | PASS | `b3-results-final/evaluation.md` and `.json`, with 95% Wilson intervals (P5-17). |
| At least ten false positives and ten false negatives when available | PASS | 2 false positives exist, both listed; 51 false negatives, traced in `false-negatives.csv`. |
| Threshold sensitivity | PASS | The threshold tables, 0.05 to 0.95 in steps of 0.05. The thresholds were frozen before labeling and not changed. |
| Policy, features, thresholds, model and prompt versions, unresolved rate, representative errors are reported | PASS | evaluation.md and summary.json. |
| No label leakage into matching (E13); no secret read or logged (E11) | PASS | Both reviews. The module and cross-module leakage tests forbid every `labels-vN`. |
| code-reviewer: APPROVE | PASS | review-report-repair-01.md |

## Labeling
- Andres Popoca labeled all 294 pairs of `review-queue-v2.csv` on 2026-11-17, in about 1.5 hours, on the local page of P5-15. The page showed the two records side by side, marked fields as same or different by plain text comparison, and showed no feature, score, path or outcome.
- No agent wrote a label. The file was copied unchanged to `gold/labels-v2.csv`, sha256 `907f36095e7f52ee05895c84628a97160e8f9073066cc9ab4d64c225fb73a918`, and that hash held through every run of Part B.
- Counts: researcher 97 match, 71 non-match, 2 unsure; work 26 match, 95 non-match, 3 unsure.
- All 294 labels are held-out. The policy, thresholds and prompt were frozen before labeling, and nothing was tuned on them (P5-17). No correction was made.

## Results (run `sc-run:v1:f0c9d0c8…0364`, archived in `b3-results-final/` with SHA256SUMS)
| Scope | Precision (95% interval, n) | Recall (n) | Unresolved |
|---|---|---|---|
| Researcher, candidate pairs | 1.000 [0.912, 1.000], 40 | 0.444 among candidate pairs, 90 | 0.399% |
| Work, candidate pairs | undefined, no accepted pair (n=0) | 0.000 among candidate pairs, 1 | 6.6% |
| Exact-group check, researcher | 0.778, 9 | 1.000 cluster-level, 7 | |
| Exact-group check, work | 1.000, 25 | 1.000 cluster-level, 25 | |

- The exact-group checks are cluster-level checks on complete J04 groups, not candidate pairs (P5-20). They hold both false positives: one ORCID shared by two people.
- The one labeled work match among candidate pairs ("Bias in Book Recommendation", RecSys 2024) was REJECTED on the exact-ID path: the OpenAlex record also carries a thesis DOI, which differs from the ACM DOI.
- LLM path: 270 calls, 301 answers applied (31 by shared input, P5-23), accept 3, reject 79, abstain 218, invalid 1. Cost $0.0735 (505,961 tokens in, 45,875 out). The 73% abstention is reported as it is; the prompt and model were not tuned (P5-19).
- Pipeline (A5, tier-main run-a3): exact_id CONFLICT 139,535 → 17,542; accepted pairs 153,310 → 269,286; 10 suspect groups of 150,577 (0.0066%).

## Repair rounds
- **Part A repair (A4) and repair-02 (A5):** er-policy-v2; ORCID groups that clash only on OpenAlex IDs are complete (P5-10); the suspect-identifier guard (P5-6, P5-11); v2 as the core default (P5-12); queue v2.
- **Part B, during B3:** two defects in how `resolve` applied the cache (lookup by candidate ID; details loaded only for cache endpoints), each fixed with a test that failed first. The first two B3 runs are kept as evidence.
- **Part B repair-01:** both MAJOR review findings (the exact-group row; the cache in the run ID and summary.json) and six small fail-closed fixes (P5-20, P5-21), each with a test that failed first.

## Independent verification by the human (2026-11-18), on a throwaway copy outside Claude Code
- On the final tree, copied without `target/`, `.bsp` or `datasets/raw`: `sbt -batch check` exit 0 in 17 min. core 175 on each Scala version, entityResolution 212, entityResolutionKeys 57, hadoop 201, integrationTests 191, no failure.
- A scan of every new and changed file found no API key, AWS key or personal email address.
- Nothing over 1.2 MB is among the files to commit. The largest are the archived patches and the 520 KB adjudication cache, which E10 commits on purpose.

## Decision
ACCEPTED after Part B repair-01

Ratification statement: I ratify the Phase 5 entity resolution and gold-set evaluation as committed with this record. The spec gate passes. I accept the decisions in decisions.md, the deferred findings (P5-22, P5-24) and the remaining risks below.

## Deviations and refinements
- **Entity resolution is cross-source only** for DBLP identity (E1), and J06 skips same-source pairs (E2).
- **The Anthropic API and `claude-haiku-5-5`** in place of Bedrock, as the instructor approved; the Bedrock switch stays in configuration.
- **The token bound is 650,000** for B2, not 400,000 (P5-18).
- **sbt scalafmt** on an agent's own files counts as a tool (P5-18).
- **The P5-9 premise was wrong** and is corrected in P5-23: a nameless Crossref author is dropped on its own, not the whole record.

## Process notes
- **B2 ran in a plain shell** by the human, with the key set there. No agent read the key or made a real call.
- **Recorded process deviations**, all disclosed: dataset-engineer's shell edit of `fetch_enrichment.py` (P5-9); orchestrator heredocs into docs/agent-runs.
- **Guard false blocks** (M1, W4, X1, K2) were accepted as known limits. None was worked around.
- **The planning session** wrote decisions.md, every repair prompt and this file, built the labeling page, and ran the clean-copy check. It wrote no label, no agent-owned path and no constitutional file.

## Manual changes
- docs/agent-runs/phase-05/** is human-owned.
- `gold/labels-v2.csv` is the human's file. Its executable bit is cleared before the commit (mode 0644).
- The large run outputs stay under `target/` and are not committed; their sha256 values are in the agent reports.
- .claude/settings.local.json and `.claude/settings.local.json.bak` are human-local and not committed.

## Remaining risk
- **Work resolution has almost no evidence on candidate pairs:** one labeled match, rejected because one record carries a second (thesis) DOI. A strict DOI cannot-link rejects such pairs. Work matches are carried by the exact DOI groups. The report must say so.
- **Researcher recall among candidate pairs is 0.444.** Precision was favoured: the LLM abstained on 73%, and the unresolved band stays unresolved.
- **The gold set is small:** 40 accepted researcher pairs and intervals as wide as [0.912, 1.000]. The report discusses the sample-size limits (P5-17).
- **Canonical IDs depend on the whole run** when a stray record holds a shared identifier (finding 7). Phase 6 must not look clusters up by ORCID or dblp homepage alone.
- **Deferred to Phase 6 housekeeping (P5-22, P5-24):** findings 3 (rest), 7 (behaviour), 9 (hadoop counter), 11 to 17, and N1 to N5. N1: Phase 6 reads `summary.json`'s `adjudicationCache` to tell an adjudicated run.
- **EMR (H8)** is still not run.

## Accepted commit
See commit.txt.

**Accepted commit (as recorded in commit.txt):** 20673c393901cb35a5f6572fcdbcbffe07aec62b
