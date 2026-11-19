STATUS: COMPLETE
OWNER: entity-resolution-engineer
WORK ORDER: Phase 05, Part A repair 02, wave 2 (A5). P5-13 traces, move the A4 v2 outputs aside, `resolve` v2 on run-a3, the P5-11 stop check, `queue` v2, the report, and `sbt check`.

FILES CREATED (outputs only; no source, test, resource or README change):
- /home/majorandres/scholarchain/modules/entity-resolution/target/resolve/er-policy-v2/run=sc-run-v1-6b315eb376aacb13ef9d2cafc48f90e88ad3509ddb24139ec2c27319caadc7f5/ (A5 resolve output; summary.json has policyVersion er-policy-v2, featureVersion f1)
- /home/majorandres/scholarchain/modules/entity-resolution/gold/review-queue-v2.csv, review-queue-v2.md, review-queue-v2.strata.json, review-queue-v2-features.csv (A5 queue v2, 294 rows)
- Logs: /home/majorandres/scholarchain/modules/entity-resolution/target/a5-resolve.log, a5-queue.log, a5-wave2-check.log
- Analysis scripts in /tmp/claude-1001/-home-majorandres-scholarchain/cadbb237-ae5f-4d67-9b7c-8eb1ca69272a/scratchpad/ (trace_a3.py, trace_b.py, cmp2.py, suspects.py, qcheck.py, largest.py, plus earlier drafts). The new-suspect TSV is suspects.tsv in that directory. Everything was run with `python3 -I`. The four new-run logs are the only shell writes, redirected into target/.

FILES MODIFIED: none.
MOVED (mv, not deleted), into /home/majorandres/scholarchain/modules/entity-resolution/target/a4-superseded/ (created with mkdir):
- target/resolve/er-policy-v2/run=sc-run-v1-6b315e…c7f5 (directory, name kept)
- gold/review-queue-v2.csv, review-queue-v2.md, review-queue-v2.strata.json, review-queue-v2-features.csv
I used literal paths, one operand at a time. v1 queue files, v1 outputs and er-policy-v1.json are untouched.

COMMANDS RUN:
- `python3 -I` analysis scripts (read-only on outputs).
- `mkdir`, then 5 `mv`.
- `sbt -J-Xmx8g "entityResolution/runMain org.scholarchain.entityresolution.cli.Main resolve --chain-root …/run-a3 --run-id sc-run:v1:6b315e…c7f5"`, in the background.
- `sbt -J-Xmx8g "entityResolution/runMain …cli.Main queue --chain-root …/run-a3"`.
- `sbt "entityResolution/Test/runMain org.scholarchain.entityresolution.tools.FamilyKeyReport <tsv in scratchpad>"`, run twice.
- `sbt check`.
- Two commands were blocked by the guard, and I did not work around them. Both were my own mistakes. One was a heredoc `python3 -I -` (K2 `set(` false positive). The other was a stray `env | grep` (K2). A third was a relative `cat >>` after `cd` (W4), and a fourth a read-only `ls` that named the test marker (M1). I reran each differently, using script files in the scratchpad.
- `adjudicate` and `evaluate` were not run. There was no model or network call, and no label file or adjudication cache.
- Waiters: I used bounded `timeout … tail -f | grep -m1` loops, then ended them with `pkill`. A final `pgrep` shows no tail or timeout processes of mine. The sbt process visible during the run belonged to my own commands, and `sbt check` has exited.

TEST RESULTS: `sbt check` passed after the queue run. The log shows `[info] Test marker updated after 9 passing test tasks` and `[success] Total time: 447 s (0:07:27.0), completed 4:27:00 PM`. Passed counts: core 174, entityResolution 163, entityResolutionKeys 57, hadoop 201, integrationTests 132, all with 0 failures. Log: target/a5-wave2-check.log.

VALIDATION RESULTS: see the sections below. The P5-11 stop condition did not trigger: the suspect rate is 0.0066%, far below 1%.

ASSUMPTIONS:
- The A4 v1 counts and A4 v2 summary I quote come from the on-disk summary.json files. The A4 v2 one is now under target/a4-superseded/.
- "Largest researcher cluster" is the largest `canonicalId` group in assignments/. Work clusters have at most 4 members, so the largest is a researcher or mention cluster.
- A5 resolve took the default policy er-policy-v2 from core, with no env variable.

RISKS:
- Summary counts `decisions.researcher.exact_id.ACCEPTED` are decision-stage counts. Candidates demoted by a cluster cannot-link stay counted ACCEPTED there, but the outputs list them as CONFLICT. The file-level ACCEPTED count is lower; see the P5-13a trace and "A4 vs A5". The A5 exact_id ACCEPTED jump (+118,127) is mostly this effect. It is not a defect in the run.
- The guard's name-order false positives (P5-11) apply to both new suspect groups too.
- Two Part B notes: the researcher cluster demotions by `two_orcids` rose from 10,241 to 11,527 (see "A4 vs A5"), and the `exact_id` UNRESOLVED count rose from 131 to 167.

MANUAL ACTION REQUIRED: the orchestrator archives the logs, summary and report under docs/agent-runs/phase-05. The human reviews the suspect groups. Nothing was committed.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code review of A5, then the labeling gate. The human labels from gold/review-queue-v2.csv.

## P5-13 traces

**13a. Exact-ID ACCEPTED +1,489 (v1 54,398 to A4 v2 55,887).** The rise is a decision-stage counting effect. Final ACCEPTED barely changed. I matched candidates between v1 and A4 v2 by candidate ID. 1,494 candidates were CONFLICT under v1 with reason `id_conflict:orcid`: two mentions with different ORCIDs. Under v2 the exact-group check, which sees them in one complete group through another identifier, comes before id-differs. That check counts them as ACCEPTED (reason `exact_group`). Clustering then demotes 1,493 of them with `cluster_cannot_link:two_orcids` and 1 with `two_dblp_homepages`. They end as CONFLICT, so the exact-ID candidates demoted this way rose from 285 `two_orcids` in v1 to 1,777 in A4 v2. File-level final exact-ID ACCEPTED is 53,981 in v1 and 54,076 in A4 v2 (+95). That is +100 pairs that v1 had demoted by `two_openalex_author_ids` (92 of them, and 8 more not in v1's exact path), minus 5 that moved to suspect (3, UNRESOLVED) or to non-exact outcomes (2). The v1-to-v2 gap in the summary count (+1,497 candidate-keyed; +1,489 in the summary) is the 1,494 plus the 8, minus the 5 (the small difference is records without a candidate ID). These are not new merges. A5 shows the same effect at larger scale (see below).

**13b. 132 against 126.** The human's guess is confirmed. The guard counts all group members. The 8 suspect ORCID groups hold 132 members: 126 MENTION and 6 RESEARCHER (dblp persons). Six groups each contain one dblp researcher, and two groups are mention-only. Per group, from J04: orcid:0000-0001-7511-2910 3 mentions; 0000-0002-3195-6481 6+1; 0000-0003-0725-2211 57+1; 0000-0001-5885-2175 16; 0000-0002-0011-5137 13+1; 0000-0002-4708-8308 3+1; 0000-0002-7944-3458 11+1; 0000-0003-2204-0890 17+1. The total is 126 mentions plus 6 researchers. The UNRESOLVED counter `unresolved.suspect_identifier_members.orcid` counts mentions only (126 in A4, 139 in A5).

## A4 vs A5
Run-a3, same run ID. Policy er-policy-v2 (policyVersion in A5 summary.json), thresholds 0.90 / 0.40. Count columns: v1, A4 v2, A5 v2, A5 minus A4.

| kind | path | outcome | v1 | A4 | A5 | A5-A4 |
|---|---|---|---|---|---|---|
| researcher | deterministic_bibliographic | ACCEPTED | 72,371 | 72,371 | 72,155 | -216 |
| researcher | exact_id | ACCEPTED | 54,398 | 55,887 | 174,014 | +118,127 |
| researcher | exact_id | CONFLICT | 2,444,277 | 139,535 | 17,542 | -121,993 |
| researcher | exact_id | REJECTED | 0 | 2,303,248 | 2,301,896 | -1,352 |
| researcher | exact_id | UNRESOLVED | 0 | 131 | 167 | +36 |
| researcher | probabilistic | ACCEPTED | 34,621 | 34,621 | 34,117 | -504 |
| researcher | probabilistic | REJECTED | 9,357,172 | 9,357,172 | 9,354,748 | -2,424 |
| researcher | probabilistic | UNRESOLVED | 48,557 | 48,559 | 47,755 | -804 |
| work | exact_id | CONFLICT / REJECTED | 183 / 0 | 0 / 183 | 0 / 183 | 0 |
| work | probabilistic | ACCEPTED | 1 | 1 | 1 | 0 |
| work | probabilistic | REJECTED | 13 | 13 | 13 | 0 |
| work | probabilistic | UNRESOLVED | 60 | 60 | 60 | 0 |

- The A5 exact_id ACCEPTED rise has two parts. The 739 openalex-only groups are now complete, and their pairs are ACCEPTED at decision stage. Pairs with different ORCIDs inside one group are also counted ACCEPTED at decision stage, then demoted. Clustering demotions: `two_orcids` 10,241 to 11,527, `two_dblp_homepages` 672 to 819, `same_source_work` 448 to 545, `two_dblp_keys` 1 to 1. `decisions.accepted_then_cluster_conflict` is 11,001 in A5 (A4: 9,570).
- Researcher entity assignments (A4, A5): exact_id 749,554, 751,060; deterministic_bibliographic 74,154, 74,025; probabilistic 12,129, 11,981; singleton 52,656, 51,427. Work assignments are unchanged: exact_id 154,736, singleton 26,081. Entities 1,069,310, never-compared 0 in both.
- `output.accepted`: 153,310 in A4, 269,286 in A5. `cluster.edges` 1,227,727 in A4, 1,357,048 in A5. `cluster.edges.merged` 1,216,365 in A4, 1,344,156 in A5.

**Unresolved rate (A4, A5):**

| kind | A4 | A5 |
|---|---|---|
| researcher | 48,690 of 12,011,524 = 0.405% | 47,922 of 12,002,394 = 0.399% |
| work | 60 of 257 = 23.35% | 60 of 257 = 23.35% |

v1 for reference: researcher 0.404%, work 23.35%.

**Cluster-size histogram** (power-of-two buckets, researcher):

| bucket | A4 | A5 |
|---|---|---|
| 1 | 76,752 | 75,505 |
| 2 | 86,666 | 86,470 |
| 4 | 37,547 | 37,431 |
| 8 | 23,441 | 23,361 |
| 16 | 11,478 | 11,441 |
| 32 | 4,655 | 4,669 |
| 64 | 1,675 | 1,677 |
| 128 | 439 | 450 |
| 256 | 74 | 80 |
| 512 | 4 | 5 |

Work: 1 = 26,081, 2 = 72,913, 4 = 2,970 in both runs. The largest researcher cluster has 359 members in v1, A4 and A5 (next: 343 and 275). Cluster counts (all assignments): v1 344,904, A4 343,483, A5 342,980.

## Suspect identifiers
- Checked complete groups: A4 149,838, A5 150,577 (+739). Suspect groups: A4 8 and A5 10. Suspect members: A4 132, A5 146 (mentions 126 and 139). All suspect groups are ORCID groups (`exact.suspect.groups.orcid`); no openalex-author group is suspect. Rate: A4 0.0053%, A5 0.0066% (6.64e-05). `above1Percent`: false. Limit `maxFamilyNameKeysPerIdGroup` = 2, guard on.
- The 8 A4 groups are all still suspect. There are 2 NEW groups. Both come from the 739 openalex-only conflict groups, now read as complete:
  1. orcid:0000-0002-8607-5067. 8 members (7 mentions, 1 dblp researcher), 7 mention names with 3 family keys: `m` x3, `oramas` x3, `roeck` x1. 21 UNRESOLVED candidates. Conflict namespaces: openalex.
  2. orcid:0000-0003-3771-0199. 6 members (all mentions), 3 family keys: `li` x4, `lizhiyu` x1, `zhiyuli` x1. 15 UNRESOLVED candidates. Conflict namespaces: openalex.
  Both look like name-order variants of one person (the P5-11 limit). 14 members in total (8 + 6), which accounts for 132 to 146.
- For reference, the 8 A4 groups' family keys (mentions per key): 0001-5885-2175 (16: venktesh 8, v 7, viswanathan 1); 0001-7511-2910 (3: liu, sun, liang); 0002-0011-5137 (13: van 9, linh 3, ngo 1); 0002-3195-6481 (6: nascimento 3, donascimento 2, filho 1); 0002-4708-8308 (3: pm, m, prathap); 0002-7944-3458 (11: sun 9, xu 1, wang 1); 0003-0725-2211 (57: xia 55, jiang 1, huang 1); 0003-2204-0890 (17: bapi 14, surampudi 2, raju 1). Mentions total 139 over the 10 groups.

## Conflicts
- By reason (kind researcher), A4 then A5: `exact_group_conflict` 139,535 then 17,542. Cluster cannot-link conflicts: `two_orcids` 10,241 then 11,527; `two_dblp_homepages` 672 then 819; `same_source_work` 448 then 545; `two_dblp_keys` 1 then 1. Work has no conflicts in either run.
- All 739 openalex-only ORCID conflict groups, with their 12,665 members, are now complete exact groups. Counters: `exact.openalex_only_conflict.groups` 739, `.members` 12,665. `exact.complete.groups.orcid` 92,098 to 92,837, and `.members.orcid` 445,736 to 458,401. The ORCID conflict counters (`exact.conflict.groups.orcid` 739, `.members.orcid` 12,665) are gone from A5. 2 of the 739 groups (14 members) are suspect, so 737 groups give must-links. The remaining conflicts are the 990 `dblpname` groups (16,273 members), unchanged.
- `group_decisions.conflict` 26,708 to 17,542. `group_decisions.suspect` 128 to 164.
- The v1 summary has no `conflictsByKindReason`; its v1 CONFLICT is 2,444,277 exact_id plus 183 work.

## Queue v2
Seed `er-queue-v2/seed-1`, 294 rows. Researcher half 170, work half 124.

| stratum | quota | selected | available |
|---|---|---|---|
| researcher.path2 | 20 | 20 | 72,155 |
| researcher.path3_accept | 30 | 30 | 34,117 |
| researcher.path3_reject | 30 | 30 | 9,354,748 |
| researcher.path3_unresolved | 60 | 60 | 47,755 |
| work.scored | 74 | 74 | 74 |
| id_differs.researcher | 10 | 10 | 2,301,896 |
| id_differs.work | 25 | 25 | 183 |
| negatives.researcher | 10 | 10 | 9,354,748 |
| exact.researcher | 10 | 10 | 212,028 |
| exact_doi.work | 25 | 25 | 75,883 |

Quotas were all met. Researcher is 20+30+30+60+10+10+10 = 170, and work is 74+25+25 = 124.

Checks on /home/majorandres/scholarchain/modules/entity-resolution/gold/review-queue-v2.csv:
- It has 26 columns, starting `candidateId,entity_kind,left_id,right_id,…` and ending `left_identifiers,right_identifiers`. It has an `entity_kind` column (work 124, researcher 170).
- No column name contains feature, score, path, outcome or stratum. No cell contains `f1.`. The strings `score:`, `path:`, `stratum`, `ACCEPTED`, `REJECTED`, `UNRESOLVED`, `CONFLICT`, `exact_id` and `probabilistic` occur 0 times in the file.
- Candidate IDs are unique (294). review-queue-v2-features.csv has the header `candidateId,entity_kind,features` and 294 rows. The candidateId set equals the queue's, in the same order.

## Policy
er-policy-v2, feature version f1, accept 0.90, reject 0.40, prompt prompt-v1, model claude-haiku-5-5. Rules: idDiffersRejects, openAlexCannotLinkWithinWorkOnly, suspectIdentifierGuard and openAlexOnlyConflictIsComplete, all true. Guard limit 2. er-policy-v2.json sha256 f11ef1e93a73d020a20429fbe30c00b3156e6da2151b651c3b5c737ef2b0edd4 (from the wave-1 report; I did not recompute it).

## Evaluation
Not run. No label file exists, and `evaluate` is out of scope for this wave.

## Representative errors
- None from evaluation. Known limit (P5-11): the name-order suspects, such as 0000-0002-4708-8308 (`pm`, `m`, `prathap`) and 0000-0002-0011-5137 (`van`, `linh`, `ngo`), plus the two new groups (`li`, `lizhiyu`, `zhiyuli`; `m`, `oramas`, `roeck`). Their 139 mentions stay UNRESOLVED.

## Wall times
- `resolve`: 1,048 s (17 min 28 s, finished 3:54:33 PM).
- `queue`: 819 s (13 min 39 s, finished 4:09:00 PM).
- `sbt check`: 447 s (7 min 27 s, finished 4:27:00 PM).
- FamilyKeyReport: 2 s.
- The A4 resolve took 957 s (15 min 57 s).
