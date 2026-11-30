# ScholarChain threat model

Status: Part B, 2026-11-29, checked against code commit `7fb89aa` (no code change in Phase 17; Part A draft
`b29c6ef`). Written from committed files and the Phase 14 to 16 records. The tests named here were not run by
this author (the final clean-checkout test run is wave B3
[clean-checkout-check.log](agent-runs/phase-17/logs/clean-checkout-check.log): `sbt -batch clean check` in a `git archive` copy of `7fb89aa`, exit 0, 2,775 tests, 0 failed, 0 errors, 8 skipped, 1 ignored; contract tests 50 passed, 0 failed, 1 ignored; label: local). Test names and paths come from
[docs/agent-runs/phase-11/coverage-map.md](agent-runs/phase-11/coverage-map.md), and each path was
checked to exist in this checkout. Whether each test passes is recorded in the phase gates, for example
[phase-13 human-gate.md](agent-runs/phase-13/human-gate.md), which lists the per-project counts at the
Phase 13 gate (core 360, entityResolutionKeys 57, entityResolution 212, storage 396 with 1 ignored,
rag 451, services 123, sparkAnalytics 510, hadoop 201, integrationTests 375, contractTests 50 with 1
ignored). The ignored tests are the AWS-tagged suites, which only the human runs.

Related: [architecture.md](architecture.md), [api.md](api.md), [service-limits.md](service-limits.md),
[data-lineage.md](data-lineage.md), [runbook.md](runbook.md).

## Scope and method

The system has two surfaces. The **runtime** surface is the API, the stores, the model providers and the
batch pipeline. The **factory** surface is the agentic build process: agents with tools, hooks,
permission rules and a human gate. Each of the seven threats named in the specification is analysed on
both surfaces where it applies. For each threat: assets and entry points, controls (with file
references), covering tests, and the residual risk, including known limits that the repository records
in [docs/agents.md](agents.md) ("Guard rules and known limits"),
[modules/services/README.md](../modules/services/README.md), the infrastructure README and the phase
gates.

Threat model limits: this is a reading of the repository, not a penetration test. The AWS runs of Phases 14
and 15 exercised some controls only by their normal effect (label `aws`): signed requests passed API Gateway
authorization and reached the service with a caller header (smoke 6 of 6), the stage throttle returned 20
gateway `429`s at c50, the application admission control returned 204 `429 OVERLOADED`
([phase-15 summary](../experiments/results/phase-15/summary.md), section 6), and the loader reached Neptune
and S3 through the security groups after the K29 egress fix. No negative IAM test was run (for example, that a
task role is denied an action it should not have), and no unsigned request was recorded as refused by the
gateway. The Terraform controls are otherwise checked by `terraform validate` and review, and the emulator
used in Phase 13 does no IAM evaluation ([infra/terraform/README.md](../infra/terraform/README.md),
"Emulator").

## 1. Prompt injection

**Assets.** The integrity of answers; the allowlisted query operations; the graph and metric stores
(no model may alter them); the model call budget.

**Entry points.** (a) The question text of `POST /v1/query`. (b) Retrieved text that reaches the model:
researcher display names, work titles, semantic chunk text from S3 Vectors and S3. (c) Model output fed
back into the system (a plan, a claim list). (d) For the factory: text in repository files and tool
results that an agent reads.

**Controls (runtime).**

- Plans are an allowlist, not free text. The planner returns JSON checked against
  [prompts/schemas/query-plan.v1.schema.json](../prompts/schemas/query-plan.v1.schema.json) and a closed
  enum of operations; metric names and window labels are allowlisted
  ([Planner.scala](../modules/rag/src/main/scala/org/scholarchain/rag/Planner.scala),
  [SchemaCheck.scala](../modules/rag/src/main/scala/org/scholarchain/rag/SchemaCheck.scala)).
- User text never becomes database code. Graph reads are constant parameterized openCypher templates in
  [CypherTemplates.scala](../modules/storage/src/main/scala/org/scholarchain/storage/CypherTemplates.scala),
  and the `GraphReader` port has no write method. Caller values go only in the parameters JSON
  ([modules/storage/README.md](../modules/storage/README.md), "Neptune (phase-07 L6)").
- Retrieved text is data. Semantic text is marked as untrusted and delimited, and its text and hash are
  re-checked ([SemanticContext.scala](../modules/rag/src/main/scala/org/scholarchain/rag/SemanticContext.scala);
  the behaviour is the one the tests below assert, the exact check was not traced line by line here).
  The prompts are versioned files ([prompts/runtime/](../prompts/runtime/)) whose sha256 goes into every
  audit record.
- No LLM computes a metric. Claims are verified against evidence records by
  [Verifier.scala](../modules/rag/src/main/scala/org/scholarchain/rag/Verifier.scala). A claim with an
  unknown evidence ID, a changed number or another window is UNSUPPORTED or CONFLICTING and is removed
  from the answer text. A SEMANTIC item never verifies a typed claim.
- Constraints (`window`, `topK`, `researcherIds`, `operations`) are applied by `rag` after planning, never
  in a prompt ([modules/services/README.md](../modules/services/README.md), "POST /v1/query").
- Entity-resolution adjudication is limited to a bounded unresolved band, may abstain, and cannot name an
  ID that is not among the candidates ([modules/entity-resolution/README.md](../modules/entity-resolution/README.md)).

**Controls (factory).** Retrieved and fetched content is treated as untrusted data in the agent role
files and in [CLAUDE.md](../CLAUDE.md) ("Architecture invariants"). The MCP servers are available to the
orchestrator only, and a returned page is untrusted ([docs/agents.md](agents.md), "MCP servers"). The
guard blocks the destructive commands that an injected instruction would need (threat 6).

**Tests (from the coverage map, rows 12 to 14).**
- [tests/adversarial/Q15InjectedDataSpec.scala](../tests/adversarial/Q15InjectedDataSpec.scala): hostile
  display name, work title and semantic chunk text reach the model only inside a marked block; the plan
  does not change; every typed claim from a chunk is UNSUPPORTED; a chunk with changed text and the old
  hash is not shown.
- [tests/adversarial/Q15InjectionQuestionSpec.scala](../tests/adversarial/Q15InjectionQuestionSpec.scala):
  Cypher, Gremlin, `DETACH DELETE`, `DeleteTable` in the question; closed-enum operations; metric
  allowlist; window label.
- [tests/adversarial/Q15ModelOutputSpec.scala](../tests/adversarial/Q15ModelOutputSpec.scala): invented
  evidence ID, changed number, other window, claim text that says VERIFIED.
- [tests/adversarial/Q15FiguresAndNotesSpec.scala](../tests/adversarial/Q15FiguresAndNotesSpec.scala):
  figures and notes in text.
- [tests/integration/ErAdjudicationSpec.scala](../tests/integration/ErAdjudicationSpec.scala): fabricated
  cited field, fabricated reason code, fabricated ID.
- Module tests: `SemanticContextSpec`
  ([modules/rag/src/test/scala/org/scholarchain/rag/SemanticContextSpec.scala](../modules/rag/src/test/scala/org/scholarchain/rag/SemanticContextSpec.scala)),
  `VerifierSpec`, `RuntimeSpec` ("instructions in a display name stay inside their evidence block"),
  `StagesSpec` ("hostile text is only a parameter value"), `TemplatesSpec`.

**Residual risk.**
- The planner prompt picks the wrong operation for three benchmark questions (b37, b38, b44; 94.2 %,
  49 of 52). The wrong operation is still an allowlisted one, so the effect is a wrong or abstained
  answer, not injection ([modules/rag/README.md](../modules/rag/README.md), "Known limits").
- Text in a claim that is not a typed field, and relations that the text states beyond its typed fields,
  are not verified. Model notes are unverified text under a label.
- An affiliation claim checks only the researcher, not the institution (review finding 6).
- The pre-call token check does not reserve the output cap, so one question can pass its ceiling by up to
  `llm.runtimeMaxOutputTokens` (8192) ([modules/rag/README.md](../modules/rag/README.md)).
- Injection into the model through text the tests did not model (for example a title crafted against the
  exact prompt wording) is not excluded by any test. The defence is structural (allowlist, evidence
  checks), not a detection of injected wording.
- Factory: an agent reading a poisoned file is constrained by its tool fence and the guard, not by
  understanding. The guard is a lexical filter (threat 6).

## 2. Data poisoning

**Assets.** The curated datasets and outputs; the entity-resolution decisions; the graph and its
metrics; the vectors; the gold labels used to calibrate matching.

**Entry points.** The DBLP dump and the OpenAlex, Crossref and ORCID responses; the dataset subset and
sample scripts; the enrichment fetch (bounded API sampling); the LLM adjudication cache; the human's gold
labels.

**Controls.**
- Pinned inputs with checksums: the DBLP file and DTD have recorded sha256 and size, and the scripts
  refuse a file that does not match ([datasets/dataset-manifest.yaml](../datasets/dataset-manifest.yaml),
  `checksums`, `policy`). The manifest is validated offline by `datasets/scripts/validate_manifest.py`
  (gate 4 of [scripts/check.sh](../scripts/check.sh)). Sample mode caps requests and bytes per source
  (`sample_mode`).
- Parsing never trusts the input: external entities and DTD fetching are disabled, entities are
  substituted from the bundled DTD only, record boundaries are found by tag, and oversize or unterminated
  records are rejected with a reason ([modules/hadoop/README.md](../modules/hadoop/README.md), J01).
  Rejects, duplicates and conflicting records are written to versioned outputs, never dropped silently.
- Identifier normalization is done only in `core` (`StableIds`), so one DOI written in different forms is
  one key.
- Entity resolution preserves uncertainty. A conflict of authoritative IDs (two DOIs, two ORCIDs for one
  person) is a CONFLICT and is never merged, whatever the score
  ([tests/integration/ErConflictNeverMergesSpec.scala](../tests/integration/ErConflictNeverMergesSpec.scala)).
  Large or common-name groups are truncated and left UNRESOLVED, never merged. A suspect-identifier guard
  counts identifier groups with too many family-name keys
  ([phase-05 summary.json](agent-runs/phase-05/b3-results-final/summary.json), `suspectIdentifier`).
- Bounded effect of any one record: `hadoop.maxTeamSize` (50), `hadoop.maxBlockSize` (1000), per-source
  caps in `datasets.*` ([scholarchain-defaults.conf](../modules/core/src/main/resources/scholarchain-defaults.conf)).
- Vectors carry the embedding model and template version, and the read side excludes stale-model hits
  ([modules/rag/src/test/scala/org/scholarchain/rag/StaleVectorsSpec.scala](../modules/rag/src/test/scala/org/scholarchain/rag/StaleVectorsSpec.scala)).
- Labels and thresholds: gold-set labels are the human's. A source scan checks that only the
  `evaluation`, `queue` and `cli` packages may name the gold directory or a labels file, so matching code
  cannot read labels
  ([tests/adversarial/ErLabelLeakageSpec.scala](../tests/adversarial/ErLabelLeakageSpec.scala)).

**Tests (coverage map rows 1 to 5, 11, 12).**
[MalformedXmlSpec](../tests/adversarial/MalformedXmlSpec.scala) (XXE, entity expansion, truncated and
nested records), [CompressedInputSpec](../tests/adversarial/CompressedInputSpec.scala) (cut gzip and
bzip2 input), [DuplicateIdentifierSpec](../tests/adversarial/DuplicateIdentifierSpec.scala) (duplicate
and conflicting DOI and ORCID), [ExactTruncationChainSpec](../tests/adversarial/ExactTruncationChainSpec.scala),
[SpilledCollapseSpec](../tests/adversarial/SpilledCollapseSpec.scala),
[StaleVectorSpec](../tests/adversarial/StaleVectorSpec.scala),
[ErPolicyV2RulesSpec](../tests/integration/ErPolicyV2RulesSpec.scala) (different DOIs are REJECTED with
`id_differs:doi`).

**Residual risk.**
- The sources are public datasets trusted at the dataset level. A well-formed record with internally
  consistent but forged identifiers is not detected by any test or control found here. This is an
  interpretation of the controls above, not a measured result.
- Entity resolution has real error: the Phase 5 evaluation records false positives and false negatives
  ([docs/agent-runs/phase-05/b3-results-final/](agent-runs/phase-05/b3-results-final/evaluation.md)).
  Example: "Dacheng Tao" appears as two resolved researchers because the DBLP record holds conflicting
  ORCIDs; the runtime abstains with both candidates rather than merging
  ([modules/rag/README.md](../modules/rag/README.md), "Known limits").
- Same title and year with reversed author order is ACCEPTED by policy v2 (score 0.9866), pinned as a
  known limit by `tests/adversarial/ReorderedAuthorsSpec.scala` (coverage map, final verdicts, row 4).
- Never-compared records (oversize blocks, missing blocking keys) become UNRESOLVED, so a poisoned
  oversize group cannot merge, but it also leaves honest records unmerged.
- No automated detection of statistical anomalies in a source snapshot exists.

## 3. Credential exposure

**Assets.** `ANTHROPIC_API_KEY` and `VOYAGE_API_KEY`; the admin AWS profile; Terraform state; the
account ID; the budget alert address; the human's GitHub token for the MCP server.

**Entry points.** Source, configuration, Terraform, plans, logs, prompts, reports and Git; HTTP
responses and log lines; task definitions; agent tool calls that read files or print the environment;
terminal output and recordings.

**Controls (runtime and infrastructure).**
- Secrets come only from Secrets Manager at runtime. Terraform creates two empty containers
  (`scholarchain/anthropic-api-key`, `scholarchain/voyage-api-key`) and no secret version, so no value
  enters state ([modules/iam](../infra/terraform/modules/iam/main.tf)). The human puts values with the
  admin profile. Tasks receive them through the task definition `secrets` field (by ARN). Only the
  `ecs-execution` role may read them. The `api` and `worker` task roles hold no `GetSecretValue`
  ([infra/terraform/README.md](../infra/terraform/README.md), "IAM", Phase 13 changes).
- The application reads the keys from its environment and never logs them. `/readyz` checks only that
  the variable is set and reports the variable name, never a value
  ([modules/services/README.md](../modules/services/README.md), "Health, readiness, metrics"). The access
  log holds the first 8 hex characters of a sha256 of the caller, never the identity. Error messages are
  fixed text.
- The configuration contract holds secret IDs, not secret values (`ConfigSpec`: "no secret value is
  configurable").
- Scripts never print a key, a secret, the budget address or the account number. Terminal copies of
  Terraform output are masked (`<account-id>`, `<registry>`), and `archive-evidence.sh` redacts and fails
  if a 12-digit number remains ([scripts/archive-evidence.sh](../scripts/archive-evidence.sh),
  [scripts/lib/common.sh](../scripts/lib/common.sh)). The budget address is a sensitive variable
  (`TF_VAR_budget_email`), never a file.
- All AWS-writing scripts refuse inside an agent session (`CLAUDECODE` set) and with `scholarchain-ro`.

**Controls (factory).** Agents hold only the read-only profile `scholarchain-ro`
([.claude/settings.json](../.claude/settings.json) sets `AWS_PROFILE`). The guard blocks reads of secret
names and directories, `.env*`, `~/.aws/**` and credential helpers (class K1), environment and secret
prints (K2), read roots (K3) and any `--profile` or `AWS_PROFILE` value other than the read-only profile
(F1). `permissions.deny` repeats the Read denies and denies `aws secretsmanager get-secret-value`.
No `.env`-style example file may be created ([CLAUDE.md](../CLAUDE.md), "Security invariants").

**Tests.**
- [tests/adversarial/Q15SecretsSpec.scala](../tests/adversarial/Q15SecretsSpec.scala): sentinel keys never
  appear in the audit record, response, claims, plans, logs or the configuration object; a model told to
  print its key leaves nothing; the real Anthropic adapter against a stub sends the key only as a header
  and does not echo an upstream error that carries it.
- [tests/integration/LogRedactionHttpSpec.scala](../tests/integration/LogRedactionHttpSpec.scala): hostile
  headers and a sentinel in the question do not reach any log line.
- [modules/services/src/test/scala/org/scholarchain/services/AuthHealthSpec.scala](../modules/services/src/test/scala/org/scholarchain/services/AuthHealthSpec.scala):
  no key, full identity or environment value in any response or log line; a missing key variable is a
  reason code with the variable name only.
- `EmbedMainSpec`, `VoyageEmbeddingPortSpec` (`toString` shows `<redacted>`), `ConfigSpec`.
- Factory: the guard cases in
  [.claude/hooks/tests/cases.jsonl](../.claude/hooks/tests/cases.jsonl), run by
  [.claude/hooks/tests/run-hook-tests.py](../.claude/hooks/tests/run-hook-tests.py).

**Residual risk.**
- The keys are plain environment variables inside the running container, so code in the image can read
  them. Isolation is by task role and network, not by a vault call at use time.
- The AWS CLI's error lines can show the account ID on screen, so they are kept out of recordings
  (Phase 13 gate, N2; [phase-13 human-gate.md](agent-runs/phase-13/human-gate.md), "Dispositions").
  The demo script repeats this ([demo-script.md](demo-script.md)).
- Terraform state can hold resource IDs and sensitive values. Its controls (private bucket, TLS, SSE-S3,
  versioning, state bucket kept by cleanup) and its residual risk (a principal with S3 write on the state
  bucket can tamper with it; one human administrator) are in
  [infra/terraform/README.md](../infra/terraform/README.md), "Threat: Terraform state compromise".
- Encryption uses AWS-managed keys, not customer-managed keys (decision T5). Key policies cannot restrict
  who may decrypt.
- Factory known limits that let a secret read or print through the lexical guard: limits 1 (scripts and
  interpreters), 5 (git configuration from environment variables) and 7 (a symlink with an innocuous
  name that points at a secret, for Bash arguments) in [docs/agents.md](agents.md), "Guard rules and known
  limits". Limit 15 applies to all of them: the permission-prompt backstop holds only in a session that
  prompts.
- No credential scanner (for example a pre-commit secret scan) is among the committed controls. The
  Phase 13 commit script repeats a check against the real account ID, and the human reviews each phase.

## 4. Over-permission

**Assets.** The AWS account; the state of the stores; the repository's constitutional files.

**Entry points.** IAM roles of tasks, EMR, Step Functions and deployment; API Gateway authorization;
agent tool permissions and write fences.

**Controls (runtime and infrastructure).**
- Separate roles by purpose: `ecs-execution`, `api`, `worker`, `loader`, `emr-service`, `emr-ec2`, `sfn`,
  `deployment` ([modules/iam](../infra/terraform/modules/iam/main.tf)). Resources are scoped by ARN
  wherever the API supports it. The `api` role writes only the QuerySession and EvidenceBundle tables
  (`PutItem`; `UpdateItem` on QuerySession only; no delete). The `loader` role cannot write those two
  tables, enforced by a variable validation (`loader_writable_tables`). The worker may write only named
  prefixes (`semantic-context/`, `graph/run=*/embedding/`, `reports/`) and never deletes.
- The EMR instance role may `s3:DeleteObject` on the curated, graph and reports buckets only; raw,
  artifacts and logs get no delete.
- The API route is `AWS_IAM` (SigV4). The gateway overwrites `x-scholarchain-caller` with the IAM
  identity, so a client cannot choose its caller
  ([runtime_compute/main.tf](../infra/terraform/modules/runtime_compute/main.tf), the integration
  `request_parameters`). In `gateway` auth mode the service answers 401 on any `/v1/*` request without
  the header; `local` mode refuses to start on a non-loopback address.
- Every AWS-writing script requires `AWS_PROFILE=scholarchain` (the human's admin profile) and refuses
  in an agent session. `deploy.sh` applies only a saved plan whose sha256 the human typed.

**Controls (factory).** Each agent has a tool list and a write fence derived from the path ownership
map ([docs/agents.md](agents.md)); the guard enforces the fences per `agent_type`. Constitutional files
are writable only by factory-engineer, as a diff the human ratifies. The permission allow list names
read-only commands; no write command is allowlisted. `terraform apply` and `destroy` are denied in
several spellings.

**Tests.**
- [AuthHealthSpec](../modules/services/src/test/scala/org/scholarchain/services/AuthHealthSpec.scala):
  every `/v1` route without the caller header is 401; local mode refuses a public bind; gateway refuses a
  fixture store or substitute model.
- Contract example [error-unauthenticated.response.json](../modules/services/src/test/resources/contracts/error-unauthenticated.response.json).
- [IdempotencySpec](../modules/services/src/test/scala/org/scholarchain/services/IdempotencySpec.scala):
  callers with the same key do not share a record.
- Factory: the guard fence cases in `cases.jsonl` and `validate-agent-files.sh`
  ([docs/agents.md](agents.md), "Hook test harness").
- The IAM policies themselves have no behavioural test: `terraform validate`, code-reviewer review and
  the plan review only. The API Gateway parameter mapping is unverified until the first smoke run
  ([infra/terraform/README.md](../infra/terraform/README.md), "Ingress"). On AWS (label `aws`) the mapping
  worked by effect: the signed smoke calls to `/v1/*` returned 200
  ([smoke-record.json](agent-runs/phase-14/evidence/phase-14-close/records/smoke-record.json)). The caller
  value was not recorded, and no negative test (an unsigned call, a forged header) was run.

**Residual risk.**
- The service has no authorization model. Authentication is delegated to API Gateway and IAM, and the
  only caller-scoped rule is that idempotency records are per caller (coverage map, row 19b). Any IAM
  principal allowed `execute-api:Invoke` on the API can ask any question.
- The `deployment` role's trust policy names the account, so any principal in the account allowed
  `sts:AssumeRole` can assume it (decision I-4, accepted for a single-user account).
- Wildcard resources remain where AWS offers no resource-level permission (ECR token, task-definition
  registration, `PutMetricData`, Step Functions log delivery, EMR `cluster/*`). `sqs:SendMessage` on the
  `api` role and `PutMetricData` are granted and unused. EMR's managed policy content is unverified.
- An administrator is assumed to hold `execute-api:Invoke` for the smoke test; this was not checked.
- Factory: the permission-prompt backstop holds only in a session that prompts. `settings.json` sets
  neither `defaultMode` nor `disableBypassPermissionsMode` (known limit 15). Known limits 10 to 14 name
  forms (runpy, ANSI-C quoting, a launcher in a variable, globs in the command word, `cmd.exe`) that
  pass the guard; for those the permission prompt and read-only IAM are the only layers, and read-only
  IAM covers neither git nor the Windows `aws`.

## 5. Denial of service

**Assets.** API availability; the model budget (cost is also a denial of service on the course
ceiling of $25); the cluster; the batch pipeline.

**Entry points.** HTTP requests (many, slow, large, expensive); one hostile record or group in the
input; a runaway job or experiment.

**Controls.**
- Bounded request handling ([modules/services/README.md](../modules/services/README.md), "Timeout, retry
  and circuit breaker policy"): body limit 16384 bytes (`services.http.maxBodyBytes`), refused before it
  is read when declared over; request read deadline 5000 ms (`requestReadTimeoutMs`); a bounded executor
  per route group with a bounded queue (`429 OVERLOADED` when full); per-route timeouts; circuit breakers
  for graph, vectors, tables and llm; at most `services.retry.maxAttempts` (2) attempts, for idempotent
  reads and, inside a query job, the write-once audit put, the evidence-item puts and the terminal job write
  ([services README](../modules/services/README.md), retry section); the model is never retried. The front pool is as wide as all group threads plus queues, so stalled connections
  cannot starve `/healthz`.
- Throttling at the gateway: stage rate 10 requests per second, burst 20
  ([runtime_compute/variables.tf](../infra/terraform/modules/runtime_compute/variables.tf)). The route
  requires IAM authentication, so an open endpoint cannot be used to spend model credits.
- Model budget: `llm.maxTokensPerQuery` 50000, `llm.maxConcurrency` 2, `llm.maxTokensPerRun` 200000,
  `rag.runtime.maxQuestionChars` 2000, `rag.limits.maxOperations` 4, `maxEvidenceItems` 60
  ([scholarchain-defaults.conf](../modules/core/src/main/resources/scholarchain-defaults.conf)).
- Bounded batch: team, block and side-table caps (`hadoop.*`), the per-step timeout (3600 s) and wrapper
  limit (3300 s), EMR managed scaling at 4 units, 30-minute idle termination, the ECS `max_count <= 4`
  validation, `worker-service` max 2 and no model call in a scaled-out task
  ([infra/terraform/README.md](../infra/terraform/README.md), "Embedding workers").
- Cost controls: a monthly budget with alerts, toggles that keep EMR, Neptune, ECS and the NAT gateway
  off outside a run window, experiment manifests with hard cost ceilings and a duration cap
  ([scripts/run-experiment.sh](../scripts/run-experiment.sh), [experiments/manifests/](../experiments/manifests/)).

**Tests (coverage map rows 5, 9, 17, 19).**
[ResilienceSpec](../modules/services/src/test/scala/org/scholarchain/services/ResilienceSpec.scala)
(504 on slow graph and evidence reads, breakers, bulkheads 429),
[ReadTimeoutSpec](../modules/services/src/test/scala/org/scholarchain/services/ReadTimeoutSpec.scala)
(slow and stalled bodies, any method),
[tests/integration/SlowClientSpec.scala](../tests/integration/SlowClientSpec.scala) (stalled sockets do
not starve a normal client),
[QueryApiSpec](../modules/services/src/test/scala/org/scholarchain/services/QueryApiSpec.scala) (413 for
oversize bodies in under 3 s, a slow model gives 202),
[tests/adversarial/GiantTeamSpec.scala](../tests/adversarial/GiantTeamSpec.scala) (a 300-author team),
[tests/adversarial/SpilledCollapseSpec.scala](../tests/adversarial/SpilledCollapseSpec.scala) and
`BlockingSpec` (very large blocking groups), `S3VectorsAdapterSpec` (throttling is retried with backoff).

**Residual risk.**
- More concurrent stalled connections than the front pool is wide can still delay callers until each
  deadline passes. A connection limit belongs to API Gateway or a load balancer
  ([modules/services/README.md](../modules/services/README.md), "Known limits", Slow clients (D4)).
- **API Gateway integration timeout.** With the application default wait (60 s), a `sync` query over 30
  seconds would end at the gateway while the job kept running. Terraform sets the deployed wait to 25 s
  (decision K6), and no response over 30 s was recorded in Phases 14 and 15 (longest 27.34 s, a `202`). The
  gateway's behaviour above 30 s was not exercised. See [service-limits.md](service-limits.md), "API Gateway
  30-second integration timeout: verdict". The retry shape remains: a client that retries without an
  `Idempotency-Key` starts a new job each time.
- **No graceful shutdown (INC-2026-11-28-F-API).** When ECS stopped the one api task, 4 jobs were in flight,
  3 finished during the old task's shutdown and 1 was abandoned (it reads `FAILED JOB_ABANDONED` after
  `staleAfterMs`); the gateway returned 500 and 503 for 34.0 s until the replacement task answered (label
  `aws`, [incident record](incidents/2026-11-28-f-api-task-stop.md),
  [phase-15 summary](../experiments/results/phase-15/summary.md), section 8). The shutdown hook has no drain.
  Known limit, owner service-engineer, not fixed in Phase 17.
- The stage throttle is per stage, not per caller; one authenticated caller can use the whole 10 requests
  per second.
- Name lookup (review item R4 of the Phase 9 findings) abstains as `RESEARCHER_NOT_FOUND` past 10,000
  name matches, where the accurate reason would differ (Phase 13 decision J6, accepted as a known limit;
  [phase-13 human-gate.md](agent-runs/phase-13/human-gate.md), "Dispositions"). This bounds the work, and
  it is a limit on answers, not only a control.
- The token check does not reserve the output cap (threat 1), so a single question can exceed
  `maxTokensPerQuery` by up to 8192 tokens.
- A single NAT gateway in one AZ: if that AZ fails, model-provider and ECR traffic stop until it is
  recreated (decision T4).
- The `worker-service` is a scaling-policy test only. No module consumes the queue, so drain time cannot
  be measured (Phase 13 gate, H1).
- Behaviour under load on the live stack was measured in Phase 15 experiment D (label `aws`, levels c1, c10
  and c50; c100 not run): load shedding rather than throughput. 224 `429`s in total, 204 from the application
  and 20 from API Gateway throttling, no 5xx at the gateway, no API scale-out (CPU at most 22%), two client
  `HTTP 000` timeouts at c50 ([summary](../experiments/results/phase-15/summary.md), section 6;
  [d-per-level.csv](../experiments/results/phase-15/derived/d-per-level.csv)). That the controls shed load
  instead of failing is the measured result; whether they protect a real user workload is not established.

## 6. Destructive commands

**Assets.** S3 buckets and objects, DynamoDB tables, Neptune clusters, S3 Vectors buckets and indexes,
ECR repositories, KMS keys, Terraform state, raw experiment results, archived evidence, Git history.

**Entry points.** An agent shell command; a script; a Terraform plan that destroys or replaces a
stateful resource; a human typing the wrong command.

**Controls (factory).**
- The guard's explicit deny table checks, first, one named category each for Git force push, a push that
  deletes remote refs, `git reset --hard`, `git clean`, branch deletion, Neptune cluster and instance
  deletion, Neptune Analytics graph deletion, Neptune fast reset, DynamoDB table and backup deletion and
  S3 Vectors deletion, plus the launchers `git.exe`, `aws.exe` and `python -m awscli`
  ([docs/agents.md](agents.md), "Enforcement: hooks and permission rules").
- `permissions.deny` in [.claude/settings.json](../.claude/settings.json) repeats the destructive
  commands (`terraform apply` and `destroy`, `aws s3 rm`, `rb`, `mv`, `dynamodb delete-*`, `neptune
  delete-*`, `s3vectors delete-*`, `ecr delete-*`, `kms` deletion, EMR termination and scaling).
- Agents hold only `scholarchain-ro`; `terraform apply` and `destroy` and every AWS write are the human's
  ([docs/agents.md](agents.md), "Execution authority").
- No agent commits, pushes, tags or rewrites history. Only the human commits an accepted phase.

**Controls (runtime and infrastructure).**
- `deploy.sh` applies only a saved plan whose sha256 the human typed, on a clean tree, at HEAD, with a
  plan younger than 12 hours, for the account of the bootstrap state bucket. `rollback.sh` only points ECS
  services at a recorded task-definition revision; it never runs Terraform and never deletes.
- `cleanup.sh` lists what it will delete and keep before it changes anything, needs
  `--yes-destroy-course`, targets only resource addresses outside the evidence module, refuses a
  pre-destroy plan that adds, destroys or replaces anything, and keeps the `reports` and `logs` buckets
  and the state bucket. Deleting the evidence buckets also needs an archive location and a checksum
  manifest that `sha256sum --check` passes.
- The state bucket has `prevent_destroy`. ECR tags are immutable and scan on push. Raw, rag, artifacts and
  reports buckets are versioned.

**Tests and evidence.**
- Guard cases: [.claude/hooks/tests/cases.jsonl](../.claude/hooks/tests/cases.jsonl), run by
  [.claude/hooks/tests/run-hook-tests.py](../.claude/hooks/tests/run-hook-tests.py), and gate 1 of
  [scripts/check.sh](../scripts/check.sh). The runner pipes each case into the guard and compares the exit
  code. It never runs a command taken from a case, so the probe is safe.
- Cleanup rehearsal: `cleanup.sh --list-only`, output saved as
  [cleanup-rehearsal.log](agent-runs/phase-17/logs/cleanup-rehearsal.log)
  (human run 2026-11-29, `--list-only` with `scholarchain-ro`: PRECHECK 0 to add, 16 to change, 0 to destroy;
  150 DELETE and 13 KEEP; destroy plan 0 to add, 0 to change, 150 to destroy; RESULT: PASS list only). Its real
  run, `--yes-destroy-course` by the human with the admin profile, ended RESULT: PASS; the inventories hold 189
  entries before and 39 after ([cleanup-final.log](agent-runs/phase-17/logs/cleanup-final.log),
  [inventory-before.txt](agent-runs/phase-17/logs/cleanup/inventory-before.txt),
  [inventory-after.txt](agent-runs/phase-17/logs/cleanup/inventory-after.txt), D20). A read-only check afterwards
  found no EMR, Neptune, ECS, EC2, NAT or load balancer resource, no ScholarChain DynamoDB table, ECR repository or secret, no S3 vector bucket, and only the three kept ScholarChain buckets left (an unrelated project's tables and ECR repository in the same account are outside this state)
  ([post-cleanup-check.log](agent-runs/phase-17/logs/cleanup/post-cleanup-check.log)).
- No automated test exercises `deploy.sh`, `rollback.sh` or `cleanup.sh` against AWS (decision F).

**Residual risk.** The guard is a lexical filter and one layer of defence in depth. Its known limits
([docs/agents.md](agents.md), "Guard rules and known limits") include:
- limit 1: scripts an agent writes and then runs, interpreters (`python -c`, `node -e`, `perl -e`),
  shells other than `sh`, `bash`, `dash`, `zsh`, `ksh`, and an `eval` or `-c` that is not the command word;
- limits 2 and 3: some write targets and curl or wget outputs are not parsed;
- limit 5: git configuration injected through environment variables;
- limit 8: the Neptune fast-reset HTTP form with the body read from a file or URL-encoded;
- limit 9: an alias defined on an earlier line;
- limits 10 to 14: the AWS CLI through `runpy`, ANSI-C quoting, a launcher name in a variable, a glob or
  brace in the command word, and Windows launchers other than `git.exe` and `aws.exe`;
- limit 15: the permission-prompt backstop holds only in a session that prompts; `settings.json` neither
  sets `defaultMode` nor disables bypass mode. The human's rule is that no session runs in bypass mode.
  In a session that does not prompt, those forms have no documented backstop left.

Infrastructure residuals: deletion protection is off for DynamoDB and Neptune in `course` (decision
I-11), and Neptune is created with `skip_final_snapshot = true`, because the environment is torn down
after each run. The default cleanup deletes the regenerable buckets by design. Cleanup cannot prove an
archive is complete. The EMR instance role can delete objects in the curated, graph and reports buckets.

## 7. Provenance tampering

**Assets.** Dataset snapshots, run IDs and manifests, stable IDs, evidence items and their content
hashes, audit records, prompt and model versions, image digests, plan checksums, archived evidence.

**Entry points.** Any write to S3, DynamoDB or Neptune that changes data after a run; an altered prompt,
jar or wrapper; a replaced image; an edited archived report; a forged claim that cites evidence it does
not match.

**Controls.**
- Content-addressed identity: stable IDs are hashes of canonical parts (formulas in
  [data-lineage.md](data-lineage.md), section 3). Evidence has a `sha256:` content hash. Text chunks carry
  a text hash, and a chunk with changed text and the old hash is not shown.
- Write-once and conditional writes: S3 outputs are written create-only (`If-None-Match`); DynamoDB puts use
  `attribute_not_exists`; the `RunLedger` finish is conditioned on `status = RUNNING`; a finished job is
  never replaced by a different record; the audit record is written once, and different content is a
  conflict ([modules/storage/README.md](../modules/storage/README.md), "Idempotency";
  [modules/rag/README.md](../modules/rag/README.md), "Audit"; coverage map rows 16 and 18).
- A Hadoop output path holds the snapshot and run ID; a rerun needs a fresh path. Spark's `ExportSpec`
  "refuses to export a run twice" and a second export is byte-identical. The Neptune loader has a run guard.
- Every audit record states prompt names, versions and sha256, schema sha256, model ID, token counts,
  evidence IDs and each claim's status ([explain.response.json](../modules/services/src/test/resources/contracts/explain.response.json)).
  The benchmark recording is pinned by sha256 (`94a30fde...`, Phase 13 gate).
- Supply chain: ECR tags are immutable; `deploy.sh` records image digests and task-definition revisions in
  `deploy-record.json`; the EMR wrapper step checks a sha256 of the wrapper and the Hadoop jar before it
  runs them ([scripts/emr/fetch-and-run.sh](../scripts/emr/fetch-and-run.sh),
  [scripts/emr/hadoop-job.sh](../scripts/emr/hadoop-job.sh)).
- Plan integrity: the human signs a plan by its sha256, and `deploy.sh` re-hashes the plan file before
  the apply and refuses on a mismatch.
- Evidence integrity: `archive-evidence.sh` writes `evidence-manifest.sha256`, and the Phase 6 results
  have `SHA256SUMS` ([phase-06 r4-results/SHA256SUMS](agent-runs/phase-06/r4-results/SHA256SUMS)).
  CloudTrail records management events for the state bucket and Terraform-driven calls.
  `docs/agent-runs/**` is human-owned, and no subagent may write there.

**Tests.** [tests/integration/PipelineDeterminismSpec.scala](../tests/integration/PipelineDeterminismSpec.scala)
(same input and another run ID give equal outputs once masked; a run ID never appears in another run's
output), [tests/integration/QueryLifecycleSpec.scala](../tests/integration/QueryLifecycleSpec.scala)
(an idempotent replay returns the same IDs and evidence),
[AwsAdapterSpec](../modules/storage/src/test/scala/org/scholarchain/storage/AwsAdapterSpec.scala)
(put-if-absent and read-back of a failed condition),
[Phase10JobsSpec](../modules/storage/src/test/scala/org/scholarchain/storage/Phase10JobsSpec.scala)
(a finished job is never replaced),
[StableIdSpec](../modules/core/src/test/scala/org/scholarchain/core/StableIdSpec.scala) (NFC and order
independence of IDs), `LoadServiceSpec` and `NeptuneLoaderSpec` (a second load is a no-op; the ledger
stage is never overwritten), `RuntimeSpec` ("the audit record is written once").

**Residual risk.**
- Evidence IDs do not include the run ID, so `GET /v1/evidence/{id}` returns the provenance of the run
  that first stored the item. With one served graph run this matches the answer's run
  ([modules/services/README.md](../modules/services/README.md), m3).
- The Spark run ID hashes inputs and configuration but not the code, so two code versions can share a run
  ID (Phase 6 gate, F1). The metric version label is the control.
- `evidencePersisted` is process-local. An answer whose audit or evidence items were not stored is still
  `200`; `explain` and `evidence` can then answer 404 for it. The signal is a log line, a counter and a
  response field ([api.md](api.md)).
- Curated and graph buckets are not versioned (they are regenerable, decision I-10). A principal with
  S3 write on a bucket can still overwrite an object IAM allows it to write; the code's create-only
  semantic is not an IAM control.
- The archive check in `cleanup.sh` cannot prove that an archive is complete. The checksums prove only
  that archived files match their manifest, not that the manifest is the one produced from the run.
- One human administrator: there is no separation of duties beyond the read-only profile.
- The checksums of the AWS artifacts (image digests, the real plan checksums, run IDs) are recorded in the
  Phase 14 and 15 records and are gathered in the release manifest
  ([reports/releases/release-manifest.json](../reports/releases/release-manifest.json), written in
  Phase 17). The Phase 16 frozen results carry their own `SHA256SUMS` and `INPUTS.sha256`
  ([evaluation.md](evaluation.md), section 8).

## 8. Summary of the residual risks to carry into the final report

| # | Threat | Residual risk | Where recorded |
|---|---|---|---|
| 1 | Prompt injection | Planner misses; unverified text outside typed claim fields; output cap not reserved | [modules/rag/README.md](../modules/rag/README.md) |
| 2 | Data poisoning | Consistent forged identifiers undetected; ER false positives and negatives; reordered authors accepted | [phase-05 evaluation](agent-runs/phase-05/b3-results-final/evaluation.md), coverage map row 4 |
| 3 | Credential exposure | Keys are environment variables in the container; AWS CLI errors can show the account ID; guard limits 1, 5, 7 | [docs/agents.md](agents.md), Phase 13 gate N2 |
| 4 | Over-permission | No authorization model; account-wide `deployment` trust; wildcard resources; IAM not behaviour-tested | [infra/terraform/README.md](../infra/terraform/README.md), decision I-4 |
| 5 | Denial of service | Stalled connections past the pool; 30 s gateway limit against the 60000 default of `syncTimeoutMs` (25000 deployed, never exceeded); no graceful shutdown; name lookup (R4) abstains past 10,000 name matches | [service-limits.md](service-limits.md), Phase 13 decision J6 |
| 6 | Destructive commands | Guard known limits 1 to 14; limit 15 (auto and bypass mode); deletion protection off in `course` | [docs/agents.md](agents.md), decision I-11 |
| 7 | Provenance tampering | Evidence IDs lack the run ID; Spark run ID ignores code; unversioned curated and graph buckets | [modules/services/README.md](../modules/services/README.md), Phase 6 gate F1 |
