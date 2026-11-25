STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 14, K31 repair round 1, code-reviewer finding 2. cleanup.sh does not carry the live Neptune writer class into its plans.

FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/scripts/cleanup.sh
- /home/majorandres/scholarchain/infra/terraform/README.md (the "Cleanup" section only. The file already had uncommitted edits from before this task, so `git diff` of it shows more than my hunk.)
No .tf file was touched.

COMMANDS RUN:
- `grep` and `sed -n` for inspection, `which jq`
- `bash -n scripts/cleanup.sh`
- `shellcheck -x scripts/cleanup.sh`
- `scripts/cleanup.sh --help`, which only prints the header
- `git diff ... | grep -n "^diff"`
The Grep tool was unavailable, so I used shell grep read-only. Nothing reached AWS or Terraform state. The guard blocked nothing.

TEST RESULTS: There are no unit tests for the scripts. I did not run the new state-read path because it needs Terraform state.

VALIDATION RESULTS:
- `bash -n`: OK.
- `shellcheck -x`: clean.
- `--help`: prints the header, including the new Neptune-class paragraph.
- `terraform fmt` and `validate`: not run, because no .tf file changed.

Fix design: I read the class with a read-only `terraform state show` and `sed`. I did not add a root output or use jq. Reasons:
- It needs no new output, so there is no .tf change.
- `state show` is a read, like the existing `state list`.
- The writer's address comes from the already-captured inventory (`before_file`) by regex `^module\.neptune\[[0-9]+\]\.aws_neptune_cluster_instance\.writer$`, so nothing is hardcoded.

Behavior:
- If the writer is in state, the script extracts `instance_class`.
- `db.t4g.medium` or `db.r6g.large`: it appends `-var neptune_instance_class=<class>` to `tf_vars` and prints `PRECHECK neptune writer class in state: ...`. `tf_vars` is used by the change plan, the destroy plan in list mode, and the saved destroy plan.
- `db.serverless`: it passes nothing, because the module ignores `instance_class` when serverless. It prints a PRECHECK line.
- Any other or empty value: `RESULT: REFUSED` (exit 2), nothing changed.
- If the writer is not in state, nothing is passed and the default applies.
- If `state show` fails, `set -e` and `pipefail` fail the script loudly.

Diff of the changes (scripts/cleanup.sh; the README hunk follows):
```
@@ header, after the "Greppable markers" line
+# Neptune class (K31): when module.neptune is in the state, the script reads the writer's current
+# instance_class with a read-only `terraform state show` (db.t4g.medium or db.r6g.large, else REFUSED;
+# serverless is skipped) and passes -var neptune_instance_class=<it>, so the change plan never resizes
+# the writer back to the default class before the destroy.
+#
@@ after the tf_vars=( ... ) array
+# The Neptune writer's instance class currently in the state (decision K31 load windows apply
+# db.r6g.large). Without it the change plan would resize the writer back to the default class
+# before the destroy: a useless reboot. Read-only `terraform state show`; refuse on an unknown class.
+neptune_writer="$(grep -E '^module\.neptune\[[0-9]+\]\.aws_neptune_cluster_instance\.writer$' "${before_file}" || true)"
+if [[ -n "${neptune_writer}" ]]; then
+  neptune_class="$(timeout "${SC_TF_TIMEOUT}" terraform -chdir="${env_dir}" state show -no-color "${neptune_writer}" \
+    | sed -n 's/^ *instance_class *= *"\([^"]*\)".*$/\1/p' | head -n 1)"
+  case "${neptune_class}" in
+    db.t4g.medium | db.r6g.large)
+      tf_vars+=(-var "neptune_instance_class=${neptune_class}")
+      printf 'PRECHECK neptune writer class in state: %s (carried into the plans)\n' "${neptune_class}"
+      ;;
+    db.serverless)
+      printf 'PRECHECK neptune writer is serverless: neptune_instance_class does not apply\n'
+      ;;
+    *)
+      refuse "neptune writer instance class in state is '${neptune_class}', not db.t4g.medium or db.r6g.large; nothing was changed"
+      ;;
+  esac
+fi
```
infra/terraform/README.md, Cleanup section, appended to the paragraph ending "...if it would touch the evidence module.":
```
+ The Neptune writer's current instance class is read
+ from the state (read-only `terraform state show`; `db.t4g.medium` or `db.r6g.large`, else the script
+ refuses) and passed as `neptune_instance_class`, so a writer left at `db.r6g.large` after a K31 load
+ window is not resized back before the destroy.
```

ASSUMPTIONS:
- The `terraform state show` output has a line of the form `instance_class = "db.r6g.large"`. This is standard provider output but I did not observe it here. The sed pattern is anchored to that form.
- The writer address in state matches the module-count form `module.neptune[N]`, as `main.tf` and the existing `^module\.(neptune|runtime_compute)\[` grep imply.

RISKS:
- The `state show` parse is unverified against live state. If the output format differed, the class would be empty and the script would refuse safely, not resize.
- `state show` may take a state lock briefly. It is a read-only command, and it is the same kind of call as the existing `state list`.

MANUAL ACTION REQUIRED: The human should run `scripts/cleanup.sh --list-only` before the Phase 15 destroy. With the writer at db.r6g.large, the change plan should show no `aws_neptune_cluster_instance.writer` update. This path is not yet exercised against real state. This is a script change, not an IAM, KMS, security group or bucket policy change. Whether it needs review beyond the code-reviewer re-check is the orchestrator's call.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer re-check of finding 2, then the human's list-only run.

Plan summary: plan not run. The task forbade plans and AWS or state access.
Environment variables (names only): SCHOLARCHAIN_STATE_BUCKET, TF_VAR_budget_email, AWS_PROFILE, SCHOLARCHAIN_TF_TIMEOUT_SECONDS. No new variable.
Human approval points: the human runs `--list-only` and the destroy with the admin profile. No apply was done, and nothing was committed.

---
Orchestrator notes (not part of the agent's report):
- Finding 2 is fixed by reading the live class with a read-only `terraform state show` and carrying it into
  cleanup's plans, with an allowlist and a refusal on any unknown value. It is unexercised against real state. The
  refusal is the safe fallback. It is re-checked by code-reviewer together with the storage-engineer repairs.
