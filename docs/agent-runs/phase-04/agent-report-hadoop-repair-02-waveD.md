STATUS: COMPLETE
OWNER: hadoop-engineer
WORK ORDER: Phase 04 repair-02, Wave D part 1 (D1). Task 1 is mutation evidence for test-engineer's new tests. Task 2 removes `requireLabels` from `JobParams`. Task 3 is `sbt check`.
FILES CREATED: none in the repository. Scratchpad files are listed under COMMANDS RUN.
FILES MODIFIED: /home/majorandres/scholarchain/modules/hadoop/src/main/scala/org/scholarchain/hadoop/Params.scala (net change). BlockingJobs.scala was mutated three times and reverted. A final `cmp` against the original copy reports it byte-identical.

COMMANDS RUN:
- `cp .../BlockingJobs.scala /tmp/claude-1001/-home-majorandres-scholarchain/03b257b0-19da-404c-be3b-e91e204850fa/scratchpad/BlockingJobs.scala.orig`. This is the disclosed read-copy into the scratchpad.
- For each mutation: Edit, then `sbt "integrationTests/testOnly org.scholarchain.tests.ExactTruncationChainSpec org.scholarchain.tests.SpilledCollapseSpec"`, then Edit to revert, then `cmp` against the .orig file. sbt output went to scratchpad files m1.txt, m2.txt and m3.txt.
- One Bash call, a `sed | grep` plus a stray `cp ... $S/x`, was refused by the guard (W4, `$S` target). It did not run. My Edit revert of M1 ran in the same turn, and the `cmp` check came after.
- `grep -rn "requireLabels\|TEMP-MUTATION" modules tests` over *.scala, *.md, *.conf and *.sbt.
- `sbt check`, output in /tmp/claude-1001/-home-majorandres-scholarchain/03b257b0-19da-404c-be3b-e91e204850fa/scratchpad/check.txt.

TEST RESULTS, MUTATION EVIDENCE: the spec packages are `org.scholarchain.tests.*`, sources in tests/adversarial/. Each run covered 9 tests in the two specs.
- M1: In `ExactGroupTable.load`, I changed `List("exact-conflicts", "exact-truncated").foreach { dir =>` to `List("exact-conflicts").foreach { dir => // TEMP-MUTATION M1`.
  - Observed: Total 9, Failed 1, Passed 8.
  - Failing test: `ExactTruncationChainSpec.ADV-9.04 (P4-2) J05 given J04's root collapses nothing of a truncated or conflict group`.
  - Failure line: `tests/adversarial/ExactTruncationChainSpec.scala:200 member of a truncated group was collapsed: sc-mention:v1:96b71ec6...`.
  - After revert, `cmp` reported IDENTICAL.
- M2: I changed `SideInputs.foreachLine(conf, List(base + "/oversize-groups")) { line =>` to `SideInputs.foreachLine(conf, Nil) { line => // TEMP-MUTATION M2`. That means `oversize-groups/` is never read.
  - Observed: Total 9, Failed 1, Passed 8.
  - Failing test: `ADV-9.04`, the same test as M1.
  - Failure line: `ExactTruncationChainSpec.scala:200 member of a truncated group was collapsed: sc-mention:v1:50d053b9...`.
  - After revert, `cmp` reported IDENTICAL.
- M3: At the spill (BlockingJobs.scala:519), I changed `buffer.foreach(x => spill(x._1))` to `buffer.filterNot(_._2).foreach(x => spill(x._1)) // TEMP-MUTATION M3`.
  - Observed: Total 9, Failed 2, Passed 7.
  - `SpilledCollapseSpec.ADV-10.01 (P4-21) a member collapsed in a spilled block meets its no-ID partner later` failed at `SpilledCollapseSpec.scala:156 no block holds q and u_q of scenario 0`.
  - `SpilledCollapseSpec.ADV-10.03 (P4-21) at the last level an oversize block lists its collapsed members too` failed at `SpilledCollapseSpec.scala:178 not listed in oversize-blocks: B1p`.
  - After revert, `cmp` reported IDENTICAL.
- All three mutations made the expected tests fail, so there is no test gap and nothing to route to test-engineer.

`requireLabels` hunk in Params.scala:
- The scaladoc sentence was shortened to end at "...there is no switch and no fallback." The three lines on the deprecated no-op were removed.
- The case class tail changed from
  `skipSameWorkPairs: Option[Boolean] = None,`
  `@deprecated("no effect: J01 and J02 always require labels (P4-3)", "phase-04 repair-01")`
  `requireLabels: Boolean = false`
  `) {`
  to
  `skipSameWorkPairs: Option[Boolean] = None`
  `) {`
- Before the edit, the only references in modules/** and tests/** were these two spots in Params.scala. No code read the field, and tests/** never passed it.
- The final grep for `requireLabels` and `TEMP-MUTATION` over modules and tests returned nothing (exit 1).
- No behaviour change.

`sbt check` after the last change: exit 0, "Test marker updated after 9 passing test tasks".

| Project | Passed | Failed |
|---|---|---|
| core (2.13/3 cross, two runs) | 149 x 2 | 0 |
| entityResolutionKeys | 54 | 0 |
| hadoop | 184 | 0 |
| integrationTests | 130 | 0 |

Total time was 6:30. The counts match the Wave C tree.

VALIDATION RESULTS: BlockingJobs.scala is byte-identical to the original. No TEMP-MUTATION remains.
ASSUMPTIONS: The `.orig` copy was taken before any mutation, and the tree was otherwise unchanged.
RISKS: None new. Removing the field is source-incompatible only for callers that pass `requireLabels`, and none exist.
MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none.
BLOCKED-ON EVIDENCE: none.
NEXT GATE: Wave D2 (sample and tier chain runs), then review.

Job graph, Counters, Output paths: not applicable. No job was run, per the work order, and the job graph is unchanged.
