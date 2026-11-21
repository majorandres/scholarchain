STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 7 wave 4. Review the whole Phase 7 change against HEAD 88d0b83 (docs/agent-runs/phase-07/prompt.md L1 to L16, the spec gate, and the items carried from the Phase 6 gate), then return a verdict with verified findings.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). I used Read, Grep and Glob only.
TEST RESULTS: These are the reported results. I did not observe any of them.
- Wave 0, 1 and 2 gates: `sbt check` green, per orchestrator-notes.md and logs/w0-check.log, w1-check.log and w2-check.log.
- Wave 3: plan and two `load --fake` runs. I checked logs/w3-load-1.log and w3-load-2.log, and they match the report: load 1 has every stage LOADED and verification 14/14 labels plus 200/200 edges; load 2 has every stage SKIPPED.
- Wave 4: logs/phase-07-validation.log is incomplete when I read it. It ends at line 1835, partway through the test pass, with no final `[success]`, no "Test marker updated" and no `git status --short`. So no wave-4 `sbt check` pass is shown (finding 10).
VALIDATION RESULTS: Everything I checked by reading files is listed under "Gate checklist" below.
ASSUMPTIONS:
- On AWS the Spark run root is `s3://<graph bucket>/graph/run=<seg>/`. This comes from the default prefix `storage.prefixes.graph = "graph/"`, storage-engineer's wave-2 assumptions, and its own human-run command 3.
- The real load runs with the ECS loader task role, as the wave-2 report says.
- The orchestrator's statement that nothing under modules/entity-resolution/** or infra/terraform/** changed is taken as reported. I did not run git.
RISKS:
- Open items that the agents marked unverified and I could not settle: whether the Neptune loader keeps `;` inside a plain `String` edge column, `Bool` as a type name, empty cells, the loader status strings, `LIMIT $limit` and the variable-length path template on Neptune, `GetVectors` on absent keys, the S3 Vectors filter operators, and the fast-reset API.
- Process deviations the orchestrator already recorded: dataset-engineer used a bulk `sed` (against the Write/Edit rule), build-engineer left a wait loop running, and spark-engineer called a log "final green" while sbt was still running. None changes code correctness.
- The legacy Phase 6 `neptune/` CSV with `String[]` columns is still written by job 11. It is not loadable, because LoadManifest requires `export/`.
MANUAL ACTION REQUIRED: Two human decisions. (a) Finding 3: should the loader write evidence and reject objects at all, or should the loader role's IAM be widened? (b) Finding 4: the held Terraform environment-variable rename.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Route findings 1, 2 and 5 to 9 to storage-engineer, finding 3 to the human and then infra-engineer or storage-engineer, finding 4 to the human and then infra-engineer, and finding 10 to the orchestrator. Then a wave-4 `sbt check` whose log is complete, and a re-review.

VERDICT: REQUEST_CHANGES

Three major findings stand, all verified. None of them corrupts data: each one either fails closed or hides a state. But each one breaks the documented AWS load path, or reports a failed state as success.

FINDINGS (ranked, most severe first)

1. **MAJOR. The S3 run-manifest write conflict is ignored.**
   - **File:line:** modules/storage/src/main/scala/org/scholarchain/storage/LoadService.scala:360-363 and ObjectStore.scala:201-207.
   - **Failing input:** a real AWS load with `--manifest s3://<graph>/graph/run=<seg>/load-manifest.json`. `RunObjectWriter.writeManifest` writes `graph/run=<seg>/run-manifest.json` in the graph bucket. That is the same key as Spark's own Phase 6 run manifest (Pipeline.scala:325 writes `root + "/run-manifest.json"`, and the r4 root holds it). `putIfAbsent` returns 412, then `Conflict`, and that is wrapped in `Right`. LoadService does `case Right(_) => (counts, None)`.
   - **Impact:** the stage is recorded SUCCEEDED, no ObjectRunManifest is written, and the conflict is not counted. L8 ("each loaded run gets a run manifest") is not met on AWS. On AWS the evidence objects at those keys were written by EMR with no `sha256` or `source-ref` metadata, and they are only Skipped, so L8 metadata is missing too. README.md:155-156 says a conflict is "counted, run manifest refused", which is not true for the manifest itself.
   - **Why tests missed it:** the fake writes to `<dir>/objects/` and never to the export root.
   - **Owner:** storage-engineer.
   - **Verification:** I re-read both functions, found run-manifest.json at the r4 run root, and confirmed the "graph/" prefix default.

2. **MAJOR. A plain load skips a stage whose latest attempt failed.**
   - **File:line:** LoadService.scala:286-296 (`resolve`, line 290), together with 620-624.
   - **Failing input:**
     1. `load` succeeds.
     2. The human fast-resets Neptune (the documented cleanup) and runs `load --reload`. The `load#neptune#edges#attempt2` stage FAILS, for example on a timeout.
     3. The human runs a plain `load`.
   - **Why:** `resolve` skips a stage when *any* attempt is SUCCEEDED, not only when the latest one is.
   - **Impact:** all six stages print SKIPPED, the run guard and verification are skipped, the exit code is 0, and no `load#run` record is written. A graph that holds only vertices reads as loaded, so a partial failure looks like SUCCEEDED. No test covers "attempt 1 SUCCEEDED, attempt 2 FAILED".
   - **Owner:** storage-engineer.
   - **Verification:** I traced `existing`, `resolve`, `needsLoad`, `job` and `verify`.

3. **MAJOR. The loader writes to S3 that its IAM role cannot write.**
   - **File:line:** infra/terraform/modules/iam/main.tf:282-299, against LoadService.scala:340 (graph bucket) and 562-568 (reports bucket).
   - **Failing input:** the real load with the loader task role.
     - That role has `s3:PutObject` on the rag bucket only.
     - Stage 1 puts evidence objects into the graph bucket. S3 answers 403 AccessDenied before it evaluates If-None-Match.
     - `isTransient` is false for 403, so the exception becomes FAILED, and `stop` prevents the DynamoDB and Neptune stages.
   - **Impact:** the documented human-run load (wave-2 command 3) cannot get past stage 1. Rejected-entity-link writes to the reports bucket would also fail. storage-engineer raised this as wave-2 risk 6, but it was not routed.
   - **Owner:** infra-engineer for the IAM, or storage-engineer to drop the write. The human decides which, because the L8 text (the loader's object store handles the evidence lists) conflicts with Phase 12 I-8.
   - **Verification:** I read the loader policy, and the neptune module's separate bulk-load role.

4. **MINOR. Terraform container environment variables were not updated for L4.**
   - **File:line:** infra/terraform/envs/course/main.tf:221 and 228-229, and infra/terraform/README.md:415.
   - **Failing input:** a Phase 14 ECS task that calls `ConfigLoader`.
     - The task gets the removed `SCHOLARCHAIN_DATA_BUCKET` and `SCHOLARCHAIN_DYNAMODB_TABLE_*`.
     - It lacks the new required `SCHOLARCHAIN_BUCKET_ARTIFACTS`, `_BUCKET_LOGS`, `_TABLE_PREFIX` and `_NEPTUNE_LOAD_ROLE_ARN`, which have no defaults.
     - Config validation then fails at startup.
   - **Why minor:** the orchestrator recorded this and is holding it for the human. Also `SCHOLARCHAIN_EMBEDDING_MODEL_ID` and others were already absent before Phase 7, so this environment block was incomplete beforehand.
   - **Owner:** infra-engineer.
   - **Verification:** Grep over infra/.

5. **MINOR. The loader ignores the export's invariant failures.**
   - **File:line:** LoadManifest.scala:105-171 never reads `allInvariantsHold` or `invariantFailures`, and ExportJob.scala:646-648 writes the v2 manifest even when invariants fail.
   - **Failing input:** an export with `export.vertexIdsDuplicatedAcrossFiles > 0` or `inlineIdsNotFirstKOfSupportingWorks > 0` passes `plan` and loads. Verification only samples 200 edges. On r4 all 23 invariants are 0.
   - **Owner:** storage-engineer (refuse or flag). spark-engineer could optionally refuse to write such a manifest.
   - **Verification:** Grep found no use of these fields in modules/storage.

6. **MINOR. Files that are not in the manifest get loaded into Neptune.**
   - **File:line:** LoadManifest.scala:228-250 checks only the files the manifest lists, but LoadService.scala:632 and 635 pass whole prefixes to `StartLoaderJob`, and Neptune loads every object under a prefix.
   - **Failing input:** a stray CSV under `export/neptune/edges/`, for example left behind by an interrupted re-export that was cleaned by hand. It gets loaded unchecked. With `updateSingleCardinalityProperties=TRUE` it can overwrite property values without changing any count, so verification passes.
   - **Owner:** storage-engineer (check that the prefix listing equals the manifest).

7. **MINOR. RunLedger start and finish results are ignored or mishandled.**
   - **File:line:** NeptuneLoading.scala:139-153, LoadService.scala:312-317, DynamoItemTable.scala:134-143.
   - **Failing input:**
     - `StartLoaderJob` runs before the ledger stage is created.
     - A `PutItem` that was committed but whose response was lost is retried on the IO error and gets ConditionalCheckFailed, so `start` returns `AlreadyExists` for the loader's own record.
     - `runJob` then reports failure, leaves a Neptune job running unobserved, and leaves the stage RUNNING.
   - **Also:** `runStage` ignores `StartResult` and `FinishResult`. Two concurrent loaders both run the stage bodies, and an `IllegalTransition` is still reported LOADED.
   - **Impact:** mostly fails closed.
   - **Owner:** storage-engineer.

8. **MINOR. Reject outputs are truncated or dropped without saying so.**
   - **File:line:** LoadService.scala:528, 551, 563-571, 574-577, and DynamoPorts.scala:334-335.
   - **Failing input:**
     - More than 100,000 entity-link rejects: the rest are counted but not written, with no truncation marker.
     - A `--reload` whose rejects differ from the first run: `putIfAbsent` returns Conflict, so the new list is not stored, and the conflict shows only as a class name in the message.
     - The ER guard record is set SUCCEEDED even when rejects > 0.
     - `EntityLinkCacheGuard.fail` is never called, so the `OwnedBySameRun(Failed)` branch is dead.
   - **Impact:** this goes against the CLAUDE.md provenance rule that nothing is dropped silently.
   - **Owner:** storage-engineer.

9. **MINOR. The bounded path query may be too costly.**
   - **File:line:** CypherTemplates.scala:142-148.
   - **Failing input:** `boundedPath(hub, x, "2023", 4)` on r4 (2.6 million COAUTHORED_WITH edges across 3 windows).
     - The window is filtered only by `ALL(...)` after the `*1..4` expansion.
     - `ORDER BY length(p) LIMIT 1` forces every path to be enumerated before one is chosen.
   - **Impact:** probable query timeout at runtime in Phases 9 and 10. The template has only been checked structurally, and I have not verified how Neptune's planner runs it. The fix would be iterative deepening 1..k, since there is already one template per hop count.
   - **Owner:** storage-engineer.

10. **MINOR. Wave-4 gate evidence is incomplete.**
    - **File:line:** docs/agent-runs/phase-07/logs/phase-07-validation.log:1835 (end of file).
    - **Failing input:** the log has no final sbt summary, no "Test marker updated" line and no `git status`.
    - **Impact:** the wave-4 `sbt check` the work order requires is not shown as passed.
    - **Owner:** orchestrator (gate evidence).

11. **NIT. Hardcoded operational parameters.**
    - **File:line:**
      - verification sample 200: LoadMain.scala:119;
      - ledger query limit 1000: LoadService.scala:273 (after more than 1000 records, `nextStage` can reuse a stage name);
      - entity-link chunk size 1000 and reject cap 100,000: LoadService.scala:547, 528;
      - GetVectors batch size 100: Vectors.scala:153;
      - "graph" and "reports" prefixes hardcoded, although `storage.prefixes.graph` exists: LoadService.scala:340, 562.
    - **Impact:** CLAUDE.md says no hardcoded thresholds or parameters.
    - **Owner:** storage-engineer.

12. **NIT. `plan` needs the full environment.**
    - **File:line:** LoadMain.scala:102-104.
    - **Failing input:** `plan` on a local manifest needs the full `SCHOLARCHAIN_*` environment, even though it touches no AWS. storage-engineer reported this in wave 3.
    - **Owner:** storage-engineer.

13. **NIT. Line breaks in CSV values are rewritten without a count.**
    - **File:line:** modules/spark/.../ExportIo.scala:132-134.
    - **Failing input:** every line break in every CSV value, including Work titles, becomes a space, and nothing counts it. The RFC 4180 quoting at lines 82-88 already handles line breaks, so Neptune text silently differs from the Phase 6 Parquet text.
    - **Owner:** spark-engineer.

14. **NIT. The open count question in the wave-3 report is answered by Phase 5 evidence.**
    - **File:line:** agent-report-storage-engineer-w3.md, risk 1.
    - **Answer:** 888,493 mention assignments plus 180,817 work assignments make 1,069,310 entities (phase-05/agent-report-entity-resolution-a3.md:30; phase-06 spark w3 report line 92). EntityLinkCache rows keyed `mention_key` therefore include 180,817 work entities. That is "as they are" under L15, and only the key name is misleading.
    - **Owner:** storage-engineer (wording only).

FINDINGS BY OWNER
- storage-engineer: 1, 2, 5, 6, 7, 8, 9, 11, 12, 14 (and 3, if the human chooses to drop the evidence and reject writes)
- infra-engineer: 3 (IAM, after a human decision), 4 (held for the human)
- spark-engineer: 13 (and 5, optionally)
- orchestrator: 10

Gate checklist (verified by reading files; no findings beyond those above)
- **L10:** there is no OpenSearch code, and the wave-2 report states it in one line.
- **Vector metadata:**
  - The vector metadata holds no long text. Only allow-listed scalar keys are accepted, and unknown keys are rejected (Vectors.scala:172-187). `fields` never reaches the metadata (SemanticUnit.scala:77-110).
  - The validator enforces 2 KB of filterable JSON, 50 keys (including the 2 non-filterable ones), 256 characters per value, and dimension equal to `embedding.dimension`. The query dimension is checked too.
  - Each batch holds at most 500 vectors and 20 MiB.
  - Reusing a key with different text is rejected unless a non-empty replace reason is given.
- **Retries:**
  - There is one bounded exponential policy with equal jitter, and SDK retries are off.
  - Only transient errors are retried: throttling, 5xx, timeouts and IO errors.
  - `StartLoaderJob` retries throttling only (NeptuneAdapters.scala:118), and a test intercepts the timeout case.
  - BatchWriteItem unprocessed items are retried up to maxAttempts and then rejected with a reason.
- **openCypher:**
  - Every query is a constant template, and labels come from an allow-list built from the core `graphLabel` values.
  - The hop count is bounded by `maxPathLength` (at most 8), and values travel only in `parameters` (JSON-escaped).
  - `GraphReader` has no write method.
  - The only DETACH DELETE is in the test-only AwsStoreHarness and is restricted to `it-` runs.
  - The terraform api role has `ReadDataViaQuery` plus three read-only actions.
- **Gremlin CSV:**
  - Every vertex property is `(single)`, and edge headers have no `[]` and no cardinality (tests cover both, also on the r4 headers).
  - COAUTHORED_WITH has `window`, a windowed edge ID (`coauthorEdgeId` hashes `windowKey`), inline k = 10, `supportingWorkCount`, and `evidencePointer = <shard path>#<edgeId>`. These match `GraphVerifier` and `EvidenceRecord.pointer`.
  - The DatasetSnapshot vertex carries the run ID, the J09 run ID and sha, the ER run ID and the cache sha. All 23 export invariants are 0 on r4.
- **No AWS call in `sbt check`:**
  - `AwsStoresContractSuite` is ignored unless `SCHOLARCHAIN_AWS_IT=1` and `AWS_PROFILE` are both set, and it is excluded by the `AwsIntegration` tag (logs/tag-1 shows it ignored).
  - The adapter specs use in-process SDK stubs.
  - No non-IT test reaches `awsEnv`.
  - Every client uses `UrlConnectionHttpClient`.
- **Configuration:**
  - Core changes use only sealed traits, case objects and case classes, so they stay compilable for 2.12. No new exhaustive match on NodeType or EdgeType was missed.
  - Keys come from environment variables with no defaults, and batch, retry and loader settings are validated.
  - Module edges are unchanged: storage depends on core only, and per the build-engineer report hadoop and sparkAnalytics have 0 SDK jars.
  - Readers of the removed environment variables were updated in core, hadoop, tests and datasets. Terraform is held (finding 4).
- **DynamoDB:** keys equal infra/terraform/modules/dynamodb/variables.tf. Writes are conditional where L7 requires it, and finish only moves a stage from RUNNING.
- **Ownership:** every diff stays inside its author's fence. build-engineer's change to project/Dependencies.scala adds a new ledger entry, so it is structure, not version-only maintenance (allowed under R2).
- **Provenance and schema:**
  - The loader refuses a manifest with an unknown schemaVersion, a legacy path, Parquet, or a path traversal.
  - The ER run-ID guard checks the assignments against `DatasetSnapshot.erRunId` and checks every line.
  - Each ArtifactRegistry version is the run ID.

Relevant paths: /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/LoadService.scala, /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/ObjectStore.scala, /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/NeptuneLoading.scala, /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/CypherTemplates.scala, /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/LoadManifest.scala, /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/aws/DynamoItemTable.scala, /home/majorandres/scholarchain/infra/terraform/modules/iam/main.tf, /home/majorandres/scholarchain/infra/terraform/envs/course/main.tf, /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/ExportIo.scala, /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/Pipeline.scala, /home/majorandres/scholarchain/docs/agent-runs/phase-07/logs/phase-07-validation.log
