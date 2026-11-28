STATUS: COMPLETE
OWNER: rag-engineer
WORK ORDER: Phase 15 read-only check of the window 1 vector-only result (experiment A, DIRECT_COAUTHORS question)
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: Read, grep and sed on modules/rag, modules/core, prompts/runtime and agent-report-rag-engineer-max-units.md. No sbt, no AWS.
TEST RESULTS: not run (read-only)
VALIDATION RESULTS: Everything below is from reading code. I did not see the audit record or the answer JSON. The "model returned an empty claims list" cause in point 2 is an inference from your observations (0 claims, 650 output tokens, INSUFFICIENT_EVIDENCE). It is not observed.

1. VECTOR-MODE PATH
- The human's pointer is right. Runtime.scala:301 returns `Nil` for graph facts when `mode == RetrievalMode.Vector`. The graph retrieval covers metrics, paths and communities, and the `retrieve` stage timer wraps only that branch. This is why `retrieveMs` is 0.
- The planner still runs, because `run` always plans when no fixed plans are given (Runtime.scala:461-486). Researcher resolution still runs (Runtime.scala:297-298; scaladoc :117-118). So an ambiguous or unknown name would still abstain.
- Semantic search runs in every mode except Graph (Runtime.scala:305-309, which calls `deps.semantic.retrieve(question, s.runId)`).
  - SemanticStage.scala:99-131 embeds the question (`InputType.Query`) and queries every distinct index from `cfg.storage.vectorIndexes`: researcherProfile, community, paperAbstract, path and topicInstitution (:78-87).
  - Each index is queried with top-K = `limits.maxCandidates`, which is 5 (scholarchain-defaults.conf:148).
  - With `restrictSemanticToRun` true (the default, defaults.conf:167; orchestrator confirmed no override in Terraform), each query carries a `MetaFilter.Eq(RunId, served runId)` (SemanticStage.scala:108-110, :113).
  - Hits with another embedding model or template version are dropped (:93-97, :125). The rest are sorted by distance and cut to `maxCandidates * 2` (:126-129).
- The 5 evidence items: only paper-abstract has A-tagged vectors, so that one index returns its top 5, which is at most 5 hits. The other indexes return 0. Each hit becomes an `EvidenceType.Semantic` item with `kind=semantic` and the S3 text in `text` (SemanticStage.scala:143-164). They are title-only paper units for the 2,000 A papers. This matches "5 evidence items" against 15 in fused mode (graph facts plus the same semantic items). The count of 5 is consistent with the code but I did not see the items.
- `graph = Nil` goes into `builder.build(...)` (Runtime.scala:329-336). Bundle order is graph first, then semantic (EvidenceBuilder.scala:25).

2. WHY INSUFFICIENT_EVIDENCE
- The bundle is not empty (5 items), so the "No evidence was found" abstention at Runtime.scala:490-496 is not the cause. Synthesis was called (~650 output tokens), so the planner and the bundle check did not abstain.
- The most likely cause is that the synthesis returned an empty `claims` list, which the prompt tells it to do. prompts/runtime/answer-synthesis.v2.md:68: "If the evidence does not answer the question, return an empty `claims` list and say why in `limitations`." Rule 2 says a claim that states a number or relation must cite graph evidence, never only a SEMANTIC item. Synthesis.scala:91-104 labels the semantic block "descriptive only, not proof of any edge or number".
- Then Runtime.scala:530-538 runs: `assembled.claims.forall(c => !requiresEvidence(c.status))` is true for an empty list. It throws the abstention InsufficientEvidence with "No claim of the answer could be verified against the evidence, so no answer is given." That matches HTTP 200, 0 claims, SUCCEEDED, INSUFFICIENT_EVIDENCE.
- The verifier is not what refused. If the model had written typed claims such as METRIC, PATH_HOP or IDENTITY, they would have been UNSUPPORTED. The typed rules read only `graph = cited.filterNot(_.isSemantic)` (Verifier.scala:233, :357-368). Those claims would still appear in the response, because `abstainClaims` keeps them (Runtime.scala:532). You saw 0 claims, so this did not happen.
- Even a DESCRIPTIVE claim over semantic items would not abstain. It is PARTIALLY_SUPPORTED, "semantic-only" (Verifier.scala:734), and PARTIALLY_SUPPORTED is kept (Enums.scala:179). The model chose not to make such a claim. That is a model choice, and it could differ on another run.
- Designed behaviour: yes, as far as code and prompt go. A DIRECT_COAUTHORS question needs `edge`, `metric` and `identity` graph facts, and vector-only mode cannot supply them. Abstaining is the intended outcome, and it is correct, because vector similarity is never proof of a coauthorship edge. The abstention text is generic, though: it does not say "vector-only mode, no graph evidence". The audit records `retrievalMode` when it is not Fused (Runtime.scala:605, Audit.scala:205).

3. WHAT VECTOR-ONLY CAN ANSWER
- It can produce claims only as DESCRIPTIVE ones citing SEMANTIC items. The best status is PARTIALLY_SUPPORTED, reason "semantic-only", with the label "[partially supported: descriptive context, not graph proof]" appended (Verifier.scala:734; the earlier report, point 2).
- Not reachable: VERIFIED, and every typed claim (metric, path hop, community, identity, publication, team size). Typed claims are checked against graph items only, so a semantic-only typed claim is UNSUPPORTED.
- Answerable question types: "what is X's research about", "what kind of papers on Bayesian optimization", "which papers/researchers look related to topic T". In practice that means topic or semantic descriptions over profile or paper text. The answer is a sentence or two with a PARTIALLY_SUPPORTED label and a number-free, relation-free statement.
- The planner still has to produce a valid plan with an allowed operation, and a named researcher must still resolve (Runtime.scala:297-298).
- Indexes needed: at least one populated for the served run's `runId`, because of the run filter. Hits from another run are invisible.
  - Window 2 served from B: researcher-profile (4,000 units) and paper-abstract (the up-to-3,000 new units) vectors are visible. Paper vectors that A already wrote with the same text stay tagged to A and are invisible to B (orchestrator note at agent-report-rag-engineer-max-units.md:156-160).
  - Community, path and topicInstitution are empty, so they add nothing.
- Profile text mentions the researcher and their collaborators, so a "who is Masaki Adachi" or "what does he work on" question could yield a PARTIALLY_SUPPORTED answer. The coauthor list question still cannot be VERIFIED.
- Caveat from the earlier report: a descriptive claim that cites any graph item and no semantic item can be VERIFIED. In vector mode no graph item exists, so that path is closed.

4. COST WASTE
- Yes, it costs money without value for a graph-evidence question. Both model calls (planner and synthesis) run for every vector-only query (~10.3k input and ~650 output tokens per query), although the vector-only result for DIRECT_COAUTHORS cannot contain a graph claim.
- Planning is still needed to resolve names and pick the window, so only the synthesis call is avoidable. One sentence, no change made: a vector-mode run could skip synthesis, or abstain with a "vector-only mode has no graph evidence" message, when the plan's operation needs graph facts and the bundle holds only SEMANTIC items.

ASSUMPTIONS: The audit fields you quoted are accurate. Defaults are not overridden in the deployed environment, per the orchestrator note.
RISKS: The empty-claims cause in point 2 is inferred. Fused queries with the same semantic items give 9-12 claims, so the synthesis model behaves as expected when graph facts exist. One vector-only query's `claims` list from the audit would confirm it.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: n/a
NEXT GATE: the orchestrator decides whether to keep vector-only runs as a measurement of retrieval cost and recall only, and which window 2 question types to use for vector mode.

Prompt and schema versions: unchanged (answer-synthesis v2 read, query-planner v1). Nothing touched.
Allowed plan operations: unchanged. DIRECT_COAUTHORS (Retrieval.scala:318) is one of them.
Benchmark results: not run (read-only).

---
Orchestrator notes (not part of the agent's report):
- Confirms the human's reading: the vector-only abstention is designed behaviour for a graph question.
- For E: vector-only can reach at most PARTIALLY_SUPPORTED, only with descriptive claims over semantic items; E's
  comparison must report answerStatus distributions per mode per question type, not "VERIFIED rate" alone.
- The suggestion to skip synthesis in vector mode for graph-operation plans is a Phase 17 candidate (rag-engineer),
  the human's call; not part of the window-2 prep set.
