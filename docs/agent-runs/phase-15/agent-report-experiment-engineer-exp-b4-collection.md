COLLECTION COMPLETE. Items 01-16 are written. There were no deviations from B-2core's collection, apart from the CloudWatch window. Per-step describe-step files were not made, as in B-2core.

STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: Phase 15 window 2, read-only collection for exp-b-scale-4core (run-20261127T162519Z-69d41a627267), with the pre-E check (item 10), B overlap (11), determinism (15) and Spark/YARN evidence (16)
FILES CREATED (all in /tmp/claude-1001/phase-15-w2-results/exp-b-scale-4core-extra/; 16 files, SHA256SUMS written last):
- 01-sfn-describe-execution.json
- 02-sfn-execution-history.json (76 events)
- 03-emr-describe-cluster.json
- 04-emr-list-steps.json (12 steps)
- 05-cloudwatch-emr-metrics.json
- 06-s3-prefix-sizes.txt
- 07-clock-offset-w2.txt (copy of the window-2 file)
- 08-export-report.json
- 09-semantic-units-line-counts.txt
- 10-researcher-profile-pre-e-check.txt
- 11-b-overlap.txt
- 12-runner-cost-inputs.json, 13-runner-scaling-fixed-size-evidence.json, 14-runner-emr-capacity-samples.jsonl (masked copies of the runner's files)
- 15-determinism-b4-vs-b2.txt
- 16-spark-yarn-evidence.txt
- SHA256SUMS
FILES MODIFIED: none. The run folder and the B-2core folder were only read.
COMMANDS RUN: read-only aws calls with the session default scholarchain-ro, in us-east-1.
- Step Functions: list-state-machines, list-executions, describe-execution, get-execution-history.
- EMR: describe-cluster, list-steps.
- CloudWatch: get-metric-data. It used 9 metrics, Stat Average, Period 60, window 16:20Z to 17:05Z, dimension JobFlowId, the same set as B-2core.
- S3: ls, and cp to stdout for the units files, the export report, run-manifest.json, and the EMR step and container logs.
- python3 -I scripts in the scratchpad (b4/) that mask the output and compute the results.
- Every 12-digit account number in the written files is masked as <account-id>. A final scan found 0 unmasked numbers and 0 bucket names with account numbers.
TEST RESULTS: not run (no sbt, as instructed)

VALIDATION RESULTS:

Item 10 (pre-E check, BINDING)
- Run 8's researcher-profile.jsonl still exists. I streamed it from S3 and wrote no copy.
- (1) Equal: YES, for both the (entityId, window) set and the entityId set.
  - Size: 4,000 in B-4core and 4,000 in run 8. Both have 4,000 distinct entityIds, and every window is "all".
  - Only in B-4core: 0. Only in run 8: 0. There are no examples to list.
  - The two files also have the same byte count, 10,399,785, and the same line order (sorted by vector key).
- (2) All 8 T targets are present exactly once, with window "all". Line numbers in B-4core's file: T0 322, T1 770, T2 1185, T3 1583, T4 2000, T5 2435, T6 3088, T7 3752. These are the same line numbers as in B-2core.
- B-4core researcher-profile.jsonl sha256 = 9230af68f914e7a1e42d4851429082838b4ff1b16fe8a52d60879fed0d1621b9.
  - Run 8's sha computed now = 616a823a34a2280293434504c354d4295e0c516735b13f55a03a72fde2477a71.
  - They differ only because of each line's runId, per the correction.
  - Item 15 shows the files are identical once runId is dropped.

Item 11 (B overlap, BINDING). The entityId is the top-level field of paper-abstract.jsonl.
- Overlap of B-4core's first 3000 lines with A's first 2000: 391.
- New in B-4core's first 3000: 2609.
- Overlap over all 4000 lines: 391. The first 2000 lines hold 369 of the 391.
- Rule: B may write 3000 new papers only if the overlap is at most 1000. 391 <= 1000, so PASS.
- The numbers are identical to B-2core's.

Item 15 (determinism across cluster sizes): YES, identical.
- Export report: B-4core and B-2core have equal counts. Of 73 leaf values, 10 differ.
  - One is runId.
  - The other 9 are timingsMillis values (the export-* timings).
  - No count or invariant differs.
- Units files: line counts are equal in all 5 files (500, 50, 4000, 4000, 1000). Byte counts are also equal. entityId sets are equal, and so is the entityId order.
- Method: I dropped only the top-level field "runId" from each JSON line. The rest was re-serialised with key order kept, as compact JSON (separators , and :) with ensure_ascii off. The lines were joined with \n and hashed in file order.
- The sha256 values match for every file:
  - collaboration-community fcf8baab...1a45
  - collaboration-path 3aa09eb9...d061
  - paper-abstract 1f0b4e98...d754
  - researcher-profile 5721227d...1a70
  - topic-institution-summary 7817b2d5...be10f
- The files also match as multisets of lines.
- After the drop, 0 lines in either run still contain a run ID string.
- Not part of the item-15 verdict: the S3 prefix sizes and object counts differ slightly between the two runs. Hadoop outputs differ by a few KB, and the graph run has 3803 objects against 3787. I did not investigate this. The units, which are what E consumes, are identical.

Step durations from file 04 (EMR step time, seconds)

| Step | B-4core | B-2core |
|---|---|---|
| j01 | 114.6 | 114.5 |
| j02 | 2.1 | 2.1 |
| j03 | 52.2 | 68.1 |
| j04 | 60.1 | 58.2 |
| j07 | 50.1 | 64.1 |
| j08 | 64.1 | 64.1 |
| j05 | 114.1 | 120.1 |
| j06 | 36.1 | 40.1 |
| j09 | 106.1 | 138.1 |
| entity-resolution | 56.1 | 56.1 |
| spark | 842.1 (14 min 02 s) | 1966.2 (32 min 46 s) |
| exports | 192.1 | 276.1 |

- All 12 steps are COMPLETED in B-4core.
- The execution is SUCCEEDED, 16:25:50Z to 17:00:00Z.
- The SFN Spark state took 845 s, against 2038 s for B-2core.

Item 16 (Spark and YARN, B-4core vs B-2core), findings. Details and masked excerpts are in 16-spark-yarn-evidence.txt.
- Configuration: both describe-cluster outputs have empty Configurations, so EMR defaults apply. Both Spark steps have identical arguments (cluster mode, --shuffle-partitions 64, same jar and commit). No executor, memory or dynamicAllocation settings are passed.
- From the logs: each node has 12288 MB of YARN memory. An executor container is 4 cores and 11264 MB, with 9486 MB heap. The AM/driver container is 2432 MB. An AM node therefore cannot also hold an executor.
- Executors granted:
  - B-4core: "Received 3 containers", 3 executors, 12 task slots. The AM was on a 4th node.
  - B-2core: "Received 1 containers", 1 executor, 4 task slots.
  - Dynamic allocation asked for more in both runs. The maximum desired total was 35 on B-4core and 213 on B-2core. YARN could not place them.
- CloudWatch over each Spark window:
  - ContainerAllocated: 4.0 on B-4core from 16:44Z, 2.0 on B-2core throughout.
  - ContainerPending: mean 0.76 and max 2.4 on B-4core. Mean 5.4 and max 26.8 on B-2core.
  - YARNMemoryAvailablePercentage: 16.8 to 26% on B-4core. A constant 44.27% on B-2core.
  - MemoryTotalMB: 49152 on B-4core, 24576 on B-2core.
  - These match the container arithmetic.
- Work done: total task run time is nearly equal, 7185 s (79,358 tasks) on B-4core and 7072 s (76,591 tasks) on B-2core.
  - Divided by slots, that is 599 s against 842 s of step wall time on B-4core, and 1768 s against 1966 s on B-2core.
  - About 200 to 250 s per run is not task time divided by slots (driver planning, serial stages, S3 commits).
- Spark job's own run-manifest timingsMillis, B-2core over B-4core by job:
  - job5-paths 2.48x
  - job4-components 2.99x
  - job8-kcore 2.87x
  - job6-communities 2.28x
  - job11-exports 2.44x
  - job1-canonical 1.57x
  - job2-coauthor-graph 1.87x
  - The others are about 2.1x to 2.4x.
- Failures: in both runs there are no OOM, killed-container, lost-executor, task-failure or failed-stage lines, no ERROR lines, and the final app status is SUCCEEDED.
- Spill:
  - The ObjectAggregationIterator "spilling and falling back to sort" lines (2709 on B-4core, 2674 on B-2core) are a 128-entry in-memory threshold, not disk spill.
  - B-2core also logged real disk spill: 8 UnsafeExternalSorter lines of 576 MiB each (4 threads at 15:49:54Z and again at 15:50:59Z), plus 1222 "Writing block rdd_ to disk" lines on its single executor.
  - B-4core logged 0 sort spills and 64 rdd-block writes to disk in total over 3 executors.
- GC: GC pause times are unavailable. The executor JVMs log no GC detail.
- Event logs: Spark event logs are not reachable. The LogUri holds only MapReduce job history, step logs, container logs and spark-history-server.out. I did not touch the nodes or any UI.
- modules/spark: the job logs per-job wall times only (RunContext.timed, written to run-manifest.json). It logs no stage-level, spill or GC metrics.
- HYPOTHESIS (single run each, no repeats):
  - H1 is strongly supported. The speed-up is not 2x the nodes. Because the driver takes one core node's memory and each executor needs 11264 of 12288 MB, B-2core had 1 executor (4 slots) and B-4core had 3 (12 slots), so 3.0x the compute. The observed 2.33x on wall time is what 3.0x slots gives once a roughly fixed 200 to 250 s serial part is included.
  - Task time per task is not slower on B-2core. The median task is 28 ms against 34 ms, and p99 is 787 ms against 798 ms.
  - H3 is plausible but not isolated. The single 4.8 GiB-storage executor on B-2core evicted persisted blocks and spilled sort buffers to disk. That would add some time on B-2core, but nothing in the logs measures it.
  - Not shown: GC time and per-stage skew.
  - To confirm: rerun B-2core with an extra core node, or with smaller executors so two fit. Alternatively enable the Spark event log. Repeats are needed for variance.
  - Implication: the manifest's expected 20-30% assumed a 2x node ratio. The real executor ratio was 3x on this layout.

ASSUMPTIONS:
- The execution was picked by name, pipeline-69d41a627267-20261127T162550Z, which matches pipeline-record.json. It was the only match.
- The B-2core graph run ID is the one given in the work order.
- Timestamps in the AWS JSON files (01-05) are local time, UTC-6. Times in this report are UTC.
- The "A first 2000 lines" and "B first 3000 lines" are file line order, as in B-2core. B's paper-abstract is not sorted by entityId.
- CloudWatch Stat and Period are the same as B-2core's reproduction. B-4core has 41 one-minute points, because the cluster started after 16:20Z.

RISKS:
- Item 16 is a single run per cluster. The H1 numbers (slots, containers) come from the logs and are solid. The time attribution (H2, H3) is inferential.
- The container logs for the Spark application were uploaded to S3 and read. Logs of other applications were not read.
- The scratchpad (b4/) holds masked copies of the executor and driver logs. It has no unmasked raw copies. An earlier unmasked raw/ and run8/ copy in the scratchpad already existed from before this task. I did not create or use those copies.
- File 02 is large (1.9 MB) because it holds state payloads. It is masked for account numbers only.

MANUAL ACTION REQUIRED: none from me. The B-4core cluster was WAITING, with 4 CORE and 1 MASTER, when I described it. It idles out at about 17:29Z, as you said. I did not touch it.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: One guard block, not worked around: F1 on a heredoc body that contained a profile string in a script. I rewrote with the Write tool and ran the scripts as files.
NEXT GATE: human reviews this collection. Item 10 (equal sets, 8 of 8 T targets) and item 11 (391 <= 1000, PASS) clear the pre-E and B-embed checks. Item 16's H1 may affect how B is reported.

Run record
- Manifest: experiments/manifests/exp-b-scale-4core.json, sha256 0085d64ebc99094c5f53fe3b6f1f720d5aede3ff7a4f3f945a27abf6db0882a0
- Commit: 69d41a6272678060617ff7b56dc90823460e9497. The manifest's approvedCommit is ec167a281bf3b3eec98414194f3abdb27fba0554.
- Dataset manifest sha256: b7c3d74561a8dd4778cfd4a5b0daef6cf72b6e5321543c8e37db250be921e237
- Profile and slice: dblp-only, tier-small. Region us-east-1.
- Runner window: 16:25:19Z to 17:00:29Z, exit 0, state COMPLETED.
- Execution: pipeline-69d41a627267-20261127T162550Z, SUCCEEDED, 16:25:50Z to 17:00:00Z.
- Pipeline run ID: sc-run:v1:a09b425db46962e6b8d1b1e09af645aba7e78e735b01e279382b37b3a5500519
- Spark graph run ID: sc-run-v1-2966a78ff0e066035784d40f8b3e44fee6825eb6fa2c44d050e835fe1f4998fe
- Cluster: j-002092136G6ORTC5SN8P, emr-7.14.0, MASTER 1 and CORE 4 m5.xlarge, no scaling policy. Created 16:19:12Z, ready 16:23:32Z.
- Spark step: s-09694393TOQ6EE2IXB1H, YARN application application_1795796588450_0011.
- Limits: EMR min 4 and max 4, ECS max tasks 0, concurrency 1, cost ceiling $3 (estimate $1.12), duration cap 5400 s.

Raw result locations
- Extras: /tmp/claude-1001/phase-15-w2-results/exp-b-scale-4core-extra/
- Raw runner folder, untouched: /tmp/claude-1001/phase-15-w2-results/exp-b-scale-4core/run-20261127T162519Z-69d41a627267/
- Template: /tmp/claude-1001/phase-15-w2-results/exp-b-scale-2core-extra/

Observed measurements
- Export report (08): the same counts as B-2core, with all invariants true. Only runId and the timingsMillis values differ.
- S3 sizes (06), bytes. The graph run total is 2,005,555,219 in 3,803 objects (B-2core: 2,004,615,979 in 3,787). The export prefix is 1,200,245,351 in both runs.
- Units line counts (09): collaboration-community 500, collaboration-path 50, paper-abstract 4000, researcher-profile 4000, topic-institution-summary 1000.
- Runner files (12-14): see the files. CORE requested 4 and running 4, MASTER 1 and 1, managedScalingPolicyPresent false.
- CloudWatch (05): CoreNodesRequested has no data (0 points), as in B-2core. YARNMemoryAvailablePercentage, ContainerPending, ContainerAllocated, AppsRunning and IsIdle have 41 points each. MemoryTotalMB, CoreNodesRunning and HDFSUtilization have 8 each.

Failed runs: none

---
Orchestrator notes (not part of the agent's report):
- Orchestrator arithmetic check of H1: B-2core Spark 1966 s minus a fixed part of about 225 s leaves about 1741 s;
  divided by 3 (3x task slots) plus 225 s gives about 805 s, against 842 s observed. Consistent with H1; single run.
- The report names "H2" in RISKS but lists only H1 and H3 in the hypothesis; read H2 as the fixed serial part.
- Unmasked raw copies left by the B-2core collection (and an older run8/ copy) sit in the session scratchpad, outside
  the repository; to be removed at the end of window 2.
