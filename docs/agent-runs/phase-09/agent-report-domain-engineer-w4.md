STATUS: BLOCKED-ON
OWNER: domain-engineer
WORK ORDER: Phase 9 wave 4, H14: answerStatus covers the claims kept in the answer (core validator and doc).

## Old and new validator rule
Old (modules/core/src/main/scala/org/scholarchain/core/Records.scala, AnswerResponse validator):
  `if (r.answerStatus == VerificationStatus.weakest(r.claims.map(_.status))) Nil else List("answerStatus must be the weakest claim status, and absent when there are no claims")`
New:
  `if (r.answerStatus == VerificationStatus.weakestKept(r.claims.map(_.status))) Nil else List("answerStatus must be the weakest status over the kept claims (VERIFIED or PARTIALLY_SUPPORTED), and absent when no claim is kept")`

## Kept predicate (modules/core/src/main/scala/org/scholarchain/core/Enums.scala, object VerificationStatus)
- `def isKept(s: VerificationStatus): Boolean = s == Verified || s == PartiallySupported`
- `def weakestKept(statuses: List[VerificationStatus]): Option[VerificationStatus] = weakest(statuses.filter(isKept))`
- `weakest` and `requiresEvidence` are unchanged. isKept is a separate, named predicate (Q8), not an alias, so the two meanings can drift apart.

## Doc text
- AnswerResponse scaladoc, Records.scala: "`claims` lists every claim the model made, each with its own status. Claims removed from the answer text (UNSUPPORTED and CONFLICTING, Q8) stay in the list; nothing is dropped." and "`answerStatus` is the weakest status over the claims kept in the answer (those for which [[VerificationStatus.isKept]] holds: VERIFIED and PARTIALLY_SUPPORTED), and is absent exactly when no claim is kept (H14). It describes the answer the client receives; a removed claim does not lower it."
- The VerificationStatus scaladoc in Enums.scala now points to `weakestKept`.
- Other validator rules: unchanged. A non-abstaining answer still needs at least one claim, not one kept claim. Reason: removed claims stay recorded, and an answer whose claims were all removed is a legitimate non-abstaining response with answerStatus absent (the text says how many were removed). Requiring a kept claim would reject it and push rag toward abstaining. The abstention rules are unchanged; an abstention with no claims still needs answerStatus absent.

## Red run
- Tests first: Phase9Spec in modules/core/src/test/scala/org/scholarchain/core/Phase9Spec.scala. I replaced the old "D3: answerStatus is the weakest claim status" test with "H14: answerStatus is the weakest status over the kept claims, absent when none is kept". It covers:
  - VERIFIED kept plus UNSUPPORTED removed validates with VERIFIED and is rejected with UNSUPPORTED;
  - the same with a CONFLICTING removed claim;
  - all claims removed gives answerStatus absent, and Some(UNSUPPORTED) is rejected;
  - kept VERIFIED plus kept PARTIALLY_SUPPORTED gives PARTIALLY_SUPPORTED, and VERIFIED is rejected;
  - isKept for all four statuses (added after the red run, because isKept did not exist yet).
- Test helper `responseOf` in modules/core/src/test/scala/org/scholarchain/core/Samples.scala now computes the status with `weakestKept`. For the red run it temporarily used the equivalent filter on `requiresEvidence`.
- Red run: `core/testOnly org.scholarchain.core.Phase9Spec` gave Total 29, Failed 1, Passed 28. The failing test was the H14 test, at Phase9Spec.scala:252 (the old validator rejected the mixed VERIFIED/UNSUPPORTED answer). Log: modules/core/target/p9-w4-red.log. No mutation remains in the source.

## sbt check
- Log: modules/core/target/p9-w4-check.log. It ran once after my last edit, which was scalafmt on core. A first run failed scalafmt on Records.scala; I formatted it and reran. Duration was 797 s. Exit 1.
- Core: all suites pass, including Phase9Spec (29 total, 0 failed), ConfigSpec, StableIdSpec, ValidationSpec, WireContractSpec and EmbeddingConfigSpec. spark, storage, services and the other modules ran with 0 failures. Counts seen: 238, 212, 306 (1 ignored), 57, 377, 201 and 274 passed, plus rag with 325 total, 1 failed. I did not map each count to its project.
- Q15 in tests/**: Q15ModelOutputSpec (16 total, 0 failed) and Q15InjectedDataSpec (6 total, 0 failed) pass. The two Q15 assertions at tests/adversarial/Q15ModelOutputSpec.scala:385 and tests/adversarial/Q15InjectedDataSpec.scala:311 did not fail. No test-engineer action is needed from this run.
- Only failing test, outside core (rag): org.scholarchain.rag.RuntimeSpec, "an invented evidence ID gives UNSUPPORTED and the claim is removed from the text", at modules/rag/src/test/resources/../scala/org/scholarchain/rag/RuntimeSpec.scala:122 (path as printed: modules/rag/src/test/scala/org/scholarchain/rag/RuntimeSpec.scala:122). The assertion is `assertEquals(AnswerResponse.validator.validate(r.response), Nil)`. The new core validator reports the answerStatus message, because rag still computes the old rule at modules/rag/src/main/scala/org/scholarchain/rag/Verifier.scala:664.
- sbt printed one rag failure and stopped. The other RuntimeSpec and VerifierSpec assertions the orchestrator listed (RuntimeSpec:114 and :137, VerifierSpec:685) may fail once this one is fixed; I did not see them run. Re-run after rag-engineer's change.

## No wire, ID or schema change
- No file under modules/core/src/test/resources/wire/ was edited by me, and all WireContractSpec frozen examples still validate.
- `responseId` and `schemaVersion` are unchanged (the responseId formula is untouched), and no prompt, schema or model request was touched. recording-v1.jsonl was not touched.
- Nothing was edited outside modules/core/**. The git status already showed other modified files from before this task.

FILES CREATED: none
FILES MODIFIED: modules/core/src/main/scala/org/scholarchain/core/Enums.scala; modules/core/src/main/scala/org/scholarchain/core/Records.scala; modules/core/src/test/scala/org/scholarchain/core/Phase9Spec.scala; modules/core/src/test/scala/org/scholarchain/core/Samples.scala
COMMANDS RUN: `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt "core/testOnly org.scholarchain.core.Phase9Spec"` (red); `sbt check` twice, the first failing scalafmtCheck; `sbt core/scalafmt core/Test/scalafmt`; grep and read commands. One guard block: a relative redirect target, which I retried with absolute paths. One shell-edit attempt was denied by the classifier and I redid the edits with Edit.
TEST RESULTS: core 0 failed (Phase9Spec 29 total); full check red only on rag RuntimeSpec:122 (above).
VALIDATION RESULTS: scalafmtCheck passes after formatting. Log: modules/core/target/p9-w4-check.log
ASSUMPTIONS: A non-abstaining answer still needs at least one claim (not one kept claim); H14 says nothing about it and the answer text accounts for removed claims.
RISKS: Other consumers of the old rule are possible beyond the ones listed (rag Verifier.scala:664 and its tests; sbt stopped after the first rag failure). The old "weakest of all claims" now fails core validation for any response with removed claims.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: rag-engineer (test-engineer only if a Q15 assertion fails after rag's change; none failed in this run)
BLOCKED-ON EVIDENCE: modules/rag/src/main/scala/org/scholarchain/rag/Verifier.scala:664 computes weakest of all claims. It must use `VerificationStatus.weakestKept(claims.map(_.status))`. modules/rag/src/test/scala/org/scholarchain/rag/RuntimeSpec.scala:122 fails now. Old-rule expectations at RuntimeSpec.scala:114 (UNSUPPORTED) and :137 (CONFLICTING) probably need H14 meaning once the computation changes.
NEXT GATE: rag-engineer applies H14 in the verifier and its tests; the orchestrator then runs `sbt check`.

## Contract changes
- `VerificationStatus.isKept` and `VerificationStatus.weakestKept` added (additive; Scala 3 and 2.12 safe). Consumers: rag, services, tests/**.
- `AnswerResponse` validator rule changed (semantic, no wire change; schemaVersion unchanged). Consumers: rag (computation), services (any validation of responses), tests/**.

## Stable ID formulas
Unchanged.

## Configuration keys
None changed.
