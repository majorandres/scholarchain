RUNTIME COLLECTION COMPLETE

STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: Phase 15 window 1 end, read-only collection of runtime results (audit records, vector counts, RunLedger rows for A's run)
FILES CREATED: all under /tmp/claude-1001/phase-15-results/w1-runtime-extra/ (listing below). Scratch scripts in the session scratchpad (peek.py, vec.py, an.py, fin.py). The repository was not changed.
FILES MODIFIED: none. I masked the account number in my own three raw scan files right after creating them (see RISKS).
COMMANDS RUN: read-only `aws dynamodb list-tables`, `aws dynamodb scan` (EvidenceBundle, QuerySession, RunLedger), `aws s3vectors list-vector-buckets`, `list-indexes` and `list-vectors` with AWS_PROFILE=scholarchain-ro. No sbt. python3 -I analysis scripts. sha256sum was computed inside a script.
TEST RESULTS: not applicable (collection only)
VALIDATION RESULTS: each scan returned 0 exit and Count equal to ScannedCount with no LastEvaluatedKey, so the scans are complete. The vector counts were identical at page-size 500 and 100. The stored files hold no `<12-digit>` account number. The only 12-digit digit runs left are inside hex hashes.
ASSUMPTIONS:
- Window start is 2026-11-26T18:53:03Z, the startedUtc of deploy-record.json for p15-w1-runtime-on. The API was only up at the end of that deploy (19:07:53Z). The window end is this scan, about 19:50Z. The deploy record result is DEPLOYED-SMOKE-FAILED, but the human's smoke later passed 6/6.
- Audit records are EvidenceBundle rows whose query_id starts with sc-query:v1: (same definition as the exp-d manifest).
RISKS:
- The audit rows hold tokens only. They have no price or cost field and no retrievalMode field, so the model spend in dollars cannot be read from them (modelSpendUsd is null in summary.json). Token sums are below. The caller must apply prices as an assumption.
- Three window rows have answerStatus None and retrieveMs 0. They are the vector-only retrieval-check queries, but this is my inference; the audit has no mode field.
- I masked the account number in raw-evidencebundle-scan.json and raw-querysession-scan.json (a string replace, as the work order asked). The unmasked raw scan stays only in the live tables.
- Three empty stderr files remain in the folder (eb.err, qs.err, rl.err). I could not delete them (guard blocked a relative path). They are empty and not in SHA256SUMS.
- The guard blocked three of my command forms (X1 variable as command word, and W4 relative write targets after `cd`). I rewrote them with absolute paths and scripts and did not work around anything else. One AWS call with a wrong bucket name failed harmlessly (NotFoundException); I had guessed the name from a truncated line of output, and I used the CLI to get the real name afterward.
MANUAL ACTION REQUIRED: none from me. Neptune and the runtime still bill until the toggles-off deploy.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: the human's toggles-off deploy, then documentation-engineer for the write-up from these frozen files.

Run record
- Manifest: none (ad-hoc read-only collection). Region: us-east-1. Profile: scholarchain-ro. Collected about 19:44 to 19:52Z on 2026-11-26.
- Window: 2026-11-26T18:53:03Z (deploy start) to scan time.
- A's graph run: sc-run-v1-29e274d2eb2fff0819f3f893ec64890abbe818a19e7a1aebe18c0ec63f63837e (metadata form sc-run:v1:...).

Raw result locations (/tmp/claude-1001/phase-15-results/w1-runtime-extra/), sha256 (SHA256SUMS, last):
- audit-per-query.json cc8b00c3b07cd844160fb408b04f677883c7740ac9cc8f71ab1b37a602b091cd
- masked-rows.json 47e1514f0686d809f9e04bfa635b07a8d4bab0b68da83e632e774faec53ba744
- raw-evidencebundle-scan.json d3b46ceb33dba72fe49b801510daffc9aa2e41123967d8648e1119a10676fc50
- raw-querysession-scan.json 9e36c5dfe73a17b008afc1ab9bed98c75e677c47ee16554ea3e52f2626cd04c1
- raw-runledger-scan.json d7344c2feff67fddc0827ad795492d1bc6d35daebc445985773fb4929c02bf69
- runledger-run-A.json 1ae62952cf524674fe0f74fc8af1b700997755a575cf8bf782c8883afb761d67
- summary.json 3769e910a6ade7c0917f1e32f67b1acd954c30737e29312c1d4cae759353a42a
- vector-counts.json 415abeb97ee9bd581ffa302f21b58f26002076ad94d3d4ed3aa2da2d60d604ee

Observed measurements
1. Audit records (EvidenceBundle table, 47 rows in all; QuerySession table, 27 rows)
- EvidenceBundle row types: 9 audit rows (sc-query:v1, rag-audit@1) and 38 evidence-item rows (sc-evidence:v1, sort key item#v1). 20 of the 38 evidence items fall in the window.
- Exclusion rule: audit rows created before the window start are excluded. Two are Phase 14 rows from 2026-11-25 (22:35:43Z and 22:51:22Z). Their tokens are 15,079 input and 2,258 output, and 15,079 input and 2,027 output. They are kept in audit-per-query.json with inWindow=false.
- QuerySession table: 9 idempotency rows (sc-idem:v1), 9 query records (sc-query:v1, with answerStatus and auditSha256) and 9 job records (sc-job:v1). These are not audit rows. The 9 idempotency keys are named load-20261126T194126-..., so they come from the retrieval-check load client at 19:41Z. The 9 session rows cover 3 vector-only, 3 fused and 3 of unknown mode.
- Window 1 audit rows: 7. All use model claude-haiku-5-5 (provider anthropic). Each has 1 planner call and 1 synthesis call. All 14 calls had outcome ok.
- Tokens for the window: input 84,995, output 21,366 (total 106,361), plus 77 semantic query-embedding tokens (11 per query). The per-query token budget is 50,000.
- Model spend in dollars: not in the records (see RISKS). Tokens only.

| createdAt (UTC) | in | out | answerStatus | retrieve ms | plan | evidence items |
|---|---|---|---|---|---|---|
| 19:40:29 | 13,507 | 5,021 | VERIFIED | 814 | DIRECT_COAUTHORS | 15 |
| 19:41:27 | 10,317 | 628 | none | 0 | DIRECT_COAUTHORS | 5 |
| 19:41:34 | 10,317 | 680 | none | 0 | DIRECT_COAUTHORS | 5 |
| 19:41:42 | 10,317 | 705 | none | 0 | DIRECT_COAUTHORS | 5 |
| 19:41:51 | 13,507 | 5,664 | PARTIALLY_SUPPORTED | 404 | DIRECT_COAUTHORS | 15 |
| 19:42:16 | 13,507 | 4,735 | VERIFIED | 442 | DIRECT_COAUTHORS | 15 |
| 19:42:38 | 13,523 | 3,933 | VERIFIED | 438 | DIRECT_COAUTHORS | 15 |

By answerStatus, the window has 3 VERIFIED, 1 PARTIALLY_SUPPORTED and 3 none. The 19:40:29 row is the smoke query. The next 6 rows are the retrieval check: 3 vector-only (retrieve 0 ms, no answerStatus) and 3 fused. This is 7 audit rows, which is smoke 1 plus 6 retrieval-check queries. The 19:41:51 row is PARTIALLY_SUPPORTED, which differs from the "0 errors" in your summary only if you count claim support as an error. It is not a provider error.

2. Vector counts (read-only, run IDs in metadata form)
| index | total | per runId |
|---|---|---|
| paper-abstract-v1 | 2,000 | sc-run:v1:29e274d2... (A) 2,000 |
| collaboration-community-v1 | 500 | sc-run:v1:9177977c... (Phase 14) 500 |
| collaboration-path-v1 | 0 | none |
| researcher-profile-v1 | 0 | none |
| topic-institution-summary-v1 | 0 | none |

3. RunLedger rows for A's run (25 rows, in runledger-run-A.json)
- Load attempt 1 (loadMain 06bd9c97...), FAILED at 19:13:41Z. It ran load#s3#evidence (SUCCEEDED, 19:11:20 to 19:13:32) and load#dynamodb#artifacts (SUCCEEDED). It then ran load#dynamodb#entity-links, which FAILED with: "the EntityLinkCache table holds ER run sc-run:v1:a50890b4..., not sc-run:v1:53576823.... Refused. Changing it is a human action." The load#run row is FAILED with stagesLoaded 2, stagesFailed 1.
- Load attempt 2 (loadMain d9d143fb..., stage load#run#attempt2), SUCCEEDED at 19:32:35Z. It loaded 3 stages, with 0 failed and 0 skipped: load#neptune#vertices (19:19:31 to 19:23:33, 0 insert errors, 0 parse errors), load#neptune#edges (19:23:33 to 19:31:45, 0 insert errors, 0 parse errors) and load#neptune#verify (19:31:45 to 19:32:35). This was the Neptune-only load; no entity-links stage ran.
- Embed (loadMain 2dd88e65...): 16 batches embed#paper-abstract-v1#00001 to #00016, all SUCCEEDED between 19:34:59 and 19:36:58Z. embed#run SUCCEEDED at 19:37:01Z with stopReason "unit cap reached: maxUnits=2000 units sent to the embedding port".

Failed runs
- Ledger: load#dynamodb#entity-links and load#run attempt 1 FAILED (the refusal quoted above). This is the expected outcome you described.
- Deploy record: DEPLOYED-SMOKE-FAILED, from the human's deploy log. I did not investigate the smoke failure (out of scope). The later smoke run passed 6/6 per your context.
- No failed audit calls: all 14 model calls had outcome ok.

---
Orchestrator notes (not part of the agent's report; formatting condensed, text unchanged):
- DEPLOYED-SMOKE-FAILED is the expected exit 5 (readyz 503 on an empty Neptune before the load).
- Window-1 model spend from tokens at the manifest's price assumption (claude-haiku-5-5, $0.10 / $0.50 per M tokens,
  exp-d-query-load.json:19 and :87, the same formula the c50 gate uses): 84,995 x 0.10e-6 + 21,366 x 0.50e-6 = about
  $0.019 for 7 queries.
- Window-2 prep item (E): the 3 vector-only retrieval-check queries have no answerStatus and retrieveMs 0 in the audit
  (HTTP 200 per the client). Whether vector-only mode answered, abstained or skipped graph retrieval by design must be
  read from the client's raw responses ($R/a-retrieval-vector) and the rag code before E runs. Routed later
  (read-only, experiment-engineer and rag-engineer).
