COLLECTION COMPLETE. All 8 items were collected read-only. Every figure below was recomputed from the raw files, the audit scan and the session table. I did not accept the human's first read as given. Where it was off, I say so under item 2.

STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: Phase 15 window 2, read-only collection for E 2-repeat (exp-e-retrieval-modes-2rep)
FILES CREATED (all under /tmp/claude-1001/phase-15-w2-results/exp-e-retrieval-modes-2rep-extra/, nothing in the repository):
- 01-inventory.json
- 02-per-mode-group.json
- 02-per-question.tsv
- 03-the-202-job.json
- 04-spend-E.json
- 04-spend-E-per-request.tsv
- 05-audit-scan-masked.json
- 05-spend-window2-so-far.json
- 06-G-entities.json
- 06b-T-entities.json
- 07-rejected-vectors-summary.json
- 07-rejected-vectors.raw.jsonl (keys and reasons only)
- 08-SHA256SUMS
Scripts are in the scratchpad: /tmp/claude-1001/-home-majorandres-scholarchain/5c180c2c-76a3-4704-9e91-a2e1e8e80fd9/scratchpad/analyze.py, inv.py and explore.py.
FILES MODIFIED: none. The run folder was only read.
COMMANDS RUN:
- Read-only AWS with scholarchain-ro:
  - `aws dynamodb list-tables`
  - `aws dynamodb describe-table` on the QuerySession table
  - `aws dynamodb scan` on the EvidenceBundle table (begins_with sc-query:v1: and created_at >= 2026-11-27T17:00:00Z)
  - `aws dynamodb scan` on the QuerySession table
  - `aws s3 ls` of the buckets, then of the reports bucket
  - `aws s3 cp` of the rejected-vectors file into the extra folder
- `python3 -I` analysis scripts.
- `sha256sum`-style hashing, done inside the scripts.
- One command was blocked by the guard (W4, a relative write target after `cd`). I rewrote it with absolute paths and did not work around the guard.
- No ECS, SQS, API, write call, sbt or commit.
TEST RESULTS: not applicable (collection only).

VALIDATION RESULTS

Linkage check
- Each of the 96 client requests is linked to its job and audit row by Idempotency-Key (load-<UTC>-<pid>-w<worker>-<seq>) to queryId. The key prefixes are 192159 = fused, 192625 = graph and 192937 = vector.
- All 96 matched. Each audit row's questionSha256 equals the sha256 of the question text at the same question_index, and the mode matches. There were 0 link problems.
- Repeat = seq // 8 within a worker. The consistency check passed.
- Latency field: time_total_s from the request TSVs (curl total, client side). Percentiles are linear interpolation.

Item 2, per mode and group (n = 16 each cell)

| Mode / group | HTTP | Answer status (client) | Abstention | Latency p50 / p95 / max (s) |
|---|---|---|---|---|
| graph/G | 16 x 200 | 16 VERIFIED | none | 16.11 / 22.02 / 22.81 |
| graph/T | 16 x 200 | 16 VERIFIED | none | 7.97 / 9.47 / 9.78 |
| fused/G | 15 x 200, 1 x 202 | 15 VERIFIED, 1 RUNNING | none | 20.88 / 27.07 / 27.11 (200-only: 20.76 / 26.33 / 27.05) |
| fused/T | 16 x 200 | 14 PARTIALLY_SUPPORTED, 2 VERIFIED | none | 14.65 / 16.80 / 18.16 |
| vector/G | 16 x 200 | 12 SUCCEEDED with 0 claims, 4 PARTIALLY_SUPPORTED | 12 INSUFFICIENT_EVIDENCE | 8.61 / 12.49 / 14.18 |
| vector/T | 16 x 200 | 15 PARTIALLY_SUPPORTED, 1 SUCCEEDED with 0 claims | 1 INSUFFICIENT_EVIDENCE | 13.13 / 15.17 / 16.04 |

- Per mode: graph 32/32 HTTP 200 VERIFIED. Fused 31 x 200 plus 1 x 202. Vector 32 x 200.
- Fused 200 totals: 17 VERIFIED (15 G + 2 T) and 14 PARTIALLY_SUPPORTED (all T). This confirms the human's first read.
- Vector totals: 19 PARTIALLY_SUPPORTED, 13 abstained with INSUFFICIENT_EVIDENCE (12 G + 1 T).
- The client labels an abstention SUCCEEDED with 0 claims. The audit row has answerStatus null and an abstention reason. Under the manifest's rule these count as failed quality.
- Provider limits: requestsWithProviderSignal = 0 in all 3 modes, with no 400, 429 or 503 and no stop-record. The per-mode run-meta files record stopped = false.
- Claims per 200 response, mean: graph G 8.38, graph T 1.12, fused G 8.6, fused T 2.75, vector G 0.44, vector T 2.06.
- Per-question results (question_index x repeat, with HTTP, status, claims, time, abstention) are in 02-per-question.tsv and 02-per-mode-group.json.

Item 3, the 202 request
- It is mode fused, question_index 7 (G: "What collaboration communities are around Radu Timofte in 2024?"), repeat 0 (worker 1, seq 3).
- Client start was 2026-11-27T19:22:50.499Z. The client saw HTTP 202 RUNNING after 27.11 s.
- Job ID: sc-job:v1:e1c5d9856cb7462dfdbc9fdc01f27f33c846589bb56ce65178bc12a2ef34097c. Query ID: sc-query:v1:c72e5a9db30ebe521a0e3b6f7ccdde756245fc589b7c61192396da973e849553.
- Final state in the QuerySession table: SUCCEEDED. Created 19:22:50.026Z, updated 19:23:16.335Z (26.3 s of job time). Stage audit, error null, answerStatus VERIFIED.
- The job finished about 1.3 s before the client received the 202. The 202 came back after the sync wait, not at the 90 s request timeout.
- It still counts as not completed in E: the client recorded 202 RUNNING and 0 claims.
- Its audit row exists, so its tokens are in the spend totals: 15,189 input and 4,106 output tokens, with 20.4 s in the synthesis call.
- Idempotency records store status 202 for every request at accept time. They are not the final HTTP status, so I used the TSV for that.
- Both QuerySession and the audit table are keyed this way. QuerySession describe-table shows ItemCount 21, which is stale. The scan returned 312 items.
- All 104 QuerySession jobs are SUCCEEDED: 96 from E, 6 from window 1 and 2 from smoke tests.

Item 4, spend of E
- Price basis, from the E manifest's costBasis: $0.10 per M input tokens and $0.50 per M output tokens, model claude-haiku-5-5. The model ID is the same in all 96 rows.
- Token sums are tokens.input and tokens.output from the audit rows, and they equal the sums over the per-call records in all 96 rows.
- The Voyage query embedding (about $0.00002 per call, 64 calls, 676 tokens in all) is not priced into these figures.

| Mode | n | Input tokens | Output tokens | Cost | Mean per query | Mean in / out per query |
|---|---|---|---|---|---|---|
| graph | 32 | 322,752 | 50,888 | $0.057719 | $0.001804 | 10,086 / 1,590 |
| vector | 32 | 414,768 | 35,860 | $0.059407 | $0.001856 | 12,962 / 1,121 |
| fused | 32 | 475,276 | 75,982 | $0.085519 | $0.002672 | 14,852 / 2,374 |
| Total | 96 | 1,212,796 | 162,730 | $0.202645 | $0.002111 | |

Per mode and group (cost; mean per query):
- graph/G: $0.039650; $0.002478.
- graph/T: $0.018069; $0.001129.
- vector/G: $0.026734; $0.001671.
- vector/T: $0.032673; $0.002042.
- fused/G: $0.050870; $0.003179.
- fused/T: $0.034649; $0.002166.

Comparison with the manifest's LLM estimate of $0.2453: actual $0.2026, which is 0.826 of the estimate (about 17% under).
- Per mode against the manifest:

| Mode | Actual | Manifest |
|---|---|---|
| vector | $0.0594 | $0.0437 |
| fused | $0.0855 | $0.1216 |
| graph | $0.0577 | $0.080 (assumed) |

- The measured vector cost is above its estimate. Its input tokens are higher than window 1's 10.3k.
- The measured graph mean is $0.0018 per query against the assumed $0.0025.
- Means for refining D, which uses mixed questions: graph $0.0018, vector $0.0019, fused $0.0027 per query. The G questions cost more than T in every mode, so D's mean depends on its question mix.

Item 5, audit rows for window 2 so far (scan at about 19:36Z)
- I scanned from 17:00Z, wider than the requested 17:26Z, so nothing is cut.
- The table returned 97 audit rows. ScannedCount was 454 and the scan was paginated.
- First row 19:12:20Z, last row 19:32:18Z. There are no rows between 17:00Z and 19:12Z. I did not investigate whether that is TTL expiry or simply no queries.
- 96 rows are E's. 1 row is a smoke test (idempotency key smoke-20261127T191221Z-...): 17,556 input and 4,311 output tokens, $0.003911.
- Total: 1,230,352 input and 167,041 output tokens, $0.206556 at the same price basis.
- C makes no model call and has no rows. The attribution of the 96 E rows is by Idempotency-Key. The smoke row is attributed by its smoke- key.
- The table holds no audit rows from the earlier window-2 smoke tests, if there were any.

Item 6, G-question entities (audit nameResolution; no hidden-reasoning field was read or stored)
- Radu Timofte: resolved in every request (dblp:homepages/24/8616, resolved true, unresolvedNameMatches 0). This covers the G questions 0, 1, 4 and 7.
- Masaki Adachi: resolved in every request (dblp:homepages/317/2023, resolved true, 0 unresolved name matches) for questions 2 and 3, so Adachi resolves to one researcher in B's runtime.
- Questions 5 and 6 name no person, so their resolved list is empty, as expected.
- Adachi answers by mode, from 06-G-entities.json:

| Question | Mode | Result |
|---|---|---|
| 2 (direct coauthors) | graph | 2 VERIFIED (7 and 13 claims) |
| 2 | fused | 2 VERIFIED (7 and 12 claims) |
| 2 | vector | 2 INSUFFICIENT_EVIDENCE (0 claims) |
| 3 (strongest coauthors) | graph | 2 VERIFIED (8 and 8 claims) |
| 3 | fused | 2 VERIFIED (8 and 9 claims) |
| 3 | vector | 1 PARTIALLY_SUPPORTED (1 claim: "no graph or metric evidence about the coauthors") and 1 INSUFFICIENT_EVIDENCE |

- A graph answer to question 2 states "15 distinct coauthors" and lists Michael A. Osborne, Natalia Ares, Colin N. Jones and Xingchen Wan as direct coauthors.
- Vector-mode G results: 12 of 16 abstained (INSUFFICIENT_EVIDENCE). The 4 PARTIALLY_SUPPORTED are in Timofte questions 1 and 7 and Adachi question 3.
- T questions: all 48 requests across the 3 modes resolved their named researcher (nameResolution resolved = true), in 06b-T-entities.json.

Item 7, the B paper-abstract embed's rejected-vectors report
- It sits in the reports bucket at reports/run=sc-run-v1-2966a78f.../rejected-vectors.jsonl. It was written at 13:07:42 local, which is 19:07:42Z, and is 39,423 bytes. It is the only reject file in that bucket.
- It has 391 lines, 391 unique keys, and the fields are key and reason only.
- Reasons: "key reused with different text" = 391. There is no other reason, and all 391 keys are document type paper-abstract. This matches the expected 391.

Item 8: 08-SHA256SUMS covers the 12 other files in the extra folder. Item 1 inventory: the run folder has 15 files, with sizes and sha256 in 01-inventory.json.

Run record (item 1)
- Experiment ID: exp-e-retrieval-modes-2rep. Manifest: experiments/manifests/exp-e-retrieval-modes-2rep.json, sha256 ede5b4749133aae312fadd392698ce44d61e97a9d47e6df4f1c3ef677c3144e7.
- Commit: 69d41a6272678060617ff7b56dc90823460e9497. approvedCommit: ec167a281bf3b3eec98414194f3abdb27fba0554. The run was therefore made at a commit later than the approvedCommit that the manifest pins. This is consistent with the log (commits 69d41a6 and 60cd923 follow ec167a2), and I did not judge it further.
- Region: us-east-1. Run window: 2026-11-27T19:21:58Z to 19:32:31Z. State COMPLETED, runnerExitCode 0, RESULT: PASS. No stop-record.
- The modes ran in sequence:

| Mode | Start (Z) | End (Z) | Requests |
|---|---|---|---|
| fused | 19:21:59 | 19:26:24 | 32 |
| graph | 19:26:25 | 19:29:36 | 32 |
| vector | 19:29:37 | 19:32:31 | 32 |

- Limits: concurrency 2, request timeout 90 s, durationCapSeconds 3600, ecsMaxTasks 2. Cost: estimate $0.68, hard ceiling $2.00. s3Location is empty.

ASSUMPTIONS
- The repeat is derived as seq // 8, because the TSV has no repeat column.
- Mode-to-run mapping uses idempotency-key prefixes in time order (fused, graph, vector), confirmed by the question-hash and mode match on all 96 rows.
- The cost uses the E manifest price basis (haiku $0.10 and $0.50 per M tokens), not billed dollars.
- In the audit rows, an absent retrievalMode field means fused. Confirmed by the idempotency-key mapping.

RISKS
- The audit tokens are not billed dollars. Cost Explorer and the provider usage page are the cross-checks.
- The scan reads one point in time. A request that failed before its audit write would have no row. Here all 96 requests have a row.
- The 202 request is counted as not completed. If its late finish were counted, fused would be 32 completed and 15 VERIFIED + 2 more.
- The audit rows hold no question text. Question mapping relies on the sha256 match.

MANUAL ACTION REQUIRED: none for this collection. The human or orchestrator decides the D cost checkpoint from item 4.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: the orchestrator's cost checkpoint before D. The write-up goes to documentation-engineer from these frozen files.

Raw result locations
- Run folder, unchanged: /tmp/claude-1001/phase-15-w2-results/exp-e-retrieval-modes-2rep/run-20261127T192158Z-69d41a627267
- Collection folder: /tmp/claude-1001/phase-15-w2-results/exp-e-retrieval-modes-2rep-extra/
- I did not copy the QuerySession scan (it holds answer text and an account-bearing S3 URI). It is in the scratchpad: /tmp/claude-1001/-home-majorandres-scholarchain/5c180c2c-76a3-4704-9e91-a2e1e8e80fd9/scratchpad/qs-raw.json.
- The audit scan is saved masked as 05-audit-scan-masked.json. Every 12-digit account number is replaced by <account-id> in the saved files. Bucket names are not printed in this report.

Observed measurements: see items 2 to 7 above.

Failed runs: none. One request is a recorded HTTP 202 RUNNING (item 3). It is the only non-200 request across the 96.

---
Orchestrator notes (not part of the agent's report):
- The approvedCommit remark: run-experiment.sh:128-130 requires approvedCommit to be HEAD or an ancestor; E ran at
  69d41a6 (the pin commit, ec167a2's child), as designed.
- The unmasked QuerySession scan (qs-raw.json) is added to the end-of-window scratchpad cleanup list.
- "No rows between 17:00Z and 19:12Z" matches the timeline: the only model calls before E were the 19:12Z smoke;
  the deploy and load smokes were health-only (no model call).
