COLLECTION COMPLETE (deviations: no per-step describe-step files, CoreNodesRequested has no CloudWatch data, and the item-10 sha does not match Phase 14 run 8)

STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: Phase 15 window 2, read-only collection for exp-b-scale-2core (run-20261127T151033Z-69d41a627267)
FILES CREATED (all under /tmp/claude-1001/phase-15-w2-results/exp-b-scale-2core-extra/; nothing in the repository):
- 01-sfn-describe-execution.json
- 02-sfn-execution-history.json (76 events, complete)
- 03-emr-describe-cluster.json
- 04-emr-list-steps.json (12 steps)
- 05-cloudwatch-emr-metrics.json
- 06-s3-prefix-sizes.txt
- 07-clock-offset-w2.txt (copy of the window-2 file; it exists)
- 08-export-report.json
- 09-semantic-units-line-counts.txt
- 10-researcher-profile-sha-and-tkeys.txt
- 11-b-overlap-indicative.txt
- 12-runner-cost-inputs.json, 13-runner-scaling-fixed-size-evidence.json, 14-runner-emr-capacity-samples.jsonl (copies of the runner's files)
- SHA256SUMS (written last, 14 files)
FILES MODIFIED: none. The run folder was only read.
COMMANDS RUN: read-only aws calls with AWS_PROFILE=scholarchain-ro in us-east-1: stepfunctions list-state-machines, list-executions, describe-execution, get-execution-history; emr describe-cluster, list-steps; cloudwatch get-metric-data; s3 ls, and s3 cp to stdout. Then small python3 -I scripts in the scratchpad that mask the output, stream the S3 files, and compute the sha, counts and overlap. Every 12-digit account number in the written files is masked as <account-id> (0 remain). The masking regex only touches 12-digit runs that are not part of a longer alphanumeric token, so hashes are untouched.
TEST RESULTS: not run (no sbt)
VALIDATION RESULTS:
- Step durations (04, EMR step time): j01 114.5 s, j02 2.1 s, j03 68.1 s, j04 58.2 s, j07 64.1 s, j08 64.1 s, j05 120.1 s, j06 40.1 s, j09 138.1 s, entity-resolution 56.1 s, spark 1966.2 s, exports 276.1 s. All 12 steps are COMPLETED.
- Step Functions state durations (SFN, includes submission and polling): J01 121 s, J02 60, J03 109, J04 60, J07 122, J08 116, J05 172, J06 62, J09 177, ER 120, Spark 2038, Exports 297. The execution is SUCCEEDED, 15:11:11Z to 16:08:51Z (about 57 min 40 s).
- Spark: EMR step 15:29:55Z to 16:02:41Z = 1966 s (32 min 46 s). The Spark state took 2038 s, so unlike A there is no 4-minute gap, only about 72 s of overhead.
- Units line counts (09): collaboration-community 500, collaboration-path 50, paper-abstract 4000, researcher-profile 4000, topic-institution-summary 1000. These match export.units.* in the export report.
- Item 10, sha: B-2core researcher-profile.jsonl sha256 = 630b099fc6920a41bfadab78d8fd8fec41dee8d3372e1de23953ed0c3059f2e6. The Phase 14 run 8 value is 616a823a34a2280293434504c354d4295e0c516735b13f55a03a72fde2477a71. They are NOT identical. The file has 10,399,785 bytes and 4000 lines, and is sorted in byte order of researcher-profile:<entityId>:<window>.
- Item 10, T keys: the lines do not hold the vector-key text, because the loader forms researcher-profile:<entityId>:<window>. So the match is on entityId == dblp:<key> with window "all". All 8 of 8 are present, exactly once each. The exact vector keys are at line numbers T0 322, T1 770, T2 1185, T3 1583, T4 2000, T5 2435, T6 3088, T7 3752. A raw substring search of the key text finds more lines than that (T0 11, T1 4, T2 3, T3 3, T4 2, T5 8, T6 1, T7 3), but those are other fields that mention the homepage, so they are not a presence test. The file notes this too. The sha differs although all 8 targets are present, so the sha difference alone does not show a missing T key. Which lines differ from run 8 I did not diff (run 8's file was not fetched).
- Item 11, overlap (indicative only). The entityId is the top-level JSON field "entityId" of each paper-abstract.jsonl line. A's run is sc-run-v1-29e274d2…, 4000 lines, with 2000 distinct entityIds in its first 2000 lines. B's paper-abstract has 4000 lines and 4000 distinct entityIds.
  - B entityIds that are among A's first 2000: 391 (over all of B's 4000 lines). All 391 fall in B's first 3000 lines. 369 of them fall in B's first 2000 lines.
  - B's first 3000 lines, entityIds not among A's first 2000: 2609.
  - Neither file is sorted by entityId alone (False for both), so "first N lines" means file line order, as you specified. I did not verify the vector-key sort for paper-abstract, whose key format I did not derive.
ASSUMPTIONS:
- Execution picked by name: pipeline-69d41a627267-20261127T151110Z, started 09:11:11 local = 15:11:11Z. It matches the executionName in pipeline-record.json and is the only execution near that time.
- Graph run ID for B: sc-run-v1-de7347186012a2636e641d1f8ad57211d41b26210a37de93d7f32fc1d1f64af3 (runIdsFound). The Hadoop and ER prefixes use the pipeline run ID sc-run-v1-bd9bb520….
- CloudWatch window is 15:05Z to 16:15Z, 60 s period, dimension JobFlowId, Average. The same 9 metric labels as A's file 05 were used, but A's exact query was not available, so Stat and Period are my reproduction. A's labels are m1 to m9 in a different order. B's runner file emr-cloudwatch.json uses a different metric set.
- File 06 lists the same prefixes as A's, with snapshot=dblp.xml.2026-11-01/run=<pipeline run id>/ appended for the Hadoop and resolved ones. Sizes are in bytes.
RISKS:
- Timestamps inside the AWS JSON files are local time, UTC-6 (09:11 local = 15:11Z). The clock-offset file says the local clock was within about 1 s of NTP.
- 02-sfn-execution-history.json is large (1.9 MB) because it holds state input and output payloads. It is masked for account numbers only.
- The scratchpad holds unmasked raw copies (scratchpad/raw/). They are outside the deliverable folder.
MANUAL ACTION REQUIRED: none from me. The cluster is idle and will auto-terminate after 1800 idle seconds (about 16:38Z). It was still WAITING with 1 MASTER and 2 CORE m5.xlarge, requested = running, when I described it.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: One guard block, not worked around: W4 "unresolvable-shell-write" on a `$S/raw` variable in a write target, followed by one X1 block on a variable used as the command word. Both were rewritten with literal absolute paths and the Write tool.
NEXT GATE: human reviews this collection; the binding pre-E checks (sha, T keys, overlap) are on B-4core's export.

Run record
- Manifest: experiments/manifests/exp-b-scale-2core.json, sha256 24c160a7379b2625b72d2a8292d6e390a67dfe770bf1ddaad8a83c5de9cff15c
- Commit: 69d41a6272678060617ff7b56dc90823460e9497. The manifest's approvedCommit is ec167a281bf3b3eec98414194f3abdb27fba0554.
- Dataset manifest sha256: b7c3d74561a8dd4778cfd4a5b0daef6cf72b6e5321543c8e37db250be921e237
- Profile and slice: dblp-only, tier-small. Region us-east-1.
- Runner window: 15:10:33Z to 16:09:07Z, exit 0, state COMPLETED.
- Execution: pipeline-69d41a627267-20261127T151110Z, SUCCEEDED, 15:11:11Z to 16:08:51Z.
- Pipeline run ID: sc-run:v1:bd9bb52081d1f20a8d128e5c781cf9f5826a0a52fb613394f2d1def17930dd3e
- Spark graph run ID: sc-run-v1-de7347186012a2636e641d1f8ad57211d41b26210a37de93d7f32fc1d1f64af3
- Cluster: j-06567512EDCHZ6YGWYAE, emr-7.14.0, MASTER 1 and CORE 2 m5.xlarge. Created 15:05:17Z, ready 15:09:37Z.
- Limits: EMR min 2 and max 2, ECS max tasks 0, concurrency 1, cost ceiling $2, duration cap 5400 s.

Raw result locations
- Extras: /tmp/claude-1001/phase-15-w2-results/exp-b-scale-2core-extra/
- Raw runner folder, untouched: /tmp/claude-1001/phase-15-w2-results/exp-b-scale-2core/run-20261127T151033Z-69d41a627267/

Observed measurements
- Export report (08): allInvariantsHold is true. Exported counts: 56,345 works, 146,692 researchers, 250,678 mentions, 19,264 institutions, 362 venues. Edges: 1,254,930 COAUTHORED_WITH, 281,190 AUTHORED, 250,678 RESOLVES_TO, 43,316 AFFILIATED_WITH, 56,345 DERIVED_FROM, 56,345 PUBLISHED_IN. 30,512 mentions were not exported because they are their own researcher vertex. Units total 9,550.
- S3 sizes (06), bytes. Graph run total 2,004,615,979 in 3,787 objects: export 1,200,245,351, neptune 498,646,460, edges 151,937,282, communities 81,197,453, metrics 38,372,041, nodes 18,688,605, components 10,324,204, semantic-summaries 4,162,559, path-evidence 637,437, rejects 8,950. Hadoop prefixes: j01 37,356,616, j03 30,829,111, j04 15,725,004, j05 14,597,681, j06 0 (only _SUCCESS), j07 58,791,341, j08 52,369,891, j09 153,662,641. er-resolve 17,771,984.
- CloudWatch (05, 1-minute points over 15:05Z to 16:15Z):
  - YARNMemoryAvailablePercentage 62 points, 0 to 100.
  - ContainerPending 62 points, max 30.2.
  - ContainerAllocated 63 points, max 6.8.
  - AppsRunning 62 points, max 1.08.
  - IsIdle 62 points.
  - Sparse (12 points): MemoryTotalMB 24576 constant, CoreNodesRunning 2 constant, HDFSUtilization 0 to 5.2%.
  - CoreNodesRequested has NO data (0 points), as in A. This is expected for a cluster with no managed-scaling policy.
- Runner files (12 to 14): cost-inputs nodeHours 2.9, 116 samples at a 30 s interval, 0 samples without instance groups, estimated EMR $0.696. Fixed-size evidence: mode "fixed-size, no managed-scaling policy", managedScalingPolicyPresent false, CORE requested 2 and running 2, MASTER 1 and 1. All 116 capacity samples have instanceGroups set. (My script's own null check printed 116 because it read the wrong nesting level. A recount on the value field gives 0 null.)
- Compared with A (tier-tiny, 2 CORE): this run's graph is about 5x the work count (56,345 vs 10,000 works), and Spark took 1966 s vs 1200 s.

Failed runs: none

---
Orchestrator notes (not part of the agent's report):
- Item 10's sha differs from run 8 while all 8 T keys are present. The cause is not established yet (the unit lines may
  carry run-specific fields such as the run ID, which would make the sha differ on every run). The binding pre-E check
  runs on B-4core's export; the sha criterion's meaning is to be settled before then. It does not affect the B-4core deploy.
- The agent left unmasked raw copies in a scratchpad raw/ folder outside the deliverable and the repository.
