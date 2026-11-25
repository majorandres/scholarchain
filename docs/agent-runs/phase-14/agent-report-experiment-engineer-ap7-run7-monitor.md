# Run 7 (`ap7-tier-small-7`) read-only monitoring, experiment-engineer

## Snapshot 1 (16:35:02Z, verbatim)
STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: Phase 14 AP7 run 7 (ap7-tier-small-7), read-only monitoring snapshot. Snapshot taken at 16:35:02Z (2026-11-24).
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: aws stepfunctions list-state-machines, list-executions, get-execution-history; aws emr list-clusters --active, list-steps, list-instances (all with --profile scholarchain-ro); date -u. I first tried `aws emr list-instance-groups`, which is not a valid subcommand and returned an error. I used list-instances instead.
TEST RESULTS: not applicable
VALIDATION RESULTS: not applicable
ASSUMPTIONS: The execution's start of 10:33:59-06:00 equals 16:33:59Z, matching the 16:34Z start you gave. Instances in the 2 groups other than the primary group are assumed to be the CORE group. list-instances returned no instance group type, so I could not confirm this.
RISKS: none observed
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Re-run the snapshot later. The spark step has not started, so the driver stdout.gz and k-core round lines do not exist yet.

Run record
- State machine: scholarchain-course-pipeline
- Execution: pipeline-2f899a8e90c2-20261124T163400Z
- Cluster: j-01516653US0PWGNTJM53 (name scholarchain-course-analytics)
- Cluster created: 16:19:25Z
- Region: not queried (the profile default was used)

Observed measurements
1. Execution status: RUNNING. It started at 16:33:59.874Z.
   - Latest events, newest first:
     - TaskSubmitted 16:34:00.087Z
     - TaskStarted 16:33:59.958Z
     - TaskScheduled 16:33:59.897Z
     - TaskStateEntered J01DblpExtract 16:33:59.897Z
     - ExecutionStarted 16:33:59.874Z
   - The current state is J01DblpExtract.
2. Cluster j-01516653US0PWGNTJM53 is RUNNING. list-steps shows one step so far: j01-dblp-extract, RUNNING, started 16:34:00.4Z, no end time.
3. Instances: 3 running, 1 in one instance group and 2 in the other. All were created at about 16:19:34Z. There is no TASK node (list-instances with --instance-group-types TASK returned empty).
4. The spark step has not started, so there is no driver stdout.gz and no `kcore round` lines. There is no stderr exception to report.
5. Elapsed time since start is about 1 minute, in stage j01. That is on track, with nothing to compare yet. For run 6, Hadoop+ER took about 16 min, then Spark about 50 min before k-core. No k-core rounds have run.

Raw result locations: none collected. This was a monitoring snapshot only.

Failed runs: none in this run. The two prior executions listed (pipeline-3c833877596c-20261124T052823Z and pipeline-a57926ac2127-20261124T024828Z) show FAILED. Those are earlier runs, listed only for context.

Orchestrator notes: the cluster bills from 16:19:25Z (created by the deploy, 15 minutes before the execution
start). The agent's `--profile scholarchain-ro` is the read-only profile, allowed by F1. The failed
`list-instance-groups` call was a typo-level CLI error, read-only.
