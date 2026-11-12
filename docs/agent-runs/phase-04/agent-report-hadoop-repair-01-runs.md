STATUS: COMPLETE (Part 1 done and `sbt check` passed. Part 2 ran. The tier-small smoke run stopped at the 60-minute limit during J09; J01 to J06 finished.)
OWNER: hadoop-engineer
WORK ORDER: Phase 04 repair-01, Wave D. Part 1: P4-3 no fallback, README "conflict first" for J04, `sbt check`. Part 2: reruns A to D on the samples, and the P4-15 tier-small smoke run.

FILES CREATED
- /home/majorandres/scholarchain/modules/hadoop/scripts/run-tier-chain.sh (new driver for the DBLP-only chain, with a wall time per job)
- Run outputs under /home/majorandres/scholarchain/modules/hadoop/target/ (gitignored, not source): local-chain/run-{A,B,C,D}/, tier-chain/run-T1/, and repair-01-runs/ (listed at the end)

FILES MODIFIED (all under /home/majorandres/scholarchain/modules/hadoop/)
- src/main/scala/org/scholarchain/hadoop/SnapshotLabels.scala
- src/main/scala/org/scholarchain/hadoop/DblpExtractJob.scala
- src/main/scala/org/scholarchain/hadoop/Params.scala
- src/main/scala/org/scholarchain/hadoop/Cli.scala
- src/test/scala/org/scholarchain/hadoop/SnapshotLabelsSpec.scala
- src/test/scala/org/scholarchain/hadoop/TestSupport.scala
- src/test/scala/org/scholarchain/hadoop/UnitSpec.scala
- README.md

COMMANDS RUN
- `sbt "hadoop/testOnly *SnapshotLabelsSpec"` before the change.
- `sbt hadoop/scalafmt`, `sbt hadoop/Test/scalafmt`.
- `sbt check`, four times: the first three failed, the fourth passed.
- Part 2 runs: see commands-samples.sh and commands-tier.txt.
- Part 2 also used sha256sum, zcat, wc, ls and du for read-only counting.

TEST RESULTS
- Before the change, the new test "P4-3 repair-01: a programmatic J01 run with no label refuses, with no fallback" failed: `expected exception of type IllegalArgumentException but body evaluated successfully`. SnapshotLabelsSpec: 1 failed of 9.
- `sbt check` first failed on scalafmt. A `/**` inside a comment in Params.scala opened a nested comment; I fixed the comment, then ran `scalafmt`.
- The second run failed on a leftover `KRequireLabels` read in `JobParams.fromConf`, which I removed.
- The third run failed with about 45 tests across 8 suites, which had relied on the fallback. `TestSupport.params` now carries `"dblp" -> "dblp.xml.2026-11-01"`. The "refuse" tests remove that label first.
- The fourth `sbt check` passed with exit 0 after the last source change. Pass totals seen: 145, 54, 167 and 126, with 0 failed (the last two lines show only the 145 and 54 projects). No scalafmt or deprecation errors.

VALIDATION RESULTS
- A versus B: `ALL EQUAL: true (directories compared: 101)`. The summed counters of A and B are identical (same md5).
- A versus C (negative control): `DIRECTORY SETS DIFFER`. Only in A: `j09.../coauthor-pair-candidates/partition_year=2025`. Only in C: `j08.../oversize-pairs`, `j05 round=00/oversize-block-summaries`, `j05 round=02/blocks`, `j05 round=01/pending`, `j05 round=00/pending`, `j05 round=01/oversize-block-summaries`, `j06.../rejects/duplicate_candidate`, `j09.../coauthor-pair-candidates-oversize/partition_year=2024` and `=2025`. Line differences follow. The control differs as it should. The tool exits 1.
- Tier-small sha256 was 4f923f3adc2bb2802136316667ebc443584afde921985b800cc0b139ede5f128 before the run. The file was only read.

ASSUMPTIONS
- Run IDs: A is 64 `a`, B is 64 `b`, C is 64 `c`, D is 64 `d`, tier is 64 `e`. A and B use caps 50 and 1000. C uses caps 5 and 3. D uses caps 5 and 2. All use 2 reducers. This matches wave 3.
- "oversize-blocks/" in the work order maps to J05's `round=NN/oversize-block-summaries/`; there is no directory of that name.

RISKS
- The tests under tests/ still pass `requireLabels = true` (tests/adversarial/AdvSupport.scala:137). I cannot edit tests/. Removing the field would break `integrationTests`. So the field stays as an ignored, `@deprecated` no-op in `JobParams`, with a comment. The orchestrator should send test-engineer one line: drop `.copy(requireLabels = true)`. After that I can delete the field.
- J06 on tier-small took 30 minutes 49 seconds: 15.9 million candidates, about 1.5 GB of gzip output, on the LocalJobRunner. J09 reads all of it and did not finish in 26 minutes. Without a change to J09 or the candidate volume, a real-scale local run does not fit in 60 minutes.
- `LARGEST_OVERSIZE_BLOCK` is 0 while `OVERSIZE_BLOCKS` is 27, because every oversize block was re-keyed into blocks within the cap. This is correct behaviour, but the counter name is easy to misread.
- Tier-small J06 counted 294,828 `DUPLICATE_CANDIDATES`, rejected as `duplicate_candidate`. That is 1.8% of the 16.19 million pairs expanded.

MANUAL ACTION REQUIRED
- The orchestrator archives modules/hadoop/target/repair-01-runs/.
- Route the `requireLabels` removal in tests/ to test-engineer.
- Decide whether J09 at 15.9 million candidates needs follow-up (a human decision on the P4-15 outcome).

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none. The `requireLabels` item is a follow-up to test-engineer, not a blocker.

NEXT GATE: review of the repair-01 hadoop change against HEAD 45d7747, with the tier-small J09 result recorded.

DEVIATIONS (shell writes)
- `mkdir -p modules/hadoop/target/repair-01-runs`.
- The `sbt hadoop/scalafmt` and `sbt hadoop/Test/scalafmt` runs rewrote 3 source files: 2 files on the first run, 1 file on the second, and 2 more on the third.
- All run outputs, log redirects and `run-*` directories under modules/hadoop/target/ came from sbt or shell redirects.
- `kill` of the forked J09 JVM (PID 1649196) to stop the run at the limit.
- Source files were changed only with Edit and Write. The scripts and the commands-*.sh/txt files were created with Write.

PART 1 DIFF (the modules/hadoop tree is untracked, so these are the hunks)
- SnapshotLabels.forDblpInputs: with no labels and no `dblp` source label it now returns `Left("no snapshot label for the DBLP input (give --input-snapshots, one label per --input)")`. The `if (params.requireLabels) ... else Right(List.fill(inputs.size)(params.snapshot))` fallback is gone. The comment is updated.
- DblpExtractMapper.labelOf: the `else if (n == 0 && !params.requireLabels) params.snapshotOf(SourceType.Dblp)` line is removed. A split with no label now throws `IllegalStateException`.
- DblpExtractJob.configure scaladoc updated.
- Params.scala:
  - `requireLabels` is now `@deprecated("no effect: J01 and J02 always require labels (P4-3)", ...)`.
  - `KRequireLabels`, its `conf.setBoolean` and its `fromConf` read are removed.
  - `snapshotOf` doc updated.
- Cli.jobParams no longer sets `requireLabels = true`.
- Tests:
  - SnapshotLabelsSpec has the new test "a programmatic J01 run with no label refuses, with no fallback". It checks both `configure` and `run` throw "no snapshot label".
  - The refuse test removes the `dblp` label from its parameters.
  - TestSupport.params adds `"dblp" -> "dblp.xml.2026-11-01"`.
  - UnitSpec drops the `assert(p.requireLabels)` line.
- README.md: new paragraph "Precedence: a conflict comes first (P4-20)". The order is:
  1. A group whose kept members clash goes to `exact-conflicts/`, also when over the cap, with `truncated=true` and the full `memberCount`.
  2. Otherwise a group over the cap goes to `exact-truncated/`.
  3. Otherwise `exact-matches/`.

  It says `exact-truncated/` holds only over-cap groups with no clash among the kept members, that only `exact-matches/` is must-link, and that J05 never collapses conflict or truncated members.

PART 2.1 RUN RESULTS (samples, real and synthetic DBLP plus 3 enrichment, each with its manifest label)
All nine jobs SUCCEEDED in A, B, C and D. B equals A, so only A is shown. The format is counter = value.

J01 (same in all four runs): ACCEPTED_RECORDS 34, AFFILIATION_LINKS_EMITTED 1, DETAILS_EMITTED 34, EDITOR_ELEMENTS_NOT_EMITTED 5, INPUT_RECORDS 34, INSTITUTIONS_EMITTED 1, MENTIONS_EMITTED 72, RESEARCHERS_EMITTED 3, VENUES_EMITTED 14, WORKS_EMITTED 31, WORK_LINKS_EMITTED 59.

J02 (same in all four runs): ACCEPTED_RECORDS 16, AFFILIATION_LINKS_EMITTED 35, DETAILS_EMITTED 16, INPUT_RECORDS 16, INSTITUTIONS_EMITTED 21, MENTIONS_EMITTED 24, RESEARCHERS_EMITTED 6, VENUES_EMITTED 6, WORKS_EMITTED 10.

J03 (same in all four runs): ACCEPTED_RECORDS 146, INDEX_ENTRIES 112, INPUT_RECORDS 146.

J04:
- A, B and C: EXACT_MATCH_GROUPS 12, ACCEPTED_RECORDS 12, INPUT_RECORDS 112, UNMATCHED_KEYS 78. `_task-stats/` maximum LARGEST_GROUP_SIZE 3.
- D (caps 5 and 2): EXACT_MATCH_GROUPS 2, EXACT_TRUNCATED_GROUPS 10, OVERSIZE_BLOCKS 10, ACCEPTED_RECORDS 12, INPUT_RECORDS 112, UNMATCHED_KEYS 78. Maximum LARGEST_GROUP_SIZE 3.
- No exact-conflicts in any run.

J07:
- A and B: ACCEPTED_RECORDS 41, AUTHOR_PAPERS_EMITTED 96, INPUT_RECORDS 137, REJECTED_RECORDS 1, REJECT_REPEATED_AUTHOR_IN_TEAM 1, REPEATED_AUTHOR_NAMES 1, TEAMS_EMITTED 41, WORKS_WITHOUT_AUTHORS 5. Maximum LARGEST_TEAM_SIZE 11.
- C and D: the same, plus COAUTHORS_TRUNCATED 18 and OVERSIZE_AUTHOR_TEAMS 3.

J08:
- A and B: ACCEPTED_RECORDS 41, EMITTED_PAIRS 149, INPUT_RECORDS 41. Maximums LARGEST_PAIR_EXPANSION 55, LARGEST_TEAM_SIZE 11.
- C and D: ACCEPTED_RECORDS 41, EMITTED_PAIRS 58, OVERSIZE_PAIRS 91, OVERSIZE_TEAMS 3, INPUT_RECORDS 41. Maximums LARGEST_PAIR_EXPANSION 55, LARGEST_TEAM_SIZE 11.

J05:
- A and B: ACCEPTED_RECORDS 137, BLOCKS_EMITTED 11, BLOCK_KEYS_EMITTED 137, BLOCK_MEMBERS_EMITTED 31, EXACT_GROUP_MEMBERS_COLLAPSED 13, INPUT_RECORDS 137, SINGLETON_BLOCKS 93. Maximums, 2 tasks: LARGEST_BLOCK_AFTER_REKEY 5, LARGEST_BLOCK_BEFORE_REKEY 5, LARGEST_GROUP_SIZE 5, LARGEST_OVERSIZE_BLOCK 0.
- C: ACCEPTED_RECORDS 152, BLOCKS_EMITTED 12, BLOCK_KEYS_EMITTED 167, BLOCK_MEMBERS_EMITTED 30, DUPLICATE_MEMBERS 10, EXACT_GROUP_MEMBERS_COLLAPSED 13, INPUT_RECORDS 152, OVERSIZE_BLOCKS 3, REKEYED_BLOCKS 3, REKEYED_MEMBERS 15, SINGLETON_BLOCKS 99. Maximums, 6 tasks: AFTER_REKEY 3, BEFORE_REKEY 5, GROUP_SIZE 5, OVERSIZE_BLOCK 0.
- D: ACCEPTED_RECORDS 251, BLOCKS_EMITTED 21, BLOCK_KEYS_EMITTED 359, BLOCK_MEMBERS_EMITTED 42, DUPLICATE_MEMBERS 72, EXACT_GROUP_MEMBERS_COLLAPSED 1, INPUT_RECORDS 251, OVERSIZE_BLOCKS 35, REKEYED_BLOCKS 35, REKEYED_MEMBERS 114, SINGLETON_BLOCKS 130. Maximums, 6 tasks: AFTER_REKEY 2, BEFORE_REKEY 5, GROUP_SIZE 5, OVERSIZE_BLOCK 0.

J06:
- A and B: ACCEPTED_RECORDS 11, CANDIDATES_EMITTED 31, INPUT_RECORDS 11, PAIRS_EXPANDED 31, SAME_WORK_PAIRS_SKIPPED 1.
- C: ACCEPTED_RECORDS 12, CANDIDATES_EMITTED 22, DUPLICATE_CANDIDATES 1, INPUT_RECORDS 12, PAIRS_EXPANDED 23, REJECTED_RECORDS 1, REJECT_DUPLICATE_CANDIDATE 1, SAME_WORK_PAIRS_SKIPPED 1.
- D: ACCEPTED_RECORDS 21, CANDIDATES_EMITTED 12, DUPLICATE_CANDIDATES 7, INPUT_RECORDS 21, PAIRS_EXPANDED 19, REJECTED_RECORDS 7, REJECT_DUPLICATE_CANDIDATE 7, SAME_WORK_PAIRS_SKIPPED 2.

J09:
- A and B: ACCEPTED_RECORDS 612, EXPORTED_AFFILIATION_LINKS 36, AUTHOR_MENTIONS 96, AUTHOR_PAPERS 96, COAUTHOR_PAIR_CANDIDATES 149, EXACT_IDENTIFIER_GROUPS 12, INSTITUTIONS 22, MATCH_CANDIDATES 31, MENTION_TEAMS 41, RESEARCHERS 9, VENUES 20, WORKS 41, WORK_LINKS 59, INPUT_RECORDS 612.
- C: ACCEPTED_RECORDS 603, COAUTHOR_PAIR_CANDIDATES 58, COAUTHOR_PAIR_CANDIDATES_OVERSIZE 91, EXACT_IDENTIFIER_GROUPS 12, MATCH_CANDIDATES 22; the other exported counts are as in A.
- D: ACCEPTED_RECORDS 603, COAUTHOR_PAIR_CANDIDATES 58, COAUTHOR_PAIR_CANDIDATES_OVERSIZE 91, EXACT_IDENTIFIER_GROUPS 2, EXACT_IDENTIFIER_OVERSIZE_MEMBERS 10, EXACT_IDENTIFIER_TRUNCATED 10, MATCH_CANDIDATES 12; the other exported counts are as in A.

Wave-3 comparison: the A/B/C/D picture is the same as wave 3. A and B are equivalent, and C differs. The directory count is 101, where wave 3 had 100, because J01/J02 now emit one more directory. The run snapshot is now `dblp.xml.2026-11-01`, and each record carries its input's manifest label. The wave-3 counters were not re-diffed line by line.

PART 2.2 TIER-SMALL RESULTS (J01, J03, J04, J07, J08, J05, J06 finished; J09 stopped)

Job graph: J01 -> J03 -> J04 and J07 -> J08, then J05 (blocking inputs, `venues`, `--j04-output`) -> J06 -> J09 (no `--j02`). Input: the tier-small bz2 file (splittable). Label `dblp.xml.2026-11-01`, default caps 50 and 1000, 2 reducers, run ID `sc-run:v1:` plus 64 `e`.

Wall time:
| Job | Seconds |
|---|---|
| J01 | 72 |
| J03 | 24 |
| J04 | 23 |
| J07 | 38 |
| J08 | 56 |
| J05 | 47 |
| J06 | 1849 (30 min 49 s) |
| J09 | not finished; killed after 26 min at 17:14:50 UTC (exit 143) |

J01 to J05 took 4 min 20 s, and J06 added 30 min 49 s. The run was started at 16:13:49 UTC and stopped at 61 minutes.

Counters:
- J01: ACCEPTED_RECORDS 183056, AFFILIATION_LINKS_EMITTED 43342, DETAILS_EMITTED 183056, EDITOR_ELEMENTS_NOT_EMITTED 0, INPUT_RECORDS 183056, INSTITUTIONS_EMITTED 19264, INVALID_IDENTIFIERS 2, MENTIONS_EMITTED 281190, REJECTED_RECORDS 2, REJECT_INVALID_IDENTIFIER 2, RESEARCHERS_EMITTED 126711, VENUES_EMITTED 362, WORKS_EMITTED 56345, WORK_LINKS_EMITTED 171329.
- J03: ACCEPTED_RECORDS 464246, INDEX_ENTRIES 336875, INPUT_RECORDS 464246.
- J04: ACCEPTED_RECORDS 24606, EXACT_MATCH_GROUPS 24606, INPUT_RECORDS 336875, UNMATCHED_KEYS 262728. Maximum LARGEST_GROUP_SIZE 76. No conflict or truncated counters appear.
- J07: ACCEPTED_RECORDS 56345, AUTHOR_PAPERS_EMITTED 281190, COAUTHORS_TRUNCATED 1685, INPUT_RECORDS 337535, OVERSIZE_AUTHOR_TEAMS 22, REJECTED_RECORDS 5, REJECT_REPEATED_AUTHOR_IN_TEAM 5, REPEATED_AUTHOR_NAMES 5, TEAMS_EMITTED 56345, WORKS_WITHOUT_AUTHORS 27. Maximum LARGEST_TEAM_SIZE 133.
- J08: ACCEPTED_RECORDS 56345, EMITTED_PAIRS 751715, INPUT_RECORDS 56345, OVERSIZE_PAIRS 69106, OVERSIZE_TEAMS 22. Maximums LARGEST_PAIR_EXPANSION 8778 and LARGEST_TEAM_SIZE 133.
- J05: ACCEPTED_RECORDS 373646, BLOCKS_EMITTED 22828, BLOCK_KEYS_EMITTED 409757, BLOCK_MEMBERS_EMITTED 229308, DUPLICATE_MEMBERS 24074, EXACT_GROUP_MEMBERS_COLLAPSED 29528, INPUT_RECORDS 373646, OVERSIZE_BLOCKS 27, REKEYED_BLOCKS 27, REKEYED_MEMBERS 36111, SINGLETON_BLOCKS 90736. Maximums, 6 tasks: LARGEST_BLOCK_AFTER_REKEY 992, LARGEST_BLOCK_BEFORE_REKEY 1893, LARGEST_GROUP_SIZE 1893, LARGEST_OVERSIZE_BLOCK 0.
- J06: ACCEPTED_RECORDS 22828, CANDIDATES_EMITTED 15894873, DUPLICATE_CANDIDATES 294828, INPUT_RECORDS 22828, PAIRS_EXPANDED 16189701, REJECTED_RECORDS 294828, REJECT_DUPLICATE_CANDIDATE 294828, SAME_WORK_PAIRS_SKIPPED 1450.
- J09: no counters, because it was stopped.

Largest values:
- Largest team: 133.
- Largest pair expansion: 8778 (= 133 x 132 / 2).
- Largest block: 1893 before re-keying (`rk1|0|wang|y`), 992 after.

J04 output sizes (uncompressed lines / gzip bytes):
| Directory | Records | Size |
|---|---|---|
| `exact-matches/` | 24606 | 2,709,077 gzip (18,995,131 raw) |
| `exact-conflicts/` | 0 | empty |
| `exact-truncated/` | 0 | empty |
| `oversize-groups/` | 0 | empty |

The largest group (76) is below the cap of 1000, so nothing was over the cap and nothing clashed.

J05 oversize:
- There are 9 round-00 summaries for blocks over 1000, with 12,037 members in total, and 18 round-01 summaries.
- Each has `oversizeMembers` 0; every block fit the cap after re-keying (maximum 992 after). So the `oversize-blocks` member count beyond the cap is 0.
- REKEYED_MEMBERS 36,111 = 3 x 12,037, for 27 oversize blocks in 3 rounds. The 9 are researcher blocks: liu|y, li|j, li|y, wang|j, wang|x, wang|y, wang|z, zhang|j, zhang|y.

`oversize-pairs/` (J08): 69,106 pair lines for 22 teams over 50, 1,988,812 gzip bytes (39,702,816 raw). `coauthor-pairs/` holds 751,715 pairs (50,292,922 gzip, 424,966,961 raw).

Comparison with the dataset report (56,345 works, 22 teams over 50, largest team 133). All of these match:
| Check | Report | Run |
|---|---|---|
| Works | 56,345 | 56,345 |
| Teams over 50 | 22 | 22 |
| Largest team | 133 | 133 |
| Works without authors | 27 | 27 |
| Researchers | 126,711 | 126,711 |
| Coauthor pairs | 751,715 | 751,715 |
| Oversize pairs | 69,106 | 69,106 |

J01 INPUT_RECORDS is 183,056, which is the works plus the homepages. J04 produced 24,606 exact groups, consistent with ORCID-bearing homepage persons joined to mentions. P4-6's "about 22" is exactly 22. There is no unexplained difference.

Saved paths (all under /home/majorandres/scholarchain/modules/hadoop/target/repair-01-runs/):
- commands-samples.sh
- commands-tier.txt
- compare-AB.txt
- compare-AC.txt
- log-A.txt
- log-B.txt
- log-C.txt
- log-D.txt
- log-tier-small.txt
- status.txt
- tier-sha256.txt
- tier-start.txt

The script copies are /home/majorandres/scholarchain/modules/hadoop/scripts/run-local-chain.sh (unchanged) and /home/majorandres/scholarchain/modules/hadoop/scripts/run-tier-chain.sh. `status.txt` shows A, B, C and D exit 0, AB exit 0, AC exit 1 (expected), and tier exit 1 (stopped).

Output paths (gitignored):
- /home/majorandres/scholarchain/modules/hadoop/target/local-chain/run-{A,B,C,D}/
- /home/majorandres/scholarchain/modules/hadoop/target/tier-chain/run-T1/{j01..j08}
