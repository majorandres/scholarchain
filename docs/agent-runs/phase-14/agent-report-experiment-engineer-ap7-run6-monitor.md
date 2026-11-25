STATUS: FAILED
OWNER: experiment-engineer
WORK ORDER: Phase 14 AP7 run 6 (RUN_LABEL ap7-tier-small-6, commit 3c833877596c4cb3c477d7e016e2e65807a91563, profile dblp-only, slice tier-small). Read-only monitoring through the end of the spark step.

Summary: the spark step did NOT fail with an exception. It ran 60 minutes with the YARN application in RUNNING state the whole time, then the Step Functions execution ended FAILED (PipelineStageFailed: "An EMR step failed or timed out") and EMR marked the spark step CANCELLED. This is a different outcome from runs 3 (K18) and 5 (K21). Spark got past the first 20 s and past the point where those runs died.

Run record
- Cluster: j-07482151A3V1VIUL16XD (scholarchain-course-analytics), us-east-1.
- Created 2026-11-24 05:21:27Z, ready 05:26:15Z. State at 06:45Z: WAITING ("Cluster ready after last step completed"). I did not touch it. It is still running and billing.
- Step Functions execution pipeline-3c833877596c-20261124T052823Z: started 05:28:24Z, FAILED, stopped 06:44:34Z. The error is PipelineStageFailed, "An EMR step failed or timed out. See the execution history." I did not read the execution history.
- Spark step s-02160772GJ4G85XGBJ10: started 05:44:34Z, ended 06:44:43Z, CANCELLED. EMR gave no FailureDetails (reason and message empty).
- Elapsed: the step ran 60 min 09 s. The execution stopped at 05:44:34Z + 60:00, which is consistent with a 3600 s stage timeout. That is an inference from the timestamps. I did not read the state machine definition.
- Step states: j01 through j09 and entity-resolution are COMPLETED. j01 05:28:25 to 05:30:20Z, j02 05:30:24 to 05:30:26, j03 05:31:23 to 05:32:33, j04 05:33:23 to 05:34:23, j07 05:34:24 to 05:35:22, j08 05:35:23 to 05:36:25, j05 05:37:24 to 05:39:20, j06 05:39:22 to 05:40:06, j09 05:40:24 to 05:42:48, er 05:43:37 to 05:44:33. Spark is CANCELLED.

Raw result locations (read-only, not copied)
- EMR step logs under the cluster's log prefix: `<logbucket>/emr/j-07482151A3V1VIUL16XD/steps/s-02160772GJ4G85XGBJ10/`. It holds controller.gz (written 06:34 local, 1790 B) and stderr.gz (2487 B). There is no stdout object. Container logs and the Spark driver log were not listed or read.
- Spark was submitted with --j09 `s3://<bucket>/hadoop/j09-graph-candidate-export/snapshot=dblp.xml.2026-11-01/run=sc-run-v1-bf868570b374...`, --er `s3://<bucket>/resolved/er-resolve/snapshot=dblp.xml.2026-11-01/run=sc-run-v1-bf86...`, --out `s3://<bucket>/graph`, and --commit-sha 3c833877596c4cb3c477d7e016e2e65807a91563. The jar is jars/3c833877596c/scholarchain-spark-0.1.0-SNAPSHOT.jar.

Observed measurements
- The step stderr (the spark-submit client log) shows the application submitted to YARN (cluster deploy mode, one application ID) at 05:44:45Z. It was ACCEPTED, then RUNNING at 05:44:54Z. Every 30 s report through 06:44:28Z says RUNNING. The log ends there with no final status and no exception.
- The only stack trace in stderr is a benign WARN at 05:44:42Z: `OpensslCipher: Failed to load OpenSSL Cipher. java.lang.UnsatisfiedLinkError: boolean org.apache.hadoop.util.NativeCodeLoader.buildSupportsOpenssl()`. The frames are all org.apache.hadoop and none are in org.scholarchain.
- No org.scholarchain frame, no first exception line and no Caused-by chain exist in the logs I read. That matches the step being cancelled from outside.
- Not observed, because the driver and container logs were not read: whether input load got past the J09 datasets, whether `topics` and `work-topic-links` loaded as empty frames (K21), and any run ID, metric version or counts line. The spark-submit client log does not carry them. The driver log, in the YARN container logs, would show where the 60 min went, for example a stuck or slow stage or a wide-data issue. I did not diagnose it.
- Spark output prefix listing was not done, because the step did not complete. I did not list `s3://<bucket>/graph`, so the output state is unknown.

Failed runs
- Run 6 failed: spark step CANCELLED after 60 min, execution FAILED at 06:44:34Z.

COMMANDS RUN: aws emr list-clusters, list-steps, describe-step, describe-cluster; aws s3 ls and cp (read-only) on the step log prefix; aws stepfunctions list-state-machines, list-executions, describe-execution. All used the default scholarchain-ro profile with `timeout 60`.
- A for-loop poll was blocked by guard class X1 (variable as command word). I did not work around it. I polled with a background `until` loop on describe-step instead.
- Because the poll ran in the background, I reported no intermediate 2-minute states. The only checks were at 06:10Z (spark RUNNING, 26 min elapsed) and at 06:45Z (CANCELLED).
- No repository files were written.

FILES CREATED: none
FILES MODIFIED: none
TEST RESULTS: not run
VALIDATION RESULTS: not run
ASSUMPTIONS: the 3600 s timeout (inferred from timestamps). The state machine definition was not read.
RISKS: the cluster j-07482151A3V1VIUL16XD is still WAITING and billing since 05:21Z. Its termination is an AWS write for the human.
- One of my own command outputs (describe-cluster LogUri) printed the logs bucket name, the account number and the scholarchain-course-sfn role name to my tool output, because the sed redaction did not match the s3n scheme. I redacted them in this report.
MANUAL ACTION REQUIRED: human decides whether to keep or terminate the cluster. The human may also want a read-only fetch of the Spark driver and container logs (YARN application logs under the log prefix) to find where Spark spent 60 min.
BLOCKED-ON OWNER: none for me. This is a result.
BLOCKED-ON EVIDENCE: none
NEXT GATE: orchestrator routes the run-6 failure analysis, probably to spark-engineer, using the driver and container logs. Run 6 evidence is not complete without them.

---
Orchestrator notes (not part of the agent's report):
- The 3600 s timeout is confirmed from the source, not only inferred. `infra/terraform/modules/workflow/variables.tf:19`
  sets `step_timeout_seconds` to a default of 3600, and `main.tf:36` sets `TimeoutSeconds = coalesce(s.timeout_seconds,
  var.step_timeout_seconds)`. The steps use `ActionOnFailure = "CANCEL_AND_WAIT"` (`main.tf:28`).
- Disclosure: the account number and the logs bucket name appeared in the agent's own tool output, which is in
  the session transcript under ~/.claude, not in any repository file or this archive. Reported to the human.
- The spark step was submitted in YARN cluster mode. A cancelled step may leave the YARN application running.
  Terminating the cluster ends it either way.
