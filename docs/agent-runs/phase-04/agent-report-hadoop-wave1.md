STATUS: BLOCKED-ON
OWNER: hadoop-engineer
WORK ORDER: Phase 4, wave 1. J01 DblpExtractJob, J02 SourceNormalizeJob, J03 ExactIdentifierIndexJob, J04 ExactIdentifierJoinJob, J07 PublicationTeamJob, J08 CoauthorPairExpansionJob, under decisions H1 to H11.

Read this first. All six jobs are implemented, run as real MapReduce on the LocalJobRunner, and `sbt check` passes. The BLOCKED-ON is for domain-engineer only. It does not stop wave 2 from starting, but it must be decided before J09 or Spark read these outputs. No build change is needed (H9 does not apply). The items are below under BLOCKED-ON OWNER.

FILES CREATED (all under modules/hadoop/; no tracked file was modified; path, lines, sha256):
- README.md, 200, 3804c1b3bf610c7e7667483f23fd8e23daa308cc1e6489a161269fd2ee5aae49
- src/main/resources/dblp/dblp-2023-06-28.dtd, 368, e7f065ac1b0cb78e35804a6bfe151f1896a0ce12540b16a6e50684d4bf44a51f
- src/main/scala/org/scholarchain/hadoop/Bundles.scala, 119, 1b657c81e3b9fae23a808066993ecb1ceaefe6eefd3e306bcd5b647e5f4549ce
- .../hadoop/Cli.scala, 71, ba3164f3af01804c3f17dd412e820b87e2542291f0568e34e1e729d74c4e3424
- .../hadoop/dblp/DblpEntities.scala, 100, ca265e77f9cad0b84fb6879053e626d020617bd87dcd3485953e01a3ecef2764
- .../hadoop/dblp/DblpMapping.scala, 279, 8c53abb94a5e5cbed97c370a0d20b5a492e350f24f42d4cf77926c950b9d1fa5
- .../hadoop/dblp/DblpParser.scala, 181, 178e78d4a73690f306a9d19560948fb860f6802c53b61df1ea2cc867d6364993
- .../hadoop/dblp/DblpRecordScanner.scala, 332, f98aafe587c9fbcaa8f067a1b15c2be49c70c5852e0e67165f41dfec921bfbb5
- .../hadoop/dblp/DblpXmlInputFormat.scala, 148, f83ac5c3ee77673b3645b4c207aef90283ba5b92a0d2c8c608962d652679501c
- .../hadoop/DblpExtractJob.scala, 194, 667a45dd63ca5d508fa9c62c14931a701061e54e8fa80b32c6525de4fa1a3b77
- .../hadoop/ExactIdentifierJobs.scala, 411, ac92dc76a2d8ecb49f8bcbd96a34f12f8c85e41322b72ba48d7262dace93ecd2
- .../hadoop/HadoopRecords.scala, 214, 155ff8082097584da741e5136d678a3cfd69c6c9db110549d53ab372a5fd9957
- .../hadoop/Params.scala, 130, d76e74b99cfac480198ec450da3aeb7e4898097f28f6ca9912c9519f4ba15bb9
- .../hadoop/Plumbing.scala, 339, e5da1025af25d29b865ceb38102b3d0d65219f7839dd8f5a34fe858c9723a723
- .../hadoop/SourceNormalizeJob.scala, 124, ec5f2be90186f1245d0043619d22c7a631cf74a35e741e83a8adcaeba941cace
- .../hadoop/SourceNormalizers.scala, 454, 1dcc188553e1f3fbd2f273c3326da994a199ce07a2218b9e42aa454632f6cf4b
- .../hadoop/TeamAndPairJobs.scala, 495, 246510d63a74a01bfda5e3717728bdb953408dc2b8a41dd83deda4a1c70b7fba
- src/test/resources/dblp/fixture_teams.xml, 22, 710590a84fb7df4f355c9107efdffbc075f2092748230098086590417b853625
- src/test/scala/org/scholarchain/hadoop/dblp/DblpInputFormatSpec.scala, 274, b3a2bdc01fc116b81ce6ecb527e8c9f190b10a500bfbfe41d880df1aa2468026
- .../dblp/DblpMappingSpec.scala, 115, ae22af24b55fe973a7b97fc0f26a24915d21fb19ddadea8d475aa17018065b88
- .../dblp/DblpParserSpec.scala, 191, 88a1f2f386a2da925305e99b5613da4ddaef9208527d70d14ef1e8094024b179
- .../hadoop/DblpExtractJobSpec.scala, 106, 0ee3f0fdb2d4aa587364aeb026f3fdca58bc6ce739a80c5361f346b57da60b0d
- .../hadoop/DblpInputJobSpec.scala, 190, ad0ee0e25bc139c70aa7b5609785ccea21a3b414588278ff2048bf0f2c4d972a
- .../hadoop/ExactIdentifierSpec.scala, 296, 320e242e8a476a3f926c3fcb010ab5c5782532b8f712ffe35d70175aaebe9f49
- .../hadoop/PipelineSpec.scala, 296, a878975f77425870be38f087a8619d21a2c9ce9a0e30c15e7e1acf99f2f7452a
- .../hadoop/SourceNormalizeSpec.scala, 270, 992b79a05d93d8943a0d08240c8b4a60f3148df5d7f6b73d72706ebf8ac7c1e6
- .../hadoop/TestSupport.scala, 128, ed0f69397c349633488d39dc4e0c72b1e65a5d45ef6c744f949791921d576304
- .../hadoop/UnitSpec.scala, 222, 82298618f0758a2c2714c16a77dc3ce93331e5d906a6a66682554b2e00bdbd84
(Archive with `git diff --no-index /dev/null <file>`. Ignore the gitignored modules/hadoop/target/.)
FILES MODIFIED: none. Full `git diff` of tracked files I changed: empty.

COMMANDS RUN (all observed):
- `sbt hadoop/compile`, `sbt "hadoop/testOnly ..."` (many module-scoped runs), `sbt hadoop/scalafmt hadoop/Test/scalafmt`, `sbt hadoop/assembly check`.
- Read-only: sha256sum, wc, diff, sed (stdout only), grep, cat, find, git status.

DEVIATIONS (shell or sbt writes, by rule 8):
1. One `python3 -I -` stdin script rewrote two files I had written: dblp/DblpMapping.scala (removed a helper object, renamed calls) and Plumbing.scala (added `object Json`). That is a shell write.
2. `sbt hadoop/scalafmt hadoop/Test/scalafmt` reformatted my own sources. sbt's formatter wrote them, as domain-engineer did in wave 0.
3. The guard blocked three of my read-only commands as false positives. I changed the command each time and did not work around the guard:
   - a `grep` with `set` inside its pattern (K2);
   - a shell `for ... "$f"` loop (X1);
   - one more `sbt ... | grep` pipe with `\(` in the pattern (K2).

TEST RESULTS (observed):
- `sbt check` passed, run after my last source change (together with `hadoop/assembly`). It printed "Test marker updated after 9 passing test tasks".
- hadoop: Passed 82, Failed 0.
  - By suite: DblpInputFormatSpec 13, DblpParserSpec 15, DblpMappingSpec 6, DblpExtractJobSpec 2, DblpInputJobSpec 8, PipelineSpec 8, SourceNormalizeSpec 8, ExactIdentifierSpec 8, UnitSpec 14.
- Other modules in the same run:
  - core 118 on each Scala version (cross-build).
  - entityResolutionKeys 54, from entity-resolution-engineer's files; it compiled and passed when I ran check.
  - scalafmtCheck passed.
- `sbt hadoop/assembly` built modules/hadoop/target/scala-3.3.9/scholarchain-hadoop-0.1.0-SNAPSHOT.jar (10 MB, Scala 3 library included). I did not run `sbt packageJobs`, which also builds the Spark jar.
- Hadoop runs unforked under sbt on Java 17 with no add-opens. No H9 build change is needed.

VALIDATION RESULTS (what the tests show):
- Real MapReduce: every job ran through `Job.waitForCompletion` on the LocalJobRunner. Each uses MultipleOutputs, explicit partitioning, gzip output and DefaultCodec map-output compression. No local collections stand in for MapReduce.
- Record boundaries (H2): `DblpRecordScanner` finds records by tag, never by line.
  - Glued records (`</x><x ...>` on one line) are read. All ten DTD types are read. `<booktitle>` and `<bookmark>` are not mistaken for `<book>`.
  - Self-closing records, `>` inside an attribute value, and comments are handled.
  - An unterminated record is flagged and the next record is still read. An oversize record is flagged and not buffered.
  - Every split offset, 1 to size-1, of the real sample (23 records), the synthetic sample (11) and a glued-records file reads each record exactly once.
    - The scan runs in memory over every offset, plus the Hadoop reader at every 331st offset.
    - Splits of 3 to 17 pieces were also checked.
  - bzip2 (CBZip2OutputStream, 100 KB blocks, 4000 and 3000 records):
    - `.xml.bz2` is splittable. Six split sizes read each record exactly once.
    - A J01 job with 4+ splits reads all 3000 records.
  - `.xml.gz` is one split, in an input-format test and in a J01 job. A raw 0xFC byte decodes as U+00FC.
- Entities come from the bundled DTD (65 general entities), with no network.
  - Substitution happens before a StAX parser with DTD and external entities off.
  - An undeclared entity rejects the record as `malformed_xml`.
  - The DTD can also be supplied as a file (`--dtd`).
- Pair fixtures, hand-checked: 1 author gives 0 pairs, 2 give 1, 3 give exactly {0,1}, {0,2}, {1,2}, 4 give 6, 10 give 45, 12 give 66, 50 give 1225.
  - Endpoints are mention IDs in canonical byte order, and positions travel with their mention (checked against J01's mentions).
  - A repeated author name is two mentions and gives no self-pair.
- Low-cap fixture (maxTeamSize 3, run with a 12-author team and a 4-author team):
  - the oversize path ran: 72 pairs went to `oversize-pairs/`, `OVERSIZE_TEAMS`=2, `OVERSIZE_PAIRS`=72, `EMITTED_PAIRS`=10;
  - normal plus oversize pairs equal the uncapped 82 pairs, so nothing is dropped.
- J04 low-cap: with maxBlockSize 2, a group of 5 kept the 2 smallest members, wrote 3 to `oversize-groups/`, marked the group `truncated`, and set `OVERSIZE_BLOCKS`=1.
- Rerun equivalence: J01, J07 and J08 on the fixture, J02, and J03/J04 were each run twice with two different run IDs.
  - Sorted records are equal with the run ID masked, and the counters are equal.
  - J01 with 1 reducer instead of 2 gives the same logical works.
- Rejects with reasons were exercised for malformed XML, an undeclared entity, an unterminated record, an oversize record, an unsupported type, a missing key or title or name, an invalid key, an invalid ORCID or DOI, malformed JSON, a schema failure, an orphan mention, and duplicate and conflict at every level.
- Identifier normalization uses `StableIds` only. A test compares J01's output with `StableIds` for an upper-case DOI URL and an ORCID URL.

ASSUMPTIONS:
- Policy versions are per-job strings such as `hadoop-j01-dblp-extract-v1`.
- Editors are not authors. They are counted in `EDITOR_ELEMENTS_NOT_EMITTED` and kept in `source-record-details/`.
- `normalizedName` of a mention is core's `Hashing.normalizeKey` of the printed name, suffix kept. I did not call entityResolutionKeys in wave 1, to avoid depending on in-progress files. Its richer name normalization is for J05/J06.
- Conflict policy: the latest `mdate` wins, and a tie goes to the larger content hash. J02 sources have no `mdate`, so there it is the hash. Losers go to `rejects/conflicting_record/`.
- J04 groups are per identifier, not per pair, to avoid quadratic pair output. Exact conflict means two members of one kind with disjoint, non-empty sets in another namespace.
- The J08 team cap is `maxTeamSize` from `HadoopConfig` (PROVISIONAL 50). `maxRecordBytes` (default 16 MiB) is a reader setting, not in `HadoopConfig`.
- arXiv, Semantic Scholar, OpenCitations and PWC are not selected sources. No normalizer was written for them.

RISKS:
- The DTD resource is not byte-identical to the pinned file. My Write and Edit tools strip trailing spaces and tabs, and 28 lines of the original end with them.
  - The copy is 13,056 bytes, sha256 e7f065ac...; the original is 13,134 bytes, sha256 03ec35cb....
  - `DblpParserSpec` checks the copy's checksum. When the pinned DTD is present, it checks both texts after stripping trailing white space (the test skips on a clean checkout).
  - Only the entity declarations are used. The text is documented in the README. A byte-identical copy needs a shell `cp` by the human.
- The synthetic sample file `GarciaB20` uses `&mdash;`, which `dblp-2023-06-28.dtd` does not declare.
  - Under the real DTD J01 rejects it as `malformed_xml`. That is the sample's reject example, and it is not altered.
  - Its multiline, numeric-reference and entity cases are covered by `fixture_teams.xml` and the parser tests. Its DOCTYPE names `dblp.dtd`; the name is ignored.
  - dataset-engineer may want to know that this file is not valid against the pinned DTD.
- J08 validates every pair with core's validator. At larger scale that is the main CPU cost and should be measured in wave 3.
- A re-seen evicted member in J04's overflow can be written twice to `oversize-groups/` (rare).
- bzip2 ownership relies on Hadoop's advertised compressed positions. It passed six split sizes on one multi-block file, not every offset.
- EMR is not run (H8). No network, AWS or S3 was used. I did not read the raw dump or run the local pipeline (wave 3).

MANUAL ACTION REQUIRED:
- Human, optional: `cp datasets/raw/dblp/2026-11-01/dblp-2023-06-28.dtd modules/hadoop/src/main/resources/dblp/dblp-2023-06-28.dtd` for a byte-identical resource. Then change the checksums in `DblpParserSpec` and README.md to 03ec35cb....
- Human: confirm the provisional caps 50 and 1000 at the Phase 4 gate.

BLOCKED-ON OWNER: domain-engineer (core contract gaps, none blocks wave 2 from starting)
BLOCKED-ON EVIDENCE:
1. `HadoopConfig.jobOutputPath` is not usable as a Hadoop path.
   - Evidence: the first J07 run over J01 output failed with `IllegalArgumentException: java.net.URISyntaxException: Relative path in absolute URI: run=sc-run:v1:<hex>`. Hadoop's glob expansion builds a Path from the single component `run=sc-run:v1:...`, so the `:` is read as a scheme.
   - This breaks every reader that lists the directory, Spark included, locally and on S3A.
   - Worked around in one place: `JobParams.outputPath` passes `runId.replace(':', '-')` to core's function. Provenance run IDs are unchanged.
   - Needed from core: a path-safe run segment, for example `HadoopConfig.runSegment` or `jobOutputPath` doing the replacement. Then I remove my shim.
2. No mention-level team or author-paper record.
   - `PublicationTeam.researcherIds` must be sorted researcher IDs, and `AuthorshipRecord` needs a researcher ID, but J07 only has mentions. The J07 `publication-teams/` and `author-papers/` outputs use Hadoop-local `MentionTeam` and `AuthorPaperRecord` (schemaVersion 1, same wire format, in `HadoopRecords.scala`).
   - A core definition is needed before J09 or Spark consume them. The team must keep author order.
3. No core record for an exact identifier link or an index entry.
   - J03/J04 use Hadoop-local `IdentifierIndexEntry`, `ExactIdentifierGroup` and `OversizeGroupMember`.
   - `MatchDecision` and `MatchCandidate` accept only mention and researcher endpoints, so they cannot express work-to-work links (a DOI shared by DBLP, OpenAlex and Crossref works).
4. No carrier for source fields.
   - `WorkRecord` has no field for ee links, URLs, pages, volume, crossref, institution IDs, topics or abstracts, and `CanonicalResearcher` has none for affiliations.
   - They are kept in Hadoop-local `SourceRecordDetails` under `source-record-details/`, so nothing is lost, and they are not on the Spark path.
NEXT GATE: wave 2 (J05, J06, J09 by hadoop-engineer; test-engineer's adversarial tests), after orchestrator routing of the domain items above. Then wave 3 (the local run of J01 to J09 twice) and code-reviewer.

## Job graph
```
DBLP XML (.xml, .xml.bz2, .xml.gz) --J01--> works, author-mentions, researchers, venues, source-record-details, rejects
OpenAlex / Crossref / ORCID JSONL  --J02--> works, author-mentions, researchers, venues, source-record-details, rejects
works + author-mentions + researchers (J01, J02) --J03--> identifier-index
identifier-index                                  --J04--> exact-matches, exact-conflicts, oversize-groups
works + author-mentions (J01, J02)                --J07--> publication-teams, author-papers
publication-teams                                 --J08--> coauthor-pairs, oversize-pairs, team-stats
```
Extension points for J05, J06 and J09: build the job with `Jobs.newJob`, take mapper and reducer from `BaseMapper` and `BaseReducer`, and use `Rejector`, `JsonSink` and the `C` counter names. J05/J06 will import `entityResolutionKeys` (already wired in build.sbt); wave 1 does not.

Key-value contracts (all keys and values are Text unless noted; full tables per job are in modules/hadoop/README.md):
| Job | Input format | Input k/v | Mapper out k/v | Combiner | Partitioner | Reducer in -> out | Reducers |
|---|---|---|---|---|---|---|---|
| J01 | DblpXmlInputFormat | LongWritable offset / record XML | `W\|dblp\|<key>` or `V\|<venueId>` / ExtractBundle JSON | none | NaturalKeyPartitioner (FNV-1a) | bundles of one key -> works, author-mentions, researchers, venues, source-record-details; duplicate and conflict copies to rejects | numReducers (default 2) |
| J02 | TextInputFormat via MultipleInputs, one mapper per source | offset / JSON line | `W\|<source>\|<id>` or `V\|<venueId>` / ExtractBundle JSON | none | same | same as J01 | 2 |
| J03 | TextInputFormat via MultipleInputs, one mapper per record type | offset / core record JSON | `<identifier>\0<kind>\0<entityId>` / IdentifierIndexEntry | none | same, on the identifier part | one entry per key -> identifier-index; duplicate and conflict copies to rejects | 2 |
| J04 | TextInputFormat | offset / IdentifierIndexEntry | identifier / entry | none | same | all entities of one identifier -> exact-matches, exact-conflicts, oversize-groups | 2 |
| J07 | TextInputFormat via MultipleInputs | offset / WorkRecord or AuthorMention | work ID / `W`+JSON or `M`+JSON | none | same | records of one work -> publication-teams, author-papers | 2 |
| J08 | TextInputFormat | offset / MentionTeam | `<mentionA>\0<mentionB>\0<workId>` / CoauthorPairCandidate (oversize teams bypass the shuffle) | none | same | one call per pair -> coauthor-pairs; duplicates to rejects | 2 |

## Counters (observed, group `scholarchain`)
- J01 on the real sample (23 records): ACCEPTED_RECORDS=23, DETAILS_EMITTED=23, EDITOR_ELEMENTS_NOT_EMITTED=3, INPUT_RECORDS=23, MENTIONS_EMITTED=52, RESEARCHERS_EMITTED=2, VENUES_EMITTED=9, WORKS_EMITTED=21, no rejects.
- J07 on that output: INPUT_RECORDS=73, TEAMS_EMITTED=21, AUTHOR_PAPERS_EMITTED=52, WORKS_WITHOUT_AUTHORS=4, LARGEST_TEAM_SIZE=11.
- J08 on that output: EMITTED_PAIRS=113, LARGEST_PAIR_EXPANSION=55, LARGEST_TEAM_SIZE=11. The test checks 113 equals the sum of n(n-1)/2 over its teams.
- J01 on `fixture_teams.xml` (17 record frames): ACCEPTED_RECORDS=12, CONFLICT_RECORDS=1, DUPLICATE_RECORDS=1, REJECTED_RECORDS=5, MISSING_KEY=1, WORKS_EMITTED=11, RESEARCHERS_EMITTED=1, MENTIONS_EMITTED=31, VENUES_EMITTED=2, EDITOR_ELEMENTS_NOT_EMITTED=2, DETAILS_EMITTED=12.
  - REJECT_* counters: REJECT_MALFORMED_XML=1, REJECT_MISSING_TITLE=1, REJECT_MISSING_NAME=1, REJECT_DUPLICATE_RECORD=1, REJECT_CONFLICTING_RECORD=1.
- J07 on the fixture: TEAMS_EMITTED=11, AUTHOR_PAPERS_EMITTED=31, WORKS_WITHOUT_AUTHORS=2, LARGEST_TEAM_SIZE=12, OVERSIZE_AUTHOR_TEAMS=0 (maxTeamSize 50) or 2 (maxTeamSize 3).
- J08 on the fixture, maxTeamSize 50: EMITTED_PAIRS=82, OVERSIZE_TEAMS=0, OVERSIZE_PAIRS=0, LARGEST_TEAM_SIZE=12, LARGEST_PAIR_EXPANSION=66.
- J08 on the fixture, maxTeamSize 3: EMITTED_PAIRS=10, OVERSIZE_TEAMS=2, OVERSIZE_PAIRS=72, LARGEST_TEAM_SIZE=12, LARGEST_PAIR_EXPANSION=66.
- J01 on the synthetic sample (11 records): ACCEPTED_RECORDS=10, REJECTED_RECORDS=1 (REJECT_MALFORMED_XML, `&mdash;` undeclared), WORKS_EMITTED=9, MENTIONS_EMITTED=16, RESEARCHERS_EMITTED=1, VENUES_EMITTED=4, EDITOR_ELEMENTS_NOT_EMITTED=2.
- J02 on the OpenAlex, Crossref and ORCID samples: INPUT_RECORDS=16, ACCEPTED_RECORDS=16, WORKS_EMITTED=10, MENTIONS_EMITTED=24, RESEARCHERS_EMITTED=6, VENUES_EMITTED=6, no rejects.
- J03 on J01 (synthetic) plus J02: INPUT_RECORDS=66, ACCEPTED_RECORDS=66, INDEX_ENTRIES=57.
- J04: INPUT_RECORDS=57, EXACT_MATCH_GROUPS=12 (5 DOIs, 6 ORCIDs, 1 OpenAlex author ID), EXACT_CONFLICT_GROUPS=0, UNMATCHED_KEYS=23, LARGEST_GROUP_SIZE=3.
- Hand-built J04 inputs, outputs and counters:
  - two DBLP persons plus an ORCID researcher sharing one ORCID: one exact conflict, EXACT_CONFLICT_GROUPS=1, conflict namespace `dblp`;
  - two works sharing a DOI with different OpenAlex IDs: one conflict, namespace `openalex`;
  - five mentions with maxBlockSize 2: OVERSIZE_BLOCKS=1, LARGEST_GROUP_SIZE=5.

Reject reasons implemented:
- J01: malformed_xml, unterminated_record, oversize_record, unsupported_record_type, missing_key, invalid_key, missing_title, missing_name, schema_failure, invalid_identifier, invalid_value, duplicate_record, conflicting_record.
- J02: malformed_json, missing_key, invalid_key, invalid_identifier, missing_title, missing_name, schema_failure, invalid_value, duplicate_record, conflicting_record.
- J03: schema_failure, invalid_identifier, duplicate_index_entry, conflicting_index_entry.
- J04: schema_failure.
- J07: schema_failure, orphan_mention, duplicate_work, duplicate_mention, conflicting_work, conflicting_mention.
- J08: schema_failure, duplicate_pair, conflicting_pair.

Maxima seen in fixtures:
- Maximum team size: 12 in the hand-built fixture, 11 in the real sample.
- Largest pair expansion: 66 in the fixture, 55 in the real sample, 1225 in the unit test for n=50.
- Largest blocking/identifier group: 3 (J04, samples), 5 (the low-cap hand-built group). There is no blocking job in wave 1.

## Output paths
`<base>/<job>/snapshot=<snapshot>/run=<runId with ':' written as '-'>/`, with `<job>` one of j01-dblp-extract, j02-source-normalize, j03-exact-identifier-index, j04-exact-identifier-join, j07-publication-team, j08-coauthor-pair-expansion. Example from the test: `<tmp>/out/j01-dblp-extract/snapshot=dblp.xml.2026-11-01/run=sc-run-v1-<hex>/`.
- Subdirectories hold gzip JSON-lines parts: `part-r-NNNNN.gz` from reducers and `part-m-NNNNN.gz` from mapper side outputs.
  - J01 and J02: works/, author-mentions/, researchers/, venues/, source-record-details/.
  - J03: identifier-index/.
  - J04: exact-matches/, exact-conflicts/, oversize-groups/.
  - J07: publication-teams/, author-papers/.
  - J08: coauthor-pairs/, oversize-pairs/, team-stats/.
  - All jobs: rejects/<reason>/.
- `<base>` comes from `scholarchain.hadoop.outputBase`, or from the bucket plus the hadoop prefix (configuration keys, no literal bucket).
