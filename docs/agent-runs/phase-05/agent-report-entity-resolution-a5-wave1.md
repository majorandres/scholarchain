STATUS: COMPLETE
OWNER: entity-resolution-engineer
WORK ORDER: Phase 05, Part A repair 02, wave 1 (A5): P5-10 (OpenAlex-only conflict groups are complete under er-policy-v2), P5-14 red-green log, README (P5-10, P5-11, queue v2 regeneration note). Also the orchestrator's follow-up: fix v1-dependent tests after core's default became er-policy-v2.

FILES CREATED:
- /home/majorandres/scholarchain/modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/OpenAlexOnlyConflictSpec.scala (5 tests)
- /home/majorandres/scholarchain/modules/entity-resolution/target/a5-red-green.log (red run, then green run; written by shell redirect into target/)

FILES MODIFIED (all by Write or Edit; scalafmt also ran inside `sbt check`):
- /home/majorandres/scholarchain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/policy/Policy.scala (new flag `Rules.openAlexOnlyConflictIsComplete`, default false)
- /home/majorandres/scholarchain/modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/exact/ExactLinks.scala (`load` takes `openAlexOnlyConflictIsComplete`; `loadChain` passes the policy flag; new `ExactLinks.isOpenAlexOnlyConflict`)
- /home/majorandres/scholarchain/modules/entity-resolution/src/main/resources/policy/er-policy-v2.json (flag added to `rules`)
- /home/majorandres/scholarchain/modules/entity-resolution/README.md
- Tests: PolicyV2Spec.scala (new sha256, `Rules(true,true,true,true)`, explicit v1 settings in 2 places), PolicySpec.scala, QueueSpec.scala, ResolveSpec.scala, SuspectIdentifierSpec.scala, QueueV2Spec.scala (each now builds its v1 settings with `SCHOLARCHAIN_ER_POLICY_VERSION=er-policy-v1`).

COMMANDS RUN:
- sbt "entityResolution/testOnly org.scholarchain.entityresolution.OpenAlexOnlyConflictSpec" (red run, then green run, both in the log)
- sbt entityResolution/test (30 failures from the core default change; fixed as described below)
- sbt entityResolution/scalafmt entityResolution/Test/scalafmt check (twice: the first one ran 8m17s, the second 7m47s, probably because other agents' sbt runs were running at the same time)
- sha256sum on the two policy files

TEST RESULTS:
- Last `sbt check` (after my last change, finished 2:38:43 PM): [success]. Counts per project: core 174, entityResolution 163, entityResolutionKeys 57, hadoop 201, integrationTests 132, all 0 failed. The first check run, which also succeeded, showed the same counts.
- Before the test fixes, `sbt entityResolution/test` had 30 of 163 failing. Those failures are explained below.

VALIDATION RESULTS: No resolve, queue, adjudicate or evaluate run. No model or network call. gold/, the A4 outputs under target/resolve/, core and hadoop were not touched.

ASSUMPTIONS:
- A truncated group that J04 writes to `exact-conflicts/` with `conflictNamespaces=[openalex]` is not read as complete. It stays CONFLICT, as in A4, so "a truncated group stays truncated" holds. A truncated group in `exact-truncated/` with no conflict namespaces is unchanged.
- An openalex-only group is counted under `exact.complete.*`, the guard counters and the new `exact.openalex_only_conflict.groups` and `.members` counters. It is no longer counted under `exact.conflict.*`.

RISKS:
- P5-11 stop condition: the suspect count with P5-10 is not measured, because no resolve was run on tier-main in this wave. The 1% check has to be made in wave 2, when the queue is regenerated.
- Members of an openalex-only group can differ on OpenAlex author ID only. Under v2, a candidate between two such members is ACCEPTED on path 1. Different ORCIDs are impossible inside such a group, because they share the group's key.
- The A4 outputs under target/resolve/er-policy-v2 are now stale.

MANUAL ACTION REQUIRED: The orchestrator copies target/a5-red-green.log to docs/agent-runs. Wave 2 needs the A4 queue files moved aside before regeneration (documented in the README).

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Wave 2: regenerate the policy v2 resolve output and queue v2, check the suspect rate against the 1% limit (P5-11), and trace the P5-13 counts. Then code review.

## P5-10
- Under v2, a J04 conflict group that is not truncated and whose `conflictNamespaces` are all `openalex` goes through the same path as a complete group in `ExactLinks.load`. That path counts it as complete, applies the P5-6 guard, and then gives it must-links, or makes it suspect (UNRESOLVED).
- Every other conflict group stays CONFLICT. This includes `orcid` alone, `openalex` plus `orcid`, `dblpname`, and any truncated group.
- v1 is unchanged, because the flag is absent from er-policy-v1.json and defaults to false.
- Tests in OpenAlexOnlyConflictSpec:
  - An orcid group clashing only on openalex gives an ACCEPTED pair on path `exact_id`. Both members get the same canonical ID, a cluster size of 2, and match path ExactId. The counter `exact.openalex_only_conflict.groups` is 2.
  - An openalex-only group with three family names is UNRESOLVED with `suspect_identifier:<orcid>`. This shows the guard applies.
  - Groups clashing on orcid (alone, or with openalex) and on dblpname stay CONFLICT (`exact_group_conflict:`).
  - A truncated group, or a group with other conflict namespaces, is not "openalex-only".
  - v1 still gives CONFLICT for the openalex-only group.
- Tests fixed for the core default change (P5-12): the 30 failures all came from `ErSettings.fromEnv(Map.empty)`, which now selects er-policy-v2. Those tests relied on that default being v1. The failing tests were in PolicySpec (1), ResolveSpec (about 18), QueueSpec (8), SuspectIdentifierSpec (3), QueueV2Spec (1) and PolicyV2Spec (3). Each one now sets `SCHOLARCHAIN_ER_POLICY_VERSION=er-policy-v1` where it means v1. PolicyV2Spec also got the new `Rules` arity and the new sha256.

## Red-green (P5-14)
- Command: `sbt "entityResolution/testOnly org.scholarchain.entityresolution.OpenAlexOnlyConflictSpec"`. Log: /home/majorandres/scholarchain/modules/entity-resolution/target/a5-red-green.log.
- The test compiled against the A4 code (it only uses `Resolver.run` and the policy file) and failed by assertion. This was the second red attempt. The first attempt failed on two defects in my own test: a helper `.get` on a missing "candidate:" reason, and v1 settings built from the core default. I fixed those before the red run in the log.
- Red run: Total 4, Failed 2, Passed 2. The failing assertion is at OpenAlexOnlyConflictSpec.scala:110: `assertEquals(d.outcome, MatchOutcome.Accepted)`, with `Conflict()` obtained and `Accepted()` expected. The second failing test, the guard test, was at line 126.
- Green run, after the change: `Passed: Total 5, Failed 0, Errors 0, Passed 5`. One more test, the truncated-group unit test, was added in between.

## Policy file
- er-policy-v2.json sha256 old: d9b2a5584d5cd71cdff73d2afc1ca0dcde956915d2df8c7c0b0eec514e910561
- er-policy-v2.json sha256 new: f11ef1e93a73d020a20429fbe30c00b3156e6da2151b651c3b5c737ef2b0edd4 (pinned in PolicyV2Spec)
- er-policy-v1.json sha256: f2b956887feddba50d1648d5de9d497e01aebe8667964cc0bbea00b337a1ba84 (byte-identical, unchanged)
- Name and version stay `er-policy-v2`. Only the flag was added to `rules`. Weights, formula and thresholds (0.90 / 0.40) are unchanged.

## Policy
er-policy-v2, feature version f1, thresholds accept 0.90 and reject 0.40. Rules: idDiffersRejects, openAlexCannotLinkWithinWorkOnly, suspectIdentifierGuard and openAlexOnlyConflictIsComplete, all true. Guard limit is `maxFamilyNameKeysPerIdGroup` = 2 (unchanged). Prompt prompt-v1, model claude-haiku-5-5 (unchanged).

## Evaluation
Not run. This wave forbids resolve, queue, adjudicate and evaluate on tier-main, and no label file exists. Unit-test results are above.

## Representative errors
- None from evaluation, since it was not run.
- Known limit documented in the README (P5-11): the guard's family-name key depends on name order. "Van Linh Ngo" and "P M Prathap" give 3 keys, so their members stay UNRESOLVED. Threshold and key derivation are unchanged.
- No deviation: no source, test, resource or README file was written through the shell. The only shell write was the log under target/.
