STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 14, decision K31. Read-only analysis of Neptune sizing for the bulk loader, and the toggles-off plan for tonight. No files edited, nothing applied, nothing committed.

FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: grep and sed over infra/terraform/** and scripts/plan.sh. Three read-only `aws neptune describe-orderable-db-instance-options ... --query 'length(OrderableDBInstanceOptions)' --profile scholarchain-ro` calls, for db.r6g.large, db.r5.large and db.r6g.xlarge. Counts only.
TEST RESULTS: not run (analysis only)
VALIDATION RESULTS: Orderable option counts for engine neptune 1.4.8.1 in the CLI's default Region (not verified to be us-east-1; I did not print the Region). db.r6g.large returned 2, db.r5.large returned 2 and db.r6g.xlarge returned 2. A count above zero means the class is orderable. I did not re-check db.t4g.medium; the variable description at modules/neptune/variables.tf:71 says it was verified earlier.

## 1. How Neptune size is set today

- `infra/terraform/modules/neptune/variables.tf:41-50`: `capacity_mode` defaults to "provisioned". Validation at :46-49 allows only "provisioned" or "serverless".
- `modules/neptune/variables.tf:52-56`: `instance_class` defaults to "db.t4g.medium". It has no validation or allowlist.
- `modules/neptune/variables.tf:58-62`: `serverless_min_ncu` defaults to 1. No validation.
- `modules/neptune/variables.tf:64-68`: `serverless_max_ncu` defaults to 4. No validation.
- `modules/neptune/variables.tf:70-74`: `engine_version` defaults to "1.4.8.1". No validation.
- `modules/neptune/main.tf:19`: `serverless = var.capacity_mode == "serverless"`.
- `modules/neptune/main.tf:62-69`: the cluster has a `serverless_v2_scaling_configuration` block only in serverless mode, using min and max NCU.
- `modules/neptune/main.tf:77`: the writer's `instance_class = local.serverless ? "db.serverless" : var.instance_class`.
- `envs/course/main.tf:201-216` is the module call. It passes only `capacity_mode = var.neptune_capacity_mode` (:213), `deletion_protection` (:214) and `port` (:215). It does not pass `instance_class`, `serverless_min_ncu`, `serverless_max_ncu` or `engine_version`.
- `envs/course/variables.tf:127-131`: `neptune_capacity_mode` defaults to "provisioned". It has no validation in the env; the module's validation catches a bad value.
- The only Neptune-size variable envs/course exposes is `neptune_capacity_mode`. Instance class and max NCU are not exposed.
- `scripts/plan.sh` passes only `analytics_enabled`, `runtime_enabled`, `image_tag` and `master_instance_type` (:155-160). It has no way to pass any Neptune variable. The only extra flag is `--emr-primary-type`, allowlisted to m5.xlarge at :101-102.
- A raw `-var` given directly to terraform would work for a manual plan. It would not go through plan.sh's record or checksum flow, so deploy.sh would not accept it. Also, the env variable does not exist yet, so a `-var` would fail today.

## 2. Options (diffs shown as text, not applied)

Both options need a change in envs/course, because nothing is exposed today.

### 2a. Expose `neptune_instance_class` (provisioned)

envs/course/variables.tf, after line 131:
```
variable "neptune_instance_class" {
  description = "Neptune instance class in provisioned mode. db.t4g.medium (default, 4 GiB) or db.r6g.large (16 GiB) for a bulk-load window (decision K31)."
  type        = string
  default     = "db.t4g.medium"
  validation {
    condition     = contains(["db.t4g.medium", "db.r6g.large"], var.neptune_instance_class)
    error_message = "neptune_instance_class must be db.t4g.medium or db.r6g.large."
  }
}
```
envs/course/main.tf, in the module "neptune" call after line 213:
```
  instance_class      = var.neptune_instance_class
```
scripts/plan.sh, three changes:
- Add `neptune_instance_class="db.t4g.medium"` next to the `emr_primary_type` default, and update the header comment and usage text.
- Add a flag case after the `--emr-primary-type` case (:81-85):
```
    --neptune-instance-class)
      [[ $# -ge 2 ]] || sc_usage_error "--neptune-instance-class needs db.t4g.medium or db.r6g.large"
      neptune_instance_class="$2"
      shift 2
      ;;
```
- Add an allowlist check after :102:
```
[[ "${neptune_instance_class}" == "db.t4g.medium" || "${neptune_instance_class}" == "db.r6g.large" ]] \
  || sc_usage_error "--neptune-instance-class must be db.t4g.medium or db.r6g.large"
```
- Add `-var "neptune_instance_class=${neptune_instance_class}" \` to the plan call at :155-160. Also add it to the :152 step line, the :195 PLAN-SUMMARY line and the record output near :203, so the signed plan shows it.

Plan effect:
- Tomorrow's runtime-on plan is a fresh create, so only adds appear. Cluster, instance and the other runtime resources are all adds, with no destroys.
- On an existing cluster, an instance_class change is an in-place modify of `aws_neptune_cluster_instance.writer`. `apply_immediately = true` at modules/neptune/main.tf:81 means a reboot and a few minutes of downtime. The cluster and its data are untouched.

Price (unverified, my recollection of us-east-1 on-demand): db.t4g.medium is about $0.07 per hour. db.r6g.large is about $0.29 per hour, so a 3 to 4 hour load window costs roughly $1 to $1.2. Storage and I/O are the same either way.

Risks:
- The bulk-load role and the engine are unaffected.
- A larger class left on for a full runtime window costs about 4 times as much, so the human should pass the default again afterwards. The default stays db.t4g.medium, so a plain plan returns to it.
- db.r6g.large has 16 GiB. Neptune sets the buffer pool to about 2/3 of memory, so a loader that ran out of memory on 4 GiB has plenty of room.
- IAM, KMS and security groups do not change, so no security review is triggered.

### 2b. Serverless with a higher max NCU

The env already exposes `neptune_capacity_mode`. Max NCU is NOT exposed, so a new variable is needed. The default of 4 NCU is about 8 GiB, which is double the current memory.

Diff:
- Add a new env variable, `neptune_serverless_max_ncu`, with a number type and a validation such as `contains([4, 8, 16], ...)`.
- Pass `serverless_max_ncu = var.neptune_serverless_max_ncu` in the module call at main.tf:213.
- Add a plan.sh flag as in 2a.
- Run with `-var neptune_capacity_mode=serverless`. That variable is not exposed by plan.sh either, so a flag is needed for it as well.

Plan effect:
- Fresh create tomorrow, so adds only.
- Switching an existing cluster from provisioned to serverless is NOT a clean in-place change. The instance_class goes to db.serverless and the cluster gains a scaling block. The AWS provider may need a replace of the instance, and I did not verify that. This does not matter for tomorrow's fresh create.

Facts, with the unverified ones marked:
- 1 NCU is about 2 GiB (my knowledge, unverified). 16 NCU is about 32 GiB.
- Price is about $0.16 per NCU-hour, so a 4 NCU max is about $0.64 per hour and 16 NCU is about $2.56 per hour at full scale. This is unverified.
- Serverless scales on load, with a lag of seconds. A bulk load that starts at 1 NCU can hit memory limits before scale-up completes, so I would NOT trust serverless at low NCU. The min NCU of 1 is the risk. If chosen, raise `serverless_min_ncu` too, which is not exposed either.
- This option needs more new variables and an unproven bulk-load behavior, so it is more work and riskier than 2a.

### 2c. Other

- Loader parallelism LOW, which the human is already retrying, is the engine guidance for small instances. The loader's `failOnError` and `queueRequest` options still apply.
- Splitting the CSV so no file is large would help. The 140 MB of vertex CSV in 6 files is small for the loader, which suggests Researcher-00000.csv has very large rows (long properties) or a bad record, and not that the volume is the problem. I did not inspect the data (not in my paths, and not asked).
- db.t4g.medium has 4 GiB, and the burstable class is documented by AWS as not suited to bulk load. That is my recollection and unverified. Edges are 733 MB, so the edge phase may fail on the same class.

## 3. Recommendation for tomorrow

Option 2a with db.r6g.large for the load window. Reasons: smallest change, a validated allowlist, a fresh create so no in-place modify, orderable for engine 1.4.8.1 (count 2 above), and cost of roughly $1 for the window. Edges (733 MB) are the bigger load, so size for them, not only the vertices.

If the LOW retry succeeds tonight on the current class, the human may still prefer 2a for the edges. That decision is the human's.

Because plan.sh has no Neptune flag today, the 2a change must be made and reviewed before tomorrow's plan. Both the variable and the plan.sh flag are in my owned paths.

## 4. Toggles-off plan for tonight

Command:
`scripts/plan.sh --analytics off --runtime off --name p14-toggles-off-14 --out-dir /tmp/claude-1001/phase-14-plans --require-clean`

Flags confirmed against plan.sh: `--analytics` (:57), `--runtime` (:62), `--name` (:67), `--out-dir` (:72) and `--require-clean` (:77) all exist. The name matches the allowed pattern at :108. It needs `AWS_PROFILE` equal to the read-only profile, `SCHOLARCHAIN_STATE_BUCKET` and `TF_VAR_budget_email` set (:111-113), and a clean tree (:127). The terraform plan is run with `-lock=false` and the read-only profile. Note that the guard may block the run of this script itself, as it blocked `--profile` options in phase 13. This one has no `--profile`, so I expect it to pass, but I did not run it.

Predicted destroys (from the code, not from a plan):
- Both toggles off makes `nat_enabled` false (envs/course/main.tf:36). So the NAT gateway, its EIP and the private default route are destroyed (modules/network/main.tf:80-91, :127-131).
- `module.neptune[0]` goes (main.tf:202): cluster, writer instance, parameter groups, subnet group and the bulk-load role, as far as they sit in the module.
- ECS cluster and services, task definitions, API Gateway and VPC link go (`module.runtime_compute[0]`, main.tf:258 and comments at :10). The outputs file at outputs.tf:82-93 confirms they are runtime-gated.
- EMR cluster: only if one is still up (main.tf:184). I did not check whether analytics is on now.
- The plan should show no destroy of S3 buckets, DynamoDB tables, S3 Vectors, ECR or secrets. Those are in the base, not gated by either toggle (the stateful_re filter in plan.sh:175 will flag any). I have not run the plan, so confirm the add, change and destroy counts and any stateful line in the plan output before applying.

Data lost: Neptune graph data in the cluster is lost. It is reloaded from S3 on the next runtime-on load, so this is expected for the course design. I did not verify that the load source (S3 exports) remains.

Snapshot and protection:
- `skip_final_snapshot` defaults to true (modules/neptune/variables.tf:106-110) and the env does not override it (main.tf:213-215), so no final snapshot is taken and no snapshot charge arises.
- `deletion_protection` is `var.deletion_protection`, set false in envs/course/terraform.tfvars:14. The destroy is therefore not blocked.
- Automated backups with 1 day retention (backup_retention_days default 1) are deleted with the cluster, since no final snapshot is kept. This is my understanding and I did not verify it.
- Check the plan for the cluster destroy and that no new snapshot resource appears.

ASSUMPTIONS:
- Prices are from memory and unverified. Verify them before using them in the cost bound.
- The Region of the orderable check is the CLI default for the profile; I assumed it is us-east-1.
- 1 NCU is about 2 GiB.
- The toggles-off plan prediction comes from reading the code, not from running a plan.

RISKS:
- Tomorrow's load window with db.r6g.large costs about 4 times the hourly rate of db.t4g.medium, and is not in the phase cost bound of $9 (about $6.6 spent) unless the human accounts for it. It is about $1 to $1.2 for a few hours by my estimate.
- If LOW parallelism fails again on vertices, the memory problem may be data shape, not the instance class. A larger instance may still fail on a bad record.
- Serverless at low min NCU may fail in the same way.

MANUAL ACTION REQUIRED:
- Human: decide whether to authorize the 2a change (instance class variable, main.tf wiring, plan.sh flag) after tonight's retry result.
- Human: run the toggles-off plan, review the counts and apply it with the admin profile in a separate terminal.
- Security-relevant changes: 2a touches no IAM, KMS, security groups or policies, so no code-reviewer gate is needed beyond normal review. 2b likewise.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human decision on K31 after the LOW-parallelism retry. If it fails, infra-engineer authors option 2a, runs fmt, validate, `bash -n` and shellcheck, then plans for review.

Plan summary: plan not run (this was a read-only analysis, and no plan command was requested for me to run).

Environment variables (names only): AWS_PROFILE, SCHOLARCHAIN_STATE_BUCKET, TF_VAR_budget_email, SCHOLARCHAIN_TF_TIMEOUT_SECONDS.

Human approval points: choosing the Neptune class for the load window; running and approving tonight's toggles-off plan; applying it; approving tomorrow's runtime-on plan with its cost.

---
Orchestrator notes (not part of the agent's report):
- Read-only, as ordered. No file changed.
- Recommendation for tomorrow: option 2a, which exposes `neptune_instance_class` with an allowlist
  {db.t4g.medium, db.r6g.large} and adds an allowlisted `plan.sh --neptune-instance-class` flag that is recorded in the
  signed plan record. The default stays db.t4g.medium.
- The prices are the agent's unverified recollection. They must be checked before any cost bound uses them.
- The agent's 2c point matters for the gate: if attempt3 fails on the same file, the cause may be the data's shape (very
  long rows in Researcher-00000.csv) rather than total memory. A read-only check of the row-size distribution of that
  file by spark-engineer or storage-engineer would separate the two before money goes on a larger class.
- The agent's toggles-off prediction (NAT, Neptune and runtime_compute destroyed; base stateful resources kept; no
  final snapshot; deletion protection off) is from the code only, not from a plan. It is checked against the real plan
  when the human runs it.
