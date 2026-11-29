## Headline numbers

Groups 6 and 7 are written and run, and so are `regenerate.py` and `freeze.py`. All numbers are label `local` (Group 6, repository documents) or `aws` (Group 7 replay and deployment). Phases 00 to 15 only; Phases 16 and 17 are added at the Phase 17 gate, and the output says so. Only Markdown files are read (499 files; logs, patches and JSON are not).

### Group 6, folder `experiments/results/phase-16/6-factory/`
Every count has an evidence CSV with phase, file, line and text.
- **Count 2, BLOCKED-ON events: 46** (`evidence-2.csv`).
  - Rule: a line starting `STATUS: BLOCKED-ON` in an `agent-report*` or `review-report*` file, one event per file.
  - Quoted copies in prompts, role files and notes, and later lines in the same file, are listed with `counted=no` and the reason. The 16 quoted lines in `phase-01/agent-report-group-2.md` are not events.
  - By agent: deploy 9, test 8, domain 6, hadoop 4, experiment 4, infra 3, storage 3, build 2, entity-resolution 2, rag 2, factory 1, code-reviewer 1, incident-responder 1.
  - By phase (00 to 15): 0,1,2,0,7,7,0,1,0,5,0,1,1,1,11,9.
- **Count 3a, guard block lines in agent and review reports: 35** (`evidence-3.csv`).
  - One line can describe several blocks (for example "Seven of my own Bash calls").
  - Zero such lines in orchestrator or gate files.
  - By class on the line: X1 8, W4 6, K2 3, K1 2, M1 2, P1 2, W1 2, A1 1, DT 1, P3 1, T1 1; no class stated on 6 lines.
- **Count 3c, BLOCKED-ON events whose OWNER names another agent: 25.**
  - These are routing refusals.
  - W1 path-fence lines (count 3d, the ownership fence): 2.
  - 51 lines of ownership wording and 14 gate or final-report "guard block" mentions are listed as candidates, not counted.
- **Count 4, reviewer findings:** 60 review-report files, 424 parsed finding rows (`evidence-4.csv`, per-report verdict lines in `evidence-4-reports.csv`).
  - By severity: BLOCKER 1, CRITICAL 0, MAJOR 64, MINOR 288, NIT 60, NOTE 11.
  - Per-phase values are in `plot-findings-by-severity.csv` and `counts.csv`.
  - Phase 11 scale: critical / major / minor (`docs/agent-runs/phase-11/prompt.md:116`).
  - Two reports yield no finding rows (`phase-01/review-report-closure-2.md` and `phase-14/review-report-k27-rereview.md`). Both are APPROVE verdicts in a prose layout.
  - Files with several rounds count each round's rows.
- **Count 5, repair rounds per phase.**
  - Stated by the gate decision line, phases 00 to 15: 1,7,2,3,2,HUMAN,2,1,1,1,1,2,1,1,HUMAN,HUMAN.
  - Phase 05 says "Part B repair-01", so it is `HUMAN AT GATE`. Phases 14 and 15 state no number.
  - A cross-check from file names (highest repair-NN, repair-named reports, review reports) is in `plot-repair-rounds.csv`.
  - Mismatches are visible there: for example phase 07 states 1 and file names reach repair-04; phases 09, 10, 12 and 13 state 1 and have no repair-NN file.
- **Count 6, manual changes entries**: the human-gate "Manual changes" bullets give 0,5,3,3,3,4 for phases 00 to 05. Phases 06 to 15 have no such section and are `HUMAN AT GATE`.
  - Candidate mention lines for those phases (the phase 14 and 15 "Manual interventions" notes) are in `evidence-6.csv`.
  - Human decisions that changed an agent's output: `HUMAN AT GATE`.
- **Count 1, first-pass acceptance by agent: `HUMAN AT GATE`** for every agent (`counts.csv`, `evidence-1.csv`, `evidence-1-summary.csv`).
  - Unit: (phase, agent) with at least one initial, non-repair report. 76 units.
  - 36 units have a repair-named report by the same agent. 8 have an initial report that is not COMPLETE. Both groups are certainly not first pass.
  - 32 units are undetermined. The script cannot confirm any unit as first pass, because every phase 00 to 15 had a repair round, so it cannot tell whether a repair was due to that agent.
  - Upper bound for all agents: 32/76. Per-agent bounds: build 5/8, dataset 3/5, deploy 1/2, documentation 1/3, domain 2/10, entity-resolution 1/2, experiment 0/3, factory 1/3, hadoop 1/3, incident 0/1, infra 0/4, rag 4/6, service 4/5, spark 4/6, storage 2/7, test 2/7, and one report with no OWNER line 1/1.
  - The evidence CSV adds a hint column: finding rows naming the agent in REQUEST_CHANGES reviews.
- **Count 7, hook blocks of unsafe actions: `HUMAN AT GATE`.** The candidate list is `evidence-7.csv` (36 rows, class and hook, with blank columns for the human).
- **Count 8, artifacts substantially rewritten by the human: `HUMAN AT GATE`.** The candidates are in `evidence-8.csv`.
- `human-fill.csv` has 78 rows saying what the human fills and where to look.
- Plots: `plot-repair-rounds.png` and `plot-findings-by-severity.png`, each with a CSV of the same basename.
- Earlier figures: no earlier accepted figure for these counts is cited in the evidence. `summary.json` says so.

### Group 7, folder `experiments/results/phase-16/7-reproducibility/` (label `aws`)
- **Replay of the bounded pipeline.**
  - Compared 25 file pairs (2-core against 4-core) with the run ID, timing, timestamp, path and cluster-ID fields set aside.
  - Every rule and every field set aside is named in `replay-setaside-rules.csv` and `replay-setaside.csv`.
  - `08-export-report.json`: 73 leaves, 63 equal, 10 set aside (the run ID plus 9 `timingsMillis`), 0 differ. This equals the earlier Phase 15 figure (73 leaves, 10 differing, `15-determinism-b4-vs-b2.txt:10`).
  - `09-semantic-units-line-counts.txt`: 5 of 5 equal.
  - **A difference the Phase 15 check did not cover:** `06-s3-prefix-sizes.txt`, read as per-prefix object counts and bytes, differs in 18 of 40 leaves.
    - These are the byte sizes of 16 prefixes, including all 8 hadoop job prefixes and the resolved prefix, plus the graph total and the `graph/communities` object count (659 against 675).
    - Details are in `replay-differences.csv`. I did not infer a cause.
    - Pipeline-output files with a differing leaf: 1 of 3.
  - `pipeline-record.json` differs in `configurationHash`, `runLabel` and the graph run ID list, as expected under A6. Environment files differ by design, because cluster size is the variable.
  - Files 10 and 11 hold different analyses per run (kind `analysis-note`) and are not counted as outputs. Files 15 and 16 exist only for the 4-core run (`replay-no-counterpart.csv`).
  - The five unit JSONL files are not on disk. Their method and result are cited in `replay-cited-check.json` from `15-determinism-b4-vs-b2.txt` (all five identical after dropping runId).
- **Deployment from the approved plan.**
  - Primary, Phase 14 deploy (plan `p14-toggles-off-17`): plan sha256 equal, commit equal, plan record says tree clean (infra_scripts and all).
  - The deploy record has no clean-tree field, so the clean-tree check rests on the plan record only.
  - Supporting, 6 Phase 15 deploy records: plan sha256 and commit equal in 6 of 6, clean tree per plan record 6 of 6.
  - Two of those deploys were not PASS and are reported: `p15-w1-analytics-on` is FAIL at `apply`, and `p15-w2-runtime-on` is DEPLOYED-SMOKE-FAILED.
  - Details are in `deploy-checks.csv`.
- **Clean checkout:** `summary.json` status "see validation log" (`docs/agent-runs/phase-16/logs/phase-16-validation.log`). Not computed.
- **Regenerating tables and plots:** status "see validation log" (same file). Not computed.
- **Not measured, and why:** nothing in Groups 6 and 7 is "not measured". Items that are `HUMAN AT GATE` are listed above.

## Report contract

STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: phase-16 W1-C

FILES CREATED:
- /home/majorandres/scholarchain/experiments/evaluation/g6_lib.py
- /home/majorandres/scholarchain/experiments/evaluation/g6_factory.py
- /home/majorandres/scholarchain/experiments/evaluation/g7_compare.py
- /home/majorandres/scholarchain/experiments/evaluation/g7_reproducibility.py
- /home/majorandres/scholarchain/experiments/evaluation/regenerate.py
- /home/majorandres/scholarchain/experiments/evaluation/freeze.py
- /home/majorandres/scholarchain/experiments/evaluation/inputs/g6.list
- /home/majorandres/scholarchain/experiments/evaluation/inputs/g7.list

FILES MODIFIED: none. (`INPUTS.sha256` is regenerated by `inputs.py build`; see OUTPUTS.)

OUTPUTS (written by scripts):
- /home/majorandres/scholarchain/experiments/results/phase-16/6-factory/ (18 files: counts.csv, coverage.csv, evidence-1.csv, evidence-1-summary.csv, evidence-2.csv, evidence-3.csv, evidence-4.csv, evidence-4-reports.csv, evidence-5.csv, evidence-6.csv, evidence-7.csv, evidence-8.csv, human-fill.csv, plot-repair-rounds.csv/.png, plot-findings-by-severity.csv/.png, summary.json)
- /home/majorandres/scholarchain/experiments/results/phase-16/7-reproducibility/ (8 files: replay-files.csv, replay-differences.csv, replay-setaside.csv, replay-setaside-rules.csv, replay-no-counterpart.csv, replay-cited-check.json, deploy-checks.csv, summary.json)
- /home/majorandres/scholarchain/experiments/results/phase-16/INPUTS.sha256 (rebuilt several times with `inputs.py build`; last build 1691 entries, `inputs.py check` 0 differences)
- Temporary, under /tmp/claude-1001/: p16-d1, p16-d2, p16-copy, p16-regen/t1 to t4, scratch scripts (explore*.py, cmpdirs.py, entrytest.py)

COMMANDS RUN:
- `python3 -B experiments/evaluation/inputs.py build` and `check`
- `python3 -B experiments/evaluation/g6_factory.py` with `--out-root` /tmp/claude-1001/p16a, p16-d1, p16-d2, and the default
- `python3 -B experiments/evaluation/g7_reproducibility.py` with the same out-roots
- `python3 -B /tmp/claude-1001/cmpdirs.py` (sha256 comparison of two folders)
- `python3 -B experiments/evaluation/regenerate.py t1..t4 ...`
- `python3 -B experiments/evaluation/freeze.py --root /tmp/claude-1001/p16-copy`
- `cp -r`, `sha256sum -c`, `grep`, `ls` and read-only inspection `grep` and Python scripts over the docs.
- Read-only inspection only. Writes by shell were `cp -r experiments/results/phase-16 /tmp/claude-1001/p16-copy` and `rm -rf` of my own /tmp test folders, and two `python3 -B - <<'EOF'` heredocs that printed counts and wrote nothing.
- No AWS, Anthropic or Voyage call, no network, no sbt. Neither API key variable was read, printed or logged.

TEST RESULTS: no unit test suite for these scripts. Checks are under VALIDATION RESULTS.

VALIDATION RESULTS:
- **Determinism, `g6_factory.py`:** two runs into /tmp/claude-1001/p16-d1 and p16-d2 gave 18 of 18 files byte-identical, PNGs included. The default out-root run is identical to d1 (cmpdirs over the two groups: 26 of 26 files identical).
- **Determinism, `g7_reproducibility.py`:** two runs gave 8 of 8 files byte-identical. The default run is identical as above.
- **`regenerate.py`:**
  - `t1 --only g6,g7 --against tree`: 26 regenerated, 26 in baseline, 26 equal, 0 differing, 0 missing, RESULT ALL EQUAL, rc 0.
  - Rerunning the same label was refused (target not empty), rc 2.
  - `--against sha256sums` before any freeze gave a clear error, rc 2.
  - Against the frozen copy: ALL EQUAL, rc 0. After I altered one hash in the copy's SHA256SUMS, it reported DIFF and "NOT EQUAL", rc 1.
  - It wrote nothing under `experiments/results/phase-16/`.
  - I added a test-only option `--results-dir` so the sums mode could be tested on a copy.
  - Entry scripts found by name now: g1_entity_resolution.py, g2_graph.py, g4_answers.py, g6_factory.py, g7_reproducibility.py. Helpers (g6_lib, g7_compare, and the other runs' helpers) are not mistaken for entry scripts, because entry scripts must mention `--out-root` and have a `__main__` guard.
- **`freeze.py`, only on a copy at /tmp/claude-1001/p16-copy:**
  - It wrote SHA256SUMS over 28 files (sorted, `sha256sum` format).
  - `cd` into the copy and `sha256sum -c SHA256SUMS` passed.
  - A second freeze was refused, rc 2.
  - It was not run on the real folder. No SHA256SUMS exists there.
- **Output scan** of `6-factory` and `7-reproducibility`:
  - 12-digit numbers outside hashes: 0.
  - Email patterns: 0.
  - Key patterns, or the API key variable names: 0.
  - `/home/` or `/tmp/` paths: 0. Quoted text is masked to `<repo>`, `/home/<user>` and `<tmp>`.
  - Masks actually applied: 0 account IDs, 0 emails, 0 keys, because the archive already holds `<account-id>`.
  - The CSVs and summaries contain no out-root path.
- **Inputs:** both scripts call `inputcheck.verify` as their first action. `g6.list` names the 499 Markdown files of phases 00 to 15. `g7.list` names 86 files. `INPUTS.sha256` was rebuilt after adding both lists.

ASSUMPTIONS:
- Group 6 reads Markdown only. Guard blocks and BLOCKED-ON lines in `.log`, `.patch` and JSON are not read. The phase folders have 3 such `.log` files and 3 patches containing "BLOCKED by", most of them test text, which I did not read.
- Count 2 counts one event per report file, on a line that starts with `STATUS: BLOCKED-ON`. Mid-line mentions are not counted.
- Agent is taken from the first `OWNER:` line, else the file name, else "(no OWNER line)". One report, `phase-00/agent-report.md`, has none and is shown as unattributed.
- A "repair report" is an agent-report whose name has `repair`, `fix`, `review-fixes` or `rN`. Names like `w3r` and `fixed-size` are not read as repairs.
- Count 1's unit is (phase, agent), which is coarse.
- Severity parsing is by pattern: table rows with a severity word in one of the first three cells (case-insensitive), or numbered items that start with it. A closure table does not match, but a re-review's new rows are counted.
- Group 7 set-aside rules are by field name and by value shape (for example `...Utc`, ISO timestamps, strings starting `/` or `s3://`). The full list is in `replay-setaside-rules.csv`.
- Files 10 and 11 of the B runs are different analyses, so they are classed `analysis-note`, not outputs.

RISKS:
- Guard blocks, not worked around: 6 in total, five X1 and one W4.
  - Four X1 blocks came from `for ... $(...)` or `$f` shell loops, and one from a `sed` with a `$` character.
  - The W4 block was `sed -i` with a relative target. That edit was then made with the Edit tool, and `sed -i` never ran.
  - Each was redone as a Python script file, a literal command, or the Read or Edit tool.
- Other runs may rebuild `INPUTS.sha256`. If my entries are missing at verification, build again.
- Counts depend on regex rules over free-form Markdown. A report in an unusual layout can be missed, so the evidence CSVs are the check. Two review reports show 0 parsed rows (verdicts only).
- Group 6 covers phases 00 to 15 only. Phases 16 and 17 are added at the Phase 17 gate.
- The `06` byte-size differences are reported without a cause. The Phase 15 check covers only the five unit files.

MANUAL ACTION REQUIRED:
- The human fills the `HUMAN AT GATE` items listed in `6-factory/human-fill.csv` (78 rows) and classifies the candidates in `evidence-7.csv`.
- The orchestrator saves the Wave 1b log to `docs/agent-runs/phase-16/logs/phase-16-validation.log`, which the two "see validation log" entries point to.
- The full regeneration (g1 to g7) and the real freeze come in later steps. I did not run the freeze on the real folder.
- Shared-file changes: none needed. `regenerate.py` is mine and I added the test-only `--results-dir` option.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: W1-D (rebuild and check `INPUTS.sha256`, full pre-freeze regeneration), then the human ratings stop and the Y9 freeze.

## Run record
- No manifest and no AWS run. Local only.
- Commit SHA at start: `062bc7b` (HEAD per the git status shown, with untracked `experiments/evaluation/` and `experiments/results/phase-16/`). Not re-read during the run.
- Dataset snapshot: the committed phase folders and the Phase 15 evidence archive, as pinned in `INPUTS.sha256`.
- Region: n/a. Times: none recorded in outputs, by design.

## Raw result locations
`/home/majorandres/scholarchain/experiments/results/phase-16/6-factory/` and `/home/majorandres/scholarchain/experiments/results/phase-16/7-reproducibility/`.

## Observed measurements
See "Headline numbers".

## Failed runs
None for my scripts. The Phase 15 deploys `p15-w1-analytics-on` (FAIL at apply) and `p15-w2-runtime-on` (DEPLOYED-SMOKE-FAILED) are reported as found in `deploy-checks.csv`.
