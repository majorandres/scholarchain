STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: Phase 13 revision. C becomes the H1 scaling-policy test, A and B move to the new run-bounded-pipeline.sh interface, F is checked against the restored worker-service, and the table is re-summed.

FILES CREATED:
- experiments/runners/queue-scaling.sh (new runner for experiment C)

FILES MODIFIED:
- experiments/manifests/exp-a-baseline.json
- experiments/manifests/exp-b-burst.json
- experiments/manifests/exp-c-embedding-backlog.json (rewritten)
- experiments/manifests/exp-f-failure-recovery.json (text only)
- experiments/runners/emr-pipeline.sh
- experiments/runners/embedding-backlog.sh (header only)
- experiments/runners/failure-recovery.sh (header comment only)
- experiments/runners/lib.sh

OUTPUTS: none.

COMMANDS RUN:
- `bash -n` on every .sh under experiments/ and load-tests/: all pass.
- `shellcheck -x` on every .sh under experiments/ and load-tests/: clean, exit 0.
- `python3 -B -I experiments/scripts/validate_manifests.py`: exit 0, "PASS 6 manifest(s) valid", sum of hard ceilings 14.25 USD. The approvedCommit placeholder note appears for all 6 manifests, as expected.
- `grep` for leftover `STAGE_ARGS_DIR`, `PENDING` and `open item` text under experiments/ and load-tests/: none.
- `git status --short experiments load-tests`: both directories are untracked, so nothing here is committed yet.
- One combined command, a refusal check of the two runners, was blocked by `guard-dangerous.sh`. It was blocked as class F1 because it contained `--profile enriched`, the runner's own flag. The runners were not run, and I did not work around the block. This is the known false-positive pattern in `docs/agents.md`, and it will also hit any agent that types `emr-pipeline.sh ... --profile`.

TEST RESULTS: No sbt run, because no sbt-checked path was touched. The stop hook did not name any file.

VALIDATION RESULTS:
- The new runner `queue-scaling.sh` and the changed `emr-pipeline.sh` were checked only with `bash -n` and shellcheck. Neither was executed, and no AWS call was made.
- Their AWS paths are untested until the human's first run. The unverified parts are the `application-autoscaling` and `sqs` query paths, the `TargetTracking-service/...` alarm prefix, and the JSON shapes the sampler reads.

ASSUMPTIONS:
- The H1 service and queue names come from the human through `SCHOLARCHAIN_WORKER_SERVICE` and `SCHOLARCHAIN_EMBED_QUEUE_URL`. The queue URL is never recorded; only the queue name is.
- Target tracking needs enough low data points before it scales in, and that can take well over 15 minutes. The 2400 s scale-in wait is a guess. If the policy does not scale in, the runner records that outcome and resets the desired count itself.
- Task prices are about $0.012 per hour each (README estimate). The A and B durations are still unmeasured guesses.

RISKS:
1. ER primary-node heap is an OPEN HUMAN DECISION, written into the A and B manifests (purpose, dependencies) and the runner header (infra report RISKS 1).
   - The entity-resolution step runs on the 8 GiB m5.large primary and needs about 7 to 8 GB of heap on both tier-small and tier-main.
   - A and B may fail at the ER step with an out-of-memory exit, so Spark would never run. The runner records the failure and does not resize the node.
   - A bigger primary node is an expensive scale change that needs a cost estimate and human approval.
2. C's scale-in by the policy may not happen. An idle queue stops reporting, and target tracking does not scale in on missing data. The runner then resets the desired count to 0 and records "scale-in-not-by-policy", and the run exits 1 (a result, not a hidden failure).
3. The reset and purge on exit rely on bash running its EXIT trap after the duration-cap TERM. Sleeps are chunked into 5 s pieces for that reason. This is untested.
4. B may not trigger a managed-scaling scale-out at all. The purpose says so.
5. The runner files are mode 644. run-experiment.sh invokes them with `bash`, so that is fine.
6. `experiments/runners/embedding-backlog.sh` is now orphaned. No manifest uses it, and it calls Voyage. Its header says it needs its own manifest, approval and cost estimate.
7. I could not delete or rename the old C manifest. The id and file name `exp-c-embedding-backlog` stay, because the validator requires id to equal the file name. The title and purpose now describe the scaling-policy test.

MANUAL ACTION REQUIRED (human):
1. Decide the ER primary-node heap risk before A and B (bigger primary, or accept a possible failure).
2. Confirm the H1 30-minute hold variant, as infra asked.
3. Commit the phase, then run `experiments/scripts/set-approved-commit.sh <sha>`, then `--check-only` on each manifest.
4. For C, export `SCHOLARCHAIN_ECS_CLUSTER`, `SCHOLARCHAIN_WORKER_SERVICE` and `SCHOLARCHAIN_EMBED_QUEUE_URL` (names only), then run `scripts/run-experiment.sh` with the admin profile in a plain shell.
5. Decide the `SCHOLARCHAIN_EXP_SET_SCALING=yes` opt-in for A and B, as before.
6. A and B need the DBLP slice file (tier-small for A, tier-main for B) uploaded to the raw bucket, `run-bounded-pipeline.sh --upload-only` done, a package record, and the cluster ID.

BLOCKED-ON OWNER: none for my deliverables. For information only: the guard's F1 false positive on a `--profile` flag that is not an AWS flag is a factory-engineer matter if it matters to anyone.
BLOCKED-ON EVIDENCE: none.
NEXT GATE: documentation-engineer, then wave 4 `scripts/check.sh` gate 4 (the validator passes), then code-reviewer.

Run record: no run in this revision, so there are no run IDs, Region or times. approvedCommit is still the 40-zero placeholder in all 6 manifests. Commit SHA is not applicable.
Raw result locations (future runs, under `<results dir>/<outputPrefix>/run-<UTC>-<commit12>/metrics/`):
- A and B (unchanged names): `context.json` (now also pipelineProfile, pipelineSlice, pipelineRunLabel), `scaling-policy-before.json`, `scaling-policy-after.json`, `pipeline/`, `emr-capacity-samples.jsonl`, `emr-steps.json`, `emr-cloudwatch.json`, `cost-inputs.json`.
- C (new): `context.json`, `events.jsonl`, `queue-and-service-samples.jsonl` (one timestamp per sample carrying queue visible, in-flight and delayed, plus service desired, running and pending), `scaling-config.json`, `scaling-activities.json`, `scaling-alarms.json`, `cloudwatch-window.json`.
- F: unchanged.
Observed measurements: none. Nothing ran.
Failed runs: none.

## Changes in detail

Experiment C (the H1 scaling-policy test)
- Runner: `experiments/runners/queue-scaling.sh`, run only through `run-experiment.sh` by the human. It refuses under CLAUDECODE.
- Read-only checks first. The queue must be empty, so it never purges messages it did not send. The service must be at desired 0 and running 0. The scalable target's min must be 0 and its max must not exceed the manifest's `ecsMaxTasks` of 2.
- Sampling: queue depth and the service desired, running and pending counts every 30 s, with one timestamp per sample. Two baseline samples come first.
- Seed (AWS write): 30 harmless test-marker messages through `sqs send-message-batch`, which is 3 times the target of 10. Nothing consumes them.
- Observe scale-out until running reaches the maximum or 1200 s pass, then hold 180 s.
- Purge (AWS write, once, `sqs purge-queue`), then observe scale-in for up to 2400 s.
- Reset (AWS write): if the service is still above 0, it runs `ecs update-service --desired-count 0` and records that.
- Exit trap: the purge and the reset also run on any exit or TERM, but only after the seed has happened. A refused run touches nothing.
- Collect read-only: CloudWatch SQS and ECS metrics, scaling activities, scaling config and the target-tracking alarm states.
- Limits are `ecsMaxTasks` 2 and `maxConcurrency` 2. The runner flags any sample with running above the maximum.
- `purpose` states that queue depth and task counts are measured and drain time is NOT measured, because no module consumes the queue. It also states that the tasks hold 30 minutes, never call Voyage, and that every AWS write is made by the runner.
- The "PENDING human decision" marker is removed. The real embedding run is not part of C.

Experiments A and B
- `emr-pipeline.sh` now takes `--profile` and `--slice`, and passes `--profile`, `--slice` and `--run-label` to `run-bounded-pipeline.sh`. It no longer uses `--stage-args-dir` or `SCHOLARCHAIN_STAGE_ARGS_DIR`.
- The run label is experiment id + commit12 + UTC time, so a rerun gets a new label.
- The runner refuses the enriched profile on any slice other than tier-main.
- The profile and slice are in each manifest's runner array and in `configuration.profile`, `configuration.slice` and `configuration.inputChoice`.
- The "depends on missing stage files" markers are removed, and the ER heap risk is an open human decision in both.
- A runs profile dblp-only on tier-small. That is the smallest tier (56,345 works measured), the DBLP-only scalability tier, and the AP7 slice.
- B runs profile dblp-only on tier-main (101,934 works, about 1.8 times A's input), with managed scaling 2 to 4.
- B's input choice, with the reasons:
  - dblp-only works on any tier slice, and enriched only on tier-main. The larger input is therefore a slice change, run DBLP-only so that A and B differ in size and scaling limits but not in enrichment.
  - tier-large (394,713 works) is not chosen. It is about 7 times tier-small and would not fit the 2.5 h cap and the $3.00 ceiling.
  - A higher partition count is not chosen. The committed stage files pass no `--reducers` or `--shuffle-partitions`, and those files belong to infra-engineer.

Experiment F
- The worker-service tasks never embed and the service sits at desired 0, so F's run-task job and its stop-task are unchanged.
- I added a safeguard in `lib.sh` `exp_ecs_env`. The runner refuses `SCHOLARCHAIN_WORKER_TASK_DEF` if it names the worker-service definition, because a command override meant for the embedding job would be passed to that definition's `sh -c`. This also covers the optional `embedding-backlog.sh`.
- The F text and the queue note in `lib.sh` no longer cite the old "SQS decision" open item.

## Updated experiment table (USD)

| Exp | Measures | Limits (emr min/max, ecs max, concurrency) | Estimate | Hard ceiling | Duration cap | Open dependencies |
|---|---|---|---|---|---|---|
| A | dblp-only on tier-small at EMR held at 2 units: records, tasks, duration, shuffle, failures, cost | 2/2, 0, 1 | 0.71 | 2.00 | 7200 s | ER primary heap (open human decision); raw upload, jars uploaded, package record; human OK for the scaling write. Limit: the ER step may fail |
| B | dblp-only on tier-main under managed scaling 2 to 4: requested, provisioned and released capacity over time | 2/4, 0, 1 | 1.30 | 3.00 | 9000 s | Same as A. Limit: a scale-out is not guaranteed; no partition-count variant |
| C | Queue depth and desired, running and pending task counts of worker-service over seed, scale-out, purge and scale-in (30 messages, max 2 tasks), plus scaling activities and alarm states. NOT drain time | 0/0, 2, 2 | 0.30 | 0.75 | 5400 s | Phase 14 runtime-on deploy with the H1 service; human confirms the 30-minute hold. Limit: scale-in by the policy may not occur (idle queue) |
| D | Concurrency 1, 10, 50 and 100: p50/p95/p99, throughput, errors, ECS, CPU, memory, throttles, Neptune CPU | 0/0, 2, 100 | 1.95 | 5.50 | 3600 s | Phase 14 deploy; provider rate limits; question review (unchanged) |
| E | 12 questions x 4 repeats x modes graph, vector, fused (concurrency 2) | 0/0, 2, 2 | 0.53 | 2.00 | 3600 s | Phase 14 deploy; embedded vectors with the current model ID; retrievalMode in the image; question review (unchanged) |
| F | One worker termination, then the same job resumed | 0/0, 1, 1 | 0.15 | 1.00 | 1800 s | Phase 14 embedding proven (G15, V-H17). No poison or dead-letter demo (no consumer) |
| **Sum** | | | **4.94** | **14.25** (at most 25; headroom 10.75) | | |

The Sum row comes from the validator's output for the ceilings (14.25). The estimates are the manifests' own figures added by hand (0.71 + 1.30 + 0.30 + 1.95 + 0.53 + 0.15 = 4.94). The ceiling change since wave 3: C went from 2.00 to 0.75, and the other five are unchanged.
