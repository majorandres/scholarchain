STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: Phase 15 planning, read-only questions 1 to 5 (D1 ~10k tier for A, D3 two fixed EMR sizes for B under A6). No approval for Phase 15 work.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: Read-only `cat`, `sed`, `grep`, `ls` and `jq` on repo files and on /tmp/claude-1001/phase-14-records/pipeline-record-ap7-tier-small-7.json and -8.json. `git merge-base --is-ancestor`. With AWS_PROFILE=scholarchain-ro: `aws emr list-steps` (name, state, start, end only) for the run-7 and run-8 clusters, and `aws cloudwatch get-metric-statistics` (AWS/ElasticMapReduce, run-8 cluster, 5-min periods, Min and Max). One grep command was blocked by the guard (X1, a `$` in my grep pattern). I did not retry that form and reran it without `$`.
TEST RESULTS: not run
VALIDATION RESULTS: none. Estimates below are labelled as estimates.
ASSUMPTIONS: AWS CLI times are -06:00 local, so 17:31 local is 23:31Z. YARN vcores were not queried. Per-node vcores are the EMR default of 4 for m5.xlarge, which I did not verify. Hourly prices are the cost-log and README figures (m5.xlarge $0.24 per node-hour, EBS about $0.02 per node-hour, NAT about $0.05 per hour).
RISKS: see section 5. The main ones are R1 (no ~10k slice can be cut by the current subset rule), R2 (A4 enrichment coverage cannot be produced under dblp-only), R3 (L4's vector cap against about 9,550 units per run), and R4 (Terraform guards block 4 or 6 core nodes).
MANUAL ACTION REQUIRED: none now. For later phases: human decisions on the items in section 5, and a commit ordering (manifest and plan.sh changes first, then package, upload, run).
BLOCKED-ON OWNER: none for this answer. Later work routes to dataset-engineer, infra-engineer and the human (see section 5).
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human decides D1 and D3 and the open points in section 5. Then the owning agents prepare changes, the human commits, and the orchestrator re-runs experiment-engineer for the manifests.

Run record (for the evidence cited)
- Run 8 (ap7-tier-small-8): execution pipeline-89712b4e3e39-20261124T233146Z, cluster j-00709103MF0AHK3SW79T, 2026-11-24T23:31:46Z to 2026-11-25T00:11:07Z, SUCCEEDED (docs/agent-runs/phase-14/agent-report-deploy-engineer-run8-result.md:9-10).
- Run 7 (ap7-tier-small-7): cluster j-01516653US0PWGNTJM53, 2026-11-24T16:34:00Z to 17:14:26Z, SUCCEEDED (pipeline record, decisions.md run 7 section).
- Region us-east-1 (run8-result.md:31).

Raw result locations: none created. Evidence sources are the files above, the AWS read-only calls, and /tmp/claude-1001/phase-14-records/.

Observed measurements

1. D1: fields of exp-a-baseline.json (experiments/manifests/exp-a-baseline.json) to change for a ~10k run

Each of these must change:
- :3 `id` and :35 `outputPrefix`. Keep `exp-a-baseline`, or rename. The id must equal the file name (schema).
- :4 `title`, :5 `purpose`. The purpose text names tier-small, 56,345 works, m5.large, "2 units, 2 core nodes", and cost $0.71.
- :6 `approvedCommit`. It is a35a919, the phase-13 commit. It is an ancestor of HEAD, so run-experiment.sh would accept it. It does not pin the K27 exports-stage commit. Set it to the commit that holds the final manifests, using experiments/scripts/set-approved-commit.sh. Package, upload and run at that same HEAD, because the runner needs a clean package record for HEAD (emr-pipeline.sh:81, :27).
- :7-12 `limits`. emrMin 2 and emrMax 2 force the runner to put-managed-scaling-policy, since the live Terraform policy is 2..4. That is an AWS write and needs SCHOLARCHAIN_EXP_SET_SCALING=yes (emr-pipeline.sh:101-116). L3 for A says "at minimum EMR capacity ... if managed scaling acts, record it; extra evidence". That points to emrMin 2 and emrMax 4, with no policy write. The human must choose. For A against B-small, a pinned 2/2 gives the cleaner comparison.
- :13-16 `cost`. Estimate $0.71 and ceiling $2.00 rest on $0.47 per hour (m5.large). Recompute at about $0.83 per hour (section 4).
- :17-23 `costBasis`. Rewrite with the m5.xlarge prices and the measured durations.
- :24 `durationCapSeconds` 7200. The runner's pipeline timeout is the cap minus 600 s (emr-pipeline.sh:134), so 6600 s. Run 8 took 2,361 s on 56k works. 3600 to 5400 is enough for ~10k, but the cap is the human's choice. It must exceed 900 (emr-pipeline.sh:87).
- :36 `runner`. Change `"tier-small"` to the new slice name. emr-pipeline.sh:71 requires `^tier-[a-z]+$`, so letters only (not `tier-10k`). That file is in my path, experiments/runners/. run-bounded-pipeline.sh:162 accepts digits.
- :37-40 `datasetSnapshot.note`, :42-45 `configuration` (`pipeline`, `slice`, `inputChoice`, `emrScaling`). Rewrite.
- :50-54 `dependencies`. The "OPEN HUMAN DECISION ER heap, m5.large 8 GiB" item is stale. The primary is m5.xlarge (K9), and run 8 passed ER in 56 s. The 2 large upload and package items stay, plus the new tier file in S3. emr-pipeline.sh:29-31 and :32-33 repeat the m5.large text. The node-hour default is 0.12, so set SCHOLARCHAIN_EXP_EMR_NODE_HOURLY=0.24. Otherwise cost-inputs.json would be wrong by half.

Fields that do not need to change:
- Stage args (scripts/emr/stage-args/dblp-only/*.json). They have no size in them. The slice arrives through @SLICE@ (j01-dblp-extract.json:9). The only size-related values are `--shuffle-partitions 64` in spark.json and exports.json (K22 values). No `--reducers` is passed anywhere (wrapper defaults). Keep 64 for A. Changing the stage args is infra-engineer's file, and keeping them identical keeps A comparable with B.
- State-machine timeouts. Spark is 9000 s, exports is 1800 s, the others are 3600 s (run8-result.md:11). They are far above need.
- Profile: stays `dblp-only` (see section 5, R2).
- Vector split: neither manifest has any vector field. `configuration` is free-form, so a `vectorBudget` can be recorded, but run-experiment.sh does not read it (schema description). The units per run are about 9,550 (run 8 `export.units.total`, run8-result.md:17). The Spark default cap is 10,000, split 4000/500/500/4000/1000 (agent-report-spark-engineer-k26-exports-args.md:53). So the L4 total of 10,000 across all runs cannot be met by embedding every unit. The embedding command must cap per run (for example about 2,000 for A and the rest for B). I did not find where that cap is set (worker flag or the `SCHOLARCHAIN_SPARK_MAX_SEMANTIC_SUMMARIES` override). It is unverified.
- Run label: made at run time as `<id>-<commit12>-<UTC>` (emr-pipeline.sh:90). Nothing to set.

Prerequisite for the slice itself (blocks D1): the committed rule has only three nested year tiers (datasets/subsets/rule.yaml:114-116). The smallest, 2024, has 56,345 works (venue-proposal.md Option D table). make_dblp_subsets.py:76-80 refuses non-nested tiers. A ~10k tier therefore needs a rule and script change (dataset-engineer), a new dataset-manifest entry, the cut tier file, and a human upload to the raw bucket under `.../subsets/<SLICE>/dblp-<SLICE>.xml.bz2`. It is not a manifest edit.

2. D3: what changes in exp-b-burst.json for A6

- :3 `id`, :35 `outputPrefix`, :4 `title`. "burst" and "managed scaling" are the wrong frame (A6: resource scaling, not elasticity). Use two manifests, since one manifest cannot hold two sizes. Examples: exp-b-scale-2core and exp-b-scale-4core. The id must match the file name. Only phase-13 and phase-14 evidence docs mention exp-b-burst, so a rename breaks no script.
- :36 `runner` and :42-45 `configuration`: slice tier-main (101,934 works) becomes the ~50k input, which is tier-small (56,345 works) under D1. This is the same slice and profile in both B manifests.
- :7-12 `limits`: currently 2..4. Each B manifest pins min = max (2/2 and 4/4, or 2/2 and 6/6 for the pair in question 3). The runner refuses a live policy that differs from the manifest unless SET_SCALING=yes (emr-pipeline.sh:101-103). It then applies the manifest limits and clamps MaximumCore and MaximumOnDemand to the max (:106-111). That is a human AWS write, and Terraform shows it as drift. The human's `plan.sh` flag (D3) would make the policy and the node count start correct, so no put is needed. A minimum of 4 with 2 core nodes would rely on managed scaling to add 2 task nodes after launch. I did not verify that EMR scales up to the minimum immediately, and task nodes arrived about 20 minutes after the start in runs 7 and 8. So "fixed" 4 should be 4 core nodes at creation.
- :13-16 `cost`, :17-23 `costBasis`, :24 `durationCapSeconds` (9000): recompute per size (section 4). :5, :52 repeat the m5.large and "8 GiB ER heap" text, and :18 and :21 use the old rates.
- Comparison rule (A6: same input, same jar, same configuration, only the size differs). The pipeline record already carries `commit`, `artifactSha256`, `stageArgumentFileSha256`, `configurationHash` and `dataset`. Both runs must use the same commit, the same SCHOLARCHAIN_PACKAGE_RECORD and upload (jars), the same stage-arg directory, and the same slice file. They differ only in run label, which sets the pipeline run ID (run-bounded-pipeline.sh:333 hashes the label). Put this rule in `configuration.comparisonRule` and compare those fields in the derived table. L2: all manifests, the plan.sh flag and any slice change are committed first. Then package once at that HEAD, upload once, and run both sizes (and A) without repackaging.
- :53-54 `dependencies`. Replace "same cluster if up" with: a separate cluster per size (the size is a Terraform input), and terminate between runs.

3. D3 meaningfulness, 2 core versus 4 or 6 core at 56k works

Per-stage times, run 8 (EMR step times, 23:31:47Z to 00:10:06Z; list-steps):
- j01 107 s, j02 2 s (no-op), j03 70 s, j04 58 s, j07 54 s, j08 64 s, j05 118 s, j06 42 s, j09 140 s, ER 56 s. These sum to about 709 s.
- Hadoop plus ER wall time, 17:31:47 to 17:47:54 local, is 16 m 07 s. About 4 min of that is gaps between steps (Step Functions poll and step start), which is fixed overhead.
- spark 18 m 44 s (23:48:00 to 00:06:44). Per-job time: job1 103, job2 53, job3 15, job4 195, job6 136, job7 10, job8 k-core 124, job5 321, job9 14, job10 24, job11 92, total 1,085 s (run8-result.md:13).
- exports 3 m 16 s (driver 175 s, :12).
- Run 7: Hadoop and ER were also 16 to 17 min (j01 to ER ended 16:49Z, and Spark ran 20 m 10 s, decisions.md).
- Cluster start (created to ready) took 4 m 20 s in run 8 (23:22:52 to 23:27:12) and about 4 m 45 s in run 7. A further 4.5 min passed from ready to first step in run 8.

YARN and CloudWatch for run 8 (5-min Min/Max):
- MemoryTotalMB was 24,576 with 2 core nodes and 36,864 with 3, so 12,288 MB of YARN memory per m5.xlarge node. The primary is not a NodeManager. The EMR default is 4 vcores per node (assumed, see assumptions).
- ContainerPending max was 3 (23:32Z), 3 (23:37Z), 40 (23:42Z, j05, j06, j09), 14 (23:47Z), 19, 26, 53 (00:02Z), 14, 0. Pending containers never reached zero between 23:32Z and 00:12Z, so run 8 did have pending containers.
- YARNMemoryAvailablePercentage minimum was 0 during Hadoop and 1.7 from 23:47Z onward. YARN memory was fully allocated for the whole pipeline.
- ContainerAllocated max was 7 during Hadoop and 3 during Spark. That is about 36 GB, so about one container per node, and it implies 2 executors plus the AM. Pending was 19 to 53 during Spark, so Spark wanted more executors than YARN had.
- Managed scaling: the TASK node was ready at 23:48:30Z, so Hadoop ran on 2 core nodes and Spark and exports ran on 3. TotalNodesRequested reached 4 at 23:57Z and 00:02Z, but TotalNodesRunning stayed 3. I do not know why the second task node never arrived.
- Metrics note: TotalNodes counts core and task only, so the cap is 4 non-primary nodes (README.md:88 and :120 agree).

Interpretation (estimates, not measurements):
- Fixed overhead: cluster start (about 4.5 min), step gaps (about 4 min), per-job JVM and scheduling floor (each Hadoop job 42 to 140 s even though the input is small), ER (56 s on the primary alone, not scalable), k-core's 17 sequential rounds (job8 124 s, latency-bound), and the exports driver sort.
- Scalable: memory-bound shuffles and joins in Spark (jobs 4, 5, 6 total about 650 s), and Hadoop mapper and reducer waves (pending 40).
- Because YARN memory is saturated and pending queues are non-zero in both phases, 2 core versus 4 core should give a measurable difference. I expect the pipeline to drop roughly 20 to 30 percent, about 10 to 14 min of a 45 to 50 min wall time. Hadoop and ER would drop 1 to 3 min, and Spark 4 to 8 min.
- 2 core versus 6 core adds only another 3 to 5 min, from diminishing returns on the fixed parts.
- Recommended pair: 2 versus 4 core. Per the cost estimates it is cheaper than 6 core, and it fits managed scaling's max of 4 (it needs one guard change, not two). 2 versus 6 doubles the worst-case cost for a small extra gain. 2 versus 4 core is a meaningful 2x difference. The pair would still show only a modest speedup, and that must be reported as a limit.
- Run 8 is not a clean 2-core baseline, because it used 3 nodes for Spark. Run 7 is the same. Do not use either as a B size.

Terraform guards (infra-engineer's files):
- infra/terraform/modules/emr/variables.tf:71 `core_instance_count <= 2` and :88 `managed_scaling_max_units <= 4`. `core_instance_count = 4` needs the first guard raised, plus a human cost approval (the escalation policy lists it as an expensive scale change). 6 needs both raised.
- modules/emr/main.tf:93-96 sets `maximum_core_capacity_units = var.core_instance_count`. A pinned min = max = 4 with 4 core works through that.
- The root variable also has an m5.xlarge-only allowlist (README.md:793). The plan.sh flag must write the pinned policy into the signed plan record. scripts/plan.sh currently has only --analytics, --runtime, --name, --out-dir, --require-clean, --emr-primary-type and --neptune-instance-class.

4. Cost with today's numbers (all estimates, not billed)

Rates: m5.xlarge $0.24 per node-hour (EC2 $0.192 + EMR $0.048, README.md:120), EBS about $0.02 per node-hour, NAT $0.05 per hour. Cluster hours run from created to terminated, not only the pipeline.

Reference points: run 8 was 0.901 h and 3.11 instance-hours, $0.75 (cost-log.md:46-48). Run 7 was $0.83.

| Run | Pipeline wall (est.) | Cluster life (est.) | Nodes | $ per h incl. EBS and NAT | Estimated cost |
|---|---|---|---|---|---|
| A at ~10k, 2 core | 25 to 30 min | about 40 min (0.67 h) | 3 | 0.72+0.06+0.05 = 0.83 | about $0.55 |
| B-small, 2 core (56k) | 45 to 50 min | about 60 min | 3 | 0.83 | about $0.83 |
| B-large, 4 core (56k) | 33 to 38 min | about 50 min (0.83 h) | 5 | 1.20+0.10+0.05 = 1.35 | about $1.12 |
| B-large, 6 core (56k, if chosen) | 30 to 34 min | about 47 min | 7 | 1.68+0.14+0.05 = 1.87 | about $1.46 |

- A estimate: Hadoop and ER mostly floor-bound at about 11 to 13 min, Spark about 8 to 12 min, exports about 2 to 3 min. This is a guess from per-stage floors, not a measurement. A and B-small are about 2/5.6 to 1 times run 8's duration.
- B-small is slower than run 8 because it never gets the 3rd and 4th nodes. B-pair total about $2.0 with 4 core, about $2.3 with 6.
- Suggested hard ceilings: A $1.50 and each B $2.00 (about 2x the estimate, covering a late termination), with the duration cap 5400 to 7200 s.
- A plus both B runs is about $2.5 EMR in total. Neptune load, runtime window, Voyage and the demo are separate, and the human holds the $20 gate (L11).

5. Inconsistencies in the plan, manifests and L-rules

- R1: no ~10k slice exists or can be cut by the current rule (rule.yaml:114-116, make_dblp_subsets.py:76-80). It needs a dataset-engineer change, a human upload, and a letters-only slice name (emr-pipeline.sh:71). That regex is mine to fix.
- R2: A4 and L3 want enrichment coverage per source for both runs. The dblp-only profile has no enrichment (profile.json: j02 is a no-op, j02-source-normalize.json). The enriched profile allows only tier-main (scripts/emr/stage-args/enriched/profile.json:4, emr-pipeline.sh:72), and the enrichment files hold only tier-main DOIs. So the human's plan (A on the new tier, B on tier-small, both dblp-only) cannot give per-source coverage. Choices: (a) record "not applicable under dblp-only" and state the A4 shortfall; (b) extend the enriched profile to the new tiers (infra-engineer, plus a check that the tier-main enrichment files cover a subset slice).
- R3: L4 total 10,000 vectors against about 9,550 semantic units per run (run8-result.md:17, default cap 10,000). The embedding cap per run is not in either manifest, and the split must be fixed somewhere. Only one B size needs to be loaded and embedded, but A2 asks for Neptune, DynamoDB, S3 Vectors and the HTTP service on "each" of the 10k and 50k runs, which the two B graphs would double.
- R4: Terraform guards block 4 and 6 core (variables.tf:71, :88); `maximum_core_capacity_units = core_instance_count`. The plan.sh flag, the README cost table and the per-size pinned policy all belong to infra-engineer. Needs human cost approval.
- R5: A's "minimum capacity" (manifest 2/2) conflicts with L3 text that managed scaling may act as extra evidence (A is not required to be pinned). Decide.
- R6: Stale text: exp-a and exp-b describe m5.large, the open ER-heap decision, and old rates (exp-a :5, :18, :52; exp-b :5, :18, :52). emr-pipeline.sh:29-33 default node-hour 0.12 is wrong for m5.xlarge. Set SCHOLARCHAIN_EXP_EMR_NODE_HOURLY=0.24 in the run command, or I change the default. Neither manifest has `limits.ecsMaxTasks` problems (0), and maxConcurrency 1 is fine.
- R7: The exports stage and the K22/K27 changes are in the pipeline but not in the experiment manifests' approvedCommit (a35a919, phase-13). It is an ancestor, so allowed, but the recorded commit should equal the packaged HEAD.
- R8: A6 says B uses "50k". Tier-small is 56,345, which is about 50k and fits. The current exp-b tier-main at 101,934 does not.
- R9: Two B sizes from one cluster is impossible (size is a Terraform input), so each B run needs its own analytics-on apply and cluster. EMR must be off between them (L11).
- R10: Known risk for Phase 15 scale: 38 WindowExec "No Partition Defined" warnings in the exports driver (run8-result.md:12, :25). Not tuned during a run (law 3).
- Decision F (all AWS writes human): each run command (run-experiment.sh with the admin profile), any put-managed-scaling-policy, the tier upload, plan, apply and cluster termination. I would return BLOCKED-ON human with the exact command for each. Also note: guard F1 blocks `--profile dblp-only` on any agent command line (docs/agents.md, False blocks), so I can only run `--help` on these scripts.

Failed runs: none (nothing was run).

---
Orchestrator notes (not part of the agent's report):
- Read-only planning answer (2026-11-25/26, before any Phase 15 work).
- R10 is already decided (Phase 14 window audit: leave the warnings); the agent did not have that audit in its brief.
- The orchestrator confirmed the dblp-only profile has `"slices": null` and the core_instance_count guard (1..2).
