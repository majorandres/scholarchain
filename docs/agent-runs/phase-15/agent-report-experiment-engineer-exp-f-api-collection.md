STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: Phase 15 window 2, finish the read-only collection for F-api (exp-f-api-task-stop), commit 60cd923. Questions 1 to 6.
FILES CREATED: all in /tmp/claude-1001/phase-15-w2-results/exp-f-api-task-stop-extra/. No repository file was touched (git rev-parse HEAD = 60cd923344d3; `git status --short` printed nothing).
- Scripts: 07-analyze-logs.py, 08-outage-window.py, 09-old-probes.py, 10-peek.py, 11-collect.py, 12-analyze-jobs.py, 13-analyze-more.py, 14-ecs-metrics.py, 15-ecs-samples-and-utc.py, 16-inflight-at-stop.py, 17-final-sums.py.
- Raw reads: 11-job-rows.json (QuerySession rows of 120 jobs), 11-bundles-window.json (124 EvidenceBundle audit rows created 03:2x to 03:5x), 11-collect.log, 14-ecs-cpu-mem.json.
- Derived: 12-job-table.txt, 13-more.txt, 14-ecs-cpu-mem.tsv, 15-ecs-samples-and-utc.txt, 16-inflight-at-stop.txt.
- SHA256SUMS-final covers 30 files, every file in the folder except itself.
- Caveat: 14-ecs-cpu-mem.tsv labels minutes in the CLI's local time (UTC-6), so "21:34" there is 03:34Z. 15-ecs-samples-and-utc.txt has the UTC table.
FILES MODIFIED: none. 01-04, SHA256SUMS, capture.py and both run folders are unchanged. The original SHA256SUMS still verifies, 0 mismatches.
COMMANDS RUN: python3 -I scripts on the captured files, and read-only AWS calls with AWS_PROFILE=scholarchain-ro in Region us-east-1:
- dynamodb get-item on QuerySession (120 jobs) and EvidenceBundle;
- dynamodb scan on EvidenceBundle (787 items);
- dynamodb list-tables;
- cloudwatch get-metric-statistics for AWS/ECS CPUUtilization and MemoryUtilization (dimensions ClusterName and ServiceName=api, 03:25Z to 03:45Z, 60 s);
- read-only git rev-parse and git status.
No sbt, build, check.sh or load-test script was run.
TEST RESULTS: none run (read-only collection).
VALIDATION RESULTS:
- Counts that tie out: 844 gateway 403s equal 174 + 670 poll rows. 14 gateway 500s equal 8 load + 6 readiness 500s. 121 gateway 202s equal 60 + 52 + 9. 120 tracked jobs are 120 distinct IDs, and all 120 were found in QuerySession.
- The guard blocked three of my commands: a `set(` inside a heredoc script, an awk `$1`, and a relative sed -i target. I did not work around them. I rewrote each as a Write-tool script run with python3 -I.
ASSUMPTIONS:
- The CloudWatch and ECS clock is the AWS clock. The runner and human timestamps come from the WSL clock.
- The gateway access-log ts is the request start time. Evidence: the 202 at 03:34:10.068 with latency 2640 ms ends at 03:34:12.708, the app's accept time.
- Price basis as in the e2rep report: haiku $0.10 per M input and $0.50 per M output tokens. The F manifest costBasis uses the same prices. Voyage is $0.18 per M tokens on the semanticQueryEmbedding count.
RISKS: the 403 cause (Q3) is established by elimination, not reproduced. The runtime is gone, so no re-test is possible. Other limits are labelled below.
MANUAL ACTION REQUIRED: none for collection. Follow-ups are listed under Q1 and Q3 (owners infra-engineer and experiment-engineer, after the window).
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none (the three guard false blocks above were not worked around)
NEXT GATE: the orchestrator routes the write-up to documentation-engineer or incident-responder (the manifest names incident-responder for the L10 report), and the human reviews the raw files and SHA256SUMS-final.

Run record
- Manifest: experiments/manifests/exp-f-api-task-stop.json, manifestSha256 68b6b2da6091.
- Commit 60cd923344d3, approvedCommit ec167a281bf3, Region us-east-1.
- Attempt 1: run-20261128T032630Z-60cd923344d3, runner exit 4 (FAIL, no stop signalled).
- Attempt 2: run-20261128T033117Z-60cd923344d3, exit 0 (PASS), 03:31:17Z to 03:40:31Z, state COMPLETED.
- Limits in the run record: ecsMaxTasks 2, maxConcurrency 3, ceiling $1.50.

Raw result locations
- /tmp/claude-1001/phase-15-w2-results/exp-f-api-task-stop/{run-20261128T032630Z-60cd923344d3,run-20261128T033117Z-60cd923344d3}
- /tmp/claude-1001/phase-15-w2-results/exp-f-api-task-stop-extra/ (files above)

Observed measurements

Q1. Attempt 1, nothing stopped
- Evidence from the captured ECS data:
  - 02-ecs-describe-tasks.json shows only two tasks. bc820b80... was created 17:28:54Z and has one stop: stoppingAt 03:33:36.287Z, stoppedAt 03:34:26.613Z, stopCode UserInitiated. de366061... is the replacement.
  - 01-ecs-service-events.json has no event between "steady state" at 23:30:21Z and "started 1 tasks" at 03:33:41Z.
  - Attempt 1's own ecs-samples (17 samples, 03:26:38Z to 03:29:30Z) show only bc82... RUNNING. Attempt 2's first sample at 03:31:28Z shows the same task.
  - Attempt 1 has no control/human-stop-done and no stop-task-response.json.
- Conclusion: no api task stopped between 03:26:30Z and 03:31:17Z. The only stop is attempt 2's.
- Where the block goes only to runner.log:
  - experiments/runners/api-task-stop.sh:265-277 is `cat << EOF`, which writes the block to stdout.
  - scripts/run-experiment.sh:180-187 runs the whole runner in a subshell ending `) > "${run_dir}/runner.log" 2>&1`. So stdout and stderr both go to runner.log. The human's console shows only the wrapper's own lines.
- Smallest fix (not applied):
  - Option 1: in api-task-stop.sh, send the block to the console as well, for example `cat << EOF | tee /dev/tty`, guarded by `[[ -w /dev/tty ]]` with a fall-back to stdout.
  - Option 2: in scripts/run-experiment.sh:187, use `2>&1 | tee runner.log` and keep the runner's exit code with PIPESTATUS.
  - Owners: option 1 is experiment-engineer. Option 2 is infra-engineer, because scripts/** is theirs.

Q2. Attempt 2 timeline (UTC, AWS clock)
- 03:33:33.239: last good gateway response before the stop (readyz 200; a POST 202 at 03:33:31.7).
- 03:33:36.287: stop issued. ECS stoppingAt, stopCode UserInitiated, response DEACTIVATING. The human's marker says 03:33:38Z on the WSL clock. That is about 1.7 s ahead of the ECS time (hypothesis).
- 03:33:38.044: first gateway 500.
- 03:33:41.045: replacement task created. Service event "started 1 tasks" at 03:33:41.091, which is 4.8 s after STOPPING. The runner sampler saw no running or pending task at 03:33:42Z, PROVISIONING at 03:33:50Z, PENDING at 03:34:01Z, ACTIVATING at 03:34:11Z and RUNNING at 03:34:19Z (runner clock).
- 03:33:45.231: replacement network attachment connected. 03:33:53.050: image pull started.
- 03:33:48.741: last line from the old task's app, `Exception in thread "sc-query-2"`. The old task's executionStoppedAt was 03:33:59.780. Its stoppedAt was 03:34:26.613, exit code 143.
- 03:34:09.011: new app log "listening on 0.0.0.0:8080". 03:34:11.892: "ready".
- 03:34:12.077: first successful gateway request (readyz 200, 424 ms; the app logged it at 03:34:12.519).
- 03:34:13.066: replacement ECS startedAt.
- 03:34:49.964: service "reached a steady state". ECS shows healthStatus HEALTHY for the replacement, but the time it became healthy is not recorded.
- Outage as the runner measured it:
  - Readiness samples: last 200 at 03:33:34.534, first non-200 at 03:33:39.808, first 200 at 03:34:14.920 (the second consecutive 200 was 03:34:17.644). From the human stop marker (03:33:38) to the first 200 that is 36.9 s, which is the human's "about 37 s". From the first non-200 to the first 200 it is 35.1 s. The upper bound, last good to first good, is 40.4 s.
  - The runner reports readinessLost = true.
- Outage as ECS and the access log show it:
  - First gateway 500 (03:33:38.044) to first 200 (03:34:12.077) is 34.0 s.
  - ECS STOPPING (03:33:36.287) to the first app readyz 200 (03:34:12.519) is 36.2 s.
  - ECS STOPPING to the replacement startedAt (03:34:13.066) is 36.8 s.
  - The old task was still running during the outage, until 03:33:59.780 (executionStoppedAt).
- Clock caveat: runner timestamps and gateway timestamps differ by 0.4 to 2.8 s with no constant offset. The runner's readiness spacing is irregular (every fifth gap is about 2.7 s). Matching individual samples is unreliable. The cause is unexplained, and WSL clock behaviour is a hypothesis. Use the AWS-side times for outage length.
- Layer of every 5xx (03 and 04):
  - 14 gateway 500s, 03:33:38.044 to 03:34:02.422. Each has integrationErr "No target endpoints found for integration ...servicediscovery..." (a Cloud Map integration target), latency 23 to 58 ms and a 35-byte body. That is `{"message":"Internal Server Error"}`; the body text is inferred from the length. These are API Gateway, with no app log line. The app log has no 500 at all in the window. They match the 8 load 500s (w0 and w1, #18 to #21) and the 6 readiness 500s (03:33:39.8 to 03:34:03.9 on the runner clock) by count.
  - The 1 gateway 503 at 03:34:07.260: integrationErr "-", latency 38 ms, 33-byte body, which equals `{"message":"Service Unavailable"}`. It was produced by API Gateway. The new app only started listening at 03:34:09.011, so no app log line exists for it, and the new task's metrics events show no readyz 503. This matches the runner's readiness 503. The exact trigger (a registered target not yet listening) is a hypothesis.
  - The 8 load 500s and 6 readiness 500s are all in the 14 above.

Q3. The 403s
- Hypothesis supported, not reproduced.
- Evidence:
  - API Gateway produced them. All 844 gateway 403s have responseLength 23 (`{"message":"Forbidden"}`), integrationErr "-" and latency 0 to 3 ms (one at 36 ms). That points to rejection before the integration.
  - The 403 count equals the poll rows exactly: 174 + 670 = 844. All 844 poll rows are 403, with an empty state, stage and error. All 844 job IDs contain ':'.
  - Polls still got 403 (not 500) during the outage, so authorization failed before the integration was reached.
  - The app log has no 403 and no `GET /v1/jobs` line in the window. Statuses in it are 200, 202 and 400 only.
- Colon-free paths with the same signer worked:
  - /readyz: 134 of 141 samples were 200, and the other 7 were the outage 5xx.
  - POST /v1/query: 120 requests and 60 replays, none 403. They were 202 or 200, or the outage 500.
  - Their 5xx responses show the signature was accepted. No colon-free request got a 403.
- Cause: signature rejection for paths with ':', most likely curl 7.81 --aws-sigv4 canonicalising them wrongly.
  - Poll path: load-tests/async-probe.sh:353, `call GET "/v1/jobs/${j}"` with the raw job ID `sc-job:v1:...`. Signing: async-probe.sh:236, `curl --aws-sigv4`.
  - This host's curl is 7.81.0.
  - It is the same failure as decision K34: scripts/smoke-test.sh:14-16 and 54-58, and docs/agent-runs/phase-14/final-report.md:64.
  - Alternatives are not excluded. The gateway log does not give the reason, and I did not test a correct signer against the same path. Label: determined by elimination, strongly supported.
- Fix (owner experiment-engineer, load-tests/**; not applied):
  - Sign the poll with an SigV4 implementation that double-encodes ':' in the canonical path, as scripts/smoke-test.sh does, or send an equivalent correct request.
  - Make poll-loop and the runner treat a poll that returns no state as an error: record it and fail or flag the run. Today a 403 counts as "non-terminal" (async-probe.sh:356-358).
  - Add a self-test with a colon path.

Q4. Jobs
- Totals: 120 jobs, all found.
  - Attempt 1: 60 request jobs, all SUCCEEDED.
  - Attempt 2: 52 request jobs and 8 replay-created jobs. 59 are SUCCEEDED and 1 is RUNNING.
  - Full per-job table (job, stored state, createdAt, updatedAt, stage, error, GET view, answer status): 12-job-table.txt.
- The 8 replay-created jobs are the 8 requests that got 500 (w0 and w1, #18 to #21). They were created 03:40:08 to 03:40:21, all SUCCEEDED at stage audit, error null, all VERIFIED. Their original 500 requests had no job.
- Every other job has stage audit and error null. Stored state SUCCEEDED, so a GET shows SUCCEEDED.
- The one exception:

| Job | Stored state | createdAt | updatedAt | Stage | Error | GET view now |
|---|---|---|---|---|---|---|
| sc-job:v1:75e8b9da46633cf8... (attempt 2, w0 #17, question_index 10) | RUNNING | 03:33:31.798Z | 03:33:46.285Z | synthesis | none | FAILED JOB_ABANDONED, derived at read time; the stored row is unchanged |

- The staleness rule (docs/api.md:141, 300000 ms) makes a GET show FAILED from 03:38:46.285Z. The replay at 03:40:10.445Z got HTTP 202, state FAILED and the same job. Its error_code column is empty, so the JOB_ABANDONED code was not captured anywhere in the run.
- The job had no audit row (EvidenceBundle). It is the only tracked job without one, so its token spend was never recorded.
- Explanation of 75e8b9da: it is the job in flight on the stopped task. It was accepted by the old task at 03:33:31.803, 4.5 s before STOPPING. Its last update was 10 s after STOPPING, in the synthesis stage. The old app's last log line was `Exception in thread "sc-query-2"` at 03:33:48.741. That a stack trace killed this particular job is a hypothesis. The line is truncated in the log, and I did not link the thread to the job. The job was never completed or rewritten, so the table row stays RUNNING for good.
- In flight at the stop: 4 jobs were created before STOPPING with a row update after it (16-inflight-at-stop.txt).
  - 20bc4784, d78221d8 and 52c5037f finished during the old task's shutdown. They were updated 03:33:37.5, 03:33:41.9 and 03:33:44.8, and all SUCCEEDED.
  - 75e8b9da was lost.
  - Jobs created before the stop were not all in flight. 6c5205af finished at 03:33:34.2. No job was created on the old task after the stop. The first job on the replacement was created at 03:34:12.517.
- The runner's three numbers:
  - "36 non-terminal at the stop" (api-task-stop.sh:313-319, written at :321-322): the awk counts attempt-2 requests with a job ID and start epoch at or before the stop, then counts those whose latest poll state is not SUCCEEDED or FAILED. Every poll state was empty because of the 403s (`state[$2]=$4`, :317). So 36 is simply "jobs submitted before the stop". It is an upper bound only in that sense. By QuerySession the true number is 4.
  - "0 abandoned observed" (api-task-stop.sh:375, written at :377): the awk counts job-polls.tsv rows whose column 6 (error_code) is JOB_ABANDONED. All polls were 403 with empty fields, so the count is 0 because nothing was observed. It is not a measurement of zero abandoned. The true count is 1.
  - "the full 360 s" (abandon_wait=360, api-task-stop.sh:77; loop at :366-371): the loop waits while the poll process is alive and the time is before stop + 360 s (03:39:38Z). The poll loop only exits early when no pending job remains (async-probe.sh:356-358, :362-364). Every 403 poll counted as pending, so it never ended early. The last poll sweep ended at 03:39:44.2Z.
- True job outcome of F-api, from QuerySession:
  - Attempt 2: of 4 jobs in flight at the stop, 3 completed during the old task's shutdown and 1 (75e8b9da) was abandoned. It reads FAILED JOB_ABANDONED, and the replay showed state FAILED. All 8 requests refused by the gateway during the outage were later replayed into new jobs that SUCCEEDED. All 51 replays of earlier requests returned the same SUCCEEDED job, and the FAILED job's replay also returned the same job.
  - Attempt 1: 60 of 60 SUCCEEDED, nothing stopped.
  - Orchestrator observations tested: 670 polls all 403 with no state: confirmed. replays.tsv at about 03:40Z (03:40:03 to 03:40:25): confirmed. 51 SUCCEEDED (200), 1 FAILED (202, 75e8b9da), 8 new QUEUED jobs (202): confirmed. The FAILED job is the one in flight on the stopped task: confirmed.

Q5. Abstentions (EvidenceBundle per-stage latencyMs)
- 7 of the 119 jobs with a bundle ended in an abstention. None was caused by the stop.
- Attempt 1:
  - e6aeea89 (question 2) and ad001e97 (question 3), both created 03:26:40Z: INSUFFICIENT_EVIDENCE, "graph read ... did not finish within 10000 ms". Stage retrieve = 10001 and 10002 ms. These are the graph-timeout abstentions. They are the only stages at 9000 ms or more outside synthesis.
  - 103e919c (question 9, 03:30:08Z): INSUFFICIENT_EVIDENCE, "no claim could be verified". Stages: plan 7901, retrieve 5651, synthesis 3791. Not a graph timeout.
  - 58bf7db1 (question 9, 03:28:35Z) and 356b8a3e (question 11, 03:29:29Z): NO_VALID_PLAN (planner only, plan 1637 and 2724 ms).
- Attempt 2:
  - 5fdb1195 (question 11, 03:32:45Z) and 6c5205af (question 11, 03:33:31Z): NO_VALID_PLAN (plan 2211 and 2391 ms). Both finished before the stop.
  - 75e8b9da is not an abstention. It never produced a bundle.
- No stop-caused abstention exists. Attempt 2 had no graph timeouts. All of its other jobs are VERIFIED or PARTIALLY_SUPPORTED.
- 5 audit rows in the window belong to no F request: 03:21:21Z, 03:23:22Z (before the run) and 03:41:12Z, 03:41:37Z, 03:41:53Z (after it). They are excluded from spend.

Q6. Spend and ECS metrics
- Spend method: tokens.input and tokens.output from the EvidenceBundle audit rows, matched by queryId. Model claude-haiku-5-5 in all 124 rows. Haiku priced at $0.10 per M input and $0.50 per M output.

| Group | Jobs with a bundle | Input tokens | Output tokens | Haiku cost | Voyage embed tokens / cost |
|---|---|---|---|---|---|
| Attempt 1 | 60 | 915,707 | 144,072 | $0.163607 | 793 / $0.00014 |
| Attempt 2, request jobs | 51 | 794,749 | 120,402 | $0.139676 | 694 / $0.00012 |
| Attempt 2, replay-created jobs | 8 | 129,296 | 18,335 | $0.022097 | 108 / $0.00002 |
| Attempt 2 total | 59 | 924,045 | 138,737 | $0.161773 | 802 / $0.00014 |
| Both attempts | 119 | 1,839,752 | 282,809 | $0.325380 | 1,595 / $0.00029 |

- Attempt 2's idempotent replays of existing jobs made no new model call.
- The lost job's planner and synthesis calls are unrecorded (hypothesis: about one query, $0.0027 on average).
- The total is $0.33 of the $0.30 estimate. The hard ceiling is $1.50. Audit tokens are not billed dollars. Cost Explorer or the provider usage page is the cross-check.
- ECS CPU and memory for the api service, AWS/ECS, 60 s period, one sample per minute, 03:25Z to 03:44Z (full table in 15-ecs-samples-and-utc.txt):
  - CPU average / max: 0.5 / 1.1 % at 03:25, 4 to 12 % average (peaks 7 to 18 %) from 03:26 to 03:33.
  - 03:34: 50.1 / 95.0 % (replacement start-up). 03:35: 35.6 / 54.7 %. 03:36 to 03:39: 0.7 to 0.9 %. 03:40: 16.2 / 33.9 % (replays). 03:41 and 03:42: 6.4 / 12.7 % and 5.4 / 10.2 %. 03:43 and 03:44: 0.5 %.
  - Memory: 28.4 to 29.1 % up to 03:33. At 03:34, 12.1 % average and 23.3 % max (task change). 24.9 to 27.0 % afterwards.
  - Overall CPU max 95.0 %; overall memory max 29.1 %. The task size is 0.5 vCPU and 1 GiB.

Failed runs
- Attempt 1 (run-20261128T032630Z-60cd923344d3): runner exit 4, FAIL. The human gate timed out because the block was only in runner.log. Nothing was stopped. All 60 requests were 202 and all 60 jobs SUCCEEDED. All 174 polls were 403 (the colon-path signature problem). It is kept as a failed run, per law 4.
- Attempt 2: runner exit 0 and PASS, but its job observation was not valid:
  - 670 of 670 polls were 403, so "36 non-terminal" and "0 abandoned" were not real measurements (see Q4).
  - The JOB_ABANDONED code was not captured in any recorded response.
  - 1 job abandoned (75e8b9da).
  - 14 gateway 500s and 1 gateway 503 during the outage.
  - The 8 load requests that got 500 were replayed into new jobs.

---
Orchestrator notes (not part of the agent's report):
- Archived verbatim; only the harness's two-space indent was removed. The orchestrator verified both checksum files
  in the extra folder (SHA256SUMS: 01-04 and capture.py; SHA256SUMS-final: 30 files): 0 mismatches.
- The extra folder holds raw DynamoDB rows and bundles (11-job-rows.json, 11-bundles-window.json), which can carry S3
  URIs with the account number. Archive only through scripts/archive-evidence.sh (step 5 masks and fails closed).
- Time-limited evidence: the old task's `Exception in thread "sc-query-2"` (03:33:48.741Z) is only in the
  /scholarchain-course/api log group, with 14-day retention (deploy-engineer's window-1 preflight, item 5), so it
  expires about 2026-12-11. It was captured truncated in 04-api-log.json. A read-only look at SIGTERM handling and
  that exception goes to service-engineer after the window, before then. Question: does a stop mark in-flight jobs,
  or does it leave them RUNNING for the read-time staleness rule? Today the row stays RUNNING for good.
- Follow-ups, after the window:
  - experiment-engineer: the gate block reaches the console (api-task-stop.sh:265-277);
  - experiment-engineer: the colon-path signing in load-tests/async-probe.sh:236 and :353, and a poll with no state
    counts as an error;
  - experiment-engineer: the step-6 retry in queue-scaling.sh, already listed;
  - infra-engineer, only if the human picks option 2: scripts/run-experiment.sh:187 tee.
- Write-up and routing: the "failure and recovery example" (spec demonstration item 21) uses this collection. Which
  agent writes it (documentation-engineer for the results write-up, incident-responder if the manifest's L10 report
  is an incident record) is for the human at the gate.
