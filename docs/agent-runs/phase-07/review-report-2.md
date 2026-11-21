VERDICT: APPROVE

None of the wave-4 findings is still open: findings 1, 2, 3, 4, 5, 6, 7, 8 and 9, the parameter part of 11, and the wording of 14 are fixed as repair-01-prompt.md specifies. Finding 10 is closed by a complete R3 log. I found no blocker or major problem. The repair introduced two minor problems and five nits, all verified against the files. All of them fail closed or affect only status or reports, so none blocks the gate.

FINDINGS (ranked, most severe first; scale from the work order: blocker / major / minor / nit)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | minor | modules/storage/src/main/scala/org/scholarchain/storage/NeptuneLoading.scala:140-141, 174-201 (the loadId is first written at :159, inside `close`) | StartLoaderJob returns a loadId. The loader task is then stopped (ECS stop, OOM or a deploy) during the poll loop at :187-201, which can last up to `loadTimeoutSeconds` (3600 s). | The ledger stage stays RUNNING with no `a#loadId`, and no output line prints the ID. A plain load is then REFUSED. A `--reload` queues a second job behind the orphan job (queueRequest=TRUE). The orphan job can only be found through ListLoaderJobs and manual matching. In wave 4 the start record held the loadId, so this is a provenance regression. The prompt's rule (create the stage before StartLoaderJob) is met. Suggested fix: a conditional UpdateItem (`status = RUNNING`) that adds `a#loadId` right after StartLoaderJob, or at least an `out` line. storage-engineer reported this as a risk. | storage-engineer | Re-read runJob and the RunLedger port. The port has no way to annotate a RUNNING record. `close` is the only writer of loadId. |
| 2 | minor | LoadService.scala:669 and :703 (results discarded), DynamoPorts.scala:377-385 | (a) Load 1 has one bad assignment line, so the guard goes FAILED. After the input is fixed, `load --stores dynamodb --reload` loads attempt 2 cleanly, but `complete` returns IllegalTransition (the guard is FAILED, not RUNNING), and that result is ignored. (b) Load 1 is clean, so the guard is SUCCEEDED. A later `--reload` has rejects: the stage is FAILED, but `fail` returns IllegalTransition, which is ignored, so the guard stays SUCCEEDED. | The `table#EntityLinkCache / er-run` record reflects only the first load and contradicts the latest one in both directions. No code reads its status (only `er_run_id`), so there is no data effect. Rejects are still not dropped: the stage record and the reject file hold them. This goes against item 6's rule that a non-success FinishResult is never silent. The reject test covers only the first-load case. | storage-engineer | Traced claim, complete and fail. Grep shows no reader of the guard status outside storage. |
| 3 | nit | DynamoPorts.scala:113-122 (`finishProblem`), aws/DynamoItemTable.scala:156-163 | UpdateItem(SUCCEEDED) commits, but its response is lost. The retry gets ConditionalCheckFailed, which becomes IllegalTransition(current = SUCCEEDED). | The stage is reported FAILED, the exit code is 1 and `load#run` is FAILED, while the ledger says SUCCEEDED. A plain rerun skips everything. This fails closed, but the report disagrees with the ledger. It could be fixed by accepting IllegalTransition when the current record is already the requested terminal status. | storage-engineer | Re-read `update` and `finishProblem`. |
| 4 | nit | LoadService.scala:243 and :757 (`nextStage` is outside the `LedgerPageFull` catch at :341-355) | A run whose ledger has more than `ledgerPageSize` records. | The stages are REFUSED correctly. Then the `load#run` or guard `nextStage` throws, and LoadMain prints "failed: LedgerPageFull ..." with exit 1 and no `load#run` record. This fails closed. | storage-engineer | Re-read `existing`, `nextStage` and the LoadMain catch at :157-159. |
| 5 | nit | modules/core/src/main/resources/scholarchain.conf:45-53; Configuration.scala:703, :720; infra/terraform/modules/iam/variables.tf (`loader_write_prefixes`) | (a) Setting `SCHOLARCHAIN_PREFIX_GRAPH` to anything other than `graph/`, or changing `loader_write_prefixes` in Terraform. Nothing ties the app prefix to the IAM prefix, and `storage.prefixes.reports` has no environment variable at all. (b) A Terraform prefix like `a/b/` passes TF validation, but `ObjectKeys.purposeSegment` refuses it. (c) `rejectListCap` and `verifySample` have no upper bound. Rejects are buffered in memory and written in one PutObject, and the sample is held in a reservoir in memory. | (a) and (b) fail closed (403 or MalformedItem). (c) is only a memory risk with an absurd value. The defaults are correct and the IAM scope covers them. | domain-engineer (env var, bounds); infra-engineer (wiring, if the human wants one shared source) | Read both configs and the TF variable. |
| 6 | nit | agent-report-storage-engineer-r1.md:5; agent-report-storage-engineer-r2.md:22 | (a) The r1 report says "RepairR1Spec.scala (22 tests)". The file has 21 tests (grep; red-r1-mutations-1.log:302 says "21 total"). 194 + 23 = 217 is 21 tests plus one each in CypherReaderSpec and S3VectorsAdapterSpec. (b) The r2 report calls "files checked: 1051 of 1051, problems 0" the invariant check. That line is the row, byte and sha256 check (LoadManifestCheck). The invariant check runs in `LoadManifest.parse` (LoadManifest.scala:108, called at :149). Its pass is shown by r2-plan.log:7 "manifest ok", because a failure prints "refused:" and exits 2. | The claims are inaccurate as written. The underlying results do hold. | storage-engineer | Grep plus reading the logs. |
| 7 | nit | orchestrator-notes.md:158-160 | (a) The notes say the R3 run started "about 22:57" and ran "22:59 to 23:19:22". The log's first line is "start 2026-11-20 22:53:46". That is still after R2's last run ended (22:52:41), so the runs did not overlap. (b) "integrationTests 50 (1 ignored)": the 50 at phase-07-validation-r1.log:2097 are storage's InMemory, FileBacked and AwsStoresContractSuite (log:2088-2096), from the AWS-free contract step. | The archived notes are inaccurate. | orchestrator | Read the log. |

FINDINGS BY OWNER
- storage-engineer: 1, 2, 3, 4, 6
- domain-engineer: 5
- infra-engineer: 5 (wiring, if the human wants it)
- orchestrator: 7

Gate checklist (checked by reading files; no findings beyond those above)

1. **Fixes against repair-01-prompt.md.** Each fix has a test that fails without it (red-r1-mutations-1.log: 20 failing; -2: 2 failing). The stage-order test has no red capture, as reported; I checked that order directly in the code at NeptuneLoading.scala:174-178.
   - **F1:** the loader writes `loader-run-manifest.json` through `writeManifest(_, LoaderFileName)`. Only Written or Skipped counts as success. A Conflict makes the stage FAILED (LoadService.scala:449-461). The manifest content has no clock, so a reload gives Skipped.
   - **F2:** only the latest attempt decides; latest FAILED or RUNNING is REFUSED with the `--reload` message (:341-355). `existing` asks for `ledgerPageSize + 1` records and refuses beyond the page. DynamoItemTable.queryAll follows LastEvaluatedKey up to the limit with consistent reads, so no stage name is reused.
   - **F5:** `allInvariantsHold` must be `true`. A non-zero or non-numeric value in `invariantFailures` is refused, and the keys are named. ExportJob.scala:625-626 writes both fields.
   - **F6:** `strayFiles` compares name and size before every `runJob`. S3ObjectStore.list pages ListObjectsV2 with continuation tokens. The fake walks the directory. The URIs are built the same way on both sides.
   - **F7:** the stage is created before StartLoaderJob. `LedgerStart.refusal` lets the stage go on only when the record was created now, or is its own RUNNING record with the same `loadMainId`. Every FinishResult in `runStage`, `record` and `close` is checked.
   - **F8:** the cap comes from config. A `{"truncated":true,"omitted":N}` line is added after the cap. `rejectsListed` and `rejectsOmitted` are counted. The key includes the stage name and attempt. A Conflict or any reject makes the stage FAILED, and `fail` is called.
   - **F9:** the reader runs the templates for h = 1..k in order and stops at the first result. Each template is a constant explicit chain, with `window` tested on every relationship, no `*` and no `ORDER BY`. Values go in parameters only, and the hop count is bounded by `maxPathLength` (at most 8). Because the search goes by increasing depth, the first result is always a simple path.
   - **F11:** `verifySample`, `ledgerPageSize`, `entityLinkChunkSize`, `rejectListCap` and `getVectors` come from config, with today's defaults and validation.
   - **F14:** the comment is at Items.scala and DynamoPorts.scala, with no rename.
2. **Finding 3.**
   - **IAM diff:** it adds exactly `WriteGraphPrefix` (PutObject on `<graph>/<prefix.graph>*`) and `ReadWriteReportsPrefix` (GetObject and PutObject on `<reports>/<prefix.reports>*`). Both come from one variable, `loader_write_prefixes`, with defaults `graph/` and `reports/`. There is no Delete and no other role changed. The buckets use SSE-S3, so no KMS grant is needed.
   - **Keys:** the loader writes `graph/run=<seg>/export/evidence/coauthor/shard=NNNN.jsonl`, `graph/run=<seg>/loader-run-manifest.json` and `reports/run=<seg>/rejected-entity-links-<stage>.jsonl`. All three are inside that scope.
   - **No read of an absent reports key:** the reports path is a create-only PutObject. HeadObject and GetObject happen only after a 412, which means the key exists. Graph-bucket HEADs on absent keys return 404, because the graph bucket has ListBucket.
3. **Finding 4.**
   - Every storage key that is required and has no default is set in envs/course/main.tf:224-239: region, the 7 buckets, the vector bucket, the table prefix, and (when the runtime is enabled) the Neptune endpoint and load role ARN.
   - The model IDs, the embedding dimension and the secret IDs are listed as an open item in infra/terraform/README.md:415-420 and the infra report.
   - `SCHOLARCHAIN_DATA_BUCKET` and `SCHOLARCHAIN_DYNAMODB_TABLE_*` are no longer read anywhere. They remain only as placeholder text in core wire fixtures and as a test that proves they are gone.
   - No secret value appears.
4. **New-problem review.**
   - Ledger semantics, the lost-response case, the ER guard and the Neptune loadId are covered by findings 1 to 4.
   - The reject-file keys and the truncation line are correct.
   - The stray-file check is correct, including pagination.
   - The invariant check runs in both `plan` and `load`.
   - The h-hop templates are correct.
   - Config bounds: see finding 5.
   - Core additions use only case classes, companion vals and braces, and ConfigSpec uses no Scala 3-only syntax. sparkAnalytics compiles core's sources and runs core's tests (build.sbt:128), and the R3 log shows every task green. I did not see a compile line for Scala 2.12 itself.
5. **No AWS call in `sbt check`, and edges unchanged.**
   - AwsStoresContractSuite is ignored in both test passes (log:2089 and the second pass).
   - The repair tests use `--fake`, an in-process stub, or a local `plan`.
   - `dependsOn` in build.sbt matches the CLAUDE.md table, and storage depends on core only.
6. **Reports.** The claims are supported except those in findings 6 and 7.
   - The R2 counts match r2-load-1.log and r2-load-2.log.
   - The stray-file pass is implied as claimed: both jobs ran and LOADED, and the code refuses before `runJob`.
   - The `er-run` records have no `loadMainId` by design. That record is per table, and stage ownership is enforced per load stage.

STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 7 repair 01, wave R3 re-review of the repair against review-report.md (findings 1-14), decisions.md G1-G11 and repair-01-prompt.md; verdict saved by the orchestrator as docs/agent-runs/phase-07/review-report-2.md.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). I used only Read, Grep and Glob.
TEST RESULTS: These are reported, not observed.
- logs/phase-07-validation-r1.log: starts 22:53:46 and ends 23:19:22. It shows "[success] Total time: 760 s", "Test marker updated after 9 passing test tasks", "sbt check exit code: 0" and the appended `git status --short`. Every total has 0 failures: 192, 212, 217 (1 ignored), 57, 325, 191 and 201, plus the 50-test contract step (1 ignored).
- Red logs: 20 failing out of 217, and 2 failing out of 21.
- R2 logs: plan, load 1 with every stage LOADED, and load 2 with all 6 stages SKIPPED.
VALIDATION RESULTS: See the gate checklist above. Every candidate finding was re-read against its cited lines, and the findings that did not hold were dropped.
ASSUMPTIONS:
- diff-storage-r1.patch, diff-core-r1.patch and diff-infra-r1.patch are the complete repair diffs, as the orchestrator reports. I did not run git.
- The infra report's `terraform fmt`, `init` and `validate` results are taken as reported.
- Core compiles under Scala 2.12 inside sparkAnalytics, as inferred from build.sbt:128 and the green test tasks.
RISKS:
- Not verified on AWS (decision G7, carried to Phase 14): the h-hop chain templates on Neptune, including how a hub node with no path behaves at k = 4; whether Neptune loads 0-byte "folder" marker objects under a prefix; and the GetVectors limit.
- Security-relevant IAM change: the loader role gains PutObject under `graph/` and Get/Put under `reports/`. IAM cannot stop an overwrite under those prefixes (the known limit in G1). Human approval is needed before any plan or apply.
- Both Terraform plans will differ from the signed Phase 12 checksums (I-14).
MANUAL ACTION REQUIRED:
- The human approves the loader IAM change (escalation policy: security change).
- Before Phase 14, the human reruns both plans and decides how the model IDs, the embedding dimension and the secret IDs reach the containers.
- Optionally, the human routes the minor findings 1 and 2 to storage-engineer before or after the gate.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The phase-07 human gate. Optionally route findings 1-4 and 6 to storage-engineer, finding 5 to domain-engineer and infra-engineer, and finding 7 to the orchestrator.

Relevant paths:
/home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/NeptuneLoading.scala
/home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/LoadService.scala
/home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/DynamoPorts.scala
/home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/aws/DynamoItemTable.scala
/home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/LoadManifest.scala
/home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/Configuration.scala
/home/majorandres/scholarchain/modules/core/src/main/resources/scholarchain.conf
/home/majorandres/scholarchain/infra/terraform/modules/iam/main.tf
/home/majorandres/scholarchain/infra/terraform/modules/iam/variables.tf
/home/majorandres/scholarchain/docs/agent-runs/phase-07/agent-report-storage-engineer-r1.md
/home/majorandres/scholarchain/docs/agent-runs/phase-07/agent-report-storage-engineer-r2.md
/home/majorandres/scholarchain/docs/agent-runs/phase-07/orchestrator-notes.md
/home/majorandres/scholarchain/docs/agent-runs/phase-07/logs/phase-07-validation-r1.log
