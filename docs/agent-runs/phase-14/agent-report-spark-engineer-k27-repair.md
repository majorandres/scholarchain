STATUS: COMPLETE
OWNER: spark-engineer
WORK ORDER: Phase 14, decision K27, repair round for review findings 1 and 4.

FILES CREATED: none
FILES MODIFIED (all under modules/spark):
- src/main/scala/org/scholarchain/spark/RunDiscovery.scala
  - Finding 1: `resolve` now returns `Resolved(root, discovered = true, None)` under discovery. It returned the raw `--er` before (the old line 126).
  - I chose `None` so ExportJob uses `info.erDir`, the value Main recorded in the matched manifest. A normalised value would work too, but `None` has one source of truth and cannot differ from the matched manifest.
  - `--run` with `--er` is unchanged (`Resolved(run, false, a.get("er"))`).
  - I also updated the `Resolved` scaladoc.
- src/main/scala/org/scholarchain/spark/ExportJob.scala (ExportsMain, around lines 835-858)
  - New `def target(a: Map[String,String], conf: Configuration): RunDiscovery.Resolved = RunDiscovery.resolve(a, conf)`.
  - `main` now calls `target(...)` and passes `t.root` and `t.er` to `ExportJob.run`.
  - No behaviour change, and `ExportJob.run` is untouched.
- README.md, the run-discovery paragraph near the old lines 465-467
  - It now says `--er` is an override only with `--run`.
  - Under discovery `--er` only selects the run and `er = None`, so the export reads the manifest's `erDir`, even when `--er` matched only after normalisation.
- src/test/scala/org/scholarchain/spark/K27RunDiscoverySpec.scala
  - The existing test "exactly one match is chosen" now asserts `r.er == None`. It asserted `Some(...)` before.
  - New tests (spec is now 14 tests):
    - "under discovery no er override is passed, even when --er matched only after normalising" (line 54). It runs --er values " s3://b/er/ ", "s3://b/er/", "s3://b/er  " and "\ts3://b/er//" against manifest erDir "s3://b/er" and asserts `er == None` for each. This covers finding 1 and fails if the raw `--er` is passed again.
    - "ExportsMain.target without --run discovers the run and hands its root on" (line 65). It covers finding 4(a).
      - With out, j09 and er "e2/ " (and a stray rows-per-file), the target is `run=b` with `discovered = true` and `er = None`.
      - With `--run`, the target is `Resolved(run, false, Some("e9"))`.
      - It fails if `target` or main go back to `required("run")` or ignore the discovered root, as far as the `target` function goes. See RISKS.
    - "an EMRFS folder marker file and _SUCCESS are not runs" (line 81). It covers 4(b).
      - It creates the FILE `run=x_$folder$`, a FILE named `run=file`, and `_SUCCESS`.
      - It expects exactly one candidate, `run=good`, and no "skipped" in the refusal message.
      - It fails if `isDirectory` is dropped.
    - "a valid manifest lacking inputs.erDir or inputs.j09Dir is skipped and counted" (line 95). It covers 4(c).
      - Manifests are `{"inputs":{"j09Dir":..}}`, `{"inputs":{"erDir":..}}` and `{"runId":..}` (no inputs at all), next to a good run.
      - The good run is selected, and the refusal says "examined 4" and "skipped 3" and names all three directories. There is no crash.
- scalafmt reformatted the two main files and the spec in place (`sbt sparkAnalytics/scalafmt` and `sparkAnalytics/Test/scalafmt`).

COMMANDS RUN:
- `sbt sparkAnalytics/scalafmt sparkAnalytics/Test/scalafmt`: success.
- `sbt check`, run after my last source change, with output to a scratchpad log. The first two attempts failed before running: sbt could not create /run/user/1001 (AccessDeniedException), then the socket path was too long. I set `XDG_RUNTIME_DIR=/tmp/claude-1001/x` and re-ran.
- The guard blocked two of my commands. One had a `$VAR` write target and one used `bash -c`. I did not work around either: I used a literal path and dropped the `bash -c`. Both were my own formatting mistakes, not guard defects.
- `ps`, `pgrep`, `tail --pid` and `grep` for waiting and inspection. No background loops are left running.

TEST RESULTS:
- Final observed output of `sbt check`: `[info] Test marker updated after 9 passing test tasks` then `[success] Total time: 1035 s (0:17:15.0), completed Nov 24, 2026, 3:03:46 PM`. The command's exit code was 0.
- Final summary lines: Passed 534, Passed 201 and Passed 375, each with Failed 0 and Errors 0. Earlier passes in the same log: 360, 396 (1 ignored), 57, 212, 451, 123 and 50 (1 ignored).
- `K27RunDiscoverySpec` finished with `0 failed, 0 ignored, 14 total`. It shows twice in the log, in two sbt phases.
- I did not run the new tests against the old code. They are written to fail on the reverted code, but I did not demonstrate that.

VALIDATION RESULTS:
- Spark tests and the integrationTests project passed within `sbt check`. I ran no local Spark integration run in this round.
- No counts or metrics changed. Metric version `spark-metrics-v1` is unchanged.

ASSUMPTIONS:
- Under discovery the matched manifest's `erDir` is the correct ER input. `--er` was only the selection key.
- `target` is a thin delegate to `resolve`, so the test covers the entry function but not the `main` body itself.

RISKS:
- Test (a) cannot catch `main` bypassing `target` and calling `required("run")` directly, because `main` needs a SparkSession. The main body is now three lines, `target(a, conf)` then `ExportJob.run(spark, t.root, params, t.er)`, and review can verify it by reading.
- `sbt check` took about 17 minutes.
- Fixing sbt needed an `XDG_RUNTIME_DIR` override (a short scratchpad path). `/run/user/1001` does not exist in this WSL session. The orchestrator may hit the same failure.

MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none (the two guard blocks were my own command-form mistakes and were not worked around)
NEXT GATE: code-reviewer re-review of K27 findings 1 and 4.

Graph and metric counts: not applicable. This round changes argument resolution only, with no run or time window.
Partitioning and shuffle: unchanged. Discovery reads only small `run-manifest.json` files on the driver.
Output paths: unchanged. Exports still go to `<run root>/export/`.

---
Orchestrator notes (not part of the agent's report):
- Checked after the agent finished:
  - `git status` lists the same ten K27 paths and nothing else;
  - `pgrep -xc java` and `pgrep -xc sleep` both return 0, so no build or wait loop is left running.
- The marker line ("Test marker updated after 9 passing test tasks") is the agent's observation. I do not read the
  marker. The Stop hook is the check.
- Orchestrator guard block: an `awk '$3=="java" || $3=="sleep"'` was blocked under X1. This is the documented awk
  `$`-field false block. I did not retry it and used `pgrep` instead.
- The agent's two guard blocks (a `$VAR` write target and `bash -c`) came from command forms it should have avoided.
  It did not work around either.
