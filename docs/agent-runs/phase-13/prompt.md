# Phase 13 — Reproducible build, deployment and experiment automation

Work order: the course specification's Phase 13 text (README.md "Phase 13"), quoted verbatim below. It is followed by the ScholarChain decisions U1 to U12 and the carry list, which refine the spec text and take precedence where the two differ.

Phases 0 to 12 are accepted (their `human-gate.md`). The instructor's approval (`docs/agent-runs/instructor-approval-2026-11-19.md`) applies.

```text
Use the infra-engineer agent to create or finalize the source-controlled automation under scripts/ and any optional GitHub Actions workflows that call those scripts.

Required scripts or equivalent commands:

1. scripts/check.sh
- Validate agent constitution files and JSON configuration.
- Run hook syntax checks.
- Run scalafmt check, sbt Test/compile, sbt test, contract validation, schema validation, and shell syntax checks.
- Run Terraform format and validate.
- Exit nonzero on any failed gate.

2. scripts/package.sh
- Build Hadoop and Spark artifacts.
- Build required service images.
- Record checksums and image tags derived from the Git commit SHA.

3. scripts/plan.sh
- Run Terraform plan for the selected environment.
- Record plan file, plan checksum, commit SHA, target account and Region, and a summary of add, change, destroy, IAM, and stateful-resource actions.
- Never apply automatically.

4. scripts/deploy.sh
- Refuse a dirty tree.
- Require an explicitly approved plan checksum or the documented human-approval mechanism.
- Apply or invoke the approved deployment path exactly as documented.
- Record deployed image digests and revisions.

5. scripts/smoke-test.sh
- Check health and readiness.
- Run a bounded researcher query.
- Fetch evidence for at least one returned claim.
- Verify idempotency and one expected error path.

6. scripts/run-bounded-pipeline.sh
- Run or submit the approved bounded Hadoop and Spark pipeline.
- Record dataset snapshot, run IDs, configuration, and output locations.

7. scripts/run-experiment.sh or an equivalent manifest-driven command
- Execute only approved experiment manifests.
- Record commit SHA, resource limits, start and end times, Region, and metric locations.

8. scripts/archive-evidence.sh
- Gather test reports, plan checksum, image digests, run manifests, selected CloudWatch metric exports, experiment outputs, and release metadata into a versioned evidence directory or approved S3 prefix.

9. scripts/cleanup.sh
- List resources targeted for removal.
- Require the documented human confirmation for destructive actions.
- Preserve required state, logs, or final reports according to the cleanup policy.

Automation requirements:
- Bash strict mode or an equivalently strict scripting language configuration.
- No secrets in source control or command output.
- Timeouts on cloud operations.
- Retry only safe idempotent actions.
- Greppable step markers and explicit exit codes.
- Commands must work from a clean checkout after documented prerequisites are installed.
- Optional GitHub Actions may call these scripts, but the scripts remain the authoritative reproducibility interface.

Run every non-destructive script in the bounded non-production environment.
Report command lines, required environment variables by name, human approval points, generated evidence, and rollback behavior.
```

Spec gate:
- A clean checkout can run all non-cloud validation through the documented script.
- Terraform planning is reproducible and the plan checksum is archived.
- Deployment cannot proceed without the documented human approval.
- Smoke tests exercise a real bounded collaboration query.
- The same scripts are used in the README reproduction instructions and final demonstration.

## Reconcile first
The accepted code through Phase 11 is the source of truth. Before wave 0, the orchestrator reads:
- `phase-12/human-gate.md` and `phase-12/decisions.md` (I-1 to I-15), and `phase-12/review-report-r1.md` notes 3, 4 and 6;
- the dispositions in `phase-07/`, `phase-08/`, `phase-09/`, `phase-10/` and `phase-11/human-gate.md` that name Phase 13;
- the existing scripts `scripts/plan.sh`, `scripts/cleanup.sh` and `scripts/emulator-check.sh`, and `.claude/commands/{deploy,rollback,run-pipeline,experiment}.md`;
- the "Carry list" below, checked against the code.

**The Phase 10 and Phase 11 gate items are in the carry list.** Where this prompt names a file, key or resource differently from the code, the code wins, and the difference goes in `orchestrator-notes.md`. Stop only if a difference changes a decision below.

## Decisions
- **U1. Who runs what (decision F, unchanged).** infra-engineer writes the scripts. Agents run only scripts that need no AWS write and no private value:
  - **agents run:** `check.sh`, `package.sh` (local build, no push), `smoke-test.sh` in local mode (U6), and every script's `--help`, `bash -n` and `shellcheck`;
  - **the human runs, in a plain shell:** `plan.sh` (it needs `TF_VAR_budget_email`), `deploy.sh`, `run-bounded-pipeline.sh`, `run-experiment.sh` for AWS experiments, `archive-evidence.sh` when it reads AWS, `rollback.sh` and `cleanup.sh`.
  - **Every AWS-writing script** refuses inside an agent session the way `cleanup.sh` already does (`CLAUDECODE` set), and refuses the `scholarchain-ro` profile for its write steps.
- **U2. Shared shape.** Every script:
  - starts with `set -euo pipefail` (V1 check U01) and a usage header listing its required environment variables by name;
  - prints greppable markers `STEP`, `RESULT: PASS|FAIL` and one script-specific record marker, as `plan.sh` does;
  - exits nonzero on any failed step, with distinct codes documented in the header;
  - wraps every AWS call in a timeout (`timeout`, or the CLI's own `--cli-read-timeout` and `--cli-connect-timeout`) and retries only reads and idempotent waits;
  - never prints a key, a secret value, the budget email or the AWS account ID. Records name the account as `matches the bootstrap state bucket: yes|no`, never the number.
- **U3. Image tags and checksums (`package.sh`).** The tag is the first 12 characters of the commit SHA, and `package.sh` refuses a dirty tree unless `--allow-dirty` is given, which labels the record `dirty`. It writes `package-record.json`: the jar paths with sha256, the image tag and the local image ID. It builds and does not push. Pushing to ECR is part of `deploy.sh` (U4).
- **U4. The approval mechanism (`deploy.sh`).**
  - **Inputs:** `--plan-record NAME.record` from `plan.sh` and `--approved-sha256 <hex>`, typed by the human after reading the plan.
  - **Refuses:** a dirty tree; a record whose commit SHA is not HEAD; an approved sha256 that differs from the plan file's actual sha256; a plan file older than the record.
  - **Then, in order:** push the images tagged by U3 to ECR; `terraform apply NAME.tfplan` (the saved plan only, never a fresh apply); wait for the ECS services to be stable within a bounded timeout; record the deployed image digests and task-definition revisions in `deploy-record.json`; run `smoke-test.sh` against the deployed URL.
  - **Order problem:** if the services need the image before the apply that creates the repository can run, infra-engineer documents a two-step deploy (repository first, then services) with two signed plans, rather than any unsigned apply.
  - **The README** states this mechanism, as the spec's "documented human-approval mechanism".
- **U5. `rollback.sh`** (named by `/rollback`). It points each ECS service back at a task-definition revision recorded in an earlier `deploy-record.json` and waits for stability. It never runs Terraform and never deletes data. The human runs it.
- **U6. `smoke-test.sh` in two modes.**
  - **`--local URL`:** against `ServiceMain` on `127.0.0.1` with the fixture fakes (Phase 10). An agent runs this in wave 4, so the smoke test is exercised before AWS exists.
  - **`--aws URL`:** SigV4-signed with `curl --aws-sigv4` (no new tool). Credentials never appear on a command line: they reach curl through `-K -` on standard input, from `aws configure export-credentials`.
  - **The checks (both modes):** `/healthz` 200 and `/readyz` 200; one sync query about a researcher in the bounded data that returns an evidence-backed answer; `GET /v1/evidence/{id}` for one cited claim; the same `Idempotency-Key` sent twice gives `Idempotent-Replayed: true`; one error path (invalid JSON gives `400 INVALID_JSON` with a trace ID).
  - **The caller identity:** infra-engineer reports which identity signs the AWS smoke test and whether it needs `execute-api:Invoke` on this API only. Any IAM change is Terraform, reviewed at this gate.
- **U7. `run-bounded-pipeline.sh`.** It starts the existing Step Functions pipeline (`modules/workflow`) on the running EMR cluster with the bounded snapshot from `datasets/dataset-manifest.yaml`, polls the execution with a bounded timeout, and writes `pipeline-record.json`: commit SHA, dataset snapshot ID and checksum, run IDs, configuration hash, the S3 output prefixes and the final state. A failed execution is recorded, not retried silently.
- **U8. `run-experiment.sh`.**
  - **It runs only a manifest that is committed and unchanged** (`git ls-files` lists it and `git diff --quiet` holds on it), and refuses anything else.
  - **The manifest schema** (`experiments/manifest.schema.json`, experiment-engineer) has: ID, purpose, the commit it was approved at, the resource limits (minimum and maximum EMR units, maximum ECS tasks, maximum concurrency), a cost estimate and a hard cost ceiling, a duration cap, the metrics to collect, and the output prefix.
  - **Each run** writes raw results to a new run folder that is never overwritten, plus `run-record.json` with commit SHA, Region, start and end times, limits and metric locations.
- **U9. `archive-evidence.sh`.** It copies the records of U3 to U8, the plan records and checksums, the `sbt check` and test reports, the experiment raw data and selected CloudWatch metric exports into `docs/agent-runs/phase-NN/evidence/`. **The account ID is redacted** in every copied file (replaced by `<account-id>`), and the script fails if a 12-digit account-shaped number remains. The S3 copy is optional and goes to the reports bucket.
- **U10. `check.sh` is the gate.** It runs, in order, stopping on the first failure:
  - the agent-file validator (`.claude/hooks/validate-agent-files.sh`), JSON validity of `.claude/settings.json` and `.mcp.json`, and the guard's own case tests (`.claude/hooks/tests/`);
  - `bash -n` and `shellcheck` on `scripts/*.sh` and `.claude/hooks/*.sh`;
  - `terraform fmt -check -recursive` and `terraform validate` with `-backend=false` in every root;
  - schema validation of the dataset and experiment manifests;
  - `sbt check` (format, compile, tests, contract tests).

  The run of `check.sh` in wave 4 is this phase's final gate, so `sbt check` is not run twice.
- **U11. No GitHub Actions.** They are optional in the spec, and the scripts are the interface. The README says so.
- **U12. Priorities.** Time is short before Phase 14 (Monday). Work in this order and stop for the human rather than skip a tier silently:
  - **Tier 1, before any AWS:** the scripts, the infra carry items, G15 and V-H17 (first real load and embedding), the retrieval mode (experiment E), the README reproduction section.
  - **Tier 2:** R1 to R4, the Phase 9 limits in the README, the `cleanup.sh` and `plan.sh` corrections.
  - **Tier 3, if time:** the `.collect` comments, V01, the factory items, the README wording nit.

## Carry list
From the earlier gates, checked at reconcile. Each item names its owner. "Tier" follows U12.

### infra-engineer (`infra/terraform/**`, `scripts/**`), tier 1
- **Container settings (Phase 7 G13):** the synthesis and embedding model IDs, the dimension, and the Anthropic and Voyage secret IDs in the `api` and `worker` task environments. Phase 9 K5 gives `llm.synthesisModelId` a default, so add only what is still missing. Check whether `GetSecretValue` on the api task role (deferred from Phase 12 to Phase 10) is in place.
- **The embedding job's S3 write scope (Phase 8 V-H5, S2):** the rag bucket under `semantic-context/`, reports, and `graph/run=*/embedding/`.
- **Plan environment (Phase 7 G11, review finding 12):** settle it. The human reruns both plans after this phase and compares them (G14).
- **API Gateway caller header (Phase 10 S6):** the parameter mapping that overwrites `x-scholarchain-caller` with the caller's IAM identity, as Phase 10's report specifies.
- **Port:** `api_port` 8080 equals `services.http.port`.
- **ECS `api` task (Phase 10 G10, from `phase-10/final-report.md` "Phase 13 items" 2 and 3):**
  - command `["--store","aws"]`; `SCHOLARCHAIN_SERVICES_AUTH_MODE=gateway` with the existing `SCHOLARCHAIN_*` settings; health check `/healthz`; JSON-lines stdout to CloudWatch;
  - runtime-role IAM: QuerySession `dynamodb:GetItem`, `PutItem` and `UpdateItem`; EvidenceBundle `GetItem` and `PutItem`; Neptune read; S3 read of the text objects; S3 Vectors query and read; model access; outbound internet for Voyage. Least privilege, scoped to the named tables and buckets.
- **Phase 12 notes:** a `validation` block that keeps EvidenceBundle and QuerySession out of `loader_writable_tables` (note 4); the README cost arithmetic (note 6). The cost table also adds the T4g surcharge for running above the CPU baseline, for Neptune `db.t4g.medium` under sustained load ($0.15 per vCPU-hour, so up to $0.30 per hour for 2 vCPU), which matters during experiment D, and replaces "from memory" with the prices the human confirmed on 2026-11-22. From the AWS Price List API, Neptune `db.t4g.medium` with standard storage (the module sets no `storage_type`) is $0.093 per hour, not $0.076. I/O-Optimized would be $0.125.
- **Not changed (Phase 10 S2, S3):** the route groups stay in the one `api` service and there is no SQS query queue. The README states both as options.

### infra-engineer, tier 2
- **`cleanup.sh`:** the list-mode message (note 3); the "KEEP … every object" text (I-15); review finding 3, where step 5's full apply was never listed. Either list that apply's plan first and refuse if it adds or replaces anything, or remove the step.
- **`plan.sh`:** `chmod` existing output files and the directory, not only new ones (Phase 12 decision 2).

### storage-engineer, then rag-engineer, tier 1
- **Phase 7 re-review minors, before the first real load (G15):** record the Neptune load ID at start; `--reload` refuses while a load job runs; the guard record follows the latest reload.
- **Phase 8 re-review minors, before the first real embedding (V-H17):**
  1. A storage failure is also counted as `rejected` and written to the reject file. Either document one rule or add a failed-unit count, so that `units = written + skipped + rejected + failedUnits + notReached`.
  2. The `rateMeans` label is wrong on partial or failed runs (rag). Use `embedded == units`, or report `embedded / seconds`.
  3. The ledger leaves out the billed tokens of unusable answers, and a refused call after the token cap counts as a call and as a failure. The refusal should be a token-cap stop.
  4. With `maxConcurrency = 2`, alternating failures reset the "in a row" count. Apply the failure events in `commit`, in batch order, and test at `maxConcurrency = 2` with the pattern S F, F F, S S.
  5. **Phase 11 G5 (rag-engineer):** since D3, a vector without the current model ID and template version is left out of the semantic context. Confirm that `EmbedMain` writes exactly what that filter reads, with a test that a freshly embedded vector counts as current. Otherwise the first AWS semantic context would be empty.

### rag-engineer, tier 2 (Phase 9 H16; code only, no new recording)
- **R1:** true claims about DBLP-homonym researchers are removed. This is the one regression.
- **R2:** an ID-shaped token that is not in the evidence can hide a figure.
- **R3:** after a fallback, a VERIFIED verdict can sit beside an UNSUPPORTED claim status.
- **R4:** past 10,000 name matches, the answer abstains with the wrong reason.

- **Phase 10 M5 (domain-engineer first, then rag-engineer, then service-engineer passes the IDs):** optional `requestId` and `traceId` fields in the audit record (`rag-audit@1`). Old records must still read back unchanged, as with the score-components field. This completes the Phase 10 S8 amendment.

### service-engineer (`modules/services/**`), tiers 2 and 3 (Phase 10 and 11 gates)
- **Tier 2, M5:** pass the request and trace IDs into the new optional audit fields, after domain-engineer and rag-engineer.
- **Tier 2, Phase 11 N1:** a late-expiry 408 is sent with the code `INVALID_REQUEST`. Add a retryable 408 error code, so that the one error table, the generated README status table and a contract example follow it.
- **Tier 2, Phase 11 N2:** an over-limit chunked body, or a non-POST body with a huge declared length, is now read until the deadline and then closed. After `max + 1` bytes, or for any declared over-limit length, reply 413 with `Connection: close` on the front thread while the deadline is still armed, as the declared-length POST path already does. Correct the README sentence that says an over-limit body is always read before the reply. Details are in `phase-11/review-report-2.md`.
- **Tier 2, N7 (G4):** a bounded retry, at most `services.retry.maxAttempts` attempts, of only the write-once audit put and evidence-item puts inside a job. A duplicate that already landed reads as Unchanged, so the retry is safe. No other write gets a retry.
- **Tier 3 (G3):** the services README "Known limits" states that a key whose job failed or was abandoned returns that FAILED job until the claim expires, and that a new `Idempotency-Key` recovers (N2 with m5). Correct the claim that table writes are never retried: `persistFinal` retries the terminal job write (N3).

### domain-engineer, tier 3 (Phase 10 G5)
- A validation rule `services.idempotency.ttlSeconds <= rag.runtime.sessionTtlSeconds`, with a test that a longer TTL is refused. Do it in the same run as M5's core field.

### domain-engineer, then rag-engineer, then service-engineer, tier 1: retrieval mode (for Phase 15 experiment E)
The spec's experiment E compares graph-only, vector-only and fused retrieval on the deployed API. Today the runtime always fuses, and Neptune is reachable only from inside the VPC, so the mode has to be chosen per request:
- **domain-engineer:** an optional `retrievalMode` in the query request model, `fused`, `graph` or `vector`, default `fused`, with validation (any other value is refused), and an optional `retrievalMode` field in `rag-audit@1`, omitted when the mode is the default. Do it in the same run as M5's fields.
- **rag-engineer:** the runtime honors the mode: `graph` skips the semantic retrieval, `vector` skips the graph retrieval, `fused` is unchanged. Abstentions and the verifier work as they do today; an answer with too little evidence abstains. With the default mode, the Phase 9 recording replays with the same numbers, and old audit records read back unchanged.
- **service-engineer:** `POST /v1/query` accepts the optional field, an invalid value is a 400 INVALID_REQUEST, the mode is part of the idempotency body hash, a contract example covers it, and the services README documents it.

Each gets a test shown failing first. This is tier 1, because Phase 15 cannot run experiment E without it.

Details are in `phase-09/review-report.md` and `phase-10/review-report.md`. Each fix gets a test shown failing first. The Phase 9 recording must still replay with the same or better numbers, and `recording-v1.jsonl` (sha256 `94a30fde…`) does not change.

### experiment-engineer (`experiments/**`, `load-tests/**`), tier 1
- `experiments/manifest.schema.json` (U8).
- One manifest per Phase 15 experiment A to F, each sized for the $25 total ceiling, with its cost estimate, hard ceiling and duration cap. Experiment D's concurrency levels are 1, 10, 50 and 100 unless the cost estimate needs lower, and the manifest says why.
- A load client under `load-tests/` for experiment D, using `curl` and the shell (no new dependency), that records per-request start time, latency and status in raw files.
- Nothing runs against AWS in this phase. The manifests are approved at this gate, and their committed versions are the ones Phase 15 runs.

### spark-engineer, tier 3
- **V1 warning A01:** add the `// bounded: …` comment to `CollaborationMetrics.scala:132` and `:136` and `ExportIo.scala:161` and `:192`. No logic change and no metric-version bump. Phase 11 moved these lines, so find the `.collect` calls by name.
- **Phase 11 N3:** the README says an empty table has no `type=…` partition directory. `type=` is part of the table path; the directories that disappear are `window`, `scope`, `summaryType` and `stage`.

### storage-engineer, tier 3
- **V1 warning V01:** `LoadMain.scala:56` has the fake-store ARN in source. Move it into the fake configuration, or add a one-line comment saying why it is fixed.

### factory-engineer (constitutional; the human ratifies), tier 3
- **Documentation only, no new guard code this close to AWS:**
  - add the Phase 8 V-H9 and V-H10 guard gaps (`python3 -m runpy awscli`, ANSI-C quoting, launcher names in variables, a glob or brace in the command word, `cmd.exe /c aws …`) to the known-limits list in `docs/agents.md`, with the note that agents hold only `scholarchain-ro`;
  - correct the wrong `before` value in the guard case file and the two inaccurate wording lines;
  - document the `/rollback` writers (V1 warning O02) under decision 2.
- **AWS API MCP server (V-H15):** it is being retired. Keep one AWS server listed in `.mcp.json` (V1 check R07). Record the retirement as a known limit rather than switching servers now.

### documentation-engineer (README.md), tiers 1 and 2
- **Tier 1, the reproduction section:** it uses exactly the scripts of this phase, in order (`check.sh`, `package.sh`, `plan.sh`, `deploy.sh`, `smoke-test.sh`, `run-bounded-pipeline.sh`, `run-experiment.sh`, `archive-evidence.sh`, `cleanup.sh`), with their prerequisites, environment variables by name, and the human approval points of U1 and U4.
- **Tier 2, the Phase 9 limits (H16):** affiliation claims check only the researcher; the three planner misses; the budget check does not reserve the output cap; a path through an unresolved author is removed rather than shown; one DBLP person can appear under two IDs; the Neptune templates are untested on live Neptune until Phase 14.
- **Tier 2, the Phase 10 limit (m3):** an evidence lookup can report the provenance of an earlier graph run than the answer that cites it, when more than one run is loaded. The course deployment serves one run.
- **Tier 2, the Phase 11 limits:**
  - entity resolution merges two works with the same title and year whose author lists are in reverse order (score 0.9866). Usually they are the same paper; two distinct works with the same title, year and authors would be merged (G2, A8);
  - more concurrent stalled connections than the service's front pool (106 threads with defaults) can delay other callers until their read deadlines pass. The API Gateway stage throttling is the limit in front of it (G4).
- **Tier 3:** the wording nit on README line 186 (Phase 8 V-H10).
- No email, account ID or UIN in the README.

## Waves
One sbt at a time. Every writing agent runs `sbt check` before it finishes (the test hook requires it).
- **Wave 0, the orchestrator:** reconcile, then confirm the carry list and which tier-3 items fit.
- **Wave 1, in series:** storage-engineer (G15, V-H17 items 1 and 4, V01 if tier 3 fits); domain-engineer (the retrieval-mode fields, M5's core field, and the TTL rule if tier 3 fits); rag-engineer (V-H17 items 2, 3 and 5, the retrieval mode, then R1 to R4 and M5); service-engineer (the retrieval-mode request field, M5 IDs, N7, Phase 11 N1 and N2, and the README items if tier 3 fits). Each agent does all its items in one run. Gate: `sbt check` after each. If time is short, the tier-2 items of domain-engineer, rag-engineer and service-engineer wait until after wave 2, rather than delaying the scripts. The retrieval mode is tier 1 and does not wait.
- **Wave 2, infra-engineer:** the Terraform carry items and every script (U1 to U10). It runs `terraform fmt`, `validate` and `plan`-free checks only, `bash -n`, `shellcheck` and each script's `--help`. Terraform and shell changes do not trigger the sbt hook, so no `sbt check` is needed unless infra-engineer touches a checked path.
- **Wave 3, in series:** experiment-engineer (schema, manifests, load client); documentation-engineer (README); spark-engineer and factory-engineer only if tier 3 fits.
- **Wave 4:**
  - an agent runs `scripts/check.sh` from the repository root and saves the log as `logs/w4-check.log`. This is the gate run;
  - an agent runs `scripts/package.sh` (local build, no push) and saves `package-record.json`;
  - an agent starts `ServiceMain` with the fixture fakes on `127.0.0.1` and runs `scripts/smoke-test.sh --local`, saving the output;
  - **the human, in a plain shell:** `scripts/plan.sh` twice (toggles off, and both on) with `scholarchain-ro`, and pastes the `PLAN-SUMMARY` and `PLAN-CHECKSUM` lines into `logs/human-plans.txt`. The orchestrator compares them with the Phase 12 plans and explains every difference.
- **Wave 5, code-reviewer:** the whole Phase 13 change against the Phase 11 accepted commit. It checks the spec gate, U1 to U12, that every AWS-writing script refuses an agent session and the read-only profile, that no script can apply without the approved sha256, that no secret or account ID can reach output or a record, the timeouts and retries, and that the README commands match the scripts. Save it as `review-report.md`. One repair round if REQUEST_CHANGES.

## Rules
- Files change only through Write or Edit. scalafmt and `terraform fmt` on an agent's own files count as tools.
- No AWS write, no `terraform apply` or `destroy` in any form, no image push. Read-only AWS calls only with `scholarchain-ro`.
- No Anthropic or Voyage call. `curl` only to `127.0.0.1`.
- No agent reads, prints or logs `ANTHROPIC_API_KEY`, `VOYAGE_API_KEY` or `TF_VAR_budget_email`.
- No change under `modules/entity-resolution/**` (A8).
- No new library dependency.
- Constitutional files change only through factory-engineer, and nothing takes effect until the human ratifies it and the session restarts.
- **Report file lists:** each `FILES CREATED` and `FILES MODIFIED` entry is a full repo-relative path, with no `...` shorthand and no `target/` paths. Build outputs and logs go under a separate `OUTPUTS` heading.
- **No background polling loops** (Phase 11 G9). Wait with a bounded foreground command, and leave no process running when the agent finishes. Never start a second `sbt` while one runs.
- Commit nothing.

## Evidence
- Reports: `agent-report-<agent>-w<N>.md`. infra-engineer's report covers the spec's last paragraph for every script: the command line, the environment variables by name, the human approval points, the evidence it writes, and its rollback behavior.
- Diffs: `diff-<area>.patch`, against a pre-phase snapshot of every path this phase changes.
- Logs: `logs/w4-check.log`, `logs/human-plans.txt`, the local smoke output, `package-record.json`, and `logs/phase-13-validation.log` with `git status --short`.
- `final-report.md`: the carry list with each item done, deferred (and to where) or dropped (and why), the tier-3 items not done, and the Phase 14 command sequence.
- Stop at the human gate.
