STATUS: COMPLETE
OWNER: entity-resolution-engineer
WORK ORDER: phase-05 Part B, wave 2b. Fix `resolve` so it applies an adjudication cache entry by key, whichever candidate the entry was first written for (defect found in B3).

FILES CREATED:
- None. Two logs were written under the target directory (see below).

FILES MODIFIED:
- /home/majorandres/scholarchain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/adjudication/Applier.scala
- /home/majorandres/scholarchain/modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/adjudication/AdjudicationSpec.scala (one new test; scalafmt reformatted it)
- /home/majorandres/scholarchain/modules/entity-resolution/README.md (the Cache bullet around line 304)

LOGS:
- Red run: /home/majorandres/scholarchain/modules/entity-resolution/target/shared-key-red.log
- Green run: /home/majorandres/scholarchain/modules/entity-resolution/target/shared-key-green.log
- `sbt check`: /home/majorandres/scholarchain/modules/entity-resolution/target/shared-key-check.log

COMMANDS RUN:
- `sbt entityResolution/testOnly ...AdjudicationSpec` with the old lookup restored: red.
- `sbt entityResolution/scalafmt entityResolution/Test/scalafmt` and the same `testOnly` with the fix: green.
- `sbt -J-Xmx8g check`.
- `sha256sum` on the cache, the labels and both policy files.
- No `resolve` or `evaluate` was run. No API call was made, and `ANTHROPIC_API_KEY` was not read.

TEST RESULTS:
- Red, old lookup `cache.forCandidate(c.candidateId).find(_.key == k)`: AdjudicationSpec ran 32 tests and 1 failed.
  - The failing test is "two candidates with the same canonical input both get the one entry written for the first".
  - It failed by assertion at `assertEquals(second.map(_.outcome), Some(MatchOutcome.Accepted))`, obtained None.
- Green with the fix: 32 of 32 passed.
- `sbt check` passed. The per-project totals in the log are 175, 201 and 191 passed with 0 failed, and the log ends with "Test marker updated after 9 passing test tasks" and `[success]`. That includes the integrationTests project and test-engineer's ErAdjudicationSpec, which I did not edit.

VALIDATION RESULTS:
- sha256 values after my last edit:
  - cache `adjudications-v2.jsonl` is eed227cd…ab8de, as expected.
  - `gold/labels-v2.csv` is 907f3609…a918, as expected.
  - `er-policy-v1.json` is f2b95688…1ba84, as expected.
  - `er-policy-v2.json` is f11ef1e9…edd4, as expected.
- The policy files are at `src/main/resources/policy/`.
- I did not touch `gold/`, `adjudications/`, the policy files, thresholds, weights or the prompt. I did not edit `tests/**` or any core record.

The fix, in `CacheApplier.apply`:
- It recomputes the candidate's key and looks it up with `cache.get(key)`.
- On a hit it applies the entry. If the entry's `candidateId` differs from this candidate's, it also counts `adjudication.applied_by_shared_key` and appends the reason `llm_shared_key_from:<first candidate ID>`.
  - `Adjudicated.reasons` is already a `List[String]`, so no core change was needed.
- On a miss it counts `adjudication.stale_cache_entry` only when `forCandidate(candidateId)` is non-empty. Otherwise it returns None with no count.
- Memory is unchanged. `AdjudicationCache` already had a key-to-entry map, so no new structure was added.

Why the stale rule keeps its meaning:
- ErAdjudicationSpec asserts stale = 1 for a forged key, a changed model, prompt version or policy version, and a changed canonical input. In each case the candidate ID has an entry but no entry matches the recomputed key, so the counter still fires.
- The matching case still asserts 0.
- The module test that checks stale with a changed model also stays at 1.

ASSUMPTIONS:
- I read "applied from an entry first written for a different candidate" as an entry whose `candidateId` differs from the current candidate's. The cache keeps one entry per key, so that is the first writer.
- The reason string `llm_shared_key_from:<id>` is acceptable as an extra reason. Existing assertions check reasons with `contains`.

RISKS:
- When `resolve` is rerun on tier-main, the 30 shared-key work pairs should now receive answers. Expect `adjudication.applied_by_shared_key` of about 30 and more decisions marked adjudicated than before. Evaluation numbers will change as a result. That is the intended effect.
- Two candidates sharing a key now share one model answer. This is the existing E10 design, because `adjudicate` already treated them as one call.

MANUAL ACTION REQUIRED: A fresh session reruns B3 (`resolve` and `evaluate` on tier-main).

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: rerun B3 in a fresh session, then code review.

Policy: unchanged. Policy versions are er-policy-v1 and er-policy-v2, the prompt is prompt-v1 and the model is claude-haiku-5-5. No threshold or weight was changed.
Evaluation: not run. `resolve` and `evaluate` were not run on tier-main, per the work order.
Representative errors: the original defect. In B2, 300 selected candidates mapped to 270 keys, and the 30 work pairs ("Front Matter." PVLDB 2024) that were cache hits in `adjudicate` got no answer in `resolve`. The new test reproduces that case with two candidates of identical canonical input and one cache entry.
