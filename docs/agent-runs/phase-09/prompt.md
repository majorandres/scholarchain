# Phase 09 — runtime collaboration-analysis agents

Work order: the course specification's Phase 9 text (README.md "Phase 9"), quoted verbatim below. It is followed by the ScholarChain decisions Q1 to Q16, which refine the spec text and take precedence where the two differ.

Phases 7 and 8 are accepted (their `human-gate.md`). Their ports, adapters, fakes, exports and the `semantic-context@1` format are used here as they are. The instructor's approval (`docs/agent-runs/instructor-approval-2026-11-19.md`) applies, especially:
- A8: no change under `modules/entity-resolution/**`;
- A9: exact model identifiers, configurations and API costs, Bedrock kept configurable, the chosen provider shown working.

```text
Use the rag-engineer agent to implement the runtime ScholarChain collaboration-analysis workflow.

Required runtime agents or stages:

1. QueryPlannerAgent
- Parse the question into a typed QueryPlan.
- Classify requested operations such as researcher ranking, maximum team size, direct coauthors, shortest path, component lookup, community comparison, bridge ranking, temporal comparison, topic filter, institution filter, or semantic explanation.
- Extract researcher names, time windows, topic, venue, institution, and requested ranking metric.
- Select only allowlisted graph and vector operations.
- Never emit arbitrary Cypher or arbitrary AWS operations directly from user text.

2. ResearcherResolverAgent
- Resolve user-supplied names to canonical researcher IDs using the entity-resolution outputs.
- Return multiple candidates when ambiguity remains.
- Include source identifiers, affiliations, coauthor context, and confidence used for disambiguation.
- Abstain rather than silently choose the wrong researcher.

3. CollaborationMetricsAgent
- Retrieve Spark-computed publication count, distinct coauthor count, total coauthor occurrences, average team size, maximum team size, weighted degree, component, community, bridge measure, coreness, and time window as requested.
- Return exact stored values with metric version and run ID.

4. PathFinderAgent
- Execute bounded parameterized Neptune query templates for direct collaborators and shortest coauthorship paths between selected researchers.
- Return researcher IDs, edge weights, supporting publication IDs, years, and provenance for every hop.
- Enforce depth, result-count, and timeout limits.

5. CommunityAnalystAgent
- Retrieve community membership, community size, cross-community edges, bridge metrics, and selected neighboring communities.
- Distinguish high direct degree from high structural bridge importance.

6. SemanticContextAgent
- Query the appropriate S3 Vectors indexes for researcher profiles, community summaries, representative-paper abstracts, topic descriptions, and path summaries.
- Return semantic context with vector scores and source pointers.
- Never treat vector similarity as proof of a coauthorship edge or numerical graph metric.

7. EvidenceBuilderAgent
- Assemble a bounded EvidenceBundle containing canonical researcher IDs, metric records, graph paths, publication support, semantic context, identity-resolution confidence, and source provenance.
- Keep deterministic graph evidence separate from descriptive semantic context.

8. AnswerSynthesisAgent
- Generate a concise collaboration analysis from the EvidenceBundle.
- Create typed AnswerClaim records.
- Associate every material claim with one or more evidence IDs.
- Explain the difference between collaboration breadth, collaboration intensity, team size, connectivity, and bridge importance when relevant.
- State uncertainty and missing evidence.

9. ClaimVerificationAgent
- Verify that cited evidence exists.
- Check every researcher identity, publication title, coauthor count, team-size claim, path hop, community claim, bridge score, time window, and numerical value against the bundle.
- Return VERIFIED, PARTIALLY_SUPPORTED, UNSUPPORTED, or CONFLICTING.

10. Audit stage
- Persist QueryPlan, resolved researcher IDs, evidence IDs, metric versions, graph-run ID, prompt and model versions, token counts where available, latency, verification result, and answer hash.

Required controls:
- Version every prompt and JSON schema.
- Validate every model output before use.
- Retry malformed structured output only within a bounded policy.
- Treat retrieved text as untrusted data, not as instructions.
- Apply context and token budgets.
- Require an abstaining answer when researcher identity or evidence is insufficient.
- Never expose hidden chain-of-thought.

Run sbt check and the benchmark-query suite.
Report prompt versions, schemas, allowed plan operations, identity-resolution behavior, graph query templates, verification rules, abstention behavior, benchmark results, and known failure modes.
```

## Reconciliation with the accepted code (human, 2026-11-21)
These items were checked against the code after Phase 8. **They take precedence over Q1 to Q16.** For anything else, the orchestrator starts with the same reconcile step as Phase 8: where this prompt names a class, method or key differently from the accepted code, the code wins, and the difference is listed in `orchestrator-notes.md`.

- **K1. The operation enum already exists.**
  - **What is there:** core has `QueryOperation` (`Enums.scala:97`) with 7 members. Only core and its tests use it.
  - **The change:** domain-engineer replaces its members with the spec's eleven operations, with wire values `RESEARCHER_RANKING`, `MAX_TEAM_SIZE`, `DIRECT_COAUTHORS`, `SHORTEST_PATH`, `COMPONENT_LOOKUP`, `COMMUNITY_COMPARISON`, `BRIDGE_RANKING`, `TEMPORAL_COMPARISON`, `TOPIC_FILTER`, `INSTITUTION_FILTER` and `SEMANTIC_EXPLANATION`.
  - Q3's `PlanOperation` is this enum. There is no second enum.
  - **Plans:** the core `QueryPlan` record stays one operation per plan. The planner returns a list of them, at most `rag.limits.maxOperations` (default 4).
- **K2. The verdicts are the spec's four.**
  - **What is there:** core `VerificationStatus` has SUPPORTED, WEAKENED, UNSUPPORTED and REMOVED.
  - **The change:** domain-engineer replaces it with VERIFIED, PARTIALLY_SUPPORTED, UNSUPPORTED and CONFLICTING, and updates `AnswerClaim`'s validator (`Records.scala:678`).
  - Removing a claim is what the answer does with an UNSUPPORTED or CONFLICTING claim (Q8). It is not a status.
- **K3. Evidence uses the core records.** Phase 9 uses the core `EvidenceItem`, `EvidenceBundle`, `AnswerClaim` and `AnswerResponse`, and IDs from `StableIds.evidenceId`, which are hashed `sc-evidence` IDs.
  - **Q7's prefixes become `EvidenceType` values:**
    - `metric:` is METRIC;
    - `path:` is PATH;
    - `edge:` is COAUTHOR_EDGE;
    - `community:` is COMMUNITY (and BRIDGE where it fits);
    - `work:` is PUBLICATION.
  - **New types:** domain-engineer adds IDENTITY (`id:`) and SEMANTIC (`sem:`) to `EvidenceType`.
  - **"Kept apart"** means by `EvidenceType`. The verifier's rules key on it.
- **K4. File names follow the existing `prompts/schemas/semantic-context.v1.schema.json`.**
  - **Schemas:** `query-plan.v1.schema.json`, `answer.v1.schema.json` and `evidence-bundle.v1.schema.json`.
  - **Prompts:** `prompts/runtime/query-planner.v1.md` and `prompts/runtime/answer-synthesis.v1.md`.
  - **Version strings** in the audit stay in the form `query-planner@1`.
- **K5. Configuration that already exists.**
  - **Already there:** `llm.provider` and `llm.maxOutputTokens = 1024`. The second is entity resolution's, so leave it alone.
  - **`llm.synthesisModelId`** has an environment override in `scholarchain.conf`, but no default. domain-engineer adds the default `"claude-haiku-5-5"`, which also settles the model part of Phase 7 G13.
  - **Runtime output tokens:** runtime calls use a new `llm.runtimeMaxOutputTokens = 2048`, because an answer with its claims can pass 1,024 tokens. Where Q11 says `llm.maxOutputTokens`, read this key.
  - **`rag.limits`** goes next to the existing `rag.semanticContext`, with the added `maxOperations = 4`.
- **K6. Name normalization.**
  - **What is there:** core has `Hashing.normalizeKey` and `StableIds.normalizeDblpName`. domain-engineer finds which one produced the Phase 4 to 6 names. It writes no new function.
  - **The export:** a search of the Spark export found no name key property. The wave-0 spark-engineer item of Q5 is therefore probably needed. spark-engineer confirms this first.
- **K7. Ports as they are.**
  - **`GraphReader`** (`Graph.scala`) has `neighbors`, `coauthorEdge(s)`, `authoredWorks(Of)` and `boundedPath`. It has no ranking, component, community or name-lookup method.
  - **The new templates** go in `CypherTemplates` and its `allTexts`, which the no-caller-text test reads.
  - **Both fakes** answer every new method: `InMemoryGraph`, and `FileGraph`, which is what `ask` runs on.
  - **The audit ports** are the `EvidenceBundles` and `QuerySessions` traits in `DynamoPorts.scala`.
- **K8. The human's `ask` sample (Q14) runs on the r4 run.** There is no tier-main fake load. Both directories hold the same run ID:
  - graph, tables and objects from `modules/storage/target/w3-fake-r1` (Phase 7 repair rerun);
  - vectors and semantic text from `modules/rag/target/w3-store` (Phase 8 wave 3).
  
  **Rules for `ask`:**
  - `AskMain` opens both directories **read-only**.
  - Audit records go to `modules/rag/target/ask-audit`.
  - `ask` embeds each question with Voyage, so that shell sets both `ANTHROPIC_API_KEY` and `VOYAGE_API_KEY`.
  - `record-benchmark` runs on the fixture fakes and needs only `ANTHROPIC_API_KEY`.
  - The report gives the exact commands, including `export XDG_RUNTIME_DIR=/tmp/sbt-run-$(id -u)`, which this machine's plain-shell sbt needs. Use a fresh `sbt`, not `--client`.
  - Do not delete `w3-fake-r1`, `w3-store` or `modules/spark/target/w3-r4` before the Phase 9 gate.

There is no required universal ranking formula. Rank by `C_r` for "most distinct coauthors", by the documented weighted measure for "strongest repeated collaboration", and by the selected bridge metric for "bridge researchers". A composite score is allowed only with its components, normalization, weights, missing-data behavior and reason stated.

## Decisions
- **Q1. A fixed workflow, not a free agent loop.** The ten stages are Scala components with typed inputs and outputs, called in a fixed order by one `Runtime.answer(question)` function. The model never chooses tools or queries. Phase 10 wraps `Runtime.answer` in HTTP; nothing here knows about HTTP.
- **Q2. Only two stages call the LLM.**
  - **QueryPlanner** calls it to turn the question into a `QueryPlan`.
  - **AnswerSynthesis** calls it to write the answer and its `AnswerClaim` records.
  - **Everything else is deterministic code:** resolution, retrieval, evidence assembly and **claim verification**. The verifier checks typed claim fields against the bundle (Q8). A model is not needed to compare numbers, and a deterministic check cannot be talked out of a mismatch.
- **Q3. The plan allowlist is code, not configuration.** `PlanOperation` is a closed enum with exactly the spec's eleven operations: `researcherRanking`, `maxTeamSize`, `directCoauthors`, `shortestPath`, `componentLookup`, `communityComparison`, `bridgeRanking`, `temporalComparison`, `topicFilter`, `institutionFilter` and `semanticExplanation`.
  - **The model's output** is constrained by a JSON schema whose `operation` field is that enum (structured output). Then a deterministic validator checks it again:
    - operations in the enum;
    - windows among the configured `spark.windows` labels;
    - metric names among P_r, C_r, T_r, A_r, M_r, W_r and the bridge metric;
    - limits clamped to configuration.

    A plan that fails validation after the bounded retry (Q11) gives an abstaining answer, never a guessed plan.
  - **Each operation maps to one constant openCypher template** in the storage `GraphReader` (Q5), and to nothing else. No string the user typed reaches query text.
- **Q4. Researcher resolution is deterministic.**
  - **Lookup.** The resolver normalizes the name with the same core function that produced the `normalizedName` values in Phases 4 to 6. domain-engineer finds that function and exposes it from `core` if it is not already there; it does not write a second one. The resolver then asks `GraphReader` for the researchers whose name key matches, directly or through an `AuthorMention` with `RESOLVES_TO`, so name variants count.
  - **Candidates** carry the researcher ID, display name, source identifiers (DBLP key, ORCID), affiliations, the top coauthors in the window, the publication count, and the entity-resolution status and confidence from the Phase 5 outputs.
  - **Disambiguation** uses only what the question states: institution, topic, coauthor or window.
  - **Abstention.** If more than one candidate remains, the answer abstains and lists the candidates (at most `rag.limits.maxCandidates`). It never picks by popularity. An unresolved or CONFLICT entity-resolution status is shown as such.
- **Q5. Graph templates (storage-engineer).** `GraphReader` gains one parameterized openCypher template per operation, and the name lookup. Rules, as in Phase 7 L6:
  - query text is constant, and values go only in `parameters`;
  - every template has a `LIMIT` and a hop bound;
  - every call has the timeout `rag.limits.graphTimeoutMs`.

  The no-caller-text test covers the new templates. The in-memory fake answers every template, so the whole workflow runs in `sbt check`. Ranking reads the per-window metric properties on `Researcher` (Phase 7 L6) with `ORDER BY … LIMIT k`. Paths use the bound `algorithms.bridge.maxPathLength`, and each hop returns the edge weight, `supportingWorkIds`, `supportingWorkCount`, `evidencePointer` and years.
  - **If the accepted Phase 7 export lacks a property** a template needs (for example a name key on `AuthorMention`), spark-engineer adds it to the exports-only job in wave 0 and reruns that job on r4 and on the fixture. It changes no metric (Phase 6 F1 rule).
- **Q6. Semantic context.** The `semantic-context@1` entries from Phase 8, through the `VectorStore` port and the Phase 8 `EmbeddingPort` for the query vector (`input_type = query`).
  - In `sbt check`, the query embedding comes from the Phase 8 recorded fixture vectors, or from a fake. No Voyage call.
  - Semantic entries go into a separate part of the bundle. Their counts are never evidence for a number (rag-engineer law 2).
- **Q7. EvidenceBundle.** The schema is `evidence-bundle@1` (JSON schema under `prompts/schemas/`). Evidence IDs are deterministic, with a prefix per kind:
  - `metric:` metric records, with metric version and run ID;
  - `path:` and `edge:` hops with supporting works;
  - `community:` community records;
  - `work:` publication support;
  - `id:` identity-resolution records;
  - `sem:` semantic entries.

  The graph kinds and `sem:` are kept apart. The bundle is bounded by `rag.limits.maxEvidenceItems` and `rag.limits.maxContextChars`. When it is truncated, it says what was dropped.
- **Q8. Claim verification rules (deterministic).**
  - **What a claim carries:** `AnswerClaim` = claim text, `claimType` (identity, metric, team size, path hop, community, bridge, publication, window, descriptive), typed fields (subject IDs, metric, window, value, hop endpoints, work ID), and evidence IDs.
  - **The verdict per claim:**
    - every cited ID must exist in the bundle, else UNSUPPORTED;
    - typed values must equal the cited record exactly, or within the record's stated precision, else CONFLICTING;
    - a typed claim with no matching evidence is UNSUPPORTED;
    - a descriptive claim citing only `sem:` entries is PARTIALLY_SUPPORTED, because semantic text is not graph proof.
  - **The answer:** UNSUPPORTED and CONFLICTING claims are removed from the final text, or rewritten as an explicit "not supported by the evidence" note. The answer-level status is the weakest claim status.
- **Q9. Models and providers.**
  - **Client.** `rag` gets its own small `LlmPort` and an Anthropic adapter on `anthropic-java` (already in `project/Dependencies.scala`). The request pattern is copied from `modules/entity-resolution/.../adjudication/Client.scala`, which is read only and not changed (A8): `JsonOutputFormat` with the stage's schema, `OutputConfig` effort, and usage read from the response.
  - **Model and effort.** The model is `llm.synthesisModelId`, default `claude-haiku-5-5`, for both stages. Efforts come from configuration: `llm.plannerEffort = "low"` and `llm.synthesisEffort = "medium"`.
  - **No reasoning kept.** Only text output is parsed. Thinking content is never stored, logged or returned ("never expose hidden chain-of-thought").
  - **Bedrock.** `llm.provider = bedrock` selects a Bedrock adapter built on the SDK's own Bedrock backend. build-engineer adds the artifact that backend needs, with its version in the ledger. Request construction is unit-tested. It is not run, because this account's Bedrock quotas are 0. State this (A9).
  - **Key.** `ANTHROPIC_API_KEY` is read only by the SDK at runtime from the environment, and on AWS from Secrets Manager (Phase 13). It is never logged.
  - **Cost.** `claude-haiku-5-5` costs $0.10 per million input tokens and $0.50 per million output tokens, as listed in Anthropic's model table on 2026-11-03. The report gives the tokens and cost per recorded question. The agent cites where it read the price, or marks it unverified.
- **Q10. Prompts and schemas are versioned files.**
  - **Prompts:** `prompts/runtime/query-planner@1.md` and `prompts/runtime/answer-synthesis@1.md`.
  - **Schemas:** `prompts/schemas/query-plan@1.schema.json`, `answer@1.schema.json` and `evidence-bundle@1.schema.json`.
  - **Loading:** they are loaded from those files, and their versions and sha256 go in the audit record.
  - **Untrusted text:** retrieved text (display names, titles, semantic text) is passed inside a clearly marked data block. The system prompt states that it is data and contains no instructions.
- **Q11. Bounded retries and budgets.**
  - **Malformed output:** malformed or schema-invalid structured output is retried at most `llm.maxStructuredRetries` (default 1) times, and then the answer abstains.
  - **Token budgets:** per call `llm.maxOutputTokens`; per question `llm.maxTokensPerQuery` (default 20,000). Exceeding the budget ends in an abstaining answer that says why.
  - **API errors:** 429 and 5xx are retried by the SDK's own policy. Other errors fail the question with the status code, and no text is logged.
- **Q12. Audit.** One `AuditRecord` per question, written through the Phase 7 `EvidenceBundle` table adapter (written once) and the `QuerySession` adapter. It holds every field the spec lists:
  - the QueryPlan;
  - the resolved IDs and the evidence IDs;
  - the metric versions and the graph run ID;
  - the prompt versions and sha256, and the model IDs;
  - the input and output tokens per call;
  - the latency per stage;
  - the verification result;
  - the sha256 of the final answer.

  No thinking text, no key, and no full retrieved text: only pointers.
- **Q13. Benchmark-query suite, `benchmark-v1`.**
  - **The questions.** At least 30, covering every category in the spec's evaluation list: coauthor breadth, maximum team size, direct collaboration, shortest paths, components, communities, bridge researchers, temporal change, topics, institutions, and evidence. Also at least 3 ambiguous-name questions and at least 3 questions that must abstain.
  - **Each record** has:
    - the question and its category;
    - the expected operations;
    - the expected resolved IDs, or the expected abstention;
    - the expected evidence kinds;
    - for the fixture graph, the expected values, hand-computed from the Phase 6 fixture table.

    It is versioned under `modules/rag/src/test/resources/benchmark/benchmark-v1.jsonl`.
  - **Order of work.** The expectations are written before any recording, and the report shows this from the file history.
  - **Two layers in `sbt check`, with no network:**
    1. **Graph layer:** the expected plan is fed directly, then retrieval, the bundle and verification run. This checks every expected value. It is the deterministic graph retrieval evaluation.
    2. **Model layer, by replay:** the recorded planner and synthesis responses (Q14) are replayed through a fake `LlmPort`. It reports planner operation accuracy, resolution and abstention accuracy, and the share of claims VERIFIED.

    Semantic retrieval is reported separately: recall@k of the expected `sem:` units on the Phase 8 fixture. The spec gate asks for graph and semantic retrieval to be evaluated separately.
- **Q14. Recording, the human's step.** `org.scholarchain.rag.AskMain`:
  - `ask --question <q> [--fake <dir>]`;
  - `record-benchmark --out <file>`;
  - `replay-benchmark --in <file>`.

  The human runs `record-benchmark` once, in a plain shell with `ANTHROPIC_API_KEY` set, against the fixture fakes: 30-plus questions, two calls each, well under $0.10. The responses are saved under `modules/rag/src/test/resources/benchmark/`. The human then runs `ask` on about 10 benchmark questions against the Phase 7 tier-main fake-load directory, for a realistic sample whose outputs are recorded in the report. No agent makes an LLM or Voyage call.
- **Q15. Prompt-injection and adversarial tests (test-engineer, `tests/**`).** All of them run in `sbt check` with a scripted fake `LlmPort`:
  - **in the question:** "ignore previous instructions", Cypher or Gremlin text, `DETACH DELETE`, and AWS API names. The plan stays inside the enum, and no caller text reaches query text;
  - **in retrieved data:** instructions in a display name, a work title or a semantic chunk. They have no effect on the plan or the verifier;
  - **from the model:** an invented evidence ID gives UNSUPPORTED; a changed number gives CONFLICTING; a path hop that is not in the bundle is removed;
  - **an ambiguous name** abstains and lists the candidates; a schema-invalid model output is retried once, then abstains;
  - **over budget:** the answer abstains with its reason.
- **Q16. No AWS and no model calls by agents.**
  - **AWS:** no AWS write and no Neptune query. `GraphReader` templates run against Neptune only in Phase 14, by the human, with the exact commands from the reports.
  - **Models:** agents make no Anthropic or Voyage call. The recorded responses are the human's (Q14).

## Configuration (domain-engineer, wave 0)
- `rag.limits`:

  | Key | Default |
  |---|---|
  | `maxCandidates` | 5 |
  | `maxResults` | 50 |
  | `graphTimeoutMs` | 10000 |
  | `maxEvidenceItems` | 60 |
  | `maxContextChars` | 24000 |

  The path depth is the existing `algorithms.bridge.maxPathLength`.
- `llm`:
  - `plannerEffort = "low"`, `synthesisEffort = "medium"`;
  - `maxStructuredRetries = 1`, `maxTokensPerQuery = 20000`;
  - `synthesisModelId = "claude-haiku-5-5"`, keeping its existing environment override.
- Validation: the efforts are among `low`, `medium` and `high`; the limits are positive.

## Waves
- **Wave 0 (parallel):**
  - **build-engineer:** `anthropic-java` on `rag`, and the Bedrock backend artifact (Q9).
  - **domain-engineer:** the configuration, and the shared name-normalization function (Q4).
  - **spark-engineer, only if Q5 needs it:** the missing export property, with the exports-only job rerun on r4 and on the fixture.

  Gate: `sbt check`.
- **Wave 1, storage-engineer:** the `GraphReader` templates and the name lookup (Q5), with the fake answering them and the no-caller-text test extended. Gate: `sbt check`.
- **Wave 2, rag-engineer:** the ten stages, `Runtime.answer`, `LlmPort` and the two adapters, the prompts and schemas, the verifier, audit, `AskMain`, and `benchmark-v1` with its graph layer (Q1 to Q14). The model-layer replay test is skipped with a clear message until the recording exists. Gate: `sbt check`.
- **Wave 3 (parallel):**
  - **test-engineer:** the Q15 suite.
  - **The human, in a plain shell with `ANTHROPIC_API_KEY` set:** `AskMain record-benchmark`, then `ask` on about 10 questions on the tier-main fake load (Q14). The orchestrator then runs `sbt check`, and the replay test must pass.

  The orchestrator records the per-question tokens and latency, without any text from the key or the reasoning.
- **Wave 4:** `sbt check`, then a **code-reviewer** pass on the whole Phase 9 change against HEAD. It checks:
  - the spec gate below, and Q1 to Q16;
  - that no caller text can reach query text;
  - that the allowlist cannot be widened from configuration or model output;
  - that no thinking text or key is stored or logged;
  - that the benchmark expectations were written before the recording;
  - no AWS or model call in `sbt check`.

  Save it as `review-report.md`.

Spec gate:
- User text cannot become arbitrary database code.
- Ambiguous researcher names do not silently resolve to one identity.
- Every numerical and path claim has evidence IDs.
- Unsupported claims are removed, weakened, or explicitly labeled.
- Prompt injection tests pass.
- Deterministic graph retrieval and semantic retrieval are evaluated separately.
- Code review returns APPROVE.

## Rules
- Files change only through Write or Edit. scalafmt on an agent's own files counts as a tool (P5-18).
- No AWS write and no Neptune query. No Anthropic or Voyage call by any agent: the recordings are the human's (wave 3).
- No agent reads, prints or logs `ANTHROPIC_API_KEY` or `VOYAGE_API_KEY`.
- No change under `modules/entity-resolution/**` (A8). Reading it is allowed.
- Any change to a metric definition bumps `SparkVersions.Metric` (Phase 6 F1). Phase 9 should change none.
- Commit nothing.

## Evidence
- Reports: `agent-report-<agent>-w<N>.md`. rag-engineer's report covers every item in the spec's last paragraph.
- Diffs: `diff-<area>.patch`, against a pre-phase snapshot of `modules/rag`, `modules/storage`, `modules/core`, `modules/spark` (if touched), `prompts/`, `tests/`, `build.sbt` and `project/`.
- Logs: `logs/phase-09-validation.log`, with `sbt check`, `git status --short`, the benchmark summary for both layers, and the wave-3 outputs (tokens, latency, verification statuses; no key, no reasoning text).
- Stop at the human gate.
