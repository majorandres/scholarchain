# Phase 05 — Part B repair-01 (after the B4 review)

Read docs/agent-runs/phase-05/decisions.md first, P5-20 to P5-23, then review-report.md. The rules of part-b-prompt.md still apply:
- Files change only through Write or Edit (sbt scalafmt on an agent's own files is a tool, P5-18).
- No agent reads, prints or logs `ANTHROPIC_API_KEY`, and no agent makes a real API call. This repair needs no call: the cache already holds every answer.
- No agent writes or edits anything under `gold/` or `adjudications/`.
- Commit nothing.

Take a pre-repair snapshot first, by the same rule as Part B, for the diffs.

## Wave R1 (parallel)
- **entity-resolution-engineer** (modules/entity-resolution/**). Every item gets a test that fails on the current code; keep each red log.
  1. P5-20 finding 1: the `exact_group_check` row in evaluation.json and evaluation.md. Per-path, "all" and recall-among-candidate-pairs rows count `recorded=true` pairs only. `recallStatement` says so.
  2. P5-20 finding 2: the cache sha256 in `deriveRunId` when `--adjudications` is given; the cache path, sha256 and entry count plus the chain input directories in `summary.json`; the README B3 command no longer pins `--run-id`.
  3. P5-21: the `--max` clamp and safe parse; refuse a missing `--adjudications` file; `evaluate` refuses a non-empty `--out`; the module leakage check forbids `labels-v[0-9]+`; "answers applied ≥ calls" and `applied_by_shared_key` in the README and the LLM-path report; the one-line blocking-recall note.
  4. P5-22 finding 7: fix the false comment in `Clusterer.scala` ("never shared") with Edit. No behaviour change.
- **domain-engineer** (modules/core/**): set `maxAdjudicationsPerRun` to 300 in `scholarchain-defaults.conf` (P5-21, E9). Update ConfigSpec if it pins 1000. Nothing else.

Gate: `sbt check` passes.

## Wave R2 (entity-resolution-engineer, after R1)
- `resolve` (v2) on run-a3 with `--adjudications modules/entity-resolution/adjudications/adjudications-v2.jsonl` into a new `--out target/resolve-b3d/…`, with no `--run-id`. Then `evaluate` with `labels-v2.csv` into a new `--out`.
- Acceptance:
  - the run ID differs from A5's `sc-run:v1:6b315e…c7f5`, and `summary.json` carries the cache sha256 `eed227cd…ab8de`;
  - 301 answers applied, 31 by shared key, `details_missing` 0;
  - every decision count and LLM-path number equals the b3c run's, since only reporting and provenance changed. Any difference is traced, not fixed;
  - the `exact_group_check` row holds 34 pairs (25 work, 9 researcher), and the candidate-pair rows match the supplementary view of the b3 report (researcher precision 1.000 [0.912, 1.000] n=40, recall 0.444 n=90).
- Archive the small outputs in `docs/agent-runs/phase-05/b3-results-final/` with `SHA256SUMS`. Leave `b3-results/` untouched as the superseded evidence.
- Check that `gold/labels-v2.csv` and the cache keep their sha256 values.

## Wave R3
- `sbt check` into `logs/part-b-repair-01-validation.log`, followed by `git status --short`.
- **code-reviewer** re-review: the repair diff, plus findings 1, 2, 3 (module part), 4, 5, 6, 8 and 10 of review-report.md. Confirm that the deferred findings of P5-22 are unchanged and that no policy, prompt, Scorer, Decider or label file changed. Save it as `review-report-repair-01.md`.

## Evidence
- Reports: `agent-report-<agent>-r1.md`, `agent-report-entity-resolution-r2.md`.
- Diffs: `diff-<area>-part-b-repair-01.patch`, against the pre-repair snapshot. Regenerate `diff-phase-05-tracked-vs-eaf54f8.patch` and its file lists.
- Logs: the red and green logs, and the validation log.
- Stop at the human gate. Commit nothing.
