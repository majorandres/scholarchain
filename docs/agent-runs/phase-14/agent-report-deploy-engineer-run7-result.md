STATUS: COMPLETE
OWNER: deploy-engineer
WORK ORDER: Phase 14, AP7 run 7 (`ap7-tier-small-7`): read-only verification after the human's report, then update my report file.

Cluster check (done first): `j-01516653US0PWGNTJM53` is TERMINATED, so nothing needed to be left alone. There is no other active EMR cluster.

FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/reports/deployments/2026-11-23-course.md (rewritten whole; every earlier section kept. I added the "Run 7 (ap7-tier-small-7) result" section and the run-7 cost row. I also updated the status line, plan row 10, the AP7 run paragraph, the Alarms and Rollback notes, and the NAT and total-cost paragraph.)
COMMANDS RUN (all read-only, `scholarchain-ro`):
- `aws emr describe-cluster`, `list-clusters --active`, `list-instances`, `list-steps`. `list-instance-groups` is not a subcommand of this CLI and gave an error.
- `aws s3 ls` and `aws s3 cp ... -` piped to `zcat` or `sed` for driver stdout and stderr and for run-manifest.json and load-manifest.json. The bucket names were captured into shell variables and never printed.
- `grep`, `sed`, `wc` and `cat` on the records dir and on scratchpad copies.
- The scratchpad copies were written by shell redirection into the session scratchpad, outside the repository. No `cp` anywhere. No AWS write.
TEST RESULTS: not applicable.
VALIDATION RESULTS: see the findings below.

1. Cluster `j-01516653US0PWGNTJM53`
- State TERMINATED, reason code `USER_REQUEST` ("Terminated by user request").
- Timeline (UTC): created 16:19:25.7Z, ready 16:24:10.9Z, ended 17:21:16.8Z. That is 1.031 h from creation and 0.952 h from ready.
- The spark step ended 17:09:33Z, so the cluster sat with no step for about 11.7 minutes before the terminate.

2. Instances and cost
- Four m5.xlarge ON_DEMAND instances, all TERMINATED:
  - MASTER (inferred from the single-instance group): created 16:19:34.9Z, ready 16:23:15.2Z, ended 17:20:14.1Z.
  - CORE x2: created 16:19:34.9Z, ready 16:23:49.1Z, ended 17:20:14.1Z.
  - TASK x1 (managed scaling): created 16:47:54.1Z, ready 16:50:01.0Z, ended 17:12:46.5Z. This is the only TASK node.
- Instance-hours: 3.45 from created (3.03 for MASTER and CORE, 0.41 for TASK). 3.21 from ready.
- Estimated cost at $0.24 per instance-hour: about $0.83 from created, about $0.77 from ready. NAT and EBS are extra. This is an estimate and I did not re-derive the rate.
- Cumulative EMR estimate is about $4.0 plus NAT (about $1.1), against the $9 bound (K25).

3. Pipeline record and steps
- Execution `pipeline-2f899a8e90c2-20261124T163400Z`, 16:34:00Z to 17:14:26Z, finalState SUCCEEDED, stoppedByScript false, error and cause empty. Commit is `2f899a8e90c2e858aff7773d2dd66efd523b5fc1`.
- `runIdsFound` holds one ID, the Spark graph run: `sc-run-v1-eab9ab34e0ad26ebb7e4437d3afe1013702754daccef11ecfd292505ebd5f9e8`.
- The pipeline record has no per-stage times. The EMR steps, all COMPLETED (UTC):

| Step | Start | End |
|---|---|---|
| j01-dblp-extract | 16:34:00 | 16:35:55 |
| j02-source-normalize | 16:35:59 | 16:36:01 |
| j03-exact-identifier-index | 16:36:59 | 16:38:05 |
| j04-exact-identifier-join | 16:38:58 | 16:39:54 |
| j07-publication-team | 16:39:55 | 16:40:51 |
| j08-coauthor-pair-expansion | 16:40:59 | 16:42:01 |
| j05-blocking-key | 16:42:02 | 16:44:00 |
| j06-candidate-join | 16:44:05 | 16:44:45 |
| j09-graph-candidate-export | 16:45:10 | 16:47:52 |
| entity-resolution | 16:48:16 | 16:49:12 |
| spark | 16:49:22.9 | 17:09:33.0 (20 m 10 s) |

4. Spark per-job timings
- The driver stdout and stderr have no per-job duration lines. The durations are in the run manifest's `timingsMillis`:

| Job | Seconds | Run 6 |
|---|---|---|
| canonical | 99.2 | 3 min |
| coauthor graph | 52.2 | 2 min |
| metrics | 15.8 | 1 min |
| components | 218.7 | 18 min |
| communities | 154.6 | 5 min |
| bridges | 12.1 | 1 min |
| kcore | 136.1 | cancelled |
| paths | 346.2 | not given |
| temporal comparison | 14.0 | not given |
| semantic summaries | 27.4 | not given |
| exports | 94.9 | not given |

- The eleven jobs sum to about 19.5 min.
- I do not know why components fell from 18 min to 3.6 min. No cause assessed.

5. k-core rounds
- The driver stdout has 17 `kcore round` lines, rounds 2 to 18. There is no line for round 1.
- Rows changed: 78572, 27348, 11878, 5568, 2738, 1340, 716, 458, 286, 182, 112, 58, 26, 14, 8, 4, 0.
- The trend falls monotonically, and the last line is `kcore round 18: 0 rows changed`.
- stdout also ends with `all invariants hold: true`.

6. Run manifest
- `job8.rounds` = 18. `methods.kcore.method` is "distributed h-index iteration (Lu et al. 2016), checkpointed each round; job8.rounds counts the degree pass plus the h-index sweeps, including the final sweep that changes nothing".
- `metricVersion` is `spark-metrics-v1`, `graphVersion` is `spark-graph-v1`, `sparkVersion` is `3.5.8-amzn-0`, and `commitSha` equals HEAD. There is no key named `SparkVersions`; the field is `sparkVersion`.
- Expected relation: lines + 1 for the degree pass = job8.rounds. Observed: 17 + 1 = 18, so there is no mismatch. I did not read the source to confirm that the degree pass is round 1.

7. Next-step inputs
- `load-manifest.json` exists, but at the graph run root, not under `export/`. It is 20,356 bytes. `run-manifest.json` is 37,407 bytes.
- The run prefix has no `export/` key.
- `semantic-units/collaboration-community.jsonl` DOES NOT EXIST. None of the 2,750 keys under the graph run prefix contains `jsonl`, and there is no `semantic-units/` prefix.
- The Spark run wrote `semantic-summaries/` instead. It holds Parquet parts and a `_SUCCESS`, for summary types community (64 parts), path (24), researcher (64) and work (64).
- The K1 embedding input path in the work order therefore does not match what the Spark run wrote. I did not read the loader or embedding code, so I do not know whether a later step is meant to produce the jsonl. This needs routing to the owner of the loader, embedding and semantic-unit export (the work order does not say who).

ASSUMPTIONS:
- The cost rate is $0.24 per m5.xlarge-hour, as given in the work order.
- The MASTER, CORE and TASK roles are inferred from instance counts per group, because `list-instance-groups` is unavailable.
- Run 6 timings are the work order's figures.

RISKS:
- The jsonl and `export/` mismatch above may block the loader and K1 embedding steps.
- NAT is still running (about $0.05 per hour).
- `Billing_Alarm` is still in ALARM (pre-existing, K5). I did not re-check alarms this run.
- Two guard false blocks occurred and I did not work around them. One was a grep pattern with `.*` as a whole segment (K1). The other was a pattern containing `export` after a `|` (K2). I used different literal reads. The Grep tool was also not available in this session.

MANUAL ACTION REQUIRED: the human decides on the missing `semantic-units/collaboration-community.jsonl` and `export/load-manifest.json`, then runs the loader (ECS task, runtime toggle on). Run 7's cluster is already terminated.
BLOCKED-ON OWNER: none for this verification. (Orchestrator routing needed for the jsonl path question.)
BLOCKED-ON EVIDENCE: none.
NEXT GATE: the human or orchestrator resolves the expected-versus-actual input path for the loader and K1 embedding, then the runtime-on plan, preflight and loader run.

Deployment record: commit `2f899a8e90c2e858aff7773d2dd66efd523b5fc1`, plan `p14-ap7-analytics-on-9`, sha256 `57e580f4a45f2492032d00d024d399992f73c7b4ac3dabfdd6f3881b0eb430c7`, account `<account-id>`, us-east-1, environment course. I did not re-read the deploy record this run.
Revisions and digests: none (all applies are `--no-push`).
Health and smoke results: not applicable (no service, no smoke run).
Alarms: not re-checked this run.
Rollback actions: none.

---
Orchestrator notes (not part of the agent's report):
- The cluster ended by USER_REQUEST at 17:21:16Z, about 12 minutes after the last step, before the 30-minute idle
  timeout. So it was a manual terminate (the human's report carried the unfilled template "[already terminated /
  I terminated it]"), to be confirmed by the human.
- The agent's "different literal reads" after the two guard blocks: the blocks were K1 and K2 false blocks on
  grep patterns; reading the same data with another plain command is the documented workaround class (the Grep
  tool is the named one, and it is not available in this session).
- The agent ran for about 51 minutes (wall time).
- The input-path mismatch (item 7) is routed to spark-engineer as a read-only question (owner of ExportJob).
