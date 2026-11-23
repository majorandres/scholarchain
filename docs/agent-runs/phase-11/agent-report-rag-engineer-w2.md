# rag-engineer, wave 2 (repair round 1) — report (saved verbatim by the orchestrator)

STATUS: COMPLETE
OWNER: rag-engineer
WORK ORDER: Phase 11, wave 2 (repair round 1), finding D3 (stale vectors shown as normal semantic hits)

FILES CREATED:
- modules/rag/src/test/scala/org/scholarchain/rag/StaleVectorsSpec.scala

FILES MODIFIED:
- modules/rag/src/main/scala/org/scholarchain/rag/SemanticStage.scala
- modules/rag/src/main/scala/org/scholarchain/rag/Runtime.scala
- modules/rag/README.md

OUTPUTS (logs, not deliverables):
- modules/rag/target/p11-r1-rag-red.log
- modules/rag/target/p11-r1-rag-green.log
- modules/rag/target/p11-r1-rag-stale-it.log
- modules/rag/target/p11-r1-rag-replay.log
- modules/rag/target/p11-r1-rag-check.log

COMMANDS RUN (all observed):
- sbt "rag/testOnly org.scholarchain.rag.StaleVectorsSpec": red, before the fix.
- sbt "rag/scalafmt" and sbt "rag/Test/scalafmt".
- The same testOnly again after the fix: green.
- sbt "integrationTests/testOnly org.scholarchain.tests.StaleVectorSpec".
- sbt "rag/testOnly org.scholarchain.rag.BenchmarkSpec", run twice (with and without my filter).
- sbt check, alone.
- sha256sum of recording-v1.jsonl, kill of one stray polling loop.

APPROACH CHOSEN: post-retrieval exclusion, with a count.
- `SemanticRetrieval.retrieve` partitions the hits of all indexes into current and stale.
- A hit is current when its `embeddingModel` equals the `modelVersion` of the question's own embedding result, and its `templateVersion` equals `Templates.versions(documentType)`.
- `Templates.versions` is the existing definition, so no new constants.
- A hit with no model, no document type or no template version is also excluded, because it cannot be shown to be current.
- The partition runs before the cut to 2 * maxCandidates, so top-k still takes current hits. A stale hit does not take a slot.
- The count is `SemanticOutcome.Retrieved.staleExcluded`. It sits in a second parameter list, `Retrieved(ctx, tokens, failed)(staleExcluded = 0)`, so the three-field pattern in StaleVectorSpec and in the existing tests keeps matching.
- `Runtime` adds "N vector(s) of another embedding model or template version left out" to the semantic limits note (`semanticSkipped`), joined with the "index search(es) failed" note. Nothing is dropped silently.
- I did not use a query-side metadata filter. The model to match is known only per question, so a filter would need the embedding result first. A filter that excludes would also leave no count. Filtering after retrieval keeps the exclusion visible.

TEST RESULTS:
- Red (before the fix, in the red log): StaleVectorsSpec ran 5 tests with 4 failed. The control passed.
  - Red: "a hit of another embedding model is excluded and counted".
  - Red: "a hit of an old template version is excluded and counted".
  - Red: "a hit with no model or template metadata is excluded and counted".
  - Red: "current hits next to a stale one are kept".
  - Green control: "the fixture's own vectors carry the current model and template versions: none excluded".
  - Caveat: the red state is a stub where `staleExcluded` always returns 0. The first red attempt did not compile, so I added the field first to get a behavioural red.
- Green after the fix: StaleVectorsSpec 5 of 5 passed.
- integrationTests StaleVectorSpec: Passed: Total 6, Failed 0. That covers STALE-0, the three STALE-1 tests, STALE-2 and STALE-3.

VALIDATION RESULTS:
- Replay (BenchmarkSpec, 14 of 14 passed):
  - Graph layer: questions=52 passed=52; expected-value matches 100.0% (123/123); reference claims VERIFIED 100.0% (168/168).
  - Semantic retrieval recall@1 is 90.0% (9/10) and recall@3 is 100.0% (10/10).
  - Model layer: planner operation accuracy 94.2% (49/52); resolution and abstention accuracy 94.2% (49/52); claims VERIFIED 90.1% (219/243); replay refused 0.
- **Discrepancy with the work order.** It says claims VERIFIED 91.4% (222/243). The replay gives 90.1% (219/243).
  - It is not caused by my change. With the filter temporarily disabled I got the identical 90.1% (219/243), and I reverted that.
  - Phase 10's rag report (docs/agent-runs/phase-10/agent-report-rag-engineer-w0.md, lines 56 and 138) records 90.1% (219/243) as the baseline.
  - I believe the 91.4% figure in the work order is a mistake. The other figures match.
- The filter removes none of the benchmark world's vectors. The control test shows staleExcluded = 0 and that every fixture hit carries the question's model and `Templates.versions` template. `BenchmarkWorld` writes both from the fixture. recall@1 and recall@3 are unchanged.
- recording-v1.jsonl sha256 is 94a30fde95dabede43519b36cae6c207899df2419c50daeac0f775f26e143a39, unchanged. I did not touch benchmark-v1.jsonl or world.json, and git status shows no change to them.
- sbt check ended in `[success] Total time: 913 s`, with "Test marker updated after 9 passing test tasks".
  - sbt printed these per-task results, all Failed 0 and Errors 0:
    - 212
    - 353
    - 372, Ignored 1
    - 57
    - 435
    - 100
    - 492
    - 201
    - 375
  - The log repeats the main block once, in this order: 212, 353, 372 (Ignored 1), 57, 435, 100, 492, 201, 375.
  - A 50-test task (Ignored 1) and several zero-test projects also appear.
  - No `[error]` line is in the log.

ASSUMPTIONS:
- "The configured embedding model" is the `modelVersion` of the question's embedding result, as StaleVectorSpec assumes.
- A hit with missing model, document type or template metadata counts as stale.

RISKS:
- A real store whose older loads carry no `templateVersion` (Phase 7) now returns an empty semantic context until it is reloaded. This is by design and is counted in the limits note.
- The `Retrieved` second parameter list is unusual. It was chosen to keep the three-field pattern working in tests I may not edit.

MANUAL ACTION REQUIRED: Correct the 91.4% (222/243) figure in the work order or the decisions. The observed baseline is 90.1% (219/243).
- A stray polling loop that I started (pgrep matched itself) was killed.
- No background process of mine is left running.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer re-review of the D3 repair, then test-engineer rerun in wave 3 if required.

Prompt and schema versions: no change. prompts/** untouched. Semantic context stays `semantic-context@1`. Template versions are read from `Templates.versions` and none changed.

Allowed plan operations: unchanged, the closed enum, including SEMANTIC_EXPLANATION. No query template changed.

Benchmark results: observed, as given under VALIDATION RESULTS.
