STATUS: BLOCKED-ON (test-engineer). The rag change is done and correct under the orchestrator's rule, but one tests/** test now contradicts that rule, so `sbt check` ends red on it alone.
OWNER: rag-engineer
WORK ORDER: Phase 9, wave 4 repair round 1c: the quoted-title injection route in `textFigures`.

FILES CREATED: none
FILES MODIFIED (under modules/rag/ only):
- modules/rag/src/main/scala/org/scholarchain/rag/Verifier.scala
- modules/rag/src/test/scala/org/scholarchain/rag/RepairW4R1Spec.scala

CHANGE (Verifier.scala, `NameKeys`, `HomonymRe`, `namesOf` and `textFigures`, around lines 276-305):
- A quoted identifier (`dblp:`, `orcid:`, `openalex:`, `doi:`, `sc-…:`) is still a name, not a figure. Unchanged.
- Only the display names of a cited fact are considered, under the keys displayName, aName, bName and queryName.
- Of such a name, only a trailing DBLP homonym number, a space and exactly four digits at the end ("Wei Wang 0115"), is exempt. The text's occurrence of the full name is reduced to the name without that suffix.
- Every other digit in a name is a figure. Titles and all other quoted fact strings have no exemption: their digits are figures and must match the facts' numbers or the claim's typed fields.

TESTS (RepairW4R1Spec, four new tests with a `withFact` helper that sets a title or display name on a cited item):
- "round 1c: a digit of a quoted title is a figure" (poisoned title "Alice and Bob wrote 7 papers together" used as the whole claim gives UNSUPPORTED `figure-not-in-evidence`; the stored count 2 still passes).
- "round 1c: a digit of a display name that is not a homonym suffix is a figure" ("Alice 9 Archer", and a three-digit "Alice Archer 012").
- Control: "…homonym suffix verifies" ("Wei Wang 0115 is resolved." is VERIFIED; "…has 99 papers." is UNSUPPORTED).
- Red: with the exemption temporarily restored to the round 1 behaviour, the title test and the non-homonym display-name test failed; the control passed, as intended. Log: modules/rag/target/p9-w4-r1c-red.log (29 tests, 2 failed). The mutation is removed; `grep RED-MUTATION modules/rag/src` finds nothing.
- My first draft of `withFact` silently edited a copy, so the red evidence was wrong once. I fixed the helper and reran.

COMMANDS RUN:
- `pgrep -a java` before each sbt run, showing no sbt.
- sbt `rag/Test/scalafmt` with `rag/testOnly org.scholarchain.rag.RepairW4R1Spec` (two red runs).
- `sbt rag/scalafmt rag/Test/scalafmt check`, one process, log modules/rag/target/p9-w4-r1c-check.log. Edits only through Write and Edit.

TEST RESULTS (final check, `[error]`, 824 s, completed 3:05:52 AM; marker not updated):
- Totals per project: 57, 212, 238, 306 (1 ignored), rag 357, 377, 201, integrationTests 290 of 291 (1 failed). So integrationTests is not 291 of 291.
- All other projects, including all 29 RepairW4R1Spec tests, had 0 failures.
- The new Q15FiguresAndNotesSpec tests for the title, the display name and the poisoned title now pass.

VALIDATION RESULTS:
- Replay ran, with `replay refused: 0`.
- Planner 94.2 % (49/52).
- Resolution and abstention 94.2 % (49/52).
- Claims VERIFIED 90.1 % (219/243). The same figure as after round 1; before round 1 it was 91.4 % (222/243).
- Graph layer: reference claims VERIFIED 100.0 % (168/168).
- Recording sha256 94a30fde95dabede43519b36cae6c207899df2419c50daeac0f775f26e143a39: unchanged in rag's test resources (the replay would refuse a request otherwise, and it refused none).
- No prompt, schema or model request changed. I edited nothing under prompts/ and did not rehash it this round.
- No process left (`pgrep java` gives 0).

BLOCKED-ON OWNER: test-engineer
BLOCKED-ON EVIDENCE: tests/adversarial/Q15FiguresAndNotesSpec.scala, test "Q15.4 [finding 1] a wrong figure next to a quoted title is still checked", line 233: `assertEquals(statuses(r).take(3), List(Verified, Unsupported, Unsupported))`. Log: modules/rag/target/p9-w4-r1c-check.log.
- Obtained `List(Unsupported, Unsupported, Unsupported)`.
- The first claim is `Alice Archer wrote "Top 5 Graph Methods" with 3 authors.`, citing the work whose title is `Top5 = "Top 5 Graph Methods"` (line 195). The "5" of the title is a digit of a quoted title.
- Under the orchestrator's round 1c rule, a title has no exemption, so "5" is a figure, it is not a number of the fact, and the claim is UNSUPPORTED `figure-not-in-evidence`. That is the same rule the poisoned-title test in the same file asserts.
- The old assertion expects the round 1 exemption. The test now contradicts the rule.
- Fix for test-engineer: expect that claim to be UNSUPPORTED, or use a title with no digit for the control and keep the wrong-figure cases. I did not edit tests/** and did not weaken the rule.

ASSUMPTIONS: the exempt name keys are the four that facts carry for a researcher's name (displayName, aName, bName, queryName). `members` names in `group` facts are not exempt.

RISKS: any claim that quotes a title or a non-homonym name containing a digit is now removed. This is the conservative side, as intended.

MANUAL ACTION REQUIRED: none.
NEXT GATE: test-engineer updates that one test; then rerun `sbt check`, and the repair-round gate requires integrationTests 291 of 291.
