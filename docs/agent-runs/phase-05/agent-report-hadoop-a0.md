STATUS: BLOCKED-ON (full `sbt check` not green; the failures are outside modules/hadoop/**. All four E15 hadoop items are done and the hadoop tests pass.)
OWNER: hadoop-engineer
WORK ORDER: Phase 05, Part A, wave A0, hadoop-engineer: E15 / P4-32 items MINOR 1, NIT 6, NITs 2 and 3.

FILES CREATED: none

FILES MODIFIED (all under modules/hadoop/**, changed only with Edit):
- /home/majorandres/scholarchain/modules/hadoop/src/main/scala/org/scholarchain/hadoop/Plumbing.scala
- /home/majorandres/scholarchain/modules/hadoop/src/main/scala/org/scholarchain/hadoop/DblpExtractJob.scala
- /home/majorandres/scholarchain/modules/hadoop/src/main/scala/org/scholarchain/hadoop/BlockingJobs.scala
- /home/majorandres/scholarchain/modules/hadoop/src/main/scala/org/scholarchain/hadoop/Params.scala
- /home/majorandres/scholarchain/modules/hadoop/src/test/scala/org/scholarchain/hadoop/CollapseSpillSpec.scala
- /home/majorandres/scholarchain/modules/hadoop/src/test/scala/org/scholarchain/hadoop/DblpDefectJobSpec.scala
- /home/majorandres/scholarchain/modules/hadoop/src/test/scala/org/scholarchain/hadoop/SnapshotLabelsSpec.scala
- /home/majorandres/scholarchain/modules/hadoop/README.md

What changed:
1. **MINOR 1.** `Jobs.run` in Plumbing.scala now calls `TaskStats.clear` only when the output path does not exist.
   - A refused rerun leaves the completed run's `_task-stats/` rows and `job-summary.json` alone.
   - It applies to every job, including J05 `round=NN`, because `dirFor` is the same for all of them.
   - Hadoop's output check throws before the summary rewrite, so the summary is not overwritten either.
2. **NIT 6.**
   - New `DblpExtractJob.filesOf` expands a glob, lists a directory, and skips `_` and `.` files.
   - `configure` throws `IllegalArgumentException` ("expands to N files ... give each DBLP file as its own --input") for any input that expands to more than one file.
   - This covers both `--snapshot-dblp` and an explicit single label, because one label would cover several files.
3. **NITs 2 and 3.**
   - README: 11,354 disambiguation pages; the `invalid_key` rule for a homepage key outside `homepages/`; LARGEST_OVERSIZE_BLOCK defined; the multi-file refusal; the `_task-stats` clear condition.
   - BlockingJobs.scala: the reducer scaladoc no longer says "maxBlockSize + 1 members", and the `drive` scaladoc now lists `oversize-groups/`.
   - DblpExtractJob.scala: the J01 output list now includes `non-person-homepages/`.
4. **Params.scala, not in the work order.** Core added `HadoopConfig.skipSameSourcePairs`, which broke hadoop compilation. I only read the key `hadoop.skipSameSourcePairs` and pass it to `HadoopConfig(...)`. The J06 skip behaviour is not implemented; that is A2.

COMMANDS RUN: `sbt hadoop/scalafmt hadoop/Test/scalafmt`; `sbt hadoop/Test/compile`; `sbt "hadoop/testOnly *DblpDefectJobSpec *CollapseSpillSpec *SnapshotLabelsSpec"`; `sbt "hadoop/testOnly ... -- *P4-32*"` with the fixes temporarily reverted; `sbt check`; `git status --short`. I made no shell writes to source files.

TEST RESULTS:
- New tests:
  - CollapseSpillSpec "P4-32: a rerun that Hadoop refuses (output exists) keeps the completed run's _task-stats/".
  - SnapshotLabelsSpec "P4-32: one label for an input glob or directory with more than one file is refused". It covers the glob with no label, the glob with one label, a directory, and a one-file glob that is accepted.
  - DblpDefectJobSpec "P4-24: a homepage without publtype is a researcher only under homepages/; else invalid_key". This pins existing behaviour, so it cannot fail before; a `www` key outside `homepages/` and a `persons/` key both go to `rejects/invalid_key`.
- Failure before the fix (fixes temporarily reverted with Edit, then restored):
  - CollapseSpillSpec.scala:370 "the refused rerun deleted the job summary".
  - SnapshotLabelsSpec.scala:311 "expected exception of type IllegalArgumentException".
- After the fix: DblpDefectJobSpec 7/7, CollapseSpillSpec 11/11, SnapshotLabelsSpec 14/14.
- Full `sbt check`: the hadoop project passed (the "Passed: Total 187" line appears to be hadoop's; I did not capture the project name). integrationTests ran and all its specs passed, including SpilledCollapseSpec, 4 of 4. The run is not green overall:
  - `org.scholarchain.core.ValidationSpec` failed (1 failure out of 172).
  - `sparkAnalytics / Test / test` failed.
  - A third "Passed: Total 130" line also appeared (project not captured).
  - I did not capture the failing test names or messages for either failure.

VALIDATION RESULTS: The behaviour tests fail before and pass after. scalafmt ran on the hadoop sources. `sbt check` did not pass, and `markTestRun` presumably did not run.

ASSUMPTIONS:
- Any input that expands to more than one file is refused, even with per-input labels, because one label would cover several files.
- Directories are counted non-recursively, as Hadoop's default input listing does.

RISKS:
- A caller that passes a directory of several DBLP files must now split it into one `--input` per file. The repository scripts already pass single files.
- Params.scala now reads `hadoop.skipSameSourcePairs`, which must exist in core's defaults. It does (`scholarchain-defaults.conf:84`).
- Core was mid-edit during my first runs and gave transient compile errors that cleared on retry.

MANUAL ACTION REQUIRED: none from the human.

BLOCKED-ON OWNER: domain-engineer (core) for `ValidationSpec`; spark-engineer (or domain-engineer, if core-induced) for `sparkAnalytics` tests.
BLOCKED-ON EVIDENCE: `sbt check` output: "[error] Failed tests: org.scholarchain.core.ValidationSpec", "[error] (core / Test / test) sbt.TestsFailedException", "[error] (sparkAnalytics / Test / test) sbt.TestsFailedException". Core's uncommitted changes were in progress, and I did not touch those paths. These need a rerun once domain-engineer finishes.

NEXT GATE: After domain-engineer finishes, rerun `sbt check` (it is the only thing that updates the test marker) and check that the hadoop project stays green. Then start A2 (E1, E2, E5 in J03/J06).

Job graph: unchanged. J01 to J09 are the same.

Counters: none added or changed. Observed numbers are test-only. In the glob and refused-rerun fixtures, J04 had 2 tasks with LARGEST_BLOCK = 2. No real-data run was made.

Output paths: unchanged. A refused rerun now preserves the existing `<job>/snapshot=<s>/_task-stats/run=<r>/` and `.../_task-stats/round=NN/` directories.
