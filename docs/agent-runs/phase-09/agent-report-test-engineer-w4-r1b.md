STATUS: BLOCKED-ON (rag-engineer: the figure-check fix). The tests now state the new rule, and the check is red on exactly the 3 expected tests.
OWNER: test-engineer
WORK ORDER: Phase 9, wave 4 repair round 1b, tests for the figure-check rule (identifiers exempt; only a trailing DBLP homonym number of a display name exempt; titles and other quoted strings have no exemption).

FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/tests/adversarial/Q15FiguresAndNotesSpec.scala (only this file; edits through Edit only, plus the sbt scalafmt formatter; no shell edit)

TESTS CHANGED OR ADDED (all in Q15FiguresAndNotesSpec, now 17 tests):
1. Changed and renamed: "Q15.4 [finding 1] a digit of a quoted title is a figure: a title has no exemption" (was "LIMIT: ..."). Input: b06, work title "Top 5 Graph Methods", DESCRIPTIVE claim "Alice Archer wrote Top 5 Graph Methods." citing that work. Expected: UNSUPPORTED, reason figure-not-in-evidence, the title absent from the answer text. Observed now: FAIL at Q15FiguresAndNotesSpec.scala:253 (the verdict is VERIFIED).
2. Added, positive control: "control: a display name with a DBLP homonym suffix verifies". b45 (fixture "Wei Wang 0001"), claim "Wei Wang 0001 wrote 1 paper with a coauthor." citing the Wang0001 edge (joint count 1). Expected VERIFIED, name in the text. Observed: PASS.
3. Added: "a digit of a display name that is not a homonym suffix is a figure". b45 with a Forwarding reader (AgentReader) that names every neighbour "Agent 7 Smith". Claim "Agent 7 Smith is a coauthor of Wei Wang 0001." Expected UNSUPPORTED figure-not-in-evidence, and the name not in the answer. Observed now: FAIL at :294 (VERIFIED).
4. Unchanged: the poisoned-title test. Observed: FAIL (still VERIFIED).
New helpers: `wangEdge` and `AgentReader` (a Forwarding reader that overrides researcherProfiles to rename displayName).

RED EVIDENCE: tests/target/p9-w4r1b-... precisely /home/majorandres/scholarchain/tests/target/p9-w4-r1b-q15-red.log (testOnly Q15FiguresAndNotesSpec after scalafmt). 17 tests, 3 failed, 14 passed. The failed ones are items 1, 3 and 4. The control (item 2) passed. [error] Failed: Total 17, Failed 3, Errors 0, Passed 14.

COMMANDS RUN: pgrep -a java before each sbt run (none running); `sbt integrationTests/Test/scalafmt` plus `integrationTests/testOnly org.scholarchain.tests.Q15FiguresAndNotesSpec` (red log above); one `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt check` to /home/majorandres/scholarchain/tests/target/p9-w4-r1b-q15-check.log (836 s, ended 02:49:11); read-only grep/sed of the log. No timeout, no background process left (pgrep shows 0). Marker not touched.

TEST RESULTS (sbt check, observed): [error], the marker was not updated.
- integrationTests: 291 tests, 288 passed, 3 failed, 0 skipped.
- Failing tests: (1) "a digit of a quoted title is a figure: a title has no exemption", (2) "a digit of a display name that is not a homonym suffix is a figure", (3) "a retrieved title that is itself a numeric sentence cannot carry a false count". All in tests/adversarial/Q15FiguresAndNotesSpec.scala.
- Other projects, log order: 306 passed (1 ignored), 212, 238, 57, rag 354, 377, 201, all 0 failed. Q15ModelOutputSpec passes.
- Replay: reference claims VERIFIED 100.0 % (168/168); model-layer claims VERIFIED 90.1 % (219/243); replay refused: 0.

VALIDATION RESULTS: The red tests fail for the stated reason (verdict VERIFIED where UNSUPPORTED is expected). The control passes both now and, by the rule, after the fix, because the suffix is exempt. No modules/**, prompts/**, recording or marker file was touched.

ASSUMPTIONS: In case 3 the name appears only in the cited edge fact (aName or bName of Kurtz), and the claim also quotes "Wei Wang 0001", which the rule exempts. In the control the other figure "1" equals the edge's joint count.

RISKS: When rag's fix lands, the control is the guard against over-tightening (a legitimate homonym name must still verify). I did not add a test for a name whose four trailing digits are not at the end ("Wei 0001 Wang") or for a 3- or 5-digit suffix; the rule as given covers them, but they are untested.

MANUAL ACTION REQUIRED: none.

BLOCKED-ON OWNER: rag-engineer

BLOCKED-ON EVIDENCE: the 3 failing tests above, in /home/majorandres/scholarchain/tests/target/p9-w4-r1b-q15-check.log; production site modules/rag/src/main/scala/org/scholarchain/rag/Verifier.scala:292-301 (`textFigures`).

NEXT GATE: rag-engineer implements the rule; the orchestrator reruns sbt check, which must end [success] with `replay refused: 0`; note the replay figure "claims VERIFIED" may drop further (rag's tightening), which is for rag and the orchestrator to judge.
