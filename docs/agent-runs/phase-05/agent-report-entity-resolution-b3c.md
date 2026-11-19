STATUS: COMPLETE
OWNER: entity-resolution-engineer
WORK ORDER: Phase 05 Part B, wave 2c. Make `resolve` compute the cache key for every unresolved-band candidate, and trace the 34 labeled pairs that have no decision record. This is the final report.

FILES CREATED:
- /home/majorandres/scholarchain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/resolve/UnresolvedBand.scala
- /home/majorandres/scholarchain/modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/SharedKeyResolveSpec.scala
- Logs in /home/majorandres/scholarchain/modules/entity-resolution/target/: b3c-red.log, b3c-green.log, b3c-fmt.log, b3c-check.log
- A read-only trace script in the scratchpad, outside the repository: /tmp/claude-1001/-home-majorandres-scholarchain/d9dfb318-1ae0-47c9-a6c3-b7323c78db2b/scratchpad/trace34.py

FILES MODIFIED (all under modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/):
- resolve/Resolver.scala
- adjudication/Adjudicator.scala
- adjudication/Applier.scala
- cli/Main.scala

COMMANDS RUN:
- `sbt entityResolution/testOnly ...SharedKeyResolveSpec`: red, then green.
- `sbt entityResolution/scalafmt` and `entityResolution/Test/scalafmt`: exit 0.
- `sbt check`: exit 0.
- sha256sum of the cache, labels and both policy files.
- `python3 -I` on the trace script (reads only).
- No `resolve`, `evaluate` or `adjudicate` run. No API call. The key was not read. Nothing committed.
- One Bash call with a heredoc python edit was blocked by the guard (W4). I did not retry it and redid the edits with Edit.

TEST RESULTS:
- Red, in b3c-red.log: 3 tests, 2 failed by assertion, 1 passed.
  - I made the red run by temporarily putting the old `ids` line back in Resolver.scala, then restored the fix.
  - Failure 1: SharedKeyResolveSpec.scala:116. Candidate B (same canonical input as A, endpoints in no entry) was not rejected.
  - Failure 2: SharedKeyResolveSpec.scala:149. The dry-run hits, as keys, did not equal the keys `resolve` applied.
- Green, in b3c-green.log: 3 of 3 passed.
- `sbt check`: exit 0, 0 `[error]` lines. The log ends "Test marker updated after 9 passing test tasks".
  - entityResolution: 201 tests passed. The other passed totals in the log are 175 and 191; the log does not label which project each belongs to.
  - The `tests/**` integration tests in the log passed. I did not edit `tests/**`.

VALIDATION RESULTS (sha256 after my changes):
- Cache `adjudications-v2.jsonl`: eed227cd…ab8de, unchanged.
- labels-v2.csv: 907f3609…a918, unchanged.
- er-policy-v1.json: f2b95688…1ba84, unchanged.
- er-policy-v2.json: f11ef1e9…edd4, unchanged.
- I did not touch gold/, adjudications/, policy files, thresholds, weights or the prompt.

ASSUMPTIONS:
- "Every candidate adjudicate could have selected" means every unresolved-band candidate. That is the decider's outcome UNRESOLVED with reason `in_unresolved_band` when no cache is applied, selected or not.
- Details for all band endpoints are loaded, as the work order directs, not only for the `--max` selection.

RISKS:
- `resolve` now makes an extra pass over J06 before it builds the applier. It is the same decide loop as `adjudicate`, with no applier.
  - It adds roughly the decide time of the candidate stream. B3 `resolve` took 921 s, and I have not measured the new time.
  - It only runs when a cache file exists.
- Memory is a set of about 95,000 endpoint IDs plus `Details.load` for them, about what the dry run holds. It has not been measured on tier-main, because I may not run it there.
- New counter `adjudication.band_endpoints` appears in summary.json counters. Nothing in `tests/**` or the module tests rejected it. `adjudication.stale_cache_entry` keeps its meaning.
- Unchanged, and not decided by me: the work LLM-path numbers in the B3 rerun will change once `resolve` is re-run (see "Expected effect" below).

MANUAL ACTION REQUIRED: rerun `resolve` and `evaluate` on tier-main to a new `--out` (for example `resolve-b3c/`). Keep `resolve-b3/` and `resolve-b3r/` as evidence.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none

NEXT GATE: B3 rerun (`resolve` and `evaluate`), then B4 (code-reviewer).

## What changed, and how the two paths now share code
- `UnresolvedBand` (new, in resolve/) defines the band once: `isBand(decision)`, `foreach(chain, decider)` and `endpointIds(chain, decider)`.
- `Resolver` builds a decider with no applier and calls `UnresolvedBand.endpointIds`. It loads `Details` for those endpoints, then builds `CacheApplier`. The old line took only the cache's endpoints.
- `Prepared.of(details, candidate)` (new, in Adjudicator.scala) is the one path from a candidate to its model input. It returns None if either endpoint's details or the kind are missing.
  - `CacheApplier.apply` and `Main.planBand` (the `adjudicate` selection) both call it.
  - `Prepared.key(prompt, model, policy)` gives the cache key.
- `Main.planBand(chain, settings, policy, queuePath, max)` and `Main.dryRunHits(items, cache, cfg)` are public and are what `adjudicate` now uses, including `--dry-run`. `adjudicate` also prints `adjudication.details_missing` for selected pairs whose details could not be loaded.
- `CacheApplier` counts `adjudication.details_missing` when a band candidate's details are missing, instead of returning None without a trace. It also keeps `appliedKeys`, which `ResolveResult.appliedKeys` exposes (a defaulted field, so existing callers still compile).

## Tests (SharedKeyResolveSpec)
1. A and B have the same canonical input and A alone has a cache entry. B's endpoints are in no entry.
   - Through `resolve`, B gets A's answer (REJECTED, adjudicated, reason `llm_shared_key_from:<A>`).
   - `applied_by_shared_key` is 1, `details_missing` is 0, and `stale_cache_entry` is 0.
   - A third pair C has another input and stays UNRESOLVED.
2. On the same fixture, the keys that the `adjudicate` dry-run reports as hits equal the keys `resolve` applied. The candidate sets are also equal: {A, B}, with one key.
3. A band candidate whose details are missing is counted in `adjudication.details_missing`, and not as stale.

## Expected effect on tier-main (not observed, because I may not run it)
The B3 rerun report's expected values should now follow: `applied_by_shared_key` 30; work `llm_adjudicated` 60 (reject 43, abstain 17); work `probabilistic` UNRESOLVED 0. This needs the B3 rerun to confirm.

## Trace: the 34 labeled pairs with no decision record (read-only, no defect in the decisions)
- Method: I read the gold labels, the v2 queue and the first B3 output. I looked for each labeled pair's candidateId in accepted/, rejected/, unresolved/ and conflict/, and compared both endpoints' canonicalId in assignments/.
  - Of 289 labeled pairs, 255 have a record: rejected 119, unresolved 85, accepted 40, conflict 11.
  - 34 have none.
- Which pairs they are:
  - 25 work pairs, all labeled `match`. They come from stratum `exact_doi.work` (quota 25, 25 selected).
  - 9 researcher pairs, labeled 7 `match` and 2 `non-match`. They come from stratum `exact.researcher` (quota 10; the tenth is one of the 5 `unsure` labels, which are left out).
  - The 2 non-match rows are the two known false positives: Keqing He and Xiaodong Li, which share an ORCID from one merged OpenAlex profile.
  - The queue CSV has no stratum column. I took the stratum from the code path that makes these pairs, ReviewQueue.scala lines 232 to 270. It writes them from J04 complete exact groups, as one pair per group, and not from J06 candidates.
  - I confirmed by data that all 34 have no record and that both endpoints share one canonicalId in `assignments/`. I did not see the stratum assignment in output.
- Why they have no decision: these pairs are not J06 candidates. J05 collapses the members of a complete exact group, so the pair is never emitted. `resolve` links the members through `ExactLinks` edges, which carry no per-pair `MatchDecision`. It is by design (the same effect as the blocking-recall caveat). They are not blocking negatives.
- How `evaluate` counts them (Evaluation.scala `lookup`, lines 207 to 228): with no record, it checks whether the two endpoints' canonicalId in `assignments/` are equal.
  - Equal gives outcome ACCEPTED on path `exact_id`, with `recorded=false`. All 34 are equal.
  - Not equal would give UNRESOLVED.
  - They enter the confusion matrix, precision, recall, F1 and coverage as exact_id pairs, and `pairsWithoutDecisionRecord` counts them.
  - The researcher exact_id row (precision 0.778, n=9; recall 1.000, n=7) is entirely these 9 pairs. The work exact_id ACCEPTED 25 are entirely these 25. So work "all" precision 1.000 (n=25) and recall among candidate pairs 0.962 (n=26) rest on these synthetic cluster-level pairs, plus the one id_differs-rejected match.
- Finding for B4, not fixed (the work order said report only): the metric name "recall among candidate pairs", and the exact_id precision, include 34 pairs that were never candidates, and evaluation.json does not split recorded from unrecorded pairs.
  - The `recorded` flag already exists per pair, so a split by `recorded` is a small change.
  - This is a reporting caveat, not a wrong merge or a wrong decision. Treat the exact_id numbers as cluster-level checks of J04 groups, not as candidate decisions.
  - Whether to split them is for the human or reviewer to decide.

## Policy
- `er-policy-v2`, feature version `f1`, policy sha256 f11ef1e9…edd4. Accept 0.90 and reject 0.40 are unchanged. Prompt `prompt-v1` and the model are unchanged, and the cache is unchanged. No threshold, weight or prompt change in this wave.

## Evaluation
Not run. The work order forbids `resolve` and `evaluate` on tier-main, and I did not run them. Metrics from the B3 rerun report stand until the next rerun. The unit fixture covers only behavior, not metrics.

## Representative errors
The defect: 12 tier-main candidates ("Front Matter." PVLDB 2024, dblp `ZhangS24a` and `ZhangS24b` against six OpenAlex works) got no cache answer, because their endpoints appear in no cache entry. The new test reproduces this case at fixture scale. Its red failure is the candidate whose own endpoints are in no entry (SharedKeyResolveSpec.scala:116).
