# ScholarChain deliverable index

This is the index of the course specification's "Required deliverables" (D01 to D20) and of its
"Agent-generated deliverable evidence" (the files of each `docs/agent-runs/phase-NN/` folder). It is the
`docs/` half of the README requirement "A link in the README should point to each item": the
[README](../README.md) links this file (section 12), and this file links every item.

Written in Phase 17, Part B, wave B1-a, on 2026-11-29, from the repository at code commit `7fb89aa`
(the code commit, and the Phase 16 follow-up commit that records the accepted hash; the Phase 16 accepted commit is
`97093696f62f4e5dcf20b6adbf3dee4685962d67`, [phase-16/commit.txt](agent-runs/phase-16/commit.txt); Phase 17 changes documentation only). Statuses are one of **delivered**,
**partly delivered** or **not delivered**, each with the reason. A status describes what is in the
repository, not a grade. Nothing here reports a result that is not in a linked record.

Markers that are filled later (the same ones the README uses):

- The facts that arrived later in Phase 17 (the billed totals, the cleanup inventories, the replay and
  clean-checkout results, the release manifest) are filled in, and no placeholder for them remains in this file.
- `[HUMAN B4: ...]` is the human's own edit in wave B4 (the video link, the university email, the repository URL,
  the final tag). The student's name, Andres Popoca, is recorded (decision P17-H3).

Evidence labels (instructor condition A11): **local**, **fixture** and **aws** results are kept apart. The
deployed application no longer exists: the runtime stack was destroyed by the toggles-off deploy on
2026-11-28 and the human ran the final cleanup on 2026-11-29 (section D20).

## 1. Required deliverables D01 to D20

### D01. Private Git repository

Minimum: complete source, history, tags, and instructor access.

| Part | Where | Status |
|---|---|---|
| Source | the whole repository; the nine sbt projects are in [build.sbt](../build.sbt) and the [module table](../CLAUDE.md) | delivered |
| History | the Git history, with one accepted commit per phase recorded in `docs/agent-runs/phase-NN/commit.txt` (section 2) | delivered |
| Repository URL | https://github.com/majorandres/scholarchain | pending the human |
| Final tag | v1.0 (the tag goes on the commit that holds the release manifest; the manifest names the code commit `7fb89aa`) | pending the human |
| Instructor access | public from submission (instructor's submission rule) | pending the human |

Status: **partly delivered**. Source and history are in the repository. The URL, the tag and the access grant are the
human's steps (work order Z12). Agents never commit, tag or push.

### D02. Agentic constitution

Minimum: `CLAUDE.md`, `docs/agents.md`, every `.claude/agents/*.md` file used in the project, settings, hooks,
commands, MCP configuration, tool-version record, and instructions for invoking every agent.

| Part | Where |
|---|---|
| Project memory and rules | [CLAUDE.md](../CLAUDE.md) |
| Ownership map, routing, escalation, guard rules and known limits | [docs/agents.md](agents.md) |
| The 18 agent definitions | [.claude/agents/](../.claude/agents/): `build-engineer`, `code-reviewer`, `dataset-engineer`, `dependency-updater`, `deploy-engineer`, `documentation-engineer`, `domain-engineer`, `entity-resolution-engineer`, `experiment-engineer`, `factory-engineer`, `hadoop-engineer`, `incident-responder`, `infra-engineer`, `rag-engineer`, `service-engineer`, `spark-engineer`, `storage-engineer`, `test-engineer` |
| Settings | [.claude/settings.json](../.claude/settings.json). `.claude/settings.local.json` is the human's local, uncommitted permission file and is not part of the submission |
| Hooks | [.claude/hooks/](../.claude/hooks/) (the guard, the test-stop hook, the formatter hook, the agent-file validator, and the hook test harness under `.claude/hooks/tests/`) |
| Commands | [.claude/commands/](../.claude/commands/) (`/deploy`, `/rollback`, `/incident`, `/run-pipeline`, `/experiment`) |
| MCP configuration | [.mcp.json](../.mcp.json) (no secret values; the one variable is named, not valued) |
| Tool-version record | [phase-00/toolchain-versions.txt](agent-runs/phase-00/toolchain-versions.txt), [phase-01/toolchain-versions.txt](agent-runs/phase-01/toolchain-versions.txt), and the README version record ([README section 6](../README.md#6-version-record)) |
| Instructions for invoking every agent | [README section 3](../README.md#3-agent-catalog) (one example instruction per agent) and [section 4](../README.md#reproducing-the-agentic-workflow) (how an agent is invoked through the orchestrator) |

Status: **delivered**, with three notes. (1) `dependency-updater` is defined and fenced but no report of an invocation
exists under `docs/agent-runs/` (a file-name search found none), so no version-only maintenance run is recorded.
(2) The tool-version files exist for Phases 00 and 01 only. The Claude Code version used for later work
(`2.1.329`) was observed by the human on 2026-11-20 and is recorded in the README, not in a file of its own.
(3) The Phase 01 agent reports name scratchpad check scripts (`g3/audit_g3.py`, `g3/test_hooks.py`,
`g3/test_validator.py`, `gen/adhoc.jsonl`, `gen/cmp_obs.py` and similar) that lived in the session scratchpad and
were never committed; they are not in the repository. The final report states this
([reports/final-report.md](../reports/final-report.md), factory section).

### D03. Agent run evidence

Minimum: phase prompts, final reports, human gates, repair records, and commit hashes.

All of it is under [docs/agent-runs/](agent-runs/README.md), one folder per phase, 00 to 17. The second table
(section 2) lists the files that each folder holds and where the project's names differ from the specification's.
The human gates and commit hashes of phases 00 to 16 are recorded. Phase 17's gate and commit are the human's,
later.

Status: **delivered** for phases 00 to 16. Phase 17 is in progress: **[HUMAN B4: Phase 17 gate and accepted commit]**.

### D04. Deterministic build

Minimum: multi-project sbt build, format rules, pinned versions, and `sbt check`.

| Part | Where |
|---|---|
| Multi-project build (nine projects) | [build.sbt](../build.sbt) |
| Pinned versions (the dependency ledger, sbt, plugins) | [project/Dependencies.scala](../project/Dependencies.scala), [project/build.properties](../project/build.properties), [project/plugins.sbt](../project/plugins.sbt) |
| Format rules | [.scalafmt.conf](../.scalafmt.conf) |
| `sbt check` | [README section 2](../README.md#2-build-and-test-from-a-fresh-clone); `scripts/check.sh` runs it as gate 5 |
| Evidence | [phase-02/human-gate.md](agent-runs/phase-02/human-gate.md); the Phase 15 gate and the Phase 16 clean-checkout `sbt clean check` (2,775 tests in all, 0 failed; label: local), [phase-16/logs/p16-clean-check.log](agent-runs/phase-16/logs/p16-clean-check.log); the Phase 17 clean-checkout run of `7fb89aa` (label: local): `sbt -batch clean check`, exit 0, 2,775 tests, 0 failed, 0 errors, 8 skipped, 1 ignored, contract tests 50 passed and 1 ignored, [clean-checkout-check.log](agent-runs/phase-17/logs/clean-checkout-check.log), [agent-report-test-engineer-b3t.md](agent-runs/phase-17/agent-report-test-engineer-b3t.md) |

Status: **delivered**. The Scala 2.12 split for the Spark project is an instructor-approved deviation
([CLAUDE.md](../CLAUDE.md), "Version compatibility").

### D05. Dataset package

Minimum: manifest, schemas, samples, license notes, checksums, and bounded retrieval scripts.

| Part | Where |
|---|---|
| Manifest (DBLP plus OpenAlex, Crossref and ORCID; license, snapshot, caps, linkage keys, checksums) | [datasets/dataset-manifest.yaml](../datasets/dataset-manifest.yaml) |
| Schema notes | [datasets/schemas/](../datasets/schemas/dblp.md) (`dblp.md`, `openalex.md`, `crossref.md`, `orcid.md`) |
| Samples | [datasets/samples/](../datasets/samples/dblp/) (checksums in the manifest) |
| Subset rules | [datasets/subsets/](../datasets/subsets/) |
| Coverage of the enrichment sources | [datasets/coverage/enrichment-coverage.md](../datasets/coverage/enrichment-coverage.md) |
| Bounded retrieval scripts and their tests | [datasets/scripts/](../datasets/scripts/validate_manifest.py) |
| Guide, including the licence and checksum notes | [datasets/README.md](../datasets/README.md) |
| Evidence | [phase-03/human-gate.md](agent-runs/phase-03/human-gate.md), [phase-04/human-gate.md](agent-runs/phase-04/human-gate.md) |

Status: **delivered**. The raw dump under `datasets/raw/` is gitignored and not part of a clone (the manifest holds
its snapshot label and checksum).

### D06. Hadoop package

Minimum: MapReduce jobs, tests, job contracts, counters, reject handling, and run scripts.

| Part | Where |
|---|---|
| Jobs, tests, counters, reject formats, job contracts | [modules/hadoop/](../modules/hadoop/README.md) (README with the job contracts; `src/main`, `src/test`) |
| Run scripts | [modules/hadoop/scripts/](../modules/hadoop/scripts/run-tier-chain.sh); the EMR step arguments are under `scripts/emr/stage-args/` |
| Cross-module adversarial tests | `tests/adversarial/` (malformed XML, compressed input, giant teams, duplicate identifiers) |
| Evidence | [phase-04/human-gate.md](agent-runs/phase-04/human-gate.md) (local run, label: local); the EMR runs of Phases 14 and 15 (label: aws): [README section 8.4](../README.md#84-the-bounded-cloud-sample-and-deploy-and-smoke-test) and [experiments/results/phase-15/derived/tables.md](../experiments/results/phase-15/derived/tables.md) |

Status: **delivered**.

### D07. Entity-resolution package

Minimum: features, policy, thresholds, LLM adjudication schema, gold set, and evaluation.

| Part | Where |
|---|---|
| Blocking keys and match features (the dependency-free sub-project) | [modules/entity-resolution/keys/](../modules/entity-resolution/keys/README.md) |
| Policy, thresholds, scoring, adjudication, evaluation tooling | [modules/entity-resolution/](../modules/entity-resolution/README.md); policy files `src/main/resources/policy/er-policy-v1.json` and `er-policy-v2.json` |
| LLM adjudication schema and prompt | `modules/entity-resolution/src/main/resources/adjudication/decision-schema-v1.json` and `prompt-v1` |
| Gold set and labels | [modules/entity-resolution/gold/](../modules/entity-resolution/gold/review-queue-v2.md) (294 reviewed pairs, `labels-v2.csv`); the cached adjudications `modules/entity-resolution/adjudications/adjudications-v2.jsonl` |
| Evaluation | [phase-05/b3-results-final/evaluation.md](agent-runs/phase-05/b3-results-final/evaluation.md) (counts, confusion matrices, precision and recall with Wilson intervals; label: local) and [docs/evaluation.md](evaluation.md) group 1 |
| Evidence | [phase-05/human-gate.md](agent-runs/phase-05/human-gate.md); instructor conditions A7 and A8 in [instructor-approval-2026-11-19.md](agent-runs/instructor-approval-2026-11-19.md) |

Status: **delivered**. The gold set is frozen (condition A8); no result of it was used for tuning.

### D08. Spark package

Minimum: graph builder, analytics, tests, output schemas, and bounded run results.

| Part | Where |
|---|---|
| Graph builder, analytics (the metrics P_r, C_r, T_r, A_r, M_r, W_r), tests, output schemas | [modules/spark/](../modules/spark/README.md) |
| Driver collects and their bounds | [docs/spark-driver-collects.md](spark-driver-collects.md) (every driver collect and its bound; its six [known limits](spark-driver-collects.md#known-limits) are not fixed, owner spark-engineer) |
| Bounded run results | local: [phase-06/r4-results/](agent-runs/phase-06/r4-results/); aws: [phase-14 final report section 2](agent-runs/phase-14/final-report.md) (run `ap7-tier-small-8`) and [experiments/results/phase-15/](../experiments/results/phase-15/derived/tables.md) (B 2-core and 4-core) |
| Evidence | [phase-06/human-gate.md](agent-runs/phase-06/human-gate.md) |

Status: **delivered**. The Spark project is Scala 2.12 by instructor approval.

### D09. Storage package

Minimum: S3, Neptune, DynamoDB, S3 Vectors, and optional OpenSearch adapters and loaders.

| Part | Where |
|---|---|
| Ports, adapters and loaders for S3, Neptune, DynamoDB and S3 Vectors; embedding work queue | [modules/storage/](../modules/storage/README.md) |
| Embedding and semantic context | [modules/rag/](../modules/rag/README.md) (`EmbedMain`) |
| Evidence | [phase-07/human-gate.md](agent-runs/phase-07/human-gate.md), [phase-08/human-gate.md](agent-runs/phase-08/human-gate.md); the live loads of Phases 14 and 15 (label: aws): [phase-14 final report section 2](agent-runs/phase-14/final-report.md) (Neptune 8,306,611 vertices and 19,796,466 edges, verification 12/12) |
| OpenSearch | **not implemented** (optional). There is no OpenSearch adapter, module or Terraform ([infra/terraform/README.md](../infra/terraform/README.md), "Optional OpenSearch: not deployed") |

Status: **delivered** for the four required stores. The optional OpenSearch part is not implemented.

### D10. Runtime collaboration-analysis package

Minimum: query planning, graph and vector retrieval, fusion, synthesis, verification, prompts, and tests.

| Part | Where |
|---|---|
| Query planning, retrieval, fusion, evidence bundles, synthesis, claim verification | [modules/rag/](../modules/rag/README.md) |
| Prompts and schemas | [prompts/runtime/](../prompts/runtime/answer-synthesis.v2.md) and [prompts/schemas/](../prompts/schemas/answer.v2.schema.json) |
| Tests | `modules/rag/src/test/**`; cross-module adversarial tests under `tests/adversarial/` (the `Q15*` suites cover injection, forwarding and secrets) |
| Evidence | [phase-09/human-gate.md](agent-runs/phase-09/human-gate.md), [phase-11/coverage-map.md](agent-runs/phase-11/coverage-map.md); retrieval and answer evaluation in [docs/evaluation.md](evaluation.md) groups 3 and 4 |

Status: **delivered**, with the known limits of [README section 9](../README.md#9-known-limits).

### D11. Microservices package

Minimum: REST services, API contract, health checks, authentication, and tests.

| Part | Where |
|---|---|
| Routes, composition, health and readiness | [modules/services/](../modules/services/README.md) |
| API contract and route reference | [docs/api.md](api.md); the recorded request and response shapes in [modules/services/src/test/resources/contracts/](../modules/services/src/test/resources/contracts/manifest.json) |
| Authentication | API Gateway IAM, with the `gateway` auth mode in the service ([docs/api.md](api.md) section 3) |
| Tests | `modules/services/src/test/**`, and `tests/integration/` |
| Evidence | [phase-10/human-gate.md](agent-runs/phase-10/human-gate.md); the live smoke (label: aws) [phase-14/evidence/phase-14-close/records/smoke-record.json](agent-runs/phase-14/evidence/phase-14-close/records/smoke-record.json) |

Status: **delivered**, with known limits in [README section 9](../README.md#9-known-limits): the services README has
drifted from the code ([docs/api.md](api.md) section 12), and the API Gateway 30-second integration timeout is analysed in
[docs/service-limits.md](service-limits.md#api-gateway-30-second-integration-timeout-verdict) (refuted for the
deployed configuration, which overrides the sync timeout to 25000 ms; the 60000 default remains a known limit). The deployed
services no longer run. **Deployed units (what the records show):** two ECS services ran, `api` (serving the query,
evidence and graph route groups) and `worker-service` (the queue-scaled service, which runs no application code), and
two task definitions, `loader` and the embedding `worker`, ran as one-off ECS tasks; all are built from three ECR
repositories ([runtime_compute/variables.tf](../infra/terraform/modules/runtime_compute/variables.tf) lines 119 to 168;
[the deployment report](../reports/deployments/2026-11-23-course.md);
[phase-14/human-gate.md](agent-runs/phase-14/human-gate.md); [phase-15/human-approvals.md](agent-runs/phase-15/human-approvals.md)
line 27). Splitting the route groups into separate services is a configuration change (`ServiceMain --groups`) that
was not deployed. Whether this meets the specification's baseline "At least three independently deployable runtime
services exist" is the human's judgment; this index does not claim that it is met or not met.

### D12. Terraform package

Minimum: complete IaC, environment configuration, validation, plan, and security scan results.

| Part | Where | Status |
|---|---|---|
| Complete IaC | [infra/terraform/](../infra/terraform/README.md): `bootstrap/`, `envs/course/`, `envs/emulator/`, `modules/` | delivered |
| Environment configuration | `infra/terraform/envs/course/terraform.tfvars` and `variables.tf` | delivered |
| Validation | `terraform fmt -check` and `validate` in every root, gate 3 of `scripts/check.sh` ([README section 8.1](../README.md#81-terraform-format-validate-and-plan)); the Phase 13 gate run [phase-13/logs/r1-check.log](agent-runs/phase-13/logs/r1-check.log); this phase's replay (label: local): `terraform fmt -check -recursive infra/terraform` exit 0 and `init -backend=false` plus `validate` exit 0 in all three roots ([L11-terraform.log](agent-runs/phase-17/logs/replay/L11-terraform.log)), and gate 3 of the B2 `check.sh` run PASS ([25-check.log](agent-runs/phase-17/logs/replay/25-check.log)) | delivered |
| Plan | the human's signed plans: the "Plans" table of [reports/deployments/2026-11-23-course.md](../reports/deployments/2026-11-23-course.md) (sha256 per plan), the plan records [phase-14/evidence/phase-14-close/plans/](agent-runs/phase-14/evidence/phase-14-close/plans/p14-ap7-analytics-on-11.record), and the Phase 15 plans under [phase-15/evidence/p15-w1/plans/](agent-runs/phase-15/evidence/p15-w1/plans/) and `p15-w2/plans/` | delivered |
| Final state versus the archived plan | after the cleanup of 2026-11-29: [inventory-before.txt](agent-runs/phase-17/logs/cleanup/inventory-before.txt) (189 entries) and [inventory-after.txt](agent-runs/phase-17/logs/cleanup/inventory-after.txt) (39 entries); see D20 | delivered as records (the human's run) |
| **Security scan results** | **not delivered.** Checkov, tflint and tfsec were not installed and not run ([infra/terraform/README.md](../infra/terraform/README.md), "Security scans (decision T15)"; [phase-12/logs/phase-12-validation.log](agent-runs/phase-12/logs/phase-12-validation.log) lines 58 and 86; trivy was also not run, [phase-13/agent-report-infra-engineer-h1h2.md](agent-runs/phase-13/agent-report-infra-engineer-h1h2.md)). The substitute is code-reviewer's reading of IAM scope and public access: [phase-12/review-report.md](agent-runs/phase-12/review-report.md), [phase-12/review-report-r1.md](agent-runs/phase-12/review-report-r1.md), [phase-13/review-report-2.md](agent-runs/phase-13/review-report-2.md). The repository holds no scanner output | **not delivered** |

Status: **partly delivered**: everything except the security-scan results.

### D13. Reproducibility automation package

Minimum: source-controlled check, package, plan, deploy, smoke-test, bounded-pipeline, experiment, evidence-archive, and
cleanup scripts plus optional CI workflow evidence.

| Part | Where |
|---|---|
| The ten scripts | [scripts/](../scripts/check.sh): `check.sh`, `package.sh`, `plan.sh`, `deploy.sh`, `smoke-test.sh`, `run-bounded-pipeline.sh`, `run-experiment.sh`, `archive-evidence.sh`, `cleanup.sh`, `rollback.sh`; plus `emulator-check.sh`, `lib/`, `emr/` and `tests/` |
| How to run them, with the environment-variable names and the approval points | [README section 8](../README.md#8-reproducing-the-build-deployment-and-experiments-the-scripts); [infra/terraform/README.md](../infra/terraform/README.md) |
| Evidence that they ran | Phase 14 and 15 records (label: aws): [README section 11](../README.md#11-replay-record-who-ran-which-command) |
| Optional CI workflow | **not implemented**. There is no `.github/workflows/` directory (decision U11, [phase-13/prompt.md](agent-runs/phase-13/prompt.md)) |

Status: **delivered**. The optional CI workflow is not implemented.

### D14. Deployment package

Minimum: release manifest, image digests, deployed revisions, smoke tests, and rollback evidence.

| Part | Where |
|---|---|
| Release manifest | [reports/releases/release-manifest.json](../reports/releases/release-manifest.json) (Phase 17 B4: commit SHA, image digests, plan checksums, dataset snapshots, run IDs, prompt and model versions, test counts and artifact checksums, each with its source; the fields with no record are in its `fieldsWithoutRecord` array and in the final report, section "Release manifest (Z9)") |
| Deploy records, image digests and task-definition revisions | [reports/deployments/2026-11-23-course.md](../reports/deployments/2026-11-23-course.md); [phase-14/evidence/phase-14-close/records/deploy-record.json](agent-runs/phase-14/evidence/phase-14-close/records/deploy-record.json); [phase-15/evidence/p15-w2-records/experiments/deploy-record.json](agent-runs/phase-15/evidence/p15-w2-records/experiments/deploy-record.json) |
| Smoke tests | [phase-14/evidence/phase-14-close/records/smoke-record.json](agent-runs/phase-14/evidence/phase-14-close/records/smoke-record.json) (6 of 6 PASS, 2026-11-25T22:51:39Z); the Phase 15 demo smokes `phase-15/evidence/p15-w2-records/experiments/demo-p15-w2-1/` to `-3/` |
| Rollback evidence | `scripts/rollback.sh` exists and is documented, and was **never run**: no rollback was needed ([reports/deployments/2026-11-23-course.md](../reports/deployments/2026-11-23-course.md), "Rollback"). The one failure exercise is the Phase 15 API task stop, with its incident record [docs/incidents/2026-11-28-f-api-task-stop.md](incidents/2026-11-28-f-api-task-stop.md) |

Status: **delivered, with gaps listed**. The release manifest exists ([reports/releases/release-manifest.json](../reports/releases/release-manifest.json)), written from records only. Its gaps are listed in its `fieldsWithoutRecord` array and in the final report ([reports/final-report.md](../reports/final-report.md), "Release manifest (Z9)"): the final tag, the repository copy of the clean-checkout log (copy pending), the digest of one runtime deploy, the loader task-definition revisions, some apply outcomes and the cleanup plan checksums. The images no longer exist (final cleanup, 2026-11-29).
There is no executed rollback to show.

### D15. Experiment package

Minimum: manifests, load generators, raw metrics, derived plots, elasticity evidence, and failure run.

| Part | Where |
|---|---|
| Manifests | [experiments/manifests/](../experiments/manifests/exp-a-baseline.json) (ten) and [experiments/manifest.schema.json](../experiments/manifest.schema.json) |
| Runners and load generators | [experiments/runners/](../experiments/runners/emr-pipeline.sh), [load-tests/](../load-tests/load-client.sh) |
| Raw metrics | the run folders archived under [phase-15/evidence/p15-w1/experiments/](agent-runs/phase-15/evidence/p15-w1/experiments/) and [p15-w2/experiments/](agent-runs/phase-15/evidence/p15-w2/experiments/) (label: aws) |
| Derived tables and plots | [experiments/results/phase-15/derived/](../experiments/results/phase-15/derived/tables.md) (`plot-b-steps.png`, `plot-c-timeline.png`, CSV tables), checksums in [SHA256SUMS](../experiments/results/phase-15/SHA256SUMS) |
| Summary | [experiments/results/phase-15/summary.md](../experiments/results/phase-15/summary.md), frozen (its sha256 is pinned in `experiments/results/phase-16/INPUTS.sha256`, line 741); its corrections are an errata table in [reports/final-report.md](../reports/final-report.md), which departs from the Phase 15 gate disposition G1 (the summary's A10 row to be updated): the pin makes an edit change Phase 16's frozen-input check, and the human decided that the summary stays frozen (P17-H4) |
| Elasticity evidence | experiment B: the same 50k-class workload on 2 and on 4 core nodes, each fixed for its run (**resource scaling, not automatic elasticity**, instructor condition A6); experiment C: a queue-driven scaling-policy test, not a drain-time measurement |
| Failure run | experiment F-api (an API task is stopped and ECS replaces it): attempt 2, outage 34.0 s at the gateway; the incident record [docs/incidents/2026-11-28-f-api-task-stop.md](incidents/2026-11-28-f-api-task-stop.md) |
| Evidence | [phase-15/human-gate.md](agent-runs/phase-15/human-gate.md), [phase-15/final-report.md](agent-runs/phase-15/final-report.md) section 1 (done and not done) |

Status: **delivered**, with negative results kept. Not run: `exp-d-query-load-c100`, the 4-repeat
`exp-e-retrieval-modes` and `exp-f-failure-recovery`. Instructor condition A10 (the 25 USD ceiling) is recorded as
NOT MET on the strict basis ([phase-15/human-gate.md](agent-runs/phase-15/human-gate.md)).

### D16. Evaluation package

Minimum: entity, graph, retrieval, answer, performance, factory, and reproducibility evaluations.

| Part | Where |
|---|---|
| The write-up (seven groups, with methods, raw-result pointers, tables, plots, uncertainty and threats to validity) | [docs/evaluation.md](evaluation.md) |
| Frozen raw outputs | [experiments/results/phase-16/](../experiments/results/phase-16/SHA256SUMS) (88 files; folders `1-entity-resolution` to `7-reproducibility`) |
| Scripts that regenerate them | [experiments/evaluation/](../experiments/evaluation/regenerate.py) |
| Human ratings and factory counts | [phase-16/human-ratings.csv](agent-runs/phase-16/human-ratings.csv), [phase-16/human-factory-counts.csv](agent-runs/phase-16/human-factory-counts.csv) |
| Evidence | [phase-16/human-gate.md](agent-runs/phase-16/human-gate.md), [phase-16/final-report.md](agent-runs/phase-16/final-report.md) |

Status: **delivered**, with known defects in the frozen raw outputs listed (not fixed) in
[docs/evaluation.md](evaluation.md) section 10.11. Its sections 6.2, 9.1 and 9.3 carry the billed totals, label `aws`,
billed, as posted, read on 2026-11-29 after 13:38 CST ([billed-totals.md](agent-runs/phase-17/billed-totals.md)): AWS
$50.87 before credits, Anthropic $0.95, Voyage $0.00. They lag about a day and the November invoice is final only in
December. Strict basis: $51.82, A10 NOT MET.

### D17. Documentation package

Minimum: README, architecture, data lineage, threat model, limits, runbook, evaluation, and API reference.

| Item | File |
|---|---|
| README | [README.md](../README.md) |
| Architecture (build-time and runtime diagrams) | [docs/architecture.md](architecture.md) |
| Data lineage | [docs/data-lineage.md](data-lineage.md) |
| Threat model | [docs/threat-model.md](threat-model.md) |
| Limits | [docs/service-limits.md](service-limits.md), and the known limits in [README section 9](../README.md#9-known-limits) |
| Runbook | [docs/runbook.md](runbook.md) |
| Evaluation | [docs/evaluation.md](evaluation.md) |
| API reference | [docs/api.md](api.md) |
| Demonstration script | [docs/demo-script.md](demo-script.md) |
| Spark driver collects | [docs/spark-driver-collects.md](spark-driver-collects.md) |
| This index | [docs/deliverables.md](deliverables.md) |
| Ownership map (constitutional, not rewritten) | [docs/agents.md](agents.md) |
| Incident record | [docs/incidents/2026-11-28-f-api-task-stop.md](incidents/2026-11-28-f-api-task-stop.md) |

Status: **delivered** in Phase 17. The local command replay (wave B2 and wave B1-fill, 2026-11-29, label: local) is recorded in
[README section 11](../README.md#11-replay-record-who-ran-which-command): `scripts/check.sh` printed
`RESULT: PASS every gate passed` ([25-check.log](agent-runs/phase-17/logs/replay/25-check.log)), the hook tests
`TOTAL 675  PASS 672  FAIL 0  OPEN 3`, and the local smoke test passed 6 of 6; `run-experiment.sh --check-only` was
refused because the tree was dirty. The link check log is [link-check.log](agent-runs/phase-17/logs/link-check.log)
(copied there by the human from the scratch log). Totals of wave B1-fill: 1,257 relative links in 13 files, 1,190
resolved, 0 broken, 67 expected later (targets under `docs/agent-runs/phase-17/logs/` and
`reports/releases/release-manifest.json`).

### D18. Final report

Minimum: complete technical and experimental report in Markdown or instructor-approved format.

[reports/final-report.md](../reports/final-report.md) (the 25 sections of the specification), written in Phase 17,
wave B1-b. Status: **delivered** in Phase 17. Its cost figures are the billed totals of
[billed-totals.md](agent-runs/phase-17/billed-totals.md) (label `aws`, billed, as posted, read 2026-11-29 after 13:38
CST): AWS $50.87 before credits, Anthropic $0.95, Voyage $0.00, strict total $51.82, A10 NOT MET on that basis; project-only
about $18.9 AWS with tax and about $19.85 with the API costs, an exclusion the instructor has not agreed to. Credits
(A11): $49.43 of a $50.00 promotional credit applied, about $1.44 out of pocket. Its cleanup figures are those of D20.

### D19. Demonstration video

Minimum: narrated system demonstration with required evidence.

https://youtu.be/dPB_P2FyKtU. The script that maps each of the specification's 22 demonstration items to a
command, a file or a console view is [docs/demo-script.md](demo-script.md). All 22 items were recorded (the human's statement, P17-H8, recorded in
[phase-17/orchestrator-notes.md](agent-runs/phase-17/orchestrator-notes.md), section "P17-H8"; no recording is in the repository), on two dates:
items 11, 14, 15, 18 and the before-listing of item 22 on 2026-11-28 on the full stack; items 9, 10, 12, 13, 19, 20 and 21 on
2026-11-29 before the final cleanup (corrected by P17-H10, [phase-17/orchestrator-notes.md](agent-runs/phase-17/orchestrator-notes.md), section "P17-H10": items 9, 12, 13 and 19 were recorded
on 2026-11-29, 03:53 to 04:05 UTC, from archived local files, not live AWS reads, and the video labels them ARCHIVED; for 9, an archived `emr-steps.csv` and the Hadoop README job graph; for 12, `RunLedger.json` and `EvidenceBundle.json`
of Phase 15; for 13, the human's saved smoke-run bundle `bundle-parsed-8.json`, which is not in the repository; for 19, the dashboard definition in the observability Terraform module and `metrics.json`; items 10 and 20 were not live recordings either; the
live recordings are only items 11, 14, 15, 18, the item 22 before-listing and segment 22b); and a segment 22b at 20:03 UTC on 2026-11-29 after the cleanup (the
cleanup `RESULT: PASS` line, the inventory line counts 189 and 39, and a live read-only post-cleanup check: all counts 0 except
the 3 kept buckets). Items 1 to 8, 16 and 17 are LOCAL or ARCHIVED, as the script states.
Status: **pending the human** (the link). The video is not in the repository.

### D20. Cleanup evidence

Minimum: resource inventory before and after cleanup, with retained-state explanation.

| Part | Where |
|---|---|
| Evidence archive before the cleanup | [evidence/p17-final/](agent-runs/phase-17/evidence/p17-final/archive-record.json) (`archive-evidence.sh --phase 17 --label p17-final --export-dynamodb`, RESULT: PASS; `RunLedger` 113 items ([RunLedger.json](agent-runs/phase-17/evidence/p17-final/dynamodb/RunLedger.json), `Count` line 7583) and `EvidenceBundle` 787 items ([EvidenceBundle.json](agent-runs/phase-17/evidence/p17-final/dynamodb/EvidenceBundle.json), `Count` line 16467), both `truncated=false` (the human's account in [orchestrator-notes.md](agent-runs/phase-17/orchestrator-notes.md)); [evidence-manifest.sha256](agent-runs/phase-17/evidence/p17-final/evidence-manifest.sha256)). Its three `records/*.json` are leftovers from 2026-11-23 at commit `e7930203`, not Phase 17 runs |
| Inventory before cleanup | [inventory-before.txt](agent-runs/phase-17/logs/cleanup/inventory-before.txt) (189 entries, `terraform state list`); [will-delete.txt](agent-runs/phase-17/logs/cleanup/will-delete.txt) (150) and [will-keep.txt](agent-runs/phase-17/logs/cleanup/will-keep.txt) (13) |
| Inventory after cleanup | [inventory-after.txt](agent-runs/phase-17/logs/cleanup/inventory-after.txt) (39 entries: the 13 evidence-module resources plus 26 data sources), and the read-only [post-cleanup-check.log](agent-runs/phase-17/logs/cleanup/post-cleanup-check.log) (us-east-1, 2026-11-29 19:40 UTC) |
| Cleanup rehearsal | [cleanup-rehearsal.log](agent-runs/phase-17/logs/cleanup-rehearsal.log): `--list-only` with `scholarchain-ro`, PRECHECK 0 to add, 16 to change, 0 to destroy; 150 DELETE, 13 KEEP; destroy plan 0 to add, 0 to change, 150 to destroy; RESULT: PASS list only |
| Final cleanup | [cleanup-final.log](agent-runs/phase-17/logs/cleanup-final.log): `--yes-destroy-course`, the human with the admin profile in a plain shell, without `--delete-evidence-buckets`; the change apply reported 11 changed (16 planned), the destroy reported 150 destroyed; RESULT: PASS. The human assumes the other 5 bucket policies came out identical; that is not confirmed |
| Cleanup script and its procedure | [scripts/cleanup.sh](../scripts/cleanup.sh), [infra/terraform/README.md](../infra/terraform/README.md) ("Cleanup"), [README section 8.7](../README.md#87-cleanup), [docs/runbook.md](runbook.md) |
| State at the end of Phase 15 (before the final cleanup) | [phase-15/final-report.md](agent-runs/phase-15/final-report.md) section 9: nothing bills by the hour; the stores remain (S3, 8 buckets; S3 Vectors, 1 bucket and 5 indexes; DynamoDB, 5 tables on demand; SQS, 4 queues, all empty ([phase-15/human-approvals.md](agent-runs/phase-15/human-approvals.md), "W2-T"); ECR, 3 repositories; the secrets; the log groups with 14-day retention; the dashboard) |

**Retained-state explanation** (from the header of `scripts/cleanup.sh`, which is the rule the cleanup follows):
the default `--yes-destroy-course` deletes every hourly and costly resource and the regenerable buckets (raw,
curated, graph, rag and artifacts, with their contents). It **keeps** the evidence buckets (the reports and logs
buckets) and the Terraform state bucket. They are kept because the evidence required for grading must not be deleted
before it is archived and the instructor approves its location (spec, "Cleanup requirements"), and because the
state bucket holds the Terraform state that describes everything else. The kept buckets still expire objects by
lifecycle rule (logs after 30 days, noncurrent reports versions after 30 days), so `scripts/archive-evidence.sh` copies
the records into this repository first (Phase 14 and 15 archives under `docs/agent-runs/phase-14/evidence/` and
`docs/agent-runs/phase-15/evidence/`). Deleting the evidence buckets too needs the separate, archive-gated form of the
script and is not planned; the 2026-11-29 run did not use it.

**The retained list, as observed on 2026-11-29.** The 13 resources of `module.data_lake_evidence` in
[will-keep.txt](agent-runs/phase-17/logs/cleanup/will-keep.txt): for each of the reports and logs buckets, the bucket,
its lifecycle configuration, ownership controls, bucket policy, public access block and server-side encryption
configuration (12), plus the versioning resource of the reports bucket (1). They are kept so the evidence survives,
and the lifecycle rules still expire logs after 30 days and noncurrent report versions after 30 days. The 26 other
entries of the after inventory are data sources (IAM policy documents, the caller identity, the availability zones):
not resources, nothing in AWS. The state bucket (`infra/terraform/bootstrap`) is outside the course state and kept.
The Terraform state is kept in it. The project creates no KMS key, and the post-cleanup check counts zero ScholarChain
secrets ([runbook.md](runbook.md), section 9). The check found three ScholarChain buckets (state, reports, logs) and
no other resource of this project. The account also holds resources of an unrelated project, outside this state and untouched.

Status: **delivered** (records of the human's runs of 2026-11-29). Nothing bills by the hour; the deployed application
no longer exists.

## 2. Agent-generated deliverable evidence (phases 00 to 17)

The specification asks each `docs/agent-runs/phase-NN/` folder to hold `prompt.md`, `agent-report.md`,
`review-report.md` and `test-report.md` when applicable, `human-gate.md`, `repair-01.md` when applicable, and
`commit.txt`. The human-gate file states what was reviewed, what was accepted or rejected, any manual changes, any
remaining risk, and the accepted commit hash.

### Where the project's names differ from the specification's list

[docs/agent-runs/README.md](agent-runs/README.md) defines the layout. The differences:

| Specification | This project |
|---|---|
| `agent-report.md` | One report per agent invocation: `agent-report-<agent-or-group>-<wave>.md` ("Split invocations"). Only Phases 00 and 02 have a plain `agent-report.md` |
| `review-report.md` | `review-report.md`, plus numbered re-reviews (`review-report-2.md`, `-3`) and named reviews (for example `review-report-k22.md` in Phase 14). code-reviewer has no write tools, so the orchestrator archives its verdicts verbatim |
| `test-report.md` | test-engineer's reports are `agent-report-test-*.md` or `agent-report-test-engineer-*.md` (Phases 04, 05, 07, 09, 10, 11, 13, 16). There is no file named `test-report.md` |
| `repair-01.md` | A repair is recorded as `repair-NN.md`, `repair-NN-prompt.md` (the work order), `part-*-repair*.md` (Phase 05), `reconciliation.md` (Phase 03 repair-01) or inside `decisions.md` (Phase 12 repair-01, item I-8); Phases 09, 10 and 13 record their repair round in the wave-4 or `r1` agent reports and the second review instead of a `repair-NN.md` file |
| (not in the list) | Files the project adds: `decisions.md` (the human's numbered decisions), `final-report.md` (Phases 09, 10, 11 and 13 to 16; Phase 12 has none), `orchestrator-notes.md`, `diff-*.patch` (the accepted diffs), `logs/` (validation logs), `evidence/` (Phases 09, 14 and 15) and `toolchain-versions.txt` (Phases 00 and 01) |
| Accepted commit hash | `commit.txt` holds the hash alone on one line. The human-gate text of Phases 06 to 16 states it at the end as well. The human commits each phase, then records the hash in a follow-up commit |

### Table

Counts are of files by name pattern, read from the folders on 2026-11-29 (`ls`); they were not taken from a list kept
elsewhere. "Agent reports" counts `agent-report*.md` files (including draft and result files that carry that
prefix). The folder link goes to the directory; the three required links go to the files.

| Phase | Subject | Gate, commit | Agent reports | Review reports | Test-engineer reports | Repair records | Other files the folder holds |
|---|---|---|---|---|---|---|---|
| [00](agent-runs/phase-00/) | The seed agent | [gate](agent-runs/phase-00/human-gate.md), [commit](agent-runs/phase-00/commit.txt), [prompt](agent-runs/phase-00/prompt.md) | 1 (`agent-report.md`) | none | none | [repair-01.md](agent-runs/phase-00/repair-01.md) | `toolchain-versions.txt` |
| [01](agent-runs/phase-01/) | The agent system | [gate](agent-runs/phase-01/human-gate.md), [commit](agent-runs/phase-01/commit.txt), [prompt](agent-runs/phase-01/prompt.md) | 17 | 3 (`review-report.md`, `review-report-closure.md`, `-closure-2.md`) | none | 10 (`repair-01.md` to `repair-05-07.md`, the repair work orders `repair-05-prompt.md`, `repair-05d-prompt.md`, `repair-06-prompt.md`, `repair-07-prompt.md`, `repair-05-decisions.md`) | `closure-review-prompt.md`, `toolchain-versions.txt` |
| [02](agent-runs/phase-02/) | Project skeleton and build | [gate](agent-runs/phase-02/human-gate.md), [commit](agent-runs/phase-02/commit.txt), [prompt](agent-runs/phase-02/prompt.md) | 3 | 3 | none | 2 (`repair-01-prompt.md`, `repair-02-prompt.md`) | `decisions.md` |
| [03](agent-runs/phase-03/) | Contracts, configuration and dataset manifest | [gate](agent-runs/phase-03/human-gate.md), [commit](agent-runs/phase-03/commit.txt), [prompt](agent-runs/phase-03/prompt.md) | 9 | 3 | none | 2 work orders (`repair-02-prompt.md`, `repair-03-prompt.md`) and `reconciliation.md` (repair-01) | `decisions.md`, `diff-*.patch`, `logs/` |
| [04](agent-runs/phase-04/) | Raw ingestion and Hadoop MapReduce | [gate](agent-runs/phase-04/human-gate.md), [commit](agent-runs/phase-04/commit.txt), [prompt](agent-runs/phase-04/prompt.md) | 23 | 3 | 4 | 4 (`repair-01-prompt.md`, `repair-02-prompt.md` and two orchestrator notes) | `decisions.md`, `diff-*.patch`, `logs/` |
| [05](agent-runs/phase-05/) | Entity resolution and the gold-set evaluation | [gate](agent-runs/phase-05/human-gate.md), [commit](agent-runs/phase-05/commit.txt), [prompt](agent-runs/phase-05/prompt.md) | 30 | 2 | 3 | 5 (`part-a-repair-prompt.md`, `part-a-repair-02-prompt.md`, `part-b-repair-01-prompt.md` and related) | `decisions.md`, `b3-results*/`, `part-*-orchestrator-notes.md` |
| [06](agent-runs/phase-06/) | Spark analytics | [gate](agent-runs/phase-06/human-gate.md), [commit](agent-runs/phase-06/commit.txt), [prompt](agent-runs/phase-06/prompt.md) | 11 | 3 (`review-report.md`, `-repair-01.md`, `-repair-02.md`) | none (Spark's own tests are in `modules/spark`) | 2 (`repair-01-prompt.md`, `repair-02-prompt.md`) | `decisions.md`, `orchestrator-notes.md`, `r3-results/`, `r4-results/`, `w3-results/`, `diff-*.patch`, `logs/` |
| [07](agent-runs/phase-07/) | Storage layer and loader (and the README pass) | [gate](agent-runs/phase-07/human-gate.md), [commit](agent-runs/phase-07/commit.txt), [prompt](agent-runs/phase-07/prompt.md) | 21 | 8 (including the README reviews) | 1 | 1 | `decisions.md`, `orchestrator-notes.md`, `diff-*.patch` |
| [08](agent-runs/phase-08/) | Embeddings and semantic context | [gate](agent-runs/phase-08/human-gate.md), [commit](agent-runs/phase-08/commit.txt), [prompt](agent-runs/phase-08/prompt.md) | 7 | 2 | none | 1 (`repair-01-prompt.md`) | `decisions.md`, `orchestrator-notes.md`, `morning-report.md`, `overnight-prompt.md`, `fixture-frozen-w1/`, `logs/` |
| [09](agent-runs/phase-09/) | The Graph-RAG runtime | [gate](agent-runs/phase-09/human-gate.md), [commit](agent-runs/phase-09/commit.txt), [prompt](agent-runs/phase-09/prompt.md) | 19 | 1 (APPROVE after one repair round) | 4 | none by name (repair round in the `w4-r1` reports) | `decisions.md`, `final-report.md`, `evidence/`, `benchmark-frozen-w2/`, `logs/` |
| [10](agent-runs/phase-10/) | The RESTful microservices | [gate](agent-runs/phase-10/human-gate.md), [commit](agent-runs/phase-10/commit.txt), [prompt](agent-runs/phase-10/prompt.md) | 9 | 1 (two verdicts) | 1 | none by name (`agent-report-service-engineer-w4-r1.md`) | `decisions.md`, `final-report.md`, `human-run-commands.md`, `logs/` |
| [11](agent-runs/phase-11/) | Adversarial testing and the full repository review | [gate](agent-runs/phase-11/human-gate.md), [commit](agent-runs/phase-11/commit.txt), [prompt](agent-runs/phase-11/prompt.md) | 10 | 2 | 4 | 2 ([repair-01.md](agent-runs/phase-11/repair-01.md), [repair-02.md](agent-runs/phase-11/repair-02.md)) | `coverage-map.md`, `decisions.md`, `final-report.md` |
| [12](agent-runs/phase-12/) | AWS infrastructure in Terraform | [gate](agent-runs/phase-12/human-gate.md), [commit](agent-runs/phase-12/commit.txt), [prompt](agent-runs/phase-12/prompt.md) | 5 | 2 | none | repair-01 is recorded in `decisions.md` (I-8) and `agent-report-infra-r1*.md` | `decisions.md`, `diff-infra.patch`, `diff-scripts.patch`, `logs/` |
| [13](agent-runs/phase-13/) | Reproducible build, deployment and experiment automation | [gate](agent-runs/phase-13/human-gate.md), [commit](agent-runs/phase-13/commit.txt), [prompt](agent-runs/phase-13/prompt.md) | 20 | 2 (`review-report.md`, `review-report-2.md`) | 2 | one repair round, in the `r1` agent reports and `review-report-2.md` | `decisions.md`, `final-report.md`, `diff-*.patch`, `logs/` |
| [14](agent-runs/phase-14/) | Apply and deploy through human approval | [gate](agent-runs/phase-14/human-gate.md), [commit](agent-runs/phase-14/commit.txt), [prompt](agent-runs/phase-14/prompt.md) | 68 (mostly deploy-engineer preflights and results) | 14 (named per code change, K14 to K34) | none (the human runs the checks) | none by name | `decisions.md`, `human-approvals.md`, `final-report.md`, `cost-log.md`, `runbook-2026-11-25.md`, `deployment-report-2026-11-23-course.md`, `evidence/` |
| [15](agent-runs/phase-15/) | Data pipeline and elasticity experiments | [gate](agent-runs/phase-15/human-gate.md), [commit](agent-runs/phase-15/commit.txt), [prompt](agent-runs/phase-15/prompt.md) | 57 | 11 | none | none by name | `decisions.md`, `human-approvals.md`, `final-report.md`, `cost-log.md`, `runbook-window1.md`, `runbook-window2.md`, `evidence/`, `diff-*.patch` |
| [16](agent-runs/phase-16/) | Evaluation | [gate](agent-runs/phase-16/human-gate.md), [commit](agent-runs/phase-16/commit.txt), [prompt](agent-runs/phase-16/prompt.md) | 11 | 2 | 1 | none | `final-report.md`, `orchestrator-notes.md`, `human-ratings.csv`, `human-factory-counts.csv`, `logs/` (no `decisions.md`; the decisions are in `orchestrator-notes.md`) |
| [17](agent-runs/phase-17/) | Documentation, final review and release | gate and commit: the human's, later (**[HUMAN B4: Phase 17 gate and accepted commit]**); [prompt](agent-runs/phase-17/prompt.md) | 13 (`agent-report*.md`: 10 documentation-engineer reports (a1, b1a to b1d, b1-fill, b1-final, b2, b4, repair-01), 2 incident-responder reports (b0, repair-01) and 1 test-engineer report) | 3, plus 1 to come: [review-report-a.md](agent-runs/phase-17/review-report-a.md) (Part A), [review-report.md](agent-runs/phase-17/review-report.md) (Part B), [review-report-2.md](agent-runs/phase-17/review-report-2.md) (the re-review, REQUEST_CHANGES); `review-report-3.md` (the check of the erratum) comes later | 1: [agent-report-test-engineer-b3t.md](agent-runs/phase-17/agent-report-test-engineer-b3t.md) (the clean-checkout run) | 3: [agent-report-documentation-engineer-repair-01.md](agent-runs/phase-17/agent-report-documentation-engineer-repair-01.md), [agent-report-incident-responder-repair-01.md](agent-runs/phase-17/agent-report-incident-responder-repair-01.md) and the P17-H9 erratum run (its report is saved by the orchestrator) | [orchestrator-notes.md](agent-runs/phase-17/orchestrator-notes.md), [final-report.md](agent-runs/phase-17/final-report.md), [billed-totals.md](agent-runs/phase-17/billed-totals.md), [service-limits-sources.md](agent-runs/phase-17/service-limits-sources.md), `logs/` (`replay/`, `cleanup/`, [cleanup-rehearsal.log](agent-runs/phase-17/logs/cleanup-rehearsal.log), [cleanup-final.log](agent-runs/phase-17/logs/cleanup-final.log), [link-check.log](agent-runs/phase-17/logs/link-check.log), [clean-checkout-check.log](agent-runs/phase-17/logs/clean-checkout-check.log)), [evidence/p17-final/](agent-runs/phase-17/evidence/p17-final/archive-record.json); `human-gate.md` and `commit.txt` come later (the human's) |

Notes:

- The Phase 14 to 16 folders hold the human's decisions in `decisions.md` or `orchestrator-notes.md`, the approvals of
  every applied plan (`human-approvals.md`), and the archived AWS records under `evidence/` (account number
  replaced by `<account-id>` by `scripts/archive-evidence.sh`).
- The final report distinguishes agent-generated work accepted without change, repaired by another agent, manually
  edited, and human-authored (spec rule), using the human gates and the Phase 16 factory counts:
  [reports/final-report.md](../reports/final-report.md). The manual edits include the university email address in the
  README, which the human types (decision Z3), and the student's name, which documentation-engineer wrote on the human's
  instruction (decision P17-H3, recorded as Andres Popoca); the email stays apopo4@uic.edu.
- Agent-run files are the human's evidence. Documentation-engineer links them and does not edit them.
