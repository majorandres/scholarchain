# ScholarChain demonstration script

**Status: Part B, 2026-11-29**, checked against code commit `7fb89aa` (no code change in Phase 17; Part A
draft `b29c6ef`). Finished from the Phase 14 to 16 records.

**Recording status (the human's statement, P17-H8).** All 22 items were recorded, on two dates. Source: the
human's statement in [orchestrator-notes.md](agent-runs/phase-17/orchestrator-notes.md), section "P17-H8"; no
recording is in the repository, so this is the only record.
- **2026-11-28, on the full stack:** items 11, 14, 15, 18 and the before-listing of item 22.
- **2026-11-29, before the final cleanup:** items 9, 10, 12, 13, 19, 20 and 21. **Corrected by P17-H10**
  ([orchestrator-notes.md](agent-runs/phase-17/orchestrator-notes.md), section "P17-H10"): the P17-H8 statement that
  items 12, 13 and 19 were recorded live against the base stack was wrong. Items 9, 12, 13 and 19 were recorded
  on 2026-11-29, 03:53 to 04:05 UTC, before the final cleanup, and none is a live AWS read. Each runs `jq`, `column`
  or `grep` on archived local files, and the video labels them ARCHIVED: item 9 an archived `emr-steps.csv` and the
  Hadoop README job graph ([modules/hadoop/README.md](../modules/hadoop/README.md)); item 12
  [RunLedger.json](agent-runs/phase-15/evidence/p15-w2/dynamodb/RunLedger.json) and
  [EvidenceBundle.json](agent-runs/phase-15/evidence/p15-w2/dynamodb/EvidenceBundle.json); item 13 the saved
  smoke-run bundle `bundle-parsed-8.json` in the human's `smoke-after-start-extra/` folder (the human's file, not in
  the repository; the repository folder
  [smoke-after-start-extra/](agent-runs/phase-15/evidence/p15-w2/experiments/smoke-after-start-extra/) holds
  `bundle-parsed-A.json` and `bundle-parsed-B.json` instead); item 19 the dashboard definition in
  [infra/terraform/modules/observability/main.tf](../infra/terraform/modules/observability/main.tf) and
  [metrics.json](agent-runs/phase-15/evidence/p15-w2/cloudwatch/metrics.json). Items 10 and 20 were recorded on the
  same date before the final cleanup, but are not live recordings either (P17-H10). The human did not state what
  the video shows for items 10, 20 and 21 beyond that.
- **The live recordings are only** items 11, 14, 15, 18 and the before-listing of item 22 (2026-11-28, full stack),
  plus segment 22b (below, 2026-11-29 at 20:03 UTC, after the cleanup) (P17-H10).
- **Item 22b, 2026-11-29 at 20:03 UTC, after the cleanup:** the cleanup `RESULT: PASS` line, the inventory line
  counts (189 before, 39 after), and a live read-only post-cleanup check (all counts 0 except the 3 kept buckets).
- The other items (1 to 8, 16 and 17) are LOCAL or ARCHIVED and were recorded without the stack; their status is as
  stated in each item below.

The clips are the human's own files, held outside the repository, and are not listed here.
https://youtu.be/dPB_P2FyKtU
What the repository itself records of the live recording: block C (the first live Neptune graph read, an async
query with 8 of 8 claims VERIFIED, the evidence and explain endpoints, deployed resources, the state inventory)
in [phase-15 decisions.md](agent-runs/phase-15/decisions.md), "Block C recorded", and
[phase-15 human-gate.md](agent-runs/phase-15/human-gate.md); block A (`sbt check` and `Q15ModelOutputSpec`) was
recorded locally on 2026-11-28 (below). **The stack no longer exists**, so no LIVE segment can be repeated; the
instructions below say what each segment showed and how to show the archived evidence instead.

**Replay status.** No command in this script was replayed by its author when it wrote the text. The local
commands were replayed in wave B2 (2026-11-29, code commit `7fb89aa`, label: local), with logs under
[agent-runs/phase-17/logs/replay/](agent-runs/phase-17/logs/replay/). The local smoke test passed 6 of 6 against the
fixture service started as a host process from the packaged jar with placeholder settings and `--root`
([24-smoke-local.log](agent-runs/phase-17/logs/replay/24-smoke-local.log)); `bash scripts/check.sh` printed
`RESULT: PASS every gate passed` ([25-check.log](agent-runs/phase-17/logs/replay/25-check.log)); the hook tests
printed `TOTAL 675  PASS 672  FAIL 0  OPEN 3  STALE 0` ([13-hook-tests.log](agent-runs/phase-17/logs/replay/13-hook-tests.log)).
The hook-test filters used in items 4 and 5 (`-v -k DT`, `-v -k V-0`) were not run with those filters (only
`-k G-015 --stderr -v` was, `L10-g015.log`); the full run contains the `DT` class (102 cases, 99 pass, 3 open), so those lines stay "not replayed". AWS commands are documented from the human's runs and are **not replayed**.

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
2. **Record the live segments while the stack is up, before the final cleanup** (decision Z8; the live ones were recorded on
   2026-11-28 (full stack) and, for segment 22b, 2026-11-29 (after the cleanup); the 2026-11-29 recordings made before
   the final cleanup were not live (P17-H10); see the recording status above. This rule is kept for a repetition). After the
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
7. Report results as they are, including negative ones (for example, an out-of-memory step, the
   admission limit's 429 answers under load, an unresolved bucket of researchers; no gateway cut at 30 seconds
   occurred, [service-limits.md](service-limits.md#api-gateway-30-second-integration-timeout-verdict)). Do not rehearse a result into the script.

## Order of recording

| Block | Items | Stack needed | When |
|---|---|---|---|
| A. Repository and factory | 1 to 8 | no | any time, before or after |
| B. Batch evidence | 9, 10 | LIVE for the EMR console view; ARCHIVED for local counters (the plan; the recording of 9 was ARCHIVED and the recording of 10 was not live, P17-H10) | while the stack is up |
| C. Stores and API | 11 to 16 | LIVE (16 can be LOCAL) (the plan; the recordings of 12 and 13 were ARCHIVED, P17-H10) | while the stack is up, one session |
| D. Reproduction and infrastructure | 17, 18 | partly LIVE | 18 while the stack is up |
| E. Elasticity | 19, 20, 21 | 19, 20: LIVE (and the experiment records); 21: no live stack needed (ARCHIVED F-api records) (the plan; the recording of 19 was ARCHIVED and the recording of 20 was not live, P17-H10) | 19, 20 while the stack is up; 21 any time |
| F. Cleanup | 22 | the before listing LIVE, the after inventory after cleanup | the human records the after inventory last |

## The 22 items at a glance

All recorded (the human's statement, P17-H8: dates in the recording status above); video link https://youtu.be/dPB_P2FyKtU. Specification text:
"Demonstration requirements", course specification checkout `README.md`, line 2892 onward.

| # | Item | Type | Recorded |
|---|---|---|---|
| 1 | Private repository structure | LOCAL, plus the hosting page | yes |
| 2 | Agent ownership map | file | yes |
| 3 | An agent role file | file, LOCAL command | yes |
| 4 | Dangerous-command hook blocking a probe | LOCAL | yes |
| 5 | Test-stop hook | file, LOCAL | yes |
| 6 | Phase report and repair record | ARCHIVED | yes |
| 7 | Clean `sbt check` | LOCAL | yes (block A, 2026-11-28; clean-checkout log in Part B) |
| 8 | Dataset manifest and samples | file, LOCAL | yes |
| 9 | Hadoop evidence and counters | ARCHIVED (as recorded; planned LIVE and ARCHIVED) | yes (2026-11-29, before the final cleanup, from archived files: an archived `emr-steps.csv` and the Hadoop README job graph; P17-H10) |
| 10 | Spark evidence and graph outputs | LIVE and ARCHIVED (the plan) | yes (2026-11-29, before the final cleanup; not a live recording, P17-H10) |
| 11 | Neptune graph query | LIVE | yes (2026-11-28, full stack) |
| 12 | DynamoDB record | ARCHIVED (as recorded; planned LIVE, or archived export) | yes (2026-11-29, before the final cleanup, from archived `RunLedger.json` and `EvidenceBundle.json`; not a live AWS read; P17-H10) |
| 13 | S3 Vectors query with source pointers | ARCHIVED (as recorded; planned LIVE) | yes (2026-11-29, before the final cleanup, from the human's saved smoke-run bundle `bundle-parsed-8.json`, which is not in the repository; not a live AWS read; P17-H10) |
| 14 | A complete user query through the API | LIVE (LOCAL fixture alternative) | yes (2026-11-28, full stack) |
| 15 | Evidence and explain endpoints | LIVE | yes (2026-11-28, full stack) |
| 16 | Claim verification, an unsupported claim | LOCAL test | yes (`Q15ModelOutputSpec` 16 of 16, 2026-11-28) |
| 17 | Reproduction scripts, replay, clean-checkout run | LOCAL, ARCHIVED | yes |
| 18 | Terraform plan or deployed-resource evidence | LIVE and ARCHIVED | yes (2026-11-28, full stack) |
| 19 | CloudWatch dashboard | ARCHIVED (as recorded; planned LIVE) | yes (2026-11-29, before the final cleanup, from the dashboard definition in `infra/terraform/modules/observability/main.tf` and archived `metrics.json`; not a live AWS read; P17-H10) |
| 20 | Scale-out and scale-in evidence | LIVE and ARCHIVED (the plan) | yes (2026-11-29, before the final cleanup; not a live recording, P17-H10) |
| 21 | One failure and recovery example | ARCHIVED (F-api) | yes (2026-11-29, before the final cleanup) |
| 22 | Cleanup or resource inventory | LIVE listing, then after cleanup | before-listing: yes (2026-11-28, full stack); segment 22b: yes (2026-11-29, 20:03 UTC, after the cleanup: the `RESULT: PASS` line, the inventory line counts 189 and 39, and a live read-only post-cleanup check, all counts 0 except the 3 kept buckets; the human's statement, P17-H8). The final cleanup ran on 2026-11-29: [before](agent-runs/phase-17/logs/cleanup/inventory-before.txt) (189 entries) and [after](agent-runs/phase-17/logs/cleanup/inventory-after.txt) (39 entries) inventories, [post-cleanup check](agent-runs/phase-17/logs/cleanup/post-cleanup-check.log) |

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
- **Show:** the clean-checkout log
  [clean-checkout-check.log](agent-runs/phase-17/logs/clean-checkout-check.log) (wave B3: `git archive` of the
  code commit into an empty folder, then `sbt clean check`; result: exit 0, 2,775 tests, 0 failed, 0 errors, 8 skipped, 1 ignored, wall time 19:12:34Z to 19:54:18Z on 2026-11-29, about 42 min; the log's last line, `Total time: 1156 s`, is only the final `markTestRun` pass; label: local),
  and `sbt check` running on the laptop (LOCAL). Recorded: block A, 2026-11-28, `sbt check` passed with 534,
  201 and 375 tests, 0 failed, in 18 min 43 s ([phase-15 human-gate.md](agent-runs/phase-15/human-gate.md),
  "The live demonstration"; the log is
  [07-sbt-check.log](agent-runs/phase-15/evidence/p15-demo/experiments/block-a/07-sbt-check.log)). At the
  Phase 13 gate it took 1021 seconds ([phase-13 human-gate.md](agent-runs/phase-13/human-gate.md)), so start it
  in the background and show its tail.
- **Live AWS stack:** no. **Recorded: yes (LOCAL).**
- **Gap:** the three counts are from the Phase 15 block-A recording; the final counts at `7fb89aa` come from the
  clean-checkout log above. The Phase 13 counts are in the gate file.

### 8. A dataset manifest and actual source samples
- **Show:** [datasets/dataset-manifest.yaml](../datasets/dataset-manifest.yaml) (four sources, checksums,
  licenses, status vocabulary), the committed samples in [datasets/samples/](../datasets/samples/)
  (`dblp`, `openalex`, `crossref`, `orcid`), and the validator
  `python3 -B datasets/scripts/validate_manifest.py` (LOCAL; replayed in B2: exit 0, `OK: manifest valid.
  datasets=4 samples=5 shared_dois=5 shared_orcids=6`, [15-validate-manifest.log](agent-runs/phase-17/logs/replay/15-validate-manifest.log)).
- **Live AWS stack:** no.

### 9. Hadoop job execution evidence and counters
- **Recorded (P17-H10):** on 2026-11-29 before the final cleanup, from archived local files, not a live AWS read:
  an archived `emr-steps.csv` and the Hadoop README job graph ([modules/hadoop/README.md](../modules/hadoop/README.md)).
- **Show (LIVE as a plan, and the archived records now):** the EMR step list of the
  pipeline run and one step's counters, and the archived
  [pipeline-record.json](agent-runs/phase-14/evidence/phase-14-close/records/pipeline-record.json) of Phase 14
  run 8 (SUCCEEDED in 39 m 21 s; label `aws`). The Phase 15 EMR steps with their seconds are in
  [emr-steps.csv](../experiments/results/phase-15/derived/emr-steps.csv). Hadoop counters were not collected
  for the Phase 15 AWS runs ([summary](../experiments/results/phase-15/summary.md), section 3).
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
- **Show (LIVE as a plan; the 2026-11-29 recording was not live, P17-H10):** the Spark step of the EMR run and `run-manifest.json` and `load-manifest.json`
  under `s3://<graph bucket>/graph/run=<id>/` (hide the account in the bucket name). Archived facts of the AWS
  run (label `aws`): 1043 export files and 23 export invariants that hold
  ([Phase 14 final report](agent-runs/phase-14/final-report.md), section 2).
- **Live AWS stack:** yes for the AWS run. **Recorded: yes**, on 2026-11-29 before the final cleanup; not a live
  recording (P17-H10).

### 11. Neptune graph query
- **Show (LIVE):** a graph read against the loaded Neptune cluster. The cluster is reachable only inside
  the VPC (private data subnets, no internet route), and this repository defines no console or notebook
  tool for it (not verified). Use the service's own read-only graph routes, which run the parameterized
  openCypher templates: `GET /v1/graph/nodes/{nodeId}` and `GET /v1/graph/nodes/{nodeId}/neighbors?edgeType=COAUTHORED_WITH&window=all&limit=5`
  ([api.md](api.md)), signed as in the smoke test. Also show the loader's verification lines (counts by label
  and the traced sample of `COAUTHORED_WITH` edges) from the `loader` task output (verification 12 of 12 counts
  equal, 200 of 200 sampled edges; label `aws`).
- **jq note (Phase 15 carry, done here):** if you filter the node response with `jq`, `label` is a jq keyword,
  so write `{id, "label": .label, ...}` or `.label` by path, not the bare `{id, label}` that fails to parse
  ([phase-15 decisions.md](agent-runs/phase-15/decisions.md), "Block C recorded", follow-ups).
- **Live AWS stack:** yes. **Recorded: yes**, on 2026-11-28 on the full stack (P17-H8): the first live Neptune graph read, node
  and neighbors both HTTP 200 (Radu Timofte, 50 publications, 472 coauthors, coreness 47; one neighbor an
  unresolved mention, which is the uncertainty-preserving entity resolution showing in the graph)
  ([phase-15 decisions.md](agent-runs/phase-15/decisions.md), "Block C recorded").
- **Local equivalent (LOCAL):** the same routes against the fixture service (start it as in the item 14 bullet
  below, with its settings and `--root`), with the fixture world (label it as a fixture).
- **Gap (closed):** the Part A draft said the Neptune templates had never run on live Neptune. They have: the
  loaded graph answered the live reads above. Only the graph read routes were shown, not every template.

### 12. DynamoDB run or query record
- **Show (LIVE):** a `RunLedger` row for the load run, and a `QuerySession` or `EvidenceBundle` row for a
  query, read-only. Command shape (not replayed): `AWS_PROFILE=scholarchain-ro aws dynamodb scan --table-name <table> --max-items 3`
  (table names carry the configured name prefix, `<name prefix>-RunLedger` and so on; hide the account in
  the output). Archived files, no stack needed: [RunLedger.json](agent-runs/phase-14/evidence/phase-14-close/dynamodb/RunLedger.json)
  and [EvidenceBundle.json](agent-runs/phase-14/evidence/phase-14-close/dynamodb/EvidenceBundle.json), written
  by `archive-evidence.sh --export-dynamodb` at the Phase 14 close (label `aws`).
- **Live AWS stack:** yes for the live view; no for the exported files. **Recorded: yes**, on 2026-11-29 before the final cleanup, from
  archived files, not a live AWS read (P17-H10): [RunLedger.json](agent-runs/phase-15/evidence/p15-w2/dynamodb/RunLedger.json)
  and [EvidenceBundle.json](agent-runs/phase-15/evidence/p15-w2/dynamodb/EvidenceBundle.json).

### 13. S3 Vectors query returning source pointers
- **Show (LIVE):** a vector query whose hits carry `textS3Uri` and `textHash`. The repository's tool is
  `EmbedMain query --index <name> --text <text> --top-k N` (rag README, "query"), run as a one-off `worker`
  task or from the laptop with the model key set and the S3 Vectors read access. It prints the
  hits as a `semantic-context@1` with the score. Read-only alternative: the AWS CLI `s3vectors` calls with
  the read-only profile, returning metadata (Phase 15 used `list-vectors` with `--max-items` and
  `--page-size`, never `--max-results`; [phase-15 orchestrator-notes.md](agent-runs/phase-15/orchestrator-notes.md)).
  Vector counts at the end of Phase 15: 9,500 `voyage-4-lite` vectors (label `aws`;
  [Phase 15 final report](agent-runs/phase-15/final-report.md), section 5, A5).
- **Live AWS stack:** yes (the vector store is kept by the toggles-off; the final cleanup deletes it).
  **Recorded: yes**, on 2026-11-29 before the final cleanup, from the saved smoke-run bundle
  `bundle-parsed-8.json` in the human's `smoke-after-start-extra/` folder, not a live AWS read (P17-H10). That file
  is the human's and is not in the repository (the repository folder holds `bundle-parsed-A.json` and
  `bundle-parsed-B.json`). The exact commands used in the recording are in the human's recording, not in the
  repository.
- **Note:** the `query` command prints unit text, which is its purpose; the unit text is public bibliographic
  summary text, but hide the account in any S3 URI that is shown.

### 14. A complete user query through the API
- **Show (LIVE):** a signed `POST /v1/query` through API Gateway, then the job and the answer. **Use
  `"mode": "async"` or a short question, and send an `Idempotency-Key`**. The deployed `sync` wait was 25 s
  (K6), so a slow query came back as `202` with a job reference, not a gateway cut
  ([service-limits.md](service-limits.md), "API Gateway 30-second integration timeout: verdict"). Show the
  answer's claims with their statuses. Recorded (label `aws`): an async `POST /v1/query` answered in about 25 s,
  VERIFIED, 8 of 8 claims VERIFIED; the Phase 14 smoke query returned `answerStatus=VERIFIED`
  ([smoke-record.json](agent-runs/phase-14/evidence/phase-14-close/records/smoke-record.json)). Three demo
  smoke records (`demo-p15-w2-1` to `-3`) gave 2 VERIFIED and 1 PARTIALLY_SUPPORTED
  ([phase-15 final report](agent-runs/phase-15/final-report.md), section 1).
- **Show (LOCAL):** the fixture service plus `bash scripts/smoke-test.sh --local http://127.0.0.1:PORT` (six checks;
  the recorded fixture question needs no model call). Label it as the fixture world. Start the service as the
  replayed form: export the `SCHOLARCHAIN_SERVICES_AUTH_MODE=local`, `SCHOLARCHAIN_SERVICES_HTTP_BIND_ADDRESS=127.0.0.1`
  and `SCHOLARCHAIN_SERVICES_HTTP_PORT` settings plus the other required settings (names in
  [runbook.md](runbook.md) section 2, placeholder values, never a real value or secret), then
  `java -jar app.jar --store fixture --root "$PWD"` with the jar of the packaged image. The shorter
  `sbt ... ServiceMain --store fixture` form of `modules/services/README.md` hides about 15 required settings behind
  `...` and was not replayed as written ([README.md](../README.md) section 9). Replayed in B2: 6 of 6 PASS. Do not
  demonstrate this in a container on Docker Desktop for WSL: it cannot serve the host's `127.0.0.1` (failed in B2).
- **Live AWS stack:** yes for the AWS run.

### 15. Evidence and explain endpoints for the answer
- **Show (LIVE):** `GET /v1/evidence/{evidenceId}` for an ID cited by the answer, and
  `GET /v1/explain/{queryId}` (plans, prompt versions with sha256, model, tokens, claim statuses). Walk the
  chain of [data-lineage.md](data-lineage.md), step 6 and 7. Recorded live (label `aws`): evidence 200, explain
  200 (`claude-haiku-5-5`, 17.5k tokens in and 3.2k out, both prompts with their sha256, stage latencies;
  [phase-15 decisions.md](agent-runs/phase-15/decisions.md), "Block C recorded"). The live IDs are on the
  recording only, not archived as files.
- **Show (LOCAL, committed):** the contract examples
  [evidence.response.json](../modules/services/src/test/resources/contracts/evidence.response.json) and
  [explain.response.json](../modules/services/src/test/resources/contracts/explain.response.json).
- **Live AWS stack:** yes for the AWS run.

### 16. Claim verification, including one unsupported claim test
- **Show (LOCAL):** the adversarial tests in
  [tests/adversarial/Q15ModelOutputSpec.scala](../tests/adversarial/Q15ModelOutputSpec.scala): a claim with an
  invented evidence ID is UNSUPPORTED and removed from the answer text; a changed number is CONFLICTING.
  Command shape (not replayed as a separate command): `sbt "integrationTests/testOnly *Q15ModelOutputSpec"`.
  Start sbt first; it takes time. The spec ran inside the B2 `check.sh` run (16 tests, 0 failed, in both test
  blocks; [25-check.log](agent-runs/phase-17/logs/replay/25-check.log)). Also show the verifier,
  [Verifier.scala](../modules/rag/src/main/scala/org/scholarchain/rag/Verifier.scala).
- **Show (LIVE, optional):** the `claims` array of a live answer, with a removed claim and its status.
- **Live AWS stack:** no for the test.

### 17. Reproduction scripts, agent replay instructions and a clean-checkout bounded run
- **Show:** the scripts list and the "Reproducing the agentic workflow" section of the final
  [README.md](../README.md) (rewritten in Part B; show the version at the final commit), [scripts/](../scripts/),
  and the clean-checkout `sbt clean check` log
  [clean-checkout-check.log](agent-runs/phase-17/logs/clean-checkout-check.log)
  (observed 2026-11-29 on `7fb89aa`: exit 0, `[success] Total time: 1156 s (0:19:16.0)`, 2,775 tests, 0 failed, 8 skipped, 1 ignored; label: local).
- **Bounded run:** the AP7 sequence in [runbook.md](runbook.md) section 3.3: package, signed plan, pipeline on
  `tier-small`, loader, smoke test. LIVE, and recorded once while the stack is up. A rerun needs a new
  `--run-label`. The bounded run itself was done in Phase 14 (run 8, `tier-small`, 39 m 21 s) and shown
  from its records ([runbook.md](runbook.md), section 3.3); it was not repeated for the recording.
- **Live AWS stack:** yes for the bounded run. The clean-checkout check and the agent replay are LOCAL.

### 18. Terraform plan or deployed-resource evidence
- **Show:** the signed plan records and plan texts of the real applies (account masked), archived under
  [evidence/phase-14-close/plans/](agent-runs/phase-14/evidence/phase-14-close/plans/) (label `aws`); `bash
  scripts/check.sh` gate 3 (`terraform fmt -check` and `validate`, LOCAL). At the Phase 13 gate the review-only plans were 160 add, 0 change, 0 destroy (toggles
  off) and 194, 0, 0 (both on) ([phase-13 human-gate.md](agent-runs/phase-13/human-gate.md), ARCHIVED).
  The deployed-resource view is `deploy-record.json` (image digests and task definition revisions) and a
  read-only console or CLI listing of ECS, Neptune, EMR and S3, with the account hidden. Recorded in block C,
  re-recorded filtered to ScholarChain resources with account numbers masked
  ([phase-15 decisions.md](agent-runs/phase-15/decisions.md), "Block C recorded").
- **Live AWS stack:** yes for the deployed resources. **Recorded: yes.**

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
  - These two limits are read from Terraform; the recording of 2026-11-29 ran on the dashboard definition and archived
    `metrics.json`, not on the live dashboard (P17-H10); the repository holds no screenshot of the dashboard.
- **Live AWS stack:** yes (the dashboard survived the toggles-off; the final cleanup removes it).
  **Recorded: yes**, on 2026-11-29 before the final cleanup, from the dashboard definition in
  [infra/terraform/modules/observability/main.tf](../infra/terraform/modules/observability/main.tf) and
  [metrics.json](agent-runs/phase-15/evidence/p15-w2/cloudwatch/metrics.json), not a live AWS read (P17-H10).

### 20. Scale-out and scale-in evidence
- **Show (LIVE and the run records):**
  - EMR: experiment B, run as two fixed-size clusters on the same slice
    ([exp-b-scale-2core.json](../experiments/manifests/exp-b-scale-2core.json) and
    [exp-b-scale-4core.json](../experiments/manifests/exp-b-scale-4core.json); the earlier
    `exp-b-burst.json` was replaced, decision D3). Measured (label `aws`): pipeline 3,467 s on 2 core against
    2,069 s on 4 core (1.68x), Spark 1,966.2 s against 842.1 s (2.33x)
    ([phase-15 final report](agent-runs/phase-15/final-report.md), section 1). It is **resource scaling, not
    automatic elasticity** (instructor approval A6): no managed-scaling policy ran, because EMR rejects a policy
    with minimum equal to maximum (W1-K1).
  - ECS: experiment C ([exp-c-embedding-backlog.json](../experiments/manifests/exp-c-embedding-backlog.json))
    tests the queue-scaled `worker-service` policy (seed the queue, watch it scale toward 2, purge it, watch it
    scale in). It is a **scaling-policy test only**: no module consumes the queue, so drain time is not
    measured. Measured (label `aws`): scale-out to desired 2 in 4 m 25 s; the policy's own scale-in to 1 at
    20:07:52Z and to 0 at 20:13:52Z on 2026-11-27, after a manual purge the human disclosed (run 2 ended
    RUNNER-FAILED; [c-scale-events.csv](../experiments/results/phase-15/derived/c-scale-events.csv)).
  - The query load at 1, 10 and 50 clients (c100 was not run): experiment D
    ([exp-d-query-load.json](../experiments/manifests/exp-d-query-load.json)). It showed load shedding, 204
    application `429`s and 20 gateway `429`s, and **no API scale-out** (CPU at most 22%), so there is no ECS
    api scale-out event to show for it.
- Results, plots and uncertainty are in [evaluation.md](evaluation.md) (Phase 16) and the plots
  [plot-c-timeline.png](../experiments/results/phase-15/derived/plot-c-timeline.png) and
  [plot-b-steps.png](../experiments/results/phase-15/derived/plot-b-steps.png).
- **Live AWS stack:** yes for the live view; no for the archived run records. **Recorded: yes**, on 2026-11-29
  before the final cleanup; not a live recording (P17-H10).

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
  - Incident record (incident-responder): [INC-2026-11-28-F-API](incidents/2026-11-28-f-api-task-stop.md).
    Root cause "partly designed, partly a defect": the api shutdown hook has no drain, so an interrupted job
    gets no terminal write (known limit, owner service-engineer, not fixed in Phase 17).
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
- **Show, in this order, right before the final cleanup (Phase 15 carry, applied):** `AWS_PROFILE=scholarchain-ro
  bash scripts/cleanup.sh --list-only` (the DELETE and KEEP listing and the before inventory; not replayed),
  saved as [cleanup-rehearsal.log](agent-runs/phase-17/logs/cleanup-rehearsal.log)
  (observed 2026-11-29: PRECHECK 0 to add, 16 to change, 0 to destroy; 150 DELETE, 13 KEEP; RESULT: PASS list only).
  Then the human's real `--yes-destroy-course` ([cleanup-final.log](agent-runs/phase-17/logs/cleanup-final.log),
  RESULT: PASS; 189 entries before, 39 after) and the after inventory
  ([inventory-after.txt](agent-runs/phase-17/logs/cleanup/inventory-after.txt); [runbook.md](runbook.md), section 9;
  D20). The cleanup is done, so the before-listing was recorded on 2026-11-28 on the full stack, and segment 22b
  (2026-11-29, 20:03 UTC, after the cleanup; the human's statement, P17-H8) shows the `RESULT: PASS` line, the
  inventory line counts (189 before, 39 after) and a live read-only post-cleanup check (all counts 0 except the 3
  kept buckets; the archived form is the [post-cleanup check](agent-runs/phase-17/logs/cleanup/post-cleanup-check.log)).
  The evidence buckets and the state bucket are kept by default.
- **What was recorded already (2026-11-28):** the state inventory, as `terraform state list` instead of
  `cleanup.sh --list-only`, so that `init` would not touch the tree before the deploy; it matched the
  toggles-off plan (runtime_compute 19, neptune 9, network NAT, EIP and app egress)
  ([phase-15 decisions.md](agent-runs/phase-15/decisions.md), "Block C recorded"). So the `cleanup.sh`
  listing proper was run by the human on 2026-11-29 (the rehearsal and final cleanup logs above).
- **Live AWS stack:** none for the before-listing today (the stack is gone); segment 22b used a live read-only
  check after the cleanup, and the after inventory is recorded.

## Gaps and risks for the demonstration

- **The live segments cannot be repeated.** The live recordings are items 11, 14, 15, 18 and the item 22
  before-listing (2026-11-28, full stack), plus segment 22b (2026-11-29, after the cleanup) (P17-H10). They depend on
  the stack that the toggles-off destroyed on 2026-11-28. Items 12, 13 and 19 would need the base stack that the
  final cleanup of 2026-11-29 removed to be shown live, but their recordings of 2026-11-29 were not live: items 9,
  12, 13 and 19 were recorded from archived local files, and items 10 and 20 were not live recordings either
  (P17-H10). The live segments exist as the human's recording, and as archived records (items 9, 10, 12, 20, 21: the cited files).
  If the instructor asks for a live repeat, it needs a new plan, deploy and graph reload, about 1.5 to 2.5 h of
  runtime ([phase-15 decisions.md](agent-runs/phase-15/decisions.md), W2-T), which the human decides.
- The API Gateway 30-second limit did not cut a query in the deployed runs (the wait was 25 s); what the
  gateway returns above 30 s was not exercised ([service-limits.md](service-limits.md)).
- A cold Neptune can make the first query after a start abstain (section 4 of [runbook.md](runbook.md)). It
  happened once in the recorded runs, on the first warm-up smoke of 2026-11-28; the rerun passed.
- Item 21: the dead-letter part of the specification's Experiment F was not shown (no consumer reads the
  queues), and the worker variant was not run. See the item above.
- The CloudWatch dashboard has no node-count or task-count widget and one widget that nothing feeds (item 19).
- Account IDs can appear in AWS CLI error lines and in console views (rule 1).
- If the stack was already cleaned up, only LOCAL and ARCHIVED items can be shown.
- The video link is https://youtu.be/dPB_P2FyKtU.
