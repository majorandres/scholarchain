STATUS: BLOCKED-ON
OWNER: deploy-engineer
WORK ORDER: Phase 14 step 1b, read-only check that the human's storageAwsIt left no `it-` items. DynamoDB and S3 Vectors are checked and clean. The reports-bucket check was blocked by the guard.
FILES CREATED: none
FILES MODIFIED:
- reports/deployments/2026-11-23-course.md (rewritten with Write; added the "Step 1b storageAwsIt" section)
COMMANDS RUN (scholarchain-ro, under timeout):
- Read of modules/storage/src/test/scala/org/scholarchain/storage/StoreHarness.scala lines 218 to 330; git rev-parse HEAD (459e82147ada440eedcc0e6b9c242bd5399a0296)
- aws dynamodb scan --select COUNT on the 5 tables, plus describe-table for the hash key and a filtered `begins_with(hash, "it-")` COUNT scan on each
- aws s3vectors list-vector-buckets, list-indexes, list-vectors (length only) on the 5 indexes
- terraform output -json bucket_names and aws s3api list-objects-v2 on the reports bucket: BLOCKED by the guard (see below)
- git status --porcelain after the writes: 0 lines
TEST RESULTS: the storageAwsIt result (Total 25, Failed 3, Passed 22) is the human's report. I did not run it.
VALIDATION RESULTS:
- DynamoDB: RunLedger 0 items (0 with `it-`), EntityLinkCache 0 (0), QuerySession 0 (0), EvidenceBundle 0 (0), ArtifactRegistry 0 (0). Hash keys are run_id, mention_key, session_id, query_id and artifact_id.
- S3 Vectors: collaboration-community-v1 0, collaboration-path-v1 0, paper-abstract-v1 0, researcher-profile-v1 0, topic-institution-summary-v1 0. All five indexes are empty.
- Reports bucket: NOT CHECKED. The guard blocked the command (class K1 secret-read; the false block on the `Contents[].Key` query text). I did not retry or work around it, as the message instructed.
- Graph bucket staging objects (`graph/run=it-.../export/neptune/`): NOT CHECKED. The harness writes them to the graph bucket (`cfg.storage.buckets.graph` in `stageGraph`), not the reports bucket. The work order named only the reports bucket, so the graph bucket needs a check as well.
- The harness's cleanup order is objects, then items, then vectors. The object loop is where it threw ("refusing to remove a//b"), so object leftovers are the most likely place. Items and vectors are already shown clean, which is consistent with the later loops running or with nothing having been written.
ASSUMPTIONS:
- The DynamoDB tables are empty because the base stack is new. A COUNT scan of 0 therefore covers the `it-` check completely.
- Each S3 Vectors `list-vectors` call returned one page of 0, so no pagination issue.
RISKS:
- Possible leftover `it-` objects in the reports bucket and the graph bucket (unverified). A leftover run-prefixed object would not break later steps, but the check is incomplete.
- Harness bug (storage-engineer finding): `AwsStoreHarness.cleanup` throws for a recorded key that does not pass its own `/run=it-` check, which aborts the rest of that cleanup loop. Test-code defect, not a deployment defect.
MANUAL ACTION REQUIRED (human, plain terminal, read-only counts, either profile):
- `aws s3api list-objects-v2 --bucket <reports bucket> --profile scholarchain-ro --region us-east-1 --query 'length(Contents)'` for the total, and a count of keys containing `it-`. Do the same for the graph bucket (key prefix `graph/run=it-`). Any `it-` objects are deleted only by the human, and only the harness's own `it-` keys.
- Alternatively tell me which phrasing the guard allows (the K1 false block is the `.key` suffix), and I will run the counts.
BLOCKED-ON OWNER: human
BLOCKED-ON EVIDENCE: guard K1 block, "Class: K1 secret-read ... Contents[].Key", on the reports-bucket list-objects-v2 count. Also a separate follow-up for storage-engineer: `modules/storage/src/test/scala/org/scholarchain/storage/StoreHarness.scala` line 311, cleanup aborts on a refused key.
NEXT GATE: the reports-bucket and graph-bucket `it-` object counts (human), then AP5 step 2 (secret values in the AP4 form, then I confirm with describe-secret only). Later plans must be made at HEAD 459e8214..., not the p14-base commit.

Deployment record
- Plan checksum: 675f7bb5281f5d512e9f53b746c3ffa2be9ccfad265bb6aa8e9149955f3b4207 (p14-base, applied PASS, at b29c6efdc866)
- Current HEAD: 459e82147ada440eedcc0e6b9c242bd5399a0296
- Account: matches bootstrap (yes), `<account-id>`; Region us-east-1; environment course

Revisions and digests: none (base stack only, no images or services).
Health and smoke results: not applicable (runtime off).
Alarms: four course alarms OK; Billing_Alarm in ALARM, pre-existing and non-course (K5).
Rollback actions: none
