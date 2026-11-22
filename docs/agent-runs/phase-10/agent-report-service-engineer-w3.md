STATUS: COMPLETE
OWNER: service-engineer
WORK ORDER: Phase 10, wave 3, local smoke run (docs/agent-runs/phase-10/prompt.md, "Wave 3", second bullet)
FILES CREATED: none under src. Outputs only, listed under OUTPUTS.
FILES MODIFIED: none
COMMANDS RUN (observed):
- Read the wave-2 report and the last line of modules/services/target/p10-w2-services-cp.log.
- `java -cp <that classpath> org.scholarchain.services.ServiceMain --store fixture`, in the background (PID 4177531). It used the wave-2 placeholder `SCHOLARCHAIN_*` values and bound 127.0.0.1:18080 with auth local. Server stdout and stderr went to the p10-w3 server log.
- `curl -si` to 127.0.0.1:18080 only, for the 9 steps. The request body for step 3 was the Phase 9 recording question, "Who are Alice Archer's direct coauthors?". It was sent with constraints `operations: ["DIRECT_COAUTHORS"]`, as in the contract example, and `Idempotency-Key: w3-smoke-key-1`.
- `python3 -I` on a scratchpad script that only reads the saved step-3 file, to count claims.
- `kill 4177531`, then `ps -eo pid,args | grep '[S]erviceMain'` showed no process.
- No sbt, no AWS call, no Anthropic or Voyage call, no key read, no source change.
- The guard blocked two of my commands, and I did not work around either one. The first used a relative redirect target after a `cd` (W4). The second used `$D` in a redirect target (W4). I reran each with literal absolute paths. The server stayed running throughout.
TEST RESULTS (status line, X-Request-Id, X-Trace-Id per step):
1. GET /healthz: 200 OK. Request 32d65030-f5fd-4f61-9fbd-e716edbb7376, trace 1a3c33d3d5b94a2a8a336910195d2b81. Body `{"status":"alive",...}` with both IDs.
2. GET /readyz: 200 OK. Request b8028852-522d-4f99-a8da-cf57397241e9, trace b0b6787408bb411ab36779039ddc945a. Body `{"status":"ready",...}`.
3. POST /v1/query (sync): 200 OK. Request c125c992-d221-4cbf-b209-62a685b801b2, trace 68a24b2df83942069da598b5d80c5c11. state SUCCEEDED, queryId sc-query:v1:fa99e960041cc90bac4c29452a549c152eaa9b1547671bc3c748df36bc3d8255. answerStatus VERIFIED, 9 claims, 7 VERIFIED, 2 UNSUPPORTED. The 2 UNSUPPORTED claims are both TEAM_SIZE (works dblp:conf/t/W01 and W02). Observation, not a defect I can judge: answerStatus is VERIFIED while 2 claims are UNSUPPORTED, and answerText carries a "Model notes (not verified against the evidence)" tail. That is rag's labelling and I did not change it.
4. GET /v1/evidence/sc-evidence%3Av1%3A0f5512973437dc4c0765ba36e1614d2e055df39d35baa1bdf9068f238d679365: 200 OK. Request 55714c4b-6cf1-436e-9477-882a6752cf45, trace 457e26be726b416bacc83c440cbda5db. evidenceId sc-evidence:v1:0f5512973437dc4c0765ba36e1614d2e055df39d35baa1bdf9068f238d679365 (evidenceType IDENTITY, cited by a VERIFIED IDENTITY claim). contentHash sha256:eed8755beea3d1fe731c0f2cec57003f94be26e4e6ce0683d2728e345b3f0675.
5. GET /v1/explain/sc-query%3Av1%3Afa99e960...d8255: 200 OK. Request 34df58d9-fda3-4e01-a50d-8799e0fe183e, trace f140d879d912441d816573f95a17ee55. It returns the audit record (rag-audit@1), the plans and the run versions.
6. POST /v1/query, replay with the same key and body: 200 OK with `Idempotent-replayed: true`. Request 5b520c17-c092-452a-97e8-3e190018d477, trace 10360a32d419477a92ce49360f32d4d3. The queryId is the same as step 3, and the content length is 8373 in both. The step-3 response was not a replay, so it had no such header.
7. GET /v1/evidence/sc-evidence%3Av1%3A (64 zeros): 404 Not Found. Request 9fe4edf0-429f-4760-8419-8a2686328ecd, trace 7dc10b8a8fc24ca8916448289479ebc1. Body `{"error":{"code":"NOT_FOUND","message":"no such evidence","requestId":"9fe4edf0-...","traceId":"7dc10b8a...","retryable":false}}`. Both IDs match the headers.
8. POST /v1/query with body `{not json`: 400 Bad Request. Request b01f1f4d-4891-4633-b27c-0d6364fd349b, trace 4441188c64c640ca96dbd84cf9c2d01a. Body error code INVALID_JSON, with both IDs matching the headers.
9. GET /metrics: 200 OK. Request cef35e28-0556-446a-bdcb-946c43ce0f98, trace 5336bec03d4844b88b60cbe8d8d29469. It shows /healthz 1, /readyz 1, evidence 200 and 404 at 1 each, explain 1, POST /v1/query 200 at 2 and 400 at 1. Jobs: SUCCEEDED 1, FAILED 0. All four breakers (graph, vectors, tables, llm) are CLOSED. The executors are idle.
- Server stop: `kill 4177531` was my own PID. Afterwards `ps` shows no ServiceMain process.
- Server log: 11 lines, with 0 WARN and 0 ERROR lines (grep count 0). It holds the startup line "listening on 127.0.0.1:18080 store=fixture groups=evidence,graph,query auth=local", then "ready", then the JSON access lines.
VALIDATION RESULTS: all 9 steps behaved as the work order expected. No defect found. The sbt check was not run, by instruction (outputs only).
OUTPUTS (all under /home/majorandres/scholarchain/modules/services/target/):
- p10-w3-smoke-server.log
- p10-w3-smoke-healthz.txt (step 1)
- p10-w3-smoke-readyz.txt (step 2)
- p10-w3-smoke-query.txt (step 3)
- p10-w3-smoke-evidence.txt (step 4)
- p10-w3-smoke-explain.txt (step 5)
- p10-w3-smoke-replay.txt (step 6)
- p10-w3-smoke-notfound.txt (step 7)
- p10-w3-smoke-invalidjson.txt (step 8)
- p10-w3-smoke-metrics.txt (step 9)
Each response file holds the full `curl -si` output. The request body is in the scratchpad at /tmp/claude-1001/-home-majorandres-scholarchain/9ff46291-f2a0-4b76-b1ba-297a95d67d96/scratchpad/q.json and is not a deliverable.
ASSUMPTIONS: the query body follows modules/services/src/test/resources/contracts/query-sync.request.json. The probe in step 7 is a well-formed evidence ID made of 64 zeros after the `sc-evidence:v1:` prefix.
RISKS: the wave-2 risks still stand and are unchanged. The fixture store was exercised, not AWS. A queryId from this run differs from the wave-2 run (fa99e960... against ebcf70e2...), so the queryId depends on the run, as expected.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: orchestrator review of the saved smoke outputs, then test-engineer or code-reviewer per the phase-10 work order.

Route table (observed in this smoke only):
- GET /healthz: 200
- GET /readyz: 200
- POST /v1/query: 200 (sync), 200 with `Idempotent-Replayed: true` (replay), 400 INVALID_JSON
- GET /v1/evidence/{evidenceId}: 200, 404 NOT_FOUND
- GET /v1/explain/{queryId}: 200
- GET /metrics: 200
The full route table and status-code mapping are in the wave-2 report. This wave did not change them.

Timeout and retry policy: not exercised in this run. See the wave-2 report. No timeout, retry or breaker event occurred, and every breaker was CLOSED at the end.
