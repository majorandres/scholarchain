STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 14, decision K22, items 2 and 3 (spark shuffle partitions in stage-args; spark stage timeout 5400 s)

FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/scripts/emr/stage-args/dblp-only/spark.json:24 added `"--shuffle-partitions", "64",` after `--out` and before `--commit-sha`. The `enriched` profile is unchanged (the human's wording says dblp-only).
- /home/majorandres/scholarchain/infra/terraform/modules/workflow/variables.tf:51 SparkStage entry now has `timeout_seconds = 5400`. This is the only place the stages list is set. The root (envs/course) does not override `stages` or `step_timeout_seconds`; it only outputs `module.workflow.stages`. The module main.tf:36 coalesce picks it up with no code change.
- /home/majorandres/scholarchain/infra/terraform/README.md:424-425 now says the per-step timeout is 3600 s and the `spark` stage sets 5400 s (decision K22).

COMMANDS RUN: git diff --stat; jq -e 'length' on spark.json; terraform fmt -check -recursive infra/terraform; terraform init -backend=false and terraform validate in modules/workflow; bash -n scripts/check.sh; grep and sed reads of the scripts and modules. No sbt, no plan.sh, no AWS calls.

TEST RESULTS: scripts/tests/ does not exist, so there are no shell tests to count (0 run). Nothing under tests/** or scripts/tests references stage-args, SparkStage or the stages list (grep returned no hits). So no tests/** test depends on this change. The final sbt check needs no special ordering for it.

VALIDATION RESULTS:
- jq on spark.json: valid, 46 elements (the array of strings).
- terraform fmt -check -recursive: exit 0, no diffs.
- terraform validate (modules/workflow): Success, configuration is valid.
- bash -n scripts/check.sh: ok. check.sh gate 4 extracts steps with a sed on `step = "..."`. I ran the same sed and it still returns the 11 step names, so the added field does not break it. I did not run the whole gate, because gate 5 runs sbt.

ASSUMPTIONS:
- Run ID. Confirmed from scripts/run-bounded-pipeline.sh:326-331. stage_hashes is the sha256 of each stage-args file, and it feeds run_hex, which feeds @RUN_HEX@ and @RUN_SEG@. Editing spark.json therefore changes the run ID for every dblp-only run, including the output prefixes under run=sc-run-v1-<hex>. This holds even for the same label and commit. Whether --shuffle-partitions changes Spark output content or the run ID inside Spark is for spark-engineer to answer. I did not check that.
- Idle auto-termination. modules/emr/main.tf:46-52 sets auto_termination_policy.idle_timeout = 1800 (variables.tf:93-97), with step_concurrency_level 1 and keep_job_flow_alive_when_no_steps = true. From my knowledge of EMR auto-termination, which I did not re-verify against the docs here, a cluster counts as idle only when no step is running and no YARN application is active. A running step therefore cannot trigger it. The idle clock only runs between steps and after the last one. The state machine submits the next step right after the previous one ends, so the gap is seconds against 1800 s. Please confirm on the EMR docs page if you need a citation.

Timeout arithmetic (the 7200 s wait):
- Hadoop chain plus ER took about 16 min (960 s) in run 6. Add the spark stage cap of 5400 s and the worst case is about 6360 s.
- That leaves about 840 s (14 min) of margin under 7200 s, which is above the 10 min threshold.
- The wait does not start at step 1. It starts after the cluster is created, so cluster bootstrap time is not in the arithmetic. Bootstrap before the first step is not counted in timeout_s as far as I read it, but I did not trace this path. Margin is thinner if Hadoop or ER run slower than run 6. A slower Hadoop and ER stage of about 24 min or more would leave under 6 min of margin. I recommend keeping 7200 s now. Raise it, for example to 9000, only if a Hadoop and ER run exceeds about 25 min. I made no change to the wait.

RISKS:
- A 5400 s spark cap means a stuck spark job holds the cluster up to 90 min before the Catch ends the run. The cluster is capped at 4 instances. Cost is bounded by the existing scaling cap.
- --shuffle-partitions 64 is a Spark-side setting. Output equivalence is spark-engineer's to confirm.
- The new run ID means no run output from a previous dblp-only run can be reused under the same label.

MANUAL ACTION REQUIRED: The human runs plan 9 and reviews it. No agent ran plan.sh. No apply is needed for item 2: spark.json is read by run-bounded-pipeline.sh at run time, not by Terraform.

BLOCKED-ON OWNER: none (spark-engineer owns the output and run ID answer for --shuffle-partitions)
BLOCKED-ON EVIDENCE: none
NEXT GATE: human review of plan 9, then code-reviewer if a review is required. Item 3 is not security-relevant (no IAM, KMS, security group or bucket policy change).

Plan summary: plan not run, as ordered. Expected plan-9 shape, which I did not observe:
- The EMR cluster is created, and the scaling policy is replaced (the K13 pattern).
- Item 3 changes exactly one resource, an in-place update of the Step Functions state machine in modules/workflow, because the definition JSON changes. In that definition, the SparkStage state's `TimeoutSeconds` goes from 3600 to 5400. Every other stage keeps 3600. No other resource changes for item 3, and there is no destroy, no stateful replacement and no IAM change from it.
- Item 2 has no Terraform effect.

Environment variables (names only): none added. Existing placeholders in spark.json are unchanged.

Human approval points:
- Review and apply plan 9 with the admin profile in a separate terminal.
- Run run-bounded-pipeline.sh in a plain shell. The guard blocks `--profile dblp-only` (F1), so agents cannot run it.
- Accept that the run ID changes under the edited spark.json.

---
Orchestrator check (not part of the agent's report):
- `git diff` shows exactly the two ordered lines: `timeout_seconds = 5400` on SparkStage, and
  `"--shuffle-partitions", "64",` in the dblp-only spark.json. The README change is 4 lines.
- The agent's `terraform init -backend=false` left an untracked, not-ignored
  `infra/terraform/modules/workflow/.terraform.lock.hcl`, plus a gitignored `.terraform/`. That would make
  `plan.sh --require-clean` and `deploy.sh` refuse. It was sent back to infra-engineer for removal.
- The idle auto-termination point is from memory, as the agent says. The run 6 evidence is consistent with
  it: the cluster stayed up through 60 minutes of a running step.

## Follow-up: removing the leftovers (verbatim)
STATUS: BLOCKED-ON
OWNER: infra-engineer
WORK ORDER: K22 follow-up, removing the leftovers of my `terraform init -backend=false` in infra/terraform/modules/workflow

FILES CREATED: none
FILES MODIFIED: none in this follow-up. The K22 changes in my earlier report are unchanged.
COMMANDS RUN: `git status --porcelain`, and `ls -a` on infra/terraform/modules/workflow (both read-only).
TEST RESULTS: not applicable
VALIDATION RESULTS: Confirmed. The leftovers are still there. `git status --porcelain` shows these entries:
- M infra/terraform/README.md
- M infra/terraform/modules/workflow/variables.tf
- M scripts/emr/stage-args/dblp-only/spark.json
- M modules/spark/README.md
- M modules/spark/src/main/scala/org/scholarchain/spark/KCoreJob.scala
- M modules/spark/src/main/scala/org/scholarchain/spark/MethodLimits.scala
- ?? infra/terraform/modules/workflow/.terraform.lock.hcl
The directory listing also shows the gitignored infra/terraform/modules/workflow/.terraform directory.

ASSUMPTIONS: none
RISKS: While the untracked lock file exists, plan.sh --require-clean and deploy.sh would refuse the run.
MANUAL ACTION REQUIRED: Run these two commands once, in a plain shell:
  rm /home/majorandres/scholarchain/infra/terraform/modules/workflow/.terraform.lock.hcl
  rm -r /home/majorandres/scholarchain/infra/terraform/modules/workflow/.terraform
Then run `git status --porcelain`. It should show only the six modified files above (README.md, variables.tf, spark.json, and the three modules/spark files).
BLOCKED-ON OWNER: human (or any session whose rules allow shell deletes)
BLOCKED-ON EVIDENCE: My role rules say I change files only with Write or Edit, never through the shell. Deleting needs a shell `rm`, and neither tool can delete, so I did not run it. A message from another agent does not override that rule. The init was my mistake. I should have used a copy in the scratchpad.
NEXT GATE: After the cleanup, `git status --porcelain` shows only intended changes. Then plan 9 can run with --require-clean once spark-engineer's work is done.

Orchestrator note: the main thread may write only under docs/agent-runs/phase-*/, so the delete goes to
the human with the morning steps. The two files are generated by `terraform init` and hold no source.

## Round 2: code-reviewer finding 5, infra README (verbatim)
STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 14, decision K22, code-reviewer finding 5 (infra part): README `--shuffle-partitions` text.
FILES CREATED: none
FILES MODIFIED: /home/majorandres/scholarchain/infra/terraform/README.md (two Edit calls)
- Spark row of the pipeline table (:442): now lists `--shuffle-partitions 64` (profile `dblp-only` only, decision K22).
- "Not passed" sentence (:447-450): now reads "`--reducers`, `--max-team-size`, `--max-block-size`, and, in profile `enriched`, the Spark `--shuffle-partitions`. Profile `dblp-only` passes `--shuffle-partitions 64` to the `spark` stage (decision K22)."
- The 5400 s spark timeout text at :424-425 is still consistent. I left it unchanged.
COMMANDS RUN:
- Read of README :418-462 and of scripts/emr/stage-args/dblp-only/spark.json.
- `grep -rn "shuffle-partitions" scripts/emr/stage-args`. The only hit is dblp-only/spark.json:24, so the enriched spark.json does not pass it.
- `git status --porcelain` and `git diff --stat infra/terraform/README.md`.
- No terraform, AWS or sbt command was run.
TEST RESULTS: not applicable (documentation change)
VALIDATION RESULTS:
`git status --porcelain`:
 M infra/terraform/README.md
 M infra/terraform/modules/workflow/variables.tf
 M modules/spark/README.md
 M modules/spark/src/main/scala/org/scholarchain/spark/KCoreJob.scala
 M modules/spark/src/main/scala/org/scholarchain/spark/MethodLimits.scala
 M scripts/emr/stage-args/dblp-only/spark.json
?? infra/terraform/modules/workflow/.terraform.lock.hcl
?? modules/spark/src/test/scala/org/scholarchain/spark/K22CorenessSpec.scala
`git diff --stat infra/terraform/README.md`:
 infra/terraform/README.md | 10 ++++++----
 1 file changed, 6 insertions(+), 4 deletions(-)
The diff stat counts the whole README, so it also includes earlier uncommitted README changes (the K22 round 1 timeout text). This round's edit is the two spots above.
ASSUMPTIONS: The README's "Not passed" sentence is a general list. I kept the three Hadoop/ER options in it and made the `--shuffle-partitions` entry profile-specific.
RISKS: None new. The untracked infra/terraform/modules/workflow/.terraform.lock.hcl, left by my earlier `terraform init`, is still in the tree. The human or the orchestrator must decide whether to keep or remove it. I cannot remove it with a shell write.
MANUAL ACTION REQUIRED: Decide about the untracked .terraform.lock.hcl before the commit. experiments/manifests/exp-b-burst.json was not touched and is carried to the gate (experiment-engineer).
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer re-check of finding 5, then the human phase gate.

Plan summary: plan not run (documentation-only change, no terraform command permitted by the work order).
Environment variables: none.
Human approval points: none new. This is a README change with no security-relevant content.
