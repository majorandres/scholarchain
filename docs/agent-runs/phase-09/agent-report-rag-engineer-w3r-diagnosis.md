DIAGNOSIS ONLY. No file under modules/**, prompts/**, tests/** or docs/agent-runs/** was changed. No sbt, no AskMain, no model, Voyage or AWS call.

Scratch dir S = /tmp/claude-1001/-home-majorandres-scholarchain/3bf0062b-4577-45eb-856d-b7004d0466a0/scratchpad

# 1. Per defect: cause, evidence, planned fix and test

## Defect 1: output cap (b22, b27, b28, b47; ask #5, #8, #9)

**Cause, confirmed in two parts.**

(i) The cap is too low.
- `Synthesis.scala:125` and `Planner.scala:376` pass `cfg.llm.runtimeMaxOutputTokens` as `max_tokens`.
- `SdkLlm` reads text blocks only (`Llm.scala:138-143`). Thinking is never stored, so it cannot be measured directly.
- Recording evidence:
  - The six `stopReason=max_tokens` replies all have `outputTokens = 2048`.
  - b22 retry: 2048 output tokens but only 27 characters of text.
  - b47 retry: 1779 characters (about 900 tokens) in 2048 tokens.
  - Planner baseline (effort low, no cut): about 2.0 characters per output token. Several successful synthesis replies run at 0.85 to 1.0 characters per token (b01 0.95, b07 0.87, b08 0.85). That is roughly half of their output tokens not appearing as text.
- Longer claim lists need about 1.7k to 2k text tokens by themselves, and the successful replies peak at 1763 and 2045 tokens. That leaves no room for adaptive thinking under a 2048 cap. Thinking counts toward `max_tokens`.

(ii) The budget refuses the retry.
- `Types.scala:70-83` is the pre-call check. It estimates input only: `(system+user chars)/3+1`. It does not reserve `maxOutputTokens`.
- `Types.scala:107-121` is the post-call check. It discards a reply that pushes the total over `maxTokensPerQuery`.
- Ask #5: planner 2904+92 = 2,996. Attempt 0 was 11,782 in plus 2,048 out. Used 16,826. The retry estimate is about 11.8k, giving 28.6k, which is over 20,000. Refused before the call (`in=0 out=0 over-budget`).
- Benchmark b28: planner 3,006 + 6,436 + 2,048 = 11,490. The retry (6,483 in, 2,045 out, a valid reply) took the total to 20,018, which is over 20,000. A valid reply was discarded, by 18 tokens.
- b22 and b47 are the same. The retry was cut again and was then discarded post-call.

**With H9 (8192 and 50000).**

| Case | Worst-case arithmetic | Limit |
|---|---|---|
| Ask #5 (largest in = 11,782) | before retry: 2,996 + 11,782 + 8,192 = 22,970 | |
| | pre-call: 22,970 + 11,829 = 34,799 | 50,000, passes |
| | after retry: 34,799 + 8,192 = 42,991 | 50,000, passes |
| Ask #8 (11,455 in) and #9 (11,655 in) | about 42.4k to 42.9k | 50,000, passes |
| Benchmark, every question: planner + 2 x (synthesis in + 8192) | worst is b22, 34,526 | 50,000, passes |

The bounded retry therefore always runs, and never over-budgets, even if both attempts hit the full 8192.

**Does rag need a code change beyond reading the new values? No.**
- `Synthesis.scala`, `Planner.scala`, `Audit.scala:128,146` and `AskMain.scala:373` already read the config.
- I will not reserve `maxOutputTokens` in the pre-call estimate. At 50,000 it is not needed. Treat it as an optional hardening for the review.
- Test impact (a rag-owned problem): five rag tests hard-code the old defaults and go red the moment domain-engineer changes them.
  - `RuntimeSpec.scala:92` (2048)
  - `RuntimeSpec.scala:235` ("20000", plus scripted tokens 17000+3000)
  - `PlannerSpec.scala:237` (2048)
  - `PlannerSpec.scala:354` ("20000", plus 19000+2000)
  - `LlmSpec.scala:93` (default 2048)

**Planned fix and tests.**
- Make those five assertions read `RT.cfg.llm.*`, and derive the scripted token counts from the budget.
- Add a replay-shaped test with the b28 numbers (planner 3,006; attempt 1 6,436+2048 `max_tokens`; retry 6,483+2045 `end_turn`).
  - With `cfgWith(Map("SCHOLARCHAIN_LLM_RUNTIME_MAX_OUTPUT_TOKENS" -> "2048", "SCHOLARCHAIN_LLM_MAX_TOKENS_PER_QUERY" -> "20000"))` it must give TOKEN_BUDGET_EXCEEDED. This is the failing-first demonstration, and it runs now.
  - With the defaults after domain's change it must give an answer.
- A test that the worst case (planner + 2 x (largest recorded input + 8192)) is below the default budget.

**Ordering problem for the orchestrator.**
- Domain-engineer's `sbt check`, and the SubagentStop marker, will go red on those five rag tests. Domain cannot edit them.
- Either:
  - (A) I run a small "step 0" first. It makes the five assertions config-driven, so they are green before and after domain's change. Domain then runs `sbt check` normally. **I recommend this.**
  - (B) Domain's gate is `core/test` only, and the full check waits for the wave-3R gate.

## Defect 2: name resolution (ask #2 and #3, benchmark resolution misses)

**What the "3" are.** From the r4 `Researcher-00000.csv`, read-only. All three are direct matches. Each has `nameKey` and `baseNameKey` equal to "radu timofte".
1. `dblp:homepages/24/8616`
   - resolved=true, mentionCount 180, C_r 845.
   - It also matches through mentions: 180 `AuthorMention` rows have nameKey "radu timofte" and `RESOLVES_TO` this ID.
   - Its four match rows (Direct nameKey, Direct baseNameKey, ByMention nameKey, ByMention baseNameKey) are already merged into one `NameCandidate` by storage (`GraphReads.assemble`, `GraphReads.scala:357-370`).
2. `sc-mention:v1:73f07667...` is a `Researcher`-label vertex with resolved=false, mentionCount 1, and no RESOLVES_TO.
3. `sc-mention:v1:7cb7db74...` has the same shape.

So the "3" are three vertices, not three matches of one researcher. Matches that lead to the same resolved Researcher already count once in storage.

**Why the candidate list is empty and the reason is INSUFFICIENT_EVIDENCE.**
- `Resolver.scala:127-164`: `first` has 3 rows. They go to the ambiguity branch. The message says "matches 3" (`narrowed.size`).
- `candidatesOf` (`Resolver.scala:244`) keeps only `Ids.isResearcherId`. A `sc-mention:` ID fails that test, so 1 candidate survives.
- `Resolver.scala:156-163`: with fewer than 2 candidates it throws `AbstentionSpec(InsufficientEvidence, message)` without candidates. The audit shows `{"reason":"INSUFFICIENT_EVIDENCE","candidates":0}` for #2 and #3.

**Scale in r4** (`Researcher-00000.csv`, counted):
- 51,427 unresolved `sc-mention:` Researcher vertices.
- 159,439 resolved `dblp:` vertices.
- 24,879 `orcid:`, 3,113 `openalex:`, 2,230 `sc-researcher:` (all resolved=true).
- 10,963 names have exactly one resolved researcher plus at least one mention vertex.
- 2,795 names have 6 or more vertices including mention vertices (for example `yali wang 0001`: 17 vertices, 16 of them mention vertices).
- The bug hits every such name.

**Hazard found.**
- `researchersByNameKey` orders by researcher ID: `dblp` < `openalex` < `orcid` < `sc-mention` < `sc-researcher`.
- A page of `maxCandidates+1` (6) rows can be filled with mention vertices. That can hide a resolved `sc-researcher:` researcher.
- The fix must therefore re-query when a full page contains a mention vertex.

**Fix, meeting H9 defect 2 exactly (rag only, `Resolver.scala`).**
1. Group by researcherId (already done in storage). Split into three tiers:
   - resolvedReal: `resolved && Ids.isResearcherId`;
   - unresolvedReal: `!resolved && Ids.isResearcherId` (the fixture's Una sc-researcher);
   - mentionOnly: `!Ids.isResearcherId`, meaning `sc-mention:` vertices.
2. If a page of `maxCandidates+1` is full and holds a mentionOnly row, re-query once with `CypherTemplates.MaxLimit`. If that is also full, treat the result as incomplete ("more than N").
3. If resolvedReal has exactly one entry, choose it. Count the others (unresolvedReal plus mentionOnly) as `unresolvedNameMatches` on `ResolvedResearcher`. They are never `ResearcherCandidate`s. This settles D24.
4. If resolvedReal has 2 or more, narrow by hints as today. If more than one remains, abstain AMBIGUOUS_RESEARCHER with at most `maxCandidates` candidates, and "more than N" when truncated. Candidates always come from real IDs, so there are at least 2 by construction.
5. If resolvedReal is empty:
   - one unresolvedReal: choose it, shown `resolved:false`, as today (b13 and b18 expect this);
   - 2 or more unresolvedReal: ambiguity rule as above;
   - only mentionOnly: abstain RESEARCHER_NOT_FOUND, with a message saying only unresolved author mentions match, and how many.
6. Delete the INSUFFICIENT_EVIDENCE branch for names (`Resolver.scala:160-163`). A graph timeout from `GraphGuard` stays INSUFFICIENT_EVIDENCE. That is a read failure, not a name problem.
7. Surface the note without changing the synthesis input. `Runtime.scala` appends a deterministic note to the `notes` list passed to `AnswerAssembler.assemble`, which lands in the "Limits and uncertainty" paragraph. Example: `N unresolved author mention(s) with the name "Radu Timofte" exist in the graph and are not counted as researchers.` Add `unresolvedNameMatches` to the audit.

**Tests, shown failing first.** They use a delegating `GraphReader` stub over `BenchmarkWorld`. `world.json` and `benchmark-v1` stay frozen.
- One resolved plus two `sc-mention` vertices resolves to the resolved ID, with a note of 2 (today: INSUFFICIENT_EVIDENCE).
- One resolved plus 8 mention vertices, where the first page is full of mention vertices, resolves after the re-query (today: INSUFFICIENT_EVIDENCE).
- Two resolved plus mention vertices abstains AMBIGUOUS_RESEARCHER with exactly 2 candidates.
- Only mention vertices abstains RESEARCHER_NOT_FOUND.
- No name-resolution path throws INSUFFICIENT_EVIDENCE.
- A model-level test: "Radu Timofte" gives the answer and a note.

**Storage: "no storage change needed".**
- `NameCandidate(researcherId, displayName, resolved, matches)` has what the rule needs:
  - the ID shape and the resolved flag give the tiers;
  - `matches` gives direct or by-mention and the property;
  - results are already one row per researcher, ordered by ID, limited to `limit`.
- The only hazard (ordering plus truncation) is handled by the re-query, within `MaxLimit` 10000. It costs one extra 4 s scan on `FileGraph` for names that have mention vertices.
- Optional, and not requested: a read that excludes mention-ID vertices and returns their count. It would be a breaking port change.

**The 8 resolution and abstention misses.** I recomputed 8 from the log, as in the replay summary.

| Question | Cause | Fix |
|---|---|---|
| b22, b28, b47 | TOKEN_BUDGET_EXCEEDED (defect 1) | config |
| b31, b32 | topic claims unverifiable, so INSUFFICIENT_EVIDENCE (defect 3) | typing |
| b37, b38 | planner chose TOPIC_FILTER, so the topic is absent from the graph and the answer abstains (see planner misses below) | planner prompt, best effort |
| b44 | the planner left `topic` null for "the graph theory researcher", so the resolver had no hint and abstained AMBIGUOUS_RESEARCHER | planner prompt v2 |

## Defect 3: unverifiable claims

**Finding 1: the audit hides the real claim type.** `toCore` (`Verifier.scala:494-509`) downgrades any claim that fails the core `AnswerClaim` validator to DESCRIPTIVE/UNSUPPORTED, but keeps the typed rule's reason code. So "DESCRIPTIVE ... missing-field" is a typed claim that the core validator rejected, not a model-typed DESCRIPTIVE. `descriptive()` (`Verifier.scala:367`) can never return `missing-field`. The recording holds the model's original type.

**Finding 2: the wave-2 graph layer masked the gap.** `Benchmark.scala:202` (`case _ => DescriptiveClaim`) gives topicResearcher, neighbors, metricAbsent, path-not-found and edge-weight facts only a DESCRIPTIVE reference claim. That verifies trivially, so "137/137" never exercised them.

**The 33 non-VERIFIED claims in the recording** (I matched log verdicts to the recorded reply claims; 23 counted in the replay's 147/170 plus the 10 in the abstained b31 and b32):

| # | Cause | Count | Questions | Who is at fault |
|---|---|---|---|---|
| G1 | Topic counts typed PUBLICATION with no `workId` (the evidence type seen is PUBLICATION, kind `topicResearcher`). The `PublicationClaim` rule needs `workId` (`Verifier.scala:342-353`; core validator `Records.scala:795`). | 10 (+10 in ask #6, #10, same reason code) | b31, b32 | no claim form for the `topicResearcher` fact. The verifier is right to reject. |
| G2 | Whole-path claims typed PATH_HOP with non-consecutive endpoints or none: "path of 2 hops connects A to B" (b16, b17), "no path found within 4 hops" (b15), "path of 4 hops A to Una" (b13), "A and Una linked by a path of 2 hops" (b18). The hop rule compares consecutive pairs only (`Verifier.scala:226-251`). | 5 | b13, b15, b16, b17, b18 | no claim form for path existence or length. Verifier right. |
| G3 | Edge weight ("2 joint publications") typed METRIC without a usable metric name (`jointPublicationCount` or none). `metric()` accepts only P_r..W_r and the bridge stems. | 4 | b11, b35, b46 (x2) | no form for an edge fact. The model's choice in b35 (`jointPublicationCount`) was right. |
| G4 | "No metric stored for X in 2023" typed METRIC without a value. The core METRIC rule needs a value. | 2 | b29, b30 | typing gap, and the prompt asks for absence without a type for it. |
| G5 | `crossCommunityEdgeCount` stated from a `neighbors` fact. The verifier reads `crossEdges` only (`Verifier.scala:316-334`). The benchmark expects a `neighbors` fact for b24 (`{"kind":"neighbors","communityId":"dblp:homepages/x/X01",...}`). | 1 | b24 | verifier incomplete |
| G6 | Typed claims built from SEMANTIC text, or wrongly typed. Verifier right. | 11 | b39 (7: 4 typed claims from semantic numbers, 1 figure not in evidence, 1 TEAM_SIZE with no window, 1 partial), b45 (2: C_r claim with the coauthor as a second subject; TEAM_SIZE for a work not cited), b46 (2: C_r typed as COMMUNITY; a multi-work PUBLICATION with no `workId`) | model compliance. Prompt tightening only. |

Counts: 10 + 5 + 4 + 2 + 1 + 11 = 33. Of the 13 UNSUPPORTED answers, 10 are a typing gap only (b11, b13, b15, b16, b17, b18, b24, b29, b30, b35), b46 is partly, and b39 and b45 are model errors. The 13 are not "one claim each": b39 has 7, b45 has 2, b46 has 4.

**Ask #6 and #10 evidence.**
- The audit lists PUBLICATION 5 + SEMANTIC 10 for both.
- Five `missing-field` verdicts each, the same shape as the recorded b31 and b32 replies.
- #6 also has one `figure-not-in-evidence`. #10 has one `semantic-only`.

**Claim typing that makes them checkable: NO core change.** All forms below pass the existing `AnswerClaim` validator (`Records.scala:776-799`).

| Claim | Type and fields | Verifier compares |
|---|---|---|
| Topic count | `METRIC`, `metricName=topicWorkCount`, `subjectIds=[researcherId, topicId]`, `window` label, `value=workCount` | a cited non-SEMANTIC item of kind `topicResearcher`, with the same researcherId and topicId, the same window and the same `workCount`. Window mismatch gives CONFLICTING `window-differs`, value mismatch `value-differs`, none gives UNSUPPORTED `no-matching-evidence` |
| Topic rank | `METRIC`, `topicRank`, same subjects, `value=rank` | the fact's `rank`, same window |
| Edge weight | `METRIC`, `jointPublicationCount`, `subjectIds=[a, b]`, window, value | an `edge` fact whose {a, b} equals the subjects, same window, `jointPublicationCount` equal |
| Path found | `PATH_HOP`, `hopFrom`, `hopTo` = the path endpoints, `metricName=pathLength`, window, `value=hops` | a PATH item with those endpoints (either order), same window, `found=true`, `hops=value`. A found=false item gives CONFLICTING |
| Path not found | `PATH_HOP`, endpoints, `metricName=noPathWithin`, window, `value=maxHops` | a PATH item with `found=false` and `maxHops=value` |
| Metric absent | `WINDOW`, `subjectIds=[researcherId]`, window | a `metricAbsent` item for that researcher and window gives VERIFIED `metric-absent-in-evidence`. A metric item with a value in that window gives CONFLICTING |
| Cross-community count | `COMMUNITY`, `crossCommunityEdgeCount`, subjects = two community IDs | also read a `neighbors` fact: `communityId` in the subjects, a `neighbors` entry for the other with `edgeCount=value` |

Notes:
- Metric names are matched case-insensitively. Add a small alias table (`workCount` to `topicWorkCount`, and so on) so near-misses still verify.
- Ordinal words ("ranks first") are not checked, only numbers. That is a documented known limit, with `topicRank` for numeric rank claims.
- IDENTITY for institutions stays. Known weakness, for the reviewer: IDENTITY only proves the researcher is in an Identity item, not the affiliation. Upgrading it needs an `affiliationRecordCount` form, and the `affiliation` fact has no window, so I leave it out of this repair.
- If the human prefers dedicated types, a new `ClaimType` with the same validator as METRIC is possible. I do not recommend it. It would add a core change and a wire-fixture change with no gain.

**Fixes in rag:**
- `Verifier.scala`: the rules above, with new verdict codes.
- `Benchmark.scala:117-203`: typed reference claims for `topicResearcher`, `neighbors`, `metricAbsent`, path found and not found, edge weight, so the graph layer exercises them. `benchmark-v1.jsonl` is unchanged.
- `Audit.scala`: record the claim type as stated by the model next to the final type, additive to `rag-audit@1`.
- Prompts: `answer-synthesis.v2.md` with the new typing rules, plus tightening for G6 ("a METRIC claim has the one researcher as subject", "never type a number taken from SEMANTIC text"). `answer.v2.schema.json` with updated `claimType` and `metricName` descriptions and no new enum value.
- `PromptAssets` constants point to v2.

**Tests, shown failing first:**
- VerifierSpec for each form: VERIFIED, CONFLICTING (value, window, found), UNSUPPORTED (wrong researcher, SEMANTIC-only).
- A SEMANTIC item never verifies these forms.
- Graph-layer test: the reference claims for those fact kinds are no longer DESCRIPTIVE.
- b24 case.
- b15 "no path" case through `Runtime`.
- Claim-type-as-stated in the audit.
- Prompt-content tests: every allowlisted metric name appears in the v2 prompt and schema.
- v1 files byte-identical (sha256 pinned to the values below).

## Status rule (#10)

- What happens: `AnswerAssembler` returns every claim, with its status, and `answerStatus = weakest(all)` (`Verifier.scala:438`). The core `AnswerResponse` validator enforces this (`Records.scala:978`). It matches Q8: "answer-level status is the weakest claim status".
- #6 abstained because it had no VERIFIED or PARTIALLY_SUPPORTED claim kept. #10 kept one PARTIALLY_SUPPORTED claim, so it did not abstain. Its status UNSUPPORTED says the answer contained unsupported claims, which were removed and counted in the text ("N claim(s) were removed"). Rule and behaviour are consistent. H9 does not address it.
- What I will do: leave the rule, and fix #10 at the root by typing. After the typing fix, #6 and #10 should carry verifiable claims.
- Decision for the human: a status over kept claims only would be a rag-only change (the response carries kept claims, removed ones stay in the audit). It changes the API meaning and `VerifierSpec` expectations. I will not do it without a decision.

## Planner-operation misses (3 of 52)

| Question | Plan vs expected | Cause | Fix |
|---|---|---|---|
| b21 | DIRECT_COAUTHORS + COMPONENT_LOOKUP vs COMPONENT_LOOKUP | the question asks two things, and two operations is defensible. Hand-written expectation. | none |
| b37 | TOPIC_FILTER("graph neural network") vs SEMANTIC_EXPLANATION | the planner cannot know which topics exist in the graph. The fixture lacks a "graph neural network" topic, so the runtime abstains. | planner prompt v2: "papers on X" and open descriptive subjects go to SEMANTIC_EXPLANATION. Unverifiable until a re-recording. |
| b38 | TOPIC_FILTER("object detection in images") vs SEMANTIC_EXPLANATION | same, and "papers" is the clue | same |

- A runtime fallback (topic not in the graph, so use semantic context) would conflict with b51 (expects abstention), so I do not plan it.
- Expected effect: 50 or 51 of 52. Not promised.
- The same planner v2 also asks for researcher descriptors ("the graph theory researcher", an institution) to fill `topic` and `institution` (fixes b44).

# 2. REQUEST FOR domain-engineer

**None for claim typing.** No new `ClaimType` or `EvidenceType`. `schemaVersion` stays 1 (H2).

Their configuration work (H9 defaults, H3 keys) is as ordered. Note: the five rag tests will go red when the defaults change (see Defect 1, Ordering). I recommend my step 0 first.

# 3. REQUEST FOR storage-engineer

**None.** The reason is under "Storage: no storage change needed" in Defect 2.

# 4. Stale-recording answers

**What `ReplayLlm` compares** (`Llm.scala:36-41`, `304-333`): a recorded reply is served only for a request whose fingerprint equals the recorded one. The fingerprint is exactly:
- `stage`;
- `promptVersion`;
- `schemaSha256`;
- `inputSha256`, which is sha256(system prompt text + NUL + user message).

Not part of it: `model`, `effort`, `maxOutputTokens`, `schemaVersion`, and the schema JSON text (only its sha256 counts). The recording's header is checked for `format` only. The `prompts[]` shas and `benchmarkSha256` are informational. A request recorded twice (a retry) is served in order. A request with no matching record gives `ReplayRefused`, a ModelFailure whose message contains "replay refused".

**(a) Does domain-engineer's configuration change alone make the replay refuse or fail the recording? No.**
- `runtimeMaxOutputTokens` and `maxTokensPerQuery` are not in the fingerprint.
- The planner user message uses only the window labels and `maxOperations` (`Planner.scala:343-346`). The synthesis input uses the bundle, which depends on unchanged limits. The three new keys keep their defaults.
- No fingerprint changes, so nothing is refused. `BenchmarkSpec.scala:217-229` fails only on refused replays, and it still passes.
- Outcomes do change: b22 and b47 end in MODEL_FAILURE after two recorded cut replies, b28 gets its valid recorded retry, and no unrecorded call is made. The accuracy numbers therefore change.
- The five hard-coded-default rag unit tests are a separate problem (Defect 1, Ordering).

**(b) Will my planned fixes change a prompt or schema, and make the recording stale? Yes.**
- The new synthesis prompt (`answer-synthesis@2`) and answer schema (`answer@2`) change `promptVersion` and `schemaSha256` for all 52 synthesis requests. The planner prompt v2 changes all 52 planner requests (`query-planner@2`).
- Law 5 applies: the v1 files have been used by a run, so they are not edited. v2 files are new.
- The synthesis user message itself stays the same unless the bundle changes. I plan no evidence-builder change, and the unresolved-mention note is a deterministic answer note.
- So the replay will refuse everything, and `BenchmarkSpec` line 228 would fail. The H9 move is needed: the orchestrator moves `recording-v1.jsonl` to `modules/rag/target/recording-v1-attempt1.jsonl` and copies it to `docs/agent-runs/phase-09/evidence/`. The model-layer replay then skips. The human re-records in the morning (H10).

# 5. Prompt and schema files my fix run will change

New files (v1 stays byte-identical; sha256 values are the wave-2 ones):
- `/home/majorandres/scholarchain/prompts/runtime/answer-synthesis.v2.md` (v1 = 29f27bdd84509fdb61ba20789a496135f7ccb88724e775266cafefef7efbff67)
- `/home/majorandres/scholarchain/prompts/schemas/answer.v2.schema.json` (v1 = 89f0b10f4770907ea92527411ccea68342735c44b58de87ea8816d3383070b7f)
- `/home/majorandres/scholarchain/prompts/runtime/query-planner.v2.md` (v1 = 60324d87158e527a88aa94c3d86e2bef8efc65a7788ef20e8eaa6953075dd794)

Unchanged: `query-plan.v1.schema.json` (7b13dd08...), `evidence-bundle.v1.schema.json` (1c89eba6...).

Rag source and tests I will change:
- Main: `Resolver.scala`, `Verifier.scala`, `Benchmark.scala`, `Audit.scala`, `Runtime.scala`, `Assets.scala`, and `AskMain.scala` (the H3 options).
- Tests: `ResolverSpec`, `VerifierSpec`, `AssetsSpec`, `RuntimeSpec`, `PlannerSpec`, `LlmSpec`, `BenchmarkSpec`.

# Known failure modes and open points

- **Model compliance.** The new metric names depend on the model following the v2 prompt. The alias table softens this. Only a re-recording shows the result.
- **Topic and institution claims.** Institution claims stay weakly checked (IDENTITY).
- **Whole-path summaries (G2).** The model typed them as PATH_HOP with the path's endpoints, which the hop rule does not accept. v2 makes this a defined form.
- **FileGraph cost.** The re-query costs one extra name scan (4 s on r4) only when a full page holds a mention vertex.

# Contract

STATUS: COMPLETE
OWNER: rag-engineer
WORK ORDER: /home/majorandres/scholarchain/docs/agent-runs/phase-09/wave-3r-prompt.md, wave 3R, rag-engineer diagnosis only (decisions H8, H9, H10)
FILES CREATED: scratchpad only, all under S:
- S/p1.py, S/p2.py, S/p3.py, S/p4.py, S/p4b.py, S/p5.py, S/p6.py, S/p7.py, S/p8.py, S/p8b.py, S/p9.py
- p4b.py and p8b.py were written with an inline `python3 -I -` command instead of the Write tool. That deviates from my rule 8. It touched only scratch files, nothing in the repository.
FILES MODIFIED: none
COMMANDS RUN:
- Read, Grep and Glob inspection of the files listed in the work order.
- Read-only Bash: `ls`; `grep`; `head`; `wc`; `sed -n`; `python3 -I` scripts under S over `recording-v1.jsonl`, `w3-record-benchmark.log`, `ask-audit/tables/*.jsonl` and the r4 `Researcher-00000.csv`.
- Two Bash commands were blocked by the guard and not retried:
  - a `cd` into a relative glob path (K1);
  - a relative write after `cd` (W4).
  I used a literal path and the Write tool instead.
- No sbt, no AskMain, no model, Voyage or AWS call. No Git write.
TEST RESULTS: not run (diagnosis only, no sbt, as ordered).
VALIDATION RESULTS: all figures are computed from the recording, the logs, the audit tables and the r4 export, with read-only scripts. They reproduce the human's numbers: 52 questions, 3 planner-operation misses, 8 outcome misses, 147 of 170 claims VERIFIED, 99 lines (98 calls), and 33 non-VERIFIED claims including the 10 in the abstained b31 and b32. The `ask` audit tables hold the bundle audit (rag-audit@1) per query.
ASSUMPTIONS:
- The original model-typed claim type of the ask #6 and #10 claims is inferred from the reason code `missing-field` and from the recorded b31 and b32 replies. The audit keeps only the post-downgrade type.
- Thinking tokens are inferred, not observed. They are not stored, by design.
- Whether b24's cited evidence was a `neighbors` fact is inferred from the benchmark expectation and the verifier code. A test will confirm it.
RISKS:
- The recording goes stale (H9); the human must re-record.
- Prompt v2 compliance is unverified until the re-recording.
- Five rag tests go red when domain changes the defaults (recommend step 0).
- `answerStatus` semantics are unchanged and may surprise users (decision offered above).
MANUAL ACTION REQUIRED: none now. After the repair, the orchestrator applies the H9 move of `recording-v1.jsonl`. The human re-records in the morning.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: domain-engineer (configuration defaults, H3 keys; no claim-type change). Recommend a rag "step 0" first (five config-driven test assertions). Then no storage run. Then my fix pass (resolver, verifier, graph-layer reference claims, audit, three v2 prompt files), then test-engineer's Q15 suite, then the `sbt check` gate.

## Prompt and schema versions
Current, used by the wave-3 recording and untouched by this diagnosis:
- query-planner@1: 60324d87158e527a88aa94c3d86e2bef8efc65a7788ef20e8eaa6953075dd794
- answer-synthesis@1: 29f27bdd84509fdb61ba20789a496135f7ccb88724e775266cafefef7efbff67
- query-plan@1: 7b13dd08ae380794087bba0445dc2d9fcf4481b04315e48bf13b1e48f13472a1
- answer@1: 89f0b10f4770907ea92527411ccea68342735c44b58de87ea8816d3383070b7f
- evidence-bundle@1: 1c89eba69f81a5094c44bf3660f34865917ea0539ca492791b424305cb0e750d
- rag-audit@1.

Planned: query-planner@2, answer-synthesis@2, answer@2. Details in section 5.

## Allowed plan operations
Unchanged, 11 members: RESEARCHER_RANKING, MAX_TEAM_SIZE, DIRECT_COAUTHORS, SHORTEST_PATH, COMPONENT_LOOKUP, COMMUNITY_COMPARISON, BRIDGE_RANKING, TEMPORAL_COMPARISON, TOPIC_FILTER, INSTITUTION_FILTER, SEMANTIC_EXPLANATION. The fix adds no operation.

## Benchmark results
Observed, from the human's wave-3 run (`w3-replay-test.log`); not rerun by me:
- Graph layer 52 of 52 questions passed (123/123 values, 137/137 reference claims). The reference claims included DESCRIPTIVE stand-ins for the unchecked fact kinds (`Benchmark.scala:202`).
- Semantic retrieval: recall@1 90.0 %, recall@3 100.0 %.
- Model layer: planner operation accuracy 94.2 % (49/52), resolution and abstention accuracy 84.6 % (44/52), claims VERIFIED 86.5 % (147/170), replay refused 0.
- Recording: 383,651 input and 65,162 output tokens, $0.070946.
- `ask` on r4: 10 questions, 100,544 input and 11,983 output tokens.
- No benchmark was run in this diagnosis.
