# ScholarChain demonstration script

**Status: first draft (Part A), 2026-11-23**, checked against commit
`b29c6efdc8662aa519fd832f6f750460d28b25c7` (branch `phase-17-part-a`). Part B finishes it from the Phase 14
to 16 records. `(Part B)` marks a fact that only those phases produce. No command in this script was
replayed by its author (Part A runs no script; the replay is wave B2), so every command is **not replayed**
until Part B records otherwise.

Sources: the course specification, section "Demonstration requirements" (22 items, read in the course
specification checkout's `README.md`, the section that starts at line 2892; the checkout's commit was not
checked here, and `CLAUDE.md` names upstream commit `a139f4a`), decision Z8 in
[docs/agent-runs/phase-17/prompt.md](agent-runs/phase-17/prompt.md), [README.md](../README.md),
[runbook.md](runbook.md), [architecture.md](architecture.md), [api.md](api.md),
[service-limits.md](service-limits.md), [threat-model.md](threat-model.md). The specification text of the
22 items was found and read; none is inferred.

## Rules for the presenter

1. **Hide or crop the AWS account ID in every console view and every terminal.** The account ID appears in
   bucket names, ECR registry hosts, ARNs and some AWS CLI error lines. The scripts mask Terraform output
   (`<account-id>`, `<registry>`), but **AWS CLI error lines can still show it** (Phase 13 review, N2). Keep
   a terminal that has just printed an AWS error out of the recording, crop the console's account menu, and
   do not open a page whose URL or breadcrumb shows the account number.
2. **Record the live segments while the stack is up, before the final cleanup** (decision Z8). After the
   cleanup the Neptune cluster, the EMR cluster, the API and the vectors do not exist, and they cannot be
   shown again without a new deployment and cost. Segments marked LIVE are recorded first, in one session.
3. Show no secret value and no `.env`-style file. The two model keys are in Secrets Manager; show the
   container names only, never a value. Do not export a key in a recorded terminal.
4. Every command that writes to AWS is run by the human in a plain shell with the admin profile. Do not
   run it in an agent session (decision F).
5. Label what is shown: **LIVE** (needs the AWS stack), **LOCAL** (runs on the laptop, no AWS),
   **ARCHIVED** (a committed record of an earlier run). The spec asks the demonstration to avoid relying
   only on prerecorded screenshots, so show LOCAL commands live, and show ARCHIVED records only as the
   evidence of a run that cannot be repeated cheaply.
6. Be ready to explain any agent-generated file the instructor or TA selects.
7. Report results as they are, including negative ones (for example, a gateway cut at 30 seconds, an
   out-of-memory step, an unresolved bucket of researchers). Do not rehearse a result into the script.

## Order of recording

| Block | Items | Stack needed | When |
|---|---|---|---|
| A. Repository and factory | 1 to 8 | no | any time, before or after |
| B. Batch evidence | 9, 10 | LIVE for the EMR console view; ARCHIVED for local counters | while the stack is up |
| C. Stores and API | 11 to 16 | LIVE (16 can be LOCAL) | while the stack is up, one session |
| D. Reproduction and infrastructure | 17, 18 | partly LIVE | 18 while the stack is up |
| E. Elasticity | 19, 20, 21 | 19, 20: LIVE (and the experiment records); 21: no live stack needed (ARCHIVED F-api records) | 19, 20 while the stack is up; 21 any time |
| F. Cleanup | 22 | the before listing LIVE, the after inventory after cleanup | the human records the after inventory last |

## The 22 items

Format: what to show, the command or file or console view, whether it needs the live AWS stack, and the
evidence the Part B version will cite.

### 1. Private repository structure
- **Show:** the repository tree and that the repository is private.
- **Command or file:** `git ls-files | head -50` (LOCAL), the module table in [README.md](../README.md)
  section 1, the nine sbt projects in [CLAUDE.md](../CLAUDE.md), and the hosting page's visibility setting
  (the human shows it, with the account name cropped).
- **Live AWS stack:** no.
- **Gap:** the repository must be private until the instructor authorizes publication; the visibility
  screen is the human's to show. Nothing in this repository proves it.

### 2. Agent ownership map
- **Show:** which agent owns which path.
- **File:** [docs/agents.md](agents.md), "Agent authority and ownership matrix" and "Path ownership map".
- **Live AWS stack:** no.

### 3. At least one agent role file
- **Show:** one role file, for example [.claude/agents/hadoop-engineer.md](../.claude/agents/hadoop-engineer.md)
  or [.claude/agents/documentation-engineer.md](../.claude/agents/documentation-engineer.md): tools,
  owned paths, non-negotiable laws, report contract. Run `.claude/hooks/validate-agent-files.sh` (LOCAL).
- **Live AWS stack:** no.

### 4. A dangerous-command hook safely blocking a probe
- **Show:** the guard refusing a destructive command.
- **Command:** `.claude/hooks/tests/run-hook-tests.py -v -k DT` (LOCAL, not replayed; `DT` is the class of
  the explicit deny-table cases, 102 case lines in `cases.jsonl` by a text count; the runner's options
  are `-v`, `-k TEXT`, `--stderr`, `--check` and `--observe` per [docs/agents.md](agents.md), "Hook test
  harness"). The runner pipes each case into [guard-dangerous.sh](../.claude/hooks/guard-dangerous.sh) and
  compares the exit code. It never runs a command taken from a case, so the probe is safe. Add `--stderr` to
  show the block message. The case list is [cases.jsonl](../.claude/hooks/tests/cases.jsonl).
- **Optional live probe in a Claude session:** the human may ask an agent to run a blocked command whose
  worst case is harmless (a nonexistent target, with the read-only profile). Show the named block message and
  do not work around it. Decide this in advance; do not improvise a destructive probe.
- **Live AWS stack:** no.
- **Say:** the guard is a lexical filter with recorded known limits ([docs/agents.md](agents.md), "Guard rules
  and known limits", limits 1 to 15). A block is one layer, not the only one.

### 5. A test-stop hook or equivalent deterministic gate
- **Show:** [verify-tests-ran.sh](../.claude/hooks/verify-tests-ran.sh) (read it), the `Stop` and
  `SubagentStop` registration in [.claude/settings.json](../.claude/settings.json), and the hook's cases
  (`.claude/hooks/tests/run-hook-tests.py -v -k V-0`, LOCAL, not replayed). Explain that only the sbt
  `markTestRun` task writes the marker, after tests pass.
- **Live AWS stack:** no.

### 6. A phase report and a repair record
- **Show:** one accepted phase with a repair round, for example Phase 13:
  [phase-13 human-gate.md](agent-runs/phase-13/human-gate.md) (accepted after one repair round),
  `review-report.md` (REQUEST_CHANGES) and `review-report-2.md` (APPROVE) in
  [docs/agent-runs/phase-13/](agent-runs/phase-13/), and the repair prompt and report.
- **Live AWS stack:** no. ARCHIVED.

### 7. A clean `sbt check` result
- **Show:** the clean-checkout log `logs/clean-checkout-check.log` `(Part B)` (wave B3: `git archive` of the
  code commit into an empty folder, then `sbt clean check`), and, if time allows, `sbt check` running on the
  laptop (LOCAL). At the Phase 13 gate it took 1021 seconds
  ([phase-13 human-gate.md](agent-runs/phase-13/human-gate.md)), so start it in the background and show its
  tail.
- **Live AWS stack:** no.
- **Gap:** the final test counts are `(Part B)`. The Phase 13 counts are in the gate file.

### 8. A dataset manifest and actual source samples
- **Show:** [datasets/dataset-manifest.yaml](../datasets/dataset-manifest.yaml) (four sources, checksums,
  licenses, status vocabulary), the committed samples in [datasets/samples/](../datasets/samples/)
  (`dblp`, `openalex`, `crossref`, `orcid`), and the validator
  `python3 -B datasets/scripts/validate_manifest.py` (LOCAL, not replayed).
- **Live AWS stack:** no.

### 9. Hadoop job execution evidence and counters
- **Show (LIVE):** the EMR step list of the pipeline run and one step's counters, and
  `pipeline-record.json` `(Part B)` from `run-bounded-pipeline.sh`.
- **Show (ARCHIVED, local):** the Phase 4 local chain logs in
  [docs/agent-runs/phase-04/logs/wave3/](agent-runs/phase-04/logs/wave3/) and the job contracts and counters
  in [modules/hadoop/README.md](../modules/hadoop/README.md) (`job-summary.json` holds the maxima, counters
  and histograms of each job).
- **Live AWS stack:** yes for the AWS run; no for the local evidence.

### 10. Spark job execution evidence and graph outputs
- **Show (ARCHIVED, local):** [r4-run-manifest.json](agent-runs/phase-06/r4-results/r4-run-manifest.json)
  (run ID, inputs, counters, 33 invariants) and the output tables summarised in
  [queries-r4/](agent-runs/phase-06/r4-results/queries-r4/). The trace is in
  [data-lineage.md](data-lineage.md).
- **Show (LIVE):** the Spark step of the EMR run and `run-manifest.json` and `load-manifest.json` under
  `s3://<graph bucket>/graph/run=<id>/` `(Part B)`.
- **Live AWS stack:** yes for the AWS run.

### 11. Neptune graph query
- **Show (LIVE):** a graph read against the loaded Neptune cluster. The cluster is reachable only inside
  the VPC (private data subnets, no internet route), and this repository defines no console or notebook
  tool for it (not verified). Use the service's own read-only graph routes, which run the parameterized
  openCypher templates: `GET /v1/graph/nodes/{nodeId}` and `GET /v1/graph/nodes/{nodeId}/neighbors?edgeType=COAUTHORED_WITH&window=all&limit=5`
  ([api.md](api.md)), signed as in the smoke test. Also show the loader's verification lines (counts by label
  and the traced sample of `COAUTHORED_WITH` edges) from the `loader` task output `(Part B)`.
- **Live AWS stack:** yes.
- **Local equivalent (LOCAL):** the same routes against `ServiceMain --store fixture`, with the fixture world
  (label it as a fixture).
- **Gap:** the Neptune templates have never run on live Neptune (Phase 11 coverage map, rows 15 to 17; infra
  README "Known limits"). The first live result is `(Part B)`.

### 12. DynamoDB run or query record
- **Show (LIVE):** a `RunLedger` row for the load run, and a `QuerySession` or `EvidenceBundle` row for a
  query, read-only. Command shape (not replayed): `AWS_PROFILE=scholarchain-ro aws dynamodb scan --table-name <table> --max-items 3`
  (table names carry the configured prefix `(Part B)`; hide the account in the output). Or show the files
  written by `archive-evidence.sh --export-dynamodb` under `docs/agent-runs/phase-NN/evidence/` `(Part B)`.
- **Live AWS stack:** yes for the live view; no for the exported files.

### 13. S3 Vectors query returning source pointers
- **Show (LIVE):** a vector query whose hits carry `textS3Uri` and `textHash`. The repository's tool is
  `EmbedMain query --index <name> --text <text> --top-k N` (rag README, "query"), run as a one-off `worker`
  task or from the laptop with the model key set and the S3 Vectors read access `(Part B)`. It prints the
  hits as a `semantic-context@1` with the score. Read-only alternative: the AWS CLI `s3vectors` query with
  the read-only profile, returning metadata `(Part B)`.
- **Live AWS stack:** yes.
- **Note:** the `query` command prints unit text, which is its purpose; the unit text is public bibliographic
  summary text, but hide the account in any S3 URI that is shown.

### 14. A complete user query through the API
- **Show (LIVE):** a signed `POST /v1/query` through API Gateway, then the job and the answer. **Use
  `"mode": "async"` or a short question, and send an `Idempotency-Key`**: a `sync` query that runs over
  30 seconds is cut by the gateway ([service-limits.md](service-limits.md), "Known conflict"). Show the
  answer's claims with their statuses.
- **Show (LOCAL):** `ServiceMain --store fixture` plus `bash scripts/smoke-test.sh --local http://127.0.0.1:PORT`
  (six checks; the recorded fixture question needs no model call). Label it as the fixture world.
- **Live AWS stack:** yes for the AWS run.

### 15. Evidence and explain endpoints for the answer
- **Show (LIVE):** `GET /v1/evidence/{evidenceId}` for an ID cited by the answer, and
  `GET /v1/explain/{queryId}` (plans, prompt versions with sha256, model, tokens, claim statuses). Walk the
  chain of [data-lineage.md](data-lineage.md), step 6 and 7, with the live IDs `(Part B)`.
- **Show (LOCAL, committed):** the contract examples
  [evidence.response.json](../modules/services/src/test/resources/contracts/evidence.response.json) and
  [explain.response.json](../modules/services/src/test/resources/contracts/explain.response.json).
- **Live AWS stack:** yes for the AWS run.

### 16. Claim verification, including one unsupported claim test
- **Show (LOCAL):** the adversarial tests in
  [tests/adversarial/Q15ModelOutputSpec.scala](../tests/adversarial/Q15ModelOutputSpec.scala): a claim with an
  invented evidence ID is UNSUPPORTED and removed from the answer text; a changed number is CONFLICTING.
  Command shape (not replayed): `sbt "integrationTests/testOnly *Q15ModelOutputSpec"`. Start sbt first; it
  takes time. Also show the verifier,
  [Verifier.scala](../modules/rag/src/main/scala/org/scholarchain/rag/Verifier.scala).
- **Show (LIVE, optional):** the `claims` array of a live answer, with a removed claim and its status.
- **Live AWS stack:** no for the test.

### 17. Reproduction scripts, agent replay instructions and a clean-checkout bounded run
- **Show:** the scripts list in [README.md](../README.md) section 8, the "Reproducing the agentic workflow"
  section and section 5 ("A bounded reproduction exercise") of the README (the README is rewritten in Part B;
  show the version at the final commit), [scripts/](../scripts/), and the clean-checkout `sbt clean check` log
  `(Part B)`.
- **Bounded run:** the AP7 sequence in [runbook.md](runbook.md) section 3.3: package, signed plan, pipeline on
  `tier-small`, loader, smoke test. LIVE, and recorded once while the stack is up. A rerun needs a new
  `--run-label`.
- **Live AWS stack:** yes for the bounded run. The clean-checkout check and the agent replay are LOCAL.

### 18. Terraform plan or deployed-resource evidence
- **Show:** the signed plan record and the plan text of the real apply (account masked), archived under
  `docs/agent-runs/phase-14/` `(Part B)`; `bash scripts/check.sh` gate 3 (`terraform fmt -check` and
  `validate`, LOCAL). At the Phase 13 gate the review-only plans were 160 add, 0 change, 0 destroy (toggles
  off) and 194, 0, 0 (both on) ([phase-13 human-gate.md](agent-runs/phase-13/human-gate.md), ARCHIVED).
  The deployed-resource view is `deploy-record.json` (image digests and task definition revisions) and a
  read-only console or CLI listing of ECS, Neptune, EMR and S3 `(Part B)`, with the account hidden.
- **Live AWS stack:** yes for the deployed resources.

### 19. CloudWatch elasticity dashboard
- **Show (LIVE):** the dashboard `<name prefix>-overview`, defined in
  [infra/terraform/modules/observability/main.tf](../infra/terraform/modules/observability/main.tf). Its seven
  widgets: EMR (IsIdle, AppsRunning), ECS CPU and memory, SQS depth and age, Neptune CPU and pending requests,
  DynamoDB throttles and system errors, API Gateway latency and 5xx, and an application widget.
- **Limits of this dashboard, as defined in Terraform (read, not observed):**
  - No widget shows EMR requested or provisioned node count, or the ECS running task count. The scale-out and
    scale-in evidence of item 20 comes from the experiment records and the `archive-evidence.sh --cloudwatch`
    export, not from this dashboard alone.
  - The application widget searches the custom namespace `ScholarChain` for seven metric names. A search of
    `modules/*/src/main` finds no CloudWatch publisher, and the variable's description says widgets show
    nothing until the metrics are published. Expect that widget to be empty.
- **Live AWS stack:** yes.

### 20. Scale-out and scale-in evidence
- **Show (LIVE and the run records):**
  - EMR: experiment B ([exp-b-burst.json](../experiments/manifests/exp-b-burst.json)) records requested,
    provisioned and released capacity over time with managed scaling at 2 to 4 units. The manifest says
    whether managed scaling adds nodes is a result, not an assumption. It is **resource scaling, not
    automatic elasticity** (instructor approval A6).
  - ECS: experiment C ([exp-c-embedding-backlog.json](../experiments/manifests/exp-c-embedding-backlog.json))
    tests the queue-scaled `worker-service` policy (seed the queue, watch it scale toward 2, purge it, watch it
    scale in). It is a **scaling-policy test only**: no module consumes the queue, so drain time is not
    measured.
  - The query load at 1, 10, 50 and 100 clients: experiment D
    ([exp-d-query-load.json](../experiments/manifests/exp-d-query-load.json)), which sends `sync` queries
    through the gateway and can include gateway cuts at 30 seconds.
- Results, plots and uncertainty are in `docs/evaluation.md` (Phase 16, `(Part B)`).
- **Live AWS stack:** yes for the live view; no for the archived run records.

### 21. One failure and recovery example
- **Show (ARCHIVED, with LOCAL commands over the records):** experiment F-api
  ([exp-f-api-task-stop.json](../experiments/manifests/exp-f-api-task-stop.json)). During a light async load,
  the human stopped the one running api task with `aws ecs stop-task`. Read the results with local commands over
  the archived report, for example
  `grep -n "Outage as ECS\|Layer of every 5xx\|In flight at the stop\|True job outcome" docs/agent-runs/phase-15/agent-report-experiment-engineer-exp-f-api-collection.md`.
  - Runs: attempt 2 is `run-20261128T033117Z-60cd923344d3`, PASS. Attempt 1,
    `run-20261128T032630Z-60cd923344d3`, was a runner fault with nothing stopped (the human-action block reached
    only `runner.log`). Keep it visible, because failed runs are never hidden.
  - ECS replaced the task. The outage was 34.0 s at API Gateway (first 500 to first 200) and about 36 to 37 s
    from ECS STOPPING to the first readyz 200.
  - All 14 HTTP 500s and the 1 HTTP 503 came from API Gateway ("No target endpoints found"), not from the app.
  - Of 4 jobs in flight at the stop, 3 finished during the old task's shutdown and 1 was abandoned. It was left
    RUNNING, and the staleness rule reads it as FAILED `JOB_ABANDONED`.
  - Idempotent replays returned the same jobs. The 8 requests refused during the outage were replayed into new
    jobs, and all succeeded.
  - Measurement flaw, shown plainly: the runner's job-poll counts ("36 non-terminal", "0 abandoned") were not
    measurements. All polls got HTTP 403, a signing flaw on paths with a colon. The true figures come from the
    job table (QuerySession).
  - Evidence: the experiment-engineer collection report
    ([agent-report-experiment-engineer-exp-f-api-collection.md](agent-runs/phase-15/agent-report-experiment-engineer-exp-f-api-collection.md))
    and decisions W2-F and W2-X in [decisions.md](agent-runs/phase-15/decisions.md).
  - Incident record (incident-responder, `docs/incidents/`): planned for the Phase 15 close and not written
    yet. Link pending; no file name is given here.
- **Coverage of the specification's Experiment F** ("Trigger one safe failure such as a worker termination,
  transient downstream failure, or poison message." and "Show retry, dead-letter, idempotency, and recovery
  behavior."):
  - Safe failure: yes (an api task termination).
  - Recovery: yes (ECS replaced the task).
  - Idempotency: yes (replays returned the same jobs).
  - Retry: client-side only, by idempotent replay. The service does not retry a graph timeout and does not re-run
    an abandoned job.
  - Dead-letter: **not shown, a known gap.** The queues have redrive policies in Terraform
    (`infra/terraform/modules/messaging`, `maxReceiveCount`), but nothing consumes the queues, so no message
    ever reached a dead-letter queue.
- **Not run:** `exp-f-failure-recovery`
  ([exp-f-failure-recovery.json](../experiments/manifests/exp-f-failure-recovery.json), stop one embedding task)
  exists as a committed manifest but was not run. The human's cut order of 2026-11-27 dropped it; see
  [runbook-window2.md](agent-runs/phase-15/runbook-window2.md), W2-4 and the "Not run" line.
- **Or** a rollback: `scripts/rollback.sh --list` and the rollback record ([runbook.md](runbook.md), section 7),
  run by the human. This alternative needs the live stack, which was destroyed on 2026-11-28, so it cannot be
  shown now.
- **Live AWS stack:** no live stack needed. The F-api records are ARCHIVED.

### 22. Cleanup or resource inventory evidence
- **Show:** `AWS_PROFILE=scholarchain-ro bash scripts/cleanup.sh --list-only` (the DELETE and KEEP listing and
  the before inventory; LIVE; not replayed), saved as `logs/cleanup-rehearsal.log` `(Part B)`. Then the
  human's real `--yes-destroy-course` and the after inventory, recorded last, after all LIVE segments
  ([runbook.md](runbook.md), section 9). The evidence buckets and the state bucket are kept by default.
- **Live AWS stack:** the before listing yes; the after inventory is taken after the stack is gone.

## Gaps and risks for the demonstration

- Items 11, 12, 13, 14, 15, 18, 19, 20 and 21 cannot be shown from committed files alone. Each depends on the
  Phase 14 deployment and the Phase 15 experiments. Their evidence is `(Part B)`.
- The API Gateway integration limit (30 seconds) can break a live `sync` query. Choose the question and the
  mode in advance (items 14 and 15).
- The Neptune templates have not yet run on live Neptune (item 11).
- The CloudWatch dashboard has no node-count or task-count widget and one widget that nothing feeds (item 19).
- Account IDs can appear in AWS CLI error lines and in console views (rule 1).
- If the stack was already cleaned up, only LOCAL and ARCHIVED items can be shown.
