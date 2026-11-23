STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: Phase 13, wave 3: experiment manifest schema, validator, manifests for experiments A to F, runners, load client.

FILES CREATED:
- /home/majorandres/scholarchain/experiments/manifest.schema.json
- /home/majorandres/scholarchain/experiments/scripts/validate_manifests.py
- /home/majorandres/scholarchain/experiments/scripts/set-approved-commit.sh
- /home/majorandres/scholarchain/experiments/manifests/exp-a-baseline.json
- /home/majorandres/scholarchain/experiments/manifests/exp-b-burst.json
- /home/majorandres/scholarchain/experiments/manifests/exp-c-embedding-backlog.json
- /home/majorandres/scholarchain/experiments/manifests/exp-d-query-load.json
- /home/majorandres/scholarchain/experiments/manifests/exp-e-retrieval-modes.json
- /home/majorandres/scholarchain/experiments/manifests/exp-f-failure-recovery.json
- /home/majorandres/scholarchain/experiments/runners/lib.sh (sourced helpers, not a runner)
- /home/majorandres/scholarchain/experiments/runners/emr-pipeline.sh (A and B)
- /home/majorandres/scholarchain/experiments/runners/embedding-backlog.sh (C)
- /home/majorandres/scholarchain/experiments/runners/failure-recovery.sh (F)
- /home/majorandres/scholarchain/load-tests/load-client.sh
- /home/majorandres/scholarchain/load-tests/summarize-load.sh (derived tables, stdout only)
- /home/majorandres/scholarchain/load-tests/query-load.sh (D runner)
- /home/majorandres/scholarchain/load-tests/retrieval-modes.sh (E runner)
- /home/majorandres/scholarchain/load-tests/questions-default.txt (12 draft questions)
- /home/majorandres/scholarchain/load-tests/questions-fixture.txt (the Alice Archer fixture question for the local run)

FILES MODIFIED: none.

COMMANDS RUN:
- `bash -n` on all 9 .sh files: all ok.
- `shellcheck -x` on all .sh files: clean, after I fixed two info findings.
- `python3 -B -I experiments/scripts/validate_manifests.py`: exit 0, "RESULT: PASS 6 manifest(s) valid", sum of hard ceilings 15.50 USD.
- The validator with `--manifests-dir` on a deliberately broken manifest in the scratchpad: exit 1, 11 problems listed.
- The validator with `--require-approved`: fails on all 6 (the placeholder).
- `bash scripts/run-experiment.sh --manifest experiments/manifests/exp-a-baseline.json --check-only`: REFUSED "the manifest is not tracked by Git", exit 2. Step 2 requires tracked files and a clean tree, and `--check-only` runs that step too. Its header does not say it skips the clean-tree check, so I did not work around it. This check has NOT passed yet, for any manifest. It can only be confirmed after the human commits (and fills approvedCommit).
- `git merge-base --is-ancestor 0000000000000000000000000000000000000000 HEAD`: exit 128, so the placeholder is refused by run-experiment.sh at step 3.
- Load client refusals only, with no network call: non-127.0.0.1 `--local` is refused; `--aws` is refused under CLAUDECODE; concurrency 101 and max-requests below concurrency are refused. `summarize-load.sh` on a synthetic 5-row TSV gave correct p50/p95/p99, error rate and throughput.
- `emr-pipeline.sh baseline` inside this session: refused (CLAUDECODE), exit 2.
- I did not run the load client against anything, and made no AWS, Anthropic or Voyage call. No process is left running.

TEST RESULTS: No sbt (no sbt-checked path touched). The stop hook did not name any file.

VALIDATION RESULTS: As above. Not exercised yet: `load-client.sh` against a live service (wave 4 does the local run), and every runner past its refusals. Their AWS paths are untested.

ASSUMPTIONS:
- Costs use the infra README prices. LLM per query is assumed to be $0.0025 typical and $0.0075 worst case. The Phase 9 recording gives $0.0015 per question and `ask` gives $0.0024. The $0.0075 worst case is derived from the 50k-token budget at haiku $0.10 and $0.50 per M tokens.
- Voyage price is assumed at $0.18 per M tokens, 250 tokens per chunk. This is unconfirmed.
- A and B pipeline durations (1.5 h and 2 h) and the worker task size are guesses; the README implies about $0.012 per hour.
- The 12 questions in `questions-default.txt` are drafts, unchecked against the loaded snapshot. The first is the smoke-test default question.
- The worker container name defaults to `worker`. The `EmbedMain` units argument form is `["run","--units",URI,"--progress"]`, from its usage text.
- Log streams are found by the task ID at the end of the stream name.

RISKS:
- The runners' variable names, the container name, the log-stream matching and the managed-scaling JSON handling are unverified until a real run.
- Neptune has no query-latency CloudWatch metric, so I collect CPU and queue depth. LLM, vector and graph latency come from the rag-audit export for the window.
- At 100 clients, API Gateway throttling, OVERLOADED 429s or provider rate limits may cap throughput. These are recorded as results.
- Raw ARN-bearing files can contain the account ID. `archive-evidence.sh` redacts its copies, and raw files are never edited.

MANUAL ACTION REQUIRED (human):
1. After committing the phase, run `experiments/scripts/set-approved-commit.sh <phase-commit-sha>` and commit that one-line-per-manifest change. Then run `--check-only` on each manifest in a clean tree.
2. Decide whether the experiment A/B runner may rewrite the live EMR managed-scaling policy (`SCHOLARCHAIN_EXP_SET_SCALING=yes`; Terraform will then show drift). Without the opt-in it refuses when the live policy differs from the manifest limits. A is min 2, max 2. B is min 2, max 4.
3. Experiment C: the SQS decision (wave 2 open item 2). Experiments A and B: the EMR stage argument files (open item 1).
4. Review `questions-default.txt` against the bounded snapshot.

BLOCKED-ON OWNER: none for my deliverables (the two open items above are human decisions already on the orchestrator's list).
BLOCKED-ON EVIDENCE: none.
NEXT GATE: wave 4 `scripts/check.sh` gate 4, which now finds the validator. Also the agent's local run of `load-client.sh --local` against the fixture service. Use `--constraints-json '{"operations":["DIRECT_COAUTHORS"]}' --questions-file load-tests/questions-fixture.txt`.

Run record: No run in this phase. The manifests are approved at this gate. approvedCommit placeholder convention: the committed value is 40 zeros (`x-approvedCommitPlaceholder` in the schema).
- It matches the hex pattern that run-experiment.sh requires, so the script's key check passes.
- It is never an ancestor, so run-experiment.sh refuses it at step 3 (verified: git exits 128).
- The validator accepts it with a NOTE, and rejects it under `--require-approved`.
- The manifest cannot hold the SHA of the commit that contains it. The human therefore commits the phase, runs `set-approved-commit.sh` (it refuses non-hex values, anything not an ancestor of HEAD, a manifest that is not a placeholder, and an agent session; it does a plain sed), and commits again. The approved commit is then the phase commit. The second commit changes only approvedCommit.
- Where the Phase 15 record items live:
  - Commit SHA, Region, times, limits and cost: run-record.json.
  - Manifest sha256: run-record.json.
  - Dataset snapshot: the sha256 of `datasets/dataset-manifest.yaml` plus the manifest's `datasetSnapshot` field, in `metrics/context.json`.
  - Configuration: the manifest's `configuration` field plus context.json.
  - Run IDs: the pipeline record (A, B), the task launch records (C, F), and the load-run `run-meta.json` (D, E).
- Region comes from `SC_REGION`, written into run-record.json and context.json.

Schema versus script: the schema has exactly the keys run-experiment.sh reads (id, purpose, approvedCommit, limits.{emrMinUnits,emrMaxUnits,ecsMaxTasks,maxConcurrency}, cost.{estimateUsd,hardCeilingUsd}, durationCapSeconds, metrics, outputPrefix, runner). The script requires no others, and I changed nothing in it. Extra optional keys: schemaVersion, title, costBasis, datasetSnapshot, configuration, region, dependencies, requiredEnvironment. They are recorded only through the committed manifest and its sha256 in run-record.json. A schema note on `metrics`: run-record counts a metric present when a file or folder under `metrics/` is named exactly `NAME` or starts with `NAME.`. The names include extensions (for example `context.json`), so this works.

Raw result locations (future runs): `<results dir>/<outputPrefix>/run-<UTC>-<commit12>/metrics/`. The default results dir is `/tmp/scholarchain-experiments`. Each file is created once and made read-only. Growing sample files (`*.jsonl`) are created once and only appended to.
- A and B: context.json, scaling-policy-before and -after, pipeline/ (the pipeline record), emr-capacity-samples.jsonl, emr-steps.json, emr-cloudwatch.json, cost-inputs.json.
- C: context.json, queue-metrics-note.txt (says queue metrics are not available), task-launch.jsonl, task-samples.jsonl, task-final.json, worker-logs.json.
- D: context.json, load-c1/, load-c10/, load-c50/, load-c100/ (per-request start time, latency and status), ecs-service-samples.jsonl, cloudwatch-window.json.
- E: context.json, load-fused/, load-graph/, load-vector/ (per-request start time, latency, status, answer status, claim count).
- F: context.json, queue-metrics-note.txt, task-launch.jsonl, task-samples.jsonl, stop-task.json, task-final.json, worker-logs.json.

Observed measurements: none (nothing ran). The cost estimates below are arithmetic, not measurements. The arithmetic is in each manifest's `costBasis`.

Failed runs: none.

Load client and runners:
- `load-client.sh` has `--local http://127.0.0.1:PORT` and `--aws URL`.
  - `--aws` is signed with curl `--aws-sigv4` using `aws configure export-credentials`, and the credentials reach curl only through `printf | curl -K -`.
  - It is refused under CLAUDECODE in `--aws` mode only, so an agent can run `--local`. The runners (all five) refuse under CLAUDECODE always.
  - Bounds: concurrency 1 to 100 (and at most SC_MAX_CONCURRENCY), duration 1 to 900 s, 1 to 5000 requests, request timeout 1 to 120 s.
  - It never prints bodies or credentials. It records only the answer status and claim count from the response.
- Runners write only under `$SC_RUN_DIR/metrics`, never overwrite, and bound every loop by the duration cap.
- AWS writes, all human-run through run-experiment.sh:
  - A and B: optionally `emr put-managed-scaling-policy`, and the pipeline start through `run-bounded-pipeline.sh`.
  - C: `ecs run-task` (at most `--jobs`, which is at most ecsMaxTasks).
  - F: `ecs run-task` twice and `ecs stop-task` once. It stops only the experiment's own task and deletes or repairs nothing.
  - D and E: signed query load only.

Table (all sums are USD):

| Exp | Measures | Limits (emr min/max, ecs max, concurrency) | Estimate | Hard ceiling | Duration cap | Open-item dependencies |
|---|---|---|---|---|---|---|
| A | Bounded corpus on EMR held at 2 units: records, tasks, duration, shuffle, failures, cost | 2/2, 0, 1 | 0.71 | 2.00 | 7200 s | EMR stage argument files (wave 2 open item 1); human OK for the scaling-policy write |
| B | Larger run under managed scaling 2 to 4: requested, provisioned and released capacity over time | 2/4, 0, 1 | 1.30 | 3.00 | 9000 s | Same as A, plus a larger or higher-partition stage set |
| C | 4 parallel run-task embedding jobs, about 10,000 chunks: task times, exit codes, logs, drain time. No queue metrics. | 0/0, 4, 4 | 0.75 | 2.00 | 5400 s | PENDING human decision on SQS-scaled workers (open item 2); Phase 14 load |
| D | Concurrency 1, 10, 50, 100 (20, 60, 200, 300 requests, 120 s each): p50/p95/p99, throughput, errors, ECS tasks, CPU, memory, DynamoDB throttles, Neptune CPU, API Gateway latency | 0/0, 2, 100 | 1.95 | 5.50 | 3600 s | Phase 14 deploy and load; provider rate limits; question review |
| E | 12 questions x 4 repeats x modes graph, vector, fused (144 requests, concurrency 2) | 0/0, 2, 2 | 0.53 | 2.00 | 3600 s | Phase 14 deploy; embedded vectors with the current model ID (Phase 11 G5); retrievalMode in the image; question review |
| F | One worker termination (stop-task at about 60 s) then the same job resumed; shows idempotent recovery | 0/0, 1, 1 | 0.15 | 1.00 | 1800 s | Phase 14 embedding proven (G15, V-H17). No poison message or dead-letter demo is possible without SQS (open item 2). |
| **Sum** | | | **5.39** | **15.50** (at most 25; headroom 9.50) | | |

D's levels stay at the spec's 1, 10, 50, 100; the budget allows them, so none was lowered. The $9.50 headroom is for the Phase 14 deploy, loading and idle runtime or EMR time outside these windows. Each ceiling covers only its own run window.
