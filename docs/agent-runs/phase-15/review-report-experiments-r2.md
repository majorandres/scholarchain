STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 15 second-pass review (read-only) of the experiments/** and load-tests/** change set after the repair round, plus the two infra doc lines. Inputs: diff-experiments-r2.patch (1042 lines, read in full) and the three untracked manifests exp-b-scale-2core.json, exp-b-scale-4core.json and exp-d-query-load-c100.json (read in full).
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS (agent-reported, I did not observe any of these):
- validate_manifests.py reports PASS for 9 manifests. Ceiling sum $20.00, or $17.00 after the git rm. I re-added the ceilings and get 2+3+2+3+1+3+3+2+1 = 20.0.
- shellcheck and bash -n are clean.
- Loopback stub test of load-client.sh: exit 10 and the expected file set in cases 2a, 2b and 3.
- query-load.sh's exit-10 branch was not run.
VALIDATION RESULTS: I read every changed file and the code each one relies on: EmbedMain.scala (exit codes 0/1/2/3 and the summary lines), EmbeddingQueue.scala, Templates.scala and TemplateKit.scala (PaperTemplate), SemanticUnits.scala (paper units), SemanticStage.scala:109, scholarchain-defaults.conf:167, Types.scala, Llm.scala, Records.scala (Abstention), DynamoPorts.scala, Hashing.scala and StableIds.scala (the sc-query:v1: prefix), archive-evidence.sh, run-experiment.sh, failure-recovery.sh, lib.sh, embedding-backlog.sh, query-load.sh, load-client.sh, summarize-load.sh and retrieval-modes.sh.
ASSUMPTIONS:
- The deployed runtime keeps restrictSemanticToRun=true. I rely on the orchestrator's grep for that; I did not see the live environment.
- The dblp-only profile emits no topics. Paper topics render only topicId and label, so they are run-independent anyway.
RISKS:
- The response shape and the provider status for a spend limit are still unverified. The Anthropic console cap is the real backstop.
- rag-engineer's gap 2 (a stale name can still get VERIFIED through a claim that cites only graph items) is unreachable while the run filter is on. It is not closed in code.
- The A, A-4core and C manifests still say their raised ceilings "need the human's approval", but decisions.md:79 approved them. Those words will be frozen when the manifests are committed.
MANUAL ACTION REQUIRED:
- The human accepts or rejects the recall consequence in finding N1, then experiment-engineer corrects the wording.
- Fix the archive procedure in N2 before window 2.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: experiment-engineer makes the text fixes for N1 and N2 (and optionally N3 to N5). code-reviewer confirms them. Then the human commit batch.

VERDICT: REQUEST_CHANGES (two MAJOR findings, both wording-only fixes in manifests that freeze at commit)

ROUND-1 FINDINGS: STATUS
1. D gate cost source: **closed.** The gate now uses a read-only scan filtered by `begins_with(query_id,'sc-query:v1:')` and created_at, written outside the repository. The prefix is correct: Hashing.scala:52-54 plus IdVersion "v1", and evidence-item rows are sc-evidence:v1:. The created_at string comparison drops at most a record in the same second as startedUtc, which is harmless. The jq computation matches bundle_json.S. Two problems remain in the new text; see N2.
2. F has no `--max-units`: **closed.** lib.sh exp_ecs_run_job refuses without the value before any AWS call. failure-recovery.sh and embedding-backlog.sh require `^[1-9][0-9]*$`. F passes 200 to both runs, and its dependencies now wait for the cap.
3. A/B researcher-profile collision: **closed by the human's decision.** A now embeds paper-abstract and B embeds profiles. I checked the run-independence claim: PaperTemplate (Templates.scala:241-307) renders no field that depends on selectionRank, selectedAuthors or runId. Paper topics carry no workCount (SemanticUnits.scala:470-479). The display-name residual is accepted and reported. A new consequence follows; see N1.
4. "Optional" A embed and load: **closed.** A:88 now says MUST.
5. Pipeline-record checksum note: **closed.** A:53 and B:40 state what the record holds and add a human read-back of the slice file.
6. Package-once trap and compare fields: **closed.** The dependency text states the clean-tree and tag conditions. Both B manifests now compare 7 fields, including slice and profile.
7. C/E/F estimates at the t4g rate: **closed.** C is now $0.65 with a $1.00 ceiling, E $0.79, F $0.25.
8. LLM "worst case": **closed.** It is renamed "worst recorded", and the token-budget bound of about $0.0291 per query is stated. I checked (50,000 + 8,192) × 0.5/1e6 = 0.0291.
9. Ceilings excluding idle time: **closed.** A: 2.15 h × $0.83 = $1.78 ≤ $2.00. B-2core: $1.78 ≤ $2.00. B-4core: $2.90 ≤ $3.00. C: $0.79 ≤ $1.00.
10. Usage typo: **closed.** emr-pipeline.sh:46 now has the space.

ANSWERS TO THE REVIEW QUESTIONS
- **(2) Provider-limit stop in load-client.sh:**
  - The stop flag is checked at the top of each loop and set by any client after N consecutive signals. Requests already in flight finish.
  - Two clients can race on stop-info, which has no noclobber. The last writer wins, and `read` takes only the first line. This is benign.
  - Exit 10 runs after run-meta, stop-record and SHA256SUMS are written. The trap removes the work dir. The files are made read-only, and SHA256SUMS is written under noclobber.
  - The new columns are appended as 14-16, so columns 1-13 are unchanged. summarize-load.sh reads $1, $7, $9 and $16, and older files count 0 signals. retrieval-modes.sh does not parse the TSV and does not pass the flag, so it never sees exit 10. No other script reads requests-w*.tsv.
- **(2) query-load.sh exit-10 branch, read only:**
  - The empty slice works under set -u, and `paste` of an empty line gives `levelsSkipped: []`. exp_put stop-record.json, break, then CloudWatch is collected and sc_pass exits 0. This is correct by reading.
  - Note: run-record.json shows COMPLETED, so a stop is visible only through metrics/stop-record.json.
- **(4) `--max-units`:** correct in lib.sh, failure-recovery.sh and embedding-backlog.sh. The two infra doc lines match EmbedMain (the flag is required, exit 2), and infra-engineer authored them, so ownership is fine.
- **(5) B-4core workerOverrides and resultRule:** these match EmbedMain.scala:88-93 and :384-386: 0 means OK or cap-only, 3 means rejects with no failure, 1 means failed, 2 means usage. The summary lines cited (:405, :449-454) exist.
- **(6) restrictSemanticToRun consequence:** the manifests do not state it correctly. See N1.

FINDINGS (ranked)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| N1 | MAJOR | experiments/manifests/exp-b-scale-4core.json:87, :90; exp-e-retrieval-modes.json (vectorBudget.note, diff line 371); exp-a-baseline.json:96 | Window 2 serves the B-4core run with the default `restrictSemanticToRun=true` (scholarchain-defaults.conf:167; SemanticStage.scala:109 filters on the served runId; no Terraform override). | B:90 says "the union with A covers A's papers plus up to 3,000 new ones … up to 5,000 vectors". E says it "reads vectors embedded earlier (A and the one B run)". Both are false for retrieval. B's paper run skips A's papers (EmbeddingQueue.scala:489-491), and rejected ones keep A's version. Those papers stay tagged with A's runId and are invisible to every B-served query, including E's vector and fused modes, D and the demo. B-served paper recall is only what B wrote (at most 3,000). A's 2,000 paper vectors serve only window-1 queries on A's run, so A's L4 retrieval check must happen in window 1. B:87 ("the paper index then holds A's version") should add that the rejected works are invisible too. The manifests freeze at commit, and E's mode comparison and the A5 report depend on this. | experiment-engineer (wording). Human: accept the recall cost. | Re-read SemanticStage.scala:108-110, defaults.conf:167, scholarchain.conf:138, and rag report lines 123-128 and 156-160. |
| N2 | MAJOR | experiments/manifests/exp-d-query-load.json:297-298 (savedTo, command); exp-d-query-load-c100.json:79, :82 | The human saves the gate files as written, then archives "with the window's evidence". | (a) archive-evidence.sh:194-198 copies only `*-record.json` from `--records-dir`. exp-d-gate-audit-scan.json, -reconciliation.json and -projection.json do not match, so they are silently skipped unless each is passed with `--include` (:223-226). That breaks the human's verbatim condition (1), traceability of the c100 decision. (b) The output directory /tmp/claude-1001/phase-15-records/ is under the agent session's temp root. The `>` redirect fails unless the human creates it first, and the human-owned decision evidence sits in a directory agents can reach. (c) The text "Not verified against the ro policy" is stale now that the orchestrator has checked it. | experiment-engineer | Re-read archive-evidence.sh:194-226. |
| N3 | MINOR | exp-d-query-load.json:287 (threshold); exp-d-query-load-c100.json:70 | Per-client threshold 3 with quotas of 3 per client at c100 (300/100) and 4 at c50 (200/50). | At c100 the third signal can only arrive on a client's last request, so the stop records but prevents almost nothing. At c50 it saves at most one request per client. Provider 429 rate limits (a throughput result the c100 purpose says to measure) also trigger the stop and skip later levels. Refused calls cost nothing, so there is no budget impact. The text should state both points so the report labels the stop correctly. | experiment-engineer | load-client.sh:239, 285-293, 300-305 |
| N4 | MINOR | experiments/runners/failure-recovery.sh (second_ok, unchanged logic); exp-f-failure-recovery.json:437-438 (resultRule, exitBehaviour) | F's units come "from the graph run loaded in Phase 14". By window 2, A and B have written keys in the same key space. | Overlapping keys with other text are rejected, so EmbedMain exits 3. The runner requires every exit code to be 0, so F is recorded as failed. Overlapping keys with the same text are all skipped, so the stop and resume show no work. resultRule lists 3 as "rejects, no failure" but does not say the runner counts it as a failure. Pick an F units file from an index A and B do not embed, or state how exit 3 is classified. | experiment-engineer | failure-recovery.sh second_ok expression; EmbedMain.scala:384-386 |
| N5 | MINOR | exp-a-baseline.json:13, :36; exp-b-scale-4core.json:22; exp-c-embedding-backlog.json (purpose, costBasis) | Commit as is. | The texts still say the raised ceilings "need the human's approval" or "the human must approve", but decisions.md:79 approved A $2.00, B-4core $3.00 and C $1.00. The frozen manifests would show the approval as still pending. | experiment-engineer | decisions.md:78-82 |

FINDINGS BY OWNER
- experiment-engineer: N1, N2, N3, N4, N5
- human (decision): N1 (whether the window-2 paper recall cost is acceptable)

---
Orchestrator notes (not part of the agent's report):
- The human accepted N1 with conditions (decisions.md, "Window-2 paper recall"). N1 to N5 routed to
  experiment-engineer in one wording round; a short confirmation by code-reviewer follows.

## Third pass (diff-experiments-r3.patch), verbatim

STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 15 third pass, read-only. Checked experiment-engineer's wording fixes for N1 to N5 in diff-experiments-r3.patch, plus the untracked exp-b-scale-2core.json, exp-b-scale-4core.json and exp-d-query-load-c100.json. The human's N1 conditions are in decisions.md:98-106, "Window-2 paper recall".
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: Agent-reported, not observed: validate_manifests.py "PASS 9" after the JSON quote fix, and jq empty clean. I did not run any parser.
VALIDATION RESULTS:
- I read in full the touched sections of A, B-2core, B-4core, C (cost), D (gate), c100 (gate), E and F, and the r3 patch headers.
- JSON validity by eye: every embedded double quote I found is escaped (D:86-87 and c100:79-80, `\"$EVIDENCE_BUNDLE_TABLE\"`, `\"S\"`, `has(\"tokens\")`). Backticks and apostrophes are inside strings. No stray quote in B-4core:70-110, B-2core:70-100, E:1-72, F:36-80 or C:14-23. This is a reading, not a parse.
- The script hunks are the same size as in r2, and the scripts I reviewed last round are unchanged. No regression there.
- I checked F's new units-file choice against the code: `collaboration-path` exists (SemanticUnits.scala:113), and embedding.batchSize is 128 (defaults.conf:123).
ASSUMPTIONS: scholarchain-ro may read S3 Vectors metadata to list vectors by runId (E's questionVisibility step 1). Unverified.
RISKS: rag-engineer's gap 2 (an unchecked name in a claim that cites only graph items) remains closed only by the run filter. The gate files stay under /tmp/claude-1001; the sha256 the human records at decision time mitigates that.
MANUAL ACTION REQUIRED: experiment-engineer fixes R1. Optionally R2 and R3 too.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: experiment-engineer edits R1 (one sentence), code-reviewer confirms, then the human commit batch.

VERDICT: REQUEST_CHANGES (one MAJOR, a one-sentence fix)

ROUND-2 FINDINGS: STATUS
- N1 (visibility under restrictSemanticToRun): **closed except for one statement (R1 below).**
  - B-4core:90 drops "5,000". It says B writes min(3,000, file units − overlap − rejects), reports any shortfall, says A's papers are invisible in window 2, and puts A's L4 retrieval check in window 1.
  - A:96 states the same visibility rule and that skipped units do not count toward the cap. This matches decisions.md:104 and EmbeddingQueue.scala:120-121.
  - E:56 (`visibleVectors`) is correct.
  - E:57 (`questionVisibility`) offers a wrong alternative method; see R1.
- N2 (gate archive and directory): **closed.**
  - D:85 and c100:82 give `mkdir -p` and an exact archive command with three `--include`. That matches archive-evidence.sh:194-198 (records-dir copies only `*-record.json`) and :223-226 (`--include`).
  - The sha256 is recorded at decision time, and the stale "not verified" text is replaced (D:86).
  - The /tmp/claude-1001 path is kept; the sha256 mitigates it.
- N3 (threshold limits and labelling 429s): **closed.**
  - D:75 and c100:71 state that the stop prevents little and that it also fires on 429 rate limits.
  - The report label is "model provider refusal or rate limit (closest signal)".
  - Nit: c100:71 says "quotas of 3 to 4"; 300/100 is exactly 3.
- N4 (F rejects and exit 3): **closed for the exit-3 issue.**
  - F:63 now uses the B run's collaboration-path file and forbids collaboration-community, which Phase 14 embedded.
  - It adds a read-only key-overlap check before the run.
  - F:57 and F:63 say the runner records exit 3 as a failure and the report classifies it as rejects.
  - Wording left over from the change is R2.
- N5 (approval wording): **closed.** A:5 and :22, B-4core:5 and :22, and C:5 and :22 now cite the human's approval of 2026-11-26. A grep for "must approve" or "needs the human's approval" finds nothing.

FINDINGS (ranked)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| R1 | MAJOR | experiments/manifests/exp-e-retrieval-modes.json:57 (questionVisibility, step 1) | The human takes the second method allowed: "the paper-abstract and researcher-profile unit files of B's export, whose entity IDs are the keys". | A paper being in B's unit file does not mean it has a B-tagged vector. The file also holds papers skipped because A already embedded them (they stay A-tagged), papers rejected for different text (A's version is kept), and papers past the 3,000 cap (notReached, no vector at all). By B-4core:90's own arithmetic that can be about 1,000 or more papers. Questions about those papers would be marked "visible", which is exactly the misclassification the human's condition (decisions.md:101-103) is meant to prevent. Only the first method, listing vectors whose metadata runId is B's run, gives B-tagged keys. Fix: delete the unit-file alternative, or restrict it to the units that B's paper run actually wrote. | experiment-engineer | Re-read EmbeddingQueue.scala:120-121 and 489-501 (skipped and rejected units are not written for B), :526-544 (notReached), and E:57. |
| R2 | MINOR | experiments/manifests/exp-f-failure-recovery.json:5, :38, :43, :51 | Read F after the N4 change. | Text no longer matches F:57 and F:63. The purpose and note still say "about 200 chunks", and `chunks` is still 200, while the file is now about 50 units. datasetSnapshot.note still says "taken from the graph run loaded in Phase 14", but it is now the B run's collaboration-path file. | experiment-engineer | Re-read F:5, 38, 43, 51, 57, 63. |
| R3 | MINOR | experiments/runners/failure-recovery.sh (pass condition; the logic predates this change) together with F:63 | A units file of about 50 units is one Voyage batch (batchSize 128), and stop-task comes 60 s after RUNNING. | The first task will probably finish before it is stopped. The recovery run then skips every unit and exits 0, and the runner reports PASS "first task stopped, recovery run exited 0" although nothing was interrupted. This was likely with 200 units too (2 batches). The smaller file makes it more likely. At minimum, F's resultRule should require checking that the first task did not exit 0 and that the recovery run wrote more than 0 units, and the report should label it "no interruption" if not. | experiment-engineer | Re-read failure-recovery.sh (sleep `stop_after`, then the second_ok check) and defaults.conf:123. |
| R4 | MINOR | experiments/manifests/exp-e-retrieval-modes.json:55 | Read E's note. | It still says "It reads vectors embedded earlier (A and the one B run)". The next key (:56) contradicts it: in window 2 only B-tagged vectors are visible. Drop "A and". | experiment-engineer | Re-read E:55-56. |

FINDINGS BY OWNER
- experiment-engineer: R1, R2, R3, R4

Orchestrator note: R1 to R4 routed to experiment-engineer, with a request to state whether exp-f matches L10 (an
API task stop during a light async load) or tests a worker interruption.

## Fourth pass (R1 to R4 status and the new L10 API-task-stop experiment), verbatim

STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 15 fourth pass, read-only. Checked that R1 to R4 are closed and reviewed the new L10 API-task-stop experiment (decision "F versus L10"). Read in full: exp-f-api-task-stop.json, experiments/runners/api-task-stop.sh and load-tests/async-probe.sh (all new), plus the changed exp-f-failure-recovery.json, exp-e-retrieval-modes.json and exp-d-query-load-c100.json.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: Agent-reported, not observed: the async-probe load path was tested against a loopback stub. The ECS parts and the gate were not run. I re-added the ceiling sum by hand: $20.00 + $1.50 = $21.50, or $18.50 after the exp-b-burst git rm, which matches the report.
VALIDATION RESULTS: I also read decisions.md "F versus L10", common.sh sc_require_human_write (:80-85) and lib.sh exp_init.
- JSON: I found no unescaped double quote in exp-f-api-task-stop.json or in the changed E, F and c100 text. This is a reading, not a parse.
- Cost: infrastructure is 0.22 h × $0.43 = $0.09, LLM $0.15, total about $0.26, rounded to $0.30. Worst case is 120 × $0.0075 = $0.90 plus $0.32 = $1.22, which fits the $1.50 ceiling.
- Vector reserve: F-api stores 0 vectors. With F-worker at most 200 (about 50 expected) and the demo at 300, the 500 reserve holds.
- Window-2 priority: the text matches the human's words verbatim (decisions.md:104-108).
ASSUMPTIONS:
- An async job runs in the api task that accepted it, so stopping that task leaves the job QUEUED or RUNNING until the 300 s stale time. I took this from the manifest's citations and did not trace it in services.
- When the API has no ready task, calls fail fast. Not verified.
RISKS: The stop path, the ECS sampling and the gate have never run end to end.
MANUAL ACTION REQUIRED: experiment-engineer fixes Q1. Q2 to Q5 are optional before the commit.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: experiment-engineer repairs Q1 (plus any of Q2 to Q5 wanted), code-reviewer confirms, then the human commit batch.

VERDICT: REQUEST_CHANGES (one MAJOR finding)

R1 TO R4: STATUS
- R1: **closed.** E:57 now uses only the vector-metadata listing by runId. It says the B unit files, the chunk manifest and the reject file cannot give the set of B-tagged keys. That matches EmbeddingQueue.scala:489-497 and EmbedMain.scala:454. It also adds a check of whether scholarchain-ro may list vectors.
- R2: **closed.** F:5, :38 and :45 name the collaboration-path file of about 50 units. The `chunks` key is gone. costBasis still prices 200 chunks, which is a harmless upper bound.
- R3: **closed.** F:58 (interruptionRule) passes only if the first task did not exit 0 and the recovery run wrote more than 0 units. Otherwise the run is labelled "no interruption", even when the runner prints PASS.
- R4: **closed.** E:55 now says only the B run's vectors are visible in window 2.
- Leftover nit: c100:71 still says "quotas of 3 to 4"; 300/100 is exactly 3.

ANSWERS TO THE CHECKS
- **(2) Does the runner write to AWS?** No.
  - Its only AWS calls are `ecs describe-services`, `ecs list-tasks` and `ecs describe-tasks`, through exp_aws_once with one try. The probe's only AWS call is `configure export-credentials`.
  - It does not use scholarchain-ro, contrary to the premise of the check. exp_init calls sc_require_human_write (lib.sh:42, common.sh:80-85), so the runner refuses any profile except the admin `scholarchain`. Its calls are read-only, but they run with admin credentials. The script header says so honestly (api-task-stop.sh:46). See Q5.
  - The printed block is safe. It stops exactly one task: `--cluster` must match `^[A-Za-z0-9_-]+$` (:114), and `--task` is one short ID that must match `^[a-f0-9]{16,64}$` (:218). The ID is picked read-only, as the first of the sorted running tasks of the api service. There is no wildcard and no account number. The read-only re-check command uses scholarchain-ro. The marker is written only when stop-task succeeds (`&&`). The wait is bounded at 300 s, and a missing marker exits 1 with nothing stopped.
- **(3) L10 coverage.**
  - Replacement time: events plus ecs-samples, with startedAt in tasks-final.
  - Readiness return: read from ready-samples.
  - In-flight JOB_ABANDONED: abandon_wait 360 s ≥ 330 s, with 20 s polls. This only works if jobs are actually in flight when the task stops, and that is not ensured (Q1).
  - Idempotent replay: recorded with the Idempotent-Replayed header and same_job.
  - Inputs for incident-responder are listed in full.
- **(4) Probe.**
  - SigV4 uses the same credentials-on-stdin pattern as load-client.
  - `--local` accepts only 127.0.0.1; `--aws` refuses under CLAUDECODE.
  - The raw files hold only IDs, states, codes and keys, never a response body. probe-meta.json holds no URL.
  - The runner makes api-probe/* read-only and writes SHA256SUMS over metrics/**. events.jsonl and ecs-samples.jsonl are left writable (Q4).
- **(5) Cost and priority:** confirmed as summarized under VALIDATION RESULTS.
- **(6) More than one task, service left at 0, or running past the cap:**
  - More than one task: not possible from the runner. Running the block twice hits the same task.
  - Service at 0: the runner never changes the desired count. With desired 1 the outage is short and recorded.
  - Past the cap: possible in rare cases (Q3). If so, run-experiment.sh kills the run at 1800 s and SHA256SUMS is not written.

FINDINGS (ranked)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| Q1 | MAJOR | experiments/manifests/exp-f-api-task-stop.json:43-46 and :86-89 (load 120 s, gate after 25 s, gate wait 300 s, humanGate "about 1 to 2, at most 5" min); api-task-stop.sh:209-250 and :336-343 | The human takes 90 s or more to run the printed block, which the manifest's own typical 1 to 2 minutes allows. | Each client sends at most 20 requests, one every 5 s (async-probe.sh:290-305), so the load ends about 100 to 106 s after it starts. That leaves roughly 75 to 80 s after the gate is printed, plus the run time of the last jobs. A later stop hits a service with no jobs in flight, so the required L10 observation of in-flight jobs (FAILED JOB_ABANDONED) is silently missing. The runner still exits 0: its pass condition (:336-343) needs only a replacement, readiness and replay exit 0. It records nothing about the load still running or how many jobs were in flight at the stop. Fix options: run the load longer than the gate wait (load-seconds up to 300 with max-requests to match), or shorten gate_wait to fit inside the load. In addition, record `loadRunningAtStop` and the count of jobs not yet terminal at the stop in the stop-signalled event, and label the result "no in-flight jobs" when the count is 0. | experiment-engineer | Re-read async-probe.sh:283-318, api-task-stop.sh:181-185, 209-255 and 336-343, and manifest :43-46 and :83-90. |
| Q2 | MINOR | experiments/runners/api-task-stop.sh:273 and :276; manifest :77 | Readiness comes back. | The awk records the time of the second consecutive 200, but the event key is `firstOfTwoConsecutive200Utc` and the manifest says "the first of two". The reported recovery time is off by one sample (5 s). With desired 2, readiness may never be lost, and "readiness-returned" then fires a few seconds after the stop; no event says readiness was actually lost. Separately, `replacement-running` is taken from list-tasks `--desired-status RUNNING`, which also includes PENDING tasks. So it marks when the replacement was started, not when it was running; startedAt in tasks-final.json gives the running time. Fix the labels and add a `readinessLost` flag. | experiment-engineer | Re-read :154-157, 262-283. |
| Q3 | MINOR | experiments/runners/api-task-stop.sh:120 and :300; async-probe.sh:341-356 and :370-384 | The API answers slowly during or after the outage, for example when the integration times out instead of failing fast. | Each probe call may take up to request_timeout (30 s). The poll loop checks its stop file only between full passes over up to 60 jobs, and the replay phase (60 calls in series) checks no deadline. The `need` budget (1345 s, "worst 22 min") assumes fast calls. The `wait "${poll_pid}"` at :294 or the replay can then overrun, and run-experiment.sh kills the run at 1800 s before service-final, tasks-final and SHA256SUMS are written. The stated 5 s readiness resolution also does not hold while calls time out; time_total_s records it. Suggest checking the deadline inside the job loop and the replay loop. | experiment-engineer | Re-read the cited lines. |
| Q4 | MINOR | experiments/runners/api-task-stop.sh:320-322; header :36-37 | Collection step. | The header says "make every raw file read-only", but events.jsonl and ecs-samples.jsonl (created by exp_new_log) are never chmod'ed. Only api-probe/* and *.log are. Both files are in SHA256SUMS, so a later edit would be detected, but the claim is false. | experiment-engineer | Re-read :164-165 and 320-322, and lib.sh exp_new_log. |
| Q5 | MINOR | experiments/runners/api-task-stop.sh:227; :46 | The human's stop terminal has a different default Region, and the runner runs under the admin profile. | (a) The printed stop-task has no `--region`, while the runner uses SC_REGION. A Region mismatch fails safe (stop-task errors, no marker, "no stop signalled"), but it wastes the gate. Add `--region <SC_REGION>` to both printed commands. (b) A runner whose AWS calls are all reads still needs the admin profile, because exp_init requires it. Least privilege would allow scholarchain-ro for the runner. This is a design note; state it in the manifest so nobody assumes the runner used the ro profile. | experiment-engineer | common.sh:80-85, lib.sh:42-43 |

FINDINGS BY OWNER
experiment-engineer: Q1, Q2, Q3, Q4, Q5

Orchestrator note: Q1 to Q5 and the c100 nit routed to experiment-engineer in one round.

## Fifth pass (Q1 to Q5 repairs), verbatim

STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 15, fifth pass (read-only). I checked whether experiment-engineer's repair round closed Q1 to Q5. I re-read in full experiments/runners/api-task-stop.sh, load-tests/async-probe.sh and experiments/manifests/exp-f-api-task-stop.json.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: As reported by the agent, not observed by me: the load part was tested against a loopback stub. The ECS parts and the gate have not been run.
VALIDATION RESULTS:
- I read every changed line and redid the timing arithmetic below.
- Manifest JSON: I found no unescaped double quotes. The commands in the strings use single quotes. This is a read check, not a parse.
- Ownership: experiments/** and load-tests/** belong to experiment-engineer. No change outside its paths.
ASSUMPTIONS: Stopping a task shows up as a readiness loss within about 30 to 40 s, from deregistration plus the container stop timeout. Not verified on the live stack.
RISKS: The stop path, ECS sampling and the gate have never run end to end. The first live run is the test.
MANUAL ACTION REQUIRED: none required. Optional text tweaks are listed under S1 and S2.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The human commit batch, then set-approved-commit.sh, then `run-experiment.sh --check-only` per manifest.

VERDICT: APPROVE (no critical or major finding remains; three minor ones are listed below)

Q1 TO Q5: STATUS
- **Q1: closed.**
  - The load now outlasts the gate. Two clients send 30 requests each, one every 8 s plus the request time, so they are still sending at 240 s, when the load ends.
  - The latest possible stop is at 25 + 150 = 175 s. The runner refuses any setting where load < gate-after + gate-wait + 30 (:105).
  - loadRunningAtStop and nonTerminalJobsAtStop are written into the stop-signalled event (:260-273).
  - If no job was in flight, the event no-in-flight-jobs is written and the run exits 1 (:274-276, :375-378).
  - abandonedJobsObserved is recorded (:326-328).
- **Q2: closed.**
  - The event now writes secondConsecutive200Utc, first200Utc and readinessLost (:299-307). The awk recomputes from the whole file on every pass and resets after each non-200, so a run of 200s from before the loss cannot be taken for the recovery.
  - The 90 s grace prevents an early false "returned" when readiness was never lost.
  - The event is renamed replacement-started, with a note that list-tasks RUNNING also shows PENDING tasks (:290-292).
  - Small text leftovers: see S2.
- **Q3: closed, with a small leftover margin issue (S3).**
  - Phase sum: 60 + 25 + 150 + 420 + 360 + 180 = 1195 s, under the 1800 s cap.
  - Probe calls now time out at 15 s and replays at 20 s.
  - The poll loop checks the deadline before every job (async-probe :350), so it ends at most about 15 s after the deadline.
  - Replays stop at deadline − 90 and write a DEADLINE-REACHED row (async-probe :377-380).
- **Q4: closed.** metrics/*.jsonl are made read-only before SHA256SUMS (:355-357), and no event is written after that.
- **Q5: closed.**
  - `--region ${SC_REGION}` is now on both printed commands (:230, :232).
  - Otherwise the stop block is unchanged: the same cluster and task checks (:119, :223), one short task ID, the same `--reason` and `--query`, the same `&&`-guarded marker, no wildcard and no account number.
  - The manifest's gate.whoStops and readOnlyChoice (:72, :74) match.
  - The admin-profile note is in dependencies (:123).

FINDINGS (ranked)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| S1 | MINOR | experiments/runners/api-task-stop.sh:264-270 and :371-382 | A job finishes between its last 20 s poll and the human's stop, or is submitted after the last poll. | nonTerminalJobsAtStop counts these jobs as in flight, so it is an upper bound, not an estimate in both directions. The exit-0 path does not need abandonedJobsObserved > 0. A run can therefore pass with no JOB_ABANDONED seen, for example when every in-flight job ran on the other task while desired was 2. With 2 clients sending every 8 s this is unlikely, and abandonedJobsObserved is recorded. The report should state the JOB_ABANDONED result from abandonedJobsObserved and job-polls.tsv, not from the exit code. A one-line resultRule in the manifest would make that binding. | experiment-engineer | I re-read the awk at :266-270 and the pass logic at :371-382. |
| S2 | MINOR | experiments/manifests/exp-f-api-task-stop.json:78; api-task-stop.sh:32-33 | Reading the frozen texts. | Both still say readiness returns at "the first of two consecutive 200s". The event and manifest :105 and :115 now use the second 200 (secondConsecutive200Utc, plus first200Utc). The two descriptions conflict. Also, if readiness is lost only after the 90 s grace, the event records readinessLost=false. ready-samples.tsv still holds the true sequence. | experiment-engineer | I re-read :299-308 and the manifest :78, :105 and :115. |
| S3 | MINOR | experiments/runners/api-task-stop.sh:133, :333 and :339-353 | A pathological slow path: probe calls at the 15 s timeout until the deadline, then the collect AWS calls each hit exp_aws_once's 40 s timeout. | The poll and ready loops end by deadline + 15 s, which is cap − 15 s. Replay then exits at once with a DEADLINE row. The four collect calls could then take up to 160 s, which runs past the cap. run-experiment.sh would kill the run as DURATION-CAP before service-final, tasks-final and SHA256SUMS are written. The raw TSVs remain. A larger margin, such as exp_deadline_epoch 200 for the loops, would close this. The normal path takes about 10 to 12 minutes, far below the cap. | experiment-engineer | lib.sh exp_deadline_epoch and exp_aws_once (timeout 40); I re-read async-probe :344-350 and :377-380. |

FINDINGS BY OWNER
experiment-engineer: S1, S2, S3 (all minor; none blocks the commit)

Orchestrator note: APPROVE. S1 to S3 sent to experiment-engineer before the commit (the manifests freeze).
