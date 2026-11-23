STATUS: COMPLETE
OWNER: rag-engineer
WORK ORDER: Phase 13, tier-2 run (Phase 9 H16): R1 to R4 (code only) and revert of the two wave-1 test edits.
FILES CREATED:
- modules/rag/src/test/scala/org/scholarchain/rag/Phase13Tier2Spec.scala
FILES MODIFIED:
- modules/rag/src/main/scala/org/scholarchain/rag/Verifier.scala (R1, R2, R3)
- modules/rag/src/main/scala/org/scholarchain/rag/Resolver.scala (R4)
- modules/rag/src/test/scala/org/scholarchain/rag/RepairW4R1Spec.scala (two old expectations changed to the R3 and R4 behaviour)
- modules/rag/src/test/scala/org/scholarchain/rag/RuntimeOptionsSpec.scala and RuntimeBudgetSpec.scala: reverted by Edit. `git diff e793020 --stat` for both is now empty, and they no longer appear in `git status`.
OUTPUTS (logs): /tmp/claude-1001/p13rag-t2-red.log, /tmp/claude-1001/p13rag-t2-green.log, /tmp/claude-1001/p13rag-t2-check.log
COMMANDS RUN:
- `sbt "rag/testOnly org.scholarchain.rag.Phase13Tier2Spec"` (red)
- `sbt rag/scalafmt rag/Test/scalafmt rag/test` (green)
- `sbt check` (once, in the background)
- sha256sum, `git diff e793020 --stat`, `git status`
Every sbt run used XDG_RUNTIME_DIR=/tmp/claude-1001/x. One early Bash call was blocked by the guard (W4, `$XDG_RUNTIME_DIR` in a write target). I did not work around it and reran with a literal prefix. Early on I also ran a no-op `python3` heredoc and wrote an empty scratch file in /tmp/claude-1001. Neither touched the repo.
TEST RESULTS:
- Red: Phase13Tier2Spec 4 tests, Failed 4 (`p13rag-t2-red.log`).
  - R1: the claim "Wei Wang 0115 and Bob Baker wrote 2 papers together." (cites the b09 edge, which has no name field; the bundle's identity item holds "Wei Wang 0115") got Unsupported, expected Verified.
  - R2: "wrote doi:7 papers together" (also s2/7, repo:7, sc-x:7, orcid:7) got Verified, expected Unsupported with "figure-not-in-evidence".
  - R3: the verdict was `Verdict(Verified, "core-validation-failed")`, expected Unsupported.
  - R4: one resolved researcher behind more than MaxLimit mention rows gave INSUFFICIENT_EVIDENCE, expected RESEARCHER_NOT_FOUND.
- Green: `rag/test` Passed: Total 451, Failed 0. This includes the 4 new tests.
- Full `sbt check` ended `[success]`. The last lines read: "Passed: Total 510", "Passed: Total 201", "Passed: Total 375", "Test marker updated after 9 passing test tasks", "Total time: 944 s", completed 09:10:16. The per-module totals shown in the final lines were 510, 201 and 375, all with 0 failed. No test failed in any module, including integrationTests (Q15 specs passed).
VALIDATION RESULTS:
- Replay of the Phase 9 recording (same in the rag/test run and in `sbt check`): planner operation accuracy 94.2% (49/52), resolution and abstention 94.2% (49/52), claims VERIFIED 90.1% (219/243), replay refused 0. These equal the accepted figures.
- sha256 of `modules/rag/src/test/resources/benchmark/recording-v1.jsonl` was 94a30fde95dabede43519b36cae6c207899df2419c50daeac0f775f26e143a39 before and after, and equals the pinned value.
- `git diff e793020 -- prompts` is empty. No prompt or schema change.
- No sbt process is left running.
ASSUMPTIONS:
- R1 is fixed by exempting the homonym suffix of any display name in the bundle's non-semantic facts, not only the cited ones. The suffix is exempt only when the claim text writes the full name, and the digits of any other figure still count.
- R2 is fixed by removing only ID-shaped tokens that equal a string in a cited fact, or the claim's own subjectIds, hopFrom, hopTo or workId. A trailing full stop on the token is tolerated.
- R3: the verdict is `Verdict(Unsupported, "core-validation-failed")` when the core validator refuses a kept claim. A rejection the verifier already gave is kept as it was.
- R4: the core rule forbids AMBIGUOUS_RESEARCHER with fewer than 2 candidates, so I used RESEARCHER_NOT_FOUND. The message is unchanged and still says "more than N graph entries… None was chosen".
RISKS:
- R4 wording: RESEARCHER_NOT_FOUND is the closest legal code, but it is not literally "not found". The review said the human decides the wording.
- R2 is slightly stricter. A claim that quotes an ID found only in an uncited fact now has that ID's digits counted as figures, so a true claim could be removed. This is conservative and never unsafe. The replay figures did not change.
- R1 takes names from the whole bundle, so a claim must write the exact full name, with the suffix, to get the exemption.
MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Phase 13 review and the human gate. The Phase 13 reviewer should confirm the R4 wording.

Prompt and schema versions: unchanged. No file under `prompts/` was touched, and no model request changed. The replay accepted every recorded request (refused 0).
Allowed plan operations: unchanged by this run.
Benchmark results: the replay figures above. Retrieval mode and M5 behaviour from wave 1 are untouched. The live benchmark was not run, because the work order allows no API calls.
