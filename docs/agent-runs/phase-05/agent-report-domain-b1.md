STATUS: COMPLETE (core change done and green; the full `sbt check` is blocked by entity-resolution's in-progress formatting, see TEST RESULTS)
OWNER: domain-engineer
WORK ORDER: phase-05 Part B wave 1, P5-9 first bullet: remove duplicate config key `llm.adjudicationModelId` from core if nothing reads it. Also E16.

FILES CREATED: none
FILES MODIFIED (all via Edit):
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/Configuration.scala (removed the `LlmConfig.adjudicationModelId` field, its `c.getString("llm.adjudicationModelId")` in `parse`, and its `Checks.nonEmpty` in `validate`)
- /home/majorandres/scholarchain/modules/core/src/main/resources/scholarchain.conf (removed `adjudicationModelId = ${?SCHOLARCHAIN_LLM_ADJUDICATION_MODEL_ID}`)
- /home/majorandres/scholarchain/modules/core/src/test/scala/org/scholarchain/core/ConfigSpec.scala (dropped the env entry from `fullEnv` and from the "required variable" map; added test "P5-9: llm.adjudicationModelId is removed ...")
`scholarchain-defaults.conf` never had the key. `llm.adjudicationModel` and `SCHOLARCHAIN_LLM_ADJUDICATION_MODEL` are unchanged.

COMMANDS RUN: grep -rnI for adjudicationModelId, ADJUDICATION_MODEL_ID and LlmConfig, excluding target, agent-runs and .git; `sbt core/test`; `sbt "++2.12.18 core/test"` (this form failed to parse: "Expected key"); `sbt core/scalafmtCheck core/Test/scalafmtCheck sparkAnalytics/test`; `sbt check` (twice).

TEST RESULTS:
- Reader check: no code outside core reads the key. `LlmConfig(` is constructed only inside core (`Configuration.scala` line 363). No other module or `tests/**` source constructs it or reads `.llm.adjudicationModelId`.
- Remaining mentions outside core are prose only: the ErSettings scaladoc and the entity-resolution README, which entity-resolution-engineer is updating.
- Two non-core files still put `SCHOLARCHAIN_LLM_ADJUDICATION_MODEL_ID` in a test env map. These are `modules/hadoop/src/test/scala/org/scholarchain/hadoop/UnitSpec.scala:251` and `tests/adversarial/AdvSupport.scala:84`. They are not readers: the loader ignores unknown `SCHOLARCHAIN_` variables, and my test shows a stray value is ignored. The entries are now dead. Their owners can drop them at leisure (hadoop-engineer and test-engineer).
- Scala 3 `core/test`: Passed 175, Failed 0 (ConfigSpec 33 total).
- Scala 2.12: `sparkAnalytics/test` compiles core's sources and tests under 2.12.18 and passed 175 of 175, 0 failed (ConfigSpec 33 total).
- `core/scalafmtCheck` and `core/Test/scalafmtCheck` passed.
- `sbt check` FAILED twice. The failing task is `entityResolution / Compile / scalafmtCheck`, with the message "1 files must be formatted (modules/entity-resolution)". That is entity-resolution-engineer's in-progress path, which I did not touch. The failure stops sbt before the later test tasks, so I did not observe a full `sbt check` pass. `markTestRun` was not reached.

VALIDATION RESULTS:
- Core test counts: Scala 3 175 passed, Scala 2.12 175 passed.
- Failing-first evidence: I did not run the test against the old code. By inspection it fails there, because the old loader treated `SCHOLARCHAIN_LLM_ADJUDICATION_MODEL_ID` as required, so `load(fullEnv)` without it returned Left. The new test also asserts that the resolved config has no `scholarchain.llm.adjudicationModelId` path. That second assertion is a real assertion failure on the old code, not a compile error. Removing the field also breaks any old-style 9-argument `LlmConfig` construction at compile time.

ASSUMPTIONS:
- A stray `SCHOLARCHAIN_LLM_ADJUDICATION_MODEL_ID` in the environment is silently ignored, because the loader keeps only `scholarchain` subtree keys. I did not add a rejection of it.
- Deployments that still set the variable keep working, so I treated this as a safe removal.
- The sbt 2.12 form `++2.12.18 core/test` does not parse in this build. `sparkAnalytics/test` is the actual 2.12 run of core's tests.

RISKS:
- `sbt check` is not confirmed green until entity-resolution-engineer fixes its formatting.
- Infra or Terraform could set the removed env variable. The grep over `*.tf`, `*.yaml` and `*.json` found none.

MANUAL ACTION REQUIRED: none from the human.
BLOCKED-ON OWNER: none for core. For `sbt check`, the blocker is entity-resolution-engineer's `scalafmtCheck` failure.
BLOCKED-ON EVIDENCE: `[error] (entityResolution / Compile / scalafmtCheck) scalafmt: 1 files must be formatted (modules/entity-resolution)`.
NEXT GATE: after entity-resolution-engineer formats its files, rerun `sbt check`. Then the orchestrator dispatches review.

Contract changes
- E16: this is not a wire change. No record or JSON wire format changed, and no schema version changed.
- Removals for the E16 list: config key `scholarchain.llm.adjudicationModelId`, and env variable `SCHOLARCHAIN_LLM_ADJUDICATION_MODEL_ID`. The `LlmConfig` case class lost its field `adjudicationModelId`, a source-level change for any code that constructs it by position.
- Consuming modules: none read it. Dead test env entries remain in `modules/hadoop/src/test/.../UnitSpec.scala` and `tests/adversarial/AdvSupport.scala`.

Stable ID formulas: unchanged.

Configuration keys: removed `llm.adjudicationModelId` (env `SCHOLARCHAIN_LLM_ADJUDICATION_MODEL_ID`). Kept `llm.adjudicationModel` (env `SCHOLARCHAIN_LLM_ADJUDICATION_MODEL`) and `llm.adjudicationEffort`.

Deviations: none. All file changes went through Edit, and Bash was used only for grep and sbt. I did not read `ANTHROPIC_API_KEY`, made no API calls, and did not touch `modules/entity-resolution/gold/` or commit anything.
