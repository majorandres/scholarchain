STATUS: COMPLETE (work A to D done). `sbt check` exits 1 only because 8 integrationTests defect tests flipped, as the order expected. Nothing else fails. The `.claude/.last-test-run` marker was not updated, because check stops at integrationTests. Once test-engineer converts those 8 tests, check should pass.
OWNER: hadoop-engineer
WORK ORDER: Phase 4, wave 2. (A) switch to the core records and add the typed enrichment records; (B) fix test-engineer's defects 1 to 7; (C) implement J05, J06 and J09; (D) README for all nine jobs.

FILES CREATED (all under /home/majorandres/scholarchain/modules/hadoop/, all untracked; path, lines, sha256):
- src/main/scala/org/scholarchain/hadoop/BlockingJobs.scala, 594, 96180b99319f7fcf15ee442326567921a971e6b98d3cb316c3776049c422029e (J05)
- src/main/scala/org/scholarchain/hadoop/CandidateJoinJob.scala, 273, 40a704c42ba3e4775b97f45b5f81b88cb085e994484725c3c5d0b123e5b9618e (J06)
- src/main/scala/org/scholarchain/hadoop/GraphCandidateExportJob.scala, 403, b723871e46af5fe27c88f5b5b92a9a0474ac9a1ad514d6ed7dee3a7dfde93cdf (J09)
- src/main/scala/org/scholarchain/hadoop/SideInputs.scala, 64, f99b39b7b970afeb9899090183424384636e8eae756b5673242bd18f7eb980c5
- src/test/scala/org/scholarchain/hadoop/BlockingSpec.scala, 416, 4a9c750a78fb162a0e502c5cfe1638ca8c3b9e491e53a906833f15908d36e253
- src/test/scala/org/scholarchain/hadoop/ExportSpec.scala, 352, 349b25e07853b0597d397db345fae4102316567cb28040b5b73a85a87a34fe38
- src/test/scala/org/scholarchain/hadoop/DblpDefectJobSpec.scala, 151, 8813470c1673d8eeaa68c449997507afc832cefdbcacee4b1b869df25d66d7e9
- src/test/scala/org/scholarchain/hadoop/dblp/DblpMarkupSpec.scala, 256, d6f5138ae18553928601544598c22fe1cfa30dc4fb08f30e48524b4dd93591fd

FILES MODIFIED (all untracked, wave-1 files; path, lines, sha256):
- README.md, 297, 745da78e29a3fb36d035fcc1d33e14ccee90c2fb7b76f5e5644e0d9d20f4c385
- src/main/scala/org/scholarchain/hadoop/Bundles.scala, 197, aa73e108068e039f7ccd16c5c0e39a0447f083506d45cc6d71cdd50304d957b0
- .../DblpExtractJob.scala, 201, bbb9bc646adacc2a7deee406eec8c6b8482cdb40eddadfeae5479ac4606f4caf
- .../ExactIdentifierJobs.scala, 444, 8ccffe3ca7fec5d8aa9bcae4fddc0828b3cb6b27fd708ae6ffc1ab7095d5c2f5
- .../HadoopRecords.scala, 251, 33db5000d47eda85d57c963cfc370dd7a32f1a7492023dc23e6dec9a49888b9c
- .../Params.scala, 123, 2b1f4d361466c8900217a302cf8f138122bcf0b259ed37cca3fbb9dc74a945f8
- .../Plumbing.scala, 383, 5dec7e78b8d02689e3a0f451c0ce234f6a51cb659eedf89582db091bb355d4ec
- .../SourceNormalizeJob.scala, 114, b44bd69bdb583bcbab80692d37d9c1565302a56bf105023b408c5f65aa371440
- .../SourceNormalizers.scala, 636, 8136d8992785f7e9953f80c85ae31f3248672323330b4849237ce1155f279c3b
- .../TeamAndPairJobs.scala, 580, 0c670ab7167435becc1cc4277c537635ac5b72d9968e30c67ca59b6f8abea6dc
- .../dblp/DblpEntities.scala, 111, 8981d51fe610010e498154dd32700b6aa729c21f873fbf5c6c21c1b0ca3ff6c9
- .../dblp/DblpMapping.scala, 348, 13344e0cd7d6c95cde6232bb5c243c34713d61a76bde15a3819729cc04617d56
- .../dblp/DblpRecordScanner.scala, 547, cc1f8ca06252b5bb3bfe3d4f08e11911c91159b5ed4e870913301944e3c6ba21
- .../dblp/DblpXmlInputFormat.scala, 182, e61e63a3b7a2c477d39b798253589d88b8c6254a2546f79c2b56cd1b30037094
- src/test/.../ExactIdentifierSpec.scala, 319, 5759be8518e9111c74c5f880d29de94001efd830a7cc5e915eb48e5a183041bd
- src/test/.../PipelineSpec.scala, 346, 68fd069d02ed74c686ecf86f7bba89f2dc50bec0336fcb7a98fe0fef79c979bb
- src/test/.../SourceNormalizeSpec.scala, 345, 1c91186baad41802793c5dbbf6488bc388946ea3c4f9b91690e999720bbacc3f
- src/test/.../UnitSpec.scala, 232, c8d486d5563a21bc81ee9a81cd54667a583dcb3e203b60a59f4e2f06a9940ed4
- src/test/.../dblp/DblpMappingSpec.scala, 172, 56fe28f71d3aaed93a4a91f0e1f45b163f87129aeef6bcae0de362d11216e511
Unchanged from wave 1: Cli.scala, DblpParser.scala, the DTD resource, fixture_teams.xml, TestSupport.scala, DblpInputFormatSpec, DblpParserSpec, DblpExtractJobSpec, DblpInputJobSpec.

Archive new files with `git diff --no-index /dev/null <file>`. Full `git diff` of tracked files I changed: empty. `git status` shows only `?? modules/hadoop/` and the prior `?? tests/`. I wrote nothing outside modules/hadoop/**, and I did not touch tests/**, build.sbt or project/**.

COMMANDS RUN (all observed):
- `sbt hadoop/compile`, `sbt hadoop/Test/compile`.
- `sbt hadoop/test` (131 passed). `sbt "hadoop/testOnly ...BlockingSpec"` and `...ExportSpec`.
- `sbt hadoop/scalafmt hadoop/Test/scalafmt`.
- `sbt 'set integrationTests / Test / javaOptions += "-Dscholarchain.showDefects=true"' 'integrationTests/testOnly MalformedXmlSpec MissingFieldsSpec SplitBoundarySpec PipelineDeterminismSpec'`: 74 passed, 0 failed. The 8 defect tests ran as real assertions and pass.
- `sbt check` twice (the second after my last source change); same result both times.
- Read-only: sha256sum, wc, find, git status, grep.

DEVIATIONS (shell or sbt writes):
1. `sbt hadoop/scalafmt` and `hadoop/Test/scalafmt` reformatted my own files (accepted).
2. I redirected sbt output with `>` to files in the session scratchpad (showdefects.log, check1.log, check2.log).
3. I wrote one small note file in the scratchpad with a heredoc. It was pointless, outside the repo, and unused.
4. I ran one no-op `python3 -` heredoc that printed a string and wrote nothing.
No repository file was written through the shell.

TEST RESULTS (final `sbt check`, run after my last source change):
- scalafmtCheck: passed.
- core: 142 passed on Scala 3, and 142 on Scala 2.12 (through sparkAnalytics).
- entityResolutionKeys: 54 passed.
- hadoop: 131 passed, 0 failed. Wave 1 had 82.
  - New suites: BlockingSpec 11, ExportSpec 8, DblpMarkupSpec 17, DblpDefectJobSpec 6.
  - Changed: PipelineSpec now 10, SourceNormalizeSpec 11, DblpMappingSpec 8.
- integrationTests: 121 run, 113 passed, 8 failed.
- Every one of the 8 failures is "expected failure but test passed", i.e. a `defect(...)` test flipping:
  1. MalformedXmlSpec ADV-1.26 (CDATA entity)
  2. MalformedXmlSpec ADV-1.27 (`</article>` in CDATA)
  3. MalformedXmlSpec ADV-1.28 (forged record in CDATA)
  4. MalformedXmlSpec ADV-1.29 (unterminated comment)
  5. MissingFieldsSpec ADV-3.19 (INVALID_YEARS)
  6. SplitBoundarySpec ADV-7.10 (split inside a comment)
  7. PipelineDeterminismSpec ADV-8.08 (run-dependent version and conflict text)
  8. PipelineDeterminismSpec ADV-8.10 (team-stats task ID)
- With `-Dscholarchain.showDefects=true`, all 74 tests of MalformedXmlSpec, MissingFieldsSpec, SplitBoundarySpec and PipelineDeterminismSpec pass, so each defect assertion now holds.
- Other integrationTests suites pass: DuplicateIdentifierSpec 15, GiantTeamSpec 11, CommonNamesSpec 7, UnicodeEntitySpec 14, and the rest.
- The marker was not updated, because `check` stops at integrationTests. Remaining failures: none that are mine.

VALIDATION RESULTS:
Defects fixed, and the module test that covers each. These tests fail without the fix:
- The new tests use new APIs (MappingNote.counter, RecordFrame.markup, ownFrom, ContentVersion) and do not compile against the old code.
- test-engineer's tests show the original failures.
- I did not revert the code to watch them fail.
1. CDATA in entity substitution.
   - Fix: `DblpEntities.substitute` copies `<![CDATA[...]]>` unchanged.
   - Tests: DblpMarkupSpec "an entity inside a CDATA section is literal text...", "the parser gives the CDATA text as it is...", DblpDefectJobSpec "CDATA: an entity inside it stays literal...".
2. Scanner and CDATA (early record end, forged record).
   - Fix: `DblpRecordScanner` copies CDATA and comments inside a record whole (`bodyMarkup`).
   - Tests: DblpMarkupSpec "`</article>` inside a CDATA section does not end the record", "a record inside a CDATA section is text, not a record", "a comment inside a record can hold `</article>`...", and the J01 test above.
3. Unterminated `<!--` swallowing records.
   - Fix: markup is bounded by `scholarchain.dblp.input.maxMarkupBytes` (default 64 KiB). Markup with no end inside the bound is replayed as plain text, so the next records are read. A notice frame becomes the reject `unterminated_markup` with counter `UNTERMINATED_MARKUP`.
   - Tests: DblpMarkupSpec "records after an unterminated comment are read, and the comment is reported once", "an unterminated declaration is reported...", "a comment longer than the markup limit...", "the record reader flags an unterminated comment with a marked frame"; DblpDefectJobSpec "an unterminated comment: the records after it are read...".
4. INVALID_YEARS.
   - Fix: `MappingNote` has a `counter` field. A year problem increments INVALID_YEARS. An empty author increments the new EMPTY_AUTHOR_ELEMENTS.
   - Tests: DblpMappingSpec "ee, url and crossref become typed WorkLinks...; the year and author notes count"; DblpDefectJobSpec "INVALID_YEARS counts the year problems only".
5. Split inside a comment, CDATA or DOCTYPE.
   - Fix: an uncompressed split starts `lookBehindBytes` (default 256 KiB) before its start and does not return frames before `start` (`ownFrom`). Markup state is therefore exact, and output does not depend on split points.
   - Tests: DblpMarkupSpec checks every byte offset of comment, DOCTYPE and CDATA documents, an unterminated-comment document, and a comment longer than the limit. It also shows the phantom record returns with look-behind 0, and runs the record reader at every offset. DblpDefectJobSpec "a split that starts inside a comment gives the output of the unsplit read" runs J01 with 40-byte splits.
6. Version and conflict hash with the run ID inside.
   - Fix: `ContentVersion.of(mdate, runId, parts)` hashes JSON with the run ID removed, in DBLP and in J02.
   - Tests: DblpMappingSpec "the version of a record does not depend on the run ID", SourceNormalizeSpec "the version of a normalized record...", DblpDefectJobSpec "two copies with one mdate and different content: same winner and same reject in every run" and "two identical copies: the duplicate reject names the same version in every run".
7. J08 team-stats task ID.
   - Fix: the source record ID is `team-stats:<input file name>@<split start>`.
   - Test: PipelineSpec "team-stats carries no Hadoop task ID and is equal in two runs".

Work A (core records):
- Removed the local copies: MentionTeam, TeamMember, AuthorPaperRecord, IdentifierIndexEntry, ExactIdentifierGroup, GroupMember, OversizeGroupMember, SourceRecordDetails, `HadoopSchema.Version` and `JobParams.pathSafe`.
- The jobs use core's records and validators. Output paths use `HadoopConfig.jobOutputPath` with the real run ID.
- Wire output of unchanged records is identical. Exceptions:
  - the new J07 output directories;
  - details no longer carry `note:affiliation`, `authorship:N:institution` or `affiliation_names`.
- Typed records from J01 and J02:
  - `Institution` and `AffiliationLink`: DBLP `www` `note type="affiliation"`; OpenAlex authorship institutions (ID, name, country); Crossref author affiliations; ORCID affiliation names.
  - `Topic` and `WorkTopicLink` (with score): OpenAlex `topics` and `concepts`.
  - `WorkLink`: DBLP `ee`, `url` and `crossref`.
  - No abstract and no raw affiliation field is carried.
- J07 also writes `mention-blocking-inputs/` and `work-blocking-inputs/` (Hadoop-local), the input of J05.

Work C (J05, J06, J09):
- J05 is a chain of MapReduce rounds, because a re-key needs a shuffle. Round `NN` writes `round=NN/{blocks,pending,oversize-blocks,oversize-block-summaries,rejects}`.
- J05 and J06 call only entityResolutionKeys (`BlockingKeys.ResearcherV1` and `WorkV1`, `MatchFeatures.prepare`, `researcherFeatures`, `workFeatures`).
- A secondary sort (composite key plus `BlockGroupingComparator`) keeps copies of one member adjacent. This fixed a nondeterminism I found while testing: duplicate copies of a re-keyed member changed the oversize counts between reducer counts.
- The reducer buffers at most `maxBlockSize` + 1 members; a giant group is streamed.
- J09 is the export, with a hash-partitioned and year-partitioned layout and an optional match-decisions input. Details are under "Job graph" and "Output paths" below.

Work D: `/home/majorandres/scholarchain/modules/hadoop/README.md` is rewritten for J01 to J09. Each job has input format, key and value, mapper output, combiner, partitioner, reducer input and output, counters, reject conditions, expected reducers, S3 prefixes as configuration keys, codec, idempotency and test fixture. It also has the J01 to J09 job graph, common rules and a known-limits section.

ASSUMPTIONS:
- J05 blocks only the smallest mention and the smallest work of each J04 exact-match group (`EXACT_MATCHED_EXCLUDED` counts the rest). Conflict groups are not used, so all their members are blocked. Overflow members of a truncated group are blocked.
- J06 does not pair two mentions of one work (`scholarchain.j06.skipSameWorkPairs`, default true; `SAME_WORK_PAIRS_SKIPPED`). This is a structural rule, not match policy, but entity-resolution-engineer should confirm it.
- A pair found under several blocking keys keeps the byte-order smallest key as its `blockingKey`. The other copies go to `rejects/duplicate_candidate/`.
- J05 reads venue names and exact-matched IDs as map-side tables (cap `scholarchain.j05.maxSideTableEntries`, default 5,000,000; the task fails above it).
- J09 includes the source dataset in the natural key of venues, topics, institutions and researchers, so a venue described by two sources keeps both records with their provenance.
- Hadoop-local records (not in core): `BlockingInput`, `BlockMember`, `BlockEntry`, `BlockRecord`, `OversizeBlockMember`, `OversizeBlockSummary`, `ExportManifest`, `TeamStats`, `RejectRecord`, `ExtractBundle`. None of them is consumed outside this module. Spark reads only the J09 datasets, which are core records.
- The S3 prefixes are the existing core keys `storage.prefixes.raw` and `storage.prefixes.hadoop` under `storage.dataBucket`. I could not add Hadoop-level keys to core's HOCON. The Hadoop-level keys are `scholarchain.j05.*`, `scholarchain.j06.*`, `scholarchain.j09.input.<dataset>` and `scholarchain.dblp.input.*`, documented in the README.

RISKS:
- bzip2 splits have no look-behind, so a block boundary inside markup can still read a phantom record. DBLP dumps have no markup inside records. I tested uncompressed splits only. Documented.
- Per-task maxima are counters named `NAME@<task>`. Hadoop's default limit is 120 counters per job. A J08 run with many map tasks would exceed it on EMR unless `mapreduce.job.counters.max` is raised. This predates wave 2 and needs checking in the EMR smoke run (H8).
- J06 computes the features of every pair of a block in the mapper, up to `maxBlockSize` * (`maxBlockSize` - 1) / 2 per block. At the provisional cap of 1000 that is 499,500 pairs per block. Measure this in wave 3.
- A member in several oversize groups is re-keyed once per group. Copies are removed in the next round (`DUPLICATE_MEMBERS`), but the extra shuffle volume grows with the number of keys of the level (up to 8 at the coauthor level).
- Records that end in `oversize-blocks/` are not compared by J06. Phase 5 must decide what happens to common-name and common-title remnants.
- The local-FS `.crc` files appear in output directories under the LocalJobRunner. Readers must ignore them (the tests do).
- The caps 50 and 1000 are still provisional (human decision at the gate).
- The DTD resource is still not byte-identical to the pinned file (trailing whitespace; wave-1 note). A shell `cp` by the human is optional.
- Not run: EMR, S3, network (H11), the raw dump, and the wave-3 local pipeline.

MANUAL ACTION REQUIRED:
- Route the 8 flipped defect tests to test-engineer for conversion to normal tests. The tests' own text names the defects.
- Optional: the human copies the pinned DTD over the resource (wave-1 note).
- Confirm the same-work-pair rule with entity-resolution-engineer.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none. No build change was needed, and the forked 2 GiB test JVM from build-engineer was enough.
NEXT GATE: test-engineer converts the 8 defect tests and reruns `sbt check`; then wave 3 (local pipeline J01 to J09 twice) and code-reviewer.

## Job graph
```
DBLP XML --J01--> works, author-mentions, researchers, venues, institutions, affiliation-links, work-links, source-record-details
OpenAlex/Crossref/ORCID JSONL --J02--> works, author-mentions, researchers, venues, institutions, topics, work-topic-links, affiliation-links, source-record-details
J01+J02 works/mentions/researchers --J03--> identifier-index --J04--> exact-matches, exact-conflicts, oversize-groups
J01+J02 works/mentions --J07--> publication-teams, author-papers, mention-blocking-inputs, work-blocking-inputs
publication-teams --J08--> coauthor-pairs, oversize-pairs, team-stats
J07 blocking inputs + J01/J02 venues + J04 exact-matches --J05 (rounds 0..4)--> blocks, oversize-blocks, oversize-block-summaries
J05 blocks (all rounds) --J06--> candidates (MatchCandidate)
J01, J02, J04, J06, J07, J08 (+ optional match decisions) --J09--> Spark export datasets + _export-manifest.json
```

Key-value contracts (full tables per job in the README):
| Job | Mapper output key / value | Partitioner | Reducer in -> out |
|---|---|---|---|
| J05 | `<blocking key>\u0000<entity ID>` / `BlockEntry {kind, level, member}`; round 0 reads J07 `mention-blocking-inputs` and `work-blocking-inputs`, later rounds read `pending/` | `NaturalKeyPartitioner` on the blocking key; secondary sort by entity ID; `BlockGroupingComparator` | all members of one key -> one `BlockRecord` in `blocks/` if 2..maxBlockSize members; if oversize, members go to `pending/` (re-keyed with `refine`) or `oversize-blocks/`, plus a summary |
| J06 | `<left ID>\u0000<right ID>` (canonical byte order) / `MatchCandidate` with `f1.` features | `NaturalKeyPartitioner` on the left ID | all candidates of one pair -> the one with the smallest blocking key in `candidates/`; others to `rejects/duplicate_candidate/` |
| J09 | `<natural key>\u0000<dataset>` / `<output directory>\u0000<line>`; the line has passed core's validator | `NaturalKeyPartitioner` on the natural key (hash over all reducers) | all copies of one record -> `<dataset>[/partition_year=<year>]/part-r-NNNNN.gz`; duplicates and conflicts to rejects |

Partition counts: `numReducers` per job (default 2, from `hadoop.numReducers`); J05 uses it in every round. J09 writes one gzip part per reducer per dataset, plus `partition_year=` directories for works, mention-teams, author-papers, coauthor-pair-candidates and coauthor-pair-candidates-oversize (null year in `partition_year=__HIVE_DEFAULT_PARTITION__`).

## Counters (observed in my tests, group `scholarchain`; wave-1 counters unchanged)
- J05, low-cap fixture (maxBlockSize 5, 4 rounds; 88 inputs: 32 works, 56 mentions):
  - ACCEPTED_RECORDS=154 and INPUT_RECORDS=154 (88 round-0 inputs plus 66 re-keyed)
  - BLOCKS_EMITTED=10, BLOCK_MEMBERS_EMITTED=47, BLOCK_KEYS_EMITTED=198, SINGLETON_BLOCKS=50
  - DUPLICATE_MEMBERS=14
  - OVERSIZE_BLOCKS=10, OVERSIZE_FINAL_BLOCKS=3, OVERSIZE_MEMBERS=21
  - REKEYED_BLOCKS=7, REKEYED_MEMBERS=66
  - MISSING_KEY=1, REJECTED_RECORDS=1, REJECT_MISSING_BLOCKING_KEY=1
  - LARGEST_GROUP_SIZE=24, LARGEST_BLOCK_BEFORE_REKEY=24, LARGEST_BLOCK_AFTER_REKEY=5, LARGEST_OVERSIZE_BLOCK=7
  - I derived these numbers by hand before running.
- J05, same fixture with maxBlockSize 1000 (1 round): BLOCKS_EMITTED=3, BLOCK_MEMBERS_EMITTED=38, BLOCK_KEYS_EMITTED=87, SINGLETON_BLOCKS=49, LARGEST_BLOCK_BEFORE_REKEY=24, LARGEST_BLOCK_AFTER_REKEY=24, OVERSIZE_*=0, MISSING_KEY=1.
- J06, low-cap blocks: INPUT_RECORDS=10, ACCEPTED_RECORDS=10, PAIRS_EXPANDED=89, CANDIDATES_EMITTED=70, DUPLICATE_CANDIDATES=19, REJECT_DUPLICATE_CANDIDATE=19.
  - The 70 distinct pairs equal an independent oracle over the year buckets.
- J06, maxBlockSize 1000: INPUT_RECORDS=3, PAIRS_EXPANDED=318, CANDIDATES_EMITTED=318.
  - 276 of these pairs are the Wei Wang block, 21 are the "Same Author" mentions, and 21 are the "Editorial" works.
- J06, same-work test: SAME_WORK_PAIRS_SKIPPED=3 and CANDIDATES_EMITTED=0 with the rule on. CANDIDATES_EMITTED=3 with it off.
- J09 on the samples (INPUT_RECORDS=595, ACCEPTED_RECORDS=595, no rejects):
  - EXPORTED_WORKS=40, EXPORTED_AUTHOR_MENTIONS=92, EXPORTED_MENTION_TEAMS=40, EXPORTED_AUTHOR_PAPERS=92
  - EXPORTED_COAUTHOR_PAIR_CANDIDATES=143, EXPORTED_EXACT_IDENTIFIER_GROUPS=12, EXPORTED_MATCH_CANDIDATES=31
  - EXPORTED_RESEARCHERS=9, EXPORTED_VENUES=19, EXPORTED_INSTITUTIONS=22, EXPORTED_AFFILIATION_LINKS=36, EXPORTED_WORK_LINKS=59
- J09 with decisions (one valid line, one duplicate, one malformed): EXPORTED_MATCH_DECISIONS=1, DUPLICATE_RECORDS=1, SCHEMA_FAILURES=1.
- J01 on the unterminated-comment document: INPUT_RECORDS=4, ACCEPTED_RECORDS=3, REJECTED_RECORDS=1, UNTERMINATED_MARKUP=1.
- J01 year/author document: INVALID_YEARS=1, EMPTY_AUTHOR_ELEMENTS=2, REJECT_INVALID_VALUE=3.
- Largest team: 12 in the fixture, 11 in the real sample; 300 in test-engineer's giant-team test.
- Largest pair expansion: 66 (fixture), 55 (real sample), 44,850 (the 300-author test).
- Largest blocking group: before re-keying 24 ("Wei Wang", `rk1|0|wang|w`); after re-keying 5 (the cap). Largest oversize remnant: 7.
- Oversize paths executed:
  - 21 members went to `oversize-blocks/`: 7 works `last_level_oversize` at level 3, and 14 mention copies `no_finer_key` at level 2.
  - 66 members were re-keyed over 4 rounds.

## Output paths
`<base>/<job>/snapshot=<snapshot>/run=sc-run-v1-<hex>/` (the run segment from core's `HadoopConfig.runSegment`). The job directories are:
- `j01-dblp-extract`, `j02-source-normalize`, `j03-exact-identifier-index`, `j04-exact-identifier-join`, `j07-publication-team`, `j08-coauthor-pair-expansion`.
- J05 `j05-blocking-key/.../round=NN/{blocks,pending,oversize-blocks,oversize-block-summaries,rejects/<reason>}/`.
- J06 `j06-candidate-join/.../{candidates,rejects/<reason>}/`.
- J09 `j09-graph-candidate-export/.../<dataset>[/partition_year=<year>]/part-r-NNNNN.gz`, `rejects/<reason>/` and `_export-manifest.json`.
Subdirectories hold gzip JSON-lines parts. `<base>` comes from `scholarchain.hadoop.outputBase`, or from the bucket plus the hadoop prefix (configuration keys, no literal bucket).
