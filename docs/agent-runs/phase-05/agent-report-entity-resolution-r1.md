STATUS: COMPLETE
OWNER: entity-resolution-engineer
WORK ORDER: ScholarChain phase-05 Part B repair-01, wave R1 (items 1 to 4: P5-20 findings 1 and 2, P5-21, P5-22 finding 7)
FILES CREATED:
- modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/R1ExactGroupCheckSpec.scala
- modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/R1RunIdSpec.scala
- modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/R1CliGuardsSpec.scala
- modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/R1LeakageV2Spec.scala
- modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/R1ReportNotesSpec.scala
- logs under modules/entity-resolution/target/: r1-1-{red,green}.log, r1-2-{red,green}.log, r1-3-cli-{red,green}.log, r1-3-leak-{red,green}.log, r1-3-report-{red,green}.log, r1-3-leak-plant-real-source.log, r1-module-test.log, r1-sbt-check.log
FILES MODIFIED (all under modules/entity-resolution/):
- src/main/scala/.../evaluation/Evaluation.scala
- src/main/scala/.../evaluation/Corrections.scala (LlmReport)
- src/main/scala/.../resolve/Resolver.scala
- src/main/scala/.../cli/Main.scala
- src/main/scala/.../clustering/Clusterer.scala (comment only)
- src/test/scala/.../LeakageSpec.scala (LeakageCheck regex and the label-path test)
- src/test/scala/.../EvaluationSpec.scala (expectations moved to the P5-20 semantics)
- README.md
COMMANDS RUN: sbt "entityResolution/testOnly ..." (each R1 spec, red and green), sbt entityResolution/scalafmt, Test/scalafmt and entityResolution/test, sbt check (final), sha256sum, grep, git status. Two stray `python3` no-op prints early on wrote nothing.
TEST RESULTS: final `sbt check` exit 0 (log modules/entity-resolution/target/r1-sbt-check.log), run after my last source change. core 175 (Scala 3, and 175 on 2.12), entityResolution 212, entityResolutionKeys 57, hadoop 201, integrationTests 191, all passed. The first `sbt check` attempt was killed by my own `timeout 598` and was rerun without it. The tests/** suite (191) passes unchanged, so no BLOCKED-ON test-engineer.
VALIDATION RESULTS: sha256 confirmed after the last change.
- cache adjudications-v2.jsonl: eed227cdca3d...ab8de
- labels-v2.csv: 907f36095e7f...a918
- er-policy-v1.json: f2b956887fed...1ba84
- er-policy-v2.json: f11ef1e93a73...edd4
No edit to gold/, adjudications/, policy files, thresholds, weights, prompt, Scorer or Decider. No resolve or evaluate run on tier-main. No API call, key not read. Nothing committed. The planted `labels-v2` in Clusterer.scala was removed (grep for PLANT is empty).
ASSUMPTIONS:
- `--max` above the configured bound is clamped, not refused. The clamp is printed ("clamped to N"). A non-numeric, empty, fractional, overflowing or non-positive `--max` is a Refused (exit 2).
- The `exact_group_check` row is a sibling of `all` and `byPath` inside resolution, resolutionBefore and resolutionAfter for each kind.
- In the `exact_group_check` row the recall is cluster-level, labelled "recall (cluster-level, not candidate pairs)" in the md.
- `entries` in summary.json is the cache's distinct key count.
- false-positives.csv and false-negatives.csv still list all judged pairs, including those with no decision record. The md and JSON add the counts without a record (`falsePositivesWithoutDecisionRecord`, `falseNegativesWithoutDecisionRecord`). Say if you want those lists split.
- `Resolver.run` also refuses a missing `adjudications` file (Left, nothing written), and `Evaluation.run` also refuses a non-empty out (Left). The CLI throws Refused first, which gives exit 2.
RISKS:
- Evaluation numbers change as intended. The "all", per-path and candidate-pair rows drop the unrecorded pairs. EvaluationSpec expectations were updated to match: researcher all 12 to 11, precision and recall 5/7 to 4/6, exact_id 3 to 2.
- The run ID of any `resolve` with `--adjudications` changes. Existing b3 outputs keep their old IDs and are superseded. The run ID without a cache is unchanged: deriveRunId has the same hash input, and a test pins it to the pre-change function.
- `--max` default now equals the core value. domain-engineer's 300 was already in place (ConfigSpec pins 300). My tests set `SCHOLARCHAIN_ER_MAX_ADJUDICATIONS=5` and do not depend on 300.
- The deferred P5-22 items are untouched: planBand, resource scan, findings 9 and 11 to 17.
- The sbt check log is mine. The orchestrator still writes logs/part-b-repair-01-validation.log in R3.
MANUAL ACTION REQUIRED: none. Wave R2 can start. Its `resolve` needs no `--run-id`. README B3 now uses `--out modules/entity-resolution/target/resolve-b3d/er-policy-v2`. The evaluate `--out` must be new or empty.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: wave R2 (resolve then evaluate on run-a3, with the b3d acceptance checks), then R3 (sbt check log and code-reviewer re-review).

## Per item: test, red log, green log

Every red run failed by assertion, not by a compile error. My first R1RunIdSpec had a missing import, which I fixed before the red runs.

1. P5-20 finding 1, `exact_group_check`.
   - Test: R1ExactGroupCheckSpec (4 tests). It uses a fixture with 5 recorded and 5 unrecorded labeled pairs, over both kinds.
     - It checks the row's matrix and Wilson n.
     - It checks that "all", per-path and recall count recorded pairs only.
     - It checks that work precision stays undefined (n=0, null).
     - It checks the before/after split, the md row and `recallStatement`.
   - Red: r1-1-red.log (4 of 4 failed). Green: r1-1-green.log (4 of 4 passed).
   - Also changed: EvaluationSpec's three expectations, which encoded the old counting.
   - Implementation:
     - `Evaluation.inScope` splits the pairs: "all" and each path hold recorded pairs only, and `exact_group_check` holds the unrecorded ones.
     - It applies to JSON, md, before and after, and the sensitivity table and the rejected split (both use recorded pairs only).
     - `RecallStatement` names the decision record and the `exact_group_check` row.
     - The md has a separate `exact_group_check` table with its own recall label.

2. P5-20 finding 2, run ID and provenance.
   - Test: R1RunIdSpec (6 tests, through `Main.run resolve`).
     - With and without a cache give different run IDs.
     - Two caches give different IDs, and the same cache gives the same ID.
     - Without a cache the ID is reproducible and equals `deriveRunId(chain, ...)`.
     - summary.json fields: `adjudicationCache` has used, path, sha256 (verified against the file) and entries (1); `chainInputs` lists the j01 to j07 dirs. With no cache it says `{used:false}`.
     - An explicit `--run-id` still works.
   - Red: r1-2-red.log (4 of 6 failed, 2 passed as expected). Green: r1-2-green.log (6 of 6).
   - Implementation:
     - `deriveRunId(chain, pv, prompt, adjudications = None)` adds `adjudications-sha256:<hex>` to the hash input only when a cache is given.
     - Main and Resolver both pass the cache.
     - README B3 no longer pins `--run-id`, and says an explicit ID must name the cache.

3. P5-21 (3 spec files).
   - Finding 4 (`--max`), finding 5 (missing `--adjudications`) and finding 10 (`evaluate` refuses non-empty `--out`).
     - Test: R1CliGuardsSpec (6 tests), covering the clamp and its message, the bad `--max` forms, the missing cache refused with no output, evaluate's second run refused with the first results byte-identical, and an empty `--out` accepted.
     - Red: r1-3-cli-red.log (4 of 6 failed). The bad-`--max` test failed on the NumberFormatException, as the review found. Green: r1-3-cli-green.log (6 of 6).
   - Finding 3 (module part), leakage.
     - Test: R1LeakageV2Spec (3 tests: planted `labels-v2`, `labels-v3` and `labels-v10` found, `labels-vX` and `labels` not found, real sources clean).
     - LeakageCheck now forbids `labels-v[0-9]+`. The "labels path appears only in evaluation/cli/queue" test uses the same regex.
     - Red: r1-3-leak-red.log (2 of 3 failed). Green: r1-3-leak-green.log (3 of 3).
     - Real-source plant: a `// labels-v2 PLANT` comment in clustering/Clusterer.scala. With the new check, 3 tests failed (R1LeakageV2Spec real sources, and LeakageSpec's two scans). The log is r1-3-leak-plant-real-source.log. The plant was then removed.
   - Findings 6 and 8, reports.
     - Test: R1ReportNotesSpec (4 tests).
     - llm-path.json has `appliedBySharedKey` next to the cache entries, and its definition says "answers applied ≥ calls".
     - evaluation.md shows "(N by shared key)" and the rule line.
     - The md has the one-line blocking-recall note, and evaluation.json has `blockingRecallNote`.
     - Red: r1-3-report-red.log (4 of 4 failed). Green: r1-3-report-green.log (4 of 4).
   - README: updated for the `--max` clamp, the missing-cache refusal, the evaluate refusal, "answers applied ≥ calls", the blocking-recall note and the leakage regex.

4. P5-22 finding 7.
   - One comment fixed in clustering/Clusterer.scala, `canonical` scaladoc (Edit). It no longer says "never shared" and describes the work fallback case. No behaviour change, no test. The `sbt check` log covers it.

## Policy
Policy versions are unchanged: er-policy-v1 and er-policy-v2 files, thresholds and weights untouched. The v2 thresholds are the existing 0.90 and 0.40, not changed. Prompt prompt-v1 and model claude-haiku-5-5 are unchanged. Both policy sha256 values are listed under VALIDATION RESULTS.

## Evaluation
Not run on tier-main (wave R2). The only metric observations are from the synthetic test fixtures, in the Evaluation test results above. After this change, `evaluate` reports per kind:
- the `all` and per-path rows count only pairs with a decision record;
- the `exact_group_check` row holds the unrecorded pairs;
- the undefined-metric rules are unchanged.

## Representative errors
- Finding 1's skew is shown by the EvaluationSpec fixture. Researcher "all" went from 12 pairs, precision 5/7, to 11 pairs, precision 4/6. The one pair that moved, x01, is an exact-group check.
- Run-ID collision, before the change: the red log r1-2-red.log shows the same run ID with and without a cache.
- Unsafe `--max`, before the change: `NumberFormatException` for "abc" (r1-3-cli-red.log).
