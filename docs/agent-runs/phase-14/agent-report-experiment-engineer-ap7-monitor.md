# experiment-engineer — AP7 monitoring reports (verbatim, one section per check)

## Check 1

STATUS: COMPLETE (check 1 of the AP7 monitoring; the run is in progress, no failure)
OWNER: experiment-engineer
WORK ORDER: Phase 14 AP7 first read-only monitoring check, execution pipeline-5bce77e7b5b5-20261123T205957Z
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: read-only only, with AWS_PROFILE=scholarchain-ro under timeout: emr list-clusters, describe-cluster, list-steps; stepfunctions list-state-machines, list-executions, get-execution-history; s3 ls and s3api head-object on the raw bucket. I also read upload-record.json. Bucket names and ARNs went into shell variables only and were never printed.
TEST RESULTS: not applicable
VALIDATION RESULTS:
1. Slice object: exists at raw/dblp/dblp.xml.2026-11-01/subsets/tier-small/dblp-tier-small.xml.bz2, 7189056 bytes, which is the expected size. It was written 14:57:59 (-06:00). The account has two buckets whose name contains "raw", and the slice is in one of them. (My first head-object guessed the other one and got a 404. That 404 is my guess, not a missing upload.)
   upload-record.json: schema upload-record@1, commit 5bce77e7b5b5e0b8f5c6f0d9a7e7a321c7215095, imageTag 5bce77e7b5b5, created 2026-11-23T20:59:32Z. Jar sha256 hadoop dc5a22c4..., ER 60ef7cf9..., spark 2f16da01... Wrapper sha256 hadoop-job.sh 8d822e4a..., er-resolve.sh 05667cd2... Key prefixes jars/5bce77e7b5b5/ and wrappers/5bce77e7b5b5/.
2. Step Functions: execution pipeline-5bce77e7b5b5-20261123T205957Z is RUNNING, started 14:59:57.610 (-06:00) = 20:59:57Z. Current state J01DblpExtract. Its history shows TaskScheduled, TaskStarted and TaskSubmitted at 14:59:57.6 to .8, so the EMR step was submitted.
3. EMR cluster j-075061527YC3SAC0YT6J is WAITING (ready 14:57:41 -06:00, created 14:52:55). list-steps shows one step: j01-dblp-extract, id s-0789382DN77BI4WMG8C, PENDING, with no start or end time yet. This check was within seconds of the submission.
4. Step log read: not tried, because no step has finished.
5. No FAILED or CANCELLED step.
ASSUMPTIONS: the cluster id and the execution name came from the active-cluster listing and from the coordinator's message. I assume j-075061527YC3SAC0YT6J is the only active cluster (list-clusters --active returned one).
RISKS: the 7200 s bound ends at about 22:59:57Z (16:59:57 -06:00). The cluster costs about $0.72 per hour (K9) and has been up since 14:52:55 -06:00. The ER step is still the heap risk, now on m5.xlarge for every node.
MANUAL ACTION REQUIRED: none now.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: check 2 in 10 to 15 minutes (about 15:15 to 15:20 -06:00). I will list steps and durations, read the first finished step's log in the logs bucket (the first test of whether scholarchain-ro can read it), and report counters.

Running step table (times -06:00, 2026-11-23):
| # | Step | State | Start | End | Duration |
|---|---|---|---|---|---|
| 1 | j01-dblp-extract | PENDING (check 1) | - | - | - |
| 2 | j02-source-normalize (no-op) | not submitted | - | - | - |
| 3 | j03-exact-identifier-index | not submitted | - | - | - |
| 4 | j04-exact-identifier-join | not submitted | - | - | - |
| 5 | j07-publication-team | not submitted | - | - | - |
| 6 | j08-coauthor-pair-expansion | not submitted | - | - | - |
| 7 | j05-blocking-key | not submitted | - | - | - |
| 8 | j06-candidate-join | not submitted | - | - | - |
| 9 | j09-graph-candidate-export | not submitted | - | - | - |
| 10 | entity-resolution | not submitted | - | - | - |
| 11 | spark | not submitted | - | - | - |

Run record so far: commit 5bce77e7b5b5e0b8f5c6f0d9a7e7a321c7215095, snapshot dblp.xml.2026-11-01, slice tier-small, run label ap7-tier-small-1, Region us-east-1, start 20:59:57Z. Raw result locations: /tmp/claude-1001/phase-14-records/upload-record.json (read); pipeline-record.json is not written until the script ends. Failed runs: none.

## Check 2

STATUS: COMPLETE for check 2. The run is still in progress. One anomaly needs the human's attention: j01 is still PENDING 19 minutes after it was submitted.
OWNER: experiment-engineer
WORK ORDER: Phase 14 AP7 monitoring check 2, execution pipeline-5bce77e7b5b5-20261123T205957Z
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: read-only with AWS_PROFILE=scholarchain-ro under timeout: stepfunctions list-state-machines, list-executions, get-execution-history; emr describe-cluster, describe-step, list-steps, list-instances; s3api list-buckets and s3 ls --recursive on the logs bucket. `emr list-instance-groups` does not exist in this CLI, so it returned a validation error. Bucket names were not printed. I did not retry the two AccessDenied EMR calls.
TEST RESULTS: not applicable

VALIDATION RESULTS
- Check time: 2026-11-23T21:19:12Z, which is 19 min 15 s after the execution start (20:59:57Z).
- Step Functions: execution RUNNING, stopDate None. The latest history events are unchanged since 14:59:57.8 -06:00: TaskScheduled, TaskStarted and TaskSubmitted for state J01DblpExtract. Nothing has moved since.
- EMR list-steps shows one step: j01-dblp-extract (s-0789382DN77BI4WMG8C), PENDING. Its CreationDateTime is 14:59:57.8 -06:00 and it has no start or end time. describe-step: ActionOnFailure CANCEL_AND_WAIT, an empty StateChangeReason, jar command-runner.jar. No RUNNING step exists.
- The cluster is WAITING with the message "Cluster ready to run steps." StepConcurrencyLevel is 1 and AutoTerminate is False.
- Instances: three, all RUNNING, all m5.xlarge (matches 1 primary + 2 core).
- Logs bucket: scholarchain-ro can list it. There are 110 objects under the cluster id (about 20 are the node-level folders, plus provisioning, bootstrap-actions, hadoop-yarn and spark application logs for the three nodes). The `steps/<step-id>/` folder does not exist, so no step has started. Because no step finished or even started, I could not test reading a step's stderr or syslog. I only confirmed the bucket is listable. I did not try to download any object.
- Counters: none, because no step ran. No FAILED or CANCELLED step.

ASSUMPTIONS
- The cluster is j-075061527YC3SAC0YT6J. It is the only active cluster.
- A step that has been PENDING 19 min on a WAITING cluster with concurrency 1 and no running step is not normal. EMR normally starts a PENDING step within seconds. I do not know the cause. I have no evidence on which of these it is: a hung step runner on the primary node, a bootstrap step that did not finish, or a service-side delay. I did not read the primary node's YARN or daemon logs, because that needs a download and a longer look.

RISKS
- The cluster costs about $0.72 per hour (K9) while it waits, and it has been up since 14:52:55 -06:00, so about 27 minutes so far. IdleTimeout is 1800 s. A PENDING step counts as idle time for EMR, so the cluster may auto-terminate about 30 minutes after it became idle (about 15:28 -06:00, in roughly 9 minutes). If that happens, the Step Functions task fails and the execution ends FAILED. That would be a result to record, not to hide. Do not restart before the cause is known: the rerun label must be new (ap7-tier-small-2), and a new EMR cluster would be a new approved plan.
- The state machine step timeout is 3600 s, so Step Functions would not fail this by itself for another 40 minutes. The script's bound is 7200 s.

MANUAL ACTION REQUIRED (a suggestion, for the human to decide): in the console or with the admin profile, look at step s-0789382DN77BI4WMG8C. For example `aws emr describe-step --cluster-id j-075061527YC3SAC0YT6J --step-id s-0789382DN77BI4WMG8C` and `aws emr list-steps --cluster-id j-075061527YC3SAC0YT6J`, and the cluster's step log folder, if any. If it is still PENDING after one more check, the next options are: wait for the script's 7200 s bound (it stops the execution because of `--stop-on-timeout`), or stop the execution and cancel the step now (an AWS write: `aws emr cancel-steps` and `aws stepfunctions stop-execution`). Cancelling or stopping is the human's call, since the human owns the cost bound.
BLOCKED-ON OWNER: none for monitoring. The cause, if it is an EMR service or cluster configuration issue, may need infra-engineer or the human.
BLOCKED-ON EVIDENCE: j01 PENDING 19 min, no `steps/` log folder, as above.
NEXT GATE: check 3 in about 5 minutes (not 10 to 15), because of the idle-timeout risk. I will re-list steps, check the cluster state, and if the cluster has terminated, read the termination reason (`describe-cluster` StateChangeReason) and record the failed run.

Running step table (times -06:00, 2026-11-23; check 2 at 15:19:12)
| # | Step | State | Start | End | Duration |
|---|---|---|---|---|---|
| 1 | j01-dblp-extract | PENDING since 14:59:57 (19 min) | - | - | - |
| 2 to 11 | j02, j03, j04, j07, j08, j05, j06, j09, entity-resolution, spark | not submitted | - | - | - |

Run record so far: commit 5bce77e7b5b5e0b8f5c6f0d9a7e7a321c7215095, snapshot dblp.xml.2026-11-01, slice tier-small, label ap7-tier-small-1, Region us-east-1, start 20:59:57Z, cluster created 14:52:55 -06:00 and ready 14:57:41 -06:00, 1 + 2 m5.xlarge. Raw results: /tmp/claude-1001/phase-14-records/upload-record.json (read). pipeline-record.json is not yet written. Failed runs: none so far.

## Check 3 (diagnosis)

STATUS: COMPLETE (check 3, diagnosis only). The run is not progressing. No step has started, and I found a likely cause on the primary node. No AWS change was made. Nothing was written to the repository (log copies are in /tmp/claude-1001/phase-14-exp/logs/).
OWNER: experiment-engineer
WORK ORDER: AP7 monitoring check 3, execution pipeline-5bce77e7b5b5-20261123T205957Z. Diagnose why j01-dblp-extract (s-0789382DN77BI4WMG8C) is PENDING on a WAITING cluster.
FILES CREATED: none in the repository
FILES MODIFIED: none
COMMANDS RUN: read-only. With scholarchain-ro and timeout: emr describe-cluster, list-steps; stepfunctions list-state-machines, list-executions, get-execution-history; s3 ls and s3 cp from the logs bucket (5 small objects) into /tmp/claude-1001/phase-14-exp/logs/; gunzip and grep there. `emr list-bootstrap-actions` does not exist in this CLI. My first attempt was blocked by the guard (W4: `mkdir -p $D` with a shell variable as a write target). I did not work around it. I reran the same read-only commands with literal paths, which is the documented workaround for that false block.
TEST RESULTS: not applicable

VALIDATION RESULTS

1. Current state (2026-11-23T21:20:20Z, 20 min 23 s after the execution start)
- Cluster j-075061527YC3SAC0YT6J: WAITING, StateChangeReason code None, message "Cluster ready to run steps." It has not auto-terminated.
- Step j01-dblp-extract is PENDING with no start time. The Step Functions execution is RUNNING.

2. Step Functions history (facts)
- The TaskScheduled event has resource `addStep.sync` and resource type `elasticmapreduce`. So the state machine uses `addStep.sync`.
- The TaskSubmitted event is the AddJobFlowSteps response at 20:59:57 GMT with HTTP status headers (the output was cut at 300 characters and I printed nothing else). The step id s-0789382DN77BI4WMG8C comes from that call. The submission worked. EMR accepted the step, and Step Functions is waiting for it to finish.

3. Logs
Scholarchain-ro can read the logs bucket. The key prefix is `emr/<cluster-id>/node/<instance-id>/...`. My first download failed with a 404 because I left out the `emr/` prefix. I then downloaded and read five objects.
- There is no `steps/` folder anywhere under the cluster (fact, also in check 2). No step process was ever started.
- `emr/<cluster>/node/i-00f91c5d22563f068/bootstrap-actions/master.log` (the primary's instance-controller bootstrap log, 269 bytes) contains the lines below. The instance IDs are not secret and 12-digit numbers do not occur in them.
```
2026-11-23 20:54:48,434 INFO  InstanceConfiguratorDoConfigureThread: i-00f91c5d22563f068: new instance started
2026-11-23 20:54:48,465 ERROR InstanceConfiguratorDoConfigureThread: i-00f91c5d22563f068: failed to start. bootstrap action 1 failed with non-zero exit code.
2026-11-23 20:54:52,029 INFO  in-rpc-111: i-0e29374da32dacad3: new instance started
2026-11-23 20:54:52,095 INFO  in-rpc-114: i-04674485f7db4a3ee: new instance started
2026-11-23 20:54:53,768 INFO  in-rpc-111: i-0e29374da32dacad3: all bootstrap actions complete and instance ready
2026-11-23 20:54:54,044 INFO  in-rpc-114: i-04674485f7db4a3ee: all bootstrap actions complete and instance ready
```
  i-00f91c5d22563f068 is the primary node (its logs hold the namenode, resourcemanager and the instance-state of the whole cluster). The two core nodes completed their bootstrap actions. The primary logged a failure of "bootstrap action 1" at 20:54:48 and no "all bootstrap actions complete" line follows for it.
- The `libinstance-controller.log` (console log of the node setup) shows only normal setup lines (mkdir, chown, "Installing ssh key"). It has one `curl: (22) ... 404`, just before "Installing ssh key", that looks like a metadata fetch. I do not know if it matters. It has no error about a step.
- `daemons/instance-state/instance-state.log-2026-11-23-21-15` (97 bytes) says "OS is AL2023: /usr/bin/ruby" and "Sleeping for a random period of time up to 10 minutes". This is the instance-state reporter on the primary sleeping. It is not about the step.
- The YARN resourcemanager log (20:59:58 onward) is only HTTP requests: `GET /ws/v1/cluster/apps?states=RUNNING` returning 200 with length 31 (no apps) and `GET /ws/v1/cluster/nodes`. YARN is up and has no applications. It never received a job. The ResourceManager log was last uploaded at 21:10, so I do not have the last 10 minutes.
- The terraform EMR module has `bootstrap_action` only through the variable `bootstrap_actions`, "None by default". I did not check whether the root passes any. So "bootstrap action 1" is probably an EMR-internal action, not one of ours. This is a guess.
- I found no AccessDenied, "timed out" or step id string in the node logs I read. I did not read the stdout of every log (the 85 KB jstack was not opened).

CAUSE (most likely, labelled)
- Fact: the step was accepted at 20:59:57Z (TaskSubmitted). It has been PENDING for 20 min on a cluster EMR itself reports as WAITING with 3 instances RUNNING. No step process or `steps/` log folder exists. YARN has run no application.
- Fact: the primary node's own instance-controller log records "failed to start. bootstrap action 1 failed with non-zero exit code" for the primary at 20:54:48Z. The cluster nevertheless reached WAITING (ready 20:57:41Z) and the primary's daemons (namenode, resourcemanager, history server and others) are running.
- Guess: the primary's instance controller never finished its start-up (its internal bootstrap action failed), so it never takes steps off the queue. The EMR control plane shows the cluster as WAITING from the service side, but the on-node step runner on the primary is not running. This explains PENDING forever. I cannot confirm it from the logs I have. I do not know why bootstrap action 1 exited non-zero, and its own log (the `bootstrap-actions/1/` stdout and stderr, not present in the bucket listing) was not uploaded.
- Guess about the earlier incident: it may be related to the K10/K11 managed-policy tag problem, for example a missing tag or permission that a primary-node start-up script needs. I have no evidence of that.

RISKS
- Cost is running at about $0.72 per hour (K9) for a cluster that will do nothing. IdleTimeout is 1800 s. A PENDING step may or may not count as activity for it. The state machine step timeout is 3600 s (about 22:00Z) and the script's bound is 7200 s (22:59:57Z, with `--stop-on-timeout`).
- A new run needs a new label and a new apply. Changing the cluster is outside my role.

MANUAL ACTION REQUIRED (the human decides; all are AWS writes)
- Do not wait for the full 2 h. Suggested: cancel the step and stop the execution (`aws emr cancel-steps` for s-0789382DN77BI4WMG8C, then stop the Step Functions execution in the console, or let the human interrupt `run-bounded-pipeline.sh`), then run the analytics-off plan, so the cluster stops costing money. Record this run as FAILED (infrastructure: primary node bootstrap failure), not as a pipeline result.
- Before the next try, the human (or deploy-engineer, read-only) should read the primary node's `bootstrap-actions/` and `provision-node` output through the EMR console or SSM, and the EMR cluster events, to find what "bootstrap action 1" is and why it failed. Whether the cause is in Terraform (infra-engineer) or EMR service is open.
- I can read more logs read-only if you want (the jstack and the setup-devices logs, the 21:15 and later uploads). The next ResourceManager upload is due soon.

BLOCKED-ON OWNER: human (stop and cancel are AWS writes; deciding the retry); infra-engineer if the cause turns out to be in `infra/terraform/modules/emr`.
BLOCKED-ON EVIDENCE: the `master.log` lines above (`emr/<cluster-id>/node/i-00f91c5d22563f068/bootstrap-actions/master.log.gz` in the logs bucket) and the step still PENDING.
NEXT GATE: the human's decision on stopping the run. I stay ready to read logs or check again on request. If the human cancels, I record the failed run: the step id, PENDING for the duration, the cancel time, the cause above, and the cluster's runtime for the cost log (created 14:52:55 -06:00, WAITING at 14:57:41).

Running step table (-06:00, 2026-11-23)
| # | Step | State | Start | End | Duration |
|---|---|---|---|---|---|
| 1 | j01-dblp-extract | PENDING since 14:59:57 (still at 15:20:20, 20 min 23 s) | none | none | - |
| 2 to 11 | j02, j03, j04, j07, j08, j05, j06, j09, entity-resolution, spark | not submitted | - | - | - |

Run record: commit 5bce77e7b5b5e0b8f5c6f0d9a7e7a321c7215095, snapshot dblp.xml.2026-11-01, slice tier-small, label ap7-tier-small-1, Region us-east-1, execution start 20:59:57Z, cluster j-075061527YC3SAC0YT6J (1 + 2 m5.xlarge). Raw results: upload-record.json only. Failed runs: this run is failing as described and must be recorded, not discarded.

## Run 2, check 1

STATUS: COMPLETE (AP7 run 2, check 1). The K14 fix works: j01-dblp-extract reached RUNNING 0.3 s after it was submitted.
OWNER: experiment-engineer
WORK ORDER: AP7 run 2 (ap7-tier-small-2), does j01 reach RUNNING?
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: read-only with AWS_PROFILE=scholarchain-ro under timeout: emr list-clusters, describe-cluster, list-steps; stepfunctions list-state-machines, list-executions, describe-execution, get-execution-history; s3 ls and s3 cp (to stdout, one gzip log) from the logs bucket. Two earlier attempts were blocked by the guard (K1 on a sed pattern with `[^ ]*`, then X1 on a sed pattern with `$` after `)`). I did not work around them. I removed the sed and reran the same read-only calls. No bucket names or ARNs were printed. Nothing was written to the repository.
TEST RESULTS: not applicable

VALIDATION RESULTS (check at 2026-11-23T21:56:10Z, which is 15:56:10 -06:00)
1. Cluster j-0040799MIPST95NE4F5: RUNNING, "Running step". Created 15:47:51.327 -06:00, ready 15:52:38.518 (4 min 47 s to ready). j01-dblp-extract (s-093660732OIWLI47ZKLF): RUNNING, created 15:55:06.860, started 15:55:07.147, no end time yet. Step start came within 0.3 s of the submission. Run 1's step never started.
2. Primary node bootstrap log (`emr/j-0040799MIPST95NE4F5/node/.../bootstrap-actions/master.log.gz`, 271 bytes, uploaded 15:54:53). Fact: it shows the same line as run 1 for the primary:
```
21:49:44,713 INFO  InstanceConfiguratorDoConfigureThread: i-0c4e1a360423eb682: new instance started
21:49:44,742 ERROR InstanceConfiguratorDoConfigureThread: i-0c4e1a360423eb682: failed to start. bootstrap action 1 failed with non-zero exit code.
21:49:49,920 INFO  in-rpc-109... i-0fc60924161ace411 (core): all bootstrap actions complete and instance ready
21:49:51,054 INFO  in-rpc-113... i-069588c054aeea305 (core): all bootstrap actions complete and instance ready
```
   There is no "all bootstrap actions complete" line for the primary. So this log line is not what blocked run 1: it is also there in a run in which the step runs (RUNNING). I recommend K12's evidence text not cite the line as the cause. It is a symptom or a benign line from the primary's first start attempt. The cause stays what K12 and K13 recorded, the missing TCP 9443 egress. That is now consistent with the observed difference (K14 applied and the step starts), but my evidence is only the before-and-after behaviour. This is a fact about the logs, and the cause itself remains the human's finding.
3. Step Functions execution pipeline-eb0d885dd941-20261123T215507Z: RUNNING, started 15:55:06.664 -06:00 (21:55:06Z), no stop time. Current state J01DblpExtract (TaskStateEntered 15:55:06.689, TaskScheduled, TaskStarted 15:55:06.745, TaskSubmitted 15:55:06.896).
4. j01 is RUNNING, so the "still PENDING" question is answered. The step table for run 2 starts below. No step has failed.
ASSUMPTIONS: the only active cluster is j-0040799MIPST95NE4F5. No `steps/` folder is in the logs bucket yet (the grep found only master.log), because step logs are pushed every few minutes. I did not read any step log.
RISKS: ER is still the heap risk (all nodes m5.xlarge). The cluster costs about $0.72 per hour (K9) and has run since 15:47:51. The 7200 s bound ends at 21:55:06Z plus 2 h = 23:55:06Z (17:55:06 -06:00), with `--stop-on-timeout`.
MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: check 2 in 10 to 15 minutes. I will list steps and durations, read the first finished step's logs (stderr or syslog, once they are in the logs bucket) for the Hadoop counters, and report the table. j01 on a 7 MB bz2 should take a few minutes.

Step table, run 2 (times -06:00, 2026-11-23)
| # | Step | State | Start | End | Duration |
|---|---|---|---|---|---|
| 1 | j01-dblp-extract | RUNNING | 15:55:07 | - | - |
| 2 to 11 | j02, j03, j04, j07, j08, j05, j06, j09, entity-resolution, spark | not submitted | - | - | - |

Run record so far (run 2): commit eb0d885dd941999e7633cedb0c586a835b4d380d (tag eb0d885dd941; the full SHA as given in your message), snapshot dblp.xml.2026-11-01, slice tier-small, label ap7-tier-small-2, Region us-east-1, execution start 21:55:06Z, cluster j-0040799MIPST95NE4F5. Raw results: upload-record.json and the (empty) record of run 1 only; pipeline-record.json is not written until the script ends. Failed runs: run 1 (recorded earlier), none in run 2.

## Run 2, check 2

STATUS: COMPLETE (AP7 run 2, check 2). The run is healthy: 8 of 11 steps COMPLETED, j09 is running. No FAILED or CANCELLED step.
OWNER: experiment-engineer
WORK ORDER: AP7 run 2, monitoring check 2 (execution pipeline-eb0d885dd941-20261123T215507Z)
FILES CREATED: none in the repository. Scratch helper: /tmp/claude-1001/phase-14-exp/show.sh (a read-only script that downloads one step log to stdout and filters bucket names, ARNs and 12-digit numbers).
FILES MODIFIED: none
COMMANDS RUN: read-only, AWS_PROFILE=scholarchain-ro under timeout: emr list-steps; stepfunctions list-state-machines, list-executions, describe-execution, get-execution-history; s3 ls on the steps/ folder of the logs bucket; s3 cp of step stdout.gz and of j01's syslog.gz to stdout, gunzipped and filtered. The first listing took the `steps/` folder; no bucket names or ARNs were printed.
TEST RESULTS: not applicable

VALIDATION RESULTS (check at 2026-11-23T22:08:35Z = 16:08:35 -06:00, 13.5 min after the execution start)
1. Step Functions: execution RUNNING, no stop time, no error. Current state: J09 (TaskScheduled, TaskStarted and TaskSubmitted at 16:07:57.6 to .9 -06:00).
2. EMR steps on j-0040799MIPST95NE4F5, all with ids in the table below. j09-graph-candidate-export (s-069079714BT7921CE025) is RUNNING, started 16:07:58.069. The other 8 steps are COMPLETED.
3. Step logs: scholarchain-ro can read the logs bucket (`emr/<cluster>/steps/<step-id>/{controller,stderr,stdout,syslog}.gz`). Fact. stdout holds the job's own counter block (below). The syslog also has the Hadoop framework counters ("Counters: 77" block for j01); I printed only the first part of j01's syslog and did not collect the framework counters (map input/output records, reduce output records) for the other jobs. Logs for j05 and j06 were not uploaded at check time (the logs are pushed in batches every few minutes; step j05 and j06 have no folder yet). stderr.gz is 49 bytes for each (empty). I will read j05, j06 and j09 next check.
4. Hadoop counters (names and numbers, from each step's stdout). Every one of these steps printed `RESULT: PASS ... finished`.
   j01-dblp-extract: INPUT_RECORDS 183056, ACCEPTED_RECORDS 183056, WORKS_EMITTED 56345, MENTIONS_EMITTED 281190, RESEARCHERS_EMITTED 115340, VENUES_EMITTED 362, INSTITUTIONS_EMITTED 19264, AFFILIATION_LINKS_EMITTED 43342, WORK_LINKS_EMITTED 171329, DETAILS_EMITTED 183056, NON_PERSON_HOMEPAGES 11371 (DISAMBIGUATION 11354, GROUP 5, NOSHOW 12), EDITOR_ELEMENTS_NOT_EMITTED 0, REJECTED_RECORDS 2 (REJECT_INVALID_IDENTIFIER 2; INVALID_IDENTIFIERS 2).
   j02-source-normalize: skipped by the profile (no-op, 2.1 s).
   j03-exact-identifier-index: INPUT_RECORDS 452875, ACCEPTED_RECORDS 452875, INDEX_ENTRIES 702881, DBLPNAME_HOMEPAGE_KEYS 125192, DBLPNAME_MENTION_KEYS 252186, DBLPNAME_EXCLUDED_MENTION_NAMES 29004, REJECTED_RECORDS 29004 (REJECT_NON_PERSON_NAME 29004); maxima over 6 tasks: ARXIV_LINK_WORKS_LOADED 0, NON_PERSON_NAMES_LOADED 13230.
   j04-exact-identifier-join: INPUT_RECORDS 702881, ACCEPTED_RECORDS 140915, EXACT_MATCH_GROUPS 140383, EXACT_CONFLICT_GROUPS 532, CONFLICT_RECORDS 532, UNMATCHED_KEYS 260239; max LARGEST_GROUP_SIZE 120.
   j07-publication-team: INPUT_RECORDS 337535, ACCEPTED_RECORDS 56345, TEAMS_EMITTED 56345, AUTHOR_PAPERS_EMITTED 281190, COAUTHORS_TRUNCATED 1685, OVERSIZE_AUTHOR_TEAMS 22, WORKS_WITHOUT_AUTHORS 27, REJECTED_RECORDS 5 (REJECT_REPEATED_AUTHOR_IN_TEAM 5; REPEATED_AUTHOR_NAMES 5); max LARGEST_TEAM_SIZE 133.
   j08-coauthor-pair-expansion: INPUT_RECORDS 56345, ACCEPTED_RECORDS 56345, EMITTED_PAIRS 751715, OVERSIZE_TEAMS 22, OVERSIZE_PAIRS 69106; maxima: LARGEST_PAIR_EXPANSION 8778, LARGEST_TEAM_SIZE 133.
   Cross-checks (facts): WORKS_EMITTED 56345 equals the slice's 56,345 works and TEAMS_EMITTED. EMITTED_PAIRS 751715 equals the 751,715 pairs of `counts.json` quoted in the notes. MAX team 133 equals the notes' max team 133. The counts are consistent with the local slice.
5. Rejects are counted, not dropped: 2 invalid identifiers (j01), 29004 non-person names excluded in j03 (these are mention names counted as rejects), 5 repeated authors (j07). Reject output prefixes were not read (not asked); the counters are what I record.
ASSUMPTIONS: the cluster in use is j-0040799MIPST95NE4F5 and the execution is the one named.
RISKS: ER (entity-resolution) is next after j09 and is the known heap risk (all nodes m5.xlarge). Each step has a 3600 s timeout. The script's 2 h bound ends at 23:55:06Z (17:55:06 -06:00). Cluster running since 15:47:51 -06:00 at about $0.72 per hour (so far about $0.30).
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: check 3 in about 10 minutes. Entity-resolution and spark are the long steps. I will then read j05, j06, j09 and ER stdout and list the durations.

Run-2 step table (times -06:00, 2026-11-23; duration = end minus start)
| # | Step | Step id | State | Start | End | Duration |
|---|---|---|---|---|---|---|
| 1 | j01-dblp-extract | s-093660732OIWLI47ZKLF | COMPLETED | 15:55:07.147 | 15:57:05.749 | 118.6 s |
| 2 | j02-source-normalize (no-op) | s-09532722AIYXYXRFE3LH | COMPLETED | 15:57:10.777 | 15:57:12.881 | 2.1 s |
| 3 | j03-exact-identifier-index | s-03641392Z7EI4BY2ZVT6 | COMPLETED | 15:58:15.049 | 15:59:23.167 | 68.1 s |
| 4 | j04-exact-identifier-join | s-04944353BZR9WSOKR3WQ | COMPLETED | 16:00:09.777 | 16:01:09.904 | 60.1 s |
| 5 | j07-publication-team | s-07566031QPO2BW43IPCG | COMPLETED | 16:02:09.029 | 16:03:05.143 | 56.1 s |
| 6 | j08-coauthor-pair-expansion | s-034664137WJJB5SFMZJT | COMPLETED | 16:03:07.154 | 16:04:13.263 | 66.1 s |
| 7 | j05-blocking-key | s-07241831PA9IJAXG7983 | COMPLETED | 16:05:00.350 | 16:06:58.443 | 118.1 s |
| 8 | j06-candidate-join | s-02810282LNSVGEAO6NDA | COMPLETED | 16:06:59.951 | 16:07:42.037 | 42.1 s |
| 9 | j09-graph-candidate-export | s-069079714BT7921CE025 | RUNNING | 16:07:58.069 | - | - |
| 10 | entity-resolution | not yet | - | - | - | - |
| 11 | spark | not yet | - | - | - | - |
Note: there are gaps of about 45 to 60 s between a step's end and the next step's start (Step Functions polling and EMR step startup). They count toward the wall time and the execution time (13.5 min so far).

Run record so far (run 2): commit eb0d885dd941999e7633cedb0c586a835b4d380d, snapshot dblp.xml.2026-11-01, slice tier-small (sha256 4f923f3a...f128), label ap7-tier-small-2, Region us-east-1, execution start 21:55:06Z, cluster j-0040799MIPST95NE4F5 (created 15:47:51, ready 15:52:38 -06:00). Raw results: /tmp/claude-1001/phase-14-records/upload-record.json (the pipeline-record.json is written by the script at the end). Failed runs: run 1 (recorded earlier); none in run 2.

## Run 2, check 3 (run FAILED at entity resolution)

STATUS: FAILED. AP7 run 2 (ap7-tier-small-2) ended FAILED at step 10, entity-resolution, 12 s after it started. This is a Java version defect, not a heap problem. Steps 1 to 9 passed.
OWNER: experiment-engineer
WORK ORDER: AP7 run 2, monitoring check 3, execution pipeline-eb0d885dd941-20261123T215507Z
FILES CREATED: none in the repository
FILES MODIFIED: none
COMMANDS RUN: read-only with AWS_PROFILE=scholarchain-ro under timeout: emr list-steps, describe-step, describe-cluster; stepfunctions list-state-machines, list-executions, describe-execution, get-execution-history; s3 ls and s3 cp (to stdout, filtered) of step logs via /tmp/claude-1001/phase-14-exp/show.sh; Read-style greps of `scripts/emr/er-resolve.sh` and `scripts/emr/hadoop-job.sh`; `jq` on /tmp/claude-1001/phase-14-records/pipeline-record.json. No bucket names or ARNs were printed.
TEST RESULTS: not applicable

VALIDATION RESULTS (check at 2026-11-23T22:19:17Z)
1. Step Functions: execution FAILED, stop 16:12:02.538 -06:00 (22:12:02Z), error `PipelineStageFailed`. History ends TaskFailed, `PipelineFailed`, ExecutionFailed.
2. The entity-resolution step (s-01667573KZ14M1JEOJQI): FAILED, started 16:11:00.733, ended 16:11:12.853 (12.1 s). EMR FailureDetails: Reason "Unknown Error.", no message. The controller log: "Step failed with exitCode 1 and took 12 seconds".
3. Reason, from the step's stdout and stderr (facts; I did not run anything):
   - stdout: the wrapper's sha256 matched, preflight passed, `node memory 15791 MB, java heap 11053 MB`, the jar sha256 check passed, the destination check passed, inputs: j01 20 objects 37362283 bytes, j04 5 objects 15725138 bytes, j05 24 objects 14597613 bytes, j06 1 object 0 bytes, j07 11 objects 58802594 bytes. `chain input 126487628 bytes, free disk 28129767424 bytes`. Step 5/7 copy-in finished, step 6/7 `resolve: org.scholarchain.entityresolution.cli.Main resolve (heap 11053 MB)` started. It ended with: `RESULT: FAIL resolve failed with exit code 1 (exit 137 or 3 can mean the heap was too small)`.
   - stderr (the key line): `Error: A JNI error has occurred ... Exception in thread "main" java.lang.UnsupportedClassVersionError: org/scholarchain/entityresolution/cli/Main has been compiled by a more recent version of the Java Runtime (class file version 61.0), this version of the ...` (the rest of the line is cut off in the log at "this version of the"). Class file version 61.0 is Java 17. The stack frames (`sun.misc.Launcher$AppClassLoader`, `URLClassLoader`) show the JVM that ran it is Java 8. So `er-resolve.sh` ran `java -Xmx...m ... -cp <er jar> ...` (line 255 of `scripts/emr/er-resolve.sh`), and on this EMR node the `java` on the step's PATH is Java 8, not the Corretto 17 that CLAUDE.md names as the runtime. The Hadoop job wrapper `hadoop-job.sh` has no `java` command (it uses `hadoop jar`, which runs the Hadoop-configured Java), which is why j01 to j09 were fine.
   - This is not out-of-memory (exit 3 or 137): the exit code is 1 and the heap was never reached.
4. Counters for the steps that finished (all from stdout, all `RESULT: PASS`):
   - j05-blocking-key: INPUT_RECORDS 354551, ACCEPTED_RECORDS 354551, BLOCK_KEYS_EMITTED 371567, BLOCKS_EMITTED 10253, BLOCK_MEMBERS_EMITTED 116671, DUPLICATE_MEMBERS 11344, EXACT_GROUP_MEMBERS_COLLAPSED 125075, SINGLETON_BLOCKS 101461, OVERSIZE_BLOCKS 9, REKEYED_BLOCKS 9, REKEYED_MEMBERS 17016. Maxima: LARGEST_GROUP_SIZE 2100, LARGEST_BLOCK_BEFORE_REKEY 2100, LARGEST_BLOCK_AFTER_REKEY 902, LARGEST_OVERSIZE_BLOCK 0. Two block-size histograms follow (before and after the rekey), for example a total 88252 blocks of size 1 before the rekey and 101461 after.
   - j06-candidate-join: INPUT_RECORDS 10253, ACCEPTED_RECORDS 10253, SAME_SOURCE_PAIRS_SKIPPED 8385237, SAME_WORK_PAIRS_SKIPPED 725. There is no candidate pair counter in stdout, and the ER input shows `j06-candidate-join objects=1 bytes=0`: the j06 output is one empty object (zero candidate pairs written). That is a fact from the ER preflight, and I do not know if it is correct for a DBLP-only slice (DBLP names are all the same source, so SAME_SOURCE_PAIRS_SKIPPED 8385237 is what filtered every pair). It is worth the dataset and hadoop owners' look, because it means entity resolution would have had no fuzzy candidates to resolve.
   - j09-graph-candidate-export: INPUT_RECORDS 1986443, ACCEPTED_RECORDS 1986443, EXPORTED_WORKS 56345, EXPORTED_AUTHOR_MENTIONS 281190, EXPORTED_AUTHOR_PAPERS 281190, EXPORTED_MENTION_TEAMS 56345, EXPORTED_COAUTHOR_PAIR_CANDIDATES 751715 (OVERSIZE 69106), EXPORTED_RESEARCHERS 115340, EXPORTED_INSTITUTIONS 19264, EXPORTED_VENUES 362, EXPORTED_AFFILIATION_LINKS 43342, EXPORTED_WORK_LINKS 171329, EXPORTED_EXACT_IDENTIFIER_GROUPS 140383, EXPORTED_EXACT_IDENTIFIER_CONFLICTS 532.
   - ER and Spark counters: none (ER failed before it produced any, the heap it used is not applicable, no copy-back happened; Spark was never started).
5. pipeline-record.json: now present at /tmp/claude-1001/phase-14-records/pipeline-record.json (run 2; the empty one of run 1 was moved aside). finalState FAILED, error PipelineStageFailed, cause "An EMR step failed or timed out. See the execution history.", startedUtc 2026-11-23T21:55:07Z, endedUtc 2026-11-23T22:12:07Z, stoppedByScript false, runIdsFound [] (empty: no Spark graph run), runLabel ap7-tier-small-2, commit eb0d885dd941999e7633cedb0c586a835b4d380d, pipelineRunId `sc-run:v1:50a3039bc1fcea299f2172ea8943c11cacdd0e7b8db5167fa52afa2c882e1ea9`.
6. Cluster j-0040799MIPST95NE4F5: still WAITING ("Cluster ready after last step failed."), release emr-7.14.0. It is costing about $0.72 per hour (about $0.30 per 25 minutes) and will auto-terminate after 30 idle minutes (about 16:41 -06:00).

ASSUMPTIONS: the Java version fact comes from the class-file error and the stack frames, not from a `java -version` run on the node. I do not know which Java the wrapper's `java` resolves to (not all of its PATH was logged) or why the node has Java 8 first. EMR 7.14 normally ships Java 17 for Hadoop and Spark, as CLAUDE.md records, but also keeps Java 8 on the default PATH in some images. That is a guess.
RISKS
- The entity-resolution step has never run on EMR. This is its first run (README: "written but has never run"). Further untested parts after it: the copy-back, and the spark step.
- A rerun needs a fix, not just a new label. The defect is in `scripts/emr/er-resolve.sh` (infra-engineer owns `scripts/**`; the wrapper is uploaded to the artifacts bucket and its sha256 is checked, so the commit changes and `package.sh` and the upload must run again). The fix is for the wrapper to use the Java 17 that EMR provides (for example JAVA_HOME of the Corretto 17 install, found on the node) or `hadoop jar` style launch. I did not test this and I am not designing it.
- The Hadoop outputs of this run (j01 to j09) are in the curated bucket under run `sc-run-v1-50a3039b...`. They are not reused by a new label (the run ID changes with the label).
- Cost so far in run 2: cluster created 15:47:51 -06:00. If terminated at about 16:20 the runtime is about 32 min, about $0.39 at $0.72 per hour.
MANUAL ACTION REQUIRED (the human decides)
- Decide whether to keep the cluster running while the fix is prepared (it holds the already-computed Hadoop outputs on S3, not on the cluster, so the cluster itself holds nothing needed). Ending it now costs less: the human terminates it (AWS write) or lets it idle out after 30 min.
BLOCKED-ON OWNER: infra-engineer (the Java launch in `scripts/emr/er-resolve.sh`), via the orchestrator; and the human for a new analytics-on plan and a run with label ap7-tier-small-3. entity-resolution-engineer and hadoop-engineer may also want to look at the empty j06 output (0 candidate pairs).
BLOCKED-ON EVIDENCE: step s-01667573KZ14M1JEOJQI stderr: `java.lang.UnsupportedClassVersionError: org/scholarchain/entityresolution/cli/Main has been compiled by a more recent version of the Java Runtime (class file version 61.0)` with a Java 8 class loader in the stack; `scripts/emr/er-resolve.sh` line 255 calls `java -Xmx${heap_mb}m ... -cp "${jar_file}"`.
NEXT GATE: the human decides on the cluster (terminate or let it idle out), and the fix (infra-engineer). I record the final run cost when the cluster ends: I will read the cluster's end time then.

Run-2 step table (times -06:00, 2026-11-23; duration = end minus start)
| # | Step | State | Start | End | Duration |
|---|---|---|---|---|---|
| 1 | j01-dblp-extract | COMPLETED | 15:55:07.147 | 15:57:05.749 | 118.6 s |
| 2 | j02-source-normalize (no-op) | COMPLETED | 15:57:10.777 | 15:57:12.881 | 2.1 s |
| 3 | j03-exact-identifier-index | COMPLETED | 15:58:15.049 | 15:59:23.167 | 68.1 s |
| 4 | j04-exact-identifier-join | COMPLETED | 16:00:09.777 | 16:01:09.904 | 60.1 s |
| 5 | j07-publication-team | COMPLETED | 16:02:09.029 | 16:03:05.143 | 56.1 s |
| 6 | j08-coauthor-pair-expansion | COMPLETED | 16:03:07.154 | 16:04:13.263 | 66.1 s |
| 7 | j05-blocking-key | COMPLETED | 16:05:00.350 | 16:06:58.443 | 118.1 s |
| 8 | j06-candidate-join | COMPLETED | 16:06:59.951 | 16:07:42.037 | 42.1 s |
| 9 | j09-graph-candidate-export | COMPLETED | 16:07:58.069 | 16:10:22.158 | 144.1 s |
| 10 | entity-resolution | FAILED | 16:11:00.733 | 16:11:12.853 | 12.1 s |
| 11 | spark | not run | - | - | - |

Run record, run 2: commit eb0d885dd941999e7633cedb0c586a835b4d380d; snapshot dblp.xml.2026-11-01; slice tier-small (sha256 4f923f3adc2bb2802136316667ebc443584afde921985b800cc0b139ede5f128); profile dblp-only; label ap7-tier-small-2; Region us-east-1; execution 21:55:06.664Z to 22:12:02.538Z (16 min 56 s); cluster j-0040799MIPST95NE4F5 created 15:47:51, ready 15:52:38; final state FAILED. Outputs: Hadoop J01 to J09 under run `sc-run-v1-50a3039bc1fcea299f2172ea8943c11cacdd0e7b8db5167fa52afa2c882e1ea9` in the curated bucket; no entity-resolution output, no graph run (`runIdsFound` empty). Raw results: pipeline-record.json and upload-record.json in /tmp/claude-1001/phase-14-records/; step logs under `emr/j-0040799MIPST95NE4F5/steps/` in the logs bucket. Failed runs: run 1 (K12, primary could not take steps) and run 2 (this one).
