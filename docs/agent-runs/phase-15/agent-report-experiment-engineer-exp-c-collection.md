COLLECTION COMPLETE. The scale-in by the target-tracking policy happened (2 -> 1 -> 0), and I observed it with read-only polls until 20:14:42Z.

STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: Phase 15 window 2, read-only collection for exp-c-embedding-backlog run-2 (run-20261127T193336Z-60cd923344d3), including the scale-in after the runner ended.
FILES CREATED (all under /tmp/claude-1001/phase-15-w2-results/exp-c-embedding-backlog-extra/):
- 01-inventory-and-events.md: both run folders, run-record fields, and the full masked events.jsonl and runner.log of both runs.
- 02-polls.jsonl: 6 read-only polls plus a closing line, 20:02:23Z to 20:14:42Z. Each poll holds the ECS service, scaling activities, alarms and queue. No poll had an error.
- 03-timeline.md: the merged UTC timeline (63 rows).
- 04-cloudwatch-window.json: CloudWatch metrics, 19:30Z to 20:14Z, 60 s.
- 05-alarm-history.json: state history of the two target-tracking alarms.
- 06-findings.md: the findings with file:line references.
- 07-SHA256SUMS (last).
- Scratchpad scripts: poll.py, wait.py, status.py, cw.py, build.py, sums.py in /tmp/claude-1001/-home-majorandres-scholarchain/5c180c2c-76a3-4704-9e91-a2e1e8e80fd9/scratchpad/.
FILES MODIFIED: none. The run folders were only read. Nothing was written in the repository.
COMMANDS RUN:
- Only read-only AWS calls, with AWS_PROFILE=scholarchain-ro in us-east-1: ecs describe-services, application-autoscaling describe-scaling-activities and describe-scaling-policies, cloudwatch describe-alarms, describe-alarm-history, get-metric-data and list-metrics, sqs get-queue-url and get-queue-attributes.
- No sqs send, receive or purge. No ecs update-service. No other write.
- Local reads of the run folders, queue-scaling.sh and `git rev-parse HEAD` (60cd923).
TEST RESULTS: not applicable (no sbt run).
VALIDATION RESULTS:

Timeline, UTC (the AWS API returned -06:00 times, converted):
- 19:34:47 to 19:34:49: seed, 30 sent, 0 failed. SQS Visible is 30 from the 19:35 minute.
- 19:37:52.3: AlarmLow went ALARM to OK.
- 19:39:13.5: AlarmHigh went OK to ALARM. Activity "desired 2" ran 19:39:13.7 to 19:39:45.5, Successful.
- 19:39:19.9: ECS started 2 tasks.
- 19:39:21: runner sample shows desired 2, running 0.
- 19:39:51 (runner event 19:39:52): running 2.
- 19:41:52: steady state.
- 19:41:53: last good runner sample.
- 19:42:55 to 19:43:21: runner purge attempt failed (sqs read timeout).
- 19:43:07, 19:44:28, 19:45:48, 19:46:50: 4 samples with queue=null and service=null. There is no sample between 19:41:53 and 19:43:07 (74 s).
- 19:43:21: scale-in-not-observed written, in the same second as purge-failed.
- 19:43:42 to 19:43:59: runner reset failed (ecs read timeout).
- 19:47:24: samples good again (visible 30, desired 2, running 2).
- 19:48:01: runner reset-not-confirmed and end. The run ended 19:49:29 after two monitoring read timeouts in the collect step.
- Between 19:50:00 and 19:51:00: the human's manual purge. CloudWatch shows Visible 30 for the 19:50 minute and 0 from the 19:51 minute.
- 19:53:13.5: AlarmHigh went ALARM to OK.
- 20:07:52.3: AlarmLow went OK to ALARM (15 x 60 s, < 9).
- 20:07:52.5 to 20:08:26.4: activity "desired 1", Successful. A task stopped at 20:08:03. The first poll with 1/1 was 20:09:43.
- 20:13:52.5 to 20:14:27.5: activity "desired 0", Successful. The AlarmLow cause is the same. The task stopped at 20:13:55.8 and steady state followed at 20:14:05.9.
- 20:14:37: first poll with desired 0, running 0, pending 0.

Item-5 findings:
- Scale-out: seed end (19:34:49) to desired 2 (19:39:13.7) is 4 m 25 s. Seed start to desired 2 is 4 m 27 s. Seed start to running 2 is about 5 m 05 s (runner event 19:39:52).
- Scale-in by the policy, counted from the first Visible=0 minute, 19:51:00. Each figure is uncertain by at most 1 minute, because the purge fell between 19:50:00 and 19:51:00:
  - AlarmHigh to OK: 2 m 13 s.
  - AlarmLow to ALARM: 16 m 52 s.
  - Desired 1: 16 m 52 s.
  - Desired 0: 22 m 52 s.
  - Task stopped (running 0): 22 m 55 s.
  - First poll showing 0/0: 23 m 37 s.
  The scale-in did happen within the bound, in two steps 6 m 00 s apart.
- The purge was manual (the human). The runner did not purge, and the desired count was not reset by anyone. The scale-in was the policy's alone.
- The runner ended early. The recorded `scale-in-not-observed` and `scale-in-not-by-policy` come from the runner, not from the cloud. Step 6 was allowed 2400 s and used 0 s.
- Follow-up locations in /home/majorandres/scholarchain/experiments/runners/queue-scaling.sh:
  - Lines 277-281: when purge_rc is not 0, `in_rc=1` is set and the `wait_until scale-in at_zero` at line 278 is skipped. The event is written at line 285.
  - Lines 108-120 (`sample_scaling`): one-attempt reads with `2>/dev/null` turn a failed read into null, with no retry.
  - Line 124 (`last_field`): a null read becomes "x", which `at_zero` (lines 156-161) does not count as 0.
  - Lines 163-173 (`purge_queue`) and 177-190 (`reset_desired`): one attempt each, and a failed describe gives "unknown" at line 183.
- Unexplained, not diagnosed: ECS reports "started 1 tasks: 36a55241..." at 20:10:16Z while desired was 1 and running was 1. The other remaining task (13562521...) has no stop event in the service events. I did not read task stop reasons.
- Data gaps:
  - ECS/ContainerInsights RunningTaskCount and DesiredTaskCount have no datapoints, and list-metrics shows no Container Insights metrics for worker-service.
  - AWS/ECS CPUUtilization is at most 0.043 percent, so there is no CPU signal.
  - Desired and running between 19:47:56 and 20:02:23 are not read directly. The scaling-activity list shows no change in that span.
- Run-1 (run-20261127T191454Z-69d41a627267, commit 69d41a6): failed at step 2/8, 4 s after start (19:14:54Z to 19:14:58Z). The sampler file already existed and the runner refuses to overwrite it. There were no samples, no seed and no AWS write.

Checks: no 12-digit numbers in the output files (scanned). 07-SHA256SUMS covers 01 to 06.
ASSUMPTIONS:
- The human's purge time comes from the SQS Visible metric at minute granularity. The human gave about 19:51Z.
- Queue name scholarchain-course-embedding-work comes from run-2's context.json. I resolved the queue URL in memory only and never wrote or printed it.
RISKS:
- The failed attempts of run-2 were AWS writes by the runner, and the purge was a manual write by the human. The raw run-2 files remain as the runner recorded them (RUNNER-FAILED). Any write-up should say the purge was manual and the runner ended early.
- Scale-in times carry up to a minute of uncertainty from the purge time, as noted above.
MANUAL ACTION REQUIRED: none. The worker-service is at desired 0, running 0, and the queue is empty.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none. One of my own commands was blocked by the guard: a `bash -c` wrapper (X1) and a relative path after `cd` (W1). I did not work around either. I rewrote them as python3 -I scripts with literal paths.
NEXT GATE: the runner fix is for infra-engineer (scripts); the experiment-engineer re-run of C is optional. The write-up is documentation-engineer's.

Run record
- Run-2 manifest: experiments/manifests/exp-c-embedding-backlog.json, sha256 39b246c774d4d5b1ddfd68c2b3c4f37a89e5072848053b68e5ac9c182c4cfc90.
- Run-2 commit 60cd923344d34b43970a589ba991d8bcc4400810. Approved commit ec167a281bf3b3eec98414194f3abdb27fba0554.
- Region us-east-1.
- Run-2 start 19:33:36Z, end 19:49:29Z. Limits: ecsMaxTasks 2, maxConcurrency 2, durationCap 5400 s, cost estimate 0.65 USD, hard ceiling 1 USD.
- Run-1: 19:14:54Z to 19:14:58Z, commit 69d41a627267, RUNNER-FAILED.
- My collection: 20:02Z to 20:15Z, read-only.

Raw result locations
- Run folders (unchanged): /tmp/claude-1001/phase-15-w2-results/exp-c-embedding-backlog/run-20261127T193336Z-60cd923344d3/ and /tmp/claude-1001/phase-15-w2-results/exp-c-embedding-backlog/run-20261127T191454Z-69d41a627267/
- Extra collection: /tmp/claude-1001/phase-15-w2-results/exp-c-embedding-backlog-extra/ (files 01 to 07)

Observed measurements
- See VALIDATION RESULTS above and 06-findings.md.

Failed runs
- Run-1 (sampler file existed) and run-2 (RUNNER-FAILED: purge-failed, scale-in-not-by-policy, reset-failed). Both are kept as results. Run-2's scale-in did occur through the policy, observed after the runner ended.

---
Orchestrator notes (not part of the agent's report):
- Ownership correction: experiments/runners/queue-scaling.sh belongs to experiment-engineer (docs/agents.md path map,
  experiments/**), not infra-engineer. The step-6 retry follow-up is routed to experiment-engineer after the window.
- No C re-run is planned in window 2: the scale-out and the policy's scale-in are both observed and evidenced; the
  report states the manual purge and the early runner end (decisions.md W2-C2).
- The 20:10:16Z "started 1 tasks" while desired 1 is consistent with the H1 task design (each worker task holds 30
  minutes, then exits and ECS replaces it while desired > 0): the 19:39 tasks reached 30 minutes at about 20:09.
  Hypothesis, not checked against stop reasons.
