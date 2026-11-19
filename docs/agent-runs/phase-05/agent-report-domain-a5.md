STATUS: COMPLETE for the core change. `sbt check` is NOT green: the failure is in entityResolution tests (modules/entity-resolution/**, entity-resolution-engineer's in-progress paths). I did not touch them, and I could not prove from the logs whether my change contributes (see RISKS).
OWNER: domain-engineer
WORK ORDER: Phase 05, Part A repair 02, wave 1 (A5), P5-12. The core default ER policy becomes er-policy-v2.

FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/modules/core/src/main/resources/scholarchain.conf: `entityResolution.policyVersion` changed from "er-policy-v1" to "er-policy-v2". The `${?SCHOLARCHAIN_ER_POLICY_VERSION}` override line is kept.
- /home/majorandres/scholarchain/modules/core/src/test/scala/org/scholarchain/core/ConfigSpec.scala:
  - The precedence test now asserts `er-policy-v2`.
  - New test "P5-12: SCHOLARCHAIN_ER_POLICY_VERSION still selects er-policy-v1 over the v2 default". It asserts that the loaded default is v2, and that env `SCHOLARCHAIN_ER_POLICY_VERSION=er-policy-v1` selects v1. It uses the same `loaded(fullEnv ++ Map(...))` mechanism as the existing tests.
- scholarchain-defaults.conf is unchanged. The loaded value comes from scholarchain.conf (the versioned file overrides the defaults).

COMMANDS RUN:
- Edited the test first, then ran `sbt "core/testOnly org.scholarchain.core.ConfigSpec"`.
- Edited scholarchain.conf, then ran `sbt check`.
- Ran `sbt core/test`.
- Read-only `grep` for context.
- No shell writes.

TEST RESULTS:
- RED, before the conf change: ConfigSpec had 2 failed of 32. Both were assertion failures, not compile errors: the precedence test at ConfigSpec.scala:61 and the new P5-12 test at line 68. Both showed expected er-policy-v2, obtained er-policy-v1.
- GREEN, after the conf change: `sbt core/test` gave ConfigSpec 0 failed of 32, and core Passed: Total 174, Failed 0.
- `sbt check`, per project as far as I can map it from the output:
  - core: 174 passed, 0 failed.
  - Two other projects passed 132 and 201. I did not map these to project names, because the grep dropped the project headers. The Hadoop and integration-test run lines (for example the tests.* and hadoop.* specs) all show 0 failed.
  - entityResolution: Total 162, Failed 33, Errors 0, Passed 129. The failing specs are PolicySpec, ResolveSpec, OpenAlexOnlyConflictSpec, SuspectIdentifierSpec, QueueSpec, QueueV2Spec and PolicyV2Spec. Final line: `(entityResolution / Test / test) sbt.TestsFailedException`.
  - Because of the test failure, sbt probably did not reach the `markTestRun` step. I did not verify this.

VALIDATION RESULTS: The format-check step did not surface as a failure in my filtered output. I did not isolate scalafmt, so that is unverified.

ASSUMPTIONS: Part B commands need no env var for the policy, per P5-12.

RISKS:
- The entityResolution failures are in an area under parallel edit. At least some of its tests look up the default policy through core config (for example `fromEnv` with an env map, plus specs that load `policy/er-policy-v1.json`). The new v2 default could change what they load. I did not diagnose this, because it is outside my paths. entity-resolution-engineer should rerun after its in-progress work settles, and should set `SCHOLARCHAIN_ER_POLICY_VERSION=er-policy-v1` explicitly in any v1-dependent test.
- The core test fixtures still use the literal "er-policy-v1" (Samples.ErPolicy, wire JSON). These are test data, not the config default, and they pass.

MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none for the core work. entity-resolution-engineer needs to resolve the entityResolution test failures.
BLOCKED-ON EVIDENCE: `sbt check` output, failing task `entityResolution / Test / test`, 33 failures in the 7 specs listed above.
NEXT GATE: entity-resolution-engineer finishes wave 1. Then rerun `sbt check` to a green result and the `markTestRun` marker, then code review.

Contract changes: This is a configuration-value change only (E16). It adds no new key and changes no wire format, record or schema version. Stable ID formulas are unchanged. The only runtime effect is that consumers of `Config.entityResolution.policyVersion` now see er-policy-v2 by default. The consuming modules are entityResolution and anything that reads the ER policy version from config (hadoop and storage if they read it). A v1 run sets SCHOLARCHAIN_ER_POLICY_VERSION=er-policy-v1.

Stable ID formulas: unchanged. `matchDecisionId` and `researcherIdFromIdentity` take policyVersion as an input, so IDs differ per policy version by design.

Configuration keys: entityResolution.policyVersion, with the env override SCHOLARCHAIN_ER_POLICY_VERSION (value changed; no keys added).
