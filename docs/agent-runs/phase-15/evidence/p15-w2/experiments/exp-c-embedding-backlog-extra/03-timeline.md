# 03 Merged timeline (UTC), exp-c run-2 and the read-only polls

| UTC | source | detail |
|---|---|---|
| 2026-11-27T19:33:36Z | runner-event | start: queue scholarchain-course-embedding-work, service worker-service |
| 2026-11-27T19:33:43Z | runner-sample | queue visible=0 inflight=0 delayed=0 / desired=0 running=0 pending=0 |
| 2026-11-27T19:34:14Z | runner-sample | queue visible=0 inflight=0 delayed=0 / desired=0 running=0 pending=0 |
| 2026-11-27T19:34:45Z | runner-sample | queue visible=0 inflight=0 delayed=0 / desired=0 running=0 pending=0 |
| 2026-11-27T19:34:46Z | runner-event | baseline-done: two or more samples before the seed |
| 2026-11-27T19:34:47Z | runner-event | seed-start: 30 messages |
| 2026-11-27T19:34:49Z | runner-event | seed-end: sent 30, failed 0 |
| 2026-11-27T19:35:00Z | cloudwatch-sqs | Visible (1-min max) changes 0.0 -> 30.0 at this minute (first datapoint of the new value) |
| 2026-11-27T19:35:15Z | runner-sample | queue visible=0 inflight=0 delayed=0 / desired=0 running=0 pending=0 |
| 2026-11-27T19:35:44Z | runner-sample | queue visible=30 inflight=0 delayed=0 / desired=0 running=0 pending=0 |
| 2026-11-27T19:36:15Z | runner-sample | queue visible=30 inflight=0 delayed=0 / desired=0 running=0 pending=0 |
| 2026-11-27T19:36:46Z | runner-sample | queue visible=30 inflight=0 delayed=0 / desired=0 running=0 pending=0 |
| 2026-11-27T19:37:17Z | runner-sample | queue visible=30 inflight=0 delayed=0 / desired=0 running=0 pending=0 |
| 2026-11-27T19:37:48Z | runner-sample | queue visible=30 inflight=0 delayed=0 / desired=0 running=0 pending=0 |
| 2026-11-27T19:37:52.304Z | alarm-transition | AlarmLow: Alarm updated from ALARM to OK |
| 2026-11-27T19:38:19Z | runner-sample | queue visible=30 inflight=0 delayed=0 / desired=0 running=0 pending=0 |
| 2026-11-27T19:38:49Z | runner-sample | queue visible=30 inflight=0 delayed=0 / desired=0 running=0 pending=0 |
| 2026-11-27T19:39:13.481Z | alarm-transition | AlarmHigh: Alarm updated from OK to ALARM |
| 2026-11-27T19:39:13.678Z | scaling-activity | START Setting desired count to 2. (AlarmHigh) |
| 2026-11-27T19:39:19.933Z | ecs-service-event | (service worker-service) has started 2 tasks: (task 13562521844c4745a5ca109af4625cff) (task 6a6a2ad88b33422abf93a59b35b58e65). |
| 2026-11-27T19:39:21Z | runner-sample | queue visible=30 inflight=0 delayed=0 / desired=2 running=0 pending=0 |
| 2026-11-27T19:39:45.542Z | scaling-activity | END Setting desired count to 2. status Successful |
| 2026-11-27T19:39:51Z | runner-sample | queue visible=30 inflight=0 delayed=0 / desired=2 running=2 pending=0 |
| 2026-11-27T19:39:52Z | runner-event | scale-out-reached: running reached 2; holding 180s |
| 2026-11-27T19:40:21Z | runner-sample | queue visible=30 inflight=0 delayed=0 / desired=2 running=2 pending=0 |
| 2026-11-27T19:40:53Z | runner-sample | queue visible=30 inflight=0 delayed=0 / desired=2 running=2 pending=0 |
| 2026-11-27T19:41:22Z | runner-sample | queue visible=30 inflight=0 delayed=0 / desired=2 running=2 pending=0 |
| 2026-11-27T19:41:52.367Z | ecs-service-event | (service worker-service) has reached a steady state. |
| 2026-11-27T19:41:53Z | runner-sample | queue visible=30 inflight=0 delayed=0 / desired=2 running=2 pending=0 |
| 2026-11-27T19:42:55Z | runner-event | purge: sqs purge-queue on scholarchain-course-embedding-work (AWS write, one attempt) |
| 2026-11-27T19:43:07Z | runner-sample | READ FAILED (queue=null, service=null) |
| 2026-11-27T19:43:21Z | runner-event | purge-failed: the human purges the queue: aws sqs purge-queue |
| 2026-11-27T19:43:21Z | runner-event | scale-in-not-observed: desired and running did not reach 0 within 2400s or the deadline (a result) |
| 2026-11-27T19:43:42Z | runner-event | reset-desired-zero: desired count was unknown; ecs update-service --desired-count 0 (AWS write, one attempt) |
| 2026-11-27T19:43:59Z | runner-event | reset-failed: the human sets the count to 0: aws ecs update-service --desired-count 0 |
| 2026-11-27T19:44:28Z | runner-sample | READ FAILED (queue=null, service=null) |
| 2026-11-27T19:45:48Z | runner-sample | READ FAILED (queue=null, service=null) |
| 2026-11-27T19:46:50Z | runner-sample | READ FAILED (queue=null, service=null) |
| 2026-11-27T19:47:24Z | runner-sample | queue visible=30 inflight=0 delayed=0 / desired=2 running=2 pending=0 |
| 2026-11-27T19:47:56Z | runner-sample | queue visible=30 inflight=0 delayed=0 / desired=2 running=2 pending=0 |
| 2026-11-27T19:48:01Z | runner-event | reset-not-confirmed: running did not reach 0 within 240s |
| 2026-11-27T19:48:01Z | runner-event | end |
| 2026-11-27T19:50:00Z | human-note | manual purge happened between the last Visible=30 minute (19:50Z) and the first Visible=0 minute (19:51Z), per CloudWatch; the human reports ~19:51Z |
| 2026-11-27T19:51:00Z | cloudwatch-sqs | Visible (1-min max) changes 30.0 -> 0.0 at this minute (first datapoint of the new value) |
| 2026-11-27T19:53:13.483Z | alarm-transition | AlarmHigh: Alarm updated from ALARM to OK |
| 2026-11-27T20:02:23Z | poll | queue visible=0 inflight=0 delayed=0 / desired=2 running=2 pending=0 / alarms High=OK,Low=OK |
| 2026-11-27T20:04:50Z | poll | queue visible=0 inflight=0 delayed=0 / desired=2 running=2 pending=0 / alarms High=OK,Low=OK |
| 2026-11-27T20:07:16Z | poll | queue visible=0 inflight=0 delayed=0 / desired=2 running=2 pending=0 / alarms High=OK,Low=OK |
| 2026-11-27T20:07:52.302Z | alarm-transition | AlarmLow: Alarm updated from OK to ALARM |
| 2026-11-27T20:07:52.511Z | scaling-activity | START Setting desired count to 1. (AlarmLow) |
| 2026-11-27T20:08:02.978Z | ecs-service-event | (service worker-service) has stopped 1 running tasks: (task 6a6a2ad88b33422abf93a59b35b58e65). |
| 2026-11-27T20:08:12.636Z | ecs-service-event | (service worker-service) has reached a steady state. |
| 2026-11-27T20:08:26.412Z | scaling-activity | END Setting desired count to 1. status Successful |
| 2026-11-27T20:09:43Z | poll | queue visible=0 inflight=0 delayed=0 / desired=1 running=1 pending=0 / alarms High=OK,Low=ALARM |
| 2026-11-27T20:10:16.216Z | ecs-service-event | (service worker-service) has started 1 tasks: (task 36a5524106f14c67b239243bd368f681). |
| 2026-11-27T20:12:10Z | poll | queue visible=0 inflight=0 delayed=0 / desired=1 running=1 pending=0 / alarms High=OK,Low=ALARM |
| 2026-11-27T20:12:49.898Z | ecs-service-event | (service worker-service) has reached a steady state. |
| 2026-11-27T20:13:52.485Z | scaling-activity | START Setting desired count to 0. (AlarmLow) |
| 2026-11-27T20:13:55.765Z | ecs-service-event | (service worker-service) has stopped 1 running tasks: (task 36a5524106f14c67b239243bd368f681). |
| 2026-11-27T20:14:05.921Z | ecs-service-event | (service worker-service) has reached a steady state. |
| 2026-11-27T20:14:27.453Z | scaling-activity | END Setting desired count to 0. status Successful |
| 2026-11-27T20:14:37Z | poll | queue visible=0 inflight=0 delayed=0 / desired=0 running=0 pending=0 / alarms High=OK,Low=ALARM |
| 2026-11-27T20:14:42Z | poll | poll loop ended: scale-in reached |
