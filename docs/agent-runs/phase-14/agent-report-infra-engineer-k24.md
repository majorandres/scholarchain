STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 14, decision K24: set the SparkStage timeout_seconds to 9000 and update the README to match.

FILES CREATED: none
FILES MODIFIED (this order, via Edit only):
- /home/majorandres/scholarchain/infra/terraform/modules/workflow/variables.tf (line 51: 5400 -> 9000)
- /home/majorandres/scholarchain/infra/terraform/README.md (lines 424-425)

COMMANDS RUN:
- grep -rn "5400\|7200" over infra/terraform and scripts, excluding .terraform
- terraform fmt -check -recursive infra/terraform (exit 0)
- git diff --stat, git diff (the two files), git status --porcelain

TEST RESULTS: none run (no sbt, as ordered).

VALIDATION RESULTS: terraform fmt -check passed with exit 0 and no files listed. I did not run init, validate, plan.sh or any AWS call, as ordered.

Grep for "5400" and "7200" in infra/terraform and scripts. Every hit:
- infra/terraform/README.md:330 is "default 7200" for the apply wait. It is unrelated to the spark stage and was left unchanged.
- infra/terraform/README.md:425 was the old 5400 text. I changed it to 9000.
- infra/terraform/modules/workflow/variables.tf:51 was the SparkStage 5400. I changed it to 9000.
- scripts/check.sh:25 and :167 are the sbt gate timeout, default 5400. They are unrelated to the spark stage and were left unchanged.
- scripts/run-bounded-pipeline.sh:57 documents the Terraform call bound, default 7200. Line 94, `timeout_s=7200`, is the pipeline wait default. I did not edit this script, so its default stays 7200.
- scripts/plan.sh:20, scripts/cleanup.sh:70 and :85, scripts/deploy.sh:43, scripts/archive-evidence.sh:230 and scripts/lib/common.sh:29 are Terraform call bounds, default 7200. They are unrelated and were left unchanged.
- No other place in the README states the 7200 s wait as sufficient for the spark stage.

git diff --stat (the whole tree; the non-infra files are the uncommitted K22 work that I did not touch):
```
 infra/terraform/README.md                          |  10 +-
 infra/terraform/modules/workflow/variables.tf      |   2 +-
 modules/spark/README.md                            |  38 +++---
 .../scala/org/scholarchain/spark/KCoreJob.scala    | 151 ++++++++++++---------
 .../org/scholarchain/spark/MethodLimits.scala      |   5 +-
 .../scala/org/scholarchain/spark/Pipeline.scala    |   2 +-
 scripts/emr/stage-args/dblp-only/spark.json        |   1 +
 7 files changed, 124 insertions(+), 85 deletions(-)
```

The diff below is against HEAD. It therefore also contains the earlier uncommitted K22 edits in these two files (the 5400 introduction and the shuffle-partitions text). My K24 edits are the lines that carry 9000 and the --timeout-seconds note.

git diff of the two files:
```
diff --git a/infra/terraform/README.md b/infra/terraform/README.md
@@ -421,8 +421,8 @@ gate).
-step runs through `command-runner.jar`, has the per-step timeout (`step_timeout_seconds`, 3600 seconds,
-a stage may set `timeout_seconds`) and the same failure path (`ActionOnFailure` `CANCEL_AND_WAIT`, and a
+step runs through `command-runner.jar`, has the per-step timeout (`step_timeout_seconds`, 3600 seconds;
+a stage may set `timeout_seconds`, and the `spark` stage sets 9000 seconds, decisions K22 and K24; a 9000 second spark stage needs `run-bounded-pipeline.sh --timeout-seconds` above its default of 7200, and the human uses 10800) and the same failure path (`ActionOnFailure` `CANCEL_AND_WAIT`, and a
@@ -439,13 +439,15 @@
-| 11 | `spark` | ... | `--j09`, `--er`, `--out`, `--commit-sha`, and the `SCHOLARCHAIN_*` driver environment |
+| 11 | `spark` | ... | `--j09`, `--er`, `--out`, `--commit-sha`, `--shuffle-partitions 64` (profile `dblp-only` only, decision K22), and the `SCHOLARCHAIN_*` driver environment |
@@ -- (paragraph after the table)
-configured defaults hold: `--reducers`, `--max-team-size`, `--max-block-size`, `--shuffle-partitions`.
+configured defaults hold: `--reducers`, `--max-team-size`, `--max-block-size`, and, in profile `enriched`,
+the Spark `--shuffle-partitions`. Profile `dblp-only` passes `--shuffle-partitions 64` to the `spark` stage
+(decision K22).
diff --git a/infra/terraform/modules/workflow/variables.tf b/infra/terraform/modules/workflow/variables.tf
@@ -48,7 +48,7 @@ variable "stages" {
-    { state = "SparkStage", step = "spark", args_key = "sparkArgs" },
+    { state = "SparkStage", step = "spark", args_key = "sparkArgs", timeout_seconds = 9000 },
```
The table row and paragraph hunks are shown abridged. They are earlier K22 changes, not K24. The git diff output is the full text.

Note on the diff base: HEAD has no timeout_seconds on SparkStage at all. K22's 5400 was uncommitted, so against HEAD the variables.tf diff shows the stage gaining timeout_seconds = 9000.

git status --porcelain:
```
 M infra/terraform/README.md
 M infra/terraform/modules/workflow/variables.tf
 M modules/spark/README.md
 M modules/spark/src/main/scala/org/scholarchain/spark/KCoreJob.scala
 M modules/spark/src/main/scala/org/scholarchain/spark/MethodLimits.scala
 M modules/spark/src/main/scala/org/scholarchain/spark/Pipeline.scala
 M scripts/emr/stage-args/dblp-only/spark.json
?? infra/terraform/modules/workflow/.terraform.lock.hcl
?? modules/spark/src/test/scala/org/scholarchain/spark/K22CorenessSpec.scala
?? modules/spark/src/test/scala/org/scholarchain/spark/PeelingOracle.scala
```

ASSUMPTIONS:
- The README wording is my own rewrite of the K22 sentence, and it carries the K24 and --timeout-seconds note inline.
- The orchestrator context lists the untracked infra/terraform/modules/workflow/.terraform.lock.hcl in the initial git status. It was there before my edit, and I did not create it.

RISKS:
- The untracked .terraform.lock.hcl in modules/workflow will still block `plan.sh --require-clean` until the human removes it or ignores it. I did not touch it, because I am not allowed to delete files through the shell and it is outside this order.
- A 9000 s spark stage exceeds the run-bounded-pipeline.sh default wait of 7200. The human must pass --timeout-seconds 10800 on run 7. Without that, the script gives up before the stage's own timeout.
- Step timeouts of this size mean a hung Spark step holds the cluster for up to 150 min, which is a cost exposure. The human chose it.

MANUAL ACTION REQUIRED:
- The human runs plan.sh for plan 9 and signs the checksum.
- The human removes the untracked .terraform.lock.hcl if plan.sh --require-clean is used.
- The human applies with the admin profile in a separate terminal.
- The human runs run 7 with --timeout-seconds 10800.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The human runs plan.sh for plan 9 and signs the checksum. The change touches no security-relevant resources, so code-reviewer review is not required for this value change. Then the human applies.

Plan summary: plan not run, as ordered, so there is no checksum. Expected plan-9 effect (not observed): one in-place update (about 1 change, 0 add, 0 destroy). It is the Step Functions state machine definition, where the SparkStage TimeoutSeconds becomes 9000. No stateful replacements, no IAM changes, no new high-cost resources.

Environment variables (names only): SCHOLARCHAIN_TF_TIMEOUT_SECONDS, SCHOLARCHAIN_SBT_TIMEOUT_SECONDS (both mentioned in the grep output, neither set or changed).

Human approval points: signing the plan-9 checksum and applying it; running run 7 with --timeout-seconds 10800.

---
Orchestrator check (not part of the agent's report):
- `git diff` of variables.tf shows one line: SparkStage gains `timeout_seconds = 9000` (against HEAD).
  README:425 reads 9000 with the `--timeout-seconds` note. No "5400" remains in infra/terraform or
  modules/spark. No new untracked file was created (no terraform init this time).
- The agent's "1 change, 0 add, 0 destroy" is the K24 effect alone. With the terminated cluster, plan 9 as a
  whole should be 2 to add, 1 to change, 1 to destroy (K13 pattern plus this in-place update).
- No code-reviewer pass for K24. It is a value the human dictated, in a non-security resource, and not a checked
  path, so the 03:06 `sbt check` still holds.
