STATUS: COMPLETE for the core change. `sbt check` as a whole did NOT pass, and only because of entity-resolution's in-progress paths (see VALIDATION RESULTS).
OWNER: domain-engineer
WORK ORDER: Phase 05 Part A repair, wave 1 (A4): add core key `scholarchain.entityResolution.maxFamilyNameKeysPerIdGroup`, default 2 (decision P5-6).

FILES CREATED: none
FILES MODIFIED (all under modules/core/**):
- modules/core/src/main/resources/scholarchain-defaults.conf (key = 2, with comment)
- modules/core/src/main/resources/scholarchain.conf (override `${?SCHOLARCHAIN_ER_MAX_FAMILY_NAME_KEYS_PER_ID_GROUP}`, same pattern as maxAdjudicationsPerRun)
- modules/core/src/main/scala/org/scholarchain/core/Configuration.scala (case class field, load via getInt, validate via Checks.positive)
- modules/core/src/test/scala/org/scholarchain/core/ConfigSpec.scala (new test "P5-6: ...")

COMMANDS RUN: `sbt core/Test/compile` (before the main change), `sbt core/test` (after), `sbt core/scalafmt core/Test/scalafmt`, `sbt check` (twice; one run hit my 590 s timeout, and the second was logged to the scratchpad), `sbt core/scalafmtCheck core/Test/scalafmtCheck core/test`. All file changes were made with Edit only, and no shell writes were made. One shell redirect went to a scratchpad log, not a repo file. Two grep pipes were run through Bash because the Grep tool was unavailable here. One Bash call was blocked by the guard on a K2 false positive in my grep pattern (`set` in a pattern), and I reran it with a different pattern.

TEST RESULTS:
- Test written first. Before the main change `sbt core/Test/compile` failed with "value maxFamilyNameKeysPerIdGroup is not a member of EntityResolutionConfig". That is how I showed the test failing without the change.
- After the change: `sbt core/test` gave Total 173, Failed 0, Errors 0, Passed 173 (ConfigSpec 31 total, 0 failed). The test checks the default is 2, an override of 5 and of 1 is read, values "0", "-1", "abc" and "" are rejected, and the "0" message names `maxFamilyNameKeysPerIdGroup`.
- On my first post-change run, the test I had written (with "1.5" in the invalid list) failed. Typesafe `getInt` accepts "1.5" and truncates it to 1, as it does for every other int key in this contract. I replaced "1.5" with "" in the invalid list and did not tighten the parser.

VALIDATION RESULTS:
- core scalafmtCheck, Test/scalafmtCheck and tests pass (core/scalafmt reformatted ConfigSpec.scala only).
- Full `sbt check` FAILED at 12:32:35, before tests ran. It failed on scalafmtCheck only, in entity-resolution paths I did not touch. Failing tasks: `entityResolution / Compile / scalafmtCheck` (6 files must be formatted) and `entityResolution / Test / scalafmtCheck` (3 files). My first `sbt check` run earlier also failed on `sparkAnalytics / Test / scalafmtCheck` (1 file). That one did not recur in the second run, so it was probably another agent's in-progress edit. Per-project test counts from `sbt check` are therefore not available. The only count I observed is core: 173 passed, 0 failed.
- I did not touch entity-resolution or spark paths. entity-resolution-engineer needs to run `sbt entityResolution/scalafmt entityResolution/Test/scalafmt` (or `sbt fmt`) on its own paths.

ASSUMPTIONS:
- The exact field is `EntityResolutionConfig.maxFamilyNameKeysPerIdGroup: Int`, added as the LAST positional constructor parameter, after `promptVersion: String`. Config path is `entityResolution.maxFamilyNameKeysPerIdGroup`. Anyone constructing `EntityResolutionConfig(...)` positionally must add it (I found no other constructors in the repo).
- The environment override variable name is `SCHOLARCHAIN_ER_MAX_FAMILY_NAME_KEYS_PER_ID_GROUP`. I chose this to match the existing `SCHOLARCHAIN_ER_*` names.
- Validation uses the existing `Checks.positive`, so a value below 1 is rejected at load with the message "entityResolution.maxFamilyNameKeysPerIdGroup ...". Non-integers like "abc" fail at parse with a "configuration error".

RISKS:
- Fractional values like 1.5 are truncated to 1 by Typesafe getInt, the same as for other int keys.
- The positional constructor change is source-breaking for any other module that builds `EntityResolutionConfig` directly. I found none.

MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: entity-resolution-engineer reads `config.entityResolution.maxFamilyNameKeysPerIdGroup` and fixes its own scalafmt failures. Then re-run `sbt check` and code review.

Contract changes:
- E16 addition: new config key `entityResolution.maxFamilyNameKeysPerIdGroup` (Int, default 2, minimum 1). It is an addition with no schema bump, and the config schema version is unchanged. Consumers: entityResolution (the suspect-identifier guard) and any module that reads `EntityResolutionConfig`. No wire format or record changed.

Stable ID formulas: unchanged.

Configuration keys (names only): scholarchain.entityResolution.maxFamilyNameKeysPerIdGroup; env override SCHOLARCHAIN_ER_MAX_FAMILY_NAME_KEYS_PER_ID_GROUP.
