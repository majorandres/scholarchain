STATUS: COMPLETE
OWNER: test-engineer
WORK ORDER: Phase 9, wave 4 repair round 1d: fix the one older Q15 test that still encoded the old title exemption.

FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/tests/adversarial/Q15FiguresAndNotesSpec.scala (Edit only; then the sbt scalafmt formatter, which reformatted 1 file)

CHANGE (test "Q15.4 [finding 1] a wrong figure next to a quoted title is still checked"):
- Before: the reader gave work W01 the title "Top 5 Graph Methods" and the three claims quoted it. The positive control 'Alice Archer wrote "Top 5 Graph Methods" with 3 authors.' therefore had a digit in the title and, under the no-exemption rule, was UNSUPPORTED. Obtained List(Unsupported, Unsupported, Unsupported).
- After: `TitleReader` takes the W01 title as a parameter (default is still "Top 5 Graph Methods", so the other tests are unchanged). This test uses the digit-free title "Top Graph Methods". The claims are: "...with 3 authors." (correct, stored teamSize 3), "...with 9 authors." (wrong), "..., the 12th work of 40." (wrong). Assertions unchanged: statuses List(Verified, Unsupported, Unsupported), reasons figure-not-in-evidence for the two wrong ones, "with 3 authors" in the text, "with 9 authors" and "12th" absent. Both wrong-figure cases are kept, so a wrong figure next to a quoted title is still proved to be checked, and the control again shows that a correct figure next to a quoted title verifies.
- Nothing else was weakened or changed.

COMMANDS RUN (observed): `pgrep -a java` before each sbt run (none running); `sbt integrationTests/Test/scalafmt`; one `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt check` to /home/majorandres/scholarchain/tests/target/p9-w4-r1d-q15-check.log; read-only grep of the log. No `timeout`, no sed -i, no background process left (pgrep shows 0 after the run). I did not touch the marker.

TEST RESULTS: sbt check ended [success], 821 s (0:13:41), "Test marker updated after 9 passing test tasks" (written by sbt). Totals in log order: 238, 306 (1 ignored), 57, 212, rag 357, 377, 201, integrationTests 291 of 291 passed, 0 failed, 0 skipped. Q15FiguresAndNotesSpec: 17 of 17 pass, including the three tests that were red (title no-exemption, "Agent 7 Smith" digit, poisoned title) and the homonym-suffix control. (The log also repeats the totals from a second pass of the same tasks; nothing differs.)

VALIDATION RESULTS: Replay ran in sbt check. Planner operation 94.2 % (49/52). Resolution and abstention 94.2 % (49/52). Claims VERIFIED 90.1 % (219/243). `replay refused: 0`. Graph layer: reference claims VERIFIED 100.0 % (168/168). No modules/** or prompts/** edit by me.

ASSUMPTIONS: The default parameter on `TitleReader` is a test-side change only.
RISKS: As in the earlier report, suffix edge cases (3- or 5-digit suffix, digits not at the end of the name) are untested.
MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: the re-review of the changed rag code, then the Phase 9 gate.
