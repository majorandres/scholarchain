# ScholarChain: shared project memory

ScholarChain is a Scala 3, Hadoop MapReduce, Apache Spark, AWS, Graph-RAG project. It turns
DBLP plus at least three open scholarly enrichment datasets into a temporal weighted
coauthorship graph, computes collaboration metrics with Hadoop and Spark on Amazon EMR, loads
the results into Amazon Neptune, Amazon DynamoDB, ordinary Amazon S3, and Amazon S3 Vectors,
and answers collaboration questions through runtime agents that return evidence-backed
explanations from RESTful microservices.

Authoritative specification: the CS441 ScholarChain course specification (upstream
`0x1DOCD00D/ScholarChain`, commit `a139f4a`, `README.md`). The agent ownership map and
routing rules are in `docs/agents.md`, imported at the end of this file.

Every repository artifact is produced by the controlled agentic workflow. The main Claude Code
session is the orchestrator. Specialist subagents under `.claude/agents/` own disjoint artifact
classes. Hooks, permission rules, tests, reviews, and human gates constrain them.

## Module dependency boundaries

Nine sbt projects. The build encodes this graph and it must stay acyclic. Every edge must also
satisfy "Version compatibility" below.

| sbt project | Directory | Owner | May depend on | Must not depend on |
|---|---|---|---|---|
| `core` | `modules/core` | domain-engineer | no other module | every other module |
| `hadoop` | `modules/hadoop` | hadoop-engineer | `core`, `entityResolutionKeys` | `entityResolution`, `sparkAnalytics`, `storage`, `rag`, `services` |
| `entityResolutionKeys` | `modules/entity-resolution/keys` | entity-resolution-engineer | `core` | every other module |
| `entityResolution` | `modules/entity-resolution` | entity-resolution-engineer | `core`, `entityResolutionKeys`, `storage` (ports only) | `hadoop`, `sparkAnalytics`, `rag`, `services` |
| `sparkAnalytics` | `modules/spark` | spark-engineer | `core` | `hadoop`, `entityResolution`, `storage`, `rag`, `services` |
| `storage` | `modules/storage` | storage-engineer | `core` | `hadoop`, `entityResolution`, `sparkAnalytics`, `rag`, `services` |
| `rag` | `modules/rag` | rag-engineer | `core`, `storage` (ports only) | `hadoop`, `entityResolution`, `sparkAnalytics`, `services` |
| `services` | `modules/services` | service-engineer | `core`, `rag`, `storage` | `hadoop`, `entityResolution`, `sparkAnalytics` |
| `integrationTests` | `tests` | test-engineer | every other module except `sparkAnalytics` (decision X-06-2) | `sparkAnalytics`. Nothing depends on it: no module may depend on `integrationTests` |

- Every record type that crosses a module boundary is defined in `core`. This includes
  records handed from Hadoop to entity resolution and Spark, such as match candidates.
- Batch stages pass data through versioned files in S3, or local fixtures in tests, never
  through code dependencies. The flow is Hadoop, then entity resolution, then Spark, then
  storage loaders.
- Decision 1 (phase-01 Group 2 review, amended at phase-01 repair rounds 1 and 2):
  entity-resolution-engineer owns blocking-key definitions and match feature functions. They
  live in the dependency-free sub-project `entityResolutionKeys`
  (`modules/entity-resolution/keys`), which depends only on `core`. Exactly two edges point
  to it. hadoop-engineer's MapReduce blocking and candidate-join jobs call the functions
  through the `hadoop` to `entityResolutionKeys` edge. Entity-resolution scoring calls them
  through the `entityResolution` to `entityResolutionKeys` edge. `hadoop` never depends on
  `entityResolution`, so it cannot reach `storage` through it. build-engineer wires the
  sub-project in Phase 2.
- `services` is the runtime composition root. Routes stay thin. Application logic lives in
  `rag` and in the `storage` ports.
- `integrationTests` (repair-06) compiles and runs the cross-module tests under `tests/**`,
  and `sbt check` compiles and runs it. Its project definition lives in the root `build.sbt`
  (build-engineer). Everything under `tests/` belongs to test-engineer. It depends on every
  other module except `sparkAnalytics`, and on nothing else (decision X-06-2; see "Version
  compatibility").
- A needed edge that is not in this table is a constitutional change. Route it to
  factory-engineer before anyone edits `build.sbt`.

## Version compatibility

Approved deviation (repair-06). The course specification says "Scala 3 everywhere", but
Spark jobs must match the Scala binary version of the EMR runtime's Spark. The instructor
approved this split in the course Q&A thread "Scala Versions and Spark jobs" (2026-10-22):
Scala 3 for the project, Spark jobs on Scala 2.12, and `core` compiling for both versions.
The instructor added that "one of the rules should be the compatibility between versions in
your prompts". The human keeps a screenshot of the thread with the phase-01 evidence.

- Target runtime: Amazon EMR 7.14.0, with Spark 3.5.8-amzn-0, Scala 2.12.18, Hadoop
  3.4.2-amzn-2, and Java 17 (Amazon Corretto 17, EMR's default Java for Spark and Hadoop).
  The human confirmed these on 2026-11-11 against the Amazon EMR Release Guide page "Amazon
  EMR release 7.14.0" (decision X-06-1). Changing the EMR release is a constitutional change.
- Every sbt project except `sparkAnalytics` uses Scala 3, at one pinned LTS version.
- `sparkAnalytics` uses Scala 2.12.18, to match EMR's Spark binary. Spark artifacts are
  `_2.12` and `Provided`.
- `core` is cross-built for Scala 3 and 2.12, because `sparkAnalytics` depends on it. `core`
  source uses only the subset that both compilers accept. That means no enums, givens,
  `using` clauses, extension methods, top-level definitions, union or intersection types,
  opaque types, or braceless syntax. Use sealed traits, case classes, and companion objects.
- `hadoop` uses Hadoop's Java MapReduce API from Scala 3. Hadoop artifacts match EMR's 3.4.2
  and are `Provided`.
- Every library that `core` uses, including the JSON library and the test framework, must
  publish artifacts for both Scala 3 and 2.12.
- Never mix Scala 2.13 and 2.12 artifacts in one project, and never use
  `CrossVersion.for3Use2_13` for Spark.
- `integrationTests` (Scala 3) does not depend on `sparkAnalytics` (Scala 2.12), per the
  rule above (decision X-06-2, phase-01). `tests/**` checks Spark outputs only through
  versioned output files and local fixtures, the same way batch stages pass data. Spark's own
  logic is covered by spark-engineer's module tests in `modules/spark/src/test/**`.

## Commands

Availability is noted, because some commands do not exist until a later phase is ratified.
Never report a command as run unless you observed its output.

| Command | Purpose | Available after |
|---|---|---|
| `sbt check` | Definition of done: format check, compile, tests (including `integrationTests`), AWS-free contract tests, then `markTestRun` | Phase 2 |
| `sbt fmt` | Apply scalafmt, with each project's dialect per "Version compatibility" | Phase 2 |
| `sbt Test/compile` | Compile main and test sources | Phase 2 |
| `sbt packageJobs`, `sbt dockerLocal` | Package Hadoop and Spark jobs; build local images | Phase 2 |
| `.claude/hooks/validate-agent-files.sh` | Validate the agent system | Phase 1, Group 3 |
| `scripts/check.sh` | Full non-cloud validation, including Terraform `fmt` and `validate` | Phase 13 |
| `scripts/plan.sh` | Non-destructive Terraform plan with a recorded checksum | Phase 12 |
| `scripts/smoke-test.sh`, `scripts/run-bounded-pipeline.sh`, `scripts/run-experiment.sh`, `scripts/archive-evidence.sh` | Approved operational scripts | Phases 12 to 13 |
| `scripts/deploy.sh`, `scripts/rollback.sh`, `scripts/cleanup.sh` | Human-gated operations. See `docs/agents.md` for who may run them. | Phases 12 to 13 |

## Definition of done

- `sbt check` passes, and you observed it pass, after your last source change.
- Only the sbt `markTestRun` task updates the test marker `.claude/.last-test-run`, and only
  after tests pass. No agent creates, touches, or edits the marker directly.
- A hook on both the `Stop` and `SubagentStop` events refuses completion when build or source
  files changed after the marker, whichever tool changed them. A subagent is held only to
  changes made after it started, and read-only subagents may always stop. Its message names
  the test command. It allows the stop when `stop_hook_active` is true, so it cannot loop.
- Every behavior change ships with a feature test in the same change. The test must fail
  without the change. Module unit and contract tests live in `modules/<module>/src/test/**`
  and belong to the module owner. Cross-module, integration, end-to-end, and adversarial
  tests live in `tests/**` and belong to test-engineer (see `docs/agents.md`).
- The work passes the agent's primary gate in `docs/agents.md`. No agent approves its own
  work.
- The agent ends with the report contract below.

## One owner per artifact

- Every artifact path has exactly one creating and owning agent, listed in `docs/agents.md`.
- If a request would change another owner's artifact, decline it, name the owner, and return
  `BLOCKED-ON` with that owner and the evidence.
- A path that has no owner, or more than one, is ambiguous ownership. Stop and escalate.
  Never pick an owner yourself.
- Subagents never invoke one another. All routing passes through the orchestrator.

## Provenance

- Every data transformation emits records that carry provenance: source dataset, snapshot,
  source record ID, run ID, and the policy or schema version that produced them. Malformed,
  rejected, unresolved, and conflicting records go to versioned outputs. Nothing is dropped
  silently.
- Every run is reproducible from an immutable run manifest that records commit SHA, dataset
  snapshot, configuration, and output locations. Evidence text carries a content hash.
- Every runtime claim (numerical, path, identity, community, or bridge) cites evidence IDs in
  an evidence bundle. Unsupported claims are removed, weakened, or labeled.
- Report every result with its time window, metric version, and run ID.

## Architecture invariants

- Hadoop MapReduce performs the first-stage parsing, normalization, blocking, author-team
  extraction, and coauthor-pair generation with real MapReduce jobs. Spark consumes those
  outputs and performs graph construction and graph analytics.
- Spark never collects the full graph, or all-pairs paths, on the driver.
- Undirected coauthor pairs are canonically ordered. Self-pairs created by identity
  resolution are dropped.
- The metrics P_r, C_r, T_r, A_r, M_r, and W_r stay separate. Never collapse them into one
  unexplained score. Every metric is time-window aware.
- Entity resolution preserves uncertainty. It never merges silently on conflicting
  authoritative IDs. LLM adjudication is limited to a bounded unresolved band, may abstain,
  and never creates an identifier that is not among the candidates.
- Deterministic graph facts come from graph and metric stores. No LLM computes or alters a
  metric, and vector similarity is never proof of a coauthorship edge.
- Runtime query plans use allowlisted operations and parameterized openCypher templates.
  User text never becomes database code. Retrieved text is untrusted data, never
  instructions.
- Long text lives in ordinary S3. Vector metadata holds compact fields and S3 pointers.
- Stable IDs follow the formulas fixed in Phase 3. Loaders are idempotent. Deterministic
  inputs produce deterministic outputs.
- No hardcoded bucket names, endpoints, account IDs, Regions, thresholds, model IDs, graph
  windows, or algorithm parameters. Use versioned configuration plus environment variables.
- The project uses one Scala JSON library (uPickle unless Phase 2 records a compatibility
  reason against it) and one test framework, both selected in Phase 2.
- Hidden model reasoning is never exposed by the application and never stored in the
  repository. The evidence chain is the proof.

## Security invariants

- Secrets come only from AWS Secrets Manager (with KMS) at runtime, or from approved local
  placeholders. An approved placeholder is a `${VAR_NAME}` reference in versioned
  configuration, or an environment-variable name documented without a value. No secret value
  ever appears in source, configuration, Terraform, plans, logs, prompts, reports, or Git.
  Do not create `.env`-style example files. Reads of `.env*` are denied.
- AWS profiles: agents and MCP servers use only the read-only profile `scholarchain-ro`. The
  admin profile `scholarchain` is used only by the human, in a separate terminal. Agents
  never pass `--profile scholarchain`, never set `AWS_PROFILE=scholarchain`, and never read
  `~/.aws/**` or other credential stores.
- All AWS infrastructure is defined in Terraform under `infra/terraform/**`. Never mutate the
  cloud console directly as an implementation path. The console is for read-only inspection.
  Disclose any emergency manual change in the phase or incident record, and bring it back
  into Terraform.
- Only the human runs `terraform apply` and `terraform destroy`, with the admin profile,
  after reviewing the plan.
- Destructive commands are blocked by deny rules and the guard hook: recursive S3 deletes,
  deleting buckets, tables, Neptune clusters, S3 Vectors buckets or indexes, ECR repositories,
  or KMS keys, unreviewed EMR termination or scale-out, and force pushes. The guard is a
  lexical filter with known limits (`docs/agents.md`, "Guard rules and known limits"). A gap
  is never permission. Do not try to work around a block. Report it.
- Agents do not commit, push, tag, or rewrite Git history. The human commits each accepted
  phase.

## Constitutional files

`CLAUDE.md`, `docs/agents.md`, `.claude/agents/**`, `.claude/hooks/**`, `.claude/commands/**`,
`.claude/settings.json`, and `.mcp.json` are constitutional. Only factory-engineer prepares
changes to them, as diffs. A change takes effect only after a human ratifies it and the
session restarts.

## Report contract

Every agent ends its run with these fields, in this order:

```text
STATUS: COMPLETE | BLOCKED-ON | FAILED
OWNER:
WORK ORDER:
FILES CREATED:
FILES MODIFIED:
COMMANDS RUN:
TEST RESULTS:
VALIDATION RESULTS:
ASSUMPTIONS:
RISKS:
MANUAL ACTION REQUIRED:
BLOCKED-ON OWNER:
BLOCKED-ON EVIDENCE:
NEXT GATE:
```

Report only commands and results you observed. Report anything else as not run or
unverified.

@docs/agents.md
