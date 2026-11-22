# Phase 09 — final report (orchestrator, 2026-11-22)

**STATUS: stopped at the human gate.**
- Wave 4 is complete. The code review (with one repair round) ends in **APPROVE**.
- The last `sbt check` is green, with the model-layer replay of the Phase 9 recording run and passing.
- Nothing was committed. No agent and no orchestrator step made an AWS, Anthropic or Voyage call. Only the human ran `record-benchmark` and `ask`.

Every path below is relative to the repository root. Details are in `docs/agent-runs/phase-09/orchestrator-notes.md`, which has the reconciliation D1 to D25 and every routing decision; `review-report.md`; and `logs/phase-09-validation.log`.

## What Phase 9 delivered

**Runtime collaboration-analysis workflow (rag-engineer, `modules/rag/**`, `prompts/**`)**
- **Ten stages in a fixed order behind `Runtime.answer`:** QueryPlanner, ResearcherResolver, CollaborationMetrics, PathFinder, CommunityAnalyst, SemanticContext, EvidenceBuilder, AnswerSynthesis, ClaimVerification, Audit. Only the planner and synthesis call a model; everything else is deterministic code (Q1, Q2).
- **Allowed plan operations:** the closed core enum `QueryOperation`, with exactly the spec's eleven:
  - RESEARCHER_RANKING, MAX_TEAM_SIZE, DIRECT_COAUTHORS, SHORTEST_PATH, COMPONENT_LOOKUP, COMMUNITY_COMPARISON;
  - BRIDGE_RANKING, TEMPORAL_COMPARISON, TOPIC_FILTER, INSTITUTION_FILTER, SEMANTIC_EXPLANATION.

  Plans are validated against that enum, the configured windows, the metric allowlist and the limits. Neither configuration nor model output can widen it (K1, Q3).
- **Prompts and schemas** (versioned files, sha256 in the audit):

  | Version | File | sha256 |
  |---|---|---|
  | `query-planner@1` | `prompts/runtime/query-planner.v1.md` | `60324d87…` |
  | `answer-synthesis@2` | `prompts/runtime/answer-synthesis.v2.md` | `90d0a215…` |
  | `query-plan@1` | `prompts/schemas/query-plan.v1.schema.json` | `7b13dd08…` |
  | `answer@2` | `prompts/schemas/answer.v2.schema.json` | `ba53eeca…` |
  | `evidence-bundle@1` | `prompts/schemas/evidence-bundle.v1.schema.json` | `1c89eba6…` |

  The superseded `answer-synthesis@1` and `answer@1` stay byte-identical, and a test pins them.
- **Identity resolution (H9):**
  - **Lookup:** `Hashing.normalizeKey`, matched on the exported `nameKey` and `baseNameKey`, directly and through `RESOLVES_TO`.
  - **Tiers:** a resolved researcher, an unresolved researcher, or a mention only. An incomplete result set never picks one researcher.
  - **Ambiguity:** abstains AMBIGUOUS_RESEARCHER with real candidates, never by popularity.
  - **Not found:** RESEARCHER_NOT_FOUND.
- **Verification (deterministic, Q8):** typed claim forms are checked against typed evidence. The reason codes and rules are in `modules/rag/README.md` and `agent-report-rag-engineer-w3r.md` / `-w4-r1*.md`.
  - **Figures:** a figure must appear among the cited facts' numbers or the claim's typed fields; IDs, pointers and titles are not a source of allowed figures.
  - **Model notes:** shown only under a "not verified" label, and dropped when they state a figure.
  - **Removal:** UNSUPPORTED and CONFLICTING claims are removed from the text, and the answer counts them.
  - **Answer status (H14):** the weakest status over the claims kept in the answer.
- **Abstentions:** NO_VALID_PLAN, AMBIGUOUS_RESEARCHER, RESEARCHER_NOT_FOUND, INSUFFICIENT_EVIDENCE, TOKEN_BUDGET_EXCEEDED, MODEL_FAILURE.
- **LLM ports:**
  - `LlmPort` with an Anthropic adapter (`anthropic-java` 3.8.0, model `claude-haiku-5-5`, structured output, efforts from configuration, text only, so thinking is never stored);
  - a Bedrock adapter, whose request construction is tested only; it has never run (quota 0, A9);
  - recording and replay ports.
- **Budgets:** `llm.runtimeMaxOutputTokens` 8192 and `llm.maxTokensPerQuery` 50000 (H9). Malformed output is retried within `llm.maxStructuredRetries`.
- **Audit (`rag-audit@1`):** written through the `EvidenceBundles` and `QuerySessions` ports. It holds plans, IDs, evidence pointers, versions, sha256 values, tokens, latency, verdicts and the answer sha256. No thinking, no key, no retrieved text.
- **`AskMain`:** `ask`, `record-benchmark` and `replay-benchmark`.

**Supporting changes**
- **core (domain-engineer):**
  - K1 and K2 enums, IDENTITY and SEMANTIC evidence types, typed claims;
  - several plans and windows per answer, abstentions with candidates, truncation notes;
  - `rag.limits`, `rag.ranking.bridgeMetric` (`externalCommunitiesTouched`, H1), `rag.runtime.*` (H3);
  - the H14 validator.
  `schemaVersion` stays 1 (H2).
- **spark (spark-engineer):** `nameKey` and `baseNameKey` on `Researcher` and `AuthorMention`. r4 was re-exported in place: 1048 of 1052 files are byte-identical, and the Phase 7 export is kept beside it (D8, D17).
- **storage (storage-engineer):** 14 `GraphReader` reads over 59 constant openCypher templates, with a typed Neptune timeout and both fakes.
- **build (build-engineer):** `anthropic-java` and `anthropic-java-bedrock` on `rag`. The assembly concatenates LICENSE and NOTICE texts.
- **tests (test-engineer):** the Q15 suite in `tests/adversarial/Q15*.scala`: 100 tests.

## Spec gate, line by line

| Gate line | Result | Evidence |
|---|---|---|
| User text cannot become arbitrary database code | **Holds** | Every query text is a constant from `modules/storage/src/main/scala/org/scholarchain/storage/CypherTemplates.scala` (`allTexts`), built from closed allowlists; values travel only in `parameters`. Q15: 34 injection tests, including a recording executor over the real `CypherGraphReader` (every sent text is in `allTexts`, with no write word and no injected string). Review checklist 1 and 3: holds. |
| Ambiguous researcher names do not silently resolve | **Holds** | Three-tier resolver. On r4, "Wei Wang" (134 homonyms) and "Dacheng Tao" (2 resolved vertices) abstain with candidates; "Radu Timofte" resolves (`logs/w3r-ask.log`). Q15AbstentionSpec has 21 tests, including 24 shape sweeps. Re-review: holds, with nit R4 past 10,000 rows. |
| Every numerical and path claim has evidence IDs | **Holds** (after the wave-4 repair) | A typed claim must match cited typed evidence. Free-text figures are checked against the cited facts' numbers only. Model notes with figures are dropped. Q15FiguresAndNotesSpec: 17 tests, including a poisoned-title injection. Re-review: fixed; residuals R1 (conservative) and R2 (minor). |
| Unsupported claims are removed, weakened or labelled | **Holds** | UNSUPPORTED and CONFLICTING are removed with a count note; PARTIALLY_SUPPORTED is labelled; model notes appear only under "Model notes (not verified against the evidence): ". Re-review question 3: line 4 holds. |
| Prompt-injection tests pass | **Holds** | Q15: 100 tests, all passing in `logs/w4-repair-gate-check.log` (integrationTests 291 of 291). |
| Graph and semantic retrieval are evaluated separately | **Holds** | Graph layer (fixed plans): 52 of 52 questions, 123 of 123 values, 168 of 168 reference claims VERIFIED. Semantic recall on the Phase 8 fixture: @1 90.0 %, @3 100.0 %. Model layer by replay: planner 94.2 %, resolution and abstention 94.2 %, claims VERIFIED 90.1 % (219/243), replay refused 0. |
| Code review returns APPROVE | **Holds** | `review-report.md`: REQUEST_CHANGES (2 major) → one repair round → **APPROVE**. |

## Benchmark and recording results (Q13, Q14)

- **`benchmark-v1`:**
  - 52 questions, covering all spec categories, 3 ambiguous names, and 5 that must abstain;
  - expectations written before any code or recording (17:17 and 17:19, frozen in `benchmark-frozen-w2/`).
- **Phase 9 recording** (H15, `modules/rag/src/test/resources/benchmark/recording-v1.jsonl`, `94a30fde…`):
  - 433,469 input and 66,107 output tokens, **$0.0764**;
  - no `max_tokens` stop and no failure.
- **First recording attempt:** superseded by the prompt v2, kept in `evidence/`. It cost $0.0709.
- **`ask` on r4, 10 questions:** 15 to 34 s each, **$0.024**.
  - 7 answers are VERIFIED under H14, including Wei Wang 0115.
  - 1 is PARTIALLY_SUPPORTED (bridge ranking, from a semantic-only descriptive claim, by design).
  - 2 abstain AMBIGUOUS_RESEARCHER: "Wei Wang", and "Dacheng Tao" in the path question.
  - The first attempt's `ask` cost $0.016.
- **Total model spend in Phase 9:** about $0.19, plus 20 Voyage query embeddings. All of it by the human.
- **Prices:** `claude-haiku-5-5` at $0.10 and $0.50 per million input and output tokens (H1).

## Review result

- **First review** (`review-report.md`): REQUEST_CHANGES, with 2 major, 11 minor, 1 process and 1 nit finding.
  - The two majors:
    - **Finding 1:** the figure check counted digits inside IDs.
    - **Finding 2:** unlabelled model limitations reached the answer.
  - The three H15 questions were answered:
    1. **"Dacheng Tao":** one person split upstream into two vertices.
    2. **`hop-in-evidence`:** a stale reason code (now fixed).
    3. **The removed IDENTITY claim:** a model copy error, by one hex digit.
- **Repair round:**
  - build-engineer fixed 13;
  - rag-engineer fixed 1, 2, 3, 4 (reason code), 7, 8, 9, 10, 11 and 12;
  - test-engineer added the Q15 cases for 1 and 2, which also found an injection route in the first fix for 1; it was then closed.
  - Every fix has a test shown failing first, except the README (12). No red check needed more than 2 fixes.
- **Re-review: APPROVE.** New minor items R1 to R4 are recorded below.

## Known limits

1. **Planner misses b37, b38 and b44** (H11): "papers on X" planned as TOPIC_FILTER, and a descriptor hint left empty. Planner prompt v2 is not adopted.
2. **R1:** a true claim about a DBLP-homonym researcher that cites a fact without a name field is removed (conservative).
3. **R2:** an ID-shaped token that is in no cited fact can hide a figure.
4. **R3:** after a core-validation fallback, a verdict status VERIFIED is paired with core status UNSUPPORTED.
5. **R4:** past 10,000 name matches with one real researcher, the answer abstains INSUFFICIENT_EVIDENCE.
6. **Finding 5:** the pre-call budget check does not reserve `maxOutputTokens` (a worst-case overrun of 8,192 tokens, about $0.004).
7. **Finding 6:** IDENTITY claims for institutions prove the researcher, not the affiliation. A full fix needs the institution in `subjectIds`, so a prompt or schema change and a new recording.
8. **Finding 4, endpoint rule:** a hop to an `sc-mention` Researcher vertex (51,427 on r4) cannot be a core PATH_HOP claim, so such true hops are removed.
9. **"Dacheng Tao" split upstream** (entity resolution, outside Phase 9 by A8): `dblp:homepages/46/3391` and `orcid:0000-0002-5979-578X` are one person.
10. **Model notes:** quantity words outside the number list ("several", "both") and relational sentences pass, but only under the "not verified" label.
11. **Live Neptune:** the openCypher templates are checked as text and against fakes, never run on Neptune (Phase 14, with the read-only commands in `agent-report-storage-engineer-w1.md`). D18: on the local file graph, `ask` runs without the timeout.
12. **Bedrock:** the adapter has never run (quota 0, A9).
13. **For Phase 10:**
    - prompts load by path (D22), so the service image must ship `prompts/`;
    - the audit record is defined in rag (D10), and must move to core if services parse it;
    - the H14 status meaning needs documenting in the API.
14. **Other minor points, accepted:**
    - D25: METRIC is reused for non-collaboration values, behind a closed allowlist;
    - `PROFILE` is unused (D5);
    - the Apache license text repeats in the fat jar;
    - finding 15: whether storage port types fit CLAUDE.md's "records that cross a module boundary are defined in core" (constitutional).

## For the human

1. **Decide the Phase 9 gate:** write `human-gate.md` and `commit.txt`, and commit.
2. **Confirm or reverse the orchestrator's decisions made during the run.** Each is code-only and leaves the recording valid. All are in `orchestrator-notes.md`.
   - **Finding 2's form:** labelled model notes, with figures dropped, rather than dropping all model notes.
   - **The narrowed finding-4 rule:** `core-validation-failed` only when a kept verdict is overturned.
   - **The narrowed finding-1 exemption:** quoted IDs, and the DBLP homonym suffix of a cited display name.
   - **The wave-3R "step 0"** before domain-engineer.
   - **The wave-4 H14 routing** (one red check repaired by its owner).
3. **Decide whether to schedule fixes for the known limits.** R1 to R4 and finding 5 are code-only, owner rag-engineer. Finding 6 and planner v2 need a prompt or schema change and a new recording. The finding-4 endpoint rule is domain-engineer and the human. The "Dacheng Tao" split is entity-resolution-engineer.
4. **Rule breaks the agents reported themselves**, all inside their own paths, recorded in the notes and the review:
   - shell or python edits instead of Write or Edit (rag-engineer three times, test-engineer once);
   - one period of two concurrent `sbt check` runs (rag-engineer);
   - `timeout`-wrapped checks and two leftover watchers or loops, which I stopped through the harness.
5. **Kept until this gate (H5):**
   - `modules/spark/target/w3-r4` (with `export.phase7/` and `load-manifest.phase7.json`);
   - `modules/storage/target/w3-fake-r1`;
   - `modules/rag/target/w3-store`;
   - `modules/rag/target/ask-audit`.
   After the gate they may be removed by the human.
6. **Evidence:**
   - all agent reports, verbatim (`agent-report-*.md`, 19 files);
   - `review-report.md`;
   - the regenerated diffs `diff-{core,spark,storage,rag,prompts,tests,build}.patch` against the snapshot of `0888372`;
   - `logs/` (every check, red run, wave-3 log, `phase-09-validation.log`, `git-status-after-w4.txt`);
   - `evidence/recording-v1-attempt1.jsonl`;
   - `benchmark-frozen-w2/`.
