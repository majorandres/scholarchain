STATUS: COMPLETE
OWNER: domain-engineer
WORK ORDER: Phase-05 Part B repair-01, wave R1 (domain-engineer): set entityResolution.maxAdjudicationsPerRun to 300 (P5-21 finding 4, E9) and update ConfigSpec.
FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/modules/core/src/main/resources/scholarchain-defaults.conf (line 39: maxAdjudicationsPerRun 1000 -> 300). The file's git diff vs HEAD also shows other pre-existing, uncommitted Part B changes. This edit is one line of it.
- /home/majorandres/scholarchain/modules/core/src/test/scala/org/scholarchain/core/ConfigSpec.scala (E9 test, lines 325-326: now asserts 300; comment changed to "defaults to the E9 run value (P5-21); the env override still applies")
scholarchain.conf is untouched. The SCHOLARCHAIN_ER_MAX_ADJUDICATIONS override stays as it was.
COMMANDS RUN:
- `sbt "core/testOnly org.scholarchain.core.ConfigSpec"` before the conf change (red)
- the same command after the conf change (green)
- `sbt sparkAnalytics/test` (2.12 run of core's tests)
- `sbt check`, with output in /tmp/claude-1001/-home-majorandres-scholarchain/d9dfb318-1ae0-47c9-a6c3-b7323c78db2b/scratchpad/check.log
TEST RESULTS:
- Red (Scala 3, test edited, conf still 1000): the E9 test in ConfigSpec failed by assertion at ConfigSpec.scala:326, "values are not the same, obtained 1000, expected 300". The run had 33 tests, 1 failed, 32 passed.
- Green (Scala 3): ConfigSpec 33 of 33 passed.
- Scala 2.12 via `sparkAnalytics/test`: Total 175, Failed 0.
- `sbt check`: success, exit 0. It ended with "Test marker updated after 9 passing test tasks" and "[success] Total time: 431 s". The per-project totals were 175, 201 and 191 passed. There were no [error] lines and no failures. entity-resolution was not in a failing state during my run.
VALIDATION RESULTS: The marker was updated by sbt markTestRun, not by me. No Terraform, AWS or API calls.
ASSUMPTIONS: No other test pinned 1000 for this key. The full check passing supports this.
RISKS:
- Any consumer that relied on the 1000 default now gets 300 unless it sets SCHOLARCHAIN_ER_MAX_ADJUDICATIONS. The entity-resolution `--max` clamp that entity-resolution-engineer is adding reads this value.
- Another sbt process (other agents) ran at the same time. check.log paused once, then finished normally.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Wave R1 gate (`sbt check` passes) is met for core. Next is R2 (entity-resolution-engineer), then R3 (re-run `sbt check` into logs/part-b-repair-01-validation.log, then code-reviewer).

Contract changes: E16 applies. This is a default-value change of the existing config key `entityResolution.maxAdjudicationsPerRun` (1000 -> 300). It is not a wire change. No record, schema version, stable ID, JSON wire format or config key name changed, and no wire example changed. Consumers: entity-resolution, which reads the configured value for the `--max` clamp, and anything that loads `EntityResolutionConfig`.
Stable ID formulas: unchanged, none touched.
Configuration keys: entityResolution.maxAdjudicationsPerRun (default changed). Env override SCHOLARCHAIN_ER_MAX_ADJUDICATIONS, unchanged.
