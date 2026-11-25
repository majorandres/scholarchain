STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 14, decision K27. Read-only adversarial review of the uncommitted 10-path working-tree change: the ExportsMain run discovery and the EMR `exports` stage.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). I used only Read, Grep and Glob. I could not run git, so I reviewed each file's final content and compared it with the spark.json files and the surrounding code.
TEST RESULTS: These are reported in the work order and agent reports. I did not observe any of them. spark-engineer reports that `sbt check` passed (exit 0, 1022 s) and that K27RunDiscoverySpec ran 10 tests with 0 failures. infra-engineer reports that `bash -n` passed, shellcheck gave only SC1091 (info), `terraform fmt -check -recursive` exited 0, and `jq -e type` returned "array" for both exports.json files. `terraform validate` was not run.
VALIDATION RESULTS: I checked each of the 8 items in the work order against the source.
1. RunDiscovery.
   - Matching: Main stores `--j09` and `--er` exactly as given (Pipeline.scala:708-711, Inputs.scala:303/306, Pipeline.scala:476/479). Each exports.json fills the same placeholder strings as its spark.json, so the strings match without any normalising.
   - Listing: it filters on `isDirectory` plus the `run=` prefix (RunDiscovery.scala:48). That excludes EMRFS `_$folder$` marker files and `_SUCCESS`. A missing `--out` gives Nil (FileNotFoundException).
   - Skipped manifests: a skipped run directory can never be selected, and if the right run's manifest cannot be read the job refuses rather than picking another. Each refusal names `--out`, `--j09`, `--er`, the examined count and the skipped directories.
   - Arguments: `--run` bypasses discovery. `--run` together with `--out` or `--j09` is refused. `--er` keeps its old meaning as an override (but see finding 1).
   - Resources: the driver reads only the small manifests. Each stream is closed in a `finally`, and the cached FileSystem is not closed, which is correct.
   - Scala 2.12: the APIs used (`Option.contains`, `JavaConverters`) work on 2.12.
2. Tests: the assertions test real behaviour, not just compilation. A matcher that checks only j09 fails the test at :84. A matcher that checks only er fails the test at :54. Taking the first or the last match fails the test at :74. Failing on a bad manifest instead of skipping it fails the test at :104. Gaps are in finding 4.
3. exports.json, both profiles:
   - The env conf block (lines 5-19) and `@JAR_SPARK@` match spark.json line for line.
   - `--out`, `--j09` and `--er` are byte-identical to spark.json; only their order differs.
   - The class is ExportsMain.
   - dblp-only passes `--shuffle-partitions 64`; enriched passes none.
   - There is no `--run` or `--commit-sha`.
   - Every placeholder is one the script fills (run-bounded-pipeline.sh:339-360).
4. Workflow and pipeline wiring:
   - variables.tf:53 adds ExportsStage with timeout 1800.
   - main.tf:42 chains SparkStage -> ExportsStage -> PipelineSucceeded. The only main.tf change is the comment.
   - envs/course/main.tf:160-166 passes no `stages`, so the default list applies, and outputs.tf:29-31 hands it to the script.
   - The check.sh gate-4 sed (:148) extracts `exports`, and both profile directories now hold exports.json. By inspection the gate passes (I did not run it).
   - The script's step loops (:247-258, :388-419) pick the new stage up.
5. run-bounded-pipeline.sh:
   - The leaf check is now `run-manifest.json`, then the run-root `load-manifest.json`.
   - The new head-object (:481-486) is a read and ends in `|| true`, so it is safe under `set -euo pipefail`. Its WARNING prints only the run ID.
   - `runIdsWithoutPhase6Manifest` is built safely when the array is empty under `set -u`. No consumer of pipeline-record@2 exists outside this script.
   - The NEXT-STEP text uses placeholders and prints no bucket name.
   - The run discovery and the record writing have no regressions, and the record still goes through `sc_assert_no_account_id`.
6. README: the run-root manifest path (:615), "twelve" (:401, :589), the step-5 command (:591-592) and the failure-recovery text (:436-439) match the code (ExportJob.scala:331-338 and :669-686). The timeout text and the step table are wrong; see findings 2 and 3.
7. Security: no IAM, KMS, security group, bucket policy, secret or account-ID change or leak. The EMR instance role already has graph-bucket ListBucket, GetObject and PutObject (iam/main.tf:479-533), so the README's "no IAM change" is supported.
8. Process: RunDiscovery.scala's final content reads normally: no stray bytes, no leftover commons-io import, and only scalafmt line-wrapping at :86-88. The python3 heredoc edit is a breach of spark-engineer's role law 8 that the agent disclosed itself. The file is inside its own fence. I do not count it as a finding, but it stays on the record for the human.
ASSUMPTIONS:
- On EMR 7.14, EMRFS `listStatus` on `s3://<graph bucket>/graph` lists the `run=*` common prefixes as directories, and a missing prefix throws FileNotFoundException. This is standard Hadoop FileSystem behaviour; I could not test it.
- No ownership violations: spark-engineer changed only modules/spark/**, and infra-engineer changed only scripts/** and infra/terraform/**. I relied on the orchestrator's `git status` (10 paths) for this; I did not observe it.
RISKS:
- No EMR or S3 run of ExportsMain has been observed. The 1800 s timeout is an estimate.
- A failed exports stage leaves `export/` behind and blocks a retry on the same graph run. The documented recovery is a full rerun with a new `--run-label` (the README says so).
MANUAL ACTION REQUIRED: none for this review. The human reviews plan 11 and runs run 8.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Route the MINOR findings at the orchestrator's discretion; none blocks. Then human commit, package.sh, plan 11 and run 8.

VERDICT: APPROVE

FINDINGS (ranked, most severe first)
| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MINOR | modules/spark/src/main/scala/org/scholarchain/spark/RunDiscovery.scala:126 (`Resolved(root, discovered = true, a.get("er"))`); used at ExportJob.scala:417 and :206-210; claim at modules/spark/README.md:465-467 | Run manifest `inputs.erDir = "s3://b/er"`, invoked with `--er "s3://b/er "` (trailing blank) | Discovery matches after `normalise`, but the raw value is passed as `erOverride`. `readMentions` then checks `s3://b/er /summary.json`, finds nothing and returns Left. AuthorMention and RESOLVES_TO go to `notExported` and the stage still succeeds. A leading blank makes Hadoop `Path` throw instead. So "the override changes nothing" is false for inputs the matcher accepts; the test at K27RunDiscoverySpec.scala:93-101 passes `" s3://b/er/ "` but never checks the `er` it returns. The committed stage files pass clean strings, so run 8 is not affected. Fix: under discovery, pass `None` (the manifest's erDir) or the normalised value. | spark-engineer | Re-read RunDiscovery:72-75, :126; ExportsMain:850-852; ExportJob:206-212, :417 |
| 2 | MINOR | infra/terraform/README.md:426 and :589-590 | Text: "the stage limits sum to about 11700 seconds (900 for Hadoop and entity resolution, 9000, 1800)" | The 900 is run 7's measured time for Hadoop plus ER, not a limit. Ten stages inherit `step_timeout_seconds = 3600` (variables.tf:19, with no override at envs/course/main.tf:160-166), so the limits sum to 36000 + 9000 + 1800 = 46800 s. A reader may think 12600 covers every stage limit. With `--stop-on-timeout`, a slow Hadoop or ER phase plus a long spark stage stops the execution before exports runs. Cost stays bounded; this is a documentation error only. | infra-engineer | Re-read variables.tf:16-20, :41-54; main.tf:36; envs/course/main.tf:160-166; K26 design report :64 (same conflation) |
| 3 | MINOR | infra/terraform/README.md:442-454 and :459-462 | Reading the step table of "The EMR pipeline" | The table stops at row 11 (`spark`) and has no row 12 `exports` (class ExportsMain; `--out`, `--j09`, `--er`; `--shuffle-partitions 64` in dblp-only only), although :401 and :589 say twelve steps. :461-462 says dblp-only passes `--shuffle-partitions 64` "to the `spark` stage" only, but dblp-only/exports.json:24 passes it too. | infra-engineer | Re-read README:442-462 and dblp-only/exports.json |
| 4 | MINOR | modules/spark/src/test/scala/org/scholarchain/spark/K27RunDiscoverySpec.scala (whole file); behaviour at ExportJob.scala:850-852 and RunDiscovery.scala:48, :64-65 | (a) ExportsMain reverted to `required("run")`, or ignoring `target.root`; (b) `s.isDirectory &&` removed from RunDiscovery:48 while a `run=x_$folder$` file exists; (c) a valid-JSON manifest whose `inputs` lacks `erDir` | All 10 tests still pass in each case. No test covers the stage's actual entry path (ExportsMain without `--run`), the EMRFS marker-file case, or the field-missing manifest (only "not json" is covered). Tests cannot catch a regression in the new stage invocation. | spark-engineer | Re-read every test; none calls ExportsMain (grep shows no ExportsMain reference in any test source) |

FINDINGS BY OWNER
spark-engineer: 1, 4
infra-engineer: 2, 3

Process note (not a finding): spark-engineer's python3 heredoc edit to /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/RunDiscovery.scala breaks its role law 8, which it disclosed itself. The final file content is normal.

Files reviewed:
/home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/RunDiscovery.scala
/home/majorandres/scholarchain/modules/spark/src/test/scala/org/scholarchain/spark/K27RunDiscoverySpec.scala
/home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/ExportJob.scala
/home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/Pipeline.scala
/home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/Inputs.scala
/home/majorandres/scholarchain/modules/spark/README.md
/home/majorandres/scholarchain/scripts/emr/stage-args/dblp-only/exports.json
/home/majorandres/scholarchain/scripts/emr/stage-args/dblp-only/spark.json
/home/majorandres/scholarchain/scripts/emr/stage-args/enriched/exports.json
/home/majorandres/scholarchain/scripts/emr/stage-args/enriched/spark.json
/home/majorandres/scholarchain/infra/terraform/modules/workflow/variables.tf
/home/majorandres/scholarchain/infra/terraform/modules/workflow/main.tf
/home/majorandres/scholarchain/infra/terraform/envs/course/main.tf
/home/majorandres/scholarchain/infra/terraform/envs/course/outputs.tf
/home/majorandres/scholarchain/infra/terraform/modules/iam/main.tf
/home/majorandres/scholarchain/scripts/run-bounded-pipeline.sh
/home/majorandres/scholarchain/scripts/lib/common.sh
/home/majorandres/scholarchain/scripts/check.sh
/home/majorandres/scholarchain/infra/terraform/README.md

---
Orchestrator notes (not part of the agent's report):
- Finding 2 also corrects the orchestrator. I told the human that "the stage limits add up to 11700 s (Hadoop+ER
  about 900, Spark 9000, exports 1800)". The 900 was run 7's measured Hadoop and ER time, not a limit. The ten
  Hadoop and ER stages each inherit a 3600 s limit, so the limits sum to 46800 s. 12600 s still covers the expected
  run (about 45 min) with a large margin, and the Spark and exports limits plus run 7's measured Hadoop and ER
  time. It does not cover every stage limit. The human's run-8 choice rested on my claim, so the correction is
  disclosed to the human.
- The four MINOR findings are routed as a repair round before the commit: findings 1 and 4 to spark-engineer, and
  findings 2 and 3 to infra-engineer. They touch disjoint files.
