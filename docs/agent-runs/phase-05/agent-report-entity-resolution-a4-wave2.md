STATUS: COMPLETE
OWNER: entity-resolution-engineer
WORK ORDER: Phase 05, Part A repair, wave 2 (A4): run `resolve` (er-policy-v2) and `queue` (v2) on tier-main run-a3, same run ID as v1. No source, test, resource or README change.
FILES CREATED:
- By the CLI, v2 resolve output: /home/majorandres/scholarchain/modules/entity-resolution/target/resolve/er-policy-v2/run=sc-run-v1-6b315eb376aacb13ef9d2cafc48f90e88ad3509ddb24139ec2c27319caadc7f5/ (summary.json, accepted, assignments, conflict, conflict-links, rejected, unresolved, invalid-input, never-compared)
- By the CLI, in /home/majorandres/scholarchain/modules/entity-resolution/gold/: review-queue-v2.csv, review-queue-v2.md, review-queue-v2.strata.json, review-queue-v2-features.csv
- Logs: /home/majorandres/scholarchain/modules/entity-resolution/target/a4-resolve.log, a4-queue.log, a4-check.log
- Scratchpad (Write tool, outside the repo, run with `python3 -I`), in /tmp/claude-1001/-home-majorandres-scholarchain/cadbb237-ae5f-4d67-9b7c-8eb1ca69272a/scratchpad/: a4w2_conf.py, a4w2_suspect_tsv.py, a4w2_queue_check.py, suspect_members.json, suspect_names.tsv
FILES MODIFIED: none. The v1 queue files, the v1 outputs and er-policy-v1.json are untouched. `gold/` has no label file and no adjudication cache.
COMMANDS RUN:
- `SCHOLARCHAIN_ER_POLICY_VERSION=er-policy-v2 sbt -J-Xmx8g "entityResolution/runMain org.scholarchain.entityresolution.cli.Main resolve --chain-root modules/hadoop/target/tier-main-chain/run-a3 --run-id sc-run:v1:6b315e...c7f5"`, in the background, exit 0.
- The same with `queue --chain-root modules/hadoop/target/tier-main-chain/run-a3`, exit 0. It re-runs the resolver in memory.
- `python3 -I` on the three scratchpad scripts.
- `sbt "entityResolution/Test/runMain ...tools.FamilyKeyReport <tsv>"`. This is the wave-1 read-only helper. It writes nothing.
- `sbt check`, exit 0.
- Also `ls`, `zcat`, `grep`, `git status --short`.
TEST RESULTS: `sbt check` exit 0 after the queue run. The totals are 173, 158, 57, 173 (core is listed twice in the log), 132 and 201. All have 0 failures and 0 errors. The log is /home/majorandres/scholarchain/modules/entity-resolution/target/a4-check.log. The first line printed was 132 (integrationTests). I did not map each total to its project. The final success line in the log reads "Total time: 528 s", completed 1:50 PM.
VALIDATION RESULTS: all the queue checks in "Queue v2" pass. The v2 resolve fail-closed policy-version check passed, since the run completed with policyVersion er-policy-v2.
ASSUMPTIONS:
- The Main class is org.scholarchain.entityresolution.cli.Main (the v1 report abbreviated it as "...Main").
- Conflict reasons by kind come from the `reasons` field of the conflict files. `id_conflict:doi` and `id_differs:doi` are work. Group conflicts and cluster cannot-links are researcher.
- The family-name keys were computed with `Names.parse(...).familyKey` over the J04 complete-group member mentions, through FamilyKeyReport.
RISKS:
1. The P5-6 guard rate is 0.005% of checked groups, far below 1%. A manual look at the 8 suspect groups shows that several are probably false positives on non-Western names, not mixed-up ORCIDs. The family-name key is computed from name order. Examples are "Venktesh V Viswanathan" (keys venktesh, v, viswanathan), "Van Linh Ngo" (van, linh, ngo), "Bapi Raju Surampudi" (bapi, surampudi, raju), "Nascimento / do Nascimento / Filho", and "P M Prathap" (pm, m, prathap). Only 3 groups look like real mixes: 0001-7511-2910 (liu, sun, liang), 0002-7944-3458 (sun x9, xu, wang) and 0003-0725-2211 (xia x55, jiang, huang). The human should know the guard sends these members to UNRESOLVED, and may want a review. I changed nothing.
2. The 739 J04 OpenAlex-only ORCID conflict groups are still CONFLICT under v2, as P5-4 says. v2 CONFLICT counts are given below, for the human's decision.
3. 8 suspect groups hold 132 members by the counters, but J04 lists only 126 MENTION members for them. I did not trace the 6 that remain.
4. Disk: target/resolve is now about 3 GB (v1 plus v2).
MANUAL ACTION REQUIRED: the human decision on the J04 OpenAlex-only ORCID conflict groups (P5-5 against P5-4). The human should also review the guard false positives above, then the v2 queue at the labeling gate. The human writes gold/labels-v2.csv.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: the orchestrator's review of this wave (the `sbt check` log is saved), then the labeling gate for review-queue-v2.

## v1 vs v2
Summary files:
- v1: /home/majorandres/scholarchain/modules/entity-resolution/target/resolve/er-policy-v1/run=sc-run-v1-6b315eb376aacb13ef9d2cafc48f90e88ad3509ddb24139ec2c27319caadc7f5/summary.json
- v2: /home/majorandres/scholarchain/modules/entity-resolution/target/resolve/er-policy-v2/run=sc-run-v1-6b315eb376aacb13ef9d2cafc48f90e88ad3509ddb24139ec2c27319caadc7f5/summary.json

Wall times:
- `resolve` v2: 964 s by timestamps (sbt "Total time: 957 s"). v1 took about 1276 s.
- `queue` v2: 744 s by timestamps (sbt "Total time: 738 s"). v1 took about 1047 s.
- `sbt check`: 1027 s by timestamps (sbt reported 528 s for the last stage).

Decisions per kind, path and outcome (v2 minus v1 in the last column):

| Kind | Path | Outcome | v1 | v2 | Diff |
|---|---|---|---|---|---|
| researcher | deterministic_bibliographic | ACCEPTED | 72,371 | 72,371 | 0 |
| researcher | exact_id | ACCEPTED | 54,398 | 55,887 | +1,489 |
| researcher | exact_id | CONFLICT | 2,444,277 | 139,535 | -2,304,742 |
| researcher | exact_id | REJECTED | 0 | 2,303,248 | +2,303,248 |
| researcher | exact_id | UNRESOLVED | 0 | 131 | +131 |
| researcher | probabilistic | ACCEPTED | 34,621 | 34,621 | 0 |
| researcher | probabilistic | REJECTED | 9,357,172 | 9,357,172 | 0 |
| researcher | probabilistic | UNRESOLVED | 48,557 | 48,559 | +2 |
| work | exact_id | CONFLICT | 183 | 0 | -183 |
| work | exact_id | REJECTED | 0 | 183 | +183 |
| work | probabilistic | ACCEPTED | 1 | 1 | 0 |
| work | probabilistic | REJECTED | 13 | 13 | 0 |
| work | probabilistic | UNRESOLVED | 60 | 60 | 0 |

Unresolved rate:

| Kind | v1 | v2 |
|---|---|---|
| researcher | 48,557 / 12,011,396 = 0.4043% | 48,690 / 12,011,524 = 0.4054% |
| work | 60 / 257 = 23.35% | 60 / 257 = 23.35% |

The researcher decision total rose by 128. These are suspect-group member decisions, a counter of 128. Researcher exact_id ACCEPTED rose by 1,489. These are former `id_conflict` candidates that were "accepted" under v1 clustering. I did not investigate it further, so I do not claim a cause.

P5-5 effect, cluster cannot-link demotions (`cluster.demoted.*`):

| Reason | v1 | v2 |
|---|---|---|
| two_openalex_author_ids | 3,143 | 0 (removed by P5-5) |
| two_orcids | 8,579 | 10,241 |
| two_dblp_homepages | 656 | 672 |
| same_source_work | 446 | 448 |
| two_dblp_keys | 1 | 1 |
| total | 12,825 | 11,362 |

Researcher assignments by path:

| Path | v1 | v2 |
|---|---|---|
| deterministic_bibliographic | 74,013 | 74,154 |
| exact_id | 749,502 | 749,554 |
| probabilistic | 11,565 | 12,129 |
| singleton | 53,413 | 52,656 |

Work assignments are the same in both versions (exact_id 154,736 and singleton 26,081).

Cluster-size histogram (the key is the size bucket, as in the summary):

| Kind | Bucket | v1 | v2 |
|---|---|---|---|
| researcher | 1 | 77,511 | 76,752 |
| researcher | 2 | 87,177 | 86,666 |
| researcher | 4 | 37,857 | 37,547 |
| researcher | 8 | 23,442 | 23,441 |
| researcher | 16 | 11,410 | 11,478 |
| researcher | 32 | 4,624 | 4,655 |
| researcher | 64 | 1,676 | 1,675 |
| researcher | 128 | 438 | 439 |
| researcher | 256 | 70 | 74 |
| researcher | 512 | 4 | 4 |
| work | 1 / 2 / 4 | 26,081 / 72,913 / 2,970 | the same |

Entities are 1,069,310 in both versions, and neverComparedEntities is 0 in both.

## Suspect identifiers
- Complete groups checked: 149,838 (counter `exact.guard.checked_groups`). Guard on, max family-name keys 2.
- Suspect groups: 8, all in the `orcid` namespace. There are no `openalex` suspect groups. Members: 132 by the counter. The group_member_count values sum to 132, but J04 lists 126 mention members.
- The rate is 8 / 149,838 = 0.00534%. `above1Percent` is false. The 1% threshold is NOT exceeded.
- Effects: 131 researcher exact_id UNRESOLVED decisions (128 group decisions plus 3 candidate decisions, counter `suspect_identifier.candidates.researcher` = 3). `unresolved.suspect_identifier_members.orcid` is 126.
- All 8 suspect groups (8 is 50 or fewer, so none is truncated). Members is the group_member_count. The family-name keys are from FamilyKeyReport, with counts over the 126 mention members. Every group has 3 distinct keys.

| ORCID | Members | Family-name keys (count) |
|---|---|---|
| 0000-0001-5885-2175 | 16 | venktesh x8, v x7, viswanathan x1 |
| 0000-0001-7511-2910 | 3 | liu, sun, liang |
| 0000-0002-0011-5137 | 14 | van x9, linh x3, ngo x1 |
| 0000-0002-3195-6481 | 7 | nascimento x3, donascimento x2, filho x1 |
| 0000-0002-4708-8308 | 4 | pm, m, prathap (1 each) |
| 0000-0002-7944-3458 | 12 | sun x9, xu x1, wang x1 |
| 0000-0003-0725-2211 | 58 | xia x55, jiang x1, huang x1 |
| 0000-0003-2204-0890 | 18 | bapi x14, surampudi x2, raju x1 |

The key counts sum to 126 mention members. The full machine-readable list is /tmp/claude-1001/-home-majorandres-scholarchain/cadbb237-ae5f-4d67-9b7c-8eb1ca69272a/scratchpad/suspect_members.json.

`id_differs` (REJECTED, path exact_id) against the v1 `id_conflict`:

| Namespace | v1 id_conflict (CONFLICT) | v2 id_differs (REJECTED) |
|---|---|---|
| orcid | 2,304,742 | 2,303,248 |
| doi | 183 | 183 |

- All 2,303,248 v2 `id_differs:orcid` candidates were v1 `id_conflict:orcid` candidates (a join on candidate ID).
- The remaining 1,494 (2,304,742 minus 2,303,248) are former `id_conflict` candidates that now sit inside a J04 conflict group and stay CONFLICT. 1,493 carry `exact_group` plus `cluster_cannot_link:two_orcids`, and 1 carries `exact_group` plus `cluster_cannot_link:two_dblp_homepages`.
- The 183 work `id_conflict:doi` are now REJECTED `id_differs:doi`, with none left as CONFLICT.

## Conflicts
CONFLICT counts by reason (v1 and v2). Reasons are those in the conflict files. The group-level lines count both the candidate and the group decisions.

| Kind | Reason | v1 | v2 |
|---|---|---|---|
| researcher | id_conflict:orcid | 2,304,742 | 0 (now REJECTED id_differs:orcid) |
| researcher | exact_group_conflict:orcid:openalex, candidate decisions | 112,827 | 112,827 |
| researcher | exact_group_conflict:orcid:openalex, group decisions | 9,389 | 9,389 |
| researcher | exact_group_conflict:dblpname:orcid, group decisions | 17,319 | 17,319 |
| researcher | exact_group (candidate in a conflict group, with a cluster reason) | 402 | 1,804 (+1,402; includes the 1,494 former id_conflict) |
| researcher | cluster_cannot_link:two_orcids | 7,812 | 9,474 |
| researcher | cluster_cannot_link:two_openalex_author_ids | 3,067 | 0 |
| researcher | cluster_cannot_link:two_dblp_homepages | 497 | 513 |
| researcher | cluster_cannot_link:same_source_work | 323 | 325 |
| researcher | cluster_cannot_link:two_dblp_keys | 1 | 1 |
| researcher | same_work:same_position | 940 | 727 |
| researcher | same_work:unique_compatible_name | 3 | 2 |
| work | id_conflict:doi | 183 | 0 (now REJECTED id_differs:doi) |

- v2 `conflictsByKindReason` in the summary: researcher.exact_group_conflict 139,535, cluster_cannot_link.two_orcids 10,241, two_dblp_homepages 672, same_source_work 448, two_dblp_keys 1. These are counters of different units than the file reason counts above: the cluster reasons there count demoted edges.
- 739 OpenAlex-only J04 ORCID conflict groups, v2 decision: every member pair stays CONFLICT with reason `exact_group_conflict:orcid:<id>:openalex`. v2 has 112,827 candidate decisions and 9,389 group decisions under that reason, the same as v1, so I changed no behaviour for these groups. The J04 member totals are 12,665 members in the 739 ORCID conflict groups (counter `exact.conflict.members.orcid`), and 990 dblpname groups with 16,273 members (`exact.conflict.members.dblpname`).
- Not yet resolved: the human decision.

## Queue v2
Seed `er-queue-v2/seed-1`. 294 rows. The researcher half is 170 and the work half is 124 (checked on the `entity_kind` column).

| Stratum | Quota | Selected | Available |
|---|---|---|---|
| researcher.path2 | 20 | 20 | 72,371 |
| researcher.path3_accept | 30 | 30 | 34,621 |
| researcher.path3_reject | 30 | 30 | 9,357,172 |
| researcher.path3_unresolved | 60 | 60 | 48,559 |
| id_differs.researcher | 10 | 10 | 2,303,248 |
| negatives.researcher | 10 | 10 | 9,469,999 |
| exact.researcher | 10 | 10 | 212,028 |
| work.scored | 74 | 74 | 74 |
| exact_doi.work | 25 | 25 | 75,883 |
| id_differs.work | 25 | 25 | 183 |
| Total | 294 | 294 | |

Every quota is filled, which is different from v1 (274 of 310).

Checks on the written queue (`/home/majorandres/scholarchain/modules/entity-resolution/gold/`, script a4w2_queue_check.py):
- The header of review-queue-v2.csv is: candidateId, entity_kind, left_id, right_id, left_source, right_source, left_source_record_id, right_source_record_id, left_links, right_links, left_name, right_name, left_position, right_position, left_coauthors, right_coauthors, left_affiliation, right_affiliation, left_title, right_title, left_venue, right_venue, left_year, right_year, left_identifiers, right_identifiers.
- No header column contains score, path, outcome, stratum, label or feature. `entity_kind` is present.
- 294 rows, all with the header's width, with 294 unique candidateIds.
- No CSV cell contains `f1.` (0 cells). The .md and the .strata.json also contain no `f1.`.
- review-queue-v2-features.csv has header candidateId, entity_kind, features and 294 rows. Its candidateIds are exactly the queue's candidateIds (set equal, no duplicates), and the entity kinds match.

## Policy
er-policy-v2, feature version f1, accept 0.90, reject 0.40, prompt-v1 (unused), model claude-haiku-5-5 (unused), no `--adjudications`. v2 file sha256 d9b2a5584d5cd71cdff73d2afc1ca0dcde956915d2df8c7c0b0eec514e910561 (from wave 1; I did not recompute it). Run with `SCHOLARCHAIN_ER_POLICY_VERSION=er-policy-v2`. The committed core default is still er-policy-v1.

## Evaluation
Not run. There are no labels, and `evaluate` was not run, as the work order says.

## Representative errors
None to report without labels. The notable finding is the likely false-positive suspect groups under Risks (name-order family keys for non-Western names).
