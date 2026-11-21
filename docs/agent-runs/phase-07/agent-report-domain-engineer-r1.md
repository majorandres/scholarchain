STATUS: COMPLETE
OWNER: domain-engineer
WORK ORDER: Phase 7 repair 01, wave R1, core-config part (storage.prefixes.reports, storage.load block, storage.batch.getVectors)
FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/Configuration.scala
- /home/majorandres/scholarchain/modules/core/src/main/resources/scholarchain-defaults.conf
- /home/majorandres/scholarchain/modules/core/src/test/scala/org/scholarchain/core/ConfigSpec.scala
(scholarchain.conf lists no storage keys with defaults needing change; untouched. core/Test scalafmt reformatted Configuration.scala only.)
COMMANDS RUN: grep for constructor calls; sbt check (1st run: scalafmtCheck failed on Configuration.scala); sbt core/scalafmt core/Test/scalafmt; sbt check (2nd run hit my 590 s timeout, exit 143, output lost); sbt check again (no timeout, log at /tmp/claude-1001/-home-majorandres-scholarchain/b7a733e3-2481-42a1-b140-7527aca83bd6/scratchpad/check.log), exit 0.
TEST RESULTS: final sbt check exit 0, "Test marker updated after 9 passing test tasks", "[success] Total time: 769 s". Per-task totals seen: 192, 212, 194 (1 ignored), 57, 325, 201, 191 all with 0 failed/0 errors; the other tasks report 0 tests. Final lines: "[info] Passed: Total 191, Failed 0, Errors 0, Passed 191 / [info] Test marker updated after 9 passing test tasks / [success] Total time: 769 s (0:12:49.0)". New ConfigSpec test: "P7 repair 01: storage.load, storage.batch.getVectors and prefixes.reports are validated" plus extended defaults assertion (batch, load, prefixes.reports).
VALIDATION RESULTS: each out-of-range value is rejected with a message containing the key path; boundary values accepted. Core stays cross-build-safe (case classes only, no defaults).
ASSUMPTIONS: prefixes are not validated today (no checks exist for any prefix), so reports is not validated either. New keys read no environment variable; tests override via a Config layered over classpathDefaults.
RISKS: BatchConfig and StorageConfig gained required fields. No other module constructs StorageConfig(, StoragePrefixes( or BatchConfig( (grep over modules/ and tests/ for *.scala found only the two core ConfigSpec calls, already updated). So no BLOCKED-ON for other modules; storage-engineer may read the new fields directly.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code review; storage-engineer reads ScholarChainConfig.storage.{load, batch.getVectors, prefixes.reports} in the next step.

Contract changes: config contract only (no wire format change). StorageConfig, BatchConfig, StoragePrefixes changed shape; new LoadConfig. Consumers: storage (reads), any code building these records (none outside core tests).
Stable ID formulas: unchanged.
Configuration keys added (no env var): scholarchain.storage.prefixes.reports = "reports/"; scholarchain.storage.batch.getVectors = 100 (1..100, comment says the service limit is unverified, G7); scholarchain.storage.load.verifySample = 200 (>=1); scholarchain.storage.load.ledgerPageSize = 1000 (1..1000); scholarchain.storage.load.entityLinkChunkSize = 1000 (1..100000); scholarchain.storage.load.rejectListCap = 100000 (>=1).
Case-class changes: StoragePrefixes + reports: String (last); BatchConfig(s3VectorsPut, dynamoWrite, getVectors: Int); new LoadConfig(verifySample, ledgerPageSize, entityLinkChunkSize, rejectListCap: Int); StorageConfig + load: LoadConfig (last). StorageConfig companion constants added: MaxGetVectors = 100, MaxLedgerPageSize = 1000, MaxEntityLinkChunkSize = 100000.
Note: I once ran a command naming the test marker path (blocked by the guard, no effect), and one `bash -c` wait loop was blocked by the guard; neither was retried.
