COLLECTION COMPLETE (deviations: no per-step describe-step files, and CoreNodesRequested has no CloudWatch data; details below)

STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: Phase 15 window 1, read-only collection for exp-a-baseline (run-20261126T175609Z-fbe11ac9839e)
FILES CREATED (all under /tmp/claude-1001/phase-15-results/exp-a-baseline-extra/; nothing in the repository):
- 01-sfn-describe-execution.json
- 02-sfn-execution-history.json (76 events, complete)
- 03-emr-describe-cluster.json
- 04-emr-list-steps.json
- 05-cloudwatch-emr-metrics.json
- 06-s3-prefix-sizes.txt
- 07-clock-offset-w1.txt
- 08-export-report.json
- 09-semantic-units-line-counts.txt
- SHA256SUMS (written last)
FILES MODIFIED: none
COMMANDS RUN: read-only `aws` calls with AWS_PROFILE=scholarchain-ro, in us-east-1:
- stepfunctions list-state-machines, describe-execution, get-execution-history
- emr describe-cluster, list-steps
- cloudwatch get-metric-data
- s3 ls and s3 cp to stdout, piped to wc -l
Plus sha256sum, head, grep, cp (the clock-offset file only), and two small python3 -I summary scripts in the scratchpad. 12-digit account numbers in the collected JSON and text were masked as <account-id>. The run folder and the runner's own files were read only.
TEST RESULTS: not run (no sbt)
VALIDATION RESULTS: see the measurements below.
ASSUMPTIONS:
- The cluster ID is j-0748572371BVABOOXSCM, from the run folder's context.json.
- The state machine is scholarchain-course-pipeline, the only one.
- The CloudWatch window is 17:55Z to 18:39Z.
RISKS:
- 02-sfn-execution-history.json is 1.9 MB because the Step Functions history includes state input/output payloads. It is masked for account IDs only, so it may contain bucket names that embed the account number. Those are already masked as <account-id>.
- Timestamps inside the AWS JSON files are in local time, UTC-6 (11:56 local = 17:56Z). The clock-offset file says the local clock was about 1 s behind NTP.
MANUAL ACTION REQUIRED: none. The cluster is idle and billing until the human's next plan deploys.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: Two guard blocks, neither worked around. Both were commands I rewrote in literal-path form.
1. K1 glob on `sed -E 's/[0-9]{12}/…/'` after `cd $R`. The first two commands that hit it printed run-folder files. The same masking pattern passed when the working directory was not changed.
2. W4 on a write target that used `$D` and on the relative target `SHA256SUMS` after `cd`.
NEXT GATE: human deploys the plan. The raw data is collected.

Run record
- Manifest: experiments/manifests/exp-a-baseline.json, sha256 5ff8551c…
- Commit: fbe11ac9839e. The manifest's approvedCommit is 403cf38e549b.
- Dataset manifest sha256: b7c3d745…
- Profile and slice: dblp-only, tier-tiny. Region us-east-1.
- Runner window: 17:56:09Z to 18:37:52Z, exit 0.
- Execution: pipeline-fbe11ac9839e-20261126T175641Z, SUCCEEDED, 17:56:41Z to 18:37:34Z.
- Pipeline run ID: sc-run:v1:43f85c8e…
- Spark graph run ID (the single runIdsFound entry): sc-run-v1-29e274d2…
- Limits: EMR min 2 and max 2, ECS max tasks 0, concurrency 1, cost ceiling $2.

Raw result locations
- Extras: /tmp/claude-1001/phase-15-results/exp-a-baseline-extra/
- Raw runner folder, untouched: /tmp/claude-1001/phase-15-results/exp-a-baseline/run-20261126T175609Z-fbe11ac9839e/

Observed measurements

Total pipeline wall time:
- Step Functions: 17:56:41Z to 18:37:34Z, about 40 min 53 s.
- Runner: 17:56:09Z to 18:37:52Z, about 41 min 43 s.

Per-stage durations (Step Functions state time vs. EMR step time):

| Stage | SFN | EMR step |
|---|---|---|
| j01-dblp-extract | 116 s | 58 s |
| j02-source-normalize | 64 s | 2 s |
| j03-exact-identifier-index | 57 s | 54 s |
| j04-exact-identifier-join | 63 s | 42 s |
| j07-publication-team | 63 s | 44 s |
| j08-coauthor-pair-expansion | 66 s | 42 s |
| j05-blocking-key | 58 s | 46 s |
| j06-candidate-join | 61 s | 36 s |
| j09-graph-candidate-export | 183 s | 128 s |
| entity-resolution | 59 s | 26 s |
| spark | 1452 s | 1200 s |
| exports | 194 s | 164 s |

The Step Functions overhead over the EMR step is about 10 to 55 s per stage for submission and polling. The exception is j01, which carries 58 s of extra time (probably the first submission).

Export report (08-export-report.json):
- allInvariantsHold is true and every invariantFailures counter is 0.
- Exported counts: 10,000 works, 38,646 researchers, 44,633 mentions, 9,105 institutions, 354 venues.
- Edges: 251,000 COAUTHORED_WITH, 49,841 AUTHORED, 44,633 RESOLVES_TO, 17,456 AFFILIATED_WITH, 10,000 DERIVED_FROM, 10,000 PUBLISHED_IN.
- Mentions: 5,208 mentions were not exported because they are their own researcher vertex.
- Units: 9,550 in total.

Semantic-units line counts (wc -l, matching export.units.* exactly):
- paper-abstract: 4,000
- researcher-profile: 4,000
- topic-institution-summary: 1,000
- collaboration-community: 500
- collaboration-path: 50

S3 prefix sizes (06-s3-prefix-sizes.txt, totals only):
- Graph run total: 419 MB in 3,790 objects. Of that, export is 252 MB and neptune is 98 MB.
- Other graph prefixes: edges 30.6 MB, communities 13.7 MB, metrics 11.3 MB, nodes 5.9 MB, semantic-summaries 4.3 MB, components 3.4 MB, path-evidence 0.6 MB, rejects 3.5 KB.
- Hadoop and resolved prefixes (pipeline run ID): j01 8.6 MB, j03 6.5 MB, j04 3.0 MB, j05 2.7 MB, j07 10.6 MB, j08 9.1 MB, j09 28.6 MB, er-resolve 3.0 MB.

Cluster and CloudWatch:
- The cluster is WAITING, 1 MASTER and 2 CORE m5.xlarge, requested = running at 1 and 2.
- It was created at 11:48:35 and ready at 11:53:24 (local time).
- CloudWatch uses the dimension JobFlowId.
- Present with 44 one-minute points over the window: YARNMemoryAvailablePercentage (min 1% to max 100%), ContainerPending (max 17.8), ContainerAllocated (max 6.2), AppsRunning (max 1), IsIdle.
- Sparse, 9 points: MemoryTotalMB (24576 constant), CoreNodesRunning (2 constant), HDFSUtilization (0 to 1.7%).
- Missing: CoreNodesRequested has no data. This is expected for a cluster with no managed-scaling policy.

The runner's own files:
- cost-inputs.json: nodeHours 2.05, samples 82 at a 30 s interval, samplesWithoutInstanceGroups 0, estimated EMR $0.492.
- scaling-fixed-size-evidence.json: mode "fixed-size, no managed-scaling policy", managedScalingPolicyPresent false, CORE requested 2 and running 2, MASTER 1 and 1.
- emr-capacity-samples.jsonl: 82 lines, 0 with instanceGroups null.

Anything odd:
1. EMR list-steps shows 12 steps, all COMPLETED, not 11. j02-source-normalize is the twelfth. Its EMR step lasted 2 s, so it may be a trivial step.
2. Spark ran 1200 s (20 min) as an EMR step, not about 15 min. The Spark state in Step Functions took 1452 s. The exports EMR step started 12:34:08, about 4 min 13 s after the spark step ended at 12:29:55. That gap sits inside the Spark state, which exited at 12:34:07. Something between the Spark step ending and the state exiting took about 4 min. I did not investigate it.
3. j06-candidate-join wrote 0 bytes. Its only object is `_SUCCESS`, so there were no candidates at tier-tiny.
4. EMR step timestamps in 04-emr-list-steps.json are the source of the per-step durations. I did not run `aws emr describe-step` per step, since list-steps already holds each step's full timeline and state. Say if you want the 12 per-step files.

Failed runs: none

---
Orchestrator notes (not part of the agent's report):
- "collection done" sent to the human as its own message (W1-P).
- Carried for the Phase 15 analysis (not blocking): the 4 min gap inside the Spark state after the spark EMR step
  (12:29:55 to 12:34:07 local); the 12th EMR step (j02 2 s); j06 empty at tier-tiny (expected: no candidates); the
  human's "spark about 15 min" vs 1200 s EMR step.
- Embed implication: A's paper-abstract.jsonl has 4,000 lines, so A's embed stops at the --max-units 2000 cap
  (unitCapOnly, notReached 2,000), as planned.
