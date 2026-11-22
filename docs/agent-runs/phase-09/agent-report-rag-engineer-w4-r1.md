STATUS: BLOCKED-ON (test-engineer; two tests under tests/adversarial now assert the old reason codes. All rag work is done. `sbt check` ends red only on those two tests.)
OWNER: rag-engineer
WORK ORDER: Phase 9, wave 4 repair round 1 (review findings 1 to 4, 7 to 12). Not done by order: findings 5, 6, 13 to 15 and the endpoint rule of finding 4.

FILES CREATED:
- modules/rag/src/test/scala/org/scholarchain/rag/RepairW4R1Spec.scala (25 tests)

FILES MODIFIED (all under modules/rag/**; nothing under prompts/, modules/entity-resolution/ or tests/):
- modules/rag/src/main/scala/org/scholarchain/rag/Verifier.scala
- modules/rag/src/main/scala/org/scholarchain/rag/Resolver.scala
- modules/rag/src/main/scala/org/scholarchain/rag/Runtime.scala
- modules/rag/src/main/scala/org/scholarchain/rag/Audit.scala
- modules/rag/src/main/scala/org/scholarchain/rag/Facts.scala
- modules/rag/src/main/scala/org/scholarchain/rag/Synthesis.scala
- modules/rag/src/main/scala/org/scholarchain/rag/Planner.scala
- modules/rag/src/main/scala/org/scholarchain/rag/SemanticContext.scala
- modules/rag/README.md
- modules/rag/src/test/scala/org/scholarchain/rag/VerifierSpec.scala (label wording of the model-notes test)
- modules/rag/src/test/scala/org/scholarchain/rag/RuntimeSpec.scala (all-removed abstention now keeps its claims)
- modules/rag/src/test/scala/org/scholarchain/rag/ClaimFormsRuntimeSpec.scala (reason `core-validation-failed`)

COMMANDS RUN (observed):
- sbt `rag/testOnly` of RepairW4R1Spec, VerifierSpec and RuntimeSpec, with temporary reverts of each fix. Red logs: modules/rag/target/p9-w4-r1-red.log and p9-w4-r1-red2.log.
- sbt `rag/scalafmt` and `rag/Test/scalafmt`. Logs: p9-w4-r1-fmt.log, p9-w4-r1-fmt2.log and p9-w4-r1-fmt3.log.
- sbt `rag/test`. Logs: p9-w4-r1-green.log and p9-w4-r1-green2.log.
- `sbt "rag/runMain org.scholarchain.rag.AskMain replay-benchmark --in modules/rag/src/test/resources/benchmark/recording-v1.jsonl"`. Log: p9-w4-r1-replay.log. It uses the recording only, with no model call.
- Final `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt rag/scalafmt rag/Test/scalafmt check` (log: modules/rag/target/p9-w4-r1-check.log).
- sha256sum of the recording and of every file under prompts/. `grep` for leftover markers. `git status`.
- Edits only through Write and Edit.

PROCESS DEVIATION: I started a second `sbt check` while an earlier one was still running, so two sbt processes ran together for about 14 minutes (about 12:49 to 1:03). They shared one log file, so that log was overwritten. No source was edited meanwhile, except one test-only edit made before the second start. Both runs failed on the same two tests. I then waited until no sbt process was left, made the last edit, and ran the one clean `check` described below.

TEST RESULTS:
- The final check ended `[error]` after 826 s (completed 01:20:11). The marker was not updated.
- Totals per project from the log, in order of appearance: 212, 57, 238, 306 (1 ignored), 353 (rag, 0 failures), 377, integrationTests 272 of 274 passed (2 failed), 201.
- rag specs: RepairW4R1Spec 25/25, VerifierSpec 27, VerifierFormsSpec 19, RuntimeSpec 28, ResolverSpec 13, ResolverMentionSpec 11.
- The only failures are the two tests/ tests under BLOCKED-ON below.
- Graph layer: reference claims VERIFIED 100.0 % (168/168).

VALIDATION RESULTS:
- Replay in `sbt check`: the model layer ran, `replay refused: 0`.
- Replay figures, old and then new:

| Figure | Old | New |
|---|---|---|
| Planner operation | 94.2 % (49/52) | 94.2 % (49/52) |
| Resolution and abstention | 94.2 % (49/52) | 94.2 % (49/52) |
| Claims VERIFIED | 91.4 % (222/243) | 90.1 % (219/243) |

- Claims VERIFIED fell by 3 claims. New rejections that were VERIFIED before:
  - 2 IDENTITY claims, `figure-not-in-evidence`, in b36. Their text carries a bare "R10"/"R12", which is a figure beside an ID.
  - 1 PATH_HOP claim, `metric-label-differs`.
  - I did not read the claim text of these three. The `core-validation-failed` DESCRIPTIVE claim was already UNSUPPORTED before.
- Recording sha256 before and after: 94a30fde95dabede43519b36cae6c207899df2419c50daeac0f775f26e143a39, identical. I did not move, change or delete it.
- Prompts: sha256 of all 8 files under prompts/ (runtime/*, schemas/*) taken before my first edit and after the last. `diff` shows them identical. No file under prompts/ changed, and no model request changed.
- No RED-MUTATION marker is left in modules/rag/src. No background process is left.

CHANGES PER FINDING, with the red evidence (red runs with all fixes temporarily reverted: 23 of 79 failed in red.log, 22 of 24 in red2.log; the two RepairW4R1Spec tests that passed in red2 were the no-regression test and the byte-identical test of finding 10):

1. Finding 1: Verifier.scala:255 `numbersOf`, :292 `textFigures`, :302 `figuresOk`.
   - Allowed figures come only from JSON numbers of the cited facts, the decimal string `value`, the typed `value` and `window`, and the figures of configured window labels. IDs, hashes, pointers, titles and names contribute nothing.
   - Window bounds are not used. "all" has the bounds 1 and 9999, so using them let "1 paper" through; I found this in my first green run.
   - I added one rule that was not in the order. An identifier quoted in the claim text (`dblp:`, `orcid:`, `openalex:`, `doi:`, `sc-…:`) and a name or title quoted from a cited fact are read as names, not figures. Without it, 28 IDENTITY claims and 12 COMMUNITY claims were wrongly rejected in the replay (claims VERIFIED fell to 72.0 %). A figure beside the ID still counts.
   - Tests: RepairW4R1Spec "finding 1: a figure that appears only inside an ID" (b09 "wrote 1 paper" gives UNSUPPORTED `figure-not-in-evidence`; "wrote 2 papers, from 2023 to 2024" is VERIFIED). "a digit that appears only inside an ID" ("work number 01", "W01 and W03"). "an ID quoted in the text is a name" (an extra test). Red: b09 case failed 80/80 `Obtained Verified`.
2. Finding 2, in the orchestrator's form: Verifier.scala:720 `ModelNotesLabel`, :780 `hasFigure`, :812 (limitations filter); Audit.scala:100 and Runtime.scala:417.
   - The label is "Model notes (not verified against the evidence): ".
   - A limitation with a digit or a number word is dropped. The word list is zero to twenty, the tens, hundred, thousand, million, dozen, first to tenth, once, twice, half, whole words, any case.
   - The audit gets `limitations.kept` and `limitations.dropped`. The deterministic notes are unchanged. The count note for dropped limitations is unchanged.
   - Tests: the r4 phrase "…only five direct coauthor edges…" is dropped. "someone/bone/tone" are not figures. A digit-free limitation appears only under the label. "All claims above are verified." and a newline-forged "Note:" appear only after the label. The audit records kept and dropped. All red: the label and number-word tests failed.
3. Finding 3: Resolver.scala:181 (incomplete set), :257 `narrow` (skipped hints), Runtime.scala:249 and :271 (notes).
   - One resolved researcher on an incomplete page is not chosen. The answer abstains AMBIGUOUS_RESEARCHER with "more than N" and lists the real researchers it saw.
   - If it saw only one real researcher, core requires two candidates, so it abstains INSUFFICIENT_EVIDENCE with the same sentence. That is one case where the order's "AMBIGUOUS_RESEARCHER" cannot be used.
   - A topic, institution or coauthor hint whose narrowing read came back full is skipped. A limits note says so, in the ambiguity message and in the answer text.
     - Topic: `findTopics` full, or `researchersWithTopic` at MaxLimit.
     - Institution: a profile's affiliations at `maxResults`.
     - Coauthor: the name page above `maxCandidates`, or `strongestCoauthors` at MaxLimit.
   - The note no longer calls unresolved real researchers "author mentions". It says, for example, "2 unresolved researcher record(s) and 3 unresolved author mention(s) with the name …". The mention-only text is unchanged.
   - Tests (RepairW4R1Spec), each red: "one resolved researcher on an incomplete page is not chosen", "…behind a full re-read of mention vertices is not chosen" (both the AMBIGUOUS case and the single-candidate INSUFFICIENT case), a topic hint, a coauthor hint and an institution hint each with a full read, and the limits note.
4. Finding 4, reason code only: Verifier.scala:910 (`Verdict(v.status, CoreValidationFailed)`), `AssembledAnswer.verdicts`, Runtime.scala:416.
   - The fallback now gives the verdict the reason `core-validation-failed`. The verdict's status stays the verifier's. The core claim and the audit `status` stay UNSUPPORTED.
   - The audit and `RuntimeResult.claims` use the effective verdicts.
   - Tests: the `sc-mention` hop endpoint at assembler level and in the audit record. Red.
5. Finding 7: Verifier.scala:679 `absentMetric` uses `worst` over all subjects.
   - Test: [R05, R03] and [R03, R05], window 2023, gives CONFLICTING `metric-present-in-evidence`. I used R03 and the b29 plus b10 bundles, because b29 has no R01 metric in 2023. Red.
6. Finding 8: Verifier.scala:452 (TEAM_SIZE without `workId` must equal the largest cited `teamSize`), :241 `metricLabelDiffers`, `ClaimMetricNames.canonical` at :112 and `namedIn` at :117, new code `metric-label-differs`.
   - Tests: b06, "largest team had 2 authors" is CONFLICTING and 3 is VERIFIED; with a `workId` the named work decides. The text "P_r", "weightedDegree" or "topic work count" with `metricName` C_r gives UNSUPPORTED `metric-label-differs`. The right name, no name, or both names pass. Red.
   - The check is conservative: it fires only when the text names a metric and none of the names it uses is the claim's own.
7. Finding 9: Runtime.scala:421 and :462, `abstention(...)` takes the claims.
   - The core validator accepts an abstaining response with claims, so there was no block. `answerStatus` stays None (H14), and the response ID is recomputed.
   - Test: RepairW4R1Spec "finding 9" and the edited RuntimeSpec test "when no claim can be verified…". Red.
8. Finding 10: Facts.scala:63 `Facts.neutralize`, tailrec, repeats until a fixed point. Used in Facts.clean, Synthesis.scala:53, Planner.scala:346 and SemanticContext.scala:197.
   - Inputs with no run of three `<` or `>` are returned unchanged. Runs of three and four give the same output as before. Single `<` and `>` are untouched.
   - The replay still refuses nothing.
   - Tests: runs of 3 to 10 leave no `<<<` or `>>>`; byte-identical inputs; the planner message and the synthesis message each keep exactly one genuine block opener when the question contains `<<<<<EVIDENCE…` or `<<<<<QUESTION`. Red.
9. Finding 11: Resolver.scala:364, `Some(c.researcherId).filter(Ids.isOrcid).orElse(ext.find(Ids.isOrcid))`.
   - Test: candidate `orcid:0000-0002-5979-578X` carries it. Red.
10. Finding 12: modules/rag/README.md. It now covers the v2 prompt and schema with the planner on v1, the three-tier resolver and its guards, the H14 rule, the model notes, the figure rules, and a "Known limits" section. The limits list H11 (b37, b38, b44), findings 5 and 6, the "Dacheng Tao" split, the `sc-mention` hop-endpoint question, and text not checked.

ASSUMPTIONS:
- Findings 1 and 2 were allowed to move the verdict figures, and they did.
- For the "named metric" check I took aliases, wire names and stems as word tokens, and an alias as one to four words.
- The `ModelNotesLabel` wording is mine, following the order's example.
- The extra rule (quoted IDs and names are not figures) is my addition to keep legitimate answers. It does not weaken the b09 case, but the orchestrator and reviewer should confirm it.

RISKS:
- Quoted names: a claim that quotes a cited string with digits verbatim (for example a title) hides those digits from the figure check. A figure placed beside it is still checked.
- Metric aliases: the alias "rank" or "hops" in the text of a claim with another `metricName` could cause a false `metric-label-differs`. Only one such rejection appears on the recording.
- A 1-candidate incomplete page gives INSUFFICIENT_EVIDENCE instead of AMBIGUOUS_RESEARCHER (explained under finding 3).

MANUAL ACTION REQUIRED: none from the human for rag. The orchestrator routes the two tests below to test-engineer, then reruns `sbt check`.

BLOCKED-ON OWNER: test-engineer

BLOCKED-ON EVIDENCE: tests/adversarial/Q15ModelOutputSpec.scala asserts the old typed reason for claims that now fall back to `core-validation-failed`, as finding 4 requires. Log: modules/rag/target/p9-w4-r1-check.log.
- Test "Q15.3 [Q8] a changed number is CONFLICTING and the claim leaves the text", assertion at lines 123 to 126: `r.claims.drop(1).forall(_._2.reason == "value-differs")`.
  - It fails for the claim with value "three", whose `value` is not a valid core value. Reasons obtained: `List(value-equals-record, value-differs, value-differs, value-differs, core-validation-failed, …)`.
  - The status assertion at line 122 passes, because the verdict status is kept.
- Test "Q15.3 [Q8] another window than the evidence's is CONFLICTING, an unknown window UNSUPPORTED", line 143: `assertEquals(r.claims.map(_._2.reason).drop(2), List("unknown-window", "unknown-window"))`.
  - Obtained `List("core-validation-failed", "core-validation-failed")`. A claim with an unconfigured window cannot be a valid core claim, so it falls back.
  - Fix for test-engineer: expect `core-validation-failed` for these claims.
- If the orchestrator wants these two reasons kept as they were, that is a change to the finding 4 order. I did not narrow it myself.

NEXT GATE: test-engineer updates the two assertions above and the Q15 cases for findings 1 and 2. `sbt check` must then pass, with the replay run and `replay refused: 0`. Then the re-review of the changed rag code.

Prompt and schema versions: planner `query-planner@1` (prompts/runtime/query-planner.v1.md) and `query-plan@1` (prompts/schemas/query-plan.v1.schema.json); synthesis `answer-synthesis@2` (prompts/runtime/answer-synthesis.v2.md) and `answer@2` (prompts/schemas/answer.v2.schema.json); `evidence-bundle@1`. All unchanged; the sha256 values were identical before and after.

Allowed plan operations: unchanged, the closed enum of 11: RESEARCHER_RANKING, MAX_TEAM_SIZE, DIRECT_COAUTHORS, SHORTEST_PATH, COMPONENT_LOOKUP, COMMUNITY_COMPARISON, BRIDGE_RANKING, TEMPORAL_COMPARISON, TOPIC_FILTER, INSTITUTION_FILTER, SEMANTIC_EXPLANATION. The query templates are unchanged.

Benchmark results (observed in the final check log): the graph layer's reference claims were VERIFIED 100.0 % (168/168). Model-layer replay: planner 94.2 % (49/52), resolution and abstention 94.2 % (49/52), claims VERIFIED 90.1 % (219/243), replay refused 0. Old figures: 94.2 %, 94.2 %, 91.4 % (222/243).
