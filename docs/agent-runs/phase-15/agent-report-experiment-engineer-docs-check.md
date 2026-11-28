STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: Phase 15 pre-window-2 docs check, read-only. Compare window-2 code with docs-evidence-window2.md for points A (ECS stop), B (D's clean stop) and C (S3 Vectors listing). No file edits.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: Read of docs-evidence-window2.md, api-task-stop.sh, exp-f-api-task-stop.json, Llm.scala and Synthesis.scala. Read-only grep and sed on the repo (experiments, load-tests, modules/services, modules/rag, modules/storage, infra, project/docker/Dockerfile). `aws s3vectors list-vectors help` (local help, no AWS call). A python3 -I read of the stop-task request shape in a local botocore cache copy. One command with `aws ecs stop-task help` was BLOCKED by the guard (class A1, it matches the text "ecs stop-task"). One grep whose pattern contained the word "shutdown" was BLOCKED by the guard (class G1). I did not work around either block. I re-ran the greps without those words.
TEST RESULTS: not run (no sbt, by instruction)
VALIDATION RESULTS: findings per point below. Only items marked CONFIRMED were traced in code.
ASSUMPTIONS:
- I treated the botocore ECS model (`StopTaskRequest.task`) as the source for the CLI help text. The local help command itself was blocked.
- I assumed the Anthropic Java SDK's `AnthropicServiceException.statusCode()` carries the HTTP status for a 400. I read only our code, not the SDK source.
RISKS: see the per-point findings. The most important ones are A1 (ARNs in raw files) and A2 (a PENDING task can be chosen).
MANUAL ACTION REQUIRED: the human decides on the A1 and A2 changes (owner experiment-engineer, after the W1-K1 review closes). The B5 follow-up is optional.
BLOCKED-ON OWNER: none for this check. The proposed fixes are listed under each point with their owners.
BLOCKED-ON EVIDENCE: none
NEXT GATE: human decision on the A1, A2 and C text fixes. Then the window-2 live run, which settles the UNVERIFIABLE items.

Run record: no run. This was a static review. HEAD ce13354 plus the uncommitted W1-K1 working tree. I changed nothing.
Raw result locations: none
Observed measurements: none
Failed runs: none

=== A. ECS stop flow ===

A1. Task identifier: MISMATCH with the docs on the printed value (ECS may still accept the short ID). Two related privacy findings.
- Doc: `task` is "The full Amazon Resource Name (ARN) of the task." The local botocore model has the same text for `StopTaskRequest.task`, which is required. The CLI help is generated from that model. The `aws ecs stop-task help` command itself was blocked by the guard, so I did not read the help output directly. The official docs do not say a short task ID works here, so it is UNVERIFIABLE whether the short form is accepted.
- Code: api-task-stop.sh:227 and :232 pick and print the short ID. Line 236 passes `--task ${chosen}`. The same wording appears in the manifest at exp-f-api-task-stop.json:72.
- By contrast, the worker path passes a full ARN. failure-recovery.sh:92 uses `--task "${first}"`, and lib.sh:175 and :194 say `first` is the task ARN. That path already matches the doc.
- Proposed fix, owner experiment-engineer (runner and manifest text):
  - Keep printing the short ID, and have the block resolve the ARN inside the human's own terminal. For example: `--task "$(AWS_PROFILE=scholarchain-ro aws ecs list-tasks --region R --cluster C --service-name S --desired-status RUNNING --query "taskArns[?ends_with(@, '/<id>')]|[0]" --output text)"`. The ARN, with its account number, is then never printed to the screen, never written to a file and never entered in a recorded command text. Printing the full ARN from `list-tasks` would put the account number on screen, so I do not recommend it.
  - If the human prefers to paste the ARN, it must be shown only in their terminal. Never write it into events.jsonl, gate-printed or the block text.
- Privacy finding, same area: raw files record full ARNs, which contain the account number.
  - api-task-stop.sh:236 queries `taskArn` into the stop-task response. That file is copied into metrics/stop-task-response.json at :263 and archived.
  - api-task-stop.sh:353 labels `taskId: taskArn` in tasks-final.json, so the label is wrong and the value is a full ARN.
  - failure-recovery.sh:96 (stop-task.json), lib.sh:196 (task-launch.jsonl taskArn) and lib.sh:204 (the exp_ecs_describe query) also record ARNs.
  - Fix, owner experiment-engineer: use `taskId: split(taskArn, '/')[-1]` in the JMESPath of those queries, and drop `taskArn` from the output. Raw files already written stay immutable.
  - Note for the report writers: if these files are committed or quoted, the account number must be masked.

A2. PENDING tasks: PARTLY CONFIRMED, with one gap.
- The runner treats the replacement correctly as "first SEEN". It uses the doc-compatible `list-tasks --desired-status RUNNING` at api-task-stop.sh:164. The event at :296 says "first seen in list-tasks RUNNING (may be PENDING); running time is startedAt in tasks-final.json". The manifest says the same at lines 107 and 77. This matches the doc note that desired RUNNING includes tasks whose lastStatus is PENDING or PROVISIONING. The event is therefore not a claim that the replacement runs.
- Gap: `running_ids` (:163-166) has no lastStatus filter. At the gate, `chosen = gate_ids[0]` (:224-226) is the first ID sorted lexically. It could be a PENDING or PROVISIONING task, for example a leftover from a rollout. Stopping it would test nothing and would not match the "running api task" wording. The baseline set (:182) also holds PENDING tasks. The baseline `running >= 1` check uses runningCount, not the list.
- The recovery logic does not mistake the stopped task for the replacement, because the stopped ID is in the baseline set and also excluded at :292.
- Fix, owner experiment-engineer: pick the stopped task from `describe-tasks` with lastStatus == RUNNING, or refuse at the gate if a listed task is not RUNNING. Optionally record each sample's lastStatus so "replacement RUNNING" is observed and not inferred.
- UNVERIFIABLE from docs: the doc excerpt itself says the replacement start after StopTask is "not quoted for the StopTask case". The first live run is the evidence. The runner records `replacement-not-seen` if it does not happen.

A3. SIGTERM and shutdown: CONFIRMED that in-flight jobs are abandoned, neither drained nor finished. The manifest's expectation fits the code.
- Signal path:
  - project/docker/Dockerfile:20 uses the exec-form `ENTRYPOINT ["java", ... "-jar", "/app/app.jar"]`, so the JVM is PID 1 and receives SIGTERM. There is no STOPSIGNAL, so it defaults to SIGTERM.
  - `grep stopTimeout infra/terraform` found nothing, so the 30 s default applies (doc: "default 30-second timeout").
- Handler: ServiceMain.scala:148-151 adds a JVM hook that calls `running.server.stop()` and then counts down a latch. The hook does run on SIGTERM, but it is not a drain.
  - HttpLayer.scala:400-404 calls `server.stop(0)`, which means zero delay. It then calls `app.shutdown()` and `front.shutdownNow()`.
  - ServiceApp.scala:262-264 calls `timers.shutdownNow()` and stops each bulkhead.
  - HttpLayer.scala:284 `pool.shutdownNow()` interrupts running job threads and drops queued ones. The threads are daemon threads (:292).
- Result: new and open connections are cut at once, and running jobs are interrupted. QueryService.scala:445 and :468 write a failed state only for `NonFatal`, and Scala's NonFatal excludes InterruptedException. So an interrupted job is probably left QUEUED or RUNNING in the table. It then reads as FAILED JOB_ABANDONED after `staleAfterMs` = 300000 (scholarchain-defaults.conf:250, QueryService.scala:520). I did not trace the interrupt branch fully, so say "probably". The raw job-polls.tsv settles it.
- The JVM exits within about a second, far under 30 s. No SIGKILL is expected. The container exit code should be 143 in tasks-final.json `exitCodes`. This is a prediction to check live.
- Windows: the abandon wait is 360 s after the stop (api-task-stop.sh:110 and :321). A job's last update is at or before the stop, so abandonment is at or before stop+300 s, leaving at least 60 s of margin. The job poll runs every 20 s, so the observation time resolution is 20 s. The abandon wait fits.
- The recovery wait is 420 s. The loop at :288-316 breaks only when both the replacement is seen and readiness has returned. Ticks are one per 5 s. That is plausible for Fargate start-up, but the live run decides. Two points are UNVERIFIABLE from docs: how long task start-up takes, and whether the target group's deregistration delay keeps readiness at 200 for a while.
- The 150 s gate wait covers the human's action, and the load (240 s) outlasts it (:107). It does not need to cover replacement start. Recovery has its own 420 s window, bounded by the 1600 s loop deadline (:127-128).
- With desired 2 the other task keeps serving, so readiness may never fail. The 90 s grace branch at :307 handles that and records readinessLost false.

A4. `--reason "experiment F-api planned api task stop"`: CONFIRMED fine. It is 37 ASCII characters, and the double-quoted shell text has no special characters. The doc says the reason is optional and shows it in DescribeTasks, and it states no length or character limit in the excerpt. The worker reason "experiment F planned termination" is also fine. A server-side maximum length is UNVERIFIABLE from the docs, but both are short.

=== B. D's clean stop ===

B1. Spend-limit 400: CONFIRMED by code trace, with one SDK assumption.
- The doc says a 400 `invalid_request_error` is returned when usage reaches a spend limit you set. Our flow:
  - Llm.scala:147-148: `case e: AnthropicServiceException => Left(LlmFailure.Api(Some(e.statusCode()), ...))`. A 400 is not retried by the SDK. The retry list in the doc is 408, 409, 429 and 5xx.
  - Llm.scala:64-65: `describe` returns "model call failed (status 400)".
  - Types.scala:89-104: the wrapper turns the failure into `AbstentionSpec(ModelFailure, f.describe + " (stage <stage>)")`. Both the planner and synthesis go through it. SemanticStage.scala:105 handles an embedding failure separately, as a skipped stage.
  - load-client.sh:271-272 reads the regex `model call failed \(status N\)` from the abstention message, so the trailing " (stage ...)" does not matter. Line 285 sets `provider-status-N` for MODEL_FAILURE with N in 400, 401, 402, 403 or 429.
  - Conclusion: yes, the 400 becomes an abstention MODEL_FAILURE with "model call failed (status 400)", and the client counts it as `provider-status-400`. This relies on the SDK's exception carrying a 400 `statusCode()`. I assumed that and did not check the SDK source. A live or unit run settles it.
- Side effects:
  - After 5 failures (breaker threshold, Resilience.scala:261-274) the service answers 503 DEPENDENCY_UNAVAILABLE "the llm dependency is unavailable". The client maps that to `llm-dependency-unavailable` (:283-284), so either path stops the run.
  - Any other 400 (a malformed request, not a spend limit) is counted the same way. The label is "closest signal", and the client says so.

B2. Tier-cap 429: CONFIRMED low risk.
- Services build the client with `AnthropicOkHttpClient.builder().fromEnv()` (Llm.scala:169, Backends.scala:300-309), so the SDK default of 2 retries applies. `maxRetries(0)` exists only in the test seam `forBaseUrl` (:182).
- The tier cap has no `retry-after` and keeps failing, so the retries end quickly. The SDK uses a short exponential backoff, so I expect about 1-2 s of extra time. That is far below `llmTimeoutMs` 120000 and `syncTimeoutMs` 60000 (scholarchain-defaults.conf:245 and :249). I did not read the SDK's backoff code. Whether the time stays small is UNVERIFIABLE from docs, and the timing columns of the first live 429 settle it.
- The 429 therefore surfaces as MODEL_FAILURE (status 429), not as a timeout or a 504. The ramp-limit 429 also has a `retry-after`, which the SDK honours. The same code path records status 429 for it, so the run cannot tell the two 429s apart. See B5.

B3. Refusal: CONFIRMED NOT counted as a provider signal.
- A refusal is HTTP 200 with stop_reason "refusal", so `SdkLlm.complete` returns `Right(LlmReply(..., stopReason "refusal"))`.
- Synthesis.scala:154 returns `Left(List("reply: refusal"))`. Lines 133-140 then retry up to `maxStructuredRetries` and end with an abstention MODEL_FAILURE with the message "The model's answer could not be validated after N attempt(s)."
- That message has no "model call failed (status N)", so `prov_status` is empty and `signal` is empty (load-client.sh:276-286). The consecutive counter resets at :293. The planner stage's refusal handling was not traced separately. It goes through the same wrapper.
- In D's raw results it appears as `error_code MODEL_FAILURE` with empty `provider_status` and `provider_signal`. It is not recorded as a refusal. A refusal and a validation failure look the same, and the refusal's `stop_details` category is not kept anywhere. The retries also cost extra model calls per refused query.

B4. Mid-stream error after HTTP 200: NOT APPLICABLE. The code does not stream.
- Llm.scala:137 uses the non-streaming `client.messages().create(...)`. The grep for `createStreaming` and `.stream` found only `SemanticUnitReader.stream` (file reading, EmbedMain.scala:338).
- The doc's "error after 200 in a stream" case can't occur. Non-streaming errors arrive as the normal HTTP status.

B5. Doc facts that contradict code comments: MISMATCH of comment text only (no behaviour change needed for the stop).
- load-client.sh:46-47 says "The API cannot tell a spend or credit limit from another refused model call", and ":53" says it is "the closest signal, not proof". The docs now say that:
  - a limit you set returns a 400 whose message starts with "You have reached your specified API usage limits" (or "... workspace API usage limits"), and
  - the tier cap and the ramp limit return a 429 with `error.details.error_code` `enforced_spend_limit_reached` or `ramp_limit_exceeded`.
- So the types are distinguishable. The comment (and any manifest text repeating it) should say so, owner experiment-engineer (load-tests/** and manifests).
- Proposed follow-up only, owner rag-engineer (Llm.scala, Types.scala; `LlmFailure.Api` would need a new field). The runtime could record a small allowlisted enum without storing the message:
  - for a 429, read `error.details.error_code` through the SDK exception body and keep only the enum value (enforced_spend_limit_reached, ramp_limit_exceeded, other);
  - for a 400, keep a boolean "message starts with the documented prefix".
  - `describe` would then add that token, for example "model call failed (status 400, spend-limit)", and load-client would match it. This keeps "no message text stored". It touches production code, so it is out of scope for window 2 and for me.
- Whether the Java SDK exposes the body and `details` is UNVERIFIABLE from the docs fetched.
- Comment lists 402 `billing_error`. That matches the doc. 529 and 500 are intentionally not counted.

=== C. S3 Vectors visibility listing ===

- Code: there is NO collector code for the listing, only manifest text (exp-e-retrieval-modes.json:57, `questionVisibility`). S3VectorsBackend.scala has `getVectors`, `putVectors`, `query` and an index check, but no `listVectors`. `grep` for list-vectors, ListVectors and s3vectors in experiments/, load-tests/ and scripts/ found only scripts/plan.sh (a Terraform resource name pattern, not an operation).
- The manifest says "S3 Vectors list-vectors with metadata, key pattern documentType:entityId:window". The operations it needs, per the doc:
  - `s3vectors:ListVectors` plus `s3vectors:GetVectors` on the index, because metadata is returned. Without GetVectors the call fails with 403.
  - `ListIndexes` and `GetIndex` to find the index (`ListVectorBuckets` only if the bucket must be found).
  - Maybe KMS rights if the bucket uses a customer key (not in the excerpts).
- The manifest text does not name `GetVectors`, pagination or the page limits. Proposed fix, owner experiment-engineer: add them to `questionVisibility`.
- Local CLI flags (from `aws s3vectors list-vectors help`):
  - `--vector-bucket-name`, `--index-name` (or `--index-arn`)
  - `--return-metadata` (default false), `--return-data` (default false, leave it off to keep pages small)
  - `--segment-count` (1-16) and `--segment-index` (0-15; both must be given together)
  - pagination `--starting-token`, `--page-size` (maps to maxResults, doc max 1000, default 500), `--max-items`, `--no-paginate`.
  - There is no `--max-results` or `--next-token` flag in the CLI. The CLI's paginator follows `nextToken` itself, which covers the 1 MB early page cutoff. Do not use `--no-paginate` unless the loop is handled by hand. If `--max-items` is set, the output carries a resume token for `--starting-token`.
  - There is no server-side filter on runId. The filtering by B's runId has to be done client-side on the returned metadata, for example with jq.
- UNVERIFIABLE from docs: whether `scholarchain-ro` has `ListVectors`, `GetVectors`, `ListIndexes` and `GetIndex`. The policy for that profile is not in the repo's Terraform (grep found only the runtime role policies, iam/main.tf:186, :250 and :390). A live read-only `aws s3vectors list-vectors --return-metadata` before E (the manifest's "CHECK BEFORE E") settles it. The manifest already gives the fallback: the human runs it with the admin profile, or the report states that visibility was not checked.

---
Orchestrator notes (not part of the agent's report):
- C's last point is settled by agent-report-deploy-engineer-ro-s3vectors.md: scholarchain-ro has s3vectors Get*/List*
  inline (simulation allowed; live listing with --return-metadata rc 0), and the bucket is SSE-S3.
- CLI flag check by the orchestrator: `aws s3vectors list-vectors help` lists --starting-token, --page-size and
  --max-items and no --max-results (help lines 56-58). deploy-engineer reported running `list-vectors --max-results 2`
  with rc 0; that conflicts with the help text and is UNVERIFIED (the human's read-only listing, with --max-items,
  settles the with-metadata result on a populated index). The command given to the human earlier used --max-results and
  is corrected in the orchestrator's next message.
- Index names have a `-v1` suffix (paper-abstract-v1 etc.); the window-2 commands must use them.
- Routing: A1, A2, B5 (comment text) and C (manifest text) as one experiment-engineer change set after the W1-K1
  commit (lib.sh overlaps W1-K1's files; the W1-K1 commit must stay W1-K1 only). B5's runtime enum is a Phase 17
  suggestion for rag-engineer (the human's call). W1-K1 finding 3 goes to experiment-engineer now.
