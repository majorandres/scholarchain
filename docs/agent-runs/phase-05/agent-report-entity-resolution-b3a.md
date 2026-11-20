STATUS: COMPLETE
OWNER: entity-resolution-engineer
WORK ORDER: phase-05 Part B, wave 2a (canonicalId fix P5-18, P5-17 corrections, intervals and LLM-path report in `evaluate`, README). Code only; `resolve` and `evaluate` were not run on tier-main.

Resume checks (orchestrator message):
1. The temporary old-rule edit is reverted. In `/home/majorandres/scholarchain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/clustering/Clusterer.scala`, line 134 is `claims(d).find(id => !shared(id)).getOrElse {` (the fixed rule) and line 125 is `claims(d).headOption.exists(shared)` (the `displaced` check). I checked these with grep, then `sbt check` passed on this state.
2. `pgrep -af sbt` showed only the pgrep's own shell, no stray sbt or java process. After the final `sbt check`, `pgrep -a java` printed nothing. I killed nothing.

FILES CREATED:
- /home/majorandres/scholarchain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/evaluation/Corrections.scala (`Correction`, `Corrections`, `Wilson`, `LlmReport`)
- /home/majorandres/scholarchain/modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/CanonicalIdSpec.scala (7 tests)
- /home/majorandres/scholarchain/modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/EvaluateCorrectionsSpec.scala (10 tests)
- Logs under /home/majorandres/scholarchain/modules/entity-resolution/target/: b2a-red.log, b2a-red2.log, b2a-green.log, b2a-t2.log, b2a-check.log

FILES MODIFIED:
- .../entityresolution/clustering/Clusterer.scala
- .../entityresolution/resolve/Resolver.scala
- .../entityresolution/evaluation/Evaluation.scala
- .../entityresolution/cli/Main.scala
- /home/majorandres/scholarchain/modules/entity-resolution/README.md
- No edit to anything under `gold/`, `adjudications/`, the policy files, thresholds, weights or the prompt. No core change.

COMMANDS RUN:
- `sbt "entityResolution/testOnly *CanonicalIdSpec"`, three times: red, green, red again with the old rule temporarily restored for one run.
- `sbt entityResolution/compile`.
- `sbt "entityResolution/testOnly *EvaluateCorrectionsSpec *EvaluationSpec *EvaluateV2Spec *CanonicalIdSpec"`.
- `sbt entityResolution/scalafmt entityResolution/Test/scalafmt`, which reformatted 2 sources.
- `sbt check`.
- `sha256sum` on `gold/labels-v2.csv`, `adjudications/adjudications-v2.jsonl` and the two policy files.
- `grep`, `pgrep`, `ls`.
- One command was blocked by the K2 `set` false positive (a grep pattern containing `set`). I reran it without that grep.

TEST RESULTS:
- `CanonicalIdSpec`: 7 tests.
- Red run on the current code (first red log): 2 of 4 tests failed by `ComparisonFailException`, because the colliding canonicalIds were shared. The first fixture had a defect, since mention o3 had an invalid DOI-shaped work ID and was dropped, so I fixed that.
- Red run 2 (final fixture, old rule restored through Edit): 3 of 7 failed by assertion. The output listed `doi:10.1000/shared`, `dblp:conf/c/Key`, the homepage, `openalex:A77` and the ORCID as shared canonicalIds. I then reverted the old rule.
- Green run: 7 of 7 passed.
- The four-suite run (`CanonicalIdSpec`, `EvaluateCorrectionsSpec`, `EvaluationSpec`, `EvaluateV2Spec`): Total 33, Failed 0.
- `sbt check` ran after the last source change. The log has no `[error]`, and ends with "Test marker updated after 9 passing test tasks". The non-empty test tasks passed with Failed 0, Errors 0 (175, 185, 57, 175, 201, 191). I did not map each count to its project. The entity-resolution module itself now has 185 tests, up from 168.

VALIDATION RESULTS:
- sha256 unchanged: `er-policy-v1.json` f2b95688…1ba84, `er-policy-v2.json` f11ef1e9…edd4, `gold/labels-v2.csv` 907f3609…a918, `adjudications-v2.jsonl` eed227cd…ab8de. No `gold/label-corrections-v2.csv` exists.
- The leakage test (`LeakageSpec`) still passes. All new reads of labels or the corrections file are in `evaluation` and `cli`.

ASSUMPTIONS:
- An explicit `--corrections` path that does not exist is refused (exit 2). Only a missing default file means zero corrections. This is slightly stricter than the order, and the README states it.
- The primary `resolution` key of `evaluation.json` stays the frozen-label (before) result. `resolutionAfter` is the corrected result.
- The small-sample cutoff is n < 30.
- The default cache for the LLM-path report is `adjudications/adjudications-<vN>.jsonl` when it exists. `--adjudications` overrides.

RISKS:
- Pass 1 of the canonicalId rule keeps a map of identifier to first cluster owner for every identifier in the run, plus the set of shared ones, until the assignments are written. Memory on tier-main is untested; run with `-J-Xmx8g`.
- Under the rule a loose singleton that shares an ORCID with a conflicting twin also loses the ORCID as its canonicalId. This is by design and documented in the README.
- A rerun of v1 with this code would change canonicalIds. The v1 outputs on disk are evidence only and are not regenerated.
- The LLM-path report can show the 30 cache hits of P5-19 only as 270 cache entries against 300 selected. B3 must still confirm that the hits were identical inputs within the run.
- B3 will report a number that is not yet known: `canonicalIdCollisions` on tier-main.

MANUAL ACTION REQUIRED: none for this wave. B3 (a fresh session) runs the two commands below.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: B3 in a fresh session, then B4 (`sbt check` and the code-reviewer pass).

## canonicalId rule
- The rule is that two clusters that clustering keeps apart never share a `canonicalId`. It holds for researchers (dblp homepage, ORCID, OpenAlex author ID, hash) and for works (DOI, DBLP key, OpenAlex ID, smallest member work ID).
- Pass 1 in `Resolver` finds every identifier held by two or more clusters, whatever the step. That includes an identifier that is not the first in a cluster's order.
- Each such identifier is taken by none of them. A cluster takes the first identifier of its order that is not shared, else the hashed ID of its smallest member mention (researchers) or its smallest member work ID (works). The fallbacks name one member, so they are never shared.
- A cluster that holds its identifier alone keeps it, so the ID of a merged cluster does not change. The rule is order-independent, so it is deterministic. A second run gave byte-equal assignments in the test.
- Why not a deterministic tie-break that gives the ID to one cluster. It would name one of two entities that clustering refused to merge as "the" holder of the identifier, and a consumer grouping by that ID would still see the loser as related. That is closer to merging a conflict silently. Giving it to nobody is the conservative reading of "conflicts never merge silently". The cost is above under Risks.
- `summary.json` has `canonicalIdCollisions` for each kind: `sharedIdentifiers`, `sharedBySteps` (by namespace), `displacedClusters` and `displacedRecords`. The counters are also in `counters` as `canonical.*`.
- On the test fixture: researchers 3 shared identifiers (orcid 1, dblp 1, openalex 1) and 7 displaced clusters; works 2 shared identifiers and 4 displaced clusters. A merged World fixture shows 0 shared and 0 displaced, so a multi-member cluster is one claimant.
- No core record or ID formula changed. v1 behaviour changes if v1 is rerun, as noted.

## P5-17
- Corrections file: `gold/label-corrections-v2.csv` by default, following the policy version like the labels name. `--corrections` overrides. Columns: `candidateId,old_label,new_label,date,justification`.
- Validation is fail-closed. Exit 2 (`Main.Refused`) and nothing is written for: an unknown candidateId; `old_label` different from the frozen label; a new label outside `match|non-match|unsure`; a date that is not a real `YYYY-MM-DD`; an empty or blank justification; a duplicate candidateId; a no-op correction. A wrong header is also refused. Every problem is listed. `Main` validates before calling `Evaluation.run`, and `run` validates again before it writes anything. Tests cover each case and check that no output directory is created.
- A missing default file means zero corrections, and `evaluation.md` says so and says that after equals before.
- Corrected labels go to `labels-v2-corrected.csv` in the evaluation output directory (below `target/`, never under `gold/`). Columns are `candidateId,label,notes,corrected`. It is written even with zero corrections (all rows `false`). The README states this placement as a choice the human can override.
- Before and after: `evaluation.json` has `resolutionBefore`, `resolutionAfter`, `afterEqualsBefore`, `correctionsApplied` and the list of corrections. `resolution` equals `resolutionBefore`. `evaluation.md` has side-by-side tables per kind and per path for labeled pairs, precision, recall, F1 and coverage. With corrections, `false-positives-corrected.csv` and `false-negatives-corrected.csv` are also written.
- Confidence intervals: 95% Wilson score, for precision, recall among candidate pairs and recall among decided pairs, per kind and per path. Each has `successes`, `n`, `lower`, `upper`, `defined`, `smallSample` and a note. A small-sample note appears when n < 30. With n=0 the interval is undefined (`defined` false, bounds null, "undefined (n=0)" in the md), never NaN.
- Interval tests: 5 of 10 gives about [0.2366, 0.7634]; 0 of 10 gives [0, z²/(n+z²)] = 0.2775 upper; 10 of 10 gives the mirror; 80 of 100 gives about [0.7112, 0.8666]; n=0 and the cutoff are tested.
- Held-out rule: `evaluate` tunes nothing, and the threshold tables stay descriptive. The report and README say a threshold read from them would be "chosen with gold labels" under a new policy version.
- P5-19: `evaluate` writes `llmPath` in `evaluation.json`, `llm-path.json` and an md section. By entity kind it gives answers, abstention rate ((abstain + invalid_response) / answers), abstain reason codes and invalid-response reasons. It does this once for the decisions in the resolve output and once for the cache entries. A null rate means no answers. The `adjudicated` flag meaning (the LLM was asked, not that it decided) is in the README.

## B3 commands (verbatim from the README)
```text
sbt -J-Xmx8g "entityResolution/runMain org.scholarchain.entityresolution.cli.Main resolve --chain-root modules/hadoop/target/tier-main-chain/run-a3 --run-id sc-run:v1:6b315eb376aacb13ef9d2cafc48f90e88ad3509ddb24139ec2c27319caadc7f5 --adjudications modules/entity-resolution/adjudications/adjudications-v2.jsonl --out modules/entity-resolution/target/resolve-b3/er-policy-v2/run=sc-run-v1-6b315eb376aacb13ef9d2cafc48f90e88ad3509ddb24139ec2c27319caadc7f5"
sbt -J-Xmx8g "entityResolution/runMain org.scholarchain.entityresolution.cli.Main evaluate --resolve-out modules/entity-resolution/target/resolve-b3/er-policy-v2/run=sc-run-v1-6b315eb376aacb13ef9d2cafc48f90e88ad3509ddb24139ec2c27319caadc7f5 --chain-root modules/hadoop/target/tier-main-chain/run-a3"
```
The `--out` is distinct from the non-empty A5 output. `evaluate` writes into `<resolve-out>/evaluation/`. The README B2 command now uses `SCHOLARCHAIN_LLM_MAX_TOKENS_PER_RUN=650000`, with the P5-18 rationale.

## Policy
`er-policy-v2` (the core default), unchanged. Accept 0.90 and reject 0.40. Prompt `prompt-v1`, model `claude-haiku-5-5`. Weights and the prompt are unchanged.

## Evaluation
Not run. This wave changes code only, and B3 runs `resolve` and `evaluate` on tier-main. Only synthetic fixtures were used, no real label and no API call.

## Representative errors
None yet. The only defects found were my own fixture mistakes, fixed before the green run. For example, a DOI-shaped work ID without a four-digit prefix made the mention invalid, so it was dropped from the assignments.
