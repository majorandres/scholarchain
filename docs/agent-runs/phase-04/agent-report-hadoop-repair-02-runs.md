STATUS: COMPLETE
OWNER: hadoop-engineer
WORK ORDER: Phase 04 repair-02 Wave D part 2 (D2): sample runs A-D, RunCompare, tier-small DBLP-only chain (P4-27). Runs only; no source, test, script or README edit.
FILES CREATED: only run output under /home/majorandres/scholarchain/modules/hadoop/target/ (listed at the end).
FILES MODIFIED: none (source untouched).
COMMANDS RUN: see /home/majorandres/scholarchain/modules/hadoop/target/repair-02-runs/commands-samples.sh and commands-tier.txt. In short: rm -rf of the 4 old target/local-chain/run-{A,B,C,D} dirs (literal paths, so the old outputs would not collide); `bash modules/hadoop/scripts/run-local-chain.sh` A/B (caps 50/1000, 2 reducers), C (5/3), D (5/2); two `sbt hadoop/Test/runMain org.scholarchain.hadoop.RunCompare` (A-B, A-C); sha256sum of the tier file; `timeout 10800 bash modules/hadoop/scripts/run-tier-chain.sh F1 ffff...(64) <tier file>` in the background (Bash run_in_background); read-only zcat/wc/grep counts on outputs. One counting command was blocked by the guard (X1: a shell function name used as command word). I rewrote it as plain literal commands without a function. Nothing else was blocked.
TEST RESULTS: no sbt check run (no source change; no new target/ dir under a checked path was created by me; modules/hadoop/target already existed). Exit codes in status.txt: A 0, B 0, C 0, D 0, AB 0, AC 1, tier 0.
VALIDATION RESULTS:
- RunCompare A vs B: "ALL EQUAL: true (directories compared: 102)", exit 0. The counters of logs A and B are identical (diff of all counter lines is empty).
- RunCompare A vs C: "ALL EQUAL: false (directories compared: 111)", exit 1 (expected, the negative control).
- Tier file sha256 = 4f923f3adc2bb2802136316667ebc443584afde921985b800cc0b139ede5f128, matches repair-01.
- Tier chain: start 2026-11-12T20:12:04Z, end 2026-11-12T21:28:25Z, total 4581 s (76 min), exit 0. The 3 h ceiling was not reached. The chain completed through J09.
ASSUMPTIONS: tier run label F1, run ID sc-run:v1:ffff...ff (64 f), snapshot dblp.xml.2026-11-01, default caps (team 50, block 1000), 2 reducers. Per-round J05 data was read from the _task-stats/round=NN/job-summary.json files (the console prints only the sums).
RISKS / observations to review:
1. J05 reports max LARGEST_OVERSIZE_BLOCK = 0 in all rounds although OVERSIZE_BLOCKS = 27 (all re-keyed; the re-key rounds converged). I read it as "no unresolved oversize block remains", but I did not verify that against the source. Please confirm the intended meaning.
2. J05 round 01 holds only the re-keyed members (13,684 in, 27,368 keys out). In round 01 the blockSizeArrived/Blocked histograms show 16 groups in the 2048 bucket and 2 in the 4096 bucket, i.e. blocks of up to 4096 arrive in the re-key round (2 keys per member).
3. In sample run C, J05 ACCEPTED_RECORDS is 155, versus 137 in A: the re-key rounds count there too.
MANUAL ACTION REQUIRED: none. The orchestrator archives the files below.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: orchestrator archives the logs as agent-report-hadoop-repair-02-runs.md, then runs the combined `sbt check` validation and the fresh code-reviewer review (review-report-3).

## Job graph (as run)
J01 DblpExtractJob -> J03 ExactIdentifierIndexJob -> J04 ExactIdentifierJoinJob; J01 -> J07 PublicationTeamJob -> J08 CoauthorPairExpansionJob; J07 + J01 venues + J04 -> J05 BlockingKeyJob (rounds 00, 01, 02) -> J06 CandidateJoinJob; J09 GraphCandidateExportJob reads J01, J04, J06, J07, J08 (no J02 in the tier chain). The sample chain also runs J02 SourceNormalizeJob.

## Counters

### Sample runs (counters of A, B, C, D; J01-J03 are the same in all four)
J01: ACCEPTED 36, AFFILIATION_LINKS 1, DETAILS 36, EDITOR_ELEMENTS_NOT_EMITTED 5, INPUT 36, INSTITUTIONS 1, MENTIONS 72, NON_PERSON_HOMEPAGES 2, NON_PERSON_HOMEPAGES_DISAMBIGUATION 1, NON_PERSON_HOMEPAGES_GROUP 1, RESEARCHERS 3, VENUES 14, WORKS 31, WORK_LINKS 59. (So the real sample's 1 disambiguation and 1 group homepage are counted.)
J02: ACCEPTED 16, AFFILIATION_LINKS 35, DETAILS 16, INPUT 16, INSTITUTIONS 21, MENTIONS 24, RESEARCHERS 6, VENUES 6, WORKS 10.
J03: ACCEPTED 146, INDEX_ENTRIES 112, INPUT 146.

A = B (identical):
- J04: ACCEPTED 12, EXACT_MATCH_GROUPS 12, INPUT 112, UNMATCHED_KEYS 78; max LARGEST_GROUP_SIZE 3.
- J07: ACCEPTED 41, AUTHOR_PAPERS 96, INPUT 137, REJECTED 1, REJECT_REPEATED_AUTHOR_IN_TEAM 1, REPEATED_AUTHOR_NAMES 1, TEAMS 41, WORKS_WITHOUT_AUTHORS 5; max LARGEST_TEAM_SIZE 11.
- J08: ACCEPTED 41, EMITTED_PAIRS 149, INPUT 41; max LARGEST_PAIR_EXPANSION 55, max LARGEST_TEAM_SIZE 11.
- J05: ACCEPTED 137, BLOCKS 11, BLOCK_KEYS 137, BLOCK_MEMBERS 31, EXACT_GROUP_MEMBERS_COLLAPSED 13, INPUT 137, SINGLETON_BLOCKS 93; max LARGEST_BLOCK_AFTER_REKEY 5, BEFORE_REKEY 5, LARGEST_GROUP_SIZE 5, LARGEST_OVERSIZE_BLOCK 0. Histogram blockSizeArrived: <=1 88, <=2 3, <=4 12, <=8 1. blockSizeBlocked: <=1 93, <=2 4, <=4 6, <=8 1.
- J06: ACCEPTED 11, CANDIDATES 31, INPUT 11, PAIRS_EXPANDED 31, SAME_WORK_PAIRS_SKIPPED 1.
- J09: ACCEPTED 612, AFFILIATION_LINKS 36, AUTHOR_MENTIONS 96, AUTHOR_PAPERS 96, COAUTHOR_PAIR_CANDIDATES 149, EXACT_IDENTIFIER_GROUPS 12, INSTITUTIONS 22, MATCH_CANDIDATES 31, MENTION_TEAMS 41, RESEARCHERS 9, VENUES 20, WORKS 41, WORK_LINKS 59, INPUT 612.

C (caps team 5, block 3): J04 same as A. J07 adds COAUTHORS_TRUNCATED 18, OVERSIZE_AUTHOR_TEAMS 3 (other counters as A; max team 11). J08: EMITTED_PAIRS 58, OVERSIZE_PAIRS 91, OVERSIZE_TEAMS 3 (max pair expansion 55, max team 11). J05 (6 tasks): ACCEPTED 155, BLOCKS 14, BLOCK_KEYS 173, BLOCK_MEMBERS 34, DUPLICATE_MEMBERS 12, EXACT_GROUP_MEMBERS_COLLAPSED 12, INPUT 155, OVERSIZE_BLOCKS 3, REKEYED_BLOCKS 3, REKEYED_MEMBERS 18, SINGLETON 97; max AFTER_REKEY 3, BEFORE_REKEY 6, LARGEST_GROUP_SIZE 6, OVERSIZE 0. Histograms arrived: 1:92, 2:7, 4:12, 8:3. Blocked: 1:97, 2:8, 4:6, 8:3. J06: ACCEPTED 14, CANDIDATES 23, DUPLICATE_CANDIDATES 2, INPUT 14, PAIRS_EXPANDED 25, REJECTED 2, REJECT_DUPLICATE_CANDIDATE 2, SAME_WORK_PAIRS_SKIPPED 1. J09: ACCEPTED 604, COAUTHOR_PAIR_CANDIDATES 58, COAUTHOR_PAIR_CANDIDATES_OVERSIZE 91, EXACT_IDENTIFIER_GROUPS 12, MATCH_CANDIDATES 23, the rest as A.

D (caps team 5, block 2): J04 EXACT_MATCH_GROUPS 2, EXACT_TRUNCATED_GROUPS 10, OVERSIZE_BLOCKS 10, ACCEPTED 12, UNMATCHED_KEYS 78, max group size 3. J07 and J08 as C. J05: ACCEPTED 254, BLOCKS 23, BLOCK_KEYS 365, BLOCK_MEMBERS 46, DUPLICATE_MEMBERS 74, INPUT 254, OVERSIZE_BLOCKS 35, REKEYED_BLOCKS 35, REKEYED_MEMBERS 117, SINGLETON 128 (no EXACT_GROUP_MEMBERS_COLLAPSED); max AFTER_REKEY 2, BEFORE_REKEY 6, GROUP 6. Histograms arrived = blocked: 1:128, 2:23, 4:32, 8:3. J06: ACCEPTED 23, CANDIDATES 13, DUPLICATE_CANDIDATES 8, INPUT 23, PAIRS_EXPANDED 21, REJECTED 8, REJECT_DUPLICATE_CANDIDATE 8, SAME_WORK_PAIRS_SKIPPED 2. J09: ACCEPTED 604, EXACT_IDENTIFIER_GROUPS 2, EXACT_IDENTIFIER_OVERSIZE_MEMBERS 10, EXACT_IDENTIFIER_TRUNCATED 10, MATCH_CANDIDATES 13, COAUTHOR_PAIR_CANDIDATES 58 (+91 oversize).

### Tier-small chain (run F1)
Wall time per job (s): J01 83, J03 38, J04 35, J07 49, J08 74, J05 69 (rounds 00-02 together; sbt time 61), J06 2254 (37 min), J09 1979 (33 min); TOTAL 4581. Per-round J05 wall times were not recorded, only the whole job.
- J01: ACCEPTED 183,056; AFFILIATION_LINKS 43,342; DETAILS 183,056; EDITOR_ELEMENTS_NOT_EMITTED 0; INPUT 183,056; INSTITUTIONS 19,264; INVALID_IDENTIFIERS 2; MENTIONS 281,190; NON_PERSON_HOMEPAGES 11,371 (DISAMBIGUATION 11,354, GROUP 5, NOSHOW 12); REJECTED 2 (REJECT_INVALID_IDENTIFIER 2); RESEARCHERS 115,340; VENUES 362; WORKS 56,345; WORK_LINKS 171,329.
- J03: ACCEPTED 452,875; INDEX_ENTRIES 325,503; INPUT 452,875.
- J04: ACCEPTED 24,606; EXACT_MATCH_GROUPS 24,606; INPUT 325,503; UNMATCHED_KEYS 251,356; max LARGEST_GROUP_SIZE 76.
- J07: ACCEPTED 56,345; AUTHOR_PAPERS 281,190; COAUTHORS_TRUNCATED 1,685; INPUT 337,535; OVERSIZE_AUTHOR_TEAMS 22; REJECTED 5 (REJECT_REPEATED_AUTHOR_IN_TEAM 5); REPEATED_AUTHOR_NAMES 5; TEAMS 56,345; WORKS_WITHOUT_AUTHORS 27; **max LARGEST_TEAM_SIZE 133**.
- J08: ACCEPTED 56,345; EMITTED_PAIRS 751,715; INPUT 56,345; OVERSIZE_PAIRS 69,106; OVERSIZE_TEAMS 22; **max LARGEST_PAIR_EXPANSION 8,778**; max team 133.
- J05 (all three rounds summed): ACCEPTED 378,587; BLOCKS 22,990; BLOCK_KEYS 419,639; BLOCK_MEMBERS 231,356; DUPLICATE_MEMBERS 27,368; EXACT_GROUP_MEMBERS_COLLAPSED 29,099; INPUT 378,587; OVERSIZE_BLOCKS 27; REKEYED_BLOCKS 27; REKEYED_MEMBERS 41,052; SINGLETON 90,764; **max LARGEST_GROUP_SIZE / BEFORE_REKEY 2,100** (the largest block); max AFTER_REKEY 992; LARGEST_OVERSIZE_BLOCK 0.
- J06: ACCEPTED 22,990; CANDIDATES_EMITTED 15,917,551; DUPLICATE_CANDIDATES 317,506; INPUT 22,990; PAIRS_EXPANDED 16,235,057; REJECTED 317,506 (REJECT_DUPLICATE_CANDIDATE 317,506); SAME_WORK_PAIRS_SKIPPED 1,514.
- J09: ACCEPTED 17,787,685; INPUT 17,787,685; AFFILIATION_LINKS 43,342; AUTHOR_MENTIONS 281,190; AUTHOR_PAPERS 281,190; COAUTHOR_PAIR_CANDIDATES 751,715; COAUTHOR_PAIR_CANDIDATES_OVERSIZE 69,106; EXACT_IDENTIFIER_GROUPS 24,606; INSTITUTIONS 19,264; MATCH_CANDIDATES 15,917,551; MENTION_TEAMS 56,345; RESEARCHERS 115,340; VENUES 362; WORKS 56,345; WORK_LINKS 171,329. J09 completed (no J02).

J05 block-size histograms (bucket upper bound = count). Per round:
- Round 00 (INPUT 337,535, BLOCKS 21,214, OVERSIZE/REKEYED 9, REKEYED_MEMBERS 13,684, SINGLETON 89,358; max BEFORE_REKEY 2,100, AFTER_REKEY 992). Arrived: 1:87,820; 2:9,298; 4:6,400; 8:3,412; 16:1,649; 32:863; 64:521; 128:336; 256:158; 512:81; 1024:29; 2048:13; 4096:1. Blocked: 1:89,358; 2:9,011; 4:5,858; 8:3,063; 16:1,464; 32:812; 64:480; 128:291; 256:140; 512:68; 1024:27; 2048:8; 4096:1.
- Round 01 (re-key; INPUT 13,684, BLOCK_KEYS 27,368, OVERSIZE/REKEYED_BLOCKS 18, REKEYED_MEMBERS 27,368). Arrived: 2048:16; 4096:2. Blocked: 2048:16; 4096:2.
- Round 02 (INPUT 27,368, BLOCKS 1,776, BLOCK_MEMBERS 24,744, DUPLICATE_MEMBERS 27,368, COLLAPSED 1,218, SINGLETON 1,406; max GROUP/AFTER_REKEY 212). Arrived: 1:1,370; 2:588; 4:382; 8:226; 16:180; 32:210; 64:142; 128:72; 256:12. Blocked: 1:1,406; 2:572; 4:390; 8:210; 16:188; 32:210; 64:126; 128:68; 256:12.
- Summed (console): Arrived 1:89,190; 2:9,886; 4:6,782; 8:3,638; 16:1,829; 32:1,073; 64:663; 128:408; 256:170; 512:81; 1024:29; 2048:29; 4096:3. Blocked 1:90,764; 2:9,583; 4:6,248; 8:3,273; 16:1,652; 32:1,022; 64:606; 128:359; 256:152; 512:68; 1024:27; 2048:24; 4096:3.

J06 candidate count vs repair-01: now 15,917,551, repair-01 15,894,873, so +22,678 (+0.14%). I did not diff the candidate sets, so the cause is partly inferred. Expected cause: P4-21 re-keys the collapsed members of a spilled block, so the pairs between them are no longer lost. P4-22 never drops evicted members, so members that used to be dropped now take part in blocks. Both add candidates. Consistent with this, PAIRS_EXPANDED is 16,235,057, DUPLICATE_CANDIDATES (J06 rejects) is 317,506 and SAME_WORK_PAIRS_SKIPPED is 1,514. The repair-01 values of those three counters were not re-read here.

Records and counts of the exact-*/oversize outputs (tier run):
- exact-matches/ (J04): 24,606 records. J09 exact-identifier-groups: 24,606.
- exact-conflicts/, exact-truncated/, oversize-groups/ (J04): directories not created, 0 records. The largest group is 76, which is below the cap 1000, so there was nothing to truncate or conflict (EXACT_TRUNCATED_GROUPS counter absent).
- oversize-blocks/ member count: no directory of that name. J05 writes oversize-block-summaries/: round 00 9 records, round 01 18 records (27 total = OVERSIZE_BLOCKS). REKEYED_MEMBERS total 41,052. J08 oversize-pairs/: 69,106 records. J07 rejects: 5. J06 rejects: 317,506. J01 rejects/invalid_identifier: 2.

non-person-homepages/ (J01): 11,371 records. By publtype: disambiguation 11,354, group 5, noshow 12. The human counted 11,353 disambiguation homepages in tier-small; the job counts 11,354, i.e. 1 more (the hand count is probably off by one or used a slightly different filter; not investigated). RESEARCHERS_EMITTED = 115,340, versus 126,711 in repair-01: the difference is 11,371, exactly the non-person homepages, so 126,711 - 11,371 = 115,340.

J09 outputs: affiliation-links, author-mentions, author-papers, coauthor-pair-candidates, coauthor-pair-candidates-oversize, exact-identifier-groups, institutions, match-candidates, mention-teams, researchers, venues, work-links, works, plus _export-manifest.json and _SUCCESS. Counts are in the J09 counters above. J09 completed in 1979 s (33 min).

## Output paths
- Samples: /home/majorandres/scholarchain/modules/hadoop/target/local-chain/run-{A,B,C,D}/<job>/snapshot=dblp.xml.2026-11-01/run=sc-run-v1-<64 hex: a/b/c/d>/ (_task-stats under snapshot=.../_task-stats/run=.../).
- Tier: /home/majorandres/scholarchain/modules/hadoop/target/tier-chain/run-F1/<job>/snapshot=dblp.xml.2026-11-01/run=sc-run-v1-ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff/ (J05 has round=00/01/02 subdirectories and _task-stats/round=NN/job-summary.json).

## Files under /home/majorandres/scholarchain/modules/hadoop/target/repair-02-runs/
commands-samples.sh, commands-tier.txt, compare-AB.txt, compare-AC.txt, log-A.txt, log-B.txt, log-C.txt, log-D.txt, log-tier-small.txt, status.txt, tier-sha256.txt, tier-start.txt, tier-end.txt
