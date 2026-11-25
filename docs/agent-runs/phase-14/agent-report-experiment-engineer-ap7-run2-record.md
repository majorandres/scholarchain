STATUS: COMPLETE. AP7 run 2 (ap7-tier-small-2) is recorded read-only as FAILED. It is not retried.
OWNER: experiment-engineer
WORK ORDER: Phase 14, decision K17: record the failed run ap7-tier-small-2 as evidence.
FILES CREATED: none in the repository. Scratch: /tmp/claude-1001/phase-14-exp/count.sh (read-only object counter that prints counts only).
FILES MODIFIED: none
COMMANDS RUN: read-only with the default scholarchain-ro profile, under timeout, with literal arguments.
- `emr describe-cluster` and `emr list-steps`.
- `s3api list-buckets`.
- `s3 ls --recursive` counts through count.sh.
- `cat` of /tmp/claude-1001/phase-14-records/pipeline-record.json.
- `ls` of the records dir.
- Reads of the two earlier reports and decisions.md.
- Nothing was downloaded. The bucket-listing output went through a sed that masks account numbers. The full bucket names were not printed.
TEST RESULTS: not applicable
VALIDATION RESULTS: see the run record below.
ASSUMPTIONS:
- The counters and the cause come from my earlier run 2 check 2 and check 3 reports, which took them from each step's stdout and stderr in the logs bucket. I did not re-download them.
- The execution start and stop times come from my check 3. I did not re-query Step Functions.
- The 117 curated objects are all of the curated bucket's objects, and all of them contain the run-2 run ID in the key.
RISKS:
- The cost figure is an estimate and was not billed.
- The retry has two untested stages after ER: the copy-back and spark.
- The old er-resolve.sh sha256 stays in pipeline-record.json. A retry must not reuse the old wrapper object.
MANUAL ACTION REQUIRED: none for me. The human runs the retry steps in "What the retry needs" below.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: infra-engineer fixes er-resolve.sh (K17), then code-reviewer reviews it. After that the human commits, runs package.sh, runs the `--upload-only` re-upload, and signs a new analytics-on plan. I then monitor ap7-tier-small-3.

## Run record (AP7 run 2)

### 1. Execution
- Final state: FAILED, error `PipelineStageFailed`, cause "An EMR step failed or timed out. See the execution history."
- Execution name: pipeline-eb0d885dd941-20261123T215507Z.
- Start: 15:55:06.664 -06:00 (21:55:06Z). Stop: 16:12:02.538 -06:00 (22:12:02Z). Duration: 16 min 56 s.
- The pipeline-record.json times are 21:55:07Z to 22:12:07Z (the script's whole-second times).

| # | Step | Step ID | State | Start (-06:00) | End (-06:00) | Duration |
|---|---|---|---|---|---|---|
| 1 | j01-dblp-extract | s-093660732OIWLI47ZKLF | COMPLETED | 15:55:07.147 | 15:57:05.749 | 118.6 s |
| 2 | j02-source-normalize (no-op) | s-09532722AIYXYXRFE3LH | COMPLETED | 15:57:10.777 | 15:57:12.881 | 2.1 s |
| 3 | j03-exact-identifier-index | s-03641392Z7EI4BY2ZVT6 | COMPLETED | 15:58:15.049 | 15:59:23.167 | 68.1 s |
| 4 | j04-exact-identifier-join | s-04944353BZR9WSOKR3WQ | COMPLETED | 16:00:09.777 | 16:01:09.904 | 60.1 s |
| 5 | j07-publication-team | s-07566031QPO2BW43IPCG | COMPLETED | 16:02:09.029 | 16:03:05.143 | 56.1 s |
| 6 | j08-coauthor-pair-expansion | s-034664137WJJB5SFMZJT | COMPLETED | 16:03:07.154 | 16:04:13.263 | 66.1 s |
| 7 | j05-blocking-key | s-07241831PA9IJAXG7983 | COMPLETED | 16:05:00.350 | 16:06:58.443 | 118.1 s |
| 8 | j06-candidate-join | s-02810282LNSVGEAO6NDA | COMPLETED | 16:06:59.951 | 16:07:42.037 | 42.1 s |
| 9 | j09-graph-candidate-export | s-069079714BT7921CE025 | COMPLETED | 16:07:58.069 | 16:10:22.158 | 144.1 s |
| 10 | entity-resolution | s-01667573KZ14M1JEOJQI | FAILED | 16:11:00.733 | 16:11:12.853 | 12.1 s |
| 11 | spark | never submitted | - | - | - | - |

The step times above were re-queried just now with `emr list-steps`. They match my earlier report.

Counters (taken from each step's stdout in the logs bucket, `emr/<cluster>/steps/<step-id>/stdout.gz`, as read in checks 2 and 3 of the earlier report). Every completed step printed `RESULT: PASS`.
- **j01:** INPUT_RECORDS 183056, ACCEPTED_RECORDS 183056, WORKS_EMITTED 56345, MENTIONS_EMITTED 281190, RESEARCHERS_EMITTED 115340, VENUES_EMITTED 362, INSTITUTIONS_EMITTED 19264, AFFILIATION_LINKS_EMITTED 43342, WORK_LINKS_EMITTED 171329, DETAILS_EMITTED 183056, NON_PERSON_HOMEPAGES 11371, REJECTED_RECORDS 2 (REJECT_INVALID_IDENTIFIER 2).
- **j02:** skipped by the profile (no-op).
- **j03:** INPUT_RECORDS 452875, ACCEPTED_RECORDS 452875, INDEX_ENTRIES 702881, REJECTED_RECORDS 29004 (REJECT_NON_PERSON_NAME 29004).
- **j04:** INPUT_RECORDS 702881, ACCEPTED_RECORDS 140915, EXACT_MATCH_GROUPS 140383, EXACT_CONFLICT_GROUPS 532, CONFLICT_RECORDS 532, UNMATCHED_KEYS 260239, max LARGEST_GROUP_SIZE 120.
- **j07:** INPUT_RECORDS 337535, ACCEPTED_RECORDS 56345, TEAMS_EMITTED 56345, AUTHOR_PAPERS_EMITTED 281190, COAUTHORS_TRUNCATED 1685, OVERSIZE_AUTHOR_TEAMS 22, WORKS_WITHOUT_AUTHORS 27, REJECTED_RECORDS 5, max LARGEST_TEAM_SIZE 133.
- **j08:** INPUT_RECORDS 56345, ACCEPTED_RECORDS 56345, EMITTED_PAIRS 751715, OVERSIZE_TEAMS 22, OVERSIZE_PAIRS 69106.
- **j05:** INPUT_RECORDS 354551, ACCEPTED_RECORDS 354551, BLOCK_KEYS_EMITTED 371567, BLOCKS_EMITTED 10253, BLOCK_MEMBERS_EMITTED 116671, SINGLETON_BLOCKS 101461, OVERSIZE_BLOCKS 9, REKEYED_BLOCKS 9, REKEYED_MEMBERS 17016.
- **j06:** INPUT_RECORDS 10253, ACCEPTED_RECORDS 10253, SAME_SOURCE_PAIRS_SKIPPED 8385237, SAME_WORK_PAIRS_SKIPPED 725. The output is one empty object (0 candidate pairs).
- **j09:** INPUT_RECORDS 1986443, ACCEPTED_RECORDS 1986443, EXPORTED_WORKS 56345, EXPORTED_AUTHOR_MENTIONS 281190, EXPORTED_AUTHOR_PAPERS 281190, EXPORTED_MENTION_TEAMS 56345, EXPORTED_COAUTHOR_PAIR_CANDIDATES 751715 (OVERSIZE 69106), EXPORTED_RESEARCHERS 115340, EXPORTED_INSTITUTIONS 19264, EXPORTED_VENUES 362, EXPORTED_AFFILIATION_LINKS 43342, EXPORTED_WORK_LINKS 171329, EXPORTED_EXACT_IDENTIFIER_GROUPS 140383, EXPORTED_EXACT_IDENTIFIER_CONFLICTS 532.
- **ER and spark:** no counters. ER failed before producing any, and spark never started.

### 2. Cluster j-0040799MIPST95NE4F5
- Final state: TERMINATED. Reason code USER_REQUEST. Message: "Terminated according to the attached auto-termination policy after 1800 idle seconds". The cluster idled out; it was not terminated by hand.
- CreationDateTime: 2026-11-23T15:47:51.327-06:00 (21:47:51Z).
- ReadyDateTime: 2026-11-23T15:52:38.518-06:00 (21:52:38Z).
- **EndDateTime: 2026-11-23T16:43:44.547-06:00 (22:43:44Z)**, for the cost log.
- Runtime, creation to end: 55 min 53.2 s = 0.9314 h. Ready to end: 51 min 6 s.
- Estimated cost at $0.72/h: about $0.67 (estimate, not billed).
- About $0.36 of that is the 30 idle minutes after the failure (the failure at 16:12 to the end at 16:43).

### 3. pipeline-record.json
The file is /tmp/claude-1001/phase-14-records/pipeline-record.json. The empty run 1 record was kept aside as pipeline-record-ap7-tier-small-1-empty.json.
- schema pipeline-record@2, finalState FAILED, error PipelineStageFailed, stoppedByScript false.
- commit eb0d885dd941999e7633cedb0c586a835b4d380d, imageTag eb0d885dd941, runLabel ap7-tier-small-2, region us-east-1, profile dblp-only, slice tier-small.
- pipelineRunId `sc-run:v1:50a3039bc1fcea299f2172ea8943c11cacdd0e7b8db5167fa52afa2c882e1ea9`.
- runIdsFound `[]` and graphPrefixes `[]`, because no Spark graph run was written.
- executionName pipeline-eb0d885dd941-20261123T215507Z. startedUtc 2026-11-23T21:55:07Z, endedUtc 2026-11-23T22:12:07Z.
- dataset: manifestSha256 b78f2e0e650b8476e54f7c9a673476cfe79ac37cc2828cf0d5e023c4576b8ffe, snapshot dblp.xml.2026-11-01, tierMainInputSha256 778929998703d95f52df20b63075fe9e432130ad27d48b55be2f9e8a8ff862ad.
- configurationHash 722a9ed2bdb3e32b49d5d9a4ddabe317c7fc9975a59f326cf94901973d64d937.
- artifactSha256:

| Artifact | sha256 |
|---|---|
| jarHadoop | dc5a22c4ef7ff06850252032abc7cb24b75ab09fe42fa092fd363abeb00119df |
| jarEntityResolution | 60ef7cf967e60dfc4bf3ace02bad61b8ff66f6919335c5d4a90b92674a52c746 |
| jarSpark | 2f16da01912037efb934329ad214e58f1eb21789bb559f2ebbeb556a1fa2ed2d |
| wrapperHadoopJob | 8d822e4a9e5cc5d137c2458cb6b5c403e4d7e5e125e4f32e73a79bbecaec02d7 |
| wrapperErResolve | 05667cd2d9ba155939d4ae34ad8f1a46839445564968129f9dd0d7906a3cc530 |
| bootstrapFetchAndRun | f7e0fabeaa53f057fbe8f281bc09b0c6c4d0115b599de45a7e8ec674366c323e |

- **The er-resolve.sh sha256 05667cd2... recorded here is the defective version, the one with the bare `java` call.** The jar and wrapper sha256 values equal those of run 1's upload. A retry must show a different wrapperErResolve value.
- The record lists the entity-resolution output prefix as `resolved/er-resolve/snapshot=dblp.xml.2026-11-01/run=sc-run-v1-50a3039b...`. That is the planned prefix. No object exists under it (see 4).
- The record's `nextStep` text ("run the loader ECS task") is the script's boilerplate. It does not apply to a FAILED run.

### 4. Outputs (object counts only)
- Curated bucket: 117 objects in total. All 117 sit under run `sc-run-v1-50a3039b...`. 0 are under `resolved/er-resolve`, so ER wrote nothing. The 117 are the Hadoop j01 to j09 outputs and are kept, never discarded.
- Graph bucket: 0 objects.
- Reports bucket: 0 objects.

### 5. Cause (K17)
- `scripts/emr/er-resolve.sh` line 255 runs a bare `java`. On the EMR 7.14 primary, `java` resolves to Java 8.
- The step stderr shows `java.lang.UnsupportedClassVersionError: org/scholarchain/entityresolution/cli/Main has been compiled by a more recent version of the Java Runtime (class file version 61.0)`, with Java 8 class-loader frames (`sun.misc.Launcher$AppClassLoader`). Class file version 61.0 is Java 17.
- The step stdout shows the wrapper sha256 check, preflight, jar sha256 and destination checks all passed. It then printed `RESULT: FAIL resolve failed with exit code 1`, and EMR's controller log says "Step failed with exitCode 1 and took 12 seconds".
- The Hadoop steps were unaffected because `hadoop jar` uses Hadoop's configured Java 17.
- It is not a heap failure. The exit code is 1, not 137 or 3.
- The human's K17 decision confirms the node has Java 17 at `/usr/lib/jvm/jre-17/bin/java`.
- j06's 0 candidate pairs is designed behaviour, not a defect. `hadoop.skipSameSourcePairs` defaults to true (decision E2). A DBLP-only slice has one source, so SAME_SOURCE_PAIRS_SKIPPED 8385237 filtered every pair. In the `dblp-only` profile, ER resolves exact-identifier groups only. This is a known effect of the AP7 profile.

### 6. What the retry needs (ap7-tier-small-3, a new run and not a resume)
- **Fix first.** infra-engineer applies the K17 change to `scripts/emr/er-resolve.sh` (java binary pick, Java 17 gate, wrapper test). code-reviewer reviews it. Per K17, check that no other EMR wrapper calls a bare `java`.
- **New commit.** The human commits the fix. HEAD changes, so the tag (first 12 characters of the new SHA) changes. The working tree must be clean, with HEAD equal to the commit used.
- **package.sh.** Run it again at the new HEAD. The `package-record.json` tag must match HEAD. The jars are rebuilt, and the new wrapper sha256 is recorded.
- **`--upload-only` re-upload.** The changed er-resolve.sh must be uploaded under the new tag's `jars/<tag>/` and `wrappers/<tag>/` prefixes. This writes a new `upload-record.json`. The pipeline script's sha256 check uses this record, so the old record cannot be reused.
- **New analytics-on plan.** The cluster is TERMINATED, so a plan is needed that recreates the EMR cluster. Per the K17 note, the expected change is the cluster create plus the wrapper object changes only. The human signs it and applies it with the admin profile. A cluster takes about 5 minutes to reach WAITING. After that, check the first step starts and runs.
- **New run.** Use `RUN_LABEL=ap7-tier-small-3`. The run ID changes with the label and commit, so run 2's Hadoop outputs under `sc-run-v1-50a3039b...` are not reused. The retry re-runs j01 to j09 (about 11 minutes of steps plus gaps), then ER, then spark. The ER copy-back and the spark step have never run.
- **Slice.** The slice (tier-small, 56,345 works, sha256 4f923f3adc2bb2802136316667ebc443584afde921985b800cc0b139ede5f128, 7,189,056 bytes) is already in the raw bucket. The step 3 slice upload need not be repeated. The `--upload-only` run covers only the artifacts.
- **Budget.** The phase cost bound ($3) has runs 1 and 2 against it. Run 1 is about $0.43, and run 2 is about $0.67 (estimates at $0.72/h). The cluster's earlier K9 to K11 attempts are not counted here because I have not seen them. Terminating the cluster by hand when the run ends avoids another 30 idle minutes (about $0.36).

Raw result locations: /tmp/claude-1001/phase-14-records/pipeline-record.json, upload-record.json and package-record.json. Step logs are under `emr/j-0040799MIPST95NE4F5/steps/<step-id>/` in the logs bucket. The Hadoop outputs are in the curated bucket under run `sc-run-v1-50a3039b...`. The Step Functions history is in AWS.
Observed measurements: execution 16 min 56 s. Hadoop steps took 2 to 144 s each. Cluster 55 min 53 s. 117 curated objects, 0 graph objects, 0 reports objects. Counters are above.
Failed runs: ap7-tier-small-1 (K12, primary could not take steps, recorded earlier). ap7-tier-small-2 (this record, K17).
