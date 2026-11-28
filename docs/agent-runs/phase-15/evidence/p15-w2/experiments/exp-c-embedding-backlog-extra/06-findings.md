# 06 Findings, exp-c-embedding-backlog run-2 (run-20261127T193336Z-60cd923344d3, commit 60cd923), facts only

All times UTC. Queue: scholarchain-course-embedding-work. Service: worker-service, cluster scholarchain-course-cluster, scalable target min 0, max 2.
Sources: 01 (run files), 02 (read-only polls), 03 (timeline), 04 (CloudWatch), 05 (alarm history).

## Scale-out
- Seed 19:34:47Z to 19:34:49Z (30 sent, 0 failed). SQS Visible = 30 from the 19:35Z minute.
- AlarmHigh OK to ALARM 19:39:13.481Z; scaling activity "Setting desired count to 2" 19:39:13.678Z to 19:39:45.542Z, Successful.
- Seed end to desired 2: 4 m 25 s. Seed start to desired 2: 4 m 27 s.
- ECS started 2 tasks 19:39:19.933Z. Runner sample 19:39:21Z: desired 2, running 0. Runner sample 19:39:51Z: desired 2, running 2. Runner event scale-out-reached 19:39:52Z. Seed start to running 2: about 5 m 05 s (runner event time). Steady state 19:41:52Z.

## Runner early end and manual interventions
- Runner purge attempt 19:42:55Z failed 19:43:21Z (read timeout, sqs endpoint). Reset attempt 19:43:42Z failed 19:43:59Z (read timeout, ecs endpoint). Collect step: two read timeouts on the monitoring endpoint.
- Samples: last good 19:41:53Z; four samples with queue=null and service=null at 19:43:07Z, 19:44:28Z, 19:45:48Z, 19:46:50Z; good again 19:47:24Z (desired 2, running 2, visible 30). No sample between 19:41:53Z and 19:43:07Z (74 s) although the interval is 30 s.
- The purge was MANUAL (human, about 19:51Z). CloudWatch SQS Visible (1-min max): 30 for the 19:50Z minute, 0 from the 19:51Z minute. So the purge took effect between 19:50:00Z and 19:51:00Z by the metric (minute granularity). The runner did not purge.
- The runner ended EARLY: step 6 did not wait. Runner events: scale-in-not-observed at 19:43:21Z (the same second as purge-failed), end at 19:48:01Z (after the 240 s reset confirmation wait). Step 6 was allowed 2400 s and used 0 s.
- Cause in code (for the follow-up), experiments/runners/queue-scaling.sh:
  - lines 275-285 (step 6): at lines 277-281, when purge_rc is not 0, the script sets `in_rc=1` and skips `wait_until scale-in at_zero` (line 278), then records scale-in-not-observed (line 285). A failed purge ends the observation at once instead of retrying the purge or waiting for the policy.
  - lines 108-120 (`sample_scaling`): each read is `exp_aws_once` with `2> /dev/null`; a failed read becomes null, with no retry, and line 124 (`last_field`) turns it into "x", which `at_zero` (lines 156-161) does not count as 0.
  - lines 163-173 (`purge_queue`, "one attempt") and 177-190 (`reset_desired`, one attempt, "unknown" on a failed read, line 183): each AWS call is a single attempt, so one read timeout fails it.
  - The run record state is RUNNER-FAILED, exit 4 per the human; recorded problems: purge-failed scale-in-not-by-policy reset-failed.

## Scale-in by the policy (observed after the runner ended; no desired-count reset was made)
- Purge (manual) by the first Visible=0 minute, 19:51:00Z. The 30 markers were the only messages; queue 0/0/0 from then to the last poll 20:14:37Z. AlarmHigh ALARM to OK 19:53:13.483Z (2 m 13 s after 19:51:00Z).
- AlarmLow OK to ALARM 20:07:52.302Z (15 x 60 s, < 9). 16 m 52 s after 19:51:00Z.
- Scaling activity 1: "Setting desired count to 1", start 20:07:52.511Z, end 20:08:26.412Z, Successful, cause AlarmLow, policy scholarchain-course-worker-service-queue. Task 6a6a2ad8... stopped 20:08:02.978Z. First poll seeing desired 1 running 1: 20:09:43Z.
- Scaling activity 2: "Setting desired count to 0", start 20:13:52.485Z, end 20:14:27.453Z, Successful, cause AlarmLow. 6 m 00 s after activity 1 (the alarm stayed in ALARM). Task 36a55241... stopped 20:13:55.765Z; steady state 20:14:05.921Z. First poll seeing desired 0 running 0 pending 0: 20:14:37Z.
- From the purge (first Visible=0 minute, 19:51:00Z; the purge was between 19:50:00Z and 19:51:00Z, so these are within one minute) to: AlarmLow ALARM 16 m 52 s; first desired change (to 1) 16 m 52 s; desired 0 22 m 52 s; ECS task stop for running 0 22 m 55 s; first poll showing running 0 and desired 0, 23 m 37 s.
- Scale-in HAPPENED by the policy, in two steps (2 to 1 to 0), within the bound (the poll loop ended at 20:14:42Z, "scale-in reached"). Scale-in is therefore not "not by policy" in the run's actual world: the runner's recorded `scale-in-not-observed` is an artefact of step 6 ending early.
- Unexplained: ECS reports "started 1 tasks: 36a55241..." at 20:10:16.216Z while desired was 1 and running was 1 (polls 20:09:43Z and 20:12:10Z both desired 1, running 1). The task that remained after 20:08:02Z (13562521...) has no stop event in the service events returned, and the replacement 36a55241... started 2 m 14 s after the first step. Not diagnosed: service events only; task stop reasons were not read.

## Data gaps
- ECS/ContainerInsights RunningTaskCount and DesiredTaskCount: no datapoints and list-metrics for ServiceName worker-service returned no metrics. Container Insights is not enabled for this service (as observed). Desired/running come from the runner samples and my polls instead.
- AWS/ECS CPUUtilization: datapoints only from 19:39Z (tasks existing), at most 0.043 percent, so no CPU signal for the scaling.
- CloudWatch window 19:30:00Z to 20:14:00Z, 60 s period, SQS Maximum, ECS Average, 44 minutes of SQS data, 35 of CPU; all StatusCode Complete.
- Polls ran every about 150 s (02) between 20:02:23Z and 20:14:42Z. Before 20:02Z, only the runner samples (to 19:47:56Z) and the CloudWatch/alarm history cover 19:48Z to 20:02Z (no direct desired/running reading for that span; the 20:02:23Z poll shows 2/2 and the scaling activity list shows no change in between).
- Run-1 (run-20261127T191454Z-69d41a627267): failed at step 2/8, 4 s after start (19:14:54Z to 19:14:58Z), the sampler file already existed and the runner refuses to overwrite it (fault W2-C1, commit 69d41a6). No samples, no seed, no AWS write.
