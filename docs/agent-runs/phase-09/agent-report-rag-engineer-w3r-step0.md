STATUS: COMPLETE
OWNER: rag-engineer
WORK ORDER: Phase 9, wave 3R, step 0 (test-only): make five rag assertions config-driven so they pass with the old and the new core defaults (llm.runtimeMaxOutputTokens 2048 -> 8192, llm.maxTokensPerQuery 20000 -> 50000).
FILES CREATED: none (logs only, under modules/rag/target/)
FILES MODIFIED:
- modules/rag/src/test/scala/org/scholarchain/rag/RuntimeSpec.scala
- modules/rag/src/test/scala/org/scholarchain/rag/PlannerSpec.scala
- modules/rag/src/test/scala/org/scholarchain/rag/LlmSpec.scala
(modules/rag/src/test/scala/org/scholarchain/rag/RagTestSupport.scala was edited temporarily for the forced run and restored; no TEMP-STEP0 marker remains. Nothing under modules/rag/src/main/**, prompts/**, or modules/rag/src/test/resources/** was touched. recording-v1.jsonl, ask-audit, w3-store, w3-fake-r1 and w3-r4 were not touched.)

Assertions changed (before -> after):
1. RuntimeSpec.scala:92: `assertEquals(syn.maxOutputTokens, 2048)` -> `assertEquals(syn.maxOutputTokens, RT.cfg.llm.runtimeMaxOutputTokens)`
2. RuntimeSpec.scala:~235 (token-budget test): the scripted reply `Scripted.reply(..., 17000, 3000)` -> `Scripted.reply(..., RT.cfg.llm.maxTokensPerQuery.toLong - 3000L, 3000L)`. The assertion `message.contains("20000")` -> `message.contains(RT.cfg.llm.maxTokensPerQuery.toString)`. The scripted total stays exactly at the budget, so it goes over once the planner's tokens are added, as before.
3. PlannerSpec.scala:237: removed the hard-coded `assertEquals(req.maxOutputTokens, 2048)`. The preceding line, `assertEquals(req.maxOutputTokens, RT.cfg.llm.runtimeMaxOutputTokens)`, already covers it.
4. PlannerSpec.scala:~349-354 (budget test): added `val budget = RT.cfg.llm.maxTokensPerQuery.toLong`. `Scripted.reply(goodReply, in = 19000, out = 2000)` -> `in = budget - 1000L, out = 2000L`. `spec.message.contains("20000")` -> `contains(budget.toString)`.
5. LlmSpec.scala:93: `assertEquals(defaults.llm.runtimeMaxOutputTokens, 2048)` -> `assertEquals(defaults.llm.runtimeMaxOutputTokens, RT.cfg.llm.runtimeMaxOutputTokens)`.

Other 2048 / 20000 hits in rag tests were left unchanged. They are self-contained values rather than pinned defaults:
- LlmSpec.scala:26 and :37: a literal limit in a hand-built LlmRequest, checked on the wire.
- PlannerSpec.scala:369 and :373: an explicit `new LlmCaller(llm, 20000L, ...)` with its own budget.

Two-value evidence:
- Current defaults (2048 / 20000): `sbt "rag/testOnly org.scholarchain.rag.RuntimeSpec org.scholarchain.rag.PlannerSpec org.scholarchain.rag.LlmSpec"` gave PlannerSpec 26/0 failed, RuntimeSpec 28/0, LlmSpec 13/0. Total 67 passed, 0 failed. Log: modules/rag/target/p9-w3r-step0-defaults.log
- Forced 8192 / 50000: the test configuration does not read the process environment, because RagTestConfig.env is a fixed map. I temporarily added `SCHOLARCHAIN_LLM_RUNTIME_MAX_OUTPUT_TOKENS -> 8192` and `SCHOLARCHAIN_LLM_MAX_TOKENS_PER_QUERY -> 50000` to that map. I also temporarily passed the same two entries to `AskMain.configFor` at the LlmSpec site, because that site builds its own config. Same three specs: 26/28/13 passed, 67 total, 0 failed. Log: modules/rag/target/p9-w3r-step0-forced.log. Both env names are present in modules/core/src/main/resources/scholarchain.conf, so the override took effect. Both temporary edits were removed afterwards (grep for TEMP-STEP0 finds nothing).
- Limitation: LlmSpec:93 compares AskMain's default config with RT.cfg. Under the unforced run both are the defaults, so it guards wiring and consistency rather than pinning a number. It passes with either value.

COMMANDS RUN:
- grep over modules/rag/src/test/scala for 2048 / 20000
- sbt rag/testOnly (3 specs), run twice: defaults and forced
- sbt rag/scalafmt rag/Test/scalafmt (reformatted 1 source file)
- sbt check, first attempt under `timeout 595`. I killed it myself at about 19:25 so it would not be killed mid-run, and did not count it as a result. Then `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt check` without a timeout wrapper, to modules/rag/target/p9-w3r-step0-check.log.
- No AskMain, model, Voyage or AWS call.

TEST RESULTS: the final `sbt check` ended with `[success] Total time: 793 s (0:13:13.0), completed Nov 21, 2026, 7:51:36 PM`. The per-project totals in the log are 235, 306 (1 ignored), 212, 57, 275, 374, 201 and 191 passed, 0 failed, 0 errors. The rag module test runs finished with 0 failed: RuntimeSpec 28, PlannerSpec 26, LlmSpec 13, BenchmarkSpec 14, FixtureReplaySpec 10, and the others. The benchmark graph layer ran 52 questions, 52 passed, 0 failed. The model-layer replay RAN, not skipped: "benchmark model layer (replay): questions=52" appears in the log.

VALIDATION RESULTS: scalafmt check passed inside `sbt check`. The change is test-only, and the behaviour tests pass with both the old and the new defaults.

ASSUMPTIONS: forcing the values through RagTestConfig.env stands in for the process environment, because the test configuration never reads the process environment.

RISKS:
- The forced run proves the five assertions work with 8192 / 50000. It does not prove the full `sbt check` passes with the new core defaults; domain-engineer's own check will show that.
- Other specs outside these three that implicitly depend on the old budget were not exercised under forced values. They did pass in the full check with the current defaults.
- I killed the first `sbt check` and the second ran to completion; the log path holds only the second run.

MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: the orchestrator routes domain-engineer's change of the two core defaults. Its `sbt check` should stay green on the rag tests. After that comes my wave-3R defect-1 fix run, with its failing-first test using the b28 numbers.

Prompt and schema versions: unchanged (query-planner@1, query-plan@1, answer-synthesis@1, answer@1); no prompt or schema was touched.
Allowed plan operations: unchanged; not touched in this step.
Benchmark results: graph layer 52/52 passed and model-layer replay 52 questions run, both inside the final `sbt check` (modules/rag/target/p9-w3r-step0-check.log). No new benchmark was run for this step.
