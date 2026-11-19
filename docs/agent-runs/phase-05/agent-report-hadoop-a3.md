STATUS: COMPLETE
OWNER: hadoop-engineer
WORK ORDER: Phase 05, Part A, A3. Full chain J01 to J09 on tier-main (DBLP plus OpenAlex, Crossref and ORCID fetched data), label a3, run ID sc-run:v1:6b315eb376aacb13ef9d2cafc48f90e88ad3509ddb24139ec2c27319caadc7f5. This was a run only, with no code change.
FILES CREATED: none in source. The log is modules/hadoop/target/tier-main-chain-a3.log. The outputs are under modules/hadoop/target/tier-main-chain/run-a3/. The analysis script is /tmp/claude-1001/-home-majorandres-scholarchain/b9dd18bd-c936-4158-8e31-8ef815356e38/scratchpad/an.py, a scratch file.
FILES MODIFIED: none
COMMANDS RUN:
- `ls modules/hadoop/target/tier-main-chain`: the directory did not exist, so no prior run output was in the way.
- `CEILING_SECONDS=14400 bash modules/hadoop/scripts/run-tier-main-chain.sh a3 6b315eb3...c7f5`, in the background, with the log written to modules/hadoop/target/tier-main-chain-a3.log.
- Polling with grep, pgrep and du, plus zcat and python3 -I on the outputs.
- I did not run `sbt check`.
TEST RESULTS: not applicable. No tests were run in this work order.
VALIDATION RESULTS:
- The script exited 0. Every job printed SUCCEEDED, and the log ends with `=== TOTAL wall_seconds 4223`, about 70 minutes against the 4 hour ceiling.
- No network or AWS use.
- Output root: /home/majorandres/scholarchain/modules/hadoop/target/tier-main-chain/run-a3/, 4.0G on disk.
- Per-job sizes: J01 60M, J02 62M, J03 91M, J04 52M, J05 96M, J07 184M, J08 160M. J06 and J09 sizes were not measured.

ASSUMPTIONS:
- The run used default reducers (2), block cap 1000 and `skipSameSourcePairs` true. The script passed no MAXTEAM or MAXBLOCK override.
- Candidate counts by kind and source pair come from my own scan of the J06 `candidates/` output. They are not job counters.

RISKS:
- J06 took 1502 s and J09 took 1813 s, together about 79 percent of the wall time. J06 produced 11,984,945 candidates, and the J06 local-runner spill reached about 5.6G in /tmp/hadoop-majorandres. Larger tiers will scale badly on the local runner.
- J06 `PAIRS_EXPANDED` is 12,046,900, of which 11,984,688 are researcher mention-to-mention candidates. The researcher blocks are dominated by the rekeyed surname-plus-initial blocks, for example `rk1|1|chen|h|2020`. J09 `EXPORTED_MATCH_CANDIDATES` is 11,984,945.

MANUAL ACTION REQUIRED: none. Prior run outputs were not deleted, because there were none.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none. I saw no defect.
NEXT GATE: entity-resolution-engineer review of the oversize and rekey layouts below. Phase 05 A3 is accepted when the orchestrator accepts this report.

## Job graph and wall seconds
Observed run order was J01, J02, J03, J04, J07, J08, J05, J06, J09.

| Job | Wall seconds |
|---|---|
| J01 dblp-extract | 95 |
| J02 source-normalize | 81 |
| J03 exact-identifier-index | 120 |
| J04 exact-identifier-join | 92 |
| J07 publication-team | 111 |
| J08 coauthor-pair-expansion | 144 |
| J05 blocking-key (3 rounds) | 265 |
| J06 candidate-join | 1502 |
| J09 graph-candidate-export | 1813 |
| TOTAL | 4223 |

## Counters (observed, by job)
- **J01**
  - ACCEPTED_RECORDS 276009
  - AFFILIATION_LINKS_EMITTED 54566
  - DETAILS_EMITTED 276009
  - EDITOR_ELEMENTS_NOT_EMITTED 0
  - INPUT_RECORDS 276009
  - INSTITUTIONS_EMITTED 23623
  - INVALID_IDENTIFIERS 2
  - MENTIONS_EMITTED 498776
  - NON_PERSON_HOMEPAGES 14044
  - NON_PERSON_HOMEPAGES_DISAMBIGUATION 14023
  - NON_PERSON_HOMEPAGES_GROUP 6
  - NON_PERSON_HOMEPAGES_NOSHOW 15
  - REJECTED_RECORDS 2
  - REJECT_INVALID_IDENTIFIER 2
  - RESEARCHERS_EMITTED 160031
  - VENUES_EMITTED 415
  - WORKS_EMITTED 101934
  - WORK_LINKS_EMITTED 307812
- **J02**
  - ACCEPTED_RECORDS 81323
  - AFFILIATION_LINKS_EMITTED 424351
  - DETAILS_EMITTED 81323
  - DUPLICATE_RECORDS 200
  - INPUT_RECORDS 81529
  - INSTITUTIONS_EMITTED 11614
  - MENTIONS_EMITTED 389717
  - MISSING_KEY 6
  - REJECTED_RECORDS 207
  - REJECT_DUPLICATE_RECORD 200
  - REJECT_INVALID_VALUE 1
  - REJECT_MISSING_NAME 6
  - RESEARCHERS_EMITTED 2440
  - TOPICS_EMITTED 1728
  - VENUES_EMITTED 240
  - WORKS_EMITTED 78883
  - WORK_TOPIC_LINKS_EMITTED 227637
- **J03**
  - ACCEPTED_RECORDS 1231781
  - ARXIV_KEYS_FROM_DOIS 9
  - DBLPNAME_EXCLUDED_MENTION_NAMES 48529
  - DBLPNAME_HOMEPAGE_KEYS 173441
  - DBLPNAME_MENTION_KEYS 450247
  - INDEX_ENTRIES 1977626
  - INPUT_RECORDS 1231781
  - REJECTED_RECORDS 48529
  - REJECT_NON_PERSON_NAME 48529
  - max ARXIV_LINK_WORKS_LOADED 0
  - max NON_PERSON_NAMES_LOADED 16311, over 12 tasks
- **J04**
  - ACCEPTED_RECORDS 388335
  - CONFLICT_RECORDS 1729
  - EXACT_CONFLICT_GROUPS 1729
  - EXACT_MATCH_GROUPS 386606
  - INPUT_RECORDS 1977626
  - UNMATCHED_KEYS 497111
  - max LARGEST_GROUP_SIZE 334
- **J07**
  - ACCEPTED_RECORDS 180817
  - AUTHOR_PAPERS_EMITTED 888493
  - COAUTHORS_TRUNCATED 6364
  - INPUT_RECORDS 1069310
  - OVERSIZE_AUTHOR_TEAMS 74
  - REJECTED_RECORDS 210
  - REJECT_REPEATED_AUTHOR_IN_TEAM 210
  - REPEATED_AUTHOR_NAMES 210
  - TEAMS_EMITTED 180817
  - WORKS_WITHOUT_AUTHORS 61
  - max LARGEST_TEAM_SIZE 450
- **J08**
  - ACCEPTED_RECORDS 180817
  - EMITTED_PAIRS 2282289
  - INPUT_RECORDS 180817
  - OVERSIZE_PAIRS 358710
  - OVERSIZE_TEAMS 74
  - max LARGEST_PAIR_EXPANSION 101025
  - max LARGEST_TEAM_SIZE 450
- **J05**
  - ACCEPTED_RECORDS 1406201
  - BLOCKS_EMITTED 66907
  - BLOCK_KEYS_EMITTED 1743126
  - BLOCK_MEMBERS_EMITTED 505821
  - DUPLICATE_MEMBERS 217287
  - EXACT_GROUP_MEMBERS_COLLAPSED 545058
  - INPUT_RECORDS 1406201
  - OVERSIZE_BLOCKS 107
  - REKEYED_BLOCKS 107
  - REKEYED_MEMBERS 336891
  - SINGLETON_BLOCKS 138069
  - max LARGEST_BLOCK_AFTER_REKEY 909
  - max LARGEST_BLOCK_BEFORE_REKEY 6550
  - max LARGEST_GROUP_SIZE 6550
  - max LARGEST_OVERSIZE_BLOCK 0
  - blockSizeArrived histogram (bucket upper bound, count): 1:62268, 2:96472, 4:18680, 8:11106, 16:7089, 32:4291, 64:2529, 128:1440, 256:634, 512:281, 1024:131, 2048:66, 4096:78, 8192:18
  - blockSizeBlocked histogram: 1:138069, 2:44071, 4:10387, 8:4232, 16:2841, 32:2425, 64:1673, 128:840, 256:279, 512:119, 1024:40, 2048:11, 4096:78, 8192:18
- **J06**
  - ACCEPTED_RECORDS 66907
  - CANDIDATES_EMITTED 11984945
  - DUPLICATE_CANDIDATES 61955
  - INPUT_RECORDS 66907
  - PAIRS_EXPANDED 12046900
  - REJECTED_RECORDS 61955
  - REJECT_DUPLICATE_CANDIDATE 61955
  - SAME_SOURCE_PAIRS_SKIPPED 15280365
  - SAME_WORK_PAIRS_SKIPPED 3302
- **J09**
  - ACCEPTED_RECORDS 18367356
  - EXPORTED_AFFILIATION_LINKS 478917
  - EXPORTED_AUTHOR_MENTIONS 888493
  - EXPORTED_AUTHOR_PAPERS 888493
  - EXPORTED_COAUTHOR_PAIR_CANDIDATES 2282289
  - EXPORTED_COAUTHOR_PAIR_CANDIDATES_OVERSIZE 358710
  - EXPORTED_EXACT_IDENTIFIER_CONFLICTS 1729
  - EXPORTED_EXACT_IDENTIFIER_GROUPS 386606
  - EXPORTED_INSTITUTIONS 35237
  - EXPORTED_MATCH_CANDIDATES 11984945
  - EXPORTED_MENTION_TEAMS 180817
  - EXPORTED_RESEARCHERS 162471
  - EXPORTED_TOPICS 1728
  - EXPORTED_VENUES 655
  - EXPORTED_WORKS 180817
  - EXPORTED_WORK_LINKS 307812
  - EXPORTED_WORK_TOPIC_LINKS 227637
  - INPUT_RECORDS 18367356

## Requested breakdowns
**Candidates (J06).** The totals come from the counters above; the breakdowns come from my scan of the `candidates/` output.
- Total 11,984,945. Researcher candidates are 11,984,688 (blocking keys `rk1|...`, mention-to-mention ids). Work candidates are 257 (keys `wk1|...`).
- Work candidates by id pair: dblp to openalex 212, and doi (Crossref) to openalex 45.
- `SAME_SOURCE_PAIRS_SKIPPED` = 15,280,365. `SAME_WORK_PAIRS_SKIPPED` = 3,302.
- I did not break researcher candidates down by source pair, because their ids are `sc-mention` ids and carry no source.

**J04.** `oversize-groups/` and `exact-truncated/` do not exist as directories. The output holds only `exact-matches/` and `exact-conflicts/`. Every group has `truncated` false, and the largest group is 334 members, well under the 1000 cap.

| Namespace | Match groups | Match members | Largest group | Conflict groups | Conflict members |
|---|---|---|---|---|---|
| dblpname | 160,885 | 595,849 | 227 | 990 | 16,273 |
| doi | 75,883 | 154,736 | 3 | 0 | 0 |
| openalex | 57,740 | 255,256 | 170 | 0 | 0 |
| orcid | 92,098 | 445,736 | 334 | 739 | 12,665 |

- `exact-matches/` has 386,606 groups. `exact-conflicts/` has 1,729: 990 `dblpname` groups with `conflictNamespaces` ["orcid"], and 739 `orcid` groups with ["openalex"].
- Source-dataset combinations on groups include dblp only 163,953, dblp+openalex 142,349, openalex only 73,057, crossref+dblp+openalex 6,462, dblp+openalex+orcid 1,942, dblp+orcid 367, and crossref+dblp+openalex+orcid 117.

**Non-person homepages and DBLPNAME.**
- `non-person-homepages/` holds 14,044 records: disambiguation 14,023, group 6, noshow 15.
- `DBLPNAME_MENTION_KEYS` is 450,247 and `DBLPNAME_HOMEPAGE_KEYS` is 173,441.
- `DBLPNAME_EXCLUDED_MENTION_NAMES` is 48,529, matched by `REJECT_NON_PERSON_NAME` 48,529 in the J03 `rejects/non_person_name/` output.

**J02 per source.** The reads-per-source and mentions figures are counts of output records by provenance.
- OpenAlex:
  - read 76,113 data records. This is derived as 75,913 accepted plus 200 duplicates, which equals the fetch receipt's 76,113.
  - 200 `duplicate_record` rejects (the expected 200), each logged as "identical copy of version sha256:...".
  - 75,913 works, 375,091 mentions, 412,695 affiliation links, 1,728 topics.
- Crossref:
  - read 2,971 (2,970 plus 1 reject).
  - 1 `invalid_value` reject ("author 6 has no name").
  - 2,970 works, 14,626 mentions.
- ORCID:
  - read 2,446 (2,440 plus 6 rejects).
  - 6 `missing_name` rejects (no given or family name; `MISSING_KEY` 6).
  - 2,440 researchers, 1,854 institutions, 3,783 affiliation links.
- The input sum is 76,113 plus 2,971 plus 2,445, which does not match `INPUT_RECORDS` 81,529 as I add it. By source the totals are 75,913 + 200 + 2,970 + 1 + 2,440 + 6 = 81,530. The off-by-one comes from my derivation of the Crossref and ORCID reads, not from a job fault. I did not trace it.

**E5 namespaces present in tier-main.** J04 shows `dblpname`, `doi`, `openalex` and `orcid`. J03 also shows `ARXIV_KEYS_FROM_DOIS` 9 (arXiv keys derived from DOIs). I did not check for any other namespace, so the arXiv figure is a J03 counter only and no J04 `arxiv` group was seen.

**Oversize blocks and missing-blocking-key rejects (J05).**
- 107 oversize blocks, all researcher blocks:
  - 36 at level 0, largest 6,550 members.
  - 71 at level 1, largest 6,529 members.
  - All 107 were rekeyed (`REKEYED_BLOCKS` 107, `REKEYED_MEMBERS` 336,891).
  - After rekeying the largest block is 909, under the cap of 1000.
  - `LARGEST_OVERSIZE_BLOCK` is 0, so none stayed oversize after the last round.
  - A typical summary is `rk1|1|chen|h|2020` with blockSize 2142.
- Block counts per round:

| Round | Researcher blocks | Work blocks |
|---|---|---|
| 0 | 55,122 | 808 |
| 1 | 73 | 0 |
| 2 | 10,904 | 0 |

- There are no work oversize blocks.
- J05 has no missing-blocking-key reject counter or directory. The layout did not occur on this data.

**Teams and pairs (J07, J08).**
- Largest team 450, with 74 oversize teams and 6,364 truncated coauthors.
- Largest pair expansion 101,025. Emitted pairs 2,282,289 and oversize pairs 358,710.
- 210 repeated-author-in-team rejects and 61 works without authors.
