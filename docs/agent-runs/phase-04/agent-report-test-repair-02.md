STATUS: BLOCKED-ON (partial). Tasks 1, 3, 4 and 5 are done and `sbt check` passes. The task 2 mutation evidence (temporary edit of BlockingJobs.scala) was not produced because the guard refused the edit.
OWNER: test-engineer
WORK ORDER: Phase 04 repair-02, Wave C (tests/** only)

FILES CREATED:
- /home/majorandres/scholarchain/tests/adversarial/SpilledCollapseSpec.scala

FILES MODIFIED:
- /home/majorandres/scholarchain/tests/adversarial/DuplicateIdentifierSpec.scala
- /home/majorandres/scholarchain/tests/adversarial/MalformedXmlSpec.scala
- /home/majorandres/scholarchain/tests/adversarial/AdvSupport.scala
- /home/majorandres/scholarchain/tests/adversarial/ExactTruncationChainSpec.scala
- No production file and no modules/*/src/test/** file was changed. A grep for TEMP-MUTATION in BlockingJobs.scala returns 0.

HUNKS:
1. P4-23.
   - In DuplicateIdentifierSpec `pipe()`, J01 now gets `inputLabels = inputs.map(_ => DblpFixtureLabel)`. This covers ADV-4.01 to ADV-4.14, which all go through `pipe`.
   - In MalformedXmlSpec ADV-1.21 (four files), the four inputs now get four labels.
   - No assertion was weakened.
   - I added no new "two inputs, one label is refused" test. modules/hadoop SnapshotLabelsSpec already has it ("J01 refuses a run that needs labels and has none, or a wrong number of labels", with a one-label-for-two-inputs case), so a test in tests/** would add no cross-module value.
2. P4-26 item 7, first step.
   - In AdvSupport.params I removed `.copy(requireLabels = true)` and its comment.
   - The only remaining reference to `requireLabels` in the repo is the deprecated field in modules/hadoop/src/main/scala/org/scholarchain/hadoop/Params.scala (lines 17 and 35). Nothing under tests/** mentions it. hadoop-engineer can delete the field in Wave D.
3. P4-22, ADV-9.04 fixture (ExactTruncationChainSpec).
   - The chain now includes J02 for OpenAlex.
   - There are 24 scenarios, one surname and one level-0 block each:
     - e1 and e2: OpenAlex author Aa, ORCID X. They form the complete group Aa.
     - e3: author Ab, ORCID X.
     - h: author Ab, no ORCID. Ab is the complete group {e3, h}.
     - ORCID X holds e1, e2 and e3. With J04 cap 2 the group is truncated and the largest ID is evicted.
   - Mention IDs are hashes, so the test finds the cases at runtime. It computes the "at risk" members, meaning mentions that are in a complete group with a smaller member in the same block.
   - It asserts two things:
     - Both kinds exist: a member listed in `exact-truncated/` and a member evicted to `oversize-groups/`.
     - Every such member is in a J05 `blocks/` output, so it was not collapsed.
   - The old `EXACT_GROUP_MEMBERS_COLLAPSED == 0` assertion was replaced by an exact oracle. The counter must equal the number of unprotected collapsible mentions, and those mentions must not appear in blocks. Reason: legitimate collapses now exist in the fixture.
   - The original Ann Lee mention and work checks are unchanged.
   - The other tests in the spec only had their destructuring updated.
4. P4-21, new SpilledCollapseSpec (ADV-10). J04 and J05 run at cap 2, 12 scenarios per part.
   - ADV-10.00: fixture check. Each ORCID pair is a complete J04 group.
   - ADV-10.01, part A:
     - Pair p and q share an ORCID, in year buckets 1970 and 2010. u_p and u_q have no ORCID.
     - The level-0 block spills (three blocked members, cap 2).
     - Assertions: a block holds {p, u_p} and a block holds {q, u_q}, which is the cross-module observable for (u, m2); OVERSIZE_BLOCKS >= scenarios; REKEYED_MEMBERS >= 4 x scenarios.
   - ADV-10.02: p and q never share a block.
   - ADV-10.03, part B:
     - Same ORCID pair plus two fillers, all year 2010 with no venue, so level 1 has no finer key.
     - Assertion: `oversize-blocks/` lists all four members, including the collapsed one, and none of the four is in a bounded block.

MUTATION EVIDENCE (task 2): NOT PRODUCED.
- I first tried to save a copy of BlockingJobs.scala to the scratchpad, using a `$S` variable in the shell write target. The guard refused it (W4).
- I then tried the Edit on modules/hadoop/src/main/scala/org/scholarchain/hadoop/BlockingJobs.scala. The guard refused it:
  `BLOCKED by .claude/hooks/guard-dangerous.sh ... Class: W1 path-fence (test-engineer) ... Why: the path is outside test-engineer's owned paths in docs/agents.md ... Return BLOCKED-ON hadoop-engineer through the orchestrator.`
- I did not try another route. The file was never modified: grep for TEMP-MUTATION returns 0, and I made no `cmp` comparison because there is no copy.
- The guard's path fence refuses this edit for the test-engineer agent, even though the work order allows it.
- None of the four fixtures has been shown to fail on a mutated or old behaviour. They passed on the current code only. That covers the ADV-9.04 mutations (J05's never-dropped list without `exact-truncated`, and `oversize-groups/` not read) and the P4-21 old-behaviour check (task 4, optional).
- Evidence needed from the orchestrator or human: run these mutations in a context allowed to edit production. Use `sbt "integrationTests/testOnly org.scholarchain.tests.ExactTruncationChainSpec org.scholarchain.tests.SpilledCollapseSpec"`, and revert after each run.
  - M1: change `List("exact-conflicts", "exact-truncated")` (BlockingJobs.scala, line 155) to `List("exact-conflicts")`. Expected failure: ADV-9.04, "member of a truncated group was collapsed".
  - M2: delete the `oversize-groups/` read (lines 162-169). Expected failure: ADV-9.04.
  - M3: in BlockReducer line 519, change `buffer.foreach(x => spill(x._1))` to `buffer.filterNot(_._2).foreach(x => spill(x._1))`. Expected failures: ADV-10.01 and ADV-10.03.
- My reasoning that ADV-9.04 is sensitive:
  - It requires the preconditions "listed member at risk" and "evicted member at risk", so both mutations drop a member that must be in blocks.
  - It also requires the exact collapse count.
  - This is reasoning, not observation.

COMMANDS RUN:
- `sbt "integrationTests/testOnly ...SpilledCollapseSpec ...ExactTruncationChainSpec"`: 9 passed, 0 failed.
- `sbt check`: the first run failed at scalafmtCheck, because SpilledCollapseSpec.scala was not formatted.
- `sbt "integrationTests/Test/scalafmt"`: reformatted that one file in tests/.
- `sbt check` again: ended in `[success]`, and I saw no `[error]` lines. sbt output was redirected to the scratchpad (disclosed): /tmp/claude-1001/-home-majorandres-scholarchain/03b257b0-19da-404c-be3b-e91e204850fa/scratchpad/check.out
- The marker file was not read or touched. A command that would have listed it was refused by the guard, correctly.
- Not run: any AWS command, any edit of production code.

TEST RESULTS (from the sbt check output):
- integrationTests: 130 passed, 0 failed, 0 skipped. Before this wave: 126 total, 15 failed.
- Per adversarial spec, plus the integration spec:

| Spec | Tests |
|---|---|
| DuplicateIdentifierSpec | 15 |
| MalformedXmlSpec | 30 |
| MissingFieldsSpec | 19 |
| GiantTeamSpec | 11 |
| CommonNamesSpec | 7 |
| SplitBoundarySpec | 14 |
| UnicodeEntitySpec | 14 |
| ExactTruncationChainSpec | 5 |
| SpilledCollapseSpec (new) | 4 |
| PipelineDeterminismSpec (integration) | 11 |

  All entries: 0 failed, 0 ignored.
- Other projects in `sbt check`, all 0 failed:
  - hadoop: 184 passed.
  - entityResolutionKeys: 54 passed (printed twice).
  - core: 149 passed (printed three times, so it ran once per build or axis). I am not certain what the third run is.
  - "Total 0" lines also appear; they are projects with no tests.

VALIDATION RESULTS: format check, compile and all tests passed in the final `sbt check`.

ASSUMPTIONS:
- Mention IDs sort by plain string order, which matches the byte order J05 uses (the IDs are ASCII hex).
- The year buckets 1970 and 2010 never overlap. This holds if the bucket width is 10 years or less. The tests pass, which supports it.

RISKS:
- The mutation proofs are missing (see above).
- ADV-9.04 and ADV-10 depend on hashed mention IDs, so which case occurs is only known after J04. The tests assert that the needed cases occurred, and they ran deterministically in this run. If ID hashing or fixture content changes, a precondition could fail loudly rather than pass vacuously.

MANUAL ACTION REQUIRED: none for the human. The orchestrator should arrange the mutation runs M1 to M3.

BLOCKED-ON OWNER: hadoop-engineer, through the orchestrator, for the temporary edit of BlockingJobs.scala. The guard allows only the module owner to edit it.

BLOCKED-ON EVIDENCE: The guard message for the Edit on /home/majorandres/scholarchain/modules/hadoop/src/main/scala/org/scholarchain/hadoop/BlockingJobs.scala is quoted in the MUTATION EVIDENCE section.

NEXT GATE: The mutation runs M1 to M3 (ADV-9.04 and ADV-10.01/10.03 must fail, each reverted). Then Wave D: hadoop-engineer deletes `requireLabels`, which no test under tests/** now references.

Counts: see TEST RESULTS.

Coverage by requirement:
- ADV-4.01 to 4.14, ADV-1.21: P4-23, a label per input.
- ADV-9.04: P4-22 and P4-2.
- ADV-10.00 to 10.03: P4-21, a collapse in a spilled block, including the final level.

Exposed defects: none. No test failed on the current production code.

Residual risk: The new tests were not shown to fail without the fix (see mutation evidence). A mutation test of the real-scale behaviour (P4-27) is Wave D's.
