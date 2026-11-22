STATUS: COMPLETE
OWNER: spark-engineer
WORK ORDER: docs/agent-runs/phase-09/prompt.md, wave 0, spark-engineer (Q4, Q5, K6, K8, D8, D17): name keys in the exports-only job, tests, and the in-place r4 rerun.

FILES CREATED (all under modules/spark/):
- src/main/scala/org/scholarchain/spark/NameKeys.scala
- src/test/scala/org/scholarchain/spark/NameKeySpec.scala (6 tests)
- Evidence in modules/spark/target/: p9-w0-red.log, p9-w0-green-1.log, p9-w0-check.log, p9-w0-fmt.log, p9-r4-export.log, p9-r4-compare.log, p9-r4-counts.log, p9-r4-before-manifests.sha256, p9-r4-before-export.sha256, p9-r4-before-files.txt.

FILES MODIFIED (all under modules/spark/):
- src/main/scala/org/scholarchain/spark/ExportTables.scala: `NameKeyProps` appended to `researcherProps`; the two columns on Researcher (from `displayName`) and AuthorMention (from the new `mentionName` column); doc comment on `build`.
- src/main/scala/org/scholarchain/spark/ExportJob.scala: `RunInfo.j09Dir: Option[String]` (read from run-manifest `inputs.j09Dir`); new private `withNames` joins the mention name onto the resolved mentions; counter `export.mentions.withoutNameKey`; invariant `export.mentions.nameSourceMissing`.
- src/test/scala/org/scholarchain/spark/ExportSpec.scala: Researcher header assertion is now `2 + 7 + 45 + 2` columns plus a check that the last two are the keys (an expected-value change caused by this feature, not a workaround).
No file outside modules/spark/** was changed. No Git write, no AWS/Anthropic/Voyage call, `.claude/.last-test-run` not touched by me.

K6 CONFIRMATION
- Confirmed: no name key was exported. Researcher had `displayName` but no key. AuthorMention had only `matchPath`, `clusterSize`, `graphVersion`, `runId` (ExportTables.scala, the old `mentionTables`). No `nameKey` or `normalizeKey` existed anywhere in modules/spark.
- Source of the mention name: `ExportJob.readMentions` read only the ER assignments (no names). The name comes from the Hadoop J09 `author-mentions` dataset, column `normalizedName` (Inputs.scala:58 schema), which Hadoop produced with `Hashing.normalizeKey` (domain-engineer's finding). The J09 directory is `inputs.j09Dir` in the r4 run-manifest (it still exists on disk, and the r4 run found it: `nameSourceMissing` = 0).

PROPERTY DEFINITIONS AND BLANK-NAME RULE
- Both are `String(single)` (headers `nameKey:String(single)`, `baseNameKey:String(single)`), the LAST two columns of the Researcher and AuthorMention vertex CSVs, so every earlier column keeps its position.
- `nameKey` = `Hashing.normalizeKey(name)` (core, unchanged; NFC, trim, whitespace runs to one space, lower case). Researcher: its `displayName`. AuthorMention: the J09 `normalizedName` of the mention, with `rawName` as fallback when `normalizedName` is blank. `normalizeKey` is idempotent, so applying it to `normalizedName` again is safe.
- `baseNameKey` = `nameKey` with the regex ` [0-9]{4}$` removed (a space and exactly four ASCII digits at the very end), else equal to `nameKey`. The rule lives only in `NameKeys.baseOf` (spark). Nothing added to core, `normalizeKey` not duplicated.
- Limitation, documented in NameKeys.scala: a trailing four-digit number that is not a DBLP homonym number (for example "Ng 2023") is also cut in `baseNameKey`. `nameKey` keeps it. Five digits or a number not preceded by a space are not cut.
- Blank or missing name: both keys are null, written as an empty CSV field (Neptune reads that as no property, the same convention as the other nullable columns). The vertex is never dropped. A mention with no name and a missing `author-mentions` dataset or `j09Dir` are counted: `export.mentions.withoutNameKey` (counter) and `export.mentions.nameSourceMissing` (invariant, 1 if the source is unreadable; the mentions are still exported with null keys). r4: both are 0.

EXPORTVERSION DECISION
- Kept `ExportParams.ExportVersion = "spark-exports-v1"`. Storage does not pin it: `LoadManifest.scala` only reads and prints `exportVersion`, with no comparison to a constant (only storage's test `FixtureExport.scala:242` writes the string). The reason I kept it is different: `ExportVersion` is also written as a value into the DatasetSnapshot vertex CSV (ExportTables.scala snapshot vertex), so bumping it would change another file and break the byte-identity requirement. `SparkVersions.Metric` unchanged (`spark-metrics-v1`; a test asserts it). `graphVersion` in the rows unchanged. Manifest `exportVersion` unchanged.

RED-RUN SUMMARY (modules/spark/target/p9-w0-red.log; no mutation left in source, `grep MUTATION modules/spark/src` finds nothing)
- Mutation A (NameKeyProps = Nil, the Phase 7 behavior), NameKeySpec + ExportSpec: 5 failed of 26 (NameKeySpec: Researcher keys, AuthorMention keys, AuthorMention header, J09-gone test; ExportSpec: researcher header test). The pure-rule test and the "nothing else changes" test passed, as expected.
- Mutations B (`baseOf` = identity) and C (no `rawName` fallback), A restored: NameKeySpec 3 failed of 6 (the pure rule, Researcher keys, AuthorMention keys). Caveat: B alone makes the mention test fail first, so C's effect is not shown separately by a distinct failing assertion. The `R03-W01` fallback assertion covers it, but I did not run C alone.
- Green: NameKeySpec 6 of 6 (p9-w0-green-1.log).
- Hand-computed expectations (written before the first run; the fixture variant is described in NameKeySpec's header): mention R01-W01 raw "  Wei  WANG 0115 " -> ("wei wang 0115","wei wang"); R02-W01 blank -> ("",""), vertex kept; R03-W01 blank normalizedName, raw "Ada  LOVELACE" -> "ada lovelace"; R12a "Rae Twelve" -> "rae twelve" while researcher R12 is "R. Twelve" -> "r. twelve"; researchers R04 "  Wei Wang  0115" -> ("wei wang 0115","wei wang"), R05 "Wei Wang" -> ("wei wang","wei wang"), R06 "Room 12345" unchanged, R07 decomposed "E+U+0301 LODIE" -> "élodie", R08 "Ng 2023" -> ("ng 2023","ng"), R09 "   " -> blank; U1 "Una Unresolved". Also a test with the J09 directory removed (invariant 1, 24 mentions kept, all keys empty).
- "On the fixture": the module tests (ExportSpec and NameKeySpec) run the exports job on the fixture and count as the fixture run. No Phase 7 fixture export directory outside the tests was touched.

RENAMES (under the r4 run root `modules/spark/target/w3-r4/out/run=sc-run-v1-08187dc4...f718231`; renames only, nothing copied or deleted)
1. `export` -> `export.phase7`
2. `load-manifest.json` -> `load-manifest.phase7.json`
3. `load-manifest.phase6.json` -> `load-manifest.json`
Extra, my own decision, flagged: I also renamed the hidden Hadoop checksum files so each follows its manifest: `.load-manifest.json.crc` -> `.load-manifest.phase7.json.crc`, then `.load-manifest.phase6.json.crc` -> `.load-manifest.json.crc`. Without that, reading the Phase 6 manifest would hit a checksum error (the same error I hit in a test that rewrote a manifest). Still renames only.
- sha256 before: load-manifest.phase6.json `59f1b5b60f748401e702354929cec0c227901ef3348c04ec5d7af92052bc60ad`; load-manifest.json (Phase 7 schema 2) `e661297f363d259b187cca6c0a98716db90803fabd2da753c3dff7665cab516c`. sha256 of every file under export/ (1053 files with the .crc files) is in p9-r4-before-export.sha256.
- sha256 after step 3: load-manifest.json = `59f1b5b6...bc60ad` (equals the Phase 6 value), load-manifest.phase7.json = `e661297f...b516c` (unchanged).
- Guard note: my first form, `cd <run root> && mv ...`, was blocked by the guard (W4: relative write target after a cd it cannot follow). I did not work around it: I reissued each rename with absolute paths, which is the alternative its message gives.
- The job recreated `load-manifest.phase6.json` itself. Its sha256 is `59f1b5b6...` (identical to before), and the job's own check passed.
- To restore the Phase 7 state by renaming back (human, after deleting nothing but moving aside): move `export` and `load-manifest.json` (new) aside, then `export.phase7` -> `export`, `load-manifest.phase7.json` -> `load-manifest.json` (and the two matching .crc). The new files stay in place until then, so nothing is lost.

RERUN (modules/spark/target/p9-r4-export.log)
- Command: sbt with `set sparkAnalytics / Test / javaOptions += "-Xmx9g"`, then `sparkAnalytics/Test/runMain org.scholarchain.spark.ExportsMain --run <run root> --master local[*] --shuffle-partitions 48`, with the 17 placeholder `SCHOLARCHAIN_*` variables set to the same test values as `SparkTest.fullEnv`. Default `--rows-per-file`. `XDG_RUNTIME_DIR=/tmp/claude-1001/x`, fresh sbt.
- Result: `[success] Total time: 148 s` (Phase 7: 244 s). The `[error]` prefixes in the log are Spark's stderr (sbt tags it); no exception in the log. `export-report.json`: `allInvariantsHold` true, no invariant failure nonzero.

COMPARISON (modules/spark/target/p9-r4-compare.log; script run with `python3 -I`)
- File lists: 1052 files (without .crc) in `export.phase7` and in `export`; none only in one side; 1 non-file-list crc file each side (the report's).
- Byte-identical (sha256): 1048. Differing: 4: `export-report.json`, `neptune/vertices/AuthorMention-00000.csv`, `AuthorMention-00001.csv`, `Researcher-00000.csv`. Unexpected differences: none. This includes every `semantic-units/*.jsonl`, every edge CSV and every evidence shard, which are byte-identical. (The .crc of the 4 changed files differ as a consequence; I did not compare crc files other than their count.)
- Changed CSVs: same row count (Researcher 241,088; AuthorMention 837,066), same `~id` order, every pre-existing column identical, exactly two added columns `nameKey:String(single)`, `baseNameKey:String(single)`, 0 mismatches.
- `load-manifest.json` (new) vs `load-manifest.phase7.json`: 10 differences, all in changed entries: counters `export.mentions.withoutNameKey` (absent -> 0); invariantFailures `export.mentions.nameSourceMissing` (absent -> 0); `labels/AuthorMention/header` and `labels/Researcher/header` (two columns added); `stores/neptune/files[0]`, `[1]`, `[4]` bytes and sha256 (AuthorMention-00000: 82,058,534 -> 93,301,364; AuthorMention-00001: 82,165,855 -> 93,420,583; Researcher-00000: 97,339,421 -> 103,757,079). No field naming the layout changed (`exportVersion` stays `spark-exports-v1`). The full list is in p9-r4-compare.log.
- Every URI in `modules/storage/target/w3-fake-r1/graph/jobs.jsonl` still points to an existing file with the same name. `jobs.jsonl` contains no sha256, so no hash there is stale. The row counts it recorded (Researcher 241,088, AuthorMention 837,066) equal the new files'. I did not run `ask` or open the store.

R4 COUNTS (modules/spark/target/p9-r4-counts.log)
- Researchers: 241,088; with a blank key: 0.
- `baseNameKey` different from `nameKey`: 26,874 (matches D17's number).
- Base keys shared by 2 or more researchers: 27,283 keys, covering 105,844 researchers.
- Largest group: base key "yang liu", 253 researchers. Next: "yi yang" 184, "xiang li" 165, "wei wang" 134, "wei zhang" 131.
- Name keys (not base) shared by 2 or more researchers: 24,356.
- Mentions: 837,066 exported; blank key: 0; with base different from name: 108,766. The job counts 888,493 mentions in the assignments, 51,427 not exported because they are their own researcher vertex (unchanged behavior).

COMMANDS RUN
- `sbt "sparkAnalytics/testOnly org.scholarchain.spark.NameKeySpec"` (twice, one compile error and one checksum-in-test error fixed, then green), the same plus ExportSpec under mutation A, NameKeySpec under mutations B and C
- `sbt sparkAnalytics/scalafmt sparkAnalytics/Test/scalafmt` (one scalafmtCheck failure in the first `sbt check`, fixed)
- `sbt check` twice (first stopped at scalafmtCheck in 4 s, second final)
- four `mv` renames of the run-root files, plus the two crc renames, by absolute path
- the exports rerun described above
- read-only: sha256sum, find, ls, grep, git status, and two python3 -I scripts in the scratchpad (compare.py, counts.py)

TEST RESULTS
- Final `sbt check` (log modules/spark/target/p9-w0-check.log), run after my last source edit (the mutations were reverted and scalafmt applied before it): `[success] Total time: 797 s, completed Nov 21, 2026, 3:38:24 PM`, with the line "Test marker updated after 9 passing test tasks". 0 `[error]` lines. Totals per Passed lines: 374 (the sparkAnalytics line, by elimination, includes NameKeySpec 6 of 6 and ExportSpec 20 of 20), 270 (1 ignored), 235, 212, 201, 191, 112, 57, and 50 (1 ignored, last project); 0 failures, 0 errors anywhere. I did not map every other line to its project name.

VALIDATION RESULTS
- Byte-identity and column checks above: pass. Invariants of the r4 export: all hold.

ASSUMPTIONS
- `inputs.j09Dir` in the r4 run-manifest is the same J09 export the run read (its run ID and manifest sha are recorded in the same file); I did not recompute the J09 manifest hash.
- An empty CSV field is how FileGraph and Neptune treat a missing property. Not exercised in r4 (no blank names there).

RISKS
- The mention name needs the J09 directory at export time. It exists for r4 here. On EMR/S3 `j09Dir` is the recorded path; if absent the job still exports and reports `nameSourceMissing` = 1, which is a quiet degradation if nobody reads the invariant.
- `baseNameKey` strips any trailing " dddd", not only DBLP homonyms (documented). A resolver that matches the base key can over-match names like "Ng 2023".
- storage's `FileGraph` was not run against the new headers; the header change is appended-only. storage-engineer (wave 1) should read the new columns by header name.
- The Phase 7 gate artifacts (export.phase7, manifests, crc) now live beside the new export; 2.5 GB more disk.

MANIFEST/ARTIFACT NOTES FOR THE ORCHESTRATOR
- The comparison scripts are in /tmp/claude-1001/-home-majorandres-scholarchain/3bf0062b-4577-45eb-856d-b7004d0466a0/scratchpad/compare.py and counts.py (not part of the repository).

MANUAL ACTION REQUIRED: none. The human keeps `w3-r4`, `w3-fake-r1` and `w3-store` until the Phase 9 gate (K8).
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none (the one guard block, W4 on a relative `mv` after `cd`, was handled with absolute paths as its message says)
NEXT GATE: wave 0 is complete for spark. Next: build-engineer (wave 0), then storage-engineer wave 1 (name lookup on `nameKey` and `baseNameKey` for both labels, through `RESOLVES_TO`), then code review. Review points: the J09-dependent mention name, the `.crc` renames, and the `ExportVersion` decision.

Graph and metric counts (time windows and run ID: no metric changed; run ID `sc-run:v1:08187dc437c8d6af50d513c6b44ed4368472efc7430096fbfdc45703cf718231`, metric version `spark-metrics-v1`, graph version unchanged, all windows as in Phase 6/7): Researcher vertices 241,088; AuthorMention vertices 837,066; RESOLVES_TO edges unchanged (identical files); 1,052 export files; export report allInvariantsHold true.

Partitioning and shuffle: same as Phase 7 (local[*], 48 shuffle partitions). The added work is one narrow left join of the 837,066 resolved mentions to a grouped `author-mentions` read (one extra shuffle by `mentionId`), plus two UDFs per vertex row. Job 148 s end to end on this machine. Nothing is collected on the driver beyond counts.

Output paths:
- Rerun export: /home/majorandres/scholarchain/modules/spark/target/w3-r4/out/run=sc-run-v1-08187dc437c8d6af50d513c6b44ed4368472efc7430096fbfdc45703cf718231/export/ and .../load-manifest.json (new, schema 2), .../load-manifest.phase6.json (recreated by the job)
- Preserved Phase 7: .../export.phase7/ and .../load-manifest.phase7.json
- Logs: /home/majorandres/scholarchain/modules/spark/target/p9-w0-red.log, p9-w0-check.log, p9-r4-export.log, p9-r4-compare.log, p9-r4-counts.log
