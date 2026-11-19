STATUS: BLOCKED-ON
OWNER: test-engineer
WORK ORDER: phase-05 Part B, wave 1, B1 (cross-module entity-resolution tests, items 1 to 8)
FILES CREATED:
- /home/majorandres/scholarchain/tests/integration/ErFx.scala (shared fixtures: chain writer, resolver runner, counting fake client)
- /home/majorandres/scholarchain/tests/integration/ErConflictNeverMergesSpec.scala (items 1, 7 v1 contrast)
- /home/majorandres/scholarchain/tests/integration/ErPolicyV2RulesSpec.scala (items 7, 8)
- /home/majorandres/scholarchain/tests/integration/ErAdjudicationSpec.scala (items 2, 3, 4)
- /home/majorandres/scholarchain/tests/adversarial/ErLabelLeakageSpec.scala (item 5)
- /home/majorandres/scholarchain/tests/contracts/ErLabelerQueueSpec.scala (item 6)
FILES MODIFIED: none. Nothing under modules/**, gold/ or build files was touched. All files were written with Write or Edit only.
COMMANDS RUN:
- sbt integrationTests/Test/compile (first run failed on 5 errors, all mine; fixed; second run succeeded)
- sbt "integrationTests/testOnly org.scholarchain.tests.ErConflictNeverMergesSpec ... ErLabelerQueueSpec" (iterated: first 24 failures, all test or fixture defects, none in production)
- sbt "integrationTests/testOnly org.scholarchain.tests.Er*" (final: 59 passed, 0 failed)
- sbt check (exit 1, see below)
- sbt integrationTests/test (191 passed, 0 failed)
- One command was blocked by the guard hook (a grep pattern containing "set" was read as K2). It was not retried in that form.
TEST RESULTS:
- New suites, final run, observed: ErConflictNeverMergesSpec 13 passed, ErPolicyV2RulesSpec 12 passed, ErAdjudicationSpec 22 passed, ErLabelLeakageSpec 5 passed, ErLabelerQueueSpec 7 passed. Total 59 passed, 0 failed, 0 skipped.
- `sbt integrationTests/test` (the whole project): Total 191, Failed 0, Errors 0, Passed 191. That includes the earlier hadoop-chain suites. Skips were not itemized in the output.
- `sbt check`: FAILED at Test/scalafmtCheck, before any test ran. The log shows "scalafmt: 6 files must be formatted (/home/majorandres/scholarchain/tests)". The 6 files are exactly my 6 new files. No test failed and no production code is involved. The failing task is `integrationTests / Test / scalafmtCheck`. I did not touch the in-progress paths of domain-engineer or entity-resolution-engineer.
VALIDATION RESULTS: Tests pass. `sbt check` is red only on formatting of the new files, so I could not observe check passing. The PostToolUse formatter did not format on Write, because the scalafmt CLI is not installed (`which scalafmt` printed nothing).
ASSUMPTIONS:
- The helper `ErFx.resolve` fails the test if any fixture record lands in `invalid-input` (an `invalid.*` counter above 0). Early fixtures were silently invalid, for example an OpenAlex mention with workId `openalex:work/...`. That guard now catches fixture mistakes.
- The tests use the real module classes (Resolver, Policy, ErSettings, Adjudicator, AdjudicationCache, CacheApplier through the resolver, ReviewQueue) on small synthetic chains written in the J01 to J07 layout. They need no module test classes.
RISKS: see Residual risk.
MANUAL ACTION REQUIRED: Run the formatter on the six new files, then rerun `sbt check`. Command: `sbt integrationTests/Test/scalafmt` (or `sbt fmt`), then `sbt check`. I did not run it myself, because the role allows only Write and Edit for file changes, and the formatter writes the files through sbt. If the orchestrator authorizes it as a reported deviation, say so and I will run it.
BLOCKED-ON OWNER: human (or orchestrator authorization) for the formatter run. This is not a production defect.
BLOCKED-ON EVIDENCE: /tmp/claude-1001/-home-majorandres-scholarchain/d9dfb318-1ae0-47c9-a6c3-b7323c78db2b/scratchpad/check.log lines 6 to 14: "[warn] scalafmt: .../tests/integration/ErFx.scala isn't formatted properly!" (and the 5 other Er*Spec files), then "[error] (integrationTests / Test / scalafmtCheck) scalafmt: 6 files must be formatted".
NEXT GATE: format the six files, rerun `sbt check`, then the wave-1 gate.

## Counts
- ErConflictNeverMergesSpec: 13 passed, 0 failed, 0 skipped
- ErPolicyV2RulesSpec: 12 passed, 0 failed, 0 skipped
- ErAdjudicationSpec: 22 passed, 0 failed, 0 skipped
- ErLabelLeakageSpec: 5 passed, 0 failed, 0 skipped
- ErLabelerQueueSpec: 7 passed, 0 failed, 0 skipped
- integrationTests, all suites (`sbt integrationTests/test`): 191 passed, 0 failed, 0 errors. Of those, 132 are the earlier suites and 59 are the new ones.
- `sbt check`: not green (formatting, above). Nothing was run after the formatting failure.

## Coverage by requirement
Each group gives the failing variant, meaning the production change that would make it fail. Where cheap, a failing variant is also a test.

1. E6 path 1 and E7 cannot-links (ErConflictNeverMergesSpec, run under both v1 and v2):
   - Pairs tested: a J04 conflict group on an ORCID key, a conflict group on a dblpname key, two dblp homepages, two ORCIDs bridged by a third mention, two work DOIs bridged by a third work, and a v1 identifier clash.
   - Every pair has score-accept features (about 0.99), so only a bypass of the conflict logic could merge it. A control pair with the same features and no conflict is ACCEPTED.
   - Fails if: a conflict group were treated as an exact group, the cluster cannot-links were removed, or a score could override an identifier clash.
2. Abstention (ErAdjudicationSpec): the abstain answer leaves the pair UNRESOLVED (reason `llm:abstain`, no chosenId, singleton clusters). Controls: accept gives ACCEPTED on the llm_adjudicated path, reject gives REJECTED. Fails if abstain were mapped to a decision.
3. E9 invalid answers (ErAdjudicationSpec): 13 cases, each saying "accept", written to the cache by the real Adjudicator and applied by the real Resolver. Each is recorded as ABSTAIN `invalid_response` and stays UNRESOLVED.
   - Cases: not JSON, a fabricated cited field, a hidden identifier feature cited, empty citedFields, no citedFields key, a fabricated reason code, confidence 7, a decision outside the enum, a fabricated `chosenId`, an extra field, an ORCID in a cited field, a refusal, and a `max_tokens` stop.
   - Also checked: the model input carries no identifier, and a cache entry whose key does not match the current input is stale and not applied.
   - Fails if: validation were skipped, a stop reason were ignored, or an unknown field were allowed.
4. E10 (ErAdjudicationSpec):
   - The cache key changes for each of the four parts alone, and the four keys are pairwise distinct.
   - A counting fake client shows a hit makes 0 calls, also after reloading from the file.
   - Each of model ID, prompt version, policy version and canonical input, changed alone, gives exactly 1 new call, then hits.
   - At the resolver, each of the four changes makes the cached accept stale (`adjudication.stale_cache_entry` = 1, pair stays UNRESOLVED).
   - Fails if: any part were left out of the key, or the resolver stopped recomputing the key.
5. E13 (ErLabelLeakageSpec):
   - The module's LeakageSpec cannot be reached from tests/**. This suite has an independent scanner with the same rule, covering every labels-vN name and `Evaluation.run`, which is wider than the module's `labels-v1` pattern.
   - It is clean on the real module sources. It is not blind: the allowed packages do carry the references. It flags 8 plants in a temp copy of the real sources, plus a new planted file, and does not flag a look-alike file or a plant in an allowed package.
   - It also checks that the module's own LeakageSpec exists and plants references (read only).
   - Fails if: a non-evaluation class named the gold path, a labels file or the evaluation package.
6. P5-8 (ErLabelerQueueSpec):
   - A generated v2 queue has no banned column (f1, feature, score, path, outcome, stratum, band, decision, conflict, label) and no f1.* value or id_* flag in the CSV or the markdown.
   - The features are only in the separate features file, which holds the id_* flags, keyed by candidateId.
   - The committed `review-queue-v2.csv` header and `.md` are clean, and the committed features file has the 3 expected columns. Read only, headers and text only. `labels-v2.csv` is never read.
   - Fails if: a feature column or value were put back into the labeler file.
7. P5-4 (ErPolicyV2RulesSpec):
   - Different ORCIDs give REJECTED, path exact_id, reason `id_differs:orcid`, no `score:` reason. They are in `rejected/`, not in `conflict/`, and the mentions stay apart. Different DOIs give `id_differs:doi` likewise.
   - The summary counts show exact_id REJECTED 1 per kind and no probabilistic work entry.
   - OpenAlex-only clashes are scored instead.
   - Failing variants, as tests: v1 gives CONFLICT, and v2 with `rules.idDiffersRejects=false` gives CONFLICT.
8. P5-10 (ErPolicyV2RulesSpec):
   - Pair features put the score in the unresolved band, so ACCEPTED can come only from the exact group.
   - An ORCID group with `conflictNamespaces=[openalex]` gives ACCEPTED on exact_id, one cluster of 2, and `exact.openalex_only_conflict.groups` = 2.
   - The same group spanning 3 family names gives UNRESOLVED `suspect_identifier` (P5-6). With `maxFamilyNameKeysPerIdGroup=5` it is ACCEPTED.
   - Groups clashing on orcid, on openalex plus orcid, or on dblpname give CONFLICT with singleton clusters. A truncated openalex-only group is not accepted.
   - Failing variants, as tests: v1 gives CONFLICT, and v2 with `openAlexOnlyConflictIsComplete=false` gives CONFLICT.

## Exposed defects
None that need a fix. No production defect made a test fail. Three findings for entity-resolution-engineer to judge (no test left failing):
- Observation: two mentions in a CONFLICT pair that carry the same ORCID get the same `canonicalId` in `assignments`, although their cluster size is 1 and path is singleton. A singleton's canonical ID is its own ORCID, by the E7 canonical order. A consumer that groups by `canonicalId` would see them as one entity. My tests assert on cluster size, not canonical ID, for that case. Evidence: first runs of ErConflictNeverMergesSpec ("orcid:0003-0000-0000-0115 is equal to ...").
- Observation: an abstained or invalid cached answer yields a decision with `adjudicated=true` and path llm_adjudicated while the outcome is UNRESOLVED. The README says abstain and invalid stay UNRESOLVED, and they do. If `adjudicated` was meant to mean "decided by the LLM", this is a mismatch. My tests do not assert on that flag.
- Gap: the module's `LeakageCheck` only forbids the literal `labels-v1` (plus `\bgold\b`, the evaluation package and evaluation imports). A class that named `labels-v2` without the word "gold" would pass the module's own test. My tests cover the v2 name, but the module's test could be widened.

## Residual risk
- `sbt check` is not observed green, because of the formatting step above. The wave-1 gate needs it rerun after formatting.
- The leakage tests are lexical. A path built by string concatenation (such as "gol" + "d"), or a reference through reflection, would not be seen. The `LeakageSpec` in the module has the same limit.
- No test covers a real model call, the real Anthropic client or live AWS (none was made, as required). The fixtures are synthetic. Behavior at tier-main scale (memory, J04 group sizes) is untested here.
- The clustering order (which of two bridging edges becomes the demoted CONFLICT) is not asserted. The tests accept either order, so a change in tie-breaking would not be caught.
- `ErFx` calls `Details.load`, `Tables.loadMentions` and `AdjInput.build`, which are public today. If entity-resolution-engineer makes them private, these tests fail to compile.

---

# Follow-up report (after the orchestrator authorized the formatter run)

STATUS: COMPLETE
OWNER: test-engineer
WORK ORDER: phase-05 Part B, wave 1, B1 (cross-module entity-resolution tests, items 1 to 8). This is the follow-up: format the six new files, then rerun `sbt check`.
FILES CREATED (unchanged since the first report):
- /home/majorandres/scholarchain/tests/integration/ErFx.scala
- /home/majorandres/scholarchain/tests/integration/ErConflictNeverMergesSpec.scala
- /home/majorandres/scholarchain/tests/integration/ErPolicyV2RulesSpec.scala
- /home/majorandres/scholarchain/tests/integration/ErAdjudicationSpec.scala
- /home/majorandres/scholarchain/tests/adversarial/ErLabelLeakageSpec.scala
- /home/majorandres/scholarchain/tests/contracts/ErLabelerQueueSpec.scala
FILES MODIFIED: the same six files, reformatted by scalafmt (see the deviation under ASSUMPTIONS). No test logic was changed. Nothing outside tests/** was touched.
COMMANDS RUN:
- `sbt integrationTests/Test/scalafmt`: printed "Reformatted 6 Scala sources".
- `git status --short tests/`
- `sbt check`: finished with the marker update line and exit code 0. Total time 435 s, completed Nov 18, 2026, 12:13:50 AM.
- One earlier command was blocked by the guard because it mentioned the marker file name. It was not retried in that form.
TEST RESULTS:
- `sbt check` passed. The log has no [error], no failed test and no scalafmt warning.
- The `Passed: Total N, Failed 0, Errors 0` lines, in the order sbt printed them:
  - 175 passed, 0 failed
  - 168 passed, 0 failed
  - 57 passed, 0 failed
  - 175 passed, 0 failed
  - 201 passed, 0 failed
  - 191 passed, 0 failed
- Each of those lines is one project's test task. The log does not name the project on each line, so I do not claim which count belongs to which project, except one. 191 is integrationTests, and it matches my earlier `sbt integrationTests/test` run, which included the 59 new Er* tests. The other five I cannot map from the log.
- Ten more test tasks printed "Total 0". These are the AWS-free contract tasks. Skipped counts are not itemized in the output.
- The log says "Test marker updated after 9 passing test tasks". So `markTestRun` updated the marker. I did not touch the marker.
VALIDATION RESULTS:
- `git status --short tests/` shows my six new files as untracked: tests/adversarial/ErLabelLeakageSpec.scala, tests/contracts/ (new directory), tests/integration/ErAdjudicationSpec.scala, ErConflictNeverMergesSpec.scala, ErFx.scala and ErPolicyV2RulesSpec.scala.
- It also shows three earlier files as modified: tests/adversarial/CommonNamesSpec.scala, DuplicateIdentifierSpec.scala and SpilledCollapseSpec.scala. They already showed as modified in the git status snapshot at the start of this session. I did not edit them, and the scoped scalafmt run did not list them among the files it reformatted (6 files, which are my six).
- The old failure (scalafmtCheck on my six files) is gone.
ASSUMPTIONS:
- Reported deviation: a shell-launched write to test files. Command: `sbt integrationTests/Test/scalafmt`, run on the orchestrator's instruction, which named the exact command. It reformatted the six files listed above with the project's `.scalafmt.conf`. It was needed because the scalafmt CLI behind the format hook is not installed. No other project was formatted.
- The analysis from the first report still holds. The tests use only public entry points of the module, and the fixtures are small and synthetic.
RISKS: unchanged from the first report. See Residual risk below.
MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none.
BLOCKED-ON EVIDENCE: none.
NEXT GATE: wave-1 gate. The orchestrator gives the human the B2 command from the entity-resolution README.

## Counts
- New Er* suites: 59 passed, 0 failed (ErConflictNeverMergesSpec 13, ErPolicyV2RulesSpec 12, ErAdjudicationSpec 22, ErLabelLeakageSpec 5, ErLabelerQueueSpec 7). They are inside the integrationTests total of 191 passed, 0 failed, 0 errors.
- `sbt check`: six non-empty test tasks, all with 0 failed and 0 errors, as listed under TEST RESULTS.

## Coverage by requirement
Unchanged from the first report:
- E6 path 1 and E7: a conflict never merges.
- E9: an abstention stays UNRESOLVED, and 13 invalid-response cases are recorded as ABSTAIN `invalid_response`.
- E10: the four-part cache key, and a hit makes no call.
- E13: the leakage scan is clean and shown to fail on planted references.
- P5-4: different ORCIDs or DOIs are REJECTED, unscored.
- P5-8: the labeler CSV has no feature, score, path, outcome or stratum column.
- P5-10 with P5-6.
Each group has a named failing variant (v1, or a flipped policy rule) in the tests.

## Exposed defects
None. The three observations for entity-resolution-engineer from the first report still stand:
- Two mentions in a CONFLICT pair that carry the same ORCID share a `canonicalId`, although their cluster size is 1.
- An abstained or invalid answer has `adjudicated=true` on the llm_adjudicated path while the outcome is UNRESOLVED.
- The module's `LeakageCheck` only forbids the literal `labels-v1`.

## Residual risk
- The leakage scan is lexical. A reference built by string concatenation or reflection would not be seen.
- The fixtures are synthetic. There was no real model call and no tier-main scale test.
- Clustering tie-break order is not asserted.
- The tests depend on `Details.load`, `Tables.loadMentions` and `AdjInput.build` staying public.
