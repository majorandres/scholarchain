STATUS: COMPLETE
OWNER: incident-responder
WORK ORDER: Phase 15 window 2, read-only diagnosis of the failed first smoke query (request 43089b4a) after the Neptune restart. Report only, not an incident record.
FILES CREATED: none in the repository. Scratch only, in /tmp/claude-1001/phase-15-w2-results/smoke-after-start-extra/. It holds my python3 -I scripts, the raw JSON pulled from the api log, QuerySession, EvidenceBundle, Neptune events and CloudWatch, and SHA256SUMS (24 files). The scratch JSON holds unmasked bundle text, including S3 URIs with the bucket name and account number. Do not archive it unmasked.
FILES MODIFIED: none. `git status --short` printed nothing at the end.
COMMANDS RUN: read-only only, all with `--profile scholarchain-ro`:
- logs filter-log-events on /scholarchain-course/api for 03:20Z to 03:26Z, all levels
- dynamodb get-item on QuerySession (session and job rows) and query on EvidenceBundle for the two query IDs
- a dynamodb scan of EvidenceBundle for baseline latencies (624 items)
- neptune describe-db-instances and describe-events, rds describe-events
- cloudwatch list-metrics and get-metric-statistics
- local reads of the two smoke records, scripts/smoke-test.sh and the module sources
I did not call the API, did not touch ECS, and read no secret.
Three guard blocks, none worked around:
- Two were W4 write-target blocks: a shell loop with `logs-$id.json`, and a heredoc that wrote a file through the shell. My heredoc was a mistake (law 7). I redid both as Write-tool files run with `python3 -I`.
- The third was W4 on `sha256sum > SHA256SUMS` after a `cd`. I used a python3 -I script instead.
TEST RESULTS: not applicable (no sbt, no tests run).
VALIDATION RESULTS: see the sections below.
ASSUMPTIONS:
- The second smoke record's request ID a5d58a48 is the final GET /v1/jobs/{jobId}/result. The query itself was request fee0fe2f. The job's stored requestId is fee0fe2f.
- CloudWatch timestamps came back in -06:00. I converted them to Z (21:21 local = 03:21Z).
RISKS: see the verdict.
MANUAL ACTION REQUIRED: none from this diagnosis. Decisions for the human or orchestrator are under the verdict and NEXT GATE.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: the human or orchestrator decides whether the cold-start explanation is enough, or whether to route the two hardening points to rag-engineer, service-engineer and the smoke-script owner. Before any later cold start, run a warm-up query before judging smoke check 3.

## Incident summary
- ID: none assigned. This is a diagnosis, not an incident record.
- Impact: smoke check 3 failed on the first query after the Neptune restart. The API answered HTTP 200 with an abstention, not an error. Rerun 2 min 20 s later was 6/6 PASS.
- Root cause (confirmed from stored data): the first graph read of request 43089b4a, the researcher-name lookup, hit the 10000 ms Neptune graph timeout (`rag.limits.graphTimeoutMs = 10000`). The runtime abstained with INSUFFICIENT_EVIDENCE before retrieval, synthesis or verification ran. No claim existed to verify.
- Why Neptune was slow (cold-start effect) is a hypothesis, not confirmed. See the verdict.

## Q1. Answer and claim statuses of request 43089b4a
Sources: the job row `sc-job:v1:33ab3182...` and the session and bundle rows for `sc-query:v1:b3506d46...`.
- Job: state SUCCEEDED, stage audit, created 03:21:18.058Z, updated 03:21:32.596Z. `error` is null.
- Response: `answerStatus` null, `claims` is [] (zero), `abstention` is set, `candidates` is [].
- Abstention reason: INSUFFICIENT_EVIDENCE.
- Abstention message, as stored: "The graph read for the researcher name did not finish within 10000 ms, so no answer is given."
- Session summary: answerStatus null, abstention INSUFFICIENT_EVIDENCE.
- Bundle: `verification` is [] (zero per-claim statuses), `evidence` is [] (0 items), `semantic.skipped` is null, `semantic.entries` is [], `resolvedResearcherIds` is [], `nameResolution` is [].
- So no claim was VERIFIED because no claim was produced. The failure is at stage 1 (graph name resolution), not in verification.
- Smoke check 3 requires a VERIFIED claim that cites evidence (scripts/smoke-test.sh:372-377). HTTP 200 with an abstention fails it. Check 4 then had no evidence ID (:385).
- Code path:
  - Runtime.scala:298 runs `resolver.resolve(plans)` inside `guarded("name resolution")`.
  - The Neptune adapter throws `GraphTimeout` at NeptuneAdapters.scala:82.
  - `GraphGuard` (Resolver.scala:26-47) turns it into an `AbstainException` with the fixed sentence.
  - It is never retried (StorageFailure.scala:34-41; NeptuneAdapters.scala:73).

## Q2. Per-stage record for both requests
Both requests were the same question and the same plan: DIRECT_COAUTHORS, template graph.strongestCoauthors, name "Radu Timofte", window 2024, limit 5. Same planId and runId (`sc-run:v1:2966a78f...`).

Where it is stored:
- QuerySession table, keyed by `session_id`: the job row (`sc-job:v1:...`) and the session summary row (`sc-query:v1:...`). The summary holds bundleId, responseId, auditSha256, answerStatus and abstention.
- EvidenceBundle table, keys `query_id` and `bundle_id`: `bundle_json` with calls, tokens, per-stage latencyMs, semantic entries, verification, evidence and abstention.
- Not stored anywhere: degraded flags, retry counts, fallback markers, breaker state per query. No such fields exist in the bundle.
- Breaker state exists only in the periodic `metrics` log line.

| Stage | A: 43089b4a (03:21:21Z) | B: fee0fe2f (03:23:22Z) |
|---|---|---|
| Planner | LLM, claude-haiku-5-5, 1173 ms, 2906 in / 93 out, ok | 1062 ms, same tokens, ok |
| Name resolution (graph) | 10011 ms, TIMEOUT at the 10000 ms limit. Resolved researcher IDs: none | 3584 ms, resolved dblp:homepages/24/8616 |
| Graph retrieval | not run | 6092 ms, 23 evidence items in the bundle |
| Semantic or vector | not run, no entries | 1103 ms, 15 query-embedding tokens, entries returned (top score 0.527, researcher-profile documents) |
| Evidence build | not run | 2 ms |
| Synthesis | not run | LLM call 12905 ms, 14650 in / 3304 out, end_turn, ok |
| Verification | not run | 2 ms, 8 claims: 1 IDENTITY (identity-in-evidence), 7 METRIC (value-equals-record), all VERIFIED |
| Tokens | 2906 in / 93 out of 50000 budget | 17556 in / 3397 out |
| Retries or fallbacks | planner attempt 0 only; the graph timeout is not retried by design | planner and synthesis attempt 0 only |
| Job | 03:21:18.058Z to 03:21:32.596Z; sync POST returned 200 after 14583 ms | created 03:23:22.525Z, updated 03:23:47.747Z; sync POST returned 202 after 25037 ms (the 25 s sync wait expired); the result came from GET /v1/jobs/.../result, 200 in 6 ms |

Breaker and executor state is from the periodic `metrics` log lines:
- Graph, vectors, tables and llm breakers were CLOSED at 03:20:24, 03:21:24 (A running), 03:22:24, 03:23:24 and 03:24:24.
- No executor queue depth. `evidenceWriteFailures` is 0 for audit and items.
- The graph timeout did not open the breaker. This is a code reading only (Resilience.scala, StorageFailure.scala); I did not trace where the Neptune read goes through the breaker.

## Q3. api log lines for both request IDs (log group /scholarchain-course/api)
I filtered the whole 03:20Z to 03:26Z window, 35 events, not only the IDs. INFO and WARN are all there is. There was no WARN or ERROR line in the window. There is no log line for the graph timeout or for the abstention.

Lines carrying request 43089b4a (A) or fee0fe2f / a5d58a48 (B):
```
03:21:18.064 {"event":"query-accepted","queryId":"sc-query:v1:b3506d46...08bd8","jobId":"sc-job:v1:33ab3182...5904","requestId":"43089b4a-bf7e-4458-855a-2a484893dd42","traceId":"1-6b0a48ad-06f1906e1cf1edd82cbfa563"}
03:21:32.606 {"event":"access","requestId":"43089b4a-bf7e-4458-855a-2a484893dd42","traceId":"1-6b0a48ad-06f1906e1cf1edd82cbfa563","method":"POST","route":"POST /v1/query","status":200,"latencyMs":14583,"caller":"7cf0cfab"}
03:23:22.533 {"event":"query-accepted","queryId":"sc-query:v1:931a8fc6...3569","jobId":"sc-job:v1:a93f21f0...1266","requestId":"fee0fe2f-a49c-4730-baff-4d7ff6719ab4","traceId":"1-6b0a492a-18df8c1c5d7eb2bd1568a78d"}
03:23:47.533 {"event":"access","requestId":"fee0fe2f-a49c-4730-baff-4d7ff6719ab4","traceId":"1-6b0a492a-18df8c1c5d7eb2bd1568a78d","method":"POST","route":"POST /v1/query","status":202,"latencyMs":25037,"caller":"7cf0cfab"}
03:23:52.659 {"event":"access","requestId":"a5d58a48-b1c5-491e-8164-296e1ae50e5d","traceId":"1-6b0a4948-326a51e004e20ffc6fc33fbf","method":"GET","route":"GET /v1/jobs/{jobId}/result","status":200,"latencyMs":6,"caller":"7cf0cfab"}
```
- Smoke 1 also logged request 7a6003e3 at 03:21:15.375, a POST /v1/query 400 with latency 0 ms. That is another request (an invalid-JSON probe), not 43089b4a.
- Smoke 1's check 5 (idempotency replay) is request 3be0a7d1 at 03:21:33.198: 200 in 19 ms. Check 6 (invalid JSON) is request 3e9e7ede at 03:21:33.631: 400.
- Smoke 2's idempotency replay is b9e2ba08 at 03:23:53.671: 200 in 28 ms. Smoke 2's evidence read is 9b755f39 at 03:23:53.200: 200 in 5 ms. Its invalid-JSON probe is cfe808be at 03:23:54.140: 400.
- Full raw lines are in api-log-0320-0326.json in the scratch folder.
- Conclusion: the human's "no errors in the API log" is correct. A graph timeout that leads to an abstention is a normal 200 response in this design and is not logged. Only the QuerySession and EvidenceBundle tables hold the evidence.

## Q4. Neptune events and metrics
The cluster is scholarchain-course-graph. The instance is scholarchain-course-graph-1 (db.r6g.large, available). Window 2026-11-27T19:50Z to 2026-11-28T03:40Z.

Cluster events:
- 2026-11-27T20:03:07.955Z: "DB cluster stopped"
- 2026-11-28T03:20:02.648Z: "DB cluster started"

Instance events:
- 19:59:15.362Z: DB instance shutdown
- 20:02:27.376Z: DB instance stopped
- 03:10:09.996Z, 03:10:20.416Z, 03:10:30.709Z, 03:10:40.905Z: "Recovery of the DB instance has started" (four times, 10 s apart)
- 03:17:58.716Z: DB instance restarted
- 03:18:28.284Z: Recovery of the DB instance is complete
- 03:19:49.806Z: DB instance started
- 03:20:07.746Z: DB instance shutdown
- 03:20:15.043Z: DB instance restarted

No event is literally named "available". The instance was restarted twice. The second shutdown and restart at 03:20:07 to 03:20:15 is only 8 s long and is just before the cluster-started event at 03:20:02.648Z.

The events do not explain what triggered the 03:10 to 03:18 recovery. I did not find out.

CloudWatch, cluster dimension, 60 s, 03:15Z to 03:30Z (converted from -06:00):
- BufferCacheHitRatio (percent), the minutes that have data: 03:19 100.0, 03:20 0.0, 03:21 99.503, 03:22 98.308, 03:23 99.817, 03:24 99.998, 03:25 100.0, 03:26 100.0, 03:27 99.964. No data for 03:15 to 03:18.
- CPUUtilization (percent): 03:17 57.0, 03:18 67.3, 03:19 20.8, 03:20 27.2, 03:21 22.7, 03:22 31.2, 03:23 13.8, 03:24 21.0, 03:25 13.6, 03:26 13.4. The 03:17 and 03:18 values are the boot and recovery period.
- EngineUptime (s): 03:18 46, 03:19 106, 03:20 25, 03:21 85, 03:22 145, 03:23 205, and so on. The engine process restarted at about 03:20:00. So query A at 03:21:21 reached an engine only about 80 to 90 s old.
- OpenCypherRequestsPerSec (average): 03:21 0.033 (about 2 requests), 03:22 0.0, 03:23 0.317 (about 19), 03:24 0.0, 03:25 0.0, 03:26 0.033, 03:27 2.92.
- NumIndexReadsPerSec (average): 03:21 20.9, 03:22 21,997, 03:23 0.4, 03:24 22,170, 03:25 0.4, 03:26 0.4, 03:27 177,535. The big read minutes land one minute after the request-count minutes. It is unclear if that is a metric lag or a query that ran past the client timeout. Not confirmed.
- MainRequestQueuePendingRequests: 0 throughout. OpenCypherBoltOpenConnections: 0. StatusRequests: 0. FreeableMemory: about 6.9 GB falling to 6.4 GB.
- No Gremlin or openCypher request-latency metric exists in AWS/Neptune for this cluster. The nearest metrics are the rates above. Query latency exists only in the app's own bundles.

## Q5. Verdict: cold-start effect (probable), not a code defect. Undetermined on the mechanism.
Confirmed:
1. Request A abstained because its first graph read, the name lookup, hit the 10 s graph timeout. It took 10011 ms against a limit of 10000 ms.
2. The Neptune engine had restarted about 80 to 90 s before that read (EngineUptime 85 s).
3. Of 179 stored bundles with a resolve latency, A is the only one at or above 9 s. The median is 2593 ms, p90 3565 ms, p99 6014 ms. The previous maximum was 6014 ms, on 11-27 at 19:56Z, just before the stop.
4. The same question succeeded 2 min later. Request B's resolve took 3584 ms (about p90) and its retrieve took 6092 ms (the retrieve p90 is 3924 ms). So the engine was still slower than normal at 03:23.
5. BufferCacheHitRatio was 98.3% in the 03:22 minute, the lowest of the window and the minute with about 22k index reads per second. It was above 99.8% from 03:23. That is consistent with a cold cache but not proof. A cold cache after a restart is expected.

Hypotheses, not confirmed:
- The slowness is buffer-cache coldness plus first-query overhead. The orchestrator's hypothesis is plausible but not tested.
- I did not look at the query plan or the Neptune slow-query log. I did not try to reproduce.

Caution against calling it only a cold start: two other queries timed out later, at 03:26:40.852Z and 03:26:40.863Z, with retrieve 10001 and 10002 ms and INSUFFICIENT_EVIDENCE. This was 3 to 4 min after the warm query, about 6 min after the engine restart, and at the same time as the heavy read burst around 03:27 (177k index reads per second, 2.9 req/s). That is probably Experiment F-api load, which I did not verify. So graph timeouts also occur under concurrent load or heavier queries, not only on a cold cache. Both are the same design behaviour: timeout, abstention, 200.

Not a defect in the abstention path. It follows its design: a timeout gives an abstention, never an empty answer, with no retry and no breaker trip.

Hardening observations. These are not defects I confirmed, only routing candidates for the human:
- (a) The timeout and the abstention are not logged at WARN or counted in a metric. The only record is in DynamoDB. If wanted, the fix is a log line or counter in modules/rag (rag-engineer, around Resolver.scala:26-47 and Runtime.scala:298) or modules/services (service-engineer, QueryService.scala:405 area).
- (b) The smoke script has no warm-up, and it fails on any abstention. After a Neptune start it should run a throwaway warm-up query or retry check 3. That belongs to infra-engineer (scripts/smoke-test.sh:372-377). The human should decide whether to change it.
- (c) There is no stored degraded or cold-start flag.

If the human wants the cause confirmed rather than assumed, the test is to stop and start Neptune again and watch the first query. That is an AWS write run by the human, and not something I should trigger now.

## Timeline (UTC, 2026-11-27 and 2026-11-28)
- 19:59:15 Neptune instance shutdown begins.
- 20:02:27 Instance stopped.
- 20:03:07 Cluster stopped.
- 03:10:09 to 03:10:40 Four "Recovery of the DB instance has started" events, 10 s apart.
- 03:17:58 Instance restarted.
- 03:18:28 Recovery complete.
- 03:19:49 Instance started.
- 03:20:02 Cluster started.
- 03:20:07 Instance shutdown (second).
- 03:20:15 Instance restarted. EngineUptime about 25 s at 03:20, 85 s at 03:21.
- 03:21:14 to 03:21:17 Health and ready checks pass (api).
- 03:21:18.058 Request A accepted (job created).
- 03:21:21.339 Bundle for A is created; planner takes about 1.2 s.
- 03:21:21 to 03:21:31 Name resolution runs 10011 ms and times out.
- 03:21:32.596 The job is stored as SUCCEEDED with an abstention.
- 03:21:32.606 POST returns 200 after 14583 ms.
- 03:21:33 Smoke 1 checks 5 and 6 pass.
- 03:23:22.525 Request B job created.
- 03:23:47 POST returns 202 after 25 s; B finishes at 03:23:47.747 as VERIFIED, 8 claims.
- 03:23:52 GET result 200 (request a5d58a48). Smoke 2 passes 6/6.
- 03:26:40.852 and .863 Two other queries abstain with a 10001 and 10002 ms retrieve timeout.

## Data-integrity assessment
- No data was changed by this diagnosis. All AWS calls were reads.
- The failed request wrote only its own job, session and bundle rows (0 evidence items). The audit record is intact and has its own hash (`auditSha256` in the session row).
- The stored abstention is honest and the evidence chain is intact, so no unverified claim was ever returned.
- The smoke test's idempotency key `Idempotent-Replayed=true` is a separate path (check 5) and unaffected.

## Actions taken and proposed
- Taken: diagnosis only. No recovery needed. The API and Neptune are healthy now: the rerun passed 6/6, and the breakers were CLOSED throughout.
- Proposed: none that needs an AWS write.
- Optional human decisions: points (a) to (c) above, and whether to warm Neptune before the next smoke after a restart. That is a procedure change, not an AWS write.

## Follow-up owners (only if the human wants hardening)
- Timeout and abstention logging: rag-engineer (modules/rag) or service-engineer (modules/services).
- Smoke-test warm-up or check-3 retry: infra-engineer (scripts/smoke-test.sh).
- Incident record: not written, as instructed. If the human opens one, documentation of the cause, a follow-up owner and a preventive control (warm-up before smoke) belongs in docs/incidents/**.

---
Orchestrator notes (not part of the agent's report):
- Archived verbatim; only the harness's two-space indent was removed.
- Correction to decisions.md W2-R: in smoke-p15-w2-after-start-2, requestId a5d58a48 is the GET of the result; the
  query was fee0fe2f (202 after the 25 s sync wait, then VERIFIED with 8 claims).
- The scratch folder sits under the window-2 results folder, so archive-evidence.sh --experiments-dir would copy it.
  Step 5 of that script replaces every 12-digit account-shaped number with <account-id> and fails closed if one
  remains (scripts/archive-evidence.sh, step 5/7). Do not copy it by hand.
- F-api relevance: the two 03:26:40Z retrieve timeouts fall in F-api's window about 6.5 min after the engine restart.
  The F-api collection must separate graph-timeout abstentions (EvidenceBundle latencyMs at the 10 s limit) from
  task-stop effects before attributing any failed request to the stop.
- The four "Recovery of the DB instance has started" events from 03:10Z and the second 8 s restart at 03:20:07Z are
  unexplained. They are recorded, not diagnosed. Neptune instance hours restart with start-db-cluster (about 03:10Z),
  about 10 min before "available"; cost effect about $0.05, inside the cost-log range.
- Hardening points (a) to (c) are carried to the gate list for the human's decision after the window. A runtime
  procedure note follows now: after any Neptune start, a warm-up query comes before the smoke whose check 3 is judged.
