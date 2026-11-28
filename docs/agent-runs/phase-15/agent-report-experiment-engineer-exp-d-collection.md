COLLECTION COMPLETE. Every read-only item (1-7) was collected. Two limits: the client saved no response bodies or headers, so the 429 attribution rests on proxies (see item 3). The Neptune cluster was already stopped, so I made no Neptune call except CloudWatch.

STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: Phase 15 window 2, read-only collection for experiment D (exp-d-query-load, levels 1, 10, 50), run 20261127T195349Z-60cd923344d3
FILES CREATED: in /tmp/claude-1001/phase-15-w2-results/exp-d-query-load-extra/. All account numbers are masked as <account-id>.
- 01-inventory-and-run-record.json
- 02-all-requests.tsv, 02-per-level-stats.json
- 03-apigw-stage-settings.json, 03-client-vs-gateway-latency.json, 03-gateway-attribution.json
- 04-jobs-per-request.tsv, 04-service-config.json, 04-spend-D-and-jobs-summary.json
- 05-cloudwatch-1min-utc.json, 05-scaling-and-cpu.json
- 06-spend-window2-so-far.json
- 07-load-shedding-summary.md
- 08-SHA256SUMS (last)
FILES MODIFIED: none. Nothing in the repository, and the run folder was not touched.
COMMANDS RUN: read-only aws calls with the session default profile scholarchain-ro, in us-east-1:
- apigatewayv2: get-apis, get-api, get-stages, get-stage, get-routes
- logs: describe-log-groups, filter-log-events (the apigw and api log groups)
- ecs: list-clusters, list-services, describe-services, describe-task-definition
- application-autoscaling: describe-scalable-targets, describe-scaling-policies, describe-scaling-activities
- cloudwatch: describe-alarms, describe-alarm-history, get-metric-data
- dynamodb: list-tables, scan on QuerySession (417 items) and on EvidenceBundle (575 scanned, 139 matched)
- Python3 -I scripts in the scratchpad, plus reads of the run folder, load-tests/*.sh and modules/** sources.
No write call, no query API call, no sbt, no commit.
TEST RESULTS: not applicable (no tests run).

VALIDATION RESULTS (items 2-7)

Item 1, inventory and run record
- The run folder holds 72 files with sha256 (in 01). The client's own SHA256SUMS verify: c1 2/2, c10 11/11, c50 51/51, no mismatch.
- Run record: commit 60cd923344d3, approvedCommit ec167a28, region us-east-1, 19:53:49Z to 19:57:17Z, state COMPLETED, runner exit 0. No stop-record.
- Level times from the run-meta files:
  - c1: 19:53:50 to 19:55:55
  - c10: 19:56:14 to 19:56:41
  - c50: 19:57:00 to 19:57:15
- Runner clock was about 1 s ahead of the server (clock-offset-w2.txt).

Item 2, per level
- The human's counts are confirmed (recomputed from the TSVs).
- One correction: the c50 429 total is 188 (168 OVERLOADED plus 20 with no code), not 168.
- Latency field is time_total_s, curl, client side, in seconds.

| level | attempted / cap | HTTP counts | latency of 200s: p50 / p95 / max | latency of non-200s: p50 / p95 / max | span | rate |
|---|---|---|---|---|---|---|
| c1 | 8 / 20 | 8 x 200 | 17.43 / 22.85 / 22.97 | none | 125.9 s | 0.064 req/s |
| c10 | 60 / 60 | 3 x 200, 21 x 202, 36 x 429 | 18.86 / 19.87 / 19.98 | 0.33 / 0.74 / 27.34 | 27.3 s | 2.19 req/s |
| c50 | 200 / 200 | 10 x 202, 188 x 429, 2 x 000 | none | 1.76 / 7.78 / 12.54 | 14.5 s | 13.8 req/s |

- c1 answer statuses: 7 VERIFIED, 1 PARTIALLY_SUPPORTED.
- c10: 3 x 200 VERIFIED, 20 x 202 QUEUED, 1 x 202 RUNNING, 36 x 429 OVERLOADED.
- c50: 168 x 429 OVERLOADED, 20 x 429 with an empty error code, 10 x 202 QUEUED, 2 x 000.
- The 27.34 s in the c10 non-200 column is the one 202 RUNNING.
- Rate is attempted requests over the first start to the last end.
- Why c1 stopped at 8 requests (load-client.sh:250, :236):
  - One client sends sync requests one after another, and the loop runs while `date +%s < start + --duration` (120 s).
  - Each request took 8.1 to 23.0 s (mean 16.5 s), so 8 fit. The 8th started at 19:55:33.
  - The 9th would have started after 19:55:50, so it was not sent.
  - The cap of 20 never applied. c10 and c50 ended on their request quota (6 and 4 per worker) after 27 s and 15 s, far below 120 s.

Item 3, 429 attribution
- Of 224 429s in total, 204 came from the application and 20 from API Gateway throttling.
- Application (204):
  - The client parsed error.code OVERLOADED on exactly 204 rows.
  - The app access log has 204 POST /v1/query 429 lines, and its metrics line at 19:57:24 counts 204.
  - The gateway access log has 204 x 429 with responseLength 190 and gateway latency 4 to 128 ms.
  - The typed body carries requestId and traceId (ErrorModel.scala:72-84).
- API Gateway (20):
  - The client saw 429 with an empty error code on exactly 20 rows, all in c50, 19:57:02 to 19:57:14.
  - The gateway access log has exactly 20 x 429 with responseLength 31 and latency 1 to 10 ms.
  - All 20 client rows match a 31-byte gateway line within 1.5 s of their end time.
  - The app logged no 429 beyond the 204.
- The stage's default route throttle is rate 10 req/s, burst 20, and no route overrides it. The c50 level averaged 13.8 req/s and started with 50 simultaneous requests.
- The client keeps only parsed fields and never the body or headers (load-client.sh:277-282). So the 31-byte body text is inferred, not recorded. 31 bytes equals `{"message":"Too Many Requests"}`. The separation rests on count, length, latency and the missing app log lines.
- CloudWatch AWS/ApiGateway (ApiId 5nqkbs8lfk), per minute:
  - Count: 60 at 19:56 and 198 at 19:57.
  - 4xx: 36 and 188.
  - 5xx: 0.
  - Gateway latency p95 at 19:57 was 79 ms. Integration latency p50 was 5.7 ms.
  - Count 198 against 200 sent is consistent with the 2 HTTP 000 never reaching the gateway.
  - The gateway logged 266 of the 268 requests.
- HTTP 000 (2 rows):
  - curl exit 28, workers 23 and 31, first request of each, 19:57:01.
  - time_total 10.006 s and 10.002 s, time_connect 0.69 s, time_starttransfer 0.
  - The request timeout is 90 s, but --connect-timeout is 10 (load-client.sh:255), which matches.
  - Hypothesis: the TLS handshake did not finish in 10 s under 50 simultaneous new connections.
- Client versus gateway latency:
  - The client's 429 times at c50 (median 1.84 s, max 12.5 s, connect median 0.62 s, max 2.9 s) are far above the gateway's 4 to 128 ms.
  - 200s are about 2 s above the gateway latency (17.8 s client against 15.6 s gateway).
  - So client-side c50 latency includes load on the client host or network. Do not quote it as service latency.

Item 4, application load shedding
- Admission (QueryService.scala):
  - :195-196 sets capacity = threads + queue as a Semaphore.
  - :220 computes busy (all threads taken).
  - :221-222 returns 429 OVERLOADED, "the query group is at capacity", when tryAcquire fails (ErrorModel.scala:26).
  - :513 releases the permit when a job ends.
- Config:
  - modules/core/src/main/resources/scholarchain-defaults.conf:245 sets query threads 4, queue 16, syncTimeoutMs 60000, so 20 jobs can be admitted at once.
  - ECS task definition scholarchain-course-api:6 (cpu 512, memory 1024) does not override threads or queue. It sets SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS=25000.
- POST /v1/query is Exec.Direct (ServiceApp.scala:451), so the OnGroup RejectedExecution path (HttpLayer.scala:557-568) does not apply to it. The 4-thread executor with a 16-slot queue is at HttpLayer.scala:272-281.
- 202 behaviour (ServiceApp.scala):
  - :372-374 answers 202 QUEUED at once when mode is async or all threads were busy at admission.
  - :376-395 makes a sync request wait up to 25 s, then answer 202 RUNNING.
  - The c10 202 RUNNING took 27.3 s on the client and 25.2 s at the gateway, which fits.
- App metrics at 19:56:24: query executor active 4/4, queue 16/16, jobs QUEUED 16 and RUNNING 4, 429 count 20. Breakers (graph, vectors, tables, llm) were CLOSED throughout. No provider signal at any level.
- Jobs, linked by Idempotency-Key through the sc-idem records to QuerySession and to the audit rows:
  - 42 jobs admitted (8 + 24 + 10). All 42 SUCCEEDED, with an audit row each.
  - 31 of them (all the 202s) finished 8.1 to 83.9 s after the client got its 202.
  - Job seconds for the 202 jobs: min 22.5, median 63.4, max 84.9. Last update 19:58:29Z.
  - QuerySession holds 139 jobs in total, all SUCCEEDED, none FAILED.
  - Answer status of the 31 jobs behind the 202s: 25 VERIFIED, 4 PARTIALLY_SUPPORTED, 2 abstentions NO_VALID_PLAN (one at c10, one at c50).
  - Per-request detail is in 04-jobs-per-request.tsv.

Item 5, scaling and CPU
- The api service did not scale out.
  - Runner samples: desired = running = 1 on all 14 samples (19:53:50 to 19:57:12).
  - No ECS service events and no application-autoscaling activities.
  - Scalable target: min 1, max 2.
- Policy: target tracking on ECSServiceAverageCPUUtilization, target 60, scale-out cooldown 60 s, scale-in cooldown 120 s.
- AlarmHigh (CPUUtilization Average, 60 s period, 3 periods, threshold 60) stayed OK, with no alarm history from 19:00Z to 20:30Z. AlarmLow was ALARM, as expected at idle.
- scholarchain-course-api-cpu-high (threshold 85, period 300 s, 3 periods) stayed OK.
- ECS CPU, 1-minute average:

| minute (Z) | 19:53 | 19:54 | 19:55 | 19:56 | 19:57 | 19:58 | 19:59 |
|---|---|---|---|---|---|---|---|
| average CPU % | 3.6 | 9.0 | 3.4 | 13.3 | 16.3 | 6.2 | 0.5 |

- ECS CPU maximum was 22.15% (19:57). Memory was about 28% (maximum 28.5%).
- The load never got near 60%, and 3 consecutive minutes above 60 are needed. The whole run lasted about 3.5 minutes.
- Neptune CPU, 1-minute average: 10.5% at 19:53, 23.7% at 19:54, 37% at 19:56, 54.1% at 19:57 (peak), 24.6% at 19:58, 26.9% at 19:59, 12.1% at 20:00. DynamoDB throttle events: none (empty series in the run's cloudwatch-window.json).
- Hypothesis: the bottleneck was the 20-job admission limit and the LLM time per job (7 to 21 s), not CPU.

Item 6, spend (read from the EvidenceBundle audit rows)
- Price basis: $0.10 per million input tokens and $0.50 per million output tokens (manifest costBasis, claude-haiku-5-5). Voyage is excluded.

| level | audit rows | input tokens | output tokens | cost |
|---|---|---|---|---|
| c1 | 8 | 128,347 | 19,834 | $0.0228 |
| c10 | 24 | 370,191 | 56,313 | $0.0652 |
| c50 | 10 | 148,427 | 26,292 | $0.0280 |
| total | 42 | 646,965 | 102,439 | $0.1159 |

- That is 16.6% of the manifest's typical $0.70 and 5.5% of the worst recorded $2.10. It is low because only 42 of 280 requests were admitted.
- Cost per admitted job was $0.0028, against the manifest's $0.0025.
- The 202 jobs that finished after their 202 are included: $0.0867 of the total. The 200s account for $0.0292.
- Voyage: 42 calls, about $0.0008.
- Audit rows equal client requests that were admitted: 42 of 42 linked, none missing. nAudit (42) <= nClient (268).
- Window-2 model spend from 17:00Z: 139 rows, 1,877,317 input and 269,480 output tokens, $0.3225. That is D $0.1159 plus 97 earlier rows at $0.2066 (E and one smoke test). The first row is 19:12:20Z and the last is 19:58:09Z. Scan time was about 20:04Z.
- Earlier window-2 rows may have expired, so rows before 19:12Z were not returned. Experiment C makes no model call.

Item 7, report summary
- The facts to carry into the report are in 07-load-shedding-summary.md, with file:line and numbers. Inferred items are marked as hypotheses there: the GW 429 body text, the TLS-handshake cause of the 000s, and the bottleneck.

ASSUMPTIONS:
- Idempotency-Key tag times map to levels: c1 19:53:50, c10 19:56:14, c50 19:57:00. The D window for the scans was 19:53:49 to 19:57:20.
- The 20 empty-code 429s are matched to the 31-byte gateway lines by end time within 1.5 s.

RISKS:
- The 429 attribution rests on responseLength and latency, not on saved bodies or headers.
- Client clock skew of about 1 s affects the client-versus-job time comparisons.
- The scans are point-in-time. A request that failed before its audit write would have no row, but all 42 admitted requests have one.

MANUAL ACTION REQUIRED: Delete the unmasked scratchpad files listed below at the end of the window.
- Unmasked raw copies that remain, in /tmp/claude-1001/-home-majorandres-scholarchain/5c180c2c-76a3-4704-9e91-a2e1e8e80fd9/scratchpad/d/:
  - qs-scan.json: the QuerySession scan; it holds answer text and S3 URIs with account numbers.
  - eb-scan.json: the audit scan.
  - taskdef.json: account-bearing env values.
  - app-logs.json, apigw-logs.json.
  - alarms.json, ecs-services.json, scaling-*.json, scalable-targets.json, apigw-stage.json, cw-metrics.json.
  - the .err files.
- These and the scripts (collect_d.py, an_d.py, an_gw.py, an_app.py, an_cw.py, an_jobs.py, mk_files.py, mk2.py, scan_d.py, fin_d.py, in the scratchpad) are not in the output folder. The earlier qs-raw.json and scan-raw.json from E also remain in the scratchpad.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: documentation-engineer results write-up from these files, with the human's review.

Run record: manifest experiments/manifests/exp-d-query-load.json, manifest sha256 947ec83f..., commit 60cd923344d3, approvedCommit ec167a28, us-east-1, 19:53:49Z to 19:57:17Z, run ID run-20261127T195349Z-60cd923344d3.
Raw result locations: the run folder, unchanged, in /tmp/claude-1001/phase-15-w2-results/exp-d-query-load/. Derived files are in /tmp/claude-1001/phase-15-w2-results/exp-d-query-load-extra/.
Observed measurements: see items 2 to 6.
Failed runs: none. The 2 HTTP 000 requests are recorded results (curl exit 28).

---
Orchestrator notes (not part of the agent's report):
- The D design measured admission control, not throughput: c10 and c50 ended on their per-worker request quotas
  (6 and 4) in 27 s and 15 s, well inside the 120 s stage, so neither level sustained load long enough for the api
  CPU target-tracking policy (3 x 60 s above 60 %) to act; c1 was bounded by the 120 s stage. For the report.
- The API Gateway default-route throttle (rate 10, burst 20) is a deployed setting that shaped c50; where it is set
  (Terraform or the provider default) is to be read by infra-engineer for the report, read-only.
- Scratchpad cleanup list for the end of the window: scratchpad/d/ (all), qs-raw.json, scan-raw.json, raw/, run8/, and
  the earlier collection scripts. The main thread may not delete outside docs/agent-runs; the human removes them.
