STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 14, decision K21. Read-only review of spark-engineer's uncommitted change: `Inputs.exportRecordCounts`, `Inputs.emptyFrame`, `Inputs.load`, `Fixture.writeParts`, and the new K21EmptyDatasetSpec.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: reported, not observed. The author reports that `sbt check` passed, and the orchestrator reports the log line "Test marker updated after 9 passing test tasks". The author reports a deliberate negative run in which tests 1 and 3 failed. I could not observe either.
VALIDATION RESULTS: I had no diff. Per the work order, I reviewed the current files directly. I read the following files:
- /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/Inputs.scala (in full)
- /home/majorandres/scholarchain/modules/spark/src/test/scala/org/scholarchain/spark/K21EmptyDatasetSpec.scala (in full)
- Fixture.scala, lines 270-564
- R2SnapshotSpec and the head of P11EmptyInputSpec
- In the Hadoop module: the manifest writer (GraphCandidateExportJob.scala:42-134 and 341-385), ExportManifestEntry (HadoopRecords.scala:240-263), and Jobs.newJob, setOutput and run (Plumbing.scala:397-476)
- The topic consumers: CanonicalBuilder.scala:70-99 and 346-453, SemanticUnits.scala:596-768, ExportTables.scala:520-568, and ExportJob.scala:179-191 and 355-365
- SparkVersions and deriveRunId (RunContext.scala:12-22 and 158-183), and Pipeline.execute
- The ER JsonlOut writer (entity-resolution io/JsonLines.scala:65-88)
ASSUMPTIONS: Per git status, the change set is exactly the three listed files under modules/spark. I could not see the pre-change text of Inputs.scala and Fixture.scala, so I inferred the old behaviour from the author's description: the old `load` read every path unconditionally, and the old fixture manifest had no `datasets` list.
RISKS (verified, below finding level):
- The edge-case handling in `exportRecordCounts` matches the Hadoop writer:
  - A missing `datasets` key fails and names the URI.
  - A missing or non-numeric `records` value fails and names the dataset and the URI.
  - Duplicate names are resolved by `toMap` keeping the last entry. The writer cannot emit duplicates, because it maps `ExportDatasets.All`, whose names are unique (GraphCandidateExportJob.scala:90-131 and 355-366).
  - A negative count falls through to a path read. A fractional count such as 0.9 truncates to 0, which yields an empty frame. Neither can come from a Long counter.
  - An entry that is not an object throws ujson's own error, which does not name the file.
- Field names and types match: `dataset: String` and `records: Long` (HadoopRecords.scala:249-255). The value comes from `result.counter(counterName)`, which is `getOrElse(name, 0L)` (Plumbing.scala:394). So a source with no input for a dataset gets records 0. That is exactly the run-5 case.
- The names `load` reads match `ExportDatasets.All`: all 11 J09 names, including `coauthor-pair-candidates-oversize`, appear there.
- `includeOversizePairs`: when it is false, the oversize entry is never looked up, so an unlisted oversize dataset is harmless. When it is true and the count is 0, an empty frame with `Schemas.pairCandidates` is unioned by name. That is correct.
- Schemas are identical. Every `Schemas` field is declared nullable, including the nested provenance fields and `containsNull = true`. `read` selects `schema.fieldNames` in schema order. `createDataFrame(emptyRDD[Row], schema)` keeps the declared schema exactly, so column order and nullability match the path read.
- Downstream, every topic and work-topic-link consumer I checked is a groupBy, a join, a left join, `Rejects.split`, or `unionByName`:
  - CanonicalBuilder: the groupBy at 366-382 and the join and split at 409-453.
  - SemanticUnits: 243-251, 380-394, 470-489, 602-603, 647-661 and 705-719.
  - SemanticSummaries: 412-417.
  - ExportTables: 526 and 535 already map empty topic and has-topic data to NotExported, and ExportJob 362-365 falls back to the OptionalDdl schema.
  - The only `.head()` calls on data are CanonicalBuilder:82 (assignments, already null-guarded), PathsJob:221 and 331, and TemporalComparison:260. None of these is over topics.
  - The `math.max` and limit arithmetic involves no division by a topic count.
  I found nothing that assumes topics or work-topic-links are non-empty.
- `SparkVersions.Metric`: "no change" is correct. The run ID hashes the version labels, the J09 run ID and manifest sha256, the ER identity and the configuration text (RunContext.scala:158-172), not code. For any input that loaded before the change, records > 0 means a path read as before. A records-0 dataset on the old code was either a missing path, which failed, or an empty directory, which gave the same empty frame. So output layout and contents are identical for every previously successful run, and earlier run manifests still reproduce. The one exception is the inconsistent-manifest case in finding 1.
- The exposure from reading ER `assignments` unconditionally is low. `JsonlOut` always creates the directory and `part-00000.gz` at construction (JsonLines.scala:65-76), even with zero rows. An empty gzip file is about 20 bytes, so it survives upload. The path is therefore missing only if ER did not run or did not finish, and then a load failure is correct.
- Scope and compatibility are fine:
  - Only modules/spark changed.
  - The code is Scala 2.12-safe: `Option.collect`, `case Some(0L)`, `ArrayBuffer.toList`, `emptyRDD[Row]` (the same pattern as `ExportTables.emptyTable`), and `JavaConverters` in the test.
  - No secret, bucket, endpoint, Region or threshold literal was added.
- The manifest is read twice, once in `identity` and once in `load`. That is safe, because J09 writes it with `fs.create(path, false)` (GraphCandidateExportJob.scala:377) into an output directory that Hadoop refuses to reuse.
MANUAL ACTION REQUIRED: The human should decide on finding 1, which concerns the author's explicit choice to ignore a directory when the manifest says records 0.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The orchestrator archives this verdict. Then comes the human's phase-14 gate for K21, and an EMR rerun of Spark on the run-5 J09 export.

VERDICT: APPROVE

FINDINGS (ranked, most severe first)
| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MINOR | modules/spark/src/main/scala/org/scholarchain/spark/Inputs.scala:226; the behaviour is fixed by K21EmptyDatasetSpec.scala:97-104 | The manifest entry `{"dataset":"topics","records":0}` next to a `topics/` directory that holds rows. | `in.topics` is empty. There is no error, no counter and no reject, so the rows are ignored silently, against the spirit of CLAUDE.md's "Nothing is dropped silently". Test 3 asserts this silent drop. | spark-engineer (the decision belongs to the human) | The likelihood is low, and I verified why. The J09 counter is incremented exactly once per `sink.writeLine` in the reducer (GraphCandidateExportJob.scala:228-229). The manifest is written only on success, with overwrite false (lines 344 and 377). Hadoop refuses an existing output directory (Plumbing.scala:446-451). So a mismatch needs an altered or mixed J09 tree. A directory listing (not a read) could fail or report when records is 0 but non-empty files are present. That would keep the human's "not a path read" order. |
| 2 | MINOR | modules/spark/src/test/scala/org/scholarchain/spark/K21EmptyDatasetSpec.scala:67-95 | This test runs on the old code. | The test would pass without the change. For `Nil` rows the fixture writes an empty `topics/part-r-00000.json` (Fixture.scala:289, 294 and 302), which the old path read loaded fine. Lines 77, 78 and 94 (`>= 0L`, `ex != null`) are vacuous. Nothing asserts that Topic and HAS_TOPIC appear as NotExported, and "metrics unchanged" compares counts only. It is a valid smoke test for order item 4. The K21 regression is carried by tests 1, 3 and 5, which do fail on the old code. | spark-engineer | Fixture writer and test lines re-read. |
| 3 | MINOR | Inputs.scala:220-221 (the comment) | The comment says a local disk has an "empty part file". | That claim is not true of the J09 job. `LazyOutputFormat` plus `MultipleOutputs` create no file and no directory for an empty dataset, locally as well (Plumbing.scala:399-402 and 422). The empty part file exists only in the test fixture. The comment misstates why the rule is environment-independent. | spark-engineer | Plumbing.scala re-read. |
| 4 | MINOR | modules/spark/README.md:15-24 ("Inputs (S1)") | A reader of the module documentation. | The new input rule is not documented: the manifest decides, records 0 gives an empty frame with its schema, records > 0 with a missing path is an error, and an unlisted dataset is an error. | spark-engineer | Grep of the README for an empty-dataset or records-0 rule found no match. |

FINDINGS BY OWNER
spark-engineer: 1, 2, 3, 4 (finding 1 needs the human's decision on the author's explicit choice)
