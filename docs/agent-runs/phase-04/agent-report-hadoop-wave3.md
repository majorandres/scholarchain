STATUS: COMPLETE
OWNER: hadoop-engineer
WORK ORDER: Phase 4, wave 3: local bounded pipeline J01 to J09 via `sbt hadoop/Test/runMain` (runs A, B, C, plus an extra run D), equivalence of A and B, report. Plus the orchestrator addition: fix J05's `excluded` defect with a failing-first test.

FILES CREATED (all under /home/majorandres/scholarchain/modules/hadoop/, untracked; sha256):
- src/test/scala/org/scholarchain/hadoop/BlockSideTablesSpec.scala (55 lines) 35d44637b614f7b9fa27ce8d73039183636e04de3454a12e1ce53099cd754a7b. The J05 defect test.
- src/test/scala/org/scholarchain/hadoop/RunCompare.scala 8ad0b03bfd0918e579c0126a562d35c897655ba482605261e5cd7dd2c4fa762a. Test-scoped comparison tool, run with `hadoop/Test/runMain org.scholarchain.hadoop.RunCompare <baseA> <runIdA> <baseB> <runIdB>`.
- target/wave3/run-chain.sh, ef7b292dce8ca93e5e3c62770681d7a9b8b3f7a8c087ecf812a636332981ce2d. Gitignored driver that runs the nine `sbt hadoop/Test/runMain` commands. It was written with the Write tool, then edited once through Write/Edit and once with `sed -i` (see deviations).
FILES MODIFIED:
- src/main/scala/org/scholarchain/hadoop/BlockingJobs.scala, now fbdd593db50035d15c055585b672f20fea2568bb691bb4d560d9a2b30b77abae (wave-2 value 96180b99...). The only change is the defect fix; the diff is below.
- Plumbing.scala: I changed it and reverted it. Its sha256 is again the wave-2 value 5dec7e78b8d02689e3a0f451c0ce234f6a51cb659eedf89582db091bb355d4ec.
Nothing outside modules/hadoop/** was touched. No tests/**, build.sbt, project/**, core or docs.

## J05 defect: conflict-group members must never be excluded
Fix (the `BlockSideTables.load` hunk):
```
-    val excluded = mutable.HashSet.empty[String]
-    ...read each group:  if (!g.isConflict) { ...drop(1).foreach(m => excluded += m.entityId); guard(...) }
-    new BlockSideTables(venues.toMap, excluded.toSet)
+    val excluded = mutable.HashSet.empty[String]
+    val inConflict = mutable.HashSet.empty[String]
+    ... if (g.isConflict) { g.members.foreach(m => inConflict += m.entityId); guard(inConflict.size, "the exact-conflict table") }
+    ... else { (unchanged: non-first members of each kind into excluded; guard) }
+    new BlockSideTables(venues.toMap, excluded.toSet -- inConflict)
```
Test: `BlockSideTablesSpec` "a member of a conflict group is never excluded, in either reading order". The fixture is a non-conflict group {m1,m2,m3} (m1 represents it) and a conflict group {m2,m9}. It reads them in two directory orders (match files first, then conflict files first) and expects excluded == {m3}.

Failing output before the fix (`/home/majorandres/scholarchain/modules/hadoop/target/wave3/test-before-fix.txt`, sha256 81904f02...):
```
==> X BlockSideTablesSpec.a member of a conflict group is never excluded, in either reading order
BlockSideTablesSpec.scala:46:  assertEquals(excludedWith("a-matches", "b-conflicts"), Set("m3"))
=> Obtained Set("m2", "m3")      Diff: + "m2"
Test run ... finished: 1 failed, 0 ignored, 1 total
```
After the fix (`test-after-fix.txt`, sha256 1f29dd8a...): `Test run ...BlockSideTablesSpec finished: 0 failed, 0 ignored, 1 total`.

Finding: J04 writes conflict groups to `exact-conflicts/`, not to `exact-matches/`. J05 only reads what `--exact-matches` (comma list) names, so the fix has an effect only if the conflict directory is passed too. My driver passes both: `--exact-matches .../exact-matches,.../exact-conflicts`. The README should say so, and the EMR script must do the same. The samples contain no conflict group (no `exact-conflicts` directory exists in J04's output), so the defect never showed in the runs below. The module test is the proof.

## What I ran
Each job ran through the real MapReduce API on the LocalJobRunner. Command form: `sbt "hadoop/Test/runMain org.scholarchain.hadoop.<Job> --snapshot 2026-11-01 --run-id sc-run:v1:<64 hex> --output-base <dir> --max-team-size T --max-block-size B --reducers 2 <job options>"`, with all nine commands in one sbt invocation per run. The "running (fork)" lines in the logs show that sbt forks the JVM.
- `hadoop/runMain` fails with `NoClassDefFoundError: org.apache.hadoop.conf.Configuration`, because Hadoop is `Provided` and not on the Compile run classpath. `hadoop/Test/runMain` works, and I used it. No build change was needed, so there is no H9 block. If you want `runMain` to work, that is a build-engineer change.
- Inputs, exactly:
  - J01: `datasets/samples/dblp/dblp_real_sample.xml,datasets/samples/dblp/dblp_synthetic_sample.xml`
  - J02: `--openalex datasets/samples/openalex/works_sample.jsonl --crossref datasets/samples/crossref/works_sample.jsonl --orcid datasets/samples/orcid/records_sample.jsonl`
  - No network, no AWS, no S3, nothing read under `datasets/raw/`.
- Run IDs: A is `sc-run:v1:` plus 64 `a`, B is plus 64 `b`, C is plus 64 `c`, D is plus 64 `d`.
- Caps: A and B use maxTeamSize 50, maxBlockSize 1000, 2 reducers. C uses team 5, block 3. D uses team 5, block 2. C and D come from `--max-team-size` and `--max-block-size`, not from code changes.
- Output bases: `/home/majorandres/scholarchain/modules/hadoop/target/wave3/run-A`, `run-B`, `run-C`, `run-D`. `git check-ignore -v` shows they are ignored by `.gitignore:2 target/`.
- A, B, C and D were all rerun after my last main-source change (the Plumbing revert) with the final main code. All 9 jobs SUCCEEDED in all four runs.

## Job graph, as it ran (command order)
```
J01 (real + synthetic DBLP) -> works, author-mentions, researchers, venues, institutions, affiliation-links, work-links, source-record-details, rejects/
J02 (OpenAlex, Crossref, ORCID) -> same datasets plus topics/work-topic-links when present; source-record-details
J03 (J01+J02 works, mentions, researchers) -> identifier-index
J04 (J03) -> exact-matches (no exact-conflicts in these samples; oversize-groups in run D)
J07 (J01+J02 works, mentions) -> publication-teams, author-papers, mention-blocking-inputs, work-blocking-inputs
J08 (J07 teams) -> coauthor-pairs, oversize-pairs (C, D), team-stats
J05 (J07 blocking inputs, J01+J02 venues, J04 exact-matches + exact-conflicts) -> round=NN/{blocks,pending,oversize-block-summaries}
J06 (J05 all rounds) -> candidates, rejects/duplicate_candidate
J09 (J01, J02, J04, J06, J07, J08) -> 12 Spark datasets + _export-manifest.json
```
J07, J08, J05, J06 and J09 ran in that order. The wave-2 note "J05 after J04, J07" holds.

## Equivalence of A and B (item 3)
Tool: RunCompare. For every directory that holds data files, in each run, it reads all part files (gzip by extension; `.crc`, `_SUCCESS` and dot-files skipped), sorts the lines and compares line by line. Result: `ALL EQUAL: true (directories compared: 100)`. The directory sets are equal. Evidence: `/home/majorandres/scholarchain/modules/hadoop/target/wave3/compare-AB.txt`.

Masks, exactly (plain text replacement, nothing else):
1. The run's own ID `sc-run:v1:<hex>` becomes `<RUN>`. It appears in each record's `provenance.runId`.
2. The run segment `sc-run-v1-<hex>`, derived only from the run ID, becomes `<RUN>`. It appears in J09's manifest input paths.
3. The local output base directory (`.../run-A` versus `.../run-B`) becomes `<BASE>`. It appears only in `j09/_export-manifest.json` ("inputs" with absolute `file:` paths). This one is a mask I added after my first compare reported the manifest as different. The manifest differed only in the base directory, which is an artifact of my using two base directories. With the same base for both runs, mask 3 would not be needed. I disclose it as a mask, not a finding.
No hash, ID, version, count or ordering is masked. Content versions and conflict text were fixed in wave 2 to exclude the run ID, and they compare equal.

The tool is not vacuous. A against C shows 15 directories as `NO` (`compare-AC-negative-control.txt`, exit 1). Examples: J05 blocks 11 versus 10, J06 candidates 31 versus 22, J08 coauthor-pairs 143 versus 52.

Per output directory, records in A / B / equal. All are equal:
- J01: affiliation-links 1/1 yes; author-mentions 68/68 yes; institutions 1/1 yes; rejects/malformed_xml 1/1 yes; researchers 3/3 yes; source-record-details 33/33 yes; venues 13/13 yes; work-links 59/59 yes; works 30/30 yes
- J02: affiliation-links 35 of 35; author-mentions 24 of 24; institutions 21 of 21; researchers 6 of 6; source-record-details 16 of 16; venues 6 of 6; works 10 of 10 (all yes)
- J03: identifier-index 111/111 yes
- J04: exact-matches 12/12 yes
- J05: round=00/blocks 11/11 yes (only round 0; there are no pending, oversize or reject directories in A and B)
- J06: candidates 31/31 yes (no rejects)
- J07: author-papers 92/92; mention-blocking-inputs 92/92; publication-teams 40/40; work-blocking-inputs 40/40 (all yes)
- J08: coauthor-pairs 143/143; team-stats 2/2 (yes). There is no oversize-pairs directory in A and B, so none was compared.
- J09: manifest (directory ".") 165/165 yes; affiliation-links 36/36; author-mentions 92/92; exact-identifier-groups 12/12; institutions 22/22; match-candidates 31/31; researchers 9/9; venues 19/19; work-links 59/59 (yes). The partitioned datasets have 17 `partition_year=` directories for author-papers, 11 for coauthor-pair-candidates, 18 for mention-teams and 18 for works (about 64 directories). Each is equal in the file. Examples: `coauthor-pair-candidates/partition_year=2025` 55/55, `works/partition_year=2024` 3/3.
- Totals: J09 holds works 40, author-mentions 92, mention-teams 40, author-papers 92, coauthor-pair-candidates 143, match-candidates 31, exact-identifier-groups 12, researchers 9, venues 19, institutions 22, affiliation-links 36, work-links 59.
- The non-@ counters of A and B are identical (the md5 of the counter lines is equal).

## Counters (observed; group `scholarchain`). A = B except where noted. Non-@ counters only; the `@task` counters are listed separately.
Run A (and B, identical), per job:
- J01: INPUT 34, ACCEPTED 33, REJECTED 1, REJECT_MALFORMED_XML 1, WORKS_EMITTED 30, MENTIONS_EMITTED 68, RESEARCHERS_EMITTED 3, VENUES_EMITTED 13, INSTITUTIONS_EMITTED 1, AFFILIATION_LINKS_EMITTED 1, WORK_LINKS_EMITTED 59, DETAILS_EMITTED 33, EDITOR_ELEMENTS_NOT_EMITTED 5
- J02: INPUT 16, ACCEPTED 16, WORKS 10, MENTIONS 24, RESEARCHERS 6, VENUES 6, INSTITUTIONS 21, AFFILIATION_LINKS 35, DETAILS 16
- J03: INPUT 141, ACCEPTED 141, INDEX_ENTRIES 111
- J04: INPUT 111, ACCEPTED 12, EXACT_MATCH_GROUPS 12, UNMATCHED_KEYS 77, LARGEST_GROUP_SIZE 3
- J07: INPUT 132, ACCEPTED 40, TEAMS_EMITTED 40, AUTHOR_PAPERS_EMITTED 92, WORKS_WITHOUT_AUTHORS 5, LARGEST_TEAM_SIZE 11
- J08: INPUT 40, ACCEPTED 40, EMITTED_PAIRS 143, LARGEST_PAIR_EXPANSION 55, LARGEST_TEAM_SIZE 11
- J05: INPUT 132, ACCEPTED 116, BLOCKS_EMITTED 11, BLOCK_KEYS_EMITTED 116, BLOCK_MEMBERS_EMITTED 31, SINGLETON_BLOCKS 85, EXACT_MATCHED_EXCLUDED 16, LARGEST_GROUP_SIZE 5, LARGEST_BLOCK_BEFORE_REKEY 5, LARGEST_BLOCK_AFTER_REKEY 5, LARGEST_OVERSIZE_BLOCK 0
- J06: INPUT 11, ACCEPTED 11, PAIRS_EXPANDED 31, CANDIDATES_EMITTED 31, SAME_WORK_PAIRS_SKIPPED 1
- J09: INPUT 595, ACCEPTED 595, EXPORTED_WORKS 40, AUTHOR_MENTIONS 92, MENTION_TEAMS 40, AUTHOR_PAPERS 92, COAUTHOR_PAIR_CANDIDATES 143, MATCH_CANDIDATES 31, EXACT_IDENTIFIER_GROUPS 12, RESEARCHERS 9, VENUES 19, INSTITUTIONS 22, AFFILIATION_LINKS 36, WORK_LINKS 59

Per-task maxima in A and B (the `@task` counters, with the job prefix and `task_local…_0001_` removed):
- J04: LARGEST_GROUP_SIZE r_000000=3, r_000001=3
- J07: LARGEST_TEAM_SIZE r_000000=11, r_000001=7
- J08: LARGEST_PAIR_EXPANSION m_000000=21, m_000001=55; LARGEST_TEAM_SIZE m_000000=7, m_000001=11

Run C (team 5, block 3). Counters that differ from A:
- J07: COAUTHORS_TRUNCATED 18, OVERSIZE_AUTHOR_TEAMS 3
- J08: EMITTED_PAIRS 52, OVERSIZE_PAIRS 91, OVERSIZE_TEAMS 3 (largest pair expansion still 55, largest team 11)
- J05: INPUT 147, ACCEPTED 131, BLOCKS_EMITTED 12, BLOCK_KEYS_EMITTED 146, BLOCK_MEMBERS_EMITTED 30, SINGLETON_BLOCKS 91, DUPLICATE_MEMBERS 10, EXACT_MATCHED_EXCLUDED 16, OVERSIZE_BLOCKS 3, REKEYED_BLOCKS 3, REKEYED_MEMBERS 15, LARGEST_BLOCK_BEFORE_REKEY 5, LARGEST_BLOCK_AFTER_REKEY 3, LARGEST_OVERSIZE_BLOCK 0
- J06: INPUT 12, PAIRS_EXPANDED 23, CANDIDATES_EMITTED 22, DUPLICATE_CANDIDATES 1, REJECTED 1, REJECT_DUPLICATE_CANDIDATE 1, SAME_WORK_PAIRS_SKIPPED 1
- J09: INPUT 586, ACCEPTED 586, EXPORTED_COAUTHOR_PAIR_CANDIDATES 52, EXPORTED_COAUTHOR_PAIR_CANDIDATES_OVERSIZE 91, EXPORTED_MATCH_CANDIDATES 22
- J01 to J04 are the same as A.
- Reject and oversize directories in C: `j01 rejects/malformed_xml`, `j06 rejects/duplicate_candidate` (1), `j08 oversize-pairs` (91 pairs), `j05 round=00 and round=01 oversize-block-summaries`.

Run D (team 5, block 2; extra run to reach the oversize paths further):
- J04: OVERSIZE_BLOCKS 10 (groups above the cap go to `oversize-groups/`)
- J05: INPUT 201, ACCEPTED 190, BLOCKS 16, BLOCK_KEYS 259, BLOCK_MEMBERS 32, SINGLETON 112, DUPLICATE_MEMBERS 46, EXACT_MATCHED_EXCLUDED 11, OVERSIZE_BLOCKS 21, REKEYED_BLOCKS 21, REKEYED_MEMBERS 69, BEFORE_REKEY 5, AFTER_REKEY 2, LARGEST_OVERSIZE_BLOCK 0
- J06: INPUT 16, PAIRS_EXPANDED 14, CANDIDATES_EMITTED 10, DUPLICATE_CANDIDATES 4, REJECT_DUPLICATE_CANDIDATE 4, SAME_WORK_PAIRS_SKIPPED 2
- J09: EXPORTED_EXACT_IDENTIFIER_OVERSIZE_MEMBERS 10, EXPORTED_MATCH_CANDIDATES 10, plus the J07, J08 oversize counters as in C.

Summary figures:
- Maximum team size: 11 (A, B, C, D). Largest pair expansion: 55.
- Largest blocking group before re-keying: 5 (A, B, C, D). After re-keying: 5 in A and B (nothing re-keyed), 3 in C, 2 in D.
- J05 rounds: 1 in A and B (round=00); 3 in C and 3 in D (round=00, 01, 02).
- J06 PAIRS_EXPANDED versus CANDIDATES_EMITTED: A and B 31 versus 31 (1 same-work pair skipped); C 23 versus 22 (1 duplicate); D 14 versus 10 (4 duplicates, 2 same-work skipped).
- Honest limit: the final oversize terminal output (`oversize-blocks/`, LARGEST_OVERSIZE_BLOCK > 0) did not execute at pipeline level on the samples, in C or D, because every re-keyed block resolved at the next level. The re-key path, the oversize-teams path, the oversize-pairs path, the oversize-groups path and the J05 summary paths did execute. The final `oversize-blocks/` path is covered by BlockingSpec at module level (OVERSIZE_FINAL_BLOCKS=3 in wave 2).

Reject reasons, with counts:
- A and B: `malformed_xml` 1 (J01). Nothing else.
- C: `malformed_xml` 1, `duplicate_candidate` 1 (J06).
- D: `malformed_xml` 1, `duplicate_candidate` 4.

## Counter totals against `mapreduce.job.counters.max` (default 120)
- Run LocalJobRunner reports TOTAL_LAUNCHED_MAPS and TOTAL_LAUNCHED_REDUCES as 0, so task counts are not observable that way.
- I measured the counter totals with a temporary instrumentation (all groups, built-in plus `scholarchain`), then reverted it. It changed counter maps that tests/** compare (ADV-8.05 failed with the instrumentation in; see Deviations), so it is not in the final code. Observed values are in the saved logs `log-*-instrumented.txt`.
- Per job, runs A, B, C, D (total counters in the job, including the `@task` ones, and the `scholarchain` group alone): J01 43 (13), J02 39 (9), J03 33 (3), J04 36 (6), J07 37 (7), J08 37 (7), J05 45 (15) in A and B and 48 (18) in C and D, J06 35 (5) in A and 38 (8) in C and D, J09 44 (14) in A and 45 or 46 in C and D. Maximum 48 is below 120.
- The per-task `@task` counters are the part that grows with tasks. With 2 reducers or 2 maps that is a few counters. On EMR, a J08 with many map tasks, or J04 and J07 with many reducers, could pass 120 unless `mapreduce.job.counters.max` is raised. That remains the open EMR risk (H8).

## Task counts and partitions (derived, not directly observed)
- Reducers: every job ran with `--reducers 2`. The final part-file counts in run A: J01 15, J02 14, J03 2, J04 2, J05 2, J06 2, J07 8, J08 4, J09 114 (gzip files, including `partition_year=` splits; the lazy output creates no empty parts).
- Observed task IDs from the `@task` counters: J04 reduce tasks r_000000 and r_000001; J07 r_000000 and r_000001; J08 map tasks m_000000 and m_000001 (two input parts).
- I do not have exact map counts for the other jobs; the logger is the SLF4J NOP, so Hadoop's job log is not visible.
- Wall clock per job: not available in the Hadoop log. The sbt per-command totals in the logs are about 2 to 4 s each (J01 cold start 15 s, J09 4 s) and include the forked JVM start. One of them printed "-3 s", a clock glitch in sbt's own timer.

## Provenance (item 6): first line of one J09 file per dataset, run A
All carry `provenance` = {sourceDataset, snapshot "2026-11-01", sourceRecordId, runId "sc-run:v1:aaaa…", policyVersion, schemaVersion 1}:
- works/partition_year=1964: workId dblp:conf/dac/GordonO64; sourceDataset dblp; sourceRecordId conf/dac/GordonO64; policyVersion hadoop-j01-dblp-extract-v1
- author-mentions: workId doi:10.1145/1327452.1327492; crossref; sourceRecordId 10.1145/1327452.1327492; hadoop-j02-source-normalize-v1
- mention-teams/partition_year=1964: dblp; conf/dac/GordonO64; hadoop-j07-publication-team-v1
- author-papers/partition_year=1964: dblp; conf/dac/GordonO64; hadoop-j07-publication-team-v1
- coauthor-pair-candidates/partition_year=1964: dblp; conf/dac/GordonO64; hadoop-j08-coauthor-pair-expansion-v1
- exact-identifier-groups: scholarchain; sourceRecordId doi:10.1038/nature14539; hadoop-j04-exact-identifier-join-v1
- match-candidates: scholarchain; sourceRecordId rk1|0|sutskever|i (the blocking key); hadoop-j06-candidate-join-v1
- researchers: researcherId dblp:homepages/52/2073; dblp; sourceRecordId homepages/52/2073; hadoop-j01-dblp-extract-v1
- venues: venueId openalex:S103482838; openalex; sourceRecordId W2163605009; hadoop-j02-source-normalize-v1
- institutions: institutionId openalex:I185261750; openalex; W2163605009; hadoop-j02-source-normalize-v1
- affiliation-links: orcid; sourceRecordId 0000-0002-1992-2684; hadoop-j02-source-normalize-v1
- work-links: dblp:books/synthetic/Doe18; dblp; hadoop-j01-dblp-extract-v1
- `_export-manifest.json`: schemaVersion 1, snapshot, runId, policyVersion hadoop-j09-graph-candidate-export-v1, matchDecisionsIncluded false, datasets with records and input paths.

Each dataset's provenance policyVersion names the job that made the record, not J09. J09 only copies the validated line.

## Output paths
`/home/majorandres/scholarchain/modules/hadoop/target/wave3/run-{A,B,C,D}/<job>/snapshot=2026-11-01/run=sc-run-v1-<64 hex of the run>/`. Job directories: j01-dblp-extract, j02-source-normalize, j03-exact-identifier-index, j04-exact-identifier-join, j05-blocking-key (`round=NN/…`), j06-candidate-join, j07-publication-team, j08-coauthor-pair-expansion, j09-graph-candidate-export. Rejects are under `<job>/…/rejects/<reason>/`.

## Logs (item 7), all under /home/majorandres/scholarchain/modules/hadoop/target/wave3/
Final-code logs and results:
- log-A.txt ee8056f4b6dffebe8c11fd0e428dbb9525783722700c5cf89124ce9f6d50f911
- log-B.txt 3910b62dc5633a7b111d42fa1a5f194c72f6f0fc4495da6f41b424e1c0430dd3
- log-C.txt 10788ce09d5df1e6b51233df8056f22bf39f7ebf7b752a9578b3cb269937e073
- log-D.txt e36866a8ac12264434e858c1e099ad17b99131ecd85ee0da1514a494cd91d32d
- compare-AB.txt bfea372d5cf6731d62ce7e9ada8ceb74b3d7fc9823512b382ca66ff736b5ba41
- compare-AC-negative-control.txt 7baf61db7c2ea77669eaed238731bf95ba652bcf84a8fa367e759bf77159a332
- check.txt (final `sbt check`) cea8d4d7c3468b0783cde85bd95553a3ecdd5fd5c701ba313725435bf978abd7
- test-before-fix.txt 81904f029c7b311c39399ce4703b129f592d8415dd2336729fd8ccfa526f14fa
- test-after-fix.txt 1f29dd8a358ef9e059f3d2970b5c1c1d05f1ec0c3dca4c16df7b3914c1a0b788
- run-chain.sh ef7b292dce8ca93e5e3c62770681d7a9b8b3f7a8c087ecf812a636332981ce2d
Earlier instrumented logs (counter totals): log-A-instrumented.txt 9d206716a920103dd2f8bf89759c4350085138512592b1526ef6518458500473, plus log-B/C/D-instrumented.txt, compare-AB-instrumented.txt, compare-AC-instrumented.txt, and check-instrumented-FAILED.txt 209892b3cd180c664c3d8c46e21c3783ca8e8747836af535f8265934a648bd3e.

## COMMANDS RUN (observed)
- `sbt "hadoop/runMain …"`: failed (NoClassDefFoundError, see above). Then `bash …/run-chain.sh LABEL HEX TEAM BLOCK` with `hadoop/Test/runMain` for A, B, C, D, twice (instrumented, then final).
- `sbt "hadoop/Test/runMain org.scholarchain.hadoop.RunCompare …"` for A versus B and A versus C.
- `sbt "hadoop/testOnly …BlockSideTablesSpec"` before and after the fix; `sbt hadoop/scalafmt hadoop/Test/scalafmt hadoop/Test/compile`.
- `sbt check` three times. The first was before the instrumentation revert and FAILED (below). The final one, after my last main-source change (the revert), passed.
- Read-only: ls, find, grep, zcat, sha256sum, git check-ignore, git diff --no-index.

## TEST RESULTS
Final `sbt check`, run after the Plumbing revert, the fix, and the formatting (`/home/majorandres/scholarchain/modules/hadoop/target/wave3/check.txt`): the run completed with `[success] Total time: 316 s`, no failures. Counts from it:
- core: 142 passed on Scala 3 and 142 on Scala 2.12 (through sparkAnalytics)
- entityResolutionKeys: 54 passed
- integrationTests: 121 passed, 0 failed
- hadoop: 132 passed, 0 failed (131 from wave 2 plus BlockSideTablesSpec)
- scalafmtCheck passed.

The first `sbt check` (with the temporary counter instrumentation) failed: `PipelineDeterminismSpec ADV-8.05` (every counter equal across reducer counts) saw SCHOLARCHAIN_COUNTER_COUNT 9 versus 10, because `@task` counters vary with the task count. I reverted the instrumentation instead of changing tests/**. That log is `check-instrumented-FAILED.txt`.

## VALIDATION RESULTS
- J01 to J09 ran through the real MapReduce API, 36 job executions plus J05 rounds, all SUCCEEDED.
- A versus B: 100 directories, all logically equal, with the masks listed. No hidden difference was found, so no determinism defect was found.
- Oversize team, pair, group and re-key paths executed at pipeline level (C, D). The final `oversize-blocks/` output did not (see above).
- Defect fix has a failing-first test.
- Provenance on every J09 dataset sample.

## ASSUMPTIONS
- `hadoop/Test/runMain` counts as "started through sbt" under H1. A fresh JVM is forked by sbt.
- Two output base directories (run-A, run-B) were used, so the base path is masked. The manifest is not byte-identical for that reason only.
- Run D (block cap 2) is an addition beyond the order. It is not part of the A and B pair.

## RISKS
- The `mapreduce.job.counters.max` risk for many tasks remains (EMR smoke run, H8).
- J05 only excludes/blocks correctly if the conflict directory is passed to it (`--exact-matches <matches>,<conflicts>`). The README and the EMR step must say so. I did not edit README.md in this wave.
- Phase 5 still has no path for `oversize-blocks/` remnants (unchanged from wave 2).
- The pipeline-level `oversize-blocks/` terminal path is untested at pipeline level on these samples.
- `scalafmt` ran once more after runs A to D and before the final `sbt check` (`fmt2.txt` shows one "Formatting" line). The format-only change cannot alter behavior, but the BlockingJobs.scala hash above is the formatted file that `sbt check` tested.

## DEVIATIONS (every shell write)
1. `bash run-chain.sh … > log-X.txt 2>&1` and `sbt … > compare-*.txt`, `check*.txt`, `fmt*.txt`, `test-*.txt`: redirects to literal paths under `target/wave3/`.
2. `sed -i` on `run-chain.sh` (Test/runMain) once, before the first successful run. The later change (adding the exact-conflicts path) was made with Edit.
3. `rm -rf` of my own output directories `run-A`, `run-B`, `run-C`, `run-D` and old logs (twice), `mv` of the instrumented logs to `*-instrumented.txt`. All inside `target/wave3/`. One `rm -rf` form was blocked by the guard (a `$W` variable target) and one attempt was blocked for a relative path after `cd`. I reran each with literal absolute paths and did not work around anything.
4. One accidental no-op `python3 -` with an empty heredoc (printed nothing, wrote nothing).
5. Hook blocks hit: a `$W` variable in a redirect (W4/X1), a grep pattern containing the word `set` (K2 false positive), a Python snippet with `set` (not run). All were my command construction; none concerned a protected file.
6. `kill` of my own stuck wait-loop processes. No background process of mine is running now (only the sbt server JVM that the sbt client leaves, if any; I started no other).

## MANUAL ACTION REQUIRED
- Archive the files in `/home/majorandres/scholarchain/modules/hadoop/target/wave3/` listed above, plus `git diff --no-index /dev/null` of BlockSideTablesSpec.scala and RunCompare.scala, and `git diff --no-index /dev/null modules/hadoop/src/main/scala/org/scholarchain/hadoop/BlockingJobs.scala` for the whole file (the directory is untracked).
- README.md should state that J05's `--exact-matches` must include the J04 `exact-conflicts` directory. I did not edit it; I can in a follow-up.
- Optional, build-engineer: make `hadoop/runMain` work (Hadoop on the Compile run classpath), if you want the H1 command form literally.
- Policy items you excluded (duplicated-author reject, representative-key expansion) were not touched.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer on the whole Phase 4 diff, then the human gate. The EMR smoke run (H8) stays a pending gate item.
