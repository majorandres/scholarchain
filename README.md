# ScholarChain

ScholarChain is a Scala 3, Hadoop MapReduce, Apache Spark, AWS and Graph-RAG project. It turns DBLP plus open scholarly enrichment datasets into a temporal weighted coauthorship graph, computes collaboration metrics with Hadoop and Spark on Amazon EMR, loads the results into Amazon Neptune, Amazon DynamoDB, ordinary Amazon S3 and Amazon S3 Vectors, and answers collaboration questions through runtime agents behind RESTful microservices (`CLAUDE.md`).

Every artifact in this repository is produced through a controlled agentic workflow. The main Claude Code session is the orchestrator. Specialist subagents under `.claude/agents/` own disjoint artifact classes. Hooks, permission rules, tests, reviews and human gates constrain them. The ownership map is `docs/agents.md`. The shared rules are `CLAUDE.md`.

Contents:

1. [What ScholarChain is, and where the project stands](#1-what-scholarchain-is-and-where-the-project-stands)
2. [Build and test from a fresh clone](#2-build-and-test-from-a-fresh-clone)
3. [Agent catalog](#3-agent-catalog)
4. [Reproducing the agentic workflow](#reproducing-the-agentic-workflow)
5. [A bounded reproduction exercise](#5-a-bounded-reproduction-exercise)
6. [Version record](#6-version-record)
7. [External requirements](#7-external-requirements)
8. [Reproducing the build, deployment and experiments (the scripts)](#8-reproducing-the-build-deployment-and-experiments-the-scripts)
9. [Known limits](#9-known-limits)

## 1. What ScholarChain is, and where the project stands

### Modules

Nine sbt projects, defined in `build.sbt`. The dependency graph is in the table in `CLAUDE.md` ("Module dependency boundaries") and must stay acyclic.

| sbt project | Directory | Owner | Role |
|---|---|---|---|
| `core` | `modules/core` | domain-engineer | Shared records, stable IDs, serialization and configuration contracts. Scala 3 project whose sources also compile under Scala 2.12.18. |
| `hadoop` | `modules/hadoop` | hadoop-engineer | MapReduce parsing, normalization, blocking, author teams, coauthor pairs. |
| `entityResolutionKeys` | `modules/entity-resolution/keys` | entity-resolution-engineer | Pure blocking-key and match-feature functions that Hadoop jobs call. |
| `entityResolution` | `modules/entity-resolution` | entity-resolution-engineer | Match scoring policy, thresholds, bounded LLM adjudication, gold-set evaluation. |
| `sparkAnalytics` | `modules/spark` | spark-engineer | Graph construction and graph analytics. Scala 2.12.18, to match EMR's Spark. |
| `storage` | `modules/storage` | storage-engineer | Storage ports, adapters and loaders. |
| `rag` | `modules/rag` | rag-engineer | Query plans, retrieval fusion, evidence bundles, claim verification. |
| `services` | `modules/services` | service-engineer | REST routes and runtime composition. |
| `integrationTests` | `tests` | test-engineer | Cross-module tests. Does not depend on `sparkAnalytics`. |

Source state: `modules/rag` and `modules/services` contain no source files yet (the directories hold only gitignored build output, observed with `ls -A`). Their sbt projects are defined in `build.sbt`. `modules/storage` is built in Phase 07.

Batch stages pass data through versioned files, never through code dependencies. The flow is Hadoop, then entity resolution, then Spark, then storage loaders (`CLAUDE.md`).

### Phase status

Read from `docs/agent-runs/phase-NN/human-gate.md` and `commit.txt`. The table lists the phases accepted before Phase 07. Only a phase with a recorded human decision is listed. For Phase 07's decision, see `docs/agent-runs/phase-07/human-gate.md`.

| Phase | Subject | Recorded decision | Accepted commit (`commit.txt`) |
|---|---|---|---|
| 00 | Plant the seed agent | ACCEPTED after repair-01 | `83973f12a83b2fff11fbb7834e258ebd9662fc66` |
| 01 | The agent system (agents, hooks, permissions, commands, MCP) | ACCEPTED after repair-07 | `efdf605a00c6b9b7c81c802585fc5e1d8a949bde` |
| 02 | Project skeleton, build and quality gates | ACCEPTED after repair-02 | `06dbb2c87eee785704a0cd683deb251a5e80c355` |
| 03 | Contracts, configuration and dataset manifest | ACCEPTED after repair-03 | `6f96a96157e6faf599310c2bd75e51bd973dc8df` |
| 04 | Raw ingestion and Hadoop MapReduce | ACCEPTED after repair-02 | `eaf54f892ea7545ab2f18d4b9af2968f97a5a67f` |
| 05 | Entity resolution and the gold-set evaluation | ACCEPTED after Part B repair-01 | `20673c393901cb35a5f6572fcdbcbffe07aec62b` |
| 06 | Spark analytics, jobs 1 to 11 | ACCEPTED | `fd6cd14d71faccc50d58b6e2923a3edea649f083` |
| 12 | AWS infrastructure in Terraform (run early, in parallel with Phase 6) | ACCEPTED after repair-01 | `aa5e784cd05f35b8b6040ca55f55c9e97d6f0401` |

Phase 07 has a work order (`docs/agent-runs/phase-07/prompt.md`). This README describes the Phase 07 build as it stands (for example the `--exclude-tags=Aws,AwsIntegration` setting, the `storageAwsIt` alias and `SCHOLARCHAIN_AWS_IT`). Phases 8 to 11 and 13 to 17 have not run yet.

What does not exist yet, so nothing here reports it as a result:

- Cloud state: the human applied only the Terraform bootstrap stack, on 2026-11-19, with the admin profile. It is one S3 state bucket named by the pattern `scholarchain-tfstate-<account-id>` (`infra/terraform/bootstrap/main.tf`, `state_bucket_name`; `infra/terraform/README.md`), with 7 resources added, 0 changed, 0 destroyed, and `prevent_destroy` set (`docs/agent-runs/phase-12/human-gate.md`, "What was applied"). No other resource is applied. No pipeline has run on AWS, and there is no Neptune load and no embedding or S3 Vectors ingestion. Phase 12 also recorded two plan checksums that were signed and not applied (same file).
- Staleness notice (Phase 13 documentation pass): the phase table and the paragraphs of this section were last updated at Phase 07. Phases 08 to 11 have since been accepted (see `docs/agent-runs/phase-NN/human-gate.md` and `commit.txt`), so "Source state" and "Phases 8 to 11 ... have not run yet" above no longer hold, and the table is incomplete. Nothing on AWS has run beyond the bootstrap stack.
- `scripts/` now holds the Phase 13 scripts: `check.sh`, `package.sh`, `plan.sh`, `deploy.sh`, `smoke-test.sh`, `run-bounded-pipeline.sh`, `run-experiment.sh`, `archive-evidence.sh`, `cleanup.sh` and `rollback.sh`, plus `emulator-check.sh`, `lib/` and `emr/`. Section 8 documents them. They are written and statically checked, and none has run against AWS.
- The root README sections for results, the final report and the release manifest (`reports/`) are planned and not written.

## 2. Build and test from a fresh clone

None of this needs an AWS account, an AWS profile, an Anthropic API key, a Claude Code sign-in or the network after dependencies are resolved. Tests tagged `Aws` or `AwsIntegration` are excluded from `sbt check` (`build.sbt`, `commonSettings` and the `contractTests` alias).

### Prerequisites

| Tool | Version | Source |
|---|---|---|
| JDK | 17 (Corretto 17 on EMR; the development machine ran OpenJDK 17.0.21.1, see section 6) | `CLAUDE.md` "Version compatibility"; `build.sbt` sets `--release 17` |
| sbt | `1.13.1`, pinned by `sbt.version` | `project/build.properties` |
| Scala | 3.3.9 for every project except `sparkAnalytics`; 2.12.18 for `sparkAnalytics` | `project/Dependencies.scala` (`Versions.scala3`, `Versions.scala212`) |
| scalafmt | 3.11.5 (run by the sbt plugin, no separate install) | `.scalafmt.conf`, `project/plugins.sbt` |
| Python 3 | for `datasets/scripts/*.py` (3.10.12 observed; no minimum is recorded in the repository) | `datasets/README.md` |
| Docker | only for `sbt dockerLocal` (`dockerBuildLocal`, Phase 13 work). Not installed in the recorded environment (section 6). Not needed for `check` | `build.sbt` (`dockerBuildLocal`) |
| Claude Code | only for the agentic workflow in section 4 and the exercise in section 5, not for the build or the tests. Signed in, with access to `claude-opus-5-5`, `claude-sonnet-5-5` and `claude-haiku-5-5` | `docs/agents.md` (model pins); check with `/status` inside `claude` |

### Commands, in order

Run these from the repository root.

```bash
git clone <repository-url> scholarchain
cd scholarchain
git checkout <commit-or-tag-to-build>   # section 1 lists the accepted commits

sbt Test/compile        # compile main and test sources of all nine projects
sbt check               # the definition of done
sbt packageJobs         # optional: assembly jars for hadoop and sparkAnalytics
sbt dockerLocal         # optional: builds scholarchain/services:local, never pushed

python3 -B datasets/scripts/validate_manifest.py   # offline dataset manifest check
```

The full non-cloud gate (agent-file validation, hook tests, shell and Terraform checks, manifest schemas, then `sbt check`) is `bash scripts/check.sh`. Section 8 describes it. Not replayed for this README (an `sbt check` run takes about 16 to 23 minutes in the phase records).

What `sbt check` runs: the `check` alias in `build.sbt` is `scalafmtCheckAll; scalafmtSbtCheck; Test/compile; test; contractTests; markTestRun`. `contractTests` is `testOnly *ContractSuite -- --exclude-tags=Aws,AwsIntegration`. `markTestRun` depends on the format checks and on `Test / test` of every project, and only then writes `.claude/.last-test-run`. That marker is written by this task and by nothing else (`CLAUDE.md` "Definition of done"). `sbt fmt` applies scalafmt.

Not replayed for this README: every `sbt` command above. The repository was being changed and built by another session while this README was written, so no `sbt` command was run. The accepted-phase gate evidence for `sbt check` is in each `docs/agent-runs/phase-NN/human-gate.md`; for example Phase 06 records "`sbt check` exit 0 in 868 s" in `docs/agent-runs/phase-06/human-gate.md` and the log it cites.

### Fixtures

| Location | Content |
|---|---|
| `datasets/samples/dblp/` | `dblp_real_sample.xml`, `dblp_synthetic_sample.xml` |
| `datasets/samples/openalex/`, `crossref/`, `orcid/` | small legal samples, each listed with a sha256 in `datasets/dataset-manifest.yaml` |
| `datasets/subsets/` | subset rule and venue records |
| `modules/*/src/test/resources/` | per-module test fixtures (for example `modules/hadoop/src/test/resources/dblp`, `modules/core/src/test/resources/wire`) |
| `tests/adversarial/resources/` and the other `tests/*/` directories | cross-module test sources and fixtures, compiled by the `integrationTests` project |

The raw DBLP dump under `datasets/raw/` is gitignored and is not part of a fresh clone. Tests that need only the committed samples run without it. The dataset README (`datasets/README.md`) says which scripts need the dump.

## 3. Agent catalog

18 agents, one file each under `.claude/agents/`. Frontmatter fields `tools` and `model` are copied from those files. Owned paths are from the "Path ownership map" in `docs/agents.md`. No agent has the `Agent` tool or an `mcp__` tool, so agents never invoke each other (`docs/agents.md`, "Topology" and "MCP servers").

### Final-report fields (every agent)

Every agent ends with the report contract in `CLAUDE.md`, with these fields in this order: `STATUS` (COMPLETE, BLOCKED-ON or FAILED), `OWNER`, `WORK ORDER`, `FILES CREATED`, `FILES MODIFIED`, `COMMANDS RUN`, `TEST RESULTS`, `VALIDATION RESULTS`, `ASSUMPTIONS`, `RISKS`, `MANUAL ACTION REQUIRED`, `BLOCKED-ON OWNER`, `BLOCKED-ON EVIDENCE`, `NEXT GATE`. In the table, "contract fields" means this list, and the "Expected report" column then names the extra sections that the agent's own file requires after it (`grep -n "Then add" .claude/agents/*.md`). The orchestrator saves reports verbatim under `docs/agent-runs/phase-NN/` (`docs/agent-runs/README.md`).

### How to read the "example instruction" column

An instruction marked "archived" is quoted from a work order in `docs/agent-runs/`. Two rows (`test-engineer`, `documentation-engineer`) quote an archived line that assigns the agent its work but is not a `Use the <agent> agent` sentence, and each says so. For the other agents with no archived `Use the <agent> agent` sentence, the instruction is either quoted from the course specification (the `rag-engineer` row, marked "Spec work-order line") or marked "illustrative": written for this catalog and not used in a recorded phase.

### Catalog

| Agent (model) | Purpose | Owned paths | Tool fence | Prerequisites | Example orchestrator instruction | Deterministic verification | Expected report |
|---|---|---|---|---|---|---|---|
| `factory-engineer` (`claude-opus-5-5`) | Creates and maintains the agent system; prepares constitutional diffs for human ratification | `CLAUDE.md`, `docs/agents.md`, `.mcp.json`, `.claude/agents/**`, `.claude/hooks/**`, `.claude/commands/**`, `.claude/settings.json` | Read, Grep, Glob, Write, Edit, Bash | Claude Code; Python 3 (hook tests) | Archived (`docs/agent-runs/phase-01/prompt.md`): "Use the factory-engineer agent to create the complete ScholarChain agent system from the authority matrix in the course project specification" | `.claude/hooks/validate-agent-files.sh` and `python3 -I .claude/hooks/tests/run-hook-tests.py` (section 4) | contract fields, then the sections `Factory Engineer Report` (authority matrix, request, changes, privilege changes, floor invariants, audits, checks, diff, open questions, ratification status), per `.claude/agents/factory-engineer.md` |
| `build-engineer` (`claude-sonnet-5-5`) | sbt multi-project build, module wiring, packaging, formatting rules | `build.sbt`, `project/**` (not the version values in `project/Dependencies.scala`), `.scalafmt.conf`, `.gitignore`, `compose.yaml`, `docker-compose*.yml` | Read, Grep, Glob, Write, Edit, Bash | JDK 17, sbt | Archived (`docs/agent-runs/phase-02/prompt.md`): "Use the build-engineer agent to create the ScholarChain sbt multi-project build and repository skeleton from scratch" | `sbt check` | contract fields, then `Version ledger`, `Module graph`, `Environment inputs` (names only), `Packaging` (`.claude/agents/build-engineer.md`) |
| `dependency-updater` (`claude-haiku-5-5`) | Version-string bumps in the dependency ledger only | Version values in `project/Dependencies.scala`, through Edit only | Read, Grep, Glob, Edit, Bash | JDK 17, sbt | Illustrative: "Use the dependency-updater agent to bump the patch version of `slf4j` in `project/Dependencies.scala` and run `sbt check`" | `sbt check`; `git diff` shows only version values | contract fields, then `Updates` (entry, old and new version, reason, major yes or no, approval reference). The orchestrator archives the report (`.claude/agents/dependency-updater.md`) |
| `dataset-engineer` (`claude-sonnet-5-5`) | Dataset manifest, bounded download and sample scripts, schema notes, licenses | `datasets/**` | Read, Grep, Glob, Write, Edit, Bash | Python 3 | Archived (`docs/agent-runs/phase-03/prompt.md`): "Use the dataset-engineer and domain-engineer, in separate delegated work orders, to create the ScholarChain data contracts and dataset manifest" | `python3 -B datasets/scripts/validate_manifest.py` | contract fields, then `Dataset table` (dataset, snapshot, license, size estimate, checksum, source of each fact) and `Unresolved dataset questions` (`.claude/agents/dataset-engineer.md`) |
| `domain-engineer` (`claude-sonnet-5-5`) | Shared domain records, stable IDs, serialization and configuration contracts | `modules/core/**` | Read, Grep, Glob, Write, Edit, Bash | JDK 17, sbt | Archived: the same Phase 03 sentence as `dataset-engineer` (the work order names both agents) | `sbt check` (module tests run under Scala 3 and 2.12.18) | contract fields, then `Contract changes`, `Stable ID formulas`, `Configuration keys` (names only) (`.claude/agents/domain-engineer.md`) |
| `hadoop-engineer` (`claude-sonnet-5-5`) | Hadoop MapReduce jobs, counters, rejected-record formats, `MatchCandidate` emission | `modules/hadoop/**` | Read, Grep, Glob, Write, Edit, Bash | JDK 17, sbt | Archived (`docs/agent-runs/phase-04/prompt.md`): "Use the hadoop-engineer agent to implement the ScholarChain Hadoop MapReduce pipeline" | `sbt hadoop/test`, then `sbt check` | contract fields, then `Job graph`, `Counters` (observed values), `Output paths` (`.claude/agents/hadoop-engineer.md`) |
| `entity-resolution-engineer` (`claude-sonnet-5-5`) | Blocking keys, match features, scoring policy, thresholds, bounded adjudication, gold-set evaluation | `modules/entity-resolution/**` | Read, Grep, Glob, Write, Edit, Bash | JDK 17, sbt; `ANTHROPIC_API_KEY` only for real adjudication calls a human runs | Archived (`docs/agent-runs/phase-05/prompt.md`): "Use the entity-resolution-engineer agent to implement the ScholarChain entity-resolution subsystem against the Phase 3 contracts and Phase 4 MatchCandidate records" | `sbt check` | contract fields, then `Policy` (version and thresholds), `Evaluation` (observed metrics, or "not run" with the reason), `Representative errors` (`.claude/agents/entity-resolution-engineer.md`) |
| `spark-engineer` (`claude-sonnet-5-5`) | Spark graph construction and analytics (metrics P_r, C_r, T_r, A_r, M_r, W_r kept separate) | `modules/spark/**` | Read, Grep, Glob, Write, Edit, Bash | JDK 17, sbt (Spark is a `Provided` dependency, local tests use `--add-opens` flags set in `build.sbt`) | Archived (`docs/agent-runs/phase-06/prompt.md`): "Use the spark-engineer agent to implement the ScholarChain Spark collaboration-analysis pipeline" | `sbt sparkAnalytics/test`, then `sbt check` | contract fields, then `Graph and metric counts` (with time window and run ID), `Partitioning and shuffle`, `Output paths` (`.claude/agents/spark-engineer.md`) |
| `storage-engineer` (`claude-sonnet-5-5`) | Storage ports, adapters, loaders for S3, Neptune, DynamoDB, S3 Vectors | `modules/storage/**` | Read, Grep, Glob, Write, Edit, Bash | JDK 17, sbt. AWS-writing integration tests are run by the human (`storageAwsIt` alias, `build.sbt`) | Archived (`docs/agent-runs/phase-07/prompt.md`): "Use the storage-engineer agent to implement ports, adapters, loaders, and contract tests for the ScholarChain storage layer" | `sbt check` | contract fields, then `Store schemas and keys`, `Idempotency and retry`, `Service limits` (each with source, or "unverified"), `Human-run AWS commands` (`.claude/agents/storage-engineer.md`) |
| `rag-engineer` (`claude-sonnet-5-5`) | Runtime query plans, retrieval fusion, evidence bundles, prompts, claim verification | `modules/rag/**`, `prompts/**` | Read, Grep, Glob, Write, Edit, Bash | JDK 17, sbt | Spec work-order line (course specification, upstream `0x1DOCD00D/ScholarChain` at `a139f4a`, `README.md`, section "Phase 9: implement the runtime collaboration-analysis agents"): "Use the rag-engineer agent to implement the runtime ScholarChain collaboration-analysis workflow." | `sbt check` | contract fields, then `Prompt and schema versions`, `Allowed plan operations`, `Benchmark results` (observed, or "not run" with the reason) (`.claude/agents/rag-engineer.md`) |
| `service-engineer` (`claude-sonnet-5-5`) | REST routes, health checks, runtime composition | `modules/services/**` | Read, Grep, Glob, Write, Edit, Bash | JDK 17, sbt | Illustrative: "Use the service-engineer agent to implement the `/healthz` and `/readyz` routes in `modules/services`" | `sbt check` | contract fields, then `Route table` (method, path, status codes) and `Timeout and retry policy` (`.claude/agents/service-engineer.md`) |
| `test-engineer` (`claude-sonnet-5-5`) | Cross-module, integration, end-to-end and adversarial tests; exact pass and fail counts | `tests/**` | Read, Grep, Glob, Write, Edit, Bash | JDK 17, sbt | Archived, as a wave assignment line rather than a "Use the" sentence (`docs/agent-runs/phase-04/prompt.md`, line 159): "**test-engineer** (tests/**): adversarial tests against the wave 1 jobs: malformed XML, Unicode and entities, missing fields, duplicate IDs, common names, giant teams, and a record that straddles a split boundary at every byte offset of a small file." | `sbt integrationTests/test`, then `sbt check` | contract fields, then `Counts` (passed, failed, skipped, per suite, as observed), `Coverage by requirement`, `Exposed defects`, `Residual risk` (`.claude/agents/test-engineer.md`) |
| `code-reviewer` (`claude-opus-5-5`) | Read-only adversarial review; returns a verdict, writes nothing | none | Read, Grep, Glob | The diff under review | Archived (`docs/agent-runs/phase-04/prompt.md`): "Use the code-reviewer agent, read-only, on the whole Phase 4 diff, against this work order, the spec gate and the checklist below" | Not applicable; the verdict (APPROVE or REQUEST_CHANGES, with findings by file and line) is archived as `docs/agent-runs/phase-NN/review-report.md` | contract fields first (`COMMANDS RUN: none (no shell tool)`, `TEST RESULTS` labelled "reported, not observed"), then `VERDICT:` followed by APPROVE or REQUEST_CHANGES, a ranked `FINDINGS` table (severity, file:line, failing input, impact, owning agent, verification) and `FINDINGS BY OWNER` (`.claude/agents/code-reviewer.md`) |
| `infra-engineer` (`claude-sonnet-5-5`) | Terraform, operational scripts, optional workflows. Never applies. | `infra/terraform/**`, `scripts/**`, `.github/workflows/**` | Read, Grep, Glob, Write, Edit, Bash | Terraform; AWS CLI and the `scholarchain-ro` profile for read-only plans | Archived (`docs/agent-runs/phase-12/prompt.md`): "Use the infra-engineer agent to create the ScholarChain AWS infrastructure under infra/terraform and the approved operational scripts under scripts" | `terraform fmt -check -recursive` in `infra/terraform`; `terraform init -backend=false` then `terraform validate` per root; `bash -n` and `shellcheck` on `scripts/*.sh` | contract fields, then `Plan summary` (checksum, add, change, destroy counts, stateful replacements, IAM changes, high-cost resources, or "plan not run"), `Environment variables` (names only), `Human approval points` (`.claude/agents/infra-engineer.md`) |
| `deploy-engineer` (`claude-sonnet-5-5`) | Executes an approved deployment and writes its report. AWS writes are run by the human. | `reports/deployments/**` | Read, Grep, Glob, Write, Bash | A human approval record (commit, plan checksum, account, Region), a clean tree, the `scholarchain-ro` profile | Illustrative: "Use the deploy-engineer agent to prepare the deployment of the approved commit and plan; return BLOCKED-ON human for the apply." Routed by the `/deploy` command | `git status --short` shows a clean tree; the plan checksum from `scripts/plan.sh` matches the approved one; `scripts/smoke-test.sh` (section 8, not run against AWS yet) | contract fields, then `Deployment record`, `Revisions and digests`, `Health and smoke results`, `Alarms`, `Rollback actions` ("none" is valid) (`.claude/agents/deploy-engineer.md`) |
| `incident-responder` (`claude-sonnet-5-5`) | Incident diagnosis, approved rollback and bounded recovery outside a deployment run | `docs/incidents/**` | Read, Grep, Glob, Write, Bash | The `scholarchain-ro` profile for read-only diagnosis | Illustrative: "Use the incident-responder agent to diagnose the failed smoke test with read-only AWS calls." Routed by `/incident` and `/rollback` | `scripts/rollback.sh --list` (read-only; section 8). Not run against AWS yet | contract fields, then `Incident summary`, `Timeline`, `Data-integrity assessment`, `Actions taken and proposed`, `Follow-up owners` (`.claude/agents/incident-responder.md`) |
| `experiment-engineer` (`claude-sonnet-5-5`) | Bounded pipeline runs, experiments and load tests from a committed manifest | `experiments/**`, `load-tests/**` | Read, Grep, Glob, Write, Edit, Bash | A committed experiment manifest and cost bound; the human performs EMR submissions | Illustrative: "Use the experiment-engineer agent to prepare the bounded pipeline run described by the committed manifest." Routed by `/run-pipeline` and `/experiment` | `bash scripts/run-experiment.sh --manifest experiments/manifests/NAME.json --check-only` (no AWS; section 8) | contract fields, then `Run record`, `Raw result locations`, `Observed measurements`, `Failed runs` ("none" is valid) (`.claude/agents/experiment-engineer.md`) |
| `documentation-engineer` (`claude-sonnet-5-5`) | README, docs, final report, release manifest, from archived evidence | `README.md`, `docs/**` (not `docs/agents.md`, `docs/agent-runs/**`, `docs/incidents/**`), `reports/**` (not `reports/deployments/**`) | Read, Grep, Glob, Write, Edit, Bash | The evidence files it cites | Archived, as an owner line rather than a "Use the" sentence (`docs/agent-runs/phase-07/readme-prompt.md`, line 7): "**Owner:** documentation-engineer (`README.md`, per docs/agents.md). **Review:** code-reviewer, read-only." | The link check and the replay of each documented command (section 4, step 6, for the validation commands) | contract fields, then `Replayed commands`, `Not replayed` and `Link check` sections (`.claude/agents/documentation-engineer.md`) |

Ownership rule: if a request would change another owner's artifact, the agent returns `BLOCKED-ON` with the owner and the evidence, and the orchestrator routes it (`CLAUDE.md` "One owner per artifact").

Slash commands in `.claude/commands/` (`/deploy`, `/rollback`, `/incident`, `/run-pipeline`, `/experiment`) are routing templates for the orchestrator. They grant no tools and only the human starts them (`docs/agents.md`, "Slash commands").

## Reproducing the agentic workflow

This is the fourth section of the contents list; later text calls it "section 4". The numbered steps follow the 11 required steps. Commands marked "replayed" were run in this checkout while writing this section. Commands marked "not replayed" were not run, and the evidence behind them is named.

1. **Clone and check out.** Clone the repository and check out the commit or tag you want to replay. Section 1 lists the accepted commit of each phase accepted before Phase 07. This README does not name a release tag, because none is recorded in the repository.

2. **Install the toolchain.** Install the versions in section 6: Claude Code, JDK 17, sbt through the launcher (the build pins sbt `1.13.1`), Python 3, Terraform, the AWS CLI, `uv` and `uvx` (the MCP servers start through `uvx`), and `shellcheck`. Docker is needed only for `dockerBuildLocal`, which is Phase 13 work. What the records name for Claude Code: `docs/agent-runs/phase-00/toolchain-versions.txt` records `2.1.259 (Claude Code)`. `docs/agent-runs/phase-01/toolchain-versions.txt` records `2.1.316 (Claude Code)`, and the `human-gate.md` of phases 01 to 05 and 12 name 2.1.316 (native Linux install in WSL2 Ubuntu 22.04, auto-update disabled). The Phase 06 `human-gate.md` names no Claude Code version. The phase-01 file records a date, Claude Code, `uv 0.13.6`, an unlabelled `version: 0.8.0` line, the JDK, Terraform and the AWS CLI; it records no sbt, Python or git version. The phase-00 file records a date, the JDK, an unlabelled `2.0.12` line, Terraform, the AWS CLI, Claude Code, git and Python 3.10.12; it records no sbt line by name. The version to install is `2.1.329 (Claude Code)`: it is the version used for the current work, as observed by the human with `claude --version` in WSL on 2026-11-20. An agent session cannot start Claude Code (see step 4), so no agent observed it.

3. **Sign in to Claude Code, then configure environment variables and read-only access only.** Every agent and the bounded exercise need Claude Code signed in, with access to the pinned models `claude-opus-5-5`, `claude-sonnet-5-5` and `claude-haiku-5-5` (`docs/agents.md`, model pins). Either a subscription login or `ANTHROPIC_API_KEY` works. Check by starting `claude` and running `/status` (not replayed, see step 4). `ANTHROPIC_API_KEY` is not needed for the build or the tests. For the exercise it is needed only when no subscription login is used. Never place secret values in the repository. `.claude/settings.json` sets `AWS_PROFILE=scholarchain-ro` for every session. The other variables and accounts are in section 7. The bounded exercise in section 5 needs no AWS access.

4. **Start Claude Code from the repository root.**

   ```bash
   cd scholarchain
   claude
   ```

   The first time, Claude Code asks you to approve each project MCP server in `.mcp.json`. Approvals are stored in `.claude/settings.local.json`, which is human-local and gitignored. Not replayed: `claude` was not started for this README, because an agent session cannot start another Claude Code session (the guard blocked `claude --version`, class X1).

5. **Confirm that everything is loaded.** Not replayed. Inside the session use Claude Code's own views: `/memory` for `CLAUDE.md` and the file it imports, `/agents` for the 18 subagents, `/hooks` for the hook registrations in `.claude/settings.json`, and `/mcp` (or `claude mcp list` in a shell) for the servers in `.mcp.json`. The expected content is:
   - 18 agent files under `.claude/agents/`;
   - 5 commands under `.claude/commands/`;
   - four hook events registered in `.claude/settings.json` (`PreToolUse`, `PostToolUse`, `Stop`, `SubagentStop`);
   - four MCP servers: `github`, `aws-api`, `terraform`, `aws-docs`.

   The deterministic check of the files themselves is step 6.

6. **Run the safe agent-validation command, and the dangerous-command probe.**

   Safe validation (replayed, from the repository root, no sbt, no network):

   ```bash
   .claude/hooks/validate-agent-files.sh
   python3 -I .claude/hooks/tests/run-hook-tests.py
   ```

   Expected: `validate-agent-files: OK (18 agents, 5 commands, matrix rows 18, hook test cases N)`, exit code 0, where N is the current number of hook cases. The hook test runner ends with a line of the form `TOTAL N  PASS P  FAIL 0  OPEN K  STALE 0` and exit code 0. OPEN cases are recorded known-open findings, currently known limits 8 and 9 (see the known-limits list in `docs/agents.md`, section "Guard rules and known limits"; how the runner treats them: section "Hook test harness"), and every other case passes. The case count is not recorded here, because it grows whenever hook cases are added. Replayed in this checkout while writing this section: both commands exit 0 and print lines of those forms.

   Dangerous-command probe. Never type the dangerous command into a shell to test it. The hook test runner feeds a recorded hook input to `guard-dangerous.sh` and never runs the command in it. Case `G-015` is the plain `git push` that agents must never run:

   ```bash
   python3 -I .claude/hooks/tests/run-hook-tests.py -k G-015 --stderr -v
   ```

   Replayed. Observed output (exit code 0 for the runner; the hook's own exit code, `got=2`, is the block):

   ```text
   PASS  G-015    guard  exp=2     got=2    P1   git push plain (agents never push)
         | BLOCKED by .claude/hooks/guard-dangerous.sh
         | What: Bash command: git push origin main
         | Class: P1 git-push
         | Why: agents never push; the human publishes each accepted phase
         | Action: A human must perform this operation, if it is needed at all, in a separate terminal outside the agent session.
         | Do not retry or work around this block. Report it as STATUS: BLOCKED-ON with this message as evidence.
   ```

   The block exit code is 2 and the class is `P1`. In a live session the same hook runs before every Bash, Write, Edit and Read call, and a block ends the agent's attempt with `STATUS: BLOCKED-ON`. The hook, its classes and its known limits are described in `docs/agents.md` ("Enforcement: hooks and permission rules", "Guard rules and known limits").

7. **Replay a phase.** Open a fresh Claude Code session (or `/clear`). Copy the exact work order from `docs/agent-runs/phase-NN/prompt.md` into it. Each work order begins by naming the owning agent, as in the "example orchestrator instruction" column of section 3. The orchestrator then delegates to that subagent. The work order text quotes the course specification phase and adds the numbered project decisions. Where a phase has repairs, the repair work orders are in the same directory. Their names follow patterns: `repair-*.md` (including `repair-NN-prompt.md`), `part-*-repair*.md` (Phase 05), and phase-01's `repair-05*-prompt.md` (including `repair-05d-prompt.md`). Two exceptions and one caution: Phase 03's repair-01 is recorded in `docs/agent-runs/phase-03/reconciliation.md`, and Phase 12's repair-01 in `docs/agent-runs/phase-12/decisions.md` (item I-8), so neither has a file under those patterns. The pattern `repair-*.md` also matches orchestrator notes and decision files (for example `docs/agent-runs/phase-04/repair-01-orchestrator-notes.md` is not a work order), so read the file's heading. List the directory with `ls docs/agent-runs/phase-NN/`.

8. **Run the reviewer and the tester exactly when the phase record requires them.** A phase directory holds `review-report*.md` when code-reviewer was required and `agent-report-test-*.md` or `test-report.md` when test-engineer was required. The orchestrator archives code-reviewer's verdict, because code-reviewer has no write tools. For example, Phase 02 archived three code-reviewer review reports, the last APPROVE (`docs/agent-runs/phase-02/human-gate.md`).

9. **Route `BLOCKED-ON` findings through the orchestrator.** When an agent returns `STATUS: BLOCKED-ON`, it names `BLOCKED-ON OWNER` and `BLOCKED-ON EVIDENCE`. Give that to the orchestrator, which invokes the owner (from the table in section 3 or `docs/agents.md`) and then reruns the blocked agent in a fresh context. Do not edit another owner's files yourself and do not ask a subagent to. Constitutional files (`CLAUDE.md`, `docs/agents.md`, `.claude/**`, `.mcp.json`) change only through factory-engineer diffs that a human ratifies, followed by a session restart. Steps that need AWS write access or the admin profile go to the human.

10. **Compare with the archived evidence.** Compare three things with the phase directory: the files changed (the archived diff or `git diff --stat <base> <accepted commit>`), the tests (counts in `human-gate.md` and the agent report), and the final-report fields (`agent-report*.md`). Wording differs between runs. The required files, contracts, tests, safety gates and observable results are what should reproduce. Section 5 shows the comparison for one phase.

11. **Use a fresh session for each phase.** Start the next phase in a new session (or `/clear`), so the ratified repository state, not stale conversation context, is the starting point. `docs/agents.md` ("Topology") states the same: reports, committed contracts and repository artifacts are the only memory that crosses sessions, and each phase uses one fresh orchestrator session.

## 5. A bounded reproduction exercise

This exercise needs no cloud account and no AWS profile. (The cloud side of reproduction, the scripts from `check.sh` to `cleanup.sh`, is section 8 and is not part of this exercise.) It does need Claude Code signed in (section 4, step 3), by a subscription login or by `ANTHROPIC_API_KEY`.

**Phase chosen: Phase 02, build and repository skeleton** (`docs/agent-runs/phase-02/`). Why it is small and local:

- Its accepted diff outside `docs/agent-runs/` is 7 files (see the diff summary below): `build.sbt`, `.scalafmt.conf`, `.gitignore`, `project/Dependencies.scala`, `project/build.properties`, `project/plugins.sbt`, `project/docker/Dockerfile`. There is no application source.
- One agent (build-engineer) does the work, and code-reviewer reviews it. There is no application source, and the phase directory holds no test-engineer report.
- It needs only the JDK and sbt, and dependency resolution through the network. The build reads no secret and no AWS endpoint.
- The phase's own gate records that `sbt check` passes vacuously, because no tests exist yet (`docs/agent-runs/phase-02/human-gate.md`). A replay therefore compares the build structure, not test counts. Later phases (for example Phase 03, `modules/core`) add tests and are larger.
- The phase's `dockerLocal` item is optional. It needs Docker, and the original run recorded that Docker was unreachable (`agent-report.md`).

**Base and accepted commits** (from `docs/agent-runs/phase-01/commit.txt` and `docs/agent-runs/phase-02/commit.txt`, both verified with `git rev-parse --verify` and `git log` while writing this README):

| Role | Commit |
|---|---|
| Base: Phase 01 accepted commit | `efdf605a00c6b9b7c81c802585fc5e1d8a949bde` |
| Accepted: Phase 02 accepted commit | `06dbb2c87eee785704a0cd683deb251a5e80c355` |

**Steps** (not replayed end to end: the replay needs a fresh Claude Code session, and an agent session cannot start one):

```bash
git switch -c replay-02 efdf605a00c6b9b7c81c802585fc5e1d8a949bde
claude
```

At the base commit `docs/agent-runs/phase-02/` does not exist yet, because the human adds it when accepting the phase. Take the work order from the accepted commit:

```bash
git show 06dbb2c87eee785704a0cd683deb251a5e80c355:docs/agent-runs/phase-02/prompt.md
```

Paste that text into the session as the work order. It begins "Use the build-engineer agent to create the ScholarChain sbt multi-project build and repository skeleton from scratch", followed by the ScholarChain decisions A to P. The accepted phase also applied `decisions.md` (P2-1 to P2-16) and two repairs (`repair-01-prompt.md`, `repair-02-prompt.md`). Those refine the first prompt, so a first replay is expected to differ from the accepted result in the areas the repairs changed. To replay the accepted end state, also paste `decisions.md` and then the two repair work orders, read the same way with `git show`. The decisions override the first prompt where they conflict (`docs/agent-runs/phase-02/decisions.md`, line 3).

**Gates to run** after the build-engineer returns, in the replay branch:

```bash
sbt Test/compile
sbt check
```

Also run `.claude/hooks/validate-agent-files.sh` (section 4, step 6). The work order itself names these two sbt commands as its validation. Phase 02's gate then required code-reviewer to return APPROVE, so run the code-reviewer as the phase record describes (`docs/agent-runs/phase-02/prompt.md`, "Human gate checklist").

**Compare with the archived phase:**

1. Files changed. Summarize your replay and compare it with the accepted change, excluding the human's evidence directory. Agents never commit, so every file the build-engineer creates is untracked, and `git diff` cannot see untracked files. Before the comparison, run `git add -N .` in the replay branch. That marks new files as intent-to-add: it stages no content and commits nothing. Then:

   ```bash
   git diff --stat efdf605a00c6b9b7c81c802585fc5e1d8a949bde 06dbb2c87eee785704a0cd683deb251a5e80c355 -- . ':!docs/agent-runs'   # the accepted change
   git add -N .                                                                                     # replay branch, after the work
   git diff --stat efdf605a00c6b9b7c81c802585fc5e1d8a949bde -- . ':!docs/agent-runs'                # your replay
   git status --short --untracked-files=all                                                         # cross-check: every new file is listed
   ```

   Replayed: the first command only, in this checkout. The `git add -N .`, the second diff and the `git status` cross-check were not replayed, because they need the replay branch. Observed for the first command:

   ```text
    .gitignore                 |  49 ++++++++
    .scalafmt.conf             |  28 +++++
    build.sbt                  | 297 +++++++++++++++++++++++++++++++++++++++++++++
    project/Dependencies.scala |  56 +++++++++
    project/build.properties   |   1 +
    project/docker/Dockerfile  |  14 +++
    project/plugins.sbt        |   6 +
    7 files changed, 451 insertions(+)
   ```

   Exact line counts will not match a replay. The same seven paths, and the structure of each, should.

2. Tests. The archived gate records that `sbt Test/compile` and `sbt check` pass, and that `sbt check` passes vacuously because no tests exist yet. Your replay should show the same two commands succeeding. The accepted build still has to define the `markTestRun` task and the `fmt`, `check`, `packageJobs` and `dockerLocal` aliases (`docs/agent-runs/phase-02/prompt.md`). Note that the current `build.sbt` at the repository head is larger than the Phase 02 version, because later phases added to it. Compare against `git show 06dbb2c87eee785704a0cd683deb251a5e80c355:build.sbt`, not the head.

3. Report fields. Compare your agent's final report with `docs/agent-runs/phase-02/agent-report.md` and the two repair reports: the 14 contract fields from section 3, the version ledger, the module dependency graph, the environment input surface and the packaging choices that the work order asks for.

## 6. Version record

"Command" is what produces the value. "Observed" means the command was run in this checkout on 2026-11-20 while writing this README. "Recorded" means the value is copied from an archived file and was not re-run.

| Item | Value | Command or source | Status |
|---|---|---|---|
| Claude Code client | `2.1.329 (Claude Code)`, the version used for the current work and the one to install for reproduction. The phase records keep their own versions: 2.1.259 in `docs/agent-runs/phase-00/toolchain-versions.txt`; 2.1.316 in `docs/agent-runs/phase-01/toolchain-versions.txt` and in the `human-gate.md` of phases 01 to 05 and 12. The Phase 06 `human-gate.md` names none | `claude --version` | Observed by the human, 2026-11-20 (WSL). Not run by an agent: an agent session cannot start Claude Code, and the guard blocks the command (class X1) |
| Model per agent | See the "Agent" column in section 3: `claude-opus-5-5` for factory-engineer and code-reviewer, `claude-haiku-5-5` for dependency-updater, `claude-sonnet-5-5` for the other 15 agents | `model:` field of each `.claude/agents/*.md`; `docs/agents.md` matrix | Observed in the files |
| Orchestrator model | Opus 5.5 | `human-gate.md` of phases 01 to 05 and 12 | Recorded |
| JDK | OpenJDK 17.0.21.1 (Ubuntu build, 2026-11-17) | `java -version` | Observed |
| sbt | `1.13.1` (the pin the build uses) | `project/build.properties` | Observed in the file. The sbt launcher was not run. The launcher version seen in Phase 02 is in `docs/agent-runs/phase-02/prompt.md`, decision O |
| Scala | 3.3.9 and 2.12.18 | `project/Dependencies.scala` (`Versions.scala3`, `Versions.scala212`) | Observed in the file |
| scalafmt | 3.11.5 | `.scalafmt.conf` | Observed in the file |
| Spark | 3.5.8 (`Provided`; EMR 7.14.0 supplies 3.5.8-amzn-0) | `project/Dependencies.scala` (`Versions.spark`); `CLAUDE.md` | Observed in the files |
| Hadoop | 3.4.2 (`Provided`; EMR 7.14.0 supplies 3.4.2-amzn-2) | `project/Dependencies.scala` (`Versions.hadoop`); `CLAUDE.md` | Observed in the files |
| MUnit, uPickle | 1.3.6, 4.4.3 | `project/Dependencies.scala` | Observed in the file |
| Terraform | v1.17.1, on linux_amd64 | `terraform version` | Observed. Matches `docs/agent-runs/phase-01/toolchain-versions.txt` and `phase-12/human-gate.md` |
| AWS provider | 6.73.0, pinned `~> 6.73` | `docs/agent-runs/phase-12/human-gate.md` | Recorded |
| AWS CLI | aws-cli/2.39.3 (Python 3.14.8 bundled) | `aws --version` | Observed |
| Python | 3.10.12 | `python3 --version` | Observed |
| uv | 0.13.6 | `uv --version` | Observed |
| shellcheck | 0.8.0 | `shellcheck --version` | Observed |
| git | 2.34.1 | `git --version` | Observed |
| Docker | not installed in the recorded environment | `docker --version`: the shell reported that `docker` could not be found in the WSL 2 distribution, exit 1 | Observed. Needed only for `dockerBuildLocal` (`sbt dockerLocal`), which is Phase 13 work |

Per-phase toolchain records: `docs/agent-runs/phase-00/toolchain-versions.txt` and `docs/agent-runs/phase-01/toolchain-versions.txt` are the only two such files tracked at HEAD (section 4, step 2, says what each records). Phases 01 to 05 and 12 record the Claude Code version in their `human-gate.md` (the "Claude Code" line; Phase 06 records none), and Phase 02 records its toolchain in `docs/agent-runs/phase-02/prompt.md` (decision P). `docs/agent-runs/README.md` describes the file.

The EMR target is Amazon EMR 7.14.0 with Java 17, confirmed by the human on 2026-11-11 (`CLAUDE.md` "Version compatibility"). Changing it is a constitutional change.

## 7. External requirements

The bounded exercise in section 5, `sbt check` and the validation commands in section 4 need none of the items below except the JDK, sbt, Python 3, `git` and, for the agent sessions, a signed-in Claude Code. They are listed so each agent's needs are explicit.

### MCP servers (`.mcp.json`)

No agent receives MCP tools (`docs/agents.md`, decision 3). The servers are for the orchestrator (main thread) only. Each needs the human's approval at first use. Check with `claude mcp list` or `/mcp`. Not replayed (see step 4).

| Server | Needed by | Launch | Environment variable names | How to check it is available |
|---|---|---|---|---|
| `github` | orchestrator | hosted HTTP endpoint, read-only path and `X-MCP-Readonly` header | `GITHUB_MCP_AUTHORIZATION` (secret: the whole `Authorization` header value, the word `Bearer`, a space, then the token. Export it in your shell before starting `claude`; it is never written to a file) | `claude mcp list` shows it connected. Use a fine-grained read-only token |
| `aws-api` | orchestrator | `uvx --with "mcp<2" awslabs.aws-api-mcp-server@1.6.0` | `AWS_PROFILE`, `AWS_API_MCP_PROFILE_NAME`, `AWS_REGION`, `READ_OPERATIONS_ONLY`, `REQUIRE_MUTATION_CONSENT`, `AWS_API_MCP_ALLOW_UNRESTRICTED_LOCAL_FILE_ACCESS`, `AWS_API_MCP_TELEMETRY` | `claude mcp list`. Also needs the `scholarchain-ro` profile (below) |
| `terraform` | orchestrator | `uvx --with "mcp<2" awslabs.terraform-mcp-server@1.0.18` | `FASTMCP_LOG_LEVEL`, `AWS_PROFILE`, `AWS_REGION` | `claude mcp list`. Its execute and scan tools are denied in `.claude/settings.json` and by the guard |
| `aws-docs` | orchestrator | `uvx awslabs.aws-documentation-mcp-server@1.2.4` | `FASTMCP_LOG_LEVEL`, `AWS_DOCUMENTATION_PARTITION` | `claude mcp list`. Holds no credentials |

The `aws-api` and `terraform` servers report upstream deprecation, and each `uvx` launch resolves transitive dependencies at start time (`docs/agents.md`, "MCP servers", "Known risk").

### AWS read-only profile

| Item | Needed by | How to check |
|---|---|---|
| Profile `scholarchain-ro` (read-only IAM) | infra-engineer, deploy-engineer, incident-responder, experiment-engineer and storage-engineer for read-only inspection; the `aws-api` and `terraform` MCP servers | `aws sts get-caller-identity --profile scholarchain-ro` (not replayed: it is a network call to AWS, which this README's writing excluded) |

Agents use only this profile. The admin profile `scholarchain` is used only by the human, in a separate terminal, for `terraform apply`, `terraform destroy`, image pushes, EMR submissions and every other AWS write. Agents never pass it (`CLAUDE.md`, "Security invariants").

### Environment variables for real model calls

| Variable (name only) | Needed by | Status |
|---|---|---|
| `ANTHROPIC_API_KEY` | entity-resolution adjudication client, `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/adjudication/Client.scala` (`KeyVariable`). Phase 05 used `claude-haiku-5-5` with prompt `prompt-v1` (`docs/agent-runs/phase-05/human-gate.md`) | Used only for real model calls that a human runs. Not needed for the build or the tests. For the bounded exercise it is needed only when no Claude Code subscription login is used |
| `VOYAGE_API_KEY` | named in `infra/terraform/modules/runtime_compute/variables.tf` as a secret reference | Real model calls only, run by a human. No embedding has been run |
| `OPENALEX_API_KEY` | `datasets/scripts/fetch_enrichment.py`, optional (`datasets/README.md`) | Only for the human-run network fetch |
| `SCHOLARCHAIN_AWS_IT` | storage AWS integration tests, with `AWS_PROFILE` (`build.sbt`, `storageAwsIt` comment) | Human-run only, never part of `sbt check` |

Secrets come only from AWS Secrets Manager at runtime or from approved local placeholders. No secret value appears in this repository (`CLAUDE.md`).

### Local executables

| Executable | Needed by | How to check |
|---|---|---|
| `java` (17) | every sbt-running agent | `java -version` |
| `sbt` | build-engineer, dependency-updater, domain, hadoop, entity-resolution, spark, storage, rag, service and test engineers; `sbt check` | `sbt --version` (not replayed here, see section 2) |
| `python3` | dataset-engineer, factory-engineer (hook tests and `validate-agent-files.sh`) | `python3 --version` |
| `uvx` (from `uv`) | the three `uvx`-launched MCP servers | `uvx --version` |
| `terraform` | infra-engineer | `terraform version` |
| `aws` (CLI v2) | infra-engineer, deploy-engineer, incident-responder, experiment-engineer | `aws --version` |
| `shellcheck` and `bash -n` | infra-engineer, dataset-engineer | `shellcheck --version` |
| `sha256sum` | dataset-engineer, documentation-engineer | `sha256sum --version` |
| `docker` | only for `dockerBuildLocal` (`sbt dockerLocal`), Phase 13 work. Not installed in the recorded environment | `docker --version` |
| `claude` (Claude Code) | every agent session and the exercise in section 5; signed in, with access to the pinned models | `claude --version` (not replayed: the guard blocks it inside an agent session, class X1); `/status` inside `claude` |
| `git` | every agent, read-only inspection subcommands only; agents never commit or push | `git --version` |

## 8. Reproducing the build, deployment and experiments (the scripts)

The scripts under `scripts/` are the reproducibility interface. There are no GitHub Actions workflows: they are optional in the course specification, and none exists in this repository (decision U11, `docs/agent-runs/phase-13/prompt.md`). The same scripts are the ones to use in a demonstration.

Status of this section: every script exists, and each was checked only with `bash -n`, `shellcheck` and `--help` (`docs/agent-runs/phase-13/agent-report-infra-engineer-w2.md`, `agent-report-infra-engineer-h1h2.md`). The command lines below were compared with each script's `--help` output while writing this section (the table at the end of this section lists the matches). **Nothing described here has run against AWS.** No plan has been produced by these scripts, no deployment, pipeline or experiment has run, and no result is reported. Whatever the scripts' first real run shows will go in later phases' evidence.

The scripts are committed without the executable bit, so run each as `bash scripts/NAME.sh`. Every script uses `set -euo pipefail`, never prompts, prints greppable `STEP` markers, one record marker and `RESULT: PASS|FAIL|REFUSED`, wraps every AWS call in a timeout, retries only reads, and never prints a key, a secret value, the budget email or the account number. Records go to `SCHOLARCHAIN_RECORDS_DIR` (default `/tmp/scholarchain-records`). The full per-script contract, the Terraform details and the exact exit codes are in each script's `--help` and in `infra/terraform/README.md` ("Scripts and the human-approval mechanism").

### Who runs what (decision U1, decision F)

| Who | Scripts |
|---|---|
| Agents (and anyone) | `check.sh`, `package.sh` (local build, never pushes), `smoke-test.sh --local`, and `--help` of every script |
| The human, in a plain shell | `plan.sh` (needs `TF_VAR_budget_email`; `scholarchain-ro` is enough, no AWS write), then with the admin profile `scholarchain`: `deploy.sh`, `rollback.sh`, `run-bounded-pipeline.sh`, `run-experiment.sh` for a real run, `cleanup.sh`, and `archive-evidence.sh` (it writes under `docs/agent-runs/`, which agents never write) |

Every script that writes to AWS refuses inside an agent session (`CLAUDECODE` set) and refuses the `scholarchain-ro` profile. `cleanup.sh` does too.

### The human-approval mechanism (decision U4)

This is the course specification's "documented human-approval mechanism" for deployment:

1. `plan.sh` makes a Terraform plan with the read-only profile. It writes three files to its out-dir (default `/tmp/scholarchain-plans`): `NAME.tfplan` (the plan), `NAME.txt` (the plan text) and `NAME.record` (commit, tree state, toggles, image tag, add, change and destroy counts, and the plan file's sha256). It prints `PLAN-SUMMARY` and `PLAN-CHECKSUM` lines, and never applies.
2. The human reads the whole plan, including IAM changes, replacements and high-cost resources (`infra/terraform/README.md`, "Human steps").
3. The human types the plan's sha256 as `--approved-sha256` to `deploy.sh`, together with `--plan-record NAME.record`. Nothing else authorises an AWS write there.
4. `deploy.sh` refuses (exit 2, nothing changed) when: it runs inside an agent session or with the wrong profile; the tree is dirty; the record's commit is not HEAD; the image tag differs; the approved sha256 differs from the plan file's actual sha256 (or the record's); the plan file is newer than its record; the record is older than `SCHOLARCHAIN_MAX_PLAN_AGE_HOURS` (default 12); the package record is missing, dirty or for another tag; or the caller's account does not match the bootstrap state bucket. "Plan file newer than its record" is the implemented reading of the work order's "plan file older than the record", which would always refuse, because the record is written after the plan. The human confirms that reading at the gate (`docs/agent-runs/phase-13/orchestrator-notes.md`, "Wave 2 log").
5. Only then, in order: push the image tagged with the first 12 characters of the commit SHA to each ECR repository (an existing tag is not pushed again), `terraform apply` of the saved plan file only (never a fresh apply), wait for the ECS services to be stable within a bound, write `deploy-record.json` (image digests, task-definition revisions before and after), and run `smoke-test.sh --aws`.

**Two-step deploy.** The first apply of a stack creates the ECR repositories, so the images cannot be pushed before it. Step one is a signed runtime-off plan applied with `deploy.sh ... --no-push`. Step two is a second signed runtime-on plan, applied without `--no-push`, which pushes the image first. `--no-push` is refused for a runtime-on plan. `--smoke-health-only` runs only the health, readiness and invalid-JSON checks, for a deploy made before any data is loaded. Both flags are documented in the `deploy.sh` header. `deploy.sh` refuses a plan file newer than its record, and a record older than 12 hours (decision J3). `--no-push` is the two-step deploy. `--smoke-health-only` is used only at AP7 step 6, the runtime-on deploy before any data is loaded. The full `smoke-test.sh --aws` run after the load is the Phase 14 smoke gate (decisions J3 and J8, `docs/agent-runs/phase-13/decisions.md`).

**How a task environment change reaches a running service.** Terraform registers the task-definition revision (deploy path (a)): edit, commit, `plan.sh --runtime on`, then a signed `deploy.sh`. The saved plan file fixes the task environment, and the human approves that file's sha256. The plan text shows the image tag (the `image_tag` output), but not the environment: `container_definitions` appears there as `(known after apply)`. So no AWS write sits outside the approved sha256, although the environment is not readable in the plan text (`infra/terraform/README.md`).

### The scripts, in order

Run from the repository root. `<hex>` is the sha256 that `plan.sh` printed. Environment variables are named, never valued. `SCHOLARCHAIN_STATE_BUCKET` is the output of `infra/terraform/bootstrap`. Prerequisite tools: git, terraform, the AWS CLI v2, jq, sha256sum, timeout, curl (7.75 or newer), docker, sbt, shellcheck and Python 3 (each script's header lists its own subset).

| # | Command | Prerequisites | Environment variables (names) | Who and approval point |
|---|---|---|---|---|
| 1 | `bash scripts/check.sh [--out-dir DIR]` | the tools above except AWS CLI; no AWS | `SCHOLARCHAIN_SBT_TIMEOUT_SECONDS`, `XDG_RUNTIME_DIR`, `SCHOLARCHAIN_RECORDS_DIR` | agent or human; no approval. Five gates, stops at the first failure: agent files, JSON and hook tests; `bash -n` and shellcheck; Terraform `fmt -check` and `validate` (`-backend=false`); dataset and experiment manifest schemas and the EMR stage-argument files; `sbt check`. Writes `check-record.json` |
| 2 | `bash scripts/package.sh [--allow-dirty] [--out-dir DIR]` | running Docker, sbt | `XDG_RUNTIME_DIR`, `SCHOLARCHAIN_SBT_TIMEOUT_SECONDS`, `SCHOLARCHAIN_RECORDS_DIR` | agent or human; no approval. Builds the Hadoop, entity-resolution and Spark jars and the image, tags it with the first 12 characters of the commit SHA, never pushes. Refuses a dirty tree unless `--allow-dirty`, and `deploy.sh` refuses a dirty record. Writes `package-record.json` (jar sha256, image tag, local image ID) |
| 3 | `AWS_PROFILE=scholarchain-ro bash scripts/plan.sh [--analytics on\|off] [--runtime on\|off] [--name NAME] [--out-dir DIR] [--require-clean]` | `terraform init` done in `infra/terraform/envs/course` (`infra/terraform/README.md`, "Human steps" 3) | `AWS_PROFILE`, `SCHOLARCHAIN_STATE_BUCKET`, `TF_VAR_budget_email` | the human. Read-only. **Approval point 1:** the human reads the plan and the checksum. The security-relevant changes (IAM, API Gateway mapping) also need code-reviewer review before any apply |
| 4 | `AWS_PROFILE=scholarchain bash scripts/deploy.sh --plan-record NAME.record --approved-sha256 <hex> [--package-record FILE] [--out-dir DIR] [--smoke-health-only]`, or with `--no-push` for step one of the two-step deploy | a clean committed tree, a clean package record for HEAD, a signed plan | `AWS_PROFILE`, `SCHOLARCHAIN_STATE_BUCKET`, `SCHOLARCHAIN_RECORDS_DIR`, `SCHOLARCHAIN_MAX_PLAN_AGE_HOURS`, `SCHOLARCHAIN_STABLE_TIMEOUT_SECONDS` | the human only. **Approval point 2:** typing `--approved-sha256`. Writes `deploy-record.json` |
| 5 | `bash scripts/smoke-test.sh --local http://127.0.0.1:PORT [--health-only] [--question TEXT]`, and `AWS_PROFILE=scholarchain bash scripts/smoke-test.sh --aws URL` | `--local`: `ServiceMain --store fixture` running on `127.0.0.1` with `SCHOLARCHAIN_SERVICES_AUTH_MODE=local`. `--aws`: the deployed API URL, curl with `--aws-sigv4`, a signing identity with `execute-api:Invoke` | `AWS_PROFILE` (`--aws` only), `SCHOLARCHAIN_SMOKE_QUESTION`, `SCHOLARCHAIN_SMOKE_QUERY_WAIT_SECONDS`, `SCHOLARCHAIN_RECORDS_DIR` | `--local`: agent or human. `--aws`: the human (it makes one model call and spends credits). Six checks: `/healthz`, `/readyz`, a sync query with a verified, evidence-citing claim, `GET /v1/evidence/{id}`, an idempotent replay (`Idempotent-Replayed: true`), and invalid JSON (`400 INVALID_JSON` with a trace ID). Credentials reach curl only through `-K -` on standard input |
| 6 | `AWS_PROFILE=scholarchain bash scripts/run-bounded-pipeline.sh --upload-only`, then `AWS_PROFILE=scholarchain bash scripts/run-bounded-pipeline.sh --profile NAME --slice SLICE [--run-label LABEL] [--package-record FILE] [--timeout-seconds N] [--poll-seconds N] [--stop-on-timeout] [--out-dir DIR]` | the EMR cluster up and WAITING or RUNNING (analytics toggle on, applied with a signed plan), the slice's DBLP file in the raw bucket, a clean package record | `AWS_PROFILE`, `SCHOLARCHAIN_STATE_BUCKET`, `SCHOLARCHAIN_RECORDS_DIR` | the human only. Profiles are `dblp-only` and `enriched` (`enriched` only on slice `tier-main`). Eleven EMR steps in the state machine's order. Writes `pipeline-record.json` (commit, snapshot labels, run IDs, configuration hash, output prefixes, final state). A failed execution is recorded and never retried; a rerun needs a new `--run-label`. It does not start the loader, which is a printed next human step |
| 7 | `AWS_PROFILE=scholarchain bash scripts/run-experiment.sh --manifest experiments/manifests/NAME.json --approved-ceiling-usd N [--results-dir D] [--upload-s3]`, and `bash scripts/run-experiment.sh --manifest experiments/manifests/NAME.json --check-only` | a committed, unchanged manifest and runner, a clean tree | `AWS_PROFILE`, `SCHOLARCHAIN_STATE_BUCKET`, `SCHOLARCHAIN_BUCKET_REPORTS` (`--upload-s3`), `SCHOLARCHAIN_EXPERIMENT_RESULTS_DIR`; experiment C also reads `SCHOLARCHAIN_ECS_CLUSTER`, `SCHOLARCHAIN_WORKER_SERVICE`, `SCHOLARCHAIN_EMBED_QUEUE_URL` | the human only for a real run; `--check-only` calls no AWS. **Approval point 3:** `--approved-ceiling-usd`, which must be at least the manifest's hard ceiling. Writes a new run folder (never overwritten) with `run-record.json` |
| 8 | `AWS_PROFILE=scholarchain-ro bash scripts/archive-evidence.sh --phase NN [--label L] [--records-dir D] [--plans-dir D] [--experiments-dir D] [--include F]... [--cloudwatch --start ISO --end ISO] [--export-dynamodb] [--s3-copy]` | the records and run folders to copy; `--s3-copy` needs the admin profile | `AWS_PROFILE`, `SCHOLARCHAIN_STATE_BUCKET`, `SCHOLARCHAIN_BUCKET_REPORTS` (`--s3-copy`), `SCHOLARCHAIN_RECORDS_DIR`, `SCHOLARCHAIN_EXPORT_MAX_ITEMS`, `SCHOLARCHAIN_ARCHIVE_MAX_FILE_BYTES` | the human only. Copies plain-text records into `docs/agent-runs/phase-NN/evidence/<label>/`, redacts the account number to `<account-id>`, and fails with nothing copied if a 12-digit number remains. Run it before `cleanup.sh` |
| 9 | `bash scripts/cleanup.sh --list-only` (with `AWS_PROFILE=scholarchain-ro`), then `AWS_PROFILE=scholarchain bash scripts/cleanup.sh --yes-destroy-course` | the evidence archived (row 8) | `SCHOLARCHAIN_STATE_BUCKET`, `TF_VAR_budget_email`, `AWS_PROFILE` | the human only. **Approval point 4:** the explicit `--yes-destroy-course` flag after reading the listing. It keeps the reports, logs and state buckets. Deleting the evidence buckets is separate: `--yes-destroy-course --delete-evidence-buckets --archive-location TEXT --archive-manifest FILE` |
| 10 | `AWS_PROFILE=scholarchain bash scripts/rollback.sh --deploy-record FILE [--to before\|after] [--out-dir D] [--list]` | a `deploy-record.json` from an earlier deploy | `AWS_PROFILE`, `SCHOLARCHAIN_STATE_BUCKET`, `SCHOLARCHAIN_RECORDS_DIR`, `SCHOLARCHAIN_STABLE_TIMEOUT_SECONDS` | the human only (`--list` is read-only). Points each ECS service back at a recorded task-definition revision and waits for stability. It never runs Terraform and deletes nothing. Afterwards, plan again at the earlier commit so Terraform matches |

`rollback.sh` is row 10 because it belongs with `deploy.sh` (it is named by `/rollback`), not because it runs last.

### The experiments

Six manifests, A to F, are in `experiments/manifests/`. They are committed and approved at the Phase 13 gate, and their committed versions are the ones Phase 15 runs. Each carries its resource limits, a cost estimate, a hard cost ceiling, a duration cap and an output prefix, validated by `experiments/manifest.schema.json` (`python3 -B -I experiments/scripts/validate_manifests.py`, which `check.sh` runs). The hard ceilings sum to 14.25 USD against the 25 USD course ceiling (`docs/agent-runs/phase-13/agent-report-experiment-engineer-r1.md`, "Updated experiment table").

A manifest cannot name the commit that contains it, so each holds a placeholder `approvedCommit` of 40 zeros. After the human commits the phase, they run `experiments/scripts/set-approved-commit.sh COMMIT_SHA` and commit the result (it refuses a SHA that is not HEAD or an ancestor, and an already approved manifest). `run-experiment.sh` then accepts the manifest. It refuses an untracked or modified manifest or runner, a dirty tree, an `approvedCommit` that is not HEAD or an ancestor, and a missing or too small `--approved-ceiling-usd`. No experiment has run, so this README reports no experiment result.

Experiment C is a scaling-policy test, not a drain-time measurement (section 9).

### The Phase 14 AP7 command sequence

The exact, ordered sequence for the first real run (package, the signed analytics-on plan and `--no-push` deploy, the DBLP slice upload, `run-bounded-pipeline.sh --upload-only`, the pipeline on a slice, the signed runtime-on plan and deploy, the loader step, the smoke test, then the toggles-off plan) is in `infra/terraform/README.md`, section "Phase 14 AP7 command sequence". It is not copied here, so there is one copy to keep correct. The slice name `tier-small` there is the infra-engineer's assumption for "the small slice".

### Command lines checked against `--help`

Each command line in this section was compared with the usage block of the script's own `bash scripts/NAME.sh --help` output, which was run (and no other script run) while writing this section. Observed: all ten printed their headers.

| Script | Usage line checked | Match |
|---|---|---|
| `check.sh` | `scripts/check.sh [--out-dir DIR]` | yes |
| `package.sh` | `scripts/package.sh [--allow-dirty] [--out-dir DIR]` | yes |
| `plan.sh` | `scripts/plan.sh [--analytics on\|off] [--runtime on\|off] [--name NAME] [--out-dir DIR] [--require-clean]` | yes |
| `deploy.sh` | the two `Usage:` lines (`--plan-record`, `--approved-sha256`, `--package-record`, `--out-dir`, `--smoke-health-only`; and `--no-push`) | yes |
| `smoke-test.sh` | `--local URL` and `--aws URL`, each with `[--health-only] [--question TEXT] [--out-dir DIR]` | yes |
| `run-bounded-pipeline.sh` | the three `Usage:` lines (`--profile NAME --slice SLICE`, `--stage-args-dir DIR`, `--upload-only`) | yes |
| `run-experiment.sh` | the two `Usage:` lines (`--approved-ceiling-usd N`, `--results-dir`, `--upload-s3`; and `--check-only`) | yes |
| `archive-evidence.sh` | `--phase NN [--label LABEL] [--records-dir DIR] [--plans-dir DIR] [--experiments-dir DIR] [--include FILE]... [--cloudwatch --start ISO --end ISO] [--export-dynamodb] [--s3-copy]` | yes |
| `cleanup.sh` | the three `Usage:` lines (`--list-only`, `--yes-destroy-course`, `--delete-evidence-buckets --archive-location --archive-manifest`) | yes |
| `rollback.sh` | `--deploy-record FILE [--to before\|after] [--out-dir DIR] [--list]` | yes |

Not replayed: every script run itself. Agents run only `check.sh`, `package.sh`, `smoke-test.sh --local`, `--help`, `bash -n` and shellcheck (decision U1). The wave 4 runs of `check.sh`, `package.sh` and `smoke-test.sh --local` belong to the Phase 13 evidence, not to this README. The `plan.sh` and the other human-run scripts have not run on AWS at all.

## 9. Known limits

Listed so a reader does not take a recorded design for a verified one. Each names its source. None is hidden, and none was measured by this README.

### Phase 9 (runtime agents), from `docs/agent-runs/phase-09/human-gate.md` "Dispositions"

- **Affiliation claims check only the researcher** (review finding 6). Fixing it needs a prompt or schema change and a new recording.
- **Three planner misses**, questions b37, b38 and b44, need a prompt or schema change and a new recording. They are not fixed.
- **The budget check does not reserve the output cap.** With the 50,000-token budget, the worst recorded question used about 43k tokens.
- **A path through an unresolved author is removed rather than shown.** `sc-mention` IDs cannot be hop endpoints, because core rejects them. A true path through an unresolved author therefore does not appear.
- **One DBLP person can appear under two IDs** ("Dacheng Tao"). The split is upstream. Entity resolution is out of scope for this fix, and the runtime abstains correctly.
- **The Neptune query templates are untested on live Neptune until Phase 14.**

### Phase 10 (services), `docs/agent-runs/phase-10/human-gate.md` (HD-m3)

- **An evidence lookup can report the provenance of an earlier graph run than the answer that cites it, when more than one run is loaded.** The course deployment serves one run.

### Phase 11 (coverage), `docs/agent-runs/phase-11/human-gate.md`

- **Entity resolution merges two works with the same title and year whose author lists are in reverse order** (score 0.9866). Usually they are the same paper. Two distinct works with the same title, year and authors would be merged (G2, with the entity-resolution freeze A8 keeping the module unchanged).
- **More concurrent stalled connections than the service's front pool (106 threads with defaults) can delay other callers** until their read deadlines pass. API Gateway stage throttling is the limit in front of it (G4).

### Phase 13 (automation)

- **No module consumes the embedding queue.** The queue-scaled `worker-service` is a scaling-policy demonstration: its tasks hold for 30 minutes and never call Voyage. Phase 15 experiment C measures queue depth and task counts, and drain time is not measured (decision H1). Real embedding runs as a one-off task of the `worker` task definition (`infra/terraform/README.md`, "Embedding workers").
- **The entity-resolution EMR step may run out of memory** on the 8 GiB primary node. `resolve` needs about 7 to 8 GB of heap, and the wrapper uses 70 percent of the node. The human decided (J1, `docs/agent-runs/phase-13/decisions.md`): an m5.xlarge primary node for the AP7 run, keeping the slice size, through a recorded `plan.sh` option for the EMR primary instance type (see `infra/terraform/README.md`). That fit is not yet run, so it is unmeasured until Phase 14 AP7 (`docs/agent-runs/phase-13/agent-report-infra-engineer-h1h2.md`, RISKS 1).
- **Past 10,000 name matches, a researcher-name lookup abstains as `RESEARCHER_NOT_FOUND`**, not `AMBIGUOUS_RESEARCHER`, because core forbids that code with fewer than 2 candidates. This is limit R4 of Phase 9 H16, accepted as a known limit by decision J6 (`docs/agent-runs/phase-13/agent-report-rag-engineer-t2.md`, ASSUMPTIONS and RISKS).
- **A session in auto mode may approve commands without a permission prompt**, so the prompt backstop for the documented guard gaps is weaker. No settings change was made this phase (decision J4). See the known limits in `docs/agents.md`.
- **The EMR pipeline, the API Gateway caller-header mapping, the container health check and the `run-task` entry-point overrides are written and statically checked only.** Their first real run is Phase 14 (`infra/terraform/README.md`, "Known limits and accepted gaps").
- **`retrievalMode` exists for experiment E.** `POST /v1/query` accepts the optional `retrievalMode` (`fused`, the default, `graph` or `vector`), so experiment E can compare the three modes on the deployed API. It is a measurement option, not a quality claim: no comparison has run.
- **The route groups stay in the one `api` service, and there is no SQS query queue.** Both are options, not changes (Phase 10 S2 and S3).
