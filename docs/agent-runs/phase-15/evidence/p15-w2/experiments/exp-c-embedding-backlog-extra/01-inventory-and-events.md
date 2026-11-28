# 01 Inventory of the exp-c run folders and run-2 events (account numbers masked)

## run-20261127T191454Z-69d41a627267
- commit: "69d41a6272678060617ff7b56dc90823460e9497"
- approvedCommit: "ec167a281bf3b3eec98414194f3abdb27fba0554"
- manifestSha256: "39b246c774d4d5b1ddfd68c2b3c4f37a89e5072848053b68e5ac9c182c4cfc90"
- region: "us-east-1"
- startedUtc: "2026-11-27T19:14:54Z"
- endedUtc: "2026-11-27T19:14:58Z"
- state: "RUNNER-FAILED"
- runnerExitCode: 1
- limits: {"emrMinUnits": 0, "emrMaxUnits": 0, "ecsMaxTasks": 2, "maxConcurrency": 2}
- cost: {"estimateUsd": 0.65, "hardCeilingUsd": 1}
- approvedCeilingUsd: 1
- durationCapSeconds: 5400
- metric files (present flag per run-record): context.json=True, events.jsonl=True, queue-and-service-samples.jsonl=True, scaling-config.json=True, scaling-activities.json=False, scaling-alarms.json=False, cloudwatch-window.json=False
- files on disk:
  - run-20261127T191454Z-69d41a627267/metrics/context.json (860 bytes)
  - run-20261127T191454Z-69d41a627267/metrics/events.jsonl (123 bytes)
  - run-20261127T191454Z-69d41a627267/metrics/queue-and-service-samples.jsonl (0 bytes)
  - run-20261127T191454Z-69d41a627267/metrics/scaling-config.json (31 bytes)
  - run-20261127T191454Z-69d41a627267/run-record.json (2519 bytes)
  - run-20261127T191454Z-69d41a627267/runner.log (430 bytes)
- runner.log:
```
STEP 1/8 context: run settings and read-only checks
STEP 2/8 sampler: queue depth and task counts every 30s
/home/majorandres/scholarchain/experiments/runners/lib.sh: line 75: /tmp/claude-1001/phase-15-w2-results/exp-c-embedding-backlog/run-20261127T191454Z-69d41a627267/metrics/queue-and-service-samples.jsonl: cannot overwrite existing file
RESULT: FAIL raw results are never overwritten: queue-and-service-samples.jsonl exists
```
- events.jsonl (full):
```
{"utc":"2026-11-27T19:14:54Z","event":"start","detail":"queue scholarchain-course-embedding-work, service worker-service"}
```

## run-20261127T193336Z-60cd923344d3
- commit: "60cd923344d34b43970a589ba991d8bcc4400810"
- approvedCommit: "ec167a281bf3b3eec98414194f3abdb27fba0554"
- manifestSha256: "39b246c774d4d5b1ddfd68c2b3c4f37a89e5072848053b68e5ac9c182c4cfc90"
- region: "us-east-1"
- startedUtc: "2026-11-27T19:33:36Z"
- endedUtc: "2026-11-27T19:49:29Z"
- state: "RUNNER-FAILED"
- runnerExitCode: 1
- limits: {"emrMinUnits": 0, "emrMaxUnits": 0, "ecsMaxTasks": 2, "maxConcurrency": 2}
- cost: {"estimateUsd": 0.65, "hardCeilingUsd": 1}
- approvedCeilingUsd: 1
- durationCapSeconds: 5400
- metric files (present flag per run-record): context.json=True, events.jsonl=True, queue-and-service-samples.jsonl=True, scaling-config.json=True, scaling-activities.json=True, scaling-alarms.json=True, cloudwatch-window.json=True
- files on disk:
  - run-20261127T193336Z-60cd923344d3/metrics/cloudwatch-window.json (4928 bytes)
  - run-20261127T193336Z-60cd923344d3/metrics/context.json (860 bytes)
  - run-20261127T193336Z-60cd923344d3/metrics/events.jsonl (1343 bytes)
  - run-20261127T193336Z-60cd923344d3/metrics/queue-and-service-samples.jsonl (3217 bytes)
  - run-20261127T193336Z-60cd923344d3/metrics/scaling-activities.json (425 bytes)
  - run-20261127T193336Z-60cd923344d3/metrics/scaling-alarms.json (1013 bytes)
  - run-20261127T193336Z-60cd923344d3/metrics/scaling-config.json (31 bytes)
  - run-20261127T193336Z-60cd923344d3/run-record.json (2516 bytes)
  - run-20261127T193336Z-60cd923344d3/runner.log (986 bytes)
- runner.log:
```
STEP 1/8 context: run settings and read-only checks
STEP 2/8 sampler: queue depth and task counts every 30s
STEP 3/8 seed: 30 test markers (AWS write: send-message-batch)
STEP 4/8 scale-out: until running reaches 2 or 1200s
STEP 5/8 purge: the experiment's own messages (AWS write, once)

aws: [ERROR]: Read timeout on endpoint URL: "https://sqs.us-east-1.amazonaws.com/"
STEP 6/8 scale-in: until desired and running are 0, or 2400s
STEP 7/8 reset: set the desired count to 0 if the policy did not

aws: [ERROR]: Read timeout on endpoint URL: "https://ecs.us-east-1.amazonaws.com/"
STEP 8/8 collect: CloudWatch, scaling activities and alarms (read-only)

aws: [ERROR]: Read timeout on endpoint URL: "https://monitoring.us-east-1.amazonaws.com/"

aws: [ERROR]: Read timeout on endpoint URL: "https://monitoring.us-east-1.amazonaws.com/"
RESULT: FAIL experiment C recorded: purge-failed scale-in-not-by-policy reset-failed (all recorded in events.jsonl and the samples; raw results stay)
```
- events.jsonl (full):
```
{"utc":"2026-11-27T19:33:36Z","event":"start","detail":"queue scholarchain-course-embedding-work, service worker-service"}
{"utc":"2026-11-27T19:34:46Z","event":"baseline-done","detail":"two or more samples before the seed"}
{"utc":"2026-11-27T19:34:47Z","event":"seed-start","detail":"30 messages"}
{"utc":"2026-11-27T19:34:49Z","event":"seed-end","detail":"sent 30, failed 0"}
{"utc":"2026-11-27T19:39:52Z","event":"scale-out-reached","detail":"running reached 2; holding 180s"}
{"utc":"2026-11-27T19:42:55Z","event":"purge","detail":"sqs purge-queue on scholarchain-course-embedding-work (AWS write, one attempt)"}
{"utc":"2026-11-27T19:43:21Z","event":"purge-failed","detail":"the human purges the queue: aws sqs purge-queue"}
{"utc":"2026-11-27T19:43:21Z","event":"scale-in-not-observed","detail":"desired and running did not reach 0 within 2400s or the deadline (a result)"}
{"utc":"2026-11-27T19:43:42Z","event":"reset-desired-zero","detail":"desired count was unknown; ecs update-service --desired-count 0 (AWS write, one attempt)"}
{"utc":"2026-11-27T19:43:59Z","event":"reset-failed","detail":"the human sets the count to 0: aws ecs update-service --desired-count 0"}
{"utc":"2026-11-27T19:48:01Z","event":"reset-not-confirmed","detail":"running did not reach 0 within 240s"}
{"utc":"2026-11-27T19:48:01Z","event":"end","detail":""}
```

Run-1 (run-20261127T191454Z-69d41a627267): failed at step 2/8, 4 s after start (19:14:54Z to 19:14:58Z): the sampler file already existed (runner refuses to overwrite). No samples, no AWS write.
