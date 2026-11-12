STATUS: BLOCKED-ON (core work complete and green; the full `sbt check` fails only in `hadoop` tests, because a parallel dataset-engineer change altered the real sample)
OWNER: domain-engineer
WORK ORDER: Phase 04 repair-02, Wave A, domain-engineer: P4-25 (scaladoc and WORK-WORK wire example) and P4-26 item 8b (look-behind validation, HOCON-only defaults, ConfigSpec tests)

FILES CREATED:
- /home/majorandres/scholarchain/modules/core/src/test/resources/wire/MatchDecisionWork.json

FILES MODIFIED (all under modules/core):
- src/main/scala/org/scholarchain/core/Configuration.scala
- src/main/scala/org/scholarchain/core/Records.scala
- src/test/scala/org/scholarchain/core/ConfigSpec.scala
- src/test/scala/org/scholarchain/core/WireContractSpec.scala
- src/test/scala/org/scholarchain/core/Samples.scala

All edits were made with Write or Edit. scalafmt reformatted ConfigSpec and WireContractSpec through `sbt core/scalafmt`.

COMMANDS RUN (all observed):
- `sbt "core/testOnly ConfigSpec WireContractSpec"` before the fix.
- `sbt core/Test/scalafmt core/scalafmt`.
- `sbt check` twice. The first run stopped at scalafmtCheck, which was fixed by the formatter. The second ran fully.
- `sbt core/test` on Scala 3.
- `sbt "set core/scalaVersion := \"2.12.18\"" core/test` for 2.12. `++2.12.18 core/test` was rejected by this sbt version's parser, so I used the `set` form.
- `git status`, `git diff`, and grep.

Sbt output went to the scratchpad `.log` files only: `pre.log`, `check.log`, `core.log` and `core212.log`, all under /tmp/claude-1001/-home-majorandres-scholarchain/03b257b0-19da-404c-be3b-e91e204850fa/scratchpad/.

TEST RESULTS:
- Failure before the fix (`pre.log`): "Total 71, Failed 3" for ConfigSpec plus WireContractSpec.
  - `WireContractSpec` "wire example MatchDecisionWork round-trips and is frozen" failed with "missing wire/MatchDecisionWork.json". That is the freeze mechanism for the new WORK-WORK MatchDecision example.
  - `ConfigSpec` "P4-26 8b: look-behind must be greater than the markup limit" failed at ConfigSpec.scala:283 with "markup 300000 over look-behind accepted".
  - `ConfigSpec` "P4-26 8b: Hadoop defaults live only in HOCON" failed at ConfigSpec.scala:303. It found `$lessinit$greater$default$5` through `$default$9` on the HadoopConfig companion, which are the five duplicated defaults.
- After the fix:
  - core on Scala 3: Passed 149, Failed 0. Per spec: StableIdSpec 31, ValidationSpec 47, WireContractSpec 43 (was 41, plus the new fixture check and the P4-25 test), ConfigSpec 28 (was 26, plus two tests).
  - core on Scala 2.12.18: Passed 149, Failed 0.
  - entityResolutionKeys: 54 passed, 0 failed.
  - sparkAnalytics: 126 passed, 0 failed. This line is not labelled in the log, so the attribution is inferred.
  - hadoop: Total 167, Failed 7, Passed 160. The failures are not caused by my change (see RISKS).
  - integrationTests: no total line was reached in the log, because `sbt check` stopped at the failing `hadoop / Test / test`. No integrationTests failure appears, but I have no passing count to give.
- `sbt check` therefore did not complete, and `markTestRun` did not run. I cannot claim the stop-hook condition is met.

VALIDATION RESULTS:
1. P4-25. The `MatchCandidate` scaladoc already said same-kind, including work. I added the P4-25 citation to it and to the `MatchDecision` scaladoc.
   - `MatchCandidateWork.json` already existed, along with `ValidationSpec` coverage.
   - New: the frozen `MatchDecisionWork.json` fixture, a `Samples.workDecision`, and a `WireContractSpec` test "P4-25: WORK-WORK pairs are valid and a mixed-kind pair is still rejected". That test checks round trips of both records and that a work-researcher candidate and a work-mention decision are both rejected on read.
   - No schema version or stable-ID formula changed.
2. 8a (validation). `ConfigLoader.validate` now adds "hadoop.dblpLookBehindBytes must be greater than hadoop.dblpMaxMarkupBytes, got X and Y".
   - This applies through both `ConfigLoader.load` and `ConfigLoader.validate`.
   - ConfigSpec covers four cases. Raising the markup limit to 300000 over the default look-behind of 262144 through the env path is rejected. Equal, below, and zero look-behind are rejected. Pairs 100/101 and 300000/1200000 pass. The direct `validate` path also rejects an equal pair.
   - I changed the existing override test from look-behind `0` to `400`, because `0` is now invalid.
3. 8b (defaults). The five case-class default arguments on `HadoopConfig` are removed, so the values live only in `scholarchain-defaults.conf`.
   - No caller outside core relied on them. `modules/hadoop/.../Params.scala` (`HadoopSettings.fromEnv`) passes all 9 arguments. UnitSpec and `tests/adversarial/AdvSupport.scala` obtain the config through the loader.
   - ConfigSpec's own 4-argument `HadoopConfig(...)` literals were updated.
   - Two tests prove HOCON-only. A reflection check finds no `$default$` method on the companion. A changed defaults Config is observed in the loaded `HadoopConfig`.

ASSUMPTIONS:
- The reflection check works on both Scala 3 and 2.12, because both emit `$default$` methods. It passed on both.
- "Fails before" for the 8b defaults test is the reflection check on the duplicated default methods.

RISKS:
1. The `hadoop` test failures are caused by the parallel dataset-engineer change. `datasets/samples/dblp/dblp_real_sample.xml` now has 25 records, and hadoop tests hardcode 23. The 7 failing tests, in `modules/hadoop/src/test`, are:
   - DblpParserSpec:176 ("real (23)... samples parse");
   - DblpMappingSpec:35 (expects 34 outcomes);
   - DblpExtractJobSpec:40 (InputRecords 23L);
   - DblpInputFormatSpec:190 and :239 (`whole(f).size == 23`);
   - DblpInputJobSpec:62 and :96.

   This resolves when Wave B hadoop-engineer updates the counts and adds the P4-24 tests. A full green `sbt check` is possible only after that, so the orchestrator should rerun `sbt check` after Wave A and B, and `markTestRun` will then run.
2. `modules/hadoop/src/main/scala/org/scholarchain/hadoop/Params.scala`, `HadoopSettings.fromEnv`, duplicates the HadoopConfig validation (lines about 175-185) and does NOT enforce the new look-behind greater than markup rule. It validates only look-behind >= 0. This is owned by hadoop-engineer, so I did not edit it. The fix is to drop the duplicate validation and call `ConfigLoader.validate`, or to add the rule. Any hadoop or adversarial test that overrides look-behind to 0 or to a value not above the markup limit will now fail through `ConfigLoader.load`. Candidates are `UnitSpec` (~line 198 onward, P4-10 overrides) and the adversarial suites.
3. The `scholarchain-defaults.conf` comment on look-behind is unchanged, and the default 262144 is greater than 65536, so the defaults stay valid.

MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: hadoop-engineer (Wave B), for the stale hardcoded counts of 23 in the 7 hadoop tests and for the `HadoopSettings.fromEnv` validation gap. The 23-to-25 sample change comes from dataset-engineer's concurrent Wave A edit and is expected.
BLOCKED-ON EVIDENCE: `hadoop / Test / test` fails 7 tests (167 run), listed above, and `sbt check` stopped at `[error] (hadoop / Test / test)`.
NEXT GATE: rerun `sbt check` after Wave A and B, so that it passes and `markTestRun` runs.

Contract changes:
- `HadoopConfig` (configuration contract, `configVersion` unchanged): the 5 case-class defaults are removed, so all 9 constructor arguments are now required. A new validation rule, look-behind greater than markup, is added.
  - Consumers: `modules/hadoop` (`Params.scala` constructs it with all 9 arguments, so it is source compatible), `tests/adversarial` (reads via the loader only), and ConfigSpec.
- `MatchCandidate` and `MatchDecision`: the wire format is unchanged and the schema version stays 1. Scaladoc now says same-kind mention, researcher or work (P4-25). New frozen example `MatchDecisionWork.json`.
  - Consumers: hadoop, entityResolution (later), sparkAnalytics.

Stable ID formulas: unchanged.

Configuration keys (names only): `hadoop.dblpLookBehindBytes` (new constraint against `hadoop.dblpMaxMarkupBytes`); environment overrides `SCHOLARCHAIN_HADOOP_DBLP_LOOK_BEHIND_BYTES` and `SCHOLARCHAIN_HADOOP_DBLP_MAX_MARKUP_BYTES`. The other hadoop keys are unchanged.

DIFF: the full `git diff -- modules/core` against HEAD (13 files, 902 insertions) also contains the earlier Phase 4 and repair-01 core changes, so it is not reproduced here. A copy is saved at /tmp/claude-1001/-home-majorandres-scholarchain/03b257b0-19da-404c-be3b-e91e204850fa/scratchpad/d.patch. My Wave A hunks are these:
- Configuration.scala. The five defaults are removed from `HadoopConfig` (`dblpMaxRecordBytes: Int`, `dblpMaxMarkupBytes: Int`, `dblpLookBehindBytes: Long`, `maxSideTableEntries: Int`, `skipSameWorkPairs: Boolean`). Scaladoc was added. A rule was added to `validate`, right after the `>= 0` check:
  `if (c.hadoop.dblpLookBehindBytes > c.hadoop.dblpMaxMarkupBytes.toLong) Nil else List("hadoop.dblpLookBehindBytes must be greater than hadoop.dblpMaxMarkupBytes, got " + c.hadoop.dblpLookBehindBytes + " and " + c.hadoop.dblpMaxMarkupBytes)`
- Records.scala. P4-25 scaladoc was added to `MatchCandidate` and `MatchDecision`.
- Samples.scala. Added `workDecision`, built from `WorkId` and `OtherWorkId`, ACCEPTED, with chosenId `WorkId`.
- WireContractSpec.scala. Added `check("MatchDecisionWork", Samples.workDecision)` and the P4-25 test.
- ConfigSpec.scala. Added the two P4-26 8b tests. The override test now uses look-behind 400. The two `HadoopConfig` literals were updated.
- New file MatchDecisionWork.json. Its contents are in the file, and the decisionId `sc-decision:v1:c54b4074...3144` is the observed output of `StableIds.matchDecisionId` for the two work IDs.
