# ScholarChain agent system: ownership, routing, and escalation

This file is the authoritative ownership map. It is constitutional: only factory-engineer
prepares changes to it, and a change takes effect only after human ratification and a session
restart.

Sources:

- Agent authority and ownership matrix: course specification (upstream
  `0x1DOCD00D/ScholarChain` at `a139f4a`), section "Agent authority and ownership matrix".
- Path refinements, test ownership, and model pins: ratified phase-01 decisions in
  `docs/agent-runs/phase-01/prompt.md`, decisions B and C, plus the refinements R1 to R6
  below, which the human architect ratified in phase-01. The decision record is the human's
  `docs/agent-runs/phase-01/human-gate.md`.
- Human decisions 1 to 3 at the phase-01 Group 2 review (blocking keys, rollback split, MCP
  tools), recorded below.
- Human decisions at the phase-01 Group 3 review and repair round 1 (the
  `entityResolutionKeys` sub-project, verified MCP servers, environment-dump blocking, the
  orchestrator write fence, and guard false positives), recorded below.
- The phase-01 repair-06 work order (`docs/agent-runs/phase-01/repair-06-prompt.md`): the
  version-compatibility deviation and the `integrationTests` project, both in `CLAUDE.md`,
  and the version-ledger path in R2 below.
- The human's decisions on repair-06 and the closure review, recorded in
  `docs/agent-runs/phase-01/repair-05-decisions.md` and applied by the phase-01 repair-07
  work order (`docs/agent-runs/phase-01/repair-07-prompt.md`): X-06-1 (confirmed EMR
  versions), X-06-2 (`integrationTests` edges), X-06-5 (a known false block), X-cl-A (shell
  `-c` strings and `eval`) and X-cl-B (test-stop known limit 6).
- The phase-07 side wave E work order, Part 1
  (`docs/agent-runs/phase-07/housekeeping-prompt.md`): E1, the guard's explicit deny table,
  and E2, the GitHub MCP `Authorization` variable.
- The phase-07 side wave E follow-up 02 work order, Part 1
  (`docs/agent-runs/phase-07/housekeeping-02-prompt.md`), routed by the human's decision
  V-H4 (`docs/agent-runs/phase-08/decisions.md`): HK-7, the Windows or module launcher row
  and its `settings.json` deny rules, which also closes HK-1; HK-2, the direct P1
  force-push tests; and HK-3 and HK-4, known limits 8 and 9.
- The phase-13 work order (`docs/agent-runs/phase-13/prompt.md`, carry list,
  factory-engineer, tier 3) and the human's decisions V-H9, V-H10 and V-H15
  (`docs/agent-runs/phase-08/decisions.md`): known limits 10 to 14, the rollback writers
  under decision 2, and the aws-api MCP retirement. The orchestrator's phase-13 tier-3
  factory-engineer task adds the F1 `--profile` false block observed in phase 13.
- The human's decision J4 (`docs/agent-runs/phase-13/decisions.md`), applied by the phase-13
  repair round for review finding 7: known limit 15, the auto-mode limit on the
  permission-prompt backstop.

## Topology

- The main Claude Code session is the orchestrator. It has no file under `.claude/agents/`.
  It decomposes work, invokes the owning subagent, reads reports, routes `BLOCKED-ON`
  findings, and presents results to the human. It does not do a specialist's work inline.
- Each subagent starts with a fresh context. It receives its role file, `CLAUDE.md` (which
  imports this file), the current work order, and any prior reports pasted into that work
  order.
- **Subagents do not invoke one another. All routing passes through the orchestrator.** A
  subagent that needs another owner's work returns `BLOCKED-ON` with that owner and the
  evidence. The orchestrator routes the dependency, validates the repair, and reruns the
  blocked agent in a fresh context.
- Reports, committed contracts, and repository artifacts are the only memory that crosses
  sessions. Each phase uses one fresh orchestrator session.

## Agent authority and ownership matrix

The first four columns transcribe the specification's matrix. The model pin follows phase-01
decision C, except deploy-engineer: its pin was changed from `claude-haiku-5-5` to
`claude-sonnet-5-5`, ratified by the human architect at the phase-01 Group 2 review
(high-consequence role).

| Agent | Creates and owns | Must not do | Primary gate | Model pin |
|---|---|---|---|---|
| `factory-engineer` | `CLAUDE.md`, `docs/agents.md`, `.claude/**`, `.mcp.json` | Application, data, build, infrastructure, or deployment work | Human constitutional ratification and code review | `claude-opus-5-5` |
| `build-engineer` | `build.sbt`, `project/*`, `.scalafmt.conf`, local compose files, packaging, `.gitignore` | Application source, version-only maintenance, Terraform, deployment | `sbt check` and code review | `claude-sonnet-5-5` |
| `domain-engineer` | `modules/core/**`, shared domain records, stable identifiers, serialization contracts, and configuration contracts | Dataset retrieval, distributed jobs, storage adapters, service routes, infrastructure | Contract tests, `sbt check`, and code review | `claude-sonnet-5-5` |
| `dataset-engineer` | `datasets/**`, dataset manifest, download and sampling scripts, schema notes, license records | Hadoop analytics, Spark analytics, entity-match policy | Dataset validation tests and manifest review | `claude-sonnet-5-5` |
| `hadoop-engineer` | `modules/hadoop/**`, MapReduce jobs, Hadoop integration tests, counters, rejected-record formats | Spark jobs, storage clients, service APIs | Local or EMR sample run and deterministic output checks | `claude-sonnet-5-5` |
| `entity-resolution-engineer` | `modules/entity-resolution/**`, blocking keys, match features, thresholds, calibration tools, match decision schemas | Graph analytics, API synthesis, infrastructure | Gold-set evaluation and match-policy review | `claude-sonnet-5-5` |
| `spark-engineer` | `modules/spark/**`, graph construction, graph analytics, evidence-path generation | Hadoop parser ownership, runtime API, Terraform | Spark tests, sample run, output invariants | `claude-sonnet-5-5` |
| `storage-engineer` | `modules/storage/**`, loaders and adapters for S3, Neptune, DynamoDB, S3 Vectors, optional OpenSearch | Terraform, answer synthesis, runtime HTTP routes | Contract tests and bounded load test | `claude-sonnet-5-5` |
| `rag-engineer` | `modules/rag/**`, query plans, retrieval fusion, evidence bundles, prompts, claim verification | HTTP transport, cloud deployment, dataset acquisition | Retrieval and groundedness evaluation | `claude-sonnet-5-5` |
| `service-engineer` | `modules/services/**`, REST models, routes, health checks, runtime composition | Hadoop and Spark algorithms, Terraform, agent constitution | API tests and `sbt check` | `claude-sonnet-5-5` |
| `test-engineer` | Adversarial and cross-module tests under `tests/**` and designated test source trees | Production implementation | Exact pass and fail report; no production edits | `claude-sonnet-5-5` |
| `code-reviewer` | No implementation artifacts; review reports only | Any write or edit | Read-only verified verdict | `claude-opus-5-5` |
| `infra-engineer` | `infra/terraform/**`, deployment, smoke-test, reproduction, cleanup scripts, and optional GitHub workflows | `terraform apply`, live deployment, application source | Format, validate, plan, script syntax checks, security scan, human approval | `claude-sonnet-5-5` |
| `deploy-engineer` | Deployment execution reports and release records | Authoring Terraform or deployment scripts | Approved plan, clean tree, smoke tests, rollback gate | `claude-sonnet-5-5` |
| `experiment-engineer` | `experiments/**`, `load-tests/**`, experiment manifests, raw result collectors | Altering production algorithms to improve reported results | Reproducible run and immutable raw results | `claude-sonnet-5-5` |
| `documentation-engineer` | `README.md`, `docs/**` except `docs/agents.md`, `docs/agent-runs/**`, and `docs/incidents/**`, plus the final report, diagrams, and demo script | Inventing results or changing implementation | Link check, command replay, evidence review | `claude-sonnet-5-5` |
| `incident-responder` | `docs/incidents/**`, diagnosis reports, approved rollback and bounded recovery actions | Schema changes, destructive data repair, infrastructure authorship | Human escalation for data, security, or destructive actions | `claude-sonnet-5-5` |
| `dependency-updater` | Version values in the approved dependency ledger and dependency update reports | Build structure, application features, major upgrades without approval | `sbt check`, vulnerability review, code review | `claude-haiku-5-5` |

Model pins: if the installed Claude Code does not accept full model IDs in agent frontmatter,
the aliases `opus`, `sonnet`, and `haiku` are used instead. The resolved IDs are recorded in
the phase-01 agent report.

## Path ownership map

The matrix refined to this repository's directory structure. To find a path's owner, find
every row whose path glob matches it and whose exceptions do not. Exactly one row must
remain. `**` matches any depth. `*` matches one path segment.

| Path glob | Except | Owner | Basis |
|---|---|---|---|
| `CLAUDE.md` | | factory-engineer | matrix |
| `docs/agents.md` | | factory-engineer | matrix |
| `.mcp.json` | | factory-engineer | matrix |
| `.claude/agents/**` | | factory-engineer | matrix (`.claude/**`) |
| `.claude/hooks/**` | | factory-engineer | matrix (`.claude/**`) |
| `.claude/commands/**` | | factory-engineer | matrix (`.claude/**`) |
| `.claude/settings.json` | | factory-engineer | matrix (`.claude/**`) |
| `.claude/.last-test-run` | | generated by sbt `markTestRun` only; no agent writes it | R1 |
| `.claude/settings.local.json` | | human-local, uncommitted; no agent writes it | R1 |
| `build.sbt` | | build-engineer | matrix |
| `project/**` | version values in the dependency ledger `project/Dependencies.scala` | build-engineer | matrix (`project/*`), R2 |
| `.scalafmt.conf` | | build-engineer | matrix |
| `.gitignore` | | build-engineer | matrix |
| `compose.yaml` | | build-engineer | matrix (local compose files) |
| `docker-compose*.yml` | | build-engineer | matrix (local compose files) |
| `datasets/**` | | dataset-engineer | matrix |
| `modules/core/**` | | domain-engineer | matrix, decision B |
| `modules/hadoop/**` | | hadoop-engineer | matrix, decision B |
| `modules/entity-resolution/**` | | entity-resolution-engineer | matrix, decision B, R4 |
| `modules/spark/**` | | spark-engineer | matrix, decision B |
| `modules/storage/**` | | storage-engineer | matrix, decision B |
| `modules/rag/**` | | rag-engineer | matrix, decision B |
| `modules/services/**` | | service-engineer | matrix, decision B |
| `tests/**` | | test-engineer | matrix, decision B |
| `prompts/**` | | rag-engineer | matrix (prompts), R4 |
| `infra/terraform/**` | | infra-engineer | matrix |
| `scripts/**` | | infra-engineer | matrix (deployment, smoke-test, reproduction, cleanup scripts) |
| `.github/workflows/**` | | infra-engineer | matrix (optional GitHub workflows) |
| `experiments/**` | | experiment-engineer | matrix |
| `load-tests/**` | | experiment-engineer | matrix |
| `reports/deployments/**` | | deploy-engineer | matrix (deployment execution reports), R3 |
| `reports/**` | `reports/deployments/**` | documentation-engineer | matrix (final report), R3 (includes `reports/releases/**` and the release manifest) |
| `README.md` | | documentation-engineer | matrix |
| `docs/**` | `docs/agents.md`, `docs/agent-runs/**`, `docs/incidents/**` | documentation-engineer | matrix |
| `docs/incidents/**` | | incident-responder | matrix |
| `docs/agent-runs/**` | | human (the orchestrator saves agent, test, and review reports verbatim) | spec note under the matrix, R6 |

Agents with no path rows:

- `code-reviewer` writes nothing. The orchestrator archives its verdict as
  `docs/agent-runs/phase-NN/review-report.md`.
- `dependency-updater` owns only the version values inside the single version-ledger file
  `project/Dependencies.scala` (R2). It creates no files. Its update reports go to the
  orchestrator, which archives them under `docs/agent-runs/**`.
- `deploy-engineer` and `incident-responder` also hold execution authority. See "Execution
  authority" below.

A path that matches no row, or more than one, is unowned or ambiguous. Escalate it. Do not
write it.

## Resolutions of one-writer ambiguities

**Decision B: test ownership (ratified by the human architect, phase-01).** The matrix gives
test-engineer "designated test source trees" and gives module owners their whole module,
including "Hadoop integration tests". Read literally, two agents could write module test
trees. Resolution:

- Each implementation agent owns the unit and contract tests in its own module.
  `modules/<module>/src/test/**` belongs to the agent that owns `modules/<module>/src/main/**`.
- test-engineer owns `tests/**`: `tests/contracts/`, `tests/integration/`, `tests/end-to-end/`,
  and `tests/adversarial/`. These hold cross-module contract, integration, end-to-end, and
  adversarial tests. The only "designated test source tree" is `tests/**`. The sbt
  project `integrationTests` (directory `tests`; see the module table in `CLAUDE.md`,
  repair-06) compiles and runs them. Its definition lives in the root `build.sbt`
  (build-engineer). It depends on every other module except the Scala 2.12
  `sparkAnalytics`, and on nothing else. `tests/**` checks Spark outputs only through
  versioned output files and local fixtures. Spark's own logic is covered by
  spark-engineer's module tests (decision X-06-2, phase-01 repair-07).
- test-engineer may not edit `modules/*/src/test/**` or any production source. A test
  defect in a module test tree, or a production defect exposed by a failing test, goes to
  the module owner through the orchestrator. The failing test stays in place.

**Decision 1: blocking keys (ratified by the human architect at the phase-01 Group 2
review).** The matrix gives entity-resolution-engineer "blocking keys, match features", and
Phase 4 gives MapReduce blocking to hadoop-engineer. Resolution:

- entity-resolution-engineer owns blocking-key definitions, match feature functions,
  thresholds, and match policy, in `modules/entity-resolution/**`. Blocking-key and feature
  functions must be pure and dependency-light (deterministic, no I/O, no Hadoop, Spark, AWS,
  or `storage` dependency) so that Hadoop jobs can call them.
- Amended at phase-01 repair round 1: those functions live in the dependency-free sbt
  sub-project `entityResolutionKeys` at `modules/entity-resolution/keys`, which depends only
  on `core`. The sub-project lives under the `modules/entity-resolution/**` row of the path
  ownership map, so entity-resolution-engineer is its single owner and it needs no separate
  row.
- hadoop-engineer owns the MapReduce blocking and candidate-join jobs that call those
  functions, and `MatchCandidate` emission, in `modules/hadoop/**`.
- `CLAUDE.md` permits exactly two edges to `entityResolutionKeys`: `hadoop` to
  `entityResolutionKeys`, and (amended at phase-01 repair round 2) `entityResolution` to
  `entityResolutionKeys`. It forbids `hadoop` to `entityResolution`. build-engineer wires the
  sub-project in Phase 2.

**Refinements R1 to R6, ratified by the human architect in phase-01.** The human accepted
each refinement, with R2 and R3 in the form below, at the phase-01 Group 1 review. The
decision record is the human's `docs/agent-runs/phase-01/human-gate.md`. Like every change to
this file, the text below takes effect with ratification of this file and a session restart.

- **R1. Generated and local files under `.claude/`.** The matrix gives factory-engineer
  `.claude/**`. Its ownership is narrowed to the enumerated control artifacts, matching its
  seed definition. Two files are excluded. `.claude/.last-test-run` is written only by the
  sbt `markTestRun` task, which build-engineer defines. `.claude/settings.local.json` holds
  the human's local permission approvals and is not committed.
- **R2. Dependency ledger.** Every dependency and plugin version lives in one dedicated
  version-ledger file, `project/Dependencies.scala` (path fixed at repair-06).
  build-engineer creates that file in Phase 2 and owns its structure: which entries exist,
  how they are named and wired, and plugins. Only dependency-updater changes its version
  values, and only the version string values of existing entries. build-engineer does not
  perform version-only maintenance. A major upgrade needs human approval. Until the file
  exists, dependency-updater has nothing to edit. The guard fences by path, not by value.
  Both agents may therefore write that one file, and dependency-updater only through the
  Edit tool. code-reviewer verifies that a dependency-updater diff touches only version
  values in that file, and that a build-engineer diff does not change version values alone.
- **R3. `reports/` split.** documentation-engineer owns `reports/**`, including
  `reports/final-report.md` and the release manifest and release records under
  `reports/releases/**`. The only exception is `reports/deployments/**` (deployment execution
  reports), which deploy-engineer owns. deploy-engineer supplies deployment facts to the
  release manifest through its reports and never writes the manifest.
- **R4. Prompts and schemas.** `prompts/runtime/**` and `prompts/schemas/**` belong to
  rag-engineer. Entity-resolution adjudication prompts and match-decision JSON schemas live
  inside `modules/entity-resolution/**`, not in `prompts/`.
- **R5. Configuration.** Configuration contracts and default versioned configuration files
  live in `modules/core/**` (domain-engineer). Environment-specific Terraform variable files
  live in `infra/terraform/**` (infra-engineer). Adding a top-level configuration directory
  requires an amendment to this file.
- **R6. `docs/agent-runs/README.md`.** factory-engineer drafted it once, in phase-01, under
  the explicit Group 1 authorization in the phase-01 work order. After ratification it is
  human-owned evidence, like the rest of `docs/agent-runs/**`. factory-engineer's standing
  ownership does not include it.

## Lifecycle routing

Each stage has exactly one primary agent. The orchestrator routes each request to that agent
only.

| # | Lifecycle stage | Primary agent | Typical trigger | Spec phase |
|---|---|---|---|---|
| 1 | Agent system: agents, hooks, permissions, commands, MCP, `CLAUDE.md`, this file | factory-engineer | New or changed agent, hook, permission, command, or MCP server | 1 |
| 2 | Build definition, module wiring, formatting, packaging, `.gitignore` | build-engineer | New module or edge, build or packaging change | 2 |
| 3 | Dependency version maintenance (version values only) | dependency-updater | CVE notice or scheduled version update | maintenance |
| 4 | Dataset manifest, bounded download and sample scripts, schema notes, licenses | dataset-engineer | New dataset, snapshot, sample, or license question | 3 |
| 5 | Shared domain records, stable IDs, serialization and configuration contracts | domain-engineer | New or changed cross-module record or contract | 3 |
| 6 | Hadoop MapReduce parsing, normalization, blocking and candidate-join jobs, `MatchCandidate` emission, author teams, pair candidates | hadoop-engineer | Ingestion or MapReduce job change | 4 |
| 7 | Entity-resolution blocking-key definitions, feature functions, policy, thresholds, adjudication, gold-set evaluation tooling | entity-resolution-engineer | Match policy or identity-resolution change | 5 |
| 8 | Spark graph construction, analytics, evidence paths, semantic-summary preparation, exports | spark-engineer | Graph or metric change | 6 |
| 9 | Storage ports, adapters, loaders, embedding work queue, S3 Vectors writes | storage-engineer | Store, loader, or vector-ingestion change | 7, 8 (storage part) |
| 10 | Runtime workflow: query plans, retrieval fusion, evidence bundles, prompts, synthesis, claim verification, profile rendering and chunking | rag-engineer | Runtime agent or prompt change | 8 (RAG part), 9 |
| 11 | REST microservices, routes, health checks, runtime composition | service-engineer | API or service change | 10 |
| 12 | Cross-module, contract, integration, end-to-end, and adversarial tests in `tests/**` | test-engineer | After implementation, before review | 11 and each gate that requires it |
| 13 | Read-only adversarial review | code-reviewer | Before each phase gate that requires review | 11, 17, and each gate |
| 14 | Terraform authoring and plan, operational scripts, optional workflows | infra-engineer | Infrastructure or script change | 12, 13 |
| 15 | Deployment of an approved commit and plan, including rollback inside that deployment run, and its deployment report | deploy-engineer | `/deploy` after the human approves | 14 |
| 16 | Bounded pipeline runs, elasticity experiments, load tests, evaluation runs | experiment-engineer | `/run-pipeline`, `/experiment` | 15, 16 (runs) |
| 17 | Documentation, results write-up from frozen raw outputs, final report, release manifest, demo script | documentation-engineer | Documentation request | 16 (write-up), 17 |
| 18 | Incident diagnosis, and rollback or bounded recovery outside a deployment run | incident-responder | `/incident`, `/rollback`, alarms | incident exercises |

All 18 agents in the ownership matrix appear above. The human architect ratified in
phase-01 that `/run-pipeline` routes to experiment-engineer (stage 16).

**Decision 2: rollback split (ratified by the human architect at the phase-01 Group 2
review).** Rollback inside an active deployment run routes to deploy-engineer (stage 15).
Rollback outside one routes to incident-responder (stage 18). Under decision F, the AWS-side
rollback (for example restoring the prior service revision or running `scripts/rollback.sh`
with AWS write credentials) is executed by the human in a separate terminal. The routed
agent prepares the exact approved command and the evidence, returns `BLOCKED-ON` human for
the AWS write, and then verifies the result read-only with `scholarchain-ro`.

**Rollback writers (phase-13, V1 warning O02).** Who writes what in a rollback, as in
`.claude/commands/rollback.md`:

| Actor | Writes | Where |
|---|---|---|
| Human | The AWS-side rollback. The human runs `scripts/rollback.sh` (phase-13 U5) with the admin profile in a plain shell. The script points each ECS service back at a task-definition revision recorded in an earlier `deploy-record.json`, waits for stability, and writes `rollback-record.json`. It never runs Terraform and never deletes data. | The ECS services in AWS. The record goes to the script's `--out-dir` (default `SCHOLARCHAIN_RECORDS_DIR`, else `/tmp/scholarchain-records`), outside the repository. `scripts/archive-evidence.sh` copies it into `docs/agent-runs/phase-NN/evidence/` (phase-13 U9). |
| deploy-engineer, inside an active deployment run | Its rollback report: the evidence, the exact prepared command, and the read-only verification | `reports/deployments/**` |
| incident-responder, outside a deployment run | The incident record: the evidence, the exact prepared command, and the read-only verification. In either case, before anyone deploys again, it also records the cause, a follow-up owner, and a preventive test or control. | `docs/incidents/**` |
| Orchestrator | The routed agent's report, archived verbatim | `docs/agent-runs/phase-*/` |

No one else writes during a rollback. The routed agent does not edit `scripts/rollback.sh`
or Terraform (infra-engineer), the release manifest (documentation-engineer, R3),
application source, or data. The script's write mode refuses inside an agent session
(`CLAUDECODE` set) and with `scholarchain-ro` (phase-13 U1), so only the human can perform
the rollback. After a rollback, Terraform shows the task definitions as drift. As the
script header says, the human plans again at the earlier commit and applies that signed plan.

The following are not routed to any subagent:

- The orchestrator handles planning and decomposition.
- The human handles constitutional ratification, Terraform apply and destroy, cleanup
  execution, gold-set labels, phase commits, and any step that requires the admin AWS
  profile.

## Execution authority

- **Reviewer class.** code-reviewer has no write tools. It reports findings with file, line,
  failing input, impact, and owning agent. It never fixes them.
- **infra-engineer** authors Terraform and scripts. It may run `terraform fmt`, `validate`,
  and `plan`, plus read-only inspection with `scholarchain-ro`. It never applies or deploys.
- **deploy-engineer** runs only approved, source-controlled scripts against approved
  environments, on a clean tree, with an approved plan checksum. It never authors or edits
  Terraform, scripts, or application source.
- **incident-responder** diagnoses incidents and may run the approved rollback script and
  bounded recovery actions. It escalates any data, security, schema, or destructive action
  to the human.
- **experiment-engineer** runs only committed, approved experiment manifests. Raw results
  are immutable after collection. It never changes production algorithms.
- **AWS profile rule** (see `CLAUDE.md`). Agents hold only `scholarchain-ro`. Any step that
  needs AWS write permissions, for example applying a plan, pushing images, updating
  services, submitting EMR steps, or writing to live stores, is run by the human in a
  separate terminal. An agent that reaches such a step returns `BLOCKED-ON` human with the
  exact approved command, and does not attempt it.
- **Known gap (phase-01 decision F, ratified by the human architect).** Because AWS writes
  are human-only, deploy-engineer, incident-responder, and experiment-engineer cannot
  execute the AWS-writing steps of their roles. Neither can storage-engineer's bounded AWS
  integration tests. These agents prepare, verify, and report, and the human executes. This
  gap is deliberate. It will be revisited in Phase 12 as a separate ratified amendment.
  Until that amendment is ratified, no agent's AWS authority widens beyond
  `scholarchain-ro`.

## Escalation policy

Every case below stops the agent. It returns `BLOCKED-ON` with the owner and evidence, and a
human decides.

| Trigger | Rule |
|---|---|
| Constitutional change | Only factory-engineer prepares diffs to `CLAUDE.md`, this file, `.claude/agents/**`, `.claude/hooks/**`, `.claude/commands/**`, `.claude/settings.json`, or `.mcp.json`. Any other agent that needs one returns `BLOCKED-ON` factory-engineer. Nothing takes effect until a human ratifies it and the session restarts. |
| Data destruction | No agent deletes or overwrites raw snapshots, curated outputs, S3 objects, DynamoDB tables or items, Neptune data, S3 Vectors buckets or indexes, Terraform state, raw experiment results, or archived evidence. Destructive repair is planned by the owner and performed by the human. |
| Security change | Changes to IAM, KMS, security groups, bucket or vector policies, Secrets Manager wiring, authentication or authorization, hooks, or permission rules need code-reviewer review and human approval before plan or merge. A suspected secret exposure stops all work and goes to the human at once. |
| Terraform apply | infra-engineer produces the plan. The human reviews the plan checksum, add, change, and destroy counts, stateful replacements, IAM changes, and cost, then applies with the admin profile in a separate terminal. No agent runs `terraform apply` or `terraform destroy`, in any wrapped or aliased form. |
| Deployment | Needs the exact approved commit, a clean tree, an approved plan checksum, and human confirmation of the target account, Region, and cost bounds. Rollback beyond the approved rollback script needs the human. |
| Expensive scale change | EMR scale-out beyond the bounded defaults, EMR termination outside the approved script, raised ECS or worker maximums, enabling OpenSearch, Neptune capacity changes, experiment concurrency above the approved manifest, and raised LLM token or concurrency budgets all need human approval with a cost estimate. |
| Ambiguous ownership | A path that matches no row in the path ownership map, or more than one, returns `BLOCKED-ON` factory-engineer for a map amendment, which the human ratifies. No agent picks an owner. |
| Admin AWS profile needed | Return `BLOCKED-ON` human. Never use `--profile scholarchain` or `AWS_PROFILE=scholarchain`. |

## Human gates

- Ratifying every constitutional change, then restarting the session.
- Ratifying or rejecting each phase, and recording `human-gate.md` and `commit.txt` under
  `docs/agent-runs/phase-NN/`.
- Reviewing and signing each Terraform plan before any apply. Running apply.
- Approving deployment, rollback beyond the approved script, and cleanup. Running cleanup.
- Reviewing destructive, security-sensitive, or high-cost changes.
- Labeling the entity-resolution gold set.
- Disclosing every manual intervention.

## Slash commands

Commands live in `.claude/commands/`. Each one is a routing template for the orchestrator. It
names the responsible agent, the gates, and the human approvals. No command declares
`allowed-tools`, `agent`, `context`, `model`, or `hooks`, so no command widens any agent's
authority or bypasses the orchestrator. Each sets `disable-model-invocation: true`, so only
the human starts it.

| Command | Routes to | Gates and human steps |
|---|---|---|
| `/deploy` | deploy-engineer (stage 15) | Human approval record (commit SHA, plan checksum, account, Region, environment, approved scripts, cost bounds), clean tree, checksum match. AWS writes are run by the human (decision F). |
| `/rollback` | deploy-engineer inside an active deployment run; incident-responder otherwise (decision 2) | The AWS-side rollback is run by the human (decision F). The agent prepares and verifies. |
| `/incident` | incident-responder (stage 18) | Read-only diagnosis. Data, security, schema, or destructive actions and all AWS writes go to the human. |
| `/run-pipeline` | experiment-engineer (stage 16) | Committed, approved run manifest and cost bound. The EMR submission is run by the human (decision F). |
| `/experiment` | experiment-engineer (stage 16) | Committed, approved experiment manifest and cost bound. AWS writes and failure injection are run by the human. |

## Enforcement: hooks and permission rules

`.claude/settings.json` registers the hooks below and holds the explicit allow and deny
lists. It sets `AWS_PROFILE=scholarchain-ro` for every session. Deny rules take precedence
over allow rules, including allow rules in `.claude/settings.local.json`.

| Hook | Event and matcher | Purpose |
|---|---|---|
| `.claude/hooks/guard-dangerous.sh` | `PreToolUse` on `Bash`, `Write`, `Edit`, `MultiEdit`, `NotebookEdit`, `Read`, `Grep`, `Glob`, `mcp__aws-api__.*`, and `mcp__terraform__.*`; `onFailure: block` | The explicit deny table (DT, phase-07 side wave E1), checked first, with one row and one named block message per destructive category: Git force push, Git push that deletes remote refs, `git reset --hard`, `git clean`, Git branch deletion, Neptune cluster or instance deletion, Neptune Analytics graph deletion or reset, Neptune fast reset, DynamoDB table or backup deletion, and S3 Vectors deletion. A last row, checked after the categories, blocks the Windows or module launchers `git.exe`, `aws.exe` and `python -m awscli` with any arguments (follow-up 02, HK-7), because every rule after the deny table keys on the basenames `git` and `aws`. Dangerous-command classes, secret reads (K1) and read roots (K3), environment and secret prints (K2), AWS profile separation (decision F), indirection in git, terraform and aws (repair-05 fix 4), shell `-c` strings and `eval` as command words (X1, decision X-cl-A), test-marker and local-settings protection, constitutional-file protection (decision G), per-agent path fences with the directory-target rule (repair-05 fix 2), the `docs/agent-runs/**` rule, and the terraform MCP execution block (T1, X2). Fails closed. A lexical filter: see "Guard rules and known limits" below. |
| `.claude/hooks/format-scala.sh` | `PostToolUse` on `Write`, `Edit`, `MultiEdit` | Formats a written `*.scala` or `*.sbt` file with the `scalafmt` CLI when it and `.scalafmt.conf` exist. Always exits 0. |
| `.claude/hooks/validate-agent-files.sh` | `PostToolUse` on `Write`, `Edit`, `MultiEdit` (with `--hook`); also run by hand | Validates agent frontmatter, tool fences, names, the matrix match, commands, hook bits, and JSON syntax. |
| `.claude/hooks/verify-tests-ran.sh` | `Stop` and `SubagentStop` | Refuses completion while checked files (`build.sbt`, `.scalafmt.conf`, `project/**`, `modules/**`, `tests/**`, `prompts/**`) changed after `.claude/.last-test-run`, whichever tool changed them (repair-05 fix 6, decisions E4 and X2). `Stop` (main thread): any checked file newer than the marker. `SubagentStop`: a read-only subagent (its tools field lists none of `Write`, `Edit`, `MultiEdit`, `NotebookEdit` or `Bash`) may always stop; any other subagent is refused when a checked file, or a directory under the checked paths (deletions and renames inside an existing top-level checked directory; known limit 6), is newer than both the marker and the subagent's start time, which is the earliest timestamp in its transcript. When the start time is unknown, the main-thread check applies. Names `sbt check`. Allows the stop when `stop_hook_active` is true or no checked file exists yet. |

Decision G mechanism. Every hook input carries `agent_id` (present only inside a subagent)
and `agent_type` (the subagent's name). The guard lets a write it recognizes reach a
constitutional file only when `agent_id` is present and `agent_type` is `factory-engineer`.
It recognizes a write made with the `Write`, `Edit`, `MultiEdit` or `NotebookEdit` tool, and a
Bash write target in the forms listed in the guard header. Write fences for every other
agent come from the path ownership map above and are keyed on `agent_type`. The main thread
(no `agent_id`) may write only under `docs/agent-runs/phase-*/`. Subagents may not write
anywhere under `docs/agent-runs/**`. A Bash write target that is, or may become, a directory
is allowed only when no path owned by anyone else lies at or below it (repair-05 fix 2), so
`rm -rf docs` or `cp x docs/` cannot reach another owner's files. Shell-write detection is
heuristic. It does not look inside a shell `-c` string or an `eval`, so for every actor
those are blocked as a whole when they are the command word (X1, decision X-cl-A). A write
made by a script, an interpreter, or a shell that another program starts is not seen (known
limit 1). The rules and limits are under "Guard rules and known limits" below.

Status notes from the human's decisions on the phase-01 Group 3 open questions:

- **Orchestrator write fence (open question 2): confirmed.** The main thread writes only
  under `docs/agent-runs/phase-*/`.
- **Guard false positives (open question 3): accepted.** The known false blocks and their
  workarounds are listed under "Guard rules and known limits" below. Decisions X5 and X-c4
  keep them blocked. Revisit them if they block legitimate work in Phase 2.

K2 environment and secret prints (phase-01 repair round 1; repair-05 fix 5). The guard blocks
Bash commands that print the environment or a secret: `env` or `printenv` with no command to
run, `set` with no arguments (including piped or redirected), every `-p` form of `export`,
`readonly`, `declare`, `typeset` and `local` (with or without a name), bare `declare -x`,
`compgen -v` or `compgen -e`, reads of `/proc/*/environ`, `ps` with the BSD `e` option, any
`${!...}` indirect expansion, and a `$NAME`, `${NAME}` or `${#NAME}` expansion where NAME is
`GITHUB_PERSONAL_ACCESS_TOKEN` or `GITHUB_MCP_AUTHORIZATION` (named explicitly because it
holds the GitHub MCP `Authorization` header value and matches none of the words that follow;
phase-07 side wave E2) or contains `TOKEN`, `SECRET`, `PASSWORD`, `PASSWD`,
`API_KEY`, `APIKEY`, `ACCESS_KEY`, or `PRIVATE_KEY`, matched after quotes and backslashes
are removed. `env VAR=x cmd` (a launcher), `declare -x NAME` and `declare -x NAME=value`
(they print nothing; decision E-c2-3), and shell-option forms such as `set -euo pipefail`,
`set +x`, and `set -o pipefail` stay allowed. Exact-form `Bash(...)` deny rules in
`settings.json` are a second layer for the bare forms. The command forms above are checked
only as the command word of a segment, so K2 does not see them inside a shell `-c` string or
after `eval`. Those two are blocked as a whole instead (X1, decision X-cl-A). The `$NAME`
rule reads the whole command text, inside quotes too. K2 does not see a value that a script,
an interpreter, or a shell started by another program prints (known limit 1 below).

When this file's path map changes, the fence table in `guard-dangerous.sh` changes with it in
the same constitutional diff. dependency-updater's fence is exactly
`project/Dependencies.scala` (R2, repair-06), and only through the Edit tool. The guard
lists that file as shared between build-engineer and dependency-updater (`SHARED`), so
neither co-owner sees the other's claim on it as foreign. Every other actor stays fenced
out of it.

### Hook test harness

`.claude/hooks/tests/` holds the reproducible hook tests (repair-05 part a; decision X4).
`cases.jsonl` has one JSON case per line: the hook it targets, the hook-input JSON, the
expected exit code, the guard class or test group, and the review finding or decision it
covers, with optional fixture files. `run-hook-tests.py` pipes each case's input into
`guard-dangerous.sh`, `verify-tests-ran.sh` or `format-scala.sh` and compares the exit code.
It never runs a command taken from a case. `verify-tests-ran.sh` and `format-scala.sh` cases
run in a temporary fixture project, so the real marker and sources are never touched.

- Run every case: `.claude/hooks/tests/run-hook-tests.py`. It prints a summary per class
  and exits 0 when no case fails.
- `-v` prints every case, `--stderr` adds each hook's message, `-k TEXT` keeps cases whose
  id, class or finding matches, `--check` only validates the cases file, and `--observe`
  prints what the hooks return, without verdicts.
- A case with `"status": "open"` records a known-open finding and its observed `before`
  exit code. When the hook starts returning `expect`, the run reports STALE and fails until
  the fixing change sets the case to closed.
- A guard case with `"variant": "no-deny-table"` runs the guard's own embedded Python
  program, read fresh from `guard-dangerous.sh`, with its single deny-table call removed.
  This lets a case test a rule that DT would otherwise reach first, such as the P1
  force-push rule (follow-up 02, HK-2). The live guard has no switch for this. If the call
  is not found exactly once, the case fails.
- `validate-agent-files.sh` checks that the runner and the cases file exist and are well
  formed. It does not run the cases. factory-engineer runs the suite after every hook change
  and reports the counts per class.

### Guard rules and known limits

The guard is a lexical filter and one layer of defense in depth. It reads command text. It
does not fully parse the shell, and it cannot see what runs later. The backstops are the
default-mode permission prompts (no write command is allowlisted; known limit 15 covers auto
mode), the `settings.json` deny rules, and read-only IAM on `scholarchain-ro`. The guard
header lists its classes. The repair-05 rules:

- **Read roots (fix 1; decisions E1, E6/X-b1).** Read, Grep and Glob targets are resolved
  with `realpath`, so `..` and symlinks are followed. They must lie inside the repository,
  the course specification checkout, the tutorial checkout, `/tmp/claude-1001/`, or
  `~/.claude/projects/-home-majorandres-scholarchain/<session>/tool-results/` (K3). Grep and
  Glob with no path use the hook input's cwd.
- **Secret names (fix 1b; decisions E2, X-b2, X-b3, X-b8).** The exact secret names,
  suffixes and directories apply everywhere, case-insensitively. A name containing
  `credential` is secret when it is dot-prefixed, or when it lies outside the repository and
  the two reference checkouts. Inside those, `credentials.*` is case-sensitive.
- **Directory targets (fix 2; decision X-c2).** A write, copy, move or delete target T is
  allowed only when T is inside the actor's fence and no path owned by anyone else (another
  agent, the human's `docs/agent-runs/**`, a protected file, or a constitutional file) lies
  at or below T. A path that does not exist yet counts as a directory. `mkdir` and `rmdir`
  are exempt from the below-T part. The shared ledger `project/Dependencies.scala` (R2) is
  not "owned by anyone else" for either of its two co-owners.
- **Write-target forms (fix 3; decisions X-c1, X-c3).** The redirect, command and option
  forms listed in the guard header. A write target that contains `$`, a backtick, `*`, `?`,
  `[`, `]`, `{` or `}` is blocked (W4). This includes `$HOME` and `$CLAUDE_PROJECT_DIR`.
- **Glob and `~` arguments (fix 5; decisions E-c2-2, E-c2-7).** For a Bash argument with a
  glob metacharacter or a leading `~`, the guard expands `~`. It matches the pattern against
  the secret directories, the dot-prefixed secret names and the fixed secret paths, with
  bash's rule that a leading dot must be matched explicitly. Then it expands the pattern in
  every directory the command may run in and checks each result and its realpath. Non-dot
  names (`credentials`, `id_rsa`, `*.pem`, `secrets/`) are hit only when a matching file
  exists. More than 10000 results block.
- **Bare secret names (decisions X-b13, X-b14).** A bare word equal to a secret name, as in
  `cat credentials`, blocks only when a file of that name exists where the command may run.
  A missing or relative cwd, an unresolvable cd, or a permission error counts as present.
- **cd tracking (decisions X-b15, E-c2-5).** A literal `cd DIR` or `pushd DIR` earlier in
  the same command is followed for write targets, file-exists checks and globs. After
  `cd X &&` only X is possible. After `cd X ;` the old and the new directory are both
  checked. The `-L` and `-P` resolutions are both checked. These fail closed: any of `$`, a
  backtick, `*`, `?`, `[`, `]`, `{`, `}` or `~` in the argument; `cd -`; `popd`;
  `pushd +N` or `-N`; more than one operand; a wrapper or assignment before cd; CDPATH; and
  a pipeline, subshell, `||`, `&`, newline, brace group or substitution in the command.
- **Credential helpers (decisions X-b6, X-b10, X-b16).** `git credential`, every
  `git credential-*` subcommand, any `git-credential*` command word, `gh auth token`, and
  `gh auth status` with `-t` or `--show-token` are blocked (K1).
- **Indirection (fix 4; decision E3).** `$` or a backtick in git's subcommand, in
  terraform's (tofu's, terragrunt's) subcommand, or in aws's service or operation is
  blocked. `$` elsewhere in those commands, such as in an option value or a path, is
  allowed. The values of `--profile`, `AWS_PROFILE` and `AWS_DEFAULT_PROFILE` must be the
  literal read-only profile (F1). git's global options `-c` and `--config-env` are blocked,
  and `git config` never touches `alias.*`. A git that runs as a command (the command word,
  after a wrapper, after a shell's `-c`, or after `find -exec`) must use one of these
  subcommands: `status`, `diff`, `log`, `show`, `rev-parse`, `ls-files`, `ls-tree`,
  `cat-file`, `blame`, `annotate`, `grep`, `describe`, `shortlog`, `rev-list`, `merge-base`,
  `name-rev`, `for-each-ref`, `show-ref`, `show-branch`, `check-ignore`, `check-attr`,
  `diff-tree`, `diff-files`, `diff-index`, `whatchanged`, `range-diff`, `cherry`,
  `count-objects`, `version`, `help`, `var`, `branch`, `remote`, `config`, `fsck`,
  `verify-commit`, `verify-tag`, `check-ref-format` or `ls-remote`. The mutating forms of
  `branch`, `remote` and `config` stay blocked (P2). So no alias can stand in for `push` or
  `commit`, and both stay blocked in every literal form (P1, P2). xargs feeding git,
  terraform or aws is blocked (X1). AWS_PROFILE may not be removed or overridden: `unset`,
  `export -n`, `env -i`, `env -`, `env -u` or `--unset` in any spelling, `declare`,
  `typeset` or `local` with `-n` or `+x`, or any of those three without a value.
- **Shell strings and eval (X1, decision X-cl-A).** For every actor, two command words are
  blocked. One is `eval`. The other is `sh`, `bash`, `dash`, `zsh` or `ksh`, by name or by
  absolute path, with a `-c` option in any cluster before the first operand (`-c`, `-lc`,
  `-ec`, `-xc`). The command word is the first word of a segment after `VAR=value`
  assignments and the wrapper words (`sudo`, `env`, `command`, `exec`, `nohup`, `time`,
  `nice`, `timeout`, `xargs` and others) with the dash options that follow them. Segments
  come from the command text with quotes removed, split at `;`, `&`, `|`, `(`, `)`,
  newlines, backticks and `$(`. The write-target, K2 command-word and eval checks do not look
  inside a `-c` string, so it is blocked, not analysed. The message says to run the command
  directly. `bash FILE`, `bash -n FILE`, and a `-c` after `--`, `-` or the script operand stay
  allowed. Limits are in known limit 1 below.
- **Newlines (decision E-c2-4).** Before write targets are collected, the command is split
  at every newline outside quotes and comments. Backslash-newline continues the line. A
  command on a later line is its own simple command.
- **Test-stop scope (fix 6; decisions E4, X2).** See the `verify-tests-ran.sh` row above.

Known limits. Each is accepted by the decision named, or recorded by repair-05d as remaining
risk.

1. The guard cannot see what these run: scripts an agent writes and then runs (accepted
   limit b); interpreters such as `python -c`, `node -e`, `perl -e`, and `awk` with
   `system()`; shells other than `sh`, `bash`, `dash`, `zsh` and `ksh`; and an `eval` or a
   shell `-c` that is not the command word under the X-cl-A rule. That last group covers a
   shell that another program starts (`find -exec`, `ssh`, `parallel`), and one after a
   wrapper option with a separate value (`xargs -n 1`, `sudo -u USER`, `nice -n 5`), where
   the guard takes the value as the command word. Phrase rules such as T1, P1 and the
   `$NAME` secret-variable rule still match their text, but write targets and K2 command
   words inside such strings are not checked (decision X-cl-A).
2. `ln -s TARGET` with one operand creates `basename(TARGET)` in the cwd, but the guard
   checks TARGET. `install -d DIR...` creates every operand, but only the last is checked.
   `~` is expanded with the hook's HOME, so a `HOME=` assignment earlier in the command is
   not seen (X-c1).
3. curl and wget outputs that are not parsed: curl `-c`/`--cookie-jar`, `--stderr`,
   `--libcurl`, `--etag-save`, `--hsts`, `--alt-svc` and `-K`/`--config`, and curl
   long-option abbreviations. wget without `-O` writes the URL's basename into the cwd
   (E-c2-6).
4. Globs over more than 10000 paths are blocked (fail closed), and very wide patterns are
   slow. A hook timeout blocks the call (E-c2-7).
5. git configuration injected through environment variables (`GIT_CONFIG_*`,
   `GIT_CONFIG_GLOBAL`, `GIT_PAGER`, `GIT_EXTERNAL_DIFF`, `GIT_SSH_COMMAND`) can make an
   allowed git subcommand run another program. A git started by a launcher the guard does
   not recognize is checked only for the literal push and mutation words (P1, P2)
   (repair-05d escalation).
6. The test-stop hook cannot see a change that keeps an old mtime on an existing file
   (`cp -p`, `touch -d`, or tar or rsync preserving times), the deletion of a root-level
   `build.sbt` or `.scalafmt.conf`, or the deletion of every checked file, which looks like
   the no-source case. It also cannot see the deletion of a whole top-level checked
   directory (`project`, `modules`, `tests` or `prompts`), or its rename to a name outside
   the checked paths, while other checked files remain. An example is rag-engineer running
   `rm -rf prompts`, which its fence allows. The hook skips a missing top-level directory and
   never checks the project root's mtime, so neither the SubagentStop check nor the
   repository-wide check sees the change (decision X-cl-B). A subagent whose `sbt` run
   creates a new `target/` directory changes its parent directory's mtime, so it must run
   `sbt check` before it stops.
7. Bash arguments are checked by name. A symlink with an innocuous name that points at a
   secret is resolved only for glob results. The Read, Grep and Glob tools always resolve
   it.
8. The Neptune fast-reset HTTP form (POST to the `/system` endpoint) is matched only by the
   literal action names in the command text. A request body read from a file, as in
   `curl -X POST https://HOST:8182/system --data-binary @reset.json`, or a URL-encoded
   action name, as in `-d action=initiate%44atabaseReset`, passes. Cases HK2-O01 and
   HK2-O02 record it as open (follow-up 02, HK-3).
9. An alias defined on an earlier line is expanded by bash but not seen by the guard. In
   `shopt -s expand_aliases`, then `alias gp='git push'`, then `gp -f origin main` (three
   lines of one command), the quotes are removed, so the definition becomes the single word
   `gp=git` plus `push`, and the call site shows only `gp`. No rule matches. The backstop
   is the permission prompt, because no alias name is allowlisted (but see known limit 15).
   Case HK2-O03 records it as open (follow-up 02, HK-4).
10. The AWS CLI run through Python's `runpy` module, as in
    `python3 -m runpy awscli iam create-access-key --user-name x`. `runpy` runs its next
    argument as the main module. The DT launcher row checks only the module that `-m`
    names, and A1, A2, S1, E1 and K1 key on the basename `aws`, so the guard passes it. The
    `settings.json` rule `Bash(*-m awscli*)` does not match `-m runpy awscli`. The DT
    category rows still block their destructive operations, because they treat `awscli` as
    `aws` (housekeeping-02 review finding 2; decision V-H10).
11. ANSI-C and locale quoting (`$'...'`, `$"..."`). Quote removal keeps the `$`, so
    `$'git'` becomes the word `$git`, which matches no basename rule. X1 blocks a `$` only in
    the command word. When the expansion is not the command word, as after `find -exec` or
    after a wrapper option with a separate value, the DT, launcher, P1 and P2 rules all
    pass. An example is `find . -maxdepth 0 -exec $'git' push --force origin main \;`
    (housekeeping-02 review finding 3; decision V-H10).
12. A launcher name held in a variable, as in `G=git.exe; nice -n 5 $G push origin main`.
    The assignment is the word `g=git.exe`, and the call site shows only `$G`, which X1 does
    not see after `nice -n 5`. No basename rule matches. The `settings.json` rules miss it
    too, because the text has `git.exe;`, not `git.exe ` (housekeeping-02 review finding 3;
    decision V-H10).
13. A glob or brace in the command word, as in `/usr/bin/gi? push --force origin main` or
    `{git,} push --force origin main`. The DT, P1 and indirection rules need the exact
    basename, and X1 tests only for `$`, so no rule sees `git` (housekeeping-02 escalation 1;
    decision V-H9).
14. Windows launchers other than `git.exe` and `aws.exe`, such as `cmd.exe /c aws ...`,
    `powershell.exe -c "aws ..."` and `wsl.exe`. For git, the word rules still read the
    text, so `cmd.exe /c git commit -m x` blocks under P2. For aws, the destructive rows
    still block, so `cmd.exe /c aws dynamodb delete-table ...` blocks under DT. A
    non-destructive AWS write such as `cmd.exe /c aws s3 cp f s3://b/k` passes. It runs the
    Windows `aws` with the Windows-side default profile, because `AWS_PROFILE` reaches
    Windows only through `WSLENV` (housekeeping-02 escalation 2; decision V-H9).
15. The permission-prompt backstop holds only in a session that prompts (decision J4). Limit
    9 and the backstop paragraph below for limits 10 to 14 name the prompt as a backstop.
    The introduction above lists it as a backstop for every command the guard passes, which
    includes the forms in limits 1 to 3, 7 and 8. In default mode, a command that no allow
    rule matches needs a prompt. A session in auto mode may approve such a command without a
    prompt, and bypass mode skips the prompt. `settings.json` sets neither `defaultMode` nor
    `disableBypassPermissionsMode`, so it enforces neither the prompt nor the human's rule
    that no session runs in bypass mode (V-H9). Read-only IAM on `scholarchain-ro` remains
    the backstop for any Linux AWS CLI that these forms reach. It is not a backstop for git,
    because a push needs no AWS profile, or for limit 14, because the Windows `aws` uses the
    Windows-side profile. In a session that does not prompt, those forms have no documented
    backstop left. Per J4, the limit is recorded and no settings change is made in phase 13.

Backstop for known limits 10 to 14 (decision V-H9). Agents hold only `scholarchain-ro`.
`settings.json` sets `AWS_PROFILE=scholarchain-ro`, and F1 refuses any other literal
profile, so any Linux AWS CLI that these forms reach is limited by read-only IAM. No allow
rule matches any of these forms, so in default mode each one needs a permission prompt. In
auto mode or bypass mode it may run without one (known limit 15). Read-only IAM does not
cover git, because a push needs no AWS profile. It does not cover limit 14 either, because
the Windows `aws` uses the Windows-side profile. For those forms the permission prompt is
the only backstop, and only in a session that prompts (known limit 15). The human may also
turn off WSL interop outside the repository (`/etc/wsl.conf`, `[interop] enabled=false`) at
an idle point (V-H9), which closes limit 14 and the Windows forms of limits 11 to 13.
Closing these limits in the guard needs new guard code and a false-block review. That work
is deferred, because the phase-13 work order allows documentation only. Possible fixes are
a launcher check on any Python word with an `awscli` operand, any `*.exe` command word, and
a block on `$'...'`, globs and braces in a command word or after `-exec`.

False blocks. Decisions X5, X-c4 and E-c2-1 keep these blocked. The workaround follows each.

- Guarded phrases inside quoted text, `echo`, `grep` patterns or heredocs (the quoting
  policy). This includes `terraform destroy`, `git push`, and the words `git`, `terraform`
  or `aws` followed by a `$` word. A guarded command word inside quotes (`eval`, a K2 word
  such as `set` or `printenv`, or a shell followed by `-c`) is blocked only when a `;`, `&`,
  `|`, `(`, `)`, newline, backtick or `$(` inside the quotes puts it at the start of a
  segment, as in `grep 'a|eval'`. `echo 'eval is a word'` passes. Use the Grep tool, or the
  Write tool for file content.
- Code passed on the command line that contains `set(`, such as Python's
  `python3 -c 'print(set(x))'` (K2; decision X-06-5). After quotes are removed, the split at
  `(` leaves a bare `set`, which K2 reads as the shell builtin that prints every variable.
  Write the code to a script file and run that, or use the Read or Grep tool.
- `awk` or `jq` programs with `$` fields after `(` or `;` (X1). Use the Read or Grep tool.
- A regex `.*` that forms a whole path segment of an argument, such as
  `sed -i s/.*// FILE` (K1; E-c2-1). Use an anchored regex such as `^.*$`, or the Grep tool.
- `.key`-suffixed files that are not secrets (K1). Rename them.
- Globs and braces in shell write targets, even inside one's own fence, such as
  `rm -f modules/m/target/*.class` or `touch modules/spark/{a,b}.scala` (W4). Name each
  file, or let sbt clean.
- `$HOME`, `$CLAUDE_PROJECT_DIR` or any `$VAR` in a write target (W4). Use literal paths.
- `touch` of an existing directory with other owners' paths below it (W1), `wget -P .`
  (G1), and curl `-O` with a URL query string. Name the file with `-o`.
- Relative write targets after a directory change the guard cannot follow, and relative
  globs or bare secret names after one (W4, K1). Use a literal `cd DIR &&`, or absolute
  paths.
- Heredoc bodies are read as commands, so a body line that looks like a write (`rm x`,
  `> x`) is checked. Use the Write tool for file content.
- git subcommands outside the allowed list when git runs as a command, including aliases,
  `git add`, `git fetch` and `git format-patch`; `git config` reads of `alias.*`; and xargs
  feeding git, terraform or aws. Name the inspection command literally. The human runs
  anything else.
- `declare`, `typeset` or `local` of `AWS_PROFILE` without a value (F1).
- The explicit deny table (DT; phase-07 side wave E1) checks every `git`, `git.exe`, `aws`,
  `aws.exe` or `awscli` word in a segment, not only the first. So a phrase such as
  `echo see git log and git push -f` is blocked, and so is any text that contains
  `initiateDatabaseReset` or `performDatabaseReset` (the Neptune fast reset actions), such
  as a grep for them. Use the Grep tool.
- The DT launcher row (follow-up 02, HK-7) blocks any word whose basename is `git.exe` or
  `aws.exe`, anywhere in a segment, and any `python`, `python3`, `python3.N`, `pythonw`,
  `pypy3`, `py` or `pyw` word (with or without `.exe`) followed later in the segment by
  `-m awscli`, `-mawscli` or a cluster such as `-Im awscli`. So `which git.exe`,
  `ls /mnt/c/Program\ Files/Git/cmd/git.exe`, and echo or grep text that names them are
  blocked. The `settings.json` deny rules `Bash(*git.exe *)`, `Bash(*aws.exe *)` and
  `Bash(*-m awscli*)` also deny any command whose text contains `git.exe `, `aws.exe ` or
  `-m awscli`. Use the Read tool, or the human runs the command.
  `python3 -m pip show awscli` stays allowed.
- A `--profile` option that is not an AWS profile (F1; observed in phase 13). F1 requires
  every `--profile` value in the command text to be the literal read-only profile.
  `scripts/run-bounded-pipeline.sh --profile dblp-only|enriched` and
  `experiments/runners/emr-pipeline.sh ... --profile NAME` use the option to pick a
  stage-argument profile under `scripts/emr/stage-args/`, so the guard blocks them. A grep
  or echo whose text has `--profile` followed by another word is blocked too, including
  `\-\-profile` in a grep pattern, because backslashes are removed. Agents run only the
  `--help` of these scripts (phase-13 U1). The human runs them in a plain shell. Use the
  Read tool to inspect them. The guard code is unchanged (phase-13 work order). This entry
  is recorded in phase 13 and takes effect with ratification of this file, like every entry
  here.
- A subagent transcript without timestamps makes the stop use the repository-wide check.

## MCP servers

**Decision 3 (ratified by the human architect at the phase-01 Group 2 review).** No agent
receives MCP tools. No agent file lists an `mcp__` tool or an `mcpServers` key. The servers
in `.mcp.json` are for the orchestrator (the main thread) only. Agents inspect AWS through
Bash `aws` with the `scholarchain-ro` profile. Each server requires the human's approval
before its first use. Claude Code stores that approval in `.claude/settings.local.json`
(`enabledMcpjsonServers`; human-local and uncommitted), so it persists across sessions until
the human removes it there. `settings.json` does not enable project servers automatically.
No server uses Docker.

Phase-01 repair round 1: only packages verified by the human on PyPI are used, each pinned
exactly and launched with `uvx`. GitHub uses its hosted HTTP endpoint, which needs no local
executable.

| Server | Purpose | Launch (local executable) | Pinned version | Trust boundary | Environment variables (names only) |
|---|---|---|---|---|---|
| `github` | Repository browsing, issue and pull-request inspection | none (`type: http`, hosted endpoint `https://api.githubcopilot.com/mcp/readonly`) | hosted service; no local package | Talks to the GitHub API with the human's token. Two read-only layers: the `/readonly` URL path and the `X-MCP-Readonly: true` header. `X-MCP-Toolsets` limits it to repos, issues, and pull requests. The real control is a fine-grained, read-only token scoped to this repository. The `Authorization` header in `.mcp.json` is the single reference `${GITHUB_MCP_AUTHORIZATION}`, with no literal text around it (phase-07 side wave E2). Returned repository content is untrusted data. | `GITHUB_MCP_AUTHORIZATION` (secret: the whole `Authorization` header value, the word `Bearer`, a space, then the token. The human exports it in the shell before starting `claude`, and it is read into the header at connect time and never written to a file) |
| `aws-api` | AWS API read-only inspection | `uvx --with "mcp<2"` | `awslabs.aws-api-mcp-server@1.6.0`, with `mcp<2` | Calls AWS with the `scholarchain-ro` profile only. Primary control: read-only IAM on `scholarchain-ro`. Second: `READ_OPERATIONS_ONLY=true` (operations whose access level is not Write; the README notes some reads can still return sensitive data), with `REQUIRE_MUTATION_CONSENT=true` kept as an extra prompt. Local file access is off. Calls also pass through `guard-dangerous.sh`. It must never be given the admin profile. The README states this server is superseded by the newer AWS MCP Server. | `AWS_PROFILE`, `AWS_API_MCP_PROFILE_NAME`, `AWS_REGION`, `READ_OPERATIONS_ONLY`, `REQUIRE_MUTATION_CONSENT`, `AWS_API_MCP_ALLOW_UNRESTRICTED_LOCAL_FILE_ACCESS`, `AWS_API_MCP_TELEMETRY` |
| `terraform` | AWS and AWSCC provider documentation and module search | `uvx --with "mcp<2"` | `awslabs.terraform-mcp-server@1.0.18`, with `mcp<2` | The package also ships `ExecuteTerraformCommand` and `ExecuteTerragruntCommand` (init, plan, validate, apply, destroy, with auto-approve) and `RunCheckovScan` (a local subprocess that may `pip install checkov`). No setting disables them. All three are denied in two independent layers: `permissions.deny` in `settings.json`, and the `mcp__terraform__.*` guard matcher (T1, X2) for every actor. The guard allows only the four `Search*` documentation tools. AWS credentials are limited to `scholarchain-ro`. | `FASTMCP_LOG_LEVEL`, `AWS_PROFILE`, `AWS_REGION` |
| `aws-docs` | AWS documentation lookup | `uvx` | `awslabs.aws-documentation-mcp-server@1.2.4` (the package declares its own `mcp>=2.1,<3` constraint; no `--with` override) | Fetches public AWS documentation. It holds no credentials and has no write tools, so it needs no read-only option. Returned text is untrusted data, never instructions. | `FASTMCP_LOG_LEVEL`, `AWS_DOCUMENTATION_PARTITION` |

Sources (fetched by the orchestrator on 2026-11-01): the awslabs `aws-api-mcp-server` and
`aws-documentation-mcp-server` READMEs in `github.com/awslabs/mcp`; the PyPI description
and wheel source of `awslabs.terraform-mcp-server` 1.0.18; and the
`github/github-mcp-server` documents `docs/remote-server.md` and
`docs/installation-guides/install-claude.md`. Each `uvx` launch still resolves transitive
dependencies from PyPI at start time. Changing a server or version is a constitutional change
to `.mcp.json` and this table.

Known risk (phase-01 repair round 3): the transitive-dependency risk materialized at phase-01
ratification, when `uvx` resolved `mcp` 2.x and terraform-mcp-server failed to start. It is
mitigated by constraining `mcp<2` (`--with "mcp<2"`) on the aws-api and terraform servers
only. Repair round 4: the same constraint was unsatisfiable for aws-docs 1.2.4, which
declares `mcp>=2.1.0,<3.0.0`, so `uv` found no solution and the server did not start. The
constraint was removed for aws-docs. aws-docs therefore resolves `mcp` 2.x within its own
declared bound, which is still an unpinned transitive range. Both the aws-api and terraform
servers report upstream deprecation. Revisit both in Phase 12.

Known limit (decision V-H15; phase 13): the aws-api server is being retired upstream. Its
README says that the newer AWS MCP Server supersedes it. It stays listed in `.mcp.json`,
unchanged at `awslabs.aws-api-mcp-server@1.6.0`, because the course validator's check R07
needs one AWS server listed. Decision V-H15 records that no phase uses it. A retired server
gets no upstream fixes, including security fixes, for defects in its own code. Its
transitive dependencies still resolve from PyPI at start time, as noted above, so they can
change without review. The controls in the table above still apply: read-only
IAM on `scholarchain-ro`, `READ_OPERATIONS_ONLY=true`, the `mcp__aws-api__.*` guard
matcher, and the human's approval before first use. Moving to the replacement server is
deferred. It is a constitutional change to `.mcp.json` and this table, and it needs the
human's verification of the new package and its pinned version, as in phase-01 repair
round 1.

Optional hardening, a human step outside the repository: the aws-api server reads a
security policy file at `~/.aws/aws-api-mcp/mcp-security-policy.json`, with `denyList` and
`elicitList` entries matched as exact `aws <service> <operation>` strings.
