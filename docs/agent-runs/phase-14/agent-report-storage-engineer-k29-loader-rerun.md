STATUS: COMPLETE
OWNER: storage-engineer
WORK ORDER: Phase 14, decision K29. Read-only question on how the loader treats a rerun after the Neptune vertices stage FAILED with no load ID.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: grep, sed and Read on modules/storage/** and modules/core/src/main/resources/*.conf. No sbt, no AWS calls, no secrets read.
TEST RESULTS: not run (read-only)
VALIDATION RESULTS: Answers below come from reading the code. Nothing was executed. Paths are relative to /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/ unless a full path is given.

ANSWERS

1. Rerun behaviour
- LoadMain only parses the arguments. `load` builds `LoadOptions` (LoadMain.scala:152-174) and calls `LoadService.load` (LoadService.scala:220).
- The manifest is re-read and re-verified first (LoadService.scala:227-242). The S3 stage runs first (248). Then artifacts and entity links (249-252). Then neptune (253), and only if `--stores` includes the store and no earlier stage failed or was refused (`stop`, 244).
- Each stage goes through `resolve` (596-610). Only the LATEST attempt of a stage decides:
  - A SUCCEEDED latest attempt gives SkipStage. The stage reports SKIPPED, "already SUCCEEDED in the RunLedger", and writes nothing (641-647; the Neptune path is 1007-1013).
  - A FAILED or RUNNING latest attempt without `--reload` gives RefuseStage: "the latest attempt is <stage> FAILED; run with --reload to redo it" (604-608). It is REFUSED, not retried, and the exit code is 1.
- So a plain `load` skips S3 and DynamoDB, which are LOADED. It then REFUSES `load#neptune#vertices` because its latest attempt is FAILED. Edges are not attempted, because they run only after vertices reach LOADED or SKIPPED (1059-1064). The run therefore exits 1 and fixes nothing. You need `--reload`.
- What `--reload` does (`resolve`, 602): it ignores SUCCEEDED and runs every selected stage as a new ledger attempt, named `<base>#attempt<N+1>` (`LedgerStages.attempt`, DynamoPorts.scala:~121).
  - With `--stores s3,dynamodb,neptune --reload`, S3 evidence, ArtifactRegistry and EntityLinkCache are redone too.
  - Nothing is deleted or overwritten. Earlier ledger records stay, and the new records are created with `attribute_not_exists`. The S3 writes are create-only and the same content gives Unchanged. The Artifact and EntityLink writes are conditional puts that are idempotent, and different content gives Conflict, never overwrite (LoadService.scala:719, 732, 954-976; DynamoPorts.scala:589, 759). It is safe but wasteful. The EntityLinkCache redo can be large (~888k mention assignments are noted at Items.scala:68).
  - It is idempotent in effect. The `load#run#attemptN` record grows by one per invocation (261).
- Does `--stores neptune` work and skip the others? Yes. Each store block is gated on `opts.stores.contains(...)` (248-253), so S3 and DynamoDB are not touched.
- A neptune-only rerun needs `--reload`, for the reason above. Without it, it refuses.
- With `--reload` and neptune only:
  - The vertices stage is `load#neptune#vertices#attempt2`.
  - The edges stage is the plain base name `load#neptune#edges`. There is no earlier record, so `resolve` returns RunStage(base) (599).
  - The verify stage is also new.

2. Where the state lives
- It is in the RunLedger DynamoDB table. The keys are `run_id` HASH and `stage` RANGE (DynamoPorts.scala:37 comment, via TableSchemas.RunLedger). The items are `(runId, "load#neptune#vertices")`, `(runId, "load#neptune#vertices#attempt2")`, and so on.
- `start` is a conditional put with `attribute_not_exists` (DynamoPorts.scala:216-237). `finish` and `annotate` are conditional on `status = RUNNING`.
- The FAILED item does not block a rerun through a conditional write. A reload uses a new stage name, so the put cannot collide, and the old item is not touched.
- The FAILED item blocks only through `resolve`, when `--reload` is absent (see 1).
- There is one more refusal path. `LedgerStart.refusal` (DynamoPorts.scala:~100-112) refuses if the new stage name already exists and is not RUNNING with this process's owner ID. That does not apply to a fresh attempt name.

3. What the failed attempt left in Neptune
- In our own state, the failed attempt left only the FAILED ledger record. The ledger stage is created BEFORE `StartLoaderJob` (NeptuneLoading.scala:167-168, 215). The failure branch closes it FAILED with `loadId=None` (226-228) and the message "StartLoaderJob failed: <msg>".
- On the Neptune side, a job may exist.
  - The failure was a client read timeout, not a rejection. `startLoad` (aws/NeptuneAdapters.scala:169-170) retries only throttling (`AwsErrors.isThrottling`). The code comment says a timeout or IO error is returned to the caller "because the job may have started" (132-133).
  - TCP and TLS connected, and the server did not answer in time. It is plausible that Neptune accepted the request and created or queued a job that is now stuck or failed. That would be consistent with the missing S3 egress. This is a hypothesis, not observed.
- The loader does not detect or dedupe such a job.
  - `reloadBlock` (NeptuneLoading.scala:137-165) explicitly returns None for a latest attempt that is FAILED with no load ID: "a FAILED one with no load ID (the start itself failed), never block" (135-136).
  - It never calls list-loader-jobs. Only a RUNNING attempt with no load ID is blocked, and `--confirm-no-neptune-job` lifts that block.
  - So a `--reload` will start a new job even if an orphan exists.
- Request flags passed (aws/NeptuneAdapters.scala:142-157): `format=csv`, `mode=AUTO`, `failOnError=true`, `updateSingleCardinalityProperties=true`, `queueRequest=true`, `parallelism` from config (default MEDIUM), and `s3BucketRegion` and `iamRoleArn` from config.
- Effect of a duplicate job:
  - With `queueRequest=true` the second job queues behind any running one. It does not run concurrently.
  - The bulk load is an upsert by `~id`. The loader's own doc says "loading the same CSV again changes nothing" (NeptuneLoading.scala:93-95). The vertex and edge IDs match the Spark output IDs.
  - A duplicate therefore does no harm to the data. It only costs time. I did not check the Neptune doc for the upsert semantics, so that part is the loader author's claim and unverified.
- I recommend the human run the read-only `aws neptunedata list-loader-jobs --profile scholarchain-ro` first. This is advisory, because the code has no such check. A queued or in-progress orphan would run before the new job. A LOAD_FAILED or already-finished one is irrelevant.
- The run guard (`runner.guard`, NeptuneLoading.scala:114-122, LoadService.scala:1033-1036) reads DatasetSnapshot `runId` values from Neptune before loading. It refuses if a different run is present. Empty or same-run passes. This needs the loader to reach Neptune for openCypher, which it did on the first attempt.

4. The StartLoaderJob read timeout
- The loader sets no explicit timeout. `AwsClients.neptuneData(s.region, s.neptuneEndpoint, s.neptunePort)` is called with no `callTimeoutMs` (LoadMain.scala:270). So `overrides(None)` sets only `doNotRetry()` (aws/AwsClients.scala:34-42, 73-85).
- "Read timed out" is therefore the HTTP client default of `UrlConnectionHttpClient` (AwsClients.scala:83). The SDK default is, from my memory of the SDK, 30 s socket timeout. That figure is UNVERIFIED here.
- It is NOT a config or env value. Changing it needs a code change. That change would be a storage-engineer task: add an optional timeout for the load client, and pass it from config. It would also need a core config contract from domain-engineer.
- The `graphTimeoutMs` value (`rag.limits.graphTimeoutMs`) applies only to the openCypher reader client (LoadMain.scala:277), not to StartLoaderJob.
- Normally the call returns a load ID immediately, so 30 s is fine once Neptune can read S3.

5. Edges, waiting and bounds
- Edges run only after vertices are LOADED or SKIPPED (LoadService.scala:1057-1064). Verify runs only after edges are LOADED or SKIPPED.
- In `runJob`, the loop (NeptuneLoading.scala:239-253) does this:
  - It polls `GetLoaderJobStatus` and sleeps `pollIntervalSeconds` between polls.
  - It stops on Succeeded or Failed.
  - It stops on a status-call error (a Left).
  - It stops when `waited >= timeoutSeconds`.
- Bounds: `loadTimeoutSeconds` is 3600 and `pollIntervalSeconds` is 10 (core/src/main/resources/scholarchain-defaults.conf:40). The environment overrides are `SCHOLARCHAIN_NEPTUNE_LOAD_TIMEOUT_SECONDS` and `SCHOLARCHAIN_NEPTUNE_POLL_INTERVAL_SECONDS` (scholarchain.conf:42-43). The bound is per job, so vertices get up to 3600 s and edges get up to 3600 s separately.
- On a timeout the job is NOT cancelled. The stage is FAILED with the load ID, and Neptune may still finish it (295-304). A later `--reload` is then refused while Neptune reports that job queued or in progress (`reloadBlock`, 139-155).
- Each `GetLoaderJobStatus` call uses the same client with no call timeout, and a status error is not retried unless transient (`AwsErrors.isTransient`).
- Will 3600 s cut the load short? I cannot say. Loader throughput on a db.t4g.medium (873 MB of CSV total) is not documented in the repo, so this is unverified.
  - 733 MB of edge CSV on a t4g.medium could plausibly take a long time, possibly more than an hour. The cost depends on the number of properties and the instance. I have no measurement.
  - A timeout is not data loss. The Neptune job continues. But the ledger stage goes FAILED with a load ID, and `--reload` is then refused until Neptune says the job is done (and a status error also blocks, fail closed).
  - If the human fears a timeout, set `SCHOLARCHAIN_NEPTUNE_LOAD_TIMEOUT_SECONDS` higher on the ECS task for the edges run, for example 14400. The value must be >= the poll interval (Configuration.scala:1039). The ECS task's own stop timeout and the task definition are infra-engineer's.

6. Recommended override
- Use: `["load","--manifest",$m,"--stores","neptune","--reload"]`.
  - This is the `--stores neptune` form with `--reload` added. It is not in your list as written, but your second option fails without `--reload`.
  - Reason: S3 and DynamoDB are already LOADED and need no rerun. A plain `load` refuses the FAILED vertices stage (exit 1). `--reload` with `--stores neptune` starts a new vertices attempt, then edges, then verify, and re-does nothing else.
- Do not use `--stores s3,dynamodb,neptune` without `--reload`. It skips S3 and DynamoDB and refuses vertices.
- Do not use `--stores s3,dynamodb,neptune --reload`. It works and is idempotent, but it redoes S3 and DynamoDB for no gain.
- Do not pass `--confirm-no-neptune-job`. It applies only to a RUNNING attempt with no load ID. Your attempt is FAILED, which never blocks (NeptuneLoading.scala:156, 164).
- Before the rerun, check `list-loader-jobs` read-only for an orphan job, as in point 3 (optional).
- The task also needs the same environment as before (`SCHOLARCHAIN_*`). Without it the exit code is 2 (configuration, LoadMain.scala:207).

7. Exit codes and log lines
- Exit codes:
  - 0: every stage LOADED or SKIPPED (LoadService.scala:84-86).
  - 1: any stage FAILED or REFUSED, or any other uncaught `NonFatal` exception, printed as `failed: <Class>: <msg>` (LoadMain.scala:197-199). This includes a Neptune read failure in the run guard.
  - 2: bad arguments or unknown command (190), `MalformedItem` including a configuration error (191-193), or a number-format error (194-196). A manifest that fails the file check is returned as a REFUSED stage named `manifest`, so that case is exit 1, not 2.
- Log lines. Each stage is printed by `describe` as `<stage>: <STATUS> - <message> k=v ...` (LoadService.scala:545-548). With the stage names from the recommended reload they are:
  - `manifest ok: run <runId>; <n> files checked`
  - `load#neptune#vertices#attempt2: LOADED - load <loadId> totalRecords=<n>`
  - `load#neptune#edges: LOADED - load <loadId> totalRecords=<n>`
  - `verification: counts a/b equal, edges sampled N, checked N, failures 0 (seed ...)`
  - `load#neptune#verify: LOADED ... edgesChecked=... edgesSampled=... failures=0 labelsChecked=...`
  - `load#run#attemptN` is recorded with the counts (no line is printed on success; only a failure to record it adds a FAILED line).
- Failure signs:
  - `...: FAILED - StartLoaderJob failed: ...` means the start call failed again.
  - `...: FAILED - timed out after N s in state ...; load <id> may still be running` means the bounded wait ran out.
  - `...: REFUSED - the latest attempt is ... FAILED; run with --reload ...` means `--reload` was missing.
  - `...: REFUSED - the files under export/neptune/vertices/ are not the manifest's files, so no load job was started` means the S3 prefix does not match the manifest. This check runs before each StartLoaderJob (1019-1020, 1069-1115).
  - `REFUSED - the graph already holds run X ...` is the run guard.
- Which line confirms LOADED: the stage status comes from Neptune's `LOAD_COMPLETED` with 0 parse, datatype and insert errors (`LoaderStatusDecoder`, NeptuneLoading.scala:70-73). Any error count fails the stage.
- `LoaderStatusDecoder` status names are marked UNVERIFIED in its own docstring (NeptuneLoading.scala:6-11). An unknown status fails closed.

ASSUMPTIONS:
- The failed first attempt is recorded as `load#neptune#vertices` FAILED with no `loadId` attribute, exactly as the branch at NeptuneLoading.scala:226-228 produces.
- The task environment of the rerun matches the first run.

RISKS:
- An orphan Neptune job could exist from the timed-out call. The loader neither detects nor dedupes it. It is harmless for the data, since the load is an upsert, but it could delay the new job through queueRequest.
- The 30 s default read timeout for StartLoaderJob is unverified and not configurable without a code change. Rerunning is likely to succeed only if S3 egress now works.
- The edge load (733 MB on a db.t4g.medium) may exceed the 3600 s default wait. A timeout leaves the ledger FAILED with a load ID, and `--reload` is then refused until Neptune finishes or reports the job as finished.
- The Neptune loader status strings and upsert semantics are the author's knowledge, not verified against AWS documentation in this review.

MANUAL ACTION REQUIRED: The human runs the ECS task after the Terraform egress fix applies. Optionally, run `aws neptunedata list-loader-jobs --profile scholarchain-ro` first. Consider raising `SCHOLARCHAIN_NEPTUNE_LOAD_TIMEOUT_SECONDS` on the task (infra-engineer owns the task definition).
BLOCKED-ON OWNER: none for the question. If the human wants a configurable StartLoaderJob timeout, that would be storage-engineer (adapter) plus domain-engineer (core config contract), through the orchestrator.
BLOCKED-ON EVIDENCE: none
NEXT GATE: The human runs the ECS rerun with the overrides in point 6 and checks the exit code and log lines in point 7.

---
Orchestrator notes (not part of the agent's report):
- The rerun must use `--reload`. A plain `load` refuses the FAILED vertices stage (exit 1). The recommended override is
  `["load","--manifest",$m,"--stores","neptune","--reload"]`, which leaves the LOADED S3 and DynamoDB stages alone.
- The edge wait limit is 3600 s per job by default. The override is the container environment variable
  `SCHOLARCHAIN_NEPTUNE_LOAD_TIMEOUT_SECONDS`, which the human's run-task `containerOverrides` can set without a Terraform
  change. The orchestrator recommends 10800 for the rerun.
- The suggested `aws neptunedata list-loader-jobs` check is not feasible from the human's shell. The Neptune endpoint
  is in private subnets, and the call needs `--endpoint-url` to the cluster. It is also unnecessary: an orphan job is
  harmless, because the load is an upsert and `queueRequest=true` queues a new job behind it. It is dropped.
