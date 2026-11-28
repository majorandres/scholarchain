STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: Phase 15 window-2 prep W2-E1, main checkout (items 1 to 7). Edits only under experiments/** and load-tests/**. No commit, no sbt, no AWS write.
FILES CREATED:
- /home/majorandres/scholarchain/experiments/scripts/generate_e_questions.py (193 lines)
- /home/majorandres/scholarchain/load-tests/questions-e.txt (39 lines, generated; untracked)
- /home/majorandres/scholarchain/load-tests/tests/stub-query-server.py (87 lines)
- /home/majorandres/scholarchain/load-tests/tests/test-provider-limit-stop.sh (120 lines)
FILES MODIFIED (git diff --numstat, added/removed):
- experiments/manifests/exp-e-retrieval-modes.json 36/18 (rewritten text)
- experiments/manifests/exp-f-api-task-stop.json 7/7
- experiments/manifests/exp-f-failure-recovery.json 2/1
- experiments/manifests/exp-d-query-load.json 4/4
- experiments/manifests/exp-d-query-load-c100.json 4/4
- experiments/manifests/exp-a-baseline.json, exp-b-scale-2core.json, exp-b-scale-4core.json, exp-c-embedding-backlog.json: 1/1 each (approvedCommit reset only)
- experiments/runners/api-task-stop.sh 65/19
- experiments/runners/lib.sh 32/11
- experiments/runners/failure-recovery.sh 12/4
- experiments/runners/embedding-backlog.sh 10/3
- experiments/tests/test-fixed-size.sh +83
- load-tests/load-client.sh 17/6 (comment B5, plus the stop-record note string)
COMMANDS RUN:
- git diff/--stat, git status, git log (read-only).
- Read-only AWS with scholarchain-ro: s3api list-buckets (bucket name kept in a shell variable, never printed), `s3 ls` of run 8's export/semantic-units/, and one `s3 cp` of researcher-profile.jsonl to the scratchpad (outside the repo).
- Local: bzcat and grep of the local tier-small and tier-tiny slice files, jq, sha256sum.
- python3 -B -I of the generator (self-test, write, --check) and of validate_manifests.py.
- bash of the two test scripts, bash -n and shellcheck -x, and a rendering of the printed stop block.
- The D fixture ran against 127.0.0.1 only.
- Guard blocks, not worked around: (1) a `mkdir -p $S/run8` write target with a variable (W4), retried with a literal path; (2) an awk `$0` in a pipe (X1 false block), replaced with other commands; (3) a python heredoc editing lib.sh (X1), used the Edit tool.
TEST RESULTS:
- load-tests/tests/test-provider-limit-stop.sh: passed 48, failed 0 (9 cases). With a mutant client in the scratchpad (400 removed from the signal regex), the test gives 5 FAIL and 43 pass.
- experiments/tests/test-fixed-size.sh: passed 48, failed 0 (was 29). With the empty-policy normalization disabled and the None guard mutated, it gave 2 FAIL (the 0-byte note and the None case). Both mutations were reverted, and the file re-ran 48/0.
- generate_e_questions.py --self-test PASS, and --check PASS (committed file equals regenerated text).
VALIDATION RESULTS:
- validate_manifests.py: PASS, 9 manifests valid, 9 placeholder NOTEs, sum of hard ceilings 18.50 USD.
- jq empty: ok on all 9 manifests and the schema.
- All 9 manifests carry approvedCommit 0000000000000000000000000000000000000000 (grep count 1 each).
- bash -n: 14 files OK. shellcheck -x: 14 files OK (experiments/runners/*.sh (6), experiments/scripts/*.sh (1), experiments/tests/*.sh (1), load-tests/*.sh plus load-tests/tests/*.sh (6)).
- The printed api-task-stop block was rendered from the heredoc with test values. It shows the short ID and `$(...)` lookups literally, and no ARN.
ASSUMPTIONS:
- Window 1's "scholarchain-ro lists with --return-metadata, rc 0" is taken from the orchestrator notes. I did not re-run it.
- The SDK 400 statusCode is assumed. rag-engineer's module test covers it, not this work.
- Stub response shapes are read from the code, not recorded from the deployed API.
- The $0.0025 graph-mode cost is still the Phase 9 assumption (not measured).
RISKS:
1. D's questions-default.txt has windows "2022", "2023" and "2020 and 2023", and the tier-small slice holds DBLP works of 2024 only. D's runs on B's graph will likely return empty or insufficient-evidence answers for those. I did not change the file because D keeps it at 12. For E, G uses 2024 or no window. This is a decision for the human or a later D work order.
2. Real finding in lib.sh: jq 1.6 returns exit 0 for `jq -e .` on empty input. So the real CLI's 0-byte get-managed-scaling-policy answer was passing the fixed-size check by accident, and a failed empty read would pass too. exp_scaling_step now normalizes a 0-byte or whitespace policy to `{}` and prints a note. The calling code already checks the CLI's exit code, and the capacity check still runs.
3. load-tests/tests/*.sh is not wired into scripts/check.sh. Gate 2 loops only experiments/tests/*.sh (check.sh:131). Wiring is an infra-engineer change. The new ECS and empty-policy cases are in experiments/tests/test-fixed-size.sh, so they are gated already.
4. load-tests/questions-e.txt is untracked. retrieval-modes.sh refuses an untracked file, so it must be committed. Then the human re-pins approvedCommit with set-approved-commit.sh.
5. E's runner does not pass --stop-on-provider-limit (only D's does). If the balance runs out mid-E, the requests fail as results with no clean stop. Adding the flag means editing load-tests/retrieval-modes.sh (mine) plus a test. I did not do it, because the order did not ask for it.
6. Residual API shape: stop-task still needs the full ARN. The human's block resolves it in their terminal. If the lookup finds nothing, the block refuses.
7. T targets assume B's researcher-profile.jsonl equals run 8's. The pre-E check in the manifest confirms it. The fallback is spelled out in the manifest (tSelection.ifUnitSelectionChanged).
8. A homonym risk remains for T names (a plain name that also belongs to a non-profile researcher). DBLP gives homonyms numeric suffixes and the candidate rule excludes digit names, so this is low. The report must still treat any ambiguous-name abstention as a per-question result.
MANUAL ACTION REQUIRED:
- Human: commit the changes, then run set-approved-commit.sh. All 9 manifests carry the placeholder.
- Human: pre-E check (written in exp-e vectorBudget.preECheck). After B's export, check the 8 T keys (listed in the header of load-tests/questions-e.txt) against B's researcher-profile.jsonl, and confirm its sha256 equals 616a823a...a71. After B's embed, run the list-vectors listing (index researcher-profile-v1, --return-metadata, --page-size 1000, --max-items 5000) and filter on B's runId in colon form.
- Human decision: the E hard ceiling stays $2.00. It fits for (a) measured costs with all 192 requests at the fused rate plus 2 h of infrastructure: $1.59, and (b) worst recorded cost per query ($0.0075) plus 1 h of infrastructure: $1.87, but not for (c) worst recorded cost plus 2 h of infrastructure: $2.30.
- infra-engineer (optional): wire load-tests/tests/test-provider-limit-stop.sh into scripts/check.sh gate 2.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none (the guard blocks above were avoided, not worked around)
NEXT GATE: code-reviewer on the combined prep set, then the diff to the human, commit, and re-pin approvedCommit.

Run record:
- Manifests: all 9 approvedCommit values are the placeholder. No run was started.
- HEAD at work time: fbe11ac, with an uncommitted tree that includes other agents' storage and scripts edits.
- Run 8 (T source): ap7-tier-small-8. Pipeline commit 89712b4e3e3998966dddd40e5d2ebcb1e05fe818. runId sc-run:v1:9177977c448d5776ba4654f6dbf41e95b8244a404756de1bf298397a5de56f92. Units file read on 2026-11-26 (read-only, scholarchain-ro); sha256 616a823a34a2280293434504c354d4295e0c516735b13f55a03a72fde2477a71, 4,000 lines.
- Slice: tier-small, dblp-only, sha256 4f923f3a...f128. The local file matches B's slice sha.
- Region: us-east-1 (account masked as <account-id>).

Raw result locations: none (no experiment run). Scratch copy of run 8's units file only: /tmp/claude-1001/-home-majorandres-scholarchain/5c180c2c-76a3-4704-9e91-a2e1e8e80fd9/scratchpad/run8/researcher-profile.jsonl

Observed measurements:

ITEM 1, E manifest and questions
- Unit selection since run 8: `git diff 89712b4..HEAD` is empty for modules/spark, modules/rag/src/main (only EmbedMain.scala changed, unrelated to selection or rendering), modules/core/src/main, modules/hadoop, modules/entity-resolution and scripts/emr (stage args). Specifically unchanged: SemanticUnits.scala, ExportJob.scala, ExportIo.scala, Templates.scala and the summarySplit config. The tier-small slice sha256 is unchanged, and the 2026-11-26 dataset commits add tier-tiny only. So the preferred approach holds. The fallback is written in the manifest in case it does not.
- Chosen layout: one file, load-tests/questions-e.txt, G first (index 0-7) then T (index 8-15), one run and one run ID. The load client records the zero-based question_index; each worker takes every second question, so both groups are spread over both workers. 64 requests per mode. Justification: one run ID and time window, and the mode cap is 900 s. At about 25 s per answer that is about 800 s. If answers average above about 28 s the cap truncates the tail, and the per-group counts say so. The report must never pool G and T. Runner argument: `--questions-file load-tests/questions-e.txt`. questions-default.txt is untouched (D keeps it at 12).
- G: 8 questions about Radu Timofte, Masaki Adachi and the whole graph, with windows 2024 or none. Radu Timofte: 51 works in the local tier-small slice, and rank 2 in run 8's researcher-profile.jsonl. Masaki Adachi: 5 works in tier-small, 3 in tier-tiny. Window 1 verified him in A's data.
- T: rule in the generator, the file header and the manifest: 2,464 candidates; stride 308; offset 154; picks at offset + k x stride. The 8 T targets (vector keys) are T0 120/1308, T1 162/3984, T2 202/1700, T3 241/7962, T4 302/4421, T5 40/6115, T6 69/3036 and T7 99/7463, all written as researcher-profile:dblp:homepages/<id>:all. The 8 T texts alternate "What does <name> work on?" and "What is the research of <name> about?". The names are Guy Wolf, Keke Tang, Longguang Wang, Ziquan Fang, Yushi Bai, Sergey Tulyakov, Hongxia Yang and Changxin Gao. Name phrases only, no number or relation.
- Manifest text updated: purpose, costBasis, questions and group separation; title-only paper units with no abstract text, -v1 index names, metadata field names and the colon runId form; scholarchain-ro may list with --return-metadata; --page-size and --max-items, with no --max-results; the listing is human-run (the guard blocks the key field in --query); GetVectors for metadata; the pre-E check and fallback; measured per-mode costs; dependencies.
- Cost arithmetic: per mode, 64 requests: vector $0.087 (64 x $0.00136), fused $0.243 (64 x $0.0038), graph $0.160 (64 x $0.0025, assumed). LLM total about $0.49. Plus $0.43 for 1 h of infrastructure gives an estimate of $0.92. The ceiling stays $2.00.

ITEM 2, D credit-balance stop
- load-tests/tests/ now holds the loopback stub (127.0.0.1 only, free port written to a file, self-terminating) and a test that drives load-client.sh --local. Stop cases (exit 10, stop-record.json, run-meta stopped true, SHA256SUMS verified, read-only raw files): abstention status 400, abstention status 429 (array and object shapes), and the 503 DEPENDENCY_UNAVAILABLE breaker. No-stop cases (exit 0, no stop-record.json, signal 0): a validation MODEL_FAILURE without a status, a refusal-shaped abstention, a MODEL_FAILURE with status 503, an INSUFFICIENT_EVIDENCE reason that names status 400, and normal answers only.
- B5: the load-client.sh header comment now says the provider distinguishes the cases (400 usage-limit or credit-balance-too-low messages; 429 enforced_spend_limit_reached or ramp_limit_exceeded), and that the client counts by status number only because the runtime keeps no message text. I also reworded the note string written into stop-record.json (data text, behavior-neutral, not asserted by the tests).
- D manifests: the "Anthropic console spend limit" text is replaced by "prepaid balance about $8.52, auto-reload off, hard cap, exhaustion returns 400, counted". The "stop path not run" text now names the committed test.

ITEMS 3 to 6
- Item 3: empty-policy cases (0 bytes, whitespace only; fixed pass, capacity mismatch refuse, SET_SCALING refuse, evidence, 0-byte note), and a non-comment grep that emr-pipeline.sh calls `exp_scaling_step "${cluster}" "${policy}"` after the policy read and before the pipeline start.
- A1: the printed stop block shows the short ID only. It looks up the ARN inside the human's terminal (`T="$(AWS_PROFILE=scholarchain-ro aws ecs list-tasks ... ends_with ...)"`), refuses when T is empty or None, and ends with `unset T`. The stop-task query no longer asks for taskArn.
- A1b: short task IDs everywhere. lib.sh: task-launch.jsonl has `taskId` and no `taskArn`; exp_ecs_describe converts taskArn to a short taskId through jq. failure-recovery.sh: stop-task.json carries `taskId`; the second_ok jq compares short IDs. api-task-stop.sh: tasks-final.json has the fixed `taskId` (converted through jq; JMESPath has no split()), and stop-task-response.json is rewritten as {stoppedTaskId, response without taskArn}.
- A2: the gate lists tasks with desired-status RUNNING, reads each task's lastStatus with describe-tasks, and chooses only a RUNNING one; it refuses when none (event no-running-task-at-gate, exit 1, no block printed). gate-printed records chosenLastStatus and taskStatuses. Every ecs-samples line has taskStatuses (short ID and lastStatus), so "replacement RUNNING" is observed. The exp-f manifests' text matches.
- Item 5, run-task "None" guard: exp_ecs_run_job is the only run-task caller. An empty, "None" or "null" ARN returns 3, with a stderr message that shows no ARN; a reported failure returns 1. failure-recovery.sh stops before any poll or stop-task. embedding-backlog.sh breaks out of the launch loop on rc 3. Messages print the short ID only. The tests cover real ARN, None, null, empty and reported failure, plus describe-tasks short-ID output.
- Item 6, vector-count runId: no experiments or load-tests code compares a vector metadata runId with a path run ID. The only such text is in E's manifest, which now uses the colon form, and a note that paths use the dash form.

Failed runs: none (no experiment ran). The only test failures were the intentional mutant checks above, then reverted.

---
Orchestrator notes (not part of the agent's report; formatting condensed, text unchanged):
- Risk 1 (D's questions use 2020-2023 windows; tier-small is DBLP works of 2024 only) goes to the human as a decision.
- Risk 3 (wire load-tests/tests into check.sh gate 2) routed to infra-engineer; risk 5 (E's runner without
  --stop-on-provider-limit) routed to experiment-engineer; both small, no sbt, before the combined review.
