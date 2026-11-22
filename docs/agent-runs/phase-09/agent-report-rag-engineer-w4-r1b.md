STATUS: COMPLETE
OWNER: rag-engineer
WORK ORDER: Phase 9, wave 4 repair round 1b: narrow finding 4 as the orchestrator directed. No Q15 test is routed to test-engineer, and tests/** is unedited.

FILES CREATED: none
FILES MODIFIED (all under modules/rag/):
- modules/rag/src/main/scala/org/scholarchain/rag/Verifier.scala
- modules/rag/src/test/scala/org/scholarchain/rag/RepairW4R1Spec.scala
- modules/rag/src/test/scala/org/scholarchain/rag/ClaimFormsRuntimeSpec.scala

CHANGE:
- Verifier.scala:910-912, in the `toCore` fallback. It now overturns the reason only for a kept verdict:
  `if (VerificationStatus.requiresEvidence(v.status)) Verdict(v.status, CoreValidationFailed) else v`
- A verdict that was VERIFIED or PARTIALLY_SUPPORTED gets the fixed reason `core-validation-failed`.
- A verdict that was UNSUPPORTED or CONFLICTING keeps its status and reason, for example `unknown-window` or `value-differs`.
- The core claim and the audit `status` are unchanged: UNSUPPORTED on fallback.

TESTS:
- New: RepairW4R1Spec "finding 4: a rejection the verifier already gave keeps its status and its reason". It uses an unknown window "2099" and an invalid value "three". The verdicts must stay `Unsupported/unknown-window` and `Conflicting/value-differs`, and the core claims stay UNSUPPORTED.
- Red against the code before this change: it failed, because the reason had become `core-validation-failed`. 25 of 26 tests passed, 1 failed. Log: modules/rag/target/p9-w4-r1b-red.log.
- The assembler-level `sc-mention` hop test (verdict VERIFIED) still gives `core-validation-failed`, and it passes.
- I changed two expectations in my own rag tests that had assumed the broader overwrite:
  - The runtime audit test now expects the verifier's `hop-not-in-bundle`, since the verifier had already rejected that hop. It is renamed accordingly.
  - ClaimFormsRuntimeSpec expects `missing-field` again.
- tests/adversarial/Q15ModelOutputSpec.scala:123-126 and :143 now pass unchanged.

COMMANDS RUN:
- `pgrep -a java` before each sbt run, showing no sbt.
- sbt `rag/Test/scalafmt` with `rag/testOnly org.scholarchain.rag.RepairW4R1Spec` for the red run.
- `sbt rag/scalafmt rag/Test/scalafmt check` twice. The first failed on my two rag test expectations (354 rag tests, 2 failed). The second is the final run, in modules/rag/target/p9-w4-r1b-check.log. One sbt process at a time; none is left (`pgrep java` gives 0).
- sha256sum of the recording and of the prompts files. Edits only through Write and Edit.

TEST RESULTS: the final `sbt check` ended `[success]`, 855 s, completed 2:09:41 AM, with "Test marker updated after 9 passing test tasks". The marker was written by sbt only. Totals in the log:

| Project | Passed |
|---|---|
| 1 | 212 |
| 2 | 57 |
| 3 (core) | 238 |
| 4 (rag) | 354 |
| 5 | 306 (1 ignored) |
| 6 | 377 |
| 7 | 201 |
| 8 (integrationTests) | 274 |

There were 0 failures in every project. The project names are from the log's order, not from labels.

VALIDATION RESULTS:
- Model-layer replay ran, with `replay refused: 0`.
- Planner 94.2 % (49/52).
- Resolution and abstention 94.2 % (49/52).
- Claims VERIFIED 90.1 % (219/243). The previous round showed the same, and it was 91.4 % (222/243) before round 1.
- Graph layer: reference claims VERIFIED 100.0 % (168/168).
- Recording sha256 is 94a30fde95dabede43519b36cae6c207899df2419c50daeac0f775f26e143a39, the same as before. It is unmoved and unchanged.
- The sha256 of all 8 files under prompts/ equals the values taken before round 1 (`diff` clean). No prompt, schema or model request changed.

ASSUMPTIONS: none new.
RISKS: unchanged from the round 1 report. The audit `status` and the verdict status can now differ for a fallback claim that was VERIFIED (the core claim is UNSUPPORTED, the verdict was VERIFIED). The reason `core-validation-failed` marks that case.
MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: the re-review of the changed rag code, then the Phase 9 gate. The round 1 report remains in force for the other findings, apart from its BLOCKED-ON section, which this report supersedes.
