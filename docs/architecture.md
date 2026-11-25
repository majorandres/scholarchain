# ScholarChain architecture

Status: Part A draft, 2026-11-23, checked against commit `b29c6efdc8662aa519fd832f6f750460d28b25c7`
(branch `phase-17-part-a`). Written by documentation-engineer from committed files only. Anything
that only Phases 14 to 16 can produce is marked `(Part B)`.

Sources, by relative path: [CLAUDE.md](../CLAUDE.md), [docs/agents.md](agents.md) (referenced, not
rewritten), [datasets/dataset-manifest.yaml](../datasets/dataset-manifest.yaml),
[infra/terraform/README.md](../infra/terraform/README.md), [scripts/](../scripts/),
[modules/hadoop/README.md](../modules/hadoop/README.md),
[modules/spark/README.md](../modules/spark/README.md),
[modules/storage/README.md](../modules/storage/README.md),
[modules/rag/README.md](../modules/rag/README.md),
[modules/services/README.md](../modules/services/README.md) and
[modules/core/src/main/resources/scholarchain-defaults.conf](../modules/core/src/main/resources/scholarchain-defaults.conf).

Related documents: [data-lineage.md](data-lineage.md), [threat-model.md](threat-model.md),
[service-limits.md](service-limits.md), [api.md](api.md), [runbook.md](runbook.md).

## 1. Build time: the agentic factory

Every repository artifact is produced by a controlled agentic workflow. The main Claude Code session
is the orchestrator. It has no role file, it decomposes work, invokes one owning subagent at a time,
reads the subagent's report and routes `BLOCKED-ON` findings. Subagents never invoke one another. The
ownership map (which agent may write which path), the lifecycle stages, the hooks and their known
limits are defined in [docs/agents.md](agents.md) and are not repeated here. The 18 role files are
under [`.claude/agents/`](../.claude/agents/).

```mermaid
flowchart TB
    H["Human architect<br/>ratifies phases and constitutional changes<br/>runs terraform apply, deploy, cleanup<br/>uses the admin AWS profile in a plain shell"]
    O["Orchestrator (main session)<br/>plans, routes, saves reports<br/>writes only docs/agent-runs/phase-NN/"]

    subgraph STAGES["18 subagents, by lifecycle stage (docs/agents.md)"]
        direction TB
        S1["1 factory-engineer: CLAUDE.md, docs/agents.md, .claude/**"]
        S2["2 build-engineer: build.sbt, project/**<br/>3 dependency-updater: version values only"]
        S4["4 dataset-engineer: datasets/**<br/>5 domain-engineer: modules/core/**"]
        S6["6 hadoop-engineer: modules/hadoop/**<br/>7 entity-resolution-engineer<br/>8 spark-engineer: modules/spark/**"]
        S9["9 storage-engineer: modules/storage/**<br/>10 rag-engineer: modules/rag/**, prompts/**<br/>11 service-engineer: modules/services/**"]
        S12["12 test-engineer: tests/**<br/>13 code-reviewer: read-only review"]
        S14["14 infra-engineer: infra/terraform/**, scripts/**<br/>15 deploy-engineer: deployment reports<br/>16 experiment-engineer: experiments/**, load-tests/**"]
        S17["17 documentation-engineer: README.md, docs/**, reports/**<br/>18 incident-responder: docs/incidents/**"]
    end

    subgraph HOOKS["Hooks (.claude/hooks/, registered in .claude/settings.json)"]
        direction TB
        G["guard-dangerous.sh<br/>PreToolUse: blocks destructive commands, secret reads,<br/>wrong AWS profile, writes outside the agent's fence"]
        F["format-scala.sh<br/>PostToolUse: scalafmt on written Scala"]
        V["validate-agent-files.sh<br/>PostToolUse: validates the agent system"]
        T["verify-tests-ran.sh<br/>Stop and SubagentStop: refuses to finish while<br/>checked files are newer than the test marker"]
    end

    subgraph GATES["Gates"]
        direction TB
        K["sbt check<br/>format, compile, tests, contract tests, then markTestRun"]
        R["code-reviewer<br/>read-only verdict: APPROVE or REQUEST_CHANGES"]
        HG["Human gate<br/>human-gate.md and commit.txt per phase"]
    end

    E[("docs/agent-runs/<br/>phase-NN reports, diffs, logs, evidence<br/>human-owned evidence store")]

    H -->|work order| O
    O -->|invokes one agent| STAGES
    STAGES -->|every tool call| G
    STAGES -->|after a write| F
    STAGES -->|after a write| V
    STAGES -->|on stop| T
    T -.->|names| K
    STAGES -->|report contract| O
    O -->|archives reports verbatim| E
    O --> R
    R -->|verdict| O
    O --> K
    K --> HG
    R --> HG
    HG -->|accepted phase is committed by the human| E
    H --> HG
```

What the diagram shows, in words:

- **Ownership.** Each path has one owning agent. A request for another owner's path is declined and
  returned as `BLOCKED-ON`. The orchestrator writes only under `docs/agent-runs/phase-*/`, and no
  subagent writes there (the evidence store is human-owned, decision R6).
- **Hooks.** `guard-dangerous.sh` is a lexical filter with documented known limits
  ([docs/agents.md](agents.md), "Guard rules and known limits"). The permission rules in
  [`.claude/settings.json`](../.claude/settings.json) and the read-only IAM of the `scholarchain-ro`
  profile are the other layers. Agents hold only that profile.
- **Gates.** `sbt check` is the definition of done. The test marker is written only by the sbt
  `markTestRun` task. No agent approves its own work: code-reviewer reviews, and the human accepts
  each phase.
- **Evidence.** Reports, diffs, logs and human decisions of each phase are under
  [docs/agent-runs/](agent-runs/README.md).
- **Slash commands** (`/deploy`, `/rollback`, `/incident`, `/run-pipeline`, `/experiment`) are routing
  templates in [`.claude/commands/`](../.claude/commands/). Each routes to the agent named in
  [docs/agents.md](agents.md), "Slash commands".

## 2. Runtime: data, batch, stores and the query path

Every component below is defined in [infra/terraform/](../infra/terraform/), a script under
[scripts/](../scripts/) or a module under [modules/](../modules/). Nothing is drawn that is not in the
repository. The diagram shows the deployed shape. The deployment itself (the API URL, image digests,
task definition revisions) is `(Part B)`.

```mermaid
flowchart LR
    subgraph SRC["Source datasets (datasets/dataset-manifest.yaml)"]
        DBLP["DBLP XML dump<br/>dblp.xml.2026-11-01"]
        OA["OpenAlex API"]
        CR["Crossref API"]
        OR["ORCID public API"]
    end

    subgraph S3["Amazon S3: seven buckets, one purpose each"]
        RAW[("raw")]
        CUR[("curated")]
        GRA[("graph")]
        RAG[("rag")]
        ART[("artifacts")]
        REP[("reports")]
        LOG[("logs")]
    end

    subgraph EMR["Amazon EMR 7.14.0 (1 primary, 2 core, managed scaling), driven by Step Functions: eleven steps"]
        direction TB
        HJ["Hadoop MapReduce J01 to J09<br/>J01 DblpExtractJob, J02 SourceNormalizeJob,<br/>J03 ExactIdentifierIndexJob, J04 ExactIdentifierJoinJob,<br/>J07 PublicationTeamJob, J08 CoauthorPairExpansionJob,<br/>J05 BlockingKeyJob, J06 CandidateJoinJob,<br/>J09 GraphCandidateExportJob"]
        ER["Entity resolution<br/>er-resolve.sh, then<br/>org.scholarchain.entityresolution.cli.Main resolve"]
        SP["Spark graph and analytics<br/>org.scholarchain.spark.Main, jobs 1 to 11"]
        HJ --> ER --> SP
    end

    subgraph STORES["Stores loaded by the loader task"]
        NEP[("Neptune<br/>one db.t4g.medium instance<br/>openCypher read templates")]
        DDB[("DynamoDB, on demand<br/>RunLedger, EntityLinkCache, QuerySession,<br/>EvidenceBundle, ArtifactRegistry")]
        VEC[("S3 Vectors<br/>five indexes, 1024 dimensions<br/>researcher-profile, collaboration-community,<br/>paper-abstract, collaboration-path,<br/>topic-institution-summary")]
    end

    subgraph ECS["Amazon ECS on Fargate, private subnets"]
        API["api service<br/>org.scholarchain.services.ServiceMain --store aws<br/>query, evidence and graph route groups"]
        LDR["loader task (one-off)<br/>org.scholarchain.storage.LoadMain plan, load"]
        WRK["worker task (one-off)<br/>org.scholarchain.rag.EmbedMain"]
        WS["worker-service<br/>queue-scaled, desired 0, max 2<br/>scaling-policy test only"]
    end

    GW["API Gateway HTTP API<br/>AWS_IAM (SigV4), VPC link, Cloud Map<br/>stage throttle 10 rps, burst 20"]
    CLIENT["Client<br/>signed requests"]

    subgraph LLM["Model providers (outbound HTTPS through the NAT gateway)"]
        ANT["Anthropic API<br/>claude-haiku-5-5"]
        VOY["Voyage AI<br/>voyage-4-lite"]
        BED["Bedrock switch<br/>SCHOLARCHAIN_LLM_PROVIDER=bedrock<br/>implemented, not the deployed default"]
    end

    SQS["SQS: embedding-work, graph-load<br/>each with a dead-letter queue"]
    OBS["CloudWatch: log groups, one dashboard, four alarms<br/>CloudTrail trail, monthly budget"]

    DBLP --> RAW
    OA --> RAW
    CR --> RAW
    OR --> RAW
    RAW --> HJ
    HJ --> CUR
    ER --> CUR
    SP --> GRA
    GRA --> LDR
    LDR --> NEP
    LDR --> DDB
    LDR --> RAG
    GRA --> WRK
    WRK --> VEC
    WRK --> RAG
    WRK --> VOY
    SQS -.-> WS

    CLIENT --> GW --> API
    API --> NEP
    API --> DDB
    API --> VEC
    API --> RAG
    API --> ANT
    API --> VOY
    API -.-> BED

    ART -.->|jars and wrappers| EMR
    ECS -.-> OBS
    EMR -.-> LOG
    OBS -.-> REP
```

Reading the diagram:

- **Sources.** The dataset manifest lists four source datasets: `dblp`, `openalex`, `crossref` and
  `orcid` (`namespaces.source_dataset_names`). DBLP is a single pinned XML snapshot. The three
  enrichment sources are fetched through bounded API samples and joined by DOI and ORCID. The
  specification's other candidate sources (OpenCitations, arXiv, Semantic Scholar, Papers with Code)
  are not selected ([modules/hadoop/README.md](../modules/hadoop/README.md), job J02).
- **Batch.** One Step Functions state machine submits eleven EMR steps in this order: `j01`, `j02`,
  `j03`, `j04`, `j07`, `j08`, `j05`, `j06`, `j09`, entity resolution, Spark
  ([infra/terraform/README.md](../infra/terraform/README.md), "The EMR pipeline"). The loader is not a
  pipeline step. It is a separate one-off ECS task, run after the pipeline by the human, because it
  needs the runtime toggle (Neptune and the ECS cluster).
- **Stage hand-off.** Batch stages pass data only through versioned files in S3, never through code
  dependencies ([CLAUDE.md](../CLAUDE.md), "Module dependency boundaries"). Each job writes
  `<base>/<job>/snapshot=<snapshot>/run=<run segment>/`.
- **Stores.** Neptune holds the graph and answers parameterized openCypher templates. DynamoDB holds
  five on-demand tables. S3 Vectors holds five 1024-dimension indexes, one per semantic document type.
  Long text stays in ordinary S3 (`rag` bucket) and the vectors carry compact metadata plus S3 pointers.
- **Query path.** The client sends a SigV4-signed request. API Gateway authenticates it, overwrites
  the `x-scholarchain-caller` header with the IAM identity and forwards it through the VPC link to the
  `api` service. The route reference is [api.md](api.md). The Neptune, S3 Vectors and S3 reads, and the
  model calls, happen inside the `api` task.
- **Model providers.** `llm.provider` defaults to `anthropic` because Bedrock quotas are 0 on this
  account ([scholarchain-defaults.conf](../modules/core/src/main/resources/scholarchain-defaults.conf),
  `llm`). A Bedrock adapter exists in
  [Llm.scala](../modules/rag/src/main/scala/org/scholarchain/rag/Llm.scala) and is selected with
  `SCHOLARCHAIN_LLM_PROVIDER=bedrock`. The runtime task roles grant no Bedrock permission, so the switch
  is not usable in the Terraform as committed. Embeddings come from Voyage (`voyage-4-lite`,
  dimension 1024).
- **Observability and cost control.** Log groups, one dashboard (`<name prefix>-overview`), four
  alarms (api CPU, Neptune CPU and one for each dead-letter queue), a CloudTrail trail and a monthly
  budget are in the `observability` and `budget_audit` modules.

### Optional components not implemented

- **OpenSearch**: not implemented and not deployed. There is no OpenSearch module
  ([infra/terraform/README.md](../infra/terraform/README.md), "Optional OpenSearch: not deployed").
- **GitHub Actions**: not implemented. The scripts under `scripts/` are the authoritative interface,
  and no workflow exists (decision U11 in the same file).
- **An SQS query queue**: not used. The asynchronous query path runs in-process and its state is in the
  QuerySession table ([modules/services/README.md](../modules/services/README.md), "Deployment shape").
- **A queue consumer for `embedding-work`**: none exists. Phase 15 experiment C can only test the
  scaling policy, not queue drain time (infra README, "Embedding workers", "Known gap").
- **Glue Data Catalog, EventBridge rules, interface VPC endpoints**: not created.
- **Automatic EMR elasticity**: the EMR comparison in the experiments is resource scaling, not
  automatic elasticity (instructor approval A6). Results are `(Part B)`.

## 3. Why each major technology is used here

The specification rejects a product catalogue, so each paragraph ties the technology to this design.

**Scala 3, with Scala 2.12 for Spark.** Every sbt project uses Scala 3 at one pinned LTS version,
except `sparkAnalytics`, which uses Scala 2.12.18 because Spark artifacts must match the Scala binary
version of EMR's Spark. `core` is cross-built for both, so it uses only the syntax both compilers
accept, because the Spark module reads the same records that Hadoop writes. The instructor approved
this split in the course Q&A thread recorded in [CLAUDE.md](../CLAUDE.md) ("Version compatibility").
The target runtime is Amazon EMR 7.14.0 with Spark 3.5.8-amzn-0, Scala 2.12.18, Hadoop 3.4.2-amzn-2 and
Java 17 (Corretto), confirmed by the human on 2026-11-11 (decision X-06-1). Version pins are in
[project/Dependencies.scala](../project/Dependencies.scala).

**Hadoop MapReduce for the first stage.** The specification requires real MapReduce for parsing,
normalization, blocking, author-team extraction and coauthor-pair generation. The work also fits the
model: the DBLP dump is one gzip XML file of about 1.04 GiB (the subset tiers are bzip2 files), and its
records are found by tag, not by line, so a custom `DblpXmlInputFormat` splits it; blocking and pair generation are group-by-key problems whose
group sizes the jobs must cap and report (`maxTeamSize`, `maxBlockSize`). Jobs write rejects and
per-task statistics rather than dropping records, which is the provenance rule in
[CLAUDE.md](../CLAUDE.md).

**Entity resolution between Hadoop and Spark.** Identity decisions need conflict handling that a graph
job cannot express. Resolution keeps uncertainty: a conflict of authoritative IDs is never merged, an
LLM adjudication is limited to a bounded unresolved band and may abstain, and every decision is a
versioned output. It runs on the EMR primary node over local copies of the job outputs
([infra/terraform/README.md](../infra/terraform/README.md), "Entity resolution reads only local paths"),
which is why it needs a large heap and an `m5.xlarge` primary node for the first real run (decision J1).

**Spark for the graph and the metrics.** The collaboration graph and its metrics (publication count,
distinct coauthors, total coauthor occurrences, average coauthors per paper, maximum coauthors on one
paper, weighted degree, components, communities, bridges, k-core, paths, temporal comparison) are
iterative joins and aggregations over a graph far larger than one machine's comfortable memory. Spark
never collects the full graph or all-pairs paths on the driver. The metrics stay separate columns and are
never collapsed into one score ([CLAUDE.md](../CLAUDE.md), "Architecture invariants").

**Amazon EMR.** The batch stages need Hadoop and Spark with a sized, short-lived cluster. EMR gives both
at the versions fixed above, with managed scaling bounded at four core and task units in total, a
30-minute idle termination, and a Step Functions integration that makes each job one auditable step.
The cluster exists only while the `analytics_enabled` toggle is on, because the NAT gateway and the nodes
are the largest hourly cost.

**Amazon S3, in seven buckets.** Raw snapshots, curated Hadoop and resolution output, graph exports,
long text for retrieval, job artifacts, reports and logs have different lifecycles and different
write permissions. Separate buckets let the IAM roles be scoped by purpose (the EMR role may delete in
`curated`, `graph` and `reports` only) and let cleanup keep the evidence buckets while it deletes the
regenerable ones. S3 is also the only channel between batch stages.

**Amazon Neptune.** The questions the system answers are neighbour, path, component and community
questions over a coauthorship graph. Neptune serves them with openCypher templates held as constants in
`CypherTemplates`, with caller values passed only as parameters, so user text never becomes database
code. A provisioned `db.t4g.medium` was chosen over serverless because its minimum cost is lower
(decision T11, cost table in the infra README). The cluster is rebuilt from S3 outputs by the loader
after each run window.

**Amazon DynamoDB.** The runtime needs small keyed records with conditional writes: the run ledger,
the entity-link cache, query sessions and job records, evidence bundles and the artifact registry. The
conditional create is what makes idempotent loading and the `Idempotency-Key` header safe under
concurrent requests. On-demand billing suits a workload that is idle between runs.

**Amazon S3 Vectors.** The semantic layer is bounded: at most 10,000 vectors in total
(instructor approval A5), in five indexes of one document type each. S3 Vectors stores them without a
cluster. No OpenSearch tier was implemented or evaluated, so none is deployed. Vector similarity only retrieves context. It is never
proof of a coauthorship edge, and a semantic item cannot verify a typed claim.

**Amazon ECS on Fargate behind API Gateway.** The runtime is one consolidated `api` service of at most
two small tasks, with two one-off task definitions for the loader and the embedding worker. An API
Gateway HTTP API with a VPC link and Cloud Map gives HTTPS and IAM (SigV4) authentication without a
domain, a certificate or an hourly load balancer. The gateway's 30-second integration limit conflicts
with the service's synchronous query timeout; see [service-limits.md](service-limits.md), "Known
conflict".

**Anthropic, Voyage and the Bedrock switch.** Synthesis, planning and adjudication use
`claude-haiku-5-5`. Embeddings use `voyage-4-lite` at 1024 dimensions, which must equal the dimension of
the deployed indexes (checked at runtime by `S3VectorsBackend.preflight`). Anthropic and Voyage are
outbound HTTPS calls through the NAT gateway. Their keys are held in Secrets Manager containers and
injected into the task as environment variables. The model is used for planning and wording only: no
LLM computes or alters a metric, and every runtime claim must cite evidence IDs.

**Terraform.** All infrastructure is code under `infra/terraform/`, with two toggles
(`analytics_enabled`, `runtime_enabled`) so costly resources exist only inside a run window. Only the
human applies, with the admin profile, and only a saved plan whose sha256 the human typed (decision U4).
Agents plan with the read-only profile.

## 4. Where the numbers and run IDs come from

This document states design, not measurements. Measured results (EMR times, costs, counts, vector
counts, AWS run IDs) are in the phase evidence under [docs/agent-runs/](agent-runs/README.md) and, for
the Phase 14 to 16 runs, `(Part B)`.
