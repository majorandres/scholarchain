STATUS: COMPLETE
OWNER: incident-responder
WORK ORDER: Phase 15 close, L10: incident record for experiment F-api (planned api task stop, 2026-11-28)
FILES CREATED: /home/majorandres/scholarchain/docs/incidents/2026-11-28-f-api-task-stop.md
FILES MODIFIED: none (docs/demo-script.md not touched)
COMMANDS RUN: Read of the spec section, the two agent reports, the F-api manifest and decisions.md lines 180-315. One Bash call with grep and ls for line numbers (read-only). No AWS, sbt, build, test or git write command. The Grep tool was unavailable, so I used grep via Bash.
TEST RESULTS: none run
VALIDATION RESULTS: not run. I wrote the record from the sources only, and did not re-check it against raw files. The file contains no account ID, ARN, bucket name or secret. Job and trace IDs are truncated as in the sources.
ASSUMPTIONS:
- Incident ID INC-2026-11-28-F-API is my choice.
- "Start" is ECS STOPPING at 03:33:36.287Z, and the user-visible start is the first gateway 500 at 03:33:38.044Z.
- "End" is the first gateway 200 at 03:34:12.077Z.
- I used only the sources you listed. decisions.md W2-R was not needed.
- I included the queue-scaling retry (queue-scaling.sh:108-124, 156-190, 277-285) as a related, non-incident row, because the human's decision names it.
RISKS:
- The 403 cause is established by elimination, not reproduced.
- The SIGTERM delay of about 10-12 s, the InterruptedException class, the thread-to-job link and the log-pipe explanation are hypotheses, and the record labels them so.
- The sc-query-2 log line expires about 2026-12-11.
- The lost job's spend of about $0.0027 is a hypothesis.
MANUAL ACTION REQUIRED: none from me. documentation-engineer links the record from docs/demo-script.md item 21 and lists the known limits in Phase 17, with the file:line values in section 11.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: human review of the record, then documentation-engineer in Phase 17. No stop hook named `sbt check` appeared. Had one appeared, I would not have run it.

Incident summary
- ID: INC-2026-11-28-F-API. This was a planned safe failure. The human ran `aws ecs stop-task` on api task bc820b80. Attempt 2 is run-20261128T033117Z-60cd923344d3. Attempt 1 (run-20261128T032630Z-60cd923344d3) was a runner fault: the gate block reached only runner.log, so nothing was stopped.
- Impact: the outage was 34.0 s at the gateway, 36.2 s from ECS STOPPING to the app's first readyz 200, and about 37 s as the runner measured it. All 14 HTTP 500s and the 1 HTTP 503 came from API Gateway, not the app. 4 jobs were in flight, 3 SUCCEEDED, and 75e8b9da was lost (FAILED JOB_ABANDONED on read). The 8 refused requests were replayed into new jobs that SUCCEEDED.
- Root cause, proved: the stop is the designed trigger, and the shutdown hook has no drain and calls shutdownNow. The hook is at ServiceMain.scala:148-151, HttpLayer.scala:400-404 and :284, and ServiceApp.scala:262-265. The interrupted job skips its terminal write at QueryService.scala:508-514.
- Hypotheses, labelled as such: a SIGTERM delay of 10-12 s, the truncated exception line (probably InterruptedException), and the thread-to-job link.
- Measurement flaw: all 844 polls got 403 on ':' paths, caused by curl --aws-sigv4 at load-tests/async-probe.sh:236 and :353 (by elimination). The runner's "36 non-terminal" and "0 abandoned" were not measurements.

Timeline: section 6 of the record, AWS clock, from 03:31:17Z to 04:45Z.

Data-integrity assessment: no data was lost or corrupted beyond the one job. That job has no audit row, and its token spend is unrecorded. Its stored row stays RUNNING forever, so anything counting RUNNING rows counts it. No data store was touched by the exercise or by incident handling.

Actions taken and proposed: no recovery was needed. ECS replaced the task on the same task definition revision. There was no rollback, and scripts/rollback.sh was not used. This agent made no AWS write.

Follow-up owners (Phase 17 known limits, no code changes before submission):
- service-engineer: graceful shutdown, with a feature test as it described.
- experiment-engineer: colon signing at async-probe.sh:236, :353 and :356-358, and the gate block reaching the console at api-task-stop.sh:265-277 with scripts/run-experiment.sh:180-187.
- infra-engineer: an explicit ECS stopTimeout if wanted (none is set, so 30 s applies).

The record also states the Experiment F spec coverage: retry is client-side only, and dead-letter is not shown because no consumer reads the queues.

---
Orchestrator notes (not part of the agent's report):
- Archived verbatim; only the harness's two-space indent was removed.
- Orchestrator check of docs/incidents/2026-11-28-f-api-task-stop.md (250 lines, 13 sections plus Sources) against
  the spec's "Incident and rollback requirements" list: incident ID (title and section 1); start and end time (2);
  detection source (3); user-visible impact (4); trace and run IDs (5); timeline (6); root cause (7); recovery action
  (9); data-integrity assessment (10); follow-up owner and preventive test or control (11). Every field is present.
  The spec's own example "A runtime service task is terminated and ECS replaces it" is this exercise.
- Account-shaped scan (python3 -I script, 12-digit runs between non-alphanumerics) of docs/incidents/ and
  docs/agent-runs/phase-15/: the incident record has 0 hits. The phase-15 folder has 5 hits, all the fixture
  placeholder 000000000000 (three copies of one diff line, and two review notes that cite it). There is no real
  account number.
- The record's content was not re-verified line by line against the raw files. That is code-reviewer's L13 pass for
  the summary; the human reviews the record at the gate.
