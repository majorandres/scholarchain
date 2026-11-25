STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 14, decision K27. Read-only re-review after the repair round. It checks that review findings 1 to 4 from docs/agent-runs/phase-14/review-report-k27.md are closed and that the repairs added no new defects. It also briefly re-confirms the whole 10-path change.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). I used only Read, Grep and Glob. I could not run git, so I reviewed each file's final content.
TEST RESULTS: Reported, not observed. spark-engineer reports that `sbt check` succeeded with exit 0 and that K27RunDiscoverySpec ran 14 tests with 0 failures. The file modules/spark/target/test-reports/TEST-org.scholarchain.spark.K27RunDiscoverySpec.xml agrees: tests="14" failures="0" errors="0", listing the 14 test names. That file is a build artifact, not a run I watched. spark-engineer also says it did not run the new tests against the old code. My regression analysis below is by reading only. infra-engineer ran no tests (README only).
VALIDATION RESULTS:
Finding 1: CLOSED.
- RunDiscovery.scala:130 now returns `Resolved(root, discovered = true, None)` under discovery.
- The `--run` path at :116 is unchanged: `Resolved(run, discovered = false, a.get("er"))`.
- With `None`, ExportJob.scala:417 `erOverride.getOrElse(info.erDir)` uses the erDir of the matched manifest. That is the same path `--run` without `--er` already took, so it adds no new code path.
- ExportsMain (ExportJob.scala:835-866):
  - `target` (:835-838) is a pure delegate to `RunDiscovery.resolve`.
  - I read the whole `main` body. At :856 it calls `target(a, spark.sparkContext.hadoopConfiguration)`, and at :858 it calls `ExportJob.run(spark, t.root, params, t.er)`.
  - Nothing in `main` reads `a("run")` or `a("er")` directly, so `main` does not bypass `target`.
  - A discovery refusal (IllegalArgumentException) is thrown inside the `try` and reaches `spark.stop()`, so the step fails cleanly.
- The run-discovery paragraph in modules/spark/README.md (:460-477) is accurate. It says `--er` is an override only with `--run`, and that under discovery `er = None` and the manifest's erDir is read. The scaladoc at ExportJob.scala:823-831 and RunDiscovery.scala:34-37 agrees.
Finding 4: CLOSED. By reading, each named regression fails at least one test:
- Finding 1 regression (passing the raw `--er` again): K27RunDiscoverySpec.scala:54-63 asserts `r.er == None` for " s3://b/er/ ", "s3://b/er/", "s3://b/er  " and "\ts3://b/er//". With the raw value, `r.er` would be `Some(raw)`, so the test fails. The updated test at :50 fails the same way.
- (a) `target` going back to `required("run")`/`a("run")`, or ignoring the discovered root: :65-79 calls `ExportsMain.target` without `--run`.
  - `a("run")` would throw NoSuchElementException.
  - A wrong root fails the assertion `endsWith("/run=b")` at :74.
  - The `--run` branch is asserted at :76-77.
  - What the test cannot catch (`main` bypassing `target`) I closed by reading `main`, as above.
- (b) Dropping `s.isDirectory` at RunDiscovery.scala:50: `candidates` would return 3 roots (run=file, run=good, and run=x_$folder$), and `assertEquals(roots.size, 1)` at :88 fails. Without the filter, opening the two files' `run-manifest.json` children fails inside `Try`, so they would be counted, not crash.
- (c) A manifest without erDir or j09Dir, at :95-115:
  - If a missing field became an exception (no `Try`), `resolve` at :108 would throw NoSuchElementException, not select run=good, and the test fails.
  - If a missing field became `Some("")`, the "skipped 3" assertion at :112 fails.
- Fixtures are sound:
  - "run=x_$folder$" at :84 is a plain Scala string literal with no `s` interpolator, so `$` is literal on Scala 2.12.
  - `$` and `=` are legal in Linux file names. Hadoop `Path(parent, child)` parses the child with no colon, so it is fine.
  - Files.write creates no .crc side files.
  - `normalise("e2/ ")` gives "e2" (trim, then drop the trailing `/`), and String.trim strips `\t`.
  - The stray `rows-per-file` key at :70 is ignored by `resolve`.
  - Each test uses its own temporary directory and cleans it up.
Finding 2: CLOSED.
- infra/terraform/README.md:426 now gives the limits as stated in the work order:
  - Ten Hadoop and entity-resolution stages at 3600 each, through step_timeout_seconds.
  - spark at 9000 and exports at 1800.
  - Sum 46800 s.
- The source agrees: variables.tf:16-20 and :42-53. The ten stages are j01, j02, j03, j04, j07, j08, j05, j06, j09 and entity-resolution.
- The README separates measured times from limits: run 7 took about 15 min for Hadoop and ER and 20 m 10 s for spark. The orchestrator's note says these match the run-7 records.
- It says correctly what `--timeout-seconds 12600` covers: the expected run, and the spark and exports limits plus run 7's measured Hadoop and ER time. It does not cover the sum of all stage limits.
- That matches run-bounded-pipeline.sh:96 (default 7200), :434 (deadline) and :451-452 (stop-execution only with `--stop-on-timeout` while still RUNNING).
- The comment at lines 590-591 is consistent with line 426.
- A grep for "11700" in scripts/** and infra/terraform/** finds nothing. A grep for "900 for" or "about 900" finds nothing either.
Finding 3: CLOSED.
- README row 12 `exports` (:455) is correct. It names class ExportsMain and spark-submit in cluster mode. Its arguments are `--out`, `--j09` and `--er`, the same strings as spark. It notes `--shuffle-partitions 64` for dblp-only only, and timeout 1800 s.
- That matches dblp-only/exports.json:4 and :21-24, enriched/exports.json:21-23 (no shuffle option), and variables.tf:53.
- Lines 461-463 now say that enriched keeps the default and that dblp-only passes 64 to `spark` and `exports`, which matches both files.
Whole change re-confirmed (briefly):
- Both exports.json files are unchanged from what I approved: same conf block, `@JAR_SPARK@`, ExportsMain class, and same `--out`, `--j09` and `--er` placeholders, with no `--run` or `--commit-sha`.
- variables.tf:52-53 and the main.tf comment are unchanged.
- run-bounded-pipeline.sh:462-495 is unchanged:
  - The leaf check reads run-manifest.json, then load-manifest.json.
  - The phase6 head-object is a read ending in `|| true`.
  - Building the arrays is safe under `set -u`.
- RunDiscovery's listing, matching and refusal messages are unchanged apart from :128-130.
- The orchestrator reports that `git status` still shows the same 10 paths. I did not observe that.
- spark-engineer's repair touched only modules/spark/**, and infra-engineer's touched only infra/terraform/README.md. No ownership, security, IAM, secret or account-ID issue.
ASSUMPTIONS:
- The orchestrator's `git status` and the agents' file lists are accurate. I cannot diff.
- EMRFS listing behaviour is as assumed in the first review: `run=*` common prefixes are listed as directories, and `_$folder$` markers as files.
RISKS:
- The new tests have not been shown to fail on the reverted code. My claim that they do rests on reading the code.
- No EMR run of ExportsMain has been observed, and the 1800 s exports limit is still an estimate. The README says so.
- Process notes, not findings. spark-engineer reports two guard blocks (a `$VAR` write target and `bash -c`). infra-engineer reports one X1 block of a Python edit script. Neither agent retried or worked around its block, and every file change was made in the agent's own fence. infra-engineer's attempt went against the work order's "Write or Edit only" instruction, and the orchestrator has already disclosed it to the human.
MANUAL ACTION REQUIRED: none for this review.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human commit of the 10-path K27 change, then package.sh, plan 11 and run 8.

VERDICT: APPROVE

FINDINGS (ranked, most severe first)
none. Prior findings 1 to 4 are verified closed, and I found no new defect.

FINDINGS BY OWNER
none

Files reviewed:
/home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/RunDiscovery.scala
/home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/ExportJob.scala (:193-220, :318-322, :417, :823-867)
/home/majorandres/scholarchain/modules/spark/src/test/scala/org/scholarchain/spark/K27RunDiscoverySpec.scala
/home/majorandres/scholarchain/modules/spark/README.md (:451-477, :748-759)
/home/majorandres/scholarchain/infra/terraform/README.md (:395-474, :575-624)
/home/majorandres/scholarchain/infra/terraform/modules/workflow/variables.tf
/home/majorandres/scholarchain/infra/terraform/modules/workflow/main.tf (comment)
/home/majorandres/scholarchain/scripts/emr/stage-args/dblp-only/exports.json
/home/majorandres/scholarchain/scripts/emr/stage-args/enriched/exports.json
/home/majorandres/scholarchain/scripts/run-bounded-pipeline.sh (:96-168, :433-495)
/home/majorandres/scholarchain/modules/spark/target/test-reports/TEST-org.scholarchain.spark.K27RunDiscoverySpec.xml (build artifact, corroboration only)

---
Orchestrator notes (not part of the agent's report):
- K27 is approved with no open finding. Next: the human's commit, `package.sh`, plan 11 and run 8.
- Orchestrator guard block while preparing the commit block: a read-only grep of my own records, whose pattern
  included the phrase "git commit", was blocked under P2. This is the documented false block for guarded phrases in
  grep patterns. I did not retry it and read `human-approvals.md` with the Read tool instead.
