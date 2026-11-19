STATUS: COMPLETE
OWNER: entity-resolution-engineer
WORK ORDER: Phase 05, Part A repair, wave 1 (A4): P5-6 measurement, then policy er-policy-v2 (P5-4 to P5-8), queue-v2 generator, README
FILES CREATED:
- /home/majorandres/scholarchain/modules/entity-resolution/src/main/resources/policy/er-policy-v2.json
- /home/majorandres/scholarchain/modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/PolicyV2Spec.scala (18 tests)
- /home/majorandres/scholarchain/modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/SuspectIdentifierSpec.scala (11 tests)
- /home/majorandres/scholarchain/modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/QueueV2Spec.scala (11 tests)
- /home/majorandres/scholarchain/modules/entity-resolution/src/test/scala/org/scholarchain/entityresolution/tools/FamilyKeyReport.scala (read-only helper for the P5-6 measurement; Test scope, writes nothing)
- Scratchpad (not repository): /tmp/claude-1001/-home-majorandres-scholarchain/cadbb237-ae5f-4d67-9b7c-8eb1ca69272a/scratchpad/p56_measure.py, p56_status.py, p56_conflicts.py, and out/top10.tsv, out/top3-members.tsv
FILES MODIFIED (all under /home/majorandres/scholarchain/modules/entity-resolution/):
- src/main/scala/.../policy/Policy.scala: `Rules`, `QueuePolicy.name` and `featuresSeparate`, `PolicyFile.rules`, `Policy.resourceFor`, `ResourceV2`
- .../exact/ExactLinks.scala: `SuspectGuard`, suspect groups, `loadChain`, `guardFor`
- .../clustering/Clusterer.scala: P5-5 flag
- .../resolve/Decider.scala: v2 decision order
- .../resolve/Resolver.scala: suspect group decisions, counters, summary blocks
- .../queue/ReviewQueue.scala: v2 layout and strata
- .../evaluation/Evaluation.scala: features file, entity_kind, `rejected` split
- .../cli/Main.scala: policy file chosen by configured version, v2 default paths, `--features`
- .../config/ErSettings.scala: `maxFamilyNameKeysPerIdGroup`, wired to the core key (it was already in core)
- src/test/.../LeakageSpec.scala: P5-8 labeler-file check
- README.md
- scalafmt reformatted the new and edited files.
Unchanged: er-policy-v1.json (sha256 f2b95688...1ba84, the pinned test still passes), gold/review-queue-v1.*, and the v1 outputs. No label file, no adjudication cache, and no gold/review-queue-v2.* exist. I did not run `resolve`, `queue`, `adjudicate` or `evaluate` on tier-main.

COMMANDS RUN:
- python3 -I on the three scratchpad scripts (read-only on run-a3)
- sbt "entityResolution/Test/runMain ...FamilyKeyReport <tsv>"
- sbt entityResolution/compile
- sbt entityResolution/test (three times)
- sbt entityResolution/scalafmt entityResolution/Test/scalafmt
- sbt check
- sha256sum on the two policy files
- zcat|grep to count v1 conflict reasons, using literal paths
Two Bash calls were refused by the guard; neither wrote anything. One was a `set` false positive inside a grep pattern. The other was a relative glob. I reran both without the trigger.

TEST RESULTS:
- Final `sbt check` exit code 0 (log: /tmp/claude-1001/-home-majorandres-scholarchain/cadbb237-ae5f-4d67-9b7c-8eb1ca69272a/scratchpad/check.log). Observed totals, all with 0 failures and 0 errors: 158 (the entityResolution total), 57 (the keys total), 173, 132, 201. I did not map every total to its project.
- Before the final `sbt check`, one run of `sbt entityResolution/test` had 1 failure in SuspectIdentifierSpec. It was my test defect: a singleton's canonical ID is its own ORCID, so two members compared equal. I fixed it, and `sbt check` is green after that.
- New tests: PolicyV2Spec, SuspectIdentifierSpec and QueueV2Spec, plus 3 new LeakageSpec tests.
- How each behaviour test fails without the change: the tests use the new API and the v2 file, which did not exist before, so they could not compile. Each rule test also runs the same input with the v1 rules and asserts the old result (CONFLICT, `two_openalex_author_ids`, accepted on path 1, v1 queue layout). Turning a v2 rule off therefore fails the test. I did not revert source to show a red run.

VALIDATION RESULTS: the policy v2 file loads, validates, and is pinned by SHA-256. The leakage test now also fails on a feature column or an f1.* value in a labeler-facing queue file of version 2 or later. A planted file proves it catches both. The real gold directory passes, because the v1 files are exempt and no v2 file exists yet.

ASSUMPTIONS:
1. Only the two namespaces named in P5-4 are rejected as `id_differs`. A differing OpenAlex author ID or dblp homepage on a candidate is scored, and the clustering cannot-links still apply. The v1 run has only `id_conflict:orcid` (2,304,742) and `id_conflict:doi` (183), so this changes nothing on that data.
2. v2 decision order is: complete exact group (ACCEPTED), conflict group (CONFLICT), different IDs (REJECTED), suspect group (UNRESOLVED), path 2, path 3. A pair inside a conflict group stays CONFLICT even when its ORCIDs differ, as P5-4 says. The 2,304,742 count in P5-4 came from v1, where the ID check ran first, so the v2 REJECTED count may be lower by the number of pairs that sit inside a conflict group.
3. P5-5 is implemented by dropping the researcher OpenAlex-author cannot-link. `same_source_work` already blocks two OpenAlex author IDs inside one work, because each author ID is its own mention. Work cannot-links are untouched.
4. The `rules` flags and queue name live in the policy file, all false or v1-valued in v1. The v1 policy still runs the v1 behaviour from the same code.
5. Queue v2 uses a single `work.scored` stratum for the 74 scored work pairs. The work half totals 124 pairs, and the researcher half totals 170.
6. The policy file is chosen by the configured policy version (`policy/<version>.json`). `resolve` still fails closed on a mismatch.

RISKS:
- Core's committed `entityResolution.policyVersion` is still `er-policy-v1`. Wave 2 must set `SCHOLARCHAIN_ER_POLICY_VERSION=er-policy-v2`, or domain-engineer must change the core default (core scholarchain.conf).
- P5-6 finding, see "P5-6 measurements": all 739 J04 ORCID conflict groups conflict on `openalex` only. That is OpenAlex splitting one person, which P5-5 says is not a conflict. P5-4 as written keeps those members as CONFLICT, so their pairs stay CONFLICT. That is the J04 definition (hadoop-engineer). A human decision on it is needed.
- Memory: the guard parses names for every complete ORCID or OpenAlex-author group. Expect `-J-Xmx8g`, as for v1.
- Queue v2 is the first place raw identifiers, which are visible by decision, can hint at the answer. This is by P5-8.

MANUAL ACTION REQUIRED: the human decision on the J04 OpenAlex-only ORCID conflict groups (above). Orchestrator: the wave 2 `resolve` and `queue` need the policy-version environment variable.
BLOCKED-ON OWNER: none. The core key was in place, and I wired it.
BLOCKED-ON EVIDENCE: none.
NEXT GATE: wave 2 (`resolve` v2 on run-a3, then `queue` v2), after the orchestrator's check of this wave.

## P5-6 measurements
Chain: modules/hadoop/target/tier-main-chain/run-a3. There are 888,493 mentions, 459,445 of them with an ORCID, and 11,984,945 candidates. "Candidates" means J06 candidates where either endpoint mention carries the ORCID.

Top 10 ORCIDs by candidate count. Every one is a J04 conflict group (exact-conflicts, conflictNamespaces = openalex), not a complete group:

| ORCID | Candidates |
|---|---|
| 0000-0002-3491-5968 | 43,039 |
| 0000-0002-3094-7735 | 42,287 |
| 0000-0001-5451-7230 | 39,822 |
| 0000-0001-6343-1455 | 34,562 |
| 0000-0003-4800-832X | 33,305 |
| 0000-0001-6956-5550 | 31,677 |
| 0000-0002-0181-8379 | 27,596 |
| 0000-0003-4029-3322 | 27,454 |
| 0000-0003-0530-2123 | 23,277 |
| 0000-0002-4805-0926 | 21,661 |

Top three:

| ORCID | Member mentions | Distinct family-name keys | Distinct OpenAlex author IDs | J04 group |
|---|---|---|---|---|
| 0000-0002-3491-5968 | 298 | 1 (`yu`, x298) | 2 | conflict group (299 members; dblp homepage `dblp:homepages/y/PhilipSYu`) |
| 0000-0002-3094-7735 | 141 | 1 (`wang`, x141) | 2 | conflict group (142 members) |
| 0000-0001-5451-7230 | 124 | 1 (`chen`, x124) | 3 | conflict group (126 members) |

Family-name keys come from `Names.parse(...).familyKey` in entityResolutionKeys (dblp suffix ignored), via the FamilyKeyReport helper.

What this means:
- The heavy ORCIDs are single-family-name, common-surname people split across 2 or 3 OpenAlex author IDs. They are not mixed-up ORCID groups. The guard (more than 2 family keys, complete groups only) does not touch any of the top 10.
- J04 `exact-conflicts` has 739 ORCID groups (all conflicting on openalex) and 990 `dblpname` groups (all conflicting on orcid).
- v1 clustering demoted 3,143 edges for `two_openalex_author_ids`, which P5-5 now lets through.
- The guard's actual group and member counts need the v2 run, which is wave 2. Checked population: 92,098 complete ORCID groups plus the complete OpenAlex-author groups (the v1 `exact.complete.groups.openalex` counter of 57,740 includes work groups). `summary.json` now reports checked groups, suspect groups and members, the rate, and an `above1Percent` flag.

How the guard interacts with candidates (also in the README):
- A candidate between two members of one suspect group is UNRESOLVED on path `exact_id`, with reason `suspect_identifier:<key>`, and is not scored. Under v1 it was ACCEPTED.
- A candidate between a member and an outsider is decided on its own evidence (scored).
- P5-4 wins over the guard: different ORCIDs on the pair give REJECTED `id_differs:orcid`, even inside a suspect OpenAlex-author group.
- A pair inside a J04 conflict group stays CONFLICT. The ORCID groups are checked only when they are complete.
- Member pairs that are not candidates get UNRESOLVED group decisions (all pairs up to 8 members, otherwise a star). Assignments carry the reason `suspect_identifier:<key>`, and a suspect group gives no must-link edge.

## Policy v2
- Policy file: modules/entity-resolution/src/main/resources/policy/er-policy-v2.json, sha256 `d9b2a5584d5cd71cdff73d2afc1ca0dcde956915d2df8c7c0b0eec514e910561`, pinned by PolicyV2Spec.
- v1 file sha256 `f2b956887feddba50d1648d5de9d497e01aebe8667964cc0bbea00b337a1ba84`, unchanged.
- Weights and formula are v1's: bias -4.0 (researcher) and -7.0 (work), same terms. Thresholds 0.90 accept and 0.40 reject, feature version f1, prompt `prompt-v1`, model `claude-haiku-5-5`.
- New reasons:
  - `id_differs:orcid` and `id_differs:doi` (REJECTED, path `exact_id`, no score)
  - `suspect_identifier:<key>` (UNRESOLVED, with `group_member_count:n` on group decisions)
- New counters: `id_differs.<kind>.<ns>`, `conflicts.<kind>.<reason>`, `exact.guard.checked_groups`, `exact.suspect.groups.<ns>`, `exact.suspect.members.<ns>`, `unresolved.suspect_identifier_members.<ns>`.
- New summary blocks: `suspectIdentifier` and `conflictsByKindReason`.
- Existing path, kind and outcome counts already keep exact-path REJECTED apart from scored REJECTED. `evaluate` adds `resolution.<kind>.rejected.{exactPath,scored}` with label splits.
- Seed: `er-queue-v2/seed-1`. Hash is SHA-256 of `seed|stratum|candidateId`, smallest first, and rows are shuffled by hash.
- Strata quotas, 294 pairs:
  - Researcher 170: `researcher.path2` 20, `path3_accept` 30, `path3_reject` 30, `path3_unresolved` 60, `negatives.researcher` 10, `id_differs.researcher` 10, `exact.researcher` 10.
  - Work 124: `work.scored` 74 (every scored pair, rescored under v2), `exact_doi.work` 25 (a DBLP work against its OpenAlex or Crossref copy, from complete `doi:` groups, one pair per group, hash-sampled), `id_differs.work` 25 (hash-sampled).
- Queue files, written only in wave 2:
  - `gold/review-queue-v2.csv`: raw fields plus an `entity_kind` column, no score, path, outcome, stratum or feature column.
  - `gold/review-queue-v2.md`: no feature text.
  - `gold/review-queue-v2.strata.json`: counts only.
  - `gold/review-queue-v2-features.csv`: `candidateId,entity_kind,features` JSON, every f1.* feature including the id_* flags. Only `evaluate` reads it, through `--features`, which by default points at the file next to the queue.
- CLI defaults under v2: `queue` writes gold/review-queue-v2.csv, `evaluate` reads gold/labels-v2.csv and gold/review-queue-v2.csv. The CLI refuses to overwrite and refuses any file name containing `label`.
- Guard limit: `entityResolution.maxFamilyNameKeysPerIdGroup`, read from core (default 2, minimum 1, env `SCHOLARCHAIN_ER_MAX_FAMILY_NAME_KEYS_PER_ID_GROUP`). Tests pass it explicitly as well.

## Evaluation
Not run. No labels exist, and none may be created in this wave. `evaluate` is ready to report researcher and work separately, by match path, with exact-path REJECTED split from scored REJECTED.

## Representative errors
None to report, since there are no labels. The only failure seen was the SuspectIdentifierSpec defect described under TEST RESULTS. Open question for the human: the 739 OpenAlex-only ORCID conflict groups in J04 (they hold most of the heavy-candidate ORCIDs), because P5-4 keeps their members as CONFLICT while P5-5 treats OpenAlex splits as legitimate.
