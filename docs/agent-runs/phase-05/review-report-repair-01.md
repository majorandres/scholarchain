STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 05 Part B repair-01, wave R3. Read-only re-review of the repair diffs (core and entity-resolution), of findings 1, 2, 3 (module part), 4, 5, 6, 8 and 10, of finding 7 (comment only), of the deferred P5-22 items, of E11 and E13, and of the R2 acceptance claim.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). I used only Read, Grep and Glob.
TEST RESULTS: These are reported, not observed.
- R1 reports: `sbt check` exit 0. Results were core 175 (Scala 3 and 2.12), entityResolution 212, entityResolutionKeys 57, hadoop 201 and integrationTests 191.
- I read the archived red logs for r1-1, r1-2, r1-3-cli, r1-3-leak and r1-3-report. Every red run fails by assertion or intercept, not by a compile error. The counts are 4/4, 4/6, 4/6, 2/3 and 4/4.
- The R3 validation log `logs/part-b-repair-01-validation.log` was not read. Its result is unverified here.
VALIDATION RESULTS:
- Every finding below was re-read against the cited lines.
- I cannot compute sha256 values. The values I quote come from:
  - the reports;
  - the SHA256SUMS files;
  - the `adjudicationCache.sha256` field in b3-results-final/summary.json, which the code computed at run time and which equals eed227cd…ab8de.
ASSUMPTIONS:
- The snapshot patches are complete for modules/core and modules/entity-resolution.
- b3-results/ is the b3c output. Its SHA256SUMS lists b3c-resolve.log and b3c-evaluate.log.
- The policy and label sha256 values (v1 f2b95688…1ba84, v2 f11ef1e9…edd4, labels-v2 907f3609…a918) are as reported in R1 and R2. None of those files appears in either repair patch.
RISKS: The residual issues in run-ID provenance (findings N1 and N2) are MINOR. They do not change any Phase 5 number.
MANUAL ACTION REQUIRED: The human decides on N1: accept it as a known limit, or route a fix.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human gate for Part B, after the orchestrator confirms that `logs/part-b-repair-01-validation.log` exited 0.

VERDICT: APPROVE

Findings 1 and 2 (MAJOR) are fixed as P5-20 specifies. The P5-21 items are fixed, each with a test that the archived red logs show failing on the pre-repair code. No CRITICAL or MAJOR finding remains. The new findings are MINOR or NIT.

NEW FINDINGS (ranked; no BLOCKER and no MAJOR)

| # | Severity | File:line | Failing input or scenario | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| N1 | MINOR | modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/cli/Main.scala:122-124; R1RunIdSpec.scala:273-276 | `resolve --run-id sc-run:v1:6b315e…c7f5 --adjudications …/adjudications-v2.jsonl` is still accepted. An explicit `--run-id` skips the cache hash entirely, and the test "an explicit --run-id still works" encodes that. | P5-20 says "a run with a cache must not share a run ID with one without it". This holds only on the derived path. The README asks that an explicit ID "name the cache", but nothing enforces it. On this path the MatchDecision and EntityAssignment provenance, which Phase 6 consumes, still cannot tell an adjudicated run from an unadjudicated one. summary.json does now record the cache, which lowers the impact. A3, A4 and A5 all used this explicit form with the Hadoop chain's run ID. | entity-resolution-engineer (fix: refuse `--run-id` together with `--adjudications` unless it equals the derived ID); human (or accept as a known limit) | Read Main.resolve, Resolver.doRun:148-149 and the README at lines 111-116. |
| N2 | MINOR | R1RunIdSpec.scala:68-75; agent-report-entity-resolution-r1.md:37 | Suppose `deriveRunId` were changed to append e.g. `adjudications-sha256:none` when no cache is given. All six R1RunIdSpec tests would still pass: with and without a cache still differ, and no-cache runs are still reproducible and equal `deriveRunId(chain, …)`. The test compares the CLI with the same post-change function. It does not compare with a literal value or with the pre-change hash input. The r1-2 red log shows the test also passed before the change. | The R1 report's claim that "a test pins it to the pre-change function" is not supported. Today the no-cache formula is unchanged: I read the hash list, which is `names ++ Nil`. A regression, though, would silently change every derived no-cache run ID. The A5 ID itself came from an explicit `--run-id`, so it is unaffected either way. | entity-resolution-engineer (pin a literal expected ID for the fixture chain, or recompute `Hashing.hashedId` over the explicit pre-change list) | Read the spec, Resolver.scala:49-61 and r1-2-red.log (Failed 4, Passed 2). |
| N3 | NIT | resolve/Resolver.scala:56, :88-89, :165; Main.scala:124 | The cache file is hashed when the run ID is derived (Main), loaded again for the applier, then hashed and loaded again in `cacheInfo` at the end of the run. Nothing checks that these agree. If something appends to the cache mid-run (say an `adjudicate` process writing to the same file), the run ID, the applied answers and the summary sha256 can disagree, and no error is raised. | It is unlikely, but the provenance can be inconsistent with no error. | entity-resolution-engineer (read the bytes once, hash once, and assert equality at the end) | Read. |
| N4 | NIT | cli/Main.scala:201-204 | `evaluate --adjudications typo.jsonl` is dropped by `.filter(Files.exists(_))`. This is pre-existing, not introduced by the repair, and is the same class as finding 5. It is recorded as `"present": false` in llm-path.json, so it is not silent. | The CLI is inconsistent with the fail-closed rule that P5-21 applies to `resolve`. | entity-resolution-engineer | Read. |
| N5 | NIT | evaluation/Evaluation.scala:346-348 | `blockingRecallOnSilverPairs.definition` still calls the share "a lower bound". The new `blockingRecallNote` says it is "not informative by construction". | These are two wordings in one JSON. The note is present as P5-21 requires. | entity-resolution-engineer | Read b3-results-final/evaluation.json:2251-2259. |

FINDINGS BY OWNER
entity-resolution-engineer: N1, N2, N3, N4, N5
human: N1 (decision)

ANSWERS TO THE WORK-ORDER CHECKS

1. Repaired findings.
   - Finding 1: fixed.
     - `Evaluation.inScope` (Evaluation.scala:89-93) defines the scopes. `all` and each path take `decisionFound` pairs only. `exact_group_check` takes the rest.
     - The scopes are used in the json (:423-429), the md tables (:449-470), `kindJson` before and after (:581-594), and the Wilson before/after table, which now also has an `exact_group_check` block with its own recall label (:632-655).
     - `RecallStatement` (:76-81) names the decision record and the row.
     - The FP and FN lists still hold every judged pair. Counts of pairs without a record were added (:735-736, :743-749).
     - R1ExactGroupCheckSpec fails on the old code (r1-1-red 4/4). It checks the matrix, the n, the "all" and per-path exclusion, work precision null, the after rows and the md.
     - b3-results-final/evaluation.md shows `exact_group_check` with researcher 9 and work 25, which is 34 in all. evaluation.json shows `pairsWithoutDecisionRecord` 34.
     - Researcher `all` has 159 pairs: precision 1.000 [0.912, 1.000] n=40, recall 0.444 [0.346, 0.547] n=90. Work `all` has 96 pairs, precision undefined (n=0), recall 0.000 n=1.
     - The totals reconcile: 159+9=168 and 96+25=121, which gives 289. FN 51 = 50 + 1, all recorded. Both FPs are exact-group checks.
   - Finding 2: fixed.
     - `deriveRunId` appends `adjudications-sha256:<hex>` only when a cache is given (Resolver.scala:49-61). With no cache the hash input is unchanged, but no test pins that (N2).
     - Main derives the run ID after refusing a missing file (Main.scala:117-124).
     - summary.json now carries:
       - `adjudicationCache`: used, path, sha256 and entries;
       - `used: false` when no cache is given;
       - `chainInputs` for j01, j02 and j04 to j07.
     - These fields are written at Resolver.scala:81-104 and :547-550.
     - The README B3 command no longer pins `--run-id` (README diff :9-20).
     - b3-results-final/summary.json has runId f0c9d0c8…0364, cache sha256 eed227cd…ab8de, 270 entries and the run-a3 chain directories. Residual issue: N1.
   - Finding 4: fixed.
     - `effectiveMax` (Main.scala:269-283) does a safe `toIntOption`, refuses a value of 0 or less, and clamps to the configured bound, printing a message when it clamps.
     - The core default is 300 (scholarchain-defaults.conf:39), and ConfigSpec:326 pins it. fullEnv does not set the env override, so the pin is real.
     - Red: NumberFormatException for "abc", and "of at most 50".
   - Finding 5: fixed in both places: Main.scala:117-120 (Refused, exit 2) and Resolver.run:120-122 (Left). The applier no longer filters on existence (:164). The red test shows the old code ran successfully without the cache.
   - Finding 10: fixed.
     - The check is in Main.scala:378 and in `Evaluation.run`:374.
     - The test runs twice and shows the first results byte-identical after the refusal. An empty or missing `--out` is accepted.
   - Finding 3 (module part): fixed.
     - LeakageCheck forbids `labels-v[0-9]+` (LeakageSpec.scala:18), and the path test uses the same regex (:243).
     - R1LeakageV2Spec plants v2 and v3, which failed red, and v10. `labels-vX` is not flagged.
     - A plant in the real Clusterer source was caught (r1-3-leak-plant-real-source.log), and the plant is gone: no non-allowed package mentions gold, labels-vN or evaluation.
   - Finding 6: fixed.
     - `appliedBySharedKey` is counted from the `llm_shared_key_from:` reason. Applier.scala:56 emits that reason, and Applier is unchanged.
     - The rule "answers applied ≥ calls" appears in llm-path.json `definition`, in the md (:702-704) and in the README.
     - Final numbers: researcher 241 with 1 shared, work 60 with 30 shared, so 301 with 31 shared. This matches the counters accept 3 + reject 79 + abstain 218 + invalid 1.
   - Finding 8: fixed. `BlockingRecallNote` is in the md and in the JSON. Small wording residue: N5.
2. Finding 7. Only the Clusterer.scala scaladoc changed (patch :152-165). The `canonical` code is unchanged, and the new comment is accurate.
3. Deferred P5-22 items are unchanged.
   - `planBand` and `dryRunHits` are still in `cli` (Main.scala:220, :254).
   - tests/** has no change in the repair, and ErLabelLeakageSpec still does not scan resources (grep for resources, .json and prompt finds nothing).
   - No hadoop file changed (finding 9).
   - The Applier counters are unchanged (11). The `lookup` UNRESOLVED-vs-CONFLICT handling is unchanged (Evaluation.scala:250-256, finding 12).
   - The Cache index still uses the stored key (Cache.scala:74-77, finding 13).
   - The core diff touches only the conf and ConfigSpec, so the HandoffRecords scaladoc is unchanged (14).
   - invalid-input lines still carry no provenance (Resolver.scala:153-156, finding 15).
   - JsonLines is not in the diff (16).
   - The two_orcids residue (17) is untouched, and the b3c and R2 summaries carry identical cluster numbers.
4. Changed files. The repair patches touch only these files:
   - core: scholarchain-defaults.conf and ConfigSpec;
   - entity-resolution: README, Main, Clusterer (comment), Corrections (LlmReport), Evaluation, Resolver, EvaluationSpec, LeakageSpec and five new R1 specs.
   - No policy, prompt, schema, Scorer, Decider, gold, label or cache file is changed.
   - Ownership: each path is in its author's area (domain-engineer for core, entity-resolution-engineer for the rest).
   - The regenerated whole-phase lists contain no constitutional file.
5. E13 and E11 hold.
   - E13: there is no new label path outside evaluation, queue and cli. Resolver gains only AdjudicationCache and file hashing.
   - E11: Client.scala is unchanged. The repair adds no print of the environment or the key. The new tests use `--dry-run`, which builds no client, or FakeClient.
6. R2 acceptance is supported by the archived files.
   - I read b3-results-final/summary.json and b3-results/summary.json (b3c) line by line. Lines 1-186 are identical except `runId` (line 4). The final file adds only `adjudicationCache` and `chainInputs`, at lines 187-212.
   - The two SHA256SUMS files list identical hashes for both threshold CSVs, false-positives.csv, false-negatives.csv and labels-v2-corrected.csv. This is consistent with only the reporting changing.
7. Changes introduced by the repair.
   - The EvaluationSpec expectation changes (12 to 11 pairs, 5/7 to 4/6, exact_id 3 to 2) are the intended semantic change, not a weakened test.
   - The `assertNotEquals` on work moved from precision to coverage, because the two precisions are now both 2/3.
   - Otherwise only N1 to N5.

PER-FINDING STATUS (findings 1 to 17 of review-report.md)

| # | Status |
|---|---|
| 1 | Fixed (P5-20) |
| 2 | Fixed (P5-20); residual N1 and N2 (MINOR) |
| 3 | Module part fixed (P5-21); rest deferred per P5-22 |
| 4 | Fixed (P5-21) |
| 5 | Fixed (P5-21) |
| 6 | Fixed (P5-21) |
| 7 | Comment fixed; behaviour deferred per P5-22 |
| 8 | Fixed (P5-21); NIT N5 |
| 9 | Deferred per P5-22 |
| 10 | Fixed (P5-21) |
| 11 | Deferred per P5-22 |
| 12 | Deferred per P5-22 |
| 13 | Deferred per P5-22 |
| 14 | Deferred per P5-22 |
| 15 | Deferred per P5-22 |
| 16 | Deferred per P5-22 |
| 17 | Deferred per P5-22 |

Files relevant to this verdict:
- /home/majorandres/scholarchain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/cli/Main.scala
- /home/majorandres/scholarchain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/resolve/Resolver.scala
- /home/majorandres/scholarchain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/evaluation/Evaluation.scala
- /home/majorandres/scholarchain/modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/R1RunIdSpec.scala
- /home/majorandres/scholarchain/docs/agent-runs/phase-05/b3-results-final/summary.json
- /home/majorandres/scholarchain/docs/agent-runs/phase-05/b3-results-final/evaluation.md
