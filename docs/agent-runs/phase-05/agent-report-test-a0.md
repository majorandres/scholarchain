STATUS: BLOCKED-ON (partial). The E15 test is delivered and passes. Full `sbt check` fails only on other agents' unformatted files in modules/core and modules/spark.
OWNER: test-engineer
WORK ORDER: Phase 05, Part A, wave A0, E15: strengthen ADV-10.02 in tests/adversarial/SpilledCollapseSpec.scala so it fails when collapse is disabled.
FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/tests/adversarial/SpilledCollapseSpec.scala
- New Part C fixture: 12 scenarios of p, q, u, w. p and q share an ORCID and the year 2010. u has no ORCID and is also 2010. w has no ORCID and is 1970. At cap 2 the level-0 block holds p, u and w as blocked members, so it spills. At level 1, p, q and u share the 2010 block.
- The J01, J03, J04 and J07 chain now also feeds a second J05 run with the same inputs and `exactRoots = Nil`. That run is the collapse-disabled switch, and it needed no production edit. The extra run uses params attempt 3, so its run ID is separate. The result is held in a private `offResult`, with a `setsOf` helper.
- ADV-10.02 asserts, per scenario:
  - No block holds both p and q.
  - With collapse on, a block of exactly {p,u} or {q,u} exists. That shows p and q reached the same finer-level block and one was collapsed.
  - The run counters satisfy EXACT_GROUP_MEMBERS_COLLAPSED >= 12 and OVERSIZE_BLOCKS >= 12.
  - With collapse disabled, EXACT_GROUP_MEMBERS_COLLAPSED == 0 and no bounded block holds u with p or q. The block of three exceeds the cap and spills.
- The test would fail on the old behaviour, because the old fixture had p and q in different year buckets. I did not observe a failing run of the disabled mode. I did not run a mutation either.
- I formatted this one file with `sbt integrationTests/Test/scalafmt`, which touches only `tests/`.
COMMANDS RUN:
- `sbt "integrationTests/testOnly org.scholarchain.tests.SpilledCollapseSpec"`
- `sbt integrationTests/Test/scalafmtCheck` (first failed on my file, then passed after the format)
- `sbt integrationTests/Test/scalafmt`
- `sbt check`, twice
- `sbt integrationTests/Test/scalafmtCheck integrationTests/test`
- `git diff --stat`
TEST RESULTS:
- SpilledCollapseSpec: 4 passed, 0 failed, 0 ignored.
- Whole integrationTests project: 130 passed, 0 failed, 0 errors, 0 skipped. This run was in the background, after hadoop and core compiled again, and finished at 5:01:48 PM.
- `sbt check`, last run: not green. The scalafmtCheck stage failed on `core / Compile` (3 files must be formatted) and `sparkAnalytics / Compile` (3 files must be formatted). I did not read the file names. Earlier in the session hadoop/Compile, hadoop/Test and core had format errors too, while the other agents were editing. Because scalafmtCheck failed, I did not observe compile, test and `markTestRun` complete through `sbt check`.
VALIDATION RESULTS: As above. An earlier `integrationTests/test` run failed to compile hadoop while domain-engineer was mid-edit on core's `HadoopConfig`. It compiled and passed on the retry.
ASSUMPTIONS:
- Passing no exact-group input to J05 is an acceptable stand-in for "collapse disabled".
- If level-0 key stability changes, the "p,u,w spill at level 0" setup would need re-checking.
RISKS:
- `offResult` is a private var set inside a lazy val. It is read only after `blockSets` forces the run, which is safe in this serial suite.
- The failing-with-collapse-disabled evidence is the in-test comparison. The comparison asserts that the disabled run has no {x,u} block and a zero collapse counter.
MANUAL ACTION REQUIRED: none from me.
BLOCKED-ON OWNER: domain-engineer (modules/core) and spark-engineer or build-engineer (modules/spark, the sparkAnalytics format failure). The orchestrator should confirm who owns the spark formatting.
BLOCKED-ON EVIDENCE: `sbt check` output at about 4:54 PM: `(core / Compile / scalafmtCheck) scalafmt: 3 files must be formatted (modules/core)` and `(sparkAnalytics / Compile / scalafmtCheck) scalafmt: 3 files must be formatted (modules/spark)`. It is most likely in-progress edits by domain-engineer (Enums.scala, HandoffRecords.scala and StableIds.scala are modified). The spark files were not in the `git diff --stat` list, so I could not tell why they are flagged. Re-run `sbt check` once those agents finish.
NEXT GATE: re-run `sbt check` after the A0 agents finish. My file is already formatted and passes.

Counts: SpilledCollapseSpec 4 passed, 0 failed, 0 skipped. integrationTests total 130 passed, 0 failed, 0 skipped.
Coverage by requirement: ADV-10.02 / P4-21 (E15). A collapse applies at the finer level for a pair in the same finer-level block, it is void at the spilled level, and it is absent when the exact-group input is withheld. ADV-10.00, ADV-10.01 and ADV-10.03 are unchanged and still pass.
Exposed defects: none.
Residual risk: the sbt check marker was not set by me this run. The disabled-mode failure of the assertions was not demonstrated by a separate mutation run.
