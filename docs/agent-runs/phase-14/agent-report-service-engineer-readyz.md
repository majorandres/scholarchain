STATUS: COMPLETE
OWNER: service-engineer
WORK ORDER: Phase 14 read-only question: will /readyz be 503 on the health-only smoke before the data load? Answered from source. I changed no file, ran no sbt and made no AWS call. The only commands were grep, sed and find, and none was blocked. Nothing was run against a live deployment, so every answer below comes from reading source.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: read-only grep, sed and find over modules/services, modules/rag, modules/storage, infra/terraform/modules/runtime_compute, scripts/smoke-test.sh, scripts/deploy.sh and project/docker/Dockerfile.
TEST RESULTS: not run (read-only).
VALIDATION RESULTS: infra-engineer's inference is confirmed from source. /readyz returns 503 on an empty graph.

All paths are under /home/majorandres/scholarchain. ServiceApp.scala means modules/services/src/main/scala/org/scholarchain/services/ServiceApp.scala. Findings:

1. Route groups.
- The api task command is only `["--store","aws"]` (infra/terraform/modules/runtime_compute/variables.tf:129). No `--groups` flag is passed, and no env var selects groups. I grepped the whole terraform tree for "groups" and found nothing relevant.
- ServiceMain.scala:77 defaults `--groups` to `Group.all.map(_.wire)`. `Group.all` is `List(Query, Evidence, Graph)` (Infra.scala:41). So the api runs Query, Evidence and Graph, and the Query group is included.
- The api task environment is set in runtime_compute/main.tf:32-40. It sets SCHOLARCHAIN_SERVICES_AUTH_MODE=gateway, the HTTP port and the sync timeout.
- /readyz is not shielded by the group choice. With Query running, `readiness()` runs the prompt, key and graph checks (ServiceApp.scala:195-200).

2. Readiness checks (ServiceApp.scala:194-204). There are four.
- Prompts: `promptProblems()` (:177-181) calls `Readiness.promptProblems`, which loads the five prompt files.
  - The prompt files are baked into the image at /app/prompts (project/docker/Dockerfile:11-16).
  - So this passes if the image contains them and the working directory finds `prompts`. I inferred this from the Dockerfile and did not check how `promptsRoot` is resolved at runtime.
- Keys: `Readiness.keyProblems(cfg, env)` runs unless a substitute model is in use.
  - Defaults are `llm.provider="anthropic"` and `embedding.provider="voyage"` (modules/core/src/main/resources/scholarchain-defaults.conf:92 and :118).
  - It therefore requires ANTHROPIC_API_KEY and VOYAGE_API_KEY to be set and non-empty in the task environment (modules/rag/.../Readiness.scala:41-52). Only presence is checked, never the value or a live call.
  - ECS injects both from Secrets Manager (`scholarchain/anthropic-api-key` and `scholarchain/voyage-api-key`; variables.tf:127, runtime_compute/main.tf:110-113).
  - They pass if both secrets exist with a non-empty value and the execution role can read them.
  - If a secret is missing or unreadable, the task fails to start. If a secret is set but empty, you get ANTHROPIC_KEY_MISSING or VOYAGE_KEY_MISSING.
  - Inference: SCHOLARCHAIN_LLM_PROVIDER and SCHOLARCHAIN_EMBEDDING_PROVIDER are not set in the api task environment, so the defaults apply. I did not read the common_environment input.
- Graph: `graphProblem()` (:165-175) calls `backends.reader.snapshots().nonEmpty`.
  - `snapshots()` is a Neptune openCypher query, not a DynamoDB or RunLedger read (modules/storage/.../CypherGraphReader.scala:160).
  - The query is `MATCH (s:DatasetSnapshot) RETURN s.runId, s.datasetSnapshot, s.graphVersion, s.metricVersion, s.exportVersion ORDER BY runId LIMIT 100` (CypherTemplates.scala:448-451).
  - On an empty Neptune the result has no rows, so `nonEmpty` is false. An exception, such as Neptune being unreachable, is also caught and treated as false (:169-170).
  - Either way it returns `ReadinessProblem("GRAPH_UNAVAILABLE", Nil)`. This is the check that fails.
  - Once it passes, it is cached in `graphChecked` and not repeated.
- Breakers: BREAKER_OPEN is reported for any required downstream whose circuit breaker is open. Required downstreams are Graph, Tables and Llm for Query (:184-189). A breaker could be open only after failures. The empty-DynamoDB case does not trip it, because no table read happens in readiness.
- DynamoDB tables are not read in readiness. Empty tables cause no readiness failure.

3. Health-only smoke before the load.
- /readyz returns 503 with body `{"status":"not_ready","reasons":[{"code":"GRAPH_UNAVAILABLE","subjects":[]}],requestId,traceId}` (ServiceApp.scala:285-301).
- /healthz returns 200 as a liveness check with no dependencies (:272-276). The invalid-JSON POST returns 400 INVALID_JSON with a trace ID. I did not trace the 400 path in the route code.
- scripts/smoke-test.sh:
  - Check 2 (readyz) records FAIL with `status=503 reason=<reasons json>` (:158-159).
  - Checks 1 and 6 should still PASS, and checks 3 to 5 are SKIP (:208-210).
  - `failures=1` leads to overall FAIL, `sc_fail "1 smoke check(s) failed"` (:235-236), and exit code 1 (header :39-40).
- scripts/deploy.sh:
  - On a non-zero smoke exit it sets `smoke_result="FAIL"` (:337).
  - It then writes the deploy record with status DEPLOYED-SMOKE-FAILED and calls `sc_fail ... "${EXIT_SMOKE_FAILED}"` (:345-347). That is exit code 5 ("deployed and stable, but the smoke test failed", header :53).
  - The deploy record is still written and the infrastructure stays deployed. The message suggests `scripts/rollback.sh`, which would be wrong here.
  - `--smoke-health-only` only skips checks 3 to 5. It does not skip /readyz.
- The deploy-health wait is not affected. The ECS container health check uses /healthz (variables.tf:130, main.tf:53), so the service becomes stable before the smoke runs.
- So the deploy will report exit 5 with every other check green, unless the data is loaded first or the smoke is changed.

4. What makes /readyz return 200 after the load.
- The load must create at least one `DatasetSnapshot` vertex in Neptune. The `load` with stores s3,dynamodb,neptune does this through the run guard in storage LoadService (LoadService.scala:336). I did not read the loader to confirm which load step writes the vertex.
- Then `snapshots().nonEmpty` is true, and the next /readyz call (the cache flips once) returns 200. No restart is needed. The `graphChecked` flag latches true and is never re-evaluated.
- All other conditions must also hold at that point:
  - both keys are present;
  - the prompt files load;
  - no breaker is open.
- The api's own Neptune IAM and network access must work. If it fails, `snapshots()` throws and the check returns GRAPH_UNAVAILABLE.
- A load that writes only S3 and DynamoDB leaves /readyz at 503.

ASSUMPTIONS:
- The api task environment sets no SCHOLARCHAIN_LLM_PROVIDER or SCHOLARCHAIN_EMBEDDING_PROVIDER override.
- Neptune and the Neptune endpoint env vars are wired into `common_environment`. I did not read that input.

RISKS:
- Running the deploy with `--smoke-health-only` before the load will exit 5 and write a DEPLOYED-SMOKE-FAILED record. The human may then treat it as a failed deploy, and the suggested rollback would be wrong. This is a script and expectation mismatch, not a service defect.
- A live check was not done. Neptune connectivity or IAM errors would produce the same GRAPH_UNAVAILABLE, so the reason code alone cannot tell "empty" from "unreachable".

MANUAL ACTION REQUIRED:
- Human: choose one of two options.
  - (a) Accept exit 5 and the DEPLOYED-SMOKE-FAILED record for this deploy, then run `scripts/smoke-test.sh --aws <api_endpoint> --health-only` again after the load and expect PASS.
  - (b) Route a change to infra-engineer, who owns scripts/**, so the health-only mode of smoke-test.sh treats a 503 whose only reason is GRAPH_UNAVAILABLE as an expected pass or warning before the load. That is not my path, and it needs a work order.
- I recommend no change to the service. A /readyz that returns 200 with no graph would break the readiness contract and its test (AuthHealthSpec.scala:446-455).

BLOCKED-ON OWNER: none for this question. Option (b) above would route to infra-engineer.
BLOCKED-ON EVIDENCE: none.
NEXT GATE: Human decision on option (a) or (b). After the load, re-run the health-only smoke.

Route table: not applicable to this read-only question. The relevant routes: GET /healthz returns 200; GET /readyz returns 200 or 503; POST /v1/query with invalid JSON returns 400 INVALID_JSON.

Timeout and retry policy: not changed or examined here. Only the smoke and readiness behavior was read.

---
Orchestrator notes (not part of the agent's report):
- This confirms infra-engineer's inference from source. The plan-10 deploy with `--smoke-health-only` will exit 5
  (DEPLOYED-SMOKE-FAILED), because /readyz returns 503 GRAPH_UNAVAILABLE on an empty Neptune. Checks 1 and 6 should
  pass. This is expected, and it is not a reason to roll back.
- Option (b), a script change, would mean a new commit. That invalidates the package record and needs a new plan. It
  is presented to the human, with (a) recommended, which follows the work order's sequence.
- A 503 after the load would be ambiguous: an empty graph and an unreachable Neptune give the same reason code. The
  loader's own result (exit code and DatasetSnapshot write) tells them apart.
