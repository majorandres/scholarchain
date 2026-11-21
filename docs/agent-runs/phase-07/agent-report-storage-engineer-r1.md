STATUS: COMPLETE
OWNER: storage-engineer
WORK ORDER: Phase 7 repair 01, wave R1, storage-engineer part (items 1-10)
FILES CREATED:
- /home/majorandres/scholarchain/modules/storage/src/test/scala/org/scholarchain/storage/RepairR1Spec.scala (22 tests)
FILES MODIFIED (all under modules/storage/**):
- main: ObjectStore.scala, LoadService.scala, LoadManifest.scala, LoadMain.scala, NeptuneLoading.scala, DynamoPorts.scala, Items.scala, CypherTemplates.scala, CypherGraphReader.scala, Vectors.scala, aws/S3VectorsBackend.scala, fake/FileSource.scala, README.md (modules/storage)
- test: LoadServiceSpec.scala, CypherReaderSpec.scala, FixtureExport.scala, StoreHarness.scala, VectorStoreSpec.scala, S3VectorsAdapterSpec.scala
COMMANDS RUN: sbt storage/Test/compile, storage/test, storage/scalafmt, storage/Test/scalafmt, the mutation runs (below), and sbt -batch check (2 runs). No aws, no git beyond what the harness did, no AWS write.
TEST RESULTS: storage 217 passed, 0 failed, 1 ignored (AwsStoresContractSuite, needs SCHOLARCHAIN_AWS_IT=1). Before the repair it was 194 passed.
VALIDATION RESULTS: `sbt -batch check` (no timeout), log /tmp/claude-1001/-home-majorandres-scholarchain/b7a733e3-2481-42a1-b140-7527aca83bd6/scratchpad/r1-check-2.log. Final lines: "[info] Test marker updated after 9 passing test tasks" then "[success] Total time: 829 s (0:13:49.0), completed Nov 20, 2026, 10:48:09 PM". No sbt process is left running. The first check (r1-check.log) was cut off by my own 590 s timeout (exit 143 in the integrationTests fork), so I reran it without a timeout.
ASSUMPTIONS:
- The port cannot continue a ledger read, so "paging" is one read of ledgerPageSize+1 records and a refusal when more come back.
- Our load ID is stored under the stage attribute `loadMainId`. The Neptune `loadId` attribute keeps its meaning.
- `invariantFailures` is checked only when present. `allInvariantsHold` must be present and `true`.
RISKS:
- The Neptune loadId is now recorded when the stage ends (finish gained an `attributes` argument), so a crash between StartLoaderJob and finish leaves a RUNNING stage with no loadId.
- After a reject, the ER guard record is FAILED. A later --reload cannot move it to SUCCEEDED (finish only moves from RUNNING). The table owner is unchanged, so nothing is refused.
- The path template is now an explicit chain of exactly h hops, run for h = 1..k. Its behaviour on Neptune is untested (unverified).
- GetVectors service limit is still unverified.
MANUAL ACTION REQUIRED: none from this wave. AWS verification of the Neptune path templates and the loader on S3 stays a human-run step.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: wave R2 (rerun wave 3 on fake stores into modules/storage/target/w3-fake-r1), then R3 re-review.

FIXES, TEST NAMES, RED LOGS
Red method: modules/storage is untracked, so there is no old code to run. I put each pre-fix behaviour back as a temporary mutation, ran the suite, then reverted every mutation (grep for the MUT- markers finds none). Red logs, all in /tmp/claude-1001/-home-majorandres-scholarchain/b7a733e3-2481-42a1-b140-7527aca83bd6/scratchpad/:
- red-r1-mutations-1.log: 20 tests failed, 217 total, with all mutations at once.
- red-r1-mutations-2-lost-response.log: 2 tests failed, with the owner check removed from runJob.
Tests are in RepairR1Spec unless a file is named.
1. Loader manifest: "finding 1: Spark's run-manifest.json at the same root is left alone, the loader writes its own"; "finding 1: a conflicting loader-run-manifest.json makes the stage FAILED". Both red (mutation: write run-manifest.json).
2. Latest attempt and paging: "finding 2: attempt 1 SUCCEEDED and attempt 2 FAILED, a plain load is REFUSED (exit not 0)"; "finding 2: a latest attempt that is still RUNNING is refused too, and the latest SUCCEEDED skips"; "finding 2 and 11: more ledger records than storage.load.ledgerPageSize are refused, never reused". The first and third are red. The second passes both before and after, because that behaviour already existed.
3. Prefixes: "finding 3: the graph and reports prefixes come from configuration, with / handled in one place". Red.
4. Invariants: "finding 5: plan and load refuse a manifest whose invariants did not all hold, naming the keys". Four cases: false, missing, not a boolean, a non-zero value. Red.
5. Stray files: "finding 6: a stray CSV under a Neptune prefix is REFUSED before StartLoaderJob" (red); "finding 6: the listing by name and size, over files and over S3 keys" (new helper test, no mutation).
6. Ledger:
   - "finding 7: two loaders on one run: the second is refused, its stage body never runs". Red.
   - "finding 7: a FinishResult that is not a success makes the stage FAILED, never LOADED". Red.
   - "finding 7: a stage left RUNNING by another loader is refused, and the Neptune runner refuses a foreign start". Red in both mutation runs.
   - "finding 7: a lost response (start retried, finds its own RUNNING record) counts as started". Red in run 2.
   - "finding 7: the ledger stage exists before StartLoaderJob, and the load ID is recorded at the end". NOT red-captured: I did not mutate the order in runJob. It asserts the stage is RUNNING when startLoad is called.
7. Rejects: "finding 8: the reject list is capped from configuration, ends with a truncation line and counts both"; "finding 8: any reject fails the stage, names the file and fails the EntityLinkCache guard"; "finding 8: a reload writes its own reject file; a conflicting reject file is a FAILED stage". All three red. "finding 8: no reject, no reject file, and the guard is SUCCEEDED" is a regression check, not red.
8. Depth search: CypherReaderSpec "finding 9: the path search goes by increasing depth and stops at the first hop count with a result" (red); "one constant template per hop count, bounded by the configured maximum" was rewritten to require no `*`, no `ORDER BY`, and `window` tested on all h relationships (red against a `*1..` template).
9. Config parameters:
   - Verification sample: "finding 11: the verification sample comes from storage.load.verifySample". Red.
   - Entity-link chunk size: "finding 11: the entity-link chunk size comes from storage.load.entityLinkChunkSize". Red.
   - Reject cap: covered by the reject cap test above.
   - Ledger page: covered by the ledger page test above.
   - GetVectors: S3VectorsAdapterSpec "finding 11: GetVectors requests carry at most storage.batch.getVectors keys" (red); RepairR1Spec "finding 11: the GetVectors batch size is bounded by the core maximum" (passes before and after, because it checks the new bound).
10. mention_key comment: added at Items.scala (TableSchemas.EntityLinkCache) and at EntityLinkEntry.toItem in DynamoPorts.scala. No rename and no test.
Existing tests: all stay green, including the r4-reading tests. FixtureExport now writes `allInvariantsHold: true` and `invariantFailures`.

Store schemas and keys:
- No table or index changes. RunLedger is run_id (HASH) / stage (RANGE). EntityLinkCache is mention_key (HASH). ArtifactRegistry is artifact_id / version with GSI by-run.
- RunLedger records gain one attribute, `a#loadMainId`, and `a#loadId` is now added at finish (the finish update sets `a#` attributes).
- Ledger stage names are unchanged: load#s3#evidence, load#dynamodb#artifacts, load#dynamodb#entity-links, load#neptune#vertices, load#neptune#edges, load#neptune#verify, load#run, each with #attemptN on reload.

Idempotency and retry:
- All writes are still create-only or unchanged-on-same-hash. Conflicts are counted and fail the stage.
- Reject files are create-only (If-None-Match: *) and never read first. The key includes the stage name and attempt.
- A start that finds its own RUNNING record (same loadMainId) is a retried start and goes on. Any other existing record refuses the stage.
- Retry policy is unchanged (storage.retry.*). StartLoaderJob still retries throttling only.

Service limits: no new limits recorded. GetVectors keys per call stays unverified (config bound 1..100, from the core). The batch limits the vector validator enforces are from the earlier documentation fetch and are unchanged.

S3 KEYS THE LOADER WRITES ON AWS (default prefixes graph/ and reports/)
- Graph bucket (storage.buckets.graph):
  - graph/run=<run seg>/export/evidence/coauthor/shard=NNNN.jsonl, one per manifest `s3` entry (put-if-absent; on r4 these are the same keys Spark already wrote, so they are Skipped when the sha256 matches).
  - graph/run=<run seg>/loader-run-manifest.json.
- Reports bucket (storage.buckets.reports), only when entity links are rejected:
  - reports/run=<run seg>/rejected-entity-links-<stage with # replaced by ->.jsonl, for example reports/run=<seg>/rejected-entity-links-load-dynamodb-entity-links.jsonl, and ...-attempt2.jsonl on a reload.
- Neptune loads from graph/run=<seg>/export/neptune/{vertices,edges}/ (read only by the Neptune role).
- Matches infra's scope: s3:PutObject on graph/*, GetObject + PutObject on reports/*.

CONFIG KEYS READ
- storage.prefixes.graph, storage.prefixes.reports
- storage.load.verifySample (default 200), storage.load.ledgerPageSize (1000), storage.load.entityLinkChunkSize (1000), storage.load.rejectListCap (100000)
- storage.batch.getVectors (100), bounded by StorageConfig.MaxGetVectors
- storage.buckets.graph and storage.buckets.reports (already read before)
No other core key was needed.

Human-run AWS commands: none added in this wave. The wave-2 commands from the earlier report remain the human's.

Other notes:
- LoadMain.run gained a defaulted `adjust: ScholarChainConfig => ScholarChainConfig` parameter, used only by tests to change config.
- RunLedger.finish gained a defaulted `attributes` parameter.
- LoadService takes a defaulted `loadMainId` (random UUID per LoadMain run).
- NeptuneLoadRunner.runJob gained a defaulted `owner`.
- VectorLimits.DefaultGetBatch was removed. Config now supplies the value and BackedVectorStore requires 1..100.
- Stray-file check: the fake needs no separate change. LoadService runs the check over the fake's directory through UriFileSource.listSized, the same code as S3.
- Nothing was touched under modules/core, modules/entity-resolution, infra, the root README or docs/agent-runs.
