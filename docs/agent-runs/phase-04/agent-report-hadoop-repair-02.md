STATUS: BLOCKED-ON (hadoop module green; `sbt check` fails only in integrationTests, 15 tests, all from P4-23)
OWNER: hadoop-engineer
WORK ORDER: Phase 04 repair-02, Wave B, hadoop-engineer: P4-21, P4-22, P4-23, P4-24, P4-26 (items 5, 6, 8a), the HadoopSettings validation gap, P4-28, and the README. Item 7 (`requireLabels`) left for Wave D, as ordered.

FILES CREATED
- /home/majorandres/scholarchain/modules/hadoop/src/test/scala/org/scholarchain/hadoop/CollapseSpillSpec.scala (new spec, 9 tests: P4-21, P4-22, P4-28, P4-26 8a)

FILES MODIFIED (all under /home/majorandres/scholarchain/modules/hadoop/; every edit with Write or Edit)
Main:
- src/main/scala/org/scholarchain/hadoop/BlockingJobs.scala
  - `ExactGroupTable.load` also reads `<root>/oversize-groups` (OversizeGroupMember lines, mention/work only) into `neverDropped`; scaladoc updated.
  - `BlockReducer.reduce` rewritten for P4-21 (see Job graph). It also writes the two histograms, and counts `EXACT_GROUP_MEMBERS_COLLAPSED` only for blocks that end within the cap.
  - `BlockingResult.histograms` (sum over rounds), passed into `asJobResult`.
- src/main/scala/org/scholarchain/hadoop/TaskStats.scala
  - `TaskStatsRow.histograms` (default empty), `TaskStatsSummary.histograms`.
  - New `SizeHistogram` (bucket function, order, task-local Builder).
  - New `TaskStats.clear`. `write` takes histograms. `read` sums them. `job-summary.json` gets `histograms`.
- src/main/scala/org/scholarchain/hadoop/Plumbing.scala
  - `BaseReducer.taskHistograms` hook.
  - `JobResult.histograms`.
  - `Jobs.run` calls `TaskStats.clear` before the job starts (8a).
  - New counters `NON_PERSON_HOMEPAGES`, `C.nonPersonHomepageCounter`, `C.KnownHomepageTypes`.
  - Comment on `ExactGroupMembersCollapsed` changed to "final drops".
- src/main/scala/org/scholarchain/hadoop/Cli.scala: prints histograms.
- src/main/scala/org/scholarchain/hadoop/SnapshotLabels.scala: `forDblpInputs` refuses one label, `--snapshot-dblp`, or no label with more than one input.
- src/main/scala/org/scholarchain/hadoop/DblpExtractJob.scala: scaladoc only.
- src/main/scala/org/scholarchain/hadoop/Bundles.scala: new `BundleKinds.NonPersonHomepage`. The reducer writes `non-person-homepages/` plus the total and per-publtype counters.
- src/main/scala/org/scholarchain/hadoop/dblp/DblpMapping.scala: new `isNonPerson` (any non-blank publtype on a www/person record) and `mapNonPerson` (details only; no researcher, institution or affiliation link).
- src/main/scala/org/scholarchain/hadoop/Params.scala: `HadoopSettings.fromEnv` has the rule "look-behind must be greater than markup" with core's message, plus a scaladoc.

Tests:
- src/test/.../SnapshotLabelsSpec.scala
  - The label test now reads only command lines: `commandLines`, `commandLineLabels`, `runSnapshot`.
  - Test-local mutation test.
  - Test for run-tier-chain.sh and `--j04-output` in both drivers, and for the README listing both.
  - Tests that two inputs need two labels, as a function and on the CLI.
  - The old permissive assertion at the end of the refusal test now uses one input.
- src/test/.../DblpExtractJobSpec.scala
  - Real sample: 25 records, 21 works, 2 researchers.
  - Two new P4-24 tests (the two homepages; no leak into J03/J04/J09 inputs).
- src/test/.../BlockSideTablesSpec.scala: `oversize-groups` is now read; the "rejects" directory stands in for "other outputs not read".
- src/test/.../UnitSpec.scala
  - Look-behind overrides changed from 123 to 400 (123 is below markup 300, which is now invalid).
  - New 8b test.
- src/test/.../ExportSpec.scala: two J01 inputs now get two labels (`dblp.xml.2026-11-01` each, so IDs are unchanged).
- Sample counts 23 to 25 in `DblpParserSpec`, `DblpInputFormatSpec` (2 places) and `DblpInputJobSpec` (3 places). The `DblpMappingSpec` outcome count goes 34 to 36.

README: /home/majorandres/scholarchain/modules/hadoop/README.md (sections below).
Scripts unchanged: `scripts/run-tier-chain.sh` is kept as is. `run-local-chain.sh` was edited for a mutation check and reverted (it contains no `openalex.sample` text).

COMMANDS RUN (all observed; sbt output went to the scratchpad)
- `sbt hadoop/Test/compile`
- `sbt "hadoop/testOnly ..."` several times, with the specs named below
- `sbt hadoop/test`
- `sbt hadoop/scalafmt hadoop/Test/scalafmt`
- `sbt check`
- `grep`, `git status`, `git diff --stat`, `ls` for inspection

Disclosure:
- The guard once blocked a `$S/...` redirect target (class W4). I reran with literal paths.
- Two accidental no-op shell commands early on wrote no file: a `python3 -I -` with an empty heredoc, and `cat > /dev/null <<EOF`.
- The auto-mode note about sed and heredocs was ignored. P4-29 and my role file apply.

TEST RESULTS
- Last full `sbt check` (exit 1), final source state. Per project:

| Project | Result |
|---|---|
| core | 149 passed, 0 failed (two runs, Scala 3 and 2.12) |
| entityResolutionKeys | 54 passed, 0 failed |
| hadoop | 184 passed, 0 failed |
| integrationTests | 126 total, 111 passed, 15 failed |
| sparkAnalytics | I cannot attribute a count in this log |

- scalafmt check passed. `markTestRun` did not run, because the check failed.
- After the final revert of a mutation in Params.scala, `sbt "hadoop/testOnly *UnitSpec *SnapshotLabelsSpec *CollapseSpillSpec"` passed: 43 passed, 0 failed.

Before-fix evidence. These are temporary edits that reproduce the old behaviour, each reverted. A `grep` for the `TEMP-MUTATION` marker finds nothing in modules or tests.
- **P4-21** (old collapse restored: a collapsed member is dropped after a spill and not buffered). 7 failures, among them:
  - CollapseSpillSpec:130 `no finer block holds m2 and u: List()`.
  - CollapseSpillSpec:136, :170 and :190 (spill, finer-level and buffer-overflow tests).
  - ExactCollapseSpec:173 and :188 (these two fail because the crude mutation also changes where the counter is incremented).
  - All pass with the fix.
- **P4-22.** Both mutations make CollapseSpillSpec:245 (`P4-22: a member of a truncated group is never collapsed, listed or evicted`) and BlockSideTablesSpec:104 fail.
  - `exact-truncated` removed from the list.
  - `oversize-groups` not read.
- **P4-23.** The old permissive `forDblpInputs`:
  - SnapshotLabelsSpec:266 `expected exception of type IllegalArgumentException but body evaluated successfully`.
  - SnapshotLabelsSpec:309 on the CLI test.
- **P4-23 label test.** I changed `--snapshot-openalex` in run-local-chain.sh to `openalex.sample.2026-11-11` (temporary edit). SnapshotLabelsSpec:77 failed (ComparisonFail) and the mutation test failed. The script was then restored. A test-local mutation of the same label, and of a comment-only change, is also in the spec.
- **P4-24.** `isNonPerson = false`:
  - DblpExtractJobSpec:53 and :84.
  - DblpExtractJobSpec:141 `J03 indexed a non-person`.
- **8a.** `TaskStats.clear` call removed: CollapseSpillSpec:328 `the stale row of the earlier run is still there`.
- **8b.** fromEnv rule removed: UnitSpec:233 `Right(HadoopConfig(...))`.
- **P4-28.** No before-state is possible, because the feature did not exist (the test does not compile without it). The earlier UnitSpec and mapping failures were only fixture mistakes, now corrected.
- The 7 listed sample-count tests were updated and now pass (23 to 25 records).

VALIDATION RESULTS
- P4-21 design, as the README documents:
  - A reducer buffer of (entry, collapsed) pairs.
  - At most `maxBlockSize` blocked and `maxBlockSize` collapsed members (at most 2 x cap + 2 entries).
  - Either count exceeding the cap is a spill (`OVERSIZE_BLOCKS`).
  - On a spill every buffered and later member is re-keyed, and the collapse is applied again at the finer level.
  - At the last level every member, collapsed ones included, is listed in `oversize-blocks/`. `blockSize` in the summary is all arrived members.
- EXACT_GROUP_MEMBERS_COLLAPSED counts only final drops. Observed: 0 for the reviewer's example (review chain), and 3 for the cap-2 fixture in ExactCollapseSpec (lee: 2, chen: 1).
- The reviewer's cap-2 example (m1, x, y, m2, u) now forms the block {m2, u} at level 1. The test uses year buckets 1960, 1980, 2000, 2020, 2020 (width 5) to make this unambiguous.
- Finer-level collapse again: a fixture with m1 and m2 both in 2020 drops m2 at level 1 and counts 2 (two year keys).
- Histograms: `blockSizeArrived` and `blockSizeBlocked`. Observed in the review fixture, round 0: `{"8": 1}` for both. The bucket total per round equals SINGLETON_BLOCKS + BLOCKS_EMITTED + oversize summaries, for every round.
- Non-person homepages on the real sample:
  - `homepages/27/0` (disambiguation) and `homepages/439/8834` (group) are in `non-person-homepages/` with their publtype.
  - Counters: NON_PERSON_HOMEPAGES 2, _DISAMBIGUATION 1, _GROUP 1, _NOSHOW 0, _OTHER 0.
  - RESEARCHERS_EMITTED stays 2. No reject is made for them.
  - The J03 index and J04 groups contain neither. J09 only exports `researchers/`.
- The 15 failing integrationTests are not hadoop module failures. See BLOCKED-ON.

ASSUMPTIONS
1. "Keeps its SourceRecordDetails" is read as: the details stay in `source-record-details/` as for every record, and are also written to `non-person-homepages/` (so `source-record-details/` still has one record per source record). If you want them only in the new directory, it is a one-line change.
2. One counter per publtype is bounded: the known `disambiguation`, `group` and `noshow`, plus `NON_PERSON_HOMEPAGES_OTHER`, so unknown values cannot exhaust Hadoop's 120-counter limit. The record keeps its own publtype value.
3. A www/person record without a publtype stays a researcher whatever its key prefix; P4-24 changes only the publtype rule. I did not add a `homepages/` prefix check.
4. A non-person record's details are not validated with core's validator, matching the other record types. Some real details already fail core's validator (blank `rel:versionOf` in the real sample), which was never visible because J09 does not export `source-record-details/`.
5. Histograms are in `_task-stats/` and the job summary, not counters. Their name is `histograms` in the JSON.
6. `HadoopSettings.fromEnv` keeps its own `hadoop` rules, because `ConfigLoader.validate` needs the storage, LLM and embedding keys. The UnitSpec test compares the rule with core's own `load` on the same values (using obviously fake keys).

RISKS
- A collapse buffer that overflows is a spill. A block with more than `maxBlockSize` collapsed members now spills, so a very large exact group concentrated in one key is re-keyed until the last level. It lists all its members as oversize, and nothing is lost. If the large-group case is common, the tier run will show it in the histogram and in `OVERSIZE_FINAL_BLOCKS`.
- `Jobs.run` now deletes its own `_task-stats/<run=…|round=NN>/` before starting. It never touches job output.
- Wave D must still delete the `requireLabels` field. AdvSupport:123 and :137 still pass it.
- Nothing was run on the tier files in this wave.

MANUAL ACTION REQUIRED: none for the human. The orchestrator routes the test-engineer block below.

BLOCKED-ON OWNER: test-engineer
BLOCKED-ON EVIDENCE: `sbt check` fails only in `integrationTests / Test / test` (126 total, 15 failed, exit 1). Cause: P4-23 (more than one J01 input needs one label each). `DblpExtractJob.run` is called with several inputs and no `inputLabels`.
- /home/majorandres/scholarchain/tests/adversarial/DuplicateIdentifierSpec.scala:183 (`pipe(...)`: `DblpExtractJob.run(conf, p, if (swap) List(b, a) else List(a, b))` with two files). This breaks ADV-4.01 to ADV-4.14, 14 tests. Error: `no snapshot label for the 2 DBLP inputs: give --input-snapshots with one label per --input; --snapshot-dblp is one label and is refused with more than one input`.
- /home/majorandres/scholarchain/tests/adversarial/MalformedXmlSpec.scala:301-307 (ADV-1.21: four files, no labels). Same error with "4 DBLP inputs".

Fix, in tests only: add `inputLabels = <one label per file>`, for example `files.map(_ => DblpFixtureLabel)` as `AdvSupport:272` already does. Other tests that use several inputs (`PipelineDeterminismSpec`) already pass labels. No test failed because of P4-21, P4-22 or P4-24. ADV-9.01 to ADV-9.05 pass.

For Wave C:
- Remove the `requireLabels = true` call and comment at `AdvSupport.scala:123/137` (P4-26 item 7, first step).
- A collapse-in-a-spilled-block integration case can reuse my module fixtures in `CollapseSpillSpec`.
- The ADV-9.04 fixture for P4-22 needs a member that is both in a complete group and in a truncated group, as in `CollapseSpillSpec` ("P4-22" test: J04 cap 2, e1 listed in `exact-truncated/`, e3 only in `oversize-groups/`).

NEXT GATE: test-engineer fixes the two spec files above (Wave C), then the orchestrator reruns `sbt check` (it must pass and run `markTestRun`). Then Wave D: delete `requireLabels`, rerun the sample runs A to D, and the tier-small chain.

## Job graph (changes)
- J01 gains the output `non-person-homepages/` (SourceRecordDetails of homepages with a publtype).
- J03 and J04 are unchanged. J04's `oversize-groups/` is now read by J05.
- J05 reads `<J04 root>/{exact-matches, exact-conflicts, exact-truncated, oversize-groups}`.
  - Reducer key-value contract unchanged: key `<blocking key>\u0000<entity ID>`, value BlockEntry.
  - A reduce group is one blocking key. Outputs per round: `blocks/`, `pending/`, `oversize-blocks/`, `oversize-block-summaries/`, `rejects/<reason>/`.
  - New in the summary: the two histograms.
  - Partition count is `numReducers` per round (2 by default).
- J06 to J09: unchanged.

## Counters (observed values)
New or changed counters:
- `NON_PERSON_HOMEPAGES` = 2, `NON_PERSON_HOMEPAGES_DISAMBIGUATION` = 1, `NON_PERSON_HOMEPAGES_GROUP` = 1, `NON_PERSON_HOMEPAGES_NOSHOW` = 0, `NON_PERSON_HOMEPAGES_OTHER` = 0 (J01, real sample).
- J01 real sample: INPUT_RECORDS 25, ACCEPTED_RECORDS 25, RESEARCHERS_EMITTED 2, works 21.
- `EXACT_GROUP_MEMBERS_COLLAPSED`: semantics changed (final drops only). The reviewer example gives 0 and ExactCollapseSpec's fixture gives 3.
- No new Hadoop counter for histograms. `OVERSIZE_BLOCKS` now also counts a collapse-buffer overflow.
- Maxima unchanged in name. For a spilled block, LARGEST_GROUP_SIZE uses all arrived members.
- No tier-scale counters (Wave D).

## Output paths
- J01: `<base>/j01-dblp-extract/snapshot=<s>/run=<seg>/non-person-homepages/` (new, gzip JSON lines, SourceRecordDetails).
- Stats: `<base>/<job>/snapshot=<s>/_task-stats/run=<seg>/` (J05: `round=NN/`) gets `job-summary.json` with `histograms`, and the rows get `histograms`. The directory is cleared before each job.
- Largest team, pair expansion and block: not measured in this wave. The maxima are unchanged in name.

## README sections changed
Job graph (J01 output); J04 directories (the exact never-dropped rule, now stated at "The never-dropped rule"); Common rules (snapshot labels, `_task-stats/` clearing and histograms); J01 rows (command line, outputs, core records, counters, new "Non-person homepages" row, fixture 25 records); J05 rows (inputs, collapse and spill, grouping comparator name `NaturalKeyGroupingComparator`, reducer output, counters, new histogram row, fixture list); Running (new "DBLP-only tier chain" section; the local chain wording); Configuration keys (look-behind rule); Snapshot labels; Known limits.

## Findings in other owners' paths
- None needing a core change. The `requireLabels` clean-up is a test-engineer then hadoop-engineer two-step.
- tests/adversarial: the 15 tests above (P4-23).
