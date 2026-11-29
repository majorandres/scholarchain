STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: phase-16 W1-B

All figures below come from the final run into the default out-root and are byte-identical to the two /tmp runs. No AWS, Anthropic or Voyage call, no sbt, no network, no key read. Every group 4 and 5 measure has a null with a status, or a value, in its group `summary.json`.

## Headline numbers

### Group 4, answer quality (`experiments/results/phase-16/4-answers/summary.json`)
Three labelled sets, never pooled. Intervals are cluster bootstrap over answers (seed 16004 plus offsets, 2000 resamples). Wilson is used when every claim, or none, has the status.

**(a) `local`, the recorded replay** (`modules/rag/target/p9-w4-r1-replay.log`, 52 questions, 243 claims).
- Recomputed equals the log's own summary at lines 1027 to 1030, exactly:
  - claims VERIFIED 219/243;
  - planner operation accuracy 49/52;
  - resolution and abstention accuracy 49/52;
  - replay refused 0.
- Claim support:
  - VERIFIED 0.9012, interval 0.850 to 0.945;
  - VERIFIED plus PARTIALLY_SUPPORTED 0.9177, interval 0.879 to 0.954.
- Per type, VERIFIED / n (`claims-by-type.csv`):

  | Type | VERIFIED | n |
  |---|---|---|
  | METRIC | 100 | 100 |
  | IDENTITY | 39 | 41 |
  | PATH_HOP | 30 | 31 |
  | TEAM_SIZE | 6 | 21 |
  | BRIDGE | 19 | 19 |
  | COMMUNITY | 16 | 17 |
  | DESCRIPTIVE | 2 | 7 |
  | PUBLICATION | 5 | 5 |
  | WINDOW | 2 | 2 |

- Validity and accuracy, VERIFIED share:
  - coauthor edge 22/22, a lower bound (see the mapping);
  - graph path 30/31 = 0.9677;
  - whole-path form 8/8;
  - supporting publication 5/5;
  - identifier accuracy 39/41 = 0.9512;
  - numerical accuracy 125/140 = 0.8929. The 15 misses are all TEAM_SIZE UNSUPPORTED with reason no-matching-evidence. This is a negative result and stays.
- Contradiction rate (CONFLICTING / all claims) 0/243, Wilson upper bound 0.016.
- Abstention quality, against benchmark-v1:
  - confusion matrix, expected-abstain by abstained: yes/yes 8, yes/no 0, no/yes 3, no/no 41;
  - false abstentions: b37, b38, b44;
  - abstention precision 0.7273 (8 of 11), recall 1.0 (8 of 8);
  - reason agreement 8/8.
- Planner failures: b21, b37, b38. Resolution and abstention failures: b37, b38, b44.

**(b) `local-live`** (`ask-audit` EvidenceBundle, 20 audit bundles, 102 claims). These are small samples, so the intervals are wide.
- Claim support:
  - VERIFIED 0.8529, interval 0.653 to 0.979;
  - VERIFIED plus PARTIALLY_SUPPORTED 0.8725.
- Validity and accuracy:
  - coauthor edge 9/9;
  - graph path 4/4;
  - supporting publication not measured, no claims of that kind;
  - identifier 12/13;
  - numerical 66/66.
- Contradiction rate 0/102.
- Abstentions observed: 9 (AMBIGUOUS_RESEARCHER 3, INSUFFICIENT_EVIDENCE 3, TOKEN_BUDGET_EXCEEDED 3).
- Abstention quality: not measured: no expected-abstention labels.

**(c) `aws`, the Phase 15 audit bundles** (271 bundles, 1,518 claims).
- Claim support:
  - VERIFIED 0.9401, interval 0.921 to 0.957;
  - VERIFIED plus PARTIALLY_SUPPORTED 0.9816, interval 0.971 to 0.989.
- Per type (`claims-by-type.csv`): METRIC 810/815, IDENTITY 155/155, BRIDGE 155/155, COMMUNITY 137/137, PATH_HOP 121/121, PUBLICATION 8/8, DESCRIPTIVE 41/124, TEAM_SIZE 0/3.
  - The DESCRIPTIVE shortfall: 63 are PARTIALLY_SUPPORTED, 20 UNSUPPORTED.
- Validity and accuracy:
  - coauthor edge 636/636, interval 0.994 to 1.0;
  - graph path 121/121;
  - whole-path form: not measured, no such claims;
  - supporting publication 8/8;
  - identifier 155/155;
  - numerical 965/973 = 0.9918. The 8 misses: 5 METRIC with reason metric-label-differs, 3 TEAM_SIZE (a fourth TEAM_SIZE miss sits in an excluded bundle).
- Contradiction rate 0/1,518, upper bound 0.003. No claim is CONFLICTING.
- Abstentions observed: 26 (INSUFFICIENT_EVIDENCE 20, NO_VALID_PLAN 6). Abstention quality: not measured: no expected-abstention labels.
- By source (`aws-by-source.csv`), VERIFIED rate, answers, claims:

  | Source | Rate | Answers | Claims |
  |---|---|---|---|
  | E fused | 0.8128 | 32 | 187 |
  | E graph | 0.9868 | 32 | 152 |
  | E vector | 0.0 | 32 | 40 |
  | D c1 | 0.9825 | 8 | 57 |
  | D c10 | 0.9869 | 24 | 153 |
  | D c50 | 0.9726 | 10 | 73 |
  | F-api attempt 1 | 1.0 | 60 | 387 |
  | F-api attempt 2 | 0.9874 | 62 | 398 |
  | W1 load | 0.9032 | 6 | 31 |
  | W1 smoke | 0.9091 | 1 | 11 |
  | smoke (window 2) | 1.0 | 3 | 21 |
  | block C demo | 1.0 | 1 | 8 |

  - E vector is 0.0 by design: vector-only returns no graph facts, so its claims are DESCRIPTIVE and cannot be VERIFIED. It abstained 13 of 32 times.
- Variability between E repeat 0 and repeat 1, per (mode, question_index): same outcome in 43 of 48 pairs = 0.8958, Wilson 0.778 to 0.955. The 5 differing pairs are in `aws-e-repeat-variability.csv`:
  - fused T q8 and q10;
  - vector G q1 and q3;
  - vector T q13.

**Ratings:** `ratings.usefulness` and `ratings.clarity` carry status "pending human ratings".

**Reconciliations:** every `recon.*` measure is true.
- Replay log summary: 4 figures.
- E audit status per mode and group, against `02-per-mode-group.json`.
- Group 5, below.

**Mapping from claim type to measure** (`claim-type-mapping.json`, with Verifier.scala and Enums.scala line cites):
- Identifier accuracy = IDENTITY.
- Numerical accuracy = METRIC, BRIDGE and TEAM_SIZE.
- Graph path = PATH_HOP.
- Supporting publication = PUBLICATION.
- Contradiction = CONFLICTING (Enums.scala:145 to 169, `verification[].status`).
- Coauthor edge, audit sets: a METRIC or PATH_HOP claim that cites at least one COAUTHOR_EDGE evidence item in its own bundle.
  - The verifier has no edge claim type.
  - Joint-publication counts and one-hop paths read edge items.
- Coauthor edge, replay: the log lists no cited evidence, so only PATH_HOP with reason hop-in-evidence or hop-not-in-bundle count. This is a lower bound.

### Group 5, performance and elasticity (`experiments/results/phase-16/5-performance/summary.json`)
All `aws`, one run per level, so no interval for latency, delay, throughput or cost. Throughput = completed requests / wall time. Completed means an HTTP status was received. Wall time is the first start to the last end. The 2xx and 200-only rates are separate measures.

**D, query load.** Latency is the client's `time_total_s`, linear interpolation, the same method as Phase 15. All values recompute to the Phase 15 `d-per-level.csv` and `02-per-level-stats.json` figures.

| Level | n | Wall (s) | Completed/s | p50 / p95 / p99, HTTP 200 only | n(200) | p50 / p95 / p99, all completed | Non-2xx |
|---|---|---|---|---|---|---|---|
| c1 | 8 | 125.90 | 0.0635 | 17.43 / 22.85 / 22.95 | 8 | same, all are 200 | 0 |
| c10 | 60 | 27.35 | 2.194 | 18.87 / 19.87 / 19.96 | 3 | 0.33 / 15.21 / 23.00 | 36 |
| c50 | 200 | 14.49 | 13.66 (198 completed) | not measured, no 200 | 0 | 1.76 / 7.52 / 11.71 | 190 |

- Errors: c50 has 188 429s (168 application, 20 API Gateway) and 2 HTTP 000, which is 0.95 non-2xx. c10 has 36 application 429s, 0.60.
  - The 224 total split 204 application and 20 gateway, equal to the gateway log counts in `03-gateway-attribution.json`.
  - Wilson intervals are in the file, with the caveat that requests were not independent.
- p99 limit: n below 100 means p99 sits between the two largest observations. The note says so on each measure.
- Throughput caveat: c10 and c50 throughput measures refusal rate, not served rate. Only 3 HTTP 200 answers came back at c10 and 0 at c50.
- API scaling delay: not observed, the API did not scale out. The 14 runner samples are all desired = running = 1. Maximum 1-minute CPU 22.15 percent at 19:57Z, against a policy target of 60. AlarmHigh stayed OK.
- c100: not measured, not run by decision.

**C, embedding backlog, run 2.**
- Scale-out, from the AlarmHigh breach at 19:39:13.481Z:
  - seed end to alarm: 264.5 s;
  - alarm to the "desired count 2" activity start: 0.197 s;
  - alarm to the ECS "started 2 tasks" event: 6.45 s;
  - alarm to the first sample showing desired 2: 7.5 s;
  - alarm to the first sample showing 2 running: 37.5 s. This is an upper bound with 30 s sampling. The task RUNNING time itself was not read directly.
- Scale-in, from AlarmLow at 20:07:52.302Z:
  - to the desired 1 activity: 0.209 s;
  - to the first task stopped: 10.7 s;
  - to the desired 0 activity: 360.2 s;
  - to the last task stopped: 363.5 s;
  - to the first poll showing desired 0 and running 0: 404.7 s. This is an upper bound at about a 150 s poll interval.
- Manual purge: first Visible=0 CloudWatch minute is 19:51:00Z.
- C measures the scaling policy, not drain time. The queue stayed at 30 with 2 tasks running until the purge, in all 7 qualifying samples.
- Run 2 is RUNNER-FAILED (exit 1).
- Run 1 is kept as a failed run: RUNNER-FAILED at 19:14:54Z to 19:14:58Z, the sampler-file fault W2-C1.
- Recomputed durations equal `c-scale-durations.csv`.

**F-api, attempt 2.**
- Gateway outage 34.033 s, from the first 5xx (14 500s and 1 503) to the first 200.
  - By completion time it is 34.434 s.
  - Two POSTs started at 03:34:10 were held 2.6 s and returned 202 before that 200.
- Stop to the first app readyz 200: 36.232 s.
- ECS replacement:
  - stop to created 4.758 s;
  - created to started 32.021 s;
  - stop to started 36.779 s;
  - stop to steady state 73.677 s.
- Runner view: first non-200 to first 200 is 35.11 s. Stop marker to first 200 is 36.92 s. Last good sample to first 200 is 40.39 s, an upper bound.
- Jobs in flight at the stop: 4. Three stored SUCCEEDED. One, 75e8b9da, stored RUNNING, reads as FAILED JOB_ABANDONED at read time and has no audit row.
- Replays: 51 200 SUCCEEDED, 1 202 FAILED, 8 202 QUEUED (new jobs).
- Requests: 52 got 202 and 8 got 500.
- Measurement limit: all 844 job polls returned 403, none with a state. The runner's job observation is not valid.
- Attempt 1 failed: RUNNER-FAILED, nothing was stopped. Reported as a failed run.
- Recomputed values equal the Phase 15 text (34.0, 36.2, 36.8) and the `f-outage-and-jobs.csv` F2 row.

**EMR (A6),** resource scaling, not automatic elasticity. Managed scaling was never exercised, and HYPOTHESIS H1 is cited at `summary.md:142`.

| Run | Core nodes | Pipeline (s) | Spark step (s) | Estimated EMR USD |
|---|---|---|---|---|
| A (10k works) | 2 | 2,453.0 | 1,200.1 | 0.492 |
| B 2-core | 2 | 3,467.0 | 1,966.2 | 0.696 |
| B 4-core | 4 | 2,069.0 | 842.1 | 0.700 |

- B2/B4 pipeline ratio 1.676. B2/B4 Spark ratio 2.335. A to B2 pipeline ratio 1.413, with the Phase 15 caveat that the comparison is not clean.
- All 39 recomputed times equal the Phase 15 tables.

**Cost,** all "estimated" (`cost-per-run.csv`):
- manifest estimate and run-record ceiling for A, B2, B4, C run 2, D, E and F attempt 2;
- runner-estimated EMR for A, B2 and B4;
- model spend D $0.1159 (42 jobs) and E $0.2026 (96 requests), Voyage excluded;
- quoted cost-log lines where one specific line exists.
- Billed totals: "added by the human at the gate (H-5)", value null.

**Variability:** not measured, one run per level or size. There is no interval anywhere in group 5.

### Not measured, with reasons
- Abstention quality for local-live and aws: no expected-abstention labels (H-3).
- Whole-path validity, aws and local-live: no such claims.
- Supporting-publication validity for local-live: no PUBLICATION claims.
- D HTTP 200 latency at c50: no 200 responses.
- D API scaling delay: the API did not scale out.
- D c100: not run, by decision.
- Run-to-run variability, all of group 5.
- Billed cost: added by the human at the gate.
- Human ratings: pending.

## Findings that differ from the work order or the notes
1. **bundleId is not a unique key.**
   - The 273 audit bundles share only 85 distinct `bundleId` values, because repeats of one question share one.
   - Deduping by bundleId alone would drop 188 real queries.
   - I deduped by `(bundle_id, query_id)`. `query_id` is unique at 273. The window-1 scan's 9 audit rows are all already in the window-2 scan.
   - The set is 271 bundles after excluding the two 2026-11-25T22 bundles. By date: 7, 139 and 125.
2. **Source rules are in `aws-source-rules.json`.** Every bundle is attributed (0 unattributed).
   - E: queryId in `04-spend-E-per-request.tsv`. For 2 rows whose spend-table queryId is not in the scan, the link is the nearest start time in the E window (0.3 s and 1.4 s).
   - D: `createdAt` equals `auditCreatedAt` in `04-jobs-per-request.tsv`.
   - F-api: queryId in `11-job-rows.json`. 3 late bundles are linked through `11-bundles-window.json`.
   - W1: audit-per-query plus the idempotency-key prefix.
   - Smokes: job-A and job-B queryIds, plus a time rule for the 19:12Z smoke.
   - Block C: `14-result.json` queryId.
3. **Rating sheet: 12 items, all questions recovered.** The 3 below are marked "reconstructed" in the key.
   - Nine questions match committed files.
   - The smoke A, smoke B and block C questions are not in any committed file. I recovered them by reconstructing the text and matching its full SHA-256 to the audit `questionSha256`: "Who has Radu Timofte collaborated with in 2024?". The text is hash-proven, but this is not from a committed file.
   - Two of the 9 window-1 sessions are Phase 14 run 8 answers created on 2026-11-25 (R02 and R12). I kept them as instructed, and flagged them in `rating-key.csv`. `masked-rows.json` holds the same 9 answers.
   - Three answers have identical text, the 85-character "No claim of the answer could be verified…". They are distinct sessions and all three are kept.
   - Four answer texts carry a trailing "Note: N claim(s) were removed…" and one carries "[partially supported…]". These are verifier disclosures inside the text, left verbatim. I put a header line saying answers are shown as returned.
   - The 12-digit and email scan of the texts found none.
   - H-8 is recorded in the `rating_sheet.items` measure.

## Rating-sheet instructions for the human
1. Copy the sheet. The shell `cp` source is `experiments/results/phase-16/4-answers/rating-sheet.csv`; the destination is `docs/agent-runs/phase-16/human-ratings.csv`.
2. Open the copy. Keep the `#` header lines and the header row `item_id,question,answer,usefulness,clarity,note`.
3. Fill `usefulness` and `clarity` for all 12 rows (R01 to R12) with an integer 1 to 5. The note is optional. The rubric is in the sheet header, with anchors for 1, 3 and 5. Rate the text only, and do not open `rating-key.csv` until done.
4. Save as CSV. Every `item_id` must appear exactly once.
5. Tell the orchestrator. A later run then does three things:
   - adds the line `file docs/agent-runs/phase-16/human-ratings.csv` to `experiments/evaluation/inputs/g4.list`;
   - runs `python3 -B experiments/evaluation/inputs.py build`;
   - reruns `python3 -B experiments/evaluation/g4_answers.py`, which writes `ratings-joined.csv` and the rating statistics.
6. An invalid file (duplicate or missing id, or a score outside 1 to 5) makes the script exit 2 with the list of errors.

## Report contract

STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: phase-16 W1-B

FILES CREATED:
- /home/majorandres/scholarchain/experiments/evaluation/g4_answers.py
- /home/majorandres/scholarchain/experiments/evaluation/g4_util.py (also imported by g5_performance.py)
- /home/majorandres/scholarchain/experiments/evaluation/g5_performance.py
- /home/majorandres/scholarchain/experiments/evaluation/inputs/g4.list
- /home/majorandres/scholarchain/experiments/evaluation/inputs/g5.list

FILES MODIFIED: none (the shared `inputs.py`, `inputcheck.py`, `pinned.sha256`, `g0-common.list` and other runs' files are untouched).

OUTPUTS (written by the scripts, under /home/majorandres/scholarchain/experiments/results/phase-16/):
- `4-answers/`:
  - aws-answers.csv
  - aws-by-source.csv
  - aws-e-repeat-variability.csv
  - aws-set-definition.json
  - aws-source-rules.json
  - claims-aws.csv
  - claims-by-type.csv
  - claims-local-live.csv
  - claims-replay.csv
  - claim-type-mapping.json
  - rating-key.csv
  - rating-sheet.csv
  - replay-questions.csv
  - summary.json
- `5-performance/`:
  - cost-per-run.csv
  - d-per-level.csv
  - emr-runs.csv
  - emr-steps.csv
  - f-jobs-at-stop.csv
  - f-recovery.csv
  - plot-c-markers.csv
  - plot-c-timeline.csv
  - plot-c-timeline.png
  - plot-latency-vs-concurrency.csv
  - plot-latency-vs-concurrency.png
  - summary.json
- `INPUTS.sha256`: rebuilt by `inputs.py build`, 1,812 entries (the union of all lists at the time).
- Temporary, outside the repo, under /tmp/claude-1001/: d1, d2, g4a, g4t, g4b, g5a, p16-test.

COMMANDS RUN:
- Read-only `cat`, `head`, `sed`, `grep`, `ls` and `git show`/`git status`.
- Python scripts from the session scratchpad, for exploration and display only.
- `python3 -B experiments/evaluation/inputs.py build` (several times) and `inputs.py check`.
- `python3 -B experiments/evaluation/g4_answers.py` and `g5_performance.py`: runs into /tmp dirs, then the default out-root.
- `g4_answers.py` with `SC_INPUTS_SHA256`, `--ratings` and temporary test files.
- `sha256sum`, `diff`, and `grep -P` for the output scan.
- Guard blocks, each followed by the documented form, none worked around:
  1. K1, a relative glob `run-*` in a `cd` command: used literal run folders.
  2. K2, `set(` in heredoc Python, 2 times (the known false block): used script files in the scratchpad, or the Edit tool.
  3. X1, `awk` with `$` fields after a pipe: used a script file.
  4. K1, a `.*` regex segment in `grep`: used a Python script.
  5. W4, a relative write target after `cd`: used absolute paths.
  - The Grep tool does not exist in this session, so I used Bash `grep`.

TEST RESULTS: there is no unit suite for these scripts. The reconciliation checks are the tests (see VALIDATION RESULTS). The ratings join was tested on a temporary valid file and on an invalid file.

VALIDATION RESULTS:
- **Inputs:** each script's first action is `inputcheck.verify` on its list. `inputs.py check` after the final default run reports "1812 entries, 0 differences". Each script also refuses a read of any file that is not in its list. `human-ratings.csv` is not in `g4.list` and does not exist.
- **Determinism proof:** each script was run twice into /tmp/claude-1001/d1 and d2. The sha256 of all 26 output files (14 for group 4 and 12 for group 5, including both PNGs) are identical, and the default-out-root outputs equal them too. The outputs hold no timestamp, no absolute path and no out-root.
- **Output scan** (12-digit numbers outside hex, email patterns, `/tmp/`, `/home/`, `/mnt/`, ANTHROPIC, VOYAGE_API, AKIA, `sk-` keys): no matches in all outputs.
- **Reconciliation:** all `recon.*` measures are true.
  - Replay log summary, exact.
  - E audit status per mode and group, against `02-per-mode-group.json`.
  - D per-level latency, span and attempted/s, against `d-per-level.csv` and `02-per-level-stats.json`.
  - D 429 split, 204 application and 20 gateway, against the gateway counts.
  - C durations, against `c-scale-durations.csv`.
  - F outage, against the text of `summary.md:302` and `f-outage-and-jobs.csv`.
  - EMR pipeline and 12 step seconds for each of 3 runs, against `emr-run-summary.csv` and `emr-steps.csv`.
- **Ratings join test, valid file:** `SC_INPUTS_SHA256` plus a temporary file gave exit 0, a `ratings-joined.csv` with each item joined to its verifier verdict (including the two Phase 14 items), and mean, median, min, max and standard deviation per dimension. The test ratings were invented, not human data. The temporary list was not needed: the test path uses `--ratings` and an override INPUTS entry, because `inputcheck` forbids list entries outside the repo.
- **Ratings join test, invalid file:** duplicate and out-of-range values exit 2 with the errors listed.

ASSUMPTIONS:
- The edge, path, publication, identifier and numerical mappings are as stated above.
- E's per-mode repeat comparison uses the audit `answerStatus`. An abstention counts as ABSTAIN:reason.
- Latency uses `time_total_s` with linear interpolation, as Phase 15 did.
- "Completed" for throughput means an HTTP status was received.
- The smoke and block C question text is reconstructed and hash-proven.
- The two Phase 14 answers stay in the rating sheet.

RISKS:
- The rating sheet may let a reader infer verdicts from in-text notes in 4 answers (see above).
- `g4_answers.py` has a test-only `--ratings` option that only works with `SC_INPUTS_SHA256` set. A mistake there could mask a wrong file, but only in test use.
- The A6 EMR scope and the aws sets rest on Phase 15 collection reports that the scripts cannot re-derive (CloudWatch CPU, the ECS describe-tasks export). Those are cited, not recomputed.
- Rebuilding `INPUTS.sha256` replaces the file. Other runs' lists were included at my last build, so W1-D must rebuild once more before the freeze.
- `/tmp`-dependent inputs: group 4 reads `modules/rag/target/**` files that sbt could clean; a clean would fail loudly (exit 2).

MANUAL ACTION REQUIRED:
- The human rates the sheet (steps above).
- The human adds billed totals at the gate (H-5).
- Orchestrator note for the shared files: `inputs.py` was not changed. No shared-file edit is needed.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: W1-D (rebuild and check `INPUTS.sha256`, full pre-freeze regeneration), then the human ratings stop, the join run, the freeze (`SHA256SUMS`), and the post-freeze regeneration.

## Run record
- Manifest: none. This is an offline evaluation of frozen inputs. It is not an AWS run, so there is no EMR submission and no manifest.
- Commit SHA of the inputs: HEAD at the time of the run, 062bc7b. I did not run `git rev-parse` (not in the Bash commands I ran); the working tree has only the untracked `experiments/evaluation/` and `experiments/results/phase-16/`.
- Dataset snapshot: `dblp.xml.2026-11-01`, as recorded in the audit bundles.
- Region: us-east-1, per the source runs.
- Times: all source run windows are in the measures. The script run times are not recorded in outputs, by design.
- Seeds: rating-sheet shuffle 20261129; bootstrap base seed 16004, with set offsets 0, 10 and 20.
- Run IDs of the sources:
  - D run-20261127T195349Z-60cd923344d3
  - C run 2 run-20261127T193336Z-60cd923344d3 (run 1 run-20261127T191454Z-69d41a627267, failed)
  - F-api attempt 2 run-20261128T033117Z-60cd923344d3 (attempt 1 run-20261128T032630Z-60cd923344d3, failed)
  - E run-20261127T192158Z-69d41a627267
  - EMR A run-20261126T175609Z-fbe11ac9839e
  - B2 run-20261127T151033Z-69d41a627267
  - B4 run-20261127T162519Z-69d41a627267

## Raw result locations
- `experiments/results/phase-16/4-answers/` and `5-performance/` (listed above). These are derived and script-regenerable. The raw inputs stay in `docs/agent-runs/phase-15/evidence/**` and `modules/rag/target/**`, which I did not touch.

## Observed measurements
See "Headline numbers".

## Failed runs
- No script run failed. The source failed runs are kept and reported:
  - C run 1, RUNNER-FAILED, a runner fault;
  - C run 2, RUNNER-FAILED, but the scale-in was observed afterwards;
  - F-api attempt 1, RUNNER-FAILED, nothing was stopped.
- The tool blocks listed under COMMANDS RUN cost only rework.

---
Orchestrator note (2026-11-29): rating items R02 and R12 were created on 2026-11-25 at about 22Z, during Phase 14's
22:51Z full smoke on run 8 (`docs/agent-runs/phase-14/human-gate.md:15`). They are AWS answers, but not from the
Phase 15 queries that Y7 names. They stay on the sheet. W1-D changes the ratings summary to report the 10 Phase 15
items as the primary figure and the 2 Phase 14 items separately, never pooled. The sheet itself does not change.
