STATUS: BLOCKED-ON (the experiments work is complete; the stop hook blocks on storage changes that are not mine and that I cannot test)
OWNER: experiment-engineer
WORK ORDER: add exp-f-api-task-stop (L10, decision "F versus L10"): manifest, runner, the human's stop block; keep exp-f as the worker part; answer the runtime, Voyage and cost questions. No file was changed after the last report.

FILES CREATED: experiments/manifests/exp-f-api-task-stop.json; experiments/runners/api-task-stop.sh; load-tests/async-probe.sh
FILES MODIFIED: experiments/manifests/exp-f-failure-recovery.json (windowPriority added; l10Alignment marked resolved)
COMMANDS RUN: read-only grep/sed/jq; `python3 -B -I experiments/scripts/validate_manifests.py`; `jq empty` on all manifests; `bash -n` and `shellcheck -x` on every experiments/runners/*.sh and load-tests/*.sh; `bash scripts/run-experiment.sh --manifest ... --check-only` (refused as uncommitted, expected); argument and refusal tests of the runner and the probe; a loopback stub in the scratch area (python3 -I, 127.0.0.1 only, a test fixture) with the probe in --local mode. No AWS call, no commit. Several Bash commands were blocked by the guard (text patterns) and rewritten, not worked around.
TEST RESULTS:
- validate_manifests.py: "RESULT: PASS 10 manifest(s) valid". jq empty clean. bash -n and shellcheck -x clean on all runners and load-tests scripts.
- Runner: --help prints the header; --clients 0, --bogus, --gate-after-seconds 200, --abandon-wait-seconds 100 and --interval abc each exit 3; with valid arguments it exits 2 (agent session) before any AWS call.
- Probe: bad phase exit 3; non-loopback --local exit 2; --aws in an agent session exit 2; bad --max-requests exit 3; missing out-dir for a later phase exit 2.
- Stub run (outage 12 to 19 s): load phase recorded 202 with job IDs and 503 DEPENDENCY_UNAVAILABLE during the outage; /readyz samples went 200, 503, 200; the poll loop recorded 12 FAILED JOB_ABANDONED rows; the replay phase recorded 27 replays (accepted originals returned with Idempotent-Replayed true and the same job ID; 6 requests that failed during the outage became new jobs on replay). One test-design bug was found and fixed: the poll loop ended early at a quiet moment between requests; it now also requires load-finished.txt; the re-test passed. The WSL clock is not monotonic (two timestamps out of order), so the report must state the timing resolution.
- NOT tested (needs AWS): ECS sampling, the gate prompt and marker wait, replacement and readiness detection, final collection, SHA256SUMS (only syntax and shellcheck).
VALIDATION RESULTS: sum of hard ceilings 21.50 USD (schema limit 25); 18.50 USD after the git rm of exp-b-burst.json (3.00).

HOW IT WORKS: Async POST /v1/query {question, mode: async} answers 202 with jobId, queryId, state QUEUED (ServiceApp.scala:326-334, ApiJson.scala:53-66, read from code, not from recorded responses); jobs are polled with GET /v1/jobs/{jobId} (ServiceApp.scala:452). load-client.sh keeps no job IDs, so load-tests/async-probe.sh (phases load, ready-loop, poll-loop, replay, ready-once; --local or --aws SigV4; keeps only IDs, states and codes) does the HTTP side. api-task-stop.sh makes NO AWS write: it checks baseline read-only, starts 3 clients (one request every 5 s each, at most 60 requests, 120 s), the readiness and job-poll loops and an ECS sampler (5 s); 25 s after load start it lists running api tasks read-only, picks one, and prints the short task ID, a read-only re-check command (scholarchain-ro list-tasks) and the exact `aws ecs stop-task` block for the human (the block writes the stop response and a marker file with the human's return time to <run folder>/control/). It polls for the marker every 2 s for at most 300 s; without it, it records "no stop signalled", exits 1 and stops nothing. After the stop it records the replacement task (first new running task ID) and readiness (first of two consecutive 200s), polls jobs until all terminal or 360 s after the stop (JOB_ABANDONED appears only after the 300 s stale time, ServiceRecords.scala:294-307), replays every key once (same key, same body), collects service and task records, makes raw files read-only and writes SHA256SUMS. Exit codes: 0 stop, replacement, readiness and replays all recorded; 1 anything else (recorded); 2 refused; 3 usage. The run folder is the run-experiment.sh results directory, outside the repository. The manifest's configuration.incidentReport lists the raw files and timestamps incident-responder needs. Priority is recorded in both F manifests: the api-task stop is required; the worker exp-f is dropped first if window 2 runs long.

ANSWERS FOR THE HUMAN:
- Extra runtime in window 2: about 11 to 13 minutes typical (setup 1; load to gate 0.5; human gate 1 to 2, at most 5; recovery and abandon wait about 6; replay and collect 2). Worst case about 22 minutes by the phase limits (60 + 25 + 300 + 420 + 360 + 180 s), never more than the 30-minute duration cap (1800 s).
- Model and Voyage use: 60 async requests plus up to 60 replays; each makes about 2 to 3 model calls (planner and synthesis) and one Voyage query embedding of about 100 tokens (about 12,000 tokens at most). Replays of accepted originals make no new call; replays of requests that failed during the outage can start new jobs (expected a few, worst 60). Typical 60 queries at about $0.0025 = $0.15; worst RECORDED 120 queries x $0.0075 = $0.90 (not a bound); Voyage about $0.002 at the assumed $0.18 per million.
- Stored vectors added: 0 (query embeddings are not stored vectors). The 500 reserve is unchanged: worker exp-f up to 200 (about 50 expected), demo 300, C 0, F-api 0.
- Cost: estimate $0.30; hard ceiling $1.50 (worst recorded LLM $0.90 + runtime $0.32 for 0.75 h at $0.43 + margin). Limits: ecsMaxTasks 2, maxConcurrency 3, durationCap 1800 s.

DIFF SUMMARY (git status, experiments/** and load-tests/**): modified experiments/manifests/exp-a-baseline.json, exp-b-burst.json, exp-c-embedding-backlog.json, exp-d-query-load.json, exp-e-retrieval-modes.json, exp-f-failure-recovery.json; experiments/runners/embedding-backlog.sh, emr-pipeline.sh, failure-recovery.sh, lib.sh; load-tests/load-client.sh, query-load.sh, summarize-load.sh. New (untracked): experiments/manifests/exp-b-scale-2core.json, exp-b-scale-4core.json, exp-d-query-load-c100.json, exp-f-api-task-stop.json; experiments/runners/api-task-stop.sh; load-tests/async-probe.sh.

ASSUMPTIONS: response shapes (202 reference, job JSON, /readyz 200 versus 503, Idempotent-Replayed header) are read from code; /readyz is reachable with the same SigV4 as /v1/query; a replacement is any running task ID not in the baseline set; the api service desired count is 1 or 2.
RISKS: with desired 1 the stop causes a full outage until the replacement is ready (recorded); the ECS, gate, marker and SHA256SUMS code has never been executed; a replay of a request that never reached the service can start a real model call; exported STS credentials could expire in a long run (the 30-minute cap should cover it, not checked); the runner shares lib.sh's refusal wording "can write to AWS" though it writes nothing.
MANUAL ACTION REQUIRED: the human runs the printed stop block at the gate; review the $1.50 ceiling with the others; `git rm experiments/manifests/exp-b-burst.json`; after the commit, `experiments/scripts/set-approved-commit.sh <sha>` (all ten manifests carry the placeholder).
BLOCKED-ON OWNER: storage-engineer, through the orchestrator, to run `sbt check` after its modules/storage change. I cannot run sbt (my Bash is restricted) and must not touch .claude/.last-test-run. The paths in the hook message (modules/storage/**) are not mine and I did not change them.
BLOCKED-ON EVIDENCE: the hook message, quoted: "BLOCKED by .claude/hooks/verify-tests-ran.sh (SubagentStop): these checked paths changed after this subagent started and after the test marker .claude/.last-test-run was last updated: modules/storage/, modules/storage/README.md, modules/storage/src/main/scala/org/scholarchain/storage/, modules/storage/src/main/scala/org/scholarchain/storage/EmbeddingQueue.scala, modules/storage/src/test/scala/org/scholarchain/storage/ (and 2 more)."
NEXT GATE: storage-engineer's `sbt check` passes; code-reviewer on the new runner, probe and manifest; human commit batch; set-approved-commit.sh.

Run record: no experiment run; fixture runs only (loopback stub, outputs under /tmp/claude-1001/phase-15-loadtest/probe1 to probe3, outside the repo). Raw result locations: none for the experiment. Failed runs: none (the one test-design bug is described above).

---
Orchestrator notes (not part of the agent's report):
- The BLOCKED-ON is the SubagentStop hook seeing storage-engineer's in-progress modules/storage edits (its sbt check
  is running); the experiments work itself is complete. Not a defect of this agent's change.
- Sent to code-reviewer: the new runner, probe and manifest, plus the exp-f priority edit.

## Repair round (fourth-pass findings Q1 to Q5), verbatim

STATUS: COMPLETE (Q1 to Q5 and the nit addressed; the ECS, gate and final-collection code is still not run, only syntax-checked and shellcheck-clean)
OWNER: experiment-engineer
WORK ORDER: code-reviewer fourth pass on the L10 runner, Q1 to Q5 and the c100 nit; experiments/** and load-tests/** only, by Edit, no AWS, no commits.

FILES CREATED: none
FILES MODIFIED: experiments/runners/api-task-stop.sh, load-tests/async-probe.sh, experiments/manifests/exp-f-api-task-stop.json
COMMANDS RUN: read-only grep/sed/jq; `python3 -B -I experiments/scripts/validate_manifests.py`; `jq empty` on all manifests; `bash -n` and `shellcheck -x` on every load-tests/*.sh and experiments/runners/*.sh; runner argument tests; loopback-stub runs of the changed probe paths (python3 -I stub on 127.0.0.1, test fixture in the scratch area, outputs under /tmp/claude-1001/phase-15-loadtest/probe5 and probe6). No AWS, no commit.
TEST RESULTS / VALIDATION RESULTS:
- validate_manifests.py: "RESULT: PASS 10 manifest(s) valid"; sum of hard ceilings 21.50 USD (unchanged; the F-api ceiling stays $1.50); 18.50 USD after the git rm of exp-b-burst.json. jq empty clean. bash -n and shellcheck -x clean for all scripts.
- Runner: `--gate-wait-seconds 300` with the default load now exits 3 ("--load-seconds must be at least gate-after + gate-wait + 30"); with defaults it exits 2 inside an agent session, before any AWS call.
- Stub, changed probe paths: poll-loop with a deadline 3 s ahead ended inside the deadline (exit 0, one full round); replay with a deadline already past wrote one row "DEADLINE-REACHED-REMAINING-REPLAYS-NOT-SENT" and sent none (exit 0); replay with a deadline 60 s ahead sent all 6 replays and no deadline row. (The replay summary line counts the deadline row as a "replay"; cosmetic.)
- Not run (needs AWS): ECS sampling, the gate, marker handling, the in-flight count, the final collection and SHA256SUMS.

What changed, by finding:
- Q1: the load now outlasts the gate wait. Defaults: 2 clients, one request every 8 s each, 240 s, 60 requests (same request count and cost as before), gate-after 25 s, gate-wait 150 s (was 300). The runner refuses unless load-seconds >= gate-after + gate-wait + 30 (205 <= 240). The stop-signalled event now records `loadRunningAtStop` and `nonTerminalJobsAtStop` (an estimate from the job polls every 20 s: jobs submitted before the stop whose latest poll is not terminal or not yet polled). If the load was not running or the count is 0, the runner writes event `no-in-flight-jobs` and ends with exit 1 and the label "NO IN-FLIGHT JOBS ... the JOB_ABANDONED observation is missing ... A recorded result, not a pass." The jobs-polled event records `abandonedJobsObserved`. Cost: unchanged estimate $0.30 and ceiling $1.50 (same 60 requests; the load overlaps the gate and recovery, so it adds no minutes). Worst-case minutes are now about 20 (60 + 25 + 150 + 420 + 360 + 180 = 1195 s), the typical about 11 to 13; the manifest says so.
- Q2: readiness event renamed and extended: `secondConsecutive200Utc` (the confirming second 200), `first200Utc`, `readinessLost` (any non-200 sample after the stop). Readiness is accepted only after a loss was seen or after a 90 s grace after the stop, so an early pair of 200s before the outage shows is not taken as recovery; a stop readiness never showed is recorded with readinessLost false. `replacement-running` is now `replacement-started` (first SEEN in list-tasks RUNNING, which includes PENDING); the running time is startedAt in tasks-final.json (stated in the event and the manifest).
- Q3: the poll loop checks the deadline before every per-job call; the replay phase takes `--until-epoch` (the runner passes duration-cap deadline minus 90 s) and writes a deadline row when cut; the samplers use `--request-timeout 15` and the replays 20. The manifest states the timing resolution honestly: 5 s, 20 s, longer when calls time out, each row has its own time.
- Q4: events.jsonl and ecs-samples.jsonl (all metrics/*.jsonl) are made read-only before SHA256SUMS; a collect-start event is written before that step.
- Q5: both printed commands now carry `--region ${SC_REGION}` (the manifest text too). The manifest dependencies state that every AWS call the runner makes is a read but it runs under the admin profile because exp_init requires it (L1; least privilege is a later change); only the printed stop-task is a write, and it is the human's.
- Nit: exp-d-query-load-c100.json already says "quotas of 3 requests"; no change needed.
ASSUMPTIONS: the 90 s grace and the 20 s poll resolution are my choices; the in-flight count is an estimate at 20 s resolution; the real API shapes are still read from code.
RISKS: (1) Jobs on this API may complete faster than the 20 s poll interval, so the in-flight estimate can read 0 although a job was running; the run is then labelled "no in-flight jobs" (conservative). (2) The new gate-wait of 150 s is shorter; a slower human gets "no stop signalled". (3) The WSL clock jumps seen earlier can disturb the epoch comparisons for the stop time. (4) The ECS and gate code has never been executed.
MANUAL ACTION REQUIRED: none new beyond the earlier list (the human runs the printed stop block within 150 s of the prompt; git rm exp-b-burst.json; set-approved-commit.sh after the commit).
BLOCKED-ON OWNER: none for this work. The stop hook has earlier complained about unrelated modules/storage changes; I cannot run sbt and did not touch those paths.
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer fifth pass on api-task-stop.sh, async-probe.sh and the manifest, then the human commit batch.

Diff summary (git status, experiments/** and load-tests/**, cumulative): modified experiments/manifests/exp-a-baseline.json, exp-b-burst.json, exp-c-embedding-backlog.json, exp-d-query-load.json, exp-e-retrieval-modes.json, exp-f-failure-recovery.json, experiments/runners/embedding-backlog.sh, emr-pipeline.sh, failure-recovery.sh, lib.sh, load-tests/load-client.sh, query-load.sh, summarize-load.sh; new (untracked) experiments/manifests/exp-b-scale-2core.json, exp-b-scale-4core.json, exp-d-query-load-c100.json, exp-f-api-task-stop.json, experiments/runners/api-task-stop.sh, load-tests/async-probe.sh.
Run record: no experiment run; fixture runs only (loopback stub), outside the repo. Raw result locations: none. Failed runs: none.

Orchestrator note: the human must run the printed stop block within 150 s of the gate prompt (new); this goes into
the window-2 batch instructions. Fifth pass requested from code-reviewer.

## Fifth-pass minors S1 to S3, verbatim

STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: fifth-pass minor findings S1 to S3 on the L10 runner and manifest; experiments/** and load-tests/** only, by Edit, no AWS, no commits.
FILES CREATED: none
FILES MODIFIED: experiments/runners/api-task-stop.sh, experiments/manifests/exp-f-api-task-stop.json (load-tests/async-probe.sh unchanged this round)
COMMANDS RUN: read-only grep/sed/jq; `python3 -B -I experiments/scripts/validate_manifests.py`; `jq empty` on all manifests; `bash -n` and `shellcheck -x` on every load-tests/*.sh and experiments/runners/*.sh; the runner with default arguments (exits 2 inside an agent session before any AWS call). No AWS, no stub rerun needed (no probe change), no commit.
VALIDATION RESULTS: validate_manifests.py "RESULT: PASS 10 manifest(s) valid", sum of hard ceilings 21.50 USD (18.50 after the exp-b-burst git rm); jq empty clean; bash -n and shellcheck -x clean (exit 0). Ceiling of exp-f-api-task-stop stays $1.50. TEST RESULTS: not run beyond the above.

Exact changes:
- S1 (manifest, configuration): new `resultRule`, placed before `incidentReport`: the exit code does not carry the JOB_ABANDONED result; exit 0 means stop signalled, replacement seen, readiness returned and replays recorded, even with no abandoned job; the result is stated from the jobs-polled event's `abandonedJobsObserved` and from api-probe/job-polls.tsv (rows FAILED with JOB_ABANDONED and the time each first appeared); if `abandonedJobsObserved` is 0 the report says "no JOB_ABANDONED observed" with the likely causes (jobs finished before the stop, jobs ran on the other task when two api tasks run, or the poll loop ended before the 300 s stale time); `nonTerminalJobsAtStop` is an UPPER-BOUND estimate. The load description now says "UPPER-BOUND estimate". In api-task-stop.sh the stop-signalled event's resolutionNote says the same and points to jobs-polled.abandonedJobsObserved.
- S2: api-task-stop.sh header (steps 4) and the manifest `recovery.readinessReturned` now describe readiness as two consecutive 200s after the last non-200 following the stop, with the event fields `secondConsecutive200Utc` (confirming), `first200Utc` (first of the two) and `readinessLost`; accepted only after a loss was seen or a 90 s grace; a loss first appearing after the grace is still visible in ready-samples.tsv and the report reads the file, not only the event.
- S3: api-task-stop.sh: the loop deadline is now `exp_deadline_epoch 200` (cap minus 200 s = 1600 s), with a comment; the replay cut stays 90 s before that deadline; the refusal check now requires the phases to fit in cap minus 200 s (1195 s needed against 1600, passes). The manifest has `recovery.loopDeadline` stating it, so the final collect calls (up to four reads of 40 s) and hashing finish inside the 1800 s cap.
ASSUMPTIONS: unchanged. RISKS: the ECS, gate and collection code is still not run end to end; the loop deadline now ends loops at 1600 s, which does not affect the planned 11 to 13 minute typical run.
MANUAL ACTION REQUIRED: none new (git rm exp-b-burst.json; set-approved-commit.sh after the commit).
BLOCKED-ON OWNER: none for this work (earlier stop-hook notices concerned modules/storage, not mine; I cannot run sbt).
BLOCKED-ON EVIDENCE: none
NEXT GATE: human commit batch (the manifests freeze at commit), then set-approved-commit.sh.
Run record: no run. Raw result locations: none. Failed runs: none.

Orchestrator note: minor wording and margin fixes after an APPROVE; accepted without another review pass. The final
experiments diff is included in the commit-batch diff for the human.
